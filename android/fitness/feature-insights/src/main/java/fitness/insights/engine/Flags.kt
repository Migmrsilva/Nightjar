package fitness.insights.engine

import fitness.daylog.RecoveryRules
import fitness.daylog.RecoveryZone
import fitness.gym.logic.BodyTrends
import fitness.gym.logic.WeighIn
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.exp

/**
 * What an insight flags, in the order one is picked for the day's single notification: the spec's two
 * strap flags first, then the body signs that run above the user's own normal (D-028).
 */
enum class FlagKind {
    /** Three or more red recoveries in a row: suggest a lighter week (spec). */
    RED_STREAK,

    /** Under six hours of sleep two nights running (spec). */
    SHORT_SLEEP,

    /** Breathing rate during sleep 2 SD or more above the user's 60-day normal (D-050). */
    RESP_RATE_UP,

    /** Resting heart rate 2 SD or more above the user's 60-day normal (D-050). */
    RESTING_HR_UP,

    /** The 7-day ln RMSSD average below the 60-day normal band: a trend, not one low night (D-050). */
    HRV_DOWN,

    /**
     * Protein under target on each of the last three complete days, all with food logged (spec). Last in line:
     * a food habit can wait a day behind a sign from the body (D-035).
     */
    PROTEIN_LOW,

    /**
     * The 7-day average weight moved more than 1 % over two weeks while the goal is to hold weight (spec). Last:
     * a two-week trend can wait behind everything else (D-043).
     */
    WEIGHT_DRIFT,
}

/** One flag with the figures its message shows: [value] today (or this week), [reference] the normal. */
data class Flag(
    val kind: FlagKind,
    val value: Double? = null,
    val reference: Double? = null,
    /** For [FlagKind.RED_STREAK] and [FlagKind.PROTEIN_LOW], the days in a row; for [FlagKind.WEIGHT_DRIFT], the span. */
    val days: Int? = null,
    /** For the body signs, the edge [value] crossed: the normal plus 2 SD, or the HRV band's low edge (D-050). */
    val limit: Double? = null,
)

object Flags {
    const val SHORT_SLEEP_HOURS = 6.0

    /** Resting heart rate and breathing rate are flagged this many SDs above their normal (spec). */
    const val SPREAD_K = 2.0

    /** The HRV band's half width in SDs of ln RMSSD: the smallest worthwhile change (Plews, Altini). */
    const val HRV_SWC_K = 0.5

    /** The HRV band also needs this many nights in the last 7, so two readings cannot make a week. */
    const val HRV_MIN_WEEK_NIGHTS = 4

    /** SD floors, so a very steady metric is not flagged for a rise within the strap's own noise (D-050). */
    const val RESTING_HR_SD_FLOOR = 1.5
    const val RESP_RATE_SD_FLOOR = 0.25

    /** The old rules (D-028), kept beside the new ones while they are compared on the debug screen (D-050). */
    const val LEGACY_RESP_RATE_RISE_BPM = 1.0
    const val LEGACY_RESTING_HR_RISE_BPM = 5.0
    const val LEGACY_HRV_DROP_RATIO = 0.85

    /** The old rules' body signs compared with a 30-day normal of this many days first. */
    const val MIN_DAYS_FOR_BODY_SIGNS = 14

    /** Complete days in a row under the protein target before it is flagged (spec). */
    const val PROTEIN_LOW_DAYS = 3

    /** A change of the 7-day average weight beyond this share over [BodyTrends.CHANGE_DAYS] days is flagged (spec: 1 %). */
    const val WEIGHT_DRIFT_SHARE = 0.01

