package fitness.insights.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fitness.daylog.HeartRateHistory
import fitness.daylog.RecoverySource
import fitness.daylog.RecoveryZone
import fitness.daylog.SelfReportSource
import fitness.food.ui.FoodGraph
import fitness.gym.library.Exercise
import fitness.gym.library.Muscle
import fitness.gym.ui.GymGraph
import fitness.gym.ui.labelRes
import fitness.insights.R
import fitness.insights.engine.Baseline
import fitness.insights.engine.Confidence
import fitness.insights.engine.Effect
import fitness.insights.engine.EffectsReport
import fitness.insights.engine.Flag
import fitness.insights.engine.FlagKind
import fitness.insights.engine.FlagRecord
import fitness.insights.engine.InsightsLoader
import fitness.insights.engine.InsightsReport
import fitness.insights.engine.LiftTrend
import fitness.insights.engine.Metric
import fitness.insights.engine.WeekSummary
import fitness.ui.FitnessSpacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

private sealed interface LoadState {
    data object Loading : LoadState
    data object Failed : LoadState
    data class Loaded(val report: InsightsReport) : LoadState
}

/**
 * The insights screen (spec, "Insights"): today's recovery and flags, the body against its own normal, the
 * week's training, strength trends, what the days are linked with, the experiment and the flags' track record. Reads the strap through
 * [source], the journal and mood through [selfReports] and the gym through its repository, via [InsightsLoader],
 * as the daily notification does.
 *
 * Content only: the host wraps it in its own screen scaffold. Colours come from [MaterialTheme], which the
 * host theme maps onto its design tokens.
 */
