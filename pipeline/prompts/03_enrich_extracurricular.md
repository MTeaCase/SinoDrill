# SinoDrill 课外古文例句精选与结构化清洗规范（Direction B · 专供 Google AGY / 4 Hydrogen）

## 任务目标
读取 `pipeline/work/tasks_extra/extra_batch_XXX.json` 中待补齐课外例句的词条、义项及开源平行语料候选句（来自 MIT 协议 `NiuTrans/Classical-Modern`），为每个 `senses_needing_extra[]` 精选 **1–2 条**最贴合该义项的课外古文例句，严格遵循 `public/schema/sentences.schema.json` 输出到：

```text
pipeline/work/enriched_extra/extra_batch_XXX.json
```

本批产出的课外例句将直接支撑 SinoDrill 的**「同字异句辨析（1 课内 + 1 课外）」**题型，并补齐 `review_queue.json` 中尚无例句的零句义项（如 `s_huan_60a3_03`、`s_jie_89e3_05`）。

---

## 铁律（违反任意一条将被自动校验脚本打回）

1. **严禁编造或改写古文原句（Zero Hallucination）**：
   - 每一条输出到 `sentences[]` 的 `text` 必须 **逐字原样（verbatim）** 来自同一 `entry_id` 下的 `candidate_pairs[].text`。
   - **严禁**删减、增补、改写标点或字符，**严禁**凭空编造古文例句。
   - 若某罕见义项在本词条的 `candidate_pairs[]` 中确实没有语境完全匹配的句子，**宁缺毋滥，直接跳过该义项**（在回复摘要中列出跳过的 `sense_id` 即可），绝不可硬凑错义例句。
2. **课外来源字段强约束（`source`）**：
   - `source.is_textbook` **必须** 为 `false`。
   - `source.textbook_volume` **必须** 为 `null`。
   - `source.work` 填对应候选句的 `source_work`（不含书名号，如 `史记·廉颇蔺相如列传`、`左传·僖公七年`、`世说新语·德行`）。
   - `source.author` 与 `source.dynasty` 确知则填规范中文名/朝代，否则填 `null`。
3. **精确 Unicode 码位半开区间（`target_span`）**：
   - `target_span` 为 `[start, end)`（0-based Unicode code-point index），必须满足 `text[start:end] == char`。
   - 若 `char` 在句中出现多次，务必核对候选句提供的 `target_indices`，选中**真正体现该 `sense_id` 义项**的那一次出现位置。
4. **译文质量（`translation`）**：
   - 参考 `candidate_pairs[].modern_translation`，润色为简洁、准确、符合中国大陆中高考阅卷口径的现代汉语译文，确保译文明确体现目标义项 `gloss`。
5. **中国大陆普通话审音与 TTS 破读双字段（`context_pinyin` + `tts_text`）**：
   - 严格遵循 `pipeline/curriculum/mainland_pronunciation_overrides.json`（及每条任务的 `mainland_pronunciation_hits`），以中国大陆《普通话异读词审音表》与统编版教材为唯一标准，**严禁使用台湾旧审音**（如“骑”统读 `qí`、“从容”读 `cóng róng`、“阿房”读 `ē páng`）。
   - 当目标字或句中其他字存在**破读、通假字或易错多音字**时：
     - 在 `context_pinyin[]` 中精确标注 0-based `index`、`char`（必须满足 `text[index] == char`）、带声调 `pinyin` 与简短 `note`（如 `通假：说→悦`、`破读：乘，量词，读 shèng`）；
     - 在 `tts_text` 中将对应位置的破读/通假字替换为同音常用字（如 `说→悦`、`乘→胜`、`遗→卫`、`数→硕`、`食→饲`），供系统 TTS 正确朗读。
   - 若句中无破读/通假字：`context_pinyin` **必须** 为 `[]`，且 `tts_text` **必须严格等于 `text`**。
6. **唯一 ID 与标签规范**：
   - `sentence_id` 使用任务中提供的 `suggested_sentence_id_prefix` 加两位序号（`01`、`02`），例如 `sent_ai_7231_02_ex01`，确保符合 `^sent_[a-z0-9_]+$` 且不与现有课内句冲突。
   - `audio_key` 严格等于 `sentence_id`。
   - `stage_tags` 从对应义项的 `stage_tags` 继承（仅保留学段/考纲标签，如 `junior`、`junior_core`、`zhongkao_core`、`senior`、`senior_core`、`gaokao_120`、`xuci_18`；**不要**填入教材册次标签如 `hs_req1`、`g8a`）。
   - `grammar_tags` 仅使用小写下划线标识符（`^[a-z][a-z0-9_]*$`，如 `gujin_yiyi`、`tongjia`、`shidong`、`yidong`、`ming_zuo_dong`），无则填 `[]`。
   - `verified` 填 `true`。

---

## 选句优先级策略

1. **优先保底 `zero_sentences` 义项**：凡 `need_reasons` 含 `"zero_sentences"` 的义项，务必仔细核对全部候选句，力争选出 **2 条**精准例句。
2. **优先补齐 `zero_extra` 与 `lt_2_sentences` 义项**：每个需补齐的义项选出 **1–2 条**语境清晰、无歧义、长度适中（约 10–35 字）的先秦两汉唐宋散文佳句。
3. **跨典籍多样性**：同一词条下不同义项尽量分散选自不同典籍（如《史记》《左传》《战国策》《孟子》《韩非子》《资治通鉴》《世说新语》《吕氏春秋》等），避免重复使用同一句（同一 `entry_id` 下两条不同义项不应复用同一 `text`，除非确实分别指向句中不同位置的同一字）。

---

## 输出文件格式（整文件直接通过 `public/schema/sentences.schema.json` 校验）

将结果写入 `pipeline/work/enriched_extra/extra_batch_XXX.json`，顶层**不得包含 Schema 之外的额外字段**：

```json
{
  "schema_version": 1,
  "shard_id": "extra_batch_001",
  "sentences": [
    {
      "sentence_id": "sent_ai_7231_02_ex01",
      "entry_id": "e_ai_7231",
      "sense_id": "s_ai_7231_02",
      "text": "逐字原样来自 candidate_pairs[].text 的古文原句。",
      "target_span": [3, 4],
      "translation": "准确、简明的大陆考纲口径现代汉语译文。",
      "source": {
        "work": "史记·廉颇蔺相如列传",
        "author": "司马迁",
        "dynasty": "汉",
        "textbook_volume": null,
        "is_textbook": false
      },
      "stage_tags": ["junior", "junior_core", "senior", "senior_core"],
      "grammar_tags": [],
      "context_pinyin": [],
      "tts_text": "逐字原样来自 candidate_pairs[].text 的古文原句。",
      "audio_key": "sent_ai_7231_02_ex01",
      "verified": true
    }
  ]
}
```

> **处理完本批后**：请向用户简短汇报本批共写入多少条课外例句、覆盖了多少个 `sense_id`，以及（如有）因候选语料无贴合语境而跳过的 `sense_id` 列表。
