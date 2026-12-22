package fitness.insights.engine

import fitness.daylog.FoodDay
import fitness.daylog.HeartRateHistory
import fitness.daylog.RecoverySource
import fitness.daylog.SelfReportSource
import fitness.gym.logic.BodyDay
import fitness.gym.logic.TrainingDay
import java.time.LocalDate

/**
 * Reads the stores and builds the day's report: the strap's days through [RecoverySource], the gym's through
 * [trainingDays], the food log through [foodDays] with the protein target from [proteinTargetG], and body weight
 * through [bodyDays], flagged only while [holdsWeight] (D-043), and the journal and mood through [selfReports]
 * (D-048), and the strap's heart rate over each recent gym session through [heartRate] (D-051). Shared by the
 * insights screen and the daily job, so both say the same thing.
 *
 * Reads [InsightsEngine.HISTORY_DAYS] back, so the effects see the whole journal history; everything else in the
 * report looks at the last [InsightsEngine.WINDOW_DAYS] only. With [effects] false the effects engine is skipped,
 * for the daily job, which never shows them (D-052).
 */
object InsightsLoader {
    /** Days back the sessions' heart-rate load is read: the week the report shows it for. */
    const val TRIMP_DAYS = 7L

    suspend fun load(
        source: RecoverySource?,
        trainingDays: suspend (from: LocalDate) -> List<TrainingDay>,
        today: LocalDate,
        foodDays: suspend (from: LocalDate, to: LocalDate) -> List<FoodDay> = { _, _ -> emptyList() },
        proteinTargetG: suspend () -> Int? = { null },
        bodyDays: suspend (from: LocalDate, to: LocalDate) -> List<BodyDay> = { _, _ -> emptyList() },
        holdsWeight: suspend () -> Boolean = { true },
        selfReports: SelfReportSource? = null,
        heartRate: HeartRateHistory? = null,
        effects: Boolean = true,
    ): InsightsReport {
        val from = today.minusDays(InsightsEngine.HISTORY_DAYS - 1)
        val metrics = source?.dailyMetricsRange(from, today).orEmpty()
        val read = trainingDays(from).filter { !it.date.isAfter(today) }
        val training = if (heartRate == null) read else withTrimp(read, metrics, heartRate, today)
        val food = foodDays(from, today)
        val body = bodyDays(from, today)
        // Filed by wake day, so the day after [today] holds no answer yet and [from]'s answers sit on [from] + 1.
        val journal = selfReports?.journal(from.plusDays(1), today).orEmpty()
        val mood = selfReports?.mood(from, today).orEmpty()
        val days = DayLogs.build(from, today, metrics, training, food, body, journal, mood)
        return InsightsEngine.report(days, today, proteinTargetG(), holdsWeight(), effects)
    }

    /**
     * Adds Banister's heart-rate load to the sessions of the last [TRIMP_DAYS], the week the report shows it for;
     * reading every session's heart rate further back would slow each read for nothing shown. The resting heart
     * rate is that morning's, or the median of the last [InsightsEngine.WINDOW_DAYS] without one. Without a max
     * heart rate in the profile there is no figure.
     */
    private suspend fun withTrimp(
        days: List<TrainingDay>,
        metrics: Map<LocalDate, fitness.daylog.DailyMetrics>,
        heartRate: HeartRateHistory,
        today: LocalDate,
    ): List<TrainingDay> {
        val maxHr = heartRate.maxHr?.toDouble() ?: return days
        val windowStart = today.minusDays(InsightsEngine.WINDOW_DAYS - 1)
        val rests = metrics.filterKeys { !it.isBefore(windowStart) }.values.mapNotNull { it.restingHr?.toDouble() }.sorted()
        val medianRest = rests.getOrNull(rests.size / 2)
        val trimpStart = today.minusDays(TRIMP_DAYS - 1)
        return days.map { day ->
            if (day.date.isBefore(trimpStart) || day.sessions.isEmpty()) return@map day
            val rest = metrics[day.date]?.restingHr?.toDouble() ?: medianRest ?: return@map day
            val loads = day.sessions.map { s ->
                val from = s.startedAt / 1000
                val to = s.endedAt / 1000
                Trimp.of(heartRate.samples(from, to), from, to, rest, maxHr, heartRate.female)
            }
            if (loads.all { it == null }) day else day.copy(trimp = loads.filterNotNull().sum())
        }
    }
}
