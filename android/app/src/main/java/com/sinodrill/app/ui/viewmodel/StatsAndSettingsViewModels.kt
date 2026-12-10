package com.sinodrill.app.ui.viewmodel

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.sinodrill.app.core.backup.BackupImportMode
import com.sinodrill.app.core.backup.BackupManager
import com.sinodrill.app.core.backup.CloudSyncClient
import com.sinodrill.app.core.backup.CloudSyncResult
import com.sinodrill.app.core.backup.PullResult
import com.sinodrill.app.core.fsrs.FsrsEngine
import com.sinodrill.app.core.model.ColorMode
import com.sinodrill.app.core.model.FsrsCardState
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.data.db.BookmarkEntity
import com.sinodrill.app.data.pack.PackDownloadWorker
import com.sinodrill.app.data.pack.PackRepository
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import com.sinodrill.app.data.prefs.UserSettingsState
import com.sinodrill.app.data.study.StudyRepository
import com.sinodrill.app.data.update.AppUpdateChecker
import com.sinodrill.app.data.update.UpdateCheckResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import javax.inject.Inject

data class DayCount(val label: String, val count: Int)

data class BookmarkDisplayItem(
    val entity: BookmarkEntity,
    val title: String
)

data class StatsUiState(
    val masteredSenses: Int = 0,
    val totalSenses: Int = 0,
    val masteredDrills: Int = 0,
    val accuracyPercent: Int = 0,
    val totalReviews: Int = 0,
    val sevenDayCounts: List<DayCount> = emptyList(),
    val bookmarks: List<BookmarkDisplayItem> = emptyList()
)

