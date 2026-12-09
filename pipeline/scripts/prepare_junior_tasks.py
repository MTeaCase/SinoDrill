#!/usr/bin/env python3
"""Prepare Direction A (TongBian Junior High 6-Volume Passages + Zhongkao Core Words)
AGY (4 Hydrogen) enrichment task files.

Outputs:
  - Task Set A1: pipeline/work/tasks_junior_passages/vol_g7a.json .. vol_g9b.json
  - Task Set A2: pipeline/work/tasks_junior_words/jh_batch_001.json .. jh_batch_00N.json + index.json

Compliance:
  - junior-middle-school-poetry/poetry.json is CC BY-SA 4.0. We NEVER copy its JSON structure
    verbatim into MIT packs; we only extract title-matched public-domain classical prose text
    (authored 500-2500 years ago, Public Domain) as staging hints for 4 Hydrogen to verify
    against standard Mainland TongBian textbook wording & punctuation.
  - Every new Junior High core word is strictly deduplicated against the existing 147 entries
    in public/packs/core-exam-v1/entries_*.json.
"""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path
from typing import Any, Dict, List, Optional, Set, Tuple

import opencc
from pypinyin import Style, pinyin as get_pinyin

SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from seal_extractor import SealExtractor
from shuowen_index import ShuowenIndex

ROOT = SCRIPT_DIR.parent.parent
PIPELINE_DIR = ROOT / "pipeline"
CORE_PACK = ROOT / "public" / "packs" / "core-exam-v1"
SYLLABUS_PATH = PIPELINE_DIR / "curriculum" / "junior_6vol_syllabus.json"
OVERRIDES_MAINLAND = PIPELINE_DIR / "curriculum" / "mainland_pronunciation_overrides.json"
JUNIOR_POETRY_JSON = PIPELINE_DIR / "sources" / "junior-middle-school-poetry" / "poetry.json"

PASSAGES_OUT = PIPELINE_DIR / "work" / "tasks_junior_passages"
WORDS_OUT = PIPELINE_DIR / "work" / "tasks_junior_words"

BATCH_SIZE = 15

# Simplified characters that merged multiple distinct traditional/etymological forms
# in Mainland simplified Chinese (4 Hydrogen should split into separate etymology_branches
# if multiple branches are tested in Zhongkao).
MULTI_TRAD_HINTS: Dict[str, List[str]] = {
    "余": ["余", "餘"],
    "云": ["云", "雲"],
    "舍": ["舍", "捨"],
    "尽": ["盡", "儘"],
    "干": ["干", "乾", "幹"],
    "向": ["向", "嚮"],
    "征": ["征", "徵"],
    "钟": ["鐘", "鍾"],
    "历": ["歷", "曆"],
    "准": ["準", "准"],
    "里": ["里", "裡"],
    "表": ["表", "錶"],
}

# Composite entries in poetry.json that bundle 2-3 TongBian passages under one title.
COMPOSITE_SPLITS: Dict[str, List[Tuple[str, str]]] = {
    "《孟子》三章": [
        ("得道多助，失道寡助", "得道多助，失道寡助："),
        ("富贵不能淫", "富贵不能淫："),
        ("生于忧患，死于安乐", "生于忧患，死于安乐："),
    ],
    "《庄子》二则": [
        ("北冥有鱼", "北冥有鱼："),
        ("庄子与惠子游于濠梁之上", "庄子与惠子游于濠梁之上："),
    ],
    "《礼记》二则": [
        ("虽有嘉肴", "虽有嘉肴："),
        ("大道之行也", "大道之行也："),
    ],
}

# Title aliases where source reference has minor naming differences from standard TongBian title.
TITLE_ALIASES: Dict[str, str] = {
    "邹忌讽齐王纳谏": "邹忌讽秦王纳谏",
}


def ascii_pinyin_slug(text: str) -> str:
    """Match build_packs.py deterministic ASCII pinyin slug."""
    parts = get_pinyin(text, style=Style.NORMAL, errors="ignore")
    raw = "".join(p[0] for p in parts if p)
    raw = raw.replace("ü", "v").replace("u:", "v")
    cleaned = re.sub(r"[^a-z0-9]+", "", raw.lower())
    return cleaned or "han"


