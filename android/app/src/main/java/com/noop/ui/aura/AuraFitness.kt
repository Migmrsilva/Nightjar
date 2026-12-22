package com.noop.ui.aura

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.analytics.WeeklyMetric
import com.noop.data.WorkoutRow
import com.noop.ui.AppViewModel
import com.noop.ui.ClockPrefs
import com.noop.ui.NoopType
import com.noop.ui.Palette
import com.noop.ui.UnitFormatter
import com.noop.ui.UnitPrefs
import com.noop.ui.WorkoutDetailSheet
import com.noop.ui.WorkoutEditing
import com.noop.ui.buildWeeklyDigest
import com.noop.ui.durationText
import com.noop.ui.meanText
import com.noop.ui.sportIcon
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import fitness.ui.R as FitR

/*
 * FORK: the training week at the top of Train (docs/FORK_CHANGES.md, FC-013): the days, the streak, this week's
 * minutes by kind and last week against the week before. Everything is counted from AppViewModel.workouts, the
 * list the Workouts screen shows.
 */

internal fun SessionKind.tile(): List<Color> = when (this) {
    SessionKind.WEIGHTS -> AuraColors.tileStrength
    SessionKind.CARDIO -> AuraColors.tileCardio
    SessionKind.MIND -> AuraColors.tileMind
}

/** The icon on a kind's tile: dark on the bright lime and blue, white on violet. */
internal fun SessionKind.tileInk(): Color = if (this == SessionKind.MIND) Color.White else AuraColors.ink

/** The one colour a kind has in charts. */
internal fun SessionKind.chart(): Color = when (this) {
    SessionKind.WEIGHTS -> if (Palette.isLight) AuraColors.tileStrength.last() else AuraColors.lime
    SessionKind.CARDIO -> if (Palette.isLight) AuraColors.tileCardio.last() else AuraColors.cardio
    SessionKind.MIND -> AuraColors.tileMind.last()
}

@Composable
internal fun SessionKind.label(): String = stringResource(
    when (this) {
        SessionKind.WEIGHTS -> FitR.string.aura_kind_weights
        SessionKind.CARDIO -> FitR.string.aura_kind_cardio
        SessionKind.MIND -> FitR.string.aura_kind_mind
    },
)

/** Everything Train shows before the routines. */
@Composable
internal fun AuraTrainOverview(
    viewModel: AppViewModel,
    onOpenWorkouts: () -> Unit,
    onOpenGoals: () -> Unit,
    onOpenMap: () -> Unit,
    onOpenReview: () -> Unit,
) {
    LaunchedEffect(Unit) { viewModel.loadWorkouts() }
    val rows by viewModel.workouts.collectAsStateWithLifecycle()
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val monday = TrainingLog.mondayOf(today)
    val week = remember(rows, monday) { TrainingLog.week(rows, monday, zone) }
    val streak = remember(rows, today, AuraPrefs.weeklySessions) { TrainingLog.streak(rows, today, AuraPrefs.weeklySessions, zone) }
    var picked by rememberSaveable { mutableStateOf<Long?>(null) }
    val shown = week.firstOrNull { it.date.toEpochDay() == picked } ?: week.first { it.date == today }
    var open by remember { mutableStateOf<WorkoutRow?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        WeekStrip(week, today, shown.date) { picked = it.toEpochDay() }
        if (shown.trained) {
            shown.sessions.forEach { row -> AuraSessionRow(row, showDate = false) { open = row } }
        } else {
            RestDayCard(shown.date, today)
        }
        StreakCard(streak, onOpenGoals)
        ThisWeekCard(week, today)
        LastWeekCard(viewModel, rows, monday, zone, onOpenReview)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AuraChip(stringResource(FitR.string.aura_all_workouts), selected = false, icon = Icons.Filled.FitnessCenter, onClick = onOpenWorkouts)
            AuraChip(stringResource(FitR.string.aura_map_title), selected = false, icon = Icons.Filled.Map, onClick = onOpenMap)
            AuraChip(stringResource(FitR.string.aura_goals_title), selected = false, icon = Icons.Filled.EmojiEvents, onClick = onOpenGoals)
        }
    }
    open?.let { row -> WorkoutDetailSheet(vm = viewModel, row = row, onDismiss = { open = null }) }
}

