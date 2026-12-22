package com.noop.fork

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate

/** FORK: when a sync starts the daily insights job (docs/DECISIONS.md, D-037). */
class FitnessSyncWatcherTest {
    private val today = LocalDate.of(2026, 12, 7)

    @Test
    fun runsOnceTodaysRecoveryIsScored() {
        assertTrue(FitnessSyncWatcher.shouldRun(64.0, doneOn = null, today = today))
        assertTrue(FitnessSyncWatcher.shouldRun(64.0, doneOn = "2026-12-06", today = today))
    }

    @Test
    fun waitsWhileLastNightIsNotScored() {
        assertFalse(FitnessSyncWatcher.shouldRun(null, doneOn = "2026-12-06", today = today))
        assertFalse(FitnessSyncWatcher.shouldRun(null, doneOn = null, today = today))
    }

    @Test
    fun aDecidedDayIsLeftAlone() {
        // Today's note was already posted, or the noon cut-off passed: later syncs change nothing.
        assertFalse(FitnessSyncWatcher.shouldRun(64.0, doneOn = "2026-12-07", today = today))
    }

    @Test
    fun theRunWaitsForScoringToSettle() {
        assertEquals(Duration.ofMinutes(3), FitnessSyncWatcher.SETTLE)
    }
}
