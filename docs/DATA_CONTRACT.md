# SinoDrill Data Contract

This document is the authoritative field-by-field contract for all files in `public/packs/`, `public/schema/`, and cross-platform user backups. Formal Draft 2020-12 schemas live in `public/schema/*.schema.json`.

---

## 1. File Inventory & Schema Map

| Runtime File Path | JSON Schema | Purpose |
| :--- | :--- | :--- |
| `public/packs/registry.json` | `public/schema/registry.schema.json` | Top-level catalog of bundled & downloadable packs |
| `public/packs/<pack_id>/manifest.json` | `public/schema/manifest.schema.json` | Pack metadata, counts, dependencies, shard SHA-256 list |
| `public/packs/<pack_id>/wordbooks.json` | `public/schema/wordbooks.schema.json` | Study decks (`exam_core`, `textbook`, `grammar_special`) |
| `public/packs/<pack_id>/entries_*.json` | `public/schema/entries.schema.json` | Lexicon headwords, etymology branches, sense graphs, senses |
| `public/packs/<pack_id>/sentences_*.json` | `public/schema/sentences.schema.json` | Context sentences linked to `sense_id` with pinyin & TTS |
| `public/packs/<pack_id>/grammar_drills.json` | `public/schema/grammar_drills.schema.json` | 4-choice Xuci, special syntax, 词类活用, 通假, 古今异义 drills |
| `public/packs/<pack_id>/passages.json` | `public/schema/passages.schema.json` | Annotated TongBian textbook full passages |
| `public/packs/<pack_id>/glyphs_seal.json` | `public/schema/glyphs_seal.schema.json` | Small Seal (小篆) SVG path data (`viewBox="0 0 1000 1000"`) |
| `public/schema/fsrs_config.json` | — (Canonical data file) | Pinned FSRS-6 parameters shared by Web & Android |
| `sinodrill-backup-v1.json` | `public/schema/backup_v1.schema.json` | Cross-platform Web ↔ Android user state export/import |

---

## 2. Stable Identifier Rules

**CRITICAL**: User FSRS memory states key permanently on `sense_id` and `drill_id`. Once published in a release pack, IDs MUST NEVER be renumbered or renamed.

| Entity | Format Regex | Example | Construction Rule |
| :--- | :--- | :--- | :--- |
| `pack_id` | `^[a-z0-9]+(?:-[a-z0-9]+)*$` | `core-exam-v1`, `textbook-g7a-v1` | Kebab-case with major contract suffix `-v1` |
| `wordbook_id` | `^wb_[a-z0-9_]+$` | `wb_gaokao_120`, `wb_tb_hs_req1` | `wb_` + semantic slug |
| `entry_id` | `^e_[a-z0-9]+_[0-9a-f]{4,6}(?:_[0-9a-f]{4,6})*$` | `e_bing_5175`, `e_suoyi_6240_4ee5` | `e_<primary_pinyin_ascii>_<lowercase_hex_codepoint(s)>` |
| `branch_id` | `^b_[a-z0-9_]+$` | `b_fa_53d1_767c`, `b_fa_53d1_9aee` | `b_<entry_slug>_<trad_hex_or_index>` |
| `sense_id` | `^s_[a-z0-9_]+$` | `s_bing_5175_01`, `s_fa_53d1_9aee_01` | `s_<entry_or_branch_slug>_<two_digit_seq>` |
| `sentence_id` | `^sent_[a-z0-9_]+$` | `sent_bing_5175_01_001` | `sent_<sense_slug>_<three_digit_seq>` |
| `drill_id` | `^d_[a-z0-9_]+$` | `d_xuci_zhi_001` | `d_<drill_category>_<seq>` |
| `passage_id` | `^p_[a-z0-9_]+$` | `p_hs_req1_quanxue` | `p_<volume>_<work_pinyin_slug>` |
| `seal_glyph_key` | `^U\+[0-9A-F]{4,6}$` | `U+5175`, `U+767C`, `U+9AEE` | Uppercase Unicode codepoint of **`trad_form`** |
| `conflict_group` | `^cg_[a-z0-9_]+$` | `cg_military`, `cg_go_visit` | Optional confusion cluster across entries |
| `audio_key` | `^[a-z0-9_/-]+$` | `sent_bing_5175_01_001` | Matches `sentence_id` or `drill_id` by default |

---

## 3. The `trad_form` Etymology Branch Rule

Chinese character simplification merged several unrelated ancient characters into a single simplified glyph. Conflating their etymologies is factually wrong and hurts student comprehension.

