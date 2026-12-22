package com.noop.ui.aura

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.analytics.HydrationGoal
import com.noop.analytics.HydrationStore
import com.noop.data.DailyMetric
import com.noop.data.WorkoutRow
import com.noop.ui.AppViewModel
import com.noop.ui.JOURNAL_DEVICE_ID
import com.noop.ui.NoopType
import com.noop.ui.Palette
import com.noop.ui.ProfileStore
import com.noop.ui.UnitFormatter
import com.noop.ui.UnitPrefs
import com.noop.ui.WorkoutDetailSheet
import com.noop.ui.WorkoutEditing
import com.noop.ui.durationText
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import fitness.ui.R as FitR

/*
 * FORK: goals, the training streak and personal bests (docs/FORK_CHANGES.md, FC-013). The streak is weekly on
 * purpose: rest days are part of the plan, so a day off never breaks it.
 */

@Composable
internal fun AuraGoalsScreen(viewModel: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    LaunchedEffect(Unit) { viewModel.loadWorkouts() }
    val rows by viewModel.workouts.collectAsStateWithLifecycle()
    val recent by viewModel.recentDays.collectAsStateWithLifecycle()
    val wear by viewModel.streaks.collectAsStateWithLifecycle()
    val streak = remember(rows, today, AuraPrefs.weeklySessions) { TrainingLog.streak(rows, today, AuraPrefs.weeklySessions, zone) }
    val quests = rememberQuests(viewModel, streak, rows, recent, today)
    val history by produceState<List<DailyMetric>>(emptyList(), recent) { value = viewModel.repo.daysMerged(viewModel.deviceId) }
    val bests = remember(rows, history) { GoalsLogic.bests(rows, history, zone) }
    var open by remember { mutableStateOf<WorkoutRow?>(null) }

    AuraPage(stringResource(FitR.string.aura_goals_title), onBack) {
        FlameHero(streak)
        AuraCard(Modifier.fillMaxWidth()) {
            Column {
                StreakDots(streak)
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AuraFigure(pluralStringResource(FitR.plurals.aura_weeks, streak.longest, streak.longest), stringResource(FitR.string.aura_longest_streak), Modifier.weight(1f), size = 21f)
                    AuraFigure(pluralStringResource(FitR.plurals.aura_days, wear.current, wear.current), stringResource(FitR.string.aura_wear_streak), Modifier.weight(1f), size = 21f)
                    AuraFigure(pluralStringResource(FitR.plurals.aura_days, wear.longest, wear.longest), stringResource(FitR.string.aura_wear_longest), Modifier.weight(1f), size = 21f)
                }
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(pluralStringResource(FitR.plurals.aura_goal_sessions, streak.goal, streak.goal), style = NoopType.headline, color = Palette.textPrimary)
                        Text(stringResource(FitR.string.aura_goal_rest), style = NoopType.footnote, color = Palette.textTertiary)
                    }
                    AuraRoundButton(Icons.Filled.Remove, stringResource(FitR.string.aura_goal_less)) { AuraPrefs.setWeeklySessions(context, streak.goal - 1) }
                    Spacer(Modifier.width(8.dp))
                    AuraRoundButton(Icons.Filled.Add, stringResource(FitR.string.aura_goal_more)) { AuraPrefs.setWeeklySessions(context, streak.goal + 1) }
                }
            }
        }

        val met = quests.count { it.met }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(FitR.string.aura_this_week_goals), style = AuraType.title(20f), color = Palette.textPrimary, modifier = Modifier.weight(1f))
            Text(stringResource(FitR.string.aura_n_of_m, met, quests.size), style = NoopType.number(16f), color = Palette.textSecondary)
            Spacer(Modifier.width(9.dp))
            Icon(
                Icons.Filled.EmojiEvents, contentDescription = null,
                tint = if (quests.isNotEmpty() && met == quests.size) AuraColors.streak else Palette.textTertiary.copy(alpha = 0.6f),
                modifier = Modifier.size(22.dp),
            )
        }
        quests.forEach { QuestRow(it) }

        if (bests.isNotEmpty()) {
            Text(stringResource(FitR.string.aura_bests), style = AuraType.title(20f), color = Palette.textPrimary, modifier = Modifier.padding(top = 8.dp))
            bests.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { b -> BestCard(b, today, Modifier.weight(1f), onClick = b.row?.let { r -> { open = r } }) }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
    open?.let { row -> WorkoutDetailSheet(vm = viewModel, row = row, onDismiss = { open = null }) }
}

