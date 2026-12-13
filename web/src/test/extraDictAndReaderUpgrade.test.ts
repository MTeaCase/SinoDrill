import fs from 'node:fs/promises';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { normalizePinyin, tokenizePinyin } from '@/core/pinyin';
import { buildDailySessionQueue } from '@/core/quizEngine';
import {
  getLastPassageId,
  getSavedReaderFontSize,
  getSavedReaderMode,
  setLastPassageId,
  setSavedReaderFontSize,
  setSavedReaderMode,
  type ReaderStorage,
} from '@/core/readerPrefs';
import {
  getLexiconScopeCounts,
  loadSessionQueue,
  lookupCharEntries,
  searchLexicon,
} from '@/db/queries';
import { SinoDrillDB, ensureDefaultSettings } from '@/db/schema';
import {
  buildLexiconIndexRecord,
  DEFAULT_PACK_CDN_BASE_URL,
  EXTRA_DICT_PACK_ID,
  getPackBaseUrlsForItem,
  uninstallPack,
} from '@/packs/packManager';
import { parseShuowenPlain } from '@/pages/EntryDetailPage';
import type {
  Entry,
  PackManifest,
  PackRegistry,
  Sense,
  Sentence,
  Wordbook,
} from '@/types/contracts';

const PUBLIC_PACKS_DIR = path.resolve(__dirname, '../../../public/packs');

async function readRealPackJson<T>(relPath: string): Promise<T> {
  const raw = await fs.readFile(path.join(PUBLIC_PACKS_DIR, relPath), 'utf8');
  return JSON.parse(raw) as T;
}

