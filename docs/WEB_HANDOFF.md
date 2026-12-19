# SinoDrill Web Client Handoff (`web/`)

This guide provides exact implementation instructions for the `web/` workspace (**React 19 + TypeScript + Vite + Tailwind v4 + Dexie + `ts-fsrs` + PWA**) consuming the shared contracts in `../public/`.

---

## 1. Tech Stack & Package Baseline

- **Runtime**: React 19, TypeScript (`strict: true`), React Router v7 (or TanStack Router)
- **Build & Styling**: Vite 6+, Tailwind CSS v4 (`@tailwindcss/vite`), `vite-plugin-pwa` (Workbox)
- **Storage**: `dexie` (v4+) + `dexie-react-hooks` (IndexedDB offline store)
- **Spaced Repetition**: `ts-fsrs` (pinned to FSRS-6 support, configured from `../public/schema/fsrs_config.json`)
- **Icons**: `lucide-react` (thin/clean strokes matching both `paper` and `minimal` styles)

---

## 2. Mounting `../public/` Without File Duplication

Configure `web/vite.config.ts` to mount the repo-root `public/` directly:

```ts
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';
import { VitePWA } from 'vite-plugin-pwa';
import path from 'node:path';

export default defineConfig({
  publicDir: path.resolve(__dirname, '../public'),
  resolve: {
    alias: {
      '@': path.resolve(__dirname, './src'),
      '@shared': path.resolve(__dirname, '../public'),
    },
  },
  server: {
    fs: {
      allow: [path.resolve(__dirname, '..')],
    },
  },
  plugins: [
    react(),
    tailwindcss(),
    VitePWA({
      registerType: 'autoUpdate',
      workbox: {
        // Precache app shell + core-exam-v1 + schema + design tokens
        globPatterns: ['**/*.{js,css,html,svg,png,woff2}', 'packs/core-exam-v1/*.json', 'packs/registry.json', 'schema/fsrs_config.json', 'design/tokens.json'],
        maximumFileSizeToCacheInBytes: 8 * 1024 * 1024,
      },
    }),
  ],
});
```

In `web/tsconfig.json`, enable `"resolveJsonModule": true` and map `"@shared/*": ["../public/*"]` so `tokens.json` and `fsrs_config.json` can be imported directly with full type safety, while runtime packs fetch via `/packs/registry.json` and `/packs/core-exam-v1/manifest.json`.

---

## 3. Zero-FOUC 2×2 Theme System (Tailwind v4)

### 3.1 Synchronous `<head>` Boot Script (`web/index.html`)
Place this inline script **before** the stylesheet/module script so the exact theme resolves prior to first paint (zero flash of wrong theme/mode):

```html
<meta name="theme-color" content="#F7F3EA" id="meta-theme-color" />
<script>
  (function () {
    var THEME_COLORS = {
      'paper-light': '#F7F3EA',
      'paper-dark': '#1A1815',
      'minimal-light': '#F8F9FB',
      'minimal-dark': '#0E1014'
    };
    var style = localStorage.getItem('sinodrill:themeStyle') || 'paper';
    var mode = localStorage.getItem('sinodrill:colorMode') || 'system';
    if (style !== 'paper' && style !== 'minimal') style = 'paper';
    if (mode !== 'light' && mode !== 'dark' && mode !== 'system') mode = 'system';
    var dark = mode === 'dark' || (mode === 'system' && window.matchMedia('(prefers-color-scheme: dark)').matches);
    var resolved = dark ? 'dark' : 'light';
    var key = style + '-' + resolved;
    var root = document.documentElement;
    root.dataset.theme = key;
    root.dataset.style = style;
    root.style.colorScheme = resolved;
    var meta = document.getElementById('meta-theme-color');
    if (meta && THEME_COLORS[key]) meta.setAttribute('content', THEME_COLORS[key]);
  })();
</script>
```

### 3.2 CSS Variables & Tailwind v4 Mapping (`web/src/styles/theme.css`)
- Map every color key in `../public/design/tokens.json` under `[data-theme="paper-light"]`, `[data-theme="paper-dark"]`, `[data-theme="minimal-light"]`, and `[data-theme="minimal-dark"]`.
- Map radii (`--radius-sm/md/lg/xl`) and primary reading font (`--font-reading`) under `[data-style="paper"]` (classical serif stack) and `[data-style="minimal"]` (modern sans stack).
- Always bind ruby `<rt>` to `typography.fontFamilies.sans.web` at `11px` (`0.6875rem`) with `line-height: 1.15` per `tokens.json`.
- Expose tokens to Tailwind v4 via `@theme { --color-bg: var(--sd-background); --color-surface: var(--sd-surface); ... }`.
- When `colorMode === 'system'`, subscribe to `window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', ...)` inside `ThemeProvider` and mirror changes to `localStorage` and Dexie `settings`.

