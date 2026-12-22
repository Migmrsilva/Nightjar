package fitness.gym.logic

/** One interval protocol: [intervals] hard parts of [workSeconds], each followed by [easySeconds] easy. */
data class IntervalLevel(val number: Int, val intervals: Int, val workSeconds: Int, val easySeconds: Int) {
    /** The whole block, hard and easy parts, without a warm-up. */
    val totalSeconds: Int get() = intervals * (workSeconds + easySeconds)
    val hardSeconds: Int get() = intervals * workSeconds
}

/**
 * The VO2 max ladder (docs/DECISIONS.md, D-026): from short intervals someone getting back into cardio can do,
 * up to the Norwegian 4 x 4 (Helgerud 2007), which raised VO2 max more than steady or threshold training.
 * Reviews find longer hard parts (2 min and up) raise VO2 max more than short bouts, so each level lengthens
 * the hard part and every block lasts at least 18 minutes. Pure Kotlin, unit tested.
 */
object IntervalLadder {
    val levels: List<IntervalLevel> = listOf(
        IntervalLevel(1, intervals = 10, workSeconds = 30, easySeconds = 90),
        IntervalLevel(2, intervals = 10, workSeconds = 45, easySeconds = 75),
        IntervalLevel(3, intervals = 8, workSeconds = 60, easySeconds = 90),
        IntervalLevel(4, intervals = 6, workSeconds = 90, easySeconds = 90),
        IntervalLevel(5, intervals = 5, workSeconds = 120, easySeconds = 120),
        IntervalLevel(6, intervals = 4, workSeconds = 180, easySeconds = 180),
        IntervalLevel(7, intervals = 4, workSeconds = 240, easySeconds = 180),
    )

    /** Sessions in a row at one level, every interval completed, before moving up. */
    const val SESSIONS_TO_ADVANCE = 2

    val first: IntervalLevel get() = levels.first()

    /** The ladder level matching a protocol, or null for one the user set by hand. */
    fun levelOf(intervals: Int, workSeconds: Int, easySeconds: Int?): IntervalLevel? =
        levels.firstOrNull { it.intervals == intervals && it.workSeconds == workSeconds && it.easySeconds == easySeconds }

    fun byNumber(number: Int): IntervalLevel = levels[(number - 1).coerceIn(0, levels.lastIndex)]

    /** One past session of an interval item. */
    data class Done(val workSeconds: Int, val easySeconds: Int?, val completedIntervals: Int)

    /**
     * The level for the next session. Moves up one level after [SESSIONS_TO_ADVANCE] sessions in a row at
     * [current] with every interval completed. Never moves on a red-recovery day, and never moves a
     * protocol that is not on the ladder.
     */
    fun next(current: IntervalLevel, newestFirst: List<Done>, redRecovery: Boolean): IntervalLevel {
        if (redRecovery || current.number >= levels.size || levelOf(current.intervals, current.workSeconds, current.easySeconds) == null) return current
        val recent = newestFirst.take(SESSIONS_TO_ADVANCE)
        val ready = recent.size == SESSIONS_TO_ADVANCE && recent.all {
            it.workSeconds == current.workSeconds && it.easySeconds == current.easySeconds && it.completedIntervals >= current.intervals
        }
        return if (ready) byNumber(current.number + 1) else current
    }
}
