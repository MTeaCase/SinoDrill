package com.sinodrill.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sinodrill.app.core.backup.BackupImportMode
import com.sinodrill.app.core.backup.BackupManager
import com.sinodrill.app.core.backup.CloudSyncClient
import com.sinodrill.app.core.fsrs.FsrsConfigLoader
import com.sinodrill.app.core.fsrs.FsrsEngine
import com.sinodrill.app.core.fsrs.RatingMappingInput
import com.sinodrill.app.core.model.BackupInstalledPack
import com.sinodrill.app.core.model.BackupUserSettings
import com.sinodrill.app.core.model.BackupV1
import com.sinodrill.app.core.model.ColorMode
import com.sinodrill.app.core.model.CountsPreview
import com.sinodrill.app.core.model.Entry
import com.sinodrill.app.core.model.ErrorProneBlank
import com.sinodrill.app.core.model.EtymologyBranch
import com.sinodrill.app.core.model.ExamGoal
import com.sinodrill.app.core.model.ExamScopePref
import com.sinodrill.app.core.model.ExerciseMode
import com.sinodrill.app.core.model.FsrsCardState
import com.sinodrill.app.core.model.GrammarDrill
import com.sinodrill.app.core.model.DrillChoice
import com.sinodrill.app.core.model.Sense
import com.sinodrill.app.core.model.SenseGraph
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.model.Wordbook
import com.sinodrill.app.core.quiz.BadgeMetrics
import com.sinodrill.app.core.quiz.BadgesEngine
import com.sinodrill.app.core.quiz.CultureEngine
import com.sinodrill.app.core.quiz.DictationDiffOp
import com.sinodrill.app.core.quiz.DictationEngine
import com.sinodrill.app.core.quiz.ExamCountdown
import com.sinodrill.app.core.quiz.ExamScopeFilter
import com.sinodrill.app.core.quiz.MistakeLogInput
import com.sinodrill.app.core.quiz.MistakeNotebookEngine
import com.sinodrill.app.core.quiz.PunctuationEngine
import com.sinodrill.app.core.quiz.QuizEngine
import com.sinodrill.app.core.quiz.TranslationEngine
import com.sinodrill.app.core.quiz.UxParityHelpers
import com.sinodrill.app.core.theme.ThemeResolver
import com.sinodrill.app.core.theme.TokensLoader
import com.sinodrill.app.core.theme.TokensLoader.toSinoDrillColors
import com.sinodrill.app.core.theme.toMaterial3ColorScheme
import com.sinodrill.app.core.tts.TtsSelector
import com.sinodrill.app.core.tts.TtsSelectionResult
import com.sinodrill.app.core.unicode.UnicodeSpan
import com.sinodrill.app.data.db.SinoDrillDatabase
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import com.sinodrill.app.data.prefs.UserSettingsState
import com.sinodrill.app.ui.viewmodel.countQuizReviews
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
private data class ModeFilterBeforeQuotaCase(
    val id: String,
    val wordbook_sense_count: Int? = null,
    val wordbook_drill_count: Int? = null,
    val daily_new_limit: Int? = null,
    val mode_filter: String,
    val expected_queue_length: Int? = null,
    val expected_target_type: String? = null,
    val active_wordbook_drill_count: Int? = null,
    val fallback_grammar_wordbook_id: String? = null,
    val fallback_grammar_wordbook_drill_count: Int? = null,
    val expected_resolved_wordbook_id: String? = null,
    val expected_fallback_triggered: Boolean? = null
)

@Serializable
private data class Shanghai7DayBucketingCase(
    val id: String,
    val nowUtcIso: String,
    val reviewTimestampsUtc: List<String>,
    val expectedTodayCst: String,
    val expectedCountsByCstDate: Map<String, Int>
)

@Serializable
private data class CoreDenominatorEntryFixture(
    val entry_id: String,
    val wordbook_ids: List<String>,
    val sense_count: Int
)

@Serializable
private data class CoreDenominatorIsolationCase(
    val id: String,
    val entries: List<CoreDenominatorEntryFixture>,
    val expected_core_sense_denominator: Int
)

