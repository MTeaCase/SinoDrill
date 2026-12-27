package com.sinodrill.app.core.quiz

import com.sinodrill.app.core.model.CultureDrill
import com.sinodrill.app.core.model.CultureOption
import com.sinodrill.app.core.model.DictationDrill
import com.sinodrill.app.core.model.Entry
import com.sinodrill.app.core.model.ExerciseMode
import com.sinodrill.app.core.model.FsrsCardState
import com.sinodrill.app.core.model.GrammarDrill
import com.sinodrill.app.core.model.PunctuationDrill
import com.sinodrill.app.core.model.Sense
import com.sinodrill.app.core.model.Sentence
import com.sinodrill.app.core.model.TranslationDrill
import com.sinodrill.app.core.model.Wordbook
import com.sinodrill.app.core.unicode.UnicodeSpan
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.random.Random

enum class QueueBucket {
    LEARNING,
    REVIEW,
    NEW
}

data class QueuedStudyItem(
    val targetType: String, // "sense" | "drill"
    val targetId: String,
    val entryId: String? = null,
    val bucket: QueueBucket,
    val mode: ExerciseMode,
    val isRetry: Boolean = false
)

data class StoredCardSummary(
    val state: FsrsCardState,
    val dueEpochMs: Long,
    val reps: Int,
    val recentSentenceIds: List<String> = emptyList()
)

data class ReviewLogSummary(
    val targetType: String,
    val targetId: String,
    val stateBefore: FsrsCardState,
    val reviewedAtEpochMs: Long,
    val exerciseMode: String? = null
)

data class QueueStats(
    val dueLearning: Int,
    val dueReview: Int,
    val newRemaining: Int,
    val todayNewDone: Int,
    val todayReviewDone: Int,
    val queue: List<QueuedStudyItem>
)

sealed interface BuiltQuestion {
    val mode: ExerciseMode

    data class ContextChoice(
        val entry: Entry,
        val sense: Sense,
        val sentence: Sentence,
        val choices: List<ChoiceOption>
    ) : BuiltQuestion {
        override val mode: ExerciseMode = ExerciseMode.CONTEXT_CHOICE

        data class ChoiceOption(
            val id: String,
            val gloss: String,
            val isCorrect: Boolean
        )
    }

    data class SameCharCompare4Choice(
        val entry: Entry,
        val targetSense: Sense,
        val stemSentence: Sentence,
        val choices: List<CompareChoiceOption>
    ) : BuiltQuestion {
        override val mode: ExerciseMode = ExerciseMode.SAME_CHAR_COMPARE

        data class CompareChoiceOption(
            val id: String,
            val sentence: Sentence,
            val sense: Sense,
            val isCorrect: Boolean
        )
    }

    data class SameCharCompareBinary(
        val entry: Entry,
        val targetSense: Sense,
        val sentenceA: Sentence,
        val senseA: Sense,
        val sentenceB: Sentence,
        val senseB: Sense,
        val expectSame: Boolean
    ) : BuiltQuestion {
        override val mode: ExerciseMode = ExerciseMode.SAME_CHAR_COMPARE
    }

    data class GrammarDrillQuestion(
        val drill: GrammarDrill,
        val choices: List<DrillChoiceOption>
    ) : BuiltQuestion {
        override val mode: ExerciseMode = ExerciseMode.GRAMMAR_DRILL

        data class DrillChoiceOption(
            val id: String,
            val originalId: String,
            val text: String,
            val isCorrect: Boolean
        )
    }

    data class PunctuationDrillQuestion(
        val drill: PunctuationDrill
    ) : BuiltQuestion {
        override val mode: ExerciseMode = ExerciseMode.PUNCTUATION_DRILL
    }

    data class DictationDrillQuestion(
        val drill: DictationDrill
    ) : BuiltQuestion {
        override val mode: ExerciseMode = ExerciseMode.DICTATION_DRILL
    }

