package fitness.gym.logic

import fitness.gym.model.LoggedSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionMathTest {

    private var nextId = 1L
    private fun set(weight: Double?, reps: Int?, done: Boolean = true, warmup: Boolean = false, rir: Int? = null) =
        LoggedSet(nextId++, 0, weight, reps, rir, warmup, if (done) 1_000L else null)

    @Test
    fun `stats count ticked working sets and their volume only`() {
        val stats = SessionStats.of(
            listOf(
                set(40.0, 10, warmup = true), // warm-up: not counted
                set(80.0, 8),
                set(80.0, 7),
                set(80.0, 6, done = false), // not ticked: not counted
                set(null, 12), // bodyweight: a working set, no volume
                set(82.5, null), // no reps: a working set, no volume
            ),
        )
        assertEquals(4, stats.workingSets)
        assertEquals(8 + 7 + 12, stats.totalReps)
        assertEquals(80.0 * 8 + 80.0 * 7, stats.volumeKg, 1e-9)
        assertEquals(SessionStats.EMPTY, SessionStats.of(emptyList()))
    }

    @Test
    fun `warm-ups are labelled W and working sets are numbered past them`() {
        val sets = listOf(set(40.0, 10, warmup = true), set(60.0, 5, warmup = true), set(80.0, 8), set(80.0, 8))
        assertEquals(listOf("W", "W", "1", "2"), SetLabels.labels(sets))
        assertNull(SetLabels.workingIndex(sets, 0))
        assertEquals(0, SetLabels.workingIndex(sets, 2))
        assertEquals(1, SetLabels.workingIndex(sets, 3))
        assertNull(SetLabels.workingIndex(sets, 9))
        // A warm-up added after working sets does not renumber them.
        val later = sets + set(40.0, 10, warmup = true) + set(80.0, 6)
        assertEquals(listOf("W", "W", "1", "2", "W", "3"), SetLabels.labels(later))
        assertEquals(2, SetLabels.workingIndex(later, 5))
    }

    @Test
    fun `previous column matches working set to working set and ignores warm-ups and unticked sets`() {
        val lastTime = listOf(
            set(40.0, 10, warmup = true),
            set(80.0, 8, rir = 2),
            set(80.0, 7, rir = 1),
            set(85.0, 3, done = false),
        )
        val previous = PreviousPerformance.fromLastSession(lastTime)
        assertEquals(listOf(PreviousSet(80.0, 8, 2), PreviousSet(80.0, 7, 1)), previous)
        assertEquals(PreviousSet(80.0, 8, 2), PreviousPerformance.forWorkingSet(previous, 0))
        assertEquals(PreviousSet(80.0, 7, 1), PreviousPerformance.forWorkingSet(previous, 1))
        assertNull(PreviousPerformance.forWorkingSet(previous, 2)) // a third set this time: nothing to show
        assertNull(PreviousPerformance.forWorkingSet(previous, null)) // a warm-up row shows nothing
    }

    @Test
    fun `finishing keeps ticked sets and drops exercises left empty`() {
        val plan = FinishPlan.of(
            listOf(
                listOf(set(80.0, 8), set(80.0, 8), set(80.0, null, done = false)),
                listOf(set(null, null, done = false), set(null, null, done = false)),
                listOf(set(20.0, 12)),
            ),
        )
        assertEquals(FinishPlan(keptSets = 3, droppedSets = 3, droppedExercises = 1), plan)
        assertFalse(plan.isEmpty)
        assertTrue(FinishPlan.of(listOf(listOf(set(80.0, 8, done = false)))).isEmpty)
        assertTrue(FinishPlan.of(emptyList()).isEmpty)
    }
}
