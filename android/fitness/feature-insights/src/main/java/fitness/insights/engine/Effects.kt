package fitness.insights.engine

import fitness.gym.logic.TrainingLoad
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/** What an effect is measured on (spec, "Effects engine"; D-052). */
enum class Outcome(val fromStrap: Boolean) {
    RECOVERY(true),

    /** Read as ln RMSSD; an effect on it is shown as a percentage. */
    HRV(true),
    RESTING_HR(true),
    SLEEP_EFFICIENCY(true),
    MOOD(false),
    ;

    fun read(day: DayLog): Double? = when (this) {
        RECOVERY -> day.strap?.recovery
        HRV -> PersonalNormals.lnHrv(day)
        RESTING_HR -> day.strap?.restingHr?.toDouble()
        SLEEP_EFFICIENCY -> day.strap?.sleepEfficiencyPct
        MOOD -> day.mood
    }?.takeIf { it.isFinite() }
}

/**
 * A kind of cause. [step] is the amount one effect is given per, in the cause's own units: per 20 g of protein,
 * per hour of sleep. Yes/no causes have a step of 1: days with against days without.
 */
enum class CauseKind(val binary: Boolean, val step: Double, val fromStrap: Boolean = false, val isFood: Boolean = false, val needsGym: Boolean = false) {
    /** A journal behaviour; its day is the day the answer describes (D-048). */
    JOURNAL(binary = true, step = 1.0),
    MOOD(binary = false, step = 1.0),
    PROTEIN(binary = false, step = 20.0, isFood = true),
    CALORIES(binary = false, step = 250.0, isFood = true),

    /** Minutes after midnight, per hour later. */
    LAST_MEAL(binary = false, step = 60.0, isFood = true),
    SESSION_LOAD(binary = false, step = 100.0, needsGym = true),
    HARD_SETS(binary = false, step = 5.0, needsGym = true),
    LOAD_RATIO(binary = false, step = 0.1, needsGym = true),
    STRAIN(binary = false, step = 1.0, fromStrap = true),

    /** The night ending that morning, in hours. */
    SLEEP(binary = false, step = 1.0, fromStrap = true),
}

/** One cause: a kind, and for the journal its behaviour key and latest wording. */
data class Cause(val kind: CauseKind, val journalKey: String? = null, val question: String? = null) {
    val id: String get() = if (journalKey != null) "journal:$journalKey" else kind.name
}

/** The factors every regression holds fixed, read on the cause's day (spec). */
enum class Control { ALCOHOL, SLEEP, SESSION_LOAD, STRAIN }

/** How sure an effect is, read from its 90 % range: how far its nearer end sits from zero. */
enum class Confidence { HIGH, MEDIUM, LOW }

/** One tried cause, outcome and lag, with what the data says. */
data class Effect(
    val cause: Cause,
    val outcome: Outcome,
    /** Days from the cause to the outcome: 0 the same day, 1 the next morning. */
    val lag: Int,
    /** Per [CauseKind.step], in the outcome's units (ln RMSSD for HRV); for yes/no, days with minus days without. */
    val estimate: Double,
    /** The 90 % range, from the block bootstrap. */
    val low: Double,
    val high: Double,
    val p: Double,
    val days: Int,
    /** Yes/no causes only: the days with and without. */
    val withDays: Int?,
    val withoutDays: Int?,
    /** The estimate from the older and the newer half of the days alone. */
    val firstHalf: Double,
    val secondHalf: Double,
    val controls: Set<Control>,
    /** A food cause whose days are mostly AI or restaurant estimates (spec). */
    val mostlyEstimates: Boolean,
    /** Kept by the false-finding control, the same in both halves, and a range clear of zero. */
    val found: Boolean = false,
    val confidence: Confidence? = null,
) {
    val halvesAgree: Boolean get() = firstHalf != 0.0 && secondHalf != 0.0 && (firstHalf > 0) == (secondHalf > 0) && (firstHalf > 0) == (estimate > 0)
}

