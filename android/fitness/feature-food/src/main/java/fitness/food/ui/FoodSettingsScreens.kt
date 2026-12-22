package fitness.food.ui

import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import fitness.food.R
import fitness.ui.FitnessScreen
import fitness.ui.NavRow
import fitness.ui.Secondary
import fitness.ui.SectionTitle

/** Food settings: targets, saved meals, recipes, own foods, excluded foods, and where the data comes from. */
@Composable
internal fun FoodSettingsScreen(
    bottomInset: Dp,
    onBack: () -> Unit,
    onTargets: () -> Unit,
    onMeals: () -> Unit,
    onRecipes: () -> Unit,
    onMyFoods: () -> Unit,
    onExcluded: () -> Unit,
    onAi: () -> Unit,
) {
    val food = LocalFood.current
    val settings by food.repository.settings.collectAsState(initial = null)
    val targets = settings?.targets
    FitnessScreen(title = stringResource(R.string.food_settings_title), bottomInset = bottomInset, onBack = onBack) {
        item(key = "targets") {
            NavRow(
                title = stringResource(R.string.food_targets_title),
                subtitle = targets?.let {
                    stringResource(R.string.food_targets_summary, FoodFormat.kcal(it.kcal.toDouble()), it.proteinG.toString())
                } ?: stringResource(R.string.food_targets_not_set),
                onClick = onTargets,
            )
        }
        item(key = "meals") { NavRow(title = stringResource(R.string.food_saved_meals), onClick = onMeals) }
        item(key = "recipes") { NavRow(title = stringResource(R.string.food_recipes), onClick = onRecipes) }
        item(key = "foods") { NavRow(title = stringResource(R.string.food_my_foods), onClick = onMyFoods) }
        item(key = "excluded") {
            NavRow(title = stringResource(R.string.food_excluded), subtitle = stringResource(R.string.food_excluded_help), onClick = onExcluded)
        }
        item(key = "ai") {
            NavRow(title = stringResource(R.string.food_settings_ai), subtitle = stringResource(R.string.food_settings_ai_note), onClick = onAi)
        }
        item(key = "data-title") { SectionTitle(stringResource(R.string.food_data_title)) }
        item(key = "data") { Secondary(stringResource(R.string.food_data_text)) }
        item(key = "usda") { Secondary(stringResource(R.string.food_attribution_usda)) }
        item(key = "off") { Secondary(stringResource(R.string.food_attribution_off)) }
    }
}

/** The user's own foods. */
@Composable
internal fun MyFoodsScreen(bottomInset: Dp, onBack: () -> Unit, onOpen: (Long) -> Unit, onNew: () -> Unit) {
    val food = LocalFood.current
    val foods by food.repository.customFoods.collectAsState(initial = null)
    FitnessScreen(
        title = stringResource(R.string.food_my_foods),
        bottomInset = bottomInset,
        onBack = onBack,
        actions = { IconButton(onClick = onNew) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.food_new_food)) } },
    ) {
        val list = foods.orEmpty()
        if (foods != null && list.isEmpty()) item(key = "empty") { Secondary(stringResource(R.string.food_my_foods_empty)) }
        items(list, key = { it.id }) { f ->
            NavRow(title = listOfNotNull(f.name, f.brand).joinToString(" · "), subtitle = per100Line(f.per100, f.isLiquid), onClick = { onOpen(f.id) })
        }
    }
}

/** Foods never suggested (spec: "Excluded foods list, set by the user, never suggested"). */
@Composable
internal fun ExcludedFoodsScreen(bottomInset: Dp, onBack: () -> Unit) {
    val food = LocalFood.current
    val excluded by food.repository.excludedFoods.collectAsState(initial = null)
    FitnessScreen(title = stringResource(R.string.food_excluded), bottomInset = bottomInset, onBack = onBack) {
        item(key = "help") { Secondary(stringResource(R.string.food_excluded_how)) }
        val list = excluded.orEmpty()
        if (excluded != null && list.isEmpty()) item(key = "empty") { Secondary(stringResource(R.string.food_excluded_empty)) }
        items(list, key = { it.id }) { f ->
            FoodRow(
                name = listOfNotNull(f.name, f.brand).joinToString(" · "),
                detail = per100Line(f.per100, f.isLiquid),
                onClick = {},
                trailing = {
                    TextButton(onClick = { food.write { setExcluded(f.id, false) } }) { Text(stringResource(R.string.food_unexclude_short)) }
                },
            )
        }
    }
}
