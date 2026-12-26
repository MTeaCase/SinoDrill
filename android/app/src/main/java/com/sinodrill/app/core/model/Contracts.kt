package com.sinodrill.app.core.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
enum class ThemeStyle {
    @SerialName("paper")
    PAPER,

    @SerialName("minimal")
    MINIMAL;

    val wireValue: String
        get() = when (this) {
            PAPER -> "paper"
            MINIMAL -> "minimal"
        }
}

@Serializable
enum class ColorMode {
    @SerialName("light")
    LIGHT,

    @SerialName("dark")
    DARK,

    @SerialName("system")
    SYSTEM;

    val wireValue: String
        get() = when (this) {
            LIGHT -> "light"
            DARK -> "dark"
            SYSTEM -> "system"
        }
}

@Serializable
enum class FsrsCardState {
    New,
    Learning,
    Review,
    Relearning
}

@Serializable
enum class ExerciseMode {
    @SerialName("context_choice")
    CONTEXT_CHOICE,

    @SerialName("same_char_compare")
    SAME_CHAR_COMPARE,

    @SerialName("grammar_drill")
    GRAMMAR_DRILL,

    @SerialName("punctuation_drill")
    PUNCTUATION_DRILL,

    @SerialName("dictation_drill")
    DICTATION_DRILL,

    @SerialName("translation_drill")
    TRANSLATION_DRILL,

    @SerialName("culture_drill")
    CULTURE_DRILL;

    val wireValue: String
        get() = when (this) {
            CONTEXT_CHOICE -> "context_choice"
            SAME_CHAR_COMPARE -> "same_char_compare"
            GRAMMAR_DRILL -> "grammar_drill"
            PUNCTUATION_DRILL -> "punctuation_drill"
            DICTATION_DRILL -> "dictation_drill"
            TRANSLATION_DRILL -> "translation_drill"
            CULTURE_DRILL -> "culture_drill"
        }
}

@Serializable
data class CountsPreview(
    val entries: Int = 0,
    val senses: Int = 0,
    val sentences: Int = 0,
    @SerialName("grammar_drills") val grammarDrills: Int = 0,
    val passages: Int = 0,
    @SerialName("punctuation_drills") val punctuationDrills: Int = 0,
    @SerialName("dictation_drills") val dictationDrills: Int = 0,
    @SerialName("translation_drills") val translationDrills: Int = 0,
    @SerialName("culture_drills") val cultureDrills: Int = 0,
    @SerialName("audio_clips") val audioClips: Int = 0
)

@Serializable
data class RegistryPackItem(
    @SerialName("pack_id") val packId: String,
    @SerialName("pack_type") val packType: String,
    val title: String,
    val description: String? = null,
    val version: String,
    @SerialName("min_app_version") val minAppVersion: String,
    val bundled: Boolean,
    @SerialName("textbook_volume") val textbookVolume: String? = null,
    @SerialName("stage_coverage") val stageCoverage: List<String> = emptyList(),
    @SerialName("manifest_url") val manifestUrl: String,
    @SerialName("manifest_sha256") val manifestSha256: String,
    @SerialName("total_size_bytes") val totalSizeBytes: Long,
    val dependencies: List<String> = emptyList(),
    @SerialName("counts_preview") val countsPreview: CountsPreview? = null
)

@Serializable
data class PackRegistry(
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("curriculum_standard") val curriculumStandard: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("base_url") val baseUrl: String? = null,
    val packs: List<RegistryPackItem>
)

@Serializable
data class ShardDescriptor(
    val kind: String,
    val file: String,
    val sha256: String,
    @SerialName("size_bytes") val sizeBytes: Long,
    @SerialName("item_count") val itemCount: Int? = null
)

