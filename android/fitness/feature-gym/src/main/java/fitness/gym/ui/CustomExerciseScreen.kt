package fitness.gym.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import fitness.gym.R
import fitness.gym.library.Equipment
import fitness.gym.library.MovementPattern
import fitness.gym.library.Muscle
import fitness.ui.ChoiceDialog
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.ToggleRow

private enum class CustomChoice { EQUIPMENT, MUSCLE, PATTERN }

/** A user's own exercise. Its increment follows the library's rule for its pattern and muscle. */
@Composable
internal fun CustomExerciseScreen(bottomInset: Dp, onBack: () -> Unit, onCreated: (String) -> Unit) {
    val gym = LocalGym.current
    var name by rememberSaveable { mutableStateOf("") }
    var equipment by rememberSaveable { mutableStateOf(Equipment.BARBELL) }
    var muscle by rememberSaveable { mutableStateOf<Muscle?>(null) }
    var pattern by rememberSaveable { mutableStateOf<MovementPattern?>(null) }
    var compound by rememberSaveable { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf<CustomChoice?>(null) }
    var saving by rememberSaveable { mutableStateOf(false) }

    FitnessScreen(
        title = stringResource(R.string.gym_custom_exercise),
        bottomInset = bottomInset,
        onBack = onBack,
        actions = {
            TextButton(
                enabled = name.isNotBlank() && !saving,
                onClick = {
                    saving = true
                    gym.writeThen({ addCustomExercise(name, equipment, muscle, pattern, compound) }) { id -> onCreated(id) }
                },
            ) { Text(stringResource(R.string.gym_save)) }
        },
    ) {
        item(key = "name") {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.gym_name)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item(key = "fields") {
            FitnessCard {
                NavRowInline(stringResource(R.string.gym_equipment_label), equipment.label()) { choosing = CustomChoice.EQUIPMENT }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                NavRowInline(stringResource(R.string.gym_primary), muscle?.label() ?: stringResource(R.string.gym_none)) {
                    choosing = CustomChoice.MUSCLE
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                NavRowInline(stringResource(R.string.gym_pattern), pattern?.label() ?: stringResource(R.string.gym_none)) {
                    choosing = CustomChoice.PATTERN
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                ToggleRow(stringResource(R.string.gym_compound), compound, { compound = it }) {
                    Switch(checked = compound, onCheckedChange = null)
                }
            }
        }
    }

    when (choosing) {
        CustomChoice.EQUIPMENT -> ChoiceDialog(
            title = stringResource(R.string.gym_equipment_label),
            options = Equipment.entries,
            selected = equipment,
            label = { it.label() },
            onPick = { picked -> picked?.let { equipment = it }; choosing = null },
            onDismiss = { choosing = null },
        )
        CustomChoice.MUSCLE -> ChoiceDialog(
            title = stringResource(R.string.gym_primary),
            options = Muscle.entries,
            selected = muscle,
            label = { it.label() },
            onPick = { muscle = it; choosing = null },
            onDismiss = { choosing = null },
            nullLabel = stringResource(R.string.gym_none),
        )
        CustomChoice.PATTERN -> ChoiceDialog(
            title = stringResource(R.string.gym_pattern),
            options = MovementPattern.entries,
            selected = pattern,
            label = { it.label() },
            onPick = { picked -> pattern = picked; picked?.let { compound = it.compound }; choosing = null },
            onDismiss = { choosing = null },
            nullLabel = stringResource(R.string.gym_none),
        )
        null -> Unit
    }
}