    data class TranslationDrillQuestion(
        val drill: TranslationDrill
    ) : BuiltQuestion {
        override val mode: ExerciseMode = ExerciseMode.TRANSLATION_DRILL
    }

    data class CultureDrillQuestion(
        val drill: CultureDrill,
        val options: List<CultureOption>
    ) : BuiltQuestion {
        override val mode: ExerciseMode = ExerciseMode.CULTURE_DRILL
    }
}

object QuizEngine {
    val CORE_QUOTA_EXCLUDED_MODES: Set<String> = setOf(
        "punctuation_drill",
        "dictation_drill",
        "translation_drill",
        "culture_drill",
        "study_learn"
    )

    fun countCoreNewDone(todayNewLogModes: Iterable<String>): Int =
        todayNewLogModes.count { it !in CORE_QUOTA_EXCLUDED_MODES }
    private val CHOICE_LABELS = listOf("A", "B", "C", "D")

    /**
     * Deterministic FNV-1a 32-bit hash matching Web's `deterministicHash`.
     */
    fun deterministicHash(input: String): UInt {
        var hash = 0x811c9dc5u
        for (ch in input) {
            hash = hash xor ch.code.toUInt()
            hash *= 0x01000193u
        }
        return hash
    }

    /**
     * Local 04:00 AM rollover boundary in Asia/Shanghai (UTC+8) for daily new/review budget accounting.
     */
    fun getStudyDayStart(now: Instant, zoneId: ZoneId = UxParityHelpers.SHANGHAI_ZONE): Instant {
        val zoned = ZonedDateTime.ofInstant(now, zoneId)
        val fourAm = zoned.withHour(4).withMinute(0).withSecond(0).withNano(0)
        val boundary = if (zoned.isBefore(fourAm)) fourAm.minusDays(1) else fourAm
        return boundary.toInstant()
    }

