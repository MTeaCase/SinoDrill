#!/usr/bin/env python3
"""Build SinoDrill Extra Full Lexicon Pack: public/packs/extra-shuowen-dict-v1/.

Sources (100% clean-licensed & already in pipeline/):
  - pipeline/sources/shuowen/data/*.json (Apache-2.0, all 9,833 entries: raw text,
    fanqie pronunciation, radical, components, and Duan Yucai duan_notes summaries)
  - public/packs/textbook-*/passages.json (all 11 TongBian volumes, 5,590 annotations)
  - public/packs/core-exam-v1/entries_*.json (deduplicated against the 274 core words)

Design Constraints:
  - NO Small Seal SVGs included (seal_glyph_key: null, no glyphs_seal.json shard)
    to keep pack size lightweight for fast on-demand download & Git/EdgeOne/R2 hosting.
  - All extra entries have wordbook_ids = [] so they power millisecond FTS5 lookup
    and tap-to-lookup inside passages without polluting FSRS exam wordbook queues.
  - Entry shards capped at 800 entries/file (~0.7–0.9 MB/shard, <= 1.5 MB).
"""

from __future__ import annotations

import glob
import hashlib
import json
import re
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional, Set, Tuple

import opencc
from pypinyin import Style, pinyin as get_pinyin

ROOT = Path(__file__).resolve().parent.parent.parent
PIPELINE_DIR = ROOT / "pipeline"
SHUOWEN_DATA_DIR = PIPELINE_DIR / "sources" / "shuowen" / "data"
OVERRIDES_MAINLAND = PIPELINE_DIR / "curriculum" / "mainland_pronunciation_overrides.json"
PACKS_OUT = ROOT / "public" / "packs"

CC_T2S = opencc.OpenCC("t2s")
CC_S2T = opencc.OpenCC("s2t")

STAGE_TAG_ORDER = [
    "junior", "senior",
    "g7a", "g7b", "g8a", "g8b", "g9a", "g9b",
    "hs_req1", "hs_req2", "hs_opt1", "hs_opt2", "hs_opt3",
]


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


def clean_ascii_slug(text: str, fallback_pinyin: str = "") -> str:
    parts = get_pinyin(text, style=Style.NORMAL, errors="ignore")
    raw = "".join(p[0] for p in parts if p)
    if not re.search(r"[a-zA-Z]", raw) and fallback_pinyin:
        raw = fallback_pinyin
    raw = raw.replace("ü", "v").replace("u:", "v")
    cleaned = re.sub(r"[^a-z0-9]+", "", raw.lower())
    return cleaned or "han"


def make_entry_id(char: str, fallback_pinyin: str = "") -> str:
    slug = clean_ascii_slug(char, fallback_pinyin=fallback_pinyin)
    hexes = "_".join(f"{ord(c):04x}" for c in char)
    return f"e_{slug}_{hexes}"


def resolve_tone_pinyin(char: str, raw_full: str = "", raw_ascii: str = "") -> str:
    if raw_full and raw_full.strip():
        return raw_full.strip()
    parts = get_pinyin(char, style=Style.TONE, errors="ignore")
    joined = " ".join(p[0] for p in parts if p and p[0] != char).strip()
    if joined and re.search(r"[a-zA-Zāáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜ]", joined):
        return joined
    if raw_ascii and raw_ascii.strip():
        return raw_ascii.strip()
    return clean_ascii_slug(char)


def to_simp(text: str) -> str:
    """Convert traditional display text to Mainland simplified Chinese."""
    if not text:
        return ""
    return CC_T2S.convert(text)


def extract_shuowen_core_gloss(explanation: str) -> str:
    """Extract concise student-readable simplified gloss from Shuowen explanation."""
    exp = (explanation or "").strip()
    if not exp:
        return "古汉语字源义项"
    # Take first clause before structural glyph breakdown ("从某", "象某", "凡某之属")
    first = re.split(r"[。；;]", exp)[0].strip()
    first = re.split(r"(?:^|[，,])(?:从|從|象|凡|闕|一曰)", first)[0].strip(" ，,。；;：:")
    # Strip trailing classical copula "也" when phrase is >= 2 chars
    if len(first) >= 3 and first.endswith("也"):
        first = first[:-1].strip(" ，,")
    if not first:
        first = re.split(r"[。；;]", exp)[0].strip()
    first = to_simp(first)
    if len(first) > 28:
        first = first[:27] + "…"
    return first or "古汉语字源义项"


def infer_shuowen_pos(gloss: str, explanation: str) -> str:
    txt = f"{gloss} {explanation}"
    if any(k in txt for k in ["之貌", "之皃", "貌。", "色也", "大也", "小也", "高也", "長也", "明也"]):
        return "形容词"
    if any(k in txt for k in ["行也", "走也", "擊也", "取也", "食也", "言也", "視也", "治也", "作也", "起也"]):
        return "动词"
    if any(k in txt for k in ["名。", "鳥也", "獸也", "艸也", "木也", "水也", "山也", "器也", "官也", "國也", "地名", "姓也"]):
        return "名词"
    return "字源"


