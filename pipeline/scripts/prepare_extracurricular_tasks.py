#!/usr/bin/env python3
"""Prepare 15-entry AGY (4 Hydrogen) extracurricular sentence enrichment batches.

Reads compiled public/packs/core-exam-v1/entries_*.json and sentences_*.json,
identifies every sense_id needing extracurricular sentences:
  - 0 total sentences (including review_queue.json items), OR
  - < 2 total sentences, OR
  - 0 extracurricular (source.is_textbook == false) sentences,
scans MIT-licensed NiuTrans/Classical-Modern paired bitext under
pipeline/sources/classical-modern/双语数据/, filters and diversifies 12-18
candidate (text, modern_translation, source_work) pairs per needed entry_id,
and writes 15-entry batches to pipeline/work/tasks_extra/extra_batch_XXX.json
plus pipeline/work/tasks_extra/index.json.
"""

from __future__ import annotations

import json
import re
from collections import defaultdict
from pathlib import Path
from typing import Any, Dict, List, Set, Tuple

ROOT = Path(__file__).resolve().parent.parent.parent
PIPELINE_DIR = ROOT / "pipeline"
CORE_PACK = ROOT / "public" / "packs" / "core-exam-v1"
CORPUS_DIR = PIPELINE_DIR / "sources" / "classical-modern" / "双语数据"
OVERRIDES_MAINLAND = PIPELINE_DIR / "curriculum" / "mainland_pronunciation_overrides.json"
OUT_DIR = PIPELINE_DIR / "work" / "tasks_extra"

BATCH_SIZE = 15
MIN_LEN = 8
MAX_LEN = 42
MIN_CANDIDATES_PER_ENTRY = 12
MAX_CANDIDATES_PER_ENTRY = 18

# Tier 1: High-clarity pre-Qin / Han / Tang / Song prose prioritized for exam alignment
TIER1_WORKS = [
    "史记",
    "左传",
    "战国策",
    "孟子",
    "韩非子",
    "资治通鉴",
    "世说新语",
    "吕氏春秋",
]

# Tier 2: Additional classical prose works for broad coverage & diversity
TIER2_WORKS = [
    "论语",
    "荀子",
    "庄子",
    "国语",
    "汉书",
    "后汉书",
    "三国志",
    "贞观政要",
    "礼记",
    "梦溪笔谈",
    "列子",
    "墨子",
]

WORK_PRIORITY: Dict[str, int] = {}
for idx, w in enumerate(TIER1_WORKS):
    WORK_PRIORITY[w] = idx
for idx, w in enumerate(TIER2_WORKS):
    WORK_PRIORITY[w] = 100 + idx

# Clean sentence filters
VALID_ENDINGS = ("。", "？", "！")
FORBIDDEN_CHARS_RE = re.compile(
    r"[A-Za-z0-9《》〈〉「」『』（）()\[\]【】{}<>…—\-_/\\|@#\$%\^&\*\+=~`]"
)
PUNCT_STRIP_RE = re.compile(r"[\s，。、；：？！“”‘’\"'·…—\-（）()《》]")
CJK_RE = re.compile(r"[\u4e00-\u9fff]")

# Optional semantic hint keywords for senses with 0 sentences (helps surface relevant candidates
# alongside general diverse candidates without excluding anything)
ZERO_SENTENCE_HINTS: Dict[str, List[str]] = {
    "患": ["疾", "病", "医", "药", "瘳", "愈", "身", "痛", "苦", "死"],
    "解": ["怠", "倦", "懈", "夙夜", "不解", "匪解", "无解", "勿解", "勤"],
}


def normalize_text(s: str) -> str:
    return PUNCT_STRIP_RE.sub("", s).strip()


