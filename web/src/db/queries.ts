import { getCachedLexiconRows } from './lexiconCache';
import { db, ensureDefaultSettings, type SinoDrillDB } from './schema';
import type { Card } from 'ts-fsrs';

function generateLogId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return `log_${crypto.randomUUID()}`;
  }
  return `log_${Date.now()}_${Math.random().toString(36).slice(2, 10)}`;
}
import {
  computeStudyLearnSchedule,
  fromTsFsrsCard,
  getShanghaiStudyDayKey,
  isMastered,
  previewAllRatings,
  toTsFsrsCard,
  type NumericRating,
} from '@/core/fsrs';
import {
  computeBadgeMetricsFromState,
  type BadgeMetrics,
} from '@/core/badgeLoader';
import { filterDrillsByScope } from '@/core/examScope';
import { isAsciiPinyinQuery, tokenizePinyin } from '@/core/pinyin';
import {
  evaluateMistakeStatus,
  type MistakeStatus,
} from '@/core/mistakesAndCountdown';
import {
  buildContextChoiceQuestion,
  buildDailySessionQueue,
  buildExamDrillSessionQueue,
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
  CultureCategory,
  CultureDrill,
  DictationDrill,
  DrillFsrsState,
  Entry,
  ExamScopePref,
  ExerciseMode,
  GrammarDrill,
  LexiconIndexRecord,
  MixedSessionModule,
  PunctuationDrill,
  ReviewLogExerciseMode,
  ReviewLogRecord,
  Sense,
  SenseFsrsState,
  Sentence,
  TranslationDrill,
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

export function resolveGrammarWordbookFallback(
  activeWordbook: Wordbook,
  installedWordbooks: Wordbook[]
): { wordbook: Wordbook | null; fallbackTriggered: boolean } {
  if (activeWordbook.drill_ids.length > 0) {
    return { wordbook: activeWordbook, fallbackTriggered: false };
  }
  const sameStage = installedWordbooks.find(
    (w) => w.drill_ids.length > 0 && w.stage === activeWordbook.stage
  );
  if (sameStage) {
    return { wordbook: sameStage, fallbackTriggered: true };
  }
  const anyGrammar = installedWordbooks.find((w) => w.drill_ids.length > 0);
  if (anyGrammar) {
    return { wordbook: anyGrammar, fallbackTriggered: true };
  }
  return { wordbook: null, fallbackTriggered: true };
}

export async function loadSessionQueue(options?: {
  wordbookId?: string;
  modeFilter?: 'mixed' | ExerciseMode;
  database?: SinoDrillDB;
}): Promise<{
  wordbook: Wordbook;
  stats: QueueStats;
  autoSwitchedToGrammarWordbook: boolean;
}> {
  const database = options?.database ?? db;
  const settings = await ensureDefaultSettings(database);
  const targetWbId = options?.wordbookId || settings.activeWordbookId;
  const allWbs = await database.wordbooks.orderBy('order').toArray();
  let wordbook = allWbs.find((w) => w.wordbook_id === targetWbId) ?? allWbs[0];
  if (!wordbook) {
    throw new Error('尚未加载任何词书数据');
  }

  const now = new Date();
  const dayStartIso = getStudyDayStart(now).toISOString();

  // Dedicated grammar drill mode: if current wordbook has no drill_ids, auto-switch to grammar wordbook / all drills
  let effectiveWordbook = wordbook;
  let autoSwitchedToGrammarWordbook = false;
  if (options?.modeFilter === 'grammar_drill' && wordbook.drill_ids.length === 0) {
    const resolved = resolveGrammarWordbookFallback(wordbook, allWbs);
    autoSwitchedToGrammarWordbook = resolved.fallbackTriggered;
    if (resolved.wordbook) {
      effectiveWordbook = resolved.wordbook;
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
    modeFilter: options?.modeFilter,
  });

  return {
    wordbook: effectiveWordbook,
    stats,
    autoSwitchedToGrammarWordbook,
  };
}

export async function buildQuestionForQueuedItem(
  item: QueuedStudyItem,
  activeWordbook: Wordbook | null | undefined,
  database: SinoDrillDB = db
): Promise<BuiltQuestion | null> {
  if (item.targetType === 'drill') {
    if (item.mode === 'punctuation_drill' || item.targetId.startsWith('d_punct_')) {
      const drill = await database.punctuation_drills.get(item.targetId);
      return drill ? { mode: 'punctuation_drill', drill } : null;
    }
    if (item.mode === 'dictation_drill' || item.targetId.startsWith('d_dict_')) {
      const drill = await database.dictation_drills.get(item.targetId);
      return drill ? { mode: 'dictation_drill', drill } : null;
    }
    if (item.mode === 'translation_drill' || item.targetId.startsWith('d_trans_')) {
      const drill = await database.translation_drills.get(item.targetId);
      return drill ? { mode: 'translation_drill', drill } : null;
    }
    if (item.mode === 'culture_drill' || item.targetId.startsWith('d_cult_')) {
      const drill = await database.culture_drills.get(item.targetId);
      return drill ? { mode: 'culture_drill', drill } : null;
    }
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
    activeWordbook: activeWordbook ?? undefined,
  });
  if (!chosenSentence) return null;

  const conflictGroupSenses = targetSense.conflict_group
    ? await database.senses.where('conflict_group').equals(targetSense.conflict_group).toArray()
    : [];

  const wbEntrySet = new Set(activeWordbook?.entry_ids ?? []);
  const distractorPackIds = Array.from(
    new Set(['core-exam-v1', ...(activeWordbook?.pack_id ? [activeWordbook.pack_id] : [])])
  );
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
  exerciseMode: ReviewLogExerciseMode;
  sentenceId?: string | null;
  rating: NumericRating;
  responseMs: number;
  usedHint: boolean;
  isCorrect: boolean;
  enableFuzz: boolean;
  previewCard?: Card;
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
        const nextCard =
          params.previewCard ??
          previewAllRatings(existing, now, params.enableFuzz)[params.rating].card;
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
          log_id: generateLogId(),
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
        const nextCard =
          params.previewCard ??
          previewAllRatings(existing, now, params.enableFuzz)[params.rating].card;
        const converted = fromTsFsrsCard(nextCard);

        const nextState: DrillFsrsState = {
          drill_id: params.targetId,
          ...converted,
        };
        await database.drill_states.put(nextState);

        const log: ReviewLogRecord = {
          log_id: generateLogId(),
          target_type: 'drill',
          target_id: params.targetId,
          exercise_mode: params.exerciseMode,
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

  const { rows: allRows, counts } = await getCachedLexiconRows(database);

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

    const substrMatch = asciiMode
      ? row.preview_glosses.some((g) => g.toLowerCase().includes(qLower))
      : row.search_blob.includes(qLower) ||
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

export async function loadExamDrillQueue(options: {
  mode: 'punctuation_drill' | 'dictation_drill' | 'translation_drill' | 'culture_drill';
  genre?: 'all' | 'prose' | 'poetry';
  scopePref?: ExamScopePref;
  activeWordbookStage?: 'junior' | 'senior' | 'all';
  database?: SinoDrillDB;
}): Promise<{
  packInstalled: boolean;
  totalInPack: number;
  totalAvailable: number;
  stats: QueueStats;
}> {
  const database = options.database ?? db;
  const settings = await ensureDefaultSettings(database);
  const now = new Date();
  const dayStartIso = getStudyDayStart(now).toISOString();

  let activeStage = options.activeWordbookStage;
  if (!activeStage) {
    const wb = await database.wordbooks.get(settings.activeWordbookId);
    activeStage = wb?.stage ?? 'all';
  }
  const storedPref = settings.examScopes?.[options.mode];
  const effectivePref: ExamScopePref | undefined = options.scopePref
    ? options.scopePref
    : options.genre
      ? { stage: storedPref?.stage ?? 'auto', scope: storedPref?.scope ?? 'all', genre: options.genre }
      : storedPref;

  const [rawDrills, drillStates, recentLogs] = await Promise.all([
    options.mode === 'punctuation_drill'
      ? database.punctuation_drills.toArray()
      : options.mode === 'dictation_drill'
        ? database.dictation_drills.toArray()
        : options.mode === 'translation_drill'
          ? database.translation_drills.toArray()
          : database.culture_drills.toArray(),
    database.drill_states.toArray(),
    database.review_logs.where('reviewed_at').aboveOrEqual(dayStartIso).toArray(),
  ]);

  const candidates = rawDrills.map((d) => ({
    drill_id: d.drill_id,
    stage_tags: d.stage_tags,
    is_textbook: d.source.is_textbook,
    textbook_volume: d.source.textbook_volume ?? null,
    category: 'category' in d ? d.category : undefined,
    genre: 'genre' in d ? d.genre : undefined,
  }));

  const matchedIds = filterDrillsByScope(candidates, effectivePref, activeStage).map(
    (d) => d.drill_id
  );

  const drillStatesById = new Map(drillStates.map((d) => [d.drill_id, d]));
  const stats = buildExamDrillSessionQueue({
    mode: options.mode,
    drillIds: matchedIds,
    drillStatesById,
    reviewLogs: recentLogs,
    dailyNewLimit: settings.dailyNewLimit,
    dailyReviewLimit: settings.dailyReviewLimit,
    now,
  });

  return {
    packInstalled: rawDrills.length > 0,
    totalInPack: rawDrills.length,
    totalAvailable: matchedIds.length,
    stats,
  };
}

export async function loadComprehensiveSessionQueue(options?: {
  wordbookId?: string;
  modules?: MixedSessionModule[];
  perModeLimit?: number;
  database?: SinoDrillDB;
}): Promise<{
  wordbook: Wordbook;
  stats: QueueStats;
  mixedCounts: Record<string, number>;
}> {
  const database = options?.database ?? db;
  const settings = await ensureDefaultSettings(database);
  const modules: MixedSessionModule[] =
    options?.modules ?? settings.mixedSessionModules ?? ['vocab_core'];
  const perModeLimit = Math.max(
    1,
    Math.min(15, options?.perModeLimit ?? settings.dailyMixedExamPerMode ?? 3)
  );

  const vocabRes = await loadSessionQueue({
    wordbookId: options?.wordbookId,
    modeFilter: 'mixed',
    database,
  });

  const includeVocab = modules.includes('vocab_core');
  const mixedCounts: Record<string, number> = {
    vocab_core: includeVocab ? vocabRes.stats.queue.length : 0,
  };

  const baseQueue = includeVocab ? [...vocabRes.stats.queue] : [];
  const examItems: QueuedStudyItem[] = [];
  let examTodayNewDone = 0;
  let examTodayReviewDone = 0;

  for (const mod of modules) {
    if (mod === 'vocab_core') continue;
    const res = await loadExamDrillQueue({
      mode: mod,
      activeWordbookStage: vocabRes.wordbook.stage,
      database,
    });
    const picked = res.stats.queue.slice(0, perModeLimit);
    mixedCounts[mod] = picked.length;
    examItems.push(...picked);
    examTodayNewDone += res.stats.todayNewDone;
    examTodayReviewDone += res.stats.todayReviewDone;
  }

  // Smoothly interleave exam drills after priority reviews
  const priorityReviews = baseQueue.filter((i) => i.bucket !== 'new');
  const newVocab = baseQueue.filter((i) => i.bucket === 'new');
  const interleavedTail: QueuedStudyItem[] = [];
  const maxLen = Math.max(newVocab.length, examItems.length);
  for (let i = 0; i < maxLen; i += 1) {
    if (i < newVocab.length) interleavedTail.push(newVocab[i]);
    if (i < examItems.length) interleavedTail.push(examItems[i]);
  }

  const examDueLearning = examItems.filter((i) => i.bucket === 'learning').length;
  const examDueReview = examItems.filter((i) => i.bucket === 'review').length;
  const examNewRemaining = examItems.filter((i) => i.bucket === 'new').length;

  const combinedStats: QueueStats = includeVocab
    ? {
        dueLearning: vocabRes.stats.dueLearning + examDueLearning,
        dueReview: vocabRes.stats.dueReview + examDueReview,
        newRemaining: vocabRes.stats.newRemaining + examNewRemaining,
        todayNewDone: vocabRes.stats.todayNewDone + examTodayNewDone,
        todayReviewDone: vocabRes.stats.todayReviewDone + examTodayReviewDone,
        queue: [...priorityReviews, ...interleavedTail],
      }
    : {
        dueLearning: examDueLearning,
        dueReview: examDueReview,
        newRemaining: examNewRemaining,
        todayNewDone: examTodayNewDone,
        todayReviewDone: examTodayReviewDone,
        queue: [...priorityReviews, ...interleavedTail],
      };

  return {
    wordbook: vocabRes.wordbook,
    stats: combinedStats,
    mixedCounts,
  };
}

export type MistakeFilterCategory =
  | 'all'
  | 'vocab'
  | 'grammar'
  | 'punctuation'
  | 'dictation'
  | 'translation'
  | 'culture';

export interface MistakeNotebookEntry {
  targetType: 'sense' | 'drill';
  targetId: string;
  exerciseMode: ExerciseMode;
  status: Exclude<MistakeStatus, 'none'>;
  active: boolean;
  lapses: number;
  wrongCount: number;
  latestReviewedAt: string | null;
  title: string;
  subtitle: string;
  entryId?: string;
}

export interface ErrorDiagnosisSummary {
  activeCount: number;
  resolvedCount: number;
  modeCounts: Record<ExerciseMode, number>;
  weakGrammarTags: Array<{ tag: string; count: number }>;
  missedErrorProneBlanks: Array<{ char: string; tip: string; work: string; count: number }>;
}

export interface MistakeNotebookData {
  items: MistakeNotebookEntry[];
  diagnosis: ErrorDiagnosisSummary;
}

function inferDrillMode(
  drillId: string,
  logs: ReviewLogRecord[]
):
  | 'grammar_drill'
  | 'punctuation_drill'
  | 'dictation_drill'
  | 'translation_drill'
  | 'culture_drill' {
  if (drillId.startsWith('d_punct_')) return 'punctuation_drill';
  if (drillId.startsWith('d_dict_')) return 'dictation_drill';
  if (drillId.startsWith('d_trans_')) return 'translation_drill';
  if (drillId.startsWith('d_cult_')) return 'culture_drill';
  for (let i = logs.length - 1; i >= 0; i -= 1) {
    const m = logs[i].exercise_mode;
    if (
      m === 'punctuation_drill' ||
      m === 'dictation_drill' ||
      m === 'translation_drill' ||
      m === 'culture_drill' ||
      m === 'grammar_drill'
    ) {
      return m;
    }
  }
  return 'grammar_drill';
}

export function matchesMistakeCategory(
  mode: ExerciseMode,
  filter: MistakeFilterCategory
): boolean {
  if (filter === 'all') return true;
  if (filter === 'vocab') return mode === 'context_choice' || mode === 'same_char_compare';
  if (filter === 'grammar') return mode === 'grammar_drill';
  if (filter === 'punctuation') return mode === 'punctuation_drill';
  if (filter === 'dictation') return mode === 'dictation_drill';
  if (filter === 'translation') return mode === 'translation_drill';
  if (filter === 'culture') return mode === 'culture_drill';
  return true;
}

export async function loadMistakeNotebookData(
  database: SinoDrillDB = db
): Promise<MistakeNotebookData> {
  // Phase 1: read only compact state/log tables to identify actual mistake candidates
  const [senseStates, drillStates, reviewLogs] = await Promise.all([
    database.sense_states.toArray(),
    database.drill_states.toArray(),
    database.review_logs.toArray(),
  ]);

  const senseStateMap = new Map(senseStates.map((s) => [s.sense_id, s]));
  const drillStateMap = new Map(drillStates.map((d) => [d.drill_id, d]));

  const logsByTargetKey = new Map<string, ReviewLogRecord[]>();
  for (const log of reviewLogs) {
    if (log.exercise_mode === 'study_learn') continue;
    const key = `${log.target_type}:${log.target_id}`;
    const arr = logsByTargetKey.get(key) ?? [];
    arr.push(log);
    logsByTargetKey.set(key, arr);
  }

  const allTargetKeys = new Set<string>(logsByTargetKey.keys());
  for (const st of senseStates) {
    allTargetKeys.add(`sense:${st.sense_id}`);
  }
  for (const st of drillStates) {
    allTargetKeys.add(`drill:${st.drill_id}`);
  }

  const candidateEvaluations: Array<{
    targetType: 'sense' | 'drill';
    targetId: string;
    logs: ReviewLogRecord[];
    lapses: number;
    evalRes: ReturnType<typeof evaluateMistakeStatus>;
    wrongLogs: ReviewLogRecord[];
    sortedLogs: ReviewLogRecord[];
    latestWrong?: ReviewLogRecord;
    latestLog?: ReviewLogRecord;
    exerciseMode: ExerciseMode;
  }> = [];

  const neededSenseIds = new Set<string>();
  const neededGrammarIds = new Set<string>();
  const neededPunctIds = new Set<string>();
  const neededDictIds = new Set<string>();
  const neededTransIds = new Set<string>();
  const neededCultIds = new Set<string>();
  const neededSentenceIds = new Set<string>();

  for (const key of allTargetKeys) {
    const colonIdx = key.indexOf(':');
    const targetType = key.slice(0, colonIdx) as 'sense' | 'drill';
    const targetId = key.slice(colonIdx + 1);
    const logs = logsByTargetKey.get(key) ?? [];
    const lapses =
      targetType === 'sense'
        ? senseStateMap.get(targetId)?.lapses ?? 0
        : drillStateMap.get(targetId)?.lapses ?? 0;

    const evalRes = evaluateMistakeStatus(lapses, logs);
    if (evalRes.status === 'none') continue;

    const wrongLogs = logs.filter((l) => !l.is_correct);
    const sortedLogs = [...logs].sort(
      (a, b) => new Date(a.reviewed_at).getTime() - new Date(b.reviewed_at).getTime()
    );
    const latestWrong = [...wrongLogs].sort(
      (a, b) => new Date(b.reviewed_at).getTime() - new Date(a.reviewed_at).getTime()
    )[0];
    const latestLog = sortedLogs[sortedLogs.length - 1];

    let exerciseMode: ExerciseMode;
    if (targetType === 'sense') {
      const m = latestWrong?.exercise_mode ?? latestLog?.exercise_mode;
      exerciseMode = m === 'same_char_compare' ? 'same_char_compare' : 'context_choice';
      neededSenseIds.add(targetId);
      for (const wLog of wrongLogs) {
        if (wLog.sentence_id) neededSentenceIds.add(wLog.sentence_id);
      }
    } else {
      exerciseMode = inferDrillMode(targetId, sortedLogs);
      if (exerciseMode === 'punctuation_drill') neededPunctIds.add(targetId);
      else if (exerciseMode === 'dictation_drill') neededDictIds.add(targetId);
      else if (exerciseMode === 'translation_drill') neededTransIds.add(targetId);
      else if (exerciseMode === 'culture_drill') neededCultIds.add(targetId);
      else neededGrammarIds.add(targetId);
    }

    candidateEvaluations.push({
      targetType,
      targetId,
      logs,
      lapses,
      evalRes,
      wrongLogs,
      sortedLogs,
      latestWrong,
      latestLog,
      exerciseMode,
    });
  }

  // Phase 2: fetch ONLY referenced rows by primary key (eliminates 8 full content table scans)
  const [
    sensesRaw,
    grammarRaw,
    punctRaw,
    dictRaw,
    transRaw,
    cultRaw,
    sentencesRaw,
  ] = await Promise.all([
    neededSenseIds.size ? database.senses.bulkGet(Array.from(neededSenseIds)) : Promise.resolve([]),
    neededGrammarIds.size ? database.grammar_drills.bulkGet(Array.from(neededGrammarIds)) : Promise.resolve([]),
    neededPunctIds.size ? database.punctuation_drills.bulkGet(Array.from(neededPunctIds)) : Promise.resolve([]),
    neededDictIds.size ? database.dictation_drills.bulkGet(Array.from(neededDictIds)) : Promise.resolve([]),
    neededTransIds.size ? database.translation_drills.bulkGet(Array.from(neededTransIds)) : Promise.resolve([]),
    neededCultIds.size ? database.culture_drills.bulkGet(Array.from(neededCultIds)) : Promise.resolve([]),
    neededSentenceIds.size ? database.sentences.bulkGet(Array.from(neededSentenceIds)) : Promise.resolve([]),
  ]);

  const senseMap = new Map<string, Sense>();
  for (const s of sensesRaw) {
    if (s) senseMap.set(s.sense_id, s);
  }
  const neededEntryIds = new Set<string>();
  for (const s of senseMap.values()) neededEntryIds.add(s.entry_id);
  const entriesRaw = neededEntryIds.size
    ? await database.entries.bulkGet(Array.from(neededEntryIds))
    : [];
  const entryMap = new Map<string, Entry>();
  for (const e of entriesRaw) {
    if (e) entryMap.set(e.entry_id, e);
  }
  const grammarMap = new Map<string, GrammarDrill>();
  for (const d of grammarRaw) {
    if (d) grammarMap.set(d.drill_id, d);
  }
  const punctMap = new Map<string, PunctuationDrill>();
  for (const d of punctRaw) {
    if (d) punctMap.set(d.drill_id, d);
  }
  const dictMap = new Map<string, DictationDrill>();
  for (const d of dictRaw) {
    if (d) dictMap.set(d.drill_id, d);
  }
  const transMap = new Map<string, TranslationDrill>();
  for (const d of transRaw) {
    if (d) transMap.set(d.drill_id, d);
  }
  const cultMap = new Map<string, CultureDrill>();
  for (const d of cultRaw) {
    if (d) cultMap.set(d.drill_id, d);
  }
  const sentenceMap = new Map<string, Sentence>();
  for (const s of sentencesRaw) {
    if (s) sentenceMap.set(s.sentence_id, s);
  }

  const items: MistakeNotebookEntry[] = [];
  const modeCounts: Record<ExerciseMode, number> = {
    context_choice: 0,
    same_char_compare: 0,
    grammar_drill: 0,
    punctuation_drill: 0,
    dictation_drill: 0,
    translation_drill: 0,
    culture_drill: 0,
  };
  const grammarTagCounter = new Map<string, number>();
  const blankCounter = new Map<string, { char: string; tip: string; work: string; count: number }>();

  for (const cand of candidateEvaluations) {
    const { targetType, targetId, lapses, evalRes, wrongLogs, exerciseMode } = cand;
    const wrongCount = Math.max(wrongLogs.length, lapses);

    let title = targetId;
    let subtitle = '';
    let entryId: string | undefined;
    if (targetType === 'sense') {
      const sense = senseMap.get(targetId);
      const entry = sense ? entryMap.get(sense.entry_id) : undefined;
      entryId = entry?.entry_id;
      title = entry ? `「${entry.char}」[${sense?.pos ?? ''}] ${sense?.gloss ?? ''}` : '已学义项（离线词库未安装）';
      subtitle = sense ? `${sense.pinyin}${sense.mnemonic_tip ? ` · ${sense.mnemonic_tip}` : ''}` : '安装对应词库后即可查看释义';
    } else {
      if (exerciseMode === 'punctuation_drill') {
        const d = punctMap.get(targetId);
        title = d ? d.punctuated_text : '已练断句题（专项包未安装）';
        subtitle = d ? `《${d.source.work}》 · 文言断句` : '下载断句与默写包后可查看';
      } else if (exerciseMode === 'dictation_drill') {
        const d = dictMap.get(targetId);
        title = d ? d.quote_text : '已练默写题（专项包未安装）';
        subtitle = d ? `《${d.source.work}》 · 名句默写` : '下载断句与默写包后可查看';
      } else if (exerciseMode === 'translation_drill') {
        const d = transMap.get(targetId);
        title = d ? d.source_text : '已练翻译题（专项包未安装）';
        subtitle = d ? `《${d.source.work}》 · 句子翻译` : '下载翻译与常识包后可查看';
      } else if (exerciseMode === 'culture_drill') {
        const d = cultMap.get(targetId);
        title = d ? d.term : '已练文化常识（专项包未安装）';
        subtitle = d ? `${d.summary}` : '下载翻译与常识包后可查看';
      } else {
        const d = grammarMap.get(targetId);
        entryId = d?.entry_id ?? undefined;
        title = d ? `${d.prompt_sentence}` : '已练语法题';
        subtitle = d ? `《${d.source_work}》 · ${d.question}` : '安装基础词库后可查看';
      }
    }

    if (evalRes.active) {
      modeCounts[exerciseMode] += 1;

      if (targetType === 'sense') {
        const sense = senseMap.get(targetId);
        for (const tag of sense?.grammar_tags ?? []) {
          grammarTagCounter.set(tag, (grammarTagCounter.get(tag) ?? 0) + wrongCount);
        }
        for (const wLog of wrongLogs) {
          if (wLog.sentence_id) {
            const sent = sentenceMap.get(wLog.sentence_id);
            for (const tag of sent?.grammar_tags ?? []) {
              grammarTagCounter.set(tag, (grammarTagCounter.get(tag) ?? 0) + 1);
            }
          }
        }
      } else if (exerciseMode === 'grammar_drill') {
        const gd = grammarMap.get(targetId);
        if (gd?.sub_type) {
          grammarTagCounter.set(gd.sub_type, (grammarTagCounter.get(gd.sub_type) ?? 0) + wrongCount);
        }
      } else if (exerciseMode === 'dictation_drill') {
        const dd = dictMap.get(targetId);
        if (dd) {
          for (const blank of dd.error_prone_blanks) {
            const bKey = `${blank.char}:${dd.source.work}`;
            const cur = blankCounter.get(bKey);
            if (cur) {
              cur.count += wrongCount;
            } else {
              blankCounter.set(bKey, {
                char: blank.char,
                tip: blank.tip,
                work: dd.source.work,
                count: wrongCount,
              });
            }
          }
        }
      }
    }

    items.push({
      targetType,
      targetId,
      exerciseMode,
      status: evalRes.status === 'resolved' ? 'resolved' : 'active',
      active: evalRes.active,
      lapses,
      wrongCount,
      latestReviewedAt: evalRes.latestReviewedAt,
      title,
      subtitle,
      entryId,
    });
  }

  items.sort((a, b) => {
    if (a.active !== b.active) return a.active ? -1 : 1;
    if (a.lapses !== b.lapses) return b.lapses - a.lapses;
    const ta = a.latestReviewedAt ? new Date(a.latestReviewedAt).getTime() : 0;
    const tb = b.latestReviewedAt ? new Date(b.latestReviewedAt).getTime() : 0;
    return tb - ta;
  });

  const weakGrammarTags = Array.from(grammarTagCounter.entries())
    .map(([tag, count]) => ({ tag, count }))
    .sort((a, b) => b.count - a.count)
    .slice(0, 6);

  const missedErrorProneBlanks = Array.from(blankCounter.values())
    .sort((a, b) => b.count - a.count)
    .slice(0, 6);

  return {
    items,
    diagnosis: {
      activeCount: items.filter((i) => i.active).length,
      resolvedCount: items.filter((i) => i.status === 'resolved').length,
      modeCounts,
      weakGrammarTags,
      missedErrorProneBlanks,
    },
  };
}

export async function loadMistakeRetestQueue(options?: {
  filter?: MistakeFilterCategory;
  database?: SinoDrillDB;
}): Promise<QueuedStudyItem[]> {
  const database = options?.database ?? db;
  const filter = options?.filter ?? 'all';
  const { items } = await loadMistakeNotebookData(database);

  const activeItems = items
    .filter((i) => i.active && matchesMistakeCategory(i.exerciseMode, filter))
    .sort((a, b) => {
      if (a.lapses !== b.lapses) return b.lapses - a.lapses;
      const ta = a.latestReviewedAt ? new Date(a.latestReviewedAt).getTime() : 0;
      const tb = b.latestReviewedAt ? new Date(b.latestReviewedAt).getTime() : 0;
      return tb - ta;
    });

  const queue: QueuedStudyItem[] = [];
  for (const item of activeItems) {
    if (item.targetType === 'sense') {
      const sense = await database.senses.get(item.targetId);
      const entry = sense ? await database.entries.get(sense.entry_id) : undefined;
      if (!entry || entry.wordbook_ids.length === 0) continue;
      queue.push({
        targetType: 'sense',
        targetId: item.targetId,
        entryId: entry.entry_id,
        bucket: 'learning',
        mode: item.exerciseMode,
      });
    } else {
      const exists =
        item.exerciseMode === 'punctuation_drill'
          ? Boolean(await database.punctuation_drills.get(item.targetId))
          : item.exerciseMode === 'dictation_drill'
            ? Boolean(await database.dictation_drills.get(item.targetId))
            : item.exerciseMode === 'translation_drill'
              ? Boolean(await database.translation_drills.get(item.targetId))
              : item.exerciseMode === 'culture_drill'
                ? Boolean(await database.culture_drills.get(item.targetId))
                : Boolean(await database.grammar_drills.get(item.targetId));
      if (!exists) continue;
      queue.push({
        targetType: 'drill',
        targetId: item.targetId,
        entryId: item.entryId,
        bucket: 'learning',
        mode: item.exerciseMode,
      });
    }
  }
  return queue;
}

export async function loadBookmarkReviewQueue(
  database: SinoDrillDB = db
): Promise<QueuedStudyItem[]> {
  const bookmarks = await database.bookmarks.orderBy('created_at').reverse().toArray();
  const queue: QueuedStudyItem[] = [];
  const seenKeys = new Set<string>();

  for (const bm of bookmarks) {
    if (bm.target_type === 'sense') {
      const sense = await database.senses.get(bm.target_id);
      const entry = sense ? await database.entries.get(sense.entry_id) : undefined;
      if (!sense || !entry || entry.wordbook_ids.length === 0) continue;
      const sents = await database.sentences.where('sense_id').equals(sense.sense_id).count();
      if (sents === 0) continue;
      const key = `sense:${sense.sense_id}`;
      if (!seenKeys.has(key)) {
        seenKeys.add(key);
        queue.push({
          targetType: 'sense',
          targetId: sense.sense_id,
          entryId: entry.entry_id,
          bucket: 'review',
          mode: 'context_choice',
        });
      }
    } else if (bm.target_type === 'entry') {
      const entry = await database.entries.get(bm.target_id);
      if (!entry || entry.wordbook_ids.length === 0) continue;
      const senses = await database.senses.where('entry_id').equals(entry.entry_id).toArray();
      for (const s of senses) {
        const sents = await database.sentences.where('sense_id').equals(s.sense_id).count();
        if (sents === 0) continue;
        const key = `sense:${s.sense_id}`;
        if (!seenKeys.has(key)) {
          seenKeys.add(key);
          queue.push({
            targetType: 'sense',
            targetId: s.sense_id,
            entryId: entry.entry_id,
            bucket: 'review',
            mode: 'context_choice',
          });
        }
      }
    } else if (bm.target_type === 'drill') {
      const key = `drill:${bm.target_id}`;
      if (seenKeys.has(key)) continue;
      if (bm.target_id.startsWith('d_punct_') && (await database.punctuation_drills.get(bm.target_id))) {
        seenKeys.add(key);
        queue.push({
          targetType: 'drill',
          targetId: bm.target_id,
          bucket: 'review',
          mode: 'punctuation_drill',
        });
      } else if (bm.target_id.startsWith('d_dict_') && (await database.dictation_drills.get(bm.target_id))) {
        seenKeys.add(key);
        queue.push({
          targetType: 'drill',
          targetId: bm.target_id,
          bucket: 'review',
          mode: 'dictation_drill',
        });
      } else if (bm.target_id.startsWith('d_trans_') && (await database.translation_drills.get(bm.target_id))) {
        seenKeys.add(key);
        queue.push({
          targetType: 'drill',
          targetId: bm.target_id,
          bucket: 'review',
          mode: 'translation_drill',
        });
      } else if (bm.target_id.startsWith('d_cult_') && (await database.culture_drills.get(bm.target_id))) {
        seenKeys.add(key);
        queue.push({
          targetType: 'drill',
          targetId: bm.target_id,
          bucket: 'review',
          mode: 'culture_drill',
        });
      } else {
        const gd = await database.grammar_drills.get(bm.target_id);
        if (gd) {
          seenKeys.add(key);
          queue.push({
            targetType: 'drill',
            targetId: bm.target_id,
            entryId: gd.entry_id ?? undefined,
            bucket: 'review',
            mode: 'grammar_drill',
          });
        }
      }
    }
  }
  return queue;
}

export interface BookmarkStratification {
  totalBookmarks: number;
  vocabTotalCount: number;
  playableCount: number;
  referenceOnlyCount: number;
  drillPlayableCount: number;
  referenceOnlyKeys: string[];
}

export async function getBookmarkStratification(
  database: SinoDrillDB = db
): Promise<BookmarkStratification> {
  const bookmarks = await database.bookmarks.toArray();
  let vocabTotalCount = 0;
  let playableCount = 0;
  let referenceOnlyCount = 0;
  let drillPlayableCount = 0;
  const referenceOnlyKeys: string[] = [];

  for (const bm of bookmarks) {
    const key = `${bm.target_type}:${bm.target_id}`;
    if (bm.target_type === 'sense') {
      vocabTotalCount += 1;
      const sense = await database.senses.get(bm.target_id);
      const entry = sense ? await database.entries.get(sense.entry_id) : undefined;
      const sentCount =
        sense && entry && entry.wordbook_ids.length > 0
          ? await database.sentences.where('sense_id').equals(sense.sense_id).count()
          : 0;
      if (sentCount > 0) {
        playableCount += 1;
      } else {
        referenceOnlyCount += 1;
        referenceOnlyKeys.push(key);
      }
    } else if (bm.target_type === 'entry') {
      vocabTotalCount += 1;
      const entry = await database.entries.get(bm.target_id);
      let isPlayable = false;
      if (entry && entry.wordbook_ids.length > 0) {
        const senses = await database.senses.where('entry_id').equals(entry.entry_id).toArray();
        for (const s of senses) {
          if ((await database.sentences.where('sense_id').equals(s.sense_id).count()) > 0) {
            isPlayable = true;
            break;
          }
        }
      }
      if (isPlayable) {
        playableCount += 1;
      } else {
        referenceOnlyCount += 1;
        referenceOnlyKeys.push(key);
      }
    } else if (bm.target_type === 'drill') {
      const exists = bm.target_id.startsWith('d_punct_')
        ? Boolean(await database.punctuation_drills.get(bm.target_id))
        : bm.target_id.startsWith('d_dict_')
          ? Boolean(await database.dictation_drills.get(bm.target_id))
          : bm.target_id.startsWith('d_trans_')
            ? Boolean(await database.translation_drills.get(bm.target_id))
            : bm.target_id.startsWith('d_cult_')
              ? Boolean(await database.culture_drills.get(bm.target_id))
              : Boolean(await database.grammar_drills.get(bm.target_id));
      if (exists) {
        drillPlayableCount += 1;
      }
    }
  }

  return {
    totalBookmarks: bookmarks.length,
    vocabTotalCount,
    playableCount,
    referenceOnlyCount,
    drillPlayableCount,
    referenceOnlyKeys,
  };
}

/**
 * Commits a v1.3.0 Learn-tab card action (`study_learn` bridge):
 * - `learn_tomorrow`: Review(reps=1, stability=1.0, scheduled_days=1, due=next 04:00 CST)
 * - `skip_familiar`: Review(reps=1, stability=7.0, scheduled_days=7, due=+7 study days 04:00 CST)
 */
export async function commitStudyLearnAction(params: {
  targetType: 'sense' | 'drill';
  targetId: string;
  action: 'learn_tomorrow' | 'skip_familiar';
  onlyIfNew?: boolean;
  now?: Date;
  database?: SinoDrillDB;
}): Promise<boolean> {
  const database = params.database ?? db;
  const now = params.now ?? new Date();
  const nowIso = now.toISOString();
  const sched = computeStudyLearnSchedule(now, params.action);
  let committed = false;

  await database.transaction(
    'rw',
    [database.sense_states, database.drill_states, database.review_logs],
    async () => {
      let stateBefore: ReviewLogRecord['state_before'] = 'New';
      let dueBefore = nowIso;
      let stabilityBefore = 0;
      let difficultyBefore = 0;

      if (params.targetType === 'sense') {
        const existing = await database.sense_states.get(params.targetId);
        if (params.onlyIfNew && existing && existing.state !== 'New') {
          return;
        }
        if (existing) {
          stateBefore = existing.state;
          dueBefore = existing.due;
          stabilityBefore = existing.stability;
          difficultyBefore = existing.difficulty;
        }
        await database.sense_states.put({
          sense_id: params.targetId,
          state: sched.state,
          due: sched.due,
          stability: sched.stability,
          difficulty: sched.difficulty,
          elapsed_days: 0,
          scheduled_days: sched.scheduled_days,
          learning_steps: 0,
          reps: Math.max(existing?.reps ?? 0, sched.reps),
          lapses: existing?.lapses ?? 0,
          last_review: nowIso,
          recent_sentence_ids: existing?.recent_sentence_ids ?? [],
        });
      } else {
        const existing = await database.drill_states.get(params.targetId);
        if (params.onlyIfNew && existing && existing.state !== 'New') {
          return;
        }
        if (existing) {
          stateBefore = existing.state;
          dueBefore = existing.due;
          stabilityBefore = existing.stability;
          difficultyBefore = existing.difficulty;
        }
        await database.drill_states.put({
          drill_id: params.targetId,
          state: sched.state,
          due: sched.due,
          stability: sched.stability,
          difficulty: sched.difficulty,
          elapsed_days: 0,
          scheduled_days: sched.scheduled_days,
          learning_steps: 0,
          reps: Math.max(existing?.reps ?? 0, sched.reps),
          lapses: existing?.lapses ?? 0,
          last_review: nowIso,
        });
      }

      const log: ReviewLogRecord = {
        log_id: `log_learn_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`,
        target_type: params.targetType,
        target_id: params.targetId,
        exercise_mode: 'study_learn',
        sentence_id: null,
        rating: 3,
        state_before: stateBefore,
        due_before: dueBefore,
        stability_before: stabilityBefore,
        difficulty_before: difficultyBefore,
        elapsed_days: 0,
        scheduled_days: sched.scheduled_days,
        response_ms: 0,
        used_hint: false,
        is_correct: true,
        reviewed_at: nowIso,
      };
      await database.review_logs.put(log);
      committed = true;
    }
  );
  return committed;
}

/**
 * Counts distinct targets whose latest `study_learn` log occurred in the previous
 * `Asia/Shanghai` study day (04:00 rollover) AND whose current state is now due (`due <= now`).
 */
export async function countYesterdayLearnedDueItems(
  database: SinoDrillDB = db,
  now: Date = new Date()
): Promise<number> {
  const todayKey = getShanghaiStudyDayKey(now);
  const yesterdayRef = new Date(now.getTime() - 24 * 3600000);
  const yesterdayKey = getShanghaiStudyDayKey(yesterdayRef);
  const nowMs = now.getTime();

  const [logs, senseStates, drillStates] = await Promise.all([
    database.review_logs.toArray(),
    database.sense_states.toArray(),
    database.drill_states.toArray(),
  ]);

  const latestLearnByKey = new Map<string, string>();
  for (const log of logs) {
    if (log.exercise_mode !== 'study_learn') continue;
    const key = `${log.target_type}:${log.target_id}`;
    const prev = latestLearnByKey.get(key);
    if (!prev || new Date(log.reviewed_at).getTime() > new Date(prev).getTime()) {
      latestLearnByKey.set(key, log.reviewed_at);
    }
  }

  const senseMap = new Map(senseStates.map((s) => [s.sense_id, s]));
  const drillMap = new Map(drillStates.map((d) => [d.drill_id, d]));

  let count = 0;
  for (const [key, reviewedAt] of latestLearnByKey.entries()) {
    const dayKey = getShanghaiStudyDayKey(new Date(reviewedAt));
    if (dayKey !== yesterdayKey || dayKey === todayKey) continue;
    const [targetType, targetId] = [key.slice(0, key.indexOf(':')), key.slice(key.indexOf(':') + 1)];
    const state =
      targetType === 'sense' ? senseMap.get(targetId) : drillMap.get(targetId);
    if (state && new Date(state.due).getTime() <= nowMs) {
      count += 1;
    }
  }
  return count;
}

export interface LearnWordCard {
  entry: Entry;
  senses: Sense[];
  sentences: Sentence[];
  sealPathD?: string | null;
}

/**
 * Loads up to `groupSize` unlearned word cards for the `/learn` tab (`文言字词`).
 */
export async function loadLearnWordCards(options: {
  wordbookId?: string;
  groupSize?: number;
  excludeEntryIds?: string[];
  database?: SinoDrillDB;
}): Promise<{
  wordbook: Wordbook | null;
  cards: LearnWordCard[];
  unlearnedTotal: number;
  totalEntries: number;
}> {
  const database = options.database ?? db;
  const settings = await ensureDefaultSettings(database);
  const targetWbId = options.wordbookId || settings.activeWordbookId;
  const wordbooks = await database.wordbooks.orderBy('order').toArray();
  const wordbook =
    wordbooks.find((w) => w.wordbook_id === targetWbId && w.entry_ids.length > 0) ??
    wordbooks.find((w) => w.entry_ids.length > 0) ??
    null;

  if (!wordbook) {
    return { wordbook: null, cards: [], unlearnedTotal: 0, totalEntries: 0 };
  }

  const groupSize = options.groupSize ?? 5;
  const excludeSet = new Set(options.excludeEntryIds ?? []);

  const [entries, senses, sentences, senseStates, glyphs] = await Promise.all([
    database.entries.where('entry_id').anyOf(wordbook.entry_ids).toArray(),
    database.senses.where('entry_id').anyOf(wordbook.entry_ids).toArray(),
    database.sentences.where('entry_id').anyOf(wordbook.entry_ids).toArray(),
    database.sense_states.toArray(),
    database.seal_glyphs.toArray(),
  ]);

  const entryMap = new Map(entries.map((e) => [e.entry_id, e]));
  const sensesByEntry = new Map<string, Sense[]>();
  for (const s of senses) {
    const arr = sensesByEntry.get(s.entry_id) ?? [];
    arr.push(s);
    sensesByEntry.set(s.entry_id, arr);
  }
  const sentsByEntry = new Map<string, Sentence[]>();
  for (const sent of sentences) {
    const arr = sentsByEntry.get(sent.entry_id) ?? [];
    arr.push(sent);
    sentsByEntry.set(sent.entry_id, arr);
  }
  const stateMap = new Map(senseStates.map((st) => [st.sense_id, st]));
  const glyphMap = new Map(glyphs.map((g) => [g.glyph_key, g.path_d]));

  const unlearned: LearnWordCard[] = [];
  for (const entryId of wordbook.entry_ids) {
    const entry = entryMap.get(entryId);
    if (!entry || entry.wordbook_ids.length === 0) continue;
    const entrySenses = sensesByEntry.get(entryId) ?? [];
    const hasUnlearnedSense = entrySenses.some((s) => {
      const st = stateMap.get(s.sense_id);
      return !st || st.state === 'New';
    });
    if (!hasUnlearnedSense || excludeSet.has(entryId)) continue;
    const sealKey = entry.etymology_branches[0]?.seal_glyph_key ?? null;
    unlearned.push({
      entry,
      senses: entrySenses,
      sentences: sentsByEntry.get(entryId) ?? [],
      sealPathD: sealKey ? glyphMap.get(sealKey) ?? null : null,
    });
  }

  return {
    wordbook,
    cards: unlearned.slice(0, groupSize),
    unlearnedTotal: unlearned.length,
    totalEntries: wordbook.entry_ids.length,
  };
}

export async function loadLearnCultureCards(options?: {
  category?: CultureCategory | 'all';
  database?: SinoDrillDB;
}): Promise<{
  installed: boolean;
  drills: CultureDrill[];
  learnedIds: Set<string>;
  countsByCategory: Record<string, { total: number; learned: number }>;
}> {
  const database = options?.database ?? db;
  const [drills, drillStates] = await Promise.all([
    database.culture_drills.toArray(),
    database.drill_states.toArray(),
  ]);

  const learnedIds = new Set(
    drillStates.filter((s) => s.state !== 'New').map((s) => s.drill_id)
  );
  const countsByCategory: Record<string, { total: number; learned: number }> = {};
  for (const d of drills) {
    const cur = countsByCategory[d.category] ?? { total: 0, learned: 0 };
    cur.total += 1;
    if (learnedIds.has(d.drill_id)) cur.learned += 1;
    countsByCategory[d.category] = cur;
  }

  const filtered =
    !options?.category || options.category === 'all'
      ? drills
      : drills.filter((d) => d.category === options.category);

  return {
    installed: drills.length > 0,
    drills: filtered,
    learnedIds,
    countsByCategory,
  };
}

export interface ExamModeSummaryStat {
  total: number;
  dueToday: number;
  mastered: number;
  installed: boolean;
}

export async function loadAllExamModeStats(
  activeWordbookStage: 'junior' | 'senior' | 'all',
  examScopes: Record<string, ExamScopePref | undefined> | undefined,
  database: SinoDrillDB = db
): Promise<{
  punctuation_drill: ExamModeSummaryStat;
  dictation_drill: ExamModeSummaryStat;
  translation_drill: ExamModeSummaryStat;
  culture_drill: ExamModeSummaryStat;
  extraExamV2Installed: boolean;
}> {
  const nowMs = Date.now();
  const [puncts, dicts, trans, cults, drillStates] = await Promise.all([
    database.punctuation_drills.toArray(),
    database.dictation_drills.toArray(),
    database.translation_drills.toArray(),
    database.culture_drills.toArray(),
    database.drill_states.toArray(),
  ]);
  const stateMap = new Map(drillStates.map((s) => [s.drill_id, s]));

  const compute = (
    raw: Array<{
      drill_id: string;
      stage_tags: string[];
      source: { is_textbook: boolean; textbook_volume?: string | null };
      category?: string;
      genre?: 'prose' | 'poetry';
    }>,
    pref: ExamScopePref | undefined
  ): ExamModeSummaryStat => {
    if (raw.length === 0) {
      return { total: 0, dueToday: 0, mastered: 0, installed: false };
    }
    const scoped = filterDrillsByScope(
      raw.map((d) => ({
        drill_id: d.drill_id,
        stage_tags: d.stage_tags,
        is_textbook: d.source.is_textbook,
        textbook_volume: d.source.textbook_volume ?? null,
        category: d.category,
        genre: d.genre,
      })),
      pref,
      activeWordbookStage
    );
    let dueToday = 0;
    let mastered = 0;
    for (const d of scoped) {
      const st = stateMap.get(d.drill_id);
      if (st && st.state !== 'New') {
        if (isMastered(st.state, st.stability)) mastered += 1;
        if (new Date(st.due).getTime() <= nowMs) dueToday += 1;
      }
    }
    return { total: scoped.length, dueToday, mastered, installed: true };
  };

  return {
    punctuation_drill: compute(puncts, examScopes?.punctuation_drill),
    dictation_drill: compute(dicts, examScopes?.dictation_drill),
    translation_drill: compute(trans, examScopes?.translation_drill),
    culture_drill: compute(cults, examScopes?.culture_drill),
    extraExamV2Installed: trans.length > 0 || cults.length > 0,
  };
}

export async function loadBadgeMetrics(database: SinoDrillDB = db): Promise<BadgeMetrics> {
  return computeBadgeMetricsFromState(database);
}
