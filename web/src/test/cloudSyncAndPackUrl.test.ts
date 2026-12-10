import { describe, expect, it, vi } from 'vitest';
import {
  DEFAULT_SYNC_API_BASE_URL,
  generateSyncKey,
  getSyncApiBaseUrl,
  isValidSyncKey,
  loadSyncMeta,
  pullFromCloud,
  pushToCloud,
  saveSyncKey,
  syncWithCloud,
  type SyncStorage,
} from '@/core/cloudSync';
import { getDefaultPackBaseUrl, resolvePackUrl } from '@/packs/packManager';
import { SinoDrillDB } from '@/db/schema';
import type { BackupV1 } from '@/types/contracts';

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

describe('Pack Base URL & GitHub Pages Subpath Resolution', () => {
  it('prioritizes VITE_PACK_BASE_URL and strips trailing slashes', () => {
    expect(
      getDefaultPackBaseUrl({
        VITE_PACK_BASE_URL: 'https://sinodrill-edge.mteacase.dpdns.org/packs/',
        BASE_URL: '/SinoDrill/',
      })
    ).toBe('https://sinodrill-edge.mteacase.dpdns.org/packs');
  });

  it('falls back to `${BASE_URL}packs` for root and /SinoDrill/ subpaths when VITE_PACK_BASE_URL is unset', () => {
    expect(getDefaultPackBaseUrl({ VITE_PACK_BASE_URL: '', BASE_URL: '/' })).toBe('/packs');
    expect(getDefaultPackBaseUrl({ VITE_PACK_BASE_URL: undefined, BASE_URL: '/SinoDrill/' })).toBe(
      '/SinoDrill/packs'
    );
    expect(
      resolvePackUrl('/SinoDrill/packs', 'textbook-g7a-v1/manifest.json')
    ).toBe('/SinoDrill/packs/textbook-g7a-v1/manifest.json');
    expect(
      resolvePackUrl(
        'https://sinodrill-edge.mteacase.dpdns.org/packs',
        'core-exam-v1/wordbooks.json'
      )
    ).toBe('https://sinodrill-edge.mteacase.dpdns.org/packs/core-exam-v1/wordbooks.json');
  });
});

