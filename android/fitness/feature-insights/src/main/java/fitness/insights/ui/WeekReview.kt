package fitness.insights.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fitness.ai.AiGraph
import fitness.ai.AiProviderKind
import fitness.ai.AiResult
import fitness.ai.AiTask
import fitness.ai.Pastes
import fitness.ai.then
import fitness.ai.ui.copyForClaude
import fitness.ai.ui.failureText
import fitness.ai.ui.labelRes
import fitness.gym.library.Exercise
import fitness.insights.R
import fitness.insights.engine.InsightsReport
import fitness.ui.FitnessSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The weekly review (spec, AI layer: weekly summary; D-046): the AI the user chose for it reads [WeekDigest]
 * and answers with a few points and one suggestion, shown as a suggestion only. "Copy for Claude" puts the same
 * prompt and week on the clipboard instead, with no network. Nothing is sent until the user taps.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WeekReview(report: InsightsReport, names: Map<String, Exercise>) {
    val context = LocalContext.current
    val settings = remember { AiGraph.settings(context) }
    val choices by settings.choices.collectAsState()
    val kind = choices.provider(AiTask.WEEK_SUMMARY)
    val week = remember(report, names) { WeekDigest.of(report, names.mapValues { it.value.name }) }
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf(false) }
    var answer by remember(report) { mutableStateOf<AiResult<String>?>(null) }
    var copied by remember(report) { mutableStateOf(false) }

    Secondary(stringResource(R.string.insights_review_intro))
    if (kind == null) {
        Secondary(stringResource(R.string.insights_review_no_ai))
    } else {
        val where = when (kind) {
            AiProviderKind.ON_DEVICE -> R.string.insights_review_stays_on_phone
            AiProviderKind.LOCAL_SERVER -> R.string.insights_review_goes_to_server
            AiProviderKind.CLAUDE -> R.string.insights_review_goes_to_anthropic
        }
        Secondary(stringResource(R.string.insights_review_uses, stringResource(kind.labelRes()), stringResource(where)))
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
        if (kind != null) {
            Button(
                enabled = !reading,
                onClick = {
                    reading = true
                    answer = null
                    scope.launch {
                        try {
                            answer = withContext(Dispatchers.IO) {
                                AiGraph.provider(context, AiTask.WEEK_SUMMARY).then { it.summarizeWeek(week) }
                            }
                        } finally {
                            reading = false
                        }
                    }
                },
            ) { Text(stringResource(R.string.insights_review_run)) }
        }
        OutlinedButton(onClick = {
            copyForClaude(context, context.getString(R.string.insights_review_clip_label), Pastes.weekReview(week))
            copied = true
        }) { Text(stringResource(fitness.ai.R.string.ai_copy)) }
    }
    if (copied) Secondary(stringResource(fitness.ai.R.string.ai_copied))
    if (reading) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(24.dp))
            Spacer(Modifier.width(FitnessSpacing.space12))
            Text(stringResource(R.string.insights_review_reading), style = MaterialTheme.typography.bodyLarge)
        }
        if (kind == AiProviderKind.ON_DEVICE) Secondary(stringResource(R.string.insights_review_reading_on_device))
    }
    when (val a = answer) {
        is AiResult.Ok -> {
            Text(a.value, style = MaterialTheme.typography.bodyLarge)
            Secondary(stringResource(fitness.ai.R.string.ai_suggestion_note))
        }
        is AiResult.Failed -> Secondary(failureText(a))
        null -> Unit
    }
}
