# SinoDrill（文言精练）

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](./LICENSE)
[![Curriculum](https://img.shields.io/badge/Curriculum-CN--TongBian--2024-9E2A22.svg)](./docs/DATA_CONTRACT.md)
[![FSRS](https://img.shields.io/badge/Scheduler-FSRS--6-2E5A4C.svg)](./public/schema/fsrs_config.json)
[![Web](https://img.shields.io/badge/Web-React%2019%20%2B%20PWA-2563EB.svg)](./docs/WEB_HANDOFF.md)
[![Android](https://img.shields.io/badge/Android-Jetpack%20Compose-3DDC84.svg)](./docs/ANDROID_HANDOFF.md)

**SinoDrill（文言精练）** 是一款面向中国大陆初高中生的**离线优先、跨端同步**“百词斩式”文言文精练应用（Web / PWA + Android 原生）。

项目严格以**中国大陆统编版初高中语文教材与中高考考纲（`CN-TongBian-2024`）**及《普通话异读词审音表》为基准，采用“**开源古籍与词典事实底座 + LLM 教研精修与交叉质检 + FSRS-6 科学记忆算法 + 破读校正朗读**”架构，实现 Web 端与 Android 端 100% 共享数据契约、设计令牌与算法行为。

---

## 在线体验与下载

- **Web / PWA 在线版**：[https://sinodrill.zzlltt.xyz/](https://sinodrill.zzlltt.xyz/)（GitHub Pages 镜像：[https://mteacase.github.io/SinoDrill/](https://mteacase.github.io/SinoDrill/)）
- **Android 安装包（国内高速下载）**：[Gitee Releases](https://gitee.com/MTeaCase/SinoDrill/releases)（包名 `com.mteacase.sinodrill`，支持应用内检查更新与 SHA-256 校验覆盖安装）

---

## 核心特性

### 1. 五大中高考专项题型 + FSRS-6 记忆调度
- **语境四选一（`context_choice`）**：围绕课内及课外迁移例句考查单字语境义，按同字异义优先阶梯构造强迷惑干扰项。
- **同字异句辨析（`same_char_compare`）**：模拟中高考“下列加点字意义与用法相同/不同的一项”经典考法。
- **虚词与特殊句式（`grammar_drill`）**：覆盖虚词辨析、通假字、古今异义、词类活用、特殊句式五大语法专项（109 题）。
- **文言断句（`punctuation_drill`）**：内置 250 道课内 + 经典史传断句题，支持**自由点击字缝插 `/`** 与 **新高考 A–H 涂卡**双模式，附渐进式单步线索提示。
- **名篇名句情景默写（`dictation_drill`）**：内置 300 道统编初高中必背古诗文默写题，支持**易错字挖空点选**与**全句键盘盲写字级 Diff** 双模式。
- **顺手刷题体验**：客观作答后**一键直通 FSRS 推进**、防剧透分级提示、桌面端完整快捷键（`1–4` / `A–D` 选答、`H` 线索、`P` 注音、`R` 朗读、`B` 收藏、`Enter` / `Space` 下一题、`Ctrl/Cmd+Enter` 提交盲写）。

### 2. 初高中一体化离线数据包（14 个强校验资源包）
| 资源包 | 预置方式 | 内容规模 |
| :--- | :--- | :--- |
| **`core-exam-v1` (v1.1.0)** | 随包内置（离线可用） | **274** 个中高考核心实虚词、**933** 条义项、**2,684** 条课内与课外迁移例句、**109** 道语法专项题、**241** 枚归一化开元小篆矢量字源 |
| **`extra-exam-v1`** | 随包内置（离线可用） | **250** 道文言断句 + **300** 道名篇名句情景默写（覆盖文言文与古诗词） |
| **统编版 11 册课文精读包** | 按需下载 + SHA-256 校验 | 初中 6 册（七上–九下，40 篇）+ 高中 5 册（必修上/下 + 选必上/中/下，61 篇）= **101 篇原文、5,590 条逐段对齐注释** |
| **`extra-shuowen-dict-v1`** | 按需下载 + SHA-256 校验 | **10,506** 词条、**11,839** 义项（全量 9,833 条《说文解字》简繁异体与段注摘要 + 2,570 课内汉字白话精解；与 FSRS 考纲刷题队列严格隔离） |

### 3. 精读、字源、错题与跨端同步
- **沉浸式课文精读**：支持「纯文精读 / 逐段对译 / 挖空自测」三态切换、分段朗读、任意汉字点击秒查与一键收藏生词。
- **字源图谱与小篆矢量**：以《说文解字》本义 → 引申义演进图谱（`sense_graph`）+ 开元小篆矢量字形 + 结构化部件（IDS）替代英语词卡配图。
- **统一错题本、统计与中高考倒计时**：跨五大题型的活跃错题识别与一键重练、错因诊断、北京时间（`Asia/Shanghai`）近 7 日统计与目标考试倒计时。
- **4 套双端一致主题**：2 种视觉风格（素雅纸墨 / 现代极简）× 3 种色彩模式（亮色 / 深色 / 跟随系统），通过 [tokens.json](./public/design/tokens.json) 精确对齐。
- **离线备份与跨端云同步**：支持 `sinodrill-backup-v1.json` 离线导入导出，并可选配置跨端同步口令在 Web 与 Android 间通过 EdgeOne + R2 增量同步进度（`ETag` / `304`）。
- **Android 专属桌面小组件**：基于 Jetpack Glance 的「每日一字 + 今日待复习角标」主屏组件。

---

## 仓库目录结构

| 目录 / 文件 | 职责说明 |
| :--- | :--- |
| [`docs/`](./docs/) | 系统架构、数据契约、题型算法规范（含 v1.2 / v1.2.1）、Web/Android 交接手册、部署指南与 UI 设计基准 |
| [`public/schema/`](./public/schema/) | 11 份 Draft 2020-12 权威 JSON Schema、锁死权重的 [`fsrs_config.json`](./public/schema/fsrs_config.json) 及双端共测黄金向量 [`parity_test_vectors.json`](./public/schema/parity_test_vectors.json) |
| [`public/design/tokens.json`](./public/design/tokens.json) | Web（CSS 变量）与 Android（Compose Material 3）共享的 4 套主题色彩、字体、排版与表面层级令牌 |
| [`public/packs/`](./public/packs/) | 已通过全量 Schema 与领域不变量校验的 14 个离线数据包及索引 [`registry.json`](./public/packs/registry.json) |
| [`pipeline/`](./pipeline/) | Python 确定性 ETL、开元小篆 SVG 归一化提取、4 Hydrogen 清洗任务切分/合入与 [`validate_packs.py`](./pipeline/scripts/validate_packs.py) 硬校验 |
| [`web/`](./web/) | React 19 + TypeScript + Vite + Tailwind CSS v4 + Dexie (IndexedDB) + `ts-fsrs` + Vitest + PWA 客户端 |
| [`android/`](./android/) | Kotlin 2.x + Jetpack Compose + Material 3 + Hilt + Room (FTS5) + DataStore + `FSRS-Kotlin` + WorkManager + Jetpack Glance |
| [`edge-functions/`](./edge-functions/) | EdgeOne Pages 边缘函数，提供无服务器跨端云同步接口（`/api/sync/push`、`/api/sync/pull`） |
| [`deploy/`](./deploy/) | Cloudflare R2 / EdgeOne CDN 资源包分发与 Gitee + R2 双链 Android 发版脚本 |
| [`.github/workflows/`](./.github/workflows/) | GitHub Actions 自动化流程：`android-ci.yml`（单测 + Robolectric 截图 + APK 构建）与 `deploy-pages.yml`（Web 自动部署） |
| [`LICENSE`](./LICENSE) | 本项目开源许可证（GNU General Public License v3.0） |
| [`THIRD_PARTY_LICENSES.md`](./THIRD_PARTY_LICENSES.md) | 全部上游开源数据集、字体与依赖库的实测许可证及合规说明 |

---

## 本地开发与构建

### 1. Web / PWA 端（`web/`）
需要 Node.js 20+：

```bash
cd web
npm ci

# 启动本地开发服务器（自动挂载 ../public/ 静态资源包）
npm run dev

# 类型检查、跨端黄金向量单测与生产构建
npm run typecheck
npm test
npm run build
```

### 2. Android 端（`android/`）
需要 JDK 17 与 Android SDK API 35（日常 CI 与 Release APK 构建亦由 [`.github/workflows/android-ci.yml`](./.github/workflows/android-ci.yml) 在云端自动执行）：

```bash
cd android

# 运行 JVM 单元测试（含 parity_test_vectors.json 全量双端一致断言与 Robolectric UI 回归）
./gradlew testDebugUnitTest

# 构建 Debug APK
./gradlew assembleDebug
```

> 正式签名配置请参考 [`docs/ANDROID_HANDOFF.md`](./docs/ANDROID_HANDOFF.md)（`android/keystore.properties` 与 `*.jks` 已列入 `.gitignore`，切勿提交至版本库）。

### 3. 数据管线与契约校验（`pipeline/`）
需要 Python 3.12+，依赖见 [`pipeline/requirements.txt`](./pipeline/requirements.txt)：

```bash
# 全量 Draft 2020-12 Schema + 领域不变量校验（所有数据包改动前必跑）
python pipeline/scripts/validate_packs.py

# 重新构建核心包、11 册统编教材包、扩展词典包与 registry.json
python pipeline/scripts/build_packs.py

# 单独重编 v1.2 中高考断句与默写专项包（extra-exam-v1）
python pipeline/scripts/build_extra_exam.py
```

---

## 核心技术文档

- [系统总体架构（`ARCHITECTURE.md`）](./docs/ARCHITECTURE.md)
- [数据包、Schema 与版本契约（`DATA_CONTRACT.md`）](./docs/DATA_CONTRACT.md)
- [FSRS-6 与五大题型引擎规范（`QUIZ_ENGINE_SPEC.md`）](./docs/QUIZ_ENGINE_SPEC.md)
- [Web 端实现与同步手册（`WEB_HANDOFF.md`）](./docs/WEB_HANDOFF.md)
- [Android 端实现与同步手册（`ANDROID_HANDOFF.md`）](./docs/ANDROID_HANDOFF.md)
- [UI 视觉设计基准（`docs/design/DESIGN_SPEC.md`）](./docs/design/DESIGN_SPEC.md)
- [Cloudflare R2 + EdgeOne + Gitee 生产部署手册（`DEPLOY_EDGEONE_R2.md`）](./docs/DEPLOY_EDGEONE_R2.md)

---

## 开源协议与第三方鸣谢

本项目源代码以 **GNU General Public License v3.0（GPL-3.0）** 许可证发布，详见根目录 [`LICENSE`](./LICENSE) 文件。

项目所整合的开源古籍语料、词典数据、小篆矢量字形及第三方运行库均遵循各自上游协议（MIT、Apache-2.0、SIL OFL-1.1、Unicode-3.0），完整版权声明与合规边界请参阅 [`THIRD_PARTY_LICENSES.md`](./THIRD_PARTY_LICENSES.md)。特别致谢以下开源项目：

- [`OvOHongYu/fangkuai-wenyan`](https://github.com/OvOHongYu/fangkuai-wenyan)（MIT）
- [`guanfujushi/guanfu-wenyanwen-fanyi`](https://github.com/guanfujushi/guanfu-wenyanwen-fanyi)（MIT）
- [`NiuTrans/Classical-Modern`](https://github.com/NiuTrans/Classical-Modern)（MIT）
- [`shuowenjiezi/shuowen`](https://github.com/shuowenjiezi/shuowen)（Apache-2.0）
- [`frankslin/kaiyuan-small-seal-font`](https://github.com/frankslin/kaiyuan-small-seal-font)（SIL OFL-1.1 + Unicode-3.0）
- [`open-spaced-repetition/ts-fsrs`](https://github.com/open-spaced-repetition/ts-fsrs) & FSRS-6 算法社区（MIT）
