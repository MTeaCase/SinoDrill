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

export function formatIntervalChinese(due: Date, now: Date): string {
  const diffMs = Math.max(0, due.getTime() - now.getTime());
  const minutes = Math.round(diffMs / 60000);
  if (minutes < 60) {
    return `${Math.max(1, minutes)}分钟`;
  }
  const hours = Math.round(minutes / 60);
  if (hours < 24) {
    return `${hours}小时`;
  }
  const days = Math.round(diffMs / 86400000);
  if (days < 30) {
    return `${Math.max(1, days)}天`;
  }
  const months = Math.round(days / 30);
  if (months < 12) {
    return `${months}个月`;
  }
  const years = (days / 365).toFixed(1).replace(/\.0$/, '');
  return `${years}年`;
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

  return {
    1: {
      rating: 1,
      label: labels[1],
      intervalLabel: formatIntervalChinese(recordLog[Rating.Again].card.due, now),
      nextDue: recordLog[Rating.Again].card.due.toISOString(),
      card: recordLog[Rating.Again].card,
    },
    2: {
      rating: 2,
      label: labels[2],
      intervalLabel: formatIntervalChinese(recordLog[Rating.Hard].card.due, now),
      nextDue: recordLog[Rating.Hard].card.due.toISOString(),
      card: recordLog[Rating.Hard].card,
    },
    3: {
      rating: 3,
      label: labels[3],
      intervalLabel: formatIntervalChinese(recordLog[Rating.Good].card.due, now),
      nextDue: recordLog[Rating.Good].card.due.toISOString(),
      card: recordLog[Rating.Good].card,
    },
    4: {
      rating: 4,
      label: labels[4],
      intervalLabel: formatIntervalChinese(recordLog[Rating.Easy].card.due, now),
      nextDue: recordLog[Rating.Easy].card.due.toISOString(),
      card: recordLog[Rating.Easy].card,
    },
  };
}
