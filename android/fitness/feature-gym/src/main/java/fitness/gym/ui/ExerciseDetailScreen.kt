package fitness.gym.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import fitness.gym.library.Exercise
import fitness.gym.library.MovementPattern
import fitness.gym.model.ExerciseHistoryEntry
import fitness.ui.ChoiceDialog
import fitness.ui.FactRow
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.FitnessSpacing
import fitness.ui.Secondary
import fitness.ui.SectionTitle
import fitness.ui.Stepper
import fitness.ui.ToggleRow
import kotlinx.coroutines.flow.map

/** Weight steps offered for an exercise's increment, in kg. */
private val IncrementSteps = listOf(0.5, 1.0, 1.25, 2.0, 2.5, 5.0, 10.0)

/** One exercise: what it trains, the fields progression uses (editable), how to do it, and its history. */
@Composable
internal fun ExerciseDetailScreen(exerciseId: String, bottomInset: Dp, onBack: () -> Unit) {
    val gym = LocalGym.current
    val repo = gym.repository
    val loaded by remember(exerciseId) { repo.exercisesById.map { Loaded(it[exerciseId]) } }.collectAsState(initial = null)
    val history by remember(exerciseId) { repo.exerciseHistory(exerciseId) }.collectAsState(initial = emptyList())
    var choosingPattern by rememberSaveable { mutableStateOf(false) }
    val pictureIds = rememberExercisePictureIds()

    val exercise = loaded?.value
    if (loaded != null && exercise == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    fun save(e: Exercise, pattern: MovementPattern? = e.movementPattern, compound: Boolean = e.isCompound, increment: Double = e.incrementKg) =
        gym.write { updateTrainingFields(e.id, pattern, compound, increment) }

    FitnessScreen(title = exercise?.name.orEmpty(), bottomInset = bottomInset, onBack = onBack) {
        if (exercise == null) return@FitnessScreen

        if (exercise.id in pictureIds) {
            item(key = "pictures") { ExercisePictures(exercise.id) }
        }
        item(key = "facts") {
            FitnessCard {
                FactRow(stringResource(R.string.gym_equipment_label), exercise.equipment.label())
                if (exercise.primaryMuscles.isNotEmpty()) {
                    FactRow(stringResource(R.string.gym_primary), exercise.primaryMuscles.map { it.label() }.joinToString(", "))
                }
                if (exercise.secondaryMuscles.isNotEmpty()) {
                    FactRow(stringResource(R.string.gym_secondary), exercise.secondaryMuscles.map { it.label() }.joinToString(", "))
                }
            }
        }

        item(key = "training-title") { SectionTitle(stringResource(R.string.gym_edit_training)) }
        item(key = "training") {
            FitnessCard {
                NavRowInline(
                    label = stringResource(R.string.gym_pattern),
                    value = exercise.movementPattern?.label() ?: stringResource(R.string.gym_none),
                    onClick = { choosingPattern = true },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                ToggleRow(
                    text = stringResource(R.string.gym_compound),
                    checked = exercise.isCompound,
                    onChange = { save(exercise, compound = it) },
                ) { Switch(checked = exercise.isCompound, onCheckedChange = null) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                val index = IncrementSteps.indexOfFirst { it >= exercise.incrementKg }.let { if (it < 0) IncrementSteps.lastIndex else it }
                Stepper(
                    label = stringResource(R.string.gym_increment),
                    value = stringResource(R.string.gym_increment_value, weightText(exercise.incrementKg)),
                    onMinus = { save(exercise, increment = IncrementSteps[(index - 1).coerceAtLeast(0)]) },
                    onPlus = {
                        // Off-list values (a hand-set 3 kg, say) step to the next listed value up.
                        val next = if (IncrementSteps[index] > exercise.incrementKg) index else index + 1
                        save(exercise, increment = IncrementSteps[next.coerceAtMost(IncrementSteps.lastIndex)])
                    },
                    minusEnabled = exercise.incrementKg > IncrementSteps.first(),
                    plusEnabled = exercise.incrementKg < IncrementSteps.last(),
                )
            }
        }

        if (exercise.instructions.isNotEmpty()) {
            item(key = "how-title") { SectionTitle(stringResource(R.string.gym_instructions)) }
            item(key = "how") {
                FitnessCard {
                    exercise.instructions.forEachIndexed { i, step ->
                        Row {
                            Text("${i + 1}.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(FitnessSpacing.space8))
                            Text(step, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }

        item(key = "history-title") { SectionTitle(stringResource(R.string.gym_exercise_history)) }
        if (history.isEmpty()) {
            item(key = "no-history") { Secondary(stringResource(R.string.gym_no_history)) }
        }
        items(history, key = { "h-${it.session.id}" }) { entry -> HistoryEntryCard(entry) }
    }

    if (choosingPattern && exercise != null) {
        ChoiceDialog(
            title = stringResource(R.string.gym_pattern),
            options = MovementPattern.entries,
            selected = exercise.movementPattern,
            label = { it.label() },
            onPick = { pattern ->
                choosingPattern = false
                // A new pattern brings its usual compound flag; the switch can still override it.
                save(exercise, pattern = pattern, compound = pattern?.compound ?: exercise.isCompound)
            },
            onDismiss = { choosingPattern = false },
            nullLabel = stringResource(R.string.gym_none),
        )
    }
}

/** A label, its value, tappable to change. */
@Composable
internal fun NavRowInline(label: String, value: String, onClick: () -> Unit) {
    ToggleRow(text = label, checked = false, onChange = { onClick() }) {
        Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
    }
}

/** One past session of one exercise: the date, then each set. */
@Composable
internal fun HistoryEntryCard(entry: ExerciseHistoryEntry) {
    FitnessCard(padding = FitnessSpacing.space12) {
        Text(dateText(entry.session.day), style = MaterialTheme.typography.titleSmall)
        SetLines(entry.sets)
    }
}
