package fitness.daylog

import java.time.LocalDate

/**
 * Where the fitness modules get strap metrics from. The only door into strap data: gym, food and
 * insights code depends on this interface and never on the strap app's own classes, so upstream
 * changes to the strap app cannot break them.
 *
 * Implementations: the strap-backed adapter in `:bridge-noop`, and `FakeRecoverySource` for tests
 * and for users without a strap.
 */
interface RecoverySource {
    /**
     * Metrics for [date], or null when there is no strap data for that day. A read that fails is
     * also reported as null, so callers always fall back to "plan as written".
     */
    suspend fun dailyMetrics(date: LocalDate): DailyMetrics?

    /**
     * Metrics for every day from [from] to [to], both included, that has strap data. The default asks day by
     * day; the strap-backed adapter reads its rows once.
     */
    suspend fun dailyMetricsRange(from: LocalDate, to: LocalDate): Map<LocalDate, DailyMetrics> {
        val days = LinkedHashMap<LocalDate, DailyMetrics>()
        var day = from
        while (!day.isAfter(to)) {
            dailyMetrics(day)?.let { days[day] = it }
            day = day.plusDays(1)
        }
        return days
    }
}