@Serializable
private data class PackSubtitleCase(
    val id: String,
    val counts_preview: CountsPreview,
    val expected_counts_label: String
)

@Serializable
private data class IdsFormattingCase(
    val ids: String,
    val expected: String
)

@Serializable
private data class AnnotationTranslationCase(
    val translation: String,
    val expected_is_annotation_note: Boolean,
    val expected_label: String,
    val expected_display_text: String
)

@Serializable
private data class AntiSpoilerHintCase(
    val id: String,
    val quote_text: String? = null,
    val error_prone_blanks: List<String>? = null,
    val expected_first_char_slots: String? = null,
    val expected_must_not_contain_non_initial_blanks: List<String>? = null,
    val total_clues: Int? = null,
    val revealed_count: Int? = null,
    val expected_used_hint_penalty: Boolean? = null
)

@Serializable
private data class V121UxVectorsDocument(
    val mode_filter_before_quota_cases: List<ModeFilterBeforeQuotaCase>,
    val shanghai_7day_bucketing_cases: List<Shanghai7DayBucketingCase>,
    val core_denominator_isolation_cases: List<CoreDenominatorIsolationCase>,
    val pack_subtitle_cases: List<PackSubtitleCase>,
    val ids_formatting_cases: List<IdsFormattingCase>,
    val annotation_translation_detection_cases: List<AnnotationTranslationCase>,
    val anti_spoiler_hint_cases: List<AntiSpoilerHintCase>
)

@Serializable
private data class DailyFsrsIntervalCase(
    val id: String,
    val rating: Int,
    val is_retry: Boolean,
    val expected_min_scheduled_days: Int? = null,
    val expected_append_session_retry: Boolean? = null,
    val expected_write_review_log: Boolean? = null,
    val expected_interval_label_excludes: List<String> = emptyList()
)

@Serializable
private data class StudyLearnBridgeCase(
    val id: String,
    val learnedAtUtcIso: String,
    val action: String,
    val expectedDueUtcIso: String? = null,
    val expectedStability: Double,
    val expectedScheduledDays: Int
)

@Serializable
private data class ScopeDrillFixture(
    val drill_id: String,
    val stage_tags: List<String>,
    val category: String? = null,
    val is_textbook: Boolean,
    val textbook_volume: String? = null
)

@Serializable
private data class ExamScopeFilteringCase(
    val id: String,
    val active_wordbook_stage: String,
    val pref: ExamScopePref,
    val expected_effective_stage: String,
    val drills: List<ScopeDrillFixture>,
    val expected_matched_ids: List<String>
)

@Serializable
private data class TranslationGradingCase(
    val id: String,
    val sub_mode: String,
    val total_points: Int? = null,
    val wrong_points: Int? = null,
    val total_checklist: Int? = null,
    val checked_count: Int? = null,
    val used_hint: Boolean,
    val elapsed_ms: Long,
    val expected_is_correct: Boolean,
    val expected_rating: Int
)

@Serializable
private data class CultureGradingCase(
    val id: String,
    val is_correct_option: Boolean,
    val used_hint: Boolean,
    val elapsed_ms: Long,
    val expected_is_correct: Boolean,
    val expected_rating: Int
)

@Serializable
private data class BadgeMetricsFixture(
    val max_streak_days: Int,
    val mastered_core_senses: Int,
    val engaged_passages: Int,
    val resolved_mistakes: Int,
    val mastered_punctuation_drills: Int,
    val mastered_dictation_drills: Int,
    val mastered_translation_and_culture_drills: Int
)

@Serializable
private data class BadgeUnlockCase(
    val id: String,
    val metrics: BadgeMetricsFixture,
    val expected_unlocked_ids: List<String>,
    val expected_unlocked_count: Int
)

@Serializable
private data class V130VectorsDocument(
    val daily_fsrs_interval_cases: List<DailyFsrsIntervalCase>,
    val study_learn_bridge_cases: List<StudyLearnBridgeCase>,
    val exam_scope_filtering_cases: List<ExamScopeFilteringCase>,
    val translation_grading_cases: List<TranslationGradingCase>,
    val culture_grading_cases: List<CultureGradingCase>,
    val badge_unlock_cases: List<BadgeUnlockCase>,
    val v130_pack_subtitle_cases: List<PackSubtitleCase>
)

