package com.sinodrill.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sinodrill.app.core.backup.BackupManager
import com.sinodrill.app.core.backup.CloudSyncClient
import com.sinodrill.app.core.backup.CloudSyncResult
import com.sinodrill.app.core.model.BackupReviewLog
import com.sinodrill.app.core.model.BackupUserSettings
import com.sinodrill.app.core.model.BackupV1
import com.sinodrill.app.core.model.DrillChoice
import com.sinodrill.app.core.model.EntriesShard
import com.sinodrill.app.core.model.Entry
import com.sinodrill.app.core.model.EtymologyBranch
import com.sinodrill.app.core.model.FsrsCardState
import com.sinodrill.app.core.model.GrammarDrill
import com.sinodrill.app.core.model.GrammarDrillsShard
import com.sinodrill.app.core.model.PackCounts
import com.sinodrill.app.core.model.PackManifest
import com.sinodrill.app.core.model.RegistryPackItem
import com.sinodrill.app.core.model.Sense
import com.sinodrill.app.core.model.ShardDescriptor
import com.sinodrill.app.data.db.DrillStateEntity
import com.sinodrill.app.data.db.ReviewLogEntity
import com.sinodrill.app.data.db.SinoDrillDatabase
import com.sinodrill.app.data.pack.PackRepository
import com.sinodrill.app.data.pack.Sha256Util
import com.sinodrill.app.data.prefs.UserPreferencesRepository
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReliabilityV138Test {

    private lateinit var context: Context
    private lateinit var db: SinoDrillDatabase
    private lateinit var prefs: UserPreferencesRepository
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
    private val validSyncKey = "AbCdEfGhIjKlMnOpQrStUvWxYz012345"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SinoDrillDatabase::class.java)
            .addCallback(SinoDrillDatabase.FTS_CALLBACK)
            .allowMainThreadQueries()
            .build()
        prefs = UserPreferencesRepository(context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun sampleBackupLog(logId: String, targetId: String, rating: Int, reviewedAt: String): BackupReviewLog =
        BackupReviewLog(
            logId = logId,
            targetType = "sense",
            targetId = targetId,
            exerciseMode = "context_choice",
            sentenceId = "sent_1",
            rating = rating,
            stateBefore = FsrsCardState.New,
            dueBefore = "2026-12-28T00:00:00Z",
            stabilityBefore = 0.0,
            difficultyBefore = 0.0,
            elapsedDays = 0.0,
            scheduledDays = 1.0,
            responseMs = 900L,
            usedHint = false,
            isCorrect = true,
            reviewedAt = reviewedAt
        )

    private fun sampleLogEntity(logId: String, targetId: String, reviewedAtIso: String): ReviewLogEntity =
        ReviewLogEntity(
            logId = logId,
            targetType = "sense",
            targetId = targetId,
            exerciseMode = "context_choice",
            sentenceId = "sent_1",
            rating = 3,
            stateBefore = "New",
            dueBeforeIso = "2026-12-28T00:00:00Z",
            stabilityBefore = 0.0,
            difficultyBefore = 0.0,
            elapsedDays = 0.0,
            scheduledDays = 1.0,
            responseMs = 1200L,
            usedHint = false,
            isCorrect = true,
            reviewedAtIso = reviewedAtIso
        )

    @Test
    fun cloudSync_initialUpload_sendsIfNoneMatchStar() = runBlocking {
        var capturedIfNoneMatch: String? = null
        var capturedIfMatch: String? = null
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                if (req.url.encodedPath.endsWith("/api/sync/pull")) {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("""{"ok":false}""".toResponseBody("application/json".toMediaType()))
                        .build()
                } else {
                    capturedIfNoneMatch = req.header("If-None-Match")
                    capturedIfMatch = req.header("If-Match")
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("""{"ok":true,"etag":"\"init-1\"","updated_at":"2026-12-28T00:00:00Z","size_bytes":256}""".toResponseBody("application/json".toMediaType()))
                        .build()
                }
            })
            .build()
        val syncClient = CloudSyncClient(client, BackupManager(db, prefs, json), prefs, json)
        val res = syncClient.sync(validSyncKey)
        assertEquals(CloudSyncResult.Action.PUSHED_INITIAL, res.action)
        assertEquals("*", capturedIfNoneMatch)
        assertNull(capturedIfMatch)
    }

    @Test
    fun cloudSync_412Conflict_rePullsWithoutIfNoneMatch_mergesAndRetriesWithNewEtag() = runBlocking {
        db.userStateDao().upsertReviewLogs(
            listOf(sampleLogEntity("log_local_1", "s_1", "2026-12-28T01:00:00Z"))
        )
        val remoteV1 = json.encodeToString(
            BackupV1(
                schemaVersion = 1,
                exportedAt = "2026-12-28T01:00:00Z",
                clientPlatform = "web",
                fsrsConfigVersion = "fsrs-6-v2-daily",
                settings = BackupUserSettings("paper", "light", "wb_gk_120_shici"),
                reviewLogs = listOf(sampleBackupLog("log_remote_1", "s_2", 3, "2026-12-28T01:01:00Z"))
            )
        )
        val remoteV2 = json.encodeToString(
            BackupV1(
                schemaVersion = 1,
                exportedAt = "2026-12-28T01:02:00Z",
                clientPlatform = "web",
                fsrsConfigVersion = "fsrs-6-v2-daily",
                settings = BackupUserSettings("paper", "light", "wb_gk_120_shici"),
                reviewLogs = listOf(
                    sampleBackupLog("log_remote_1", "s_2", 3, "2026-12-28T01:01:00Z"),
                    sampleBackupLog("log_remote_2", "s_3", 4, "2026-12-28T01:02:00Z")
                )
            )
        )

        val pullAttempt = AtomicInteger(0)
        val pushAttempt = AtomicInteger(0)
        val pullIfNoneMatchHeaders = mutableListOf<String?>()
        val pushIfMatchHeaders = mutableListOf<String?>()
        var finalPushBody = ""

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                if (req.url.encodedPath.endsWith("/api/sync/pull")) {
                    val idx = pullAttempt.incrementAndGet()
                    pullIfNoneMatchHeaders.add(req.header("If-None-Match"))
                    val (etag, body) = if (idx == 1) "\"etag-v1\"" to remoteV1 else "\"etag-v2\"" to remoteV2
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("ETag", etag)
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                } else {
                    val idx = pushAttempt.incrementAndGet()
                    pushIfMatchHeaders.add(req.header("If-Match"))
                    val buf = okio.Buffer()
                    req.body?.writeTo(buf)
                    val bodyStr = buf.readUtf8()
                    if (idx == 1) {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(412)
                            .message("Precondition Failed")
                            .header("ETag", "\"etag-v2\"")
                            .body("""{"ok":false,"error":"ETAG_MISMATCH"}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    } else {
                        finalPushBody = bodyStr
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("""{"ok":true,"etag":"\"etag-v3\"","updated_at":"2026-12-28T01:03:00Z","size_bytes":1024}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                }
            })
            .build()

        val syncClient = CloudSyncClient(client, BackupManager(db, prefs, json), prefs, json)
        val res = syncClient.sync(validSyncKey)
        assertEquals(CloudSyncResult.Action.MERGED_AND_PUSHED, res.action)
        assertEquals("\"etag-v3\"", res.etag)
        assertEquals(2, pullAttempt.get())
        assertEquals(2, pushAttempt.get())
        assertNull(pullIfNoneMatchHeaders[1]) // retry pull MUST bypass If-None-Match
        assertEquals(listOf("\"etag-v1\"", "\"etag-v2\""), pushIfMatchHeaders)
        assertTrue(finalPushBody.contains("log_local_1"))
        assertTrue(finalPushBody.contains("log_remote_1"))
        assertTrue(finalPushBody.contains("log_remote_2"))
    }

    @Test
    fun cloudSync_412Exhausted_stopsAfterMaxRetriesAndKeepsLocal() = runBlocking {
        db.userStateDao().upsertReviewLogs(
            listOf(sampleLogEntity("log_keep_local", "s_1", "2026-12-28T02:00:00Z"))
        )
        val remoteJson = json.encodeToString(
            BackupV1(
                schemaVersion = 1,
                exportedAt = "2026-12-28T02:00:00Z",
                clientPlatform = "web",
                fsrsConfigVersion = "fsrs-6-v2-daily",
                settings = BackupUserSettings("paper", "light", "wb_gk_120_shici")
            )
        )
        val pushAttempts = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                if (req.url.encodedPath.endsWith("/api/sync/pull")) {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("ETag", "\"etag-stale\"")
                        .body(remoteJson.toResponseBody("application/json".toMediaType()))
                        .build()
                } else {
                    pushAttempts.incrementAndGet()
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(412)
                        .message("Precondition Failed")
                        .header("ETag", "\"etag-newer\"")
                        .body("""{"ok":false}""".toResponseBody("application/json".toMediaType()))
                        .build()
                }
            })
            .build()

        val syncClient = CloudSyncClient(client, BackupManager(db, prefs, json), prefs, json)
        val err = runCatching { syncClient.sync(validSyncKey) }.exceptionOrNull()
        assertNotNull(err)
        assertTrue(err!!.message.orEmpty().contains("并发冲突"))
        assertEquals(CloudSyncClient.MAX_CONFLICT_RETRIES + 1, pushAttempts.get())
        assertEquals(1, db.userStateDao().getAllReviewLogs().count { it.logId == "log_keep_local" })
    }

    @Test
    fun packRepository_semVerAndMinAppVersion_rejectsIncompatibleUpgrade() {
        assertEquals(0, PackRepository.compareSemVer("1.3.8", "1.3.8"))
        assertTrue(PackRepository.compareSemVer("1.3.8", "1.4.0") < 0)
        assertTrue(PackRepository.compareSemVer("1.10.0", "1.9.9") > 0)
        assertEquals(0, PackRepository.compareSemVer("v2.0.0-beta", "2.0.0"))

        PackRepository.checkMinAppVersion("1.3.8", "1.3.8")
        val rejected = runCatching {
            PackRepository.checkMinAppVersion("2.0.0", "1.3.8")
        }.exceptionOrNull()
        assertNotNull(rejected)
        assertTrue(rejected!!.message.orEmpty().contains("2.0.0"))
    }

    @Test
    fun packRepository_selfHeal_reloadsEmptyPunctuationAndDictationEvenWithIntactHashes() = runBlocking {
        val packRepo = PackRepository(context, db, OkHttpClient(), json)
        packRepo.ensureCorePackSeeded()

        val punctBefore = db.contentDao().countPunctuationDrillsByPack("extra-exam-v1")
        val dictBefore = db.contentDao().countDictationDrillsByPack("extra-exam-v1")
        assertTrue("Expected extra-exam-v1 punctuation drills to be seeded", punctBefore > 0)
        assertTrue("Expected extra-exam-v1 dictation drills to be seeded", dictBefore > 0)

        // Preserve user FSRS state across self-healing reload
        val sampleDrillId = db.contentDao().getAllPunctuationDrills().first().drillId
        val dueIso = "2026-12-30T20:00:00Z"
        db.userStateDao().upsertDrillState(
            DrillStateEntity(
                drillId = sampleDrillId,
                state = "Review",
                dueEpochMs = Instant.parse(dueIso).toEpochMilli(),
                dueIso = dueIso,
                stability = 5.0,
                difficulty = 4.2,
                elapsedDays = 1.0,
                scheduledDays = 5.0,
                learningSteps = 0,
                reps = 3,
                lapses = 0,
                lastReviewIso = "2026-12-28T01:00:00Z"
            )
        )

        // Clear both tables while keeping installed_packs & installed_shards hashes intact!
        db.contentDao().deletePunctuationDrillsByPack("extra-exam-v1")
        db.contentDao().deleteDictationDrillsByPack("extra-exam-v1")
        assertEquals(0, db.contentDao().countPunctuationDrillsByPack("extra-exam-v1"))
        assertEquals(0, db.contentDao().countDictationDrillsByPack("extra-exam-v1"))
        assertNotNull(db.contentDao().getInstalledPack("extra-exam-v1"))
        assertTrue(db.contentDao().getInstalledShards("extra-exam-v1").isNotEmpty())

        packRepo.ensureCorePackSeeded()
        assertEquals(punctBefore, db.contentDao().countPunctuationDrillsByPack("extra-exam-v1"))
        assertEquals(dictBefore, db.contentDao().countDictationDrillsByPack("extra-exam-v1"))
        assertEquals(3, db.userStateDao().getDrillState(sampleDrillId)?.reps)
    }

    @Test
    fun packRepository_upgradeRemovedShard_clearsObsoleteRowsAndRebuildsFts_andRejectsTooNewMinAppVersion() = runBlocking {
        val entries1Bytes = json.encodeToString(
            EntriesShard(
                schemaVersion = 1,
                entries = listOf(
                    Entry(
                        entryId = "e_keep",
                        char = "道",
                        category = "shici",
                        radical = "辶",
                        etymologyBranches = listOf(EtymologyBranch(branchId = "b1", tradForm = "道")),
                        senses = listOf(
                            Sense(
                                senseId = "s_keep",
                                branchId = "b1",
                                tradForm = "道",
                                pinyin = "dào",
                                pos = "n.",
                                gloss = "道路"
                            )
                        )
                    )
                )
            )
        ).toByteArray(Charsets.UTF_8)
        val entries2Bytes = json.encodeToString(
            EntriesShard(
                schemaVersion = 1,
                entries = listOf(
                    Entry(
                        entryId = "e_drop",
                        char = "蹊",
                        category = "shici",
                        radical = "足",
                        etymologyBranches = listOf(EtymologyBranch(branchId = "b2", tradForm = "蹊")),
                        senses = listOf(
                            Sense(
                                senseId = "s_drop",
                                branchId = "b2",
                                tradForm = "蹊",
                                pinyin = "xī",
                                pos = "n.",
                                gloss = "小路"
                            )
                        )
                    )
                )
            )
        ).toByteArray(Charsets.UTF_8)
        val grammarBytes = json.encodeToString(
            GrammarDrillsShard(
                schemaVersion = 1,
                drills = listOf(
                    GrammarDrill(
                        drillId = "g_drop",
                        drillType = "xuci",
                        subType = "usage",
                        promptSentence = "道之所存",
                        highlightSpan = listOf(0, 1),
                        sourceWork = "师说",
                        question = "选择义项",
                        choices = listOf(DrillChoice(id = "A", text = "道理", isCorrect = true)),
                        explanation = "说明",
                        ttsText = "道之所存",
                        audioKey = "g_drop"
                    )
                )
            )
        ).toByteArray(Charsets.UTF_8)

        val entries1Sha = Sha256Util.sha256Hex(entries1Bytes)
        val entries2Sha = Sha256Util.sha256Hex(entries2Bytes)
        val grammarSha = Sha256Util.sha256Hex(grammarBytes)

        val manifestV1Bytes = json.encodeToString(
            PackManifest(
                schemaVersion = 1,
                packId = "extra-test-v1",
                packType = "extra",
                title = "测试扩展包",
                version = "1.0.0",
                minAppVersion = "1.3.0",
                curriculumStandard = "2022",
                counts = PackCounts(entries = 2, senses = 2, grammarDrills = 1),
                shards = listOf(
                    ShardDescriptor("entries", "entries_01.json", entries1Sha, entries1Bytes.size.toLong()),
                    ShardDescriptor("entries", "entries_02.json", entries2Sha, entries2Bytes.size.toLong()),
                    ShardDescriptor("grammar_drills", "grammar.json", grammarSha, grammarBytes.size.toLong())
                )
            )
        ).toByteArray(Charsets.UTF_8)
        val manifestV2Bytes = json.encodeToString(
            PackManifest(
                schemaVersion = 1,
                packId = "extra-test-v1",
                packType = "extra",
                title = "测试扩展包",
                version = "1.1.0",
                minAppVersion = "1.3.8",
                curriculumStandard = "2022",
                counts = PackCounts(entries = 1, senses = 1, grammarDrills = 0),
                shards = listOf(
                    ShardDescriptor("entries", "entries_01.json", entries1Sha, entries1Bytes.size.toLong())
                )
            )
        ).toByteArray(Charsets.UTF_8)
        val manifestV3TooNewBytes = json.encodeToString(
            PackManifest(
                schemaVersion = 1,
                packId = "extra-test-v1",
                packType = "extra",
                title = "测试扩展包",
                version = "2.0.0",
                minAppVersion = "9.0.0",
                curriculumStandard = "2022",
                counts = PackCounts(entries = 1, senses = 1),
                shards = listOf(
                    ShardDescriptor("entries", "entries_01.json", entries1Sha, entries1Bytes.size.toLong())
                )
            )
        ).toByteArray(Charsets.UTF_8)

        val base = "https://sinodrill-cdn.mteacase.dpdns.org/packs"
        var activeManifest = manifestV1Bytes
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val path = chain.request().url.encodedPath
                val bytes = when {
                    path.endsWith("/manifest.json") -> activeManifest
                    path.endsWith("/entries_01.json") -> entries1Bytes
                    path.endsWith("/entries_02.json") -> entries2Bytes
                    path.endsWith("/grammar.json") -> grammarBytes
                    else -> return@Interceptor Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body(ByteArray(0).toResponseBody())
                        .build()
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(bytes.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val packRepo = PackRepository(context, db, client, json)
        val regV1 = RegistryPackItem(
            packId = "extra-test-v1",
            packType = "extra",
            title = "测试扩展包",
            version = "1.0.0",
            minAppVersion = "1.3.0",
            bundled = false,
            manifestUrl = "extra-test-v1/manifest.json",
            manifestSha256 = Sha256Util.sha256Hex(manifestV1Bytes),
            totalSizeBytes = 1024L
        )
        packRepo.installPackFromRemote(regV1, baseUrl = base, appVersion = "1.3.8")
        assertEquals(2, db.contentDao().countEntriesByPack("extra-test-v1"))
        assertEquals(1, db.contentDao().countGrammarDrillsByPack("extra-test-v1"))

        // Upgrade to v2 removing entries_02.json & grammar.json while entries_01.json hash is unchanged
        activeManifest = manifestV2Bytes
        val regV2 = regV1.copy(
            version = "1.1.0",
            minAppVersion = "1.3.8",
            manifestSha256 = Sha256Util.sha256Hex(manifestV2Bytes)
        )
        packRepo.installPackFromRemote(regV2, baseUrl = base, appVersion = "1.3.8")
        assertEquals(1, db.contentDao().countEntriesByPack("extra-test-v1"))
        assertNotNull(db.contentDao().getEntry("e_keep"))
        assertNull(db.contentDao().getEntry("e_drop"))
        assertEquals(0, db.contentDao().countGrammarDrillsByPack("extra-test-v1"))

        // Verify FTS rebuilt: e_keep present, e_drop removed
        val ftsIds = mutableSetOf<String>()
        db.openHelper.readableDatabase.query("SELECT entryId FROM lexicon_fts").use { c ->
            while (c.moveToNext()) ftsIds.add(c.getString(0))
        }
        assertTrue("e_keep" in ftsIds)
        assertTrue("e_drop" !in ftsIds)

        // Attempt upgrade requiring 9.0.0 -> rejected and v2 pack stays intact
        activeManifest = manifestV3TooNewBytes
        val regV3 = regV2.copy(
            version = "2.0.0",
            minAppVersion = "9.0.0",
            manifestSha256 = Sha256Util.sha256Hex(manifestV3TooNewBytes)
        )
        val upgradeErr = runCatching {
            packRepo.installPackFromRemote(regV3, baseUrl = base, appVersion = "1.3.8")
        }.exceptionOrNull()
        assertNotNull(upgradeErr)
        assertTrue(upgradeErr!!.message.orEmpty().contains("9.0.0"))
        assertEquals("1.1.0", db.contentDao().getInstalledPack("extra-test-v1")?.version)
        assertEquals(1, db.contentDao().countEntriesByPack("extra-test-v1"))
    }
}
