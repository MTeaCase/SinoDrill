# Third-Party Licenses and Attributions

SinoDrill incorporates or references open-source datasets, font/glyph assets, and runtime libraries under their respective licenses. This document records the verified license status, copyright notices, and compliance obligations for every third-party source used by the project.

---

## Summary Table

| Component / Repository | Source URL | Verified License (SPDX) | Copyright / Attribution | Usage & Compliance Status |
| :--- | :--- | :--- | :--- | :--- |
| **fangkuai-wenyan** (方块文言) | https://github.com/OvOHongYu/fangkuai-wenyan | **MIT** | Copyright (c) 2026 OvOHongYu | **Cleared for ETL & redistribution** (code, card JSONs, passage JSONs). Bundled upstream fonts (Monocraft / Ark Pixel, OFL-1.1) are **not** used. |
| **guanfu-wenyanwen-fanyi** (文言文翻译对照) | https://github.com/guanfujushi/guanfu-wenyanwen-fanyi | **MIT** | Copyright (c) 2026 观复居士 (Guanfu Jushi) | **Cleared for ETL & redistribution** (`SKILL.md` grammar/translation reference tables). |
| **Classical-Modern** (古文-现代文双语平行语料) | https://github.com/NiuTrans/Classical-Modern | **MIT** | Copyright (c) 2022 NiuTrans Open Source | **Cleared for ETL & redistribution** (`双语数据/` paired classical–modern Chinese prose sentences for extracurricular examples). |
| **shuowen** (說文解字) | https://github.com/shuowenjiezi/shuowen | **Apache-2.0** | Copyright 2019 Shuowen.org | **Cleared for ETL & redistribution** (9,833 JSON character entries). Retain Apache-2.0 license text & notice of modifications. |
| **kaiyuan-small-seal-font** (開元小篆) — Glyphs / Font | https://github.com/frankslin/kaiyuan-small-seal-font | **OFL-1.1** | Copyright (c) 2026 Kaiyuan Small Seal Font Contributors | **Cleared for bundling & SVG extraction** (`glyphs/u*.svg`). Retain OFL-1.1 license & copyright notice; do not sell font software alone; derivative fonts stay OFL-1.1. |
| **Unicode `SealSources.txt`** (vendored in `kaiyuan-small-seal-font`) | https://www.unicode.org/Public/ (UAX #60, Unicode 18.0.0) | **Unicode-3.0** | Copyright © 1991-2023 Unicode, Inc. | **Cleared for ETL mapping** (`kSEAL_MCJK` modern CJK → Small Seal codepoint). Must retain verbatim Unicode-3.0 notice below. |
| **Junior-Middle-School-poetry** (初中诗词) | https://github.com/tangyuan0821/Junior-Middle-School-poetry | **CC-BY-SA-4.0** | 汤圆 (`tangyuan0821`); partially adapted from Clover Yan (`gaokao-poetry`, CC BY-SA 4.0) | **ShareAlike obligation**: Ancient poem texts are Public Domain, but the JSON compilations are CC BY-SA 4.0. Any derivative dataset incorporating these JSONs must retain attribution and be released under CC BY-SA 4.0. |
| **wenyan-word-training** (文言实词限时训练) | https://github.com/YYiChen/wenyan-word-training | **NO LICENSE (All Rights Reserved)** | YYiChen (`yyyyyc001@gmail.com`) | **DO NOT REDISTRIBUTE**: No `LICENSE` file or license grant exists in the repository. Kept locally in `pipeline/sources/` for schema reference only; do not bundle `public-data/questions.json` without explicit written permission from the author. |
| **ts-fsrs** (planned Web/TS runtime) | https://github.com/open-spaced-repetition/ts-fsrs | **MIT** | Open Spaced Repetition contributors | Planned runtime dependency for TypeScript/Web FSRS scheduling. |
| **FSRS-Kotlin** (planned Android/Kotlin runtime) | https://github.com/open-spaced-repetition | **MIT** | Open Spaced Repetition / FSRS-Kotlin contributors | Planned runtime dependency for Kotlin/Android FSRS scheduling. |

