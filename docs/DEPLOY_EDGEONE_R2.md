# SinoDrill 无服务器边缘分发与云同步上线手册（GitHub Pages 前端 + EdgeOne 资源包与云同步 + Cloudflare R2）

本文档面向 SinoDrill 运维与双端（Web / Android）开发者，明确采用 **“GitHub Pages 托管前端，EdgeOne 只负责资源包分发与云同步，Cloudflare R2 托管大文件”** 的零服务器、零数据库架构。

---

## 1. 整体架构与平台职责划分

| 平台 | 负责内容 | 不负责内容 |
| :--- | :--- | :--- |
| **GitHub Pages** | **前端 Web / PWA 应用**（构建 `web/`：`index.html`、React/Vite JS/CSS、`sw.js` 离线缓存与内置核心包） | 不跑任何动态 API、不承担大 APK/音频带宽 |
| **Tencent EdgeOne Pages + KV** | **① 资源包与更新清单分发**：`/packs/registry.json`、11 册统编教材包（`/packs/textbook-*`）、`/app-version.json`<br>**② 二期极简云同步 API**：`POST /api/sync/push`、`GET /api/sync/pull` + EdgeOne KV（免费 1 GB） | **不构建也不托管 `web/` 前端页面**（仅输出资源包与 `health.json` 状态页） |
| **Cloudflare R2 + EdgeOne CDN 回源** | **大文件对象存储与加速**：Android Release `.apk`、二期离线神经 TTS 语音包（`.opus`/`.mp3`）、`packs/` 镜像以及云同步大对象回落（> 928 KiB 时） | 不直接向终端暴露裸源站，统一走 EdgeOne CDN 加速域名 |

### 仓库文件分布

```text
d:\SinoDrill\
├── edgeone.json                         # EdgeOne Pages 根目录配置（仅打包资源包，不构建 web/）
├── edge-functions/                      # EdgeOne Pages / Makers Edge Functions 自动路由目录
│   ├── _lib/sync_shared.js              # Sync Key 哈希、backup_v1 校验、KV + R2 SigV4 适配（不暴露路由）
│   └── api/sync/
│       ├── push.js                      # POST /api/sync/push
│       └── pull.js                      # GET / HEAD /api/sync/pull (支持 If-None-Match -> 304)
├── deploy/
│   ├── .env.example                     # 环境变量模板（真实凭证放 .env.local，禁止入库）
│   ├── .gitignore
│   ├── github-pages.example.yml         # GitHub Actions 部署 web/ 到 GitHub Pages 参考模板
│   ├── package.json                     # 脚本依赖 (@aws-sdk/client-s3)
│   ├── edgeone.json                     # deploy 目录参考副本（与根目录 edgeone.json 一致）
│   ├── app-version.example.json         # Android 静态检查更新清单示例
│   ├── app-version.schema.json          # app-version.json 的 Draft 2020-12 Schema
│   ├── r2/cors-policy.json              # Cloudflare R2 Bucket CORS 规则（含 GitHub Pages Origin）
│   └── scripts/
│       ├── prepare_edgeone_assets.mjs   # EdgeOne 构建脚本：仅拷贝 public/packs 与 schema 到 .edgeone-dist
│       ├── release_shared.mjs           # APK 校验、双链 app-version.json 构造与 Gitee v5 API 公共库
│       ├── publish_r2.mjs               # R2 幂等发布 + SHA-256 校验 + EdgeOne 缓存刷新脚本
│       ├── publish_r2.ps1               # Windows PowerShell R2 发布包装脚本
│       ├── publish_gitee.mjs            # Gitee Release 附件 + 根目录 app-version.json 自动发版（支持 --with-r2）
│       ├── publish_gitee.ps1            # Windows PowerShell Gitee/双链一键发版包装脚本
│       └── test_sync_functions.mjs      # Sync 边缘函数本地单测脚本
└── docs/DEPLOY_EDGEONE_R2.md            # 本手册
```

> **目录路由说明**：EdgeOne Pages / Makers 的 Edge Functions 默认扫描根目录 `edge-functions/`（内部共享模块放在带下划线前缀的 `edge-functions/_lib/` 中，不会暴露公开路由），路由自动映射为 `/api/sync/push` 与 `/api/sync/pull`。

