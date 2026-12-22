package fitness.insights.ui

import fitness.daylog.UsualRange
import fitness.insights.engine.Baseline
import fitness.insights.engine.Baselines
import fitness.insights.engine.Cause
import fitness.insights.engine.CauseKind
import fitness.insights.engine.Effect
import fitness.insights.engine.FlagKind
import fitness.insights.engine.Flags
import fitness.insights.engine.InsightsEngine
import fitness.insights.engine.Metric
import fitness.insights.engine.Outcome
import fitness.insights.engine.TestDays
import fitness.insights.engine.TestDays.TODAY
import fitness.insights.engine.TestDays.logs
import fitness.insights.engine.TestDays.metrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightsVisualsTest {
    private fun baseline(metric: Metric, today: Double?, low: Double? = 40.0, high: Double? = 60.0, days: Int = 30) =
        Baseline(metric, TODAY, today, today, 50.0, days, low, high)

    @Test
    fun `a value inside the usual range is usual, outside it depends on which way is better`() {
        assertEquals(Standing.USUAL, GaugeLogic.standing(baseline(Metric.HRV, 40.0)))
        assertEquals(Standing.USUAL, GaugeLogic.standing(baseline(Metric.HRV, 60.0)))
        assertEquals(Standing.WORSE, GaugeLogic.standing(baseline(Metric.HRV, 39.0)))
        assertEquals(Standing.BETTER, GaugeLogic.standing(baseline(Metric.HRV, 61.0)))
        assertEquals(Standing.WORSE, GaugeLogic.standing(baseline(Metric.RESTING_HR, 61.0)))
        assertEquals(Standing.BETTER, GaugeLogic.standing(baseline(Metric.RESTING_HR, 39.0)))
        assertEquals(Standing.HIGHER, GaugeLogic.standing(baseline(Metric.RESP_RATE, 61.0)))
        assertEquals(Standing.LOWER, GaugeLogic.standing(baseline(Metric.RESP_RATE, 39.0)))
    }

    @Test
    fun `nothing is judged without a value, a range or enough days`() {
        assertNull(GaugeLogic.standing(baseline(Metric.HRV, null)))
        assertNull(GaugeLogic.standing(baseline(Metric.HRV, 30.0, low = null)))
        assertNull(GaugeLogic.standing(baseline(Metric.HRV, 30.0, days = Baselines.MIN_NORMAL_DAYS - 1)))
    }

    @Test
    fun `the usual range is the middle of the gauge and the ends hold`() {
        assertEquals(0.3f, GaugeLogic.place(40.0, 40.0, 60.0), 1e-6f)
        assertEquals(0.5f, GaugeLogic.place(50.0, 40.0, 60.0), 1e-6f)
        assertEquals(0.7f, GaugeLogic.place(60.0, 40.0, 60.0), 1e-6f)
        assertEquals(0f, GaugeLogic.place(-500.0, 40.0, 60.0), 0f)
        assertEquals(1f, GaugeLogic.place(500.0, 40.0, 60.0), 0f)
        // A metric that never moves has no width to place a value in.
        assertEquals(0.5f, GaugeLogic.place(50.0, 50.0, 50.0), 0f)
        assertEquals(1f, GaugeLogic.place(51.0, 50.0, 50.0), 0f)
    }

    private fun effect(outcome: Outcome, estimate: Double, low: Double, high: Double) = Effect(
        Cause(CauseKind.JOURNAL, "x", "X?"), outcome, 1, estimate, low, high, 0.01, 60, 20, 40, estimate, estimate, emptySet(), false, found = true,
    )

    @Test
    fun `bars of one unit share a scale, and a small effect stays a small bar`() {
        val big = effect(Outcome.RECOVERY, -20.0, -25.0, -15.0)
        val small = effect(Outcome.RECOVERY, 5.0, 2.0, 8.0)
        val bpm = effect(Outcome.RESTING_HR, 1.0, 0.5, 1.5)
        val all = listOf(big, small, bpm)
        assertEquals(25.0, ImpactScale.of(all, big), 1e-9)
        assertEquals(25.0, ImpactScale.of(all, small), 1e-9)
        assertEquals(5.0, ImpactScale.of(all, bpm), 1e-9)
        assertEquals(0.2f, GaugeLogic.share(5.0, ImpactScale.of(all, small)), 1e-6f)
    }

    @Test
    fun `a higher resting heart rate is the only higher that is bad`() {
        assertFalse(ImpactScale.good(effect(Outcome.RESTING_HR, 2.0, 1.0, 3.0)))
        assertTrue(ImpactScale.good(effect(Outcome.RESTING_HR, -2.0, -3.0, -1.0)))
        assertTrue(ImpactScale.good(effect(Outcome.RECOVERY, 2.0, 1.0, 3.0)))
        assertFalse(ImpactScale.good(effect(Outcome.MOOD, -0.5, -0.8, -0.2)))
    }

    /** One screen once gave HRV as 31 ms against 39 in the flag and 32 against 38 in the table (D-062). */
    @Test
    fun `the tile and the flag give the same HRV week and the same normal`() {
        val days = logs(-70, strap = { o ->
            metrics(o, hrv = if (o >= -6) listOf(55.0, 62.0, 71.0, 58.0)[Math.floorMod(o, 4)] else listOf(80.0, 100.0, 120.0, 100.0)[Math.floorMod(o, 4)])
        })
        val report = InsightsEngine.report(days, TODAY)
        val flag = report.flags.single { it.kind == FlagKind.HRV_DOWN }
        val tile = report.baseline(Metric.HRV)
        assertEquals(flag.value!!, tile.avg7!!, 1e-9)
        assertEquals(flag.reference!!, tile.normal30!!, 1e-9)
    }

    @Test
    fun `the tile and the flag give the same resting heart rate normal`() {
        val days = logs(-70, strap = { o -> metrics(o, rhr = if (o == 0) 75 else if (o < -30) 52 else 56) })
        val report = InsightsEngine.report(days, TODAY)
        val flag = report.flags.single { it.kind == FlagKind.RESTING_HR_UP }
        val tile = report.baseline(Metric.RESTING_HR)
        assertEquals(flag.value!!, tile.today!!, 0.0)
        assertEquals(flag.reference!!, tile.normal30!!, 1e-9)
        assertEquals(Standing.WORSE, GaugeLogic.standing(tile))
    }

    @Test
    fun `without a formed 60-day normal the tiles keep the 30-day one`() {
        val days = logs(-8, strap = { o -> metrics(o, hrv = 60.0 + o, rhr = 55) })
        assertNull(Flags.hrvBand(days.associateBy { it.date }, TODAY))
        assertEquals(Baselines.of(days, TODAY, Metric.HRV), Baselines.shown(days, TODAY).first { it.metric == Metric.HRV })
    }

    @Test
    fun `the usual range is the one a metric's own page draws`() {
        val days = logs(-119, strap = { o -> metrics(o, hrv = if (o < -90) 300.0 else if (o == 0) 20.0 else 40.0 + Math.floorMod(o, 11)) })
        val tile = Baselines.shown(days, TODAY).first { it.metric == Metric.HRV }
        val range = UsualRange.before(TODAY, days.associate { it.date to it.strap!!.hrvRmssdMs!! })!!
        assertEquals(range.low, tile.low!!, 0.0)
        assertEquals(range.high, tile.high!!, 0.0)
        // Neither today's 20 nor the days over 90 ago move it.
        assertEquals(41.0, tile.low!!, 0.2)
        assertEquals(49.0, tile.high!!, 0.2)
        assertEquals(Standing.WORSE, GaugeLogic.standing(tile))
    }

    @Test
    fun `a lift keeps each session's estimate in order for its line`() {
        val days = logs(-20, strap = { null }, train = { o ->
            when (o) { -14 -> TestDays.training(o, e1rm = mapOf("squat" to 100.0)); -7 -> TestDays.training(o, e1rm = mapOf("squat" to 97.5)); 0 -> TestDays.training(o, e1rm = mapOf("squat" to 105.0)); else -> null }
        })
        assertEquals(listOf(100.0, 97.5, 105.0), InsightsEngine.lifts(days).single().history)
    }
}