    fun buildDailySessionQueue(
        wordbook: Wordbook,
        entriesById: Map<String, Entry>,
        sensesByEntryId: Map<String, List<Sense>>,
        sentencesBySenseId: Map<String, List<Sentence>>,
        drillsById: Map<String, GrammarDrill>,
        senseStatesById: Map<String, StoredCardSummary>,
        drillStatesById: Map<String, StoredCardSummary>,
        reviewLogs: List<ReviewLogSummary>,
        dailyNewLimit: Int,
        dailyReviewLimit: Int,
        now: Instant = Instant.now(),
        zoneId: ZoneId = UxParityHelpers.SHANGHAI_ZONE,
        modeFilter: ExerciseMode? = null
    ): QueueStats {
        val dayStartMs = getStudyDayStart(now, zoneId).toEpochMilli()
        val todayNewIds = HashSet<String>()
        val todayReviewIds = HashSet<String>()

        for (log in reviewLogs) {
            if (log.reviewedAtEpochMs < dayStartMs) continue
            if (log.exerciseMode in CORE_QUOTA_EXCLUDED_MODES) continue
            val key = "${log.targetType}:${log.targetId}"
            when (log.stateBefore) {
                FsrsCardState.New -> todayNewIds.add(key)
                FsrsCardState.Review -> todayReviewIds.add(key)
                else -> Unit
            }
        }

        val remainingNewBudget = (dailyNewLimit - todayNewIds.size).coerceAtLeast(0)
        val remainingReviewBudget = (dailyReviewLimit - todayReviewIds.size).coerceAtLeast(0)

        val bucketA = mutableListOf<QueuedStudyItem>()
        val bucketBDue = mutableListOf<Pair<QueuedStudyItem, Long>>()
        val bucketC = mutableListOf<QueuedStudyItem>()

        val nowMs = now.toEpochMilli()

        // 1. Collect senses in wordbook.entry_ids order
        if (modeFilter != ExerciseMode.GRAMMAR_DRILL) {
            for (entryId in wordbook.entryIds) {
                entriesById[entryId] ?: continue
                val senses = sensesByEntryId[entryId].orEmpty()

                var totalEntrySentences = 0
                var sensesWithSentences = 0
                for (s in senses) {
                    val sents = sentencesBySenseId[s.senseId].orEmpty()
                    totalEntrySentences += sents.size
                    if (sents.isNotEmpty()) sensesWithSentences += 1
                }
                val compareEligible = sensesWithSentences >= 2 && totalEntrySentences >= 2

                for (sense in senses) {
                    val sents = sentencesBySenseId[sense.senseId].orEmpty()
                    if (sents.isEmpty()) continue

                    val st = senseStatesById[sense.senseId]
                    val reps = st?.reps ?: 0
                    val state = st?.state ?: FsrsCardState.New

                    val resolvedMode = when (modeFilter) {
                        ExerciseMode.CONTEXT_CHOICE -> ExerciseMode.CONTEXT_CHOICE
                        ExerciseMode.SAME_CHAR_COMPARE -> {
                            if (!compareEligible) continue
                            ExerciseMode.SAME_CHAR_COMPARE
                        }
                        else -> {
                            if (reps == 0 || state == FsrsCardState.Relearning) {
                                ExerciseMode.CONTEXT_CHOICE
                            } else if (compareEligible && (deterministicHash("${sense.senseId}:$reps") % 100u) < 35u) {
                                ExerciseMode.SAME_CHAR_COMPARE
                            } else {
                                ExerciseMode.CONTEXT_CHOICE
                            }
                        }
                    }

                    if (st == null || state == FsrsCardState.New) {
                        bucketC.add(
                            QueuedStudyItem(
                                targetType = "sense",
                                targetId = sense.senseId,
                                entryId = entryId,
                                bucket = QueueBucket.NEW,
                                mode = if (modeFilter == ExerciseMode.SAME_CHAR_COMPARE) {
                                    ExerciseMode.SAME_CHAR_COMPARE
                                } else {
                                    ExerciseMode.CONTEXT_CHOICE
                                }
                            )
                        )
                    } else if (state == FsrsCardState.Learning || state == FsrsCardState.Relearning) {
                        if (st.dueEpochMs <= nowMs) {
                            bucketA.add(
                                QueuedStudyItem(
                                    targetType = "sense",
                                    targetId = sense.senseId,
                                    entryId = entryId,
                                    bucket = QueueBucket.LEARNING,
                                    mode = resolvedMode
                                )
                            )
                        }
                    } else if (state == FsrsCardState.Review) {
                        if (st.dueEpochMs <= nowMs) {
                            bucketBDue.add(
                                QueuedStudyItem(
                                    targetType = "sense",
                                    targetId = sense.senseId,
                                    entryId = entryId,
                                    bucket = QueueBucket.REVIEW,
                                    mode = resolvedMode
                                ) to st.dueEpochMs
                            )
                        }
                    }
                }
            }
        }

        // 2. Collect drills in wordbook.drill_ids order
        if (modeFilter == null || modeFilter == ExerciseMode.GRAMMAR_DRILL) {
            for (drillId in wordbook.drillIds) {
                val drill = drillsById[drillId] ?: continue
                val st = drillStatesById[drillId]
                val state = st?.state ?: FsrsCardState.New

                if (st == null || state == FsrsCardState.New) {
                    bucketC.add(
                        QueuedStudyItem(
                            targetType = "drill",
                            targetId = drillId,
                            entryId = drill.entryId,
                            bucket = QueueBucket.NEW,
                            mode = ExerciseMode.GRAMMAR_DRILL
                        )
                    )
                } else if (state == FsrsCardState.Learning || state == FsrsCardState.Relearning) {
                    if (st.dueEpochMs <= nowMs) {
                        bucketA.add(
                            QueuedStudyItem(
                                targetType = "drill",
                                targetId = drillId,
                                entryId = drill.entryId,
                                bucket = QueueBucket.LEARNING,
                                mode = ExerciseMode.GRAMMAR_DRILL
                            )
                        )
                    }
                } else if (state == FsrsCardState.Review) {
                    if (st.dueEpochMs <= nowMs) {
                        bucketBDue.add(
                            QueuedStudyItem(
                                targetType = "drill",
                                targetId = drillId,
                                entryId = drill.entryId,
                                bucket = QueueBucket.REVIEW,
                                mode = ExerciseMode.GRAMMAR_DRILL
                            ) to st.dueEpochMs
                        )
                    }
                }
            }
        }

        val bucketB = bucketBDue.sortedBy { it.second }.take(remainingReviewBudget).map { it.first }
        val cappedC = bucketC.take(remainingNewBudget)

        // Interleave B and C at 3:1 ratio
        val interleavedBC = mutableListOf<QueuedStudyItem>()
        var bi = 0
        var ci = 0
        while (bi < bucketB.size || ci < cappedC.size) {
            var k = 0
            while (k < 3 && bi < bucketB.size) {
                interleavedBC.add(bucketB[bi++])
                k += 1
            }
            if (ci < cappedC.size) {
                interleavedBC.add(cappedC[ci++])
            }
        }

        val pool = (bucketA + interleavedBC).toMutableList()
        val finalQueue = ArrayList<QueuedStudyItem>(pool.size)
        while (pool.isNotEmpty()) {
            val lastEntryId = finalQueue.lastOrNull()?.entryId
            var pickIdx = 0
            if (lastEntryId != null) {
                val diffIdx = pool.indexOfFirst { it.entryId != lastEntryId }
                if (diffIdx != -1) pickIdx = diffIdx
            }
            finalQueue.add(pool.removeAt(pickIdx))
        }

        return QueueStats(
            dueLearning = bucketA.size,
            dueReview = bucketB.size,
            newRemaining = cappedC.size,
            todayNewDone = todayNewIds.size,
            todayReviewDone = todayReviewIds.size,
            queue = finalQueue
        )
    }

