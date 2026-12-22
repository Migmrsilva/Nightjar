package fitness.food.data

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import fitness.food.logic.FoodTargets
import fitness.food.logic.Macros
import fitness.food.logic.MealPlan
import fitness.food.logic.MealSlot
import fitness.food.logic.PlanState
import fitness.food.logic.Portion
import fitness.food.logic.ShopLine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class PlanRepositoryTest {
    private lateinit var db: FoodDatabase
    private lateinit var repo: FoodRepository
    private val plan get() = repo.plan

    // Wednesday 2 December 2026, 10:00 in Berlin.
    private var clock = 1_796_202_000_000L
    private val zone = ZoneId.of("Europe/Berlin")
    private val eps = 1e-9

    private val wed = LocalDate.of(2026, 12, 2)
    private val thu = wed.plusDays(1)
    private val fri = wed.plusDays(2)
    private val sat = wed.plusDays(3)
    private val sun = wed.plusDays(4)
    private val mon = wed.plusDays(5)
    private val tue = wed.plusDays(6)

    private val egg = Macros(143.0, 12.6, 0.7, 9.5)
    private val oats = Macros(372.0, 13.5, 58.7, 7.0)
    private val chicken = Macros(165.0, 31.0, 0.0, 3.6)
    private val rice = Macros(130.0, 2.7, 28.0, 0.3)
    private val sauce = Macros(30.0, 1.5, 5.0, 0.2)
    private val milk = Macros(47.0, 3.4, 4.8, 1.5)

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, FoodDatabase::class.java)
            .allowMainThreadQueries().build()
        repo = FoodRepository(db, now = { clock }, zone = { zone })
    }

    @After
    fun close() = db.close()

    private fun custom(name: String, per100: Macros, units: List<Pair<String, Double>> = emptyList(), liquid: Boolean = false) =
        runBlocking { repo.addCustomFood(name, null, null, per100, liquid, units) }

    private fun assertMacros(expected: Macros, actual: Macros) {
        assertEquals("kcal", expected.kcal, actual.kcal, eps)
        assertEquals("protein", expected.proteinG, actual.proteinG, eps)
        assertEquals("carbs", expected.carbsG, actual.carbsG, eps)
        assertEquals("fat", expected.fatG, actual.fatG, eps)
    }

    private suspend fun items(day: LocalDate) = plan.day(day).first().items

    @Test
    fun aPlannedDayAddsUpLikeTheLogAndEachItemLogsInOneTap() = runBlocking {
        val eggId = custom("Eggs", egg, listOf("egg" to 60.0))
        val oatsId = custom("Oats", oats)
        val chickenId = custom("Chicken breast", chicken)
        val riceId = custom("Rice", rice, listOf("spoon" to 50.0))
        val planned = listOf(
            Triple(MealSlot.BREAKFAST, eggId, Portion.ofUnit("egg", 60.0, 2.0)),
            Triple(MealSlot.BREAKFAST, oatsId, Portion(60.0)),
            Triple(MealSlot.DINNER, chickenId, Portion(150.0)),
            Triple(MealSlot.DINNER, riceId, Portion.ofUnit("spoon", 50.0, 4.0)),
        )
        planned.forEach { (slot, id, portion) -> plan.addFood(wed, slot, id, portion) }
        // The same foods logged by hand on another day.
        planned.forEach { (slot, id, portion) -> repo.log(thu, slot, id, portion) }

        val planDay = plan.day(wed).first()
        // By hand: 2 eggs 171.6 kcal, 60 g oats 223.2, 150 g chicken 247.5, 200 g rice 260.
        assertEquals(171.6 + 223.2 + 247.5 + 260.0, planDay.total.kcal, 1e-6)
        assertMacros(repo.day(thu).first().total, planDay.total)
        assertTrue("nothing is eaten until it is logged", repo.day(wed).first().entries.isEmpty())
        assertFalse(planDay.allHandled)

        planDay.items.forEach { plan.eat(it.id) }
        val logged = repo.day(wed).first()
        assertEquals(4, logged.entries.size)
        assertMacros(planDay.total, logged.total)
        assertEquals(listOf("Eggs", "Oats", "Chicken breast", "Rice"), logged.entries.map { it.name })
        assertEquals(Portion(120.0, "egg", 2.0), logged.entries.first().portion)
        assertEquals(MealSlot.DINNER, logged.entries.last().slot)
        val after = plan.day(wed).first()
        assertTrue(after.items.all { it.state == PlanState.EATEN })
        assertTrue(after.allHandled)

        // A second tap does not log it twice.
        plan.eat(after.items.first().id)
        assertEquals(4, repo.day(wed).first().entries.size)
    }

    @Test
    fun eatingAnotherAmountLogsThatAmountAndTheItemFollows() = runBlocking {
        val chickenId = custom("Chicken breast", chicken)
        val id = plan.addFood(wed, MealSlot.LUNCH, chickenId, Portion(150.0))!!
        plan.eat(id, Portion(200.0))
        val entry = repo.day(wed).first().entries.single()
        assertEquals(200.0, entry.portion.grams, eps)
        val item = plan.day(wed).first().items.single()
        assertEquals(200.0, item.portion.grams, eps)
        assertMacros(entry.macros, item.macros)
    }

    @Test
    fun deletingTheLoggedEntryPutsTheItemBackAsPlanned() = runBlocking {
        val oatsId = custom("Oats", oats)
        val id = plan.addFood(wed, MealSlot.BREAKFAST, oatsId, Portion(60.0))!!
        val entryId = plan.eat(id)!!
        repo.deleteEntry(entryId)
        assertEquals(PlanState.PLANNED, items(wed).single().state)
        plan.eat(id)
        assertEquals(1, repo.day(wed).first().entries.size)
    }

    @Test
    fun skippingCountsAsHandledAndLeavesTheTotals() = runBlocking {
        val oatsId = custom("Oats", oats)
        val chickenId = custom("Chicken breast", chicken)
        val a = plan.addFood(wed, MealSlot.BREAKFAST, oatsId, Portion(60.0))!!
        val b = plan.addFood(wed, MealSlot.DINNER, chickenId, Portion(150.0))!!
        plan.eat(a)
        plan.setSkipped(b, true)
        val day = plan.day(wed).first()
        assertTrue(day.allHandled)
        assertMacros(Macros.forAmount(oats, 60.0), day.total)
        assertEquals(1, repo.day(wed).first().entries.size)
        assertFalse("the user still ticks the day", repo.dayComplete(wed).first())
        plan.setSkipped(b, false)
        assertEquals(PlanState.PLANNED, items(wed).last().state)
        // Skipping something already logged does nothing.
        plan.setSkipped(a, true)
        assertEquals(PlanState.EATEN, items(wed).first().state)
    }

    @Test
    fun aSavedMealIsPlannedFoodByFood() = runBlocking {
        val eggId = custom("Eggs", egg, listOf("egg" to 60.0))
        val oatsId = custom("Oats", oats)
        val meal = repo.createMeal("Breakfast")
        repo.addMealItem(meal, eggId, Portion.ofUnit("egg", 60.0, 2.0))
        repo.addMealItem(meal, oatsId, Portion(60.0))
        assertEquals(2, plan.addMeal(meal, thu, MealSlot.BREAKFAST))
        val day = plan.day(thu).first()
        assertEquals(listOf("Eggs", "Oats"), day.items.map { it.name })
        assertMacros(repo.savedMeals.first().single().total, day.total)
    }

    @Test
    fun aDeletedFoodDoesNotBreakThePlan() = runBlocking {
        val oatsId = custom("Oats", oats)
        plan.addFood(thu, MealSlot.BREAKFAST, oatsId, Portion(60.0))
        repo.hideFood(oatsId)
        repo.updateCustomFood(oatsId, "Oats, changed", null, Macros(1.0, 1.0, 1.0, 1.0), false)
        val item = items(thu).single()
        assertEquals("Oats", item.name)
        assertMacros(Macros.forAmount(oats, 60.0), item.macros)
    }

    @Test
    fun aDayCopiesForwardButNotIntoThePastOrBeyondTheLastWeek() = runBlocking {
        val oatsId = custom("Oats", oats)
        plan.addFood(thu, MealSlot.BREAKFAST, oatsId, Portion(60.0))
        val id = plan.addFood(thu, MealSlot.DINNER, oatsId, Portion(80.0))!!
        plan.setSkipped(id, true)
        val tooFar = MealPlan.lastPlannable(wed).plusDays(1)
        val copied = plan.copyDay(thu, listOf(fri, sat, wed.minusDays(1), tooFar))
        assertEquals(4, copied)
        assertEquals(listOf(PlanState.PLANNED, PlanState.PLANNED), items(fri).map { it.state })
        assertEquals(2, items(sat).size)
        assertTrue(items(wed.minusDays(1)).isEmpty())
        assertTrue(items(tooFar).isEmpty())
    }

    @Test
    fun aWeekCopiesForwardAddingOrReplacing() = runBlocking {
        val oatsId = custom("Oats", oats)
        val riceId = custom("Rice", rice)
        val thisWeek = MealPlan.weekStart(wed)
        val nextWeek = thisWeek.plusWeeks(1)
        // Monday (past) and Thursday of this week.
        plan.addFood(thisWeek, MealSlot.BREAKFAST, oatsId, Portion(60.0))
        plan.addFood(thu, MealSlot.BREAKFAST, oatsId, Portion(70.0))
        plan.addFood(nextWeek.plusDays(3), MealSlot.LUNCH, riceId, Portion(150.0))

        assertEquals(2, plan.copyWeek(thisWeek, nextWeek, replace = false))
        assertEquals(listOf("Rice", "Oats"), items(nextWeek.plusDays(3)).map { it.name })
        assertEquals(1, items(nextWeek).size)

        assertEquals(2, plan.copyWeek(thisWeek, nextWeek, replace = true))
        assertEquals(listOf("Oats"), items(nextWeek.plusDays(3)).map { it.name })
        assertEquals(1, items(nextWeek).size)

        // Repeat last week onto this one: today and later only.
        plan.addFood(thisWeek.minusDays(7).plusDays(4), MealSlot.DINNER, riceId, Portion(200.0))
        plan.addFood(thisWeek.minusDays(7), MealSlot.DINNER, riceId, Portion(200.0))
        assertEquals(1, plan.copyWeek(thisWeek.minusDays(7), thisWeek, replace = false))
        assertEquals(listOf("Rice"), items(fri).map { it.name })
        assertEquals("Monday is past and keeps its plan", listOf("Oats"), items(thisWeek).map { it.name })
    }

    @Test
    fun replacingKeepsWhatWasEaten() = runBlocking {
        val oatsId = custom("Oats", oats)
        val thisWeek = MealPlan.weekStart(wed)
        val id = plan.addFood(wed, MealSlot.BREAKFAST, oatsId, Portion(60.0))!!
        plan.addFood(wed, MealSlot.SNACKS, oatsId, Portion(30.0))
        plan.eat(id)
        plan.copyWeek(thisWeek.minusDays(7), thisWeek, replace = true)
        assertEquals(listOf(PlanState.EATEN), items(wed).map { it.state })
    }

    @Test
    fun whatFitsForAPlannedDayUsesWhatIsLeftAfterThePlan() = runBlocking {
        repo.setTargets(FoodTargets(2200, 150), null, null, null, 0)
        val chickenId = custom("Chicken breast", chicken)
        val oatsId = custom("Oats", oats)
        // Two logs make chicken a frequent food, at 150 g (49.5 g protein, 247.5 kcal).
        repo.log(wed.minusDays(2), MealSlot.DINNER, chickenId, Portion(150.0))
        repo.log(wed.minusDays(1), MealSlot.DINNER, chickenId, Portion(150.0))
        assertEquals("food:$chickenId", plan.whatFits(fri).first().single().candidate.key)
        // 1000 g of oats plans 3,720 kcal: nothing fits that day any more.
        plan.addFood(fri, MealSlot.BREAKFAST, oatsId, Portion(1000.0))
        assertTrue(plan.whatFits(fri).first().isEmpty())

        assertEquals(1, plan.addSuggestion("food:$chickenId", sat, MealSlot.DINNER))
        assertEquals(150.0, items(sat).single().portion.grams, eps)
        assertTrue("planning is not logging", repo.day(sat).first().entries.isEmpty())
    }

    /** The spec's "done when": a week with a batch recipe gives the list a hand calculation does. */
    @Test
    fun aWeekWithABatchGivesTheShoppingListOfAHandCalculation() = runBlocking {
        val eggId = custom("Eggs", egg, listOf("egg" to 60.0))
        val oatsId = custom("Oats", oats)
        val chickenId = custom("Chicken breast", chicken, listOf("palm" to 85.0))
        val riceId = custom("Rice", rice)
        val sauceId = custom("Tomato sauce", sauce)
        val milkId = custom("Milk", milk, liquid = true)
        // 500 g chicken, 300 g rice, 200 g sauce: 1000 g raw, 900 g cooked, 4 portions of 225 g.
        val chili = repo.saveRecipe(
            null, "Chili",
            listOf(RecipeLine(chickenId, 500.0), RecipeLine(riceId, 300.0), RecipeLine(sauceId, 200.0)),
            cookedWeightG = 900.0, portions = 4,
        )!!

        plan.addFood(wed, MealSlot.BREAKFAST, eggId, Portion.ofUnit("egg", 60.0, 2.0))
        plan.addFood(wed, MealSlot.BREAKFAST, oatsId, Portion(60.0))
        plan.addFood(thu, MealSlot.BREAKFAST, eggId, Portion.ofUnit("egg", 60.0, 3.0))
        // A batch of 6 portions on Thursday (1.5 times the recipe), three of them planned, three frozen.
        val batch = plan.cook(chili, 6, thu, listOf(thu to MealSlot.DINNER, fri to MealSlot.LUNCH, sat to MealSlot.DINNER))!!
        plan.addFood(fri, MealSlot.DINNER, riceId, Portion(150.0))
        // Chili planned as the recipe, not from the batch: 2 portions, 450 g.
        plan.addFood(sun, MealSlot.LUNCH, chili, Portion.ofUnit("portion", 225.0, 2.0))
        plan.addFood(mon, MealSlot.SNACKS, milkId, Portion(250.0))
        plan.setSkipped(plan.addFood(tue, MealSlot.BREAKFAST, oatsId, Portion(100.0))!!, true)
        // The day after the list's last day.
        plan.addFood(tue.plusDays(1), MealSlot.BREAKFAST, eggId, Portion(120.0))

        val list = plan.shoppingList(wed, tue).first().associateBy { it.name }
        // By hand: the batch is 1350 g of a 900 g pot, 1.5 times every ingredient; the 450 g of chili is half.
        // Chicken 750 + 250, rice 450 + 150 + 150, sauce 300 + 100, eggs 120 + 180, oats 60, milk 250 ml.
        assertEquals(setOf("Chicken breast", "Rice", "Tomato sauce", "Eggs", "Oats", "Milk"), list.keys)
        assertEquals(1000.0, list.getValue("Chicken breast").grams, eps)
        assertEquals(750.0, list.getValue("Rice").grams, eps)
        assertEquals(400.0, list.getValue("Tomato sauce").grams, eps)
        assertEquals(300.0, list.getValue("Eggs").grams, eps)
        assertEquals(60.0, list.getValue("Oats").grams, eps)
        assertEquals(250.0, list.getValue("Milk").grams, eps)
        assertTrue(list.getValue("Milk").isLiquid)
        assertEquals("egg", list.getValue("Eggs").unitName)
        assertEquals(5.0, list.getValue("Eggs").unitCount!!, eps)
        assertNull(list.getValue("Chicken breast").unitName)

        val frozen = plan.batches.first().single()
        assertEquals(batch, frozen.id)
        assertEquals(3.0, frozen.portionsLeft, eps)
        assertEquals(225.0, frozen.portionGrams, eps)

        // Breakfast eaten on Wednesday is bought already: the eggs line drops to Thursday's 3.
        items(wed).forEach { plan.eat(it.id) }
        val after = plan.shoppingList(wed, tue).first().associateBy { it.name }
        assertEquals(180.0, after.getValue("Eggs").grams, eps)
        assertNull(after["Oats"])
        // A list from Friday on has no batch in it: it was cooked on Thursday.
        val fromFriday = plan.shoppingList(fri, tue).first().associateBy { it.name }
        assertEquals(250.0, fromFriday.getValue("Chicken breast").grams, eps)
    }

    @Test
    fun ticksAreKeptAndShowWhatIsStillToBuy() = runBlocking {
        val eggId = custom("Eggs", egg, listOf("egg" to 60.0))
        plan.addFood(thu, MealSlot.BREAKFAST, eggId, Portion.ofUnit("egg", 60.0, 3.0))
        plan.tick(eggId, 180.0)
        assertTrue(line(eggId).ticked)
        plan.addFood(fri, MealSlot.BREAKFAST, eggId, Portion.ofUnit("egg", 60.0, 2.0))
        val grown = line(eggId)
        assertFalse(grown.ticked)
        assertEquals(120.0, grown.stillToBuy!!, eps)
        plan.untick(eggId)
        assertNull(line(eggId).tickedGrams)
    }

    private suspend fun line(foodId: Long): ShopLine = plan.shoppingList(wed, tue).first().single { it.foodId == foodId }

    @Test
    fun theListCoversTheNextSevenDaysUntilOtherDaysArePicked() = runBlocking {
        val eggId = custom("Eggs", egg)
        assertEquals(wed..tue, plan.shoppingRange())
        plan.tick(eggId, 100.0)
        plan.setShoppingRange(thu..sun)
        assertEquals(thu..sun, plan.shoppingRange())
        assertEquals("overlapping days keep the ticks", 1, db.planDao().ticksFlow().first().size)
        plan.setShoppingRange(mon.plusDays(7)..tue.plusDays(7))
        assertTrue("a list for other days starts without ticks", db.planDao().ticksFlow().first().isEmpty())

        plan.setShoppingRange(thu..sun)
        plan.tick(eggId, 100.0)
        // A week on, those days are past: back to the next seven days, ticks gone.
        clock += 7L * 24 * 3600 * 1000
        assertEquals(wed.plusDays(7)..tue.plusDays(7), plan.shoppingRange())
        assertTrue(db.planDao().ticksFlow().first().isEmpty())
    }

    @Test
    fun aBatchKeepsItsFrozenPortionsForLater() = runBlocking {
        val chickenId = custom("Chicken breast", chicken)
        val riceId = custom("Rice", rice)
        val chili = repo.saveRecipe(null, "Chili", listOf(RecipeLine(chickenId, 500.0), RecipeLine(riceId, 500.0)), null, 4)!!
        val plain = repo.saveRecipe(null, "No portions", listOf(RecipeLine(riceId, 500.0)), null, null)!!
        assertNull("a batch needs a portion count", plan.cook(plain, 4, thu, emptyList()))
        assertNull(plan.cook(chili, 0, thu, emptyList()))

        val batch = plan.cook(chili, 4, thu, listOf(thu to MealSlot.DINNER, fri to MealSlot.DINNER))!!
        val portion = items(thu).single()
        assertEquals(batch, portion.batchId)
        assertEquals(250.0, portion.portion.grams, eps)
        assertEquals("portion", portion.portion.unitName)
        assertEquals(2.0, plan.batches.first().single().portionsLeft, eps)

        // Two weeks on, a frozen portion is planned.
        val later = thu.plusWeeks(2)
        assertNotNull(plan.planPortion(batch, later, MealSlot.LUNCH))
        assertEquals(1.0, plan.batches.first().single().portionsLeft, eps)
        // A skipped portion goes back in the freezer.
        plan.setSkipped(portion.id, true)
        assertEquals(2.0, plan.batches.first().single().portionsLeft, eps)
        plan.setSkipped(portion.id, false)

        // Copying a day keeps a portion from the batch while it has some, then plans the recipe.
        plan.copyDay(fri, listOf(sat, sun))
        assertEquals(batch, items(sat).single().batchId)
        assertNull("no portions left to give", items(sun).single().batchId)
        assertEquals(0.0, plan.batches.first().single().portionsLeft, eps)
        assertNull(plan.planPortion(batch, mon, MealSlot.LUNCH))

        // Removing the batch takes its planned portions; one eaten keeps its values and its log entry.
        plan.eat(portion.id)
        plan.removeBatch(batch)
        assertTrue(plan.batches.first().isEmpty())
        val kept = items(thu).single()
        assertNull(kept.batchId)
        assertEquals(PlanState.EATEN, kept.state)
        assertTrue(items(fri).isEmpty())
        assertTrue(items(later).isEmpty())
        assertEquals("the recipe copy stays", 1, items(sun).size)
        assertEquals(1, repo.day(thu).first().entries.size)
    }
}
