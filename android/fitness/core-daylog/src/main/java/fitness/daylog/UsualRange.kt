package fitness.daylog

import java.time.LocalDate

/**
 * The middle 80 % of a metric's last 90 days: what every screen calls "your usual range", so a metric's own page
 * and the insights cannot draw two different ones (docs/DECISIONS.md, D-062).
 */
data class UsualRange(val low: Double, val high: Double) {
    companion object {
        const val DAYS = 90L

        /** Fewer values than this in the 90 days and there is no usual range yet. */
        const val MIN_VALUES = 10

        /** The range for a value on [day], from the [DAYS] days before it: the day itself is left out of its own yardstick. */
        fun before(day: LocalDate, values: Map<LocalDate, Double>): UsualRange? {
            val sorted = values.filterKeys { it < day && !it.isBefore(day.minusDays(DAYS)) }.values.filter { it.isFinite() }.sorted()
            if (sorted.size < MIN_VALUES) return null
            fun at(share: Double): Double {
                val x = share * (sorted.size - 1)
                val i = x.toInt().coerceAtMost(sorted.size - 2)
                return sorted[i] + (sorted[i + 1] - sorted[i]) * (x - i)
            }
            return UsualRange(at(0.1), at(0.9))
        }
    }
}
