import { readFileSync } from 'node:fs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { getReadPassageIds, setReadPassageIds } from '@/core/badges';
import { exportBackup, importBackup } from '@/core/backup';
import {
  generateSyncKey,
  pushToCloud,
  saveSyncKey,
  syncWithCloud,
  type SyncStorage,
} from '@/core/cloudSync';
import { SinoDrillDB, ensureDefaultSettings } from '@/db/schema';
import {
  compareSemver,
  computeSha256Hex,
  installOrUpdatePack,
} from '@/packs/packManager';
import type { BackupV1, PackManifest, RegistryPackItem } from '@/types/contracts';

function createMemoryStorage(): SyncStorage {
  const map = new Map<string, string>();
  return {
    getItem: (k) => map.get(k) ?? null,
    setItem: (k, v) => {
      map.set(k, v);
    },
    removeItem: (k) => {
      map.delete(k);
    },
  };
}

async function sha256Json(obj: unknown): Promise<{ text: string; sha256: string; size: number }> {
  const text = JSON.stringify(obj);
  const bytes = new TextEncoder().encode(text);
  const sha256 = await computeSha256Hex(bytes.buffer as ArrayBuffer);
  return { text, sha256, size: bytes.byteLength };
}

beforeEach(() => {
  if (typeof window !== 'undefined' && typeof window.localStorage?.setItem !== 'function') {
    Object.defineProperty(window, 'localStorage', {
      value: createMemoryStorage(),
      configurable: true,
    });
  }
  setReadPassageIds([]);
});

