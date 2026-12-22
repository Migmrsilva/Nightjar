package com.noop.ui.aura

import com.noop.data.WorkoutRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionCompareTest {
    private fun run(at: Long, minutes: Int, km: Double?, hr: Int? = null, sport: String = "Running") =
        WorkoutRow("d", at, at + minutes * 60L, sport, "manual", durationS = minutes * 60.0, distanceM = km?.times(1000), avgHr = hr)

    @Test
    fun onlyEarlierSessionsOfTheSameSportCount() {
        val all = (1L..8L).map { run(it * 100_000, 30, 5.0) } + run(750_000, 60, null, sport = "Yoga")
        val mine = all[6]
        assertEquals(listOf(6L, 5L, 4L, 3L, 2L).map { it * 100_000 }, SessionCompare.previous(mine, all).map { it.startTs })
    }

    @Test
    fun averagesUseOnlySessionsThatHaveTheFigure() {
        val before = listOf(run(1, 30, 5.0, 150), run(2, 50, 10.0), run(3, 40, null))
        val out = SessionCompare.against(run(9, 44, 11.0, 160), before).associateBy { it.measure }
        assertEquals(40 * 60.0, out.getValue(SessionMeasure.DURATION).average, 1e-9)
        assertEquals(10.0, out.getValue(SessionMeasure.DURATION).percent, 1e-9)
        assertEquals(2, out.getValue(SessionMeasure.DISTANCE).count)
        // Pace is averaged over sessions: 6:00 and 5:00 a kilometre, against 4:00.
        assertEquals(330.0, out.getValue(SessionMeasure.PACE).average, 1e-9)
        assertEquals(240.0, out.getValue(SessionMeasure.PACE).value, 1e-9)
        assertFalse(SessionMeasure.AVG_HR in out)
        assertFalse(SessionMeasure.EFFORT in out)
    }

    @Test
    fun searchNeedsEveryWordAndKnowsWhatPeopleCallThings() {
        assertTrue(SettingsSearch.matches("max hr", "Profile", "These power your zones"))
        assertTrue(SettingsSearch.matches("Kilo", "Units", "Kilometres or miles"))
        assertFalse(SettingsSearch.matches("max banana", "Profile", "These power your zones"))
    }
}
