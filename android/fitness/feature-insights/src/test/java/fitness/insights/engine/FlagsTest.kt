package fitness.insights.engine

import fitness.insights.engine.TestDays.TODAY
import fitness.insights.engine.TestDays.logs
import fitness.insights.engine.TestDays.metrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlagsTest {

    private fun kinds(days: List<DayLog>) = Flags.of(days, TODAY).map { it.kind }

    /** 7 weigh-ins a week: [before] in the week two weeks ago, [middle] in between, [now] this week. */
    private fun weights(before: Double, now: Double, middle: Double = (before + now) / 2) =
        logs(-20, weigh = { o -> if (o <= -14) before else if (o >= -6) now else middle })

    @Test
    fun `the 7-day average moving more than 1 percent in 2 weeks flags weight while holding`() {
        val up = Flags.of(weights(80.0, 81.5), TODAY).single()
        assertEquals(FlagKind.WEIGHT_DRIFT, up.kind)
        assertEquals(81.5, up.value!!, 1e-9)
        assertEquals(80.0, up.reference!!, 1e-9)
        assertEquals(14, up.days)
        val down = Flags.of(weights(80.0, 78.8), TODAY).single()
        assertEquals(78.8, down.value!!, 1e-9)
    }

    @Test
    fun `weight within 1 percent, a goal to change weight, or too few weigh-ins is not flagged`() {
        assertTrue(kinds(weights(80.0, 80.6)).isEmpty())
        assertTrue(Flags.of(weights(80.0, 82.0), TODAY, holdsWeight = false).isEmpty())
        // Two weigh-ins in the earlier week are not enough to compare.
        val sparse = logs(-20, weigh = { o -> if (o <= -14) (if (o >= -15) 80.0 else null) else 82.0 })
        assertTrue(kinds(sparse).isEmpty())
    }

    @Test
    fun `weight is the last flag to reach the notification`() {
        val flags = Flags.of(
            logs(-20, strap = { o -> metrics(o, recovery = 20.0) }, weigh = { o -> if (o <= -14) 80.0 else 82.0 }),
            TODAY,
        )
        assertTrue(flags.any { it.kind == FlagKind.WEIGHT_DRIFT })
        assertEquals(FlagKind.RED_STREAK, Flags.forNotification(flags)!!.kind)
        assertEquals(FlagKind.WEIGHT_DRIFT, FlagKind.entries.last())
    }

    @Test
    fun `three red days in a row flag a lighter week`() {
        val days = logs(-5, strap = { o -> metrics(o, recovery = if (o >= -2) 20.0 else 80.0) })
        val flag = Flags.of(days, TODAY).single()
        assertEquals(FlagKind.RED_STREAK, flag.kind)
        assertEquals(3, flag.days)
    }

    @Test
    fun `two red days do not, and a day without data breaks the run`() {
        assertTrue(kinds(logs(-5, strap = { o -> metrics(o, recovery = if (o >= -1) 20.0 else 80.0) })).isEmpty())
        assertTrue(kinds(logs(-5, strap = { o -> if (o == -1) null else metrics(o, recovery = 20.0) })).isEmpty())
    }

    @Test
    fun `no recovery yet today means no streak`() {
        assertTrue(kinds(logs(-5, strap = { o -> if (o == 0) null else metrics(o, recovery = 20.0) })).isEmpty())
    }

    @Test
    fun `under six hours two nights running flags short sleep`() {
        val days = logs(-3, strap = { o -> metrics(o, sleepHours = if (o >= -1) 5.5 else 8.0) })
        val flag = Flags.of(days, TODAY).single()
        assertEquals(FlagKind.SHORT_SLEEP, flag.kind)
        assertEquals(5.5, flag.value!!, 1e-9)
    }

    @Test
    fun `one short night or exactly six hours does not`() {
        assertTrue(kinds(logs(-3, strap = { o -> metrics(o, sleepHours = if (o == 0) 5.0 else 8.0) })).isEmpty())
        assertTrue(kinds(logs(-3, strap = { o -> metrics(o, sleepHours = 6.0) })).isEmpty())
    }

    /** Resting heart rate around 50 with an SD of about 2.1: 47, 50, 53, 50 in turn. */
    private fun rhrNormal(o: Int) = when (Math.floorMod(o, 4)) { 0 -> 47; 2 -> 53; else -> 50 }

    @Test
    fun `resting heart rate is flagged 2 SD over its own 60-day normal`() {
        val sd = PersonalNormals.sampleSd((-60..-1).map { rhrNormal(it).toDouble() })
        val limit = 50.0 + 2 * sd
        val flagged = Flags.of(logs(-60, strap = { o -> metrics(o, rhr = if (o == 0) 55 else rhrNormal(o)) }), TODAY).single()
        assertEquals(FlagKind.RESTING_HR_UP, flagged.kind)
        assertEquals(55.0, flagged.value!!, 0.0)
        assertEquals(50.0, flagged.reference!!, 1e-9)
        assertEquals(limit, flagged.limit!!, 1e-9)
        assertTrue(limit in 54.0..55.0)
        // 54 is a rise of 4, still inside this user's own spread.
        assertTrue(kinds(logs(-60, strap = { o -> metrics(o, rhr = if (o == 0) 54 else rhrNormal(o)) })).isEmpty())
    }

    @Test
    fun `a very steady resting heart rate is held to the SD floor`() {
        // SD 0, floored at 1.5: the limit is 53.
        assertEquals(listOf(FlagKind.RESTING_HR_UP), kinds(logs(-30, strap = { o -> metrics(o, rhr = if (o == 0) 53 else 50) })))
        assertTrue(kinds(logs(-30, strap = { o -> metrics(o, rhr = if (o == 0) 52 else 50) })).isEmpty())
    }

    @Test
    fun `breathing rate is flagged over its own spread, floored at a quarter breath`() {
        val flag = Flags.of(logs(-30, strap = { o -> metrics(o, resp = if (o == 0) 15.6 else 15.0) }), TODAY).single()
        assertEquals(FlagKind.RESP_RATE_UP, flag.kind)
        assertEquals(15.5, flag.limit!!, 1e-9)
        assertTrue(kinds(logs(-30, strap = { o -> metrics(o, resp = if (o == 0) 15.4 else 15.0) })).isEmpty())
    }

    @Test
    fun `body signs wait for fourteen days of normal`() {
        assertTrue(kinds(logs(-13, strap = { o -> metrics(o, resp = if (o == 0) 18.0 else 15.0, rhr = if (o == 0) 70 else 50) })).isEmpty())
        assertEquals(2, kinds(logs(-14, strap = { o -> metrics(o, resp = if (o == 0) 18.0 else 15.0, rhr = if (o == 0) 70 else 50) })).size)
    }

    @Test
    fun `nights after sick or alcohol days are left out of the normal`() {
        // A steady 49-51 normal, except ten nights at 60 after a drink. Today, sober, is 55.
        val drinks = (-58..-4 step 6).toList()
        val strap = { o: Int -> metrics(o, rhr = if (o == 0) 55 else if (o - 1 in drinks) 60 else 50 + Math.floorMod(o, 3) - 1) }
        val tagged = logs(-60, strap = strap, journal = drinks.map { TestDays.said(it, "have any alcoholic drinks?") })
        assertEquals(listOf(FlagKind.RESTING_HR_UP), kinds(tagged))
        // Untagged, the high nights widen the normal and today hides inside it.
        assertTrue(kinds(logs(-60, strap = strap)).isEmpty())
        // A sick day leaves out the night after it and its own night.
        val byDate = logs(-3, journal = listOf(TestDays.said(-2, "feeling sick or ill?"))).associateBy { it.date }
        assertEquals(listOf(false, true, true, false), (-3..0).map { PersonalNormals.excluded(byDate, TestDays.day(it)) })
    }

    @Test
    fun `tags match whole words of the question`() {
        assertTrue(DayTags.isAlcohol("have any alcoholic drinks?"))
        assertTrue(DayTags.isAlcohol("wine"))
        assertTrue(!DayTags.isAlcohol("have any sugary drinks?"))
        assertTrue(DayTags.isSick("feeling sick or ill?"))
        assertTrue(!DayTags.isSick("take a cold shower?"))
        assertTrue(!DayTags.isSick("still feeling well?"))
        // An amount of 0 is a no.
        val zero = logs(-1, journal = listOf(TestDays.said(-1, "alcohol", amount = 0.0)))
        assertTrue(!DayTags.alcohol(zero.first()))
    }

    /** HRV around 100 ms, wide enough to be a real normal: 80, 100, 120, 100 in turn. */
    private fun hrvNormal(o: Int) = when (Math.floorMod(o, 4)) { 0 -> 80.0; 2 -> 120.0; else -> 100.0 }

    @Test
    fun `a week of HRV under the band is flagged, one low night is not`() {
        val week = logs(-70, strap = { o -> metrics(o, hrv = if (o >= -6) 80.0 else hrvNormal(o)) })
        val flag = Flags.of(week, TODAY).single()
        assertEquals(FlagKind.HRV_DOWN, flag.kind)
        assertEquals(80.0, flag.value!!, 1e-9)
        assertTrue(flag.limit!! > 80.0 && flag.limit!! < flag.reference!!)
        assertTrue(kinds(logs(-70, strap = { o -> metrics(o, hrv = if (o == 0) 60.0 else hrvNormal(o)) })).isEmpty())
    }

    @Test
    fun `the HRV band needs four nights this week`() {
        val sparse = logs(-70, strap = { o -> if (o >= -6 && o % 2 != 0) null else metrics(o, hrv = if (o >= -6) 60.0 else hrvNormal(o)) })
        // Days 0, -2, -4 and -6: four nights, so it reads.
        assertEquals(listOf(FlagKind.HRV_DOWN), kinds(sparse))
        val three = logs(-70, strap = { o -> if (o >= -6 && o % 2 != 0 || o == -6) null else metrics(o, hrv = if (o >= -6) 60.0 else hrvNormal(o)) })
        assertTrue(kinds(three).isEmpty())
    }

    @Test
    fun `the old rules stay for the comparison, and disagreements are listed`() {
        // A rise of 5 over a wide normal: the old rule flags it, the new one sees the user's own spread.
        val days = logs(-60, strap = { o -> metrics(o, rhr = if (o == 0) 55 else when (Math.floorMod(o, 4)) { 0 -> 54; 2 -> 46; else -> 50 }) })
        assertEquals(listOf(FlagKind.RESTING_HR_UP), Flags.legacyBodySigns(days, TODAY).map { it.kind })
        assertTrue(kinds(days).isEmpty())
        val difference = Flags.differences(days, TODAY).first()
        assertEquals(TODAY, difference.date)
        assertEquals(setOf(FlagKind.RESTING_HR_UP), difference.legacy)
        assertTrue(difference.current.isEmpty())
        assertEquals(Flags.differences(days, TODAY), InsightsEngine.report(days, TODAY).flagDifferences)
        // The old breathing rule: a breath over the 30-day normal.
        val resp = logs(-14, strap = { o -> metrics(o, resp = if (o == 0) 16.0 else 15.0) })
        assertEquals(FlagKind.RESP_RATE_UP, Flags.legacyBodySigns(resp, TODAY).single().kind)
    }

    @Test
    fun `the notification takes the first flag by priority`() {
        val days = logs(-20, strap = { o ->
            metrics(o, recovery = if (o >= -2) 20.0 else 70.0, sleepHours = if (o >= -1) 5.0 else 8.0, rhr = if (o == 0) 60 else 50)
        })
        val flags = Flags.of(days, TODAY)
        assertEquals(listOf(FlagKind.RED_STREAK, FlagKind.SHORT_SLEEP, FlagKind.RESTING_HR_UP), flags.map { it.kind })
        assertEquals(FlagKind.RED_STREAK, Flags.forNotification(flags)!!.kind)
        assertEquals(FlagKind.SHORT_SLEEP, Flags.forNotification(flags.drop(1).reversed())!!.kind)
        assertNull(Flags.forNotification(emptyList()))
    }
}
