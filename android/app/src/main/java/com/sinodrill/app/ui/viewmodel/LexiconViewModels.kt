package com.sinodrill.app.ui.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sinodrill.app.core.fsrs.FsrsEngine
import com.sinodrill.app.core.model.Entry
import com.sinodrill.app.core.model.FsrsCardState
import com.sinodrill.app.core.model.Sentence
import com.sinodrill.app.core.tts.TtsController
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
import javax.inject.Inject

data class LexiconItemSummary(
    val entry: Entry,
    val totalSenses: Int,
    val masteredSenses: Int,
    val pinyins: List<String>,
    val previewGlosses: List<String>,
    val primarySealKey: String?,
    val primarySealPathD: String?,
    val primaryTradForm: String
)

@HiltViewModel
class LexiconViewModel @Inject constructor(
    studyRepository: StudyRepository,
    fsrsEngine: FsrsEngine
) : ViewModel() {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _category = MutableStateFlow("all")
    val category: StateFlow<String> = _category.asStateFlow()

    val items: StateFlow<List<LexiconItemSummary>> = combine(
        studyRepository.observeEntriesWithSenses(),
        studyRepository.observeSenseStates(),
        studyRepository.observeSealGlyphsMap(),
        _query,
        _category
    ) { entries, states, glyphMap, q, cat ->
        val masteredIds = states.filter {
            fsrsEngine.isMastered(FsrsCardState.valueOf(it.state), it.stability)
        }.map { it.senseId }.toHashSet()
        val cleanQ = q.trim().lowercase()

        entries.mapNotNull { e ->
            if (cat != "all" && e.category != cat) return@mapNotNull null
            val pinyins = e.senses.map { it.pinyin }.distinct()
            val glosses = e.senses.map { it.gloss }.take(3)
            if (cleanQ.isNotEmpty()) {
                val matched = e.char.contains(cleanQ, ignoreCase = true) ||
                    e.etymologyBranches.any { it.tradForm.contains(cleanQ, ignoreCase = true) } ||
                    pinyins.any { it.contains(cleanQ, ignoreCase = true) } ||
                    e.senses.any { it.gloss.contains(cleanQ, ignoreCase = true) }
                if (!matched) return@mapNotNull null
            }
            val firstBranch = e.etymologyBranches.firstOrNull()
            val sealKey = firstBranch?.sealGlyphKey
            LexiconItemSummary(
                entry = e,
                totalSenses = e.senses.size,
                masteredSenses = e.senses.count { it.senseId in masteredIds },
                pinyins = pinyins,
                previewGlosses = glosses,
                primarySealKey = sealKey,
                primarySealPathD = sealKey?.let { glyphMap[it] },
                primaryTradForm = firstBranch?.tradForm ?: e.char
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setQuery(value: String) {
        _query.value = value
    }

    fun setCategory(value: String) {
        _category.value = value
    }
}

data class EntryDetailUiState(
    val loading: Boolean = true,
    val entry: Entry? = null,
    val sentences: List<Sentence> = emptyList(),
    val selectedBranchId: String? = null,
    val selectedSenseId: String? = null,
    val sealPathsByKey: Map<String, String> = emptyMap(),
    val masteredSenseIds: Set<String> = emptySet(),
    val bookmarked: Boolean = false,
    val ttsNotice: String? = null
)

@HiltViewModel
class EntryDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val studyRepository: StudyRepository,
    private val fsrsEngine: FsrsEngine,
    private val preferences: UserPreferencesRepository,
    val ttsController: TtsController
) : ViewModel() {

    private val entryId: String = checkNotNull(savedStateHandle["entryId"])
    private val initialSenseId: String? = savedStateHandle["senseId"]

    private val _uiState = MutableStateFlow(EntryDetailUiState())
    val uiState: StateFlow<EntryDetailUiState> = _uiState.asStateFlow()

    init {
        load()
        viewModelScope.launch {
            studyRepository.observeSenseStates().collect { list ->
                val mastered = list.filter {
                    fsrsEngine.isMastered(FsrsCardState.valueOf(it.state), it.stability)
                }.map { it.senseId }.toHashSet()
                _uiState.value = _uiState.value.copy(masteredSenseIds = mastered)
            }
        }
        viewModelScope.launch {
            ttsController.fallbackEvents.collect { event ->
                _uiState.value = _uiState.value.copy(ttsNotice = event.message)
            }
        }
    }

    private fun load() {
        viewModelScope.launch {
            val details = studyRepository.getEntryWithDetails(entryId)
            if (details == null) {
                _uiState.value = _uiState.value.copy(loading = false)
                return@launch
            }
            val (entry, sentences) = details
            val sealMap = HashMap<String, String>()
            for (b in entry.etymologyBranches) {
                val k = b.sealGlyphKey ?: continue
                studyRepository.getSealGlyphPathD(k)?.let { sealMap[k] = it }
            }
            val initialSense = initialSenseId?.let { sid ->
                entry.senses.firstOrNull { it.senseId == sid }
            }
            val branchId = initialSense?.branchId ?: entry.etymologyBranches.firstOrNull()?.branchId
            val senseId = initialSense?.senseId ?: entry.senses.firstOrNull { it.branchId == branchId }?.senseId
            val isBm = studyRepository.isBookmarked("entry", entryId)

            _uiState.value = _uiState.value.copy(
                loading = false,
                entry = entry,
                sentences = sentences,
                selectedBranchId = branchId,
                selectedSenseId = senseId,
                sealPathsByKey = sealMap,
                bookmarked = isBm
            )
        }
    }

    fun selectBranch(branchId: String) {
        val entry = _uiState.value.entry ?: return
        val firstSenseInBranch = entry.senses.firstOrNull { it.branchId == branchId }?.senseId
        _uiState.value = _uiState.value.copy(
            selectedBranchId = branchId,
            selectedSenseId = firstSenseInBranch
        )
    }

    fun selectSense(senseId: String) {
        val entry = _uiState.value.entry ?: return
        val sense = entry.senses.firstOrNull { it.senseId == senseId }
        _uiState.value = _uiState.value.copy(
            selectedBranchId = sense?.branchId ?: _uiState.value.selectedBranchId,
            selectedSenseId = senseId
        )
    }

    fun toggleBookmark() {
        viewModelScope.launch {
            val bm = studyRepository.toggleBookmark("entry", entryId)
            _uiState.value = _uiState.value.copy(bookmarked = bm)
        }
    }

    fun speak(text: String, ttsText: String, audioKey: String) {
        viewModelScope.launch {
            val rate = preferences.getCurrentSettings().ttsRate
            ttsController.speak(text, ttsText, audioKey, rate)
        }
    }

    fun dismissTtsNotice() {
        _uiState.value = _uiState.value.copy(ttsNotice = null)
    }

    override fun onCleared() {
        ttsController.stop()
        super.onCleared()
    }
}
