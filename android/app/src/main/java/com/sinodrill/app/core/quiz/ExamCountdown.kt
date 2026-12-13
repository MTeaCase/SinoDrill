package com.sinodrill.app.core.quiz

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class ExamCountdownResult(
    val todayCst: String,
    val rawDays: Int,
    val daysRemaining: Int,
    val status: String, // "upcoming" | "today" | "passed"
    val statusLabel: String
)

/**
 * Mainland China UTC+08:00 (`Asia/Shanghai`) exam countdown calculator
 * matching `docs/QUIZ_ENGINE_SPEC.md` §6.4.
 */
object ExamCountdown {
    val SHANGHAI_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    fun compute(
        targetDate: String,
        now: Instant = Instant.now()
    ): ExamCountdownResult {
        val today = now.atZone(SHANGHAI_ZONE).toLocalDate()
        val target = LocalDate.parse(targetDate.trim())
        val rawDays = ChronoUnit.DAYS.between(today, target).toInt()
        val daysRemaining = maxOf(0, rawDays)
        val status = when {
            rawDays > 0 -> "upcoming"
            rawDays == 0 -> "today"
            else -> "passed"
        }
        val statusLabel = when (status) {
            "passed" -> "已开考/已结束"
            "today" -> "今日开考"
            else -> "还有 $daysRemaining 天"
        }
        return ExamCountdownResult(
            todayCst = today.toString(),
            rawDays = rawDays,
            daysRemaining = daysRemaining,
            status = status,
            statusLabel = statusLabel
        )
    }

    fun isValidIsoDate(date: String): Boolean {
        if (!Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$").matches(date.trim())) return false
        return runCatching { LocalDate.parse(date.trim()) }.isSuccess
    }
}
