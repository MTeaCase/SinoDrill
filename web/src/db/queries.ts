import { db, ensureDefaultSettings } from './schema';
import {
  fromTsFsrsCard,
  isMastered,
  previewAllRatings,
  toTsFsrsCard,
  type NumericRating,
} from '@/core/fsrs';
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
import type {
  BookmarkRecord,
  DrillFsrsState,
  ExerciseMode,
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

export async function getWordbookSummaries(): Promise<WordbookSummary[]> {
  const [wordbooks, senses, senseStates, drillStates] = await Promise.all([
    db.wordbooks.orderBy('order').toArray(),
    db.senses.toArray(),
    db.sense_states.toArray(),
    db.drill_states.toArray(),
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
}): Promise<{
  wordbook: Wordbook;
  stats: QueueStats;
}> {
  const settings = await ensureDefaultSettings(db);
  const targetWbId = options?.wordbookId || settings.activeWordbookId;
  let wordbook = await db.wordbooks.get(targetWbId);
  if (!wordbook) {
    const allWbs = await db.wordbooks.orderBy('order').toArray();
    wordbook = allWbs[0];
  }
  if (!wordbook) {
    throw new Error('尚未加载任何词书数据');
  }

  const now = new Date();
  const dayStartIso = getStudyDayStart(now).toISOString();

  const [entries, senses, sentences, drills, senseStates, drillStates, recentLogs] =
    await Promise.all([
      db.entries.toArray(),
      db.senses.toArray(),
      db.sentences.toArray(),
      db.grammar_drills.toArray(),
      db.sense_states.toArray(),
      db.drill_states.toArray(),
      db.review_logs.where('reviewed_at').aboveOrEqual(dayStartIso).toArray(),
    ]);

  const entriesById = new Map(entries.map((e) => [e.entry_id, e]));
  const sensesByEntryId = new Map<string, Sense[]>();
  for (const s of senses) {
    const arr = sensesByEntryId.get(s.entry_id) ?? [];
    arr.push(s);
    sensesByEntryId.set(s.entry_id, arr);
  }

  const sentencesBySenseId = new Map<string, Sentence[]>();
  for (const sent of sentences) {
    const arr = sentencesBySenseId.get(sent.sense_id) ?? [];
    arr.push(sent);
    sentencesBySenseId.set(sent.sense_id, arr);
  }

  const drillsById = new Map(drills.map((d) => [d.drill_id, d]));
  const senseStatesById = new Map(senseStates.map((s) => [s.sense_id, s]));
  const drillStatesById = new Map(drillStates.map((d) => [d.drill_id, d]));

  // Dedicated grammar drill mode: if current wordbook has no drill_ids, use grammar wordbook / all drills
  let effectiveWordbook = wordbook;
  if (options?.modeFilter === 'grammar_drill' && wordbook.drill_ids.length === 0) {
    const grammarWb = await db.wordbooks.where('kind').equals('grammar_special').first();
    if (grammarWb) {
      effectiveWordbook = grammarWb;
    } else {
      effectiveWordbook = {
        ...wordbook,
        entry_ids: [],
        drill_ids: drills.map((d) => d.drill_id),
      };
    }
  }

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
  activeWordbook: Wordbook
): Promise<BuiltQuestion | null> {
  if (item.targetType === 'drill') {
    const drill = await db.grammar_drills.get(item.targetId);
    if (!drill) return null;
    return buildGrammarDrillQuestion(drill);
  }

  const targetSense = await db.senses.get(item.targetId);
  if (!targetSense) return null;
  const entry = await db.entries.get(targetSense.entry_id);
  if (!entry) return null;

  const [sameEntrySenses, entrySentences, senseState] = await Promise.all([
    db.senses.where('entry_id').equals(entry.entry_id).toArray(),
    db.sentences.where('entry_id').equals(entry.entry_id).toArray(),
    db.sense_states.get(targetSense.sense_id),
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
    ? await db.senses.where('conflict_group').equals(targetSense.conflict_group).toArray()
    : [];

  const wbEntrySet = new Set(activeWordbook.entry_ids);
  const allSenses = await db.senses.toArray();
  const wordbookSenses = allSenses.filter((s) => wbEntrySet.has(s.entry_id));

  return buildContextChoiceQuestion({
    entry,
    targetSense,
    sentence: chosenSentence,
    sameEntrySenses,
    conflictGroupSenses,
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
}): Promise<void> {
  const now = new Date();
  const nowIso = now.toISOString();

  await db.transaction(
    'rw',
    [db.sense_states, db.drill_states, db.review_logs],
    async () => {
      if (params.targetType === 'sense') {
        const existing = await db.sense_states.get(params.targetId);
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
        await db.sense_states.put(nextState);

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
        await db.review_logs.put(log);
      } else {
        const existing = await db.drill_states.get(params.targetId);
        const cardBefore = toTsFsrsCard(existing, now);
        const previews = previewAllRatings(existing, now, params.enableFuzz);
        const nextCard = previews[params.rating].card;
        const converted = fromTsFsrsCard(nextCard);

        const nextState: DrillFsrsState = {
          drill_id: params.targetId,
          ...converted,
        };
        await db.drill_states.put(nextState);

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
        await db.review_logs.put(log);
      }
    }
  );
}

export async function toggleBookmark(
  targetType: BookmarkRecord['target_type'],
  targetId: string,
  note?: string
): Promise<boolean> {
  const existing = await db.bookmarks.get([targetType, targetId]);
  if (existing) {
    await db.bookmarks.delete([targetType, targetId]);
    return false;
  }
  await db.bookmarks.put({
    target_type: targetType,
    target_id: targetId,
    note,
    created_at: new Date().toISOString(),
  });
  return true;
}
