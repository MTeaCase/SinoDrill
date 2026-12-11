#!/usr/bin/env node
/**
 * SinoDrill Cloudflare R2 Idempotent Publisher & Optional EdgeOne Cache Purger.
 *
 * Strictly reads from public/packs/ and local build artifacts without mutating
 * any source data under public/, web/, android/, or pipeline/.
 */

import fs from 'node:fs/promises';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import {
  DEPLOY_DIR,
  REPO_ROOT,
  hashBuffer,
  joinObjectKey,
  loadEnvFiles,
  logApkSummary,
  prepareApkRelease,
  publishGiteeRelease,
} from './release_shared.mjs';

const PUBLIC_PACKS_DIR = path.join(REPO_ROOT, 'public', 'packs');

const CACHE_IMMUTABLE = 'public, max-age=31536000, immutable';
const CACHE_SHORT = 'public, max-age=300, stale-while-revalidate=60';

const EXTENSION_CONTENT_TYPES = new Map([
  ['.json', 'application/json; charset=utf-8'],
  ['.apk', 'application/vnd.android.package-archive'],
  ['.opus', 'audio/opus'],
  ['.mp3', 'audio/mpeg'],
  ['.zip', 'application/zip'],
]);

function printUsage() {
  console.log(`
SinoDrill R2 Publisher

Usage:
  node deploy/scripts/publish_r2.mjs [options]

Options:
  --scope <packs|apk|audio|all>   Upload target scope (default: packs)
  --pack <pack_id>                Upload only one pack directory + registry.json
  --apk <path>                    Local release .apk file path (for --scope apk|all)
  --version-code <int>            Android VERSION_CODE (required with --apk)
  --version-name <semver>         Android VERSION_NAME, e.g. 1.0.0 (required with --apk)
  --min-supported-code <int>      Min supported VERSION_CODE (default: same as --version-code)
  --changelog <text>              Semicolon-separated release notes (optional)
  --force-update-message <text>   Optional force-update banner text in app-version.json
  --apk-filename <name>           Target APK filename (default: sinodrill-v<version-name>.apk)
  --gitee-repo <owner/repo>       Gitee repo slug for primary link (default: GITEE_OWNER/GITEE_REPO or MTeaCase/SinoDrill)
  --gitee-branch <branch>         Gitee target branch for app-version.json (default: GITEE_BRANCH or main)
  --gitee-tag <tag>               Gitee release tag (default: v<version-name>)
  --gitee-manifest-out <path>     Local Gitee-root app-version.json path (default: ./app-version.json)
  --publish-gitee                 Also create Gitee Release, upload APK asset, and update root app-version.json via Gitee API
  --audio-dir <path>              Local audio pack directory (default: deploy/artifacts/audio)
  --prefix <key_prefix>           Optional R2 key prefix (default: none)
  --registry-base-url <https_url> Optional base_url injected into R2 copy of registry.json
  --dry-run                       Verify files & print plan without writing files or calling R2/Gitee
  --force                         Overwrite even if remote ETag/asset matches local file
  --purge                         Purge mutable URLs on EdgeOne CDN after upload
  --help                          Show this help message
`);
}

