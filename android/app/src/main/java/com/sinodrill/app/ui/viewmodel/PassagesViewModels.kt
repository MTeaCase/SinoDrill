package com.sinodrill.app.ui.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.sinodrill.app.BuildConfig
import com.sinodrill.app.core.model.Passage
import com.sinodrill.app.core.model.PassageAnnotation
import com.sinodrill.app.core.model.RegistryPackItem
import com.sinodrill.app.core.tts.TtsController
import com.sinodrill.app.data.pack.PackDownloadStatus
import com.sinodrill.app.data.pack.PackDownloadWorker
import com.sinodrill.app.data.pack.PackRepository
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import com.sinodrill.app.data.study.StudyRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import javax.inject.Inject

data class PassagesUiState(
    val stageTab: String = "all",
    val passages: List<Passage> = emptyList(),
    val installedPackIds: Set<String> = emptySet(),
    val textbookPacks: List<RegistryPackItem> = emptyList(),
    val downloadStatuses: Map<String, PackDownloadStatus> = emptyMap(),
    val hasLocalDevTextbooks: Boolean = false
)

@HiltViewModel
class PassagesViewModel @Inject constructor(
    studyRepository: StudyRepository,
    private val packRepository: PackRepository,
    private val workManager: WorkManager,
    private val json: Json
) : ViewModel() {

    private val volumeOrder = listOf(
        "g7a", "g7b", "g8a", "g8b", "g9a", "g9b",
        "hs_req1", "hs_req2", "hs_opt1", "hs_opt2", "hs_opt3"
    )

    private val _stageTab = MutableStateFlow("all")
    private val _registryPacks = MutableStateFlow<List<RegistryPackItem>>(
        runCatching {
            packRepository.loadBundledRegistry().packs
                .filter { it.packType == "textbook" }
                .sortedBy { volumeOrder.indexOf(it.textbookVolume ?: "") }
        }.getOrDefault(emptyList())
    )

    init {
        viewModelScope.launch {
            val reg = packRepository.fetchRemoteOrBundledRegistry()
            _registryPacks.value = reg.packs
                .filter { it.packType == "textbook" }
                .sortedBy { volumeOrder.indexOf(it.textbookVolume ?: "") }
        }
    }

    val uiState: StateFlow<PassagesUiState> = combine(
        studyRepository.observePassages(),
        packRepository.observeInstalledPacks(),
        _stageTab,
        _registryPacks,
        PackDownloadWorker.observeAllPackStatuses(workManager)
    ) { passages, installed, tab, regPacks, statuses ->
        val filtered = if (tab == "all") passages else passages.filter { it.stage == tab }
        val filteredPacks = if (tab == "all") {
            regPacks
        } else {
            regPacks.filter { pack ->
                val vol = pack.textbookVolume.orEmpty()
                if (tab == "junior") vol.startsWith("g") else vol.startsWith("hs_")
            }
        }
        val hasLocal = BuildConfig.DEBUG && regPacks.any { packRepository.hasLocalDevPackAsset(it.packId) }
        PassagesUiState(
            stageTab = tab,
            passages = filtered,
            installedPackIds = installed.map { it.packId }.toHashSet(),
            textbookPacks = filteredPacks,
            downloadStatuses = statuses,
            hasLocalDevTextbooks = hasLocal
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PassagesUiState(textbookPacks = _registryPacks.value))

    fun setStageTab(tab: String) {
        _stageTab.value = tab
    }

    fun installTextbookPack(item: RegistryPackItem) {
        val useLocalDev = BuildConfig.DEBUG && packRepository.hasLocalDevPackAsset(item.packId)
        PackDownloadWorker.enqueue(workManager, item, useLocalDev, json)
    }

    fun installAllDevTextbookPacks() {
        for (pack in _registryPacks.value) {
            if (pack.packId !in uiState.value.installedPackIds && packRepository.hasLocalDevPackAsset(pack.packId)) {
                PackDownloadWorker.enqueue(workManager, pack, true, json)
            }
        }
    }
}

data class PassageReaderUiState(
    val loading: Boolean = true,
    val passage: Passage? = null,
    val showTranslations: Boolean = true,
    val selectedAnnotation: PassageAnnotation? = null,
    val bookmarked: Boolean = false,
    val ttsNotice: String? = null
)

@HiltViewModel
class PassageReaderViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val studyRepository: StudyRepository,
    private val preferences: UserPreferencesRepository,
    val ttsController: TtsController
) : ViewModel() {

    private val passageId: String = checkNotNull(savedStateHandle["passageId"])

    private val _uiState = MutableStateFlow(PassageReaderUiState())
    val uiState: StateFlow<PassageReaderUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val p = studyRepository.getPassage(passageId)
            val bm = studyRepository.isBookmarked("passage", passageId)
            _uiState.value = _uiState.value.copy(
                loading = false,
                passage = p,
                bookmarked = bm
            )
        }
        viewModelScope.launch {
            ttsController.fallbackEvents.collect { evt ->
                _uiState.value = _uiState.value.copy(ttsNotice = evt.message)
            }
        }
    }

    fun toggleTranslations() {
        _uiState.value = _uiState.value.copy(showTranslations = !_uiState.value.showTranslations)
    }

    fun selectAnnotation(ann: PassageAnnotation?) {
        _uiState.value = _uiState.value.copy(selectedAnnotation = ann)
    }

    fun toggleBookmark() {
        viewModelScope.launch {
            val bm = studyRepository.toggleBookmark("passage", passageId)
            _uiState.value = _uiState.value.copy(bookmarked = bm)
        }
    }

    fun speakParagraph(text: String, ttsText: String?, audioKey: String?) {
        viewModelScope.launch {
            val rate = preferences.getCurrentSettings().ttsRate
            ttsController.speak(
                text = text,
                ttsText = ttsText ?: text,
                audioKey = audioKey ?: passageId,
                rate = rate
            )
        }
    }

    override fun onCleared() {
        ttsController.stop()
        super.onCleared()
    }
}
