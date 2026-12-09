import json
import re
import sys
from pathlib import Path
from jsonschema import Draft202012Validator

ROOT = Path(r"d:\SinoDrill")
SCHEMA_PATH = ROOT / "public" / "schema" / "sentences.schema.json"
OVERRIDES_PATH = ROOT / "pipeline" / "curriculum" / "mainland_pronunciation_overrides.json"
TASKS_DIR = ROOT / "pipeline" / "work" / "tasks_extra"
ENRICHED_DIR = ROOT / "pipeline" / "work" / "enriched_extra"

ALLOWED_STAGE_TAGS = {
    "junior",
    "junior_core",
    "zhongkao_core",
    "senior",
    "senior_core",
    "gaokao_120",
    "xuci_18",
}

TAIWAN_BANNED_NOTES_OR_PINYIN = [
    ("骑", "jì"),
    ("从容", "cōng"),
    ("阿房", "ā"),
    ("呆板", "ái"),
    ("说客", "shuì"),
    ("远游", "yóu"),
]


def validate_batch(batch_num: int) -> list[str]:
    batch_id = f"extra_batch_{batch_num:03d}"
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

    for err in validator.iter_errors(out_data):
        errors.append(f"Schema error at {list(err.path)}: {err.message}")

    if out_data.get("shard_id") != batch_id:
        errors.append(f"shard_id mismatch: {out_data.get('shard_id')} != {batch_id}")

    item_by_entry = {it["entry_id"]: it for it in task_data["items"]}
    sense_info = {}
    cand_texts_by_entry = {}
    for it in task_data["items"]:
        eid = it["entry_id"]
        cand_texts_by_entry[eid] = {cp["text"] for cp in it.get("candidate_pairs", [])}
        for s in it.get("senses_needing_extra", []):
            sense_info[s["sense_id"]] = (eid, it["char"], s)

    seen_ids = set()
    seen_entry_text_span = set()
    covered_senses = set()

    for idx, sent in enumerate(out_data.get("sentences", [])):
        sid = sent.get("sentence_id", f"<idx {idx}>")
        if sid in seen_ids:
            errors.append(f"{sid}: duplicate sentence_id")
        seen_ids.add(sid)

        eid = sent.get("entry_id")
        sense_id = sent.get("sense_id")
        if sense_id not in sense_info:
            errors.append(f"{sid}: unknown sense_id {sense_id}")
            continue
        expected_eid, char, s_meta = sense_info[sense_id]
        if eid != expected_eid:
            errors.append(f"{sid}: entry_id {eid} != expected {expected_eid}")

        prefix = s_meta.get("suggested_sentence_id_prefix", "")
        if prefix and not sid.startswith(prefix):
            errors.append(f"{sid}: does not start with {prefix}")

        if sent.get("audio_key") != sid:
            errors.append(f"{sid}: audio_key {sent.get('audio_key')} != sentence_id")

        text = sent.get("text", "")
        if text not in cand_texts_by_entry.get(eid, set()):
            errors.append(f"{sid}: text not verbatim in candidate_pairs for {eid}: {text!r}")

        span = sent.get("target_span", [])
        if len(span) != 2 or not (0 <= span[0] < span[1] <= len(text)):
            errors.append(f"{sid}: invalid target_span {span} for len {len(text)}")
        elif text[span[0]:span[1]] != char:
            errors.append(f"{sid}: text[{span[0]}:{span[1]}]={text[span[0]:span[1]]!r} != {char!r}")

        key = (eid, text, tuple(span))
        if key in seen_entry_text_span:
            errors.append(f"{sid}: duplicate (entry_id, text, span) {key}")
        seen_entry_text_span.add(key)

        src = sent.get("source", {})
        if src.get("is_textbook") is not False:
            errors.append(f"{sid}: source.is_textbook must be false")
        if src.get("textbook_volume") is not None:
            errors.append(f"{sid}: source.textbook_volume must be null")

        for st in sent.get("stage_tags", []):
            if st not in ALLOWED_STAGE_TAGS:
                errors.append(f"{sid}: invalid stage_tag {st!r}")

        for gt in sent.get("grammar_tags", []):
            if not re.match(r"^[a-z][a-z0-9_]*$", gt):
                errors.append(f"{sid}: invalid grammar_tag {gt!r}")

        cp_list = sent.get("context_pinyin", [])
        tts = sent.get("tts_text", "")
        if not cp_list:
            if tts != text:
                errors.append(f"{sid}: context_pinyin is [] so tts_text must equal text")
        else:
            for cp in cp_list:
                cidx = cp.get("index", -1)
                cchar = cp.get("char", "")
                if not (0 <= cidx < len(text)) or text[cidx] != cchar:
                    errors.append(f"{sid}: context_pinyin index {cidx} char {cchar!r} mismatch in {text!r}")
                py = cp.get("pinyin", "")
                for word, bad_py in TAIWAN_BANNED_NOTES_OR_PINYIN:
                    if word in text and py == bad_py:
                        errors.append(f"{sid}: banned Taiwan pronunciation {bad_py} for {word}")

        if sent.get("verified") is not True:
            errors.append(f"{sid}: verified must be true")

        covered_senses.add(sense_id)

    return errors


if __name__ == "__main__":
    nums = [int(x) for x in sys.argv[1:]] if len(sys.argv) > 1 else list(range(1, 11))
    total_err = 0
    for n in nums:
        errs = validate_batch(n)
        if errs:
            print(f"[FAIL] extra_batch_{n:03d}: {len(errs)} errors")
            for e in errs[:20]:
                print("  -", e)
            total_err += len(errs)
        else:
            data = json.loads((ENRICHED_DIR / f"extra_batch_{n:03d}.json").read_text(encoding="utf-8"))
            senses = {s["sense_id"] for s in data.get("sentences", [])}
            print(f"[PASS] extra_batch_{n:03d}: {len(data.get('sentences', []))} sentences covering {len(senses)} senses")
    sys.exit(1 if total_err else 0)
