# SinoDrill (文言精练) UI Design Specification & Reference Catalog

This document catalogs the 4 canonical mobile-first UI reference screens generated via **Google Stitch** for SinoDrill (`d:\SinoDrill`), maps their layout and Material-3 semantic classes directly to the shared 2×2 design token contract in [`public/design/tokens.json`](../../public/design/tokens.json), and provides concrete implementation guidance for both [`web/`](../WEB_HANDOFF.md) (React 19 + Tailwind v4) and [`android/`](../ANDROID_HANDOFF.md) (Jetpack Compose + Material 3).

---

## 1. Stitch Project & Screen Registry

| Metadata | Value |
| :--- | :--- |
| **Stitch Project Title** | `SinoDrill Classical Chinese App` |
| **Stitch Project ID** | `16194709160971476698` (`projects/16194709160971476698`) |
| **Paper-Light Design System Asset** | `assets/10ac32ed1b874d0194c2a69c576155a4` |
| **Target Mobile Viewport** | `390px` CSS width (`780px` @2x exported PNGs) |
| **Token Source of Truth** | [`public/design/tokens.json`](../../public/design/tokens.json) (`schema_version: 1`, `v1.0.0`) |

### Reference Screen Catalog

| # | Screen Key | Theme Mode | Stitch Screen ID | Exported Size (@2x) | Visual Preview | HTML/CSS Reference |
| :-: | :--- | :--- | :--- | :--- | :--- | :--- |
| 1 | `01_quiz_paper_light` | `paper-light` (宣纸素雅 · 亮色) | `d82a65a4fcea4d8da966e25bee790a12` | `780 × 1768` | [01_quiz_paper_light.png](./screens/01_quiz_paper_light.png) | [01_quiz_paper_light.html](./screens/01_quiz_paper_light.html) |
| 2 | `02_etymology_paper_light` | `paper-light` (宣纸素雅 · 亮色) | `c33d68c193fd449a947b04829aa2eb28` | `780 × 1768` | [02_etymology_paper_light.png](./screens/02_etymology_paper_light.png) | [02_etymology_paper_light.html](./screens/02_etymology_paper_light.html) |
| 3 | `03_comparison_minimal_dark` | `minimal-dark` (现代极简 · 深色护眼) | `18ca1d1846a34084b3c1b6ebb5e26a2c` | `780 × 1794` | [03_comparison_minimal_dark.png](./screens/03_comparison_minimal_dark.png) | [03_comparison_minimal_dark.html](./screens/03_comparison_minimal_dark.html) |
| 4 | `04_wordbooks_minimal_light` | `minimal-light` (现代极简 · 亮色) | `b029c90567844211b3573797f165867a` | `780 × 1968` | [04_wordbooks_minimal_light.png](./screens/04_wordbooks_minimal_light.png) | [04_wordbooks_minimal_light.html](./screens/04_wordbooks_minimal_light.html) |

> **Important Contract Rule**: Treat the Stitch `.png` and `.html` artifacts as the **canonical layout, hierarchy, spacing, and interaction reference**, and treat [`public/design/tokens.json`](../../public/design/tokens.json) as the **single programmatic source of truth for exact hex colors, border radii, elevation, and font stacks**. Stitch's internal M3 tonal palette slightly normalizes warm paper/dark hex values in its Tailwind config (`#f7f9ff`, `#111317`); production `web/` and `android/` builds MUST bind every surface, text, border, and accent color directly to `tokens.json` (including the 4th theme `paper-dark` / 古籍松烟·夜间).

---

## 2. Screen-by-Screen Structural Breakdown

