import { describe, expect, it } from 'vitest';
import parityVectors from '@shared/schema/parity_test_vectors.json';
import fsrsConfig from '@shared/schema/fsrs_config.json';
import { formatIdsStructure, sliceByCodePoints } from '@/core/unicode';
import { resolveTheme } from '@/theme/themeResolver';
import {
  computeStudyLearnSchedule,
  createScheduler,
  formatIntervalChinese,
  fromTsFsrsCard,
  isMastered,
  mapResponseToRating,
  previewAllRatings,
  toTsFsrsCard,
  type NumericRating,
} from '@/core/fsrs';
import { computeBadgeStates } from '@/core/badges';
import {
  evaluateSessionRetryDecision,
  filterDrillsByScope,
  gradeCultureDrill,
  gradeTranslationBlanks,
  gradeTranslationSelfEval,
  resolveEffectiveStage,
} from '@/core/examScope';
import { formatPackCountsSubtitle, formatTranslationDisplay } from '@/core/labels';
import { selectTtsStrategy } from '@/core/tts';
import { exportBackup, importBackup } from '@/core/backup';
import {
  buildBlindDictationSlotsHint,
  computeBlindWriteDiff,
  gradeBlankTileDictation,
  gradePunctuationDrill,
  shouldPenalizePunctuationHint,
} from '@/core/examDrills';
import {
  computeCoreCurriculumSenseCount,
  computeExamCountdown,
  computeShanghai7DayActivity,
  evaluateMistakeStatus,
} from '@/core/mistakesAndCountdown';
import { buildDailySessionQueue } from '@/core/quizEngine';
import { resolveGrammarWordbookFallback } from '@/db/queries';
import { SinoDrillDB } from '@/db/schema';
import type {
  ColorMode,
  Entry,
  ExerciseMode,
  FsrsStateString,
  GrammarDrill,
  Sense,
  Sentence,
  ThemeStyle,
  Wordbook,
} from '@/types/contracts';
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

  it('passes all v1_2_1_ux_vectors (all 7 groups)', () => {
    const ux = parityVectors.v1_2_1_ux_vectors;

    // 1. modeFilter-before-quota & empty-grammar wordbook fallback
    for (const c of ux.mode_filter_before_quota_cases) {
      if (c.id === 'grammar_drill_not_starved_by_senses') {
        const senseCount = c.wordbook_sense_count!;
        const drillCount = c.wordbook_drill_count!;
        const entryIds = Array.from({ length: senseCount }, (_, idx) => `e_mock_${idx}`);
        const drillIds = Array.from({ length: drillCount }, (_, idx) => `d_gram_${idx}`);

        const entriesById = new Map<string, Entry>();
        const sensesByEntryId = new Map<string, Sense[]>();
        const sentencesBySenseId = new Map<string, Sentence[]>();
        for (const eid of entryIds) {
          const sid = `s_${eid}`;
          entriesById.set(eid, {
            entry_id: eid,
            pack_id: 'core-exam-v1',
            char: '文',
            category: 'shici',
            stage_tags: ['senior'],
            wordbook_ids: ['wb_test'],
            radical: '文',
            ids_decomposition: '文',
            etymology_branches: [],
            senses: [],
          });
          sensesByEntryId.set(eid, [
            {
              sense_id: sid,
              entry_id: eid,
              pack_id: 'core-exam-v1',
              branch_id: 'b1',
              trad_form: '文',
              pinyin: 'wén',
              pos: 'n',
              gloss: '测试释义',
              stage_tags: ['senior'],
              grammar_tags: [],
              textbook_gloss_align: '',
              conflict_group: null,
              extra_distractors: [],
              mnemonic_tip: '',
              verified: true,
            },
          ]);
          sentencesBySenseId.set(sid, [
            {
              sentence_id: `sent_${eid}`,
              entry_id: eid,
              sense_id: sid,
              pack_id: 'core-exam-v1',
              text: '测试句子。',
              target_span: [0, 1],
              context_pinyin: [],
              translation: '译文',
              tts_text: '测试句子',
              audio_key: `sent_${eid}`,
              source: { work: '测试', textbook_volume: null, is_textbook: false },
              stage_tags: ['senior'],
              verified: true,
              grammar_tags: [],
            },
          ]);
        }

        const drillsById = new Map<string, GrammarDrill>();
        for (const did of drillIds) {
          drillsById.set(did, {
            drill_id: did,
            pack_id: 'core-exam-v1',
            drill_type: 'xuci_usage',
            sub_type: 'xuci',
            stage_tags: ['senior'],
            entry_id: null,
            prompt_sentence: '测试语法句',
            highlight_span: [0, 1],
            context_pinyin: [],
            question: '题干',
            choices: [
              { id: 'A', text: '1', is_correct: true },
              { id: 'B', text: '2', is_correct: false },
              { id: 'C', text: '3', is_correct: false },
              { id: 'D', text: '4', is_correct: false },
            ],
            explanation: '解析',
            source_work: '测试',
            tts_text: '测试语法句',
            audio_key: did,
          });
        }

        const res = buildDailySessionQueue({
          wordbook: {
            wordbook_id: 'wb_test',
            pack_id: 'core-exam-v1',
            title: '测试词书',
            description: '',
            stage: 'senior',
            kind: 'exam_core',
            order: 1,
            entry_ids: entryIds,
            drill_ids: drillIds,
          },
          entriesById,
          sensesByEntryId,
          sentencesBySenseId,
          drillsById,
          senseStatesById: new Map(),
          drillStatesById: new Map(),
          reviewLogs: [],
          dailyNewLimit: c.daily_new_limit!,
          dailyReviewLimit: 80,
          now: new Date('2026-12-14T10:00:00Z'),
          modeFilter: c.mode_filter as ExerciseMode,
        });

        expect(res.queue).toHaveLength(c.expected_queue_length!);
        expect(res.queue.every((q) => q.targetType === c.expected_target_type)).toBe(true);
      } else if (c.id === 'empty_grammar_wordbook_triggers_fallback') {
        const activeWb: Wordbook = {
          wordbook_id: 'wb_senior_shici',
          pack_id: 'core-exam-v1',
          title: '高考高频实词精讲',
          description: '',
          stage: 'senior',
          kind: 'exam_core',
          order: 1,
          entry_ids: ['e1'],
          drill_ids: [],
        };
        const fallbackWb: Wordbook = {
          wordbook_id: c.fallback_grammar_wordbook_id!,
          pack_id: 'core-exam-v1',
          title: '虚词与语法专项库',
          description: '',
          stage: 'senior',
          kind: 'grammar_special',
          order: 2,
          entry_ids: [],
          drill_ids: Array.from(
            { length: c.fallback_grammar_wordbook_drill_count! },
            (_, i) => `d_${i}`
          ),
        };
        const resolved = resolveGrammarWordbookFallback(activeWb, [activeWb, fallbackWb]);
        expect(resolved.fallbackTriggered).toBe(c.expected_fallback_triggered);
        expect(resolved.wordbook?.wordbook_id).toBe(c.expected_resolved_wordbook_id);
      }
    }

    // 2. Asia/Shanghai (UTC+8) 7-day bucketing
    for (const c of ux.shanghai_7day_bucketing_cases) {
      const activity = computeShanghai7DayActivity(c.reviewTimestampsUtc, c.nowUtcIso);
      expect(activity.todayCst, `case ${c.id} todayCst`).toBe(c.expectedTodayCst);
      for (const [cstDate, expectedCnt] of Object.entries(c.expectedCountsByCstDate)) {
        expect(activity.countsByDate[cstDate], `case ${c.id} date ${cstDate}`).toBe(expectedCnt);
      }
    }

    // 3. Core curriculum denominator isolation
    for (const c of ux.core_denominator_isolation_cases) {
      const denom = computeCoreCurriculumSenseCount(c.entries);
      expect(denom, `case ${c.id}`).toBe(c.expected_core_sense_denominator);
    }

    // 4. Dynamic pack subtitle formatter
    for (const c of ux.pack_subtitle_cases) {
      expect(formatPackCountsSubtitle(c.counts_preview), `case ${c.id}`).toBe(
        c.expected_counts_label
      );
    }

    // 5. IDS structural formatting
    for (const c of ux.ids_formatting_cases) {
      expect(formatIdsStructure(c.ids), `ids ${c.ids}`).toBe(c.expected);
    }

    // 6. Annotation-style translation detection
    for (const c of ux.annotation_translation_detection_cases) {
      const formatted = formatTranslationDisplay(c.translation);
      expect(formatted.isAnnotationNote).toBe(c.expected_is_annotation_note);
      expect(formatted.label).toBe(c.expected_label);
      expect(formatted.displayText).toBe(c.expected_display_text);
    }

    // 7. Anti-spoiler hint rules
    for (const c of ux.anti_spoiler_hint_cases) {
      if (c.id === 'blind_dictation_clue_never_leaks_blanks') {
        const clue = buildBlindDictationSlotsHint(c.quote_text!);
        expect(clue).toBe(c.expected_first_char_slots);
        for (const forbidden of c.expected_must_not_contain_non_initial_blanks!) {
          expect(clue).not.toContain(forbidden);
        }
      } else {
        expect(
          shouldPenalizePunctuationHint(c.total_clues!, c.revealed_count!),
          `case ${c.id}`
        ).toBe(c.expected_used_hint_penalty);
      }
    }
  });

  it('passes all v1_3_0_vectors (all 8 groups)', () => {
    const v13 = parityVectors.v1_3_0_vectors;

    // 1. Daily FSRS interval >=1d + retry without duplicate review_logs
    for (const c of v13.daily_fsrs_interval_cases) {
      const retry = evaluateSessionRetryDecision(c.rating as NumericRating, c.is_retry);
      if ('expected_append_session_retry' in c && c.expected_append_session_retry !== undefined) {
        expect(retry.shouldAppendSessionRetry, `case ${c.id} retry`).toBe(
          c.expected_append_session_retry
        );
      }
      if ('expected_write_review_log' in c && c.expected_write_review_log !== undefined) {
        expect(retry.shouldWriteReviewLog, `case ${c.id} log`).toBe(c.expected_write_review_log);
      }

      if ('expected_min_scheduled_days' in c && c.expected_min_scheduled_days) {
        const now = new Date('2026-12-18T12:00:00Z');
        const previews = previewAllRatings(undefined, now, false);
        const p = previews[c.rating as NumericRating];
        expect(p.card.scheduled_days, `case ${c.id} scheduled_days`).toBeGreaterThanOrEqual(
          c.expected_min_scheduled_days
        );
        if ('expected_interval_label_excludes' in c && c.expected_interval_label_excludes) {
          const label = formatIntervalChinese(p.card.due, now);
          for (const bad of c.expected_interval_label_excludes) {
            expect(label, `case ${c.id} label`).not.toContain(bad);
          }
        }
      }
    }

    // 2. Learn -> Practice next-day 04:00 CST bridge
    for (const c of v13.study_learn_bridge_cases) {
      const sched = computeStudyLearnSchedule(
        new Date(c.learnedAtUtcIso),
        c.action as 'learn_tomorrow' | 'skip_familiar'
      );
      expect(sched.stability, `case ${c.id} stability`).toBe(c.expectedStability);
      expect(sched.scheduled_days, `case ${c.id} scheduledDays`).toBe(c.expectedScheduledDays);
      if ('expectedDueUtcIso' in c && c.expectedDueUtcIso) {
        expect(new Date(sched.due).toISOString(), `case ${c.id} due`).toBe(
          new Date(c.expectedDueUtcIso).toISOString()
        );
      }
    }

    // 3. Exam scope filtering
    for (const c of v13.exam_scope_filtering_cases) {
      const pref = {
        stage: c.pref.stage as 'auto' | 'all' | 'junior' | 'senior',
        scope: c.pref.scope,
      };
      const eff = resolveEffectiveStage(
        pref,
        c.active_wordbook_stage as 'junior' | 'senior' | 'all'
      );
      expect(eff, `case ${c.id} effectiveStage`).toBe(c.expected_effective_stage);
      const matched = filterDrillsByScope(
        c.drills.map((d) => ({
          drill_id: d.drill_id,
          stage_tags: d.stage_tags,
          is_textbook: d.is_textbook,
          textbook_volume: d.textbook_volume,
          category: 'category' in d ? (d as { category?: string }).category : undefined,
        })),
        pref,
        c.active_wordbook_stage as 'junior' | 'senior' | 'all'
      );
      expect(
        matched.map((d) => d.drill_id),
        `case ${c.id} matched`
      ).toEqual(c.expected_matched_ids);
    }

    // 4. Translation grading (6A blanks + 6B self-eval)
    for (const c of v13.translation_grading_cases) {
      if (c.sub_mode === 'blanks') {
        const res = gradeTranslationBlanks({
          totalPoints: c.total_points!,
          wrongPoints: c.wrong_points!,
          usedHint: c.used_hint,
          elapsedMs: c.elapsed_ms,
        });
        expect(res.isCorrect, `case ${c.id} isCorrect`).toBe(c.expected_is_correct);
        expect(res.rating, `case ${c.id} rating`).toBe(c.expected_rating);
      } else {
        const res = gradeTranslationSelfEval({
          totalChecklist: c.total_checklist!,
          checkedCount: c.checked_count!,
          usedHint: c.used_hint,
          elapsedMs: c.elapsed_ms,
        });
        expect(res.isCorrect, `case ${c.id} isCorrect`).toBe(c.expected_is_correct);
        expect(res.rating, `case ${c.id} rating`).toBe(c.expected_rating);
      }
    }

    // 5. Culture grading
    for (const c of v13.culture_grading_cases) {
      const res = gradeCultureDrill({
        isCorrectOption: c.is_correct_option,
        usedHint: c.used_hint,
        elapsedMs: c.elapsed_ms,
      });
      expect(res.isCorrect, `case ${c.id} isCorrect`).toBe(c.expected_is_correct);
      expect(res.rating, `case ${c.id} rating`).toBe(c.expected_rating);
    }

    // 6. 14 Deterministic Offline Badges
    for (const c of v13.badge_unlock_cases) {
      const evaluated = computeBadgeStates(c.metrics);
      expect(evaluated.totalCount).toBe(14);
      expect(evaluated.unlockedCount, `case ${c.id} count`).toBe(c.expected_unlocked_count);
      expect(evaluated.unlockedIds, `case ${c.id} ids`).toEqual(c.expected_unlocked_ids);
    }

    // 7. v1.3.0 pack subtitle (extra-exam-v2)
    for (const c of v13.v130_pack_subtitle_cases) {
      expect(formatPackCountsSubtitle(c.counts_preview), `case ${c.id}`).toBe(
        c.expected_counts_label
      );
    }
  });
});
