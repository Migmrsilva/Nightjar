package fitness.bridge

import fitness.daylog.DailyMetrics
import java.time.LocalDate

/**
 * Converts the strap app's stored values ([NoopDayRow]) into [DailyMetrics]. Pure Kotlin, no
 * Android types, unit tested in `NoopMetricsMapperTest`.
 *
 * Conversions (facts from docs/NOOP_MAP.md, section "Daily metrics"):
 *  - Strain: the strap app stores "Effort" on 0 to 100 (`StrainScorer.maxStrain = 100.0`) and maps
 *    WHOOP's 0 to 21 Day Strain onto it linearly (`whoopMaxStrain = 21.0`). This reverses that map.
 *  - Sleep efficiency: stored as a 0 to 1 fraction. One importer still writes 0 to 100, so a value
 *    above [EFFICIENCY_PERCENT_THRESHOLD] is read as a percentage already.
 *
 * Invalid values (NaN, infinite, zero or negative where impossible) become null rather than being
 * passed on. Out-of-range scores are clamped to their scale; out-of-range readings (breathing rate,
 * skin temperature, SpO2) are dropped, since clamping a bad reading would make it look real.
 */
object NoopMetricsMapper {

    /** Top of the strap app's Effort scale. */
    const val EFFORT_MAX = 100.0

    /** Top of the WHOOP Day Strain scale this fork uses. */
    const val STRAIN_MAX = 21.0

    /** Efficiencies above this are percentages already; at or below, fractions. */
    const val EFFICIENCY_PERCENT_THRESHOLD = 1.5

    /** Breathing rates outside this are sensor noise, not a night's average. */
    val RESP_RATE_RANGE = 4.0..40.0

    /** A skin-temperature deviation beyond this is a bad reading. */
    val SKIN_TEMP_DEV_RANGE = -5.0..5.0

    /** SpO2 below this is a bad reading. */
    val SPO2_RANGE = 70.0..100.0

    /** Metrics for [date] from [row], or null when the row is missing or holds no usable metric. */
    fun toDailyMetrics(date: LocalDate, row: NoopDayRow?): DailyMetrics? {
        if (row == null) return null
        val metrics = DailyMetrics(
            date = date,
            recovery = row.recovery?.finiteOrNull()?.coerceIn(0.0, 100.0),
            hrvRmssdMs = row.avgHrvMs?.finiteOrNull()?.takeIf { it > 0.0 },
            restingHr = row.restingHr?.takeIf { it > 0 },
            sleepDurationMin = row.totalSleepMin?.finiteOrNull()?.takeIf { it > 0.0 },
            sleepEfficiencyPct = row.efficiency?.finiteOrNull()?.let(::efficiencyPercent),
            strain = row.effort?.finiteOrNull()?.let(::effortToStrain),
            deepSleepMin = row.deepMin?.finiteOrNull()?.takeIf { it >= 0.0 },
            remSleepMin = row.remMin?.finiteOrNull()?.takeIf { it >= 0.0 },
            respRateBpm = row.respRateBpm?.finiteOrNull()?.takeIf { it in RESP_RATE_RANGE },
            skinTempDevC = row.skinTempDevC?.finiteOrNull()?.takeIf { it in SKIN_TEMP_DEV_RANGE },
            spo2Pct = row.spo2Pct?.finiteOrNull()?.takeIf { it in SPO2_RANGE },
            steps = row.steps?.takeIf { it >= 0 },
        )
        return metrics.takeIf { it.hasAnyMetric }
    }

    /** Strap-app Effort (0 to 100) to Day Strain (0 to 21). */
    fun effortToStrain(effort: Double): Double =
        (effort * STRAIN_MAX / EFFORT_MAX).coerceIn(0.0, STRAIN_MAX)

    /** Stored efficiency (fraction, or percentage from one importer) to a 0 to 100 percentage. */
    fun efficiencyPercent(stored: Double): Double? {
        if (stored < 0.0) return null
        val pct = if (stored <= EFFICIENCY_PERCENT_THRESHOLD) stored * 100.0 else stored
        return pct.coerceAtMost(100.0)
    }

    private fun Double.finiteOrNull(): Double? = takeIf { it.isFinite() }
}
