package fitness.gym.ui

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import fitness.daylog.LiveHeartRate
import fitness.daylog.RecoveryRules
import fitness.daylog.RecoverySource
import fitness.daylog.RecoveryZone
import fitness.gym.R
import fitness.gym.data.StartAdjust
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

/** Today's recovery as the gym screens use it. [score] and [zone] are null without strap data for today. */
internal data class RecoveryToday(
    val date: LocalDate,
    val score: Double?,
    val zone: RecoveryZone?,
    /** Red days in a row up to today. */
    val redStreak: Int,
) {
    companion object {
        fun none(date: LocalDate) = RecoveryToday(date, null, null, 0)
    }
}

/**
 * Reads today's recovery, and the days before it for the red streak, through [RecoverySource] (the only
 * door into strap data, D-007). Without a source (a build or test with no strap app) it reports none, and
 * every workout runs as planned.
 */
internal class TodayRecovery(private val source: RecoverySource?) {
    private val state = MutableStateFlow(RecoveryToday.none(LocalDate.now()))
    val today: StateFlow<RecoveryToday> = state.asStateFlow()

    suspend fun refresh(today: LocalDate = LocalDate.now()) {
        val source = source ?: return
        try {
            val days = source.dailyMetricsRange(today.minusDays(STREAK_DAYS - 1L), today)
            val zonesNewestFirst = (0 until STREAK_DAYS).map { back -> RecoveryZone.of(days[today.minusDays(back.toLong())]?.recovery) }
            val score = days[today]?.recovery
            state.value = RecoveryToday(today, score, RecoveryZone.of(score), RecoveryRules.redStreak(zonesNewestFirst))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("FitnessGym", "Recovery read failed; training as planned", e)
            state.value = RecoveryToday.none(today)
        }
    }

    private companion object {
        /** Enough days to see the spec's lighter-week trigger. */
        const val STREAK_DAYS = RecoveryRules.RED_DAYS_FOR_LIGHTER_WEEK
    }
}

internal val LocalTodayRecovery = staticCompositionLocalOf { TodayRecovery(null) }

/** A workout's stored adjustment: started on a red day (one set fewer, weights held), or in a lighter week. */
internal const val ADJUST_RED = "red"
internal const val ADJUST_LIGHTER = "lighter"

/**
 * The banner on the workout screen: the session's own adjustment when it has one, else the guidance for
 * today's recovery zone (spec, "Recovery rules"); null shows none (no strap data and no adjustment).
 */
internal enum class TodayBannerKind {
    /** Half the sets this week. */
    LIGHTER_WEEK,

    /** Started on a red day: one set fewer, weights held. */
    RED_ADJUSTED,

    /** Red today, but the user chose to train as planned. */
    RED_PLANNED,
    YELLOW,
    GREEN;

    companion object {
        fun of(adjustment: String?, recovery: RecoveryToday): TodayBannerKind? = when {
            adjustment == ADJUST_LIGHTER -> LIGHTER_WEEK
            adjustment == ADJUST_RED && recovery.score != null -> RED_ADJUSTED
            recovery.score == null -> null
            recovery.zone == RecoveryZone.RED -> RED_PLANNED
            recovery.zone == RecoveryZone.YELLOW -> YELLOW
            recovery.zone == RecoveryZone.GREEN -> GREEN
            else -> null
        }
    }
}

/** The strap's live heart rate while training; null without a strap app behind the gym. */
internal val LocalLiveHeartRate = staticCompositionLocalOf<LiveHeartRate?> { null }

/**
 * Starts a workout from a routine (or an empty one for null), adjusted for today: half the sets in the
 * program's lighter week, one set fewer and no level-up on a red recovery day unless the user chose to train
 * as planned today (D-025). Then runs [onStarted].
 */
@Composable
internal fun rememberWorkoutStarter(onStarted: () -> Unit): (routineId: Long?) -> Unit {
    val gym = LocalGym.current
    val repo = gym.repository
    val recovery by LocalTodayRecovery.current.today.collectAsState()
    val program by repo.programWeek.collectAsState(initial = null)
    val ignoredOn by repo.recoveryBannerDismissedOn.collectAsState(initial = null)
    val name = stringResource(R.string.gym_workout_name)
    val started by rememberUpdatedState(onStarted)
    return { routineId ->
        val adjust = if (routineId == null) {
            StartAdjust.NONE
        } else {
            StartAdjust.forToday(
                lighterWeek = program?.lighterWeek == true && program?.state?.routineIds?.contains(routineId) == true,
                zone = recovery.zone,
                ignoreRecovery = ignoredOn == recovery.date,
            )
        }
        gym.writeThen({ startSession(routineId, name, adjust) }) { started() }
    }
}

/** The short label for a zone, for banners. */
@Composable
internal fun RecoveryZone.label(): String = stringResource(
    when (this) {
        RecoveryZone.RED -> R.string.gym_zone_red
        RecoveryZone.YELLOW -> R.string.gym_zone_yellow
        RecoveryZone.GREEN -> R.string.gym_zone_green
    },
)

internal fun percentText(score: Double): String = Math.round(score).toString()
