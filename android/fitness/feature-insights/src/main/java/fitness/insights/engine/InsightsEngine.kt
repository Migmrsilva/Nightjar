package fitness.insights.engine

import fitness.daylog.RecoveryZone
import fitness.gym.library.Muscle
import fitness.gym.logic.TrainingLoad
import java.time.LocalDate

/** The last seven days of training, today included. */
data class WeekSummary(
    /** Days with working sets or hard intervals. */
    val workouts: Int,
    val workingSets: Int,
    val volumeKg: Double,
    val intervalSessions: Int,
    val intervalHardMinutes: Double,
    /** Over the days that recorded it, weighted by their working sets; null when none did. */
    val averageRir: Double?,
    val setsByMuscle: Map<Muscle, Int>,
    /** Working sets at 4 reps in reserve or fewer, or with none logged (D-051). */
    val hardSets: Int = 0,
    val hardSetsByMuscle: Map<Muscle, Int> = emptyMap(),
    /** Session RPE load over the week (D-051). */
    val sessionLoad: Double = 0.0,
    /** Finished sessions, and how many of them the user rated. */
    val sessions: Int = 0,
    val ratedSessions: Int = 0,
    /** Banister's heart-rate load over the sessions the strap covered; null when it covered none. */
    val trimp: Double? = null,
    /** Sessions with a heart-rate load. */
    val trimpSessions: Int = 0,
    /** Today's acute to chronic load ratio; null before 28 days of sessions (D-051). */
    val loadRatio: Double? = null,
) {
    companion object {
        /** The weekly sets per muscle the program builder aims for (D-027). */
        val TARGET_SETS = 10..20
    }
}

/** A main lift's estimated 1RM, first and latest in the window, and its robust trend (D-051). */
data class LiftTrend(
    val exerciseId: String,
    val first: Double,
    val latest: Double,
    val firstDate: LocalDate,
    val latestDate: LocalDate,
    val sessions: Int,
    /** Theil-Sen slope over the window in kg a month; null under [InsightsEngine.MIN_TREND_SESSIONS] sessions. */
    val slopeKgPerMonth: Double? = null,
    /** Each session's estimate, oldest first: what the screen's small line draws. */
    val history: List<Double> = emptyList(),
) {
    val change: Double get() = latest - first
}

/** Everything the insights screen and the daily notification show, for one day. */
data class InsightsReport(
    val today: LocalDate,
    val zone: RecoveryZone?,
    val baselines: List<Baseline>,
    val flags: List<Flag>,
    val week: WeekSummary,
    val lifts: List<LiftTrend>,
    /** What the whole history links with recovery, HRV, resting heart rate, sleep efficiency and mood (D-052). */
    val effects: EffectsReport = EffectsReport.EMPTY,
    /** Each flag kind's record over the last year and each next-day effect's on held-out days (D-053). */
    val scores: Scores = Scores.EMPTY,
    /** Each outcome by date over the whole history, HRV as ln RMSSD: what an experiment's result reads (D-053). */
    val outcomes: Map<Outcome, Map<LocalDate, Double>> = emptyMap(),
    /** The user's daily protein target, null when none is set. */
    val proteinTargetG: Int? = null,
    /** The last seven days, today included, oldest first: the week's text for the AI review (D-046). */
    val days: List<DayLog> = emptyList(),
    /** The last 14 days where the old and new body-sign rules disagree, for the debug screen (D-050). */
    val flagDifferences: List<Flags.Difference> = emptyList(),
) {
    fun baseline(metric: Metric): Baseline = baselines.first { it.metric == metric }

    /** The day's one notification (spec: at most one a day); null when nothing is flagged. */
    val notification: Flag? get() = Flags.forNotification(flags)
}

/** Turns daily logs into the day's report. Pure Kotlin, no Android types. */
object InsightsEngine {
    /** Days the report's recent parts look at: enough for the 60-day personal normal and its 14-day comparison. */
    const val WINDOW_DAYS = 120L

    /** Days of history read for each report: about three years, so the effects see the whole journal (D-048). */
    const val HISTORY_DAYS = 1096L

    /** Lifts need this many sessions in the window to show a trend. */
    const val MIN_LIFT_SESSIONS = 2

    /** And this many for a slope, so two sessions cannot make a rate. */
    const val MIN_TREND_SESSIONS = 3

