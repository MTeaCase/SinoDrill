import type { NumericRating } from './fsrs';
import type { ErrorProneBlank } from '@/types/contracts';

/**
 * Renders classical Chinese text with '/' inserted according to the half-open prefix convention:
 * break index `k` (1 <= k <= chars.length - 1) places '/' immediately after `chars[0..k-1]`.
 */
export function renderSlashedText(rawText: string, breakIndices: number[]): string {
  const chars = Array.from(rawText);
  const validBreaks = Array.from(
    new Set(breakIndices.filter((k) => Number.isInteger(k) && k >= 1 && k < chars.length))
  ).sort((a, b) => a - b);

  if (validBreaks.length === 0) return rawText;

  const breakSet = new Set(validBreaks);
  let out = '';
  for (let i = 0; i < chars.length; i += 1) {
    out += chars[i];
    if (breakSet.has(i + 1)) {
      out += '/';
    }
  }
  return out;
}

export interface PunctuationGradeInput {
  rawText: string;
  breakIndices: number[];
  acceptableExtraBreaks?: number[];
  userBreaks: number[];
  usedHint: boolean;
  elapsedMs: number;
}

export interface PunctuationGradeResult {
  slashedText: string;
  missedBreaks: number[];
  wrongBreaks: number[];
  acceptedExtraBreaks: number[];
  errorCount: number;
  isCorrect: boolean;
  rating: NumericRating;
}

/**
 * Deterministic grading & FSRS-6 auto-rating for classical punctuation drills (Mode 4).
 */
export function gradePunctuationDrill(input: PunctuationGradeInput): PunctuationGradeResult {
  const requiredSorted = Array.from(new Set(input.breakIndices)).sort((a, b) => a - b);
  const required = new Set(requiredSorted);
  const acceptable = new Set(input.acceptableExtraBreaks ?? []);
  const selectedSorted = Array.from(new Set(input.userBreaks)).sort((a, b) => a - b);
  const selected = new Set(selectedSorted);

  const missedBreaks = requiredSorted.filter((k) => !selected.has(k));
  const acceptedExtraBreaks = selectedSorted.filter((k) => acceptable.has(k) && !required.has(k));
  const wrongBreaks = selectedSorted.filter((k) => !required.has(k) && !acceptable.has(k));

  const errorCount = missedBreaks.length + wrongBreaks.length;
  const isCorrect = errorCount === 0;

  let rating: NumericRating;
  if (errorCount === 0) {
    if (input.usedHint) {
      rating = 2;
    } else if (input.elapsedMs <= 8000) {
      rating = 4;
    } else {
      rating = 3;
    }
  } else if (errorCount === 1 && required.size >= 3 && !input.usedHint) {
    rating = 2;
  } else {
    rating = 1;
  }

  return {
    slashedText: renderSlashedText(input.rawText, requiredSorted),
    missedBreaks,
    wrongBreaks,
    acceptedExtraBreaks,
    errorCount,
    isCorrect,
    rating,
  };
}

export interface BlankTileGradeInput {
  totalBlanks: number;
  wrongBlankCount: number;
  usedHint: boolean;
  elapsedMs: number;
}

export interface BlankTileGradeResult {
  isCorrect: boolean;
  rating: NumericRating;
}

/**
 * Deterministic FSRS-6 auto-rating for Sub-Mode 5A (Error-Prone Blank Tile Selection).
 */
export function gradeBlankTileDictation(input: BlankTileGradeInput): BlankTileGradeResult {
  const isCorrect = input.wrongBlankCount === 0;
  let rating: NumericRating;

  if (input.wrongBlankCount === 0) {
    if (input.usedHint) {
      rating = 2;
    } else if (input.elapsedMs <= 6000) {
      rating = 4;
    } else {
      rating = 3;
    }
  } else if (input.wrongBlankCount === 1 && input.totalBlanks >= 3 && !input.usedHint) {
    rating = 2;
  } else {
    rating = 1;
  }

  return { isCorrect, rating };
}

