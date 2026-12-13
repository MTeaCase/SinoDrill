#!/usr/bin/env python3
"""Compile SinoDrill v1.2 Extra Exam Pack: public/packs/extra-exam-v1/.

Inputs (produced by Google AGY / 4 Hydrogen following pipeline/prompts/06_enrich_v12_exam.md):
  - pipeline/work/enriched_v12_punct/punct_batch_*.json
  - pipeline/work/enriched_v12_dictation/dict_batch_*.json

Outputs (written ONLY when enriched batches exist):
  - public/packs/extra-exam-v1/wordbooks.json  (empty array [])
  - public/packs/extra-exam-v1/punctuation_drills.json
  - public/packs/extra-exam-v1/dictation_drills.json
  - public/packs/extra-exam-v1/manifest.json
  - Upserts `extra-exam-v1` (`pack_type: "extra"`, `bundled: true`,
    `dependencies: ["core-exam-v1"]`) into public/packs/registry.json.

Safety & Validation:
  - If no enriched batches exist yet, prints a clean message and exits 0
    without modifying public/packs/ or registry.json.
  - Deterministically re-verifies every punctuation drill's `raw_text`,
    `break_indices`, `candidate_slots`, `acceptable_extra_breaks`, `clue_spans`,
    and `context_pinyin` offsets.
  - Deterministically re-verifies every dictation drill's `quote_text`,
    `error_prone_blanks` spans/distractors, and `context_pinyin` offsets.
  - Runs `PronunciationEngine` from `build_packs.py` as a safety pass for
    `context_pinyin`/`tts_text` and checks Mainland pronunciation guards.
  - Validates all generated shards, manifest, and registry payload against
    Draft 2020-12 JSON Schemas in public/schema/.
"""

from __future__ import annotations

import hashlib
import json
import re
import sys
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional, Set, Tuple

from jsonschema import Draft202012Validator, FormatChecker

ROOT = Path(__file__).resolve().parent.parent.parent
PIPELINE_DIR = ROOT / "pipeline"
SCRIPTS_DIR = PIPELINE_DIR / "scripts"
SCHEMA_DIR = ROOT / "public" / "schema"
PACKS_OUT = ROOT / "public" / "packs"
OVERRIDES_MAINLAND = PIPELINE_DIR / "curriculum" / "mainland_pronunciation_overrides.json"

TASKS_PUNCT_DIR = PIPELINE_DIR / "work" / "tasks_v12_punct"
TASKS_DICT_DIR = PIPELINE_DIR / "work" / "tasks_v12_dictation"
ENRICHED_PUNCT_DIR = PIPELINE_DIR / "work" / "enriched_v12_punct"
ENRICHED_DICT_DIR = PIPELINE_DIR / "work" / "enriched_v12_dictation"

PACK_ID = "extra-exam-v1"
PACK_VERSION = "1.2.0"
MIN_APP_VERSION = "1.2.0"

if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

from build_packs import PronunciationEngine  # noqa: E402
from prepare_v12_exam_tasks import (  # noqa: E402
    RAW_FORBIDDEN_RE,
    compute_raw_and_breaks,
    suggest_candidate_slots,
    verify_punctuation_invariants,
)

VALID_STAGE_TAGS: Set[str] = {
    "junior",
    "senior",
    "junior_core",
    "senior_core",
    "zhongkao_core",
    "gaokao_120",
    "xuci_18",
    "g7a",
    "g7b",
    "g8a",
    "g8b",
    "g9a",
    "g9b",
    "hs_req1",
    "hs_req2",
    "hs_opt1",
    "hs_opt2",
    "hs_opt3",
}

VALID_VOLUMES: Set[Optional[str]] = {
    "g7a",
    "g7b",
    "g8a",
    "g8b",
    "g9a",
    "g9b",
    "hs_req1",
    "hs_req2",
    "hs_opt1",
    "hs_opt2",
    "hs_opt3",
    None,
}


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def write_json_lf(path: Path, obj: Any, compact: bool = False) -> Tuple[str, int]:
    path.parent.mkdir(parents=True, exist_ok=True)
    if compact:
        text = json.dumps(obj, ensure_ascii=False, separators=(",", ":")) + "\n"
    else:
        text = json.dumps(obj, ensure_ascii=False, indent=2) + "\n"
    raw = text.encode("utf-8")
    path.write_bytes(raw)
    return sha256_bytes(raw), len(raw)