### Mandatory Invariants
1. Every `Entry` has `etymology_branches[]` with at least 1 branch.
2. Each `EtymologyBranch` is uniquely owned by one orthodox `trad_form` (e.g., for `char: "发"`, branch 1 has `trad_form: "發"`, `seal_glyph_key: "U+767C"`; branch 2 has `trad_form: "髮"`, `seal_glyph_key: "U+9AEE"`).
3. Every `Sense` MUST specify both `branch_id` and `trad_form`, and `sense.trad_form` MUST equal the referenced branch's `trad_form`.
4. `seal_glyph_key` ALWAYS points to the `trad_form` entry in `glyphs_seal.json`, never the merged simplified form.
5. Each branch owns its own `sense_graph: { nodes[], edges[] }`:
   - `node.tier = 0` is the etymological root (`本义`, `node_type: "root"`).
   - `node.tier = 1, 2, ...` represent derivation depth so both Web SVG and Android Compose Canvas can compute deterministic top-down or left-right layered layouts without force-directed jitter.
   - `node.sense_id` may be `null` if the archaic root (e.g., an ancient ritual implement) is explained for memory but not directly tested as an exam sense.

---

## 4. `context_pinyin` vs `tts_text` Mainland Pronunciation Contract

Classical Chinese texts contain numerous polyphones (多音字), phonetic loans (通假字), and archaic TongBian readings that default OS TTS engines frequently mispronounce.

### Example: `学而时习之，不亦说乎？`
```json
{
  "text": "学而时习之，不亦说乎？",
  "target_span": [8, 9],
  "context_pinyin": [
    { "index": 8, "char": "说", "pinyin": "yuè", "note": "通“悦”，愉快" }
  ],
  "tts_text": "学而时习之，不亦悦乎？",
  "audio_key": "sent_shuo_8bf4_03_001"
}
```

### Strict Rules for Clients & Pipeline
1. **Visual Display (`text`)**: Always render `sentence.text` verbatim. NEVER render `tts_text` on screen.
2. **Unicode Code-Point Indexing**: `target_span: [start, end)` (half-open), `highlight_span: [start, end)`, `annotation.span: [start, end)`, and `context_pinyin[].index` are **0-based Unicode code-point indices** (not UTF-16 code units!).
   - **Web (JS/TS)**: Convert `const chars = Array.from(text)` before slicing/indexing so CJK Extension B/C/D surrogate pairs never shift offsets.
   - **Android (Kotlin)**: Iterate via `text.codePoints()` or convert codepoint offsets to UTF-16 indices using `Character.offsetByCodePoints(text, 0, cpIndex)` before applying `AnnotatedString` `SpanStyle`.
3. **Selective Ruby (`context_pinyin`)**: Only annotate target polyphones, tongjiazi, archaic readings, and rare characters—do NOT ruby-annotate every common character in a sentence. Clients verify `chars[item.index] === item.char` before attaching `<ruby>` / Compose ruby overlay.
4. **Spoken Speech (`tts_text`)**: Pass `tts_text` verbatim to system TTS. Pipeline authors replace mispronounced characters with unambiguous modern Putonghua homophones (e.g., `说` → `悦`, `可汗` → `克寒`, `暴` → `曝` when meaning 晒, `女` → `汝` when tongjia).

---

## 5. Canonical `grammar_tags` Taxonomy

`grammar_tags[]` uses snake_case identifiers from this standard taxonomy:
- **Lexical**: `tongjia` (通假字), `gujin_yiyi` (古今异义), `pianyi_fuci` (偏义复词)
- **Word-Class Flexibility (词类活用)**: `cilei_huoyong`, `ming_zuo_dong` (名词作动词), `ming_zuo_zhuang` (名词作状语), `xing_zuo_dong` (形容词作动词), `xing_zuo_ming` (形容词作名词), `dong_zuo_ming` (动词作名词), `shidong` (使动), `yidong` (意动), `weidong` (为动)
- **Special Syntax (特殊句式)**: `panduanju` (判断句), `beidongju` (被动句), `shenglueju` (省略句), `daozhuangju` (倒装句), `binyu_qianzhi` (宾语前置), `dingyu_houzhi` (定语后置), `zhuangyu_houzhi` (状语后置), `zhuwei_daozhuang` (主谓倒装), `guding_jushi` (固定句式)
- **Xuci**: `xuci_usage` or `xuci_<pinyin>` (e.g. `xuci_zhi`, `xuci_er`, `xuci_yi`, `xuci_yu`)

---

## 6. SHA-256 Verification Contract

