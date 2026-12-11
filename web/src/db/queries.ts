import { db, ensureDefaultSettings, type SinoDrillDB } from './schema';
import {
  fromTsFsrsCard,
  isMastered,
  previewAllRatings,
  toTsFsrsCard,
  type NumericRating,
} from '@/core/fsrs';
import { isAsciiPinyinQuery, tokenizePinyin } from '@/core/pinyin';
import {
  buildContextChoiceQuestion,
  buildDailySessionQueue,
  buildGrammarDrillQuestion,
  buildSameCharCompareQuestion,
  getStudyDayStart,
  selectSentenceForSense,
  updateRecentSentenceIds,
  type BuiltQuestion,
  type QueuedStudyItem,
  type QueueStats,
} from '@/core/quizEngine';
import { normalizeDisplayCjk } from '@/core/unicode';
import type {
  BookmarkRecord,
  DrillFsrsState,
  Entry,
  ExerciseMode,
  LexiconIndexRecord,
  ReviewLogRecord,
  Sense,
  SenseFsrsState,
  Sentence,
  Wordbook,
} from '@/types/contracts';

export interface WordbookSummary {
  wordbook: Wordbook;
  totalTargets: number;
  masteredCount: number;
  dueCount: number;
  newCount: number;
}

export async function getWordbookSummaries(
  database: SinoDrillDB = db
): Promise<WordbookSummary[]> {
  const wordbooks = await database.wordbooks.orderBy('order').toArray();
  const wbPackIds = Array.from(new Set(['core-exam-v1', ...wordbooks.map((w) => w.pack_id)]));

  const [senses, senseStates, drillStates] = await Promise.all([
    database.senses.where('pack_id').anyOf(wbPackIds).toArray(),
    database.sense_states.toArray(),
    database.drill_states.toArray(),
  ]);

  const sensesByEntry = new Map<string, Sense[]>();
  for (const s of senses) {
    const arr = sensesByEntry.get(s.entry_id) ?? [];
    arr.push(s);
    sensesByEntry.set(s.entry_id, arr);
  }
  const senseStateMap = new Map(senseStates.map((s) => [s.sense_id, s]));
  const drillStateMap = new Map(drillStates.map((d) => [d.drill_id, d]));
  const nowMs = Date.now();

  return wordbooks.map((wb) => {
    let totalTargets = 0;
    let masteredCount = 0;
    let dueCount = 0;
    let newCount = 0;

    for (const entryId of wb.entry_ids) {
      const entrySenses = sensesByEntry.get(entryId) ?? [];
      for (const sense of entrySenses) {
        totalTargets += 1;
        const st = senseStateMap.get(sense.sense_id);
        if (!st || st.state === 'New') {
          newCount += 1;
        } else {
          if (isMastered(st.state, st.stability)) masteredCount += 1;
          if (new Date(st.due).getTime() <= nowMs) dueCount += 1;
        }
      }
    }

    for (const drillId of wb.drill_ids) {
      totalTargets += 1;
      const st = drillStateMap.get(drillId);
      if (!st || st.state === 'New') {
        newCount += 1;
      } else {
        if (isMastered(st.state, st.stability)) masteredCount += 1;
        if (new Date(st.due).getTime() <= nowMs) dueCount += 1;
      }
    }

    return {
      wordbook: wb,
      totalTargets,
      masteredCount,
      dueCount,
      newCount,
    };
  });
}

