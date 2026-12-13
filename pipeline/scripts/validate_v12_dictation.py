import json
import sys
from pathlib import Path
from jsonschema import Draft202012Validator

ROOT = Path(r"d:\SinoDrill")
SCHEMA_PATH = ROOT / "public" / "schema" / "dictation_drills.schema.json"
TASKS_DIR = ROOT / "pipeline" / "work" / "tasks_v12_dictation"
ENRICHED_DIR = ROOT / "pipeline" / "work" / "enriched_v12_dictation"

PUNCT_SET = set("，。！？、；：“”‘’（）《》〈〉【】—…·,.!?;:\"'()[]<>/\\ \t\n")


def validate_batch(batch_num: int) -> list[str]:
    batch_id = f"dict_batch_{batch_num:03d}"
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
        for k in ("genre", "quote_text", "source", "stage_tags", "audio_key"):
            if d.get(k) != t.get(k):
                errors.append(f"{did}: immutable field {k} modified")

        qt = d.get("quote_text", "")
        sp_prompt = d.get("scenario_prompt", "")
        if "___" not in sp_prompt:
            errors.append(f"{did}: scenario_prompt missing underscore blank placeholder")

        blanks = d.get("error_prone_blanks", [])
        if not (2 <= len(blanks) <= 4):
            errors.append(f"{did}: error_prone_blanks count {len(blanks)} should be 2-4")
        prev_start = -1
        for b_idx, bl in enumerate(blanks):
            span = bl.get("span", [])
            ch = bl.get("char", "")
            if len(span) != 2 or not (0 <= span[0] < span[1] <= len(qt)):
                errors.append(f"{did}: blank[{b_idx}] invalid span {span} for len {len(qt)}")
                continue
            if span[0] <= prev_start:
                errors.append(f"{did}: error_prone_blanks not strictly ascending by span[0]")
            prev_start = span[0]
            if qt[span[0]:span[1]] != ch:
                errors.append(f"{did}: blank[{b_idx}] quote_text[{span[0]}:{span[1]}]={qt[span[0]:span[1]]!r} != {ch!r}")
            dists = bl.get("distractors", [])
            if len(dists) != 3 or len(set(dists)) != 3:
                errors.append(f"{did}: blank[{b_idx}] must have 3 unique distractors, got {dists}")
            if ch in dists:
                errors.append(f"{did}: blank[{b_idx}] distractors contains char {ch!r}")
            if any(any(c in PUNCT_SET for c in dd) for dd in dists):
                errors.append(f"{did}: blank[{b_idx}] distractors contains punctuation: {dists}")

        for cp in d.get("context_pinyin", []):
            idx = cp.get("index", -1)
            ch = cp.get("char", "")
            if not (0 <= idx < len(qt)) or qt[idx:idx+len(ch)] != ch:
                errors.append(f"{did}: context_pinyin mismatch at {idx} ({ch!r}) in quote_text")

        if d.get("verified") is not True:
            errors.append(f"{did}: verified must be true")

    return errors


if __name__ == "__main__":
    nums = [int(x) for x in sys.argv[1:]] if len(sys.argv) > 1 else list(range(1, 13))
    total_err = 0
    total_drills = 0
    for n in nums:
        errs = validate_batch(n)
        if errs:
            print(f"[FAIL] dict_batch_{n:03d}: {len(errs)} errors")
            for e in errs[:15]:
                print("  -", e)
            total_err += len(errs)
        else:
            data = json.loads((ENRICHED_DIR / f"dict_batch_{n:03d}.json").read_text(encoding="utf-8"))
            cnt = len(data.get("drills", []))
            total_drills += cnt
            print(f"[PASS] dict_batch_{n:03d}: {cnt} drills")
    print(f"Total validated dictation drills: {total_drills}")
    sys.exit(1 if total_err else 0)