@Serializable
data class PackCounts(
    val wordbooks: Int = 0,
    val entries: Int = 0,
    val senses: Int = 0,
    val sentences: Int = 0,
    @SerialName("grammar_drills") val grammarDrills: Int = 0,
    val passages: Int = 0,
    @SerialName("seal_glyphs") val sealGlyphs: Int = 0,
    @SerialName("punctuation_drills") val punctuationDrills: Int = 0,
    @SerialName("dictation_drills") val dictationDrills: Int = 0,
    @SerialName("translation_drills") val translationDrills: Int = 0,
    @SerialName("culture_drills") val cultureDrills: Int = 0,
    @SerialName("audio_clips") val audioClips: Int = 0
)

@Serializable
data class PackManifest(
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("pack_id") val packId: String,
    @SerialName("pack_type") val packType: String,
    val title: String,
    val description: String? = null,
    val version: String,
    @SerialName("min_app_version") val minAppVersion: String,
    @SerialName("curriculum_standard") val curriculumStandard: String,
    @SerialName("textbook_volume") val textbookVolume: String? = null,
    @SerialName("built_at") val builtAt: String? = null,
    @SerialName("stage_coverage") val stageCoverage: List<String> = emptyList(),
    val counts: PackCounts,
    val shards: List<ShardDescriptor>,
    val dependencies: List<String> = emptyList()
)

@Serializable
data class Wordbook(
    @SerialName("wordbook_id") val wordbookId: String,
    val title: String,
    val stage: String,
    val kind: String,
    @SerialName("textbook_volume") val textbookVolume: String? = null,
    val description: String,
    @SerialName("entry_ids") val entryIds: List<String> = emptyList(),
    @SerialName("drill_ids") val drillIds: List<String> = emptyList(),
    val order: Int = 0
)

@Serializable
data class WordbooksShard(
    @SerialName("schema_version") val schemaVersion: Int,
    val wordbooks: List<Wordbook>
)

@Serializable
data class SenseGraphNode(
    val id: String,
    val label: String,
    @SerialName("sense_id") val senseId: String? = null,
    @SerialName("node_type") val nodeType: String,
    val tier: Int
)

@Serializable
data class SenseGraphEdge(
    val from: String,
    val to: String,
    val relation: String,
    val label: String? = null
)

@Serializable
data class SenseGraph(
    val nodes: List<SenseGraphNode> = emptyList(),
    val edges: List<SenseGraphEdge> = emptyList()
)

@Serializable
data class EtymologyBranch(
    @SerialName("branch_id") val branchId: String,
    @SerialName("trad_form") val tradForm: String,
    @SerialName("seal_glyph_key") val sealGlyphKey: String? = null,
    @SerialName("shuowen_raw") val shuowenRaw: String = "",
    @SerialName("shuowen_plain") val shuowenPlain: String = "",
    @SerialName("extension_summary") val extensionSummary: String = "",
    @SerialName("sense_graph") val senseGraph: SenseGraph = SenseGraph()
)

@Serializable
data class Sense(
    @SerialName("sense_id") val senseId: String,
    @SerialName("branch_id") val branchId: String,
    @SerialName("trad_form") val tradForm: String,
    val pinyin: String,
    val pos: String,
    val gloss: String,
    @SerialName("textbook_gloss_align") val textbookGlossAlign: String = "",
    @SerialName("stage_tags") val stageTags: List<String> = emptyList(),
    @SerialName("grammar_tags") val grammarTags: List<String> = emptyList(),
    @SerialName("mnemonic_tip") val mnemonicTip: String = "",
    @SerialName("extra_distractors") val extraDistractors: List<String> = emptyList(),
    @SerialName("conflict_group") val conflictGroup: String? = null,
    val verified: Boolean = false
)

@Serializable
data class Entry(
    @SerialName("entry_id") val entryId: String,
    val char: String,
    val category: String,
    @SerialName("stage_tags") val stageTags: List<String> = emptyList(),
    @SerialName("wordbook_ids") val wordbookIds: List<String> = emptyList(),
    val radical: String = "",
    @SerialName("ids_decomposition") val idsDecomposition: String = "",
    @SerialName("etymology_branches") val etymologyBranches: List<EtymologyBranch> = emptyList(),
    val senses: List<Sense> = emptyList()
)

