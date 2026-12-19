#!/usr/bin/env python3
"""Strict Draft 2020-12 JSON Schema & Domain Invariant Validator for SinoDrill Packs.

Validates:
  - public/packs/registry.json against public/schema/registry.schema.json
  - EVERY pack under public/packs/*/ against manifest, wordbooks, entries,
    sentences, grammar_drills, passages, and glyphs_seal Draft 2020-12 schemas.
  - All 7 domain invariants:
    1. Every shard file exists with exact size_bytes & sha256 matching manifest.json,
       and every registry pack manifest_url / manifest_sha256 / total_size_bytes matches disk.
    2. Every target_span, highlight_span, annotation.span, and context_pinyin.index is valid
       within its Unicode code-point text and matches target surface/char.
    3. Every sense_graph is a valid DAG (cycle detection), all edge endpoints & non-null
       sense_ids exist, sense.branch_id/trad_form match parent branch, and all non-null
       seal_glyph_key exist in glyphs_seal.json with valid M/L/Q/C/Z path syntax.
    4. Every sense_id / entry_id reference in sentences, passages, grammar_drills, and
       wordbooks resolves cleanly in core-exam-v1.
    5. Every grammar_drill has 4 distinct choices (A/B/C/D) and exactly 1 is_correct: true.
    6. Zero Taiwan-only forbidden pinyins from mainland_pronunciation_overrides.json.
    7. tts_text is non-empty and equals text when context_pinyin is empty (unless a guard
       replacement applied), plus zero extra_distractor collision with same-entry senses.
"""

from __future__ import annotations

import hashlib
import json
import re
import sys
from pathlib import Path
from typing import Any, Dict, List, Set, Tuple

from jsonschema import Draft202012Validator, FormatChecker

ROOT = Path(__file__).resolve().parent.parent.parent
SCHEMA_DIR = ROOT / "public" / "schema"
PACKS_DIR = ROOT / "public" / "packs"
OVERRIDES_MAINLAND = ROOT / "pipeline" / "curriculum" / "mainland_pronunciation_overrides.json"

KIND_TO_SCHEMA = {
    "wordbooks": "wordbooks.schema.json",
    "entries": "entries.schema.json",
    "sentences": "sentences.schema.json",
    "grammar_drills": "grammar_drills.schema.json",
    "punctuation_drills": "punctuation_drills.schema.json",
    "dictation_drills": "dictation_drills.schema.json",
    "translation_drills": "translation_drills.schema.json",
    "culture_drills": "culture_drills.schema.json",
    "passages": "passages.schema.json",
    "glyphs_seal": "glyphs_seal.schema.json",
}

PUNCT_STRIP_RE = re.compile(r"[，。！？、；：“”‘’（）《》〈〉【】—…·,.!?;:\"'()\[\]<>/\\\s]+")

ALLOWED_SVG_CMDS = {"M", "L", "Q", "C", "Z"}


def load_validator(schema_name: str) -> Draft202012Validator:
    schema = json.loads((SCHEMA_DIR / schema_name).read_text(encoding="utf-8"))
    Draft202012Validator.check_schema(schema)
    return Draft202012Validator(schema, format_checker=FormatChecker())


def sha256_file(path: Path) -> Tuple[str, int]:
    raw = path.read_bytes()
    return hashlib.sha256(raw).hexdigest(), len(raw)


def has_cycle(node_ids: List[str], edges: List[Dict[str, Any]]) -> bool:
    """3-color DFS cycle detection for directed graph."""
    adj: Dict[str, List[str]] = {n: [] for n in node_ids}
    for e in edges:
        adj.setdefault(e["from"], []).append(e["to"])

    color: Dict[str, int] = {n: 0 for n in node_ids}  # 0=white, 1=gray, 2=black

    def dfs(u: str) -> bool:
        color[u] = 1
        for v in adj.get(u, []):
            if color.get(v, 0) == 1:
                return True
            if color.get(v, 0) == 0 and dfs(v):
                return True
        color[u] = 2
        return False

    for n in node_ids:
        if color[n] == 0:
            if dfs(n):
                return True
    return False


