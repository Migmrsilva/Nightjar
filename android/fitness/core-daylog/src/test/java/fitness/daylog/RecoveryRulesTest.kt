package fitness.daylog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryRulesTest {
    @Test
    fun `zones follow the spec's cut-offs after rounding`() {
        assertEquals(RecoveryZone.RED, RecoveryZone.of(0.0))
        assertEquals(RecoveryZone.RED, RecoveryZone.of(33.0))
        assertEquals(RecoveryZone.RED, RecoveryZone.of(33.4))
        assertEquals(RecoveryZone.YELLOW, RecoveryZone.of(33.5))
        assertEquals(RecoveryZone.YELLOW, RecoveryZone.of(66.0))
        assertEquals(RecoveryZone.GREEN, RecoveryZone.of(67.0))
        assertEquals(RecoveryZone.GREEN, RecoveryZone.of(100.0))
        assertNull(RecoveryZone.of(null))
        assertNull(RecoveryZone.of(Double.NaN))
    }

    @Test
    fun `red drops a set, keeps three reps in reserve and holds the weights`() {
        val red = RecoveryRules.forZone(RecoveryZone.RED)
        assertTrue(red.dropOneSet)
        assertTrue(red.holdWeights)
        assertEquals(3, red.minRir)
        assertFalse(red.mainLiftLastSetToFailure)
        assertTrue(red.changesPlan)
    }

    @Test
    fun `yellow trains as planned at one rep in reserve`() {
        val yellow = RecoveryRules.forZone(RecoveryZone.YELLOW)
        assertEquals(1, yellow.minRir)
        assertFalse(yellow.changesPlan)
        assertFalse(yellow.mainLiftLastSetToFailure)
    }

    @Test
    fun `green lets the main lift's last set go to failure`() {
        val green = RecoveryRules.forZone(RecoveryZone.GREEN)
        assertTrue(green.mainLiftLastSetToFailure)
        assertEquals(1, green.minRir)
        assertFalse(green.changesPlan)
    }

    @Test
    fun `no strap data means the plan as written`() {
        assertEquals(TrainingAdjustment.NONE, RecoveryRules.forZone(null))
        assertFalse(TrainingAdjustment.NONE.changesPlan)
        assertNull(TrainingAdjustment.NONE.minRir)
    }

    @Test
    fun `the red streak counts back from today and stops at a gap`() {
        val r = RecoveryZone.RED
        assertEquals(3, RecoveryRules.redStreak(listOf(r, r, r, RecoveryZone.GREEN, r)))
        assertEquals(0, RecoveryRules.redStreak(listOf(RecoveryZone.YELLOW, r, r)))
        assertEquals(1, RecoveryRules.redStreak(listOf(r, null, r)))
        assertEquals(0, RecoveryRules.redStreak(emptyList()))
    }
}
