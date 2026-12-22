package fitness.food.data

import androidx.room.withTransaction
import fitness.daylog.FoodDay
import fitness.food.logic.ActivityLevel
import fitness.food.logic.BodyStats
import fitness.food.logic.EatenItem
import fitness.food.logic.FitCandidate
import fitness.food.logic.FitSuggestion
import fitness.food.logic.FoodDays
import fitness.food.logic.FoodSearch
import fitness.food.logic.FoodTargets
import fitness.food.logic.HandPortions
import fitness.food.logic.Ingredient
import fitness.food.logic.Macros
import fitness.food.logic.MealSlot
import fitness.food.logic.Portion
import fitness.food.logic.Recipes
import fitness.food.logic.Remaining
import fitness.food.logic.SearchItem
import fitness.food.logic.Sex
import fitness.food.logic.WhatFits
import fitness.food.model.Food
import fitness.food.model.FoodDayLog
import fitness.food.model.FoodSettings
import fitness.food.model.FoodUnit
import fitness.food.model.LogEntry
import fitness.food.model.RecentFood
import fitness.food.model.SavedMeal
import fitness.food.model.SavedMealItem
import fitness.food.off.OffProduct
import fitness.food.usda.UsdaFood
import fitness.food.usda.UsdaFoods
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** Search's view of the food table, names normalized once ([prepared]), plus how often each food was logged. */
class SearchIndex(
    val rows: List<SearchRow>,
    val uses: Map<Long, Int>,
    val prepared: FoodSearch.Prepared = FoodSearch.prepare(rows.map { SearchItem(it.id, it.name, it.brand) }),
) {
    private val byId by lazy { rows.associateBy { it.id } }

    fun row(id: Long): SearchRow? = byId[id]
}

/** The add screen's shortcuts: foods logged lately, and the ones logged most. */
data class RecentFoods(val recent: List<RecentFood>, val frequent: List<RecentFood>)

/** One ingredient line of a recipe being saved. */
data class RecipeLine(val foodId: Long, val grams: Double)

/**
 * All food data: the day's log, foods, saved meals, recipes and targets. Writes come through FoodActions'
 * queue, so they run one at a time in the order they were made. [now] and [zone] are injectable for tests.
 */
