package com.sinodrill.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.sinodrill.app.BuildConfig
import com.sinodrill.app.core.model.ExamScopePref
import com.sinodrill.app.core.model.ExerciseMode
import com.sinodrill.app.core.model.RegistryPackItem
import com.sinodrill.app.core.quiz.ExamCountdown
import com.sinodrill.app.core.quiz.ExamCountdownResult
import com.sinodrill.app.data.pack.PackDownloadStatus
import com.sinodrill.app.data.pack.PackDownloadWorker
import com.sinodrill.app.data.pack.PackRepository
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
import kotlinx.serialization.json.Json
import java.time.Instant
import javax.inject.Inject

data class DashboardUiState(
    val loading: Boolean = true,
    val practiceTab: String = "mixed", // "mixed" | "special"
    val activeSummary: WordbookSummary? = null,
    val dueCount: Int = 0,
    val newCount: Int = 0,
    val todayDone: Int = 0,
    val totalSessionCount: Int = 0,
    val yesterdayLearnDueCount: Int = 0,
    val totalReviewLogsCount: Int = 0,
    val activeMistakeCount: Int = 0,
    val punctDrillsCount: Int = 0,
    val punctTodayPending: Int = 0,
    val punctMasteredCount: Int = 0,
    val dictationDrillsCount: Int = 0,
    val dictTodayPending: Int = 0,
    val dictMasteredCount: Int = 0,
    val translationDrillsCount: Int = 0,
    val transTodayPending: Int = 0,
    val transMasteredCount: Int = 0,
    val cultureDrillsCount: Int = 0,
    val cultTodayPending: Int = 0,
    val cultMasteredCount: Int = 0,
    val extraExamV2Installed: Boolean = false,
    val extraExamV2Pack: RegistryPackItem? = null,
    val extraExamV2Status: PackDownloadStatus? = null,
    val dailyNewLimit: Int = 15,
    val dailyReviewLimit: Int = 80,
    val dailyMixedExamPerMode: Int = 3,
    val mixedSessionModules: Set<String> = setOf("vocab_core"),
    val examScopes: Map<String, ExamScopePref> = emptyMap(),
    val examLabel: String? = null,
    val examCountdown: ExamCountdownResult? = null
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val studyRepository: StudyRepository,
    private val packRepository: PackRepository,
    private val preferences: UserPreferencesRepository,
    private val workManager: WorkManager,
    private val json: Json
) : ViewModel() {

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val pack = runCatching {
                packRepository.loadBundledRegistry().packs.firstOrNull { it.packId == "extra-exam-v2" }
            }.getOrNull()
            _uiState.value = _uiState.value.copy(extraExamV2Pack = pack)
        }
        viewModelScope.launch {
            packRepository.observeInstalledPacks().collectLatest { packs ->
                val installed = packs.any { it.packId == "extra-exam-v2" }
                _uiState.value = _uiState.value.copy(extraExamV2Installed = installed)
                refresh()
            }
        }
        viewModelScope.launch {
            PackDownloadWorker.observeAllPackStatuses(workManager).collectLatest { statuses ->
                _uiState.value = _uiState.value.copy(extraExamV2Status = statuses["extra-exam-v2"])
            }
        }
        viewModelScope.launch {
            preferences.settingsFlow.collectLatest {
                refresh()
            }
        }
        viewModelScope.launch {
            studyRepository.observeReviewLogs().collectLatest { logs ->
                _uiState.value = _uiState.value.copy(totalReviewLogsCount = logs.size)
                refreshMistakeBadge()
            }
        }
    }

    fun selectPracticeTab(tab: String) {
        _uiState.value = _uiState.value.copy(practiceTab = tab)
    }

    fun setDailyNewLimit(limit: Int) {
        viewModelScope.launch { preferences.setDailyNewLimit(limit) }
    }

    fun setDailyReviewLimit(limit: Int) {
        viewModelScope.launch { preferences.setDailyReviewLimit(limit) }
    }

    fun setDailyMixedExamPerMode(limit: Int) {
        viewModelScope.launch { preferences.setDailyMixedExamPerMode(limit) }
    }

    fun toggleMixedModule(moduleKey: String) {
        viewModelScope.launch {
            val cur = _uiState.value.mixedSessionModules
            val next = if (moduleKey in cur) {
                (cur - moduleKey).ifEmpty { setOf("vocab_core") }
            } else {
                cur + moduleKey
            }
            preferences.setMixedSessionModules(next)
        }
    }

    fun setExamScope(modeWire: String, pref: ExamScopePref) {
        viewModelScope.launch { preferences.setExamScope(modeWire, pref) }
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
                studyRepository.loadSessionQueue(includeMixedModules = true)
            }.getOrNull()

            val activeCnt = runCatching {
                studyRepository.getMistakeNotebookRecords().count { it.status == "active" }
            }.getOrDefault(0)

            val yesterdayLearn = runCatching {
                studyRepository.countYesterdayStudyLearnDue(Instant.now())
            }.getOrDefault(0)

            val punctProgress = runCatching { studyRepository.getExamDrillProgress(ExerciseMode.PUNCTUATION_DRILL) }.getOrNull()
            val dictProgress = runCatching { studyRepository.getExamDrillProgress(ExerciseMode.DICTATION_DRILL) }.getOrNull()
            val transProgress = runCatching { studyRepository.getExamDrillProgress(ExerciseMode.TRANSLATION_DRILL) }.getOrNull()
            val cultProgress = runCatching { studyRepository.getExamDrillProgress(ExerciseMode.CULTURE_DRILL) }.getOrNull()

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
                yesterdayLearnDueCount = yesterdayLearn,
                activeMistakeCount = activeCnt,
                punctDrillsCount = punctProgress?.totalCount ?: 0,
                punctTodayPending = punctProgress?.todayPendingCount ?: 0,
                punctMasteredCount = punctProgress?.masteredCount ?: 0,
                dictationDrillsCount = dictProgress?.totalCount ?: 0,
                dictTodayPending = dictProgress?.todayPendingCount ?: 0,
                dictMasteredCount = dictProgress?.masteredCount ?: 0,
                translationDrillsCount = transProgress?.totalCount ?: 0,
                transTodayPending = transProgress?.todayPendingCount ?: 0,
                transMasteredCount = transProgress?.masteredCount ?: 0,
                cultureDrillsCount = cultProgress?.totalCount ?: 0,
                cultTodayPending = cultProgress?.todayPendingCount ?: 0,
                cultMasteredCount = cultProgress?.masteredCount ?: 0,
                dailyNewLimit = settings.dailyNewLimit,
                dailyReviewLimit = settings.dailyReviewLimit,
                dailyMixedExamPerMode = settings.dailyMixedExamPerMode,
                mixedSessionModules = settings.mixedSessionModules,
                examScopes = settings.examScopes,
                examLabel = goal?.label,
                examCountdown = countdown
            )
        }
    }
}
