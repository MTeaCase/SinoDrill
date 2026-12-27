package com.sinodrill.app.core.fsrs

import android.content.Context
import com.sinodrill.app.core.model.FsrsCardState
import com.sinodrill.app.core.model.FsrsConfig
import kotlinx.serialization.json.Json
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.random.Random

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

/**
 * Deterministic FSRS-6 scheduler configured from `public/schema/fsrs_config.json` and
 * aligned 1:1 with `ts-fsrs` (`web/`) so Web and Android produce identical `stability`,
 * `difficulty`, `state`, `learning_steps`, and `scheduled_days` within `1e-7`.
 */
class FsrsEngine(val config: FsrsConfig) {
    val configVersion: String = config.fsrsConfigVersion
    val masteryMinStabilityDays: Double = config.masteryThreshold.minStabilityDays

    private val w: DoubleArray = config.w.toDoubleArray().also {
        require(it.size == 21) { "FSRS-6 requires exactly 21 weights, got ${it.size}" }
    }
    private val decay: Double = -w[20]
    private val factor: Double = roundTo8(exp((1.0 / decay) * ln(0.9)) - 1.0)
    private val intervalModifier: Double = roundTo8((config.requestRetention.pow(1.0 / decay) - 1.0) / factor)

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

    fun review(
        current: FsrsCardSnapshot?,
        ratingValue: Int,
        now: Instant = Instant.now(),
        enableFuzz: Boolean = config.enableFuzz,
        fuzzSeed: Long? = null
    ): FsrsCardSnapshot {
        require(ratingValue in 1..4) { "Invalid rating: $ratingValue" }
        val base = current ?: FsrsCardSnapshot(
            state = FsrsCardState.New,
            due = now,
            stability = 0.0,
            difficulty = 0.0,
            elapsedDays = 0.0,
            scheduledDays = 0.0,
            learningSteps = 0,
            reps = 0,
            lapses = 0,
            lastReview = null
        )

        val elapsedDays = if (base.state != FsrsCardState.New && base.lastReview != null) {
            dateDiffInDaysUtc(base.lastReview, now).toDouble()
        } else {
            0.0
        }

        return when (base.state) {
            FsrsCardState.New -> scheduleNew(base, ratingValue, now, elapsedDays, enableFuzz, fuzzSeed)
            FsrsCardState.Learning, FsrsCardState.Relearning ->
                scheduleLearning(base, ratingValue, now, elapsedDays, enableFuzz, fuzzSeed)
            FsrsCardState.Review ->
                scheduleReview(base, ratingValue, now, elapsedDays, enableFuzz, fuzzSeed)
        }
    }

    fun previewAllRatings(
        current: FsrsCardSnapshot?,
        now: Instant = Instant.now(),
        enableFuzz: Boolean = config.enableFuzz,
        fuzzSeed: Long? = null
    ): Map<Int, RatingPreview> {
        val labels = mapOf(1 to "重来", 2 to "困难", 3 to "良好", 4 to "简单")
        val dailyOnly = !config.enableShortTerm
        return (1..4).associateWith { r ->
            val next = review(current, r, now, enableFuzz, fuzzSeed)
            val daysOverride = if (dailyOnly && next.scheduledDays >= 1.0) {
                next.scheduledDays.roundToInt().coerceAtLeast(1)
            } else {
                null
            }
            RatingPreview(
                rating = r,
                label = labels.getValue(r),
                intervalLabel = formatIntervalChinese(
                    due = next.due,
                    now = now,
                    dailyOnly = dailyOnly,
                    scheduledDays = daysOverride
                ),
                nextDue = next.due,
                nextSnapshot = next
            )
        }
    }

    fun shouldRequeueAndLog(rating: Int, isRetry: Boolean): Pair<Boolean, Boolean> {
        if (isRetry) {
            return (rating == 1) to false
        }
        val requeue = config.sessionRequeueOnAgain && rating == 1
        return requeue to true
    }

