package com.noop.ui.aura

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.noop.data.DailyMetric
import com.noop.data.WhoopRepository
import com.noop.ui.localDayString
import com.noop.ui.logicalDayNow
import com.noop.ui.selectNight
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import fitness.ui.R as FitR

/*
 * FORK: one funnel for "last night" (docs/FORK_CHANGES.md, FC-013). Today's pill and card, the Sleep ring and the
 * widgets state the same facts (asleep, need, short of it, bed and wake), so they all resolve them here.
 */

/**
 * The night's sleep need in minutes: the figure imported with the day, else the person's own average with a
 * 7.5 h floor. The one rule behind every "of your need" text.
 */
internal fun sleepNeedMin(day: String, importedNeed: Map<String, Double>, days: List<DailyMetric>): Double =
    sleepNeedMin(day, importedNeed, averageNeedMin(days))

internal fun sleepNeedMin(day: String, importedNeed: Map<String, Double>, averageNeedMin: Double): Double =
    importedNeed[day]?.takeIf { it > 0.0 } ?: averageNeedMin

/** Average sleep over every night with data, never below 7.5 h. */
internal fun averageNeedMin(days: List<DailyMetric>): Double {
    val slept = days.mapNotNull { it.totalSleepMin }.filter { it > 0.0 }
    return maxOf(NEED_FLOOR_MIN, if (slept.isEmpty()) NEED_FLOOR_MIN else slept.sum() / slept.size)
}

private const val NEED_FLOOR_MIN = 450.0

/**
 * A night as the app states it. Minutes are whole numbers from here on, so "asleep" plus "short" always adds up
 * to "need" on screen.
 */
data class NightReading(val day: String, val asleepMin: Int, val needMin: Int, val onsetTs: Long?, val wakeTs: Long?) {
    /** Minutes missing to the need; negative when the night went past it. */
    val shortMin: Int get() = needMin - asleepMin

    /** How much of the need was slept, 0 to 1. */
    val fraction: Float get() = if (needMin <= 0) 0f else (asleepMin / needMin.toFloat()).coerceIn(0f, 1f)

    companion object {
        /** Null when the day has no sleep. */
        internal fun of(daily: DailyMetric?, needMin: Double, window: Pair<Long, Long>?): NightReading? {
            val asleep = daily?.totalSleepMin?.takeIf { it > 0.0 } ?: return null
            return NightReading(daily.day, asleep.roundToInt(), needMin.roundToInt(), window?.first, window?.second)
        }
    }
}

/** [daily]'s night with its need and its bed and wake time. */
internal suspend fun loadNightReading(repo: WhoopRepository, strapId: String, daily: DailyMetric, days: List<DailyMetric>): NightReading? {
    if ((daily.totalSleepMin ?: 0.0) <= 0.0) return null
    val imported = repo.metricSeries("my-whoop", "sleep_need_min", daily.day, daily.day).associate { it.day to it.value }
    return NightReading.of(daily, sleepNeedMin(daily.day, imported, days), loadNightWindow(repo, strapId, daily.day, days))
}

/** The bed and wake time of the night that ended on [day], through the same selector the Sleep screen uses. */
internal suspend fun loadNightWindow(repo: WhoopRepository, strapId: String, day: String, days: List<DailyMetric>): Pair<Long, Long>? {
    val date = runCatching { LocalDate.parse(day) }.getOrNull() ?: return null
    val zone = ZoneId.systemDefault()
    val from = date.minusDays(1).atStartOfDay(zone).toEpochSecond()
    val to = date.plusDays(1).atStartOfDay(zone).toEpochSecond()
    val blocks = WhoopRepository.mergeSleepRichness(
        repo.sleepSessionsUnion(strapId, from, to), repo.computedSleepSessionsUnion(strapId, from, to),
    ) { localDayString(it.endTs) }.filter { localDayString(it.endTs) == day }.sortedBy { it.effectiveStartTs }
    if (blocks.isEmpty()) return null
    val night = selectNight(listOf(blocks), days, 0, repo.habitualMidsleepSec(strapId)) ?: return null
    return (night.heroOnsetTs ?: night.session.effectiveStartTs) to (night.heroWakeTs ?: night.session.endTs)
}

/**
 * Which night a day's own overnight figures are from: "Last night" on today, else the day it ended. NOOP stamps a
 * night with the day of waking everywhere else, carried nights included, so the evening's date must not appear here.
 */
@Composable
internal fun nightLabel(day: String?): String {
    val date = day?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    return if (date == null || date == logicalDayNow()) stringResource(FitR.string.aura_last_night) else shortDay(date)
}
