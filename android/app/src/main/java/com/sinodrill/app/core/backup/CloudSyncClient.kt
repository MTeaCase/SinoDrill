package com.sinodrill.app.core.backup

import com.sinodrill.app.BuildConfig
import com.sinodrill.app.core.model.BackupV1
import com.sinodrill.app.data.pack.Sha256Util
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class SyncPushResponse(
    val ok: Boolean = true,
    val updated_at: String? = null,
    val etag: String? = null,
    val size_bytes: Long = 0L,
    val backend: String? = null
)

@Serializable
private data class CanonicalConvergenceDigest(
    val settings: com.sinodrill.app.core.model.BackupUserSettings,
    val sense_states: List<com.sinodrill.app.core.model.BackupSenseState>,
    val drill_states: List<com.sinodrill.app.core.model.BackupDrillState>,
    val review_logs: List<com.sinodrill.app.core.model.BackupReviewLog>,
    val bookmarks: List<com.sinodrill.app.core.model.BackupBookmark>,
    val read_passages: List<String> = emptyList()
)

@Serializable
private data class CanonicalStateDigest(
    val settings: com.sinodrill.app.core.model.BackupUserSettings,
    val sense_states: List<com.sinodrill.app.core.model.BackupSenseState>,
    val drill_states: List<com.sinodrill.app.core.model.BackupDrillState>,
    val review_logs: List<com.sinodrill.app.core.model.BackupReviewLog>,
    val bookmarks: List<com.sinodrill.app.core.model.BackupBookmark>,
    val installed_packs: List<com.sinodrill.app.core.model.BackupInstalledPack>,
    val read_passages: List<String> = emptyList()
)

sealed interface PullResult {
    data class NotModified(val etag: String?, val updatedAt: String?, val backend: String?) : PullResult
    data object NotFound : PullResult
    data class Merged(
        val etag: String?,
        val updatedAt: String?,
        val backend: String?,
        val remoteBackup: BackupV1,
        val summary: ImportBackupSummary
    ) : PullResult
}

data class PushResult(
    val updatedAt: String,
    val etag: String?,
    val sizeBytes: Long,
    val backend: String?
)

data class CloudSyncResult(
    val action: Action,
    val etag: String?,
    val updatedAt: String?,
    val backend: String?,
    val summary: ImportBackupSummary? = null
) {
    enum class Action {
        UP_TO_DATE,
        PULLED_ONLY,
        PUSHED_INITIAL,
        PUSHED_LOCAL_CHANGES,
        MERGED_AND_PUSHED
    }
}

class SyncConflictException(
    val serverEtag: String?,
    val serverUpdatedAt: String?,
    message: String
) : RuntimeException(message)