class FoodRepository(
    private val db: FoodDatabase,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val foods = db.foodDao()
    private val log = db.logDao()
    private val meals = db.mealDao()
    private val settingsDao = db.settingsDao()

    /** Meal planning (D-059). */
    val plan: PlanRepository by lazy { PlanRepository(db, this, now, zone) }

    fun today(): LocalDate = Instant.ofEpochMilli(now()).atZone(zone()).toLocalDate()

    private fun nowZoned(): ZonedDateTime = Instant.ofEpochMilli(now()).atZone(zone())

    // --- Settings and targets ---

    val settings: Flow<FoodSettings> = settingsDao.allFlow().map { rows -> parseSettings(rows.associate { it.key to it.value }) }

    suspend fun setTargets(
        targets: FoodTargets,
        stats: BodyStats?,
        activity: ActivityLevel?,
        proteinPerKg: Double?,
        kcalAdjust: Int,
    ) = db.withTransaction {
        put(KEY_TARGET_KCAL, targets.kcal.toString())
        put(KEY_TARGET_PROTEIN, targets.proteinG.toString())
        if (stats != null) {
            put(KEY_SEX, stats.sex.name)
            put(KEY_AGE, stats.age.toString())
            put(KEY_HEIGHT, stats.heightCm.toString())
            put(KEY_WEIGHT, stats.weightKg.toString())
        }
        if (activity != null) put(KEY_ACTIVITY, activity.name)
        if (proteinPerKg != null) put(KEY_PROTEIN_PER_KG, proteinPerKg.toString())
        put(KEY_KCAL_ADJUST, kcalAdjust.toString())
    }

    private suspend fun put(key: String, value: String) = settingsDao.put(FoodSettingEntity(key, value))

    // --- Foods ---

    fun food(id: Long): Flow<Food?> = combine(foods.flow(id), foods.unitsFlow(id)) { food, units -> food?.toFood(units) }

    suspend fun foodNow(id: Long): Food? = foods.get(id)?.let { it.toFood(foods.units(id)) }

    /** A food already in the database for a scanned code: a cached product or a custom food with that code. */
    suspend fun foodForBarcode(code: String): Food? = foods.byBarcode(code)?.let { it.toFood(foods.units(it.id)) }

    /** Names are normalized off the main thread, once per change to the food table, not per keystroke. */
    val searchIndex: Flow<SearchIndex> = combine(
        foods.searchableFlow().map { rows -> rows to FoodSearch.prepare(rows.map { SearchItem(it.id, it.name, it.brand) }) }
            .flowOn(Dispatchers.Default),
        log.usesSinceFlow(0),
    ) { (rows, prepared), uses ->
        SearchIndex(rows, uses.associate { it.foodId to it.uses }, prepared)
    }

    /** Also re-reads when foods change, so a deleted or edited food leaves or updates the lists at once. */
    fun recentFoods(limit: Int = RECENT_LIMIT): Flow<RecentFoods> = combine(
        log.usesSinceFlow(now() - RECENT_WINDOW_MS),
        foods.searchableFlow(),
    ) { allUses, _ ->
        val visible = foods.getAll(allUses.map { it.foodId }).filter { !it.hidden }.associateBy { it.id }
        val uses = allUses.filter { it.foodId in visible }
        val recent = uses.take(limit)
        val frequent = uses.filter { it.uses >= FREQUENT_MIN_USES }.sortedByDescending { it.uses }.take(limit)
        // Units and last amounts only for the foods shown.
        val shown = (recent + frequent).map { it.foodId }.distinct().associateWith { id ->
            val food = visible.getValue(id)
            food.toFood(foods.units(id)) to log.lastFor(id)?.portion()
        }
        fun FoodUse.toRecent() = shown.getValue(foodId).let { (food, portion) -> RecentFood(food, this.uses, portion) }
        RecentFoods(recent = recent.map { it.toRecent() }, frequent = frequent.map { it.toRecent() })
    }

    val excludedFoods: Flow<List<Food>> = foods.excludedFlow().map { list -> list.map { it.toFood(emptyList()) } }
    val recipes: Flow<List<Food>> = foods.recipesFlow().map { list -> list.map { it.toFood(emptyList()) } }
    val customFoods: Flow<List<Food>> = foods.customFlow().map { list -> list.map { it.toFood(emptyList()) } }

    fun foodCount(source: FoodSource): Flow<Int> = foods.countFlow(source.key)

    suspend fun addCustomFood(
        name: String,
        brand: String?,
        barcode: String?,
        per100: Macros,
        isLiquid: Boolean,
        units: List<Pair<String, Double>> = emptyList(),
    ): Long = db.withTransaction {
        val t = now()
        val id = foods.insert(
            FoodEntity(
                source = FoodSource.CUSTOM.key, sourceId = null, name = name.trim(), brand = brand?.trim()?.ifEmpty { null },
                barcode = barcode?.ifEmpty { null }, kcal100 = per100.kcal, protein100 = per100.proteinG,
                carbs100 = per100.carbsG, fat100 = per100.fatG, isLiquid = isLiquid, createdAt = t, updatedAt = t,
            ),
        )
        foods.insertUnits(units.mapIndexed { i, (unit, grams) -> FoodUnitEntity(foodId = id, name = unit.trim(), grams = grams, position = i) })
        id
    }

    /** Changes a custom food's values; recipes using it are worked out again. Days already logged keep theirs. */
    suspend fun updateCustomFood(id: Long, name: String, brand: String?, per100: Macros, isLiquid: Boolean) = db.withTransaction {
        val food = foods.get(id) ?: return@withTransaction
        if (food.source != FoodSource.CUSTOM.key) return@withTransaction
        foods.update(
            food.copy(
                name = name.trim(), brand = brand?.trim()?.ifEmpty { null }, kcal100 = per100.kcal, protein100 = per100.proteinG,
                carbs100 = per100.carbsG, fat100 = per100.fatG, isLiquid = isLiquid, updatedAt = now(),
            ),
        )
        foods.recipesUsing(id).forEach { recomputeRecipe(it) }
    }

    suspend fun addUnit(foodId: Long, name: String, grams: Double): Long = db.withTransaction {
        foods.insertUnit(FoodUnitEntity(foodId = foodId, name = name.trim(), grams = grams, position = foods.maxUnitPosition(foodId) + 1))
    }

    suspend fun deleteUnit(unitId: Long) = foods.deleteUnit(unitId)

    suspend fun setExcluded(foodId: Long, excluded: Boolean) = foods.setExcluded(foodId, excluded, now())

    /** Deletes a food from the user's view. Logged days, saved meals and recipes that use it keep working. */
    suspend fun hideFood(foodId: Long) = foods.setHidden(foodId, true, now())

    /**
     * Keeps an Open Food Facts product: a new row the first time, the latest values when it is looked up
     * again. A "serving" unit is added when the pack gives a serving size.
     */
    suspend fun saveProduct(product: OffProduct): Long = db.withTransaction {
        val t = now()
        val existing = foods.bySource(FoodSource.OPEN_FOOD_FACTS.key, product.code)
        val id = if (existing == null) {
            foods.insert(
                FoodEntity(
                    source = FoodSource.OPEN_FOOD_FACTS.key, sourceId = product.code, name = product.name, brand = product.brand,
                    barcode = product.code, kcal100 = product.per100.kcal, protein100 = product.per100.proteinG,
                    carbs100 = product.per100.carbsG, fat100 = product.per100.fatG, isLiquid = product.isLiquid,
                    createdAt = t, updatedAt = t,
                ),
            )
        } else {
            foods.update(
                existing.copy(
                    name = product.name, brand = product.brand, kcal100 = product.per100.kcal, protein100 = product.per100.proteinG,
                    carbs100 = product.per100.carbsG, fat100 = product.per100.fatG, isLiquid = product.isLiquid,
                    hidden = false, updatedAt = t,
                ),
            )
            existing.id
        }
        val serving = product.servingGrams
        if (serving != null && serving > 0) {
            foods.deleteUnitNamed(id, SERVING_UNIT)
            foods.insertUnit(FoodUnitEntity(foodId = id, name = SERVING_UNIT, grams = serving, position = -1))
        }
        id
    }

    // --- Everyday foods (USDA, D-036) ---

    /**
     * Imports the bundled everyday foods once per [UsdaFoods.VERSION]: new foods are added with their hand
     * portions first, then USDA's household portions. On a new version, foods already there get USDA's latest
     * values and portions but keep what the user changed: hidden, excluded and units they added. [read]
     * returns the file's text and is only called when an import is due. Returns how many foods were added.
     * [version] is only passed by tests, to stand for an app update.
     */
    suspend fun importEverydayFoodsIfNeeded(version: String = UsdaFoods.VERSION, read: () -> String): Int {
        if (settingsDao.get(KEY_USDA_VERSION) == version) return 0
        val list = UsdaFoods.parse(read())
        return db.withTransaction {
            val t = now()
            val existing = foods.idsBySourceId(FoodSource.USDA.key).mapNotNull { row -> row.sourceId?.let { it to row.id } }.toMap()
            val fresh = list.filter { it.fdcId !in existing }
            val ids = foods.insertAll(fresh.map { it.toEntity(t) })
            foods.insertUnits(fresh.zip(ids).flatMap { (usda, id) -> usdaUnits(usda, id) })
            for (usda in list) {
                val id = existing[usda.fdcId] ?: continue
                val food = foods.get(id) ?: continue
                foods.update(
                    food.copy(
                        name = usda.name, kcal100 = usda.per100.kcal, protein100 = usda.per100.proteinG,
                        carbs100 = usda.per100.carbsG, fat100 = usda.per100.fatG, isLiquid = usda.isLiquid, updatedAt = t,
                    ),
                )
                val units = usdaUnits(usda, id)
                foods.deleteUnitsNamed(id, (units.map { it.name } + HandPortions.NAMES).distinct())
                foods.insertUnits(units)
            }
            put(KEY_USDA_VERSION, version)
            fresh.size
        }
    }

    private fun UsdaFood.toEntity(t: Long) = FoodEntity(
        source = FoodSource.USDA.key, sourceId = fdcId, name = name, kcal100 = per100.kcal, protein100 = per100.proteinG,
        carbs100 = per100.carbsG, fat100 = per100.fatG, isLiquid = isLiquid, createdAt = t, updatedAt = t,
    )

    /** Hand portions first, at the positions USDA's own portions follow; a unit the user adds goes after both. */
    private fun usdaUnits(usda: UsdaFood, foodId: Long): List<FoodUnitEntity> {
        val hand = HandPortions.forFood(usda.categoryId, usda.name, usda.isLiquid, usda.portions).map { it.name to it.grams }
        val handNames = hand.map { it.first }.toSet()
        val all = hand + usda.portions.filter { it.name !in handNames }.map { it.name to it.grams }
        return all.mapIndexed { i, (name, grams) -> FoodUnitEntity(foodId = foodId, name = name, grams = grams, position = i) }
    }

    // --- Recipes ---

    suspend fun recipeLines(recipeId: Long): List<RecipeLine> = foods.recipeItems(recipeId).map { RecipeLine(it.ingredientId, it.grams) }

    /**
     * Saves a recipe (new when [recipeId] is null) and works out its values per 100 g of the finished dish.
     * Returns its id, or null for a recipe that weighs nothing.
     */
    suspend fun saveRecipe(
        recipeId: Long?,
        name: String,
        lines: List<RecipeLine>,
        cookedWeightG: Double?,
        portions: Int?,
    ): Long? = db.withTransaction {
        val per100 = recipeValues(lines, cookedWeightG) ?: return@withTransaction null
        val t = now()
        val existing = recipeId?.let { foods.get(it) }
        val id = if (existing == null) {
            foods.insert(
                FoodEntity(
                    source = FoodSource.RECIPE.key, sourceId = null, name = name.trim(), kcal100 = per100.kcal,
                    protein100 = per100.proteinG, carbs100 = per100.carbsG, fat100 = per100.fatG,
                    cookedWeightG = cookedWeightG, portions = portions, createdAt = t, updatedAt = t,
                ),
            )
        } else {
            foods.update(
                existing.copy(
                    name = name.trim(), kcal100 = per100.kcal, protein100 = per100.proteinG, carbs100 = per100.carbsG,
                    fat100 = per100.fatG, cookedWeightG = cookedWeightG, portions = portions, updatedAt = t,
                ),
            )
            existing.id
        }
        foods.deleteRecipeItems(id)
        foods.insertRecipeItems(lines.mapIndexed { i, line -> RecipeItemEntity(recipeId = id, ingredientId = line.foodId, grams = line.grams, position = i) })
        setPortionUnit(id, lines, cookedWeightG, portions)
        id
    }

    private suspend fun recipeValues(lines: List<RecipeLine>, cookedWeightG: Double?): Macros? {
        val byId = foods.getAll(lines.map { it.foodId }).associateBy { it.id }
        val ingredients = lines.mapNotNull { line -> byId[line.foodId]?.let { Ingredient(it.per100(), line.grams) } }
        return Recipes.per100(ingredients, cookedWeightG)
    }

    private suspend fun setPortionUnit(recipeId: Long, lines: List<RecipeLine>, cookedWeightG: Double?, portions: Int?) {
        foods.deleteUnitNamed(recipeId, PORTION_UNIT)
        val grams = portions?.let { Recipes.portionGrams(lines.map { l -> Ingredient(Macros.ZERO, l.grams) }, it, cookedWeightG) }
        if (grams != null) foods.insertUnit(FoodUnitEntity(foodId = recipeId, name = PORTION_UNIT, grams = grams, position = -1))
    }

    private suspend fun recomputeRecipe(recipeId: Long) {
        val recipe = foods.get(recipeId) ?: return
        val lines = recipeLines(recipeId)
        val per100 = recipeValues(lines, recipe.cookedWeightG) ?: return
        foods.update(
            recipe.copy(kcal100 = per100.kcal, protein100 = per100.proteinG, carbs100 = per100.carbsG, fat100 = per100.fatG, updatedAt = now()),
        )
    }

    // --- The day's log ---

    fun day(day: LocalDate): Flow<FoodDayLog> = log.dayFlow(day.toString()).map { rows -> FoodDayLog(day, rows.map { it.toEntry() }) }

    /** Logs [portion] of a food into [slot] of [day], copying the food's current values into the entry. */
    suspend fun log(day: LocalDate, slot: MealSlot, foodId: Long, portion: Portion): Long? = db.withTransaction {
        val food = foods.get(foodId) ?: return@withTransaction null
        log.insert(entryFor(day, slot, food, portion, log.maxPosition(day.toString()) + 1))
    }

    /**
     * Restaurant mode (spec): an estimate the user accepted for food they could not weigh, such as an AI
     * estimate from a photo. There is no food behind it; [total] is for [grams] and is stored per 100 g like any
     * entry, so changing the amount later scales it. It is marked as an estimate wherever it shows.
     */
    suspend fun logEstimate(day: LocalDate, slot: MealSlot, name: String, grams: Double, total: Macros): Long = db.withTransaction {
        require(grams > 0) { "grams must be positive" }
        val per100 = total * (100.0 / grams)
        log.insert(
            LogEntryEntity(
                day = day.toString(), slot = slot.key, foodId = null, name = name.trim(), grams = grams,
                kcal100 = per100.kcal, protein100 = per100.proteinG, carbs100 = per100.carbsG, fat100 = per100.fatG,
                isEstimate = true, eatenAt = FoodDays.eatenAt(day, slot, nowZoned()).toInstant().toEpochMilli(),
                loggedAt = now(), position = log.maxPosition(day.toString()) + 1,
            ),
        )
    }

    private fun entryFor(day: LocalDate, slot: MealSlot, food: FoodEntity, portion: Portion, position: Int, eatenAt: Long? = null) =
        LogEntryEntity(
            day = day.toString(), slot = slot.key, foodId = food.id, name = food.name, brand = food.brand, grams = portion.grams,
            unitName = portion.unitName, unitCount = portion.unitCount, kcal100 = food.kcal100, protein100 = food.protein100,
            carbs100 = food.carbs100, fat100 = food.fat100, isLiquid = food.isLiquid,
            eatenAt = eatenAt ?: FoodDays.eatenAt(day, slot, nowZoned()).toInstant().toEpochMilli(), loggedAt = now(),
            position = position,
        )

    fun entry(id: Long): Flow<LogEntry?> = log.flow(id).map { it?.toEntry() }

    /** The amount [foodId] was last logged at: offered first next time. */
    suspend fun lastPortion(foodId: Long): Portion? = log.lastFor(foodId)?.portion()

    /** Changes how much was eaten. The values per 100 g stay the ones it was logged with. */
    suspend fun setPortion(entryId: Long, portion: Portion) = db.withTransaction {
        val entry = log.get(entryId) ?: return@withTransaction
        log.update(entry.copy(grams = portion.grams, unitName = portion.unitName, unitCount = portion.unitCount))
    }

    suspend fun moveEntry(entryId: Long, slot: MealSlot) = db.withTransaction {
        val entry = log.get(entryId) ?: return@withTransaction
        log.update(entry.copy(slot = slot.key))
    }

    suspend fun deleteEntry(entryId: Long) = log.delete(entryId)

    /** Puts a deleted entry back as it was (the undo after a delete). */
    suspend fun restoreEntry(entry: LogEntry) {
        log.insert(
            LogEntryEntity(
                day = entry.day.toString(), slot = entry.slot.key, foodId = entry.foodId, name = entry.name, brand = entry.brand,
                grams = entry.portion.grams, unitName = entry.portion.unitName, unitCount = entry.portion.unitCount,
                kcal100 = entry.per100.kcal, protein100 = entry.per100.proteinG, carbs100 = entry.per100.carbsG,
                fat100 = entry.per100.fatG, isLiquid = entry.isLiquid, isEstimate = entry.isEstimate, eatenAt = entry.eatenAt,
                loggedAt = now(), position = log.maxPosition(entry.day.toString()) + 1,
            ),
        )
    }

    /**
     * Copies [slot] of [from] into the same slot of [to] (spec: "Copy a meal from yesterday"), with the values
     * the entries were logged with and the same time of day. Returns how many entries were copied.
     */
    suspend fun copySlot(from: LocalDate, to: LocalDate, slot: MealSlot): Int = db.withTransaction {
        val source = log.slot(from.toString(), slot.key)
        var position = log.maxPosition(to.toString())
        val shift = java.time.Duration.between(from.atStartOfDay(zone()), to.atStartOfDay(zone())).toMillis()
        log.insertAll(source.map { it.copy(id = 0, day = to.toString(), eatenAt = it.eatenAt + shift, loggedAt = now(), position = ++position) })
        source.size
    }

    // --- Saved meals ---

    val savedMeals: Flow<List<SavedMeal>> = combine(meals.mealsFlow(), meals.itemsFlow()) { list, items ->
        val byMeal = items.groupBy { it.mealId }
        list.map { meal -> SavedMeal(meal.id, meal.name, byMeal[meal.id].orEmpty().map { it.toItem() }) }
    }

    suspend fun createMeal(name: String): Long = db.withTransaction {
        meals.insert(SavedMealEntity(name = name.trim(), position = meals.maxPosition() + 1, createdAt = now()))
    }

    /** Saves what was logged in [slot] of [day] as a meal. Returns its id, or null when the slot has no foods. */
    suspend fun saveSlotAsMeal(name: String, day: LocalDate, slot: MealSlot): Long? = db.withTransaction {
        val entries = log.slot(day.toString(), slot.key).filter { it.foodId != null }
        if (entries.isEmpty()) return@withTransaction null
        val id = meals.insert(SavedMealEntity(name = name.trim(), position = meals.maxPosition() + 1, createdAt = now()))
        meals.insertItems(
            entries.mapIndexed { i, e ->
                SavedMealItemEntity(mealId = id, foodId = e.foodId!!, grams = e.grams, unitName = e.unitName, unitCount = e.unitCount, position = i)
            },
        )
        id
    }

    suspend fun renameMeal(mealId: Long, name: String) = meals.rename(mealId, name.trim())

    suspend fun deleteMeal(mealId: Long) = meals.delete(mealId)

    suspend fun addMealItem(mealId: Long, foodId: Long, portion: Portion): Long = db.withTransaction {
        meals.insertItem(
            SavedMealItemEntity(
                mealId = mealId, foodId = foodId, grams = portion.grams, unitName = portion.unitName, unitCount = portion.unitCount,
                position = meals.maxItemPosition(mealId) + 1,
            ),
        )
    }

    suspend fun setMealItemPortion(itemId: Long, portion: Portion) = meals.updateItem(itemId, portion.grams, portion.unitName, portion.unitCount)

    suspend fun removeMealItem(itemId: Long) = meals.deleteItem(itemId)

    /** Logs a whole saved meal into [slot] of [day] in one go (spec: "a whole plate in one tap"). */
    suspend fun logMeal(mealId: Long, day: LocalDate, slot: MealSlot): Int = db.withTransaction {
        val items = meals.items(mealId)
        val byId = foods.getAll(items.map { it.foodId }).associateBy { it.id }
        var position = log.maxPosition(day.toString())
        val eatenAt = FoodDays.eatenAt(day, slot, nowZoned()).toInstant().toEpochMilli()
        val entries = items.mapNotNull { item ->
            val food = byId[item.foodId] ?: return@mapNotNull null
            entryFor(day, slot, food, Portion(item.grams, item.unitName, item.unitCount), ++position, eatenAt)
        }
        log.insertAll(entries)
        entries.size
    }

    // --- What fits ---

    /**
     * "What fits" for [day]: saved meals and frequently logged foods, at the amount last logged, ranked by how
     * much of the remaining protein they cover without passing the calorie target. Empty until targets are set.
     */
    fun whatFits(day: LocalDate): Flow<List<FitSuggestion>> = combine(
        settings,
        this.day(day),
        savedMeals,
        recentFoods(limit = WHAT_FITS_FOODS),
        foods.excludedIdsFlow(),
    ) { settings, dayLog, savedMeals, recent, excluded ->
        val targets = settings.targets ?: return@combine emptyList()
        WhatFits.rank(fitCandidates(savedMeals, recent), Remaining.of(targets, dayLog.total), excluded.toSet())
    }

    /**
     * Logs a "what fits" suggestion into [slot] of [day]: the whole saved meal, or the food at the amount last
     * logged. Returns how many entries were added.
     */
    suspend fun logSuggestion(key: String, day: LocalDate, slot: MealSlot): Int {
        val (kind, idText) = key.split(':', limit = 2).takeIf { it.size == 2 } ?: return 0
        val id = idText.toLongOrNull() ?: return 0
        return when (kind) {
            "meal" -> logMeal(id, day, slot)
            "food" -> {
                val portion = log.lastFor(id)?.portion() ?: return 0
                if (log(day, slot, id, portion) != null) 1 else 0
            }
            else -> 0
        }
    }

    // --- Daily log for insights ---

    /** The daily protein target, null until the user sets targets. */
    suspend fun proteinTargetG(): Int? = settings.first().targets?.proteinG

    /**
     * True when the goal is to keep body weight steady: targets are set and the calorie adjustment is 0. Without
     * targets there is no goal to compare against, so this is false (D-043).
     */
    suspend fun holdsWeight(): Boolean = settings.first().let { it.targets != null && it.kcalAdjust == 0 }

    /** Each day from [from] to [to] that has food logged, marked complete when the user ticked it (D-049). */
    suspend fun foodDays(from: LocalDate, to: LocalDate): List<FoodDay> {
        val z = zone()
        val complete = log.completeDays(from.toString(), to.toString()).toSet()
        return log.between(from.toString(), to.toString()).groupBy { it.day }.mapNotNull { (day, rows) ->
            FoodDays.summarize(LocalDate.parse(day), rows.map { EatenItem(it.per100(), it.grams, it.eatenAt, it.isEstimate) }, z)
                ?.copy(complete = day in complete)
        }
    }

    /** True once [day] is ticked as complete on the Meals tab (D-049). */
    fun dayComplete(day: LocalDate): Flow<Boolean> = log.completeFlow(day.toString())

    /** Ticks [day] as complete, everything eaten logged, or takes the tick away (D-049). */
    suspend fun setDayComplete(day: LocalDate, complete: Boolean) {
        if (complete) log.markComplete(DayCompleteEntity(day.toString(), now())) else log.unmarkComplete(day.toString())
    }

    companion object {
        const val SERVING_UNIT = "serving"
        const val PORTION_UNIT = "portion"
        const val RECENT_LIMIT = 10
        const val WHAT_FITS_FOODS = 20
        const val FREQUENT_MIN_USES = 2
        const val RECENT_WINDOW_MS = 60L * 24 * 3600 * 1000

        private const val KEY_TARGET_KCAL = "target_kcal"
        private const val KEY_TARGET_PROTEIN = "target_protein"
        private const val KEY_SEX = "sex"
        private const val KEY_AGE = "age"
        private const val KEY_HEIGHT = "height_cm"
        private const val KEY_WEIGHT = "weight_kg"
        private const val KEY_ACTIVITY = "activity"
        private const val KEY_PROTEIN_PER_KG = "protein_per_kg"
        private const val KEY_KCAL_ADJUST = "kcal_adjust"
        private const val KEY_USDA_VERSION = "usda_version"

        internal fun parseSettings(map: Map<String, String>): FoodSettings {
            val kcal = map[KEY_TARGET_KCAL]?.toIntOrNull()
            val protein = map[KEY_TARGET_PROTEIN]?.toIntOrNull()
            val sex = map[KEY_SEX]?.let { s -> Sex.entries.firstOrNull { it.name == s } }
            val age = map[KEY_AGE]?.toIntOrNull()
            val height = map[KEY_HEIGHT]?.toDoubleOrNull()
            val weight = map[KEY_WEIGHT]?.toDoubleOrNull()
            return FoodSettings(
                targets = if (kcal != null && protein != null) FoodTargets(kcal, protein) else null,
                stats = if (sex != null && age != null && height != null && weight != null) BodyStats(sex, age, height, weight) else null,
                activity = map[KEY_ACTIVITY]?.let { a -> ActivityLevel.entries.firstOrNull { it.name == a } },
                proteinPerKg = map[KEY_PROTEIN_PER_KG]?.toDoubleOrNull(),
                kcalAdjust = map[KEY_KCAL_ADJUST]?.toIntOrNull() ?: 0,
            )
        }
    }
}

