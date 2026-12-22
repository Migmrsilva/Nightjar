package fitness.insights.ui

import fitness.gym.library.Muscle
import fitness.insights.engine.DayLog
import fitness.insights.engine.Flag
import fitness.insights.engine.FlagKind
import fitness.insights.engine.InsightsEngine
import fitness.insights.engine.InsightsReport
import fitness.insights.engine.Metric
import fitness.insights.engine.WeekSummary
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * The week as plain text (docs/DECISIONS.md, D-046): what the weekly AI summary reads and what "Copy for
 * Claude" copies, so both see the same week. The last seven days one line each, then the week's training, the
 * 7-day averages against the 30-day normal, strength, the effects that stand out and today's flags.
 *
 * English with plain decimals, whatever the phone's language: a model reads it, and the summary prompt is in
 * English. Only figures the insights screen already shows go in; no name, no account. Pure, so it is tested
 * without Android.
 */
object WeekDigest {
    /** Lifts listed at most, the most-trained first. */
    const val MAX_LIFTS = 8

    /** Effects listed at most, the surest first (D-054). */
    const val MAX_EFFECTS = 8

    /** [names] maps exercise ids to the names the user sees. */
    fun of(report: InsightsReport, names: Map<String, String> = emptyMap()): String = buildString {
        val today = report.today
        val from = today.minusDays(6)
        appendLine("Week: ${date(from)} to ${date(today)} (today). Strap figures are for the night ending that morning; training and food are for that day.")
        appendLine()
        appendLine("Day by day:")
        val byDate = report.days.associateBy { it.date }
        var day = from
        while (!day.isAfter(today)) {
            appendLine("- ${date(day)}: ${dayLine(byDate[day], day == today)}")
            day = day.plusDays(1)
        }
        appendLine()
        training(report.week)
        appendLine()
        averages(report)
        report.proteinTargetG?.let { appendLine("Protein target: $it g a day.") }
        if (report.lifts.isNotEmpty()) {
            appendLine()
            appendLine("Strength, best estimated 1-rep max, first and latest in the last ${InsightsEngine.WINDOW_DAYS} days:")
            report.lifts.take(MAX_LIFTS).forEach { lift ->
                val name = names[lift.exerciseId] ?: lift.exerciseId.replace('_', ' ')
                val trend = lift.slopeKgPerMonth?.let { ", trend ${n(it, 1, signed = true)} kg a month" }.orEmpty()
                appendLine("- $name: ${n(lift.first, 1)} kg to ${n(lift.latest, 1)} kg (${n(lift.change, 1, signed = true)} kg, ${lift.sessions} sessions$trend)")
            }
        }
        effects(report)
        appendLine()
        if (report.flags.isEmpty()) {
            appendLine("Flags today: none.")
        } else {
            appendLine("Flags today:")
            report.flags.forEach { f ->
                val record = report.scores.flag(f.kind)?.record?.takeIf { it.flagged > 0 }?.let { r ->
                    val usually = Math.round((r.baseRate ?: 0.0) * 10)
                    val unreliable = if (r.unreliable) "; marked unreliable: no better than usual" else ""
                    " (over the last year this flag was followed by a below-normal recovery within 2 days on " +
                        "${r.followed} of ${r.flagged} days, usually $usually in 10$unreliable)"
                }.orEmpty()
                appendLine("- ${flag(f)}$record")
            }
        }
    }.trimEnd()

    private fun StringBuilder.training(week: WeekSummary) {
        if (week.workouts == 0) {
            appendLine("Training this week: none logged.")
            return
        }
        val parts = mutableListOf(
            "${week.workouts} ${if (week.workouts == 1) "workout" else "workouts"}",
            "${week.workingSets} working sets",
            "${n(week.volumeKg, 0)} kg lifted",
        )
        if (week.intervalSessions > 0) parts += "${week.intervalSessions} interval sessions with ${n(week.intervalHardMinutes, 0)} hard minutes"
        week.averageRir?.let { parts += "average ${n(it, 1)} reps in reserve" }
        appendLine("Training this week: ${parts.joinToString(", ")}.")
        if (week.sessions > 0) {
            val load = mutableListOf("session load (effort x minutes) ${n(week.sessionLoad, 0)}, ${week.ratedSessions} of ${week.sessions} sessions rated by the person")
            week.trimp?.let { load += "heart-rate load (TRIMP) ${n(it, 0)} over ${week.trimpSessions} sessions" }
            week.loadRatio?.let { load += "acute to chronic load ratio ${n(it, 2)} (7-day against 28-day average)" }
            appendLine("Load: ${load.joinToString("; ")}.")
        }
        val muscles = Muscle.entries.filter { (week.hardSetsByMuscle[it] ?: 0) > 0 }
        if (muscles.isNotEmpty()) {
            val target = WeekSummary.TARGET_SETS
            appendLine(
                "Hard sets per muscle, at 4 reps in reserve or fewer (aim ${target.first} to ${target.last} a week): " +
                    muscles.joinToString(", ") { "${muscleName(it)} ${week.hardSetsByMuscle.getValue(it)}" } + ".",
            )
        }
    }