@Singleton
class CloudSyncClient @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val backupManager: BackupManager,
    private val preferences: UserPreferencesRepository,
    private val json: Json
) {
    companion object {
        private val SYNC_KEY_REGEX = Regex("^[A-Za-z0-9_-]{24,128}$")
        private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        const val MAX_CONFLICT_RETRIES = 2
        const val SYNC_MAX_BYTES = 2L * 1024L * 1024L

        fun isValidSyncKey(key: String): Boolean = SYNC_KEY_REGEX.matches(key.trim())

        fun generateSyncKey(length: Int = 32): String {
            val len = length.coerceIn(24, 128)
            val rng = SecureRandom()
            val bytes = ByteArray(len)
            rng.nextBytes(bytes)
            return buildString(len) {
                for (b in bytes) {
                    append(ALPHABET[b.toInt() and 63])
                }
            }
        }

        /**
         * Computes convergence hash over progress + settings ONLY, excluding device-local
         * `installed_packs` so differing pack inventories never trigger push-back ping-pong (P1-16).
         */
        fun computeProgressAndSettingsHash(backup: BackupV1, json: Json): String {
            val canonical = CanonicalConvergenceDigest(
                settings = backup.settings,
                sense_states = backup.senseStates.sortedBy { it.senseId },
                drill_states = backup.drillStates.sortedBy { it.drillId },
                review_logs = backup.reviewLogs.sortedBy { it.logId },
                bookmarks = backup.bookmarks.sortedBy { "${it.targetType}:${it.targetId}" },
                read_passages = backup.readPassages
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .sorted()
            )
            return Sha256Util.sha256Hex(json.encodeToString(canonical))
        }
    }

    private val baseUrl: String
        get() = BuildConfig.SYNC_API_BASE_URL.trimEnd('/')

    private fun computeStateHash(backup: BackupV1): String {
        val canonical = CanonicalStateDigest(
            settings = backup.settings,
            sense_states = backup.senseStates.sortedBy { it.senseId },
            drill_states = backup.drillStates.sortedBy { it.drillId },
            review_logs = backup.reviewLogs.sortedBy { it.logId },
            bookmarks = backup.bookmarks.sortedBy { "${it.targetType}:${it.targetId}" },
            installed_packs = backup.installedPacks.sortedBy { it.packId },
            read_passages = backup.readPassages
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .sorted()
        )
        return Sha256Util.sha256Hex(json.encodeToString(canonical))
    }

    suspend fun pull(syncKey: String, overwriteSettings: Boolean = false): PullResult =
        pullInternal(syncKey = syncKey, overwriteSettings = overwriteSettings, skipIfNoneMatch = false)

    private suspend fun pullInternal(
        syncKey: String,
        overwriteSettings: Boolean,
        skipIfNoneMatch: Boolean
    ): PullResult =
        withContext(Dispatchers.IO) {
            val cleanKey = syncKey.trim()
            require(isValidSyncKey(cleanKey)) {
                "跨端同步口令格式无效：需为 24–128 位字母、数字、下划线或连字符"
            }
            val prefs = preferences.getCurrentSettings()
            val reqBuilder = Request.Builder()
                .url("$baseUrl/api/sync/pull")
                .header("X-Sync-Key", cleanKey)
                .get()
            if (!skipIfNoneMatch && !prefs.syncEtag.isNullOrBlank()) {
                reqBuilder.header("If-None-Match", prefs.syncEtag)
            }

            okHttpClient.newCall(reqBuilder.build()).execute().use { res ->
                when (res.code) {
                    304 -> {
                        val nextEtag = res.header("ETag") ?: prefs.syncEtag
                        val nextUpdated = res.header("X-Sync-Updated-At") ?: prefs.syncUpdatedAt
                        val backend = res.header("X-Sync-Backend")
                        preferences.saveSyncRemoteMeta(
                            etag = nextEtag,
                            updatedAt = nextUpdated,
                            updateEtag = true,
                            updateUpdatedAt = true
                        )
                        PullResult.NotModified(nextEtag, nextUpdated, backend)
                    }
                    404 -> PullResult.NotFound
                    in 200..299 -> {
                        val bodyStr = res.body?.string() ?: error("空响应体")
                        val remoteBackup = backupManager.decodeAndValidate(bodyStr)
                        val summary = backupManager.importBackupObject(
                            backup = remoteBackup,
                            mode = BackupImportMode.SMART_MERGE,
                            overwriteSettings = overwriteSettings,
                            applyPreferences = true
                        )
                        val nextEtag = res.header("ETag")
                        val nextUpdated = res.header("X-Sync-Updated-At") ?: remoteBackup.exportedAt
                        val backend = res.header("X-Sync-Backend")
                        preferences.saveSyncRemoteMeta(
                            etag = nextEtag,
                            updatedAt = nextUpdated,
                            updateEtag = true,
                            updateUpdatedAt = true
                        )
                        PullResult.Merged(nextEtag, nextUpdated, backend, remoteBackup, summary)
                    }
                    else -> error("云端拉取失败 (${res.code})")
                }
            }
        }

    suspend fun push(
        syncKey: String,
        expectedEtag: String? = null,
        expectAbsent: Boolean = false,
        forceOverwrite: Boolean = false
    ): PushResult = withContext(Dispatchers.IO) {
        val cleanKey = syncKey.trim()
        require(isValidSyncKey(cleanKey)) {
            "跨端同步口令格式无效：需为 24–128 位字母、数字、下划线或连字符"
        }
        val payload = backupManager.exportBackup()
        val bodyJson = backupManager.encodeBackup(payload)
        val bodyBytes = bodyJson.toByteArray(Charsets.UTF_8)
        if (bodyBytes.size.toLong() > SYNC_MAX_BYTES) {
            error("备份体积超过云端 2 MB 上限，请先导出本地备份文件")
        }

        val reqBuilder = Request.Builder()
            .url("$baseUrl/api/sync/push")
            .header("X-Sync-Key", cleanKey)
        if (!forceOverwrite) {
            when {
                expectAbsent -> reqBuilder.header("If-None-Match", "*")
                !expectedEtag.isNullOrBlank() -> reqBuilder.header("If-Match", expectedEtag)
                else -> {
                    val savedEtag = preferences.getCurrentSettings().syncEtag
                    if (!savedEtag.isNullOrBlank()) {
                        reqBuilder.header("If-Match", savedEtag)
                    } else {
                        reqBuilder.header("If-None-Match", "*")
                    }
                }
            }
        }
        val req = reqBuilder
            .post(bodyBytes.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        okHttpClient.newCall(req).execute().use { res ->
            if (res.code == 412) {
                throw SyncConflictException(
                    serverEtag = res.header("ETag"),
                    serverUpdatedAt = res.header("X-Sync-Updated-At"),
                    message = "云端进度已被其他设备更新，请重新拉取合并后重试"
                )
            }
            if (res.code == 413) {
                error("备份体积超过云端 2 MB 上限，请先导出本地备份文件")
            }
            if (!res.isSuccessful) {
                error("云端推送失败 (${res.code})")
            }
            val raw = res.body?.string().orEmpty()
            val parsed = runCatching { json.decodeFromString<SyncPushResponse>(raw) }.getOrNull()
            val etag = parsed?.etag ?: res.header("ETag")
            val updatedAt = parsed?.updated_at ?: res.header("X-Sync-Updated-At") ?: payload.exportedAt
            val backend = parsed?.backend ?: res.header("X-Sync-Backend")
            val stateHash = computeStateHash(payload)
            preferences.saveSyncRemoteMeta(
                etag = etag,
                updatedAt = updatedAt,
                contentHash = stateHash,
                updateEtag = true,
                updateUpdatedAt = true,
                updateContentHash = true
            )
            PushResult(
                updatedAt = updatedAt,
                etag = etag,
                sizeBytes = parsed?.size_bytes ?: bodyBytes.size.toLong(),
                backend = backend
            )
        }
    }

    suspend fun sync(syncKey: String, overwriteSettings: Boolean = false): CloudSyncResult {
        var skipIfNoneMatch = false
        for (attempt in 0..MAX_CONFLICT_RETRIES) {
            try {
                return when (val pullRes = pullInternal(syncKey, overwriteSettings, skipIfNoneMatch)) {
                    is PullResult.NotFound -> {
                        val pushRes = push(
                            syncKey = syncKey,
                            expectedEtag = null,
                            expectAbsent = true
                        )
                        CloudSyncResult(
                            action = CloudSyncResult.Action.PUSHED_INITIAL,
                            etag = pushRes.etag,
                            updatedAt = pushRes.updatedAt,
                            backend = pushRes.backend
                        )
                    }
                    is PullResult.NotModified -> {
                        val localBackup = backupManager.exportBackup()
                        val localHash = computeStateHash(localBackup)
                        val storedHash = preferences.getCurrentSettings().syncContentHash
                        if (storedHash != null && storedHash == localHash) {
                            CloudSyncResult(
                                action = CloudSyncResult.Action.UP_TO_DATE,
                                etag = pullRes.etag,
                                updatedAt = pullRes.updatedAt,
                                backend = pullRes.backend
                            )
                        } else {
                            val pushRes = push(
                                syncKey = syncKey,
                                expectedEtag = pullRes.etag,
                                expectAbsent = pullRes.etag.isNullOrBlank()
                            )
                            CloudSyncResult(
                                action = CloudSyncResult.Action.PUSHED_LOCAL_CHANGES,
                                etag = pushRes.etag,
                                updatedAt = pushRes.updatedAt,
                                backend = pushRes.backend
                            )
                        }
                    }
                    is PullResult.Merged -> {
                        val mergedLocal = backupManager.exportBackup()
                        val mergedConvergenceHash = computeProgressAndSettingsHash(mergedLocal, json)
                        val remoteConvergenceHash = computeProgressAndSettingsHash(pullRes.remoteBackup, json)
                        if (mergedConvergenceHash == remoteConvergenceHash) {
                            preferences.saveSyncRemoteMeta(
                                contentHash = computeStateHash(mergedLocal),
                                updateContentHash = true
                            )
                            CloudSyncResult(
                                action = CloudSyncResult.Action.PULLED_ONLY,
                                etag = pullRes.etag,
                                updatedAt = pullRes.updatedAt,
                                backend = pullRes.backend,
                                summary = pullRes.summary
                            )
                        } else {
                            val pushRes = push(
                                syncKey = syncKey,
                                expectedEtag = pullRes.etag,
                                expectAbsent = pullRes.etag.isNullOrBlank()
                            )
                            CloudSyncResult(
                                action = CloudSyncResult.Action.MERGED_AND_PUSHED,
                                etag = pushRes.etag,
                                updatedAt = pushRes.updatedAt,
                                backend = pushRes.backend,
                                summary = pullRes.summary
                            )
                        }
                    }
                }
            } catch (_: SyncConflictException) {
                if (attempt >= MAX_CONFLICT_RETRIES) {
                    error("云端进度并发冲突，已保留本机数据，请稍后重试同步")
                }
                // Re-pull fresh remote snapshot without If-None-Match so we actually fetch the concurrent update
                skipIfNoneMatch = true
            }
        }
        error("云端进度并发冲突，已保留本机数据，请稍后重试同步")
    }
}
