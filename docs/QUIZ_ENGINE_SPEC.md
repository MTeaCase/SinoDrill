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
