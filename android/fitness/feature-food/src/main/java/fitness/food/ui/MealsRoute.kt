package fitness.food.ui

import android.net.Uri
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import fitness.ai.ui.AiSettingsContent
import fitness.daylog.FluidLog
import fitness.daylog.ProfileHints
import fitness.food.logic.Macros
import fitness.food.logic.MealPlan
import fitness.food.logic.MealSlot
import fitness.food.off.FoodDraft
import fitness.ui.FitnessScreen
import kotlinx.coroutines.CoroutineScope
import java.time.LocalDate

/** Where a chosen food goes: a meal slot of a day, a slot of the meal plan, a saved meal, or the recipe being edited. */
internal sealed interface FoodTarget {
    fun encode(): String

    data class Log(val day: LocalDate, val slot: MealSlot) : FoodTarget {
        override fun encode() = "log:$day:${slot.key}"
    }

    /** A slot of a planned day (D-059). */
    data class Plan(val day: LocalDate, val slot: MealSlot) : FoodTarget {
        override fun encode() = "plan:$day:${slot.key}"
    }

    data class MealItem(val mealId: Long) : FoodTarget {
        override fun encode() = "meal:$mealId"
    }

    data object Ingredient : FoodTarget {
        override fun encode() = "ingredient"
    }

    companion object {
        fun decode(value: String?): FoodTarget? {
            val parts = value?.split(':') ?: return null
            return when (parts.firstOrNull()) {
                "log" -> if (parts.size == 3) runCatching { Log(LocalDate.parse(parts[1]), MealSlot.fromKey(parts[2])) }.getOrNull() else null
                "plan" -> if (parts.size == 3) runCatching { Plan(LocalDate.parse(parts[1]), MealSlot.fromKey(parts[2])) }.getOrNull() else null
                "meal" -> parts.getOrNull(1)?.toLongOrNull()?.let { MealItem(it) }
                "ingredient" -> Ingredient
                else -> null
            }
        }
    }
}

/** One ingredient line of the recipe being edited, with what it needs for the preview; grams as typed. */
internal data class DraftLine(val foodId: Long, val name: String, val per100: Macros, val gramsText: String) {
    val grams: Double get() = FoodFormat.parse(gramsText)?.takeIf { it > 0 } ?: 0.0
}

/**
 * The recipe being edited. It lives as long as the Meals tab, so picking an ingredient (search, then amount)
 * comes back to the same draft.
 */
internal class RecipeDraft {
    var recipeId by mutableStateOf<Long?>(null)
    var name by mutableStateOf("")
    var cookedWeight by mutableStateOf("")
    var portions by mutableStateOf("")
    val lines = mutableStateListOf<DraftLine>()

    /** True once something was loaded or typed, so opening the editor again does not reload over it. */
    var loadedFor by mutableStateOf<Long?>(LOADED_NOTHING)

    fun clear() {
        recipeId = null
        name = ""
        cookedWeight = ""
        portions = ""
        lines.clear()
        loadedFor = LOADED_NOTHING
    }

    companion object {
        const val LOADED_NOTHING = -1L
        const val LOADED_NEW = 0L
    }
}

/**
 * State that outlives the screens of the Meals tab: the day shown, the recipe draft, a food draft to complete
 * and the food photo being worked through. [scope] lives as long as the tab, so the AI keeps reading a photo
 * while the user looks elsewhere in Meals.
 */
internal class MealsState(today: LocalDate, val scope: CoroutineScope) {
    var day by mutableStateOf(today)

    /** The meal plan's week (its Monday) and day, kept while the user picks foods for it. */
    var planWeek by mutableStateOf(MealPlan.weekStart(today))
    var planDay by mutableStateOf(today)
    val recipe = RecipeDraft()

    /** Values from a barcode lookup for the new-food form to start from. */
    var foodDraft by mutableStateOf<FoodDraft?>(null)

    /** The food photo flow in progress (D-047). */
    var photo: PhotoSession? = null

