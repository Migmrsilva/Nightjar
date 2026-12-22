package fitness.gym.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fitness.gym.R
import fitness.gym.library.Exercise
import fitness.gym.library.Muscle
import fitness.gym.logic.LibraryFilter
import fitness.ui.ChoiceDialog
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.FitnessSpacing
import fitness.ui.Secondary

/**
 * The exercise library. Browsing opens an exercise; [picking] (adding to a routine or workout, or swapping)
 * hands the tapped exercise to [onSelect] instead.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryScreen(
    bottomInset: Dp,
    picking: Boolean,
    onBack: () -> Unit,
    onSelect: (Exercise) -> Unit,
    onCustom: () -> Unit,
) {
    val repo = LocalGym.current.repository
    val exercises by repo.exercises.collectAsState(initial = emptyList())
    val owned by repo.ownedEquipment.collectAsState(initial = emptySet())
    val settings by repo.settings.collectAsState(initial = null)
    val libraryReady by GymGraph.libraryReady.collectAsState()

    var text by rememberSaveable { mutableStateOf("") }
    var myEquipment by rememberSaveable { mutableStateOf(true) }
    var liftingOnly by rememberSaveable { mutableStateOf(true) }
    var muscleKey by rememberSaveable { mutableStateOf<String?>(null) }
    var choosingMuscle by rememberSaveable { mutableStateOf(false) }
    val muscle = Muscle.fromKey(muscleKey)
    // Until the profile is set up there is nothing to filter by; the chip only shows once it is.
    val equipmentConfigured = settings?.equipmentConfigured == true

    val shown = remember(exercises, owned, text, myEquipment, liftingOnly, muscle, equipmentConfigured) {
        LibraryFilter.apply(
            exercises,
            LibraryFilter.Query(
                text = text,
                owned = if (myEquipment && equipmentConfigured) owned else null,
                liftingOnly = liftingOnly,
                muscle = muscle,
            ),
        )
    }

    FitnessScreen(
        title = stringResource(if (picking) R.string.gym_pick_exercise else R.string.gym_library),
        bottomInset = bottomInset,
        onBack = onBack,
        actions = {
            IconButton(onClick = onCustom) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.gym_custom_exercise))
            }
        },
    ) {
        item(key = "search") {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(stringResource(R.string.gym_search)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (text.isNotEmpty()) {
                        IconButton(onClick = { text = "" }) { Icon(Icons.Filled.Clear, contentDescription = null) }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item(key = "filters") {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8),
            ) {
                if (equipmentConfigured) {
                    FilterChip(
                        selected = myEquipment,
                        onClick = { myEquipment = !myEquipment },
                        label = { Text(stringResource(R.string.gym_filter_my_equipment)) },
                    )
                }
                FilterChip(
                    selected = liftingOnly,
                    onClick = { liftingOnly = !liftingOnly },
                    label = { Text(stringResource(R.string.gym_filter_lifting)) },
                )
                FilterChip(
                    selected = muscle != null,
                    onClick = { choosingMuscle = true },
                    label = { Text(muscle?.label() ?: stringResource(R.string.gym_filter_all_muscles)) },
                    trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) },
                )
            }
        }
        if (exercises.isEmpty() && !libraryReady) {
            item(key = "loading") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(FitnessSpacing.space12))
                    Secondary(stringResource(R.string.gym_loading_library))
                }
            }
        } else if (shown.isEmpty()) {
            item(key = "empty") { Secondary(stringResource(R.string.gym_no_matches)) }
        }
        items(shown, key = { it.id }) { exercise ->
            ExerciseRow(exercise, onClick = { onSelect(exercise) })
        }
    }

    if (choosingMuscle) {
        ChoiceDialog(
            title = stringResource(R.string.gym_primary),
            options = Muscle.entries,
            selected = muscle,
            label = { it.label() },
            onPick = { muscleKey = it?.key; choosingMuscle = false },
            onDismiss = { choosingMuscle = false },
            nullLabel = stringResource(R.string.gym_filter_all_muscles),
        )
    }
}

@Composable
internal fun ExerciseRow(exercise: Exercise, onClick: () -> Unit) {
    FitnessCard(onClick = onClick, padding = FitnessSpacing.space12) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space12)) {
            ExerciseThumb(exercise.id)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space4)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(exercise.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    if (exercise.isCustom) {
                        Spacer(Modifier.width(FitnessSpacing.space8))
                        Text(
                            stringResource(R.string.gym_custom_badge),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Secondary(exerciseSummary(exercise), maxLines = 1)
            }
        }
    }
}

/** "Barbell · Quads · Squat". */
@Composable
internal fun exerciseSummary(exercise: Exercise): String = listOfNotNull(
    exercise.equipment.label(),
    exercise.primaryMuscles.firstOrNull()?.label(),
    exercise.movementPattern?.label(),
).joinToString(" · ")
