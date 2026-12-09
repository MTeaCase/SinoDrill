#!/usr/bin/env python3
"""Prepare 15-entry AGY (4 Hydrogen) enrichment task batches under pipeline/work/tasks/.

Reads compiled core-exam-v1 shards plus raw Shuowen / fangkuai / mainland_pronunciation_overrides
context and writes batch_001.json .. batch_010.json ready for pipeline/prompts/01_enrich_batch.md.
"""

from __future__ import annotations

import glob
import json
from pathlib import Path
from typing import Any, Dict, List

ROOT = Path(__file__).resolve().parent.parent.parent
PIPELINE_DIR = ROOT / "pipeline"
CORE_PACK = ROOT / "public" / "packs" / "core-exam-v1"
FANGKUAI_CARDS = PIPELINE_DIR / "sources" / "fangkuai-wenyan" / "app" / "src" / "main" / "assets" / "cards"
OVERRIDES_MAINLAND = PIPELINE_DIR / "curriculum" / "mainland_pronunciation_overrides.json"
TASKS_OUT = PIPELINE_DIR / "work" / "tasks"

BATCH_SIZE = 15


def prepare_tasks() -> Dict[str, Any]:
    # Load compiled entries & sentences from core-exam-v1
    entries: List[Dict[str, Any]] = []
    for fp in sorted(CORE_PACK.glob("entries_*.json")):
        entries.extend(json.loads(fp.read_text(encoding="utf-8"))["entries"])

    sentences_by_entry: Dict[str, List[Dict[str, Any]]] = {}
    for fp in sorted(CORE_PACK.glob("sentences_*.json")):
        for s in json.loads(fp.read_text(encoding="utf-8"))["sentences"]:
            sentences_by_entry.setdefault(s["entry_id"], []).append(s)

    # Load fangkuai supplementary context (traps, idioms, relatedChars, specialNotes, gaokaoTips)
    fk_extra: Dict[str, Dict[str, Any]] = {}
    for fp in sorted(glob.glob(str(FANGKUAI_CARDS / "shici_*.json"))):
        for c in json.loads(Path(fp).read_text(encoding="utf-8")):
            fk_extra.setdefault(c["char"], {}).update({
                "benyi": c.get("benyi", ""),
                "picture": c.get("picture", ""),
                "idioms": c.get("idioms", []),
                "traps": c.get("traps", []),
                "mnemonic": c.get("mnemonic", ""),
                "relatedChars": c.get("relatedChars", []),
            })
    for fn in ("xuci.json", "xuci2.json"):
        for c in json.loads((FANGKUAI_CARDS / fn).read_text(encoding="utf-8")):
            fk_extra.setdefault(c["char"], {}).update({
                "coreFunction": c.get("coreFunction", ""),
                "specialNotes": c.get("specialNotes", []),
                "gaokaoTips": c.get("gaokaoTips", []),
                "contrast": c.get("contrast"),
            })

    overrides = json.loads(OVERRIDES_MAINLAND.read_text(encoding="utf-8"))
    rules_by_char: Dict[str, List[Dict[str, Any]]] = {}
    for r in overrides.get("tongjia_and_podu_rules", []):
        rules_by_char.setdefault(r["char"], []).append(r)
    guards = overrides.get("taiwan_vs_mainland_guards", [])

    TASKS_OUT.mkdir(parents=True, exist_ok=True)
    # Clean stale batch files
    for old in TASKS_OUT.glob("batch_*.json"):
        old.unlink()

    batch_files: List[str] = []
    for idx in range(0, len(entries), BATCH_SIZE):
        bnum = (idx // BATCH_SIZE) + 1
        batch_id = f"batch_{bnum:03d}"
        chunk = entries[idx:idx + BATCH_SIZE]

        items: List[Dict[str, Any]] = []
        for ent in chunk:
            ch = ent["char"]
            eid = ent["entry_id"]
            cand_sents = sentences_by_entry.get(eid, [])
            guard_hits = [g for g in guards if ch in g.get("char", "")]
            items.append({
                "entry_id": eid,
                "char": ch,
                "category": ent["category"],
                "shuowen_branches": [
                    {
                        "branch_id": b["branch_id"],
                        "trad_form": b["trad_form"],
                        "seal_glyph_key": b["seal_glyph_key"],
                        "shuowen_raw": b["shuowen_raw"],
                    }
                    for b in ent["etymology_branches"]
                ],
                "fangkuai_context": fk_extra.get(ch, {}),
                "mainland_pronunciation_hits": {
                    "tongjia_and_podu_rules": rules_by_char.get(ch, []),
                    "taiwan_vs_mainland_guards": guard_hits,
                },
                "current_entry": ent,
                "candidate_sentences": [
                    {
                        "sentence_id": s["sentence_id"],
                        "sense_id": s["sense_id"],
                        "text": s["text"],
                        "target_span": s["target_span"],
                        "translation": s["translation"],
                        "source": s["source"],
                        "context_pinyin": s["context_pinyin"],
                        "tts_text": s["tts_text"],
                    }
                    for s in cand_sents
                ],
            })

        payload = {
            "schema_version": 1,
            "batch_id": batch_id,
            "prompt_ref": "pipeline/prompts/01_enrich_batch.md",
            "entry_count": len(items),
            "chars": [it["char"] for it in items],
            "items": items,
        }
        out_path = TASKS_OUT / f"{batch_id}.json"
        out_path.write_bytes((json.dumps(payload, ensure_ascii=False, indent=2) + "\n").encode("utf-8"))
        batch_files.append(out_path.name)

    return {
        "total_entries": len(entries),
        "batch_size": BATCH_SIZE,
        "batch_count": len(batch_files),
        "batches": batch_files,
    }


if __name__ == "__main__":
    info = prepare_tasks()
    print("=== AGY Task Batches Prepared ===")
    for k, v in info.items():
        print(f"  {k}: {v}")
