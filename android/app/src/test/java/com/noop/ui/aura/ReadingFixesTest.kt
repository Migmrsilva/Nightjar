package com.noop.ui.aura

import com.noop.data.DailyMetric
import com.noop.data.SleepSession
import com.noop.ui.consistencyNightSpans
import com.noop.ui.consistencySeries
import com.noop.ui.mainNightStarts
import com.noop.ui.workoutCutoff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Readings that were wrong on a real history (docs/FORK_CHANGES.md, FC-013). */
class ReadingFixesTest {
    private val zone = ZoneId.systemDefault()
    private fun ts(day: LocalDate, hour: Int, minute: Int = 0) = LocalDateTime.of(day.year, day.month, day.dayOfMonth, hour, minute).atZone(zone).toEpochSecond()
    private fun sleep(start: Long, end: Long) = SleepSession("d", start, end)

    @Test
    fun aMorningNapIsNotABedtime() {
        val nights = (0L until 10L).map { i ->
            val day = LocalDate.of(2026, 12, 8).plusDays(i)
            sleep(ts(day, 0, (i % 4).toInt() * 10), ts(day, 8))
        }
        val nap = LocalDate.of(2026, 12, 17).let { sleep(ts(it, 10, 16), ts(it, 11)) }
        val clean = consistencySeries(nights).latest!!
        assertTrue("$clean", clean > 85)
        assertTrue(consistencySeries(nights + nap).latest!! < 20)
        assertEquals(clean, consistencySeries(mainNightStarts(nights + nap)).latest!!, 1e-9)
    }

    /** The score and the bars beside it are the same nights. */
    @Test
    fun theScoreReadsTheNightsTheBarsDraw() {
        val sleeps = (0L until 14L).flatMap { i ->
            val day = LocalDate.of(2026, 12, 1).plusDays(i)
            listOf(sleep(ts(day, 0, 20), ts(day, 7)), sleep(ts(day, 14), ts(day, 14, 40)))
        }
        assertEquals(consistencyNightSpans(sleeps).map { it.first }, mainNightStarts(sleeps).map { it.effectiveStartTs })
    }

    @Test
    fun aRangeOfDaysEndsToday() {
        val today = LocalDate.of(2026, 12, 22)
        val cutoff = workoutCutoff(7, today, zone)
        assertEquals(today.minusDays(6).atStartOfDay(zone).toEpochSecond(), cutoff)
        assertTrue(ts(LocalDate.of(2026, 12, 8), 19) < cutoff)
        assertTrue(ts(today.minusDays(6), 0, 1) >= cutoff)
    }

    @Test
    fun anOlderReadingCarriesItsDate() {
        java.util.Locale.setDefault(java.util.Locale.UK)
        val today = DailyMetric("d", "2026-12-22", avgHrv = 40.0)
        val old = DailyMetric("d", "2026-12-06", spo2Pct = 96.0)
        val empty = DailyMetric("d", "2026-12-21")
        assertEquals("6 Dec", carriedFrom(today, empty, old) { it.spo2Pct })
        assertNull(carriedFrom(today, old) { it.avgHrv })
        assertNull(carriedFrom(today, empty) { it.spo2Pct })
        assertEquals("6 Dec", carriedFrom(null, null, old) { it.spo2Pct })
    }
}
