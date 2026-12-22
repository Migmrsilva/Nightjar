package com.noop.ui.aura

import com.noop.ui.VitalReading
import fitness.daylog.UsualRange
import java.time.LocalDate
import java.time.temporal.ChronoUnit

internal fun UsualRange.standing(value: Double): Standing = if (value < low) Standing.BELOW else if (value > high) Standing.ABOVE else Standing.WITHIN

internal enum class Standing { BELOW, WITHIN, ABOVE }

/** One day of the short list; [reading] is null when nothing was measured. */
internal data class ReadingDay(val date: LocalDate, val reading: VitalReading?)

/** One week as its lowest, highest and mean reading. */
internal data class ReadingWeek(val monday: LocalDate, val low: Double, val high: Double, val mean: Double)

/** Readings in a row from the same source, newest first. */
internal data class SourceRun(val source: String, val readings: List<VitalReading>)

/**
 * FORK: what a metric's page shows instead of a row for every reading (docs/FORK_CHANGES.md, FC-013). Everything is
 * worked out from the page's own reading list, oldest first, so a figure here is always one the chart above has too.
 */
internal object ReadingsLogic {
    private fun dated(readings: List<VitalReading>): List<Pair<LocalDate, VitalReading>> =
        readings.mapNotNull { r -> runCatching { LocalDate.parse(r.day) }.getOrNull()?.let { it to r } }.sortedBy { it.first }

    /** The usual range from the 90 days before the latest reading, which is not part of what it is compared with. */
    fun usual(readings: List<VitalReading>): UsualRange? {
        val all = dated(readings)
        val latest = all.lastOrNull()?.first ?: return null
        return UsualRange.before(latest, all.associate { it.first to it.second.value })
    }

    /** True for a score written once a week or less, where a list of days would be mostly empty. */
    fun sparse(readings: List<VitalReading>): Boolean {
        val gaps = dated(readings).takeLast(8).map { it.first }.zipWithNext { a, b -> ChronoUnit.DAYS.between(a, b) }.sorted()
        return gaps.isNotEmpty() && gaps[gaps.size / 2] >= 5
    }

    /** The last [count] days up to the newest reading, newest first; for a [sparse] metric its last readings. */
    fun recent(readings: List<VitalReading>, count: Int = 7): List<ReadingDay> {
        val all = dated(readings)
        val latest = all.lastOrNull()?.first ?: return emptyList()
        if (sparse(readings)) return all.takeLast(count).reversed().map { ReadingDay(it.first, it.second) }
        val byDay = all.toMap()
        return (0L until count).map { latest.minusDays(it) }.map { ReadingDay(it, byDay[it]) }.dropLastWhile { it.reading == null }
    }

    /** Up to [count] weeks with readings, oldest first; empty under three weeks and for a [sparse] metric. */
    fun weeks(readings: List<VitalReading>, count: Int = 8): List<ReadingWeek> {
        if (sparse(readings)) return emptyList()
        val all = dated(readings)
        val newest = TrainingLog.mondayOf(all.lastOrNull()?.first ?: return emptyList())
        val oldest = newest.minusWeeks(count - 1L)
        return all.groupBy { TrainingLog.mondayOf(it.first) }
            .filterKeys { !it.isBefore(oldest) }
            .toSortedMap()
            .map { (monday, rows) -> rows.map { it.second.value }.let { v -> ReadingWeek(monday, v.min(), v.max(), v.average()) } }
            .takeIf { it.size >= 3 }.orEmpty()
    }

    /** The full list newest first, cut where the source changes, so the source is said once and not on every row. */
    fun runs(readings: List<VitalReading>): List<SourceRun> {
        val out = ArrayList<SourceRun>()
        readings.asReversed().forEach { r ->
            val last = out.lastOrNull()
            if (last?.source == r.source) out[out.size - 1] = last.copy(readings = last.readings + r) else out.add(SourceRun(r.source, listOf(r)))
        }
        return out
    }

    /** The scale of a row of values: their span with a little air, or null when they are all the same. */
    fun scale(values: List<Double>): ClosedFloatingPointRange<Double>? {
        val low = values.minOrNull() ?: return null
        val high = values.max()
        if (high <= low) return null
        val air = (high - low) * 0.08
        return (low - air)..(high + air)
    }

    /** Where [value] sits on [scale], 0 to 1; the middle when there is no scale. */
    fun place(value: Double, scale: ClosedFloatingPointRange<Double>?): Float =
        if (scale == null) 0.5f else ((value - scale.start) / (scale.endInclusive - scale.start)).coerceIn(0.0, 1.0).toFloat()
}