describe('Audit cecd84c regression tests (v1.3.8)', () => {
  it('reverses audit #1: rejects invalid backup payloads before mutating DB or read_passages', async () => {
    const db = new SinoDrillDB(`audit-cecd84c-restore-${Date.now()}`);
    await db.open();
    try {
      const empty = await exportBackup(db);

      // Seed rich existing local state
      await ensureDefaultSettings(db);
      await db.settings.update('user', { dailyNewLimit: 33 });
      await db.bookmarks.put({
        target_type: 'entry',
        target_id: 'a',
        created_at: '2026-12-01T00:00:00.000Z',
      });
      await db.sense_states.put({
        sense_id: 's_keep_01',
        state: 'Review',
        due: '2026-12-20T20:00:00.000Z',
        stability: 5.5,
        difficulty: 4.5,
        elapsed_days: 1,
        scheduled_days: 5,
        learning_steps: 0,
        reps: 2,
        lapses: 0,
        last_review: '2026-12-15T10:00:00.000Z',
        recent_sentence_ids: ['sent_keep_01'],
      });
      await db.drill_states.put({
        drill_id: 'd_punct_keep_01',
        state: 'Learning',
        due: '2026-12-16T20:00:00.000Z',
        stability: 1.0,
        difficulty: 5.0,
        elapsed_days: 0,
        scheduled_days: 1,
        learning_steps: 0,
        reps: 1,
        lapses: 0,
        last_review: '2026-12-15T10:00:00.000Z',
      });
      await db.review_logs.put({
        log_id: 'log_keep_01',
        target_type: 'sense',
        target_id: 's_keep_01',
        exercise_mode: 'context_choice',
        rating: 3,
        state_before: 'New',
        due_before: '2026-12-15T10:00:00.000Z',
        stability_before: 0,
        difficulty_before: 0,
        elapsed_days: 0,
        scheduled_days: 5,
        response_ms: 1200,
        used_hint: false,
        is_correct: true,
        reviewed_at: '2026-12-15T10:00:00.000Z',
      });
      setReadPassageIds(['p_g7a_01', 'p_hs_req1_01']);

      const snapshotBefore = {
        settings: await db.settings.get('user'),
        bookmarks: await db.bookmarks.toArray(),
        senses: await db.sense_states.toArray(),
        drills: await db.drill_states.toArray(),
        logs: await db.review_logs.toArray(),
        readPassages: getReadPassageIds(),
      };

      const invalidPayloads: Array<{ label: string; payload: unknown }> = [
        {
          label: 'installed_packs as object',
          payload: { ...empty, installed_packs: {} },
        },
        {
          label: 'installed_packs containing null',
          payload: { ...empty, installed_packs: [null] },
        },
        {
          label: 'installed_packs with invalid installed_at date',
          payload: {
            ...empty,
            installed_packs: [
              { pack_id: 'core-exam-v1', version: '1.1.0', installed_at: 'not-a-valid-date' },
            ],
          },
        },
        {
          label: 'installed_packs with invalid pack_id',
          payload: {
            ...empty,
            installed_packs: [
              { pack_id: 'BAD_ID!', version: '1.1.0', installed_at: '2026-12-01T00:00:00.000Z' },
            ],
          },
        },
        {
          label: 'sense_states with invalid FSRS state',
          payload: {
            ...empty,
            sense_states: [
              {
                sense_id: 's_bad_01',
                state: 'CorruptedState',
                due: '2026-12-20T00:00:00.000Z',
                stability: 1,
                difficulty: 5,
                elapsed_days: 0,
                scheduled_days: 1,
                reps: 1,
                lapses: 0,
                last_review: null,
                recent_sentence_ids: [],
              },
            ],
          },
        },
        {
          label: 'sense_states with invalid due date',
          payload: {
            ...empty,
            sense_states: [
              {
                sense_id: 's_bad_02',
                state: 'Review',
                due: '2026-99-99',
                stability: 1,
                difficulty: 5,
                elapsed_days: 0,
                scheduled_days: 1,
                reps: 1,
                lapses: 0,
                last_review: null,
                recent_sentence_ids: [],
              },
            ],
          },
        },
        {
          label: 'sense_states with negative stability',
          payload: {
            ...empty,
            sense_states: [
              {
                sense_id: 's_bad_03',
                state: 'Review',
                due: '2026-12-20T00:00:00.000Z',
                stability: -2,
                difficulty: 5,
                elapsed_days: 0,
                scheduled_days: 1,
                reps: 1,
                lapses: 0,
                last_review: null,
                recent_sentence_ids: [],
              },
            ],
          },
        },
        {
          label: 'read_passages containing null',
          payload: {
            ...empty,
            read_passages: ['p_g7a_01', null],
          },
        },
      ];

      for (const tc of invalidPayloads) {
        await expect(
          importBackup(db, tc.payload, { mode: 'replace_all', overwriteSettings: true }),
          tc.label
        ).rejects.toThrow();

        // Ensure error is NOT the old runtime `map` TypeError
        try {
          await importBackup(db, tc.payload, { mode: 'replace_all', overwriteSettings: true });
        } catch (err) {
          expect(String(err), tc.label).not.toMatch(/map is not a function/i);
        }

        expect(await db.settings.get('user'), tc.label).toEqual(snapshotBefore.settings);
        expect(await db.bookmarks.toArray(), tc.label).toEqual(snapshotBefore.bookmarks);
        expect(await db.sense_states.toArray(), tc.label).toEqual(snapshotBefore.senses);
        expect(await db.drill_states.toArray(), tc.label).toEqual(snapshotBefore.drills);
        expect(await db.review_logs.toArray(), tc.label).toEqual(snapshotBefore.logs);
        expect(getReadPassageIds(), tc.label).toEqual(snapshotBefore.readPassages);
      }

      // Union bookmark semantics (audit #4 documented contract)
      const old = await exportBackup(db);
      await db.bookmarks.delete(['entry', 'a']);
      expect(await db.bookmarks.count()).toBe(0);
      await importBackup(db, old, { mode: 'smart_merge' });
      expect(await db.bookmarks.count()).toBe(1);
    } finally {
      await db.delete();
    }
  });

  it('reverses audit #3: self-heals cleared punctuation_drills even when shard hashes are intact', async () => {
    const db = new SinoDrillDB(`audit-cecd84c-pack-${Date.now()}`);
    await db.open();
    try {
      const root = '../public/packs/';
      const registry = JSON.parse(readFileSync(`${root}registry.json`, 'utf8')) as {
        packs: RegistryPackItem[];
      };
      const item = registry.packs.find((p) => p.pack_id === 'extra-exam-v1')!;
      const fetchLocal: typeof fetch = async (url) => {
        const filename = String(url).split('/').pop()!;
        return new Response(readFileSync(`${root}extra-exam-v1/${filename}`));
      };

      await db.installed_packs.put({
        pack_id: 'core-exam-v1',
        version: '1.1.0',
        installed_at: new Date().toISOString(),
      });

      const install = (force?: boolean) =>
        installOrUpdatePack(db, item, undefined, undefined, fetchLocal, force ? { force } : undefined);

      await install();
      expect(await db.punctuation_drills.count()).toBe(250);
      expect(await db.dictation_drills.count()).toBe(300);

      // Preserve user drill state across self-heal
      await db.drill_states.put({
        drill_id: 'd_punct_user_keep',
        state: 'Review',
        due: '2026-12-25T20:00:00.000Z',
        stability: 4,
        difficulty: 5,
        elapsed_days: 1,
        scheduled_days: 4,
        learning_steps: 0,
        reps: 2,
        lapses: 0,
        last_review: '2026-12-21T08:00:00.000Z',
      });

      // Simulate missing table while installed_shards hashes remain intact
      await db.punctuation_drills.clear();
      expect(await db.punctuation_drills.count()).toBe(0);

      await install();
      expect(await db.punctuation_drills.count()).toBe(250);
      expect(await db.dictation_drills.count()).toBe(300);
      expect((await db.drill_states.get('d_punct_user_keep'))?.stability).toBe(4);

      // Explicit force reload also works cleanly
      await db.dictation_drills.clear();
      await install(true);
      expect(await db.dictation_drills.count()).toBe(300);
    } finally {
      await db.delete();
    }
  });

  it('audit #2: attaches If-None-Match: * / If-Match and auto-merges on 412 conflict with bounded retries', async () => {
    const db = new SinoDrillDB(`audit-cecd84c-sync-${Date.now()}`);
    await db.open();
    const storage = createMemoryStorage();
    const syncKey = generateSyncKey(32);
    saveSyncKey(syncKey, storage);

    try {
      await db.review_logs.put({
        log_id: 'log_device_a',
        target_type: 'sense',
        target_id: 's_bing_01',
        exercise_mode: 'context_choice',
        rating: 3,
        state_before: 'New',
        due_before: '2026-12-20T00:00:00.000Z',
        stability_before: 0,
        difficulty_before: 0,
        elapsed_days: 0,
        scheduled_days: 1,
        response_ms: 900,
        used_hint: false,
        is_correct: true,
        reviewed_at: '2026-12-20T08:00:00.000Z',
      });

      let remoteBackup: BackupV1 | null = null;
      let remoteEtag = '"etag-initial"';
      const observedPushHeaders: Array<{ ifMatch: string | null; ifNoneMatch: string | null }> = [];
      let injectRace412 = false;

      const deviceBLog = {
        log_id: 'log_device_b',
        target_type: 'sense' as const,
        target_id: 's_ai_01',
        exercise_mode: 'context_choice' as const,
        rating: 3 as const,
        state_before: 'New' as const,
        due_before: '2026-12-20T00:00:00.000Z',
        stability_before: 0,
        difficulty_before: 0,
        elapsed_days: 0,
        scheduled_days: 1,
        response_ms: 850,
        used_hint: false,
        is_correct: true,
        reviewed_at: '2026-12-20T08:01:00.000Z',
      };

      const mockFetch: typeof fetch = vi.fn(async (input, init) => {
        const url = String(input);
        const headers = new Headers(init?.headers);

        if (url.endsWith('/api/sync/pull')) {
          if (!remoteBackup) {
            return new Response(JSON.stringify({ ok: false, error: 'SYNC_NOT_FOUND' }), {
              status: 404,
            });
          }
          return new Response(JSON.stringify(remoteBackup), {
            status: 200,
            headers: {
              'Content-Type': 'application/json',
              ETag: remoteEtag,
              'X-Sync-Updated-At': remoteBackup.exported_at,
            },
          });
        }

        if (url.endsWith('/api/sync/push')) {
          const ifMatch = headers.get('If-Match');
          const ifNoneMatch = headers.get('If-None-Match');
          observedPushHeaders.push({ ifMatch, ifNoneMatch });

          if (injectRace412) {
            injectRace412 = false;
            // Device B wins the race and updates cloud before A's push lands
            remoteEtag = '"etag-device-b"';
            remoteBackup = {
              ...remoteBackup!,
              exported_at: '2026-12-20T08:01:30.000Z',
              review_logs: [deviceBLog],
            };
            return new Response(
              JSON.stringify({
                ok: false,
                error: 'ETAG_MISMATCH',
                message: '云端已被其他设备更新',
                current_etag: remoteEtag,
              }),
              {
                status: 412,
                headers: { 'Content-Type': 'application/json', ETag: remoteEtag },
              }
            );
          }

          if (ifMatch && ifMatch !== remoteEtag) {
            return new Response(
              JSON.stringify({ ok: false, error: 'ETAG_MISMATCH', current_etag: remoteEtag }),
              { status: 412, headers: { 'Content-Type': 'application/json', ETag: remoteEtag } }
            );
          }

          remoteBackup = JSON.parse(String(init?.body)) as BackupV1;
          remoteEtag = `"etag-v${observedPushHeaders.length + 1}"`;
          return new Response(
            JSON.stringify({
              ok: true,
              updated_at: '2026-12-20T08:02:00.000Z',
              etag: remoteEtag,
              size_bytes: 512,
            }),
            { status: 200, headers: { 'Content-Type': 'application/json', ETag: remoteEtag } }
          );
        }

        throw new Error(`Unexpected URL: ${url}`);
      });

      // 1) Initial push sends If-None-Match: *
      const res1 = await syncWithCloud(db, {
        syncKey,
        apiBaseUrl: 'https://sinodrill-edge.mteacase.dpdns.org',
        storage,
        fetchImpl: mockFetch,
      });
      expect(res1.action).toBe('pushed_initial');
      expect(observedPushHeaders[0]).toEqual({ ifMatch: null, ifNoneMatch: '*' });

      // 2) Device A records a new local log, concurrent Device B write triggers 412 ->
      //    automatic re-pull, smart merge, and retry with If-Match
      await db.review_logs.put({
        log_id: 'log_device_a_2',
        target_type: 'sense',
        target_id: 's_bing_02',
        exercise_mode: 'context_choice',
        rating: 3,
        state_before: 'New',
        due_before: '2026-12-20T00:00:00.000Z',
        stability_before: 0,
        difficulty_before: 0,
        elapsed_days: 0,
        scheduled_days: 1,
        response_ms: 820,
        used_hint: false,
        is_correct: true,
        reviewed_at: '2026-12-20T08:01:15.000Z',
      });
      injectRace412 = true;
      const res2 = await syncWithCloud(db, {
        syncKey,
        apiBaseUrl: 'https://sinodrill-edge.mteacase.dpdns.org',
        storage,
        fetchImpl: mockFetch,
      });
      expect(res2.action).toBe('merged_and_pushed');
      expect(res2.conflictRetries).toBe(1);
      expect(observedPushHeaders[1].ifMatch).toBe('"etag-v2"');
      expect(observedPushHeaders[2].ifMatch).toBe('"etag-device-b"');

      // Both device A and device B logs survive!
      const finalLogIds = remoteBackup!.review_logs.map((l) => l.log_id).sort();
      expect(finalLogIds).toEqual(['log_device_a', 'log_device_a_2', 'log_device_b']);

      // 3) Exhausting max retries (2) throws a clear Chinese error
      const always412Fetch: typeof fetch = vi.fn(async (input) => {
        const url = String(input);
        if (url.endsWith('/api/sync/pull')) {
          return new Response(JSON.stringify(remoteBackup), {
            status: 200,
            headers: { 'Content-Type': 'application/json', ETag: '"etag-loop"' },
          });
        }
        return new Response(JSON.stringify({ ok: false, error: 'ETAG_MISMATCH' }), {
          status: 412,
          headers: { 'Content-Type': 'application/json', ETag: '"etag-loop-next"' },
        });
      });
      await db.review_logs.put({
        ...deviceBLog,
        log_id: 'log_force_conflict',
      });
      await expect(
        syncWithCloud(db, {
          syncKey,
          apiBaseUrl: 'https://sinodrill-edge.mteacase.dpdns.org',
          maxConflictRetries: 2,
          storage,
          fetchImpl: always412Fetch,
        })
      ).rejects.toThrow(/重试 2 次/);

      // 4) Explicit forceOverwrite omits If-Match / If-None-Match
      observedPushHeaders.length = 0;
      await pushToCloud(db, {
        syncKey,
        apiBaseUrl: 'https://sinodrill-edge.mteacase.dpdns.org',
        forceOverwrite: true,
        storage,
        fetchImpl: mockFetch,
      });
      expect(observedPushHeaders[0]).toEqual({ ifMatch: null, ifNoneMatch: null });
    } finally {
      await db.delete();
    }
  });

  it('audit #6: rejects incompatible min_app_version and removes obsolete rows when shards are dropped', async () => {
    expect(compareSemver('1.3.8', '1.3.8')).toBe(0);
    expect(compareSemver('2.0.0', '1.3.8')).toBe(1);
    expect(compareSemver('1.3.7', '1.3.8')).toBe(-1);

    const db = new SinoDrillDB(`audit-cecd84c-upgrade-${Date.now()}`);
    await db.open();
    try {
      const e1 = await sha256Json({
        entries: [
          {
            entry_id: 'e_keep',
            char: '爱',
            category: 'shici',
            stage_tags: ['junior'],
            wordbook_ids: ['wb_test'],
            radical: '爫',
            ids_decomposition: '⿳爫冖友',
            etymology_branches: [
              {
                branch_id: 'b_1',
                trad_form: '愛',
                seal_glyph_key: null,
                shuowen_raw: '',
                shuowen_plain: '',
                extension_summary: '',
                sense_graph: { nodes: [], edges: [] },
              },
            ],
            senses: [
              {
                sense_id: 's_keep',
                branch_id: 'b_1',
                trad_form: '愛',
                pinyin: 'ài',
                pos: '动',
                gloss: '喜爱',
                textbook_gloss_align: '喜爱',
                stage_tags: ['junior'],
                grammar_tags: [],
                mnemonic_tip: '',
                extra_distractors: [],
                verified: true,
              },
            ],
          },
        ],
      });
      const e2 = await sha256Json({
        entries: [
          {
            entry_id: 'e_obsolete',
            char: '兵',
            category: 'shici',
            stage_tags: ['junior'],
            wordbook_ids: ['wb_test'],
            radical: '八',
            ids_decomposition: '⿱丘八',
            etymology_branches: [
              {
                branch_id: 'b_2',
                trad_form: '兵',
                seal_glyph_key: null,
                shuowen_raw: '',
                shuowen_plain: '',
                extension_summary: '',
                sense_graph: { nodes: [], edges: [] },
              },
            ],
            senses: [
              {
                sense_id: 's_obsolete',
                branch_id: 'b_2',
                trad_form: '兵',
                pinyin: 'bīng',
                pos: '名',
                gloss: '兵器',
                textbook_gloss_align: '兵器',
                stage_tags: ['junior'],
                grammar_tags: [],
                mnemonic_tip: '',
                extra_distractors: [],
                verified: true,
              },
            ],
          },
        ],
      });

      const manifestV1Obj: PackManifest = {
        schema_version: 1,
        pack_id: 'test-pack-v1',
        pack_type: 'extra',
        title: '测试包',
        version: '1.0.0',
        min_app_version: '1.0.0',
        curriculum_standard: 'CN-TongBian-2024',
        stage_coverage: ['junior'],
        counts: {
          wordbooks: 0,
          entries: 2,
          senses: 2,
          sentences: 0,
          grammar_drills: 0,
          passages: 0,
          seal_glyphs: 0,
        },
        shards: [
          { kind: 'entries', file: 'entries_01.json', sha256: e1.sha256, size_bytes: e1.size, item_count: 1 },
          { kind: 'entries', file: 'entries_02.json', sha256: e2.sha256, size_bytes: e2.size, item_count: 1 },
        ],
        dependencies: [],
      };
      const m1 = await sha256Json(manifestV1Obj);

      // v2 drops entries_02.json while entries_01.json hash stays identical
      const manifestV2Obj: PackManifest = {
        ...manifestV1Obj,
        version: '2.0.0',
        counts: { ...manifestV1Obj.counts, entries: 1, senses: 1 },
        shards: [
          { kind: 'entries', file: 'entries_01.json', sha256: e1.sha256, size_bytes: e1.size, item_count: 1 },
        ],
      };
      const m2 = await sha256Json(manifestV2Obj);

      // v3 requires higher app version 9.9.9
      const manifestV3Obj: PackManifest = {
        ...manifestV2Obj,
        version: '3.0.0',
        min_app_version: '9.9.9',
      };
      const m3 = await sha256Json(manifestV3Obj);

      const files = new Map<string, string>([
        ['entries_01.json', e1.text],
        ['entries_02.json', e2.text],
      ]);
      let activeManifestText = m1.text;
      const mockFetch: typeof fetch = async (url) => {
        const name = String(url).split('/').pop()!;
        if (name === 'manifest.json') return new Response(activeManifestText);
        const content = files.get(name);
        if (!content) return new Response('Not found', { status: 404 });
        return new Response(content);
      };

      const baseRegistryItem: RegistryPackItem = {
        pack_id: 'test-pack-v1',
        pack_type: 'extra',
        title: '测试包',
        version: '1.0.0',
        min_app_version: '1.0.0',
        bundled: false,
        stage_coverage: ['junior'],
        manifest_url: 'test-pack-v1/manifest.json',
        manifest_sha256: m1.sha256,
        total_size_bytes: e1.size + e2.size,
      };

      // Install v1 (2 entries)
      await installOrUpdatePack(db, baseRegistryItem, '/packs', undefined, mockFetch, {
        appVersion: '1.3.8',
      });
      expect((await db.entries.toArray()).map((e) => e.entry_id).sort()).toEqual([
        'e_keep',
        'e_obsolete',
      ]);
      expect(await db.lexicon_index.count()).toBe(2);

      // Upgrade to v2 (entries_02.json dropped while entries_01.json hash unchanged) -> obsolete rows removed!
      activeManifestText = m2.text;
      await installOrUpdatePack(
        db,
        { ...baseRegistryItem, version: '2.0.0', manifest_sha256: m2.sha256 },
        '/packs',
        undefined,
        mockFetch,
        { appVersion: '1.3.8' }
      );
      expect((await db.entries.toArray()).map((e) => e.entry_id)).toEqual(['e_keep']);
      expect((await db.senses.toArray()).map((s) => s.sense_id)).toEqual(['s_keep']);
      expect((await db.lexicon_index.toArray()).map((i) => i.entry_id)).toEqual(['e_keep']);

      // Attempt incompatible v3 -> rejected and v2 remains intact
      activeManifestText = m3.text;
      await expect(
        installOrUpdatePack(
          db,
          {
            ...baseRegistryItem,
            version: '3.0.0',
            min_app_version: '9.9.9',
            manifest_sha256: m3.sha256,
          },
          '/packs',
          undefined,
          mockFetch,
          { appVersion: '1.3.8' }
        )
      ).rejects.toThrow(/9\.9\.9/);

      expect((await db.installed_packs.get('test-pack-v1'))?.version).toBe('2.0.0');
      expect((await db.entries.toArray()).map((e) => e.entry_id)).toEqual(['e_keep']);
    } finally {
      await db.delete();
    }
  });
});