/** Monday to Sunday as circles: filled when trained, outlined today, quiet when still ahead. */
@Composable
private fun WeekStrip(week: List<TrainingDay>, today: LocalDate, shown: LocalDate, onPick: (LocalDate) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        week.forEach { day ->
            val future = day.date.isAfter(today)
            val kinds = SessionKind.entries.filter { k -> day.sessions.any { TrainingLog.kind(it.sport) == k } }
            val name = day.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
            val state = if (day.trained) durationText(day.totalMinutes.toDouble()) else stringResource(if (future) FitR.string.aura_day_ahead else FitR.string.aura_day_rest)
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(enabled = !future, role = Role.Button) { onPick(day.date) }
                    .padding(vertical = 4.dp)
                    .semantics(mergeDescendants = true) { contentDescription = "$name, $state" },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    day.date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                    style = NoopType.caption,
                    color = if (day.date == today) Palette.textPrimary else Palette.textTertiary,
                    modifier = Modifier.clearAndSetSemantics {},
                )
                Spacer(Modifier.height(6.dp))
                val fill = when {
                    kinds.isEmpty() -> null
                    kinds.size == 1 -> Brush.verticalGradient(kinds.first().tile())
                    else -> Brush.linearGradient(kinds.map { it.chart() })
                }
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .then(if (fill != null) Modifier.background(fill) else Modifier.background(Palette.textPrimary.copy(alpha = if (future) 0.03f else 0.07f)))
                        .then(if (day.date == today) Modifier.border(1.5.dp, Palette.textPrimary.copy(alpha = 0.75f), CircleShape) else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        day.date.dayOfMonth.toString(),
                        style = NoopType.number(15f),
                        color = when {
                            fill != null -> AuraColors.ink
                            future -> Palette.textTertiary.copy(alpha = 0.6f)
                            else -> Palette.textSecondary
                        },
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                }
                Spacer(Modifier.height(5.dp))
                Box(Modifier.size(4.dp).clip(CircleShape).background(if (day.date == shown) Palette.textPrimary else Color.Transparent))
            }
        }
    }
}

/** A day without a session, drawn as an empty place rather than as a miss. */
@Composable
private fun RestDayCard(date: LocalDate, today: LocalDate) {
    val line = Palette.textPrimary.copy(alpha = 0.16f)
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                drawRoundRect(
                    color = line,
                    cornerRadius = CornerRadius(24.dp.toPx()),
                    style = Stroke(1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))),
                )
            }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AuraIconTile(Icons.Filled.SelfImprovement, AuraColors.tileNeutral, size = AuraMetrics.tileIconSmall)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(
                stringResource(if (date == today) FitR.string.aura_rest_so_far else FitR.string.aura_rest_day),
                style = NoopType.headline, color = Palette.textPrimary,
            )
            Text(
                stringResource(if (date == today) FitR.string.aura_rest_so_far_body else FitR.string.aura_rest_day_body),
                style = NoopType.subhead, color = Palette.textTertiary,
            )
        }
    }
}

/**
 * One session: what, when, how long and what it cost. Opens the same detail sheet as the Workouts list.
 * [onClick] is null when the caller puts the tap on [modifier] itself, as Today does.
 */
