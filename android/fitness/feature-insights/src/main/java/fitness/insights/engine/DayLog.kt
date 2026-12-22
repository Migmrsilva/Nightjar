package fitness.insights.engine

import fitness.daylog.DailyMetrics
import fitness.daylog.FoodDay
import fitness.daylog.JournalAnswer
import fitness.gym.logic.BodyDay
import fitness.gym.logic.TrainingDay
import java.time.LocalDate

/**
 * One day of everything the insights read (spec, "DayLog"): the strap's metrics for the night ending that
 * morning and the day, the gym's training that day, what was eaten that day, the body weight with its
 * 7-day average (D-043), the journal answers about that day and that day's mood check-in (D-048).
 *
 * Built in memory from the stores each time insights run, not stored (docs/DECISIONS.md, D-028): a stored copy
 * would be a second readout of facts the strap app, the gym database and the food database already hold.
 */
data class DayLog(
    val date: LocalDate,
    val strap: DailyMetrics?,
    val training: TrainingDay?,
    /** The day's food totals; null, or no entries, when nothing was logged (D-035). */
    val food: FoodDay? = null,
    /** That day's weigh-in and 7-day average; null, or both null, without weigh-ins that week (D-043). */
    val body: BodyDay? = null,
    /**
     * The journal answers about this day, by behaviour key (D-048). The strap app files them under the next
     * morning, the wake day they bear on; [DayLogs.build] moves them back to the day they describe, so they line
     * up with that day's food and training and a lag of one day means the next morning.
     */
    val journal: Map<String, JournalAnswer> = emptyMap(),
    /** The day's "How you feel today" check-in, 1 to 5; null when none was given (D-048). */
    val mood: Double? = null,
) {
    /** Working sets plus hard intervals: a day the user trained. */
    val trained: Boolean get() = training != null && (training.workingSets > 0 || training.intervalHardMinutes > 0)

    /** Lifting volume that day, 0 on a rest day. */
    val volumeKg: Double get() = training?.volumeKg ?: 0.0

    /** Food was logged that day. A day without entries is unknown, never a day of eating nothing. */
    val foodLogged: Boolean get() = food != null && food.entries > 0

    /** Food was logged that day and the day ticked complete: the only food days the insights count (D-049). */
    val foodComplete: Boolean get() = foodLogged && food!!.complete
}

object DayLogs {
    /**
     * One [DayLog] per calendar day from [from] to [to], both included, oldest first, days without data too.
     * [journal] is as the strap app files it, by wake day; each answer lands on the day before (D-048).
     */
    fun build(
        from: LocalDate,
        to: LocalDate,
        metrics: Map<LocalDate, DailyMetrics>,
        training: List<TrainingDay>,
        food: List<FoodDay> = emptyList(),
        body: List<BodyDay> = emptyList(),
        journal: List<JournalAnswer> = emptyList(),
        mood: Map<LocalDate, Double> = emptyMap(),
    ): List<DayLog> {
        if (to.isBefore(from)) return emptyList()
        val byDate = training.associateBy { it.date }
        val foodByDate = food.associateBy { it.date }
        val bodyByDate = body.associateBy { it.date }
        val journalByDate = journal.groupBy { behaviourDay(it) }.mapValues { (_, answers) -> answers.associateBy { it.key } }
        val days = ArrayList<DayLog>()
        var day = from
        while (!day.isAfter(to)) {
            days += DayLog(
                day, metrics[day], byDate[day], foodByDate[day], bodyByDate[day],
                journalByDate[day].orEmpty(), mood[day]?.takeIf { it in 1.0..5.0 },
            )
            day = day.plusDays(1)
        }
        return days
    }

    /** The day a journal answer describes: the day before the wake day the strap app files it under (D-048). */
    fun behaviourDay(answer: JournalAnswer): LocalDate = answer.day.minusDays(1)
}