/**
 * A cause that has not reached the days a test needs, with how far along it is. [days] are the days it was
 * answered on with the outcome known; for a yes/no cause [have] is the rarer answer's share of them.
 */
data class Pending(val cause: Cause, val have: Int, val need: Int, val days: Int = have) {
    /**
     * A yes/no question answered on [Effects.ONE_SIDED_DAYS] days or more whose rarer answer is still short: it is
     * answered the same way nearly every day, so more days are slow to help and "still collecting" would mislead.
     */
    val oneSided: Boolean get() = cause.kind.binary && days >= Effects.ONE_SIDED_DAYS && have < need
}

/** Everything the effects section shows (D-052). */
data class EffectsReport(
    /** The best lag of each cause and outcome with a finding, the surest first. */
    val findings: List<Effect>,
    /** Causes tested with no finding: "not enough evidence yet". */
    val unclear: List<Cause>,
    /** Causes without the days a test needs yet. */
    val collecting: List<Pending>,
    /** Every try, found or not, for the weekly review and the tests. */
    val tried: List<Effect>,
) {
    companion object {
        val EMPTY = EffectsReport(emptyList(), emptyList(), emptyList(), emptyList())
    }
}

/**
 * The effects engine (spec, "Effects engine"; D-052). Pure Kotlin, no dependency: the regression, the block
 * bootstrap and the false-finding control are written here.
 *
 * Per cause, outcome and lag: the outcome is taken as its distance from its own mean over the 30 days before,
 * the cause and the controls are read on the cause's day, and the regression holds the controls fixed by
 * Frisch-Waugh: both sides are first freed of the controls, then the slope is read. Its 90 % range comes from a
 * moving-block bootstrap of 7-day blocks over the days in order; its p from the bootstrap's spread. Across every
 * try, Benjamini-Hochberg keeps false findings under 10 %.
 */
object Effects {
    const val DETREND_DAYS = 30
    const val DETREND_MIN = 14
    val LAGS = 0..2
    const val MIN_EACH_SIDE = 10
    const val MIN_PAIRED = 28

    /** Answered days after which a yes/no question still short of [MIN_EACH_SIDE] is called one-sided. */
    const val ONE_SIDED_DAYS = 60
    const val CONTROL_COVERAGE = 0.8
    const val BLOCK_DAYS = 7
    const val RESAMPLES = 999
    const val FALSE_FINDINGS = 0.10

    /** How far from zero, as a share of the estimate, the range's nearer end sits for [Confidence.HIGH]. */
    private const val ESTIMATE_SHARE = 0.5

