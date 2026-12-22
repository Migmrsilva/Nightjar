package fitness.insights.engine

import fitness.daylog.DailyMetrics
import fitness.daylog.JournalAnswer
import fitness.daylog.RecoverySource
import fitness.daylog.RecoveryZone
import fitness.daylog.SelfReportSource
import fitness.gym.library.Muscle
import fitness.insights.engine.TestDays.TODAY
import fitness.insights.engine.TestDays.day
import fitness.insights.engine.TestDays.logs
import fitness.insights.engine.TestDays.metrics
import fitness.insights.engine.TestDays.training
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class InsightsEngineTest {

    @Test
    fun `the week is the last seven days with today`() {
        val days = logs(-10, train = { o ->
            when (o) {
                -7 -> training(o, sets = 99, volume = 99999.0)
                -6 -> training(o, sets = 12, volume = 4000.0, rir = 2.0, muscles = mapOf(Muscle.QUADRICEPS to 8, Muscle.HAMSTRINGS to 4))
                -3 -> training(o, sets = 18, volume = 6000.0, rir = 1.0, intervalMinutes = 5.0, muscles = mapOf(Muscle.CHEST to 9, Muscle.QUADRICEPS to 2))
                -1 -> training(o, sets = 0, volume = 0.0, rir = null, intervalMinutes = 6.0)
                else -> null
            }
        })
        val week = InsightsEngine.week(days, TODAY)
        assertEquals(3, week.workouts)
        assertEquals(30, week.workingSets)
        assertEquals(10000.0, week.volumeKg, 0.0)
        assertEquals(2, week.intervalSessions)
        assertEquals(11.0, week.intervalHardMinutes, 1e-9)
        // (2 x 12 + 1 x 18) / 30.
        assertEquals(1.4, week.averageRir!!, 1e-9)
        assertEquals(mapOf(Muscle.QUADRICEPS to 10, Muscle.HAMSTRINGS to 4, Muscle.CHEST to 9), week.setsByMuscle)
    }

    @Test
    fun `an empty week has no average RIR`() {
        val week = InsightsEngine.week(logs(-3), TODAY)
        assertEquals(0, week.workouts)
        assertNull(week.averageRir)
        assertTrue(week.setsByMuscle.isEmpty())
    }

    @Test
    fun `lift trends need two sessions and run from first to latest`() {
        val days = logs(-20, train = { o ->
            when (o) {
                -20 -> training(o, e1rm = mapOf("bench" to 80.0, "squat" to 100.0))
                -10 -> training(o, e1rm = mapOf("bench" to 84.0))
                -2 -> training(o, e1rm = mapOf("bench" to 86.0, "row" to 70.0))
                else -> null
            }
        })
        val lifts = InsightsEngine.lifts(days)
        assertEquals(listOf("bench"), lifts.map { it.exerciseId })
        val bench = lifts.single()
        assertEquals(80.0, bench.first, 0.0)
        assertEquals(86.0, bench.latest, 0.0)
        assertEquals(6.0, bench.change, 0.0)
        assertEquals(3, bench.sessions)
        assertEquals(day(-20), bench.firstDate)
        assertEquals(day(-2), bench.latestDate)
    }

    @Test
    fun `the report takes today's zone and ignores days after today`() {
        val days = logs(-3, strap = { o -> metrics(o, recovery = 25.0) }) +
            DayLog(day(1), metrics(1, recovery = 90.0), null)
        val report = InsightsEngine.report(days, TODAY)
        assertEquals(RecoveryZone.RED, report.zone)
        assertEquals(25.0, report.baseline(Metric.RECOVERY).today!!, 0.0)
        assertEquals(FlagKind.RED_STREAK, report.notification!!.kind)
        assertEquals(Metric.entries.size, report.baselines.size)
        assertTrue(report.effects.findings.isEmpty())
        assertEquals(EffectsReport.EMPTY, InsightsEngine.report(days, TODAY, effects = false).effects)
    }

    @Test
    fun `the loader reads the window once from each store`() = runTest {
        var asked: Pair<LocalDate, LocalDate>? = null
        var trainingFrom: LocalDate? = null
        val source = object : RecoverySource {
            override suspend fun dailyMetrics(date: LocalDate): DailyMetrics? = error("range read expected")
            override suspend fun dailyMetricsRange(from: LocalDate, to: LocalDate): Map<LocalDate, DailyMetrics> {
                asked = from to to
                return mapOf(TODAY to metrics(0, recovery = 80.0))
            }
        }
        val report = InsightsLoader.load(source, { from -> trainingFrom = from; listOf(training(-1), training(1)) }, TODAY)
        val from = TODAY.minusDays(InsightsEngine.HISTORY_DAYS - 1)
        assertEquals(from to TODAY, asked)
        assertEquals(from, trainingFrom)
        assertEquals(RecoveryZone.GREEN, report.zone)
        assertEquals(1, report.week.workouts)
    }

    @Test
    fun `the loader reads the journal and mood over the whole history`() = runTest {
        var journalAsked: Pair<LocalDate, LocalDate>? = null
        var moodAsked: Pair<LocalDate, LocalDate>? = null
        val reports = object : SelfReportSource {
            override suspend fun journal(from: LocalDate, to: LocalDate): List<JournalAnswer> {
                journalAsked = from to to
                // Filed under this morning: it describes yesterday.
                return listOf(JournalAnswer(TODAY, "alcohol", "Alcohol", yes = true))
            }

            override suspend fun mood(from: LocalDate, to: LocalDate): Map<LocalDate, Double> {
                moodAsked = from to to
                return mapOf(TODAY to 4.0)
            }
        }
        val report = InsightsLoader.load(null, { emptyList() }, TODAY, selfReports = reports)
        val from = TODAY.minusDays(InsightsEngine.HISTORY_DAYS - 1)
        assertEquals(from.plusDays(1) to TODAY, journalAsked)
        assertEquals(from to TODAY, moodAsked)
        assertTrue(report.days.single { it.date == day(-1) }.journal.getValue("alcohol").yes)
        assertTrue(report.days.single { it.date == TODAY }.journal.isEmpty())
        assertEquals(4.0, report.days.last().mood!!, 0.0)
    }

    @Test
    fun `the report's recent parts ignore history before the window`() {
        val old = -InsightsEngine.WINDOW_DAYS.toInt()
        val days = logs(old - 30, train = { o -> if (o <= old) training(o, e1rm = mapOf("squat" to 100.0)) else if (o == -1) training(o, e1rm = mapOf("squat" to 120.0)) else null })
        val report = InsightsEngine.report(days, TODAY)
        // Only day -1 lies in the window, so the squat has one session there and shows no trend.
        assertTrue(report.lifts.isEmpty())
    }

    @Test
    fun `the loader works without a strap`() = runTest {
        val report = InsightsLoader.load(null, { listOf(training(0)) }, TODAY)
        assertNull(report.zone)
        assertEquals(1, report.week.workouts)
        assertTrue(report.flags.isEmpty())
    }
}