export async function loadSessionQueue(options?: {
  wordbookId?: string;
  modeFilter?: 'mixed' | ExerciseMode;
  database?: SinoDrillDB;
}): Promise<{
  wordbook: Wordbook;
  stats: QueueStats;
}> {
  const database = options?.database ?? db;
  const settings = await ensureDefaultSettings(database);
  const targetWbId = options?.wordbookId || settings.activeWordbookId;
  let wordbook = await database.wordbooks.get(targetWbId);
  if (!wordbook) {
    const allWbs = await database.wordbooks.orderBy('order').toArray();
    wordbook = allWbs[0];
  }
  if (!wordbook) {
    throw new Error('尚未加载任何词书数据');
  }

  const now = new Date();
  const dayStartIso = getStudyDayStart(now).toISOString();

  // Dedicated grammar drill mode: if current wordbook has no drill_ids, use grammar wordbook / all drills
  let effectiveWordbook = wordbook;
  if (options?.modeFilter === 'grammar_drill' && wordbook.drill_ids.length === 0) {
    const grammarWb = await database.wordbooks.where('kind').equals('grammar_special').first();
    if (grammarWb) {
      effectiveWordbook = grammarWb;
    } else {
      const allDrills = await database.grammar_drills.toArray();
      effectiveWordbook = {
        ...wordbook,
        entry_ids: [],
        drill_ids: allDrills.map((d) => d.drill_id),
      };
    }
  }

  // Strictly isolate FSRS queue from extra-shuowen-dict-v1 (wordbook_ids = []):
  // load core-exam-v1 + explicitly referenced wordbook entries only, never scanning 10k extra entries.
  const wbEntryIds = effectiveWordbook.entry_ids;
  const [coreEntries, coreSenses, extraWbEntries, extraWbSenses, wbSentences, drills, senseStates, drillStates, recentLogs] =
    await Promise.all([
      database.entries.where('pack_id').equals('core-exam-v1').toArray(),
      database.senses.where('pack_id').equals('core-exam-v1').toArray(),
      wbEntryIds.length > 0
        ? database.entries.where('entry_id').anyOf(wbEntryIds).toArray()
        : Promise.resolve([]),
      wbEntryIds.length > 0
        ? database.senses.where('entry_id').anyOf(wbEntryIds).toArray()
        : Promise.resolve([]),
      wbEntryIds.length > 0
        ? database.sentences.where('entry_id').anyOf(wbEntryIds).toArray()
        : Promise.resolve([]),
      database.grammar_drills.toArray(),
      database.sense_states.toArray(),
      database.drill_states.toArray(),
      database.review_logs.where('reviewed_at').aboveOrEqual(dayStartIso).toArray(),
    ]);

  const entriesById = new Map<string, Entry>();
  for (const e of [...coreEntries, ...extraWbEntries]) {
    if (e.wordbook_ids.length > 0) {
      entriesById.set(e.entry_id, e);
    }
  }

  const sensesById = new Map<string, Sense>();
  for (const s of [...coreSenses, ...extraWbSenses]) {
    if (entriesById.has(s.entry_id)) {
      sensesById.set(s.sense_id, s);
    }
  }

  const sensesByEntryId = new Map<string, Sense[]>();
  for (const s of sensesById.values()) {
    const arr = sensesByEntryId.get(s.entry_id) ?? [];
    arr.push(s);
    sensesByEntryId.set(s.entry_id, arr);
  }

  const sentencesBySenseId = new Map<string, Sentence[]>();
  for (const sent of wbSentences) {
    if (!entriesById.has(sent.entry_id)) continue;
    const arr = sentencesBySenseId.get(sent.sense_id) ?? [];
    arr.push(sent);
    sentencesBySenseId.set(sent.sense_id, arr);
  }

  const drillsById = new Map(drills.map((d) => [d.drill_id, d]));
  const senseStatesById = new Map(senseStates.map((s) => [s.sense_id, s]));
  const drillStatesById = new Map(drillStates.map((d) => [d.drill_id, d]));

  const stats = buildDailySessionQueue({
    wordbook: effectiveWordbook,
    entriesById,
    sensesByEntryId,
    sentencesBySenseId,
    drillsById,
    senseStatesById,
    drillStatesById,
    reviewLogs: recentLogs,
    dailyNewLimit: settings.dailyNewLimit,
    dailyReviewLimit: settings.dailyReviewLimit,
    now,
  });

  if (options?.modeFilter && options.modeFilter !== 'mixed') {
    if (options.modeFilter === 'context_choice') {
      stats.queue = stats.queue
        .filter((q) => q.targetType === 'sense')
        .map((q) => ({ ...q, mode: 'context_choice' }));
    } else if (options.modeFilter === 'same_char_compare') {
      const compareItems: QueuedStudyItem[] = [];
      for (const q of stats.queue) {
        if (q.targetType !== 'sense' || !q.entryId) continue;
        const eSenses = sensesByEntryId.get(q.entryId) ?? [];
        const usableSenses = eSenses.filter(
          (s) => (sentencesBySenseId.get(s.sense_id)?.length ?? 0) > 0
        );
        const totalSents = eSenses.reduce(
          (acc, s) => acc + (sentencesBySenseId.get(s.sense_id)?.length ?? 0),
          0
        );
        if (usableSenses.length >= 2 && totalSents >= 2) {
          compareItems.push({ ...q, mode: 'same_char_compare' });
        }
      }
      stats.queue = compareItems;
    } else if (options.modeFilter === 'grammar_drill') {
      stats.queue = stats.queue.filter((q) => q.targetType === 'drill');
    }
  }

  return { wordbook: effectiveWordbook, stats };
}

