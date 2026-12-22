package fitness.gym.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import fitness.ai.ProgramRequest
import fitness.ai.then
import fitness.ai.ui.copyForClaude
import fitness.ai.ui.failureText
import fitness.ai.ui.labelRes
import fitness.gym.R
import fitness.gym.library.Equipment
import fitness.ui.FitnessCard
import fitness.ui.FitnessSpacing
import fitness.ui.Secondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Program drafts get the user's own equipment plus bodyweight, which every gym has. */
internal fun draftEquipment(owned: Set<Equipment>): List<String> =
    owned.filterNot { it.alwaysAvailable }.sortedBy { it.ordinal }.map { it.key } + "bodyweight"

/**
 * An AI program draft (spec, AI layer: draftProgram; D-046): the days, session length and equipment of the
 * builder above, a goal and notes go to the AI the user chose for program drafts, and the answer is shown as
 * text only. Routines still come from the rules-based builder or from the user. "Copy for Claude" copies the
 * same question instead, with no network. Nothing is sent until the user taps.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProgramDraftCard(daysPerWeek: Int, sessionMinutes: Int, owned: Set<Equipment>) {
    val context = LocalContext.current
    val settings = remember { AiGraph.settings(context) }
    val choices by settings.choices.collectAsState()
    val kind = choices.provider(AiTask.PROGRAM_DRAFT)
    var goal by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf(false) }
    var answer by remember { mutableStateOf<AiResult<String>?>(null) }
    var copied by remember { mutableStateOf(false) }
    val defaultGoal = stringResource(R.string.gym_ai_goal_default)
    val request = ProgramRequest(
        daysPerWeek = daysPerWeek,
        sessionMinutes = sessionMinutes,
        equipment = draftEquipment(owned),
        goal = goal.trim().ifBlank { defaultGoal },
        notes = notes.trim(),
    )

    FitnessCard {
        Text(stringResource(R.string.gym_ai_title), style = MaterialTheme.typography.titleSmall)
        Secondary(stringResource(R.string.gym_ai_intro))
        OutlinedTextField(
            value = goal,
            onValueChange = { goal = it.take(MAX_FIELD) },
            label = { Text(stringResource(R.string.gym_ai_goal)) },
            placeholder = { Text(defaultGoal) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = notes,
            onValueChange = { notes = it.take(MAX_FIELD) },
            label = { Text(stringResource(R.string.gym_ai_notes)) },
            modifier = Modifier.fillMaxWidth(),
        )
        when {
            kind == null -> Secondary(stringResource(R.string.gym_ai_no_ai))
            !kind.supports(AiTask.PROGRAM_DRAFT) -> Secondary(stringResource(R.string.gym_ai_on_device))
            else -> {
                val where = if (kind == AiProviderKind.CLAUDE) R.string.gym_ai_goes_to_anthropic else R.string.gym_ai_goes_to_server
                Secondary(stringResource(R.string.gym_ai_uses, stringResource(kind.labelRes()), stringResource(where)))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
            if (kind != null && kind.supports(AiTask.PROGRAM_DRAFT)) {
                Button(
                    enabled = !reading,
                    onClick = {
                        reading = true
                        answer = null
                        scope.launch {
                            try {
                                answer = withContext(Dispatchers.IO) {
                                    AiGraph.provider(context, AiTask.PROGRAM_DRAFT).then { it.draftProgram(request) }
                                }
                            } finally {
                                reading = false
                            }
                        }
                    },
                ) { Text(stringResource(R.string.gym_ai_run)) }
            }
            OutlinedButton(onClick = {
                copyForClaude(context, context.getString(R.string.gym_ai_clip_label), Pastes.programDraft(request))
                copied = true
            }) { Text(stringResource(fitness.ai.R.string.ai_copy)) }
        }
        if (copied) Secondary(stringResource(fitness.ai.R.string.ai_copied))
        if (reading) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp))
                Spacer(Modifier.width(FitnessSpacing.space12))
                Text(stringResource(R.string.gym_ai_reading), style = MaterialTheme.typography.bodyLarge)
            }
        }
        when (val a = answer) {
            is AiResult.Ok -> {
                Text(a.value, style = MaterialTheme.typography.bodyMedium)
                Secondary(stringResource(fitness.ai.R.string.ai_suggestion_note))
            }
            is AiResult.Failed -> Secondary(failureText(a))
            null -> Unit
        }
    }
}

private const val MAX_FIELD = 200