### Screen 1: `01_quiz_paper_light` — 核心刷题页 · 语境四选一（素雅纸墨 · 亮色）
- **Files**: [`screens/01_quiz_paper_light.png`](./screens/01_quiz_paper_light.png) · [`screens/01_quiz_paper_light.html`](./screens/01_quiz_paper_light.html)
- **Primary Route**: Quiz / Study Session (`CONTEXT_SENSE_CHOICE` mode in [`QUIZ_ENGINE_SPEC.md`](../QUIZ_ENGINE_SPEC.md))
- **Layout Anatomy**:
  1. **Top Progress Header**: Back icon, centered daily counter (`今日新学 8/20 · 复习 12`) over a thin `4px` rounded progress bar, and overflow menu icon.
  2. **Metadata Pill Row**: Curriculum stage pill (`初高中考纲 · 语境辨义`) + grammar badge (`通假字`, mapped to `grammarTagBg` / `grammarTagText` or `warning` / `warningBg`).
  3. **Hero Classical Sentence Card**: Centered classical sentence in serif (`学而时习之，不亦说乎？`, `classicalSentence` `22px / 1.85`), with target character `说` highlighted in cinnabar (`highlightTarget`) + `2px` underline and sans-serif ruby `<rt>` pinyin `yuè` (`11px`, toggleable). Citation (`《论语·学而》· 七上`) below, separated by a `1px` divider from the utility bar (`拼音注音` toggle pill + `0.88x 朗读` TTS button).
  4. **Prompt & 4 Stacked Choice Cards**: Question stem (`请选择加点字「说」在句中的含义`) + 4 vertically stacked cards (`min-h >= 54px`, exceeding `minTouchTargetPx: 48`), each with a circular `A/B/C/D` badge and serif/sans gloss label (`A. 愉快，高兴`, `B. 陈述，说明`, `C. 劝说，说服`, `D. 言论，主张`).
  5. **Pinned Bottom Action Bar**: `查看字源图谱` (secondary outline, opens etymology sheet/route) and `太简单 · 斩` (cinnabar tinted FSRS `Easy` / master shortcut).

### Screen 2: `02_etymology_paper_light` — 字源引申关系图页（素雅纸墨 · 亮色）
- **Files**: [`screens/02_etymology_paper_light.png`](./screens/02_etymology_paper_light.png) · [`screens/02_etymology_paper_light.html`](./screens/02_etymology_paper_light.html)
- **Primary Route**: Character Etymology & Sense Derivation Detail (`entry_id` view)
- **Layout Anatomy**:
  1. **Sticky Top Navigation**: Back button, serif title `字源图谱`, and bookmark toggle.
  2. **Character Hero Header Card**: Left-aligned carved cinnabar seal stamp (`48–72px`, rendering `glyphs_seal.json` SVG path for 小篆 `兵` with `sealGlyphFill` / `accentSeal`) beside large serif headword `兵` (`headwordDisplay: 40px`); right-aligned metadata (`bīng · 实词 · 已掌握 3/4 义项` pill + `部首：八 · 部件：⿱丘八`). Note: for merged simplified characters (`发`, `适`, `后`, `干`), insert a compact `trad_form` branch selector tab directly under this header per [`ARCHITECTURE.md`](../ARCHITECTURE.md).
  3. **《说文解字》溯源 Card**: Card with `4px` left cinnabar accent bar (`accentSeal`), serif Shuowen quote (`“械也。从廾持斤，并力之皃。”`), and modern plain-language gloss (`双手持斧钺类武器，本义为兵器。`).
  4. **Interactive 本义 → 引申义 Derivation Graph Card**: Dot-grid surface (`graphNodeBg` / `graphEdge`) showing root node (`本义：兵器`, `graphNodeRootBg` + `2px` `graphNodeRootBorder`) branching cleanly via labeled edge pills (`借代` → `士兵 / 军队` → `关联` → `战争 / 战事`; `名作动` → `用兵器杀`). Mastered nodes show solid secondary/success indicator dots; learning nodes use dashed outline borders. Tapping any node switches the bottom example card.
  5. **Anchored Textbook Example Card**: Active sense tag (`统编版教材例句 · 选中义项：兵器`), classical sentence (`收天下之兵，聚之咸阳`) with `兵` highlighted & underlined, citation (`《过秦论》· 贾谊 · 选择性必修中册`), and inline TTS `朗读` CTA.

