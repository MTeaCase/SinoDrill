package com.sinodrill.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sinodrill.app.core.backup.BackupImportMode
import com.sinodrill.app.core.backup.BackupManager
import com.sinodrill.app.core.backup.CloudSyncClient
import com.sinodrill.app.core.backup.CloudSyncResult
import com.sinodrill.app.core.fsrs.FsrsConfigLoader
import com.sinodrill.app.core.fsrs.FsrsEngine
import com.sinodrill.app.core.model.BackupUserSettings
import com.sinodrill.app.core.model.BackupV1
import com.sinodrill.app.core.model.ExerciseMode
import com.sinodrill.app.core.model.FsrsCardState
import com.sinodrill.app.data.db.CultureDrillEntity
import com.sinodrill.app.data.db.LexiconIndexEntity
import com.sinodrill.app.data.db.ReviewLogEntity
import com.sinodrill.app.data.db.SenseEntity
import com.sinodrill.app.data.db.SinoDrillDatabase
import com.sinodrill.app.data.db.TranslationDrillEntity
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import com.sinodrill.app.data.study.StudyRepository
import kotlinx.coroutines.runBlocking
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PerfAndSyncV134Test {

    private lateinit var context: Context
    private lateinit var db: SinoDrillDatabase
    private lateinit var prefs: UserPreferencesRepository
    private lateinit var fsrsEngine: FsrsEngine
    private lateinit var repo: StudyRepository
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
        repo = StudyRepository(db, fsrsEngine, prefs, json)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun searchLexicon_escapesLikeWildcards_andSupportsPaginationPast80() = runBlocking {
        val rows = (1..105).map { i ->
            val gloss = when (i) {
                1 -> "百分号100%特殊测试"
                2 -> "下划线_特殊测试"
                else -> "普通词义$i"
            }
            LexiconIndexEntity(
                entryId = "e_sw_%03d".format(i),
                packId = "extra-shuowen-dict-v1",
                char = if (i <= 2) "测$i" else "字$i",
                category = "shici",
                sourceTier = 2,
                hasTextbookAlign = false,
                tradForms = "",
                primaryTradForm = "",
                primarySealKey = null,
                pinyinsDisplay = "zi",
                pinyinNorm = "zi",
                radical = "口",
                previewGloss = gloss,
                senseCount = 1,
                searchTokens = gloss
            )
        }
        db.contentDao().upsertLexiconIndex(rows)

        // % and _ must match literally, not act as SQL wildcards matching all 105 rows
        val percentHits = repo.searchLexicon("%", scope = "all", category = "all", limit = 50, offset = 0)
        assertEquals(listOf("e_sw_001"), percentHits.map { it.entryId })

        val underscoreHits = repo.searchLexicon("_", scope = "all", category = "all", limit = 50, offset = 0)
        assertEquals(listOf("e_sw_002"), underscoreHits.map { it.entryId })

        // True pagination beyond the old hard LIMIT 80
        val page1 = repo.searchLexicon("", scope = "all", category = "all", limit = 80, offset = 0)
        val page2 = repo.searchLexicon("", scope = "all", category = "all", limit = 80, offset = 80)
        assertEquals(80, page1.size)
        assertEquals(25, page2.size)
        val overlap = page1.map { it.entryId }.toSet().intersect(page2.map { it.entryId }.toSet())
        assertTrue("Pages must not overlap: $overlap", overlap.isEmpty())
    }

    @Test
    fun mistakeQueueAndWordbookPreviewBatch_resolveTargetsWithoutFullScan() = runBlocking {
        db.contentDao().upsertSenses(
            listOf(
                SenseEntity(
                    senseId = "s_a_1", entryId = "e_a", branchId = "b1", packId = "core-exam-v1",
                    tradForm = "爱", pinyin = "ài", pos = "动", gloss = "怜爱", textbookGlossAlign = "",
                    mnemonicTip = "", conflictGroup = null, verified = true,
                    stageTagsJson = "[]", grammarTagsJson = "[]", extraDistractorsJson = "[]"
                ),
                SenseEntity(
                    senseId = "s_a_2", entryId = "e_a", branchId = "b1", packId = "core-exam-v1",
                    tradForm = "爱", pinyin = "ài", pos = "动", gloss = "吝惜", textbookGlossAlign = "",
                    mnemonicTip = "", conflictGroup = null, verified = true,
                    stageTagsJson = "[]", grammarTagsJson = "[]", extraDistractorsJson = "[]"
                )
            )
        )
        db.contentDao().upsertTranslationDrills(
            listOf(
                TranslationDrillEntity(
                    drillId = "d_tr_01", packId = "extra-exam-v2", sourceText = "学而不思则罔",
                    referenceTranslation = "只学习不思考就会迷茫", scoringPointsJson = "[]",
                    sourceWork = "论语", sourceAuthor = null, sourceDynasty = null,
                    textbookVolume = null, isTextbook = true, stageTagsJson = "[]", difficulty = 1,
                    contextPinyinJson = "[]", ttsText = "学而不思则罔", audioKey = "a1", verified = true
                )
            )
        )
        db.contentDao().upsertCultureDrills(
            listOf(
                CultureDrillEntity(
                    drillId = "d_cu_01", packId = "extra-exam-v2", subtype = "concept_choice",
                    category = "guanzhi", term = "致仕", summary = "辞官", prompt = "何谓致仕？",
                    contextSentence = null, highlightSpanJson = null, optionsJson = "[]",
                    explanation = "", mnemonicTip = "", sourceWork = "史记", sourceAuthor = null,
                    sourceDynasty = null, textbookVolume = null, isTextbook = true,
                    stageTagsJson = "[]", difficulty = 1, contextPinyinJson = "[]",
                    ttsText = "致仕", audioKey = "a2", verified = true
                )
            )
        )
        db.userStateDao().upsertReviewLogs(
            listOf(
                ReviewLogEntity(
                    logId = "log_s1", targetType = "sense", targetId = "s_a_1",
                    exerciseMode = "context_choice", sentenceId = null, rating = 1,
                    stateBefore = "New", dueBeforeIso = "2026-12-18T00:00:00Z",
                    stabilityBefore = 0.0, difficultyBefore = 0.0, elapsedDays = 0.0,
                    scheduledDays = 1.0, responseMs = 3000, usedHint = false, isCorrect = false,
                    reviewedAtIso = "2026-12-18T10:00:00Z"
                ),
                ReviewLogEntity(
                    logId = "log_t1", targetType = "drill", targetId = "d_tr_01",
                    exerciseMode = "translation_drill", sentenceId = null, rating = 1,
                    stateBefore = "New", dueBeforeIso = "2026-12-18T00:00:00Z",
                    stabilityBefore = 0.0, difficultyBefore = 0.0, elapsedDays = 0.0,
                    scheduledDays = 1.0, responseMs = 4000, usedHint = false, isCorrect = false,
                    reviewedAtIso = "2026-12-18T10:01:00Z"
                ),
                ReviewLogEntity(
                    logId = "log_c1", targetType = "drill", targetId = "d_cu_01",
                    exerciseMode = "culture_drill", sentenceId = null, rating = 1,
                    stateBefore = "New", dueBeforeIso = "2026-12-18T00:00:00Z",
                    stabilityBefore = 0.0, difficultyBefore = 0.0, elapsedDays = 0.0,
                    scheduledDays = 1.0, responseMs = 2500, usedHint = false, isCorrect = false,
                    reviewedAtIso = "2026-12-18T10:02:00Z"
                )
            )
        )

        val senseIdsMap = repo.getSenseIdsByEntryIdsMap(listOf("e_a", "e_missing"))
        assertEquals(listOf("s_a_1", "s_a_2"), senseIdsMap["e_a"]?.sorted())
        assertFalse(senseIdsMap.containsKey("e_missing"))

        val allQueue = repo.loadMistakeRetestQueue("all")
        assertEquals(3, allQueue.size)
        assertTrue(allQueue.any { it.targetId == "s_a_1" && it.entryId == "e_a" })
        assertTrue(allQueue.any { it.targetId == "d_tr_01" && it.mode == ExerciseMode.TRANSLATION_DRILL })
        assertTrue(allQueue.any { it.targetId == "d_cu_01" && it.mode == ExerciseMode.CULTURE_DRILL })

        val transOnly = repo.loadMistakeRetestQueue("translation")
        assertEquals(listOf("d_tr_01"), transOnly.map { it.targetId })
    }

    @Test
    fun backupAndCloudSync_mergeAndSyncReadPassages() = runBlocking {
        prefs.replaceReadPassages(listOf("p_g7a_01", "p_g7a_02"))
        val backupManager = BackupManager(db, prefs, json)

        val exported = backupManager.exportBackup()
        assertEquals(listOf("p_g7a_01", "p_g7a_02"), exported.readPassages)

        // SMART_MERGE unions read_passages even when overwriteSettings = false
        val remoteBackup = BackupV1(
            schemaVersion = 1,
            exportedAt = "2026-12-20T00:00:00Z",
            clientPlatform = "web",
            fsrsConfigVersion = "fsrs-6-v2-daily",
            settings = BackupUserSettings(
                themeStyle = "paper",
                colorMode = "light",
                activeWordbookId = "wb_gk_120_shici"
            ),
            readPassages = listOf("p_g7a_02", "p_h1a_01")
        )
        backupManager.importBackupObject(
            backup = remoteBackup,
            mode = BackupImportMode.SMART_MERGE,
            overwriteSettings = false
        )
        assertEquals(
            setOf("p_g7a_01", "p_g7a_02", "p_h1a_01"),
            prefs.getCurrentSettings().readPassageIds
        )

        // CloudSync pushes when local read_passages has an entry absent from remote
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
                        .header("ETag", "\"etag-rp-1\"")
                        .body(remoteJson.toResponseBody("application/json".toMediaType()))
                        .build()
                } else {
                    pushCount.incrementAndGet()
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("""{"ok":true,"etag":"\"etag-rp-2\"","updated_at":"2026-12-20T00:01:00Z","size_bytes":256}""".toResponseBody("application/json".toMediaType()))
                        .build()
                }
            })
            .build()
        val syncClient = CloudSyncClient(client, backupManager, prefs, json)
        val syncRes = syncClient.sync("AbCdEfGhIjKlMnOpQrStUvWxYz012345", overwriteSettings = false)
        assertEquals(CloudSyncResult.Action.MERGED_AND_PUSHED, syncRes.action)
        assertEquals(1, pushCount.get())

        // REPLACE_ALL overwrites read_passages cleanly
        backupManager.importBackupObject(
            backup = remoteBackup,
            mode = BackupImportMode.REPLACE_ALL,
            overwriteSettings = false
        )
        assertEquals(
            setOf("p_g7a_02", "p_h1a_01"),
            prefs.getCurrentSettings().readPassageIds
        )
    }
}
