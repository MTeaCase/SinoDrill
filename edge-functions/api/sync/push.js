import {
  PreconditionFailedError,
  getEnvVar,
  getSyncObject,
  handlePreflight,
  jsonResponse,
  normalizeIfMatchHeader,
  putSyncObject,
  resolveSyncKey,
  sha256Hex,
  validateBackupV1,
} from '../../_lib/sync_shared.js';

const DEFAULT_MAX_BYTES = 2 * 1024 * 1024; // 2 MiB
const encoder = new TextEncoder();

async function handlePush(context) {
  try {
    const keyInfo = await resolveSyncKey(context);
    if (!keyInfo.ok) {
      return jsonResponse(context, keyInfo.status, {
        ok: false,
        error: keyInfo.error,
        message: keyInfo.message,
      });
    }

    const maxBytes = Number.parseInt(
      getEnvVar(context, 'SYNC_MAX_BYTES', String(DEFAULT_MAX_BYTES)),
      10
    );

    const contentLengthHeader = context.request.headers.get('Content-Length');
    if (contentLengthHeader) {
      const declared = Number.parseInt(contentLengthHeader, 10);
      if (Number.isFinite(declared) && declared > maxBytes) {
        return jsonResponse(context, 413, {
          ok: false,
          error: 'PAYLOAD_TOO_LARGE',
          message: `备份体积超过上限 (${maxBytes} bytes)。`,
        });
      }
    }

    const rawText = await context.request.text();
    const rawBytes = encoder.encode(rawText);
    if (rawBytes.byteLength === 0) {
      return jsonResponse(context, 400, {
        ok: false,
        error: 'EMPTY_BODY',
        message: '请求体不能为空。',
      });
    }
    if (rawBytes.byteLength > maxBytes) {
      return jsonResponse(context, 413, {
        ok: false,
        error: 'PAYLOAD_TOO_LARGE',
        message: `备份体积 (${rawBytes.byteLength} bytes) 超过上限 (${maxBytes} bytes)。`,
      });
    }

    let parsed;
    try {
      parsed = JSON.parse(rawText);
    } catch {
      return jsonResponse(context, 400, {
        ok: false,
        error: 'INVALID_JSON',
        message: '请求体不是合法的 JSON 格式。',
      });
    }

    const validationError = validateBackupV1(parsed);
    if (validationError) {
      return jsonResponse(context, 400, {
        ok: false,
        error: 'SCHEMA_VALIDATION_FAILED',
        message: validationError,
      });
    }

    const rawIfMatch = (context.request.headers.get('If-Match') || '').trim();
    const rawIfNoneMatch = (context.request.headers.get('If-None-Match') || '').trim();
    if (rawIfMatch && rawIfNoneMatch) {
      return jsonResponse(context, 400, {
        ok: false,
        error: 'CONFLICTING_PRECONDITIONS',
        message: '不能同时指定 If-Match 与 If-None-Match 请求头。',
      });
    }
    if (rawIfNoneMatch && rawIfNoneMatch !== '*') {
      return jsonResponse(context, 400, {
        ok: false,
        error: 'UNSUPPORTED_IF_NONE_MATCH',
        message: 'POST /api/sync/push 仅支持 If-None-Match: *。',
      });
    }
    const ifMatch = normalizeIfMatchHeader(rawIfMatch);
    const ifNoneMatch = rawIfNoneMatch;

    const canonicalPayload = JSON.stringify(parsed);
    const canonicalBytes = encoder.encode(canonicalPayload);
    const contentHash = await sha256Hex(canonicalBytes);
    const fallbackEtag = `"${contentHash.slice(0, 32)}"`;
    const updatedAt = new Date().toISOString();

    let result;
    try {
      result = await putSyncObject(
        context,
        keyInfo,
        canonicalPayload,
        {
          etag: fallbackEtag,
          updated_at: updatedAt,
          size_bytes: canonicalBytes.byteLength,
        },
        { ifMatch, ifNoneMatch }
      );
    } catch (err) {
      if (err instanceof PreconditionFailedError) {
        let current = null;
        try {
          current = await getSyncObject(context, keyInfo);
        } catch {
          // Best-effort metadata fetch for conflict retry hints
        }
        const extraHeaders = {};
        if (current?.etag) extraHeaders.ETag = current.etag;
        if (current?.updated_at) extraHeaders['X-Sync-Updated-At'] = current.updated_at;
        if (current?.backend) extraHeaders['X-Sync-Backend'] = current.backend;
        return jsonResponse(
          context,
          412,
          {
            ok: false,
            error: 'ETAG_MISMATCH',
            message: err.message,
            current_etag: current?.etag ?? null,
            ...(current?.updated_at ? { updated_at: current.updated_at } : {}),
          },
          extraHeaders
        );
      }
      throw err;
    }

    const { backend, etag } = result;

    return jsonResponse(
      context,
      200,
      {
        ok: true,
        updated_at: updatedAt,
        etag,
        size_bytes: canonicalBytes.byteLength,
        backend,
      },
      {
        ETag: etag,
        'X-Sync-Updated-At': updatedAt,
        'X-Sync-Backend': backend,
      }
    );
  } catch (err) {
    console.error('[sync/push] internal error:', err?.name || 'Error');
    return jsonResponse(context, 500, {
      ok: false,
      error: 'SYNC_PUSH_FAILED',
      message: '云同步写入失败，请稍后重试。',
    });
  }
}

export async function onRequestOptions(context) {
  return handlePreflight(context);
}

export async function onRequestPost(context) {
  return handlePush(context);
}

export async function onRequest(context) {
  const method = context.request.method.toUpperCase();
  if (method === 'OPTIONS') return handlePreflight(context);
  if (method === 'POST') return handlePush(context);
  return jsonResponse(context, 405, {
    ok: false,
    error: 'METHOD_NOT_ALLOWED',
    message: '仅支持 POST /api/sync/push。',
  });
}

export default onRequest;