def make_entry_id(char: str) -> str:
    """Match build_packs.py deterministic entry_id: e_<pinyin_ascii>_<hex>."""
    slug = ascii_pinyin_slug(char)
    hexes = "_".join(f"{ord(c):04x}" for c in char)
    return f"e_{slug}_{hexes}"


def load_public_domain_texts() -> Dict[str, str]:
    """Load public-domain classical prose text keyed by standard TongBian title.

    Only raw classical text (authored 500-2500 years ago, Public Domain) is extracted
    for staging reference in intermediate task files.
    """
    texts: Dict[str, str] = {}
    if not JUNIOR_POETRY_JSON.exists():
        return texts

    raw_items = json.loads(JUNIOR_POETRY_JSON.read_text(encoding="utf-8"))
    by_title: Dict[str, str] = {}
    for item in raw_items:
        t = (item.get("title") or "").strip()
        c = item.get("content", "")
        if isinstance(c, list):
            c = "\n".join(str(x).strip() for x in c if str(x).strip())
        else:
            c = str(c).strip()
        if t and c:
            by_title[t] = c

    # Direct single-passage texts
    for t, c in by_title.items():
        if t not in COMPOSITE_SPLITS:
            texts[t] = c

    # Split composite items cleanly by section markers
    for comp_title, sections in COMPOSITE_SPLITS.items():
        body = by_title.get(comp_title, "")
        if not body:
            continue
        offsets: List[Tuple[str, str, int]] = []
        for std_title, marker in sections:
            pos = body.find(marker)
            if pos >= 0:
                offsets.append((std_title, marker, pos))
        offsets.sort(key=lambda x: x[2])
        for i, (std_title, marker, pos) in enumerate(offsets):
            start = pos + len(marker)
            end = offsets[i + 1][2] if i + 1 < len(offsets) else len(body)
            seg = body[start:end].strip()
            if seg:
                texts[std_title] = seg

    # Resolve known title aliases
    for std_title, alias_title in TITLE_ALIASES.items():
        if std_title not in texts and alias_title in texts:
            texts[std_title] = texts[alias_title]

    return texts


def split_raw_paragraphs(raw_text: str, genre: str) -> List[str]:
    """Split a raw classical text into clean paragraph strings."""
    if not raw_text:
        return []
    # Respect explicit newlines if already segmented
    lines = [ln.strip() for ln in re.split(r"\r?\n+", raw_text) if ln.strip()]
    if len(lines) > 1:
        return lines
    return [raw_text.strip()]


def extract_candidate_sentences(
    passages_with_text: List[Dict[str, Any]],
    target_chars: Set[str],
    max_per_char: int = 4,
) -> Dict[str, List[Dict[str, Any]]]:
    """Extract short public-domain classical sentences from matched Junior High passages
    as candidate context sentences for Task Set A2 words.
    """
    by_char: Dict[str, List[Dict[str, Any]]] = {ch: [] for ch in target_chars}
    seen_per_char: Dict[str, Set[str]] = {ch: set() for ch in target_chars}

    for p in passages_with_text:
        title = p["title"]
        vol = p["textbook_volume"]
        author = p["author"]
        dynasty = p["dynasty"]
        for para in p["raw_paragraphs"]:
            # Split by sentence-ending punctuation while keeping punctuation attached
            chunks = re.findall(r"[^。？！?!]+[。？！?!]?", para)
            for chunk in chunks:
                sent = chunk.strip()
                if not (4 <= len(sent) <= 48):
                    continue
                for ch in set(sent) & target_chars:
                    if len(by_char[ch]) >= max_per_char:
                        continue
                    if sent in seen_per_char[ch]:
                        continue
                    seen_per_char[ch].add(sent)
                    by_char[ch].append({
                        "text": sent,
                        "work": title,
                        "author": author,
                        "dynasty": dynasty,
                        "textbook_volume": vol,
                        "is_textbook": True,
                    })
    return by_char


