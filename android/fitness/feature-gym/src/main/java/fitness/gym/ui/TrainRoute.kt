package fitness.gym.ui

import android.net.Uri
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import fitness.daylog.LiveHeartRate
import fitness.daylog.RecoverySource
import fitness.daylog.WorkoutActivityLog

/** Where a picked exercise goes: a routine, the workout in progress, or a swap of one workout slot. */
internal sealed interface PickTarget {
    fun encode(): String

    data class Routine(val routineId: Long) : PickTarget {
        override fun encode() = "routine:$routineId"
    }

    data class AddToSession(val sessionId: Long) : PickTarget {
        override fun encode() = "add:$sessionId"
    }

    data class Swap(val sessionExerciseId: Long) : PickTarget {
        override fun encode() = "swap:$sessionExerciseId"
    }

    companion object {
        fun decode(value: String?): PickTarget? {
            val (kind, id) = value?.split(':', limit = 2)?.takeIf { it.size == 2 } ?: return null
            val n = id.toLongOrNull() ?: return null
            return when (kind) {
                "routine" -> Routine(n)
                "add" -> AddToSession(n)
                "swap" -> Swap(n)
                else -> null
            }
        }
    }
}

private object Routes {
    const val HOME = "home"
    const val EQUIPMENT = "equipment"
    const val LIBRARY = "library?pick={pick}"
    const val CUSTOM = "custom?pick={pick}"
    const val EXERCISE = "exercise/{id}"
    const val ROUTINE = "routine/{id}"
    const val WORKOUT = "workout"
    const val HISTORY = "history"
    const val SESSION = "session/{id}"
    const val SETTINGS = "settings"
    const val PROGRAM = "program"
    const val BODY = "body"

    fun library(pick: PickTarget?) = if (pick == null) "library" else "library?pick=${Uri.encode(pick.encode())}"
    fun custom(pick: PickTarget?) = if (pick == null) "custom" else "custom?pick=${Uri.encode(pick.encode())}"
    fun exercise(id: String) = "exercise/${Uri.encode(id)}"
    fun routine(id: Long) = "routine/$id"
    fun session(id: Long) = "session/$id"
}

private val pickArgument = navArgument("pick") {
    type = NavType.StringType
    nullable = true
    defaultValue = null
}

/**
 * The Train tab: everything gym, behind one composable the app-side host places in NOOP's navigation.
 * [bottomInset] is the height of NOOP's floating bottom bar (docs/DECISIONS.md, D-019). [recovery] is the
 * strap data door (D-007); without it every workout runs as planned. [liveHeartRate] shows the strap's heart
 * rate on the workout screen (D-034); without it the reading is left out. [workoutActivity] passes finished
 * workouts to the strap app so they count as activity there (D-039); without it they stay in the gym.
 * [overview] is what the app shows at the top of Train: the week, the streak and last week, from the strap
 * app's own workout list (D-061).
 */
