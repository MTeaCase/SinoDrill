package com.sinodrill.app.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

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
        SenseStateEntity::class,
        DrillStateEntity::class,
        ReviewLogEntity::class,
        BookmarkEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class SinoDrillDatabase : RoomDatabase() {
    abstract fun contentDao(): ContentDao
    abstract fun userStateDao(): UserStateDao
}
