import type { SinoDrillDB } from '@/db/schema';
import type { BackupV1 } from '@/types/contracts';
import { exportBackup, importBackup, type ImportBackupSummary } from './backup';

export const DEFAULT_SYNC_API_BASE_URL = 'https://sinodrill-edge.mteacase.dpdns.org';
export const DEFAULT_SYNC_MAX_BYTES = 2 * 1024 * 1024; // 2 MiB
export const SYNC_KEY_PATTERN = /^[A-Za-z0-9_-]{24,128}$/;
export const MAX_SYNC_CONFLICT_RETRIES = 2;

export class SyncPreconditionError extends Error {
  readonly status = 412;
  readonly currentEtag: string | null;

  constructor(message: string, currentEtag: string | null = null) {
    super(message);
    this.name = 'SyncPreconditionError';
    this.currentEtag = currentEtag;
  }
}

const SYNC_KEY_ALPHABET = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_';
const STORAGE_KEYS = {
  syncKey: 'sinodrill:syncKey',
  etag: 'sinodrill:syncEtag',
  updatedAt: 'sinodrill:syncUpdatedAt',
  contentHash: 'sinodrill:syncContentHash',
} as const;

const SYNC_REQUEST_TIMEOUT_MS = 20_000;

async function fetchSyncWithTimeout(
  fetcher: typeof fetch,
  url: string,
  init: RequestInit,
  timeoutMs = SYNC_REQUEST_TIMEOUT_MS
): Promise<Response> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetcher(url, {
      ...init,
      signal: controller.signal,
    });
  } catch (err) {
    if (err instanceof Error && err.name === 'AbortError') {
      throw new Error('云端同步请求超时，请检查网络后重试。');
    }
    throw err;
  } finally {
    clearTimeout(timer);
  }
}

export interface SyncStorage {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
  removeItem(key: string): void;
}

function getDefaultStorage(): SyncStorage | null {
  if (typeof window === 'undefined') return null;
  try {
    return window.localStorage;
  } catch {
    return null;
  }
}

export function getSyncApiBaseUrl(
  env: { VITE_SYNC_API_BASE_URL?: string } = import.meta.env
): string {
  const configured = env.VITE_SYNC_API_BASE_URL?.trim();
  const base = configured || DEFAULT_SYNC_API_BASE_URL;
  return base.replace(/\/+$/, '');
}

export function isValidSyncKey(key: string): boolean {
  return SYNC_KEY_PATTERN.test(key.trim());
}

/**
 * Generates a high-entropy URL-safe Sync Key (32 chars = 192 bits) matching server regex ^[A-Za-z0-9_-]{24,128}$.
 */
export function generateSyncKey(length = 32): string {
  const safeLen = Math.max(24, Math.min(128, length));
  const bytes = new Uint8Array(safeLen);
  crypto.getRandomValues(bytes);
  return Array.from(bytes, (b) => SYNC_KEY_ALPHABET[b & 63]).join('');
}

export interface StoredSyncMeta {
  syncKey: string;
  etag: string | null;
  updatedAt: string | null;
  contentHash: string | null;
}

export function loadSyncMeta(storage: SyncStorage | null = getDefaultStorage()): StoredSyncMeta {
  if (!storage) {
    return { syncKey: '', etag: null, updatedAt: null, contentHash: null };
  }
  return {
    syncKey: storage.getItem(STORAGE_KEYS.syncKey) ?? '',
    etag: storage.getItem(STORAGE_KEYS.etag),
    updatedAt: storage.getItem(STORAGE_KEYS.updatedAt),
    contentHash: storage.getItem(STORAGE_KEYS.contentHash),
  };
}

export function saveSyncKey(
  syncKey: string,
  storage: SyncStorage | null = getDefaultStorage()
): void {
  if (!storage) return;
  const trimmed = syncKey.trim();
  const prev = storage.getItem(STORAGE_KEYS.syncKey) ?? '';
  if (prev !== trimmed) {
    // Switching Sync Key invalidates prior remote ETag & hash cache
    storage.removeItem(STORAGE_KEYS.etag);
    storage.removeItem(STORAGE_KEYS.updatedAt);
    storage.removeItem(STORAGE_KEYS.contentHash);
  }
  if (trimmed) {
    storage.setItem(STORAGE_KEYS.syncKey, trimmed);
  } else {
    storage.removeItem(STORAGE_KEYS.syncKey);
  }
}

