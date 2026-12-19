# SinoDrill Quiz Engine & FSRS-6 Specification

Both `web/` and `android/` MUST implement these exact deterministic algorithms so study sessions, distractor quality, comparison pairs, FSRS scheduling, and TTS behavior feel identical across platforms.

---

## 1. FSRS-6 Pinned Configuration

Load parameters directly from `public/schema/fsrs_config.json` (`fsrs_config_version: "fsrs-6-v1"`):
- `algorithm`: `"FSRS-6"`
- `request_retention`: `0.90`
- `maximum_interval`: `365` (days)
- `enable_short_term`: `true` (learning steps `[1m, 10m]`, relearning `[10m]`)
- `enable_fuzz`: `false` by default (deterministic parity for testing; UI may expose an opt-in "复习间隔微调" toggle persisted in `settings.enableFuzz`)
- `w` (21 weights): `[0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666, 0.796, 1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542]`
- **Ratings**: `Again = 1`, `Hard = 2`, `Good = 3`, `Easy = 4`
- **Mastery Criterion**: `state == "Review" && stability >= 7.0` (used for wordbook progress rings and mastery stats)

---

## 2. Daily Session Queue Builder

Given `activeWordbook`, `now` (UTC), `settings.dailyNewLimit` (default 15), and `settings.dailyReviewLimit` (default 80):

1. **Collect Wordbook Scope**:
   - All `sense_id`s belonging to `activeWordbook.entry_ids` (ordered by `entry_ids` order, then `sense` array order).
   - All `drill_id`s in `activeWordbook.drill_ids`.
