package com.noop.ui.aura

import android.content.Context
import com.noop.analytics.HydrationStore
import com.noop.fork.DayLog
import com.noop.fork.LogEvent
import com.noop.fork.LogKind
import com.noop.ui.AppViewModel
import com.noop.ui.NoopPrefs
import com.noop.ui.WorkoutEditing
import com.noop.ui.addCaffeineIntake
import com.noop.ui.removeCaffeineIntake
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * FORK: every quick log goes through here (docs/FORK_CHANGES.md, FC-013). Water and tea go to NOOP's hydration
 * store, coffee to its caffeine log and sessions to its workouts, so the rest of the app counts them; [DayLog]
 * only keeps the moment for the Timeline.
 */
internal class DayLogger(context: Context, private val viewModel: AppViewModel) {
    private val app = context.applicationContext
    private val log = DayLog.of(app)
    private val prefs get() = NoopPrefs.of(app)

    /** The amount a tap on the tile logs: the last one picked. Coffee has none until the user gives one. */
    fun usual(kind: LogKind): Double? = when (kind) {
        LogKind.WATER -> prefs.getInt(KEY_WATER, DEFAULT_WATER_ML).toDouble()
        LogKind.TEA -> prefs.getInt(KEY_TEA, DEFAULT_WATER_ML).toDouble()
        LogKind.COFFEE -> prefs.getInt(KEY_COFFEE, 0).takeIf { it > 0 }?.toDouble()
        else -> null
    }

    private fun remember(kind: LogKind, amount: Double) {
        val key = when (kind) {
            LogKind.WATER -> KEY_WATER
            LogKind.TEA -> KEY_TEA
            LogKind.COFFEE -> KEY_COFFEE
            else -> return
        }
        prefs.edit().putInt(key, amount.roundToInt()).apply()
    }

    suspend fun drink(kind: LogKind, amount: Double?, ts: Long, count: Int = 1) = withContext(Dispatchers.IO) {
        repeat(count.coerceIn(1, MAX_COUNT)) { i ->
            // One second apart, so two coffees keep their order and their own id.
            val at = ts - i
            val value = amount ?: usual(kind)
            var ref: String? = null
            when (kind) {
                LogKind.COFFEE -> {
                    val before = com.noop.ui.loadCaffeineIntakes(app).map { it.id }.toSet()
                    ref = addCaffeineIntake(app, at, value?.toString()).firstOrNull { it.id !in before }?.id
                }
                else -> HydrationStore.log(viewModel.repo, (value ?: DEFAULT_WATER_ML.toDouble()).roundToInt(), at)
            }
            log.add(LogEvent(DayLog.newId(), at, kind, amount = value, ref = ref))
        }
    }

    suspend fun take(name: String, dose: String?, ts: Long) = withContext(Dispatchers.IO) {
        log.add(LogEvent(DayLog.newId(), ts, LogKind.SUPPLEMENT, name = if (dose == null) name else "$name · $dose", ref = name))
    }

    suspend fun note(text: String, ts: Long) = withContext(Dispatchers.IO) {
        log.add(LogEvent(DayLog.newId(), ts, LogKind.NOTE, name = text.trim()))
    }

    /** A finished session ending at [endTs], checked by NOOP's own rules. False when they refuse it. */
    fun session(sport: String, minutes: Int, endTs: Long): Boolean {
        val row = WorkoutEditing.buildManualRowFromSpan(
            deviceId = viewModel.deviceId,
            startSeconds = endTs - minutes * 60L,
            endSeconds = endTs,
            sport = sport,
            avgHr = null,
            energyKcal = null,
        ) ?: return false
        viewModel.saveManualWorkout(row)
        return true
    }

    suspend fun remove(event: LogEvent) = withContext(Dispatchers.IO) {
        when (event.kind) {
            LogKind.WATER, LogKind.TEA -> event.amount?.let { HydrationStore.remove(viewModel.repo, it.roundToInt(), event.ts) }
            LogKind.COFFEE -> event.ref?.let { removeCaffeineIntake(app, it) }
            else -> Unit
        }
        log.remove(event)
    }

    suspend fun changeAmount(event: LogEvent, amount: Double) {
        remove(event)
        remember(event.kind, amount)
        drink(event.kind, amount, event.ts)
    }

    companion object {
        const val DEFAULT_WATER_ML = 250
        private const val MAX_COUNT = 12
        private const val KEY_WATER = "noop.fork.aura.waterMl"
        private const val KEY_TEA = "noop.fork.aura.teaMl"
        private const val KEY_COFFEE = "noop.fork.aura.coffeeMg"
        val waterChoices = listOf(150, 200, 250, 330, 500, 750)
        val coffeeChoices = listOf(60, 80, 95, 120, 150, 200)
    }
}
