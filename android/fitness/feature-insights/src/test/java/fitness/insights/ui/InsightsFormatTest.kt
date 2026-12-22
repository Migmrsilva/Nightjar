package fitness.insights.ui

import fitness.insights.engine.Metric
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class InsightsFormatTest {

    @Test
    fun `numbers follow the locale and the requested decimals`() {
        assertEquals("7.5", InsightsFormat.number(7.46, 1, Locale.US))
        assertEquals("7,5", InsightsFormat.number(7.46, 1, Locale.GERMANY))
        assertEquals("12,340", InsightsFormat.number(12340.4, 0, Locale.US))
    }

    @Test
    fun `signed numbers get a plus only when they show above zero`() {
        assertEquals("+6.0", InsightsFormat.number(6.0, 1, Locale.US, signed = true))
        assertEquals("-0.3", InsightsFormat.number(-0.3, 1, Locale.US, signed = true))
        assertEquals("0.0", InsightsFormat.number(0.01, 1, Locale.US, signed = true))
    }

    @Test
    fun `every metric has a decimals rule`() {
        assertEquals(1, InsightsFormat.decimals(Metric.SLEEP_HOURS))
        assertEquals(0, InsightsFormat.decimals(Metric.RESTING_HR))
        Metric.entries.forEach { InsightsFormat.decimals(it) }
    }
}