---

## Detailed Notices and License Texts

### 1. fangkuai-wenyan (MIT)

- **Repository:** https://github.com/OvOHongYu/fangkuai-wenyan
- **Scope:** Classical Chinese content word cards (`shici_*.json`), function word cards (`xuci*.json`), contrast cards (`compare.json`), and high-school textbook passages with word annotations (`texts_*.json`).
- **Note:** Upstream `THIRD-PARTY-LICENSES.md` notes that its bundled pixel fonts (`monocraft.ttf`, `ark_pixel.ttf`) are under SIL OFL-1.1; SinoDrill does not extract or redistribute those fonts.

```text
MIT License

Copyright (c) 2026 OvOHongYu

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

---

### 2. guanfu-wenyanwen-fanyi (MIT)

- **Repository:** https://github.com/guanfujushi/guanfu-wenyanwen-fanyi
- **Scope:** `SKILL.md` reference tables (function words, archaic/modern semantics, phonetic loans / 通假字, special syntax, 5-step translation workflow, fixed sentence patterns, textbook examples).

```text
MIT License

Copyright (c) 2026 观复居士 (Guanfu Jushi)

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

---

### 3. shuowen (Apache License 2.0)

- **Repository:** https://github.com/shuowenjiezi/shuowen
- **Scope:** *Shuowen Jiezi* (說文解字) structured JSON entries (`data/*.json`), including headwords, Xu Shen explanations, radicals, components, variants, and Duan Yucai annotations.
- **Modifications:** SinoDrill ETL extracts, normalizes, and indexes subsets of these JSON entries into SinoDrill content bundles.

```text
Copyright 2019 Shuowen.org

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
```

---

### 4. kaiyuan-small-seal-font (SIL Open Font License 1.1)

- **Repository:** https://github.com/frankslin/kaiyuan-small-seal-font
- **Scope:** Small Seal Script (小篆) vector glyph SVGs (`glyphs/u3D000.svg`–`u3FC3F.svg`) traced from public-domain woodblock scans of the Chen Changzhi (1873) edition of *Shuowen Jiezi*.
- **Notice:** Build scripts in upstream `scripts/` are currently marked license TBD (leaning MIT) and are not redistributed by SinoDrill.

```text
Copyright (c) 2026 Kaiyuan Small Seal Font Contributors
(https://github.com/frankslin/kaiyuan-small-seal-font)

This Font Software is licensed under the SIL Open Font License, Version 1.1.
Full license text available at: https://scripts.sil.org/OFL
(and in pipeline/sources/kaiyuan-small-seal-font/OFL.txt).

Permission is hereby granted, free of charge, to any person obtaining a
copy of the Font Software to use, study, copy, merge, embed, modify,
redistribute, and sell modified and unmodified copies of the Font
Software, subject to the conditions of the SIL Open Font License 1.1:
1. Neither the Font Software nor any of its individual components, in
   Original or Modified Versions, may be sold by itself.
2. Original or Modified Versions of the Font Software may be bundled,
   redistributed and/or sold with any software, provided that each copy
   contains the above copyright notice and this license.
3. Derivative Font Software must remain under SIL OFL 1.1 and must not
   use Reserved Font Names without explicit permission.
```

---

### 5. Unicode Character Database — `SealSources.txt` (Unicode License v3)

- **Source:** Unicode 18.0.0 UAX #60 `SealSources.txt`, vendored at `pipeline/sources/kaiyuan-small-seal-font/third_party/unicode/ucd/SealSources.txt`.