function saveRemoteSyncMeta(
  meta: { etag?: string | null; updatedAt?: string | null; contentHash?: string | null },
  storage: SyncStorage | null = getDefaultStorage()
): void {
  if (!storage) return;
  if (meta.etag !== undefined) {
    if (meta.etag) storage.setItem(STORAGE_KEYS.etag, meta.etag);
    else storage.removeItem(STORAGE_KEYS.etag);
  }
  if (meta.updatedAt !== undefined) {
    if (meta.updatedAt) storage.setItem(STORAGE_KEYS.updatedAt, meta.updatedAt);
    else storage.removeItem(STORAGE_KEYS.updatedAt);
  }
  if (meta.contentHash !== undefined) {
    if (meta.contentHash) storage.setItem(STORAGE_KEYS.contentHash, meta.contentHash);
    else storage.removeItem(STORAGE_KEYS.contentHash);
  }
}

async function sha256Text(text: string): Promise<string> {
  const bytes = new TextEncoder().encode(text);
  const digest = await crypto.subtle.digest('SHA-256', bytes);
  return Array.from(new Uint8Array(digest), (b) => b.toString(16).padStart(2, '0')).join('');
}

function canonicalizeProgress(backup: BackupV1) {
  const sortBy = <T>(arr: T[], keyFn: (item: T) => string) =>
    [...arr].sort((a, b) => keyFn(a).localeCompare(keyFn(b)));

  return {
    sense_states: sortBy(backup.sense_states, (s) => s.sense_id),
    drill_states: sortBy(backup.drill_states, (d) => d.drill_id),
    review_logs: sortBy(backup.review_logs, (l) => l.log_id),
    bookmarks: sortBy(backup.bookmarks, (b) =>
      typeof b === 'string' ? b : `${b.target_type}:${b.target_id}`
    ),
    read_passages: sortBy(backup.read_passages ?? [], (id) => id),
  };
}

function stableJson(value: unknown): string {
  if (Array.isArray(value)) {
    return `[${value.map(stableJson).join(',')}]`;
  }
  if (value && typeof value === 'object') {
    const obj = value as Record<string, unknown>;
    const keys = Object.keys(obj)
      .filter((k) => obj[k] !== undefined)
      .sort();
    return `{${keys.map((k) => `${JSON.stringify(k)}:${stableJson(obj[k])}`).join(',')}}`;
  }
  return JSON.stringify(value);
}

export async function computeBackupProgressHash(backup: BackupV1): Promise<string> {
  return sha256Text(JSON.stringify(canonicalizeProgress(backup)));
}

export async function computeBackupStateHash(backup: BackupV1): Promise<string> {
  return sha256Text(
    stableJson({
      settings: backup.settings,
      ...canonicalizeProgress(backup),
    })
  );
}

async function parseErrorMessage(res: Response, fallback: string): Promise<string> {
  try {
    const body = (await res.json()) as { message?: string; error?: string };
    return body.message || body.error || fallback;
  } catch {
    return fallback;
  }
}

export type PullResult =
  | {
      status: 'not_modified';
      etag: string | null;
      updatedAt: string | null;
      backend: string | null;
    }
  | {
      status: 'not_found';
    }
  | {
      status: 'merged';
      etag: string | null;
      updatedAt: string | null;
      backend: string | null;
      remoteBackup: BackupV1;
      summary: ImportBackupSummary;
    };

export async function pullFromCloud(
  database: SinoDrillDB,
  options: {
    syncKey: string;
    apiBaseUrl?: string;
    etag?: string | null;
    ignoreEtag?: boolean;
    overwriteSettings?: boolean;
    storage?: SyncStorage | null;
    fetchImpl?: typeof fetch;
  }
): Promise<PullResult> {
  const cleanKey = options.syncKey.trim();
  if (!isValidSyncKey(cleanKey)) {
    throw new Error('跨端同步口令格式无效：需为 24–128 位字母、数字、下划线或连字符。');
  }

  const storage = options.storage === undefined ? getDefaultStorage() : options.storage;
  const fetcher = options.fetchImpl ?? fetch;
  const apiBase = (options.apiBaseUrl || getSyncApiBaseUrl()).replace(/\/+$/, '');
  const storedEtag = options.ignoreEtag
    ? null
    : options.etag !== undefined
      ? options.etag
      : loadSyncMeta(storage).etag;

  const headers: Record<string, string> = {
    'X-Sync-Key': cleanKey,
  };
  if (storedEtag) {
    headers['If-None-Match'] = storedEtag;
  }

  const res = await fetchSyncWithTimeout(fetcher, `${apiBase}/api/sync/pull`, {
    method: 'GET',
    headers,
  });

  if (res.status === 304) {
    const nextEtag = res.headers.get('ETag') ?? storedEtag;
    const nextUpdated = res.headers.get('X-Sync-Updated-At') ?? loadSyncMeta(storage).updatedAt;
    const backend = res.headers.get('X-Sync-Backend');
    saveRemoteSyncMeta({ etag: nextEtag, updatedAt: nextUpdated }, storage);
    return {
      status: 'not_modified',
      etag: nextEtag,
      updatedAt: nextUpdated,
      backend,
    };
  }

  if (res.status === 404) {
    return { status: 'not_found' };
  }

  if (!res.ok) {
    throw new Error(await parseErrorMessage(res, `云端拉取失败 (${res.status})`));
  }

  const remoteBackup = (await res.json()) as BackupV1;
  const summary = await importBackup(database, remoteBackup, {
    mode: 'smart_merge',
    overwriteSettings: options.overwriteSettings ?? false,
  });

  const nextEtag = res.headers.get('ETag');
  const nextUpdated = res.headers.get('X-Sync-Updated-At') ?? remoteBackup.exported_at;
  const backend = res.headers.get('X-Sync-Backend');
  saveRemoteSyncMeta({ etag: nextEtag, updatedAt: nextUpdated }, storage);

  return {
    status: 'merged',
    etag: nextEtag,
    updatedAt: nextUpdated,
    backend,
    remoteBackup,
    summary,
  };
}