@Composable
internal fun AuraSessionRow(row: WorkoutRow, modifier: Modifier = Modifier, showDate: Boolean = true, onClick: (() -> Unit)?) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val kind = TrainingLog.kind(row.sport)
    val name = WorkoutEditing.displaySport(row.sport)
    val time = clockText(row.startTs, ClockPrefs.uses24Hour(context))
    val length = durationText(TrainingLog.minutes(listOf(row)).toDouble())
    val scale = UnitPrefs.effortScale(context)
    val details = listOfNotNull(
        if (showDate) shortDay(TrainingLog.dayOf(row, zone)) else null,
        time,
        row.distanceM?.takeIf { it > 0 }?.let { UnitFormatter.distanceFromMeters(it, UnitPrefs.distanceSystem(context)) },
        row.energyKcal?.takeIf { it > 0 }?.let { stringResource(FitR.string.aura_kcal, it.roundToInt()) },
    ).joinToString(" · ")
    AuraCard(modifier.fillMaxWidth(), padding = 14.dp, onClick = onClick, onClickLabel = stringResource(com.noop.R.string.today_action_show_workout)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AuraIconTile(sportIcon(row.sport), kind.tile(), iconTint = kind.tileInk(), glow = true)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(name, style = NoopType.headline, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(details, style = NoopType.subhead, color = Palette.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(length, style = AuraType.hero(20f, 400), color = Palette.textPrimary, maxLines = 1)
                row.strain?.let {
                    Text(stringResource(FitR.string.aura_effort_value, effortText(it, scale)), style = NoopType.caption, color = Palette.effortColor, maxLines = 1)
                }
            }
            Spacer(Modifier.width(4.dp))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Palette.textTertiary, modifier = Modifier.size(18.dp))
        }
    }
}

/** The run of kept weeks: a flame, the count and a dot per week. */
@Composable
private fun StreakCard(streak: WeekStreak, onClick: () -> Unit) {
    AuraCard(Modifier.fillMaxWidth(), tint = AuraColors.streak, onClick = onClick) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AuraIconTile(Icons.Filled.LocalFireDepartment, AuraColors.tileBolt, glow = streak.current > 0)
                Spacer(Modifier.width(13.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (streak.current > 0) pluralStringResource(FitR.plurals.aura_week_streak, streak.current, streak.current) else stringResource(FitR.string.aura_no_streak),
                        style = NoopType.title2, color = Palette.textPrimary, maxLines = 1,
                    )
                    Text(streakNote(streak), style = NoopType.subhead, color = if (streak.keptThisWeek) Palette.statusPositive else Palette.textSecondary)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Palette.textTertiary, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.height(14.dp))
            StreakDots(streak)
        }
    }
}

@Composable
internal fun streakNote(streak: WeekStreak): String =
    if (streak.keptThisWeek) stringResource(FitR.string.aura_kept_week)
    else pluralStringResource(FitR.plurals.aura_sessions_left, streak.left, streak.left)

/** One bar per week, oldest first; this week is outlined until it is kept. */
@Composable
internal fun StreakDots(streak: WeekStreak, modifier: Modifier = Modifier) {
    val on = AuraColors.streak
    val off = Palette.textPrimary.copy(alpha = 0.10f)
    Canvas(modifier.fillMaxWidth().height(8.dp).clearAndSetSemantics {}) {
        val n = streak.recent.size
        val gap = 5.dp.toPx()
        val w = (size.width - gap * (n - 1)) / n
        streak.recent.forEachIndexed { i, kept ->
            val at = Offset(i * (w + gap), 0f)
            val round = CornerRadius(size.height / 2f)
            drawRoundRect(if (kept) on else off, at, Size(w, size.height), round)
            if (i == n - 1 && !kept) drawRoundRect(on.copy(alpha = 0.7f), at, Size(w, size.height), round, style = Stroke(1.2.dp.toPx()))
        }
    }
}

