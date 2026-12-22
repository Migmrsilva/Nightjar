package fitness.food.logic

/** One ingredient of a recipe: a food's values per 100 g and how many grams go in. */
data class Ingredient(val per100: Macros, val grams: Double)

/**
 * Custom recipes (spec: "ingredients x grams, with per-portion values calculated"). Pure Kotlin.
 *
 * Cooking changes weight (rice takes up water, meat loses it), so the finished weight can be entered: the
 * recipe's values per 100 g are then per 100 g of the cooked dish, and logging 250 g of it is right.
 */
object Recipes {
    /** Everything in the pot. */
    fun total(ingredients: List<Ingredient>): Macros = ingredients.map { Macros.forAmount(it.per100, it.grams) }.total()

    /** The raw weight: the finished weight when none is entered. */
    fun rawWeight(ingredients: List<Ingredient>): Double = ingredients.sumOf { it.grams }

    /** Values per 100 g of the finished dish, or null for a recipe that weighs nothing. */
    fun per100(ingredients: List<Ingredient>, cookedWeightG: Double? = null): Macros? {
        val weight = cookedWeightG?.takeIf { it > 0 } ?: rawWeight(ingredients)
        if (weight <= 0) return null
        return total(ingredients) * (100.0 / weight)
    }

    /** Grams in one of [portions] equal portions of the finished dish. */
    fun portionGrams(ingredients: List<Ingredient>, portions: Int, cookedWeightG: Double? = null): Double? {
        if (portions <= 0) return null
        val weight = cookedWeightG?.takeIf { it > 0 } ?: rawWeight(ingredients)
        return if (weight > 0) weight / portions else null
    }
}
