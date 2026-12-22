package fitness.gym.logic

import java.time.LocalDate

/** A body measurement other than weight, in centimetres (spec, "Body tracking"; D-040). */
enum class MeasurementKind(
    /** Stored in the database; never change it. */
    val key: String,
    /** Measured every week (the spec's waist); the others are optional, whenever the user likes. */
    val weekly: Boolean = false,
) {
    WAIST("waist", weekly = true),
    NECK("neck"),
    CHEST("chest"),
    HIPS("hips"),
    ARM("arm"),
    THIGH("thigh"),
    ;

    companion object {
        fun of(key: String): MeasurementKind? = entries.firstOrNull { it.key == key }
    }
}

/** One weigh-in; at most one per day. */
data class WeighIn(val date: LocalDate, val kg: Double)

data class Measurement(val date: LocalDate, val kind: MeasurementKind, val cm: Double)

/** A progress photo; the picture is the file [fileName] in the app's private photo folder. */
data class ProgressPhoto(val id: Long, val date: LocalDate, val takenAt: Long, val fileName: String)

/** The 7-day average on [date]: the mean of the weigh-ins in the seven days ending on it, and how many there were. */
data class WeightAverage(val date: LocalDate, val kg: Double, val weighIns: Int)

/** How the 7-day average moved from one date to a later one. */
data class WeightChange(val from: WeightAverage, val to: WeightAverage) {
    val kg: Double get() = to.kg - from.kg

    /** The change as a share of the earlier average: 0.01 is 1 %. */
    val fraction: Double get() = kg / from.kg
}

/** One day of body data as the daily log reads it (spec, DayLog "Body weight, 7-day average"). */
data class BodyDay(
    val date: LocalDate,
    /** That day's weigh-in, null when there was none. */
    val weightKg: Double?,
    /** The 7-day average on that day, null when the week has no weigh-in. */
    val average7Kg: Double?,
)

/**
 * Body-weight averages and when the next measurement or photo is due. Pure Kotlin, no Android types.
 *
 * The 7-day average is the mean of the weigh-ins in the seven days ending on a date, today included; days
 * without a weigh-in are left out, not counted as zero. The Body screen, the daily log and the weight flag all
 * read it from here, so they cannot disagree.
 */
object BodyTrends {
    const val AVERAGE_DAYS = 7

    /** The span the change is measured over, on the screen and for the weight flag (spec: two weeks). */
    const val CHANGE_DAYS = 14

    /** A week's average needs this many weigh-ins before it is compared with another week (D-040). */
    const val MIN_WEIGH_INS_TO_COMPARE = 3

    /** What the entry fields accept. */
    val WEIGHT_RANGE_KG = 20.0..400.0
    val LENGTH_RANGE_CM = 10.0..300.0

    fun average7(weighIns: List<WeighIn>, date: LocalDate): WeightAverage? {
        val from = date.minusDays(AVERAGE_DAYS - 1L)
        val week = weighIns.filter { !it.date.isBefore(from) && !it.date.isAfter(date) }
        if (week.isEmpty()) return null
        return WeightAverage(date, week.sumOf { it.kg } / week.size, week.size)
    }

    /** The 7-day average on every day from [from] to [to] whose week has a weigh-in, oldest first. */
    fun averageSeries(weighIns: List<WeighIn>, from: LocalDate, to: LocalDate): List<WeightAverage> =
        dates(from, to).mapNotNull { average7(weighIns, it) }

    /**
     * The change of the 7-day average over the [days] days up to [date]. Null unless both weeks have at least
     * [MIN_WEIGH_INS_TO_COMPARE] weigh-ins: two weigh-ins a week apart say more about water than about weight.
     */
    fun change(weighIns: List<WeighIn>, date: LocalDate, days: Int = CHANGE_DAYS): WeightChange? {
        val now = average7(weighIns, date)?.takeIf { it.weighIns >= MIN_WEIGH_INS_TO_COMPARE } ?: return null
        val then = average7(weighIns, date.minusDays(days.toLong()))
            ?.takeIf { it.weighIns >= MIN_WEIGH_INS_TO_COMPARE && it.kg > 0 } ?: return null
        return WeightChange(then, now)
    }

    /** One [BodyDay] per date from [from] to [to], oldest first, days without data too. */
    fun days(weighIns: List<WeighIn>, from: LocalDate, to: LocalDate): List<BodyDay> {
        val byDate = weighIns.associateBy { it.date }
        return dates(from, to).map { BodyDay(it, byDate[it]?.kg, average7(weighIns, it)?.kg) }
    }

    /** The latest measurement of each kind. */
    fun latest(measurements: List<Measurement>): Map<MeasurementKind, Measurement> =
        measurements.groupBy { it.kind }.mapValues { (_, list) -> list.maxBy { it.date } }

    /** The date the weekly waist measurement is next due: a week after the last one, [today] when there is none. */
    fun waistDue(measurements: List<Measurement>, today: LocalDate): LocalDate =
        measurements.filter { it.kind == MeasurementKind.WAIST }.maxOfOrNull { it.date }?.plusWeeks(1) ?: today

    /** The date the monthly photo is next due: a month after the last one, [today] when there is none. */
    fun photoDue(photos: List<ProgressPhoto>, today: LocalDate): LocalDate =
        photos.maxOfOrNull { it.date }?.plusMonths(1) ?: today

    /** A typed weight or length within [range], comma or point as the decimal separator; null otherwise. */
    fun parse(text: String, range: ClosedFloatingPointRange<Double>): Double? =
        NumberInput.parseWeightKg(text)?.takeIf { it in range }

    private fun dates(from: LocalDate, to: LocalDate): List<LocalDate> =
        generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.toList()
}

/** One main lift's best estimated 1RM per session, oldest first. */
data class LiftSeries(val exerciseId: String, val points: List<Pair<LocalDate, Double>>) {
    val first: Double get() = points.first().second
    val latest: Double get() = points.last().second
    val best: Double get() = points.maxOf { it.second }
}

/**
 * Strength trends (spec): the best estimated 1RM of each main lift per training day, by Epley from sets of 10
 * reps or fewer ([TrainingDays.e1rm]). Main lifts are the compound exercises, as in the daily log.
 */
object StrengthTrends {
    /** A trend needs this many sessions of the lift. */
    const val MIN_SESSIONS = 2

    /** Lifts with at least [MIN_SESSIONS] sessions on or after [from], the most trained first, then by id. */
    fun series(days: List<TrainingDay>, from: LocalDate? = null): List<LiftSeries> =
        days.asSequence()
            .filter { from == null || !it.date.isBefore(from) }
            .sortedBy { it.date }
            .flatMap { day -> day.topE1rmByExercise.map { (id, e1rm) -> Triple(id, day.date, e1rm) } }
            .groupBy({ it.first }, { it.second to it.third })
            .filterValues { it.size >= MIN_SESSIONS }
            .map { (id, points) -> LiftSeries(id, points) }
            .sortedWith(compareByDescending<LiftSeries> { it.points.size }.thenBy { it.exerciseId })
}