    fun of(days: List<DayLog>, today: LocalDate): EffectsReport {
        val sorted = days.filter { !it.date.isAfter(today) }.sortedBy { it.date }
        if (sorted.isEmpty()) return EffectsReport.EMPTY
        val grid = Grid(sorted)
        val outcomes = Outcome.entries.associateWith { detrend(grid.series(it::read)) }
        val firstGym = sorted.firstOrNull { it.trained }?.date
        val ratios = TrainingLoad.series(sorted.mapNotNull { it.training }, today).mapNotNull { p -> p.ratio?.let { p.date to it } }.toMap()
        val onDay = Array(grid.span) { i -> grid.at[i]?.let { controlsOn(it, firstGym) } }
        val controls = Control.entries.associateWith { c -> DoubleArray(grid.span) { i -> onDay[i]?.get(c) ?: Double.NaN } }
        val estimates = BooleanArray(grid.span) { i -> grid.at[i]?.food?.hasEstimate == true }

        val tried = ArrayList<Effect>()
        val pending = ArrayList<Pending>()
        for (cause in causes(sorted)) {
            val values = grid.series { causeValue(cause, it, firstGym, ratios) }
            var tested = false
            var best = Attempt.Short(0, 0)
            for (outcome in Outcome.entries) {
                for (lag in LAGS) {
                    if (lag == 0 && cause.kind.fromStrap && outcome.fromStrap) continue
                    // Mood against mood would only find that a good day tends to follow a good day.
                    if (cause.kind == CauseKind.MOOD && outcome == Outcome.MOOD) continue
                    when (val result = attempt(cause, outcome, lag, values, outcomes.getValue(outcome), controls, estimates)) {
                        is Attempt.Short -> if (result.have > best.have || (result.have == best.have && result.days > best.days)) best = result
                        is Attempt.Done -> {
                            tested = true
                            tried += result.effect
                        }
                    }
                }
            }
            if (!tested) pending += Pending(cause, best.have, if (cause.kind.binary) MIN_EACH_SIDE else MIN_PAIRED, best.days)
        }

        val threshold = BenjaminiHochberg.threshold(tried.map { it.p }, FALSE_FINDINGS)
        val judged = tried.map { e ->
            val clear = (e.low > 0) == (e.high > 0) && e.low != 0.0 && e.high != 0.0
            val found = threshold != null && e.p <= threshold && e.halvesAgree && clear
            if (found) e.copy(found = true, confidence = confidence(e)) else e
        }
        val findings = judged.filter { it.found }
            .groupBy { it.cause.id to it.outcome }
            .map { (_, tries) -> tries.minBy { it.p } }
            .sortedWith(compareBy<Effect> { it.confidence!!.ordinal }.thenBy { it.p })
        val foundCauses = findings.map { it.cause.id }.toSet()
        val unclear = judged.map { it.cause }.distinctBy { it.id }.filter { it.id !in foundCauses }
        return EffectsReport(findings, unclear, pending.sortedByDescending { it.have.toDouble() / it.need }, judged)
    }

    /** HIGH when the range's nearer end is at least half the estimate away from zero, MEDIUM at a quarter. */
    fun confidence(e: Effect): Confidence {
        val near = minOf(abs(e.low), abs(e.high))
        val size = abs(e.estimate)
        return when {
            near >= ESTIMATE_SHARE * size -> Confidence.HIGH
            near >= ESTIMATE_SHARE / 2 * size -> Confidence.MEDIUM
            else -> Confidence.LOW
        }
    }

    /** The journal behaviours with any answer, then the fixed causes. */
    fun causes(days: List<DayLog>): List<Cause> {
        val journal = days.flatMap { it.journal.values }
            .groupBy { it.key }
            .map { (key, answers) -> Cause(CauseKind.JOURNAL, key, answers.maxBy { it.day }.question) }
            .sortedBy { it.journalKey }
        return journal + CauseKind.entries.filter { it != CauseKind.JOURNAL }.map { Cause(it) }
    }

    /** The cause's value on [day], before dividing by its step; null when unknown that day. */
    fun causeValue(cause: Cause, day: DayLog, firstGym: LocalDate?, ratios: Map<LocalDate, Double>): Double? {
        val gymKnown = firstGym != null && !day.date.isBefore(firstGym)
        return when (cause.kind) {
            CauseKind.JOURNAL -> day.journal[cause.journalKey]?.let { if (it.yes && (it.amount ?: 1.0) > 0.0) 1.0 else 0.0 }
            CauseKind.MOOD -> day.mood
            CauseKind.PROTEIN -> day.food?.let { Metric.PROTEIN.read(it) }
            CauseKind.CALORIES -> day.food?.let { Metric.CALORIES.read(it) }
            CauseKind.LAST_MEAL -> day.food?.takeIf { day.foodComplete }?.lastMealMinutes?.toDouble()
            CauseKind.SESSION_LOAD -> if (gymKnown) day.training?.sessionLoad ?: 0.0 else null
            CauseKind.HARD_SETS -> if (gymKnown) (day.training?.hardSets ?: 0).toDouble() else null
            CauseKind.LOAD_RATIO -> ratios[day.date]
            CauseKind.STRAIN -> day.strap?.strain
            CauseKind.SLEEP -> day.strap?.sleepDurationMin?.div(60.0)
        }?.takeIf { it.isFinite() }
    }

