package com.sinodrill.app.core.quiz

import com.sinodrill.app.core.model.ExamScopePref
import com.sinodrill.app.core.model.ExerciseMode

object ExamScopeFilter {
    val JUNIOR_VOLUMES: List<Pair<String, String>> = listOf(
        "g7a" to "七上",
        "g7b" to "七下",
        "g8a" to "八上",
        "g8b" to "八下",
        "g9a" to "九上",
        "g9b" to "九下"
    )
    val SENIOR_VOLUMES: List<Pair<String, String>> = listOf(
        "hs_req1" to "必修上",
        "hs_req2" to "必修下",
        "hs_opt1" to "选必上",
        "hs_opt2" to "选必中",
        "hs_opt3" to "选必下"
    )
    private val VOLUME_LABELS: Map<String, String> = (JUNIOR_VOLUMES + SENIOR_VOLUMES).toMap()

    fun resolveEffectiveStage(pref: ExamScopePref, activeWordbookStage: String): String {
        return if (pref.stage == "auto") {
            if (activeWordbookStage == "junior") "junior" else "senior"
        } else {
            pref.stage
        }
    }

    fun matches(
        pref: ExamScopePref,
        effectiveStage: String,
        stageTags: List<String>,
        isTextbook: Boolean,
        textbookVolume: String?,
        category: String? = null,
        genre: String? = null
    ): Boolean {
        if (effectiveStage != "all" && effectiveStage !in stageTags) {
            return false
        }
        val scope = pref.scope
        val scopeOk = when {
            scope == "all" || scope.isBlank() -> true
            scope == "textbook_all" -> isTextbook
            scope == "extracurricular" -> !isTextbook
            scope.startsWith("cat:") -> category == scope.removePrefix("cat:")
            else -> textbookVolume == scope
        }
        if (!scopeOk) return false

        val prefGenre = pref.genre
        if (genre != null && (prefGenre == "prose" || prefGenre == "poetry")) {
            return genre == prefGenre
        }
        return true
    }

    fun formatStageLabel(stage: String): String = when (stage) {
        "junior" -> "初中"
        "senior" -> "高中"
        "all" -> "全部"
        else -> "自动"
    }

    fun formatScopeLabel(scope: String): String = when {
        scope == "all" || scope.isBlank() -> "全部"
        scope == "textbook_all" -> "课内"
        scope == "extracurricular" -> "课外"
        scope.startsWith("cat:") -> CultureEngine.categoryLabel(scope.removePrefix("cat:"))
        else -> VOLUME_LABELS[scope] ?: scope
    }

    fun formatScopePillLabel(
        pref: ExamScopePref,
        activeWordbookStage: String,
        mode: ExerciseMode
    ): String {
        val effStage = resolveEffectiveStage(pref, activeWordbookStage)
        val stagePart = formatStageLabel(effStage)
        val scopePart = formatScopeLabel(pref.scope)
        val genreSuffix = if (mode == ExerciseMode.DICTATION_DRILL && (pref.genre == "prose" || pref.genre == "poetry")) {
            if (pref.genre == "prose") " · 文言" else " · 诗词"
        } else {
            ""
        }
        return "$stagePart · $scopePart$genreSuffix"
    }
}
