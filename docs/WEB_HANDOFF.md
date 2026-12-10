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
