# SinoDrill v1.3.0 中高考专项题库精洗规范（采分点翻译 + 古代文化常识｜专供 Google AGY / 4 Hydrogen）

## 任务总览

本任务为按需下载专项包 **`extra-exam-v2`**（`min_app_version: "1.3.0"`）生产两类高质量大陆统编版中高考专项题库：

1. **任务一：文言采分点翻译（`translation_drills`）**
   - 输入目录：`pipeline/work/tasks_v130_trans/trans_drill_batch_001.json` ~ `trans_drill_batch_010.json`（共 10 批，每批 25 题，总计 250 题：课内 150 题 + 课外史传/诸子 100 题）
   - 输出目录：`pipeline/work/enriched_v130_trans/trans_drill_batch_XXX.json`
   - 对齐契约：`public/schema/translation_drills.schema.json`
2. **任务二：古代文化常识学习与专项刷题（`culture_drills`）**
   - 输入目录：`pipeline/work/tasks_v130_culture/culture_batch_001.json` ~ `culture_batch_010.json`（共 10 批，每批 25 题，总计 250 题：初中 90 题 + 高中 160 题；`concept_choice` 165 题 + `error_spot` 85 题）
   - 输出目录：`pipeline/work/enriched_v130_culture/culture_batch_XXX.json`
   - 对齐契约：`public/schema/culture_drills.schema.json`

---

## 通用红线（违反将导致构建或 Schema 校验失败）

1. **大陆普通话审音唯一标准**：
   - 严格遵循 `pipeline/curriculum/mainland_pronunciation_overrides.json`（中国大陆统编版教材审定读音，如 `说=yuè`、`骑=qí`、`阿房=ē páng`、`斜=xié`、`衰=shuāi`、`跽=jì`、`酾=shī`、`稽首=qǐ shǒu`、`吐哺=tǔ bǔ`、`句读=jù dòu`），**严禁使用台湾旧审音**。
2. **Unicode 码位零偏差（0-based 半开区间 `[start, end)`）**：
   - `translation_drills`：`scoring_points[].span` 与 `context_pinyin[].index` **全部基于 `source_text` 逐字（含标点）从 0 计数**，必须精确满足 `source_text[start:end] == term` 与 `source_text[index:index+len(char)] == char`。
   - `culture_drills`：
     - 若 `context_sentence` 非 `null`：`highlight_span`（非 `null` 时）与 `context_pinyin[].index` **全部基于 `context_sentence` 从 0 计数**，且 `tts_text` 基于 `context_sentence`。
     - 若 `context_sentence` 为 `null`：`highlight_span` **必须为 `null`**，`context_pinyin[].index` **基于 `term` 从 0 计数**，`tts_text` 基于 `term`。
3. **严格遵守 Schema 字段白名单（`additionalProperties: false`）**：
   - 不得输出任何未在对应 `.schema.json` 中声明的多余字段（如不要把输入任务里的 `reference_translation_hint`、`context_pinyin_hint`、`tts_text_hint` 照搬到输出 `drills[]` 中）。
4. **中学生友好、去黑话中文表达**：
   - 所有 `note`、`summary`、`explanation`、`item_note`、`mnemonic_tip` 必须用**清晰平实的现代汉语大白话**写给初高中生看，直接讲透得分点、误区与记忆法，避免堆砌晦涩的古文字学或学术黑话。
5. **严禁伪造古文引文**：
   - `translation_drills.source_text` 绝对不可改动；`culture_drills.context_sentence` 只能引用真实存在的课内或经典古文原句，无把握时宁可填 `null`，绝不编造假古文。

---

## 任务一：文言采分点翻译精洗细则（`tasks_v130_trans` → `enriched_v130_trans`）

### 1. 绝对不可篡改字段
- `drill_id`、`source_text`、`source`、`stage_tags`、`audio_key` **必须与输入任务逐字一致**！
- **严禁改写 `source_text` 中的任何一个字或标点**。

