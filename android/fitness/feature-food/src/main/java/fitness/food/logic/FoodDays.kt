package fitness.food.logic

import fitness.daylog.FoodDay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** One logged item as the day's totals need it. */
data class EatenItem(
    val per100: Macros,
    val grams: Double,
    /** When it was eaten, epoch milliseconds. */
    val eatenAt: Long,
    val isEstimate: Boolean = false,
) {
    val macros: Macros get() = Macros.forAmount(per100, grams)
}

/** Day totals and meal times. Pure Kotlin. */
object FoodDays {
    /** Until this time, food logged on the previous day's page counts as eaten now (a late snack). */
    val LATE_NIGHT_END: LocalTime = LocalTime.of(4, 0)

    private const val MINUTES_PER_DAY = 24 * 60

    /**
     * When food logged now for [day] and [slot] was eaten: now, for today; now, for yesterday before 04:00
     * (a late snack logged on the evening's page); otherwise the slot's usual time on that day.
     */
    fun eatenAt(day: LocalDate, slot: MealSlot, now: ZonedDateTime): ZonedDateTime {
        val today = now.toLocalDate()
        return when {
            day == today -> now
            day == today.minusDays(1) && now.toLocalTime().isBefore(LATE_NIGHT_END) -> now
            else -> day.atTime(slot.typicalTime).atZone(now.zone)
        }
    }

    /** The day's food for the daily log; null when nothing was logged, so "not logged" never reads as zero. */
    fun summarize(day: LocalDate, items: List<EatenItem>, zone: ZoneId): FoodDay? {
        if (items.isEmpty()) return null
        val total = items.map { it.macros }.total()
        val last = Instant.ofEpochMilli(items.maxOf { it.eatenAt }).atZone(zone)
        // Clock time, so 20:00 is 20:00 on the day the clocks change; past midnight it runs on from 24:00.
        val lastMinutes = ChronoUnit.DAYS.between(day, last.toLocalDate()) * MINUTES_PER_DAY + last.hour * 60 + last.minute
        return FoodDay(
            date = day,
            kcal = total.kcal,
            proteinG = total.proteinG,
            carbsG = total.carbsG,
            fatG = total.fatG,
            entries = items.size,
            lastMealMinutes = lastMinutes.toInt().takeIf { it >= 0 },
            hasEstimate = items.any { it.isEstimate },
        )
    }
}
