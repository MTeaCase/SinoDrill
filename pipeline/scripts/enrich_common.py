#!/usr/bin/env python3
"""Shared enrichment, pronunciation audit, and strict validation utilities for SinoDrill batches."""

from __future__ import annotations

import json
import re
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

from jsonschema import Draft202012Validator, FormatChecker

ROOT = Path(__file__).resolve().parent.parent.parent
SCHEMA_DIR = ROOT / "public" / "schema"
TASKS_DIR = ROOT / "pipeline" / "work" / "tasks"
ENRICHED_DIR = ROOT / "pipeline" / "work" / "enriched"
JUDGED_DIR = ROOT / "pipeline" / "work" / "judged"
OVERRIDES_MAINLAND = ROOT / "pipeline" / "curriculum" / "mainland_pronunciation_overrides.json"
GLYPHS_SEAL_FILE = ROOT / "public" / "packs" / "core-exam-v1" / "glyphs_seal.json"

# Extra homophone substitutions for TTS when context_pinyin has a polyphone
EXTRA_TTS_SUBS: Dict[Tuple[str, str], str] = {
    ("乘", "shèng"): "胜",
    ("汤", "shāng"): "商",
    ("说", "shuì"): "税",
    ("期", "jī"): "基",
    ("奇", "jī"): "基",
    ("亟", "qì"): "气",
    ("少", "shào"): "绍",
    ("属", "shǔ"): "暑",
    ("解", "xiè"): "谢",
    ("归", "kuì"): "馈",
    ("信", "shēn"): "申",
    ("兴", "xìng"): "幸",
    ("行", "háng"): "航",
    ("遗", "yí"): "仪",
    ("间", "jiàn"): "见",
    ("见", "xiàn"): "现",
    ("内", "nà"): "纳",
    ("王", "wàng"): "旺",
    ("度", "duó"): "夺",
    ("从", "zòng"): "纵",
    ("朝", "zhāo"): "招",
    ("朝", "cháo"): "潮",
    ("女", "rǔ"): "汝",
    ("知", "zhì"): "智",
    ("被", "pī"): "披",
    ("要", "yāo"): "邀",
    ("反", "fǎn"): "返",
    ("亡", "wú"): "无",
    ("距", "jù"): "拒",
    ("倍", "bèi"): "背",
    ("卒", "cù"): "猝",
    ("罢", "pí"): "疲",
    ("曾", "zēng"): "增",
    ("衡", "héng"): "横",
    ("属", "zhǔ"): "嘱",
    ("识", "zhì"): "志",
    ("语", "yù"): "玉",
    ("食", "sì"): "饲",
    ("遗", "wèi"): "卫",
    ("雨", "yù"): "玉",
    ("衣", "yì"): "意",
    ("妻", "qì"): "气",
    ("好", "hào"): "号",
    ("恶", "wū"): "乌",
    ("恶", "wù"): "务",
    ("数", "shuò"): "硕",
    ("数", "cù"): "促",
    ("鲜", "xiǎn"): "显",
    ("胜", "shēng"): "生",
    ("相", "xiàng"): "像",
    ("与", "yù"): "玉",
    ("与", "yú"): "于",
    ("为", "wèi"): "卫",
    ("强", "qiǎng"): "抢",
    ("长", "zhǎng"): "掌",
    ("分", "fèn"): "奋",
    ("乐", "yuè"): "悦",
    ("乐", "yào"): "要",
    ("乡", "xiàng"): "向",
}


def load_pronunciation_config() -> Tuple[List[Dict[str, Any]], List[Dict[str, Any]], Dict[Tuple[str, str], str]]:
    data = json.loads(OVERRIDES_MAINLAND.read_text(encoding="utf-8"))
    guards = data.get("taiwan_vs_mainland_guards", [])
    rules = data.get("tongjia_and_podu_rules", [])
    tts_map = dict(EXTRA_TTS_SUBS)
    for r in rules:
        tts_map[(r["char"], r["pinyin"])] = r["tts_sub"]
    return guards, rules, tts_map


def rebuild_tts_from_cp(text: str, cp: List[Dict[str, Any]], tts_map: Dict[Tuple[str, str], str]) -> str:
    if not cp:
        return text
    chars = list(text)
    for item in cp:
        idx = item["index"]
        ch = item["char"]
        py = item["pinyin"]
        if 0 <= idx < len(chars) and chars[idx] == ch:
            sub = tts_map.get((ch, py))
            if sub and len(sub) == 1:
                chars[idx] = sub
    return "".join(chars)