@Composable
fun InsightsContent(
    source: RecoverySource?,
    selfReports: SelfReportSource? = null,
    heartRate: HeartRateHistory? = null,
    today: LocalDate = LocalDate.now(),
) {
    val context = LocalContext.current
    val repo = remember { GymGraph.repository(context) }
    val food = remember { FoodGraph.repository(context) }
    val names by repo.exercisesById.collectAsState(initial = emptyMap())
    var reads by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf<LoadState>(LoadState.Loading) }

    LaunchedEffect(source, selfReports, heartRate, today, reads) {
        state = LoadState.Loading
        state = try {
            LoadState.Loaded(
                withContext(Dispatchers.Default) {
                    InsightsLoader.load(
                        source, repo::trainingDays, today, food::foodDays, food::proteinTargetG,
                        repo.body::bodyDays, food::holdsWeight, selfReports, heartRate,
                    )
                },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoadState.Failed
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(FitnessSpacing.gap)) {
        when (val s = state) {
            LoadState.Loading -> Secondary(stringResource(R.string.insights_loading))
            LoadState.Failed -> Secondary(stringResource(R.string.insights_failed))
            is LoadState.Loaded -> Report(s.report, names)
        }
        OutlinedButton(onClick = { reads++ }) { Text(stringResource(R.string.insights_refresh)) }
    }
}

/** What there is to see first, drawn; what is still empty in one card; the tools and the method folded away. */
@Composable
private fun Report(report: InsightsReport, names: Map<String, Exercise>) {
    val context = LocalContext.current
    TodayHero(report)
    report.flags.forEach { FlagCard(it, report, report.scores.flag(it.kind)) }

    val body = report.baselines.filter { !it.metric.isFood && it.metric != Metric.RECOVERY && it.hasAny }
    SectionTitle(stringResource(R.string.insights_body_title))
    if (body.isEmpty()) InsightCard { Secondary(stringResource(R.string.insights_body_empty)) } else MetricTiles(body, report, FIRST_TILES, stringResource(R.string.insights_tile_legend))

    val food = report.baselines.filter { it.metric.isFood && it.hasAny }
    if (food.isNotEmpty()) {
        SectionTitle(stringResource(R.string.insights_food_title))
        MetricTiles(food, report, food.size, stringResource(R.string.insights_tile_legend_food))
    }
    if (report.week.workouts > 0) {
        SectionTitle(stringResource(R.string.insights_week_title))
        WeekCard(report.week)
    }
    if (report.lifts.isNotEmpty()) {
        SectionTitle(stringResource(R.string.insights_strength_title))
        StrengthCard(report.lifts, names)
    }
    SectionTitle(stringResource(R.string.insights_effects_title))
    EffectsCard(report.effects)
    LearningCard(report.effects)

    val waiting = listOfNotNull(
        R.string.insights_waiting_training.takeIf { report.week.workouts == 0 },
        R.string.insights_waiting_food.takeIf { food.isEmpty() },
        R.string.insights_waiting_strength.takeIf { report.lifts.isEmpty() },
    )
    if (waiting.isNotEmpty()) {
        InsightCard {
            Text(stringResource(R.string.insights_waiting_title), style = MaterialTheme.typography.titleSmall)
            waiting.forEach { Secondary(stringResource(it)) }
        }
    }

    val running = remember { ExperimentStore(context).load() != null }
    FoldCard(
        stringResource(R.string.insights_experiment_title),
        stringResource(if (running) R.string.insights_experiment_running else R.string.insights_experiment_summary),
        key = "experiment", openAtFirst = running,
    ) { ExperimentCard(report.today, report.outcomes) }
    FoldCard(stringResource(R.string.insights_record_title), stringResource(R.string.insights_record_summary), key = "record") { TrackRecordCard(report.scores) }
    FoldCard(stringResource(R.string.insights_review_title), stringResource(R.string.insights_review_summary), key = "review") { WeekReview(report, names) }
    FoldCard(stringResource(R.string.insights_about_title), null, key = "about") {
        Secondary(stringResource(R.string.insights_intro))
        Secondary(stringResource(R.string.insights_body_note))
        if (food.isNotEmpty()) Secondary(stringResource(R.string.insights_food_note))
        if (report.lifts.isNotEmpty()) Secondary(stringResource(R.string.insights_strength_note))
        Secondary(stringResource(R.string.insights_effects_note))
    }
}

/** Tiles shown before "Show more": the four that say most about a morning. */
private const val FIRST_TILES = 4
private val TILE_ORDER = listOf(Metric.HRV, Metric.RESTING_HR, Metric.SLEEP_HOURS, Metric.RESP_RATE)

private val Baseline.hasAny: Boolean get() = today != null || avg7 != null || normal30 != null

/** The host's colour for a recovery score, or its zone's. */
@Composable
private fun recoveryColor(score: Double?): Color {
    val colors = insightsColors()
    if (score != null) colors.recovery?.let { return it(score) }
    return when (RecoveryZone.of(score)) {
        RecoveryZone.RED -> colors.bad
        RecoveryZone.YELLOW -> colors.caution
        RecoveryZone.GREEN -> colors.good
        null -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

@Composable
private fun TodayHero(report: InsightsReport) {
    val context = LocalContext.current
    val b = report.baseline(Metric.RECOVERY)
    val score = b.today
    InsightCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space16)) {
            ScoreRing(score, score?.let { InsightsText.metric(context, Metric.RECOVERY, it) } ?: stringResource(R.string.insights_dash), recoveryColor(score), 104.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space4)) {
                Text(stringResource(R.string.insights_m_recovery), style = MaterialTheme.typography.titleMedium)
                if (score == null) {
                    Secondary(stringResource(R.string.insights_today_no_data))
                } else {
                    val normal = b.normal30?.let { InsightsText.metric(context, Metric.RECOVERY, it) }.orEmpty()
                    Secondary(
                        when (GaugeLogic.standing(b)) {
                            Standing.USUAL -> stringResource(R.string.insights_hero_usual)
                            Standing.WORSE, Standing.LOWER -> stringResource(R.string.insights_hero_below, normal)
                            Standing.BETTER, Standing.HIGHER -> stringResource(R.string.insights_hero_above, normal)
                            null -> stringResource(R.string.insights_hero_learning)
                        },
                    )
                }
                val n = report.flags.size
                Text(
                    if (n == 0) stringResource(R.string.insights_no_flags) else pluralStringResource(R.plurals.insights_hero_flags, n, n),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (n == 0) MaterialTheme.colorScheme.onSurfaceVariant else insightsColors().caution,
                )
            }
        }
    }
}

/** One figure of a flag, under the words for when it is from. */
private data class FlagFigure(val label: Int, val metric: Metric, val value: Double)

private fun figures(flag: Flag): List<FlagFigure> {
    fun of(metric: Metric, now: Int, then: Int) =
        listOfNotNull(flag.value?.let { FlagFigure(now, metric, it) }, flag.reference?.let { FlagFigure(then, metric, it) })
    return when (flag.kind) {
        FlagKind.RED_STREAK -> emptyList()
        FlagKind.SHORT_SLEEP -> of(Metric.SLEEP_HOURS, R.string.insights_flag_last_night, R.string.insights_flag_night_before)
        FlagKind.RESP_RATE_UP -> of(Metric.RESP_RATE, R.string.insights_flag_last_night, R.string.insights_flag_your_normal)
        FlagKind.RESTING_HR_UP -> of(Metric.RESTING_HR, R.string.insights_flag_last_night, R.string.insights_flag_your_normal)
        FlagKind.HRV_DOWN -> of(Metric.HRV, R.string.insights_flag_this_week, R.string.insights_flag_your_normal)
        FlagKind.PROTEIN_LOW -> of(Metric.PROTEIN, R.string.insights_flag_three_days, R.string.insights_flag_your_target)
        FlagKind.WEIGHT_DRIFT -> of(Metric.WEIGHT, R.string.insights_flag_now, R.string.insights_flag_two_weeks_ago)
    }
}

