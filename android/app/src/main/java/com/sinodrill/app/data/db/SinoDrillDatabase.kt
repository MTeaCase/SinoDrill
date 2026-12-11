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
    version = 2,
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