@Serializable
private data class MultiDay0400CstDueCase(
    val id: String,
    val reviewedAtUtcIso: String,
    val scheduledDays: Int,
    val expectedDueUtcIso: String
)

@Serializable
private data class Streak0400CstCase(
    val id: String,
    val reviewedAtUtcIsos: List<String>,
    val expected_max_streak_days: Int
)

@Serializable
private data class StatsTotalReviewsCase(
    val id: String,
    val exercise_modes: List<String>,
    val expected_total_reviews: Int
)

@Serializable
private data class BackupReadPassagesMergeCase(
    val id: String,
    val local_read_passages: List<String>,
    val remote_read_passages: List<String>,
    val expected_merged_sorted: List<String>
)

@Serializable
private data class V134VectorsDocument(
    val multi_day_0400_cst_due_cases: List<MultiDay0400CstDueCase>,
    val streak_0400_cst_cases: List<Streak0400CstCase>,
    val stats_total_reviews_cases: List<StatsTotalReviewsCase>,
    val backup_read_passages_merge_cases: List<BackupReadPassagesMergeCase>
)

@Serializable
private data class CoreQuotaExclusionCase(
    val id: String,
    val today_new_log_modes: List<String>,
    val expected_core_new_done: Int
)

@Serializable
private data class DailyIntervalLabel1600CstCase(
    val id: String,
    val reviewedAtUtcIso: String,
    val scheduledDays: Int,
    val dueUtcIso: String,
    val expected_label: String
)

@Serializable
private data class BlindDictationMultiEditCase(
    val id: String,
    val target_text: String,
    val user_input: String,
    val expected_wrong_count: Int,
    val expected_missing_count: Int,
    val expected_extra_count: Int,
    val expected_is_correct: Boolean,
    val expected_rating: Int? = null
)

@Serializable
private data class CloudSyncConvergenceHashCase(
    val id: String,
    val local_installed_packs: List<String>,
    val remote_installed_packs: List<String>,
    val expected_convergence_hash_equal: Boolean
)

