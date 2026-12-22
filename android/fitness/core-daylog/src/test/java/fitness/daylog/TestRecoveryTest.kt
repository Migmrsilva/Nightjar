package fitness.daylog

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class TestRecoveryTest {
    private val day = LocalDate.of(2026, 12, 7)
    private var today = day

    private val strap = object : RecoverySource {
        val rows = mapOf(
            day.minusDays(1) to DailyMetrics(day.minusDays(1), recovery = 71.0, restingHr = 52),
            day to DailyMetrics(day, recovery = 64.0, restingHr = 55, sleepDurationMin = 420.0),
        )

        override suspend fun dailyMetrics(date: LocalDate): DailyMetrics? = rows[date]
    }

    private val store = object : TestRecoveryStore {
        var value: TestRecovery? = null
        override fun read() = value
        override fun write(value: TestRecovery?) {
            this.value = value
        }
    }

    private val source = TestRecoverySource(strap, store, today = { today })

    @Test
    fun withoutATestValueEverythingReadsThrough() = runBlocking {
        assertNull(source.active())
        assertEquals(strap.rows[day], source.dailyMetrics(day))
        assertEquals(strap.rows, source.dailyMetricsRange(day.minusDays(1), day))
    }

    @Test
    fun aTestValueReplacesOnlyTodaysRecovery() = runBlocking {
        source.set(20.0)
        assertEquals(TestRecovery(day, 20.0), store.value)
        val todayRow = source.dailyMetrics(day)!!
        assertEquals(20.0, todayRow.recovery!!, 0.0)
        assertEquals(RecoveryZone.RED, RecoveryZone.of(todayRow.recovery))
        assertEquals(55, todayRow.restingHr)
        assertEquals(420.0, todayRow.sleepDurationMin!!, 0.0)
        assertEquals(strap.rows[day.minusDays(1)], source.dailyMetrics(day.minusDays(1)))

        val range = source.dailyMetricsRange(day.minusDays(1), day)
        assertEquals(listOf(day.minusDays(1), day), range.keys.toList())
        assertEquals(71.0, range.getValue(day.minusDays(1)).recovery!!, 0.0)
        assertEquals(20.0, range.getValue(day).recovery!!, 0.0)
        // A range that ends before today is untouched.
        assertEquals(mapOf(day.minusDays(1) to strap.rows[day.minusDays(1)]), source.dailyMetricsRange(day.minusDays(2), day.minusDays(1)))
    }

    @Test
    fun aDayWithoutStrapDataGetsJustTheTestRecovery() = runBlocking {
        today = day.plusDays(1)
        source.set(50.0)
        assertEquals(DailyMetrics(day.plusDays(1), recovery = 50.0), source.dailyMetrics(day.plusDays(1)))
        assertEquals(RecoveryZone.YELLOW, RecoveryZone.of(source.dailyMetricsRange(day, day.plusDays(1))[day.plusDays(1)]?.recovery))
    }

    @Test
    fun itLapsesAtMidnightAndCanBeCleared() = runBlocking {
        source.set(80.0)
        assertEquals(80.0, source.dailyMetrics(day)!!.recovery!!, 0.0)
        today = day.plusDays(1)
        assertNull(source.active())
        assertEquals(64.0, source.dailyMetrics(day)!!.recovery!!, 0.0)

        today = day
        source.set(80.0)
        source.set(null)
        assertNull(store.value)
        assertEquals(64.0, source.dailyMetrics(day)!!.recovery!!, 0.0)
    }

    @Test
    fun theChoicesAreOneOfEachZone() {
        assertEquals(
            listOf(RecoveryZone.RED, RecoveryZone.YELLOW, RecoveryZone.GREEN),
            TestRecovery.CHOICES.map { RecoveryZone.of(it) },
        )
    }
}
