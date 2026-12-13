import { describe, expect, it } from 'vitest';
import parityVectors from '@shared/schema/parity_test_vectors.json';
import fsrsConfig from '@shared/schema/fsrs_config.json';
import { sliceByCodePoints } from '@/core/unicode';
import { resolveTheme } from '@/theme/themeResolver';
import {
  createScheduler,
  fromTsFsrsCard,
  isMastered,
  mapResponseToRating,
  toTsFsrsCard,
} from '@/core/fsrs';
import { selectTtsStrategy } from '@/core/tts';
import { exportBackup, importBackup } from '@/core/backup';
import {
  computeBlindWriteDiff,
  gradeBlankTileDictation,
  gradePunctuationDrill,
} from '@/core/examDrills';
import {
  computeExamCountdown,
  evaluateMistakeStatus,
} from '@/core/mistakesAndCountdown';
import { SinoDrillDB } from '@/db/schema';
import type { ColorMode, FsrsStateString, ThemeStyle } from '@/types/contracts';
import { Rating } from 'ts-fsrs';

describe('Cross-Platform Parity Vectors (parity_test_vectors.json)', () => {
  it('passes all unicode_span_cases using Array.from code-point slicing', () => {
    for (const c of parityVectors.unicode_span_cases) {
      const res = sliceByCodePoints(c.text, c.span as [number, number]);
      expect(res.slice, `case ${c.id} slice`).toBe(c.expected_slice);
      if ('expected_prefix' in c && c.expected_prefix !== undefined) {
        expect(res.prefix, `case ${c.id} prefix`).toBe(c.expected_prefix);
      }
      if ('expected_suffix' in c && c.expected_suffix !== undefined) {
        expect(res.suffix, `case ${c.id} suffix`).toBe(c.expected_suffix);
      }
    }
  });

  it('passes all theme_resolution_cases across 2x2 palettes', () => {
    for (const c of parityVectors.theme_resolution_cases) {
      const resolved = resolveTheme(
        c.themeStyle as ThemeStyle,
        c.colorMode as ColorMode,
        c.systemIsDark
      );
      expect(resolved.themeKey).toBe(c.expectedThemeKey);
      expect(resolved.lightStatusBarIcons).toBe(c.expectedLightStatusBarIcons);
    }
  });

  it('passes all rating_mapping_cases deterministically', () => {
    for (const c of parityVectors.rating_mapping_cases) {
      const rating = mapResponseToRating({
        correct: c.correct,
        usedHint: c.usedHint,
        hesitatedOrChanged: c.hesitatedOrChanged,
        elapsedMs: c.elapsedMs,
        markedEasy: c.markedEasy,
      });
      expect(rating).toBe(c.expectedRating);
    }
  });

  it('passes all tts_selection_cases (local_audio -> system_tts -> visual_pinyin_fallback)', () => {
    for (const c of parityVectors.tts_selection_cases) {
      const res = selectTtsStrategy({
        text: c.text,
        tts_text: c.tts_text,
        audio_key: c.audio_key,
        hasLocalAudioPack: c.hasLocalAudioPack,
        hasSystemZhVoice: c.hasSystemZhVoice,
      });
      expect(res.mode).toBe(c.expectedMode);
      if (res.mode === 'system_tts') {
        expect(res.spokenText).toBe(c.expectedSpokenText);
        expect(res.rate).toBe(c.expectedRate);
      } else if (res.mode === 'local_audio') {
        expect(res.audioKey).toBe(c.expectedAudioKey);
      }
    }
  });

  it('passes all fsrs_mastery_cases and matches pinned FSRS-6 config', () => {
    for (const c of parityVectors.fsrs_mastery_cases) {
      expect(isMastered(c.state as FsrsStateString, c.stability)).toBe(c.expectedMastered);
    }

    // Verify deterministic ts-fsrs FSRS-6 scheduling with fuzz disabled
    const scheduler = createScheduler(false);
    expect(fsrsConfig.w).toHaveLength(21);
    const now = new Date('2026-12-09T14:00:00.000Z');
    const empty = toTsFsrsCard(undefined, now);
    const res = scheduler.next(empty, now, Rating.Good);
    const serialized = fromTsFsrsCard(res.card);
    expect(serialized.reps).toBe(1);
    expect(['Learning', 'Review']).toContain(serialized.state);
  });

  it('round-trips backup_roundtrip_fixture losslessly and preserves orphan states without content FKs', async () => {
    const db = new SinoDrillDB(`test-backup-${Date.now()}`);
    await db.open();
    try {
      // Notice: content tables are completely EMPTY (no entries/senses/packs installed yet)
      // Importing must succeed without foreign-key constraint errors (orphan preservation).
      const fixture = parityVectors.backup_roundtrip_fixture;
      const summary = await importBackup(db, fixture, {
        mode: 'replace_all',
        overwriteSettings: true,
      });

      expect(summary.senseStatesCount).toBe(fixture.sense_states.length);
      expect(summary.drillStatesCount).toBe(fixture.drill_states.length);
      expect(summary.bookmarksCount).toBe(fixture.bookmarks.length);
      expect(summary.missingPackIds).toEqual(['core-exam-v1', 'textbook-g7a-v1']);

      const exported = await exportBackup(db);
      expect(exported.schema_version).toBe(1);
      expect(exported.client_platform).toBe('web');
      expect(exported.fsrs_config_version).toBe(fsrsConfig.fsrs_config_version);
      expect(exported.settings.themeStyle).toBe(fixture.settings.themeStyle);
      expect(exported.settings.colorMode).toBe(fixture.settings.colorMode);
      expect(exported.settings.activeWordbookId).toBe(fixture.settings.activeWordbookId);
      expect(exported.settings.ttsRate).toBe(fixture.settings.ttsRate);
      expect(exported.settings.dailyNewLimit).toBe(fixture.settings.dailyNewLimit);
      expect(exported.settings.dailyReviewLimit).toBe(fixture.settings.dailyReviewLimit);

      expect(exported.sense_states).toHaveLength(1);
      expect(exported.sense_states[0]).toMatchObject({
        sense_id: 's_bing_5175_01',
        state: 'Review',
        stability: 7.42,
        difficulty: 4.85,
        reps: 3,
        lapses: 0,
        recent_sentence_ids: ['sent_bing_5175_01_001'],
      });
      expect(exported.bookmarks).toHaveLength(1);
      expect((exported.bookmarks[0] as { target_id: string }).target_id).toBe('e_bing_5175');
    } finally {
      await db.delete();
    }
  });

  it('passes all 30 v1_2_vectors cross-platform golden cases (punctuation, dictation, mistakes, countdown)', () => {
    const v12 = parityVectors.v1_2_vectors;
    const totalCases =
      v12.punctuation_grading_cases.length +
      v12.dictation_grading_cases.blank_tile_cases.length +
      v12.dictation_grading_cases.blind_write_diff_cases.length +
      v12.mistake_notebook_cases.length +
      v12.exam_countdown_cases.length;
    expect(totalCases).toBe(30);

    // 1. Punctuation grading cases (8)
    for (const c of v12.punctuation_grading_cases) {
      const res = gradePunctuationDrill({
        rawText: c.raw_text,
        breakIndices: c.break_indices,
        acceptableExtraBreaks: c.acceptable_extra_breaks,
        userBreaks: c.user_breaks,
        usedHint: c.used_hint,
        elapsedMs: c.elapsed_ms,
      });
      expect(res.slashedText, `case ${c.id} slashedText`).toBe(c.expected_slashed_text);
      expect(res.missedBreaks, `case ${c.id} missedBreaks`).toEqual(c.expected_missed_breaks);
      expect(res.wrongBreaks, `case ${c.id} wrongBreaks`).toEqual(c.expected_wrong_breaks);
      expect(res.acceptedExtraBreaks, `case ${c.id} acceptedExtraBreaks`).toEqual(
        c.expected_accepted_extra_breaks
      );
      expect(res.isCorrect, `case ${c.id} isCorrect`).toBe(c.expected_is_correct);
      expect(res.rating, `case ${c.id} rating`).toBe(c.expected_rating);
    }

    // 2. Dictation blank tile cases (6)
    for (const c of v12.dictation_grading_cases.blank_tile_cases) {
      const res = gradeBlankTileDictation({
        totalBlanks: c.total_blanks,
        wrongBlankCount: c.wrong_blank_count,
        usedHint: c.used_hint,
        elapsedMs: c.elapsed_ms,
      });
      expect(res.isCorrect, `case ${c.id} isCorrect`).toBe(c.expected_is_correct);
      expect(res.rating, `case ${c.id} rating`).toBe(c.expected_rating);
    }

    // 3. Dictation blind write diff cases (5)
    for (const c of v12.dictation_grading_cases.blind_write_diff_cases) {
      const res = computeBlindWriteDiff({
        quoteText: c.quote_text,
        errorProneBlanks: c.error_prone_blanks.map((b) => ({
          span: b.span as [number, number],
          char: b.char,
        })),
        userInput: c.user_input,
        usedHint: c.used_hint,
        elapsedMs: c.elapsed_ms,
      });
      expect(res.normalizedQuote, `case ${c.id} normQuote`).toBe(c.expected_normalized_quote);
      expect(res.normalizedInput, `case ${c.id} normInput`).toBe(c.expected_normalized_input);
      expect(res.editDistance, `case ${c.id} editDistance`).toBe(c.expected_edit_distance);
      expect(res.missedErrorProneBlanks, `case ${c.id} missedBlanks`).toEqual(
        c.expected_missed_error_prone_blanks
      );
      expect(res.nonEqualOps, `case ${c.id} diffOps`).toEqual(c.expected_diff_non_equal_ops);
      expect(res.isCorrect, `case ${c.id} isCorrect`).toBe(c.expected_is_correct);
      expect(res.rating, `case ${c.id} rating`).toBe(c.expected_rating);
    }

    // 4. Mistake notebook active/resolved filter cases (7)
    for (const c of v12.mistake_notebook_cases) {
      const res = evaluateMistakeStatus(c.lapses, c.review_logs);
      expect(res.active, `case ${c.id} active`).toBe(c.expected_active_mistake);
      expect(res.status, `case ${c.id} status`).toBe(c.expected_status);
    }

    // 5. Exam countdown UTC+8 calendar day cases (4)
    for (const c of v12.exam_countdown_cases) {
      const res = computeExamCountdown(c.targetDate, c.nowUtcIso);
      expect(res.todayCst, `case ${c.id} todayCst`).toBe(c.expectedTodayCst);
      expect(res.rawDays, `case ${c.id} rawDays`).toBe(c.expectedRawDays);
      expect(res.daysRemaining, `case ${c.id} daysRemaining`).toBe(c.expectedDaysRemaining);
      expect(res.status, `case ${c.id} status`).toBe(c.expectedStatus);
      if ('expectedStatusLabel' in c && c.expectedStatusLabel) {
        expect(res.statusLabel, `case ${c.id} statusLabel`).toBe(c.expectedStatusLabel);
      }
    }
  });
});
