package fitness.food.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import fitness.food.R
import fitness.food.data.RecipeLine
import fitness.food.logic.Ingredient
import fitness.food.logic.Recipes
import fitness.ui.ConfirmDialog
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.FitnessSpacing
import fitness.ui.NavRow
import fitness.ui.Secondary
import fitness.ui.TextInputDialog

/** Saved meals: a whole plate logged in one tap (spec). */
@Composable
internal fun SavedMealsScreen(bottomInset: Dp, onBack: () -> Unit, onOpen: (Long) -> Unit) {
    val food = LocalFood.current
    val meals by food.repository.savedMeals.collectAsState(initial = null)
    var creating by remember { mutableStateOf(false) }
    FitnessScreen(
        title = stringResource(R.string.food_saved_meals),
        bottomInset = bottomInset,
        onBack = onBack,
        actions = {
            IconButton(onClick = { creating = true }) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.food_new_meal)) }
        },
    ) {
        val list = meals.orEmpty()
        if (meals != null && list.isEmpty()) item(key = "empty") { Secondary(stringResource(R.string.food_meals_empty)) }
        items(list, key = { it.id }) { meal ->
            NavRow(
                title = meal.name,
                subtitle = if (meal.items.isEmpty()) {
                    stringResource(R.string.food_meal_no_items)
                } else {
                    stringResource(R.string.food_meal_summary, meal.items.joinToString { it.name }, macroLine(meal.total))
                },
                onClick = { onOpen(meal.id) },
            )
        }
    }
    if (creating) {
        TextInputDialog(
            title = stringResource(R.string.food_new_meal),
            initial = "",
            label = stringResource(R.string.food_meal_name),
            onConfirm = { name ->
                creating = false
                food.writeThen({ createMeal(name) }) { onOpen(it) }
            },
            onDismiss = { creating = false },
        )
    }
}

@Composable
internal fun SavedMealScreen(
    bottomInset: Dp,
    mealId: Long,
    onBack: () -> Unit,
    onAddItem: () -> Unit,
    onOpenItem: (Long) -> Unit,
) {
    val food = LocalFood.current
    val meals by food.repository.savedMeals.collectAsState(initial = null)
    val meal = meals?.firstOrNull { it.id == mealId }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    FitnessScreen(
        title = meal?.name.orEmpty(),
        bottomInset = bottomInset,
        onBack = onBack,
        actions = {
            IconButton(onClick = { renaming = true }) { Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.food_rename)) }
            IconButton(onClick = { deleting = true }) { Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.food_delete)) }
        },
    ) {
        if (meal == null) return@FitnessScreen
        item(key = "total") {
            FitnessCard {
                Text(macroLine(meal.total), style = MaterialTheme.typography.titleMedium)
                Secondary(stringResource(R.string.food_carbs_fat_line, FoodFormat.grams(meal.total.carbsG), FoodFormat.grams(meal.total.fatG)))
            }
        }
        items(meal.items, key = { it.id }) { item ->
            FitnessCard(onClick = { onOpenItem(item.id) }) {
                Text(item.name, style = MaterialTheme.typography.bodyLarge)
                Secondary(stringResource(R.string.food_row_last, portionText(item.portion, item.isLiquid), macroLine(item.macros)))
                if (item.excluded) Secondary(stringResource(R.string.food_excluded_note))
            }
        }
        item(key = "add") {
            FilledTonalButton(onClick = onAddItem) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(FitnessSpacing.space8))
                Text(stringResource(R.string.food_add))
            }
        }
    }
    if (renaming && meal != null) {
        TextInputDialog(
            title = stringResource(R.string.food_rename),
            initial = meal.name,
            label = stringResource(R.string.food_meal_name),
            onConfirm = {
                food.write { renameMeal(mealId, it) }
                renaming = false
            },
            onDismiss = { renaming = false },
        )
    }
    if (deleting && meal != null) {
        ConfirmDialog(
            text = stringResource(R.string.food_delete_meal_text, meal.name),
            confirmLabel = stringResource(R.string.food_delete),
            onConfirm = {
                food.write { deleteMeal(mealId) }
                deleting = false
                onBack()
            },
            onDismiss = { deleting = false },
        )
    }
}

/** The user's recipes. */
@Composable
internal fun RecipesScreen(bottomInset: Dp, onBack: () -> Unit, onOpen: (Long?) -> Unit) {
    val food = LocalFood.current
    val recipes by food.repository.recipes.collectAsState(initial = null)
    FitnessScreen(
        title = stringResource(R.string.food_recipes),
        bottomInset = bottomInset,
        onBack = onBack,
        actions = {
            IconButton(onClick = { onOpen(null) }) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.food_new_recipe)) }
        },
    ) {
        val list = recipes.orEmpty()
        if (recipes != null && list.isEmpty()) item(key = "empty") { Secondary(stringResource(R.string.food_recipes_empty)) }
        items(list, key = { it.id }) { recipe ->
            NavRow(title = recipe.name, subtitle = per100Line(recipe.per100, false), onClick = { onOpen(recipe.id) })
        }
    }
}

/**
 * A recipe (spec: "ingredients x grams, with per-portion values calculated"). The finished weight is optional:
 * weighing the pot after cooking makes the values per 100 g of the cooked dish right.
 */
