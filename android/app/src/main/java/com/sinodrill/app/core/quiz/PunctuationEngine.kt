package com.sinodrill.app.core.quiz

data class PunctuationGradeResult(
    val slashedText: String,
    val missedBreaks: List<Int>,
    val wrongBreaks: List<Int>,
    val acceptedExtraBreaks: List<Int>,
    val errorCount: Int,
    val isCorrect: Boolean,
    val recommendedRating: Int
)

/**
 * Pure Kotlin classical punctuation ("文言断句") engine matching `docs/QUIZ_ENGINE_SPEC.md` §6.1.
 * All break positions use 0-based Unicode code-point indices under the half-open prefix convention:
 * `raw_text[:k] + "/" + raw_text[k:]`.
 */
object PunctuationEngine {

    fun toCodePointStrings(text: String): List<String> {
        val result = ArrayList<String>(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val count = Character.charCount(cp)
            result.add(text.substring(i, i + count))
            i += count
        }
        return result
    }

    fun renderSlashedText(rawText: String, breakIndices: Collection<Int>): String {
        val chars = toCodePointStrings(rawText)
        val breakSet = breakIndices.filter { it in 1 until chars.size }.toHashSet()
        return buildString(rawText.length + breakSet.size) {
            chars.forEachIndexed { idx, ch ->
                if (idx in breakSet) append('/')
                append(ch)
            }
        }
    }

    /**
     * Mode 4 progressive hint penalty (`QUIZ_ENGINE_SPEC §7.3`):
     * First clue out of >=2 clues is a gentle nudge (no penalty); revealing >=2 clues
     * (or the sole clue when `totalClues == 1`) applies Hard(2) cap penalty.
     */
    fun shouldPenalizeHint(totalClues: Int, revealedCount: Int): Boolean {
        if (revealedCount <= 0) return false
        if (totalClues <= 1) return true
        return revealedCount >= 2
    }

    fun grade(
        rawText: String,
        breakIndices: List<Int>,
        acceptableExtraBreaks: List<Int>,
        userBreaks: List<Int>,
        usedHint: Boolean,
        elapsedMs: Long
    ): PunctuationGradeResult {
        val required = breakIndices.toHashSet()
        val acceptable = acceptableExtraBreaks.toHashSet()
        val selected = userBreaks.toHashSet()

        val missed = breakIndices.filter { it !in selected }
        val acceptedExtra = userBreaks
            .filter { it in acceptable && it !in required }
            .distinct()
            .sorted()
        val wrong = userBreaks
            .filter { it !in required && it !in acceptable }
            .distinct()
            .sorted()

        val errorCount = missed.size + wrong.size
        val isCorrect = errorCount == 0

        val rating = when {
            errorCount == 0 && !usedHint && elapsedMs <= 8_000L -> 4
            errorCount == 0 && !usedHint -> 3
            errorCount == 0 && usedHint -> 2
            errorCount == 1 && required.size >= 3 && !usedHint -> 2
            else -> 1
        }

        return PunctuationGradeResult(
            slashedText = renderSlashedText(rawText, breakIndices),
            missedBreaks = missed,
            wrongBreaks = wrong,
            acceptedExtraBreaks = acceptedExtra,
            errorCount = errorCount,
            isCorrect = isCorrect,
            recommendedRating = rating
        )
    }
}
