package fitness.gym.model

import fitness.gym.library.Exercise
import java.time.LocalDate

/*
 * What the gym screens and rules work with. Pure Kotlin, no Android or Room types (spec ground rule 5).
 */

/** One set as logged. [rir] is reps in reserve: 0, 1, 2, or 3 meaning "3 or more". */
data class LoggedSet(
    val id: Long,
    val position: Int,
    val weightKg: Double?,
    val reps: Int?,
    val rir: Int?,
    val isWarmup: Boolean,
    val completedAt: Long?,
    /** Intervals only: treadmill speed and incline of the hard part. */
    val speedKmh: Double? = null,
    val inclinePct: Double? = null,
) {
    val isDone: Boolean get() = completedAt != null
}

data class Session(
    val id: Long,
    val routineId: Long?,
    val name: String,
    val day: LocalDate,
    val startedAt: Long,
    val endedAt: Long?,
    val notes: String,
    val source: String,
    /** How hard the whole session felt, 1 to 10; null when not rated (D-049). */
    val effort: Int? = null,
) {
    val inProgress: Boolean get() = endedAt == null

    companion object {
        const val SOURCE_APP = "app"

        /** The session effort scale: 1 very easy, 10 maximal (session RPE). */
        val EFFORT_RANGE = 1..10
    }
}

/** One exercise slot in a session, with its sets in order. */
data class SessionExercise(
    val id: Long,
    val position: Int,
    val exercise: Exercise,
    val notes: String,
    val restSeconds: Int?,
    val repMin: Int?,
    val repMax: Int?,
    val sets: List<LoggedSet>,
    /** Set for intervals: each set is one hard interval this long, then [restSeconds] easy. */
    val workSeconds: Int? = null,
) {
    val isInterval: Boolean get() = workSeconds != null
}

data class SessionDetail(val session: Session, val exercises: List<SessionExercise>)

data class Routine(val id: Long, val name: String, val notes: String, val position: Int)

data class RoutineSummary(val routine: Routine, val exerciseCount: Int)

data class RoutineItem(
    val id: Long,
    val position: Int,
    val exercise: Exercise,
    val targetSets: Int,
    val repMin: Int,
    val repMax: Int,
    val restSeconds: Int?,
    /** Set for intervals: [targetSets] hard intervals of this length, each followed by [restSeconds] easy. */
    val workSeconds: Int? = null,
) {
    val isInterval: Boolean get() = workSeconds != null
}

data class RoutineDetail(val routine: Routine, val items: List<RoutineItem>)

/** A finished session with its totals, for the history list. */
data class SessionSummary(
    val session: Session,
    val exerciseNames: List<String>,
    val workingSets: Int,
    val volumeKg: Double,
)

/** One session's completed sets of a single exercise, for that exercise's history. */
data class ExerciseHistoryEntry(
    val session: Session,
    val sets: List<LoggedSet>,
)
