import { getShanghaiStudyDayStart } from './fsrs';
import { formatIdsStructure, normalizeDisplayCjk } from './unicode';
import type {
  CultureDrill,
  DictationDrill,
  DrillFsrsState,
  Entry,
  ExerciseMode,
  GrammarDrill,
  PunctuationDrill,
  ReviewLogRecord,
  Sense,
  SenseFsrsState,
  Sentence,
  TranslationDrill,
  Wordbook,
} from '@/types/contracts';

export interface QueuedStudyItem {
  targetType: 'sense' | 'drill';
  targetId: string;
  entryId?: string;
  bucket: 'learning' | 'review' | 'new';
  mode: ExerciseMode;
  isRetry?: boolean;
}

export interface ContextChoiceQuestion {
  mode: 'context_choice';
  entry: Entry;
  sense: Sense;
  sentence: Sentence;
  choices: Array<{
    id: 'A' | 'B' | 'C' | 'D';
    gloss: string;
    isCorrect: boolean;
  }>;
}

export interface SameCharCompare4ChoiceQuestion {
  mode: 'same_char_compare';
  variant: 'exam_4choice';
  entry: Entry;
  targetSense: Sense;
  stemSentence: Sentence;
  choices: Array<{
    id: 'A' | 'B' | 'C' | 'D';
    sentence: Sentence;
    sense: Sense;
    isCorrect: boolean;
  }>;
}

export interface SameCharCompareBinaryQuestion {
  mode: 'same_char_compare';
  variant: 'binary';
  entry: Entry;
  targetSense: Sense;
  sentenceA: Sentence;
  senseA: Sense;
  sentenceB: Sentence;
  senseB: Sense;
  expectSame: boolean;
}

export interface GrammarDrillQuestion {
  mode: 'grammar_drill';
  drill: GrammarDrill;
  choices: Array<{
    id: 'A' | 'B' | 'C' | 'D';
    originalId: 'A' | 'B' | 'C' | 'D';
    text: string;
    isCorrect: boolean;
  }>;
}

export interface PunctuationDrillQuestion {
  mode: 'punctuation_drill';
  drill: PunctuationDrill;
}

export interface DictationDrillQuestion {
  mode: 'dictation_drill';
  drill: DictationDrill;
}

export interface TranslationDrillQuestion {
  mode: 'translation_drill';
  drill: TranslationDrill;
}

export interface CultureDrillQuestion {
  mode: 'culture_drill';
  drill: CultureDrill;
}

export type BuiltQuestion =
  | ContextChoiceQuestion
  | SameCharCompare4ChoiceQuestion
  | SameCharCompareBinaryQuestion
  | GrammarDrillQuestion
  | PunctuationDrillQuestion
  | DictationDrillQuestion
  | TranslationDrillQuestion
  | CultureDrillQuestion;

/** Deterministic FNV-1a 32-bit hash for reproducible mode selection and sorting */
export function deterministicHash(input: string): number {
  let hash = 0x811c9dc5;
  for (let i = 0; i < input.length; i += 1) {
    hash ^= input.charCodeAt(i);
    hash = Math.imul(hash, 0x01000193);
  }
  return hash >>> 0;
}

export function shuffleArray<T>(items: T[], rng: () => number = Math.random): T[] {
  const copy = [...items];
  for (let i = copy.length - 1; i > 0; i -= 1) {
    const j = Math.floor(rng() * (i + 1));
    [copy[i], copy[j]] = [copy[j], copy[i]];
  }
  return copy;
}

/**
 * Asia/Shanghai (UTC+08:00) 04:00 AM rollover boundary for daily new/review budget accounting,
 * aligned with `fsrs.ts` and `stats` 7-day charts.
 */
export function getStudyDayStart(now: Date): Date {
  return getShanghaiStudyDayStart(now);
}

export interface QueueBuilderInput {
  wordbook: Wordbook;
  entriesById: Map<string, Entry>;
  sensesByEntryId: Map<string, Sense[]>;
  sentencesBySenseId: Map<string, Sentence[]>;
  drillsById: Map<string, GrammarDrill>;
  senseStatesById: Map<string, SenseFsrsState>;
  drillStatesById: Map<string, DrillFsrsState>;
  reviewLogs: ReviewLogRecord[];
  dailyNewLimit: number;
  dailyReviewLimit: number;
  now: Date;
  modeFilter?: 'mixed' | ExerciseMode;
}