    /** The controls on [day]: alcohol only when the journal asked, session load only once the gym is in use. */
    fun controlsOn(day: DayLog, firstGym: LocalDate?): Map<Control, Double?> {
        val alcoholAnswers = day.journal.values.filter { DayTags.isAlcohol(it.key) }
        return mapOf(
            Control.ALCOHOL to if (alcoholAnswers.isEmpty()) null else if (DayTags.alcohol(day)) 1.0 else 0.0,
            Control.SLEEP to day.strap?.sleepDurationMin?.div(60.0),
            Control.SESSION_LOAD to if (firstGym != null && !day.date.isBefore(firstGym)) day.training?.sessionLoad ?: 0.0 else null,
            Control.STRAIN to day.strap?.strain,
        )
    }

    /** A control a cause is itself, or stands in for, is not held fixed for it. */
    fun controlsFor(cause: Cause): Set<Control> = Control.entries.filterNot { control ->
        when (control) {
            Control.ALCOHOL -> cause.kind == CauseKind.JOURNAL && DayTags.isAlcohol(cause.journalKey.orEmpty())
            Control.SLEEP -> cause.kind == CauseKind.SLEEP
            Control.SESSION_LOAD -> cause.kind.needsGym
            Control.STRAIN -> cause.kind == CauseKind.STRAIN
        }
    }.toSet()

    /**
     * The days by position from the first, so a lag is a step in the index and a day without a value is NaN: the
     * engine tries hundreds of causes, outcomes and lags, and date-keyed maps made that slow on a phone.
     */
    private class Grid(sorted: List<DayLog>) {
        private val first: LocalDate = sorted.first().date
        val span = ChronoUnit.DAYS.between(first, sorted.last().date).toInt() + 1
        val at = arrayOfNulls<DayLog>(span).also { a -> sorted.forEach { a[index(it.date)] = it } }

        fun index(date: LocalDate): Int = ChronoUnit.DAYS.between(first, date).toInt()

        fun date(index: Int): LocalDate = first.plusDays(index.toLong())

        fun series(read: (DayLog) -> Double?): DoubleArray = DoubleArray(span) { i -> at[i]?.let(read) ?: Double.NaN }
    }

    /** [outcome] on each day as its distance from its own mean over the 30 days before. */
    fun detrended(days: List<DayLog>, outcome: Outcome): Map<LocalDate, Double> {
        if (days.isEmpty()) return emptyMap()
        val grid = Grid(days.sortedBy { it.date })
        val detrended = detrend(grid.series(outcome::read))
        return detrended.indices.filter { !detrended[it].isNaN() }.associate { grid.date(it) to detrended[it] }
    }

    /** Each value less the mean of the [DETREND_DAYS] before it, NaN with fewer than [DETREND_MIN] of them. */
    private fun detrend(v: DoubleArray): DoubleArray = DoubleArray(v.size) { i ->
        var sum = 0.0
        var n = 0
        for (j in maxOf(0, i - DETREND_DAYS) until i) {
            if (!v[j].isNaN()) {
                sum += v[j]
                n++
            }
        }
        if (v[i].isNaN() || n < DETREND_MIN) Double.NaN else v[i] - sum / n
    }

    private sealed interface Attempt {
        data class Short(val have: Int, val days: Int) : Attempt
        data class Done(val effect: Effect) : Attempt
    }