def summarize_duan_notes(duan_notes: List[Dict[str, Any]], max_chars: int = 120) -> str:
    """Extract a clean, compact Duan Yucai (段玉裁注) summary."""
    chunks: List[str] = []
    total = 0
    for dn in duan_notes[:3]:
        note = (dn.get("note") or "").strip()
        if not note:
            continue
        # Remove overly dense phonetic section markers if at the end
        note = re.sub(r"\s+", " ", note)
        if total + len(note) > max_chars:
            rem = max_chars - total
            if rem >= 15:
                chunks.append(note[: rem - 1].rstrip("，,；;、") + "…")
            break
        chunks.append(to_simp(note))
        total += len(note) + 1
    return " ".join(chunks).strip()


def clean_ann_gloss(raw_gloss: str) -> str:
    g = re.sub(r"\s+", " ", (raw_gloss or "").strip())
    # Strip redundant trailing parenthetical notes when long
    if len(g) > 22:
        short = re.sub(r"（[^）]{8,}）$", "", g).strip()
        if short:
            g = short
    if len(g) > 36:
        g = g[:35] + "…"
    return g or "教材注释义项"


def clean_sentence_text(paragraph: str, local_pos: int, surface_len: int) -> Tuple[str, int]:
    """Extract surrounding classical sentence from paragraph with exact local offset."""
    delims = set("。！？；\n")
    left = local_pos
    while left > 0 and paragraph[left - 1] not in delims:
        left -= 1
    right = local_pos + surface_len
    while right < len(paragraph) and paragraph[right] not in delims:
        right += 1
    if right < len(paragraph) and paragraph[right] in "。！？":
        right += 1
    while left < local_pos and paragraph[left] in ' \t\r\n"“”\'‘’：:':
        left += 1
    sent = paragraph[left:right].strip()
    offset = local_pos - left
    while sent.startswith(('"', "“", "'", "‘")) and offset > 0:
        sent = sent[1:]
        offset -= 1
    while sent.endswith(('"', "”", "'", "’")) and len(sent) > offset + surface_len:
        sent = sent[:-1]
    return sent, offset


def load_pronunciation_guards() -> Tuple[List[Dict[str, Any]], List[Dict[str, Any]]]:
    raw = json.loads(OVERRIDES_MAINLAND.read_text(encoding="utf-8"))
    return raw.get("taiwan_vs_mainland_guards", []), raw.get("tongjia_and_podu_rules", [])


def annotate_tts(
    text: str,
    guards: List[Dict[str, Any]],
    rules: List[Dict[str, Any]],
    target_span: List[int],
    target_char: str,
    target_pinyin: str,
    target_note: str,
    target_grammar_tags: List[str],
) -> Tuple[List[Dict[str, Any]], str]:
    chars = list(text)
    tts_chars = list(text)
    cp_map: Dict[int, Dict[str, Any]] = {}
    same_reading_tongjia_chars = {"倍", "反", "距", "衡"}
    rules_by_char_py = {(r["char"], r["pinyin"]): r for r in rules}

    for g in guards:
        for m in re.finditer(g["pattern"], text):
            start = m.start()
            matched = m.group(0)
            g_char = g["char"]
            pos_in_match = matched.find(g_char)
            if pos_in_match < 0:
                continue
            abs_idx = start + pos_in_match
            pinyins = g["mainland_pinyin"].split()
            tts_rep = g.get("tts_replace")
            for offset, ch in enumerate(g_char):
                idx = abs_idx + offset
                if idx < len(chars) and chars[idx] == ch:
                    py = pinyins[offset] if offset < len(pinyins) else pinyins[0]
                    cp_map[idx] = {
                        "index": idx,
                        "char": ch,
                        "pinyin": py,
                        "note": g.get("note", "统编版教材审定读音"),
                    }
                    if tts_rep and offset < len(tts_rep):
                        tts_chars[idx] = tts_rep[offset]

    for r in rules:
        r_char = r["char"]
        r_py = r["pinyin"]
        r_sub = r["tts_sub"]
        r_note = "、".join(r.get("trigger_tags", [])) or "文言破读/通假音"
        for ex in r.get("examples", []):
            ex_pos = text.find(ex)
            if ex_pos >= 0:
                if (
                    target_span[0] >= ex_pos
                    and target_span[1] <= ex_pos + len(ex)
                    and text[target_span[0]:target_span[1]] == r_char
                ):
                    idx = target_span[0]
                else:
                    rel = ex.rfind(r_char) if ex.count(r_char) > 1 else ex.find(r_char)
                    if rel < 0:
                        continue
                    idx = ex_pos + rel
                if idx not in cp_map and idx < len(chars) and chars[idx] == r_char:
                    cp_map[idx] = {"index": idx, "char": r_char, "pinyin": r_py, "note": r_note}
                    tts_chars[idx] = r_sub

    if len(target_char) == 1:
        t_idx = target_span[0]
        rule = rules_by_char_py.get((target_char, target_pinyin))
        if rule and t_idx < len(chars) and chars[t_idx] == target_char and t_idx not in cp_map:
            is_tongjia_only = all(t.startswith("tongjia:") for t in rule.get("trigger_tags", []))
            has_tongjia_ctx = (
                "tongjia" in target_grammar_tags
                or any(k in target_note for k in ("通'", "通“", "同“", "通\""))
            )
            if (target_char in same_reading_tongjia_chars or is_tongjia_only) and not has_tongjia_ctx:
                rule = None
            if rule:
                cp_map[t_idx] = {
                    "index": t_idx,
                    "char": target_char,
                    "pinyin": rule["pinyin"],
                    "note": target_note or ("、".join(rule.get("trigger_tags", [])) or "文言破读/通假音"),
                }
                tts_chars[t_idx] = rule["tts_sub"]

    return [cp_map[i] for i in sorted(cp_map.keys())], "".join(tts_chars)