def load_schema_validator(schema_name: str) -> Draft202012Validator:
    schema_path = SCHEMA_DIR / schema_name
    schema = json.loads(schema_path.read_text(encoding="utf-8"))
    Draft202012Validator.check_schema(schema)
    return Draft202012Validator(schema, format_checker=FormatChecker())


def load_task_ground_truth(task_dir: Path, glob_pat: str) -> Dict[str, Dict[str, Any]]:
    truth: Dict[str, Dict[str, Any]] = {}
    if not task_dir.exists():
        return truth
    for fp in sorted(task_dir.glob(glob_pat)):
        data = json.loads(fp.read_text(encoding="utf-8"))
        for item in data.get("items", []):
            truth[item["drill_id"]] = item
    return truth


def sanitize_source(src: Dict[str, Any], drill_id: str) -> Dict[str, Any]:
    work = str(src.get("work") or "").strip()
    if not work:
        raise ValueError(f"{drill_id}: missing source.work")
    vol = src.get("textbook_volume")
    if vol == "":
        vol = None
    if vol not in VALID_VOLUMES:
        raise ValueError(f"{drill_id}: invalid source.textbook_volume={vol!r}")
    return {
        "work": work,
        "author": src.get("author") if src.get("author") not in ("", None) else None,
        "dynasty": src.get("dynasty") if src.get("dynasty") not in ("", None) else None,
        "textbook_volume": vol,
        "is_textbook": bool(src.get("is_textbook", False)),
    }


def sanitize_stage_tags(tags: List[str], drill_id: str) -> List[str]:
    out: List[str] = []
    seen: Set[str] = set()
    for t in tags or []:
        if t not in VALID_STAGE_TAGS:
            raise ValueError(f"{drill_id}: invalid stage_tag={t!r}")
        if t not in seen:
            seen.add(t)
            out.append(t)
    if not out:
        raise ValueError(f"{drill_id}: empty stage_tags")
    return out


def merge_and_verify_context_pinyin(
    raw_items: List[Dict[str, Any]],
    engine_items: List[Dict[str, Any]],
    ref_text: str,
    guards: List[Dict[str, Any]],
    drill_id: str,
) -> List[Dict[str, Any]]:
    by_idx: Dict[int, Dict[str, Any]] = {}

    # Seed from PronunciationEngine (Mainland guards + podu/tongjia rules)
    for item in engine_items:
        idx = int(item["index"])
        ch = str(item["char"])
        if 0 <= idx < len(ref_text) and ref_text[idx : idx + len(ch)] == ch:
            entry: Dict[str, Any] = {
                "index": idx,
                "char": ch,
                "pinyin": str(item["pinyin"]).strip(),
            }
            if item.get("note"):
                entry["note"] = str(item["note"]).strip()
            by_idx[idx] = entry

    # Overlay enriched items (validate exact offset + guard against Taiwan pinyin)
    for item in raw_items or []:
        idx = int(item["index"])
        ch = str(item["char"]).strip()
        py = str(item["pinyin"]).strip()
        if not (0 <= idx < len(ref_text)):
            raise ValueError(f"{drill_id}: context_pinyin index {idx} out of bounds for len={len(ref_text)}")
        if ref_text[idx : idx + len(ch)] != ch:
            raise ValueError(
                f"{drill_id}: context_pinyin char mismatch at {idx}: got {ch!r}, text has {ref_text[idx : idx + len(ch)]!r}"
            )
        if not py:
            raise ValueError(f"{drill_id}: empty pinyin in context_pinyin at {idx}")
        for g in guards:
            if re.search(g["pattern"], ref_text):
                for fb in g.get("forbidden_pinyins", []):
                    if py == fb or fb in py:
                        raise ValueError(
                            f"{drill_id}: forbidden Taiwan pinyin {fb!r} in context_pinyin for {ref_text!r}"
                        )
        entry = {"index": idx, "char": ch, "pinyin": py}
        note = str(item.get("note") or "").strip()
        if note:
            entry["note"] = note
        by_idx[idx] = entry

    return [by_idx[i] for i in sorted(by_idx.keys())]


