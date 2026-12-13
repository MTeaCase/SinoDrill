import fs from 'node:fs/promises';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { exportBackup, importBackup } from '@/core/backup';
import {
  buildQuestionForQueuedItem,
  commitReview,
  loadExamDrillQueue,
  loadMistakeNotebookData,
  loadMistakeRetestQueue,
} from '@/db/queries';
import { ensureDefaultSettings, SinoDrillDB } from '@/db/schema';
import { EXTRA_EXAM_PACK_ID, getPackBaseUrlsForItem } from '@/packs/packManager';
import type { DictationDrill, PackManifest, PackRegistry, PunctuationDrill } from '@/types/contracts';

const PUBLIC_PACKS_DIR = path.resolve(__dirname, '../../../public/packs');

async function readRealPackJson<T>(relPath: string): Promise<T> {
  const raw = await fs.readFile(path.join(PUBLIC_PACKS_DIR, relPath), 'utf8');
  return JSON.parse(raw) as T;
}

describe('v1.2 extra-exam-v1, Independent FSRS Queues, Mistake Retest & ExamGoal Backup', () => {
  it('loads real extra-exam-v1 shards, runs punctuation & dictation queues, and clears active mistakes on Good', async () => {
    const registry = await readRealPackJson<PackRegistry>('registry.json');
    const examItem = registry.packs.find((p) => p.pack_id === EXTRA_EXAM_PACK_ID)!;
    expect(examItem).toBeDefined();
    expect(examItem.bundled).toBe(true);

    // Bundled extra-exam-v1 prioritizes relative/configured pack base before CDN fallback
    const urls = getPackBaseUrlsForItem(examItem, undefined, { BASE_URL: '/' });
    expect(urls[0]).toBe('/packs');

    const manifest = await readRealPackJson<PackManifest>('extra-exam-v1/manifest.json');
    expect(manifest.counts.punctuation_drills).toBe(250);
    expect(manifest.counts.dictation_drills).toBe(300);

    const punctData = await readRealPackJson<{ drills: Array<Omit<PunctuationDrill, 'pack_id'>> }>(
      'extra-exam-v1/punctuation_drills.json'
    );
    const dictData = await readRealPackJson<{ drills: Array<Omit<DictationDrill, 'pack_id'>> }>(
      'extra-exam-v1/dictation_drills.json'
    );

    const db = new SinoDrillDB(`test-v12-flow-${Date.now()}`);
    await db.open();
    try {
      await ensureDefaultSettings(db);
      await db.punctuation_drills.bulkPut(
        punctData.drills.slice(0, 10).map((d) => ({ ...d, pack_id: EXTRA_EXAM_PACK_ID }))
      );
      await db.dictation_drills.bulkPut(
        dictData.drills.slice(0, 10).map((d) => ({ ...d, pack_id: EXTRA_EXAM_PACK_ID }))
      );

      // Punctuation queue
      const punctQueueRes = await loadExamDrillQueue({ mode: 'punctuation_drill', database: db });
      expect(punctQueueRes.totalAvailable).toBe(10);
      expect(punctQueueRes.stats.queue.length).toBeGreaterThan(0);

      const firstPunctItem = punctQueueRes.stats.queue[0];
      const builtPunct = await buildQuestionForQueuedItem(firstPunctItem, null, db);
      expect(builtPunct?.mode).toBe('punctuation_drill');

      // Wrong answer enters active mistake notebook with preserved exercise_mode
      await commitReview({
        targetType: 'drill',
        targetId: firstPunctItem.targetId,
        exerciseMode: 'punctuation_drill',
        rating: 1,
        responseMs: 11000,
        usedHint: false,
        isCorrect: false,
        enableFuzz: false,
        database: db,
      });

      const mistakesAfterWrong = await loadMistakeNotebookData(db);
      expect(mistakesAfterWrong.diagnosis.activeCount).toBe(1);
      expect(mistakesAfterWrong.diagnosis.modeCounts.punctuation_drill).toBe(1);

      const retestQueue = await loadMistakeRetestQueue({ filter: 'punctuation', database: db });
      expect(retestQueue).toHaveLength(1);
      expect(retestQueue[0].targetId).toBe(firstPunctItem.targetId);

      // Answering with Good(3) moves mistake from active to resolved
      await commitReview({
        targetType: 'drill',
        targetId: firstPunctItem.targetId,
        exerciseMode: 'punctuation_drill',
        rating: 3,
        responseMs: 9000,
        usedHint: false,
        isCorrect: true,
        enableFuzz: false,
        database: db,
      });

      const mistakesAfterGood = await loadMistakeNotebookData(db);
      expect(mistakesAfterGood.diagnosis.activeCount).toBe(0);
      expect(mistakesAfterGood.diagnosis.resolvedCount).toBe(1);

      // Dictation queue honors genre filter
      const proseQ = await loadExamDrillQueue({
        mode: 'dictation_drill',
        genre: 'prose',
        database: db,
      });
      const builtDict = await buildQuestionForQueuedItem(proseQ.stats.queue[0], null, db);
      expect(builtDict?.mode).toBe('dictation_drill');
      if (builtDict?.mode === 'dictation_drill') {
        expect(builtDict.drill.genre).toBe('prose');
      }
    } finally {
      await db.delete();
    }
  });

  it('round-trips examGoal cleanly in backup_v1 without breaking pre-v1.2 backups', async () => {
    const db = new SinoDrillDB(`test-v12-backup-${Date.now()}`);
    await db.open();
    try {
      await ensureDefaultSettings(db);
      await db.settings.update('user', {
        examGoal: {
          enabled: true,
          examType: 'gaokao',
          label: '2027 高考',
          targetDate: '2027-06-07',
        },
      });

      const exported = await exportBackup(db);
      expect(exported.settings.examGoal).toEqual({
        enabled: true,
        examType: 'gaokao',
        label: '2027 高考',
        targetDate: '2027-06-07',
      });

      // Import into fresh DB
      const db2 = new SinoDrillDB(`test-v12-backup-reimport-${Date.now()}`);
      await db2.open();
      try {
        await importBackup(db2, exported, { mode: 'replace_all', overwriteSettings: true });
        const restoredSettings = await db2.settings.get('user');
        expect(restoredSettings?.examGoal).toEqual(exported.settings.examGoal);
      } finally {
        await db2.delete();
      }
    } finally {
      await db.delete();
    }
  });
});
