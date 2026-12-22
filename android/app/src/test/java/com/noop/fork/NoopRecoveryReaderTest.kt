package com.noop.fork

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.noop.data.DailyMetric
import com.noop.data.DemoSeeder
import com.noop.data.WhoopDatabase
import com.noop.data.WhoopRepository
import fitness.bridge.NoopRecoverySource
import fitness.daylog.RecoverySource
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * FORK: the strap read path end to end, below the UI (docs/FORK_CHANGES.md, FC-004).
 *
 * A real Room database with the strap app's own schema, read through the same `readDay` the app wires
 * into `RecoverySource`. This covers what the `:bridge-noop` unit tests cannot: that the fork reads the
 * merged day rows the Today screen reads, and that the stored units arrive converted.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class NoopRecoveryReaderTest {

    private lateinit var db: WhoopDatabase
    private lateinit var repo: WhoopRepository
    private lateinit var source: RecoverySource

    @Before
    fun openDatabase() {
        db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            WhoopDatabase::class.java,
        ).allowMainThreadQueries().build()
        repo = WhoopRepository(db.whoopDao())
        source = NoopRecoverySource(
            reader = { date -> NoopRecoveryReader.readDay(repo, STRAP, date) },
            rangeReader = { from, to -> NoopRecoveryReader.readRange(repo, STRAP, from, to) },
        )
    }

    @After
    fun closeDatabase() {
        db.close()
    }

    @Test
    fun `today from the demo history reaches the fitness modules in their units`() = runBlocking<Unit> {
        DemoSeeder.seedIfEmpty(repo)
        val today = LocalDate.now()
        val stored = repo.days(STRAP).single { it.day == today.toString() }

        val metrics = checkNotNull(source.dailyMetrics(today))

        assertEquals(today, metrics.date)
        assertEquals(stored.recovery!!, metrics.recovery!!, EPS)
        assertEquals(stored.avgHrv!!, metrics.hrvRmssdMs!!, EPS)
        assertEquals(stored.restingHr, metrics.restingHr)
        assertEquals(stored.totalSleepMin!!, metrics.sleepDurationMin!!, EPS)
        // The demo stores efficiency as a percentage already, so it passes through unchanged.
        assertEquals(stored.efficiency!!, metrics.sleepEfficiencyPct!!, EPS)
        // Stored strain is the strap app's 0 to 100 Effort; the fitness modules get 0 to 21.
        assertEquals(stored.strain!! * 21.0 / 100.0, metrics.strain!!, EPS)
        assertTrue(metrics.strain!! in 0.0..21.0)
    }

    @Test
    fun `every demo day reads back within the spec ranges`() = runBlocking<Unit> {
        DemoSeeder.seedIfEmpty(repo)
        val days = repo.days(STRAP).map { LocalDate.parse(it.day) }
        assertTrue("demo history should cover months, found ${days.size} days", days.size > 100)

        for (day in days) {
            val m = checkNotNull(source.dailyMetrics(day))
            assertTrue("$day recovery ${m.recovery}", m.recovery!! in 0.0..100.0)
            assertTrue("$day efficiency ${m.sleepEfficiencyPct}", m.sleepEfficiencyPct!! in 0.0..100.0)
            assertTrue("$day strain ${m.strain}", m.strain!! in 0.0..21.0)
        }
    }

    @Test
    fun `a night scored on the phone converts the fraction efficiency and Effort`() = runBlocking<Unit> {
        repo.upsertDailyMetrics(
            listOf(
                DailyMetric(
                    deviceId = "$STRAP-noop", day = DAY.toString(),
                    totalSleepMin = 452.0, efficiency = 0.91, restingHr = 52, avgHrv = 61.5,
                    recovery = 64.0, strain = 50.0,
                ),
            ),
        )

        val m = checkNotNull(source.dailyMetrics(DAY))

        assertEquals(64.0, m.recovery!!, EPS)
        assertEquals(61.5, m.hrvRmssdMs!!, EPS)
        assertEquals(52, m.restingHr)
        assertEquals(452.0, m.sleepDurationMin!!, EPS)
        assertEquals(91.0, m.sleepEfficiencyPct!!, EPS)
        assertEquals(10.5, m.strain!!, EPS)
    }

    @Test
    fun `imported history wins over the phone's own score, as on the Today screen`() = runBlocking<Unit> {
        repo.upsertDailyMetrics(
            listOf(
                DailyMetric(deviceId = STRAP, day = DAY.toString(), recovery = 80.0, strain = 42.0),
                DailyMetric(deviceId = "$STRAP-noop", day = DAY.toString(), recovery = 40.0, strain = 84.0),
            ),
        )

        val m = checkNotNull(source.dailyMetrics(DAY))

        assertEquals(80.0, m.recovery!!, EPS)
        assertEquals(8.82, m.strain!!, EPS)
    }

    @Test
    fun `a day with no row is no strap data`() = runBlocking<Unit> {
        assertNull(source.dailyMetrics(DAY))

        repo.upsertDailyMetrics(listOf(DailyMetric(deviceId = STRAP, day = DAY.toString(), recovery = 70.0)))

        assertNull(source.dailyMetrics(DAY.plusDays(1)))
        assertNotNull(source.dailyMetrics(DAY))
    }

    @Test
    fun `a range read gives the same days as reading them one by one`() = runBlocking<Unit> {
        DemoSeeder.seedIfEmpty(repo)
        val to = LocalDate.now()
        val from = to.minusDays(44)

        val range = source.dailyMetricsRange(from, to)

        assertEquals(45, range.size)
        assertEquals(from, range.keys.first())
        for ((day, metrics) in range) assertEquals(source.dailyMetrics(day), metrics)
    }

    @Test
    fun `sleep stages, breathing, skin temperature, SpO2 and steps come through`() = runBlocking<Unit> {
        repo.upsertDailyMetrics(
            listOf(
                DailyMetric(
                    deviceId = STRAP, day = DAY.toString(), recovery = 70.0,
                    deepMin = 95.0, remMin = 110.0, respRateBpm = 14.6, skinTempDevC = -0.3, spo2Pct = 96.4, steps = 9120,
                ),
            ),
        )

        val m = checkNotNull(source.dailyMetricsRange(DAY.minusDays(3), DAY)[DAY])

        assertEquals(95.0, m.deepSleepMin!!, EPS)
        assertEquals(110.0, m.remSleepMin!!, EPS)
        assertEquals(14.6, m.respRateBpm!!, EPS)
        assertEquals(-0.3, m.skinTempDevC!!, EPS)
        assertEquals(96.4, m.spo2Pct!!, EPS)
        assertEquals(9120, m.steps)
        assertEquals(m, source.dailyMetrics(DAY))
    }

    private companion object {
        /** The strap app's canonical WHOOP source id, which the demo also writes under. */
        const val STRAP = "my-whoop"
        val DAY: LocalDate = LocalDate.of(2026, 11, 30)
        const val EPS = 1e-9
    }
}