@HiltViewModel
class StatsViewModel @Inject constructor(
    studyRepository: StudyRepository,
    fsrsEngine: FsrsEngine
) : ViewModel() {

    val uiState: StateFlow<StatsUiState> = combine(
        studyRepository.observeSenseStates(),
        studyRepository.observeDrillStates(),
        studyRepository.observeReviewLogs(),
        studyRepository.observeBookmarks(),
        studyRepository.observeEntries(),
        studyRepository.observeSensesCount()
    ) { arr ->
        @Suppress("UNCHECKED_CAST")
        val senseStates = arr[0] as List<com.sinodrill.app.data.db.SenseStateEntity>
        @Suppress("UNCHECKED_CAST")
        val drillStates = arr[1] as List<com.sinodrill.app.data.db.DrillStateEntity>
        @Suppress("UNCHECKED_CAST")
        val logs = arr[2] as List<com.sinodrill.app.data.db.ReviewLogEntity>
        @Suppress("UNCHECKED_CAST")
        val bookmarks = arr[3] as List<BookmarkEntity>
        @Suppress("UNCHECKED_CAST")
        val entries = arr[4] as List<com.sinodrill.app.core.model.Entry>
        val totalSenses = arr[5] as Int

        val entryMap = entries.associateBy { it.entryId }
        val masteredSenses = senseStates.count {
            fsrsEngine.isMastered(FsrsCardState.valueOf(it.state), it.stability)
        }
        val masteredDrills = drillStates.count {
            fsrsEngine.isMastered(FsrsCardState.valueOf(it.state), it.stability)
        }
        val correct = logs.count { it.isCorrect }
        val accuracy = if (logs.isNotEmpty()) ((correct * 100.0) / logs.size).toInt() else 0

        val now = Instant.now().atZone(ZoneOffset.UTC).toLocalDate()
        val fmt = DateTimeFormatter.ofPattern("M/d")
        val isoFmt = DateTimeFormatter.ISO_LOCAL_DATE
        val days = (6 downTo 0).map { offset ->
            val d = now.minusDays(offset.toLong())
            val prefix = d.format(isoFmt)
            val cnt = logs.count { it.reviewedAtIso.startsWith(prefix) }
            DayCount(d.format(fmt), cnt)
        }

        val bmItems = bookmarks.map { bm ->
            val title = if (bm.targetType == "entry") {
                entryMap[bm.targetId]?.let { "词条「${it.char}」" } ?: bm.targetId
            } else {
                "${bm.targetType}: ${bm.targetId}"
            }
            BookmarkDisplayItem(bm, title)
        }

        StatsUiState(
            masteredSenses = masteredSenses,
            totalSenses = totalSenses,
            masteredDrills = masteredDrills,
            accuracyPercent = accuracy,
            totalReviews = logs.size,
            sevenDayCounts = days,
            bookmarks = bmItems
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StatsUiState())
}

data class SettingsUiState(
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val missingPackIds: List<String> = emptyList(),
    val syncBusy: Boolean = false,
    val syncStatus: String? = null,
    val syncError: String? = null,
    val updateStatus: String? = null,
    val availableUpdate: UpdateCheckResult.UpdateAvailable? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferences: UserPreferencesRepository,
    private val backupManager: BackupManager,
    private val cloudSyncClient: CloudSyncClient,
    private val packRepository: PackRepository,
    private val workManager: WorkManager,
    private val appUpdateChecker: AppUpdateChecker,
    private val json: Json
) : ViewModel() {

    val settings: StateFlow<UserSettingsState> = preferences.settingsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        UserSettingsState()
    )

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    fun setThemeStyle(style: ThemeStyle) {
        viewModelScope.launch { preferences.setThemeStyle(style) }
    }

    fun setColorMode(mode: ColorMode) {
        viewModelScope.launch { preferences.setColorMode(mode) }
    }

    fun setDailyNewLimit(limit: Int) {
        viewModelScope.launch { preferences.setDailyNewLimit(limit) }
    }

    fun setDailyReviewLimit(limit: Int) {
        viewModelScope.launch { preferences.setDailyReviewLimit(limit) }
    }

    fun setTtsRate(rate: Float) {
        viewModelScope.launch { preferences.setTtsRate(rate) }
    }

    fun setEnableFuzz(enabled: Boolean) {
        viewModelScope.launch { preferences.setEnableFuzz(enabled) }
    }

    fun setAutoPlayTts(enabled: Boolean) {
        viewModelScope.launch { preferences.setAutoPlayTts(enabled) }
    }

    fun saveSyncKey(key: String) {
        viewModelScope.launch { preferences.saveSyncKey(key) }
    }

    fun generateSyncKey() {
        val key = CloudSyncClient.generateSyncKey(32)
        viewModelScope.launch {
            preferences.saveSyncKey(key)
            _uiState.value = _uiState.value.copy(
                syncError = null,
                syncStatus = "已生成 32 位高熵同步口令（可在 Web / Android 两端通用）"
            )
        }
    }

    suspend fun buildExportBackupJson(): String {
        val backup = backupManager.exportBackup()
        return backupManager.encodeBackup(backup)
    }

    fun markExportSuccess() {
        _uiState.value = _uiState.value.copy(
            errorMessage = null,
            statusMessage = "已导出跨端兼容备份文件（sinodrill-backup-v1.json）"
        )
    }

    fun importBackupJson(
        rawJson: String,
        mode: BackupImportMode,
        overwriteSettings: Boolean
    ) {
        viewModelScope.launch {
            runCatching {
                backupManager.importBackup(rawJson, mode, overwriteSettings)
            }.onSuccess { summary ->
                val modeLabel = if (mode == BackupImportMode.SMART_MERGE) "智能合并" else "完全覆盖"
                _uiState.value = _uiState.value.copy(
                    errorMessage = null,
                    missingPackIds = summary.missingPackIds,
                    statusMessage = "导入成功（$modeLabel）：义项 ${summary.senseStatesCount} 条，语法题 ${summary.drillStatesCount} 条，日志 ${summary.reviewLogsCount} 条"
                )
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    errorMessage = err.message ?: "导入失败"
                )
            }
        }
    }

    fun downloadMissingPacks() {
        viewModelScope.launch {
            val reg = packRepository.fetchRemoteOrBundledRegistry()
            for (packId in _uiState.value.missingPackIds) {
                val item = reg.packs.firstOrNull { it.packId == packId } ?: continue
                PackDownloadWorker.enqueue(workManager, item, false, json)
            }
            _uiState.value = _uiState.value.copy(
                missingPackIds = emptyList(),
                statusMessage = "已提交缺失教材分册下载任务，下载后原有进度将自动激活"
            )
        }
    }

    fun syncBidirectional(overwriteSettings: Boolean) {
        val key = settings.value.syncKey
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(syncBusy = true, syncError = null, syncStatus = null)
            runCatching {
                cloudSyncClient.sync(key, overwriteSettings)
            }.onSuccess { res ->
                val msg = when (res.action) {
                    CloudSyncResult.Action.UP_TO_DATE -> "云端与本地已是最新一致状态（304）"
                    CloudSyncResult.Action.PULLED_ONLY -> "已从云端拉取并合并最新学习进度"
                    CloudSyncResult.Action.PUSHED_INITIAL -> "已将本机进度首次上传至云端"
                    CloudSyncResult.Action.PUSHED_LOCAL_CHANGES -> "已将本机新增进度推送至云端"
                    CloudSyncResult.Action.MERGED_AND_PUSHED -> "已完成双向合并并回传云端"
                }
                _uiState.value = _uiState.value.copy(
                    syncBusy = false,
                    syncStatus = msg,
                    missingPackIds = res.summary?.missingPackIds ?: _uiState.value.missingPackIds
                )
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    syncBusy = false,
                    syncError = err.message ?: "云端同步失败"
                )
            }
        }
    }

    fun pullOnly(overwriteSettings: Boolean) {
        val key = settings.value.syncKey
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(syncBusy = true, syncError = null, syncStatus = null)
            runCatching {
                cloudSyncClient.pull(key, overwriteSettings)
            }.onSuccess { res ->
                val msg = when (res) {
                    is PullResult.NotModified -> "云端数据未发生变化（304 Not Modified）"
                    is PullResult.NotFound -> "该同步口令在云端暂无备份记录"
                    is PullResult.Merged -> "拉取合并成功：义项 ${res.summary.senseStatesCount} 条"
                }
                _uiState.value = _uiState.value.copy(
                    syncBusy = false,
                    syncStatus = msg,
                    missingPackIds = (res as? PullResult.Merged)?.summary?.missingPackIds
                        ?: _uiState.value.missingPackIds
                )
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    syncBusy = false,
                    syncError = err.message ?: "云端拉取失败"
                )
            }
        }
    }

    fun pushOnly() {
        val key = settings.value.syncKey
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(syncBusy = true, syncError = null, syncStatus = null)
            runCatching {
                cloudSyncClient.push(key)
            }.onSuccess { res ->
                _uiState.value = _uiState.value.copy(
                    syncBusy = false,
                    syncStatus = "已上传本地进度至云端（${maxOf(1L, res.sizeBytes / 1024L)} KB）"
                )
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    syncBusy = false,
                    syncError = err.message ?: "云端上传失败"
                )
            }
        }
    }

    fun checkForUpdates() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(updateStatus = "正在检查版本更新…")
            runCatching {
                appUpdateChecker.checkForUpdates()
            }.onSuccess { res ->
                when (res) {
                    is UpdateCheckResult.UpToDate -> _uiState.value = _uiState.value.copy(
                        updateStatus = "当前已是最新版本",
                        availableUpdate = null
                    )
                    is UpdateCheckResult.UpdateAvailable -> _uiState.value = _uiState.value.copy(
                        updateStatus = "发现新版本 v${res.manifest.latestVersionName}",
                        availableUpdate = res
                    )
                }
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    updateStatus = "检查更新失败：${err.message}"
                )
            }
        }
    }

    fun downloadAndLaunchInstaller(onLaunchIntent: (Intent) -> Unit) {
        val update = _uiState.value.availableUpdate ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(updateStatus = "正在下载并校验 APK SHA-256…")
            runCatching {
                val apkFile = appUpdateChecker.downloadAndVerifyApk(update.manifest)
                appUpdateChecker.buildInstallOrPermissionIntent(apkFile)
            }.onSuccess { intent ->
                _uiState.value = _uiState.value.copy(updateStatus = "SHA-256 校验通过，正在调起安装…")
                onLaunchIntent(intent)
            }.onFailure { err ->
                val pageUrl = update.manifest.releasePageUrl
                if (!pageUrl.isNullOrBlank()) {
                    _uiState.value = _uiState.value.copy(updateStatus = "直链下载失败，已跳转浏览器下载页：${err.message}")
                    onLaunchIntent(appUpdateChecker.buildBrowserFallbackIntent(pageUrl))
                } else {
                    _uiState.value = _uiState.value.copy(updateStatus = "更新失败：${err.message}")
                }
            }
        }
    }
}
