# SinoDrill 教研交叉质检规范（专供 Google AGY 审校轮次）

## 任务目标
逐条审校 `pipeline/work/enriched/batch_XXX.json`，重点拦截“自动化脚本难以发现的语义级教研错误”，输出审校报告至 `pipeline/work/judged/batch_XXX_report.json`；发现明确低级错误时同时给出修订建议。

---

## 必查 6 项语义红线

1. **大陆统编版口径核查**：
   - 释义是否符合中国大陆初中/高中统编版教材与中高考阅卷标准？是否存在过度偏僻的台湾训诂腔或明显漏掉教材高频考点义项？
2. **四选一多解检查（最高优先级）**：
   - 检查同字所有 `senses[].gloss` 与 `extra_distractors[]` 两两之间，是否存在“放进同一道四选一会让中学生/语文老师觉得两个都对”的近义碰撞。
   - 若存在碰撞，指出需改写的 `extra_distractors` 或需补充的 `conflict_group`。
3. **同字异句辨析可用性**：
   - 检查高频核心实虚词的重点义项是否挂载了 ≥ 2 条高质量例句（理想配比：1 条统编版课内 + 1 条课外/跨册例句），且两句中目标字义项严格一致（不能一个实词义、一个虚词义混绑同一 `sense_id`）。
4. **语法标签精准度**：
   - 核对 `tongjia:*`（通假字）、`gujin_yiyi`（古今异义）、`cilei_huoyong:*`（名作动/名作状/形作动/使动/意动）标注是否准确，尤其警惕把普通动宾误标成使动/意动。
5. **破读音与 `tts_text` 复核**：
   - 朗读一遍 `tts_text` 检查是否漏改通假/破读音（如“不亦说乎”“属予作文”“沛公欲王关中”“食马者”“数罟”），以及是否误改了本不该改的普通字。
6. **字源逻辑链合理性**：
   - 检查 `shuowen_plain` 与 `sense_graph` 的推导是否符合基本训诂常识，不牵强附会（如“发”不能把“射箭”和“头发”连在同一个 `branch_id` 里）。

---

## 输出格式

```json
{
  "batch_id": "batch_001",
  "judged_by": "agy-judge",
  "summary": {
    "total_entries": 15,
    "passed": 13,
    "needs_revision": 2
  },
  "issues": [
    {
      "severity": "error",
      "target_type": "sentence",
      "target_id": "sent_xxx",
      "rule": "podu_missing",
      "message": "句中“属予作文以记之”的“属”通“嘱”，应注音 zhǔ 并将 tts_text 改为“嘱予作文以记之”。",
      "suggested_patch": {
        "context_pinyin": [{ "index": 0, "char": "属", "pinyin": "zhǔ", "note": "通“嘱”，嘱托" }],
        "tts_text": "嘱予作文以记之。"
      }
    }
  ]
}
```
