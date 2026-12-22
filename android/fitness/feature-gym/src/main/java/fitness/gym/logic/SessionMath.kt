package fitness.gym.logic

import fitness.gym.model.LoggedSet
import fitness.gym.model.SessionDetail

/**
 * Totals over logged sets. The one definition of a working set and of volume, used by the history list
 * now and by the daily log in Phase 4, so two screens can never disagree.
 *
 * A working set is a completed set that is not a warm-up. Volume is weight x reps summed over working
 * sets that have both; bodyweight sets count as working sets but add no volume.
 */
data class SessionStats(val workingSets: Int, val totalReps: Int, val volumeKg: Double) {
    companion object {
        val EMPTY = SessionStats(0, 0, 0.0)

        fun of(sets: Iterable<LoggedSet>): SessionStats {
            var count = 0
            var reps = 0
            var volume = 0.0
            for (set in sets) {
                if (!set.isDone || set.isWarmup) continue
                count++
                reps += set.reps ?: 0
                val w = set.weightKg
                val r = set.reps
                if (w != null && r != null) volume += w * r
            }
            return SessionStats(count, reps, volume)
        }
    }
}

/** How each set row is labelled: "W" for a warm-up, then 1, 2, 3 for working sets. */
object SetLabels {
    const val WARMUP = "W"

    fun labels(sets: List<LoggedSet>): List<String> {
        var working = 0
        return sets.map { if (it.isWarmup) WARMUP else (++working).toString() }
    }

    /** Index among the working sets (0-based) of the set at [index], or null for a warm-up. */
    fun workingIndex(sets: List<LoggedSet>, index: Int): Int? {
        if (sets.getOrNull(index)?.isWarmup != false) return null
        return sets.take(index).count { !it.isWarmup }
    }
}

/** A set from the last time an exercise was done, shown beside the matching set row. */
data class PreviousSet(val weightKg: Double?, val reps: Int?, val rir: Int?)

object PreviousPerformance {
    /** The completed working sets of the last session, in order. Warm-ups never count (spec). */
    fun fromLastSession(sets: List<LoggedSet>): List<PreviousSet> =
        sets.filter { it.isDone && !it.isWarmup }.map { PreviousSet(it.weightKg, it.reps, it.rir) }

    /** What to show beside working set number [workingIndex] (0-based): the same set last time. */
    fun forWorkingSet(previous: List<PreviousSet>, workingIndex: Int?): PreviousSet? =
        workingIndex?.let { previous.getOrNull(it) }
}

/** What finishing a workout keeps: ticked sets only, and only exercises that keep at least one set. */
data class FinishPlan(val keptSets: Int, val droppedSets: Int, val droppedExercises: Int) {
    /** Nothing was ticked: finishing would save an empty workout, so the screen offers to discard it. */
    val isEmpty: Boolean get() = keptSets == 0

    companion object {
        fun of(detail: SessionDetail): FinishPlan = of(detail.exercises.map { it.sets })

        /** [setsPerExercise]: each exercise slot's sets. */
        fun of(setsPerExercise: List<List<LoggedSet>>): FinishPlan {
            val all = setsPerExercise.flatten()
            val kept = all.count { it.isDone }
            return FinishPlan(
                keptSets = kept,
                droppedSets = all.size - kept,
                droppedExercises = setsPerExercise.count { sets -> sets.none { it.isDone } },
            )
        }
    }
}
