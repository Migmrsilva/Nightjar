package fitness.gym.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressionTest {
    private val range = RepRange.COMPOUND // 6..10

    private fun sets(weight: Double?, vararg reps: Int, rir: Int? = null) = reps.map { PreviousSet(weight, it, rir) }

    @Test
    fun `nothing to suggest without a previous session`() {
        assertNull(Progression.next(emptyList(), range, 2.5, 3))
        assertNull(Progression.next(listOf(PreviousSet(60.0, null, null)), range, 2.5, 3))
        assertNull(Progression.next(sets(60.0, 8, 8), range, 2.5, 0))
    }

    @Test
    fun `every set at the top of the range with reps in reserve adds weight and drops to the bottom`() {
        val s = Progression.next(sets(60.0, 10, 10, 10, rir = 1), range, 2.5, 3)!!
        assertEquals(ProgressionReason.ADD_WEIGHT, s.reason)
        assertEquals(List(3) { SetTarget(62.5, 6) }, s.targets)
    }

    @Test
    fun `a set logged without reps in reserve counts as having them`() {
        val s = Progression.next(sets(60.0, 10, 10, 10), range, 2.5, 3)!!
        assertEquals(ProgressionReason.ADD_WEIGHT, s.reason)
    }

    @Test
    fun `a top set taken to failure does not add weight`() {
        val prev = sets(60.0, 10, 10) + PreviousSet(60.0, 10, 0)
        val s = Progression.next(prev, range, 2.5, 3)!!
        assertEquals(ProgressionReason.ADD_REPS, s.reason)
        assertEquals(List(3) { SetTarget(60.0, 10) }, s.targets)
    }

    @Test
    fun `one set short of the top keeps the weight and adds a rep, capped at the top`() {
        val s = Progression.next(sets(60.0, 10, 9, 7), range, 2.5, 3)!!
        assertEquals(ProgressionReason.ADD_REPS, s.reason)
        assertEquals(listOf(SetTarget(60.0, 10), SetTarget(60.0, 10), SetTarget(60.0, 8)), s.targets)
    }

    @Test
    fun `reps below the range aim for the bottom of it`() {
        val s = Progression.next(sets(80.0, 4, 3), range, 2.5, 2)!!
        assertEquals(listOf(SetTarget(80.0, 6), SetTarget(80.0, 6)), s.targets)
    }

    @Test
    fun `more planned sets than last time repeat the last set`() {
        val s = Progression.next(sets(50.0, 8, 7), range, 2.5, 4)!!
        assertEquals(listOf(9, 8, 8, 8), s.targets.map { it.reps })
        assertEquals(4, s.workingSets)
    }

    @Test
    fun `bodyweight work progresses by reps past the top of the range`() {
        val s = Progression.next(sets(null, 12, 12), range, 2.5, 2)!!
        assertEquals(ProgressionReason.ADD_REPS, s.reason)
        assertEquals(listOf(SetTarget(null, 13), SetTarget(null, 13)), s.targets)
    }

    @Test
    fun `mixed loaded and bodyweight sets never add weight`() {
        val prev = listOf(PreviousSet(10.0, 10, 2), PreviousSet(null, 10, 2))
        assertEquals(ProgressionReason.ADD_REPS, Progression.next(prev, range, 2.5, 2)!!.reason)
    }

    @Test
    fun `a lighter week halves the sets, rounding up, and a red day drops one`() {
        assertEquals(2, Progression.plannedSets(3, lighterWeek = true, dropOneSet = false))
        assertEquals(2, Progression.plannedSets(4, lighterWeek = true, dropOneSet = false))
        assertEquals(1, Progression.plannedSets(1, lighterWeek = true, dropOneSet = false))
        assertEquals(3, Progression.plannedSets(4, lighterWeek = false, dropOneSet = true))
        assertEquals(1, Progression.plannedSets(1, lighterWeek = false, dropOneSet = true))
        // A lighter week already takes off more than a red day would.
        assertEquals(2, Progression.plannedSets(4, lighterWeek = true, dropOneSet = true))
        assertEquals(4, Progression.plannedSets(4, lighterWeek = false, dropOneSet = false))
        assertEquals(0, Progression.plannedSets(0, lighterWeek = true, dropOneSet = true))
    }

    @Test
    fun `a lighter week repeats last time's weights and reps`() {
        val s = Progression.next(sets(60.0, 10, 10, 10, rir = 2), range, 2.5, 2, lighterWeek = true)!!
        assertEquals(ProgressionReason.LIGHTER_WEEK, s.reason)
        assertEquals(List(2) { SetTarget(60.0, 10) }, s.targets)
        // Reps outside the range come back into it.
        assertEquals(listOf(6, 10), Progression.next(sets(60.0, 4, 12), range, 2.5, 2, lighterWeek = true)!!.targets.map { it.reps })
    }

    @Test
    fun `red recovery holds the weight at the bottom of the range`() {
        val s = Progression.next(sets(60.0, 10, 10, 10, rir = 2), range, 2.5, 2, holdWeights = true)!!
        assertEquals(ProgressionReason.RECOVERY_HOLD, s.reason)
        assertEquals(List(2) { SetTarget(60.0, 6) }, s.targets)
    }

    @Test
    fun `rep ranges fall back to the default for the kind of exercise`() {
        assertEquals(RepRange(6, 10), RepRange.of(null, null, isCompound = true))
        assertEquals(RepRange(8, 15), RepRange.of(null, 12, isCompound = false))
        assertEquals(RepRange(8, 15), RepRange.of(12, 8, isCompound = false))
        assertEquals(RepRange(5, 5), RepRange.of(5, 5, isCompound = true))
    }

    // ------------------------------------------------------------------ stall detection

    private fun perf(weight: Double?, reps: Int) = SessionPerformance(weight, reps)

    @Test
    fun `no stall without four sessions of history`() {
        assertFalse(StallDetector.isStalled(List(3) { perf(60.0, 24) }))
    }

    @Test
    fun `three sessions without more weight or reps is a stall`() {
        assertTrue(StallDetector.isStalled(listOf(perf(60.0, 24), perf(60.0, 23), perf(60.0, 24), perf(60.0, 24))))
        assertTrue(StallDetector.isStalled(listOf(perf(57.5, 30), perf(60.0, 24), perf(60.0, 24), perf(60.0, 24))))
    }

    @Test
    fun `more reps or more weight in any of the last three sessions is progress`() {
        assertFalse(StallDetector.isStalled(listOf(perf(60.0, 24), perf(60.0, 25), perf(60.0, 24), perf(60.0, 24))))
        assertFalse(StallDetector.isStalled(listOf(perf(62.5, 18), perf(60.0, 24), perf(60.0, 24), perf(60.0, 24))))
        assertFalse(StallDetector.isStalled(listOf(perf(null, 31), perf(null, 30), perf(null, 30), perf(null, 30))))
    }

    @Test
    fun `session performance takes the top weight and total reps`() {
        assertEquals(
            perf(62.5, 22),
            SessionPerformance.of(listOf(PreviousSet(60.0, 8, null), PreviousSet(62.5, 7, 1), PreviousSet(62.5, 7, null))),
        )
        assertEquals(perf(null, 0), SessionPerformance.of(emptyList()))
    }
}