@Serializable
private data class V135VectorsDocument(
    val core_quota_exclusion_cases: List<CoreQuotaExclusionCase>,
    val daily_interval_label_1600_cst_cases: List<DailyIntervalLabel1600CstCase>,
    val blind_dictation_multi_edit_cases: List<BlindDictationMultiEditCase>,
    val cloud_sync_convergence_hash_cases: List<CloudSyncConvergenceHashCase>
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
    val v1_2_vectors: V12VectorsDocument,
    val v1_2_1_ux_vectors: V121UxVectorsDocument,
    val v1_3_0_vectors: V130VectorsDocument,
    val v1_3_4_vectors: V134VectorsDocument,
    val v1_3_5_vectors: V135VectorsDocument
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

        // Verify daily-granularity FSRS-6 (fsrs-6-v2-daily): enable_short_term=false, scheduled_days >= 1, zero minute/hour previews
        assertEquals("fsrs-6-v2-daily", engine.configVersion)
        assertFalse(engine.config.enableShortTerm)
        assertTrue(engine.config.learningStepsMinutes.isEmpty())
        assertTrue(engine.config.relearningStepsMinutes.isEmpty())

        var now = Instant.parse("2026-12-09T14:00:00.000Z")
        var snapshot: com.sinodrill.app.core.fsrs.FsrsCardSnapshot? = null
        val previews = engine.previewAllRatings(snapshot, now, enableFuzz = false)
        previews.values.forEach { p ->
            assertFalse("preview must not contain 分钟: ${p.intervalLabel}", p.intervalLabel.contains("分钟"))
            assertFalse("preview must not contain 小时: ${p.intervalLabel}", p.intervalLabel.contains("小时"))
            assertTrue("due must be >= 1 day", p.nextSnapshot.scheduledDays >= 1.0)
        }
        val ratings = listOf(3, 3, 1, 2, 3)
        ratings.forEachIndexed { idx, r ->
            snapshot = engine.review(snapshot, r, now, enableFuzz = false)
            assertEquals("step $idx state must stay Review in daily mode", FsrsCardState.Review, snapshot!!.state)
            assertTrue("step $idx scheduled_days >= 1", snapshot!!.scheduledDays >= 1.0)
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

    @Test
    fun v1_2_1_ux_vectors_all7GroupsPassParity() {
        val ux = loadVectors().v1_2_1_ux_vectors
        assertEquals(2, ux.mode_filter_before_quota_cases.size)
        assertEquals(1, ux.shanghai_7day_bucketing_cases.size)
        assertEquals(1, ux.core_denominator_isolation_cases.size)
        assertEquals(4, ux.pack_subtitle_cases.size)
        assertEquals(5, ux.ids_formatting_cases.size)
        assertEquals(2, ux.annotation_translation_detection_cases.size)
        assertEquals(3, ux.anti_spoiler_hint_cases.size)

        // 1. modeFilter-before-quota & empty-grammar wordbook fallback
        for (c in ux.mode_filter_before_quota_cases) {
            if (c.id == "grammar_drill_not_starved_by_senses") {
                val entryIds = (0 until c.wordbook_sense_count!!).map { "e_dummy_$it" }
                val drillIds = (0 until c.wordbook_drill_count!!).map { "d_gram_$it" }
                val wb = Wordbook(
                    wordbookId = "wb_mixed_test",
                    title = "Mixed",
                    stage = "senior",
                    kind = "shici_mix",
                    description = "",
                    entryIds = entryIds,
                    drillIds = drillIds,
                    order = 1
                )
                val dummyBranch = EtymologyBranch("b1", "爱", null, "", "", "", SenseGraph(emptyList(), emptyList()))
                val entriesById = entryIds.associateWith { eid ->
                    val sense = Sense("s_$eid", "b1", "爱", "ai", "v.", "g", "", emptyList(), emptyList(), "", emptyList(), null, true)
                    Entry(eid, "爱", "shici", emptyList(), listOf(wb.wordbookId), "爫", "", listOf(dummyBranch), listOf(sense))
                }
                val sensesByEntryId = entriesById.mapValues { it.value.senses }
                val dummySource = com.sinodrill.app.core.model.SentenceSource("Test", null, null, null, true)
                val sentencesBySenseId = entryIds.associate { eid ->
                    "s_$eid" to listOf(
                        com.sinodrill.app.core.model.Sentence(
                            "sent_$eid", eid, "s_$eid", "爱民如子", listOf(0, 1), "love", dummySource, emptyList(), emptyList(), emptyList(), "爱民如子", "k", true
                        )
                    )
                }
                val drillsById = drillIds.associateWith { did ->
                    GrammarDrill(
                        did, "xuci_usage", "以", emptyList(), "以勇气闻名", listOf(0, 1), "左传", "问",
                        listOf(DrillChoice("A", "凭", true), DrillChoice("B", "用", false), DrillChoice("C", "因为", false), DrillChoice("D", "按照", false)),
                        "解析", "以勇气闻名", "k", null, emptyList(), true
                    )
                }
                val modeFilter = ExerciseMode.entries.first { it.wireValue == c.mode_filter }
                val stats = QuizEngine.buildDailySessionQueue(
                    wordbook = wb,
                    entriesById = entriesById,
                    sensesByEntryId = sensesByEntryId,
                    sentencesBySenseId = sentencesBySenseId,
                    drillsById = drillsById,
                    senseStatesById = emptyMap(),
                    drillStatesById = emptyMap(),
                    reviewLogs = emptyList(),
                    dailyNewLimit = c.daily_new_limit!!,
                    dailyReviewLimit = 80,
                    now = Instant.parse("2026-12-14T08:00:00Z"),
                    modeFilter = modeFilter
                )
                assertEquals(c.expected_queue_length!!, stats.queue.size)
                assertTrue(stats.queue.all { it.targetType == c.expected_target_type })
            } else {
                val activeWb = Wordbook(
                    wordbookId = "wb_shici_only",
                    title = "Shici",
                    stage = "senior",
                    kind = "shici_special",
                    description = "",
                    entryIds = listOf("e_ai_7231"),
                    drillIds = emptyList(),
                    order = 1
                )
                val fallbackWb = Wordbook(
                    wordbookId = c.fallback_grammar_wordbook_id!!,
                    title = "Grammar",
                    stage = "senior",
                    kind = "grammar_special",
                    description = "",
                    entryIds = emptyList(),
                    drillIds = (0 until c.fallback_grammar_wordbook_drill_count!!).map { "d_$it" },
                    order = 2
                )
                val resolved = UxParityHelpers.resolveGrammarWordbookFallback(activeWb, listOf(activeWb, fallbackWb))
                assertEquals(c.expected_fallback_triggered, resolved.fallbackTriggered)
                assertEquals(c.expected_resolved_wordbook_id, resolved.wordbook?.wordbookId)
            }
        }

        // 2. Asia/Shanghai (UTC+8) 7-day bucketing
        for (c in ux.shanghai_7day_bucketing_cases) {
            val activity = UxParityHelpers.computeShanghai7DayActivity(c.reviewTimestampsUtc, c.nowUtcIso)
            assertEquals("${c.id} todayCst", c.expectedTodayCst, activity.todayCst)
            for ((date, expectedCnt) in c.expectedCountsByCstDate) {
                assertEquals("${c.id} date $date", expectedCnt, activity.countsByDate[date])
            }
        }

        // 3. Core curriculum denominator isolation
        for (c in ux.core_denominator_isolation_cases) {
            val fakeEntries = c.entries.map { fixture ->
                val senses = (0 until fixture.sense_count).map { idx ->
                    Sense("${fixture.entry_id}_s$idx", "b", "字", "zi", "v.", "g", "", emptyList(), emptyList(), "", emptyList(), null, true)
                }
                Entry(fixture.entry_id, "字", "shici", emptyList(), fixture.wordbook_ids, "", "", emptyList(), senses)
            }
            assertEquals(c.expected_core_sense_denominator, UxParityHelpers.computeCoreCurriculumSenseCount(fakeEntries))
        }

        // 4. Dynamic pack subtitle formatter
        for (c in ux.pack_subtitle_cases) {
            assertEquals(c.id, c.expected_counts_label, UxParityHelpers.formatPackCountsSubtitle(c.counts_preview))
        }

        // 5. IDS structural formatting
        for (c in ux.ids_formatting_cases) {
            assertEquals("ids ${c.ids}", c.expected, UnicodeSpan.formatIdsStructure(c.ids))
        }

        // 6. Annotation-style translation detection
        for (c in ux.annotation_translation_detection_cases) {
            val formatted = UxParityHelpers.formatTranslationDisplay(c.translation)
            assertEquals(c.expected_is_annotation_note, formatted.isAnnotationNote)
            assertEquals(c.expected_label, formatted.label)
            assertEquals(c.expected_display_text, formatted.displayText)
        }

        // 7. Anti-spoiler hint rules
        for (c in ux.anti_spoiler_hint_cases) {
            if (c.id == "blind_dictation_clue_never_leaks_blanks") {
                val clue = DictationEngine.buildFirstCharClue(c.quote_text!!)
                assertEquals(c.expected_first_char_slots, clue)
                for (forbidden in c.expected_must_not_contain_non_initial_blanks!!) {
                    assertFalse("Clue leaked non-initial blank $forbidden", clue.contains(forbidden))
                }
            } else {
                assertEquals(
                    c.id,
                    c.expected_used_hint_penalty,
                    PunctuationEngine.shouldPenalizeHint(c.total_clues!!, c.revealed_count!!)
                )
            }
        }
    }

    @Test
    fun v1_3_0_vectors_allGroupsPassParity() {
        val v130 = loadVectors().v1_3_0_vectors
        val engine = createFsrsEngine()

        // 1. Daily FSRS interval & retry rules
        for (c in v130.daily_fsrs_interval_cases) {
            val (appendRetry, writeLog) = engine.shouldRequeueAndLog(c.rating, c.is_retry)
            if (c.expected_append_session_retry != null) {
                assertEquals(c.id, c.expected_append_session_retry, appendRetry)
            }
            if (c.expected_write_review_log != null) {
                assertEquals(c.id, c.expected_write_review_log, writeLog)
            }
            if (c.expected_min_scheduled_days != null) {
                val now = Instant.parse("2026-12-18T12:00:00Z")
                val snap = engine.review(null, c.rating, now, enableFuzz = false)
                assertTrue(c.id, snap.scheduledDays >= c.expected_min_scheduled_days.toDouble())
                val label = FsrsEngine.formatIntervalChinese(snap.due, now, dailyOnly = true)
                for (bad in c.expected_interval_label_excludes) {
                    assertFalse("${c.id} label=$label contains $bad", label.contains(bad))
                }
            }
        }

        // 2. Learn -> Practice next-day bridge (04:00 CST)
        for (c in v130.study_learn_bridge_cases) {
            val snap = engine.buildStudyLearnSnapshot(Instant.parse(c.learnedAtUtcIso), c.action)
            assertEquals(c.id, FsrsCardState.Review, snap.state)
            assertEquals(c.id, 1, snap.reps)
            assertEquals(c.id, c.expectedStability, snap.stability, 1e-4)
            assertEquals(c.id, c.expectedScheduledDays.toDouble(), snap.scheduledDays, 1e-4)
            if (c.expectedDueUtcIso != null) {
                assertEquals(c.id, Instant.parse(c.expectedDueUtcIso), snap.due)
            }
        }

        // 3. Exam scope filtering
        for (c in v130.exam_scope_filtering_cases) {
            val eff = ExamScopeFilter.resolveEffectiveStage(c.pref, c.active_wordbook_stage)
            assertEquals(c.id, c.expected_effective_stage, eff)
            val matched = c.drills.filter { d ->
                ExamScopeFilter.matches(
                    pref = c.pref,
                    effectiveStage = eff,
                    stageTags = d.stage_tags,
                    isTextbook = d.is_textbook,
                    textbookVolume = d.textbook_volume,
                    category = d.category
                )
            }.map { it.drill_id }
            assertEquals(c.id, c.expected_matched_ids, matched)
        }

        // 4. Translation grading (6A blanks & 6B self-eval)
        for (c in v130.translation_grading_cases) {
            val res = if (c.sub_mode == "blanks") {
                TranslationEngine.gradeBlanks(c.total_points!!, c.wrong_points!!, c.used_hint, c.elapsed_ms)
            } else {
                TranslationEngine.gradeSelfEval(c.total_checklist!!, c.checked_count!!, c.used_hint, c.elapsed_ms)
            }
            assertEquals("${c.id} isCorrect", c.expected_is_correct, res.isCorrect)
            assertEquals("${c.id} rating", c.expected_rating, res.recommendedRating)
        }

        // 5. Culture grading
        for (c in v130.culture_grading_cases) {
            val res = CultureEngine.grade(c.is_correct_option, c.used_hint, c.elapsed_ms)
            assertEquals("${c.id} isCorrect", c.expected_is_correct, res.isCorrect)
            assertEquals("${c.id} rating", c.expected_rating, res.recommendedRating)
        }

        // 6. 14 offline deterministic badges
        val badgesCfg = BadgesEngine.parseConfig(
            resolvePublicDir().resolve("schema/badges_config.json").readText(Charsets.UTF_8)
        )
        assertEquals(14, badgesCfg.badges.size)
        for (c in v130.badge_unlock_cases) {
            val evals = BadgesEngine.evaluateAll(
                badgesCfg,
                BadgeMetrics(
                    maxStreakDays = c.metrics.max_streak_days,
                    masteredCoreSenses = c.metrics.mastered_core_senses,
                    engagedPassages = c.metrics.engaged_passages,
                    resolvedMistakes = c.metrics.resolved_mistakes,
                    masteredPunctuationDrills = c.metrics.mastered_punctuation_drills,
                    masteredDictationDrills = c.metrics.mastered_dictation_drills,
                    masteredTranslationAndCultureDrills = c.metrics.mastered_translation_and_culture_drills
                )
            )
            val unlocked = evals.filter { it.unlocked }.map { it.badge.badgeId }
            assertEquals(c.id, c.expected_unlocked_count, unlocked.size)
            assertEquals(c.id, c.expected_unlocked_ids, unlocked)
        }

        // 7. extra-exam-v2 pack subtitle
        for (c in v130.v130_pack_subtitle_cases) {
            assertEquals(c.id, c.expected_counts_label, UxParityHelpers.formatPackCountsSubtitle(c.counts_preview))
        }
    }

    @Test
    fun v1_3_4_vectors_allGroupsPassParity() {
        val v134 = loadVectors().v1_3_4_vectors

        // 1. All >=1d FSRS due dates aligned to 04:00 CST (Anki-style study day rollover)
        assertTrue(v134.multi_day_0400_cst_due_cases.isNotEmpty())
        for (c in v134.multi_day_0400_cst_due_cases) {
            val actualDue = FsrsEngine.computeDailyDue(Instant.parse(c.reviewedAtUtcIso), c.scheduledDays)
            assertEquals(c.id, Instant.parse(c.expectedDueUtcIso), actualDue)
        }

        // 2. Streak badge calculation aligned to 04:00 CST
        assertTrue(v134.streak_0400_cst_cases.isNotEmpty())
        for (c in v134.streak_0400_cst_cases) {
            val actualStreak = BadgesEngine.computeMaxStreakDays(c.reviewedAtUtcIsos)
            assertEquals(c.id, c.expected_max_streak_days, actualStreak)
        }

        // 3. Stats totalReviews excludes study_learn
        assertTrue(v134.stats_total_reviews_cases.isNotEmpty())
        for (c in v134.stats_total_reviews_cases) {
            assertEquals(c.id, c.expected_total_reviews, countQuizReviews(c.exercise_modes))
        }

        // 4. BackupV1 read_passages union merge, deduplicated & sorted
        assertTrue(v134.backup_read_passages_merge_cases.isNotEmpty())
        for (c in v134.backup_read_passages_merge_cases) {
            assertEquals(
                c.id,
                c.expected_merged_sorted,
                BackupManager.mergeReadPassages(c.local_read_passages, c.remote_read_passages)
            )
        }

        // 5. tokens.json v1.3.5 onError contrast parity across all 4 themes
        val tokensDoc = TokensLoader.parseTokens(
            resolvePublicDir().resolve("design/tokens.json").readText(Charsets.UTF_8)
        )
        assertEquals("1.3.5", tokensDoc.version)
        for (key in listOf("paper-light", "paper-dark", "minimal-light", "minimal-dark")) {
            val parsed = tokensDoc.themes.getValue(key).colors.toSinoDrillColors()
            val fallback = TokensLoader.defaultPalette(key)
            assertEquals("$key onError mismatch", fallback.onError, parsed.onError)
            assertEquals("$key textMuted mismatch", fallback.textMuted, parsed.textMuted)
            assertEquals("$key warning mismatch", fallback.warning, parsed.warning)
            assertEquals("$key error mismatch", fallback.error, parsed.error)
            assertEquals("$key surfaceElevated mismatch", fallback.surfaceElevated, parsed.surfaceElevated)
            val isDark = key.endsWith("-dark")
            assertEquals("$key M3 onError mismatch", parsed.onError, parsed.toMaterial3ColorScheme(isDark).onError)
        }
    }

    @Test
    fun v1_3_5_vectors_allGroupsPassParity() {
        val v135 = loadVectors().v1_3_5_vectors
        val engine = createFsrsEngine()

        // 1. Core quota excludes all 4 exam modes + study_learn (P1-12)
        assertTrue(v135.core_quota_exclusion_cases.isNotEmpty())
        for (c in v135.core_quota_exclusion_cases) {
            assertEquals(c.id, c.expected_core_new_done, QuizEngine.countCoreNewDone(c.today_new_log_modes))
        }

        // 2. 16:00 CST FSRS interval label accuracy (P1-14)
        assertTrue(v135.daily_interval_label_1600_cst_cases.isNotEmpty())
        for (c in v135.daily_interval_label_1600_cst_cases) {
            val label = FsrsEngine.formatIntervalChinese(
                due = Instant.parse(c.dueUtcIso),
                now = Instant.parse(c.reviewedAtUtcIso),
                dailyOnly = true,
                scheduledDays = c.scheduledDays
            )
            assertEquals(c.id, c.expected_label, label)
            val labelFromCstDiff = FsrsEngine.formatIntervalChinese(
                due = Instant.parse(c.dueUtcIso),
                now = Instant.parse(c.reviewedAtUtcIso),
                dailyOnly = true
            )
            assertEquals("${c.id} (cst diff)", c.expected_label, labelFromCstDiff)
        }

        // 3. Blind dictation 5B multi-edit Levenshtein diff (P2-14)
        assertTrue(v135.blind_dictation_multi_edit_cases.isNotEmpty())
        for (c in v135.blind_dictation_multi_edit_cases) {
            val res = DictationEngine.gradeBlindWrite(
                quoteText = c.target_text,
                errorProneBlanks = emptyList(),
                userInput = c.user_input,
                usedHint = false,
                elapsedMs = 10_000L
            )
            val wrong = res.diffOps.count { it is DictationDiffOp.Substitute }
            val missing = res.diffOps.count { it is DictationDiffOp.Delete }
            val extra = res.diffOps.count { it is DictationDiffOp.Insert }
            assertEquals("${c.id} wrong", c.expected_wrong_count, wrong)
            assertEquals("${c.id} missing", c.expected_missing_count, missing)
            assertEquals("${c.id} extra", c.expected_extra_count, extra)
            assertEquals("${c.id} isCorrect", c.expected_is_correct, res.isCorrect)
            if (c.expected_rating != null) {
                assertEquals("${c.id} rating", c.expected_rating, res.recommendedRating)
            }
        }

        // 4. Cloud sync convergence hash excludes installed_packs (P1-16)
        assertTrue(v135.cloud_sync_convergence_hash_cases.isNotEmpty())
        for (c in v135.cloud_sync_convergence_hash_cases) {
            val baseSettings = BackupUserSettings(
                themeStyle = "paper",
                colorMode = "system",
                activeWordbookId = "wb_gk_120_shici"
            )
            val localBackup = BackupV1(
                schemaVersion = 1,
                exportedAt = "2026-12-27T00:00:00Z",
                clientPlatform = "android",
                fsrsConfigVersion = "fsrs-6-v2-daily",
                settings = baseSettings,
                installedPacks = c.local_installed_packs.map {
                    BackupInstalledPack(it, "1.0.0", "2026-12-27T00:00:00Z")
                }
            )
            val remoteBackup = localBackup.copy(
                clientPlatform = "web",
                installedPacks = c.remote_installed_packs.map {
                    BackupInstalledPack(it, "1.0.0", "2026-12-27T00:00:00Z")
                }
            )
            val h1 = CloudSyncClient.computeProgressAndSettingsHash(localBackup, json)
            val h2 = CloudSyncClient.computeProgressAndSettingsHash(remoteBackup, json)
            assertEquals(c.id, c.expected_convergence_hash_equal, h1 == h2)
        }

        // 5. Deterministic Fuzz seed makes preview & commit match identically (P1-15)
        val now = Instant.parse("2026-12-27T12:00:00Z")
        val card = engine.review(null, 4, now.minusSeconds(10 * 86400L), enableFuzz = false)
        val seed = FsrsEngine.computeFuzzSeed("s_test_fuzz", card.reps, now)
        val preview = engine.previewAllRatings(card, now, enableFuzz = true, fuzzSeed = seed).getValue(3)
        val committed = engine.review(card, 3, now, enableFuzz = true, fuzzSeed = seed)
        assertEquals(preview.nextSnapshot.scheduledDays, committed.scheduledDays, 1e-6)
        assertEquals(preview.nextDue, committed.due)

        // 6. formatWorkTitle eliminates double guillemets (P1-08)
        assertEquals("《劝学》", UxParityHelpers.formatWorkTitle("劝学"))
        assertEquals("《论语》十二章", UxParityHelpers.formatWorkTitle("《论语》十二章"))
    }
}
