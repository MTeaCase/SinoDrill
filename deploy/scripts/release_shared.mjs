/**
 * Shared helpers for SinoDrill Android dual-link releases (Gitee primary + EdgeOne CDN/R2 fallback).
 */

import crypto from 'node:crypto';
import fs from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

export const DEPLOY_DIR = path.resolve(__dirname, '..');
export const REPO_ROOT = path.resolve(DEPLOY_DIR, '..');

export async function loadEnvFiles() {
  const candidates = [
    path.join(REPO_ROOT, '.env.local'),
    path.join(DEPLOY_DIR, '.env.local'),
  ];
  for (const filePath of candidates) {
    let raw;
    try {
      raw = await fs.readFile(filePath, 'utf8');
    } catch {
      continue;
    }
    for (const line of raw.split(/\r?\n/)) {
      const trimmed = line.trim();
      if (!trimmed || trimmed.startsWith('#')) continue;
      const eqIdx = trimmed.indexOf('=');
      if (eqIdx <= 0) continue;
      const key = trimmed.slice(0, eqIdx).trim();
      let val = trimmed.slice(eqIdx + 1).trim();
      if (
        (val.startsWith('"') && val.endsWith('"')) ||
        (val.startsWith("'") && val.endsWith("'"))
      ) {
        val = val.slice(1, -1);
      }
      if (!(key in process.env)) {
        process.env[key] = val;
      }
    }
  }
}

export function hashBuffer(buf, algorithm) {
  return crypto.createHash(algorithm).update(buf).digest('hex');
}

export function joinObjectKey(prefix, relativeKey) {
  const normalized = relativeKey.replace(/\\/g, '/').replace(/^\/+/, '');
  return prefix ? `${prefix}/${normalized}` : normalized;
}

export function assertValidApkMagicBytes(apkBytes, filePath) {
  if (
    apkBytes.length < 4 ||
    apkBytes[0] !== 0x50 ||
    apkBytes[1] !== 0x4b ||
    apkBytes[2] !== 0x03 ||
    apkBytes[3] !== 0x04
  ) {
    throw new Error(`无效 APK 文件（缺少 ZIP 魔数 PK\\x03\\x04）: ${filePath}`);
  }
}

export function resolveGiteeConfig(opts) {
  const envOwner = process.env.GITEE_OWNER || 'MTeaCase';
  const envRepo = process.env.GITEE_REPO || 'SinoDrill';
  const slug = opts.giteeRepo || `${envOwner}/${envRepo}`;
  const parts = slug.split('/').filter(Boolean);
  if (parts.length !== 2) {
    throw new Error(`无效 --gitee-repo: ${slug}，应为 <owner>/<repo> 格式`);
  }
  return {
    owner: parts[0],
    repo: parts[1],
    branch: opts.giteeBranch || process.env.GITEE_BRANCH || 'main',
    tag: opts.giteeTag || (opts.versionName ? `v${opts.versionName}` : ''),
  };
}

export function syncManifestBytes(apkRelease) {
  apkRelease.versionJsonText = `${JSON.stringify(apkRelease.appVersion, null, 2)}\n`;
  apkRelease.versionBytes = Buffer.from(apkRelease.versionJsonText, 'utf8');
}

export async function writeLocalAppVersionManifests(apkRelease) {
  await fs.writeFile(apkRelease.deployManifestPath, apkRelease.versionBytes);
  if (path.resolve(apkRelease.giteeManifestPath) !== path.resolve(apkRelease.deployManifestPath)) {
    await fs.mkdir(path.dirname(apkRelease.giteeManifestPath), { recursive: true });
    await fs.writeFile(apkRelease.giteeManifestPath, apkRelease.versionBytes);
  }
}

/**
 * Validate APK file, compute SHA-256 / size_bytes, and prepare dual-link app-version.json.
 */