def validate_and_normalize_punctuation_drill(
    raw: Dict[str, Any],
    truth: Optional[Dict[str, Any]],
    pron: PronunciationEngine,
    guards: List[Dict[str, Any]],
) -> Dict[str, Any]:
    did = str(raw.get("drill_id") or "").strip()
    if not re.fullmatch(r"^d_punct_[a-z0-9_]+$", did):
        raise ValueError(f"Invalid punctuation drill_id: {did!r}")

    raw_text = str(raw.get("raw_text") or "").strip()
    punct_text = str(raw.get("punctuated_text") or "").strip()
    break_indices = [int(x) for x in (raw.get("break_indices") or [])]

    if truth is not None:
        if raw_text != truth["raw_text"]:
            raise ValueError(f"{did}: raw_text mutated from task truth")
        if punct_text != truth["punctuated_text"]:
            raise ValueError(f"{did}: punctuated_text mutated from task truth")
        if break_indices != truth["break_indices"]:
            raise ValueError(f"{did}: break_indices mutated from task truth")

    # Deterministic re-derivation & invariant verification
    rec_raw, rec_breaks = compute_raw_and_breaks(punct_text)
    if raw_text != rec_raw:
        raise ValueError(f"{did}: raw_text {raw_text!r} != recomputed {rec_raw!r}")
    if break_indices != rec_breaks:
        raise ValueError(f"{did}: break_indices {break_indices} != recomputed {rec_breaks}")
    if RAW_FORBIDDEN_RE.search(raw_text):
        raise ValueError(f"{did}: raw_text contains forbidden characters: {raw_text!r}")

    extra_breaks = sorted(set(int(x) for x in (raw.get("acceptable_extra_breaks") or [])))
    for b in extra_breaks:
        if not (1 <= b < len(raw_text)):
            raise ValueError(f"{did}: acceptable_extra_breaks value {b} out of bounds")
        if b in break_indices:
            raise ValueError(f"{did}: acceptable_extra_breaks overlaps break_indices at {b}")

    cand_slots_raw = raw.get("candidate_slots")
    if cand_slots_raw:
        candidate_slots = sorted(set(int(x) for x in cand_slots_raw))
    else:
        candidate_slots = suggest_candidate_slots(raw_text, break_indices)

    verify_punctuation_invariants(punct_text, raw_text, break_indices, candidate_slots)

    clue_spans_out: List[Dict[str, Any]] = []
    for cs in raw.get("clue_spans") or []:
        span = cs.get("span")
        if not isinstance(span, list) or len(span) != 2:
            raise ValueError(f"{did}: invalid clue_span.span={span!r}")
        st, en = int(span[0]), int(span[1])
        if not (0 <= st < en <= len(raw_text)):
            raise ValueError(f"{did}: clue_span {[st, en]} out of bounds for raw_text len={len(raw_text)}")
        label = str(cs.get("label") or "").strip()
        expl = str(cs.get("explanation") or "").strip()
        if not label or not expl:
            raise ValueError(f"{did}: clue_span missing label or explanation")
        clue_spans_out.append({"span": [st, en], "label": label, "explanation": expl})

    translation = str(raw.get("translation") or "").strip()
    if not translation:
        raise ValueError(f"{did}: missing translation")

    source = sanitize_source(raw.get("source") or {}, did)
    stage_tags = sanitize_stage_tags(raw.get("stage_tags") or [], did)

    difficulty = int(raw.get("difficulty", 2))
    if difficulty not in (1, 2, 3):
        raise ValueError(f"{did}: invalid difficulty={difficulty}")

    eng_cp, _ = pron.annotate(raw_text)
    _, eng_tts = pron.annotate(punct_text)
    context_pinyin = merge_and_verify_context_pinyin(
        raw.get("context_pinyin") or [], eng_cp, raw_text, guards, did
    )
    tts_text = str(raw.get("tts_text") or "").strip() or eng_tts
    audio_key = str(raw.get("audio_key") or did).strip()
    if not re.fullmatch(r"^[a-z0-9_/-]+$", audio_key):
        raise ValueError(f"{did}: invalid audio_key={audio_key!r}")

    return {
        "drill_id": did,
        "raw_text": raw_text,
        "punctuated_text": punct_text,
        "break_indices": break_indices,
        "acceptable_extra_breaks": extra_breaks,
        "candidate_slots": candidate_slots,
        "clue_spans": clue_spans_out,
        "translation": translation,
        "source": source,
        "stage_tags": stage_tags,
        "difficulty": difficulty,
        "context_pinyin": context_pinyin,
        "tts_text": tts_text,
        "audio_key": audio_key,
        "verified": bool(raw.get("verified", True)),
    }


