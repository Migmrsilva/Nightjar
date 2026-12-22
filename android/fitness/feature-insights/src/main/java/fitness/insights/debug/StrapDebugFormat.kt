package fitness.insights.debug

import java.util.Locale
import kotlin.math.roundToInt

/** Value formatting for the strap debug screen. Pure Kotlin, unit tested. A missing value is a dash. */
object StrapDebugFormat {

    const val MISSING = "–"

    fun recovery(value: Double?): String = value?.let { "${it.roundToInt()} %" } ?: MISSING

    fun hrv(ms: Double?): String = ms?.let { "${it.roundToInt()} ms" } ?: MISSING

    fun restingHr(bpm: Int?): String = bpm?.let { "$it bpm" } ?: MISSING

    /** Minutes as `7 h 05 min`. */
    fun sleep(minutes: Double?): String {
        val total = minutes?.roundToInt() ?: return MISSING
        return String.format(Locale.ROOT, "%d h %02d min", total / 60, total % 60)
    }

    fun efficiency(pct: Double?): String = pct?.let { "${it.roundToInt()} %" } ?: MISSING

    /** Day strain on 0 to 21, one decimal. */
    fun strain(value: Double?): String = value?.let { String.format(Locale.ROOT, "%.1f", it) } ?: MISSING
}