export async function prepareApkRelease(opts) {
  if (!opts.apk) {
    throw new Error('发布 APK 需要传入 --apk <apk文件路径>');
  }
  if (!Number.isInteger(opts.versionCode) || opts.versionCode <= 0) {
    throw new Error('发布 APK 必须指定合法正整数 --version-code');
  }
  if (!opts.versionName || !/^\d+\.\d+\.\d+(?:-[a-zA-Z0-9.-]+)?$/.test(opts.versionName)) {
    throw new Error('发布 APK 必须指定合法 SemVer --version-name（如 1.0.0）');
  }

  const apkBytes = await fs.readFile(opts.apk);
  assertValidApkMagicBytes(apkBytes, opts.apk);

  const apkSha256 = hashBuffer(apkBytes, 'sha256');
  const apkMd5 = hashBuffer(apkBytes, 'md5');
  const apkFilename = opts.apkFilename || `sinodrill-v${opts.versionName}.apk`;
  const apkKey = joinObjectKey(opts.prefix || '', `releases/android/${apkFilename}`);

  const cdnBase = (process.env.CDN_BASE_URL || 'https://sinodrill-cdn.mteacase.dpdns.org').replace(/\/+$/, '');
  const fallbackApkUrl = `${cdnBase}/${apkKey}`;

  const gitee = resolveGiteeConfig(opts);
  const giteeBaseUrl = `https://gitee.com/${gitee.owner}/${gitee.repo}`;
  const primaryApkUrl = `${giteeBaseUrl}/releases/download/${gitee.tag}/${apkFilename}`;
  const releasePageUrl = `${giteeBaseUrl}/releases`;

  const appVersion = {
    schema_version: 1,
    latest_version_code: opts.versionCode,
    latest_version_name: opts.versionName,
    min_supported_code: opts.minSupportedCode || opts.versionCode,
    apk_url: primaryApkUrl,
    fallback_urls: [fallbackApkUrl],
    release_page_url: releasePageUrl,
    apk_sha256: apkSha256,
    apk_size_bytes: apkBytes.length,
    released_at: new Date().toISOString().replace(/\.\d{3}Z$/, 'Z'),
    changelog:
      Array.isArray(opts.changelog) && opts.changelog.length > 0
        ? opts.changelog
        : [`发布 SinoDrill Android v${opts.versionName} 正式版。`],
  };
  if (opts.forceUpdateMessage) {
    appVersion.force_update_message = opts.forceUpdateMessage;
  }

  const deployManifestPath = path.join(DEPLOY_DIR, 'app-version.json');
  const giteeManifestPath = opts.giteeManifestOut || opts.manifestOut || path.join(REPO_ROOT, 'app-version.json');

  const apkRelease = {
    apkPath: opts.apk,
    apkFilename,
    apkKey,
    apkBytes,
    apkSha256,
    apkMd5,
    apkSizeBytes: apkBytes.length,
    appVersion,
    versionJsonText: '',
    versionBytes: Buffer.alloc(0),
    deployManifestPath,
    giteeManifestPath,
    gitee,
  };
  syncManifestBytes(apkRelease);

  if (!opts.dryRun) {
    await writeLocalAppVersionManifests(apkRelease);
  }

  return apkRelease;
}

export function logApkSummary(apkRelease, dryRun) {
  if (!apkRelease) return;
  console.log('\n[Android 双链发版摘要]');
  console.log(`  Version     : ${apkRelease.appVersion.latest_version_name} (${apkRelease.appVersion.latest_version_code}), min=${apkRelease.appVersion.min_supported_code}`);
  console.log(`  APK Size    : ${apkRelease.apkSizeBytes} B`);
  console.log(`  APK SHA-256 : ${apkRelease.apkSha256}`);
  console.log(`  主链 (Gitee): ${apkRelease.appVersion.apk_url}`);
  console.log(`  备链 (R2CDN): ${apkRelease.appVersion.fallback_urls.join(', ')}`);
  console.log(`  兜底发布页  : ${apkRelease.appVersion.release_page_url}`);
  if (dryRun) {
    console.log(`  [DRY-RUN] 预计写入: ${path.relative(REPO_ROOT, apkRelease.deployManifestPath)} 与 ${path.relative(REPO_ROOT, apkRelease.giteeManifestPath)}`);
    console.log('  [DRY-RUN] app-version.json 预览:\n' + apkRelease.versionJsonText.trimEnd());
  } else {
    console.log(`  已生成 EdgeOne 版 : ${path.relative(REPO_ROOT, apkRelease.deployManifestPath)}`);
    console.log(`  已生成 Gitee 根版 : ${path.relative(REPO_ROOT, apkRelease.giteeManifestPath)}`);
  }
}

