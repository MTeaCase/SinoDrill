package com.sinodrill.app.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.sinodrill.app.core.backup.BackupImportMode
import com.sinodrill.app.core.backup.BackupManager
import com.sinodrill.app.core.backup.CloudSyncClient
import com.sinodrill.app.core.backup.CloudSyncResult
import com.sinodrill.app.core.backup.PullResult
import com.sinodrill.app.core.fsrs.FsrsEngine
import com.sinodrill.app.core.legal.PrivacyPolicyLoader
import com.sinodrill.app.core.model.ColorMode
import com.sinodrill.app.core.model.ExamGoal
import com.sinodrill.app.core.model.ExerciseMode
import com.sinodrill.app.core.model.FsrsCardState
import com.sinodrill.app.core.model.PrivacyPolicy
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.quiz.BadgeEvaluation
import com.sinodrill.app.core.quiz.BadgesEngine
import com.sinodrill.app.core.quiz.CultureEngine
import com.sinodrill.app.core.quiz.ExamCountdown
import com.sinodrill.app.core.quiz.TranslationEngine
import com.sinodrill.app.data.db.BookmarkEntity
import com.sinodrill.app.data.pack.PackDownloadWorker
import com.sinodrill.app.data.pack.PackRepository
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import com.sinodrill.app.data.prefs.UserSettingsState
import com.sinodrill.app.data.study.StudyRepository
import com.sinodrill.app.data.update.AppUpdateChecker
import com.sinodrill.app.data.update.InAppUpdateSession
import com.sinodrill.app.data.update.UpdateCheckResult
import com.sinodrill.app.ui.components.GrammarTagLabels
import com.sinodrill.app.widget.WidgetRefreshHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.time.Instant
import javax.inject.Inject

data class DayCount(val label: String, val count: Int)

data class BookmarkDisplayItem(
    val entity: BookmarkEntity,
    val title: String,
    val subtitle: String? = null,
    val entryIdForNav: String? = null,
    val isReferenceOnly: Boolean = false
)

data class MistakeDisplayItem(
    val targetType: String,
    val targetId: String,
    val exerciseMode: ExerciseMode,
    val modeLabel: String,
    val title: String,
    val subtitle: String,
    val status: String, // "active" | "resolved"
    val lapses: Int,
    val mistakeCount: Int,
    val entryIdForNav: String? = null
)

data class ModeDiagnosticItem(
    val modeKey: String, // "vocab" | "grammar" | "punctuation" | "dictation"
    val label: String,
    val totalCount: Int,
    val accuracyPercent: Int,
    val activeMistakeCount: Int
)

data class WeakTagDiagnostic(
    val label: String,
    val errorCount: Int
)

data class StatsUiState(
    val masteredSenses: Int = 0,
    val totalSenses: Int = 0,
    val masteredDrills: Int = 0,
    val accuracyPercent: Int = 0,
    val totalReviews: Int = 0,
    val sevenDayCounts: List<DayCount> = emptyList(),
    val mistakes: List<MistakeDisplayItem> = emptyList(),
    val activeMistakeCount: Int = 0,
    val modeDiagnostics: List<ModeDiagnosticItem> = emptyList(),
    val weakTags: List<WeakTagDiagnostic> = emptyList(),
    val bookmarks: List<BookmarkDisplayItem> = emptyList(),
    val vocabBookmarkCount: Int = 0,
    val playableVocabBookmarkCount: Int = 0,
    val referenceOnlyBookmarkCount: Int = 0,
    val badges: List<BadgeEvaluation> = emptyList(),
    val unlockedBadgeCount: Int = 0
)

internal fun countQuizReviews(exerciseModes: Iterable<String>): Int =
    exerciseModes.count { it != "study_learn" }

