package fitness.food.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import fitness.food.R
import fitness.food.data.SearchIndex
import fitness.food.data.SearchRow
import fitness.food.logic.FoodSearch
import fitness.food.logic.Macros
import fitness.food.model.RecentFood
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.FitnessSpacing
import fitness.ui.Secondary
import fitness.ui.SectionTitle

/**
 * Picking a food (spec, logging flow step 1): search with logged foods first, barcode, saved meals, recent
 * foods and, for a meal slot, a photo. The food then goes to [target]: a meal slot, a slot of the meal plan
 * (which also lists the recipes, D-059), a saved meal or the recipe being edited.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AddFoodScreen(
    bottomInset: Dp,
    target: FoodTarget,
    onBack: () -> Unit,
    onPickFood: (Long) -> Unit,
    onScan: () -> Unit,
    onPhoto: () -> Unit,
    onNewFood: () -> Unit,
    onNewRecipe: () -> Unit,
    onMealLogged: () -> Unit,
    /** A food name to search for at once: the name the AI gave a food in a photo. */
    initialQuery: String = "",
) {
    val food = LocalFood.current
    val repo = food.repository
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    val index by repo.searchIndex.collectAsState(initial = SearchIndex(emptyList(), emptyMap()))
    val recent by remember { repo.recentFoods() }.collectAsState(initial = null)
    val meals by repo.savedMeals.collectAsState(initial = emptyList())
    val recipes by repo.recipes.collectAsState(initial = emptyList())
    val results = remember(index, query) {
        FoodSearch.rank(index.prepared, query, index.uses).mapNotNull { index.row(it.id) }
    }
    val title = when (target) {
        is FoodTarget.Log -> stringResource(R.string.food_add_to, stringResource(target.slot.labelRes()))
        is FoodTarget.Plan -> stringResource(R.string.food_plan_add_to, stringResource(target.slot.labelRes()), dayLabel(target.day, repo.today()))
        is FoodTarget.MealItem -> stringResource(R.string.food_add_to_meal)
        FoodTarget.Ingredient -> stringResource(R.string.food_add_ingredient)
    }

    FitnessScreen(title = title, bottomInset = bottomInset, onBack = onBack) {
        item(key = "search") {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.food_search_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.food_clear)) }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item(key = "actions") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                FilledTonalButton(onClick = onScan) {
                    Icon(Icons.Filled.QrCodeScanner, contentDescription = null)
                    Spacer(Modifier.width(FitnessSpacing.space8))
                    Text(stringResource(R.string.food_scan))
                }
                // The photo flow logs into a meal slot only: an estimate cannot go into a saved meal or recipe.
                if (target is FoodTarget.Log) {
                    FilledTonalButton(onClick = onPhoto) {
                        Icon(Icons.Filled.PhotoCamera, contentDescription = null)
                        Spacer(Modifier.width(FitnessSpacing.space8))
                        Text(stringResource(R.string.food_photo))
                    }
                }
                OutlinedButton(onClick = onNewFood) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(FitnessSpacing.space8))
                    Text(stringResource(R.string.food_new_food))
                }
                if (target != FoodTarget.Ingredient) {
                    OutlinedButton(onClick = onNewRecipe) {
                        Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null)
                        Spacer(Modifier.width(FitnessSpacing.space8))
                        Text(stringResource(R.string.food_recipe))
                    }
                }
            }
        }
        if (query.isBlank()) {
            if ((target is FoodTarget.Log || target is FoodTarget.Plan) && meals.any { it.items.isNotEmpty() }) {
                item(key = "meals-title") { SectionTitle(stringResource(R.string.food_saved_meals)) }
                items(meals.filter { it.items.isNotEmpty() }, key = { "meal-${it.id}" }) { meal ->
                    FitnessCard(onClick = {
                        when (target) {
                            is FoodTarget.Log -> food.writeThen({ logMeal(meal.id, target.day, target.slot) }) { onMealLogged() }
                            is FoodTarget.Plan -> food.writeThen({ plan.addMeal(meal.id, target.day, target.slot) }) { onMealLogged() }
                            else -> Unit
                        }
                    }) {
                        Text(meal.name, style = MaterialTheme.typography.bodyLarge)
                        Secondary(
                            stringResource(R.string.food_meal_summary, meal.items.joinToString { it.name }, macroLine(meal.total)),
                            maxLines = 2,
                        )
                    }
                }
            }
            val recentFoods = recent?.recent.orEmpty()
            val recentIds = recentFoods.map { it.food.id }.toSet()
            val frequent = recent?.frequent.orEmpty().filter { it.food.id !in recentIds }
            if (recentFoods.isNotEmpty()) {
                item(key = "recent-title") { SectionTitle(stringResource(R.string.food_recent)) }
                items(recentFoods, key = { "recent-${it.food.id}" }) { RecentRow(it) { onPickFood(it.food.id) } }
            }
            if (frequent.isNotEmpty()) {
                item(key = "frequent-title") { SectionTitle(stringResource(R.string.food_frequent)) }
                items(frequent, key = { "frequent-${it.food.id}" }) { RecentRow(it) { onPickFood(it.food.id) } }
            }
            // Planning works from recipes too (spec, Phase 9), so they are a tap away rather than a search.
            if (target is FoodTarget.Plan && recipes.isNotEmpty()) {
                item(key = "recipes-title") { SectionTitle(stringResource(R.string.food_recipes)) }
                items(recipes, key = { "recipe-${it.id}" }) { recipe ->
                    FoodRow(name = recipe.name, detail = per100Line(recipe.per100, recipe.isLiquid), onClick = { onPickFood(recipe.id) })
                }
            }
            if (recentFoods.isEmpty() && meals.isEmpty() && recent != null) {
                item(key = "empty") { Secondary(stringResource(R.string.food_add_empty)) }
            }
        } else {
            if (results.isEmpty()) {
                item(key = "none") {
                    Column(verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                        Secondary(stringResource(R.string.food_search_none))
                    }
                }
            }
            items(results, key = { "food-${it.id}" }) { row -> SearchResultRow(row) { onPickFood(row.id) } }
        }
    }
}

@Composable
private fun SearchResultRow(row: SearchRow, onClick: () -> Unit) {
    FoodRow(
        name = row.name,
        detail = listOfNotNull(
            row.brand,
            stringResource(
                if (row.isLiquid) R.string.food_row_per_100ml else R.string.food_row_per_100g,
                FoodFormat.kcal(row.kcal100),
                FoodFormat.gramsFine(row.protein100),
            ),
        ).joinToString(" · "),
        onClick = onClick,
    )
}

@Composable
private fun RecentRow(recent: RecentFood, onClick: () -> Unit) {
    val portion = recent.lastPortion
    val detail = if (portion != null) {
        stringResource(
            R.string.food_row_last,
            portionText(portion, recent.food.isLiquid),
            macroLine(Macros.forAmount(recent.food.per100, portion.grams)),
        )
    } else {
        per100Line(recent.food.per100, recent.food.isLiquid)
    }
    FoodRow(name = listOfNotNull(recent.food.name, recent.food.brand).joinToString(" · "), detail = detail, onClick = onClick)
}

@Composable
internal fun FoodRow(name: String, detail: String, onClick: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = FitnessSpacing.touchTarget)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Secondary(detail, maxLines = 2)
        }
        trailing()
    }
}