    /** [x] is the cause and [y] the detrended outcome by day position; [controls] the same for each control. */
    private fun attempt(
        cause: Cause,
        outcome: Outcome,
        lag: Int,
        x: DoubleArray,
        y: DoubleArray,
        controls: Map<Control, DoubleArray>,
        estimates: BooleanArray,
    ): Attempt {
        // The days with both a cause and a detrended outcome, in date order.
        val days = (0 until x.size - lag).filter { !x[it].isNaN() && !y[it + lag].isNaN() }
        fun have(rows: List<Int>): Int =
            if (cause.kind.binary) minOf(rows.count { x[it] == 1.0 }, rows.count { x[it] == 0.0 }) else rows.size
        fun short(rows: List<Int>) = Attempt.Short(have(rows), rows.size)
        val need = if (cause.kind.binary) MIN_EACH_SIDE else MIN_PAIRED
        if (have(days) < need) return short(days)

        // Controls known on at least 80 % of those days are held fixed; days missing one of them are dropped.
        val kept = controlsFor(cause).map { it to controls.getValue(it) }
            .filter { (_, col) -> days.count { !col[it].isNaN() } >= CONTROL_COVERAGE * days.size }
        val rows = days.filter { i -> kept.all { (_, col) -> !col[i].isNaN() } }
        if (have(rows) < need) return short(rows)

        val xs = DoubleArray(rows.size) { x[rows[it]] / cause.kind.step }
        val ys = DoubleArray(rows.size) { y[rows[it] + lag] }
        // A control that never varies over these days says nothing and would make the regression singular.
        val varying = kept.filter { (_, col) -> rows.any { col[it] != col[rows[0]] } }
        val z = Array(rows.size) { r -> DoubleArray(varying.size + 1) { j -> if (j == 0) 1.0 else varying[j - 1].second[rows[r]] } }
        val xr = Regression.residuals(xs, z) ?: return short(rows)
        val yr = Regression.residuals(ys, z) ?: return short(rows)
        val estimate = Regression.slope(xr, yr, IntArray(rows.size) { it }) ?: return short(rows)

        val boot = BlockBootstrap.slopes(xr, yr, BLOCK_DAYS, RESAMPLES, seed("${cause.id}|$outcome|$lag"))
        val se = sd(boot)
        // The spread of a block resample is itself uncertain, about as much as one degree of freedom per separate
        // block: read against the normal the p came out several times too small in pure noise (D-052).
        val df = maxOf(1, rows.size / BLOCK_DAYS - 1).toDouble()
        val p = if (se > 0) StudentT.twoSidedP(estimate / se, df) else if (estimate != 0.0) 0.0 else 1.0
        val half = rows.size / 2
        val first = Regression.slope(xr, yr, IntArray(half) { it }) ?: 0.0
        val second = Regression.slope(xr, yr, IntArray(rows.size - half) { half + it }) ?: 0.0
        val estimated = cause.kind.isFood && rows.count { estimates[it] } > rows.size / 2
        return Attempt.Done(
            Effect(
                cause = cause, outcome = outcome, lag = lag, estimate = estimate,
                low = percentile(boot, 0.05), high = percentile(boot, 0.95), p = p, days = rows.size,
                withDays = if (cause.kind.binary) rows.count { x[it] == 1.0 } else null,
                withoutDays = if (cause.kind.binary) rows.count { x[it] == 0.0 } else null,
                firstHalf = first, secondHalf = second, controls = varying.map { it.first }.toSet(), mostlyEstimates = estimated,
            ),
        )
    }

    /** FNV-1a over UTF-16 code units, so a try's resamples are the same on every run. */
    fun seed(id: String): Long {
        var h = -0x340d631b7bdddcdbL
        for (ch in id) {
            h = h xor ch.code.toLong()
            h *= 0x100000001b3L
        }
        return h
    }

    fun sd(values: DoubleArray): Double {
        if (values.size < 2) return 0.0
        val mean = values.average()
        return sqrt(values.sumOf { (it - mean) * (it - mean) } / (values.size - 1))
    }

    /** The [q] quantile by linear interpolation between order statistics. */
    fun percentile(values: DoubleArray, q: Double): Double {
        val sorted = values.sortedArray()
        val pos = q * (sorted.size - 1)
        val lo = pos.toInt()
        val hi = minOf(lo + 1, sorted.size - 1)
        return sorted[lo] + (sorted[hi] - sorted[lo]) * (pos - lo)
    }
}

