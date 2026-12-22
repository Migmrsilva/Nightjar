package fitness.insights.debug

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fitness.daylog.DailyMetrics
import fitness.daylog.RecoverySource
import fitness.daylog.SelfReportSource
import fitness.daylog.RecoveryZone
import fitness.daylog.TestRecovery
import fitness.daylog.TestRecoverySource
import fitness.food.ui.FoodGraph
import fitness.gym.ui.GymGraph
import fitness.insights.engine.Flag
import fitness.insights.engine.FlagKind
import fitness.insights.engine.Flags
import fitness.insights.engine.InsightsLoader
import fitness.insights.ui.InsightsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import fitness.insights.R
import java.time.LocalDate

private sealed interface DebugState {
    data object Loading : DebugState
    data class Loaded(val today: DailyMetrics?, val yesterday: DailyMetrics?) : DebugState
}

/**
 * Phase 0 proof that [RecoverySource] works end to end: today's and yesterday's strap metrics exactly
 * as the fitness modules will see them. With [testRecovery], also the switch that pretends today's recovery
 * was red, yellow or green, today only (docs/DECISIONS.md, D-038), and the one that fills the Body screen with
 * sample data (D-042).
 *
 * Content only. The host app wraps it in its own screen scaffold, and colours come from
 * [MaterialTheme], which the host theme maps onto its design tokens.
 */
@Composable
fun StrapDebugContent(
    source: RecoverySource,
    today: LocalDate = LocalDate.now(),
    testRecovery: TestRecoverySource? = null,
    selfReports: SelfReportSource? = null,
) {
    var reads by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf<DebugState>(DebugState.Loading) }

    LaunchedEffect(source, today, reads) {
        state = DebugState.Loading
        state = DebugState.Loaded(
            today = source.dailyMetrics(today),
            yesterday = source.dailyMetrics(today.minusDays(1)),
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text(
            text = stringResource(R.string.fitness_debug_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        when (val s = state) {
            DebugState.Loading -> Text(
                text = stringResource(R.string.fitness_debug_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            is DebugState.Loaded -> {
                DayBlock(stringResource(R.string.fitness_debug_today), today, s.today)
                DayBlock(stringResource(R.string.fitness_debug_yesterday), today.minusDays(1), s.yesterday)
            }
        }
        OutlinedButton(onClick = { reads++ }) {
            Text(stringResource(R.string.fitness_debug_refresh))
        }
        if (testRecovery != null) {
            TestRecoverySwitch(testRecovery, onChanged = { reads++ })
        }
        SampleBodySwitch()
        FlagRulesBlock(source, selfReports, today, reads)
    }
}

/** Where the old and new body-sign rules disagree over the last 14 days (spec: run side by side; D-050). */
@Composable
private fun FlagRulesBlock(source: RecoverySource, selfReports: SelfReportSource?, today: LocalDate, reads: Int) {
    val context = LocalContext.current
    val gym = remember { GymGraph.repository(context) }
    val food = remember { FoodGraph.repository(context) }
    var differences by remember { mutableStateOf<List<Flags.Difference>?>(null) }
    LaunchedEffect(source, selfReports, today, reads) {
        differences = null
        differences = runCatching {
            withContext(Dispatchers.Default) {
                InsightsLoader.load(
                    source, gym::trainingDays, today, food::foodDays, food::proteinTargetG, gym.body::bodyDays,
                    food::holdsWeight, selfReports,
                ).flagDifferences
            }
        }.getOrElse { if (it is CancellationException) throw it else emptyList() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.fitness_debug_flags_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Text(
            text = stringResource(R.string.fitness_debug_flags_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val shown = differences
        val none = stringResource(R.string.fitness_debug_flags_none)
        fun names(kinds: Set<FlagKind>) =
            kinds.sorted().joinToString(", ") { InsightsText.flagTitle(context, Flag(it)) }.ifEmpty { none }
        when {
            shown == null -> Text(
                text = stringResource(R.string.fitness_debug_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            shown.isEmpty() -> Text(
                text = stringResource(R.string.fitness_debug_flags_same),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> shown.forEach { d ->
                Text(
                    text = stringResource(R.string.fitness_debug_flags_line, d.date.toString(), names(d.legacy), names(d.current)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/** Shows made-up data on the Body screen, to see its trends before weeks of entries exist (D-042). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SampleBodySwitch() {
    val on by GymGraph.sampleBody.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.fitness_debug_sample_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Text(
            text = stringResource(R.string.fitness_debug_sample_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !on,
                onClick = { GymGraph.sampleBody.value = false },
                label = { Text(stringResource(R.string.fitness_debug_test_off)) },
            )
            FilterChip(
                selected = on,
                onClick = { GymGraph.sampleBody.value = true },
                label = { Text(stringResource(R.string.fitness_debug_sample_on)) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TestRecoverySwitch(testRecovery: TestRecoverySource, onChanged: () -> Unit) {
    var active by remember { mutableStateOf(testRecovery.active()?.recovery) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.fitness_debug_test_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Text(
            text = stringResource(R.string.fitness_debug_test_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            fun choose(value: Double?) {
                testRecovery.set(value)
                active = testRecovery.active()?.recovery
                onChanged()
            }
            FilterChip(
                selected = active == null,
                onClick = { choose(null) },
                label = { Text(stringResource(R.string.fitness_debug_test_off)) },
            )
            for (value in TestRecovery.CHOICES) {
                val label = when (RecoveryZone.of(value)) {
                    RecoveryZone.RED -> R.string.fitness_debug_test_red
                    RecoveryZone.YELLOW -> R.string.fitness_debug_test_yellow
                    else -> R.string.fitness_debug_test_green
                }
                FilterChip(
                    selected = active == value,
                    onClick = { choose(value) },
                    label = { Text(stringResource(label, value.roundToInt())) },
                )
            }
        }
        active?.let {
            Text(
                text = stringResource(R.string.fitness_debug_test_on, it.roundToInt()),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun DayBlock(title: String, date: LocalDate, metrics: DailyMetrics?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "$title · $date",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        if (metrics == null) {
            Text(
                text = stringResource(R.string.fitness_debug_no_data),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        MetricRow(stringResource(R.string.fitness_debug_recovery), StrapDebugFormat.recovery(metrics.recovery))
        MetricRow(stringResource(R.string.fitness_debug_hrv), StrapDebugFormat.hrv(metrics.hrvRmssdMs))
        MetricRow(stringResource(R.string.fitness_debug_resting_hr), StrapDebugFormat.restingHr(metrics.restingHr))
        MetricRow(stringResource(R.string.fitness_debug_sleep), StrapDebugFormat.sleep(metrics.sleepDurationMin))
        MetricRow(
            stringResource(R.string.fitness_debug_sleep_efficiency),
            StrapDebugFormat.efficiency(metrics.sleepEfficiencyPct),
        )
        MetricRow(stringResource(R.string.fitness_debug_strain), StrapDebugFormat.strain(metrics.strain))
    }
}

@Composable
private fun MetricRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}
