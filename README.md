# SinoDrill — 初高中一体化“百词斩式”文言文学习 App

以**中国大陆统编版初高中语文教材与中高考考纲**为核心标准，采用“**开源事实底座 + Google AGY（4 Hydrogen）结构化洗数与交叉质检 + 系统 TTS（大陆审音破读替字）**”的本地优先跨端架构。

---

## 仓库目录总览

| 目录 / 文件 | 职责 | 维护方 |
| :--- | :--- | :--- |
| `docs/` | 系统架构、数据契约、题型算法、Web/Android 交接手册 | 架构与数据对话 |
| `docs/design/` | Google Stitch 生成的 4 套核心 UI 参考稿（PNG + HTML + `DESIGN_SPEC.md`） | 架构与数据对话 |
| `public/schema/` | Draft 2020-12 权威 JSON Schema（9 份）+ `fsrs_config.json`（FSRS-6 锁死权重） | 架构与数据对话 |
| `public/design/tokens.json` | 2 风格（素雅纸墨 / 极简）× 2 明暗（亮色 / 深色 + 跟随系统）= 4 套共享主题 Tokens | 架构与数据对话 |
| `public/packs/` | 已通过全量校验的共享数据包：`core-exam-v1`（核心内置包）+ 5 册高中统编版包 + 6 册初中占位包 + `registry.json` | 架构与数据对话 |
| `pipeline/` | Python 确定性 ETL、开元小篆归一化 SVG 提取、AGY 4 Hydrogen 洗数规范与 `validate_packs.py` 强校验 | 架构与数据对话 |
| `web/` | React 19 + TypeScript + Vite + Tailwind CSS v4 + Dexie + `ts-fsrs` + PWA | Web 开发对话 |
| `android/` | Kotlin 2.x + Jetpack Compose + Material 3 + Hilt + Room + `FSRS-Kotlin` | Android 开发对话 |
| `THIRD_PARTY_LICENSES.md` | 所有开源数据源与运行库的实测许可证清单与合规边界 | 架构与数据对话 |

---

## 给并行开发对话的快速交接入口

- **Web 端开发对话（`web/`）**：直接阅读 `docs/WEB_HANDOFF.md` → `docs/DATA_CONTRACT.md` → `docs/QUIZ_ENGINE_SPEC.md` → `docs/design/DESIGN_SPEC.md` + `public/design/tokens.json`。
- **Android 端开发对话（`android/`）**：直接阅读 `docs/ANDROID_HANDOFF.md` → `docs/DATA_CONTRACT.md` → `docs/QUIZ_ENGINE_SPEC.md` → `docs/design/DESIGN_SPEC.md` + `public/design/tokens.json`。
- **Google AGY（4 Hydrogen）数据精洗对话（`pipeline/`）**：读取 `pipeline/prompts/01_enrich_batch.md` 与 `pipeline/work/tasks/batch_001.json`..`batch_010.json`，输出至 `pipeline/work/enriched/` 后运行校验与重打包。

---

## 常用管线命令（Windows PowerShell）

```powershell
# 1. 重新编译 core-exam-v1、高中 5 册统编版扩展包与 registry.json
d:\SinoDrill\pipeline\.venv\Scripts\python.exe d:\SinoDrill\pipeline\scripts\build_packs.py

# 2. 重新切分供 Google AGY (4 Hydrogen) 批量精洗的任务包（10 批）
d:\SinoDrill\pipeline\.venv\Scripts\python.exe d:\SinoDrill\pipeline\scripts\prepare_agy_tasks.py

# 3. 执行全量 Draft 2020-12 Schema + 7 项领域不变量硬校验
d:\SinoDrill\pipeline\.venv\Scripts\python.exe d:\SinoDrill\pipeline\scripts\validate_packs.py
```
