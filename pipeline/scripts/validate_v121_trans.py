import json
import re
import sys
from pathlib import Path

ROOT = Path(r"d:\SinoDrill")
TASKS_DIR = ROOT / "pipeline" / "work" / "tasks_v121_trans"
ENRICHED_DIR = ROOT / "pipeline" / "work" / "enriched_v121_trans"


def validate_batch(batch_num: int) -> list[str]:
    batch_id = f"trans_batch_{batch_num:03d}"
    task_path = TASKS_DIR / f"{batch_id}.json"
    out_path = ENRICHED_DIR / f"{batch_id}.json"
    errors: list[str] = []

    if not task_path.exists():
        return [f"Missing task file: {task_path}"]
    if not out_path.exists():
        return [f"Missing enriched file: {out_path}"]

    task_data = json.loads(task_path.read_text(encoding="utf-8"))
    out_data = json.loads(out_path.read_text(encoding="utf-8"))

    if out_data.get("batch_id") != batch_id:
        errors.append(f"batch_id mismatch: {out_data.get('batch_id')} != {batch_id}")

    expected_ids = [it["sentence_id"] for it in task_data.get("items", [])]
    items = out_data.get("items", [])
    actual_ids = [it.get("sentence_id") for it in items]

    if set(expected_ids) != set(actual_ids) or len(expected_ids) != len(actual_ids):
        missing = list(set(expected_ids) - set(actual_ids))[:5]
        extra = list(set(actual_ids) - set(expected_ids))[:5]
        errors.append(
            f"sentence_id mismatch: expected {len(expected_ids)}, got {len(actual_ids)}, missing={missing}, extra={extra}"
        )

    for it in items:
        sid = it.get("sentence_id", "<unknown>")
        if set(it.keys()) != {"sentence_id", "translation"}:
            errors.append(f"{sid}: unexpected keys {list(it.keys())}")
        tr = (it.get("translation") or "").strip()
        if not tr:
            errors.append(f"{sid}: empty translation")
            continue
        if tr.startswith("（") or tr.startswith("("):
            errors.append(f"{sid}: translation must not start with parenthesis: {tr!r}")
        if re.match(r"^[^\s，。！？：；]{1,2}[：:]", tr):
            errors.append(f"{sid}: looks like note-style prefix: {tr!r}")
        if "同“" in tr or '同"' in tr:
            errors.append(f"{sid}: contains note-style 同“X”: {tr!r}")

    return errors


if __name__ == "__main__":
    nums = [int(x) for x in sys.argv[1:]] if len(sys.argv) > 1 else list(range(1, 11))
    total_err = 0
    total_items = 0
    for n in nums:
        errs = validate_batch(n)
        if errs:
            print(f"[FAIL] trans_batch_{n:03d}: {len(errs)} errors")
            for e in errs[:15]:
                print("  -", e)
            total_err += len(errs)
        else:
            data = json.loads((ENRICHED_DIR / f"trans_batch_{n:03d}.json").read_text(encoding="utf-8"))
            cnt = len(data.get("items", []))
            total_items += cnt
            print(f"[PASS] trans_batch_{n:03d}: {cnt} items")
    print(f"Total validated translation items: {total_items}")
    sys.exit(1 if total_err else 0)
