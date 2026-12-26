package com.sinodrill.app.ui.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.sinodrill.app.BuildConfig
import com.sinodrill.app.core.fsrs.FsrsEngine
import com.sinodrill.app.core.model.Entry
import com.sinodrill.app.core.model.EtymologyBranch
import com.sinodrill.app.core.model.FsrsCardState
import com.sinodrill.app.core.model.RegistryPackItem
import com.sinodrill.app.core.model.Sentence
import com.sinodrill.app.core.tts.TtsController
import com.sinodrill.app.data.pack.PackDownloadStatus
import com.sinodrill.app.data.pack.PackDownloadWorker
import com.sinodrill.app.data.pack.PackRepository
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import com.sinodrill.app.data.study.LexiconScopeCounts
import com.sinodrill.app.data.study.StudyRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import javax.inject.Inject

data class LexiconItemSummary(
    val entry: Entry,
    val totalSenses: Int,
    val masteredSenses: Int,
    val pinyins: List<String>,
    val previewGlosses: List<String>,
    val primarySealKey: String?,
    val primarySealPathD: String?,
    val primaryTradForm: String,
    val sourceTier: Int = 0,
    val hasTextbookAlign: Boolean = true,
    val radical: String = entry.radical,
    val tradFormsLabel: String = entry.etymologyBranches.map { it.tradForm }.distinct().joinToString("/")
)