### 2. 需精洗/补全字段
- **`reference_translation`**（完整流畅的现代汉语参考译文）：
  - 紧扣直译为主、意译为辅的中高考阅卷标准，将 `source_text` 中的每个采分点译到位；
  - 若输入 `reference_translation_hint` 为整段译文，必须**精准裁剪并润色为仅对应 `source_text` 本句的译文**，不夹杂上下句多余内容。
- **`scoring_points`**（**2–4 个**中高考核心采分点，按 `span[0]` 严格升序排列且**绝对不可重叠**）：
  - `point_id`：依次编号为 `"sp_1"`、`"sp_2"`、`"sp_3"`（最多 `"sp_4"`），匹配 `^sp_[0-9]+$`；
  - `span`：`[start, end)`，基于 `source_text` 的 0-based Unicode 码位；
  - `term`：必须精确等于 `source_text[start:end]`；
  - `point_type`：严格从以下 7 个枚举值中选择：
    - `shici`（重点实词）
    - `xuci`（常见虚词）
    - `huoyong`（词类活用：名作动、名作状、使动、意动等）
    - `jushi`（特殊句式：判断、被动、倒装、省略、固定句式）
    - `gujin`（古今异义）
    - `tongjia`（通假字）
    - `pianyi`（偏义复词）
  - `correct_translation`：简洁精准的阅卷标准采分译法（一般 2–12 字，如 `"打洞"`、`"从通道（钻进去）"`、`"用来"`）；
  - `distractors`：**恰好 3 个**互不相同、且**均不等于 `correct_translation`** 的高迷惑度错译（典型陷阱：以今律古、选错多义项、漏译词类活用、未调整倒装/被动语序）；
  - `note`：简明采分点拨（≤ 45 字，直白说明为什么这样译、避开什么坑）。
- **`difficulty`**：`1`（初中基础/常见实词）、`2`（标准中考/高考难度）、`3`（含多处活用/特殊句式或课外较难语境）。
- **`context_pinyin`**：基于 `source_text` 的 0-based 索引，标注通假字、破读音、生僻字的大陆审定拼音（验证 `source_text[index:index+len(char)] == char`）；无特殊读音可填 `[]`。
- **`tts_text`**：基于 `source_text`（保留标点），有古音/破读时做大陆同音字替换；若 `context_pinyin` 为 `[]`，则 `tts_text` **必须等于 `source_text`**。
- **`verified`**：`true`。

### 3. 任务一输出 JSON 示例（写入 `pipeline/work/enriched_v130_trans/trans_drill_batch_001.json`）

```json
{
  "schema_version": 1,
  "batch_id": "trans_drill_batch_001",
  "enriched_by": "agy-4-hydrogen",
  "drills": [
    {
      "drill_id": "d_trans_lang_001",
      "source_text": "方欲行，转视积薪后，一狼洞其中，意将隧入以攻其后也。",
      "reference_translation": "正要离开，转身看柴草堆后面，只见另一只狼正在柴草堆里打洞，打算从通道钻进去来攻击他的背后。",
      "scoring_points": [
        {
          "point_id": "sp_1",
          "span": [0, 1],
          "term": "方",
          "point_type": "shici",
          "correct_translation": "正、刚刚",
          "distractors": ["方向", "才、于是", "将要"],
          "note": "“方”在这里作时间副词，表示“正、正要”，不要误译成“方向”或“才”。"
        },
        {
          "point_id": "sp_2",
          "span": [12, 13],
          "term": "洞",
          "point_type": "huoyong",
          "correct_translation": "打洞、挖洞",
          "distractors": ["洞穴", "透彻了解", "躲进洞里"],
          "note": "名词作动词，后接“其中”表示在柴草堆里“打洞”，漏掉动作义会扣分。"
        },
        {
          "point_id": "sp_3",
          "span": [18, 19],
          "term": "隧",
          "point_type": "huoyong",
          "correct_translation": "从通道（钻进去）",
          "distractors": ["隧道", "偷偷地", "迅速地"],
          "note": "名词作状语修饰“入”，译为“从通道”，切忌直接翻成名词“隧道”。"
        }
      ],
      "source": {
        "work": "狼",
        "author": "蒲松龄",
        "dynasty": "清",
        "textbook_volume": "g7a",
        "is_textbook": true
      },
      "stage_tags": ["junior", "zhongkao_core", "g7a"],
      "difficulty": 2,
      "context_pinyin": [],
      "tts_text": "方欲行，转视积薪后，一狼洞其中，意将隧入以攻其后也。",
      "audio_key": "d_trans_lang_001",
      "verified": true
    }
  ]
}
```

