package com.sinodrill.app.core.quiz

import java.time.Instant

data class MistakeLogInput(
    val logId: String = "",
    val isCorrect: Boolean,
    val rating: Int,
    val reviewedAtIso: String,
    val exerciseMode: String = ""
)

data class MistakeEvaluation(
    val activeMistake: Boolean,
    val status: String, // "active" | "resolved" | "none"
    val latestReviewedAtIso: String?,
    val latestExerciseMode: String?,
    val mistakeCount: Int
)

/**
 * Deterministic Mistake Notebook state machine matching `docs/QUIZ_ENGINE_SPEC.md` §6.3.
 */
object MistakeNotebookEngine {

    fun evaluate(
        lapses: Int,
        reviewLogs: List<MistakeLogInput>
    ): MistakeEvaluation {
        val sorted = reviewLogs.sortedWith(
            compareBy<MistakeLogInput>(
                { runCatching { Instant.parse(it.reviewedAtIso).toEpochMilli() }.getOrDefault(0L) },
                { it.reviewedAtIso },
                { it.logId }
            )
        )
        val latest = sorted.lastOrNull()
        val wrongLogCount = sorted.count { !it.isCorrect }

        if (latest == null) {
            val active = lapses > 0
            return MistakeEvaluation(
                activeMistake = active,
                status = if (active) "active" else "none",
                latestReviewedAtIso = null,
                latestExerciseMode = null,
                mistakeCount = lapses
            )
        }

        if (!latest.isCorrect) {
            return MistakeEvaluation(
                activeMistake = true,
                status = "active",
                latestReviewedAtIso = latest.reviewedAtIso,
                latestExerciseMode = latest.exerciseMode.ifBlank { null },
                mistakeCount = maxOf(lapses, wrongLogCount)
            )
        }

        if (latest.rating >= 3) {
            val everWrong = lapses > 0 || wrongLogCount > 0
            return MistakeEvaluation(
                activeMistake = false,
                status = if (everWrong) "resolved" else "none",
                latestReviewedAtIso = latest.reviewedAtIso,
                latestExerciseMode = latest.exerciseMode.ifBlank { null },
                mistakeCount = maxOf(lapses, wrongLogCount)
            )
        }

        // latest.isCorrect == true && latest.rating <= 2 (Again/Hard, e.g. solved with hint)
        val lastClearedIdx = sorted.indexOfLast { it.isCorrect && it.rating >= 3 }
        val hasPriorWrongAfterClear = sorted.drop(lastClearedIdx + 1).any { !it.isCorrect }
        val active = hasPriorWrongAfterClear || (lastClearedIdx == -1 && lapses > 0)
        return MistakeEvaluation(
            activeMistake = active,
            status = if (active) "active" else "none",
            latestReviewedAtIso = latest.reviewedAtIso,
            latestExerciseMode = latest.exerciseMode.ifBlank { null },
            mistakeCount = maxOf(lapses, wrongLogCount)
        )
    }
}
