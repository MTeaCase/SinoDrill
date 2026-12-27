package com.sinodrill.app.core.quiz

import com.sinodrill.app.core.model.CountsPreview
import com.sinodrill.app.core.model.Entry
import com.sinodrill.app.core.model.Wordbook
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ShanghaiDayBucket(
    val dateCst: String,
    val label: String,
    val count: Int
)

data class Shanghai7DayActivity(
    val todayCst: String,
    val days: List<ShanghaiDayBucket>,
    val countsByDate: Map<String, Int>
)

data class GrammarWordbookResolution(
    val wordbook: Wordbook?,
    val fallbackTriggered: Boolean
)

data class FormattedTranslationDisplay(
    val isAnnotationNote: Boolean,
    val label: String,
    val displayText: String
)

/**
 * Shared v1.2.1 pure formatting, bucketing, denominator isolation, and fallback helpers
 * aligned 1:1 with `web/` and `public/schema/parity_test_vectors.json#v1_2_1_ux_vectors`.
 */
object UxParityHelpers {
    val SHANGHAI_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
    private val ANNOTATION_TRANSLATION_REGEX = Regex("^（[^）]+）\\s*")
    private val DAY_LABEL_FMT = DateTimeFormatter.ofPattern("M/d")

    fun computeShanghai7DayActivity(
        reviewTimestampsUtc: List<String>,
        nowUtcIso: String? = null
    ): Shanghai7DayActivity {
        val nowInstant = if (!nowUtcIso.isNullOrBlank()) Instant.parse(nowUtcIso) else Instant.now()
        val today = nowInstant.atZone(SHANGHAI_ZONE).toLocalDate()
        val countMap = HashMap<LocalDate, Int>()
        for (ts in reviewTimestampsUtc) {
            val d = runCatching { Instant.parse(ts).atZone(SHANGHAI_ZONE).toLocalDate() }.getOrNull() ?: continue
            countMap[d] = (countMap[d] ?: 0) + 1
        }
        val days = ArrayList<ShanghaiDayBucket>(7)
        val countsByDate = LinkedHashMap<String, Int>(7)
        for (offset in 6 downTo 0) {
            val d = today.minusDays(offset.toLong())
            val iso = d.toString()
            val cnt = countMap[d] ?: 0
            days.add(ShanghaiDayBucket(dateCst = iso, label = d.format(DAY_LABEL_FMT), count = cnt))
            countsByDate[iso] = cnt
        }
        return Shanghai7DayActivity(
            todayCst = today.toString(),
            days = days,
            countsByDate = countsByDate
        )
    }

    fun computeCoreCurriculumSenseCount(entries: List<Entry>): Int {
        var total = 0
        for (e in entries) {
            if (e.wordbookIds.isNotEmpty()) {
                total += e.senses.size
            }
        }
        return total
    }

    fun resolveGrammarWordbookFallback(
        activeWordbook: Wordbook,
        installedWordbooks: List<Wordbook>
    ): GrammarWordbookResolution {
        if (activeWordbook.drillIds.isNotEmpty()) {
            return GrammarWordbookResolution(wordbook = activeWordbook, fallbackTriggered = false)
        }
        val sameStage = installedWordbooks.firstOrNull {
            it.drillIds.isNotEmpty() && it.stage == activeWordbook.stage
        }
        if (sameStage != null) {
            return GrammarWordbookResolution(wordbook = sameStage, fallbackTriggered = true)
        }
        val anyGrammar = installedWordbooks.firstOrNull { it.drillIds.isNotEmpty() }
        if (anyGrammar != null) {
            return GrammarWordbookResolution(wordbook = anyGrammar, fallbackTriggered = true)
        }
        return GrammarWordbookResolution(wordbook = null, fallbackTriggered = true)
    }

    fun formatPackCountsSubtitle(counts: CountsPreview?): String {
        if (counts == null) return ""
        val nf = NumberFormat.getIntegerInstance(Locale.US)
        val parts = ArrayList<String>(6)
        if (counts.entries > 0) parts.add("${nf.format(counts.entries)} 词条")
        if (counts.passages > 0) parts.add("${nf.format(counts.passages)} 篇精读")
        if (counts.punctuationDrills > 0) parts.add("${nf.format(counts.punctuationDrills)} 道断句")
        if (counts.dictationDrills > 0) parts.add("${nf.format(counts.dictationDrills)} 道默写")
        if (counts.translationDrills > 0) parts.add("${nf.format(counts.translationDrills)} 道翻译")
        if (counts.cultureDrills > 0) parts.add("${nf.format(counts.cultureDrills)} 道常识")
        return parts.joinToString(" · ")
    }

    fun formatPackSizeLabel(totalSizeBytes: Long): String {
        return if (totalSizeBytes >= 1024L * 1024L) {
            String.format(Locale.US, "%.2f MB", totalSizeBytes / (1024.0 * 1024.0))
        } else {
            "${(totalSizeBytes / 1024L).coerceAtLeast(1L)} KB"
        }
    }

    fun formatTranslationDisplay(translation: String): FormattedTranslationDisplay {
        val trimmed = translation.trim()
        val isNote = ANNOTATION_TRANSLATION_REGEX.containsMatchIn(trimmed)
        return FormattedTranslationDisplay(
            isAnnotationNote = isNote,
            label = if (isNote) "课下注释参考" else "白话译文",
            displayText = if (isNote) trimmed.replaceFirst(ANNOTATION_TRANSLATION_REGEX, "").trim() else trimmed
        )
    }

    /**
     * Wraps a work title in Chinese book-title marks without producing double marks when the
     * title already includes `《》` (e.g. `《论语》十二章` -> `《论语》十二章`, `劝学` -> `《劝学》`) (P1-08).
     */
    fun formatWorkTitle(work: String): String {
        val trimmed = work.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.contains('《') && trimmed.contains('》')) {
            trimmed
        } else {
            "《$trimmed》"
        }
    }
}