export interface QueueStats {
  dueLearning: number;
  dueReview: number;
  newRemaining: number;
  todayNewDone: number;
  todayReviewDone: number;
  queue: QueuedStudyItem[];
}

export function buildDailySessionQueue(input: QueueBuilderInput): QueueStats {
  const dayStartMs = getStudyDayStart(input.now).getTime();
  const todayNewIds = new Set<string>();
  const todayReviewIds = new Set<string>();

  for (const log of input.reviewLogs) {
    if (
      log.exercise_mode === 'punctuation_drill' ||
      log.exercise_mode === 'dictation_drill' ||
      log.exercise_mode === 'translation_drill' ||
      log.exercise_mode === 'culture_drill' ||
      log.exercise_mode === 'study_learn'
    ) {
      continue;
    }
    const t = new Date(log.reviewed_at).getTime();
    if (t < dayStartMs) continue;
    const key = `${log.target_type}:${log.target_id}`;
    if (log.state_before === 'New') {
      todayNewIds.add(key);
    } else if (log.state_before === 'Review') {
      todayReviewIds.add(key);
    }
  }

  const remainingNewBudget = Math.max(0, input.dailyNewLimit - todayNewIds.size);
  const remainingReviewBudget = Math.max(0, input.dailyReviewLimit - todayReviewIds.size);

  const bucketA: QueuedStudyItem[] = [];
  const bucketBDue: Array<{ item: QueuedStudyItem; dueMs: number }> = [];
  const bucketC: QueuedStudyItem[] = [];

  const nowMs = input.now.getTime();
  const modeFilter = input.modeFilter ?? 'mixed';

  // 1. Collect senses in wordbook.entry_ids order (skip completely when modeFilter === 'grammar_drill')
  // Strict FSRS isolation: entries with empty wordbook_ids (e.g. extra-shuowen-dict-v1)
  // never enter the FSRS study queue even if referenced elsewhere.
  if (modeFilter !== 'grammar_drill') {
    for (const entryId of input.wordbook.entry_ids) {
      const entry = input.entriesById.get(entryId);
      const senses = input.sensesByEntryId.get(entryId) ?? [];
      if (!entry || entry.wordbook_ids.length === 0) continue;

      // Count usable sentences across all senses of this entry for compare eligibility
      let totalEntrySentences = 0;
      let sensesWithSentences = 0;
      for (const s of senses) {
        const sents = input.sentencesBySenseId.get(s.sense_id) ?? [];
        totalEntrySentences += sents.length;
        if (sents.length > 0) sensesWithSentences += 1;
      }
      const compareEligible = sensesWithSentences >= 2 && totalEntrySentences >= 2;
      if (modeFilter === 'same_char_compare' && !compareEligible) {
        continue;
      }

      for (const sense of senses) {
        const sents = input.sentencesBySenseId.get(sense.sense_id) ?? [];
        if (sents.length === 0) continue;

        const st = input.senseStatesById.get(sense.sense_id);
        const reps = st?.reps ?? 0;
        const state = st?.state ?? 'New';

        const mode: ExerciseMode =
          modeFilter === 'context_choice'
            ? 'context_choice'
            : modeFilter === 'same_char_compare'
              ? 'same_char_compare'
              : reps === 0 || state === 'Relearning'
                ? 'context_choice'
                : compareEligible && deterministicHash(`${sense.sense_id}:${reps}`) % 100 < 35
                  ? 'same_char_compare'
                  : 'context_choice';

        if (!st || st.state === 'New') {
          bucketC.push({
            targetType: 'sense',
            targetId: sense.sense_id,
            entryId,
            bucket: 'new',
            mode: modeFilter === 'same_char_compare' ? 'same_char_compare' : 'context_choice',
          });
        } else if (st.state === 'Learning' || st.state === 'Relearning') {
          if (new Date(st.due).getTime() <= nowMs) {
            bucketA.push({
              targetType: 'sense',
              targetId: sense.sense_id,
              entryId,
              bucket: 'learning',
              mode,
            });
          }
        } else if (st.state === 'Review') {
          const dueMs = new Date(st.due).getTime();
          if (dueMs <= nowMs) {
            bucketBDue.push({
              item: {
                targetType: 'sense',
                targetId: sense.sense_id,
                entryId,
                bucket: 'review',
                mode,
              },
              dueMs,
            });
          }
        }
      }
    }
  }

  // 2. Collect drills in wordbook.drill_ids order (only in mixed or grammar_drill mode)
  if (modeFilter === 'mixed' || modeFilter === 'grammar_drill') {
    for (const drillId of input.wordbook.drill_ids) {
      const drill = input.drillsById.get(drillId);
      if (!drill) continue;
      const st = input.drillStatesById.get(drillId);

      if (!st || st.state === 'New') {
        bucketC.push({
          targetType: 'drill',
          targetId: drillId,
          entryId: drill.entry_id ?? undefined,
          bucket: 'new',
          mode: 'grammar_drill',
        });
      } else if (st.state === 'Learning' || st.state === 'Relearning') {
        if (new Date(st.due).getTime() <= nowMs) {
          bucketA.push({
            targetType: 'drill',
            targetId: drillId,
            entryId: drill.entry_id ?? undefined,
            bucket: 'learning',
            mode: 'grammar_drill',
          });
        }
      } else if (st.state === 'Review') {
        const dueMs = new Date(st.due).getTime();
        if (dueMs <= nowMs) {
          bucketBDue.push({
            item: {
              targetType: 'drill',
              targetId: drillId,
              entryId: drill.entry_id ?? undefined,
              bucket: 'review',
              mode: 'grammar_drill',
            },
            dueMs,
          });
        }
      }
    }
  }

  bucketBDue.sort((a, b) => a.dueMs - b.dueMs);
  const bucketB = bucketBDue.slice(0, remainingReviewBudget).map((x) => x.item);
  const cappedC = bucketC.slice(0, remainingNewBudget);

  // Interleave B and C at 3:1 ratio
  const interleavedBC: QueuedStudyItem[] = [];
  let bi = 0;
  let ci = 0;
  while (bi < bucketB.length || ci < cappedC.length) {
    for (let k = 0; k < 3 && bi < bucketB.length; k += 1) {
      interleavedBC.push(bucketB[bi++]);
    }
    if (ci < cappedC.length) {
      interleavedBC.push(cappedC[ci++]);
    }
  }

  const combined = [...bucketA, ...interleavedBC];

  // Avoid placing two senses of the same entry_id back-to-back when alternatives exist
  const finalQueue: QueuedStudyItem[] = [];
  const pool = [...combined];
  while (pool.length > 0) {
    const lastEntryId = finalQueue.length > 0 ? finalQueue[finalQueue.length - 1].entryId : undefined;
    let pickIdx = 0;
    if (lastEntryId) {
      const diffIdx = pool.findIndex((item) => item.entryId !== lastEntryId);
      if (diffIdx !== -1) pickIdx = diffIdx;
    }
    finalQueue.push(pool.splice(pickIdx, 1)[0]);
  }

  return {
    dueLearning: bucketA.length,
    dueReview: bucketB.length,
    newRemaining: cappedC.length,
    todayNewDone: todayNewIds.size,
    todayReviewDone: todayReviewIds.size,
    queue: finalQueue,
  };
}