function parseArgs(argv) {
  const opts = {
    scope: 'packs',
    pack: null,
    apk: null,
    versionCode: null,
    versionName: null,
    minSupportedCode: null,
    changelog: [],
    forceUpdateMessage: null,
    apkFilename: null,
    giteeRepo: null,
    giteeBranch: null,
    giteeTag: null,
    giteeManifestOut: path.join(REPO_ROOT, 'app-version.json'),
    publishGitee: false,
    audioDir: path.join(DEPLOY_DIR, 'artifacts', 'audio'),
    prefix: '',
    registryBaseUrl: null,
    dryRun: false,
    force: false,
    purge: false,
    help: false,
  };

  for (let i = 0; i < argv.length; i += 1) {
    const arg = argv[i];
    const next = () => {
      if (i + 1 >= argv.length) {
        throw new Error(`参数 ${arg} 缺少取值`);
      }
      i += 1;
      return argv[i];
    };

    switch (arg) {
      case '--scope':
        opts.scope = next();
        break;
      case '--pack':
        opts.pack = next();
        break;
      case '--apk':
        opts.apk = path.resolve(next());
        break;
      case '--version-code':
        opts.versionCode = Number.parseInt(next(), 10);
        break;
      case '--version-name':
        opts.versionName = next();
        break;
      case '--min-supported-code':
        opts.minSupportedCode = Number.parseInt(next(), 10);
        break;
      case '--changelog':
        opts.changelog = next()
          .split(';')
          .map((s) => s.trim())
          .filter(Boolean);
        break;
      case '--force-update-message':
        opts.forceUpdateMessage = next();
        break;
      case '--apk-filename':
        opts.apkFilename = path.posix.basename(next());
        break;
      case '--gitee-repo':
        opts.giteeRepo = next().replace(/^\/+|\/+$/g, '');
        break;
      case '--gitee-branch':
        opts.giteeBranch = next();
        break;
      case '--gitee-tag':
        opts.giteeTag = next();
        break;
      case '--gitee-manifest-out':
        opts.giteeManifestOut = path.resolve(next());
        break;
      case '--publish-gitee':
        opts.publishGitee = true;
        break;
      case '--audio-dir':
        opts.audioDir = path.resolve(next());
        break;
      case '--prefix':
        opts.prefix = next().replace(/^\/+|\/+$/g, '');
        break;
      case '--registry-base-url':
        opts.registryBaseUrl = next().replace(/\/+$/, '');
        break;
      case '--dry-run':
        opts.dryRun = true;
        break;
      case '--force':
        opts.force = true;
        break;
      case '--purge':
        opts.purge = true;
        break;
      case '--help':
      case '-h':
        opts.help = true;
        break;
      default:
        throw new Error(`未知参数: ${arg}`);
    }
  }

  if (!['packs', 'apk', 'audio', 'all'].includes(opts.scope)) {
    throw new Error(`无效 --scope: ${opts.scope}，可选 packs | apk | audio | all`);
  }
  return opts;
}

async function pathExists(targetPath) {
  try {
    await fs.access(targetPath);
    return true;
  } catch {
    return false;
  }
}

function buildApkUploadTasks(apkRelease) {
  return [
    {
      key: apkRelease.apkKey,
      body: apkRelease.apkBytes,
      sha256: apkRelease.apkSha256,
      md5: apkRelease.apkMd5,
      sourceLabel: path.relative(REPO_ROOT, apkRelease.apkPath),
    },
    {
      key: joinObjectKey(
        apkRelease.apkKey.includes('/releases/android/')
          ? apkRelease.apkKey.split('/releases/android/')[0]
          : '',
        'releases/android/app-version.json'
      ),
      body: apkRelease.versionBytes,
      sha256: hashBuffer(apkRelease.versionBytes, 'sha256'),
      md5: hashBuffer(apkRelease.versionBytes, 'md5'),
      sourceLabel: 'app-version.json (dual-link generated)',
    },
  ];
}

async function collectApkTasks(opts) {
  if (!opts.apk) {
    if (opts.scope === 'apk') {
      throw new Error('--scope apk 需要传入 --apk <apk文件路径>');
    }
    return { tasks: [], apkRelease: null };
  }

  const apkRelease = await prepareApkRelease(opts);
  return {
    apkRelease,
    tasks: buildApkUploadTasks(apkRelease),
  };
}

async function walkFiles(dirPath) {
  const results = [];
  const entries = await fs.readdir(dirPath, { withFileTypes: true });
  entries.sort((a, b) => a.name.localeCompare(b.name));
  for (const entry of entries) {
    const fullPath = path.join(dirPath, entry.name);
    if (entry.isDirectory()) {
      results.push(...(await walkFiles(fullPath)));
    } else if (entry.isFile()) {
      results.push(fullPath);
    }
  }
  return results;
}

