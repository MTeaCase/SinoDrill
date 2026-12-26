import badgesConfig from '@shared/schema/badges_config.json';
import { getShanghaiStudyDayKey } from './fsrs';
import type { ReviewLogRecord } from '@/types/contracts';

export type BadgeMetricKey =
  | 'max_streak_days'
  | 'mastered_core_senses'
  | 'engaged_passages'
  | 'resolved_mistakes'
  | 'mastered_punctuation_drills'
  | 'mastered_dictation_drills'
  | 'mastered_translation_and_culture_drills';

export interface BadgeMetrics {
  max_streak_days: number;
  mastered_core_senses: number;
  engaged_passages: number;
  resolved_mistakes: number;
  mastered_punctuation_drills: number;
  mastered_dictation_drills: number;
  mastered_translation_and_culture_drills: number;
}

export interface BadgeConfigItem {
  badge_id: string;
  category: 'streak' | 'vocab' | 'reading' | 'exam';
  seal_text: string;
  title: string;
  description: string;
  metric: BadgeMetricKey;
  threshold: number;
  accent: 'primary' | 'secondary' | 'accentSeal';
}

export interface ComputedBadge extends BadgeConfigItem {
  currentValue: number;
  progress: number;
  unlocked: boolean;
}

export const BADGE_CATEGORIES = badgesConfig.categories as Array<{
  id: 'streak' | 'vocab' | 'reading' | 'exam';
  label: string;
}>;

export const BADGE_DEFINITIONS = badgesConfig.badges as BadgeConfigItem[];

/**
 * Deterministic longest consecutive `Asia/Shanghai` `04:00 CST` study-day streak across all
 * `review_logs` (including `study_learn` entries), matching FSRS due dates and daily quotas.
 */
export function computeMaxStreakDays(reviewLogs: Pick<ReviewLogRecord, 'reviewed_at'>[]): number {
  const daySet = new Set<string>();
  for (const log of reviewLogs) {
    const dt = new Date(log.reviewed_at);
    if (Number.isNaN(dt.getTime())) continue;
    daySet.add(getShanghaiStudyDayKey(dt));
  }
  if (daySet.size === 0) return 0;

  const sortedDays = Array.from(daySet).sort();
  let maxStreak = 1;
  let currentStreak = 1;

  for (let i = 1; i < sortedDays.length; i += 1) {
    const prevMs = Date.parse(`${sortedDays[i - 1]}T00:00:00Z`);
    const curMs = Date.parse(`${sortedDays[i]}T00:00:00Z`);
    const diffDays = Math.round((curMs - prevMs) / 86400000);
    if (diffDays === 1) {
      currentStreak += 1;
      if (currentStreak > maxStreak) maxStreak = currentStreak;
    } else if (diffDays > 1) {
      currentStreak = 1;
    }
  }
  return maxStreak;
}

/**
 * Evaluates all 14 offline ancient-seal learning badges deterministically from `BadgeMetrics`.
 */
export function computeBadgeStates(metrics: BadgeMetrics): {
  badges: ComputedBadge[];
  unlockedIds: string[];
  unlockedCount: number;
  totalCount: number;
} {
  const badges: ComputedBadge[] = BADGE_DEFINITIONS.map((def) => {
    const rawVal = Math.max(0, metrics[def.metric] ?? 0);
    const unlocked = rawVal >= def.threshold;
    const progress = Math.min(1, rawVal / Math.max(1, def.threshold));
    return {
      ...def,
      currentValue: rawVal,
      progress,
      unlocked,
    };
  });
  const unlockedIds = badges.filter((b) => b.unlocked).map((b) => b.badge_id);
  return {
    badges,
    unlockedIds,
    unlockedCount: unlockedIds.length,
    totalCount: badges.length,
  };
}

const SEEN_BADGES_STORAGE_KEY = 'sinodrill-seen-badges-v1';

export function getSeenBadgeIds(): Set<string> {
  if (typeof window === 'undefined') return new Set();
  try {
    const raw = window.localStorage.getItem(SEEN_BADGES_STORAGE_KEY);
    if (!raw) return new Set();
    const arr = JSON.parse(raw);
    return Array.isArray(arr) ? new Set(arr.filter((x) => typeof x === 'string')) : new Set();
  } catch {
    return new Set();
  }
}

export function markBadgesSeen(ids: string[]): void {
  if (typeof window === 'undefined') return;
  try {
    window.localStorage.setItem(SEEN_BADGES_STORAGE_KEY, JSON.stringify(Array.from(new Set(ids))));
  } catch {
    // Ignore storage quota errors
  }
}

const READ_PASSAGES_STORAGE_KEY = 'sinodrill-read-passages-v1';

export function recordReadPassage(passageId: string): void {
  if (typeof window === 'undefined' || !passageId) return;
  try {
    const raw = window.localStorage.getItem(READ_PASSAGES_STORAGE_KEY);
    const arr: string[] = raw ? JSON.parse(raw) : [];
    if (!arr.includes(passageId)) {
      arr.push(passageId);
      window.localStorage.setItem(READ_PASSAGES_STORAGE_KEY, JSON.stringify(arr));
    }
  } catch {
    // Ignore
  }
}

export function setReadPassageIds(ids: string[]): void {
  if (typeof window === 'undefined') return;
  try {
    const clean = Array.from(new Set(ids.filter((x) => typeof x === 'string' && x.trim().length > 0)));
    window.localStorage.setItem(READ_PASSAGES_STORAGE_KEY, JSON.stringify(clean));
  } catch {
    // Ignore
  }
}

export function getReadPassageIds(): string[] {
  if (typeof window === 'undefined') return [];
  try {
    const raw = window.localStorage.getItem(READ_PASSAGES_STORAGE_KEY);
    if (!raw) return [];
    const arr = JSON.parse(raw);
    return Array.isArray(arr) ? arr.filter((x): x is string => typeof x === 'string') : [];
  } catch {
    return [];
  }
}