- Digests in `registry.json` (`manifest_sha256`) and `manifest.json` (`shards[].sha256`) are lowercase 64-character hex SHA-256 hashes computed over the **exact raw UTF-8 file bytes** (LF line endings, no BOM).
- Before JSON parsing any downloaded file, clients MUST hash the raw `ArrayBuffer` (Web: `crypto.subtle.digest('SHA-256', buf)`) or `ByteArray` (Android: `MessageDigest.getInstance("SHA-256")`) and compare case-insensitively.
- On mismatch: abort the pack installation/update, discard temp files, keep the existing database untouched, and report a checksum error to the user.

---

## 7. Cross-Platform Backup Contract (`sinodrill-backup-v1.json`)

Schema: `public/schema/backup_v1.schema.json`.

### Export Guarantees
- File name suggestion: `sinodrill-backup-v1-YYYYMMDD-HHMMSS.json`.
- `fsrs_config_version` MUST equal `"fsrs-6-v1"`.
- Timestamps (`exported_at`, `due`, `last_review`, `due_before`, `reviewed_at`, `created_at`, `installed_at`) MUST be UTC ISO-8601 strings ending in `Z` (e.g., `2026-12-08T15:30:00.000Z`).
- `sense_states[].recent_sentence_ids` stores at most 10 most-recent-first `sentence_id`s.

### Import Rules (Web ↔ Android Parity)
Clients MUST offer two import modes:
1. **Replace All (完全覆盖)**: Validate JSON against `schema_version === 1` and `fsrs_config_version === "fsrs-6-v1"`, then atomically replace `settings`, `sense_states`, `drill_states`, `review_logs`, and `bookmarks`.
2. **Smart Merge (智能合并, default)**:
   - `sense_states` / `drill_states`: For each `sense_id` / `drill_id`, keep the record with the later `last_review` timestamp (tie-break: higher `reps`). Merge `recent_sentence_ids` by taking the winning record's list first and appending unique items from the other up to length 10.
   - `review_logs`: Deduplicate by `log_id` (union).
   - `bookmarks`: Deduplicate by `(target_type, target_id)`, keeping the newer `created_at`.
   - `settings`: Prompt user whether to overwrite local settings (default: keep local device theme/TTS rate, optionally adopt `activeWordbookId` if installed).
3. **Orphan Preservation**: If the backup contains `sense_states` for a textbook pack not yet downloaded on the target device, **store them anyway** without failing foreign-key constraints. Once the user downloads that textbook pack, their progress activates immediately.
4. **Missing Pack Prompt**: Compare `backup.installed_packs` with locally installed packs; if textbook packs are missing locally, show a non-blocking banner offering one-tap download from the Pack Manager.

---

## 8. v1.2 Additive Contract (`extra-exam-v1`, Punctuation & Dictation)

All v1.2 additions are **strictly backwards-compatible** with `schema_version: 1`. Existing v1.0/v1.1 packs and backups remain 100% valid without migration.

### 8.1 Bundled Exam Drills Pack (`extra-exam-v1`)
- **Pack ID**: `extra-exam-v1` (`pack_type: "extra"`, `bundled: true`, ~500–600 KB; pre-bundled inside both Web PWA and Android APK alongside `core-exam-v1` for instant offline availability, while still supporting OTA incremental updates from EdgeOne/R2 CDN via `registry.json`).
- **Dependencies**: `["core-exam-v1"]`.
- **New Shard Kinds** (added to `manifest.schema.json` `ShardDescriptor.kind` enum, with optional `punctuation_drills` and `dictation_drills` integer counters in `manifest.counts` and `registry.counts_preview`):

| Runtime File Path | JSON Schema | Purpose |
| :--- | :--- | :--- |
| `public/packs/extra-exam-v1/punctuation_drills.json` | `public/schema/punctuation_drills.schema.json` | Classical punctuation drills (`d_punct_*`) for 自由插 `/` & 新高考 A–H 涂卡 |
| `public/packs/extra-exam-v1/dictation_drills.json` | `public/schema/dictation_drills.schema.json` | Contextual dictation drills (`d_dict_*`) for 必背文言文 (`prose`) & 必背古诗词 (`poetry`) |

- **Stable Drill Identifiers**:
  - Punctuation drills: `^d_punct_[a-z0-9_]+$` (matches `backup_v1` `DrillFsrsState.drill_id: ^d_[a-z0-9_]+$` natively).
  - Dictation drills: `^d_dict_[a-z0-9_]+$` (matches `backup_v1` `DrillFsrsState.drill_id: ^d_[a-z0-9_]+$` natively).

