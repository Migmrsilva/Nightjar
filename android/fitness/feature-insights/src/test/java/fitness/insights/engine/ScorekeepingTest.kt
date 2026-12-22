package fitness.insights.engine

import fitness.daylog.DailyMetrics
import fitness.daylog.JournalAnswer
import fitness.insights.engine.TestDays.TODAY
import fitness.insights.engine.TestDays.day
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** Scorekeeping (spec, "Scorekeeping"; D-053). */
class ScorekeepingTest {
    /**
     * [days] of history with a resting heart rate spike every 15th day; the two mornings after each spike get
     * [afterSpike] recovery, every other morning 65 with some noise.
     */
    private fun spikes(afterSpike: Double, days: Int = 400): List<DayLog> {
        val r = Random(5)
        val from = -(days - 1)
        val spike = (from..0).filter { (it - from) % 15 == 14 }.toSet()
        val metrics = (from..0).map { o ->
            val recovery = if (o - 1 in spike || o - 2 in spike) afterSpike else 65.0 + 5.0 * r.nextGaussian()
            DailyMetrics(day(o), recovery = recovery, restingHr = if (o in spike) 60 else 50 + r.nextInt(2))
        }.associateBy { it.date }
        return DayLogs.build(day(from), TODAY, metrics, emptyList())
    }

    @Test
    fun `a flag followed by low mornings has a good record`() {
        val days = spikes(afterSpike = 30.0)
        val records = Scorekeeping.flags(days, TODAY, TODAY.minusDays(364), null, true)
        val rhr = records.single { it.kind == FlagKind.RESTING_HR_UP }.record
        // About 24 spikes in the year; the last may have no next morning yet.
        assertTrue(rhr.flagged in 23..25)
        assertEquals(rhr.flagged, rhr.followed)
        assertTrue(rhr.baseRate!! < 0.6)
        assertFalse(rhr.unreliable)
    }

    @Test
    fun `a flag kind no better than usual after 20 flags is unreliable`() {
        val days = spikes(afterSpike = 90.0)
        val rhr = Scorekeeping.flags(days, TODAY, TODAY.minusDays(364), null, true).single { it.kind == FlagKind.RESTING_HR_UP }.record
        assertTrue(rhr.flagged >= Scorekeeping.MIN_FLAGS)
        assertEquals(0, rhr.followed)
        assertTrue(rhr.unreliable)
    }

    @Test
    fun `under 20 flags nothing is marked unreliable`() {
        assertFalse(Record(flagged = 19, followed = 0, days = 300, baseRate = 0.4).unreliable)
        assertTrue(Record(flagged = 20, followed = 8, days = 300, baseRate = 0.4).unreliable)
        assertFalse(Record(flagged = 20, followed = 9, days = 300, baseRate = 0.4).unreliable)
    }

    @Test
    fun `beyond normal is half an SD from the 30 days before`() {
        val values = (1..30).associate { day(-it) to if (it % 2 == 0) 55.0 else 65.0 } + (TODAY to 57.0)
        // Mean 60, SD 5.08: the line is at 57.46.
        assertEquals(true, Scorekeeping.beyond(values, TODAY, Direction.BELOW))
        assertEquals(false, Scorekeeping.beyond(values + (TODAY to 58.0), TODAY, Direction.BELOW))
        assertEquals(true, Scorekeeping.beyond(values + (TODAY to 63.0), TODAY, Direction.ABOVE))
        assertNull(Scorekeeping.beyond(mapOf(TODAY to 50.0, day(-1) to 60.0), TODAY, Direction.BELOW))
    }

    @Test
    fun `a next-day effect is checked only on the days after the ones that found it`() {
        val r = Random(9)
        val from = -399
        val alcohol = (from..0).associateWith { r.nextDouble() < 0.3 }
        val metrics = (from..0).map { o ->
            DailyMetrics(day(o), recovery = 60.0 + 8.0 * r.nextGaussian() - (if (alcohol[o - 1] == true) 15.0 else 0.0))
        }.associateBy { it.date }
        val journal = (from until 0).map { o -> JournalAnswer(day(o + 1), "alcohol?", "Alcohol?", yes = alcohol.getValue(o)) }
        val days = DayLogs.build(day(from), TODAY, metrics, emptyList(), journal = journal)

        val current = Effects.of(days, TODAY)
        val scores = Scorekeeping.of(days, TODAY, null, true, current)
        val p = scores.predictions.single { it.effect.cause.journalKey == "alcohol?" && it.effect.outcome == Outcome.RECOVERY }
        assertEquals(1, p.effect.lag)
        assertTrue(p.stillShown)
        assertEquals(TODAY.minusDays(89), scores.holdoutFrom)
        // Only yes days in the held-out 90 days count, and they mostly land below normal.
        val heldYes = (-89..-1).count { alcohol.getValue(it) }
        assertTrue(p.record.flagged in heldYes - 2..heldYes)
        assertTrue(p.record.rate!! > p.record.baseRate!! + 0.2)
    }
}