@HiltViewModel
class StatsViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val studyRepository: StudyRepository,
    private val preferences: UserPreferencesRepository,
    fsrsEngine: FsrsEngine
) : ViewModel() {

    private val badgesConfig = BadgesEngine.loadFromAssets(context)
    private val _badgesState = MutableStateFlow<List<BadgeEvaluation>>(emptyList())

    private val _extraStats = MutableStateFlow(
        Triple(
            emptyList<MistakeDisplayItem>(),
            emptyList<ModeDiagnosticItem>(),
            emptyList<WeakTagDiagnostic>()
        )
    )
    private val _resolvedBookmarks = MutableStateFlow<Pair<List<BookmarkDisplayItem>, com.sinodrill.app.data.study.BookmarkStratification>>(
        emptyList<BookmarkDisplayItem>() to com.sinodrill.app.data.study.BookmarkStratification()
    )

    init {
        viewModelScope.launch {
            combine(
                studyRepository.observeSenseStates(),
                studyRepository.observeDrillStates(),
                studyRepository.observeReviewLogs(),
                studyRepository.observeBookmarks(),
                preferences.settingsFlow.map { it.readPassageIds }.distinctUntilChanged()
            ) { _, _, logs, bookmarks, _ ->
                logs to bookmarks
            }.collect { (logs, bookmarks) ->
                val records = studyRepository.getMistakeNotebookRecords()
                val coreEntries = studyRepository.getEntriesWithDetailsMapCache()
                val senseMap = studyRepository.getAllSensesMap()
                val grammarMap = studyRepository.getAllGrammarDrillsMap()
                val punctMap = studyRepository.getAllPunctuationDrillsMap()
                val dictMap = studyRepository.getAllDictationDrillsMap()
                val transMap = studyRepository.getAllTranslationDrillsMap()
                val cultMap = studyRepository.getAllCultureDrillsMap()
                val passagesMap = studyRepository.getPassagesMapCache()

                // Batch-resolve non-core senses/entries (textbook packs & Shuowen dictionary)
                val missingSenseIds = (
                    records.filter { it.targetType == "sense" }.map { it.targetId } +
                        bookmarks.filter { it.targetType == "sense" }.map { it.targetId }
                    ).filter { it !in senseMap }.distinct()
                val extraSenseMap = studyRepository.getSensesByIdsMap(missingSenseIds)
                val allSenseMap = if (extraSenseMap.isEmpty()) senseMap else senseMap + extraSenseMap

                val missingEntryIds = (
                    bookmarks.filter { it.targetType == "entry" }.map { it.targetId } +
                        allSenseMap.values.map { it.first }
                    ).filter { it !in coreEntries }.distinct()
                val extraEntryMap = studyRepository.getEntriesByIdsMap(missingEntryIds)
                val allEntries = if (extraEntryMap.isEmpty()) coreEntries else coreEntries + extraEntryMap

                val mistakeItems = records.map { r ->
                    val modeLabel = when (r.exerciseMode) {
                        ExerciseMode.CONTEXT_CHOICE -> "语境选义"
                        ExerciseMode.SAME_CHAR_COMPARE -> "同字辨析"
                        ExerciseMode.GRAMMAR_DRILL -> "虚词与句式"
                        ExerciseMode.PUNCTUATION_DRILL -> "文言断句"
                        ExerciseMode.DICTATION_DRILL -> "名句默写"
                        ExerciseMode.TRANSLATION_DRILL -> "句子翻译"
                        ExerciseMode.CULTURE_DRILL -> "文化常识"
                    }
                    var title = "$modeLabel（所属分册未安装）"
                    var subtitle = "失误 ${r.mistakeCount} 次 · 遗忘次数 ${r.lapses}"
                    var navEntryId: String? = null
                    if (r.targetType == "sense") {
                        val pair = allSenseMap[r.targetId]
                        if (pair != null) {
                            val (entryId, s) = pair
                            val ch = allEntries[entryId]?.char ?: ""
                            navEntryId = entryId
                            title = if (ch.isNotEmpty()) "「$ch」 ${s.pinyin}" else s.gloss.take(12)
                            subtitle = "${s.gloss} · 失误 ${r.mistakeCount} 次"
                        }
                    } else {
                        when {
                            r.targetId in punctMap -> {
                                val p = punctMap[r.targetId]!!
                                title = "${com.sinodrill.app.core.quiz.UxParityHelpers.formatWorkTitle(p.source.work)}断句"
                                subtitle = "${p.rawText.take(16)}… · 失误 ${r.mistakeCount} 次"
                            }
                            r.targetId in dictMap -> {
                                val d = dictMap[r.targetId]!!
                                title = "${com.sinodrill.app.core.quiz.UxParityHelpers.formatWorkTitle(d.source.work)}默写"
                                subtitle = "${d.quoteText.take(16)}… · 失误 ${r.mistakeCount} 次"
                            }
                            r.targetId in transMap -> {
                                val t = transMap[r.targetId]!!
                                title = "${com.sinodrill.app.core.quiz.UxParityHelpers.formatWorkTitle(t.source.work)}翻译"
                                subtitle = "${t.sourceText.take(16)}… · 失误 ${r.mistakeCount} 次"
                            }
                            r.targetId in cultMap -> {
                                val c = cultMap[r.targetId]!!
                                title = "文化常识 · ${c.term}"
                                subtitle = "${CultureEngine.categoryLabel(c.category)} · 失误 ${r.mistakeCount} 次"
                            }
                            r.targetId in grammarMap -> {
                                val g = grammarMap[r.targetId]!!
                                navEntryId = g.entryId
                                title = "《${g.sourceWork}》${GrammarTagLabels.labelFor(g.drillType)}"
                                subtitle = "${g.question.take(18)} · 失误 ${r.mistakeCount} 次"
                            }
                        }
                    }
                    MistakeDisplayItem(
                        targetType = r.targetType,
                        targetId = r.targetId,
                        exerciseMode = r.exerciseMode,
                        modeLabel = modeLabel,
                        title = title,
                        subtitle = subtitle,
                        status = r.status,
                        lapses = r.lapses,
                        mistakeCount = r.mistakeCount,
                        entryIdForNav = navEntryId
                    )
                }

                val groups = listOf(
                    "context_choice" to "语境选义",
                    "same_char_compare" to "同字辨析",
                    "grammar_drill" to "虚词与句式",
                    "punctuation_drill" to "文言断句",
                    "dictation_drill" to "名句默写",
                    "translation_drill" to "句子翻译",
                    "culture_drill" to "文化常识"
                )
                val diagnostics = groups.map { (key, label) ->
                    val modeLogs = logs.filter { it.exerciseMode == key }
                    val modeCorrect = modeLogs.count { it.isCorrect }
                    val acc = if (modeLogs.isNotEmpty()) ((modeCorrect * 100.0) / modeLogs.size).toInt() else 0
                    val activeCnt = records.count { it.status == "active" && it.exerciseMode.wireValue == key }
                    ModeDiagnosticItem(
                        modeKey = key,
                        label = label,
                        totalCount = modeLogs.size,
                        accuracyPercent = acc,
                        activeMistakeCount = activeCnt
                    )
                }

                val tagCounts = LinkedHashMap<String, Int>()
                for (log in logs) {
                    if (log.isCorrect || log.exerciseMode == "study_learn") continue
                    when (log.exerciseMode) {
                        "grammar_drill" -> {
                            val g = grammarMap[log.targetId]
                            val label = if (g != null) GrammarTagLabels.labelFor(g.drillType) else "虚词与句式"
                            tagCounts[label] = (tagCounts[label] ?: 0) + 1
                        }
                        "punctuation_drill" -> {
                            val p = punctMap[log.targetId]
                            val label = if (p != null && p.clueSpans.isNotEmpty()) "断句·${p.clueSpans.first().label}" else "文言断句"
                            tagCounts[label] = (tagCounts[label] ?: 0) + 1
                        }
                        "dictation_drill" -> {
                            val d = dictMap[log.targetId]
                            val label = if (d?.genre == "poetry") "古诗词易错字" else "文言文易错字"
                            tagCounts[label] = (tagCounts[label] ?: 0) + 1
                        }
                        "translation_drill" -> {
                            val t = transMap[log.targetId]
                            val pt = t?.scoringPoints?.firstOrNull()?.pointType
                            val label = if (pt != null) "翻译·${TranslationEngine.pointTypeLabel(pt)}" else "句子翻译"
                            tagCounts[label] = (tagCounts[label] ?: 0) + 1
                        }
                        "culture_drill" -> {
                            val c = cultMap[log.targetId]
                            val label = if (c != null) "常识·${CultureEngine.categoryLabel(c.category)}" else "文化常识"
                            tagCounts[label] = (tagCounts[label] ?: 0) + 1
                        }
                        else -> {
                            val pair = senseMap[log.targetId]
                            val firstTag = pair?.second?.grammarTags?.firstOrNull()
                            val label = if (firstTag != null) GrammarTagLabels.labelFor(firstTag) else "实词一词多义"
                            tagCounts[label] = (tagCounts[label] ?: 0) + 1
                        }
                    }
                }
                val weakTags = tagCounts.entries
                    .sortedByDescending { it.value }
                    .take(5)
                    .map { WeakTagDiagnostic(it.key, it.value) }

                _extraStats.value = Triple(mistakeItems, diagnostics, weakTags)
                val badgeMetrics = studyRepository.computeBadgeMetrics()
                _badgesState.value = BadgesEngine.evaluateAll(badgesConfig, badgeMetrics)

                val stratification = studyRepository.getBookmarkStratification()
                val bmItems = bookmarks.map { bm ->
                    val bmKey = "${bm.targetType}:${bm.targetId}"
                    val refOnly = bmKey in stratification.referenceOnlyKeys
                    when (bm.targetType) {
                        "entry" -> {
                            val entryChar = allEntries[bm.targetId]?.char
                                ?: studyRepository.getEntryWithDetails(bm.targetId)?.first?.char
                            BookmarkDisplayItem(
                                entity = bm,
                                title = entryChar?.let { "词条「$it」" } ?: "已收藏词条（所属分册未安装）",
                                subtitle = bm.note?.let { "源自 $it" },
                                entryIdForNav = if (entryChar != null) bm.targetId else null,
                                isReferenceOnly = refOnly
                            )
                        }
                        "sense" -> {
                            val pair = allSenseMap[bm.targetId]
                            val entryId = pair?.first
                            val s = pair?.second
                            val ch = entryId?.let { allEntries[it]?.char }.orEmpty()
                            BookmarkDisplayItem(
                                entity = bm,
                                title = if (s != null) "「$ch」 ${s.pinyin} · ${s.gloss}" else "已收藏义项（所属分册未安装）",
                                subtitle = bm.note?.let { "源自 $it" },
                                entryIdForNav = entryId,
                                isReferenceOnly = refOnly
                            )
                        }
                        "passage" -> {
                            val p = passagesMap[bm.targetId]
                            BookmarkDisplayItem(
                                entity = bm,
                                title = p?.let { "课文《${it.title}》" } ?: "已收藏课文（所属分册未安装）",
                                subtitle = p?.let { "${it.dynasty} · ${it.author}" }
                            )
                        }
                        else -> {
                            val title = when {
                                bm.targetId in punctMap -> "${com.sinodrill.app.core.quiz.UxParityHelpers.formatWorkTitle(punctMap[bm.targetId]!!.source.work)}断句"
                                bm.targetId in dictMap -> "${com.sinodrill.app.core.quiz.UxParityHelpers.formatWorkTitle(dictMap[bm.targetId]!!.source.work)}默写"
                                bm.targetId in transMap -> "${com.sinodrill.app.core.quiz.UxParityHelpers.formatWorkTitle(transMap[bm.targetId]!!.source.work)}翻译"
                                bm.targetId in cultMap -> "文化常识 · ${cultMap[bm.targetId]!!.term}"
                                bm.targetId in grammarMap -> "《${grammarMap[bm.targetId]!!.sourceWork}》语法题"
                                else -> "已收藏题目（所属分册未安装）"
                            }
                            BookmarkDisplayItem(entity = bm, title = title, subtitle = bm.note)
                        }
                    }
                }
                _resolvedBookmarks.value = bmItems to stratification
            }
        }
    }

    val uiState: StateFlow<StatsUiState> = combine(
        studyRepository.observeSenseStates(),
        studyRepository.observeDrillStates(),
        studyRepository.observeReviewLogs(),
        studyRepository.observeCoreSensesCount(),
        studyRepository.observeCoreSenseToEntryMap(),
        _extraStats,
        _resolvedBookmarks,
        _badgesState
    ) { arr ->
        @Suppress("UNCHECKED_CAST")
        val senseStates = arr[0] as List<com.sinodrill.app.data.db.SenseStateEntity>
        @Suppress("UNCHECKED_CAST")
        val drillStates = arr[1] as List<com.sinodrill.app.data.db.DrillStateEntity>
        @Suppress("UNCHECKED_CAST")
        val logs = arr[2] as List<com.sinodrill.app.data.db.ReviewLogEntity>
        val totalSenses = arr[3] as Int
        @Suppress("UNCHECKED_CAST")
        val coreSenseToEntry = arr[4] as Map<String, String>
        @Suppress("UNCHECKED_CAST")
        val extra = arr[5] as Triple<List<MistakeDisplayItem>, List<ModeDiagnosticItem>, List<WeakTagDiagnostic>>
        @Suppress("UNCHECKED_CAST")
        val bmPair = arr[6] as Pair<List<BookmarkDisplayItem>, com.sinodrill.app.data.study.BookmarkStratification>
        @Suppress("UNCHECKED_CAST")
        val badges = arr[7] as List<BadgeEvaluation>
        val bmItems = bmPair.first
        val bmStrat = bmPair.second

        val masteredSenses = senseStates.count {
            it.senseId in coreSenseToEntry &&
                fsrsEngine.isMastered(FsrsCardState.valueOf(it.state), it.stability)
        }
        val masteredDrills = drillStates.count {
            fsrsEngine.isMastered(FsrsCardState.valueOf(it.state), it.stability)
        }
        // Exclude study_learn from quiz accuracy % per QUIZ_ENGINE_SPEC.md §8.2
        val quizLogs = logs.filter { it.exerciseMode != "study_learn" }
        val correct = quizLogs.count { it.isCorrect }
        val accuracy = if (quizLogs.isNotEmpty()) ((correct * 100.0) / quizLogs.size).toInt() else 0

        val shanghaiActivity = com.sinodrill.app.core.quiz.UxParityHelpers.computeShanghai7DayActivity(
            reviewTimestampsUtc = logs.map { it.reviewedAtIso }
        )
        val days = shanghaiActivity.days.map { DayCount(it.label, it.count) }

        val activeMistakes = extra.first.count { it.status == "active" }
        val vocabBookmarks = bmItems.count { it.entity.targetType == "sense" || it.entity.targetType == "entry" }

        StatsUiState(
            masteredSenses = masteredSenses,
            totalSenses = totalSenses,
            masteredDrills = masteredDrills,
            accuracyPercent = accuracy,
            totalReviews = countQuizReviews(logs.map { it.exerciseMode }),
            sevenDayCounts = days,
            mistakes = extra.first,
            activeMistakeCount = activeMistakes,
            modeDiagnostics = extra.second,
            weakTags = extra.third,
            bookmarks = bmItems,
            vocabBookmarkCount = vocabBookmarks,
            playableVocabBookmarkCount = bmStrat.playableCount,
            referenceOnlyBookmarkCount = bmStrat.referenceOnlyCount,
            badges = badges,
            unlockedBadgeCount = badges.count { it.unlocked }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StatsUiState())
}

data class SettingsUiState(
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val missingPackIds: List<String> = emptyList(),
    val syncBusy: Boolean = false,
    val syncStatus: String? = null,
    val syncError: String? = null,
    val estimatedBackupBytes: Long = 0L,
    val updateChecking: Boolean = false,
    val updateStatus: String? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: UserPreferencesRepository,
    private val backupManager: BackupManager,
    private val cloudSyncClient: CloudSyncClient,
    private val packRepository: PackRepository,
    private val workManager: WorkManager,
    val appUpdateChecker: AppUpdateChecker,
    private val json: Json
) : ViewModel() {

    val updateSession = InAppUpdateSession(appUpdateChecker, viewModelScope)
    val privacyPolicy: PrivacyPolicy = PrivacyPolicyLoader.loadFromAssets(context)

    val settings: StateFlow<UserSettingsState> = preferences.settingsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        UserSettingsState()
    )

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        refreshEstimatedBackupSize()
    }

    fun refreshEstimatedBackupSize() {
        viewModelScope.launch {
            val sizeBytes = runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val backup = backupManager.exportBackup()
                    backupManager.encodeBackup(backup).toByteArray(Charsets.UTF_8).size.toLong()
                }
            }.getOrDefault(0L)
            _uiState.value = _uiState.value.copy(estimatedBackupBytes = sizeBytes)
        }
    }

    fun setThemeStyle(style: ThemeStyle) {
        viewModelScope.launch {
            preferences.setThemeStyle(style)
            WidgetRefreshHelper.refreshAsync(context)
        }
    }

    fun setColorMode(mode: ColorMode) {
        viewModelScope.launch {
            preferences.setColorMode(mode)
            WidgetRefreshHelper.refreshAsync(context)
        }
    }

    fun saveExamGoal(
        enabled: Boolean,
        examType: String,
        label: String,
        targetDate: String
    ) {
        val cleanDate = targetDate.trim()
        if (enabled && !ExamCountdown.isValidIsoDate(cleanDate)) {
            _uiState.value = _uiState.value.copy(errorMessage = "目标日期格式需为 YYYY-MM-DD（如 2027-06-07）")
            return
        }
        viewModelScope.launch {
            val safeDate = if (ExamCountdown.isValidIsoDate(cleanDate)) cleanDate else "2027-06-07"
            preferences.setExamGoal(
                ExamGoal(
                    enabled = enabled,
                    examType = examType,
                    label = label.trim().ifEmpty { "2027 高考" },
                    targetDate = safeDate
                )
            )
            _uiState.value = _uiState.value.copy(
                errorMessage = null,
                statusMessage = if (enabled) "已保存倒计时目标：$label ($safeDate)" else "已关闭考试倒计时"
            )
            WidgetRefreshHelper.refreshAsync(context)
        }
    }

    fun setDailyNewLimit(limit: Int) {
        viewModelScope.launch { preferences.setDailyNewLimit(limit) }
    }

    fun setDailyReviewLimit(limit: Int) {
        viewModelScope.launch { preferences.setDailyReviewLimit(limit) }
    }

    fun setTtsRate(rate: Float) {
        viewModelScope.launch { preferences.setTtsRate(rate) }
    }

    fun setEnableFuzz(enabled: Boolean) {
        viewModelScope.launch { preferences.setEnableFuzz(enabled) }
    }

    fun setAutoPlayTts(enabled: Boolean) {
        viewModelScope.launch { preferences.setAutoPlayTts(enabled) }
    }

    fun setShowFsrsRatingBar(enabled: Boolean) {
        viewModelScope.launch { preferences.setShowFsrsRatingBar(enabled) }
    }

    fun setDailyMixedExamPerMode(limit: Int) {
        viewModelScope.launch { preferences.setDailyMixedExamPerMode(limit) }
    }

    fun saveSyncKey(key: String) {
        viewModelScope.launch { preferences.saveSyncKey(key) }
    }

    fun generateSyncKey() {
        val key = CloudSyncClient.generateSyncKey(32)
        viewModelScope.launch {
            preferences.saveSyncKey(key)
            _uiState.value = _uiState.value.copy(
                syncError = null,
                syncStatus = "已生成 32 位同步口令（网页端与手机端通用）"
            )
        }
    }

    suspend fun buildExportBackupJson(): String {
        val backup = backupManager.exportBackup()
        val encoded = backupManager.encodeBackup(backup)
        _uiState.value = _uiState.value.copy(
            estimatedBackupBytes = encoded.toByteArray(Charsets.UTF_8).size.toLong()
        )
        return encoded
    }

    fun markExportSuccess() {
        _uiState.value = _uiState.value.copy(
            errorMessage = null,
            statusMessage = "已导出跨端兼容备份文件"
        )
    }

    fun markExportFailure(err: Throwable) {
        _uiState.value = _uiState.value.copy(
            statusMessage = null,
            errorMessage = when (err) {
                is SecurityException -> "没有导出位置的写入权限，请重新选择目录"
                else -> "导出备份失败，请确认存储空间充足后重试"
            }
        )
    }

    fun markImportReadFailure(err: Throwable) {
        _uiState.value = _uiState.value.copy(
            statusMessage = null,
            errorMessage = when (err) {
                is SecurityException -> "没有读取所选文件的权限，请重新选择"
                is IllegalArgumentException -> "所选备份文件为空，请重新选择"
                else -> "读取备份文件失败，请确认文件完整后重试"
            }
        )
    }

    fun importBackupJson(
        rawJson: String,
        mode: BackupImportMode,
        overwriteSettings: Boolean
    ) {
        viewModelScope.launch {
            runCatching {
                backupManager.importBackup(rawJson, mode, overwriteSettings)
            }.onSuccess { summary ->
                val modeLabel = if (mode == BackupImportMode.SMART_MERGE) "智能合并" else "完全覆盖"
                _uiState.value = _uiState.value.copy(
                    errorMessage = null,
                    missingPackIds = summary.missingPackIds,
                    statusMessage = "导入成功（$modeLabel）：义项 ${summary.senseStatesCount} 条，语法题 ${summary.drillStatesCount} 条，日志 ${summary.reviewLogsCount} 条"
                )
                refreshEstimatedBackupSize()
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    errorMessage = err.message ?: "导入失败"
                )
            }
        }
    }

    fun downloadMissingPacks() {
        viewModelScope.launch {
            val reg = packRepository.fetchRemoteOrBundledRegistry()
            for (packId in _uiState.value.missingPackIds) {
                val item = reg.packs.firstOrNull { it.packId == packId } ?: continue
                PackDownloadWorker.enqueue(workManager, item, false, json)
            }
            _uiState.value = _uiState.value.copy(
                missingPackIds = emptyList(),
                statusMessage = "已提交缺失教材分册下载任务，下载后原有进度将自动激活"
            )
        }
    }

    fun syncBidirectional(overwriteSettings: Boolean) {
        val key = settings.value.syncKey
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(syncBusy = true, syncError = null, syncStatus = null)
            runCatching {
                cloudSyncClient.sync(key, overwriteSettings)
            }.onSuccess { res ->
                val msg = when (res.action) {
                    CloudSyncResult.Action.UP_TO_DATE -> "云端与本地已是最新一致状态"
                    CloudSyncResult.Action.PULLED_ONLY -> "已从云端拉取并合并最新学习进度"
                    CloudSyncResult.Action.PUSHED_INITIAL -> "已将本机进度首次上传至云端"
                    CloudSyncResult.Action.PUSHED_LOCAL_CHANGES -> "已将本机新增进度推送至云端"
                    CloudSyncResult.Action.MERGED_AND_PUSHED -> "已完成双向合并并回传云端"
                }
                _uiState.value = _uiState.value.copy(
                    syncBusy = false,
                    syncStatus = msg,
                    missingPackIds = res.summary?.missingPackIds ?: _uiState.value.missingPackIds
                )
                refreshEstimatedBackupSize()
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    syncBusy = false,
                    syncError = err.message ?: "云端同步失败"
                )
            }
        }
    }

    fun pullOnly(overwriteSettings: Boolean) {
        val key = settings.value.syncKey
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(syncBusy = true, syncError = null, syncStatus = null)
            runCatching {
                cloudSyncClient.pull(key, overwriteSettings)
            }.onSuccess { res ->
                val msg = when (res) {
                    is PullResult.NotModified -> "云端数据未发生变化，已是最新状态"
                    is PullResult.NotFound -> "该同步口令在云端暂无备份记录"
                    is PullResult.Merged -> "拉取合并成功：义项 ${res.summary.senseStatesCount} 条"
                }
                _uiState.value = _uiState.value.copy(
                    syncBusy = false,
                    syncStatus = msg,
                    missingPackIds = (res as? PullResult.Merged)?.summary?.missingPackIds
                        ?: _uiState.value.missingPackIds
                )
                refreshEstimatedBackupSize()
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    syncBusy = false,
                    syncError = err.message ?: "云端拉取失败"
                )
            }
        }
    }

    fun pushOnly() {
        val key = settings.value.syncKey
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(syncBusy = true, syncError = null, syncStatus = null)
            runCatching {
                cloudSyncClient.push(key)
            }.onSuccess { res ->
                _uiState.value = _uiState.value.copy(
                    syncBusy = false,
                    syncStatus = "已上传本地进度至云端（${maxOf(1L, res.sizeBytes / 1024L)} KB）"
                )
                refreshEstimatedBackupSize()
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    syncBusy = false,
                    syncError = err.message ?: "云端上传失败"
                )
            }
        }
    }

    fun checkForUpdates() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(updateChecking = true, updateStatus = "正在检查版本更新…")
            runCatching {
                val res = appUpdateChecker.checkForUpdates()
                appUpdateChecker.recordCheckTimestamp()
                res
            }.onSuccess { res ->
                when (res) {
                    is UpdateCheckResult.UpToDate -> _uiState.value = _uiState.value.copy(
                        updateChecking = false,
                        updateStatus = "当前已是最新版本"
                    )
                    is UpdateCheckResult.UpdateAvailable -> {
                        _uiState.value = _uiState.value.copy(
                            updateChecking = false,
                            updateStatus = "发现新版本 v${res.manifest.latestVersionName}"
                        )
                        updateSession.show(res)
                    }
                }
            }.onFailure { err ->
                val raw = err.message.orEmpty()
                val friendly = if (raw.any { it.code in 0x4E00..0x9FFF } && !raw.contains("HTTP") && !raw.contains("JSON") && !raw.contains("SHA-256")) {
                    raw
                } else {
                    "无法连接更新服务，请稍后重试"
                }
                _uiState.value = _uiState.value.copy(
                    updateChecking = false,
                    updateStatus = "检查更新失败：$friendly"
                )
            }
        }
    }
}
