package com.sinodrill.app.ui.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sinodrill.app.core.fsrs.FsrsEngine
import com.sinodrill.app.core.fsrs.RatingMappingInput
import com.sinodrill.app.core.fsrs.RatingPreview
import com.sinodrill.app.core.model.ExerciseMode
import com.sinodrill.app.core.model.Wordbook
import com.sinodrill.app.core.quiz.BlankTileGradeResult
import com.sinodrill.app.core.quiz.BlindWriteGradeResult
import com.sinodrill.app.core.quiz.BuiltQuestion
import com.sinodrill.app.core.quiz.DictationEngine
import com.sinodrill.app.core.quiz.PunctuationEngine
import com.sinodrill.app.core.quiz.PunctuationGradeResult
import com.sinodrill.app.core.quiz.QueuedStudyItem
import com.sinodrill.app.core.quiz.QuizEngine
import com.sinodrill.app.core.tts.TtsController
import com.sinodrill.app.core.tts.TtsSelectionResult
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import com.sinodrill.app.data.study.StudyRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.random.Random

data class StudyUiState(
    val loading: Boolean = true,
    val studyCategory: String = "vocab", // "vocab" | "punctuation" | "dictation"
    val queueSource: String = "daily", // "daily" | "mistakes" | "bookmarks"
    val wordbook: Wordbook? = null,
    val queue: List<QueuedStudyItem> = emptyList(),
    val cursor: Int = 0,
    val question: BuiltQuestion? = null,
    val sessionDoneCount: Int = 0,
    val showPinyin: Boolean = true,
    val usedHint: Boolean = false,
    val selectedChoiceId: String? = null,
    val hasSubmitted: Boolean = false,
    val isCorrect: Boolean = false,
    val hesitatedOrChanged: Boolean = false,
    val chosenRating: Int = 3,
    val ratingPreviews: Map<Int, RatingPreview> = emptyMap(),
    val elapsedSeconds: Int = 0,
    val ttsFallbackNotice: String? = null,
    val bookmarked: Boolean = false,
    val streakCount: Int = 0,
    val correctCount: Int = 0,
    val hintVisible: Boolean = false,
    val targetSealKey: String? = null,
    val targetSealTradForm: String? = null,
    val targetSealPathD: String? = null,
    // v1.2.1 fallback & progressive hint state
    val grammarFallbackNotice: String? = null,
    val punctRevealedClueCount: Int = 0,
    // v1.2 Punctuation state
    val punctSubMode: String = "free", // "free" | "slots"
    val punctSelectedBreaks: Set<Int> = emptySet(),
    val punctGrade: PunctuationGradeResult? = null,
    // v1.2 Dictation state
    val dictGenreFilter: String = "all", // "all" | "prose" | "poetry"
    val dictSubMode: String = "tiles", // "tiles" | "blind"
    val dictActiveBlankIndex: Int = 0,
    val dictBlankAnswers: Map<Int, String> = emptyMap(),
    val dictBlankOptions: List<List<String>> = emptyList(),
    val dictBlindInput: String = "",
    val dictBlankGrade: BlankTileGradeResult? = null,
    val dictBlindGrade: BlindWriteGradeResult? = null
)

