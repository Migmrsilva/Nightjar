package com.noop.ui.aura

import com.noop.data.DailyMetric
import com.noop.data.WorkoutRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class GoalsLogicTest {
    private val zone = ZoneId.of("Europe/London")
    private val monday = LocalDate.of(2026, 12, 21)

    private fun row(day: LocalDate, minutes: Int = 30, km: Double? = null, strain: Double? = null): WorkoutRow {
        val start = day.atTime(18, 0).atZone(zone).toEpochSecond()
        return WorkoutRow("d", start, start + minutes * 60L, "Running", "manual", durationS = minutes * 60.0, distanceM = km?.times(1000), strain = strain)
    }

    private fun week(days: List<DailyMetric>, water: Map<String, Double> = emptyMap(), journal: Set<String> = emptySet(), hasSteps: Boolean = true) = GoalsLogic.week(
        streak = WeekStreak(0, 0, 2, 3, emptyList()),
        activeMinutes = 150,
        week = days,
        needMin = { 450.0 },
        waterMl = water,
        waterGoalMl = { 2500 },
        journalDays = journal,
        days = (0L..2L).map { monday.plusDays(it).toString() },
        hasSteps = hasSteps,
    ).associateBy { it.kind }

    @Test
    fun goalsCountOnlyDaysThatReachedThem() {
        val d = (0L..2L).map { monday.plusDays(it).toString() }
        val q = week(
            days = listOf(
                DailyMetric("d", d[0], totalSleepMin = 449.6, steps = 7000),
                DailyMetric("d", d[1], totalSleepMin = 449.4, steps = 6999),
                DailyMetric("d", d[2]),
            ),
            water = mapOf(d[0] to 2500.0, d[1] to 2499.0),
            journal = setOf(d[2], "2026-12-20"),
        )
        // 449.6 is shown as 7h 30m, so it counts; 449.4 is shown as one minute short, so it does not.
        assertEquals(1, q.getValue(QuestKind.SLEEP).done)
        assertEquals(1, q.getValue(QuestKind.STEPS).done)
        assertEquals(1, q.getValue(QuestKind.WATER).done)
        assertEquals(1, q.getValue(QuestKind.JOURNAL).done)
        assertTrue(q.getValue(QuestKind.ACTIVE_MINUTES).met)
        assertFalse(q.getValue(QuestKind.SESSIONS).met)
    }

    @Test
    fun aGoalWithoutASourceIsLeftOut() {
        assertFalse(QuestKind.STEPS in week(emptyList(), hasSteps = false))
        assertEquals(0, week(emptyList()).getValue(QuestKind.SLEEP).done)
    }

    @Test
    fun bestsKeepTheFirstDayOnATieAndIgnoreEmptyValues() {
        val rows = listOf(row(monday, minutes = 60, km = 5.0), row(monday.plusDays(1), minutes = 60, km = 8.0, strain = 12.0), row(monday.plusDays(2), km = 0.0))
        val days = listOf(
            DailyMetric("d", "2026-12-20", recovery = 90.0, restingHr = 48, avgHrv = 0.0),
            DailyMetric("d", "2026-12-19", recovery = 90.0, restingHr = 52),
        )
        val best = GoalsLogic.bests(rows, days, zone).associateBy { it.kind }
        assertEquals(monday, best.getValue(BestKind.LONGEST_SESSION).day)
        assertEquals(8000.0, best.getValue(BestKind.FARTHEST).value, 0.0)
        assertEquals(LocalDate.of(2026, 12, 19), best.getValue(BestKind.BEST_CHARGE).day)
        assertEquals(48.0, best.getValue(BestKind.LOWEST_RHR).value, 0.0)
        assertFalse(BestKind.HIGHEST_HRV in best)
        assertFalse(BestKind.MOST_STEPS in best)
    }
}
