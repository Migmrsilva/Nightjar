package fitness.food.data

import androidx.room.withTransaction
import fitness.food.logic.FitSuggestion
import fitness.food.logic.FoodDays
import fitness.food.logic.Macros
import fitness.food.logic.MealPlan
import fitness.food.logic.MealSlot
import fitness.food.logic.PlanState
import fitness.food.logic.Portion
import fitness.food.logic.RecipeParts
import fitness.food.logic.Remaining
import fitness.food.logic.ShopFood
import fitness.food.logic.ShopLine
import fitness.food.logic.ShopNeed
import fitness.food.logic.ShoppingList
import fitness.food.logic.WhatFits
import fitness.food.model.Batch
import fitness.food.model.PlanDay
import fitness.food.model.PlanItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Meal planning (spec, Phase 9; D-059): the week's plan, logging from it, the shopping list and batch cooking.
 * Planned items copy the food's name and values in, as log entries do. A plan never counts as eaten until it is
 * logged: nothing here changes the day's log except [eat]. Writes come through FoodActions' queue, as the rest
 * of the food data's do.
 */
class PlanRepository internal constructor(
    private val db: FoodDatabase,
    private val food: FoodRepository,
    private val now: () -> Long,
    private val zone: () -> ZoneId,
) {
    private val plan = db.planDao()
    private val foods = db.foodDao()
    private val log = db.logDao()
    private val meals = db.mealDao()
    private val settingsDao = db.settingsDao()

    // --- The plan ---

    /** Monday to Sunday from [start], a PlanDay for each, empty days included. */
    fun week(start: LocalDate): Flow<List<PlanDay>> {
        val days = MealPlan.week(start)
        return plan.betweenFlow(days.first().toString(), days.last().toString()).map { rows ->
            val byDay = rows.map { it.toItem() }.groupBy { it.day }
            days.map { PlanDay(it, byDay[it].orEmpty()) }
        }
    }

    fun day(day: LocalDate): Flow<PlanDay> =
        plan.betweenFlow(day.toString(), day.toString()).map { rows -> PlanDay(day, rows.map { it.toItem() }) }

    fun item(id: Long): Flow<PlanItem?> = plan.itemFlow(id).map { it?.toItem() }

    /** Plans [portion] of a food or recipe for [slot] of [day], with the food's current values. */
    suspend fun addFood(day: LocalDate, slot: MealSlot, foodId: Long, portion: Portion): Long? = db.withTransaction {
        val f = foods.get(foodId) ?: return@withTransaction null
        plan.insert(
            PlanItemEntity(
                day = day.toString(), slot = slot.key, foodId = f.id, name = f.name, brand = f.brand, grams = portion.grams,
                unitName = portion.unitName, unitCount = portion.unitCount, kcal100 = f.kcal100, protein100 = f.protein100,
                carbs100 = f.carbs100, fat100 = f.fat100, isLiquid = f.isLiquid, position = plan.maxPosition(day.toString()) + 1,
                createdAt = now(),
            ),
        )
    }

    /** Plans a whole saved meal, one item per food in it, as logging it would. Returns how many were added. */
    suspend fun addMeal(mealId: Long, day: LocalDate, slot: MealSlot): Int = db.withTransaction {
        var position = plan.maxPosition(day.toString())
        val t = now()
        val rows = meals.items(mealId).map { item ->
            PlanItemEntity(
                day = day.toString(), slot = slot.key, foodId = item.foodId, name = item.name, brand = item.brand, grams = item.grams,
                unitName = item.unitName, unitCount = item.unitCount, kcal100 = item.kcal100, protein100 = item.protein100,
                carbs100 = item.carbs100, fat100 = item.fat100, isLiquid = item.isLiquid, position = ++position, createdAt = t,
            )
        }
        plan.insertAll(rows)
        rows.size
    }

    /** Changes a planned amount. The values per 100 g stay the ones it was planned with. */
    suspend fun setPortion(itemId: Long, portion: Portion) = db.withTransaction {
        val item = plan.get(itemId) ?: return@withTransaction
        plan.update(item.copy(grams = portion.grams, unitName = portion.unitName, unitCount = portion.unitCount))
    }

    suspend fun move(itemId: Long, slot: MealSlot) = db.withTransaction {
        val item = plan.get(itemId) ?: return@withTransaction
        plan.update(item.copy(slot = slot.key))
    }

    suspend fun remove(itemId: Long) = plan.delete(itemId)

    /** Takes off what is still only planned for [day]; what was eaten or skipped stays. */
    suspend fun clearDay(day: LocalDate) = plan.deletePlanned(day.toString())

    /**
     * Copies [from]'s plan to each of [to] (spec: copying a day forward), every item as planned again. Days that
     * cannot take a copy (past, or beyond the weeks that can be planned) are left out. Returns how many items were
     * added.
     */
    suspend fun copyDay(from: LocalDate, to: Collection<LocalDate>): Int = db.withTransaction {
        val today = food.today()
        val source = plan.between(from.toString(), from.toString()).map { it.item }
        val left = gramsLeftPerBatch()
        to.distinct().filter { it != from && MealPlan.canCopyTo(it, today) }.sumOf { insertCopies(source, it, left) }
    }

    /**
     * Copies the week starting [fromStart] onto the week starting [toStart], day by day: "copy the week forward"
     * and "repeat last week". With [replace], what is only planned on those days is taken off first. Days before
     * today are left alone. Returns how many items were added.
     */
    suspend fun copyWeek(fromStart: LocalDate, toStart: LocalDate, replace: Boolean): Int = db.withTransaction {
        val today = food.today()
        val source = plan.between(fromStart.toString(), fromStart.plusDays(6).toString()).map { it.item }.groupBy { it.day }
        val targets = (0L..6L).map { toStart.plusDays(it) to fromStart.plusDays(it) }.filter { MealPlan.canCopyTo(it.first, today) }
        if (replace) targets.forEach { plan.deletePlanned(it.first.toString()) }
        val left = gramsLeftPerBatch()
        targets.sumOf { (target, origin) -> insertCopies(source[origin.toString()].orEmpty(), target, left) }
    }

    /**
     * A copied portion of a batch stays one while the batch has portions left to give; after that it is planned as
     * the recipe itself, which the shopping list then buys.
     */
    private suspend fun insertCopies(source: List<PlanItemEntity>, day: LocalDate, left: MutableMap<Long, Double>): Int {
        if (source.isEmpty()) return 0
        var position = plan.maxPosition(day.toString())
        val t = now()
        plan.insertAll(
            source.map { item ->
                val batchId = item.batchId?.takeIf { id -> (left[id] ?: 0.0) >= item.grams - GRAMS_EPS }
                if (batchId != null) left[batchId] = left.getValue(batchId) - item.grams
                item.copy(
                    id = 0, day = day.toString(), state = PlanState.PLANNED.key, logEntryId = null, batchId = batchId,
                    position = ++position, createdAt = t,
                )
            },
        )
        return source.size
    }

    private suspend fun gramsLeftPerBatch(): MutableMap<Long, Double> =
        plan.batches().associate { it.batch.id to (it.batch.portions * it.batch.portionGrams - it.usedGrams).coerceAtLeast(0.0) }.toMutableMap()

    // --- From plan to log ---

    /**
     * Eaten (spec): writes a normal log entry with the planned food and values, at [portion] when the amount
     * changed, and marks the item eaten. The item takes the amount eaten, so the plan and the log agree. Returns
     * the entry's id; an item already logged is not logged twice.
     */
    suspend fun eat(itemId: Long, portion: Portion? = null): Long? = db.withTransaction {
        val item = plan.get(itemId) ?: return@withTransaction null
        val existing = item.logEntryId?.takeIf { PlanState.fromKey(item.state) == PlanState.EATEN && log.get(it) != null }
        if (existing != null) return@withTransaction existing
        val p = portion ?: Portion(item.grams, item.unitName, item.unitCount)
        val day = LocalDate.parse(item.day)
        val slot = MealSlot.fromKey(item.slot)
        val entryId = log.insert(
            LogEntryEntity(
                day = item.day, slot = item.slot, foodId = item.foodId, name = item.name, brand = item.brand, grams = p.grams,
                unitName = p.unitName, unitCount = p.unitCount, kcal100 = item.kcal100, protein100 = item.protein100,
                carbs100 = item.carbs100, fat100 = item.fat100, isLiquid = item.isLiquid,
                eatenAt = FoodDays.eatenAt(day, slot, Instant.ofEpochMilli(now()).atZone(zone())).toInstant().toEpochMilli(),
                loggedAt = now(), position = log.maxPosition(item.day) + 1,
            ),
        )
        plan.update(
            item.copy(state = PlanState.EATEN.key, logEntryId = entryId, grams = p.grams, unitName = p.unitName, unitCount = p.unitCount),
        )
        entryId
    }

    /** Skips a planned item, or puts a skipped one back. An item already logged stays eaten. */
    suspend fun setSkipped(itemId: Long, skipped: Boolean) = db.withTransaction {
        val item = plan.get(itemId) ?: return@withTransaction
        val logged = PlanState.fromKey(item.state) == PlanState.EATEN && item.logEntryId?.let { log.get(it) } != null
        if (logged) return@withTransaction
        plan.update(item.copy(state = if (skipped) PlanState.SKIPPED.key else PlanState.PLANNED.key, logEntryId = null))
    }

    // --- What fits ---

    /**
     * "What fits" for a planned day (spec): the same candidates and rules as for the log, against the targets less
     * what is planned. Every planned day uses the same targets, training or rest.
     */
    fun whatFits(day: LocalDate): Flow<List<FitSuggestion>> = combine(
        food.settings,
        this.day(day),
        food.savedMeals,
        food.recentFoods(limit = FoodRepository.WHAT_FITS_FOODS),
        foods.excludedIdsFlow(),
    ) { settings, planDay, savedMeals, recent, excluded ->
        val targets = settings.targets ?: return@combine emptyList()
        WhatFits.rank(fitCandidates(savedMeals, recent), Remaining.of(targets, planDay.total), excluded.toSet())
    }

    /** Plans a "what fits" suggestion for [slot] of [day]. Returns how many items were added. */
    suspend fun addSuggestion(key: String, day: LocalDate, slot: MealSlot): Int {
        val (kind, idText) = key.split(':', limit = 2).takeIf { it.size == 2 } ?: return 0
        val id = idText.toLongOrNull() ?: return 0
        return when (kind) {
            "meal" -> addMeal(id, day, slot)
            "food" -> {
                val portion = food.lastPortion(id) ?: return 0
                if (addFood(day, slot, id, portion) != null) 1 else 0
            }
            else -> 0
        }
    }

    // --- Shopping list ---

    /**
     * The shopping list for [from] to [to] (spec): every item still planned, recipes through their ingredients, plus
     * every batch cooked in those days, bought once as a whole. Portions of a batch are left out, as the batch buys
     * them; eaten and skipped items are too.
     */
    fun shoppingList(from: LocalDate, to: LocalDate): Flow<List<ShopLine>> = combine(
        plan.betweenFlow(from.toString(), to.toString()),
        plan.batchesFlow(),
        plan.ticksFlow(),
        foods.searchableFlow(),
    ) { rows, batches, ticks, _ ->
        val items = rows.map { it.toItem() }.filter { it.state == PlanState.PLANNED && it.batchId == null }
        val cooked = batches.map { it.batch }.filter { LocalDate.parse(it.day) in from..to }
        val needs = items.map { ShopNeed(it.foodId, it.portion.grams) } + cooked.map { ShopNeed(it.recipeId, it.portions * it.portionGrams) }
        val totals = ShoppingList.totals(needs, recipeParts(needs.map { it.foodId }))
        val planned = items.groupBy { it.foodId }
        val shopFoods = totals.keys.associateWith { id ->
            foods.get(id)?.let { f -> ShopFood(f.name, f.isLiquid, foods.units(id).map { it.name to it.grams }) }
                ?: planned[id]?.first()?.let { ShopFood(it.name, it.isLiquid, emptyList()) }
        }.mapNotNull { (id, f) -> f?.let { id to it } }.toMap()
        val units = planned.mapNotNull { (id, list) ->
            list.filter { it.portion.unitName != null }.groupBy { it.portion.unitName!! }
                .maxByOrNull { (_, l) -> l.sumOf { it.portion.grams } }?.key?.let { id to it }
        }.toMap()
        ShoppingList.lines(totals, shopFoods, units, ticks.associate { it.foodId to it.grams })
    }

    /** Each recipe among [start], and recipes inside them, with what it is made of. */
    private suspend fun recipeParts(start: Collection<Long>): Map<Long, RecipeParts> {
        val out = HashMap<Long, RecipeParts>()
        val seen = HashSet<Long>()
        var frontier = start.toSet()
        repeat(ShoppingList.MAX_DEPTH) {
            val fresh = frontier - seen
            if (fresh.isEmpty()) return out
            seen += fresh
            val next = HashSet<Long>()
            foods.getAll(fresh).filter { it.source == FoodSource.RECIPE.key }.forEach { recipe ->
                val items = foods.recipeItems(recipe.id)
                val weight = recipe.cookedWeightG?.takeIf { it > 0 } ?: items.sumOf { it.grams }
                out[recipe.id] = RecipeParts(weight, items.map { ShopNeed(it.ingredientId, it.grams) })
                items.mapTo(next) { it.ingredientId }
            }
            frontier = next
        }
        return out
    }

    /** Ticks a line off at the grams it shows. */
    suspend fun tick(foodId: Long, grams: Double) = plan.tick(ShoppingTickEntity(foodId, grams, now()))

    suspend fun untick(foodId: Long) = plan.untick(foodId)

    suspend fun clearTicks() = plan.clearTicks()

    /**
     * The days the shopping list covers: the ones last picked, or the next 7 days from today (spec's default)
     * when none were or they have all passed. A list whose days have passed is done with, so its ticks go too.
     */
    suspend fun shoppingRange(): ClosedRange<LocalDate> = db.withTransaction {
        val today = food.today()
        val from = settingsDao.get(KEY_SHOP_FROM)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val to = settingsDao.get(KEY_SHOP_TO)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        if (from != null && to != null && from <= to && to >= today) return@withTransaction from..to
        if (from != null || to != null) plan.clearTicks()
        val fresh = today..today.plusDays(DEFAULT_SHOP_DAYS - 1)
        putRange(fresh)
        fresh
    }

    /**
     * Picks the days the shopping list covers. Days that do not overlap the last ones start a new list, so the old
     * ticks go.
     */
    suspend fun setShoppingRange(range: ClosedRange<LocalDate>) = db.withTransaction {
        if (range.start > range.endInclusive) return@withTransaction
        val from = settingsDao.get(KEY_SHOP_FROM)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val to = settingsDao.get(KEY_SHOP_TO)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val overlaps = from != null && to != null && range.start <= to && range.endInclusive >= from
        if (!overlaps) plan.clearTicks()
        putRange(range)
    }

    private suspend fun putRange(range: ClosedRange<LocalDate>) {
        settingsDao.put(FoodSettingEntity(KEY_SHOP_FROM, range.start.toString()))
        settingsDao.put(FoodSettingEntity(KEY_SHOP_TO, range.endInclusive.toString()))
    }

    // --- Batch cooking ---

    /** Every batch, newest first, with how much of it has a slot. */
    val batches: Flow<List<Batch>> = plan.batchesFlow().map { rows -> rows.map { it.toBatch() } }

    /**
     * "Cook a recipe" (spec): [portions] portions of the recipe on [day], one portion to each of [slots] (as many
     * as there are portions); the rest stay on the batch, frozen. The portion size is the recipe's own (its
     * finished weight over its portion count), so cooking more portions buys more. Returns the batch's id, or
     * null for a recipe without a portion count, or no portions.
     */
    suspend fun cook(recipeId: Long, portions: Int, day: LocalDate, slots: List<Pair<LocalDate, MealSlot>>): Long? = db.withTransaction {
        if (portions <= 0) return@withTransaction null
        val recipe = foods.get(recipeId)?.takeIf { it.source == FoodSource.RECIPE.key } ?: return@withTransaction null
        val portionGrams = foods.units(recipeId).firstOrNull { it.name == FoodRepository.PORTION_UNIT }?.grams
            ?.takeIf { it > 0 } ?: return@withTransaction null
        val batch = PlanBatchEntity(
            recipeId = recipe.id, name = recipe.name, day = day.toString(), portions = portions, portionGrams = portionGrams,
            kcal100 = recipe.kcal100, protein100 = recipe.protein100, carbs100 = recipe.carbs100, fat100 = recipe.fat100,
            isLiquid = recipe.isLiquid, createdAt = now(),
        )
        val id = plan.insertBatch(batch)
        slots.distinct().take(portions).forEach { (d, s) -> insertPortion(batch.copy(id = id), d, s, 1.0) }
        id
    }

    /** Plans one portion of a batch's frozen ones (or what is left, when less) for [slot] of [day]. */
    suspend fun planPortion(batchId: Long, day: LocalDate, slot: MealSlot): Long? = db.withTransaction {
        val row = plan.batches().firstOrNull { it.batch.id == batchId } ?: return@withTransaction null
        val left = MealPlan.portionsLeft(row.batch.portions, row.batch.portionGrams, row.usedGrams)
        if (left <= 0) return@withTransaction null
        insertPortion(row.batch, day, slot, minOf(1.0, left))
    }

    private suspend fun insertPortion(batch: PlanBatchEntity, day: LocalDate, slot: MealSlot, count: Double): Long = plan.insert(
        PlanItemEntity(
            day = day.toString(), slot = slot.key, foodId = batch.recipeId, name = batch.name, grams = batch.portionGrams * count,
            unitName = FoodRepository.PORTION_UNIT, unitCount = count, kcal100 = batch.kcal100, protein100 = batch.protein100,
            carbs100 = batch.carbs100, fat100 = batch.fat100, isLiquid = batch.isLiquid, batchId = batch.id,
            position = plan.maxPosition(day.toString()) + 1, createdAt = now(),
        ),
    )

    /**
     * Removes a batch and its portions still only planned. Portions eaten or skipped keep their values and lose the
     * link; their log entries are untouched.
     */
    suspend fun removeBatch(batchId: Long) = db.withTransaction {
        plan.deletePlannedOfBatch(batchId)
        plan.deleteBatch(batchId)
    }

    companion object {
        const val DEFAULT_SHOP_DAYS = 7L
        private const val GRAMS_EPS = 1e-6
        private const val KEY_SHOP_FROM = "shop_from"
        private const val KEY_SHOP_TO = "shop_to"
    }
}

private fun PlanItemRow.toItem() = PlanItem(
    id = item.id, day = LocalDate.parse(item.day), slot = MealSlot.fromKey(item.slot), foodId = item.foodId, name = item.name,
    brand = item.brand, portion = Portion(item.grams, item.unitName, item.unitCount),
    per100 = Macros(item.kcal100, item.protein100, item.carbs100, item.fat100), isLiquid = item.isLiquid, batchId = item.batchId,
    state = MealPlan.shownState(PlanState.fromKey(item.state), logged),
)

private fun BatchRow.toBatch() = Batch(
    id = batch.id, recipeId = batch.recipeId, name = batch.name, day = LocalDate.parse(batch.day), portions = batch.portions,
    portionGrams = batch.portionGrams, per100 = Macros(batch.kcal100, batch.protein100, batch.carbs100, batch.fat100),
    isLiquid = batch.isLiquid, usedGrams = usedGrams,
)