@Serializable
data class EntriesShard(
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("shard_id") val shardId: String? = null,
    val entries: List<Entry>
)

@Serializable
data class ContextPinyinItem(
    val index: Int,
    val char: String,
    val pinyin: String,
    val note: String? = null
)

@Serializable
data class SentenceSource(
    val work: String,
    val author: String? = null,
    val dynasty: String? = null,
    @SerialName("textbook_volume") val textbookVolume: String? = null,
    @SerialName("is_textbook") val isTextbook: Boolean = false
)

@Serializable
data class Sentence(
    @SerialName("sentence_id") val sentenceId: String,
    @SerialName("entry_id") val entryId: String,
    @SerialName("sense_id") val senseId: String,
    val text: String,
    @SerialName("target_span") val targetSpan: List<Int>,
    val translation: String,
    val source: SentenceSource,
    @SerialName("stage_tags") val stageTags: List<String> = emptyList(),
    @SerialName("grammar_tags") val grammarTags: List<String> = emptyList(),
    @SerialName("context_pinyin") val contextPinyin: List<ContextPinyinItem> = emptyList(),
    @SerialName("tts_text") val ttsText: String,
    @SerialName("audio_key") val audioKey: String,
    val verified: Boolean = false
)

@Serializable
data class SentencesShard(
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("shard_id") val shardId: String? = null,
    val sentences: List<Sentence>
)

@Serializable
data class DrillChoice(
    val id: String,
    val text: String,
    @SerialName("is_correct") val isCorrect: Boolean
)

@Serializable
data class GrammarDrill(
    @SerialName("drill_id") val drillId: String,
    @SerialName("drill_type") val drillType: String,
    @SerialName("sub_type") val subType: String,
    @SerialName("stage_tags") val stageTags: List<String> = emptyList(),
    @SerialName("prompt_sentence") val promptSentence: String,
    @SerialName("highlight_span") val highlightSpan: List<Int>,
    @SerialName("source_work") val sourceWork: String,
    val question: String,
    val choices: List<DrillChoice>,
    val explanation: String,
    @SerialName("tts_text") val ttsText: String,
    @SerialName("audio_key") val audioKey: String,
    @SerialName("entry_id") val entryId: String? = null,
    @SerialName("context_pinyin") val contextPinyin: List<ContextPinyinItem> = emptyList(),
    val verified: Boolean = false
)

@Serializable
data class GrammarDrillsShard(
    @SerialName("schema_version") val schemaVersion: Int,
    val drills: List<GrammarDrill>
)

@Serializable
data class ClueSpan(
    val span: List<Int>,
    val label: String,
    val explanation: String
)

@Serializable
data class PunctuationDrill(
    @SerialName("drill_id") val drillId: String,
    @SerialName("raw_text") val rawText: String,
    @SerialName("punctuated_text") val punctuatedText: String,
    @SerialName("break_indices") val breakIndices: List<Int>,
    @SerialName("acceptable_extra_breaks") val acceptableExtraBreaks: List<Int> = emptyList(),
    @SerialName("candidate_slots") val candidateSlots: List<Int> = emptyList(),
    @SerialName("clue_spans") val clueSpans: List<ClueSpan> = emptyList(),
    val translation: String,
    val source: SentenceSource,
    @SerialName("stage_tags") val stageTags: List<String> = emptyList(),
    val difficulty: Int = 2,
    @SerialName("context_pinyin") val contextPinyin: List<ContextPinyinItem> = emptyList(),
    @SerialName("tts_text") val ttsText: String,
    @SerialName("audio_key") val audioKey: String,
    val verified: Boolean = false
)

@Serializable
data class PunctuationDrillsShard(
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("shard_id") val shardId: String? = null,
    val drills: List<PunctuationDrill>
)

@Serializable
data class ErrorProneBlank(
    val span: List<Int>,
    val char: String,
    val distractors: List<String>,
    val tip: String
)

