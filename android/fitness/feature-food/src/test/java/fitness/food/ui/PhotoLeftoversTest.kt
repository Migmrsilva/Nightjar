package fitness.food.ui

import fitness.ai.FoodGuess
import fitness.food.logic.Macros
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Done in the photo flow: which foods are still open, and which of them the AI's estimate could log. */
class PhotoLeftoversTest {
    private val meatballs = PhotoItem(0, "Meatballs with tomato sauce", FoodGuess("meatballs", 200.0, 380.0, 22.0, 12.0, 26.0))
    private val rice = PhotoItem(1, "White rice", FoodGuess("rice", 180.0, 234.0, 4.3, 51.0, null))
    private val peas = PhotoItem(2, "Peas", FoodGuess("Peas"))

    @Test
    fun `nothing is open once every food is logged`() {
        val left = PhotoLeftovers(listOf(meatballs.copy(done = PhotoDone.LOGGED), rice.copy(done = PhotoDone.ESTIMATED)))
        assertTrue(left.open.isEmpty())
    }

    @Test
    fun `open foods split by whether the AI gave an estimate`() {
        val left = PhotoLeftovers(listOf(meatballs, rice.copy(done = PhotoDone.LOGGED), peas))
        assertEquals(listOf(0, 2), left.open.map { it.key })
        assertEquals(listOf(0), left.estimable.map { it.key })
        assertEquals(listOf(2), left.unestimable.map { it.key })
    }

    @Test
    fun `the estimate is the AI's portion and totals, missing macros as zero`() {
        assertEquals(200.0 to Macros(380.0, 22.0, 12.0, 26.0), meatballs.estimate())
        assertEquals(180.0 to Macros(234.0, 4.3, 51.0, 0.0), rice.estimate())
    }

    @Test
    fun `no estimate without a positive portion and calories`() {
        assertNull(peas.estimate())
        assertNull(PhotoItem(3, "x", FoodGuess("x", grams = 0.0, kcal = 50.0)).estimate())
        assertNull(PhotoItem(4, "x", FoodGuess("x", grams = 100.0, kcal = null)).estimate())
        assertTrue(PhotoLeftovers(listOf(peas)).estimable.isEmpty())
    }
}