    /**
     * Every flag that holds [today], in [FlagKind] order. [proteinTargetG] is the user's daily protein target,
     * null when none is set (then protein is never flagged). [holdsWeight] is true when the goal is to keep body
     * weight steady; otherwise weight changes are the point and are never flagged (D-043).
     */
    fun of(days: List<DayLog>, today: LocalDate, proteinTargetG: Int? = null, holdsWeight: Boolean = true): List<Flag> {
        val byDate = days.associateBy { it.date }
        val flags = ArrayList<Flag>()

        val zonesNewestFirst = generateSequence(today) { it.minusDays(1) }
            .take(days.size.coerceAtLeast(1))
            .map { RecoveryZone.of(byDate[it]?.strap?.recovery) }
            .toList()
        val streak = RecoveryRules.redStreak(zonesNewestFirst)
        if (streak >= RecoveryRules.RED_DAYS_FOR_LIGHTER_WEEK) flags += Flag(FlagKind.RED_STREAK, days = streak)

        val sleepToday = byDate[today]?.let { Metric.SLEEP_HOURS.read(it) }
        val sleepYesterday = byDate[today.minusDays(1)]?.let { Metric.SLEEP_HOURS.read(it) }
        if (sleepToday != null && sleepYesterday != null && sleepToday < SHORT_SLEEP_HOURS && sleepYesterday < SHORT_SLEEP_HOURS) {
            flags += Flag(FlagKind.SHORT_SLEEP, value = sleepToday, reference = sleepYesterday)
        }

        flags += bodySigns(byDate, today)

        proteinLow(byDate, today, proteinTargetG)?.let { flags += it }
        if (holdsWeight) weightDrift(days, today)?.let { flags += it }
        return flags
    }

    /**
     * The body signs against the user's own 60-day normal (spec, "Personal normal and flags"; D-050), in
     * [FlagKind] order: breathing rate, resting heart rate, HRV.
     */
    fun bodySigns(byDate: Map<LocalDate, DayLog>, today: LocalDate): List<Flag> {
        val flags = ArrayList<Flag>()
        val before = today.minusDays(PersonalNormals.WINDOW_DAYS.toLong())
        spreadSign(byDate, today, before, Metric.RESP_RATE, RESP_RATE_SD_FLOOR)?.let { flags += Flag(FlagKind.RESP_RATE_UP, it.first, it.second, limit = it.third) }
        spreadSign(byDate, today, before, Metric.RESTING_HR, RESTING_HR_SD_FLOOR)?.let { flags += Flag(FlagKind.RESTING_HR_UP, it.first, it.second, limit = it.third) }
        hrvBand(byDate, today)?.let { band ->
            if (band.week < band.low) flags += Flag(FlagKind.HRV_DOWN, exp(band.week), exp(band.normal.mean), limit = exp(band.low))
        }
        return flags
    }

    /**
     * Today's [metric] against the 60 days before today: (today, normal mean, limit) when today is at or above the
     * mean plus [SPREAD_K] SDs, the SD floored at [floor]; null otherwise. Today is left out of its own normal.
     */
    private fun spreadSign(
        byDate: Map<LocalDate, DayLog>,
        today: LocalDate,
        from: LocalDate,
        metric: Metric,
        floor: Double,
    ): Triple<Double, Double, Double>? {
        val value = byDate[today]?.let { metric.read(it) }?.takeIf { it.isFinite() } ?: return null
        val normal = PersonalNormals.of(byDate, from, today.minusDays(1)) { metric.read(it) } ?: return null
        val limit = normal.mean + SPREAD_K * PersonalNormals.spread(normal.sd, floor)
        return if (value >= limit) Triple(value, normal.mean, limit) else null
    }

    /** The HRV week against its band, in ln RMSSD; see [hrvBand]. */
    data class HrvBand(val week: Double, val normal: PersonalNormal, val low: Double, val high: Double)

    /**
     * The 7-night ln RMSSD average, today included, against the normal band of the 60 days ending today: the
     * mean plus and minus [HRV_SWC_K] SDs, as NOOP's own HRVReadiness reads it. Tagged nights are left out of the
     * band but not of the week, which is how the user is now. Null without [HRV_MIN_WEEK_NIGHTS] nights this week
     * or a formed normal.
     */
    fun hrvBand(byDate: Map<LocalDate, DayLog>, today: LocalDate): HrvBand? {
        val week = (0L until 7L).mapNotNull { back -> byDate[today.minusDays(back)]?.let(PersonalNormals::lnHrv) }
        if (week.size < HRV_MIN_WEEK_NIGHTS) return null
        val from = today.minusDays(PersonalNormals.WINDOW_DAYS - 1L)
        val normal = PersonalNormals.of(byDate, from, today, PersonalNormals::lnHrv) ?: return null
        val half = HRV_SWC_K * PersonalNormals.spread(normal.sd, HRV_SD_FLOOR)
        return HrvBand(week.average(), normal, normal.mean - half, normal.mean + half)
    }

    /** As NOOP's HRVReadiness: a floor that only keeps a perfectly flat history from a zero-width band. */
    private const val HRV_SD_FLOOR = 1e-9