---

## 4. Dexie (IndexedDB) Schema Design

Create `web/src/db/schema.ts` with cleanly separated **content tables** (rebuilt/updated by pack imports, tagged with `pack_id`) and **user state tables** (never wiped by pack updates/uninstalls):

```ts
this.version(1).stores({
  // Content tables (pack-owned)
  wordbooks: 'wordbook_id, pack_id, stage, kind, textbook_volume, order',
  entries: 'entry_id, pack_id, char, category, *stage_tags, *wordbook_ids',
  senses: 'sense_id, entry_id, branch_id, pack_id, pos, conflict_group, *stage_tags',
  sentences: 'sentence_id, sense_id, entry_id, pack_id, [sense_id+verified], *stage_tags',
  grammar_drills: 'drill_id, pack_id, drill_type, sub_type, entry_id, *stage_tags',
  passages: 'passage_id, pack_id, textbook_volume, stage',
  seal_glyphs: 'glyph_key, pack_id, char, trad_form',
  installed_packs: 'pack_id',
  installed_shards: '[pack_id+file], pack_id, sha256',

  // User state tables (user-owned, synced via sinodrill-backup-v1.json)
  sense_states: 'sense_id, state, due, [state+due]',
  drill_states: 'drill_id, state, due, [state+due]',
  review_logs: 'log_id, target_id, target_type, reviewed_at',
  bookmarks: '[target_type+target_id], target_type, created_at',
  settings: 'id', // singleton row id = 'user'
});
```

> **Note**: Denormalizing `entry.senses[]` into the `senses` table during pack import enables instant `conflict_group` and `pos` queries for Mode 1 distractor generation without scanning all entries.

---

## 5. `ts-fsrs` Integration

Import `fsrsConfig` from `@shared/schema/fsrs_config.json`:

```ts
import { fsrs, generatorParameters, createEmptyCard, Rating, State } from 'ts-fsrs';
import fsrsConfig from '@shared/schema/fsrs_config.json';

export function createScheduler(enableFuzz: boolean) {
  return fsrs(
    generatorParameters({
      request_retention: fsrsConfig.request_retention,
      maximum_interval: fsrsConfig.maximum_interval,
      w: fsrsConfig.w,
      enable_short_term: fsrsConfig.enable_short_term,
      enable_fuzz: enableFuzz,
    })
  );
}
```

- Serialize `Date` fields (`due`, `last_review`) as UTC ISO-8601 strings (`date.toISOString()`) in Dexie and `sinodrill-backup-v1.json`.
- Map `ts-fsrs` numeric `State` (`0..3`) ↔ backup string enum (`"New" | "Learning" | "Review" | "Relearning"`) using `fsrsConfig.states`.
- Mastery check: `state === 'Review' && stability >= fsrsConfig.mastery_threshold.min_stability_days`.

---

## 6. Key UI Components & Rendering Contracts

### 6.1 Code-Point Safe Classical Sentence & Ruby Renderer
- Always split display text with `const chars = Array.from(sentence.text)` (never `.split('')` or `.slice()` directly on UTF-16 strings) before applying `target_span: [start, end)` highlights or `context_pinyin` `<ruby>` tags.
- Build an `index -> ContextPinyinItem` map; verify `chars[i] === item.char` before rendering `<ruby>{ch}<rt>{item.pinyin}</rt></ruby>`.

### 6.2 Deterministic SVG `sense_graph` Renderer
- Group `branch.sense_graph.nodes` by `node.tier` (`0, 1, 2, ...`).
- Compute deterministic coordinates in a pure TypeScript layout helper:
  - Tier `0` centered at top (`y = paddingY`), each subsequent tier offset by `rowGap = 76`.
  - Nodes in the same tier evenly spaced horizontally around the center axis.
- Render curved cubic Bezier `<path>` edges with `<marker>` arrowheads and centered relation labels (`edge.label`).
- Style root node (`node_type === 'root'`) with `var(--sd-graph-node-root-bg)` / `var(--sd-graph-node-root-border)` and highlight the currently quizzed `sense_id`.
- Tapping any node with non-null `sense_id` scrolls to or opens that sense's detail card.

