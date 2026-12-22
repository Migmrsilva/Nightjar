package com.noop.fork

import com.noop.analytics.HRVReadiness
import com.noop.analytics.ReadinessTier
import fitness.daylog.DailyMetrics
import fitness.insights.engine.DayLogs
import fitness.insights.engine.Flags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Random
import kotlin.math.exp
import kotlin.math.ln

/**
 * FORK: the fitness HRV flag against NOOP's own HRV readiness on the same nights (spec, "Rules"; D-050).
 *
 * Both read ln RMSSD, a 7-night average and a band of the mean plus and minus 0.5 SD over 60 nights. On an
 * unbroken history with no sick or alcohol tags, which only the fork leaves out, they must agree every night:
 * the fork flags HRV exactly when NOOP calls the night suppressed, with the same band edges.
 */
class HrvBandParityTest {

    @Test
    fun `the fork's HRV band agrees with HRVReadiness night by night`() {
        for ((name, series) in scenarios()) {
            val first = LocalDate.of(2026, 1, 1)
            val metrics = series.mapIndexed { i, hrv ->
                val date = first.plusDays(i.toLong())
                date to DailyMetrics(date = date, hrvRmssdMs = hrv)
            }.toMap()
            val days = DayLogs.build(first, first.plusDays(series.size - 1L), metrics, emptyList())
            val byDate = days.associateBy { it.date }
            var suppressed = 0
            for (night in HRVReadiness.LONG_WINDOW - 1 until series.size) {
                val date = first.plusDays(night.toLong())
                val noop = checkNotNull(HRVReadiness.evaluate(series.subList(0, night + 1)))
                val band = checkNotNull(Flags.hrvBand(byDate, date))
                val flagged = band.week < band.low
                assertEquals("$name, night $night", noop.tier == ReadinessTier.SUPPRESSED, flagged)
                assertEquals("$name, night $night: 7-night baseline", noop.baseline7Ms, exp(band.week), 1e-9)
                assertEquals("$name, night $night: low edge", noop.normalLowMs, exp(band.low), 1e-9)
                assertEquals("$name, night $night: high edge", noop.normalHighMs, exp(band.high), 1e-9)
                if (flagged) suppressed++
            }
            // Every scenario but the steady one must exercise the suppressed side, or the agreement says little.
            if (name != "steady") assertTrue("$name never suppressed", suppressed > 0)
        }
    }

    /** Nightly RMSSD in ms, 200 nights each, no gaps. */
    private fun scenarios(): Map<String, List<Double>> {
        val random = Random(48_050)
        fun noisy(center: (Int) -> Double, sd: Double) = (0 until 200).map { i -> exp(ln(center(i)) + sd * random.nextGaussian()) }
        return mapOf(
            "steady" to List(200) { 62.0 },
            "noisy" to noisy({ 62.0 }, 0.12),
            "a hard block" to noisy({ i -> if (i in 120..140) 48.0 else 62.0 }, 0.10),
            "a rising base" to noisy({ i -> 50.0 + i * 0.1 }, 0.15),
            "an illness" to noisy({ i -> if (i in 150..156) 35.0 else 65.0 }, 0.08),
        )
    }
}