describe('Cloud Sync Key & EdgeOne /api/sync/push + /pull Protocol', () => {
  it('generates valid high-entropy Sync Keys matching backend regex', () => {
    const key = generateSyncKey(32);
    expect(key).toHaveLength(32);
    expect(isValidSyncKey(key)).toBe(true);
    expect(isValidSyncKey('too-short')).toBe(false);
    expect(isValidSyncKey('invalid!chars@not#allowed$123456')).toBe(false);
    expect(getSyncApiBaseUrl({ VITE_SYNC_API_BASE_URL: undefined })).toBe(
      DEFAULT_SYNC_API_BASE_URL
    );
    expect(
      getSyncApiBaseUrl({
        VITE_SYNC_API_BASE_URL: 'https://sinodrill-edge.mteacase.dpdns.org/',
      })
    ).toBe('https://sinodrill-edge.mteacase.dpdns.org');
  });

  it('handles 404 initial push, 200 smart-merge by last_review, and 304 If-None-Match', async () => {
    const db = new SinoDrillDB(`test-cloud-sync-${Date.now()}`);
    await db.open();
    const storage = createMemoryStorage();
    const syncKey = generateSyncKey(32);
    saveSyncKey(syncKey, storage);

    try {
      // Seed 1 local sense state (older review on s_bing_5175_01)
      await db.sense_states.put({
        sense_id: 's_bing_5175_01',
        state: 'Learning',
        due: '2026-12-10T10:00:00.000Z',
        stability: 1.5,
        difficulty: 5.0,
        elapsed_days: 0,
        scheduled_days: 1,
        learning_steps: 1,
        reps: 1,
        lapses: 0,
        last_review: '2026-12-10T08:00:00.000Z',
        recent_sentence_ids: ['sent_bing_5175_01_001'],
      });

      // Mock remote EdgeOne KV store
      let remotePayload: BackupV1 | null = null;
      let remoteEtag = '"etag-v1"';
      const calls: Array<{ method: string; url: string; ifNoneMatch: string | null }> = [];

      const mockFetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input);
        const method = init?.method ?? 'GET';
        const headers = new Headers(init?.headers);
        expect(headers.get('X-Sync-Key')).toBe(syncKey);

        if (url.endsWith('/api/sync/pull')) {
          const inm = headers.get('If-None-Match');
          calls.push({ method, url, ifNoneMatch: inm });
          if (!remotePayload) {
            return new Response(JSON.stringify({ ok: false, error: 'SYNC_NOT_FOUND' }), {
              status: 404,
              headers: { 'Content-Type': 'application/json' },
            });
          }
          if (inm && inm === remoteEtag) {
            return new Response(null, {
              status: 304,
              headers: {
                ETag: remoteEtag,
                'X-Sync-Updated-At': remotePayload.exported_at,
                'X-Sync-Backend': 'kv',
              },
            });
          }
          return new Response(JSON.stringify(remotePayload), {
            status: 200,
            headers: {
              'Content-Type': 'application/json',
              ETag: remoteEtag,
              'X-Sync-Updated-At': remotePayload.exported_at,
              'X-Sync-Backend': 'kv',
            },
          });
        }

        if (url.endsWith('/api/sync/push')) {
          calls.push({ method, url, ifNoneMatch: null });
          remotePayload = JSON.parse(String(init?.body)) as BackupV1;
          remoteEtag = '"etag-v2"';
          return new Response(
            JSON.stringify({
              ok: true,
              updated_at: '2026-12-10T10:01:00.000Z',
              etag: remoteEtag,
              size_bytes: 512,
              backend: 'kv',
            }),
            {
              status: 200,
              headers: {
                'Content-Type': 'application/json',
                ETag: remoteEtag,
              },
            }
          );
        }

        throw new Error(`Unexpected URL: ${url}`);
      }) as unknown as typeof fetch;

      // 1. First sync: cloud 404 -> initial push
      const res1 = await syncWithCloud(db, {
        syncKey,
        apiBaseUrl: 'https://sinodrill-edge.mteacase.dpdns.org',
        storage,
        fetchImpl: mockFetch,
      });
      expect(res1.action).toBe('pushed_initial');
      expect(res1.etag).toBe('"etag-v2"');
      expect(loadSyncMeta(storage).etag).toBe('"etag-v2"');

      // 2. Second sync immediately: sends If-None-Match: "etag-v2" -> 304 Not Modified -> up_to_date (no push!)
      const callCountBefore = calls.length;
      const res2 = await syncWithCloud(db, {
        syncKey,
        apiBaseUrl: 'https://sinodrill-edge.mteacase.dpdns.org',
        storage,
        fetchImpl: mockFetch,
      });
      expect(res2.action).toBe('up_to_date');
      expect(calls.slice(callCountBefore)).toEqual([
        {
          method: 'GET',
          url: 'https://sinodrill-edge.mteacase.dpdns.org/api/sync/pull',
          ifNoneMatch: '"etag-v2"',
        },
      ]);

      // 3. Simulate Android pushing a newer review for s_bing_5175_01 + an extra local sense on Web
      remoteEtag = '"etag-android-v3"';
      remotePayload = {
        ...remotePayload!,
        client_platform: 'android',
        exported_at: '2026-12-10T11:00:00.000Z',
        sense_states: [
          {
            sense_id: 's_bing_5175_01',
            state: 'Review',
            due: '2026-12-18T11:00:00.000Z',
            stability: 8.5,
            difficulty: 4.2,
            elapsed_days: 1,
            scheduled_days: 8,
            learning_steps: 0,
            reps: 2,
            lapses: 0,
            last_review: '2026-12-10T11:00:00.000Z',
            recent_sentence_ids: ['sent_bing_5175_01_002'],
          },
        ],
      };

      // Add a newer local state for another sense on Web
      await db.sense_states.put({
        sense_id: 's_ai_7231_01',
        state: 'Review',
        due: '2026-12-19T00:00:00.000Z',
        stability: 9.0,
        difficulty: 4.0,
        elapsed_days: 2,
        scheduled_days: 9,
        learning_steps: 0,
        reps: 2,
        lapses: 0,
        last_review: '2026-12-10T11:05:00.000Z',
        recent_sentence_ids: ['sent_ai_7231_01_001'],
      });

      const res3 = await syncWithCloud(db, {
        syncKey,
        apiBaseUrl: 'https://sinodrill-edge.mteacase.dpdns.org',
        storage,
        fetchImpl: mockFetch,
      });
      expect(res3.action).toBe('merged_and_pushed');

      // Verify s_bing_5175_01 took Android's newer last_review AND kept Web's recent_sentence_ids merged
      const mergedBing = await db.sense_states.get('s_bing_5175_01');
      expect(mergedBing?.last_review).toBe('2026-12-10T11:00:00.000Z');
      expect(mergedBing?.stability).toBe(8.5);
      expect(mergedBing?.recent_sentence_ids).toEqual([
        'sent_bing_5175_01_002',
        'sent_bing_5175_01_001',
      ]);

      // Verify remote received both senses
      expect(remotePayload.sense_states.map((s) => s.sense_id).sort()).toEqual([
        's_ai_7231_01',
        's_bing_5175_01',
      ]);

      // Verify standalone pullFromCloud 304 & pushToCloud work cleanly
      const pull304 = await pullFromCloud(db, {
        syncKey,
        apiBaseUrl: 'https://sinodrill-edge.mteacase.dpdns.org',
        storage,
        fetchImpl: mockFetch,
      });
      expect(pull304.status).toBe('not_modified');

      const pushRes = await pushToCloud(db, {
        syncKey,
        apiBaseUrl: 'https://sinodrill-edge.mteacase.dpdns.org',
        storage,
        fetchImpl: mockFetch,
      });
      expect(pushRes.ok).toBe(true);
    } finally {
      await db.delete();
    }
  });
});