2. **Partition Due Items** (counting today's already-completed new/review logs from `review_logs` since local 04:00 AM rollover):
   - **Bucket A (Intraday Learning / Relearning)**: `state IN ("Learning", "Relearning") && due <= now` — always prioritized first, exempt from `dailyReviewLimit`.
   - **Bucket B (Due Review)**: `state == "Review" && due <= now` — sorted by `due ASC` (most overdue first), capped at `remainingReviewBudget`.
   - **Bucket C (New)**: `state == "New"` (or no state record yet) — ordered by `activeWordbook.entry_ids` / `drill_ids`, capped at `remainingNewBudget`.
3. **Interleaving Rule**:
   - Serve Bucket A immediately whenever a short-term card becomes due (`due <= now`).
   - Interleave Bucket B and Bucket C at a `3:1` ratio (3 reviews, then 1 new card) while both are non-empty.
   - Avoid placing two senses of the **same `entry_id`** back-to-back in the queue when other candidates exist.

---

## 3. Three Exercise Modes

### Mode Selection During Mixed Session
- If the queued item is a `drill_id` → **Mode 3 (`grammar_drill`)**.
- If the queued item is a `sense_id`:
  - `reps == 0` (New) or `state == "Relearning"` → **Mode 1 (`context_choice`)**.
  - `reps >= 1` AND the parent `entry` is eligible for comparison (≥ 2 senses and ≥ 2 usable sentences across those senses) → **Mode 2 (`same_char_compare`)** with 35% probability (deterministic hash `(sense_id + reps) % 100 < 35`), otherwise **Mode 1 (`context_choice`)**.
  - Users can also launch any mode directly in Dedicated Practice.

---

### Mode 1: Context 4-Choice (`context_choice`)

#### Step 1A: Sentence Rotation Algorithm
Given target `sense_id`, its `recent_sentence_ids[]` (most-recent-first), and `reps`:
1. Fetch all `sentences` where `sentence.sense_id == sense_id`.
2. Partition into `preferred` (matching `activeWordbook` volume/stage if any) and `others`; use `preferred` if non-empty, else all.
3. **Anti-repetition filter**:
   - Let `excludeCount = min(recent_sentence_ids.length, candidates.length - 1)`.
   - Exclude the first `excludeCount` IDs of `recent_sentence_ids` from `candidates`.
4. **Exposure preference**:
   - If `reps == 0`: sort remaining candidates by `(verified DESC, source.is_textbook DESC, sentence_id ASC)` and pick index 0 (first exposure always prefers an authoritative textbook sentence).
   - If `reps >= 1`: prioritize `source.is_textbook == false` (extra-curricular transfer) if the immediately previous sentence (`recent_sentence_ids[0]`) was a textbook sentence, else rotate oldest-seen / unseen first.
5. After the user answers, update `recent_sentence_ids = [chosen.sentence_id, ...old.filter(id != chosen.sentence_id)].slice(0, 10)`.

#### Step 1B: 4-Choice Distractor Priority Ladder
Select **3 distinct distractor glosses** (`gloss` strings trimmed and normalized; no string equal to `targetSense.gloss` and no duplicate strings among the 3):
1. **Priority 1 — Same-Entry Senses**: Other senses of `targetSense.entry_id` (`sense_id != targetSense.sense_id`). Rank by:
   - Same `branch_id` and same `pos` first,
   - Same `branch_id` different `pos`,
   - Different `branch_id` of the same simplified character (high exam trap value, e.g., `發` vs `髮`).
2. **Priority 2 — Same `conflict_group`**: If `targetSense.conflict_group != null` and fewer than 3 distractors found, pull senses from other entries sharing `conflict_group`.
3. **Priority 3 — `extra_distractors[]`**: Pull curated distractors from `targetSense.extra_distractors` (typically modern Chinese false friends / 古今异义 traps).
4. **Priority 4 — Wordbook Fallback**: If still `< 3`, pull senses from the active wordbook matching `targetSense.pos`, then any sense in the local DB.
5. Combine `[correctChoice, ...3 distractors]` and shuffle uniformly into slots `A, B, C, D`.

---

### Mode 2: Same-Char Different-Sentence Comparison (`same_char_compare` / 同字异句辨析)

Dynamically synthesized at runtime from `entries` + `sentences` (zero pre-baked static pairs required).

#### Variant Selection
- **Exam 4-Choice Variant (Default when eligible)**: Eligible if target `sense_id` has ≥ 2 distinct sentences AND `entry_id` has ≥ 3 sentences belonging to **other** `sense_id`s.
  - **Stem**: Show Sentence S0 (target `sense_id`, prefer `source.is_textbook == true`) with `target_span` highlighted. Prompt: `下列各句中，加点词“${entry.char}”的意义和用法与例句相同的一项是：`
  - **Correct Choice**: Sentence S1 from the **same `sense_id`** (`S1.sentence_id != S0.sentence_id`). **Prefer `S1.source.is_textbook == false`** (课内外迁移) when available; otherwise another distinct textbook sentence.
  - **3 Distractor Choices**: 3 sentences from **different `sense_id`s** of the same `entry_id`, maximizing distinct `sense_id` diversity (at most 1 per other sense until all other senses are used), preferring `is_textbook == false` for 1–2 choices to mirror real Zhongkao/Gaokao items.
- **Binary Same/Different Variant (Fallback when fewer sentences exist)**: Eligible whenever `entry_id` has ≥ 2 senses with ≥ 1 sentence each, OR target `sense_id` has ≥ 2 sentences.
  - Decide `expectSame = ((hash(sense_id, reps) & 1) == 0)` (forced `false` if target `sense_id` only has 1 sentence; forced `true` if `entry_id` only has 1 sense).
  - If `expectSame == true`: pick 2 distinct sentences for `targetSense.sense_id`, preferring **1 `is_textbook: true` + 1 `is_textbook: false`**.
  - If `expectSame == false`: pick Sentence A from `targetSense.sense_id` (`is_textbook: true` preferred) and Sentence B from a different `sense_id` of the same `entry_id` (`is_textbook: false` preferred).
  - Prompt: `判断下列两句中加点词“${entry.char}”的意义和用法是否相同：` with 2 buttons (`意义和用法相同` / `意义和用法不同`).
  - Post-answer card reveals both sentences' glosses, translations, and highlights both nodes on the branch `sense_graph`.

---

### Mode 3: Xuci & Special Syntax Drills (`grammar_drill`)

- Load `GrammarDrill` by `drill_id` from `grammar_drills.json`.
- Render `prompt_sentence` with `highlight_span` highlighted, `source_work` citation (`《${source_work}》`), and `question`.
- Shuffle the 4 `choices[]` for display (re-labeling visible badges `A/B/C/D` while preserving `choice.is_correct` check).
- Post-answer card shows `explanation`, `grammar_type` / `sub_type` badge, optional dictionary link via `entry_id`, and TTS button (`tts_text`).

---

## 4. Automatic Response → FSRS-6 Rating Mapping

Compute the initial suggested FSRS rating deterministically when the user submits an answer:

| Condition | Auto Rating | FSRS Value |
| :--- | :--- | :--- |
| `!is_correct` | `Again` | `1` |
| `is_correct && used_hint` | `Hard` | `2` |
| `is_correct && !used_hint && response_ms > 12000` | `Hard` | `2` |
| `is_correct && !used_hint && response_ms <= 3500` | `Easy` | `4` |
| `is_correct && !used_hint && 3500 < response_ms <= 12000` | `Good` | `3` |

### Post-Answer Manual Override & Commit Flow
1. Measure `response_ms` from card render completion until option tap (pause timer when app/tab is backgrounded; cap at `60000` ms).
2. Immediately highlight the auto-selected rating chip (`重来 / 困难 / 良好 / 简单`) alongside its previewed next interval from FSRS-6 (e.g., `10分钟`, `1天`, `4天`, `9天`).
3. Allow the user to tap any of the 4 chips to override before tapping **"下一题"**.
4. Commit the finalized FSRS-6 card update + `ReviewLog` atomically when advancing (or immediately on answer with undo/re-rate before advancing so closing the app mid-review never loses the answer).

---

## 5. TTS & Audio Playback Priority Pipeline

Every sentence card, grammar drill, and passage paragraph exposes a speaker button obeying this strict 3-tier fallback:

1. **Tier 1 — Local Installed Audio Pack**:
   - Check if an installed `pack_type == "audio"` pack contains `audio_key`.
   - If found, play local decoded Opus/MP3 asset directly (Web: `Audio` / Cache Storage Blob URL; Android: `MediaPlayer` / `ExoPlayer` local file). Respect `settings.ttsRate` if user adjusted speed.
2. **Tier 2 — System TTS with `tts_text`**:
   - Speak **`tts_text`** (NEVER display `text`), language `zh-CN`, rate `settings.ttsRate` (default **`0.88`** for clear classical phrasing), pitch `1.0`.
   - Cancel any currently speaking utterance before starting a new one.
   - Web: select `speechSynthesis.getVoices()` preferring `lang === 'zh-CN'` (preferring local/non-network voices when offline).
   - Android: `TextToSpeech` initialized with `Locale.SIMPLIFIED_CHINESE`, `setSpeechRate(settings.ttsRate)`, `QUEUE_FLUSH`.
3. **Tier 3 — Visual Pinyin Fallback**:
   - Triggered if Tier 1 is absent AND Tier 2 has no `zh-CN` voice, is muted/unsupported, or errors.
   - Automatically expand all `context_pinyin` ruby annotations on the active sentence and show a gentle non-blocking notice (`当前设备未安装中文语音包，已展开重点注音`).

---

## 6. v1.2 Exam Exercise Modes, Mistake Notebook & Bookmarks

All v1.2 rules below are locked by cross-platform golden vectors in `public/schema/parity_test_vectors.json` (`v1_2_vectors`). Both Web (Vitest) and Android (JUnit) MUST pass 100% of `v1_2_vectors`.

### 6.1 Mode 4: Classical Punctuation (`punctuation_drill` / 文言断句)

Loaded from `extra-exam-v1/punctuation_drills.json` (`drill_id: d_punct_*`), scheduled via `drill_states` (`FSRS-6`).

#### Two Interaction Sub-Modes
1. **Free-Slash Mode (`自由插 /`, default)**: Render `raw_text` as tappable character cells with interactive inter-character slots `1 .. codePointLength(raw_text) - 1`. Tapping the gap between `chars[k - 1]` and `chars[k]` toggles index `k` in `user_breaks`.
2. **Gaokao Slot Mode (`新高考 A–H 涂卡`)**: Available whenever `candidate_slots.length > 0`. Display labeled badges (`A, B, C, ...`) at each slot in `candidate_slots`, prompting the learner to select `break_indices.length` breaks (typically 3). Selected slot letters map directly back to their underlying `candidate_slots` integer indices before grading.

#### Hint & Grading Rules
- **Hint**: Tapping "思路提示" sets `used_hint = true` and highlights `clue_spans[]` (`label` + `explanation`, e.g., `曰`, `者`, `也`, `夫`, `盖`, parallel clauses) inline on `raw_text`.
- **Set-Based Grading** (`required = Set(break_indices)`, `acceptable = Set(acceptable_extra_breaks)`, `selected = Set(user_breaks)`):
  - `missed_breaks = [k in break_indices | k not in selected]`
  - `accepted_extra_breaks = [k in selected | k in acceptable && k not in required]` (zero penalty)
  - `wrong_breaks = [k in selected | k not in required && k not in acceptable]`
  - `error_count = missed_breaks.length + wrong_breaks.length`
  - `is_correct = (error_count == 0)`
- **FSRS-6 Auto-Rating Mapping**:

| Condition | `is_correct` | Auto Rating |
| :--- | :--- | :--- |
| `error_count == 0 && !used_hint && elapsed_ms <= 8000` | `true` | `Easy (4)` |
| `error_count == 0 && !used_hint && elapsed_ms > 8000` | `true` | `Good (3)` |
| `error_count == 0 && used_hint` | `true` | `Hard (2)` |
| `error_count == 1 && required.size >= 3 && !used_hint` | `false` | `Hard (2)` |
| Otherwise (`error_count >= 2`, or `error_count == 1 && (required.size < 3 || used_hint)`) | `false` | `Again (1)` |

- **Post-Answer Card**: Render canonical `punctuated_text`, diff-colored `/` markers (green = matched, amber = accepted extra, red = wrong, dashed outline = missed), all `clue_spans[]`, `translation`, `source`, and TTS (`tts_text`).

---

### 6.2 Mode 5: Dual-Mode Contextual Dictation (`dictation_drill` / 名篇名句默写)

Loaded from `extra-exam-v1/dictation_drills.json` (`drill_id: d_dict_*`, `genre: "prose" | "poetry"`), scheduled via `drill_states` (`FSRS-6`). Always display `scenario_prompt` and `source` (`《work》`).

#### Sub-Mode 5A: Error-Prone Blank Tile Selection (`易错字挖空点选`, mobile-friendly default)
- Render `quote_text` with every `error_prone_blanks[]` span replaced by a numbered blank slot.
- For the active blank, present shuffled option tiles `[blank.char, ...blank.distractors]`.
- **Hint**: Tapping "提示" sets `used_hint = true` and reveals the active blank's `tip` (or pinyin from `context_pinyin`).
- **Grading & FSRS-6 Mapping** (`total_blanks = error_prone_blanks.length`, `wrong_blank_count` = blanks whose final submitted char != `blank.char`):
  - `is_correct = (wrong_blank_count == 0)`

| Condition | `is_correct` | Auto Rating |
| :--- | :--- | :--- |
| `wrong_blank_count == 0 && !used_hint && elapsed_ms <= 6000` | `true` | `Easy (4)` |
| `wrong_blank_count == 0 && !used_hint && elapsed_ms > 6000` | `true` | `Good (3)` |
| `wrong_blank_count == 0 && used_hint` | `true` | `Hard (2)` |
| `wrong_blank_count == 1 && total_blanks >= 3 && !used_hint` | `false` | `Hard (2)` |
| Otherwise | `false` | `Again (1)` |

#### Sub-Mode 5B: Full-Sentence Keyboard Blind Write Diff (`全句键盘盲写 Diff`)
- Hide `quote_text`; show `scenario_prompt` and a text input field.
- **Hint**: Tapping "首字/易错字提示" sets `used_hint = true` and reveals the first character of each clause (or `error_prone_blanks[].tip`).
- **Normalization (`normalizeForDictation`)**:
  - Strip all whitespace (`\s`, `\u3000`) and all Chinese/ASCII punctuation (`，。！？、；：“”‘’（）《》〈〉【】—…·,.!?;:"'()[]<>-_/\~～`).
  - Maintain a mapping `orig_index[k]` from each normalized Unicode code point back to its 0-based code-point index in `quote_text`.
- **Character-Level Diff**:
  - Compute exact LCS / Levenshtein alignment on Unicode code points between `E = Array.from(normalizeForDictation(quote_text))` and `A = Array.from(normalizeForDictation(user_input))`.
  - Collapse adjacent 1-to-1 `delete(e)` + `insert(a)` into `substitute { expected: e, actual: a, quote_index }`; emit remaining `delete { expected: e, quote_index }` and `insert { actual: a }`.
  - `edit_distance = count(substitute) + count(delete) + count(insert)`.
  - For each `blank` in `error_prone_blanks`, if any normalized code point inside `blank.span` (`[start, end)`) is not aligned as `equal`, include `blank.char` in `missed_error_prone_blanks[]`.
- **Grading & FSRS-6 Mapping**:
  - `is_correct = (edit_distance == 0)`

| Condition | `is_correct` | Auto Rating |
| :--- | :--- | :--- |
| `edit_distance == 0 && !used_hint && elapsed_ms <= 15000` | `true` | `Easy (4)` |
| `edit_distance == 0 && !used_hint && elapsed_ms > 15000` | `true` | `Good (3)` |
| `edit_distance == 0 && used_hint` | `true` | `Hard (2)` |
| `edit_distance == 1 && missed_error_prone_blanks.length == 0 && !used_hint` | `false` | `Hard (2)` |
| Otherwise (`edit_distance >= 2`, or `missed_error_prone_blanks.length >= 1`, or `used_hint && edit_distance >= 1`) | `false` | `Again (1)` |

- **Post-Answer Card**: Render visual char-by-char diff, explicitly flag any `missed_error_prone_blanks` with their `tip`, show `translation`, `context_pinyin`, and TTS (`tts_text`).

---

### 6.3 Unified Mistake Notebook & Retest Queue

Covers all 5 `exercise_mode` types (`context_choice`, `same_char_compare`, `grammar_drill`, `punctuation_drill`, `dictation_drill`) across `sense_states` and `drill_states`.

#### Deterministic Active-Mistake Filter
Given a target's FSRS state (`lapses`) and its chronological `review_logs` (`reviewed_at ASC`, tie-break `log_id ASC`), let `latest` be the most recent log (or `null`):
1. If `latest == null`: `active = (lapses > 0)` (status `"active"` if true, else `"none"`).
2. If `latest.is_correct == false`: `active = true`, `status = "active"`.
3. If `latest.is_correct == true && latest.rating >= 3` (`Good` or `Easy`): `active = false`; `status = "resolved"` if `(lapses > 0 || any(log.is_correct == false))`, else `"none"`.
4. If `latest.is_correct == true && latest.rating <= 2` (`Again` or `Hard`, e.g., answered with hint): `active = true` (`status = "active"`) if there is an unresolved prior mistake (`lapses > 0` with no subsequent `is_correct && rating >= 3`, OR an earlier `is_correct == false` after the last `is_correct && rating >= 3`); else `active = false`, `status = "none"`.

- **Retest Queue ("一键重练错题")**: Builds a focused study queue from all `active` items (filterable by mode: 实词 / 虚词语法 / 断句 / 默写, sorted by `lapses DESC, latest.reviewed_at DESC`). Completing an item with `Good (3)` or `Easy (4)` commits a normal FSRS-6 review and automatically transitions it from `active` to `resolved`.

---

### 6.4 Passage Vocabulary Bookmarks & Exam Countdown

- **Passage Vocabulary Bookmarks**: Inside the TongBian Passage Reader, tapping any clickable annotation opens its sense/entry drawer with a 1-tap **"收藏生词"** toggle persisted to `bookmarks` (`target_type: "sense"` or `"entry"`, optional `note` recording `《passage.title》`). Bookmarked senses/entries can be browsed, filtered, or launched into a dedicated drill session.
- **Exam Countdown (UTC+8)**: Given `settings.examGoal.targetDate` (`YYYY-MM-DD`) and current UTC timestamp `nowUtcIso`:
  1. Convert `nowUtcIso` to `Asia/Shanghai` (`UTC+08:00`) local calendar date `todayCst` (`YYYY-MM-DD`).
  2. Compute `rawDays = calendarDays(targetDate) - calendarDays(todayCst)`.
  3. Clamp `daysRemaining = max(0, rawDays)`.
  4. Resolve status: `rawDays > 0` → `"upcoming"`; `rawDays == 0` → `"today"`; `rawDays < 0` → `"passed"` (display label `"已开考/已结束"`).

---

## 7. v1.2.1 UX Polish, Anti-Spoiler & Cross-Platform Parity Rules

All rules in this section apply **identically** to Web (`web/`) and Android (`android/`) and are verified via `public/schema/parity_test_vectors.json#v1_2_1_ux_vectors`.

### 7.1 Queue Filtering Before Quota Truncation & Grammar Fallback
- `buildDailySessionQueue(..., modeFilter)` **MUST filter candidate items by `modeFilter` BEFORE slicing by `remainingReviewBudget` and `remainingNewBudget`**.
  - Specifically, when `modeFilter == "grammar_drill"`, skip `wordbook.entry_ids` senses completely so `dailyNewLimit` (e.g. 15) is spent exclusively on eligible `drill_ids`.
  - When `modeFilter == "same_char_compare"`, filter to `compareEligible` senses before applying the daily quota slice.
- **Empty-Grammar Wordbook Fallback**: If the user launches `grammar_drill` while the active wordbook has `drill_ids.length == 0` (e.g. a pure shici wordbook), the client MUST automatically resolve the first installed wordbook whose `drill_ids.length > 0` (preferring the matching stage `senior`/`junior`) and display a subtle top pill notice (`已自动切换至虚词与语法专项库`), instead of showing a misleading "本轮学习完成 (0 题)".

### 7.2 One-Tap FSRS Advance Flow
- After submitting an objective answer (`context_choice`, `same_char_compare`, `grammar_drill`, `punctuation_drill`, `dictation_drill`), immediately compute and pre-select the auto-mapped FSRS rating (`Again` / `Hard` / `Good` / `Easy`).
- The primary footer CTA MUST immediately become **「下一题」** (Web also binds `Enter` / `Space`). Clicking it commits the currently selected rating and advances in **1 tap**.
- The 4-option FSRS override bar renders as a compact single-row selector (pre-highlighting the recommended rating + next interval) so users can optionally tap to override before advancing, without forcing a 2-step workflow or occluding the explanation panel.

### 7.3 Anti-Spoiler Progressive Hint Protocol
- **Mode 1 (`context_choice`) — 「字源线索」**:
  - **NEVER** reveal `sense.mnemonic_tip` before submission (it often states the modern gloss verbatim). Move `sense.mnemonic_tip` exclusively to the post-answer explanation block.
  - Pre-answer hint MUST draw from non-spoiler cues in order: (1) radical / structural IDS description (`entry.radical`, formatted `entry.ids`) + textbook source work (`sentence.source.work`), (2) `entry.shuowen_raw` excerpt ONLY after masking any substring matching the correct `sense.gloss` or `choice` labels.
- **Mode 4 (`punctuation_drill`) — Progressive 「思路提示」**:
  - Each tap reveals **1** unrevealed item from `clue_spans` (`提示 1/N`, `提示 2/N`, ...).
  - Revealing only the 1st clue is a gentle nudge (`hint_penalty = false` if `clue_spans.length >= 2`); revealing `>= 2` clues (or all clues when `clue_spans.length == 1`) sets `used_hint = true` (capping max rating to `Hard (2)`).
- **Mode 5B (`dictation_drill` blind write) — Non-Spoiler 「句首/字数提示」**:
  - Pre-answer hint MUST reveal only the first character of each clause plus blank character slots (`出 _ _ _ _ ， _ _ _ _ _`) and optional structural/radical note — **NEVER** leak the exact answer characters from `error_prone_blanks[].char`.

### 7.4 Mode Guardrails, Pinyin Toggle & Post-Answer Contrast
- **「太简单 · 斩」 Guardrail**: Display ONLY during standard wordbook vocabulary/grammar sessions (`context_choice`, `same_char_compare`, `grammar_drill`) when NOT in mistake-retest mode. **HIDE** in `mistakes`, `punctuation_drill`, and `dictation_drill`.
- **Context-Aware Pinyin Toggle**: When `context_pinyin.length == 0` for the current prompt, hide the toggle or disable it with caption `无生僻注音`; never leave an interactive button that produces no visible change. Standardize active/inactive labels to **「隐藏注音 / 显示注音」** across all 5 modes (using proper ruby layout `<RubySentence />` on Web and `RubySentence` on Android).
- **Retain Unselected Distractors**: After submitting `context_choice` or `grammar_drill`, keep unselected distractors visible in muted/collapsed read-only styling for post-answer comparison rather than deleting them from the DOM/tree.
- **Reset Streak on Mode Switch**: Switching the top mode switcher (`刷词 / 断句 / 默写`) MUST reset `streakCount = 0`.
- **Punctuation Hit Target**: In free-slash (`自由插 /`) mode, widen inter-character hit targets to `>= 26px` on Web (`>= 36dp` on Android) or allow tapping the right half of a character to toggle the `/` immediately following it.

### 7.5 Unified Asia/Shanghai Statistics, Core Denominator & Bookmark Stratification
- **Unified `Asia/Shanghai (UTC+8)` Calendar**: Both the 7-day review activity bar chart and the 04:00 study-day boundary MUST convert `reviewed_at` UTC timestamps to `Asia/Shanghai` (`UTC+08:00`) before bucketing, matching the Exam Countdown timezone. (FSRS-6 internal elapsed-day math remains standard UTC.)
- **Core Curriculum Denominator Isolation**: Stats "已掌握义项" denominator MUST count ONLY senses belonging to curriculum wordbooks (`entry.wordbook_ids.length > 0`, e.g. `core-exam-v1`). Senses from `extra-shuowen-dict-v1` (`wordbook_ids == []`) MUST NEVER inflate the mastery denominator.
- **Bookmark Stratification**: Partition saved vocabulary bookmarks (`target_type in ["entry", "sense"]`) into:
  1. `playableCount`: bookmarks resolving to `>= 1` sense that has `>= 1` sentence (eligible for FSRS 「一键专项重练」). The CTA badge MUST display `playableCount`, NEVER raw total bookmarks.
  2. `referenceOnlyCount`: non-curriculum / sentence-less bookmarks (e.g., Shuowen-only single chars). Display an explicit badge (`仅查阅 · 不入刷题队列` or lightweight flashcard flip self-check) instead of silently dropping them.

### 7.6 Shared Product Terminology, Pack Subtitle, Annotation-Style Translations & IDS Formatting
- **User-Facing Copy (De-Jargonized)**:
  - `Sync Key` → **跨端同步口令**
  - `Fuzz` → **复习时间随机微调**
  - `Hard / Good / Easy / Lapses` → **困难 / 良好 / 简单 / 遗忘次数**
  - `语义演化 DAG（tier 0 → 1）` → **本义 → 引申义演进图谱**
  - `2×2 实时切换` → **外观主题设置** (only in Settings, removed from Packs bottom)
  - Hardcoded `10,075 词` → Read dynamically from `registry.json` `counts_preview.entries` (fallback: `万余词条`)
- **Pack Subtitle Formatter (`formatPackCountsSubtitle`)**: Dynamically join non-zero `counts_preview` fields:
  - `entries > 0` → `"{entries} 词条"`
  - `passages > 0` → `"{passages} 篇精读"`
  - `punctuation_drills > 0` → `"{punctuation_drills} 道断句"`
  - `dictation_drills > 0` → `"{dictation_drills} 道默写"`
  - Joined by `" · "` (plus size label). Never render `"0 词条"` for exam/textbook packs.
- **Annotation-Style Translation Labeling**: Until the 997 legacy textbook-note strings in `core-exam-v1` are rewritten via OTA, any `sentence.translation` matching `/^（[^）]+）/` MUST render its section label as **「课下注释参考」** (stripping the redundant leading `（篇名）` prefix) instead of 「白话译文」.
- **IDS Structural Formatting**: Map Unicode Ideographic Description Characters (`⿰` 左右结构, `⿱` 上下结构, `⿲` 左中右结构, `⿳` 上中下结构, `⿴` 全包围结构, `⿵` 上三包围, `⿶` 下三包围, `⿷` 左三包围, `⿸` 左上包围, `⿹` 右上包围, `⿺` 左下包围, `⿻` 镶嵌结构) to readable Chinese descriptions (e.g. `⿰亻爱` → `左右结构：亻 + 爱`).

---

## 8. v1.3.0 Daily FSRS, Learn→Practice Bridge, Exam Scoping, Translation & Culture Modes, and Learning Badges

All v1.3.0 rules apply **identically** to Web (`web/`) and Android (`android/`) and are pinned in `public/schema/parity_test_vectors.json#v1_3_0_vectors`.

### 8.1 Daily-Granularity FSRS-6 (`fsrs-6-v2-daily`), Same-Session Retry & Rating-Bar Toggle
- **No Intra-Day Minute Steps**: `fsrs_config.json` sets `enable_short_term = false`, `learning_steps_minutes = []`, `relearning_steps_minutes = []`, `min_interval_days = 1`.
  - Every scheduled interval MUST be clamped to `>= 1` day (`due` aligned to at least `+1` calendar day; UI interval previews NEVER display `分钟` or `小时`, rendering `明天复习` for 1 day and `{N} 天后` for `N >= 2`).
- **Same-Session Retry on `Again (1)` (`session_requeue_on_again = true`)**:
  - When a non-retry card is graded `Again (1)` during a session, commit **1** normal FSRS review (setting `due` to tomorrow / `+1 day`) and append a single retry copy (`isRetry = true`) to the tail of the current session queue.
  - Answering the retry card gives immediate reinforcement feedback without writing a duplicate `review_logs` row or altering the already-scheduled tomorrow `due` date. If missed again on retry, re-append until passed once (or user exits).
- **Manual Rating Bar Toggle (`settings.showFsrsRatingBar`, default `false`)**:
  - When `false` (default): submitting an objective answer immediately commits the auto-mapped FSRS rating and displays ONLY the explanation panel + a clean primary **「下一题」** CTA (no 4-button rating override strip).
  - When `true`: renders the compact single-row 4-button override strip (showing day-level previews only) above 「下一题」.

### 8.2 Learn → Practice Next-Day Bridge (`study_learn`)
In the new **「学习」** tab (`文言字词` & `文化常识` cards):
- **「学会了，明天复习」**:
  1. Upsert card state (`sense_states` for a sense or `drill_states` for a `culture_drill`) to `state = "Review"`, `reps = 1`, `stability = 1.0`, `difficulty = 5.0`, `scheduled_days = 1`, `due = nextShanghaiStudyDay0400(now)` (next 04:00 `Asia/Shanghai` boundary after `now`).
  2. Append a `review_logs` row with `exercise_mode = "study_learn"`, `rating = 3`, `is_correct = true`, `state_before = "New"`, `scheduled_days = 1`. Note: `study_learn` logs count toward daily streak & badges, **do NOT distort quiz accuracy %, and do NOT consume today's Practice queue**.
- **「已熟悉，跳过」**: Same upsert with `stability = 7.0`, `scheduled_days = 7`, `due = +7 study days 04:00 CST` (immediately mastered, skips tomorrow's review).
- **Group Finish Optional Warm-Up**: Learning proceeds in groups of **5 items**. After finishing a group, offer an optional **「趁热练 5 题」** quick-check CTA (practice-only reinforcement; does not cancel tomorrow's scheduled review).
- **Next-Day Practice Banner**: On opening the **「练习」** tab, count distinct targets whose latest `study_learn` log occurred in the **previous** `Asia/Shanghai` study day AND whose current state is now due (`due <= now`). When `count > 0`, show the highlight banner: **「昨天新学了 {count} 个内容，今天来巩固一下」**.

### 8.3 Exam Scope Filtering & Comprehensive Mode Mixing
- **Per-Mode Scope Resolution (`ExamScopePref`)**:
  - Applies to `punctuation_drill`, `dictation_drill`, `translation_drill`, `culture_drill`.
  - Resolve effective stage: if `pref.stage == "auto"`, inherit the active wordbook's stage (`"junior"` or `"senior"`); otherwise use `pref.stage` (`"junior"`, `"senior"`, or `"all"`).
  - Filter candidates:
    1. Stage match: if `effectiveStage != "all"`, require `effectiveStage in drill.stage_tags`.
    2. Scope match:
       - `"all"`: accept all stage-matched drills.
       - `"textbook_all"`: require `drill.source.is_textbook == true`.
       - `"extracurricular"`: require `drill.source.is_textbook == false`.
       - Volume (`g7a..hs_opt3`): require `drill.source.textbook_volume == scope`.
       - Culture category (`cat:<category>`): require `drill.category == <category>`.
    3. For `dictation_drill`, additionally apply `pref.genre` (`"all" | "prose" | "poetry"`).
- **Comprehensive Mode Queue Mixing (`mixedSessionModules` & `dailyMixedExamPerMode`)**:
  - `"vocab_core"` uses the standard wordbook daily queue (`dailyNewLimit`, `dailyReviewLimit`).
  - Each additional enabled exam module (`punctuation_drill`, `dictation_drill`, `translation_drill`, `culture_drill`, only if its pack is installed) contributes up to `dailyMixedExamPerMode` (default `3`, range `1–15`, prioritizing due reviews before new drills within its resolved `ExamScopePref`), interleaved smoothly after priority reviews.

### 8.4 Mode 6: Scoring-Point Sentence Translation (`translation_drill` / 句子翻译)
- **Sub-Mode 6A — Interactive Scoring-Point Selection (`采分点选译`, default)**:
  - Render `source_text` with each `scoring_points[i].span` highlighted and numbered.
  - For each point, present 4 deterministically shuffled choices (`correct_translation` + `distractors[3]`).
  - **Anti-Spoiler Hint**: Reveals only the `point_type` label (e.g. `词类活用` / `特殊句式`) of 1 unanswered point; NEVER leaks the translation.
  - **Grading**: Let `total = scoring_points.length`, `wrong = count(selected != correct_translation)`:
    - `wrong == 0 && !used_hint && elapsed_ms <= 25000` → `is_correct = true`, `Easy (4)`
    - `wrong == 0 && !used_hint && elapsed_ms > 25000` → `is_correct = true`, `Good (3)`
    - `wrong == 0 && used_hint` → `is_correct = true`, `Hard (2)`
    - `wrong == 1 && total >= 3 && !used_hint` → `is_correct = false`, `Hard (2)`
    - Otherwise → `is_correct = false`, `Again (1)`
- **Sub-Mode 6B — Full-Sentence Self-Evaluation (`整句自译核对`, advanced)**:
  - Hide `reference_translation`; learner mentally translates or types a full translation, then taps 「核对采分点」.
  - Display `reference_translation` and a checklist of `M = scoring_points.length + 1` items (every scoring point + 「句意通顺」). Let `ratio = checked / M`:
    - `ratio == 1.0 && !used_hint && elapsed_ms <= 30000` → `is_correct = true`, `Easy (4)`
    - `ratio == 1.0 && !used_hint` → `is_correct = true`, `Good (3)`
    - `(ratio == 1.0 && used_hint) || (0.70 <= ratio < 1.0)` → `is_correct = (ratio == 1.0)`, `Hard (2)`
    - `ratio < 0.70` → `is_correct = false`, `Again (1)`
- Hide 「太简单 · 斩」 in `translation_drill`.

### 8.5 Mode 7: Ancient Cultural Knowledge (`culture_drill` / 文化常识)
- Supports `subtype = "concept_choice"` (choose the correct explanation) and `subtype = "error_spot"` (choose the incorrect statement).
- **Anti-Spoiler Hint**: Before submission, reveal only the `category` label and `source.work` citation (NEVER `mnemonic_tip` or `explanation`, which appear only post-answer).
- **Grading**:
  - Correct option selected: `!used_hint && elapsed_ms <= 12000` → `Easy (4)`; `!used_hint` → `Good (3)`; `used_hint` → `Hard (2)`.
  - Wrong option selected → `Again (1)`.
- Post-answer card displays `explanation`, `mnemonic_tip`, and each option's `item_note` for complete comparison. Hide 「太简单 · 斩」 in `culture_drill`.

### 8.6 Deterministic Offline Learning Badges (`public/schema/badges_config.json`)
Compute all 14 badges purely from local state (`Asia/Shanghai` dates for streak):
- `max_streak_days`: longest consecutive `Asia/Shanghai` calendar-day streak across all `review_logs` (including `study_learn`).
- `mastered_core_senses`: count of core curriculum senses (`wordbook_ids.length > 0`) with `state == "Review" && stability >= 7.0`.
- `engaged_passages`: distinct passages marked read or bookmarked (`target_type == "passage"` or passage reading history).
- `resolved_mistakes`: count of items whose unified mistake status (§6.3) is `"resolved"`.
- `mastered_punctuation_drills` / `mastered_dictation_drills` / `mastered_translation_and_culture_drills`: mastered `drill_states` (`state == "Review" && stability >= 7.0`) partitioned by `drill_id` prefix (`d_punct_`, `d_dict_`, `d_trans_` + `d_cult_`).
- A badge is unlocked iff `metricValue >= threshold`; `progress = min(1.0, metricValue / threshold)`.

### 8.7 Pack Subtitle Formatting Update (`extra-exam-v2`)
Extend `formatPackCountsSubtitle` (§7.6) with:
- `translation_drills > 0` → `"{translation_drills} 道翻译"`
- `culture_drills > 0` → `"{culture_drills} 道常识"`
Example for `extra-exam-v2`: `"250 道翻译 · 250 道常识"`.
