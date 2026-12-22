package fitness.food.off

import fitness.food.logic.Macros

/**
 * An Open Food Facts product as the app keeps it: values per 100 g (or 100 ml), and the serving size when the
 * pack gives one. Open Food Facts data is under the Open Database License, so the app shows attribution
 * wherever these values appear (spec).
 */
data class OffProduct(
    /** The code as Open Food Facts returned it. */
    val code: String,
    val name: String,
    val brand: String?,
    val per100: Macros,
    val isLiquid: Boolean,
    /** Grams (or ml) in one serving, when the product says. */
    val servingGrams: Double?,
    /** The pack's own words for a serving ("1 bar (45 g)"), when given. */
    val servingLabel: String?,
)