data class LexiconUiState(
    val items: List<LexiconItemSummary> = emptyList(),
    val query: String = "",
    val scope: String = "all",
    val category: String = "all",
    val counts: LexiconScopeCounts = LexiconScopeCounts(),
    val extraDictPack: RegistryPackItem? = null,
    val isExtraDictInstalled: Boolean = false,
    val extraDictDownload: PackDownloadStatus? = null,
    val recentSearches: List<String> = emptyList(),
    val errorMessage: String? = null,
    val hasMore: Boolean = false,
    val isLoadingMore: Boolean = false
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class LexiconViewModel @Inject constructor(
    private val studyRepository: StudyRepository,
    private val packRepository: PackRepository,
    private val preferences: UserPreferencesRepository,
    private val workManager: WorkManager,
    private val fsrsEngine: FsrsEngine,
    private val json: Json
) : ViewModel() {

    private val _query = MutableStateFlow("")
    private val _scope = MutableStateFlow("all")
    private val _category = MutableStateFlow("all")
    private val _errorMessage = MutableStateFlow<String?>(null)
    private val _pagedRows = MutableStateFlow<List<com.sinodrill.app.data.db.LexiconIndexEntity>>(emptyList())
    private val _hasMore = MutableStateFlow(false)
    private val _isLoadingMore = MutableStateFlow(false)
    private var activeFilterKey = Triple("", "all", "all")
    private var loadMoreJob: kotlinx.coroutines.Job? = null
    private var pageGeneration = 0L

    private val _extraDictPack = MutableStateFlow<RegistryPackItem?>(
        runCatching {
            packRepository.loadBundledRegistry().packs.firstOrNull { it.packId == EXTRA_DICT_PACK_ID }
        }.getOrNull()
    )

    init {
        viewModelScope.launch {
            val remote = packRepository.fetchRemoteOrBundledRegistry()
            remote.packs.firstOrNull { it.packId == EXTRA_DICT_PACK_ID }?.let {
                _extraDictPack.value = it
            }
        }
    }

    private val debouncedQuery = _query
        .map { it.trim() }
        .distinctUntilChanged()
        .debounce { q -> if (q.isEmpty()) 0L else 80L }

    init {
        viewModelScope.launch {
            combine(
                debouncedQuery,
                _scope,
                _category,
                packRepository.observeInstalledPacks()
            ) { q, scope, cat, _ ->
                Triple(q, scope, cat)
            }.collectLatest { key ->
                loadMoreJob?.cancel()
                activeFilterKey = key
                val gen = ++pageGeneration
                _isLoadingMore.value = false
                val firstPage = studyRepository.searchLexicon(
                    query = key.first,
                    scope = key.second,
                    category = key.third,
                    limit = PAGE_SIZE,
                    offset = 0
                )
                if (gen == pageGeneration) {
                    _pagedRows.value = firstPage
                    _hasMore.value = firstPage.size >= PAGE_SIZE
                }
            }
        }
    }

    private val metaFlow = combine(
        studyRepository.observeLexiconScopeCounts(),
        packRepository.observeInstalledPacks(),
        _extraDictPack,
        PackDownloadWorker.observeAllPackStatuses(workManager),
        preferences.settingsFlow,
        studyRepository.observeCoreSenseToEntryMap()
    ) { arr ->
        @Suppress("UNCHECKED_CAST")
        val counts = arr[0] as LexiconScopeCounts
        @Suppress("UNCHECKED_CAST")
        val installed = arr[1] as List<com.sinodrill.app.data.db.InstalledPackEntity>
        val extraPack = arr[2] as RegistryPackItem?
        @Suppress("UNCHECKED_CAST")
        val statuses = arr[3] as Map<String, PackDownloadStatus>
        val settings = arr[4] as com.sinodrill.app.data.prefs.UserSettingsState
        @Suppress("UNCHECKED_CAST")
        val coreSenseToEntry = arr[5] as Map<String, String>
        MetaBundle(
            counts = counts,
            isExtraInstalled = installed.any { it.packId == EXTRA_DICT_PACK_ID },
            extraPack = extraPack,
            extraStatus = statuses[EXTRA_DICT_PACK_ID],
            recentSearches = settings.recentSearches,
            coreSenseToEntry = coreSenseToEntry
        )
    }

    val uiState: StateFlow<LexiconUiState> = combine(
        _pagedRows,
        studyRepository.observeSenseStates(),
        studyRepository.observeSealGlyphsMap(),
        _query,
        _scope,
        _category,
        metaFlow,
        _errorMessage,
        _hasMore,
        _isLoadingMore
    ) { arr ->
        @Suppress("UNCHECKED_CAST")
        val rows = arr[0] as List<com.sinodrill.app.data.db.LexiconIndexEntity>
        @Suppress("UNCHECKED_CAST")
        val senseStates = arr[1] as List<com.sinodrill.app.data.db.SenseStateEntity>
        @Suppress("UNCHECKED_CAST")
        val glyphMap = arr[2] as Map<String, String>
        val rawQ = arr[3] as String
        val scope = arr[4] as String
        val cat = arr[5] as String
        val meta = arr[6] as MetaBundle
        val errorMsg = arr[7] as String?
        val hasMore = arr[8] as Boolean
        val isLoadingMore = arr[9] as Boolean

        val masteredByEntry = HashMap<String, Int>()
        for (st in senseStates) {
            if (fsrsEngine.isMastered(FsrsCardState.valueOf(st.state), st.stability)) {
                val eid = meta.coreSenseToEntry[st.senseId] ?: continue
                masteredByEntry[eid] = (masteredByEntry[eid] ?: 0) + 1
            }
        }

        val summaries = rows.map { row ->
            val stubEntry = Entry(
                entryId = row.entryId,
                char = row.char,
                category = row.category,
                stageTags = emptyList(),
                wordbookIds = if (row.sourceTier == 0) listOf("core") else emptyList(),
                radical = row.radical,
                idsDecomposition = "",
                etymologyBranches = listOf(
                    EtymologyBranch(
                        branchId = "stub",
                        tradForm = row.primaryTradForm,
                        sealGlyphKey = row.primarySealKey,
                        shuowenRaw = "",
                        shuowenPlain = "",
                        extensionSummary = "",
                        senseGraph = com.sinodrill.app.core.model.SenseGraph(emptyList(), emptyList())
                    )
                ),
                senses = emptyList()
            )
            LexiconItemSummary(
                entry = stubEntry,
                totalSenses = row.senseCount,
                masteredSenses = if (row.sourceTier == 0) (masteredByEntry[row.entryId] ?: 0) else 0,
                pinyins = row.pinyinsDisplay.split(" · ").filter { it.isNotBlank() },
                previewGlosses = row.previewGloss.split("；").filter { it.isNotBlank() },
                primarySealKey = row.primarySealKey,
                primarySealPathD = row.primarySealKey?.let { glyphMap[it] },
                primaryTradForm = row.primaryTradForm,
                sourceTier = row.sourceTier,
                hasTextbookAlign = row.hasTextbookAlign,
                radical = row.radical,
                tradFormsLabel = row.tradForms
            )
        }

        LexiconUiState(
            items = summaries,
            query = rawQ,
            scope = scope,
            category = cat,
            counts = meta.counts,
            extraDictPack = meta.extraPack,
            isExtraDictInstalled = meta.isExtraInstalled,
            extraDictDownload = meta.extraStatus,
            recentSearches = meta.recentSearches,
            errorMessage = errorMsg,
            hasMore = hasMore,
            isLoadingMore = isLoadingMore
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LexiconUiState())

    fun loadNextPage() {
        if (!_hasMore.value || _isLoadingMore.value) return
        val currentRows = _pagedRows.value
        val key = activeFilterKey
        val gen = pageGeneration
        _isLoadingMore.value = true
        loadMoreJob?.cancel()
        loadMoreJob = viewModelScope.launch {
            try {
                val nextPage = studyRepository.searchLexicon(
                    query = key.first,
                    scope = key.second,
                    category = key.third,
                    limit = PAGE_SIZE,
                    offset = currentRows.size
                )
                if (gen == pageGeneration) {
                    val existingIds = currentRows.mapTo(HashSet(currentRows.size)) { it.entryId }
                    val uniqueAdded = nextPage.filter { existingIds.add(it.entryId) }
                    _pagedRows.value = if (uniqueAdded.isEmpty()) currentRows else currentRows + uniqueAdded
                    _hasMore.value = nextPage.size >= PAGE_SIZE
                }
            } finally {
                if (gen == pageGeneration) {
                    _isLoadingMore.value = false
                }
            }
        }
    }

    fun setQuery(value: String) {
        _query.value = value
    }

    fun setScope(scope: String) {
        _scope.value = scope
    }

    fun setCategory(value: String) {
        _category.value = value
    }

    fun recordCurrentQueryIfNeeded() {
        val clean = _query.value.trim()
        if (clean.isNotEmpty()) {
            viewModelScope.launch {
                preferences.recordSearchQuery(clean)
            }
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch {
            preferences.clearSearchHistory()
        }
    }

    fun installExtraDict() {
        val pack = _extraDictPack.value ?: return
        _errorMessage.value = null
        val useLocalDev = BuildConfig.DEBUG && packRepository.hasLocalDevPackAsset(pack.packId)
        PackDownloadWorker.enqueue(workManager, pack, useLocalDev, json)
    }

    fun uninstallExtraDict() {
        viewModelScope.launch {
            runCatching {
                packRepository.uninstallPack(EXTRA_DICT_PACK_ID)
            }.onFailure { err ->
                _errorMessage.value = err.message ?: "卸载扩展词典失败"
            }
        }
    }

    private data class MetaBundle(
        val counts: LexiconScopeCounts,
        val isExtraInstalled: Boolean,
        val extraPack: RegistryPackItem?,
        val extraStatus: PackDownloadStatus?,
        val recentSearches: List<String>,
        val coreSenseToEntry: Map<String, String>
    )

    companion object {
        const val EXTRA_DICT_PACK_ID = "extra-shuowen-dict-v1"
        const val PAGE_SIZE = 80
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
    private val ttsController: TtsController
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
                _uiState.value = EntryDetailUiState(loading = false)
                return@launch
            }
            val (entry, sentences) = details
            val sealMap = mutableMapOf<String, String>()
            for (b in entry.etymologyBranches) {
                val key = b.sealGlyphKey
                if (key != null) {
                    val pathD = studyRepository.getSealGlyphPathD(key)
                    if (pathD != null) sealMap[key] = pathD
                }
            }
            val initialSense = initialSenseId?.let { sid -> entry.senses.firstOrNull { it.senseId == sid } }
                ?: entry.senses.firstOrNull { it.textbookGlossAlign.isNotBlank() || it.pos != "字源" }
                ?: entry.senses.firstOrNull()
            val initialBranch = initialSense?.branchId
                ?: entry.etymologyBranches.firstOrNull()?.branchId
            val isBm = studyRepository.isBookmarked("entry", entryId)
            _uiState.value = _uiState.value.copy(
                loading = false,
                entry = entry,
                sentences = sentences,
                selectedBranchId = initialBranch,
                selectedSenseId = initialSense?.senseId,
                sealPathsByKey = sealMap,
                bookmarked = isBm
            )
        }
    }

    fun selectBranch(branchId: String) {
        val entry = _uiState.value.entry ?: return
        val firstSenseInBranch = entry.senses.firstOrNull {
            it.branchId == branchId && (it.textbookGlossAlign.isNotBlank() || it.pos != "字源")
        } ?: entry.senses.firstOrNull { it.branchId == branchId }
        _uiState.value = _uiState.value.copy(
            selectedBranchId = branchId,
            selectedSenseId = firstSenseInBranch?.senseId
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
