package fitness.insights.engine

import fitness.daylog.DailyMetrics
import fitness.daylog.FoodDay
import fitness.daylog.JournalAnswer
import fitness.gym.logic.TrainingDay
import fitness.gym.logic.TrainingSession
import fitness.insights.engine.TestDays.TODAY
import fitness.insights.engine.TestDays.day
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * The effects engine (spec, "Effects engine"; D-052). Synthetic histories of a person's own days: pure noise
 * must find nothing, and planted effects of three sizes must come back near their planted size.
 */
class EffectsTest {
    private val alcoholKey = "did you drink any alcohol?"
    private val caffeineKey = "caffeine after 2 pm?"
    private val meditationKey = "did you meditate?"

    /** What a synthetic history plants on top of its noise; all zero is pure noise. */
    private data class Plant(
        /** Recovery points the next morning after a yes to alcohol. */
        val alcohol: Double = 0.0,
        /** The same, only in the newer half of the history, for the halves check. */
        val alcoholLate: Double? = null,
        /** Recovery points the next morning per 20 g of protein over 140 g. */
        val proteinPer20: Double = 0.0,
        /** Recovery points the next morning per point of strain over 10; meditation then follows easy days. */
        val strainPerPoint: Double = 0.0,
        /** Share of food days with an estimate. */
        val estimates: Double = 0.0,
    )

    private fun history(seed: Long, plant: Plant = Plant(), days: Int = 300): List<DayLog> {
        val r = Random(seed)
        val from = -(days - 1)
        val offsets = from..0
        val alcohol = offsets.associateWith { r.nextDouble() < 0.3 }
        val protein = offsets.associateWith { 140.0 + 25.0 * r.nextGaussian() }
        val strain = offsets.associateWith { 10.0 + 3.0 * r.nextGaussian() }
        val metrics = offsets.map { o ->
            var recovery = 60.0 + 10.0 * r.nextGaussian()
            if (alcohol[o - 1] == true) {
                recovery += if (plant.alcoholLate != null && o > from + days / 2) plant.alcoholLate else plant.alcohol
            }
            protein[o - 1]?.let { recovery += plant.proteinPer20 * (it - 140.0) / 20.0 }
            strain[o - 1]?.let { recovery += plant.strainPerPoint * (it - 10.0) }
            DailyMetrics(
                date = day(o),
                recovery = recovery,
                hrvRmssdMs = exp(ln(60.0) + 0.15 * r.nextGaussian()),
                restingHr = (55.0 + 2.0 * r.nextGaussian()).roundToInt(),
                sleepDurationMin = (7.2 + 0.6 * r.nextGaussian()) * 60.0,
                sleepEfficiencyPct = 88.0 + 3.0 * r.nextGaussian(),
                strain = strain.getValue(o),
            )
        }.associateBy { it.date }
        val food = offsets.map { o ->
            FoodDay(
                day(o), 2400.0 + 300.0 * r.nextGaussian(), protein.getValue(o), 250.0, 80.0, 5,
                (19 * 60 + 45 * r.nextGaussian()).roundToInt(), hasEstimate = r.nextDouble() < plant.estimates, complete = true,
            )
        }
        val journal = offsets.flatMap { o ->
            // With a strain effect planted, meditation follows easy days: a link only the strain control clears.
            val meditated = if (plant.strainPerPoint != 0.0) strain.getValue(o) < 10.0 else r.nextDouble() < 0.5
            listOf(
                JournalAnswer(day(o + 1), alcoholKey, "Did you drink any alcohol?", yes = alcohol.getValue(o)),
                JournalAnswer(day(o + 1), caffeineKey, "Caffeine after 2 pm?", yes = r.nextDouble() < 0.4),
                JournalAnswer(day(o + 1), meditationKey, "Did you meditate?", yes = meditated),
            )
        }.filter { !it.day.isAfter(TODAY) }
        val mood = offsets.associate { o -> day(o) to (3.0 + 0.8 * r.nextGaussian()).roundToInt().coerceIn(1, 5).toDouble() }
        val training = offsets.filter { r.nextDouble() < 0.4 }.map { o ->
            val start = day(o).toEpochDay() * 86_400_000L + 18 * 3_600_000L
            val minutes = 45 + r.nextInt(46)
            TrainingDay(
                day(o), 15, 5000.0, 2.0, 0.0, emptyMap(), emptyMap(),
                listOf(TrainingSession(o.toLong(), start, start + minutes * 60_000L, 5 + r.nextInt(5), null)),
                hardSets = 10 + r.nextInt(11),
            )
        }
        return DayLogs.build(day(from), TODAY, metrics, training, food, emptyList(), journal, mood)
    }

