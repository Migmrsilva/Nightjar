package com.noop.fork

import com.noop.ai.AiProvider
import com.noop.ai.ChatMsg
import com.noop.data.DailyMetric
import com.noop.data.WorkoutRow
import com.noop.ui.aura.COACH_PROVIDERS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** FORK: what the small on-device model is told, and how much of it (docs/DECISIONS.md, D-063). */
class GemmaCoachTest {
    private val today = LocalDate.of(2026, 12, 22)

    private fun day(back: Long, charge: Double? = 60.0, sleep: Double? = 440.0, hrv: Double? = 40.0, rhr: Int? = 58, effort: Double? = 30.0) =
        DailyMetric(deviceId = "t", day = today.minusDays(back).toString(), recovery = charge, totalSleepMin = sleep, avgHrv = hrv, restingHr = rhr, strain = effort)

    /** Forty ordinary days, varied a little, then today. */
    private fun days(vararg last: DailyMetric) =
        (40L downTo 1L).map { day(it, charge = 55.0 + it % 11, hrv = 36.0 + it % 9, rhr = 56 + (it % 5).toInt()) } + last

    private val now = today.atTime(9, 0).atZone(ZoneId.of("Europe/Berlin"))

    private fun workout(back: Long, minutes: Int = 60) = now.minusDays(back).toEpochSecond().let {
        WorkoutRow(deviceId = "t", startTs = it, endTs = it + minutes * 60L, sport = "Functional Fitness", source = "t", strain = 41.2, avgHr = 128)
    }

    private fun data(days: List<DailyMetric>, workouts: List<WorkoutRow> = emptyList()) = GemmaCoach.data(days, workouts, now)

    @Test
    fun todayIsGivenWithItsComparisonAlreadyMade() {
        val text = data(days(day(0, charge = 40.0, sleep = 420.0, hrv = 25.0, rhr = 65, effort = 20.0)))
        assertTrue(text, text.contains("Today, Tue 22 Dec:"))
        assertTrue(text, text.contains("- Charge: 40 %. This is lower than usual (usual is "))
        assertTrue(text, text.contains("- Sleep: 7h 0m. This is lower than usual"))
        assertTrue(text, text.contains("- HRV: 25 ms. This is lower than usual"))
        assertTrue(text, text.contains("- Resting heart rate: 65 bpm. This is higher than usual"))
        assertTrue(text, text.contains("Advice for this charge: it is in the middle"))
    }

    /** Given the usual range beside a reading near its top, the model called the reading high. */
    @Test
    fun aUsualReadingIsCalledNormalWithoutItsRange() {
        val text = data(days(day(0, charge = 60.0, hrv = 40.0, rhr = 58)))
        assertTrue(text, text.contains("- Resting heart rate: 58 bpm. This is normal for the user\n"))
        assertFalse(text, text.contains("usual is"))
    }

    @Test
    fun theDaysEffortIsNeverCalledLowWhileItIsStillCounting() {
        val text = data(days(day(0, effort = 2.0)))
        assertTrue(text, text.contains("- Effort so far today: 2.0\n"))
    }

    @Test
    fun aDayWithoutDataYetIsNotCalledToday() {
        val text = data(days())
        assertTrue(text, text.contains("The newest day, Mon 21 Dec (nothing for today yet):"))
        assertFalse(text, text.contains("so far today"))
    }

    @Test
    fun missingFiguresAreLeftOutAndNotWrittenAsZero() {
        val text = data(listOf(day(0, charge = null, hrv = null, rhr = null, sleep = null, effort = null)))
        assertFalse(text, text.contains("0 %"))
        assertFalse(text, text.contains("null"))
        assertFalse(text, text.contains("HRV"))
        assertEquals(GemmaCoach.EMPTY_DATA, data(emptyList()))
    }

    @Test
    fun theBandsAreTheCoachsOwn() {
        fun meaning(charge: Double) = data(listOf(day(0, charge = charge))).lines().first { it.startsWith("- Advice for this charge") }
        assertTrue(meaning(33.0).contains("low"))
        assertTrue(meaning(33.84).contains("low")) // Shown as 34 %.
        assertTrue(meaning(34.0).contains("middle"))
        assertTrue(meaning(66.4).contains("middle"))
        assertTrue(meaning(67.0).contains("high"))
    }

