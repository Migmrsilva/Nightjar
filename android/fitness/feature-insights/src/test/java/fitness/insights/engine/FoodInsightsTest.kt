package fitness.insights.engine

import fitness.insights.engine.TestDays.TODAY
import fitness.insights.engine.TestDays.day
import fitness.insights.engine.TestDays.food
import fitness.insights.engine.TestDays.logs
import fitness.insights.engine.TestDays.metrics
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Food in the insights (spec "DayLog", "Flags", "Statistics"; D-035). */
class FoodInsightsTest {

    // --- DayLog ---

    @Test
    fun dayLogsJoinFoodByDate() {
        val days = logs(-2, eat = { o -> if (o == -1) food(o, kcal = 2000.0) else null })
        assertNull(days.first { it.date == day(-2) }.food)
        assertEquals(2000.0, days.first { it.date == day(-1) }.food!!.kcal, 0.0)
        assertTrue(days.first { it.date == day(-1) }.foodLogged)
        assertFalse(days.first { it.date == TODAY }.foodLogged)
    }

    @Test
    fun aDayWithNoEntriesIsUnknownNotZero() {
        val empty = DayLog(TODAY, null, null, food(0, kcal = 0.0, protein = 0.0, entries = 0))
        assertFalse(empty.foodLogged)
        assertNull(Metric.CALORIES.read(empty))
        assertNull(Metric.PROTEIN.read(empty))
    }

    @Test
    fun onlyDaysTickedCompleteCount() {
        val open = DayLog(day(-1), null, null, food(-1, protein = 90.0, complete = false))
        assertTrue(open.foodLogged)
        assertFalse(open.foodComplete)
        assertNull(Metric.PROTEIN.read(open))
        // Three low days, the middle one not ticked: the run is broken, so protein is not flagged.
        val days = logs(-3, eat = { o -> if (o < 0) food(o, protein = 90.0, complete = o != -2) else null })
        assertTrue(Flags.of(days, TODAY, proteinTargetG = 150).none { it.kind == FlagKind.PROTEIN_LOW })
        val ticked = logs(-3, eat = { o -> if (o < 0) food(o, protein = 90.0) else null })
        assertTrue(Flags.of(ticked, TODAY, proteinTargetG = 150).any { it.kind == FlagKind.PROTEIN_LOW })
        assertTrue(ticked.first { it.date == day(-1) }.foodComplete)
    }

    @Test
    fun foodMetricsReadFoodAndStrapMetricsReadTheStrap() {
        val log = DayLog(TODAY, metrics(0, recovery = 70.0), null, food(0, kcal = 2100.0, protein = 160.0))
        assertEquals(2100.0, Metric.CALORIES.read(log)!!, 0.0)
        assertEquals(160.0, Metric.PROTEIN.read(log)!!, 0.0)
        assertEquals(70.0, Metric.RECOVERY.read(log)!!, 0.0)
        assertNull(Metric.PROTEIN.read(metrics(0, recovery = 70.0)))
        assertTrue(Metric.CALORIES.isFood && Metric.PROTEIN.isFood)
        assertFalse(Metric.entries.filterNot { it == Metric.CALORIES || it == Metric.PROTEIN }.any { it.isFood })
    }

    // --- Baselines ---

    @Test
    fun foodBaselinesStartFromYesterdayAndLeaveTodayOut() {
        // Protein 100 g on day -1, 120 g the six days before, 140 g on days -8..-37. Today, half logged, is 30 g.
        val days = logs(-40, eat = { o ->
            when {
                o == 0 -> food(o, protein = 30.0)
                o == -1 -> food(o, protein = 100.0)
                o in -7..-2 -> food(o, protein = 120.0)
                o in -37..-8 -> food(o, protein = 140.0)
                else -> null
            }
        })
        val b = Baselines.of(days, TODAY, Metric.PROTEIN)
        assertEquals(day(-1), b.day)
        assertEquals(100.0, b.today!!, 0.0)
        assertEquals((100.0 + 6 * 120.0) / 7, b.avg7!!, 1e-9)
        // The normal is the 30 days before yesterday, -2..-31: six days of 120 g and 24 of 140 g.
        assertEquals((6 * 120.0 + 24 * 140.0) / 30, b.normal30!!, 1e-9)
        assertEquals(30, b.normalDays)
        assertTrue(b.normalReady)
        assertEquals(100.0 - 136.0, b.delta!!, 1e-9)
    }

    @Test
    fun unloggedDaysAreLeftOutOfFoodBaselines() {
        // Logged every other day; the gaps (null, or opened with no entries) must not pull the averages to 0.
        val days = logs(-31, eat = { o ->
            when {
                o == 0 -> null
                o % 2 == 0 -> food(o, kcal = 0.0, protein = 0.0, entries = 0)
                else -> food(o, kcal = 2500.0)
            }
        })
        val b = Baselines.of(days, TODAY, Metric.CALORIES)
        assertEquals(2500.0, b.today!!, 0.0)
        assertEquals(2500.0, b.avg7!!, 0.0)
        assertEquals(2500.0, b.normal30!!, 0.0)
        assertEquals(15, b.normalDays)
    }

