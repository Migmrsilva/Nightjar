package fitness.gym.logic

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * Where the week and the training block stand (spec: blocks of 5 to 6 weeks, the last week lighter), and
 * which routine is next. Pure Kotlin, unit tested.
 */
object ProgramSchedule {
    const val DEFAULT_BLOCK_WEEKS = 6

    /** Weeks start on Monday. */
    fun weekStart(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** Week of the block, 1 to [blockWeeks], counting from the week [start] falls in. */
    fun blockWeek(start: LocalDate, today: LocalDate, blockWeeks: Int = DEFAULT_BLOCK_WEEKS): Int {
        val weeks = ChronoUnit.WEEKS.between(weekStart(start), weekStart(today)).toInt()
        return Math.floorMod(weeks, blockWeeks) + 1
    }

    /**
     * A lighter week: the last week of each block, or a week the user took after a run of red recovery
     * days ([lighterUntil] is the last day of it).
     */
    fun isLighterWeek(start: LocalDate, today: LocalDate, blockWeeks: Int = DEFAULT_BLOCK_WEEKS, lighterUntil: LocalDate? = null): Boolean =
        blockWeek(start, today, blockWeeks) == blockWeeks || (lighterUntil != null && !today.isAfter(lighterUntil))

    data class Next(val routineId: Long, val optional: Boolean)

    /**
     * The next routine this week: the first core routine not done yet, in order; once all are done, the
     * first optional one not done; null when the week's program is complete. [doneThisWeek]: routine ids
     * of workouts finished since Monday.
     */
    fun next(core: List<Long>, optional: List<Long>, doneThisWeek: Collection<Long>): Next? {
        core.firstOrNull { it !in doneThisWeek }?.let { return Next(it, optional = false) }
        optional.firstOrNull { it !in doneThisWeek }?.let { return Next(it, optional = true) }
        return null
    }
}
