#!/usr/bin/env python3
"""Small Seal (小篆) SVG path extractor & coordinate normalizer for SinoDrill.

Source: pipeline/sources/kaiyuan-small-seal-font/ (SIL OFL-1.1 + Unicode-3.0)
- Parses third_party/unicode/ucd/SealSources.txt (kSEAL_MCJK) and data/compat_prefer.txt.
- Applies data/overrides/ over glyphs/uXXXXX.svg (matching upstream build_font.py).
- Normalizes coordinates from viewBox="0 -880 1000 1000" into viewBox="0 0 1000 1000"
  (Y-down origin, shifted by +880, and auto-fit inside [30..970] if any stroke overflows)
  using fontTools.svgLib.path + TransformPen + SVGPathPen + BoundsPen.
- Output SVG path `d` contains only M/L/Q/C/Z commands compatible with both
  Web SVG and Android Compose PathParser.
"""

from __future__ import annotations

import re
from pathlib import Path
from typing import Dict, List, Optional, Tuple

import opencc
from fontTools.pens.basePen import BasePen
from fontTools.pens.boundsPen import BoundsPen
from fontTools.pens.recordingPen import RecordingPen
from fontTools.pens.transformPen import TransformPen
from fontTools.svgLib.path import parse_path

from shuowen_index import ShuowenIndex

PIPELINE_DIR = Path(__file__).resolve().parent.parent
SEAL_ROOT = PIPELINE_DIR / "sources" / "kaiyuan-small-seal-font"
SEAL_SOURCES = SEAL_ROOT / "third_party" / "unicode" / "ucd" / "SealSources.txt"
COMPAT_PREFER = SEAL_ROOT / "data" / "compat_prefer.txt"
GLYPHS_DIR = SEAL_ROOT / "glyphs"
OVERRIDES_DIR = SEAL_ROOT / "data" / "overrides"

# Verified 1-to-1 orthodox Shuowen Small Seal codepoints (from SealSources.txt)
# where Unicode 18.0 kSEAL_MCJK uses the strict structural seal transcription
# rather than the modern unified CJK codepoint.
VERIFIED_ORTHODOX_SEAL_CP: Dict[str, str] = {
    "兵": "3D7D7",  # 𠦛 (說文廾部 兵 小篆正字, TH-01904)
    "之": "3E195",  # 𡳿 (說文之部 之 小篆正字, TH-04301)
    "愛": "3EE7D",  # 㤅 (說文心部 愛/惠也 小篆正字, TH-07392)
    "走": "3D453",  # 𧺆 (說文走部 走 小篆正字, TH-01046)
    "莫": "3D1A5",  # 𦱁 (說文茻部 莫 小篆正字, TH-00390)
    "善": "3D7AE",  # 譱 (說文誩部 善 小篆正字, TH-01865)
    "間": "3F2BC",  # 閒 (說文門部 間/閒 小篆正字, TH-08416)
    "亡": "3F58D",  # 亾 (說文亾部 亡 小篆正字, TH-09086)
    "以": "3FBDB",  # 㠯 (說文巳部 以 小篆正字, TH-10616)
    "即": "3DE90",  # 卽 (說文皀部 即 小篆正字)
    "既": "3DE91",  # 旣 (說文皀部 既 小篆正字)
    "蓋": "3D29B",  # 葢 (說文艸部 蓋 小篆正字)
    "得": "3D596",  # 䙷 (說文彳部 得 小篆正字)
    "是": "3D4C9",  # 𣆞 (說文是部 是 小篆正字)
    "幸": "3EDCE",  # 𡴘 (說文屰/夭部 幸 小篆正字)
    "朝": "3E356",  # 𦩻 (說文倝部 朝 小篆正字)
    "窮": "3E240",  # 𥨪 (說文穴部 窮 小篆正字)
    "謝": "3D695",  # 𧭭 (說文言部 謝 小篆正字)
    "遷": "3D508",  # 𢰕 (說文辵部 遷 小篆正字)
    "乎": "3F190",  # 𠔌 (說文兮部 乎 小篆正字)
    "乃": "3DDDC",  # 𢎧 (說文乃部 乃 小篆正字)
    "於": "3DB42",  # 烏 (說文烏部 於本字 小篆正字)
    "其": "3DDB2",  # 丌 (說文丌/箕部 其古文/小篆)
    "右": "3D888",  # 又 (說文又部 右本字)
    "興": "3E19A",  # 𠦵 (說文舁部 興)
    "賊": "3E1EC",  # 𧴪 (說文戈部 賊)
}

PATH_D_RE = re.compile(r'<path[^>]*\sd="([^"]+)"')
TOKEN_RE = re.compile(r"[A-Za-z]|[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?")
ALLOWED_SVG_CMDS = {"M", "L", "Q", "C", "Z"}