def validate_and_normalize_dictation_drill(
    raw: Dict[str, Any],
    truth: Optional[Dict[str, Any]],
    pron: PronunciationEngine,
    guards: List[Dict[str, Any]],
) -> Dict[str, Any]:
    did = str(raw.get("drill_id") or "").strip()
    if not re.fullmatch(r"^d_dict_[a-z0-9_]+$", did):
        raise ValueError(f"Invalid dictation drill_id: {did!r}")

    genre = str(raw.get("genre") or "").strip()
    if genre not in ("prose", "poetry"):
        raise ValueError(f"{did}: invalid genre={genre!r}")

    quote_text = str(raw.get("quote_text") or "").strip()
    if len(quote_text) < 4:
        raise ValueError(f"{did}: quote_text too short: {quote_text!r}")

    if truth is not None:
        if quote_text != truth["quote_text"]:
            raise ValueError(f"{did}: quote_text mutated from task truth")
        if genre != truth["genre"]:
            raise ValueError(f"{did}: genre mutated from task truth")

    scenario_prompt = str(raw.get("scenario_prompt") or "").strip()
    if len(scenario_prompt) < 6:
        raise ValueError(f"{did}: scenario_prompt too short: {scenario_prompt!r}")

    blanks_in = raw.get("error_prone_blanks") or []
    if not (1 <= len(blanks_in) <= 6):
        raise ValueError(f"{did}: error_prone_blanks count must be 1..6, got {len(blanks_in)}")

    blanks_out: List[Dict[str, Any]] = []
    for bl in blanks_in:
        span = bl.get("span")
        if not isinstance(span, list) or len(span) != 2:
            raise ValueError(f"{did}: invalid blank span={span!r}")
        st, en = int(span[0]), int(span[1])
        if not (0 <= st < en <= len(quote_text)):
            raise ValueError(f"{did}: blank span {[st, en]} out of bounds for len={len(quote_text)}")
        ch = str(bl.get("char") or "")
        if not (1 <= len(ch) <= 2):
            raise ValueError(f"{did}: blank char must be 1-2 chars, got {ch!r}")
        if quote_text[st:en] != ch:
            raise ValueError(
                f"{did}: blank char mismatch at {[st, en]}: got {ch!r}, quote_text has {quote_text[st:en]!r}"
            )
        raw_dist = [str(d).strip() for d in (bl.get("distractors") or []) if str(d).strip()]
        # Deduplicate preserving order
        distractors: List[str] = []
        for d in raw_dist:
            if d == ch:
                raise ValueError(f"{did}: blank distractor equals answer char {ch!r}")
            if not (1 <= len(d) <= 2):
                raise ValueError(f"{did}: distractor length must be 1-2, got {d!r}")
            if d not in distractors:
                distractors.append(d)
        if not (2 <= len(distractors) <= 4):
            raise ValueError(f"{did}: blank at {[st, en]} must have 2..4 unique distractors, got {distractors}")
        tip = str(bl.get("tip") or "").strip()
        if not tip:
            raise ValueError(f"{did}: blank at {[st, en]} missing tip")
        blanks_out.append({
            "span": [st, en],
            "char": ch,
            "distractors": distractors,
            "tip": tip,
        })

    # Order ascending by span start and check no overlap
    blanks_out.sort(key=lambda b: (b["span"][0], b["span"][1]))
    for i in range(len(blanks_out) - 1):
        if blanks_out[i]["span"][1] > blanks_out[i + 1]["span"][0]:
            raise ValueError(
                f"{did}: overlapping error_prone_blanks {blanks_out[i]['span']} and {blanks_out[i + 1]['span']}"
            )

    translation = str(raw.get("translation") or "").strip()
    if not translation:
        raise ValueError(f"{did}: missing translation")

    source = sanitize_source(raw.get("source") or {}, did)
    stage_tags = sanitize_stage_tags(raw.get("stage_tags") or [], did)

    difficulty = int(raw.get("difficulty", 2))
    if difficulty not in (1, 2, 3):
        raise ValueError(f"{did}: invalid difficulty={difficulty}")

    eng_cp, eng_tts = pron.annotate(quote_text)
    context_pinyin = merge_and_verify_context_pinyin(
        raw.get("context_pinyin") or [], eng_cp, quote_text, guards, did
    )
    tts_text = str(raw.get("tts_text") or "").strip() or eng_tts
    audio_key = str(raw.get("audio_key") or did).strip()
    if not re.fullmatch(r"^[a-z0-9_/-]+$", audio_key):
        raise ValueError(f"{did}: invalid audio_key={audio_key!r}")

    return {
        "drill_id": did,
        "genre": genre,
        "scenario_prompt": scenario_prompt,
        "quote_text": quote_text,
        "error_prone_blanks": blanks_out,
        "translation": translation,
        "source": source,
        "stage_tags": stage_tags,
        "difficulty": difficulty,
        "context_pinyin": context_pinyin,
        "tts_text": tts_text,
        "audio_key": audio_key,
        "verified": bool(raw.get("verified", True)),
    }


