package com.noop.fork

import com.noop.analytics.UserProfile
import com.noop.analytics.VitalityEngine
import com.noop.data.DailyMetric
import com.noop.data.MetricSeriesRow
import com.noop.data.WorkoutRow
import com.noop.ui.aura.BodyAgeLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LongAgesTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 12, 22) // a Tuesday
    private val yesterday = today.minusDays(1)
    private val maxHr = 190.0

    private fun days(count: Int, strain: Double = 45.0, rhr: Int = 58, end: LocalDate = today) = (0L until count).map { i ->
        DailyMetric("d", end.minusDays(i).toString(), totalSleepMin = 440.0 + (i % 5) * 6, restingHr = rhr, avgHrv = 45.0, steps = 8000, strain = strain)
    }

    private fun session(day: LocalDate, sport: String, minutes: Int, avgHr: Int? = null, zones: String? = null): WorkoutRow {
        val start = day.atTime(18, 0).atZone(zone).toEpochSecond()
        return WorkoutRow("d", start, start + minutes * 60L, sport, "manual", durationS = minutes * 60.0, avgHr = avgHr, zonesJSON = zones)
    }

    /** Two lifts and two runs a week for [weeks] weeks, the last one [gapDays] before today. */
    private fun plan(weeks: Int, gapDays: Long = 1, run: Int = 60, lift: Int = 60) = (0L until weeks).flatMap { w ->
        val last = today.minusDays(gapDays + 7 * w)
        listOf(session(last, "Strength", lift), session(last.minusDays(3), "Bodybuilding", lift), session(last.minusDays(1), "Running", run, avgHr = 130), session(last.minusDays(4), "Cycling", run, avgHr = 130))
    }

    private fun window(days: List<DailyMetric>, workouts: List<WorkoutRow>) = LongAges.window(days, workouts, yesterday, 30.0, maxHr, zone)

    @Test
    fun aMonthOfNightsIsNeededAndTodayIsNotRead() {
        assertNull(window(days(28), emptyList())) // 28 rows, one of them today
        val w = window(days(29), emptyList())!!
        assertEquals(28, w.nights)
        assertEquals(yesterday, w.to)
        assertEquals(today.minusDays(28), w.from)
    }

    @Test
    fun aQuietFortnightDoesNotSwingEitherAge() {
        val history = days(200)
        val training = window(history, plan(27))!!
        val quiet = window(history.map { if (it.day > today.minusDays(14).toString()) it.copy(strain = 12.0) else it }, plan(25, gapDays = 15))!!
        assertEquals(LongAges.bodyAge(training)!!, LongAges.bodyAge(quiet)!!, 0.3)
        assertEquals(LongAges.fitnessAge(training, "male")!!, LongAges.fitnessAge(quiet, "male")!!, 0.5)
    }

    @Test
    fun trainingMakesTheBodyYoungerAndStoppingForGoodOlder() {
        val history = days(200)
        val none = LongAges.bodyAge(window(history, emptyList())!!)!!
        val trained = LongAges.bodyAge(window(history, plan(27))!!)!!
        val stopped = LongAges.bodyAge(window(history, plan(4, gapDays = 190))!!)!!
        assertTrue("$trained < $none", trained < none - 1.5)
        assertTrue("$stopped > $none", stopped > none + 1.5)
    }

    /** With no session on record training is unknown, so the number is NOOP's own over the longer window. */
    @Test
    fun withoutAnyWorkoutItIsTheEnginesOwnAnswer() {
        val w = window(days(120), emptyList())!!
        assertNull(w.training)
        assertEquals(VitalityEngine.compute(w.inputs)!!.bodyAge, LongAges.bodyAge(w)!!, 1e-9)
        assertEquals(VitalityEngine.compute(w.inputs)!!.vitality, LongAges.vitality(LongAges.bodyAge(w)!!, 30.0), 1e-9)
    }

    @Test
    fun factorsAddUpToTheBodyAgeWithTraining() {
        for (workouts in listOf(plan(27), plan(10, gapDays = 60, run = 20, lift = 10))) {
            val w = window(days(200, rhr = 66), workouts)!!
            val factors = BodyAgeLogic.factors(w)
            assertEquals(7, factors.size)
            assertEquals(LongAges.bodyAge(w)!!, 30.0 + factors.sumOf { it.years }, 1e-9)
        }
    }

    @Test
    fun trainingTermsAreZeroAtHalfTheDoseAndFlatAfterIt() {
        fun years(cardio: Double, strength: Double) = LongAges.trainingContributions(LongAges.Training(cardio, cardio, strength)).associate { it.key to it.lnHazard * LongAges.YEARS_PER_LN_HAZARD }
        assertEquals(0.0, years(75.0, 15.0).values.sumOf { kotlin.math.abs(it) }, 1e-9)
        assertEquals(LongAges.BEST_CARDIO_YEARS, years(150.0, 0.0)[LongAges.CARDIO]!!, 1e-9)
        assertEquals(years(150.0, 30.0), years(900.0, 400.0))
        assertEquals(-years(150.0, 30.0)[LongAges.STRENGTH]!!, years(0.0, 0.0)[LongAges.STRENGTH]!!, 1e-9)
        // The two published points, read back: relative risk 0.69 and 0.85.
        assertEquals(0.69, kotlin.math.exp((years(150.0, 0.0)[LongAges.CARDIO]!! - years(0.0, 0.0)[LongAges.CARDIO]!!) / LongAges.YEARS_PER_LN_HAZARD), 1e-9)
        assertEquals(0.85, kotlin.math.exp((years(0.0, 30.0)[LongAges.STRENGTH]!! - years(0.0, 0.0)[LongAges.STRENGTH]!!) / LongAges.YEARS_PER_LN_HAZARD), 1e-9)
    }

    @Test
    fun cardioCountsByWhatTheHeartDid() {
        fun counts(avg: Int? = null, zones: String? = null) = LongAges.intensity(session(today, "Running", 60, avg, zones), maxHr)
        assertEquals(0.0, counts(avg = 100), 0.0)
        assertEquals(1.0, counts(avg = 125), 0.0)
        assertEquals(2.0, counts(avg = 160), 0.0)
        assertEquals(0.0, counts(), 0.0)
        // Zones win over the average: 50 easy, 30 moderate, 20 hard.
        assertEquals(0.7, counts(avg = 160, zones = """{"zone1":50,"zone2":20,"zone3":10,"zone4":15,"zone5":5}"""), 1e-9)
        assertEquals(1.0, counts(avg = 125, zones = """{"zone1":0,"zone2":0,"zone3":0,"zone4":0,"zone5":0}"""), 0.0)
    }

    @Test
    fun weeksAreAveragedOverTheTimeThatWorkoutsAreKnownFor() {
        val from = yesterday.minusDays(181)
        val recent = LongAges.training(listOf(session(yesterday, "Strength", 80)), from, yesterday, maxHr, zone)!!
        assertEquals(20.0, recent.strengthMin, 1e-9) // one day of history is spread over four weeks
        val old = LongAges.training(listOf(session(from.minusDays(5), "Strength", 80), session(yesterday, "Yoga", 60)), from, yesterday, maxHr, zone)!!
        assertEquals(0.0, old.strengthMin, 0.0)
        assertEquals(0.0, old.cardioTotalMin, 0.0)
        assertNull(LongAges.training(listOf(session(today, "Strength", 80)), from, yesterday, maxHr, zone))
    }

    /** Imported strain passes the Effort cut-off on nearly every day, which is not exercise on nearly every day. */
    @Test
    fun onlyDaysWithASessionCountAsExercise() {
        val history = days(200)
        assertEquals(7, window(history, emptyList())!!.activeDaysPerWeek)
        assertEquals(4, window(history, plan(27))!!.activeDaysPerWeek)
        val short = plan(27) + (1L..180L).map { session(today.minusDays(it), "Walking", 5) }
        assertEquals(4, window(history, short)!!.activeDaysPerWeek)
    }

    @Test
    fun everyWeekIsStoredOnceUnderNoopsSaturday() {
        val rows = LongAges.rows(days(120), plan(16), UserProfile(age = 30.0, sex = "male"), "d-noop", today, maxHr, zone)
        assertEquals(rows.size, rows.map { it.day to it.key }.toSet().size)
        assertTrue(rows.all { LocalDate.parse(it.day).dayOfWeek == java.time.DayOfWeek.SATURDAY && it.deviceId == "d-noop" })
        assertEquals("2026-12-19", rows.maxOf { it.day })
        assertEquals(setOf("body_age", "vitality", "fitness_age"), rows.map { it.key }.toSet())
        val shown = LongAges.bodyAge(window(days(120), plan(16))!!)!!
        assertEquals(shown, rows.first { it.day == "2026-12-19" && it.key == "body_age" }.value, 1e-9)
    }

    @Test
    fun theSevenDayValueIsReplacedAndTheRestIsKept() {
        val stored = listOf(MetricSeriesRow("d", "2026-12-19", "fitness_age", 40.0), MetricSeriesRow("d", "2026-12-19", "vo2max_est", 45.0))
        val long = listOf(MetricSeriesRow("d", "2026-12-19", "fitness_age", 37.0), MetricSeriesRow("d", "2026-12-12", "fitness_age", 36.5))
        assertEquals(listOf(37.0, 45.0), LongAges.over(stored, long).map { it.value })
        assertEquals(stored, LongAges.over(stored, emptyList()))
    }

    @Test
    fun gainsNameTheFullTrainingDoseAndStopThere() {
        val little = BodyAgeLogic.gains(BodyAgeLogic.factors(window(days(200), plan(27, run = 10, lift = 5))!!)).map { it.key }
        assertTrue(LongAges.CARDIO in little && LongAges.STRENGTH in little)
        val plenty = BodyAgeLogic.gains(BodyAgeLogic.factors(window(days(200), plan(27, run = 90, lift = 60))!!)).map { it.key }
        assertFalse(LongAges.CARDIO in plenty || LongAges.STRENGTH in plenty)
        assertNotNull(little)
    }
}
