package fitness.gym.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import fitness.gym.R
import fitness.gym.data.GymSettings
import fitness.gym.logic.RestDefaults
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.FitnessSpacing
import fitness.ui.Stepper

private const val REST_STEP_SECONDS = 15
private const val BAR_STEP_KG = 2.5
private const val BAR_MIN_KG = 5.0
private const val BAR_MAX_KG = 30.0

/** Plates a gym might have, in kg. */
private val PlateChoices = listOf(50.0, 25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 2.0, 1.25, 1.0, 0.5)

/** Default rest after compound and other lifts, the barbell's weight, and the plates the gym has. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun GymSettingsScreen(bottomInset: Dp, onBack: () -> Unit) {
    val gym = LocalGym.current
    val settings by gym.repository.settings.collectAsState(initial = GymSettings())
    val rest = settings.rest

    FitnessScreen(title = stringResource(R.string.gym_settings), bottomInset = bottomInset, onBack = onBack) {
        item(key = "rest") {
            FitnessCard {
                Stepper(
                    label = stringResource(R.string.gym_rest_compound),
                    value = restText(rest.compoundSeconds),
                    onMinus = { gym.write { setRestDefaults(rest.copy(compoundSeconds = rest.compoundSeconds - REST_STEP_SECONDS)) } },
                    onPlus = { gym.write { setRestDefaults(rest.copy(compoundSeconds = rest.compoundSeconds + REST_STEP_SECONDS)) } },
                    minusEnabled = rest.compoundSeconds > RestDefaults.MIN_SECONDS,
                    plusEnabled = rest.compoundSeconds < RestDefaults.MAX_SECONDS,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Stepper(
                    label = stringResource(R.string.gym_rest_accessory),
                    value = restText(rest.accessorySeconds),
                    onMinus = { gym.write { setRestDefaults(rest.copy(accessorySeconds = rest.accessorySeconds - REST_STEP_SECONDS)) } },
                    onPlus = { gym.write { setRestDefaults(rest.copy(accessorySeconds = rest.accessorySeconds + REST_STEP_SECONDS)) } },
                    minusEnabled = rest.accessorySeconds > RestDefaults.MIN_SECONDS,
                    plusEnabled = rest.accessorySeconds < RestDefaults.MAX_SECONDS,
                )
            }
        }
        item(key = "bar") {
            FitnessCard {
                Stepper(
                    label = stringResource(R.string.gym_bar_weight),
                    value = stringResource(R.string.gym_weight_only, weightText(settings.barKg)),
                    onMinus = { gym.write { setBar((settings.barKg - BAR_STEP_KG).coerceAtLeast(BAR_MIN_KG)) } },
                    onPlus = { gym.write { setBar((settings.barKg + BAR_STEP_KG).coerceAtMost(BAR_MAX_KG)) } },
                    minusEnabled = settings.barKg > BAR_MIN_KG,
                    plusEnabled = settings.barKg < BAR_MAX_KG,
                )
            }
        }
        item(key = "plates") {
            FitnessCard {
                Text(stringResource(R.string.gym_plates_available), style = MaterialTheme.typography.bodyLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8),
                ) {
                    PlateChoices.forEach { plate ->
                        val owned = plate in settings.platesKg
                        FilterChip(
                            selected = owned,
                            // At least one plate stays, or the calculator could load nothing.
                            onClick = {
                                val next = if (owned) settings.platesKg - plate else settings.platesKg + plate
                                if (next.isNotEmpty()) gym.write { setPlates(next) }
                            },
                            label = { Text(weightText(plate)) },
                        )
                    }
                }
            }
        }
    }
}