export interface PushResult {
  ok: true;
  updatedAt: string;
  etag: string | null;
  sizeBytes: number;
  backend: string | null;
}

export async function pushToCloud(
  database: SinoDrillDB,
  options: {
    syncKey: string;
    apiBaseUrl?: string;
    ifMatch?: string | null;
    ifNoneMatch?: string | null;
    forceOverwrite?: boolean;
    storage?: SyncStorage | null;
    fetchImpl?: typeof fetch;
  }
): Promise<PushResult> {
  const cleanKey = options.syncKey.trim();
  if (!isValidSyncKey(cleanKey)) {
    throw new Error('跨端同步口令格式无效：需为 24–128 位字母、数字、下划线或连字符。');
  }

  const storage = options.storage === undefined ? getDefaultStorage() : options.storage;
  const fetcher = options.fetchImpl ?? fetch;
  const apiBase = (options.apiBaseUrl || getSyncApiBaseUrl()).replace(/\/+$/, '');

  const payload = await exportBackup(database);
  const headers: Record<string, string> = {
    'Content-Type': 'application/json',
    'X-Sync-Key': cleanKey,
  };
  if (!options.forceOverwrite) {
    if (options.ifMatch) {
      headers['If-Match'] = options.ifMatch;
    } else if (options.ifNoneMatch) {
      headers['If-None-Match'] = options.ifNoneMatch;
    }
  }

  const res = await fetchSyncWithTimeout(fetcher, `${apiBase}/api/sync/push`, {
    method: 'POST',
    headers,
    body: JSON.stringify(payload),
  });

  if (res.status === 412) {
    let message = '云端进度已被其他设备更新，正在重新拉取合并。';
    let currentEtag: string | null = res.headers.get('ETag');
    try {
      const errBody = (await res.json()) as {
        message?: string;
        current_etag?: string | null;
      };
      if (errBody.message) message = errBody.message;
      if (errBody.current_etag !== undefined) currentEtag = errBody.current_etag;
    } catch {
      // Fallback to header/default message
    }
    throw new SyncPreconditionError(message, currentEtag);
  }

  if (!res.ok) {
    throw new Error(await parseErrorMessage(res, `云端推送失败 (${res.status})`));
  }

  const body = (await res.json()) as {
    ok: boolean;
    updated_at: string;
    etag?: string;
    size_bytes?: number;
    backend?: string;
  };
  const etag = body.etag ?? res.headers.get('ETag');
  const updatedAt = body.updated_at || res.headers.get('X-Sync-Updated-At') || payload.exported_at;
  const backend = body.backend ?? res.headers.get('X-Sync-Backend');
  const contentHash = await computeBackupStateHash(payload);

  saveRemoteSyncMeta({ etag, updatedAt, contentHash }, storage);

  return {
    ok: true,
    updatedAt,
    etag,
    sizeBytes: body.size_bytes ?? 0,
    backend,
  };
}

export interface CloudSyncResult {
  action: 'up_to_date' | 'pulled_only' | 'pushed_initial' | 'pushed_local_changes' | 'merged_and_pushed';
  etag: string | null;
  updatedAt: string | null;
  backend: string | null;
  summary?: ImportBackupSummary;
  conflictRetries?: number;
}

/**
 * Full bi-directional convergence flow with optimistic locking (`If-Match` / `If-None-Match: *`):
 * 1) GET /api/sync/pull (with If-None-Match)
 * 2) Smart-merge remote into local by last_review / log_id / created_at
 * 3) Push back conditionally (`If-None-Match: *` on initial create, `If-Match: <etag>` on update)
 * 4) On HTTP 412 Precondition Failed, automatically re-pull -> merge -> retry (max 2 retries)
 */
