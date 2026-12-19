package com.sinodrill.app.core.quiz

data class TranslationGradeResult(
    val isCorrect: Boolean,
    val recommendedRating: Int
)

object TranslationEngine {
    val POINT_TYPE_LABELS: Map<String, String> = mapOf(
        "shici" to "实词",
        "xuci" to "虚词",
        "huoyong" to "词类活用",
        "jushi" to "特殊句式",
        "gujin" to "古今异义",
        "tongjia" to "通假字",
        "pianyi" to "偏义复词"
    )

    fun pointTypeLabel(pointType: String): String = POINT_TYPE_LABELS[pointType] ?: pointType

    fun gradeBlanks(
        totalPoints: Int,
        wrongPoints: Int,
        usedHint: Boolean,
        elapsedMs: Long
    ): TranslationGradeResult {
        return when {
            wrongPoints == 0 && !usedHint && elapsedMs <= 25_000L ->
                TranslationGradeResult(isCorrect = true, recommendedRating = 4)
            wrongPoints == 0 && !usedHint ->
                TranslationGradeResult(isCorrect = true, recommendedRating = 3)
            wrongPoints == 0 && usedHint ->
                TranslationGradeResult(isCorrect = true, recommendedRating = 2)
            wrongPoints == 1 && totalPoints >= 3 && !usedHint ->
                TranslationGradeResult(isCorrect = false, recommendedRating = 2)
            else ->
                TranslationGradeResult(isCorrect = false, recommendedRating = 1)
        }
    }

    fun gradeSelfEval(
        totalChecklist: Int,
        checkedCount: Int,
        usedHint: Boolean,
        elapsedMs: Long
    ): TranslationGradeResult {
        val denom = totalChecklist.coerceAtLeast(1)
        val ratio = checkedCount.coerceIn(0, denom).toDouble() / denom.toDouble()
        return when {
            ratio == 1.0 && !usedHint && elapsedMs <= 30_000L ->
                TranslationGradeResult(isCorrect = true, recommendedRating = 4)
            ratio == 1.0 && !usedHint ->
                TranslationGradeResult(isCorrect = true, recommendedRating = 3)
            (ratio == 1.0 && usedHint) || (ratio >= 0.70 && ratio < 1.0) ->
                TranslationGradeResult(isCorrect = (ratio == 1.0), recommendedRating = 2)
            else ->
                TranslationGradeResult(isCorrect = false, recommendedRating = 1)
        }
    }
}
