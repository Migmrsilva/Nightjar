package fitness.gym.logic

import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.ceil

/** Rest between sets. Spec: 2:00 after compound lifts, 1:30 after accessories, adjustable. */
data class RestDefaults(val compoundSeconds: Int = 120, val accessorySeconds: Int = 90) {
    /** An exercise's own rest wins; otherwise the default for its kind. */
    fun secondsFor(isCompound: Boolean, override: Int?): Int =
        override ?: if (isCompound) compoundSeconds else accessorySeconds

    companion object {
        const val MIN_SECONDS = 15
        const val MAX_SECONDS = 600
        fun clamp(seconds: Int): Int = seconds.coerceIn(MIN_SECONDS, MAX_SECONDS)
    }
}

/** A running rest timer. Wall-clock times in epoch milliseconds, the same clock the notification uses. */
data class RestCountdown(val startedAt: Long, val endsAt: Long) {
    val totalSeconds: Int get() = ((endsAt - startedAt) / 1000).toInt()

    /** Whole seconds left, rounded up so the display reads 0:01 until the very end. Never negative. */
    fun secondsLeft(now: Long): Int = if (now >= endsAt) 0 else ceil((endsAt - now) / 1000.0).toInt()

    fun isOver(now: Long): Boolean = now >= endsAt

    /** Add (or with a negative value, take off) time; never ends before [now]. */
    fun adjusted(deltaSeconds: Int, now: Long): RestCountdown =
        copy(endsAt = maxOf(now, endsAt + deltaSeconds * 1000L))

    companion object {
        fun start(now: Long, seconds: Int) = RestCountdown(now, now + seconds * 1000L)

        /** "1:30". */
        fun format(seconds: Int): String = "%d:%02d".format(Locale.ROOT, seconds / 60, seconds % 60)
    }
}

/**
 * Reading what the user types into the weight and reps fields. Accepts a comma or a point as the decimal
 * separator, whatever the phone's language, because both appear on gym whiteboards.
 */
object NumberInput {
    const val MAX_WEIGHT_KG = 1000.0
    const val MAX_REPS = 999

    fun parseWeightKg(text: String): Double? {
        val t = text.trim().replace(',', '.')
        if (t.isEmpty() || t.count { it == '.' } > 1) return null
        val value = t.toDoubleOrNull() ?: return null
        // + 0.0 turns a typed -0 into 0.
        return (value + 0.0).takeIf { it >= 0.0 && it <= MAX_WEIGHT_KG && !it.isNaN() }
    }

    fun parseReps(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it in 0..MAX_REPS }

    /** 80.0 shows as "80", 82.5 as "82.5" (or "82,5" where the language uses a comma). */
    fun formatWeight(kg: Double, locale: Locale = Locale.getDefault()): String {
        val plain = BigDecimal.valueOf(kg).stripTrailingZeros()
        val format = DecimalFormat("0.###", DecimalFormatSymbols.getInstance(locale))
        return format.format(plain)
    }
}