const DICTATION_STRIP_CHAR_RE =
  /^[\s\u3000，。！？、；：“”‘’（）《》〈〉【】—…·,.!?;:"'()[\]<>\-_/\\~～]$/;

export interface NormalizedDictationText {
  normalizedText: string;
  chars: string[];
  /** For each normalized code point index k, stores its 0-based Unicode code-point index in the original text. */
  origIndices: number[];
}

export function normalizeForDictation(text: string): NormalizedDictationText {
  const rawChars = Array.from(text);
  const chars: string[] = [];
  const origIndices: number[] = [];

  for (let i = 0; i < rawChars.length; i += 1) {
    const ch = rawChars[i];
    if (!DICTATION_STRIP_CHAR_RE.test(ch)) {
      chars.push(ch);
      origIndices.push(i);
    }
  }

  return {
    normalizedText: chars.join(''),
    chars,
    origIndices,
  };
}

export type DictationDiffOp =
  | { op: 'equal'; expected: string; actual: string; quote_index: number }
  | { op: 'substitute'; expected: string; actual: string; quote_index: number }
  | { op: 'delete'; expected: string; quote_index: number }
  | { op: 'insert'; actual: string };

export interface BlindWriteDiffInput {
  quoteText: string;
  errorProneBlanks: Array<Pick<ErrorProneBlank, 'span' | 'char'>>;
  userInput: string;
  usedHint: boolean;
  elapsedMs: number;
}

export interface BlindWriteDiffResult {
  normalizedQuote: string;
  normalizedInput: string;
  ops: DictationDiffOp[];
  nonEqualOps: Array<Exclude<DictationDiffOp, { op: 'equal' }>>;
  editDistance: number;
  missedErrorProneBlanks: string[];
  isCorrect: boolean;
  rating: NumericRating;
}

/**
 * Computes exact Unicode code-point Levenshtein DP alignment (`equal -> sub -> del -> ins`)
 * and strict exam-grade scoring for Sub-Mode 5B (Full-Sentence Keyboard Blind Write Diff).
 */
export function computeBlindWriteDiff(input: BlindWriteDiffInput): BlindWriteDiffResult {
  const exp = normalizeForDictation(input.quoteText);
  const act = normalizeForDictation(input.userInput);
  const E = exp.chars;
  const A = act.chars;
  const m = E.length;
  const n = A.length;

  // Unified Levenshtein DP (v1.3.5 `QUIZ_ENGINE_SPEC §10`, `P2-14`)
  // Deterministic forward tie-break order: equal -> substitute -> delete -> insert
  const dp: number[][] = Array.from({ length: m + 1 }, () => new Array<number>(n + 1).fill(0));
  for (let i = 0; i <= m; i += 1) {
    dp[i][n] = m - i;
  }
  for (let j = 0; j <= n; j += 1) {
    dp[m][j] = n - j;
  }
  for (let i = m - 1; i >= 0; i -= 1) {
    for (let j = n - 1; j >= 0; j -= 1) {
      if (E[i] === A[j]) {
        dp[i][j] = dp[i + 1][j + 1];
      } else {
        dp[i][j] = 1 + Math.min(dp[i + 1][j + 1], dp[i + 1][j], dp[i][j + 1]);
      }
    }
  }

  const ops: DictationDiffOp[] = [];
  const equalExpectedIndices = new Set<number>();
  let i = 0;
  let j = 0;
  while (i < m || j < n) {
    if (i < m && j < n && E[i] === A[j]) {
      equalExpectedIndices.add(i);
      ops.push({
        op: 'equal',
        expected: E[i],
        actual: A[j],
        quote_index: exp.origIndices[i],
      });
      i += 1;
      j += 1;
    } else if (i < m && j < n && dp[i][j] === 1 + dp[i + 1][j + 1]) {
      ops.push({
        op: 'substitute',
        expected: E[i],
        actual: A[j],
        quote_index: exp.origIndices[i],
      });
      i += 1;
      j += 1;
    } else if (i < m && dp[i][j] === 1 + dp[i + 1][j]) {
      ops.push({
        op: 'delete',
        expected: E[i],
        quote_index: exp.origIndices[i],
      });
      i += 1;
    } else {
      ops.push({
        op: 'insert',
        actual: A[j],
      });
      j += 1;
    }
  }

  const nonEqualOps = ops.filter(
    (o): o is Exclude<DictationDiffOp, { op: 'equal' }> => o.op !== 'equal'
  );
  const editDistance = nonEqualOps.length;

  // Check whether any character inside each error_prone_blank span failed to align as equal
  const missedErrorProneBlanks: string[] = [];
  for (const blank of input.errorProneBlanks) {
    const [start, end] = blank.span;
    const targetEIndices: number[] = [];
    for (let k = 0; k < exp.origIndices.length; k += 1) {
      const origIdx = exp.origIndices[k];
      if (origIdx >= start && origIdx < end) {
        targetEIndices.push(k);
      }
    }
    const allMatched =
      targetEIndices.length > 0 && targetEIndices.every((eIdx) => equalExpectedIndices.has(eIdx));
    if (!allMatched) {
      missedErrorProneBlanks.push(blank.char);
    }
  }

  const isCorrect = editDistance === 0;
  let rating: NumericRating;
  if (editDistance === 0) {
    if (input.usedHint) {
      rating = 2;
    } else if (input.elapsedMs <= 15000) {
      rating = 4;
    } else {
      rating = 3;
    }
  } else if (
    editDistance === 1 &&
    missedErrorProneBlanks.length === 0 &&
    !input.usedHint
  ) {
    rating = 2;
  } else {
    rating = 1;
  }

  return {
    normalizedQuote: exp.normalizedText,
    normalizedInput: act.normalizedText,
    ops,
    nonEqualOps,
    editDistance,
    missedErrorProneBlanks,
    isCorrect,
    rating,
  };
}

/**
 * Mode 4 progressive hint penalty (`QUIZ_ENGINE_SPEC §7.3` & `v1_2_1_ux_vectors`):
 * First clue out of >=2 clues is a gentle nudge (no penalty); revealing >=2 clues
 * (or the sole clue when `totalClues === 1`) applies Hard(2) cap penalty.
 */
export function shouldPenalizePunctuationHint(
  totalClues: number,
  revealedCount: number
): boolean {
  if (revealedCount <= 0) return false;
  if (totalClues <= 1) return true;
  return revealedCount >= 2;
}

const CLAUSE_BREAK_PUNCTUATION_RE = /^[，。！？；：,.!?;:]$/;
const SKIP_WHITESPACE_RE = /^[\s\u3000]$/;

/**
 * Mode 5B non-spoiler blind-write clue (`QUIZ_ENGINE_SPEC §7.3`):
 * Reveals only the first character of each clause + blank slots (`出 _ _ _ _ _ ， 濯 _ _ _ _ _ 。`),
 * never exposing non-initial `error_prone_blanks[].char` characters.
 */
export function buildBlindDictationSlotsHint(quoteText: string): string {
  const tokens: string[] = [];
  let isClauseStart = true;

  for (const ch of Array.from(quoteText)) {
    if (SKIP_WHITESPACE_RE.test(ch)) continue;
    if (CLAUSE_BREAK_PUNCTUATION_RE.test(ch)) {
      tokens.push(ch);
      isClauseStart = true;
      continue;
    }
    if (/^[“”‘’《》〈〉（）()、]$/.test(ch)) {
      tokens.push(ch);
      continue;
    }
    if (isClauseStart) {
      tokens.push(ch);
      isClauseStart = false;
    } else {
      tokens.push('_');
    }
  }

  return tokens.join(' ');
}
