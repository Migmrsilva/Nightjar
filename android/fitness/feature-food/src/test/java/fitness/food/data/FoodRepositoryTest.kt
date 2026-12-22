package fitness.food.data

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import fitness.food.logic.ActivityLevel
import fitness.food.logic.BodyStats
import fitness.food.logic.FoodTargets
import fitness.food.logic.Macros
import fitness.food.logic.MealSlot
import fitness.food.logic.Portion
import fitness.food.logic.Sex
import fitness.food.off.OffProduct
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
class FoodRepositoryTest {
    private lateinit var db: FoodDatabase
    private lateinit var repo: FoodRepository

    // Wednesday 2 December 2026, 10:00 in Berlin.
    private var clock = 1_796_202_000_000L
    private val zone = ZoneId.of("Europe/Berlin")
    private val eps = 1e-9

    private val oats = Macros(372.0, 13.5, 58.7, 7.0)
    private val skyr = Macros(63.0, 11.0, 4.0, 0.2)
    private val chicken = Macros(165.0, 31.0, 0.0, 3.6)
    private val rice = Macros(130.0, 2.7, 28.0, 0.3)

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, FoodDatabase::class.java)
            .allowMainThreadQueries().build()
        repo = FoodRepository(db, now = { clock }, zone = { zone })
    }

    @After
    fun close() = db.close()

    private val today: LocalDate get() = repo.today()

    private fun custom(name: String, per100: Macros, units: List<Pair<String, Double>> = emptyList()) =
        runBlocking { repo.addCustomFood(name, null, null, per100, false, units) }

    private fun assertMacros(expected: Macros, actual: Macros) {
        assertEquals("kcal", expected.kcal, actual.kcal, eps)
        assertEquals("protein", expected.proteinG, actual.proteinG, eps)
        assertEquals("carbs", expected.carbsG, actual.carbsG, eps)
        assertEquals("fat", expected.fatG, actual.fatG, eps)
    }

    @Test
    fun aLoggedDayMatchesTheHandCalculation() = runBlocking {
        assertEquals(LocalDate.of(2026, 12, 2), today)
        val oatsId = custom("Oats", oats)
        val skyrId = custom("Skyr", skyr, listOf("pot" to 150.0))
        val chickenId = custom("Chicken breast", chicken)
        val riceId = custom("Rice, cooked", rice, listOf("spoon" to 50.0))

        repo.log(today, MealSlot.BREAKFAST, oatsId, Portion(60.0))
        repo.log(today, MealSlot.SNACKS, skyrId, Portion.ofUnit("pot", 150.0, 1.0))
        repo.log(today, MealSlot.SNACKS, skyrId, Portion(100.0))
        repo.log(today, MealSlot.DINNER, chickenId, Portion(150.0))
        repo.log(today, MealSlot.DINNER, riceId, Portion.ofUnit("spoon", 50.0, 4.0))

        val day = repo.day(today).first()
        assertEquals(5, day.entries.size)
        // By hand: oats 223.2 / 8.1 / 35.22 / 4.2; skyr 250 g 157.5 / 27.5 / 10 / 0.5; chicken 247.5 / 46.5 / 0 / 5.4;
        // rice 200 g 260 / 5.4 / 56 / 0.6.
        assertMacros(Macros(888.2, 87.5, 101.22, 10.7), day.total)
        assertMacros(Macros(507.5, 51.9, 56.0, 6.0), day.slotTotal(MealSlot.DINNER))
        val spoon = day.slot(MealSlot.DINNER).single { it.name == "Rice, cooked" }.portion
        assertEquals("spoon", spoon.unitName)
        assertEquals(4.0, spoon.unitCount!!, eps)
        assertEquals(200.0, spoon.grams, eps)

        // The daily log for insights says the same.
        val foodDay = repo.foodDays(today, today).single()
        assertEquals(888.2, foodDay.kcal, eps)
        assertEquals(87.5, foodDay.proteinG, eps)
        assertEquals(5, foodDay.entries)
        assertEquals(10 * 60, foodDay.lastMealMinutes)
    }

    @Test
    fun loggedEntriesKeepTheirValuesWhenTheFoodChanges() = runBlocking {
        val id = custom("Protein bar", Macros(380.0, 30.0, 40.0, 10.0))
        repo.log(today, MealSlot.SNACKS, id, Portion(50.0))
        repo.updateCustomFood(id, "Protein bar", null, Macros(400.0, 33.0, 38.0, 12.0), false)
        assertEquals(190.0, repo.day(today).first().total.kcal, eps)
        repo.hideFood(id)
        assertEquals(1, repo.day(today).first().entries.size)
        // A hidden food is not offered any more.
        assertTrue(repo.searchIndex.first().rows.none { it.id == id })
    }

    @Test
    fun portionEditMoveDeleteAndUndo() = runBlocking {
        val id = custom("Rice, cooked", rice)
        val entryId = repo.log(today, MealSlot.LUNCH, id, Portion(100.0))!!
        repo.setPortion(entryId, Portion(250.0))
        repo.moveEntry(entryId, MealSlot.DINNER)
        val entry = repo.day(today).first().entries.single()
        assertEquals(MealSlot.DINNER, entry.slot)
        assertEquals(325.0, entry.macros.kcal, eps)
        repo.deleteEntry(entryId)
        assertTrue(repo.day(today).first().entries.isEmpty())
        repo.restoreEntry(entry)
        assertEquals(325.0, repo.day(today).first().total.kcal, eps)
    }

    @Test
    fun copyYesterdaysMeal() = runBlocking {
        val yesterday = today.minusDays(1)
        val oatsId = custom("Oats", oats)
        val skyrId = custom("Skyr", skyr)
        repo.log(yesterday, MealSlot.BREAKFAST, oatsId, Portion(60.0))
        repo.log(yesterday, MealSlot.BREAKFAST, skyrId, Portion(250.0))
        repo.log(yesterday, MealSlot.DINNER, skyrId, Portion(100.0))
        assertEquals(2, repo.copySlot(yesterday, today, MealSlot.BREAKFAST))
        val day = repo.day(today).first()
        assertEquals(listOf("Oats", "Skyr"), day.slot(MealSlot.BREAKFAST).map { it.name })
        assertTrue(day.slot(MealSlot.DINNER).isEmpty())
        assertEquals(223.2 + 157.5, day.total.kcal, eps)
        // Yesterday's breakfast was logged at 08:00 (the slot's usual time); the copy is at 08:00 today.
        assertEquals(8 * 60, repo.foodDays(today, today).single().lastMealMinutes)
    }

    @Test
    fun savedMealLogsAWholePlate() = runBlocking {
        val chickenId = custom("Chicken breast", chicken)
        val riceId = custom("Rice, cooked", rice)
        repo.log(today, MealSlot.DINNER, chickenId, Portion(150.0))
        repo.log(today, MealSlot.DINNER, riceId, Portion(200.0))
        val mealId = repo.saveSlotAsMeal("Chicken and rice", today, MealSlot.DINNER)!!
        val meal = repo.savedMeals.first().single()
        assertEquals("Chicken and rice", meal.name)
        assertEquals(507.5, meal.total.kcal, eps)

        val tomorrow = today.plusDays(1)
        assertEquals(2, repo.logMeal(mealId, tomorrow, MealSlot.LUNCH))
        assertEquals(507.5, repo.day(tomorrow).first().slotTotal(MealSlot.LUNCH).kcal, eps)

        val itemId = meal.items.first { it.name == "Rice, cooked" }.id
        repo.setMealItemPortion(itemId, Portion(100.0))
        assertEquals(377.5, repo.savedMeals.first().single().total.kcal, eps)
        repo.removeMealItem(itemId)
        assertEquals(247.5, repo.savedMeals.first().single().total.kcal, eps)
        assertNull(repo.saveSlotAsMeal("Empty", today, MealSlot.BREAKFAST))
    }

    @Test
    fun recipeValuesPerHundredGramsAndPortion() = runBlocking {
        val chickenId = custom("Chicken breast", chicken)
        val riceId = custom("Rice, cooked", rice)
        val recipeId = repo.saveRecipe(null, "Chicken rice bowl", listOf(RecipeLine(riceId, 300.0), RecipeLine(chickenId, 200.0)), null, 2)!!
        val recipe = repo.foodNow(recipeId)!!
        assertEquals(FoodSource.RECIPE, recipe.source)
        assertMacros(Macros(144.0, 14.02, 16.8, 1.62), recipe.per100)
        val portion = recipe.units.single()
        assertEquals(FoodRepository.PORTION_UNIT, portion.name)
        assertEquals(250.0, portion.grams, eps)

        // Changing an ingredient works the recipe out again.
        repo.updateCustomFood(chickenId, "Chicken breast", null, Macros(150.0, 30.0, 0.0, 2.0), false)
        assertEquals((390.0 + 300.0) / 5, repo.foodNow(recipeId)!!.per100.kcal, eps)
    }

    @Test
    fun targetsRoundTrip() = runBlocking {
        assertNull(repo.settings.first().targets)
        val stats = BodyStats(Sex.MALE, 30, 180.0, 80.0)
        repo.setTargets(FoodTargets(2760, 160), stats, ActivityLevel.MODERATE, 2.0, 0)
        val settings = repo.settings.first()
        assertEquals(FoodTargets(2760, 160), settings.targets)
        assertEquals(stats, settings.stats)
        assertEquals(ActivityLevel.MODERATE, settings.activity)
        assertEquals(2.0, settings.proteinPerKg!!, eps)
    }

    @Test
    fun whatFitsUsesMealsAndFrequentFoodsAndSkipsExcluded() = runBlocking {
        repo.setTargets(FoodTargets(2000, 150), null, null, null, 0)
        val chickenId = custom("Chicken breast", chicken)
        val riceId = custom("Rice, cooked", rice)
        val skyrId = custom("Skyr", skyr)
        val yesterday = today.minusDays(1)
        repo.log(yesterday, MealSlot.DINNER, chickenId, Portion(150.0))
        repo.log(yesterday, MealSlot.DINNER, riceId, Portion(200.0))
        repo.saveSlotAsMeal("Chicken and rice", yesterday, MealSlot.DINNER)
        repeat(2) { repo.log(yesterday, MealSlot.SNACKS, skyrId, Portion(250.0)) }

        // Today: 1500 kcal and 110 g protein left after this.
        val bigId = custom("Lunch", Macros(500.0, 40.0, 50.0, 10.0))
        repo.log(today, MealSlot.LUNCH, bigId, Portion(100.0))
        val fits = repo.whatFits(today).first()
        // The meal covers 51.9 of the 110 g left; skyr 27.5.
        assertEquals(listOf("Chicken and rice", "Skyr"), fits.map { it.candidate.name })

        repo.setExcluded(riceId, true)
        assertEquals(listOf("Skyr"), repo.whatFits(today).first().map { it.candidate.name })
        assertEquals(listOf("Rice, cooked"), repo.excludedFoods.first().map { it.name })
    }

    @Test
    fun recentAndFrequentFoods() = runBlocking {
        val a = custom("Apple", Macros(52.0, 0.3, 14.0, 0.2))
        val b = custom("Banana", Macros(89.0, 1.1, 23.0, 0.3))
        repo.log(today, MealSlot.SNACKS, a, Portion(150.0))
        clock += 60_000
        repo.log(today, MealSlot.SNACKS, b, Portion(120.0))
        clock += 60_000
        repo.log(today, MealSlot.SNACKS, a, Portion(180.0))
        val recent = repo.recentFoods().first()
        assertEquals(listOf("Apple", "Banana"), recent.recent.map { it.food.name })
        assertEquals(180.0, recent.recent.first().lastPortion!!.grams, eps)
        assertEquals(listOf("Apple"), recent.frequent.map { it.food.name })
        assertEquals(mapOf(a to 2, b to 1), repo.searchIndex.first().uses)
    }

    @Test
    fun productsAreCachedByBarcode() = runBlocking {
        val product = OffProduct("8710400000000", "Skyr naturel", "Brand", skyr, false, 150.0, "1 pot (150 g)")
        val id = repo.saveProduct(product)
        val found = repo.foodForBarcode("8710400000000")
        assertNotNull(found)
        assertEquals(id, found!!.id)
        assertEquals(FoodSource.OPEN_FOOD_FACTS, found.source)
        assertEquals(listOf(FoodRepository.SERVING_UNIT to 150.0), found.units.map { it.name to it.grams })
        // A second lookup refreshes the same row and keeps one serving unit.
        assertEquals(id, repo.saveProduct(product.copy(per100 = Macros(60.0, 10.0, 4.0, 0.0))))
        val again = repo.foodNow(id)!!
        assertEquals(60.0, again.per100.kcal, eps)
        assertEquals(1, again.units.size)
        assertNull(repo.foodForBarcode("0000000000000"))
    }

    @Test
    fun lateSnackOnYesterdaysPage() = runBlocking {
        val id = custom("Crackers", Macros(400.0, 10.0, 70.0, 8.0))
        clock += 15 * 3600 * 1000L // 01:00 on Thursday
        val yesterday = today.minusDays(1)
        repo.log(yesterday, MealSlot.SNACKS, id, Portion(30.0))
        assertEquals(25 * 60, repo.foodDays(yesterday, yesterday).single().lastMealMinutes)
    }

    @Test
    fun aDayTickedCompleteSaysSoInTheDailyLog() = runBlocking {
        val id = custom("Protein bar", Macros(380.0, 30.0, 40.0, 10.0))
        val yesterday = today.minusDays(1)
        repo.log(yesterday, MealSlot.SNACKS, id, Portion(50.0))
        repo.log(today, MealSlot.SNACKS, id, Portion(50.0))
        assertFalse(repo.dayComplete(yesterday).first())
        assertFalse(repo.foodDays(yesterday, today).any { it.complete })

        repo.setDayComplete(yesterday, true)
        assertTrue(repo.dayComplete(yesterday).first())
        assertEquals(listOf(true, false), repo.foodDays(yesterday, today).sortedBy { it.date }.map { it.complete })
        // Ticking twice keeps one mark; a tick on a day without food adds no food day.
        repo.setDayComplete(yesterday, true)
        repo.setDayComplete(today.minusDays(5), true)
        assertEquals(2, repo.foodDays(today.minusDays(5), today).size)

        repo.setDayComplete(yesterday, false)
        assertFalse(repo.dayComplete(yesterday).first())
        assertFalse(repo.foodDays(yesterday, yesterday).single().complete)
    }

    @Test
    fun proteinTargetIsNullUntilTargetsAreSet() = runBlocking {
        assertNull(repo.proteinTargetG())
        repo.setTargets(FoodTargets(2600, 165), null, null, null, 0)
        assertEquals(165, repo.proteinTargetG())
    }

    @Test
    fun holdingWeightNeedsTargetsWithoutACalorieAdjustment() = runBlocking {
        assertFalse(repo.holdsWeight())
        repo.setTargets(FoodTargets(2600, 165), null, null, null, 0)
        assertTrue(repo.holdsWeight())
        repo.setTargets(FoodTargets(2100, 165), null, null, null, -500)
        assertFalse(repo.holdsWeight())
    }

    @Test
    fun aWhatFitsSuggestionLogsInOneTap() = runBlocking {
        val chickenId = custom("Chicken breast", chicken)
        val riceId = custom("Rice, cooked", rice)
        val yesterday = today.minusDays(1)
        repo.log(yesterday, MealSlot.DINNER, chickenId, Portion(180.0))
        assertEquals(180.0, repo.lastPortion(chickenId)!!.grams, eps)
        assertNull(repo.lastPortion(riceId))

        val mealId = repo.createMeal("Chicken and rice")
        repo.addMealItem(mealId, chickenId, Portion(150.0))
        repo.addMealItem(mealId, riceId, Portion(200.0))

        // A food never logged has no amount to repeat, and a malformed key logs nothing.
        assertEquals(0, repo.logSuggestion("food:$riceId", today, MealSlot.LUNCH))
        assertEquals(0, repo.logSuggestion("nonsense", today, MealSlot.LUNCH))
        // A food comes in at its last amount, a saved meal as all its items.
        assertEquals(1, repo.logSuggestion("food:$chickenId", today, MealSlot.LUNCH))
        assertEquals(2, repo.logSuggestion("meal:$mealId", today, MealSlot.DINNER))

        val day = repo.day(today).first()
        assertEquals(3, day.entries.size)
        assertEquals(180.0, day.slot(MealSlot.LUNCH).single().portion.grams, eps)
        assertMacros(
            Macros.forAmount(chicken, 180.0) + Macros.forAmount(chicken, 150.0) + Macros.forAmount(rice, 200.0),
            day.total,
        )
        val first = day.entries.first()
        assertEquals(first, repo.entry(first.id).first())
    }

    // --- Everyday foods (USDA) ---

    private fun usdaLine(id: String, name: String, category: Int, kcal: Double, portions: String, liquid: Boolean = false) =
        listOf(id, name, category, kcal, "2.69", "28.17", "0.28", if (liquid) 1 else 0, portions).joinToString("\t")

    private val usdaV1 = listOf(
        "# header",
        usdaLine("168878", "Rice, white, long-grain, regular, enriched, cooked", 20, 130.0, "cup=158"),
        usdaLine("171477", "Chicken, breast, meat only, cooked, roasted", 5, 165.0, "cup, chopped or diced=140"),
        usdaLine("173944", "Bananas, raw", 9, 89.0, "medium (7\" to 7-7/8\" long)=118;cup, sliced=150"),
        usdaLine("171265", "Milk, whole, 3.25% milkfat, with added vitamin D", 1, 61.0, "cup=244", liquid = true),
    ).joinToString("\n")

    private suspend fun usdaFood(fdcId: String) = repo.foodNow(db.foodDao().bySource(FoodSource.USDA.key, fdcId)!!.id)!!

    @Test
    fun everydayFoodsImportOnceWithHandPortionsFirst() = runBlocking {
        assertEquals(4, repo.importEverydayFoodsIfNeeded("test@1") { usdaV1 })
        // Already imported: the file is not even read.
        assertEquals(0, repo.importEverydayFoodsIfNeeded("test@1") { error("read again") })
        assertEquals(4, repo.foodCount(FoodSource.USDA).first())

        val rice = usdaFood("168878")
        assertEquals(listOf("fist" to 158.0, "cupped hand" to 79.0, "cup" to 158.0), rice.units.map { it.name to it.grams })
        assertEquals(FoodSource.USDA, rice.source)
        assertTrue(!rice.valuesEditable)
        assertMacros(Macros(130.0, 2.69, 28.17, 0.28), rice.per100)
        assertEquals(listOf("palm", "cup, chopped or diced"), usdaFood("171477").units.map { it.name })
        assertEquals(listOf("fist", "cupped hand", "medium (7\" to 7-7/8\" long)", "cup, sliced"), usdaFood("173944").units.map { it.name })
        val milk = usdaFood("171265")
        assertTrue(milk.isLiquid)
        assertEquals(listOf("cup"), milk.units.map { it.name })

        // Search finds them, cooked forms and whole words first.
        val index = repo.searchIndex.first()
        val found = fitness.food.logic.FoodSearch.rank(index.prepared, "chicken breast", index.uses)
        assertEquals(listOf(usdaFood("171477").id), found.map { it.id })
    }

    @Test
    fun theBundledEverydayListImports() = runBlocking {
        val text = java.io.File("src/main/assets/${fitness.food.usda.UsdaFoods.ASSET}").readText()
        val started = System.nanoTime()
        assertEquals(4379, repo.importEverydayFoodsIfNeeded { text })
        val seconds = (System.nanoTime() - started) / 1e9
        assertTrue("import took $seconds s", seconds < 30)
        assertEquals(0, repo.importEverydayFoodsIfNeeded { error("read again") })
        val rice = usdaFood("168878")
        assertEquals(listOf("fist", "cupped hand", "cup"), rice.units.map { it.name })
        assertEquals("palm", usdaFood("171477").units.first().name)
        assertEquals(4379, repo.searchIndex.first().rows.size)
    }

    @Test
    fun aNewEverydayListKeepsWhatTheUserChanged() = runBlocking {
        repo.importEverydayFoodsIfNeeded("test@1") { usdaV1 }
        val rice = usdaFood("168878")
        val chicken = usdaFood("171477")
        repo.log(today, MealSlot.LUNCH, rice.id, Portion.ofUnit("fist", 158.0, 1.0))
        repo.hideFood(chicken.id)
        repo.setExcluded(rice.id, true)
        repo.addUnit(rice.id, "bowl", 300.0)

        val v2 = usdaV1.replace("cooked\t20\t130.0", "cooked\t20\t131.0") +
            "\n" + usdaLine("170567", "Nuts, almonds", 12, 579.0, "cup, whole=143")
        assertEquals(1, repo.importEverydayFoodsIfNeeded("test@2") { v2 })

        val after = usdaFood("168878")
        assertEquals(131.0, after.per100.kcal, eps)
        assertTrue(after.excluded)
        assertEquals(listOf("fist", "cupped hand", "cup", "bowl"), after.units.map { it.name })
        assertTrue(usdaFood("171477").hidden)
        assertEquals(listOf("small handful" to 28.0, "cup, whole" to 143.0), usdaFood("170567").units.map { it.name to it.grams })
        // The day already logged keeps the value it was logged with.
        assertEquals(130.0, repo.day(today).first().entries.single().per100.kcal, eps)
    }
}
