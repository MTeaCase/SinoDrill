package com.sinodrill.app.ui.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.sinodrill.app.BuildConfig
import com.sinodrill.app.core.fsrs.FsrsEngine
import com.sinodrill.app.core.fsrs.RatingMappingInput
import com.sinodrill.app.core.fsrs.RatingPreview
import com.sinodrill.app.core.model.ExamScopePref
import com.sinodrill.app.core.model.ExerciseMode
import com.sinodrill.app.core.model.RegistryPackItem
import com.sinodrill.app.core.model.Wordbook
import com.sinodrill.app.core.quiz.BlankTileGradeResult
import com.sinodrill.app.core.quiz.BlindWriteGradeResult
import com.sinodrill.app.core.quiz.BuiltQuestion
import com.sinodrill.app.core.quiz.CultureEngine
import com.sinodrill.app.core.quiz.DictationEngine
import com.sinodrill.app.core.quiz.PunctuationEngine
import com.sinodrill.app.core.quiz.PunctuationGradeResult
import com.sinodrill.app.core.quiz.QueueBucket
import com.sinodrill.app.core.quiz.QueuedStudyItem
import com.sinodrill.app.core.quiz.QuizEngine
import com.sinodrill.app.core.quiz.TranslationEngine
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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import kotlin.random.Random

data class StudyUiState(
    val loading: Boolean = true,
    val studyCategory: String = "vocab", // "vocab" | "punctuation" | "dictation" | "translation" | "culture"
    val queueSource: String = "daily", // "daily" | "mistakes" | "bookmarks" | "warmup"
    val wordbook: Wordbook? = null,
    val activeWordbookStage: String = "senior",
    val queue: List<QueuedStudyItem> = emptyList(),
    val cursor: Int = 0,
    val question: BuiltQuestion? = null,
    val currentIsRetry: Boolean = false,
    val sessionDoneCount: Int = 0,
    val showPinyin: Boolean = true,
    val showFsrsRatingBar: Boolean = false,
    val usedHint: Boolean = false,
    val selectedChoiceId: String? = null,
    val hasSubmitted: Boolean = false,
    val hasAutoCommitted: Boolean = false,
    val isCorrect: Boolean = false,
    val hesitatedOrChanged: Boolean = false,
    val chosenRating: Int = 3,
    val ratingPreviews: Map<Int, RatingPreview> = emptyMap(),
    val elapsedSeconds: Int = 0,
    val ttsFallbackNotice: String? = null,
    val retryNotice: String? = null,
    val bookmarked: Boolean = false,
    val streakCount: Int = 0,
    val correctCount: Int = 0,
    val hintVisible: Boolean = false,
    val targetSealKey: String? = null,
    val targetSealTradForm: String? = null,
    val targetSealPathD: String? = null,
    val grammarFallbackNotice: String? = null,
    val punctRevealedClueCount: Int = 0,
    // v1.3.0 scope & extra-exam-v2 status
    val examScopes: Map<String, ExamScopePref> = emptyMap(),
    val extraExamV2Installed: Boolean = false,
    val extraExamV2Pack: RegistryPackItem? = null,
    val extraExamV2Status: PackDownloadStatus? = null,
    // Punctuation state
    val punctSubMode: String = "free",
    val punctSelectedBreaks: Set<Int> = emptySet(),
    val punctGrade: PunctuationGradeResult? = null,
    // Dictation state
    val dictGenreFilter: String = "all",
    val dictSubMode: String = "tiles",
    val dictActiveBlankIndex: Int = 0,
    val dictBlankAnswers: Map<Int, String> = emptyMap(),
    val dictBlankOptions: List<List<String>> = emptyList(),
    val dictBlindInput: String = "",
    val dictBlankGrade: BlankTileGradeResult? = null,
    val dictBlindGrade: BlindWriteGradeResult? = null,
    // v1.3.0 Translation state
    val transSubMode: String = "blanks", // "blanks" | "self_eval"
    val transActivePointIndex: Int = 0,
    val transHintPointIndex: Int = 0,
    val transPointAnswers: Map<Int, String> = emptyMap(),
    val transPointOptions: List<List<String>> = emptyList(),
    val transSelfEvalInput: String = "",
    val transSelfEvalRevealed: Boolean = false,
    val transSelfEvalChecked: Set<Int> = emptySet()
)

