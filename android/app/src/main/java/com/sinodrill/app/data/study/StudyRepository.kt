package com.sinodrill.app.data.study

import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import com.sinodrill.app.core.fsrs.FsrsCardSnapshot
import com.sinodrill.app.core.fsrs.FsrsEngine
import com.sinodrill.app.core.fsrs.RatingPreview
import com.sinodrill.app.core.model.ContextPinyinItem
import com.sinodrill.app.core.model.DrillChoice
import com.sinodrill.app.core.model.Entry
import com.sinodrill.app.core.model.EtymologyBranch
import com.sinodrill.app.core.model.ExerciseMode
import com.sinodrill.app.core.model.FsrsCardState
import com.sinodrill.app.core.model.GrammarDrill
import com.sinodrill.app.core.model.Passage
import com.sinodrill.app.core.model.PassageParagraph
import com.sinodrill.app.core.model.Sense
import com.sinodrill.app.core.model.Sentence
import com.sinodrill.app.core.model.SentenceSource
import com.sinodrill.app.core.model.Wordbook
import com.sinodrill.app.core.quiz.BuiltQuestion
import com.sinodrill.app.core.quiz.QueueStats
import com.sinodrill.app.core.quiz.QueuedStudyItem
import com.sinodrill.app.core.quiz.QuizEngine
import com.sinodrill.app.core.quiz.ReviewLogSummary
import com.sinodrill.app.core.quiz.StoredCardSummary
import com.sinodrill.app.core.unicode.PinyinNormalizer
import com.sinodrill.app.data.db.BookmarkEntity
import com.sinodrill.app.data.db.DrillStateEntity
import com.sinodrill.app.data.db.EntryEntity
import com.sinodrill.app.data.db.GrammarDrillEntity
import com.sinodrill.app.data.db.LexiconIndexEntity
import com.sinodrill.app.data.db.PassageEntity
import com.sinodrill.app.data.db.ReviewLogEntity
import com.sinodrill.app.data.db.SenseEntity
import com.sinodrill.app.data.db.SenseStateEntity
import com.sinodrill.app.data.db.SentenceEntity
import com.sinodrill.app.data.db.SinoDrillDatabase
import com.sinodrill.app.data.db.WordbookEntity
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class LexiconScopeCounts(
    val total: Int = 0,
    val core: Int = 0,
    val textbook: Int = 0
)

data class WordbookSummary(
    val wordbook: Wordbook,
    val totalTargets: Int,
    val masteredCount: Int,
    val dueCount: Int
)

data class SessionLoadResult(
    val wordbook: Wordbook,
    val stats: QueueStats
)