@Serializable
data class DictationDrill(
    @SerialName("drill_id") val drillId: String,
    val genre: String,
    @SerialName("scenario_prompt") val scenarioPrompt: String,
    @SerialName("quote_text") val quoteText: String,
    @SerialName("error_prone_blanks") val errorProneBlanks: List<ErrorProneBlank>,
    val translation: String,
    val source: SentenceSource,
    @SerialName("stage_tags") val stageTags: List<String> = emptyList(),
    val difficulty: Int = 2,
    @SerialName("context_pinyin") val contextPinyin: List<ContextPinyinItem> = emptyList(),
    @SerialName("tts_text") val ttsText: String,
    @SerialName("audio_key") val audioKey: String,
    val verified: Boolean = false
)

@Serializable
data class DictationDrillsShard(
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("shard_id") val shardId: String? = null,
    val drills: List<DictationDrill>
)

@Serializable
data class ScoringPoint(
    @SerialName("point_id") val pointId: String,
    val span: List<Int>,
    val term: String,
    @SerialName("point_type") val pointType: String,
    @SerialName("correct_translation") val correctTranslation: String,
    val distractors: List<String>,
    val note: String
)

@Serializable
data class TranslationDrill(
    @SerialName("drill_id") val drillId: String,
    @SerialName("source_text") val sourceText: String,
    @SerialName("reference_translation") val referenceTranslation: String,
    @SerialName("scoring_points") val scoringPoints: List<ScoringPoint>,
    val source: SentenceSource,
    @SerialName("stage_tags") val stageTags: List<String> = emptyList(),
    val difficulty: Int = 2,
    @SerialName("context_pinyin") val contextPinyin: List<ContextPinyinItem> = emptyList(),
    @SerialName("tts_text") val ttsText: String,
    @SerialName("audio_key") val audioKey: String,
    val verified: Boolean = false
)

@Serializable
data class TranslationDrillsShard(
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("shard_id") val shardId: String? = null,
    val drills: List<TranslationDrill>
)

@Serializable
data class CultureOption(
    val key: String,
    val text: String,
    @SerialName("is_correct") val isCorrect: Boolean,
    @SerialName("item_note") val itemNote: String
)

@Serializable
data class CultureDrill(
    @SerialName("drill_id") val drillId: String,
    val subtype: String, // "concept_choice" | "error_spot"
    val category: String, // "official" | "etiquette" | "exam" | "calendar" | "geography" | "kinship"
    val term: String,
    val summary: String,
    val prompt: String,
    @SerialName("context_sentence") val contextSentence: String? = null,
    @SerialName("highlight_span") val highlightSpan: List<Int>? = null,
    val options: List<CultureOption>,
    val explanation: String,
    @SerialName("mnemonic_tip") val mnemonicTip: String,
    val source: SentenceSource,
    @SerialName("stage_tags") val stageTags: List<String> = emptyList(),
    val difficulty: Int = 2,
    @SerialName("context_pinyin") val contextPinyin: List<ContextPinyinItem> = emptyList(),
    @SerialName("tts_text") val ttsText: String,
    @SerialName("audio_key") val audioKey: String,
    val verified: Boolean = false
)

@Serializable
data class CultureDrillsShard(
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("shard_id") val shardId: String? = null,
    val drills: List<CultureDrill>
)

@Serializable
data class ExamScopePref(
    val stage: String = "auto", // "auto" | "all" | "junior" | "senior"
    val scope: String = "all", // "all" | "textbook_all" | "extracurricular" | "g7a..hs_opt3" | "cat:<cat>"
    val genre: String? = null // "all" | "prose" | "poetry" (for dictation)
)

@Serializable
data class BadgeCategory(
    val id: String,
    val label: String
)

@Serializable
data class BadgeDefinition(
    @SerialName("badge_id") val badgeId: String,
    val category: String,
    @SerialName("seal_text") val sealText: String,
    val title: String,
    val description: String,
    val metric: String,
    val threshold: Int,
    val accent: String = "primary"
)

@Serializable
data class BadgesConfig(
    @SerialName("schema_version") val schemaVersion: Int = 1,
    val version: String = "1.3.0",
    val categories: List<BadgeCategory> = emptyList(),
    val badges: List<BadgeDefinition> = emptyList()
)