    private fun EffectsReport.finding(key: String, outcome: Outcome): Effect? =
        findings.firstOrNull { it.cause.journalKey == key && it.outcome == outcome }

    @Test
    fun `pure noise finds nothing`() {
        val report = Effects.of(history(seed = 1), TODAY)
        assertTrue("every cause has the days to be tried", report.collecting.isEmpty())
        assertTrue(report.tried.size > 100)
        assertEquals(emptyList<Effect>(), report.findings)
    }

    @Test
    fun `noise histories rarely find anything`() {
        // The false-finding control keeps the chance of any finding in pure noise near 1 in 10 at most.
        val withAny = (100L until 110L).count { Effects.of(history(it), TODAY).findings.isNotEmpty() }
        assertTrue("$withAny of 10 noise histories found something", withAny <= 1)
    }

    @Test
    fun `planted alcohol effects of three sizes come back near their size`() {
        val found = listOf(-6.0, -10.0, -15.0).map { planted ->
            val report = Effects.of(history(seed = 7, plant = Plant(alcohol = planted)), TODAY)
            val effect = checkNotNull(report.finding(alcoholKey, Outcome.RECOVERY))
            assertEquals("next morning", 1, effect.lag)
            assertEquals(planted, effect.estimate, maxOf(2.5, 0.25 * abs(planted)))
            assertTrue(effect.low < effect.estimate && effect.estimate < effect.high)
            assertTrue("the range clears zero", effect.high < 0)
            assertTrue("only the planted cause is found", report.findings.all { it.cause.journalKey == alcoholKey })
            assertEquals(Control.entries.toSet() - Control.ALCOHOL, effect.controls)
            effect
        }
        assertTrue(abs(found[0].estimate) < abs(found[1].estimate) && abs(found[1].estimate) < abs(found[2].estimate))
        assertEquals(Confidence.HIGH, found[2].confidence)
    }

    @Test
    fun `a planted amount comes back per step`() {
        val report = Effects.of(history(seed = 11, plant = Plant(proteinPer20 = 3.0)), TODAY)
        val effect = checkNotNull(report.findings.firstOrNull { it.cause.kind == CauseKind.PROTEIN && it.outcome == Outcome.RECOVERY })
        assertEquals(1, effect.lag)
        assertEquals(3.0, effect.estimate, 1.0)
        assertNull(effect.withDays)
        assertFalse(effect.mostlyEstimates)
    }

    @Test
    fun `an effect resting mostly on estimate days says so`() {
        val report = Effects.of(history(seed = 11, plant = Plant(proteinPer20 = 3.0, estimates = 0.8)), TODAY)
        val effect = checkNotNull(report.findings.firstOrNull { it.cause.kind == CauseKind.PROTEIN && it.outcome == Outcome.RECOVERY })
        assertTrue(effect.mostlyEstimates)
    }

    @Test
    fun `holding strain fixed clears a link that strain alone explains`() {
        val days = history(seed = 23, plant = Plant(strainPerPoint = -2.0))
        val byDate = days.associateBy { it.date }
        // Without the control meditation looks good for recovery: meditation days are the easy days.
        val next = days.filter { it.journal[meditationKey] != null && byDate[it.date.plusDays(1)]?.strap?.recovery != null }
        fun mean(yes: Boolean) = next.filter { it.journal.getValue(meditationKey).yes == yes }.map { byDate.getValue(it.date.plusDays(1)).strap!!.recovery!! }.average()
        assertTrue(mean(true) - mean(false) > 4.0)

        val report = Effects.of(days, TODAY)
        assertNull(report.finding(meditationKey, Outcome.RECOVERY))
        val strain = checkNotNull(report.findings.firstOrNull { it.cause.kind == CauseKind.STRAIN && it.outcome == Outcome.RECOVERY })
        assertEquals(-2.0, strain.estimate, 0.6)
    }

