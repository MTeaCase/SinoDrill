import 'fake-indexeddb/auto';
import { describe, expect, it } from 'vitest';
import { getNextShanghaiStudyDay0400, getShanghaiStudyDayStart, previewAllRatings } from '@/core/fsrs';
import { getStudyDayStart } from '@/core/quizEngine';
import {
  commitStudyLearnAction,
  loadComprehensiveSessionQueue,
  loadExamDrillQueue,
} from '@/db/queries';
import { DEFAULT_USER_SETTINGS, ensureDefaultSettings, SinoDrillDB } from '@/db/schema';

describe('v1.3 audit & StudyPage regression fixes', () => {
  it('aligns quizEngine getStudyDayStart with Asia/Shanghai 04:00 CST boundary', () => {
    const sampleTimes = [
      '2026-12-18T15:30:00.000Z', // 23:30 CST
      '2026-12-18T19:59:59.000Z', // 03:59 CST (next calendar day)
      '2026-12-18T20:00:00.000Z', // 04:00 CST (rollover)
      '2026-12-19T01:00:00.000Z', // 09:00 CST
    ];
    for (const iso of sampleTimes) {
      const now = new Date(iso);
      expect(getStudyDayStart(now).toISOString()).toBe(getShanghaiStudyDayStart(now).toISOString());
    }
  });

  it('clamps daily Again card to next 04:00 CST rather than now + 24h', () => {
    // 2026-12-18 23:00 CST = 2026-12-18T15:00:00.000Z
    const lateNight = new Date('2026-12-18T15:00:00.000Z');
    const expectedNext0400 = getNextShanghaiStudyDay0400(lateNight);
    expect(expectedNext0400.toISOString()).toBe('2026-12-18T20:00:00.000Z');

    const previews = previewAllRatings(undefined, lateNight, false);
    // Due must be on or after 04:00 CST next morning, and specifically available by 09:00 CST (01:00Z)
    const nextMorning0900 = new Date('2026-12-19T01:00:00.000Z');
    expect(previews[1].card.due.getTime()).toBeLessThanOrEqual(nextMorning0900.getTime());
    expect(previews[1].card.due.getTime()).toBeGreaterThanOrEqual(expectedNext0400.getTime());
    expect(previews[1].card.scheduled_days).toBeGreaterThanOrEqual(1);
  });

  it('merges missing default settings when upgrading older settings records', async () => {
    const testDb = new SinoDrillDB(`test-settings-merge-${Date.now()}`);
    await testDb.settings.put({
      id: 'user',
      themeStyle: 'minimal',
      colorMode: 'dark',
      activeWordbookId: 'wb_gk_120_shici',
      ttsRate: 0.9,
      dailyNewLimit: 20,
      dailyReviewLimit: 60,
      enableFuzz: false,
      autoPlayTts: false,
    });
    const merged = await ensureDefaultSettings(testDb);
    expect(merged.themeStyle).toBe('minimal');
    expect(merged.dailyNewLimit).toBe(20);
    expect(merged.showFsrsRatingBar).toBe(DEFAULT_USER_SETTINGS.showFsrsRatingBar);
    expect(merged.dailyMixedExamPerMode).toBe(DEFAULT_USER_SETTINGS.dailyMixedExamPerMode);
    expect(merged.mixedSessionModules).toEqual(['vocab_core']);
    expect(merged.examScopes).toEqual({});
    expect(merged.privacyAcceptedVersion).toBe(0);
    testDb.close();
  });

  it('protects mastered Review senses when commitStudyLearnAction runs with onlyIfNew', async () => {
    const testDb = new SinoDrillDB(`test-learn-guard-${Date.now()}`);
    const existingDue = '2027-01-20T20:00:00.000Z';
    await testDb.sense_states.put({
      sense_id: 's_mastered',
      state: 'Review',
      due: existingDue,
      stability: 30,
      difficulty: 4.2,
      elapsed_days: 10,
      scheduled_days: 30,
      learning_steps: 0,
      reps: 6,
      lapses: 0,
      last_review: '2026-12-10T00:00:00.000Z',
      recent_sentence_ids: [],
    });

    const didUpdateMastered = await commitStudyLearnAction({
      targetType: 'sense',
      targetId: 's_mastered',
      action: 'learn_tomorrow',
      onlyIfNew: true,
      database: testDb,
    });
    expect(didUpdateMastered).toBe(false);
    const afterMastered = await testDb.sense_states.get('s_mastered');
    expect(afterMastered?.stability).toBe(30);
    expect(afterMastered?.due).toBe(existingDue);
    expect(await testDb.review_logs.count()).toBe(0);

    const didUpdateNew = await commitStudyLearnAction({
      targetType: 'sense',
      targetId: 's_new',
      action: 'learn_tomorrow',
      onlyIfNew: true,
      database: testDb,
    });
    expect(didUpdateNew).toBe(true);
    const afterNew = await testDb.sense_states.get('s_new');
    expect(afterNew?.stability).toBe(1.0);
    expect(await testDb.review_logs.count()).toBe(1);
    testDb.close();
  });

  it('distinguishes uninstalled exam pack from scope-filtered empty results', async () => {
    const testDb = new SinoDrillDB(`test-exam-installed-${Date.now()}`);
    await ensureDefaultSettings(testDb);
    await testDb.wordbooks.put({
      wordbook_id: 'wb_test',
      pack_id: 'core-exam-v1',
      title: '测试词书',
      description: '',
      stage: 'senior',
      kind: 'exam_core',
      order: 1,
      entry_ids: [],
      drill_ids: [],
    });

    const emptyPack = await loadExamDrillQueue({
      mode: 'dictation_drill',
      database: testDb,
    });
    expect(emptyPack.packInstalled).toBe(false);
    expect(emptyPack.totalInPack).toBe(0);
    expect(emptyPack.totalAvailable).toBe(0);

    await testDb.dictation_drills.put({
      drill_id: 'd_dict_1',
      pack_id: 'extra-exam-v1',
      genre: 'prose',
      difficulty: 1,
      stage_tags: ['senior'],
      source: { work: '赤壁赋', is_textbook: true, textbook_volume: 'hs_req1' },
      scenario_prompt: '提示',
      quote_text: '白露横江，水光接天。',
      translation: '白雾弥漫江面。',
      context_pinyin: [],
      tts_text: '白露横江，水光接天。',
      audio_key: 'a_1',
      error_prone_blanks: [],
      verified: true,
    });

    const filteredEmpty = await loadExamDrillQueue({
      mode: 'dictation_drill',
      scopePref: { stage: 'senior', scope: 'extracurricular', genre: 'all' },
      database: testDb,
    });
    expect(filteredEmpty.packInstalled).toBe(true);
    expect(filteredEmpty.totalInPack).toBe(1);
    expect(filteredEmpty.totalAvailable).toBe(0);

    // Comprehensive queue with vocab_core unchecked reports exam stats instead of vocab stats
    await testDb.settings.update('user', { activeWordbookId: 'wb_test' });
    const comp = await loadComprehensiveSessionQueue({
      wordbookId: 'wb_test',
      modules: ['dictation_drill'],
      perModeLimit: 3,
      database: testDb,
    });
    expect(comp.mixedCounts.vocab_core).toBe(0);
    expect(comp.mixedCounts.dictation_drill).toBe(1);
    expect(comp.stats.newRemaining).toBe(1);
    expect(comp.stats.queue.every((item) => item.mode === 'dictation_drill')).toBe(true);

    testDb.close();
  });
});
