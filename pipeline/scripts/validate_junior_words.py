import json
import re
import sys
from collections import defaultdict, deque
from pathlib import Path
from jsonschema import Draft202012Validator

ROOT = Path(r"d:\SinoDrill")
ENTRIES_SCHEMA = ROOT / "public" / "schema" / "entries.schema.json"
SENTENCES_SCHEMA = ROOT / "public" / "schema" / "sentences.schema.json"
TASKS_DIR = ROOT / "pipeline" / "work" / "tasks_junior_words"
ENRICHED_DIR = ROOT / "pipeline" / "work" / "enriched_junior_words"


def check_dag(nodes: list[dict], edges: list[dict], valid_sense_ids: set[str], ctx: str) -> list[str]:
    errs = []
    node_ids = set()
    roots = 0
    for n in nodes:
        nid = n.get("id") or n.get("node_id")
        if nid in node_ids:
            errs.append(f"{ctx}: duplicate node_id {nid}")
        node_ids.add(nid)
        if n.get("tier") == 0 and n.get("node_type") == "root":
            roots += 1
        sid = n.get("sense_id")
        if sid is not None and sid not in valid_sense_ids:
            errs.append(f"{ctx}: node {nid} references unknown sense_id {sid}")
    if roots == 0:
        errs.append(f"{ctx}: sense_graph missing tier=0 node_type=root")

    adj = defaultdict(list)
    indeg = {nid: 0 for nid in node_ids}
    for e in edges:
        u, v = e.get("from"), e.get("to")
        if u not in node_ids or v not in node_ids:
            errs.append(f"{ctx}: edge {u}->{v} references missing node")
            continue
        adj[u].append(v)
        indeg[v] += 1

    q = deque([nid for nid, d in indeg.items() if d == 0])
    visited = 0
    while q:
        u = q.popleft()
        visited += 1
        for v in adj[u]:
            indeg[v] -= 1
            if indeg[v] == 0:
                q.append(v)
    if visited != len(node_ids):
        errs.append(f"{ctx}: sense_graph contains a cycle!")
    return errs


