package com.sinodrill.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "wordbooks")
data class WordbookEntity(
    @PrimaryKey val wordbookId: String,
    val packId: String,
    val title: String,
    val stage: String,
    val kind: String,
    val textbookVolume: String?,
    val description: String,
    val orderIndex: Int,
    val entryIdsJson: String,
    val drillIdsJson: String
)

@Entity(
    tableName = "entries",
    indices = [Index("char"), Index("packId")]
)
data class EntryEntity(
    @PrimaryKey val entryId: String,
    val packId: String,
    val char: String,
    val category: String,
    val radical: String,
    val idsDecomposition: String,
    val stageTagsJson: String,
    val wordbookIdsJson: String,
    val etymologyBranchesJson: String
)

@Entity(
    tableName = "senses",
    indices = [Index("entryId"), Index("conflictGroup"), Index("packId")]
)
data class SenseEntity(
    @PrimaryKey val senseId: String,
    val entryId: String,
    val branchId: String,
    val packId: String,
    val tradForm: String,
    val pinyin: String,
    val pos: String,
    val gloss: String,
    val textbookGlossAlign: String,
    val mnemonicTip: String,
    val conflictGroup: String?,
    val verified: Boolean,
    val stageTagsJson: String,
    val grammarTagsJson: String,
    val extraDistractorsJson: String
)

@Entity(
    tableName = "sentences",
    indices = [Index("senseId"), Index("entryId"), Index("packId")]
)
data class SentenceEntity(
    @PrimaryKey val sentenceId: String,
    val entryId: String,
    val senseId: String,
    val packId: String,
    val text: String,
    val targetStart: Int,
    val targetEnd: Int,
    val translation: String,
    val sourceWork: String,
    val sourceAuthor: String?,
    val sourceDynasty: String?,
    val textbookVolume: String?,
    val isTextbook: Boolean,
    val contextPinyinJson: String,
    val ttsText: String,
    val audioKey: String,
    val verified: Boolean,
    val stageTagsJson: String,
    val grammarTagsJson: String
)

@Entity(
    tableName = "grammar_drills",
    indices = [Index("drillType"), Index("packId")]
)
data class GrammarDrillEntity(
    @PrimaryKey val drillId: String,
    val packId: String,
    val drillType: String,
    val subType: String,
    val promptSentence: String,
    val highlightStart: Int,
    val highlightEnd: Int,
    val sourceWork: String,
    val question: String,
    val choicesJson: String,
    val explanation: String,
    val ttsText: String,
    val audioKey: String,
    val entryId: String?,
    val contextPinyinJson: String,
    val stageTagsJson: String,
    val verified: Boolean
)

@Entity(
    tableName = "punctuation_drills",
    indices = [Index("packId"), Index("difficulty")]
)
data class PunctuationDrillEntity(
    @PrimaryKey val drillId: String,
    val packId: String,
    val rawText: String,
    val punctuatedText: String,
    val breakIndicesJson: String,
    val acceptableExtraBreaksJson: String,
    val candidateSlotsJson: String,
    val clueSpansJson: String,
    val translation: String,
    val sourceWork: String,
    val sourceAuthor: String?,
    val sourceDynasty: String?,
    val textbookVolume: String?,
    val isTextbook: Boolean,
    val stageTagsJson: String,
    val difficulty: Int,
    val contextPinyinJson: String,
    val ttsText: String,
    val audioKey: String,
    val verified: Boolean
)

@Entity(
    tableName = "dictation_drills",
    indices = [Index("packId"), Index("genre")]
)
data class DictationDrillEntity(
    @PrimaryKey val drillId: String,
    val packId: String,
    val genre: String,
    val scenarioPrompt: String,
    val quoteText: String,
    val errorProneBlanksJson: String,
    val translation: String,
    val sourceWork: String,
    val sourceAuthor: String?,
    val sourceDynasty: String?,
    val textbookVolume: String?,
    val isTextbook: Boolean,
    val stageTagsJson: String,
    val difficulty: Int,
    val contextPinyinJson: String,
    val ttsText: String,
    val audioKey: String,
    val verified: Boolean
)

@Entity(
    tableName = "translation_drills",
    indices = [Index("packId"), Index("difficulty")]
)
data class TranslationDrillEntity(
    @PrimaryKey val drillId: String,
    val packId: String,
    val sourceText: String,
    val referenceTranslation: String,
    val scoringPointsJson: String,
    val sourceWork: String,
    val sourceAuthor: String?,
    val sourceDynasty: String?,
    val textbookVolume: String?,
    val isTextbook: Boolean,
    val stageTagsJson: String,
    val difficulty: Int,
    val contextPinyinJson: String,
    val ttsText: String,
    val audioKey: String,
    val verified: Boolean
)