async function giteeFetchJson(url, init = {}) {
  const res = await fetch(url, init);
  const text = await res.text();
  let json = null;
  try {
    json = text ? JSON.parse(text) : null;
  } catch {
    json = null;
  }
  return { res, text, json };
}

async function upsertGiteeRootManifest({ apiBase, token, tokenQuery, owner, repo, branch, tag, versionBytes }) {
  const contentBase64 = versionBytes.toString('base64');
  const existingContent = await giteeFetchJson(
    `${apiBase}/contents/app-version.json?ref=${encodeURIComponent(branch)}&${tokenQuery}`
  );
  const existingSha = existingContent.res.ok ? existingContent.json?.sha : null;
  const existingRemoteContent = (existingContent.json?.content || '').replace(/\s+/g, '');

  if (existingSha && existingRemoteContent === contentBase64) {
    console.log('[Gitee SKIP] 仓库根目录 app-version.json 内容未变化。');
    return false;
  }

  const method = existingSha ? 'PUT' : 'POST';
  const commitBody = {
    access_token: token,
    content: contentBase64,
    message: `chore(release): publish Android ${tag} app-version.json`,
    branch,
    ...(existingSha ? { sha: existingSha } : {}),
  };

  const putRes = await giteeFetchJson(`${apiBase}/contents/app-version.json`, {
    method,
    headers: { 'Content-Type': 'application/json; charset=utf-8' },
    body: JSON.stringify(commitBody),
  });
  if (!putRes.res.ok) {
    throw new Error(`更新 Gitee 根目录 app-version.json 失败 (${putRes.res.status}): ${putRes.text}`);
  }
  console.log(`[Gitee COMMIT] 已更新 ${owner}/${repo}@${branch}:/app-version.json`);
  return true;
}

/**
 * Create/reuse Gitee Release, upload APK attachment (capturing direct URL),
 * and create/update root app-version.json via Gitee v5 OpenAPI.
 */