/**
 * Mode 1 Step 1A: Sentence Rotation Algorithm with anti-repetition across recent_sentence_ids.
 */
export function selectSentenceForSense(params: {
  senseId: string;
  allSenseSentences: Sentence[];
  recentSentenceIds: string[];
  reps: number;
  activeWordbook?: Wordbook;
}): Sentence | null {
  const { allSenseSentences, recentSentenceIds, reps, activeWordbook } = params;
  if (allSenseSentences.length === 0) return null;

  let candidates = allSenseSentences;
  if (activeWordbook) {
    const preferred = allSenseSentences.filter((s) => {
      if (activeWordbook.kind === 'textbook' && activeWordbook.textbook_volume) {
        return (
          s.source.textbook_volume === activeWordbook.textbook_volume ||
          s.stage_tags.includes(activeWordbook.textbook_volume)
        );
      }
      if (activeWordbook.stage !== 'all') {
        return s.stage_tags.includes(activeWordbook.stage);
      }
      return true;
    });
    if (preferred.length > 0) {
      candidates = preferred;
    }
  }

  // Exclude up to recent 3 (or up to recentSentenceIds.length, keeping >= 1 candidate)
  const excludeCount = Math.min(recentSentenceIds.length, Math.max(0, candidates.length - 1));
  const excludedSet = new Set(recentSentenceIds.slice(0, excludeCount));
  let filtered = candidates.filter((s) => !excludedSet.has(s.sentence_id));
  if (filtered.length === 0) filtered = candidates;

  if (reps === 0) {
    const sorted = [...filtered].sort((a, b) => {
      if (a.verified !== b.verified) return a.verified ? -1 : 1;
      if (a.source.is_textbook !== b.source.is_textbook) return a.source.is_textbook ? -1 : 1;
      return a.sentence_id.localeCompare(b.sentence_id);
    });
    return sorted[0];
  }

  // If previous sentence was textbook, prioritize extra-curricular transfer sentence
  const lastId = recentSentenceIds[0];
  const lastSentence = lastId
    ? allSenseSentences.find((s) => s.sentence_id === lastId)
    : undefined;
  const recentRank = new Map<string, number>();
  recentSentenceIds.forEach((id, idx) => recentRank.set(id, idx));

  const sorted = [...filtered].sort((a, b) => {
    if (lastSentence?.source.is_textbook) {
      if (a.source.is_textbook !== b.source.is_textbook) {
        return a.source.is_textbook ? 1 : -1;
      }
    }
    // Unseen first, then oldest seen (higher index in recentSentenceIds)
    const rankA = recentRank.has(a.sentence_id) ? recentRank.get(a.sentence_id)! : 999;
    const rankB = recentRank.has(b.sentence_id) ? recentRank.get(b.sentence_id)! : 999;
    if (rankA !== rankB) return rankB - rankA;
    return a.sentence_id.localeCompare(b.sentence_id);
  });

  return sorted[0];
}