```text
UNICODE LICENSE V3

COPYRIGHT AND PERMISSION NOTICE

Copyright © 1991-2023 Unicode, Inc.

Permission is hereby granted, free of charge, to any person obtaining a
copy of data files and any associated documentation (the "Data Files") or
software and any associated documentation (the "Software") to deal in the
Data Files or Software without restriction, including without limitation
the rights to use, copy, modify, merge, publish, distribute, and/or sell
copies of the Data Files or Software, and to permit persons to whom the
Data Files or Software are furnished to do so, provided that either (a)
this copyright and permission notice appear with all copies of the Data
Files or Software, or (b) this copyright and permission notice appear in
associated Documentation.

THE DATA FILES AND SOFTWARE ARE PROVIDED "AS IS", WITHOUT WARRANTY OF ANY
KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT OF
THIRD PARTY RIGHTS.

IN NO EVENT SHALL THE COPYRIGHT HOLDER OR HOLDERS INCLUDED IN THIS NOTICE
BE LIABLE FOR ANY CLAIM, OR ANY SPECIAL INDIRECT OR CONSEQUENTIAL DAMAGES,
OR ANY DAMAGES WHATSOEVER RESULTING FROM LOSS OF USE, DATA OR PROFITS,
WHETHER IN AN ACTION OF CONTRACT, NEGLIGENCE OR OTHER TORTIOUS ACTION,
ARISING OUT OF OR IN CONNECTION WITH THE USE OR PERFORMANCE OF THE DATA
FILES OR SOFTWARE.

Except as contained in this notice, the name of a copyright holder shall
not be used in advertising or otherwise to promote the sale, use or other
dealings in these Data Files or Software without prior written
authorization of the copyright holder.
```

---

### 6. Junior-Middle-School-poetry (CC BY-SA 4.0)

- **Repository:** https://github.com/tangyuan0821/Junior-Middle-School-poetry
- **Author:** 汤圆 (`tangyuan0821`), partially adapted from `gaokao-poetry` by Clover Yan (https://github.com/clover-yan/gaokao-poetry, CC BY-SA 4.0).
- **License:** Creative Commons Attribution-ShareAlike 4.0 International (https://creativecommons.org/licenses/by-sa/4.0/legalcode).
- **Compliance Note:** Underlying classical Chinese literary works are in the Public Domain. The structured JSON files (`poetry.json`, `sentences.json`, `split_poetry.json`) are licensed under CC BY-SA 4.0. If SinoDrill distributes any derived dataset adapted from these JSON files, that derived dataset must carry attribution to 汤圆 and Clover Yan, indicate changes made, and be distributed under CC BY-SA 4.0.

---

### 7. wenyan-word-training (No License — Restricted)

- **Repository:** https://github.com/YYiChen/wenyan-word-training
- **Verified Status:** No `LICENSE` file and no license declaration exist in the repository as of clone date. Under default copyright law, all rights remain reserved by the author (`yyyyyc001@gmail.com`).
- **Policy:** `public-data/questions.json` (87 sample questions) and repository code are **excluded from redistribution and production content packs** unless and until written licensing permission is obtained from the copyright holder.

---

### 8. Planned Runtime Libraries

- **`ts-fsrs`** (https://github.com/open-spaced-repetition/ts-fsrs) — **MIT License**. Will be installed via package manager in the Web/TypeScript client, with upstream license preserved in build outputs.
- **`FSRS-Kotlin`** (https://github.com/open-spaced-repetition) — **MIT License**. Will be included in the Android/Kotlin client, with upstream license preserved in app legal notices.

---

### 9. Classical-Modern (MIT)

- **Repository:** https://github.com/NiuTrans/Classical-Modern
- **Scope:** Paired Classical–Modern Chinese bilingual corpus (`双语数据/*/source.txt` and `target.txt`), used to extract verified extracurricular classical prose sentences and reference translations (e.g., *Shiji*, *Zuozhuan*, *Zhanguoce*, *Mengzi*, *Hanfeizi*, *Zizhi Tongjian*, *Shishuo Xinyu*, *Lüshi Chunqiu*).

```text
MIT License

Copyright (c) 2022 NiuTrans Open Source

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```
