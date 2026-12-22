package fitness.daylog

import kotlinx.coroutines.flow.Flow

/**
 * Today's drinking as the strap app keeps it: how much has been drunk and the strap app's goal for the day,
 * both in millilitres (docs/DECISIONS.md, D-060).
 */
data class FluidDay(val drunkMl: Int, val goalMl: Int) {
    /** What is still to drink; 0 once the goal is reached. */
    val leftMl: Int get() = (goalMl - drunkMl).coerceAtLeast(0)

    /** The share of the goal drunk, from 0 to 1; 0 when there is no goal. */
    val progress: Float get() = if (goalMl > 0) (drunkMl.toFloat() / goalMl).coerceIn(0f, 1f) else 0f

    val reached: Boolean get() = goalMl > 0 && drunkMl >= goalMl
}

/**
 * The strap app's hydration log, which the Meals tab shows and adds to (D-060). Like [RecoverySource] it is a
 * door: the food module depends on this interface and the app supplies the one backed by the strap app's own
 * store, so there is one day total and one goal however many screens show them.
 */
interface FluidLog {
    /** Today's total and goal. Emits again when a drink is logged anywhere in the app, or the day's effort moves the goal. */
    val today: Flow<FluidDay>

    /** Adds [ml] to today's total. */
    suspend fun add(ml: Int)

    /** Takes [ml] off today's total, which never goes below 0. */
    suspend fun remove(ml: Int)
}
