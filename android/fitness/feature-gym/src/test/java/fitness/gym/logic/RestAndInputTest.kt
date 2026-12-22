package fitness.gym.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class RestAndInputTest {

    @Test
    fun `rest is 2 minutes after compounds and 90 seconds after accessories unless the exercise says otherwise`() {
        val rest = RestDefaults()
        assertEquals(120, rest.secondsFor(isCompound = true, override = null))
        assertEquals(90, rest.secondsFor(isCompound = false, override = null))
        assertEquals(45, rest.secondsFor(isCompound = true, override = 45))
        assertEquals(150, RestDefaults(compoundSeconds = 150).secondsFor(isCompound = true, override = null))
        assertEquals(RestDefaults.MIN_SECONDS, RestDefaults.clamp(1))
        assertEquals(RestDefaults.MAX_SECONDS, RestDefaults.clamp(10_000))
    }

    @Test
    fun `countdown rounds up and never goes negative`() {
        val c = RestCountdown.start(now = 10_000, seconds = 90)
        assertEquals(90, c.totalSeconds)
        assertEquals(90, c.secondsLeft(10_000))
        assertEquals(90, c.secondsLeft(10_001))
        assertEquals(1, c.secondsLeft(99_999))
        assertEquals(0, c.secondsLeft(100_000))
        assertEquals(0, c.secondsLeft(200_000))
        assertFalse(c.isOver(99_999))
        assertTrue(c.isOver(100_000))
    }

    @Test
    fun `adjusting the countdown adds time and cannot end it in the past`() {
        val c = RestCountdown.start(now = 0, seconds = 60)
        assertEquals(75, c.adjusted(15, now = 0).secondsLeft(0))
        assertEquals(45, c.adjusted(-15, now = 0).secondsLeft(0))
        assertEquals(0, c.adjusted(-600, now = 30_000).secondsLeft(30_000))
        assertEquals("1:30", RestCountdown.format(90))
        assertEquals("0:05", RestCountdown.format(5))
        assertEquals("10:00", RestCountdown.format(600))
    }

    @Test
    fun `weights accept a comma or a point`() {
        assertEquals(82.5, NumberInput.parseWeightKg("82,5")!!, 0.0)
        assertEquals(82.5, NumberInput.parseWeightKg(" 82.5 ")!!, 0.0)
        assertEquals(80.0, NumberInput.parseWeightKg("80")!!, 0.0)
        assertEquals(0.0, NumberInput.parseWeightKg("-0")!!, 0.0)
        assertNull(NumberInput.parseWeightKg(""))
        assertNull(NumberInput.parseWeightKg("8,2,5"))
        assertNull(NumberInput.parseWeightKg("-5"))
        assertNull(NumberInput.parseWeightKg("abc"))
        assertNull(NumberInput.parseWeightKg("NaN"))
        assertNull(NumberInput.parseWeightKg("1001"))
    }

    @Test
    fun `reps are whole numbers`() {
        assertEquals(8, NumberInput.parseReps(" 8"))
        assertEquals(0, NumberInput.parseReps("0"))
        assertNull(NumberInput.parseReps("8.5"))
        assertNull(NumberInput.parseReps("-1"))
        assertNull(NumberInput.parseReps(""))
    }

    @Test
    fun `weights show without trailing zeros in the phone's own decimal style`() {
        assertEquals("80", NumberInput.formatWeight(80.0, Locale.UK))
        assertEquals("82.5", NumberInput.formatWeight(82.5, Locale.UK))
        assertEquals("82,5", NumberInput.formatWeight(82.5, Locale("de", "DE")))
        assertEquals("81.25", NumberInput.formatWeight(81.25, Locale.UK))
        assertEquals("0", NumberInput.formatWeight(0.0, Locale.UK))
    }
}
