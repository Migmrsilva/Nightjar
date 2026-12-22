package com.noop.ui.aura

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.analytics.WorkoutSport
import com.noop.data.WorkoutRow
import com.noop.ui.AppViewModel
import com.noop.ui.ClockPrefs
import com.noop.ui.NoopType
import com.noop.ui.Palette
import com.noop.ui.UnitFormatter
import com.noop.ui.UnitPrefs
import com.noop.ui.WorkoutEditing
import com.noop.ui.durationText
import com.noop.ui.sportIcon
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt
import fitness.ui.R as FitR

/*
 * FORK: the top of a workout's page (docs/FORK_CHANGES.md, FC-013): the sport in its own light, the figures, the
 * session against the last five of its kind, and the route. The charts below it are upstream's.
 */

/**
 * A session's figures as label and text, the ones it has and no others. [steps] comes from the strap's counter.
 * The page leaves [effort] out because upstream's Effort card under it says the same.
 */
@Composable
internal fun sessionFigures(row: WorkoutRow, steps: Int?, effort: Boolean): List<Pair<String, String>> {
    val context = LocalContext.current
    val system = UnitPrefs.distanceSystem(context)
    val whole = NumberFormat.getIntegerInstance()
    val km = row.distanceM?.takeIf { it > 0 }?.let { it / 1000.0 }
    val hours = TrainingLog.seconds(row) / 3600.0
    return listOfNotNull(
        TrainingLog.lengthText(row)?.let { stringResource(FitR.string.aura_f_duration) to it },
        km?.let { stringResource(FitR.string.aura_f_distance) to UnitFormatter.distanceFromMeters(it * 1000.0, system) },
        // On foot a pace, on wheels or water a speed.
        if (km != null && hours > 0) {
            if (WorkoutSport.isOnFoot(row.sport)) {
                stringResource(FitR.string.aura_f_pace) to UnitFormatter.paceFromSecPerKm(SessionCompare.value(row, SessionMeasure.PACE), system)
            } else {
                UnitFormatter.speedFromKilometersPerHour(km / hours, system)?.let { stringResource(FitR.string.aura_f_speed) to it }
            }
        } else {
            null
        },
        row.strain?.takeIf { effort }?.let { stringResource(FitR.string.aura_f_effort) to effortText(it, UnitPrefs.effortScale(context)) },
        row.avgHr?.let { stringResource(FitR.string.aura_f_avg_hr) to "$it bpm" },
        row.maxHr?.let { stringResource(FitR.string.aura_f_max_hr) to "$it bpm" },
        row.energyKcal?.takeIf { it > 0 }?.let { stringResource(FitR.string.aura_f_energy) to "${whole.format(it.roundToInt())} kcal" },
        steps?.takeIf { it > 0 }?.let { stringResource(FitR.string.aura_f_steps) to whole.format(it) },
    )
}

/** "Sun 20 Dec · 6:00 PM – 6:45 PM", with the year when it is not this one. */
@Composable
internal fun sessionWhen(row: WorkoutRow): String {
    val is24h = ClockPrefs.uses24Hour(LocalContext.current)
    val day = TrainingLog.dayOf(row, ZoneId.systemDefault())
    val date = shortDay(day) + if (day.year != LocalDate.now().year) " ${day.year}" else ""
    val time = clockText(row.startTs, is24h) + if (row.endTs > row.startTs) " – ${clockText(row.endTs, is24h)}" else ""
    return "$date · $time"
}

