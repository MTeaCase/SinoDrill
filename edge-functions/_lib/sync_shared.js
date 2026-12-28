/**
 * Shared utilities for SinoDrill EdgeOne Pages Sync Edge Functions.
 * Pure Web Standards (V8 Edge Runtime compatible: no Node.js built-ins).
 */

const SYNC_KEY_PATTERN = /^[A-Za-z0-9_-]{24,128}$/;
const FSRS_STATES = new Set(['New', 'Learning', 'Review', 'Relearning']);
const PLATFORMS = new Set(['web', 'android']);
const THEME_STYLES = new Set(['paper', 'minimal']);
const COLOR_MODES = new Set(['light', 'dark', 'system']);
const BOOKMARK_TYPES = new Set(['entry', 'sense', 'sentence', 'drill', 'passage']);
const SUPPORTED_FSRS_VERSIONS = new Set(['fsrs-6-v1', 'fsrs-6-v2-daily']);
export const DEFAULT_ALLOWED_ORIGINS = [
  'https://sinodrill.zzlltt.xyz',
  'https://mteacase.github.io',
];
export const BACKUP_LIMITS = {
  sense_states: 5000,
  drill_states: 10000,
  review_logs: 50000,
  bookmarks: 10000,
  installed_packs: 100,
  read_passages: 5000,
  recent_sentence_ids: 10,
  passage_id_length: 200,
};

const encoder = new TextEncoder();

export function getEnvVar(context, name, fallback = '') {
  const fromCtx = context?.env?.[name];
  if (fromCtx !== undefined && fromCtx !== null && fromCtx !== '') {
    return String(fromCtx);
  }
  const fromGlobal = typeof globalThis !== 'undefined' ? globalThis[name] : undefined;
  if (fromGlobal !== undefined && fromGlobal !== null && fromGlobal !== '') {
    return String(fromGlobal);
  }
  return fallback;
}

export function resolveAllowedOrigins(context) {
  const allowedRaw = getEnvVar(context, 'SYNC_ALLOWED_ORIGINS', '');
  const parsed = allowedRaw
    .split(',')
    .map((s) => s.trim())
    .filter((s) => s.length > 0 && s !== '*');
  return parsed.length > 0 ? parsed : DEFAULT_ALLOWED_ORIGINS;
}

export function isOriginAllowed(context, requestOrigin) {
  if (!requestOrigin) return true;
  const allowedList = resolveAllowedOrigins(context);
  return allowedList.includes(requestOrigin);
}

export function buildCorsHeaders(context) {
  const allowedList = resolveAllowedOrigins(context);
  const requestOrigin = (context.request.headers.get('Origin') || '').trim();

  const headers = {
    'Access-Control-Allow-Methods': 'GET, HEAD, POST, OPTIONS',
    'Access-Control-Allow-Headers': 'Content-Type, X-Sync-Key, If-None-Match, If-Match',
    'Access-Control-Expose-Headers': 'ETag, X-Sync-Updated-At, X-Sync-Backend',
    'Access-Control-Max-Age': '86400',
    Vary: 'Origin',
  };

  if (requestOrigin && allowedList.includes(requestOrigin)) {
    headers['Access-Control-Allow-Origin'] = requestOrigin;
  }

  return headers;
}

export function jsonResponse(context, status, body, extraHeaders = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      'Content-Type': 'application/json; charset=utf-8',
      'Cache-Control': 'no-store, no-cache, max-age=0',
      'X-Content-Type-Options': 'nosniff',
      ...buildCorsHeaders(context),
      ...extraHeaders,
    },
  });
}

export function handlePreflight(context) {
  const requestOrigin = (context.request.headers.get('Origin') || '').trim();
  if (requestOrigin && !isOriginAllowed(context, requestOrigin)) {
    return new Response(null, {
      status: 403,
      headers: {
        Vary: 'Origin',
        'Cache-Control': 'no-store',
        'X-Content-Type-Options': 'nosniff',
      },
    });
  }
  return new Response(null, {
    status: 204,
    headers: {
      ...buildCorsHeaders(context),
      'Cache-Control': 'no-store',
    },
  });
}

export async function sha256Hex(input) {
  const bytes = typeof input === 'string' ? encoder.encode(input) : input;
  const digest = await crypto.subtle.digest('SHA-256', bytes);
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('');
}