def auto_fix_sentence_pronunciation(
    sent_obj: Dict[str, Any],
    sense_obj: Dict[str, Any],
    entry_char: str,
    guards: List[Dict[str, Any]],
    rules: List[Dict[str, Any]],
    tts_map: Dict[Tuple[str, str], str],
    issues: List[Dict[str, Any]],
) -> None:
    text = sent_obj["text"]
    st, en = sent_obj["target_span"]
    cp_by_idx: Dict[int, Dict[str, Any]] = {}
    for item in sent_obj.get("context_pinyin", []):
        idx = item["index"]
        if 0 <= idx < len(text) and text[idx] == item["char"]:
            cp_by_idx[idx] = dict(item)

    added = False

    # 1. Check rules examples
    for r in rules:
        for ex in r.get("examples", []):
            if ex in text:
                pos = text.index(ex)
                ch = r["char"]
                if ch in ex:
                    cidx = pos + ex.index(ch)
                    if cidx not in cp_by_idx:
                        cp_by_idx[cidx] = {
                            "index": cidx,
                            "char": ch,
                            "pinyin": r["pinyin"],
                            "note": r["trigger_tags"][0] if r.get("trigger_tags") else "podu",
                        }
                        added = True

    # 2. Check taiwan_vs_mainland_guards
    for g in guards:
        for m in re.finditer(g["pattern"], text):
            gchar = g["char"]
            if len(gchar) == 1:
                for offset, c in enumerate(m.group(0)):
                    if c == gchar:
                        cidx = m.start() + offset
                        if cidx not in cp_by_idx:
                            cp_by_idx[cidx] = {
                                "index": cidx,
                                "char": gchar,
                                "pinyin": g["mainland_pinyin"],
                                "note": g["note"],
                            }
                            added = True

    # 3. Check specific target polyphone readings from sense_obj
    sp = sense_obj["pinyin"]
    if len(entry_char) == 1 and (entry_char, sp) in {
        ("乘", "shèng"), ("说", "shuì"), ("说", "yuè"), ("汤", "shāng"),
        ("期", "jī"), ("奇", "jī"), ("亟", "qì"), ("间", "jiàn"),
        ("见", "xiàn"), ("内", "nà"), ("属", "zhǔ"), ("数", "shuò"),
        ("数", "cù"), ("少", "shào"), ("恶", "wū"), ("恶", "wù"),
        ("王", "wàng"), ("遗", "wèi"), ("亡", "wú"), ("被", "pī"),
        ("要", "yāo"), ("知", "zhì"), ("卒", "cù"), ("曾", "zēng"),
        ("归", "kuì"), ("解", "xiè"), ("识", "zhì"), ("信", "shēn"),
        ("与", "yù"), ("与", "yú"), ("从", "zòng"),
    }:
        if st not in cp_by_idx:
            cp_by_idx[st] = {
                "index": st,
                "char": entry_char,
                "pinyin": sp,
                "note": f"podu:{entry_char}（{sense_obj['gloss']}）",
            }
            added = True

    # 4. Special multi-occurrence patterns in classical texts
    for pat, sub_char, py, note in [
        ("汤汤", "汤", "shāng", "podu:汤，水势浩大"),
        ("千乘", "乘", "shèng", "podu:乘，古时四马一车为一乘"),
        ("万乘", "乘", "shèng", "podu:乘，古时四马一车为一乘"),
        ("独骑", "骑", "qí", "大陆统编版教材已按现行普通话审音统读 qí"),
        ("车骑", "骑", "qí", "大陆统编版教材已按现行普通话审音统读 qí"),
        ("说怿女美", "女", "rǔ", "tongjia:女→汝"),
        ("忖度之", "度", "duó", "podu:度，估计"),
        ("乡时之士", "乡", "xiàng", "tongjia:乡→向"),
    ]:
        for m in re.finditer(pat, text):
            for off, c in enumerate(m.group(0)):
                if c == sub_char:
                    cidx = m.start() + off
                    if cidx not in cp_by_idx:
                        cp_by_idx[cidx] = {
                            "index": cidx,
                            "char": sub_char,
                            "pinyin": py,
                            "note": note,
                        }
                        added = True

    cp_list = [cp_by_idx[k] for k in sorted(cp_by_idx.keys())]
    sent_obj["context_pinyin"] = cp_list
    new_tts = rebuild_tts_from_cp(text, cp_list, tts_map)
    if added or sent_obj.get("tts_text", "") != new_tts:
        if cp_list:
            sent_obj["tts_text"] = new_tts
        else:
            sent_obj["tts_text"] = text
        if added:
            issues.append({
                "severity": "error",
                "target_type": "sentence",
                "target_id": sent_obj["sentence_id"],
                "rule": "podu_or_tongjia_tts_fix",
                "message": f"自动补全 {sent_obj['sentence_id']} 的 context_pinyin 与 tts_text 破读/通假替字。",
                "auto_fixed": True,
            })


