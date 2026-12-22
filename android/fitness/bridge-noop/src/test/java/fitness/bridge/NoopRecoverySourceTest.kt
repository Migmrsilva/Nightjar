package fitness.bridge

import fitness.daylog.DailyMetrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate

class NoopRecoverySourceTest {

    private val date = LocalDate.of(2026, 12, 6)

    @Test
    fun `reads the requested day and converts it`() = runTest {
        var asked: LocalDate? = null
        val source = NoopRecoverySource(reader = { d ->
            asked = d
            NoopDayRow(day = d.toString(), recovery = 40.0, effort = 100.0)
        })

        val m = source.dailyMetrics(date)

        assertEquals(date, asked)
        assertEquals(DailyMetrics(date, recovery = 40.0, strain = 21.0), m)
    }

    @Test
    fun `no row is no strap data`() = runTest {
        val source = NoopRecoverySource(reader = { null })
        assertNull(source.dailyMetrics(date))
    }

    @Test
    fun `failed read is reported and returned as no strap data`() = runTest {
        val boom = IllegalStateException("db closed")
        var reported: Throwable? = null
        val source = NoopRecoverySource(reader = { throw boom }, onError = { reported = it })

        assertNull(source.dailyMetrics(date))
        assertSame(boom, reported)
    }

    @Test
    fun `cancellation is not swallowed`() = runTest {
        val source = NoopRecoverySource(reader = { throw CancellationException("left screen") })
        try {
            source.dailyMetrics(date)
            fail("expected CancellationException")
        } catch (_: CancellationException) {
            // expected
        }
    }

    @Test
    fun `fake source answers only the days it holds`() = runTest {
        val day = DailyMetrics(date, recovery = 80.0)
        val fake = FakeRecoverySource.of(day)

        assertEquals(day, fake.dailyMetrics(date))
        assertNull(fake.dailyMetrics(date.minusDays(1)))
        assertNull(FakeRecoverySource.NONE.dailyMetrics(date))
    }

    @Test
    fun `a range is read once and keyed by day, keeping only days in it`() = runTest {
        var reads = 0
        val source = NoopRecoverySource(
            reader = { error("the range read must not ask day by day") },
            rangeReader = { _, _ ->
                reads++
                listOf(
                    NoopDayRow(day = "2026-12-04", recovery = 30.0),
                    NoopDayRow(day = "2026-12-05"),
                    NoopDayRow(day = "2026-12-06", recovery = 70.0),
                    NoopDayRow(day = "2026-12-09", recovery = 99.0),
                    NoopDayRow(day = "not a day", recovery = 50.0),
                )
            },
        )
        val days = source.dailyMetricsRange(date.minusDays(2), date)
        assertEquals(1, reads)
        assertEquals(listOf(date.minusDays(2), date), days.keys.toList())
        assertEquals(70.0, days.getValue(date).recovery!!, 1e-9)
    }

    @Test
    fun `without a range reader the range asks day by day`() = runTest {
        val asked = mutableListOf<LocalDate>()
        val source = NoopRecoverySource(reader = { d -> asked += d; NoopDayRow(day = d.toString(), recovery = 50.0) })
        assertEquals(3, source.dailyMetricsRange(date.minusDays(2), date).size)
        assertEquals(listOf(date.minusDays(2), date.minusDays(1), date), asked)
    }

    @Test
    fun `a failed range read is reported and returned as no data`() = runTest {
        var reported: Throwable? = null
        val source = NoopRecoverySource(reader = { null }, onError = { reported = it }, rangeReader = { _, _ -> error("db closed") })
        assertEquals(emptyMap<LocalDate, DailyMetrics>(), source.dailyMetricsRange(date.minusDays(6), date))
        assertEquals("db closed", reported?.message)
    }
}
