package com.sinodrill.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sinodrill.app.core.fsrs.FsrsEngine
import com.sinodrill.app.core.model.ExerciseMode
import com.sinodrill.app.core.model.FsrsCardState
import com.sinodrill.app.core.quiz.ExamCountdown
import com.sinodrill.app.core.quiz.ExamCountdownResult
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import com.sinodrill.app.data.study.SessionLoadResult
import com.sinodrill.app.data.study.StudyRepository
import com.sinodrill.app.data.study.WordbookSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

data class DashboardUiState(
    val loading: Boolean = true,
    val activeSummary: WordbookSummary? = null,
    val dueCount: Int = 0,
    val newCount: Int = 0,
    val todayDone: Int = 0,
    val totalSessionCount: Int = 0,
    val installedPassagesCount: Int = 0,
    val totalReviewLogsCount: Int = 0,
    val activeMistakeCount: Int = 0,
    val punctDrillsCount: Int = 0,
    val punctTodayPending: Int = 0,
    val punctMasteredCount: Int = 0,
    val dictationDrillsCount: Int = 0,
    val dictTodayPending: Int = 0,
    val dictMasteredCount: Int = 0,
    val examLabel: String? = null,
    val examCountdown: ExamCountdownResult? = null
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val studyRepository: StudyRepository,
    private val preferences: UserPreferencesRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            preferences.settingsFlow.collectLatest {
                refresh()
            }
        }
        viewModelScope.launch {
            studyRepository.observePassages().collectLatest { passages ->
                _uiState.value = _uiState.value.copy(installedPassagesCount = passages.size)
            }
        }
        viewModelScope.launch {
            studyRepository.observeReviewLogs().collectLatest { logs ->
                _uiState.value = _uiState.value.copy(totalReviewLogsCount = logs.size)
                refreshMistakeBadge()
            }
        }
        viewModelScope.launch {
            studyRepository.observePunctuationDrillsCount().collectLatest { cnt ->
                _uiState.value = _uiState.value.copy(punctDrillsCount = cnt)
            }
        }
        viewModelScope.launch {
            studyRepository.observeDictationDrillsCount().collectLatest { cnt ->
                _uiState.value = _uiState.value.copy(dictationDrillsCount = cnt)
            }
        }
    }

    private fun refreshMistakeBadge() {
        viewModelScope.launch {
            val activeCnt = runCatching {
                studyRepository.getMistakeNotebookRecords().count { it.status == "active" }
            }.getOrDefault(0)
            _uiState.value = _uiState.value.copy(activeMistakeCount = activeCnt)
        }
    }

    fun refresh() {
        viewModelScope.launch {
            val settings = preferences.getCurrentSettings()
            val summaries = studyRepository.getWordbookSummaries()
            val activeSummary = summaries.firstOrNull {
                it.wordbook.wordbookId == settings.activeWordbookId
            } ?: summaries.firstOrNull()

            val session: SessionLoadResult? = runCatching {
                studyRepository.loadSessionQueue()
            }.getOrNull()

            val activeCnt = runCatching {
                studyRepository.getMistakeNotebookRecords().count { it.status == "active" }
            }.getOrDefault(0)

            val punctProgress = runCatching {
                studyRepository.getExamDrillProgress(ExerciseMode.PUNCTUATION_DRILL)
            }.getOrNull()
            val dictProgress = runCatching {
                studyRepository.getExamDrillProgress(ExerciseMode.DICTATION_DRILL)
            }.getOrNull()

            val goal = settings.examGoal?.takeIf { it.enabled && ExamCountdown.isValidIsoDate(it.targetDate) }
            val countdown = goal?.let { ExamCountdown.compute(it.targetDate, Instant.now()) }

            val stats = session?.stats
            _uiState.value = _uiState.value.copy(
                loading = false,
                activeSummary = activeSummary,
                dueCount = (stats?.dueLearning ?: 0) + (stats?.dueReview ?: 0),
                newCount = stats?.newRemaining ?: 0,
                todayDone = (stats?.todayNewDone ?: 0) + (stats?.todayReviewDone ?: 0),
                totalSessionCount = stats?.queue?.size ?: 0,
                activeMistakeCount = activeCnt,
                punctDrillsCount = punctProgress?.totalCount ?: _uiState.value.punctDrillsCount,
                punctTodayPending = punctProgress?.todayPendingCount ?: 0,
                punctMasteredCount = punctProgress?.masteredCount ?: 0,
                dictationDrillsCount = dictProgress?.totalCount ?: _uiState.value.dictationDrillsCount,
                dictTodayPending = dictProgress?.todayPendingCount ?: 0,
                dictMasteredCount = dictProgress?.masteredCount ?: 0,
                examLabel = goal?.label,
                examCountdown = countdown
            )
        }
    }
}