@HiltViewModel
class StudyViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val studyRepository: StudyRepository,
    private val fsrsEngine: FsrsEngine,
    private val preferences: UserPreferencesRepository,
    val ttsController: TtsController
) : ViewModel() {

    private val modeArg: String? = savedStateHandle["mode"]
    private val wordbookArg: String? = savedStateHandle["wordbookId"]
    private val queueSourceArg: String = savedStateHandle["queueSource"] ?: "daily"
    private val mistakeModeFilterArg: String? = savedStateHandle["mistakeModeFilter"]

    private var activeVocabFilter: ExerciseMode? = when (modeArg) {
        "context_choice" -> ExerciseMode.CONTEXT_CHOICE
        "same_char_compare" -> ExerciseMode.SAME_CHAR_COMPARE
        "grammar_drill" -> ExerciseMode.GRAMMAR_DRILL
        else -> null
    }

    private val initialCategory: String = when {
        modeArg == "punctuation_drill" -> "punctuation"
        modeArg == "dictation_drill" -> "dictation"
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

    init {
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
        if (category == "vocab" && (modeArg == "punctuation_drill" || modeArg == "dictation_drill")) {
            activeVocabFilter = null
        }
        _uiState.value = _uiState.value.copy(
            studyCategory = category,
            grammarFallbackNotice = null,
            sessionDoneCount = 0,
            correctCount = 0,
            streakCount = 0
        )
        loadQueue()
    }

    fun setDictationGenreFilter(genre: String) {
        if (_uiState.value.dictGenreFilter == genre) return
        _uiState.value = _uiState.value.copy(dictGenreFilter = genre)
        if (_uiState.value.studyCategory == "dictation" && _uiState.value.queueSource == "daily") {
            loadQueue()
        }
    }

    private fun loadQueue() {
        val currentCat = _uiState.value.studyCategory
        val currentGenre = _uiState.value.dictGenreFilter
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                loading = true,
                question = null,
                cursor = 0
            )
            runCatching {
                when (queueSourceArg) {
                    "mistakes" -> {
                        val items = studyRepository.loadMistakeRetestQueue(mistakeModeFilterArg)
                        null to items
                    }
                    "bookmarks" -> {
                        val items = studyRepository.loadBookmarkDrillQueue()
                        null to items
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
                                    genreFilter = currentGenre
                                )
                                Triple(null, stats.queue, null)
                            }
                            else -> {
                                val res = studyRepository.loadSessionQueue(
                                    wordbookId = wordbookArg?.takeIf { it.isNotBlank() },
                                    modeFilter = activeVocabFilter
                                )
                                val notice = if (res.autoSwitchedToGrammarWordbook) {
                                    "已自动切换至虚词与语法专项库（${res.wordbook.title.substringBefore("（")}）"
                                } else {
                                    null
                                }
                                Triple(res.wordbook, res.stats.queue, notice)
                            }
                        }
                    }
                }
            }.onSuccess { result ->
                val wb: Wordbook?
                val items: List<QueuedStudyItem>
                val notice: String?
                when (result) {
                    is Triple<*, *, *> -> {
                        @Suppress("UNCHECKED_CAST")
                        wb = result.first as Wordbook?
                        @Suppress("UNCHECKED_CAST")
                        items = result.second as List<QueuedStudyItem>
                        notice = result.third as String?
                    }
                    is Pair<*, *> -> {
                        @Suppress("UNCHECKED_CAST")
                        wb = result.first as Wordbook?
                        @Suppress("UNCHECKED_CAST")
                        items = result.second as List<QueuedStudyItem>
                        notice = null
                    }
                    else -> {
                        wb = null
                        items = emptyList()
                        notice = null
                    }
                }
                _uiState.value = _uiState.value.copy(
                    loading = false,
                    wordbook = wb,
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

        viewModelScope.launch {
            ttsController.stop()
            resetTimer()
            val q = studyRepository.buildQuestionForItem(item, state.wordbook)
            val previews = studyRepository.getRatingPreviews(item.targetType, item.targetId)
            val bmTarget = when (q) {
                is BuiltQuestion.GrammarDrillQuestion -> "drill" to q.drill.drillId
                is BuiltQuestion.PunctuationDrillQuestion -> "drill" to q.drill.drillId
                is BuiltQuestion.DictationDrillQuestion -> "drill" to q.drill.drillId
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

            _uiState.value = _uiState.value.copy(
                cursor = index,
                question = q,
                selectedChoiceId = null,
                hasSubmitted = false,
                isCorrect = false,
                usedHint = false,
                hintVisible = false,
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
                dictBlindGrade = null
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
        _uiState.value = state.copy(
            usedHint = true,
            hintVisible = true
        )
    }

    // --- Punctuation Mode 4 Actions ---

    fun setPunctuationSubMode(subMode: String) {
        if (_uiState.value.hasSubmitted) return
        _uiState.value = _uiState.value.copy(
            punctSubMode = subMode,
            punctSelectedBreaks = emptySet()
        )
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
        _uiState.value = state.copy(
            hasSubmitted = true,
            isCorrect = grade.isCorrect,
            chosenRating = grade.recommendedRating,
            punctGrade = grade,
            streakCount = if (grade.isCorrect) state.streakCount + 1 else 0,
            correctCount = if (grade.isCorrect) state.correctCount + 1 else state.correctCount
        )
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

        // Advance active pointer to first unfilled blank if any remain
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
            val wrongCount = blanks.indices.count { idx ->
                state.dictBlankAnswers[idx] != blanks[idx].char
            }
            val res = DictationEngine.gradeBlankTiles(
                totalBlanks = blanks.size,
                wrongBlankCount = wrongCount,
                usedHint = state.usedHint,
                elapsedMs = elapsedMs
            )
            _uiState.value = state.copy(
                hasSubmitted = true,
                isCorrect = res.isCorrect,
                chosenRating = res.recommendedRating,
                dictBlankGrade = res,
                streakCount = if (res.isCorrect) state.streakCount + 1 else 0,
                correctCount = if (res.isCorrect) state.correctCount + 1 else state.correctCount
            )
        } else {
            val res = DictationEngine.gradeBlindWrite(
                quoteText = q.drill.quoteText,
                errorProneBlanks = q.drill.errorProneBlanks,
                userInput = state.dictBlindInput,
                usedHint = state.usedHint,
                elapsedMs = elapsedMs
            )
            _uiState.value = state.copy(
                hasSubmitted = true,
                isCorrect = res.isCorrect,
                chosenRating = res.recommendedRating,
                dictBlindGrade = res,
                streakCount = if (res.isCorrect) state.streakCount + 1 else 0,
                correctCount = if (res.isCorrect) state.correctCount + 1 else state.correctCount
            )
        }
    }

    // --- Vocab / Grammar Actions ---

    fun submitChoice(choiceId: String, correct: Boolean, markedEasy: Boolean = false) {
        val state = _uiState.value
        if (state.hasSubmitted) return
        val elapsedMs = currentElapsedMs()
        visibleSegmentStartMs = null

        val autoRating = fsrsEngine.mapResponseToRating(
            RatingMappingInput(
                correct = correct,
                usedHint = state.usedHint,
                hesitatedOrChanged = state.hesitatedOrChanged,
                elapsedMs = elapsedMs,
                markedEasy = markedEasy
            )
        )
        _uiState.value = state.copy(
            selectedChoiceId = choiceId,
            hasSubmitted = true,
            isCorrect = correct,
            chosenRating = autoRating,
            streakCount = if (correct) state.streakCount + 1 else 0,
            correctCount = if (correct) state.correctCount + 1 else state.correctCount
        )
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
        if (q is BuiltQuestion.PunctuationDrillQuestion || q is BuiltQuestion.DictationDrillQuestion) return
        val elapsedMs = currentElapsedMs()

        viewModelScope.launch {
            studyRepository.commitReview(
                targetType = item.targetType,
                targetId = item.targetId,
                exerciseMode = item.mode,
                sentenceId = extractSentenceId(q),
                rating = 4,
                responseMs = elapsedMs,
                usedHint = false,
                isCorrect = true
            )
            val nextIdx = state.cursor + 1
            _uiState.value = _uiState.value.copy(
                sessionDoneCount = state.sessionDoneCount + 1,
                streakCount = state.streakCount + 1,
                correctCount = state.correctCount + 1
            )
            loadQuestionAt(nextIdx)
        }
    }

    fun commitAndNext() {
        val state = _uiState.value
        val item = state.queue.getOrNull(state.cursor) ?: return
        val q = state.question ?: return
        if (!state.hasSubmitted) return

        viewModelScope.launch {
            studyRepository.commitReview(
                targetType = item.targetType,
                targetId = item.targetId,
                exerciseMode = item.mode,
                sentenceId = extractSentenceId(q),
                rating = state.chosenRating,
                responseMs = currentElapsedMs(),
                usedHint = state.usedHint,
                isCorrect = state.isCorrect
            )
            val nextIdx = state.cursor + 1
            _uiState.value = _uiState.value.copy(sessionDoneCount = state.sessionDoneCount + 1)
            loadQuestionAt(nextIdx)
        }
    }

    fun toggleBookmark() {
        val q = _uiState.value.question ?: return
        val (type, id) = when (q) {
            is BuiltQuestion.GrammarDrillQuestion -> "drill" to q.drill.drillId
            is BuiltQuestion.PunctuationDrillQuestion -> "drill" to q.drill.drillId
            is BuiltQuestion.DictationDrillQuestion -> "drill" to q.drill.drillId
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
        is BuiltQuestion.DictationDrillQuestion -> null
    }

    override fun onCleared() {
        ttsController.stop()
        super.onCleared()
    }
}
