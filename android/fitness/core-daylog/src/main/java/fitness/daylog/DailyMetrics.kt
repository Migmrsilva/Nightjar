package fitness.daylog

import java.time.LocalDate

/**
 * One day of strap metrics, in the units the fitness modules use.
 *
 * Every metric is nullable on its own: a WHOOP 5.0 night can carry sleep but no HRV, and recovery
 * stays null until the strap app has built an HRV baseline. A day with no metric at all is
 * represented by a null [DailyMetrics], never by an instance full of nulls.
 *
 * The day is the local calendar day the night ENDS on, the same keying the strap app uses: today's
 * recovery and sleep describe last night.
 */
data class DailyMetrics(
    val date: LocalDate,
    /** Recovery score, 0 to 100. */
    val recovery: Double? = null,
    /** Overnight HRV as RMSSD, in milliseconds. */
    val hrvRmssdMs: Double? = null,
    /** Resting heart rate, in beats per minute. */
    val restingHr: Int? = null,
    /** Time asleep in the main night, in minutes. */
    val sleepDurationMin: Double? = null,
    /** Sleep efficiency (time asleep over time in bed), 0 to 100 percent. */
    val sleepEfficiencyPct: Double? = null,
    /** Day strain on the 0 to 21 scale. */
    val strain: Double? = null,
    /** Deep (slow-wave) sleep in the main night, in minutes. */
    val deepSleepMin: Double? = null,
    /** REM sleep in the main night, in minutes. */
    val remSleepMin: Double? = null,
    /** Mean breathing rate during sleep, in breaths per minute. */
    val respRateBpm: Double? = null,
    /** Skin temperature during sleep, as a deviation from the strap's own baseline, in degrees Celsius. */
    val skinTempDevC: Double? = null,
    /** Mean blood oxygen during sleep, 0 to 100 percent. */
    val spo2Pct: Double? = null,
    /** Steps over the day. */
    val steps: Int? = null,
) {
    /** True when at least one metric is present. */
    val hasAnyMetric: Boolean
        get() = recovery != null || hrvRmssdMs != null || restingHr != null ||
            sleepDurationMin != null || sleepEfficiencyPct != null || strain != null ||
            deepSleepMin != null || remSleepMin != null || respRateBpm != null ||
            skinTempDevC != null || spo2Pct != null || steps != null
}
