package fitness.daylog

import kotlin.math.roundToInt

/** The spec's recovery zones: red 0 to 33, yellow 34 to 66, green 67 to 100. */
enum class RecoveryZone {
    RED, YELLOW, GREEN;

    companion object {
        /** Null without a recovery score. A fractional score is rounded first, so 33.4 is red and 33.5 yellow. */
        fun of(recovery: Double?): RecoveryZone? {
            val score = recovery?.takeIf { !it.isNaN() }?.roundToInt() ?: return null
            return when {
                score <= 33 -> RED
                score <= 66 -> YELLOW
                else -> GREEN
            }
        }
    }
}

/**
 * How today's recovery changes today's lifting (spec, "Recovery rules for today's workout"). Pure Kotlin:
 * the gym module applies it, the insights module explains it, and both read this one definition.
 */
data class TrainingAdjustment(
    val zone: RecoveryZone?,
    /** Red: one fewer working set per exercise. */
    val dropOneSet: Boolean = false,
    /** The fewest reps to keep in reserve on every working set; null when there is no rule. */
    val minRir: Int? = null,
    /** Red: no weight increases, no top sets or PR attempts. */
    val holdWeights: Boolean = false,
    /** Green: the last set of the first (main) lift may go to 0 reps in reserve. */
    val mainLiftLastSetToFailure: Boolean = false,
) {
    /** True when today's workout differs from the plan as written. */
    val changesPlan: Boolean get() = dropOneSet || holdWeights

    companion object {
        val NONE = TrainingAdjustment(zone = null)
    }
}

object RecoveryRules {
    /** Today's adjustment for [zone]. No strap data means the plan as written. */
    fun forZone(zone: RecoveryZone?): TrainingAdjustment = when (zone) {
        RecoveryZone.RED -> TrainingAdjustment(zone, dropOneSet = true, minRir = 3, holdWeights = true)
        RecoveryZone.YELLOW -> TrainingAdjustment(zone, minRir = 1)
        RecoveryZone.GREEN -> TrainingAdjustment(zone, minRir = 1, mainLiftLastSetToFailure = true)
        null -> TrainingAdjustment.NONE
    }

    /** Red days in a row up to and including the newest of [zonesNewestFirst]; a day without data ends the run. */
    fun redStreak(zonesNewestFirst: List<RecoveryZone?>): Int = zonesNewestFirst.takeWhile { it == RecoveryZone.RED }.size

    /** The spec's trigger for suggesting a lighter week. */
    const val RED_DAYS_FOR_LIGHTER_WEEK = 3
}
