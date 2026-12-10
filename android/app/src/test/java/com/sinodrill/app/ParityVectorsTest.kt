package com.sinodrill.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sinodrill.app.core.backup.BackupImportMode
import com.sinodrill.app.core.backup.BackupManager
import com.sinodrill.app.core.fsrs.FsrsConfigLoader
import com.sinodrill.app.core.fsrs.FsrsEngine
import com.sinodrill.app.core.fsrs.RatingMappingInput
import com.sinodrill.app.core.model.ColorMode
import com.sinodrill.app.core.model.FsrsCardState
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.theme.ThemeResolver
import com.sinodrill.app.core.theme.TokensLoader
import com.sinodrill.app.core.tts.TtsSelector
import com.sinodrill.app.core.tts.TtsSelectionResult
import com.sinodrill.app.core.unicode.UnicodeSpan
import com.sinodrill.app.data.db.SinoDrillDatabase
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import com.sinodrill.app.data.prefs.UserSettingsState
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant

@Serializable
private data class UnicodeSpanCase(
    val id: String,
    val text: String,
    val span: List<Int>,
    val expected_slice: String,
    val expected_prefix: String? = null,
    val expected_suffix: String? = null
)

@Serializable
private data class ThemeResolutionCase(
    val themeStyle: String,
    val colorMode: String,
    val systemIsDark: Boolean,
    val expectedThemeKey: String,
    val expectedLightStatusBarIcons: Boolean
)

@Serializable
private data class RatingMappingCase(
    val correct: Boolean,
    val usedHint: Boolean,
    val hesitatedOrChanged: Boolean,
    val elapsedMs: Long,
    val markedEasy: Boolean,
    val expectedRating: Int
)

@Serializable
private data class TtsSelectionCase(
    val text: String,
    val tts_text: String,
    val audio_key: String,
    val hasLocalAudioPack: Boolean,
    val hasSystemZhVoice: Boolean,
    val expectedMode: String,
    val expectedSpokenText: String? = null,
    val expectedRate: Float? = null,
    val expectedAudioKey: String? = null
)

@Serializable
private data class FsrsMasteryCase(
    val state: FsrsCardState,
    val stability: Double,
    val expectedMastered: Boolean
)

