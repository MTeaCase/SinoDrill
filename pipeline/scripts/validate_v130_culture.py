import json
import sys
from pathlib import Path
from jsonschema import Draft202012Validator

ROOT = Path(r"d:\SinoDrill")
SCHEMA_PATH = ROOT / "public" / "schema" / "culture_drills.schema.json"
TASKS_DIR = ROOT / "pipeline" / "work" / "tasks_v130_culture"
ENRICHED_DIR = ROOT / "pipeline" / "work" / "enriched_v130_culture"


def validate_batch(batch_num: int) -> list[str]:
    batch_id = f"culture_batch_{batch_num:03d}"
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
        for k in ("subtype", "category", "term", "source", "stage_tags", "audio_key"):
            if d.get(k) != t.get(k):
                errors.append(f"{did}: immutable field {k} modified")

        cs = d.get("context_sentence")
        hs = d.get("highlight_span")
        base_text = cs if cs is not None else d.get("term", "")

        if cs is None:
            if hs is not None:
                errors.append(f"{did}: context_sentence is null so highlight_span must be null")
        else:
            if hs is not None:
                if len(hs) != 2 or not (0 <= hs[0] < hs[1] <= len(cs)):
                    errors.append(f"{did}: invalid highlight_span {hs} for len {len(cs)}")

        opts = d.get("options", [])
        if len(opts) != 4:
            errors.append(f"{did}: must have 4 options")
        else:
            keys = [o.get("key") for o in opts]
            if keys != ["A", "B", "C", "D"]:
                errors.append(f"{did}: option keys must be A,B,C,D, got {keys}")
            texts = [o.get("text") for o in opts]
            if len(set(texts)) != 4:
                errors.append(f"{did}: duplicate option texts")
            correct_cnt = sum(1 for o in opts if o.get("is_correct") is True)
            if correct_cnt != 1:
                errors.append(f"{did}: must have exactly 1 is_correct=true option, got {correct_cnt}")

        cp_list = d.get("context_pinyin", [])
        tts = d.get("tts_text", "")
        if not cp_list and tts != base_text:
            errors.append(f"{did}: context_pinyin is [] so tts_text must equal {base_text!r}, got {tts!r}")
        for cp in cp_list:
            idx = cp.get("index", -1)
            ch = cp.get("char", "")
            if not (0 <= idx < len(base_text)) or base_text[idx:idx+len(ch)] != ch:
                errors.append(f"{did}: context_pinyin mismatch at {idx} ({ch!r}) in {base_text!r}")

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
            print(f"[FAIL] culture_batch_{n:03d}: {len(errs)} errors")
            for e in errs[:15]:
                print("  -", e)
            total_err += len(errs)
        else:
            data = json.loads((ENRICHED_DIR / f"culture_batch_{n:03d}.json").read_text(encoding="utf-8"))
            cnt = len(data.get("drills", []))
            total_drills += cnt
            print(f"[PASS] culture_batch_{n:03d}: {cnt} drills")
    print(f"Total validated culture drills: {total_drills}")
    sys.exit(1 if total_err else 0)
