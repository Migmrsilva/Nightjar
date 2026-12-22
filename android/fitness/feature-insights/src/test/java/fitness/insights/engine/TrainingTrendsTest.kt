package fitness.insights.engine

import fitness.daylog.HeartRateHistory
import fitness.daylog.HeartRateSample
import fitness.gym.logic.TrainingSession
import fitness.insights.engine.TestDays.TODAY
import fitness.insights.engine.TestDays.day
import fitness.insights.engine.TestDays.metrics
import fitness.insights.engine.TestDays.training
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import kotlin.math.exp

/** Training load in the insights (spec, "Training load"; D-051). */
class TrainingTrendsTest {

    private fun steady(from: Long, to: Long, bpm: Int, every: Long = 1) =
        (from..to step every).map { HeartRateSample(it, bpm) }

    @Test
    fun `TRIMP weights minutes by the heart-rate reserve`() {
        // 30 minutes at the middle of the reserve: 30 x 0.5 x 0.64 x e^(1.92 x 0.5).
        val trimp = Trimp.of(steady(0, 1800, 125), 0, 1800, restingHr = 50.0, maxHr = 200.0, female = false)!!
        assertEquals(30 * 0.5 * 0.64 * exp(1.92 * 0.5), trimp, 1e-6)
        val women = Trimp.of(steady(0, 1800, 125), 0, 1800, restingHr = 50.0, maxHr = 200.0, female = true)!!
        assertEquals(30 * 0.5 * 0.64 * exp(1.67 * 0.5), women, 1e-6)
        // Unknown sex uses Banister's original weighting.
        assertEquals(trimp, Trimp.of(steady(0, 1800, 125), 0, 1800, 50.0, 200.0, female = null)!!, 1e-9)
        // Below resting counts as nothing; above max as the max.
        assertEquals(0.0, Trimp.of(steady(0, 600, 40), 0, 600, 50.0, 200.0, null)!!, 0.0)
        assertEquals(10 * 0.64 * exp(1.92), Trimp.of(steady(0, 600, 220), 0, 600, 50.0, 200.0, null)!!, 1e-6)
    }

    @Test
    fun `TRIMP needs the strap to cover most of the session`() {
        // Readings every 5 s for the first half only.
        assertNull(Trimp.of(steady(0, 900, 140, every = 5), 0, 1800, 50.0, 190.0, null))
        // A dropped connection counts for at most a minute.
        val gappy = steady(0, 600, 140) + steady(1500, 1800, 140)
        assertNull(Trimp.of(gappy, 0, 1800, 50.0, 190.0, null))
        assertNull(Trimp.of(steady(0, 1800, 140), 0, 1800, 190.0, 190.0, null))
    }

    @Test
    fun `Theil-Sen slope is the middle of the pairwise slopes, so one odd session cannot swing it`() {
        val points = listOf(day(-60) to 100.0, day(-45) to 101.0, day(-30) to 102.0, day(-15) to 80.0, day(0) to 104.0)
        // Pairwise slopes mostly 1 kg per 15 days; the odd session pulls an ordinary fit down hard.
        assertEquals(1.0 / 15, TheilSen.slopePerDay(points)!!, 1e-9)
        assertNull(TheilSen.slopePerDay(listOf(day(0) to 1.0)))
        assertNull(TheilSen.slopePerDay(listOf(day(0) to 1.0, day(0) to 2.0)))
    }

    @Test
    fun `lifts show a monthly trend from three sessions`() {
        val days = TestDays.logs(-60, train = { o ->
            when (o) {
                -60 -> training(o, e1rm = mapOf("squat" to 100.0, "bench" to 80.0))
                -30 -> training(o, e1rm = mapOf("squat" to 102.0, "bench" to 81.0))
                0 -> training(o, e1rm = mapOf("squat" to 104.0))
                else -> null
            }
        })
        val lifts = InsightsEngine.lifts(days).associateBy { it.exerciseId }
        assertEquals(2.0 / 30 * TheilSen.DAYS_PER_MONTH, lifts.getValue("squat").slopeKgPerMonth!!, 1e-9)
        assertNull(lifts.getValue("bench").slopeKgPerMonth)
    }

    private fun session(offset: Int, minutes: Long, effort: Int?): TrainingSession {
        val start = day(offset).atTime(18, 0).toEpochSecond(ZoneOffset.UTC) * 1000
        return TrainingSession(offset.toLong(), start, start + minutes * 60_000, effort, effortFromRir = 7.0)
    }

    @Test
    fun `the week sums session load, hard sets and the load ratio`() {
        val days = TestDays.logs(-40, train = { o ->
            if (o % 2 == 0) training(o, sets = 10, sessions = listOf(session(o, 60, effort = if (o == 0) 9 else null))) else null
        })
        val week = InsightsEngine.week(days, TODAY)
        // Days -6, -4, -2 and 0: three at 7 x 60 from reps in reserve, today rated 9.
        assertEquals(4, week.sessions)
        assertEquals(1, week.ratedSessions)
        assertEquals(3 * 7 * 60 + 9 * 60.0, week.sessionLoad, 1e-9)
        assertEquals(40, week.hardSets)
        assertTrue(week.loadRatio!! in 0.8..1.3)
        assertNull(week.trimp)
    }

    @Test
    fun `the loader adds the heart-rate load to this week's sessions only`() = runTest {
        val asked = ArrayList<Pair<Long, Long>>()
        val heartRate = object : HeartRateHistory {
            override val maxHr: Int = 190
            override suspend fun samples(fromEpochSecond: Long, toEpochSecond: Long): List<HeartRateSample> {
                asked += fromEpochSecond to toEpochSecond
                return steady(fromEpochSecond, toEpochSecond, 120)
            }
        }
        val strap = object : fitness.daylog.RecoverySource {
            override suspend fun dailyMetrics(date: java.time.LocalDate) = null
            override suspend fun dailyMetricsRange(from: java.time.LocalDate, to: java.time.LocalDate) =
                (-30..0).associate { day(it) to metrics(it, rhr = 50) }
        }
        val report = InsightsLoader.load(
            strap,
            { (-20..0 step 5).map { o -> training(o, sessions = listOf(session(o, 30, effort = 7))) } },
            TODAY,
            heartRate = heartRate,
        )
        // Days -5 and 0 lie in the week; -10, -15 and -20 are not read.
        assertEquals(2, asked.size)
        val one = 30 * (70.0 / 140) * 0.64 * exp(1.92 * 70.0 / 140)
        assertEquals(2 * one, report.week.trimp!!, 1e-6)
        assertEquals(2, report.week.trimpSessions)
    }
}