function normalizeGloss(g: string): string {
  return g.trim().replace(/\s+/g, ' ');
}

/**
 * Mode 1 Step 1B: 4-tier distractor priority ladder.
 */
export function buildContextChoiceQuestion(params: {
  entry: Entry;
  targetSense: Sense;
  sentence: Sentence;
  sameEntrySenses: Sense[];
  conflictGroupSenses: Sense[];
  wordbookSenses: Sense[];
  allSenses: Sense[];
  rng?: () => number;
}): ContextChoiceQuestion {
  const rng = params.rng ?? Math.random;
  const correctGloss = normalizeGloss(params.targetSense.gloss);
  const picked = new Set<string>([correctGloss]);
  const distractors: string[] = [];

  const tryAdd = (raw: string) => {
    if (distractors.length >= 3) return;
    const norm = normalizeGloss(raw);
    if (!norm || picked.has(norm)) return;
    picked.add(norm);
    distractors.push(norm);
  };

  // Priority 1: Same-entry senses ranked by branch_id & pos
  const sameEntryOther = params.sameEntrySenses
    .filter((s) => s.sense_id !== params.targetSense.sense_id)
    .sort((a, b) => {
      const rank = (s: Sense) => {
        const sameBranch = s.branch_id === params.targetSense.branch_id;
        const samePos = s.pos === params.targetSense.pos;
        if (sameBranch && samePos) return 0;
        if (sameBranch) return 1;
        return 2;
      };
      return rank(a) - rank(b);
    });
  for (const s of sameEntryOther) tryAdd(s.gloss);

  // Priority 2: Same conflict_group
  if (params.targetSense.conflict_group) {
    for (const s of params.conflictGroupSenses) {
      if (s.sense_id !== params.targetSense.sense_id) {
        tryAdd(s.gloss);
      }
    }
  }

  // Priority 3: Curated extra_distractors
  for (const d of params.targetSense.extra_distractors) {
    tryAdd(d);
  }

  // Priority 4: Wordbook fallback matching POS, then any sense in DB
  const wbMatchingPos = params.wordbookSenses.filter((s) => s.pos === params.targetSense.pos);
  for (const s of wbMatchingPos) tryAdd(s.gloss);
  for (const s of params.wordbookSenses) tryAdd(s.gloss);
  for (const s of params.allSenses) tryAdd(s.gloss);

  const combined = shuffleArray(
    [
      { gloss: correctGloss, isCorrect: true },
      ...distractors.slice(0, 3).map((gloss) => ({ gloss, isCorrect: false })),
    ],
    rng
  );

  const labels: Array<'A' | 'B' | 'C' | 'D'> = ['A', 'B', 'C', 'D'];
  return {
    mode: 'context_choice',
    entry: params.entry,
    sense: params.targetSense,
    sentence: params.sentence,
    choices: combined.map((c, idx) => ({
      id: labels[idx],
      gloss: c.gloss,
      isCorrect: c.isCorrect,
    })),
  };
}