    @Test
    fun foodNormalWaitsForSevenLoggedDays() {
        val days = logs(-10, eat = { o -> if (o in -7..-2) food(o) else null })
        val b = Baselines.of(days, TODAY, Metric.CALORIES)
        assertNull(b.today)
        assertEquals(6, b.normalDays)
        assertFalse(b.normalReady)
        assertNull(b.delta)
    }

    @Test
    fun strapBaselinesStillReadToday() {
        val b = Baselines.of(logs(-3, strap = { o -> metrics(o, hrv = 50.0 + o) }), TODAY, Metric.HRV)
        assertEquals(TODAY, b.day)
        assertEquals(50.0, b.today!!, 0.0)
    }

    // --- Protein flag ---

    private fun proteinFlag(days: List<DayLog>, target: Int? = 160) =
        Flags.of(days, TODAY, target).firstOrNull { it.kind == FlagKind.PROTEIN_LOW }

    @Test
    fun threeLoggedDaysUnderTargetRaiseTheFlag() {
        val days = logs(-5, eat = { o ->
            when (o) {
                0 -> food(o, protein = 20.0) // today, still being eaten: never counts
                -1 -> food(o, protein = 120.0)
                -2 -> food(o, protein = 140.0)
                -3 -> food(o, protein = 130.0)
                else -> food(o, protein = 200.0)
            }
        })
        val flag = proteinFlag(days)!!
        assertEquals(130.0, flag.value!!, 1e-9)
        assertEquals(160.0, flag.reference!!, 0.0)
        assertEquals(3, flag.days)
    }

    @Test
    fun oneDayAtTargetClearsTheFlag() {
        val days = logs(-5, eat = { o -> food(o, protein = if (o == -2) 160.0 else 100.0) })
        assertNull(proteinFlag(days))
    }

    @Test
    fun anUnloggedDayBreaksTheRun() {
        val missing = logs(-5, eat = { o -> if (o == -3) null else food(o, protein = 100.0) })
        assertNull(proteinFlag(missing))
        val opened = logs(-5, eat = { o -> food(o, protein = if (o == -3) 0.0 else 100.0, entries = if (o == -3) 0 else 4) })
        assertNull(proteinFlag(opened))
    }

    @Test
    fun noTargetNoProteinFlag() {
        val days = logs(-5, eat = { o -> food(o, protein = 50.0) })
        assertNull(proteinFlag(days, target = null))
        assertNull(proteinFlag(days, target = 0))
    }

    @Test
    fun aBodySignGoesOutBeforeTheProteinFlag() {
        // Resting HR well up today, and three low-protein days: the notification is the body sign.
        val days = logs(
            -20,
            strap = { o -> metrics(o, rhr = if (o == 0) 58 else 50) },
            eat = { o -> food(o, protein = 90.0) },
        )
        val flags = Flags.of(days, TODAY, 160)
        assertEquals(listOf(FlagKind.RESTING_HR_UP, FlagKind.PROTEIN_LOW), flags.map { it.kind })
        assertEquals(FlagKind.RESTING_HR_UP, Flags.forNotification(flags)!!.kind)
    }

    // --- Loader and report ---

    @Test
    fun loaderReadsFoodAndTheTarget() = runTest {
        var asked: Pair<java.time.LocalDate, java.time.LocalDate>? = null
        val report = InsightsLoader.load(
            source = null,
            trainingDays = { emptyList() },
            today = TODAY,
            foodDays = { from, to ->
                asked = from to to
                (-3..0).map { food(it, protein = 100.0) }
            },
            proteinTargetG = { 150 },
        )
        assertEquals(TODAY.minusDays(InsightsEngine.HISTORY_DAYS - 1) to TODAY, asked)
        assertEquals(150, report.proteinTargetG)
        assertEquals(FlagKind.PROTEIN_LOW, report.notification!!.kind)
        assertEquals(100.0, report.baseline(Metric.PROTEIN).today!!, 0.0)
    }

    @Test
    fun loaderReadsBodyWeightAndTheGoal() = runTest {
        var asked: Pair<java.time.LocalDate, java.time.LocalDate>? = null
        val body: suspend (java.time.LocalDate, java.time.LocalDate) -> List<fitness.gym.logic.BodyDay> = { from, to ->
            asked = from to to
            (-20..0).map { o -> fitness.gym.logic.BodyDay(TODAY.plusDays(o.toLong()), if (o <= -14) 80.0 else 82.0, null) }
        }
        val holding = InsightsLoader.load(null, { emptyList() }, TODAY, bodyDays = body, holdsWeight = { true })
        assertEquals(TODAY.minusDays(InsightsEngine.HISTORY_DAYS - 1) to TODAY, asked)
        assertEquals(82.0, holding.baseline(Metric.WEIGHT).today!!, 0.0)
        assertEquals(FlagKind.WEIGHT_DRIFT, holding.notification!!.kind)
        val cutting = InsightsLoader.load(null, { emptyList() }, TODAY, bodyDays = body, holdsWeight = { false })
        assertTrue(cutting.flags.isEmpty())
    }

    @Test
    fun theLoaderStillWorksWithoutFood() = runTest {
        val report = InsightsLoader.load(null, { emptyList() }, TODAY)
        assertNull(report.proteinTargetG)
        assertNull(report.baseline(Metric.CALORIES).today)
        assertTrue(report.flags.isEmpty())
    }
}
