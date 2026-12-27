import {
  createEmptyCard,
  fsrs,
  generatorParameters,
  Rating,
  State,
  type Card,
  type RecordLog,
} from 'ts-fsrs';
import fsrsConfig from '@shared/schema/fsrs_config.json';
import type { DrillFsrsState, FsrsStateString, SenseFsrsState } from '@/types/contracts';

export const FSRS_CONFIG_VERSION = fsrsConfig.fsrs_config_version;
export const MASTERY_MIN_STABILITY_DAYS = fsrsConfig.mastery_threshold.min_stability_days;
export const MIN_INTERVAL_DAYS = fsrsConfig.min_interval_days ?? 1;
export const SESSION_REQUEUE_ON_AGAIN = fsrsConfig.session_requeue_on_again ?? true;

const DAY_MS = 86400000;
const CST_OFFSET_MS = 8 * 60 * 60 * 1000;
const STUDY_DAY_ROLLOVER_HOUR_CST = 4;

/**
 * Returns the next `Asia/Shanghai (UTC+08:00)` 04:00 study-day boundary strictly after `now`.
 * - At 2026-12-18 23:30 CST (15:30Z) -> 2026-12-19 04:00 CST (2026-12-18T20:00:00.000Z)
 * - At 2026-12-19 01:00 CST (17:00Z) -> 2026-12-19 04:00 CST (2026-12-18T20:00:00.000Z)
 */
export function getNextShanghaiStudyDay0400(now: Date, addExtraDays = 0): Date {
  const cstMs = now.getTime() + CST_OFFSET_MS;
  const cstDate = new Date(cstMs);
  const year = cstDate.getUTCFullYear();
  const month = cstDate.getUTCMonth();
  const day = cstDate.getUTCDate();
  const hour = cstDate.getUTCHours();

  // Today's 04:00 CST represented as UTC ms
  const today0400UtcMs = Date.UTC(year, month, day, STUDY_DAY_ROLLOVER_HOUR_CST, 0, 0, 0) - CST_OFFSET_MS;
  const baseNextMs =
    hour < STUDY_DAY_ROLLOVER_HOUR_CST ? today0400UtcMs : today0400UtcMs + DAY_MS;
  return new Date(baseNextMs + Math.max(0, addExtraDays) * DAY_MS);
}

/**
 * Returns the current `Asia/Shanghai (UTC+08:00)` study-day start (04:00 CST) as a `Date`.
 */
export function getShanghaiStudyDayStart(now: Date): Date {
  return new Date(getNextShanghaiStudyDay0400(now).getTime() - DAY_MS);
}

/**
 * Returns the `Asia/Shanghai` study-day label `YYYY-MM-DD` for a given UTC timestamp.
 * Hours 00:00..03:59 CST belong to the previous calendar day.
 */
export function getShanghaiStudyDayKey(date: Date): string {
  const shiftedMs = date.getTime() + CST_OFFSET_MS - STUDY_DAY_ROLLOVER_HOUR_CST * 3600000;
  return new Date(shiftedMs).toISOString().slice(0, 10);
}

export function computeStudyLearnSchedule(
  now: Date,
  action: 'learn_tomorrow' | 'skip_familiar'
): {
  state: FsrsStateString;
  reps: number;
  stability: number;
  difficulty: number;
  scheduled_days: number;
  due: string;
} {
  const cfg = fsrsConfig.study_learn_initial_card;
  if (action === 'skip_familiar') {
    const days = cfg.skip_familiar_scheduled_days ?? 7;
    return {
      state: 'Review',
      reps: 1,
      stability: cfg.skip_familiar_stability_days ?? 7.0,
      difficulty: cfg.difficulty ?? 5.0,
      scheduled_days: days,
      due: getNextShanghaiStudyDay0400(now, days - 1).toISOString(),
    };
  }
  const days = cfg.scheduled_days ?? 1;
  return {
    state: 'Review',
    reps: cfg.reps ?? 1,
    stability: cfg.stability_days ?? 1.0,
    difficulty: cfg.difficulty ?? 5.0,
    scheduled_days: days,
    due: getNextShanghaiStudyDay0400(now, days - 1).toISOString(),
  };
}

