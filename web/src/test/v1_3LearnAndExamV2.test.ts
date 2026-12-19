import fs from 'node:fs/promises';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { SinoDrillDB } from '@/db/schema';
import {
  commitStudyLearnAction,
  countYesterdayLearnedDueItems,
  loadBadgeMetrics,
  loadComprehensiveSessionQueue,
  loadExamDrillQueue,
  loadLearnCultureCards,
} from '@/db/queries';
import { EXTRA_EXAM_V2_PACK_ID, uninstallPack } from '@/packs/packManager';
import type { CultureDrill, TranslationDrill } from '@/types/contracts';

async function readRealPackJson<T>(relPath: string): Promise<T> {
  const fullPath = path.resolve(process.cwd(), '../public/packs', relPath);
  const raw = await fs.readFile(fullPath, 'utf-8');
  return JSON.parse(raw) as T;
}

describe('v1.3.0 extra-exam-v2, Learn->Practice Bridge, Comprehensive Mixing & Offline Badges', () => {
  it('loads real extra-exam-v2 shards, scopes drills, bridges study_learn to next day, and preserves drill_states on uninstall', async () => {
    const dbName = `sinodrill-v13-test-${Date.now()}`;
    const testDb = new SinoDrillDB(dbName);

    try {
      const transShard = await readRealPackJson<{ drills: Array<Omit<TranslationDrill, 'pack_id'>> }>(
        'extra-exam-v2/translation_drills.json'
      );
      const cultShard = await readRealPackJson<{ drills: Array<Omit<CultureDrill, 'pack_id'>> }>(
        'extra-exam-v2/culture_drills.json'
      );

      expect(transShard.drills.length).toBe(250);
      expect(cultShard.drills.length).toBe(250);

      await testDb.translation_drills.bulkPut(
        transShard.drills.map((d) => ({ ...d, pack_id: EXTRA_EXAM_V2_PACK_ID }))
      );
      await testDb.culture_drills.bulkPut(
        cultShard.drills.map((d) => ({ ...d, pack_id: EXTRA_EXAM_V2_PACK_ID }))
      );
      await testDb.wordbooks.put({
        wordbook_id: 'wb_junior_test',
        pack_id: 'core-exam-v1',
        title: '初中测试词书',
        stage: 'junior',
        kind: 'exam_core',
        description: '测试用',
        entry_ids: [],
        drill_ids: [],
        order: 1,
      });
      await testDb.settings.put({
        id: 'user',
        themeStyle: 'paper',
        colorMode: 'light',
        activeWordbookId: 'wb_junior_test',
        ttsRate: 0.88,
        dailyNewLimit: 15,
        dailyReviewLimit: 80,
        enableFuzz: false,
        autoPlayTts: false,
        showFsrsRatingBar: false,
        dailyMixedExamPerMode: 3,
        mixedSessionModules: ['vocab_core', 'translation_drill', 'culture_drill'],
      });

      // 1. Scope filtering defaults to auto (junior)
      const transQueue = await loadExamDrillQueue({
        mode: 'translation_drill',
        database: testDb,
      });
      expect(transQueue.totalAvailable).toBeGreaterThan(0);
      expect(transQueue.stats.queue.length).toBeGreaterThan(0);

      // 2. Comprehensive mixing interleaves up to dailyMixedExamPerMode = 3 per module
      const comp = await loadComprehensiveSessionQueue({
        wordbookId: 'wb_junior_test',
        database: testDb,
      });
      expect(comp.mixedCounts.translation_drill).toBe(3);
      expect(comp.mixedCounts.culture_drill).toBe(3);
      expect(comp.stats.queue.length).toBe(6);

      // 3. Culture learn card directory lists all 6 categories
      const cultLearn = await loadLearnCultureCards({ database: testDb });
      expect(cultLearn.installed).toBe(true);
      expect(Object.keys(cultLearn.countsByCategory).sort()).toEqual([
        'calendar',
        'etiquette',
        'exam',
        'geography',
        'kinship',
        'official',
      ]);

      // 4. study_learn bridge: learned yesterday at 23:30 CST (15:30Z) -> due at 04:00 CST (20:00Z)
      const targetCultId = cultShard.drills[0].drill_id;
      const learnedAt = new Date('2026-12-18T15:30:00Z');
      await commitStudyLearnAction({
        targetType: 'drill',
        targetId: targetCultId,
        action: 'learn_tomorrow',
        now: learnedAt,
        database: testDb,
      });

      // Still same study day at 2026-12-19 01:00 CST (2026-12-18T17:00Z) -> not due yet
      const dueBeforeRollover = await countYesterdayLearnedDueItems(
        testDb,
        new Date('2026-12-18T17:00:00Z')
      );
      expect(dueBeforeRollover).toBe(0);

      // Next study day at 2026-12-19 09:00 CST (2026-12-19T01:00Z) -> due!
      const dueNextDay = await countYesterdayLearnedDueItems(
        testDb,
        new Date('2026-12-19T01:00:00Z')
      );
      expect(dueNextDay).toBe(1);

      // 5. Offline badges count study_learn toward max_streak_days
      const badgeMetrics = await loadBadgeMetrics(testDb);
      expect(badgeMetrics.max_streak_days).toBe(1);

      // 6. Uninstalling extra-exam-v2 removes pack content without wiping drill_states
      await uninstallPack(testDb, EXTRA_EXAM_V2_PACK_ID);
      expect(await testDb.translation_drills.count()).toBe(0);
      expect(await testDb.culture_drills.count()).toBe(0);
      expect(await testDb.drill_states.get(targetCultId)).toBeDefined();
    } finally {
      await testDb.delete();
    }
  });
});
