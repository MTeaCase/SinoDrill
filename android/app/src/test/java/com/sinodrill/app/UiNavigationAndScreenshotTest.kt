package com.sinodrill.app

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.sinodrill.app.core.fsrs.FsrsCardSnapshot
import com.sinodrill.app.core.fsrs.RatingPreview
import com.sinodrill.app.core.model.ColorMode
import com.sinodrill.app.core.model.DictationDrillsShard
import com.sinodrill.app.core.model.EntriesShard
import com.sinodrill.app.core.model.Entry
import com.sinodrill.app.core.model.ExerciseMode
import com.sinodrill.app.core.model.FsrsCardState
import com.sinodrill.app.core.model.PackRegistry
import com.sinodrill.app.core.model.Passage
import com.sinodrill.app.core.model.PassagesShard
import com.sinodrill.app.core.model.PunctuationDrillsShard
import com.sinodrill.app.core.model.SealGlyphsShard
import com.sinodrill.app.core.model.Sentence
import com.sinodrill.app.core.model.SentencesShard
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.model.WordbooksShard
import com.sinodrill.app.core.quiz.BadgeMetrics
import com.sinodrill.app.core.quiz.BadgesEngine
import com.sinodrill.app.core.quiz.BuiltQuestion
import com.sinodrill.app.core.quiz.DictationEngine
import com.sinodrill.app.core.quiz.ExamCountdown
import com.sinodrill.app.core.quiz.QueueBucket
import com.sinodrill.app.core.quiz.QueuedStudyItem
import com.sinodrill.app.core.quiz.QuizEngine
import java.time.Instant
import com.sinodrill.app.core.theme.SinoDrillTheme
import com.sinodrill.app.data.db.BookmarkEntity
import com.sinodrill.app.data.prefs.UserSettingsState
import com.sinodrill.app.data.study.LearnVocabCard
import com.sinodrill.app.data.study.WordbookSummary
import com.sinodrill.app.ui.components.PrivacyConsentDialog
import com.sinodrill.app.ui.navigation.SinoDrillMainNavContent
import com.sinodrill.app.ui.screens.DashboardScreenContent
import com.sinodrill.app.ui.screens.EntryDetailScreenContent
import com.sinodrill.app.ui.screens.LearnScreenContent
import com.sinodrill.app.ui.screens.LexiconScreenContent
import com.sinodrill.app.ui.screens.PassageReaderScreenContent
import com.sinodrill.app.ui.screens.PassagesScreenContent
import com.sinodrill.app.ui.screens.SettingsScreenContent
import com.sinodrill.app.ui.screens.StatsScreenContent
import com.sinodrill.app.ui.screens.StudyScreenContent
import com.sinodrill.app.ui.screens.WordbooksScreenContent
import com.sinodrill.app.ui.viewmodel.BookmarkDisplayItem
import com.sinodrill.app.ui.viewmodel.DashboardUiState
import com.sinodrill.app.ui.viewmodel.DayCount
import com.sinodrill.app.ui.viewmodel.EntryDetailUiState
import com.sinodrill.app.ui.viewmodel.LearnUiState
import com.sinodrill.app.ui.viewmodel.LexiconItemSummary
import com.sinodrill.app.ui.viewmodel.MistakeDisplayItem
import com.sinodrill.app.ui.viewmodel.ModeDiagnosticItem
import com.sinodrill.app.ui.viewmodel.PassageReaderUiState
import com.sinodrill.app.ui.viewmodel.PassagesUiState
import com.sinodrill.app.ui.viewmodel.ReaderLookupSheetState
import com.sinodrill.app.ui.viewmodel.SettingsUiState
import com.sinodrill.app.ui.viewmodel.StatsUiState
import com.sinodrill.app.ui.viewmodel.StudyUiState
import com.sinodrill.app.ui.viewmodel.WordbooksUiState
import kotlinx.serialization.json.Json
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-xhdpi")
class UiNavigationAndScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private fun resolvePublicDir(): File {
        val prop = System.getProperty("sinodrill.publicDir")?.let(::File)
        if (prop != null && prop.isDirectory) return prop
        val candidates = listOf(File("../public"), File("public"), File("../../public"))
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Unable to locate public directory")
    }

    private data class SampleFixture(
        val registry: PackRegistry,
        val wordbookSummaries: List<WordbookSummary>,
        val entries: List<Entry>,
        val sentences: List<Sentence>,
        val sealMap: Map<String, String>,
        val passages: List<Passage>
    )

    private fun loadFixture(): SampleFixture {
        val pub = resolvePublicDir()
        val registry = json.decodeFromString<PackRegistry>(
            pub.resolve("packs/registry.json").readText(Charsets.UTF_8)
        )
        val coreDir = pub.resolve("packs/core-exam-v1")
        val wordbooks = json.decodeFromString<WordbooksShard>(
            coreDir.resolve("wordbooks.json").readText(Charsets.UTF_8)
        ).wordbooks
        val entries = json.decodeFromString<EntriesShard>(
            coreDir.resolve("entries_01.json").readText(Charsets.UTF_8)
        ).entries
        val sentences = json.decodeFromString<SentencesShard>(
            coreDir.resolve("sentences_01.json").readText(Charsets.UTF_8)
        ).sentences
        val seals = json.decodeFromString<SealGlyphsShard>(
            coreDir.resolve("glyphs_seal.json").readText(Charsets.UTF_8)
        ).glyphs.mapValues { it.value.pathD }

        val g7aPassages = json.decodeFromString<PassagesShard>(
            pub.resolve("packs/textbook-g7a-v1/passages.json").readText(Charsets.UTF_8)
        ).passages

        val entryMap = entries.associateBy { it.entryId }
        val summaries = wordbooks.map { wb ->
            val targetCount = wb.entryIds.sumOf { id -> entryMap[id]?.senses?.size ?: 0 } + wb.drillIds.size
            WordbookSummary(
                wordbook = wb,
                totalTargets = targetCount.coerceAtLeast(120),
                masteredCount = (targetCount * 0.4).toInt().coerceAtLeast(48),
                dueCount = 18
            )
        }

        return SampleFixture(
            registry = registry,
            wordbookSummaries = summaries,
            entries = entries,
            sentences = sentences,
            sealMap = seals,
            passages = g7aPassages
        )
    }

    private fun capturePng(filename: String) {
        composeRule.waitForIdle()
        val targetView = composeRule.activity.findViewById<View>(android.R.id.content)
            ?: composeRule.activity.window.decorView
        val w = if (targetView.width > 0) targetView.width else 780
        val h = if (targetView.height > 0) targetView.height else 1688
        if (targetView.width != w || targetView.height != h) {
            targetView.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
            )
            targetView.layout(0, 0, w, h)
        }
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        composeRule.runOnUiThread {
            val canvas = AndroidCanvas(bitmap)
            targetView.draw(canvas)
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                val roots = android.view.inspector.WindowInspector.getGlobalWindowViews()
                if (roots.size > 1) {
                    val loc = IntArray(2)
                    val baseLoc = IntArray(2)
                    targetView.getLocationOnScreen(baseLoc)
                    for (i in 1 until roots.size) {
                        val root = roots[i]
                        if (root.visibility == View.VISIBLE && root.width > 0 && root.height > 0) {
                            root.getLocationOnScreen(loc)
                            canvas.save()
                            canvas.translate((loc[0] - baseLoc[0]).toFloat(), (loc[1] - baseLoc[1]).toFloat())
                            root.draw(canvas)
                            canvas.restore()
                        }
                    }
                }
            }
        }
        val outDir = File("build/reports/screenshots").apply { mkdirs() }
        FileOutputStream(File(outDir, filename)).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    @Test
    fun bottomNavigation_clicksPassagesAndAllTabs_navigatesAndCapturesScreenshots() {
        val fx = loadFixture()
        val tbPacks = fx.registry.packs.filter { it.packType == "textbook" }
        var passagesState by mutableStateOf(
            PassagesUiState(
                stageTab = "all",
                passages = fx.passages,
                lastReadPassage = fx.passages.firstOrNull(),
                installedPackIds = setOf("core-exam-v1", "textbook-g7a-v1"),
                textbookPacks = tbPacks,
                hasLocalDevTextbooks = true
            )
        )
        var readerState by mutableStateOf(
            PassageReaderUiState(
                loading = false,
                passage = fx.passages.first(),
                showTranslations = true
            )
        )
        var dashState by mutableStateOf(
            DashboardUiState(
                loading = false,
                practiceTab = "mixed",
                activeSummary = fx.wordbookSummaries.first(),
                dueCount = 18,
                newCount = 15,
                todayDone = 9,
                totalSessionCount = 24,
                yesterdayLearnDueCount = 5,
                totalReviewLogsCount = 128,
                activeMistakeCount = 4,
                punctDrillsCount = 250,
                punctTodayPending = 12,
                punctMasteredCount = 30,
                dictationDrillsCount = 300,
                dictTodayPending = 15,
                dictMasteredCount = 18,
                translationDrillsCount = 250,
                transTodayPending = 10,
                transMasteredCount = 12,
                cultureDrillsCount = 250,
                cultTodayPending = 10,
                cultMasteredCount = 20,
                extraExamV2Installed = true,
                mixedSessionModules = setOf("vocab_core", "punctuation_drill"),
                examLabel = "2027 高考",
                examCountdown = ExamCountdown.compute("2027-06-07", Instant.parse("2027-02-27T04:00:00Z"))
            )
        )
        val badgesCfg = BadgesEngine.parseConfig(
            resolvePublicDir().resolve("schema/badges_config.json").readText(Charsets.UTF_8)
        )
        val privacyPolicy = json.decodeFromString<com.sinodrill.app.core.model.PrivacyPolicy>(
            resolvePublicDir().resolve("legal/privacy_policy.json").readText(Charsets.UTF_8)
        )
        val badgeEvals = BadgesEngine.evaluateAll(
            badgesCfg,
            BadgeMetrics(
                maxStreakDays = 8,
                masteredCoreSenses = 105,
                engagedPassages = 6,
                resolvedMistakes = 20,
                masteredPunctuationDrills = 30,
                masteredDictationDrills = 12,
                masteredTranslationAndCultureDrills = 45
            )
        )
        val firstEntry = fx.entries.first()
        val firstSense = firstEntry.senses.first()
        var learnState by mutableStateOf(
            LearnUiState(
                activeSubTab = "vocab",
                loading = false,
                activeWordbookTitle = fx.wordbookSummaries.first().wordbook.title,
                vocabCards = listOf(
                    LearnVocabCard(
                        entryId = firstEntry.entryId,
                        char = firstEntry.char,
                        radical = firstEntry.radical,
                        idsDecomposition = firstEntry.idsDecomposition,
                        sealGlyphKey = firstEntry.etymologyBranches.firstOrNull()?.sealGlyphKey,
                        sealPathD = firstEntry.etymologyBranches.firstOrNull()?.sealGlyphKey?.let { fx.sealMap[it] },
                        sense = firstSense,
                        sampleSentence = fx.sentences.firstOrNull { it.senseId == firstSense.senseId }
                    )
                ),
                extraExamV2Installed = true
            )
        )
        val lexiconItems = fx.entries.take(20).map { e ->
            val firstBranch = e.etymologyBranches.firstOrNull()
            LexiconItemSummary(
                entry = e,
                totalSenses = e.senses.size,
                masteredSenses = (e.senses.size / 2).coerceAtLeast(1),
                pinyins = e.senses.map { it.pinyin }.distinct(),
                previewGlosses = e.senses.map { it.gloss }.take(3),
                primarySealKey = firstBranch?.sealGlyphKey,
                primarySealPathD = firstBranch?.sealGlyphKey?.let { fx.sealMap[it] },
                primaryTradForm = firstBranch?.tradForm ?: e.char
            )
        }
        val wbState = WordbooksUiState(
            stageFilter = "senior",
            summaries = fx.wordbookSummaries,
            activeWordbookId = fx.wordbookSummaries.first().wordbook.wordbookId,
            themeStyle = ThemeStyle.MINIMAL,
            colorMode = ColorMode.LIGHT,
            textbookPacks = tbPacks,
            extraPacks = fx.registry.packs.filter { it.packType == "extra" },
            installedPackIds = setOf("core-exam-v1", "textbook-g7a-v1", "textbook-hs-req1-v1", "extra-exam-v1")
        )
        val statsState = StatsUiState(
            masteredSenses = 186,
            totalSenses = 933,
            masteredDrills = 42,
            accuracyPercent = 91,
            totalReviews = 615,
            sevenDayCounts = listOf(
                DayCount("12/4", 14),
                DayCount("12/5", 22),
                DayCount("12/6", 8),
                DayCount("12/7", 31),
                DayCount("12/8", 19),
                DayCount("12/9", 26),
                DayCount("12/10", 35)
            ),
            activeMistakeCount = 2,
            mistakes = listOf(
                MistakeDisplayItem(
                    targetType = "sense",
                    targetId = fx.entries.first().senses.first().senseId,
                    exerciseMode = ExerciseMode.CONTEXT_CHOICE,
                    modeLabel = "语境辨义",
                    title = "「${fx.entries.first().char}」",
                    subtitle = "${fx.entries.first().senses.first().gloss} · 失误 2 次",
                    status = "active",
                    lapses = 1,
                    mistakeCount = 2,
                    entryIdForNav = fx.entries.first().entryId
                ),
                MistakeDisplayItem(
                    targetType = "drill",
                    targetId = "d_punct_lunyushierzhang_001",
                    exerciseMode = ExerciseMode.PUNCTUATION_DRILL,
                    modeLabel = "文言断句",
                    title = "《〈论语〉十二章》断句",
                    subtitle = "曾子曰吾日三省吾身… · 失误 1 次",
                    status = "active",
                    lapses = 1,
                    mistakeCount = 1
                )
            ),
            modeDiagnostics = listOf(
                ModeDiagnosticItem("vocab", "实词辨义", 48, 92, 1),
                ModeDiagnosticItem("grammar", "虚词语法", 14, 86, 0),
                ModeDiagnosticItem("punctuation", "文言断句", 10, 80, 1),
                ModeDiagnosticItem("dictation", "名句默写", 8, 88, 0)
            ),
            bookmarks = listOf(
                BookmarkDisplayItem(
                    BookmarkEntity("entry", fx.entries.first().entryId, "《出师表》", "2026-12-10T10:00:00Z"),
                    "词条「${fx.entries.first().char}」",
                    "源自 《出师表》",
                    fx.entries.first().entryId
                ),
                BookmarkDisplayItem(
                    BookmarkEntity("passage", fx.passages.first().passageId, null, "2026-12-09T18:00:00Z"),
                    "课文《${fx.passages.first().title}》"
                )
            ),
            vocabBookmarkCount = 1,
            playableVocabBookmarkCount = 1,
            referenceOnlyBookmarkCount = 0,
            badges = badgeEvals,
            unlockedBadgeCount = badgeEvals.count { it.unlocked }
        )

        var activeThemeStyle by mutableStateOf(ThemeStyle.PAPER)
        var activeColorMode by mutableStateOf(ColorMode.LIGHT)

        composeRule.setContent {
            SinoDrillTheme(themeStyle = activeThemeStyle, colorMode = activeColorMode) {
                Box(modifier = Modifier.fillMaxSize()) {
                    SinoDrillMainNavContent(
                        dashboardSlot = { onStartStudy, onOpenWordbooks, onOpenProfile ->
                            DashboardScreenContent(
                                state = dashState,
                                onSelectPracticeTab = { tab -> dashState = dashState.copy(practiceTab = tab) },
                                onStartStudy = onStartStudy,
                                onOpenWordbooks = onOpenWordbooks,
                                onOpenProfile = onOpenProfile
                            )
                        },
                        learnSlot = { onOpenPassage, onOpenWordbooks, onStartWarmup ->
                            LearnScreenContent(
                                state = learnState,
                                onSelectSubTab = { tab -> learnState = learnState.copy(activeSubTab = tab) },
                                onVocabLearnAction = {},
                                onStartNextVocabGroup = {},
                                onOpenCultureCategory = {},
                                onCloseCultureCategory = {},
                                onCultureLearnAction = {},
                                onDownloadExtraExamV2 = {},
                                onSpeak = { _, _, _ -> },
                                onStartWarmup = onStartWarmup,
                                passagesContent = {
                                    PassagesScreenContent(
                                        state = passagesState,
                                        onSelectStageTab = { tab -> passagesState = passagesState.copy(stageTab = tab) },
                                        onOpenPassage = onOpenPassage,
                                        onOpenWordbooks = onOpenWordbooks,
                                        onInstallPack = {},
                                        onInstallAllDevPacks = {}
                                    )
                                }
                            )
                        },
                        lexiconSlot = { onOpenEntry ->
                            LexiconScreenContent(
                                items = lexiconItems,
                                query = "",
                                category = "all",
                                extraDictPack = fx.registry.packs.firstOrNull { it.packId == "extra-shuowen-dict-v1" },
                                recentSearches = listOf("兵", "zhong", "阿房宫赋"),
                                onQueryChange = {},
                                onSelectCategory = {},
                                onOpenEntry = onOpenEntry
                            )
                        },
                        passagesSlot = { onOpenPassage, onOpenWordbooks ->
                            PassagesScreenContent(
                                state = passagesState,
                                onSelectStageTab = { tab -> passagesState = passagesState.copy(stageTab = tab) },
                                onOpenPassage = onOpenPassage,
                                onOpenWordbooks = onOpenWordbooks,
                                onInstallPack = {},
                                onInstallAllDevPacks = {}
                            )
                        },
                        passageReaderSlot = { onBack, onOpenEntryDetail ->
                            PassageReaderScreenContent(
                                state = readerState,
                                onBack = onBack,
                                onToggleTranslations = {
                                    readerState = readerState.copy(showTranslations = !readerState.showTranslations)
                                },
                                onToggleBookmark = {
                                    readerState = readerState.copy(bookmarked = !readerState.bookmarked)
                                },
                                onSelectAnnotation = { ann ->
                                    readerState = readerState.copy(selectedAnnotation = ann)
                                },
                                onSpeakParagraph = { _, _, _ -> },
                                onOpenEntryDetail = onOpenEntryDetail
                            )
                        },
                        wordbooksSlot = { onStartStudy ->
                            WordbooksScreenContent(
                                state = wbState,
                                onSelectStageFilter = {},
                                onSelectWordbook = {},
                                onStartStudy = onStartStudy,
                                onInstallPack = {},
                                onUninstallPack = {},
                                onInstallAllDevPacks = {},
                                onSelectStyle = {},
                                onSelectColorMode = {}
                            )
                        },
                        statsSlot = { onOpenSettings, onOpenEntry, onOpenPassage, onStartRetest, onStartBookmarkDrill ->
                            StatsScreenContent(
                                state = statsState,
                                onOpenSettings = onOpenSettings,
                                onOpenEntry = onOpenEntry,
                                onOpenPassage = onOpenPassage,
                                onStartRetest = onStartRetest,
                                onStartBookmarkDrill = onStartBookmarkDrill
                            )
                        },
                        settingsSlot = { onBack, onOpenWordbooks, onOpenStats ->
                            SettingsScreenContent(
                                settings = UserSettingsState(
                                    themeStyle = activeThemeStyle,
                                    colorMode = activeColorMode,
                                    syncKey = "sinodrill-demo-key-2026-abcd"
                                ),
                                uiState = SettingsUiState(updateStatus = "当前已是最新版本"),
                                onBack = onBack,
                                onSelectStyle = {},
                                onSelectColorMode = {},
                                onDailyNewLimitChange = {},
                                onDailyReviewLimitChange = {},
                                onTtsRateChange = {},
                                onEnableFuzzChange = {},
                                onShowFsrsRatingBarChange = {},
                                onAutoPlayTtsChange = {},
                                onOpenWordbooks = onOpenWordbooks,
                                onOpenStats = onOpenStats,
                                privacyPolicy = privacyPolicy,
                                onExportBackupClick = {},
                                onImportBackupClick = {},
                                onDownloadMissingPacks = {},
                                onSyncKeyChange = {},
                                onGenerateSyncKey = {},
                                onSyncBidirectional = {},
                                onPullOnly = {},
                                onPushOnly = {},
                                onCheckForUpdates = {}
                            )
                        }
                    )
                }
            }
        }

        // 1. Starts on 练习 (Dashboard) — 综合模式 + yesterday banner + start CTA + 专项练习 2-col grid
        composeRule.onNodeWithText("SinoDrill 文言精练").assertIsDisplayed()
        composeRule.onNodeWithText("昨天新学了 5 个内容，今天来巩固一下").assertIsDisplayed()
        composeRule.onNodeWithText("开始今天的练习", substring = true).performScrollTo().assertIsDisplayed()
        capturePng("01_dashboard_paper_light.png")

        composeRule.onNodeWithText("专项练习").performScrollTo().performClick()
        composeRule.onNodeWithText("文言断句").assertIsDisplayed()
        composeRule.onNodeWithText("句子翻译").assertIsDisplayed()
        composeRule.onNodeWithText("文化常识").assertIsDisplayed()
        capturePng("01c_dashboard_special_grid.png")

        // 2. Click "学习" bottom tab -> 文言字词 card flow & 课文精读 sub-tab
        composeRule.onNodeWithTag("nav_tab_学习").performClick()
        composeRule.onNodeWithText("学会了，明天复习").assertIsDisplayed()
        capturePng("14_learn_vocab_paper_light.png")

        composeRule.onNodeWithText("课文精读").performClick()
        val firstPassageTitle = fx.passages.first().title
        composeRule.onNodeWithText("选段筛选：全部学段 · 全部").assertIsDisplayed()
        composeRule.onNodeWithText("初中七—九年级").assertDoesNotExist()
        composeRule.onNodeWithText(firstPassageTitle).assertIsDisplayed()
        capturePng("05_passages_list_paper_light.png")

        composeRule.onNodeWithText(firstPassageTitle).performClick()
        composeRule.onNodeWithText("〔第 1 段〕").assertIsDisplayed()
        capturePng("06_passage_reader_paper_light.png")

        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.onNodeWithText(firstPassageTitle).assertIsDisplayed()

        // 3. Click "词典"
        composeRule.onNodeWithTag("nav_tab_词典").performClick()
        composeRule.onNodeWithText("说文小篆 · 字源词典").assertIsDisplayed()
        capturePng("10_lexicon_paper_light.png")

        // 4. Click "统计" -> 14-badge seal wall
        composeRule.onNodeWithTag("nav_tab_统计").performClick()
        composeRule.onNodeWithText("勋章墙").assertIsDisplayed()
        activeThemeStyle = ThemeStyle.PAPER
        activeColorMode = ColorMode.DARK
        capturePng("08_stats_badges_paper_dark.png")

        // 5. Click "我的" -> personal center
        activeThemeStyle = ThemeStyle.PAPER
        activeColorMode = ColorMode.LIGHT
        composeRule.onNodeWithTag("nav_tab_我的").performClick()
        composeRule.onNodeWithText("词书与离线包管理").assertIsDisplayed()
        capturePng("09_profile_paper_light.png")

        // 6. Back to "练习"
        composeRule.onNodeWithTag("nav_tab_练习").performClick()
        composeRule.onNodeWithText("SinoDrill 文言精练").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun renderAllCoreScreens_acrossThemes_forVisualAudit() {
        val fx = loadFixture()
        val targetEntry = fx.entries.firstOrNull { it.char == "兵" } ?: fx.entries.first()
        val targetSense = targetEntry.senses.first()
        val entrySentences = fx.sentences.filter { it.entryId == targetEntry.entryId }

        val targetSentence = entrySentences.first { it.senseId == targetSense.senseId }
        val allSenses = fx.entries.flatMap { it.senses }
        val contextQuestion = QuizEngine.buildContextChoiceQuestion(
            entry = targetEntry,
            targetSense = targetSense,
            sentence = targetSentence,
            sameEntrySenses = targetEntry.senses,
            conflictGroupSenses = emptyList(),
            wordbookSenses = allSenses,
            allSenses = allSenses
        )

        val bingCompareEntry = fx.entries.firstOrNull { it.entryId == targetEntry.entryId && it.senses.size >= 2 }
            ?: fx.entries.first { it.senses.size >= 2 }
        val compareQuestion = QuizEngine.buildSameCharCompareQuestion(
            entry = bingCompareEntry,
            targetSense = bingCompareEntry.senses.first(),
            entrySenses = bingCompareEntry.senses,
            entrySentences = fx.sentences.filter { it.entryId == bingCompareEntry.entryId },
            reps = 3
        )

        val dummyNow = Instant.parse("2026-12-10T12:00:00Z")
        val dummySnap = FsrsCardSnapshot(FsrsCardState.New, dummyNow, 1.0, 4.0, 0.0, 1.0, 0, 0, 0, null)
        val previews = mapOf(
            1 to RatingPreview(1, "重来", "1 分钟", dummyNow, dummySnap),
            2 to RatingPreview(2, "困难", "6 分钟", dummyNow, dummySnap),
            3 to RatingPreview(3, "良好", "10 分钟", dummyNow, dummySnap),
            4 to RatingPreview(4, "简单", "4 天", dummyNow, dummySnap)
        )

        var currentThemeStyle by mutableStateOf(ThemeStyle.PAPER)
        var currentColorMode by mutableStateOf(ColorMode.LIGHT)
        var activeScreen by mutableStateOf("study_context")

        val tbPacks = fx.registry.packs.filter { it.packType == "textbook" }
        val detailSealMap = targetEntry.etymologyBranches.mapNotNull { b ->
            val key = b.sealGlyphKey ?: return@mapNotNull null
            fx.sealMap[key]?.let { key to it }
        }.toMap()
        val extraShuowenEntry = json.decodeFromString<EntriesShard>(
            resolvePublicDir().resolve("packs/extra-shuowen-dict-v1/entries_01.json").readText(Charsets.UTF_8)
        ).entries.first { it.char == "业" }
        val punctDrill = json.decodeFromString<PunctuationDrillsShard>(
            resolvePublicDir().resolve("packs/extra-exam-v1/punctuation_drills.json").readText(Charsets.UTF_8)
        ).drills.first()
        val dictDrill = json.decodeFromString<DictationDrillsShard>(
            resolvePublicDir().resolve("packs/extra-exam-v1/dictation_drills.json").readText(Charsets.UTF_8)
        ).drills.first { it.errorProneBlanks.size >= 2 }
        val dictBlindGrade = DictationEngine.gradeBlindWrite(
            quoteText = dictDrill.quoteText,
            errorProneBlanks = dictDrill.errorProneBlanks,
            userInput = dictDrill.quoteText.replace(dictDrill.errorProneBlanks.first().char, "悦"),
            usedHint = false,
            elapsedMs = 9500L
        )

        composeRule.setContent {
            SinoDrillTheme(themeStyle = currentThemeStyle, colorMode = currentColorMode) {
                when (activeScreen) {
                    "study_context" -> StudyScreenContent(
                        state = StudyUiState(
                            loading = false,
                            wordbook = fx.wordbookSummaries.first().wordbook,
                            queue = List(12) {
                                QueuedStudyItem(
                                    targetType = "sense",
                                    targetId = targetSense.senseId,
                                    entryId = targetEntry.entryId,
                                    bucket = QueueBucket.REVIEW,
                                    mode = ExerciseMode.CONTEXT_CHOICE
                                )
                            },
                            cursor = 3,
                            question = contextQuestion,
                            showPinyin = true,
                            ratingPreviews = previews,
                            elapsedSeconds = 18,
                            streakCount = 3,
                            targetSealKey = targetEntry.etymologyBranches.firstOrNull()?.sealGlyphKey,
                            targetSealTradForm = targetEntry.etymologyBranches.firstOrNull()?.tradForm,
                            targetSealPathD = targetEntry.etymologyBranches.firstOrNull()?.sealGlyphKey?.let { fx.sealMap[it] }
                        ),
                        onBack = {},
                        onOpenEntryDetail = { _, _ -> },
                        onToggleBookmark = {},
                        onTogglePinyin = {},
                        onRequestHint = {},
                        onSpeakSentence = { _, _, _ -> },
                        onSubmitChoice = { _, _ -> },
                        onQuickEasyAndAdvance = {},
                        onOverrideRating = {},
                        onCommitAndNext = {}
                    )
                    "study_submitted" -> StudyScreenContent(
                        state = StudyUiState(
                            loading = false,
                            wordbook = fx.wordbookSummaries.first().wordbook,
                            queue = List(12) {
                                QueuedStudyItem(
                                    targetType = "sense",
                                    targetId = targetSense.senseId,
                                    entryId = targetEntry.entryId,
                                    bucket = QueueBucket.REVIEW,
                                    mode = ExerciseMode.CONTEXT_CHOICE
                                )
                            },
                            cursor = 3,
                            question = contextQuestion,
                            showPinyin = true,
                            selectedChoiceId = contextQuestion.choices.first { it.isCorrect }.id,
                            hasSubmitted = true,
                            isCorrect = true,
                            chosenRating = 3,
                            streakCount = 4,
                            ratingPreviews = previews,
                            elapsedSeconds = 7,
                            targetSealKey = targetEntry.etymologyBranches.firstOrNull()?.sealGlyphKey,
                            targetSealTradForm = targetEntry.etymologyBranches.firstOrNull()?.tradForm,
                            targetSealPathD = targetEntry.etymologyBranches.firstOrNull()?.sealGlyphKey?.let { fx.sealMap[it] }
                        ),
                        onBack = {},
                        onOpenEntryDetail = { _, _ -> },
                        onToggleBookmark = {},
                        onTogglePinyin = {},
                        onRequestHint = {},
                        onSpeakSentence = { _, _, _ -> },
                        onSubmitChoice = { _, _ -> },
                        onQuickEasyAndAdvance = {},
                        onOverrideRating = {},
                        onCommitAndNext = {}
                    )
                    "study_compare" -> StudyScreenContent(
                        state = StudyUiState(
                            loading = false,
                            wordbook = fx.wordbookSummaries.first().wordbook,
                            queue = List(12) {
                                QueuedStudyItem(
                                    targetType = "sense",
                                    targetId = bingCompareEntry.senses.first().senseId,
                                    entryId = bingCompareEntry.entryId,
                                    bucket = QueueBucket.REVIEW,
                                    mode = ExerciseMode.SAME_CHAR_COMPARE
                                )
                            },
                            cursor = 4,
                            question = compareQuestion ?: contextQuestion,
                            showPinyin = true,
                            selectedChoiceId = "A",
                            ratingPreviews = previews,
                            elapsedSeconds = 84
                        ),
                        onBack = {},
                        onOpenEntryDetail = { _, _ -> },
                        onToggleBookmark = {},
                        onTogglePinyin = {},
                        onRequestHint = {},
                        onSpeakSentence = { _, _, _ -> },
                        onSubmitChoice = { _, _ -> },
                        onQuickEasyAndAdvance = {},
                        onOverrideRating = {},
                        onCommitAndNext = {}
                    )
                    "etymology" -> EntryDetailScreenContent(
                        state = EntryDetailUiState(
                            loading = false,
                            entry = targetEntry,
                            sentences = entrySentences,
                            selectedBranchId = targetEntry.etymologyBranches.firstOrNull()?.branchId,
                            selectedSenseId = targetEntry.senses.firstOrNull()?.senseId,
                            sealPathsByKey = detailSealMap,
                            masteredSenseIds = targetEntry.senses.dropLast(1).map { it.senseId }.toSet(),
                            bookmarked = true
                        ),
                        onBack = {},
                        onToggleBookmark = {},
                        onSelectBranch = {},
                        onSelectSense = {},
                        onSpeak = { _, _, _ -> }
                    )
                    "etymology_extra" -> EntryDetailScreenContent(
                        state = EntryDetailUiState(
                            loading = false,
                            entry = extraShuowenEntry,
                            sentences = emptyList(),
                            selectedBranchId = extraShuowenEntry.etymologyBranches.firstOrNull()?.branchId,
                            selectedSenseId = extraShuowenEntry.senses.lastOrNull()?.senseId,
                            sealPathsByKey = emptyMap(),
                            masteredSenseIds = emptySet(),
                            bookmarked = false
                        ),
                        onBack = {},
                        onToggleBookmark = {},
                        onSelectBranch = {},
                        onSelectSense = {},
                        onSpeak = { _, _, _ -> }
                    )
                    "reader_cloze_lookup" -> PassageReaderScreenContent(
                        state = PassageReaderUiState(
                            loading = false,
                            passage = fx.passages.first(),
                            showTranslations = false,
                            readerMode = "cloze",
                            fontSizeSp = 19,
                            lookupSheet = ReaderLookupSheetState(
                                title = extraShuowenEntry.char,
                                annotation = null,
                                loadingDict = false,
                                dictEntries = listOf(extraShuowenEntry to emptyList()),
                                bookmarkedEntryIds = emptySet(),
                                extraDictInstalled = true
                            )
                        ),
                        onBack = {},
                        onToggleTranslations = {},
                        onToggleBookmark = {},
                        onSelectAnnotation = {},
                        onSpeakParagraph = { _, _, _ -> },
                        onOpenEntryDetail = { _, _ -> }
                    )
                    "wordbooks" -> WordbooksScreenContent(
                        state = WordbooksUiState(
                            stageFilter = "senior",
                            summaries = fx.wordbookSummaries,
                            activeWordbookId = fx.wordbookSummaries.first().wordbook.wordbookId,
                            themeStyle = ThemeStyle.MINIMAL,
                            colorMode = ColorMode.LIGHT,
                            textbookPacks = tbPacks,
                            installedPackIds = setOf("core-exam-v1", "textbook-g7a-v1", "textbook-hs-req1-v1")
                        ),
                        onSelectStageFilter = {},
                        onSelectWordbook = {},
                        onStartStudy = {},
                        onInstallPack = {},
                        onUninstallPack = {},
                        onInstallAllDevPacks = {},
                        onSelectStyle = {},
                        onSelectColorMode = {}
                    )
                    "stats" -> StatsScreenContent(
                        state = StatsUiState(
                            masteredSenses = 186,
                            totalSenses = 933,
                            masteredDrills = 42,
                            accuracyPercent = 91,
                            totalReviews = 615,
                            sevenDayCounts = listOf(
                                DayCount("12/4", 14),
                                DayCount("12/5", 22),
                                DayCount("12/6", 8),
                                DayCount("12/7", 31),
                                DayCount("12/8", 19),
                                DayCount("12/9", 26),
                                DayCount("12/10", 35)
                            ),
                            bookmarks = listOf(
                                BookmarkDisplayItem(
                                    BookmarkEntity("entry", targetEntry.entryId, null, "2026-12-10T10:00:00Z"),
                                    "词条「${targetEntry.char}」"
                                ),
                                BookmarkDisplayItem(
                                    BookmarkEntity("passage", fx.passages.first().passageId, null, "2026-12-09T18:00:00Z"),
                                    "课文《${fx.passages.first().title}》"
                                )
                            )
                        ),
                        onOpenSettings = {},
                        onOpenEntry = {},
                        onOpenPassage = {}
                    )
                    "settings" -> SettingsScreenContent(
                        settings = UserSettingsState(
                            themeStyle = currentThemeStyle,
                            colorMode = currentColorMode,
                            syncKey = "sinodrill-demo-key-2026-abcd"
                        ),
                        uiState = SettingsUiState(
                            updateStatus = "当前已是最新版本"
                        ),
                        onBack = {},
                        onSelectStyle = {},
                        onSelectColorMode = {},
                        onDailyNewLimitChange = {},
                        onDailyReviewLimitChange = {},
                        onTtsRateChange = {},
                        onEnableFuzzChange = {},
                        onAutoPlayTtsChange = {},
                        onExportBackupClick = {},
                        onImportBackupClick = {},
                        onDownloadMissingPacks = {},
                        onSyncKeyChange = {},
                        onGenerateSyncKey = {},
                        onSyncBidirectional = {},
                        onPullOnly = {},
                        onPushOnly = {},
                        onCheckForUpdates = {}
                    )
                    "study_punct_slots" -> StudyScreenContent(
                        state = StudyUiState(
                            loading = false,
                            studyCategory = "punctuation",
                            queueSource = "daily",
                            queue = listOf(
                                QueuedStudyItem("drill", punctDrill.drillId, null, QueueBucket.NEW, ExerciseMode.PUNCTUATION_DRILL)
                            ),
                            cursor = 0,
                            question = BuiltQuestion.PunctuationDrillQuestion(punctDrill),
                            punctSubMode = "slots",
                            punctSelectedBreaks = punctDrill.breakIndices.take(2).toSet(),
                            punctRevealedClueCount = 1,
                            hintVisible = true,
                            ratingPreviews = previews
                        ),
                        onBack = {},
                        onOpenEntryDetail = { _, _ -> },
                        onToggleBookmark = {},
                        onTogglePinyin = {},
                        onRequestHint = {},
                        onSpeakSentence = { _, _, _ -> },
                        onSubmitChoice = { _, _ -> },
                        onQuickEasyAndAdvance = {},
                        onOverrideRating = {},
                        onCommitAndNext = {}
                    )
                    "study_dict_tiles" -> StudyScreenContent(
                        state = StudyUiState(
                            loading = false,
                            studyCategory = "dictation",
                            queueSource = "daily",
                            queue = listOf(
                                QueuedStudyItem("drill", dictDrill.drillId, null, QueueBucket.NEW, ExerciseMode.DICTATION_DRILL)
                            ),
                            cursor = 0,
                            question = BuiltQuestion.DictationDrillQuestion(dictDrill),
                            dictSubMode = "tiles",
                            dictActiveBlankIndex = 1,
                            dictBlankAnswers = mapOf(0 to dictDrill.errorProneBlanks.first().char),
                            dictBlankOptions = dictDrill.errorProneBlanks.map { listOf(it.char) + it.distractors },
                            ratingPreviews = previews
                        ),
                        onBack = {},
                        onOpenEntryDetail = { _, _ -> },
                        onToggleBookmark = {},
                        onTogglePinyin = {},
                        onRequestHint = {},
                        onSpeakSentence = { _, _, _ -> },
                        onSubmitChoice = { _, _ -> },
                        onQuickEasyAndAdvance = {},
                        onOverrideRating = {},
                        onCommitAndNext = {}
                    )
                    "study_dict_blind_diff" -> StudyScreenContent(
                        state = StudyUiState(
                            loading = false,
                            studyCategory = "dictation",
                            queueSource = "daily",
                            queue = listOf(
                                QueuedStudyItem("drill", dictDrill.drillId, null, QueueBucket.NEW, ExerciseMode.DICTATION_DRILL)
                            ),
                            cursor = 0,
                            question = BuiltQuestion.DictationDrillQuestion(dictDrill),
                            dictSubMode = "blind",
                            hasSubmitted = true,
                            isCorrect = dictBlindGrade.isCorrect,
                            chosenRating = dictBlindGrade.recommendedRating,
                            dictBlindGrade = dictBlindGrade,
                            ratingPreviews = previews
                        ),
                        onBack = {},
                        onOpenEntryDetail = { _, _ -> },
                        onToggleBookmark = {},
                        onTogglePinyin = {},
                        onRequestHint = {},
                        onSpeakSentence = { _, _, _ -> },
                        onSubmitChoice = { _, _ -> },
                        onQuickEasyAndAdvance = {},
                        onOverrideRating = {},
                        onCommitAndNext = {}
                    )
                }
            }
        }

        capturePng("02_study_context_paper_light.png")

        activeScreen = "study_submitted"
        composeRule.onNodeWithText("下一题").assertIsDisplayed()
        capturePng("02b_study_submitted_paper_light.png")

        currentThemeStyle = ThemeStyle.MINIMAL
        currentColorMode = ColorMode.DARK
        activeScreen = "study_compare"
        capturePng("03_study_compare_minimal_dark.png")

        currentThemeStyle = ThemeStyle.PAPER
        currentColorMode = ColorMode.LIGHT
        activeScreen = "etymology"
        capturePng("04_etymology_paper_light.png")
        composeRule.onNodeWithText("本义 → 引申义演进图谱").performScrollTo().assertIsDisplayed()
        capturePng("04c_etymology_graph_paper_light.png")

        activeScreen = "etymology_extra"
        capturePng("04b_etymology_shuowen_duan.png")

        activeScreen = "reader_cloze_lookup"
        composeRule.onNodeWithText("全库秒查 · 「业」").assertIsDisplayed()
        composeRule.onNodeWithText("职业，行业，生计", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("以……为职业（意动用法）", substring = true).assertIsDisplayed()
        capturePng("06b_passage_cloze_lookup_paper_light.png")

        currentThemeStyle = ThemeStyle.MINIMAL
        currentColorMode = ColorMode.LIGHT
        activeScreen = "settings"
        capturePng("09_settings_minimal_light.png")

        currentThemeStyle = ThemeStyle.MINIMAL
        currentColorMode = ColorMode.DARK
        activeScreen = "settings"
        composeRule.onNodeWithText("外观主题设置").assertIsDisplayed()
        capturePng("09b_settings_minimal_dark.png")
        composeRule.onNodeWithText("同步口令（网页端与手机端填写同一口令即可同步）").performScrollTo().assertIsDisplayed()

        currentThemeStyle = ThemeStyle.PAPER
        currentColorMode = ColorMode.LIGHT
        activeScreen = "study_punct_slots"
        composeRule.onNodeWithText("提交断句 (2 处)").assertIsDisplayed()
        capturePng("11_study_punctuation_slots_paper_light.png")

        activeScreen = "study_dict_tiles"
        composeRule.onNodeWithText("挖空点选").assertIsDisplayed()
        capturePng("12_study_dictation_tiles_paper_light.png")

        activeScreen = "study_dict_blind_diff"
        composeRule.onNodeWithText("易错字需巩固", substring = true).performScrollTo().assertIsDisplayed()
        capturePng("13_study_dictation_blind_diff_paper_light.png")
    }

    @Test
    fun renderV130Modals_privacyAndQuotaSheet() {
        val fx = loadFixture()
        val privacyPolicy = json.decodeFromString<com.sinodrill.app.core.model.PrivacyPolicy>(
            resolvePublicDir().resolve("legal/privacy_policy.json").readText(Charsets.UTF_8)
        )
        var mode by mutableStateOf("privacy")

        composeRule.setContent {
            SinoDrillTheme(themeStyle = ThemeStyle.PAPER, colorMode = ColorMode.LIGHT) {
                if (mode == "privacy") {
                    PrivacyConsentDialog(
                        policy = privacyPolicy,
                        onAccept = {},
                        onDeclineAndExit = {}
                    )
                } else {
                    DashboardScreenContent(
                        state = DashboardUiState(
                            loading = false,
                            activeSummary = fx.wordbookSummaries.first(),
                            dueCount = 12,
                            newCount = 15,
                            todayDone = 6,
                            totalSessionCount = 27,
                            yesterdayLearnDueCount = 4,
                            dailyNewLimit = 15,
                            dailyReviewLimit = 80,
                            dailyMixedExamPerMode = 3,
                            mixedSessionModules = setOf("vocab_core", "punctuation_drill")
                        ),
                        onStartStudy = { _, _, _ -> },
                        onOpenWordbooks = {},
                        onOpenProfile = {},
                        initialQuotaSheetOpen = true
                    )
                }
            }
        }

        composeRule.onNodeWithText("同意并继续").assertIsDisplayed()
        capturePng("15_privacy_consent_dialog.png")

        mode = "quota"
        composeRule.onNodeWithText("调节每日练习配额").assertIsDisplayed()
        capturePng("16_dashboard_quota_sheet.png")
    }
}
