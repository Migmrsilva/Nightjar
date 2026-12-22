package fitness.gym.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class BodyChartsTest {
    @Test
    fun ticksAreCleanStepsAroundTheData() {
        assertEquals(listOf(80.0, 80.5, 81.0, 81.5, 82.0), niceTicks(80.2, 81.6))
        assertEquals(listOf(80.0, 100.0, 120.0, 140.0, 160.0, 180.0), niceTicks(92.0, 165.0))
        // One value still gets a band around it.
        val single = niceTicks(81.6, 81.6)
        assertTrue(single.first() <= 81.6 && single.last() >= 81.6 && single.size >= 2)
    }

    @Test
    fun ticksStayBetweenThreeAndNine() {
        listOf(0.3 to 0.9, 70.0 to 71.0, 85.0 to 86.5, 60.0 to 200.0, 99.9 to 100.1).forEach { (lo, hi) ->
            val ticks = niceTicks(lo, hi)
            assertTrue("$lo..$hi gave $ticks", ticks.size in 3..9)
            assertTrue(ticks.first() <= lo && ticks.last() >= hi)
        }
    }

    @Test
    fun aTouchPicksTheNearestDayWithData() {
        val from = LocalDate.of(2026, 11, 1)
        val to = LocalDate.of(2026, 11, 30)
        val days = listOf(from, LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 20), to)
        // Plot from x = 40 to x = 330: 29 days over 290 px, 10 px a day.
        assertEquals(from, nearestDay(days, from, to, 0f, 330f, 40f))
        assertEquals(LocalDate.of(2026, 11, 10), nearestDay(days, from, to, 40f + 100f, 330f, 40f))
        assertEquals(LocalDate.of(2026, 11, 20), nearestDay(days, from, to, 40f + 160f, 330f, 40f))
        assertEquals(to, nearestDay(days, from, to, 400f, 330f, 40f))
    }

    @Test
    fun numbersShowOneDecimalAndASign() {
        assertEquals("81.4", oneDecimal(81.44, Locale.UK))
        assertEquals("81,4", oneDecimal(81.44, Locale.GERMANY))
        assertEquals("+0.4", signed(0.42, Locale.UK))
        assertEquals("−1.2", signed(-1.2, Locale.UK))
        assertEquals("±0.0", signed(0.01, Locale.UK))
        assertEquals("+1.5 %", signedPercent(0.015, Locale.UK))
    }
}
