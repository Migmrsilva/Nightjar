package fitness.gym.ui

import android.util.Log
import androidx.compose.runtime.staticCompositionLocalOf
import fitness.daylog.WorkoutActivityLog
import kotlinx.coroutines.CancellationException

/** Where finished workouts are reported so the strap app counts them as activity (D-039); null without one. */
internal val LocalWorkoutActivity = staticCompositionLocalOf<WorkoutActivityLog?> { null }

/**
 * Runs [block] on [log], if there is one. A failure is logged, never thrown: the gym write that reports a
 * workout has already happened and must not be undone or held up by the strap app.
 */
internal suspend fun reportActivity(log: WorkoutActivityLog?, block: suspend WorkoutActivityLog.() -> Unit) {
    if (log == null) return
    try {
        log.block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("FitnessGym", "Could not pass a workout to the strap app", e)
    }
}