### Screen 3: `03_comparison_minimal_dark` — 同字异句辨析页（极简 · 深色护眼）
- **Files**: [`screens/03_comparison_minimal_dark.png`](./screens/03_comparison_minimal_dark.png) · [`screens/03_comparison_minimal_dark.html`](./screens/03_comparison_minimal_dark.html)
- **Primary Route**: Gaokao Same-Character Cross-Sentence Comparison (`SAME_CHAR_COMPARE` mode)
- **Layout Anatomy**:
  1. **Minimal Dark Top Bar + Hairline Progress**: Back button, title `同字异句辨析 · 高考王牌题`, right-aligned tabular monospace timer (`01:24`, `JetBrains Mono` / `tabular-nums`), and `5 / 12` progress pill above a crisp `2px` progress bar (`primary`).
  2. **Question Stem**: High-contrast prompt (`下列各组句子中，加点字「兵」的意义和用法相同的一项是`, `兵` in `accentSeal` / `highlightTarget`) + subtitle `课内教材句 × 课外迁移句 对照辨析`.
  3. **4 Pairwise Comparison Cards (A/B/C/D)**: Clean `1px`-bordered dark surface cards (`surface` / `border`, active state highlighted with `primary` border and tinted fill). Each card displays an `A–D` letter square on the left and two stacked sentences separated by a `1px` `divider` (`①` textbook sentence + `课内` badge, `②` transfer sentence + `课外` badge), with target character `兵` underlined and highlighted in coral/accent.
  4. **Bottom Exam Action Bar**: `标记疑难` bookmark toggle on left + high-contrast primary `确认答案` button on right.

### Screen 4: `04_wordbooks_minimal_light` — 词书与统编版 11 册分册管理页（极简 · 亮色）
- **Files**: [`screens/04_wordbooks_minimal_light.png`](./screens/04_wordbooks_minimal_light.png) · [`screens/04_wordbooks_minimal_light.html`](./screens/04_wordbooks_minimal_light.html)
- **Primary Route**: Wordbooks, TongBian 11-Volume Offline Pack Manager & Theme Switcher
- **Layout Anatomy**:
  1. **Sticky Header**: Book icon + `词书与教材分册`, right-aligned emerald `离线可用` status badge (`success` / `successBg`).
  2. **Stage Segmented Control**: 3-column pill switcher (`初中中考` / `高中高考` / `语法专项`).
  3. **Active Wordbook Summary Card**: Left `4px` cobalt accent bar (`primary`), `核心考纲 · 已内置` badge, title `高考 120 实词`, tabular progress readout (`已掌握 48 / 120` · `40%`) + `8px` progress bar, FSRS due chip (`FSRS 今日待复习 18 项`), and primary CTA `继续刷题`.
  4. **统编版教材分册扩展包 List**: Header (`共 11 册 · 按需离线下载`) followed by volume rows displaying title (`七年级上册`, `高中必修上册`, `高中必修下册`, `选择性必修上册`, …), representative passages + pack size (`1.2 MB` – `1.8 MB`), and right-side state pill (`✓ 已安装` in `success` / `successBg` or outline button `下载 1.6 MB` in `primary`).
  5. **Compact 2×2 Appearance Switcher Card**:
     - `风格`: `素雅纸墨` (`paper`) | `极简` (`minimal`)
     - `色彩模式`: `亮色` (`light`) | `深色` (`dark`) | `跟随系统` (`system`)
  6. **Bottom 4-Tab Navigation Bar**: `刷题` / `字源` / `词书` (active) / `统计`.

---

## 3. Mapping Stitch Reference Classes → `public/design/tokens.json`

Use this translation table when porting the Stitch HTML/CSS layout into `web/` Tailwind v4 tokens or `android/` Compose `LocalSinoDrillColors`:

