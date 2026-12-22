package fitness.insights.debug

import org.junit.Assert.assertEquals
import org.junit.Test

class StrapDebugFormatTest {

    @Test
    fun `missing values show a dash`() {
        assertEquals(StrapDebugFormat.MISSING, StrapDebugFormat.recovery(null))
        assertEquals(StrapDebugFormat.MISSING, StrapDebugFormat.hrv(null))
        assertEquals(StrapDebugFormat.MISSING, StrapDebugFormat.restingHr(null))
        assertEquals(StrapDebugFormat.MISSING, StrapDebugFormat.sleep(null))
        assertEquals(StrapDebugFormat.MISSING, StrapDebugFormat.efficiency(null))
        assertEquals(StrapDebugFormat.MISSING, StrapDebugFormat.strain(null))
    }

    @Test
    fun `sleep minutes read as hours and padded minutes`() {
        assertEquals("7 h 05 min", StrapDebugFormat.sleep(425.0))
        assertEquals("0 h 59 min", StrapDebugFormat.sleep(59.4))
        assertEquals("8 h 00 min", StrapDebugFormat.sleep(479.6))
    }

    @Test
    fun `scores round to whole numbers and strain keeps one decimal`() {
        assertEquals("72 %", StrapDebugFormat.recovery(71.6))
        assertEquals("58 ms", StrapDebugFormat.hrv(58.4))
        assertEquals("51 bpm", StrapDebugFormat.restingHr(51))
        assertEquals("91 %", StrapDebugFormat.efficiency(90.8))
        assertEquals("10.5", StrapDebugFormat.strain(10.5))
    }
}