/** What "what fits" picks from: saved meals with foods in them, and frequent foods at the amount last logged. */
internal fun fitCandidates(savedMeals: List<SavedMeal>, recent: RecentFoods): List<FitCandidate> =
    savedMeals.filter { it.items.isNotEmpty() }.map { meal ->
        FitCandidate("meal:${meal.id}", meal.name, meal.total, meal.items.map { it.foodId }.toSet(), isSavedMeal = true)
    } + recent.frequent.mapNotNull { r ->
        val portion = r.lastPortion ?: return@mapNotNull null
        FitCandidate("food:${r.food.id}", r.food.name, Macros.forAmount(r.food.per100, portion.grams), setOf(r.food.id), isSavedMeal = false)
    }

private fun FoodEntity.per100() = Macros(kcal100, protein100, carbs100, fat100)

private fun LogEntryEntity.per100() = Macros(kcal100, protein100, carbs100, fat100)

private fun LogEntryEntity.portion() = Portion(grams, unitName, unitCount)

private fun FoodEntity.toFood(units: List<FoodUnitEntity>) = Food(
    id = id, source = FoodSource.fromKey(source), sourceId = sourceId, name = name, brand = brand, barcode = barcode,
    per100 = per100(), isLiquid = isLiquid, excluded = excluded, hidden = hidden, cookedWeightG = cookedWeightG,
    portions = portions, units = units.map { FoodUnit(it.id, it.name, it.grams) },
)

private fun LogEntryEntity.toEntry() = LogEntry(
    id = id, day = LocalDate.parse(day), slot = MealSlot.fromKey(slot), foodId = foodId, name = name, brand = brand,
    portion = portion(), per100 = per100(), isLiquid = isLiquid, isEstimate = isEstimate, eatenAt = eatenAt,
)

private fun SavedMealItemRow.toItem() = SavedMealItem(
    id = id, foodId = foodId, name = name, brand = brand, portion = Portion(grams, unitName, unitCount),
    per100 = Macros(kcal100, protein100, carbs100, fat100), isLiquid = isLiquid, excluded = excluded,
)
