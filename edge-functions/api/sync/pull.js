import {
  buildCorsHeaders,
  etagMatches,
  getSyncObject,
  handlePreflight,
  jsonResponse,
  resolveSyncKey,
} from '../../_lib/sync_shared.js';

async function handlePull(context, { headOnly = false } = {}) {
  try {
    const keyInfo = await resolveSyncKey(context);
    if (!keyInfo.ok) {
      return jsonResponse(context, keyInfo.status, {
        ok: false,
        error: keyInfo.error,
        message: keyInfo.message,
      });
    }

    const record = await getSyncObject(context, keyInfo);
    if (!record) {
      return jsonResponse(context, 404, {
        ok: false,
        error: 'SYNC_NOT_FOUND',
        message: '该同步口令在云端暂无备份记录。',
      });
    }

    const commonHeaders = {
      ...buildCorsHeaders(context),
      ETag: record.etag,
      'X-Sync-Updated-At': record.updated_at,
      'X-Sync-Backend': record.backend,
      'Cache-Control': 'no-store, no-cache, max-age=0',
      'X-Content-Type-Options': 'nosniff',
    };

    const ifNoneMatch = context.request.headers.get('If-None-Match');
    if (etagMatches(ifNoneMatch, record.etag)) {
      return new Response(null, {
        status: 304,
        headers: commonHeaders,
      });
    }

    return new Response(headOnly ? null : record.payload, {
      status: 200,
      headers: {
        'Content-Type': 'application/json; charset=utf-8',
        ...commonHeaders,
      },
    });
  } catch (err) {
    console.error('[sync/pull] internal error:', err?.name || 'Error');
    return jsonResponse(context, 500, {
      ok: false,
      error: 'SYNC_PULL_FAILED',
      message: '云同步拉取失败，请稍后重试。',
    });
  }
}

export async function onRequestOptions(context) {
  return handlePreflight(context);
}

export async function onRequestGet(context) {
  return handlePull(context, { headOnly: false });
}

export async function onRequestHead(context) {
  return handlePull(context, { headOnly: true });
}

export async function onRequest(context) {
  const method = context.request.method.toUpperCase();
  if (method === 'OPTIONS') return handlePreflight(context);
  if (method === 'GET') return handlePull(context, { headOnly: false });
  if (method === 'HEAD') return handlePull(context, { headOnly: true });
  return jsonResponse(context, 405, {
    ok: false,
    error: 'METHOD_NOT_ALLOWED',
    message: '仅支持 GET /api/sync/pull。',
  });
}

export default onRequest;
