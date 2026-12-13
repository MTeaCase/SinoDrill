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
    version = 3,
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
