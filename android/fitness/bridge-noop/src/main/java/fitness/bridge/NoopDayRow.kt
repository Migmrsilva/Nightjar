package fitness.bridge

/**
 * One day of metrics exactly as the strap app stores it, before any unit conversion.
 *
 * Mirrors the fields this fork reads from the strap app's `dailyMetric` table (`DailyMetric` in
 * `com.noop.data`). The scales are the strap app's, not the fork's: see [NoopMetricsMapper] for
 * the conversion and docs/NOOP_MAP.md for where each value comes from.
 */
data class NoopDayRow(
    /** The strap app's day key, `yyyy-MM-dd`, the local day the night ends on. */
    val day: String,
    /** Recovery ("Charge"), 0 to 100. */
    val recovery: Double? = null,
    /** Overnight RMSSD, ms (`DailyMetric.avgHrv`). */
    val avgHrvMs: Double? = null,
    /** Resting heart rate, bpm. */
    val restingHr: Int? = null,
    /** Minutes asleep in the main night. */
    val totalSleepMin: Double? = null,
    /** Sleep efficiency. Stored as a 0 to 1 fraction; one importer writes 0 to 100. */
    val efficiency: Double? = null,
    /** Day strain on the strap app's 0 to 100 "Effort" scale (`DailyMetric.strain`). */
    val effort: Double? = null,
    /** Deep sleep, minutes (`DailyMetric.deepMin`). */
    val deepMin: Double? = null,
    /** REM sleep, minutes (`DailyMetric.remMin`). */
    val remMin: Double? = null,
    /** Mean breathing rate during sleep, breaths per minute (`DailyMetric.respRateBpm`). */
    val respRateBpm: Double? = null,
    /** Skin-temperature deviation from baseline, degrees C (`DailyMetric.skinTempDevC`). */
    val skinTempDevC: Double? = null,
    /** Mean SpO2 during sleep, percent (`DailyMetric.spo2Pct`). */
    val spo2Pct: Double? = null,
    /** Steps (`DailyMetric.steps`). */
    val steps: Int? = null,
)
