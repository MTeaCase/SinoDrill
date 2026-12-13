import json
import sys
from pathlib import Path
from jsonschema import Draft202012Validator

ROOT = Path(r"d:\SinoDrill")
SCHEMA_PATH = ROOT / "public" / "schema" / "punctuation_drills.schema.json"
TASKS_DIR = ROOT / "pipeline" / "work" / "tasks_v12_punct"
ENRICHED_DIR = ROOT / "pipeline" / "work" / "enriched_v12_punct"


def validate_batch(batch_num: int) -> list[str]:
    batch_id = f"punct_batch_{batch_num:03d}"
    task_path = TASKS_DIR / f"{batch_id}.json"
    out_path = ENRICHED_DIR / f"{batch_id}.json"
    errors: list[str] = []

    if not task_path.exists():
        return [f"Missing task file: {task_path}"]
    if not out_path.exists():
        return [f"Missing enriched file: {out_path}"]

    schema = json.loads(SCHEMA_PATH.read_text(encoding="utf-8"))
    validator = Draft202012Validator(schema)

    task_data = json.loads(task_path.read_text(encoding="utf-8"))
    out_data = json.loads(out_path.read_text(encoding="utf-8"))

    # Schema check (strip top-level batch_id / enriched_by only if schema disallows them)
    shard_obj = {"schema_version": out_data.get("schema_version"), "shard_id": batch_id, "drills": out_data.get("drills", [])}
    for err in validator.iter_errors(shard_obj):
        errors.append(f"Schema error at {list(err.path)}: {err.message}")

    task_items = {it["drill_id"]: it for it in task_data.get("items", [])}
    drills = out_data.get("drills", [])
    actual_ids = [d.get("drill_id") for d in drills]
    if set(task_items.keys()) != set(actual_ids) or len(task_items) != len(actual_ids):
        errors.append(f"drill_ids mismatch: expected {len(task_items)}, got {len(actual_ids)}")

    for d in drills:
        did = d.get("drill_id", "<unknown>")
        t = task_items.get(did)
        if not t:
            continue
        for k in ("raw_text", "punctuated_text", "break_indices", "source", "stage_tags", "audio_key"):
            if d.get(k) != t.get(k):
                errors.append(f"{did}: immutable field {k} modified")

        raw = d.get("raw_text", "")
        bi = d.get("break_indices", [])
        slots = d.get("candidate_slots", [])
        if not (6 <= len(slots) <= 8) or slots != sorted(set(slots)):
            errors.append(f"{did}: candidate_slots must be 6-8 strictly ascending unique ints, got {slots}")
        if not set(bi).issubset(set(slots)):
            errors.append(f"{did}: candidate_slots {slots} must be superset of break_indices {bi}")
        if any(not (1 <= x < len(raw)) for x in slots):
            errors.append(f"{did}: candidate_slots out of range [1, {len(raw)-1}]: {slots}")

        extra = d.get("acceptable_extra_breaks", [])
        if extra != sorted(set(extra)):
            errors.append(f"{did}: acceptable_extra_breaks must be strictly ascending: {extra}")
        if set(extra) & set(bi):
            errors.append(f"{did}: acceptable_extra_breaks overlaps break_indices")
        if any(not (1 <= x < len(raw)) for x in extra):
            errors.append(f"{did}: acceptable_extra_breaks out of range")

        clues = d.get("clue_spans", [])
        if not (1 <= len(clues) <= 4):
            errors.append(f"{did}: clue_spans count {len(clues)} should be 1-4")
        for c_idx, cs in enumerate(clues):
            sp = cs.get("span", [])
            if len(sp) != 2 or not (0 <= sp[0] < sp[1] <= len(raw)):
                errors.append(f"{did}: clue_spans[{c_idx}] invalid span {sp} for len {len(raw)}")
            if len(cs.get("explanation", "")) > 45:
                errors.append(f"{did}: clue_spans[{c_idx}] explanation too long ({len(cs.get('explanation', ''))})")

        for cp in d.get("context_pinyin", []):
            idx = cp.get("index", -1)
            ch = cp.get("char", "")
            if not (0 <= idx < len(raw)) or raw[idx:idx+len(ch)] != ch:
                errors.append(f"{did}: context_pinyin mismatch at {idx} ({ch!r}) in raw_text")

        if d.get("verified") is not True:
            errors.append(f"{did}: verified must be true")

    return errors


if __name__ == "__main__":
    nums = [int(x) for x in sys.argv[1:]] if len(sys.argv) > 1 else list(range(1, 11))
    total_err = 0
    total_drills = 0
    for n in nums:
        errs = validate_batch(n)
        if errs:
            print(f"[FAIL] punct_batch_{n:03d}: {len(errs)} errors")
            for e in errs[:15]:
                print("  -", e)
            total_err += len(errs)
        else:
            data = json.loads((ENRICHED_DIR / f"punct_batch_{n:03d}.json").read_text(encoding="utf-8"))
            cnt = len(data.get("drills", []))
            total_drills += cnt
            print(f"[PASS] punct_batch_{n:03d}: {cnt} drills")
    print(f"Total validated punct drills: {total_drills}")
    sys.exit(1 if total_err else 0)
