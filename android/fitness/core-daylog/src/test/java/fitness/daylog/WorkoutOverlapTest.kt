package fitness.daylog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutOverlapTest {
    @Test
    fun sharedSecondsCountsOnlyTheCommonPart() {
        assertEquals(30L, WorkoutOverlap.sharedSeconds(0, 60, 30, 120))
        assertEquals(60L, WorkoutOverlap.sharedSeconds(0, 60, -10, 100))
        assertEquals(0L, WorkoutOverlap.sharedSeconds(0, 60, 60, 120))
        assertEquals(0L, WorkoutOverlap.sharedSeconds(0, 60, 100, 200))
    }

    @Test
    fun aWorkoutOverHalfTheSessionIsTheSameSession() {
        // A strap workout started 10 minutes into a 60-minute gym session and running past its end.
        assertTrue(WorkoutOverlap.covered(0, 3600, listOf(600L to 4000L)))
        // Exactly half counts.
        assertTrue(WorkoutOverlap.covered(0, 3600, listOf(1800L to 5000L)))
    }

    @Test
    fun aShortWalkInsideTheSessionIsNotTheSameSession() {
        assertFalse(WorkoutOverlap.covered(0, 3600, listOf(600L to 1200L)))
        assertFalse(WorkoutOverlap.covered(0, 3600, listOf(3600L to 7200L)))
        assertFalse(WorkoutOverlap.covered(0, 3600, emptyList()))
    }

    @Test
    fun anyOneWorkoutIsEnough() {
        assertTrue(WorkoutOverlap.covered(0, 3600, listOf(0L to 300L, 100L to 3500L)))
    }

    @Test
    fun anEmptySpanIsNeverCovered() {
        assertFalse(WorkoutOverlap.covered(100, 100, listOf(0L to 1000L)))
        assertFalse(WorkoutOverlap.covered(200, 100, listOf(0L to 1000L)))
    }
}