    private fun StringBuilder.averages(report: InsightsReport) {
        val shown = report.baselines.filter { it.avg7 != null }
        if (shown.isEmpty()) {
            appendLine("7-day averages: no data.")
            return
        }
        appendLine("7-day average against the 30-day normal (food up to yesterday, the last full day):")
        shown.forEach { b ->
            val normal = if (b.normalReady) "normal ${value(b.metric, b.normal30!!)}" else "not enough days for a normal yet"
            appendLine("- ${label(b.metric)}: ${value(b.metric, b.avg7!!)} ($normal)")
        }
    }

    internal fun dayLine(log: DayLog?, isToday: Boolean): String {
        val parts = mutableListOf<String>()
        val strap = log?.strap
        val strapParts = buildList {
            strap?.recovery?.let { add("recovery ${n(it, 0)}%") }
            strap?.hrvRmssdMs?.let { add("HRV ${n(it, 0)} ms") }
            strap?.restingHr?.let { add("resting HR $it bpm") }
            strap?.sleepDurationMin?.let { min ->
                val efficiency = strap.sleepEfficiencyPct?.let { " at ${n(it, 0)}% efficiency" }.orEmpty()
                add("sleep ${n(min / 60.0, 1)} h$efficiency")
            }
            strap?.strain?.let { add("strain ${n(it, 1)}") }
            strap?.steps?.let { add("$it steps") }
        }
        parts += if (strapParts.isEmpty()) "no strap data" else strapParts.joinToString(", ")
        val training = log?.training
        parts += if (log != null && log.trained && training != null) {
            buildList {
                if (training.workingSets > 0) add("trained ${training.workingSets} working sets, ${n(training.volumeKg, 0)} kg")
                if (training.intervalHardMinutes > 0) add("${n(training.intervalHardMinutes, 0)} hard interval minutes")
                training.averageRir?.let { add("${n(it, 1)} reps in reserve") }
            }.joinToString(", ")
        } else {
            "rest day"
        }
        val food = log?.food
        parts += if (log != null && log.foodLogged && food != null) {
            val notes = listOfNotNull(
                "includes estimates".takeIf { food.hasEstimate },
                "so far".takeIf { isToday },
                "day not marked complete".takeIf { !isToday && !food.complete },
            )
            "ate ${n(food.kcal, 0)} kcal, ${n(food.proteinG, 0)} g protein, ${n(food.carbsG, 0)} g carbs, ${n(food.fatG, 0)} g fat" +
                if (notes.isEmpty()) "" else " (${notes.joinToString(", ")})"
        } else {
            "no food logged"
        }
        log?.body?.weightKg?.let { parts += "weighed ${n(it, 1)} kg" }
        return parts.joinToString("; ")
    }

    internal fun flag(flag: Flag): String {
        fun v(metric: Metric, value: Double?) = value?.let { value(metric, it) } ?: "?"
        return when (flag.kind) {
            FlagKind.RED_STREAK -> "${flag.days ?: 3} red recoveries in a row"
            FlagKind.SHORT_SLEEP ->
                "under 6 h of sleep two nights running (${v(Metric.SLEEP_HOURS, flag.value)} last night, ${v(Metric.SLEEP_HOURS, flag.reference)} the night before)"
            FlagKind.RESP_RATE_UP ->
                "breathing rate up: ${v(Metric.RESP_RATE, flag.value)} last night against a 60-day normal of ${v(Metric.RESP_RATE, flag.reference)}"
            FlagKind.RESTING_HR_UP ->
                "resting heart rate up: ${v(Metric.RESTING_HR, flag.value)} this morning against a 60-day normal of ${v(Metric.RESTING_HR, flag.reference)}"
            FlagKind.HRV_DOWN ->
                "HRV below normal this week: 7-day average ${v(Metric.HRV, flag.value)} against a 60-day normal of ${v(Metric.HRV, flag.reference)}"
            FlagKind.PROTEIN_LOW ->
                "protein under target ${flag.days ?: 3} days running: averaged ${v(Metric.PROTEIN, flag.value)} against a target of ${v(Metric.PROTEIN, flag.reference)}"
            FlagKind.WEIGHT_DRIFT -> {
                val up = (flag.value ?: 0.0) >= (flag.reference ?: 0.0)
                "weight going ${if (up) "up" else "down"} while the goal is to hold it: 7-day average from " +
                    "${v(Metric.WEIGHT, flag.reference)} to ${v(Metric.WEIGHT, flag.value)} in ${flag.days ?: 14} days"
            }
        }
    }