def _format_num(v: float) -> str:
    rv = round(v, 1)
    if abs(rv - round(rv)) < 1e-6:
        return str(int(round(rv)))
    s = f"{rv:.1f}".rstrip("0").rstrip(".")
    return "0" if s in ("-0", "") else s


def _compact_svg_path(d: str) -> str:
    """Round coordinates cleanly and ensure only M/L/Q/C/Z commands."""
    tokens = TOKEN_RE.findall(d)
    out: List[str] = []
    for tok in tokens:
        if tok.isalpha():
            cmd = tok.upper()
            if cmd not in ALLOWED_SVG_CMDS:
                raise ValueError(f"Unsupported SVG path command: {tok}")
            out.append(cmd)
        else:
            out.append(_format_num(float(tok)))
    # Format compactly: command followed directly by first arg, spaces between numbers
    res: List[str] = []
    for i, t in enumerate(out):
        if t.isalpha():
            res.append(t)
        else:
            if res and not res[-1].isalpha():
                res.append(" ")
            res.append(t)
    return "".join(res)


class _ExplicitMLQCZPen(BasePen):
    """Emits strict absolute M/L/Q/C/Z SVG path commands (no H/V/S/T shorthands)."""

    def __init__(self) -> None:
        super().__init__(None)
        self.commands: List[str] = []

    def _pt(self, pt: Tuple[float, float]) -> str:
        return f"{_format_num(pt[0])} {_format_num(pt[1])}"

    def _moveTo(self, pt: Tuple[float, float]) -> None:
        self.commands.append(f"M{self._pt(pt)}")

    def _lineTo(self, pt: Tuple[float, float]) -> None:
        self.commands.append(f"L{self._pt(pt)}")

    def _curveToOne(
        self,
        pt1: Tuple[float, float],
        pt2: Tuple[float, float],
        pt3: Tuple[float, float],
    ) -> None:
        self.commands.append(f"C{self._pt(pt1)} {self._pt(pt2)} {self._pt(pt3)}")

    def _qCurveToOne(
        self,
        pt1: Tuple[float, float],
        pt2: Tuple[float, float],
    ) -> None:
        self.commands.append(f"Q{self._pt(pt1)} {self._pt(pt2)}")

    def _closePath(self) -> None:
        self.commands.append("Z")

    def get_d(self) -> str:
        return "".join(self.commands)


def normalize_seal_svg_path(raw_d: str, y_shift: float = 880.0) -> Tuple[str, Tuple[float, float, float, float]]:
    """Transform SVG path from viewBox='0 -880 1000 1000' to '0 0 1000 1000'.

    Uses fontTools parse_path + TransformPen + BoundsPen + _ExplicitMLQCZPen.
    Guarantees resulting coordinates stay within [0, 1000] x [0, 1000] without clipping,
    emitting strictly M/L/Q/C/Z commands.
    """
    rec = RecordingPen()
    parse_path(raw_d, TransformPen(rec, (1, 0, 0, 1, 0, y_shift)))

    bpen = BoundsPen(None)
    rec.replay(bpen)
    if bpen.bounds is None:
        raise ValueError("Empty SVG path bounds")

    xmin, ymin, xmax, ymax = bpen.bounds

    # Check if coordinates overflow [0, 1000]; if so, uniformly scale & center inside [30, 970]
    margin = 30.0
    if xmin < 0 or ymin < 0 or xmax > 1000 or ymax > 1000:
        w = max(xmax - xmin, 1.0)
        h = max(ymax - ymin, 1.0)
        box = 1000.0 - 2.0 * margin
        scale = min(box / w, box / h)
        tx = (1000.0 - w * scale) / 2.0 - xmin * scale
        ty = (1000.0 - h * scale) / 2.0 - ymin * scale
        fit_rec = RecordingPen()
        rec.replay(TransformPen(fit_rec, (scale, 0, 0, scale, tx, ty)))
        rec = fit_rec
        bpen2 = BoundsPen(None)
        rec.replay(bpen2)
        xmin, ymin, xmax, ymax = bpen2.bounds  # type: ignore[misc]

    pen = _ExplicitMLQCZPen()
    rec.replay(pen)
    norm_d = pen.get_d()
    return norm_d, (xmin, ymin, xmax, ymax)


