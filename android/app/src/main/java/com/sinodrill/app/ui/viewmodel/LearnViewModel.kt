package com.sinodrill.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.sinodrill.app.BuildConfig
import com.sinodrill.app.core.model.CultureDrill
import com.sinodrill.app.core.model.RegistryPackItem
import com.sinodrill.app.core.tts.TtsController
import com.sinodrill.app.data.pack.PackDownloadStatus
import com.sinodrill.app.data.pack.PackDownloadWorker
import com.sinodrill.app.data.pack.PackRepository
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import com.sinodrill.app.data.study.LearnCultureCategorySummary
import com.sinodrill.app.data.study.LearnVocabCard
import com.sinodrill.app.data.study.StudyRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

data class LearnUiState(
    val activeSubTab: String = "vocab", // "vocab" | "culture" | "passages"
    val loading: Boolean = true,
    val activeWordbookTitle: String = "",
    // Vocab 5-card group
    val vocabCards: List<LearnVocabCard> = emptyList(),
    val vocabIndex: Int = 0,
    val vocabGroupFinished: Boolean = false,
    val lastVocabGroupIds: List<String> = emptyList(),
    // Culture 6-category directory + 5-card group
    val extraExamV2Installed: Boolean = false,
    val extraExamV2Pack: RegistryPackItem? = null,
    val extraExamV2Status: PackDownloadStatus? = null,
    val cultureCategories: List<LearnCultureCategorySummary> = emptyList(),
    val activeCultureCategory: String? = null,
    val cultureCards: List<CultureDrill> = emptyList(),
    val cultureIndex: Int = 0,
    val cultureGroupFinished: Boolean = false,
    val lastCultureGroupIds: List<String> = emptyList(),
    val toastMessage: String? = null
)

