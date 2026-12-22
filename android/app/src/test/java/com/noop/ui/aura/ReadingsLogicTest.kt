package com.noop.ui.aura

import com.noop.ui.VitalReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ReadingsLogicTest {
    private val end = LocalDate.of(2026, 12, 22) // a Tuesday
    private fun daily(count: Int, source: (Int) -> String = { "a" }, value: (Int) -> Double) =
        (count - 1 downTo 0).map { VitalReading(end.minusDays(it.toLong()).toString(), value(it), source(it)) }

    @Test
    fun theUsualRangeLeavesTheLatestReadingOut() {
        val readings = daily(41) { if (it == 0) 500.0 else it.toDouble() } // 1..40 before it
        val usual = ReadingsLogic.usual(readings)!!
        assertEquals(4.9, usual.low, 1e-9)
        assertEquals(36.1, usual.high, 1e-9)
        assertEquals(Standing.ABOVE, usual.standing(500.0))
        assertEquals(Standing.WITHIN, usual.standing(20.0))
        assertEquals(Standing.BELOW, usual.standing(1.0))
        assertNull(ReadingsLogic.usual(daily(10) { 1.0 }))
        // Nothing older than 90 days counts.
        assertEquals(1.0, ReadingsLogic.usual(daily(300) { if (it > 90) 900.0 else 1.0 })!!.high, 1e-9)
    }

    @Test
    fun recentKeepsAGapAsADay() {
        val readings = daily(20) { it.toDouble() }.filter { it.day != "2026-12-20" }
        val recent = ReadingsLogic.recent(readings)
        assertEquals(7, recent.size)
        assertEquals(end, recent.first().date)
        assertNull(recent[2].reading)
        assertEquals(0.0, recent.first().reading!!.value, 0.0)
        assertEquals(2, ReadingsLogic.recent(daily(2) { 1.0 }).size)
        assertTrue(ReadingsLogic.recent(emptyList()).isEmpty())
    }

    @Test
    fun aWeeklyScoreListsItsReadings() {
        val weekly = (9L downTo 0L).map { VitalReading(end.minusWeeks(it).toString(), it.toDouble(), "a") }
        assertTrue(ReadingsLogic.sparse(weekly))
        assertEquals(7, ReadingsLogic.recent(weekly).count { it.reading != null })
        assertTrue(ReadingsLogic.weeks(weekly).isEmpty())
        assertFalse(ReadingsLogic.sparse(daily(20) { 1.0 }))
    }

    @Test
    fun weeksRunFromMondayAndHoldEveryReading() {
        val weeks = ReadingsLogic.weeks(daily(100) { it.toDouble() })
        assertEquals(8, weeks.size)
        assertEquals(LocalDate.of(2026, 12, 21), weeks.last().monday)
        assertEquals(ReadingWeek(LocalDate.of(2026, 12, 21), 0.0, 1.0, 0.5), weeks.last())
        assertEquals(ReadingWeek(LocalDate.of(2026, 12, 14), 2.0, 8.0, 5.0), weeks[6])
        assertTrue(ReadingsLogic.weeks(daily(9) { 1.0 }).isEmpty())
    }

    @Test
    fun runsKeepEveryReadingAndNameASourceOnce() {
        val readings = daily(30, source = { if (it < 12) "strap-noop" else "strap" }) { it.toDouble() }
        val runs = ReadingsLogic.runs(readings)
        assertEquals(listOf("strap-noop", "strap"), runs.map { it.source })
        assertEquals(readings.reversed(), runs.flatMap { it.readings })
    }

    @Test
    fun placesStayOnTheScale() {
        val scale = ReadingsLogic.scale(listOf(10.0, 20.0))!!
        assertTrue(ReadingsLogic.place(10.0, scale) in 0.05f..0.1f)
        assertEquals(1f, ReadingsLogic.place(99.0, scale), 0f)
        assertNull(ReadingsLogic.scale(listOf(5.0, 5.0)))
        assertEquals(0.5f, ReadingsLogic.place(5.0, null), 0f)
    }
}