| UI Role | Stitch HTML Class | `public/design/tokens.json` Key | `paper-light` | `paper-dark` | `minimal-light` | `minimal-dark` |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| App Canvas | `bg-surface` / `bg-surface-container-low` | `colors.background` | `#F7F3EA` | `#1A1815` | `#F8F9FB` | `#0E1014` |
| Elevated Card | `bg-surface-container-lowest` | `colors.surface` | `#FFFDF8` | `#24211D` | `#FFFFFF` | `#161920` |
| Recessed Well / Segmented Track | `bg-surface-container-high` | `colors.surfaceVariant` | `#EFE8DA` | `#2F2B25` | `#F0F2F6` | `#1F242E` |
| Primary Text | `text-on-surface` | `colors.textPrimary` | `#231F1A` | `#EFE8DA` | `#111827` | `#F3F4F6` |
| Secondary Text | `text-on-surface-variant` | `colors.textSecondary` | `#575046` | `#BFB5A4` | `#4B5563` | `#B4BDC9` |
| Muted / Meta Caption | `text-on-surface-variant` (caption) | `colors.textMuted` | `#7C7366` | `#918777` | `#6B7280` | `#8590A2` |
| Card Hairline Border | `border-outline-variant` | `colors.border` | `#DFD6C5` | `#3E3830` | `#E2E6EE` | `#2B3240` |
| Internal Divider | `bg-outline-variant/60` | `colors.divider` | `#E9E1D2` | `#312C26` | `#EDF0F5` | `#212733` |
| Primary Brand Action | `bg-primary-container` / `text-primary` | `colors.primary` (or `secondary` teal in `paper` progress bars) | `#9E2A22` (`#2E5A4C` teal) | `#E06D60` (`#67B397` teal) | `#2563EB` | `#60A5FA` |
| Target Character Highlight | `text-secondary` + underline | `colors.highlightTarget` / `highlightTargetBg` | `#A6261E` / `#F9E5E1` | `#F28477` / `#46231F` | `#1D4ED8` / `#DBEAFE` | `#93C5FD` / `#1E3A5F` (or `#F87171` `accentSeal` for contrast) |
| Seal Stamp / Etymology Accent | `bg-secondary` / `border-l-secondary` | `colors.accentSeal` / `sealGlyphFill` | `#B33A2E` / `#8C251C` | `#E37164` / `#E06D60` | `#DC2626` / `#1E293B` | `#F87171` / `#E2E8F0` |
| Grammar Tag Pill | `bg-tertiary-fixed/70 text-tertiary` | `colors.grammarTagBg` / `grammarTagText` | `#EFE6D5` / `#5E492C` | `#363026` / `#DFCFAF` | `#EEF2F7` / `#334155` | `#242B38` / `#CBD5E1` |
| Installed / Mastered Status | `bg-secondary-container/40 text-secondary` | `colors.success` / `successBg` | `#2D6A4F` / `#E3F2EA` | `#6AC296` / `#1C382B` | `#15803D` / `#DCFCE7` | `#4ADE80` / `#143524` |
| Etymology Graph Root Node | `bg-secondary-fixed/50 border-secondary` | `colors.graphNodeRootBg` / `graphNodeRootBorder` | `#F6E2DF` / `#9E2A22` | `#4C231E` / `#E06D60` | `#DBEAFE` / `#2563EB` | `#1E3A5F` / `#60A5FA` |
| Etymology Graph Child & Edges | `border-outline-variant` | `colors.graphNodeBg` / `graphNodeBorder` / `graphEdge` | `#FFFDF8` / `#C9BEA9` / `#8A7F6E` | `#24211D` / `#524A3F` / `#948A7A` | `#FFFFFF` / `#CBD5E1` / `#94A3B8` | `#161920` / `#3B4457` / `#64748B` |

> **Palette Note on `paper-light` Teal vs. Cinnabar**: In the Stitch `paper-light` screens, teal-ink (`#2B5F58` → `tokens.json` `secondary: #2E5A4C`) is used for calm progress bars, mastered indicators, and secondary CTAs (`查看字源图谱`, `朗读`), while cinnabar red (`#B83B2E` → `tokens.json` `primary: #9E2A22` / `accentSeal: #B33A2E` / `highlightTarget: #A6261E`) is reserved for high-salience focal points (the highlighted target character, seal stamp, Shuowen accent bar, root sense node, and `太简单 · 斩`). Preserve this calm scholarly balance in both `paper-light` and `paper-dark`.

---

## 4. Implementation Guidance for `web/` (React 19 + Tailwind v4)

1. **Zero External CDN Dependencies in Production**: The Stitch HTML prototypes load `cdn.tailwindcss.com`, Google Fonts, and Material Symbols CDN for previewing. In `web/`:
   - Replace Tailwind CDN with `@tailwindcss/vite` + CSS custom properties from `public/design/tokens.json` (`web/src/styles/theme.css`).
   - Replace Material Symbols with `lucide-react` (thin `1.75px` stroke width matching both `paper` and `minimal`).
   - Use local/system CJK font stacks from `tokens.json` (`typography.fontFamilies.serif.web` and `.sans.web`) so offline PWA launches never block on network fonts.
