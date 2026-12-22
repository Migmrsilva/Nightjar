package com.noop.fork

import android.content.Context
import android.util.Log
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.noop.NoopApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * FORK: runs the daily insights job right after the morning strap sync (docs/DECISIONS.md, D-037;
 * docs/FORK_CHANGES.md, FC-006).
 *
 * NOOP's offload sink fires before scoring is done (docs/NOOP_MAP.md, section 5), so this watches the
 * strap app's merged day rows instead, the flow its own notification and morning recap read: they re-emit
 * after every scoring transaction. Once today's recovery is scored, it queues [FitnessInsightsWorker]
 * [SETTLE] later; each new emission pushes that back, so the job reads the scores after the last write.
 * The worker's once-a-day gate keeps it to one note however often this fires, and the 07:00 job with its
 * hourly retries stays as the fallback when the app process is not running.
 *
 * Reads the active strap once when it starts; after a strap switch the 07:00 job covers the day until the
 * next app start.
 */
internal object FitnessSyncWatcher {
    private const val TAG = "FitnessInsights"
    private const val WORK = "fitness.insights.aftersync"

    /** Scoring writes a night in several transactions: wait for the last one before reading. */
    val SETTLE: Duration = Duration.ofMinutes(3)

    private val started = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun start(app: NoopApplication) {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            try {
                val deviceId = app.activeDeviceId
                app.repository.recentDaysMergedFlow(deviceId)
                    .map { days ->
                        val today = LocalDate.now()
                        today to days.lastOrNull { it.day == today.toString() }?.recovery
                    }
                    .distinctUntilChanged()
                    .collect { (today, recovery) ->
                        if (shouldRun(recovery, FitnessInsightsWorker.doneOn(app), today)) enqueue(app)
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Sync watcher stopped; the 07:00 job still runs", e)
                started.set(false)
            }
        }
    }

    /** Today's recovery is in and today's note has not been decided yet. */
    internal fun shouldRun(todayRecovery: Double?, doneOn: String?, today: LocalDate): Boolean =
        todayRecovery != null && doneOn != today.toString()

    private fun enqueue(context: Context) {
        val request = OneTimeWorkRequestBuilder<FitnessInsightsWorker>()
            .setInitialDelay(SETTLE.toMinutes(), TimeUnit.MINUTES)
            .build()
        runCatching {
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, request)
        }.onFailure { Log.w(TAG, "Insights run after sync not queued", it) }
    }
}
