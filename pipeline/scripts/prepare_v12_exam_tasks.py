#!/usr/bin/env python3
"""Deterministic v1.2 Exam Task Slicer for SinoDrill (`extra-exam-v1`).

Produces two clean, verified AGY (4 Hydrogen) enrichment task queues:
  Part A — Classical Punctuation (文言断句, ~250 drills -> 10 batches x 25):
    - ~120 textbook prose candidates from public/packs/textbook-*/passages.json
      (all 11 TongBian volumes: 55 junior + 65 senior)
    - ~130 extracurricular biography/narrative candidates from MIT-licensed
      pipeline/sources/classical-modern/双语数据/ (8 Tier-1 works)
    - 100% deterministic `raw_text`, `break_indices`, and `candidate_slots`
      (superset of `break_indices`, 6-8 slots for 新高考 A-H 涂卡 mode)
    - Output: pipeline/work/tasks_v12_punct/punct_batch_001..010.json + index.json

  Part B — Contextual Dictation (初高中必背古诗文名句情景默写, 300 drills -> 12 batches x 25):
    - Reads pipeline/curriculum/v12_dictation_syllabus.json
    - Verifies every textbook prose & senior poetry (+ 木兰诗) quote VERBATIM
      against public/packs/textbook-*/passages.json
    - Includes curated Public-Domain TongBian junior high poetry couplets
    - Output: pipeline/work/tasks_v12_dictation/dict_batch_001..012.json + index.json
"""

from __future__ import annotations

import glob
import json
import re
import sys
from collections import defaultdict
from pathlib import Path
from typing import Any, Dict, List, Optional, Set, Tuple

from pypinyin import Style, pinyin as get_pinyin

ROOT = Path(__file__).resolve().parent.parent.parent
PIPELINE_DIR = ROOT / "pipeline"
SCRIPTS_DIR = PIPELINE_DIR / "scripts"
PACKS_DIR = ROOT / "public" / "packs"
CORPUS_DIR = PIPELINE_DIR / "sources" / "classical-modern" / "双语数据"
FANGKUAI_TEXTS_DIR = (
    PIPELINE_DIR / "sources" / "fangkuai-wenyan" / "app" / "src" / "main" / "assets" / "texts"
)
SYLLABUS_PATH = PIPELINE_DIR / "curriculum" / "v12_dictation_syllabus.json"

OUT_PUNCT_DIR = PIPELINE_DIR / "work" / "tasks_v12_punct"
OUT_DICT_DIR = PIPELINE_DIR / "work" / "tasks_v12_dictation"

if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

from build_packs import PronunciationEngine  # noqa: E402

# ---------------------------------------------------------------------------
# Constants & Curriculum Metadata
# ---------------------------------------------------------------------------

PUNCT_BATCH_SIZE = 25
DICT_BATCH_SIZE = 25

TARGET_TEXTBOOK_JUNIOR = 55
TARGET_TEXTBOOK_SENIOR = 65
TARGET_EXTRACURRICULAR = 130  # Total punctuation = 250 (10 batches x 25)

JUNIOR_VOLS = ["g7a", "g7b", "g8a", "g8b", "g9a", "g9b"]
SENIOR_VOLS = ["hs_req1", "hs_req2", "hs_opt1", "hs_opt2", "hs_opt3"]

# Matches public/schema/punctuation_drills.schema.json raw_text pattern
RAW_FORBIDDEN_RE = re.compile(
    r"[，。！？、；：“”‘’（）《》〈〉【】—…·,.!?;:\"'()\[\]<>/\\\s]"
)
ALLOWED_PUNCT_TEXT_RE = re.compile(r"^[\u4e00-\u9fff，。！？；：“”]+$")
BREAK_PUNCT_SET = set("，。！？；：")
PUNCT_STRIP_SET = set("，。！？；：、“”‘’（）()《》〈〉【】—…· \t\r\n\"'")
TERMINAL_PUNCT_SET = set("。！？")

TIER1_BOOKS = [
    "史记",
    "左传",
    "战国策",
    "资治通鉴",
    "世说新语",
    "孟子",
    "韩非子",
    "吕氏春秋",
]

BOOK_META: Dict[str, Tuple[str, str]] = {
    "史记": ("司马迁", "西汉"),
    "左传": ("左丘明", "春秋"),
    "战国策": ("刘向编", "西汉"),
    "资治通鉴": ("司马光", "北宋"),
    "世说新语": ("刘义庆", "南朝宋"),
    "孟子": ("孟子及其弟子", "战国"),
    "韩非子": ("韩非", "战国"),
    "吕氏春秋": ("吕不韦", "战国"),
}

