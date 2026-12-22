package com.noop.fork

import android.content.Context
import com.noop.ui.AppViewModel
import com.noop.ui.ProfileStore
import fitness.daylog.LiveHeartRate
import kotlinx.coroutines.flow.StateFlow

/**
 * FORK: the strap app's live heart rate for the fitness modules (docs/FORK_CHANGES.md, FC-007).
 *
 * Reads the same smoothed bpm the strap app's Live screen shows, and holds the live stream through the view
 * model's own counter (`requestRealtimeHr` / `releaseRealtimeHr`). Calling the BLE client directly would stop
 * the stream under any other holder, the overnight HRV window among them. Zones come from the strap app's
 * profile (age-based or the user's override), so they match its Live screen.
 */
internal class NoopLiveHeartRate(
    private val viewModel: AppViewModel,
    private val context: Context,
) : LiveHeartRate {

    override val bpm: StateFlow<Int?> get() = viewModel.bpm

    override val maxHr: Int get() = ProfileStore.from(context).hrMax

    override fun zone(bpm: Int): Int = ProfileStore.from(context).hrZoneSet.zoneNumber(bpm.toDouble())

    override fun acquire() = viewModel.requestRealtimeHr()

    override fun release() = viewModel.releaseRealtimeHr()
}
