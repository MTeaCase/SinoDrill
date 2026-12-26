package com.sinodrill.app.core.backup

import android.content.Context
import androidx.room.withTransaction
import com.sinodrill.app.BuildConfig
import com.sinodrill.app.widget.WidgetRefreshHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import com.sinodrill.app.core.model.BackupBookmark
import com.sinodrill.app.core.model.BackupDrillState
import com.sinodrill.app.core.model.BackupInstalledPack
import com.sinodrill.app.core.model.BackupReviewLog
import com.sinodrill.app.core.model.BackupSenseState
import com.sinodrill.app.core.model.BackupUserSettings
import com.sinodrill.app.core.model.BackupV1
import com.sinodrill.app.core.model.FsrsCardState
import com.sinodrill.app.data.db.BookmarkEntity
import com.sinodrill.app.data.db.DrillStateEntity
import com.sinodrill.app.data.db.ReviewLogEntity
import com.sinodrill.app.data.db.SenseStateEntity
import com.sinodrill.app.data.db.SinoDrillDatabase
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import com.sinodrill.app.data.prefs.UserSettingsState
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

enum class BackupImportMode {
    SMART_MERGE,
    REPLACE_ALL
}

data class ImportBackupSummary(
    val senseStatesCount: Int,
    val drillStatesCount: Int,
    val reviewLogsCount: Int,
    val bookmarksCount: Int,
    val missingPackIds: List<String>
)

