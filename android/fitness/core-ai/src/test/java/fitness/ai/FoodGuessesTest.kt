package fitness.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodGuessesTest {
    @Test
    fun readsThePromptsOwnForm() {
        val reply = """{"foods": [{"name": "boiled rice", "grams": 180, "kcal": 230, "protein_g": 4.5, "carbs_g": 50, "fat_g": 0.5}]}"""
        assertEquals(listOf(FoodGuess("Boiled rice", 180.0, 230.0, 4.5, 50.0, 0.5)), FoodGuesses.parse(reply))
    }

    @Test
    fun findsJsonInsideFencesAndProse() {
        val reply = """
            Here is what I see:
            ```json
            {"foods": [{"name": "Grilled chicken breast", "grams": "150 g", "kcal": null}, {"name": "broccoli"}]}
            ```
            Enjoy!
        """.trimIndent()
        val guesses = FoodGuesses.parse(reply)!!
        assertEquals(listOf("Grilled chicken breast", "Broccoli"), guesses.map { it.name })
        assertEquals(150.0, guesses[0].grams!!, 0.0)
        assertNull(guesses[0].kcal)
        assertTrue(!guesses[0].hasEstimate)
    }

    @Test
    fun acceptsOtherKeyNamesABareArrayAndStrings() {
        val reply = """[{"food": "Pasta", "weight_g": 200, "calories": 310, "protein": 11, "carbohydrates": "62,5", "fat": 1.8}, "salad"]"""
        val guesses = FoodGuesses.parse(reply)!!
        assertEquals(FoodGuess("Pasta", 200.0, 310.0, 11.0, 62.5, 1.8), guesses[0])
        assertEquals(FoodGuess("Salad"), guesses[1])
        assertTrue(guesses[0].hasEstimate)
    }

    @Test
    fun dropsImplausibleNumbersAndDuplicates() {
        val reply = """{"foods": [{"name": "Steak", "grams": 0, "kcal": -5}, {"name": "steak", "grams": 200}, {"name": "Cake", "kcal": 99999}]}"""
        val guesses = FoodGuesses.parse(reply)!!
        assertEquals(listOf(FoodGuess("Steak"), FoodGuess("Cake")), guesses)
    }

    @Test
    fun noFoodIsAnEmptyListNotAFailure() {
        assertEquals(emptyList<FoodGuess>(), FoodGuesses.parse("""{"foods": []}"""))
    }

    @Test
    fun fallsBackToAPlainList() {
        val reply = """
            I can see:
            - Rice (about 150 g)
            * Fried egg: 1 egg
            1. Avocado - half
        """.trimIndent()
        assertEquals(listOf("Rice", "Fried egg", "Avocado"), FoodGuesses.parse(reply)!!.map { it.name })
    }

    @Test
    fun ignoresAReasoningBlock() {
        val reply = """<think>The plate has {weird} braces</think>{"foods": [{"name": "Soup"}]}"""
        assertEquals(listOf(FoodGuess("Soup")), FoodGuesses.parse(reply))
    }

    @Test
    fun nothingUsableIsNull() {
        assertNull(FoodGuesses.parse("I'm sorry, I can't tell."))
        assertNull(FoodGuesses.parse("""{"answer": 42}"""))
        assertNull(FoodGuesses.parse(""))
    }

    @Test
    fun keepsAtMostTwelveShortNames() {
        val many = (1..20).joinToString(",", "[", "]") { "\"Food number $it\"" }
        assertEquals(FoodGuesses.MAX_FOODS, FoodGuesses.parse(many)!!.size)
        val long = FoodGuesses.parse("""["${"a".repeat(100)}"]""")!!.single().name
        assertEquals(60, long.length)
    }
}
