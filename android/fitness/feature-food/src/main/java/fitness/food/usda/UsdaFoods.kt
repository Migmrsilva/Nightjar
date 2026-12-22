package fitness.food.usda

import fitness.food.logic.Macros

/** A portion USDA weighed for a food: one of [name] weighs [grams] ("cup" 158 g, "large" 50 g). */
data class UsdaPortion(val name: String, val grams: Double)

/** One food from the bundled everyday-food list (docs/DECISIONS.md, D-036). Values per 100 g. */
data class UsdaFood(
    val fdcId: String,
    val name: String,
    val categoryId: Int,
    val per100: Macros,
    val isLiquid: Boolean,
    val portions: List<UsdaPortion>,
)

/**
 * Reads the everyday-food list built by `tools/make_usda_foods.py` from USDA FoodData Central SR Legacy
 * (public domain). Pure Kotlin; the app reads the text from its assets.
 */
object UsdaFoods {
    const val ASSET = "usda/everyday_foods.tsv"

    /** Names the bundled snapshot. A new value makes the app import the list again (D-036). */
    const val VERSION = "sr-legacy-2018-04@1"

    private const val COLUMNS = 9

    /** Every well-formed line; a malformed one is skipped rather than failing the whole list. */
    fun parse(text: String): List<UsdaFood> = text.lineSequence()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .mapNotNull(::parseLine)
        .toList()

    private fun parseLine(line: String): UsdaFood? {
        val c = line.split('\t')
        if (c.size != COLUMNS) return null
        val kcal = c[3].toDoubleOrNull() ?: return null
        val protein = c[4].toDoubleOrNull() ?: return null
        val carbs = c[5].toDoubleOrNull() ?: return null
        val fat = c[6].toDoubleOrNull() ?: return null
        val portions = c[8].split(';').mapNotNull { pair ->
            val name = pair.substringBeforeLast('=', "").trim()
            val grams = pair.substringAfterLast('=', "").toDoubleOrNull()
            if (name.isEmpty() || grams == null || grams <= 0) null else UsdaPortion(name, grams)
        }
        return UsdaFood(
            fdcId = c[0].takeIf { it.isNotBlank() } ?: return null,
            name = c[1].trim().takeIf { it.isNotEmpty() } ?: return null,
            categoryId = c[2].toIntOrNull() ?: return null,
            per100 = Macros(kcal, protein, carbs, fat),
            isLiquid = c[7] == "1",
            portions = portions,
        )
    }
}

/** USDA FoodData Central food category ids, as used by the hand-portion rules. */
object UsdaCategory {
    const val DAIRY_AND_EGG = 1
    const val FATS_AND_OILS = 4
    const val POULTRY = 5
    const val SOUPS_AND_SAUCES = 6
    const val SAUSAGES_AND_LUNCHEON_MEATS = 7
    const val BREAKFAST_CEREALS = 8
    const val FRUITS = 9
    const val PORK = 10
    const val VEGETABLES = 11
    const val NUTS_AND_SEEDS = 12
    const val BEEF = 13
    const val BEVERAGES = 14
    const val FISH_AND_SHELLFISH = 15
    const val LEGUMES = 16
    const val LAMB_VEAL_GAME = 17
    const val BAKED = 18
    const val SWEETS = 19
    const val GRAINS_AND_PASTA = 20
    const val FAST_FOODS = 21
    const val MEALS_AND_SIDES = 22
    const val SNACKS = 23
    const val RESTAURANT = 25
}