    /** The effects with their ranges (D-052): computed here, only explained by the model (spec). */
    private fun StringBuilder.effects(report: InsightsReport) {
        val effects = report.effects
        if (effects.findings.isEmpty() && effects.unclear.isEmpty()) return
        appendLine()
        appendLine("Effects over this person's whole history (linked with, not caused by; 90% ranges; false findings held under 10%):")
        if (effects.findings.isEmpty()) appendLine("- none stand out yet")
        // The surest first; a long list would bury them and slow the model on the phone.
        effects.findings.take(MAX_EFFECTS).forEach { e ->
            val days = if (e.withDays != null && e.withoutDays != null) "${e.withDays} yes days, ${e.withoutDays} no days" else "${e.days} days"
            val estimates = if (e.mostlyEstimates) ", mostly AI or restaurant estimates" else ""
            val confidence = e.confidence?.name?.lowercase() ?: "low"
            appendLine("- ${EffectWords.englishCause(e.cause)}: ${EffectWords.english(e) { v, d -> n(v, d) }}; $confidence confidence, $days$estimates")
        }
        if (effects.findings.size > MAX_EFFECTS) appendLine("- and ${effects.findings.size - MAX_EFFECTS} less sure ones")
        if (effects.unclear.isNotEmpty()) {
            appendLine("Not enough evidence yet: ${effects.unclear.joinToString(", ") { EffectWords.englishCause(it) }}.")
        }
    }

    internal fun label(metric: Metric): String = when (metric) {
        Metric.RECOVERY -> "Recovery"
        Metric.HRV -> "HRV"
        Metric.RESTING_HR -> "Resting heart rate"
        Metric.SLEEP_HOURS -> "Sleep"
        Metric.DEEP_SLEEP_HOURS -> "Deep sleep"
        Metric.REM_SLEEP_HOURS -> "REM sleep"
        Metric.SLEEP_EFFICIENCY -> "Sleep efficiency"
        Metric.RESP_RATE -> "Breathing rate during sleep"
        Metric.SPO2 -> "Blood oxygen during sleep"
        Metric.SKIN_TEMP_DEV -> "Skin temperature against the strap's baseline"
        Metric.STRAIN -> "Day strain (0 to 21)"
        Metric.STEPS -> "Steps"
        Metric.CALORIES -> "Calories eaten"
        Metric.PROTEIN -> "Protein eaten"
        Metric.WEIGHT -> "Body weight"
    }

    internal fun value(metric: Metric, value: Double): String {
        val text = n(value, InsightsFormat.decimals(metric), signed = metric == Metric.SKIN_TEMP_DEV)
        return when (metric) {
            Metric.RECOVERY, Metric.SLEEP_EFFICIENCY, Metric.SPO2 -> "$text%"
            Metric.HRV -> "$text ms"
            Metric.RESTING_HR -> "$text bpm"
            Metric.SLEEP_HOURS, Metric.DEEP_SLEEP_HOURS, Metric.REM_SLEEP_HOURS -> "$text h"
            Metric.RESP_RATE -> "$text breaths/min"
            Metric.SKIN_TEMP_DEV -> "$text °C"
            Metric.STRAIN, Metric.STEPS -> text
            Metric.CALORIES -> "$text kcal"
            Metric.PROTEIN -> "$text g"
            Metric.WEIGHT -> "$text kg"
        }
    }

    private fun muscleName(muscle: Muscle): String = muscle.name.lowercase(Locale.ROOT).replace('_', ' ')

    private fun date(day: LocalDate): String =
        "${day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)} ${day.dayOfMonth} " +
            day.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)

    /** Plain decimals with a point and no grouping, the same on every phone. */
    private fun n(value: Double, decimals: Int, signed: Boolean = false): String =
        InsightsFormat.number(value, decimals, Locale.ROOT, signed).replace(",", "")
}
