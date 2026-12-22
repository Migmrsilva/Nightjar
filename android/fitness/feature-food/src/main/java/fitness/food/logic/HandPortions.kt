package fitness.food.logic

import fitness.food.usda.UsdaCategory
import fitness.food.usda.UsdaPortion

/** A portion sized by the hand, with the grams it stands for in this food. */
data class HandUnit(val name: String, val grams: Double)

/**
 * Portions that need no scale (docs/DECISIONS.md, D-036), the sizes common portion guides use:
 * - **palm**: cooked meat or fish the size of a palm, USDA's standard 3 oz serving, 85 g;
 * - **fist**: about 1 cup, so this food's own USDA cup weight;
 * - **cupped hand**: about half a cup;
 * - **thumb**: about 1 tablespoon of a fat, a spread (nut butter, hummus) or a sauce, this food's own USDA
 *   tablespoon weight, or a sixteenth of its cup;
 * - **small handful**: nuts, seeds, peanuts, trail mix and dried fruit, USDA's standard 1 oz serving, 28 g.
 *
 * Each is offered only where it describes how the food is eaten: a fist of cooked rice or soup, never a fist
 * of dry oats, a rice mix from the box, peanut butter, pesto or oil. Pure Kotlin.
 */
object HandPortions {
    const val PALM = "palm"
    const val FIST = "fist"
    const val CUPPED_HAND = "cupped hand"
    const val THUMB = "thumb"
    const val SMALL_HANDFUL = "small handful"

    val NAMES: Set<String> = setOf(PALM, FIST, CUPPED_HAND, THUMB, SMALL_HANDFUL)

    /** USDA's standard serving of cooked meat or fish, 3 oz. */
    const val PALM_GRAMS = 85.0

    /** USDA's standard serving of nuts, 1 oz. */
    const val SMALL_HANDFUL_GRAMS = 28.0

    private val MEAT = setOf(
        UsdaCategory.POULTRY, UsdaCategory.PORK, UsdaCategory.BEEF, UsdaCategory.LAMB_VEAL_GAME,
        UsdaCategory.FISH_AND_SHELLFISH, UsdaCategory.SAUSAGES_AND_LUNCHEON_MEATS,
    )

    /** Eaten by the cupful as they come: vegetables, fruit, dishes, snacks. */
    private val BY_THE_CUP = setOf(
        UsdaCategory.VEGETABLES, UsdaCategory.FRUITS, UsdaCategory.MEALS_AND_SIDES, UsdaCategory.SNACKS,
    )

    /** In soups and sauces, only soup and broth are eaten by the cupful; sauce, gravy and dip by the spoon. */
    private val SOUP = Regex("\\b(soup|broth)\\b", RegexOption.IGNORE_CASE)

    /**
     * Grains and beans are eaten cooked, and USDA often names the dry kernel plainly ("Oats", "Rye grain"):
     * these get a fist only when the name says how they were made ready to eat.
     */
    private val COOKED_WHEN_EATEN = setOf(UsdaCategory.GRAINS_AND_PASTA, UsdaCategory.LEGUMES)
    private val READY_TO_EAT = Regex("\\b(cooked|boiled|steamed|stewed|canned|prepared)\\b", RegexOption.IGNORE_CASE)

    /** The box, not the bowl: a mix, a powder or a dehydrated form, unless the name says it was made up. */
    private val DRY_FORM = Regex(
        "\\b(dry mix|dry form|dehydrated|flour|powder)\\b|\\bmix\\b.*\\bunprepared\\b", RegexOption.IGNORE_CASE,
    )

    /** Condensed soup and juice concentrate come canned but are not eaten as they come. */
    private val CONCENTRATED = Regex("\\b(condensed|concentrate|undiluted)\\b", RegexOption.IGNORE_CASE)
    private val MADE_UP = Regex("\\bprepared\\b", RegexOption.IGNORE_CASE)

    /** Breakfast cereal is eaten as it comes, except the dry oats and grits that are cooked first. */
    private val RAW_OR_DRY = Regex("\\b(raw|dry|uncooked|flour|meal)\\b", RegexOption.IGNORE_CASE)

    /** Dairy by the cupful: yogurt and cottage cheese, not shredded cheese. */
    private val DAIRY_BY_THE_CUP = Regex("\\b(yogurt|cottage)\\b", RegexOption.IGNORE_CASE)

    /** Spread like butter: a thumb, never a fist. */
    private val SPREAD = Regex("\\b(butter|hummus)\\b", RegexOption.IGNORE_CASE)

    /** Legumes eaten like nuts. */
    private val NUT_LIKE = Regex("^(peanuts\\b|soybeans, mature seeds, roasted)", RegexOption.IGNORE_CASE)

    /** Snacks and fruit eaten by the handful: trail mix, raisins, dried fruit (not stewed). */
    private val HANDFUL_CATEGORIES = setOf(UsdaCategory.SNACKS, UsdaCategory.FRUITS)
    private val BY_THE_HANDFUL = Regex("\\b(trail mix|dried|raisins|dates)\\b", RegexOption.IGNORE_CASE)

