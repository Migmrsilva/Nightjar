package fitness.food.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShoppingListTest {
    private val eps = 1e-9
    private val chicken = 1L
    private val rice = 2L
    private val sauce = 3L
    private val chili = 10L
    private val eggs = 4L

    // 500 g chicken, 300 g rice, 200 g sauce: 1000 g raw, 900 g cooked.
    private val chiliParts = RecipeParts(900.0, listOf(ShopNeed(chicken, 500.0), ShopNeed(rice, 300.0), ShopNeed(sauce, 200.0)))

    @Test
    fun foodsAddUpAsTheyAre() {
        val totals = ShoppingList.totals(listOf(ShopNeed(eggs, 120.0), ShopNeed(eggs, 180.0), ShopNeed(rice, 150.0)), emptyMap())
        assertEquals(300.0, totals.getValue(eggs), eps)
        assertEquals(150.0, totals.getValue(rice), eps)
    }

    @Test
    fun aRecipeCountsThroughItsIngredientsScaledByTheCookedWeight() {
        // 450 g of a 900 g pot is half of every ingredient.
        val totals = ShoppingList.totals(listOf(ShopNeed(chili, 450.0), ShopNeed(rice, 150.0)), mapOf(chili to chiliParts))
        assertNull("the recipe itself is not bought", totals[chili])
        assertEquals(250.0, totals.getValue(chicken), eps)
        assertEquals(300.0, totals.getValue(rice), eps)
        assertEquals(100.0, totals.getValue(sauce), eps)
    }

    @Test
    fun recipesInsideRecipesAreFollowed() {
        val bowl = 20L
        // A bowl: 300 g of chili and 100 g of eggs, 400 g in all.
        val parts = mapOf(chili to chiliParts, bowl to RecipeParts(400.0, listOf(ShopNeed(chili, 300.0), ShopNeed(eggs, 100.0))))
        val totals = ShoppingList.totals(listOf(ShopNeed(bowl, 800.0)), parts)
        // 800 g of bowl = 600 g chili + 200 g eggs; 600 g of a 900 g pot is two thirds.
        assertEquals(200.0, totals.getValue(eggs), eps)
        assertEquals(500.0 * 2 / 3, totals.getValue(chicken), eps)
        assertEquals(300.0 * 2 / 3, totals.getValue(rice), eps)
        assertEquals(200.0 * 2 / 3, totals.getValue(sauce), eps)
    }

    @Test
    fun aRecipeThatContainsItselfStopsAndIsCountedAsItIs() {
        val loop = 30L
        val parts = mapOf(loop to RecipeParts(100.0, listOf(ShopNeed(loop, 100.0))))
        val totals = ShoppingList.totals(listOf(ShopNeed(loop, 50.0)), parts)
        assertEquals(50.0, totals.getValue(loop), eps)
    }

    @Test
    fun aRecipeWithoutIngredientsOrWeightIsBoughtAsItIs() {
        val totals = ShoppingList.totals(listOf(ShopNeed(chili, 200.0)), mapOf(chili to RecipeParts(0.0, emptyList())))
        assertEquals(200.0, totals.getValue(chili), eps)
    }

    @Test
    fun linesUseThePlannedUnitThenTheFirstUsefulOne() {
        val foods = mapOf(
            eggs to ShopFood("Eggs", false, listOf("large" to 50.0, "egg" to 60.0)),
            chicken to ShopFood("Chicken breast", false, listOf("palm" to 85.0)),
            rice to ShopFood("rice", false, listOf("fist" to 158.0, "cup" to 158.0)),
            sauce to ShopFood("Tomato sauce", true, emptyList()),
        )
        val totals = mapOf(eggs to 300.0, chicken to 1000.0, rice to 750.0, sauce to 400.0)
        val lines = ShoppingList.lines(totals, foods, plannedUnits = mapOf(eggs to "egg")).associateBy { it.foodId }
        assertEquals("egg", lines.getValue(eggs).unitName)
        assertEquals(5.0, lines.getValue(eggs).unitCount!!, eps)
        assertNull("a hand portion is no use in a shop", lines.getValue(chicken).unitName)
        assertEquals("cup", lines.getValue(rice).unitName)
        assertNull(lines.getValue(sauce).unitName)
        assertEquals(true, lines.getValue(sauce).isLiquid)
    }

    @Test
    fun linesStillToBuyComeFirstThenByName() {
        val foods = mapOf(
            eggs to ShopFood("Eggs", false, emptyList()),
            chicken to ShopFood("chicken", false, emptyList()),
            rice to ShopFood("Rice", false, emptyList()),
        )
        val totals = mapOf(eggs to 300.0, chicken to 1000.0, rice to 750.0)
        val names = ShoppingList.lines(totals, foods, ticks = mapOf(chicken to 1000.0, rice to 500.0)).map { it.name }
        // Rice was ticked at 500 g but 750 g is planned now, so it is still to buy.
        assertEquals(listOf("Eggs", "Rice", "chicken"), names)
    }

    @Test
    fun aFoodWithoutItsDetailsIsLeftOut() {
        assertEquals(emptyList<ShopLine>(), ShoppingList.lines(mapOf(eggs to 100.0), emptyMap()))
    }
}