    fun buildStudyLearnSnapshot(
        now: Instant = Instant.now(),
        action: String = "learn_tomorrow"
    ): FsrsCardSnapshot {
        val cfg = config.studyLearnInitialCard
        val isSkip = action == "skip_familiar"
        val days = if (isSkip) cfg.skipFamiliarScheduledDays else cfg.scheduledDays
        val stability = if (isSkip) cfg.skipFamiliarStabilityDays else cfg.stabilityDays
        return FsrsCardSnapshot(
            state = FsrsCardState.Review,
            due = computeNextStudyDay0400(now, addDays = days),
            stability = stability,
            difficulty = cfg.difficulty,
            elapsedDays = 0.0,
            scheduledDays = days.toDouble(),
            learningSteps = 0,
            reps = cfg.reps,
            lapses = 0,
            lastReview = now
        )
    }

    private fun scheduleNew(
        base: FsrsCardSnapshot,
        rating: Int,
        now: Instant,
        elapsedDays: Double,
        enableFuzz: Boolean,
        fuzzSeed: Long? = null
    ): FsrsCardSnapshot {
        val nextD = clamp(initDifficulty(rating), 1.0, 10.0)
        val nextS = initStability(rating)
        val candidate = base.copy(
            difficulty = nextD,
            stability = nextS,
            elapsedDays = elapsedDays,
            reps = base.reps + 1,
            lastReview = now
        )
        return if (config.enableShortTerm) {
            applyLearningSteps(candidate, base.state, base.learningSteps, rating, FsrsCardState.Learning, now, elapsedDays, enableFuzz, fuzzSeed)
        } else {
            val ivl = nextInterval(nextS, elapsedDays, enableFuzz, fuzzSeed)
            candidate.copy(
                state = FsrsCardState.Review,
                learningSteps = 0,
                scheduledDays = ivl.toDouble(),
                due = computeDailyDue(now, ivl)
            )
        }
    }

    private fun scheduleLearning(
        base: FsrsCardSnapshot,
        rating: Int,
        now: Instant,
        elapsedDays: Double,
        enableFuzz: Boolean,
        fuzzSeed: Long? = null
    ): FsrsCardSnapshot {
        val (nextD, nextS) = nextDs(base.difficulty, base.stability, elapsedDays, rating, null)
        val candidate = base.copy(
            difficulty = nextD,
            stability = nextS,
            elapsedDays = elapsedDays,
            reps = base.reps + 1,
            lastReview = now
        )
        return applyLearningSteps(candidate, base.state, base.learningSteps, rating, base.state, now, elapsedDays, enableFuzz, fuzzSeed)
    }

    private fun scheduleReview(
        base: FsrsCardSnapshot,
        rating: Int,
        now: Instant,
        elapsedDays: Double,
        enableFuzz: Boolean,
        fuzzSeed: Long? = null
    ): FsrsCardSnapshot {
        val r = forgettingCurve(elapsedDays, base.stability)
        if (rating == 1) {
            val (nextD, nextS) = nextDs(base.difficulty, base.stability, elapsedDays, 1, r)
            val candidate = base.copy(
                difficulty = nextD,
                stability = nextS,
                elapsedDays = elapsedDays,
                reps = base.reps + 1,
                lapses = base.lapses + 1,
                lastReview = now
            )
            return if (config.enableShortTerm) {
                applyLearningSteps(candidate, FsrsCardState.Review, base.learningSteps, 1, FsrsCardState.Relearning, now, elapsedDays, enableFuzz, fuzzSeed)
            } else {
                val ivl = nextInterval(nextS, elapsedDays, enableFuzz, fuzzSeed)
                candidate.copy(
                    state = FsrsCardState.Review,
                    learningSteps = 0,
                    scheduledDays = ivl.toDouble(),
                    due = computeDailyDue(now, ivl)
                )
            }
        }

        val (_, sHard) = nextDs(base.difficulty, base.stability, elapsedDays, 2, r)
        val (_, sGood) = nextDs(base.difficulty, base.stability, elapsedDays, 3, r)
        val (_, sEasy) = nextDs(base.difficulty, base.stability, elapsedDays, 4, r)

        var hardIvl = nextInterval(sHard, elapsedDays, enableFuzz, fuzzSeed)
        var goodIvl = nextInterval(sGood, elapsedDays, enableFuzz, fuzzSeed)
        hardIvl = min(hardIvl, goodIvl)
        goodIvl = max(goodIvl, hardIvl + 1)
        val easyIvl = max(nextInterval(sEasy, elapsedDays, enableFuzz, fuzzSeed), goodIvl + 1)

        val (nextD, nextS) = nextDs(base.difficulty, base.stability, elapsedDays, rating, r)
        val chosenIvl = when (rating) {
            2 -> hardIvl
            3 -> goodIvl
            else -> easyIvl
        }
        return base.copy(
            state = FsrsCardState.Review,
            difficulty = nextD,
            stability = nextS,
            elapsedDays = elapsedDays,
            scheduledDays = chosenIvl.toDouble(),
            learningSteps = 0,
            reps = base.reps + 1,
            lastReview = now,
            due = if (config.enableShortTerm) {
                now.plus(chosenIvl.toLong(), ChronoUnit.DAYS)
            } else {
                computeDailyDue(now, chosenIvl)
            }
        )
    }