export async function resolveSyncKey(context) {
  const url = new URL(context.request.url);
  if (url.searchParams.has('key') || url.searchParams.has('sync_key')) {
    return {
      ok: false,
      status: 400,
      error: 'SYNC_KEY_IN_QUERY_FORBIDDEN',
      message: '请勿将同步口令放在 URL 查询参数中，请通过请求头 X-Sync-Key 传递。',
    };
  }

  const rawKey = (context.request.headers.get('X-Sync-Key') || '').trim();
  if (!SYNC_KEY_PATTERN.test(rawKey)) {
    return {
      ok: false,
      status: 401,
      error: 'INVALID_SYNC_KEY',
      message: 'X-Sync-Key 必须为 24–128 位高熵 URL 安全字符 ([A-Za-z0-9_-])。',
    };
  }

  const keyHash = await sha256Hex(`sinodrill:sync:v1:${rawKey}`);
  return {
    ok: true,
    keyHash,
    kvKey: `sync:v1:${keyHash}`,
    r2Key: `backups/v1/${keyHash}.json`,
  };
}

function isPlainObject(val) {
  return Boolean(val) && typeof val === 'object' && !Array.isArray(val);
}

function isValidIsoDate(val) {
  return typeof val === 'string' && val.length >= 10 && !Number.isNaN(Date.parse(val));
}

/**
 * Lightweight runtime validator aligned with public/schema/backup_v1.schema.json.
 */
