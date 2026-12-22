package fitness.food.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import fitness.food.R
import fitness.food.barcode.Gtin
import fitness.food.data.FoodRepository
import fitness.food.logic.Macros
import fitness.food.off.OffParser
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.FitnessSpacing
import fitness.ui.Secondary
import fitness.ui.ToggleRow

/**
 * The user's own food (spec, custom foods): name, values per 100 g or 100 ml, household units. A new one can
 * start from a barcode and whatever Open Food Facts had; [foodId] edits an existing one.
 */
@Composable
internal fun FoodEditScreen(
    bottomInset: Dp,
    foodId: Long?,
    barcode: String?,
    onBack: () -> Unit,
    onSaved: (Long) -> Unit,
) {
    val food = LocalFood.current
    val state = LocalMealsState.current
    val existing by remember(foodId) { foodId?.let { food.repository.food(it) } ?: kotlinx.coroutines.flow.flowOf(null) }
        .collectAsState(initial = null)
    var loaded by rememberSaveable { mutableStateOf(foodId == null && state.foodDraft == null) }
    var name by rememberSaveable { mutableStateOf("") }
    var brand by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf(barcode.orEmpty()) }
    var kcal by rememberSaveable { mutableStateOf("") }
    var protein by rememberSaveable { mutableStateOf("") }
    var carbs by rememberSaveable { mutableStateOf("") }
    var fat by rememberSaveable { mutableStateOf("") }
    var liquid by rememberSaveable { mutableStateOf(false) }
    /** Units of a new food, saved with it. An existing food's units are saved as they are added. */
    val newUnits = remember { mutableStateListOf<Pair<String, Double>>() }
    var addingUnit by remember { mutableStateOf(false) }
    var fromLookup by rememberSaveable { mutableStateOf(false) }

    // Start from the barcode lookup's values once, or from the food being edited.
    LaunchedEffect(existing) {
        if (loaded) return@LaunchedEffect
        val draft = state.foodDraft
        if (foodId == null && draft != null) {
            name = draft.name.orEmpty()
            brand = draft.brand.orEmpty()
            kcal = draft.kcal?.let { FoodFormat.amount(Math.round(it * 10) / 10.0) }.orEmpty()
            protein = draft.proteinG?.let(FoodFormat::amount).orEmpty()
            carbs = draft.carbsG?.let(FoodFormat::amount).orEmpty()
            fat = draft.fatG?.let(FoodFormat::amount).orEmpty()
            liquid = draft.isLiquid
            draft.servingGrams?.let { newUnits.add(FoodRepository.SERVING_UNIT to it) }
            fromLookup = true
            state.foodDraft = null
            loaded = true
        } else if (existing != null) {
            val f = existing!!
            name = f.name
            brand = f.brand.orEmpty()
            code = f.barcode.orEmpty()
            kcal = FoodFormat.amount(f.per100.kcal)
            protein = FoodFormat.amount(f.per100.proteinG)
            carbs = FoodFormat.amount(f.per100.carbsG)
            fat = FoodFormat.amount(f.per100.fatG)
            liquid = f.isLiquid
            loaded = true
        }
    }

    val values = listOf(kcal, protein, carbs, fat).map { FoodFormat.parse(it)?.takeIf { v -> v >= 0 } }
    val macros = if (values.all { it != null }) Macros(values[0]!!, values[1]!!, values[2]!!, values[3]!!) else null
    val plausible = macros?.let(OffParser::plausible) ?: true
    val digits = code.filter { it.isDigit() }
    val codeOk = digits.isEmpty() || Gtin.parseTyped(digits) != null
    val canSave = name.isNotBlank() && macros != null && plausible && codeOk
    val unitWord = stringResource(if (liquid) R.string.food_unit_ml else R.string.food_unit_g)

    FitnessScreen(
        title = stringResource(if (foodId == null) R.string.food_new_food_title else R.string.food_edit_food),
        bottomInset = bottomInset,
        onBack = onBack,
    ) {
        if (fromLookup) item(key = "lookup") { Secondary(stringResource(R.string.food_from_lookup)) }
        if (foodId == null && barcode != null && !fromLookup) item(key = "notfound") { Secondary(stringResource(R.string.food_not_found, barcode)) }
        item(key = "names") {
            FitnessCard {
                Field(name, { name = it }, stringResource(R.string.food_field_name), capital = true)
                Field(brand, { brand = it }, stringResource(R.string.food_field_brand), capital = true)
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text(stringResource(R.string.food_field_barcode)) },
                    singleLine = true,
                    enabled = barcode == null,
                    isError = !codeOk,
                    supportingText = if (!codeOk) ({ Text(stringResource(R.string.food_code_invalid)) }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item(key = "values") {
            FitnessCard {
                Text(
                    stringResource(if (liquid) R.string.food_values_per_100ml else R.string.food_values_per_100g),
                    style = MaterialTheme.typography.titleSmall,
                )
                Field(kcal, { kcal = it }, stringResource(R.string.food_field_kcal), number = true)
                Field(protein, { protein = it }, stringResource(R.string.food_field_protein), number = true)
                Field(carbs, { carbs = it }, stringResource(R.string.food_field_carbs), number = true)
                Field(fat, { fat = it }, stringResource(R.string.food_field_fat), number = true)
                if (!plausible) Text(stringResource(R.string.food_values_impossible), color = MaterialTheme.colorScheme.error)
                ToggleRow(stringResource(R.string.food_field_liquid), liquid, { liquid = it }) { Switch(checked = liquid, onCheckedChange = { liquid = it }) }
            }
        }
        item(key = "units") {
            FitnessCard {
                Text(stringResource(R.string.food_units_title), style = MaterialTheme.typography.titleSmall)
                Secondary(stringResource(R.string.food_units_text))
                val f = existing
                if (f != null) {
                    f.units.forEach { u ->
                        UnitRow(stringResource(R.string.food_unit_chip, u.name, FoodFormat.amount(u.grams), unitWord)) {
                            food.write { deleteUnit(u.id) }
                        }
                    }
                } else {
                    newUnits.forEachIndexed { i, (unit, grams) ->
                        UnitRow(stringResource(R.string.food_unit_chip, unit, FoodFormat.amount(grams), unitWord)) { newUnits.removeAt(i) }
                    }
                }
                TextButton(onClick = { addingUnit = true }) { Text(stringResource(R.string.food_add_unit)) }
            }
        }
        item(key = "save") {
            Button(
                onClick = {
                    val m = macros ?: return@Button
                    if (foodId == null) {
                        val units = newUnits.toList()
                        food.writeThen({ addCustomFood(name, brand, digits.ifEmpty { null }?.let { Gtin.parseTyped(it)?.digits ?: it }, m, liquid, units) }) { onSaved(it) }
                    } else {
                        food.write { updateCustomFood(foodId, name, brand, m, liquid) }
                        onSaved(foodId)
                    }
                },
                enabled = canSave,
                modifier = Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touchTarget),
            ) { Text(stringResource(R.string.food_save)) }
        }
        if (fromLookup) item(key = "attribution") { Secondary(stringResource(R.string.food_attribution_off)) }
    }

    if (addingUnit) {
        UnitDialog(
            gramUnit = unitWord,
            onConfirm = { unit, grams ->
                if (foodId != null) food.write { addUnit(foodId, unit, grams) } else newUnits.add(unit to grams)
                addingUnit = false
            },
            onDismiss = { addingUnit = false },
        )
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String, number: Boolean = false, capital: Boolean = false) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text,
            capitalization = if (capital) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun UnitRow(text: String, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.food_remove)) }
    }
}