    private fun applyLearningSteps(
        candidate: FsrsCardSnapshot,
        sourceState: FsrsCardState,
        curStep: Int,
        rating: Int,
        toState: FsrsCardState,
        now: Instant,
        elapsedDays: Double,
        enableFuzz: Boolean,
        fuzzSeed: Long? = null
    ): FsrsCardSnapshot {
        val steps = if (sourceState == FsrsCardState.Relearning || sourceState == FsrsCardState.Review) {
            config.relearningStepsMinutes
        } else {
            config.learningStepsMinutes
        }

        val (scheduledMinutes, nextStep) = computeLearningStep(steps, sourceState, curStep, rating)
        return if (scheduledMinutes in 1 until 1440) {
            candidate.copy(
                state = toState,
                learningSteps = nextStep,
                scheduledDays = 0.0,
                due = now.plus(scheduledMinutes.toLong(), ChronoUnit.MINUTES)
            )
        } else if (scheduledMinutes >= 1440) {
            val days = floor(scheduledMinutes / 1440.0).toInt().coerceAtLeast(1)
            candidate.copy(
                state = FsrsCardState.Review,
                learningSteps = nextStep,
                scheduledDays = days.toDouble(),
                due = if (config.enableShortTerm) {
                    now.plus(scheduledMinutes.toLong(), ChronoUnit.MINUTES)
                } else {
                    computeDailyDue(now, days)
                }
            )
        } else {
            val ivl = nextInterval(candidate.stability, elapsedDays, enableFuzz, fuzzSeed)
            candidate.copy(
                state = FsrsCardState.Review,
                learningSteps = 0,
                scheduledDays = ivl.toDouble(),
                due = if (config.enableShortTerm) {
                    now.plus(ivl.toLong(), ChronoUnit.DAYS)
                } else {
                    computeDailyDue(now, ivl)
                }
            )
        }
    }

    private fun computeLearningStep(
        steps: List<Int>,
        state: FsrsCardState,
        curStep: Int,
        rating: Int
    ): Pair<Int, Int> {
        if (steps.isEmpty() || curStep >= steps.size) return 0 to 0
        val first = steps[0]
        if (state == FsrsCardState.Review) {
            val stepMin = steps.getOrElse(curStep.coerceAtLeast(0)) { first }
            return if (rating == 1) stepMin to 0 else 0 to 0
        }
        return when (rating) {
            1 -> first to 0
            2 -> {
                val hardMin = if (steps.size == 1) {
                    (first * 1.5).roundToInt()
                } else {
                    ((first + steps[1]) / 2.0).roundToInt()
                }
                hardMin to curStep
            }
            3 -> {
                val nextIdx = curStep + 1
                if (nextIdx < steps.size) steps[nextIdx] to nextIdx else 0 to 0
            }
            else -> 0 to 0
        }
    }

    private fun initStability(g: Int): Double = max(w[g - 1], 0.1)

