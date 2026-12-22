package com.noop.ui.aura

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.noop.data.DailyMetric
import com.noop.ui.lastChargeDateLabel
import fitness.ui.R as FitR

/**
 * FORK: the day a reading was taken, for a tile that shows an older one because [day] has none (docs/FORK_CHANGES.md,
 * FC-013). [carries] are the tile's own fallbacks in its own order, so the date always belongs to the shown value.
 */
internal fun carriedFrom(day: DailyMetric?, vararg carries: DailyMetric?, reading: (DailyMetric) -> Any?): String? {
    if (day?.let(reading) != null) return null
    return carries.firstOrNull { it?.let(reading) != null }?.let { lastChargeDateLabel(it.day) }
}

/** What the heart-rate card's average covers: the day starts at sleep onset when NOOP knows it, else at midnight. */
@Composable
internal fun hrSinceText(fromOnset: Boolean, sinceMidnight: String): String =
    if (fromOnset) stringResource(FitR.string.aura_hr_since_sleep) else sinceMidnight