def find_pronunciation_hits_in_text(
    text: str,
    rules: List[Dict[str, Any]],
    guards: List[Dict[str, Any]],
) -> Dict[str, List[Dict[str, Any]]]:
    """Find matching mainland pronunciation rules/guards occurring in a passage text."""
    rule_hits: List[Dict[str, Any]] = []
    seen_rules: Set[Tuple[str, str]] = set()
    for r in rules:
        for ex in r.get("examples", []):
            if ex and ex in text:
                key = (r["char"], r["pinyin"])
                if key not in seen_rules:
                    seen_rules.add(key)
                    rule_hits.append(r)
                break

    guard_hits: List[Dict[str, Any]] = []
    for g in guards:
        pat = g.get("pattern", "")
        if pat and re.search(pat, text):
            guard_hits.append(g)

    return {
        "tongjia_and_podu_rules": rule_hits,
        "taiwan_vs_mainland_guards": guard_hits,
    }


def prepare_junior_tasks() -> Dict[str, Any]:
    syllabus = json.loads(SYLLABUS_PATH.read_text(encoding="utf-8"))
    overrides = json.loads(OVERRIDES_MAINLAND.read_text(encoding="utf-8"))
    rules = overrides.get("tongjia_and_podu_rules", [])
    guards = overrides.get("taiwan_vs_mainland_guards", [])
    rules_by_char: Dict[str, List[Dict[str, Any]]] = {}
    for r in rules:
        rules_by_char.setdefault(r["char"], []).append(r)

    # 1. Load existing core-exam-v1 entries for strict deduplication & passage linking
    existing_core_entries: Dict[str, Dict[str, Any]] = {}
    for fp in sorted(CORE_PACK.glob("entries_*.json")):
        for ent in json.loads(fp.read_text(encoding="utf-8"))["entries"]:
            existing_core_entries[ent["char"]] = {
                "entry_id": ent["entry_id"],
                "char": ent["char"],
                "category": ent["category"],
                "sense_ids": [s["sense_id"] for s in ent.get("senses", [])],
            }

    # 2. Deduplicate junior_unique_core_words strictly against existing 147 core entries
    raw_words: List[str] = syllabus.get("junior_unique_core_words", [])
    dedup_words: List[str] = []
    seen_new: Set[str] = set()
    skipped_overlap: List[str] = []
    for ch in raw_words:
        ch = ch.strip()
        if not ch or ch in seen_new:
            continue
        if ch in existing_core_entries:
            skipped_overlap.append(ch)
            continue
        seen_new.add(ch)
        dedup_words.append(ch)

    # Precompute new word entry_ids so A1 passages can also link to new Junior High words
    new_word_entry_ids: Dict[str, str] = {ch: make_entry_id(ch) for ch in dedup_words}
    all_known_entry_ids: Dict[str, str] = {
        ch: info["entry_id"] for ch, info in existing_core_entries.items()
    }
    all_known_entry_ids.update(new_word_entry_ids)

    # 3. Load public-domain classical prose texts for A1 passages
    pd_texts = load_public_domain_texts()

    # 4. Generate Task Set A1: pipeline/work/tasks_junior_passages/vol_g7a.json .. vol_g9b.json
    PASSAGES_OUT.mkdir(parents=True, exist_ok=True)
    for old in PASSAGES_OUT.glob("vol_*.json"):
        old.unlink()

    all_passages_flat: List[Dict[str, Any]] = []
    passage_files: List[str] = []
    passages_with_raw_text = 0
    passages_needing_text: List[str] = []

    for vol_obj in syllabus["volumes"]:
        vol = vol_obj["textbook_volume"]
        vol_passages_out: List[Dict[str, Any]] = []
        for p in vol_obj["passages"]:
            title = p["title"]
            raw_text = pd_texts.get(title, "")
            raw_paras = split_raw_paragraphs(raw_text, p.get("genre", "prose"))
            if raw_paras:
                passages_with_raw_text += 1
                match_status = "matched_public_domain_draft"
            else:
                passages_needing_text.append(f"{vol}:{title}")
                match_status = "needs_tongbian_text"

            joined_text = "\n".join(raw_paras)
            pron_hits = find_pronunciation_hits_in_text(joined_text, rules, guards)

            # Identify known core & new junior characters present in this passage for linking
            matched_chars: Dict[str, str] = {}
            for ch in sorted(set(joined_text)):
                if ch in all_known_entry_ids:
                    matched_chars[ch] = all_known_entry_ids[ch]

            p_record = {
                "passage_id": p["passage_id"],
                "textbook_volume": vol,
                "stage": "junior",
                "unit_title": p.get("unit_title", ""),
                "title": title,
                "author": p["author"],
                "dynasty": p["dynasty"],
                "source_book": p.get("source_book", ""),
                "genre": p.get("genre", "prose"),
                "text_match_status": match_status,
                "verification_note": (
                    "请对照中国大陆统编版初中语文教材核对古文正字、分段与标点"
                    "（注意部分公版草稿可能缺少对话引号或超出教材节选范围，如《北冥有鱼》仅节选至“亦若是则已矣”），"
                    "补全逐段现代汉语译文与课下注释口径 annotations[]（含精确 Unicode 半开区间 span: [start, end) "
                    "及已知词条的 entry_id / sense_id 关联），严格符合 public/schema/passages.schema.json。"
                ),
                "raw_paragraphs": raw_paras,
                "mainland_pronunciation_hits": pron_hits,
                "matched_entry_ids": matched_chars,
            }
            vol_passages_out.append(p_record)
            all_passages_flat.append(p_record)

        vol_payload = {
            "schema_version": 1,
            "task_type": "junior_passages_volume",
            "textbook_volume": vol,
            "pack_id": vol_obj["pack_id"],
            "wordbook_id": vol_obj["wordbook_id"],
            "volume_title": vol_obj["volume_title"],
            "prompt_ref": "pipeline/prompts/04_enrich_junior.md",
            "target_output_path": f"pipeline/work/enriched_junior_passages/vol_{vol}.json",
            "passage_count": len(vol_passages_out),
            "passages": vol_passages_out,
        }
        out_fp = PASSAGES_OUT / f"vol_{vol}.json"
        out_fp.write_bytes((json.dumps(vol_payload, ensure_ascii=False, indent=2) + "\n").encode("utf-8"))
        passage_files.append(out_fp.name)

    # 5. Pre-extract candidate Junior High sentences for Task Set A2 words
    cand_sents_by_char = extract_candidate_sentences(all_passages_flat, set(dedup_words), max_per_char=4)

    # 6. Load ShuowenIndex, SealExtractor, and OpenCC('s2t')
    cc_s2t = opencc.OpenCC("s2t")
    shuowen = ShuowenIndex()
    seal_ex = SealExtractor(shuowen=shuowen)

    # 7. Build pre-populated items for Task Set A2
    WORDS_OUT.mkdir(parents=True, exist_ok=True)
    for old in WORDS_OUT.glob("jh_batch_*.json"):
        old.unlink()

    word_items: List[Dict[str, Any]] = []
    shuowen_matched = 0
    seal_matched = 0
    seal_missing_chars: List[str] = []

    for ch in dedup_words:
        eid = new_word_entry_ids[ch]
        trad_form = cc_s2t.convert(ch)
        sw_rec = shuowen.lookup(ch, trad_form=trad_form)
        if sw_rec:
            shuowen_matched += 1
            shuowen_raw = sw_rec.get("explanation", "")
            radical = sw_rec.get("radical", "")
            shuowen_wordhead = sw_rec.get("wordhead", "")
        else:
            shuowen_raw = ""
            radical = ""
            shuowen_wordhead = ""

        seal_glyph = seal_ex.extract_glyph(ch, trad_form=trad_form)
        if seal_glyph:
            seal_matched += 1
            seal_glyph_key: Optional[str] = seal_glyph["glyph_key"]
            has_seal_svg = True
            unicode_seal: Optional[str] = seal_glyph["unicode_seal"]
        else:
            seal_missing_chars.append(f"{ch}({trad_form})")
            seal_glyph_key = None
            has_seal_svg = False
            unicode_seal = None

        guard_hits = [g for g in guards if ch in g.get("char", "")]
        pron_hits = {
            "tongjia_and_podu_rules": rules_by_char.get(ch, []),
            "taiwan_vs_mainland_guards": guard_hits,
        }

        word_items.append({
            "entry_id": eid,
            "char": ch,
            "category": "shici",
            "trad_form": trad_form,
            "multi_trad_candidates": MULTI_TRAD_HINTS.get(ch, [trad_form]),
            "radical": radical,
            "shuowen_wordhead": shuowen_wordhead,
            "shuowen_raw": shuowen_raw,
            "seal_glyph_key": seal_glyph_key,
            "has_seal_svg": has_seal_svg,
            "unicode_seal": unicode_seal,
            "mainland_pronunciation_hits": pron_hits,
            "candidate_sentences": cand_sents_by_char.get(ch, []),
        })

    # Slice into 15-word batches
    word_batch_files: List[str] = []
    batch_summaries: List[Dict[str, Any]] = []
    for idx in range(0, len(word_items), BATCH_SIZE):
        bnum = (idx // BATCH_SIZE) + 1
        batch_id = f"jh_batch_{bnum:03d}"
        chunk = word_items[idx:idx + BATCH_SIZE]
        payload = {
            "schema_version": 1,
            "task_type": "junior_core_words_batch",
            "batch_id": batch_id,
            "prompt_ref": "pipeline/prompts/04_enrich_junior.md",
            "target_output_path": f"pipeline/work/enriched_junior_words/{batch_id}.json",
            "entry_count": len(chunk),
            "chars": [it["char"] for it in chunk],
            "items": chunk,
        }
        out_fp = WORDS_OUT / f"{batch_id}.json"
        out_fp.write_bytes((json.dumps(payload, ensure_ascii=False, indent=2) + "\n").encode("utf-8"))
        word_batch_files.append(out_fp.name)
        batch_summaries.append({
            "batch_id": batch_id,
            "file": out_fp.name,
            "entry_count": len(chunk),
            "chars": [it["char"] for it in chunk],
            "seal_svg_count": sum(1 for it in chunk if it["has_seal_svg"]),
        })

    # Write tasks_junior_words/index.json
    index_payload = {
        "schema_version": 1,
        "prompt_ref": "pipeline/prompts/04_enrich_junior.md",
        "existing_core_count": len(existing_core_entries),
        "deduplicated_new_word_count": len(word_items),
        "skipped_overlap_chars": skipped_overlap,
        "batch_size": BATCH_SIZE,
        "batch_count": len(word_batch_files),
        "shuowen_matched_count": shuowen_matched,
        "seal_svg_matched_count": seal_matched,
        "seal_svg_missing_chars": seal_missing_chars,
        "batches": batch_summaries,
        "entry_id_map": {it["char"]: it["entry_id"] for it in word_items},
    }
    index_fp = WORDS_OUT / "index.json"
    index_fp.write_bytes((json.dumps(index_payload, ensure_ascii=False, indent=2) + "\n").encode("utf-8"))

    return {
        "existing_core_entries": len(existing_core_entries),
        "passages_total": len(all_passages_flat),
        "passages_by_volume": {
            v["textbook_volume"]: len(v["passages"]) for v in syllabus["volumes"]
        },
        "passages_with_raw_text": passages_with_raw_text,
        "passages_needing_text": passages_needing_text,
        "passage_files": passage_files,
        "new_junior_words_total": len(word_items),
        "skipped_overlap": skipped_overlap,
        "shuowen_matched": shuowen_matched,
        "seal_svg_matched": seal_matched,
        "word_batch_count": len(word_batch_files),
        "word_batch_files": word_batch_files,
        "index_file": index_fp.name,
    }


if __name__ == "__main__":
    summary = prepare_junior_tasks()
    print("=== Direction A (TongBian Junior High) Tasks Prepared ===")
    for k, v in summary.items():
        print(f"  {k}: {v}")