@Serializable
data class PrivacySection(
    val heading: String,
    val paragraphs: List<String> = emptyList()
)

@Serializable
data class PrivacyPolicy(
    @SerialName("schema_version") val schemaVersion: Int = 1,
    @SerialName("policy_version") val policyVersion: Int = 1,
    @SerialName("effective_date") val effectiveDate: String = "",
    val title: String = "SinoDrill（文言精练）隐私协议",
    val summary: String = "",
    val sections: List<PrivacySection> = emptyList()
)

@Serializable
data class PassageAnnotation(
    val span: List<Int>,
    val surface: String,
    @SerialName("sense_id") val senseId: String? = null,
    @SerialName("entry_id") val entryId: String? = null,
    val gloss: String,
    val pinyin: String? = null,
    @SerialName("grammar_tags") val grammarTags: List<String> = emptyList()
)

@Serializable
data class PassageParagraph(
    @SerialName("para_index") val paraIndex: Int,
    val text: String,
    val translation: String,
    @SerialName("tts_text") val ttsText: String? = null,
    @SerialName("audio_key") val audioKey: String? = null,
    val annotations: List<PassageAnnotation> = emptyList()
)

@Serializable
data class Passage(
    @SerialName("passage_id") val passageId: String,
    @SerialName("textbook_volume") val textbookVolume: String,
    val stage: String,
    val title: String,
    val author: String,
    val dynasty: String,
    @SerialName("unit_title") val unitTitle: String? = null,
    @SerialName("background_note") val backgroundNote: String? = null,
    val paragraphs: List<PassageParagraph> = emptyList()
)

@Serializable
data class PassagesShard(
    @SerialName("schema_version") val schemaVersion: Int,
    val passages: List<Passage>
)

@Serializable
data class SealGlyphRecord(
    val char: String,
    @SerialName("trad_form") val tradForm: String,
    @SerialName("path_d") val pathD: String,
    @SerialName("unicode_seal") val unicodeSeal: String? = null
)

@Serializable
data class SealGlyphsShard(
    @SerialName("schema_version") val schemaVersion: Int = 1,
    val viewBox: String,
    @SerialName("source_font") val sourceFont: String,
    val license: String,
    val glyphs: Map<String, SealGlyphRecord>
)

@Serializable
data class MasteryThresholdConfig(
    @SerialName("required_state") val requiredState: String,
    @SerialName("min_stability_days") val minStabilityDays: Double,
    @SerialName("rule_expression") val ruleExpression: String = ""
)

@Serializable
data class StudyLearnInitialCardConfig(
    val state: String = "Review",
    val reps: Int = 1,
    @SerialName("stability_days") val stabilityDays: Double = 1.0,
    val difficulty: Double = 5.0,
    @SerialName("scheduled_days") val scheduledDays: Int = 1,
    @SerialName("due_policy") val duePolicy: String = "next_shanghai_study_day_0400",
    @SerialName("skip_familiar_stability_days") val skipFamiliarStabilityDays: Double = 7.0,
    @SerialName("skip_familiar_scheduled_days") val skipFamiliarScheduledDays: Int = 7
)

@Serializable
data class DefaultLimitsConfig(
    @SerialName("daily_new_limit") val dailyNewLimit: Int = 15,
    @SerialName("daily_review_limit") val dailyReviewLimit: Int = 80,
    @SerialName("daily_mixed_exam_per_mode") val dailyMixedExamPerMode: Int = 3,
    @SerialName("show_fsrs_rating_bar") val showFsrsRatingBar: Boolean = false
)