export async function syncWithCloud(
  database: SinoDrillDB,
  options: {
    syncKey: string;
    apiBaseUrl?: string;
    overwriteSettings?: boolean;
    maxConflictRetries?: number;
    storage?: SyncStorage | null;
    fetchImpl?: typeof fetch;
  }
): Promise<CloudSyncResult> {
  const storage = options.storage === undefined ? getDefaultStorage() : options.storage;
  const maxRetries = Math.max(0, options.maxConflictRetries ?? MAX_SYNC_CONFLICT_RETRIES);

  for (let attempt = 0; attempt <= maxRetries; attempt += 1) {
    const isRetry = attempt > 0;
    const pullRes = await pullFromCloud(database, {
      syncKey: options.syncKey,
      apiBaseUrl: options.apiBaseUrl,
      ignoreEtag: isRetry,
      overwriteSettings: options.overwriteSettings,
      storage,
      fetchImpl: options.fetchImpl,
    });

    try {
      if (pullRes.status === 'not_found') {
        const pushRes = await pushToCloud(database, {
          syncKey: options.syncKey,
          apiBaseUrl: options.apiBaseUrl,
          ifNoneMatch: '*',
          storage,
          fetchImpl: options.fetchImpl,
        });
        return {
          action: 'pushed_initial',
          etag: pushRes.etag,
          updatedAt: pushRes.updatedAt,
          backend: pushRes.backend,
          ...(isRetry ? { conflictRetries: attempt } : {}),
        };
      }

      if (pullRes.status === 'not_modified') {
        const localBackup = await exportBackup(database);
        const localStateHash = await computeBackupStateHash(localBackup);
        const storedHash = loadSyncMeta(storage).contentHash;
        if (storedHash && localStateHash === storedHash) {
          return {
            action: 'up_to_date',
            etag: pullRes.etag,
            updatedAt: pullRes.updatedAt,
            backend: pullRes.backend,
          };
        }
        const pushRes = await pushToCloud(database, {
          syncKey: options.syncKey,
          apiBaseUrl: options.apiBaseUrl,
          ifMatch: pullRes.etag ?? undefined,
          storage,
          fetchImpl: options.fetchImpl,
        });
        return {
          action: 'pushed_local_changes',
          etag: pushRes.etag,
          updatedAt: pushRes.updatedAt,
          backend: pushRes.backend,
          ...(isRetry ? { conflictRetries: attempt } : {}),
        };
      }

      // status === 'merged': check whether merged progress AND settings differ from remote
      const mergedLocal = await exportBackup(database);
      const [
        mergedProgressHash,
        remoteProgressHash,
        mergedSettingsHash,
        remoteSettingsHash,
        mergedStateHash,
      ] = await Promise.all([
        computeBackupProgressHash(mergedLocal),
        computeBackupProgressHash(pullRes.remoteBackup),
        sha256Text(stableJson(mergedLocal.settings)),
        sha256Text(stableJson(pullRes.remoteBackup.settings)),
        computeBackupStateHash(mergedLocal),
      ]);

      if (mergedProgressHash === remoteProgressHash && mergedSettingsHash === remoteSettingsHash) {
        saveRemoteSyncMeta({ contentHash: mergedStateHash }, storage);
        return {
          action: 'pulled_only',
          etag: pullRes.etag,
          updatedAt: pullRes.updatedAt,
          backend: pullRes.backend,
          summary: pullRes.summary,
          ...(isRetry ? { conflictRetries: attempt } : {}),
        };
      }

      const pushRes = await pushToCloud(database, {
        syncKey: options.syncKey,
        apiBaseUrl: options.apiBaseUrl,
        ifMatch: pullRes.etag ?? undefined,
        storage,
        fetchImpl: options.fetchImpl,
      });
      return {
        action: 'merged_and_pushed',
        etag: pushRes.etag,
        updatedAt: pushRes.updatedAt,
        backend: pushRes.backend,
        summary: pullRes.summary,
        ...(isRetry ? { conflictRetries: attempt } : {}),
      };
    } catch (err) {
      if (err instanceof SyncPreconditionError) {
        if (attempt < maxRetries) {
          continue;
        }
        throw new Error(
          `云端进度持续被其他设备更新，已自动合并并重试 ${maxRetries} 次仍未成功，请稍后重试。`
        );
      }
      throw err;
    }
  }

  throw new Error('云端同步冲突重试已达上限，请稍后重试。');
}