function resolveMetadataForKey(objectKey) {
  const baseName = path.posix.basename(objectKey);
  const ext = path.posix.extname(objectKey).toLowerCase();
  const contentType = EXTENSION_CONTENT_TYPES.get(ext) || 'application/octet-stream';

  const isMutableManifest = baseName === 'registry.json' || baseName === 'app-version.json';
  const cacheControl = isMutableManifest ? CACHE_SHORT : CACHE_IMMUTABLE;

  return { contentType, cacheControl, isMutableManifest };
}

/**
 * Verify public/packs/ integrity before uploading any bytes to R2.
 */
async function collectPackTasks(opts) {
  const registryPath = path.join(PUBLIC_PACKS_DIR, 'registry.json');
  const registryRaw = await fs.readFile(registryPath);
  const registry = JSON.parse(registryRaw.toString('utf8'));

  if (!Array.isArray(registry.packs) || registry.packs.length === 0) {
    throw new Error('public/packs/registry.json 缺少 packs 列表');
  }

  const targetPacks = opts.pack
    ? registry.packs.filter((p) => p.pack_id === opts.pack)
    : registry.packs;

  if (targetPacks.length === 0) {
    throw new Error(`未在 registry.json 中找到 pack_id=${opts.pack}`);
  }

  const tasks = [];
  for (const pack of targetPacks) {
    const manifestRel = pack.manifest_url.replace(/^\/+/, '');
    const manifestAbs = path.join(PUBLIC_PACKS_DIR, manifestRel);
    const manifestBytes = await fs.readFile(manifestAbs);
    const actualManifestSha = hashBuffer(manifestBytes, 'sha256');
    if (actualManifestSha !== pack.manifest_sha256.toLowerCase()) {
      throw new Error(
        `校验失败: ${manifestRel} SHA-256 不匹配 (registry=${pack.manifest_sha256}, actual=${actualManifestSha})`
      );
    }

    const manifest = JSON.parse(manifestBytes.toString('utf8'));
    const packDirRel = path.posix.dirname(manifestRel);
    tasks.push({
      key: joinObjectKey(opts.prefix, `packs/${manifestRel}`),
      body: manifestBytes,
      sha256: actualManifestSha,
      md5: hashBuffer(manifestBytes, 'md5'),
      sourceLabel: `public/packs/${manifestRel}`,
    });

    for (const shard of manifest.shards || []) {
      const shardRel = `${packDirRel}/${shard.file}`;
      const shardAbs = path.join(PUBLIC_PACKS_DIR, shardRel);
      const shardBytes = await fs.readFile(shardAbs);
      const actualShardSha = hashBuffer(shardBytes, 'sha256');
      if (actualShardSha !== shard.sha256.toLowerCase()) {
        throw new Error(
          `校验失败: ${shardRel} SHA-256 不匹配 (manifest=${shard.sha256}, actual=${actualShardSha})`
        );
      }
      tasks.push({
        key: joinObjectKey(opts.prefix, `packs/${shardRel}`),
        body: shardBytes,
        sha256: actualShardSha,
        md5: hashBuffer(shardBytes, 'md5'),
        sourceLabel: `public/packs/${shardRel}`,
      });
    }
  }

  let registryUploadBytes = registryRaw;
  if (opts.registryBaseUrl) {
    const cloned = { ...registry, base_url: opts.registryBaseUrl };
    registryUploadBytes = Buffer.from(`${JSON.stringify(cloned, null, 2)}\n`, 'utf8');
  }

  tasks.push({
    key: joinObjectKey(opts.prefix, 'packs/registry.json'),
    body: registryUploadBytes,
    sha256: hashBuffer(registryUploadBytes, 'sha256'),
    md5: hashBuffer(registryUploadBytes, 'md5'),
    sourceLabel: opts.registryBaseUrl
      ? `public/packs/registry.json (injected base_url=${opts.registryBaseUrl})`
      : 'public/packs/registry.json',
  });

  return tasks;
}

