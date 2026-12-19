#!/usr/bin/env python3
"""Deterministic v1.3.0 Exam Task Slicer for SinoDrill (`extra-exam-v2`).

Produces two clean, verified AGY (4 Hydrogen) enrichment task queues:
  Part A — Classical Sentence Scoring-Point Translation (采分点翻译, 250 drills -> 10 batches x 25):
    - 150 textbook prose sentences from public/packs/textbook-*-v1/passages.json
      covering all 11 TongBian volumes cleanly (70 junior g7a..g9b + 80 senior hs_req1..hs_opt3)
    - 100 extracurricular classical sentences from MIT-licensed
      pipeline/sources/classical-modern/双语数据/ (8 Tier-1 works: 25 junior-accessible + 75 senior)
    - 100% real verified texts (zero hallucination), paired with verified translation hints
    - Output: pipeline/work/tasks_v130_trans/trans_drill_batch_001..010.json + index.json

  Part B — Ancient Cultural Knowledge (古代文化常识, 250 drills -> 10 batches x 25):
    - Reads pipeline/curriculum/v130_culture_syllabus.json (90 junior + 160 senior;
      165 concept_choice + 85 error_spot; balanced across all 6 schema categories)
    - Enriches textbook-linked items with exact author/dynasty from textbook passages
    - Output: pipeline/work/tasks_v130_culture/culture_batch_001..010.json + index.json
"""

from __future__ import annotations

import glob
import json
import re
import sys
from collections import Counter, defaultdict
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
CULTURE_SYLLABUS_PATH = PIPELINE_DIR / "curriculum" / "v130_culture_syllabus.json"

OUT_TRANS_DIR = PIPELINE_DIR / "work" / "tasks_v130_trans"
OUT_CULTURE_DIR = PIPELINE_DIR / "work" / "tasks_v130_culture"

if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

from build_packs import PronunciationEngine  # noqa: E402

# ---------------------------------------------------------------------------
# Constants & Curriculum Metadata
# ---------------------------------------------------------------------------

TRANS_BATCH_SIZE = 25
CULTURE_BATCH_SIZE = 25

TARGET_TB_JUNIOR = 70
TARGET_TB_SENIOR = 80
TARGET_EXTRA_JUNIOR = 25
TARGET_EXTRA_SENIOR = 75

JUNIOR_VOLS = ["g7a", "g7b", "g8a", "g8b", "g9a", "g9b"]
SENIOR_VOLS = ["hs_req1", "hs_req2", "hs_opt1", "hs_opt2", "hs_opt3"]

# Exact per-volume quotas summing to 70 junior + 80 senior = 150 textbook sentences
JUNIOR_VOL_QUOTA = {
    "g7a": 12,
    "g7b": 12,
    "g8a": 12,
    "g8b": 12,
    "g9a": 10,
    "g9b": 12,
}
SENIOR_VOL_QUOTA = {
    "hs_req1": 16,
    "hs_req2": 16,
    "hs_opt1": 16,
    "hs_opt2": 16,
    "hs_opt3": 16,
}

# Skip poetry/ci/qu and modern semi-classical letters for classical prose translation
SKIP_TEXTBOOK_TITLES = {"木兰诗", "与妻书"}

ALLOWED_SENTENCE_RE = re.compile(r"^[\u4e00-\u9fff，。！？；：、“”‘’]+$")
PUNCT_STRIP_RE = re.compile(r"[，。！？、；：“”‘’（）《》〈〉【】—…·,.!?;:\"'()\[\]<>/\\\s]+")
TERMINAL_PUNCT_SET = set("。！？")

TIER1_BOOKS = [
    "史记",
    "左传",
    "战国策",
    "世说新语",
    "资治通鉴",
    "孟子",
    "韩非子",
    "吕氏春秋",
]

