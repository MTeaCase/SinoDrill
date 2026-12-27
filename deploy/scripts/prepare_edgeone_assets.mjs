#!/usr/bin/env node
/**
 * Prepares lightweight static output for EdgeOne Pages (resource packs + app-version + health),
 * leaving frontend Web/PWA hosting to GitHub Pages.
 */

import fs from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const DEPLOY_DIR = path.resolve(__dirname, '..');
const REPO_ROOT = path.resolve(DEPLOY_DIR, '..');
const OUT_DIR = path.join(DEPLOY_DIR, '.edgeone-dist');

async function copyDir(src, dest) {
  await fs.mkdir(dest, { recursive: true });
  const entries = await fs.readdir(src, { withFileTypes: true });
  for (const entry of entries) {
    const srcPath = path.join(src, entry.name);
    const destPath = path.join(dest, entry.name);
    if (entry.isDirectory()) {
      await copyDir(srcPath, destPath);
    } else if (entry.isFile()) {
      await fs.copyFile(srcPath, destPath);
    }
  }
}

async function main() {
  await fs.rm(OUT_DIR, { recursive: true, force: true });
  await fs.mkdir(OUT_DIR, { recursive: true });

  await copyDir(path.join(REPO_ROOT, 'public', 'packs'), path.join(OUT_DIR, 'packs'));
  await copyDir(path.join(REPO_ROOT, 'public', 'schema'), path.join(OUT_DIR, 'schema'));

  const appVersionPath = path.join(REPO_ROOT, 'app-version.json');
  try {
    await fs.access(appVersionPath);
    await fs.copyFile(appVersionPath, path.join(OUT_DIR, 'app-version.json'));
    console.log(`[EdgeOne Assets] Copied ${path.relative(REPO_ROOT, appVersionPath)}`);
  } catch {
    console.warn(`[EdgeOne Assets] Optional ${path.relative(REPO_ROOT, appVersionPath)} not found; skipping.`);
  }

  const health = {
    service: 'sinodrill-edge-api-and-packs',
    frontend_host: 'github-pages',
    endpoints: {
      packs_registry: '/packs/registry.json',
      app_version: '/app-version.json',
      sync_push: '/api/sync/push',
      sync_pull: '/api/sync/pull',
    },
  };
  await fs.writeFile(
    path.join(OUT_DIR, 'health.json'),
    `${JSON.stringify(health, null, 2)}\n`,
    'utf8'
  );

  const indexHtml = `<!doctype html>
<html lang="zh-CN">
  <head>
    <meta charset="utf-8" />
    <title>SinoDrill Edge Packs &amp; Sync Service</title>
  </head>
  <body>
    <main>
      <h1>SinoDrill 资源包与云同步节点</h1>
      <p>前端站点托管于 GitHub Pages，本节点仅提供教材包分发与云同步接口。</p>
      <ul>
        <li><a href="/packs/registry.json">/packs/registry.json</a></li>
        <li><a href="/health.json">/health.json</a></li>
      </ul>
    </main>
  </body>
</html>
`;
  await fs.writeFile(path.join(OUT_DIR, 'index.html'), indexHtml, 'utf8');

  console.log(`[EdgeOne Assets] Prepared resource-only output at ${path.relative(REPO_ROOT, OUT_DIR)}`);
}

main().catch((err) => {
  console.error(err);
  process.exitCode = 1;
});