/**
 * Mode 1 anti-spoiler etymology hint (`QUIZ_ENGINE_SPEC §7.3`):
 * Never exposes `sense.mnemonic_tip` before submission; builds cue from radical, IDS
 * structure, source work, and masked `shuowen_raw` excerpt.
 */
export function buildContextChoiceNonSpoilerHint(question: ContextChoiceQuestion): string {
  const { entry, sense, sentence, choices } = question;
  const branch =
    entry.etymology_branches.find((b) => b.branch_id === sense.branch_id) ??
    entry.etymology_branches[0];

  const cues: string[] = [];
  const rad = normalizeDisplayCjk(entry.radical).trim();
  const ids = formatIdsStructure(entry.ids_decomposition).trim();
  if (rad && ids) {
    cues.push(`部首「${rad}」· ${ids}`);
  } else if (rad) {
    cues.push(`部首「${rad}」`);
  } else if (ids) {
    cues.push(ids);
  }
  if (branch?.trad_form && branch.trad_form !== entry.char) {
    cues.push(`繁体「${branch.trad_form}」`);
  }
  if (sentence.source.work) {
    cues.push(`出处：《${sentence.source.work}》`);
  }

  let shuowenExcerpt = branch?.shuowen_raw ? normalizeDisplayCjk(branch.shuowen_raw).trim() : '';
  if (shuowenExcerpt) {
    const maskTokens = new Set<string>();
    const collectTokens = (raw: string) => {
      const trimmed = raw.trim();
      if (trimmed.length >= 2) maskTokens.add(trimmed);
      for (const seg of trimmed.split(/[；;，,、（）()\s]+/)) {
        const s = seg.trim();
        if (s.length >= 2) maskTokens.add(s);
      }
      if (Array.from(trimmed).length === 1) {
        maskTokens.add(trimmed);
      }
    };
    collectTokens(sense.gloss);
    for (const c of choices) {
      collectTokens(c.gloss);
    }

    const sortedTokens = Array.from(maskTokens).sort((a, b) => b.length - a.length);
    for (const token of sortedTokens) {
      if (token.length === 1 && ['之', '也', '者', '从', '曰', '意', '象'].includes(token)) {
        continue;
      }
      if (shuowenExcerpt.includes(token)) {
        shuowenExcerpt = shuowenExcerpt.split(token).join('□'.repeat(Array.from(token).length));
      }
    }

    const meaningfulChars = shuowenExcerpt.replace(/[□\s，。；：、“”「」]/g, '');
    if (meaningfulChars.length >= 2) {
      const sliced = Array.from(shuowenExcerpt).slice(0, 32).join('');
      cues.push(
        `《说文》：「${sliced}${Array.from(shuowenExcerpt).length > 32 ? '…' : ''}」`
      );
    }
  }

  return cues.length > 0 ? cues.join(' ｜ ') : `提示：请结合《${sentence.source.work}》语境作答`;
}

/**
 * Mode 2: Dynamic Same-Char Comparison (Exam 4-Choice default, or Binary Same/Different fallback).
 */
