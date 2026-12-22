package com.noop.ui.aura

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.noop.data.DailyMetric
import com.noop.data.WhoopRepository
import com.noop.ui.AppViewModel
import com.noop.ui.CARRY_FRESHNESS_DAYS
import com.noop.ui.freshRestScore
import java.time.LocalDate
import kotlinx.coroutines.CancellationException

/**
 * FORK: the Rest score, resolved once for every surface that prints it (docs/FORK_CHANGES.md, FC-013).
 *
 * Today reads the stored score, where an imported one wins its day. The widgets, the morning recap and the weekly
 * review worked it out again from the night's stages, which gives another number on every imported night, so one
 * night could read 94 in the app and 80 on the home screen.
 */
internal object RestReading {
    /** Each day's Rest from [from] on: the imported score where there is one, else NOOP's own. */
    suspend fun byDay(repo: WhoopRepository, strapDeviceId: String, from: String = "0000-00-00"): Map<String, Double> =
        try {
            repo.resolvedSeries("sleep_performance", "my-whoop", from, "9999-99-99", strapDeviceId = strapDeviceId)
                .values.associate { it.first to it.second }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyMap()
        }

    /** The Rest shown for [day]: its own, or on today only, the last night's while that is recent enough. */
    fun shown(byDay: Map<String, Double>, day: String, isToday: Boolean): Double? {
        val latest = byDay.entries.maxByOrNull { it.key }
        return freshRestScore(byDay[day], latest?.key, latest?.value, isTodaySelected = isToday, today = day)
    }

    /** Today's Rest for a surface without a screen. Reads only as far back as [shown] can carry a night. */
    suspend fun today(repo: WhoopRepository, strapDeviceId: String, todayKey: String): Double? =
        shown(byDay(repo, strapDeviceId, LocalDate.parse(todayKey).minusDays(CARRY_FRESHNESS_DAYS).toString()), todayKey, isToday = true)
}

/** Every day's Rest for a screen, read again when the day rows change. Null until the first read is in. */
@Composable
internal fun rememberRestByDay(viewModel: AppViewModel, days: List<DailyMetric>): Map<String, Double>? {
    var rest by remember { mutableStateOf<Map<String, Double>?>(null) }
    LaunchedEffect(days) { rest = RestReading.byDay(viewModel.repo, viewModel.activeStrapId) }
    return rest
}