def sanitize_grammar_tags(raw_tags: List[str]) -> List[str]:
    out: List[str] = []
    seen: Set[str] = set()
    for t in raw_tags or []:
        if re.fullmatch(r"[a-z][a-z0-9_]*", t) and t not in seen:
            seen.add(t)
            out.append(t)
    return out


def sort_stage_tags(tags: Set[str]) -> List[str]:
    order = {t: i for i, t in enumerate(STAGE_TAG_ORDER)}
    return sorted(tags, key=lambda t: (order.get(t, 999), t))


def build_extra_shuowen_pack(
    core_chars: Optional[Set[str]] = None,
    built_at: Optional[str] = None,
) -> Dict[str, Any]:
    """Compile public/packs/extra-shuowen-dict-v1/ and return its registry entry + summary."""
    if core_chars is None:
        core_chars = set()
        for fp in sorted(glob.glob(str(PACKS_OUT / "core-exam-v1" / "entries_*.json"))):
            data = json.loads(Path(fp).read_text(encoding="utf-8"))
            for ent in data.get("entries", []):
                core_chars.add(ent["char"])

    if not built_at:
        built_at = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

    guards, pron_rules = load_pronunciation_guards()
    forbidden_by_pattern = [(g["pattern"], set(g.get("forbidden_pinyins", [])), g["mainland_pinyin"]) for g in guards]

    # 1. Load all 9,833 Apache-2.0 Shuowen entries grouped by simplified char
    shuowen_by_simp: Dict[str, List[Dict[str, Any]]] = {}
    shuowen_count = 0
    for fp in sorted(SHUOWEN_DATA_DIR.glob("*.json")):
        raw = json.loads(fp.read_text(encoding="utf-8"))
        shuowen_count += 1
        wh = (raw.get("wordhead") or "").strip()
        if not wh or not (1 <= len(wh) <= 4):
            continue
        simp = CC_T2S.convert(wh).strip()
        if not simp or not (1 <= len(simp) <= 4):
            continue
        if simp in core_chars:
            continue
        shuowen_by_simp.setdefault(simp, []).append(raw)

    # Sort each group deterministically by original Shuowen id
    for simp in shuowen_by_simp:
        shuowen_by_simp[simp].sort(key=lambda r: int(r["id"]) if str(r.get("id", "")).isdigit() else 999999)

    # 2. Aggregate all 11 TongBian textbook annotations (5,590+) for non-core surfaces
    ann_groups: Dict[str, List[Dict[str, Any]]] = {}
    for pfile in sorted(glob.glob(str(PACKS_OUT / "textbook-*" / "passages.json"))):
        pdata = json.loads(Path(pfile).read_text(encoding="utf-8"))
        for psg in pdata.get("passages", []):
            vol = psg["textbook_volume"]
            stage = psg["stage"]
            work = psg["title"]
            author = psg.get("author")
            dynasty = psg.get("dynasty")
            for para in psg.get("paragraphs", []):
                ptxt = para["text"]
                for ann in para.get("annotations", []):
                    surf = (ann.get("surface") or "").strip()
                    if not (1 <= len(surf) <= 4):
                        continue
                    if surf in core_chars:
                        continue
                    # Skip punctuation-only or non-CJK artifacts
                    if re.search(r"[\s，。！？；：、“”‘’（）()《》【】—…·,.!?;:\"'0-9a-zA-Z]", surf):
                        continue
                    st, en = ann["span"]
                    sent_txt, s_off = clean_sentence_text(ptxt, st, len(surf))
                    ann_groups.setdefault(surf, []).append({
                        "surface": surf,
                        "gloss_raw": (ann.get("gloss") or "").strip(),
                        "gloss": clean_ann_gloss(ann.get("gloss") or ""),
                        "pinyin": (ann.get("pinyin") or "").strip(),
                        "grammar_tags": sanitize_grammar_tags(ann.get("grammar_tags") or []),
                        "vol": vol,
                        "stage": stage,
                        "work": work,
                        "author": author,
                        "dynasty": dynasty,
                        "sent_txt": sent_txt,
                        "s_off": s_off,
                    })

    # 3. Build unified non-core entries + textbook context sentences
    all_surfaces = sorted(
        set(shuowen_by_simp.keys()) | set(ann_groups.keys()),
        key=lambda s: (0 if s in ann_groups else 1, len(s), [ord(c) for c in s]),
    )

    entries_out: List[Dict[str, Any]] = []
    sentences_out: List[Dict[str, Any]] = []
    used_entry_ids: Set[str] = set()
    used_sent_ids: Set[str] = set()
    duan_summary_count = 0

    for surface in all_surfaces:
        sw_recs = shuowen_by_simp.get(surface, [])
        tb_anns = ann_groups.get(surface, [])
        fallback_py = sw_recs[0].get("pinyin", "") if sw_recs else ""
        eid = make_entry_id(surface, fallback_pinyin=fallback_py)
        if eid in used_entry_ids:
            continue
        used_entry_ids.add(eid)
        eid_body = eid[2:]  # strip "e_"

        is_compound = len(surface) > 1
        category = "compound" if is_compound else "shici"
        radical = (sw_recs[0].get("radical") or "").strip() if sw_recs else ""
        if not radical and len(surface) == 1:
            radical = surface
        comps = [c for c in (sw_recs[0].get("components") or []) if c] if sw_recs else []
        ids_decomp = "".join(comps) if comps else ""

        stage_set: Set[str] = set()
        for ta in tb_anns:
            stage_set.add(ta["stage"])
            stage_set.add(ta["vol"])
        if not stage_set:
            stage_set.update(["junior", "senior"])

        branches: List[Dict[str, Any]] = []
        senses: List[Dict[str, Any]] = []
        sense_seq = 0
        sent_seq = 0

        # Deduplicate branches by trad_form
        branches_by_trad: Dict[str, Dict[str, Any]] = {}

        if sw_recs:
            for b_idx, rec in enumerate(sw_recs, start=1):
                wh = rec["wordhead"].strip()
                if len(wh) > 4:
                    wh = wh[:4]
                if wh in branches_by_trad:
                    # Merge duplicate explanation under existing trad_form branch if needed
                    continue
                bid = f"b_{eid_body}_{len(branches_by_trad) + 1}"
                pron = (rec.get("pronunciation") or "").strip()
                expl = (rec.get("explanation") or "").strip()
                sw_raw = f"{wh}（{pron}）：{expl}" if pron else f"{wh}：{expl}"
                duan_sum = summarize_duan_notes(rec.get("duan_notes") or [])
                if duan_sum:
                    duan_summary_count += 1
                plain_parts = []
                if pron:
                    plain_parts.append(f"反切：{pron}")
                if rec.get("radical"):
                    plain_parts.append(f"部首：{rec['radical']}")
                if rec.get("components"):
                    plain_parts.append(f"构形部件：{'、'.join(rec['components'])}")
                if duan_sum:
                    plain_parts.append(f"段注摘要：{duan_sum}")
                sw_plain = to_simp("；".join(plain_parts) if plain_parts else f"《说文》本义：{expl}")

                root_gloss = extract_shuowen_core_gloss(expl)
                sense_seq += 1
                sid = f"s_{eid_body}_{sense_seq:02d}"
                py_tone = resolve_tone_pinyin(surface, rec.get("pinyin_full", ""), rec.get("pinyin", ""))
                pos = infer_shuowen_pos(root_gloss, expl)

                sense_obj = {
                    "sense_id": sid,
                    "branch_id": bid,
                    "trad_form": wh,
                    "pinyin": py_tone,
                    "pos": pos,
                    "gloss": root_gloss,
                    "textbook_gloss_align": "",
                    "stage_tags": sort_stage_tags(stage_set),
                    "grammar_tags": [],
                    "mnemonic_tip": to_simp(f"《说文》：{expl[:60]}") if expl else "",
                    "extra_distractors": [],
                    "conflict_group": None,
                    "verified": True,
                }
                senses.append(sense_obj)

                nodes = [
                    {
                        "id": "n_root",
                        "label": root_gloss[:12],
                        "sense_id": sid,
                        "node_type": "root",
                        "tier": 0,
                    }
                ]
                edges: List[Dict[str, Any]] = []
                ext_sum = to_simp(f"本义为「{root_gloss}」（{sw_raw[:45]}）。")
                if duan_sum:
                    ext_sum += f"段注：{duan_sum[:55]}"

                br_obj = {
                    "branch_id": bid,
                    "trad_form": wh,
                    "seal_glyph_key": None,
                    "shuowen_raw": sw_raw,
                    "shuowen_plain": sw_plain,
                    "extension_summary": ext_sum,
                    "sense_graph": {"nodes": nodes, "edges": edges},
                }
                branches.append(br_obj)
                branches_by_trad[wh] = br_obj
        else:
            # Non-Shuowen character or TongBian compound
            trad = CC_S2T.convert(surface).strip()
            if not trad or len(trad) > 4:
                trad = surface
            bid = f"b_{eid_body}_1"
            sw_plain = (
                "统编版初高中教材课内重点文言复音词（含古今异义与固定结构）。"
                if is_compound
                else "统编版初高中教材课内注释高频单字。"
            )
            br_obj = {
                "branch_id": bid,
                "trad_form": trad,
                "seal_glyph_key": None,
                "shuowen_raw": "",
                "shuowen_plain": sw_plain,
                "extension_summary": "依据统编版初高中教材课下注释聚合词义与例证。",
                "sense_graph": {"nodes": [], "edges": []},
            }
            branches.append(br_obj)
            branches_by_trad[trad] = br_obj

        # Attach aggregated TongBian textbook senses & sentences
        if tb_anns:
            # Group textbook annotations by cleaned gloss
            by_gloss: Dict[str, List[Dict[str, Any]]] = {}
            for ta in tb_anns:
                by_gloss.setdefault(ta["gloss"], []).append(ta)

            default_branch = branches[0]
            for g_idx, (t_gloss, group) in enumerate(by_gloss.items()):
                # Check if gloss already mirrors existing root sense closely
                target_sense: Optional[Dict[str, Any]] = None
                for ex_s in senses:
                    if ex_s["gloss"] == t_gloss:
                        target_sense = ex_s
                        break

                if target_sense is None:
                    sense_seq += 1
                    sid = f"s_{eid_body}_{sense_seq:02d}"
                    ann_py = next((x["pinyin"] for x in group if x["pinyin"]), "")
                    if not ann_py:
                        ann_py = resolve_tone_pinyin(surface)
                    # Guard against Taiwan forbidden pinyin
                    sample_ctx = group[0]["sent_txt"]
                    for pat, fset, mainland_py in forbidden_by_pattern:
                        if re.search(pat, sample_ctx) and ann_py in fset:
                            ann_py = mainland_py
                    gtags_merged: List[str] = []
                    gseen: Set[str] = set()
                    for x in group:
                        for gt in x["grammar_tags"]:
                            if gt not in gseen:
                                gseen.add(gt)
                                gtags_merged.append(gt)
                    s_stages = sort_stage_tags({x["stage"] for x in group} | {x["vol"] for x in group})
                    works_preview = "、".join(dict.fromkeys(f"《{x['work']}》" for x in group[:3]))
                    pos = "词语" if is_compound else infer_shuowen_pos(t_gloss, t_gloss)
                    if "gujin_yiyi" in gtags_merged and is_compound:
                        pos = "古今异义"
                    elif "tongjia" in gtags_merged:
                        pos = "通假"

                    target_sense = {
                        "sense_id": sid,
                        "branch_id": default_branch["branch_id"],
                        "trad_form": default_branch["trad_form"],
                        "pinyin": ann_py,
                        "pos": pos,
                        "gloss": t_gloss,
                        "textbook_gloss_align": group[0]["gloss_raw"][:100],
                        "stage_tags": s_stages,
                        "grammar_tags": gtags_merged,
                        "mnemonic_tip": f"统编版教材出处：{works_preview}",
                        "extra_distractors": [],
                        "conflict_group": None,
                        "verified": True,
                    }
                    senses.append(target_sense)

                    sg = default_branch["sense_graph"]
                    if not sg["nodes"]:
                        sg["nodes"].append({
                            "id": "n_root",
                            "label": t_gloss[:12],
                            "sense_id": sid,
                            "node_type": "root",
                            "tier": 0,
                        })
                    else:
                        nid = f"n_tb_{g_idx + 1}"
                        sg["nodes"].append({
                            "id": nid,
                            "label": t_gloss[:12],
                            "sense_id": sid,
                            "node_type": "extended",
                            "tier": 1,
                        })
                        sg["edges"].append({
                            "from": sg["nodes"][0]["id"],
                            "to": nid,
                            "relation": "extension",
                            "label": "教材义项",
                        })
                else:
                    if not target_sense["textbook_gloss_align"]:
                        target_sense["textbook_gloss_align"] = group[0]["gloss_raw"][:100]

                # Attach up to 2 textbook sentences for this sense
                added_for_sense = 0
                seen_sent_texts: Set[str] = set()
                for x in group:
                    if added_for_sense >= 2:
                        break
                    stxt = x["sent_txt"]
                    soff = x["s_off"]
                    if stxt in seen_sent_texts:
                        continue
                    if not (4 <= len(stxt) <= 45):
                        continue
                    if soff < 0 or soff + len(surface) > len(stxt):
                        continue
                    if stxt[soff:soff + len(surface)] != surface:
                        continue
                    seen_sent_texts.add(stxt)
                    sent_seq += 1
                    sent_id = f"sent_ex_{eid_body}_{sent_seq:02d}"
                    if sent_id in used_sent_ids:
                        continue
                    used_sent_ids.add(sent_id)
                    tspan = [soff, soff + len(surface)]
                    cp_items, tts_txt = annotate_tts(
                        text=stxt,
                        guards=guards,
                        rules=pron_rules,
                        target_span=tspan,
                        target_char=surface,
                        target_pinyin=target_sense["pinyin"],
                        target_note=x["gloss_raw"],
                        target_grammar_tags=target_sense["grammar_tags"],
                    )
                    sentences_out.append({
                        "sentence_id": sent_id,
                        "entry_id": eid,
                        "sense_id": target_sense["sense_id"],
                        "text": stxt,
                        "target_span": tspan,
                        "translation": f"（{x['work']}）{surface}：{x['gloss_raw']}",
                        "source": {
                            "work": x["work"],
                            "author": x["author"],
                            "dynasty": x["dynasty"],
                            "textbook_volume": x["vol"],
                            "is_textbook": True,
                        },
                        "stage_tags": [x["stage"], x["vol"]],
                        "grammar_tags": x["grammar_tags"],
                        "context_pinyin": cp_items,
                        "tts_text": tts_txt,
                        "audio_key": sent_id,
                        "verified": True,
                    })
                    added_for_sense += 1

        if len(tb_anns) > 0 and sw_recs:
            branches[0]["extension_summary"] = (
                f"{branches[0]['extension_summary']} 另聚合统编版教材 {len(senses) - len(sw_recs)} 个高频义项。"
            ).strip()

        entries_out.append({
            "entry_id": eid,
            "char": surface,
            "category": category,
            "stage_tags": sort_stage_tags(stage_set),
            "wordbook_ids": [],
            "radical": radical,
            "ids_decomposition": ids_decomp,
            "etymology_branches": branches,
            "senses": senses,
        })

    # 3.5 Merge AGY (4 Hydrogen) enriched plain-Chinese glosses for 2,570 passage chars
    enriched_ed_dir = PIPELINE_DIR / "work" / "enriched_extra_dict"
    enriched_ed_count = 0
    if enriched_ed_dir.exists():
        entries_by_char: Dict[str, int] = {e["char"]: idx for idx, e in enumerate(entries_out)}
        for bpath in sorted(enriched_ed_dir.glob("ed_batch_*.json")):
            bdata = json.loads(bpath.read_text(encoding="utf-8"))
            for item in bdata.get("entries", []):
                ch = (item.get("char") or "").strip()
                if not ch or ch in core_chars or len(ch) > 4:
                    continue
                plain_senses = item.get("plain_senses") or []
                if not plain_senses:
                    continue
                enriched_ed_count += 1
                plain_etym = to_simp((item.get("shuowen_plain") or "").strip())
                ext_summary = to_simp((item.get("extension_summary") or "").strip())

                if ch in entries_by_char:
                    ent = entries_out[entries_by_char[ch]]
                    eid = ent["entry_id"]
                    eid_body = eid[2:]
                    br0 = ent["etymology_branches"][0]
                    if plain_etym:
                        # Prepend concise plain-Chinese etymology before original fanqie/duan summary
                        if not br0["shuowen_plain"].startswith(plain_etym):
                            br0["shuowen_plain"] = f"{plain_etym}｜{br0['shuowen_plain']}" if br0["shuowen_plain"] else plain_etym
                    if ext_summary:
                        br0["extension_summary"] = ext_summary

                    # Keep existing textbook-aligned senses (they may be referenced by sentences_out!),
                    # and upgrade/append plain-Chinese senses cleanly.
                    existing_glosses = {s["gloss"] for s in ent["senses"]}
                    next_seq = len(ent["senses"])
                    # Upgrade root Shuowen sense gloss to plain Chinese if it has no textbook alignment
                    if ent["senses"] and not ent["senses"][0].get("textbook_gloss_align"):
                        first_ps = plain_senses[0]
                        new_g = to_simp((first_ps.get("gloss") or "").strip())
                        if new_g:
                            ent["senses"][0]["gloss"] = new_g
                            if first_ps.get("pinyin"):
                                ent["senses"][0]["pinyin"] = first_ps["pinyin"].strip()
                            if first_ps.get("pos"):
                                ent["senses"][0]["pos"] = first_ps["pos"].strip()
                            if first_ps.get("mnemonic_tip"):
                                ent["senses"][0]["mnemonic_tip"] = to_simp(first_ps["mnemonic_tip"].strip())
                            if br0["sense_graph"]["nodes"]:
                                br0["sense_graph"]["nodes"][0]["label"] = new_g[:12]
                            existing_glosses.add(new_g)
                            plain_senses = plain_senses[1:]

                    for ps_idx, ps in enumerate(plain_senses):
                        g_txt = to_simp((ps.get("gloss") or "").strip())
                        if not g_txt or g_txt in existing_glosses:
                            continue
                        existing_glosses.add(g_txt)
                        next_seq += 1
                        sid = f"s_{eid_body}_{next_seq:02d}"
                        ent["senses"].append({
                            "sense_id": sid,
                            "branch_id": br0["branch_id"],
                            "trad_form": br0["trad_form"],
                            "pinyin": (ps.get("pinyin") or ent["senses"][0]["pinyin"]).strip(),
                            "pos": (ps.get("pos") or "实词").strip(),
                            "gloss": g_txt,
                            "textbook_gloss_align": "",
                            "stage_tags": ent["stage_tags"],
                            "grammar_tags": sanitize_grammar_tags(ps.get("grammar_tags") or []),
                            "mnemonic_tip": to_simp((ps.get("mnemonic_tip") or "").strip()),
                            "extra_distractors": [],
                            "conflict_group": None,
                            "verified": True,
                        })
                        sg = br0["sense_graph"]
                        if sg["nodes"]:
                            nid = f"n_ed_{next_seq}"
                            sg["nodes"].append({
                                "id": nid,
                                "label": g_txt[:12],
                                "sense_id": sid,
                                "node_type": "extended",
                                "tier": 1,
                            })
                            sg["edges"].append({
                                "from": sg["nodes"][0]["id"],
                                "to": nid,
                                "relation": "extension",
                                "label": "引申",
                            })
                else:
                    # Add missing passage character (431 post-Han / non-Shuowen chars)
                    eid = make_entry_id(ch, fallback_pinyin=(plain_senses[0].get("pinyin") or ""))
                    if eid in used_entry_ids:
                        continue
                    used_entry_ids.add(eid)
                    eid_body = eid[2:]
                    trad = (item.get("trad_form") or CC_S2T.convert(ch)).strip()[:4] or ch
                    bid = f"b_{eid_body}_1"
                    new_senses: List[Dict[str, Any]] = []
                    sg_nodes: List[Dict[str, Any]] = []
                    sg_edges: List[Dict[str, Any]] = []
                    seen_g: Set[str] = set()
                    for idx_ps, ps in enumerate(plain_senses):
                        g_txt = to_simp((ps.get("gloss") or "").strip())
                        if not g_txt or g_txt in seen_g:
                            continue
                        seen_g.add(g_txt)
                        sid = f"s_{eid_body}_{len(new_senses) + 1:02d}"
                        py_val = (ps.get("pinyin") or resolve_tone_pinyin(ch)).strip()
                        new_senses.append({
                            "sense_id": sid,
                            "branch_id": bid,
                            "trad_form": trad,
                            "pinyin": py_val,
                            "pos": (ps.get("pos") or "实词").strip(),
                            "gloss": g_txt,
                            "textbook_gloss_align": "",
                            "stage_tags": ["junior", "senior"],
                            "grammar_tags": sanitize_grammar_tags(ps.get("grammar_tags") or []),
                            "mnemonic_tip": to_simp((ps.get("mnemonic_tip") or "").strip()),
                            "extra_distractors": [],
                            "conflict_group": None,
                            "verified": True,
                        })
                        if idx_ps == 0:
                            sg_nodes.append({
                                "id": "n_root",
                                "label": g_txt[:12],
                                "sense_id": sid,
                                "node_type": "root",
                                "tier": 0,
                            })
                        else:
                            nid = f"n_ed_{idx_ps + 1}"
                            sg_nodes.append({
                                "id": nid,
                                "label": g_txt[:12],
                                "sense_id": sid,
                                "node_type": "extended",
                                "tier": 1,
                            })
                            sg_edges.append({
                                "from": "n_root",
                                "to": nid,
                                "relation": "extension",
                                "label": "引申",
                            })
                    if not new_senses:
                        continue
                    new_ent = {
                        "entry_id": eid,
                        "char": ch,
                        "category": "shici",
                        "stage_tags": ["junior", "senior"],
                        "wordbook_ids": [],
                        "radical": (item.get("radical") or ch).strip(),
                        "ids_decomposition": "",
                        "etymology_branches": [
                            {
                                "branch_id": bid,
                                "trad_form": trad,
                                "seal_glyph_key": None,
                                "shuowen_raw": "",
                                "shuowen_plain": plain_etym or f"统编版课文实有常用字，核心义项：{new_senses[0]['gloss']}。",
                                "extension_summary": ext_summary or f"古诗文常用义：{new_senses[0]['gloss']}。",
                                "sense_graph": {"nodes": sg_nodes, "edges": sg_edges},
                            }
                        ],
                        "senses": new_senses,
                    }
                    entries_by_char[ch] = len(entries_out)
                    entries_out.append(new_ent)

    # 4. Write sharded pack files under public/packs/extra-shuowen-dict-v1/
    pack_id = "extra-shuowen-dict-v1"
    pack_dir = PACKS_OUT / pack_id
    # Clean any stale shards from previous builds
    if pack_dir.exists():
        for old in pack_dir.glob("*.json"):
            old.unlink()

    shards: List[Dict[str, Any]] = []
    total_bytes = 0

    wb_sha, wb_size = write_json_lf(pack_dir / "wordbooks.json", {"schema_version": 1, "wordbooks": []})
    shards.append({"kind": "wordbooks", "file": "wordbooks.json", "sha256": wb_sha, "size_bytes": wb_size, "item_count": 0})
    total_bytes += wb_size

    ENTRY_SHARD_SIZE = 800
    for i in range(0, len(entries_out), ENTRY_SHARD_SIZE):
        idx_num = (i // ENTRY_SHARD_SIZE) + 1
        chunk = entries_out[i:i + ENTRY_SHARD_SIZE]
        fname = f"entries_{idx_num:02d}.json"
        sh_sha, sh_size = write_json_lf(
            pack_dir / fname,
            {"schema_version": 1, "shard_id": f"extra_entries_{idx_num:02d}", "entries": chunk},
            compact=True,
        )
        shards.append({"kind": "entries", "file": fname, "sha256": sh_sha, "size_bytes": sh_size, "item_count": len(chunk)})
        total_bytes += sh_size

    SENT_SHARD_SIZE = 500
    for i in range(0, len(sentences_out), SENT_SHARD_SIZE):
        idx_num = (i // SENT_SHARD_SIZE) + 1
        chunk = sentences_out[i:i + SENT_SHARD_SIZE]
        fname = f"sentences_{idx_num:02d}.json"
        sh_sha, sh_size = write_json_lf(
            pack_dir / fname,
            {"schema_version": 1, "shard_id": f"extra_sentences_{idx_num:02d}", "sentences": chunk},
            compact=True,
        )
        shards.append({"kind": "sentences", "file": fname, "sha256": sh_sha, "size_bytes": sh_size, "item_count": len(chunk)})
        total_bytes += sh_size

    total_senses = sum(len(e["senses"]) for e in entries_out)
    compound_count = sum(1 for e in entries_out if e["category"] == "compound")
    pack_version = "1.1.0" if enriched_ed_count > 0 else "1.0.0"
    manifest = {
        "schema_version": 1,
        "pack_id": pack_id,
        "pack_type": "extra",
        "title": "《说文解字》全库与统编教材扩展词典",
        "description": (
            f"按需下载扩展词典：收录 Apache-2.0 全量《说文解字》非核心单字（规范简体展示 + 原文反切段注），"
            f"以及统编版全 11 册课下注释单字/复音词聚合（共 {len(entries_out)} 词条、{total_senses} 义项、{len(sentences_out)} 教材例证），"
            f"专为毫秒级全库检索与点字即查打造，不污染 FSRS 考纲刷题队列。"
        ),
        "version": pack_version,
        "min_app_version": "1.0.0",
        "curriculum_standard": "CN-TongBian-2024",
        "built_at": built_at,
        "stage_coverage": ["junior", "senior"],
        "counts": {
            "wordbooks": 0,
            "entries": len(entries_out),
            "senses": total_senses,
            "sentences": len(sentences_out),
            "grammar_drills": 0,
            "passages": 0,
            "seal_glyphs": 0,
        },
        "shards": shards,
        "dependencies": ["core-exam-v1"],
    }
    m_sha, _m_size = write_json_lf(pack_dir / "manifest.json", manifest)

    registry_item = {
        "pack_id": pack_id,
        "pack_type": "extra",
        "title": manifest["title"],
        "description": manifest["description"],
        "version": pack_version,
        "min_app_version": "1.0.0",
        "bundled": False,
        "stage_coverage": ["junior", "senior"],
        "manifest_url": f"{pack_id}/manifest.json",
        "manifest_sha256": m_sha,
        "total_size_bytes": total_bytes,
        "dependencies": ["core-exam-v1"],
        "counts_preview": {
            "entries": len(entries_out),
            "senses": total_senses,
            "sentences": len(sentences_out),
            "grammar_drills": 0,
            "passages": 0,
        },
    }

    return {
        "registry_item": registry_item,
        "stats": {
            "shuowen_files_read": shuowen_count,
            "extra_entries": len(entries_out),
            "extra_compounds": compound_count,
            "extra_senses": total_senses,
            "extra_sentences": len(sentences_out),
            "duan_notes_summarized": duan_summary_count,
            "enriched_passage_chars": enriched_ed_count,
            "pack_version": pack_version,
            "entry_shards": len([s for s in shards if s["kind"] == "entries"]),
            "sentence_shards": len([s for s in shards if s["kind"] == "sentences"]),
            "total_size_mb": round(total_bytes / (1024 * 1024), 2),
        },
    }


def upsert_registry(registry_item: Dict[str, Any], built_at: str) -> None:
    reg_path = PACKS_OUT / "registry.json"
    reg = json.loads(reg_path.read_text(encoding="utf-8"))
    packs = [p for p in reg.get("packs", []) if p.get("pack_id") != registry_item["pack_id"]]
    packs.append(registry_item)
    reg["packs"] = packs
    reg["updated_at"] = built_at
    write_json_lf(reg_path, reg)


if __name__ == "__main__":
    ts = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    res = build_extra_shuowen_pack(built_at=ts)
    upsert_registry(res["registry_item"], built_at=ts)
    print("=== SinoDrill Extra Dictionary Pack Build Summary ===")
    for k, v in res["stats"].items():
        print(f"  {k}: {v}")