@Entity(
    tableName = "culture_drills",
    indices = [Index("packId"), Index("category"), Index("subtype")]
)
data class CultureDrillEntity(
    @PrimaryKey val drillId: String,
    val packId: String,
    val subtype: String,
    val category: String,
    val term: String,
    val summary: String,
    val prompt: String,
    val contextSentence: String?,
    val highlightSpanJson: String?,
    val optionsJson: String,
    val explanation: String,
    val mnemonicTip: String,
    val sourceWork: String,
    val sourceAuthor: String?,
    val sourceDynasty: String?,
    val textbookVolume: String?,
    val isTextbook: Boolean,
    val stageTagsJson: String,
    val difficulty: Int,
    val contextPinyinJson: String,
    val ttsText: String,
    val audioKey: String,
    val verified: Boolean
)

@Entity(
    tableName = "passages",
    indices = [Index("textbookVolume"), Index("packId")]
)
data class PassageEntity(
    @PrimaryKey val passageId: String,
    val packId: String,
    val textbookVolume: String,
    val stage: String,
    val title: String,
    val author: String,
    val dynasty: String,
    val unitTitle: String?,
    val backgroundNote: String?,
    val paragraphsJson: String
)

@Entity(
    tableName = "seal_glyphs",
    indices = [Index("packId")]
)
data class SealGlyphEntity(
    @PrimaryKey val glyphKey: String,
    val packId: String,
    val char: String,
    val tradForm: String,
    val pathD: String,
    val unicodeSeal: String?
)

@Entity(tableName = "installed_packs")
data class InstalledPackEntity(
    @PrimaryKey val packId: String,
    val packType: String,
    val title: String,
    val version: String,
    val installedAtIso: String
)

@Entity(
    tableName = "installed_shards",
    primaryKeys = ["packId", "file"]
)
data class InstalledShardEntity(
    val packId: String,
    val file: String,
    val kind: String,
    val sha256: String,
    val sizeBytes: Long
)

@Entity(
    tableName = "lexicon_index",
    indices = [
        Index(value = ["char"], name = "index_lexicon_index_char"),
        Index(value = ["packId"], name = "index_lexicon_index_packId"),
        Index(value = ["sourceTier", "char"], name = "index_lexicon_index_sourceTier_char"),
        Index(value = ["category"], name = "index_lexicon_index_category")
    ]
)
data class LexiconIndexEntity(
    @PrimaryKey val entryId: String,
    val packId: String,
    val char: String,
    val category: String,
    val sourceTier: Int,
    val hasTextbookAlign: Boolean,
    val tradForms: String,
    val primaryTradForm: String,
    val primarySealKey: String?,
    val pinyinsDisplay: String,
    val pinyinNorm: String,
    val radical: String,
    val previewGloss: String,
    val senseCount: Int,
    val searchTokens: String
)

/**
 * User State Entities — CRITICAL: NO @ForeignKey constraints to content tables!
 * Guarantees pack uninstalls and sinodrill-backup-v1.json imports preserve orphan progress.
 */
@Entity(
    tableName = "sense_states",
    indices = [Index(value = ["state", "dueEpochMs"])]
)
data class SenseStateEntity(
    @PrimaryKey val senseId: String,
    val state: String,
    val dueEpochMs: Long,
    val dueIso: String,
    val stability: Double,
    val difficulty: Double,
    val elapsedDays: Double,
    val scheduledDays: Double,
    val learningSteps: Int,
    val reps: Int,
    val lapses: Int,
    val lastReviewIso: String?,
    val recentSentenceIdsJson: String
)

@Entity(
    tableName = "drill_states",
    indices = [Index(value = ["state", "dueEpochMs"])]
)
data class DrillStateEntity(
    @PrimaryKey val drillId: String,
    val state: String,
    val dueEpochMs: Long,
    val dueIso: String,
    val stability: Double,
    val difficulty: Double,
    val elapsedDays: Double,
    val scheduledDays: Double,
    val learningSteps: Int,
    val reps: Int,
    val lapses: Int,
    val lastReviewIso: String?
)

@Entity(
    tableName = "review_logs",
    indices = [Index("reviewedAtIso")]
)
data class ReviewLogEntity(
    @PrimaryKey val logId: String,
    val targetType: String,
    val targetId: String,
    val exerciseMode: String,
    val sentenceId: String?,
    val rating: Int,
    val stateBefore: String,
    val dueBeforeIso: String,
    val stabilityBefore: Double,
    val difficultyBefore: Double,
    val elapsedDays: Double,
    val scheduledDays: Double,
    val responseMs: Long,
    val usedHint: Boolean,
    val isCorrect: Boolean,
    val reviewedAtIso: String
)

@Entity(
    tableName = "bookmarks",
    primaryKeys = ["targetType", "targetId"]
)
data class BookmarkEntity(
    val targetType: String,
    val targetId: String,
    val note: String?,
    val createdAtIso: String
)