### 6.3 Small Seal Vector Glyph Component
- Look up `seal_glyphs` by `branch.seal_glyph_key` (e.g., `"U+5175"`).
- Render `<svg viewBox="0 0 1000 1000" className="w-18 h-18" aria-label={tradForm}><path d={glyph.path_d} fill="var(--sd-seal-glyph-fill)" /></svg>`.
- If `seal_glyph_key` is `null` or missing, gracefully render a styled seal-stamp badge showing `branch.trad_form` in classical serif.

### 6.4 Pack Manager & Backup Export/Import
- **Pack Download**: Fetch `registry.json`, verify `manifest_sha256` and each changed shard's `sha256` via `crypto.subtle.digest('SHA-256', arrayBuffer)` before parsing JSON and committing inside a single `db.transaction('rw', ...)`.
- **Backup Export**: Serialize Dexie `settings`, `sense_states`, `drill_states`, `review_logs`, `bookmarks`, `installed_packs` into `sinodrill-backup-v1.json` and trigger Blob download (`client_platform: "web"`).
- **Backup Import**: Parse uploaded JSON, validate `schema_version === 1` and `fsrs_config_version === 'fsrs-6-v1'`, and offer **Smart Merge** (default) or **Replace All** per `docs/DATA_CONTRACT.md §7`.

---

## 7. Recommended Route Map

- `/` — Today Dashboard (active wordbook switcher, due/new counts, streak, quick-start session CTA)
- `/study` — Unified Quiz Session (Context 4-Choice, Same-Char Compare, Grammar Drills, TTS, FSRS rating bar)
- `/lexicon` — Searchable Dictionary (search by simplified char, trad_form, pinyin, gloss) & `/lexicon/:entryId` (Etymology tabs per `trad_form`, Small Seal SVG, SVG `sense_graph`, all senses & examples)
- `/passages` & `/passages/:passageId` — Downloaded TongBian Textbook Reader (interactive clickable annotations jumping to sense/entry drawers, paragraph translation toggle, TTS)
- `/packs` — Offline Pack Manager (Core + 11 TongBian Volumes + Audio Packs, sizes, update badges, uninstall)
- `/settings` — 2×2 Theme Selector (`paper`/`minimal` × `light`/`dark`/`system`), Daily Limits, TTS Rate (`0.5x`–`1.5x`), FSRS Fuzz Toggle, Backup Export/Import, Cloud Sync Key

---

## 8. Live Production Endpoints & Cloud Sync Wiring

See [DEPLOY_EDGEONE_R2.md](DEPLOY_EDGEONE_R2.md) for full deployment details.

| Variable | Production Value | Notes |
| :--- | :--- | :--- |
| `VITE_PACK_BASE_URL` | `https://sinodrill-edge.mteacase.dpdns.org/packs` | **Required for GitHub Pages subpath (`/SinoDrill/`)**: `packManager.ts` MUST resolve `registry.json` and shard URLs against `import.meta.env.VITE_PACK_BASE_URL \|\| `${import.meta.env.BASE_URL}packs`` (never hardcode root `/packs/...`). Large/audio packs may use `https://sinodrill-cdn.mteacase.dpdns.org/packs`. |
| `VITE_SYNC_API_BASE_URL` | `https://sinodrill-edge.mteacase.dpdns.org` | Cloud sync endpoints: `POST /api/sync/push` and `GET /api/sync/pull` (send `If-None-Match` with stored `ETag` for `304 Not Modified`, pass high-entropy Sync Key per `DEPLOY_EDGEONE_R2.md`). |
| Live Web URL | `https://mteacase.github.io/SinoDrill/` | Auto-deployed via `.github/workflows/deploy-pages.yml` (`GH_PAGES_BASE=/SinoDrill/`). |

---

## 9. v1.2 Feature & Storage Additions

### 9.1 Dexie Additive Schema Upgrade (v2)
Add two pack-owned content tables in `web/src/db/schema.ts` without modifying user tables:
```ts
this.version(2).stores({
  punctuation_drills: 'drill_id, pack_id, difficulty, *stage_tags',
  dictation_drills: 'drill_id, pack_id, genre, difficulty, *stage_tags',
});
```
Update `packManager.ts` to handle `kind: "punctuation_drills"` and `kind: "dictation_drills"` shards identically to `grammar_drills` (SHA-256 verification before JSON parse + atomic Dexie transaction; uninstall deletes rows by `pack_id` without touching `drill_states`).