@Composable
private fun FlagCard(flag: Flag, report: InsightsReport, record: FlagRecord?) {
    val context = LocalContext.current
    val color = insightsColors().caution
    InsightCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
            Text(InsightsText.flagTitle(context, flag), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        }
        val figures = figures(flag)
        if (figures.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space12)) {
                figures.forEachIndexed { i, f ->
                    Column(Modifier.weight(1f)) {
                        BigNumber(InsightsText.metric(context, f.metric, f.value), 26f, if (i == 0) color else MaterialTheme.colorScheme.onSurface)
                        Text(stringResource(f.label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        when (flag.kind) {
            // HRV is judged on the week, which moves less than single nights do: its own band, not the usual range (D-050).
            FlagKind.HRV_DOWN -> report.baseline(Metric.HRV).let { b ->
                if (flag.limit != null && flag.reference != null) RangeGauge(b.copy(low = flag.limit, high = flag.reference * flag.reference / flag.limit), dot = flag.value, ring = null, color = color)
            }
            FlagKind.RESP_RATE_UP, FlagKind.RESTING_HR_UP -> RangeGauge(report.baseline(figures.first().metric), dot = flag.value, ring = null, color = color)
            FlagKind.PROTEIN_LOW -> if (flag.value != null && flag.reference != null && flag.reference > 0) MeterBar((flag.value / flag.reference).toFloat(), color)
            FlagKind.RED_STREAK -> RecoveryWeek(report)
            FlagKind.SHORT_SLEEP, FlagKind.WEIGHT_DRIFT -> Unit
        }
        Secondary(InsightsText.flagAdvice(context, flag))
        record?.record?.takeIf { it.flagged > 0 }?.let { r ->
            var open by rememberSaveable(flag.kind.name) { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }.padding(vertical = FitnessSpacing.space4), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.insights_flag_more), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Chevron(open)
            }
            if (open) {
                Secondary(InsightsText.record(context, r, sentence = R.string.insights_record_flag_line))
                if (r.unreliable) Secondary(stringResource(R.string.insights_record_unreliable, r.flagged))
            }
        }
    }
}

/** The last seven recoveries as columns, each in its score's colour: the run a streak flag is about. */
@Composable
private fun RecoveryWeek(report: InsightsReport) {
    val byDate = report.days.associateBy { it.date }
    Row(Modifier.fillMaxWidth().height(52.dp), horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8), verticalAlignment = Alignment.Bottom) {
        (6L downTo 0L).forEach { back ->
            val r = byDate[report.today.minusDays(back)]?.strap?.recovery
            val share = ((r ?: 0.0) / 100.0).coerceIn(0.08, 1.0).toFloat()
            val color = if (r == null) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f) else recoveryColor(r)
            Box(Modifier.weight(1f).fillMaxHeight(share).clip(RoundedCornerShape(6.dp)).background(color))
        }
    }
}

