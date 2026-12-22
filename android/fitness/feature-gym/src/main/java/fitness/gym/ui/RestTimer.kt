package fitness.gym.ui

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import fitness.gym.R
import fitness.gym.logic.RestCountdown
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The rest timer between sets: the in-app countdown, a notification counting down beside it, and an alarm
 * that says "rest over" when it ends, even with the screen off or the app closed (docs/DECISIONS.md, D-020).
 *
 * It also guides interval cardio (D-026): hard part, easy part, next hard part, with an alert at each change.
 * Each finished hard part ticks its interval. The chain lives in the alarm too, so it carries on with the
 * phone in a pocket or the app closed.
 *
 * One timer at a time; starting a new one replaces the old.
 */
object RestTimer {
    enum class Phase { REST, HARD, EASY }

    /**
     * A guided interval block of the workout slot [ownerId]. [setIds]: the intervals still to do, the one
     * running first while it is hard.
     */
    data class Intervals(val ownerId: Long, val setIds: List<Long>, val total: Int, val workSeconds: Int, val easySeconds: Int) {
        /** 1-based number of the interval [setIds] starts with. */
        val number: Int get() = total - setIds.size + 1
    }

    data class Running(
        val countdown: RestCountdown,
        val label: String,
        val phase: Phase = Phase.REST,
        val intervals: Intervals? = null,
    )

    private val state = MutableStateFlow<Running?>(null)

    val running: StateFlow<Running?> = state.asStateFlow()

    fun start(context: Context, seconds: Int, label: String, now: Long = System.currentTimeMillis(), phase: Phase = Phase.REST) =
        show(context.applicationContext, Running(RestCountdown.start(now, seconds), label, phase))

    /** Starts guided intervals with the first of [setIds] hard. Nothing to do for an empty list. */
    fun startIntervals(
        context: Context,
        ownerId: Long,
        setIds: List<Long>,
        total: Int,
        workSeconds: Int,
        easySeconds: Int,
        label: String,
        now: Long = System.currentTimeMillis(),
    ) {
        if (setIds.isEmpty() || workSeconds <= 0) return
        val intervals = Intervals(ownerId, setIds, maxOf(total, setIds.size), workSeconds, maxOf(0, easySeconds))
        show(context.applicationContext, Running(RestCountdown.start(now, workSeconds), label, Phase.HARD, intervals))
    }

    /** Adds (or takes off) time. Taking off past the end moves on as if the time had run out. */
    fun adjust(context: Context, deltaSeconds: Int, now: Long = System.currentTimeMillis()) {
        val current = state.value ?: return
        val next = current.copy(countdown = current.countdown.adjusted(deltaSeconds, now))
        if (next.countdown.isOver(now)) advance(context.applicationContext, current, now, alert = false) else show(context.applicationContext, next)
    }

    fun stop(context: Context) {
        val app = context.applicationContext
        state.value = null
        RestAlarm.cancel(app)
        RestNotifications.cancelCountdown(app)
    }

    /**
     * The in-app countdown reached zero. Moves on now rather than waiting for the alarm, which Android may
     * deliver late; the alarm it replaces never fires.
     */
    fun onDue(context: Context, endsAt: Long, now: Long = System.currentTimeMillis()) {
        val current = state.value ?: return
        if (current.countdown.endsAt == endsAt && current.countdown.isOver(now)) advance(context.applicationContext, current, now, alert = true)
    }

    /**
     * The alarm fired. A stale alarm cannot reach here: every start replaces the one pending alarm. [fromAlarm]
     * is the timer as the alarm recorded it, for when the process was gone and memory is empty.
     */
    internal fun onAlarm(context: Context, endsAt: Long, fromAlarm: Running?) {
        val current = state.value
        when {
            current != null && current.countdown.endsAt == endsAt -> advance(context, current, System.currentTimeMillis(), alert = true)
            current == null && fromAlarm != null -> advance(context, fromAlarm, System.currentTimeMillis(), alert = true)
            current == null -> {
                RestNotifications.cancelCountdown(context)
                RestNotifications.showOver(context, Phase.REST, null)
            }
        }
    }

    /** What happens when [current] runs out. */
    private fun advance(context: Context, current: Running, now: Long, alert: Boolean) {
        val intervals = current.intervals
        when {
            current.phase == Phase.HARD && intervals != null -> {
                intervals.setIds.firstOrNull()?.let { id -> GymGraph.actions(context).write { completeIfOpen(id) } }
                val rest = intervals.copy(setIds = intervals.setIds.drop(1))
                when {
                    rest.easySeconds > 0 -> {
                        show(context, current.copy(countdown = RestCountdown.start(now, rest.easySeconds), phase = Phase.EASY, intervals = rest))
                        if (alert) RestNotifications.showOver(context, Phase.EASY, rest)
                    }
                    rest.setIds.isNotEmpty() -> nextHard(context, current, rest, now, alert)
                    else -> finish(context, alert, Phase.HARD, rest)
                }
            }
            current.phase == Phase.EASY && intervals != null -> {
                if (intervals.setIds.isNotEmpty()) nextHard(context, current, intervals, now, alert) else finish(context, alert, Phase.EASY, intervals)
            }
            else -> finish(context, alert, current.phase, null)
        }
    }