    private fun initDifficulty(g: Int): Double = roundTo8(w[4] - exp((g - 1) * w[5]) + 1.0)

    private fun linearDamping(deltaD: Double, oldD: Double): Double =
        roundTo8(deltaD * (10.0 - oldD) / 9.0)

    private fun meanReversion(init: Double, current: Double): Double =
        roundTo8(w[7] * init + (1.0 - w[7]) * current)

    private fun nextDifficulty(d: Double, g: Int): Double {
        val deltaD = -w[6] * (g - 3)
        val nextD = d + linearDamping(deltaD, d)
        return clamp(meanReversion(initDifficulty(4), nextD), 1.0, 10.0)
    }

    private fun forgettingCurve(elapsedDays: Double, stability: Double): Double =
        roundTo8((1.0 + factor * elapsedDays / stability).pow(decay))

    private fun nextRecallStability(d: Double, s: Double, r: Double, g: Int): Double {
        val hardPenalty = if (g == 2) w[15] else 1.0
        val easyBound = if (g == 4) w[16] else 1.0
        val next = s * (
            1.0 + exp(w[8]) * (11.0 - d) * s.pow(-w[9]) *
                (exp((1.0 - r) * w[10]) - 1.0) * hardPenalty * easyBound
            )
        return roundTo8(clamp(next, S_MIN, 36500.0))
    }

    private fun nextForgetStability(d: Double, s: Double, r: Double): Double {
        val next = w[11] * d.pow(-w[12]) * ((s + 1.0).pow(w[13]) - 1.0) * exp((1.0 - r) * w[14])
        return roundTo8(clamp(next, S_MIN, 36500.0))
    }

    private fun nextShortTermStability(s: Double, g: Int): Double {
        val sinc = s.pow(-w[19]) * exp(w[17] * (g - 3 + w[18]))
        val masked = if (g >= 2) max(sinc, 1.0) else sinc
        return roundTo8(clamp(s * masked, S_MIN, 36500.0))
    }

    private fun nextDs(
        d: Double,
        s: Double,
        t: Double,
        g: Int,
        rOpt: Double?
    ): Pair<Double, Double> {
        if (d == 0.0 && s == 0.0) {
            return clamp(initDifficulty(g), 1.0, 10.0) to initStability(g)
        }
        val r = rOpt ?: forgettingCurve(t, s)
        val newS = if (t == 0.0 && config.enableShortTerm) {
            nextShortTermStability(s, g)
        } else if (g == 1) {
            val sAfterFail = nextForgetStability(d, s, r)
            val nextSMin = if (config.enableShortTerm) s / exp(w[17] * w[18]) else s
            clamp(roundTo8(nextSMin), S_MIN, sAfterFail)
        } else {
            nextRecallStability(d, s, r, g)
        }
        return nextDifficulty(d, g) to newS
    }

    private fun nextInterval(s: Double, elapsedDays: Double, enableFuzz: Boolean, fuzzSeed: Long? = null): Int {
        val minDays = config.minIntervalDays.coerceAtLeast(1)
        val raw = (s * intervalModifier).roundToInt()
            .coerceAtLeast(minDays)
            .coerceAtMost(config.maximumInterval)
        if (!enableFuzz || raw < 2.5) return raw
        val delta = computeFuzzDelta(raw.toDouble())
        val minIvl = max(
            if (raw > elapsedDays) elapsedDays.toInt() + 1 else 2,
            (raw - delta).roundToInt().coerceAtLeast(2)
        )
        val maxIvl = min((raw + delta).roundToInt(), config.maximumInterval)
        val safeMin = min(minIvl, maxIvl)
        if (safeMin >= maxIvl) return safeMin
        val rng = if (fuzzSeed != null) Random(fuzzSeed) else Random.Default
        return rng.nextInt(safeMin, maxIvl + 1)
    }

    private fun computeFuzzDelta(ivl: Double): Double {
        var delta = 1.0
        delta += 0.15 * max(min(ivl, 7.0) - 2.5, 0.0)
        delta += 0.10 * max(min(ivl, 20.0) - 7.0, 0.0)
        delta += 0.05 * max(ivl - 20.0, 0.0)
        return delta
    }