async function collectAudioTasks(opts) {
  const exists = await pathExists(opts.audioDir);
  if (!exists) {
    if (opts.scope === 'audio') {
      throw new Error(`未找到音频目录: ${opts.audioDir}`);
    }
    return [];
  }

  const files = await walkFiles(opts.audioDir);
  const tasks = [];
  for (const fileAbs of files) {
    const ext = path.extname(fileAbs).toLowerCase();
    if (!['.opus', '.mp3', '.json', '.zip'].includes(ext)) continue;
    const rel = path.relative(opts.audioDir, fileAbs).replace(/\\/g, '/');
    const body = await fs.readFile(fileAbs);
    tasks.push({
      key: joinObjectKey(opts.prefix, `audio/${rel}`),
      body,
      sha256: hashBuffer(body, 'sha256'),
      md5: hashBuffer(body, 'md5'),
      sourceLabel: path.relative(REPO_ROOT, fileAbs),
    });
  }
  return tasks;
}

async function createR2Client() {
  let S3Client;
  let HeadObjectCommand;
  let PutObjectCommand;
  try {
    ({ S3Client, HeadObjectCommand, PutObjectCommand } = await import('@aws-sdk/client-s3'));
  } catch (err) {
    throw new Error(
      `未安装 @aws-sdk/client-s3，请先运行: cd deploy && npm install\n原始错误: ${err.message}`
    );
  }

  const endpoint =
    process.env.R2_ENDPOINT ||
    (process.env.R2_ACCOUNT_ID
      ? `https://${process.env.R2_ACCOUNT_ID}.r2.cloudflarestorage.com`
      : '');
  const bucket = process.env.R2_BUCKET;
  const accessKeyId = process.env.R2_ACCESS_KEY_ID;
  const secretAccessKey = process.env.R2_SECRET_ACCESS_KEY;

  if (!endpoint || !bucket || !accessKeyId || !secretAccessKey) {
    throw new Error(
      '缺少 R2 环境变量（R2_ENDPOINT/R2_ACCOUNT_ID, R2_BUCKET, R2_ACCESS_KEY_ID, R2_SECRET_ACCESS_KEY）。请在 deploy/.env.local 中配置。'
    );
  }

  const client = new S3Client({
    region: 'auto',
    endpoint,
    forcePathStyle: true,
    credentials: { accessKeyId, secretAccessKey },
  });

  return { client, bucket, HeadObjectCommand, PutObjectCommand };
}

function cleanETag(etag) {
  return (etag || '').replace(/^"+|"+$/g, '').toLowerCase();
}

async function shouldSkipUpload(r2, task, meta, force) {
  if (force) return false;
  try {
    const head = await r2.client.send(
      new r2.HeadObjectCommand({ Bucket: r2.bucket, Key: task.key })
    );
    const remoteETag = cleanETag(head.ETag);
    const remoteSha = (head.Metadata?.sha256 || '').toLowerCase();
    const sameContent =
      (remoteSha && remoteSha === task.sha256) ||
      (!remoteETag.includes('-') && remoteETag === task.md5);
    const sameHeaders =
      head.CacheControl === meta.cacheControl && head.ContentType === meta.contentType;
    return sameContent && sameHeaders;
  } catch (err) {
    const status = err?.$metadata?.httpStatusCode;
    if (status === 404 || err?.name === 'NotFound') {
      return false;
    }
    throw err;
  }
}

/**
 * Call Tencent Cloud EdgeOne PurgeUrlsCache (TC3-HMAC-SHA256) when configured.
 */
