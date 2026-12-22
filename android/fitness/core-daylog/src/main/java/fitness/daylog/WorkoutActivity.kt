package fitness.daylog

/**
 * A finished gym workout, in the form the strap app is told about it so the workout counts as activity
 * there (docs/DECISIONS.md, D-039).
 */
data class FinishedWorkout(
    /** Wall-clock milliseconds. */
    val startMs: Long,
    val endMs: Long,
    /** The workout's name, usually the routine it was started from. */
    val name: String,
)

/**
 * Where the gym reports finished workouts, so the strap app lists them as workouts and counts them as activity
 * (D-039). Like [RecoverySource] it is a door: the gym depends on this interface, the app supplies the
 * strap-backed one. Without it, workouts stay in the gym only.
 */
interface WorkoutActivityLog {
    /** Adds [workout], unless the strap app already holds a workout over most of its time (see [WorkoutOverlap]). */
    suspend fun add(workout: FinishedWorkout)

    /** Removes the copy [add] made of [workout], if it is still there as it was added. */
    suspend fun remove(workout: FinishedWorkout)
}

/** When a workout the strap app already has is the same session as a finished gym workout. Pure Kotlin. */
object WorkoutOverlap {
    /** An existing workout covering at least this share of the gym workout's time is taken to be the same session. */
    const val SAME_SESSION_SHARE = 0.5

    /** Seconds the two spans share; 0 when they do not touch. */
    fun sharedSeconds(start: Long, end: Long, otherStart: Long, otherEnd: Long): Long =
        (minOf(end, otherEnd) - maxOf(start, otherStart)).coerceAtLeast(0L)

    /**
     * True when one of [existing] (start and end, in the same unit as [start] and [end]) covers at least
     * [SAME_SESSION_SHARE] of the span from [start] to [end]. An empty or reversed span is never covered.
     */
    fun covered(start: Long, end: Long, existing: List<Pair<Long, Long>>): Boolean {
        val length = end - start
        if (length <= 0) return false
        return existing.any { (s, e) -> sharedSeconds(start, end, s, e) >= length * SAME_SESSION_SHARE }
    }
}
