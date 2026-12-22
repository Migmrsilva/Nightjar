package fitness.food.logic

import fitness.food.usda.UsdaCategory
import fitness.food.usda.UsdaPortion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HandPortionsTest {
    private val eps = 1e-9

    private fun units(category: Int, name: String, vararg portions: Pair<String, Double>, liquid: Boolean = false) =
        HandPortions.forFood(category, name, liquid, portions.map { UsdaPortion(it.first, it.second) })
            .associate { it.name to it.grams }

    @Test
    fun meatAndFishGetAPalm() {
        assertEquals(mapOf("palm" to 85.0), units(UsdaCategory.POULTRY, "Chicken, breast, cooked", "cup, diced" to 140.0))
        assertEquals(mapOf("palm" to 85.0), units(UsdaCategory.FISH_AND_SHELLFISH, "Salmon, cooked"))
        assertEquals(mapOf("palm" to 85.0), units(UsdaCategory.BEEF, "Beef, ground, cooked"))
    }

    @Test
    fun cookedGrainsGetAFistAndACuppedHand() {
        val rice = units(UsdaCategory.GRAINS_AND_PASTA, "Rice, white, cooked", "cup" to 158.0)
        assertEquals(158.0, rice.getValue("fist"), eps)
        assertEquals(79.0, rice.getValue("cupped hand"), eps)
        assertEquals(2, rice.size)
    }

    @Test
    fun dryGrainsAndBeansGetNoFist() {
        assertTrue(units(UsdaCategory.GRAINS_AND_PASTA, "Oats", "cup" to 81.0).isEmpty())
        assertTrue(units(UsdaCategory.GRAINS_AND_PASTA, "Rice, white, raw", "cup" to 185.0).isEmpty())
        assertTrue(units(UsdaCategory.LEGUMES, "Lentils, raw", "cup" to 192.0).isEmpty())
        assertEquals(198.0, units(UsdaCategory.LEGUMES, "Lentils, mature seeds, cooked, boiled", "cup" to 198.0).getValue("fist"), eps)
        assertEquals(256.0, units(UsdaCategory.LEGUMES, "Beans, black, canned", "cup" to 256.0).getValue("fist"), eps)
    }

    @Test
    fun breakfastCerealIsByTheCupUnlessDry() {
        assertTrue("fist" in units(UsdaCategory.BREAKFAST_CEREALS, "Cereals ready-to-eat, corn flakes", "cup" to 28.0))
        assertTrue(units(UsdaCategory.BREAKFAST_CEREALS, "Cereals, oats, regular, dry", "cup" to 81.0).isEmpty())
    }

    @Test
    fun spreadsAndFatsGetAThumb() {
        assertEquals(mapOf("thumb" to 14.2), units(UsdaCategory.FATS_AND_OILS, "Butter, salted", "tbsp" to 14.2, "cup" to 227.0))
        assertEquals(mapOf("thumb" to 16.0), units(UsdaCategory.LEGUMES, "Peanut butter, smooth", "tbsp" to 16.0, "cup" to 258.0))
        assertEquals(mapOf("thumb" to 15.0), units(UsdaCategory.LEGUMES, "Hummus, home prepared", "tbsp" to 15.0, "cup" to 246.0))
        assertEquals(mapOf("thumb" to 16.0), units(UsdaCategory.NUTS_AND_SEEDS, "Almond butter, plain", "tbsp" to 16.0))
    }

    @Test
    fun saucesGetAThumbSoupsAFist() {
        val pesto = units(UsdaCategory.SOUPS_AND_SAUCES, "Sauce, pesto, ready-to-serve", "cup" to 252.0)
        assertEquals(mapOf("thumb" to 252.0 / 16), pesto)
        assertEquals(248.0, units(UsdaCategory.SOUPS_AND_SAUCES, "Soup, chicken noodle, canned, prepared with water", "serving 1 cup" to 248.0).getValue("fist"), eps)
        assertTrue(units(UsdaCategory.SOUPS_AND_SAUCES, "Soup, chicken noodle, canned, condensed", "cup" to 248.0).isEmpty())
    }

    @Test
    fun nutsTrailMixAndDriedFruitGetASmallHandful() {
        assertEquals(mapOf("small handful" to 28.0), units(UsdaCategory.NUTS_AND_SEEDS, "Nuts, almonds", "cup, whole" to 143.0))
        assertEquals(mapOf("small handful" to 28.0), units(UsdaCategory.LEGUMES, "Peanuts, all types, dry-roasted", "cup" to 146.0))
        assertEquals(mapOf("small handful" to 28.0), units(UsdaCategory.SNACKS, "Snacks, trail mix, regular", "cup" to 150.0))
        assertEquals(mapOf("small handful" to 28.0), units(UsdaCategory.FRUITS, "Raisins, seedless", "cup" to 165.0))
        assertTrue("fist" in units(UsdaCategory.FRUITS, "Pears, dried, stewed", "cup" to 255.0))
    }

    @Test
    fun boxedFormsGetNoFist() {
        assertTrue(units(UsdaCategory.MEALS_AND_SIDES, "Rice mix, cheese flavor, dry mix, unprepared", "cup" to 135.0).isEmpty())
        assertTrue(units(UsdaCategory.MEALS_AND_SIDES, "Rice and vermicelli mix, unprepared", "cup" to 190.0).isEmpty())
        assertTrue(units(UsdaCategory.VEGETABLES, "Potatoes, mashed, dehydrated, dry form", "cup" to 200.0).isEmpty())
        assertTrue(units(UsdaCategory.FRUITS, "Orange juice, frozen concentrate, undiluted", "cup" to 262.0).isEmpty())
        assertTrue("fist" in units(UsdaCategory.MEALS_AND_SIDES, "Macaroni and cheese, dry mix, prepared with milk", "cup" to 198.0))
    }

    @Test
    fun vegetablesFruitAndYogurtByTheCupButNotCheese() {
        assertTrue("fist" in units(UsdaCategory.VEGETABLES, "Broccoli, cooked", "cup" to 156.0))
        assertTrue("fist" in units(UsdaCategory.FRUITS, "Bananas, raw", "cup, sliced" to 150.0, "medium" to 118.0))
        assertTrue("fist" in units(UsdaCategory.DAIRY_AND_EGG, "Yogurt, plain, whole milk", "cup" to 245.0))
        assertTrue(units(UsdaCategory.DAIRY_AND_EGG, "Cheese, cheddar", "cup, shredded" to 113.0).isEmpty())
    }

    @Test
    fun liquidsAndFoodsWithoutACupGetNone() {
        assertTrue(units(UsdaCategory.BEVERAGES, "Orange juice", "cup" to 248.0, liquid = true).isEmpty())
        assertTrue(units(UsdaCategory.VEGETABLES, "Onions, raw", "medium" to 110.0).isEmpty())
        assertTrue(units(UsdaCategory.BAKED, "Bread, whole-wheat", "slice" to 32.0).isEmpty())
    }

    @Test
    fun measuresInsideAServingAreRead() {
        val p = listOf(UsdaPortion("serving 1/2 cup", 120.0), UsdaPortion("serving (2 tbsp)", 30.0))
        assertEquals(240.0, HandPortions.gramsPer("cup", p)!!, eps)
        assertEquals(15.0, HandPortions.gramsPer("tbsp", p)!!, eps)
        assertEquals(100.0, HandPortions.gramsPer("cup", listOf(UsdaPortion("serving .25 cup", 25.0)))!!, eps)
        assertNull(HandPortions.gramsPer("cup", listOf(UsdaPortion("portion, amount to make 1/2 cup", 50.0))))
        // A plain "cup" wins over a serving.
        assertEquals(158.0, HandPortions.gramsPer("cup", listOf(UsdaPortion("serving 1/2 cup", 70.0), UsdaPortion("cup", 158.0)))!!, eps)
    }

    @Test
    fun defaultUnitPrefersHowTheFoodIsEaten() {
        assertEquals("palm", HandPortions.defaultUnit(listOf("palm", "cup, diced", "breast")))
        assertEquals("medium (7\")", HandPortions.defaultUnit(listOf("fist", "cupped hand", "cup, sliced", "medium (7\")", "large")))
        assertEquals("fist", HandPortions.defaultUnit(listOf("fist", "cupped hand", "cup")))
        assertEquals("thumb", HandPortions.defaultUnit(listOf("thumb", "tbsp", "cup")))
        assertEquals("small handful", HandPortions.defaultUnit(listOf("small handful", "cup, whole")))
        assertEquals("serving", HandPortions.defaultUnit(listOf("bar", "serving")))
        assertEquals("large", HandPortions.defaultUnit(listOf("large", "small", "cup")))
        assertNull(HandPortions.defaultUnit(listOf("slice", "cup")))
        assertNull(HandPortions.defaultUnit(emptyList()))
    }
}