@Serializable
private data class ParityTestVectorsDocument(
    val schema_version: Int,
    val unicode_span_cases: List<UnicodeSpanCase>,
    val theme_resolution_cases: List<ThemeResolutionCase>,
    val rating_mapping_cases: List<RatingMappingCase>,
    val tts_selection_cases: List<TtsSelectionCase>,
    val fsrs_mastery_cases: List<FsrsMasteryCase>,
    val backup_roundtrip_fixture: JsonObject
)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ParityVectorsTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private fun resolvePublicDir(): File {
        val prop = System.getProperty("sinodrill.publicDir")
        if (!prop.isNullOrBlank()) {
            val f = File(prop)
            if (f.exists()) return f
        }
        val candidates = listOf(
            File("../public"),
            File("../../public"),
            File("public")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Cannot locate ../public directory from ${File(".").absolutePath}")
    }

    private fun loadVectors(): ParityTestVectorsDocument {
        val raw = resolvePublicDir().resolve("schema/parity_test_vectors.json").readText(Charsets.UTF_8)
        return json.decodeFromString(raw)
    }

    private fun createFsrsEngine(): FsrsEngine {
        val raw = resolvePublicDir().resolve("schema/fsrs_config.json").readText(Charsets.UTF_8)
        return FsrsEngine(FsrsConfigLoader.parse(raw))
    }

    @Test
    fun unicodeSpanCases_passWithCodePointOffsets() {
        val vectors = loadVectors()
        assertTrue(vectors.unicode_span_cases.isNotEmpty())
        for (c in vectors.unicode_span_cases) {
            val res = UnicodeSpan.sliceByCodePoints(c.text, c.span)
            assertEquals("case ${c.id} slice", c.expected_slice, res.slice)
            if (c.expected_prefix != null) {
                assertEquals("case ${c.id} prefix", c.expected_prefix, res.prefix)
            }
            if (c.expected_suffix != null) {
                assertEquals("case ${c.id} suffix", c.expected_suffix, res.suffix)
            }
        }
    }

    @Test
    fun themeResolutionCases_matchTokensAndStatusBarContrast() {
        val vectors = loadVectors()
        val tokensRaw = resolvePublicDir().resolve("design/tokens.json").readText(Charsets.UTF_8)
        val tokensDoc = TokensLoader.parseTokens(tokensRaw)
        assertTrue(vectors.theme_resolution_cases.isNotEmpty())

        for (c in vectors.theme_resolution_cases) {
            val style = if (c.themeStyle == "minimal") ThemeStyle.MINIMAL else ThemeStyle.PAPER
            val mode = when (c.colorMode) {
                "light" -> ColorMode.LIGHT
                "dark" -> ColorMode.DARK
                else -> ColorMode.SYSTEM
            }
            val resolved = ThemeResolver.resolve(style, mode, c.systemIsDark)
            assertEquals(c.expectedThemeKey, resolved.themeKey)
            assertEquals(c.expectedLightStatusBarIcons, resolved.lightStatusBarIcons)

            val tokenTheme = tokensDoc.themes[resolved.themeKey]
            assertNotNull("Missing theme ${resolved.themeKey} in tokens.json", tokenTheme)
            assertEquals(
                c.expectedLightStatusBarIcons,
                tokenTheme!!.statusBar.lightStatusBarIcons
            )
            assertEquals(
                !c.expectedLightStatusBarIcons,
                tokenTheme.statusBar.androidIsAppearanceLightStatusBars
            )
        }
    }

    @Test
    fun ratingMappingCases_areDeterministic() {
        val vectors = loadVectors()
        val engine = createFsrsEngine()
        assertTrue(vectors.rating_mapping_cases.isNotEmpty())

        for (c in vectors.rating_mapping_cases) {
            val rating = engine.mapResponseToRating(
                RatingMappingInput(
                    correct = c.correct,
                    usedHint = c.usedHint,
                    hesitatedOrChanged = c.hesitatedOrChanged,
                    elapsedMs = c.elapsedMs,
                    markedEasy = c.markedEasy
                )
            )
            assertEquals(c.expectedRating, rating)
        }
    }

    @Test
    fun ttsSelectionCases_obeyThreeTierFallback() {
        val vectors = loadVectors()
        assertTrue(vectors.tts_selection_cases.isNotEmpty())

        for (c in vectors.tts_selection_cases) {
            val res = TtsSelector.selectStrategy(
                text = c.text,
                ttsText = c.tts_text,
                audioKey = c.audio_key,
                hasLocalAudioPack = c.hasLocalAudioPack,
                hasSystemZhVoice = c.hasSystemZhVoice
            )
            assertEquals(c.expectedMode, res.mode)
            when (res) {
                is TtsSelectionResult.SystemTts -> {
                    assertEquals(c.expectedSpokenText, res.spokenText)
                    assertEquals(c.expectedRate!!, res.rate, 1e-4f)
                }
                is TtsSelectionResult.LocalAudio -> {
                    assertEquals(c.expectedAudioKey, res.audioKey)
                }
                is TtsSelectionResult.VisualPinyinFallback -> Unit
            }
        }
    }

    @Test
    fun fsrsMasteryCases_andTsFsrsVectorParity() {
        val vectors = loadVectors()
        val engine = createFsrsEngine()
        assertEquals(21, engine.config.w.size)

        for (c in vectors.fsrs_mastery_cases) {
            assertEquals(
                "mastery for ${c.state} s=${c.stability}",
                c.expectedMastered,
                engine.isMastered(c.state, c.stability)
            )
        }

        // Verify [Good, Good, Again, Hard, Good] deterministic FSRS-6 sequence matches Web's ts-fsrs
        // Reference computed from ts-fsrs v5.x with public/schema/fsrs_config.json & enable_fuzz=false
        val expectedSteps = listOf(
            Triple(FsrsCardState.Learning, 2.3065, 2.11810397) to 0.0,
            Triple(FsrsCardState.Review, 2.3065, 2.11121424) to 2.0,
            Triple(FsrsCardState.Relearning, 0.60770166, 7.39223814) to 0.0,
            Triple(FsrsCardState.Relearning, 0.60770166, 8.25407453) to 0.0,
            Triple(FsrsCardState.Review, 0.65979762, 8.24104882) to 1.0
        )
        val ratings = listOf(3, 3, 1, 2, 3)

        var now = Instant.parse("2026-12-09T14:00:00.000Z")
        var snapshot: com.sinodrill.app.core.fsrs.FsrsCardSnapshot? = null
        ratings.forEachIndexed { idx, r ->
            snapshot = engine.review(snapshot, r, now, enableFuzz = false)
            val (expTriple, expDays) = expectedSteps[idx]
            assertEquals("step $idx state", expTriple.first, snapshot!!.state)
            assertEquals("step $idx stability", expTriple.second, snapshot!!.stability, 1e-4)
            assertEquals("step $idx difficulty", expTriple.third, snapshot!!.difficulty, 1e-4)
            assertEquals("step $idx scheduled_days", expDays, snapshot!!.scheduledDays, 1e-4)
            now = snapshot!!.due
        }
    }

    @Test
    fun backupRoundtripFixture_preservesOrphanStatesWithoutContentFks() = runBlocking {
        val vectors = loadVectors()
        val rawFixture = json.encodeToString(JsonObject.serializer(), vectors.backup_roundtrip_fixture)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, SinoDrillDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val prefs = UserPreferencesRepository(context)
            val manager = BackupManager(db, prefs, json)

            // Notice: content tables (entries/senses/passages) are completely EMPTY.
            // Importing must succeed without foreign-key constraint errors.
            val summary = manager.importBackup(
                rawJson = rawFixture,
                mode = BackupImportMode.REPLACE_ALL,
                overwriteSettings = true,
                applyPreferences = false
            )
            assertEquals(1, summary.senseStatesCount)
            assertEquals(0, summary.drillStatesCount)
            assertEquals(1, summary.bookmarksCount)
            assertEquals(listOf("core-exam-v1", "textbook-g7a-v1"), summary.missingPackIds)

            val exported = manager.exportBackup(
                settingsOverride = UserSettingsState(
                    themeStyle = ThemeStyle.PAPER,
                    colorMode = ColorMode.SYSTEM,
                    activeWordbookId = "wb_gk_120_shici",
                    ttsRate = 0.88f,
                    dailyNewLimit = 20,
                    dailyReviewLimit = 80
                )
            )
            assertEquals(1, exported.schemaVersion)
            assertEquals("android", exported.clientPlatform)
            assertEquals(BackupManager.CANONICAL_FSRS_CONFIG_VERSION, exported.fsrsConfigVersion)
            assertEquals("paper", exported.settings.themeStyle)
            assertEquals("system", exported.settings.colorMode)
            assertEquals("wb_gk_120_shici", exported.settings.activeWordbookId)
            assertEquals(0.88, exported.settings.ttsRate, 1e-4)
            assertEquals(20, exported.settings.dailyNewLimit)
            assertEquals(80, exported.settings.dailyReviewLimit)

            assertEquals(1, exported.senseStates.size)
            val senseState = exported.senseStates[0]
            assertEquals("s_bing_5175_01", senseState.senseId)
            assertEquals(FsrsCardState.Review, senseState.state)
            assertEquals(7.42, senseState.stability, 1e-4)
            assertEquals(4.85, senseState.difficulty, 1e-4)
            assertEquals(3, senseState.reps)
            assertEquals(0, senseState.lapses)
            assertEquals(listOf("sent_bing_5175_01_001"), senseState.recentSentenceIds)

            assertEquals(1, exported.bookmarks.size)
            assertEquals("e_bing_5175", exported.bookmarks[0].targetId)
            assertEquals("entry", exported.bookmarks[0].targetType)

            // Verify Smart Merge preserves newer timestamp & merges recent_sentence_ids
            val newerIncoming = rawFixture.replace(
                "\"2026-12-09T14:00:00Z\"",
                "\"2026-12-10T14:00:00Z\""
            ).replace(
                "[\"sent_bing_5175_01_001\"]",
                "[\"sent_bing_5175_01_002\"]"
            )
            manager.importBackup(
                rawJson = newerIncoming,
                mode = BackupImportMode.SMART_MERGE,
                overwriteSettings = false,
                applyPreferences = false
            )
            val afterMerge = db.userStateDao().getSenseState("s_bing_5175_01")
            assertNotNull(afterMerge)
            assertTrue(afterMerge!!.recentSentenceIdsJson.contains("sent_bing_5175_01_002"))
            assertTrue(afterMerge.recentSentenceIdsJson.contains("sent_bing_5175_01_001"))
        } finally {
            db.close()
        }
    }
}