    /**
     * Mode 1 Step 1A: Sentence Rotation Algorithm with anti-repetition across recent_sentence_ids.
     */
    fun selectSentenceForSense(
        allSenseSentences: List<Sentence>,
        recentSentenceIds: List<String>,
        reps: Int,
        activeWordbook: Wordbook? = null
    ): Sentence? {
        if (allSenseSentences.isEmpty()) return null

        var candidates = allSenseSentences
        if (activeWordbook != null) {
            val preferred = allSenseSentences.filter { s ->
                if (activeWordbook.kind == "textbook" && activeWordbook.textbookVolume != null) {
                    s.source.textbookVolume == activeWordbook.textbookVolume ||
                        activeWordbook.textbookVolume in s.stageTags
                } else if (activeWordbook.stage != "all") {
                    activeWordbook.stage in s.stageTags
                } else {
                    true
                }
            }
            if (preferred.isNotEmpty()) candidates = preferred
        }

        val excludeCount = minOf(recentSentenceIds.size, (candidates.size - 1).coerceAtLeast(0))
        val excludedSet = recentSentenceIds.take(excludeCount).toHashSet()
        var filtered = candidates.filter { it.sentenceId !in excludedSet }
        if (filtered.isEmpty()) filtered = candidates

        if (reps == 0) {
            return filtered.sortedWith(
                compareByDescending<Sentence> { it.verified }
                    .thenByDescending { it.source.isTextbook }
                    .thenBy { it.sentenceId }
            ).first()
        }

        val lastId = recentSentenceIds.firstOrNull()
        val lastSentence = lastId?.let { id -> allSenseSentences.firstOrNull { it.sentenceId == id } }
        val recentRank = recentSentenceIds.withIndex().associate { it.value to it.index }

        return filtered.sortedWith { a, b ->
            if (lastSentence?.source?.isTextbook == true && a.source.isTextbook != b.source.isTextbook) {
                return@sortedWith if (a.source.isTextbook) 1 else -1
            }
            val rankA = recentRank[a.sentenceId] ?: 999
            val rankB = recentRank[b.sentenceId] ?: 999
            if (rankA != rankB) return@sortedWith rankB - rankA
            a.sentenceId.compareTo(b.sentenceId)
        }.first()
    }

