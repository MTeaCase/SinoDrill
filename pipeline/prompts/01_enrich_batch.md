# SinoDrill 数据洗数与结构化补全规范（专供 Google AGY / 4 Hydrogen 批处理）

## 任务目标
读取 `pipeline/work/tasks/batch_XXX.json` 中的待清洗词条与事实底座上下文，严格遵守 `public/schema/entries.schema.json` 与 `public/schema/sentences.schema.json`，产出清洗、补全并对齐**中国大陆统编版初高中语文教材口径**的结构化 JSON，写入 `pipeline/work/enriched/batch_XXX.json`。

---

## 铁律（违反任意一条将被 `validate.py` 自动打回）

1. **严禁编造古文原句**：
   - 所有输出到 `sentences[]` 的 `text` 必须 **逐字原样** 来自输入 `tasks/batch_XXX.json` 中提供的 `candidate_sentences`（统编版课文原句、MIT 开源题库原句或 NiuTrans/古籍原句）。
   - 不允许改写标点之外的任意古文字符，不允许凭空补造“看起来像古文”的例句。
2. **中国大陆统编版与普通话审音唯一标准**：
   - 释义必须贴合中国大陆中高考阅卷口径（简洁、准确、无台湾方言或冗长训诂腔）；不整段照抄人教社教材课下注释原句，改写为等价精简考纲释义。
   - 读音严格执行 `pipeline/curriculum/mainland_pronunciation_overrides.json`：如“一骑红尘”读 `qí`、“阿房宫”读 `ē páng gōng`、“从容”读 `cóng róng`，**严禁输出台湾旧审音**。
3. **繁简分枝零污染（`trad_form` 强制标注）**：
   - 遇到简体合并多源繁体字（如 `发 ← 發/髮`、`后 ← 后/後`、`复 ← 復/複`、`游 ← 游/遊`、`说 ← 說/悅`、`钟 ← 鐘/鍾`、`干 ← 乾/幹/干`），必须拆分为独立的 `etymology_branches[]`，每个 `sense` 通过 `branch_id` 与 `trad_form` 精确归属。
4. **`target_span` 精确半开区间 `[start, end)`**：
   - `text[start:end]` 必须严格等于该词条 `char`（或明确标注的通假/异体字）。
5. **交互式“本义 → 引申义”图谱（`sense_graph`）**：
   - 必须是**有向无环图（DAG）**；
   - 根节点 `level: 0` 锚定《说文解字》本义；
   - 每个 `node.sense_id`（若非纯字源过渡虚节点）必须能在 `senses[]` 中找到；
   - 每条 `edge.relation` 用 4–12 字点明引申逻辑（如 `借代（器物→持器之人）`、`比喻引申`、`名作动`、`使动用法`、`通假`）。
6. **强迷惑干扰项与零多解（`extra_distractors` + `conflict_group`）**：
   - 每个义项提供 2–3 个高迷惑度的 `extra_distractors`（优先现代高频义/古今异义陷阱/同词性近境词义），用于义项较少的词条补足四选一选项。
   - **严禁干扰项与本义项或同字其他义项构成近义多解**；若同字下某两个义项在特定语境下易混淆，须给它们打上相同的 `conflict_group` 编号，避免客户端将它们同屏塞进同一道四选一。
7. **系统 TTS 破读音双字段（`context_pinyin` + `tts_text`）**：
   - 句中存在通假字或文言破读音时：
     - `context_pinyin` 精确标注该字在句中的 0-based `index`、`char`、大陆标准 `pinyin` 和简短 `note`；
     - `tts_text` 将该破读/通假字替换为同音常用字（如 `学而时习之，不亦说乎？` → `学而时习之，不亦悦乎？`），以便 Android/Web 系统 TTS 正确朗读；
   - 句中无破读/通假字时：`context_pinyin` 为 `[]`，`tts_text` 必须严格等于 `text`。

---

## 输出结构要求

输出 JSON 顶层格式：
```json
{
  "batch_id": "batch_001",
  "enriched_by": "agy-4-hydrogen",
  "entries": [ /* 符合 public/schema/entries.schema.json 的 entry 对象数组 */ ],
  "sentences": [ /* 符合 public/schema/sentences.schema.json 的 sentence 对象数组 */ ],
  "grammar_drills": [ /* 可选：从本批高频虚词/特殊句式衍生的专项题，符合 grammar_drills.schema.json */ ]
}
```
