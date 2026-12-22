package com.noop.fork

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.remember
import com.noop.NoopApplication
import com.noop.ui.AppViewModel
import com.noop.ui.BottomBarStyleStore
import com.noop.ui.Palette
import com.noop.ui.ScreenScaffold
import com.noop.ui.aura.AuraColors
import com.noop.ui.aura.AuraGlow
import com.noop.ui.aura.AuraMetrics
import com.noop.ui.aura.AuraTrainOverview
import fitness.ai.ui.AiSettingsContent
import fitness.backup.BackupContent
import fitness.daylog.TestRecoverySource
import fitness.food.ui.MealsRoute
import fitness.gym.ui.TrainRoute
import fitness.insights.debug.StrapDebugContent
import fitness.insights.ui.InsightsColors
import fitness.insights.ui.InsightsContent
import fitness.insights.ui.LocalInsightsColors
import fitness.ui.LocalFitnessBackdrop

/**
 * FORK: app-side hosts for the fitness screens (docs/FORK_CHANGES.md, FC-005).
 *
 * Short content is wrapped in the strap app's own [ScreenScaffold], so it gets the app's page chrome and
 * bottom-bar clearance. Screens with long lists (the gym) draw their own frame with the same paddings and
 * get the bar's height from here instead (D-019). The modules cannot see the app's design system and draw
 * with MaterialTheme, which the app theme maps onto its tokens (D-009).
 */

/** Phase 0 strap debug screen: today's recovery read through RecoverySource. */
@Composable
internal fun FitnessDebugRoute() {
    val app = LocalContext.current.applicationContext as NoopApplication
    ScreenScaffold(title = stringResource(fitness.insights.R.string.fitness_debug_title)) {
        StrapDebugContent(
            source = app.recoverySource,
            testRecovery = app.recoverySource as? TestRecoverySource,
            selfReports = remember(app) { NoopSelfReports(app) },
        )
    }
}

/**
 * Insights: training against recovery, the body against its own normal, links. Strap data through RecoverySource,
 * the journal, mood and session heart rate through [NoopSelfReports].
 */
@Composable
internal fun FitnessInsightsRoute() {
    val app = LocalContext.current.applicationContext as NoopApplication
    val selfReports = remember(app) { NoopSelfReports(app) }
    ScreenScaffold(title = stringResource(fitness.insights.R.string.fitness_insights_title)) {
        // The status colours and the recovery ramp MaterialTheme has no slots for (D-062).
        val colors = InsightsColors(Palette.statusPositive, Palette.statusWarning, Palette.statusCritical) { Palette.recoveryColor(it) }
        CompositionLocalProvider(LocalInsightsColors provides colors) {
            InsightsContent(source = app.recoverySource, selfReports = selfReports, heartRate = selfReports)
        }
    }
}

/**
 * The Train tab: routines, logging, rest timer, history, programs, body tracking. Today's recovery comes through
 * RecoverySource, live heart rate through [NoopLiveHeartRate], which shares the strap app's ref-counted live
 * stream. Finished workouts go to the strap app's workouts through [NoopWorkoutActivity] (D-039).
 */
@Composable
internal fun FitnessTrainRoute(viewModel: AppViewModel, onOpen: (String) -> Unit = {}) {
    val app = LocalContext.current.applicationContext as NoopApplication
    val liveHeartRate = remember(viewModel) { NoopLiveHeartRate(viewModel, app) }
    val workoutActivity = remember(viewModel) { NoopWorkoutActivity(viewModel) }
    FitnessPage(AuraColors.glowFitness) {
        TrainRoute(
            bottomInset = BottomBarStyleStore.barHeightForContent(),
            recovery = app.recoverySource,
            liveHeartRate = liveHeartRate,
            workoutActivity = workoutActivity,
            overview = {
                AuraTrainOverview(
                    viewModel = viewModel,
                    onOpenWorkouts = { onOpen("workouts") },
                    onOpenGoals = { onOpen("aura_goals") },
                    onOpenMap = { onOpen("aura_map") },
                    onOpenReview = { onOpen("trends") },
                )
            },
        )
    }
}

/** AI (optional): which provider each AI task uses, the on-device helper, a local server and the Claude key (D-045). */
@Composable
internal fun FitnessAiRoute() {
    ScreenScaffold(title = stringResource(fitness.ai.R.string.ai_title)) {
        AiSettingsContent()
    }
}

/** Fitness backup: the fitness data in one file the user keeps (D-057). The strap data is in NOOP's own backup. */
@Composable
internal fun FitnessBackupRoute(onOpenStrapBackup: () -> Unit) {
    ScreenScaffold(title = stringResource(fitness.backup.R.string.backup_title)) {
        BackupContent(onOpenStrapBackup = onOpenStrapBackup)
    }
}

/**
 * The Meals tab: food logging, saved meals, recipes, targets. Body stats come from the strap app's profile, and
 * today's fluids from its hydration log through [NoopFluids] (D-060); the fluids card opens the strap app's
 * Hydration screen through [onOpenHydration].
 */
@Composable
internal fun FitnessMealsRoute(viewModel: AppViewModel, onOpenHydration: () -> Unit) {
    val context = LocalContext.current
    val profileHints = remember(context) { NoopProfileHints(context) }
    val fluids = remember(viewModel) { NoopFluids.of(viewModel, context) }
    FitnessPage(AuraColors.glowFood) {
        MealsRoute(
            bottomInset = BottomBarStyleStore.barHeightForContent(),
            profileHints = profileHints,
            fluids = fluids,
            onOpenFluids = onOpenHydration,
        )
    }
}

/** Gives the fitness screens the app's page glow, which the modules cannot see (D-061). */
@Composable
private fun FitnessPage(glow: Color, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalFitnessBackdrop provides { AuraGlow(glow, Modifier.fillMaxWidth().height(AuraMetrics.glowHeight)) },
        content = content,
    )
}