export async function publishGiteeRelease(apkRelease, { force = false, dryRun = false } = {}) {
  const { owner, repo, branch, tag } = apkRelease.gitee;
  if (dryRun) {
    console.log('\n[Gitee DRY-RUN 发版计划]');
    console.log(`  1) 创建或复用 Release Tag : ${owner}/${repo} -> ${tag} (target=${branch})`);
    console.log(`  2) 上传 Release APK 附件  : ${apkRelease.apkFilename} (${apkRelease.apkSizeBytes} B)`);
    console.log(`     预计直链               : ${apkRelease.appVersion.apk_url}`);
    console.log(`  3) 提交根目录清单         : ${owner}/${repo}@${branch}:/app-version.json`);
    return { dryRun: true, apkUrl: apkRelease.appVersion.apk_url, committed: false };
  }

  const token = process.env.GITEE_TOKEN;
  if (!token) {
    throw new Error('缺少 GITEE_TOKEN（请在 deploy/.env.local 或环境变量中配置）。');
  }

  const apiBase = `https://gitee.com/api/v5/repos/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}`;
  const tokenQuery = `access_token=${encodeURIComponent(token)}`;

  // 0. If target branch does not exist yet (empty release-only repo), seed branch with app-version.json first
  let committedManifest = false;
  const branchRes = await giteeFetchJson(`${apiBase}/branches/${encodeURIComponent(branch)}?${tokenQuery}`);
  if (!branchRes.res.ok) {
    console.log(`[Gitee] 检测到分支 ${branch} 尚未初始化（空仓库），先提交 app-version.json 建立初始分支...`);
    committedManifest = await upsertGiteeRootManifest({
      apiBase,
      token,
      tokenQuery,
      owner,
      repo,
      branch,
      tag,
      versionBytes: apkRelease.versionBytes,
    });
  }

  // 1. Get or create release for tag
  const releaseRes = await giteeFetchJson(`${apiBase}/releases/tags/${encodeURIComponent(tag)}?${tokenQuery}`);
  let release = releaseRes.res.ok ? releaseRes.json : null;

  if (!release || !release.id) {
    const createRes = await giteeFetchJson(`${apiBase}/releases`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json; charset=utf-8' },
      body: JSON.stringify({
        access_token: token,
        tag_name: tag,
        name: `SinoDrill Android ${tag}`,
        body: apkRelease.appVersion.changelog.map((line) => `- ${line}`).join('\n'),
        target_commitish: branch,
      }),
    });
    if (!createRes.res.ok || !createRes.json?.id) {
      throw new Error(`创建 Gitee Release 失败 (${createRes.res.status}): ${createRes.text}`);
    }
    release = createRes.json;
    console.log(`[Gitee] 已创建 Release ${tag} (id=${release.id})`);
  } else {
    console.log(`[Gitee] 复用已有 Release ${tag} (id=${release.id})`);
  }

  // 2. Check existing attachments, upload APK if needed, and capture browser_download_url
  const listRes = await giteeFetchJson(`${apiBase}/releases/${release.id}/attach_files?${tokenQuery}`);
  const existingFiles = Array.isArray(listRes.json) ? listRes.json : [];
  const dup = existingFiles.find((f) => f.name === apkRelease.apkFilename);
  let directApkUrl = apkRelease.appVersion.apk_url;

  if (dup && !force) {
    if (typeof dup.browser_download_url === 'string' && dup.browser_download_url.startsWith('https://')) {
      directApkUrl = dup.browser_download_url;
    }
    console.log(`[Gitee SKIP] Release 附件已存在: ${apkRelease.apkFilename}（如需覆盖请传 --force）`);
  } else {
    if (dup && force) {
      const delRes = await giteeFetchJson(
        `${apiBase}/releases/${release.id}/attach_files/${dup.id}?${tokenQuery}`,
        { method: 'DELETE' }
      );
      if (!delRes.res.ok) {
        throw new Error(`删除旧 Gitee Release 附件失败 (${delRes.res.status}): ${delRes.text}`);
      }
      console.log(`[Gitee] 已删除同名旧附件: ${apkRelease.apkFilename}`);
    }

    const form = new FormData();
    form.append('access_token', token);
    form.append(
      'file',
      new Blob([apkRelease.apkBytes], { type: 'application/vnd.android.package-archive' }),
      apkRelease.apkFilename
    );
    const uploadRes = await giteeFetchJson(`${apiBase}/releases/${release.id}/attach_files`, {
      method: 'POST',
      body: form,
    });
    if (!uploadRes.res.ok) {
      throw new Error(`上传 Gitee Release 附件失败 (${uploadRes.res.status}): ${uploadRes.text}`);
    }
    if (
      typeof uploadRes.json?.browser_download_url === 'string' &&
      uploadRes.json.browser_download_url.startsWith('https://')
    ) {
      directApkUrl = uploadRes.json.browser_download_url;
    }
    console.log(`[Gitee UPLOAD] ${apkRelease.apkFilename} -> ${directApkUrl}`);
  }

  const urlChanged = directApkUrl !== apkRelease.appVersion.apk_url;
  if (urlChanged) {
    apkRelease.appVersion.apk_url = directApkUrl;
    syncManifestBytes(apkRelease);
    await writeLocalAppVersionManifests(apkRelease);
    console.log(`[Gitee] 已按附件返回直链更新本地 app-version.json: ${directApkUrl}`);
  }

  // 3. Create or update root app-version.json (unless already seeded with identical URL)
  if (!committedManifest || urlChanged) {
    committedManifest = await upsertGiteeRootManifest({
      apiBase,
      token,
      tokenQuery,
      owner,
      repo,
      branch,
      tag,
      versionBytes: apkRelease.versionBytes,
    });
  }

  return { release, apkUrl: directApkUrl, committed: committedManifest };
}