describe('Extra Shuowen Dict Pack, Search Ranking, FSRS Isolation & Reader Prefs', () => {
  it('routes large packs like extra-shuowen-dict-v1 through R2 CDN first with fallback', async () => {
    const registry = await readRealPackJson<PackRegistry>('registry.json');
    const extraPack = registry.packs.find((p) => p.pack_id === EXTRA_DICT_PACK_ID)!;
    const corePack = registry.packs.find((p) => p.pack_id === 'core-exam-v1')!;
    expect(extraPack).toBeDefined();
    expect(extraPack.pack_type).toBe('extra');

    const extraUrls = getPackBaseUrlsForItem(extraPack, undefined, {
      VITE_PACK_BASE_URL: 'https://sinodrill-edge.mteacase.dpdns.org/packs',
      BASE_URL: '/SinoDrill/',
    });
    expect(extraUrls[0]).toBe(DEFAULT_PACK_CDN_BASE_URL);
    expect(extraUrls).toContain('https://sinodrill-edge.mteacase.dpdns.org/packs');
    expect(extraUrls).toContain('/SinoDrill/packs');

    const coreUrls = getPackBaseUrlsForItem(corePack, undefined, {
      VITE_PACK_BASE_URL: 'https://sinodrill-edge.mteacase.dpdns.org/packs',
      BASE_URL: '/SinoDrill/',
    });
    expect(coreUrls[0]).toBe('https://sinodrill-edge.mteacase.dpdns.org/packs');
  });

  it('normalizes toneless pinyin (including U+0261 and ü/v/u) and parses Shuowen plain notes', async () => {
    expect(normalizePinyin('zhōnɡ')).toBe('zhong');
    expect(normalizePinyin('sānɡ')).toBe('sang');
    expect(normalizePinyin('lǚ')).toBe('lv lu');
    expect(tokenizePinyin(['yuè', 'shuō'])).toEqual(['yue', 'shuo']);

    const extraShard = await readRealPackJson<{ entries: Entry[] }>(
      'extra-shuowen-dict-v1/entries_01.json'
    );
    const yiEntry = extraShard.entries.find((e) => e.char === '一')!;
    expect(yiEntry).toBeDefined();
    expect(yiEntry.wordbook_ids).toEqual([]);
    expect(yiEntry.etymology_branches[0].seal_glyph_key).toBeNull();

    const parsed = parseShuowenPlain(yiEntry.etymology_branches[0].shuowen_plain);
    expect(parsed.fanqie).toBe('于悉切');
    expect(parsed.summaryText).toContain('部首：一');
    expect(parsed.duanNote).toContain('汉书曰');
  });

  it('strictly isolates extra-shuowen-dict-v1 from FSRS queue and ranks lexicon search accurately', async () => {
    const manifest = await readRealPackJson<PackManifest>('extra-shuowen-dict-v1/manifest.json');
    expect(manifest.counts.entries).toBeGreaterThanOrEqual(10075);

    const coreEntriesShard = await readRealPackJson<{ entries: Entry[] }>(
      'core-exam-v1/entries_01.json'
    );
    const coreWbShard = await readRealPackJson<{ wordbooks: Wordbook[] }>(
      'core-exam-v1/wordbooks.json'
    );
    const coreSentShard = await readRealPackJson<{ sentences: Sentence[] }>(
      'core-exam-v1/sentences_01.json'
    );
    const extraEntriesShard = await readRealPackJson<{ entries: Entry[] }>(
      'extra-shuowen-dict-v1/entries_01.json'
    );
    const extraSentShard = await readRealPackJson<{ sentences: Sentence[] }>(
      'extra-shuowen-dict-v1/sentences_01.json'
    );

    const testDb = new SinoDrillDB(`test-extra-dict-${Date.now()}`);
    await testDb.open();

    try {
      await ensureDefaultSettings(testDb);
      const wb = coreWbShard.wordbooks[0];
      const coreSample = coreEntriesShard.entries.slice(0, 12).map((e) => ({
        ...e,
        pack_id: 'core-exam-v1',
      }));
      const extraSample = extraEntriesShard.entries.slice(0, 40).map((e) => ({
        ...e,
        pack_id: EXTRA_DICT_PACK_ID,
      }));

      // Force one wordbook.entry_ids overlap check to prove wordbook_ids=[] isolation
      const injectedWordbook: Wordbook = {
        ...wb,
        pack_id: 'core-exam-v1',
        entry_ids: [coreSample[0].entry_id, extraSample[0].entry_id],
        drill_ids: [],
      };
      await testDb.wordbooks.put(injectedWordbook);
      await testDb.settings.update('user', { activeWordbookId: injectedWordbook.wordbook_id });

      const coreSenses: Sense[] = coreSample.flatMap((e) =>
        e.senses.map((s) => ({ ...s, entry_id: e.entry_id, pack_id: 'core-exam-v1' }))
      );
      const extraSenses: Sense[] = extraSample.flatMap((e) =>
        e.senses.map((s) => ({ ...s, entry_id: e.entry_id, pack_id: EXTRA_DICT_PACK_ID }))
      );

      await testDb.entries.bulkPut([...coreSample, ...extraSample]);
      await testDb.senses.bulkPut([...coreSenses, ...extraSenses]);
      await testDb.sentences.bulkPut([
        ...coreSentShard.sentences
          .filter((s) => coreSample.some((e) => e.entry_id === s.entry_id))
          .map((s) => ({ ...s, pack_id: 'core-exam-v1' })),
        ...extraSentShard.sentences
          .filter((s) => extraSample.some((e) => e.entry_id === s.entry_id))
          .map((s) => ({ ...s, pack_id: EXTRA_DICT_PACK_ID })),
      ]);

      await testDb.lexicon_index.bulkPut([
        ...coreSample.map((e) => buildLexiconIndexRecord(e, 'core-exam-v1')),
        ...extraSample.map((e) => buildLexiconIndexRecord(e, EXTRA_DICT_PACK_ID)),
      ]);

      await testDb.installed_packs.bulkPut([
        { pack_id: 'core-exam-v1', version: '1.0.0', installed_at: new Date().toISOString() },
        { pack_id: EXTRA_DICT_PACK_ID, version: '1.0.0', installed_at: new Date().toISOString() },
      ]);

      // 1. Verify FSRS queue NEVER contains any extra-shuowen-dict-v1 entry/sense
      const queueRes = await loadSessionQueue({
        wordbookId: injectedWordbook.wordbook_id,
        database: testDb,
      });
      const extraEntryIds = new Set(extraSample.map((e) => e.entry_id));
      expect(queueRes.stats.queue.length).toBeGreaterThan(0);
      expect(queueRes.stats.queue.every((q) => !extraEntryIds.has(q.entryId ?? ''))).toBe(true);

      // Direct engine defense-in-depth check
      const entriesById = new Map(
        [...coreSample, ...extraSample].map((e) => [e.entry_id, e])
      );
      const sensesByEntryId = new Map<string, Sense[]>();
      for (const s of [...coreSenses, ...extraSenses]) {
        const arr = sensesByEntryId.get(s.entry_id) ?? [];
        arr.push(s);
        sensesByEntryId.set(s.entry_id, arr);
      }
      const sentencesBySenseId = new Map<string, Sentence[]>();
      const allDbSents = await testDb.sentences.toArray();
      for (const sent of allDbSents) {
        const arr = sentencesBySenseId.get(sent.sense_id) ?? [];
        arr.push(sent);
        sentencesBySenseId.set(sent.sense_id, arr);
      }
      const directQueue = buildDailySessionQueue({
        wordbook: injectedWordbook,
        entriesById,
        sensesByEntryId,
        sentencesBySenseId,
        drillsById: new Map(),
        senseStatesById: new Map(),
        drillStatesById: new Map(),
        reviewLogs: [],
        dailyNewLimit: 50,
        dailyReviewLimit: 80,
        now: new Date(),
      });
      expect(directQueue.queue.every((q) => q.entryId === coreSample[0].entry_id)).toBe(true);

      // 2. Verify search ranking & toneless pinyin + radical + traditional lookup
      const counts = await getLexiconScopeCounts(testDb);
      expect(counts.core).toBe(coreSample.length);
      expect(counts.total).toBe(coreSample.length + extraSample.length);

      // Exact headword & core tier outrank Shuowen when empty query
      const defaultOrder = await searchLexicon({ query: '', database: testDb });
      expect(defaultOrder.items[0].source_tier).toBe(0);

      // Exact headword "一" beats anything else
      const exactRes = await searchLexicon({ query: '一', database: testDb });
      expect(exactRes.items[0].char).toBe('一');

      // Toneless ASCII pinyin "fou" or "yi" or traditional "業" matches extra entry
      const tradRes = await searchLexicon({ query: '業', database: testDb });
      expect(tradRes.items.some((r) => r.char === '业')).toBe(true);

      const radicalRes = await searchLexicon({ query: '丵', database: testDb });
      expect(radicalRes.items.some((r) => r.char === '业')).toBe(true);

      const lookupRes = await lookupCharEntries('一', testDb);
      expect(lookupRes[0].entry.entry_id).toBe('e_yi_4e00');

      // 3. Uninstalling extra dict keeps core entries + FSRS states intact
      await testDb.sense_states.put({
        sense_id: coreSenses[0].sense_id,
        state: 'Review',
        due: new Date().toISOString(),
        stability: 12,
        difficulty: 4,
        elapsed_days: 1,
        scheduled_days: 5,
        learning_steps: 0,
        reps: 2,
        lapses: 0,
        last_review: new Date().toISOString(),
        recent_sentence_ids: [],
      });

      await uninstallPack(testDb, EXTRA_DICT_PACK_ID);
      expect(await testDb.entries.count()).toBe(coreSample.length);
      expect(await testDb.lexicon_index.count()).toBe(coreSample.length);
      expect(await testDb.sense_states.count()).toBe(1);
    } finally {
      await testDb.delete();
    }
  });

  it('persists reader mode, font size bounds, and last passage id', () => {
    const store = new Map<string, string>();
    const memoryStorage: ReaderStorage = {
      getItem: (k) => store.get(k) ?? null,
      setItem: (k, v) => {
        store.set(k, v);
      },
    };

    setLastPassageId('p_g7a_yongxue', memoryStorage);
    expect(getLastPassageId(memoryStorage)).toBe('p_g7a_yongxue');

    setSavedReaderMode('cloze', memoryStorage);
    expect(getSavedReaderMode(memoryStorage)).toBe('cloze');
    setSavedReaderMode('plain', memoryStorage);
    expect(getSavedReaderMode(memoryStorage)).toBe('plain');

    expect(setSavedReaderFontSize(99, memoryStorage)).toBe(26);
    expect(getSavedReaderFontSize(memoryStorage)).toBe(26);
    expect(setSavedReaderFontSize(8, memoryStorage)).toBe(15);
    expect(getSavedReaderFontSize(memoryStorage)).toBe(15);
  });
});