class SealExtractor:
    """Extracts and normalizes Small Seal SVG paths from kaiyuan-small-seal-font."""

    def __init__(
        self,
        seal_root: Path = SEAL_ROOT,
        shuowen: Optional[ShuowenIndex] = None,
    ) -> None:
        self.seal_root = seal_root
        self.shuowen = shuowen
        self._cc_s2t = opencc.OpenCC("s2t")
        self._svg_files: Dict[str, Path] = {}
        self._modern_to_seal: Dict[int, str] = {}
        self._load()

    def _load(self) -> None:
        glyphs_dir = self.seal_root / "glyphs"
        overrides_dir = self.seal_root / "data" / "overrides"
        for p in sorted(glyphs_dir.glob("u*.svg")):
            cp_hex = p.stem.lstrip("uU").upper()
            ov = overrides_dir / p.name
            self._svg_files[cp_hex] = ov if ov.exists() else p

        candidates: Dict[int, List[int]] = {}
        seal_sources = self.seal_root / "third_party" / "unicode" / "ucd" / "SealSources.txt"
        for line in seal_sources.read_text(encoding="utf-8").splitlines():
            if line.startswith("U+") and "\tkSEAL_MCJK\t" in line:
                cp_str, _, val = line.split("\t")
                seal_int = int(cp_str[2:], 16)
                for m_hex in val.split():
                    candidates.setdefault(int(m_hex, 16), []).append(seal_int)

        prefer: Dict[int, int] = {}
        compat_prefer = self.seal_root / "data" / "compat_prefer.txt"
        if compat_prefer.exists():
            for line in compat_prefer.read_text(encoding="utf-8").splitlines():
                s = line.strip()
                if s and not s.startswith("#"):
                    parts = s.split()
                    prefer[int(parts[0], 16)] = int(parts[1], 16)

        for modern_cp in candidates.keys() | prefer.keys():
            chosen_int = prefer.get(modern_cp)
            if chosen_int is None:
                # Prefer lowest code point that actually has an SVG file
                avail = [sc for sc in sorted(candidates[modern_cp]) if f"{sc:05X}" in self._svg_files]
                if not avail:
                    continue
                chosen_int = avail[0]
            seal_hex = f"{chosen_int:05X}"
            if seal_hex in self._svg_files:
                self._modern_to_seal[modern_cp] = seal_hex

    def resolve_seal_hex(self, char: str, trad_form: Optional[str] = None) -> Optional[str]:
        """Find the canonical Unicode Seal hex (e.g. '3D000') for char / trad_form."""
        t = trad_form or self._cc_s2t.convert(char)
        if len(t) != 1:
            return None

        # 1. Direct kSEAL_MCJK / compat_prefer match on trad_form
        if ord(t) in self._modern_to_seal:
            return self._modern_to_seal[ord(t)]

        # 2. Curated verified orthodox Shuowen Seal codepoint
        if t in VERIFIED_ORTHODOX_SEAL_CP:
            sc = VERIFIED_ORTHODOX_SEAL_CP[t]
            if sc in self._svg_files:
                return sc

        # 3. Direct match on simplified char (if different)
        if len(char) == 1 and ord(char) in self._modern_to_seal:
            return self._modern_to_seal[ord(char)]

        # 4. Shuowen wordhead/indexes fallback
        if self.shuowen is not None:
            for form in self.shuowen.get_all_forms(char, trad_form=t):
                if ord(form) in self._modern_to_seal:
                    return self._modern_to_seal[ord(form)]

        return None

    def extract_glyph(self, char: str, trad_form: Optional[str] = None) -> Optional[Dict[str, str]]:
        """Extract normalized Small Seal glyph dict ready for glyphs_seal.json."""
        t = trad_form or self._cc_s2t.convert(char)
        if len(t) != 1:
            return None
        seal_hex = self.resolve_seal_hex(char, trad_form=t)
        if not seal_hex:
            return None
        svg_path = self._svg_files[seal_hex]
        raw_svg = svg_path.read_text(encoding="utf-8")
        m = PATH_D_RE.search(raw_svg)
        if not m:
            return None
        norm_d, _bounds = normalize_seal_svg_path(m.group(1))
        return {
            "glyph_key": f"U+{ord(t):04X}",
            "char": char,
            "trad_form": t,
            "path_d": norm_d,
            "unicode_seal": f"U+{seal_hex}",
        }


if __name__ == "__main__":
    sw = ShuowenIndex()
    ex = SealExtractor(shuowen=sw)
    for ch, tf in [("兵", "兵"), ("爱", "愛"), ("之", "之"), ("发", "發"), ("发", "髮"), ("复", "復"), ("复", "複"), ("走", "走")]:
        g = ex.extract_glyph(ch, tf)
        if g:
            print(f"{ch}/{tf} -> key={g['glyph_key']} seal={g['unicode_seal']} path_len={len(g['path_d'])}")
        else:
            print(f"{ch}/{tf} -> MISSING")
