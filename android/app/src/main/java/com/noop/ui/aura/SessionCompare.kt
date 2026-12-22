package com.noop.ui.aura

import com.noop.analytics.RouteMath
import com.noop.data.WorkoutRow
import com.noop.ui.WorkoutEditing

/** A session figure that can be set against the ones before it. */
internal enum class SessionMeasure { DURATION, DISTANCE, PACE, AVG_HR, EFFORT, ENERGY }

/** [value] against the average of the [count] earlier sessions that have the same figure. */
internal data class SessionAgainst(val measure: SessionMeasure, val value: Double, val average: Double, val count: Int) {
    /** How far from the average, in percent of it. */
    val percent: Double get() = if (average == 0.0) 0.0 else (value - average) / average * 100.0
}

/** FORK: one session against the last five of the same sport (docs/FORK_CHANGES.md, FC-013). */
internal object SessionCompare {
    const val LAST = 5

    /** The sessions compared with: same sport, earlier than [row], newest first. */
    fun previous(row: WorkoutRow, all: List<WorkoutRow>): List<WorkoutRow> {
        val sport = WorkoutEditing.displaySport(row.sport)
        return all.filter { it.startTs < row.startTs && WorkoutEditing.displaySport(it.sport) == sport }
            .sortedByDescending { it.startTs }.take(LAST)
    }

    fun value(row: WorkoutRow, measure: SessionMeasure): Double? = when (measure) {
        SessionMeasure.DURATION -> TrainingLog.seconds(row)
        SessionMeasure.DISTANCE -> row.distanceM
        SessionMeasure.PACE -> row.distanceM?.takeIf { it > 0 }?.let { RouteMath.paceSecPerKm(it, TrainingLog.seconds(row)) }
        SessionMeasure.AVG_HR -> row.avgHr?.toDouble()
        SessionMeasure.EFFORT -> row.strain
        SessionMeasure.ENERGY -> row.energyKcal
    }?.takeIf { it > 0 }

    /** Only figures this session has and at least two earlier ones have too: one session is not a pattern. */
    fun against(row: WorkoutRow, previous: List<WorkoutRow>): List<SessionAgainst> = SessionMeasure.entries.mapNotNull { m ->
        val mine = value(row, m) ?: return@mapNotNull null
        val theirs = previous.mapNotNull { value(it, m) }
        if (theirs.size < 2) null else SessionAgainst(m, mine, theirs.average(), theirs.size)
    }
}
