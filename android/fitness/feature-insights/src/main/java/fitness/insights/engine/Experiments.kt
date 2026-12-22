package fitness.insights.engine

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The questions an experiment can test (spec, "Experiments"; D-053), each with the outcome it suggests. A is
 * doing it, B is the usual.
 */
enum class ExperimentQuestion(val suggested: Outcome) {
    LAST_MEAL_BY_20(Outcome.SLEEP_EFFICIENCY),
    NO_CAFFEINE_AFTER_14(Outcome.SLEEP_EFFICIENCY),
    NO_ALCOHOL(Outcome.RECOVERY),
    IN_BED_BY_23(Outcome.RECOVERY),
    NO_SCREENS_LAST_HOUR(Outcome.SLEEP_EFFICIENCY),
}

enum class Arm { A, B }

/**
 * One experiment: [arms] holds one arm per 7-day block from [start]; [marks] whether each day was kept, true or
 * false, absent until the user says. [endedOn] is set when the user ends it before its last block.
 */
data class Experiment(
    val question: ExperimentQuestion,
    val outcome: Outcome,
    val start: LocalDate,
    val arms: List<Arm>,
    val marks: Map<LocalDate, Boolean> = emptyMap(),
    val endedOn: LocalDate? = null,
) {
    val weeks: Int get() = arms.size

    /** The last planned day. */
    val end: LocalDate get() = start.plusDays(Experiments.BLOCK_DAYS * weeks - 1L)

    /** The last day that counts: the planned end, or the day before the user ended it. */
    val lastDay: LocalDate get() = endedOn?.minusDays(1)?.takeIf { it.isBefore(end) } ?: end

    fun arm(date: LocalDate): Arm? {
        if (date.isBefore(start) || date.isAfter(lastDay)) return null
        return arms.getOrNull((ChronoUnit.DAYS.between(start, date) / Experiments.BLOCK_DAYS).toInt())
    }

    /** 1-based week on [date], or null outside the experiment. */
    fun week(date: LocalDate): Int? = if (arm(date) == null) null else (ChronoUnit.DAYS.between(start, date) / Experiments.BLOCK_DAYS).toInt() + 1

    fun finished(today: LocalDate): Boolean = endedOn != null || today.isAfter(end)

    fun kept(arm: Arm): Int = marks.count { (d, kept) -> kept && arm(d) == arm }

    fun mark(date: LocalDate, kept: Boolean): Experiment = if (arm(date) == null) this else copy(marks = marks + (date to kept))
}

/** The result: mean outcome on kept A days minus kept B days, with a 90 % range; null figures until both have days. */
data class ExperimentResult(
    val experiment: Experiment,
    val aDays: Int,
    val bDays: Int,
    val difference: Double?,
    val low: Double?,
    val high: Double?,
) {
    val enough: Boolean get() = difference != null
}

/**
 * Experiments (spec, "Experiments"; D-053): 7-day blocks of A and B over 4 or 6 weeks, in random order but
 * balanced in pairs, so a slow drift over the weeks cannot pass for an effect. Pure Kotlin.
 */
object Experiments {
    const val BLOCK_DAYS = 7
    val WEEKS = listOf(4, 6)

    /** Kept days each arm needs, with an outcome, before a result shows. */
    const val MIN_KEPT_DAYS = 5

    /** Each two weeks one A and one B, in random order. */
    fun plan(question: ExperimentQuestion, outcome: Outcome, start: LocalDate, weeks: Int, random: Random): Experiment {
        require(weeks in WEEKS)
        val arms = (1..weeks / 2).flatMap { if (random.nextBoolean()) listOf(Arm.A, Arm.B) else listOf(Arm.B, Arm.A) }
        return Experiment(question, outcome, start, arms)
    }

    /**
     * Strap outcomes are read on the next date, the night after the day and the morning it ends in; mood the same
     * day. [values] is the outcome by date, HRV as ln RMSSD.
     */
    fun lag(outcome: Outcome): Long = if (outcome.fromStrap) 1L else 0L

    fun result(experiment: Experiment, values: Map<LocalDate, Double>): ExperimentResult {
        fun of(arm: Arm) = experiment.marks.filter { (d, kept) -> kept && experiment.arm(d) == arm }.keys.sorted()
            .mapNotNull { values[it.plusDays(lag(experiment.outcome))] }
        val a = of(Arm.A)
        val b = of(Arm.B)
        if (a.size < MIN_KEPT_DAYS || b.size < MIN_KEPT_DAYS) return ExperimentResult(experiment, a.size, b.size, null, null, null)
        val (diff, half) = welch(a, b)
        return ExperimentResult(experiment, a.size, b.size, diff, diff - half, diff + half)
    }

    /**
     * Welch's difference of means and the half-width of its 90 % range. It reads the days as independent, which
     * neighbouring days are not quite; the balanced blocks keep a drift out of the difference, not out of the range.
     */
    fun welch(a: List<Double>, b: List<Double>): Pair<Double, Double> {
        val va = Effects.sd(a.toDoubleArray()).let { it * it } / a.size
        val vb = Effects.sd(b.toDoubleArray()).let { it * it } / b.size
        val se = sqrt(va + vb)
        val df = if (se == 0.0) (a.size + b.size - 2).toDouble() else (va + vb) * (va + vb) / (va * va / (a.size - 1) + vb * vb / (b.size - 1))
        return (a.average() - b.average()) to StudentT.quantile(0.10, df) * se
    }

    /** "v1;QUESTION;OUTCOME;start;ABBA;end-or-dash;date=1,date=0": what the store keeps. */
    fun encode(e: Experiment): String = listOf(
        "v1", e.question.name, e.outcome.name, e.start.toString(), e.arms.joinToString("") { it.name },
        e.endedOn?.toString() ?: "-",
        e.marks.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${if (it.value) 1 else 0}" },
    ).joinToString(";")

    /** Null for anything this version did not write. */
    fun decode(text: String?): Experiment? = runCatching {
        val parts = text?.split(";") ?: return null
        if (parts.size != 7 || parts[0] != "v1") return null
        Experiment(
            question = ExperimentQuestion.valueOf(parts[1]),
            outcome = Outcome.valueOf(parts[2]),
            start = LocalDate.parse(parts[3]),
            arms = parts[4].map { Arm.valueOf(it.toString()) },
            endedOn = parts[5].takeIf { it != "-" }?.let(LocalDate::parse),
            marks = parts[6].split(",").filter { it.isNotEmpty() }.associate { m ->
                val (d, k) = m.split("=")
                LocalDate.parse(d) to (k == "1")
            },
        ).takeIf { it.arms.size in WEEKS }
    }.getOrNull()
}
