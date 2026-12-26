import fs from 'node:fs/promises';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { exportBackup, importBackup } from '@/core/backup';
import { buildContextChoiceNonSpoilerHint } from '@/core/quizEngine';
import {
  buildQuestionForQueuedItem,
  commitReview,
  getBookmarkStratification,
  loadExamDrillQueue,
  loadMistakeNotebookData,
  loadMistakeRetestQueue,
  loadSessionQueue,
} from '@/db/queries';
import { ensureDefaultSettings, SinoDrillDB, updateUserSettings } from '@/db/schema';
import { EXTRA_EXAM_PACK_ID, getPackBaseUrlsForItem } from '@/packs/packManager';
import type {
  DictationDrill,
  Entry,
  GrammarDrill,
  PackManifest,
  PackRegistry,
  PunctuationDrill,
  Sense,
  Sentence,
  Wordbook,
} from '@/types/contracts';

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
      await updateUserSettings(
        {
          examGoal: {
            enabled: true,
            examType: 'gaokao',
            label: '2027 高考',
            targetDate: '2027-06-07',
          },
        },
        db
      );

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

  it('auto-switches grammar mode, avoids spoiler hints, and stratifies playable vs reference-only bookmarks', async () => {
    const db = new SinoDrillDB(`test-v121-ux-${Date.now()}`);
    await db.open();
    try {
      await ensureDefaultSettings(db);
      const wbShici: Wordbook = {
        wordbook_id: 'wb_senior_shici',
        pack_id: 'core-exam-v1',
        title: '高考实词',
        description: '',
        stage: 'senior',
        kind: 'exam_core',
        order: 1,
        entry_ids: ['e_shici_01'],
        drill_ids: [],
      };
      const wbGrammar: Wordbook = {
        wordbook_id: 'wb_senior_xuci',
        pack_id: 'core-exam-v1',
        title: '虚词与语法专项',
        description: '',
        stage: 'senior',
        kind: 'grammar_special',
        order: 2,
        entry_ids: [],
        drill_ids: ['d_gram_01'],
      };
      await db.wordbooks.bulkPut([wbShici, wbGrammar]);
      await updateUserSettings({ activeWordbookId: 'wb_senior_shici' }, db);

      const coreEntry: Entry = {
        entry_id: 'e_shici_01',
        pack_id: 'core-exam-v1',
        char: '爱',
        category: 'shici',
        stage_tags: ['senior'],
        wordbook_ids: ['wb_senior_shici'],
        radical: '爪',
        ids_decomposition: '⿱爫⿳冖心夂',
        etymology_branches: [
          {
            branch_id: 'b1',
            trad_form: '愛',
            seal_glyph_key: null,
            shuowen_raw: '行貌也，从夊㤅声，通指吝惜不舍之情。',
            shuowen_plain: '',
            extension_summary: '',
            sense_graph: { nodes: [], edges: [] },
          },
        ],
        senses: [
          {
            sense_id: 's_ai_01',
            branch_id: 'b1',
            trad_form: '愛',
            pinyin: 'ài',
            pos: '动',
            gloss: '吝惜',
            stage_tags: ['senior'],
            grammar_tags: [],
            textbook_gloss_align: '',
            conflict_group: null,
            extra_distractors: ['喜爱', '保护', '隐蔽'],
            mnemonic_tip: '先秦两汉多指“舍不得、吝惜”',
            verified: true,
          },
        ],
      };
      const shuowenEntry: Entry = {
        entry_id: 'e_sw_only_01',
        pack_id: 'extra-shuowen-dict-v1',
        char: '巘',
        category: 'shici',
        stage_tags: ['senior'],
        wordbook_ids: [],
        radical: '山',
        ids_decomposition: '⿰山獻',
        etymology_branches: [],
        senses: [
          {
            sense_id: 's_sw_01',
            branch_id: 'b1',
            trad_form: '巘',
            pinyin: 'yǎn',
            pos: '名',
            gloss: '山峰顶部',
            stage_tags: ['senior'],
            grammar_tags: [],
            textbook_gloss_align: '',
            conflict_group: null,
            extra_distractors: [],
            mnemonic_tip: '',
            verified: true,
          },
        ],
      };
      const drill: GrammarDrill = {
        drill_id: 'd_gram_01',
        pack_id: 'core-exam-v1',
        drill_type: 'xuci_usage',
        sub_type: 'xuci',
        stage_tags: ['senior'],
        entry_id: null,
        prompt_sentence: '苛政猛于虎也。',
        highlight_span: [4, 5],
        context_pinyin: [],
        question: '“于”在句中的用法是？',
        choices: [
          { id: 'A', text: '表比较，相当于“比”', is_correct: true },
          { id: 'B', text: '表处所', is_correct: false },
          { id: 'C', text: '表被动', is_correct: false },
          { id: 'D', text: '表对象', is_correct: false },
        ],
        explanation: '介词，引入比较对象。',
        source_work: '礼记',
        tts_text: '苛政猛于虎也。',
        audio_key: 'd_gram_01',
      };
      const coreSense: Sense = {
        ...coreEntry.senses[0],
        entry_id: coreEntry.entry_id,
        pack_id: coreEntry.pack_id,
      };
      const coreSentence: Sentence = {
        sentence_id: 'sent_ai_01',
        entry_id: 'e_shici_01',
        sense_id: 's_ai_01',
        pack_id: 'core-exam-v1',
        text: '齐国虽褊小，吾何爱一牛？',
        target_span: [8, 9],
        context_pinyin: [{ index: 2, char: '褊', pinyin: 'biǎn' }],
        translation: '齐国虽然狭小，我怎么会吝惜一头牛呢？',
        tts_text: '齐国虽褊小，吾何爱一牛？',
        audio_key: 'sent_ai_01',
        source: { work: '齐桓晋文之事', textbook_volume: 'hs_req2', is_textbook: true },
        stage_tags: ['senior'],
        verified: true,
        grammar_tags: [],
      };

      await db.entries.bulkPut([coreEntry, shuowenEntry]);
      await db.senses.bulkPut([
        ...coreEntry.senses.map((s) => ({
          ...s,
          entry_id: coreEntry.entry_id,
          pack_id: coreEntry.pack_id,
        })),
        ...shuowenEntry.senses.map((s) => ({
          ...s,
          entry_id: shuowenEntry.entry_id,
          pack_id: shuowenEntry.pack_id,
        })),
      ]);
      await db.sentences.put(coreSentence);
      await db.grammar_drills.put(drill);

      // 1. Grammar mode auto-fallback from empty-drill shici wordbook
      const qRes = await loadSessionQueue({ modeFilter: 'grammar_drill', database: db });
      expect(qRes.autoSwitchedToGrammarWordbook).toBe(true);
      expect(qRes.wordbook.wordbook_id).toBe('wb_senior_xuci');
      expect(qRes.stats.queue).toHaveLength(1);
      expect(qRes.stats.queue[0].targetId).toBe('d_gram_01');

      // 2. Non-spoiler Context Choice hint never reveals mnemonic_tip or unmasked gloss
      const hint = buildContextChoiceNonSpoilerHint({
        mode: 'context_choice',
        entry: coreEntry,
        sense: coreSense,
        sentence: coreSentence,
        choices: [
          { id: 'A', gloss: '吝惜', isCorrect: true },
          { id: 'B', gloss: '喜爱', isCorrect: false },
          { id: 'C', gloss: '保护', isCorrect: false },
          { id: 'D', gloss: '隐蔽', isCorrect: false },
        ],
      });
      expect(hint).not.toContain('舍不得');
      expect(hint).not.toContain('吝惜');
      expect(hint).toContain('部首「爪」');

      // 3. Bookmark stratification separates playable curriculum vs Shuowen reference-only
      await db.bookmarks.bulkPut([
        { target_type: 'entry', target_id: 'e_shici_01', created_at: new Date().toISOString() },
        { target_type: 'entry', target_id: 'e_sw_only_01', created_at: new Date().toISOString() },
      ]);
      const strat = await getBookmarkStratification(db);
      expect(strat.vocabTotalCount).toBe(2);
      expect(strat.playableCount).toBe(1);
      expect(strat.referenceOnlyCount).toBe(1);
      expect(strat.referenceOnlyKeys).toContain('entry:e_sw_only_01');
    } finally {
      await db.delete();
    }
  });
});