@Composable
internal fun RecipeScreen(
    bottomInset: Dp,
    recipeId: Long?,
    onBack: () -> Unit,
    onAddIngredient: () -> Unit,
    onSaved: () -> Unit,
) {
    val food = LocalFood.current
    val draft = LocalMealsState.current.recipe
    var deleting by remember { mutableStateOf(false) }

    // Load the recipe into the draft once; coming back from picking an ingredient keeps what was there.
    LaunchedEffect(recipeId) {
        val key = recipeId ?: RecipeDraft.LOADED_NEW
        if (draft.loadedFor == key) return@LaunchedEffect
        draft.clear()
        draft.loadedFor = key
        if (recipeId == null) return@LaunchedEffect
        val recipe = food.repository.foodNow(recipeId) ?: return@LaunchedEffect
        draft.recipeId = recipeId
        draft.name = recipe.name
        draft.cookedWeight = recipe.cookedWeightG?.let(FoodFormat::amount).orEmpty()
        draft.portions = recipe.portions?.toString().orEmpty()
        food.repository.recipeLines(recipeId).forEach { line ->
            val ingredient = food.repository.foodNow(line.foodId) ?: return@forEach
            draft.lines.add(DraftLine(line.foodId, ingredient.name, ingredient.per100, FoodFormat.amount(line.grams)))
        }
    }

    val ingredients = draft.lines.map { Ingredient(it.per100, it.grams) }
    val cooked = FoodFormat.parse(draft.cookedWeight)?.takeIf { it > 0 }
    val portions = draft.portions.trim().toIntOrNull()?.takeIf { it > 0 }
    val per100 = Recipes.per100(ingredients, cooked)
    val portionGrams = portions?.let { Recipes.portionGrams(ingredients, it, cooked) }
    val canSave = draft.name.isNotBlank() && per100 != null && draft.lines.all { it.grams > 0 }

    FitnessScreen(
        title = stringResource(if (recipeId == null) R.string.food_new_recipe else R.string.food_edit_recipe),
        bottomInset = bottomInset,
        onBack = onBack,
        actions = {
            if (recipeId != null) {
                IconButton(onClick = { deleting = true }) { Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.food_delete)) }
            }
        },
    ) {
        item(key = "name") {
            OutlinedTextField(
                value = draft.name,
                onValueChange = { draft.name = it },
                label = { Text(stringResource(R.string.food_recipe_name)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item(key = "ingredients-title") { Text(stringResource(R.string.food_ingredients), style = MaterialTheme.typography.titleMedium) }
        itemsIndexed(draft.lines, key = { i, line -> "$i-${line.foodId}" }) { i, line ->
            Row(Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touchTarget), verticalAlignment = Alignment.CenterVertically) {
                Text(line.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                OutlinedTextField(
                    value = line.gramsText,
                    onValueChange = { draft.lines[i] = line.copy(gramsText = it) },
                    isError = line.grams <= 0,
                    suffix = { Text(stringResource(R.string.food_unit_g)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.width(FitnessSpacing.touchTarget * 2),
                )
                IconButton(onClick = { draft.lines.removeAt(i) }) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.food_remove)) }
            }
        }
        item(key = "add") {
            FilledTonalButton(onClick = onAddIngredient) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(FitnessSpacing.space8))
                Text(stringResource(R.string.food_add_ingredient))
            }
        }
        item(key = "weights") {
            FitnessCard {
                OutlinedTextField(
                    value = draft.cookedWeight,
                    onValueChange = { draft.cookedWeight = it },
                    label = { Text(stringResource(R.string.food_cooked_weight)) },
                    supportingText = { Text(stringResource(R.string.food_cooked_weight_help, FoodFormat.amount(Recipes.rawWeight(ingredients)))) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = draft.portions,
                    onValueChange = { draft.portions = it },
                    label = { Text(stringResource(R.string.food_portions)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (per100 != null) {
            item(key = "values") {
                FitnessCard {
                    Secondary(per100Line(per100, false))
                    if (portionGrams != null) {
                        Text(
                            stringResource(
                                R.string.food_per_portion,
                                FoodFormat.amount(Math.round(portionGrams).toDouble()),
                                macroLine(fitness.food.logic.Macros.forAmount(per100, portionGrams)),
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        }
        item(key = "save") {
            Button(
                onClick = {
                    val lines = draft.lines.map { RecipeLine(it.foodId, it.grams) }
                    val name = draft.name
                    val id = draft.recipeId
                    food.writeThen({ saveRecipe(id, name, lines, cooked, portions) }) {
                        draft.clear()
                        onSaved()
                    }
                },
                enabled = canSave,
                modifier = Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touchTarget),
            ) { Text(stringResource(R.string.food_save)) }
        }
    }
    if (deleting && recipeId != null) {
        ConfirmDialog(
            text = stringResource(R.string.food_delete_food_text, draft.name),
            confirmLabel = stringResource(R.string.food_delete),
            onConfirm = {
                food.write { hideFood(recipeId) }
                deleting = false
                draft.clear()
                onBack()
            },
            onDismiss = { deleting = false },
        )
    }
}
