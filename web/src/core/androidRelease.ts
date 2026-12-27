export interface AndroidVersionManifest {
  schema_version: number;
  latest_version_code: number;
  latest_version_name: string;
  min_supported_code: number;
  apk_url: string;
  fallback_urls?: string[];
  release_page_url?: string;
  apk_sha256: string;
  apk_size_bytes: number;
  released_at?: string;
  changelog?: string[];
  force_update_message?: string | null;
}

export const ANDROID_APP_PACKAGE_ID = 'com.mteacase.sinodrill';

export const ANDROID_VERSION_MANIFEST_URLS = [
  'https://sinodrill-cdn.mteacase.dpdns.org/releases/android/app-version.json',
  'https://gitee.com/MTeaCase/SinoDrill/raw/main/app-version.json',
] as const;

export const ANDROID_RELEASE_PAGE_FALLBACK = 'https://gitee.com/MTeaCase/SinoDrill/releases';

export const ALLOWED_RELEASE_HOSTS = new Set([
  'sinodrill-cdn.mteacase.dpdns.org',
  'gitee.com',
  'github.com',
]);

/**
 * Validates that an Android release/manifest URL uses `https://` and targets an allowlisted host.
 */
export function isAllowedReleaseUrl(rawUrl: string): boolean {
  try {
    const parsed = new URL(rawUrl.trim());
    return (
      parsed.protocol === 'https:' &&
      ALLOWED_RELEASE_HOSTS.has(parsed.hostname.toLowerCase())
    );
  } catch {
    return false;
  }
}

export interface FetchAndroidReleaseOptions {
  urls?: readonly string[];
  timeoutMs?: number;
  fetchImpl?: typeof fetch;
}

async function fetchWithTimeout(
  url: string,
  timeoutMs: number,
  fetchImpl: typeof fetch
): Promise<Response> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetchImpl(url, {
      method: 'GET',
      cache: 'no-store',
      signal: controller.signal,
    });
  } finally {
    clearTimeout(timer);
  }
}

/**
 * Fetches Android `app-version.json` following the CORS-safe dual-endpoint fallback order
 * (EdgeOne/R2 CDN primary -> Gitee Raw fallback) so browsers avoid spurious CORS console errors.
 */
export async function fetchLatestAndroidRelease(
  options: FetchAndroidReleaseOptions = {}
): Promise<AndroidVersionManifest> {
  const urls = options.urls ?? ANDROID_VERSION_MANIFEST_URLS;
  const timeoutMs = options.timeoutMs ?? 6000;
  const fetchImpl = options.fetchImpl ?? fetch;

  let lastError: Error | null = null;
  const dedupedUrls = Array.from(new Set(urls));

  for (const url of dedupedUrls) {
    if (!isAllowedReleaseUrl(url)) {
      lastError = new Error('拒绝从非官方或非 HTTPS 地址获取版本清单');
      continue;
    }
    try {
      const response = await fetchWithTimeout(url, timeoutMs, fetchImpl);
      if (!response.ok) {
        throw new Error(`HTTP ${response.status}`);
      }
      const raw = (await response.text()).trim();
      if (!raw) {
        throw new Error('版本清单为空');
      }
      if (raw.startsWith('<')) {
        throw new Error('版本清单响应为 HTML 页面，非 JSON');
      }
      const parsed = JSON.parse(raw) as Partial<AndroidVersionManifest>;
      if (
        typeof parsed.latest_version_name !== 'string' ||
        typeof parsed.apk_url !== 'string' ||
        typeof parsed.latest_version_code !== 'number'
      ) {
        throw new Error('版本清单缺少必填字段');
      }
      if (!isAllowedReleaseUrl(parsed.apk_url)) {
        throw new Error('安装包下载地址不在官方安全白名单内');
      }
      const safeFallbacks = Array.isArray(parsed.fallback_urls)
        ? parsed.fallback_urls.filter((u): u is string => typeof u === 'string' && isAllowedReleaseUrl(u))
        : [];
      const safeReleasePage =
        typeof parsed.release_page_url === 'string' && isAllowedReleaseUrl(parsed.release_page_url)
          ? parsed.release_page_url
          : ANDROID_RELEASE_PAGE_FALLBACK;
      return {
        schema_version: parsed.schema_version ?? 1,
        latest_version_code: parsed.latest_version_code,
        latest_version_name: parsed.latest_version_name,
        min_supported_code: parsed.min_supported_code ?? parsed.latest_version_code,
        apk_url: parsed.apk_url,
        fallback_urls: safeFallbacks,
        release_page_url: safeReleasePage,
        apk_sha256: parsed.apk_sha256 ?? '',
        apk_size_bytes: parsed.apk_size_bytes ?? 0,
        released_at: parsed.released_at ?? '',
        changelog: Array.isArray(parsed.changelog) ? parsed.changelog : [],
        force_update_message: parsed.force_update_message ?? null,
      };
    } catch (err) {
      lastError = err instanceof Error ? err : new Error(String(err));
    }
  }

  throw lastError ?? new Error('获取 Android 版本信息失败');
}
