package fitness.gym.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import fitness.gym.R
import fitness.gym.data.GymSettings
import fitness.gym.logic.CardioMachine
import fitness.gym.logic.IntervalLadder
import fitness.gym.logic.RestDefaults
import fitness.gym.model.RoutineItem
import fitness.ui.ConfirmDialog
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.FitnessSpacing
import fitness.ui.Secondary
import fitness.ui.Stepper
import fitness.ui.TextInputDialog
import kotlinx.coroutines.flow.map

/** One routine: its exercises in order, each with sets, rep range and rest, and any VO2 max intervals. */
@Composable
internal fun RoutineEditorScreen(
    routineId: Long,
    bottomInset: Dp,
    onBack: () -> Unit,
    onAddExercise: () -> Unit,
    onStarted: () -> Unit,
) {
    val gym = LocalGym.current
    val repo = gym.repository
    val loaded by remember(routineId) { repo.routine(routineId).map { Loaded(it) } }.collectAsState(initial = null)
    val active by repo.activeSession.collectAsState(initial = null)
    val settings by repo.settings.collectAsState(initial = GymSettings())
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var editingItemId by rememberSaveable { mutableStateOf<Long?>(null) }
    val start = rememberWorkoutStarter(onStarted = onStarted)

    val detail = loaded?.value
    if (loaded != null && detail == null) {
        // Deleted (here or elsewhere): nothing left to edit.
        LaunchedEffect(Unit) { onBack() }
        return
    }

    FitnessScreen(
        title = detail?.routine?.name.orEmpty(),
        bottomInset = bottomInset,
        onBack = onBack,
        actions = {
            IconButton(onClick = { renaming = true }) {
                Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.gym_rename))
            }
            IconButton(onClick = { deleting = true }) {
                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.gym_delete_routine))
            }
        },
    ) {
        if (detail == null) return@FitnessScreen
        if (detail.items.isEmpty()) {
            item(key = "empty") { Secondary(stringResource(R.string.gym_routine_empty)) }
        }
        itemsIndexed(detail.items, key = { _, it -> it.id }) { index, item ->
            RoutineItemCard(
                item = item,
                rest = settings.rest,
                canMoveUp = index > 0,
                canMoveDown = index < detail.items.lastIndex,
                onEdit = { editingItemId = item.id },
                onMove = { delta -> gym.write { moveRoutineItem(routineId, item.id, delta) } },
                onRemove = { gym.write { removeRoutineItem(item.id) } },
            )
        }
        item(key = "add") {
            OutlinedButton(
                onClick = onAddExercise,
                modifier = Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touchTarget),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(FitnessSpacing.space8))
                Text(stringResource(R.string.gym_add_exercise))
            }
        }
        if (detail.items.none { it.isInterval }) {
            item(key = "add-intervals") {
                TextButton(
                    onClick = { gym.write { addRoutineIntervals(routineId, CardioMachine.TREADMILL.exerciseIds.first()) } },
                    modifier = Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touchTarget),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(FitnessSpacing.space8))
                    Text(stringResource(R.string.gym_add_intervals))
                }
            }
        }
        if (active == null && detail.items.isNotEmpty()) {
            item(key = "start") {
                Button(
                    onClick = { start(routineId) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touchTarget),
                ) { Text(stringResource(R.string.gym_start_routine)) }
            }
        }
    }

    if (renaming && detail != null) {
        TextInputDialog(
            title = stringResource(R.string.gym_rename),
            initial = detail.routine.name,
            label = stringResource(R.string.gym_routine_name),
            onConfirm = { name -> renaming = false; gym.write { renameRoutine(routineId, name) } },
            onDismiss = { renaming = false },
        )
    }
    if (deleting && detail != null) {
        ConfirmDialog(
            text = stringResource(R.string.gym_delete_routine_confirm, detail.routine.name),
            confirmLabel = stringResource(R.string.gym_delete),
            onConfirm = {
                deleting = false
                // The routine flow turns null once the row is gone, which leaves this screen.
                gym.write { deleteRoutine(routineId) }
            },
            onDismiss = { deleting = false },
        )
    }
    val editing = detail?.items?.firstOrNull { it.id == editingItemId }
    if (editing != null && editing.isInterval) {
        IntervalLevelDialog(
            item = editing,
            onPick = { level ->
                editingItemId = null
                gym.write { setRoutineIntervalLevel(editing.id, routineId, IntervalLadder.byNumber(level)) }
            },
            onDismiss = { editingItemId = null },
        )
    } else if (editing != null) {
        RoutineItemDialog(
            item = editing,
            defaultRestSeconds = settings.rest.secondsFor(editing.exercise.isCompound, null),
            onSave = { sets, repMin, repMax, rest ->
                editingItemId = null
                gym.write { updateRoutineItem(editing.id, routineId, sets, repMin, repMax, rest) }
            },
            onDismiss = { editingItemId = null },
        )
    }
}

