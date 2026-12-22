package fitness.gym.logic

import kotlin.math.roundToLong

/**
 * Which plates go on each side of a barbell for a target weight. Greedy from the heaviest plate, which is
 * exact for the usual metric sets (25, 20, 15, 10, 5, 2.5, 1.25 kg) and as close as possible otherwise.
 * Works in grams internally so 2.5 kg steps never pick up floating-point dust.
 */
object PlateCalculator {

    val DEFAULT_PLATES_KG = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25)
    const val DEFAULT_BAR_KG = 20.0

    data class Load(
        /** Plates for ONE side, heaviest first. */
        val perSideKg: List<Double>,
        /** Bar plus both sides. */
        val totalKg: Double,
        /** Target minus what loads: 0 when exact, positive when the plates cannot make it. */
        val shortKg: Double,
        /** The target is less than the empty bar. */
        val belowBar: Boolean,
    ) {
        val exact: Boolean get() = !belowBar && shortKg == 0.0
    }

    fun load(targetKg: Double, barKg: Double = DEFAULT_BAR_KG, platesKg: List<Double> = DEFAULT_PLATES_KG): Load {
        val target = grams(targetKg)
        val bar = grams(barKg)
        if (target < bar) return Load(emptyList(), barKg, 0.0, belowBar = true)

        var perSideLeft = (target - bar) / 2
        val perSide = ArrayList<Long>()
        for (plate in platesKg.map(::grams).filter { it > 0 }.distinct().sortedDescending()) {
            while (perSideLeft >= plate) {
                perSide += plate
                perSideLeft -= plate
            }
        }
        val total = bar + 2 * perSide.sum()
        return Load(
            perSideKg = perSide.map { it / 1000.0 },
            totalKg = total / 1000.0,
            shortKg = (target - total) / 1000.0,
            belowBar = false,
        )
    }

    private fun grams(kg: Double): Long = (kg * 1000).roundToLong()
}
