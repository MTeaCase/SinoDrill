package com.sinodrill.app.data.pack

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.sinodrill.app.core.model.RegistryPackItem
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException

data class PackDownloadStatus(
    val isRunning: Boolean = false,
    val completedShards: Int = 0,
    val totalShards: Int = 0,
    val error: String? = null
)

@HiltWorker
class PackDownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val packRepository: PackRepository,
    private val json: Json
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val rawItem = inputData.getString(KEY_REGISTRY_ITEM_JSON)
            ?: return Result.failure(workDataOf(KEY_ERROR to "缺少分册包元数据"))
        val useLocalDev = inputData.getBoolean(KEY_USE_LOCAL_DEV_ASSETS, false)

        return try {
            val item = json.decodeFromString<RegistryPackItem>(rawItem)
            val onProgress: (PackInstallProgress) -> Unit = { p ->
                setProgressAsync(
                    workDataOf(
                        KEY_PACK_ID to p.packId,
                        KEY_PHASE to p.phase,
                        KEY_COMPLETED to p.completedShards,
                        KEY_TOTAL to p.totalShards,
                        KEY_CURRENT_FILE to (p.currentFile ?: "")
                    )
                )
            }

            if (useLocalDev && packRepository.hasLocalDevPackAsset(item.packId)) {
                packRepository.installPackFromAssets(item, verifySha256 = true, onProgress = onProgress)
            } else {
                packRepository.installPackFromRemote(item, onProgress = onProgress)
            }
            Result.success(workDataOf(KEY_PACK_ID to item.packId))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(workDataOf(KEY_ERROR to toFriendlyErrorMessage(t)))
        }
    }

    companion object {
        const val KEY_REGISTRY_ITEM_JSON = "registry_item_json"
        const val KEY_USE_LOCAL_DEV_ASSETS = "use_local_dev_assets"
        const val KEY_PACK_ID = "pack_id"
        const val KEY_PHASE = "phase"
        const val KEY_COMPLETED = "completed"
        const val KEY_TOTAL = "total"
        const val KEY_CURRENT_FILE = "current_file"
        const val KEY_ERROR = "error"
        private const val TAG_GROUP = "pack_download"
        private const val TAG_PACK_PREFIX = "pack_id:"

        fun uniqueWorkName(packId: String): String = "pack_download_$packId"

        fun enqueue(
            workManager: WorkManager,
            item: RegistryPackItem,
            useLocalDevAssets: Boolean,
            json: Json
        ) {
            val data: Data = workDataOf(
                KEY_REGISTRY_ITEM_JSON to json.encodeToString(item),
                KEY_USE_LOCAL_DEV_ASSETS to useLocalDevAssets
            )
            val request = OneTimeWorkRequestBuilder<PackDownloadWorker>()
                .setInputData(data)
                .addTag(TAG_GROUP)
                .addTag("$TAG_PACK_PREFIX${item.packId}")
                .build()
            workManager.enqueueUniqueWork(
                uniqueWorkName(item.packId),
                ExistingWorkPolicy.REPLACE,
                request
            )
        }

        fun observePackWork(workManager: WorkManager, packId: String): Flow<List<WorkInfo>> {
            return workManager.getWorkInfosForUniqueWorkFlow(uniqueWorkName(packId))
        }

        fun toFriendlyErrorMessage(t: Throwable): String {
            return when (t) {
                is SecurityException -> "数据包完整性校验未通过，请重新下载"
                is IOException -> "网络连接中断或存储空间不足，请稍后重试"
                else -> {
                    val msg = t.message.orEmpty()
                    if (msg.any { it.code in 0x4E00..0x9FFF } && !msg.contains("SHA-256") && !msg.contains("HTTP")) {
                        msg
                    } else {
                        "分册包下载或安装失败，请检查网络后重试"
                    }
                }
            }
        }

        internal data class PackWorkSnapshot(
            val packId: String,
            val state: WorkInfo.State,
            val completedShards: Int = 0,
            val totalShards: Int = 0,
            val error: String? = null
        )

        private fun statePriority(state: WorkInfo.State): Int = when (state) {
            WorkInfo.State.RUNNING -> 4
            WorkInfo.State.ENQUEUED -> 3
            WorkInfo.State.SUCCEEDED -> 2
            WorkInfo.State.FAILED -> 1
            WorkInfo.State.BLOCKED, WorkInfo.State.CANCELLED -> 0
        }

        internal fun mergeWorkSnapshotsByPack(snapshots: List<PackWorkSnapshot>): Map<String, PackDownloadStatus> {
            val best = LinkedHashMap<String, Pair<Int, PackDownloadStatus>>()
            for (snap in snapshots) {
                val priority = statePriority(snap.state)
                val status = when (snap.state) {
                    WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING -> PackDownloadStatus(
                        isRunning = true,
                        completedShards = snap.completedShards,
                        totalShards = snap.totalShards
                    )
                    WorkInfo.State.FAILED -> PackDownloadStatus(
                        isRunning = false,
                        error = snap.error ?: "下载失败，请检查网络或稍后重试"
                    )
                    else -> PackDownloadStatus(isRunning = false)
                }
                val prev = best[snap.packId]
                if (prev == null || priority > prev.first ||
                    (priority == prev.first && status.completedShards >= prev.second.completedShards)
                ) {
                    best[snap.packId] = priority to status
                }
            }
            return best.mapValues { it.value.second }
        }

        fun mergeWorkInfosByPack(infos: List<WorkInfo>): Map<String, PackDownloadStatus> {
            val snapshots = infos.mapNotNull { info ->
                val packId = info.tags
                    .firstOrNull { it.startsWith(TAG_PACK_PREFIX) }
                    ?.removePrefix(TAG_PACK_PREFIX)
                    ?: info.progress.getString(KEY_PACK_ID)
                    ?: info.outputData.getString(KEY_PACK_ID)
                    ?: return@mapNotNull null
                PackWorkSnapshot(
                    packId = packId,
                    state = info.state,
                    completedShards = info.progress.getInt(KEY_COMPLETED, 0),
                    totalShards = info.progress.getInt(KEY_TOTAL, 0),
                    error = info.outputData.getString(KEY_ERROR)
                )
            }
            return mergeWorkSnapshotsByPack(snapshots)
        }

        fun observeAllPackStatuses(workManager: WorkManager): Flow<Map<String, PackDownloadStatus>> {
            return workManager.getWorkInfosByTagFlow(TAG_GROUP).map { infos ->
                mergeWorkInfosByPack(infos)
            }
        }
    }
}