@Composable
internal fun AuraWorkoutTop(viewModel: AppViewModel, row: WorkoutRow, steps: Int?, badge: @Composable () -> Unit) {
    val kind = TrainingLog.kind(row.sport)
    val rows by viewModel.workouts.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.loadWorkouts() }
    val against = remember(row, rows) { SessionCompare.against(row, SessionCompare.previous(row, rows)) }
    val route = remember(row) { RouteMap.routes(listOf(row)) }
    val figures = sessionFigures(row, steps, effort = false)
    val shared = sessionFigures(row, steps, effort = true)
    var sharing by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(190.dp, 132.dp), contentAlignment = Alignment.Center) {
                val light = kind.chart()
                Canvas(Modifier.size(190.dp, 132.dp).clearAndSetSemantics {}) {
                    val r = size.height * 0.66f
                    drawCircle(Brush.radialGradient(listOf(light.copy(alpha = 0.34f), light.copy(alpha = 0.10f), Color.Transparent), center = center, radius = r), r)
                }
                AuraIconTile(sportIcon(row.sport), kind.tile(), size = 78.dp, glow = true, iconTint = kind.tileInk())
            }
            Text(WorkoutEditing.displaySport(row.sport), style = AuraType.title(27f), color = Palette.textPrimary, textAlign = TextAlign.Center)
            Spacer(Modifier.height(3.dp))
            Text(sessionWhen(row), style = NoopType.subhead, color = Palette.textSecondary, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            badge()
        }
        AuraRoundButton(Icons.Filled.IosShare, stringResource(FitR.string.aura_share), Modifier.align(Alignment.TopEnd), size = 42.dp) { sharing = true }
    }
    AuraCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            figures.chunked(3).forEach { line ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    line.forEach { (label, value) -> AuraFigure(value, label, Modifier.weight(1f), size = 23f) }
                    repeat(3 - line.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    if (against.isNotEmpty()) AgainstCard(against)
    if (route.isNotEmpty()) RoutesCanvas(route, Modifier.height(260.dp))
    if (sharing) AuraShareSheet(sessionShare(row, shared, route.firstOrNull())) { sharing = false }
}

@Composable
private fun measureText(m: SessionMeasure, value: Double): String {
    val context = LocalContext.current
    val system = UnitPrefs.distanceSystem(context)
    return when (m) {
        SessionMeasure.DURATION -> durationText((value / 60.0).roundToInt().toDouble())
        SessionMeasure.DISTANCE -> UnitFormatter.distanceFromMeters(value, system)
        SessionMeasure.PACE -> UnitFormatter.paceFromSecPerKm(value, system)
        SessionMeasure.AVG_HR -> "${value.roundToInt()} bpm"
        SessionMeasure.EFFORT -> effortText(value, UnitPrefs.effortScale(context))
        SessionMeasure.ENERGY -> "${NumberFormat.getIntegerInstance().format(value.roundToInt())} kcal"
    }
}

/** Each figure with the average it is held against. No colour says better or worse: that depends on the plan. */
@Composable
private fun AgainstCard(against: List<SessionAgainst>) {
    val most = against.maxOf { it.count }
    AuraCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
            AuraCardHeader(pluralStringResource(FitR.plurals.aura_against, most, most))
            against.forEach { a ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(
                                when (a.measure) {
                                    SessionMeasure.DURATION -> FitR.string.aura_f_duration
                                    SessionMeasure.DISTANCE -> FitR.string.aura_f_distance
                                    SessionMeasure.PACE -> FitR.string.aura_f_pace
                                    SessionMeasure.AVG_HR -> FitR.string.aura_f_avg_hr
                                    SessionMeasure.EFFORT -> FitR.string.aura_f_effort
                                    SessionMeasure.ENERGY -> FitR.string.aura_f_energy
                                },
                            ),
                            style = NoopType.headline, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(stringResource(FitR.string.aura_usually, measureText(a.measure, a.average)), style = NoopType.subhead, color = Palette.textTertiary, maxLines = 1)
                    }
                    Text(measureText(a.measure, a.value), style = NoopType.number(17f), color = Palette.textPrimary)
                    Spacer(Modifier.width(10.dp))
                    val p = a.percent.roundToInt()
                    val tag = when {
                        p == 0 -> stringResource(FitR.string.aura_same)
                        // Time per kilometre or mile, not a percent: half the time is twice the speed, so a percent reads two ways.
                        a.measure == SessionMeasure.PACE -> stringResource(
                            if (p < 0) FitR.string.aura_faster else FitR.string.aura_slower,
                            measureText(a.measure, abs(a.value.roundToInt() - a.average.roundToInt()).toDouble()).substringBefore(' '),
                        )
                        else -> stringResource(if (p > 0) FitR.string.aura_plus_percent else FitR.string.aura_minus_percent, abs(p))
                    }
                    AuraTag(tag, if (p == 0) Palette.textTertiary else Palette.accent)
                }
            }
        }
    }
}