export function buildSameCharCompareQuestion(params: {
  entry: Entry;
  targetSense: Sense;
  entrySenses: Sense[];
  entrySentences: Sentence[];
  reps: number;
  rng?: () => number;
}): SameCharCompare4ChoiceQuestion | SameCharCompareBinaryQuestion | null {
  const rng = params.rng ?? Math.random;
  const senseMap = new Map(params.entrySenses.map((s) => [s.sense_id, s]));
  const targetSentences = params.entrySentences.filter(
    (s) => s.sense_id === params.targetSense.sense_id
  );
  const otherSentences = params.entrySentences.filter(
    (s) => s.sense_id !== params.targetSense.sense_id
  );

  if (targetSentences.length === 0) return null;

  // Exam 4-Choice Variant when target sense >= 2 sentences AND other senses >= 3 sentences
  if (targetSentences.length >= 2 && otherSentences.length >= 3) {
    const sortedTarget = [...targetSentences].sort((a, b) => {
      if (a.source.is_textbook !== b.source.is_textbook) return a.source.is_textbook ? -1 : 1;
      return a.sentence_id.localeCompare(b.sentence_id);
    });
    const stemSentence = sortedTarget[0];
    const remainingTarget = sortedTarget.slice(1);
    const preferredTransfer = remainingTarget.filter((s) => !s.source.is_textbook);
    const correctSentence = preferredTransfer[0] ?? remainingTarget[0];

    // Maximize distinct sense_id diversity among 3 distractors
    const byOtherSense = new Map<string, Sentence[]>();
    for (const s of otherSentences) {
      const list = byOtherSense.get(s.sense_id) ?? [];
      list.push(s);
      byOtherSense.set(s.sense_id, list);
    }

    const pickedDistractors: Sentence[] = [];
    const pickedIds = new Set<string>();
    const otherSenseQueues = Array.from(byOtherSense.values()).map((list) =>
      [...list].sort((a, b) => (a.source.is_textbook === b.source.is_textbook ? 0 : a.source.is_textbook ? 1 : -1))
    );

    let round = 0;
    while (pickedDistractors.length < 3 && round < 10) {
      let addedInRound = false;
      for (const q of otherSenseQueues) {
        if (pickedDistractors.length >= 3) break;
        const candidate = q[round];
        if (candidate && !pickedIds.has(candidate.sentence_id)) {
          pickedIds.add(candidate.sentence_id);
          pickedDistractors.push(candidate);
          addedInRound = true;
        }
      }
      if (!addedInRound) break;
      round += 1;
    }

    if (pickedDistractors.length === 3) {
      const rawChoices = shuffleArray(
        [
          {
            sentence: correctSentence,
            sense: params.targetSense,
            isCorrect: true,
          },
          ...pickedDistractors.map((s) => ({
            sentence: s,
            sense: senseMap.get(s.sense_id) ?? params.targetSense,
            isCorrect: false,
          })),
        ],
        rng
      );
      const labels: Array<'A' | 'B' | 'C' | 'D'> = ['A', 'B', 'C', 'D'];
      return {
        mode: 'same_char_compare',
        variant: 'exam_4choice',
        entry: params.entry,
        targetSense: params.targetSense,
        stemSentence,
        choices: rawChoices.map((c, idx) => ({
          id: labels[idx],
          sentence: c.sentence,
          sense: c.sense,
          isCorrect: c.isCorrect,
        })),
      };
    }
  }

  // Binary Same/Different Fallback
  const canDoSame = targetSentences.length >= 2;
  const canDoDiff = otherSentences.length >= 1;
  if (!canDoSame && !canDoDiff) return null;

  let expectSame = (deterministicHash(`${params.targetSense.sense_id}:${params.reps}`) & 1) === 0;
  if (!canDoSame) expectSame = false;
  if (!canDoDiff) expectSame = true;

  const textbookTarget = targetSentences.find((s) => s.source.is_textbook) ?? targetSentences[0];

  if (expectSame) {
    const rest = targetSentences.filter((s) => s.sentence_id !== textbookTarget.sentence_id);
    const second = rest.find((s) => !s.source.is_textbook) ?? rest[0];
    return {
      mode: 'same_char_compare',
      variant: 'binary',
      entry: params.entry,
      targetSense: params.targetSense,
      sentenceA: textbookTarget,
      senseA: params.targetSense,
      sentenceB: second,
      senseB: params.targetSense,
      expectSame: true,
    };
  }

  const otherCandidate =
    otherSentences.find((s) => !s.source.is_textbook) ?? otherSentences[0];
  return {
    mode: 'same_char_compare',
    variant: 'binary',
    entry: params.entry,
    targetSense: params.targetSense,
    sentenceA: textbookTarget,
    senseA: params.targetSense,
    sentenceB: otherCandidate,
    senseB: senseMap.get(otherCandidate.sense_id) ?? params.targetSense,
    expectSame: false,
  };
}

/**
 * Mode 3: Shuffle 4 GrammarDrill choices while keeping `is_correct` intact.
 */
export function buildGrammarDrillQuestion(
  drill: GrammarDrill,
  rng: () => number = Math.random
): GrammarDrillQuestion {
  const shuffled = shuffleArray(drill.choices, rng);
  const labels: Array<'A' | 'B' | 'C' | 'D'> = ['A', 'B', 'C', 'D'];
  return {
    mode: 'grammar_drill',
    drill,
    choices: shuffled.map((c, idx) => ({
      id: labels[idx],
      originalId: c.id,
      text: c.text,
      isCorrect: c.is_correct,
    })),
  };
}