def format_source_work(rel_parts: Tuple[str, ...]) -> Tuple[str, str]:
    """Return (book, formatted_source_work) without outer guillemets."""
    book = rel_parts[0]
    if len(rel_parts) == 1:
        return book, book

    leaf = rel_parts[-1]
    # Clean numeric chapter prefixes like "01章 亲士"
    leaf_clean = re.sub(r"^\d+章\s*", "", leaf).strip()

    if book == "孟子" and len(rel_parts) >= 2:
        # e.g. 孟子/万章章句上/第一节 -> 孟子·万章上
        sec = rel_parts[1].replace("章句", "")
        return book, f"{book}·{sec}"
    if book == "国语" and len(rel_parts) >= 2:
        # e.g. 国语/吴语/勾践灭吴夫差自杀 -> 国语·吴语
        return book, f"{book}·{rel_parts[1]}"
    if book == "战国策" and len(rel_parts) >= 2:
        # e.g. 战国策/齐策一/... or 战国策/东周/三国隘秦 -> 战国策·东周
        return book, f"{book}·{rel_parts[1]}"
    if re.match(r"^第[一二三四五六七八九十百零\d]+[节章节回篇]$", leaf_clean) and len(rel_parts) >= 2:
        return book, f"{book}·{rel_parts[1]}"

    return book, f"{book}·{leaf_clean}"


def is_clean_classical_sentence(text: str) -> bool:
    if not (MIN_LEN <= len(text) <= MAX_LEN):
        return False
    if not text.endswith(VALID_ENDINGS):
        return False
    if FORBIDDEN_CHARS_RE.search(text):
        return False
    # Reject unbalanced quotation marks
    if text.count("“") != text.count("”") or text.count("‘") != text.count("’"):
        return False
    if '"' in text or "'" in text:
        return False
    # Require mostly CJK characters
    cjk_count = len(CJK_RE.findall(text))
    if cjk_count < MIN_LEN - 2 or cjk_count / len(text) < 0.72:
        return False
    return True


def is_clean_modern_translation(text: str) -> bool:
    if not (6 <= len(text) <= 140):
        return False
    if "http" in text.lower() or "www." in text.lower():
        return False
    return True


def score_candidate(text: str, target_char: str, book: str, has_zero_sense: bool) -> Tuple[int, int, int, int]:
    """Lower tuple = better candidate."""
    tier_rank = 0 if book in TIER1_WORKS else 1
    work_rank = WORK_PRIORITY.get(book, 999)

    # Ideal length around 14-28 chars
    length = len(text)
    if 12 <= length <= 28:
        len_penalty = 0
    elif 10 <= length <= 34:
        len_penalty = 1
    else:
        len_penalty = 2

    # Prefer 1 occurrence of target char (least ambiguous target_span), 2 is okay
    occ = text.count(target_char)
    occ_penalty = 0 if occ == 1 else (1 if occ == 2 else 3)

    # Slight penalty if contains dialogue quotes (harder to excerpt cleanly out of context)
    quote_penalty = 1 if ("“" in text or "曰：" in text) else 0

    # Hint boost for zero-sentence entries
    hint_bonus = 0
    if has_zero_sense and target_char in ZERO_SENTENCE_HINTS:
        if any(h in text for h in ZERO_SENTENCE_HINTS[target_char]):
            hint_bonus = -2

    return (tier_rank, hint_bonus + len_penalty + occ_penalty + quote_penalty, work_rank, abs(length - 20))


def load_core_pack() -> Tuple[List[Dict[str, Any]], List[Dict[str, Any]]]:
    entries: List[Dict[str, Any]] = []
    for fp in sorted(CORE_PACK.glob("entries_*.json")):
        entries.extend(json.loads(fp.read_text(encoding="utf-8"))["entries"])

    sentences: List[Dict[str, Any]] = []
    for fp in sorted(CORE_PACK.glob("sentences_*.json")):
        sentences.extend(json.loads(fp.read_text(encoding="utf-8"))["sentences"])

    return entries, sentences


