package com.sinodrill.app.data.study

import android.content.Context
import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import com.sinodrill.app.core.fsrs.FsrsCardSnapshot
import com.sinodrill.app.core.fsrs.FsrsEngine
import com.sinodrill.app.core.fsrs.RatingPreview
import com.sinodrill.app.core.model.ClueSpan
import com.sinodrill.app.core.model.ContextPinyinItem
import com.sinodrill.app.core.model.CultureDrill
import com.sinodrill.app.core.model.CultureOption
import com.sinodrill.app.core.model.DictationDrill
import com.sinodrill.app.core.model.DrillChoice
import com.sinodrill.app.core.model.Entry
import com.sinodrill.app.core.model.ErrorProneBlank
import com.sinodrill.app.core.model.EtymologyBranch
import com.sinodrill.app.core.model.ExamGoal
import com.sinodrill.app.core.model.ExamScopePref
import com.sinodrill.app.core.model.ExerciseMode
import com.sinodrill.app.core.model.FsrsCardState
import com.sinodrill.app.core.model.GrammarDrill
import com.sinodrill.app.core.model.Passage
import com.sinodrill.app.core.model.PassageParagraph
import com.sinodrill.app.core.model.PunctuationDrill
import com.sinodrill.app.core.model.ScoringPoint
import com.sinodrill.app.core.model.Sense
import com.sinodrill.app.core.model.Sentence
import com.sinodrill.app.core.model.SentenceSource
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.model.ColorMode
import com.sinodrill.app.core.model.TranslationDrill
import com.sinodrill.app.core.model.Wordbook
import com.sinodrill.app.core.quiz.BadgeMetrics
import com.sinodrill.app.core.quiz.BadgesEngine
import com.sinodrill.app.core.quiz.BuiltQuestion
import com.sinodrill.app.core.quiz.CultureEngine
import com.sinodrill.app.core.quiz.ExamCountdown
import com.sinodrill.app.core.quiz.ExamScopeFilter
import com.sinodrill.app.core.quiz.MistakeLogInput
import com.sinodrill.app.core.quiz.MistakeNotebookEngine
import com.sinodrill.app.core.quiz.QueueBucket
import com.sinodrill.app.core.quiz.QueueStats
import com.sinodrill.app.core.quiz.QueuedStudyItem
import com.sinodrill.app.core.quiz.QuizEngine
import com.sinodrill.app.core.quiz.ReviewLogSummary
import com.sinodrill.app.core.quiz.StoredCardSummary
import com.sinodrill.app.core.unicode.PinyinNormalizer
import com.sinodrill.app.data.db.BookmarkEntity
import com.sinodrill.app.data.db.CultureDrillEntity
import com.sinodrill.app.data.db.DictationDrillEntity
import com.sinodrill.app.data.db.DrillStateEntity
import com.sinodrill.app.data.db.EntryEntity
import com.sinodrill.app.data.db.GrammarDrillEntity
import com.sinodrill.app.data.db.LexiconIndexEntity
import com.sinodrill.app.data.db.PassageEntity
import com.sinodrill.app.data.db.PunctuationDrillEntity
import com.sinodrill.app.data.db.ReviewLogEntity
import com.sinodrill.app.data.db.SenseEntity
import com.sinodrill.app.data.db.SenseStateEntity
import com.sinodrill.app.data.db.SentenceEntity
import com.sinodrill.app.data.db.SinoDrillDatabase
import com.sinodrill.app.data.db.TranslationDrillEntity
import com.sinodrill.app.data.db.WordbookEntity
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import com.sinodrill.app.widget.WidgetRefreshHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class ActiveMistakeRecord(
    val targetType: String,
    val targetId: String,
    val entryId: String?,
    val exerciseMode: ExerciseMode,
    val lapses: Int,
    val mistakeCount: Int,
    val latestReviewedAtIso: String?,
    val status: String
)

data class DailyWidgetSnapshot(
    val entryId: String,
    val char: String,
    val pinyin: String,
    val gloss: String,
    val quoteText: String?,
    val quoteWork: String?,
    val dueCount: Int,
    val examLabel: String?,
    val examDaysRemaining: Int?,
    val examStatusLabel: String?,
    val themeStyle: ThemeStyle,
    val colorMode: ColorMode
)

data class LexiconScopeCounts(
    val total: Int = 0,
    val core: Int = 0,
    val textbook: Int = 0
)

data class LearnVocabCard(
    val entryId: String,
    val char: String,
    val radical: String,
    val idsDecomposition: String,
    val sealGlyphKey: String?,
    val sealPathD: String?,
    val sense: Sense,
    val sampleSentence: Sentence?
)

data class LearnCultureCategorySummary(
    val category: String,
    val label: String,
    val totalCount: Int,
    val learnedCount: Int,
    val masteredCount: Int
)

data class WordbookSummary(
    val wordbook: Wordbook,
    val totalTargets: Int,
    val masteredCount: Int,
    val dueCount: Int
)

data class SessionLoadResult(
    val wordbook: Wordbook,
    val stats: QueueStats,
    val autoSwitchedToGrammarWordbook: Boolean = false
)

data class ExamDrillProgress(
    val totalCount: Int = 0,
    val todayPendingCount: Int = 0,
    val masteredCount: Int = 0
)

data class BookmarkStratification(
    val playableCount: Int = 0,
    val referenceOnlyCount: Int = 0,
    val playableKeys: Set<String> = emptySet(),
    val referenceOnlyKeys: Set<String> = emptySet()
)

