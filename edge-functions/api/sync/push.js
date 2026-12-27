import {
  etagMatches,
  getEnvVar,
  getSyncObject,
  handlePreflight,
  jsonResponse,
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

    const ifMatchHeader = (context.request.headers.get('If-Match') || '').trim();
    if (ifMatchHeader) {
      const existing = await getSyncObject(context, keyInfo);
      if (!existing) {
        return jsonResponse(context, 412, {
          ok: false,
          error: 'ETAG_MISMATCH',
          message: '云端尚无匹配版本，请先拉取合并后再重试同步。',
          current_etag: null,
        });
      }
      if (!etagMatches(ifMatchHeader, existing.etag)) {
        return jsonResponse(
          context,
          412,
          {
            ok: false,
            error: 'ETAG_MISMATCH',
            message: '云端备份已被其他设备更新，请先拉取合并后再重试同步。',
            current_etag: existing.etag,
            updated_at: existing.updated_at,
          },
          {
            ETag: existing.etag,
            'X-Sync-Updated-At': existing.updated_at,
            'X-Sync-Backend': existing.backend,
          }
        );
      }
    }

    const canonicalPayload = JSON.stringify(parsed);
    const canonicalBytes = encoder.encode(canonicalPayload);
    const contentHash = await sha256Hex(canonicalBytes);
    const etag = `"${contentHash.slice(0, 32)}"`;
    const updatedAt = new Date().toISOString();

    const backend = await putSyncObject(context, keyInfo, canonicalPayload, {
      etag,
      updated_at: updatedAt,
      size_bytes: canonicalBytes.byteLength,
    });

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
