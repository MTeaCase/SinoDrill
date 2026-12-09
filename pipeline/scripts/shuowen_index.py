#!/usr/bin/env python3
"""Shuowen Jiezi (说文解字) fast indexed lookup for SinoDrill ETL pipeline.

Source: pipeline/sources/shuowen/data/*.json (Apache-2.0)
Builds a cached JSON index on first run under pipeline/work/cache/shuowen_index.json
so repeated pipeline runs finish in <0.1s.
"""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any, Dict, List, Optional

import opencc

PIPELINE_DIR = Path(__file__).resolve().parent.parent
SHUOWEN_DATA_DIR = PIPELINE_DIR / "sources" / "shuowen" / "data"
CACHE_PATH = PIPELINE_DIR / "work" / "cache" / "shuowen_index.json"

# Manual orthodox Shuowen wordhead fallbacks where modern/OpenCC s2t differs
# from Shuowen's exact headword character.
ORTHODOX_SHUOWEN_MAP: Dict[str, List[str]] = {
    "亡": ["亾", "亡"],
    "以": ["㠯", "以"],
    "善": ["譱", "善"],
    "幸": ["𡴘", "幸"],
    "朝": ["𦩻", "朝"],
    "窮": ["𥨪", "竆", "窮"],
    "間": ["閒", "間"],
    "即": ["卽", "即"],
    "既": ["旣", "既"],
    "蓋": ["葢", "蓋"],
    "於": ["烏", "於"],
    "于": ["于"],
    "爲": ["爲", "為"],
    "為": ["爲", "為"],
    "與": ["與"],
    "無": ["無", "亡"],
    "舉": ["舉", "擧"],
    "乘": ["乘", "椉"],
    "其": ["其", "丌", "箕"],
    "孰": ["孰", "𦉾"],
    "彌": ["彌", "冞"],
    "徒": ["徒", "𨑥"],
    "愛": ["愛", "㤅"],
    "辭": ["辭", "辤"],
    "適": ["適"],
    "發": ["發"],
    "髮": ["髮"],
    "復": ["復"],
    "複": ["複"],
}


class ShuowenIndex:
    """In-memory index over all 9,833 Apache-2.0 Shuowen entries."""

    def __init__(
        self,
        data_dir: Path = SHUOWEN_DATA_DIR,
        cache_path: Path = CACHE_PATH,
    ) -> None:
        self.data_dir = data_dir
        self.cache_path = cache_path
        self._cc_s2t = opencc.OpenCC("s2t")
        self._records: Dict[str, Dict[str, Any]] = {}
        self._by_wordhead: Dict[str, List[str]] = {}
        self._by_index: Dict[str, List[str]] = {}
        self._load()

    def _load(self) -> None:
        if self.cache_path.exists():
            try:
                cached = json.loads(self.cache_path.read_text(encoding="utf-8"))
                if cached.get("version") == 1 and len(cached.get("records", {})) > 9000:
                    self._records = cached["records"]
                    self._by_wordhead = cached["by_wordhead"]
                    self._by_index = cached["by_index"]
                    return
            except Exception:
                pass

        records: Dict[str, Dict[str, Any]] = {}
        by_wordhead: Dict[str, List[str]] = {}
        by_index: Dict[str, List[str]] = {}

        for fp in sorted(self.data_dir.glob("*.json")):
            raw = json.loads(fp.read_text(encoding="utf-8"))
            rid = str(raw.get("id", fp.stem))
            wh = (raw.get("wordhead") or "").strip()
            explanation = (raw.get("explanation") or "").strip()
            radical = (raw.get("radical") or "").strip()
            components = [c for c in (raw.get("components") or []) if isinstance(c, str) and c]
            pronunciation = (raw.get("pronunciation") or "").strip()
            pinyin_full = (raw.get("pinyin_full") or "").strip()
            indexes = [x for x in (raw.get("indexes") or []) if isinstance(x, str) and x]

            rec = {
                "id": int(rid) if rid.isdigit() else rid,
                "wordhead": wh,
                "explanation": explanation,
                "radical": radical,
                "components": components,
                "pronunciation": pronunciation,
                "pinyin_full": pinyin_full,
                "indexes": indexes,
            }
            records[rid] = rec
            if wh:
                by_wordhead.setdefault(wh, []).append(rid)
            for idx_ch in indexes:
                by_index.setdefault(idx_ch, []).append(rid)

        self._records = records
        self._by_wordhead = by_wordhead
        self._by_index = by_index

        self.cache_path.parent.mkdir(parents=True, exist_ok=True)
        self.cache_path.write_text(
            json.dumps(
                {
                    "version": 1,
                    "records": records,
                    "by_wordhead": by_wordhead,
                    "by_index": by_index,
                },
                ensure_ascii=False,
            ),
            encoding="utf-8",
        )

    def _pick_best(self, rids: List[str]) -> Optional[Dict[str, Any]]:
        if not rids:
            return None
        # Prefer records with non-empty explanation and lower numeric ID.
        cands = [self._records[r] for r in rids if r in self._records]
        cands.sort(key=lambda r: (0 if r.get("explanation") else 1, int(r["id"]) if str(r["id"]).isdigit() else 999999))
        return cands[0] if cands else None

    def lookup(self, char: str, trad_form: Optional[str] = None) -> Optional[Dict[str, Any]]:
        """Look up Shuowen entry prioritizing exact trad_form, then OpenCC s2t, then simplified."""
        candidates: List[str] = []
        if trad_form:
            candidates.append(trad_form)
            candidates.extend(ORTHODOX_SHUOWEN_MAP.get(trad_form, []))
        t_conv = self._cc_s2t.convert(char)
        if t_conv and t_conv not in candidates:
            candidates.append(t_conv)
            candidates.extend(ORTHODOX_SHUOWEN_MAP.get(t_conv, []))
        if char not in candidates:
            candidates.append(char)
            candidates.extend(ORTHODOX_SHUOWEN_MAP.get(char, []))

        # Deduplicate preserving priority order
        seen = set()
        ordered: List[str] = []
        for c in candidates:
            if c and c not in seen:
                seen.add(c)
                ordered.append(c)

        # Pass 1: exact wordhead match
        for c in ordered:
            rids = self._by_wordhead.get(c)
            if rids:
                hit = self._pick_best(rids)
                if hit:
                    return hit

        # Pass 2: indexes[] match
        for c in ordered:
            rids = self._by_index.get(c)
            if rids:
                hit = self._pick_best(rids)
                if hit:
                    return hit

        return None

    def get_all_forms(self, char: str, trad_form: Optional[str] = None) -> List[str]:
        """Return candidate Shuowen forms (wordhead + indexes) for seal lookup fallback."""
        rec = self.lookup(char, trad_form=trad_form)
        if not rec:
            return []
        forms: List[str] = []
        wh = rec.get("wordhead", "")
        if wh and len(wh) == 1:
            forms.append(wh)
        for ch in rec.get("indexes", []):
            if ch and len(ch) == 1 and ch not in forms:
                forms.append(ch)
        return forms


if __name__ == "__main__":
    idx = ShuowenIndex()
    print(f"Loaded {len(idx._records)} Shuowen entries.")
    for ch, tf in [("兵", "兵"), ("发", "發"), ("发", "髮"), ("复", "復"), ("复", "複"), ("爱", "愛"), ("之", "之")]:
        hit = idx.lookup(ch, trad_form=tf)
        print(f"  {ch}/{tf} -> {hit['wordhead'] if hit else None}: {(hit['explanation'][:35] if hit else 'NONE')}")