    /**
     * The body signs by the old rules (D-028): a rise of [LEGACY_RESP_RATE_RISE_BPM] or [LEGACY_RESTING_HR_RISE_BPM]
     * over the 30-day normal, or a 7-day HRV at or below [LEGACY_HRV_DROP_RATIO] of it. Only for the debug
     * screen's comparison while the new rules settle (D-050).
     */
    fun legacyBodySigns(days: List<DayLog>, today: LocalDate): List<Flag> {
        val flags = ArrayList<Flag>()
        val resp = Baselines.of(days, today, Metric.RESP_RATE)
        if (resp.isSettled() && resp.today!! - resp.normal30!! >= LEGACY_RESP_RATE_RISE_BPM) {
            flags += Flag(FlagKind.RESP_RATE_UP, value = resp.today, reference = resp.normal30)
        }
        val rhr = Baselines.of(days, today, Metric.RESTING_HR)
        if (rhr.isSettled() && rhr.today!! - rhr.normal30!! >= LEGACY_RESTING_HR_RISE_BPM) {
            flags += Flag(FlagKind.RESTING_HR_UP, value = rhr.today, reference = rhr.normal30)
        }
        val hrv = Baselines.of(days, today, Metric.HRV)
        if (hrv.normal30 != null && hrv.normalDays >= MIN_DAYS_FOR_BODY_SIGNS && hrv.avg7 != null &&
            hrv.normal30 > 0 && hrv.avg7 <= hrv.normal30 * LEGACY_HRV_DROP_RATIO
        ) {
            flags += Flag(FlagKind.HRV_DOWN, value = hrv.avg7, reference = hrv.normal30)
        }
        return flags
    }

    /** A day where the old and new body-sign rules disagree (D-050). */
    data class Difference(val date: LocalDate, val legacy: Set<FlagKind>, val current: Set<FlagKind>)

    /** The days of the last [span], today included, where the old and new body-sign rules disagree, newest first. */
    fun differences(days: List<DayLog>, today: LocalDate, span: Int = COMPARE_DAYS): List<Difference> {
        val byDate = days.associateBy { it.date }
        return (0 until span).mapNotNull { back ->
            val date = today.minusDays(back.toLong())
            val legacy = legacyBodySigns(days, date).map { it.kind }.toSet()
            val current = bodySigns(byDate, date).map { it.kind }.toSet()
            if (legacy == current) null else Difference(date, legacy, current)
        }
    }

    /** Spec: the old and new flags run side by side for the first 2 weeks. */
    const val COMPARE_DAYS = 14

    /**
     * The 7-day average weight today against 14 days ago, through the same [BodyTrends.change] the Body screen
     * shows, so it waits for three weigh-ins in each week. [Flag.value] is today's average, [Flag.reference] the
     * earlier one.
     */
    private fun weightDrift(days: List<DayLog>, today: LocalDate): Flag? {
        val weighIns = days.mapNotNull { d -> d.body?.weightKg?.let { WeighIn(d.date, it) } }
        val change = BodyTrends.change(weighIns, today) ?: return null
        if (abs(change.fraction) <= WEIGHT_DRIFT_SHARE) return null
        return Flag(FlagKind.WEIGHT_DRIFT, value = change.to.kg, reference = change.from.kg, days = BodyTrends.CHANGE_DAYS)
    }

    /**
     * The [PROTEIN_LOW_DAYS] complete days before [today], each logged and each under the target. Today is
     * still being eaten, so it never counts, and an unlogged day breaks the run: it is unknown, not low.
     */
    private fun proteinLow(byDate: Map<LocalDate, DayLog>, today: LocalDate, targetG: Int?): Flag? {
        if (targetG == null || targetG <= 0) return null
        val protein = (1..PROTEIN_LOW_DAYS).map { back ->
            byDate[today.minusDays(back.toLong())]?.let { Metric.PROTEIN.read(it) } ?: return null
        }
        if (protein.any { it >= targetG }) return null
        return Flag(FlagKind.PROTEIN_LOW, value = protein.average(), reference = targetG.toDouble(), days = PROTEIN_LOW_DAYS)
    }

    /** The day's one notification, the first flag by [FlagKind] order; null when nothing is flagged. */
    fun forNotification(flags: List<Flag>): Flag? = flags.minByOrNull { it.kind.ordinal }

    private fun Baseline.isSettled() = today != null && normal30 != null && normalDays >= MIN_DAYS_FOR_BODY_SIGNS
}
