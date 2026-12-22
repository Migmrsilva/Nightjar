package fitness.food.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import fitness.food.R
import fitness.food.data.FoodSource
import fitness.food.logic.HandPortions
import fitness.food.logic.Macros
import fitness.food.logic.MealSlot
import fitness.food.logic.Portion
import fitness.food.model.Food
import fitness.food.model.FoodUnit
import fitness.ui.ConfirmDialog
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.FitnessSpacing
import fitness.ui.Secondary

/** Logging a food, planning it, or adding it to a saved meal or the recipe being edited. */
@Composable
internal fun NewAmountScreen(
    bottomInset: Dp,
    foodId: Long,
    target: FoodTarget,
    onBack: () -> Unit,
    onDone: () -> Unit,
    onEditFood: (Long) -> Unit,
) {
    val food = LocalFood.current
    val state = LocalMealsState.current
    val item by remember(foodId) { food.repository.food(foodId) }.collectAsState(initial = null)
    var initial by remember { mutableStateOf<Portion?>(null) }
    LaunchedEffect(foodId, item != null) {
        val current = item ?: return@LaunchedEffect
        if (initial == null) initial = food.repository.lastPortion(foodId) ?: defaultPortion(current)
    }
    val f = item
    val start = initial
    if (f == null || start == null) {
        FitnessScreen(title = "", bottomInset = bottomInset, onBack = onBack) {}
        return
    }
    var confirmDelete by remember { mutableStateOf(false) }
    AmountEditor(
        bottomInset = bottomInset,
        title = f.name,
        detail = listOfNotNull(f.brand, stringResource(f.source.labelRes())).joinToString(" · "),
        per100 = f.per100,
        isLiquid = f.isLiquid,
        units = f.units,
        initial = start,
        initialSlot = (target as? FoodTarget.Log)?.slot ?: (target as? FoodTarget.Plan)?.slot,
        saveLabel = stringResource(
            when (target) {
                is FoodTarget.Log -> R.string.food_log
                is FoodTarget.Plan -> R.string.food_plan_plan
                else -> R.string.food_add_short
            },
        ),
        onBack = onBack,
        onSave = { portion, slot ->
            when (target) {
                is FoodTarget.Log -> food.write { log(target.day, slot ?: target.slot, foodId, portion) }
                is FoodTarget.Plan -> food.write { plan.addFood(target.day, slot ?: target.slot, foodId, portion) }
                is FoodTarget.MealItem -> food.write { addMealItem(target.mealId, foodId, portion) }
                FoodTarget.Ingredient -> state.recipe.lines.add(DraftLine(foodId, f.name, f.per100, FoodFormat.amount(portion.grams)))
            }
            onDone()
        },
        onAddUnit = { name, grams -> food.write { addUnit(foodId, name, grams) } },
        actions = {
            FoodMenu(
                f,
                onToggleExcluded = { food.write { setExcluded(foodId, !f.excluded) } },
                onEdit = if (f.valuesEditable) ({ onEditFood(foodId) }) else null,
                onDelete = { confirmDelete = true },
            )
        },
        footer = {
            if (f.excluded) Secondary(stringResource(R.string.food_excluded_note))
            if (f.source == FoodSource.OPEN_FOOD_FACTS) Secondary(stringResource(R.string.food_attribution_off))
            if (f.source == FoodSource.NEVO) Secondary(stringResource(R.string.food_attribution_nevo))
            if (f.source == FoodSource.USDA) Secondary(stringResource(R.string.food_attribution_usda))
            if (f.units.any { it.name in HandPortions.NAMES }) Secondary(stringResource(R.string.food_hand_note))
        },
    )
    if (confirmDelete) {
        ConfirmDialog(
            text = stringResource(R.string.food_delete_food_text, f.name),
            confirmLabel = stringResource(R.string.food_delete),
            onConfirm = {
                food.write { hideFood(foodId) }
                confirmDelete = false
                onBack()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** Changing or deleting something already logged. Its values stay the ones it was logged with. */
@Composable
internal fun EntryScreen(bottomInset: Dp, entryId: Long, onBack: () -> Unit) {
    val food = LocalFood.current
    val entry by remember(entryId) { food.repository.entry(entryId) }.collectAsState(initial = null)
    var units by remember { mutableStateOf<List<FoodUnit>?>(null) }
    val e = entry
    LaunchedEffect(e?.foodId) {
        if (e != null && units == null) units = e.foodId?.let { food.repository.foodNow(it)?.units }.orEmpty()
    }
    val u = units
    if (e == null || u == null) {
        FitnessScreen(title = "", bottomInset = bottomInset, onBack = onBack) {}
        return
    }
    var confirmDelete by remember { mutableStateOf(false) }
    AmountEditor(
        bottomInset = bottomInset,
        title = e.name,
        detail = e.brand,
        per100 = e.per100,
        isLiquid = e.isLiquid,
        units = u,
        initial = e.portion,
        initialSlot = e.slot,
        saveLabel = stringResource(R.string.food_save),
        onBack = onBack,
        onSave = { portion, slot ->
            food.write {
                setPortion(entryId, portion)
                if (slot != null && slot != e.slot) moveEntry(entryId, slot)
            }
            onBack()
        },
        onAddUnit = e.foodId?.let { id -> { name: String, grams: Double -> food.write { addUnit(id, name, grams) } } },
        onDelete = { confirmDelete = true },
        footer = { if (e.isEstimate) Secondary(stringResource(R.string.food_estimate_note)) },
    )
    if (confirmDelete) {
        ConfirmDialog(
            text = stringResource(R.string.food_delete_entry_text, e.name),
            confirmLabel = stringResource(R.string.food_delete),
            onConfirm = {
                food.write { deleteEntry(entryId) }
                confirmDelete = false
                onBack()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** Changing the amount of one food in a saved meal, or taking it out. */
@Composable
internal fun MealItemScreen(bottomInset: Dp, mealId: Long, itemId: Long, onBack: () -> Unit) {
    val food = LocalFood.current
    val meals by food.repository.savedMeals.collectAsState(initial = null)
    val item = meals?.firstOrNull { it.id == mealId }?.items?.firstOrNull { it.id == itemId }
    var units by remember { mutableStateOf<List<FoodUnit>?>(null) }
    LaunchedEffect(item?.foodId) {
        if (item != null && units == null) units = food.repository.foodNow(item.foodId)?.units.orEmpty()
    }
    val u = units
    if (item == null || u == null) {
        FitnessScreen(title = "", bottomInset = bottomInset, onBack = onBack) {}
        return
    }
    AmountEditor(
        bottomInset = bottomInset,
        title = item.name,
        detail = item.brand,
        per100 = item.per100,
        isLiquid = item.isLiquid,
        units = u,
        initial = item.portion,
        initialSlot = null,
        saveLabel = stringResource(R.string.food_save),
        onBack = onBack,
        onSave = { portion, _ ->
            food.write { setMealItemPortion(itemId, portion) }
            onBack()
        },
        onAddUnit = { name, grams -> food.write { addUnit(item.foodId, name, grams) } },
        onDelete = {
            food.write { removeMealItem(itemId) }
            onBack()
        },
    )
}

/** Changing a planned item's amount or slot, or taking it off the plan (D-059). */
@Composable
internal fun PlanItemScreen(bottomInset: Dp, itemId: Long, onBack: () -> Unit) {
    val food = LocalFood.current
    val item by remember(itemId) { food.repository.plan.item(itemId) }.collectAsState(initial = null)
    val units = rememberUnits(item?.foodId)
    val i = item
    if (i == null || units == null) {
        FitnessScreen(title = "", bottomInset = bottomInset, onBack = onBack) {}
        return
    }
    AmountEditor(
        bottomInset = bottomInset,
        title = i.name,
        detail = i.brand,
        per100 = i.per100,
        isLiquid = i.isLiquid,
        units = units,
        initial = i.portion,
        initialSlot = i.slot,
        saveLabel = stringResource(R.string.food_save),
        onBack = onBack,
        onSave = { portion, slot ->
            food.write {
                plan.setPortion(itemId, portion)
                if (slot != null && slot != i.slot) plan.move(itemId, slot)
            }
            onBack()
        },
        onAddUnit = { name, grams -> food.write { addUnit(i.foodId, name, grams) } },
        onDelete = {
            food.write { plan.remove(itemId) }
            onBack()
        },
        footer = { if (i.batchId != null) Secondary(stringResource(R.string.food_plan_batch_item_note)) },
    )
}

/**
 * "Change amount" on today's screen (spec, from plan to log): logs the planned food at the amount typed, with the
 * values it was planned with, and the plan takes that amount.
 */
@Composable
internal fun PlanEatScreen(bottomInset: Dp, itemId: Long, onBack: () -> Unit) {
    val food = LocalFood.current
    val item by remember(itemId) { food.repository.plan.item(itemId) }.collectAsState(initial = null)
    val units = rememberUnits(item?.foodId)
    val i = item
    if (i == null || units == null) {
        FitnessScreen(title = "", bottomInset = bottomInset, onBack = onBack) {}
        return
    }
    AmountEditor(
        bottomInset = bottomInset,
        title = i.name,
        detail = i.brand,
        per100 = i.per100,
        isLiquid = i.isLiquid,
        units = units,
        initial = i.portion,
        initialSlot = null,
        saveLabel = stringResource(R.string.food_log),
        onBack = onBack,
        onSave = { portion, _ ->
            food.write { plan.eat(itemId, portion) }
            onBack()
        },
        onAddUnit = { name, grams -> food.write { addUnit(i.foodId, name, grams) } },
    )
}

/** The food's household units, read once; null until read. */
@Composable
private fun rememberUnits(foodId: Long?): List<FoodUnit>? {
    val food = LocalFood.current
    var units by remember { mutableStateOf<List<FoodUnit>?>(null) }
    LaunchedEffect(foodId) {
        if (foodId != null && units == null) units = food.repository.foodNow(foodId)?.units.orEmpty()
    }
    return units
}

/**
 * The amount a food starts at when it was never logged: one palm, medium piece, fist, thumb, handful, serving
 * or portion when it has one (HandPortions.defaultUnit), else 100 g.
 */
private fun defaultPortion(food: Food): Portion {
    val name = HandPortions.defaultUnit(food.units.map { it.name })
    val unit = food.units.firstOrNull { it.name == name }
    return if (unit != null) Portion.ofUnit(unit.name, unit.grams, 1.0) else Portion(100.0)
}

/**
 * Amount entry (spec, logging flow steps 2 and 3): grams by default, or a household unit with its stored
 * weight, and the calories, protein, carbs and fat worked out from the values per 100 g as the user types.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AmountEditor(
    bottomInset: Dp,
    title: String,
    detail: String?,
    per100: Macros,
    isLiquid: Boolean,
    units: List<FoodUnit>,
    initial: Portion,
    initialSlot: MealSlot?,
    saveLabel: String,
    onBack: () -> Unit,
    onSave: (Portion, MealSlot?) -> Unit,
    onAddUnit: ((String, Double) -> Unit)?,
    onDelete: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    footer: @Composable () -> Unit = {},
) {
    val startUnit = units.firstOrNull { it.name == initial.unitName }
    var unitName by rememberSaveable { mutableStateOf(startUnit?.name) }
    var amountText by rememberSaveable {
        mutableStateOf(FoodFormat.amount(if (startUnit != null) initial.unitCount ?: 1.0 else initial.grams))
    }
    var slot by rememberSaveable { mutableStateOf(initialSlot) }
    var addingUnit by remember { mutableStateOf(false) }
    val unit = units.firstOrNull { it.name == unitName }
    val amount = FoodFormat.parse(amountText)
    val portion = amount?.takeIf { it > 0 }?.let { if (unit != null) Portion.ofUnit(unit.name, unit.grams, it) else Portion(it) }
    val macros = Macros.forAmount(per100, portion?.grams ?: 0.0)
    val gramUnit = stringResource(if (isLiquid) R.string.food_unit_ml else R.string.food_unit_g)

    FitnessScreen(title = title, bottomInset = bottomInset, onBack = onBack, actions = actions) {
        if (!detail.isNullOrBlank()) item(key = "detail") { Secondary(detail) }
        item(key = "amount") {
            FitnessCard {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                    FilterChip(
                        selected = unit == null,
                        onClick = {
                            if (unit != null) amountText = portion?.let { FoodFormat.amount(it.grams) } ?: ""
                            unitName = null
                        },
                        label = { Text(gramUnit) },
                    )
                    units.forEach { u ->
                        FilterChip(
                            selected = u.name == unitName,
                            onClick = {
                                if (u.name != unitName) amountText = "1"
                                unitName = u.name
                            },
                            label = { Text(stringResource(R.string.food_unit_chip, u.name, FoodFormat.amount(u.grams), gramUnit)) },
                        )
                    }
                    if (onAddUnit != null) {
                        FilterChip(
                            selected = false,
                            onClick = { addingUnit = true },
                            label = { Text(stringResource(R.string.food_add_unit)) },
                            leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null) },
                        )
                    }
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text(unit?.name ?: gramUnit) },
                    suffix = if (unit != null && portion != null) ({ Text("= ${FoodFormat.amount(portion.grams)} $gramUnit") }) else null,
                    singleLine = true,
                    isError = amountText.isNotBlank() && portion == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item(key = "macros") {
            FitnessCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    BigValue(FoodFormat.kcal(macros.kcal), stringResource(R.string.food_unit_kcal))
                    BigValue(FoodFormat.gramsFine(macros.proteinG), stringResource(R.string.food_protein_short))
                    BigValue(FoodFormat.gramsFine(macros.carbsG), stringResource(R.string.food_carbs_short))
                    BigValue(FoodFormat.gramsFine(macros.fatG), stringResource(R.string.food_fat_short))
                }
                Secondary(per100Line(per100, isLiquid))
            }
        }
        if (initialSlot != null) {
            item(key = "slot") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                    MealSlot.entries.forEach { s ->
                        FilterChip(selected = s == slot, onClick = { slot = s }, label = { Text(stringResource(s.labelRes())) })
                    }
                }
            }
        }
        item(key = "save") {
            Column(verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                Button(
                    onClick = { portion?.let { onSave(it, slot) } },
                    enabled = portion != null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touchTarget),
                ) { Text(saveLabel) }
                if (onDelete != null) {
                    OutlinedButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.food_remove), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        item(key = "footer") { Column(verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space4)) { footer() } }
    }

    if (addingUnit && onAddUnit != null) {
        UnitDialog(
            gramUnit = gramUnit,
            onConfirm = { name, grams ->
                onAddUnit(name, grams)
                unitName = name
                amountText = "1"
                addingUnit = false
            },
            onDismiss = { addingUnit = false },
        )
    }
}

@Composable
private fun BigValue(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.headlineSmall)
        Secondary(label)
    }
}

/** A new household unit: its name and what one weighs ("egg", 60 g). */
@Composable
internal fun UnitDialog(gramUnit: String, onConfirm: (String, Double) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var grams by rememberSaveable { mutableStateOf("") }
    val weight = FoodFormat.parse(grams)?.takeIf { it > 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.food_add_unit_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.food_unit_name)) },
                    placeholder = { Text(stringResource(R.string.food_unit_name_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = grams,
                    onValueChange = { grams = it },
                    label = { Text(stringResource(R.string.food_unit_weight, gramUnit)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { weight?.let { onConfirm(name.trim(), it) } }, enabled = name.isNotBlank() && weight != null) {
                Text(stringResource(R.string.food_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.food_cancel)) } },
    )
}

/** Never suggest, edit (own foods only), delete. */
@Composable
private fun FoodMenu(food: Food, onToggleExcluded: () -> Unit, onEdit: (() -> Unit)?, onDelete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.food_more)) }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        DropdownMenuItem(
            text = { Text(stringResource(if (food.excluded) R.string.food_unexclude else R.string.food_exclude)) },
            onClick = {
                open = false
                onToggleExcluded()
            },
        )
        if (onEdit != null) {
            DropdownMenuItem(text = { Text(stringResource(R.string.food_edit_food)) }, onClick = {
                open = false
                onEdit()
            })
        }
        DropdownMenuItem(text = { Text(stringResource(R.string.food_delete_food)) }, onClick = {
            open = false
            onDelete()
        })
    }
}