    companion object {
        private const val S_MIN = 0.01
        val SHANGHAI_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

        /**
         * Computes the next Asia/Shanghai 04:00 study-day boundary (`addDays = 1` for tomorrow, `7` for skip familiar).
         */
        fun computeNextStudyDay0400(now: Instant, addDays: Int = 1): Instant {
            val zoned = now.atZone(SHANGHAI_ZONE)
            val studyDay = if (zoned.hour < 4) zoned.toLocalDate().minusDays(1) else zoned.toLocalDate()
            return studyDay.plusDays(addDays.coerceAtLeast(1).toLong())
                .atTime(4, 0)
                .atZone(SHANGHAI_ZONE)
                .toInstant()
        }

        /**
         * Aligns every daily-mode `due` (`intervalDays >= 1`) to the target Asia/Shanghai study day
         * `04:00 CST` boundary (Anki-style rollover), matching Web `clampDailyCard`.
         */
        fun computeDailyDue(now: Instant, intervalDays: Int): Instant {
            val safeDays = intervalDays.coerceAtLeast(1)
            return computeNextStudyDay0400(now, addDays = safeDays)
        }

        private fun clamp(v: Double, minVal: Double, maxVal: Double): Double =
            min(max(v, minVal), maxVal)

        private fun roundTo8(v: Double): Double {
            val factor = 100_000_000.0
            return round(v * factor) / factor
        }

        private fun dateDiffInDaysUtc(last: Instant, cur: Instant): Long {
            val d1 = last.atZone(ZoneOffset.UTC).toLocalDate()
            val d2 = cur.atZone(ZoneOffset.UTC).toLocalDate()
            return ChronoUnit.DAYS.between(d1, d2).coerceAtLeast(0L)
        }

        /**
         * Derives a deterministic Fuzz seed from `(targetId, reps, studyDayKey)` so rating
         * previews and commits always agree identically when `enableFuzz == true` (P1-15).
         */
        fun computeFuzzSeed(targetId: String, reps: Int, now: Instant): Long {
            val zoned = now.atZone(SHANGHAI_ZONE)
            val studyDay = if (zoned.hour < 4) zoned.toLocalDate().minusDays(1) else zoned.toLocalDate()
            val key = "$targetId:$reps:$studyDay"
            var hash = -3750763034362895579L // FNV-1a 64-bit offset basis
            for (ch in key) {
                hash = hash xor ch.code.toLong()
                hash *= 1099511628211L
            }
            return hash
        }

        fun formatIntervalChinese(
            due: Instant,
            now: Instant,
            dailyOnly: Boolean = true,
            scheduledDays: Int? = null
        ): String {
            if (!dailyOnly) {
                val diffMs = max(0L, Duration.between(now, due).toMillis())
                val minutes = (diffMs / 60_000.0).roundToInt()
                if (minutes < 60) {
                    return "${max(1, minutes)}分钟"
                }
                val hours = (minutes / 60.0).roundToInt()
                if (hours < 24) {
                    return "${hours}小时"
                }
            }
            val days = scheduledDays?.coerceAtLeast(1) ?: run {
                val startZoned = now.atZone(SHANGHAI_ZONE)
                val startDay = if (startZoned.hour < 4) startZoned.toLocalDate().minusDays(1) else startZoned.toLocalDate()
                val dueZoned = due.atZone(SHANGHAI_ZONE)
                val dueDay = if (dueZoned.hour < 4) dueZoned.toLocalDate().minusDays(1) else dueZoned.toLocalDate()
                ChronoUnit.DAYS.between(startDay, dueDay).toInt().coerceAtLeast(1)
            }
            if (days == 1) {
                return "明天复习"
            }
            if (days < 30) {
                return "$days 天后复习"
            }
            val months = max(1, (days / 30.0).roundToInt())
            if (months < 12) {
                return "$months 个月后复习"
            }
            val years = String.format(Locale.US, "%.1f", days / 365.0).removeSuffix(".0")
            return "$years 年后复习"
        }
    }
}