export function validateBackupV1(data) {
  if (!isPlainObject(data)) {
    return '备份根节点必须为 JSON 对象';
  }
  if (data.schema_version !== 1) {
    return 'schema_version 必须为 1';
  }
  if (!SUPPORTED_FSRS_VERSIONS.has(data.fsrs_config_version)) {
    return 'fsrs_config_version 必须为 "fsrs-6-v1" 或 "fsrs-6-v2-daily"';
  }
  if (!PLATFORMS.has(data.client_platform)) {
    return 'client_platform 必须为 "web" 或 "android"';
  }
  if (!isValidIsoDate(data.exported_at)) {
    return 'exported_at 必须为合法 ISO-8601 时间字符串';
  }
  if (
    data.client_version !== undefined &&
    (typeof data.client_version !== 'string' ||
      !/^[0-9]+\.[0-9]+\.[0-9]+(?:-[a-zA-Z0-9.-]+)?$/.test(data.client_version))
  ) {
    return 'client_version 格式不合法';
  }

  const s = data.settings;
  if (!isPlainObject(s)) {
    return 'settings 必须为对象';
  }
  if (!THEME_STYLES.has(s.themeStyle) || !COLOR_MODES.has(s.colorMode)) {
    return 'settings.themeStyle 或 colorMode 不合法';
  }
  if (typeof s.activeWordbookId !== 'string' || !/^wb_[a-z0-9_]+$/.test(s.activeWordbookId)) {
    return 'settings.activeWordbookId 格式不合法';
  }
  if (typeof s.ttsRate !== 'number' || s.ttsRate < 0.5 || s.ttsRate > 1.5) {
    return 'settings.ttsRate 必须在 0.5–1.5 之间';
  }
  if (!Number.isInteger(s.dailyNewLimit) || s.dailyNewLimit < 1 || s.dailyNewLimit > 200) {
    return 'settings.dailyNewLimit 必须为 1–200 的整数';
  }
  if (!Number.isInteger(s.dailyReviewLimit) || s.dailyReviewLimit < 1 || s.dailyReviewLimit > 500) {
    return 'settings.dailyReviewLimit 必须为 1–500 的整数';
  }

  const requiredArrays = [
    'sense_states',
    'drill_states',
    'review_logs',
    'bookmarks',
    'installed_packs',
  ];
  for (const field of requiredArrays) {
    if (!Array.isArray(data[field])) {
      return `${field} 必须为数组`;
    }
    if (data[field].length > BACKUP_LIMITS[field]) {
      return `${field} 长度超过上限 (${BACKUP_LIMITS[field]})`;
    }
  }

  if (data.read_passages !== undefined) {
    if (!Array.isArray(data.read_passages)) {
      return 'read_passages 必须为字符串数组';
    }
    if (data.read_passages.length > BACKUP_LIMITS.read_passages) {
      return `read_passages 长度超过上限 (${BACKUP_LIMITS.read_passages})`;
    }
    for (let i = 0; i < data.read_passages.length; i += 1) {
      const passageId = data.read_passages[i];
      if (
        typeof passageId !== 'string' ||
        passageId.trim().length === 0 ||
        passageId.length > BACKUP_LIMITS.passage_id_length
      ) {
        return `read_passages[${i}] 必须为非空字符串`;
      }
    }
  }

  for (let i = 0; i < data.sense_states.length; i += 1) {
    const item = data.sense_states[i];
    if (
      !isPlainObject(item) ||
      typeof item.sense_id !== 'string' ||
      !/^s_[a-z0-9_]+$/.test(item.sense_id) ||
      !FSRS_STATES.has(item.state) ||
      !Number.isInteger(item.reps) ||
      item.reps < 0 ||
      !Number.isInteger(item.learning_steps) ||
      item.learning_steps < 0
    ) {
      return `sense_states[${i}] 缺少必要字段或格式不合法`;
    }
    if (item.lapses !== undefined && (!Number.isInteger(item.lapses) || item.lapses < 0)) {
      return `sense_states[${i}].lapses 必须为非负整数`;
    }
    if (
      item.stability !== undefined &&
      (typeof item.stability !== 'number' || !Number.isFinite(item.stability) || item.stability < 0)
    ) {
      return `sense_states[${i}].stability 必须为非负数字`;
    }
    if (
      item.difficulty !== undefined &&
      (typeof item.difficulty !== 'number' ||
        !Number.isFinite(item.difficulty) ||
        item.difficulty < 0 ||
        item.difficulty > 10)
    ) {
      return `sense_states[${i}].difficulty 必须在 0–10 之间`;
    }
    if (
      item.elapsed_days !== undefined &&
      (typeof item.elapsed_days !== 'number' ||
        !Number.isFinite(item.elapsed_days) ||
        item.elapsed_days < 0)
    ) {
      return `sense_states[${i}].elapsed_days 必须为非负数字`;
    }
    if (
      item.scheduled_days !== undefined &&
      (typeof item.scheduled_days !== 'number' ||
        !Number.isFinite(item.scheduled_days) ||
        item.scheduled_days < 0)
    ) {
      return `sense_states[${i}].scheduled_days 必须为非负数字`;
    }
    if (item.recent_sentence_ids !== undefined) {
      if (
        !Array.isArray(item.recent_sentence_ids) ||
        item.recent_sentence_ids.length > BACKUP_LIMITS.recent_sentence_ids ||
        item.recent_sentence_ids.some(
          (sid) => typeof sid !== 'string' || !/^sent_[a-z0-9_]+$/.test(sid)
        )
      ) {
        return `sense_states[${i}].recent_sentence_ids 格式或长度不合法`;
      }
    }
  }

  for (let i = 0; i < data.drill_states.length; i += 1) {
    const item = data.drill_states[i];
    if (
      !isPlainObject(item) ||
      typeof item.drill_id !== 'string' ||
      !/^d_[a-z0-9_]+$/.test(item.drill_id) ||
      !FSRS_STATES.has(item.state)
    ) {
      return `drill_states[${i}] 缺少必要字段或格式不合法`;
    }
    if (
      item.learning_steps !== undefined &&
      (!Number.isInteger(item.learning_steps) || item.learning_steps < 0)
    ) {
      return `drill_states[${i}].learning_steps 必须为非负整数`;
    }
  }

  for (let i = 0; i < data.review_logs.length; i += 1) {
    const item = data.review_logs[i];
    if (
      !isPlainObject(item) ||
      typeof item.log_id !== 'string' ||
      item.log_id.length === 0 ||
      ![1, 2, 3, 4].includes(item.rating)
    ) {
      return `review_logs[${i}] 缺少必要字段或评分不合法`;
    }
  }

  for (let i = 0; i < data.bookmarks.length; i += 1) {
    const item = data.bookmarks[i];
    if (
      !isPlainObject(item) ||
      !BOOKMARK_TYPES.has(item.target_type) ||
      typeof item.target_id !== 'string' ||
      item.target_id.length === 0
    ) {
      return `bookmarks[${i}] 缺少必要字段或类型不合法`;
    }
  }

  for (let i = 0; i < data.installed_packs.length; i += 1) {
    const item = data.installed_packs[i];
    if (
      !isPlainObject(item) ||
      typeof item.pack_id !== 'string' ||
      !/^[a-z0-9]+(?:-[a-z0-9]+)*$/.test(item.pack_id)
    ) {
      return `installed_packs[${i}] 缺少合法 pack_id`;
    }
  }

  return null;
}

