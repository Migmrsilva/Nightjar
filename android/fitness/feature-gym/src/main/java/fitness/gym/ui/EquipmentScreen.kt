package fitness.gym.ui

import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import fitness.gym.R
import fitness.gym.library.Equipment
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.Secondary
import fitness.ui.ToggleRow

/** The equipment profile: ticked once, then the library and (Phase 2) suggestions use only that. */
@Composable
internal fun EquipmentScreen(bottomInset: Dp, onBack: () -> Unit) {
    val gym = LocalGym.current
    val owned by gym.repository.ownedEquipment.collectAsState(initial = emptySet())

    // Seen once is enough: Train stops asking, whatever was ticked (D-018).
    LaunchedEffect(Unit) { gym.write { markEquipmentConfigured() } }

    FitnessScreen(
        title = stringResource(R.string.gym_equipment),
        bottomInset = bottomInset,
        onBack = onBack,
        actions = { TextButton(onClick = onBack) { Text(stringResource(R.string.gym_done)) } },
    ) {
        item(key = "intro") { Secondary(stringResource(R.string.gym_equipment_intro)) }
        item(key = "list") {
            FitnessCard {
                Equipment.tickable.forEach { equipment ->
                    val checked = equipment in owned
                    ToggleRow(
                        text = equipment.label(),
                        checked = checked,
                        onChange = { gym.write { setOwned(equipment, it) } },
                    ) { Checkbox(checked = checked, onCheckedChange = null) }
                }
            }
        }
    }
}
