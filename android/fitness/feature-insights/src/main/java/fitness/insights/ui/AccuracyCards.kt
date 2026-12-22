package fitness.insights.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import fitness.insights.R
import fitness.insights.engine.Arm
import fitness.insights.engine.Experiment
import fitness.insights.engine.ExperimentQuestion
import fitness.insights.engine.Experiments
import fitness.insights.engine.Outcome
import fitness.insights.engine.Record
import fitness.insights.engine.Scorekeeping
import fitness.insights.engine.Scores
import fitness.ui.FitnessSpacing
import java.time.LocalDate
import kotlin.random.Random

/** Keeps the one experiment in the insights' own preferences on the phone (D-053). */
class ExperimentStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(): Experiment? = Experiments.decode(prefs.getString(KEY, null))

    fun save(experiment: Experiment?) {
        prefs.edit().apply { if (experiment == null) remove(KEY) else putString(KEY, Experiments.encode(experiment)) }.apply()
    }

    companion object {
        const val PREFS = "fitness_insights"
        const val KEY = "experiment"
    }
}

/**
 * The experiment card (spec, "Experiments"; D-053): pick a question when none runs, mark each day kept or not
 * while one runs, and its result once it ends. [outcomes] is the report's outcome history.
 */
@Composable
internal fun ExperimentCard(today: LocalDate, outcomes: Map<Outcome, Map<LocalDate, Double>>) {
    val context = LocalContext.current
    val store = remember { ExperimentStore(context) }
    var experiment by remember { mutableStateOf(store.load()) }
    fun update(e: Experiment?) {
        store.save(e)
        experiment = e
    }
    val e = experiment
    when {
        e == null -> ExperimentSetup(today) { update(it) }
        e.finished(today) -> ExperimentFinished(e, today, outcomes[e.outcome].orEmpty()) { update(null) }
        else -> ExperimentRunning(e, today, ::update)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExperimentSetup(today: LocalDate, onStart: (Experiment) -> Unit) {
    val context = LocalContext.current
    var question by remember { mutableStateOf(ExperimentQuestion.LAST_MEAL_BY_20) }
    var outcome by remember { mutableStateOf(question.suggested) }
    var weeks by remember { mutableIntStateOf(Experiments.WEEKS.first()) }
    Secondary(stringResource(R.string.insights_experiment_intro))
    Text(stringResource(R.string.insights_experiment_pick_question), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
        ExperimentQuestion.entries.forEach { q ->
            FilterChip(
                selected = q == question,
                onClick = {
                    question = q
                    outcome = q.suggested
                },
                label = { Text(InsightsText.experimentQuestion(context, q)) },
            )
        }
    }
    Text(stringResource(R.string.insights_experiment_pick_outcome), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
        Outcome.entries.forEach { o ->
            FilterChip(selected = o == outcome, onClick = { outcome = o }, label = { Text(InsightsText.outcomeName(context, o).replaceFirstChar { it.uppercase() }) })
        }
    }
    Text(stringResource(R.string.insights_experiment_pick_weeks), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
        Experiments.WEEKS.forEach { w ->
            FilterChip(selected = w == weeks, onClick = { weeks = w }, label = { Text(stringResource(R.string.insights_experiment_weeks, w)) })
        }
    }
    OutlinedButton(onClick = { onStart(Experiments.plan(question, outcome, today.plusDays(1), weeks, Random.Default)) }) {
        Text(stringResource(R.string.insights_experiment_start))
    }
}

@Composable
private fun armText(arm: Arm?): String =
    stringResource(if (arm == Arm.A) R.string.insights_experiment_arm_a else R.string.insights_experiment_arm_b)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExperimentRunning(e: Experiment, today: LocalDate, update: (Experiment?) -> Unit) {
    val context = LocalContext.current
    var ending by remember { mutableStateOf(false) }
    Text(InsightsText.experimentQuestion(context, e.question), style = MaterialTheme.typography.bodyLarge)
    if (today.isBefore(e.start)) {
        Secondary(stringResource(R.string.insights_experiment_starts, armText(e.arms.first())))
    } else {
        Text(stringResource(R.string.insights_experiment_week, e.week(today) ?: 0, e.weeks, armText(e.arm(today))), style = MaterialTheme.typography.bodyMedium)
        listOf(today to R.string.insights_experiment_kept_today, today.minusDays(1) to R.string.insights_experiment_kept_yesterday)
            .filter { (day, _) -> e.arm(day) != null }
            .forEach { (day, label) ->
                Secondary(stringResource(label))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                    FilterChip(selected = e.marks[day] == true, onClick = { update(e.mark(day, true)) }, label = { Text(stringResource(R.string.insights_experiment_kept)) })
                    FilterChip(selected = e.marks[day] == false, onClick = { update(e.mark(day, false)) }, label = { Text(stringResource(R.string.insights_experiment_not_kept)) })
                }
            }
        Secondary(stringResource(R.string.insights_experiment_counts, e.kept(Arm.A), e.kept(Arm.B)))
    }
    OutlinedButton(onClick = { ending = true }) { Text(stringResource(R.string.insights_experiment_end)) }
    if (ending) {
        AlertDialog(
            onDismissRequest = { ending = false },
            text = { Text(stringResource(R.string.insights_experiment_end_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    ending = false
                    // Ending before the start leaves nothing to compare; it simply clears.
                    update(if (today.isAfter(e.start)) e.copy(endedOn = today) else null)
                }) { Text(stringResource(R.string.insights_experiment_end_yes)) }
            },
            dismissButton = { TextButton(onClick = { ending = false }) { Text(stringResource(R.string.insights_experiment_cancel)) } },
        )
    }
}

@Composable
private fun ExperimentFinished(e: Experiment, today: LocalDate, values: Map<LocalDate, Double>, onNew: () -> Unit) {
    val context = LocalContext.current
    val result = remember(e, values) { Experiments.result(e, values) }
    Text(InsightsText.experimentQuestion(context, e.question), style = MaterialTheme.typography.bodyLarge)
    if (result.enough) {
        Text(InsightsText.experimentResult(context, result), style = MaterialTheme.typography.bodyMedium)
        Secondary(stringResource(R.string.insights_experiment_result_days, result.aDays, result.bDays))
        if (result.low!! < 0 && result.high!! > 0) Secondary(stringResource(R.string.insights_experiment_unclear))
    } else {
        Secondary(stringResource(R.string.insights_experiment_not_enough, result.aDays, result.bDays, Experiments.MIN_KEPT_DAYS))
        val lastOutcome = e.lastDay.plusDays(Experiments.lag(e.outcome))
        if (values[lastOutcome] == null && !lastOutcome.isBefore(today)) Secondary(stringResource(R.string.insights_experiment_waiting))
    }
    OutlinedButton(onClick = onNew) { Text(stringResource(R.string.insights_experiment_new)) }
    Secondary(stringResource(R.string.insights_experiment_note))
}

/**
 * Each flag kind's record over the last year and each next-day effect's on the held-out days (spec,
 * "Scorekeeping"; D-053).
 */
@Composable
internal fun TrackRecordCard(scores: Scores) {
    val context = LocalContext.current
    if (scores.flags.isEmpty() && scores.predictions.isEmpty()) {
        Secondary(stringResource(R.string.insights_record_none))
        return
    }
    if (scores.flags.isNotEmpty()) {
        Text(stringResource(R.string.insights_record_flags), style = MaterialTheme.typography.titleSmall)
        scores.flags.forEach { f ->
            RecordRow(InsightsText.flagKindName(context, f.kind), null, f.record)
            if (f.record.unreliable) Secondary(stringResource(R.string.insights_record_unreliable, f.record.flagged))
        }
        Text(stringResource(R.string.insights_record_legend), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (scores.predictions.isNotEmpty()) {
        Text(
            stringResource(R.string.insights_record_predictions, Scorekeeping.HOLDOUT_DAYS),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = FitnessSpacing.space8),
        )
        scores.predictions.forEach { p ->
            RecordRow(InsightsText.causeName(context, p.effect.cause), InsightsText.effectWhere(context, p.effect), p.record)
            if (!p.stillShown) Secondary(stringResource(R.string.insights_record_no_longer))
        }
    }
    Text(
        stringResource(R.string.insights_record_note), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = FitnessSpacing.space8),
    )
}

/** "3 of 8" and its bar, with the mark at how often it happens on any day. */
@Composable
private fun RecordRow(name: String, where: String?, record: Record) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Row(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.bodyMedium)
                if (where != null) Text(where, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(stringResource(R.string.insights_record_right, record.followed, record.flagged), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val better = record.rate != null && record.baseRate != null && record.rate!! > record.baseRate
        MeterBar((record.rate ?: 0.0).toFloat(), if (better) insightsColors().good else MaterialTheme.colorScheme.onSurfaceVariant, mark = record.baseRate?.toFloat())
    }
}