    private fun normalizeGloss(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ")

    /**
     * Mode 1 Step 1B: 4-tier distractor priority ladder.
     */
    fun buildContextChoiceQuestion(
        entry: Entry,
        targetSense: Sense,
        sentence: Sentence,
        sameEntrySenses: List<Sense>,
        conflictGroupSenses: List<Sense>,
        wordbookSenses: List<Sense>,
        allSenses: List<Sense>,
        random: Random = Random.Default
    ): BuiltQuestion.ContextChoice {
        val correctGloss = normalizeGloss(targetSense.gloss)
        val picked = HashSet<String>().apply { add(correctGloss) }
        val distractors = mutableListOf<String>()

        fun tryAdd(raw: String) {
            if (distractors.size >= 3) return
            val norm = normalizeGloss(raw)
            if (norm.isEmpty() || !picked.add(norm)) return
            distractors.add(norm)
        }

        // Priority 1: Same-entry senses ranked by branch_id & pos
        sameEntrySenses
            .filter { it.senseId != targetSense.senseId }
            .sortedBy { s ->
                val sameBranch = s.branchId == targetSense.branchId
                val samePos = s.pos == targetSense.pos
                when {
                    sameBranch && samePos -> 0
                    sameBranch -> 1
                    else -> 2
                }
            }
            .forEach { tryAdd(it.gloss) }

        // Priority 2: Same conflict_group
        if (targetSense.conflictGroup != null) {
            conflictGroupSenses
                .filter { it.senseId != targetSense.senseId }
                .forEach { tryAdd(it.gloss) }
        }

        // Priority 3: extra_distractors
        targetSense.extraDistractors.forEach { tryAdd(it) }

        // Priority 4: Wordbook fallback matching POS, then any sense
        wordbookSenses.filter { it.pos == targetSense.pos }.forEach { tryAdd(it.gloss) }
        wordbookSenses.forEach { tryAdd(it.gloss) }
        allSenses.forEach { tryAdd(it.gloss) }

        val rawChoices = (listOf(correctGloss to true) + distractors.take(3).map { it to false })
            .shuffled(random)

        return BuiltQuestion.ContextChoice(
            entry = entry,
            sense = targetSense,
            sentence = sentence,
            choices = rawChoices.mapIndexed { idx, (gloss, isCorrect) ->
                BuiltQuestion.ContextChoice.ChoiceOption(
                    id = CHOICE_LABELS[idx],
                    gloss = gloss,
                    isCorrect = isCorrect
                )
            }
        )
    }

    /**
     * Mode 2: Dynamic Same-Char Comparison (Exam 4-Choice default, or Binary Same/Different fallback).
     */
    fun buildSameCharCompareQuestion(
        entry: Entry,
        targetSense: Sense,
        entrySenses: List<Sense>,
        entrySentences: List<Sentence>,
        reps: Int,
        random: Random = Random.Default
    ): BuiltQuestion? {
        val senseMap = entrySenses.associateBy { it.senseId }
        val targetSentences = entrySentences.filter { it.senseId == targetSense.senseId }
        val otherSentences = entrySentences.filter { it.senseId != targetSense.senseId }
        if (targetSentences.isEmpty()) return null

        // Exam 4-Choice variant when target sense >= 2 sentences AND other senses >= 3 sentences
        if (targetSentences.size >= 2 && otherSentences.size >= 3) {
            val sortedTarget = targetSentences.sortedWith(
                compareByDescending<Sentence> { it.source.isTextbook }.thenBy { it.sentenceId }
            )
            val stemSentence = sortedTarget.first()
            val remainingTarget = sortedTarget.drop(1)
            val correctSentence = remainingTarget.firstOrNull { !it.source.isTextbook }
                ?: remainingTarget.first()

            val byOtherSense = otherSentences.groupBy { it.senseId }
            val otherQueues = byOtherSense.values.map { list ->
                list.sortedWith(
                    compareBy<Sentence> { it.source.isTextbook }.thenBy { it.sentenceId }
                )
            }
            val pickedDistractors = mutableListOf<Sentence>()
            val pickedIds = HashSet<String>()
            var round = 0
            while (pickedDistractors.size < 3 && round < 10) {
                var added = false
                for (q in otherQueues) {
                    if (pickedDistractors.size >= 3) break
                    val candidate = q.getOrNull(round)
                    if (candidate != null && pickedIds.add(candidate.sentenceId)) {
                        pickedDistractors.add(candidate)
                        added = true
                    }
                }
                if (!added) break
                round += 1
            }

            if (pickedDistractors.size == 3) {
                val rawChoices = (
                    listOf(Triple(correctSentence, targetSense, true)) +
                        pickedDistractors.map { s ->
                            Triple(s, senseMap[s.senseId] ?: targetSense, false)
                        }
                    ).shuffled(random)
                return BuiltQuestion.SameCharCompare4Choice(
                    entry = entry,
                    targetSense = targetSense,
                    stemSentence = stemSentence,
                    choices = rawChoices.mapIndexed { idx, (sent, sense, isCorrect) ->
                        BuiltQuestion.SameCharCompare4Choice.CompareChoiceOption(
                            id = CHOICE_LABELS[idx],
                            sentence = sent,
                            sense = sense,
                            isCorrect = isCorrect
                        )
                    }
                )
            }
        }

        // Binary Same/Different fallback
        val canDoSame = targetSentences.size >= 2
        val canDoDiff = otherSentences.isNotEmpty()
        if (!canDoSame && !canDoDiff) return null

        var expectSame = (deterministicHash("${targetSense.senseId}:$reps") and 1u) == 0u
        if (!canDoSame) expectSame = false
        if (!canDoDiff) expectSame = true

        val textbookTarget = targetSentences.firstOrNull { it.source.isTextbook }
            ?: targetSentences.first()

        if (expectSame) {
            val rest = targetSentences.filter { it.sentenceId != textbookTarget.sentenceId }
            val second = rest.firstOrNull { !it.source.isTextbook } ?: rest.first()
            return BuiltQuestion.SameCharCompareBinary(
                entry = entry,
                targetSense = targetSense,
                sentenceA = textbookTarget,
                senseA = targetSense,
                sentenceB = second,
                senseB = targetSense,
                expectSame = true
            )
        }

        val otherCandidate = otherSentences.firstOrNull { !it.source.isTextbook }
            ?: otherSentences.first()
        return BuiltQuestion.SameCharCompareBinary(
            entry = entry,
            targetSense = targetSense,
            sentenceA = textbookTarget,
            senseA = targetSense,
            sentenceB = otherCandidate,
            senseB = senseMap[otherCandidate.senseId] ?: targetSense,
            expectSame = false
        )
    }

    /**
     * Mode 3: Shuffle 4 GrammarDrill choices while keeping `is_correct` intact.
     */
    fun buildGrammarDrillQuestion(
        drill: GrammarDrill,
        random: Random = Random.Default
    ): BuiltQuestion.GrammarDrillQuestion {
        val shuffled = drill.choices.shuffled(random)
        return BuiltQuestion.GrammarDrillQuestion(
            drill = drill,
            choices = shuffled.mapIndexed { idx, c ->
                BuiltQuestion.GrammarDrillQuestion.DrillChoiceOption(
                    id = CHOICE_LABELS[idx],
                    originalId = c.id,
                    text = c.text,
                    isCorrect = c.isCorrect
                )
            }
        )
    }

    fun updateRecentSentenceIds(previous: List<String>, chosenSentenceId: String): List<String> {
        return (listOf(chosenSentenceId) + previous.filter { it != chosenSentenceId }).take(10)
    }

    /**
     * Mode 1 anti-spoiler etymology hint (`QUIZ_ENGINE_SPEC §7.3`):
     * Never exposes `sense.mnemonic_tip` before submission; builds cue from radical, IDS
     * structure, source work, and masked `shuowen_raw` excerpt.
     */
    fun buildContextChoiceNonSpoilerHint(question: BuiltQuestion.ContextChoice): String {
        val entry = question.entry
        val sense = question.sense
        val sentence = question.sentence
        val branch = entry.etymologyBranches.firstOrNull { it.branchId == sense.branchId }
            ?: entry.etymologyBranches.firstOrNull()

        val cues = ArrayList<String>(4)
        val rad = UnicodeSpan.normalizeDisplayCjk(entry.radical).trim()
        val ids = UnicodeSpan.formatIdsStructure(entry.idsDecomposition).trim()
        when {
            rad.isNotEmpty() && ids.isNotEmpty() -> cues.add("部首「$rad」· $ids")
            rad.isNotEmpty() -> cues.add("部首「$rad」")
            ids.isNotEmpty() -> cues.add(ids)
        }
        if (branch != null && branch.tradForm.isNotBlank() && branch.tradForm != entry.char) {
            cues.add("繁体「${UnicodeSpan.normalizeDisplayCjk(branch.tradForm)}」")
        }
        if (sentence.source.work.isNotBlank()) {
            cues.add("出处：${UxParityHelpers.formatWorkTitle(sentence.source.work)}")
        }

        var shuowenExcerpt = branch?.shuowenRaw?.let { UnicodeSpan.normalizeDisplayCjk(it).trim() }.orEmpty()
        if (shuowenExcerpt.isNotEmpty()) {
            val maskTokens = LinkedHashSet<String>()
            val splitRegex = Regex("[；;，,、（）()\\s]+")
            fun collectTokens(raw: String) {
                val trimmed = raw.trim()
                if (trimmed.isEmpty()) return
                if (trimmed.length >= 2) maskTokens.add(trimmed)
                for (seg in trimmed.split(splitRegex)) {
                    val s = seg.trim()
                    if (s.length >= 2) maskTokens.add(s)
                }
                if (trimmed.codePointCount(0, trimmed.length) == 1) {
                    maskTokens.add(trimmed)
                }
            }
            collectTokens(sense.gloss)
            for (c in question.choices) collectTokens(c.gloss)

            val skipSingleChars = setOf("之", "也", "者", "从", "曰", "意", "象")
            val sortedTokens = maskTokens.sortedByDescending { it.length }
            for (token in sortedTokens) {
                if (token in skipSingleChars) continue
                if (shuowenExcerpt.contains(token)) {
                    val cpLen = token.codePointCount(0, token.length)
                    shuowenExcerpt = shuowenExcerpt.replace(token, "□".repeat(cpLen))
                }
            }

            val meaningful = shuowenExcerpt.replace(Regex("[□\\s，。；：、“”「」]"), "")
            if (meaningful.length >= 2) {
                val totalCp = shuowenExcerpt.codePointCount(0, shuowenExcerpt.length)
                val sliced = UnicodeSpan.sliceByCodePoints(shuowenExcerpt, 0, minOf(32, totalCp)).slice
                cues.add("《说文》：「$sliced${if (totalCp > 32) "…" else ""}」")
            }
        }

        return if (cues.isNotEmpty()) {
            cues.joinToString(" ｜ ")
        } else {
            "提示：请结合${UxParityHelpers.formatWorkTitle(sentence.source.work)}语境作答"
        }
    }

    /**
     * Independent FSRS-6 daily queue builder for v1.2 Punctuation & Dictation drills.
     * Reuses `drill_states` and enforces per-mode daily rollover quotas at 04:00 local time.
     */
    fun buildStandaloneDrillQueue(
        drillIds: List<String>,
        mode: ExerciseMode,
        drillStatesById: Map<String, StoredCardSummary>,
        reviewLogs: List<ReviewLogSummary>,
        dailyNewLimit: Int,
        dailyReviewLimit: Int,
        now: Instant = Instant.now(),
        zoneId: ZoneId = UxParityHelpers.SHANGHAI_ZONE
    ): QueueStats {
        val dayStartMs = getStudyDayStart(now, zoneId).toEpochMilli()
        val todayNewIds = HashSet<String>()
        val todayReviewIds = HashSet<String>()
        val expectedModeWire = mode.wireValue

        for (log in reviewLogs) {
            if (log.reviewedAtEpochMs < dayStartMs) continue
            if (log.exerciseMode == "study_learn") continue
            if (log.exerciseMode != null && log.exerciseMode != expectedModeWire) continue
            when (log.stateBefore) {
                FsrsCardState.New -> todayNewIds.add(log.targetId)
                FsrsCardState.Review -> todayReviewIds.add(log.targetId)
                else -> Unit
            }
        }

        val remainingNewBudget = (dailyNewLimit - todayNewIds.size).coerceAtLeast(0)
        val remainingReviewBudget = (dailyReviewLimit - todayReviewIds.size).coerceAtLeast(0)

        val bucketA = mutableListOf<QueuedStudyItem>()
        val bucketBDue = mutableListOf<Pair<QueuedStudyItem, Long>>()
        val bucketC = mutableListOf<QueuedStudyItem>()
        val nowMs = now.toEpochMilli()

        for (drillId in drillIds) {
            val st = drillStatesById[drillId]
            val state = st?.state ?: FsrsCardState.New
            when {
                st == null || state == FsrsCardState.New -> {
                    bucketC.add(
                        QueuedStudyItem(
                            targetType = "drill",
                            targetId = drillId,
                            entryId = null,
                            bucket = QueueBucket.NEW,
                            mode = mode
                        )
                    )
                }
                state == FsrsCardState.Learning || state == FsrsCardState.Relearning -> {
                    if (st.dueEpochMs <= nowMs) {
                        bucketA.add(
                            QueuedStudyItem(
                                targetType = "drill",
                                targetId = drillId,
                                entryId = null,
                                bucket = QueueBucket.LEARNING,
                                mode = mode
                            )
                        )
                    }
                }
                state == FsrsCardState.Review -> {
                    if (st.dueEpochMs <= nowMs) {
                        bucketBDue.add(
                            QueuedStudyItem(
                                targetType = "drill",
                                targetId = drillId,
                                entryId = null,
                                bucket = QueueBucket.REVIEW,
                                mode = mode
                            ) to st.dueEpochMs
                        )
                    }
                }
            }
        }

        val bucketB = bucketBDue.sortedBy { it.second }.take(remainingReviewBudget).map { it.first }
        val newSlice = bucketC.take(remainingNewBudget)
        return QueueStats(
            dueLearning = bucketA.size,
            dueReview = bucketB.size,
            newRemaining = newSlice.size,
            todayNewDone = todayNewIds.size,
            todayReviewDone = todayReviewIds.size,
            queue = bucketA + bucketB + newSlice
        )
    }

    fun buildCultureDrillQuestion(drill: CultureDrill): BuiltQuestion.CultureDrillQuestion {
        val seed = deterministicHash("cult:${drill.drillId}").toInt()
        val shuffled = drill.options.shuffled(Random(seed)).mapIndexed { idx, opt ->
            opt.copy(key = CHOICE_LABELS.getOrElse(idx) { opt.key })
        }
        return BuiltQuestion.CultureDrillQuestion(drill = drill, options = shuffled)
    }
}
