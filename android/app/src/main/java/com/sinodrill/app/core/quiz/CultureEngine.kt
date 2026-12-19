package com.sinodrill.app.core.quiz

data class CultureGradeResult(
    val isCorrect: Boolean,
    val recommendedRating: Int
)

object CultureEngine {
    val CATEGORIES: List<Pair<String, String>> = listOf(
        "official" to "官职任免",
        "etiquette" to "称谓礼俗",
        "exam" to "科举教育",
        "calendar" to "天文历法",
        "geography" to "地理疆域",
        "kinship" to "宗法器物"
    )

    private val CATEGORY_MAP: Map<String, String> = CATEGORIES.toMap()

    fun categoryLabel(category: String): String = CATEGORY_MAP[category] ?: category

    fun grade(
        isCorrectOption: Boolean,
        usedHint: Boolean,
        elapsedMs: Long
    ): CultureGradeResult {
        if (!isCorrectOption) {
            return CultureGradeResult(isCorrect = false, recommendedRating = 1)
        }
        return when {
            !usedHint && elapsedMs <= 12_000L ->
                CultureGradeResult(isCorrect = true, recommendedRating = 4)
            !usedHint ->
                CultureGradeResult(isCorrect = true, recommendedRating = 3)
            else ->
                CultureGradeResult(isCorrect = true, recommendedRating = 2)
        }
    }
}