def prepare_extracurricular_tasks() -> Dict[str, Any]:
    entries, sentences = load_core_pack()

    # Index existing sentences by sense_id and collect existing texts for deduplication
    sents_by_sense: Dict[str, List[Dict[str, Any]]] = defaultdict(list)
    existing_exact_texts: Set[str] = set()
    existing_norm_texts: Set[str] = set()
    for s in sentences:
        sents_by_sense[s["sense_id"]].append(s)
        existing_exact_texts.add(s["text"].strip())
        existing_norm_texts.add(normalize_text(s["text"]))

    # Identify entries & senses needing extracurricular sentences
    needed_entries: List[Dict[str, Any]] = []
    needed_chars: Set[str] = set()
    zero_sense_chars: Set[str] = set()
    total_senses_needing_extra = 0
    zero_sentence_senses: List[str] = []
    lt2_sentence_senses: List[str] = []
    zero_extra_senses: List[str] = []

    for ent in entries:
        senses_needed: List[Dict[str, Any]] = []
        for s in ent["senses"]:
            sid = s["sense_id"]
            ss = sents_by_sense.get(sid, [])
            total_cnt = len(ss)
            extra_cnt = sum(1 for x in ss if not x.get("source", {}).get("is_textbook", True))

            reasons: List[str] = []
            if total_cnt == 0:
                reasons.append("zero_sentences")
                zero_sentence_senses.append(sid)
            if total_cnt < 2:
                reasons.append("lt_2_sentences")
                lt2_sentence_senses.append(sid)
            if extra_cnt == 0:
                reasons.append("zero_extra")
                zero_extra_senses.append(sid)

            if reasons:
                # Build collision-free suggested sentence_id prefix: s_ai_7231_02 -> sent_ai_7231_02_ex
                prefix = f"sent_{sid[2:]}_ex" if sid.startswith("s_") else f"sent_{sid}_ex"
                senses_needed.append({
                    "sense_id": sid,
                    "pinyin": s["pinyin"],
                    "pos": s["pos"],
                    "gloss": s["gloss"],
                    "stage_tags": s.get("stage_tags", []),
                    "grammar_tags": s.get("grammar_tags", []),
                    "current_sentence_count": total_cnt,
                    "current_extra_count": extra_cnt,
                    "need_reasons": reasons,
                    "suggested_sentence_id_prefix": prefix,
                })

        if senses_needed:
            needed_entries.append({
                "entry": ent,
                "senses_needing_extra": senses_needed,
            })
            ch = ent["char"]
            needed_chars.add(ch)
            if any(sn["current_sentence_count"] == 0 for sn in senses_needed):
                zero_sense_chars.add(ch)
            total_senses_needing_extra += len(senses_needed)

    # Scan NiuTrans/Classical-Modern bilingual corpus in a single pass
    if not CORPUS_DIR.exists():
        raise FileNotFoundError(f"Classical-Modern corpus directory not found: {CORPUS_DIR}")

    # Collect per-char candidate pools: char -> list of (score, book, work, src, tgt)
    # Keep a bounded diverse pool per (char, book) to stay fast and memory-light
    per_char_book_pool: Dict[str, Dict[str, List[Tuple[Tuple[int, int, int, int], str, str, str]]]] = {
        ch: defaultdict(list) for ch in needed_chars
    }
    seen_norm_per_char: Dict[str, Set[str]] = {ch: set() for ch in needed_chars}

    files_scanned = 0
    raw_pairs_scanned = 0
    clean_pairs_matched = 0

    # Order work directories by priority
    work_dirs = [d for d in CORPUS_DIR.iterdir() if d.is_dir()]
    work_dirs.sort(key=lambda d: (WORK_PRIORITY.get(d.name, 999), d.name))

    for wdir in work_dirs:
        for src_path in sorted(wdir.rglob("source.txt")):
            tgt_path = src_path.with_name("target.txt")
            if not tgt_path.exists():
                continue
            src_lines = src_path.read_text(encoding="utf-8", errors="ignore").splitlines()
            tgt_lines = tgt_path.read_text(encoding="utf-8", errors="ignore").splitlines()
            if len(src_lines) != len(tgt_lines):
                continue

            files_scanned += 1
            rel_parts = src_path.parent.relative_to(CORPUS_DIR).parts
            book, source_work = format_source_work(rel_parts)

            for raw_s, raw_t in zip(src_lines, tgt_lines):
                raw_pairs_scanned += 1
                s_txt = raw_s.strip()
                t_txt = raw_t.strip()
                if not is_clean_classical_sentence(s_txt):
                    continue
                if not is_clean_modern_translation(t_txt):
                    continue
                if s_txt in existing_exact_texts:
                    continue
                norm_s = normalize_text(s_txt)
                if not norm_s or norm_s in existing_norm_texts:
                    continue

                # Find all needed target chars present in this sentence
                hit_chars = set(s_txt) & needed_chars
                if not hit_chars:
                    continue

                clean_pairs_matched += 1
                for ch in hit_chars:
                    if norm_s in seen_norm_per_char[ch]:
                        continue
                    pool = per_char_book_pool[ch][book]
                    # Cap per-book buffer per char to 40 best candidates for speed
                    if len(pool) >= 40:
                        continue
                    seen_norm_per_char[ch].add(norm_s)
                    sc = score_candidate(s_txt, ch, book, ch in zero_sense_chars)
                    pool.append((sc, source_work, s_txt, t_txt))

    # Load mainland pronunciation overrides for task context
    overrides = json.loads(OVERRIDES_MAINLAND.read_text(encoding="utf-8"))
    rules_by_char: Dict[str, List[Dict[str, Any]]] = defaultdict(list)
    for r in overrides.get("tongjia_and_podu_rules", []):
        rules_by_char[r["char"]].append(r)
    guards = overrides.get("taiwan_vs_mainland_guards", [])

    # Select 12-18 diverse candidates per needed entry using round-robin across books
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    for old in OUT_DIR.glob("extra_batch_*.json"):
        old.unlink()

    all_task_items: List[Dict[str, Any]] = []
    total_selected_candidates = 0
    entries_with_low_candidates: List[Dict[str, Any]] = []

    for item in needed_entries:
        ent = item["entry"]
        senses_needed = item["senses_needing_extra"]
        ch = ent["char"]
        eid = ent["entry_id"]

        target_quota = min(MAX_CANDIDATES_PER_ENTRY, max(MIN_CANDIDATES_PER_ENTRY, len(senses_needed) * 4))
        book_pools = per_char_book_pool.get(ch, {})

        # Sort each book's candidates by score
        sorted_books: List[Tuple[str, List[Tuple[Tuple[int, int, int, int], str, str, str]]]] = []
        for bk, cands in book_pools.items():
            cands.sort(key=lambda x: x[0])
            sorted_books.append((bk, cands))
        # Sort books by priority (Tier 1 first, then Tier 2), preferring books with hinted candidates first
        sorted_books.sort(key=lambda x: (x[1][0][0][0], x[1][0][0][1], WORK_PRIORITY.get(x[0], 999)))

        selected: List[Dict[str, Any]] = []
        used_works_count: Dict[str, int] = defaultdict(int)

        # Round-robin across Tier 1 books first (up to 2 rounds), then all books
        tier1_books = [b for b in sorted_books if b[0] in TIER1_WORKS]
        tier2_books = [b for b in sorted_books if b[0] not in TIER1_WORKS]
        ordered_groups = [tier1_books, tier2_books]

        cursors: Dict[str, int] = {bk: 0 for bk, _ in sorted_books}

        # Pass 1: up to 2 per Tier-1 book, then 1 per Tier-2 book, then fill remaining round-robin
        for round_limit, group in [(2, tier1_books), (1, tier2_books), (10, tier1_books), (10, tier2_books)]:
            for _ in range(round_limit):
                progressed = False
                for bk, cands in group:
                    if len(selected) >= target_quota:
                        break
                    cur = cursors[bk]
                    while cur < len(cands):
                        sc, source_work, s_txt, t_txt = cands[cur]
                        cur += 1
                        # Avoid taking too many from the exact same chapter unless necessary
                        if used_works_count[source_work] >= 2 and round_limit <= 2:
                            continue
                        used_works_count[source_work] += 1
                        indices = [i for i, c in enumerate(s_txt) if c == ch]
                        selected.append({
                            "text": s_txt,
                            "modern_translation": t_txt,
                            "source_work": source_work,
                            "book": bk,
                            "target_indices": indices,
                        })
                        progressed = True
                        break
                    cursors[bk] = cur
                if len(selected) >= target_quota or not progressed:
                    break
            if len(selected) >= target_quota:
                break

        total_selected_candidates += len(selected)
        if len(selected) < MIN_CANDIDATES_PER_ENTRY:
            entries_with_low_candidates.append({
                "entry_id": eid,
                "char": ch,
                "candidate_count": len(selected),
            })

        guard_hits = [g for g in guards if ch in g.get("char", "")]
        all_task_items.append({
            "entry_id": eid,
            "char": ch,
            "category": ent["category"],
            "stage_tags": ent.get("stage_tags", []),
            "senses_needing_extra": senses_needed,
            "mainland_pronunciation_hits": {
                "tongjia_and_podu_rules": rules_by_char.get(ch, []),
                "taiwan_vs_mainland_guards": guard_hits,
            },
            "candidate_count": len(selected),
            "candidate_pairs": selected,
        })

    # Write 15-entry batches
    batch_meta: List[Dict[str, Any]] = []
    for idx in range(0, len(all_task_items), BATCH_SIZE):
        bnum = (idx // BATCH_SIZE) + 1
        batch_id = f"extra_batch_{bnum:03d}"
        chunk = all_task_items[idx : idx + BATCH_SIZE]

        payload = {
            "schema_version": 1,
            "batch_id": batch_id,
            "prompt_ref": "pipeline/prompts/03_enrich_extracurricular.md",
            "source_corpus": "NiuTrans/Classical-Modern (MIT)",
            "entry_count": len(chunk),
            "sense_count": sum(len(it["senses_needing_extra"]) for it in chunk),
            "candidate_pair_count": sum(it["candidate_count"] for it in chunk),
            "chars": [it["char"] for it in chunk],
            "items": chunk,
        }
        out_path = OUT_DIR / f"{batch_id}.json"
        out_path.write_bytes((json.dumps(payload, ensure_ascii=False, indent=2) + "\n").encode("utf-8"))
        batch_meta.append({
            "batch_id": batch_id,
            "file": out_path.name,
            "entry_count": payload["entry_count"],
            "sense_count": payload["sense_count"],
            "candidate_pair_count": payload["candidate_pair_count"],
            "chars": payload["chars"],
        })

    index_payload = {
        "schema_version": 1,
        "source_corpus": "NiuTrans/Classical-Modern (MIT)",
        "prompt_ref": "pipeline/prompts/03_enrich_extracurricular.md",
        "output_dir_expected": "pipeline/work/enriched_extra/",
        "summary": {
            "total_core_entries": len(entries),
            "total_core_senses": sum(len(e["senses"]) for e in entries),
            "total_core_sentences": len(sentences),
            "entries_needing_extra": len(all_task_items),
            "senses_needing_extra": total_senses_needing_extra,
            "senses_with_zero_sentences": len(zero_sentence_senses),
            "senses_with_lt2_sentences": len(lt2_sentence_senses),
            "senses_with_zero_extra": len(zero_extra_senses),
            "zero_sentence_sense_ids": zero_sentence_senses,
            "corpus_files_scanned": files_scanned,
            "corpus_raw_pairs_scanned": raw_pairs_scanned,
            "corpus_clean_pairs_matched": clean_pairs_matched,
            "selected_candidate_pairs": total_selected_candidates,
            "batch_size": BATCH_SIZE,
            "batch_count": len(batch_meta),
            "entries_below_min_candidates": entries_with_low_candidates,
        },
        "batches": batch_meta,
    }
    (OUT_DIR / "index.json").write_bytes(
        (json.dumps(index_payload, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    )

    return index_payload["summary"]


if __name__ == "__main__":
    summary = prepare_extracurricular_tasks()
    print("=== Extracurricular Task Batches Prepared ===")
    for k, v in summary.items():
        print(f"  {k}: {v}")
