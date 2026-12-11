#!/usr/bin/env node
/**
 * SinoDrill Gitee Release + app-version.json Publisher (with optional EdgeOne CDN/R2 dual-link sync).
 *
 * Uses Gitee v5 OpenAPI to:
 * 1) Create or reuse release tag vX.Y.Z
 * 2) Upload signed APK attachment & capture direct download URL
 * 3) Commit/update root app-version.json with Gitee primary + EdgeOne CDN fallback + SHA-256/size_bytes
 * 4) Optionally sync fallback APK + app-version.json to Cloudflare R2 and purge EdgeOne CDN (--with-r2)
 */

import path from 'node:path';
import { pathToFileURL } from 'node:url';
import {
  REPO_ROOT,
  loadEnvFiles,
  logApkSummary,
  prepareApkRelease,
  publishGiteeRelease,
} from './release_shared.mjs';

function printUsage() {
  console.log(`
SinoDrill Gitee Publisher (Dual-Link Android Release)

Usage:
  node deploy/scripts/publish_gitee.mjs --apk <path> --version-code <int> --version-name <semver> [options]

Options:
  --apk <path>                    Local signed release .apk file path (required)
  --version-code <int>            Android VERSION_CODE (required)
  --version-name <semver>         Android VERSION_NAME, e.g. 1.0.0 (required)
  --min-supported-code <int>      Min supported VERSION_CODE (default: same as --version-code)
  --changelog <text>              Semicolon-separated release notes (optional)
  --force-update-message <text>   Optional force-update banner text in app-version.json
  --apk-filename <name>           Uploaded APK filename (default: sinodrill-v<version-name>.apk)
  --gitee-repo <owner/repo>       Gitee repo slug (default: GITEE_OWNER/GITEE_REPO or MTeaCase/SinoDrill)
  --gitee-branch <branch>         Target branch for root app-version.json (default: GITEE_BRANCH or main)
  --gitee-tag <tag>               Release tag name (default: v<version-name>)
  --manifest-out <path>           Local Gitee-root app-version.json output path (default: ./app-version.json)
  --with-r2                       Also upload fallback APK & app-version.json to Cloudflare R2
  --prefix <key_prefix>           Optional R2 key prefix when --with-r2 is enabled
  --purge                         Purge EdgeOne CDN manifest URLs when --with-r2 is enabled
  --force                         Overwrite existing Gitee attachment / R2 object
  --dry-run                       Validate APK, compute SHA-256 & preview plan without calling Gitee/R2
  --help                          Show this help message
`);
}

function parseArgs(argv) {
  const opts = {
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
    manifestOut: path.join(REPO_ROOT, 'app-version.json'),
    withR2: false,
    prefix: '',
    purge: false,
    force: false,
    dryRun: false,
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
      case '--manifest-out':
        opts.manifestOut = path.resolve(next());
        break;
      case '--with-r2':
        opts.withR2 = true;
        break;
      case '--prefix':
        opts.prefix = next().replace(/^\/+|\/+$/g, '');
        break;
      case '--purge':
        opts.purge = true;
        break;
      case '--force':
        opts.force = true;
        break;
      case '--dry-run':
        opts.dryRun = true;
        break;
      case '--help':
      case '-h':
        opts.help = true;
        break;
      default:
        throw new Error(`未知参数: ${arg}`);
    }
  }

  return opts;
}

async function main() {
  const opts = parseArgs(process.argv.slice(2));
  if (opts.help) {
    printUsage();
    return;
  }

  await loadEnvFiles();

  const apkRelease = await prepareApkRelease(opts);
  logApkSummary(apkRelease, opts.dryRun);

  await publishGiteeRelease(apkRelease, { force: opts.force, dryRun: opts.dryRun });

  if (opts.withR2) {
    const { uploadApkReleaseToR2 } = await import('./publish_r2.mjs');
    await uploadApkReleaseToR2(apkRelease, {
      dryRun: opts.dryRun,
      force: opts.force,
      purge: opts.purge,
    });
  } else if (opts.dryRun) {
    console.log('\n[DRY-RUN] 未传 --with-r2，跳过 R2 备链上传计划（如需双链一键发布可追加 --with-r2 --purge）。');
  }
}

const isDirectMain =
  process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href;
if (isDirectMain) {
  main().catch((err) => {
    console.error(`\n[ERROR] ${err.message}`);
    process.exitCode = 1;
  });
}