@Composable
fun TrainRoute(
    bottomInset: Dp,
    recovery: RecoverySource? = null,
    liveHeartRate: LiveHeartRate? = null,
    workoutActivity: WorkoutActivityLog? = null,
    modifier: Modifier = Modifier,
    overview: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    val gym = remember { GymGraph.actions(context) }
    val todayRecovery = remember(recovery) { TodayRecovery(recovery) }
    LaunchedEffect(Unit) { GymGraph.ensureLibrary(context) }
    // Lists the pictures before any list needs them, so rows do not shift when they appear.
    LaunchedEffect(Unit) { ExerciseImages.prepare(context) }
    // Once per install: the last two weeks' workouts, finished before the strap app was told about them (D-039).
    LaunchedEffect(workoutActivity) {
        if (workoutActivity != null) {
            gym.write { activityBackfill().forEach { workout -> reportActivity(workoutActivity) { add(workout) } } }
        }
    }
    val nav = rememberNavController()
    val fade = tween<Float>(durationMillis = 240)

    fun pick(target: PickTarget, exerciseId: String) {
        when (target) {
            is PickTarget.Routine -> gym.write { addRoutineExercise(target.routineId, exerciseId) }
            is PickTarget.AddToSession -> gym.write { addSessionExercise(target.sessionId, exerciseId) }
            is PickTarget.Swap -> gym.write { swapSessionExercise(target.sessionExerciseId, exerciseId) }
        }
        // Leave the picker, and the custom-exercise form if the pick came from there.
        nav.popBackStack(Routes.LIBRARY, inclusive = true)
    }

    CompositionLocalProvider(
        LocalGym provides gym,
        LocalTodayRecovery provides todayRecovery,
        LocalLiveHeartRate provides liveHeartRate,
        LocalWorkoutActivity provides workoutActivity,
    ) {
        NavHost(
            navController = nav,
            startDestination = Routes.HOME,
            modifier = modifier,
            enterTransition = { fadeIn(fade) },
            exitTransition = { fadeOut(fade) },
            popEnterTransition = { fadeIn(fade) },
            popExitTransition = { fadeOut(fade) },
        ) {
            composable(Routes.HOME) {
                TrainHomeScreen(
                    bottomInset = bottomInset,
                    onOpenWorkout = { nav.openWorkout() },
                    onOpenRoutine = { nav.navigate(Routes.routine(it)) },
                    onOpenLibrary = { nav.navigate(Routes.library(null)) },
                    onOpenHistory = { nav.navigate(Routes.HISTORY) },
                    onOpenEquipment = { nav.navigate(Routes.EQUIPMENT) },
                    onOpenSettings = { nav.navigate(Routes.SETTINGS) },
                    onOpenProgramBuilder = { nav.navigate(Routes.PROGRAM) },
                    onOpenBody = { nav.navigate(Routes.BODY) },
                    overview = overview,
                )
            }
            composable(Routes.PROGRAM) { entry ->
                ProgramBuilderScreen(
                    bottomInset = bottomInset,
                    onBack = { nav.popIfCurrent(entry) },
                    onCreated = { nav.popBackStack(Routes.HOME, inclusive = false) },
                )
            }
            composable(Routes.EQUIPMENT) { entry ->
                EquipmentScreen(bottomInset, onBack = { nav.popIfCurrent(entry) })
            }
            composable(Routes.LIBRARY, arguments = listOf(pickArgument)) { entry ->
                val target = PickTarget.decode(entry.arguments?.getString("pick"))
                LibraryScreen(
                    bottomInset = bottomInset,
                    picking = target != null,
                    onBack = { nav.popIfCurrent(entry) },
                    onSelect = { exercise ->
                        if (target != null) pick(target, exercise.id) else nav.navigate(Routes.exercise(exercise.id))
                    },
                    onCustom = { nav.navigate(Routes.custom(target)) },
                )
            }
            composable(Routes.CUSTOM, arguments = listOf(pickArgument)) { entry ->
                val target = PickTarget.decode(entry.arguments?.getString("pick"))
                CustomExerciseScreen(
                    bottomInset = bottomInset,
                    onBack = { nav.popIfCurrent(entry) },
                    onCreated = { id ->
                        if (target != null) {
                            pick(target, id)
                        } else {
                            nav.popIfCurrent(entry)
                            nav.navigate(Routes.exercise(id))
                        }
                    },
                )
            }
            composable(Routes.EXERCISE, arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
                ExerciseDetailScreen(
                    exerciseId = entry.arguments?.getString("id").orEmpty(),
                    bottomInset = bottomInset,
                    onBack = { nav.popIfCurrent(entry) },
                )
            }
            composable(Routes.ROUTINE, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                val routineId = entry.arguments?.getLong("id") ?: 0L
                RoutineEditorScreen(
                    routineId = routineId,
                    bottomInset = bottomInset,
                    onBack = { nav.popIfCurrent(entry) },
                    onAddExercise = { nav.navigate(Routes.library(PickTarget.Routine(routineId))) },
                    onStarted = { nav.openWorkout() },
                )
            }
            composable(Routes.WORKOUT) { entry ->
                WorkoutScreen(
                    bottomInset = bottomInset,
                    onBack = { nav.popIfCurrent(entry) },
                    onAddExercise = { sessionId -> nav.navigate(Routes.library(PickTarget.AddToSession(sessionId))) },
                    onSwap = { slotId -> nav.navigate(Routes.library(PickTarget.Swap(slotId))) },
                    onOpenExercise = { nav.navigate(Routes.exercise(it)) },
                    // The finished workout's summary, with back going to home.
                    onFinished = { id -> nav.navigate(Routes.session(id)) { popUpTo(Routes.HOME) } },
                    onDiscarded = { nav.popBackStack(Routes.HOME, inclusive = false) },
                )
            }
            composable(Routes.HISTORY) { entry ->
                HistoryScreen(
                    bottomInset = bottomInset,
                    onBack = { nav.popIfCurrent(entry) },
                    onOpenSession = { nav.navigate(Routes.session(it)) },
                )
            }
            composable(Routes.SESSION, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                SessionDetailScreen(
                    sessionId = entry.arguments?.getLong("id") ?: 0L,
                    bottomInset = bottomInset,
                    onBack = { nav.popIfCurrent(entry) },
                )
            }
            composable(Routes.SETTINGS) { entry ->
                GymSettingsScreen(bottomInset, onBack = { nav.popIfCurrent(entry) })
            }
            composable(Routes.BODY) { entry ->
                BodyScreen(bottomInset, onBack = { nav.popIfCurrent(entry) })
            }
        }
    }
}

/** The workout screen sits straight above home, however it was reached, so back always lands on home. */
private fun NavController.openWorkout() = navigate(Routes.WORKOUT) {
    popUpTo(Routes.HOME)
    launchSingleTop = true
}

/** Pops [entry] only while it is on top, so a double tap or a late callback never pops a second screen. */
private fun NavController.popIfCurrent(entry: NavBackStackEntry) {
    if (currentBackStackEntry?.id == entry.id) popBackStack()
}
