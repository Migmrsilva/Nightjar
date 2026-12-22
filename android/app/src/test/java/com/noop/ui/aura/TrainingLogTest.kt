package com.noop.ui.aura

import com.noop.data.WorkoutRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class TrainingLogTest {
    private val zone = ZoneId.of("Europe/London")
    private val today = LocalDate.of(2026, 12, 22) // a Tuesday

    private fun row(day: LocalDate, sport: String = "Running", minutes: Int = 30, at: LocalTime = LocalTime.of(18, 0), kcal: Double? = null, durationS: Double? = minutes * 60.0): WorkoutRow {
        val start = day.atTime(at).atZone(zone).toEpochSecond()
        return WorkoutRow("d", start, start + minutes * 60L, sport, "manual", durationS = durationS, energyKcal = kcal)
    }

    @Test
    fun kindsCoverEverySourceSpelling() {
        for (s in listOf("Strength", "Strength Training", "Weightlifting", "Powerlifting", "Bodybuilding", "Calisthenics", "Functional Fitness")) {
            assertEquals(s, SessionKind.WEIGHTS, TrainingLog.kind(s))
        }
        for (s in listOf("Running", "HIIT", "Rowing", "Tennis", "detected", "")) assertEquals(s, SessionKind.CARDIO, TrainingLog.kind(s))
        for (s in listOf("Yoga", "Pilates", "Stretching", "Meditation")) assertEquals(s, SessionKind.MIND, TrainingLog.kind(s))
    }

    @Test
    fun aDayAddsSecondsBeforeRoundingAndFallsBackToTheSpan() {
        val a = row(today, durationS = 29 * 60.0 + 40)
        val b = row(today, durationS = 30 * 60.0 + 30)
        assertEquals(60, TrainingDay(today, listOf(a, b)).totalMinutes)
        assertEquals(45, TrainingLog.minutes(listOf(row(today, minutes = 45, durationS = null))))
        assertEquals("29m", TrainingLog.lengthText(row(today, durationS = 28.6 * 60)))
        assertEquals("1h 2m", TrainingLog.lengthText(row(today, durationS = 61.7 * 60)))
        assertEquals("1h 0m", TrainingLog.lengthText(row(today, durationS = 59.6 * 60)))
        assertEquals(null, TrainingLog.lengthText(row(today, minutes = 0, durationS = 0.0)))
    }

    @Test
    fun weekRunsMondayToSundayInLocalTime() {
        val monday = LocalDate.of(2026, 12, 21)
        val late = row(monday.minusDays(1), at = LocalTime.of(23, 50))
        val early = row(monday, at = LocalTime.of(0, 5))
        val week = TrainingLog.week(listOf(late, early), monday, zone)
        assertEquals(7, week.size)
        assertEquals(listOf(early), week.first().sessions)
        assertEquals(1, week.count { it.trained })
        assertEquals(1, TrainingLog.totals(listOf(late, early), monday, zone).sessions)
        assertEquals(1, TrainingLog.totals(listOf(late, early), monday.minusWeeks(1), zone).sessions)
    }

    @Test
    fun totalsLeaveMissingFiguresOut() {
        val monday = LocalDate.of(2026, 12, 21)
        assertEquals(null, TrainingLog.totals(listOf(row(monday)), monday, zone).kcal)
        assertEquals(300, TrainingLog.totals(listOf(row(monday, kcal = 300.4), row(monday)), monday, zone).kcal)
    }

    @Test
    fun anUnfinishedWeekDoesNotBreakTheRun() {
        val monday = LocalDate.of(2026, 12, 21)
        val rows = (1L..3L).flatMap { w -> listOf(row(monday.minusWeeks(w)), row(monday.minusWeeks(w).plusDays(2))) }
        val open = TrainingLog.streak(rows + row(monday), today, goal = 2, zone = zone)
        assertEquals(3, open.current)
        assertFalse(open.keptThisWeek)
        assertEquals(1, open.left)
        val kept = TrainingLog.streak(rows + row(monday) + row(today), today, goal = 2, zone = zone)
        assertEquals(4, kept.current)
        assertTrue(kept.keptThisWeek)
        assertEquals(listOf(true, true, true, true), kept.recent.takeLast(4))
    }

    @Test
    fun aMissedWeekEndsTheRunButKeepsTheRecord() {
        val monday = LocalDate.of(2026, 12, 21)
        val rows = (2L..6L).map { row(monday.minusWeeks(it)) }
        val s = TrainingLog.streak(rows, today, goal = 1, zone = zone)
        assertEquals(0, s.current)
        assertEquals(5, s.longest)
        assertEquals(WeekStreak(0, 0, 0, 1, List(12) { false }), TrainingLog.streak(emptyList(), today, goal = 0, zone = zone))
    }
}