@Serializable
data class FsrsConfig(
    @SerialName("schema_version") val schemaVersion: Int = 1,
    @SerialName("fsrs_config_version") val fsrsConfigVersion: String,
    val algorithm: String = "FSRS-6",
    val description: String = "",
    @SerialName("request_retention") val requestRetention: Double = 0.90,
    @SerialName("maximum_interval") val maximumInterval: Int = 365,
    @SerialName("min_interval_days") val minIntervalDays: Int = 1,
    @SerialName("enable_short_term") val enableShortTerm: Boolean = false,
    @SerialName("session_requeue_on_again") val sessionRequeueOnAgain: Boolean = true,
    @SerialName("enable_fuzz") val enableFuzz: Boolean = false,
    @SerialName("enable_fuzz_ui_overridable") val enableFuzzUiOverridable: Boolean = true,
    val w: List<Double>,
    @SerialName("learning_steps_minutes") val learningStepsMinutes: List<Int> = emptyList(),
    @SerialName("relearning_steps_minutes") val relearningStepsMinutes: List<Int> = emptyList(),
    @SerialName("study_learn_initial_card") val studyLearnInitialCard: StudyLearnInitialCardConfig = StudyLearnInitialCardConfig(),
    val ratings: Map<String, Int> = emptyMap(),
    val states: Map<String, Int> = emptyMap(),
    @SerialName("mastery_threshold") val masteryThreshold: MasteryThresholdConfig,
    @SerialName("default_limits") val defaultLimits: DefaultLimitsConfig = DefaultLimitsConfig()
)

@Serializable
data class ExamGoal(
    val enabled: Boolean,
    val examType: String,
    val label: String,
    val targetDate: String
)

@Serializable
data class BackupUserSettings(
    val themeStyle: String,
    val colorMode: String,
    val activeWordbookId: String,
    val ttsRate: Double = 0.88,
    val dailyNewLimit: Int = 15,
    val dailyReviewLimit: Int = 80,
    val enableFuzz: Boolean = false,
    val autoPlayTts: Boolean = false,
    val examGoal: ExamGoal? = null,
    val showFsrsRatingBar: Boolean? = null,
    val dailyMixedExamPerMode: Int? = null,
    val mixedSessionModules: List<String>? = null,
    val examScopes: Map<String, ExamScopePref>? = null,
    val privacyAcceptedVersion: Int? = null
)

@Serializable
data class BackupSenseState(
    @SerialName("sense_id") val senseId: String,
    val state: FsrsCardState,
    val due: String,
    val stability: Double,
    val difficulty: Double,
    @SerialName("elapsed_days") val elapsedDays: Double,
    @SerialName("scheduled_days") val scheduledDays: Double,
    @SerialName("learning_steps") val learningSteps: Int = 0,
    val reps: Int,
    val lapses: Int,
    @SerialName("last_review") val lastReview: String? = null,
    @SerialName("recent_sentence_ids") val recentSentenceIds: List<String> = emptyList()
)

@Serializable
data class BackupDrillState(
    @SerialName("drill_id") val drillId: String,
    val state: FsrsCardState,
    val due: String,
    val stability: Double,
    val difficulty: Double,
    @SerialName("elapsed_days") val elapsedDays: Double,
    @SerialName("scheduled_days") val scheduledDays: Double,
    @SerialName("learning_steps") val learningSteps: Int = 0,
    val reps: Int,
    val lapses: Int,
    @SerialName("last_review") val lastReview: String? = null
)

@Serializable
data class BackupReviewLog(
    @SerialName("log_id") val logId: String,
    @SerialName("target_type") val targetType: String,
    @SerialName("target_id") val targetId: String,
    @SerialName("exercise_mode") val exerciseMode: String,
    @SerialName("sentence_id") val sentenceId: String? = null,
    val rating: Int,
    @SerialName("state_before") val stateBefore: FsrsCardState,
    @SerialName("due_before") val dueBefore: String,
    @SerialName("stability_before") val stabilityBefore: Double,
    @SerialName("difficulty_before") val difficultyBefore: Double,
    @SerialName("elapsed_days") val elapsedDays: Double,
    @SerialName("scheduled_days") val scheduledDays: Double,
    @SerialName("response_ms") val responseMs: Long,
    @SerialName("used_hint") val usedHint: Boolean,
    @SerialName("is_correct") val isCorrect: Boolean,
    @SerialName("reviewed_at") val reviewedAt: String
)