@HiltViewModel
class StudyViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val studyRepository: StudyRepository,
    private val packRepository: PackRepository,
    private val fsrsEngine: FsrsEngine,
    private val preferences: UserPreferencesRepository,
    private val workManager: WorkManager,
    private val json: Json,
    val ttsController: TtsController
) : ViewModel() {

    private val modeArg: String? = savedStateHandle["mode"]
    private val wordbookArg: String? = savedStateHandle["wordbookId"]
    private val queueSourceArg: String = savedStateHandle["queueSource"] ?: "daily"
    private val mistakeModeFilterArg: String? = savedStateHandle["mistakeModeFilter"]
    private val includeMixedModulesArg: Boolean = savedStateHandle["includeMixedModules"] ?: false
    private val warmupTargetIdsArg: String? = savedStateHandle["warmupTargetIds"]

    private var activeVocabFilter: ExerciseMode? = when (modeArg) {
        "context_choice" -> ExerciseMode.CONTEXT_CHOICE
        "same_char_compare" -> ExerciseMode.SAME_CHAR_COMPARE
        "grammar_drill" -> ExerciseMode.GRAMMAR_DRILL
        else -> null
    }

    private val initialCategory: String = when (modeArg) {
        "punctuation_drill" -> "punctuation"
        "dictation_drill" -> "dictation"
        "translation_drill" -> "translation"
        "culture_drill" -> "culture"
        else -> "vocab"
    }

    private val _uiState = MutableStateFlow(
        StudyUiState(
            studyCategory = initialCategory,
            queueSource = queueSourceArg
        )
    )
    val uiState: StateFlow<StudyUiState> = _uiState.asStateFlow()

    private var accumulatedActiveMs = 0L
    private var visibleSegmentStartMs: Long? = null
    private var isResumed = true
    private var loadQueueJob: Job? = null
    private var loadQuestionJob: Job? = null
    private val isAdvancing = AtomicBoolean(false)

    init {
        viewModelScope.launch {
            val pack = runCatching {
                packRepository.loadBundledRegistry().packs.firstOrNull { it.packId == "extra-exam-v2" }
            }.getOrNull()
            _uiState.value = _uiState.value.copy(extraExamV2Pack = pack)
        }
        viewModelScope.launch {
            packRepository.observeInstalledPacks().collectLatest { packs ->
                val wasInstalled = _uiState.value.extraExamV2Installed
                val installed = packs.any { it.packId == "extra-exam-v2" }
                _uiState.value = _uiState.value.copy(extraExamV2Installed = installed)
                if (!wasInstalled && installed && _uiState.value.studyCategory in listOf("translation", "culture")) {
                    loadQueue()
                }
            }
        }
        viewModelScope.launch {
            PackDownloadWorker.observeAllPackStatuses(workManager).collectLatest { statuses ->
                _uiState.value = _uiState.value.copy(extraExamV2Status = statuses["extra-exam-v2"])
            }
        }
        viewModelScope.launch {
            preferences.settingsFlow.collectLatest { settings ->
                val savedDictGenre = settings.examScopes[ExerciseMode.DICTATION_DRILL.wireValue]?.genre ?: "all"
                _uiState.value = _uiState.value.copy(
                    showFsrsRatingBar = settings.showFsrsRatingBar,
                    examScopes = settings.examScopes,
                    dictGenreFilter = savedDictGenre
                )
            }
        }
        loadQueue()
        viewModelScope.launch {
            ttsController.fallbackEvents.collect { evt ->
                _uiState.value = _uiState.value.copy(
                    showPinyin = true,
                    ttsFallbackNotice = evt.message
                )
            }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(500)
                val state = _uiState.value
                if (!state.hasSubmitted && state.question != null) {
                    _uiState.value = state.copy(elapsedSeconds = (currentElapsedMs() / 1000L).toInt())
                }
            }
        }
    }

    fun switchStudyCategory(category: String) {
        if (_uiState.value.queueSource != "daily") return
        if (category == _uiState.value.studyCategory) return
        if (category == "vocab" && modeArg in listOf("punctuation_drill", "dictation_drill", "translation_drill", "culture_drill")) {
            activeVocabFilter = null
        }
        _uiState.value = _uiState.value.copy(
            studyCategory = category,
            grammarFallbackNotice = null,
            retryNotice = null,
            sessionDoneCount = 0,
            correctCount = 0,
            streakCount = 0
        )
        loadQueue()
    }

    fun setExamScopeForMode(mode: ExerciseMode, pref: ExamScopePref) {
        viewModelScope.launch {
            preferences.setExamScope(mode.wireValue, pref)
            if (mode == ExerciseMode.DICTATION_DRILL && pref.genre != null) {
                _uiState.value = _uiState.value.copy(dictGenreFilter = pref.genre)
            }
            loadQueue()
        }
    }

    fun setDictationGenreFilter(genre: String) {
        if (_uiState.value.dictGenreFilter == genre) return
        val existingPref = _uiState.value.examScopes[ExerciseMode.DICTATION_DRILL.wireValue] ?: ExamScopePref()
        val updatedPref = existingPref.copy(genre = genre)
        _uiState.value = _uiState.value.copy(
            dictGenreFilter = genre,
            examScopes = _uiState.value.examScopes + (ExerciseMode.DICTATION_DRILL.wireValue to updatedPref)
        )
        viewModelScope.launch {
            preferences.setExamScope(ExerciseMode.DICTATION_DRILL.wireValue, updatedPref)
            if (_uiState.value.studyCategory == "dictation" && _uiState.value.queueSource == "daily") {
                loadQueue()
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

    private fun loadQueue() {
        val currentCat = _uiState.value.studyCategory
        val currentGenre = _uiState.value.dictGenreFilter
        loadQueueJob?.cancel()
        loadQuestionJob?.cancel()
        loadQueueJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                loading = true,
                question = null,
                cursor = 0
            )
            runCatching {
                val settings = preferences.getCurrentSettings()
                val activeStage = studyRepository.getWordbookSummaries()
                    .firstOrNull { it.wordbook.wordbookId == (wordbookArg ?: settings.activeWordbookId) }
                    ?.wordbook?.stage ?: "senior"
                _uiState.value = _uiState.value.copy(activeWordbookStage = activeStage)

                when (queueSourceArg) {
                    "mistakes" -> {
                        val items = studyRepository.loadMistakeRetestQueue(mistakeModeFilterArg)
                        Triple(null, items, null)
                    }
                    "bookmarks" -> {
                        val items = studyRepository.loadBookmarkDrillQueue()
                        Triple(null, items, null)
                    }
                    "warmup" -> {
                        val ids = warmupTargetIdsArg.orEmpty().split(',').map { it.trim() }.filter { it.isNotBlank() }
                        val targetMode = if (modeArg == "culture_drill") ExerciseMode.CULTURE_DRILL else ExerciseMode.CONTEXT_CHOICE
                        val items = ids.map { id ->
                            QueuedStudyItem(
                                targetType = if (targetMode == ExerciseMode.CULTURE_DRILL) "drill" else "sense",
                                targetId = id,
                                entryId = null,
                                bucket = QueueBucket.REVIEW,
                                mode = targetMode,
                                isRetry = true // Practice-only reinforcement; never alters tomorrow's scheduled review
                            )
                        }
                        Triple(null, items, null)
                    }
                    else -> {
                        when (currentCat) {
                            "punctuation" -> {
                                val stats = studyRepository.loadExamDrillQueue(ExerciseMode.PUNCTUATION_DRILL)
                                Triple(null, stats.queue, null)
                            }
                            "dictation" -> {
                                val stats = studyRepository.loadExamDrillQueue(
                                    ExerciseMode.DICTATION_DRILL,
                                    genreFilter = currentGenre.takeIf { it != "all" }
                                )
                                Triple(null, stats.queue, null)
                            }
                            "translation" -> {
                                val stats = studyRepository.loadExamDrillQueue(ExerciseMode.TRANSLATION_DRILL)
                                Triple(null, stats.queue, null)
                            }
                            "culture" -> {
                                val stats = studyRepository.loadExamDrillQueue(ExerciseMode.CULTURE_DRILL)
                                Triple(null, stats.queue, null)
                            }
                            else -> {
                                val res = studyRepository.loadSessionQueue(
                                    wordbookId = wordbookArg?.takeIf { it.isNotBlank() },
                                    modeFilter = activeVocabFilter,
                                    includeMixedModules = includeMixedModulesArg && modeArg == "mixed"
                                )
                                val notice = if (res.autoSwitchedToGrammarWordbook) {
                                    "已自动切换至虚词与句式专项库（${res.wordbook.title.substringBefore("（")}）"
                                } else {
                                    null
                                }
                                Triple(res.wordbook, res.stats.queue, notice)
                            }
                        }
                    }
                }
            }.onSuccess { (wb, items, notice) ->
                _uiState.value = _uiState.value.copy(
                    loading = false,
                    wordbook = wb,
                    activeWordbookStage = wb?.stage ?: _uiState.value.activeWordbookStage,
                    queue = items,
                    cursor = 0,
                    grammarFallbackNotice = notice
                )
                loadQuestionAt(0)
            }.onFailure {
                _uiState.value = _uiState.value.copy(loading = false, queue = emptyList(), question = null)
            }
        }
    }

    private fun loadQuestionAt(index: Int) {
        val state = _uiState.value
        val item = state.queue.getOrNull(index)
        if (item == null) {
            _uiState.value = state.copy(question = null, cursor = index)
            return
        }

        loadQuestionJob?.cancel()
        loadQuestionJob = viewModelScope.launch {
            ttsController.stop()
            resetTimer()
            val q = studyRepository.buildQuestionForItem(item, state.wordbook)
            val previews = studyRepository.getRatingPreviews(item.targetType, item.targetId)
            val bmTarget = when (q) {
                is BuiltQuestion.GrammarDrillQuestion -> "drill" to q.drill.drillId
                is BuiltQuestion.PunctuationDrillQuestion -> "drill" to q.drill.drillId
                is BuiltQuestion.DictationDrillQuestion -> "drill" to q.drill.drillId
                is BuiltQuestion.TranslationDrillQuestion -> "drill" to q.drill.drillId
                is BuiltQuestion.CultureDrillQuestion -> "drill" to q.drill.drillId
                is BuiltQuestion.ContextChoice -> "entry" to q.entry.entryId
                is BuiltQuestion.SameCharCompare4Choice -> "entry" to q.entry.entryId
                is BuiltQuestion.SameCharCompareBinary -> "entry" to q.entry.entryId
                null -> null
            }
            val isBm = bmTarget?.let { studyRepository.isBookmarked(it.first, it.second) } ?: false
            val targetEntry = when (q) {
                is BuiltQuestion.ContextChoice -> q.entry
                is BuiltQuestion.SameCharCompare4Choice -> q.entry
                is BuiltQuestion.SameCharCompareBinary -> q.entry
                else -> null
            }
            val firstBranch = targetEntry?.etymologyBranches?.firstOrNull()
            val sealKey = firstBranch?.sealGlyphKey
            val sealPathD = sealKey?.let { studyRepository.getSealGlyphPathD(it) }

            val dictOptions = if (q is BuiltQuestion.DictationDrillQuestion) {
                q.drill.errorProneBlanks.mapIndexed { idx, blank ->
                    val seed = QuizEngine.deterministicHash("${q.drill.drillId}:$idx").toInt()
                    (listOf(blank.char) + blank.distractors).shuffled(Random(seed))
                }
            } else {
                emptyList()
            }

            val transOptions = if (q is BuiltQuestion.TranslationDrillQuestion) {
                q.drill.scoringPoints.mapIndexed { idx, sp ->
                    val seed = QuizEngine.deterministicHash("${q.drill.drillId}:sp:$idx").toInt()
                    (listOf(sp.correctTranslation) + sp.distractors).shuffled(Random(seed))
                }
            } else {
                emptyList()
            }

            _uiState.value = _uiState.value.copy(
                cursor = index,
                question = q,
                currentIsRetry = item.isRetry,
                selectedChoiceId = null,
                hasSubmitted = false,
                hasAutoCommitted = false,
                isCorrect = false,
                usedHint = false,
                hintVisible = false,
                retryNotice = null,
                punctRevealedClueCount = 0,
                hesitatedOrChanged = false,
                chosenRating = 3,
                ratingPreviews = previews,
                elapsedSeconds = 0,
                ttsFallbackNotice = null,
                bookmarked = isBm,
                targetSealKey = sealKey,
                targetSealTradForm = firstBranch?.tradForm ?: targetEntry?.char,
                targetSealPathD = sealPathD,
                punctSubMode = if (q is BuiltQuestion.PunctuationDrillQuestion && state.punctSubMode == "slots" && q.drill.candidateSlots.isEmpty()) {
                    "free"
                } else {
                    state.punctSubMode
                },
                punctSelectedBreaks = emptySet(),
                punctGrade = null,
                dictActiveBlankIndex = 0,
                dictBlankAnswers = emptyMap(),
                dictBlankOptions = dictOptions,
                dictBlindInput = "",
                dictBlankGrade = null,
                dictBlindGrade = null,
                transActivePointIndex = 0,
                transHintPointIndex = 0,
                transPointAnswers = emptyMap(),
                transPointOptions = transOptions,
                transSelfEvalInput = "",
                transSelfEvalRevealed = false,
                transSelfEvalChecked = emptySet()
            )

            val settings = preferences.getCurrentSettings()
            if (settings.autoPlayTts && q != null) {
                when (q) {
                    is BuiltQuestion.ContextChoice ->
                        speakSentence(q.sentence.text, q.sentence.ttsText, q.sentence.audioKey)
                    is BuiltQuestion.GrammarDrillQuestion ->
                        speakSentence(q.drill.promptSentence, q.drill.ttsText, q.drill.audioKey)
                    else -> Unit
                }
            }
        }
    }

    fun onLifecycleVisibilityChanged(resumed: Boolean) {
        isResumed = resumed
        val now = System.currentTimeMillis()
        if (resumed) {
            if (visibleSegmentStartMs == null && !_uiState.value.hasSubmitted) {
                visibleSegmentStartMs = now
            }
        } else {
            visibleSegmentStartMs?.let { start ->
                accumulatedActiveMs += (now - start).coerceAtLeast(0L)
            }
            visibleSegmentStartMs = null
        }
    }

    private fun resetTimer() {
        accumulatedActiveMs = 0L
        visibleSegmentStartMs = if (isResumed) System.currentTimeMillis() else null
    }

    private fun currentElapsedMs(): Long {
        val running = visibleSegmentStartMs?.let { System.currentTimeMillis() - it } ?: 0L
        return (accumulatedActiveMs + running).coerceIn(0L, 60_000L)
    }

    fun togglePinyin() {
        _uiState.value = _uiState.value.copy(showPinyin = !_uiState.value.showPinyin)
    }

    fun requestHint() {
        val state = _uiState.value
        if (state.hasSubmitted) return
        val q = state.question
        if (q is BuiltQuestion.PunctuationDrillQuestion) {
            val totalClues = q.drill.clueSpans.size
            if (totalClues == 0) {
                _uiState.value = state.copy(hintVisible = !state.hintVisible)
                return
            }
            val nextCount = (state.punctRevealedClueCount + 1).coerceAtMost(totalClues)
            val penalized = PunctuationEngine.shouldPenalizeHint(totalClues, nextCount)
            _uiState.value = state.copy(
                punctRevealedClueCount = nextCount,
                hintVisible = true,
                usedHint = state.usedHint || penalized
            )
            return
        }
        if (q is BuiltQuestion.TranslationDrillQuestion) {
            val firstUnanswered = q.drill.scoringPoints.indices.firstOrNull { it !in state.transPointAnswers } ?: 0
            _uiState.value = state.copy(
                transHintPointIndex = firstUnanswered,
                usedHint = true,
                hintVisible = true
            )
            return
        }
        _uiState.value = state.copy(
            usedHint = true,
            hintVisible = true
        )
    }

    // --- Punctuation Mode 4 Actions ---

    fun setPunctuationSubMode(subMode: String) {
        if (_uiState.value.hasSubmitted) return
        _uiState.value = _uiState.value.copy(punctSubMode = subMode, punctSelectedBreaks = emptySet())
    }

    fun togglePunctuationBreak(breakIndex: Int) {
        val state = _uiState.value
        if (state.hasSubmitted) return
        val next = if (breakIndex in state.punctSelectedBreaks) {
            state.punctSelectedBreaks - breakIndex
        } else {
            state.punctSelectedBreaks + breakIndex
        }
        _uiState.value = state.copy(punctSelectedBreaks = next)
    }

    fun submitPunctuation() {
        val state = _uiState.value
        val q = state.question as? BuiltQuestion.PunctuationDrillQuestion ?: return
        if (state.hasSubmitted) return
        val elapsedMs = currentElapsedMs()
        visibleSegmentStartMs = null

        val grade = PunctuationEngine.grade(
            rawText = q.drill.rawText,
            breakIndices = q.drill.breakIndices,
            acceptableExtraBreaks = q.drill.acceptableExtraBreaks,
            userBreaks = state.punctSelectedBreaks.sorted(),
            usedHint = state.usedHint,
            elapsedMs = elapsedMs
        )
        finalizeSubmission(isCorrect = grade.isCorrect, recommendedRating = grade.recommendedRating, elapsedMs = elapsedMs) {
            it.copy(punctGrade = grade)
        }
    }

    // --- Dictation Mode 5 Actions ---

    fun setDictationSubMode(subMode: String) {
        if (_uiState.value.hasSubmitted) return
        _uiState.value = _uiState.value.copy(
            dictSubMode = subMode,
            dictActiveBlankIndex = 0,
            dictBlankAnswers = emptyMap(),
            dictBlindInput = ""
        )
    }

    fun selectDictationBlankIndex(index: Int) {
        if (_uiState.value.hasSubmitted) return
        _uiState.value = _uiState.value.copy(dictActiveBlankIndex = index)
    }

    fun pickDictationBlankOption(optionChar: String) {
        val state = _uiState.value
        val q = state.question as? BuiltQuestion.DictationDrillQuestion ?: return
        if (state.hasSubmitted) return
        val blanks = q.drill.errorProneBlanks
        val activeIdx = state.dictActiveBlankIndex.coerceIn(0, (blanks.size - 1).coerceAtLeast(0))
        val prevAnswer = state.dictBlankAnswers[activeIdx]
        val changed = prevAnswer != null && prevAnswer != optionChar
        val nextAnswers = state.dictBlankAnswers + (activeIdx to optionChar)
        val nextEmpty = (0 until blanks.size).firstOrNull { it !in nextAnswers }
        _uiState.value = state.copy(
            dictBlankAnswers = nextAnswers,
            dictActiveBlankIndex = nextEmpty ?: activeIdx,
            hesitatedOrChanged = state.hesitatedOrChanged || changed
        )
    }

    fun updateDictationBlindInput(text: String) {
        if (_uiState.value.hasSubmitted) return
        _uiState.value = _uiState.value.copy(dictBlindInput = text)
    }

    fun submitDictation() {
        val state = _uiState.value
        val q = state.question as? BuiltQuestion.DictationDrillQuestion ?: return
        if (state.hasSubmitted) return
        val elapsedMs = currentElapsedMs()
        visibleSegmentStartMs = null

        if (state.dictSubMode == "tiles") {
            val blanks = q.drill.errorProneBlanks
            val wrongCount = blanks.indices.count { idx -> state.dictBlankAnswers[idx] != blanks[idx].char }
            val res = DictationEngine.gradeBlankTiles(blanks.size, wrongCount, state.usedHint, elapsedMs)
            finalizeSubmission(res.isCorrect, res.recommendedRating, elapsedMs) { it.copy(dictBlankGrade = res) }
        } else {
            val res = DictationEngine.gradeBlindWrite(q.drill.quoteText, q.drill.errorProneBlanks, state.dictBlindInput, state.usedHint, elapsedMs)
            finalizeSubmission(res.isCorrect, res.recommendedRating, elapsedMs) { it.copy(dictBlindGrade = res) }
        }
    }

    // --- Translation Mode 6 Actions ---

    fun setTranslationSubMode(subMode: String) {
        if (_uiState.value.hasSubmitted) return
        _uiState.value = _uiState.value.copy(
            transSubMode = subMode,
            transActivePointIndex = 0,
            transPointAnswers = emptyMap(),
            transSelfEvalInput = "",
            transSelfEvalRevealed = false,
            transSelfEvalChecked = emptySet()
        )
    }

    fun selectTranslationPointIndex(idx: Int) {
        if (_uiState.value.hasSubmitted) return
        _uiState.value = _uiState.value.copy(transActivePointIndex = idx)
    }

    fun pickTranslationPointOption(idx: Int, text: String) {
        val state = _uiState.value
        val q = state.question as? BuiltQuestion.TranslationDrillQuestion ?: return
        if (state.hasSubmitted) return
        val next = state.transPointAnswers + (idx to text)
        val nextEmpty = q.drill.scoringPoints.indices.firstOrNull { it !in next }
        _uiState.value = state.copy(
            transPointAnswers = next,
            transActivePointIndex = nextEmpty ?: idx
        )
    }

    fun updateTranslationSelfEvalInput(text: String) {
        if (_uiState.value.hasSubmitted) return
        _uiState.value = _uiState.value.copy(transSelfEvalInput = text)
    }

    fun revealTranslationSelfEval() {
        _uiState.value = _uiState.value.copy(transSelfEvalRevealed = true)
    }

    fun toggleTranslationSelfEvalCheck(idx: Int) {
        if (_uiState.value.hasSubmitted) return
        val cur = _uiState.value.transSelfEvalChecked
        _uiState.value = _uiState.value.copy(
            transSelfEvalChecked = if (idx in cur) cur - idx else cur + idx
        )
    }

    fun submitTranslation() {
        val state = _uiState.value
        val q = state.question as? BuiltQuestion.TranslationDrillQuestion ?: return
        if (state.hasSubmitted) return
        val elapsedMs = currentElapsedMs()
        visibleSegmentStartMs = null

        val grade = if (state.transSubMode == "blanks") {
            val points = q.drill.scoringPoints
            val wrong = points.indices.count { i -> state.transPointAnswers[i] != points[i].correctTranslation }
            TranslationEngine.gradeBlanks(points.size, wrong, state.usedHint, elapsedMs)
        } else {
            val totalChecklist = q.drill.scoringPoints.size + 1
            TranslationEngine.gradeSelfEval(totalChecklist, state.transSelfEvalChecked.size, state.usedHint, elapsedMs)
        }
        finalizeSubmission(grade.isCorrect, grade.recommendedRating, elapsedMs) { it }
    }

    // --- Vocab / Grammar / Culture Actions ---

    fun submitChoice(choiceId: String, correct: Boolean, markedEasy: Boolean = false) {
        val state = _uiState.value
        if (state.hasSubmitted) return
        val elapsedMs = currentElapsedMs()
        visibleSegmentStartMs = null

        val autoRating = if (state.question is BuiltQuestion.CultureDrillQuestion) {
            CultureEngine.grade(correct, state.usedHint, elapsedMs).recommendedRating
        } else {
            fsrsEngine.mapResponseToRating(
                RatingMappingInput(
                    correct = correct,
                    usedHint = state.usedHint,
                    hesitatedOrChanged = state.hesitatedOrChanged,
                    elapsedMs = elapsedMs,
                    markedEasy = markedEasy
                )
            )
        }
        finalizeSubmission(correct, autoRating, elapsedMs) { it.copy(selectedChoiceId = choiceId) }
    }

    private fun finalizeSubmission(
        isCorrect: Boolean,
        recommendedRating: Int,
        elapsedMs: Long,
        extraTransform: (StudyUiState) -> StudyUiState
    ) {
        val state = _uiState.value
        val item = state.queue.getOrNull(state.cursor)
        val q = state.question
        val autoCommit = !state.showFsrsRatingBar && item != null && q != null
        val shouldRequeue = if (!state.showFsrsRatingBar && item != null && q != null) {
            fsrsEngine.shouldRequeueAndLog(recommendedRating, item.isRetry).first
        } else {
            false
        }
        val nextQueue = if (shouldRequeue && item != null) state.queue + item.copy(isRetry = true) else state.queue
        val retryNote = if (autoCommit && shouldRequeue) "已安排明天复习，本轮稍后再巩固一次" else null

        _uiState.value = extraTransform(
            state.copy(
                hasSubmitted = true,
                hasAutoCommitted = autoCommit,
                isCorrect = isCorrect,
                chosenRating = recommendedRating,
                queue = nextQueue,
                retryNotice = retryNote,
                streakCount = if (isCorrect) state.streakCount + 1 else 0,
                correctCount = if (isCorrect) state.correctCount + 1 else state.correctCount
            )
        )

        if (!state.showFsrsRatingBar && item != null && q != null) {
            viewModelScope.launch {
                studyRepository.commitReview(
                    targetType = item.targetType,
                    targetId = item.targetId,
                    exerciseMode = item.mode,
                    sentenceId = extractSentenceId(q),
                    rating = recommendedRating,
                    responseMs = elapsedMs,
                    usedHint = state.usedHint,
                    isCorrect = isCorrect,
                    isRetry = item.isRetry
                )
            }
        }
    }

    fun overrideRating(rating: Int) {
        if (!_uiState.value.hasSubmitted) return
        _uiState.value = _uiState.value.copy(chosenRating = rating.coerceIn(1, 4))
    }

    fun quickEasyAndAdvance() {
        val state = _uiState.value
        if (state.queueSource == "mistakes") return
        val item = state.queue.getOrNull(state.cursor) ?: return
        val q = state.question ?: return
        if (q is BuiltQuestion.PunctuationDrillQuestion ||
            q is BuiltQuestion.DictationDrillQuestion ||
            q is BuiltQuestion.TranslationDrillQuestion ||
            q is BuiltQuestion.CultureDrillQuestion
        ) return
        val elapsedMs = currentElapsedMs()
        if (!isAdvancing.compareAndSet(false, true)) return

        viewModelScope.launch {
            try {
                studyRepository.commitReview(
                    targetType = item.targetType,
                    targetId = item.targetId,
                    exerciseMode = item.mode,
                    sentenceId = extractSentenceId(q),
                    rating = 4,
                    responseMs = elapsedMs,
                    usedHint = false,
                    isCorrect = true,
                    isRetry = item.isRetry
                )
                val nextIdx = state.cursor + 1
                _uiState.value = _uiState.value.copy(
                    sessionDoneCount = state.sessionDoneCount + 1,
                    streakCount = state.streakCount + 1,
                    correctCount = state.correctCount + 1
                )
                loadQuestionAt(nextIdx)
            } finally {
                isAdvancing.set(false)
            }
        }
    }

    fun commitAndNext() {
        val state = _uiState.value
        val item = state.queue.getOrNull(state.cursor) ?: return
        val q = state.question ?: return
        if (!state.hasSubmitted) return
        if (!isAdvancing.compareAndSet(false, true)) return

        viewModelScope.launch {
            try {
                if (!state.hasAutoCommitted) {
                    val (shouldRequeue, _) = fsrsEngine.shouldRequeueAndLog(state.chosenRating, item.isRetry)
                    if (shouldRequeue) {
                        _uiState.value = _uiState.value.copy(queue = _uiState.value.queue + item.copy(isRetry = true))
                    }
                    studyRepository.commitReview(
                        targetType = item.targetType,
                        targetId = item.targetId,
                        exerciseMode = item.mode,
                        sentenceId = extractSentenceId(q),
                        rating = state.chosenRating,
                        responseMs = currentElapsedMs(),
                        usedHint = state.usedHint,
                        isCorrect = state.isCorrect,
                        isRetry = item.isRetry
                    )
                }
                val nextIdx = state.cursor + 1
                _uiState.value = _uiState.value.copy(sessionDoneCount = state.sessionDoneCount + 1)
                loadQuestionAt(nextIdx)
            } finally {
                isAdvancing.set(false)
            }
        }
    }

    fun toggleBookmark() {
        val q = _uiState.value.question ?: return
        val (type, id) = when (q) {
            is BuiltQuestion.GrammarDrillQuestion -> "drill" to q.drill.drillId
            is BuiltQuestion.PunctuationDrillQuestion -> "drill" to q.drill.drillId
            is BuiltQuestion.DictationDrillQuestion -> "drill" to q.drill.drillId
            is BuiltQuestion.TranslationDrillQuestion -> "drill" to q.drill.drillId
            is BuiltQuestion.CultureDrillQuestion -> "drill" to q.drill.drillId
            is BuiltQuestion.ContextChoice -> "entry" to q.entry.entryId
            is BuiltQuestion.SameCharCompare4Choice -> "entry" to q.entry.entryId
            is BuiltQuestion.SameCharCompareBinary -> "entry" to q.entry.entryId
        }
        viewModelScope.launch {
            val nowBookmarked = studyRepository.toggleBookmark(type, id)
            _uiState.value = _uiState.value.copy(bookmarked = nowBookmarked)
        }
    }

    fun speakSentence(text: String, ttsText: String, audioKey: String) {
        viewModelScope.launch {
            val rate = preferences.getCurrentSettings().ttsRate
            val result = ttsController.speak(text, ttsText, audioKey, rate)
            if (result is TtsSelectionResult.VisualPinyinFallback) {
                _uiState.value = _uiState.value.copy(
                    showPinyin = true,
                    ttsFallbackNotice = "当前设备未安装中文语音包，已展开重点注音"
                )
            }
        }
    }

    fun dismissTtsNotice() {
        _uiState.value = _uiState.value.copy(ttsFallbackNotice = null)
    }

    private fun extractSentenceId(q: BuiltQuestion): String? = when (q) {
        is BuiltQuestion.ContextChoice -> q.sentence.sentenceId
        is BuiltQuestion.SameCharCompare4Choice -> q.stemSentence.sentenceId
        is BuiltQuestion.SameCharCompareBinary -> q.sentenceA.sentenceId
        is BuiltQuestion.GrammarDrillQuestion,
        is BuiltQuestion.PunctuationDrillQuestion,
        is BuiltQuestion.DictationDrillQuestion,
        is BuiltQuestion.TranslationDrillQuestion,
        is BuiltQuestion.CultureDrillQuestion -> null
    }

    override fun onCleared() {
        ttsController.stop()
        super.onCleared()
    }
}
