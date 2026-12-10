package com.sinodrill.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
import javax.inject.Inject

data class DashboardUiState(
    val loading: Boolean = true,
    val activeSummary: WordbookSummary? = null,
    val dueCount: Int = 0,
    val newCount: Int = 0,
    val todayDone: Int = 0,
    val totalSessionCount: Int = 0,
    val installedPassagesCount: Int = 0,
    val totalReviewLogsCount: Int = 0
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
            }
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

            val stats = session?.stats
            _uiState.value = _uiState.value.copy(
                loading = false,
                activeSummary = activeSummary,
                dueCount = (stats?.dueLearning ?: 0) + (stats?.dueReview ?: 0),
                newCount = stats?.newRemaining ?: 0,
                todayDone = (stats?.todayNewDone ?: 0) + (stats?.todayReviewDone ?: 0),
                totalSessionCount = stats?.queue?.size ?: 0
            )
        }
    }
}
