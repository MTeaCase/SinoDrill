package com.sinodrill.app

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.sinodrill.app.core.backup.BackupManager
import com.sinodrill.app.core.backup.CloudSyncClient
import com.sinodrill.app.core.backup.CloudSyncResult
import com.sinodrill.app.core.fsrs.FsrsConfigLoader
import com.sinodrill.app.core.fsrs.FsrsEngine
import com.sinodrill.app.core.model.BackupUserSettings
import com.sinodrill.app.core.model.BackupV1
import com.sinodrill.app.core.model.FsrsCardState
import com.sinodrill.app.core.tts.TtsController
import com.sinodrill.app.data.db.CultureDrillEntity
import com.sinodrill.app.data.db.DrillStateEntity
import com.sinodrill.app.data.db.EntryEntity
import com.sinodrill.app.data.db.SenseEntity
import com.sinodrill.app.data.db.SenseStateEntity
import com.sinodrill.app.data.db.SentenceEntity
import com.sinodrill.app.data.db.SinoDrillDatabase
import com.sinodrill.app.data.db.TranslationDrillEntity
import com.sinodrill.app.data.db.WordbookEntity
import com.sinodrill.app.data.pack.PackDownloadWorker
import com.sinodrill.app.data.pack.PackRepository
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import com.sinodrill.app.data.study.StudyRepository
import com.sinodrill.app.data.update.AppUpdateChecker
import com.sinodrill.app.ui.viewmodel.MainViewModel
import com.sinodrill.app.ui.viewmodel.StatsViewModel
import com.sinodrill.app.ui.viewmodel.StudyViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AuditV133FixesTest {

    private lateinit var context: Context
    private lateinit var db: SinoDrillDatabase
    private lateinit var prefs: UserPreferencesRepository
    private lateinit var fsrsEngine: FsrsEngine
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val publicDir = listOf(File("../public"), File("public"), File("../../public"))
            .firstOrNull { it.isDirectory }
            ?: error("Unable to locate public dir")
        val fsrsCfg = FsrsConfigLoader.parse(File(publicDir, "schema/fsrs_config.json").readText())
        fsrsEngine = FsrsEngine(fsrsCfg)
        db = Room.inMemoryDatabaseBuilder(context, SinoDrillDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = UserPreferencesRepository(context)
        runCatching {
            WorkManager.initialize(context, Configuration.Builder().build())
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    // --- A-01: commitStudyLearn onlyIfNew + getLearnCultureCards empty when finished ---
    @Test
    fun a01_commitStudyLearn_neverOverwritesExistingReviewOrMasteredCard_andCultureReturnsEmptyWhenFinished() =
        runBlocking {
            val repo = StudyRepository(db, fsrsEngine, prefs, json)

            val masteredSense = SenseStateEntity(
                senseId = "s_mastered_01",
                state = FsrsCardState.Review.name,
                dueEpochMs = Instant.parse("2027-01-20T00:00:00Z").toEpochMilli(),
                dueIso = "2027-01-20T00:00:00Z",
                stability = 42.5,
                difficulty = 3.2,
                elapsedDays = 10.0,
                scheduledDays = 42.0,
                learningSteps = 0,
                reps = 6,
                lapses = 2,
                lastReviewIso = "2026-12-10T00:00:00Z",
                recentSentenceIdsJson = "[\"sent_1\"]"
            )
            db.userStateDao().upsertSenseState(masteredSense)

            val skippedSense = repo.commitStudyLearn("sense", "s_mastered_01", "learn_tomorrow")
            assertFalse("Existing Review sense must not be overwritten", skippedSense)
            val afterSense = db.userStateDao().getSenseState("s_mastered_01")!!
            assertEquals(42.5, afterSense.stability, 1e-6)
            assertEquals(6, afterSense.reps)
            assertEquals(2, afterSense.lapses)
            assertEquals("[\"sent_1\"]", afterSense.recentSentenceIdsJson)
            assertTrue(db.userStateDao().getAllReviewLogs().none { it.targetId == "s_mastered_01" })

            // Culture drill already learned -> commitStudyLearn skips & getLearnCultureCards returns empty
            db.contentDao().upsertCultureDrills(
                listOf(
                    CultureDrillEntity(
                        drillId = "d_cult_test_01",
                        packId = "extra-exam-v2",
                        subtype = "concept_choice",
                        category = "official",
                        term = "拜",
                        summary = "授予官职",
                        prompt = "选出正确解说",
                        contextSentence = "拜为上卿",
                        highlightSpanJson = null,
                        optionsJson = "[]",
                        explanation = "说明",
                        mnemonicTip = "提示",
                        sourceWork = "史记",
                        sourceAuthor = "司马迁",
                        sourceDynasty = "西汉",
                        textbookVolume = null,
                        isTextbook = false,
                        stageTagsJson = "[\"senior\"]",
                        difficulty = 1,
                        contextPinyinJson = "[]",
                        ttsText = "拜为上卿",
                        audioKey = "k",
                        verified = true
                    )
                )
            )
            val firstCommit = repo.commitStudyLearn("drill", "d_cult_test_01", "learn_tomorrow")
            assertTrue(firstCommit)
            val secondCommit = repo.commitStudyLearn("drill", "d_cult_test_01", "skip_familiar")
            assertFalse("Already learned culture card must be skipped", secondCommit)
            val remaining = repo.getLearnCultureCards("official", groupLimit = 5)
            assertTrue("Finished culture category must return empty list (no fallback)", remaining.isEmpty())
            assertEquals(
                1,
                db.userStateDao().getAllReviewLogs().count { it.targetId == "d_cult_test_01" && it.exerciseMode == "study_learn" }
            )
        }

    // --- A-02: MainViewModel privacy gate blocks update requests before consent ---
    @Test
    fun a02_mainViewModel_settingsStartsNull_andDefersUpdateCheckUntilPrivacyAccepted() = runBlocking {
        val dispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            prefs.setPrivacyAcceptedVersion(0)
            prefs.setLastUpdateCheckEpochMs(0L)
            val requestCount = AtomicInteger(0)
            val client = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    requestCount.incrementAndGet()
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                })
                .build()
            val packRepo = PackRepository(context, db, client, json)
            val checker = AppUpdateChecker(context, client, json, prefs)
            val tts = TtsController(context)
            val vm = MainViewModel(context, packRepo, prefs, checker, tts)

            assertNull("settings must start null to avoid consent dialog flash", vm.settings.value)
            kotlinx.coroutines.delay(400L)
            assertEquals("No HTTP request may fire before privacy consent", 0, requestCount.get())

            vm.acceptPrivacyPolicy()
            withTimeout(5_000L) {
                while (requestCount.get() < 1) {
                    kotlinx.coroutines.delay(50L)
                }
            }
            assertTrue("Update check should run only after privacy consent", requestCount.get() >= 1)
        } finally {
            Dispatchers.resetMain()
        }
    }

    // --- A-03: StudyViewModel atomic advance guard & queue job cancellation ---
    @Test
    fun a03_studyViewModel_preventsDoubleCommitOnRapidAdvance_andHandlesRapidCategorySwitch() = runBlocking {
        // Use StandardTestDispatcher-like paused main dispatcher? Unconfined runs synchronously until IO;
        // verify real StudyViewModel double commitAndNext() writes exactly 1 review log and increments sessionDoneCount by 1.
        val dispatcher = kotlinx.coroutines.test.StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            prefs.setShowFsrsRatingBar(true)
            prefs.setActiveWordbookId("wb_test_a03")
            db.contentDao().upsertWordbooks(
                listOf(
                    WordbookEntity(
                        wordbookId = "wb_test_a03",
                        packId = "core-exam-v1",
                        title = "测试词书",
                        stage = "senior",
                        kind = "core",
                        textbookVolume = null,
                        description = "desc",
                        orderIndex = 1,
                        entryIdsJson = "[\"e_a03\"]",
                        drillIdsJson = "[]"
                    )
                )
            )
            db.contentDao().upsertEntries(
                listOf(
                    EntryEntity("e_a03", "core-exam-v1", "学", "shici", "子", "⿱𰀉子", "[\"senior\"]", "[\"wb_test_a03\"]", "[]")
                )
            )
            db.contentDao().upsertSenses(
                listOf(
                    SenseEntity(
                        senseId = "s_a03_01",
                        entryId = "e_a03",
                        branchId = "b1",
                        packId = "core-exam-v1",
                        tradForm = "學",
                        pinyin = "xué",
                        pos = "动词",
                        gloss = "学习",
                        textbookGlossAlign = "学习",
                        mnemonicTip = "",
                        conflictGroup = null,
                        verified = true,
                        stageTagsJson = "[\"senior\"]",
                        grammarTagsJson = "[]",
                        extraDistractorsJson = "[\"停止\",\"放弃\",\"离开\"]"
                    )
                )
            )
            db.contentDao().upsertSentences(
                listOf(
                    SentenceEntity(
                        sentenceId = "sent_a03_01",
                        entryId = "e_a03",
                        senseId = "s_a03_01",
                        packId = "core-exam-v1",
                        text = "学不可以已",
                        targetStart = 0,
                        targetEnd = 1,
                        translation = "学习不可以停止",
                        sourceWork = "劝学",
                        sourceAuthor = "荀子",
                        sourceDynasty = "战国",
                        textbookVolume = "hs-req1",
                        isTextbook = true,
                        contextPinyinJson = "[]",
                        ttsText = "学不可以已",
                        audioKey = "k",
                        verified = true,
                        stageTagsJson = "[\"senior\"]",
                        grammarTagsJson = "[]"
                    )
                )
            )

            val repo = StudyRepository(db, fsrsEngine, prefs, json)
            val packRepo = PackRepository(context, db, OkHttpClient(), json)
            val vm = StudyViewModel(
                savedStateHandle = SavedStateHandle(mapOf("mode" to "context_choice")),
                studyRepository = repo,
                packRepository = packRepo,
                fsrsEngine = fsrsEngine,
                preferences = prefs,
                workManager = WorkManager.getInstance(context),
                json = json,
                ttsController = TtsController(context)
            )

            withTimeout(5_000L) {
                while (vm.uiState.value.question == null) {
                    dispatcher.scheduler.runCurrent()
                    kotlinx.coroutines.delay(20L)
                }
            }
            // Wait until showFsrsRatingBar=true propagates from DataStore
            withTimeout(5_000L) {
                while (!vm.uiState.value.showFsrsRatingBar) {
                    dispatcher.scheduler.runCurrent()
                    kotlinx.coroutines.delay(20L)
                }
            }

            vm.submitChoice("s_a03_01", correct = true)
            dispatcher.scheduler.runCurrent()
            assertTrue(vm.uiState.value.hasSubmitted)
            assertFalse(vm.uiState.value.hasAutoCommitted)

            // Double-tap commitAndNext() on the same main frame before coroutine completes
            vm.commitAndNext()
            vm.commitAndNext()
            withTimeout(5_000L) {
                while (vm.uiState.value.sessionDoneCount == 0) {
                    dispatcher.scheduler.runCurrent()
                    kotlinx.coroutines.delay(20L)
                }
            }
            // Pump one more cycle without advanceUntilIdle() (StudyViewModel has an active 500ms timer loop)
            repeat(5) {
                dispatcher.scheduler.runCurrent()
                kotlinx.coroutines.delay(20L)
            }
            val logs = db.userStateDao().getAllReviewLogs().filter { it.targetId == "s_a03_01" }
            assertEquals("Double-tap commitAndNext must only log once", 1, logs.size)
            assertEquals("Double-tap commitAndNext must only advance count once", 1, vm.uiState.value.sessionDoneCount)

            // Rapid category switches settle cleanly on the latest requested category
            vm.switchStudyCategory("punctuation")
            vm.switchStudyCategory("dictation")
            vm.switchStudyCategory("translation")
            repeat(5) {
                dispatcher.scheduler.runCurrent()
                kotlinx.coroutines.delay(20L)
            }
            assertEquals("translation", vm.uiState.value.studyCategory)
        } finally {
            Dispatchers.resetMain()
        }
    }

    // --- A-06: PackDownloadWorker merges statuses by priority & emits friendly Chinese errors ---
    @Test
    fun a06_packDownloadWorker_prioritizesActiveAndSucceededOverStaleFailed_andFriendlyErrors() {
        val mergedRunningOverFailed = PackDownloadWorker.mergeWorkSnapshotsByPack(
            listOf(
                PackDownloadWorker.Companion.PackWorkSnapshot("textbook-g7a-v1", WorkInfo.State.RUNNING, completedShards = 2, totalShards = 4),
                PackDownloadWorker.Companion.PackWorkSnapshot("textbook-g7a-v1", WorkInfo.State.FAILED, error = "旧失败记录")
            )
        )
        assertTrue(mergedRunningOverFailed["textbook-g7a-v1"]!!.isRunning)
        assertEquals(2, mergedRunningOverFailed["textbook-g7a-v1"]!!.completedShards)
        assertNull(mergedRunningOverFailed["textbook-g7a-v1"]!!.error)

        val mergedSucceededOverFailed = PackDownloadWorker.mergeWorkSnapshotsByPack(
            listOf(
                PackDownloadWorker.Companion.PackWorkSnapshot("textbook-g7b-v1", WorkInfo.State.SUCCEEDED),
                PackDownloadWorker.Companion.PackWorkSnapshot("textbook-g7b-v1", WorkInfo.State.FAILED, error = "旧失败记录")
            )
        )
        assertFalse(mergedSucceededOverFailed["textbook-g7b-v1"]!!.isRunning)
        assertNull(mergedSucceededOverFailed["textbook-g7b-v1"]!!.error)

        val ioMsg = PackDownloadWorker.toFriendlyErrorMessage(IOException("Connection reset by peer"))
        assertFalse(ioMsg.contains("Connection"))
        val secMsg = PackDownloadWorker.toFriendlyErrorMessage(SecurityException("SHA-256 mismatch"))
        assertFalse(secMsg.contains("SHA-256"))
    }

    // --- A-09: Non-core entry/sense batch resolution & translation/culture bookmark titles ---
    @Test
    fun a09_statsViewModel_resolvesTranslationCultureAndNonCoreBookmarksWithoutRawIds() = runBlocking {
        val dispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            val repo = StudyRepository(db, fsrsEngine, prefs, json)
            db.contentDao().upsertEntries(
                listOf(
                    EntryEntity("e_extra_shuowen", "extra-shuowen-dict-v1", "亼", "shici", "人", "⿱亼", "[]", "[]", "[]")
                )
            )
            db.contentDao().upsertSenses(
                listOf(
                    SenseEntity(
                        senseId = "s_extra_01",
                        entryId = "e_extra_shuowen",
                        branchId = "b1",
                        packId = "extra-shuowen-dict-v1",
                        tradForm = "亼",
                        pinyin = "jí",
                        pos = "动词",
                        gloss = "聚合",
                        textbookGlossAlign = "",
                        mnemonicTip = "",
                        conflictGroup = null,
                        verified = true,
                        stageTagsJson = "[]",
                        grammarTagsJson = "[]",
                        extraDistractorsJson = "[]"
                    )
                )
            )
            db.contentDao().upsertTranslationDrills(
                listOf(
                    TranslationDrillEntity(
                        drillId = "d_trans_bm_01",
                        packId = "extra-exam-v2",
                        sourceText = "学不可以已",
                        referenceTranslation = "学习不可以停止",
                        scoringPointsJson = "[]",
                        sourceWork = "劝学",
                        sourceAuthor = "荀子",
                        sourceDynasty = "战国",
                        textbookVolume = "hs-req1",
                        isTextbook = true,
                        stageTagsJson = "[\"senior\"]",
                        difficulty = 1,
                        contextPinyinJson = "[]",
                        ttsText = "学不可以已",
                        audioKey = "k",
                        verified = true
                    )
                )
            )
            db.contentDao().upsertCultureDrills(
                listOf(
                    CultureDrillEntity(
                        drillId = "d_cult_bm_01",
                        packId = "extra-exam-v2",
                        subtype = "concept_choice",
                        category = "official",
                        term = "致仕",
                        summary = "官员辞职退休",
                        prompt = "选出正确项",
                        contextSentence = null,
                        highlightSpanJson = null,
                        optionsJson = "[]",
                        explanation = "说明",
                        mnemonicTip = "提示",
                        sourceWork = "汉书",
                        sourceAuthor = "班固",
                        sourceDynasty = "东汉",
                        textbookVolume = null,
                        isTextbook = false,
                        stageTagsJson = "[\"senior\"]",
                        difficulty = 1,
                        contextPinyinJson = "[]",
                        ttsText = "致仕",
                        audioKey = "k",
                        verified = true
                    )
                )
            )

            repo.toggleBookmark("sense", "s_extra_01")
            repo.toggleBookmark("drill", "d_trans_bm_01")
            repo.toggleBookmark("drill", "d_cult_bm_01")
            repo.toggleBookmark("drill", "d_missing_999")

            // Direct batch lookup verification
            assertEquals("亼", repo.getEntriesByIdsMap(listOf("e_extra_shuowen"))["e_extra_shuowen"]?.char)
            assertEquals("聚合", repo.getSensesByIdsMap(listOf("s_extra_01"))["s_extra_01"]?.second?.gloss)

            val statsVm = StatsViewModel(context, repo, prefs, fsrsEngine)
            val state = withTimeout(5_000L) {
                statsVm.uiState.first { it.bookmarks.size == 4 }
            }
            val titles = state.bookmarks.map { it.title }
            assertTrue("Expected extra sense title in $titles", titles.any { it.contains("亼") && it.contains("聚合") })
            assertTrue("Expected translation title in $titles", titles.any { it == "《劝学》翻译" })
            assertTrue("Expected culture title in $titles", titles.any { it == "文化常识 · 致仕" })
            assertTrue("Expected Chinese fallback in $titles", titles.any { it.contains("所属分册未安装") })
            assertTrue("Must never leak raw drill IDs: $titles", titles.none { it.contains("d_trans_bm_01") || it.contains("d_missing_999") })
        } finally {
            Dispatchers.resetMain()
        }
    }

    // --- A-14: CloudSyncClient.Merged pushes when local settings differ from remote ---
    @Test
    fun a14_cloudSyncClient_mergedBranchPushesWhenLocalSettingsDifferFromRemote() = runBlocking {
        prefs.setDailyNewLimit(35)
        prefs.saveSyncRemoteMeta(etag = null, updatedAt = null, contentHash = null, updateEtag = true, updateUpdatedAt = true, updateContentHash = true)
        val remoteBackup = BackupV1(
            schemaVersion = 1,
            exportedAt = "2026-12-20T00:00:00Z",
            clientPlatform = "web",
            fsrsConfigVersion = "fsrs-6-v2-daily",
            settings = BackupUserSettings(
                themeStyle = "paper",
                colorMode = "light",
                activeWordbookId = "wb_gk_120_shici",
                dailyNewLimit = 15
            )
        )
        val remoteJson = json.encodeToString(remoteBackup)
        val pushCount = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val path = chain.request().url.encodedPath
                if (path.endsWith("/api/sync/pull")) {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("ETag", "\"etag-1\"")
                        .body(remoteJson.toResponseBody("application/json".toMediaType()))
                        .build()
                } else {
                    pushCount.incrementAndGet()
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("""{"ok":true,"etag":"\"etag-2\"","updated_at":"2026-12-20T00:01:00Z","size_bytes":512}""".toResponseBody("application/json".toMediaType()))
                        .build()
                }
            })
            .build()
        val backupManager = BackupManager(db, prefs, json)
        val syncClient = CloudSyncClient(client, backupManager, prefs, json)
        val res = syncClient.sync("AbCdEfGhIjKlMnOpQrStUvWxYz012345", overwriteSettings = false)
        assertEquals(CloudSyncResult.Action.MERGED_AND_PUSHED, res.action)
        assertEquals(1, pushCount.get())
    }

    // --- Parity: FsrsEngine daily mode aligns 1-day interval to next day 04:00 CST ---
    @Test
    fun fsrsEngine_dailyMode_alignsOneDayIntervalToNextMorning0400Cst() {
        val lateNight = Instant.parse("2026-12-20T14:00:00Z") // 22:00 CST
        val next = fsrsEngine.review(current = null, ratingValue = 1, now = lateNight, enableFuzz = false)
        assertEquals(1.0, next.scheduledDays, 1e-4)
        assertEquals(Instant.parse("2026-12-20T20:00:00Z"), next.due) // 2026-12-21 04:00 CST
    }
}
