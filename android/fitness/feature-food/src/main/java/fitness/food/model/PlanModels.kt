package fitness.food.model

import fitness.food.logic.Macros
import fitness.food.logic.MealPlan
import fitness.food.logic.MealSlot
import fitness.food.logic.PlanState
import fitness.food.logic.Portion
import fitness.food.logic.total
import java.time.LocalDate

/** Something planned for a meal slot, with the values it was planned with (D-059). */
data class PlanItem(
    val id: Long,
    val day: LocalDate,
    val slot: MealSlot,
    val foodId: Long,
    val name: String,
    val brand: String?,
    val portion: Portion,
    val per100: Macros,
    val isLiquid: Boolean,
    val batchId: Long?,
    val state: PlanState,
) {
    /** Worked out as a log entry's is, so a planned day and the same items logged add up to the same totals. */
    val macros: Macros get() = Macros.forAmount(per100, portion.grams)
}

/** A day's plan, grouped by meal slot. */
data class PlanDay(val day: LocalDate, val items: List<PlanItem>) {
    /** Everything planned that was not skipped, eaten or not. */
    val total: Macros get() = items.filter { it.state != PlanState.SKIPPED }.map { it.macros }.total()

    fun slot(slot: MealSlot): List<PlanItem> = items.filter { it.slot == slot }

    fun slotTotal(slot: MealSlot): Macros = slot(slot).filter { it.state != PlanState.SKIPPED }.map { it.macros }.total()

    /** Items still waiting to be eaten or skipped. */
    val open: List<PlanItem> get() = items.filter { it.state == PlanState.PLANNED }

    /** A plan where every item is logged or skipped: the Meals screen then offers the day's tick. */
    val allHandled: Boolean get() = items.isNotEmpty() && open.isEmpty()
}

/** A recipe cooked as a batch, with how much of it has a slot. */
data class Batch(
    val id: Long,
    val recipeId: Long,
    val name: String,
    val day: LocalDate,
    val portions: Int,
    val portionGrams: Double,
    val per100: Macros,
    val isLiquid: Boolean,
    val usedGrams: Double,
) {
    /** Portions without a slot: frozen, to plan in a later week. */
    val portionsLeft: Double get() = MealPlan.portionsLeft(portions, portionGrams, usedGrams)

    val portionMacros: Macros get() = Macros.forAmount(per100, portionGrams)
}
