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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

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
        } catch (t: Throwable) {
            Result.failure(workDataOf(KEY_ERROR to (t.message ?: "分册包安装失败")))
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

        fun observeAllPackStatuses(workManager: WorkManager): Flow<Map<String, PackDownloadStatus>> {
            return workManager.getWorkInfosByTagFlow(TAG_GROUP).map { infos ->
                val result = LinkedHashMap<String, PackDownloadStatus>()
                for (info in infos) {
                    val packId = info.tags
                        .firstOrNull { it.startsWith(TAG_PACK_PREFIX) }
                        ?.removePrefix(TAG_PACK_PREFIX)
                        ?: info.progress.getString(KEY_PACK_ID)
                        ?: info.outputData.getString(KEY_PACK_ID)
                        ?: continue
                    val status = when (info.state) {
                        WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING -> PackDownloadStatus(
                            isRunning = true,
                            completedShards = info.progress.getInt(KEY_COMPLETED, 0),
                            totalShards = info.progress.getInt(KEY_TOTAL, 0)
                        )
                        WorkInfo.State.FAILED -> PackDownloadStatus(
                            isRunning = false,
                            error = info.outputData.getString(KEY_ERROR) ?: "下载失败，请检查网络或稍后重试"
                        )
                        else -> PackDownloadStatus(isRunning = false)
                    }
                    result[packId] = status
                }
                result
            }
        }
    }
}
