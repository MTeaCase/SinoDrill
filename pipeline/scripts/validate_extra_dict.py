import json
import re
import sys
from pathlib import Path

ROOT = Path(r"d:\SinoDrill")
TASKS_DIR = ROOT / "pipeline" / "work" / "tasks_extra_dict"
ENRICHED_DIR = ROOT / "pipeline" / "work" / "enriched_extra_dict"

VALID_POS = {
    "名词", "动词", "形容词", "副词", "代词",
    "介词", "连词", "助词", "数词", "量词", "叹词",
    "拟声词", "方位词", "实词", "虚词",
}

TONE_CHARS = set("āáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜü")


def validate_batch(batch_num: int) -> list[str]:
    batch_id = f"ed_batch_{batch_num:03d}"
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

    expected_chars = [it["char"] for it in task_data.get("items", [])]
    entries = out_data.get("entries", [])
    actual_chars = [e.get("char") for e in entries]

    if expected_chars != actual_chars:
        missing = set(expected_chars) - set(actual_chars)
        extra = set(actual_chars) - set(expected_chars)
        errors.append(
            f"chars mismatch: expected {len(expected_chars)}, got {len(actual_chars)}, "
            f"missing={list(missing)[:5]}, extra={list(extra)[:5]}"
        )

    for idx, e in enumerate(entries):
        ch = e.get("char", f"<idx {idx}>")
        tf = e.get("trad_form", "")
        if not tf or len(tf) > 4:
            errors.append(f"{ch}: invalid trad_form {tf!r}")
        sp = e.get("shuowen_plain", "")
        if not sp or len(sp) > 45:
            errors.append(f"{ch}: shuowen_plain len {len(sp)} must be 1..45")
        es = e.get("extension_summary", "")
        if not es or len(es) > 45:
            errors.append(f"{ch}: extension_summary len {len(es)} must be 1..45")

        ps_list = e.get("plain_senses", [])
        if not (1 <= len(ps_list) <= 3):
            errors.append(f"{ch}: plain_senses count {len(ps_list)} must be 1..3")

        for s_idx, ps in enumerate(ps_list):
            py = ps.get("pinyin", "")
            if not py:
                errors.append(f"{ch} sense[{s_idx}]: empty pinyin")
            pos = ps.get("pos", "")
            if pos not in VALID_POS:
                errors.append(f"{ch} sense[{s_idx}]: invalid pos {pos!r}")
            gl = ps.get("gloss", "")
            if not gl or len(gl) > 14:
                errors.append(f"{ch} sense[{s_idx}]: gloss len {len(gl)} must be 1..14 ({gl!r})")
            for gt in ps.get("grammar_tags", []):
                if not re.match(r"^[a-z][a-z0-9_]*$", gt):
                    errors.append(f"{ch} sense[{s_idx}]: invalid grammar_tag {gt!r}")

    return errors


if __name__ == "__main__":
    nums = [int(x) for x in sys.argv[1:]] if len(sys.argv) > 1 else list(range(1, 27))
    total_err = 0
    total_chars = 0
    for n in nums:
        errs = validate_batch(n)
        if errs:
            print(f"[FAIL] ed_batch_{n:03d}: {len(errs)} errors")
            for e in errs[:15]:
                print("  -", e)
            total_err += len(errs)
        else:
            data = json.loads((ENRICHED_DIR / f"ed_batch_{n:03d}.json").read_text(encoding="utf-8"))
            cnt = len(data.get("entries", []))
            total_chars += cnt
            print(f"[PASS] ed_batch_{n:03d}: {cnt} entries")
    print(f"Total validated chars: {total_chars}")
    sys.exit(1 if total_err else 0)
