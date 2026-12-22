package fitness.insights.engine

import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Journal tags that make a night unrepresentative of the user's normal (D-050): being sick, and alcohol. Matched
 * on whole words of the journal's behaviour key, so a question about "drinks" or a "cold shower" never counts.
 */
object DayTags {
    private val SICK = setOf("sick", "ill", "illness", "flu", "fever", "covid", "unwell", "infection")
    private val ALCOHOL = setOf("alcohol", "alcoholic", "beer", "wine", "hangover", "hungover")
    private val NOT_A_LETTER = Regex("[^\\p{L}]+")

    fun words(key: String): Set<String> = key.lowercase().split(NOT_A_LETTER).filter { it.isNotEmpty() }.toSet()

    fun isSick(key: String): Boolean = tags(key) and SICK_TAG != 0

    fun isAlcohol(key: String): Boolean = tags(key) and ALCOHOL_TAG != 0

    private const val SICK_TAG = 1
    private const val ALCOHOL_TAG = 2

    /** Each key is split into words once: the flags and the effects ask about every answer of every day. */
    private val known = ConcurrentHashMap<String, Int>()

    private fun tags(key: String): Int = known.getOrPut(key) {
        val w = words(key)
        (if (w.any { it in SICK }) SICK_TAG else 0) or (if (w.any { it in ALCOHOL }) ALCOHOL_TAG else 0)
    }

    /** The day's journal says yes to a sick question; an amount of 0 is a no. */
    fun sick(day: DayLog?): Boolean = said(day, ::isSick)

    /** The day's journal says yes to an alcohol question; an amount of 0 is a no. */
    fun alcohol(day: DayLog?): Boolean = said(day, ::isAlcohol)

    private fun said(day: DayLog?, matches: (String) -> Boolean): Boolean =
        day?.journal?.values?.any { matches(it.key) && it.yes && (it.amount ?: 1.0) > 0.0 } == true
}

/** The user's own normal for one strap metric: the mean and sample SD of the days it rests on (D-050). */
data class PersonalNormal(val mean: Double, val sd: Double, val days: Int)

/**
 * The personal normal the body-sign flags compare with (spec, "Personal normal and flags"; D-050): 60 days of
 * the user's own values, with the nights after a sick or alcohol day left out so one bad week cannot move it.
 */
object PersonalNormals {
    const val WINDOW_DAYS = 60

    /** Fewer values than this in the window and no body-sign flag is raised: the normal is still forming. */
    const val MIN_DAYS = 14

    /** NOOP's own plausible nightly RMSSD bounds (its `Baselines.hrvCfg`), so a decode glitch is left out. */
    const val HRV_MIN_MS = 5.0
    const val HRV_MAX_MS = 250.0

    /**
     * True when the strap values on [date] (the night ending that morning) are left out of a normal: the day
     * before was tagged sick or with alcohol, or [date] itself was tagged sick.
     */
    fun excluded(byDate: Map<LocalDate, DayLog>, date: LocalDate): Boolean {
        val dayBefore = byDate[date.minusDays(1)]
        return DayTags.alcohol(dayBefore) || DayTags.sick(dayBefore) || DayTags.sick(byDate[date])
    }

    /** The normal from [from] to [to], both included, tagged nights left out; null below [MIN_DAYS] values. */
    fun of(byDate: Map<LocalDate, DayLog>, from: LocalDate, to: LocalDate, read: (DayLog) -> Double?): PersonalNormal? {
        val values = ArrayList<Double>()
        var date = from
        while (!date.isAfter(to)) {
            if (!excluded(byDate, date)) byDate[date]?.let(read)?.takeIf { it.isFinite() }?.let { values += it }
            date = date.plusDays(1)
        }
        if (values.size < MIN_DAYS) return null
        return PersonalNormal(values.average(), sampleSd(values), values.size)
    }

    /** ln RMSSD, the scale HRV is read on (Plews, Altini); null outside [HRV_MIN_MS]..[HRV_MAX_MS]. */
    fun lnHrv(day: DayLog): Double? = day.strap?.hrvRmssdMs?.takeIf { it in HRV_MIN_MS..HRV_MAX_MS }?.let { ln(it) }

    fun sampleSd(values: List<Double>): Double {
        if (values.size < 2) return 0.0
        val mean = values.average()
        return sqrt(values.sumOf { (it - mean) * (it - mean) } / (values.size - 1))
    }

    /** [sd], but never below [floor]: a very steady metric must not flag a rise of a fraction of a beat. */
    fun spread(sd: Double, floor: Double): Double = max(sd, floor)
}