@HiltViewModel
class LearnViewModel @Inject constructor(
    private val studyRepository: StudyRepository,
    private val packRepository: PackRepository,
    private val preferences: UserPreferencesRepository,
    private val workManager: WorkManager,
    private val json: Json,
    val ttsController: TtsController
) : ViewModel() {

    private val _uiState = MutableStateFlow(LearnUiState())
    val uiState: StateFlow<LearnUiState> = _uiState.asStateFlow()

    private val isSubmittingVocab = AtomicBoolean(false)
    private val isSubmittingCulture = AtomicBoolean(false)

    init {
        viewModelScope.launch {
            val reg = runCatching { packRepository.loadBundledRegistry() }.getOrNull()
            val pack = reg?.packs?.firstOrNull { it.packId == "extra-exam-v2" }
            _uiState.value = _uiState.value.copy(extraExamV2Pack = pack)
        }
        viewModelScope.launch {
            packRepository.observeInstalledPacks().collectLatest { packs ->
                val installed = packs.any { it.packId == "extra-exam-v2" }
                _uiState.value = _uiState.value.copy(extraExamV2Installed = installed)
                if (installed) refreshCultureCategories()
            }
        }
        viewModelScope.launch {
            PackDownloadWorker.observeAllPackStatuses(workManager).collectLatest { statuses ->
                _uiState.value = _uiState.value.copy(extraExamV2Status = statuses["extra-exam-v2"])
            }
        }
        viewModelScope.launch {
            preferences.settingsFlow
                .map { it.activeWordbookId }
                .distinctUntilChanged()
                .collectLatest {
                    _uiState.value = _uiState.value.copy(lastVocabGroupIds = emptyList())
                    refreshVocabGroup()
                    refreshCultureCategories()
                }
        }
    }

    fun selectSubTab(tab: String) {
        _uiState.value = _uiState.value.copy(activeSubTab = tab)
        if (tab == "vocab" && _uiState.value.vocabCards.isEmpty()) refreshVocabGroup()
        if (tab == "culture") refreshCultureCategories()
    }

    fun refreshVocabGroup() {
        viewModelScope.launch {
            val settings = preferences.getCurrentSettings()
            val summary = studyRepository.getWordbookSummaries().firstOrNull {
                it.wordbook.wordbookId == settings.activeWordbookId
            }
            val cards = studyRepository.getLearnVocabCards(groupLimit = 5)
            _uiState.value = _uiState.value.copy(
                loading = false,
                activeWordbookTitle = summary?.wordbook?.title.orEmpty(),
                vocabCards = cards,
                vocabIndex = 0,
                vocabGroupFinished = false
            )
        }
    }

    fun learnVocabAction(action: String) {
        val state = _uiState.value
        val card = state.vocabCards.getOrNull(state.vocabIndex) ?: return
        if (!isSubmittingVocab.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                studyRepository.commitStudyLearn("sense", card.sense.senseId, action)
                val updatedLearnedIds = state.lastVocabGroupIds + card.sense.senseId
                val nextIdx = state.vocabIndex + 1
                if (nextIdx >= state.vocabCards.size) {
                    _uiState.value = _uiState.value.copy(
                        vocabGroupFinished = true,
                        lastVocabGroupIds = updatedLearnedIds.takeLast(5),
                        toastMessage = if (action == "skip_familiar") "已标记熟悉" else "已加入明日复习"
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        vocabIndex = nextIdx,
                        lastVocabGroupIds = updatedLearnedIds.takeLast(5)
                    )
                }
            } finally {
                isSubmittingVocab.set(false)
            }
        }
    }

    fun startNextVocabGroup() {
        _uiState.value = _uiState.value.copy(lastVocabGroupIds = emptyList())
        refreshVocabGroup()
    }

    fun refreshCultureCategories() {
        viewModelScope.launch {
            val cats = studyRepository.getLearnCultureCategorySummaries()
            _uiState.value = _uiState.value.copy(cultureCategories = cats)
        }
    }

    fun openCultureCategory(category: String) {
        viewModelScope.launch {
            val cards = studyRepository.getLearnCultureCards(category, groupLimit = 5)
            _uiState.value = _uiState.value.copy(
                activeCultureCategory = category,
                cultureCards = cards,
                cultureIndex = 0,
                cultureGroupFinished = false,
                lastCultureGroupIds = emptyList()
            )
        }
    }

    fun closeCultureCategory() {
        _uiState.value = _uiState.value.copy(
            activeCultureCategory = null,
            cultureCards = emptyList(),
            cultureIndex = 0,
            cultureGroupFinished = false
        )
        refreshCultureCategories()
    }

    fun learnCultureAction(action: String) {
        val state = _uiState.value
        val card = state.cultureCards.getOrNull(state.cultureIndex) ?: return
        if (!isSubmittingCulture.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                studyRepository.commitStudyLearn("drill", card.drillId, action)
                val updatedIds = state.lastCultureGroupIds + card.drillId
                val nextIdx = state.cultureIndex + 1
                if (nextIdx >= state.cultureCards.size) {
                    _uiState.value = _uiState.value.copy(
                        cultureGroupFinished = true,
                        lastCultureGroupIds = updatedIds.takeLast(5),
                        toastMessage = if (action == "skip_familiar") "已标记熟悉" else "已加入明日复习"
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        cultureIndex = nextIdx,
                        lastCultureGroupIds = updatedIds.takeLast(5)
                    )
                }
            } finally {
                isSubmittingCulture.set(false)
            }
        }
    }

    fun downloadExtraExamV2() {
        viewModelScope.launch {
            val pack = _uiState.value.extraExamV2Pack
                ?: packRepository.fetchRemoteOrBundledRegistry().packs.firstOrNull { it.packId == "extra-exam-v2" }
                ?: return@launch
            val useLocal = BuildConfig.DEBUG && packRepository.hasLocalDevPackAsset(pack.packId)
            PackDownloadWorker.enqueue(workManager, pack, useLocal, json)
        }
    }

    fun speak(text: String, ttsText: String, audioKey: String) {
        viewModelScope.launch {
            val rate = preferences.getCurrentSettings().ttsRate
            ttsController.speak(text, ttsText, audioKey, rate)
        }
    }

    fun clearToast() {
        _uiState.value = _uiState.value.copy(toastMessage = null)
    }

    override fun onCleared() {
        ttsController.stop()
        super.onCleared()
    }
}
