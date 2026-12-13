# SinoDrill v1.2 中高考专项题库精洗规范（文言断句 + 名句情景默写｜专供 Google AGY / 4 Hydrogen）

## 任务总览

本任务为按需下载专项包 **`extra-exam-v1`** 生产两类高质量大陆统编版中高考专项训练题库：

1. **任务一：文言断句（`punctuation_drills`）**
   - 输入目录：`pipeline/work/tasks_v12_punct/punct_batch_001.json` ~ `punct_batch_010.json`（共 10 批，每批 25 题，总计 250 题：课内 120 题 + 课外史传 130 题）
   - 输出目录：`pipeline/work/enriched_v12_punct/punct_batch_XXX.json`
   - 对齐契约：`public/schema/punctuation_drills.schema.json`
2. **任务二：初高中必背古诗文名句情景默写（`dictation_drills`）**
   - 输入目录：`pipeline/work/tasks_v12_dictation/dict_batch_001.json` ~ `dict_batch_012.json`（共 12 批，每批 25 题，总计 300 题：必背文言文 + 必背古诗词）
   - 输出目录：`pipeline/work/enriched_v12_dictation/dict_batch_XXX.json`
   - 对齐契约：`public/schema/dictation_drills.schema.json`

---

## 通用红线（违反将导致校验失败）

1. **大陆普通话审音唯一标准**：
   - 严格遵循 `pipeline/curriculum/mainland_pronunciation_overrides.json`（统编版审定读音，如 `说=yuè`、`骑=qí`、`阿房=ē páng`、`斜=xié`、`衰=shuāi`），严禁台湾旧审音。
2. **Unicode 码位零偏差（0-based 半开区间 `[start, end)`）**：
   - `punctuation_drills` 的 `clue_spans[].span` 和 `context_pinyin[].index` **全部基于 `raw_text`（无标点原文）计数**！
   - `dictation_drills` 的 `error_prone_blanks[].span` 和 `context_pinyin[].index` **全部基于 `quote_text`（带标点原文）计数**！
3. **严格遵守 Schema 字段白名单（`additionalProperties: false`）**：
   - 不得输出未在 Schema 中声明的多余字段（例如 `clue_spans` 中**不要**写 `surface`，只写 `span`/`label`/`explanation`）。

---

## 任务一：文言断句精洗细则（`tasks_v12_punct` → `enriched_v12_punct`）

### 1. 绝对不可篡改字段
- `drill_id`、`raw_text`、`punctuated_text`、`break_indices`、`source`、`stage_tags`、`audio_key` **必须与输入任务逐字一致**！
- `raw_text` 与 `break_indices` 已由 Python 从权威原文确定性计算完成，**严禁改写原文、增删字符或擅自改动 `break_indices`**。

### 2. 需精洗/补全字段
- **`candidate_slots`**（新高考 A–H 涂卡槽位数组）：
  - 在输入 `suggested_candidate_slots` 基础上优化，总个数为 **6–8 个**，严格递增、去重，所有值在 `1 .. len(raw_text)-1` 之间；
  - **硬约束**：必须是 `break_indices` 的超集（`set(break_indices) <= set(candidate_slots)`）；
  - 干扰槽位优先设在易误断的伪断点（如 `之`/`而`/`于`/`以`/`为`/`其` 前后、主谓或动宾之间）。
- **`acceptable_extra_breaks`**（可选次优停顿，默认 `[]`）：
  - 仅在古汉语语法上确实允许的次要停顿处填写（如较长主语后、长句中连词 `而`/`则` 前）；
  - 必须与 `break_indices` **完全不相交**，且每个值在 `1 .. len(raw_text)-1` 内、严格递增。无明显次优停顿时保持 `[]`。
- **`clue_spans`**（1–4 条断句抓手标注）：
  - 每条严格只含 `span`（`[start, end)`，指向 **`raw_text`**）、`label`、`explanation` 三个字段；
  - `label` 使用统编版教学规范标签：`对话标志`、`句末语气词`、`发语词`、`虚词衔接`、`对偶排比`、`主语切换`、`固定句式`；
  - `explanation` 简明扼要（≤ 40 字），点明该标志词如何帮助断句（前断还是后断）。
