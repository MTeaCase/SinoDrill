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
import com.sinodrill.app.core.model.ErrorProneBlank
import com.sinodrill.app.core.model.ExamGoal
import com.sinodrill.app.core.model.FsrsCardState
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.quiz.DictationDiffOp
import com.sinodrill.app.core.quiz.DictationEngine
import com.sinodrill.app.core.quiz.ExamCountdown
import com.sinodrill.app.core.quiz.MistakeLogInput
import com.sinodrill.app.core.quiz.MistakeNotebookEngine
import com.sinodrill.app.core.quiz.PunctuationEngine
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
private data class PunctuationGradingCase(
    val id: String,
    val raw_text: String,
    val break_indices: List<Int>,
    val acceptable_extra_breaks: List<Int> = emptyList(),
    val candidate_slots: List<Int> = emptyList(),
    val user_breaks: List<Int>,
    val used_hint: Boolean,
    val elapsed_ms: Long,
    val expected_slashed_text: String,
    val expected_missed_breaks: List<Int>,
    val expected_wrong_breaks: List<Int>,
    val expected_accepted_extra_breaks: List<Int>,
    val expected_is_correct: Boolean,
    val expected_rating: Int
)

@Serializable
private data class BlankTileCase(
    val id: String,
    val total_blanks: Int,
    val wrong_blank_count: Int,
    val used_hint: Boolean,
    val elapsed_ms: Long,
    val expected_is_correct: Boolean,
    val expected_rating: Int
)

@Serializable
private data class BlindWriteBlankInput(
    val span: List<Int>,
    val char: String
)

@Serializable
private data class ExpectedDiffOp(
    val op: String,
    val expected: String? = null,
    val actual: String? = null,
    val quote_index: Int? = null
)

@Serializable
private data class BlindWriteDiffCase(
    val id: String,
    val quote_text: String,
    val error_prone_blanks: List<BlindWriteBlankInput>,
    val user_input: String,
    val used_hint: Boolean,
    val elapsed_ms: Long,
    val expected_normalized_quote: String,
    val expected_normalized_input: String,
    val expected_edit_distance: Int,
    val expected_missed_error_prone_blanks: List<String>,
    val expected_diff_non_equal_ops: List<ExpectedDiffOp>,
    val expected_is_correct: Boolean,
    val expected_rating: Int
)

@Serializable
private data class DictationGradingCases(
    val blank_tile_cases: List<BlankTileCase>,
    val blind_write_diff_cases: List<BlindWriteDiffCase>
)

@Serializable
private data class MistakeLogFixture(
    val is_correct: Boolean,
    val rating: Int,
    val reviewed_at: String
)

@Serializable
private data class MistakeNotebookCase(
    val id: String,
    val target_type: String,
    val target_id: String,
    val lapses: Int,
    val review_logs: List<MistakeLogFixture>,
    val expected_active_mistake: Boolean,
    val expected_status: String
)

@Serializable
private data class ExamCountdownCase(
    val id: String,
    val targetDate: String,
    val nowUtcIso: String,
    val expectedTodayCst: String,
    val expectedRawDays: Int,
    val expectedDaysRemaining: Int,
    val expectedStatus: String,
    val expectedStatusLabel: String? = null
)

@Serializable
private data class V12VectorsDocument(
    val punctuation_grading_cases: List<PunctuationGradingCase>,
    val dictation_grading_cases: DictationGradingCases,
    val mistake_notebook_cases: List<MistakeNotebookCase>,
    val exam_countdown_cases: List<ExamCountdownCase>
)

