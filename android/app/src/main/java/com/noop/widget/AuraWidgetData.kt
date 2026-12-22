package com.noop.widget

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.util.Log
import androidx.glance.appwidget.updateAll
import com.noop.NoopApplication
import com.noop.analytics.VitalBands
import com.noop.ui.NoopPrefs
import com.noop.ui.UnitPrefs
import com.noop.ui.aura.NightReading
import com.noop.ui.aura.loadNightReading
import com.noop.ui.logicalDayNow
import com.noop.ui.stepsReadings
import com.noop.ui.vitalsFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/*
 * FORK: what the Sleep, Steps and Vitals widgets show (docs/FORK_CHANGES.md, FC-013). Each figure comes from the
 * function the matching screen uses, so a widget and its screen cannot state two values for one night or day.
 */

/** One day's bar. [value] is null when the day has no count; [estimated] when it comes from the motion model. */
internal data class WidgetStep(val day: LocalDate, val value: Int?, val estimated: Boolean)

internal data class WidgetSteps(val days: List<WidgetStep>) {
    val today: WidgetStep get() = days.last()

    /** The mean of the days before today that have a count: today is still being walked. */
    val average: Int? get() = days.dropLast(1).mapNotNull { it.value }.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
}

internal data class WidgetVital(val label: String, val value: String, val inRange: Boolean)

internal data class WidgetVitals(val day: LocalDate, val rows: List<WidgetVital>) {
    val outside: Int get() = rows.count { !it.inRange }
}

internal object AuraWidgetData {
    /** The newest night with sleep, or null. */
    suspend fun night(app: NoopApplication): NightReading? {
        val days = days(app)
        val row = days.lastOrNull { (it.totalSleepMin ?: 0.0) > 0.0 } ?: return null
        return loadNightReading(app.repository, app.activeDeviceId, row, days)
    }

    suspend fun steps(app: NoopApplication, today: LocalDate = logicalDayNow()): WidgetSteps {
        val source = stepsReadings(app.repository, app.activeDeviceId)
        val byDay = source.readings.associateBy { it.day }
        return WidgetSteps(
            (6L downTo 0L).map { back ->
                val day = today.minusDays(back)
                WidgetStep(day, byDay[day.toString()]?.value?.let { Math.round(it).toInt() }, day.toString() in source.estimatedDays)
            },
        )
    }

    /**
     * The newest day with a resting heart rate or HRV, judged like the Vital signs screen judges it. A raw or
     * estimated blood oxygen value is left out: the app itself makes no in-or-out claim for those.
     */
    suspend fun vitals(app: NoopApplication): WidgetVitals? {
        val days = days(app)
        val row = days.lastOrNull { it.restingHr != null || it.avgHrv != null } ?: return null
        suspend fun series(key: String) =
            app.repository.metricSeriesComputedUnion(app.activeDeviceId, key, row.day, row.day).associate { it.day to it.value }
        val estimate = NoopPrefs.spo2CandidateDisplay(app)
        val vitals = vitalsFor(
            row, days, UnitPrefs.temperature(app), if (estimate) series("spo2_candidate") else emptyMap(), estimate,
            series("hrv_rr_overcount"), UnitPrefs.skinTempPreferred(app),
        )
        val rows = vitals.filter { it.key != "spo2raw" && !it.isEstimate && it.banding.band != VitalBands.Band.NO_DATA }
            .mapNotNull { v -> v.formattedValue?.let { WidgetVital(v.label, it, v.banding.band == VitalBands.Band.IN_RANGE) } }
        return if (rows.isEmpty()) null else WidgetVitals(LocalDate.parse(row.day), rows)
    }

    private suspend fun days(app: NoopApplication) = app.repository.recentDaysMergedFlow(app.activeDeviceId).first()
}

/** Redraws the three widgets when the day rows change. The system asks for them every half hour as well. */
internal object AuraWidgets {
    private const val TAG = "AuraWidgets"
    private const val SETTLE_MS = 5_000L
    private val started = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Counts redraws, so a widget whose session is still open reads its data again instead of repeating it. */
    val version = MutableStateFlow(0)

    @OptIn(FlowPreview::class)
    fun start(app: NoopApplication) {
        if (!started.compareAndSet(false, true)) return
        app.registerComponentCallbacks(object : ComponentCallbacks {
            private var dark = WidgetTheme.isDark(app)

            override fun onConfigurationChanged(newConfig: Configuration) {
                val now = WidgetTheme.isDark(app)
                if (now != dark) restyle(app)
                dark = now
            }

            @Deprecated("Required by the interface")
            override fun onLowMemory() = Unit
        })
        scope.launch {
            try {
                // Scoring writes a night in several transactions; the pause waits for the last one.
                app.repository.recentDaysMergedFlow(app.activeDeviceId).debounce(SETTLE_MS).collect { redraw(app) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Widgets no longer follow the day rows; the half-hourly update still runs", e)
                started.set(false)
            }
        }
    }

    /** Draws every widget again in the theme the app now has. Nothing about their data has changed. */
    fun restyle(context: Context) {
        val app = context.applicationContext
        scope.launch {
            redraw(app)
            WidgetSnapshotStore.revision.update { it + 1 }
            listOf(NoopGlanceWidget(), NoopCompactGlanceWidget(), HrGlanceWidget(), StressGlanceWidget(), CoachBriefGlanceWidget()).forEach { w ->
                runCatching { w.updateAll(app) }.onFailure { if (it is CancellationException) throw it }
            }
        }
    }

    private suspend fun redraw(context: Context) {
        version.update { it + 1 }
        listOf(SleepGlanceWidget(), StepsGlanceWidget(), VitalsGlanceWidget()).forEach { w ->
            runCatching { w.updateAll(context) }.onFailure { if (it is CancellationException) throw it }
        }
    }
}
