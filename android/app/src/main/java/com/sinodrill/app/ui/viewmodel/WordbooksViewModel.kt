package com.sinodrill.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.sinodrill.app.BuildConfig
import com.sinodrill.app.core.model.ColorMode
import com.sinodrill.app.core.model.RegistryPackItem
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.data.prefs.UserSettingsState
import com.sinodrill.app.data.pack.PackDownloadWorker
import com.sinodrill.app.data.pack.PackRepository
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import com.sinodrill.app.data.study.StudyRepository
import com.sinodrill.app.data.study.WordbookSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import javax.inject.Inject

data class PackDownloadStatus(
    val isRunning: Boolean = false,
    val completedShards: Int = 0,
    val totalShards: Int = 0,
    val error: String? = null
)

data class WordbooksUiState(
    val stageFilter: String = "senior",
    val summaries: List<WordbookSummary> = emptyList(),
    val activeWordbookId: String = "wb_gk_120_shici",
    val themeStyle: ThemeStyle = ThemeStyle.PAPER,
    val colorMode: ColorMode = ColorMode.SYSTEM,
    val textbookPacks: List<RegistryPackItem> = emptyList(),
    val installedPackIds: Set<String> = emptySet(),
    val downloadStatuses: Map<String, PackDownloadStatus> = emptyMap(),
    val hasLocalDevTextbooks: Boolean = false,
    val errorMessage: String? = null
)

@HiltViewModel
class WordbooksViewModel @Inject constructor(
    private val studyRepository: StudyRepository,
    private val packRepository: PackRepository,
    private val preferences: UserPreferencesRepository,
    private val workManager: WorkManager,
    private val json: Json
) : ViewModel() {

    private val volumeOrder = listOf(
        "g7a", "g7b", "g8a", "g8b", "g9a", "g9b",
        "hs_req1", "hs_req2", "hs_opt1", "hs_opt2", "hs_opt3"
    )

    private val _uiState = MutableStateFlow(WordbooksUiState())
    val uiState: StateFlow<WordbooksUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val reg = packRepository.fetchRemoteOrBundledRegistry()
            val tb = reg.packs
                .filter { it.packType == "textbook" }
                .sortedBy { volumeOrder.indexOf(it.textbookVolume ?: "") }
            val hasLocal = BuildConfig.DEBUG && tb.any { packRepository.hasLocalDevPackAsset(it.packId) }
            _uiState.value = _uiState.value.copy(
                textbookPacks = tb,
                hasLocalDevTextbooks = hasLocal
            )

            tb.forEach { pack ->
                viewModelScope.launch {
                    PackDownloadWorker.observePackWork(workManager, pack.packId).collectLatest { infos ->
                        val latest = infos.firstOrNull() ?: return@collectLatest
                        val status = when (latest.state) {
                            WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING -> PackDownloadStatus(
                                isRunning = true,
                                completedShards = latest.progress.getInt(PackDownloadWorker.KEY_COMPLETED, 0),
                                totalShards = latest.progress.getInt(PackDownloadWorker.KEY_TOTAL, 0)
                            )
                            WorkInfo.State.FAILED -> PackDownloadStatus(
                                isRunning = false,
                                error = latest.outputData.getString(PackDownloadWorker.KEY_ERROR) ?: "下载失败"
                            )
                            else -> PackDownloadStatus(isRunning = false)
                        }
                        _uiState.value = _uiState.value.copy(
                            downloadStatuses = _uiState.value.downloadStatuses + (pack.packId to status)
                        )
                        if (latest.state == WorkInfo.State.SUCCEEDED) {
                            refreshSummaries()
                        }
                    }
                }
            }
        }

        viewModelScope.launch {
            packRepository.observeInstalledPacks().collectLatest { list ->
                _uiState.value = _uiState.value.copy(
                    installedPackIds = list.map { it.packId }.toHashSet()
                )
                refreshSummaries()
            }
        }

        viewModelScope.launch {
            preferences.settingsFlow.collectLatest { settings ->
                _uiState.value = _uiState.value.copy(
                    activeWordbookId = settings.activeWordbookId,
                    themeStyle = settings.themeStyle,
                    colorMode = settings.colorMode
                )
            }
        }
    }

    fun setStageFilter(filter: String) {
        _uiState.value = _uiState.value.copy(stageFilter = filter)
    }

    fun selectWordbook(wordbookId: String) {
        viewModelScope.launch {
            preferences.setActiveWordbookId(wordbookId)
        }
    }

    fun setThemeStyle(style: ThemeStyle) {
        viewModelScope.launch { preferences.setThemeStyle(style) }
    }

    fun setColorMode(mode: ColorMode) {
        viewModelScope.launch { preferences.setColorMode(mode) }
    }

    fun installPack(item: RegistryPackItem, forceLocalDev: Boolean = false) {
        _uiState.value = _uiState.value.copy(errorMessage = null)
        val useLocal = forceLocalDev || (BuildConfig.DEBUG && packRepository.hasLocalDevPackAsset(item.packId))
        PackDownloadWorker.enqueue(workManager, item, useLocal, json)
    }

    fun installAllDevTextbookPacks() {
        viewModelScope.launch {
            for (pack in _uiState.value.textbookPacks) {
                if (pack.packId !in _uiState.value.installedPackIds) {
                    installPack(pack, forceLocalDev = true)
                }
            }
        }
    }

    fun uninstallPack(packId: String) {
        viewModelScope.launch {
            runCatching {
                packRepository.uninstallPack(packId)
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(errorMessage = err.message)
            }
        }
    }

    private suspend fun refreshSummaries() {
        val summaries = studyRepository.getWordbookSummaries()
        _uiState.value = _uiState.value.copy(summaries = summaries)
    }
}
