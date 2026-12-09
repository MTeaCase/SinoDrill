# SinoDrill 统编版初中 6 册篇目与中考核心实词洗数规范（专供 Google AGY / 4 Hydrogen 批处理）

## 任务总览

本规范涵盖 **Direction A（中国大陆统编版初中语文 6 册 `g7a`–`g9b` + 中考独有高频核心实词扩充）** 的两类批处理任务：

1. **Task Set A1 — 初中 6 册文言精读篇目结构化**：
   - 输入：`pipeline/work/tasks_junior_passages/vol_g7a.json` .. `vol_g9b.json`（共 6 册）
   - 输出：`pipeline/work/enriched_junior_passages/vol_g7a.json` .. `vol_g9b.json`
   - 必须严格通过 `public/schema/passages.schema.json` 校验。

2. **Task Set A2 — 中考独有高频核心实词与例句结构化**：
   - 输入：`pipeline/work/tasks_junior_words/jh_batch_001.json` .. `jh_batch_00N.json`（索引见 `pipeline/work/tasks_junior_words/index.json`）
   - 输出：`pipeline/work/enriched_junior_words/jh_batch_001.json` .. `jh_batch_00N.json`
   - 必须严格通过 `public/schema/entries.schema.json` 与 `public/schema/sentences.schema.json` 校验。

---

## 全局铁律（违反任意一条将被离线校验器自动打回）

1. **中国大陆统编版教材与现行普通话审音唯一标准**：
   - 古文正字、篇目节选范围、分段与标点必须对齐**中国大陆人教社统编版初中语文教材**（例如：《北冥有鱼》仅节选至“亦若是则已矣”；《陈太丘与友期行》对话须补全双引号；《邹忌讽齐王纳谏》为“齐王”非“秦王”）。
   - 释义贴合中国大陆中考阅卷口径（简洁、准确、无台湾方言或冗长训诂腔）；**不整段照抄人教社课下注释原句**，须改写为等价精简的考纲释义。
   - 读音严格执行 `pipeline/curriculum/mainland_pronunciation_overrides.json`：如《木兰诗》“可汗”读 `kè hán`（TTS 替字“克寒”）、《论语》“不亦说乎”读 `yuè`（TTS 替字“悦”）、《桃花源记》“便要还家”读 `yāo`（TTS 替字“邀”）、《马说》“食马者”读 `sì`（TTS 替字“饲”）、《愚公移山》“始一反焉”读 `fǎn`（TTS 替字“返”）、《出师表》“以遗陛下”读 `wèi`（TTS 替字“卫”），**严禁输出台湾旧审音**。
2. **版权与合规红线**：
   - 古文原文均为 500–2500 年前公版作品（Public Domain），现代汉语译文、助记口诀、干扰项与注释释义均须由模型独立撰写，**严禁照抄任何受版权保护的第三方教辅或 CC BY-SA 词条 JSON**。
3. **Unicode 码点半开区间 `[start, end)` 零误差**：
   - 所有 `span`（篇目注释）与 `target_span`（例句高亮）均以 Python / Unicode code-point 索引计数（0-based，左闭右开）。
   - 必须严格满足：`text[start:end] == surface`（篇目注释）及 `text[start:end] == entry.char`（例句）。
4. **系统 TTS 破读音双字段（`context_pinyin` + `tts_text`）**：
   - 句中或段落中存在通假字或文言破读音时：
     - `sentences[].context_pinyin` 精确标注 0-based `index`、`char`、大陆标准 `pinyin` 与简短 `note`；
     - `tts_text` 将破读/通假字替换为同音常用字（仅用于系统 TTS 朗读，不作视觉展示）；
   - 无破读/通假字时：`context_pinyin` 必须为 `[]`，`tts_text` 必须严格等于 `text`。

---

## Task Set A1 细则：初中 6 册篇目（`enriched_junior_passages/vol_*.json`）

### 处理步骤
1. **核对并补全古文原文**：
   - 对 `text_match_status == "matched_public_domain_draft"` 的篇目：对照统编版教材逐字核对 `raw_paragraphs`，修正缺漏引号、错字与超纲节选，按统编版自然段切分为 `paragraphs[]`。
   - 对 `text_match_status == "needs_tongbian_text"` 的篇目（如《活板》《河中石兽》）：补全标准公版统编版教材原文并按自然段切分。
2. **逐段译文与 TTS**：
   - 每段提供流畅、忠实考纲的现代汉语 `translation`；
   - 提供 `tts_text`（若段落含破读/通假字则按规则替字，否则与 `text` 相同）与 `audio_key`（格式 `"{passage_id}_p{para_index:02d}"`）。
3. **高频考点精注 `annotations[]`**：
   - 每段标注所有中考核心实词、虚词、通假字、古今异义、词类活用与重点句式词项（建议每段 4–12 处，按 `span[0]` 升序排列且不重叠）；
   - `surface` 必须严格等于 `paragraph.text[span[0]:span[1]]`；
   - 若 `surface` 命中输入中的 `matched_entry_ids`（包含既有 `core-exam-v1` 147 词及本批新增中考词），必须填入对应 `entry_id`；若可唯一对应既有或本批义项，同步填入 `sense_id`，否则 `sense_id` 填 `null`；
   - 破读音、通假字或生僻字须填带声调 `pinyin`，其余可填 `null`；
   - `grammar_tags` 仅使用小写下划线标签（如 `tongjia`, `gujin_yiyi`, `cilei_huoyong`, `shidong`, `yidong`, `ming_zuo_dong`, `xuci_usage`, `panduanju`, `daozhuangju`, `shenglueju`）。