    /** The last drink added on the home screen and its day, which Undo takes off again (D-060). */
    var lastFluid by mutableStateOf<Pair<LocalDate, Int>?>(null)
}

internal val LocalFood = staticCompositionLocalOf<FoodActions> { error("No FoodActions") }
internal val LocalMealsState = staticCompositionLocalOf<MealsState> { error("No MealsState") }

private object Routes {
    const val HOME = "home"
    const val ADD = "add/{target}?q={q}"
    const val AMOUNT = "amount/{foodId}/{target}"
    const val ENTRY = "entry/{entryId}"
    const val MEAL_ITEM = "mealitem/{mealId}/{itemId}"
    const val SCAN = "scan/{target}"
    const val FOOD = "food?id={id}&barcode={barcode}&target={target}"
    const val MEALS = "meals"
    const val MEAL = "meal/{id}"
    const val RECIPES = "recipes"
    const val RECIPE = "recipe?id={id}"
    const val TARGETS = "targets"
    const val SETTINGS = "settings"
    const val EXCLUDED = "excluded"
    const val MY_FOODS = "myfoods"
    const val PHOTO = "photo/{target}"
    const val AI = "ai"
    const val PLAN = "plan"
    const val PLAN_ITEM = "planitem/{itemId}"
    const val PLAN_EAT = "planeat/{itemId}"
    const val SHOPPING = "shopping"
    const val COOK = "cook"

    fun add(target: FoodTarget, query: String? = null) =
        "add/${Uri.encode(target.encode())}" + (query?.let { "?q=${Uri.encode(it)}" } ?: "")
    fun photo(target: FoodTarget.Log) = "photo/${Uri.encode(target.encode())}"
    fun amount(foodId: Long, target: FoodTarget) = "amount/$foodId/${Uri.encode(target.encode())}"
    fun entry(id: Long) = "entry/$id"
    fun mealItem(mealId: Long, itemId: Long) = "mealitem/$mealId/$itemId"
    fun scan(target: FoodTarget) = "scan/${Uri.encode(target.encode())}"
    fun food(id: Long? = null, barcode: String? = null, target: FoodTarget? = null) = buildString {
        append("food?id=${id ?: -1}")
        if (barcode != null) append("&barcode=${Uri.encode(barcode)}")
        if (target != null) append("&target=${Uri.encode(target.encode())}")
    }
    fun meal(id: Long) = "meal/$id"
    fun recipe(id: Long?) = "recipe?id=${id ?: -1}"
    fun planItem(id: Long) = "planitem/$id"
    fun planEat(id: Long) = "planeat/$id"
}

private fun longArg(name: String, default: Long? = null) = navArgument(name) {
    type = NavType.LongType
    if (default != null) defaultValue = default
}

private fun stringArg(name: String) = navArgument(name) {
    type = NavType.StringType
    nullable = true
    defaultValue = null
}

private fun NavBackStackEntry.target(): FoodTarget? = FoodTarget.decode(arguments?.getString("target"))

/**
 * The Meals tab: everything food, behind one composable the app-side host places in NOOP's navigation.
 * [bottomInset] is the height of NOOP's floating bottom bar (docs/DECISIONS.md, D-019). [profileHints] offers
 * the strap app's body stats when targets are first set up; without it the form starts empty. [fluids] is the strap
 * app's hydration log, shown on the home screen for today (D-060), and [onOpenFluids] opens the strap app's own
 * Hydration screen; without [fluids] the card is not shown.
 */
