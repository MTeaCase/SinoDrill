# 4 Hydrogen 教研清洗任务：v1.2.1 课内例句白话译文精修（997 条）

## 背景与目标
`public/packs/core-exam-v1/sentences_*.json` 中有 997 条课内反推例句的 `translation` 字段目前保存的是课下注释摘录（例如：`（归园田居·其一）爱：喜爱；性本爱丘山`），并非完整的现代汉语白话译文。

你的任务是逐批读取 `pipeline/work/tasks_v121_trans/trans_batch_001.json` 至 `trans_batch_010.json`，为每条 `sentence_id` 写出**准确、通顺、符合中国大陆统编版中小学语文教材标准**的整句现代汉语白话译文，输出到 `pipeline/work/enriched_v121_trans/trans_batch_XXX.json`。

## 严格约束
1. **忠实于目标义项 (`target_gloss`)**：译文中对应 `target_char`（由 `target_span` 定位）的翻译必须准确体现 `target_gloss`，严禁翻译成该字的其他义项。
2. **必须是完整流畅的白话句子**：
   - 严禁保留 `（篇名）`、`字：释义；`、`同“X”` 等笔记体前缀；
   - 原句较短（如四字句 `起不相爱。`）时，可自然补全省略主语（用圆括号标注，如 `（祸乱）起源于人与人之间不相爱护。`），保持中学生一眼能懂。
3. **禁止编造与篡改**：不要修改 `sentence_id`、`text` 或原句语义；严格按 `legacy_note` 与课内上下文核准翻译。
4. **严格 JSON 格式**：每个输出文件仅包含：
```json
{
  "batch_id": "trans_batch_001",
  "items": [
    {
      "sentence_id": "sent_ai_7231_02_002",
      "translation": "喜爱自己的孩子，选择老师来教导他。"
    }
  ]
}
```
5. **条数 100% 对齐**：输出 `items` 的长度与 `sentence_id` 集合必须与输入批次完全一致，且 `translation` 不可为空、不可再以 `（` 开头。