/** This week's minutes per day, stacked by kind. */
@Composable
private fun ThisWeekCard(week: List<TrainingDay>, today: LocalDate) {
    val all = week.flatMap { it.sessions }
    val kinds = SessionKind.entries.filter { k -> k != SessionKind.MIND || all.any { TrainingLog.kind(it.sport) == k } }
    val top = (week.maxOf { it.totalMinutes }).coerceAtLeast(30)
    AuraCard(Modifier.fillMaxWidth()) {
        Column {
            AuraCardHeader(stringResource(FitR.string.aura_this_week), note = durationText(TrainingLog.minutes(all).toDouble()))
            Spacer(Modifier.height(16.dp))
            // An empty week needs no room for bars.
            val tall = if (all.isEmpty()) 24.dp else 96.dp
            Row(Modifier.fillMaxWidth().height(tall), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
                week.forEach { day ->
                    val colors = kinds.map { it to it.chart() }
                    val empty = Palette.textPrimary.copy(alpha = 0.07f)
                    Canvas(Modifier.weight(1f).height(tall).clearAndSetSemantics {}) {
                        val stub = 5.dp.toPx()
                        val round = CornerRadius(minOf(size.width / 2f, 7.dp.toPx()))
                        if (!day.trained) {
                            drawRoundRect(empty, Offset(0f, size.height - stub), Size(size.width, stub), round)
                            return@Canvas
                        }
                        var bottom = size.height
                        colors.reversed().forEach { (kind, color) ->
                            val m = day.minutes(kind)
                            if (m > 0) {
                                val h = (size.height * m / top).coerceAtLeast(stub)
                                drawRoundRect(color, Offset(0f, bottom - h), Size(size.width, h), round)
                                bottom -= h + 2.dp.toPx()
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                week.forEach { day ->
                    Text(
                        day.date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                        style = NoopType.caption,
                        color = if (day.date == today) Palette.textPrimary else Palette.textTertiary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).clearAndSetSemantics {},
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                kinds.forEach { kind ->
                    val m = TrainingLog.minutes(all.filter { TrainingLog.kind(it.sport) == kind })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(kind.chart()))
                        Spacer(Modifier.width(7.dp))
                        Text(kind.label(), style = NoopType.subhead, color = Palette.textSecondary)
                        Spacer(Modifier.width(6.dp))
                        Text(durationText(m.toDouble()), style = NoopType.number(15f), color = Palette.textPrimary)
                    }
                }
            }
        }
    }
}

/** Last week in four figures, each against the week before. Charge comes from NOOP's own weekly digest. */
@Composable
private fun LastWeekCard(viewModel: AppViewModel, rows: List<WorkoutRow>, monday: LocalDate, zone: ZoneId, onClick: () -> Unit) {
    val context = LocalContext.current
    val days by viewModel.recentDays.collectAsStateWithLifecycle()
    val last = remember(rows, monday) { TrainingLog.totals(rows, monday.minusWeeks(1), zone) }
    val before = remember(rows, monday) { TrainingLog.totals(rows, monday.minusWeeks(2), zone) }
    val digest = remember(days, monday) { buildWeeklyDigest(days, anchorDay = monday.minusDays(1).toString()) }
    val charge = digest.summary(WeeklyMetric.CHARGE)?.takeIf { it.thisWeek.n > 0 }
    if (last.sessions == 0 && charge == null) return
    AuraCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Column {
            AuraCardHeader(
                stringResource(FitR.string.aura_last_week),
                note = "${shortDay(last.monday)} – ${shortDay(last.monday.plusDays(6))}",
                chevron = true,
            )
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ReviewFigure(last.sessions.toString(), stringResource(FitR.string.aura_fig_sessions), last.sessions - before.sessions, Modifier.weight(1f)) { "$it" }
                ReviewFigure(durationText(last.minutes.toDouble()), stringResource(FitR.string.aura_fig_trained), last.minutes - before.minutes, Modifier.weight(1.2f)) { durationText(it.toDouble()) }
                if (charge != null) {
                    val change = if (charge.weekOverWeek.previous.n > 0) charge.thisWeek.mean.roundToInt() - charge.weekOverWeek.previous.mean.roundToInt() else null
                    ReviewFigure(meanText(charge, UnitPrefs.effortScale(context)), stringResource(FitR.string.aura_fig_avg_charge), change, Modifier.weight(1f)) { "$it" }
                }
            }
        }
    }
}

@Composable
private fun ReviewFigure(value: String, label: String, change: Int?, modifier: Modifier, format: (Int) -> String) {
    Column(modifier) {
        AuraFigure(value, label)
        if (change != null) {
            Text(
                when {
                    change > 0 -> stringResource(FitR.string.aura_change_more, format(change))
                    change < 0 -> stringResource(FitR.string.aura_change_less, format(abs(change)))
                    else -> stringResource(FitR.string.aura_change_same)
                },
                style = NoopType.caption,
                color = if (change > 0) Palette.statusPositive else Palette.textTertiary,
                maxLines = 1,
            )
        }
    }
}
