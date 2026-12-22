package fitness.gym.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntervalLadderTest {
    private val l1 = IntervalLadder.byNumber(1)
    private fun full(level: IntervalLevel) = IntervalLadder.Done(level.workSeconds, level.easySeconds, level.intervals)

    @Test
    fun `the ladder starts at 30 seconds hard and ends at the 4 x 4`() {
        assertEquals(IntervalLevel(1, 10, 30, 90), IntervalLadder.first)
        val top = IntervalLadder.levels.last()
        assertEquals(4, top.intervals)
        assertEquals(240, top.workSeconds)
        assertEquals(IntervalLadder.levels.indices.map { it + 1 }, IntervalLadder.levels.map { it.number })
    }

    @Test
    fun `every level lasts at least 15 minutes and the hard part only gets longer`() {
        IntervalLadder.levels.forEach { assertTrue("level ${it.number}", it.totalSeconds >= 15 * 60) }
        IntervalLadder.levels.zipWithNext().forEach { (a, b) ->
            assertTrue("level ${b.number}", b.workSeconds > a.workSeconds && b.hardSeconds >= a.hardSeconds)
        }
    }

    @Test
    fun `level one never asks for more than a minute at a time`() {
        assertTrue(IntervalLadder.first.workSeconds <= 60)
    }

    @Test
    fun `two full sessions in a row move up one level`() {
        assertEquals(IntervalLadder.byNumber(2), IntervalLadder.next(l1, listOf(full(l1), full(l1)), redRecovery = false))
    }

    @Test
    fun `one full session, or a short one, stays at the level`() {
        assertEquals(l1, IntervalLadder.next(l1, listOf(full(l1)), redRecovery = false))
        val short = IntervalLadder.Done(30, 90, 9)
        assertEquals(l1, IntervalLadder.next(l1, listOf(full(l1), short), redRecovery = false))
        assertEquals(l1, IntervalLadder.next(l1, listOf(short, full(l1), full(l1)), redRecovery = false))
    }

    @Test
    fun `sessions at another level do not count`() {
        val l2 = IntervalLadder.byNumber(2)
        assertEquals(l2, IntervalLadder.next(l2, listOf(full(l2), full(l1)), redRecovery = false))
    }

    @Test
    fun `a red recovery day never moves up`() {
        assertEquals(l1, IntervalLadder.next(l1, listOf(full(l1), full(l1)), redRecovery = true))
    }

    @Test
    fun `the top level and hand-made protocols stay put`() {
        val top = IntervalLadder.levels.last()
        assertEquals(top, IntervalLadder.next(top, listOf(full(top), full(top)), redRecovery = false))
        val custom = IntervalLevel(0, 6, 40, 80)
        assertEquals(custom, IntervalLadder.next(custom, listOf(full(custom), full(custom)), redRecovery = false))
    }

    @Test
    fun `levels are found by protocol and by number`() {
        assertEquals(IntervalLadder.byNumber(3), IntervalLadder.levelOf(8, 60, 90))
        assertNull(IntervalLadder.levelOf(8, 60, 60))
        assertEquals(IntervalLadder.first, IntervalLadder.byNumber(0))
        assertEquals(IntervalLadder.levels.last(), IntervalLadder.byNumber(99))
    }
}