### 9.2 Study Top Mode Switcher (`刷词 / 断句 / 默写`) & Pre-Bundled `extra-exam-v1`
- Add a top segmented mode switcher on `/study`: **`刷词`** (existing Vocabulary + Same-Char + Grammar), **`断句`** (`punctuation_drill`, toggling `自由插 /` vs `新高考 A–H 涂卡`), and **`默写`** (`dictation_drill`, toggling `易错字挖空点选` vs `全句键盘盲写 Diff`, filterable by `全部 / 文言文 / 古诗词`).
- `extra-exam-v1` (`bundled: true`) is pre-bundled with Web static assets and auto-imported into Dexie during bootstrap alongside `core-exam-v1` (with SHA-256 verification and automatic OTA update check against `VITE_PACK_BASE_URL/registry.json`). If a user opens `断句`/`默写` before `extra-exam-v1` is built in dev mode, degrade cleanly with a lightweight empty/refresh card.

### 9.3 Unified Mistake Notebook, Error Diagnosis & Passage Bookmarks
- **Stats / Mistake Notebook (`/stats` or `/mistakes`)**:
  - Implement the deterministic active-mistake rule from `docs/QUIZ_ENGINE_SPEC.md §6.3` across all 5 `exercise_mode` values.
  - Display **Error Diagnosis** charts/cards (mistake distribution by mode, weak `grammar_tags`, and frequently missed `error_prone_blanks`), active vs. resolved filter tabs, and a 1-tap **"一键重练错题"** CTA launching `/study?mode=mistakes`.
- **Passage Bookmark Manager**:
  - In `/passages/:passageId`, add a 1-tap **"收藏生词"** button inside the clickable annotation drawer (writes to Dexie `bookmarks` with `target_type: "sense" | "entry"` and optional `note` storing `《passage.title》`).
  - Surface a **生词收藏夹** view (accessible from `/lexicon` and `/passages`) supporting removal, dictionary jump, and 1-tap targeted review.

### 9.4 Dashboard Exam Countdown Badge
- Persist optional `settings.examGoal` (`enabled`, `examType: "zhongkao" | "gaokao" | "custom"`, `label`, `targetDate: "YYYY-MM-DD"`) in Dexie `settings` and `sinodrill-backup-v1.json`.
- Configure in `/settings` (with quick presets for 中考 / 高考 / 自定义) and display a compact **Exam Countdown Badge** on `/` (Dashboard) computed strictly in `UTC+08:00` (`Asia/Shanghai`), clamping `< 0` days to `0` with `"已开考/已结束"`.

### 9.5 Vitest Cross-Platform Parity Assertions
- Extend the Vitest suite (e.g., `web/src/engine/__tests__/parity.test.ts`) to import `../public/schema/parity_test_vectors.json` and assert 100% pass rate on all `v1_2_vectors`:
  - `punctuation_grading_cases` (including half-open prefix `/` slicing and CJK Ext B surrogate-pair code-point indexing),
  - `dictation_grading_cases.blank_tile_cases` and `blind_write_diff_cases` (`normalizeForDictation`, char-level diff, `missed_error_prone_blanks`, rating),
  - `mistake_notebook_cases`,
  - `exam_countdown_cases`.

---

## 10. v1.2.1 UX Audit Sync & Desktop Workbench Additions

See [WEB_UX_AUDIT.md](./WEB_UX_AUDIT.md) and [QUIZ_ENGINE_SPEC.md §7](./QUIZ_ENGINE_SPEC.md) for full rules. All Web updates MUST stay 100% contract-aligned with Android:

### 10.1 P0 Bug Fixes & Contract Alignment (Batch 1)
1. **Queue Filter Order & Grammar Fallback (`web/src/db/queries.ts` & `web/src/core/quizEngine.ts`)**: Filter candidates by `modeFilter` BEFORE slicing by `dailyNewLimit` / `dailyReviewLimit`; when `modeFilter === 'grammar_drill'` on a wordbook with `drill_ids.length === 0`, auto-fallback to an installed grammar wordbook and show a top notice pill.
2. **Android Release Check CORS (`web/src/core/androidRelease.ts`)**: Put EdgeOne CDN (`https://sinodrill-cdn.mteacase.dpdns.org/releases/android/app-version.json`) FIRST in the browser fetch order (never hit CORS-blocked Gitee Raw first from a browser).
3. **Stats Timezone, Denominator & Preview (`web/src/pages/StatsPage.tsx`)**: Bucket the 7-day chart strictly in `Asia/Shanghai (UTC+8)`; compute "已掌握义项" denominator exclusively over senses with `entry.wordbook_ids.length > 0` (excluding `extra-shuowen-dict-v1`); parse all bookmark types in the bottom preview (max 5 + link to all) and add "展开全部" when mistakes > 40.
4. **Bookmark Stratification (`web/src/db/queries.ts` & `BookmarksPage.tsx`)**: Distinguish `playableCount` (with sentences, shown on the "一键专项重练" CTA) vs `referenceOnlyCount` (explicitly labeled `仅查阅 / 字卡自测`).
5. **Missing Entity Empty States (`PassageReaderPage.tsx` & `EntryDetailPage.tsx`)**: Distinguish Dexie loading (`undefined` before resolve) from missing record (`null`) and render a clean "未找到或所属分册未安装" card with Back / Download CTAs.
6. **Dark-Mode Segmented Control & De-Jargonized Copy (`theme.css`, `ThemeSwitcherCard.tsx`, `WordbooksPacksPage.tsx`, `SettingsPage.tsx`)**: Use `var(--sd-surface-elevated)` + `1px solid var(--sd-border)` for active segmented pills per `tokens.json#surfaceSemantics`; remove duplicate `ThemeSwitcherCard` from `/packs`; render `extra-exam-v1` via `formatPackCountsSubtitle` (`250 道断句 · 300 道默写`); default `stageFilter` to active wordbook stage; add search/filter in wordbook preview modal; replace developer jargon (`Sync Key`, `Fuzz`, `DAG`, `Hard/Good/Easy/Lapses`, `2×2 实时切换`, hardcoded `10,075`) per `QUIZ_ENGINE_SPEC.md §7.6`.

### 10.2 Study Flow, Anti-Spoiler & Keyboard Shortcuts (Batch 2)
- **Non-Occluding Flex Layout (`StudyPage.tsx`)**: Replace fixed overlapping bottom bar with `h-dvh flex flex-col` (fixed header + `flex-1 overflow-y-auto` body + natural `footer`); merge `PunctuationDrillCard` / `DictationDrillCard` submit CTAs into the unified footer to eliminate double footers.
- **One-Tap FSRS Advance + Desktop Hotkeys**: Pre-select recommended FSRS rating on submit with immediate 「下一题 (Enter / Space)」 CTA + compact override strip; add `1–4` / `A–D` (select choice), `H` (hint), `P` (pinyin), `R` (read aloud), `B` (bookmark), `Enter` / `Space` (advance), and `Ctrl/Cmd+Enter` (submit blind dictation with visible shortcut hint).
- **Anti-Spoiler, Ruby & Session Persistence**: Follow `QUIZ_ENGINE_SPEC.md §7.3–§7.4` (no `mnemonic_tip` spoiler, progressive 1-by-1 punctuation hints, non-leaking blind dictation slots, hide 「太简单 · 斩」 in `mistakes` / `punctuation_drill` / `dictation_drill`, hide/disable pinyin button when `context_pinyin.length === 0`, unify `DictationDrillCard` onto `<RubySentence />`, keep unselected distractors muted, reset `streakCount` on mode switch, widen free-slash hit targets to `>= 26px`); persist active session snapshot in `sessionStorage` so jumping to `/lexicon/:entryId` and returning restores exact `queue`/`cursor`/`streakCount`. Eliminate "0/0 / 本轮已完成" loading flashes on `/` and `/study`.

### 10.3 Desktop Workbench (`>= 1024px`) & Lexicon/Passage Polish (Batch 3)
- **Desktop Sidebar + 2-Column Dashboard (`AppShell.tsx`, `DashboardPage.tsx`)**: At `>= 1024px`, switch from mobile bottom bar to a left sidebar (`232px`, including explicit Settings & Bookmarks links) + `max-w-[1120px]` 2-column dashboard cleanly separating **「词书核心刷题」** and **「中高考专项突破」** (with live per-mode due/mastered counts).
- **Lexicon & Passage Polish**: Switch `/lexicon` search input to `type="text"` (removes native double `×`), sync `q/scope/category/limit` to URL query params, prioritize exact-syllable pinyin matches, clarify scope counts when Shuowen is uninstalled; wrap `/passages` volume pills on desktop (`flex-wrap`), align desktop word-lookup drawer to content width/side panel, add prev/next passage navigation, format IDS structurally (`unicode.ts`), label legacy `（篇名）...` translations as 「课下注释参考」, and fix all `390×844` wrapping truncations.
- **Vitest**: Assert 100% pass on `parity_test_vectors.json#v1_2_1_ux_vectors`.

