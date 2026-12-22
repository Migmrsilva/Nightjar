package fitness.insights.engine

import fitness.daylog.JournalAnswer
import fitness.insights.engine.TestDays.TODAY
import fitness.insights.engine.TestDays.day
import fitness.insights.engine.TestDays.logs
import fitness.insights.engine.TestDays.metrics
import fitness.insights.engine.TestDays.training
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DayLogAndBaselineTest {

    @Test
    fun `journal answers land on the day they describe, mood on its own day`() {
        val journal = listOf(
            // Filed under the wake day: each describes the day before.
            JournalAnswer(day(0), "alcohol", "Alcohol", yes = true),
            JournalAnswer(day(0), "caffeine", "Caffeine", yes = false),
            JournalAnswer(day(-2), "alcohol", "Alcohol", yes = false, amount = 0.0),
            // Describes the day before the first day built: dropped.
            JournalAnswer(day(-3), "alcohol", "Alcohol", yes = true),
        )
        val mood = mapOf(day(0) to 3.0, day(-1) to 5.0, day(-2) to 0.0)
        val days = DayLogs.build(day(-3), TODAY, emptyMap(), emptyList(), journal = journal, mood = mood)
        assertEquals(setOf("alcohol", "caffeine"), days.single { it.date == day(-1) }.journal.keys)
        assertTrue(days.single { it.date == day(-1) }.journal.getValue("alcohol").yes)
        assertFalse(days.single { it.date == day(-3) }.journal.getValue("alcohol").yes)
        assertTrue(days.single { it.date == TODAY }.journal.isEmpty())
        assertTrue(days.single { it.date == day(-2) }.journal.isEmpty())
        assertEquals(day(-1), DayLogs.behaviourDay(journal.first()))
        assertEquals(3.0, days.last().mood!!, 0.0)
        assertEquals(5.0, days.single { it.date == day(-1) }.mood!!, 0.0)
        // Off the 1-5 scale: not a check-in.
        assertNull(days.single { it.date == day(-2) }.mood)
    }

    @Test
    fun `weight reads the day's weigh-in, with a 7-day average and a 30-day normal`() {
        assertEquals(listOf(Metric.WEIGHT), Metric.entries.filter { it.isBody })
        assertNull(Metric.WEIGHT.higherIsBetter)
        // 80 kg for a month, then 81 kg this week; a day without a weigh-in is left out.
        val days = logs(-36, weigh = { o -> if (o == -3) null else if (o >= -6) 81.0 else 80.0 })
        assertEquals(81.0, days.last().body!!.weightKg!!, 0.0)
        assertNull(days.single { it.date == day(-3) }.body)
        val b = Baselines.of(days, TODAY, Metric.WEIGHT)
        assertEquals(81.0, b.today!!, 0.0)
        assertEquals(81.0, b.avg7!!, 1e-9)
        // The normal is the 30 days before today: 24 at 80 kg and 5 at 81 kg, day -3 missing.
        assertEquals((24 * 80.0 + 5 * 81.0) / 29, b.normal30!!, 1e-9)
        assertTrue(b.normalReady)
        // Strap and food readers know nothing of weight.
        assertNull(Metric.WEIGHT.read(metrics(0, recovery = 50.0)))
        assertNull(Metric.HRV.read(days.last().body!!))
    }

    @Test
    fun `every strap metric reads its own field, in the units shown, with its direction`() {
        val m = fitness.daylog.DailyMetrics(
            date = TODAY, recovery = 61.0, hrvRmssdMs = 48.0, restingHr = 53, sleepDurationMin = 450.0,
            sleepEfficiencyPct = 91.0, strain = 12.5, deepSleepMin = 90.0, remSleepMin = 105.0, respRateBpm = 14.2,
            skinTempDevC = -0.3, spo2Pct = 96.0, steps = 8400,
        )
        val expected = mapOf(
            Metric.RECOVERY to (61.0 to true),
            Metric.HRV to (48.0 to true),
            Metric.RESTING_HR to (53.0 to false),
            Metric.SLEEP_HOURS to (7.5 to true),
            Metric.DEEP_SLEEP_HOURS to (1.5 to true),
            Metric.REM_SLEEP_HOURS to (1.75 to true),
            Metric.SLEEP_EFFICIENCY to (91.0 to true),
            Metric.RESP_RATE to (14.2 to null),
            Metric.SPO2 to (96.0 to true),
            Metric.SKIN_TEMP_DEV to (-0.3 to null),
            Metric.STRAIN to (12.5 to null),
            Metric.STEPS to (8400.0 to true),
        )
        assertEquals(Metric.entries.filterNot { it.isFood || it.isBody }.toSet(), expected.keys)
        for ((metric, value) in expected) {
            assertEquals(metric.name, value.first, metric.read(m)!!, 1e-9)
            assertEquals(metric.name, value.second, metric.higherIsBetter)
        }
        // A missing field stays missing rather than reading as zero.
        val empty = fitness.daylog.DailyMetrics(date = TODAY, recovery = 61.0)
        assertTrue(expected.keys.filter { it != Metric.RECOVERY }.all { it.read(empty) == null })
    }

    @Test
    fun `build makes one log per day, empty days included, training matched by date`() {
        val days = DayLogs.build(day(-3), TODAY, mapOf(day(-1) to metrics(-1, recovery = 50.0)), listOf(training(-2)))
        assertEquals(listOf(day(-3), day(-2), day(-1), TODAY), days.map { it.date })
        assertNull(days[0].strap)
        assertTrue(days[1].trained)
        assertEquals(5000.0, days[1].volumeKg, 0.0)
        assertEquals(50.0, days[2].strap!!.recovery!!, 0.0)
        assertEquals(0.0, days[3].volumeKg, 0.0)
        assertFalse(days[3].trained)
    }

    @Test
    fun `build is empty when the range runs backwards`() {
        assertTrue(DayLogs.build(TODAY, day(-1), emptyMap(), emptyList()).isEmpty())
    }

    @Test
    fun `a day of warm-ups only is not a training day, a day of intervals only is`() {
        assertFalse(DayLog(TODAY, null, training(0, sets = 0, intervalMinutes = 0.0)).trained)
        assertTrue(DayLog(TODAY, null, training(0, sets = 0, intervalMinutes = 5.0)).trained)
    }

    @Test
    fun `the week includes today and the normal is the thirty days before it`() {
        // HRV 100 for days -30..-1, 40 today.
        val days = logs(-40, strap = { o -> if (o >= -30) metrics(o, hrv = if (o == 0) 40.0 else 100.0) else metrics(o, hrv = 10.0) })
        val b = Baselines.of(days, TODAY, Metric.HRV)
        assertEquals(40.0, b.today!!, 0.0)
        assertEquals((40.0 + 6 * 100.0) / 7, b.avg7!!, 1e-9)
        assertEquals(100.0, b.normal30!!, 0.0)
        assertEquals(30, b.normalDays)
        assertEquals(-60.0, b.delta!!, 1e-9)
    }

    @Test
    fun `strain still counting today stays out of the week, but is shown as today`() {
        // Strain 10 on every whole day, 1 so far this morning.
        val days = logs(-40, strap = { o -> metrics(o, strain = if (o == 0) 1.0 else 10.0) })
        val b = Baselines.of(days, TODAY, Metric.STRAIN)
        assertEquals(1.0, b.today!!, 0.0)
        assertEquals(10.0, b.avg7!!, 1e-9)
        assertEquals(10.0, b.normal30!!, 1e-9)
        assertTrue(Metric.STEPS.growsThroughDay)
        assertFalse(Metric.HRV.growsThroughDay)
    }

    @Test
    fun `the normal is not ready on fewer than seven days, and delta waits for it`() {
        val days = logs(-6, strap = { o -> metrics(o, rhr = 50) })
        val b = Baselines.of(days, TODAY, Metric.RESTING_HR)
        assertEquals(6, b.normalDays)
        assertFalse(b.normalReady)
        assertNull(b.delta)

        val enough = Baselines.of(logs(-7, strap = { o -> metrics(o, rhr = 50) }), TODAY, Metric.RESTING_HR)
        assertTrue(enough.normalReady)
        assertEquals(0.0, enough.delta!!, 0.0)
    }

    @Test
    fun `days without the metric are left out, not counted as zero`() {
        val days = logs(-10, strap = { o -> if (o % 2 == 0) metrics(o, sleepHours = 8.0) else metrics(o, recovery = 50.0) })
        val b = Baselines.of(days, TODAY, Metric.SLEEP_HOURS)
        assertEquals(8.0, b.avg7!!, 0.0)
        assertEquals(8.0, b.normal30!!, 0.0)
        assertEquals(5, b.normalDays)
    }

    @Test
    fun `no data gives nulls`() {
        val b = Baselines.of(emptyList(), TODAY, Metric.RECOVERY)
        assertNull(b.today)
        assertNull(b.avg7)
        assertNull(b.normal30)
        assertEquals(0, b.normalDays)
    }

    @Test
    fun `units are converted for display`() {
        val m = metrics(0, sleepHours = 7.5).copy(deepSleepMin = 90.0, remSleepMin = 105.0, steps = 8000)
        assertEquals(7.5, Metric.SLEEP_HOURS.read(m)!!, 1e-9)
        assertEquals(1.5, Metric.DEEP_SLEEP_HOURS.read(m)!!, 1e-9)
        assertEquals(1.75, Metric.REM_SLEEP_HOURS.read(m)!!, 1e-9)
        assertEquals(8000.0, Metric.STEPS.read(m)!!, 0.0)
    }
}
