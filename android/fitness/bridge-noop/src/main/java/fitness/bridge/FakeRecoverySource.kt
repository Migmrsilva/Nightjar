package fitness.bridge

import fitness.daylog.DailyMetrics
import fitness.daylog.RecoverySource
import java.time.LocalDate

/**
 * In-memory [RecoverySource] for unit tests and for users without a strap.
 *
 * Holds a fixed map of days. An empty instance answers null for every day, which every rule treats
 * as "no strap data, plan as written".
 */
class FakeRecoverySource(
    days: Map<LocalDate, DailyMetrics> = emptyMap(),
) : RecoverySource {

    private val days: Map<LocalDate, DailyMetrics> = days.toMap()

    override suspend fun dailyMetrics(date: LocalDate): DailyMetrics? = days[date]

    companion object {
        /** A source with no strap data at all, for users who train without a strap. */
        val NONE: RecoverySource = FakeRecoverySource()

        /** A source holding [metrics], keyed by each one's own date. */
        fun of(vararg metrics: DailyMetrics): FakeRecoverySource =
            FakeRecoverySource(metrics.associateBy { it.date })
    }
}
