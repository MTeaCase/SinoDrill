#!/usr/bin/env node
/**
 * Local verification harness for functions/api/sync/{push,pull}.js
 * Uses an in-memory KV mock and Web Standards Request/Response in Node >= 18.
 */

import assert from 'node:assert/strict';
import { onRequest as pushHandler } from '../../edge-functions/api/sync/push.js';
import { onRequest as pullHandler } from '../../edge-functions/api/sync/pull.js';

function createMockKV() {
  const store = new Map();
  return {
    async get(key) {
      return store.has(key) ? store.get(key) : null;
    },
    async put(key, value) {
      store.set(key, value);
    },
    size: () => store.size,
  };
}

function makeBackupPayload(overrides = {}) {
  return {
    schema_version: 1,
    exported_at: '2026-12-09T14:30:00.000Z',
    client_platform: 'web',
    client_version: '1.0.0',
    fsrs_config_version: 'fsrs-6-v1',
    settings: {
      themeStyle: 'paper',
      colorMode: 'light',
      activeWordbookId: 'wb_gaokao_120',
      ttsRate: 0.88,
      dailyNewLimit: 15,
      dailyReviewLimit: 80,
    },
    sense_states: [
      {
        sense_id: 's_bing_5175_01',
        state: 'Review',
        due: '2026-12-10T00:00:00.000Z',
        stability: 4.5,
        difficulty: 5.1,
        elapsed_days: 1,
        scheduled_days: 4,
        learning_steps: 0,
        reps: 2,
        lapses: 0,
        last_review: '2026-12-09T14:00:00.000Z',
        recent_sentence_ids: ['sent_bing_5175_01_001'],
      },
    ],
    drill_states: [],
    review_logs: [
      {
        log_id: 'log_001',
        target_type: 'sense',
        target_id: 's_bing_5175_01',
        exercise_mode: 'context_choice',
        rating: 3,
        state_before: 'Learning',
        due_before: '2026-12-09T13:50:00.000Z',
        stability_before: 1.2,
        difficulty_before: 5.0,
        elapsed_days: 0,
        scheduled_days: 1,
        response_ms: 1450,
        used_hint: false,
        is_correct: true,
        reviewed_at: '2026-12-09T14:00:00.000Z',
      },
    ],
    bookmarks: [],
    installed_packs: [
      {
        pack_id: 'core-exam-v1',
        version: '1.0.0',
        installed_at: '2026-12-09T12:00:00.000Z',
      },
    ],
    ...overrides,
  };
}

async function main() {
  const kv = createMockKV();
  const env = {
    SYNC_STORAGE_BACKEND: 'kv',
    SYNC_KV_NAMESPACE: 'SINODRILL_SYNC_KV',
    SINODRILL_SYNC_KV: kv,
    SYNC_MAX_BYTES: '2097152',
    SYNC_ALLOWED_ORIGINS: '*',
  };
  const validKey = 'SinoDrill_Test_SyncKey_2026_HighEntropy_99';

  // 1. OPTIONS preflight
  {
    const res = await pushHandler({
      request: new Request('https://example.com/api/sync/push', { method: 'OPTIONS' }),
      env,
    });
    assert.equal(res.status, 204);
    assert.equal(res.headers.get('Access-Control-Allow-Origin'), '*');
  }

  // 2. Reject short Sync Key
  {
    const res = await pushHandler({
      request: new Request('https://example.com/api/sync/push', {
        method: 'POST',
        headers: { 'X-Sync-Key': 'too-short', 'Content-Type': 'application/json' },
        body: JSON.stringify(makeBackupPayload()),
      }),
      env,
    });
    assert.equal(res.status, 401);
  }

  // 3. Reject Sync Key in query string
  {
    const res = await pullHandler({
      request: new Request(`https://example.com/api/sync/pull?key=${validKey}`, {
        method: 'GET',
        headers: { 'X-Sync-Key': validKey },
      }),
      env,
    });
    assert.equal(res.status, 400);
  }

  // 4. Reject invalid backup_v1 schema
  {
    const res = await pushHandler({
      request: new Request('https://example.com/api/sync/push', {
        method: 'POST',
        headers: { 'X-Sync-Key': validKey, 'Content-Type': 'application/json' },
        body: JSON.stringify(makeBackupPayload({ fsrs_config_version: 'wrong' })),
      }),
      env,
    });
    assert.equal(res.status, 400);
  }

  // 5. Reject oversized payload (413)
  {
    const smallLimitEnv = { ...env, SYNC_MAX_BYTES: '100' };
    const res = await pushHandler({
      request: new Request('https://example.com/api/sync/push', {
        method: 'POST',
        headers: { 'X-Sync-Key': validKey, 'Content-Type': 'application/json' },
        body: JSON.stringify(makeBackupPayload()),
      }),
      env: smallLimitEnv,
    });
    assert.equal(res.status, 413);
  }

  // 6. Pull before push -> 404
  {
    const res = await pullHandler({
      request: new Request('https://example.com/api/sync/pull', {
        method: 'GET',
        headers: { 'X-Sync-Key': validKey },
      }),
      env,
    });
    assert.equal(res.status, 404);
  }

  // 7. Valid push -> 200 with ETag & updated_at
  let etag;
  {
    const res = await pushHandler({
      request: new Request('https://example.com/api/sync/push', {
        method: 'POST',
        headers: { 'X-Sync-Key': validKey, 'Content-Type': 'application/json' },
        body: JSON.stringify(makeBackupPayload()),
      }),
      env,
    });
    assert.equal(res.status, 200);
    const body = await res.json();
    assert.equal(body.ok, true);
    assert.equal(body.backend, 'kv');
    assert.ok(body.etag.startsWith('"'));
    assert.ok(!Number.isNaN(Date.parse(body.updated_at)));
    etag = res.headers.get('ETag');
    assert.equal(etag, body.etag);
    assert.equal(kv.size(), 1);
  }

  // 8. Pull without If-None-Match -> 200 & valid backup_v1 JSON
  {
    const res = await pullHandler({
      request: new Request('https://example.com/api/sync/pull', {
        method: 'GET',
        headers: { 'X-Sync-Key': validKey },
      }),
      env,
    });
    assert.equal(res.status, 200);
    assert.equal(res.headers.get('ETag'), etag);
    const pulled = await res.json();
    assert.equal(pulled.schema_version, 1);
    assert.equal(pulled.sense_states[0].sense_id, 's_bing_5175_01');
  }

  // 9. Pull with matching If-None-Match -> 304 Not Modified
  {
    const res = await pullHandler({
      request: new Request('https://example.com/api/sync/pull', {
        method: 'GET',
        headers: { 'X-Sync-Key': validKey, 'If-None-Match': etag },
      }),
      env,
    });
    assert.equal(res.status, 304);
    assert.equal(await res.text(), '');
  }

  console.log('[PASS] All 9 EdgeOne Sync Edge Function assertions passed.');
}

main().catch((err) => {
  console.error(err);
  process.exitCode = 1;
});
