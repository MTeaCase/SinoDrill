import type { NumericRating } from './fsrs';
import { getCultureCategoryLabel, getTextbookShortLabel } from './labels';
import type { ExamScopePref, ExamScopeStage } from '@/types/contracts';

export interface ScopeFilterCandidate {
  drill_id: string;
  stage_tags: string[];
  is_textbook: boolean;
  textbook_volume?: string | null;
  category?: string;
  genre?: 'prose' | 'poetry';
}

export function resolveEffectiveStage(
  pref: Pick<ExamScopePref, 'stage'> | undefined,
  activeWordbookStage: 'junior' | 'senior' | 'all' | undefined
): 'all' | 'junior' | 'senior' {
  const stage: ExamScopeStage = pref?.stage ?? 'auto';
  if (stage === 'auto') {
    if (activeWordbookStage === 'junior' || activeWordbookStage === 'senior') {
      return activeWordbookStage;
    }
    return 'all';
  }
  return stage;
}

export function matchesExamScope(
  drill: ScopeFilterCandidate,
  pref: ExamScopePref | undefined,
  activeWordbookStage: 'junior' | 'senior' | 'all' | undefined
): boolean {
  const effectiveStage = resolveEffectiveStage(pref, activeWordbookStage);
  if (effectiveStage !== 'all' && !drill.stage_tags.includes(effectiveStage)) {
    return false;
  }

  const scope = pref?.scope ?? 'all';
  if (scope === 'textbook_all') {
    if (!drill.is_textbook) return false;
  } else if (scope === 'extracurricular') {
    if (drill.is_textbook) return false;
  } else if (scope.startsWith('cat:')) {
    const targetCategory = scope.slice(4);
    if (drill.category !== targetCategory) return false;
  } else if (scope !== 'all') {
    if (drill.textbook_volume !== scope) return false;
  }

  if (pref?.genre && pref.genre !== 'all' && drill.genre) {
    if (drill.genre !== pref.genre) return false;
  }

  return true;
}

export function filterDrillsByScope<T extends ScopeFilterCandidate>(
  drills: T[],
  pref: ExamScopePref | undefined,
  activeWordbookStage: 'junior' | 'senior' | 'all' | undefined
): T[] {
  return drills.filter((d) => matchesExamScope(d, pref, activeWordbookStage));
}

export function formatExamScopeLabel(
  pref: ExamScopePref | undefined,
  activeWordbookStage: 'junior' | 'senior' | 'all' | undefined
): string {
  const effectiveStage = resolveEffectiveStage(pref, activeWordbookStage);
  const stageLabel =
    effectiveStage === 'junior'
      ? '初中'
      : effectiveStage === 'senior'
        ? '高中'
        : '全部';
  const scope = pref?.scope ?? 'all';
  let scopeLabel = '全部';
  if (scope === 'textbook_all') {
    scopeLabel = '课内全册';
  } else if (scope === 'extracurricular') {
    scopeLabel = '课外迁移';
  } else if (scope.startsWith('cat:')) {
    scopeLabel = getCultureCategoryLabel(scope.slice(4));
  } else if (scope !== 'all') {
    scopeLabel = getTextbookShortLabel(scope);
  }
  const genreSuffix =
    pref?.genre === 'prose' ? '·文言' : pref?.genre === 'poetry' ? '·诗词' : '';
  return `${stageLabel} · ${scopeLabel}${genreSuffix}`;
}

/**
 * Pure daily-FSRS retry decision (`QUIZ_ENGINE_SPEC.md §8.1`):
 * - Non-retry Again(1): commit 1 review log (>=1d tomorrow) and append 1 retry copy (`isRetry: true`).
 * - Retry card answer: immediate reinforcement only; never duplicate `review_logs`.
 *   If still wrong on retry (`rating === 1`), append retry again until passed once.
 */
