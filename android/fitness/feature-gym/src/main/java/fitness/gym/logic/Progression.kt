package fitness.gym.logic

import kotlin.math.ceil

/** A rep range. The spec's defaults: 6 to 10 for compound lifts, 8 to 15 for accessories. */
data class RepRange(val min: Int, val max: Int) {
    init {
        require(min in 1..max) { "bad rep range $min..$max" }
    }

    companion object {
        val COMPOUND = RepRange(6, 10)
        val ACCESSORY = RepRange(8, 15)

        /** The slot's own range when it has one, else the default for its kind. */
        fun of(min: Int?, max: Int?, isCompound: Boolean): RepRange =
            if (min != null && max != null && min in 1..max) RepRange(min, max) else if (isCompound) COMPOUND else ACCESSORY
    }
}

/** What to aim for on one working set. [weightKg] is null for bodyweight work. */
data class SetTarget(val weightKg: Double?, val reps: Int)

/** Why the targets are what they are, so the screen can say it in words. */
enum class ProgressionReason {
    /** Every working set reached the top of the range with reps to spare: more weight, back to the bottom. */
    ADD_WEIGHT,
    /** Same weight, one more rep per set, up to the top of the range. */
    ADD_REPS,
    /** Lighter week: the same weights and reps (the workout already has half the sets). */
    LIGHTER_WEEK,
    /** Red recovery: the same weights at the bottom of the range, nothing heavier. */
    RECOVERY_HOLD,
}

data class Suggestion(val targets: List<SetTarget>, val reason: ProgressionReason) {
    val workingSets: Int get() = targets.size
}

/**
 * Double progression (spec, "Progression rules"). Pure Kotlin, unit tested.
 *
 * Each exercise has a rep range. When every working set last time reached the top of the range with at
 * least 1 rep in reserve, the next session adds the exercise's increment and drops back to the bottom of
 * the range. Otherwise the weight stays and each set aims for one more rep. A set logged without reps in
 * reserve counts as having them: most sets are logged without, and holding a lifter back for a missing
 * tap would stall progress for no reason (docs/DECISIONS.md, D-025).
 */
object Progression {
    const val MIN_RIR_TO_ADD_WEIGHT = 1

    /**
     * Today's working sets for an exercise the routine gives [routineSets]: half, rounded up, in a lighter
     * week; one fewer, never below one, on a red recovery day. Decided once, when the workout starts.
     */
    fun plannedSets(routineSets: Int, lighterWeek: Boolean, dropOneSet: Boolean): Int = when {
        routineSets <= 0 -> routineSets
        lighterWeek -> ceil(routineSets / 2.0).toInt()
        dropOneSet -> maxOf(1, routineSets - 1)
        else -> routineSets
    }

    /**
     * Targets for today's [sets] working sets (already adjusted by [plannedSets]). [previous]: last session's
     * working sets, in order. [lighterWeek] repeats last time's weights and reps; [holdWeights] (red
     * recovery) repeats the weights at the bottom of the range. Null without a previous session: nothing to
     * progress from.
     */
    fun next(
        previous: List<PreviousSet>,
        range: RepRange,
        incrementKg: Double,
        sets: Int,
        holdWeights: Boolean = false,
        lighterWeek: Boolean = false,
    ): Suggestion? {
        val done = previous.filter { it.reps != null }
        if (done.isEmpty() || sets <= 0) return null
        fun prev(i: Int) = done[minOf(i, done.lastIndex)]

        if (lighterWeek) {
            return Suggestion(
                (0 until sets).map { prev(it).let { p -> SetTarget(p.weightKg, (p.reps ?: range.min).coerceIn(range.min, range.max)) } },
                ProgressionReason.LIGHTER_WEEK,
            )
        }
        if (holdWeights) {
            return Suggestion((0 until sets).map { SetTarget(prev(it).weightKg, range.min) }, ProgressionReason.RECOVERY_HOLD)
        }

        val topped = done.all { (it.reps ?: 0) >= range.max && (it.rir ?: MIN_RIR_TO_ADD_WEIGHT) >= MIN_RIR_TO_ADD_WEIGHT }
        val weighted = done.all { it.weightKg != null }
        return if (topped && weighted) {
            Suggestion((0 until sets).map { SetTarget(prev(it).weightKg!! + incrementKg, range.min) }, ProgressionReason.ADD_WEIGHT)
        } else {
            // Bodyweight work progresses by reps alone, past the top of the range.
            val cap = if (weighted) range.max else Int.MAX_VALUE
            Suggestion(
                (0 until sets).map { prev(it).let { p -> SetTarget(p.weightKg, ((p.reps ?: range.min) + 1).coerceIn(range.min, cap)) } },
                ProgressionReason.ADD_REPS,
            )
        }
    }
}

/** One past session of one exercise, reduced to what stall detection compares. */
data class SessionPerformance(val topWeightKg: Double?, val totalReps: Int) {
    companion object {
        fun of(workingSets: List<PreviousSet>): SessionPerformance = SessionPerformance(
            topWeightKg = workingSets.mapNotNull { it.weightKg }.maxOrNull(),
            totalReps = workingSets.sumOf { it.reps ?: 0 },
        )
    }
}

/**
 * Stall (spec): no gain in weight or total reps over 3 sessions suggests a variation swap or a lighter week.
 * A session gains when its top weight beats the best so far, or matches it with more total reps.
 */
object StallDetector {
    const val SESSIONS = 3

    /** [newestFirst]: at least [SESSIONS] + 1 sessions, or there is not enough history to call a stall. */
    fun isStalled(newestFirst: List<SessionPerformance>): Boolean {
        if (newestFirst.size < SESSIONS + 1) return false
        val before = newestFirst[SESSIONS]
        return newestFirst.take(SESSIONS).none { gains(it, before) }
    }

    private fun gains(s: SessionPerformance, best: SessionPerformance): Boolean {
        val w = s.topWeightKg ?: 0.0
        val b = best.topWeightKg ?: 0.0
        return w > b + 1e-9 || (kotlin.math.abs(w - b) <= 1e-9 && s.totalReps > best.totalReps)
    }
}