@Serializable(with = BackupBookmarkSerializer::class)
data class BackupBookmark(
    @SerialName("target_type") val targetType: String,
    @SerialName("target_id") val targetId: String,
    val note: String? = null,
    @SerialName("created_at") val createdAt: String? = null
)

object BackupBookmarkSerializer : KSerializer<BackupBookmark> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("BackupBookmark")

    override fun deserialize(decoder: Decoder): BackupBookmark {
        val jsonDecoder = decoder as? JsonDecoder
            ?: error("BackupBookmarkSerializer only supports JSON")
        val element = jsonDecoder.decodeJsonElement()
        return when (element) {
            is JsonPrimitive -> {
                val id = element.content
                val inferredType = when {
                    id.startsWith("s_") -> "sense"
                    id.startsWith("sent_") -> "sentence"
                    id.startsWith("d_") -> "drill"
                    id.startsWith("p_") -> "passage"
                    else -> "entry"
                }
                BackupBookmark(targetType = inferredType, targetId = id, note = null, createdAt = null)
            }
            is JsonObject -> {
                val obj = element.jsonObject
                BackupBookmark(
                    targetType = obj["target_type"]?.jsonPrimitive?.content ?: "entry",
                    targetId = obj["target_id"]?.jsonPrimitive?.content ?: "",
                    note = obj["note"]?.jsonPrimitive?.contentOrNull,
                    createdAt = obj["created_at"]?.jsonPrimitive?.contentOrNull
                )
            }
            else -> error("Unexpected JSON element for bookmark: $element")
        }
    }

    override fun serialize(encoder: Encoder, value: BackupBookmark) {
        val jsonEncoder = encoder as? JsonEncoder
            ?: error("BackupBookmarkSerializer only supports JSON")
        val map = buildMap {
            put("target_type", JsonPrimitive(value.targetType))
            put("target_id", JsonPrimitive(value.targetId))
            if (value.note != null) put("note", JsonPrimitive(value.note))
            if (value.createdAt != null) put("created_at", JsonPrimitive(value.createdAt))
        }
        jsonEncoder.encodeJsonElement(JsonObject(map))
    }
}

@Serializable
data class BackupInstalledPack(
    @SerialName("pack_id") val packId: String,
    val version: String,
    @SerialName("installed_at") val installedAt: String
)

@Serializable
data class BackupV1(
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("exported_at") val exportedAt: String,
    @SerialName("client_platform") val clientPlatform: String,
    @SerialName("client_version") val clientVersion: String? = null,
    @SerialName("fsrs_config_version") val fsrsConfigVersion: String,
    val settings: BackupUserSettings,
    @SerialName("sense_states") val senseStates: List<BackupSenseState> = emptyList(),
    @SerialName("drill_states") val drillStates: List<BackupDrillState> = emptyList(),
    @SerialName("review_logs") val reviewLogs: List<BackupReviewLog> = emptyList(),
    val bookmarks: List<BackupBookmark> = emptyList(),
    @SerialName("installed_packs") val installedPacks: List<BackupInstalledPack> = emptyList(),
    @SerialName("read_passages") val readPassages: List<String> = emptyList()
)

@Serializable
data class AppVersionManifest(
    @SerialName("schema_version") val schemaVersion: Int = 1,
    @SerialName("latest_version_code") val latestVersionCode: Int,
    @SerialName("latest_version_name") val latestVersionName: String,
    @SerialName("min_supported_code") val minSupportedCode: Int,
    @SerialName("apk_url") val apkUrl: String,
    @SerialName("fallback_urls") val fallbackUrls: List<String> = emptyList(),
    @SerialName("release_page_url") val releasePageUrl: String? = null,
    @SerialName("apk_sha256") val apkSha256: String,
    @SerialName("apk_size_bytes") val apkSizeBytes: Long,
    @SerialName("released_at") val releasedAt: String = "",
    val changelog: List<String> = emptyList(),
    @SerialName("force_update_message") val forceUpdateMessage: String? = null
)