---

## 2. 分层缓存与跨域（CORS）规范

由于 **Web 前端在 GitHub Pages 域名**，而 **资源包与云同步 API 在 EdgeOne / CDN 域名**，两者属于**跨域请求**，必须严格配置 CORS（已写入 [edgeone.json](file:///d:/SinoDrill/edgeone.json)、[cors-policy.json](file:///d:/SinoDrill/deploy/r2/cors-policy.json) 与 [sync_shared.js](file:///d:/SinoDrill/edge-functions/_lib/sync_shared.js)）：

| 资产 / 接口路径 | 托管节点 | `Cache-Control` | CORS 策略 |
| :--- | :--- | :--- | :--- |
| GitHub Pages 前端页面 & `sw.js` | GitHub Pages | GitHub Pages 默认缓存 | 同源 |
| `/packs/registry.json`、`/app-version.json` | EdgeOne Pages / R2+CDN | `public, max-age=300, stale-while-revalidate=60` | `Allow-Origin: *` (`GET, HEAD, OPTIONS`) |
| `/packs/<pack_id>/*.json`（`manifest.json` 及分片） | EdgeOne Pages / R2+CDN | `public, max-age=31536000, immutable` | `Allow-Origin: *` (`GET, HEAD, OPTIONS`) |
| `releases/android/sinodrill-v<ver>.apk` | Cloudflare R2 + EdgeOne CDN（备链） | `public, max-age=31536000, immutable` | `GET, HEAD` |
| `audio/<pack_id>/*.opus`, `*.mp3` | Cloudflare R2 + EdgeOne CDN | `public, max-age=31536000, immutable` | `Allow-Origin: *`（允许 GitHub Pages 域名） |
| `/api/sync/*` | EdgeOne Pages Functions | `no-store, no-cache, max-age=0` | `Allow-Origin` 校验 `SYNC_ALLOWED_ORIGINS`（填 GitHub Pages 域名） |

---

## 3. 上线步骤 A：GitHub Pages 部署前端 (`web/`)

1. 参考 [github-pages.example.yml](file:///d:/SinoDrill/deploy/github-pages.example.yml)，将其复制到 `.github/workflows/deploy-pages.yml`。
2. 在 GitHub 仓库 **Settings → Pages** 中将 Source 设为 **GitHub Actions**。
3. 在仓库 **Settings → Secrets and variables → Actions → Variables** 中配置前端对接变量（见第 7 节）：
   - `PACK_BASE_URL`：指向 EdgeOne 资源包地址（如 `https://edge.sinodrill.example.com/packs`）
   - `SYNC_API_BASE_URL`：指向 EdgeOne 域名（如 `https://edge.sinodrill.example.com`）
4. **子路径提醒**：如果 GitHub Pages 未绑定自定义域名、而是使用 `https://<user>.github.io/SinoDrill/` 二级路径，需确保 `web/vite.config.ts` 的 `base` 与该路径匹配（使用自定义域名如 `https://app.sinodrill.example.com` 则保持默认 `/` 即可，最省心）。

---

## 4. 上线步骤 B：EdgeOne Pages 仅部署资源包与云同步

1. 登录 **腾讯云 EdgeOne 控制台** → **Pages** → **创建项目** → **关联 GitHub 仓库**（选择 `SinoDrill`）。
2. 核对构建设置（根目录 [edgeone.json](file:///d:/SinoDrill/edgeone.json) 已声明，EdgeOne **不会构建 `web/`**，构建耗时仅几秒）：
   - **构建命令（Build Command）**：
     ```bash
     node deploy/scripts/prepare_edgeone_assets.mjs
     ```
   - **输出目录（Output Directory）**：`deploy/.edgeone-dist`
   - **Node.js 版本**：`20.x` 或 `22.x`
3. 绑定自定义域名（建议如 `https://edge.sinodrill.example.com`）后，验证以下端点：
   - `https://edge.sinodrill.example.com/health.json`（确认服务标识与端点列表）
   - `https://edge.sinodrill.example.com/packs/registry.json`（确认包含 12 个包且响应头有 `Access-Control-Allow-Origin: *` 和 `max-age=300`）
   - `https://edge.sinodrill.example.com/packs/textbook-g7a-v1/manifest.json`（确认 `max-age=31536000, immutable`）

---

## 5. 上线步骤 C：Cloudflare R2 建桶 + EdgeOne CDN 加速回源（APK / 语音包 / 镜像）

> Cloudflare R2 每月提供 **10 GB 免费存储、100 万次 A 类写操作、1000 万次 B 类读操作且零出站流量费**。

### 5.1 创建 R2 存储桶与 CORS
1. 登录 Cloudflare Dashboard → **R2 Object Storage** → **Create bucket**（如 `sinodrill-assets`，区域选 `APAC`）。
2. 进入 Bucket **Settings → CORS Policy**，粘贴 [cors-policy.json](file:///d:/SinoDrill/deploy/r2/cors-policy.json)，将其中的 `https://your-github-username.github.io` 替换为你的实际 GitHub Pages Origin（若绑定了前端自定义域名也一并加入）。
3. 暴露 R2 读取源站（二选一）：
   - **方式 1（推荐）**：绑定一个 Cloudflare 自定义回源域名（如 `r2-origin.sinodrill.example.com`）；
   - **方式 2**：开启 Bucket 的 `r2.dev` 公共子域（`https://pub-xxxx.r2.dev`）。

### 5.2 创建 R2 API Token 与本地 `.env.local`
1. 在 R2 页面 **Manage R2 API Tokens → Create API token**，权限选择 **Object Read & Write**，仅授权给 `sinodrill-assets`。
2. 复制模板并填写本地环境变量：
   ```powershell
   Copy-Item deploy\.env.example deploy\.env.local
   ```
   > **安全红线**：`deploy/.env.local` 已被 `.gitignore` 忽略，**严禁**提交到 Git 或写进 `web/` / `android/` 代码。

### 5.3 配置 EdgeOne CDN 加速回源域名
1. 在 EdgeOne 控制台进入你的站点 Zone → **域名管理 → 添加域名**（如 `cdn.sinodrill.example.com`）。
2. **源站配置**：源站类型选 `源站域名`，源站地址与回源 Host 均填 5.1 步的 R2 源站域名，回源协议 `HTTPS (443)`。
3. **规则引擎**：
   - `registry.json` / `app-version.json`：节点缓存 `300s`；
   - `.apk` / `.opus` / `.mp3` / 分片 `.json`：节点缓存 `365 天`，开启 **Range 分段回源**（加速大 APK 下载）；
   - 为 `/packs/*`、`/audio/*` 透传或设置 `Access-Control-Allow-Origin` 响应头。

---

## 6. R2 一键发布脚本与 Android 发版

### 6.1 安装脚本依赖与干跑校验
```powershell
cd d:\SinoDrill\deploy
npm install
cd ..

# 预检：校验 public/packs/ 下全部 53 个文件的 SHA-256，不实际上传
node deploy/scripts/publish_r2.mjs --scope packs --dry-run
```

### 6.2 同步教材包 / APK / 二期语音包到 R2
```powershell
# 同步全量教材包到 R2，并自动刷新 EdgeOne 清单缓存
node deploy/scripts/publish_r2.mjs --scope packs --purge

# 仅增量同步单册教材包（如七年级上册）+ registry.json
node deploy/scripts/publish_r2.mjs --scope packs --pack textbook-g7a-v1 --purge

# 发布 Android Release APK + 自动生成双链 app-version.json（输出到 deploy/ 与仓库根目录）+ 上传 R2 备链
.\deploy\scripts\publish_r2.ps1 `
  --scope apk `
  --apk .\android\app\build\outputs\apk\release\app-release.apk `
  --version-code 10000 `
  --version-name 1.0.0 `
  --min-supported-code 10000 `
  --changelog "首次发布正式版;内置274核心词与11册统编教材增量下载" `
  --purge

# 发布二期离线神经 TTS 语音包 (.opus / .mp3)
node deploy/scripts/publish_r2.mjs --scope audio --audio-dir D:\path\to\tts_audio
```
* Android 更新清单契约见 [app-version.schema.json](file:///d:/SinoDrill/deploy/app-version.schema.json) 与 [app-version.example.json](file:///d:/SinoDrill/deploy/app-version.example.json)。

### 6.3 Gitee + EdgeOne 双链发版步骤

按 [ANDROID_HANDOFF.md §8.1](file:///d:/SinoDrill/docs/ANDROID_HANDOFF.md#L198-L206) 约定，国内 Android 更新检查与安装包下载优先走 **Gitee 主链**，失败时自动无缝切换至 **EdgeOne CDN + Cloudflare R2 备链**，全部直链失败再跳系统浏览器打开 **Gitee Releases 页面**：

| 角色 | `app-version.json` 清单地址 | APK 下载直链 |
| :--- | :--- | :--- |
| **主链（Gitee）** | `https://gitee.com/MTeaCase/SinoDrill/raw/main/app-version.json` | `apk_url`：`https://gitee.com/MTeaCase/SinoDrill/releases/download/v<ver>/sinodrill-v<ver>.apk` |
| **备链（EdgeOne CDN + R2）** | `https://sinodrill-cdn.mteacase.dpdns.org/releases/android/app-version.json`（及 `https://sinodrill-edge.mteacase.dpdns.org/app-version.json`） | `fallback_urls[0]`：`https://sinodrill-cdn.mteacase.dpdns.org/releases/android/sinodrill-v<ver>.apk` |
| **兜底页面（浏览器）** | — | `release_page_url`：`https://gitee.com/MTeaCase/SinoDrill/releases` |

**Android 双链一键发版命令**（等 `android/` 编译出 `app-release.apk` 后，一条命令同时推完 **Gitee 主链 + EdgeOne CDN/R2 备链**）：

```powershell
# 0. 构建固定签名 Release APK（确保 applicationId = com.mteacase.sinodrill 与 keystore.properties 固定）
cd android
.\gradlew.bat assembleRelease
cd ..

# 1. （推荐）先用 --dry-run 预演校验 APK、计算 SHA-256 与预览 app-version.json（不修改文件与远端）
.\deploy\scripts\publish_gitee.ps1 `
  --apk .\android\app\build\outputs\apk\release\app-release.apk `
  --version-code 10000 `
  --version-name 1.0.0 `
  --min-supported-code 10000 `
  --changelog "首次发布正式版;内置274核心词与11册统编教材增量下载" `
  --with-r2 --purge --dry-run

# 2. 正式一键双链发版（创建/复用 Gitee v1.0.0 Release -> 上传 APK 拿直链 -> 更新 Gitee 根目录 app-version.json -> 推 R2 备链 + 刷新 EdgeOne CDN）
.\deploy\scripts\publish_gitee.ps1 `
  --apk .\android\app\build\outputs\apk\release\app-release.apk `
  --version-code 10000 `
  --version-name 1.0.0 `
  --min-supported-code 10000 `
  --changelog "首次发布正式版;内置274核心词与11册统编教材增量下载" `
  --with-r2 --purge
```

> 也可反向从 R2 入口触发同一套双链流程：`.\deploy\scripts\publish_r2.ps1 --scope apk --apk ... --version-code 10000 --version-name 1.0.0 --publish-gitee --purge`。若仅需分步手动处理，可不带 `--with-r2` 单独运行 `publish_gitee.ps1`，或参考以下步骤：

1. 脚本内部会自动完成：
   - 校验 APK 的 ZIP 头魔数（`PK\x03\x04`），计算精确的 `apk_sha256` 与 `apk_size_bytes`；
   - 在本地写入双链 `app-version.json`（`deploy/app-version.json` 供 EdgeOne Pages 构建使用，仓库根目录 `app-version.json` 供 Git 同步）；
   - 若通过 `deploy/.env.local` 配置了具备 `projects` 权限的 `GITEE_TOKEN`，`publish_gitee.mjs` 会自动调用 Gitee v5 OpenAPI：① 创建或复用对应 `vX.Y.Z` Release → ② 上传 `sinodrill-v<ver>.apk` 附件并回填直链 → ③ 创建或更新 Gitee 仓库根目录 `app-version.json`（同名附件覆盖需追加 `--force`）；
   - 携带 `--with-r2` 时同步将 `releases/android/sinodrill-v<ver>.apk`（`immutable`）与 `releases/android/app-version.json`（`max-age=300`）幂等上传到 Cloudflare R2，并按 `--purge` 刷新 EdgeOne 缓存。
2. 如需**纯手动提交 Gitee 主链**（不依赖 `GITEE_TOKEN`）：先跑 `.\deploy\scripts\publish_r2.ps1 --scope apk --apk ... --version-code 10000 --version-name 1.0.0 --purge` 上传 R2 备链，再打开 `https://gitee.com/MTeaCase/SinoDrill/releases` 上传 `sinodrill-v1.0.0.apk`，最后把本地生成的根目录 `app-version.json` 提交并 `git push gitee main`。
4. **双链线上验活**：
   ```powershell
   # 1) 验证 Gitee 主链与 EdgeOne 备链清单的 apk_sha256 / apk_size_bytes 一致
   curl.exe -s https://gitee.com/MTeaCase/SinoDrill/raw/main/app-version.json
   curl.exe -s https://sinodrill-cdn.mteacase.dpdns.org/releases/android/app-version.json

   # 2) 验证两条 APK 直链均返回 200/302（且响应头或下载体非 HTML 登录页）
   curl.exe -I -L https://gitee.com/MTeaCase/SinoDrill/releases/download/v1.0.0/sinodrill-v1.0.0.apk
   curl.exe -I https://sinodrill-cdn.mteacase.dpdns.org/releases/android/sinodrill-v1.0.0.apk
   ```

---

## 7. 二期极简跨端云同步（EdgeOne KV + 可选 R2 回落）

### 7.1 免费额度与存储切换
- **EdgeOne KV（默认）**：当前暂不计费，免费版提供 **1 GB** 存储空间、最多 **10 个**命名空间；额度用尽在免费版下会暂停/限流，不会产生意外后付费账单。
- **`SYNC_STORAGE_BACKEND` 模式**：
  - `kv`（默认）：全部读写走 EdgeOne KV；
  - `r2`：全部读写直连 R2；
  - `kv_with_r2_fallback`：≤ `SYNC_KV_SOFT_MAX_BYTES`（默认 `950000` 字节）存 KV，超过阈值自动落盘 R2 并在 KV 中存轻量指针。

### 7.2 EdgeOne Pages 控制台配置（KV 绑定 + 环境变量）
1. 在 EdgeOne Pages 控制台 → **KV 存储** → 创建命名空间 `sinodrill-sync-kv`。
2. 在 Pages 项目 **设置 → 函数与 KV 绑定** 中，绑定变量名：`SINODRILL_SYNC_KV`。
3. 在 Pages 项目 **环境变量** 中配置：

| 变量名 | 建议值 | 说明 |
| :--- | :--- | :--- |
| `SYNC_STORAGE_BACKEND` | `kv`（或 `kv_with_r2_fallback`） | 云同步存储后端 |
| `SYNC_KV_NAMESPACE` | `SINODRILL_SYNC_KV` | 与控制台 KV 绑定变量名一致 |
| `SYNC_MAX_BYTES` | `2097152` | 单份备份上限（2 MiB） |
| `SYNC_KV_SOFT_MAX_BYTES` | `950000` | `kv_with_r2_fallback` 转存 R2 阈值 |
| `SYNC_ALLOWED_ORIGINS` | `https://<user>.github.io,http://localhost:5173` | **必须包含你的 GitHub Pages Origin**，否则浏览器跨域拦截 |
| `R2_ENDPOINT` / `R2_BUCKET` / `R2_ACCESS_KEY_ID` / `R2_SECRET_ACCESS_KEY` | 同 `deploy/.env.local` | 仅 `r2` / `fallback` 模式必填（以加密 Secret 存入） |

### 7.3 HTTP 接口契约与跨域调用示例

- **认证头**：`X-Sync-Key: <24~128位 [A-Za-z0-9_-] 高熵随机口令>`（服务端只存 `SHA-256("sinodrill:sync:v1:" + key)`，不存明文；严禁将口令放入 URL 查询参数）。
- **`POST /api/sync/push`**：校验 `backup_v1` 结构与体积上限 → 写入存储并返回 `200`（`{ ok, updated_at, etag, size_bytes, backend }`）及 `ETag` 响应头。
- **`GET /api/sync/pull`**：支持 `If-None-Match` 命中返回 `304 Not Modified`；否则返回最新 `sinodrill-backup-v1.json` 原文及 `ETag`、`X-Sync-Updated-At`、`Cache-Control: no-store`；无记录返回 `404`。

```bash
# 本地单元回归（9 项断言，无需真实 KV/R2）
node deploy/scripts/test_sync_functions.mjs

# 线上跨域冒烟测试
SYNC_KEY="SinoDrill_Smoke_Test_Key_2026_ABCD1234"
curl -i -X POST "https://edge.sinodrill.example.com/api/sync/push" \
  -H "Origin: https://your-github-username.github.io" \
  -H "Content-Type: application/json" \
  -H "X-Sync-Key: $SYNC_KEY" \
  --data-binary @./sample-backup-v1.json

curl -i "https://edge.sinodrill.example.com/api/sync/pull" \
  -H "Origin: https://your-github-username.github.io" \
  -H "X-Sync-Key: $SYNC_KEY"
```

### 7.4 客户端冲突合并规范（Web & Android 必须严格一致）

客户端同步流程为 **`pull` → 本地合并 → 若本地有更新再 `push`**，合并语义严格遵守 [DATA_CONTRACT.md §7](file:///d:/SinoDrill/docs/DATA_CONTRACT.md#L115-L124)：
1. **`sense_states` / `drill_states`**：按 `sense_id` / `drill_id` 比较 `last_review` UTC 时间戳取最新记录（时间戳相同时取 `reps` 较高者）；`recent_sentence_ids` 以胜出方为先，去重合并最多保留 **10** 条。
2. **`review_logs`**：按全局唯一 `log_id` 取并集去重。
3. **`bookmarks`**：按 `(target_type, target_id)` 取 `created_at` 最新者。
4. **孤儿进度保留**：云端存在本机尚未下载教材包的 `sense_states` / `drill_states` 时直接保留入库，待用户点击下载对应教材包后立即生效。
5. **`settings`**：默认保留当前设备本地视觉/语速设置（`themeStyle`、`colorMode`、`ttsRate`），仅在词书已安装时按需采用 `activeWordbookId`。

---

## 8. 双端对接配置清单（给 `web/` 与 `android/` 填入）

假定当前生产域名配置为：GitHub Pages 前端 `https://mteacase.github.io/SinoDrill/`，EdgeOne 资源包与云同步节点 `https://sinodrill-edge.mteacase.dpdns.org`，R2 + EdgeOne CDN 大文件加速 `https://sinodrill-cdn.mteacase.dpdns.org`，Gitee 仓库 `https://gitee.com/MTeaCase/SinoDrill`：

| 对接常量 | Web 端（GitHub Pages 构建）填入值 | Android 端填入值 | 用途 |
| :--- | :--- | :--- | :--- |
| **`PACK_BASE_URL`** | `https://sinodrill-edge.mteacase.dpdns.org/packs`<br>（或 R2+CDN：`https://sinodrill-cdn.mteacase.dpdns.org/packs`） | `https://sinodrill-edge.mteacase.dpdns.org/packs`<br>（或 `https://sinodrill-cdn.mteacase.dpdns.org/packs`） | 增量拉取 `registry.json` 与 11 册统编教材包 |
| **`SYNC_API_BASE_URL`** | `https://sinodrill-edge.mteacase.dpdns.org` | `https://sinodrill-edge.mteacase.dpdns.org` | 跨域调用 `${SYNC_API_BASE_URL}/api/sync/push` 与 `/pull` |
| **`APP_VERSION_URL`** | 不需要（PWA 由 GitHub Pages 上的 `sw.js` 更新） | 主链：`https://gitee.com/MTeaCase/SinoDrill/raw/main/app-version.json`<br>备链：`https://sinodrill-cdn.mteacase.dpdns.org/releases/android/app-version.json` | Android 静态检查 APK 更新、`fallback_urls` 自动切源与 SHA-256 校验 |
