package fitness.insights.engine

import fitness.daylog.DailyMetrics
import fitness.daylog.FoodDay
import fitness.daylog.JournalAnswer
import fitness.gym.library.Muscle
import fitness.gym.logic.BodyDay
import fitness.gym.logic.TrainingDay
import java.time.LocalDate

/** Builders for engine tests. Day 0 is [TODAY]; negative offsets are days before it. */
internal object TestDays {
    val TODAY: LocalDate = LocalDate.of(2026, 12, 6)

    fun day(offset: Int): LocalDate = TODAY.plusDays(offset.toLong())

    fun metrics(
        offset: Int,
        recovery: Double? = null,
        hrv: Double? = null,
        rhr: Int? = null,
        sleepHours: Double? = null,
        resp: Double? = null,
        strain: Double? = null,
        efficiency: Double? = null,
    ) = DailyMetrics(
        date = day(offset),
        recovery = recovery,
        hrvRmssdMs = hrv,
        restingHr = rhr,
        sleepDurationMin = sleepHours?.times(60),
        respRateBpm = resp,
        strain = strain,
        sleepEfficiencyPct = efficiency,
    )

    /** A day's food totals; [entries] 0 is a day opened with nothing logged. Ticked complete unless [complete] is false. */
    fun food(
        offset: Int,
        kcal: Double = 2400.0,
        protein: Double = 150.0,
        lastMeal: Int? = 19 * 60,
        entries: Int = 5,
        complete: Boolean = true,
    ) = FoodDay(day(offset), kcal, protein, 250.0, 80.0, entries, lastMeal, complete = complete)

    fun training(
        offset: Int,
        sets: Int = 15,
        volume: Double = 5000.0,
        rir: Double? = 2.0,
        intervalMinutes: Double = 0.0,
        muscles: Map<Muscle, Int> = emptyMap(),
        e1rm: Map<String, Double> = emptyMap(),
        sessions: List<fitness.gym.logic.TrainingSession> = emptyList(),
    ) = TrainingDay(day(offset), sets, volume, rir, intervalMinutes, muscles, e1rm, sessions, hardSets = sets, hardSetsByMuscle = muscles)

    /** Logs for every day from [fromOffset] to today, strap figures from [strap], training from [train]. */
    fun logs(
        fromOffset: Int,
        strap: (Int) -> DailyMetrics? = { null },
        train: (Int) -> TrainingDay? = { null },
        eat: (Int) -> FoodDay? = { null },
        weigh: (Int) -> Double? = { null },
        journal: List<JournalAnswer> = emptyList(),
    ): List<DayLog> {
        val metrics = (fromOffset..0).mapNotNull { strap(it) }.associateBy { it.date }
        val training = (fromOffset..0).mapNotNull { train(it) }
        val food = (fromOffset..0).mapNotNull { eat(it) }
        val body = (fromOffset..0).mapNotNull { o -> weigh(o)?.let { BodyDay(day(o), it, null) } }
        return DayLogs.build(day(fromOffset), TODAY, metrics, training, food, body, journal)
    }

    /** A yes to [key] about the day at [offset], filed as the strap app files it: under the next morning. */
    fun said(offset: Int, key: String, amount: Double? = null) =
        JournalAnswer(day(offset + 1), key, key, yes = true, amount = amount)
}
