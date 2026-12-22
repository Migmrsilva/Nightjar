package fitness.insights.ui

import fitness.daylog.DailyMetrics
import fitness.daylog.FoodDay
import fitness.gym.library.Muscle
import fitness.insights.engine.DayLog
import fitness.insights.engine.Flag
import fitness.insights.engine.FlagKind
import fitness.insights.engine.InsightsEngine
import fitness.insights.engine.TestDays
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeekDigestTest {
    private val today = TestDays.TODAY

    @Test
    fun reportKeepsTheLastSevenDays() {
        val logs = TestDays.logs(-40, strap = { TestDays.metrics(it, recovery = 60.0) })
        val report = InsightsEngine.report(logs, today)
        assertEquals(7, report.days.size)
        assertEquals(TestDays.day(-6), report.days.first().date)
        assertEquals(today, report.days.last().date)
    }

    @Test
    fun listsEveryDayOfTheWeekEvenWithoutData() {
        val text = WeekDigest.of(InsightsEngine.report(TestDays.logs(-6), today))
        val dayLines = text.lines().filter { it.startsWith("- ") && it.contains("no strap data") }
        assertEquals(7, dayLines.size)
        assertTrue(text.startsWith("Week: Mon 30 Nov to Sun 6 Dec (today)."))
        assertTrue(text.contains("Training this week: none logged."))
        assertTrue(text.contains("Flags today: none."))
    }

    @Test
    fun dayLineReadsStrapTrainingFoodAndWeight() {
        val log = DayLog(
            date = today,
            strap = DailyMetrics(today, recovery = 61.6, hrvRmssdMs = 48.2, restingHr = 54, sleepDurationMin = 432.0, sleepEfficiencyPct = 91.0, strain = 12.44, steps = 8412),
            training = TestDays.training(0, sets = 18, volume = 6420.0, rir = 2.06),
            food = FoodDay(today, 2310.4, 142.0, 250.0, 80.0, entries = 6, lastMealMinutes = 1170, hasEstimate = true),
            body = fitness.gym.logic.BodyDay(today, 82.44, null),
        )
        assertEquals(
            "recovery 62%, HRV 48 ms, resting HR 54 bpm, sleep 7.2 h at 91% efficiency, strain 12.4, 8412 steps; " +
                "trained 18 working sets, 6420 kg, 2.1 reps in reserve; " +
                "ate 2310 kcal, 142 g protein, 250 g carbs, 80 g fat (includes estimates, so far); weighed 82.4 kg",
            WeekDigest.dayLine(log, isToday = true),
        )
    }

    @Test
    fun aDayWithoutFoodEntriesIsUnknownNotZero() {
        val log = DayLog(today, null, null, FoodDay(today, 0.0, 0.0, 0.0, 0.0, entries = 0, lastMealMinutes = null))
        assertEquals("no strap data; rest day; no food logged", WeekDigest.dayLine(log, isToday = false))
    }

    @Test
    fun numbersUseAPointAndNoGroupingWhateverTheLocale() {
        val before = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.GERMANY)
        try {
            val logs = TestDays.logs(-6, train = { if (it == 0) TestDays.training(0, volume = 12345.0, rir = 1.5, muscles = mapOf(Muscle.CHEST to 8)) else null })
            val text = WeekDigest.of(InsightsEngine.report(logs, today))
            assertTrue(text, text.contains("12345 kg lifted"))
            assertTrue(text, text.contains("average 1.5 reps in reserve"))
            assertTrue(text, text.contains("Hard sets per muscle, at 4 reps in reserve or fewer (aim 10 to 20 a week): chest 8."))
        } finally {
            java.util.Locale.setDefault(before)
        }
    }

    @Test
    fun averagesShowTheNormalOnlyOnceItIsReady() {
        val logs = TestDays.logs(-40, strap = { TestDays.metrics(it, hrv = if (it > -7) 40.0 else 50.0) })
        val text = WeekDigest.of(InsightsEngine.report(logs, today))
        assertTrue(text, text.contains("- HRV: 40 ms (normal 48 ms)"))
        val young = WeekDigest.of(InsightsEngine.report(TestDays.logs(-3, strap = { TestDays.metrics(it, hrv = 45.0) }), today))
        assertTrue(young, young.contains("- HRV: 45 ms (not enough days for a normal yet)"))
    }

    @Test
    fun flagsAreWrittenOut() {
        assertEquals(
            "under 6 h of sleep two nights running (5.4 h last night, 5.8 h the night before)",
            WeekDigest.flag(Flag(FlagKind.SHORT_SLEEP, 5.4, 5.8)),
        )
        assertEquals(
            "weight going down while the goal is to hold it: 7-day average from 82.0 kg to 80.9 kg in 14 days",
            WeekDigest.flag(Flag(FlagKind.WEIGHT_DRIFT, 80.9, 82.0, 14)),
        )
    }

    @Test
    fun liftsUseTheNamesTheUserSees() {
        val logs = TestDays.logs(
            -6,
            train = { if (it == -6 || it == 0) TestDays.training(it, e1rm = mapOf("bench_press" to if (it == 0) 97.5 else 92.5)) else null },
        )
        val text = WeekDigest.of(InsightsEngine.report(logs, today), mapOf("bench_press" to "Bench press"))
        assertTrue(text, text.contains("- Bench press: 92.5 kg to 97.5 kg (+5.0 kg, 2 sessions)"))
        assertFalse(text.contains("bench_press"))
    }
}