async function purgeEdgeOneUrls(urls) {
  if (urls.length === 0) return;

  const secretId = process.env.EDGEONE_API_SECRET_ID;
  const secretKey = process.env.EDGEONE_API_SECRET_KEY;
  const zoneId = process.env.EDGEONE_ZONE_ID;

  if (!secretId || !secretKey || !zoneId) {
    console.log('\n[EdgeOne Purge] 未配置 EDGEONE_ZONE_ID / EDGEONE_API_SECRET_ID / EDGEONE_API_SECRET_KEY，跳过自动刷新。');
    console.log('如有需要，请在 EdgeOne 控制台手动刷新以下可变清单 URL：');
    for (const url of urls) console.log(`  - ${url}`);
    return;
  }

  const host = 'teo.tencentcloudapi.com';
  const service = 'teo';
  const action = 'CreatePurgeTask';
  const version = '2022-09-01';
  const timestamp = Math.floor(Date.now() / 1000);
  const date = new Date(timestamp * 1000).toISOString().slice(0, 10);

  const payload = JSON.stringify({
    ZoneId: zoneId,
    Type: 'purge_url',
    Targets: urls,
  });

  const hashedPayload = crypto.createHash('sha256').update(payload).digest('hex');
  const canonicalHeaders = `content-type:application/json; charset=utf-8\nhost:${host}\nx-tc-action:${action.toLowerCase()}\n`;
  const signedHeaders = 'content-type;host;x-tc-action';
  const canonicalRequest = [
    'POST',
    '/',
    '',
    canonicalHeaders,
    signedHeaders,
    hashedPayload,
  ].join('\n');

  const credentialScope = `${date}/${service}/tc3_request`;
  const stringToSign = [
    'TC3-HMAC-SHA256',
    String(timestamp),
    credentialScope,
    crypto.createHash('sha256').update(canonicalRequest).digest('hex'),
  ].join('\n');

  const hmac = (key, msg) => crypto.createHmac('sha256', key).update(msg).digest();
  const kDate = hmac(`TC3${secretKey}`, date);
  const kService = hmac(kDate, service);
  const kSigning = hmac(kService, 'tc3_request');
  const signature = crypto.createHmac('sha256', kSigning).update(stringToSign).digest('hex');

  const authorization =
    `TC3-HMAC-SHA256 Credential=${secretId}/${credentialScope}, SignedHeaders=${signedHeaders}, Signature=${signature}`;

  const res = await fetch(`https://${host}`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json; charset=utf-8',
      Host: host,
      'X-TC-Action': action,
      'X-TC-Version': version,
      'X-TC-Timestamp': String(timestamp),
      Authorization: authorization,
    },
    body: payload,
  });

  const data = await res.json();
  if (!res.ok || data?.Response?.Error) {
    throw new Error(`EdgeOne 缓存刷新失败: ${JSON.stringify(data)}`);
  }
  console.log(`\n[EdgeOne Purge] 已提交刷新任务 JobId=${data.Response?.JobId || 'unknown'}:`);
  for (const url of urls) console.log(`  - ${url}`);
}