CLUE_MARKERS = set("曰者也矣焉哉乎夫盖而则乃遂故以于因既复皆")
TRAP_MARKERS = set("之而于以为其者也则乃遂亦不无人王公君子曰使将欲与自可必皆复所")

# ---------------------------------------------------------------------------
# Deterministic Core Helpers
# ---------------------------------------------------------------------------


def make_ascii_slug(text: str, max_len: int = 24) -> str:
    """Convert Chinese work title to clean lowercase ASCII slug for drill_id."""
    # Take portion before middle dot or punctuation if long
    base = re.sub(r"[《》·（）()，。！？、\s]+", "", text)
    parts = get_pinyin(base, style=Style.NORMAL, errors="ignore")
    raw = "".join(p[0] for p in parts if p)
    raw = raw.replace("ü", "v").replace("u:", "v")
    cleaned = re.sub(r"[^a-z0-9]+", "", raw.lower())
    if not cleaned:
        cleaned = "wenyan"
    return cleaned[:max_len]


def compute_raw_and_breaks(punctuated_text: str) -> Tuple[str, List[int]]:
    """Deterministically derive (raw_text, break_indices) from punctuated classical text.

    Convention (aligned with public/schema/punctuation_drills.schema.json):
      - raw_text: strip all punctuation & whitespace
      - break_indices: strictly ascending 0-based Unicode code-point positions k
        in [1, len(raw_text)-1] such that inserting '/' after raw_text[:k]
        reconstructs the canonical clause breaks.
    """
    raw_chars: List[str] = []
    breaks: List[int] = []
    pending_break = False

    for ch in punctuated_text:
        if ch in BREAK_PUNCT_SET:
            if raw_chars:
                pending_break = True
        elif ch in PUNCT_STRIP_SET:
            continue
        else:
            if pending_break:
                idx = len(raw_chars)
                if idx > 0 and (not breaks or breaks[-1] != idx):
                    breaks.append(idx)
                pending_break = False
            raw_chars.append(ch)

    raw_text = "".join(raw_chars)
    return raw_text, breaks


def verify_punctuation_invariants(
    punctuated_text: str,
    raw_text: str,
    break_indices: List[int],
    candidate_slots: Optional[List[int]] = None,
) -> None:
    """Hard invariant check; raises AssertionError on any violation."""
    rec_raw, rec_breaks = compute_raw_and_breaks(punctuated_text)
    assert raw_text == rec_raw, f"raw_text mismatch: {raw_text!r} != {rec_raw!r}"
    assert break_indices == rec_breaks, f"break_indices mismatch: {break_indices} != {rec_breaks}"
    assert len(raw_text) >= 6, f"raw_text too short: {raw_text!r}"
    assert not RAW_FORBIDDEN_RE.search(raw_text), f"raw_text has forbidden char: {raw_text!r}"
    assert len(break_indices) >= 1, f"empty break_indices for {raw_text!r}"
    assert break_indices == sorted(set(break_indices)), f"unsorted/dup breaks: {break_indices}"
    assert all(1 <= b < len(raw_text) for b in break_indices), (
        f"break out of bounds for len={len(raw_text)}: {break_indices}"
    )

    # Reconstruct segments and verify exact round-trip
    pts = [0] + break_indices + [len(raw_text)]
    clauses = [raw_text[pts[i] : pts[i + 1]] for i in range(len(pts) - 1)]
    assert all(len(c) > 0 for c in clauses), f"empty clause in {raw_text!r} with {break_indices}"
    assert "".join(clauses) == raw_text, "clause reconstruction mismatch"

    if candidate_slots is not None:
        assert candidate_slots == sorted(set(candidate_slots)), (
            f"candidate_slots not strictly ascending/unique: {candidate_slots}"
        )
        assert all(1 <= s < len(raw_text) for s in candidate_slots), (
            f"candidate_slots out of bounds: {candidate_slots}"
        )
        assert set(break_indices).issubset(set(candidate_slots)), (
            f"candidate_slots {candidate_slots} missing break_indices {break_indices}"
        )


def format_slashed_preview(raw_text: str, break_indices: List[int]) -> str:
    pts = [0] + break_indices + [len(raw_text)]
    return "/".join(raw_text[pts[i] : pts[i + 1]] for i in range(len(pts) - 1))


