#!/usr/bin/env python3
"""Compile SinoDrill v1.3.0 Extra Exam Pack v2: public/packs/extra-exam-v2/.

Inputs (produced by Google AGY / 4 Hydrogen following pipeline/prompts/08_enrich_v130_exam_v2.md):
  - pipeline/work/enriched_v130_trans/trans_drill_batch_*.json
  - pipeline/work/enriched_v130_culture/culture_batch_*.json

Outputs (written ONLY when enriched batches exist):
  - public/packs/extra-exam-v2/wordbooks.json        (empty array [])
  - public/packs/extra-exam-v2/translation_drills.json
  - public/packs/extra-exam-v2/culture_drills.json
  - public/packs/extra-exam-v2/manifest.json
  - Upserts `extra-exam-v2` (`pack_type: "extra"`, `bundled: false`,
    `min_app_version: "1.3.0"`, `version: "1.0.0"`, `dependencies: ["core-exam-v1"]`)
    into public/packs/registry.json.

Safety & Validation:
  - If no enriched batches exist yet, prints a clean message and exits 0
    without modifying public/packs/ or registry.json.
  - Deterministically verifies every translation drill's `source_text`,
    `scoring_points` code-point spans (`source_text[start:end] == term`,
    non-overlapping, `correct_translation not in distractors`, 3 unique distractors),
    and `context_pinyin` offsets.
  - Deterministically verifies every culture drill's 4 unique A..D options
    (exactly 1 `is_correct == True`), `highlight_span` bounds when non-null,
    and `context_pinyin` offsets.
  - Runs `PronunciationEngine` from `build_packs.py` as a safety pass for
    `context_pinyin`/`tts_text` and enforces Mainland pronunciation guards.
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

TASKS_TRANS_DIR = PIPELINE_DIR / "work" / "tasks_v130_trans"
TASKS_CULTURE_DIR = PIPELINE_DIR / "work" / "tasks_v130_culture"
ENRICHED_TRANS_DIR = PIPELINE_DIR / "work" / "enriched_v130_trans"
ENRICHED_CULTURE_DIR = PIPELINE_DIR / "work" / "enriched_v130_culture"

PACK_ID = "extra-exam-v2"
PACK_VERSION = "1.0.0"
MIN_APP_VERSION = "1.3.0"

if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

from build_packs import PronunciationEngine  # noqa: E402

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

VALID_POINT_TYPES: Set[str] = {
    "shici",
    "xuci",
    "huoyong",
    "jushi",
    "gujin",
    "tongjia",
    "pianyi",
}

VALID_CULTURE_CATEGORIES: Set[str] = {
    "official",
    "etiquette",
    "exam",
    "calendar",
    "geography",
    "kinship",
}

VALID_CULTURE_SUBTYPES: Set[str] = {
    "concept_choice",
    "error_spot",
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

    # Overlay enriched items (validate exact code-point offset + guard against Taiwan pinyin)
    for item in raw_items or []:
        idx = int(item["index"])
        ch = str(item["char"]).strip()
        py = str(item["pinyin"]).strip()
        if not (1 <= len(ch) <= 2):
            raise ValueError(f"{drill_id}: context_pinyin char must be 1-2 chars, got {ch!r}")
        if not (0 <= idx < len(ref_text)) or idx + len(ch) > len(ref_text):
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


def validate_and_normalize_translation_drill(
    raw: Dict[str, Any],
    truth: Optional[Dict[str, Any]],
    pron: PronunciationEngine,
    guards: List[Dict[str, Any]],
) -> Dict[str, Any]:
    did = str(raw.get("drill_id") or "").strip()
    if not re.fullmatch(r"^d_trans_[a-z0-9_]+$", did):
        raise ValueError(f"Invalid translation drill_id: {did!r}")

    source_text = str(raw.get("source_text") or "").strip()
    if len(source_text) < 4:
        raise ValueError(f"{did}: source_text too short: {source_text!r}")

    if truth is not None and source_text != truth["source_text"]:
        raise ValueError(f"{did}: source_text mutated from task truth")

    ref_trans = str(raw.get("reference_translation") or "").strip()
    if len(ref_trans) < 4:
        raise ValueError(f"{did}: reference_translation too short: {ref_trans!r}")

    points_in = raw.get("scoring_points") or []
    if not (2 <= len(points_in) <= 4):
        raise ValueError(f"{did}: scoring_points count must be 2..4, got {len(points_in)}")

    points_out: List[Dict[str, Any]] = []
    seen_pids: Set[str] = set()
    for idx_p, pt in enumerate(points_in, start=1):
        pid = str(pt.get("point_id") or f"sp_{idx_p}").strip()
        if not re.fullmatch(r"^sp_[0-9]+$", pid):
            raise ValueError(f"{did}: invalid point_id={pid!r}")
        if pid in seen_pids:
            raise ValueError(f"{did}: duplicate point_id={pid!r}")
        seen_pids.add(pid)

        span = pt.get("span")
        if not isinstance(span, list) or len(span) != 2:
            raise ValueError(f"{did}/{pid}: invalid span={span!r}")
        st, en = int(span[0]), int(span[1])
        if not (0 <= st < en <= len(source_text)):
            raise ValueError(f"{did}/{pid}: span {[st, en]} out of bounds for source_text len={len(source_text)}")

        term = str(pt.get("term") or "")
        if not term:
            raise ValueError(f"{did}/{pid}: empty term")
        if source_text[st:en] != term:
            raise ValueError(
                f"{did}/{pid}: span text {source_text[st:en]!r} != term {term!r} at {[st, en]}"
            )

        ptype = str(pt.get("point_type") or "").strip()
        if ptype not in VALID_POINT_TYPES:
            raise ValueError(f"{did}/{pid}: invalid point_type={ptype!r}")

        correct_tr = str(pt.get("correct_translation") or "").strip()
        if not correct_tr:
            raise ValueError(f"{did}/{pid}: empty correct_translation")

        raw_dist = [str(d).strip() for d in (pt.get("distractors") or []) if str(d).strip()]
        distractors: List[str] = []
        for d in raw_dist:
            if d == correct_tr:
                raise ValueError(f"{did}/{pid}: distractor equals correct_translation {correct_tr!r}")
            if d not in distractors:
                distractors.append(d)
        if len(distractors) != 3:
            raise ValueError(
                f"{did}/{pid}: must have exactly 3 unique distractors != correct_translation, got {distractors!r}"
            )

        note = str(pt.get("note") or "").strip()
        if not note:
            raise ValueError(f"{did}/{pid}: missing note")

        points_out.append({
            "point_id": pid,
            "span": [st, en],
            "term": term,
            "point_type": ptype,
            "correct_translation": correct_tr,
            "distractors": distractors,
            "note": note,
        })

    # Order ascending by span and verify strictly non-overlapping
    points_out.sort(key=lambda p: (p["span"][0], p["span"][1]))
    for i in range(len(points_out) - 1):
        if points_out[i]["span"][1] > points_out[i + 1]["span"][0]:
            raise ValueError(
                f"{did}: overlapping scoring_points {points_out[i]['span']} and {points_out[i + 1]['span']}"
            )

    source = sanitize_source(raw.get("source") or {}, did)
    stage_tags = sanitize_stage_tags(raw.get("stage_tags") or [], did)

    difficulty = int(raw.get("difficulty", 2))
    if difficulty not in (1, 2, 3):
        raise ValueError(f"{did}: invalid difficulty={difficulty}")

    eng_cp, eng_tts = pron.annotate(source_text)
    context_pinyin = merge_and_verify_context_pinyin(
        raw.get("context_pinyin") or [], eng_cp, source_text, guards, did
    )
    tts_text = str(raw.get("tts_text") or "").strip() or eng_tts
    if not context_pinyin and tts_text != source_text:
        tts_text = source_text

    audio_key = str(raw.get("audio_key") or did).strip()
    if not re.fullmatch(r"^[a-z0-9_/-]+$", audio_key):
        raise ValueError(f"{did}: invalid audio_key={audio_key!r}")

    return {
        "drill_id": did,
        "source_text": source_text,
        "reference_translation": ref_trans,
        "scoring_points": points_out,
        "source": source,
        "stage_tags": stage_tags,
        "difficulty": difficulty,
        "context_pinyin": context_pinyin,
        "tts_text": tts_text,
        "audio_key": audio_key,
        "verified": bool(raw.get("verified", True)),
    }


def validate_and_normalize_culture_drill(
    raw: Dict[str, Any],
    truth: Optional[Dict[str, Any]],
    pron: PronunciationEngine,
    guards: List[Dict[str, Any]],
) -> Dict[str, Any]:
    did = str(raw.get("drill_id") or "").strip()
    if not re.fullmatch(r"^d_cult_[a-z0-9_]+$", did):
        raise ValueError(f"Invalid culture drill_id: {did!r}")

    subtype = str(raw.get("subtype") or "").strip()
    if subtype not in VALID_CULTURE_SUBTYPES:
        raise ValueError(f"{did}: invalid subtype={subtype!r}")

    category = str(raw.get("category") or "").strip()
    if category not in VALID_CULTURE_CATEGORIES:
        raise ValueError(f"{did}: invalid category={category!r}")

    term = str(raw.get("term") or "").strip()
    if not term:
        raise ValueError(f"{did}: empty term")

    if truth is not None:
        if subtype != truth["subtype"]:
            raise ValueError(f"{did}: subtype mutated from task truth")
        if category != truth["category"]:
            raise ValueError(f"{did}: category mutated from task truth")
        if term != truth["term"]:
            raise ValueError(f"{did}: term mutated from task truth")

    summary = str(raw.get("summary") or "").strip()
    if len(summary) < 4:
        raise ValueError(f"{did}: summary too short: {summary!r}")

    prompt = str(raw.get("prompt") or "").strip()
    if len(prompt) < 4:
        raise ValueError(f"{did}: prompt too short: {prompt!r}")

    ctx_raw = raw.get("context_sentence")
    context_sentence: Optional[str] = None
    if ctx_raw is not None:
        s_ctx = str(ctx_raw).strip()
        context_sentence = s_ctx if s_ctx else None

    hl_raw = raw.get("highlight_span")
    highlight_span: Optional[List[int]] = None
    if hl_raw is not None:
        if context_sentence is None:
            raise ValueError(f"{did}: highlight_span must be null when context_sentence is null")
        if not isinstance(hl_raw, list) or len(hl_raw) != 2:
            raise ValueError(f"{did}: invalid highlight_span={hl_raw!r}")
        st, en = int(hl_raw[0]), int(hl_raw[1])
        if not (0 <= st < en <= len(context_sentence)):
            raise ValueError(
                f"{did}: highlight_span {[st, en]} out of bounds for context_sentence len={len(context_sentence)}"
            )
        highlight_span = [st, en]

    opts_in = raw.get("options") or []
    if len(opts_in) != 4:
        raise ValueError(f"{did}: options must have exactly 4 items, got {len(opts_in)}")

    options_out: List[Dict[str, Any]] = []
    seen_texts: Set[str] = set()
    correct_count = 0
    expected_keys = ["A", "B", "C", "D"]
    for idx_o, opt in enumerate(opts_in):
        key = str(opt.get("key") or "").strip()
        if key != expected_keys[idx_o]:
            raise ValueError(f"{did}: option[{idx_o}].key={key!r} != {expected_keys[idx_o]!r}")
        text = str(opt.get("text") or "").strip()
        if not text:
            raise ValueError(f"{did}: option {key} has empty text")
        if text in seen_texts:
            raise ValueError(f"{did}: duplicate option text {text!r}")
        seen_texts.add(text)
        is_corr = bool(opt.get("is_correct", False))
        if is_corr:
            correct_count += 1
        item_note = str(opt.get("item_note") or "").strip()
        if not item_note:
            raise ValueError(f"{did}: option {key} missing item_note")
        options_out.append({
            "key": key,
            "text": text,
            "is_correct": is_corr,
            "item_note": item_note,
        })

    if correct_count != 1:
        raise ValueError(f"{did}: expected exactly 1 option with is_correct=true, got {correct_count}")

    explanation = str(raw.get("explanation") or "").strip()
    if len(explanation) < 4:
        raise ValueError(f"{did}: explanation too short")

    mnemonic_tip = str(raw.get("mnemonic_tip") or "").strip()
    if len(mnemonic_tip) < 2:
        raise ValueError(f"{did}: mnemonic_tip too short")

    source = sanitize_source(raw.get("source") or {}, did)
    stage_tags = sanitize_stage_tags(raw.get("stage_tags") or [], did)

    difficulty = int(raw.get("difficulty", 2))
    if difficulty not in (1, 2, 3):
        raise ValueError(f"{did}: invalid difficulty={difficulty}")

    ref_text = context_sentence if context_sentence is not None else term
    eng_cp, eng_tts = pron.annotate(ref_text)
    context_pinyin = merge_and_verify_context_pinyin(
        raw.get("context_pinyin") or [], eng_cp, ref_text, guards, did
    )
    tts_text = str(raw.get("tts_text") or "").strip() or eng_tts
    if not context_pinyin and tts_text != ref_text:
        tts_text = ref_text

    audio_key = str(raw.get("audio_key") or did).strip()
    if not re.fullmatch(r"^[a-z0-9_/-]+$", audio_key):
        raise ValueError(f"{did}: invalid audio_key={audio_key!r}")

    return {
        "drill_id": did,
        "subtype": subtype,
        "category": category,
        "term": term,
        "summary": summary,
        "prompt": prompt,
        "context_sentence": context_sentence,
        "highlight_span": highlight_span,
        "options": options_out,
        "explanation": explanation,
        "mnemonic_tip": mnemonic_tip,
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

    reg_validator = load_schema_validator("registry.schema.json")
    reg_errors = list(reg_validator.iter_errors(reg))
    if reg_errors:
        msg = "\n".join(f"  {list(e.path)}: {e.message}" for e in reg_errors[:10])
        raise ValueError(f"Updated registry.json failed schema validation:\n{msg}")

    write_json_lf(reg_path, reg)


def build_extra_exam_v2_pack(built_at: Optional[str] = None) -> Optional[Dict[str, Any]]:
    trans_files = (
        sorted(ENRICHED_TRANS_DIR.glob("trans_drill_batch_*.json"))
        if ENRICHED_TRANS_DIR.exists()
        else []
    )
    culture_files = (
        sorted(ENRICHED_CULTURE_DIR.glob("culture_batch_*.json"))
        if ENRICHED_CULTURE_DIR.exists()
        else []
    )

    if not trans_files and not culture_files:
        print(
            "[extra-exam-v2] No enriched batch files found yet under:\n"
            f"  - {ENRICHED_TRANS_DIR}\n"
            f"  - {ENRICHED_CULTURE_DIR}\n"
            "Skipping pack build and leaving public/packs/registry.json untouched.\n"
            "Run 4 Hydrogen enrichment per pipeline/prompts/08_enrich_v130_exam_v2.md first."
        )
        return None

    if not built_at:
        built_at = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

    pron = PronunciationEngine()
    overrides = json.loads(OVERRIDES_MAINLAND.read_text(encoding="utf-8"))
    guards = overrides.get("taiwan_vs_mainland_guards", [])

    trans_truth = load_task_ground_truth(TASKS_TRANS_DIR, "trans_drill_batch_*.json")
    culture_truth = load_task_ground_truth(TASKS_CULTURE_DIR, "culture_batch_*.json")

    trans_drills: List[Dict[str, Any]] = []
    seen_trans_ids: Set[str] = set()
    for fp in trans_files:
        bdata = json.loads(fp.read_text(encoding="utf-8"))
        for raw_drill in bdata.get("drills", []):
            norm = validate_and_normalize_translation_drill(
                raw_drill, trans_truth.get(raw_drill.get("drill_id", "")), pron, guards
            )
            if norm["drill_id"] in seen_trans_ids:
                raise ValueError(f"Duplicate translation drill_id across batches: {norm['drill_id']}")
            seen_trans_ids.add(norm["drill_id"])
            trans_drills.append(norm)

    culture_drills: List[Dict[str, Any]] = []
    seen_culture_ids: Set[str] = set()
    for fp in culture_files:
        bdata = json.loads(fp.read_text(encoding="utf-8"))
        for raw_drill in bdata.get("drills", []):
            norm = validate_and_normalize_culture_drill(
                raw_drill, culture_truth.get(raw_drill.get("drill_id", "")), pron, guards
            )
            if norm["drill_id"] in seen_culture_ids:
                raise ValueError(f"Duplicate culture drill_id across batches: {norm['drill_id']}")
            seen_culture_ids.add(norm["drill_id"])
            culture_drills.append(norm)

    wb_payload = {"schema_version": 1, "wordbooks": []}
    trans_payload = {
        "schema_version": 1,
        "shard_id": "extra_exam_v2_trans_01",
        "drills": trans_drills,
    }
    culture_payload = {
        "schema_version": 1,
        "shard_id": "extra_exam_v2_culture_01",
        "drills": culture_drills,
    }

    for schema_name, payload in [
        ("wordbooks.schema.json", wb_payload),
        ("translation_drills.schema.json", trans_payload),
        ("culture_drills.schema.json", culture_payload),
    ]:
        val = load_schema_validator(schema_name)
        errs = list(val.iter_errors(payload))
        if errs:
            msg = "\n".join(f"  {list(e.path)}: {e.message}" for e in errs[:15])
            raise ValueError(f"{schema_name} validation failed:\n{msg}")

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

    t_sha, t_size = write_json_lf(pack_dir / "translation_drills.json", trans_payload, compact=True)
    shards.append({
        "kind": "translation_drills",
        "file": "translation_drills.json",
        "sha256": t_sha,
        "size_bytes": t_size,
        "item_count": len(trans_drills),
    })
    total_bytes += t_size

    c_sha, c_size = write_json_lf(pack_dir / "culture_drills.json", culture_payload, compact=True)
    shards.append({
        "kind": "culture_drills",
        "file": "culture_drills.json",
        "sha256": c_sha,
        "size_bytes": c_size,
        "item_count": len(culture_drills),
    })
    total_bytes += c_size

    manifest = {
        "schema_version": 1,
        "pack_id": PACK_ID,
        "pack_type": "extra",
        "title": "中高考采分点翻译与古代文化常识专项包",
        "description": (
            f"按需下载中高考进阶专项包：收录 {len(trans_drills)} 道文言采分点句子翻译"
            f"（支持采分点点选与整句自测双模式）与 {len(culture_drills)} 道古代文化常识"
            f"（覆盖官职任免、称谓礼俗、科举教育、天文历法、地理疆域与宗法器物六大专题）。"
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
            "translation_drills": len(trans_drills),
            "culture_drills": len(culture_drills),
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
        "bundled": False,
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
            "translation_drills": len(trans_drills),
            "culture_drills": len(culture_drills),
        },
    }
    upsert_registry(registry_item, built_at=built_at)

    return {
        "pack_id": PACK_ID,
        "version": PACK_VERSION,
        "trans_batches": len(trans_files),
        "culture_batches": len(culture_files),
        "translation_drills": len(trans_drills),
        "culture_drills": len(culture_drills),
        "total_size_kb": round(total_bytes / 1024, 2),
    }


def main() -> None:
    res = build_extra_exam_v2_pack()
    if res is not None:
        print("=== SinoDrill Extra Exam v2 Pack Build Summary ===")
        for k, v in res.items():
            print(f"  {k}: {v}")


if __name__ == "__main__":
    main()
