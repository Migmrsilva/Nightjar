package fitness.food.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class NutritionLogicTest {
    private val eps = 1e-9

    private fun assertMacros(expected: Macros, actual: Macros, delta: Double = eps) {
        assertEquals("kcal", expected.kcal, actual.kcal, delta)
        assertEquals("protein", expected.proteinG, actual.proteinG, delta)
        assertEquals("carbs", expected.carbsG, actual.carbsG, delta)
        assertEquals("fat", expected.fatG, actual.fatG, delta)
    }

    // --- Macros ---

    @Test
    fun amountScalesPer100Values() {
        val chicken = Macros(165.0, 31.0, 0.0, 3.6)
        assertMacros(Macros(247.5, 46.5, 0.0, 5.4), Macros.forAmount(chicken, 150.0))
        assertMacros(Macros.ZERO, Macros.forAmount(chicken, 0.0))
    }

    @Test
    fun aHandCalculatedDayAddsUp() {
        // 60 g oats, 250 g skyr, 150 g chicken, 200 g cooked rice: worked out by hand.
        val oats = Macros.forAmount(Macros(372.0, 13.5, 58.7, 7.0), 60.0) // 223.2 kcal, 8.1 P, 35.22 C, 4.2 F
        val skyr = Macros.forAmount(Macros(63.0, 11.0, 4.0, 0.2), 250.0) // 157.5, 27.5, 10.0, 0.5
        val chicken = Macros.forAmount(Macros(165.0, 31.0, 0.0, 3.6), 150.0) // 247.5, 46.5, 0.0, 5.4
        val rice = Macros.forAmount(Macros(130.0, 2.7, 28.0, 0.3), 200.0) // 260.0, 5.4, 56.0, 0.6
        assertMacros(Macros(888.2, 87.5, 101.22, 10.7), listOf(oats, skyr, chicken, rice).total(), 1e-9)
    }

    @Test
    fun householdUnitBecomesGrams() {
        val egg = Portion.ofUnit("egg", 60.0, 2.0)
        assertEquals(120.0, egg.grams, eps)
        assertEquals("egg", egg.unitName)
        assertEquals(2.0, egg.unitCount!!, eps)
        assertEquals(30.0, Portion.ofUnit("spoon", 20.0, 1.5).grams, eps)
    }

    @Test
    fun proteinDensity() {
        assertEquals(20.0, Macros(100.0, 20.0, 0.0, 0.0).proteinPer100Kcal!!, eps)
        assertNull(Macros(0.0, 0.0, 0.0, 0.0).proteinPer100Kcal)
    }

    // --- Targets ---

    @Test
    fun mifflinStJeorMale() {
        // 10 x 80 + 6.25 x 180 - 5 x 30 + 5 = 800 + 1125 - 150 + 5 = 1780.
        val stats = BodyStats(Sex.MALE, age = 30, heightCm = 180.0, weightKg = 80.0)
        assertEquals(1780.0, Targets.bmr(stats), eps)
        assertEquals(1780.0 * 1.55, Targets.maintenance(stats, ActivityLevel.MODERATE), eps)
    }

    @Test
    fun mifflinStJeorFemale() {
        // 10 x 60 + 6.25 x 165 - 5 x 40 - 161 = 600 + 1031.25 - 200 - 161 = 1270.25.
        val stats = BodyStats(Sex.FEMALE, age = 40, heightCm = 165.0, weightKg = 60.0)
        assertEquals(1270.25, Targets.bmr(stats), eps)
    }

    @Test
    fun suggestionRoundsAndAppliesAdjustment() {
        val stats = BodyStats(Sex.MALE, age = 30, heightCm = 180.0, weightKg = 80.0)
        // 1780 x 1.55 = 2759 -> 2760; protein 80 x 2.0 = 160.
        assertEquals(FoodTargets(2760, 160), Targets.suggest(stats, ActivityLevel.MODERATE))
        // A 300 kcal deficit: 2459 -> 2460; protein at 1.8 g/kg = 144.
        assertEquals(FoodTargets(2460, 144), Targets.suggest(stats, ActivityLevel.MODERATE, 1.8, -300))
    }

    @Test
    fun remainingGoesNegativeWhenPassed() {
        val r = Remaining.of(FoodTargets(2000, 150), Macros(2100.0, 160.0, 0.0, 0.0))
        assertEquals(-100.0, r.kcal, eps)
        assertEquals(-10.0, r.proteinG, eps)
    }

    // --- Meal slots ---

    @Test
    fun slotForTime() {
        assertEquals(MealSlot.BREAKFAST, MealSlot.forTime(LocalTime.of(7, 30)))
        assertEquals(MealSlot.LUNCH, MealSlot.forTime(LocalTime.of(12, 0)))
        assertEquals(MealSlot.SNACKS, MealSlot.forTime(LocalTime.of(16, 0)))
        assertEquals(MealSlot.DINNER, MealSlot.forTime(LocalTime.of(19, 15)))
        assertEquals(MealSlot.SNACKS, MealSlot.forTime(LocalTime.of(23, 0)))
        assertEquals(MealSlot.SNACKS, MealSlot.forTime(LocalTime.of(1, 0)))
        assertEquals(MealSlot.BREAKFAST, MealSlot.forTime(LocalTime.of(4, 0)))
    }

    @Test
    fun slotKeysRoundTrip() {
        MealSlot.entries.forEach { assertEquals(it, MealSlot.fromKey(it.key)) }
        assertEquals(MealSlot.SNACKS, MealSlot.fromKey("nonsense"))
        assertEquals(MealSlot.SNACKS, MealSlot.fromKey(null))
    }

    // --- What fits ---

    private fun candidate(key: String, kcal: Double, protein: Double, vararg foods: Long, meal: Boolean = false) =
        FitCandidate(key, key, Macros(kcal, protein, 0.0, 0.0), foods.toSet(), meal)

    @Test
    fun whatFitsRanksByProteinFillThenCalories() {
        val remaining = Remaining(kcal = 600.0, proteinG = 40.0)
        val ranked = WhatFits.rank(
            listOf(
                candidate("skyr", 160.0, 28.0, 1),
                candidate("chicken rice", 550.0, 45.0, 2, 3, meal = true),
                candidate("shake", 130.0, 25.0, 4),
                candidate("steak dinner", 900.0, 60.0, 5, meal = true), // over the calories left
                candidate("apple", 80.0, 0.3, 6),
                candidate("tuna", 120.0, 28.0, 7),
            ),
            remaining,
        )
        assertEquals(listOf("chicken rice", "tuna", "skyr", "shake", "apple"), ranked.map { it.candidate.key })
        assertEquals(1.0, ranked[0].proteinFill, eps) // 45 g covers all 40
        assertEquals(0.7, ranked[1].proteinFill, eps)
    }

    @Test
    fun whatFitsLeavesOutExcludedFoods() {
        val ranked = WhatFits.rank(
            listOf(candidate("tuna", 120.0, 28.0, 7), candidate("tuna salad", 300.0, 30.0, 7, 8, meal = true), candidate("eggs", 150.0, 12.0, 9)),
            Remaining(600.0, 40.0),
            excluded = setOf(7L),
        )
        assertEquals(listOf("eggs"), ranked.map { it.candidate.key })
    }

    @Test
    fun whatFitsIsEmptyOnceProteinOrCaloriesAreUsedUp() {
        val list = listOf(candidate("tuna", 120.0, 28.0, 7))
        assertTrue(WhatFits.rank(list, Remaining(600.0, 0.0)).isEmpty())
        assertTrue(WhatFits.rank(list, Remaining(0.0, 30.0)).isEmpty())
        assertTrue(WhatFits.rank(list, Remaining(100.0, 30.0)).isEmpty())
    }

    @Test
    fun whatFitsKeepsTheLimit() {
        val list = (1..10).map { candidate("c$it", 100.0 + it, 10.0, it.toLong()) }
        assertEquals(3, WhatFits.rank(list, Remaining(2000.0, 100.0), limit = 3).size)
    }

    // --- Recipes ---

    @Test
    fun recipePer100UsesRawWeightWhenNoCookedWeight() {
        val ingredients = listOf(
            Ingredient(Macros(130.0, 2.7, 28.0, 0.3), 300.0), // cooked rice: 390, 8.1, 84, 0.9
            Ingredient(Macros(165.0, 31.0, 0.0, 3.6), 200.0), // chicken: 330, 62, 0, 7.2
        )
        assertMacros(Macros(720.0, 70.1, 84.0, 8.1), Recipes.total(ingredients))
        // 500 g in the pot: per 100 g = total / 5.
        assertMacros(Macros(144.0, 14.02, 16.8, 1.62), Recipes.per100(ingredients)!!)
        assertEquals(250.0, Recipes.portionGrams(ingredients, 2)!!, eps)
    }

    @Test
    fun recipePer100UsesCookedWeight() {
        // 100 g dry rice (350 kcal) takes up water to 300 g cooked.
        val ingredients = listOf(Ingredient(Macros(350.0, 7.0, 78.0, 1.0), 100.0))
        assertMacros(Macros(350.0 / 3, 7.0 / 3, 26.0, 1.0 / 3), Recipes.per100(ingredients, cookedWeightG = 300.0)!!)
        assertEquals(100.0, Recipes.portionGrams(ingredients, 3, cookedWeightG = 300.0)!!, eps)
    }

    @Test
    fun emptyRecipeHasNoValues() {
        assertNull(Recipes.per100(emptyList()))
        assertNull(Recipes.portionGrams(emptyList(), 2))
        assertNull(Recipes.portionGrams(listOf(Ingredient(Macros.ZERO, 100.0)), 0))
    }
}