export function evaluateSessionRetryDecision(
  rating: NumericRating,
  isRetry: boolean
): {
  shouldWriteReviewLog: boolean;
  shouldAppendSessionRetry: boolean;
} {
  if (isRetry) {
    return {
      shouldWriteReviewLog: false,
      shouldAppendSessionRetry: rating === 1,
    };
  }
  return {
    shouldWriteReviewLog: true,
    shouldAppendSessionRetry: rating === 1,
  };
}

/**
 * Sub-Mode 6A — Interactive Scoring-Point Selection (`QUIZ_ENGINE_SPEC.md §8.4`).
 */
export function gradeTranslationBlanks(input: {
  totalPoints: number;
  wrongPoints: number;
  usedHint: boolean;
  elapsedMs: number;
}): { isCorrect: boolean; rating: NumericRating } {
  const { totalPoints, wrongPoints, usedHint, elapsedMs } = input;
  if (wrongPoints === 0 && !usedHint && elapsedMs <= 25000) {
    return { isCorrect: true, rating: 4 };
  }
  if (wrongPoints === 0 && !usedHint && elapsedMs > 25000) {
    return { isCorrect: true, rating: 3 };
  }
  if (wrongPoints === 0 && usedHint) {
    return { isCorrect: true, rating: 2 };
  }
  if (wrongPoints === 1 && totalPoints >= 3 && !usedHint) {
    return { isCorrect: false, rating: 2 };
  }
  return { isCorrect: false, rating: 1 };
}

/**
 * Sub-Mode 6B — Full-Sentence Self-Evaluation (`QUIZ_ENGINE_SPEC.md §8.4`).
 */
export function gradeTranslationSelfEval(input: {
  totalChecklist: number;
  checkedCount: number;
  usedHint: boolean;
  elapsedMs: number;
}): { isCorrect: boolean; rating: NumericRating; ratio: number } {
  const ratio = input.totalChecklist > 0 ? input.checkedCount / input.totalChecklist : 0;
  if (ratio >= 1.0 && !input.usedHint && input.elapsedMs <= 30000) {
    return { isCorrect: true, rating: 4, ratio: 1 };
  }
  if (ratio >= 1.0 && !input.usedHint) {
    return { isCorrect: true, rating: 3, ratio: 1 };
  }
  if ((ratio >= 1.0 && input.usedHint) || (ratio >= 0.7 && ratio < 1.0)) {
    return { isCorrect: ratio >= 1.0, rating: 2, ratio };
  }
  return { isCorrect: false, rating: 1, ratio };
}

/**
 * Mode 7 — Ancient Cultural Knowledge Grading (`QUIZ_ENGINE_SPEC.md §8.5`).
 */
export function gradeCultureDrill(input: {
  isCorrectOption: boolean;
  usedHint: boolean;
  elapsedMs: number;
}): { isCorrect: boolean; rating: NumericRating } {
  if (!input.isCorrectOption) {
    return { isCorrect: false, rating: 1 };
  }
  if (input.usedHint) {
    return { isCorrect: true, rating: 2 };
  }
  if (input.elapsedMs <= 12000) {
    return { isCorrect: true, rating: 4 };
  }
  return { isCorrect: true, rating: 3 };
}

export function deterministicShuffleStrings(items: string[], seed: string): string[] {
  const copy = [...items];
  let hash = 0x811c9dc5;
  for (let i = 0; i < seed.length; i += 1) {
    hash ^= seed.charCodeAt(i);
    hash = Math.imul(hash, 0x01000193);
  }
  let state = hash >>> 0;
  const nextRand = () => {
    state = (Math.imul(state, 1664525) + 1013904223) >>> 0;
    return state / 0xffffffff;
  };
  for (let i = copy.length - 1; i > 0; i -= 1) {
    const j = Math.floor(nextRand() * (i + 1));
    [copy[i], copy[j]] = [copy[j], copy[i]];
  }
  return copy;
}