def upsert_registry(registry_item: Dict[str, Any], built_at: str) -> None:
    reg_path = PACKS_OUT / "registry.json"
    reg = json.loads(reg_path.read_text(encoding="utf-8"))
    packs = [p for p in reg.get("packs", []) if p.get("pack_id") != registry_item["pack_id"]]
    packs.append(registry_item)
    reg["packs"] = packs
    reg["updated_at"] = built_at

    # Validate updated registry before writing to disk
    reg_validator = load_schema_validator("registry.schema.json")
    reg_errors = list(reg_validator.iter_errors(reg))
    if reg_errors:
        msg = "\n".join(f"  {list(e.path)}: {e.message}" for e in reg_errors[:10])
        raise ValueError(f"Updated registry.json failed schema validation:\n{msg}")

    write_json_lf(reg_path, reg)


def build_extra_exam_pack(built_at: Optional[str] = None) -> Optional[Dict[str, Any]]:
    punct_files = sorted(ENRICHED_PUNCT_DIR.glob("punct_batch_*.json")) if ENRICHED_PUNCT_DIR.exists() else []
    dict_files = sorted(ENRICHED_DICT_DIR.glob("dict_batch_*.json")) if ENRICHED_DICT_DIR.exists() else []

    if not punct_files and not dict_files:
        print(
            "[extra-exam-v1] No enriched batch files found yet under:\n"
            f"  - {ENRICHED_PUNCT_DIR}\n"
            f"  - {ENRICHED_DICT_DIR}\n"
            "Skipping pack build and leaving public/packs/registry.json untouched.\n"
            "Run 4 Hydrogen enrichment per pipeline/prompts/06_enrich_v12_exam.md first."
        )
        return None

    if not built_at:
        built_at = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

    pron = PronunciationEngine()
    overrides = json.loads(OVERRIDES_MAINLAND.read_text(encoding="utf-8"))
    guards = overrides.get("taiwan_vs_mainland_guards", [])

    punct_truth = load_task_ground_truth(TASKS_PUNCT_DIR, "punct_batch_*.json")
    dict_truth = load_task_ground_truth(TASKS_DICT_DIR, "dict_batch_*.json")

    punct_drills: List[Dict[str, Any]] = []
    seen_punct_ids: Set[str] = set()
    for fp in punct_files:
        bdata = json.loads(fp.read_text(encoding="utf-8"))
        for raw_drill in bdata.get("drills", []):
            norm = validate_and_normalize_punctuation_drill(
                raw_drill, punct_truth.get(raw_drill.get("drill_id", "")), pron, guards
            )
            if norm["drill_id"] in seen_punct_ids:
                raise ValueError(f"Duplicate punctuation drill_id across batches: {norm['drill_id']}")
            seen_punct_ids.add(norm["drill_id"])
            punct_drills.append(norm)

    dict_drills: List[Dict[str, Any]] = []
    seen_dict_ids: Set[str] = set()
    for fp in dict_files:
        bdata = json.loads(fp.read_text(encoding="utf-8"))
        for raw_drill in bdata.get("drills", []):
            norm = validate_and_normalize_dictation_drill(
                raw_drill, dict_truth.get(raw_drill.get("drill_id", "")), pron, guards
            )
            if norm["drill_id"] in seen_dict_ids:
                raise ValueError(f"Duplicate dictation drill_id across batches: {norm['drill_id']}")
            seen_dict_ids.add(norm["drill_id"])
            dict_drills.append(norm)

    # Validate shard payloads against Draft 2020-12 schemas before writing
    wb_payload = {"schema_version": 1, "wordbooks": []}
    punct_payload = {
        "schema_version": 1,
        "shard_id": "extra_exam_punct_01",
        "drills": punct_drills,
    }
    dict_payload = {
        "schema_version": 1,
        "shard_id": "extra_exam_dict_01",
        "drills": dict_drills,
    }

    for schema_name, payload in [
        ("wordbooks.schema.json", wb_payload),
        ("punctuation_drills.schema.json", punct_payload),
        ("dictation_drills.schema.json", dict_payload),
    ]:
        val = load_schema_validator(schema_name)
        errs = list(val.iter_errors(payload))
        if errs:
            msg = "\n".join(f"  {list(e.path)}: {e.message}" for e in errs[:15])
            raise ValueError(f"{schema_name} validation failed:\n{msg}")

    # Write shards under public/packs/extra-exam-v1/
    pack_dir = PACKS_OUT / PACK_ID
    if pack_dir.exists():
        for old in pack_dir.glob("*.json"):
            old.unlink()

    shards: List[Dict[str, Any]] = []
    total_bytes = 0

    wb_sha, wb_size = write_json_lf(pack_dir / "wordbooks.json", wb_payload)
    shards.append({
        "kind": "wordbooks",
        "file": "wordbooks.json",
        "sha256": wb_sha,
        "size_bytes": wb_size,
        "item_count": 0,
    })
    total_bytes += wb_size

    p_sha, p_size = write_json_lf(pack_dir / "punctuation_drills.json", punct_payload, compact=True)
    shards.append({
        "kind": "punctuation_drills",
        "file": "punctuation_drills.json",
        "sha256": p_sha,
        "size_bytes": p_size,
        "item_count": len(punct_drills),
    })
    total_bytes += p_size

    d_sha, d_size = write_json_lf(pack_dir / "dictation_drills.json", dict_payload, compact=True)
    shards.append({
        "kind": "dictation_drills",
        "file": "dictation_drills.json",
        "sha256": d_sha,
        "size_bytes": d_size,
        "item_count": len(dict_drills),
    })
    total_bytes += d_size

    manifest = {
        "schema_version": 1,
        "pack_id": PACK_ID,
        "pack_type": "extra",
        "title": "中高考文言断句与必背名句默写专项包",
        "description": (
            f"按需下载中高考专项包：收录 {len(punct_drills)} 道文言断句真题风格训练"
            f"（支持自由插 / 与新高考 A–H 涂卡双模式）与 {len(dict_drills)} 道初高中必背古诗文名句情景默写"
            f"（覆盖易错字辨析与大陆普通话审音）。"
        ),
        "version": PACK_VERSION,
        "min_app_version": MIN_APP_VERSION,
        "curriculum_standard": "CN-TongBian-2024",
        "built_at": built_at,
        "stage_coverage": ["junior", "senior", "zhongkao_core", "senior_core"],
        "counts": {
            "wordbooks": 0,
            "entries": 0,
            "senses": 0,
            "sentences": 0,
            "grammar_drills": 0,
            "passages": 0,
            "seal_glyphs": 0,
            "punctuation_drills": len(punct_drills),
            "dictation_drills": len(dict_drills),
        },
        "shards": shards,
        "dependencies": ["core-exam-v1"],
    }

    m_val = load_schema_validator("manifest.schema.json")
    m_errs = list(m_val.iter_errors(manifest))
    if m_errs:
        msg = "\n".join(f"  {list(e.path)}: {e.message}" for e in m_errs[:10])
        raise ValueError(f"manifest.schema.json validation failed:\n{msg}")

    m_sha, _m_size = write_json_lf(pack_dir / "manifest.json", manifest)

    registry_item = {
        "pack_id": PACK_ID,
        "pack_type": "extra",
        "title": manifest["title"],
        "description": manifest["description"],
        "version": PACK_VERSION,
        "min_app_version": MIN_APP_VERSION,
        "bundled": True,
        "stage_coverage": manifest["stage_coverage"],
        "manifest_url": f"{PACK_ID}/manifest.json",
        "manifest_sha256": m_sha,
        "total_size_bytes": total_bytes,
        "dependencies": ["core-exam-v1"],
        "counts_preview": {
            "entries": 0,
            "senses": 0,
            "sentences": 0,
            "grammar_drills": 0,
            "passages": 0,
            "punctuation_drills": len(punct_drills),
            "dictation_drills": len(dict_drills),
        },
    }
    upsert_registry(registry_item, built_at=built_at)

    return {
        "pack_id": PACK_ID,
        "version": PACK_VERSION,
        "punct_batches": len(punct_files),
        "dict_batches": len(dict_files),
        "punctuation_drills": len(punct_drills),
        "dictation_drills": len(dict_drills),
        "total_size_kb": round(total_bytes / 1024, 2),
    }


def main() -> None:
    res = build_extra_exam_pack()
    if res is not None:
        print("=== SinoDrill Extra Exam Pack Build Summary ===")
        for k, v in res.items():
            print(f"  {k}: {v}")


if __name__ == "__main__":
    main()