export async function buildQuestionForQueuedItem(
  item: QueuedStudyItem,
  activeWordbook: Wordbook,
  database: SinoDrillDB = db
): Promise<BuiltQuestion | null> {
  if (item.targetType === 'drill') {
    const drill = await database.grammar_drills.get(item.targetId);
    if (!drill) return null;
    return buildGrammarDrillQuestion(drill);
  }

  const targetSense = await database.senses.get(item.targetId);
  if (!targetSense) return null;
  const entry = await database.entries.get(targetSense.entry_id);
  if (!entry || entry.wordbook_ids.length === 0) return null;

  const [sameEntrySenses, entrySentences, senseState] = await Promise.all([
    database.senses.where('entry_id').equals(entry.entry_id).toArray(),
    database.sentences.where('entry_id').equals(entry.entry_id).toArray(),
    database.sense_states.get(targetSense.sense_id),
  ]);

  const reps = senseState?.reps ?? 0;

  if (item.mode === 'same_char_compare') {
    const compareQ = buildSameCharCompareQuestion({
      entry,
      targetSense,
      entrySenses: sameEntrySenses,
      entrySentences,
      reps,
    });
    if (compareQ) return compareQ;
  }

  const senseSentences = entrySentences.filter((s) => s.sense_id === targetSense.sense_id);
  const chosenSentence = selectSentenceForSense({
    senseId: targetSense.sense_id,
    allSenseSentences: senseSentences,
    recentSentenceIds: senseState?.recent_sentence_ids ?? [],
    reps,
    activeWordbook,
  });
  if (!chosenSentence) return null;

  const conflictGroupSenses = targetSense.conflict_group
    ? await database.senses.where('conflict_group').equals(targetSense.conflict_group).toArray()
    : [];

  const wbEntrySet = new Set(activeWordbook.entry_ids);
  const distractorPackIds = Array.from(new Set(['core-exam-v1', activeWordbook.pack_id]));
  const allSenses = await database.senses.where('pack_id').anyOf(distractorPackIds).toArray();
  const wordbookSenses = allSenses.filter((s) => wbEntrySet.has(s.entry_id));

  // Build context-choice distractors strictly from core/wordbook senses (isolated from extra dict)
  return buildContextChoiceQuestion({
    entry,
    targetSense,
    sentence: chosenSentence,
    sameEntrySenses,
    conflictGroupSenses: conflictGroupSenses.filter((s) => s.pack_id !== 'extra-shuowen-dict-v1'),
    wordbookSenses,
    allSenses,
  });
}

export async function commitReview(params: {
  targetType: 'sense' | 'drill';
  targetId: string;
  exerciseMode: ExerciseMode;
  sentenceId?: string | null;
  rating: NumericRating;
  responseMs: number;
  usedHint: boolean;
  isCorrect: boolean;
  enableFuzz: boolean;
  database?: SinoDrillDB;
}): Promise<void> {
  const database = params.database ?? db;
  const now = new Date();
  const nowIso = now.toISOString();

  await database.transaction(
    'rw',
    [database.sense_states, database.drill_states, database.review_logs],
    async () => {
      if (params.targetType === 'sense') {
        const existing = await database.sense_states.get(params.targetId);
        const cardBefore = toTsFsrsCard(existing, now);
        const previews = previewAllRatings(existing, now, params.enableFuzz);
        const nextCard = previews[params.rating].card;
        const converted = fromTsFsrsCard(nextCard);

        const nextRecent = params.sentenceId
          ? updateRecentSentenceIds(existing?.recent_sentence_ids ?? [], params.sentenceId)
          : existing?.recent_sentence_ids ?? [];

        const nextState: SenseFsrsState = {
          sense_id: params.targetId,
          ...converted,
          recent_sentence_ids: nextRecent,
        };
        await database.sense_states.put(nextState);

        const log: ReviewLogRecord = {
          log_id: `log_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`,
          target_type: 'sense',
          target_id: params.targetId,
          exercise_mode: params.exerciseMode,
          sentence_id: params.sentenceId ?? null,
          rating: params.rating,
          state_before: existing?.state ?? 'New',
          due_before: existing?.due ?? cardBefore.due.toISOString(),
          stability_before: existing?.stability ?? 0,
          difficulty_before: existing?.difficulty ?? 0,
          elapsed_days: converted.elapsed_days,
          scheduled_days: converted.scheduled_days,
          response_ms: Math.min(60000, Math.max(0, Math.round(params.responseMs))),
          used_hint: params.usedHint,
          is_correct: params.isCorrect,
          reviewed_at: nowIso,
        };
        await database.review_logs.put(log);
      } else {
        const existing = await database.drill_states.get(params.targetId);
        const cardBefore = toTsFsrsCard(existing, now);
        const previews = previewAllRatings(existing, now, params.enableFuzz);
        const nextCard = previews[params.rating].card;
        const converted = fromTsFsrsCard(nextCard);

        const nextState: DrillFsrsState = {
          drill_id: params.targetId,
          ...converted,
        };
        await database.drill_states.put(nextState);

        const log: ReviewLogRecord = {
          log_id: `log_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`,
          target_type: 'drill',
          target_id: params.targetId,
          exercise_mode: 'grammar_drill',
          sentence_id: null,
          rating: params.rating,
          state_before: existing?.state ?? 'New',
          due_before: existing?.due ?? cardBefore.due.toISOString(),
          stability_before: existing?.stability ?? 0,
          difficulty_before: existing?.difficulty ?? 0,
          elapsed_days: converted.elapsed_days,
          scheduled_days: converted.scheduled_days,
          response_ms: Math.min(60000, Math.max(0, Math.round(params.responseMs))),
          used_hint: params.usedHint,
          is_correct: params.isCorrect,
          reviewed_at: nowIso,
        };
        await database.review_logs.put(log);
      }
    }
  );
}

