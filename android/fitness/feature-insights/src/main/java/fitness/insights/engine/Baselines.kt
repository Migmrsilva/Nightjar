package fitness.insights.engine

import fitness.daylog.DailyMetrics
import fitness.daylog.FoodDay
import fitness.daylog.UsualRange
import fitness.gym.logic.BodyDay
import java.time.LocalDate
import kotlin.math.exp

/** A strap, food or body metric the insights compare with the user's own normal. */
enum class Metric(
    /** True when a higher value is the better direction, false when lower is, null when neither. */
    val higherIsBetter: Boolean?,
    private val fromStrap: ((DailyMetrics) -> Double?)? = null,
    private val fromFood: ((FoodDay) -> Double?)? = null,
    private val fromBody: ((BodyDay) -> Double?)? = null,
) {
    RECOVERY(true, { it.recovery }),
    HRV(true, { it.hrvRmssdMs }),
    RESTING_HR(false, { it.restingHr?.toDouble() }),
    SLEEP_HOURS(true, { it.sleepDurationMin?.div(60.0) }),
    DEEP_SLEEP_HOURS(true, { it.deepSleepMin?.div(60.0) }),
    REM_SLEEP_HOURS(true, { it.remSleepMin?.div(60.0) }),
    SLEEP_EFFICIENCY(true, { it.sleepEfficiencyPct }),
    RESP_RATE(null, { it.respRateBpm }),
    SPO2(true, { it.spo2Pct }),
    SKIN_TEMP_DEV(null, { it.skinTempDevC }),
    STRAIN(null, { it.strain }),
    STEPS(true, { it.steps?.toDouble() }),

    /**
     * Food (D-035): only days ticked complete on the Meals tab count (D-049), and today is left out while it is
     * being logged.
     */
    CALORIES(null, fromFood = { it.kcal }),
    PROTEIN(true, fromFood = { it.proteinG }),

    /**
     * Body weight (D-043): the day's weigh-in, so the 7-day column is the mean of the week's weigh-ins, the same
     * 7-day average the Body screen shows. Neither direction is better: the goal decides.
     */
    WEIGHT(null, fromBody = { it.weightKg }),
    ;

    /** A food metric: its latest complete day is yesterday, since today is still being logged (D-035). */
    val isFood: Boolean get() = fromFood != null

    /** A body metric, read from the day's weigh-in (D-043). */
    val isBody: Boolean get() = fromBody != null

    /** Counted up through the day, so today's value is only the day so far (D-056). */
    val growsThroughDay: Boolean get() = this == STRAIN || this == STEPS

    /** The strap value, null for a food metric. */
    fun read(metrics: DailyMetrics): Double? = fromStrap?.invoke(metrics)

    /** The food value, null for a strap metric and for a day with nothing logged or not ticked complete (D-049). */
    fun read(food: FoodDay): Double? = if (food.entries > 0 && food.complete) fromFood?.invoke(food) else null

    /** The body value, null for any other metric and for a day without a weigh-in. */
    fun read(body: BodyDay): Double? = fromBody?.invoke(body)

    /** The value on [day] from whichever store holds this metric. */
    fun read(day: DayLog): Double? = when {
        isFood -> day.food?.let { read(it) }
        fromBody != null -> day.body?.let { read(it) }
        else -> day.strap?.let { read(it) }
    }
}

/**
 * Today against the user's own recent past (spec, "Baselines"): the 7-day average including today, and the
 * 30-day normal from the 30 days before today. Today is left out of the normal so an odd day cannot pull its
 * own yardstick towards itself. Food metrics do the same from yesterday, the last complete day (D-035). Strain
 * and steps still count up today, so their 7 days are the 7 before today (D-056).
 */
data class Baseline(
    val metric: Metric,
    /** The day [today] is read from: today, or yesterday for a food metric. */
    val day: LocalDate,
    /** The value on [day]. */
    val today: Double?,
    val avg7: Double?,
    val normal30: Double?,
    /** Days with a value in the 30-day window: how much the normal rests on. */
    val normalDays: Int,
    /** The [UsualRange] of the 90 days before [day], the one a metric's own page draws too (D-062); null under ten values. */
    val low: Double? = null,
    val high: Double? = null,
) {
    /** True once the normal rests on enough days to compare against. */
    val normalReady: Boolean get() = normal30 != null && normalDays >= Baselines.MIN_NORMAL_DAYS

    /** Today minus the normal, null when either is missing or the normal is not ready yet. */
    val delta: Double? get() = if (today != null && normalReady) today - normal30!! else null
}

object Baselines {
    const val SHORT_WINDOW = 7
    const val NORMAL_WINDOW = 30

    /** Fewer days than this and the screen says the normal is still being built. */
    const val MIN_NORMAL_DAYS = 7

    fun of(days: List<DayLog>, today: LocalDate, metric: Metric): Baseline {
        val byDate = days.associateBy { it.date }
        val anchor = if (metric.isFood) today.minusDays(1) else today
        fun value(date: LocalDate): Double? = byDate[date]?.let { metric.read(it) }?.takeIf { it.isFinite() }
        // Today's strain or steps so far would pull the week down until the day ends (D-056): their week is the
        // seven whole days before today. Today's value is still shown on its own.
        val skip = if (metric.growsThroughDay) 1 else 0
        val week = (skip until skip + SHORT_WINDOW).mapNotNull { value(anchor.minusDays(it.toLong())) }
        val month = (1..NORMAL_WINDOW).mapNotNull { value(anchor.minusDays(it.toLong())) }
        val usual = UsualRange.before(anchor, days.mapNotNull { d -> metric.read(d)?.takeIf { it.isFinite() }?.let { d.date to it } }.toMap())
        return Baseline(
            metric = metric,
            day = anchor,
            today = value(anchor),
            avg7 = week.takeIf { it.isNotEmpty() }?.average(),
            normal30 = month.takeIf { it.isNotEmpty() }?.average(),
            normalDays = month.size,
            low = usual?.low,
            high = usual?.high,
        )
    }

    fun all(days: List<DayLog>, today: LocalDate): List<Baseline> = Metric.entries.map { of(days, today, it) }

    /**
     * [all] with the metrics the body-sign flags judge on the flags' own figures (D-050): HRV as the geometric mean
     * of the week and of 60 days, breathing rate and resting heart rate against 60 days. Before this
     * one screen gave HRV as "31 ms against 39" in the flag and "32 against 38" in the table (D-062).
     */
    fun shown(days: List<DayLog>, today: LocalDate): List<Baseline> {
        val byDate = days.associateBy { it.date }
        return all(days, today).map { b ->
            when (b.metric) {
                Metric.HRV -> Flags.hrvBand(byDate, today)?.let {
                    b.copy(avg7 = exp(it.week), normal30 = exp(it.normal.mean), normalDays = it.normal.days)
                } ?: b
                Metric.RESP_RATE, Metric.RESTING_HR ->
                    PersonalNormals.of(byDate, today.minusDays(PersonalNormals.WINDOW_DAYS.toLong()), today.minusDays(1)) { b.metric.read(it) }?.let {
                        b.copy(normal30 = it.mean, normalDays = it.days)
                    } ?: b
                else -> b
            }
        }
    }
}
