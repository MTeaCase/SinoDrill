# SinoDrill 文言精练 — 网页端使用审查与 UI 逻辑优化清单

- **审查对象**：[https://sinodrill.zzlltt.xyz/](https://sinodrill.zzlltt.xyz/)（对应仓库 `web/` 与 `edge-functions/`）
- **实测环境**：桌面端 `1280×800`、默认视口 `640×661`、移动端 `390×844`
- **审查方式**：线上全流程交互实测 + 前端源码与队列/统计/主题逻辑核验

---

## 一、已发现的问题与使用痛点清单

### P0：严重功能缺陷与报错

1. **「题型三：虚词与特殊句式」在默认词书下点击后直接显示“已完成”（0 题）**
   - **现象**：首页默认选中「高考高频实词精讲（129词）」时，点击「题型三 虚词与特殊句式」（`/study?mode=grammar_drill`），直接弹出绿色对勾「本轮学习完成！当前词书/题库下暂无到期的待学或待复习项目」。
   - **原因定位**：[queries.ts](file:///d:/SinoDrill/web/src/db/queries.ts#L137-L245) 与 [quizEngine.ts](file:///d:/SinoDrill/web/src/core/quizEngine.ts#L175-L285)。`buildDailySessionQueue` 将 `entry_ids` 的 594 个实词义项全部排在 `drill_ids` 之前，先按 `dailyNewLimit`（默认 15）截取 `bucketC.slice(0, 15)`，**之后** `loadSessionQueue` 才按 `modeFilter === 'grammar_drill'` 过滤 `targetType === 'drill'`，导致前 15 个配额里没有任何语法题，过滤结果恒为空。同理，「题型二 同字异句辨析」也会受当日已截断配额影响而提前空队列。

2. **设置页检查 Android 最新版本每次必触发 CORS 报错**
   - **现象**：打开 `/settings` 或点击右上角版本号刷新时，控制台报错 `GET https://gitee.com/MTeaCase/SinoDrill/raw/main/app-version.json` 被 CORS 拦截（随后才回退至 CDN）。
   - **原因定位**：[androidRelease.ts](file:///d:/SinoDrill/web/src/core/androidRelease.ts#L18-L21) 将不带 `Access-Control-Allow-Origin` 响应头的 Gitee Raw 地址排在首位，导致浏览器端每次都先发起一次必定失败的跨域请求。

3. **刷题途中跳去查看字源再返回，当前队列与做题进度全部丢失**
   - **现象**：在 `/study` 点击底部「查看字源图谱」或「字源详情」前往 `/lexicon/:entryId`，点击返回回到 `/study` 后，题号 `cursor`、连对计数 `streakCount`、未提交题目的计时器与已生成队列全部重置，重新从第 1 题开始。
   - **原因定位**：[StudyPage.tsx](file:///d:/SinoDrill/web/src/pages/StudyPage.tsx#L61-L155) 将 `queue`、`cursor` 等状态仅保存在组件本地 `useState`，路由离开即销毁。

4. **统计页「近 7 日刷题量」UTC 与本地日期混用，清晨时段跨天错位**
   - **现象**：卡片标题标注「近 7 日刷题量（UTC 日期统计）」，与设置页、看板的北京时间（UTC+8）倒计时口径不一致；且北京时间 `00:00–08:00` 的练习会被统计到前一天。
   - **原因定位**：[StatsPage.tsx](file:///d:/SinoDrill/web/src/pages/StatsPage.tsx#L61-L68) 用本地时间 `d.getMonth() + 1 / d.getDate()` 生成柱状图日期标签，却用 UTC 日期 `d.toISOString().slice(0, 10)` 匹配 `reviewed_at`，造成标签与数据口径错位。

5. **扩展词典/课文点字收藏的生词在「一键专项复习」中被静默跳过**
   - **现象**：在课文精读或字源库收藏非考纲词（如《说文》全库词条）或无例句义项后，收藏夹总数增加，但「一键专项复习（N）」数量不变或仍为 0，且无任何原因说明。
   - **原因定位**：[queries.ts](file:///d:/SinoDrill/web/src/db/queries.ts#L993-L1014) 中的 `loadBookmarkReviewQueue` 直接 `continue` 跳过了 `wordbook_ids.length === 0` 或无例句的收藏条目。

6. **统计页「已掌握义项」总数在安装《说文》全库后会被严重稀释**
   - **原因定位**：[StatsPage.tsx](file:///d:/SinoDrill/web/src/pages/StatsPage.tsx#L43) 直接用 `db.senses.count()` 作为分母。一旦安装 `extra-shuowen-dict-v1`（+10,506 词条，不进入 FSRS 刷题队列），分母会从 `933` 暴涨至数万，导致掌握率骤降，违背「扩展词库与 FSRS 严格隔离」的设计原则。

7. **访问不存在或分册未安装的课文/词条 URL 时页面永久卡在“加载中”**
   - **原因定位**：[PassageReaderPage.tsx](file:///d:/SinoDrill/web/src/pages/PassageReaderPage.tsx#L238-L244) 与 [EntryDetailPage.tsx](file:///d:/SinoDrill/web/src/pages/EntryDetailPage.tsx#L157-L163) 未区分 `useLiveQuery` 的「查询尚未返回」与「查询返回 `undefined`（记录不存在/分册已卸载）」，会永远停留在无返回按钮的「正在加载…」。

---

### P1：核心刷题交互与顺手度痛点（`/study`）

8. **桌面端缺少键盘快捷键，且每题需要多点一次鼠标**
   - 实测 `1280×800` 下：选择题不支持 `1–4` / `A–D` 快捷选答案；提交后点击 FSRS 评分按钮（如「良好」）**只做选中不前进**，必须再点底部「下一题」，且 `Enter` / `Space` 均无法翻下一题。
   - 「全句盲写」输入框按 `Enter` 只会换行，不支持 `Ctrl+Enter` / `Cmd+Enter` 提交且无按键提示（[DictationDrillCard.tsx](file:///d:/SinoDrill/web/src/components/DictationDrillCard.tsx#L375-L382)）。

9. **固定底栏过高，频繁遮挡选项和作答解析**
   - `1280×800` 视口下：「同字异句辨析」未操作前 D 选项即被固定底栏遮挡；「语境四选一」展开「字源提示」后 D 选项被挤到底栏下方；提交后「作答解析」、译文、记忆线索普遍被两层高的 FSRS+「下一题」底栏挡住，几乎每题都必须向下滚动才能看解析（[StudyPage.tsx](file:///d:/SinoDrill/web/src/pages/StudyPage.tsx#L613-L616)）。
   - 断句与默写模式在卡片底部自带全宽提交按钮，下方又同时挂着「太简单 · 斩」固定底栏，形成“双底栏”占用大量纵向空间。

10. **提示文案直接“剧透答案”**
    - **语境四选一**：「字源提示」按钮实际输出 `sense.mnemonic_tip`（[StudyPage.tsx](file:///d:/SinoDrill/web/src/pages/StudyPage.tsx#L728)），如 `先秦两汉多指“舍不得、吝惜”`，直接写出正确答案「吝惜」，与“字源提示”名称不符。
    - **文言断句**：「思路提示」一次亮出全部断句切分线索，并直接把系统评级罚为「困难」。
    - **名句全句盲写**：「首字/易错字提示」直接暴露目标字本身（如 `淤泥`、`濯`、`清涟`）（[DictationDrillCard.tsx](file:///d:/SinoDrill/web/src/components/DictationDrillCard.tsx#L367-L371)）。

11. **「显示/隐藏注音」经常无效，且默写解析区注音排版错位**
    - 若当前例句/断句的 `context_pinyin` 为空，按钮仍可点击切换「隐藏注音 / 显示注音」，但画面毫无变化，用户极易误判按钮失效。
    - [DictationDrillCard.tsx](file:///d:/SinoDrill/web/src/components/DictationDrillCard.tsx#L441-L524) 按钮文案简写为「隐注音 / 显注音」（与其余模式「隐藏注音」不一致），且未使用 `<ruby>`，使用 `inline-flex flex-col` 导致带拼音字（如 `zhuó濯`、`lián涟`）与其他字符基线错位。

12. **答题后隐藏未选干扰项，不利于复盘对比**
    - 「语境四选一」与「虚词语法」提交后直接隐藏了其余两个未选干扰项（[StudyPage.tsx](file:///d:/SinoDrill/web/src/pages/StudyPage.tsx#L740-L742) / [L1136-L1138](file:///d:/SinoDrill/web/src/pages/StudyPage.tsx#L1136-L1138)），只有「同字异句辨析」保留了折叠行。

13. **「太简单 · 斩」在错题重练和断句/默写中也可跳过**
    - [StudyPage.tsx](file:///d:/SinoDrill/web/src/pages/StudyPage.tsx#L1292-L1299) 在 `mistakes`、`punctuation_drill`、`dictation_drill` 中仍显示「太简单 · 斩」，点击后不作答直接标为 `Easy (4)` 并计入正确，错题重练场景下会直接绕过重做消掉错题。

14. **断句「自由插 /」点按热区过小，且涂卡徽标基线微偏**
    - [PunctuationDrillCard.tsx](file:///d:/SinoDrill/web/src/components/PunctuationDrillCard.tsx#L266) 的字缝按钮 `min-w-[18px] h-8`（实测 `18.6×32px`），鼠标与触屏都很容易误触相邻字缝；`390×844` 下 A–H 涂卡内联按钮略低于汉字基线。

15. **模式状态残留与退出无反馈**
    - 顶部切换「刷词 / 断句 / 默写」时，头部的 `连对 N` 不会重置；切换到 `全句盲写` 时，部分状态切换存在视觉高亮滞后感。
    - 刷题途中点击左上角返回直接退出，无确认提示，也无「恢复刚才中断的练习」入口。

---

### P2：首屏加载闪烁、桌面端布局与移动端细节

16. **首页与刷题页存在明显的“空状态 / 已完成”加载闪烁**
    - **首页 `/`**：每次冷启动或从 `/study` 返回，都会先闪现 ~1s 的「加载中…」「已掌握 0 / 0 义项」和禁用按钮「今日复习配额已全部完成」，然后才突然变为「高考高频实词精讲」和「开始今日混合刷题（15 题）」（[DashboardPage.tsx](file:///d:/SinoDrill/web/src/pages/DashboardPage.tsx#L26-L65)）。
    - **刷题页 `/study`**：`setLoading(false)` 先于 `buildQuestionForQueuedItem` 完成，导致进入题目前短暂闪现「本轮学习完成！」（[StudyPage.tsx](file:///d:/SinoDrill/web/src/pages/StudyPage.tsx#L95-L192)）。
    - **直达子页面阻塞**：直接访问 `/lexicon`、`/lexicon/:id` 时仍会先经历 1.2s–3.4s 的全屏初始化等待页。

17. **桌面端“手机单栏套壳 + 吸底通栏”空间利用差**
    - [AppShell.tsx](file:///d:/SinoDrill/web/src/components/AppShell.tsx#L21-L30) 在 `1280×800` 下把内容限制在 `760px` 居中单列，但底部导航条却横向铺满屏幕，且在首页把「题型四」「题型五」及「字源库 / 课文精读」挤到首屏折叠线以下；「设置」入口仅挂在右上角小图标上，不在主导航内。

18. **多处响应式截断与折行瑕疵（`390×844` 与 `1280×800`）**
    - 首页 `390×844`：副标题「统编版初高中一体化 · FSRS-6 记忆」孤字「忆」折到第二行，「离线可用」标签折成两行（「离线可 / 用」）。
    - 课文列表 `/passages`：分册胶囊条在 `1280×800` 下依然横向溢出出现滚动条；`390×844` 下搜索框占位文字被截断。
    - 字源词典 `/lexicon`：`390×844` 下顶部标题、「生词收藏夹（N）」与「共 274 词条」各自折成两行，粘性头部过高；搜索框占位文字被截断。
    - 统计页 `/stats`：`390×844` 下「已掌握义项」折成两行（「已掌握义 / 项」）。
    - 课文精读 `/passages/:id`：桌面端查词浮层背景横铺满 `1280px`（[PassageReaderPage.tsx](file:///d:/SinoDrill/web/src/pages/PassageReaderPage.tsx#L509)），与正文视觉列宽割裂。

---

### P3：词典、课文、词书、统计与设置的细节问题

19. **字源词典 `/lexicon` 搜索框双清除按钮 & 返回丢筛选**
    - `type="search"` 原生蓝色 `×` 与自定义灰色 `<X />` 按钮在输入后重叠显示（[LexiconPage.tsx](file:///d:/SinoDrill/web/src/pages/LexiconPage.tsx#L214-L236)）。
    - 搜索词、范围、词性、`limit` 未同步到 URL 查询参数，查看字源详情返回后列表重置到顶部。
    - 未下载《说文》全库前，「全部(274)」「考纲(274)」「教材(274)」三个数字完全相同，缺乏区分说明。
    - 拼音检索如 `ai` 会因模糊匹配命中较多弱相关字（如 `率 shuài`、`盖 gài`），且点击「最近查词」标签不会更新近期搜索顺序。

20. **字源详情 `/lexicon/:entryId` 反馈与数据展示问题**
    - 点击「朗读」无播放状态高亮或设备无中文语音时的局部提示；书签按钮仅图标变红、缺少「已收藏」文字状态。
    - `IDS` 部件经过 [unicode.ts](file:///d:/SinoDrill/web/src/core/unicode.ts#L102-L104) 剥离结构符后直接拼接（如 `⿰亻爱` 变成 `部件：亻爱`），可读性差。
    - 部分例句（如 `e_ai_7231`「爱」部分义项）的译文区域混入研习笔记/残缺片段而非白话译文。

21. **词书与资源包 `/packs` 信息展示不准确 & 弹窗缺少检索**
    - `extra-exam-v1`（断句与默写专项包）在列表中显示 `0 词条 · 686 KB`（[WordbooksPacksPage.tsx](file:///d:/SinoDrill/web/src/pages/WordbooksPacksPage.tsx#L159-L161) 未读取 `punctuation_drills` 与 `dictation_drills` 数量）。
    - 129 词「词表预览」弹窗无搜索/过滤，排序也非拼音或课标顺序，只能从头滑动查找。
    - `stageFilter` 默认写死 `'senior'`，即使当前词书为初中词书，每次回 `/packs` 仍回到高中标签。

22. **深色模式按钮对比度反转 & 文案自相矛盾**
    - [ThemeSwitcherCard.tsx](file:///d:/SinoDrill/web/src/components/ThemeSwitcherCard.tsx#L26) 写着「2×2 实时切换」，实际是 **2 风格 × 3 色彩模式**；同时该卡片既在 `/settings` 顶部出现，又重复出现在 `/packs` 最底部。
    - 在 `paper-dark` 与 `minimal-dark` 下（[theme.css](file:///d:/SinoDrill/web/src/styles/theme.css#L75-L76) / [L163-L164](file:///d:/SinoDrill/web/src/styles/theme.css#L163-L164)），`--sd-surface` 比容器背景 `--sd-surface-variant` 更暗，导致分段控件里**激活按钮看起来比未激活按钮更暗**，加上底栏激活背景与深色面板反差偏大，视觉主次不够清晰。

23. **统计与设置页文案/截断粗糙**
    - [StatsPage.tsx](file:///d:/SinoDrill/web/src/pages/StatsPage.tsx#L383-L400) 的底部收藏预览仅解析 `entry`，导致义项、课文、专项题收藏直接暴露 `sense: s_xxx` 等原始 ID 且无条数上限；错题列表超过 40 条时 `slice(0, 40)` 静默截断，没有任何提示。
    - 术语中英混杂且偏开发视角：`/stats` 出现 `Hard`、`Good/Easy`、`Lapses 0`（刷题页叫「重来 / 困难 / 良好 / 简单」）；`/lexicon/:id` 出现 `语义演化 DAG（tier 0 → 1）`；`/settings` 出现 `高熵 Sync Key（24–128 位 [A-Za-z0-9_-]，通过 X-Sync-Key 请求头加密哈希验证）`、`Fuzz`。
    - 数据口径不统一：[PassageReaderPage.tsx](file:///d:/SinoDrill/web/src/pages/PassageReaderPage.tsx#L708) 文案写《说文》全库 `10,075 词`，而线上实际包为 `10,506 词条`。

---

## 二、UI 与使用逻辑优化建议（让展示与操作更符合直觉）

### 1. 信息架构与首页看板重构（解决“词书 vs 全局题库”认知混乱）

- **明确区分「当前词书任务」与「全局专项题库」**
  - **现状问题**：首页标题写着「三大核心专项训练」，下面却摆着 5 张卡片；其中「题型一、二」受当前词书约束，「题型三」实际跨词书/虚词库，「题型四、五」完全独立于当前词书且各有独立每日配额，但页面只展示一套数字（如 `250 题`、`300 题`），用户根本不知道今天断句/默写还有多少待复习/新学配额。
  - **优化方案**：
    1. 将首页练习区清晰拆为两块：**「词书核心刷题」**（混合 / 语境四选一 / 同字异句辨析 / 虚词与特殊句式，并说明归属当前词书或自动切到语法专项库）与**「中高考专项突破」**（文言断句、名句情景默写，卡片直接展示「今日待练 X 题 / 累计已掌握 Y/250」）。
    2. 桌面端（`>= 1024px`）采用**左侧边栏导航 + 宽屏双栏工作台**（左侧主任务卡片，右侧今日进度/专项入口/错题提醒），彻底取消桌面端全宽吸底条，将「设置与云同步」与「收藏夹」作为二级显式入口放入侧栏，首屏无需滚动即可看到全部核心功能。

- **消除所有异步查询的“假完成 / 假空状态”闪烁**
  - 为 `DashboardPage`（`settings === undefined || activeSummary === undefined`）与 `StudyPage`（`loading || (currentItem && !question)`）增加骨架屏或统一保持加载态，**绝不**在 IndexedDB 尚未返回前渲染「0 / 0」或「今日复习配额已全部完成 / 本轮学习完成！」。

---

### 2. 刷题核心动线优化（`StudyPage` 减负、防剧透、防遮挡）

- **把“选答案 → 判正误 → 选 FSRS 评分 → 下一题”两步合一**
  - **现状问题**：题型本身已有客观对错和自动评级，提交后下方还要摆 4 个大评分按钮 + 1 个「下一题」按钮，既遮挡解析又增加鼠标移动和点击次数。
  - **优化方案**：
    1. **默认一键直通**：作答后直接显示「下一题（Enter / Space）」主按钮，旁边以紧凑分段条显示系统自动匹配的 FSRS 建议等级（如 `记忆反馈：良好 · 10分钟 [点击微调]`），想改评级的用户点一下即可切换，绝大多数情况只需 **1 次点击（或按 Space/Enter）** 进入下一题。
    2. **桌面端完整快捷键**：`1–4` / `A–D` 选选项；`H` 看提示；`P` 切换注音；`R` 朗读；`B` 收藏；`Enter` / `Space` 下一题；全句盲写区支持 `Ctrl+Enter` / `Cmd+Enter` 提交并提示快捷键。

- **彻底解决底栏遮挡解析与选项**
  - 放弃过高吸底条遮盖滚动内容的做法：改用 **Flex 纵向布局（`h-dvh flex flex-col`，头部固定 + 中间 `flex-1 overflow-y-auto` + 底部自然占位的 `footer`）**。这样无论视口高度是 `800px` 还是 `600px`，底部操作栏永远不会压住选项 D 或「作答解析」正文，卡片内也不再需要「提交按钮 + 底部信息条」双底栏（断句/默写提交按钮直接收进统一的 `footer` 主按钮）。

- **让「字源提示」真正名副其实、不剧透**
  - **语境四选一**：点击「字源提示」优先展示**本字篆形/本义线索或构字部件/例句出处**（如「从心、旡声；本义为怜惜、不舍」），而不是直接把含正确答案译文的 `mnemonic_tip` 放上去；`mnemonic_tip` 移至提交后的解析区展示。
  - **断句提示**：分步高亮 1 处关键虚词/句末语气词作为启发，而不是一次全亮所有断句线索并强制扣为「困难」。
  - **全句盲写提示**：只给首字/字数格或偏旁部首线索（如「注意：3 个字均为三点水旁」），隐藏具体答案字。

- **按需显示“注音开关”，并统一 `<ruby>` 排版**
  - 当当前题目/例句中 `context_pinyin.length === 0` 时，直接隐藏或置灰提示「本句无生僻字注音」，避免“点了没反应”的挫败感。
  - 将 [DictationDrillCard.tsx](file:///d:/SinoDrill/web/src/components/DictationDrillCard.tsx#L513-L524) 改为直接复用 `<RubySentence />`，统一按钮文案为「显示注音 / 隐藏注音」。

- **保留刷题会话状态（看字源不丢进度）**
  - 将当前 session 快照（`mode`、`wordbookId`、`queue`、`cursor`、`sessionDoneCount`、`streakCount`）写入 `sessionStorage`，从 `/study` 跳转到 `/lexicon/:entryId` 查看字源后返回，直接恢复到刚才那道题与计时/连对状态；退出按钮仅在 `hasSubmitted === false` 或 `sessionDoneCount > 0` 时给轻量确认或提供「继续上次刷题」入口。

- **优化断句热区与模式范围隔离**
  - 断句「自由插 /」改为**点击汉字本身右侧热区**或扩大字缝点击区（`min-w-[26px]` + 透明外扩热区 `::after`），大幅降低误触；`太简单 · 斩` 从「错题重练」与「断句/默写」中移除或改为「标记已掌握（需确认）」。
  - 切换顶部「刷词 / 断句 / 默写」时重置 `streakCount`；并在「刷词」下增加二级筛选胶囊（`混合 / 语境四选一 / 同字异句 / 虚词语法`），无需退回首页切换。

---

### 3. 词典、课文与词书的流畅联动优化

- **字源库 `/lexicon`**：
  - 将 `q`、`scope`、`category`、`limit` 同步至 URL Query Params，实现**点开详情再返回时保留搜索词、筛选与滚动位置**。
  - 去掉 `type="search"` 的原生浏览器清除图标（`appearance: none` / 改用 `type="text"`），只保留自定义的 `<X />` 清空按钮。
  - 未安装《说文》全库时，将「考纲(274)」「教材(274)」合并或加上引导提示，避免三个标签全显示 `274` 让人迷惑；默认无搜索词时优先展示**当前在学词书关联词**或按拼音首字母分组，而非按义项数量倒序。
  - 拼音搜索精确匹配优先（如搜 `ai` 仅置顶拼音音节等于 `ai` 的词，弱相关字符降级或折叠）。

- **课文列表与精读 `/passages` & `/passages/:id`**：
  - 分册筛选条在桌面端改为自动换行（`flex-wrap`），消除桌面端横向滚动条；「待下载分册」应跟随上方学段标签（初中/高中）过滤，不再混在一起。
  - 精读页的查词浮层在桌面端改为**居中弹层或右侧固定释义面板**（与 `max-w-[760px]` 对齐，不再横铺 1280px），并支持同册课文「上一篇 / 下一篇」切换。
  - 收藏的非考纲生词在 `BookmarksPage` 明确标注「仅扩展查阅（不入 FSRS 刷题）」，或允许用户在收藏页直接以「字卡自测（看字想义）」模式复习所有收藏。

- **词书书架 `/packs`**：
  - `extra-exam-v1` 等专项包按 `counts_preview` 动态拼接显示「250 道断句 · 300 道默写」，不再显示「0 词条」。
  - 「词表预览」弹窗增加拼音/汉字即时搜索框，并支持按「未掌握 / 已掌握 / 全部」筛选。
  - `stageFilter` 默认跟随当前在学词书的学段；将重复放置在页面底部的 `ThemeSwitcherCard` 移出 `/packs`，统一收口到 `/settings`（或顶栏快捷主题按钮）。

---

### 4. 统计口径统一、语言去技术化与深色模式修复

- **统一时间与统计口径**：
  - 全站统一采用**北京时间（UTC+8，与每日凌晨 04:00 学习日切换或自然日保持清晰标注）**，修复 `StatsPage` 的 UTC 日期偏差。
  - 统计页分母严格只统计**核心/已安装词书内的考纲义项与专项题**，不把《说文》万字扩展词典计入分母；并增加「五大题型掌握度分布」（实词义项 / 语法 / 断句 / 默写）。
  - 修复 `StatsPage` 底部收藏预览，复用 `BookmarksPage` 的富文本解析（不再露出 `sense: s_xxx`），只展示最近 5 条并引导进入全部收藏；错题超过 40 条时提供「展开全部」按钮。

- **产品文案“去开发化”**：
  - 把 `高熵 Sync Key（24–128 位 [A-Za-z0-9_-]，通过 X-Sync-Key 请求头加密哈希验证）` 简化为「跨端同步口令（用于 Web 与手机端互传进度，可点击生成或复制）」，技术校验细节放到折叠说明或报错提示中。
  - 把 `Fuzz` 改为「复习时间随机微调」、`语义演化 DAG（tier 0 → 1）` 改为「本义 → 引申义演进图谱」、`Hard / Good / Easy / Lapses` 统一为「困难 / 良好 / 简单 / 遗忘次数」，把 `2×2 实时切换` 更正为「外观主题设置」。
  - 统一全站《说文》全库词条数引用（均从 `registry.json` 实时读取，不再硬编码 `10,075`）。

- **修复深色模式视觉层级反转**：
  - 调整 `ThemeSwitcherCard` 与暗色主题 token，使暗色模式下激活的分段按钮高亮色（如 `--sd-surface-elevated` 或 `--sd-primary-container`）**明显亮于**未激活底槽，并让底部导航激活胶囊使用与暗色背景协调的低饱和高亮色。

---

## 三、建议修复优先级路线

1. **第一批（立竿见影修 Bug，1–2 小时）**：
   - 修复「题型三 虚词与特殊句式」0 题队列过滤顺序（[queries.ts](file:///d:/SinoDrill/web/src/db/queries.ts#L137-L245)）；
   - 修复 `StatsPage` 近 7 日 UTC 错天 & `db.senses.count()` 稀释分母 & 收藏预览显示原始 ID；
   - 调整 `androidRelease.ts` URL 顺序（CDN 优先或移除浏览器端无 CORS 的 Gitee 直连）；
   - 清除 `/lexicon` 搜索框原生双 `×` 按钮；
   - 修正「2×2 实时切换」与深色模式分段控件对比度、统一中英文术语与《说文》词数文案。
2. **第二批（核心刷题体验飞跃，半天）**：
   - 重构 `StudyPage` 为 Flex 非遮挡布局 + 增加桌面端快捷键（`1-4`/`A-D`/`Enter`/`Space`/`Ctrl+Enter`）+ 一键推进流；
   - 修正 `StudyPage` 与 `DashboardPage` 加载闪烁；
   - 调整「字源提示 / 盲写提示 / 断句提示」防剧透策略，复用 `<RubySentence />` 并屏蔽无拼音句的无效开关；
   - 扩大断句热区、用 `sessionStorage` 持久化刷题会话。
3. **第三批（桌面端布局与信息架构升级，1 天）**：
   - 为桌面端（`>=1024px`）引入左侧栏 + 双栏工作台布局；
   - 拆分首页「词书任务」与「中高考专项突破（含独立配额显示）」；
   - 词典/课文筛选同步 URL、课文详情桌面端右栏化与上下篇切换、词表预览增加检索。
