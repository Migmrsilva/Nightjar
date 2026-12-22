package fitness.food.model

import fitness.food.data.FoodSource
import fitness.food.logic.ActivityLevel
import fitness.food.logic.BodyStats
import fitness.food.logic.FoodTargets
import fitness.food.logic.Macros
import fitness.food.logic.MealSlot
import fitness.food.logic.Portion
import fitness.food.logic.total
import java.time.LocalDate

/** A household unit with its gram weight. */
data class FoodUnit(val id: Long, val name: String, val grams: Double)

data class Food(
    val id: Long,
    val source: FoodSource,
    val sourceId: String?,
    val name: String,
    val brand: String?,
    val barcode: String?,
    val per100: Macros,
    val isLiquid: Boolean,
    val excluded: Boolean,
    val hidden: Boolean,
    val cookedWeightG: Double?,
    val portions: Int?,
    val units: List<FoodUnit>,
) {
    /** Imported values (NEVO, USDA, Open Food Facts) are used unchanged, so the app never offers to edit them. */
    val valuesEditable: Boolean get() = source == FoodSource.CUSTOM
}

/** Something eaten, with the values it was logged with. */
data class LogEntry(
    val id: Long,
    val day: LocalDate,
    val slot: MealSlot,
    val foodId: Long?,
    val name: String,
    val brand: String?,
    val portion: Portion,
    val per100: Macros,
    val isLiquid: Boolean,
    val isEstimate: Boolean,
    val eatenAt: Long,
) {
    val macros: Macros get() = Macros.forAmount(per100, portion.grams)
}

/** A day's log, grouped by meal slot. */
data class FoodDayLog(val day: LocalDate, val entries: List<LogEntry>) {
    val total: Macros get() = entries.map { it.macros }.total()

    fun slot(slot: MealSlot): List<LogEntry> = entries.filter { it.slot == slot }

    fun slotTotal(slot: MealSlot): Macros = slot(slot).map { it.macros }.total()
}

data class SavedMealItem(
    val id: Long,
    val foodId: Long,
    val name: String,
    val brand: String?,
    val portion: Portion,
    val per100: Macros,
    val isLiquid: Boolean,
    val excluded: Boolean,
) {
    val macros: Macros get() = Macros.forAmount(per100, portion.grams)
}

data class SavedMeal(val id: Long, val name: String, val items: List<SavedMealItem>) {
    val total: Macros get() = items.map { it.macros }.total()
}

/** A food offered at the top of the add screen, with the amount the user had last time. */
data class RecentFood(val food: Food, val uses: Int, val lastPortion: Portion?)

/**
 * The targets and what they were worked out from. [targets] is null until the user has set them (the Meals
 * screen asks first); the body stats are kept so the screen can show how the suggestion was reached.
 */
data class FoodSettings(
    val targets: FoodTargets? = null,
    val stats: BodyStats? = null,
    val activity: ActivityLevel? = null,
    val proteinPerKg: Double? = null,
    val kcalAdjust: Int = 0,
)