    @Test
    fun theWeekIsJudgedAgainstTheMonthInWords() {
        val text = data((40L downTo 0L).map { if (it in 0L..6L) day(it, hrv = 30.0, rhr = 63) else day(it) })
        assertTrue(text, text.contains("- HRV: 30 ms this week against 38 ms this month: lower, which is worse"))
        assertTrue(text, text.contains("- Resting heart rate: 63 bpm this week against 59 bpm this month: higher, which is worse"))
        assertTrue(text, text.contains("- Effort of a whole day: 30.0 this week against 30.0 this month: about the same"))
    }

    @Test
    fun theWeekIsTheOneFitnessInsightsShows() {
        val hrv = listOf(24.0, 42.0, 45.0, 35.0, 23.0, 31.0, 23.0)
        val text = data((40L downTo 0L).map { day(it, hrv = hrv.getOrElse(it.toInt()) { 40.0 }, effort = if (it == 0L) 90.0 else 30.0) })
        assertTrue(text, text.contains("- HRV: 31 ms this week")) // The plain mean is 32, and 34 without today.
        assertTrue(text, text.contains("- Effort of a whole day: 30.0 this week"))
    }

    @Test
    fun aBreakFromTrainingIsSaidInDays() {
        val paused = data(days(day(0)), listOf(workout(20), workout(14, 45)))
        assertTrue(paused, paused.contains("Last workout: 14 days ago\nWorkouts in the last 7 days: none\nWorkouts in the last 30 days: 2, 105 minutes in all\n"))
        assertTrue(paused, paused.contains("- Tue 8 Dec: Functional Fitness, 45m, effort 41.2, average heart rate 128"))
        assertTrue(data(days(day(0)), listOf(workout(1))).contains("Last workout: yesterday"))
        assertTrue(data(days(day(0)), listOf(workout(0))).contains("Last workout: today"))
        assertTrue(data(days(day(0))).contains("Workouts: none recorded."))
    }

    @Test
    fun theQuestionComesLastAfterAFewTurns() {
        val history = (1..9).map { ChatMsg(role = if (it % 2 == 1) "user" else "assistant", text = "turn $it") }
        val text = GemmaCoach.prompt(history, "DATA\nx")
        assertTrue(text.endsWith("Question: turn 9${GemmaCoach.REMINDER}"))
        assertTrue(text.contains("User: turn 7") && text.contains("Coach: turn 8"))
        assertFalse(text.contains("turn 6"))
        assertEquals("DATA\nx\n\nQuestion: hi${GemmaCoach.REMINDER}", GemmaCoach.prompt(listOf(ChatMsg(role = "user", text = "hi")), "DATA\nx"))
    }

    @Test
    fun aLongConversationIsShortenedBeforeTheDataIs() {
        val long = "a".repeat(3_000)
        val history = (1..8).map { ChatMsg(role = if (it % 2 == 1) "user" else "assistant", text = long) } + ChatMsg(role = "user", text = "short question")
        val data = "D".repeat(GemmaCoach.MAX_CHARS - 900)
        val text = GemmaCoach.prompt(history, data)
        assertTrue(text.length <= GemmaCoach.MAX_CHARS)
        assertTrue(text.startsWith(data))
        assertTrue(text.endsWith("Question: short question${GemmaCoach.REMINDER}"))
    }

    @Test
    fun aRealMonthFitsWithRoomForTheConversation() {
        val text = data(days(day(0)), (14L..40L).map { workout(it) })
        assertTrue("${text.length}", text.length < GemmaCoach.MAX_CHARS - GemmaCoach.HISTORY_TURNS * (GemmaCoach.TURN_CHARS + 10) - 300)
    }

    @Test
    fun ownInstructionsKeepTheRulesASmallModelNeeds() {
        assertEquals(GemmaCoach.SYSTEM, GemmaCoach.system("  "))
        val own = GemmaCoach.system("Talk like a pirate.")
        assertTrue(own.startsWith("Talk like a pirate.") && own.contains("Never calculate"))
    }

    @Test
    fun theFreeProviderIsListedFirstAndNoneIsLost() {
        assertEquals(AiProvider.GEMMA, COACH_PROVIDERS.first())
        assertEquals(AiProvider.entries.toSet(), COACH_PROVIDERS.toSet())
        assertEquals(AiProvider.entries.size, COACH_PROVIDERS.size)
        assertEquals(AiProvider.OPENAI, AiProvider.fromName(null))
    }
}