- **`translation`**：
  - 精准流畅的现代汉语直译；若输入 `translation_hint` 为整段译文，请**精准裁剪并润色为仅对应 `punctuated_text` 本句的译文**。
- **`difficulty`**：`1`（基础，2 处断句或短句）/ `2`（标准中高考）/ `3`（进阶，4–5 处断句或语境较复杂）。
- **`context_pinyin`**：基于 **`raw_text`** 的 0-based 索引，为通假字、破读音、生僻字注大陆审定拼音（验证 `raw_text[index] == char`）；无特殊读音可为 `[]`。
- **`tts_text`**：基于 **`punctuated_text`**（保留标点以保证朗读自然停顿）并做大陆古音同音字替换；若无特殊读音可与 `punctuated_text` 一致。
- **`verified`**：`true`。

### 3. 任务一输出 JSON 示例（写入 `pipeline/work/enriched_v12_punct/punct_batch_001.json`）

```json
{
  "schema_version": 1,
  "batch_id": "punct_batch_001",
  "enriched_by": "agy-4-hydrogen",
  "drills": [
    {
      "drill_id": "d_punct_lunyu_001",
      "raw_text": "学而时习之不亦说乎有朋自远方来不亦乐乎",
      "punctuated_text": "学而时习之，不亦说乎？有朋自远方来，不亦乐乎？",
      "break_indices": [5, 9, 15],
      "acceptable_extra_breaks": [],
      "candidate_slots": [2, 5, 9, 11, 15, 17],
      "clue_spans": [
        {
          "span": [8, 9],
          "label": "句末语气词",
          "explanation": "“乎”为反问句末语气词，其后应断开。"
        },
        {
          "span": [5, 9],
          "label": "固定句式",
          "explanation": "“不亦……乎”为固定反问句式，前后对称成句。"
        }
      ],
      "translation": "学习后按时温习它，不也是很愉快的事吗？有志同道合的朋友从远方来，不也是很快乐的事吗？",
      "source": {
        "work": "《论语》十二章",
        "author": "孔子及其弟子",
        "dynasty": "春秋",
        "textbook_volume": "g7a",
        "is_textbook": true
      },
      "stage_tags": ["junior", "zhongkao_core", "g7a"],
      "difficulty": 1,
      "context_pinyin": [
        {
          "index": 7,
          "char": "说",
          "pinyin": "yuè",
          "note": "同“悦”，愉快"
        }
      ],
      "tts_text": "学而时习之，不亦悦乎？有朋自远方来，不亦乐乎？",
      "audio_key": "d_punct_lunyu_001",
      "verified": true
    }
  ]
}
```

---

## 任务二：名句情景默写精洗细则（`tasks_v12_dictation` → `enriched_v12_dictation`）

### 1. 绝对不可篡改字段
- `drill_id`、`genre`、`quote_text`、`source`、`stage_tags`、`audio_key` **必须与输入任务逐字一致**！
- **严禁改写 `quote_text` 中的任何一个字或标点**（所有课内名句均已与统编版教材原文逐字校验对齐）。

### 2. 需精洗/补全字段
- **`scenario_prompt`**（大陆中高考真题风格理解性情景默写题干）：
  - 明确点出篇名与作者（如 `在《登高》中，杜甫用“______，______”两句……`），确保全卷语境下答案**唯一确定**；
  - 题干中用下划线占位符（如 `“______，______”`）标示默写句数；
  - **严禁泄题**：不得在题干中直接照抄 `quote_text` 里的原词原句（可用现代汉语转述意象、手法、哲理或情感转折）。
- **`error_prone_blanks`**（2–4 个真实中高考高频易错字，按 `span[0]` 严格升序排列）：
  - `span`：`[start, end)`，基于 **`quote_text`** 的 0-based Unicode 码位，**必须精确满足 `quote_text[start:end] == char`**；
  - `char`：优先选 1 个真实易写错的字（同音混淆、形近误写、通假古字、生僻字，如 `尊`/`惘`/`锲`/`跂`/`箫`/`嬴`/`赢`/`须臾`/`沧`/`苍`）；
  - `distractors`：**3 个**高迷惑度同音/形近干扰字，去重、不含标点、**严禁包含 `char` 本身**；
  - `tip`：精炼的字形/字源/义项辨析口诀（≤ 35 字），帮助学生彻底记住正字。