/** Least squares by the normal equations, small enough for a handful of controls. */
object Regression {
    /** [v] minus its least-squares fit on the columns of [z]; null when [z] is singular. */
    fun residuals(v: DoubleArray, z: Array<DoubleArray>): DoubleArray? {
        val k = z.firstOrNull()?.size ?: return v.copyOf()
        val a = Array(k) { DoubleArray(k) }
        val b = DoubleArray(k)
        for (i in v.indices) {
            val row = z[i]
            for (r in 0 until k) {
                b[r] += row[r] * v[i]
                for (c in 0 until k) a[r][c] += row[r] * row[c]
            }
        }
        val beta = solve(a, b) ?: return null
        return DoubleArray(v.size) { i -> v[i] - z[i].indices.sumOf { j -> z[i][j] * beta[j] } }
    }

    /** The slope of [y] on [x] through the origin over [rows]: both are residuals, so centred already. */
    fun slope(x: DoubleArray, y: DoubleArray, rows: IntArray): Double? {
        var sxy = 0.0
        var sxx = 0.0
        for (i in rows) {
            sxy += x[i] * y[i]
            sxx += x[i] * x[i]
        }
        return if (sxx > 1e-12) sxy / sxx else null
    }

    /** Gaussian elimination with partial pivoting; null when singular. */
    fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
        val n = b.size
        val m = Array(n) { r -> a[r].copyOf() }
        val v = b.copyOf()
        val scale = (0 until n).maxOfOrNull { abs(m[it][it]) }?.takeIf { it > 0 } ?: return null
        for (col in 0 until n) {
            val pivot = (col until n).maxBy { abs(m[it][col]) }
            if (abs(m[pivot][col]) < 1e-10 * scale) return null
            m[col] = m[pivot].also { m[pivot] = m[col] }
            v[col] = v[pivot].also { v[pivot] = v[col] }
            for (r in col + 1 until n) {
                val f = m[r][col] / m[col][col]
                for (c in col until n) m[r][c] -= f * m[col][c]
                v[r] -= f * v[col]
            }
        }
        val out = DoubleArray(n)
        for (r in n - 1 downTo 0) {
            var s = v[r]
            for (c in r + 1 until n) s -= m[r][c] * out[c]
            out[r] = s / m[r][r]
        }
        return out
    }
}

/**
 * A moving-block bootstrap: neighbouring days are alike, so days are drawn in runs of [BLOCK_DAYS] in order,
 * which keeps that likeness inside each resample and makes the range honest about it (Künsch).
 */
object BlockBootstrap {
    fun slopes(x: DoubleArray, y: DoubleArray, block: Int, resamples: Int, seed: Long): DoubleArray {
        val n = x.size
        val length = minOf(block, n)
        // Running sums, so each block adds in one step rather than one per day.
        val sx = DoubleArray(n + 1)
        val sy = DoubleArray(n + 1)
        val sxy = DoubleArray(n + 1)
        val sxx = DoubleArray(n + 1)
        for (i in 0 until n) {
            sx[i + 1] = sx[i] + x[i]
            sy[i + 1] = sy[i] + y[i]
            sxy[i + 1] = sxy[i] + x[i] * y[i]
            sxx[i + 1] = sxx[i] + x[i] * x[i]
        }
        var state = seed
        val out = DoubleArray(resamples)
        for (b in 0 until resamples) {
            var tx = 0.0
            var ty = 0.0
            var txy = 0.0
            var txx = 0.0
            var filled = 0
            while (filled < n) {
                // SplitMix64 (Steele, Lea and Flood), scaled to the starts by multiply and shift (Lemire): a draw
                // per block, millions per report, where java.util.Random's thread-safe step cost most of the time.
                state += -0x61c8864680b583ebL
                var z = state
                z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
                z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
                z = z xor (z ushr 31)
                val start = (((z ushr 32) * (n - length + 1)) ushr 32).toInt()
                val end = start + minOf(length, n - filled)
                tx += sx[end] - sx[start]
                ty += sy[end] - sy[start]
                txy += sxy[end] - sxy[start]
                txx += sxx[end] - sxx[start]
                filled += end - start
            }
            // A resample is no longer centred, so its slope is taken about its own means.
            val vxx = txx - tx * tx / n
            out[b] = if (vxx > 1e-12) (txy - tx * ty / n) / vxx else 0.0
        }
        return out
    }
}

