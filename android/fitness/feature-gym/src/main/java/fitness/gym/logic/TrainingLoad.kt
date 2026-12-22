package fitness.gym.logic

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Acute against chronic training load (spec, "Training load"; D-051): exponentially weighted averages of the
 * daily session RPE load over 7 and 28 days (Williams et al.), and their ratio. Lives in the gym module, not the
 * insights, because the workout banner shows the ratio and the gym module cannot see the insights module.
 */
object TrainingLoad {
    const val ACUTE_DAYS = 7
    const val CHRONIC_DAYS = 28

    /** Above this the banner says the week runs well above the usual. */
    const val HIGH_RATIO = 1.3

    /** Below this the week runs well under the usual. */
    const val LOW_RATIO = 0.8

    /** One day's load with its two averages; [ratio] is null until [CHRONIC_DAYS] of history exist. */
    data class Point(val date: LocalDate, val load: Double, val acute: Double, val chronic: Double, val settled: Boolean) {
        val ratio: Double? get() = if (settled && chronic > 0.0) acute / chronic else null
    }

    /**
     * One [Point] per calendar day from the first day with load to [to], rest days counting as 0. The averages
     * start at 0, so the ratio waits [CHRONIC_DAYS] days for the chronic average to fill.
     */
    fun series(days: List<TrainingDay>, to: LocalDate, load: (TrainingDay) -> Double = { it.sessionLoad }): List<Point> {
        val byDate = days.filter { !it.date.isAfter(to) }.associateBy { it.date }
        val start = byDate.values.filter { load(it) > 0.0 }.minOfOrNull { it.date } ?: return emptyList()
        val acuteWeight = 2.0 / (ACUTE_DAYS + 1)
        val chronicWeight = 2.0 / (CHRONIC_DAYS + 1)
        var acute = 0.0
        var chronic = 0.0
        val points = ArrayList<Point>()
        var day = start
        while (!day.isAfter(to)) {
            val value = byDate[day]?.let(load) ?: 0.0
            acute = value * acuteWeight + (1 - acuteWeight) * acute
            chronic = value * chronicWeight + (1 - chronicWeight) * chronic
            val settled = ChronoUnit.DAYS.between(start, day) >= CHRONIC_DAYS - 1
            points += Point(day, value, acute, chronic, settled)
            day = day.plusDays(1)
        }
        return points
    }

    /** The acute to chronic ratio on [today]; null before [CHRONIC_DAYS] of history or without load. */
    fun ratio(days: List<TrainingDay>, today: LocalDate): Double? = series(days, today).lastOrNull()?.takeIf { it.date == today }?.ratio
}