    @Test
    fun `an effect that changes direction between the halves is not shown`() {
        val report = Effects.of(history(seed = 7, plant = Plant(alcohol = -15.0, alcoholLate = 5.0)), TODAY)
        val tried = report.tried.first { it.cause.journalKey == alcoholKey && it.outcome == Outcome.RECOVERY && it.lag == 1 }
        assertTrue(tried.firstHalf < 0 && tried.secondHalf > 0)
        assertFalse(tried.halvesAgree)
        assertNull(report.finding(alcoholKey, Outcome.RECOVERY))
    }

    @Test
    fun `a question with too few days each way is still collecting`() {
        val days = TestDays.logs(
            -40,
            strap = { o -> TestDays.metrics(o, recovery = 60.0 + o % 7) },
            journal = (-15..-1).map { o -> JournalAnswer(day(o + 1), "sauna?", "Sauna?", yes = o % 3 == 0) },
        )
        val report = Effects.of(days, TODAY)
        val sauna = report.collecting.first { it.cause.journalKey == "sauna?" }
        assertEquals(Effects.MIN_EACH_SIDE, sauna.need)
        assertEquals(5, sauna.have)
        assertFalse("15 answered days are not one-sided", sauna.oneSided)
        assertTrue(report.tried.none { it.cause.journalKey == "sauna?" })
    }

    @Test
    fun `a question answered the same way nearly every day is one-sided, not still collecting`() {
        // Lunch eaten on every day of 100 but two: the rarer answer can hardly reach 10.
        val days = TestDays.logs(
            -130,
            strap = { o -> TestDays.metrics(o, recovery = 60.0 + o % 7) },
            journal = (-100..-1).map { o -> JournalAnswer(day(o + 1), "lunch?", "Ate lunch?", yes = o != -50 && o != -20) },
        )
        val lunch = Effects.of(days, TODAY).collecting.first { it.cause.journalKey == "lunch?" }
        assertEquals(2, lunch.have)
        assertTrue("answered on most of the 100 days: ${lunch.days}", lunch.days >= Effects.ONE_SIDED_DAYS)
        assertTrue(lunch.oneSided)
        // An amount is never one-sided: more days always help it.
        assertFalse(Pending(Cause(CauseKind.PROTEIN), have = 5, need = Effects.MIN_PAIRED, days = 200).oneSided)
    }

    @Test
    fun `the outcome is its distance from the 30 days before`() {
        val days = TestDays.logs(-40, strap = { o -> TestDays.metrics(o, recovery = if (o < -10) 50.0 else 70.0) })
        val detrended = Effects.detrended(days, Outcome.RECOVERY)
        assertNull("under 14 days before", detrended[day(-30)])
        assertEquals(0.0, detrended.getValue(day(-11)), 1e-9)
        // Day -10: 30 days before at 50.
        assertEquals(20.0, detrended.getValue(day(-10)), 1e-9)
        // Today: 20 days at 50 and 10 at 70 before it.
        assertEquals(70.0 - (20 * 50.0 + 10 * 70.0) / 30, detrended.getValue(TODAY), 1e-9)
    }

    @Test
    fun `a cause is not held fixed for itself`() {
        assertEquals(Control.entries.toSet() - Control.ALCOHOL, Effects.controlsFor(Cause(CauseKind.JOURNAL, "wine with dinner?")))
        assertEquals(Control.entries.toSet(), Effects.controlsFor(Cause(CauseKind.JOURNAL, "caffeine after 2 pm?")))
        assertEquals(Control.entries.toSet() - Control.SLEEP, Effects.controlsFor(Cause(CauseKind.SLEEP)))
        assertEquals(Control.entries.toSet() - Control.SESSION_LOAD, Effects.controlsFor(Cause(CauseKind.HARD_SETS)))
    }

