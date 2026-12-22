package com.noop.ui.aura

import com.noop.analytics.VitalityEngine
import com.noop.data.DailyMetric
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BodyAgeLogicTest {
    private fun week(sleep: Double, rhr: Int, hrv: Double, steps: Int) = (0L until 10L).map { i ->
        DailyMetric(
            "d", LocalDate.of(2026, 12, 12).plusDays(i).toString(),
            totalSleepMin = sleep + i * 4, restingHr = rhr + (i % 3).toInt(), avgHrv = hrv + i, steps = steps + (i * 90).toInt(),
        )
    }

    /** The factors in years must add up to what the engine says, for several people and not just one. */
    @Test
    fun factorsAddUpToTheEnginesBodyAge() {
        for (age in listOf(24, 30, 47, 63)) {
            for (days in listOf(week(440.0, 52, 60.0, 9000), week(330.0, 71, 24.0, 3500), week(520.0, 60, 38.0, 6900))) {
                val inputs = BodyAgeLogic.inputs(days, age)
                val factors = BodyAgeLogic.factors(inputs)
                assertEquals(5, factors.size)
                val body = VitalityEngine.compute(inputs)!!.bodyAge
                if (body > VitalityEngine.minBodyAge && body < VitalityEngine.maxBodyAge) {
                    assertEquals("age $age", body, age + factors.sumOf { it.years }, 1e-6)
                }
            }
        }
    }

    @Test
    fun onlyTheLastSevenDaysCount() {
        val days = week(440.0, 52, 60.0, 9000)
        assertEquals(BodyAgeLogic.inputs(days, 30), BodyAgeLogic.inputs(days.takeLast(7).shuffled(), 30))
    }

    @Test
    fun aNeutralInputHasNothingToWinBack() {
        val inputs = VitalityEngine.Inputs(chronoAge = 30.0, restingHR = 65.0, sleepHours = 7.8, sleepConsistency = 0.75, rmssd = 40.0, rmssdNorm = 40.0, steps = 7000.0)
        assertTrue(BodyAgeLogic.gains(BodyAgeLogic.factors(inputs)).isEmpty())
        assertEquals(30.0, BodyAgeLogic.current(inputs)!!, 1e-9)
    }

    @Test
    fun signedYearsNeverShowsANegativeZero() {
        java.util.Locale.setDefault(java.util.Locale.UK)
        assertEquals("0.0", signedYears(-0.04))
        assertEquals("−1.2", signedYears(-1.21))
        assertEquals("+0.5", signedYears(0.46))
    }
}
