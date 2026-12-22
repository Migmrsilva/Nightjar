package fitness.insights.engine

import fitness.daylog.HeartRateSample
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.exp

/**
 * Banister's heart-rate training impulse (TRIMP), kept beside the session RPE load as a cross-check (spec,
 * "Training load"; D-051): minutes times the heart-rate reserve fraction, weighted by 0.64 e^(k x fraction).
 */
object Trimp {
    /** Banister's weighting for men and women. */
    const val MALE_K = 1.92
    const val FEMALE_K = 1.67

    /** A gap between readings counts for at most this long, so a dropped connection adds nothing. */
    const val MAX_GAP_SECONDS = 60L

    /** The readings must cover this share of the session, or there is no figure. */
    const val MIN_COVERAGE = 0.6

    /**
     * The TRIMP of the span [fromSecond] to [toSecond] (epoch seconds) from [samples], or null when the strap's
     * readings cover less than [MIN_COVERAGE] of it or the heart-rate reserve is not positive. [female] picks
     * the weighting; unknown uses Banister's original, [MALE_K].
     */
    fun of(samples: List<HeartRateSample>, fromSecond: Long, toSecond: Long, restingHr: Double, maxHr: Double, female: Boolean?): Double? {
        if (toSecond <= fromSecond || maxHr <= restingHr) return null
        val k = if (female == true) FEMALE_K else MALE_K
        val inSpan = samples.filter { it.epochSecond in fromSecond..toSecond && it.bpm > 0 }.sortedBy { it.epochSecond }
        var covered = 0L
        var trimp = 0.0
        for (i in 0 until inSpan.size - 1) {
            val dt = (inSpan[i + 1].epochSecond - inSpan[i].epochSecond).coerceAtMost(MAX_GAP_SECONDS)
            if (dt <= 0) continue
            covered += dt
            val fraction = ((inSpan[i].bpm - restingHr) / (maxHr - restingHr)).coerceIn(0.0, 1.0)
            trimp += dt / 60.0 * fraction * 0.64 * exp(k * fraction)
        }
        return if (covered >= MIN_COVERAGE * (toSecond - fromSecond)) trimp else null
    }
}

/** A robust slope: the median of the slopes between every two points (Theil, Sen). */
object TheilSen {
    /** Average days in a month, for kg per month. */
    const val DAYS_PER_MONTH = 30.4375

    /** The slope per day of [points], or null with fewer than two distinct dates. */
    fun slopePerDay(points: List<Pair<LocalDate, Double>>): Double? {
        val slopes = ArrayList<Double>()
        for (i in points.indices) {
            for (j in i + 1 until points.size) {
                val days = ChronoUnit.DAYS.between(points[i].first, points[j].first)
                if (days != 0L) slopes += (points[j].second - points[i].second) / days
            }
        }
        if (slopes.isEmpty()) return null
        slopes.sort()
        val mid = slopes.size / 2
        return if (slopes.size % 2 == 1) slopes[mid] else (slopes[mid - 1] + slopes[mid]) / 2
    }
}