    @Test
    fun `food causes read only complete days and a late snack counts`() {
        val days = TestDays.logs(
            -3,
            eat = { o ->
                when (o) {
                    -3 -> TestDays.food(o, protein = 120.0, lastMeal = 24 * 60 + 30)
                    -2 -> TestDays.food(o, entries = 0)
                    -1 -> TestDays.food(o, complete = false)
                    else -> null
                }
            },
        )
        fun value(kind: CauseKind, offset: Int) = Effects.causeValue(Cause(kind), days.first { it.date == day(offset) }, null, emptyMap())
        assertEquals(120.0, value(CauseKind.PROTEIN, -3)!!, 0.0)
        assertEquals(1470.0, value(CauseKind.LAST_MEAL, -3)!!, 0.0)
        assertNull(value(CauseKind.PROTEIN, -2))
        assertNull(value(CauseKind.PROTEIN, -1))
        assertNull(value(CauseKind.LAST_MEAL, -1))
    }

    @Test
    fun `gym causes are unknown before the first gym day and zero on rest days after it`() {
        val days = TestDays.logs(-5, train = { o -> if (o == -3) TestDays.training(o) else null })
        val first = day(-3)
        fun value(offset: Int) = Effects.causeValue(Cause(CauseKind.HARD_SETS), days.first { it.date == day(offset) }, first, emptyMap())
        assertNull(value(-4))
        assertEquals(15.0, value(-3)!!, 0.0)
        assertEquals(0.0, value(-2)!!, 0.0)
    }

    @Test
    fun `benjamini hochberg keeps the largest p under its line`() {
        val ps = listOf(0.001, 0.008, 0.039, 0.041, 0.042, 0.06, 0.074, 0.205, 0.212, 0.216)
        assertEquals(0.06, BenjaminiHochberg.threshold(ps, 0.10)!!, 0.0)
        assertNull(BenjaminiHochberg.threshold(listOf(0.5, 0.9), 0.10))
    }

    @Test
    fun `student t tails match the table`() {
        assertEquals(0.05, StudentT.twoSidedP(2.228139, 10.0), 1e-6)
        assertEquals(0.01, StudentT.twoSidedP(2.704459, 40.0), 1e-6)
        assertEquals(0.001, StudentT.twoSidedP(-3.550966, 40.0), 1e-6)
        assertEquals(0.5, StudentT.twoSidedP(1.0, 1.0), 1e-9)
        assertEquals(1.0, StudentT.twoSidedP(0.0, 40.0), 1e-9)
        // Many degrees of freedom: the normal.
        assertEquals(0.05, StudentT.twoSidedP(1.959964, 1e7), 1e-6)
    }

    @Test
    fun `ln gamma matches factorials`() {
        assertEquals(ln(24.0), IncompleteBeta.lnGamma(5.0), 1e-12)
        assertEquals(0.5 * ln(Math.PI), IncompleteBeta.lnGamma(0.5), 1e-12)
    }

    @Test
    fun `residuals take out the controls`() {
        val z = Array(6) { i -> doubleArrayOf(1.0, i.toDouble()) }
        val v = DoubleArray(6) { 2.0 + 3.0 * it }
        Regression.residuals(v, z)!!.forEach { assertEquals(0.0, it, 1e-9) }
        // Two identical columns cannot be told apart.
        assertNull(Regression.residuals(v, Array(6) { doubleArrayOf(1.0, 1.0) }))
    }

    @Test
    fun `the same history gives the same ranges`() {
        val days = history(seed = 7, plant = Plant(alcohol = -10.0))
        assertEquals(Effects.of(days, TODAY), Effects.of(days, TODAY))
    }

    @Test
    fun `days after today are not read`() {
        val days = history(seed = 7, plant = Plant(alcohol = -10.0))
        val later = days + DayLog(TODAY.plusDays(1), DailyMetrics(TODAY.plusDays(1), recovery = 0.0), null)
        assertEquals(Effects.of(days, TODAY), Effects.of(later, TODAY))
    }
}
