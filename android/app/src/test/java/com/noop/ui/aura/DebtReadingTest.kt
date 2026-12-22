package com.noop.ui.aura

import com.noop.analytics.SleepDebt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DebtReadingTest {
    private val noop = SleepDebt.ledger(listOf("2026-12-19" to 400.0, "2026-12-20" to 460.0, "2026-12-21" to 425.0), needHours = 8.0)

    @Test
    fun withoutAnotherNeedNoopsOwnLedgerStands() {
        assertNull(DebtReading.of(noop, 40.0, emptyMap()))
        assertNull("an older imported need does not speak for the newest night", DebtReading.of(noop, 40.0, mapOf("2026-12-19" to 450.0)))
    }

    @Test
    fun theCardStatesTheRingsNeedAndTheTilesDebt() {
        val imported = mapOf("2026-12-20" to 470.0, "2026-12-21" to 449.0)
        val r = DebtReading.of(noop, 24.0, imported)!!
        assertEquals("the imported need wins, as on the ring", sleepNeedMin("2026-12-21", imported, 450.0), r.ledger.needMin, 0.0)
        assertEquals(24.0, r.debtMin, 0.0)
        // Fixed 8 h where nothing else is known, then the imported needs.
        assertEquals(listOf(-80.0, -10.0, -24.0), r.ledger.nights.map { it.deltaMin })
        assertEquals(-114.0, r.ledger.balanceMin, 1e-9)
    }
}
