import type { NumericRating } from './fsrs';

export type MistakeStatus = 'active' | 'resolved' | 'none';

export interface MistakeLogInput {
  log_id?: string;
  is_correct: boolean;
  rating: NumericRating | number;
  reviewed_at: string;
}

export interface MistakeEvaluation {
  active: boolean;
  status: MistakeStatus;
  latestReviewedAt: string | null;
}

/**
 * Deterministic active-mistake evaluation aligned with QUIZ_ENGINE_SPEC §6.3 and
 * parity_test_vectors.json (`v1_2_vectors.mistake_notebook_cases`).
 */
export function evaluateMistakeStatus(
  lapses: number,
  reviewLogs: MistakeLogInput[]
): MistakeEvaluation {
  if (reviewLogs.length === 0) {
    const active = lapses > 0;
    return {
      active,
      status: active ? 'active' : 'none',
      latestReviewedAt: null,
    };
  }

  const sorted = [...reviewLogs].sort((a, b) => {
    const ta = new Date(a.reviewed_at).getTime();
    const tb = new Date(b.reviewed_at).getTime();
    if (ta !== tb) return ta - tb;
    return (a.log_id ?? '').localeCompare(b.log_id ?? '');
  });

  const latest = sorted[sorted.length - 1];

  if (!latest.is_correct) {
    return {
      active: true,
      status: 'active',
      latestReviewedAt: latest.reviewed_at,
    };
  }

  if (latest.rating >= 3) {
    const everWrong = lapses > 0 || sorted.some((l) => !l.is_correct);
    return {
      active: false,
      status: everWrong ? 'resolved' : 'none',
      latestReviewedAt: latest.reviewed_at,
    };
  }

  // latest.is_correct === true && latest.rating <= 2 (e.g. Hard(2) with hint)
  let lastClearedIdx = -1;
  for (let i = sorted.length - 2; i >= 0; i -= 1) {
    if (sorted[i].is_correct && sorted[i].rating >= 3) {
      lastClearedIdx = i;
      break;
    }
  }

  const hasWrongAfterLastClear = sorted.slice(lastClearedIdx + 1).some((l) => !l.is_correct);
  const hasUnresolvedImportedLapse = lapses > 0 && lastClearedIdx === -1;
  const active = hasWrongAfterLastClear || hasUnresolvedImportedLapse;

  return {
    active,
    status: active ? 'active' : 'none',
    latestReviewedAt: latest.reviewed_at,
  };
}

export type ExamCountdownStatus = 'upcoming' | 'today' | 'passed';

export interface ExamCountdownResult {
  targetDate: string;
  todayCst: string;
  rawDays: number;
  daysRemaining: number;
  status: ExamCountdownStatus;
  statusLabel: string | null;
}

function parseYyyyMmDdToUtcMidnightMs(dateStr: string): number {
  const [yStr, mStr, dStr] = dateStr.split('-');
  const y = Number(yStr);
  const m = Number(mStr);
  const d = Number(dStr);
  return Date.UTC(y, (m || 1) - 1, d || 1);
}

const CST_OFFSET_MS = 8 * 60 * 60 * 1000;
const DAY_MS = 24 * 60 * 60 * 1000;

/**
 * Computes Zhongkao/Gaokao countdown strictly in Mainland China Asia/Shanghai (`UTC+08:00`) calendar days.
 */
export function computeExamCountdown(
  targetDate: string,
  nowUtcIso: string = new Date().toISOString()
): ExamCountdownResult {
  const nowMs = new Date(nowUtcIso).getTime();
  const todayCst = new Date(nowMs + CST_OFFSET_MS).toISOString().slice(0, 10);

  const targetMidnight = parseYyyyMmDdToUtcMidnightMs(targetDate);
  const todayMidnight = parseYyyyMmDdToUtcMidnightMs(todayCst);
  const rawDays = Math.round((targetMidnight - todayMidnight) / DAY_MS);
  const daysRemaining = Math.max(0, rawDays);

  let status: ExamCountdownStatus;
  let statusLabel: string | null = null;
  if (rawDays > 0) {
    status = 'upcoming';
  } else if (rawDays === 0) {
    status = 'today';
    statusLabel = '今日开考';
  } else {
    status = 'passed';
    statusLabel = '已开考/已结束';
  }

  return {
    targetDate,
    todayCst,
    rawDays,
    daysRemaining,
    status,
    statusLabel,
  };
}

export interface ShanghaiDayBucket {
  dateCst: string;
  label: string;
  count: number;
}

/**
 * Converts a UTC ISO timestamp to Mainland China Asia/Shanghai (`UTC+08:00`) `YYYY-MM-DD`.
 */
export function toShanghaiDateStr(utcIso: string): string | null {
  const ms = new Date(utcIso).getTime();
  if (Number.isNaN(ms)) return null;
  return new Date(ms + CST_OFFSET_MS).toISOString().slice(0, 10);
}

/**
 * Computes the last 7 calendar days' review counts strictly in `Asia/Shanghai (UTC+08:00)`.
 */
export function computeShanghai7DayActivity(
  reviewTimestampsUtc: string[],
  nowUtcIso: string = new Date().toISOString()
): {
  todayCst: string;
  days: ShanghaiDayBucket[];
  countsByDate: Record<string, number>;
} {
  const nowMs = new Date(nowUtcIso).getTime();
  const todayCst = new Date(nowMs + CST_OFFSET_MS).toISOString().slice(0, 10);
  const todayMidnight = parseYyyyMmDdToUtcMidnightMs(todayCst);

  const countMap = new Map<string, number>();
  for (const ts of reviewTimestampsUtc) {
    const cstDate = toShanghaiDateStr(ts);
    if (!cstDate) continue;
    countMap.set(cstDate, (countMap.get(cstDate) ?? 0) + 1);
  }

  const days: ShanghaiDayBucket[] = [];
  const countsByDate: Record<string, number> = {};
  for (let offset = 6; offset >= 0; offset -= 1) {
    const dayDate = new Date(todayMidnight - offset * DAY_MS);
    const dateCst = dayDate.toISOString().slice(0, 10);
    const month = dayDate.getUTCMonth() + 1;
    const day = dayDate.getUTCDate();
    const count = countMap.get(dateCst) ?? 0;
    days.push({
      dateCst,
      label: `${month}/${day}`,
      count,
    });
    countsByDate[dateCst] = count;
  }

  return { todayCst, days, countsByDate };
}

/**
 * Computes the curriculum sense denominator strictly excluding extension packs whose
 * `wordbook_ids` is empty (such as `extra-shuowen-dict-v1`).
 */
export function computeCoreCurriculumSenseCount(
  entries: Array<{ wordbook_ids: string[]; sense_count?: number; senses?: unknown[] }>
): number {
  let total = 0;
  for (const e of entries) {
    if (!e.wordbook_ids || e.wordbook_ids.length === 0) continue;
    if (typeof e.sense_count === 'number') {
      total += e.sense_count;
    } else if (Array.isArray(e.senses)) {
      total += e.senses.length;
    }
  }
  return total;
}