export function updateRecentSentenceIds(
  previous: string[],
  chosenSentenceId: string
): string[] {
  return [chosenSentenceId, ...previous.filter((id) => id !== chosenSentenceId)].slice(0, 10);
}

/**
 * Independent daily FSRS queue builder for exam drills (`drill_states`):
 * punctuation, dictation, translation, and culture drills.
 */
export function buildExamDrillSessionQueue(params: {
  mode: 'punctuation_drill' | 'dictation_drill' | 'translation_drill' | 'culture_drill';
  drillIds: string[];
  drillStatesById: Map<string, DrillFsrsState>;
  reviewLogs: ReviewLogRecord[];
  dailyNewLimit: number;
  dailyReviewLimit: number;
  now: Date;
}): QueueStats {
  const dayStartMs = getStudyDayStart(params.now).getTime();
  const todayNewIds = new Set<string>();
  const todayReviewIds = new Set<string>();

  for (const log of params.reviewLogs) {
    if (log.exercise_mode !== params.mode) continue;
    const t = new Date(log.reviewed_at).getTime();
    if (t < dayStartMs) continue;
    if (log.state_before === 'New') todayNewIds.add(log.target_id);
    else if (log.state_before === 'Review') todayReviewIds.add(log.target_id);
  }

  const remainingNewBudget = Math.max(0, params.dailyNewLimit - todayNewIds.size);
  const remainingReviewBudget = Math.max(0, params.dailyReviewLimit - todayReviewIds.size);

  const bucketA: QueuedStudyItem[] = [];
  const bucketBDue: Array<{ item: QueuedStudyItem; dueMs: number }> = [];
  const bucketC: QueuedStudyItem[] = [];
  const nowMs = params.now.getTime();

  for (const drillId of params.drillIds) {
    const st = params.drillStatesById.get(drillId);
    if (!st || st.state === 'New') {
      bucketC.push({
        targetType: 'drill',
        targetId: drillId,
        bucket: 'new',
        mode: params.mode,
      });
    } else if (st.state === 'Learning' || st.state === 'Relearning') {
      if (new Date(st.due).getTime() <= nowMs) {
        bucketA.push({
          targetType: 'drill',
          targetId: drillId,
          bucket: 'learning',
          mode: params.mode,
        });
      }
    } else if (st.state === 'Review') {
      const dueMs = new Date(st.due).getTime();
      if (dueMs <= nowMs) {
        bucketBDue.push({
          item: {
            targetType: 'drill',
            targetId: drillId,
            bucket: 'review',
            mode: params.mode,
          },
          dueMs,
        });
      }
    }
  }

  bucketBDue.sort((a, b) => a.dueMs - b.dueMs);
  const bucketB = bucketBDue.slice(0, remainingReviewBudget).map((x) => x.item);
  const bucketCTrimmed = bucketC.slice(0, remainingNewBudget);

  return {
    dueLearning: bucketA.length,
    dueReview: bucketB.length,
    newRemaining: bucketCTrimmed.length,
    todayNewDone: todayNewIds.size,
    todayReviewDone: todayReviewIds.size,
    queue: [...bucketA, ...bucketB, ...bucketCTrimmed],
  };
}

/**
 * Deterministically shuffles `culture_drill` options using seed `"cult:" + drill.drill_id`
 * and relabels them `'A' | 'B' | 'C' | 'D'`, matching Android `QuizEngine.kt` (`P2-18`).
 */
export function shuffleCultureOptions(
  drill: Pick<CultureDrill, 'drill_id' | 'options'>
): CultureDrill['options'] {
  const keys: Array<'A' | 'B' | 'C' | 'D'> = ['A', 'B', 'C', 'D'];
  let state = deterministicHash(`cult:${drill.drill_id}`) || 1;
  const nextRand = () => {
    state ^= state << 13;
    state ^= state >>> 17;
    state ^= state << 5;
    return (state >>> 0) / 0x100000000;
  };
  const copy = [...drill.options];
  for (let i = copy.length - 1; i > 0; i -= 1) {
    const j = Math.floor(nextRand() * (i + 1));
    const tmp = copy[i];
    copy[i] = copy[j];
    copy[j] = tmp;
  }
  return copy.map((opt, idx) => ({
    ...opt,
    key: keys[idx] ?? opt.key,
  }));
}