def suggest_candidate_slots(raw_text: str, break_indices: List[int]) -> List[int]:
    """Build 6-8 strictly ascending candidate_slots (superset of break_indices) for 新高考 A-H 涂卡 mode."""
    n = len(raw_text)
    selected: Set[int] = set(break_indices)
    # Aim for 6-8 total slots (typically break_indices + 3..5 plausible non-break slots)
    target_total = min(8, max(6, len(break_indices) + 4))
    if len(break_indices) >= 4:
        target_total = min(8, len(break_indices) + 3)
    target_total = min(target_total, n - 1)

    # Compute clause span for each interior index
    pts = [0] + break_indices + [n]
    clause_by_pos: Dict[int, Tuple[int, int]] = {}
    for i in range(len(pts) - 1):
        c_st, c_en = pts[i], pts[i + 1]
        for k in range(c_st + 1, c_en):
            clause_by_pos[k] = (c_st, c_en)

    # Score candidate non-break interior positions
    scored: List[Tuple[int, int]] = []
    for k in range(1, n):
        if k in selected:
            continue
        c_st, c_en = clause_by_pos.get(k, (0, n))
        clen = c_en - c_st
        mid_dist = abs((k - c_st) - clen / 2.0)

        score = 0
        # Prefer interior of longer clauses
        if clen >= 6:
            score += 4
        elif clen >= 4:
            score += 2
        elif clen <= 2:
            score -= 3

        # Prefer near middle of clause
        if mid_dist <= 1.5:
            score += 2

        # Classical structural word traps right before or after k
        if raw_text[k - 1] in TRAP_MARKERS:
            score += 3
        if raw_text[k] in TRAP_MARKERS:
            score += 3

        # Slight avoidance of index 1 or n-1 unless short
        if k == 1 or k == n - 1:
            score -= 2

        scored.append((score, k))

    # Deterministic tie-breaking
    scored.sort(key=lambda x: (-x[0], x[1]))

    # Pass 1: enforce minimum gap >= 2 from existing selected slots for clean visual spacing
    for min_gap in (2, 1):
        for _sc, k in scored:
            if len(selected) >= target_total:
                break
            if k in selected:
                continue
            if all(abs(k - s) >= min_gap for s in selected):
                selected.add(k)
        if len(selected) >= target_total:
            break

    return sorted(selected)


def is_balanced_quotes(text: str) -> bool:
    depth = 0
    for ch in text:
        if ch == "“":
            depth += 1
        elif ch == "”":
            depth -= 1
            if depth < 0:
                return False
    return depth == 0


def split_paragraph_sentences(text: str) -> List[str]:
    """Split a classical prose paragraph into complete sentences without breaking inside quotes."""
    sents: List[str] = []
    buf: List[str] = []
    in_quote = False
    n = len(text)
    i = 0
    while i < n:
        ch = text[i]
        buf.append(ch)
        if ch == "“":
            in_quote = True
        elif ch == "”":
            in_quote = False
            # If the quote just closed after terminal punctuation, end sentence here
            if len(buf) >= 2 and buf[-2] in TERMINAL_PUNCT_SET:
                s = "".join(buf).strip()
                if s:
                    sents.append(s)
                buf = []
        elif ch in TERMINAL_PUNCT_SET and not in_quote:
            # Look ahead for closing quote
            if i + 1 < n and text[i + 1] == "”":
                buf.append("”")
                i += 1
            s = "".join(buf).strip()
            if s:
                sents.append(s)
            buf = []
        i += 1
    rem = "".join(buf).strip()
    if rem:
        sents.append(rem)
    return sents


def is_valid_punct_candidate(
    punct_text: str,
    min_raw: int,
    max_raw: int,
    min_breaks: int = 2,
    max_breaks: int = 5,
    min_clause_len: int = 2,
) -> Optional[Tuple[str, List[int]]]:
    """Validate and parse a candidate punctuated classical excerpt."""
    t = punct_text.strip()
    if not t or not ALLOWED_PUNCT_TEXT_RE.fullmatch(t):
        return None
    if not is_balanced_quotes(t):
        return None
    if t[-1] not in TERMINAL_PUNCT_SET and not (len(t) >= 2 and t[-1] == "”" and t[-2] in TERMINAL_PUNCT_SET):
        return None
    # Reject quotes that aren't immediately adjacent to break punct or ends (avoids odd mid-clause quote splits)
    for m in re.finditer(r"“", t):
        pos = m.start()
        if pos > 0 and t[pos - 1] not in BREAK_PUNCT_SET:
            return None
    for m in re.finditer(r"”", t):
        pos = m.start()
        if pos > 0 and t[pos - 1] not in BREAK_PUNCT_SET:
            return None

    raw_text, breaks = compute_raw_and_breaks(t)
    if not (min_raw <= len(raw_text) <= max_raw):
        return None
    if not (min_breaks <= len(breaks) <= max_breaks):
        return None

    pts = [0] + breaks + [len(raw_text)]
    clause_lens = [pts[i + 1] - pts[i] for i in range(len(pts) - 1)]
    if min(clause_lens) < min_clause_len:
        return None
    if max(clause_lens) > 20:
        return None

    return raw_text, breaks


