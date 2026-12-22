package com.noop.ui.aura

import com.noop.data.DailyMetric
import com.noop.data.WorkoutRow
import java.time.LocalDate
import java.time.ZoneId

/** FORK: what a week can be asked for (docs/FORK_CHANGES.md, FC-013). Each one is counted from data NOOP already has. */
internal enum class QuestKind { SESSIONS, ACTIVE_MINUTES, SLEEP, STEPS, WATER, JOURNAL }

/** One weekly goal: how far it is and what it asks. */
internal data class Quest(val kind: QuestKind, val done: Int, val target: Int) {
    val met: Boolean get() = done >= target
    val fraction: Float get() = if (target <= 0) 0f else (done / target.toFloat()).coerceIn(0f, 1f)
}

/** A personal best, with the day it was set. [row] is there when it was one session. */
internal data class PersonalBest(val kind: BestKind, val value: Double, val day: LocalDate, val row: WorkoutRow? = null)

internal enum class BestKind { LONGEST_SESSION, FARTHEST, HARDEST_SESSION, BEST_CHARGE, LONGEST_SLEEP, HIGHEST_HRV, LOWEST_RHR, MOST_STEPS }

internal object GoalsLogic {
    /** The activity guideline for adults: at least 150 minutes a week. */
    const val ACTIVE_MINUTES = 150

    /** Days a week for the goals that are about a habit, so two off days never break the week. */
    const val HABIT_DAYS = 5

    /** The daily step count body age is measured against (VitalityEngine). */
    const val STEPS = 7000

    /**
     * This week's goals. A goal whose source has no data at all is left out rather than shown at zero:
     * [hasSteps] is false for a strap that counts none.
     */
    fun week(
        streak: WeekStreak,
        activeMinutes: Int,
        week: List<DailyMetric>,
        needMin: (DailyMetric) -> Double,
        waterMl: Map<String, Double>,
        waterGoalMl: (DailyMetric?) -> Int,
        journalDays: Set<String>,
        days: List<String>,
        hasSteps: Boolean,
    ): List<Quest> {
        val byDay = week.associateBy { it.day }
        return listOfNotNull(
            Quest(QuestKind.SESSIONS, streak.thisWeek, streak.goal),
            Quest(QuestKind.ACTIVE_MINUTES, activeMinutes, ACTIVE_MINUTES),
            Quest(QuestKind.SLEEP, days.count { d -> byDay[d]?.let { reachedNeed(it, needMin(it)) } == true }, HABIT_DAYS),
            if (hasSteps) Quest(QuestKind.STEPS, days.count { (byDay[it]?.steps ?: 0) >= STEPS }, HABIT_DAYS) else null,
            Quest(QuestKind.WATER, days.count { d -> (waterMl[d] ?: 0.0) >= waterGoalMl(byDay[d]) }, HABIT_DAYS),
            Quest(QuestKind.JOURNAL, days.count { it in journalDays }, HABIT_DAYS),
        )
    }

    /** Whole minutes on both sides, the same rounding as [NightReading], so a night never reads "0m short" and unmet. */
    private fun reachedNeed(day: DailyMetric, needMin: Double): Boolean =
        NightReading.of(day, needMin, null)?.let { it.shortMin <= 0 } ?: false

    /** Every personal best there is data for. On a tie the first day it was reached keeps it. */
    fun bests(rows: List<WorkoutRow>, days: List<DailyMetric>, zone: ZoneId): List<PersonalBest> {
        val sessions = rows.sortedBy { it.startTs }
        val nights = days.sortedBy { it.day }
        fun session(kind: BestKind, value: (WorkoutRow) -> Double?): PersonalBest? =
            sessions.mapNotNull { r -> value(r)?.takeIf { it > 0 }?.let { r to it } }.maxByOrNull { it.second }
                ?.let { (r, v) -> PersonalBest(kind, v, TrainingLog.dayOf(r, zone), r) }
        fun day(kind: BestKind, lowest: Boolean = false, value: (DailyMetric) -> Double?): PersonalBest? {
            val all = nights.mapNotNull { d -> value(d)?.takeIf { it > 0 }?.let { d to it } }
            val best = if (lowest) all.minByOrNull { it.second } else all.maxByOrNull { it.second }
            return best?.let { (d, v) -> runCatching { LocalDate.parse(d.day) }.getOrNull()?.let { PersonalBest(kind, v, it) } }
        }
        return listOfNotNull(
            session(BestKind.LONGEST_SESSION) { TrainingLog.seconds(it) },
            session(BestKind.FARTHEST) { it.distanceM },
            session(BestKind.HARDEST_SESSION) { it.strain },
            day(BestKind.BEST_CHARGE) { it.recovery },
            day(BestKind.LONGEST_SLEEP) { it.totalSleepMin },
            day(BestKind.HIGHEST_HRV) { it.avgHrv },
            day(BestKind.LOWEST_RHR, lowest = true) { it.restingHr?.toDouble() },
            day(BestKind.MOST_STEPS) { it.steps?.toDouble() },
        )
    }
}
