package com.sinodrill.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.sinodrill.app.BuildConfig
import com.sinodrill.app.core.model.ColorMode
import com.sinodrill.app.core.model.RegistryPackItem
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.data.db.LexiconIndexEntity
import com.sinodrill.app.data.pack.PackDownloadStatus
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

data class WordbooksUiState(
    val stageFilter: String = "senior",
    val summaries: List<WordbookSummary> = emptyList(),
    val activeWordbookId: String = "wb_gk_120_shici",
    val themeStyle: ThemeStyle = ThemeStyle.PAPER,
    val colorMode: ColorMode = ColorMode.SYSTEM,
    val textbookPacks: List<RegistryPackItem> = emptyList(),
    val extraPacks: List<RegistryPackItem> = emptyList(),
    val installedPackIds: Set<String> = emptySet(),
    val downloadStatuses: Map<String, PackDownloadStatus> = emptyMap(),
    val hasLocalDevTextbooks: Boolean = false,
    val errorMessage: String? = null,
    val textbooksExpanded: Boolean = true,
    val previewWordbook: WordbookSummary? = null,
    val previewEntries: List<LexiconIndexEntity> = emptyList(),
    val previewLoading: Boolean = false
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

    private val initialRegistry = runCatching {
        packRepository.loadBundledRegistry().packs
    }.getOrDefault(emptyList())

    private val initialTextbooks = initialRegistry
        .filter { it.packType == "textbook" }
        .sortedBy { volumeOrder.indexOf(it.textbookVolume ?: "") }

    private val initialExtras = initialRegistry
        .filter { it.packType == "extra" }

    private val _uiState = MutableStateFlow(
        WordbooksUiState(
            textbookPacks = initialTextbooks,
            extraPacks = initialExtras,
            hasLocalDevTextbooks = BuildConfig.DEBUG && initialTextbooks.any {
                packRepository.hasLocalDevPackAsset(it.packId)
            }
        )
    )
    val uiState: StateFlow<WordbooksUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val reg = packRepository.fetchRemoteOrBundledRegistry()
            val tb = reg.packs
                .filter { it.packType == "textbook" }
                .sortedBy { volumeOrder.indexOf(it.textbookVolume ?: "") }
            val extras = reg.packs.filter { it.packType == "extra" }
            val hasLocal = BuildConfig.DEBUG && tb.any { packRepository.hasLocalDevPackAsset(it.packId) }
            _uiState.value = _uiState.value.copy(
                textbookPacks = tb,
                extraPacks = extras,
                hasLocalDevTextbooks = hasLocal
            )
        }

        viewModelScope.launch {
            PackDownloadWorker.observeAllPackStatuses(workManager).collectLatest { statuses ->
                _uiState.value = _uiState.value.copy(downloadStatuses = statuses)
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

    fun toggleTextbooksExpanded() {
        _uiState.value = _uiState.value.copy(textbooksExpanded = !_uiState.value.textbooksExpanded)
    }

    fun openWordbookPreview(summary: WordbookSummary) {
        _uiState.value = _uiState.value.copy(
            previewWordbook = summary,
            previewEntries = emptyList(),
            previewLoading = true
        )
        viewModelScope.launch {
            val entries = studyRepository.getLexiconItemsByIds(summary.wordbook.entryIds)
            _uiState.value = _uiState.value.copy(
                previewEntries = entries,
                previewLoading = false
            )
        }
    }

    fun dismissWordbookPreview() {
        _uiState.value = _uiState.value.copy(
            previewWordbook = null,
            previewEntries = emptyList(),
            previewLoading = false
        )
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

    private fun refreshSummaries() {
        viewModelScope.launch {
            val summaries = studyRepository.getWordbookSummaries()
            _uiState.value = _uiState.value.copy(summaries = summaries)
        }
    }
}