### 8.2 Exact `break_indices` Convention (`punctuation_drills.json`)
- `raw_text` contains pure unpunctuated simplified classical Chinese (no punctuation marks or whitespace).
- All indices (`break_indices[]`, `acceptable_extra_breaks[]`, `candidate_slots[]`, `clue_spans[].span`, `context_pinyin[].index`) use **0-based Unicode code-point positions** (`Array.from(raw_text)` on Web; `Character.offsetByCodePoints` on Android).
- **Half-Open Prefix Rule**: A break index `k` (`1 <= k <= codePointLength(raw_text) - 1`) places a `/` boundary **immediately after the `k`-character prefix** `raw_text[:k]` — equivalently, **between `raw_text[k - 1]` and `raw_text[k]`**:
  ```text
  rendered = raw_text[:k] + "/" + raw_text[k:]
  ```
  - Example: `raw_text = "子曰学而时习之不亦说乎"`, `break_indices = [2, 7]` → `"子曰/学而时习之/不亦说乎"`.
- `break_indices` MUST be strictly ascending and unique.
- `acceptable_extra_breaks` (optional, default `[]`) lists valid secondary pause boundaries (disjoint from `break_indices`) that incur zero penalty if selected by the learner.
- `candidate_slots` (optional, default `[]`) lists strictly ascending candidate slot positions (typically 6–8 items mapped to `A`–`H` for 新高考涂卡 mode); when non-empty, `candidate_slots` MUST be a superset of `break_indices`.

### 8.3 `dictation_drills.json` Invariants
- `genre` is `"prose"` (必背文言文) or `"poetry"` (必背古诗词).
- `error_prone_blanks[]` contains 1–6 high-frequency exam trap spans (`[start, end)` half-open Unicode code-point indices into `quote_text`), each with exact `char`, 2–4 unique `distractors` (none equal to `char`), and an orthographic/etymological `tip`.
- `context_pinyin[].index` indexes into `quote_text` (0-based code-point index).

### 8.4 `backup_v1` Additive Fields
- `ReviewLog.exercise_mode` adds `"punctuation_drill"` and `"dictation_drill"`.
- `UserSettings.examGoal` is an optional object (or `null`):
  ```json
  {
    "enabled": true,
    "examType": "gaokao",
    "label": "2027 高考",
    "targetDate": "2027-06-07"
  }
  ```
  `targetDate` is formatted as `YYYY-MM-DD` and evaluated against the Asia/Shanghai (`UTC+08:00`) calendar date. Pre-v1.2 backups omitting `examGoal` remain 100% schema-valid.
- **Passage Vocabulary Bookmarks**: Reuses existing `backup_v1.schema.json` `bookmarks[]` (`target_type: "entry" | "sense" | "sentence" | "drill" | "passage"`), requiring zero breaking schema changes; optional `note` stores source passage context if desired.

---

## 9. v1.3.0 Contract Additions (`extra-exam-v2`, Daily FSRS, Badges & Legal)

- **New On-Demand Pack (`extra-exam-v2`)**: `pack_type: "extra"`, `bundled: false`, `min_app_version: "1.3.0"`, containing:
  - `translation_drills.json` (`kind: "translation_drills"`, validated by `public/schema/translation_drills.schema.json`, 250 drills: 150 TongBian 11-vol textbook + 100 MIT `NiuTrans` classical prose)
  - `culture_drills.json` (`kind: "culture_drills"`, validated by `public/schema/culture_drills.schema.json`, 250 drills/cards across 6 categories: `official`, `etiquette`, `exam`, `calendar`, `geography`, `kinship`; 90 junior / 160 senior; ~65% `concept_choice` + ~35% `error_spot`)
- **Daily FSRS-6 Config (`public/schema/fsrs_config.json`)**: Upgraded to `fsrs_config_version: "fsrs-6-v2-daily"` (`enable_short_term: false`, empty minute steps, `min_interval_days: 1`, `session_requeue_on_again: true`, `study_learn_initial_card`). `backup_v1.schema.json` accepts both `"fsrs-6-v1"` and `"fsrs-6-v2-daily"` seamlessly.
- **Deterministic Badges Config (`public/schema/badges_config.json`)**: Canonical definition of 14 offline learning badges shared identically by Web and Android.
- **Offline Privacy Policy (`public/legal/privacy_policy.json` & `docs/PRIVACY_POLICY.md`)**: Single source of truth bundled into both Web and Android so privacy policy viewing requires zero network access.
- **Copywriting Style Guide (`docs/COPYWRITING_STYLE_GUIDE.md`)**: Mandatory anti-jargon & anti-AI-slop rules enforced across all user-facing strings on both platforms.
