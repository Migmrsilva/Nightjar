package fitness.daylog

import java.time.LocalDate

/**
 * A recovery score set by hand for one day, to see the recovery rules act without waiting for a bad night
 * (docs/DECISIONS.md, D-038). It only counts on [day], and [day] is always the day it was set, so it lapses
 * by itself at midnight.
 */
data class TestRecovery(val day: LocalDate, val recovery: Double) {
    companion object {
        /** The debug screen's choices: a red, a yellow and a green day (RecoveryZone: 0 to 33, to 66, above). */
        val CHOICES: List<Double> = listOf(20.0, 50.0, 80.0)
    }
}

/** Where the test value is kept; the app keeps it in its own preferences. */
interface TestRecoveryStore {
    fun read(): TestRecovery?

    fun write(value: TestRecovery?)
}

/**
 * [base] with today's recovery replaced by the test value while one is set for today. Every other field and
 * every other day reads through unchanged. Code that must never see a test value (the morning notification)
 * reads [base].
 */
class TestRecoverySource(
    val base: RecoverySource,
    private val store: TestRecoveryStore,
    private val today: () -> LocalDate = LocalDate::now,
) : RecoverySource {

    /** The test value when one is set for today; a value left from an earlier day is ignored. */
    fun active(): TestRecovery? = store.read()?.takeIf { it.day == today() }

    /** Sets [recovery] for today, or clears the test value with null. */
    fun set(recovery: Double?) = store.write(recovery?.let { TestRecovery(today(), it) })

    override suspend fun dailyMetrics(date: LocalDate): DailyMetrics? {
        val metrics = base.dailyMetrics(date)
        val test = active()?.takeIf { it.day == date } ?: return metrics
        return (metrics ?: DailyMetrics(date)).copy(recovery = test.recovery)
    }

    override suspend fun dailyMetricsRange(from: LocalDate, to: LocalDate): Map<LocalDate, DailyMetrics> {
        val days = base.dailyMetricsRange(from, to)
        val test = active()?.takeIf { !it.day.isBefore(from) && !it.day.isAfter(to) } ?: return days
        val patched = days.toMutableMap()
        patched[test.day] = (days[test.day] ?: DailyMetrics(test.day)).copy(recovery = test.recovery)
        return patched.toSortedMap()
    }
}
