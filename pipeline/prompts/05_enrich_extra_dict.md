# SinoDrill 课文实有 2,570 非核心单字白话释义精洗规范（专供 Google AGY / 4 Hydrogen）

## 任务目标
逐批读取 `pipeline/work/tasks_extra_dict/ed_batch_001.json` ~ `ed_batch_026.json`（按 101 篇初高中统编版课文正文出现频次从高到低排序，共 2,570 字，含 2,139 个《说文》字与 431 个《说文》未收的后起/常用字），为每个字补齐**大陆规范简体现代白话释义**，输出至 `pipeline/work/enriched_extra_dict/ed_batch_XXX.json`。

本任务用于**课文精读“点字即查”与全库词典检索**（`wordbook_ids = []`，不参与 FSRS 考纲刷题），追求**简洁、准确、中学生一眼看懂**。

---

## 清洗规则

1. **大陆普通话审音唯一标准**：
   - `pinyin` 严格使用带声调的大陆普通话拼音（如 `yuè`、`qí`、`ē`），严禁台湾旧审音；参考 `pipeline/curriculum/mainland_pronunciation_overrides.json`。
2. **现代白话古汉语义项（每字 1–3 条即可，精而不冗）**：
   - 第 1 条优先给该字在初高中古诗文中最常见或最贴合 `sample_contexts` 的核心义项；
   - 每条 `gloss` 用现代白话精简表述（≤ 14 字，如 `山谷，沟壑`、`飘落，纷纷扬扬`、`修补，修建`）；
   - `pos` 用简洁中文词性（`名词` / `动词` / `形容词` / `副词` / `代词` / `介词` / `连词` / `助词` / `数词` / `量词` / `叹词`）。
3. **一句话白话字源（`shuowen_plain` & `extension_summary`）**：
   - `shuowen_plain`：若输入有 `shuowen_raw`，用 1 句现代白话翻译《说文》本义与造字法（≤ 45 字，全部简体）；若 `in_shuowen: false`（431 个后起/常用字），简述其古诗文常用本义或异体关系（≤ 40 字）。
   - `extension_summary`：一句话串联“本义 → 古诗文常用引申义”（≤ 45 字，全部简体）。
4. **严禁篡改 `char`**：输出的 `char` 必须与输入完全一致；`trad_form` 保持 1 个规范繁体字。

---

## 输出 JSON 格式（写入 `pipeline/work/enriched_extra_dict/ed_batch_XXX.json`）

```json
{
  "batch_id": "ed_batch_001",
  "enriched_by": "agy-4-hydrogen",
  "entries": [
    {
      "char": "壑",
      "trad_form": "壑",
      "radical": "土",
      "shuowen_plain": "原指沟谷、深坑，后泛指山谷或溪谷。",
      "extension_summary": "由深沟、山谷引申为人心胸中的丘壑与气度。",
      "plain_senses": [
        {
          "pinyin": "hè",
          "pos": "名词",
          "gloss": "山谷，深沟",
          "grammar_tags": [],
          "mnemonic_tip": "如“千岩万壑”“林壑尤美”"
        }
      ]
    }
  ]
}
```

---

## 合入与校验命令
每洗完若干批（或全部 26 批）后，直接运行以下两条命令自动合入 `public/packs/extra-shuowen-dict-v1/`（版本号会自动升级为 `1.1.0`）并做全量硬校验：

```powershell
d:\SinoDrill\pipeline\.venv\Scripts\python.exe d:\SinoDrill\pipeline\scripts\build_extra_dict.py
d:\SinoDrill\pipeline\.venv\Scripts\python.exe d:\SinoDrill\pipeline\scripts\validate_packs.py
```