    /**
     * [days] may reach back [HISTORY_DAYS]; all but the effects, the scorekeeping and the outcome history read only
     * the last [WINDOW_DAYS] of them. Without [effects] the report leaves those three empty, for a reader such as
     * the daily notification that never shows them.
     */
    fun report(
        days: List<DayLog>,
        today: LocalDate,
        proteinTargetG: Int? = null,
        holdsWeight: Boolean = true,
        effects: Boolean = true,
    ): InsightsReport {
        val windowStart = today.minusDays(WINDOW_DAYS - 1)
        val upToToday = days.filter { !it.date.isAfter(today) && !it.date.isBefore(windowStart) }.sortedBy { it.date }
        val found = if (effects) Effects.of(days, today) else EffectsReport.EMPTY
        return InsightsReport(
            today = today,
            zone = RecoveryZone.of(upToToday.lastOrNull { it.date == today }?.strap?.recovery),
            baselines = Baselines.shown(upToToday, today),
            flags = Flags.of(upToToday, today, proteinTargetG, holdsWeight),
            week = week(upToToday, today),
            lifts = lifts(upToToday),
            effects = found,
            scores = if (effects) Scorekeeping.of(days, today, proteinTargetG, holdsWeight, found) else Scores.EMPTY,
            outcomes = if (effects) outcomes(days, today) else emptyMap(),
            proteinTargetG = proteinTargetG,
            days = upToToday.filter { !it.date.isBefore(today.minusDays(6)) },
            flagDifferences = Flags.differences(upToToday, today),
        )
    }

    fun outcomes(days: List<DayLog>, today: LocalDate): Map<Outcome, Map<LocalDate, Double>> {
        val upToToday = days.filter { !it.date.isAfter(today) }
        return Outcome.entries.associateWith { o -> upToToday.mapNotNull { d -> o.read(d)?.let { d.date to it } }.toMap() }
    }

    fun week(days: List<DayLog>, today: LocalDate): WeekSummary {
        val from = today.minusDays(6)
        val training = days.filter { !it.date.isBefore(from) && !it.date.isAfter(today) }.mapNotNull { it.training }
        val rirWeights = training.filter { it.averageRir != null && it.workingSets > 0 }
        val weight = rirWeights.sumOf { it.workingSets }
        val sessions = training.flatMap { it.sessions }
        val withTrimp = training.filter { it.trimp != null }
        return WeekSummary(
            hardSets = training.sumOf { it.hardSets },
            hardSetsByMuscle = training.flatMap { it.hardSetsByMuscle.entries }
                .groupBy({ it.key }, { it.value })
                .mapValues { (_, v) -> v.sum() },
            sessionLoad = training.sumOf { it.sessionLoad },
            sessions = sessions.size,
            ratedSessions = sessions.count { it.rated },
            trimp = withTrimp.takeIf { it.isNotEmpty() }?.sumOf { it.trimp!! },
            trimpSessions = withTrimp.sumOf { it.sessions.size },
            loadRatio = TrainingLoad.ratio(days.filter { !it.date.isAfter(today) }.mapNotNull { it.training }, today),
            workouts = training.count { it.workingSets > 0 || it.intervalHardMinutes > 0 },
            workingSets = training.sumOf { it.workingSets },
            volumeKg = training.sumOf { it.volumeKg },
            intervalSessions = training.count { it.intervalHardMinutes > 0 },
            intervalHardMinutes = training.sumOf { it.intervalHardMinutes },
            averageRir = if (weight == 0) null else rirWeights.sumOf { it.averageRir!! * it.workingSets } / weight,
            setsByMuscle = training.flatMap { it.setsByMuscle.entries }
                .groupBy({ it.key }, { it.value })
                .mapValues { (_, v) -> v.sum() },
        )
    }

    /** Main lifts with at least [MIN_LIFT_SESSIONS] sessions, the most-trained first. */
    fun lifts(days: List<DayLog>): List<LiftTrend> {
        val byExercise = days.sortedBy { it.date }
            .mapNotNull { it.training }
            .flatMap { day -> day.topE1rmByExercise.map { (id, e1rm) -> id to (day.date to e1rm) } }
            .groupBy({ it.first }, { it.second })
        return byExercise.filterValues { it.size >= MIN_LIFT_SESSIONS }
            .map { (id, points) ->
                val slope = if (points.size >= MIN_TREND_SESSIONS) TheilSen.slopePerDay(points)?.times(TheilSen.DAYS_PER_MONTH) else null
                LiftTrend(id, points.first().second, points.last().second, points.first().first, points.last().first, points.size, slope, points.map { it.second })
            }
            .sortedWith(compareByDescending<LiftTrend> { it.sessions }.thenBy { it.exerciseId })
    }
}
