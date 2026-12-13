#!/usr/bin/env python3
"""Slice all 2,570 non-core single characters appearing in the 101 TongBian passages
into lightweight batches for Google AGY (4 Hydrogen) plain-Chinese dictionary enrichment.

Outputs:
  - pipeline/work/tasks_extra_dict/ed_batch_001.json .. ed_batch_026.json (100 chars/batch)
  - pipeline/work/tasks_extra_dict/index.json
"""

from __future__ import annotations

import glob
import json
import re
from collections import Counter
from pathlib import Path
from typing import Any, Dict, List, Set

import opencc
from pypinyin import Style, pinyin as get_pinyin

from build_extra_dict import clean_sentence_text, make_entry_id
from shuowen_index import ShuowenIndex

ROOT = Path(__file__).resolve().parent.parent.parent
PACKS_DIR = ROOT / "public" / "packs"
TASKS_OUT = ROOT / "pipeline" / "work" / "tasks_extra_dict"

CC_S2T = opencc.OpenCC("s2t")
BATCH_SIZE = 100


def main() -> None:
    core_chars: Set[str] = set()
    for fp in sorted(glob.glob(str(PACKS_DIR / "core-exam-v1" / "entries_*.json"))):
        for ent in json.loads(Path(fp).read_text(encoding="utf-8")).get("entries", []):
            core_chars.add(ent["char"])

    # Scan all 101 TongBian passages for every CJK character, frequency, and sample contexts
    freq: Counter[str] = Counter()
    samples: Dict[str, List[Dict[str, str]]] = {}

    for pf in sorted(glob.glob(str(PACKS_DIR / "textbook-*" / "passages.json"))):
        pdata = json.loads(Path(pf).read_text(encoding="utf-8"))
        for psg in pdata.get("passages", []):
            work = psg["title"]
            for para in psg.get("paragraphs", []):
                ptxt = para["text"]
                for idx, ch in enumerate(ptxt):
                    if "\u4e00" <= ch <= "\u9fff":
                        if ch in core_chars:
                            continue
                        freq[ch] += 1
                        slist = samples.setdefault(ch, [])
                        if len(slist) < 2:
                            stxt, _off = clean_sentence_text(ptxt, idx, 1)
                            if 4 <= len(stxt) <= 40 and all(x["text"] != stxt for x in slist):
                                slist.append({"work": work, "text": stxt})

    shuowen = ShuowenIndex()

    # Sort descending by passage frequency so highest-impact characters are enriched first
    ordered_chars = [ch for ch, _cnt in sorted(freq.items(), key=lambda kv: (-kv[1], ord(kv[0])))]

    TASKS_OUT.mkdir(parents=True, exist_ok=True)
    for old in TASKS_OUT.glob("ed_batch_*.json"):
        old.unlink()

    in_shuowen_cnt = 0
    missing_shuowen_cnt = 0
    batch_files: List[str] = []

    for b_idx in range(0, len(ordered_chars), BATCH_SIZE):
        b_num = (b_idx // BATCH_SIZE) + 1
        batch_id = f"ed_batch_{b_num:03d}"
        chunk = ordered_chars[b_idx : b_idx + BATCH_SIZE]
        items: List[Dict[str, Any]] = []

        for ch in chunk:
            trad = CC_S2T.convert(ch)
            sw = shuowen.lookup(ch, trad_form=trad)
            if sw:
                in_shuowen_cnt += 1
                sw_raw = f"{sw['wordhead']}（{sw['pronunciation']}）：{sw['explanation']}" if sw.get("pronunciation") else f"{sw['wordhead']}：{sw['explanation']}"
                radical = sw.get("radical") or ch
                py_hint = sw.get("pinyin_full") or sw.get("pinyin") or ""
            else:
                missing_shuowen_cnt += 1
                sw_raw = ""
                radical = ch
                py_list = get_pinyin(ch, style=Style.TONE, errors="ignore")
                py_hint = py_list[0][0] if py_list and py_list[0] else ""

            items.append({
                "char": ch,
                "entry_id": make_entry_id(ch, fallback_pinyin=py_hint),
                "trad_form": trad,
                "in_shuowen": bool(sw),
                "passage_freq": freq[ch],
                "radical": radical,
                "pinyin_hint": py_hint,
                "shuowen_raw": sw_raw,
                "sample_contexts": samples.get(ch, []),
            })

        out_path = TASKS_OUT / f"{batch_id}.json"
        out_path.write_text(
            json.dumps({"batch_id": batch_id, "count": len(items), "items": items}, ensure_ascii=False, indent=2) + "\n",
            encoding="utf-8",
        )
        batch_files.append(out_path.name)

    index_obj = {
        "total_chars": len(ordered_chars),
        "in_shuowen": in_shuowen_cnt,
        "missing_from_shuowen": missing_shuowen_cnt,
        "batch_size": BATCH_SIZE,
        "batch_count": len(batch_files),
        "batches": batch_files,
    }
    (TASKS_OUT / "index.json").write_text(json.dumps(index_obj, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("=== Extra Dict Task Slicing Summary ===")
    for k, v in index_obj.items():
        if k != "batches":
            print(f"  {k}: {v}")


if __name__ == "__main__":
    main()
