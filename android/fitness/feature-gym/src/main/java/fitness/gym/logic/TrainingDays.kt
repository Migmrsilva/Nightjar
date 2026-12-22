package fitness.gym.logic

import fitness.gym.library.Exercise
import fitness.gym.library.Muscle
import java.time.LocalDate

/**
 * One finished gym session as the training load reads it (D-051): its span, its minutes, the effort the user
 * gave it, and the effort the load uses.
 */
data class TrainingSession(
    val id: Long,
    /** Epoch milliseconds. */
    val startedAt: Long,
    val endedAt: Long,
    /** The user's 1 to 10 rating; null when not rated (D-049). */
    val effort: Int?,
    /** 10 minus the session's average reps in reserve, 1 to 10; null without RIR on any working set. */
    val effortFromRir: Double?,
) {
    /** The session's length, at most [TrainingDays.MAX_SESSION_MINUTES], so a workout left open does not count for hours. */
    val minutes: Double get() = ((endedAt - startedAt) / 60_000.0).coerceIn(0.0, TrainingDays.MAX_SESSION_MINUTES)

    /** The rating when given, else [effortFromRir], else [TrainingDays.DEFAULT_EFFORT]. */
    val loadEffort: Double get() = effort?.toDouble() ?: effortFromRir ?: TrainingDays.DEFAULT_EFFORT

    /** True when the load rests on the user's own rating. */
    val rated: Boolean get() = effort != null

    /** Session RPE load: effort times minutes (Foster). */
    val load: Double get() = loadEffort * minutes
}

/**
 * One day of training, as the daily log reads it (spec, DayLog "Gym" row): working sets, volume, average
 * reps in reserve and the best estimated 1RM per main lift, plus the minutes of hard intervals and the
 * working sets per main muscle. Since Phase 8 also the day's sessions and their load, and the hard sets
 * (D-051). Pure Kotlin; the definition of a working set is [SessionStats]'s.
 */
data class TrainingDay(
    val date: LocalDate,
    val workingSets: Int,
    val volumeKg: Double,
    /** Over working sets that recorded it; null when none did. */
    val averageRir: Double?,
    val intervalHardMinutes: Double,
    val setsByMuscle: Map<Muscle, Int>,
    /** Best estimate per compound exercise id, from reps plus reps in reserve (D-051). */
    val topE1rmByExercise: Map<String, Double>,
    /** The day's finished sessions, oldest first (D-051). */
    val sessions: List<TrainingSession> = emptyList(),
    /** Working sets at [TrainingDays.HARD_RIR] reps in reserve or fewer, or with none recorded (D-051). */
    val hardSets: Int = 0,
    /** [hardSets] per main muscle. */
    val hardSetsByMuscle: Map<Muscle, Int> = emptyMap(),
    /** Banister's heart-rate load over the day's sessions; null when the strap's heart rate did not cover them. */
    val trimp: Double? = null,
) {
    /** Minutes of training, over the sessions. */
    val minutes: Double get() = sessions.sumOf { it.minutes }

    /** Session RPE load over the day's sessions (D-051). */
    val sessionLoad: Double get() = sessions.sumOf { it.load }
}

object TrainingDays {
    /** Sets at this many reps in reserve or fewer count as hard (spec). */
    const val HARD_RIR = 4

    /** A session counts for at most this many minutes. */
    const val MAX_SESSION_MINUTES = 180.0

    /** The effort of a session with neither a rating nor reps in reserve, such as intervals only. */
    const val DEFAULT_EFFORT = 6.0

    /** Reps to failure, reps plus reps in reserve, above which an estimated 1RM is not trusted. */
    const val MAX_REPS_TO_FAILURE = 12

    /** One completed set of a finished workout. [exercise] is null when it is missing from the library. */
    data class SetRow(
        val date: LocalDate,
        val exercise: Exercise?,
        /** Set for an interval: the length of its hard part. */
        val workSeconds: Int?,
        val weightKg: Double?,
        val reps: Int?,
        val rir: Int?,
        val isWarmup: Boolean,
        /** The session the set belongs to, with its span and rating (D-051); null in older callers. */
        val sessionId: Long? = null,
        val startedAt: Long? = null,
        val endedAt: Long? = null,
        val effort: Int? = null,
    )

    /**
     * Estimated 1RM by Epley, weight x (1 + reps to failure / 30), where reps to failure is reps plus reps in
     * reserve (D-051). Only sets of 10 reps or fewer, with at most [MAX_REPS_TO_FAILURE] reps to failure.
     */
    fun e1rm(weightKg: Double?, reps: Int?, rir: Int? = null): Double? {
        if (weightKg == null || reps == null || reps !in 1..10 || weightKg <= 0) return null
        val toFailure = reps + (rir ?: 0).coerceAtLeast(0)
        if (toFailure > MAX_REPS_TO_FAILURE) return null
        return weightKg * (1 + toFailure / 30.0)
    }

    /** Hard: [HARD_RIR] reps in reserve or fewer. A set without RIR counts, so not logging RIR loses nothing. */
    fun isHard(rir: Int?): Boolean = rir == null || rir <= HARD_RIR

    fun of(rows: List<SetRow>): List<TrainingDay> = rows.groupBy { it.date }.toSortedMap().map { (date, sets) ->
        val lifting = sets.filter { it.workSeconds == null && !it.isWarmup }
        val hard = lifting.filter { isHard(it.rir) }
        val rirs = lifting.mapNotNull { it.rir }
        TrainingDay(
            date = date,
            workingSets = lifting.size,
            volumeKg = lifting.sumOf { s -> if (s.weightKg != null && s.reps != null) s.weightKg * s.reps else 0.0 },
            averageRir = rirs.takeIf { it.isNotEmpty() }?.average(),
            intervalHardMinutes = sets.sumOf { (it.workSeconds ?: 0).toDouble() } / 60.0,
            setsByMuscle = lifting.flatMap { it.exercise?.primaryMuscles.orEmpty() }.groupingBy { it }.eachCount(),
            topE1rmByExercise = lifting.filter { it.exercise?.isCompound == true }
                .mapNotNull { s -> e1rm(s.weightKg, s.reps, s.rir)?.let { s.exercise!!.id to it } }
                .groupBy({ it.first }, { it.second }).mapValues { (_, v) -> v.max() },
            sessions = sessions(sets),
            hardSets = hard.size,
            hardSetsByMuscle = hard.flatMap { it.exercise?.primaryMuscles.orEmpty() }.groupingBy { it }.eachCount(),
        )
    }

    private fun sessions(sets: List<SetRow>): List<TrainingSession> =
        sets.filter { it.sessionId != null && it.startedAt != null && it.endedAt != null }
            .groupBy { it.sessionId!! }
            .map { (id, rows) ->
                val first = rows.first()
                val rirs = rows.filter { it.workSeconds == null && !it.isWarmup }.mapNotNull { it.rir }
                TrainingSession(
                    id = id,
                    startedAt = first.startedAt!!,
                    endedAt = first.endedAt!!,
                    effort = first.effort,
                    effortFromRir = rirs.takeIf { it.isNotEmpty() }?.let { (10.0 - it.average()).coerceIn(1.0, 10.0) },
                )
            }
            .sortedBy { it.startedAt }
}
