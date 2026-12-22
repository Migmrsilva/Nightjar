package fitness.food.logic

/**
 * Energy and the three macronutrients. Used both per 100 g (or 100 ml) of a food and for an eaten amount.
 * Pure Kotlin; values are kept unrounded and only rounded for display, so totals add up exactly.
 */
data class Macros(
    val kcal: Double,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
) {
    operator fun plus(other: Macros) = Macros(kcal + other.kcal, proteinG + other.proteinG, carbsG + other.carbsG, fatG + other.fatG)

    operator fun times(factor: Double) = Macros(kcal * factor, proteinG * factor, carbsG * factor, fatG * factor)

    /** Protein grams per 100 kcal: how protein-dense a food or meal is. Null for something without energy. */
    val proteinPer100Kcal: Double? get() = if (kcal > 0) proteinG * 100 / kcal else null

    companion object {
        val ZERO = Macros(0.0, 0.0, 0.0, 0.0)

        /** What [grams] of a food with [per100] per 100 g contains (spec: "from the per-100 g values"). */
        fun forAmount(per100: Macros, grams: Double): Macros = per100 * (grams / 100.0)
    }
}

fun Iterable<Macros>.total(): Macros = fold(Macros.ZERO) { sum, m -> sum + m }

/**
 * How much was eaten: always grams in the end, and optionally the household unit it was entered in (spec:
 * "1 drumstick, 1 spoon of rice, 1 egg"), so it can be shown and edited the way it was typed.
 */
data class Portion(
    val grams: Double,
    val unitName: String? = null,
    val unitCount: Double? = null,
) {
    companion object {
        fun ofUnit(unitName: String, unitGrams: Double, count: Double) = Portion(unitGrams * count, unitName, count)
    }
}