- **`translation`**：精准流畅的现代汉语译文，仅对应 `quote_text` 本句。
- **`difficulty`**：`1`（高频必拿分）/ `2`（标准理解性默写）/ `3`（含生僻字/通假字/多处易错字）。
- **`context_pinyin`**：基于 **`quote_text`** 的 0-based 索引（验证 `quote_text[index] == char`），标注通假字、破读、易误读字的大陆审定拼音。
- **`tts_text`**：基于 `quote_text`，对古音/通假字做大陆审定同音字替换。
- **`verified`**：`true`。

### 3. 任务二输出 JSON 示例（写入 `pipeline/work/enriched_v12_dictation/dict_batch_001.json`）

```json
{
  "schema_version": 1,
  "batch_id": "dict_batch_001",
  "enriched_by": "agy-4-hydrogen",
  "drills": [
    {
      "drill_id": "d_dict_chibifu_001",
      "genre": "prose",
      "scenario_prompt": "在《赤壁赋》中，苏轼以“______，______，______，______？”四句勾勒曹操临江举杯、执矛吟诗的盖世豪情，并借此抒发英雄终逝之叹。",
      "quote_text": "酾酒临江，横槊赋诗，固一世之雄也，而今安在哉？",
      "error_prone_blanks": [
        {
          "span": [0, 1],
          "char": "酾",
          "distractors": ["筛", "洒", "酌"],
          "tip": "“酾”从酉丽声，本义滤酒、斟酒，切勿误作“筛”或“洒”。"
        },
        {
          "span": [6, 7],
          "char": "槊",
          "distractors": ["朔", "溯", "塑"],
          "tip": "“槊”从木朔声，指古代长矛；“朔”无木字底，表农历初一或北方。"
        }
      ],
      "translation": "面对大江斟酒，横执长矛吟诗，本来是一代的英雄啊，可如今又在哪里呢？",
      "source": {
        "work": "赤壁赋",
        "author": "苏轼",
        "dynasty": "北宋",
        "textbook_volume": "hs_req1",
        "is_textbook": true
      },
      "stage_tags": ["senior", "senior_core", "hs_req1"],
      "difficulty": 3,
      "context_pinyin": [
        {
          "index": 0,
          "char": "酾",
          "pinyin": "shī",
          "note": "斟酒，读 shī（不读 shāi）"
        },
        {
          "index": 6,
          "char": "槊",
          "pinyin": "shuò",
          "note": "长矛"
        }
      ],
      "tts_text": "师酒临江，横硕赋诗，固一世之雄也，而今安在哉？",
      "audio_key": "d_dict_chibifu_001",
      "verified": true
    }
  ]
}
```

> **提示**：上述示例中 `scenario_prompt` 如不想泄露后半句，可进一步写为：`在《赤壁赋》中，苏轼以“______，______，______，______？”四句勾勒曹操临江饮酒、执矛吟诗的盖世豪情并抒发英雄消逝之叹。`——凡出现在 `quote_text` 中的实词短语，均应尽量避免在 `scenario_prompt` 中原样出现。

---

## 编译打包与硬校验命令

每完成若干批（或全部 10 批断句 + 12 批默写）后，在仓库根目录运行：

```powershell
d:\SinoDrill\pipeline\.venv\Scripts\python.exe d:\SinoDrill\pipeline\scripts\build_extra_exam.py
d:\SinoDrill\pipeline\.venv\Scripts\python.exe d:\SinoDrill\pipeline\scripts\validate_packs.py
```

`build_extra_exam.py` 会自动完成：
1. 对所有 `punct_batch_*.json` 重新核验 `raw_text`、`break_indices`、`candidate_slots`、`acceptable_extra_breaks`、`clue_spans` 与 `context_pinyin` 偏移；
2. 对所有 `dict_batch_*.json` 重新核验 `quote_text`、`error_prone_blanks` 偏移/干扰项与 `context_pinyin` 偏移；
3. 调用 `PronunciationEngine` 兜底补全缺失的 `context_pinyin`/`tts_text` 并拦截台湾旧审音；
4. 编译输出 `public/packs/extra-exam-v1/`（`manifest.json`、`wordbooks.json`、`punctuation_drills.json`、`dictation_drills.json`），执行 Draft 2020-12 JSON Schema 校验，并自动更新 `public/packs/registry.json`。