def score_punct_candidate(raw_text: str, breaks: List[int], punct_text: str) -> Tuple[int, int, int]:
    """Higher tuple = better punctuation drill candidate."""
    clue_hits = sum(1 for ch in raw_text if ch in CLUE_MARKERS)
    has_dialogue = 1 if ("曰：" in punct_text or "问：" in punct_text or "对曰" in punct_text) else 0
    # Ideal break count is 3-4, ideal length 24-42
    brk_bonus = 4 if len(breaks) in (3, 4) else (2 if len(breaks) == 2 else 1)
    len_bonus = 4 if 24 <= len(raw_text) <= 44 else 1
    pts = [0] + breaks + [len(raw_text)]
    clause_lens = [pts[i + 1] - pts[i] for i in range(len(pts) - 1)]
    # Prefer well-balanced clause lengths (no huge 16+ char blocks if avoidable)
    balance_bonus = 2 if max(clause_lens) <= 13 else 0
    return (brk_bonus + len_bonus + balance_bonus + min(clue_hits, 6) + has_dialogue * 2, len(breaks), -abs(len(raw_text) - 32))


def load_fangkuai_genres() -> Dict[str, str]:
    genres: Dict[str, str] = {}
    if FANGKUAI_TEXTS_DIR.exists():
        for fp in sorted(FANGKUAI_TEXTS_DIR.glob("texts_*.json")):
            for item in json.loads(fp.read_text(encoding="utf-8")):
                genres[item["title"]] = item.get("genre", "")
    return genres


def format_cm_source_work(rel_parts: Tuple[str, ...]) -> Tuple[str, str]:
    book = rel_parts[0]
    if len(rel_parts) == 1:
        return book, book
    leaf = re.sub(r"^\d+章\s*", "", rel_parts[-1]).strip()
    if book == "孟子" and len(rel_parts) >= 2:
        sec = rel_parts[1].replace("章句", "")
        return book, f"{book}·{sec}"
    if book == "战国策" and len(rel_parts) >= 2:
        return book, f"{book}·{rel_parts[1]}"
    if re.match(r"^第[一二三四五六七八九十百零\d]+[节章节回篇]$", leaf) and len(rel_parts) >= 2:
        return book, f"{book}·{rel_parts[1]}"
    return book, f"{book}·{leaf}"


# ---------------------------------------------------------------------------
# Part A: Punctuation Candidate Slicer
# ---------------------------------------------------------------------------