2. **Responsive Container Width**: Stitch screenshots are rendered at `390px` mobile width; on tablet/desktop viewports, center the content shell within `layout.webMaxContentWidthPx` (`760px`) and quiz cards within `layout.quizCardMaxWidthPx` (`640px`), matching `04_wordbooks_minimal_light.html`'s `max-w-2xl mx-auto` pattern.
3. **Ruby Pinyin Rendering**: Always render `<ruby>` / `<rt>` using `typography.rubyPinyin` (`11px`, sans-serif, `line-height: 1.15`) even under `[data-style="paper"]` so tone marks (`yuè`, `kè hán`) remain crisp at small sizes.
4. **Interactive Etymology Graph**: Use the vertical branching layout from `02_etymology_paper_light.html` (responsive 2-column child branches under the root node) rendered via structured HTML/Flexbox + crisp SVG connectors so screen readers, keyboard navigation, and tap targets (`>=48px`) work seamlessly without canvas blur.
5. **Zero-FOUC 2×2 Theme Switcher**: Bind the compact 2×2 switcher shown in `04_wordbooks_minimal_light.html` directly to `localStorage` (`sinodrill:themeStyle`, `sinodrill:colorMode`) + Dexie `settings`, keeping `document.documentElement.dataset.theme` and `<meta name="theme-color">` in sync as specified in [`WEB_HANDOFF.md`](../WEB_HANDOFF.md).

---

## 5. Implementation Guidance for `android/` (Jetpack Compose + Material 3)

1. **Theme & Edge-to-Edge Parity**: Bind `SinoDrillTheme(themeStyle, colorMode)` directly to `public/design/tokens.json` via `LocalSinoDrillColors`, `LocalSinoDrillRadii`, and `LocalSinoDrillStyle` (`ANDROID_HANDOFF.md` §4). Ensure `paper` uses `FontFamily.Serif` for headwords/sentences and `FontFamily.SansSerif` for UI labels/ruby pinyin; `minimal` uses `FontFamily.SansSerif` throughout, with `FontFeatureSettings = "tnum"` (`tabular-nums`) for timers (`01:24`) and progress counters (`48 / 120`).
2. **Screen-to-Composable Mapping**:
   - **`01_quiz_paper_light`** → `QuizScreen`: `Scaffold` with `LinearProgressIndicator`, `Surface` sentence card with custom `RubyText` composable (drawing sans-serif `11.sp` pinyin above highlighted `AnnotatedString` spans with `TextDecoration.Underline`), 4 `OutlinedCard` choices (`heightIn(min = 54.dp)`), and bottom `Surface` bar with `navigationBarsPadding()`.
   - **`02_etymology_paper_light`** → `EntryDetailScreen` / `EtymologyGraphCard`: Render `glyphs_seal.json` SVG `path_d` inside a `Canvas`/`PathParser` square seal badge (`48.dp`–`72.dp`, `accentSeal` fill + `onPrimary` glyph), followed by the `《说文解字》` card with `4.dp` start accent strip, an interactive Compose `Column`/`Row` + `Canvas` arrow derivation tree, and a pinned bottom textbook sentence card with `TextToSpeech` playback (`0.88f` speech rate).
   - **`03_comparison_minimal_dark`** → `CompareDrillScreen`: High-contrast `minimal-dark` surface hierarchy (`#0E1014` canvas, `#161920` cards, `#2B3240` `1.dp` border), `2.dp` full-width progress bar, pairwise `Column` with `HorizontalDivider`, and `课内` / `课外` `SuggestionChip`/pill badges.
   - **`04_wordbooks_minimal_light`** → `WordbooksScreen`: `SingleChoiceSegmentedButtonRow` for the 3 curriculum tabs (`初中中考` / `高中高考` / `语法专项`), active wordbook progress card with `4.dp` start accent bar, `LazyColumn` of the 11 TongBian textbook volume packs (`WorkManager` download states: `下载 X.X MB` → progress → `✓ 已安装`), compact 2×2 `ThemeSwitcherCard`, and M3 `NavigationBar` (`刷题` / `字源` / `词书` / `统计`).
3. **Touch Targets & Motion**: Enforce `minTouchTargetPx: 48` (`48.dp`) on all option cards, graph nodes, TTS buttons, and segmented pills; keep state transitions snappy (`150ms`–`200ms` tween/spring) matching the calm, zero-clutter scholarly feel of the Stitch prototypes.
