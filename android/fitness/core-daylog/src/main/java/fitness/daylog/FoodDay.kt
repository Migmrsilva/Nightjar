package fitness.daylog

import java.time.LocalDate

/**
 * One day of food as the daily log reads it (spec, DayLog "Food" row): calories, protein, carbs and fat, and
 * when the last food was eaten. A day with nothing logged has no [FoodDay] at all, so "not logged" is never
 * read as "ate nothing".
 */
data class FoodDay(
    val date: LocalDate,
    val kcal: Double,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    /** How many entries were logged. */
    val entries: Int,
    /**
     * Clock time of the last food eaten, in minutes after this day's midnight (19:30 is 1170); over 1440 when a
     * late snack after midnight was logged on this day.
     */
    val lastMealMinutes: Int?,
    /** True when any entry is an estimate rather than weighed food (spec, restaurant mode). */
    val hasEstimate: Boolean = false,
    /**
     * The user ticked the day as complete on the Meals tab: everything eaten that day is logged. Only complete
     * days count in the food insights (D-049).
     */
    val complete: Boolean = false,
)
