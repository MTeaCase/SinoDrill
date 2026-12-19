package com.sinodrill.app.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        WordbookEntity::class,
        EntryEntity::class,
        SenseEntity::class,
        SentenceEntity::class,
        GrammarDrillEntity::class,
        PunctuationDrillEntity::class,
        DictationDrillEntity::class,
        TranslationDrillEntity::class,
        CultureDrillEntity::class,
        PassageEntity::class,
        SealGlyphEntity::class,
        InstalledPackEntity::class,
        InstalledShardEntity::class,
        LexiconIndexEntity::class,
        SenseStateEntity::class,
        DrillStateEntity::class,
        ReviewLogEntity::class,
        BookmarkEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class SinoDrillDatabase : RoomDatabase() {
    abstract fun contentDao(): ContentDao
    abstract fun userStateDao(): UserStateDao

    companion object {
        const val FTS_CREATE_SQL =
            "CREATE VIRTUAL TABLE IF NOT EXISTS lexicon_fts USING fts4(entryId, searchText, tokenize=unicode61)"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `lexicon_index` (
                        `entryId` TEXT NOT NULL,
                        `packId` TEXT NOT NULL,
                        `char` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `sourceTier` INTEGER NOT NULL,
                        `hasTextbookAlign` INTEGER NOT NULL,
                        `tradForms` TEXT NOT NULL,
                        `primaryTradForm` TEXT NOT NULL,
                        `primarySealKey` TEXT,
                        `pinyinsDisplay` TEXT NOT NULL,
                        `pinyinNorm` TEXT NOT NULL,
                        `radical` TEXT NOT NULL,
                        `previewGloss` TEXT NOT NULL,
                        `senseCount` INTEGER NOT NULL,
                        `searchTokens` TEXT NOT NULL,
                        PRIMARY KEY(`entryId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lexicon_index_char` ON `lexicon_index` (`char`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lexicon_index_packId` ON `lexicon_index` (`packId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lexicon_index_sourceTier_char` ON `lexicon_index` (`sourceTier`, `char`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lexicon_index_category` ON `lexicon_index` (`category`)")
                db.execSQL(FTS_CREATE_SQL)
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `punctuation_drills` (
                        `drillId` TEXT NOT NULL,
                        `packId` TEXT NOT NULL,
                        `rawText` TEXT NOT NULL,
                        `punctuatedText` TEXT NOT NULL,
                        `breakIndicesJson` TEXT NOT NULL,
                        `acceptableExtraBreaksJson` TEXT NOT NULL,
                        `candidateSlotsJson` TEXT NOT NULL,
                        `clueSpansJson` TEXT NOT NULL,
                        `translation` TEXT NOT NULL,
                        `sourceWork` TEXT NOT NULL,
                        `sourceAuthor` TEXT,
                        `sourceDynasty` TEXT,
                        `textbookVolume` TEXT,
                        `isTextbook` INTEGER NOT NULL,
                        `stageTagsJson` TEXT NOT NULL,
                        `difficulty` INTEGER NOT NULL,
                        `contextPinyinJson` TEXT NOT NULL,
                        `ttsText` TEXT NOT NULL,
                        `audioKey` TEXT NOT NULL,
                        `verified` INTEGER NOT NULL,
                        PRIMARY KEY(`drillId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_punctuation_drills_packId` ON `punctuation_drills` (`packId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_punctuation_drills_difficulty` ON `punctuation_drills` (`difficulty`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `dictation_drills` (
                        `drillId` TEXT NOT NULL,
                        `packId` TEXT NOT NULL,
                        `genre` TEXT NOT NULL,
                        `scenarioPrompt` TEXT NOT NULL,
                        `quoteText` TEXT NOT NULL,
                        `errorProneBlanksJson` TEXT NOT NULL,
                        `translation` TEXT NOT NULL,
                        `sourceWork` TEXT NOT NULL,
                        `sourceAuthor` TEXT,
                        `sourceDynasty` TEXT,
                        `textbookVolume` TEXT,
                        `isTextbook` INTEGER NOT NULL,
                        `stageTagsJson` TEXT NOT NULL,
                        `difficulty` INTEGER NOT NULL,
                        `contextPinyinJson` TEXT NOT NULL,
                        `ttsText` TEXT NOT NULL,
                        `audioKey` TEXT NOT NULL,
                        `verified` INTEGER NOT NULL,
                        PRIMARY KEY(`drillId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dictation_drills_packId` ON `dictation_drills` (`packId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dictation_drills_genre` ON `dictation_drills` (`genre`)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `translation_drills` (
                        `drillId` TEXT NOT NULL,
                        `packId` TEXT NOT NULL,
                        `sourceText` TEXT NOT NULL,
                        `referenceTranslation` TEXT NOT NULL,
                        `scoringPointsJson` TEXT NOT NULL,
                        `sourceWork` TEXT NOT NULL,
                        `sourceAuthor` TEXT,
                        `sourceDynasty` TEXT,
                        `textbookVolume` TEXT,
                        `isTextbook` INTEGER NOT NULL,
                        `stageTagsJson` TEXT NOT NULL,
                        `difficulty` INTEGER NOT NULL,
                        `contextPinyinJson` TEXT NOT NULL,
                        `ttsText` TEXT NOT NULL,
                        `audioKey` TEXT NOT NULL,
                        `verified` INTEGER NOT NULL,
                        PRIMARY KEY(`drillId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_translation_drills_packId` ON `translation_drills` (`packId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_translation_drills_difficulty` ON `translation_drills` (`difficulty`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `culture_drills` (
                        `drillId` TEXT NOT NULL,
                        `packId` TEXT NOT NULL,
                        `subtype` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `term` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `prompt` TEXT NOT NULL,
                        `contextSentence` TEXT,
                        `highlightSpanJson` TEXT,
                        `optionsJson` TEXT NOT NULL,
                        `explanation` TEXT NOT NULL,
                        `mnemonicTip` TEXT NOT NULL,
                        `sourceWork` TEXT NOT NULL,
                        `sourceAuthor` TEXT,
                        `sourceDynasty` TEXT,
                        `textbookVolume` TEXT,
                        `isTextbook` INTEGER NOT NULL,
                        `stageTagsJson` TEXT NOT NULL,
                        `difficulty` INTEGER NOT NULL,
                        `contextPinyinJson` TEXT NOT NULL,
                        `ttsText` TEXT NOT NULL,
                        `audioKey` TEXT NOT NULL,
                        `verified` INTEGER NOT NULL,
                        PRIMARY KEY(`drillId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_culture_drills_packId` ON `culture_drills` (`packId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_culture_drills_category` ON `culture_drills` (`category`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_culture_drills_subtype` ON `culture_drills` (`subtype`)")
            }
        }

        val FTS_CALLBACK = object : Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                db.execSQL(FTS_CREATE_SQL)
            }

            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                db.execSQL(FTS_CREATE_SQL)
            }
        }
    }
}
