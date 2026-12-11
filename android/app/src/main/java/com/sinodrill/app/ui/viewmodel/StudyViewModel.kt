package com.sinodrill.app.ui.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sinodrill.app.core.fsrs.FsrsEngine
import com.sinodrill.app.core.fsrs.RatingMappingInput
import com.sinodrill.app.core.fsrs.RatingPreview
import com.sinodrill.app.core.model.ExerciseMode
import com.sinodrill.app.core.model.Wordbook
import com.sinodrill.app.core.quiz.BuiltQuestion
import com.sinodrill.app.core.quiz.QueuedStudyItem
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

data class StudyUiState(
    val loading: Boolean = true,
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
    val targetSealPathD: String? = null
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

    private val modeFilter: ExerciseMode? = when (modeArg) {
        "context_choice" -> ExerciseMode.CONTEXT_CHOICE
        "same_char_compare" -> ExerciseMode.SAME_CHAR_COMPARE
        "grammar_drill" -> ExerciseMode.GRAMMAR_DRILL
        else -> null
    }

    private val _uiState = MutableStateFlow(StudyUiState())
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

    private fun loadQueue() {
        viewModelScope.launch {
            _uiState.value = StudyUiState(loading = true)
            runCatching {
                studyRepository.loadSessionQueue(
                    wordbookId = wordbookArg?.takeIf { it.isNotBlank() },
                    modeFilter = modeFilter
                )
            }.onSuccess { result ->
                _uiState.value = StudyUiState(
                    loading = false,
                    wordbook = result.wordbook,
                    queue = result.stats.queue,
                    cursor = 0
                )
                loadQuestionAt(0)
            }.onFailure {
                _uiState.value = StudyUiState(loading = false)
            }
        }
    }

    private fun loadQuestionAt(index: Int) {
        val state = _uiState.value
        val wb = state.wordbook ?: return
        val item = state.queue.getOrNull(index)
        if (item == null) {
            _uiState.value = state.copy(question = null, cursor = index)
            return
        }

        viewModelScope.launch {
            ttsController.stop()
            resetTimer()
            val q = studyRepository.buildQuestionForItem(item, wb)
            val previews = studyRepository.getRatingPreviews(item.targetType, item.targetId)
            val bmTarget = when (q) {
                is BuiltQuestion.GrammarDrillQuestion -> "drill" to q.drill.drillId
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

            _uiState.value = _uiState.value.copy(
                cursor = index,
                question = q,
                selectedChoiceId = null,
                hasSubmitted = false,
                isCorrect = false,
                usedHint = false,
                hintVisible = false,
                hesitatedOrChanged = false,
                chosenRating = 3,
                ratingPreviews = previews,
                elapsedSeconds = 0,
                ttsFallbackNotice = null,
                bookmarked = isBm,
                targetSealKey = sealKey,
                targetSealTradForm = firstBranch?.tradForm ?: targetEntry?.char,
                targetSealPathD = sealPathD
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
        _uiState.value = state.copy(
            usedHint = true,
            showPinyin = true,
            hintVisible = !state.hintVisible
        )
    }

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
        val item = state.queue.getOrNull(state.cursor) ?: return
        val q = state.question ?: return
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
        is BuiltQuestion.GrammarDrillQuestion -> null
    }

    override fun onCleared() {
        ttsController.stop()
        super.onCleared()
    }
}
