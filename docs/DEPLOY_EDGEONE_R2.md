# SinoDrill 无服务器边缘分发与云同步上线手册（Tencent EdgeOne + Cloudflare R2）

本文档面向 SinoDrill 运维与双端（Web / Android）集成开发者，完整覆盖 **零传统服务器、零数据库** 架构下的静态分发、R2 大文件回源加速、Android 静态发版更新、二期无登录云同步与上线配置清单。

---

## 1. 整体架构与文件边界

| 组件 | 托管位置 | 职责说明 |
| :--- | :--- | :--- |
| **Web / PWA 应用壳 + 教材词库** | **Tencent EdgeOne Pages** | 托管 `web/dist/`：React PWA、`packs/registry.json`、`core-exam-v1/`（约 5.25 MB）、11 册统编教材包（合计约 2.65 MB）、`schema/`、`design/` 与 `/app-version.json` |
| **大文件对象存储 + CDN 加速** | **Cloudflare R2 + EdgeOne CDN** | 托管 Android Release `.apk`、二期离线神经 TTS 语音包（`.opus`/`.mp3`）、`packs/` 镜像以及可选的云备份大对象 |
| **二期极简跨端云同步 API** | **EdgeOne Pages Edge Functions + EdgeOne KV（可选 R2 回落）** | 提供 `POST /api/sync/push` 与 `GET /api/sync/pull`，使用客户端高熵 Sync Key 的 SHA-256 哈希做存储键，零登录态、零关系型数据库 |

### 仓库文件分布

```text
d:\SinoDrill\
├── edgeone.json                         # EdgeOne Pages 根目录构建配置、CORS 与分层缓存头
├── functions/api/sync/                  # EdgeOne Pages Functions 自动路由目录
│   ├── _shared.js                       # Sync Key 哈希、backup_v1 校验、KV + R2 SigV4 适配
│   ├── push.js                          # POST /api/sync/push
│   └── pull.js                          # GET / HEAD /api/sync/pull (支持 If-None-Match -> 304)
├── deploy/
│   ├── .env.example                     # 环境变量模板（真实凭证放 .env.local，禁止入库）
│   ├── .gitignore
│   ├── package.json                     # R2 发布脚本依赖 (@aws-sdk/client-s3)
│   ├── edgeone.json                     # deploy 目录参考副本（与根目录 edgeone.json 保持一致）
│   ├── app-version.example.json         # Android 静态检查更新清单示例
│   ├── app-version.schema.json          # app-version.json 的 Draft 2020-12 Schema
│   ├── r2/cors-policy.json              # Cloudflare R2 Bucket CORS 规则
│   └── scripts/
│       ├── publish_r2.mjs               # R2 幂等发布 + SHA-256 校验 + EdgeOne 缓存刷新脚本
│       ├── publish_r2.ps1               # Windows PowerShell 快捷包装脚本
│       └── test_sync_functions.mjs      # Sync 边缘函数本地单测脚本
└── docs/DEPLOY_EDGEONE_R2.md            # 本手册
```

> **关于 `functions/` 目录名称的兼容性说明**：本仓库默认采用根目录 `functions/api/sync/*.js`（自动映射 `/api/sync/push` 与 `/api/sync/pull`）。如果你的 EdgeOne Pages 模板仅扫描 `./edge-functions/`，只需在本地/部署分支将 `functions/` 重命名为 `edge-functions/` 即可，内部代码无需修改（纯 Web 标准 API，不依赖 Node.js 内置模块）。

---

## 2. 分层缓存与 CORS 规范