def validate_enriched_batch(batch_num: int) -> List[str]:
    enriched = json.loads((ENRICHED_DIR / f"batch_{batch_num:03d}.json").read_text(encoding="utf-8"))
    task = json.loads((TASKS_DIR / f"batch_{batch_num:03d}.json").read_text(encoding="utf-8"))
    guards, _, _ = load_pronunciation_config()
    core_glyphs = json.loads(GLYPHS_SEAL_FILE.read_text(encoding="utf-8")).get("glyphs", {}) if GLYPHS_SEAL_FILE.exists() else {}

    ent_val = Draft202012Validator(json.loads((SCHEMA_DIR / "entries.schema.json").read_text(encoding="utf-8")), format_checker=FormatChecker())
    sent_val = Draft202012Validator(json.loads((SCHEMA_DIR / "sentences.schema.json").read_text(encoding="utf-8")), format_checker=FormatChecker())

    errors: List[str] = []
    for e in ent_val.iter_errors({"schema_version": 1, "entries": enriched["entries"]}):
        errors.append(f"[Schema entries] {list(e.path)}: {e.message}")
    for e in sent_val.iter_errors({"schema_version": 1, "sentences": enriched["sentences"]}):
        errors.append(f"[Schema sentences] {list(e.path)}: {e.message}")

    cand_texts = {item["entry_id"]: {c["text"] for c in item["candidate_sentences"]} for item in task["items"]}

    def has_cycle(nids: List[str], edges: List[Dict[str, Any]]) -> bool:
        adj: Dict[str, List[str]] = {n: [] for n in nids}
        for ed in edges:
            adj.setdefault(ed["from"], []).append(ed["to"])
        color = {n: 0 for n in nids}
        def dfs(u: str) -> bool:
            color[u] = 1
            for v in adj.get(u, []):
                if color.get(v, 0) == 1 or (color.get(v, 0) == 0 and dfs(v)):
                    return True
            color[u] = 2
            return False
        return any(color[n] == 0 and dfs(n) for n in nids)

    entries_by_id = {}
    for ent in enriched["entries"]:
        eid = ent["entry_id"]
        entries_by_id[eid] = ent
        branches = {b["branch_id"]: b for b in ent["etymology_branches"]}
        for b in ent["etymology_branches"]:
            if b["seal_glyph_key"] is not None and core_glyphs and b["seal_glyph_key"] not in core_glyphs:
                errors.append(f"[Seal] {eid}/{b['branch_id']}: {b['seal_glyph_key']} missing")
        glosses = {s["gloss"] for s in ent["senses"]}
        e_sids = set()
        for s in ent["senses"]:
            sid = s["sense_id"]
            e_sids.add(sid)
            if s["branch_id"] not in branches or s["trad_form"] != branches[s["branch_id"]]["trad_form"]:
                errors.append(f"[Branch] {sid} branch/trad_form mismatch")
            for d in s["extra_distractors"]:
                for g in glosses:
                    if d == g or d in g or g in d:
                        errors.append(f"[Distractor] {sid}: {d!r} collides with {g!r}")
        for b in ent["etymology_branches"]:
            sg = b["sense_graph"]
            nids = [n["id"] for n in sg["nodes"]]
            if len(nids) != len(set(nids)):
                errors.append(f"[DAG] {eid}/{b['branch_id']}: duplicate node IDs")
            for n in sg["nodes"]:
                if n["sense_id"] is not None and n["sense_id"] not in e_sids:
                    errors.append(f"[DAG] {eid}/{b['branch_id']}: unknown sense_id {n['sense_id']}")
            for ed in sg["edges"]:
                if ed["from"] not in nids or ed["to"] not in nids:
                    errors.append(f"[DAG] {eid}/{b['branch_id']}: invalid edge {ed}")
            if has_cycle(nids, sg["edges"]):
                errors.append(f"[DAG] {eid}/{b['branch_id']}: cycle detected")

    for sent in enriched["sentences"]:
        sid = sent["sentence_id"]
        eid = sent["entry_id"]
        txt = sent["text"]
        if txt not in cand_texts.get(eid, set()):
            errors.append(f"[Verbatim] {sid}: text not verbatim in candidate_sentences")
        st, en = sent["target_span"]
        if not (0 <= st < en <= len(txt)) or txt[st:en] != entries_by_id[eid]["char"]:
            errors.append(f"[Span] {sid}: target_span {[st, en]} mismatch")
        cp = sent["context_pinyin"]
        for item in cp:
            idx = item["index"]
            if idx < 0 or idx >= len(txt) or txt[idx] != item["char"]:
                errors.append(f"[ContextPinyin] {sid}: index {idx} char {item['char']!r} mismatch")
            for g in guards:
                if re.search(g["pattern"], txt):
                    for fb in g.get("forbidden_pinyins", []):
                        if fb in item["pinyin"]:
                            errors.append(f"[MainlandGuard] {sid}: forbidden {fb!r}")
        if not sent["tts_text"] or (not cp and sent["tts_text"] != txt):
            errors.append(f"[TTS] {sid}: tts_text invalid")

    return errors
