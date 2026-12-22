package fitness.food.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.Dp
import fitness.food.R
import fitness.food.data.FoodRepository
import fitness.food.logic.Macros
import fitness.food.logic.MealPlan
import fitness.food.logic.MealSlot
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.FitnessSpacing
import fitness.ui.NavRow
import fitness.ui.Secondary
import fitness.ui.Stepper
import java.time.LocalDate

/**
 * "Cook a recipe" (spec, batch cooking; D-059): pick a recipe, set how many portions to cook (its own count to
 * start with), the day it is cooked, and a meal for as many portions as wanted. The rest stay on the batch,
 * frozen, for a later week.
 */
@Composable
internal fun CookScreen(bottomInset: Dp, onBack: () -> Unit) {
    var recipeId by rememberSaveable { mutableStateOf<Long?>(null) }
    val id = recipeId
    if (id == null) {
        RecipePicker(bottomInset, onBack, onPick = { recipeId = it })
    } else {
        CookRecipe(bottomInset, id, onBack = { recipeId = null }, onDone = onBack)
    }
}

@Composable
private fun RecipePicker(bottomInset: Dp, onBack: () -> Unit, onPick: (Long) -> Unit) {
    val food = LocalFood.current
    val recipes by food.repository.recipes.collectAsState(initial = null)
    FitnessScreen(title = stringResource(R.string.food_plan_cook), bottomInset = bottomInset, onBack = onBack) {
        item(key = "how") { Secondary(stringResource(R.string.food_plan_cook_text)) }
        val list = recipes
        if (list != null && list.isEmpty()) item(key = "none") { Secondary(stringResource(R.string.food_plan_cook_none)) }
        items(list.orEmpty(), key = { it.id }) { recipe ->
            val portions = recipe.portions
            NavRow(
                title = recipe.name,
                subtitle = if (portions != null && portions > 0) {
                    stringResource(R.string.food_plan_cook_makes, portions)
                } else {
                    stringResource(R.string.food_plan_cook_no_portions)
                },
                onClick = { if (portions != null && portions > 0) onPick(recipe.id) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CookRecipe(bottomInset: Dp, recipeId: Long, onBack: () -> Unit, onDone: () -> Unit) {
    val food = LocalFood.current
    val state = LocalMealsState.current
    val today = food.repository.today()
    val recipe by remember(recipeId) { food.repository.food(recipeId) }.collectAsState(initial = null)
    val r = recipe
    val portionGrams = r?.units?.firstOrNull { it.name == FoodRepository.PORTION_UNIT }?.grams
    if (r == null || portionGrams == null) {
        FitnessScreen(title = r?.name.orEmpty(), bottomInset = bottomInset, onBack = onBack) {}
        return
    }
    var portions by rememberSaveable { mutableStateOf(r.portions ?: 1) }
    var cookDay by rememberSaveable {
        mutableStateOf(state.planDay.takeIf { MealPlan.canCopyTo(it, today) } ?: today)
    }
    val picked = remember { mutableStateListOf<Pair<LocalDate, MealSlot>>() }
    val days = (0L until SLOT_DAYS).map { cookDay.plusDays(it) }.filter { MealPlan.canPlan(it, today) }

    FitnessScreen(title = r.name, bottomInset = bottomInset, onBack = onBack) {
        item(key = "portions") {
            FitnessCard {
                Stepper(
                    label = stringResource(R.string.food_plan_cook_portions),
                    value = portions.toString(),
                    onMinus = {
                        portions -= 1
                        while (picked.size > portions) picked.removeAt(picked.lastIndex)
                    },
                    onPlus = { portions += 1 },
                    minusEnabled = portions > 1,
                    plusEnabled = portions < MAX_PORTIONS,
                )
                Secondary(
                    stringResource(
                        R.string.food_plan_cook_portion,
                        FoodFormat.grams(portionGrams),
                        macroLine(Macros.forAmount(r.per100, portionGrams)),
                    ),
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.food_plan_cook_day), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = { cookDay = cookDay.minusDays(1) }, enabled = MealPlan.canCopyTo(cookDay.minusDays(1), today)) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.food_day_previous))
                    }
                    Text(dayLabel(cookDay, today), style = MaterialTheme.typography.titleSmall)
                    IconButton(onClick = { cookDay = cookDay.plusDays(1) }, enabled = MealPlan.canPlan(cookDay.plusDays(1), today)) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.food_day_next))
                    }
                }
            }
        }
        item(key = "slots-title") {
            Column(verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space4)) {
                Text(stringResource(R.string.food_plan_cook_slots), style = MaterialTheme.typography.titleMedium)
                Secondary(stringResource(R.string.food_plan_cook_summary, picked.size, portions, portions - picked.size))
            }
        }
        items(days, key = { "day-$it" }) { day ->
            FitnessCard {
                Text(planDayTitle(day, today), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                    MealSlot.entries.forEach { slot ->
                        val key = day to slot
                        val on = key in picked
                        FilterChip(
                            selected = on,
                            enabled = on || picked.size < portions,
                            onClick = { if (on) picked -= key else picked += key },
                            label = { Text(stringResource(slot.labelRes())) },
                        )
                    }
                }
            }
        }
        item(key = "cook") {
            Button(
                onClick = {
                    val slots = picked.sortedWith(compareBy({ it.first }, { it.second.ordinal }))
                    food.write { plan.cook(recipeId, portions, cookDay, slots) }
                    onDone()
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touchTarget),
            ) { Text(stringResource(R.string.food_plan_cook_save)) }
        }
    }
}

/** Days offered for the portions: two weeks from the day it is cooked, as far as can be planned. */
private const val SLOT_DAYS = 14L
private const val MAX_PORTIONS = 40