所有静态资源与清单遵循如下缓存分层（已写入 [edgeone.json](file:///d:/SinoDrill/edgeone.json) 与 [publish_r2.mjs](file:///d:/SinoDrill/deploy/scripts/publish_r2.mjs)）：

| URL / 对象路径 | `Cache-Control` | CORS 策略 | 说明 |
| :--- | :--- | :--- | :--- |
| `/index.html`, `/sw.js`, `/registerSW.js` | `public, max-age=0, must-revalidate` | 同源 | 保证 PWA 新版本及时激活 |
| `/packs/registry.json`, `/app-version.json` | `public, max-age=300, stale-while-revalidate=60` | `Allow-Origin: *` (`GET, HEAD, OPTIONS`) | 5 分钟短缓存，兼顾命中率与新包/新版本发现速度 |
| `/packs/<pack_id>/*.json`（`manifest.json` 及分片） | `public, max-age=31536000, immutable` | `Allow-Origin: *` (`GET, HEAD, OPTIONS`) | 客户端均按 SHA-256 校验；升级教材包内容时需同步递增版本号/变更文件或执行 EdgeOne Purge |
| `/assets/*` | `public, max-age=31536000, immutable` | 同源 | Vite 内容哈希构建产物 |
| `releases/android/v<ver>/*.apk` | `public, max-age=31536000, immutable` | `GET, HEAD` | 版本号隔离路径 |
| `audio/<pack_id>/*.opus`, `*.mp3` | `public, max-age=31536000, immutable` | `Allow-Origin: *` (`GET, HEAD`) | 供 Web `<audio>` / `fetch` 与 Android 离线包下载 |
| `/api/sync/*` | `no-store, no-cache, max-age=0` | 动态校验 `SYNC_ALLOWED_ORIGINS` | 严禁 CDN 缓存个人学习状态 |

---

## 3. 上线步骤 A：EdgeOne Pages 绑定 GitHub 部署

1. 登录 **腾讯云 EdgeOne 控制台** → **Pages** → **创建项目** → **关联 GitHub 仓库**（选择 `SinoDrill`）。
2. 构建设置（若平台未自动读取根目录 [edgeone.json](file:///d:/SinoDrill/edgeone.json)，请按以下值手动核对）：
   - **根目录（Root Directory）**：留空（仓库根目录 `.`）
   - **构建命令（Build Command）**：
     ```bash
     cd web && npm ci && npm run build && cd .. && ([ -f deploy/app-version.json ] && cp deploy/app-version.json web/dist/app-version.json || true)
     ```
   - **输出目录（Output Directory）**：`web/dist`
   - **Node.js 版本**：`20.x` 或 `22.x`
3. 触发首次构建后，验证以下 URL 可正常访问：
   - `https://<你的Pages域名>/`（Web 应用首页，离线 PWA 生效）
   - `https://<你的Pages域名>/packs/registry.json`（返回 12 个包清单，响应头含 `Access-Control-Allow-Origin: *` 与 `max-age=300`）
   - `https://<你的Pages域名>/packs/textbook-g7a-v1/manifest.json`（响应头含 `max-age=31536000, immutable`）
4. （推荐）在 EdgeOne Pages **自定义域名** 中绑定主站域名（如 `https://app.sinodrill.example.com`）并开启全站 HTTPS + HTTP/2 + Brotli/Gzip 压缩。

---

## 4. 上线步骤 B：Cloudflare R2 建桶 + EdgeOne CDN 加速回源

> Cloudflare R2 提供每月 **10 GB 免费存储、100 万次 A 类写操作、1000 万次 B 类读操作且免出站流量费**，非常适合托管 APK 与二期语音包。

### 4.1 创建 R2 存储桶与 CORS
1. 登录 Cloudflare Dashboard → **R2 Object Storage** → **Create bucket**：
   - Bucket 名称建议：`sinodrill-assets`（区域选择 `APAC` 以降低中国周边回源延迟）。
2. 进入该 Bucket 的 **Settings** → **CORS Policy**，将 [cors-policy.json](file:///d:/SinoDrill/deploy/r2/cors-policy.json) 粘贴保存（上线后请把其中的示例域名替换为你的真实域名，或按需设为 `["*"]`）。
3. 暴露 R2 公开读取源站（二选一）：
   - **方式 1（推荐）**：在 R2 Bucket Settings 中绑定一个 Cloudflare 自定义域名作为**回源专用源站**（如 `r2-origin.sinodrill.example.com`，仅用于 EdgeOne 回源，不直接暴露给终端用户）；
   - **方式 2**：在 R2 Bucket Settings 开启 `r2.dev` 公共开发子域（`https://pub-xxxx.r2.dev`）。

### 4.2 创建 R2 API Token（严格最小权限）
1. 在 Cloudflare R2 页面点击 **Manage R2 API Tokens** → **Create API token**。
2. 权限选择 **Object Read & Write**，且 **Apply to specific buckets only** → 仅勾选 `sinodrill-assets`。
3. 复制生成的 `Account ID`、`Access Key ID`、`Secret Access Key` 与 S3 Endpoint（`https://<ACCOUNT_ID>.r2.cloudflarestorage.com`）。
4. 在本地复制环境变量模板并填入真实凭证：
   ```powershell
   Copy-Item deploy\.env.example deploy\.env.local
   ```
   > **安全红线**：`deploy/.env.local` 已被 `.gitignore` 忽略，**严禁**将任何密钥提交到 Git 或写入前端 `web/` / 客户端 `android/` 代码。

### 4.3 配置 EdgeOne CDN 加速回源域名
1. 在腾讯云 EdgeOne 控制台进入你的站点（Zone）→ **域名管理** → **添加域名**，填写加速域名（如 `cdn.sinodrill.example.com`）。
2. **源站配置**：
   - 源站类型：`源站域名`
   - 源站地址：填写 4.1 步得到的 R2 源站域名（如 `r2-origin.sinodrill.example.com` 或 `pub-xxxx.r2.dev`）
   - 回源协议：`HTTPS (443)`
   - 回源 Host：与源站域名保持一致（重要！否则 R2 会返回 403/404）
3. **规则引擎（Rule Engine）建议规则**：
   - 规则 1（短缓存清单）：文件名匹配 `registry.json` 或 `app-version.json` → 节点缓存 `300s`，遵循源站 `Cache-Control`。
   - 规则 2（不可变静态资源）：扩展名匹配 `.apk,.opus,.mp3,.json`（排除上述两个清单）→ 节点缓存 `365 天`，开启分段回源（Range 回源，加速大 APK 下载）。
   - 规则 3（响应头）：为 `/packs/*` 和 `/audio/*` 补充或透传源站 `Access-Control-Allow-Origin: *`。

---

## 5. R2 一键发布与 Android 发版流程

### 5.1 安装发布脚本依赖
```powershell
cd d:\SinoDrill\deploy
npm install
```

### 5.2 发布教材数据包（幂等同步 + SHA-256 预校验）
脚本会在上传前自动核对 `public/packs/registry.json` 中每个包的 `manifest_sha256` 以及所有分片的 `shards[].sha256`，校验不通过会立即中止上传：
```powershell
# 1. 干跑预检（不实际请求 R2）
node deploy/scripts/publish_r2.mjs --scope packs --dry-run

# 2. 同步全量数据包到 R2，并自动刷新 EdgeOne 上的 registry.json 缓存
node deploy/scripts/publish_r2.mjs --scope packs --purge

# 3. 仅增量同步单册教材包（例如七年级上册）+ registry.json
node deploy/scripts/publish_r2.mjs --scope packs --pack textbook-g7a-v1 --purge
```
> 若希望 R2 上的 `registry.json` 显式携带 `base_url`（不修改 Git 内的 `public/packs/registry.json`），可追加参数：`--registry-base-url https://cdn.sinodrill.example.com/packs`。

### 5.3 发布 Android Release APK 与更新清单
参考契约：[app-version.schema.json](file:///d:/SinoDrill/deploy/app-version.schema.json) 与示例 [app-version.example.json](file:///d:/SinoDrill/deploy/app-version.example.json)。

构建出签名 Release APK 后，一行命令完成 **SHA-256 计算 + APK 上传 + 生成 `deploy/app-version.json` + 上传 `releases/android/app-version.json` + 缓存刷新**：
```powershell
.\deploy\scripts\publish_r2.ps1 `
  --scope apk `
  --apk .\android\app\build\outputs\apk\release\app-release.apk `
  --version-code 10000 `
  --version-name 1.0.0 `
  --min-supported-code 10000 `
  --changelog "首次发布正式版;内置274核心词与11册统编教材增量下载" `
  --purge
```
* 如果你通过 EdgeOne Pages 的 `/app-version.json` 提供更新检查（而不是 R2 下的 `releases/android/app-version.json`），将生成的 `deploy/app-version.json` 保留或通过 CI artifact 传入 EdgeOne Pages 构建步骤即可。

### 5.4 发布二期离线神经 TTS 语音包
将生成的 `.opus` / `.mp3` 文件按 `<pack_id>/<audio_key>.opus` 放入 `deploy/artifacts/audio/`（或通过 `--audio-dir` 指定路径）后运行：
```powershell
node deploy/scripts/publish_r2.mjs --scope audio --audio-dir D:\path\to\tts_audio
```

---

## 6. 二期极简跨端云同步配置与协议

### 6.1 免费存储与成本说明
- **默认主存储（EdgeOne KV）**：EdgeOne Pages KV 当前处于暂不计费阶段，免费版提供 **1 GB 存储空间**、最多 **10 个命名空间**；在免费版下配额用尽后会受限而非产生意外后付费账单。
- **可选/大对象回落（Cloudflare R2）**：通过环境变量 `SYNC_STORAGE_BACKEND` 支持三种模式：
  - `kv`（默认）：全部读写走 EdgeOne KV；
  - `r2`：全部读写直连 R2；
  - `kv_with_r2_fallback`：≤ `SYNC_KV_SOFT_MAX_BYTES`（默认 `950000` 字节）存 KV，超过阈值或 KV 写入失败时自动落盘 R2，并在 KV 中仅存轻量指针。

### 6.2 EdgeOne Pages 控制台配置（KV 绑定 + 环境变量）
1. 在 EdgeOne Pages 控制台 → **KV 存储** → 创建命名空间 `sinodrill-sync-kv`。
2. 在你的 Pages 项目 **设置** → **函数与 KV 绑定** 中，将该命名空间绑定为变量名：`SINODRILL_SYNC_KV`。
3. 在 Pages 项目 **环境变量** 中配置以下条目（生产环境与预览环境均可按需设置）：

| 变量名 | 建议值 | 必填 | 说明 |
| :--- | :--- | :--- | :--- |
| `SYNC_STORAGE_BACKEND` | `kv`（或 `kv_with_r2_fallback`） | 是 | 云同步存储策略 |
| `SYNC_KV_NAMESPACE` | `SINODRILL_SYNC_KV` | `kv` 模式必填 | 需与控制台 KV 绑定变量名完全一致 |
| `SYNC_MAX_BYTES` | `2097152` | 否 | 单份备份硬上限（默认 2 MiB） |
| `SYNC_KV_SOFT_MAX_BYTES` | `950000` | 否 | `kv_with_r2_fallback` 自动落盘 R2 的字节阈值 |
| `SYNC_ALLOWED_ORIGINS` | `https://app.sinodrill.example.com` | 建议 | 允许跨域调用的 Web 域名（逗号分隔，调试可暂时用 `*`） |
| `R2_ENDPOINT` / `R2_BUCKET` / `R2_ACCESS_KEY_ID` / `R2_SECRET_ACCESS_KEY` | 同 `deploy/.env.local` | 仅 `r2` / `fallback` 模式必填 | 在 EdgeOne 控制台以 **Secret（加密环境变量）** 形式填入 |

### 6.3 云同步 HTTP 接口契约

- **认证头**：`X-Sync-Key: <24~128位 [A-Za-z0-9_-] 高熵随机口令>`（客户端本地通过 CSPRNG 生成，如 32 位 Base64url；严禁放入 URL Query 参数）。服务端仅保存 `SHA-256("sinodrill:sync:v1:" + key)` 摘要作为存储键。

#### 1) 上传备份：`POST /api/sync/push`
- **请求头**：`Content-Type: application/json`、`X-Sync-Key: <sync_key>`
- **请求体**：符合 [backup_v1.schema.json](file:///d:/SinoDrill/public/schema/backup_v1.schema.json) 的完整 JSON（≤ `SYNC_MAX_BYTES`）
- **成功响应（200 OK）**：
  ```json
  {
    "ok": true,
    "updated_at": "2026-12-09T14:35:10.123Z",
    "etag": "\"a1b2c3d4e5f60718293a4b5c6d7e8f90\"",
    "size_bytes": 18432,
    "backend": "kv"
  }
  ```
  同时返回响应头 `ETag` 与 `X-Sync-Updated-At`。
- **错误码**：`400`（格式/Schema 错误或口令放在 URL 中）、`401`（`X-Sync-Key` 缺失或不合法）、`413`（超过体积上限）。

#### 2) 拉取备份：`GET /api/sync/pull`
- **请求头**：`X-Sync-Key: <sync_key>`，可选 `If-None-Match: "<上次记录的etag>"`
- **响应**：
  - `304 Not Modified`：云端版本未变化，零流量返回。
  - `200 OK`：返回云端最新 `sinodrill-backup-v1.json` 原文，附带 `ETag`、`X-Sync-Updated-At` 与 `Cache-Control: no-store`。
  - `404 Not Found`：该口令尚无云端备份（`{ "ok": false, "error": "SYNC_NOT_FOUND" }`）。

#### 命令行冒烟验证（上线后执行）
```bash
# 本地单测（无需真实 KV/R2）
node deploy/scripts/test_sync_functions.mjs

# 线上端到端冒烟（替换域名与 32 位测试口令）
SYNC_KEY="SinoDrill_Smoke_Test_Key_2026_ABCD1234"
curl -i -X POST "https://app.sinodrill.example.com/api/sync/push" \
  -H "Content-Type: application/json" \
  -H "X-Sync-Key: $SYNC_KEY" \
  --data-binary @./sample-backup-v1.json

curl -i "https://app.sinodrill.example.com/api/sync/pull" \
  -H "X-Sync-Key: $SYNC_KEY"
```

### 6.4 客户端冲突合并规范（Web & Android 必须严格一致）

为保证无数据库条件下 Web（Dexie）与 Android（Room）双向同步零调度漂移，客户端执行 **`pull` → 本地合并 → 若有本地新增则 `push`**，合并逻辑严格遵守 [DATA_CONTRACT.md §7](file:///d:/SinoDrill/docs/DATA_CONTRACT.md#L115-L124)：

1. **`sense_states`（按 `sense_id` 主键）与 `drill_states`（按 `drill_id` 主键）**：
   - 比较双方 `last_review` UTC 时间戳（`null` 视为最早）：保留**时间更新**的整条 FSRS 状态记录（`state`, `due`, `stability`, `difficulty`, `elapsed_days`, `scheduled_days`, `learning_steps`, `reps`, `lapses`, `last_review`）。
   - 若双方 `last_review` 完全相同，保留 `reps` 更大者（若仍相同取云端）。
   - **`recent_sentence_ids` 合并**：以胜出方的列表顺序为先，追加另一方中不重复的 `sentence_id`，截断至最多 **10** 条。
2. **`review_logs`**：按全局唯一 `log_id` 取**并集去重**。
3. **`bookmarks`**：按 `(target_type, target_id)` 复合键去重，保留 `created_at` 更新的记录。
4. **`installed_packs` 与孤儿进度保护**：
   - 若云端备份中包含本机尚未下载的教材包 `sense_states` / `drill_states`，**直接保留写入本地库**（不要因外键缺失丢弃），并在界面非阻塞提示用户“检测到云端已学习教材包，点击一键下载”。
5. **`settings`**：默认保留当前设备本地视觉/语速偏好（`themeStyle`、`colorMode`、`ttsRate`），仅在目标词书已安装时按需同步 `activeWordbookId`。

---

## 7. 双端对接配置清单（给 `web/` 与 `android/` 填入）

部署完成后，将以下实际域名分别交给 Web 端和 Android 端工程填入构建配置：

| 对接常量 | Web 端建议填入值 | Android 端建议填入值 | 用途 |
| :--- | :--- | :--- | :--- |
| **`PACK_BASE_URL`** | 留空（走同源 `/packs`）<br>或 `https://cdn.sinodrill.example.com/packs` | `https://app.sinodrill.example.com/packs`<br>（或 R2 加速域 `https://cdn.sinodrill.example.com/packs`） | 增量拉取 `registry.json` 与 11 册统编教材包 |
| **`SYNC_API_BASE_URL`** | 留空（走同源 `/api/sync/*`）<br>或 `https://app.sinodrill.example.com` | `https://app.sinodrill.example.com` | 二期云同步调用 `${SYNC_API_BASE_URL}/api/sync/push` 与 `/pull` |
| **`APP_VERSION_URL`** | 不需要（PWA 由 `sw.js` 自动检查更新） | `https://cdn.sinodrill.example.com/releases/android/app-version.json`<br>（或 `https://app.sinodrill.example.com/app-version.json`） | Android 启动/设置页静态检查 APK 新版本与 SHA-256 校验 |

> **提示**：Web 端同源托管在 EdgeOne Pages 时，`PACK_BASE_URL` 和 `SYNC_API_BASE_URL` 使用相对路径（`/packs` 与 `/api/sync`）即可免去额外跨域预检；若后续将教材包与音频流量全部切流至 R2+CDN，只需在构建环境变量设置 `PACK_BASE_URL=https://cdn.sinodrill.example.com/packs` 或通过 `--registry-base-url` 注入 R2 侧 `registry.json`。