/** This week's goals, counted Monday up to and including today. */
@Composable
internal fun rememberQuests(viewModel: AppViewModel, streak: WeekStreak, rows: List<WorkoutRow>, recent: List<DailyMetric>, today: LocalDate): List<Quest> {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val hydration by HydrationStore.mutationSeq.collectAsState()
    return produceState(emptyList<Quest>(), streak, rows, recent, today, hydration) {
        val monday = TrainingLog.mondayOf(today)
        val days = generateSequence(monday) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.map { it.toString() }.toList()
        val needs = viewModel.repo.metricSeries("my-whoop", "sleep_need_min", days.first(), days.last()).associate { it.day to it.value }
        val average = averageNeedMin(recent)
        val sex = ProfileStore.from(context).sex
        value = GoalsLogic.week(
            streak = streak,
            activeMinutes = TrainingLog.totals(rows, monday, zone).minutes,
            week = recent.filter { it.day in days },
            needMin = { sleepNeedMin(it.day, needs, average) },
            waterMl = HydrationStore.history(viewModel.repo, days.size).toMap(),
            waterGoalMl = { HydrationGoal.dailyGoalMl(sex, it?.strain) },
            journalDays = viewModel.repo.journal(JOURNAL_DEVICE_ID, days.first(), days.last()).map { it.day }.toSet(),
            days = days,
            hasSteps = recent.takeLast(30).any { (it.steps ?: 0) > 0 },
        )
    }.value
}

/** The flame, standing in its own light, with the count under it. */
@Composable
private fun FlameHero(streak: WeekStreak) {
    val lit = streak.current > 0
    val glow = if (lit) AuraColors.streak else Palette.textTertiary
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(210.dp, 176.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxWidth().fillMaxHeight().clearAndSetSemantics {}) {
                val r = size.minDimension * 0.62f
                drawCircle(
                    Brush.radialGradient(listOf(glow.copy(alpha = if (lit) 0.42f else 0.12f), glow.copy(alpha = if (lit) 0.12f else 0.03f), Color.Transparent), center = center, radius = r),
                    r,
                )
                // A pool of light under the flame.
                drawOval(
                    Brush.radialGradient(listOf(glow.copy(alpha = if (lit) 0.35f else 0.08f), Color.Transparent), center = Offset(center.x, size.height * 0.90f), radius = size.width * 0.30f),
                    topLeft = Offset(size.width * 0.2f, size.height * 0.84f),
                    size = androidx.compose.ui.geometry.Size(size.width * 0.6f, size.height * 0.12f),
                )
            }
            AuraIconTile(Icons.Filled.LocalFireDepartment, if (lit) AuraColors.tileBolt else AuraColors.tileNeutral, size = 96.dp, glow = lit)
        }
        Text(
            if (lit) pluralStringResource(FitR.plurals.aura_week_streak, streak.current, streak.current) else stringResource(FitR.string.aura_no_streak),
            style = AuraType.hero(34f), color = Palette.textPrimary, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(streakNote(streak), style = NoopType.body, color = if (streak.keptThisWeek) Palette.statusPositive else Palette.textSecondary, textAlign = TextAlign.Center)
    }
}

private val QuestKind.icon: ImageVector
    get() = when (this) {
        QuestKind.SESSIONS -> Icons.Filled.FitnessCenter
        QuestKind.ACTIVE_MINUTES -> Icons.Filled.Timer
        QuestKind.SLEEP -> Icons.Filled.Bedtime
        QuestKind.STEPS -> Icons.AutoMirrored.Filled.DirectionsWalk
        QuestKind.WATER -> Icons.Filled.WaterDrop
        QuestKind.JOURNAL -> Icons.AutoMirrored.Filled.MenuBook
    }

private val QuestKind.tile: List<Color>
    get() = when (this) {
        QuestKind.SESSIONS -> AuraColors.tileStrength
        QuestKind.ACTIVE_MINUTES -> AuraColors.tileCardio
        QuestKind.SLEEP -> AuraColors.tileSleep
        QuestKind.STEPS -> AuraColors.tileRecovery
        QuestKind.WATER -> AuraColors.tileWater
        QuestKind.JOURNAL -> AuraColors.tileMind
    }

