package fitness.insights.engine

import java.time.LocalDate

/** Which side of its normal an outcome is checked for. */
enum class Direction { BELOW, ABOVE }

/**
 * One kind's record (spec, "Scorekeeping"; D-053): of the [flagged] days, [followed] were followed within 1 to 2
 * days by the outcome beyond its normal; [baseRate] is how often that happened after any day checked.
 */
data class Record(val flagged: Int, val followed: Int, val days: Int, val baseRate: Double?) {
    val rate: Double? get() = if (flagged == 0) null else followed.toDouble() / flagged

    /** No better than the base rate after [Scorekeeping.MIN_FLAGS] flags (spec). */
    val unreliable: Boolean get() = flagged >= Scorekeeping.MIN_FLAGS && baseRate != null && rate!! <= baseRate
}

data class FlagRecord(val kind: FlagKind, val record: Record)

/**
 * A next-day effect as the history up to [Scores.holdoutFrom] showed it, checked on the days since: on each yes
 * day, did the outcome land beyond its normal on the predicted side within 1 to 2 days.
 */
data class PredictionRecord(val effect: Effect, val record: Record, val stillShown: Boolean)

data class Scores(
    val flags: List<FlagRecord>,
    val predictions: List<PredictionRecord>,
    /** The first day the flags are checked from, and the first held-out day for the predictions. */
    val flagsFrom: LocalDate?,
    val holdoutFrom: LocalDate?,
) {
    fun flag(kind: FlagKind): FlagRecord? = flags.firstOrNull { it.kind == kind }

    companion object {
        val EMPTY = Scores(emptyList(), emptyList(), null, null)
    }
}

/**
 * Scorekeeping (spec, "Scorekeeping"; D-053). Flags only ever look back, so each day of the last year is replayed
 * with the flags as they stand and checked against the next 1 to 2 mornings' recovery. The next-day effects are
 * checked out of sample: the effects found in the history up to [HOLDOUT_DAYS] ago, checked on the days since,
 * so a record cannot rest on the days that found it. Pure Kotlin.
 */
object Scorekeeping {
    const val FLAG_DAYS = 365
    const val HOLDOUT_DAYS = 90

    /** After this many flags a kind no better than the base rate is marked unreliable (spec). */
    const val MIN_FLAGS = 20

    /** A value is beyond normal at half an SD from the mean of the 30 days before, the smallest change that counts. */
    const val NORMAL_DAYS = 30
    const val NORMAL_MIN = 14
    const val NORMAL_SD = 0.5
    val AHEAD = 1..2

    fun of(days: List<DayLog>, today: LocalDate, proteinTargetG: Int?, holdsWeight: Boolean, current: EffectsReport): Scores {
        val sorted = days.filter { !it.date.isAfter(today) }.sortedBy { it.date }
        if (sorted.isEmpty()) return Scores.EMPTY
        val flagsFrom = maxOf(sorted.first().date, today.minusDays(FLAG_DAYS - 1L))
        val holdoutFrom = today.minusDays(HOLDOUT_DAYS - 1L)
        return Scores(flags(sorted, today, flagsFrom, proteinTargetG, holdsWeight), predictions(sorted, today, holdoutFrom, current), flagsFrom, holdoutFrom)
    }

    /** Each kind raised at least once since [from], in [FlagKind] order, checked against the next mornings' recovery. */
    fun flags(days: List<DayLog>, today: LocalDate, from: LocalDate, proteinTargetG: Int?, holdsWeight: Boolean): List<FlagRecord> {
        val sorted = days.sortedBy { it.date }
        val recovery = sorted.mapNotNull { d -> Outcome.RECOVERY.read(d)?.let { d.date to it } }.toMap()
        val raised = HashMap<FlagKind, MutableSet<LocalDate>>()
        val checked = ArrayList<LocalDate>()
        // The report's own window as it stood on each day, slid along rather than filtered anew.
        var low = 0
        var high = 0
        var day = from
        while (!day.isAfter(today)) {
            val windowStart = day.minusDays(InsightsEngine.WINDOW_DAYS - 1)
            while (high < sorted.size && !sorted[high].date.isAfter(day)) high++
            while (low < high && sorted[low].date.isBefore(windowStart)) low++
            Flags.of(sorted.subList(low, high), day, proteinTargetG, holdsWeight).forEach { raised.getOrPut(it.kind) { HashSet() } += day }
            checked += day
            day = day.plusDays(1)
        }
        return FlagKind.entries.filter { raised[it].orEmpty().isNotEmpty() }
            .map { FlagRecord(it, record(recovery, checked, raised.getValue(it), Direction.BELOW)) }
    }

    /** The yes or no effects at a lag of 1 or 2 found up to the day before [holdoutFrom], checked on the days since. */
    fun predictions(days: List<DayLog>, today: LocalDate, holdoutFrom: LocalDate, current: EffectsReport): List<PredictionRecord> {
        val earlier = Effects.of(days, holdoutFrom.minusDays(1)).findings.filter { it.cause.kind.binary && it.lag >= 1 }
        if (earlier.isEmpty()) return emptyList()
        val held = days.filter { !it.date.isBefore(holdoutFrom) && !it.date.isAfter(today) }
        return earlier.map { e ->
            val values = days.mapNotNull { d -> e.outcome.read(d)?.let { d.date to it } }.toMap()
            val answered = held.filter { Effects.causeValue(e.cause, it, null, emptyMap()) != null }
            val yes = answered.filter { Effects.causeValue(e.cause, it, null, emptyMap()) == 1.0 }.map { it.date }.toSet()
            val direction = if (e.estimate < 0) Direction.BELOW else Direction.ABOVE
            val shown = current.findings.any { it.cause.id == e.cause.id && it.outcome == e.outcome && it.lag == e.lag }
            PredictionRecord(e, record(values, answered.map { it.date }, yes, direction), shown)
        }
    }

    /** Over [days], how often a day was followed beyond normal, overall and on the [triggered] days. */
    fun record(values: Map<LocalDate, Double>, days: List<LocalDate>, triggered: Set<LocalDate>, direction: Direction): Record {
        var judged = 0
        var base = 0
        var flagged = 0
        var followed = 0
        for (d in days) {
            val f = followed(values, d, direction) ?: continue
            judged++
            if (f) base++
            if (d in triggered) {
                flagged++
                if (f) followed++
            }
        }
        return Record(flagged, followed, judged, if (judged == 0) null else base.toDouble() / judged)
    }

    /** Beyond normal on day 1 or 2 after [date]; null when neither can be judged yet. */
    fun followed(values: Map<LocalDate, Double>, date: LocalDate, direction: Direction): Boolean? {
        val judged = AHEAD.mapNotNull { beyond(values, date.plusDays(it.toLong()), direction) }
        return if (judged.isEmpty()) null else judged.any { it }
    }

    /** At least half an SD under (or over) the mean of the 30 days before [date]; null without 14 of them. */
    fun beyond(values: Map<LocalDate, Double>, date: LocalDate, direction: Direction): Boolean? {
        val value = values[date] ?: return null
        val prior = (1..NORMAL_DAYS).mapNotNull { values[date.minusDays(it.toLong())] }
        if (prior.size < NORMAL_MIN) return null
        val mean = prior.average()
        val sd = Effects.sd(prior.toDoubleArray())
        return if (direction == Direction.BELOW) value < mean - NORMAL_SD * sd else value > mean + NORMAL_SD * sd
    }
}
