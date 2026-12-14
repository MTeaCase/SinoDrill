#!/usr/bin/env python3
"""Export legacy annotation-style translations in core-exam-v1 for 4 Hydrogen cleanup.

Scans `public/packs/core-exam-v1/sentences_*.json` for sentences whose `translation`
starts with `（` (textbook gloss note snippets like `（归园田居·其一）爱：喜爱；性本爱丘山`)
and writes deterministic 100-item JSON batches under `pipeline/work/tasks_v121_trans/`.
"""

from __future__ import annotations

import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PACK_DIR = ROOT / "public" / "packs" / "core-exam-v1"
OUT_DIR = ROOT / "pipeline" / "work" / "tasks_v121_trans"
ANNOTATION_RE = re.compile(r"^（[^）]+）")
BATCH_SIZE = 100


def load_sense_lookup() -> dict[str, dict[str, str]]:
    lookup: dict[str, dict[str, str]] = {}
    for entry_file in sorted(PACK_DIR.glob("entries_*.json")):
        data = json.loads(entry_file.read_text(encoding="utf-8"))
        for entry in data.get("entries", []):
            headword = entry.get("char", "")
            for sense in entry.get("senses", []):
                lookup[sense["sense_id"]] = {
                    "char": headword,
                    "pinyin": sense.get("pinyin", ""),
                    "pos": sense.get("pos", ""),
                    "gloss": sense.get("gloss", ""),
                }
    return lookup


def main() -> None:
    sense_lookup = load_sense_lookup()
    tasks: list[dict] = []

    for sent_file in sorted(PACK_DIR.glob("sentences_*.json")):
        data = json.loads(sent_file.read_text(encoding="utf-8"))
        for s in data.get("sentences", []):
            trans = (s.get("translation") or "").strip()
            if not ANNOTATION_RE.match(trans):
                continue
            sense_info = sense_lookup.get(s.get("sense_id", ""), {})
            tasks.append(
                {
                    "sentence_id": s["sentence_id"],
                    "entry_id": s["entry_id"],
                    "sense_id": s["sense_id"],
                    "target_char": sense_info.get("char", ""),
                    "target_pinyin": sense_info.get("pinyin", ""),
                    "target_gloss": sense_info.get("gloss", ""),
                    "text": s["text"],
                    "target_span": s["target_span"],
                    "source_work": (s.get("source") or {}).get("work", ""),
                    "legacy_note": trans,
                }
            )

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    for old in OUT_DIR.glob("trans_batch_*.json"):
        old.unlink()

    total_batches = 0
    for idx in range(0, len(tasks), BATCH_SIZE):
        batch_num = idx // BATCH_SIZE + 1
        chunk = tasks[idx : idx + BATCH_SIZE]
        out_path = OUT_DIR / f"trans_batch_{batch_num:03d}.json"
        out_path.write_text(
            json.dumps(
                {
                    "batch_id": f"trans_batch_{batch_num:03d}",
                    "count": len(chunk),
                    "items": chunk,
                },
                ensure_ascii=False,
                indent=2,
            )
            + "\n",
            encoding="utf-8",
        )
        total_batches += 1

    print(f"Exported {len(tasks)} annotation-style translations into {total_batches} batches at {OUT_DIR}")


if __name__ == "__main__":
    main()
