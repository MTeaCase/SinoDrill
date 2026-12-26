import fs from 'node:fs/promises';
import path from 'node:path';
import { beforeEach, describe, expect, it } from 'vitest';
import tokens from '@shared/design/tokens.json';
import parityVectors from '@shared/schema/parity_test_vectors.json';
import {
  exportBackup,
  importBackup,
  mergeReadPassageIds,
} from '@/core/backup';
import {
  computeMaxStreakDays,
  getReadPassageIds,
  setReadPassageIds,
} from '@/core/badges';
import {
  alignDueToShanghaiStudyDay0400,
  previewAllRatings,
} from '@/core/fsrs';
import {
  DEFAULT_USER_SETTINGS,
  SinoDrillDB,
  updateUserSettings,
} from '@/db/schema';
import { countQuizReviews } from '@/pages/StatsPage';
import type { ExerciseMode } from '@/types/contracts';

function installMemoryLocalStorage() {
  const store = new Map<string, string>();
  const mockStorage: Storage = {
    get length() {
      return store.size;
    },
    clear() {
      store.clear();
    },
    getItem(key: string) {
      return store.has(key) ? store.get(key)! : null;
    },
    key(index: number) {
      return Array.from(store.keys())[index] ?? null;
    },
    removeItem(key: string) {
      store.delete(key);
    },
    setItem(key: string, value: string) {
      store.set(key, String(value));
    },
  };
  Object.defineProperty(window, 'localStorage', {
    value: mockStorage,
    configurable: true,
    writable: true,
  });
}

describe('v1.3.4 parity test vectors & stability guards', () => {
  const v134 = parityVectors.v1_3_4_vectors;

  beforeEach(() => {
    if (typeof window.localStorage?.setItem !== 'function') {
      installMemoryLocalStorage();
    } else {
      window.localStorage.clear();
    }
  });

  it('passes all multi_day_0400_cst_due_cases and aligns every preview rating >= 1d to 04:00 CST', () => {
    for (const c of v134.multi_day_0400_cst_due_cases) {
      const reviewedAt = new Date(c.reviewedAtUtcIso);
      const aligned = alignDueToShanghaiStudyDay0400(reviewedAt, c.scheduledDays);
      expect(aligned.toISOString(), c.id).toBe(new Date(c.expectedDueUtcIso).toISOString());

      // Also verify every rating preview produced by previewAllRatings aligns to 04:00 CST
      const previews = previewAllRatings(undefined, reviewedAt, false);
      for (const rating of [1, 2, 3, 4] as const) {
        const p = previews[rating];
        expect(p.card.scheduled_days, `${c.id}#r${rating}`).toBeGreaterThanOrEqual(1);
        expect(p.card.due.getUTCHours(), `${c.id}#r${rating}`).toBe(20);
        expect(p.card.due.getUTCMinutes(), `${c.id}#r${rating}`).toBe(0);
        expect(p.card.due.getUTCSeconds(), `${c.id}#r${rating}`).toBe(0);
        expect(p.card.due.getUTCMilliseconds(), `${c.id}#r${rating}`).toBe(0);
        expect(p.card.due.toISOString(), `${c.id}#r${rating}`).toBe(
          alignDueToShanghaiStudyDay0400(reviewedAt, p.card.scheduled_days).toISOString()
        );
      }
    }
  });

  it('passes all streak_0400_cst_cases using Asia/Shanghai 04:00 study day rollover', () => {
    for (const c of v134.streak_0400_cst_cases) {
      const logs = c.reviewedAtUtcIsos.map((reviewed_at) => ({ reviewed_at }));
      expect(computeMaxStreakDays(logs), c.id).toBe(c.expected_max_streak_days);
    }
  });

  it('passes all stats_total_reviews_cases excluding study_learn', () => {
    for (const c of v134.stats_total_reviews_cases) {
      const logs = c.exercise_modes.map((exercise_mode) => ({
        exercise_mode: exercise_mode as ExerciseMode | 'study_learn',
      }));
      expect(countQuizReviews(logs), c.id).toBe(c.expected_total_reviews);
    }
  });

  it('passes all backup_read_passages_merge_cases via helper and importBackup smart_merge', async () => {
    for (const c of v134.backup_read_passages_merge_cases) {
      expect(
        mergeReadPassageIds(c.local_read_passages, c.remote_read_passages),
        c.id
      ).toEqual(c.expected_merged_sorted);

      const db = new SinoDrillDB(`test-v134-merge-${c.id}-${Date.now()}`);
      await db.open();
      try {
        setReadPassageIds(c.remote_read_passages);
        const remoteBackup = await exportBackup(db);
        setReadPassageIds(c.local_read_passages);
        await importBackup(db, remoteBackup, {
          mode: 'smart_merge',
          overwriteSettings: false,
        });
        expect(getReadPassageIds(), `${c.id}#importBackup`).toEqual(c.expected_merged_sorted);
      } finally {
        await db.delete();
      }
    }
  });

  it('syncs --sd-on-error across all 4 themes with tokens.json v1.3.4', async () => {
    const cssPath = path.resolve(process.cwd(), 'src/styles/theme.css');
    const css = await fs.readFile(cssPath, 'utf8');
    for (const [themeKey, themeVal] of Object.entries(tokens.themes)) {
      const blockMatch = css.match(new RegExp(`\\[data-theme="${themeKey}"\\]\\s*\\{([\\s\\S]*?)\\}`));
      expect(blockMatch, themeKey).not.toBeNull();
      const onErrorMatch = blockMatch![1].match(/--sd-on-error:\s*([^;]+);/);
      expect(onErrorMatch, `${themeKey} --sd-on-error`).not.toBeNull();
      expect(onErrorMatch![1].trim().toLowerCase(), themeKey).toBe(
        themeVal.colors.onError.toLowerCase()
      );
    }
  });

  it('updateUserSettings safely creates defaults when user settings row is absent', async () => {
    const db = new SinoDrillDB(`test-v134-settings-${Date.now()}`);
    await db.open();
    try {
      expect(await db.settings.get('user')).toBeUndefined();
      const updated = await updateUserSettings(
        { themeStyle: 'minimal', colorMode: 'dark', dailyNewLimit: 25 },
        db
      );
      expect(updated.id).toBe('user');
      expect(updated.themeStyle).toBe('minimal');
      expect(updated.colorMode).toBe('dark');
      expect(updated.dailyNewLimit).toBe(25);
      expect(updated.dailyReviewLimit).toBe(DEFAULT_USER_SETTINGS.dailyReviewLimit);
      expect(updated.ttsRate).toBe(DEFAULT_USER_SETTINGS.ttsRate);

      const stored = await db.settings.get('user');
      expect(stored).toEqual(updated);
    } finally {
      await db.delete();
    }
  });
});
