package fitness.insights.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.random.Random

/** Experiments (spec, "Experiments"; D-053). */
class ExperimentsTest {
    private val start = LocalDate.of(2026, 12, 7)

    private fun experiment(arms: String = "ABBA", outcome: Outcome = Outcome.SLEEP_EFFICIENCY) =
        Experiment(ExperimentQuestion.LAST_MEAL_BY_20, outcome, start, arms.map { Arm.valueOf(it.toString()) })

    @Test
    fun `each two weeks hold one A and one B in random order`() {
        val orders = (0 until 40).map { seed ->
            val e = Experiments.plan(ExperimentQuestion.NO_ALCOHOL, Outcome.RECOVERY, start, 6, Random(seed))
            assertEquals(6, e.weeks)
            e.arms.chunked(2).forEach { pair -> assertEquals(setOf(Arm.A, Arm.B), pair.toSet()) }
            e.arms.joinToString("")
        }
        assertTrue("random order", orders.toSet().size > 1)
        assertEquals(4, Experiments.plan(ExperimentQuestion.NO_ALCOHOL, Outcome.RECOVERY, start, 4, Random(1)).weeks)
    }

    @Test
    fun `days fall in their week's arm`() {
        val e = experiment("ABBA")
        assertNull(e.arm(start.minusDays(1)))
        assertEquals(Arm.A, e.arm(start))
        assertEquals(Arm.A, e.arm(start.plusDays(6)))
        assertEquals(Arm.B, e.arm(start.plusDays(7)))
        assertEquals(3, e.week(start.plusDays(14)))
        assertEquals(Arm.A, e.arm(e.end))
        assertNull(e.arm(e.end.plusDays(1)))
        assertEquals(start.plusDays(27), e.end)
        assertFalse(e.finished(e.end))
        assertTrue(e.finished(e.end.plusDays(1)))
    }

    @Test
    fun `ending early stops the days the day before`() {
        val e = experiment().copy(endedOn = start.plusDays(10))
        assertEquals(start.plusDays(9), e.lastDay)
        assertNull(e.arm(start.plusDays(10)))
        assertTrue(e.finished(start.plusDays(10)))
        // A mark outside the days that count changes nothing.
        assertEquals(e, e.mark(start.plusDays(12), true))
    }

    @Test
    fun `the result compares kept A and B days at the outcome's lag`() {
        var e = experiment("ABBA")
        val values = HashMap<LocalDate, Double>()
        val random = java.util.Random(3)
        for (i in 0 until 28) {
            val day = start.plusDays(i.toLong())
            // Sleep efficiency the night after the day: 3 points higher on A days.
            values[day.plusDays(1)] = (if (e.arm(day) == Arm.A) 90.0 else 87.0) + random.nextGaussian()
            e = e.mark(day, kept = i % 7 != 3)
        }
        // A day not kept is left out, however far off it is.
        values[start.plusDays(4)] = 10.0
        val result = Experiments.result(e, values)
        assertEquals(12, result.aDays)
        assertEquals(12, result.bDays)
        assertEquals(3.0, result.difference!!, 0.8)
        assertTrue(result.low!! > 0 && result.high!! > result.difference!!)
    }

    @Test
    fun `mood is read the same day`() {
        var e = experiment("AB", Outcome.MOOD).copy(arms = listOf(Arm.A, Arm.B, Arm.A, Arm.B))
        val values = HashMap<LocalDate, Double>()
        for (i in 0 until 28) {
            val day = start.plusDays(i.toLong())
            values[day] = if (e.arm(day) == Arm.A) 4.0 else 3.0
            e = e.mark(day, true)
        }
        // Read a day late, each block's last day would take the next block's mood and the gap would shrink.
        assertEquals(1.0, Experiments.result(e, values).difference!!, 1e-9)
    }

    @Test
    fun `fewer than five kept days on a side give no result`() {
        var e = experiment()
        val values = (0..28).associate { start.plusDays(it.toLong()) to 85.0 + it % 3 }
        (0 until 4).forEach { e = e.mark(start.plusDays(it.toLong()), true) }
        (7 until 14).forEach { e = e.mark(start.plusDays(it.toLong()), true) }
        val result = Experiments.result(e, values)
        assertFalse(result.enough)
        assertEquals(4, result.aDays)
        assertEquals(7, result.bDays)
    }

    @Test
    fun `welch's range matches the t table`() {
        val (diff, half) = Experiments.welch(listOf(1.0, 2.0, 3.0), listOf(4.0, 5.0, 6.0))
        assertEquals(-3.0, diff, 1e-12)
        // Equal sizes and spreads: 4 degrees of freedom, t 2.131847, standard error sqrt(2 / 3).
        assertEquals(2.131847 * kotlin.math.sqrt(2.0 / 3.0), half, 1e-5)
        assertEquals(1.812461, StudentT.quantile(0.10, 10.0), 1e-5)
    }

    @Test
    fun `the store's text comes back the same`() {
        val e = experiment("BAAB", Outcome.HRV).mark(start, true).mark(start.plusDays(1), false).copy(endedOn = start.plusDays(20))
        assertEquals(e, Experiments.decode(Experiments.encode(e)))
        val fresh = experiment()
        assertEquals(fresh, Experiments.decode(Experiments.encode(fresh)))
        assertNull(Experiments.decode(null))
        assertNull(Experiments.decode("v2;whatever"))
        assertNull(Experiments.decode("v1;NOPE;RECOVERY;2026-12-07;ABBA;-;"))
        assertNull("three weeks is not a plan", Experiments.decode("v1;NO_ALCOHOL;RECOVERY;2026-12-07;ABB;-;"))
    }
}
