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
    SYNC_ALLOWED_ORIGINS: 'https://sinodrill.zzlltt.xyz,https://mteacase.github.io',
  };
  const validKey = 'SinoDrill_Test_SyncKey_2026_HighEntropy_99';

  // 1. OPTIONS preflight with allowed Origin
  {
    const res = await pushHandler({
      request: new Request('https://example.com/api/sync/push', {
        method: 'OPTIONS',
        headers: { Origin: 'https://sinodrill.zzlltt.xyz' },
      }),
      env,
    });
    assert.equal(res.status, 204);
    assert.equal(res.headers.get('Access-Control-Allow-Origin'), 'https://sinodrill.zzlltt.xyz');
    assert.match(res.headers.get('Access-Control-Allow-Headers') || '', /\bIf-Match\b/);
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

  // 10. R2 SigV4 backend signs with aws4_request (not tc3_request) and supports push/pull
  {
    const originalFetch = globalThis.fetch;
    const r2Objects = new Map();
    let capturedAuthHeader = '';
    globalThis.fetch = async (url, init = {}) => {
      const target = String(url);
      if (target.includes('.r2.cloudflarestorage.com')) {
        capturedAuthHeader = init.headers?.Authorization || '';
        const method = (init.method || 'GET').toUpperCase();
        if (method === 'PUT') {
          r2Objects.set(target, {
            body: new TextDecoder().decode(init.body),
            headers: init.headers || {},
          });
          return new Response('', { status: 200 });
        }
        if (method === 'GET') {
          const item = r2Objects.get(target);
          if (!item) return new Response('Not Found', { status: 404 });
          return new Response(item.body, {
            status: 200,
            headers: {
              'x-amz-meta-sync-etag': item.headers['x-amz-meta-sync-etag'] || '',
              'x-amz-meta-updated-at': item.headers['x-amz-meta-updated-at'] || '',
            },
          });
        }
      }
      return originalFetch(url, init);
    };

    try {
      const r2Env = {
        SYNC_STORAGE_BACKEND: 'r2',
        SYNC_MAX_BYTES: '2097152',
        SYNC_ALLOWED_ORIGINS: '*',
        R2_ACCOUNT_ID: '766a7c0d3acf63918d9747bfcf5b4802',
        R2_ENDPOINT: 'https://766a7c0d3acf63918d9747bfcf5b4802.r2.cloudflarestorage.com',
        R2_BUCKET: 'sinodrill-assets',
        R2_ACCESS_KEY_ID: 'test-key-id',
        R2_SECRET_ACCESS_KEY: 'test-secret',
      };
      const pushR2 = await pushHandler({
        request: new Request('https://example.com/api/sync/push', {
          method: 'POST',
          headers: { 'X-Sync-Key': validKey, 'Content-Type': 'application/json' },
          body: JSON.stringify(makeBackupPayload()),
        }),
        env: r2Env,
      });
      assert.equal(pushR2.status, 200);
      assert.match(capturedAuthHeader, /\/auto\/s3\/aws4_request,/);
      const pushBody = await pushR2.json();
      assert.equal(pushBody.backend, 'r2');

      const pullR2 = await pullHandler({
        request: new Request('https://example.com/api/sync/pull', {
          method: 'GET',
          headers: { 'X-Sync-Key': validKey },
        }),
        env: r2Env,
      });
      assert.equal(pullR2.status, 200);
      assert.equal(pullR2.headers.get('X-Sync-Backend'), 'r2');
    } finally {
      globalThis.fetch = originalFetch;
    }
  }

  // 11. v1.3.0 fsrs-6-v2-daily + optional settings & exercise_mode pass-through
  {
    const v130Key = 'SinoDrill_Test_SyncKey_V130_HighEntropy_88';
    const v130Payload = makeBackupPayload({
      client_version: '1.3.0',
      fsrs_config_version: 'fsrs-6-v2-daily',
      settings: {
        themeStyle: 'paper',
        colorMode: 'light',
        activeWordbookId: 'wb_gaokao_120',
        ttsRate: 0.88,
        dailyNewLimit: 15,
        dailyReviewLimit: 80,
        showFsrsRatingBar: false,
        dailyMixedExamPerMode: 5,
        mixedSessionModules: ['sense', 'translation', 'culture'],
        examScopes: { translation: 'senior', culture: 'senior' },
        privacyAcceptedVersion: '2026-12',
      },
      review_logs: [
        {
          log_id: 'log_v130_001',
          target_type: 'drill',
          target_id: 'd_trans_001',
          exercise_mode: 'translation_drill',
          rating: 3,
          state_before: 'New',
          due_before: '2026-12-19T08:00:00.000Z',
          stability_before: 0,
          difficulty_before: 0,
          elapsed_days: 0,
          scheduled_days: 1,
          response_ms: 2100,
          used_hint: false,
          is_correct: true,
          reviewed_at: '2026-12-19T08:10:00.000Z',
        },
        {
          log_id: 'log_v130_002',
          target_type: 'drill',
          target_id: 'd_cult_001',
          exercise_mode: 'culture_drill',
          rating: 3,
          state_before: 'New',
          due_before: '2026-12-19T08:00:00.000Z',
          stability_before: 0,
          difficulty_before: 0,
          elapsed_days: 0,
          scheduled_days: 1,
          response_ms: 1800,
          used_hint: false,
          is_correct: true,
          reviewed_at: '2026-12-19T08:11:00.000Z',
        },
        {
          log_id: 'log_v130_003',
          target_type: 'sense',
          target_id: 's_bing_5175_01',
          exercise_mode: 'study_learn',
          rating: 3,
          state_before: 'New',
          due_before: '2026-12-19T08:00:00.000Z',
          stability_before: 0,
          difficulty_before: 0,
          elapsed_days: 0,
          scheduled_days: 1,
          response_ms: 900,
          used_hint: false,
          is_correct: true,
          reviewed_at: '2026-12-19T08:12:00.000Z',
        },
      ],
    });
    const pushV130 = await pushHandler({
      request: new Request('https://example.com/api/sync/push', {
        method: 'POST',
        headers: { 'X-Sync-Key': v130Key, 'Content-Type': 'application/json' },
        body: JSON.stringify(v130Payload),
      }),
      env,
    });
    assert.equal(pushV130.status, 200);
    const pullV130 = await pullHandler({
      request: new Request('https://example.com/api/sync/pull', {
        method: 'GET',
        headers: { 'X-Sync-Key': v130Key },
      }),
      env,
    });
    assert.equal(pullV130.status, 200);
    const pulledV130 = await pullV130.json();
    assert.equal(pulledV130.fsrs_config_version, 'fsrs-6-v2-daily');
    assert.equal(pulledV130.settings.showFsrsRatingBar, false);
    assert.equal(pulledV130.settings.dailyMixedExamPerMode, 5);
    assert.deepEqual(pulledV130.settings.mixedSessionModules, ['sense', 'translation', 'culture']);
    assert.deepEqual(pulledV130.settings.examScopes, { translation: 'senior', culture: 'senior' });
    assert.equal(pulledV130.settings.privacyAcceptedVersion, '2026-12');
    assert.deepEqual(
      pulledV130.review_logs.map((r) => r.exercise_mode),
      ['translation_drill', 'culture_drill', 'study_learn']
    );
  }

  // 12. CORS whitelist hardening (P1-24): never fall back to '*'
  {
    const unsetEnv = { ...env };
    delete unsetEnv.SYNC_ALLOWED_ORIGINS;
    const wildcardEnv = { ...env, SYNC_ALLOWED_ORIGINS: '*' };

    for (const testEnv of [unsetEnv, wildcardEnv]) {
      // Allowed default origin succeeds
      const okOpt = await pullHandler({
        request: new Request('https://example.com/api/sync/pull', {
          method: 'OPTIONS',
          headers: { Origin: 'https://mteacase.github.io' },
        }),
        env: testEnv,
      });
      assert.equal(okOpt.status, 204);
      assert.equal(okOpt.headers.get('Access-Control-Allow-Origin'), 'https://mteacase.github.io');

      // Disallowed origin gets 403 on preflight and no ACAO
      const badOpt = await pushHandler({
        request: new Request('https://example.com/api/sync/push', {
          method: 'OPTIONS',
          headers: { Origin: 'https://evil.example' },
        }),
        env: testEnv,
      });
      assert.equal(badOpt.status, 403);
      assert.equal(badOpt.headers.get('Access-Control-Allow-Origin'), null);

      // Disallowed origin gets no ACAO header on actual request
      const badGet = await pullHandler({
        request: new Request('https://example.com/api/sync/pull', {
          method: 'GET',
          headers: { 'X-Sync-Key': validKey, Origin: 'https://evil.example' },
        }),
        env: testEnv,
      });
      assert.equal(badGet.headers.get('Access-Control-Allow-Origin'), null);
      assert.notEqual(badGet.headers.get('Access-Control-Allow-Origin'), '*');
    }
  }

  // 13. If-Match optimistic locking on POST /api/sync/push (P1-24)
  {
    const lockKey = 'SinoDrill_Test_SyncKey_IfMatch_Lock_2026_AA';

    // 13a. If-Match against missing record -> 412
    const missingRes = await pushHandler({
      request: new Request('https://example.com/api/sync/push', {
        method: 'POST',
        headers: {
          'X-Sync-Key': lockKey,
          'Content-Type': 'application/json',
          'If-Match': '"nonexistent00000000000000000000"',
        },
        body: JSON.stringify(makeBackupPayload()),
      }),
      env,
    });
    assert.equal(missingRes.status, 412);
    const missingBody = await missingRes.json();
    assert.equal(missingBody.error, 'ETAG_MISMATCH');
    assert.equal(missingBody.current_etag, null);

    // 13b. Seed initial version without If-Match -> 200
    const firstRes = await pushHandler({
      request: new Request('https://example.com/api/sync/push', {
        method: 'POST',
        headers: { 'X-Sync-Key': lockKey, 'Content-Type': 'application/json' },
        body: JSON.stringify(makeBackupPayload({ client_version: '1.3.3' })),
      }),
      env,
    });
    assert.equal(firstRes.status, 200);
    const firstEtag = firstRes.headers.get('ETag');

    // 13c. Stale If-Match -> 412 with current ETag
    const conflictRes = await pushHandler({
      request: new Request('https://example.com/api/sync/push', {
        method: 'POST',
        headers: {
          'X-Sync-Key': lockKey,
          'Content-Type': 'application/json',
          'If-Match': '"00000000000000000000000000000000"',
        },
        body: JSON.stringify(makeBackupPayload({ client_version: '1.3.4' })),
      }),
      env,
    });
    assert.equal(conflictRes.status, 412);
    assert.equal(conflictRes.headers.get('ETag'), firstEtag);
    const conflictBody = await conflictRes.json();
    assert.equal(conflictBody.error, 'ETAG_MISMATCH');
    assert.equal(conflictBody.current_etag, firstEtag);

    // 13d. Matching If-Match (weak ETag form) -> 200 with updated ETag
    const matchRes = await pushHandler({
      request: new Request('https://example.com/api/sync/push', {
        method: 'POST',
        headers: {
          'X-Sync-Key': lockKey,
          'Content-Type': 'application/json',
          'If-Match': `W/${firstEtag}`,
        },
        body: JSON.stringify(makeBackupPayload({ client_version: '1.3.4' })),
      }),
      env,
    });
    assert.equal(matchRes.status, 200);
    assert.notEqual(matchRes.headers.get('ETag'), firstEtag);

    // 13e. If-Match: * on existing record -> 200
    const starRes = await pushHandler({
      request: new Request('https://example.com/api/sync/push', {
        method: 'POST',
        headers: {
          'X-Sync-Key': lockKey,
          'Content-Type': 'application/json',
          'If-Match': '*',
        },
        body: JSON.stringify(makeBackupPayload({ client_version: '1.3.5' })),
      }),
      env,
    });
    assert.equal(starRes.status, 200);
  }

  // 14. validateBackupV1 v1.3.4 hardening (P2-28): read_passages, learning_steps, array caps
  {
    const v134Key = 'SinoDrill_Test_SyncKey_V134_Passages_99AA';
    const validWithPassages = makeBackupPayload({
      client_version: '1.3.4',
      fsrs_config_version: 'fsrs-6-v2-daily',
      read_passages: ['p_g7a_01', 'p_g7a_02'],
    });
    const okRes = await pushHandler({
      request: new Request('https://example.com/api/sync/push', {
        method: 'POST',
        headers: { 'X-Sync-Key': v134Key, 'Content-Type': 'application/json' },
        body: JSON.stringify(validWithPassages),
      }),
      env,
    });
    assert.equal(okRes.status, 200);
    const pulledRes = await pullHandler({
      request: new Request('https://example.com/api/sync/pull', {
        method: 'GET',
        headers: { 'X-Sync-Key': v134Key },
      }),
      env,
    });
    assert.deepEqual((await pulledRes.json()).read_passages, ['p_g7a_01', 'p_g7a_02']);

    const invalidCases = [
      makeBackupPayload({ read_passages: null }),
      makeBackupPayload({ read_passages: 'p_001' }),
      makeBackupPayload({ read_passages: ['p_001', 123] }),
      makeBackupPayload({ read_passages: ['   '] }),
      makeBackupPayload({ read_passages: Array.from({ length: 5001 }, (_, i) => `p_${i}`) }),
      makeBackupPayload({
        sense_states: [{ ...makeBackupPayload().sense_states[0], learning_steps: undefined }],
      }),
      makeBackupPayload({
        sense_states: [{ ...makeBackupPayload().sense_states[0], learning_steps: -1 }],
      }),
      makeBackupPayload({
        sense_states: [{ ...makeBackupPayload().sense_states[0], learning_steps: 1.5 }],
      }),
      makeBackupPayload({
        sense_states: [
          {
            ...makeBackupPayload().sense_states[0],
            recent_sentence_ids: Array.from({ length: 11 }, (_, i) => `sent_x_${i}`),
          },
        ],
      }),
      makeBackupPayload({
        installed_packs: Array.from({ length: 101 }, (_, i) => ({
          pack_id: `pack-${i}`,
          version: '1.0.0',
          installed_at: '2026-12-09T12:00:00.000Z',
        })),
      }),
    ];

    for (const [idx, badPayload] of invalidCases.entries()) {
      const res = await pushHandler({
        request: new Request('https://example.com/api/sync/push', {
          method: 'POST',
          headers: { 'X-Sync-Key': v134Key, 'Content-Type': 'application/json' },
          body: JSON.stringify(badPayload),
        }),
        env,
      });
      assert.equal(res.status, 400, `Expected 400 for invalidCase[${idx}]`);
    }
  }

  // 15. HTTP 500 error sanitization (P1-24): never leak env var names or R2 XML
  {
    const missingR2Env = {
      SYNC_STORAGE_BACKEND: 'r2',
      SYNC_ALLOWED_ORIGINS: 'https://sinodrill.zzlltt.xyz',
    };
    const pushErr = await pushHandler({
      request: new Request('https://example.com/api/sync/push', {
        method: 'POST',
        headers: {
          'X-Sync-Key': validKey,
          'Content-Type': 'application/json',
          Origin: 'https://sinodrill.zzlltt.xyz',
        },
        body: JSON.stringify(makeBackupPayload()),
      }),
      env: missingR2Env,
    });
    assert.equal(pushErr.status, 500);
    const pushErrText = await pushErr.text();
    assert.doesNotMatch(
      pushErrText,
      /R2_ACCESS_KEY_ID|R2_SECRET_ACCESS_KEY|R2_ENDPOINT|R2_BUCKET|SYNC_KV_NAMESPACE/
    );
    assert.equal(pushErr.headers.get('X-Content-Type-Options'), 'nosniff');

    const originalFetch = globalThis.fetch;
    globalThis.fetch = async () =>
      new Response('<Error><Code>AccessDenied</Code><Message>secret-xml</Message></Error>', {
        status: 403,
      });
    try {
      const r2BadEnv = {
        SYNC_STORAGE_BACKEND: 'r2',
        SYNC_ALLOWED_ORIGINS: 'https://sinodrill.zzlltt.xyz',
        R2_ENDPOINT: 'https://example.r2.cloudflarestorage.com',
        R2_BUCKET: 'sinodrill-assets',
        R2_ACCESS_KEY_ID: 'key-id',
        R2_SECRET_ACCESS_KEY: 'secret',
      };
      const pullXmlErr = await pullHandler({
        request: new Request('https://example.com/api/sync/pull', {
          method: 'GET',
          headers: { 'X-Sync-Key': validKey },
        }),
        env: r2BadEnv,
      });
      assert.equal(pullXmlErr.status, 500);
      const pullXmlText = await pullXmlErr.text();
      assert.doesNotMatch(pullXmlText, /<Error>|AccessDenied|secret-xml/);

      const pushXmlErr = await pushHandler({
        request: new Request('https://example.com/api/sync/push', {
          method: 'POST',
          headers: { 'X-Sync-Key': validKey, 'Content-Type': 'application/json' },
          body: JSON.stringify(makeBackupPayload()),
        }),
        env: r2BadEnv,
      });
      assert.equal(pushXmlErr.status, 500);
      const pushXmlText = await pushXmlErr.text();
      assert.doesNotMatch(pushXmlText, /<Error>|AccessDenied|secret-xml/);
    } finally {
      globalThis.fetch = originalFetch;
    }
  }

  // 16. R2 atomic conditional writes (If-None-Match: * & If-Match) with zero GET-before-PUT race
  {
    const originalFetch = globalThis.fetch;
    const crypto = await import('node:crypto');
    const r2Objects = new Map();
    const r2Trace = [];
    const md5Tag = (text) => `"${crypto.createHash('md5').update(text, 'utf8').digest('hex')}"`;

    globalThis.fetch = async (url, init = {}) => {
      const target = String(url);
      if (!target.includes('.r2.cloudflarestorage.com')) {
        return originalFetch(url, init);
      }
      const method = (init.method || 'GET').toUpperCase();
      const headers = new Headers(init.headers || {});
      r2Trace.push({
        method,
        ifMatch: headers.get('if-match'),
        ifNoneMatch: headers.get('if-none-match'),
        auth: headers.get('authorization') || '',
      });

      if (method === 'PUT') {
        const bodyText = new TextDecoder().decode(init.body);
        const existing = r2Objects.get(target);
        const ifNoneMatch = headers.get('if-none-match');
        const ifMatch = headers.get('if-match');

        if (ifNoneMatch === '*' && existing) {
          return new Response('<Error><Code>PreconditionFailed</Code></Error>', { status: 412 });
        }
        if (ifMatch) {
          if (!existing || (ifMatch !== '*' && existing.etag !== ifMatch)) {
            return new Response('<Error><Code>PreconditionFailed</Code></Error>', { status: 412 });
          }
        }
        const etag = md5Tag(bodyText);
        r2Objects.set(target, {
          body: bodyText,
          etag,
          updatedAt: headers.get('x-amz-meta-updated-at') || new Date().toISOString(),
        });
        return new Response('', { status: 200, headers: { ETag: etag } });
      }

      if (method === 'GET') {
        const existing = r2Objects.get(target);
        if (!existing) return new Response('Not Found', { status: 404 });
        return new Response(existing.body, {
          status: 200,
          headers: {
            ETag: existing.etag,
            'x-amz-meta-sync-etag': '"legacy-sha256-meta-should-not-win"',
            'x-amz-meta-updated-at': existing.updatedAt,
          },
        });
      }

      return new Response('Method Not Allowed', { status: 405 });
    };

    try {
      const r2Env = {
        SYNC_STORAGE_BACKEND: 'r2',
        SYNC_MAX_BYTES: '2097152',
        SYNC_ALLOWED_ORIGINS: 'https://sinodrill.zzlltt.xyz',
        R2_ENDPOINT: 'https://example.r2.cloudflarestorage.com',
        R2_BUCKET: 'sinodrill-assets',
        R2_ACCESS_KEY_ID: 'key-id',
        R2_SECRET_ACCESS_KEY: 'secret',
      };
      const atomicKey = 'SinoDrill_Test_SyncKey_R2_Atomic_2026_ZZ';

      // 16a. Invalid precondition combinations -> 400
      const bothRes = await pushHandler({
        request: new Request('https://example.com/api/sync/push', {
          method: 'POST',
          headers: {
            'X-Sync-Key': atomicKey,
            'Content-Type': 'application/json',
            'If-Match': '"abc"',
            'If-None-Match': '*',
          },
          body: JSON.stringify(makeBackupPayload()),
        }),
        env: r2Env,
      });
      assert.equal(bothRes.status, 400);

      const nonStarRes = await pushHandler({
        request: new Request('https://example.com/api/sync/push', {
          method: 'POST',
          headers: {
            'X-Sync-Key': atomicKey,
            'Content-Type': 'application/json',
            'If-None-Match': '"abc"',
          },
          body: JSON.stringify(makeBackupPayload()),
        }),
        env: r2Env,
      });
      assert.equal(nonStarRes.status, 400);

      // 16b. Concurrent first-time create with If-None-Match: * -> exactly one 200 and one 412
      r2Trace.length = 0;
      const [c1, c2] = await Promise.all([
        pushHandler({
          request: new Request('https://example.com/api/sync/push', {
            method: 'POST',
            headers: {
              'X-Sync-Key': atomicKey,
              'Content-Type': 'application/json',
              'If-None-Match': '*',
            },
            body: JSON.stringify(makeBackupPayload({ client_version: '1.3.5' })),
          }),
          env: r2Env,
        }),
        pushHandler({
          request: new Request('https://example.com/api/sync/push', {
            method: 'POST',
            headers: {
              'X-Sync-Key': atomicKey,
              'Content-Type': 'application/json',
              'If-None-Match': '*',
            },
            body: JSON.stringify(makeBackupPayload({ client_version: '1.3.7' })),
          }),
          env: r2Env,
        }),
      ]);
      const statuses = [c1.status, c2.status].sort((a, b) => a - b);
      assert.deepEqual(statuses, [200, 412]);
      const winner = c1.status === 200 ? c1 : c2;
      const loser = c1.status === 412 ? c1 : c2;
      const v1Etag = winner.headers.get('ETag');
      const loserBody = await loser.json();
      assert.equal(loserBody.error, 'ETAG_MISMATCH');
      assert.equal(loserBody.current_etag, v1Etag);
      assert.doesNotMatch(JSON.stringify(loserBody), /<Error>|PreconditionFailed/);
      // Both PUTs carried native if-none-match: * and were signed
      const firstTwoPuts = r2Trace.filter((t) => t.method === 'PUT');
      assert.equal(firstTwoPuts.length, 2);
      assert.ok(firstTwoPuts.every((t) => t.ifNoneMatch === '*'));
      assert.ok(firstTwoPuts.every((t) => t.auth.includes('if-none-match')));

      // 16c. Pull returns native R2 ETag (not legacy x-amz-meta-sync-etag)
      const pullNative = await pullHandler({
        request: new Request('https://example.com/api/sync/pull', {
          method: 'GET',
          headers: { 'X-Sync-Key': atomicKey },
        }),
        env: r2Env,
      });
      assert.equal(pullNative.status, 200);
      assert.equal(pullNative.headers.get('ETag'), v1Etag);

      // 16d. Concurrent updates with the same If-Match -> exactly one 200 and one 412
      r2Trace.length = 0;
      const [u1, u2] = await Promise.all([
        pushHandler({
          request: new Request('https://example.com/api/sync/push', {
            method: 'POST',
            headers: {
              'X-Sync-Key': atomicKey,
              'Content-Type': 'application/json',
              'If-Match': `W/${v1Etag}`,
            },
            body: JSON.stringify(makeBackupPayload({ client_version: '1.3.8' })),
          }),
          env: r2Env,
        }),
        pushHandler({
          request: new Request('https://example.com/api/sync/push', {
            method: 'POST',
            headers: {
              'X-Sync-Key': atomicKey,
              'Content-Type': 'application/json',
              'If-Match': v1Etag,
            },
            body: JSON.stringify(makeBackupPayload({ client_version: '1.3.9' })),
          }),
          env: r2Env,
        }),
      ]);
      assert.deepEqual([u1.status, u2.status].sort((a, b) => a - b), [200, 412]);
      const updatePuts = r2Trace.filter((t) => t.method === 'PUT');
      assert.equal(updatePuts.length, 2);
      assert.ok(updatePuts.every((t) => t.ifMatch === v1Etag));
      assert.ok(updatePuts.every((t) => t.auth.includes('if-match')));
    } finally {
      globalThis.fetch = originalFetch;
    }
  }

  // 17. KV backend If-None-Match: * conflict check
  {
    const createKey = 'SinoDrill_Test_SyncKey_KV_IfNoneMatch_2026';
    const firstCreate = await pushHandler({
      request: new Request('https://example.com/api/sync/push', {
        method: 'POST',
        headers: {
          'X-Sync-Key': createKey,
          'Content-Type': 'application/json',
          'If-None-Match': '*',
        },
        body: JSON.stringify(makeBackupPayload()),
      }),
      env,
    });
    assert.equal(firstCreate.status, 200);
    const secondCreate = await pushHandler({
      request: new Request('https://example.com/api/sync/push', {
        method: 'POST',
        headers: {
          'X-Sync-Key': createKey,
          'Content-Type': 'application/json',
          'If-None-Match': '*',
        },
        body: JSON.stringify(makeBackupPayload({ client_version: '1.3.8' })),
      }),
      env,
    });
    assert.equal(secondCreate.status, 412);
    const body = await secondCreate.json();
    assert.equal(body.error, 'ETAG_MISMATCH');
    assert.equal(body.current_etag, firstCreate.headers.get('ETag'));
  }

  console.log('[PASS] All 17 EdgeOne Sync Edge Function assertions passed.');
}

main().catch((err) => {
  console.error(err);
  process.exitCode = 1;
});
