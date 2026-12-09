import json
import re
import sys
from pathlib import Path
from jsonschema import Draft202012Validator

ROOT = Path(r"d:\SinoDrill")
SCHEMA_PATH = ROOT / "public" / "schema" / "passages.schema.json"
TASKS_DIR = ROOT / "pipeline" / "work" / "tasks_junior_passages"
ENRICHED_DIR = ROOT / "pipeline" / "work" / "enriched_junior_passages"

VOLUMES = ["g7a", "g7b", "g8a", "g8b", "g9a", "g9b"]


def validate_volume(vol: str) -> list[str]:
    task_path = TASKS_DIR / f"vol_{vol}.json"
    out_path = ENRICHED_DIR / f"vol_{vol}.json"
    errors: list[str] = []

    if not task_path.exists():
        return [f"Missing task file: {task_path}"]
    if not out_path.exists():
        return [f"Missing enriched file: {out_path}"]

    schema = json.loads(SCHEMA_PATH.read_text(encoding="utf-8"))
    validator = Draft202012Validator(schema)

    task_data = json.loads(task_path.read_text(encoding="utf-8"))
    out_data = json.loads(out_path.read_text(encoding="utf-8"))

    for err in validator.iter_errors(out_data):
        errors.append(f"Schema error at {list(err.path)}: {err.message}")

    expected_ids = [p["passage_id"] for p in task_data.get("passages", [])]
    actual_passages = out_data.get("passages", [])
    actual_ids = [p.get("passage_id") for p in actual_passages]

    if set(expected_ids) != set(actual_ids) or len(expected_ids) != len(actual_ids):
        errors.append(
            f"Passage IDs mismatch: expected {len(expected_ids)} ({expected_ids}), got {len(actual_ids)} ({actual_ids})"
        )

    for p in actual_passages:
        pid = p.get("passage_id", "<unknown>")
        if p.get("textbook_volume") != vol:
            errors.append(f"{pid}: textbook_volume {p.get('textbook_volume')} != {vol}")
        if p.get("stage") != "junior":
            errors.append(f"{pid}: stage {p.get('stage')} != junior")

        paras = p.get("paragraphs", [])
        for idx, para in enumerate(paras):
            if para.get("para_index") != idx:
                errors.append(f"{pid}: para_index {para.get('para_index')} != {idx}")
            expected_ak = f"{pid}_p{idx:02d}"
            if para.get("audio_key") != expected_ak:
                errors.append(f"{pid} p{idx}: audio_key {para.get('audio_key')} != {expected_ak}")

            text = para.get("text", "")
            anns = para.get("annotations", [])
            prev_end = -1
            for a_idx, ann in enumerate(anns):
                span = ann.get("span", [])
                if len(span) != 2 or not (0 <= span[0] < span[1] <= len(text)):
                    errors.append(f"{pid} p{idx} ann[{a_idx}]: invalid span {span} for len {len(text)}")
                    continue
                if span[0] < prev_end:
                    errors.append(f"{pid} p{idx} ann[{a_idx}]: overlapping or unsorted span {span} after {prev_end}")
                prev_end = span[1]

                surf = ann.get("surface", "")
                if text[span[0]:span[1]] != surf:
                    errors.append(
                        f"{pid} p{idx} ann[{a_idx}]: text[{span[0]}:{span[1]}]={text[span[0]:span[1]]!r} != {surf!r}"
                    )

                for gt in ann.get("grammar_tags", []):
                    if not re.match(r"^[a-z][a-z0-9_]*$", gt):
                        errors.append(f"{pid} p{idx} ann[{a_idx}]: invalid grammar_tag {gt!r}")

    return errors


if __name__ == "__main__":
    vols = sys.argv[1:] if len(sys.argv) > 1 else VOLUMES
    total_err = 0
    for v in vols:
        errs = validate_volume(v)
        if errs:
            print(f"[FAIL] vol_{v}: {len(errs)} errors")
            for e in errs[:20]:
                print("  -", e)
            total_err += len(errs)
        else:
            data = json.loads((ENRICHED_DIR / f"vol_{v}.json").read_text(encoding="utf-8"))
            ps = data.get("passages", [])
            para_cnt = sum(len(p.get("paragraphs", [])) for p in ps)
            ann_cnt = sum(len(pa.get("annotations", [])) for p in ps for pa in p.get("paragraphs", []))
            print(f"[PASS] vol_{v}: {len(ps)} passages, {para_cnt} paragraphs, {ann_cnt} annotations")
    sys.exit(1 if total_err else 0)