@Composable
private fun QuestRow(quest: Quest) {
    val context = LocalContext.current
    val title = when (quest.kind) {
        QuestKind.SESSIONS -> pluralStringResource(FitR.plurals.aura_quest_sessions, quest.target, quest.target)
        QuestKind.ACTIVE_MINUTES -> stringResource(FitR.string.aura_quest_minutes, quest.target)
        QuestKind.SLEEP -> stringResource(FitR.string.aura_quest_sleep, quest.target)
        QuestKind.STEPS -> stringResource(FitR.string.aura_quest_steps, java.text.NumberFormat.getIntegerInstance().format(GoalsLogic.STEPS), quest.target)
        QuestKind.WATER -> stringResource(FitR.string.aura_quest_water, quest.target)
        QuestKind.JOURNAL -> stringResource(FitR.string.aura_quest_journal, quest.target)
    }
    val state = stringResource(FitR.string.aura_n_of_m, quest.done, quest.target)
    val color = if (quest.met) Palette.statusPositive else quest.kind.tile.last()
    AuraCard(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "$title, $state" }, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AuraIconTile(quest.kind.icon, quest.kind.tile, iconTint = if (quest.kind == QuestKind.SESSIONS) AuraColors.ink else Color.White)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Row {
                    Text(title, style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Text(state, style = NoopType.number(14f), color = if (quest.met) color else Palette.textSecondary)
                }
                Spacer(Modifier.height(9.dp))
                Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Palette.textPrimary.copy(alpha = 0.09f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(quest.fraction).clip(CircleShape).background(color))
                }
            }
        }
    }
}

@Composable
private fun BestCard(best: PersonalBest, today: LocalDate, modifier: Modifier, onClick: (() -> Unit)?) {
    val context = LocalContext.current
    val whole = java.text.NumberFormat.getIntegerInstance()
    val value = when (best.kind) {
        BestKind.LONGEST_SESSION -> durationText((best.value / 60.0).roundToInt().toDouble())
        BestKind.FARTHEST -> UnitFormatter.distanceFromMeters(best.value, UnitPrefs.distanceSystem(context))
        BestKind.HARDEST_SESSION -> effortText(best.value, UnitPrefs.effortScale(context))
        BestKind.BEST_CHARGE -> "${best.value.roundToInt()}%"
        BestKind.LONGEST_SLEEP -> durationText(best.value.roundToInt().toDouble())
        BestKind.HIGHEST_HRV -> "${best.value.roundToInt()} ms"
        BestKind.LOWEST_RHR -> "${best.value.roundToInt()} bpm"
        BestKind.MOST_STEPS -> whole.format(best.value.roundToInt())
    }
    val (icon, tile, label) = when (best.kind) {
        BestKind.LONGEST_SESSION -> Triple(Icons.Filled.Timer, AuraColors.tileCardio, FitR.string.aura_best_longest)
        BestKind.FARTHEST -> Triple(Icons.Filled.Route, AuraColors.tileMeal, FitR.string.aura_best_farthest)
        BestKind.HARDEST_SESSION -> Triple(Icons.Filled.Bolt, AuraColors.tileBolt, FitR.string.aura_best_hardest)
        BestKind.BEST_CHARGE -> Triple(Icons.Filled.Bolt, AuraColors.tileRecovery, FitR.string.aura_best_charge)
        BestKind.LONGEST_SLEEP -> Triple(Icons.Filled.Bedtime, AuraColors.tileSleep, FitR.string.aura_best_sleep)
        BestKind.HIGHEST_HRV -> Triple(Icons.Filled.MonitorHeart, AuraColors.tileMind, FitR.string.aura_best_hrv)
        BestKind.LOWEST_RHR -> Triple(Icons.Filled.Favorite, AuraColors.tileHeart, FitR.string.aura_best_rhr)
        BestKind.MOST_STEPS -> Triple(Icons.AutoMirrored.Filled.DirectionsWalk, AuraColors.tileStrength, FitR.string.aura_best_steps)
    }
    val date = shortDay(best.day) + if (best.day.year != today.year) " ${best.day.year}" else ""
    AuraCard(modifier, padding = 15.dp, onClick = onClick) {
        Column {
            AuraIconTile(icon, tile, size = AuraMetrics.tileIconSmall, iconTint = if (best.kind == BestKind.MOST_STEPS) AuraColors.ink else Color.White)
            Spacer(Modifier.height(12.dp))
            AuraFigure(value, stringResource(label), size = 24f)
            Text(
                listOfNotNull(best.row?.let { WorkoutEditing.displaySport(it.sport) }, date).joinToString(" · "),
                style = NoopType.caption, color = Palette.textTertiary, maxLines = 1,
            )
        }
    }
}