export type NumericRating = 1 | 2 | 3 | 4;

export interface RatingMappingInput {
  correct: boolean;
  usedHint: boolean;
  hesitatedOrChanged: boolean;
  elapsedMs: number;
  markedEasy: boolean;
}

/**
 * Deterministic rating suggestion matching `parity_test_vectors.json`:
 * - Wrong or hint used -> Again (1)
 * - Hesitated/changed selection or slow (> 12s) -> Hard (2)
 * - Explicitly marked Easy ("太简单 · 斩") or fast (<= 3.5s) -> Easy (4)
 * - Otherwise -> Good (3)
 */
export function mapResponseToRating(input: RatingMappingInput): NumericRating {
  if (!input.correct || input.usedHint) {
    return 1;
  }
  if (input.hesitatedOrChanged || input.elapsedMs > 12000) {
    return 2;
  }
  if (input.markedEasy || input.elapsedMs <= 3500) {
    return 4;
  }
  return 3;
}

export function isMastered(state: FsrsStateString, stability: number): boolean {
  return state === fsrsConfig.mastery_threshold.required_state && stability >= MASTERY_MIN_STABILITY_DAYS;
}

export function stateEnumToString(state: State): FsrsStateString {
  switch (state) {
    case State.New:
      return 'New';
    case State.Learning:
      return 'Learning';
    case State.Review:
      return 'Review';
    case State.Relearning:
      return 'Relearning';
    default:
      return 'New';
  }
}

export function stateStringToEnum(state: FsrsStateString): State {
  switch (state) {
    case 'New':
      return State.New;
    case 'Learning':
      return State.Learning;
    case 'Review':
      return State.Review;
    case 'Relearning':
      return State.Relearning;
    default:
      return State.New;
  }
}

export function numericRatingToEnum(rating: NumericRating): Rating {
  switch (rating) {
    case 1:
      return Rating.Again;
    case 2:
      return Rating.Hard;
    case 3:
      return Rating.Good;
    case 4:
      return Rating.Easy;
  }
}

export function createScheduler(enableFuzz = fsrsConfig.enable_fuzz) {
  return fsrs(
    generatorParameters({
      request_retention: fsrsConfig.request_retention,
      maximum_interval: fsrsConfig.maximum_interval,
      w: fsrsConfig.w,
      enable_short_term: fsrsConfig.enable_short_term,
      enable_fuzz: enableFuzz,
    })
  );
}

export function toTsFsrsCard(
  stored: Pick<
    SenseFsrsState | DrillFsrsState,
    | 'state'
    | 'due'
    | 'stability'
    | 'difficulty'
    | 'elapsed_days'
    | 'scheduled_days'
    | 'learning_steps'
    | 'reps'
    | 'lapses'
    | 'last_review'
  > | undefined,
  now: Date
): Card {
  if (!stored) {
    return createEmptyCard(now);
  }
  return {
    due: new Date(stored.due),
    stability: stored.stability,
    difficulty: stored.difficulty,
    elapsed_days: stored.elapsed_days,
    scheduled_days: stored.scheduled_days,
    learning_steps: stored.learning_steps ?? 0,
    reps: stored.reps,
    lapses: stored.lapses,
    state: stateStringToEnum(stored.state),
    last_review: stored.last_review ? new Date(stored.last_review) : undefined,
  };
}

export function fromTsFsrsCard(card: Card): Omit<DrillFsrsState, 'drill_id'> {
  return {
    state: stateEnumToString(card.state),
    due: card.due.toISOString(),
    stability: Number(card.stability.toFixed(4)),
    difficulty: Number(card.difficulty.toFixed(4)),
    elapsed_days: card.elapsed_days,
    scheduled_days: card.scheduled_days,
    learning_steps: card.learning_steps,
    reps: card.reps,
    lapses: card.lapses,
    last_review: card.last_review ? card.last_review.toISOString() : null,
  };
}