@Composable
private fun RoutineItemCard(
    item: RoutineItem,
    rest: RestDefaults,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onEdit: () -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    FitnessCard(onClick = onEdit, padding = FitnessSpacing.space12) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExerciseThumb(item.exercise.id, Modifier.padding(end = FitnessSpacing.space12))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space4)) {
                Text(item.exercise.name, style = MaterialTheme.typography.bodyLarge)
                val work = item.workSeconds
                if (work != null) {
                    Secondary(intervalProtocolText(item.targetSets, work, item.restSeconds ?: 0))
                } else {
                    val restLabel = item.restSeconds?.let { stringResource(R.string.gym_rest_custom, restText(it)) }
                        ?: stringResource(R.string.gym_rest_default_value, restText(rest.secondsFor(item.exercise.isCompound, null)))
                    Secondary(
                        listOf(
                            quantity(R.plurals.gym_history_sets, item.targetSets, item.targetSets),
                            stringResource(R.string.gym_rep_range_value, item.repMin, item.repMax),
                            restLabel,
                        ).joinToString(" · "),
                    )
                }
            }
            IconButton(onClick = { onMove(-1) }, enabled = canMoveUp) {
                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = stringResource(R.string.gym_move_up))
            }
            IconButton(onClick = { onMove(1) }, enabled = canMoveDown) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.gym_move_down))
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.gym_remove))
            }
        }
    }
}

/** Sets, rep range and rest for one routine exercise. Rest is the default for its kind unless set here. */
@Composable
private fun RoutineItemDialog(
    item: RoutineItem,
    defaultRestSeconds: Int,
    onSave: (sets: Int, repMin: Int, repMax: Int, restSeconds: Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    var sets by rememberSaveable(item.id) { mutableStateOf(item.targetSets) }
    var repMin by rememberSaveable(item.id) { mutableStateOf(item.repMin) }
    var repMax by rememberSaveable(item.id) { mutableStateOf(item.repMax) }
    var rest by rememberSaveable(item.id) { mutableStateOf(item.restSeconds) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.exercise.name) },
        text = {
            Column {
                Stepper(stringResource(R.string.gym_sets), sets.toString(), { sets-- }, { sets++ }, sets > 1, sets < 20)
                Stepper(stringResource(R.string.gym_rep_min), repMin.toString(), { repMin-- }, { repMin++ }, repMin > 1, repMin < repMax)
                Stepper(stringResource(R.string.gym_rep_max), repMax.toString(), { repMax-- }, { repMax++ }, repMax > repMin, repMax < 100)
                RestEditor(restSeconds = rest, defaultSeconds = defaultRestSeconds, onChange = { rest = it })
            }
        },
        confirmButton = { TextButton(onClick = { onSave(sets, repMin, repMax, rest) }) { Text(stringResource(R.string.gym_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gym_cancel)) } },
    )
}

/**
 * The ladder level of a routine's intervals (D-026). They move up by themselves after two complete sessions;
 * this is for moving them by hand, easier on a bad week or harder when a level is too easy.
 */
@Composable
private fun IntervalLevelDialog(item: RoutineItem, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val current = IntervalLadder.levelOf(item.targetSets, item.workSeconds ?: 0, item.restSeconds)?.number ?: 1
    var level by rememberSaveable(item.id) { mutableStateOf(current) }
    val shown = IntervalLadder.byNumber(level)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.exercise.name) },
        text = {
            Column {
                Stepper(
                    stringResource(R.string.gym_builder_level),
                    stringResource(R.string.gym_builder_level_value, level, IntervalLadder.levels.size),
                    { level-- },
                    { level++ },
                    level > 1,
                    level < IntervalLadder.levels.size,
                )
                Secondary(intervalProtocolText(shown.intervals, shown.workSeconds, shown.easySeconds))
                Secondary(stringResource(R.string.gym_builder_cardio_note))
            }
        },
        confirmButton = { TextButton(onClick = { onPick(level) }) { Text(stringResource(R.string.gym_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gym_cancel)) } },
    )
}