export async function toggleBookmark(
  targetType: BookmarkRecord['target_type'],
  targetId: string,
  note?: string,
  database: SinoDrillDB = db
): Promise<boolean> {
  const existing = await database.bookmarks.get([targetType, targetId]);
  if (existing) {
    await database.bookmarks.delete([targetType, targetId]);
    return false;
  }
  await database.bookmarks.put({
    target_type: targetType,
    target_id: targetId,
    note,
    created_at: new Date().toISOString(),
  });
  return true;
}

export type LexiconScope = 'all' | 'core' | 'textbook' | 'shuowen';
export type LexiconCategoryFilter = 'all' | 'shici' | 'xuci' | 'compound';

export interface LexiconScopeCounts {
  total: number;
  core: number;
  textbook: number;
  shuowen: number;
}

export interface LexiconSearchResult {
  items: LexiconIndexRecord[];
  totalMatched: number;
  counts: LexiconScopeCounts;
}

export async function getLexiconScopeCounts(
  database: SinoDrillDB = db
): Promise<LexiconScopeCounts> {
  const [total, core, textbook, shuowen] = await Promise.all([
    database.lexicon_index.count(),
    database.lexicon_index.where('source_tier').equals(0).count(),
    database.lexicon_index.where('has_textbook_align').equals(1).count(),
    database.lexicon_index.where('source_tier').equals(2).count(),
  ]);
  return { total, core, textbook, shuowen };
}

/**
 * High-speed dictionary search across 10k+ entries supporting:
 * - Toneless ASCII pinyin (e.g. "yue", "lv" -> "lǚ")
 * - Radicals (both Kangxi-normalized and CJK)
 * - Simplified/traditional variants
 * - Gloss / textbook work titles
 * Ranked strictly: exact headword > core exam > textbook annotated > Shuowen full dict.
 */
