package fitness.food.logic

/** [grams] of a food the plan needs: a planned food, a recipe, or a whole batch. */
data class ShopNeed(val foodId: Long, val grams: Double)

/**
 * What a recipe is made of: its ingredients as saved and what the finished dish weighs (the cooked weight, or the
 * raw weight when none was entered), so an amount of the dish can be turned back into its ingredients.
 */
data class RecipeParts(val weightG: Double, val ingredients: List<ShopNeed>)

/** A food's name and household units, for its line. */
data class ShopFood(val name: String, val isLiquid: Boolean, val units: List<Pair<String, Double>>)

/**
 * One line of the shopping list: a food, in grams (ml for a liquid), and in a household unit where it has one.
 * [tickedGrams] is the amount it was ticked off at, null when not ticked.
 */
data class ShopLine(
    val foodId: Long,
    val name: String,
    val grams: Double,
    val isLiquid: Boolean,
    val unitName: String?,
    val unitGrams: Double?,
    val tickedGrams: Double?,
) {
    /** Ticked, and the plan has not grown past what was ticked. */
    val ticked: Boolean get() = tickedGrams != null && tickedGrams >= grams - ShoppingList.EPS

    /** What is still to buy after a tick for less than the plan now needs; null when not ticked or covered. */
    val stillToBuy: Double? get() = tickedGrams?.let { grams - it }?.takeIf { it > ShoppingList.EPS }

    val unitCount: Double? get() = unitGrams?.takeIf { it > 0 }?.let { grams / it }
}

/**
 * The shopping list (spec, Phase 9): every ingredient of the days picked, added up per food. Recipes count
 * through their ingredients, scaled to the amount planned; foods and saved-meal items count as they are. Pure
 * Kotlin.
 */
object ShoppingList {
    /** Recipes inside recipes are followed this deep; a loop stops here and counts the recipe itself. */
    const val MAX_DEPTH = 6

    internal const val EPS = 1e-6

    /** Grams of each food: [needs] with every recipe in [recipes] replaced by its ingredients. */
    fun totals(needs: List<ShopNeed>, recipes: Map<Long, RecipeParts>): Map<Long, Double> {
        val out = LinkedHashMap<Long, Double>()
        fun add(foodId: Long, grams: Double, depth: Int) {
            if (grams <= 0) return
            val parts = recipes[foodId]
            if (parts == null || parts.weightG <= 0 || parts.ingredients.isEmpty() || depth >= MAX_DEPTH) {
                out[foodId] = (out[foodId] ?: 0.0) + grams
                return
            }
            val scale = grams / parts.weightG
            parts.ingredients.forEach { add(it.foodId, it.grams * scale, depth + 1) }
        }
        needs.forEach { add(it.foodId, it.grams, 0) }
        return out
    }

    /**
     * The lines, sorted by name, with lines still to buy first. A food's unit is the one it was planned in
     * ([plannedUnits]), else its first unit that is not a hand portion or a recipe portion, else none.
     */
    fun lines(
        totals: Map<Long, Double>,
        foods: Map<Long, ShopFood>,
        plannedUnits: Map<Long, String> = emptyMap(),
        ticks: Map<Long, Double> = emptyMap(),
    ): List<ShopLine> = totals.mapNotNull { (id, grams) ->
        val food = foods[id] ?: return@mapNotNull null
        val unit = unitFor(food, plannedUnits[id])
        ShopLine(id, food.name, grams, food.isLiquid, unit?.first, unit?.second, ticks[id])
    }.sortedWith(compareBy<ShopLine> { it.ticked }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.foodId })

    private fun unitFor(food: ShopFood, planned: String?): Pair<String, Double>? {
        val usable = food.units.filter { it.second > 0 }
        return usable.firstOrNull { it.first == planned }
            ?: usable.firstOrNull { it.first !in HandPortions.NAMES && it.first != RECIPE_PORTION }
    }

    /** The unit name a recipe's portion is stored under (FoodRepository.PORTION_UNIT). */
    private const val RECIPE_PORTION = "portion"
}
