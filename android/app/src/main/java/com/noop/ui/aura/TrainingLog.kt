package com.noop.ui.aura

import com.noop.data.WorkoutRow
import com.noop.ui.durationText
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

/** FORK: the three kinds of session the Train overview tells apart (docs/FORK_CHANGES.md, FC-013). */
internal enum class SessionKind { WEIGHTS, CARDIO, MIND }

/** One calendar day of training. Minutes are whole minutes of the summed session seconds. */
internal data class TrainingDay(val date: LocalDate, val sessions: List<WorkoutRow>) {
    val trained: Boolean get() = sessions.isNotEmpty()
    fun minutes(kind: SessionKind): Int = TrainingLog.minutes(sessions.filter { TrainingLog.kind(it.sport) == kind })
    val totalMinutes: Int get() = TrainingLog.minutes(sessions)
}

/** One week's totals, with the figures the review compares. */
internal data class WeekTotals(val monday: LocalDate, val sessions: Int, val minutes: Int, val kcal: Int?, val distanceM: Double?)

/**
 * Weeks in a row that reached the weekly goal. [current] counts this week only once it has reached the goal, and
 * an unfinished week never breaks the run. [recent] is oldest first and ends with this week.
 */
internal data class WeekStreak(
    val current: Int,
    val longest: Int,
    val thisWeek: Int,
    val goal: Int,
    val recent: List<Boolean>,
) {
    val keptThisWeek: Boolean get() = thisWeek >= goal
    val left: Int get() = (goal - thisWeek).coerceAtLeast(0)
}

/**
 * FORK: training by day and by week, worked out only from the workout list the Workouts screen shows
 * (AppViewModel.workouts), so the overview, the map, the goals and Workouts can never count differently.
 */
internal object TrainingLog {
    private val weightWords = listOf("strength", "weight", "powerlift", "bodybuild", "calisthenic", "functional fitness", "lifting")
    private val mindWords = listOf("yoga", "pilates", "stretch", "meditat", "breath", "mobility")

    fun kind(sport: String): SessionKind {
        val s = sport.lowercase().trim()
        return when {
            weightWords.any { it in s } -> SessionKind.WEIGHTS
            mindWords.any { it in s } -> SessionKind.MIND
            else -> SessionKind.CARDIO
        }
    }

    /** A session's length: the recorded duration, or its span when a source gave none. */
    fun seconds(row: WorkoutRow): Double =
        row.durationS?.takeIf { it > 0 } ?: (row.endTs - row.startTs).coerceAtLeast(0L).toDouble()

    /** Summed first and rounded once, as Today, the notifications and the coach already round a session. */
    fun minutes(rows: List<WorkoutRow>): Int = (rows.sumOf { seconds(it) } / 60.0).roundToInt()

    /** A session's length as every screen writes it, or null when it has none. */
    fun lengthText(row: WorkoutRow): String? = seconds(row).takeIf { it > 0 }?.let { durationText(it / 60.0) }

    fun dayOf(row: WorkoutRow, zone: ZoneId): LocalDate = Instant.ofEpochSecond(row.startTs).atZone(zone).toLocalDate()

    fun mondayOf(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** The seven days from [monday], each with its sessions in time order. */
    fun week(rows: List<WorkoutRow>, monday: LocalDate, zone: ZoneId): List<TrainingDay> {
        val byDay = rows.groupBy { dayOf(it, zone) }
        return (0L..6L).map { monday.plusDays(it) }.map { d -> TrainingDay(d, byDay[d].orEmpty().sortedBy { it.startTs }) }
    }

    fun totals(rows: List<WorkoutRow>, monday: LocalDate, zone: ZoneId): WeekTotals {
        val mine = rows.filter { mondayOf(dayOf(it, zone)) == monday }
        return WeekTotals(
            monday = monday,
            sessions = mine.size,
            minutes = minutes(mine),
            kcal = mine.mapNotNull { it.energyKcal }.takeIf { it.isNotEmpty() }?.sum()?.toInt(),
            distanceM = mine.mapNotNull { it.distanceM }.filter { it > 0 }.takeIf { it.isNotEmpty() }?.sum(),
        )
    }

    fun streak(rows: List<WorkoutRow>, today: LocalDate, goal: Int, zone: ZoneId, recentWeeks: Int = 12): WeekStreak {
        val need = goal.coerceAtLeast(1)
        val perWeek = rows.groupingBy { mondayOf(dayOf(it, zone)) }.eachCount()
        fun kept(monday: LocalDate) = (perWeek[monday] ?: 0) >= need
        val now = mondayOf(today)
        var current = if (kept(now)) 1 else 0
        var week = now.minusWeeks(1)
        while (kept(week)) {
            current++
            week = week.minusWeeks(1)
        }
        var longest = current
        val first = perWeek.keys.minOrNull()
        if (first != null) {
            var run = 0
            var w: LocalDate = first
            while (!w.isAfter(now)) {
                run = if (kept(w)) run + 1 else 0
                longest = maxOf(longest, run)
                w = w.plusWeeks(1)
            }
        }
        return WeekStreak(
            current = current,
            longest = longest,
            thisWeek = perWeek[now] ?: 0,
            goal = need,
            recent = (recentWeeks - 1 downTo 0).map { kept(now.minusWeeks(it.toLong())) },
        )
    }
}