/** Each metric with any data as a tile, two to a row; those past [first] wait behind a tap. */
@Composable
private fun MetricTiles(baselines: List<Baseline>, report: InsightsReport, first: Int, legend: String) {
    val sorted = baselines.sortedBy { b -> TILE_ORDER.indexOf(b.metric).let { if (it < 0) TILE_ORDER.size else it } }
    var all by rememberSaveable(legend) { mutableStateOf(false) }
    val shown = if (all) sorted else sorted.take(first)
    shown.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.gap)) {
            pair.forEach { Tile(it, report, Modifier.weight(1f).fillMaxHeight()) }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    Text(legend, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (sorted.size > first) {
        TextButton(onClick = { all = !all }) {
            Text(if (all) stringResource(R.string.insights_show_less) else stringResource(R.string.insights_show_more, sorted.size - first))
        }
    }
}

@Composable
private fun Tile(b: Baseline, report: InsightsReport, modifier: Modifier) {
    val context = LocalContext.current
    val dash = stringResource(R.string.insights_dash)
    fun v(value: Double?) = value?.let { InsightsText.metric(context, b.metric, it) } ?: dash
    val target = report.proteinTargetG?.takeIf { b.metric == Metric.PROTEIN }?.toDouble()
    val caption = when {
        target != null -> stringResource(R.string.insights_tile_caption_target, v(b.avg7), v(target))
        b.normalReady -> stringResource(R.string.insights_tile_caption, v(b.avg7), v(b.normal30))
        else -> stringResource(R.string.insights_tile_caption_week, v(b.avg7))
    }
    // Strain and steps are still counting today, so the tile says so instead of calling a morning's figure low (D-056).
    val counting = b.metric.growsThroughDay && b.today != null
    MetricTile(
        InsightsText.metricLabel(context, b.metric).let { if (counting) stringResource(R.string.insights_tile_so_far, it) else it },
        v(b.today), caption, b, modifier, judge = !counting,
    )
}

/** The week's training as figures, then each muscle's hard sets against the range most linked with growth. */
@Composable
private fun WeekCard(week: WeekSummary) {
    val context = LocalContext.current
    val locale = context.resources.configuration.locales[0]
    fun n(value: Double, decimals: Int = 0) = InsightsFormat.number(value, decimals, locale)
    InsightCard {
        val figures = buildList {
            add(R.string.insights_week_workouts to week.workouts.toString())
            if (week.workingSets > 0) add(R.string.insights_figure_sets to week.workingSets.toString())
            if (week.volumeKg > 0) add(R.string.insights_figure_volume to context.getString(R.string.insights_v_kg, n(week.volumeKg)))
            if (week.intervalHardMinutes > 0) add(R.string.insights_figure_intervals to n(week.intervalHardMinutes))
            week.averageRir?.let { add(R.string.insights_figure_rir to n(it, 1)) }
            if (week.ratedSessions > 0) add(R.string.insights_figure_load to n(week.sessionLoad))
            week.trimp?.let { add(R.string.insights_figure_trimp to n(it)) }
            week.loadRatio?.let { add(R.string.insights_figure_ratio to context.getString(R.string.insights_week_ratio_value, n(it, 1))) }
        }
        figures.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                row.forEach { (label, value) ->
                    Column(Modifier.weight(1f)) {
                        BigNumber(value, 22f)
                        Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (week.hardSetsByMuscle.isNotEmpty()) {
            Text(stringResource(R.string.insights_week_muscles), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = FitnessSpacing.space8))
            Muscle.entries.filter { (week.hardSetsByMuscle[it] ?: 0) > 0 }.sortedByDescending { week.hardSetsByMuscle[it] }.forEach { muscle ->
                val sets = week.hardSetsByMuscle.getValue(muscle)
                val low = sets < WeekSummary.TARGET_SETS.first
                val top = WeekSummary.TARGET_SETS.last.toFloat()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                    Text(stringResource(muscle.labelRes()), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    MeterBar(sets / top, if (low) insightsColors().caution else insightsColors().good, Modifier.weight(1.4f), mark = WeekSummary.TARGET_SETS.first / top)
                    Text(sets.toString(), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End, modifier = Modifier.width(28.dp))
                }
            }
            Text(
                stringResource(R.string.insights_week_muscle_note, WeekSummary.TARGET_SETS.first, WeekSummary.TARGET_SETS.last),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StrengthCard(lifts: List<LiftTrend>, names: Map<String, Exercise>) {
    val locale = LocalContext.current.resources.configuration.locales[0]
    var all by rememberSaveable { mutableStateOf(false) }
    InsightCard {
        (if (all) lifts else lifts.take(FIRST_LIFTS)).forEach { lift ->
            val name = names[lift.exerciseId]?.name ?: lift.exerciseId.replace('_', ' ')
            val color = if (lift.change < 0) insightsColors().caution else insightsColors().good
            Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space12)) {
                Column(Modifier.weight(1.3f)) {
                    Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    lift.slopeKgPerMonth?.let {
                        Text(
                            stringResource(R.string.insights_strength_trend, InsightsFormat.number(it, 1, locale, signed = true)),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Sparkline(lift.history, color, Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    BigNumber(stringResource(R.string.insights_v_kg, InsightsFormat.number(lift.latest, 1, locale)), 18f)
                    Text(InsightsFormat.number(lift.change, 1, locale, signed = true), style = MaterialTheme.typography.bodySmall, color = color)
                }
            }
        }
        if (lifts.size > FIRST_LIFTS) {
            TextButton(onClick = { all = !all }) {
                Text(if (all) stringResource(R.string.insights_show_less) else stringResource(R.string.insights_show_more, lifts.size - FIRST_LIFTS))
            }
        }
    }
}

private const val FIRST_LIFTS = 5
private const val FIRST_CAUSES = 4

/** One title per cause and a bar for each thing it is linked with, the surest cause first. */
@Composable
private fun EffectsCard(effects: EffectsReport) {
    val context = LocalContext.current
    InsightCard {
        if (effects.findings.isEmpty()) {
            Secondary(stringResource(R.string.insights_effects_none))
            return@InsightCard
        }
        var all by rememberSaveable { mutableStateOf(false) }
        val causes = effects.findings.groupBy { it.cause.id }.values.toList()
        (if (all) causes else causes.take(FIRST_CAUSES)).forEachIndexed { i, findings ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            Text(InsightsText.causeName(context, findings.first().cause), style = MaterialTheme.typography.titleSmall)
            findings.forEach { EffectLine(it, ImpactScale.of(effects.findings, it)) }
        }
        if (causes.size > FIRST_CAUSES) {
            TextButton(onClick = { all = !all }) {
                Text(if (all) stringResource(R.string.insights_show_less) else stringResource(R.string.insights_show_more, causes.size - FIRST_CAUSES))
            }
        }
        Text(stringResource(R.string.insights_effects_legend), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EffectLine(effect: Effect, scale: Double) {
    val context = LocalContext.current
    var open by rememberSaveable(effect.cause.id, effect.outcome.name) { mutableStateOf(false) }
    val good = ImpactScale.good(effect)
    val sentence = InsightsText.effect(context, effect)
    val basis = InsightsText.effectBasis(context, effect)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(FitnessSpacing.cornerSm)).clickable(role = Role.Button) { open = !open }
            .padding(vertical = FitnessSpacing.space4).semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space4),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
            Text(InsightsText.effectWhere(context, effect), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            SureDots(when (effect.confidence) { Confidence.HIGH -> 3; Confidence.MEDIUM -> 2; Confidence.LOW, null -> 1 })
            Text(InsightsText.effectAmount(context, effect), style = MaterialTheme.typography.titleSmall, color = if (good) insightsColors().good else insightsColors().bad)
        }
        ImpactBar(EffectWords.size(effect), scale, good)
        if (!effect.cause.kind.binary) {
            Text(InsightsText.effectSubject(context, effect), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (open) {
            Secondary(sentence)
            Secondary(basis)
            if (effect.mostlyEstimates) Secondary(stringResource(R.string.insights_effect_estimates))
        }
    }
}

/** Habits without an answer yet: how far along each one is, folded away. */
@Composable
private fun LearningCard(effects: EffectsReport) {
    val context = LocalContext.current
    val n = effects.collecting.size + effects.unclear.size
    if (n == 0) return
    val (oneSided, collecting) = effects.collecting.partition { it.oneSided }
    FoldCard(stringResource(R.string.insights_learning_title), pluralStringResource(R.plurals.insights_learning_summary, n, n), key = "learning") {
        val (started, unanswered) = collecting.partition { it.have > 0 }
        started.sortedByDescending { it.have.toDouble() / it.need }.forEach { p ->
            Column(Modifier.semantics(mergeDescendants = true) {}) {
                Row(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                    Text(InsightsText.causeName(context, p.cause), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(stringResource(R.string.insights_learning_progress, p.have, p.need), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                MeterBar(p.have.toFloat() / p.need, MaterialTheme.colorScheme.primary, height = 5.dp)
            }
        }
        if (unanswered.isNotEmpty()) NameList(stringResource(R.string.insights_learning_empty), unanswered.map { InsightsText.causeName(context, it.cause) })
        if (oneSided.isNotEmpty()) NameList(stringResource(R.string.insights_learning_same), oneSided.map { InsightsText.causeName(context, it.cause) })
        if (effects.unclear.isNotEmpty()) NameList(stringResource(R.string.insights_learning_unclear), effects.unclear.map { InsightsText.causeName(context, it) })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NameList(title: String, names: List<String>) {
    Text(title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = FitnessSpacing.space8))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        names.forEach {
            Text(
                it, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.clip(RoundedCornerShape(FitnessSpacing.cornerSm)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
internal fun InsightCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(FitnessSpacing.cardRadius),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.padding(FitnessSpacing.cardPadding), verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space8), content = content)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(top = FitnessSpacing.space8),
    )
}

@Composable
internal fun Secondary(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}
