package fitness.food.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import fitness.daylog.ProfileHints
import fitness.food.R
import fitness.food.logic.ActivityLevel
import fitness.food.logic.BodyStats
import fitness.food.logic.FoodTargets
import fitness.food.logic.Sex
import fitness.food.logic.Targets
import fitness.ui.ChoiceDialog
import fitness.ui.FactRow
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.FitnessSpacing
import fitness.ui.NavRow
import fitness.ui.Secondary
import fitness.ui.Stepper
import kotlin.math.roundToInt

/**
 * Calorie and protein targets (spec, targets): maintenance from Mifflin-St Jeor times an activity factor,
 * recomposition by default (calories at maintenance), protein from a chosen grams per kg (1.6 to 2.2 suggested).
 * The suggestion is only a start; the user can type their own targets, with or without the body stats.
 */
@Composable
internal fun TargetsScreen(bottomInset: Dp, profileHints: ProfileHints?, onBack: () -> Unit) {
    val food = LocalFood.current
    val settings by food.repository.settings.collectAsState(initial = null)
    var loaded by rememberSaveable { mutableStateOf(false) }
    var fromProfile by rememberSaveable { mutableStateOf(false) }
    var sex by rememberSaveable { mutableStateOf<Sex?>(null) }
    var age by rememberSaveable { mutableStateOf("") }
    var height by rememberSaveable { mutableStateOf("") }
    var weight by rememberSaveable { mutableStateOf("") }
    var activity by rememberSaveable { mutableStateOf(ActivityLevel.MODERATE) }
    var proteinPerKg by rememberSaveable { mutableStateOf(Targets.PROTEIN_DEFAULT_G_PER_KG) }
    var adjust by rememberSaveable { mutableStateOf(0) }
    var kcalText by rememberSaveable { mutableStateOf("") }
    var proteinText by rememberSaveable { mutableStateOf("") }
    var choosingActivity by remember { mutableStateOf(false) }

    LaunchedEffect(settings) {
        val s = settings ?: return@LaunchedEffect
        if (loaded) return@LaunchedEffect
        loaded = true
        val stats = s.stats
        if (stats != null) {
            sex = stats.sex
            age = stats.age.toString()
            height = FoodFormat.amount(stats.heightCm)
            weight = FoodFormat.amount(stats.weightKg)
        } else if (profileHints != null) {
            val hint = runCatching { profileHints.current() }.getOrNull()
            if (hint != null) {
                sex = when (hint.sex?.lowercase()) {
                    "male" -> Sex.MALE
                    "female" -> Sex.FEMALE
                    else -> null
                }
                age = hint.age?.toString().orEmpty()
                height = hint.heightCm?.let { FoodFormat.amount(it.roundToInt().toDouble()) }.orEmpty()
                weight = hint.weightKg?.let { FoodFormat.amount((it * 10).roundToInt() / 10.0) }.orEmpty()
                fromProfile = true
            }
        }
        s.activity?.let { activity = it }
        s.proteinPerKg?.let { proteinPerKg = it }
        adjust = s.kcalAdjust
        s.targets?.let {
            kcalText = it.kcal.toString()
            proteinText = it.proteinG.toString()
        }
    }

    val ageValue = age.trim().toIntOrNull()?.takeIf { it in 13..100 }
    val heightValue = FoodFormat.parse(height)?.takeIf { it in 100.0..250.0 }
    val weightValue = FoodFormat.parse(weight)?.takeIf { it in 30.0..300.0 }
    val stats = if (sex != null && ageValue != null && heightValue != null && weightValue != null) {
        BodyStats(sex!!, ageValue, heightValue, weightValue)
    } else {
        null
    }
    val suggestion = stats?.let { Targets.suggest(it, activity, proteinPerKg, adjust) }
    val typedKcal = kcalText.trim().toIntOrNull()?.takeIf { it in 800..6000 }
    val typedProtein = proteinText.trim().toIntOrNull()?.takeIf { it in 20..400 }
    val final = FoodTargets(typedKcal ?: suggestion?.kcal ?: 0, typedProtein ?: suggestion?.proteinG ?: 0)
    val canSave = final.kcal > 0 && final.proteinG > 0 &&
        (kcalText.isBlank() || typedKcal != null) && (proteinText.isBlank() || typedProtein != null)

    FitnessScreen(title = stringResource(R.string.food_targets_title), bottomInset = bottomInset, onBack = onBack) {
        item(key = "intro") { Secondary(stringResource(R.string.food_targets_intro)) }
        item(key = "body") {
            FitnessCard {
                Text(stringResource(R.string.food_body_title), style = MaterialTheme.typography.titleSmall)
                if (fromProfile) Secondary(stringResource(R.string.food_body_from_profile))
                Row(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                    FilterChip(selected = sex == Sex.MALE, onClick = { sex = Sex.MALE }, label = { Text(stringResource(R.string.food_sex_male)) })
                    FilterChip(selected = sex == Sex.FEMALE, onClick = { sex = Sex.FEMALE }, label = { Text(stringResource(R.string.food_sex_female)) })
                }
                Secondary(stringResource(R.string.food_sex_note))
                NumberField(age, { age = it }, stringResource(R.string.food_age), age.isNotBlank() && ageValue == null, decimal = false)
                NumberField(height, { height = it }, stringResource(R.string.food_height), height.isNotBlank() && heightValue == null)
                NumberField(weight, { weight = it }, stringResource(R.string.food_weight), weight.isNotBlank() && weightValue == null)
            }
        }
        item(key = "activity") {
            NavRow(
                title = stringResource(R.string.food_activity),
                subtitle = stringResource(activity.labelRes()),
                onClick = { choosingActivity = true },
            )
        }
        item(key = "goal") {
            FitnessCard {
                Stepper(
                    label = stringResource(R.string.food_protein_per_kg),
                    value = "%.1f".format(proteinPerKg),
                    onMinus = { proteinPerKg = ((proteinPerKg - 0.1) * 10).roundToInt() / 10.0 },
                    onPlus = { proteinPerKg = ((proteinPerKg + 0.1) * 10).roundToInt() / 10.0 },
                    minusEnabled = proteinPerKg > 1.0 + 1e-9,
                    plusEnabled = proteinPerKg < 3.0 - 1e-9,
                )
                Secondary(stringResource(R.string.food_protein_range))
                Stepper(
                    label = stringResource(R.string.food_kcal_adjust),
                    value = if (adjust == 0) stringResource(R.string.food_kcal_adjust_none) else "%+d".format(adjust),
                    onMinus = { adjust -= 50 },
                    onPlus = { adjust += 50 },
                    minusEnabled = adjust > -1000,
                    plusEnabled = adjust < 1000,
                )
                Secondary(stringResource(R.string.food_kcal_adjust_help))
            }
        }
        item(key = "suggestion") {
            FitnessCard {
                Text(stringResource(R.string.food_suggestion), style = MaterialTheme.typography.titleSmall)
                if (stats == null || suggestion == null) {
                    Secondary(stringResource(R.string.food_suggestion_needs_body))
                } else {
                    FactRow(stringResource(R.string.food_bmr), stringResource(R.string.food_kcal_value, FoodFormat.kcal(Targets.bmr(stats))))
                    FactRow(stringResource(R.string.food_maintenance), stringResource(R.string.food_kcal_value, FoodFormat.kcal(Targets.maintenance(stats, activity))))
                    FactRow(stringResource(R.string.food_calories), stringResource(R.string.food_kcal_value, FoodFormat.kcal(suggestion.kcal.toDouble())))
                    FactRow(stringResource(R.string.food_protein), stringResource(R.string.food_protein_value, suggestion.proteinG.toString()))
                    TextButton(onClick = {
                        kcalText = suggestion.kcal.toString()
                        proteinText = suggestion.proteinG.toString()
                    }) { Text(stringResource(R.string.food_use_suggestion)) }
                }
            }
        }
        item(key = "final") {
            FitnessCard {
                Text(stringResource(R.string.food_your_targets), style = MaterialTheme.typography.titleSmall)
                NumberField(
                    kcalText, { kcalText = it }, stringResource(R.string.food_target_kcal), kcalText.isNotBlank() && typedKcal == null,
                    decimal = false, placeholder = suggestion?.kcal?.toString(),
                )
                NumberField(
                    proteinText, { proteinText = it }, stringResource(R.string.food_target_protein), proteinText.isNotBlank() && typedProtein == null,
                    decimal = false, placeholder = suggestion?.proteinG?.toString(),
                )
            }
        }
        item(key = "save") {
            Button(
                onClick = {
                    food.write { setTargets(final, stats, activity, proteinPerKg, adjust) }
                    onBack()
                },
                enabled = canSave,
                modifier = Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touchTarget),
            ) { Text(stringResource(R.string.food_save)) }
        }
    }

    if (choosingActivity) {
        ChoiceDialog(
            title = stringResource(R.string.food_activity),
            options = ActivityLevel.entries,
            selected = activity,
            label = { stringResource(it.labelRes()) },
            onPick = { picked ->
                if (picked != null) activity = picked
                choosingActivity = false
            },
            onDismiss = { choosingActivity = false },
        )
    }
}

@Composable
private fun NumberField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    error: Boolean,
    decimal: Boolean = true,
    placeholder: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        isError = error,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
}