@Composable
fun MealsRoute(
    bottomInset: Dp,
    profileHints: ProfileHints? = null,
    fluids: FluidLog? = null,
    onOpenFluids: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val food = remember { FoodGraph.actions(context) }
    LaunchedEffect(Unit) { FoodGraph.ensureEverydayFoods(context) }
    val scope = rememberCoroutineScope()
    val state = remember { MealsState(food.repository.today(), scope) }
    val nav = rememberNavController()
    val fade = tween<Float>(durationMillis = 240)

    /**
     * After a food is chosen for [target]: log it, add it to the meal, or put it in the recipe. A food matched
     * for the photo flow goes back to the photo, with that food ticked off.
     */
    fun chosen(target: FoodTarget) {
        val photo = state.photo
        val matched = photo?.matching
        if (target is FoodTarget.Log && photo != null && matched != null && photo.target == target) {
            photo.update(matched) { it.copy(done = PhotoDone.LOGGED) }
            photo.matching = null
            if (nav.popBackStack(Routes.PHOTO, inclusive = false)) return
        }
        when (target) {
            is FoodTarget.Log -> nav.popBackStack(Routes.HOME, inclusive = false)
            is FoodTarget.Plan -> nav.popBackStack(Routes.PLAN, inclusive = false)
            is FoodTarget.MealItem -> nav.popBackStack(Routes.MEAL, inclusive = false)
            FoodTarget.Ingredient -> nav.popBackStack(Routes.RECIPE, inclusive = false)
        }
    }

    CompositionLocalProvider(LocalFood provides food, LocalMealsState provides state) {
        NavHost(
            navController = nav,
            startDestination = Routes.HOME,
            modifier = modifier,
            enterTransition = { fadeIn(fade) },
            exitTransition = { fadeOut(fade) },
            popEnterTransition = { fadeIn(fade) },
            popExitTransition = { fadeOut(fade) },
        ) {
            composable(Routes.HOME) {
                MealsHomeScreen(
                    bottomInset = bottomInset,
                    onAdd = { day, slot -> nav.navigate(Routes.add(FoodTarget.Log(day, slot))) },
                    onOpenEntry = { nav.navigate(Routes.entry(it)) },
                    onSetTargets = { nav.navigate(Routes.TARGETS) },
                    onOpenSettings = { nav.navigate(Routes.SETTINGS) },
                    onOpenPlan = { nav.navigate(Routes.PLAN) },
                    onChangePlanned = { nav.navigate(Routes.planEat(it)) },
                    fluids = fluids,
                    onOpenFluids = onOpenFluids,
                )
            }
            composable(Routes.PLAN) { entry ->
                PlanScreen(
                    bottomInset = bottomInset,
                    onBack = { nav.popIfCurrent(entry) },
                    onAdd = { day, slot -> nav.navigate(Routes.add(FoodTarget.Plan(day, slot))) },
                    onOpenItem = { nav.navigate(Routes.planItem(it)) },
                    onShopping = { nav.navigate(Routes.SHOPPING) },
                    onCook = { nav.navigate(Routes.COOK) },
                    onSetTargets = { nav.navigate(Routes.TARGETS) },
                )
            }
            composable(Routes.PLAN_ITEM, arguments = listOf(longArg("itemId"))) { entry ->
                PlanItemScreen(
                    bottomInset = bottomInset,
                    itemId = entry.arguments?.getLong("itemId") ?: return@composable,
                    onBack = { nav.popIfCurrent(entry) },
                )
            }
            composable(Routes.PLAN_EAT, arguments = listOf(longArg("itemId"))) { entry ->
                PlanEatScreen(
                    bottomInset = bottomInset,
                    itemId = entry.arguments?.getLong("itemId") ?: return@composable,
                    onBack = { nav.popIfCurrent(entry) },
                )
            }
            composable(Routes.SHOPPING) { entry ->
                ShoppingScreen(bottomInset = bottomInset, onBack = { nav.popIfCurrent(entry) })
            }
            composable(Routes.COOK) { entry ->
                CookScreen(bottomInset = bottomInset, onBack = { nav.popIfCurrent(entry) })
            }
            composable(Routes.ADD, arguments = listOf(stringArg("target"), stringArg("q"))) { entry ->
                val target = entry.target() ?: FoodTarget.Log(state.day, MealSlot.SNACKS)
                AddFoodScreen(
                    bottomInset = bottomInset,
                    target = target,
                    initialQuery = entry.arguments?.getString("q").orEmpty(),
                    onBack = { nav.popIfCurrent(entry) },
                    onPickFood = { nav.navigate(Routes.amount(it, target)) },
                    onScan = { nav.navigate(Routes.scan(target)) },
                    onPhoto = {
                        if (target is FoodTarget.Log) {
                            state.photo?.close(context)
                            state.photo = PhotoSession(target)
                            nav.navigate(Routes.photo(target))
                        }
                    },
                    onNewFood = { nav.navigate(Routes.food(target = target)) },
                    onNewRecipe = {
                        state.recipe.clear()
                        nav.navigate(Routes.recipe(null))
                    },
                    onMealLogged = { chosen(target) },
                )
            }
            composable(Routes.AMOUNT, arguments = listOf(longArg("foodId"), stringArg("target"))) { entry ->
                val foodId = entry.arguments?.getLong("foodId") ?: return@composable
                val target = entry.target() ?: return@composable
                NewAmountScreen(
                    bottomInset = bottomInset,
                    foodId = foodId,
                    target = target,
                    onBack = { nav.popIfCurrent(entry) },
                    onDone = { chosen(target) },
                    onEditFood = { nav.navigate(Routes.food(id = it)) },
                )
            }
            composable(Routes.ENTRY, arguments = listOf(longArg("entryId"))) { entry ->
                EntryScreen(
                    bottomInset = bottomInset,
                    entryId = entry.arguments?.getLong("entryId") ?: return@composable,
                    onBack = { nav.popIfCurrent(entry) },
                )
            }
            composable(Routes.MEAL_ITEM, arguments = listOf(longArg("mealId"), longArg("itemId"))) { entry ->
                MealItemScreen(
                    bottomInset = bottomInset,
                    mealId = entry.arguments?.getLong("mealId") ?: return@composable,
                    itemId = entry.arguments?.getLong("itemId") ?: return@composable,
                    onBack = { nav.popIfCurrent(entry) },
                )
            }
            composable(Routes.SCAN, arguments = listOf(stringArg("target"))) { entry ->
                val target = entry.target() ?: return@composable
                ScanScreen(
                    bottomInset = bottomInset,
                    onBack = { nav.popIfCurrent(entry) },
                    onFood = { foodId ->
                        nav.navigate(Routes.amount(foodId, target)) { popUpTo(Routes.SCAN) { inclusive = true } }
                    },
                    onNewFood = { barcode, draft ->
                        state.foodDraft = draft
                        nav.navigate(Routes.food(barcode = barcode, target = target)) { popUpTo(Routes.SCAN) { inclusive = true } }
                    },
                )
            }
            composable(Routes.FOOD, arguments = listOf(longArg("id", -1), stringArg("barcode"), stringArg("target"))) { entry ->
                val target = entry.target()
                FoodEditScreen(
                    bottomInset = bottomInset,
                    foodId = entry.arguments?.getLong("id")?.takeIf { it > 0 },
                    barcode = entry.arguments?.getString("barcode"),
                    onBack = { nav.popIfCurrent(entry) },
                    onSaved = { id ->
                        if (target != null) {
                            nav.navigate(Routes.amount(id, target)) { popUpTo(Routes.FOOD) { inclusive = true } }
                        } else {
                            nav.popIfCurrent(entry)
                        }
                    },
                )
            }
            composable(Routes.PHOTO, arguments = listOf(stringArg("target"))) { entry ->
                val target = entry.target() as? FoodTarget.Log ?: return@composable
                // After the app was closed in the background (the camera can cause that), the session starts over.
                val session = remember(target) {
                    state.photo?.takeIf { it.target == target } ?: PhotoSession(target).also { state.photo = it }
                }
                PhotoScreen(
                    bottomInset = bottomInset,
                    session = session,
                    scope = state.scope,
                    onBack = {
                        session.close(context)
                        state.photo = null
                        nav.popIfCurrent(entry)
                    },
                    onFind = { item ->
                        session.matching = item.key
                        nav.navigate(Routes.add(target, item.name))
                    },
                    onSetUpAi = { nav.navigate(Routes.AI) },
                    onDone = {
                        session.close(context)
                        state.photo = null
                        nav.popBackStack(Routes.HOME, inclusive = false)
                    },
                )
            }
            composable(Routes.AI) { entry ->
                FitnessScreen(
                    title = stringResource(fitness.ai.R.string.ai_title),
                    bottomInset = bottomInset,
                    onBack = { nav.popIfCurrent(entry) },
                ) {
                    item(key = "ai") { AiSettingsContent() }
                }
            }
            composable(Routes.SETTINGS) { entry ->
                FoodSettingsScreen(
                    bottomInset = bottomInset,
                    onBack = { nav.popIfCurrent(entry) },
                    onTargets = { nav.navigate(Routes.TARGETS) },
                    onMeals = { nav.navigate(Routes.MEALS) },
                    onRecipes = { nav.navigate(Routes.RECIPES) },
                    onMyFoods = { nav.navigate(Routes.MY_FOODS) },
                    onExcluded = { nav.navigate(Routes.EXCLUDED) },
                    onAi = { nav.navigate(Routes.AI) },
                )
            }
            composable(Routes.TARGETS) { entry ->
                TargetsScreen(bottomInset = bottomInset, profileHints = profileHints, onBack = { nav.popIfCurrent(entry) })
            }
            composable(Routes.MEALS) { entry ->
                SavedMealsScreen(
                    bottomInset = bottomInset,
                    onBack = { nav.popIfCurrent(entry) },
                    onOpen = { nav.navigate(Routes.meal(it)) },
                )
            }
            composable(Routes.MEAL, arguments = listOf(longArg("id"))) { entry ->
                val mealId = entry.arguments?.getLong("id") ?: return@composable
                SavedMealScreen(
                    bottomInset = bottomInset,
                    mealId = mealId,
                    onBack = { nav.popIfCurrent(entry) },
                    onAddItem = { nav.navigate(Routes.add(FoodTarget.MealItem(mealId))) },
                    onOpenItem = { nav.navigate(Routes.mealItem(mealId, it)) },
                )
            }
            composable(Routes.RECIPES) { entry ->
                RecipesScreen(
                    bottomInset = bottomInset,
                    onBack = { nav.popIfCurrent(entry) },
                    onOpen = { id ->
                        state.recipe.clear()
                        nav.navigate(Routes.recipe(id))
                    },
                )
            }
            composable(Routes.RECIPE, arguments = listOf(longArg("id", -1))) { entry ->
                RecipeScreen(
                    bottomInset = bottomInset,
                    recipeId = entry.arguments?.getLong("id")?.takeIf { it > 0 },
                    onBack = { nav.popIfCurrent(entry) },
                    onAddIngredient = { nav.navigate(Routes.add(FoodTarget.Ingredient)) },
                    onSaved = { nav.popIfCurrent(entry) },
                )
            }
            composable(Routes.MY_FOODS) { entry ->
                MyFoodsScreen(
                    bottomInset = bottomInset,
                    onBack = { nav.popIfCurrent(entry) },
                    onOpen = { nav.navigate(Routes.food(id = it)) },
                    onNew = { nav.navigate(Routes.food()) },
                )
            }
            composable(Routes.EXCLUDED) { entry ->
                ExcludedFoodsScreen(bottomInset = bottomInset, onBack = { nav.popIfCurrent(entry) })
            }
        }
    }
}

/** Pops [entry] only while it is on top, so a double tap or a late callback never pops a second screen. */
private fun NavController.popIfCurrent(entry: NavBackStackEntry) {
    if (currentBackStackEntry?.id == entry.id) popBackStack()
}
