package com.noop.ui.aura

import com.noop.data.DailyMetric
import com.noop.ui.buildWeeklyDigest
import com.noop.analytics.RestScorer
import com.noop.analytics.WeeklyMetric
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RestReadingTest {
    private val rest = mapOf("2026-12-18" to 71.0, "2026-12-20" to 94.0)

    @Test
    fun todayTakesItsOwnRestThenARecentNightThenNothing() {
        assertEquals(94.0, RestReading.shown(rest, "2026-12-20", isToday = true)!!, 0.0)
        assertEquals("last night carries over the morning", 94.0, RestReading.shown(rest, "2026-12-21", isToday = true)!!, 0.0)
        assertEquals(94.0, RestReading.shown(rest, "2026-12-22", isToday = true)!!, 0.0)
        assertNull("a night three days old is not today's", RestReading.shown(rest, "2026-12-23", isToday = true))
        assertNull("a past day never borrows another day's", RestReading.shown(rest, "2026-12-19", isToday = false))
    }

    /** A widget reads only the days [RestReading.today] asks for; those must be enough to give the screen's answer. */
    @Test
    fun theShortReadGivesTheSameAnswerAsTheWholeHistory() {
        val all = (1..28).associate { "2026-11-%02d".format(it) to it.toDouble() } + rest
        for (day in 1..31) {
            val key = "2026-12-%02d".format(day)
            val from = java.time.LocalDate.parse(key).minusDays(2).toString()
            assertEquals(key, RestReading.shown(all, key, true), RestReading.shown(all.filterKeys { it >= from }, key, true))
        }
    }

    @Test
    fun theWeeklyReviewUsesTheImportedRestWhereOneExists() {
        val night = DailyMetric(
            deviceId = "my-whoop", day = "2026-12-16", totalSleepMin = 420.0, efficiency = 0.88,
            deepMin = 80.0, remMin = 95.0, lightMin = 245.0,
        )
        val own = RestScorer.restFromDaily(night)
        assertNotNull(own)
        val mean = { shown: Map<String, Double> ->
            buildWeeklyDigest(listOf(night), "2026-12-16", shownRest = shown).summary(WeeklyMetric.REST)!!.thisWeek.mean
        }
        assertEquals(own!!, mean(emptyMap()), 1e-9)
        assertEquals(94.0, mean(mapOf("2026-12-16" to 94.0)), 1e-9)
    }

    /** The surfaces outside a screen each worked Rest out for themselves once. None may again. */
    @Test
    fun noWidgetOrNotificationWorksRestOutItself() {
        val dir = File(System.getProperty("user.dir") ?: ".")
        val src = listOf(File(dir, "src/main/java/com/noop"), File(dir, "app/src/main/java/com/noop")).first { it.isDirectory }
        val files = listOf(File(src, "ui/AppViewModel.kt"), File(src, "ble/WhoopConnectionService.kt")) +
            File(src, "widget").listFiles().orEmpty() + File(src, "notif").listFiles().orEmpty()
        assertTrue(files.size > 10)
        files.forEach { f -> assertTrue("${f.name} must read RestReading", !f.readText().contains("restFromDaily(")) }
    }
}
