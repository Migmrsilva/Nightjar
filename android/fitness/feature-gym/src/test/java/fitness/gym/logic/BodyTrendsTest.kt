package fitness.gym.logic

import fitness.gym.library.Muscle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class BodyTrendsTest {
    private val today = LocalDate.of(2026, 12, 20)

    /** Three weeks of daily weigh-ins drifting up 50 g a day from 80 kg, with a day missed each week. */
    private val threeWeeks: List<WeighIn> = (20 downTo 0).mapNotNull { back ->
        if (back % 7 == 3) null else WeighIn(today.minusDays(back.toLong()), 80.0 + (20 - back) * 0.05)
    }

    @Test
    fun theAverageIsTheMeanOfTheWeekIncludingToday() {
        val weighIns = listOf(
            WeighIn(today.minusDays(7), 90.0), // eight days back: outside the week
            WeighIn(today.minusDays(6), 81.0),
            WeighIn(today.minusDays(2), 80.0),
            WeighIn(today, 79.0),
        )
        val avg = BodyTrends.average7(weighIns, today)!!
        assertEquals(80.0, avg.kg, 1e-9)
        assertEquals(3, avg.weighIns)
    }

    @Test
    fun missingDaysAreLeftOutNotCountedAsZero() {
        val avg = BodyTrends.average7(listOf(WeighIn(today.minusDays(4), 82.0)), today)!!
        assertEquals(82.0, avg.kg, 0.0)
        assertEquals(1, avg.weighIns)
        assertNull(BodyTrends.average7(listOf(WeighIn(today.minusDays(7), 82.0)), today))
        assertNull(BodyTrends.average7(emptyList(), today))
    }

    @Test
    fun aFutureWeighInDoesNotCount() {
        assertNull(BodyTrends.average7(listOf(WeighIn(today.plusDays(1), 82.0)), today))
    }

    @Test
    fun theSeriesHasADayForEveryWeekWithAWeighIn() {
        val series = BodyTrends.averageSeries(threeWeeks, today.minusDays(20), today)
        assertEquals(21, series.size)
        assertEquals(today.minusDays(20), series.first().date)
        // The first day's week holds only that day.
        assertEquals(80.0, series.first().kg, 1e-9)
        // Rising 50 g a day, the average rises too.
        assertEquals(true, series.last().kg > series.first().kg)
    }

    @Test
    fun theChangeOverTwoWeeksComparesTwoAverages() {
        val change = BodyTrends.change(threeWeeks, today)!!
        assertEquals(today.minusDays(14), change.from.date)
        assertEquals(today, change.to.date)
        // Both weeks are six weigh-ins spaced like each other, so the averages are 14 days x 50 g apart.
        assertEquals(0.7, change.kg, 1e-9)
        assertEquals(0.7 / change.from.kg, change.fraction, 1e-12)
    }

    @Test
    fun aThinWeekIsNotCompared() {
        val thin = listOf(
            WeighIn(today.minusDays(14), 80.0), WeighIn(today.minusDays(15), 80.0),
            WeighIn(today, 82.0), WeighIn(today.minusDays(1), 82.0), WeighIn(today.minusDays(2), 82.0),
        )
        assertNull(BodyTrends.change(thin, today))
        val enough = thin + WeighIn(today.minusDays(16), 80.0)
        assertNotNull(BodyTrends.change(enough, today))
    }

    @Test
    fun daysCarryTheWeighInAndTheAverage() {
        val days = BodyTrends.days(threeWeeks, today.minusDays(4), today)
        assertEquals(5, days.size)
        val missed = days.first { it.date == today.minusDays(3) }
        assertNull(missed.weightKg)
        assertNotNull(missed.average7Kg)
        assertEquals(threeWeeks.last().kg, days.last().weightKg!!, 0.0)
        assertEquals(BodyTrends.average7(threeWeeks, today)!!.kg, days.last().average7Kg!!, 0.0)
    }

    @Test
    fun theWaistIsDueAWeekAfterTheLastAndAPhotoAMonthAfter() {
        assertEquals(today, BodyTrends.waistDue(emptyList(), today))
        val waist = listOf(
            Measurement(today.minusDays(9), MeasurementKind.WAIST, 86.0),
            Measurement(today.minusDays(2), MeasurementKind.WAIST, 85.5),
            Measurement(today, MeasurementKind.CHEST, 104.0),
        )
        assertEquals(today.plusDays(5), BodyTrends.waistDue(waist, today))

        assertEquals(today, BodyTrends.photoDue(emptyList(), today))
        val photos = listOf(ProgressPhoto(1, LocalDate.of(2026, 10, 31), 0, "a.jpg"), ProgressPhoto(2, LocalDate.of(2026, 11, 30), 0, "b.jpg"))
        assertEquals(LocalDate.of(2026, 12, 30), BodyTrends.photoDue(photos, today))
    }

    @Test
    fun latestTakesTheNewestOfEachKind() {
        val list = listOf(
            Measurement(today.minusDays(9), MeasurementKind.WAIST, 86.0),
            Measurement(today.minusDays(2), MeasurementKind.WAIST, 85.5),
            Measurement(today.minusDays(5), MeasurementKind.ARM, 38.0),
        )
        val latest = BodyTrends.latest(list)
        assertEquals(85.5, latest.getValue(MeasurementKind.WAIST).cm, 0.0)
        assertEquals(38.0, latest.getValue(MeasurementKind.ARM).cm, 0.0)
        assertNull(latest[MeasurementKind.NECK])
    }

    @Test
    fun parsingAcceptsACommaAndKeepsToTheRange() {
        assertEquals(81.4, BodyTrends.parse("81,4", BodyTrends.WEIGHT_RANGE_KG)!!, 1e-9)
        assertEquals(81.4, BodyTrends.parse(" 81.4 ", BodyTrends.WEIGHT_RANGE_KG)!!, 1e-9)
        assertNull(BodyTrends.parse("8", BodyTrends.WEIGHT_RANGE_KG))
        assertNull(BodyTrends.parse("814", BodyTrends.WEIGHT_RANGE_KG))
        assertNull(BodyTrends.parse("", BodyTrends.LENGTH_RANGE_CM))
        assertNull(BodyTrends.parse("8.1.4", BodyTrends.LENGTH_RANGE_CM))
        assertEquals(85.0, BodyTrends.parse("85", BodyTrends.LENGTH_RANGE_CM)!!, 0.0)
    }

    @Test
    fun measurementKeysRoundTrip() {
        MeasurementKind.entries.forEach { assertEquals(it, MeasurementKind.of(it.key)) }
        assertNull(MeasurementKind.of("ankle"))
        assertEquals(listOf(MeasurementKind.WAIST), MeasurementKind.entries.filter { it.weekly })
    }

    @Test
    fun strengthTrendsFollowEachMainLiftsBestSetPerSession() {
        fun day(back: Long, vararg e1rm: Pair<String, Double>) =
            TrainingDay(today.minusDays(back), 10, 1000.0, 2.0, 0.0, mapOf(Muscle.CHEST to 3), mapOf(*e1rm))
        val days = listOf(
            day(15, "Bench" to 100.0, "Squat" to 140.0),
            day(8, "Bench" to 102.5),
            day(1, "Bench" to 105.0, "Squat" to 145.0, "Deadlift" to 180.0),
        )
        val series = StrengthTrends.series(days)
        assertEquals(listOf("Bench", "Squat"), series.map { it.exerciseId })
        val bench = series.first()
        assertEquals(listOf(100.0, 102.5, 105.0), bench.points.map { it.second })
        assertEquals(100.0, bench.first, 0.0)
        assertEquals(105.0, bench.latest, 0.0)
        assertEquals(105.0, bench.best, 0.0)
        // From a week ago each lift has one session left, too few for a trend.
        assertEquals(emptyList<LiftSeries>(), StrengthTrends.series(days, from = today.minusDays(7)))
        assertEquals(listOf("Bench"), StrengthTrends.series(days, from = today.minusDays(10)).map { it.exerciseId })
    }

    @Test
    fun theSampleHasEnoughForEveryTrend() {
        val weighIns = BodySample.weighIns(today)
        assertEquals(true, weighIns.size >= 14)
        assertEquals(today, weighIns.last().date)
        assertEquals(true, weighIns.first().date <= today.minusDays(14))
        // Enough weigh-ins in both weeks for the two-week change.
        assertNotNull(BodyTrends.change(weighIns, today))
        val waist = BodySample.measurements(today).filter { it.kind == MeasurementKind.WAIST }
        assertEquals(true, waist.size >= 2)
        val lifts = StrengthTrends.series(BodySample.trainingDays(today), from = today.minusDays(13))
        assertEquals(3, lifts.size)
        // The same day always draws the same sample.
        assertEquals(weighIns, BodySample.weighIns(today))
    }
}