async function uploadTasksToR2(tasks, { dryRun = false, force = false, purge = false } = {}) {
  const totalBytes = tasks.reduce((acc, t) => acc + t.body.length, 0);
  console.log(
    `[SinoDrill R2] 校验通过: ${tasks.length} 个文件，总计 ${(totalBytes / 1024 / 1024).toFixed(2)} MiB`
  );

  if (dryRun) {
    for (const task of tasks) {
      const meta = resolveMetadataForKey(task.key);
      console.log(
        `[DRY-RUN] ${task.key} (${task.body.length} B) | ${meta.contentType} | ${meta.cacheControl}`
      );
    }
    return { uploaded: 0, skipped: 0 };
  }

  const r2 = await createR2Client();
  let uploaded = 0;
  let skipped = 0;
  const mutableUploadedKeys = [];

  for (const task of tasks) {
    const meta = resolveMetadataForKey(task.key);
    const skip = await shouldSkipUpload(r2, task, meta, force);
    if (skip) {
      skipped += 1;
      console.log(`[SKIP] ${task.key}`);
      continue;
    }

    await r2.client.send(
      new r2.PutObjectCommand({
        Bucket: r2.bucket,
        Key: task.key,
        Body: task.body,
        ContentType: meta.contentType,
        CacheControl: meta.cacheControl,
        Metadata: {
          sha256: task.sha256,
        },
      })
    );
    uploaded += 1;
    if (meta.isMutableManifest) {
      mutableUploadedKeys.push(task.key);
    }
    console.log(`[UPLOAD] ${task.key} (${task.body.length} B)`);
  }

  console.log(`\n[R2 完成] 上传 ${uploaded} 个，跳过未变更 ${skipped} 个。`);

  if (purge && mutableUploadedKeys.length > 0) {
    const cdnBase = (process.env.CDN_BASE_URL || '').replace(/\/+$/, '');
    const pagesBase = (process.env.EDGEONE_PURGE_BASE_URL || '').replace(/\/+$/, '');
    const purgeTargets = new Set();
    for (const key of mutableUploadedKeys) {
      if (cdnBase) purgeTargets.add(`${cdnBase}/${key}`);
      if (pagesBase && key.endsWith('registry.json')) {
        purgeTargets.add(`${pagesBase}/packs/registry.json`);
      }
      if (pagesBase && key.endsWith('app-version.json')) {
        purgeTargets.add(`${pagesBase}/app-version.json`);
      }
    }
    await purgeEdgeOneUrls([...purgeTargets]);
  }

  return { uploaded, skipped };
}

/**
 * Upload an already-prepared Android APK release + app-version.json to Cloudflare R2 fallback.
 */
export async function uploadApkReleaseToR2(apkRelease, options = {}) {
  const tasks = buildApkUploadTasks(apkRelease);
  return uploadTasksToR2(tasks, options);
}

async function main() {
  const opts = parseArgs(process.argv.slice(2));
  if (opts.help) {
    printUsage();
    return;
  }

  await loadEnvFiles();

  const tasks = [];
  let apkRelease = null;
  if (opts.scope === 'packs' || opts.scope === 'all') {
    tasks.push(...(await collectPackTasks(opts)));
  }
  if (opts.scope === 'apk' || opts.scope === 'all') {
    const res = await collectApkTasks(opts);
    apkRelease = res.apkRelease;
    tasks.push(...res.tasks);
  }
  if (opts.scope === 'audio' || opts.scope === 'all') {
    tasks.push(...(await collectAudioTasks(opts)));
  }

  if (tasks.length === 0) {
    console.log('未发现待上传资产，退出。');
    return;
  }

  logApkSummary(apkRelease, opts.dryRun);

  if (opts.publishGitee && apkRelease) {
    await publishGiteeRelease(apkRelease, { force: opts.force, dryRun: opts.dryRun });
    if (!opts.dryRun) {
      const refreshedManifestTask = buildApkUploadTasks(apkRelease)[1];
      const idx = tasks.findIndex((t) => t.key === refreshedManifestTask.key);
      if (idx >= 0) {
        tasks[idx] = refreshedManifestTask;
      }
    }
  } else if (apkRelease && !opts.dryRun) {
    console.log('\n[下一步 Gitee 主链发版提示]');
    console.log(`  执行一键 Gitee 发版: .\\deploy\\scripts\\publish_gitee.ps1 --apk "${apkRelease.apkPath}" --version-code ${apkRelease.appVersion.latest_version_code} --version-name ${apkRelease.appVersion.latest_version_name}`);
    console.log(`  或手动上传 ${apkRelease.apkFilename} 到 Gitee Release (${apkRelease.gitee.tag}) 并提交 ${path.relative(REPO_ROOT, apkRelease.giteeManifestPath)} 到 ${apkRelease.gitee.branch} 分支根目录`);
  }

  await uploadTasksToR2(tasks, {
    dryRun: opts.dryRun,
    force: opts.force,
    purge: opts.purge,
  });
}

const isDirectMain =
  process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href;
if (isDirectMain) {
  main().catch((err) => {
    console.error(`\n[ERROR] ${err.message}`);
    process.exitCode = 1;
  });
}
