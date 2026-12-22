package fitness.insights.ui

import fitness.insights.engine.Cause
import fitness.insights.engine.CauseKind
import fitness.insights.engine.Confidence
import fitness.insights.engine.Effect
import fitness.insights.engine.EffectsReport
import fitness.insights.engine.Flag
import fitness.insights.engine.FlagKind
import fitness.insights.engine.FlagRecord
import fitness.insights.engine.InsightsEngine
import fitness.insights.engine.Outcome
import fitness.insights.engine.Record
import fitness.insights.engine.Scores
import fitness.insights.engine.TestDays
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import kotlin.math.ln

class EffectWordsTest {
    private fun effect(
        cause: Cause = Cause(CauseKind.JOURNAL, "did you drink any alcohol?", "Did you drink any alcohol?"),
        outcome: Outcome = Outcome.RECOVERY,
        lag: Int = 1,
        estimate: Double = -9.2,
        low: Double = -13.1,
        high: Double = -5.0,
    ) = Effect(
        cause, outcome, lag, estimate, low, high, p = 0.0001, days = 214, withDays = 61, withoutDays = 153,
        firstHalf = estimate, secondHalf = estimate, controls = emptySet(), mostlyEstimates = false, found = true, confidence = Confidence.HIGH,
    )

    private fun n(v: Double, d: Int) = InsightsFormat.number(v, d, Locale.US)

    @Test
    fun `a lower recovery reads as points lower the next morning with its range`() {
        assertEquals(
            "A yes is linked with recovery 9 points lower the next morning (90% range 5 to 13)",
            EffectWords.english(effect(), ::n),
        )
    }

    @Test
    fun `hrv is fitted on its log and shown as a percentage`() {
        val e = effect(outcome = Outcome.HRV, estimate = ln(0.94), low = ln(0.90), high = ln(0.98))
        val size = EffectWords.size(e)
        assertEquals(EffectUnit.PERCENT, size.unit)
        assertFalse(size.higher)
        assertEquals(6.0, size.size, 1e-9)
        assertEquals(2.0, size.low, 1e-9)
        assertEquals(10.0, size.high, 1e-9)
        assertEquals("A yes is linked with HRV 6% lower the next morning (90% range 2 to 10)", EffectWords.english(e, ::n))
    }

    @Test
    fun `small effects keep a decimal`() {
        val e = effect(cause = Cause(CauseKind.PROTEIN), estimate = 1.4, low = 0.6, high = 2.1)
        assertEquals(
            "Each extra 20 g of protein is linked with recovery 1.4 points higher the next morning (90% range 0.6 to 2.1)",
            EffectWords.english(e, ::n),
        )
    }

    @Test
    fun `timing follows what a strap date means`() {
        assertEquals(EffectTiming.NEXT_MORNING, EffectWords.timing(effect()))
        assertEquals(EffectTiming.THAT_NIGHT, EffectWords.timing(effect(outcome = Outcome.SLEEP_EFFICIENCY)))
        assertEquals(EffectTiming.THAT_DAY, EffectWords.timing(effect(outcome = Outcome.MOOD, lag = 0)))
        // Sleep on a date is the night ending that morning, so the next strap date is a night later.
        assertEquals(EffectTiming.NIGHT_LATER, EffectWords.timing(effect(cause = Cause(CauseKind.SLEEP))))
    }

    @Test
    fun `the weekly text lists effects with their ranges`() {
        val report = InsightsEngine.report(TestDays.logs(-6), TestDays.TODAY)
            .copy(effects = EffectsReport(listOf(effect()), listOf(Cause(CauseKind.PROTEIN)), emptyList(), listOf(effect())))
        val text = WeekDigest.of(report)
        assertTrue(text.contains("Effects over this person's whole history"))
        assertTrue(
            text.contains(
                "- Journal: \"Did you drink any alcohol?\": A yes is linked with recovery 9 points lower the next morning " +
                    "(90% range 5 to 13); high confidence, 61 yes days, 153 no days",
            ),
        )
        assertTrue(text.contains("Not enough evidence yet: Protein."))
    }

    @Test
    fun `the weekly text lists the surest effects only`() {
        val ten = (1..10).map { effect(cause = Cause(CauseKind.JOURNAL, "q$it", "Question $it?")) }
        val report = InsightsEngine.report(TestDays.logs(-6), TestDays.TODAY).copy(effects = EffectsReport(ten, emptyList(), emptyList(), ten))
        val text = WeekDigest.of(report)
        assertTrue(text.contains("Question 8?"))
        assertFalse(text.contains("Question 9?"))
        assertTrue(text.contains("- and 2 less sure ones"))
    }

    @Test
    fun `the weekly text gives a flag its record`() {
        val report = InsightsEngine.report(TestDays.logs(-6), TestDays.TODAY).copy(
            flags = listOf(Flag(FlagKind.RESTING_HR_UP, 58.0, 50.0, limit = 54.0)),
            scores = Scores(listOf(FlagRecord(FlagKind.RESTING_HR_UP, Record(24, 6, 300, 0.3))), emptyList(), null, null),
        )
        assertTrue(
            WeekDigest.of(report).contains(
                "followed by a below-normal recovery within 2 days on 6 of 24 days, usually 3 in 10; marked unreliable: no better than usual)",
            ),
        )
    }
}