def validate_batch(batch_num: int) -> list[str]:
    batch_id = f"jh_batch_{batch_num:03d}"
    task_path = TASKS_DIR / f"{batch_id}.json"
    out_path = ENRICHED_DIR / f"{batch_id}.json"
    errors: list[str] = []

    if not task_path.exists():
        return [f"Missing task file: {task_path}"]
    if not out_path.exists():
        return [f"Missing enriched file: {out_path}"]

    e_schema = json.loads(ENTRIES_SCHEMA.read_text(encoding="utf-8"))
    s_schema = json.loads(SENTENCES_SCHEMA.read_text(encoding="utf-8"))
    e_val = Draft202012Validator(e_schema)
    s_val = Draft202012Validator(s_schema)

    task_data = json.loads(task_path.read_text(encoding="utf-8"))
    out_data = json.loads(out_path.read_text(encoding="utf-8"))

    entries = out_data.get("entries", [])
    sentences = out_data.get("sentences", [])

    for err in e_val.iter_errors({"schema_version": 1, "entries": entries}):
        errors.append(f"Entries schema error at {list(err.path)}: {err.message}")
    for err in s_val.iter_errors({"schema_version": 1, "shard_id": batch_id, "sentences": sentences}):
        errors.append(f"Sentences schema error at {list(err.path)}: {err.message}")

    task_items = {it["entry_id"]: it for it in task_data.get("items", [])}
    actual_eids = [e.get("entry_id") for e in entries]
    if set(task_items.keys()) != set(actual_eids) or len(task_items) != len(actual_eids):
        errors.append(f"entry_ids mismatch: expected {len(task_items)}, got {len(actual_eids)}")

    entry_char_map = {}
    all_sense_ids = set()
    senses_with_sent = set()

    for e in entries:
        eid = e.get("entry_id", "<unknown>")
        ch = e.get("char", "")
        entry_char_map[eid] = ch
        t_item = task_items.get(eid)
        if t_item:
            if ch != t_item["char"]:
                errors.append(f"{eid}: char {ch!r} != task {t_item['char']!r}")
            has_svg = t_item.get("has_seal_svg", False)
            expected_key = t_item.get("seal_glyph_key") if has_svg else None
            for br in e.get("etymology_branches", []):
                if not has_svg and br.get("seal_glyph_key") is not None:
                    errors.append(f"{eid} {br.get('branch_id')}: has_seal_svg is false so seal_glyph_key must be null")
                if has_svg and br.get("trad_form") == t_item.get("trad_form") and br.get("seal_glyph_key") != expected_key:
                    errors.append(f"{eid} {br.get('branch_id')}: expected seal_glyph_key {expected_key}")

        senses = e.get("senses", [])
        sense_ids = {s.get("sense_id") for s in senses}
        all_sense_ids.update(sense_ids)
        glosses = [s.get("gloss", "") for s in senses]

        branches = {b.get("branch_id"): b for b in e.get("etymology_branches", [])}
        for br_id, br in branches.items():
            sg = br.get("sense_graph", {})
            errors.extend(check_dag(sg.get("nodes", []), sg.get("edges", []), sense_ids, f"{eid}/{br_id}"))

        for s in senses:
            sid = s.get("sense_id", "<unknown>")
            bid = s.get("branch_id")
            if bid not in branches:
                errors.append(f"{eid}/{sid}: unknown branch_id {bid}")
            elif s.get("trad_form") != branches[bid].get("trad_form"):
                errors.append(f"{eid}/{sid}: trad_form {s.get('trad_form')} != branch {branches[bid].get('trad_form')}")

            for d in s.get("extra_distractors", []):
                for g in glosses:
                    if d == g or (d and g and (d in g or g in d)):
                        errors.append(f"{eid}/{sid}: distractor {d!r} collides with gloss {g!r}")

    seen_sids = set()
    for sent in sentences:
        sid = sent.get("sentence_id", "<unknown>")
        if sid in seen_sids:
            errors.append(f"{sid}: duplicate sentence_id")
        seen_sids.add(sid)

        eid = sent.get("entry_id")
        sense_id = sent.get("sense_id")
        if sense_id not in all_sense_ids:
            errors.append(f"{sid}: unknown sense_id {sense_id}")
        else:
            senses_with_sent.add(sense_id)

        ch = entry_char_map.get(eid, "")
        text = sent.get("text", "")
        span = sent.get("target_span", [])
        if len(span) != 2 or not (0 <= span[0] < span[1] <= len(text)) or text[span[0]:span[1]] != ch:
            errors.append(f"{sid}: target_span {span} does not match {ch!r} in {text!r}")

        if sent.get("audio_key") != sid:
            errors.append(f"{sid}: audio_key != sentence_id")

        cp_list = sent.get("context_pinyin", [])
        tts = sent.get("tts_text", "")
        if not cp_list and tts != text:
            errors.append(f"{sid}: context_pinyin is [] so tts_text must equal text")
        for cp in cp_list:
            cidx = cp.get("index", -1)
            if not (0 <= cidx < len(text)) or text[cidx] != cp.get("char"):
                errors.append(f"{sid}: context_pinyin mismatch at {cidx}")

    missing_sent_senses = sorted(all_sense_ids - senses_with_sent)
    if missing_sent_senses:
        errors.append(f"Senses with 0 sentences: {missing_sent_senses}")

    return errors


if __name__ == "__main__":
    nums = [int(x) for x in sys.argv[1:]] if len(sys.argv) > 1 else list(range(1, 10))
    total_err = 0
    for n in nums:
        errs = validate_batch(n)
        if errs:
            print(f"[FAIL] jh_batch_{n:03d}: {len(errs)} errors")
            for e in errs[:20]:
                print("  -", e)
            total_err += len(errs)
        else:
            data = json.loads((ENRICHED_DIR / f"jh_batch_{n:03d}.json").read_text(encoding="utf-8"))
            print(
                f"[PASS] jh_batch_{n:03d}: {len(data.get('entries', []))} entries, "
                f"{sum(len(e.get('senses', [])) for e in data.get('entries', []))} senses, "
                f"{len(data.get('sentences', []))} sentences"
            )
    sys.exit(1 if total_err else 0)