@Serializable
private data class ParityTestVectorsDocument(
    val schema_version: Int,
    val unicode_span_cases: List<UnicodeSpanCase>,
    val theme_resolution_cases: List<ThemeResolutionCase>,
    val rating_mapping_cases: List<RatingMappingCase>,
    val tts_selection_cases: List<TtsSelectionCase>,
    val fsrs_mastery_cases: List<FsrsMasteryCase>,
    val backup_roundtrip_fixture: JsonObject,
    val v1_2_vectors: V12VectorsDocument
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

            // Verify v1.2 ExamGoal roundtrip compatibility
            val withGoal = manager.exportBackup(
                settingsOverride = UserSettingsState(
                    examGoal = ExamGoal(
                        enabled = true,
                        examType = "gaokao",
                        label = "2027 高考",
                        targetDate = "2027-06-07"
                    )
                )
            )
            val reDecoded = manager.decodeAndValidate(manager.encodeBackup(withGoal))
            assertEquals("2027-06-07", reDecoded.settings.examGoal?.targetDate)
            assertEquals(true, reDecoded.settings.examGoal?.enabled)
        } finally {
            db.close()
        }
    }

    @Test
    fun v1_2_vectors_all30CasesPassAcrossGradingMistakesAndCountdown() {
        val v12 = loadVectors().v1_2_vectors
        val totalCases = v12.punctuation_grading_cases.size +
            v12.dictation_grading_cases.blank_tile_cases.size +
            v12.dictation_grading_cases.blind_write_diff_cases.size +
            v12.mistake_notebook_cases.size +
            v12.exam_countdown_cases.size
        assertEquals("Expected exact 30 v1_2_vectors cases", 30, totalCases)

        // 1. Punctuation grading cases (8)
        for (c in v12.punctuation_grading_cases) {
            val res = PunctuationEngine.grade(
                rawText = c.raw_text,
                breakIndices = c.break_indices,
                acceptableExtraBreaks = c.acceptable_extra_breaks,
                userBreaks = c.user_breaks,
                usedHint = c.used_hint,
                elapsedMs = c.elapsed_ms
            )
            assertEquals("${c.id} slashedText", c.expected_slashed_text, res.slashedText)
            assertEquals("${c.id} missedBreaks", c.expected_missed_breaks, res.missedBreaks)
            assertEquals("${c.id} wrongBreaks", c.expected_wrong_breaks, res.wrongBreaks)
            assertEquals("${c.id} acceptedExtraBreaks", c.expected_accepted_extra_breaks, res.acceptedExtraBreaks)
            assertEquals("${c.id} isCorrect", c.expected_is_correct, res.isCorrect)
            assertEquals("${c.id} rating", c.expected_rating, res.recommendedRating)
        }

        // 2. Dictation blank tile cases (6)
        for (c in v12.dictation_grading_cases.blank_tile_cases) {
            val res = DictationEngine.gradeBlankTiles(
                totalBlanks = c.total_blanks,
                wrongBlankCount = c.wrong_blank_count,
                usedHint = c.used_hint,
                elapsedMs = c.elapsed_ms
            )
            assertEquals("${c.id} isCorrect", c.expected_is_correct, res.isCorrect)
            assertEquals("${c.id} rating", c.expected_rating, res.recommendedRating)
        }

        // 3. Dictation blind write diff cases (5)
        for (c in v12.dictation_grading_cases.blind_write_diff_cases) {
            val blanks = c.error_prone_blanks.map {
                ErrorProneBlank(span = it.span, char = it.char, distractors = listOf("a", "b"), tip = "t")
            }
            val res = DictationEngine.gradeBlindWrite(
                quoteText = c.quote_text,
                errorProneBlanks = blanks,
                userInput = c.user_input,
                usedHint = c.used_hint,
                elapsedMs = c.elapsed_ms
            )
            assertEquals("${c.id} normalizedQuote", c.expected_normalized_quote, res.normalizedQuote)
            assertEquals("${c.id} normalizedInput", c.expected_normalized_input, res.normalizedInput)
            assertEquals("${c.id} editDistance", c.expected_edit_distance, res.editDistance)
            assertEquals("${c.id} missedBlanks", c.expected_missed_error_prone_blanks, res.missedErrorProneBlanks)
            assertEquals("${c.id} nonEqualOps size", c.expected_diff_non_equal_ops.size, res.nonEqualOps.size)
            c.expected_diff_non_equal_ops.zip(res.nonEqualOps).forEachIndexed { idx, (exp, act) ->
                assertEquals("${c.id} op[$idx]", exp.op, act.op)
                when (act) {
                    is DictationDiffOp.Substitute -> {
                        assertEquals(exp.expected, act.expected)
                        assertEquals(exp.actual, act.actual)
                        assertEquals(exp.quote_index, act.quoteIndex)
                    }
                    is DictationDiffOp.Delete -> {
                        assertEquals(exp.expected, act.expected)
                        assertEquals(exp.quote_index, act.quoteIndex)
                    }
                    is DictationDiffOp.Insert -> {
                        assertEquals(exp.actual, act.actual)
                    }
                    is DictationDiffOp.Equal -> Unit
                }
            }
            assertEquals("${c.id} isCorrect", c.expected_is_correct, res.isCorrect)
            assertEquals("${c.id} rating", c.expected_rating, res.recommendedRating)
        }

        // 4. Mistake notebook filter cases (7)
        for (c in v12.mistake_notebook_cases) {
            val eval = MistakeNotebookEngine.evaluate(
                lapses = c.lapses,
                reviewLogs = c.review_logs.mapIndexed { idx, l ->
                    MistakeLogInput(
                        logId = "log_$idx",
                        isCorrect = l.is_correct,
                        rating = l.rating,
                        reviewedAtIso = l.reviewed_at
                    )
                }
            )
            assertEquals("${c.id} activeMistake", c.expected_active_mistake, eval.activeMistake)
            assertEquals("${c.id} status", c.expected_status, eval.status)
        }

        // 5. Exam countdown UTC+8 cases (4)
        for (c in v12.exam_countdown_cases) {
            val res = ExamCountdown.compute(c.targetDate, Instant.parse(c.nowUtcIso))
            assertEquals("${c.id} todayCst", c.expectedTodayCst, res.todayCst)
            assertEquals("${c.id} rawDays", c.expectedRawDays, res.rawDays)
            assertEquals("${c.id} daysRemaining", c.expectedDaysRemaining, res.daysRemaining)
            assertEquals("${c.id} status", c.expectedStatus, res.status)
            if (c.expectedStatusLabel != null) {
                assertEquals("${c.id} statusLabel", c.expectedStatusLabel, res.statusLabel)
            }
        }
    }
}