/** Benjamini-Hochberg: the largest p that keeps the share of false findings under [q]. */
object BenjaminiHochberg {
    /** The p at or under which a try is kept; null when none is. */
    fun threshold(ps: List<Double>, q: Double): Double? {
        val sorted = ps.sorted()
        val m = sorted.size
        var kept: Double? = null
        for (k in 1..m) if (sorted[k - 1] <= k.toDouble() / m * q) kept = sorted[k - 1]
        return kept
    }
}

/** Student's t distribution, for the p of an estimate against its bootstrap spread. */
object StudentT {
    /** P(|T| >= |t|) with [df] degrees of freedom: the regularized incomplete beta at df / (df + t²). */
    fun twoSidedP(t: Double, df: Double): Double = IncompleteBeta.regularized(df / (df + t * t), df / 2, 0.5).coerceIn(0.0, 1.0)

    /** The positive t whose two-sided p is [p], by bisection: 1.812 for 0.10 with 10 degrees of freedom. */
    fun quantile(p: Double, df: Double): Double {
        var low = 0.0
        var high = 1e4
        repeat(200) {
            val mid = (low + high) / 2
            if (twoSidedP(mid, df) > p) low = mid else high = mid
        }
        return (low + high) / 2
    }
}

/** The regularized incomplete beta function by Lentz's continued fraction (Numerical Recipes, 6.4). */
object IncompleteBeta {
    private const val EPS = 1e-14
    private const val TINY = 1e-300
    private const val MAX_TERMS = 300

    fun regularized(x: Double, a: Double, b: Double): Double {
        if (x <= 0.0) return 0.0
        if (x >= 1.0) return 1.0
        val front = exp(lnGamma(a + b) - lnGamma(a) - lnGamma(b) + a * ln(x) + b * ln(1 - x))
        return if (x < (a + 1) / (a + b + 2)) front * fraction(x, a, b) / a else 1 - front * fraction(1 - x, b, a) / b
    }

    private fun fraction(x: Double, a: Double, b: Double): Double {
        var c = 1.0
        var d = 1 - (a + b) * x / (a + 1)
        if (abs(d) < TINY) d = TINY
        d = 1 / d
        var h = d
        for (m in 1..MAX_TERMS) {
            val m2 = 2.0 * m
            var aa = m * (b - m) * x / ((a - 1 + m2) * (a + m2))
            d = 1 + aa * d
            if (abs(d) < TINY) d = TINY
            c = 1 + aa / c
            if (abs(c) < TINY) c = TINY
            d = 1 / d
            h *= d * c
            aa = -(a + m) * (a + b + m) * x / ((a + m2) * (a + 1 + m2))
            d = 1 + aa * d
            if (abs(d) < TINY) d = TINY
            c = 1 + aa / c
            if (abs(c) < TINY) c = TINY
            d = 1 / d
            val step = d * c
            h *= step
            if (abs(step - 1) < EPS) break
        }
        return h
    }

    /** ln Γ by Lanczos' approximation (g = 7, nine terms), accurate to about 1e-15 for positive arguments. */
    fun lnGamma(z: Double): Double {
        if (z < 0.5) return ln(Math.PI / kotlin.math.sin(Math.PI * z)) - lnGamma(1 - z)
        val x = z - 1
        var sum = LANCZOS[0]
        for (i in 1 until LANCZOS.size) sum += LANCZOS[i] / (x + i)
        val t = x + 7.5
        return 0.5 * ln(2 * Math.PI) + (x + 0.5) * ln(t) - t + ln(sum)
    }

    private val LANCZOS = doubleArrayOf(
        0.99999999999980993, 676.5203681218851, -1259.1392167224028, 771.32342877765313,
        -176.61502916214059, 12.507343278686905, -0.13857109526572012, 9.9843695780195716e-6, 1.5056327351493116e-7,
    )
}