### 输出结构（严格符合 `public/schema/passages.schema.json`）
```json
{
  "schema_version": 1,
  "passages": [
    {
      "passage_id": "p_g7a_yongxue",
      "textbook_volume": "g7a",
      "stage": "junior",
      "title": "咏雪",
      "author": "刘义庆",
      "dynasty": "南朝宋",
      "unit_title": "第二单元",
      "background_note": "选自《世说新语·言语》，记述东晋谢安家庭咏雪雅集。",
      "paragraphs": [
        {
          "para_index": 0,
          "text": "...",
          "translation": "...",
          "tts_text": "...",
          "audio_key": "p_g7a_yongxue_p00",
          "annotations": [
            {
              "span": [4, 6],
              "surface": "内集",
              "sense_id": null,
              "entry_id": null,
              "gloss": "把家里人聚集在一起",
              "pinyin": null,
              "grammar_tags": ["gujin_yiyi"]
            }
          ]
        }
      ]
    }
  ]
}
```

---

## Task Set A2 细则：中考独有高频核心实词（`enriched_junior_words/jh_batch_XXX.json`）

### 处理步骤
1. **保持预填充主键不变**：
   - `entry_id`、`char`、`category`（`"shici"`）必须原样保留任务文件中的值；
   - `radical`、`shuowen_raw` 优先保留预填充的《说文解字》正本数据；
   - `seal_glyph_key`：若任务中 `has_seal_svg == true`，必须原样保留该 `seal_glyph_key`（如 `"U+6C60"`）；若 `has_seal_svg == false`，必须设为 `null`（严禁编造不存在的小篆键）。
2. **繁简分枝零污染（`etymology_branches[]`）**：
   - 检查任务中的 `multi_trad_candidates`（如 `余 ← 余/餘`、`云 ← 云/雲`、`舍 ← 舍/捨`、`尽 ← 盡/儘`、`向 ← 向/嚮`）。
   - 若中考常考义项分属不同繁体字源，必须拆分为多个 `etymology_branches[]`（`branch_id` 形如 `b_<slug>_<trad_hex>`），且每个 `sense` 的 `branch_id` 与 `trad_form` 严格一致；单源字设单个 branch（`b_<slug>_01`）。
3. **本义 → 引申义 DAG 图谱（`sense_graph`）**：
   - 每个 `branch` 的 `sense_graph` 必须为**有向无环图（DAG）**；
   - 根节点 `tier: 0`、`node_type: "root"` 锚定《说文解字》本义（若本义非中考考点，其 `sense_id` 可为 `null`）；
   - 其余节点 `tier` 为 `1..6`，`node_type` 取自 `["root", "extended", "borrowed", "grammaticalized"]`，非空 `sense_id` 必须存在于本词条 `senses[]` 中；
   - `edges[].relation` 必须取自 schema 枚举：`["extension", "metaphor", "metonymy", "specialization", "generalization", "grammaticalization", "loan", "causative"]`，并用 2–8 字中文 `label` 标明引申关系。
4. **义项与强迷惑干扰项（`senses[]`）**：
   - 每个实词覆盖 2–5 个统编版初中高频义项（`sense_id` 格式 `s_<pinyin>_<hex>_01`, `02`, ...）；
   - `stage_tags` 须包含 `"junior"`、`"junior_core"`、`"zhongkao_core"` 及具体册次标签（`"g7a"`..`"g9b"`）；
   - `gloss` 精炼至 14 字以内，适合四选一选项展示；`textbook_gloss_align` 给出统编版课下注释对齐口径；
   - 每个义项提供 2–3 个高迷惑度 `extra_distractors`（优先现代高频义、古今异义陷阱），**严禁与本义项或同字其他义项构成近义多解**；易混义项须打上相同 `conflict_group`（格式 `cg_<name>`）。
5. **统编版课文例句（`sentences[]`）**：
   - 每个 `sense_id` 至少配 1–2 条真实统编版初中（或经典公版古籍）例句，优先选用任务中 `candidate_sentences` 提供的统编版初中课文原句（**严禁编造古文例句**）；
   - `sentence_id` 格式 `sent_<pinyin>_<hex>_01_01`，`audio_key` 同 `sentence_id`；
   - 严格校验 `text[target_span[0]:target_span[1]] == entry.char`，并正确填写 `context_pinyin` 与 `tts_text`。

### 输出结构
```json
{
  "batch_id": "jh_batch_001",
  "enriched_by": "agy-4-hydrogen",
  "entries": [ /* 符合 public/schema/entries.schema.json 的 Entry 对象数组 */ ],
  "sentences": [ /* 符合 public/schema/sentences.schema.json 的 Sentence 对象数组 */ ]
}
```
