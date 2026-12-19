package com.sinodrill.app.di

import android.content.Context
import androidx.room.Room
import androidx.work.WorkManager
import com.sinodrill.app.core.fsrs.FsrsConfigLoader
import com.sinodrill.app.core.fsrs.FsrsEngine
import com.sinodrill.app.core.model.FsrsConfig
import com.sinodrill.app.data.db.ContentDao
import com.sinodrill.app.data.db.SinoDrillDatabase
import com.sinodrill.app.data.db.UserStateDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): SinoDrillDatabase {
        return Room.databaseBuilder(
            context,
            SinoDrillDatabase::class.java,
            "sinodrill.db"
        )
            .addMigrations(
                SinoDrillDatabase.MIGRATION_1_2,
                SinoDrillDatabase.MIGRATION_2_3,
                SinoDrillDatabase.MIGRATION_3_4
            )
            .addCallback(SinoDrillDatabase.FTS_CALLBACK)
            .build()
    }

    @Provides
    fun provideContentDao(db: SinoDrillDatabase): ContentDao = db.contentDao()

    @Provides
    fun provideUserStateDao(db: SinoDrillDatabase): UserStateDao = db.userStateDao()

    @Provides
    @Singleton
    fun provideFsrsConfig(@ApplicationContext context: Context): FsrsConfig {
        return FsrsConfigLoader.loadFromAssets(context)
    }

    @Provides
    @Singleton
    fun provideFsrsEngine(config: FsrsConfig): FsrsEngine = FsrsEngine(config)

    @Provides
    @Singleton
    fun provideWorkManager(@ApplicationContext context: Context): WorkManager {
        return WorkManager.getInstance(context)
    }
}
