#!/usr/bin/env python3
"""Apply 4 Hydrogen enriched v1.2.1 sentence translations into core-exam-v1.

Updates only the affected `sentences_*.json` shards inside
`public/packs/core-exam-v1/`, bumps `core-exam-v1` version to `1.1.0`,
recomputes exact SHA-256 and byte sizes in `core-exam-v1/manifest.json`,
and updates ONLY the `core-exam-v1` entry + `updated_at` in
`public/packs/registry.json` (leaving all other 13 packs byte-identical).
"""

from __future__ import annotations

import datetime as dt
import hashlib
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ENRICHED_DIR = ROOT / "pipeline" / "work" / "enriched_v121_trans"
PACK_DIR = ROOT / "public" / "packs" / "core-exam-v1"
REGISTRY_PATH = ROOT / "public" / "packs" / "registry.json"
NEW_VERSION = "1.1.0"
ANNOTATION_RE = re.compile(r"^（[^）]+）")


def write_json_lf(path: Path, obj: object) -> tuple[str, int]:
    raw = (json.dumps(obj, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    path.write_bytes(raw)
    return hashlib.sha256(raw).hexdigest(), len(raw)


def load_enriched_translations() -> dict[str, str]:
    mapping: dict[str, str] = {}
    batch_files = sorted(ENRICHED_DIR.glob("trans_batch_*.json"))
    if not batch_files:
        raise FileNotFoundError(f"No trans_batch_*.json found in {ENRICHED_DIR}")
    for bf in batch_files:
        data = json.loads(bf.read_text(encoding="utf-8"))
        items = data["items"] if isinstance(data, dict) and "items" in data else data
        for it in items:
            sid = it["sentence_id"]
            trans = (it.get("translation") or "").strip()
            if not trans:
                raise ValueError(f"Empty translation for {sid} in {bf.name}")
            if ANNOTATION_RE.match(trans):
                raise ValueError(f"Annotation-style prefix remains for {sid}: {trans}")
            mapping[sid] = trans
    return mapping


def main() -> None:
    trans_map = load_enriched_translations()
    manifest_path = PACK_DIR / "manifest.json"
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))

    updated_sentences = 0
    changed_shards: list[str] = []
    remaining_annotations = 0

    for shard in manifest["shards"]:
        if shard["kind"] != "sentences":
            continue
        shard_path = PACK_DIR / shard["file"]
        payload = json.loads(shard_path.read_text(encoding="utf-8"))
        shard_changed = False
        for sent in payload.get("sentences", []):
            sid = sent["sentence_id"]
            if sid in trans_map and sent.get("translation") != trans_map[sid]:
                sent["translation"] = trans_map[sid]
                updated_sentences += 1
                shard_changed = True
            if ANNOTATION_RE.match((sent.get("translation") or "").strip()):
                remaining_annotations += 1
        if shard_changed:
            sha, size = write_json_lf(shard_path, payload)
            shard["sha256"] = sha
            shard["size_bytes"] = size
            changed_shards.append(shard["file"])

    if remaining_annotations > 0:
        raise RuntimeError(f"Still found {remaining_annotations} annotation-style translations in core-exam-v1!")

    now_iso = dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    manifest["version"] = NEW_VERSION
    manifest["built_at"] = now_iso
    manifest_sha, _manifest_size = write_json_lf(manifest_path, manifest)
    total_size_bytes = sum(int(s["size_bytes"]) for s in manifest["shards"])

    registry = json.loads(REGISTRY_PATH.read_text(encoding="utf-8"))
    found = False
    for pack in registry["packs"]:
        if pack["pack_id"] == "core-exam-v1":
            pack["version"] = NEW_VERSION
            pack["manifest_sha256"] = manifest_sha
            pack["total_size_bytes"] = total_size_bytes
            found = True
            break
    if not found:
        raise RuntimeError("core-exam-v1 not found in registry.json")
    registry["updated_at"] = now_iso
    write_json_lf(REGISTRY_PATH, registry)

    print(
        f"Applied {updated_sentences} translations across {len(changed_shards)} shards "
        f"({', '.join(changed_shards)}). core-exam-v1 bumped to {NEW_VERSION} "
        f"(total_size_bytes={total_size_bytes}, manifest_sha256={manifest_sha[:12]}...)."
    )


if __name__ == "__main__":
    main()