@Singleton
class StudyRepository private constructor(
    private val context: Context?,
    private val database: SinoDrillDatabase,
    private val fsrsEngine: FsrsEngine,
    private val preferences: UserPreferencesRepository,
    private val json: Json,
    @Suppress("UNUSED_PARAMETER") marker: Int
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        database: SinoDrillDatabase,
        fsrsEngine: FsrsEngine,
        preferences: UserPreferencesRepository,
        json: Json
    ) : this(context as Context?, database, fsrsEngine, preferences, json, 0)

    constructor(
        database: SinoDrillDatabase,
        fsrsEngine: FsrsEngine,
        preferences: UserPreferencesRepository,
        json: Json
    ) : this(null, database, fsrsEngine, preferences, json, 0)
    private val contentDao = database.contentDao()
    private val stateDao = database.userStateDao()

    fun observeEntries(): Flow<List<Entry>> = contentDao.observeEntries().map { list ->
        list.map { it.toModel(emptyList()) }
    }

    fun observeEntriesWithSenses(): Flow<List<Entry>> = combine(
        contentDao.observeEntriesByPack("core-exam-v1"),
        contentDao.observeSensesByPack("core-exam-v1")
    ) { entries, senses ->
        val byEntry = HashMap<String, ArrayList<Sense>>(entries.size)
        for (s in senses) {
            byEntry.getOrPut(s.entryId) { ArrayList(4) }.add(s.toModel())
        }
        entries.map { e -> e.toModel(byEntry[e.entryId].orEmpty()) }
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    fun observeSealGlyphsMap(): Flow<Map<String, String>> = contentDao.observeSealGlyphs().map { list ->
        list.associate { it.glyphKey to it.pathD }
    }

    fun observeSenses(): Flow<List<Sense>> = contentDao.observeSenses().map { list ->
        list.map { it.toModel() }
    }

    fun observeEntriesByPack(packId: String = "core-exam-v1"): Flow<List<Entry>> =
        contentDao.observeEntriesByPack(packId).map { list ->
            list.map { it.toModel(emptyList()) }
        }

    fun observeCoreSensesCount(): Flow<Int> = contentDao.observeCoreCurriculumSensesCount()

    fun observeCoreSenseToEntryMap(): Flow<Map<String, String>> =
        contentDao.observeCoreCurriculumSenses().map { list ->
            list.associate { it.senseId to it.entryId }
        }

    fun observeLexiconScopeCounts(): Flow<LexiconScopeCounts> = combine(
        contentDao.observeLexiconTotalCount(),
        contentDao.observeCoreLexiconCount(),
        contentDao.observeTextbookLexiconCount()
    ) { total, core, textbook ->
        LexiconScopeCounts(total = total, core = core, textbook = textbook)
    }

    fun observeSenseStates(): Flow<List<SenseStateEntity>> = stateDao.observeSenseStates()
    fun observeDrillStates(): Flow<List<DrillStateEntity>> = stateDao.observeDrillStates()
    fun observeReviewLogs(): Flow<List<ReviewLogEntity>> = stateDao.observeReviewLogs()
    fun observeBookmarks(): Flow<List<BookmarkEntity>> = stateDao.observeBookmarks()
    fun observePunctuationDrillsCount(): Flow<Int> = contentDao.observePunctuationDrillsCount()
    fun observeDictationDrillsCount(): Flow<Int> = contentDao.observeDictationDrillsCount()
    fun observeTranslationDrillsCount(): Flow<Int> = contentDao.observeTranslationDrillsCount()
    fun observeCultureDrillsCount(): Flow<Int> = contentDao.observeCultureDrillsCount()

    fun observePunctuationDrills(): Flow<List<PunctuationDrill>> =
        contentDao.observePunctuationDrills().map { list -> list.map { it.toModel() } }

    fun observeDictationDrills(): Flow<List<DictationDrill>> =
        contentDao.observeDictationDrills().map { list -> list.map { it.toModel() } }

    fun observeTranslationDrills(): Flow<List<TranslationDrill>> =
        contentDao.observeTranslationDrills().map { list -> list.map { it.toModel() } }

    fun observeCultureDrills(): Flow<List<CultureDrill>> =
        contentDao.observeCultureDrills().map { list -> list.map { it.toModel() } }

    fun observePassages(): Flow<List<Passage>> = contentDao.observePassages().map { list ->
        list.map { it.toModel() }
    }

    suspend fun getWordbookSummaries(): List<WordbookSummary> = withContext(Dispatchers.IO) {
        val wordbooks = contentDao.getAllWordbooks().map { it.toModel() }
        val allEntryIds = wordbooks.flatMap { it.entryIds }.distinct()
        val sensesByEntry = if (allEntryIds.isNotEmpty()) {
            allEntryIds.chunked(400)
                .flatMap { contentDao.getSensesByEntryIds(it) }
                .groupBy { it.entryId }
                .mapValues { (_, list) -> list.map { it.toModel() } }
        } else {
            emptyMap()
        }
        val senseStates = stateDao.getAllSenseStates().associateBy { it.senseId }
        val drillStates = stateDao.getAllDrillStates().associateBy { it.drillId }
        val nowMs = Instant.now().toEpochMilli()

        wordbooks.map { wb ->
            var total = 0
            var mastered = 0
            var due = 0
            for (entryId in wb.entryIds) {
                for (sense in sensesByEntry[entryId].orEmpty()) {
                    total += 1
                    val st = senseStates[sense.senseId]
                    if (st != null) {
                        val cardState = FsrsCardState.valueOf(st.state)
                        if (fsrsEngine.isMastered(cardState, st.stability)) mastered += 1
                        if (cardState != FsrsCardState.New && st.dueEpochMs <= nowMs) due += 1
                    }
                }
            }
            for (drillId in wb.drillIds) {
                total += 1
                val st = drillStates[drillId]
                if (st != null) {
                    val cardState = FsrsCardState.valueOf(st.state)
                    if (fsrsEngine.isMastered(cardState, st.stability)) mastered += 1
                    if (cardState != FsrsCardState.New && st.dueEpochMs <= nowMs) due += 1
                }
            }
            WordbookSummary(
                wordbook = wb,
                totalTargets = total,
                masteredCount = mastered,
                dueCount = due
            )
        }
    }

    suspend fun loadSessionQueue(
        wordbookId: String? = null,
        modeFilter: ExerciseMode? = null,
        includeMixedModules: Boolean = false
    ): SessionLoadResult = withContext(Dispatchers.IO) {
        val settings = preferences.getCurrentSettings()
        val targetWbId = wordbookId ?: settings.activeWordbookId
        val allWordbooks = contentDao.getAllWordbooks().map { it.toModel() }
        val baseWordbook = allWordbooks.firstOrNull { it.wordbookId == targetWbId }
            ?: allWordbooks.firstOrNull()
            ?: error("尚未加载词书数据")

        var effectiveWordbook = baseWordbook
        var autoSwitched = false
        if (modeFilter == ExerciseMode.GRAMMAR_DRILL && baseWordbook.drillIds.isEmpty()) {
            val resolved = com.sinodrill.app.core.quiz.UxParityHelpers.resolveGrammarWordbookFallback(
                activeWordbook = baseWordbook,
                installedWordbooks = allWordbooks
            )
            autoSwitched = resolved.fallbackTriggered
            effectiveWordbook = resolved.wordbook ?: baseWordbook.copy(
                entryIds = emptyList(),
                drillIds = contentDao.getAllGrammarDrills().map { it.drillId }
            )
        }
        val wordbook = effectiveWordbook

        val coreEntries = contentDao.getEntriesByPack("core-exam-v1")
        val coreSenses = contentDao.getSensesByPack("core-exam-v1")
        val missingWbEntryIds = wordbook.entryIds.filterNot { id -> coreEntries.any { it.entryId == id } }
        val extraWbEntries = if (missingWbEntryIds.isNotEmpty()) {
            missingWbEntryIds.chunked(400).flatMap { contentDao.getEntriesByIds(it) }
        } else {
            emptyList()
        }
        val extraWbSenses = if (missingWbEntryIds.isNotEmpty()) {
            missingWbEntryIds.chunked(400).flatMap { contentDao.getSensesByEntryIds(it) }
        } else {
            emptyList()
        }
        val allEntries = coreEntries + extraWbEntries
        val allSenses = coreSenses + extraWbSenses
        val sensesByEntryEntity = allSenses.groupBy { it.entryId }

        val entriesById = allEntries.associate { e ->
            val senses = sensesByEntryEntity[e.entryId].orEmpty().map { it.toModel() }
            e.entryId to e.toModel(senses)
        }
        val sensesByEntryId = entriesById.mapValues { it.value.senses }

        val sentencesBySenseId = if (wordbook.entryIds.isNotEmpty()) {
            wordbook.entryIds.chunked(400)
                .flatMap { contentDao.getSentencesByEntryIds(it) }
                .map { it.toModel() }
                .groupBy { it.senseId }
        } else {
            emptyMap()
        }

        val drillsById = if (wordbook.drillIds.isNotEmpty()) {
            contentDao.getGrammarDrillsByIds(wordbook.drillIds)
                .associate { it.drillId to it.toModel() }
        } else {
            emptyMap()
        }

        val senseStates = stateDao.getAllSenseStates().associate { s ->
            s.senseId to StoredCardSummary(
                state = FsrsCardState.valueOf(s.state),
                dueEpochMs = s.dueEpochMs,
                reps = s.reps,
                recentSentenceIds = json.decodeFromString(s.recentSentenceIdsJson)
            )
        }
        val drillStates = stateDao.getAllDrillStates().associate { d ->
            d.drillId to StoredCardSummary(
                state = FsrsCardState.valueOf(d.state),
                dueEpochMs = d.dueEpochMs,
                reps = d.reps
            )
        }
        val now = Instant.now()
        val dayStartIso = QuizEngine.getStudyDayStart(now).toString()
        val reviewLogs = stateDao.getReviewLogsSince(dayStartIso).mapNotNull { l ->
            val ts = runCatching { Instant.parse(l.reviewedAtIso).toEpochMilli() }.getOrNull() ?: return@mapNotNull null
            ReviewLogSummary(
                targetType = l.targetType,
                targetId = l.targetId,
                stateBefore = FsrsCardState.valueOf(l.stateBefore),
                reviewedAtEpochMs = ts,
                exerciseMode = l.exerciseMode
            )
        }

        val includeVocab = !includeMixedModules || modeFilter != null || ("vocab_core" in settings.mixedSessionModules)
        val baseStats = if (includeVocab) {
            QuizEngine.buildDailySessionQueue(
                wordbook = wordbook,
                entriesById = entriesById,
                sensesByEntryId = sensesByEntryId,
                sentencesBySenseId = sentencesBySenseId,
                drillsById = drillsById,
                senseStatesById = senseStates,
                drillStatesById = drillStates,
                reviewLogs = reviewLogs,
                dailyNewLimit = settings.dailyNewLimit,
                dailyReviewLimit = settings.dailyReviewLimit,
                now = now,
                modeFilter = modeFilter
            )
        } else {
            QueueStats(0, 0, 0, 0, 0, emptyList())
        }

        val finalStats = if (includeMixedModules && modeFilter == null) {
            val perModeLimit = settings.dailyMixedExamPerMode.coerceIn(1, 15)
            val examModes = listOf(
                ExerciseMode.PUNCTUATION_DRILL,
                ExerciseMode.DICTATION_DRILL,
                ExerciseMode.TRANSLATION_DRILL,
                ExerciseMode.CULTURE_DRILL
            ).filter { it.wireValue in settings.mixedSessionModules }
            val extraItems = ArrayList<QueuedStudyItem>()
            var extraDue = 0
            var extraNew = 0
            for (em in examModes) {
                val emStats = loadExamDrillQueue(
                    mode = em,
                    scopeOverride = settings.examScopes[em.wireValue],
                    activeStageOverride = wordbook.stage,
                    limitOverride = perModeLimit
                )
                val slice = emStats.queue.take(perModeLimit)
                extraItems.addAll(slice)
                extraDue += slice.count { it.bucket != QueueBucket.NEW }
                extraNew += slice.count { it.bucket == QueueBucket.NEW }
            }
            if (extraItems.isEmpty()) {
                baseStats
            } else {
                val baseList = baseStats.queue
                val priorityEnd = baseList.indexOfFirst { it.bucket == QueueBucket.NEW }.let { if (it < 0) baseList.size else it }
                val head = baseList.take(priorityEnd)
                val tail = baseList.drop(priorityEnd)
                val mergedTail = ArrayList<QueuedStudyItem>(tail.size + extraItems.size)
                var ti = 0
                var ei = 0
                while (ti < tail.size || ei < extraItems.size) {
                    repeat(2) { if (ti < tail.size) mergedTail.add(tail[ti++]) }
                    if (ei < extraItems.size) mergedTail.add(extraItems[ei++])
                }
                baseStats.copy(
                    dueReview = baseStats.dueReview + extraDue,
                    newRemaining = baseStats.newRemaining + extraNew,
                    queue = head + mergedTail
                )
            }
        } else {
            baseStats
        }

        SessionLoadResult(
            wordbook = wordbook,
            stats = finalStats,
            autoSwitchedToGrammarWordbook = autoSwitched
        )
    }

    private suspend fun getFilteredExamDrillIds(
        mode: ExerciseMode,
        scopeOverride: ExamScopePref? = null,
        activeStageOverride: String? = null,
        genreFilter: String? = null
    ): List<String> {
        val settings = preferences.getCurrentSettings()
        val activeStage = activeStageOverride ?: contentDao.getWordbook(settings.activeWordbookId)?.stage ?: "senior"
        val rawPref = scopeOverride ?: settings.examScopes[mode.wireValue] ?: ExamScopePref(stage = "auto", scope = "all")
        val pref = if (genreFilter != null) rawPref.copy(genre = genreFilter) else rawPref
        val effStage = ExamScopeFilter.resolveEffectiveStage(pref, activeStage)

        return when (mode) {
            ExerciseMode.PUNCTUATION_DRILL -> contentDao.getAllPunctuationDrills().filter { e ->
                ExamScopeFilter.matches(
                    pref = pref,
                    effectiveStage = effStage,
                    stageTags = json.decodeFromString(e.stageTagsJson),
                    isTextbook = e.isTextbook,
                    textbookVolume = e.textbookVolume
                )
            }.map { it.drillId }
            ExerciseMode.DICTATION_DRILL -> contentDao.getAllDictationDrills().filter { e ->
                ExamScopeFilter.matches(
                    pref = pref,
                    effectiveStage = effStage,
                    stageTags = json.decodeFromString(e.stageTagsJson),
                    isTextbook = e.isTextbook,
                    textbookVolume = e.textbookVolume,
                    genre = e.genre
                )
            }.map { it.drillId }
            ExerciseMode.TRANSLATION_DRILL -> contentDao.getAllTranslationDrills().filter { e ->
                ExamScopeFilter.matches(
                    pref = pref,
                    effectiveStage = effStage,
                    stageTags = json.decodeFromString(e.stageTagsJson),
                    isTextbook = e.isTextbook,
                    textbookVolume = e.textbookVolume
                )
            }.map { it.drillId }
            ExerciseMode.CULTURE_DRILL -> contentDao.getAllCultureDrills().filter { e ->
                ExamScopeFilter.matches(
                    pref = pref,
                    effectiveStage = effStage,
                    stageTags = json.decodeFromString(e.stageTagsJson),
                    isTextbook = e.isTextbook,
                    textbookVolume = e.textbookVolume,
                    category = e.category
                )
            }.map { it.drillId }
            else -> emptyList()
        }
    }

    suspend fun getExamDrillProgress(mode: ExerciseMode): ExamDrillProgress = withContext(Dispatchers.IO) {
        val drillIds = getFilteredExamDrillIds(mode)
        if (drillIds.isEmpty()) return@withContext ExamDrillProgress()
        val drillSet = drillIds.toHashSet()
        val drillStates = stateDao.getAllDrillStates()
        val mastered = drillStates.count {
            it.drillId in drillSet && fsrsEngine.isMastered(FsrsCardState.valueOf(it.state), it.stability)
        }
        val stats = loadExamDrillQueue(mode)
        ExamDrillProgress(
            totalCount = drillIds.size,
            todayPendingCount = stats.queue.size,
            masteredCount = mastered
        )
    }

    suspend fun loadExamDrillQueue(
        mode: ExerciseMode,
        genreFilter: String? = null,
        scopeOverride: ExamScopePref? = null,
        activeStageOverride: String? = null,
        limitOverride: Int? = null
    ): QueueStats = withContext(Dispatchers.IO) {
        val settings = preferences.getCurrentSettings()
        val drillIds = getFilteredExamDrillIds(
            mode = mode,
            scopeOverride = scopeOverride,
            activeStageOverride = activeStageOverride,
            genreFilter = genreFilter
        )
        val drillStates = stateDao.getAllDrillStates().associate { d ->
            d.drillId to StoredCardSummary(
                state = FsrsCardState.valueOf(d.state),
                dueEpochMs = d.dueEpochMs,
                reps = d.reps
            )
        }
        val now = Instant.now()
        val dayStartIso = QuizEngine.getStudyDayStart(now).toString()
        val reviewLogs = stateDao.getReviewLogsSince(dayStartIso).mapNotNull { l ->
            val ts = runCatching { Instant.parse(l.reviewedAtIso).toEpochMilli() }.getOrNull() ?: return@mapNotNull null
            ReviewLogSummary(
                targetType = l.targetType,
                targetId = l.targetId,
                stateBefore = FsrsCardState.valueOf(l.stateBefore),
                reviewedAtEpochMs = ts,
                exerciseMode = l.exerciseMode
            )
        }
        val newLim = limitOverride ?: settings.dailyNewLimit
        val revLim = limitOverride ?: settings.dailyReviewLimit
        QuizEngine.buildStandaloneDrillQueue(
            drillIds = drillIds,
            mode = mode,
            drillStatesById = drillStates,
            reviewLogs = reviewLogs,
            dailyNewLimit = newLim,
            dailyReviewLimit = revLim,
            now = now
        )
    }

    suspend fun loadMistakeRetestQueue(modeFilter: String? = null): List<QueuedStudyItem> =
        withContext(Dispatchers.IO) {
            val active = getMistakeNotebookRecords().filter { it.status == "active" }
            val filtered = when (modeFilter) {
                "vocab" -> active.filter {
                    it.exerciseMode == ExerciseMode.CONTEXT_CHOICE ||
                        it.exerciseMode == ExerciseMode.SAME_CHAR_COMPARE
                }
                "grammar" -> active.filter { it.exerciseMode == ExerciseMode.GRAMMAR_DRILL }
                "punctuation" -> active.filter { it.exerciseMode == ExerciseMode.PUNCTUATION_DRILL }
                "dictation" -> active.filter { it.exerciseMode == ExerciseMode.DICTATION_DRILL }
                "translation" -> active.filter { it.exerciseMode == ExerciseMode.TRANSLATION_DRILL }
                "culture" -> active.filter { it.exerciseMode == ExerciseMode.CULTURE_DRILL }
                null, "all" -> active
                else -> active.filter { it.exerciseMode.wireValue == modeFilter }
            }
            if (filtered.isEmpty()) return@withContext emptyList()
            val senseIds = filtered.filter { it.targetType == "sense" }.map { it.targetId }.distinct()
            val drillIds = filtered.filter { it.targetType == "drill" }.map { it.targetId }.distinct()

            val senseEntryMap = if (senseIds.isNotEmpty()) {
                senseIds.chunked(400)
                    .flatMap { contentDao.getSensesByIds(it) }
                    .associate { it.senseId to it.entryId }
            } else {
                emptyMap()
            }
            val grammarEntryMap = if (drillIds.isNotEmpty()) {
                drillIds.chunked(400)
                    .flatMap { contentDao.getGrammarDrillsByIds(it) }
                    .associate { it.drillId to it.entryId }
            } else {
                emptyMap()
            }
            val punctSet = if (drillIds.isNotEmpty()) {
                drillIds.chunked(400)
                    .flatMap { contentDao.getPunctuationDrillsByIds(it) }
                    .map { it.drillId }
                    .toHashSet()
            } else {
                emptySet()
            }
            val dictSet = if (drillIds.isNotEmpty()) {
                drillIds.chunked(400)
                    .flatMap { contentDao.getDictationDrillsByIds(it) }
                    .map { it.drillId }
                    .toHashSet()
            } else {
                emptySet()
            }
            val transSet = if (drillIds.isNotEmpty()) {
                drillIds.chunked(400)
                    .flatMap { contentDao.getTranslationDrillsByIds(it) }
                    .map { it.drillId }
                    .toHashSet()
            } else {
                emptySet()
            }
            val cultSet = if (drillIds.isNotEmpty()) {
                drillIds.chunked(400)
                    .flatMap { contentDao.getCultureDrillsByIds(it) }
                    .map { it.drillId }
                    .toHashSet()
            } else {
                emptySet()
            }

            filtered.mapNotNull { item ->
                if (item.targetType == "sense") {
                    val entryId = senseEntryMap[item.targetId] ?: return@mapNotNull null
                    QueuedStudyItem(
                        targetType = "sense",
                        targetId = item.targetId,
                        entryId = entryId,
                        bucket = QueueBucket.REVIEW,
                        mode = item.exerciseMode
                    )
                } else {
                    val resolvedMode = when {
                        item.targetId in punctSet -> ExerciseMode.PUNCTUATION_DRILL
                        item.targetId in dictSet -> ExerciseMode.DICTATION_DRILL
                        item.targetId in transSet -> ExerciseMode.TRANSLATION_DRILL
                        item.targetId in cultSet -> ExerciseMode.CULTURE_DRILL
                        item.targetId in grammarEntryMap -> ExerciseMode.GRAMMAR_DRILL
                        else -> return@mapNotNull null
                    }
                    QueuedStudyItem(
                        targetType = "drill",
                        targetId = item.targetId,
                        entryId = grammarEntryMap[item.targetId],
                        bucket = QueueBucket.REVIEW,
                        mode = resolvedMode
                    )
                }
            }
        }

    suspend fun loadBookmarkDrillQueue(): List<QueuedStudyItem> = withContext(Dispatchers.IO) {
        val bms = stateDao.getAllBookmarks().filter { it.targetType == "sense" || it.targetType == "entry" }
        if (bms.isEmpty()) return@withContext emptyList()
        val seenSenseIds = HashSet<String>()
        val result = ArrayList<QueuedStudyItem>()
        for (bm in bms) {
            when (bm.targetType) {
                "sense" -> {
                    val s = contentDao.getSense(bm.targetId) ?: continue
                    val entryEntity = contentDao.getEntry(s.entryId) ?: continue
                    val wbIds = json.decodeFromString<List<String>>(entryEntity.wordbookIdsJson)
                    if (wbIds.isEmpty()) continue
                    val hasSent = contentDao.getSentencesBySense(s.senseId).isNotEmpty()
                    if (hasSent && seenSenseIds.add(s.senseId)) {
                        result.add(
                            QueuedStudyItem(
                                targetType = "sense",
                                targetId = s.senseId,
                                entryId = s.entryId,
                                bucket = QueueBucket.REVIEW,
                                mode = ExerciseMode.CONTEXT_CHOICE
                            )
                        )
                    }
                }
                "entry" -> {
                    val entryEntity = contentDao.getEntry(bm.targetId) ?: continue
                    val wbIds = json.decodeFromString<List<String>>(entryEntity.wordbookIdsJson)
                    if (wbIds.isEmpty()) continue
                    val senses = contentDao.getSensesByEntry(bm.targetId)
                    for (s in senses) {
                        val hasSent = contentDao.getSentencesBySense(s.senseId).isNotEmpty()
                        if (hasSent && seenSenseIds.add(s.senseId)) {
                            result.add(
                                QueuedStudyItem(
                                    targetType = "sense",
                                    targetId = s.senseId,
                                    entryId = s.entryId,
                                    bucket = QueueBucket.REVIEW,
                                    mode = ExerciseMode.CONTEXT_CHOICE
                                )
                            )
                        }
                    }
                }
            }
        }
        result
    }

    suspend fun getBookmarkStratification(): BookmarkStratification = withContext(Dispatchers.IO) {
        val bms = stateDao.getAllBookmarks().filter { it.targetType == "sense" || it.targetType == "entry" }
        if (bms.isEmpty()) return@withContext BookmarkStratification()
        val playableKeys = LinkedHashSet<String>()
        val referenceOnlyKeys = LinkedHashSet<String>()
        for (bm in bms) {
            val key = "${bm.targetType}:${bm.targetId}"
            val isPlayable = when (bm.targetType) {
                "sense" -> {
                    val s = contentDao.getSense(bm.targetId)
                    val entryEntity = s?.let { contentDao.getEntry(it.entryId) }
                    val wbIds = entryEntity?.let { json.decodeFromString<List<String>>(it.wordbookIdsJson) }.orEmpty()
                    s != null && wbIds.isNotEmpty() && contentDao.getSentencesBySense(s.senseId).isNotEmpty()
                }
                "entry" -> {
                    val entryEntity = contentDao.getEntry(bm.targetId)
                    val wbIds = entryEntity?.let { json.decodeFromString<List<String>>(it.wordbookIdsJson) }.orEmpty()
                    wbIds.isNotEmpty() && contentDao.getSensesByEntry(bm.targetId).any {
                        contentDao.getSentencesBySense(it.senseId).isNotEmpty()
                    }
                }
                else -> false
            }
            if (isPlayable) {
                playableKeys.add(key)
            } else {
                referenceOnlyKeys.add(key)
            }
        }
        BookmarkStratification(
            playableCount = playableKeys.size,
            referenceOnlyCount = referenceOnlyKeys.size,
            playableKeys = playableKeys,
            referenceOnlyKeys = referenceOnlyKeys
        )
    }

    suspend fun getMistakeNotebookRecords(): List<ActiveMistakeRecord> = withContext(Dispatchers.IO) {
        val senseStates = stateDao.getAllSenseStates().associateBy { it.senseId }
        val drillStates = stateDao.getAllDrillStates().associateBy { it.drillId }
        val logs = stateDao.getAllReviewLogs()
        val logsByKey = logs.groupBy { "${it.targetType}:${it.targetId}" }
        val allKeys = (
            senseStates.keys.map { "sense:$it" } +
                drillStates.keys.map { "drill:$it" } +
                logsByKey.keys
            ).distinct()

        val result = ArrayList<ActiveMistakeRecord>()
        for (key in allKeys) {
            val parts = key.split(':', limit = 2)
            if (parts.size != 2) continue
            val targetType = parts[0]
            val targetId = parts[1]
            val lapses = if (targetType == "sense") {
                senseStates[targetId]?.lapses ?: 0
            } else {
                drillStates[targetId]?.lapses ?: 0
            }
            val rawLogs = logsByKey[key].orEmpty()
            val eval = MistakeNotebookEngine.evaluate(
                lapses = lapses,
                reviewLogs = rawLogs.map {
                    MistakeLogInput(
                        logId = it.logId,
                        isCorrect = it.isCorrect,
                        rating = it.rating,
                        reviewedAtIso = it.reviewedAtIso,
                        exerciseMode = it.exerciseMode
                    )
                }
            )
            if (eval.status == "none") continue

            val modeWire = eval.latestExerciseMode ?: when {
                targetType == "sense" -> "context_choice"
                targetId.startsWith("d_punct_") -> "punctuation_drill"
                targetId.startsWith("d_dict_") -> "dictation_drill"
                targetId.startsWith("d_trans_") -> "translation_drill"
                targetId.startsWith("d_cult_") -> "culture_drill"
                else -> "grammar_drill"
            }
            val resolvedMode = ExerciseMode.entries.firstOrNull { it.wireValue == modeWire }
                ?: if (targetType == "sense") ExerciseMode.CONTEXT_CHOICE else ExerciseMode.GRAMMAR_DRILL

            result.add(
                ActiveMistakeRecord(
                    targetType = targetType,
                    targetId = targetId,
                    entryId = null,
                    exerciseMode = resolvedMode,
                    lapses = lapses,
                    mistakeCount = eval.mistakeCount,
                    latestReviewedAtIso = eval.latestReviewedAtIso,
                    status = eval.status
                )
            )
        }
        result.sortedWith(
            compareByDescending<ActiveMistakeRecord> { it.lapses }
                .thenByDescending { it.latestReviewedAtIso ?: "" }
        )
    }

    suspend fun getAllGrammarDrillsMap(): Map<String, GrammarDrill> = withContext(Dispatchers.IO) {
        contentDao.getAllGrammarDrills().associate { it.drillId to it.toModel() }
    }

    suspend fun getAllPunctuationDrillsMap(): Map<String, PunctuationDrill> = withContext(Dispatchers.IO) {
        contentDao.getAllPunctuationDrills().associate { it.drillId to it.toModel() }
    }

    suspend fun getAllDictationDrillsMap(): Map<String, DictationDrill> = withContext(Dispatchers.IO) {
        contentDao.getAllDictationDrills().associate { it.drillId to it.toModel() }
    }

    suspend fun getAllTranslationDrillsMap(): Map<String, TranslationDrill> = withContext(Dispatchers.IO) {
        contentDao.getAllTranslationDrills().associate { it.drillId to it.toModel() }
    }

    suspend fun getAllCultureDrillsMap(): Map<String, CultureDrill> = withContext(Dispatchers.IO) {
        contentDao.getAllCultureDrills().associate { it.drillId to it.toModel() }
    }

    suspend fun getLearnVocabCards(groupLimit: Int = 5): List<LearnVocabCard> = withContext(Dispatchers.IO) {
        val settings = preferences.getCurrentSettings()
        val wordbook = contentDao.getWordbook(settings.activeWordbookId)?.toModel()
            ?: contentDao.getAllWordbooks().firstOrNull()?.toModel()
            ?: return@withContext emptyList()
        if (wordbook.entryIds.isEmpty()) return@withContext emptyList()

        val learnedSenseIds = stateDao.getAllSenseStates()
            .filter { it.state != FsrsCardState.New.name || it.reps > 0 }
            .map { it.senseId }
            .toHashSet()
        val entries = wordbook.entryIds.chunked(400).flatMap { contentDao.getEntriesByIds(it) }
            .associateBy { it.entryId }
        val senses = wordbook.entryIds.chunked(400).flatMap { contentDao.getSensesByEntryIds(it) }
            .groupBy { it.entryId }
        val sentences = wordbook.entryIds.chunked(400).flatMap { contentDao.getSentencesByEntryIds(it) }
            .map { it.toModel() }
            .groupBy { it.senseId }

        val cards = ArrayList<LearnVocabCard>(groupLimit)
        for (entryId in wordbook.entryIds) {
            if (cards.size >= groupLimit) break
            val entryEntity = entries[entryId] ?: continue
            val branches = json.decodeFromString<List<EtymologyBranch>>(entryEntity.etymologyBranchesJson)
            val sealKey = branches.firstOrNull()?.sealGlyphKey
            val sealPathD = sealKey?.let { contentDao.getSealGlyph(it)?.pathD }
            for (sEntity in senses[entryId].orEmpty()) {
                if (cards.size >= groupLimit) break
                if (sEntity.senseId in learnedSenseIds) continue
                val sense = sEntity.toModel()
                val sample = sentences[sense.senseId]?.firstOrNull { it.source.isTextbook }
                    ?: sentences[sense.senseId]?.firstOrNull()
                    ?: continue
                cards.add(
                    LearnVocabCard(
                        entryId = entryEntity.entryId,
                        char = entryEntity.char,
                        radical = entryEntity.radical,
                        idsDecomposition = entryEntity.idsDecomposition,
                        sealGlyphKey = sealKey,
                        sealPathD = sealPathD,
                        sense = sense,
                        sampleSentence = sample
                    )
                )
            }
        }
        cards
    }

    suspend fun getLearnCultureCategorySummaries(): List<LearnCultureCategorySummary> = withContext(Dispatchers.IO) {
        val drills = contentDao.getAllCultureDrills()
        val states = stateDao.getAllDrillStates().associateBy { it.drillId }
        CultureEngine.CATEGORIES.map { (cat, label) ->
            val items = drills.filter { it.category == cat }
            val learned = items.count { d ->
                val st = states[d.drillId]
                st != null && (st.state != FsrsCardState.New.name || st.reps > 0)
            }
            val mastered = items.count { d ->
                val st = states[d.drillId]
                st != null && fsrsEngine.isMastered(FsrsCardState.valueOf(st.state), st.stability)
            }
            LearnCultureCategorySummary(
                category = cat,
                label = label,
                totalCount = items.size,
                learnedCount = learned,
                masteredCount = mastered
            )
        }
    }

    suspend fun getLearnCultureCards(category: String, groupLimit: Int = 5): List<CultureDrill> =
        withContext(Dispatchers.IO) {
            val all = if (category == "all") {
                contentDao.getAllCultureDrills()
            } else {
                contentDao.getCultureDrillsByCategory(category)
            }
            val learnedIds = stateDao.getAllDrillStates()
                .filter { it.state != FsrsCardState.New.name || it.reps > 0 }
                .map { it.drillId }
                .toHashSet()
            val unlearned = all.filter { it.drillId !in learnedIds }
            unlearned.take(groupLimit).map { it.toModel() }
        }

    /**
     * Commits a v1.3.0 Learn-tab card action (`study_learn` bridge).
     * Includes `onlyIfNew` protection: if the card already exists with `state != New` or `reps > 0`,
     * it is left untouched so mastered stability/lapses are never reset.
     *
     * @return `true` if a new study_learn state and log were written, `false` if skipped.
     */
    suspend fun commitStudyLearn(
        targetType: String,
        targetId: String,
        action: String = "learn_tomorrow"
    ): Boolean = withContext(Dispatchers.IO) {
        val now = Instant.now()
        val nowIso = now.toString()
        val nextSnap = fsrsEngine.buildStudyLearnSnapshot(now = now, action = action)
        var committed = false
        database.withTransaction {
            if (targetType == "sense") {
                val existing = stateDao.getSenseState(targetId)
                if (existing != null && (existing.state != FsrsCardState.New.name || existing.reps > 0)) {
                    return@withTransaction
                }
                stateDao.upsertSenseState(
                    SenseStateEntity(
                        senseId = targetId,
                        state = nextSnap.state.name,
                        dueEpochMs = nextSnap.due.toEpochMilli(),
                        dueIso = nextSnap.due.toString(),
                        stability = nextSnap.stability,
                        difficulty = nextSnap.difficulty,
                        elapsedDays = nextSnap.elapsedDays,
                        scheduledDays = nextSnap.scheduledDays,
                        learningSteps = 0,
                        reps = nextSnap.reps,
                        lapses = existing?.lapses ?: 0,
                        lastReviewIso = nowIso,
                        recentSentenceIdsJson = existing?.recentSentenceIdsJson ?: "[]"
                    )
                )
            } else {
                val existing = stateDao.getDrillState(targetId)
                if (existing != null && (existing.state != FsrsCardState.New.name || existing.reps > 0)) {
                    return@withTransaction
                }
                stateDao.upsertDrillState(
                    DrillStateEntity(
                        drillId = targetId,
                        state = nextSnap.state.name,
                        dueEpochMs = nextSnap.due.toEpochMilli(),
                        dueIso = nextSnap.due.toString(),
                        stability = nextSnap.stability,
                        difficulty = nextSnap.difficulty,
                        elapsedDays = nextSnap.elapsedDays,
                        scheduledDays = nextSnap.scheduledDays,
                        learningSteps = 0,
                        reps = nextSnap.reps,
                        lapses = existing?.lapses ?: 0,
                        lastReviewIso = nowIso
                    )
                )
            }
            stateDao.upsertReviewLog(
                ReviewLogEntity(
                    logId = "log_${UUID.randomUUID()}",
                    targetType = targetType,
                    targetId = targetId,
                    exerciseMode = "study_learn",
                    sentenceId = null,
                    rating = 3,
                    stateBefore = FsrsCardState.New.name,
                    dueBeforeIso = nowIso,
                    stabilityBefore = 0.0,
                    difficultyBefore = 0.0,
                    elapsedDays = 0.0,
                    scheduledDays = nextSnap.scheduledDays,
                    responseMs = 0L,
                    usedHint = false,
                    isCorrect = true,
                    reviewedAtIso = nowIso
                )
            )
            committed = true
        }
        if (committed) {
            WidgetRefreshHelper.refreshAsync(context)
        }
        committed
    }

    suspend fun countYesterdayStudyLearnDue(now: Instant = Instant.now()): Int =
        withContext(Dispatchers.IO) {
            val todayStartMs = QuizEngine.getStudyDayStart(now).toEpochMilli()
            val yesterdayStartInstant = QuizEngine.getStudyDayStart(now.minusSeconds(86_400L))
            val yesterdayStartMs = yesterdayStartInstant.toEpochMilli()
            val nowMs = now.toEpochMilli()
            val latestLearnByKey = HashMap<String, Long>()
            for (log in stateDao.getReviewLogsSince(yesterdayStartInstant.toString())) {
                if (log.exerciseMode != "study_learn") continue
                val ts = runCatching { Instant.parse(log.reviewedAtIso).toEpochMilli() }.getOrNull() ?: continue
                val key = "${log.targetType}:${log.targetId}"
                val prev = latestLearnByKey[key]
                if (prev == null || ts > prev) {
                    latestLearnByKey[key] = ts
                }
            }
            if (latestLearnByKey.isEmpty()) return@withContext 0
            val senseStates = stateDao.getAllSenseStates().associateBy { it.senseId }
            val drillStates = stateDao.getAllDrillStates().associateBy { it.drillId }
            latestLearnByKey.count { (key, ts) ->
                if (ts < yesterdayStartMs || ts >= todayStartMs) return@count false
                val parts = key.split(':', limit = 2)
                if (parts.size != 2) return@count false
                val dueMs = if (parts[0] == "sense") {
                    senseStates[parts[1]]?.dueEpochMs
                } else {
                    drillStates[parts[1]]?.dueEpochMs
                }
                dueMs != null && dueMs <= nowMs
            }
        }

    suspend fun computeBadgeMetrics(): BadgeMetrics = withContext(Dispatchers.IO) {
        val logs = stateDao.getAllReviewLogs()
        val maxStreak = BadgesEngine.computeMaxStreakDays(logs.map { it.reviewedAtIso })
        val coreSenseIds = contentDao.getCoreCurriculumSenses().map { it.senseId }.toHashSet()
        val masteredCore = stateDao.getAllSenseStates().count {
            it.senseId in coreSenseIds &&
                fsrsEngine.isMastered(FsrsCardState.valueOf(it.state), it.stability)
        }
        val bookmarkedPassageIds = stateDao.getAllBookmarks()
            .filter { it.targetType == "passage" }
            .map { it.targetId }
            .toSet()
        val readPassageIds = preferences.getCurrentSettings().readPassageIds
        val engagedPassages = (bookmarkedPassageIds + readPassageIds).size
        val resolvedMistakes = getMistakeNotebookRecords().count { it.status == "resolved" }
        val drillStates = stateDao.getAllDrillStates()
        val masteredPunct = drillStates.count {
            it.drillId.startsWith("d_punct_") &&
                fsrsEngine.isMastered(FsrsCardState.valueOf(it.state), it.stability)
        }
        val masteredDict = drillStates.count {
            it.drillId.startsWith("d_dict_") &&
                fsrsEngine.isMastered(FsrsCardState.valueOf(it.state), it.stability)
        }
        val masteredTransCult = drillStates.count {
            (it.drillId.startsWith("d_trans_") || it.drillId.startsWith("d_cult_")) &&
                fsrsEngine.isMastered(FsrsCardState.valueOf(it.state), it.stability)
        }
        BadgeMetrics(
            maxStreakDays = maxStreak,
            masteredCoreSenses = masteredCore,
            engagedPassages = engagedPassages,
            resolvedMistakes = resolvedMistakes,
            masteredPunctuationDrills = masteredPunct,
            masteredDictationDrills = masteredDict,
            masteredTranslationAndCultureDrills = masteredTransCult
        )
    }

    suspend fun getAllSenseStatesMap(): Map<String, String> = withContext(Dispatchers.IO) {
        stateDao.getAllSenseStates().associate { st ->
            val cardState = FsrsCardState.valueOf(st.state)
            val status = when {
                fsrsEngine.isMastered(cardState, st.stability) -> "mastered"
                st.reps > 0 -> "learning"
                else -> "new"
            }
            st.senseId to status
        }
    }

    suspend fun getAllSensesMap(): Map<String, Pair<String, Sense>> = withContext(Dispatchers.IO) {
        contentDao.getSensesByPack("core-exam-v1").associate { it.senseId to (it.entryId to it.toModel()) }
    }

    suspend fun getEntriesWithDetailsMapCache(): Map<String, EntryEntity> = withContext(Dispatchers.IO) {
        contentDao.getEntriesByPack("core-exam-v1").associateBy { it.entryId }
    }

    suspend fun getEntriesByIdsMap(entryIds: Collection<String>): Map<String, EntryEntity> =
        withContext(Dispatchers.IO) {
            val clean = entryIds.filter { it.isNotBlank() }.distinct()
            if (clean.isEmpty()) return@withContext emptyMap()
            clean.chunked(400)
                .flatMap { contentDao.getEntriesByIds(it) }
                .associateBy { it.entryId }
        }

    suspend fun getSensesByIdsMap(senseIds: Collection<String>): Map<String, Pair<String, Sense>> =
        withContext(Dispatchers.IO) {
            val clean = senseIds.filter { it.isNotBlank() }.distinct()
            if (clean.isEmpty()) return@withContext emptyMap()
            clean.chunked(400)
                .flatMap { contentDao.getSensesByIds(it) }
                .associate { it.senseId to (it.entryId to it.toModel()) }
        }

    suspend fun getSenseIdsByEntryIdsMap(entryIds: Collection<String>): Map<String, List<String>> =
        withContext(Dispatchers.IO) {
            val clean = entryIds.filter { it.isNotBlank() }.distinct()
            if (clean.isEmpty()) return@withContext emptyMap()
            val result = HashMap<String, ArrayList<String>>(clean.size)
            for (chunk in clean.chunked(400)) {
                for (sense in contentDao.getSensesByEntryIds(chunk)) {
                    result.getOrPut(sense.entryId) { ArrayList(4) }.add(sense.senseId)
                }
            }
            result
        }

    suspend fun getPassagesMapCache(): Map<String, Passage> = withContext(Dispatchers.IO) {
        val list = mutableListOf<Passage>()
        contentDao.observePassages().let {
            // Read snapshot safely via contentDao queries
            contentDao.getAllPassagesSnapshot().forEach { list.add(it.toModel()) }
        }
        list.associateBy { it.passageId }
    }

    suspend fun getDailyWidgetSnapshot(now: Instant = Instant.now()): DailyWidgetSnapshot? =
        withContext(Dispatchers.IO) {
            val entries = contentDao.getEntriesByPack("core-exam-v1").sortedBy { it.entryId }
            if (entries.isEmpty()) return@withContext null
            val todayCst = LocalDate.now(ExamCountdown.SHANGHAI_ZONE).toString()
            val idx = (QuizEngine.deterministicHash("daily:$todayCst") % entries.size.toUInt()).toInt()
            val chosen = entries[idx]
            val senses = contentDao.getSensesByEntry(chosen.entryId).map { it.toModel() }
            val primarySense = senses.firstOrNull()
            val sentences = contentDao.getSentencesByEntry(chosen.entryId).map { it.toModel() }
            val preferredSent = sentences.firstOrNull { it.source.isTextbook } ?: sentences.firstOrNull()

            val nowMs = now.toEpochMilli()
            val senseDue = stateDao.getAllSenseStates().count {
                it.state != FsrsCardState.New.name && it.dueEpochMs <= nowMs
            }
            val drillDue = stateDao.getAllDrillStates().count {
                it.state != FsrsCardState.New.name && it.dueEpochMs <= nowMs
            }

            val settings = preferences.getCurrentSettings()
            val goal = settings.examGoal?.takeIf { it.enabled && ExamCountdown.isValidIsoDate(it.targetDate) }
            val countdown = goal?.let { ExamCountdown.compute(it.targetDate, now) }

            DailyWidgetSnapshot(
                entryId = chosen.entryId,
                char = chosen.char,
                pinyin = primarySense?.pinyin.orEmpty(),
                gloss = primarySense?.gloss.orEmpty(),
                quoteText = preferredSent?.text,
                quoteWork = preferredSent?.source?.work,
                dueCount = senseDue + drillDue,
                examLabel = goal?.label,
                examDaysRemaining = countdown?.daysRemaining,
                examStatusLabel = countdown?.statusLabel,
                themeStyle = settings.themeStyle,
                colorMode = settings.colorMode
            )
        }

    suspend fun buildQuestionForItem(
        item: QueuedStudyItem,
        wordbook: Wordbook?
    ): BuiltQuestion? = withContext(Dispatchers.IO) {
        if (item.mode == ExerciseMode.PUNCTUATION_DRILL) {
            val drill = contentDao.getPunctuationDrill(item.targetId)?.toModel() ?: return@withContext null
            return@withContext BuiltQuestion.PunctuationDrillQuestion(drill)
        }
        if (item.mode == ExerciseMode.DICTATION_DRILL) {
            val drill = contentDao.getDictationDrill(item.targetId)?.toModel() ?: return@withContext null
            return@withContext BuiltQuestion.DictationDrillQuestion(drill)
        }
        if (item.mode == ExerciseMode.TRANSLATION_DRILL) {
            val drill = contentDao.getTranslationDrill(item.targetId)?.toModel() ?: return@withContext null
            return@withContext BuiltQuestion.TranslationDrillQuestion(drill)
        }
        if (item.mode == ExerciseMode.CULTURE_DRILL) {
            val drill = contentDao.getCultureDrill(item.targetId)?.toModel() ?: return@withContext null
            return@withContext QuizEngine.buildCultureDrillQuestion(drill)
        }
        if (item.targetType == "drill" || item.mode == ExerciseMode.GRAMMAR_DRILL) {
            val drill = contentDao.getGrammarDrill(item.targetId)?.toModel() ?: return@withContext null
            return@withContext QuizEngine.buildGrammarDrillQuestion(drill)
        }

        val senseEntity = contentDao.getSense(item.targetId) ?: return@withContext null
        val targetSense = senseEntity.toModel()
        val entryEntity = contentDao.getEntry(senseEntity.entryId) ?: return@withContext null
        val entrySenses = contentDao.getSensesByEntry(entryEntity.entryId).map { it.toModel() }
        val entry = entryEntity.toModel(entrySenses)
        val entrySentences = contentDao.getSentencesByEntry(entry.entryId).map { it.toModel() }
        val senseState = stateDao.getSenseState(targetSense.senseId)
        val reps = senseState?.reps ?: 0

        if (item.mode == ExerciseMode.SAME_CHAR_COMPARE) {
            val compareQ = QuizEngine.buildSameCharCompareQuestion(
                entry = entry,
                targetSense = targetSense,
                entrySenses = entrySenses,
                entrySentences = entrySentences,
                reps = reps
            )
            if (compareQ != null) return@withContext compareQ
        }

        val targetSentences = entrySentences.filter { it.senseId == targetSense.senseId }
        val recentIds = senseState?.let {
            json.decodeFromString<List<String>>(it.recentSentenceIdsJson)
        }.orEmpty()
        val chosenSentence = QuizEngine.selectSentenceForSense(
            allSenseSentences = targetSentences,
            recentSentenceIds = recentIds,
            reps = reps,
            activeWordbook = wordbook
        ) ?: return@withContext null

        val conflictSenses = targetSense.conflictGroup?.let { cg ->
            contentDao.getSensesByConflictGroup(cg).map { it.toModel() }
        }.orEmpty()
        val allSenseEntities = contentDao.getSensesByPack("core-exam-v1")
        val allSenses = allSenseEntities.map { it.toModel() }
        val wbEntrySet = wordbook?.entryIds?.toHashSet().orEmpty()
        val wbSenses = allSenseEntities.filter { it.entryId in wbEntrySet }.map { it.toModel() }

        QuizEngine.buildContextChoiceQuestion(
            entry = entry,
            targetSense = targetSense,
            sentence = chosenSentence,
            sameEntrySenses = entrySenses,
            conflictGroupSenses = conflictSenses,
            wordbookSenses = wbSenses,
            allSenses = allSenses
        )
    }

    suspend fun getRatingPreviews(
        targetType: String,
        targetId: String
    ): Map<Int, RatingPreview> = withContext(Dispatchers.IO) {
        val settings = preferences.getCurrentSettings()
        val now = Instant.now()
        val snapshot = if (targetType == "sense") {
            stateDao.getSenseState(targetId)?.toSnapshot()
        } else {
            stateDao.getDrillState(targetId)?.toSnapshot()
        }
        val seed = FsrsEngine.computeFuzzSeed(targetId, snapshot?.reps ?: 0, now)
        fsrsEngine.previewAllRatings(snapshot, now, settings.enableFuzz, seed)
    }

    suspend fun commitReview(
        targetType: String,
        targetId: String,
        exerciseMode: ExerciseMode,
        sentenceId: String?,
        rating: Int,
        responseMs: Long,
        usedHint: Boolean,
        isCorrect: Boolean,
        isRetry: Boolean = false
    ) = withContext(Dispatchers.IO) {
        if (isRetry) {
            // Same-session retry reinforcement: do not duplicate review_logs or alter tomorrow's due date.
            return@withContext
        }
        val now = Instant.now()
        val nowIso = now.toString()
        val settings = preferences.getCurrentSettings()

        database.withTransaction {
            if (targetType == "sense") {
                val prevEntity = stateDao.getSenseState(targetId)
                val prevSnap = prevEntity?.toSnapshot()
                val seed = FsrsEngine.computeFuzzSeed(targetId, prevSnap?.reps ?: 0, now)
                val nextSnap = fsrsEngine.review(prevSnap, rating, now, settings.enableFuzz, seed)
                val prevRecent = prevEntity?.let {
                    json.decodeFromString<List<String>>(it.recentSentenceIdsJson)
                }.orEmpty()
                val nextRecent = if (sentenceId != null) {
                    QuizEngine.updateRecentSentenceIds(prevRecent, sentenceId)
                } else {
                    prevRecent
                }

                stateDao.upsertSenseState(
                    SenseStateEntity(
                        senseId = targetId,
                        state = nextSnap.state.name,
                        dueEpochMs = nextSnap.due.toEpochMilli(),
                        dueIso = nextSnap.due.toString(),
                        stability = nextSnap.stability,
                        difficulty = nextSnap.difficulty,
                        elapsedDays = nextSnap.elapsedDays,
                        scheduledDays = nextSnap.scheduledDays,
                        learningSteps = nextSnap.learningSteps,
                        reps = nextSnap.reps,
                        lapses = nextSnap.lapses,
                        lastReviewIso = nowIso,
                        recentSentenceIdsJson = json.encodeToString(nextRecent)
                    )
                )

                stateDao.upsertReviewLog(
                    ReviewLogEntity(
                        logId = "log_${UUID.randomUUID()}",
                        targetType = targetType,
                        targetId = targetId,
                        exerciseMode = exerciseMode.wireValue,
                        sentenceId = sentenceId,
                        rating = rating,
                        stateBefore = (prevSnap?.state ?: FsrsCardState.New).name,
                        dueBeforeIso = (prevSnap?.due ?: now).toString(),
                        stabilityBefore = prevSnap?.stability ?: 0.0,
                        difficultyBefore = prevSnap?.difficulty ?: 0.0,
                        elapsedDays = nextSnap.elapsedDays,
                        scheduledDays = nextSnap.scheduledDays,
                        responseMs = responseMs,
                        usedHint = usedHint,
                        isCorrect = isCorrect,
                        reviewedAtIso = nowIso
                    )
                )
            } else {
                val prevEntity = stateDao.getDrillState(targetId)
                val prevSnap = prevEntity?.toSnapshot()
                val seed = FsrsEngine.computeFuzzSeed(targetId, prevSnap?.reps ?: 0, now)
                val nextSnap = fsrsEngine.review(prevSnap, rating, now, settings.enableFuzz, seed)

                stateDao.upsertDrillState(
                    DrillStateEntity(
                        drillId = targetId,
                        state = nextSnap.state.name,
                        dueEpochMs = nextSnap.due.toEpochMilli(),
                        dueIso = nextSnap.due.toString(),
                        stability = nextSnap.stability,
                        difficulty = nextSnap.difficulty,
                        elapsedDays = nextSnap.elapsedDays,
                        scheduledDays = nextSnap.scheduledDays,
                        learningSteps = nextSnap.learningSteps,
                        reps = nextSnap.reps,
                        lapses = nextSnap.lapses,
                        lastReviewIso = nowIso
                    )
                )

                stateDao.upsertReviewLog(
                    ReviewLogEntity(
                        logId = "log_${UUID.randomUUID()}",
                        targetType = targetType,
                        targetId = targetId,
                        exerciseMode = exerciseMode.wireValue,
                        sentenceId = null,
                        rating = rating,
                        stateBefore = (prevSnap?.state ?: FsrsCardState.New).name,
                        dueBeforeIso = (prevSnap?.due ?: now).toString(),
                        stabilityBefore = prevSnap?.stability ?: 0.0,
                        difficultyBefore = prevSnap?.difficulty ?: 0.0,
                        elapsedDays = nextSnap.elapsedDays,
                        scheduledDays = nextSnap.scheduledDays,
                        responseMs = responseMs,
                        usedHint = usedHint,
                        isCorrect = isCorrect,
                        reviewedAtIso = nowIso
                    )
                )
            }
        }
        WidgetRefreshHelper.refreshAsync(context)
    }

    suspend fun isBookmarked(targetType: String, targetId: String): Boolean =
        withContext(Dispatchers.IO) { stateDao.getBookmark(targetType, targetId) != null }

    suspend fun toggleBookmark(
        targetType: String,
        targetId: String,
        note: String? = null
    ): Boolean =
        withContext(Dispatchers.IO) {
            val existing = stateDao.getBookmark(targetType, targetId)
            if (existing != null) {
                stateDao.deleteBookmark(targetType, targetId)
                false
            } else {
                stateDao.upsertBookmark(
                    BookmarkEntity(
                        targetType = targetType,
                        targetId = targetId,
                        note = note?.takeIf { it.isNotBlank() },
                        createdAtIso = Instant.now().toString()
                    )
                )
                true
            }
        }

    suspend fun getEntryWithDetails(entryId: String): Pair<Entry, List<Sentence>>? =
        withContext(Dispatchers.IO) {
            val e = contentDao.getEntry(entryId) ?: return@withContext null
            val senses = contentDao.getSensesByEntry(entryId).map { it.toModel() }
            val sentences = contentDao.getSentencesByEntry(entryId).map { it.toModel() }
            e.toModel(senses) to sentences
        }

    suspend fun getSealGlyphPathD(glyphKey: String?): String? = withContext(Dispatchers.IO) {
        if (glyphKey.isNullOrBlank()) return@withContext null
        contentDao.getSealGlyph(glyphKey)?.pathD
    }

    suspend fun getPassage(passageId: String): Passage? = withContext(Dispatchers.IO) {
        contentDao.getPassage(passageId)?.toModel()
    }

    suspend fun getLexiconItemsByIds(entryIds: List<String>): List<LexiconIndexEntity> =
        withContext(Dispatchers.IO) {
            if (entryIds.isEmpty()) return@withContext emptyList()
            val fetched = entryIds.distinct().chunked(400)
                .flatMap { contentDao.getLexiconByIds(it) }
                .associateBy { it.entryId }
            entryIds.mapNotNull { fetched[it] }
        }

    suspend fun lookupCharEntries(surface: String): List<Pair<Entry, List<Sentence>>> =
        withContext(Dispatchers.IO) {
            val clean = surface.trim()
            if (clean.isEmpty()) return@withContext emptyList()
            val matches = contentDao.findLexiconByExactChar(clean)
            matches.take(3).mapNotNull { idx -> getEntryWithDetails(idx.entryId) }
        }

    private fun escapeLikePattern(raw: String): String =
        raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    suspend fun searchLexicon(
        query: String,
        scope: String = "all",
        category: String = "all",
        limit: Int = 80,
        offset: Int = 0
    ): List<LexiconIndexEntity> = withContext(Dispatchers.IO) {
        val cleanQ = query.trim()
        val safeLimit = limit.coerceIn(1, 500)
        val safeOffset = offset.coerceAtLeast(0)
        val args = ArrayList<Any>(16)
        val whereClauses = ArrayList<String>(4)

        when (scope) {
            "core" -> whereClauses.add("sourceTier = 0")
            "textbook" -> whereClauses.add("hasTextbookAlign = 1")
            "shuowen" -> whereClauses.add("sourceTier = 2")
        }
        if (category != "all") {
            whereClauses.add("category = ?")
            args.add(category)
        }

        if (cleanQ.isEmpty()) {
            val whereSql = if (whereClauses.isEmpty()) "" else "WHERE ${whereClauses.joinToString(" AND ")}"
            val sql = """
                SELECT * FROM lexicon_index
                $whereSql
                ORDER BY sourceTier ASC, senseCount DESC, entryId ASC
                LIMIT ? OFFSET ?
            """.trimIndent()
            args.add(safeLimit)
            args.add(safeOffset)
            return@withContext contentDao.rawSearchLexicon(SimpleSQLiteQuery(sql, args.toTypedArray()))
        }

        val asciiTokens = if (PinyinNormalizer.isAsciiPinyinQuery(cleanQ)) {
            PinyinNormalizer.normalize(cleanQ).split(' ').filter { it.isNotBlank() }
        } else {
            emptyList()
        }
        val asciiQ = asciiTokens.firstOrNull().orEmpty()
        val escapedQ = escapeLikePattern(cleanQ)
        val escapedAsciiQ = escapeLikePattern(asciiQ)
        val ftsMatchExpr = buildFtsMatchExpression(cleanQ, asciiQ)
        val likeLiteral = "%$escapedQ%"
        val tradLiteral = "%/$escapedQ/%"

        val baseWhereClauses = ArrayList<String>(whereClauses)

        // Phase 1: Pure FTS4 MATCH query (never OR'd with LIKE so SQLite uses the FTS index, P1-18)
        val ftsRows = if (ftsMatchExpr != null) {
            val ftsArgs = ArrayList<Any>(16)
            val ftsWhere = ArrayList<String>(baseWhereClauses)
            if (category != "all") ftsArgs.add(category)
            ftsWhere.add("entryId IN (SELECT entryId FROM lexicon_fts WHERE lexicon_fts MATCH ?)")
            ftsArgs.add(ftsMatchExpr)

            val ftsRank = StringBuilder("CASE ")
            ftsRank.append("WHEN char = ? THEN 0 ")
            ftsArgs.add(cleanQ)
            ftsRank.append("WHEN primaryTradForm = ? OR '/' || tradForms || '/' LIKE ? ESCAPE '\\' THEN 1 ")
            ftsArgs.add(cleanQ)
            ftsArgs.add(tradLiteral)
            ftsRank.append("WHEN radical = ? ")
            ftsArgs.add(cleanQ)
            if (asciiTokens.isNotEmpty()) {
                val exactSyllaConds = asciiTokens.joinToString(" OR ") { "' ' || pinyinNorm || ' ' LIKE ? ESCAPE '\\'" }
                ftsRank.append("OR ($exactSyllaConds) ")
                asciiTokens.forEach { tok -> ftsArgs.add("% ${escapeLikePattern(tok)} %") }
            }
            ftsRank.append("THEN 2 ")
            ftsRank.append("WHEN char LIKE ? ESCAPE '\\' THEN 3 ")
            ftsArgs.add("$escapedQ%")
            if (asciiQ.isNotEmpty()) {
                ftsRank.append("WHEN ' ' || pinyinNorm || ' ' LIKE ? ESCAPE '\\' THEN 4 ")
                ftsArgs.add("% $escapedAsciiQ%")
            }
            ftsRank.append("WHEN previewGloss LIKE ? ESCAPE '\\' THEN 5 ELSE 6 END")
            ftsArgs.add(likeLiteral)

            val ftsSql = """
                SELECT * FROM lexicon_index
                WHERE ${ftsWhere.joinToString(" AND ")}
                ORDER BY $ftsRank ASC, sourceTier ASC, hasTextbookAlign DESC, senseCount DESC, entryId ASC
                LIMIT ? OFFSET ?
            """.trimIndent()
            ftsArgs.add(safeLimit)
            ftsArgs.add(safeOffset)
            runCatching {
                contentDao.rawSearchLexicon(SimpleSQLiteQuery(ftsSql, ftsArgs.toTypedArray()))
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        if (ftsRows.size >= safeLimit) {
            return@withContext ftsRows
        }

        // Phase 2: Escaped LIKE supplement when FTS returns fewer than `safeLimit`
        val matchBranches = ArrayList<String>(5)
        matchBranches.add("char = ?")
        args.add(cleanQ)
        matchBranches.add("'/' || tradForms || '/' LIKE ? ESCAPE '\\'")
        args.add(tradLiteral)
        matchBranches.add("radical = ?")
        args.add(cleanQ)
        matchBranches.add("previewGloss LIKE ? ESCAPE '\\'")
        args.add(likeLiteral)
        if (asciiQ.isNotEmpty()) {
            matchBranches.add("' ' || pinyinNorm || ' ' LIKE ? ESCAPE '\\'")
            args.add("%$escapedAsciiQ%")
        }
        whereClauses.add("(${matchBranches.joinToString(" OR ")})")

        val rankCaseParts = StringBuilder("CASE ")
        rankCaseParts.append("WHEN char = ? THEN 0 ")
        args.add(cleanQ)
        rankCaseParts.append("WHEN primaryTradForm = ? OR '/' || tradForms || '/' LIKE ? ESCAPE '\\' THEN 1 ")
        args.add(cleanQ)
        args.add(tradLiteral)
        rankCaseParts.append("WHEN radical = ? ")
        args.add(cleanQ)
        if (asciiTokens.isNotEmpty()) {
            val exactSyllaConds = asciiTokens.joinToString(" OR ") { "' ' || pinyinNorm || ' ' LIKE ? ESCAPE '\\'" }
            rankCaseParts.append("OR ($exactSyllaConds) ")
            asciiTokens.forEach { tok -> args.add("% ${escapeLikePattern(tok)} %") }
        }
        rankCaseParts.append("THEN 2 ")
        rankCaseParts.append("WHEN char LIKE ? ESCAPE '\\' THEN 3 ")
        args.add("$escapedQ%")
        if (asciiQ.isNotEmpty()) {
            rankCaseParts.append("WHEN ' ' || pinyinNorm || ' ' LIKE ? ESCAPE '\\' THEN 4 ")
            args.add("% $escapedAsciiQ%")
        }
        rankCaseParts.append("WHEN previewGloss LIKE ? ESCAPE '\\' THEN 5 ELSE 6 END")
        args.add(likeLiteral)

        val whereSql = "WHERE ${whereClauses.joinToString(" AND ")}"
        val remaining = (safeLimit - ftsRows.size).coerceAtLeast(1)
        val likeOffset = if (ftsRows.isEmpty()) safeOffset else 0
        val sql = """
            SELECT * FROM lexicon_index
            $whereSql
            ORDER BY $rankCaseParts ASC, sourceTier ASC, hasTextbookAlign DESC, senseCount DESC, entryId ASC
            LIMIT ? OFFSET ?
        """.trimIndent()
        args.add(if (ftsRows.isEmpty()) safeLimit else remaining + ftsRows.size)
        args.add(likeOffset)

        val likeRows = runCatching {
            contentDao.rawSearchLexicon(SimpleSQLiteQuery(sql, args.toTypedArray()))
        }.getOrElse {
            emptyList()
        }

        if (ftsRows.isEmpty()) return@withContext likeRows
        val seen = ftsRows.mapTo(HashSet(ftsRows.size)) { it.entryId }
        val merged = ArrayList<LexiconIndexEntity>(safeLimit)
        merged.addAll(ftsRows)
        for (row in likeRows) {
            if (merged.size >= safeLimit) break
            if (seen.add(row.entryId)) merged.add(row)
        }
        return@withContext merged
    }

    private fun buildFtsMatchExpression(cleanQ: String, asciiQ: String): String? {
        val parts = ArrayList<String>(6)
        if (PinyinNormalizer.isAsciiPinyinQuery(cleanQ) && asciiQ.isNotEmpty()) {
            for (tok in PinyinNormalizer.normalize(cleanQ).split(' ')) {
                val safe = tok.filter { it in 'a'..'z' || it in '0'..'9' }
                if (safe.isNotEmpty()) parts.add("$safe*")
            }
        } else {
            var idx = 0
            while (idx < cleanQ.length && parts.size < 6) {
                val cp = cleanQ.codePointAt(idx)
                val count = Character.charCount(cp)
                if (Character.isLetterOrDigit(cp)) {
                    val tok = String(Character.toChars(cp))
                    if (Character.isIdeographic(cp)) {
                        parts.add(tok)
                    }
                }
                idx += count
            }
            if (parts.isEmpty() && asciiQ.isNotEmpty()) {
                parts.add("$asciiQ*")
            }
        }
        return if (parts.isEmpty()) null else parts.distinct().joinToString(" ")
    }

    private fun WordbookEntity.toModel(): Wordbook = Wordbook(
        wordbookId = wordbookId,
        title = title,
        stage = stage,
        kind = kind,
        textbookVolume = textbookVolume,
        description = description,
        entryIds = json.decodeFromString(entryIdsJson),
        drillIds = json.decodeFromString(drillIdsJson),
        order = orderIndex
    )

    private fun EntryEntity.toModel(senses: List<Sense>): Entry = Entry(
        entryId = entryId,
        char = char,
        category = category,
        stageTags = json.decodeFromString(stageTagsJson),
        wordbookIds = json.decodeFromString(wordbookIdsJson),
        radical = radical,
        idsDecomposition = idsDecomposition,
        etymologyBranches = json.decodeFromString<List<EtymologyBranch>>(etymologyBranchesJson),
        senses = senses
    )

    private fun SenseEntity.toModel(): Sense = Sense(
        senseId = senseId,
        branchId = branchId,
        tradForm = tradForm,
        pinyin = pinyin,
        pos = pos,
        gloss = gloss,
        textbookGlossAlign = textbookGlossAlign,
        stageTags = json.decodeFromString(stageTagsJson),
        grammarTags = json.decodeFromString(grammarTagsJson),
        mnemonicTip = mnemonicTip,
        extraDistractors = json.decodeFromString(extraDistractorsJson),
        conflictGroup = conflictGroup,
        verified = verified
    )

    private fun SentenceEntity.toModel(): Sentence = Sentence(
        sentenceId = sentenceId,
        entryId = entryId,
        senseId = senseId,
        text = text,
        targetSpan = listOf(targetStart, targetEnd),
        translation = translation,
        source = SentenceSource(
            work = sourceWork,
            author = sourceAuthor,
            dynasty = sourceDynasty,
            textbookVolume = textbookVolume,
            isTextbook = isTextbook
        ),
        stageTags = json.decodeFromString(stageTagsJson),
        grammarTags = json.decodeFromString(grammarTagsJson),
        contextPinyin = json.decodeFromString<List<ContextPinyinItem>>(contextPinyinJson),
        ttsText = ttsText,
        audioKey = audioKey,
        verified = verified
    )

    private fun GrammarDrillEntity.toModel(): GrammarDrill = GrammarDrill(
        drillId = drillId,
        drillType = drillType,
        subType = subType,
        stageTags = json.decodeFromString(stageTagsJson),
        promptSentence = promptSentence,
        highlightSpan = listOf(highlightStart, highlightEnd),
        sourceWork = sourceWork,
        question = question,
        choices = json.decodeFromString<List<DrillChoice>>(choicesJson),
        explanation = explanation,
        ttsText = ttsText,
        audioKey = audioKey,
        entryId = entryId,
        contextPinyin = json.decodeFromString<List<ContextPinyinItem>>(contextPinyinJson),
        verified = verified
    )

    private fun PunctuationDrillEntity.toModel(): PunctuationDrill = PunctuationDrill(
        drillId = drillId,
        rawText = rawText,
        punctuatedText = punctuatedText,
        breakIndices = json.decodeFromString(breakIndicesJson),
        acceptableExtraBreaks = json.decodeFromString(acceptableExtraBreaksJson),
        candidateSlots = json.decodeFromString(candidateSlotsJson),
        clueSpans = json.decodeFromString<List<ClueSpan>>(clueSpansJson),
        translation = translation,
        source = SentenceSource(
            work = sourceWork,
            author = sourceAuthor,
            dynasty = sourceDynasty,
            textbookVolume = textbookVolume,
            isTextbook = isTextbook
        ),
        stageTags = json.decodeFromString(stageTagsJson),
        difficulty = difficulty,
        contextPinyin = json.decodeFromString<List<ContextPinyinItem>>(contextPinyinJson),
        ttsText = ttsText,
        audioKey = audioKey,
        verified = verified
    )

    private fun DictationDrillEntity.toModel(): DictationDrill = DictationDrill(
        drillId = drillId,
        genre = genre,
        scenarioPrompt = scenarioPrompt,
        quoteText = quoteText,
        errorProneBlanks = json.decodeFromString<List<ErrorProneBlank>>(errorProneBlanksJson),
        translation = translation,
        source = SentenceSource(
            work = sourceWork,
            author = sourceAuthor,
            dynasty = sourceDynasty,
            textbookVolume = textbookVolume,
            isTextbook = isTextbook
        ),
        stageTags = json.decodeFromString(stageTagsJson),
        difficulty = difficulty,
        contextPinyin = json.decodeFromString<List<ContextPinyinItem>>(contextPinyinJson),
        ttsText = ttsText,
        audioKey = audioKey,
        verified = verified
    )

    private fun TranslationDrillEntity.toModel(): TranslationDrill = TranslationDrill(
        drillId = drillId,
        sourceText = sourceText,
        referenceTranslation = referenceTranslation,
        scoringPoints = json.decodeFromString<List<ScoringPoint>>(scoringPointsJson),
        source = SentenceSource(
            work = sourceWork,
            author = sourceAuthor,
            dynasty = sourceDynasty,
            textbookVolume = textbookVolume,
            isTextbook = isTextbook
        ),
        stageTags = json.decodeFromString(stageTagsJson),
        difficulty = difficulty,
        contextPinyin = json.decodeFromString<List<ContextPinyinItem>>(contextPinyinJson),
        ttsText = ttsText,
        audioKey = audioKey,
        verified = verified
    )

    private fun CultureDrillEntity.toModel(): CultureDrill = CultureDrill(
        drillId = drillId,
        subtype = subtype,
        category = category,
        term = term,
        summary = summary,
        prompt = prompt,
        contextSentence = contextSentence,
        highlightSpan = highlightSpanJson?.let { json.decodeFromString<List<Int>>(it) },
        options = json.decodeFromString<List<CultureOption>>(optionsJson),
        explanation = explanation,
        mnemonicTip = mnemonicTip,
        source = SentenceSource(
            work = sourceWork,
            author = sourceAuthor,
            dynasty = sourceDynasty,
            textbookVolume = textbookVolume,
            isTextbook = isTextbook
        ),
        stageTags = json.decodeFromString(stageTagsJson),
        difficulty = difficulty,
        contextPinyin = json.decodeFromString<List<ContextPinyinItem>>(contextPinyinJson),
        ttsText = ttsText,
        audioKey = audioKey,
        verified = verified
    )

    private fun PassageEntity.toModel(): Passage = Passage(
        passageId = passageId,
        textbookVolume = textbookVolume,
        stage = stage,
        title = title,
        author = author,
        dynasty = dynasty,
        unitTitle = unitTitle,
        backgroundNote = backgroundNote,
        paragraphs = json.decodeFromString<List<PassageParagraph>>(paragraphsJson)
    )

    private fun SenseStateEntity.toSnapshot(): FsrsCardSnapshot = FsrsCardSnapshot(
        state = FsrsCardState.valueOf(state),
        due = Instant.parse(dueIso),
        stability = stability,
        difficulty = difficulty,
        elapsedDays = elapsedDays,
        scheduledDays = scheduledDays,
        learningSteps = learningSteps,
        reps = reps,
        lapses = lapses,
        lastReview = lastReviewIso?.let { Instant.parse(it) }
    )

    private fun DrillStateEntity.toSnapshot(): FsrsCardSnapshot = FsrsCardSnapshot(
        state = FsrsCardState.valueOf(state),
        due = Instant.parse(dueIso),
        stability = stability,
        difficulty = difficulty,
        elapsedDays = elapsedDays,
        scheduledDays = scheduledDays,
        learningSteps = learningSteps,
        reps = reps,
        lapses = lapses,
        lastReview = lastReviewIso?.let { Instant.parse(it) }
    )
}