    private fun nextHard(context: Context, current: Running, intervals: Intervals, now: Long, alert: Boolean) {
        show(context, current.copy(countdown = RestCountdown.start(now, intervals.workSeconds), phase = Phase.HARD, intervals = intervals))
        if (alert) RestNotifications.showOver(context, Phase.HARD, intervals)
    }

    /** The timer is over: a rest, a single easy part, or the last part of an interval block. */
    private fun finish(context: Context, alert: Boolean, phase: Phase, intervals: Intervals?) {
        state.value = null
        RestAlarm.cancel(context)
        RestNotifications.cancelCountdown(context)
        if (alert) RestNotifications.showOver(context, phase, intervals, blockDone = intervals != null)
    }

    private fun show(context: Context, running: Running) {
        state.value = running
        RestNotifications.cancelOver(context)
        RestNotifications.showCountdown(context, running)
        RestAlarm.schedule(context, running)
    }
}

/** Fires when a rest or an interval part ends. Declared in this module's manifest, not exported. */
class RestOverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        RestTimer.onAlarm(app, intent.getLongExtra(RestAlarm.EXTRA_ENDS_AT, 0L), RestAlarm.runningFrom(intent))
    }
}

internal object RestAlarm {
    const val EXTRA_ENDS_AT = "fitness.gym.extra.REST_ENDS_AT"
    private const val EXTRA_STARTED_AT = "fitness.gym.extra.REST_STARTED_AT"
    private const val EXTRA_LABEL = "fitness.gym.extra.REST_LABEL"
    private const val EXTRA_PHASE = "fitness.gym.extra.REST_PHASE"
    private const val EXTRA_OWNER = "fitness.gym.extra.INTERVAL_OWNER"
    private const val EXTRA_SET_IDS = "fitness.gym.extra.INTERVAL_SET_IDS"
    private const val EXTRA_TOTAL = "fitness.gym.extra.INTERVAL_TOTAL"
    private const val EXTRA_WORK = "fitness.gym.extra.INTERVAL_WORK"
    private const val EXTRA_EASY = "fitness.gym.extra.INTERVAL_EASY"
    private const val REQUEST_CODE = 4500

    /**
     * Exact when the OS allows it (NOOP's manifest already declares the exact-alarm permissions), otherwise
     * as close as Android's idle rules let it. The screen is on during a workout, so the in-app countdown
     * is exact either way.
     */
    fun schedule(context: Context, running: RestTimer.Running) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val endsAt = running.countdown.endsAt
        val intent = pendingIntent(context, intent(context, running))
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        try {
            if (exact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endsAt, intent)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endsAt, intent)
            }
        } catch (e: SecurityException) {
            Log.w("FitnessGym", "Exact rest alarm refused; using an inexact one", e)
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endsAt, intent)
        }
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(pendingIntent(context, Intent(context, RestOverReceiver::class.java)))
    }

    /** The timer an alarm was set for, read back from its extras. */
    fun runningFrom(intent: Intent): RestTimer.Running? {
        val endsAt = intent.getLongExtra(EXTRA_ENDS_AT, 0L).takeIf { it > 0 } ?: return null
        val phase = intent.getStringExtra(EXTRA_PHASE)?.let { name -> RestTimer.Phase.entries.firstOrNull { it.name == name } } ?: RestTimer.Phase.REST
        val ids = intent.getLongArrayExtra(EXTRA_SET_IDS)
        val intervals = if (ids != null && phase != RestTimer.Phase.REST) {
            RestTimer.Intervals(
                intent.getLongExtra(EXTRA_OWNER, 0L),
                ids.toList(),
                intent.getIntExtra(EXTRA_TOTAL, ids.size),
                intent.getIntExtra(EXTRA_WORK, 0),
                intent.getIntExtra(EXTRA_EASY, 0),
            )
        } else {
            null
        }
        return RestTimer.Running(
            RestCountdown(intent.getLongExtra(EXTRA_STARTED_AT, endsAt), endsAt),
            intent.getStringExtra(EXTRA_LABEL).orEmpty(),
            phase,
            intervals,
        )
    }

    private fun intent(context: Context, running: RestTimer.Running): Intent =
        Intent(context, RestOverReceiver::class.java)
            .putExtra(EXTRA_ENDS_AT, running.countdown.endsAt)
            .putExtra(EXTRA_STARTED_AT, running.countdown.startedAt)
            .putExtra(EXTRA_LABEL, running.label)
            .putExtra(EXTRA_PHASE, running.phase.name)
            .apply {
                running.intervals?.let {
                    putExtra(EXTRA_OWNER, it.ownerId)
                    putExtra(EXTRA_SET_IDS, it.setIds.toLongArray())
                    putExtra(EXTRA_TOTAL, it.total)
                    putExtra(EXTRA_WORK, it.workSeconds)
                    putExtra(EXTRA_EASY, it.easySeconds)
                }
            }

    private fun pendingIntent(context: Context, intent: Intent): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

