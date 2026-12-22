package fitness.food.logic

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Where a planned item stands. [key] is the stored value. */
enum class PlanState(val key: String) {
    PLANNED("planned"),
    EATEN("eaten"),
    SKIPPED("skipped");

    companion object {
        fun fromKey(key: String?): PlanState = entries.firstOrNull { it.key == key } ?: PLANNED
    }
}

/**
 * Meal planning's rules (spec, Phase 9; D-059). Weeks run Monday to Sunday. The current week and the next
 * [WEEKS_AHEAD] can be planned; earlier weeks are read-only. Pure Kotlin.
 */
object MealPlan {
    const val WEEKS_AHEAD = 4

    fun weekStart(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** Monday to Sunday of the week starting [start]. */
    fun week(start: LocalDate): List<LocalDate> = (0L..6L).map { start.plusDays(it) }

    /** The Sunday of the last week that can be planned. */
    fun lastPlannable(today: LocalDate): LocalDate = weekStart(today).plusWeeks(WEEKS_AHEAD + 1L).minusDays(1)

    /** True for a day of the current week or the next [WEEKS_AHEAD]. */
    fun canPlan(day: LocalDate, today: LocalDate): Boolean = day >= weekStart(today) && day <= lastPlannable(today)

    /**
     * Days a copy can go to: plannable and not before today, as a plan for a day already gone would only show
     * up as uneaten.
     */
    fun canCopyTo(day: LocalDate, today: LocalDate): Boolean = day >= today && canPlan(day, today)

    /** The latest week the week view goes to. Earlier weeks can all be looked at. */
    fun lastWeekStart(today: LocalDate): LocalDate = weekStart(today).plusWeeks(WEEKS_AHEAD.toLong())

    /** The state shown: an item marked eaten whose log entry was deleted since is planned again. */
    fun shownState(stored: PlanState, logged: Boolean): PlanState =
        if (stored == PlanState.EATEN && !logged) PlanState.PLANNED else stored

    /**
     * Portions of a batch not given a slot: what stays on it, frozen. [usedGrams] is what its planned and eaten
     * items weigh; never below zero, so an item changed to a bigger amount cannot make the count negative.
     */
    fun portionsLeft(portions: Int, portionGrams: Double, usedGrams: Double): Double {
        if (portionGrams <= 0) return 0.0
        return (portions - usedGrams / portionGrams).coerceAtLeast(0.0).let { if (it < PORTION_EPS) 0.0 else it }
    }

    private const val PORTION_EPS = 1e-6
}
