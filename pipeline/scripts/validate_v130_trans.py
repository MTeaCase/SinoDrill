import json
import sys
from pathlib import Path
from jsonschema import Draft202012Validator

ROOT = Path(r"d:\SinoDrill")
SCHEMA_PATH = ROOT / "public" / "schema" / "translation_drills.schema.json"
TASKS_DIR = ROOT / "pipeline" / "work" / "tasks_v130_trans"
ENRICHED_DIR = ROOT / "pipeline" / "work" / "enriched_v130_trans"


def validate_batch(batch_num: int) -> list[str]:
    batch_id = f"trans_drill_batch_{batch_num:03d}"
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
        for k in ("source_text", "source", "stage_tags", "audio_key"):
            if d.get(k) != t.get(k):
                errors.append(f"{did}: immutable field {k} modified")

        st = d.get("source_text", "")
        pts = d.get("scoring_points", [])
        if not (2 <= len(pts) <= 4):
            errors.append(f"{did}: scoring_points count {len(pts)} must be 2..4")
        prev_end = -1
        for i, sp in enumerate(pts):
            expected_pid = f"sp_{i+1}"
            if sp.get("point_id") != expected_pid:
                errors.append(f"{did}: point_id {sp.get('point_id')} != {expected_pid}")
            span = sp.get("span", [])
            term = sp.get("term", "")
            if len(span) != 2 or not (0 <= span[0] < span[1] <= len(st)):
                errors.append(f"{did}/{expected_pid}: invalid span {span} for len {len(st)}")
                continue
            if span[0] < prev_end:
                errors.append(f"{did}/{expected_pid}: span {span} overlaps or unsorted (prev_end={prev_end})")
            prev_end = span[1]
            if st[span[0]:span[1]] != term:
                errors.append(f"{did}/{expected_pid}: source_text[{span[0]}:{span[1]}]={st[span[0]:span[1]]!r} != {term!r}")
            ct = sp.get("correct_translation", "")
            dists = sp.get("distractors", [])
            if len(dists) != 3 or len(set(dists)) != 3:
                errors.append(f"{did}/{expected_pid}: must have 3 unique distractors, got {dists}")
            if ct in dists:
                errors.append(f"{did}/{expected_pid}: distractors contains correct_translation {ct!r}")

        cp_list = d.get("context_pinyin", [])
        tts = d.get("tts_text", "")
        if not cp_list and tts != st:
            errors.append(f"{did}: context_pinyin is [] so tts_text must equal source_text")
        for cp in cp_list:
            idx = cp.get("index", -1)
            ch = cp.get("char", "")
            if not (0 <= idx < len(st)) or st[idx:idx+len(ch)] != ch:
                errors.append(f"{did}: context_pinyin mismatch at {idx} ({ch!r}) in source_text")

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
            print(f"[FAIL] trans_drill_batch_{n:03d}: {len(errs)} errors")
            for e in errs[:15]:
                print("  -", e)
            total_err += len(errs)
        else:
            data = json.loads((ENRICHED_DIR / f"trans_drill_batch_{n:03d}.json").read_text(encoding="utf-8"))
            cnt = len(data.get("drills", []))
            total_drills += cnt
            print(f"[PASS] trans_drill_batch_{n:03d}: {cnt} drills")
    print(f"Total validated trans drills: {total_drills}")
    sys.exit(1 if total_err else 0)