def build_punctuation_tasks(pron: PronunciationEngine) -> Dict[str, Any]:
    fangkuai_genres = load_fangkuai_genres()

    # 1. Harvest textbook prose candidates grouped by volume -> passage
    tb_by_vol: Dict[str, Dict[str, List[Dict[str, Any]]]] = defaultdict(lambda: defaultdict(list))
    seen_tb_raw: Set[str] = set()

    for fp in sorted(glob.glob(str(PACKS_DIR / "textbook-*" / "passages.json"))):
        pdata = json.loads(Path(fp).read_text(encoding="utf-8"))
        for psg in pdata.get("passages", []):
            title = psg["title"]
            vol = psg["textbook_volume"]
            stage = psg["stage"]

            # Skip poetry/ci/qu passages for punctuation drills
            if title == "木兰诗":
                continue
            if fangkuai_genres.get(title) == "诗词":
                continue

            author = psg.get("author")
            dynasty = psg.get("dynasty")

            for para in psg.get("paragraphs", []):
                ptxt = para["text"].replace("\n", "").strip()
                ptrans = (para.get("translation") or "").strip()
                sents = split_paragraph_sentences(ptxt)

                # Consider single multi-clause sentences + adjacent 2-sentence windows
                windows: List[str] = []
                for s in sents:
                    windows.append(s)
                for i in range(len(sents) - 1):
                    combined = sents[i] + sents[i + 1]
                    windows.append(combined)

                for w in windows:
                    parsed = is_valid_punct_candidate(w, min_raw=16, max_raw=52, min_breaks=2, max_breaks=5)
                    if not parsed:
                        continue
                    raw_text, breaks = parsed
                    if raw_text in seen_tb_raw:
                        continue
                    seen_tb_raw.add(raw_text)
                    sc = score_punct_candidate(raw_text, breaks, w)
                    tb_by_vol[vol][title].append({
                        "score": sc,
                        "punctuated_text": w,
                        "raw_text": raw_text,
                        "break_indices": breaks,
                        "work": title,
                        "author": author,
                        "dynasty": dynasty,
                        "textbook_volume": vol,
                        "stage": stage,
                        "paragraph_translation": ptrans,
                        "is_textbook": True,
                    })

    def select_from_volumes(vol_list: List[str], quota: int, max_per_passage: int) -> List[Dict[str, Any]]:
        # Sort each passage's candidates best-first
        vol_queues: Dict[str, List[Tuple[str, List[Dict[str, Any]]]]] = {}
        for v in vol_list:
            p_list = []
            for title in sorted(tb_by_vol[v].keys()):
                cands = sorted(tb_by_vol[v][title], key=lambda x: x["score"], reverse=True)
                p_list.append((title, cands))
            vol_queues[v] = p_list

        chosen: List[Dict[str, Any]] = []
        used_raws: List[str] = []
        per_passage_cnt: Dict[Tuple[str, str], int] = defaultdict(int)
        # Round-robin across volumes, then across passages inside each volume
        vol_p_cursor: Dict[str, int] = {v: 0 for v in vol_list}
        cand_cursor: Dict[Tuple[str, str], int] = defaultdict(int)

        def overlaps_existing(raw: str) -> bool:
            for prev in used_raws:
                if raw in prev or prev in raw:
                    return True
                # Avoid heavy overlap (>= 12 chars shared prefix/suffix)
                if len(raw) >= 12 and (raw[:12] in prev or raw[-12:] in prev):
                    return True
            return False

        for _round in range(200):
            if len(chosen) >= quota:
                break
            progressed = False
            for v in vol_list:
                if len(chosen) >= quota:
                    break
                plist = vol_queues[v]
                if not plist:
                    continue
                tried = 0
                while tried < len(plist):
                    pidx = vol_p_cursor[v] % len(plist)
                    vol_p_cursor[v] += 1
                    tried += 1
                    title, cands = plist[pidx]
                    key = (v, title)
                    if per_passage_cnt[key] >= max_per_passage:
                        continue
                    cur = cand_cursor[key]
                    picked = None
                    while cur < len(cands):
                        cand = cands[cur]
                        cur += 1
                        if overlaps_existing(cand["raw_text"]):
                            continue
                        picked = cand
                        break
                    cand_cursor[key] = cur
                    if picked is not None:
                        chosen.append(picked)
                        used_raws.append(picked["raw_text"])
                        per_passage_cnt[key] += 1
                        progressed = True
                        break
            if not progressed:
                break
        return chosen

    chosen_junior = select_from_volumes(JUNIOR_VOLS, TARGET_TEXTBOOK_JUNIOR, max_per_passage=3)
    chosen_senior = select_from_volumes(SENIOR_VOLS, TARGET_TEXTBOOK_SENIOR, max_per_passage=3)
    chosen_textbook = chosen_junior + chosen_senior
    tb_raw_set = {x["raw_text"] for x in chosen_textbook}

    # 2. Harvest extracurricular candidates from MIT classical-modern corpus (8 Tier-1 books)
    cm_by_book: Dict[str, List[Dict[str, Any]]] = defaultdict(list)
    seen_cm_raw: Set[str] = set(tb_raw_set)

    for book in TIER1_BOOKS:
        bdir = CORPUS_DIR / book
        if not bdir.exists():
            continue
        author, dynasty = BOOK_META[book]
        for src_path in sorted(bdir.rglob("source.txt")):
            tgt_path = src_path.with_name("target.txt")
            if not tgt_path.exists():
                continue
            src_lines = src_path.read_text(encoding="utf-8", errors="ignore").splitlines()
            tgt_lines = tgt_path.read_text(encoding="utf-8", errors="ignore").splitlines()
            if len(src_lines) != len(tgt_lines):
                continue

            rel_parts = src_path.parent.relative_to(CORPUS_DIR).parts
            _bk, source_work = format_cm_source_work(rel_parts)

            chapter_hits = 0
            for raw_s, raw_t in zip(src_lines, tgt_lines):
                if chapter_hits >= 12:
                    break
                s_txt = raw_s.strip()
                t_txt = raw_t.strip()
                if not (14 <= len(t_txt) <= 180):
                    continue
                if "http" in t_txt.lower() or "www." in t_txt.lower():
                    continue
                parsed = is_valid_punct_candidate(s_txt, min_raw=20, max_raw=56, min_breaks=2, max_breaks=5)
                if not parsed:
                    continue
                raw_text, breaks = parsed
                if raw_text in seen_cm_raw:
                    continue
                seen_cm_raw.add(raw_text)
                sc = score_punct_candidate(raw_text, breaks, s_txt)
                cm_by_book[book].append({
                    "score": sc,
                    "punctuated_text": s_txt,
                    "raw_text": raw_text,
                    "break_indices": breaks,
                    "work": source_work,
                    "book": book,
                    "author": author,
                    "dynasty": dynasty,
                    "textbook_volume": None,
                    "paragraph_translation": t_txt,
                    "is_textbook": False,
                })
                chapter_hits += 1

    # Round-robin across the 8 Tier-1 books, capping 2 per chapter for rich diversity
    chosen_extra: List[Dict[str, Any]] = []
    for bk in TIER1_BOOKS:
        cm_by_book[bk].sort(key=lambda x: x["score"], reverse=True)
    bk_cursors = {bk: 0 for bk in TIER1_BOOKS}
    work_cnt: Dict[str, int] = defaultdict(int)

    for _round in range(50):
        if len(chosen_extra) >= TARGET_EXTRACURRICULAR:
            break
        progressed = False
        for bk in TIER1_BOOKS:
            if len(chosen_extra) >= TARGET_EXTRACURRICULAR:
                break
            cands = cm_by_book[bk]
            cur = bk_cursors[bk]
            while cur < len(cands):
                cand = cands[cur]
                cur += 1
                if work_cnt[cand["work"]] >= 2:
                    continue
                work_cnt[cand["work"]] += 1
                chosen_extra.append(cand)
                progressed = True
                break
            bk_cursors[bk] = cur
        if not progressed:
            break

    # 3. Assemble final 250 punctuation task items with deterministic IDs, slots, and verification
    all_raw_items = chosen_textbook + chosen_extra
    slug_counters: Dict[str, int] = defaultdict(int)
    task_items: List[Dict[str, Any]] = []

    for it in all_raw_items:
        work = it["work"]
        slug = make_ascii_slug(it.get("book") or work, max_len=20)
        slug_counters[slug] += 1
        drill_id = f"d_punct_{slug}_{slug_counters[slug]:03d}"
        assert re.fullmatch(r"^d_punct_[a-z0-9_]+$", drill_id), f"bad drill_id: {drill_id}"

        raw_text = it["raw_text"]
        punct_text = it["punctuated_text"]
        break_indices = it["break_indices"]
        candidate_slots = suggest_candidate_slots(raw_text, break_indices)
        verify_punctuation_invariants(punct_text, raw_text, break_indices, candidate_slots)

        # Determine stage_tags
        if it["is_textbook"]:
            vol = it["textbook_volume"]
            if it["stage"] == "junior":
                stage_tags = ["junior", "zhongkao_core", vol]
            else:
                stage_tags = ["senior", "senior_core", vol]
        else:
            bk = it["book"]
            if bk in ("世说新语", "吕氏春秋", "韩非子", "孟子") and len(raw_text) <= 38 and len(break_indices) <= 3:
                stage_tags = ["junior", "senior"]
            elif len(raw_text) <= 30 and len(break_indices) <= 3:
                stage_tags = ["junior", "senior"]
            else:
                stage_tags = ["senior", "senior_core"]

        # Suggest default difficulty (1..3)
        if len(break_indices) <= 2 and len(raw_text) <= 26:
            diff = 1
        elif len(break_indices) >= 4 or len(raw_text) >= 40:
            diff = 3
        else:
            diff = 2

        cp_raw, _ = pron.annotate(raw_text)
        _, tts_punct = pron.annotate(punct_text)

        task_items.append({
            "drill_id": drill_id,
            "raw_text": raw_text,
            "punctuated_text": punct_text,
            "break_indices": break_indices,
            "slashed_preview": format_slashed_preview(raw_text, break_indices),
            "suggested_candidate_slots": candidate_slots,
            "suggested_difficulty": diff,
            "translation_hint": it["paragraph_translation"],
            "source": {
                "work": work,
                "author": it["author"],
                "dynasty": it["dynasty"],
                "textbook_volume": it["textbook_volume"],
                "is_textbook": it["is_textbook"],
            },
            "stage_tags": stage_tags,
            "context_pinyin_hint": cp_raw,
            "tts_text_hint": tts_punct,
            "audio_key": drill_id,
        })

    # Write batches
    OUT_PUNCT_DIR.mkdir(parents=True, exist_ok=True)
    for old in OUT_PUNCT_DIR.glob("punct_batch_*.json"):
        old.unlink()

    batches_meta: List[Dict[str, Any]] = []
    for idx in range(0, len(task_items), PUNCT_BATCH_SIZE):
        bnum = (idx // PUNCT_BATCH_SIZE) + 1
        batch_id = f"punct_batch_{bnum:03d}"
        chunk = task_items[idx : idx + PUNCT_BATCH_SIZE]
        payload = {
            "schema_version": 1,
            "batch_id": batch_id,
            "task_type": "punctuation_drills",
            "prompt_ref": "pipeline/prompts/06_enrich_v12_exam.md",
            "output_path_expected": f"pipeline/work/enriched_v12_punct/{batch_id}.json",
            "drill_count": len(chunk),
            "textbook_count": sum(1 for x in chunk if x["source"]["is_textbook"]),
            "extracurricular_count": sum(1 for x in chunk if not x["source"]["is_textbook"]),
            "items": chunk,
        }
        out_path = OUT_PUNCT_DIR / f"{batch_id}.json"
        out_path.write_bytes((json.dumps(payload, ensure_ascii=False, indent=2) + "\n").encode("utf-8"))
        batches_meta.append({
            "batch_id": batch_id,
            "file": out_path.name,
            "drill_count": len(chunk),
            "textbook_count": payload["textbook_count"],
            "extracurricular_count": payload["extracurricular_count"],
        })

    vol_counts: Dict[str, int] = defaultdict(int)
    book_counts: Dict[str, int] = defaultdict(int)
    for x in chosen_textbook:
        vol_counts[x["textbook_volume"]] += 1
    for x in chosen_extra:
        book_counts[x["book"]] += 1

    index_payload = {
        "schema_version": 1,
        "task_type": "punctuation_drills",
        "prompt_ref": "pipeline/prompts/06_enrich_v12_exam.md",
        "output_dir_expected": "pipeline/work/enriched_v12_punct/",
        "summary": {
            "total_drills": len(task_items),
            "batch_size": PUNCT_BATCH_SIZE,
            "batch_count": len(batches_meta),
            "textbook_total": len(chosen_textbook),
            "textbook_junior": len(chosen_junior),
            "textbook_senior": len(chosen_senior),
            "extracurricular_total": len(chosen_extra),
            "textbook_by_volume": dict(sorted(vol_counts.items())),
            "extracurricular_by_book": dict(book_counts),
        },
        "batches": batches_meta,
    }
    (OUT_PUNCT_DIR / "index.json").write_bytes(
        (json.dumps(index_payload, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    )
    return index_payload["summary"]


# ---------------------------------------------------------------------------
# Part B: Dictation Candidate Slicer
# ---------------------------------------------------------------------------


def build_dictation_tasks(pron: PronunciationEngine) -> Dict[str, Any]:
    syllabus = json.loads(SYLLABUS_PATH.read_text(encoding="utf-8"))

    # Load all 101 textbook passages indexed by (volume, title)
    passages: Dict[Tuple[str, str], Dict[str, Any]] = {}
    for fp in sorted(glob.glob(str(PACKS_DIR / "textbook-*" / "passages.json"))):
        pdata = json.loads(Path(fp).read_text(encoding="utf-8"))
        for p in pdata.get("passages", []):
            passages[(p["textbook_volume"], p["title"])] = p

    slug_counters: Dict[str, int] = defaultdict(int)
    seen_quotes: Set[str] = set()
    task_items: List[Dict[str, Any]] = []

    # 1. Textbook verified quotes (prose + senior poetry + 木兰诗)
    for entry in syllabus["textbook_quotes"]:
        vol = entry["vol"]
        work = entry["work"]
        genre = entry["genre"]
        quote = entry["quote"].strip()
        assert genre in ("prose", "poetry"), f"invalid genre: {genre}"
        assert quote not in seen_quotes, f"duplicate dictation quote: {quote}"
        seen_quotes.add(quote)

        psg = passages.get((vol, work))
        assert psg is not None, f"missing passage ({vol}, {work}) in textbook packs"

        # Verify verbatim match in passage and capture paragraph translation hint
        matched_trans = ""
        found = False
        for para in psg.get("paragraphs", []):
            pt = para["text"]
            if quote in pt or quote in pt.replace("\n", ""):
                found = True
                matched_trans = (para.get("translation") or "").strip()
                break
        assert found, f"quote NOT verbatim in ({vol}, {work}): {quote!r}"

        slug = make_ascii_slug(work, max_len=20)
        slug_counters[slug] += 1
        drill_id = f"d_dict_{slug}_{slug_counters[slug]:03d}"
        assert re.fullmatch(r"^d_dict_[a-z0-9_]+$", drill_id), f"bad drill_id: {drill_id}"

        stage = psg["stage"]
        if stage == "junior":
            stage_tags = ["junior", "zhongkao_core", vol]
        else:
            stage_tags = ["senior", "senior_core", vol]

        cp_items, tts_txt = pron.annotate(quote)
        # Default difficulty suggestion
        diff = 1 if len(quote) <= 18 else (3 if len(quote) >= 32 else 2)

        task_items.append({
            "drill_id": drill_id,
            "genre": genre,
            "quote_text": quote,
            "source": {
                "work": work,
                "author": psg.get("author"),
                "dynasty": psg.get("dynasty"),
                "textbook_volume": vol,
                "is_textbook": True,
            },
            "stage_tags": stage_tags,
            "suggested_difficulty": diff,
            "translation_hint": matched_trans,
            "context_pinyin_hint": cp_items,
            "tts_text_hint": tts_txt,
            "audio_key": drill_id,
        })

    # 2. Curated Public-Domain TongBian junior poetry quotes
    for entry in syllabus["junior_pd_poetry_quotes"]:
        vol = entry["vol"]
        work = entry["work"]
        quote = entry["quote"].strip()
        assert vol in JUNIOR_VOLS, f"unexpected junior vol: {vol}"
        assert quote not in seen_quotes, f"duplicate junior poetry quote: {quote}"
        seen_quotes.add(quote)

        slug = make_ascii_slug(work, max_len=20)
        slug_counters[slug] += 1
        drill_id = f"d_dict_{slug}_{slug_counters[slug]:03d}"
        assert re.fullmatch(r"^d_dict_[a-z0-9_]+$", drill_id), f"bad drill_id: {drill_id}"

        stage_tags = ["junior", "zhongkao_core", vol]
        cp_items, tts_txt = pron.annotate(quote)
        diff = 1 if len(quote) <= 16 else 2

        task_items.append({
            "drill_id": drill_id,
            "genre": "poetry",
            "quote_text": quote,
            "source": {
                "work": work,
                "author": entry["author"],
                "dynasty": entry["dynasty"],
                "textbook_volume": vol,
                "is_textbook": True,
            },
            "stage_tags": stage_tags,
            "suggested_difficulty": diff,
            "translation_hint": "",
            "context_pinyin_hint": cp_items,
            "tts_text_hint": tts_txt,
            "audio_key": drill_id,
        })

    # Write batches
    OUT_DICT_DIR.mkdir(parents=True, exist_ok=True)
    for old in OUT_DICT_DIR.glob("dict_batch_*.json"):
        old.unlink()

    batches_meta: List[Dict[str, Any]] = []
    for idx in range(0, len(task_items), DICT_BATCH_SIZE):
        bnum = (idx // DICT_BATCH_SIZE) + 1
        batch_id = f"dict_batch_{bnum:03d}"
        chunk = task_items[idx : idx + DICT_BATCH_SIZE]
        payload = {
            "schema_version": 1,
            "batch_id": batch_id,
            "task_type": "dictation_drills",
            "prompt_ref": "pipeline/prompts/06_enrich_v12_exam.md",
            "output_path_expected": f"pipeline/work/enriched_v12_dictation/{batch_id}.json",
            "drill_count": len(chunk),
            "prose_count": sum(1 for x in chunk if x["genre"] == "prose"),
            "poetry_count": sum(1 for x in chunk if x["genre"] == "poetry"),
            "items": chunk,
        }
        out_path = OUT_DICT_DIR / f"{batch_id}.json"
        out_path.write_bytes((json.dumps(payload, ensure_ascii=False, indent=2) + "\n").encode("utf-8"))
        batches_meta.append({
            "batch_id": batch_id,
            "file": out_path.name,
            "drill_count": len(chunk),
            "prose_count": payload["prose_count"],
            "poetry_count": payload["poetry_count"],
        })

    prose_cnt = sum(1 for x in task_items if x["genre"] == "prose")
    poetry_cnt = sum(1 for x in task_items if x["genre"] == "poetry")
    junior_cnt = sum(1 for x in task_items if "junior" in x["stage_tags"])
    senior_cnt = sum(1 for x in task_items if "senior" in x["stage_tags"])
    by_vol: Dict[str, int] = defaultdict(int)
    for x in task_items:
        by_vol[x["source"]["textbook_volume"]] += 1

    index_payload = {
        "schema_version": 1,
        "task_type": "dictation_drills",
        "prompt_ref": "pipeline/prompts/06_enrich_v12_exam.md",
        "output_dir_expected": "pipeline/work/enriched_v12_dictation/",
        "summary": {
            "total_drills": len(task_items),
            "batch_size": DICT_BATCH_SIZE,
            "batch_count": len(batches_meta),
            "prose_total": prose_cnt,
            "poetry_total": poetry_cnt,
            "junior_total": junior_cnt,
            "senior_total": senior_cnt,
            "by_volume": dict(sorted(by_vol.items())),
        },
        "batches": batches_meta,
    }
    (OUT_DICT_DIR / "index.json").write_bytes(
        (json.dumps(index_payload, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    )
    return index_payload["summary"]


def main() -> None:
    pron = PronunciationEngine()
    punct_summary = build_punctuation_tasks(pron)
    dict_summary = build_dictation_tasks(pron)

    print("=== v1.2 Exam Punctuation Tasks Prepared ===")
    for k, v in punct_summary.items():
        print(f"  {k}: {v}")
    print("\n=== v1.2 Exam Dictation Tasks Prepared ===")
    for k, v in dict_summary.items():
        print(f"  {k}: {v}")


if __name__ == "__main__":
    main()