@Singleton
class BackupManager private constructor(
    private val context: Context?,
    private val database: SinoDrillDatabase,
    private val preferences: UserPreferencesRepository,
    private val json: Json,
    @Suppress("UNUSED_PARAMETER") marker: Int
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        database: SinoDrillDatabase,
        preferences: UserPreferencesRepository,
        json: Json
    ) : this(context as Context?, database, preferences, json, 0)

    constructor(
        database: SinoDrillDatabase,
        preferences: UserPreferencesRepository,
        json: Json
    ) : this(null, database, preferences, json, 0)
    companion object {
        const val CANONICAL_FSRS_CONFIG_VERSION = "fsrs-6-v2-daily"
        val ACCEPTED_FSRS_VERSIONS = setOf(CANONICAL_FSRS_CONFIG_VERSION, "fsrs-6-v1", "fsrs-6-default-v1")

        fun mergeReadPassages(local: Collection<String>, remote: Collection<String>): List<String> =
            (local + remote)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .sorted()
    }

    fun decodeAndValidate(rawJson: String): BackupV1 {
        val backup = json.decodeFromString<BackupV1>(rawJson)
        require(backup.schemaVersion == 1) {
            "不支持的备份版本：${backup.schemaVersion}"
        }
        require(backup.fsrsConfigVersion in ACCEPTED_FSRS_VERSIONS) {
            "不兼容的复习计划版本：${backup.fsrsConfigVersion}"
        }
        return backup
    }

    fun encodeBackup(backup: BackupV1): String = json.encodeToString(backup)

    suspend fun exportBackup(
        fsrsConfigVersion: String = CANONICAL_FSRS_CONFIG_VERSION,
        settingsOverride: UserSettingsState? = null
    ): BackupV1 {
        val contentDao = database.contentDao()
        val stateDao = database.userStateDao()
        val settings = settingsOverride ?: preferences.getCurrentSettings()

        val senseStates = stateDao.getAllSenseStates().map { s ->
            BackupSenseState(
                senseId = s.senseId,
                state = FsrsCardState.valueOf(s.state),
                due = s.dueIso,
                stability = s.stability,
                difficulty = s.difficulty,
                elapsedDays = s.elapsedDays,
                scheduledDays = s.scheduledDays,
                learningSteps = s.learningSteps,
                reps = s.reps,
                lapses = s.lapses,
                lastReview = s.lastReviewIso,
                recentSentenceIds = json.decodeFromString<List<String>>(s.recentSentenceIdsJson)
            )
        }

        val drillStates = stateDao.getAllDrillStates().map { d ->
            BackupDrillState(
                drillId = d.drillId,
                state = FsrsCardState.valueOf(d.state),
                due = d.dueIso,
                stability = d.stability,
                difficulty = d.difficulty,
                elapsedDays = d.elapsedDays,
                scheduledDays = d.scheduledDays,
                learningSteps = d.learningSteps,
                reps = d.reps,
                lapses = d.lapses,
                lastReview = d.lastReviewIso
            )
        }

        val reviewLogs = stateDao.getAllReviewLogs().map { l ->
            BackupReviewLog(
                logId = l.logId,
                targetType = l.targetType,
                targetId = l.targetId,
                exerciseMode = l.exerciseMode,
                sentenceId = l.sentenceId,
                rating = l.rating,
                stateBefore = FsrsCardState.valueOf(l.stateBefore),
                dueBefore = l.dueBeforeIso,
                stabilityBefore = l.stabilityBefore,
                difficultyBefore = l.difficultyBefore,
                elapsedDays = l.elapsedDays,
                scheduledDays = l.scheduledDays,
                responseMs = l.responseMs,
                usedHint = l.usedHint,
                isCorrect = l.isCorrect,
                reviewedAt = l.reviewedAtIso
            )
        }

        val bookmarks = stateDao.getAllBookmarks().map { b ->
            BackupBookmark(
                targetType = b.targetType,
                targetId = b.targetId,
                note = b.note,
                createdAt = b.createdAtIso
            )
        }

        val installedPacks = contentDao.getInstalledPacks().map { p ->
            BackupInstalledPack(
                packId = p.packId,
                version = p.version,
                installedAt = p.installedAtIso
            )
        }

        return BackupV1(
            schemaVersion = 1,
            exportedAt = Instant.now().toString(),
            clientPlatform = "android",
            clientVersion = BuildConfig.VERSION_NAME,
            fsrsConfigVersion = fsrsConfigVersion,
            settings = BackupUserSettings(
                themeStyle = settings.themeStyle.wireValue,
                colorMode = settings.colorMode.wireValue,
                activeWordbookId = settings.activeWordbookId,
                ttsRate = settings.ttsRate.toDouble(),
                dailyNewLimit = settings.dailyNewLimit,
                dailyReviewLimit = settings.dailyReviewLimit,
                enableFuzz = settings.enableFuzz,
                autoPlayTts = settings.autoPlayTts,
                examGoal = settings.examGoal,
                showFsrsRatingBar = settings.showFsrsRatingBar,
                dailyMixedExamPerMode = settings.dailyMixedExamPerMode,
                mixedSessionModules = settings.mixedSessionModules.toList().sorted(),
                examScopes = settings.examScopes.ifEmpty { null },
                privacyAcceptedVersion = settings.privacyAcceptedVersion
            ),
            senseStates = senseStates,
            drillStates = drillStates,
            reviewLogs = reviewLogs,
            bookmarks = bookmarks,
            installedPacks = installedPacks,
            readPassages = settings.readPassageIds
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .sorted()
        )
    }

    suspend fun importBackup(
        rawJson: String,
        mode: BackupImportMode = BackupImportMode.SMART_MERGE,
        overwriteSettings: Boolean = (mode == BackupImportMode.REPLACE_ALL),
        applyPreferences: Boolean = true
    ): ImportBackupSummary {
        val backup = decodeAndValidate(rawJson)
        return importBackupObject(backup, mode, overwriteSettings, applyPreferences)
    }

    suspend fun importBackupObject(
        backup: BackupV1,
        mode: BackupImportMode = BackupImportMode.SMART_MERGE,
        overwriteSettings: Boolean = (mode == BackupImportMode.REPLACE_ALL),
        applyPreferences: Boolean = true
    ): ImportBackupSummary {
        require(backup.schemaVersion == 1) { "不支持的备份版本：${backup.schemaVersion}" }
        require(backup.fsrsConfigVersion in ACCEPTED_FSRS_VERSIONS) {
            "不兼容的复习计划版本：${backup.fsrsConfigVersion}"
        }

        val fallbackCreatedAt = backup.exportedAt.ifBlank { Instant.now().toString() }
        val stateDao = database.userStateDao()
        val contentDao = database.contentDao()

        val incomingSenses = backup.senseStates.map { s ->
            SenseStateEntity(
                senseId = s.senseId,
                state = s.state.name,
                dueEpochMs = parseInstantEpochMs(s.due),
                dueIso = s.due,
                stability = s.stability,
                difficulty = s.difficulty,
                elapsedDays = s.elapsedDays,
                scheduledDays = s.scheduledDays,
                learningSteps = s.learningSteps,
                reps = s.reps,
                lapses = s.lapses,
                lastReviewIso = s.lastReview,
                recentSentenceIdsJson = json.encodeToString(s.recentSentenceIds.take(10))
            )
        }

        val incomingDrills = backup.drillStates.map { d ->
            DrillStateEntity(
                drillId = d.drillId,
                state = d.state.name,
                dueEpochMs = parseInstantEpochMs(d.due),
                dueIso = d.due,
                stability = d.stability,
                difficulty = d.difficulty,
                elapsedDays = d.elapsedDays,
                scheduledDays = d.scheduledDays,
                learningSteps = d.learningSteps,
                reps = d.reps,
                lapses = d.lapses,
                lastReviewIso = d.lastReview
            )
        }

        val incomingLogs = backup.reviewLogs.map { l ->
            ReviewLogEntity(
                logId = l.logId,
                targetType = l.targetType,
                targetId = l.targetId,
                exerciseMode = l.exerciseMode,
                sentenceId = l.sentenceId,
                rating = l.rating,
                stateBefore = l.stateBefore.name,
                dueBeforeIso = l.dueBefore,
                stabilityBefore = l.stabilityBefore,
                difficultyBefore = l.difficultyBefore,
                elapsedDays = l.elapsedDays,
                scheduledDays = l.scheduledDays,
                responseMs = l.responseMs,
                usedHint = l.usedHint,
                isCorrect = l.isCorrect,
                reviewedAtIso = l.reviewedAt
            )
        }

        val incomingBookmarks = backup.bookmarks.map { b ->
            BookmarkEntity(
                targetType = b.targetType,
                targetId = b.targetId,
                note = b.note,
                createdAtIso = b.createdAt ?: fallbackCreatedAt
            )
        }

        database.withTransaction {
            if (mode == BackupImportMode.REPLACE_ALL) {
                stateDao.clearSenseStates()
                stateDao.clearDrillStates()
                stateDao.clearReviewLogs()
                stateDao.clearBookmarks()

                if (incomingSenses.isNotEmpty()) stateDao.upsertSenseStates(incomingSenses)
                if (incomingDrills.isNotEmpty()) stateDao.upsertDrillStates(incomingDrills)
                if (incomingLogs.isNotEmpty()) stateDao.upsertReviewLogs(incomingLogs)
                if (incomingBookmarks.isNotEmpty()) stateDao.upsertBookmarks(incomingBookmarks)
            } else {
                // Smart Merge
                val existingSenses = stateDao.getAllSenseStates().associateBy { it.senseId }
                val mergedSenses = incomingSenses.map { inc ->
                    val local = existingSenses[inc.senseId]
                    if (local == null) {
                        inc
                    } else {
                        val (winner, loser) = pickWinner(
                            local = local,
                            incoming = inc,
                            lastReviewOf = { it.lastReviewIso },
                            repsOf = { it.reps }
                        )
                        val winnerList = json.decodeFromString<List<String>>(winner.recentSentenceIdsJson)
                        val loserList = json.decodeFromString<List<String>>(loser.recentSentenceIdsJson)
                        val mergedRecent = (winnerList + loserList).distinct().take(10)
                        winner.copy(recentSentenceIdsJson = json.encodeToString(mergedRecent))
                    }
                }
                if (mergedSenses.isNotEmpty()) stateDao.upsertSenseStates(mergedSenses)

                val existingDrills = stateDao.getAllDrillStates().associateBy { it.drillId }
                val mergedDrills = incomingDrills.map { inc ->
                    val local = existingDrills[inc.drillId]
                    if (local == null) {
                        inc
                    } else {
                        pickWinner(
                            local = local,
                            incoming = inc,
                            lastReviewOf = { it.lastReviewIso },
                            repsOf = { it.reps }
                        ).first
                    }
                }
                if (mergedDrills.isNotEmpty()) stateDao.upsertDrillStates(mergedDrills)

                if (incomingLogs.isNotEmpty()) stateDao.upsertReviewLogs(incomingLogs)

                val existingBms = stateDao.getAllBookmarks().associateBy { "${it.targetType}:${it.targetId}" }
                val mergedBms = incomingBookmarks.mapNotNull { inc ->
                    val local = existingBms["${inc.targetType}:${inc.targetId}"]
                    if (local == null || parseInstantEpochMs(inc.createdAtIso) >= parseInstantEpochMs(local.createdAtIso)) {
                        inc
                    } else {
                        null
                    }
                }
                if (mergedBms.isNotEmpty()) stateDao.upsertBookmarks(mergedBms)
            }
        }

        if (applyPreferences) {
            if (mode == BackupImportMode.REPLACE_ALL) {
                preferences.replaceReadPassages(backup.readPassages)
            } else if (backup.readPassages.isNotEmpty()) {
                preferences.mergeReadPassages(backup.readPassages)
            }
        }

        if (overwriteSettings && applyPreferences) {
            preferences.applyBackupSettings(
                themeStyle = backup.settings.themeStyle,
                colorMode = backup.settings.colorMode,
                activeWordbookId = backup.settings.activeWordbookId,
                ttsRate = backup.settings.ttsRate,
                dailyNewLimit = backup.settings.dailyNewLimit,
                dailyReviewLimit = backup.settings.dailyReviewLimit,
                enableFuzz = backup.settings.enableFuzz,
                autoPlayTts = backup.settings.autoPlayTts,
                examGoal = backup.settings.examGoal,
                showFsrsRatingBar = backup.settings.showFsrsRatingBar,
                dailyMixedExamPerMode = backup.settings.dailyMixedExamPerMode,
                mixedSessionModules = backup.settings.mixedSessionModules,
                examScopes = backup.settings.examScopes,
                privacyAcceptedVersion = backup.settings.privacyAcceptedVersion
            )
        }

        val localPackIds = contentDao.getInstalledPacks().map { it.packId }.toHashSet()
        val missingPackIds = backup.installedPacks
            .map { it.packId }
            .filter { it !in localPackIds }

        WidgetRefreshHelper.refreshAsync(context)

        return ImportBackupSummary(
            senseStatesCount = stateDao.getAllSenseStates().size,
            drillStatesCount = stateDao.getAllDrillStates().size,
            reviewLogsCount = stateDao.getAllReviewLogs().size,
            bookmarksCount = stateDao.getAllBookmarks().size,
            missingPackIds = missingPackIds
        )
    }

    private fun <T> pickWinner(
        local: T,
        incoming: T,
        lastReviewOf: (T) -> String?,
        repsOf: (T) -> Int
    ): Pair<T, T> {
        val tLocal = lastReviewOf(local)?.let { parseInstantEpochMs(it) } ?: 0L
        val tIncoming = lastReviewOf(incoming)?.let { parseInstantEpochMs(it) } ?: 0L
        return when {
            tIncoming > tLocal -> incoming to local
            tIncoming < tLocal -> local to incoming
            repsOf(incoming) >= repsOf(local) -> incoming to local
            else -> local to incoming
        }
    }

    private fun parseInstantEpochMs(iso: String): Long =
        runCatching { Instant.parse(iso).toEpochMilli() }.getOrDefault(0L)
}
