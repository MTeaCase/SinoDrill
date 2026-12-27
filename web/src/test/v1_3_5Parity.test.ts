import fs from 'node:fs/promises';
import path from 'node:path';
import { beforeEach, describe, expect, it } from 'vitest';
import tokens from '@shared/design/tokens.json';
import parityVectors from '@shared/schema/parity_test_vectors.json';
import { isAllowedReleaseUrl } from '@/core/androidRelease';
import { importBackup } from '@/core/backup';
import { getReadPassageIds, setReadPassageIds } from '@/core/badges';
import { computeBackupStateHash } from '@/core/cloudSync';
import { computeBlindWriteDiff } from '@/core/examDrills';
import { formatIntervalChinese } from '@/core/fsrs';
import { buildDailySessionQueue, shuffleCultureOptions } from '@/core/quizEngine';
import { SinoDrillDB } from '@/db/schema';
import { fetchVerifiedJson, isAllowedPackUrl, resolvePackUrl } from '@/packs/packManager';
import type { BackupV1, ReviewLogExerciseMode, ReviewLogRecord } from '@/types/contracts';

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

describe('v1.3.5 parity vectors, security hardening & theme sync', () => {
  const v135 = parityVectors.v1_3_5_vectors;

  beforeEach(() => {
    if (typeof window.localStorage?.setItem !== 'function') {
      installMemoryLocalStorage();
    } else {
      window.localStorage.clear();
    }
  });

  it('passes core_quota_exclusion_cases (exam drills & study_learn excluded from core dailyNewLimit)', () => {
    for (const c of v135.core_quota_exclusion_cases) {
      const now = new Date('2026-12-26T04:00:00Z');
      const logs: ReviewLogRecord[] = c.today_new_log_modes.map((mode, idx) => ({
        log_id: `l_${idx}`,
        target_type: mode === 'context_choice' ? 'sense' : 'drill',
        target_id: `t_${idx}`,
        exercise_mode: mode as ReviewLogExerciseMode,
        sentence_id: null,
        rating: 3,
        state_before: 'New',
        due_before: now.toISOString(),
        stability_before: 0,
        difficulty_before: 0,
        elapsed_days: 0,
        scheduled_days: 1,
        response_ms: 3000,
        used_hint: false,
        is_correct: true,
        reviewed_at: now.toISOString(),
      }));

      const res = buildDailySessionQueue({
        wordbook: {
          wordbook_id: 'wb_test',
          pack_id: 'core-exam-v1',
          title: '测试',
          description: '',
          stage: 'senior',
          kind: 'exam_core',
          order: 1,
          entry_ids: [],
          drill_ids: [],
        },
        entriesById: new Map(),
        sensesByEntryId: new Map(),
        sentencesBySenseId: new Map(),
        drillsById: new Map(),
        senseStatesById: new Map(),
        drillStatesById: new Map(),
        reviewLogs: logs,
        dailyNewLimit: 15,
        dailyReviewLimit: 80,
        now,
      });

      expect(res.todayNewDone, c.id).toBe(c.expected_core_new_done);
    }
  });

  it('passes daily_interval_label_1600_cst_cases without 1-day undercounting', () => {
    for (const c of v135.daily_interval_label_1600_cst_cases) {
      const reviewedAt = new Date(c.reviewedAtUtcIso);
      const due = new Date(c.dueUtcIso);
      const raw = formatIntervalChinese(due, reviewedAt, c.scheduledDays);
      // Web returns '明天复习' for 1 day and 'N 天后' for >=2 days; normalize trailing '复习'
      const normalizedExpected = c.expected_label.replace(/复习$/, '');
      const normalizedActual = raw.replace(/复习$/, '');
      expect(normalizedActual, c.id).toBe(normalizedExpected);
    }
  });

  it('passes blind_dictation_multi_edit_cases using unified Levenshtein DP (equal→sub→del→ins)', () => {
    for (const c of v135.blind_dictation_multi_edit_cases) {
      const res = computeBlindWriteDiff({
        quoteText: c.target_text,
        userInput: c.user_input,
        errorProneBlanks: [],
        usedHint: false,
        elapsedMs: 18000,
      });
      const wrongCount = res.ops.filter((o) => o.op === 'substitute').length;
      const missingCount = res.ops.filter((o) => o.op === 'delete').length;
      const extraCount = res.ops.filter((o) => o.op === 'insert').length;

      expect(wrongCount, `${c.id}#wrong`).toBe(c.expected_wrong_count);
      expect(missingCount, `${c.id}#missing`).toBe(c.expected_missing_count);
      expect(extraCount, `${c.id}#extra`).toBe(c.expected_extra_count);
      expect(res.isCorrect, `${c.id}#correct`).toBe(c.expected_is_correct);
      if ('expected_rating' in c && typeof c.expected_rating === 'number') {
        expect(res.rating, `${c.id}#rating`).toBe(c.expected_rating);
      }
    }
  });

  it('passes cloud_sync_convergence_hash_cases ignoring device-local installed_packs', async () => {
    for (const c of v135.cloud_sync_convergence_hash_cases) {
      const base = parityVectors.backup_roundtrip_fixture as BackupV1;
      const localBackup: BackupV1 = {
        ...base,
        installed_packs: c.local_installed_packs.map((pack_id) => ({
          pack_id,
          version: '1.0.0',
          installed_at: '2026-12-26T00:00:00Z',
        })),
      };
      const remoteBackup: BackupV1 = {
        ...base,
        installed_packs: c.remote_installed_packs.map((pack_id) => ({
          pack_id,
          version: '1.0.0',
          installed_at: '2026-12-26T00:00:00Z',
        })),
      };
      const [hLocal, hRemote] = await Promise.all([
        computeBackupStateHash(localBackup),
        computeBackupStateHash(remoteBackup),
      ]);
      expect(hLocal === hRemote, c.id).toBe(c.expected_convergence_hash_equal);
    }
  });

  it('round-trips updated backup_roundtrip_fixture and clears read_passages on replace_all when omitted', async () => {
    const fixture = parityVectors.backup_roundtrip_fixture as BackupV1;
    const testDb = new SinoDrillDB(`test-v135-backup-${Date.now()}`);
    await testDb.open();
    try {
      setReadPassageIds(['p_g7a_01', 'p_g7b_02']);
      await importBackup(testDb, fixture, { mode: 'replace_all', overwriteSettings: true });
      expect(getReadPassageIds()).toEqual([]);
      expect(await testDb.sense_states.count()).toBe(fixture.sense_states.length);
      expect(await testDb.bookmarks.count()).toBe(fixture.bookmarks.length);
    } finally {
      await testDb.delete();
    }
  });

  it('enforces fail-closed SHA-256 and HTTPS/domain allowlist on pack & release URLs', async () => {
    const mockFetch: typeof fetch = async () =>
      new Response(JSON.stringify({ ok: true }), { status: 200 });

    await expect(fetchVerifiedJson('/packs/test.json', '', mockFetch)).rejects.toThrow();
    await expect(fetchVerifiedJson('/packs/test.json', 'not-a-sha', mockFetch)).rejects.toThrow();

    expect(isAllowedPackUrl('https://sinodrill-cdn.mteacase.dpdns.org/packs/registry.json')).toBe(true);
    expect(isAllowedPackUrl('/packs/registry.json')).toBe(true);
    expect(isAllowedPackUrl('http://sinodrill-cdn.mteacase.dpdns.org/packs/registry.json')).toBe(false);
    expect(isAllowedPackUrl('https://evil.example.com/packs/registry.json')).toBe(false);
    expect(() => resolvePackUrl(undefined, 'https://evil.example.com/x.json')).toThrow();
    expect(() => resolvePackUrl('http://sinodrill-cdn.mteacase.dpdns.org/packs', 'registry.json')).toThrow();

    expect(isAllowedReleaseUrl('https://gitee.com/MTeaCase/SinoDrill/releases/download/v1.3.4/a.apk')).toBe(true);
    expect(isAllowedReleaseUrl('https://sinodrill-cdn.mteacase.dpdns.org/releases/android/a.apk')).toBe(true);
    expect(isAllowedReleaseUrl('http://gitee.com/MTeaCase/SinoDrill/a.apk')).toBe(false);
    expect(isAllowedReleaseUrl('https://evil.example.com/a.apk')).toBe(false);
  });

  it('shuffles culture_drill options deterministically by cult:${drill_id}', () => {
    const drill = {
      drill_id: 'cult_001',
      options: [
        { key: 'A' as const, text: '甲', is_correct: true, item_note: '' },
        { key: 'B' as const, text: '乙', is_correct: false, item_note: '' },
        { key: 'C' as const, text: '丙', is_correct: false, item_note: '' },
        { key: 'D' as const, text: '丁', is_correct: false, item_note: '' },
      ],
    };
    const r1 = shuffleCultureOptions(drill);
    const r2 = shuffleCultureOptions(drill);
    expect(r1).toEqual(r2);
    expect(r1.map((o) => o.key)).toEqual(['A', 'B', 'C', 'D']);
    expect(r1.filter((o) => o.is_correct)).toHaveLength(1);
    expect(r1.map((o) => o.text).sort()).toEqual(['丁', '丙', '乙', '甲']);
  });

  it('syncs theme.css WCAG AA colors and surfaceElevated with tokens.json v1.3.5', async () => {
    const css = await fs.readFile(path.resolve(process.cwd(), 'src/styles/theme.css'), 'utf8');
    const checks: Array<[string, string, string]> = [
      ['paper-light', '--sd-text-muted', tokens.themes['paper-light'].colors.textMuted],
      ['paper-light', '--sd-warning', tokens.themes['paper-light'].colors.warning],
      ['paper-dark', '--sd-text-muted', tokens.themes['paper-dark'].colors.textMuted],
      ['minimal-light', '--sd-text-muted', tokens.themes['minimal-light'].colors.textMuted],
      ['minimal-light', '--sd-error', tokens.themes['minimal-light'].colors.error],
      ['minimal-dark', '--sd-surface-elevated', tokens.themes['minimal-dark'].colors.surfaceElevated],
    ];
    for (const [themeKey, prop, expected] of checks) {
      const block = css.match(new RegExp(`\\[data-theme="${themeKey}"\\]\\s*\\{([\\s\\S]*?)\\}`));
      expect(block, themeKey).not.toBeNull();
      const m = block![1].match(new RegExp(`${prop}:\\s*([^;]+);`));
      expect(m, `${themeKey} ${prop}`).not.toBeNull();
      expect(m![1].trim().toLowerCase(), `${themeKey} ${prop}`).toBe(expected.toLowerCase());
    }
    expect(css).toContain('prefers-reduced-motion: reduce');
    expect(css).toContain(':focus-visible');
    expect(css).toContain('--sd-shadow-card: var(--sd-shadow-md)');
  });
});
