package com.sinodrill.app.ui.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.sinodrill.app.BuildConfig
import com.sinodrill.app.core.model.Entry
import com.sinodrill.app.core.model.Passage
import com.sinodrill.app.core.model.PassageAnnotation
import com.sinodrill.app.core.model.RegistryPackItem
import com.sinodrill.app.core.model.Sentence
import com.sinodrill.app.core.tts.TtsController
import com.sinodrill.app.core.tts.TtsSelectionResult
import com.sinodrill.app.data.pack.PackDownloadStatus
import com.sinodrill.app.data.pack.PackDownloadWorker
import com.sinodrill.app.data.pack.PackRepository
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import com.sinodrill.app.data.study.StudyRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import javax.inject.Inject

data class PassagesUiState(
    val stageTab: String = "all",
    val volumeFilter: String = "all",
    val searchQuery: String = "",
    val passages: List<Passage> = emptyList(),
    val lastReadPassage: Passage? = null,
    val installedPackIds: Set<String> = emptySet(),
    val textbookPacks: List<RegistryPackItem> = emptyList(),
    val downloadStatuses: Map<String, PackDownloadStatus> = emptyMap(),
    val hasLocalDevTextbooks: Boolean = false
)

@HiltViewModel
class PassagesViewModel @Inject constructor(
    studyRepository: StudyRepository,
    private val packRepository: PackRepository,
    private val preferences: UserPreferencesRepository,
    private val workManager: WorkManager,
    private val json: Json
) : ViewModel() {

    private val volumeOrder = listOf(
        "g7a", "g7b", "g8a", "g8b", "g9a", "g9b",
        "hs_req1", "hs_req2", "hs_opt1", "hs_opt2", "hs_opt3"
    )

    private val _stageTab = MutableStateFlow("all")
    private val _volumeFilter = MutableStateFlow("all")
    private val _searchQuery = MutableStateFlow("")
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
        _volumeFilter,
        _searchQuery,
        _registryPacks,
        PackDownloadWorker.observeAllPackStatuses(workManager),
        preferences.settingsFlow
    ) { arr ->
        @Suppress("UNCHECKED_CAST")
        val passages = arr[0] as List<Passage>
        @Suppress("UNCHECKED_CAST")
        val installed = arr[1] as List<com.sinodrill.app.data.db.InstalledPackEntity>
        val tab = arr[2] as String
        val volFilter = arr[3] as String
        val query = arr[4] as String
        @Suppress("UNCHECKED_CAST")
        val regPacks = arr[5] as List<RegistryPackItem>
        @Suppress("UNCHECKED_CAST")
        val statuses = arr[6] as Map<String, PackDownloadStatus>
        val settings = arr[7] as com.sinodrill.app.data.prefs.UserSettingsState

        val stagePassages = if (tab == "all") passages else passages.filter { it.stage == tab }
        val volumePassages = if (volFilter == "all") {
            stagePassages
        } else {
            stagePassages.filter { it.textbookVolume == volFilter }
        }
        val cleanQ = query.trim()
        val filteredPassages = if (cleanQ.isEmpty()) {
            volumePassages
        } else {
            volumePassages.filter { p ->
                p.title.contains(cleanQ, ignoreCase = true) ||
                    p.author.contains(cleanQ, ignoreCase = true) ||
                    p.dynasty.contains(cleanQ, ignoreCase = true)
            }
        }

        val filteredPacks = regPacks.filter { pack ->
            val vol = pack.textbookVolume.orEmpty()
            val matchesStage = when (tab) {
                "junior" -> vol.startsWith("g")
                "senior" -> vol.startsWith("hs_")
                else -> true
            }
            val matchesVol = volFilter == "all" || vol == volFilter
            matchesStage && matchesVol
        }

        val hasLocal = BuildConfig.DEBUG && regPacks.any { packRepository.hasLocalDevPackAsset(it.packId) }
        val lastRead = settings.lastPassageId?.let { id ->
            passages.firstOrNull { it.passageId == id }
        }

        PassagesUiState(
            stageTab = tab,
            volumeFilter = volFilter,
            searchQuery = query,
            passages = filteredPassages,
            lastReadPassage = lastRead,
            installedPackIds = installed.map { it.packId }.toHashSet(),
            textbookPacks = filteredPacks,
            downloadStatuses = statuses,
            hasLocalDevTextbooks = hasLocal
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PassagesUiState(textbookPacks = _registryPacks.value))

    fun setStageTab(tab: String) {
        _stageTab.value = tab
        _volumeFilter.value = "all"
    }

    fun setVolumeFilter(volume: String) {
        _volumeFilter.value = volume
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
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

data class ReaderLookupSheetState(
    val title: String,
    val annotation: PassageAnnotation? = null,
    val annotationBookmarked: Boolean = false,
    val loadingDict: Boolean = false,
    val dictEntries: List<Pair<Entry, List<Sentence>>> = emptyList(),
    val bookmarkedEntryIds: Set<String> = emptySet(),
    val extraDictInstalled: Boolean = true,
    val extraDictEntriesCount: Int? = null
)

data class PassageReaderUiState(
    val loading: Boolean = true,
    val passage: Passage? = null,
    val showTranslations: Boolean = true,
    val readerMode: String = "parallel", // "plain" | "parallel" | "cloze"
    val fontSizeSp: Int = 19,
    val revealedClozeKeys: Set<String> = emptySet(),
    val selectedAnnotation: PassageAnnotation? = null,
    val lookupSheet: ReaderLookupSheetState? = null,
    val bookmarked: Boolean = false,
    val ttsNotice: String? = null,
    val activeSpeakingParaIndex: Int? = null,
    val isReadingAll: Boolean = false
)

@HiltViewModel
class PassageReaderViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val studyRepository: StudyRepository,
    private val packRepository: PackRepository,
    private val preferences: UserPreferencesRepository,
    val ttsController: TtsController
) : ViewModel() {

    private val passageId: String = checkNotNull(savedStateHandle["passageId"])

    private val _uiState = MutableStateFlow(PassageReaderUiState())
    val uiState: StateFlow<PassageReaderUiState> = _uiState.asStateFlow()

    private var readAllJob: Job? = null
    private var extraDictInstalled: Boolean = false
    private val extraDictEntriesCount: Int? = runCatching {
        packRepository.loadBundledRegistry().packs
            .firstOrNull { it.packId == "extra-shuowen-dict-v1" }
            ?.countsPreview
            ?.entries
    }.getOrNull()

    init {
        viewModelScope.launch {
            val settings = preferences.getCurrentSettings()
            val p = studyRepository.getPassage(passageId)
            val bm = studyRepository.isBookmarked("passage", passageId)
            if (p != null) {
                preferences.setLastPassageId(passageId)
                preferences.markPassageRead(passageId)
            }
            _uiState.value = _uiState.value.copy(
                loading = false,
                passage = p,
                bookmarked = bm,
                fontSizeSp = settings.readerFontSizeSp,
                readerMode = settings.readerMode,
                showTranslations = settings.readerMode == "parallel"
            )
        }
        viewModelScope.launch {
            packRepository.observeInstalledPacks().collect { packs ->
                extraDictInstalled = packs.any { it.packId == "extra-shuowen-dict-v1" }
            }
        }
        viewModelScope.launch {
            ttsController.fallbackEvents.collect { evt ->
                _uiState.value = _uiState.value.copy(
                    ttsNotice = evt.message,
                    isReadingAll = false,
                    activeSpeakingParaIndex = null
                )
            }
        }
    }

    fun setReaderMode(mode: String) {
        _uiState.value = _uiState.value.copy(
            readerMode = mode,
            showTranslations = mode == "parallel"
        )
        viewModelScope.launch {
            preferences.setReaderMode(mode)
        }
    }

    fun toggleTranslations() {
        val next = !_uiState.value.showTranslations
        setReaderMode(if (next) "parallel" else "plain")
    }

    fun adjustFontSize(deltaSp: Int) {
        val next = (_uiState.value.fontSizeSp + deltaSp).coerceIn(15, 25)
        _uiState.value = _uiState.value.copy(fontSizeSp = next)
        viewModelScope.launch {
            preferences.setReaderFontSizeSp(next)
        }
    }

    fun revealClozeKey(key: String) {
        _uiState.value = _uiState.value.copy(
            revealedClozeKeys = _uiState.value.revealedClozeKeys + key
        )
    }

    fun selectAnnotation(ann: PassageAnnotation?, segmentKey: String? = null) {
        if (ann == null) {
            _uiState.value = _uiState.value.copy(selectedAnnotation = null, lookupSheet = null)
            return
        }
        val nextRevealed = if (segmentKey != null) {
            _uiState.value.revealedClozeKeys + segmentKey
        } else {
            _uiState.value.revealedClozeKeys
        }
        _uiState.value = _uiState.value.copy(
            selectedAnnotation = ann,
            revealedClozeKeys = nextRevealed,
            lookupSheet = ReaderLookupSheetState(
                title = ann.surface,
                annotation = ann,
                loadingDict = true,
                extraDictInstalled = extraDictInstalled,
                extraDictEntriesCount = extraDictEntriesCount
            )
        )
        val annBmTarget = when {
            !ann.senseId.isNullOrBlank() -> "sense" to ann.senseId
            !ann.entryId.isNullOrBlank() -> "entry" to ann.entryId
            else -> null
        }
        viewModelScope.launch {
            val entries = if (!ann.entryId.isNullOrBlank()) {
                listOfNotNull(studyRepository.getEntryWithDetails(ann.entryId))
            } else {
                studyRepository.lookupCharEntries(ann.surface.take(1))
            }
            val bmIds = entries.map { it.first.entryId }
                .filter { studyRepository.isBookmarked("entry", it) }
                .toHashSet()
            val annBm = annBmTarget?.let { studyRepository.isBookmarked(it.first, it.second) } ?: false
            _uiState.value = _uiState.value.copy(
                lookupSheet = _uiState.value.lookupSheet?.copy(
                    annotationBookmarked = annBm,
                    loadingDict = false,
                    dictEntries = entries,
                    bookmarkedEntryIds = bmIds,
                    extraDictInstalled = extraDictInstalled
                )
            )
        }
    }

    fun lookupCharacter(ch: String) {
        val clean = ch.trim()
        if (clean.isEmpty()) return
        _uiState.value = _uiState.value.copy(
            selectedAnnotation = null,
            lookupSheet = ReaderLookupSheetState(
                title = clean,
                annotation = null,
                loadingDict = true,
                extraDictInstalled = extraDictInstalled,
                extraDictEntriesCount = extraDictEntriesCount
            )
        )
        viewModelScope.launch {
            val entries = studyRepository.lookupCharEntries(clean)
            val bmIds = entries.map { it.first.entryId }
                .filter { studyRepository.isBookmarked("entry", it) }
                .toHashSet()
            _uiState.value = _uiState.value.copy(
                lookupSheet = _uiState.value.lookupSheet?.copy(
                    loadingDict = false,
                    dictEntries = entries,
                    bookmarkedEntryIds = bmIds,
                    extraDictInstalled = extraDictInstalled
                )
            )
        }
    }

    fun dismissLookupSheet() {
        _uiState.value = _uiState.value.copy(selectedAnnotation = null, lookupSheet = null)
    }

    fun toggleAnnotationBookmark() {
        val current = _uiState.value.lookupSheet ?: return
        val ann = current.annotation ?: return
        val (targetType, targetId) = when {
            !ann.senseId.isNullOrBlank() -> "sense" to ann.senseId
            !ann.entryId.isNullOrBlank() -> "entry" to ann.entryId
            else -> {
                val firstEntry = current.dictEntries.firstOrNull()?.first ?: return
                "entry" to firstEntry.entryId
            }
        }
        val passageNote = _uiState.value.passage?.let { "《${it.title}》" }
        viewModelScope.launch {
            val bm = studyRepository.toggleBookmark(targetType, targetId, passageNote)
            val sheetNow = _uiState.value.lookupSheet ?: return@launch
            val nextEntries = if (targetType == "entry") {
                if (bm) sheetNow.bookmarkedEntryIds + targetId else sheetNow.bookmarkedEntryIds - targetId
            } else {
                sheetNow.bookmarkedEntryIds
            }
            _uiState.value = _uiState.value.copy(
                lookupSheet = sheetNow.copy(
                    annotationBookmarked = bm,
                    bookmarkedEntryIds = nextEntries
                )
            )
        }
    }

    fun toggleLookupEntryBookmark(entryId: String) {
        val passageNote = _uiState.value.passage?.let { "《${it.title}》" }
        viewModelScope.launch {
            val bm = studyRepository.toggleBookmark("entry", entryId, passageNote)
            val current = _uiState.value.lookupSheet ?: return@launch
            val nextSet = if (bm) current.bookmarkedEntryIds + entryId else current.bookmarkedEntryIds - entryId
            _uiState.value = _uiState.value.copy(
                lookupSheet = current.copy(bookmarkedEntryIds = nextSet)
            )
        }
    }

    fun toggleBookmark() {
        viewModelScope.launch {
            val bm = studyRepository.toggleBookmark("passage", passageId)
            _uiState.value = _uiState.value.copy(bookmarked = bm)
        }
    }

    fun dismissTtsNotice() {
        _uiState.value = _uiState.value.copy(ttsNotice = null)
    }

    fun speakParagraph(text: String, ttsText: String?, audioKey: String?, paraIndex: Int? = null) {
        readAllJob?.cancel()
        _uiState.value = _uiState.value.copy(isReadingAll = false, activeSpeakingParaIndex = paraIndex)
        viewModelScope.launch {
            val rate = preferences.getCurrentSettings().ttsRate
            val res = ttsController.speak(
                text = text,
                ttsText = ttsText ?: text,
                audioKey = audioKey ?: passageId,
                rate = rate
            )
            if (res is TtsSelectionResult.VisualPinyinFallback) {
                _uiState.value = _uiState.value.copy(activeSpeakingParaIndex = null)
            }
        }
    }

    fun toggleReadAll() {
        if (_uiState.value.isReadingAll) {
            readAllJob?.cancel()
            ttsController.stop()
            _uiState.value = _uiState.value.copy(isReadingAll = false, activeSpeakingParaIndex = null)
            return
        }
        val passage = _uiState.value.passage ?: return
        if (passage.paragraphs.isEmpty()) return

        readAllJob?.cancel()
        readAllJob = viewModelScope.launch {
            val rate = preferences.getCurrentSettings().ttsRate
            _uiState.value = _uiState.value.copy(isReadingAll = true)
            for (para in passage.paragraphs) {
                if (!isActive) break
                _uiState.value = _uiState.value.copy(activeSpeakingParaIndex = para.paraIndex)
                val res = ttsController.speak(
                    text = para.text,
                    ttsText = para.ttsText ?: para.text,
                    audioKey = para.audioKey ?: "${passage.passageId}_p${para.paraIndex}",
                    rate = rate
                )
                if (res is TtsSelectionResult.VisualPinyinFallback) {
                    break
                }
                // Wait briefly for utterance start callback, then wait until finished
                delay(220)
                ttsController.isSpeaking.first { !it }
                delay(180)
            }
            _uiState.value = _uiState.value.copy(isReadingAll = false, activeSpeakingParaIndex = null)
        }
    }

    override fun onCleared() {
        readAllJob?.cancel()
        ttsController.stop()
        super.onCleared()
    }
}
