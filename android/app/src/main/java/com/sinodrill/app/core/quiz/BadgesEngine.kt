package com.sinodrill.app.core.quiz

import android.content.Context
import com.sinodrill.app.core.model.BadgeDefinition
import com.sinodrill.app.core.model.BadgesConfig
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class BadgeMetrics(
    val maxStreakDays: Int = 0,
    val masteredCoreSenses: Int = 0,
    val engagedPassages: Int = 0,
    val resolvedMistakes: Int = 0,
    val masteredPunctuationDrills: Int = 0,
    val masteredDictationDrills: Int = 0,
    val masteredTranslationAndCultureDrills: Int = 0
)

data class BadgeEvaluation(
    val badge: BadgeDefinition,
    val metricValue: Int,
    val unlocked: Boolean,
    val progress: Float
)

object BadgesEngine {
    private val json = Json { ignoreUnknownKeys = true }

    fun parseConfig(rawJson: String): BadgesConfig = json.decodeFromString(rawJson)

    fun loadFromAssets(context: Context): BadgesConfig {
        return runCatching {
            context.assets.open("schema/badges_config.json").bufferedReader().use {
                parseConfig(it.readText())
            }
        }.getOrDefault(BadgesConfig())
    }

    /**
     * Maps a UTC instant to its Asia/Shanghai study day using a 04:00 CST rollover boundary,
     * matching FSRS daily due dates and daily quotas identically.
     */
    fun studyDayDate0400Cst(instant: Instant): LocalDate {
        val zoned = instant.atZone(UxParityHelpers.SHANGHAI_ZONE)
        return if (zoned.hour < 4) zoned.toLocalDate().minusDays(1) else zoned.toLocalDate()
    }

    fun computeMaxStreakDays(reviewTimestampsUtc: List<String>): Int {
        if (reviewTimestampsUtc.isEmpty()) return 0
        val dates = reviewTimestampsUtc.mapNotNull { ts ->
            runCatching {
                studyDayDate0400Cst(Instant.parse(ts))
            }.getOrNull()
        }.distinct().sorted()
        if (dates.isEmpty()) return 0

        var maxStreak = 1
        var current = 1
        for (i in 1 until dates.size) {
            val prev: LocalDate = dates[i - 1]
            val cur: LocalDate = dates[i]
            if (ChronoUnit.DAYS.between(prev, cur) == 1L) {
                current += 1
                if (current > maxStreak) maxStreak = current
            } else {
                current = 1
            }
        }
        return maxStreak
    }

    fun metricValueFor(metric: String, metrics: BadgeMetrics): Int = when (metric) {
        "max_streak_days" -> metrics.maxStreakDays
        "mastered_core_senses" -> metrics.masteredCoreSenses
        "engaged_passages" -> metrics.engagedPassages
        "resolved_mistakes" -> metrics.resolvedMistakes
        "mastered_punctuation_drills" -> metrics.masteredPunctuationDrills
        "mastered_dictation_drills" -> metrics.masteredDictationDrills
        "mastered_translation_and_culture_drills" -> metrics.masteredTranslationAndCultureDrills
        else -> 0
    }

    fun evaluateAll(config: BadgesConfig, metrics: BadgeMetrics): List<BadgeEvaluation> {
        return config.badges.map { badge ->
            val value = metricValueFor(badge.metric, metrics)
            val threshold = badge.threshold.coerceAtLeast(1)
            val unlocked = value >= threshold
            val progress = (value.toFloat() / threshold.toFloat()).coerceIn(0f, 1f)
            BadgeEvaluation(
                badge = badge,
                metricValue = value,
                unlocked = unlocked,
                progress = progress
            )
        }
    }
}
