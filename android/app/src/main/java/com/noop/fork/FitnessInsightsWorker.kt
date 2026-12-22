package com.noop.fork

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.noop.NoopApplication
import com.noop.R
import fitness.food.ui.FoodGraph
import fitness.gym.ui.GymGraph
import fitness.insights.engine.Flag
import fitness.insights.engine.InsightsLoader
import fitness.insights.engine.Metric
import fitness.insights.ui.InsightsText
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * FORK: the daily insights job (spec, "Insights"; docs/FORK_CHANGES.md, FC-006).
 *
 * Runs right after the morning strap sync, started by [FitnessSyncWatcher] once last night's recovery is
 * scored (D-037), and each morning at about [MORNING] as the fallback. When last night has not synced yet it
 * looks again every hour until [LAST_TRY], so the note reflects the night just ended. It builds the same report as the insights screen and
 * posts at most one notification a day, and only when something is flagged: a quiet day sends nothing.
 */
class FitnessInsightsWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        try {
            run()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Daily insights run failed; the next morning tries again", e)
        }
        // Never Result.retry(): a missed morning is covered by the next one, and the once-a-day gate means a
        // late run cannot notify twice.
        return Result.success()
    }

    private suspend fun run() {
        val app = applicationContext as NoopApplication
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val today = LocalDate.now()
        if (prefs.getString(KEY_DONE_ON, null) == today.toString()) return

        val gym = GymGraph.repository(app)
        val food = FoodGraph.repository(app)
        // The strap's own scores: a test recovery from the debug screen never reaches a notification (D-038).
        val strap = NoopRecoveryReader.strapOnly(app.recoverySource)
        val reports = NoopSelfReports(app)
        val report = InsightsLoader.load(
            strap, gym::trainingDays, today, food::foodDays, food::proteinTargetG, gym.body::bodyDays, food::holdsWeight,
            selfReports = reports,
            heartRate = reports,
            // The notification never shows the effects, and they are the slowest part of a report (D-052).
            effects = false,
        )
        val synced = report.baseline(Metric.RECOVERY).today != null || report.baseline(Metric.SLEEP_HOURS).today != null
        if (!synced && LocalTime.now().isBefore(LAST_TRY)) {
            scheduleRetry(app)
            return
        }
        prefs.edit().putString(KEY_DONE_ON, today.toString()).apply()
        report.notification?.let { notify(app, it) }
    }

    companion object {
        private const val TAG = "FitnessInsights"
        private const val WORK = "fitness.insights.daily"
        private const val RETRY_WORK = "fitness.insights.retry"
        private const val PREFS = "fitness_insights"
        private const val KEY_DONE_ON = "done_on"
        private const val CHANNEL = "fitness_insights"
        private const val NOTIFICATION_ID = 4510

        /** The spec's fallback time when no sync has come in first. */
        val MORNING: LocalTime = LocalTime.of(7, 0)

        /** After this, a day without last night's data gets no note. */
        val LAST_TRY: LocalTime = LocalTime.of(12, 0)

        /** The day today's note was decided (posted, or nothing to say), as yyyy-MM-dd; null before the first. */
        internal fun doneOn(context: Context): String? =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_DONE_ON, null)

        /**
         * Daily at about [MORNING]. KEEP, as NOOP's own periodic workers do: replacing on every launch would
         * restart the period, so the first run would keep moving. Also starts [FitnessSyncWatcher], so the job
         * runs right after the morning sync when the app is alive (called from NoopApplication.onCreate).
         */
        fun ensureScheduled(context: Context) {
            (context.applicationContext as? NoopApplication)?.let(FitnessSyncWatcher::start)
            val now = ZonedDateTime.now()
            var next = now.with(MORNING)
            if (!next.isAfter(now)) next = next.plusDays(1)
            val request = PeriodicWorkRequestBuilder<FitnessInsightsWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(Duration.between(now, next).toMinutes(), TimeUnit.MINUTES)
                .build()
            runCatching {
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
            }
        }

        private fun scheduleRetry(context: Context) {
            val request = OneTimeWorkRequestBuilder<FitnessInsightsWorker>().setInitialDelay(1, TimeUnit.HOURS).build()
            runCatching {
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniqueWork(RETRY_WORK, ExistingWorkPolicy.REPLACE, request)
            }
        }

        @SuppressLint("MissingPermission") // guarded by areNotificationsEnabled() + runCatching
        private fun notify(context: Context, flag: Flag) {
            runCatching {
                if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
                ensureChannel(context)
                val body = InsightsText.flagBody(context, flag)
                val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
                val n = NotificationCompat.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_stat_heart)
                    .setContentTitle(InsightsText.flagTitle(context, flag))
                    .setContentText(body)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                    .setAutoCancel(true)
                    .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
                    .apply {
                        if (launch != null) {
                            setContentIntent(PendingIntent.getActivity(context, NOTIFICATION_ID, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                        }
                    }
                    .build()
                NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, n)
            }.onFailure { Log.w(TAG, "Insights notification not posted", it) }
        }

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val channel = NotificationChannel(
                CHANNEL,
                context.getString(fitness.insights.R.string.insights_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = context.getString(fitness.insights.R.string.insights_channel_description) }
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }
}