export interface RatingPreview {
  rating: NumericRating;
  label: string;
  intervalLabel: string;
  nextDue: string;
  card: Card;
}

/**
 * Pure day-level interval formatting (v1.3.5 `fsrs-6-v2-daily`):
 * ALWAYS derives day count from `scheduledDays` (or `Asia/Shanghai` 04:00 study-day difference),
 * NEVER raw `Math.round((due - now) / 86400000)` which undercounts by 1 day after 16:00 CST.
 */
export function formatIntervalChinese(
  due: Date,
  now: Date,
  scheduledDays?: number
): string {
  let days: number;
  if (typeof scheduledDays === 'number' && Number.isFinite(scheduledDays) && scheduledDays >= 1) {
    days = Math.round(scheduledDays);
  } else {
    const startNow = getShanghaiStudyDayStart(now).getTime();
    const startDue = getShanghaiStudyDayStart(due).getTime();
    days = Math.round((startDue - startNow) / DAY_MS);
  }
  days = Math.max(MIN_INTERVAL_DAYS, days);
  if (days === 1) {
    return '明天复习';
  }
  if (days < 30) {
    return `${days} 天后`;
  }
  const months = Math.round(days / 30);
  if (months < 12) {
    return `${months} 个月后`;
  }
  const years = (days / 365).toFixed(1).replace(/\.0$/, '');
  return `${years} 年后`;
}

/**
 * Aligns any daily FSRS interval (`scheduledDays >= 1`) to the `04:00 CST` boundary of its
 * target study day (Anki-style study-day rollover).
 */
export function alignDueToShanghaiStudyDay0400(now: Date, scheduledDays: number): Date {
  const safeDays = Math.max(MIN_INTERVAL_DAYS, Math.round(scheduledDays || 0));
  return getNextShanghaiStudyDay0400(now, safeDays - 1);
}

function clampDailyCard(card: Card, now: Date): Card {
  const scheduledDays = Math.max(MIN_INTERVAL_DAYS, Math.round(card.scheduled_days || 0));
  // Align EVERY daily interval (>= 1d) to the 04:00 CST boundary of its scheduled study day
  // (Anki-style rollover), matching Android FsrsEngine.review and v1_3_4_vectors.
  const clampedDue = alignDueToShanghaiStudyDay0400(now, scheduledDays);
  return {
    ...card,
    state: card.state === State.New ? State.Review : card.state,
    due: clampedDue,
    scheduled_days: scheduledDays,
  };
}

export function previewAllRatings(
  stored: SenseFsrsState | DrillFsrsState | undefined,
  now: Date,
  enableFuzz = false
): Record<NumericRating, RatingPreview> {
  const scheduler = createScheduler(enableFuzz);
  const card = toTsFsrsCard(stored, now);
  const recordLog: RecordLog = scheduler.repeat(card, now);

  const labels: Record<NumericRating, string> = {
    1: '重来',
    2: '困难',
    3: '良好',
    4: '简单',
  };

  const buildPreview = (rating: NumericRating, rawCard: Card): RatingPreview => {
    const safeCard = clampDailyCard(rawCard, now);
    return {
      rating,
      label: labels[rating],
      intervalLabel: formatIntervalChinese(safeCard.due, now, safeCard.scheduled_days),
      nextDue: safeCard.due.toISOString(),
      card: safeCard,
    };
  };

  return {
    1: buildPreview(1, recordLog[Rating.Again].card),
    2: buildPreview(2, recordLog[Rating.Hard].card),
    3: buildPreview(3, recordLog[Rating.Good].card),
    4: buildPreview(4, recordLog[Rating.Easy].card),
  };
}
