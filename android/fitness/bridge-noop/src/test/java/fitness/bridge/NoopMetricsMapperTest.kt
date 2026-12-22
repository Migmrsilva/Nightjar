package fitness.bridge

import fitness.daylog.DailyMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class NoopMetricsMapperTest {

    private val date = LocalDate.of(2026, 12, 6)

    @Test
    fun `full row converts every field to fork units`() {
        val row = NoopDayRow(
            day = "2026-12-06",
            recovery = 72.0,
            avgHrvMs = 58.4,
            restingHr = 51,
            totalSleepMin = 431.0,
            efficiency = 0.91,
            effort = 50.0,
        )

        val m = NoopMetricsMapper.toDailyMetrics(date, row)!!

        assertEquals(date, m.date)
        assertEquals(72.0, m.recovery!!, 1e-9)
        assertEquals(58.4, m.hrvRmssdMs!!, 1e-9)
        assertEquals(51, m.restingHr)
        assertEquals(431.0, m.sleepDurationMin!!, 1e-9)
        assertEquals(91.0, m.sleepEfficiencyPct!!, 1e-9)
        assertEquals(10.5, m.strain!!, 1e-9)
    }

    @Test
    fun `missing row means no strap data`() {
        assertNull(NoopMetricsMapper.toDailyMetrics(date, null))
    }

    @Test
    fun `row with no usable metric means no strap data`() {
        val row = NoopDayRow(day = "2026-12-06", avgHrvMs = Double.NaN, restingHr = 0, totalSleepMin = 0.0)
        assertNull(NoopMetricsMapper.toDailyMetrics(date, row))
    }

    @Test
    fun `partial row keeps what it has`() {
        // A WHOOP 5.0 night: sleep scored, no HRV baseline yet so no recovery.
        val row = NoopDayRow(day = "2026-12-06", totalSleepMin = 402.0, efficiency = 0.88)

        val m = NoopMetricsMapper.toDailyMetrics(date, row)

        assertEquals(DailyMetrics(date, sleepDurationMin = 402.0, sleepEfficiencyPct = 88.0), m)
    }

    @Test
    fun `effort maps linearly onto the 0 to 21 strain scale`() {
        assertEquals(0.0, NoopMetricsMapper.effortToStrain(0.0), 1e-9)
        assertEquals(21.0, NoopMetricsMapper.effortToStrain(100.0), 1e-9)
        assertEquals(14.7, NoopMetricsMapper.effortToStrain(70.0), 1e-9)
    }

    @Test
    fun `effort outside its scale is clamped`() {
        assertEquals(0.0, NoopMetricsMapper.effortToStrain(-3.0), 1e-9)
        assertEquals(21.0, NoopMetricsMapper.effortToStrain(140.0), 1e-9)
    }

    @Test
    fun `efficiency stored as a fraction becomes a percentage`() {
        assertEquals(0.0, NoopMetricsMapper.efficiencyPercent(0.0)!!, 1e-9)
        assertEquals(100.0, NoopMetricsMapper.efficiencyPercent(1.0)!!, 1e-9)
        assertEquals(93.0, NoopMetricsMapper.efficiencyPercent(0.93)!!, 1e-9)
    }

    @Test
    fun `efficiency already in percent is kept`() {
        assertEquals(87.0, NoopMetricsMapper.efficiencyPercent(87.0)!!, 1e-9)
        assertEquals(100.0, NoopMetricsMapper.efficiencyPercent(104.0)!!, 1e-9)
    }

    @Test
    fun `negative efficiency is dropped`() {
        assertNull(NoopMetricsMapper.efficiencyPercent(-0.2))
    }

    @Test
    fun `recovery outside 0 to 100 is clamped`() {
        val high = NoopMetricsMapper.toDailyMetrics(date, NoopDayRow(day = "2026-12-06", recovery = 101.5))
        val low = NoopMetricsMapper.toDailyMetrics(date, NoopDayRow(day = "2026-12-06", recovery = -1.0))
        assertEquals(100.0, high!!.recovery!!, 1e-9)
        assertEquals(0.0, low!!.recovery!!, 1e-9)
    }

    @Test
    fun `sleep stages, breathing, skin temperature, SpO2 and steps pass through`() {
        val row = NoopDayRow(
            day = "2026-12-06", deepMin = 82.0, remMin = 101.5, respRateBpm = 14.6,
            skinTempDevC = -0.4, spo2Pct = 96.5, steps = 8421,
        )
        val m = NoopMetricsMapper.toDailyMetrics(date, row)!!
        assertEquals(82.0, m.deepSleepMin!!, 1e-9)
        assertEquals(101.5, m.remSleepMin!!, 1e-9)
        assertEquals(14.6, m.respRateBpm!!, 1e-9)
        assertEquals(-0.4, m.skinTempDevC!!, 1e-9)
        assertEquals(96.5, m.spo2Pct!!, 1e-9)
        assertEquals(8421, m.steps)
    }

    @Test
    fun `out-of-range readings are dropped, not clamped`() {
        val row = NoopDayRow(
            day = "2026-12-06", recovery = 50.0, respRateBpm = 80.0, skinTempDevC = 9.0,
            spo2Pct = 40.0, steps = -3, deepMin = Double.NaN,
        )
        val m = NoopMetricsMapper.toDailyMetrics(date, row)!!
        assertNull(m.respRateBpm)
        assertNull(m.skinTempDevC)
        assertNull(m.spo2Pct)
        assertNull(m.steps)
        assertNull(m.deepSleepMin)
    }

    @Test
    fun `a row with only steps is still a day of data`() {
        assertEquals(1200, NoopMetricsMapper.toDailyMetrics(date, NoopDayRow(day = "2026-12-06", steps = 1200))!!.steps)
    }
}
