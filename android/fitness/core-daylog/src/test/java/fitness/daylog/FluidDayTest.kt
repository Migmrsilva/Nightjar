package fitness.daylog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FluidDayTest {

    @Test
    fun partWayThroughTheDay() {
        val day = FluidDay(drunkMl = 1200, goalMl = 3700)
        assertEquals(2500, day.leftMl)
        assertEquals(1200f / 3700f, day.progress, 1e-6f)
        assertFalse(day.reached)
    }

    @Test
    fun nothingDrunkYet() {
        val day = FluidDay(drunkMl = 0, goalMl = 3700)
        assertEquals(3700, day.leftMl)
        assertEquals(0f, day.progress, 0f)
        assertFalse(day.reached)
    }

    @Test
    fun goalReachedExactly() {
        val day = FluidDay(drunkMl = 3700, goalMl = 3700)
        assertEquals(0, day.leftMl)
        assertEquals(1f, day.progress, 0f)
        assertTrue(day.reached)
    }

    @Test
    fun overTheGoalStopsAtFull() {
        val day = FluidDay(drunkMl = 4500, goalMl = 3700)
        assertEquals(0, day.leftMl)
        assertEquals(1f, day.progress, 0f)
        assertTrue(day.reached)
    }

    @Test
    fun noGoalIsNeverReached() {
        val day = FluidDay(drunkMl = 500, goalMl = 0)
        assertEquals(0, day.leftMl)
        assertEquals(0f, day.progress, 0f)
        assertFalse(day.reached)
    }
}
