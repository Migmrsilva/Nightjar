package fitness.gym.data

import fitness.daylog.RecoveryZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StartAdjustTest {

    @Test
    fun `green or unknown recovery outside a lighter week changes nothing`() {
        assertEquals(StartAdjust.NONE, StartAdjust.forToday(lighterWeek = false, zone = RecoveryZone.GREEN, ignoreRecovery = false))
        assertEquals(StartAdjust.NONE, StartAdjust.forToday(lighterWeek = false, zone = RecoveryZone.YELLOW, ignoreRecovery = false))
        assertEquals(StartAdjust.NONE, StartAdjust.forToday(lighterWeek = false, zone = null, ignoreRecovery = false))
        assertNull(StartAdjust.NONE.label)
    }

    @Test
    fun `a red day drops a set and holds the intervals`() {
        val adjust = StartAdjust.forToday(lighterWeek = false, zone = RecoveryZone.RED, ignoreRecovery = false)
        assertEquals(StartAdjust(lighterWeek = false, dropOneSet = true, redRecovery = true), adjust)
        assertEquals("red", adjust.label)
    }

    @Test
    fun `train as planned today ignores a red day`() {
        assertEquals(StartAdjust.NONE, StartAdjust.forToday(lighterWeek = false, zone = RecoveryZone.RED, ignoreRecovery = true))
    }

    @Test
    fun `a lighter week does not stack with a red day`() {
        val adjust = StartAdjust.forToday(lighterWeek = true, zone = RecoveryZone.RED, ignoreRecovery = false)
        assertEquals(StartAdjust(lighterWeek = true, dropOneSet = false, redRecovery = true), adjust)
        assertEquals("lighter", adjust.label)
    }

    @Test
    fun `a lighter week stays lighter when the red day is ignored`() {
        val adjust = StartAdjust.forToday(lighterWeek = true, zone = RecoveryZone.RED, ignoreRecovery = true)
        assertEquals(StartAdjust(lighterWeek = true), adjust)
    }
}
