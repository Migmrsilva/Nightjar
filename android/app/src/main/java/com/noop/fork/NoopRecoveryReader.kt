package com.noop.fork

import android.content.Context
import android.util.Log
import com.noop.NoopApplication
import com.noop.data.DailyMetric
import com.noop.data.WhoopRepository
import fitness.bridge.NoopDayRow
import fitness.bridge.NoopRecoverySource
import fitness.daylog.RecoverySource
import fitness.daylog.TestRecovery
import fitness.daylog.TestRecoverySource
import fitness.daylog.TestRecoveryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * FORK: the only code that reads strap data for the fitness modules (docs/FORK_CHANGES.md, FC-004).
 *
 * Lives in `:app` because it calls the strap app's own repository, and a library module cannot depend
 * on the application module (docs/DECISIONS.md, D-007). It only copies fields into [NoopDayRow]; all
 * conversion and validation happens in `:bridge-noop`, where it is unit tested.
 *
 * Reads the same merged daily rows the Today screen reads (`WhoopRepository.daysMerged`): per day and
 * per field, imported WHOOP history wins and on-device scoring fills the gaps.
 *
 * Wrapped in [TestRecoverySource], so the debug screen can pretend today's recovery was red, yellow or green,
 * today only (docs/DECISIONS.md, D-038). The morning notification reads the unwrapped strap source.
 */
internal object NoopRecoveryReader {

    private const val TAG = "FitnessBridge"

    fun create(app: NoopApplication): RecoverySource = TestRecoverySource(
        base = NoopRecoverySource(
            // The active strap is read on every call, so re-pairing or switching straps needs no restart.
            reader = { date -> withContext(Dispatchers.IO) { readDay(app.repository, app.activeDeviceId, date) } },
            onError = { Log.w(TAG, "Strap metrics read failed; reporting no strap data", it) },
            rangeReader = { from, to -> withContext(Dispatchers.IO) { readRange(app.repository, app.activeDeviceId, from, to) } },
        ),
        store = PrefsTestRecoveryStore(app),
    )

    /** The strap's own values, never a test value: for the morning notification. */
    fun strapOnly(source: RecoverySource): RecoverySource = (source as? TestRecoverySource)?.base ?: source

    /** The debug screen's test value lives in its own preferences file, apart from the strap app's. */
    private class PrefsTestRecoveryStore(context: Context) : TestRecoveryStore {
        private val prefs = context.applicationContext.getSharedPreferences("fitness_test_recovery", Context.MODE_PRIVATE)

        override fun read(): TestRecovery? {
            val day = prefs.getString("day", null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
            if (!prefs.contains("recovery")) return null
            return TestRecovery(day, prefs.getFloat("recovery", 0f).toDouble())
        }

        override fun write(value: TestRecovery?) {
            prefs.edit().apply {
                if (value == null) clear() else putString("day", value.day.toString()).putFloat("recovery", value.recovery.toFloat())
            }.apply()
        }
    }

    /** One day's merged row for [deviceId], copied field for field. Separate from [create] so it is testable. */
    suspend fun readDay(repository: WhoopRepository, deviceId: String, date: LocalDate): NoopDayRow? {
        // ISO yyyy-MM-dd: the strap app's own dailyMetric day key (local day the night ends on).
        val key = date.toString()
        val row = repository.daysMerged(deviceId).lastOrNull { it.day == key } ?: return null
        return copy(row)
    }

    /** Every merged row from [from] to [to], both included, in one read of the strap app's days. */
    suspend fun readRange(repository: WhoopRepository, deviceId: String, from: LocalDate, to: LocalDate): List<NoopDayRow> {
        val first = from.toString()
        val last = to.toString()
        // ISO day keys sort as dates. Later rows for a day win, as in readDay.
        return repository.daysMerged(deviceId)
            .filter { it.day in first..last }
            .associateBy { it.day }
            .values
            .map(::copy)
    }

    private fun copy(row: DailyMetric) = NoopDayRow(
        day = row.day,
        recovery = row.recovery,
        avgHrvMs = row.avgHrv,
        restingHr = row.restingHr,
        totalSleepMin = row.totalSleepMin,
        efficiency = row.efficiency,
        effort = row.strain,
        deepMin = row.deepMin,
        remMin = row.remMin,
        respRateBpm = row.respRateBpm,
        skinTempDevC = row.skinTempDevC,
        spo2Pct = row.spo2Pct,
        steps = row.steps,
    )
}