JUNIOR_FRIENDLY_BOOKS = [
    "世说新语",
    "韩非子",
    "吕氏春秋",
    "孟子",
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

CLASSIC_WORK_META: Dict[str, Tuple[Optional[str], Optional[str]]] = {
    "史记": ("司马迁", "西汉"),
    "史记·秦始皇本纪": ("司马迁", "西汉"),
    "史记·天官书": ("司马迁", "西汉"),
    "汉书": ("班固", "东汉"),
    "汉书·百官公卿表": ("班固", "东汉"),
    "汉书·律历志": ("班固", "东汉"),
    "汉书·西域传": ("班固", "东汉"),
    "汉书·张骞传": ("班固", "东汉"),
    "汉书·地理志": ("班固", "东汉"),
    "后汉书": ("范晔", "南朝宋"),
    "三国志": ("陈寿", "西晋"),
    "晋书": ("房玄龄等", "唐"),
    "隋书·经籍志": ("魏征等", "唐"),
    "新唐书": ("欧阳修、宋祁", "北宋"),
    "新唐书·百官志": ("欧阳修、宋祁", "北宋"),
    "新唐书·兵志": ("欧阳修、宋祁", "北宋"),
    "新唐书·选举志": ("欧阳修、宋祁", "北宋"),
    "唐六典": ("李林甫等", "唐"),
    "宋史": ("脱脱等", "元"),
    "宋史·职官志": ("脱脱等", "元"),
    "宋史·选举志": ("脱脱等", "元"),
    "宋史·艺文志": ("脱脱等", "元"),
    "宋史·地理志": ("脱脱等", "元"),
    "元史·地理志": ("宋濂等", "明"),
    "明史·职官志": ("张廷玉等", "清"),
    "明史·选举志": ("张廷玉等", "清"),
    "明史·礼志": ("张廷玉等", "清"),
    "明史·地理志": ("张廷玉等", "清"),
    "清史稿": ("赵尔巽等", "近代"),
    "清史稿·职官志": ("赵尔巽等", "近代"),
    "资治通鉴": ("司马光", "北宋"),
    "左传": ("左丘明", "春秋"),
    "国语": ("左丘明", "春秋"),
    "战国策": ("刘向编", "西汉"),
    "礼记": ("戴圣编", "西汉"),
    "礼记·月令": ("戴圣编", "西汉"),
    "礼记·乐记": ("戴圣编", "西汉"),
    "礼记·大传": ("戴圣编", "西汉"),
    "礼记·昏义": ("戴圣编", "西汉"),
    "礼记·曲礼": ("戴圣编", "西汉"),
    "大戴礼记": ("戴德编", "西汉"),
    "周礼": ("佚名", "先秦"),
    "尚书": ("佚名", "先秦"),
    "尚书·禹贡": ("佚名", "先秦"),
    "诗经": ("佚名", "先秦"),
    "论语": ("孔子及其弟子", "春秋"),
    "孟子": ("孟子及其弟子", "战国"),
    "尔雅": ("佚名", "先秦"),
    "吕氏春秋": ("吕不韦", "战国"),
    "淮南子": ("刘安等", "西汉"),
    "说文解字": ("许慎", "东汉"),
    "白虎通义": ("班固", "东汉"),
    "华阳国志": ("常璩", "东晋"),
    "世说新语": ("刘义庆", "南朝宋"),
    "水经注": ("郦道元", "北魏"),
    "荆楚岁时记": ("宗懔", "南朝梁"),
    "东京梦华录": ("孟元老", "南宋"),
    "闻王昌龄左迁龙标遥有此寄": ("李白", "唐"),
    "曲江二首": ("杜甫", "唐"),
    "赠别": ("杜牧", "唐"),
    "元日": ("王安石", "北宋"),
    "饮马长城窟行": ("佚名", "汉"),
}

# Classical grammar / scoring-point richness vocabulary
SCORING_CUE_CHARS = set(
    "之以于为其而则乃遂使谓者也所莫盖夫既悉举属谢顾诣遣亡固诚殆虽然苟非"
    "乎焉矣哉何孰安弗勿毋尝曾卒竟方适即因故若如犹岂微向素徒克堪胜达绝假"
    "易劝却负引去走趋涕汤兵鄙病察朝乘辞从度复过恨胡或疾间见解怜内期奇迁"
    "请穷善少是书数率说私望恶相信兴行幸修徐许阳要宜遗阴再造知致质治诸坐"
)

# Chronicle stub prefix regex to avoid dry date-only entries in Zuozhuan/Zizhi Tongjian
CHRONICLE_STUB_RE = re.compile(
    r"^(?:[春秋冬夏]，)?(?:[一二三四五六七八九十百]+年|[元二三四五六七八九十]+月|甲|乙|丙|丁|戊|己|庚|辛|壬|癸)"
)

# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------


def make_ascii_slug(text: str, max_len: int = 20) -> str:
    base = re.sub(r"[《》·（）()，。！？、\s]+", "", text)
    parts = get_pinyin(base, style=Style.NORMAL, errors="ignore")
    raw = "".join(p[0] for p in parts if p)
    raw = raw.replace("ü", "v").replace("u:", "v")
    cleaned = re.sub(r"[^a-z0-9]+", "", raw.lower())
    return (cleaned or "wenyan")[:max_len]


def is_balanced_quotes(text: str) -> bool:
    for open_q, close_q in (("“", "”"), ("‘", "’")):
        depth = 0
        for ch in text:
            if ch == open_q:
                depth += 1
            elif ch == close_q:
                depth -= 1
                if depth < 0:
                    return False
        if depth != 0:
            return False
    return True


def split_sentences(text: str) -> List[str]:
    """Split classical or modern paragraph into complete sentences without breaking inside quotes."""
    sents: List[str] = []
    buf: List[str] = []
    quote_depth = 0
    n = len(text)
    i = 0
    while i < n:
        ch = text[i]
        buf.append(ch)
        if ch == "“":
            quote_depth += 1
        elif ch == "”":
            quote_depth = max(0, quote_depth - 1)
            if quote_depth == 0 and len(buf) >= 2 and buf[-2] in TERMINAL_PUNCT_SET:
                s = "".join(buf).strip()
                if s:
                    sents.append(s)
                buf = []
        elif ch in TERMINAL_PUNCT_SET and quote_depth == 0:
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


def is_clean_translation_sentence(text: str, min_len: int, max_len: int) -> bool:
    t = text.strip()
    if not (min_len <= len(t) <= max_len):
        return False
    if not ALLOWED_SENTENCE_RE.fullmatch(t):
        return False
    if not is_balanced_quotes(t):
        return False
    # Must end with terminal punctuation (optionally followed by closing quote)
    if t[-1] not in TERMINAL_PUNCT_SET and not (
        len(t) >= 2 and t[-1] == "”" and t[-2] in TERMINAL_PUNCT_SET
    ):
        return False
    raw = PUNCT_STRIP_RE.sub("", t)
    if len(raw) < max(10, min_len - 3):
        return False
    # Avoid bare one-character interjections or pure enumeration
    if "、" in t and t.count("、") >= 4:
        return False
    return True


def score_translation_candidate(sent: str, is_extra: bool = False) -> Tuple[int, int, int]:
    """Score classical sentence for scoring-point translation richness (2-4 testable points)."""
    raw = PUNCT_STRIP_RE.sub("", sent)
    cue_hits = sum(1 for ch in raw if ch in SCORING_CUE_CHARS)
    # Bonus for classic syntactic patterns (judgment, passive, preposition, rhetorical, causative)
    syntax_bonus = 0
    if any(p in sent for p in ("所以", "何以", "无乃", "得无", "不亦", "以为", "为……所", "然则", "是以")):
        syntax_bonus += 4
    if ("者，" in sent or "者" in sent) and ("也。" in sent or "也！" in sent or "也？" in sent):
        syntax_bonus += 3
    if any(p in sent for p in ("见", "为", "于", "之", "以", "其", "所")):
        syntax_bonus += min(4, sum(1 for p in ("于", "之", "以", "其", "所", "而", "则", "乃") if p in sent))
    if "，" in sent or "；" in sent:
        syntax_bonus += 2
    if is_extra and CHRONICLE_STUB_RE.match(sent):
        syntax_bonus -= 8
    # Ideal length around 22-34 chars
    len_bonus = 4 if 18 <= len(sent) <= 36 else 1
    return (syntax_bonus + min(cue_hits, 8) + len_bonus, cue_hits, -abs(len(sent) - 26))


def extract_translation_hint(para_sents: List[str], sent_idx: int, para_trans: str) -> str:
    """Return the most focused verified translation hint from paragraph translation."""
    pt = para_trans.strip()
    if not pt:
        return ""
    if len(para_sents) == 1 or len(pt) <= 180:
        return pt
    t_sents = split_sentences(pt)
    if len(t_sents) == len(para_sents) and 0 <= sent_idx < len(t_sents):
        return t_sents[sent_idx]
    # Proportional window of 2-3 modern sentences covering sent_idx
    if t_sents:
        ratio = sent_idx / max(len(para_sents), 1)
        center = min(len(t_sents) - 1, int(round(ratio * len(t_sents))))
        lo = max(0, center - 1)
        hi = min(len(t_sents), center + 2)
        excerpt = "".join(t_sents[lo:hi])
        if excerpt:
            return excerpt
    return pt[:260]


# ---------------------------------------------------------------------------
# Part A: Classical Sentence Translation Tasks (250 = 150 textbook + 100 extra)
# ---------------------------------------------------------------------------


def build_translation_tasks(pron: PronunciationEngine) -> Dict[str, Any]:
    fangkuai_genres = load_fangkuai_genres()

    # 1. Harvest textbook prose sentences grouped by volume -> passage
    tb_by_vol: Dict[str, Dict[str, List[Dict[str, Any]]]] = defaultdict(lambda: defaultdict(list))
    seen_tb_raw: Set[str] = set()

    for fp in sorted(glob.glob(str(PACKS_DIR / "textbook-*" / "passages.json"))):
        pdata = json.loads(Path(fp).read_text(encoding="utf-8"))
        for psg in pdata.get("passages", []):
            title = psg["title"]
            vol = psg["textbook_volume"]
            stage = psg["stage"]

            if title in SKIP_TEXTBOOK_TITLES:
                continue
            if fangkuai_genres.get(title) == "诗词":
                continue

            author = psg.get("author")
            dynasty = psg.get("dynasty")

            for para in psg.get("paragraphs", []):
                ptxt = para["text"].replace("\n", "").strip()
                ptrans = (para.get("translation") or "").strip()
                if not ptrans:
                    continue
                sents = split_sentences(ptxt)
                for s_idx, sent in enumerate(sents):
                    if not is_clean_translation_sentence(sent, min_len=12, max_len=45):
                        continue
                    raw = PUNCT_STRIP_RE.sub("", sent)
                    if raw in seen_tb_raw:
                        continue
                    seen_tb_raw.add(raw)
                    hint = extract_translation_hint(sents, s_idx, ptrans)
                    sc = score_translation_candidate(sent, is_extra=False)
                    tb_by_vol[vol][title].append({
                        "score": sc,
                        "source_text": sent,
                        "raw_text": raw,
                        "reference_translation_hint": hint,
                        "work": title,
                        "author": author,
                        "dynasty": dynasty,
                        "textbook_volume": vol,
                        "stage": stage,
                        "is_textbook": True,
                    })

    def select_volume_sentences(vol: str, quota: int, used_raws: List[str]) -> List[Dict[str, Any]]:
        plist: List[Tuple[str, List[Dict[str, Any]]]] = []
        for title in sorted(tb_by_vol[vol].keys()):
            cands = sorted(tb_by_vol[vol][title], key=lambda x: x["score"], reverse=True)
            if cands:
                plist.append((title, cands))

        chosen: List[Dict[str, Any]] = []
        cursors = {title: 0 for title, _ in plist}

        def overlaps(raw: str) -> bool:
            for prev in used_raws:
                if raw in prev or prev in raw:
                    return True
                if len(raw) >= 10 and (raw[:10] in prev or raw[-10:] in prev):
                    return True
            return False

        for _round in range(50):
            if len(chosen) >= quota:
                break
            progressed = False
            for title, cands in plist:
                if len(chosen) >= quota:
                    break
                cur = cursors[title]
                while cur < len(cands):
                    cand = cands[cur]
                    cur += 1
                    if overlaps(cand["raw_text"]):
                        continue
                    chosen.append(cand)
                    used_raws.append(cand["raw_text"])
                    progressed = True
                    break
                cursors[title] = cur
            if not progressed:
                break

        assert len(chosen) == quota, f"Volume {vol}: expected {quota} sentences, got {len(chosen)}"
        return chosen

    used_raws: List[str] = []
    chosen_tb_junior: List[Dict[str, Any]] = []
    for vol in JUNIOR_VOLS:
        chosen_tb_junior.extend(select_volume_sentences(vol, JUNIOR_VOL_QUOTA[vol], used_raws))

    chosen_tb_senior: List[Dict[str, Any]] = []
    for vol in SENIOR_VOLS:
        chosen_tb_senior.extend(select_volume_sentences(vol, SENIOR_VOL_QUOTA[vol], used_raws))

    chosen_textbook = chosen_tb_junior + chosen_tb_senior
    assert len(chosen_tb_junior) == TARGET_TB_JUNIOR
    assert len(chosen_tb_senior) == TARGET_TB_SENIOR

    # 2. Harvest extracurricular sentences from MIT classical-modern corpus (8 Tier-1 works)
    cm_by_book: Dict[str, List[Dict[str, Any]]] = defaultdict(list)
    seen_cm_raw: Set[str] = set(used_raws)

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
                if chapter_hits >= 10:
                    break
                s_txt = raw_s.strip()
                t_txt = raw_t.strip()
                if not is_clean_translation_sentence(s_txt, min_len=14, max_len=42):
                    continue
                if not (12 <= len(t_txt) <= 180):
                    continue
                if any(bad in t_txt.lower() for bad in ("http", "www.", "【", "注：", "注释")):
                    continue
                if CHRONICLE_STUB_RE.match(s_txt):
                    continue
                raw = PUNCT_STRIP_RE.sub("", s_txt)
                if raw in seen_cm_raw:
                    continue
                seen_cm_raw.add(raw)
                sc = score_translation_candidate(s_txt, is_extra=True)
                cm_by_book[book].append({
                    "score": sc,
                    "source_text": s_txt,
                    "raw_text": raw,
                    "reference_translation_hint": t_txt,
                    "work": source_work,
                    "book": book,
                    "author": author,
                    "dynasty": dynasty,
                    "textbook_volume": None,
                    "is_textbook": False,
                })
                chapter_hits += 1

    for bk in TIER1_BOOKS:
        cm_by_book[bk].sort(key=lambda x: x["score"], reverse=True)

    # Pick 25 junior-accessible extracurricular sentences (shorter 14-28 chars from accessible Tier-1 books)
    chosen_extra_junior: List[Dict[str, Any]] = []
    extra_used_raws: Set[str] = set(used_raws)
    work_cnt: Dict[str, int] = defaultdict(int)
    j_cursors = {bk: 0 for bk in JUNIOR_FRIENDLY_BOOKS}

    for _round in range(40):
        if len(chosen_extra_junior) >= TARGET_EXTRA_JUNIOR:
            break
        progressed = False
        for bk in JUNIOR_FRIENDLY_BOOKS:
            if len(chosen_extra_junior) >= TARGET_EXTRA_JUNIOR:
                break
            cands = cm_by_book[bk]
            cur = j_cursors[bk]
            while cur < len(cands):
                cand = cands[cur]
                cur += 1
                if cand["raw_text"] in extra_used_raws:
                    continue
                if len(cand["source_text"]) > 28:
                    continue
                if work_cnt[cand["work"]] >= 2:
                    continue
                item = dict(cand)
                item["extra_stage"] = "junior"
                chosen_extra_junior.append(item)
                extra_used_raws.add(cand["raw_text"])
                work_cnt[cand["work"]] += 1
                progressed = True
                break
            j_cursors[bk] = cur
        if not progressed:
            break

    assert len(chosen_extra_junior) == TARGET_EXTRA_JUNIOR, (
        f"Expected {TARGET_EXTRA_JUNIOR} junior extracurricular, got {len(chosen_extra_junior)}"
    )

    # Pick 75 senior extracurricular sentences balanced across all 8 Tier-1 books
    chosen_extra_senior: List[Dict[str, Any]] = []
    s_cursors = {bk: 0 for bk in TIER1_BOOKS}

    for _round in range(60):
        if len(chosen_extra_senior) >= TARGET_EXTRA_SENIOR:
            break
        progressed = False
        for bk in TIER1_BOOKS:
            if len(chosen_extra_senior) >= TARGET_EXTRA_SENIOR:
                break
            cands = cm_by_book[bk]
            cur = s_cursors[bk]
            while cur < len(cands):
                cand = cands[cur]
                cur += 1
                if cand["raw_text"] in extra_used_raws:
                    continue
                if len(cand["source_text"]) < 16:
                    continue
                if work_cnt[cand["work"]] >= 2:
                    continue
                item = dict(cand)
                item["extra_stage"] = "senior"
                chosen_extra_senior.append(item)
                extra_used_raws.add(cand["raw_text"])
                work_cnt[cand["work"]] += 1
                progressed = True
                break
            s_cursors[bk] = cur
        if not progressed:
            break

    assert len(chosen_extra_senior) == TARGET_EXTRA_SENIOR, (
        f"Expected {TARGET_EXTRA_SENIOR} senior extracurricular, got {len(chosen_extra_senior)}"
    )

    # 3. Assemble final 250 translation task items
    all_raw = chosen_textbook + chosen_extra_junior + chosen_extra_senior
    assert len(all_raw) == 250

    slug_counters: Dict[str, int] = defaultdict(int)
    seen_ids: Set[str] = set()
    task_items: List[Dict[str, Any]] = []

    for it in all_raw:
        work = it["work"]
        slug = make_ascii_slug(it.get("book") or work, max_len=20)
        slug_counters[slug] += 1
        drill_id = f"d_trans_{slug}_{slug_counters[slug]:03d}"
        assert re.fullmatch(r"^d_trans_[a-z0-9_]+$", drill_id), f"bad drill_id: {drill_id}"
        assert drill_id not in seen_ids, f"duplicate drill_id: {drill_id}"
        seen_ids.add(drill_id)

        src_text = it["source_text"]
        if it["is_textbook"]:
            vol = it["textbook_volume"]
            if it["stage"] == "junior":
                stage_tags = ["junior", "zhongkao_core", vol]
                diff = 1 if len(src_text) <= 22 else 2
            else:
                stage_tags = ["senior", "senior_core", vol]
                diff = 2 if len(src_text) <= 30 else 3
        else:
            if it["extra_stage"] == "junior":
                stage_tags = ["junior", "senior"]
                diff = 1 if len(src_text) <= 20 else 2
            else:
                stage_tags = ["senior", "senior_core"]
                diff = 2 if len(src_text) <= 30 else 3

        cp_items, tts_txt = pron.annotate(src_text)

        task_items.append({
            "drill_id": drill_id,
            "source_text": src_text,
            "reference_translation_hint": it["reference_translation_hint"],
            "source": {
                "work": work,
                "author": it["author"],
                "dynasty": it["dynasty"],
                "textbook_volume": it["textbook_volume"],
                "is_textbook": it["is_textbook"],
            },
            "stage_tags": stage_tags,
            "difficulty": diff,
            "context_pinyin_hint": cp_items,
            "tts_text_hint": tts_txt,
            "audio_key": drill_id,
        })

    # Write 10 batches of 25 items each
    OUT_TRANS_DIR.mkdir(parents=True, exist_ok=True)
    for old in OUT_TRANS_DIR.glob("trans_drill_batch_*.json"):
        old.unlink()

    batches_meta: List[Dict[str, Any]] = []
    for idx in range(0, len(task_items), TRANS_BATCH_SIZE):
        bnum = (idx // TRANS_BATCH_SIZE) + 1
        batch_id = f"trans_drill_batch_{bnum:03d}"
        chunk = task_items[idx : idx + TRANS_BATCH_SIZE]
        payload = {
            "schema_version": 1,
            "batch_id": batch_id,
            "task_type": "translation_drills",
            "prompt_ref": "pipeline/prompts/08_enrich_v130_exam_v2.md",
            "output_path_expected": f"pipeline/work/enriched_v130_trans/{batch_id}.json",
            "drill_count": len(chunk),
            "textbook_count": sum(1 for x in chunk if x["source"]["is_textbook"]),
            "extracurricular_count": sum(1 for x in chunk if not x["source"]["is_textbook"]),
            "items": chunk,
        }
        out_path = OUT_TRANS_DIR / f"{batch_id}.json"
        out_path.write_bytes((json.dumps(payload, ensure_ascii=False, indent=2) + "\n").encode("utf-8"))
        batches_meta.append({
            "batch_id": batch_id,
            "file": out_path.name,
            "drill_count": len(chunk),
            "textbook_count": payload["textbook_count"],
            "extracurricular_count": payload["extracurricular_count"],
        })

    vol_counts = Counter(x["textbook_volume"] for x in chosen_textbook)
    book_counts = Counter(x["book"] for x in (chosen_extra_junior + chosen_extra_senior))

    index_payload = {
        "schema_version": 1,
        "task_type": "translation_drills",
        "prompt_ref": "pipeline/prompts/08_enrich_v130_exam_v2.md",
        "output_dir_expected": "pipeline/work/enriched_v130_trans/",
        "summary": {
            "total_drills": len(task_items),
            "batch_size": TRANS_BATCH_SIZE,
            "batch_count": len(batches_meta),
            "textbook_total": len(chosen_textbook),
            "textbook_junior": len(chosen_tb_junior),
            "textbook_senior": len(chosen_tb_senior),
            "extracurricular_total": len(chosen_extra_junior) + len(chosen_extra_senior),
            "extracurricular_junior_accessible": len(chosen_extra_junior),
            "extracurricular_senior": len(chosen_extra_senior),
            "textbook_by_volume": dict(sorted(vol_counts.items())),
            "extracurricular_by_book": dict(book_counts),
        },
        "batches": batches_meta,
    }
    (OUT_TRANS_DIR / "index.json").write_bytes(
        (json.dumps(index_payload, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    )
    return index_payload["summary"]


# ---------------------------------------------------------------------------
# Part B: Ancient Cultural Knowledge Tasks (250 items -> 10 batches x 25)
# ---------------------------------------------------------------------------


def build_culture_tasks(pron: PronunciationEngine) -> Dict[str, Any]:
    syllabus = json.loads(CULTURE_SYLLABUS_PATH.read_text(encoding="utf-8"))
    raw_items = syllabus.get("items", [])
    assert len(raw_items) == 250, f"Expected 250 syllabus items, got {len(raw_items)}"

    # Load textbook passages for exact author/dynasty lookup
    passages: Dict[Tuple[str, str], Dict[str, Any]] = {}
    for fp in sorted(glob.glob(str(PACKS_DIR / "textbook-*" / "passages.json"))):
        pdata = json.loads(Path(fp).read_text(encoding="utf-8"))
        for p in pdata.get("passages", []):
            passages[(p["textbook_volume"], p["title"])] = p

    seen_ids: Set[str] = set()
    seen_terms: Set[str] = set()
    by_cat: Dict[str, List[Dict[str, Any]]] = defaultdict(list)

    for entry in raw_items:
        did = entry["drill_id"]
        term = entry["term"]
        cat = entry["category"]
        subtype = entry["subtype"]
        vol = entry.get("textbook_volume")
        work = entry["suggested_work"]

        assert re.fullmatch(r"^d_cult_[a-z0-9_]+$", did), f"bad culture drill_id: {did}"
        assert did not in seen_ids, f"duplicate culture drill_id: {did}"
        assert term not in seen_terms, f"duplicate culture term: {term}"
        seen_ids.add(did)
        seen_terms.add(term)

        if vol is not None:
            psg = passages.get((vol, work))
            assert psg is not None, f"Missing textbook passage ({vol}, {work}) for {did}"
            author = psg.get("author")
            dynasty = psg.get("dynasty")
            is_tb = True
        else:
            author, dynasty = CLASSIC_WORK_META.get(work, (None, None))
            is_tb = False

        cp_hint, tts_hint = pron.annotate(term)

        by_cat[cat].append({
            "drill_id": did,
            "subtype": subtype,
            "category": cat,
            "term": term,
            "source": {
                "work": work,
                "author": author,
                "dynasty": dynasty,
                "textbook_volume": vol,
                "is_textbook": is_tb,
            },
            "stage_tags": entry["stage_tags"],
            "difficulty": entry["difficulty"],
            "context_pinyin_hint": cp_hint,
            "tts_text_hint": tts_hint,
            "audio_key": did,
        })

    # Round-robin interleave across the 6 categories so every batch of 25 is balanced
    cat_order = ["official", "etiquette", "exam", "calendar", "geography", "kinship"]
    interleaved: List[Dict[str, Any]] = []
    max_len = max(len(by_cat[c]) for c in cat_order)
    for i in range(max_len):
        for c in cat_order:
            if i < len(by_cat[c]):
                interleaved.append(by_cat[c][i])

    assert len(interleaved) == 250

    OUT_CULTURE_DIR.mkdir(parents=True, exist_ok=True)
    for old in OUT_CULTURE_DIR.glob("culture_batch_*.json"):
        old.unlink()

    batches_meta: List[Dict[str, Any]] = []
    for idx in range(0, len(interleaved), CULTURE_BATCH_SIZE):
        bnum = (idx // CULTURE_BATCH_SIZE) + 1
        batch_id = f"culture_batch_{bnum:03d}"
        chunk = interleaved[idx : idx + CULTURE_BATCH_SIZE]
        payload = {
            "schema_version": 1,
            "batch_id": batch_id,
            "task_type": "culture_drills",
            "prompt_ref": "pipeline/prompts/08_enrich_v130_exam_v2.md",
            "output_path_expected": f"pipeline/work/enriched_v130_culture/{batch_id}.json",
            "drill_count": len(chunk),
            "junior_count": sum(1 for x in chunk if "junior" in x["stage_tags"]),
            "senior_count": sum(1 for x in chunk if "senior" in x["stage_tags"]),
            "concept_choice_count": sum(1 for x in chunk if x["subtype"] == "concept_choice"),
            "error_spot_count": sum(1 for x in chunk if x["subtype"] == "error_spot"),
            "items": chunk,
        }
        out_path = OUT_CULTURE_DIR / f"{batch_id}.json"
        out_path.write_bytes((json.dumps(payload, ensure_ascii=False, indent=2) + "\n").encode("utf-8"))
        batches_meta.append({
            "batch_id": batch_id,
            "file": out_path.name,
            "drill_count": len(chunk),
            "junior_count": payload["junior_count"],
            "senior_count": payload["senior_count"],
            "concept_choice_count": payload["concept_choice_count"],
            "error_spot_count": payload["error_spot_count"],
        })

    cat_counts = Counter(x["category"] for x in interleaved)
    sub_counts = Counter(x["subtype"] for x in interleaved)
    junior_cnt = sum(1 for x in interleaved if "junior" in x["stage_tags"])
    senior_cnt = sum(1 for x in interleaved if "senior" in x["stage_tags"])

    index_payload = {
        "schema_version": 1,
        "task_type": "culture_drills",
        "prompt_ref": "pipeline/prompts/08_enrich_v130_exam_v2.md",
        "output_dir_expected": "pipeline/work/enriched_v130_culture/",
        "summary": {
            "total_drills": len(interleaved),
            "batch_size": CULTURE_BATCH_SIZE,
            "batch_count": len(batches_meta),
            "junior_total": junior_cnt,
            "senior_total": senior_cnt,
            "by_category": dict(cat_counts),
            "by_subtype": dict(sub_counts),
        },
        "batches": batches_meta,
    }
    (OUT_CULTURE_DIR / "index.json").write_bytes(
        (json.dumps(index_payload, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    )
    return index_payload["summary"]


def main() -> None:
    pron = PronunciationEngine()
    trans_summary = build_translation_tasks(pron)
    culture_summary = build_culture_tasks(pron)

    print("=== v1.3.0 Exam Translation Tasks Prepared ===")
    for k, v in trans_summary.items():
        print(f"  {k}: {v}")
    print("\n=== v1.3.0 Exam Culture Tasks Prepared ===")
    for k, v in culture_summary.items():
        print(f"  {k}: {v}")


if __name__ == "__main__":
    main()
