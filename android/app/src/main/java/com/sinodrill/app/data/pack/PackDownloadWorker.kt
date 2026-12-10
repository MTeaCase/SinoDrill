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
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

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
                .addTag("pack_download")
                .build()
            workManager.enqueueUniqueWork(
                uniqueWorkName(item.packId),
                ExistingWorkPolicy.KEEP,
                request
            )
        }

        fun observePackWork(workManager: WorkManager, packId: String): Flow<List<WorkInfo>> {
            return workManager.getWorkInfosForUniqueWorkFlow(uniqueWorkName(packId))
        }
    }
}