/** Notification ids from 4500 and channels named fitness_*, clear of NOOP's own (docs/DECISIONS.md, D-013). */
internal object RestNotifications {
    private const val CHANNEL_COUNTDOWN = "fitness_rest_timer"
    private const val CHANNEL_OVER = "fitness_rest_over"
    private const val ID_COUNTDOWN = 4500
    private const val ID_OVER = 4501
    private const val REQUEST_OPEN_APP = 4502
    private const val OVER_TIMEOUT_MS = 60_000L

    fun showCountdown(context: Context, running: RestTimer.Running) {
        val nm = manager(context) ?: return
        ensureChannels(context, nm)
        val endsAt = running.countdown.endsAt
        val title = when (running.phase) {
            RestTimer.Phase.REST -> context.getString(R.string.gym_notif_resting)
            RestTimer.Phase.HARD -> context.getString(R.string.gym_notif_hard)
            RestTimer.Phase.EASY -> context.getString(R.string.gym_notif_easy)
        }
        val text = running.intervals?.takeIf { running.phase == RestTimer.Phase.HARD }
            ?.let { "${running.label} · " + context.getString(R.string.gym_notif_hard_body, it.number, it.total) }
            ?: running.label
        val notification = Notification.Builder(context, CHANNEL_COUNTDOWN)
            .setSmallIcon(R.drawable.fitness_ic_stat_timer)
            .setContentTitle(title)
            .setContentText(text)
            .setWhen(endsAt)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            // Gone by itself shortly after the end, even if the alarm is late.
            .setTimeoutAfter(endsAt - System.currentTimeMillis() + 5_000L)
            .setContentIntent(openApp(context))
            .build()
        notify(nm, ID_COUNTDOWN, notification)
    }

    /**
     * The alert when a timer part ends: [phase] is what starts now for intervals (hard or easy), or what just
     * ended for a rest. [blockDone] says the last interval is behind.
     */
    fun showOver(context: Context, phase: RestTimer.Phase, intervals: RestTimer.Intervals?, blockDone: Boolean = false) {
        val nm = manager(context) ?: return
        ensureChannels(context, nm)
        val (title, body) = when {
            blockDone -> context.getString(R.string.gym_notif_intervals_done) to context.getString(R.string.gym_notif_intervals_done_body)
            phase == RestTimer.Phase.HARD && intervals != null ->
                context.getString(R.string.gym_notif_hard) to context.getString(R.string.gym_notif_hard_body, intervals.number, intervals.total)
            phase == RestTimer.Phase.EASY && intervals != null ->
                context.getString(R.string.gym_notif_easy) to context.getString(R.string.gym_notif_easy_body)
            // A single easy part, after an interval ticked by hand, ends in the next hard one.
            phase == RestTimer.Phase.EASY -> context.getString(R.string.gym_notif_hard) to context.getString(R.string.gym_notif_next_interval)
            else -> context.getString(R.string.gym_notif_rest_over) to context.getString(R.string.gym_notif_rest_over_body)
        }
        val notification = Notification.Builder(context, CHANNEL_OVER)
            .setSmallIcon(R.drawable.fitness_ic_stat_timer)
            .setContentTitle(title)
            .setContentText(body)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setTimeoutAfter(OVER_TIMEOUT_MS)
            .setContentIntent(openApp(context))
            .build()
        notify(nm, ID_OVER, notification)
    }

    fun cancelCountdown(context: Context) {
        manager(context)?.cancel(ID_COUNTDOWN)
    }

    fun cancelOver(context: Context) {
        manager(context)?.cancel(ID_OVER)
    }

    private fun manager(context: Context): NotificationManager? = context.getSystemService(NotificationManager::class.java)

    private fun ensureChannels(context: Context, nm: NotificationManager) {
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_COUNTDOWN, context.getString(R.string.gym_channel_rest), NotificationManager.IMPORTANCE_LOW)
                .apply { description = context.getString(R.string.gym_channel_rest_desc) },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_OVER, context.getString(R.string.gym_channel_rest_over), NotificationManager.IMPORTANCE_HIGH)
                .apply {
                    description = context.getString(R.string.gym_channel_rest_over_desc)
                    enableVibration(true)
                },
        )
    }

    /** Never let a notify() throw (revoked permission, OEM quirk) crash a set being logged, as NOOP does. */
    private fun notify(nm: NotificationManager, id: Int, notification: Notification) {
        try {
            nm.notify(id, notification)
        } catch (e: RuntimeException) {
            Log.w("FitnessGym", "Rest notification not shown", e)
        }
    }

    private fun openApp(context: Context): PendingIntent? {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        launch.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        return PendingIntent.getActivity(context, REQUEST_OPEN_APP, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