export function resolveKVNamespace(context) {
  const bindingName = getEnvVar(context, 'SYNC_KV_NAMESPACE', 'SINODRILL_SYNC_KV');
  if (context?.env?.[bindingName]) {
    return context.env[bindingName];
  }
  if (typeof globalThis !== 'undefined' && globalThis[bindingName]) {
    return globalThis[bindingName];
  }
  return null;
}

function toHex(arrayBuffer) {
  return Array.from(new Uint8Array(arrayBuffer))
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('');
}

async function hmacSha256(keyBytes, message) {
  const cryptoKey = await crypto.subtle.importKey(
    'raw',
    typeof keyBytes === 'string' ? encoder.encode(keyBytes) : keyBytes,
    { name: 'HMAC', hash: 'SHA-256' },
    false,
    ['sign']
  );
  return crypto.subtle.sign('HMAC', cryptoKey, encoder.encode(message));
}

function resolveR2Config(context) {
  const accountId = getEnvVar(context, 'R2_ACCOUNT_ID');
  const endpoint =
    getEnvVar(context, 'R2_ENDPOINT') ||
    (accountId ? `https://${accountId}.r2.cloudflarestorage.com` : '');
  const bucket = getEnvVar(context, 'R2_BUCKET');
  const accessKeyId = getEnvVar(context, 'R2_ACCESS_KEY_ID');
  const secretAccessKey = getEnvVar(context, 'R2_SECRET_ACCESS_KEY');

  if (!endpoint || !bucket || !accessKeyId || !secretAccessKey) {
    return null;
  }
  return {
    endpoint: endpoint.replace(/\/+$/, ''),
    bucket,
    accessKeyId,
    secretAccessKey,
  };
}

/**
 * Minimal Web-Crypto AWS SigV4 S3 request for Cloudflare R2 (GET / PUT).
 */
async function signedR2Fetch(r2Config, method, objectKey, bodyBytes = null, extraHeaders = {}) {
  const targetUrl = new URL(`${r2Config.endpoint}/${r2Config.bucket}/${objectKey}`);
  const now = new Date();
  const amzDate = now.toISOString().replace(/[:-]|\.\d{3}/g, '');
  const dateStamp = amzDate.slice(0, 8);
  const region = 'auto';
  const service = 's3';

  const payloadBytes = bodyBytes || new Uint8Array(0);
  const payloadHash = await sha256Hex(payloadBytes);

  const signHeaders = {
    host: targetUrl.host,
    'x-amz-content-sha256': payloadHash,
    'x-amz-date': amzDate,
    ...Object.fromEntries(
      Object.entries(extraHeaders).map(([k, v]) => [k.toLowerCase(), String(v)])
    ),
  };

  const sortedKeys = Object.keys(signHeaders).sort();
  const canonicalHeaders = sortedKeys.map((k) => `${k}:${signHeaders[k].trim()}\n`).join('');
  const signedHeaders = sortedKeys.join(';');

  const canonicalUri = targetUrl.pathname
    .split('/')
    .map((seg) => encodeURIComponent(seg))
    .join('/')
    .replace(/%2F/g, '/');

  const canonicalRequest = [
    method.toUpperCase(),
    canonicalUri,
    '',
    canonicalHeaders,
    signedHeaders,
    payloadHash,
  ].join('\n');

  const credentialScope = `${dateStamp}/${region}/${service}/aws4_request`;
  const stringToSign = [
    'AWS4-HMAC-SHA256',
    amzDate,
    credentialScope,
    await sha256Hex(canonicalRequest),
  ].join('\n');

  const kDate = await hmacSha256(`AWS4${r2Config.secretAccessKey}`, dateStamp);
  const kRegion = await hmacSha256(kDate, region);
  const kService = await hmacSha256(kRegion, service);
  const kSigning = await hmacSha256(kService, 'aws4_request');
  const signature = toHex(await hmacSha256(kSigning, stringToSign));

  const authorization =
    `AWS4-HMAC-SHA256 Credential=${r2Config.accessKeyId}/${credentialScope}, SignedHeaders=${signedHeaders}, Signature=${signature}`;

  const fetchHeaders = {
    ...signHeaders,
    Authorization: authorization,
  };
  delete fetchHeaders.host;

  return fetch(targetUrl.toString(), {
    method,
    headers: fetchHeaders,
    body: method === 'PUT' ? payloadBytes : undefined,
  });
}