---

## 11. v1.3.0 5-Tab Restructure, Learn Module, Daily FSRS & `extra-exam-v2`

Follow [QUIZ_ENGINE_SPEC.md §8](./QUIZ_ENGINE_SPEC.md), [COPYWRITING_STYLE_GUIDE.md](./COPYWRITING_STYLE_GUIDE.md), `public/schema/fsrs_config.json` (`fsrs-6-v2-daily`), `public/schema/badges_config.json`, and `public/legal/privacy_policy.json`.

### 11.1 Dexie Additive Upgrade (v3)
Add two pack-owned tables in `web/src/db/schema.ts` without touching user state tables:
```ts
this.version(3).stores({
  translation_drills: 'drill_id, pack_id, difficulty, *stage_tags',
  culture_drills: 'drill_id, pack_id, category, subtype, difficulty, *stage_tags',
});
```
Extend `packManager.ts` to support `kind: "translation_drills"` and `kind: "culture_drills"` (SHA-256 verified, atomic Dexie transaction; uninstall deletes by `pack_id` without touching `drill_states`).

### 11.2 New 5-Tab Navigation (`AppShell.tsx`)
Replace bottom bar and desktop left sidebar (`>= 1024px`) with the canonical 5 tabs:
1. **练习** (`/`): Practice Home with top segmented toggle **「综合模式 ｜ 专项练习」**, yesterday-learned reminder banner, in-place quota adjustment modal (triggered by tapping the daily quota tile or 「调配额」), switch-wordbook/shelf link, and clean 2-column mode grid in 专项练习 (remove redundant Lexicon/Passage bottom cards and top-right settings gear).
2. **学习** (`/learn`): Three sub-tabs — **文言字词** (5-word card learning flow → 「学会了，明天复习」 / 「已熟悉，跳过」 + optional 「趁热练 5 题」), **文化常识** (6-category directory + card learning flow using `culture_drills`), and **课文精读** (merges existing `/passages` cleanly).
3. **词典** (`/lexicon`): Existing lexicon + Shuowen lookup + bookmarks shortcut.
4. **统计** (`/stats`): Beijing-time 7-day chart, mastery progress, **14 offline ancient-seal Learning Badges** (`badges_config.json` + unlock toast), and mistake notebook.
5. **我的** (`/me` or `/settings`): Upgraded personal center housing Exam Goal, Appearance, Study & Review settings (including `showFsrsRatingBar` default `false`), Wordbook & Offline Pack downloads (`/packs`), Bookmarks, Cloud Sync & Backup, offline **《隐私协议》** (`public/legal/privacy_policy.json`), Open-Source License, and Update check.

### 11.3 Study Flow (`StudyPage.tsx`), Daily FSRS & Exam Scoping
- Upgrade `ts-fsrs` integration to `fsrs-6-v2-daily` (`enable_short_term: false`, `>= 1` day intervals, no `分钟/小时` previews, same-session retry copy on `Again (1)` without duplicate `review_logs`).
- Respect `settings.showFsrsRatingBar` (default `false`): hide the 4-button rating strip when off and auto-commit on answer submit.
- Replace top 3-tab switcher with a **horizontally scrollable single-row 5-mode pill strip** (`字词 / 断句 / 默写 / 翻译 / 常识`) + **1 compact scope pill** (`高中 · 必修上 ▾`) opening a 2-level stage + volume/category Popover.
- Implement `TranslationDrillCard` (6A scoring-point blanks + 6B full-sentence self-eval) and `CultureDrillCard` (`concept_choice` + `error_spot`), plus an inline **one-tap download card** when `extra-exam-v2` is not yet installed.
- Full-app copywriting audit per `docs/COPYWRITING_STYLE_GUIDE.md` (zero developer jargon, zero AI-slop phrasing).
- **Vitest**: Assert 100% pass on `parity_test_vectors.json#v1_3_0_vectors`.