def validate_all() -> List[str]:
    errors: List[str] = []

    def err(msg: str) -> None:
        errors.append(msg)

    # Load schemas and meta-validate every *.schema.json in public/schema/
    validators: Dict[str, Draft202012Validator] = {
        "registry": load_validator("registry.schema.json"),
        "manifest": load_validator("manifest.schema.json"),
    }
    for kind, sname in KIND_TO_SCHEMA.items():
        validators[kind] = load_validator(sname)
    loaded_schema_names = {"registry.schema.json", "manifest.schema.json", *KIND_TO_SCHEMA.values()}
    for sp in sorted(SCHEMA_DIR.glob("*.schema.json")):
        if sp.name not in loaded_schema_names:
            load_validator(sp.name)

    # Load Taiwan vs Mainland pronunciation guards
    overrides = json.loads(OVERRIDES_MAINLAND.read_text(encoding="utf-8"))
    guards = overrides.get("taiwan_vs_mainland_guards", [])

    def check_forbidden_pinyin(text: str, pinyin_val: str, ctx_label: str) -> None:
        if not pinyin_val:
            return
        for g in guards:
            if re.search(g["pattern"], text):
                for fb in g.get("forbidden_pinyins", []):
                    if pinyin_val.strip() == fb or fb in pinyin_val:
                        err(f"[Invariant 6] Forbidden Taiwan pinyin {fb!r} in {ctx_label} for text={text!r}")

    # 1. Validate registry.json
    reg_path = PACKS_DIR / "registry.json"
    if not reg_path.exists():
        err("Missing public/packs/registry.json")
        return errors
    registry = json.loads(reg_path.read_text(encoding="utf-8"))
    for e in validators["registry"].iter_errors(registry):
        err(f"[Schema registry.json] {list(e.path)}: {e.message}")

    # Track core lexicon indices for cross-pack FK validation
    core_entries_by_id: Dict[str, Dict[str, Any]] = {}
    core_senses_by_id: Dict[str, Dict[str, Any]] = {}
    core_drills_by_id: Dict[str, Dict[str, Any]] = {}
    core_glyphs: Dict[str, Dict[str, Any]] = {}

    # Discover all pack dirs on disk + those in registry
    registry_packs_by_id = {p["pack_id"]: p for p in registry.get("packs", [])}
    disk_pack_dirs = sorted(p for p in PACKS_DIR.iterdir() if p.is_dir())
    disk_pack_ids = {d.name for d in disk_pack_dirs}

    for pid in registry_packs_by_id:
        if pid not in disk_pack_ids:
            err(f"[Invariant 1] Registry pack {pid} directory missing on disk")
    for pid in disk_pack_ids:
        if pid not in registry_packs_by_id:
            err(f"[Invariant 1] Disk pack directory {pid} not listed in registry.json")

    # Validate core-exam-v1 FIRST so cross-pack FK checks have core IDs populated
    ordered_dirs = sorted(disk_pack_dirs, key=lambda d: (0 if d.name == "core-exam-v1" else 1, d.name))

    for pack_dir in ordered_dirs:
        pid = pack_dir.name
        m_path = pack_dir / "manifest.json"
        if not m_path.exists():
            err(f"[Invariant 1] {pid}: missing manifest.json")
            continue

        # Check registry manifest_sha256 & manifest_url
        m_sha, _m_size = sha256_file(m_path)
        reg_item = registry_packs_by_id.get(pid)
        if reg_item:
            expected_url = f"{pid}/manifest.json"
            if reg_item["manifest_url"] != expected_url:
                err(f"[Invariant 1] {pid}: registry manifest_url={reg_item['manifest_url']!r} != {expected_url!r}")
            if reg_item["manifest_sha256"] != m_sha:
                err(f"[Invariant 1] {pid}: registry manifest_sha256 mismatch")

        manifest = json.loads(m_path.read_text(encoding="utf-8"))
        for e in validators["manifest"].iter_errors(manifest):
            err(f"[Schema {pid}/manifest.json] {list(e.path)}: {e.message}")

        # Verify shards exist, sha256, size_bytes, and schema validation
        sum_shard_bytes = 0
        pack_wordbooks: List[Dict[str, Any]] = []
        pack_entries: List[Dict[str, Any]] = []
        pack_sentences: List[Dict[str, Any]] = []
        pack_drills: List[Dict[str, Any]] = []
        pack_punct_drills: List[Dict[str, Any]] = []
        pack_dict_drills: List[Dict[str, Any]] = []
        pack_trans_drills: List[Dict[str, Any]] = []
        pack_culture_drills: List[Dict[str, Any]] = []
        pack_passages: List[Dict[str, Any]] = []
        pack_glyphs: Dict[str, Dict[str, Any]] = {}

        for sh in manifest.get("shards", []):
            sh_path = pack_dir / sh["file"]
            if not sh_path.exists():
                err(f"[Invariant 1] {pid}: shard missing {sh['file']}")
                continue
            real_sha, real_size = sha256_file(sh_path)
            if real_sha != sh["sha256"]:
                err(f"[Invariant 1] {pid}/{sh['file']}: sha256 mismatch")
            if real_size != sh["size_bytes"]:
                err(f"[Invariant 1] {pid}/{sh['file']}: size_bytes mismatch ({real_size} != {sh['size_bytes']})")
            sum_shard_bytes += real_size

            kind = sh["kind"]
            if kind in validators:
                data = json.loads(sh_path.read_text(encoding="utf-8"))
                for e in validators[kind].iter_errors(data):
                    err(f"[Schema {pid}/{sh['file']}] {list(e.path)}: {e.message}")
                if kind == "wordbooks":
                    pack_wordbooks.extend(data.get("wordbooks", []))
                elif kind == "entries":
                    pack_entries.extend(data.get("entries", []))
                elif kind == "sentences":
                    pack_sentences.extend(data.get("sentences", []))
                elif kind == "grammar_drills":
                    pack_drills.extend(data.get("drills", []))
                elif kind == "punctuation_drills":
                    pack_punct_drills.extend(data.get("drills", []))
                elif kind == "dictation_drills":
                    pack_dict_drills.extend(data.get("drills", []))
                elif kind == "translation_drills":
                    pack_trans_drills.extend(data.get("drills", []))
                elif kind == "culture_drills":
                    pack_culture_drills.extend(data.get("drills", []))
                elif kind == "passages":
                    pack_passages.extend(data.get("passages", []))
                elif kind == "glyphs_seal":
                    pack_glyphs.update(data.get("glyphs", {}))

        if reg_item and reg_item["total_size_bytes"] != sum_shard_bytes:
            err(f"[Invariant 1] {pid}: registry total_size_bytes ({reg_item['total_size_bytes']}) != sum shards ({sum_shard_bytes})")

        # Verify manifest counts match actual shard contents
        counts = manifest.get("counts", {})
        actual_counts = {
            "wordbooks": len(pack_wordbooks),
            "entries": len(pack_entries),
            "senses": sum(len(x.get("senses", [])) for x in pack_entries),
            "sentences": len(pack_sentences),
            "grammar_drills": len(pack_drills),
            "passages": len(pack_passages),
            "seal_glyphs": len(pack_glyphs),
        }
        for ck, cv in actual_counts.items():
            if counts.get(ck) != cv:
                err(f"[Invariant 1] {pid}: manifest.counts.{ck}={counts.get(ck)} != actual {cv}")
        for opt_ck, opt_cv in (
            ("punctuation_drills", len(pack_punct_drills)),
            ("dictation_drills", len(pack_dict_drills)),
            ("translation_drills", len(pack_trans_drills)),
            ("culture_drills", len(pack_culture_drills)),
        ):
            if opt_ck in counts or opt_cv > 0:
                if counts.get(opt_ck, 0) != opt_cv:
                    err(f"[Invariant 1] {pid}: manifest.counts.{opt_ck}={counts.get(opt_ck)} != actual {opt_cv}")

        # Validate glyphs_seal path_d commands (M/L/Q/C/Z only)
        for gkey, gobj in pack_glyphs.items():
            cmds = set(re.findall(r"[A-Za-z]", gobj.get("path_d", "")))
            bad_cmds = cmds - ALLOWED_SVG_CMDS
            if bad_cmds:
                err(f"[Invariant 3] {pid}/glyphs_seal {gkey}: unsupported SVG commands {sorted(bad_cmds)}")
            if pid == "core-exam-v1":
                core_glyphs[gkey] = gobj

        # Validate entries, etymology branches, DAG sense_graphs, seal_glyph_key, distractors
        for ent in pack_entries:
            eid = ent["entry_id"]
            if eid in core_entries_by_id:
                err(f"[Invariant 3] Duplicate entry_id: {eid}")
            core_entries_by_id[eid] = ent

            branches_by_id = {}
            for b in ent.get("etymology_branches", []):
                bid = b["branch_id"]
                branches_by_id[bid] = b
                skey = b.get("seal_glyph_key")
                if skey is not None and skey not in core_glyphs:
                    err(f"[Invariant 3] {eid}/{bid}: seal_glyph_key {skey} not found in glyphs_seal.json")

            entry_sense_ids: Set[str] = set()
            entry_glosses = {s["gloss"] for s in ent.get("senses", [])}
            for s in ent.get("senses", []):
                sid = s["sense_id"]
                if sid in core_senses_by_id:
                    err(f"[Invariant 3] Duplicate sense_id: {sid}")
                core_senses_by_id[sid] = s
                entry_sense_ids.add(sid)

                bref = branches_by_id.get(s["branch_id"])
                if bref is None:
                    err(f"[Invariant 3] {sid}: branch_id {s['branch_id']} not in entry.etymology_branches")
                elif s["trad_form"] != bref["trad_form"]:
                    err(f"[Invariant 3] {sid}: trad_form {s['trad_form']!r} != branch trad_form {bref['trad_form']!r}")

                # Check distractor collision against same-entry senses
                for d_txt in s.get("extra_distractors", []):
                    for eg in entry_glosses:
                        if d_txt == eg or d_txt in eg or eg in d_txt:
                            err(f"[Invariant 7] {sid}: extra_distractor {d_txt!r} collides with entry gloss {eg!r}")

            # Validate DAG for each branch's sense_graph
            for b in ent.get("etymology_branches", []):
                sg = b.get("sense_graph", {})
                nodes = sg.get("nodes", [])
                edges = sg.get("edges", [])
                nids = [n["id"] for n in nodes]
                if len(nids) != len(set(nids)):
                    err(f"[Invariant 3] {eid}/{b['branch_id']}: duplicate node IDs in sense_graph")
                nid_set = set(nids)
                for n in nodes:
                    nsid = n.get("sense_id")
                    if nsid is not None and nsid not in entry_sense_ids:
                        err(f"[Invariant 3] {eid}/{b['branch_id']}: node {n['id']} references unknown sense_id {nsid}")
                for edge in edges:
                    if edge["from"] not in nid_set or edge["to"] not in nid_set:
                        err(f"[Invariant 3] {eid}/{b['branch_id']}: edge {edge['from']}->{edge['to']} invalid node ref")
                if has_cycle(nids, edges):
                    err(f"[Invariant 3] {eid}/{b['branch_id']}: cycle detected in sense_graph!")

        # Validate sentences
        for sent in pack_sentences:
            sid_s = sent["sentence_id"]
            eid = sent["entry_id"]
            sense_id = sent["sense_id"]
            text = sent["text"]
            st, en = sent["target_span"]

            if eid not in core_entries_by_id:
                err(f"[Invariant 4] {sid_s}: entry_id {eid} not found in core entries")
            if sense_id not in core_senses_by_id:
                err(f"[Invariant 4] {sid_s}: sense_id {sense_id} not found in core senses")
            if not (0 <= st < en <= len(text)):
                err(f"[Invariant 2] {sid_s}: target_span {[st, en]} out of bounds for len={len(text)}")
            elif eid in core_entries_by_id:
                echar = core_entries_by_id[eid]["char"]
                if text[st:en] != echar:
                    err(f"[Invariant 2] {sid_s}: text[{st}:{en}]={text[st:en]!r} != entry.char={echar!r}")

            ctx_py = sent.get("context_pinyin", [])
            for item in ctx_py:
                idx = item["index"]
                if idx < 0 or idx >= len(text) or text[idx] != item["char"]:
                    err(f"[Invariant 2] {sid_s}: context_pinyin index {idx} char {item['char']!r} mismatch in {text!r}")
                check_forbidden_pinyin(text, item["pinyin"], f"sentence {sid_s}")

            tts = sent.get("tts_text", "")
            if not tts:
                err(f"[Invariant 7] {sid_s}: empty tts_text")
            if not ctx_py and tts != text:
                err(f"[Invariant 7] {sid_s}: context_pinyin empty but tts_text ({tts!r}) != text ({text!r})")

        # Validate grammar_drills
        for d in pack_drills:
            did = d["drill_id"]
            core_drills_by_id[did] = d
            stem = d["prompt_sentence"]
            st, en = d["highlight_span"]
            if not (0 <= st < en <= len(stem)):
                err(f"[Invariant 2] {did}: highlight_span {[st, en]} out of bounds for {stem!r}")

            choices = d.get("choices", [])
            c_ids = [c["id"] for c in choices]
            c_texts = [c["text"] for c in choices]
            n_correct = sum(1 for c in choices if c["is_correct"])
            if c_ids != ["A", "B", "C", "D"]:
                err(f"[Invariant 5] {did}: choice IDs {c_ids} != ['A','B','C','D']")
            if len(set(c_texts)) != 4:
                err(f"[Invariant 5] {did}: duplicate choice texts {c_texts}")
            if n_correct != 1:
                err(f"[Invariant 5] {did}: expected 1 is_correct=true, got {n_correct}")

            if d.get("entry_id") and d["entry_id"] not in core_entries_by_id:
                err(f"[Invariant 4] {did}: entry_id {d['entry_id']} not found in core entries")

            ctx_py = d.get("context_pinyin", [])
            for item in ctx_py:
                idx = item["index"]
                if idx < 0 or idx >= len(stem) or stem[idx] != item["char"]:
                    err(f"[Invariant 2] {did}: context_pinyin mismatch at {idx}")
                check_forbidden_pinyin(stem, item["pinyin"], f"drill {did}")
            tts = d.get("tts_text", "")
            if not tts:
                err(f"[Invariant 7] {did}: empty tts_text")
            if not ctx_py and tts != stem:
                err(f"[Invariant 7] {did}: context_pinyin empty but tts_text != prompt_sentence")

        # Validate punctuation_drills (v1.2)
        for pd in pack_punct_drills:
            did = pd["drill_id"]
            if did in core_drills_by_id:
                err(f"[Invariant 3] Duplicate drill_id: {did}")
            core_drills_by_id[did] = pd
            raw = pd["raw_text"]
            punc = pd["punctuated_text"]
            stripped_punc = PUNCT_STRIP_RE.sub("", punc)
            if stripped_punc != raw:
                err(f"[Invariant 2] {did}: raw_text ({raw!r}) != stripped punctuated_text ({stripped_punc!r})")
            breaks = pd.get("break_indices", [])
            if breaks != sorted(set(breaks)):
                err(f"[Invariant 2] {did}: break_indices must be strictly ascending & unique: {breaks}")
            for bk in breaks:
                if not (1 <= bk <= len(raw) - 1):
                    err(f"[Invariant 2] {did}: break index {bk} out of bounds for len={len(raw)}")
            extra_breaks = pd.get("acceptable_extra_breaks", [])
            for eb in extra_breaks:
                if not (1 <= eb <= len(raw) - 1):
                    err(f"[Invariant 2] {did}: acceptable_extra_break {eb} out of bounds")
                if eb in breaks:
                    err(f"[Invariant 2] {did}: acceptable_extra_break {eb} overlaps break_indices")
            cslots = pd.get("candidate_slots", [])
            if cslots:
                if cslots != sorted(set(cslots)):
                    err(f"[Invariant 2] {did}: candidate_slots must be strictly ascending & unique")
                for cs in cslots:
                    if not (1 <= cs <= len(raw) - 1):
                        err(f"[Invariant 2] {did}: candidate_slot {cs} out of bounds")
                if not set(breaks).issubset(set(cslots)):
                    err(f"[Invariant 2] {did}: candidate_slots {cslots} is not a superset of break_indices {breaks}")
            for clue in pd.get("clue_spans", []):
                st, en = clue["span"]
                if not (0 <= st < en <= len(raw)):
                    err(f"[Invariant 2] {did}: clue_span {[st, en]} out of bounds for raw_text len={len(raw)}")
            for item in pd.get("context_pinyin", []):
                idx = item["index"]
                if idx < 0 or idx >= len(raw) or raw[idx] != item["char"]:
                    err(f"[Invariant 2] {did}: context_pinyin mismatch at {idx}")
                check_forbidden_pinyin(raw, item["pinyin"], f"punctuation_drill {did}")
            if not pd.get("tts_text", "").strip():
                err(f"[Invariant 7] {did}: empty tts_text")

        # Validate dictation_drills (v1.2)
        for dd in pack_dict_drills:
            did = dd["drill_id"]
            if did in core_drills_by_id:
                err(f"[Invariant 3] Duplicate drill_id: {did}")
            core_drills_by_id[did] = dd
            qtxt = dd["quote_text"]
            prev_end = -1
            for blk in dd.get("error_prone_blanks", []):
                st, en = blk["span"]
                if not (0 <= st < en <= len(qtxt)):
                    err(f"[Invariant 2] {did}: blank span {[st, en]} out of bounds for quote_text len={len(qtxt)}")
                elif qtxt[st:en] != blk["char"]:
                    err(f"[Invariant 2] {did}: quote_text[{st}:{en}]={qtxt[st:en]!r} != blank.char={blk['char']!r}")
                if st < prev_end:
                    err(f"[Invariant 2] {did}: error_prone_blanks must be sorted and non-overlapping")
                prev_end = en
                if blk["char"] in blk.get("distractors", []):
                    err(f"[Invariant 7] {did}: blank distractor contains target char {blk['char']!r}")
            ctx_py = dd.get("context_pinyin", [])
            for item in ctx_py:
                idx = item["index"]
                if idx < 0 or idx >= len(qtxt) or qtxt[idx] != item["char"]:
                    err(f"[Invariant 2] {did}: context_pinyin mismatch at {idx}")
                check_forbidden_pinyin(qtxt, item["pinyin"], f"dictation_drill {did}")
            tts = dd.get("tts_text", "")
            if not tts:
                err(f"[Invariant 7] {did}: empty tts_text")
            if not ctx_py and tts != qtxt:
                err(f"[Invariant 7] {did}: context_pinyin empty but tts_text ({tts!r}) != quote_text ({qtxt!r})")

        # Validate translation_drills (v1.3.0)
        for td in pack_trans_drills:
            did = td["drill_id"]
            if did in core_drills_by_id:
                err(f"[Invariant 3] Duplicate drill_id: {did}")
            core_drills_by_id[did] = td
            stxt = td["source_text"]
            prev_end = -1
            seen_pids: Set[str] = set()
            for pt in td.get("scoring_points", []):
                pt_id = pt["point_id"]
                if pt_id in seen_pids:
                    err(f"[Invariant 3] {did}: duplicate scoring_point point_id {pt_id!r}")
                seen_pids.add(pt_id)
                st, en = pt["span"]
                if not (0 <= st < en <= len(stxt)):
                    err(f"[Invariant 2] {did}/{pt_id}: span {[st, en]} out of bounds for source_text len={len(stxt)}")
                elif stxt[st:en] != pt["term"]:
                    err(f"[Invariant 2] {did}/{pt_id}: source_text[{st}:{en}]={stxt[st:en]!r} != term={pt['term']!r}")
                if st < prev_end:
                    err(f"[Invariant 2] {did}: scoring_points must be sorted and non-overlapping")
                prev_end = en
                dists = pt.get("distractors", [])
                if len(set(dists)) != 3:
                    err(f"[Invariant 5] {did}/{pt_id}: expected 3 unique distractors, got {dists!r}")
                if pt["correct_translation"] in dists:
                    err(f"[Invariant 7] {did}/{pt_id}: distractor collides with correct_translation {pt['correct_translation']!r}")
            ctx_py = td.get("context_pinyin", [])
            for item in ctx_py:
                idx = item["index"]
                ch = item["char"]
                if idx < 0 or idx + len(ch) > len(stxt) or stxt[idx : idx + len(ch)] != ch:
                    err(f"[Invariant 2] {did}: context_pinyin mismatch at {idx}")
                check_forbidden_pinyin(stxt, item["pinyin"], f"translation_drill {did}")
            tts = td.get("tts_text", "")
            if not tts:
                err(f"[Invariant 7] {did}: empty tts_text")
            if not ctx_py and tts != stxt:
                err(f"[Invariant 7] {did}: context_pinyin empty but tts_text ({tts!r}) != source_text ({stxt!r})")

        # Validate culture_drills (v1.3.0)
        for cd in pack_culture_drills:
            did = cd["drill_id"]
            if did in core_drills_by_id:
                err(f"[Invariant 3] Duplicate drill_id: {did}")
            core_drills_by_id[did] = cd
            ctx_sent = cd.get("context_sentence")
            hl_span = cd.get("highlight_span")
            if hl_span is not None:
                if not ctx_sent:
                    err(f"[Invariant 2] {did}: highlight_span set while context_sentence is null")
                else:
                    st, en = hl_span
                    if not (0 <= st < en <= len(ctx_sent)):
                        err(f"[Invariant 2] {did}: highlight_span {[st, en]} out of bounds for context_sentence len={len(ctx_sent)}")
            opts = cd.get("options", [])
            o_keys = [o["key"] for o in opts]
            o_texts = [o["text"] for o in opts]
            n_correct = sum(1 for o in opts if o["is_correct"])
            if o_keys != ["A", "B", "C", "D"]:
                err(f"[Invariant 5] {did}: option keys {o_keys} != ['A','B','C','D']")
            if len(set(o_texts)) != 4:
                err(f"[Invariant 5] {did}: duplicate option texts {o_texts}")
            if n_correct != 1:
                err(f"[Invariant 5] {did}: expected 1 is_correct=true, got {n_correct}")
            ref_txt = ctx_sent if ctx_sent else cd["term"]
            ctx_py = cd.get("context_pinyin", [])
            for item in ctx_py:
                idx = item["index"]
                ch = item["char"]
                if idx < 0 or idx + len(ch) > len(ref_txt) or ref_txt[idx : idx + len(ch)] != ch:
                    err(f"[Invariant 2] {did}: context_pinyin mismatch at {idx}")
                check_forbidden_pinyin(ref_txt, item["pinyin"], f"culture_drill {did}")
            tts = cd.get("tts_text", "")
            if not tts:
                err(f"[Invariant 7] {did}: empty tts_text")
            if not ctx_py and tts != ref_txt:
                err(f"[Invariant 7] {did}: context_pinyin empty but tts_text ({tts!r}) != ref_txt ({ref_txt!r})")

        # Validate passages & annotations
        for p in pack_passages:
            p_id = p["passage_id"]
            for para in p.get("paragraphs", []):
                ptxt = para["text"]
                for ann in para.get("annotations", []):
                    st, en = ann["span"]
                    if not (0 <= st < en <= len(ptxt)):
                        err(f"[Invariant 2] {p_id} para {para['para_index']}: span {[st, en]} out of bounds")
                    elif ptxt[st:en] != ann["surface"]:
                        err(f"[Invariant 2] {p_id} para {para['para_index']}: span text {ptxt[st:en]!r} != surface {ann['surface']!r}")
                    if ann.get("entry_id") and ann["entry_id"] not in core_entries_by_id:
                        err(f"[Invariant 4] {p_id}: annotation entry_id {ann['entry_id']} missing")
                    if ann.get("sense_id") and ann["sense_id"] not in core_senses_by_id:
                        err(f"[Invariant 4] {p_id}: annotation sense_id {ann['sense_id']} missing")
                    if ann.get("pinyin"):
                        check_forbidden_pinyin(ptxt[max(0, st - 4):min(len(ptxt), en + 4)], ann["pinyin"], f"passage {p_id}")

        # Validate wordbook FK refs
        for wb in pack_wordbooks:
            wid = wb["wordbook_id"]
            for eid in wb.get("entry_ids", []):
                if eid not in core_entries_by_id:
                    err(f"[Invariant 4] {pid}/{wid}: entry_id {eid} not found")
            for did in wb.get("drill_ids", []):
                if did not in core_drills_by_id:
                    err(f"[Invariant 4] {pid}/{wid}: drill_id {did} not found")

    return errors


if __name__ == "__main__":
    errs = validate_all()
    if errs:
        print(f"VALIDATION FAILED with {len(errs)} error(s):")
        for e in errs[:50]:
            print("  ERROR:", e)
        if len(errs) > 50:
            print(f"  ... and {len(errs) - 50} more errors.")
        sys.exit(1)
    print("VALIDATION PASSED: 100% strict Draft 2020-12 schema + all 7 domain invariants OK (0 errors)!")
    sys.exit(0)