export class PreconditionFailedError extends Error {
  constructor(
    message = '云端版本不匹配，请先拉取合并后再重试同步。',
    { reason = 'etag_mismatch' } = {}
  ) {
    super(message);
    this.name = 'PreconditionFailedError';
    this.status = 412;
    this.reason = reason;
  }
}

export function normalizeStrongEtag(etag) {
  if (typeof etag !== 'string') return '';
  const trimmed = etag.trim();
  if (!trimmed) return '';
  if (trimmed === '*') return '*';
  const unweak = trimmed.replace(/^W\//i, '').trim();
  if (!unweak) return '';
  const inner = unweak.replace(/^"+|"+$/g, '');
  return inner ? `"${inner}"` : '';
}

export function normalizeIfMatchHeader(raw) {
  if (typeof raw !== 'string') return '';
  const parts = raw
    .split(',')
    .map((p) => normalizeStrongEtag(p))
    .filter(Boolean);
  if (parts.length === 0) return '';
  if (parts.includes('*')) return '*';
  return parts.join(', ');
}

export async function putSyncObject(context, keyInfo, payloadText, meta, options = {}) {
  const backend = getEnvVar(context, 'SYNC_STORAGE_BACKEND', 'kv');
  const softMax = Number.parseInt(getEnvVar(context, 'SYNC_KV_SOFT_MAX_BYTES', '950000'), 10);
  const kv = resolveKVNamespace(context);
  const r2Config = resolveR2Config(context);
  const ifMatch = normalizeIfMatchHeader(options.ifMatch || '');
  const ifNoneMatch = (options.ifNoneMatch || '').trim();

  const checkKvPreconditions = async () => {
    if (!ifMatch && !ifNoneMatch) return;
    const rawExisting = await kv.get(keyInfo.kvKey);
    if (ifNoneMatch === '*') {
      if (rawExisting) {
        throw new PreconditionFailedError('云端备份已存在，请先拉取合并后再重试同步。', {
          reason: 'already_exists',
        });
      }
      return;
    }
    if (ifMatch) {
      if (!rawExisting) {
        throw new PreconditionFailedError('云端尚无匹配版本，请先拉取合并后再重试同步。', {
          reason: 'etag_mismatch',
        });
      }
      const parsedExisting = typeof rawExisting === 'string' ? JSON.parse(rawExisting) : rawExisting;
      if (!etagMatches(ifMatch, parsedExisting?.etag)) {
        throw new PreconditionFailedError('云端备份已被其他设备更新，请先拉取合并后再重试同步。', {
          reason: 'etag_mismatch',
        });
      }
    }
  };

  const writeToR2 = async () => {
    if (!r2Config) {
      throw new Error('R2 存储后端未配置完整环境变量 (R2_ENDPOINT, R2_BUCKET, R2_ACCESS_KEY_ID, R2_SECRET_ACCESS_KEY)');
    }
    const bytes = encoder.encode(payloadText);
    const putHeaders = {
      'content-type': 'application/json; charset=utf-8',
      'cache-control': 'no-store',
      'x-amz-meta-sync-etag': meta.etag,
      'x-amz-meta-updated-at': meta.updated_at,
    };
    if (ifMatch) {
      putHeaders['if-match'] = ifMatch;
    }
    if (ifNoneMatch) {
      putHeaders['if-none-match'] = ifNoneMatch;
    }
    const res = await signedR2Fetch(r2Config, 'PUT', keyInfo.r2Key, bytes, putHeaders);
    if (res.status === 412) {
      throw new PreconditionFailedError(
        ifNoneMatch === '*'
          ? '云端备份已存在，请先拉取合并后再重试同步。'
          : '云端备份已被其他设备更新，请先拉取合并后再重试同步。',
        { reason: ifNoneMatch === '*' ? 'already_exists' : 'etag_mismatch' }
      );
    }
    if (!res.ok) {
      const errText = await res.text();
      throw new Error(`R2 PUT 失败 (${res.status}): ${errText.slice(0, 200)}`);
    }
    return normalizeStrongEtag(res.headers.get('etag')) || meta.etag;
  };

  if (backend === 'r2') {
    const etag = await writeToR2();
    return { backend: 'r2', etag };
  }

  if (!kv) {
    if (backend === 'kv_with_r2_fallback' && r2Config) {
      const etag = await writeToR2();
      return { backend: 'r2', etag };
    }
    throw new Error('未检测到绑定的 EdgeOne KV 命名空间 (SYNC_KV_NAMESPACE)');
  }

  await checkKvPreconditions();

  if (backend === 'kv_with_r2_fallback' && meta.size_bytes > softMax && r2Config) {
    const etag = await writeToR2();
    const pointer = JSON.stringify({
      __storage: 'r2',
      objectKey: keyInfo.r2Key,
      etag,
      updated_at: meta.updated_at,
      size_bytes: meta.size_bytes,
    });
    await kv.put(keyInfo.kvKey, pointer);
    return { backend: 'r2', etag };
  }

  const envelope = JSON.stringify({
    __storage: 'kv',
    etag: meta.etag,
    updated_at: meta.updated_at,
    size_bytes: meta.size_bytes,
    payload: payloadText,
  });

  try {
    await kv.put(keyInfo.kvKey, envelope);
    return { backend: 'kv', etag: meta.etag };
  } catch (err) {
    if (backend === 'kv_with_r2_fallback' && r2Config) {
      const etag = await writeToR2();
      const pointer = JSON.stringify({
        __storage: 'r2',
        objectKey: keyInfo.r2Key,
        etag,
        updated_at: meta.updated_at,
        size_bytes: meta.size_bytes,
      });
      await kv.put(keyInfo.kvKey, pointer);
      return { backend: 'r2', etag };
    }
    throw err;
  }
}

export async function getSyncObject(context, keyInfo) {
  const backend = getEnvVar(context, 'SYNC_STORAGE_BACKEND', 'kv');
  const kv = resolveKVNamespace(context);
  const r2Config = resolveR2Config(context);

  const readFromR2 = async (objectKey, fallbackMeta = {}) => {
    if (!r2Config) {
      throw new Error('R2 存储后端未配置完整环境变量');
    }
    const res = await signedR2Fetch(r2Config, 'GET', objectKey);
    if (res.status === 404) {
      return null;
    }
    if (!res.ok) {
      const errText = await res.text();
      throw new Error(`R2 GET 失败 (${res.status}): ${errText.slice(0, 200)}`);
    }
    const payload = await res.text();
    const nativeEtag = normalizeStrongEtag(res.headers.get('etag'));
    const headerEtag = normalizeStrongEtag(res.headers.get('x-amz-meta-sync-etag'));
    const headerUpdatedAt = res.headers.get('x-amz-meta-updated-at');
    const resolvedEtag =
      nativeEtag || fallbackMeta.etag || headerEtag || `"${(await sha256Hex(payload)).slice(0, 32)}"`;
    return {
      backend: 'r2',
      payload,
      etag: resolvedEtag,
      updated_at: fallbackMeta.updated_at || headerUpdatedAt || new Date().toISOString(),
    };
  };

  if (backend === 'r2') {
    return readFromR2(keyInfo.r2Key);
  }

  if (!kv) {
    if (backend === 'kv_with_r2_fallback' && r2Config) {
      return readFromR2(keyInfo.r2Key);
    }
    throw new Error('未检测到绑定的 EdgeOne KV 命名空间 (SYNC_KV_NAMESPACE)');
  }

  const raw = await kv.get(keyInfo.kvKey);
  if (!raw) {
    return null;
  }

  const parsed = typeof raw === 'string' ? JSON.parse(raw) : raw;
  if (parsed.__storage === 'r2') {
    return readFromR2(parsed.objectKey || keyInfo.r2Key, parsed);
  }

  return {
    backend: 'kv',
    payload: parsed.payload,
    etag: parsed.etag,
    updated_at: parsed.updated_at,
  };
}

export function etagMatches(ifNoneMatchHeader, currentEtag) {
  if (!ifNoneMatchHeader || !currentEtag) return false;
  const normalize = (tag) => tag.trim().replace(/^W\//i, '');
  const target = normalize(currentEtag);
  return ifNoneMatchHeader
    .split(',')
    .map((item) => item.trim())
    .some((item) => item === '*' || normalize(item) === target);
}