    private const val TABLESPOONS_PER_CUP = 16.0

    private val CUP = Regex("^cups?\\b", RegexOption.IGNORE_CASE)
    private val TABLESPOON = Regex("^tbsp\\b", RegexOption.IGNORE_CASE)

    /** USDA also writes a measure inside a serving: "serving 1/2 cup", "serving (2 tbsp)". */
    private val SERVING_OF = Regex(
        "^serving \\(?(\\d+/\\d+|\\d*\\.\\d+|\\d+) (cups?|tbsp)\\)?$", RegexOption.IGNORE_CASE,
    )

    /** Grams in one whole [measure] ("cup" or "tbsp") of this food, from its USDA portions; null if none says. */
    internal fun gramsPer(measure: String, portions: List<UsdaPortion>): Double? {
        val direct = if (measure == "cup") CUP else TABLESPOON
        portions.firstOrNull { direct.containsMatchIn(it.name) }?.let { return it.grams }
        for (portion in portions) {
            val match = SERVING_OF.matchEntire(portion.name.trim()) ?: continue
            if (!match.groupValues[2].lowercase().startsWith(measure)) continue
            val amount = amountOf(match.groupValues[1]) ?: continue
            if (amount > 0) return portion.grams / amount
        }
        return null
    }

    private fun amountOf(text: String): Double? =
        if ('/' in text) {
            val (top, bottom) = text.split('/')
            val b = bottom.toDoubleOrNull()
            if (b == null || b == 0.0) null else top.toDoubleOrNull()?.div(b)
        } else {
            text.toDoubleOrNull()
        }

    fun forFood(categoryId: Int, name: String, isLiquid: Boolean, portions: List<UsdaPortion>): List<HandUnit> {
        if (isLiquid) return emptyList()
        val units = ArrayList<HandUnit>()
        if (categoryId in MEAT) units += HandUnit(PALM, PALM_GRAMS)

        val ready = READY_TO_EAT.containsMatchIn(name)
        val sauce = categoryId == UsdaCategory.SOUPS_AND_SAUCES && !SOUP.containsMatchIn(name)
        val spread = SPREAD.containsMatchIn(name) || sauce
        val handful = categoryId == UsdaCategory.NUTS_AND_SEEDS ||
            (categoryId == UsdaCategory.LEGUMES && NUT_LIKE.containsMatchIn(name)) ||
            (categoryId in HANDFUL_CATEGORIES && BY_THE_HANDFUL.containsMatchIn(name) && !ready)
        val boxed = (DRY_FORM.containsMatchIn(name) && !ready) ||
            (CONCENTRATED.containsMatchIn(name) && !MADE_UP.containsMatchIn(name))
        val byTheCup = !spread && !handful && !boxed && when (categoryId) {
            in COOKED_WHEN_EATEN -> ready
            UsdaCategory.BREAKFAST_CEREALS -> !RAW_OR_DRY.containsMatchIn(name)
            UsdaCategory.SOUPS_AND_SAUCES -> true
            in BY_THE_CUP -> true
            UsdaCategory.DAIRY_AND_EGG -> DAIRY_BY_THE_CUP.containsMatchIn(name)
            else -> false
        }
        val cup = gramsPer("cup", portions)
        if (byTheCup && cup != null) {
            units += HandUnit(FIST, cup)
            units += HandUnit(CUPPED_HAND, cup / 2)
        }

        val tablespoon = gramsPer("tbsp", portions) ?: cup?.let { it / TABLESPOONS_PER_CUP }
        if ((categoryId == UsdaCategory.FATS_AND_OILS || spread) && tablespoon != null) {
            units += HandUnit(THUMB, tablespoon)
        }
        if (handful && !spread) units += HandUnit(SMALL_HANDFUL, SMALL_HANDFUL_GRAMS)
        return units
    }

    private val MEDIUM = Regex("\\bmedium\\b", RegexOption.IGNORE_CASE)
    private val LARGE = Regex("\\blarge\\b", RegexOption.IGNORE_CASE)
    private val SERVING = setOf("serving", "portion")

    /**
     * The unit a food's amount starts at when it has never been logged: a palm of meat, a medium piece of
     * whole fruit or vegetable, a fist of rice, a thumb of butter or a handful of nuts, a serving, a large
     * piece; null means 100 g.
     */
    fun defaultUnit(unitNames: List<String>): String? =
        unitNames.firstOrNull { it == PALM }
            ?: unitNames.firstOrNull { MEDIUM.containsMatchIn(it) }
            ?: unitNames.firstOrNull { it == FIST }
            ?: unitNames.firstOrNull { it == THUMB || it == SMALL_HANDFUL }
            ?: unitNames.firstOrNull { it.lowercase() in SERVING }
            ?: unitNames.firstOrNull { LARGE.containsMatchIn(it) }
}