export async function searchLexicon(params: {
  query: string;
  scope?: LexiconScope;
  category?: LexiconCategoryFilter;
  limit?: number;
  offset?: number;
  database?: SinoDrillDB;
}): Promise<LexiconSearchResult> {
  const database = params.database ?? db;
  const scope = params.scope ?? 'all';
  const category = params.category ?? 'all';
  const limit = Math.max(1, Math.min(200, params.limit ?? 60));
  const offset = Math.max(0, params.offset ?? 0);

  const [allRows, counts] = await Promise.all([
    database.lexicon_index.toArray(),
    getLexiconScopeCounts(database),
  ]);

  const rawQ = params.query.trim();
  const cleanQ = normalizeDisplayCjk(rawQ).trim();
  const qLower = rawQ.toLowerCase();
  const cleanQLower = cleanQ.toLowerCase();
  const asciiTokens = rawQ ? tokenizePinyin([rawQ]) : [];
  const asciiPrimary = asciiTokens[0] ?? '';
  const asciiMode = rawQ ? isAsciiPinyinQuery(rawQ) : false;

  const filteredByFacet = allRows.filter((row) => {
    if (scope === 'core' && row.source_tier !== 0) return false;
    if (scope === 'textbook' && row.has_textbook_align !== 1) return false;
    if (scope === 'shuowen' && row.source_tier !== 2) return false;
    if (category !== 'all' && row.category !== category) return false;
    return true;
  });

  if (!rawQ) {
    filteredByFacet.sort((a, b) => {
      if (a.source_tier !== b.source_tier) return a.source_tier - b.source_tier;
      if (a.has_textbook_align !== b.has_textbook_align) {
        return b.has_textbook_align - a.has_textbook_align;
      }
      if (a.total_senses !== b.total_senses) return b.total_senses - a.total_senses;
      return a.entry_id.localeCompare(b.entry_id);
    });
    return {
      items: filteredByFacet.slice(offset, offset + limit),
      totalMatched: filteredByFacet.length,
      counts,
    };
  }

  const scored: Array<{ row: LexiconIndexRecord; matchRank: number }> = [];

  for (const row of filteredByFacet) {
    const exactChar = row.char === rawQ || (cleanQ !== '' && row.char === cleanQ);
    if (exactChar) {
      scored.push({ row, matchRank: 0 });
      continue;
    }

    const exactTrad =
      row.trad_forms.includes(rawQ) || (cleanQ !== '' && row.trad_forms.includes(cleanQ));
    if (exactTrad) {
      scored.push({ row, matchRank: 1 });
      continue;
    }

    const exactRadical =
      row.radical !== '' && (row.radical === rawQ || (cleanQ !== '' && row.radical === cleanQ));
    const exactPinyin =
      asciiTokens.length > 0 && asciiTokens.some((t) => row.pinyin_norm_tokens.includes(t));
    if (exactPinyin || exactRadical) {
      scored.push({ row, matchRank: 2 });
      continue;
    }

    const prefixMatch =
      row.char.startsWith(rawQ) ||
      row.trad_forms.some((t) => t.startsWith(rawQ)) ||
      (asciiMode &&
        asciiPrimary.length > 0 &&
        row.pinyin_norm_tokens.some((p) => p.startsWith(asciiPrimary)));
    if (prefixMatch) {
      scored.push({ row, matchRank: 3 });
      continue;
    }

    const substrMatch =
      row.search_blob.includes(qLower) ||
      (cleanQLower !== '' && row.search_blob.includes(cleanQLower)) ||
      row.preview_glosses.some((g) => g.toLowerCase().includes(qLower));
    if (substrMatch) {
      scored.push({ row, matchRank: 4 });
    }
  }

  scored.sort((a, b) => {
    if (a.matchRank !== b.matchRank) return a.matchRank - b.matchRank;
    if (a.row.source_tier !== b.row.source_tier) return a.row.source_tier - b.row.source_tier;
    if (a.row.has_textbook_align !== b.row.has_textbook_align) {
      return b.row.has_textbook_align - a.row.has_textbook_align;
    }
    if (a.row.total_senses !== b.row.total_senses) return b.row.total_senses - a.row.total_senses;
    return a.row.entry_id.localeCompare(b.row.entry_id);
  });

  return {
    items: scored.slice(offset, offset + limit).map((x) => x.row),
    totalMatched: scored.length,
    counts,
  };
}

export async function lookupCharEntries(
  surface: string,
  database: SinoDrillDB = db
): Promise<Array<{ entry: Entry; sentences: Sentence[] }>> {
  const clean = surface.trim();
  if (!clean) return [];

  const [exactCharRows, exactTradRows] = await Promise.all([
    database.lexicon_index.where('char').equals(clean).toArray(),
    database.lexicon_index.where('trad_forms').equals(clean).toArray(),
  ]);

  const mergedMap = new Map<string, LexiconIndexRecord>();
  for (const r of [...exactCharRows, ...exactTradRows]) {
    mergedMap.set(r.entry_id, r);
  }
  const ranked = Array.from(mergedMap.values())
    .sort((a, b) => {
      if (a.char === clean && b.char !== clean) return -1;
      if (b.char === clean && a.char !== clean) return 1;
      if (a.source_tier !== b.source_tier) return a.source_tier - b.source_tier;
      return b.total_senses - a.total_senses;
    })
    .slice(0, 3);

  const results: Array<{ entry: Entry; sentences: Sentence[] }> = [];
  for (const idx of ranked) {
    const [entry, sentences] = await Promise.all([
      database.entries.get(idx.entry_id),
      database.sentences.where('entry_id').equals(idx.entry_id).toArray(),
    ]);
    if (entry) {
      results.push({ entry, sentences });
    }
  }
  return results;
}

export async function getWordbookPreviewEntries(
  entryIds: string[],
  database: SinoDrillDB = db
): Promise<LexiconIndexRecord[]> {
  if (entryIds.length === 0) return [];
  const rows = await database.lexicon_index.where('entry_id').anyOf(entryIds).toArray();
  const orderMap = new Map<string, number>();
  entryIds.forEach((id, i) => orderMap.set(id, i));
  return rows.sort((a, b) => (orderMap.get(a.entry_id) ?? 0) - (orderMap.get(b.entry_id) ?? 0));
}
