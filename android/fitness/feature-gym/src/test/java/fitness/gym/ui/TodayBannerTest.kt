package fitness.gym.ui

import fitness.daylog.DailyMetrics
import fitness.daylog.RecoverySource
import fitness.daylog.RecoveryZone
import fitness.daylog.TestRecovery
import fitness.daylog.TestRecoverySource
import fitness.daylog.TestRecoveryStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** Phase 4's check: a red recovery day changes the workout banner (spec, "Recovery rules"). */
class TodayBannerTest {
    private val today = LocalDate.of(2026, 12, 7)

    private fun recovery(score: Double?) = RecoveryToday(today, score, RecoveryZone.of(score), 0)

    @Test
    fun eachZoneHasItsBanner() {
        assertEquals(TodayBannerKind.RED_PLANNED, TodayBannerKind.of(null, recovery(20.0)))
        assertEquals(TodayBannerKind.YELLOW, TodayBannerKind.of(null, recovery(50.0)))
        assertEquals(TodayBannerKind.GREEN, TodayBannerKind.of(null, recovery(80.0)))
        assertNull(TodayBannerKind.of(null, recovery(null)))
    }

    @Test
    fun theSessionsOwnAdjustmentComesFirst() {
        assertEquals(TodayBannerKind.RED_ADJUSTED, TodayBannerKind.of(ADJUST_RED, recovery(20.0)))
        assertEquals(TodayBannerKind.LIGHTER_WEEK, TodayBannerKind.of(ADJUST_LIGHTER, recovery(80.0)))
        assertEquals(TodayBannerKind.LIGHTER_WEEK, TodayBannerKind.of(ADJUST_LIGHTER, recovery(null)))
        // A red adjustment needs today's score to say anything.
        assertNull(TodayBannerKind.of(ADJUST_RED, recovery(null)))
    }

    @Test
    fun aRedTestDayTurnsAGreenBannerRed() = runBlocking {
        val strap = object : RecoverySource {
            override suspend fun dailyMetrics(date: LocalDate) = DailyMetrics(date, recovery = 82.0)
        }
        val store = object : TestRecoveryStore {
            var value: TestRecovery? = null
            override fun read() = value
            override fun write(value: TestRecovery?) {
                this.value = value
            }
        }
        val source = TestRecoverySource(strap, store, today = { today })
        val reader = TodayRecovery(source)

        reader.refresh(today)
        assertEquals(TodayBannerKind.GREEN, TodayBannerKind.of(null, reader.today.value))

        source.set(TestRecovery.CHOICES.first())
        reader.refresh(today)
        assertEquals(20.0, reader.today.value.score!!, 0.0)
        assertEquals(TodayBannerKind.RED_PLANNED, TodayBannerKind.of(null, reader.today.value))
        // Only today is red, so no streak towards a lighter week.
        assertEquals(1, reader.today.value.redStreak)
    }
}