---

## 任务二：古代文化常识精洗细则（`tasks_v130_culture` → `enriched_v130_culture`）

### 1. 绝对不可篡改字段
- `drill_id`、`subtype`、`category`、`term`、`source`、`stage_tags`、`audio_key` **必须与输入任务逐字一致**！

### 2. 需精洗/补全字段
- **`summary`**（文化常识学习卡片精炼定义，用于「学」页展示）：
  - 1–2 句平实准确的百科式释义（30–90 字），直接讲清楚核心含义、适用朝代/场景及高频考点。
- **`prompt`**（清晰无歧义的题干）：
  - 当 `subtype == "concept_choice"`：考查学生对 `term` 核心含义的准确把握（如 `下列对古代文化常识“左迁”的解说，正确的一项是？`），4 个选项中 **1 正确、3 错误**；
  - 当 `subtype == "error_spot"`：仿照大陆中高考真题辨误题型（如 `下列关于古代文化常识“三公”的表述，不正确的一项是？`），4 个选项中 **1 错误（即 `is_correct: true`）、3 正确（`is_correct: false`）**！
  - 注意：在 `error_spot` 题型中，**设错项（`is_correct: true`）必须有明确硬伤**（如把右尊左卑说反、张冠李戴朝代、混淆官职职能、说错岁数或月相），另外 3 个正确表述必须 100% 史实无误。
- **`context_sentence`**（`string | null`）：
  - 若 `source.is_textbook == true` 或有确凿经典例句，优先填一句真实古文原句（不编造）；若为通史类常识且无特定单句，可填 `null`。
- **`highlight_span`**（`[start, end] | null`）：
  - 当 `context_sentence` 非 `null` 且句中直接出现该常识词或关键对应词时，填其 0-based 半开区间 `[start, end)`（`0 <= start < end <= len(context_sentence)`）；否则填 `null`；
  - 当 `context_sentence` 为 `null` 时，`highlight_span` **必须为 `null`**。
- **`options`**（恰好 4 项）：
  - `key` 严格按顺序为 `"A"`、`"B"`、`"C"`、`"D"`；
  - 4 个 `text` 必须互不相同，长度尽量均衡（避免“三短一长”暴露答案）；
  - **恰好 1 项 `is_correct: true`**，其余 3 项 `is_correct: false`；全批答案分布应均匀覆盖 A/B/C/D；
  - 每项必须带简明 `item_note`（≤ 45 字），直接说明该选项为何正确或错在何处。
- **`explanation`**：清晰通俗的整体解析（40–120 字），讲明核心史实与常见命题陷阱。
- **`mnemonic_tip`**：一句好记的速记口诀或对比提示（≤ 30 字，如 `“左贬右升，汉唐尚右，贬官称左迁。”`）。
- **`difficulty`**：`1`（高频必背常识）、`2`（中高考标准辨析）、`3`（易混淆制度/历法/礼制细节）。
- **`context_pinyin`**：
  - 当 `context_sentence` 非 `null` 时，索引基于 `context_sentence`；当 `context_sentence` 为 `null` 时，索引基于 `term`；
  - 为生僻字、古音字注大陆审定拼音（如 `稽`→`qǐ`、`跽`→`jì`、`卺`→`jǐn`、`耄耋`→`mào dié`、`读`→`dòu`、`骖`→`cān`）；无特殊读音填 `[]`。
- **`tts_text`**：基准文本为 `context_sentence`（非 `null` 时）或 `term`（`context_sentence` 为 `null` 时）；若 `context_pinyin` 为 `[]`，则 `tts_text` **必须等于该基准文本**。
- **`verified`**：`true`。

