package fitness.gym.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import fitness.gym.R
import fitness.gym.logic.NumberInput
import fitness.gym.logic.SessionStats
import fitness.gym.logic.SetLabels
import fitness.gym.model.LoggedSet
import fitness.gym.model.Session
import fitness.ui.ConfirmDialog
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.FitnessSpacing
import fitness.ui.Secondary
import kotlinx.coroutines.flow.map

/** Finished workouts, newest first. */
@Composable
internal fun HistoryScreen(bottomInset: Dp, onBack: () -> Unit, onOpenSession: (Long) -> Unit) {
    val history by LocalGym.current.repository.history.collectAsState(initial = null)

    FitnessScreen(title = stringResource(R.string.gym_history), bottomInset = bottomInset, onBack = onBack) {
        val list = history ?: return@FitnessScreen
        if (list.isEmpty()) item(key = "empty") { Secondary(stringResource(R.string.gym_history_empty)) }
        items(list, key = { it.session.id }) { summary ->
            FitnessCard(onClick = { onOpenSession(summary.session.id) }) {
                SessionHeading(summary.session)
                Secondary(totalsLine(summary.session, summary.workingSets, summary.volumeKg))
                if (summary.exerciseNames.isNotEmpty()) Secondary(summary.exerciseNames.joinToString(", "), maxLines = 2)
            }
        }
    }
}

/** One finished workout in full, with a way to delete it. */
@Composable
internal fun SessionDetailScreen(sessionId: Long, bottomInset: Dp, onBack: () -> Unit) {
    val gym = LocalGym.current
    val activity = LocalWorkoutActivity.current
    val loaded by remember(sessionId) { gym.repository.session(sessionId).map { Loaded(it) } }.collectAsState(initial = null)
    var deleting by rememberSaveable { mutableStateOf(false) }

    val detail = loaded?.value
    if (loaded != null && detail == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    FitnessScreen(
        title = detail?.session?.name.orEmpty(),
        bottomInset = bottomInset,
        onBack = onBack,
        actions = {
            IconButton(onClick = { deleting = true }) {
                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.gym_delete_workout))
            }
        },
    ) {
        if (detail == null) return@FitnessScreen
        val stats = SessionStats.of(detail.exercises.filterNot { it.isInterval }.flatMap { it.sets })
        item(key = "summary") {
            FitnessCard {
                SessionHeading(detail.session)
                Secondary(totalsLine(detail.session, stats.workingSets, stats.volumeKg))
                if (detail.session.notes.isNotBlank()) Text(detail.session.notes, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (!detail.session.inProgress) {
            item(key = "effort") {
                EffortCard(detail.session.effort, onPick = { effort -> gym.write { setSessionEffort(sessionId, effort) } })
            }
        }
        items(detail.exercises, key = { it.id }) { slot ->
            FitnessCard(padding = FitnessSpacing.space12) {
                Text(slot.exercise.name, style = MaterialTheme.typography.titleSmall)
                if (slot.notes.isNotBlank()) Secondary(slot.notes)
                val work = slot.workSeconds
                if (work != null) {
                    Secondary(intervalProtocolText(slot.sets.size, work, slot.restSeconds ?: 0))
                    IntervalLines(slot.sets)
                } else {
                    SetLines(slot.sets)
                }
            }
        }
    }

    if (deleting) {
        ConfirmDialog(
            text = stringResource(R.string.gym_delete_workout_confirm),
            confirmLabel = stringResource(R.string.gym_delete),
            onConfirm = {
                deleting = false
                // The session flow turns null once the row is gone, which leaves this screen. The strap app's
                // copy goes too (D-039).
                gym.write {
                    val workout = finishedWorkout(sessionId)
                    deleteSession(sessionId)
                    if (workout != null) reportActivity(activity) { remove(workout) }
                }
            },
            onDismiss = { deleting = false },
        )
    }
}

/**
 * How hard the whole session felt, 1 to 10, shown right after finishing and on the workout later (D-049).
 * Optional: tapping the chosen number again takes the rating away.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EffortCard(effort: Int?, onPick: (Int?) -> Unit) {
    FitnessCard {
        Text(stringResource(R.string.gym_effort_title), style = MaterialTheme.typography.titleSmall)
        Secondary(stringResource(R.string.gym_effort_hint))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
            Session.EFFORT_RANGE.forEach { value ->
                FilterChip(
                    selected = value == effort,
                    onClick = { onPick(if (value == effort) null else value) },
                    label = { Text(value.toString()) },
                )
            }
        }
    }
}

/** The workout's name over its date. */
@Composable
private fun SessionHeading(session: Session) {
    Text(session.name, style = MaterialTheme.typography.bodyLarge)
    Secondary(dateText(session.day))
}

/** "12 sets · 4 250 kg lifted · 54 min". Duration only when the workout has a real one. */
@Composable
private fun totalsLine(session: Session, workingSets: Int, volumeKg: Double): String {
    val minutes = session.endedAt?.let { ((it - session.startedAt) / 60_000L).toInt() }?.takeIf { it > 0 }
    return listOfNotNull(
        quantity(R.plurals.gym_history_sets, workingSets, workingSets),
        if (volumeKg > 0) stringResource(R.string.gym_history_volume, weightText(Math.round(volumeKg).toDouble())) else null,
        minutes?.let { stringResource(R.string.gym_duration_min, it) },
    ).joinToString(" · ")
}

/** Each set on its own line: label, weight × reps, RIR. */
@Composable
internal fun SetLines(sets: List<LoggedSet>) {
    val labels = SetLabels.labels(sets)
    sets.forEachIndexed { i, set ->
        Row(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space12)) {
            Text(
                labels[i],
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(FitnessSpacing.space24),
            )
            Text(setText(set.weightKg, set.reps), style = MaterialTheme.typography.bodyMedium)
            set.rir?.let { rir ->
                Secondary(stringResource(R.string.gym_rir_suffix, if (rir >= 3) stringResource(R.string.gym_rir_3plus) else rir.toString()))
            }
        }
    }
}

/** Each interval on its own line: number, then speed and incline when they were logged. */
@Composable
private fun IntervalLines(sets: List<LoggedSet>) {
    sets.forEachIndexed { i, set ->
        Row(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space12)) {
            Text(
                (i + 1).toString(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(FitnessSpacing.space24),
            )
            val text = when {
                set.speedKmh != null && set.inclinePct != null ->
                    stringResource(R.string.gym_interval_line, NumberInput.formatWeight(set.speedKmh, currentLocale()), NumberInput.formatWeight(set.inclinePct, currentLocale()))
                set.speedKmh != null -> stringResource(R.string.gym_interval_speed_only, NumberInput.formatWeight(set.speedKmh, currentLocale()))
                else -> stringResource(R.string.gym_interval_done_plain)
            }
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