@Singleton
class StudyRepository @Inject constructor(
    private val database: SinoDrillDatabase,
    private val fsrsEngine: FsrsEngine,
    private val preferences: UserPreferencesRepository,
    private val json: Json
) {
    private val contentDao = database.contentDao()
    private val stateDao = database.userStateDao()

    fun observeEntries(): Flow<List<Entry>> = contentDao.observeEntries().map { list ->
        list.map { it.toModel(emptyList()) }
    }

    fun observeEntriesWithSenses(): Flow<List<Entry>> = combine(
        contentDao.observeEntries(),
        contentDao.observeSenses()
    ) { entries, senses ->
        val byEntry = senses.groupBy { it.entryId }.mapValues { (_, list) -> list.map { it.toModel() } }
        entries.map { e -> e.toModel(byEntry[e.entryId].orEmpty()) }
    }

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

    fun observeCoreSensesCount(): Flow<Int> = contentDao.observeSensesCountByPack("core-exam-v1")

    fun observeCoreSenseToEntryMap(): Flow<Map<String, String>> =
        contentDao.observeSensesByPack("core-exam-v1").map { list ->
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
        modeFilter: ExerciseMode? = null
    ): SessionLoadResult = withContext(Dispatchers.IO) {
        val settings = preferences.getCurrentSettings()
        val targetWbId = wordbookId ?: settings.activeWordbookId
        val wbEntity = contentDao.getWordbook(targetWbId)
            ?: contentDao.getAllWordbooks().firstOrNull()
            ?: error("尚未加载词书数据")
        val wordbook = wbEntity.toModel()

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
        val reviewLogs = stateDao.getAllReviewLogs().mapNotNull { l ->
            val ts = runCatching { Instant.parse(l.reviewedAtIso).toEpochMilli() }.getOrNull() ?: return@mapNotNull null
            ReviewLogSummary(
                targetType = l.targetType,
                targetId = l.targetId,
                stateBefore = FsrsCardState.valueOf(l.stateBefore),
                reviewedAtEpochMs = ts
            )
        }

        val stats = QuizEngine.buildDailySessionQueue(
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
            now = Instant.now(),
            modeFilter = modeFilter
        )
        SessionLoadResult(wordbook = wordbook, stats = stats)
    }

    suspend fun buildQuestionForItem(
        item: QueuedStudyItem,
        wordbook: Wordbook
    ): BuiltQuestion? = withContext(Dispatchers.IO) {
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
        val wbEntrySet = wordbook.entryIds.toHashSet()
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
        val snapshot = if (targetType == "sense") {
            stateDao.getSenseState(targetId)?.toSnapshot()
        } else {
            stateDao.getDrillState(targetId)?.toSnapshot()
        }
        fsrsEngine.previewAllRatings(snapshot, Instant.now(), settings.enableFuzz)
    }

    suspend fun commitReview(
        targetType: String,
        targetId: String,
        exerciseMode: ExerciseMode,
        sentenceId: String?,
        rating: Int,
        responseMs: Long,
        usedHint: Boolean,
        isCorrect: Boolean
    ) = withContext(Dispatchers.IO) {
        val now = Instant.now()
        val nowIso = now.toString()
        val settings = preferences.getCurrentSettings()

        database.withTransaction {
            if (targetType == "sense") {
                val prevEntity = stateDao.getSenseState(targetId)
                val prevSnap = prevEntity?.toSnapshot()
                val nextSnap = fsrsEngine.review(prevSnap, rating, now, settings.enableFuzz)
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
                val nextSnap = fsrsEngine.review(prevSnap, rating, now, settings.enableFuzz)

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
    }

    suspend fun isBookmarked(targetType: String, targetId: String): Boolean =
        withContext(Dispatchers.IO) { stateDao.getBookmark(targetType, targetId) != null }

    suspend fun toggleBookmark(targetType: String, targetId: String): Boolean =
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
                        note = null,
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

    suspend fun searchLexicon(
        query: String,
        scope: String = "all",
        category: String = "all",
        limit: Int = 80
    ): List<LexiconIndexEntity> = withContext(Dispatchers.IO) {
        val cleanQ = query.trim()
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
                LIMIT ?
            """.trimIndent()
            args.add(limit.coerceIn(1, 200))
            return@withContext contentDao.rawSearchLexicon(SimpleSQLiteQuery(sql, args.toTypedArray()))
        }

        val asciiQ = PinyinNormalizer.normalize(cleanQ).split(' ').firstOrNull().orEmpty()
        val ftsMatchExpr = buildFtsMatchExpression(cleanQ, asciiQ)
        val likeLiteral = "%$cleanQ%"
        val tradLiteral = "%/$cleanQ/%"

        val matchBranches = ArrayList<String>(5)
        matchBranches.add("char = ?")
        args.add(cleanQ)
        matchBranches.add("'/' || tradForms || '/' LIKE ?")
        args.add(tradLiteral)
        matchBranches.add("previewGloss LIKE ?")
        args.add(likeLiteral)
        if (asciiQ.isNotEmpty()) {
            matchBranches.add("' ' || pinyinNorm || ' ' LIKE ?")
            args.add("%$asciiQ%")
        }
        if (ftsMatchExpr != null) {
            matchBranches.add("entryId IN (SELECT entryId FROM lexicon_fts WHERE lexicon_fts MATCH ?)")
            args.add(ftsMatchExpr)
        }
        whereClauses.add("(${matchBranches.joinToString(" OR ")})")

        val rankCaseParts = StringBuilder("CASE ")
        rankCaseParts.append("WHEN char = ? THEN 0 ")
        args.add(cleanQ)
        rankCaseParts.append("WHEN primaryTradForm = ? OR '/' || tradForms || '/' LIKE ? THEN 1 ")
        args.add(cleanQ)
        args.add(tradLiteral)
        if (asciiQ.isNotEmpty()) {
            rankCaseParts.append("WHEN ' ' || pinyinNorm || ' ' LIKE ? THEN 2 ")
            args.add("% $asciiQ %")
        }
        rankCaseParts.append("WHEN char LIKE ? THEN 3 ")
        args.add("$cleanQ%")
        if (asciiQ.isNotEmpty()) {
            rankCaseParts.append("WHEN ' ' || pinyinNorm || ' ' LIKE ? THEN 4 ")
            args.add("% $asciiQ%")
        }
        rankCaseParts.append("WHEN previewGloss LIKE ? THEN 5 ELSE 6 END")
        args.add(likeLiteral)

        val whereSql = "WHERE ${whereClauses.joinToString(" AND ")}"
        val sql = """
            SELECT * FROM lexicon_index
            $whereSql
            ORDER BY $rankCaseParts ASC, sourceTier ASC, senseCount DESC, entryId ASC
            LIMIT ?
        """.trimIndent()
        args.add(limit.coerceIn(1, 200))

        runCatching {
            contentDao.rawSearchLexicon(SimpleSQLiteQuery(sql, args.toTypedArray()))
        }.getOrElse {
            // Safe fallback if any special FTS operator triggers SQLite syntax exception
            val fbArgs = ArrayList<Any>(8)
            val fbWhere = ArrayList<String>(3)
            when (scope) {
                "core" -> fbWhere.add("sourceTier = 0")
                "textbook" -> fbWhere.add("hasTextbookAlign = 1")
                "shuowen" -> fbWhere.add("sourceTier = 2")
            }
            if (category != "all") {
                fbWhere.add("category = ?")
                fbArgs.add(category)
            }
            fbWhere.add("(char LIKE ? OR tradForms LIKE ? OR pinyinNorm LIKE ? OR previewGloss LIKE ?)")
            fbArgs.add("%$cleanQ%")
            fbArgs.add("%$cleanQ%")
            fbArgs.add("%${asciiQ.ifEmpty { cleanQ }}%")
            fbArgs.add("%$cleanQ%")
            val fbSql = """
                SELECT * FROM lexicon_index
                WHERE ${fbWhere.joinToString(" AND ")}
                ORDER BY CASE WHEN char = ? THEN 0 ELSE 1 END, sourceTier ASC, senseCount DESC
                LIMIT ?
            """.trimIndent()
            fbArgs.add(cleanQ)
            fbArgs.add(limit.coerceIn(1, 200))
            contentDao.rawSearchLexicon(SimpleSQLiteQuery(fbSql, fbArgs.toTypedArray()))
        }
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