### 3. 任务二输出 JSON 示例（写入 `pipeline/work/enriched_v130_culture/culture_batch_001.json`）

```json
{
  "schema_version": 1,
  "batch_id": "culture_batch_001",
  "enriched_by": "agy-4-hydrogen",
  "drills": [
    {
      "drill_id": "d_cult_off_zuoqian",
      "subtype": "error_spot",
      "category": "official",
      "term": "左迁",
      "summary": "古代称官员降职或贬官为“左迁”。因汉代以后官场大多以右为尊、以左为卑，故调往低级官职或偏远地区叫“左迁”，升官则称“右迁”。",
      "prompt": "下列关于古代官职变动常识“左迁”的表述，不正确的一项是？",
      "context_sentence": "闻王昌龄左迁龙标遥有此寄。",
      "highlight_span": [4, 6],
      "options": [
        {
          "key": "A",
          "text": "“左迁”指官员被降职或贬往偏远地方任职。",
          "is_correct": false,
          "item_note": "正确。左迁即贬官降职，如王昌龄被贬为龙标尉。"
        },
        {
          "key": "B",
          "text": "古人以左为尊、以右为卑，因此称提拔升官为“左迁”。",
          "is_correct": true,
          "item_note": "错误！汉代以后官制多以右为尊、以左为卑，左迁是降职而非升官。"
        },
        {
          "key": "C",
          "text": "古诗文中常见的“谪”“贬”“放”也多与降职流放有关。",
          "is_correct": false,
          "item_note": "正确。如《岳阳楼记》“滕子京谪守巴陵郡”即指贬官。"
        },
        {
          "key": "D",
          "text": "与“左迁”相对，古代有时将官员升职称为“右迁”。",
          "is_correct": false,
          "item_note": "正确。右尊左卑，故“右迁”表示升迁。"
        }
      ],
      "explanation": "我国汉唐官制通行“尚右”传统，以右为尊、以左为卑，所以降低官职称为“左迁”或“左转”，升职才称“右迁”。B 项把尊卑方向和升降含义正好说反了。",
      "mnemonic_tip": "右尊左卑记心间：左迁是贬官，右迁是升官。",
      "source": {
        "work": "闻王昌龄左迁龙标遥有此寄",
        "author": "李白",
        "dynasty": "唐",
        "textbook_volume": null,
        "is_textbook": false
      },
      "stage_tags": ["junior", "zhongkao_core"],
      "difficulty": 1,
      "context_pinyin": [],
      "tts_text": "闻王昌龄左迁龙标遥有此寄。",
      "audio_key": "d_cult_off_zuoqian",
      "verified": true
    }
  ]
}
```

---

## 编译打包与硬校验命令

每完成若干批（或全部 10 批翻译 + 10 批文化常识）后，在仓库根目录运行：

```powershell
d:\SinoDrill\pipeline\.venv\Scripts\python.exe d:\SinoDrill\pipeline\scripts\build_extra_exam_v2.py
d:\SinoDrill\pipeline\.venv\Scripts\python.exe d:\SinoDrill\pipeline\scripts\validate_packs.py
```

`build_extra_exam_v2.py` 会自动完成：
1. 对所有 `trans_drill_batch_*.json` 核验 `source_text` 未篡改、`source_text[start:end] == term`、采分点按序无重叠、3 个干扰项去重且不等于 `correct_translation`、以及 `context_pinyin` 偏移与大陆审音；
2. 对所有 `culture_batch_*.json` 核验 4 个选项 `A/B/C/D` 去重且恰好 1 项 `is_correct == true`、`highlight_span` 合法边界、以及 `context_pinyin` 偏移与大陆审音；
3. 调用 `PronunciationEngine` 兜底补全缺失的 `context_pinyin`/`tts_text` 并拦截台湾旧审音；
4. 编译输出 `public/packs/extra-exam-v2/`（`manifest.json`、`wordbooks.json`、`translation_drills.json`、`culture_drills.json`），执行 Draft 2020-12 JSON Schema 校验，并自动更新 `public/packs/registry.json`。
