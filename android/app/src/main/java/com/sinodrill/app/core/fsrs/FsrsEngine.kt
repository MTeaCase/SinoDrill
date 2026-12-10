package com.sinodrill.app.core.fsrs

import android.content.Context
import com.sinodrill.app.core.model.FsrsCardState
import com.sinodrill.app.core.model.FsrsConfig
import io.github.openspacedrepetition.Card
import io.github.openspacedrepetition.Rating
import io.github.openspacedrepetition.Scheduler
import io.github.openspacedrepetition.State
import kotlinx.serialization.json.Json
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.roundToInt

data class RatingMappingInput(
    val correct: Boolean,
    val usedHint: Boolean,
    val hesitatedOrChanged: Boolean,
    val elapsedMs: Long,
    val markedEasy: Boolean
)

data class FsrsCardSnapshot(
    val state: FsrsCardState,
    val due: Instant,
    val stability: Double,
    val difficulty: Double,
    val elapsedDays: Double,
    val scheduledDays: Double,
    val learningSteps: Int,
    val reps: Int,
    val lapses: Int,
    val lastReview: Instant?
)

data class RatingPreview(
    val rating: Int,
    val label: String,
    val intervalLabel: String,
    val nextDue: Instant,
    val nextSnapshot: FsrsCardSnapshot
)

object FsrsConfigLoader {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(rawJson: String): FsrsConfig = json.decodeFromString(rawJson)

    fun loadFromAssets(context: Context): FsrsConfig {
        val raw = context.assets.open("schema/fsrs_config.json").bufferedReader().use { it.readText() }
        return parse(raw)
    }
}

class FsrsEngine(val config: FsrsConfig) {
    val configVersion: String = config.fsrsConfigVersion
    val masteryMinStabilityDays: Double = config.masteryThreshold.minStabilityDays

    fun isMastered(state: FsrsCardState, stability: Double): Boolean {
        return state.name == config.masteryThreshold.requiredState &&
            stability >= masteryMinStabilityDays
    }

    fun mapResponseToRating(input: RatingMappingInput): Int {
        if (!input.correct || input.usedHint) return 1
        if (input.hesitatedOrChanged || input.elapsedMs > 12_000L) return 2
        if (input.markedEasy || input.elapsedMs <= 3_500L) return 4
        return 3
    }

    private fun buildScheduler(enableFuzz: Boolean): Scheduler {
        val learning = if (config.enableShortTerm) {
            config.learningStepsMinutes.map { Duration.ofMinutes(it.toLong()) }.toTypedArray()
        } else {
            emptyArray()
        }
        val relearning = if (config.enableShortTerm) {
            config.relearningStepsMinutes.map { Duration.ofMinutes(it.toLong()) }.toTypedArray()
        } else {
            emptyArray()
        }
        return Scheduler.builder()
            .parameters(config.w.toDoubleArray())
            .desiredRetention(config.requestRetention)
            .maximumInterval(config.maximumInterval)
            .learningSteps(learning)
            .relearningSteps(relearning)
            .enableFuzzing(enableFuzz)
            .build()
    }

    fun review(
        current: FsrsCardSnapshot?,
        ratingValue: Int,
        now: Instant = Instant.now(),
        enableFuzz: Boolean = config.enableFuzz
    ): FsrsCardSnapshot {
        val scheduler = buildScheduler(enableFuzz)
        val rating = ratingFromInt(ratingValue)
        val prevState = current?.state ?: FsrsCardState.New
        val prevReps = current?.reps ?: 0
        val prevLapses = current?.lapses ?: 0
        val prevLastReview = current?.lastReview

        val libCard = toLibraryCard(current, now)
        val result = scheduler.reviewCard(libCard, rating, now)
        val updated = result.card()

        val nextState = stateFromLibrary(updated.state)
        val nextDue = updated.due
        val elapsedDays = if (prevLastReview != null) {
            ChronoUnit.DAYS.between(prevLastReview, now).coerceAtLeast(0).toDouble()
        } else {
            0.0
        }
        val scheduledDays = if (nextState == FsrsCardState.Review) {
            ChronoUnit.DAYS.between(now, nextDue).coerceAtLeast(0).toDouble()
        } else {
            0.0
        }
        val nextLapses = if (prevState == FsrsCardState.Review && ratingValue == 1) {
            prevLapses + 1
        } else {
            prevLapses
        }

        return FsrsCardSnapshot(
            state = nextState,
            due = nextDue,
            stability = updated.stability ?: 0.0,
            difficulty = updated.difficulty ?: 0.0,
            elapsedDays = elapsedDays,
            scheduledDays = scheduledDays,
            learningSteps = updated.step ?: 0,
            reps = prevReps + 1,
            lapses = nextLapses,
            lastReview = now
        )
    }

    fun previewAllRatings(
        current: FsrsCardSnapshot?,
        now: Instant = Instant.now(),
        enableFuzz: Boolean = config.enableFuzz
    ): Map<Int, RatingPreview> {
        val labels = mapOf(1 to "重来", 2 to "困难", 3 to "良好", 4 to "简单")
        return (1..4).associateWith { r ->
            val next = review(current, r, now, enableFuzz)
            RatingPreview(
                rating = r,
                label = labels.getValue(r),
                intervalLabel = formatIntervalChinese(next.due, now),
                nextDue = next.due,
                nextSnapshot = next
            )
        }
    }

    private fun toLibraryCard(snapshot: FsrsCardSnapshot?, now: Instant): Card {
        if (snapshot == null || snapshot.state == FsrsCardState.New) {
            return Card.builder().due(now).build()
        }
        val builder = Card.builder()
            .due(snapshot.due)
            .state(
                when (snapshot.state) {
                    FsrsCardState.New, FsrsCardState.Learning -> State.LEARNING
                    FsrsCardState.Review -> State.REVIEW
                    FsrsCardState.Relearning -> State.RELEARNING
                }
            )
            .step(snapshot.learningSteps)
        if (snapshot.stability > 0.0) {
            builder.stability(snapshot.stability)
        }
        if (snapshot.difficulty > 0.0) {
            builder.difficulty(snapshot.difficulty)
        }
        if (snapshot.lastReview != null) {
            builder.lastReview(snapshot.lastReview)
        }
        return builder.build()
    }

    private fun stateFromLibrary(state: State): FsrsCardState = when (state) {
        State.LEARNING -> FsrsCardState.Learning
        State.REVIEW -> FsrsCardState.Review
        State.RELEARNING -> FsrsCardState.Relearning
    }

    private fun ratingFromInt(rating: Int): Rating = when (rating) {
        1 -> Rating.AGAIN
        2 -> Rating.HARD
        3 -> Rating.GOOD
        4 -> Rating.EASY
        else -> Rating.GOOD
    }

    companion object {
        fun formatIntervalChinese(due: Instant, now: Instant): String {
            val diffMs = max(0L, Duration.between(now, due).toMillis())
            val minutes = (diffMs / 60_000.0).roundToInt()
            if (minutes < 60) {
                return "${max(1, minutes)}分钟"
            }
            val hours = (minutes / 60.0).roundToInt()
            if (hours < 24) {
                return "${hours}小时"
            }
            val days = (diffMs / 86_400_000.0).roundToInt()
            if (days < 30) {
                return "${max(1, days)}天"
            }
            val months = (days / 30.0).roundToInt()
            if (months < 12) {
                return "${months}个月"
            }
            val years = String.format("%.1f", days / 365.0).removeSuffix(".0")
            return "${years}年"
        }
    }
}
