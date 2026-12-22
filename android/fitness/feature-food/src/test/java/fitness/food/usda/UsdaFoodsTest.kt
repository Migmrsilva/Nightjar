package fitness.food.usda

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class UsdaFoodsTest {
    private val file = File("src/main/assets/${UsdaFoods.ASSET}")
    private val foods by lazy { UsdaFoods.parse(file.readText()) }
    private fun named(name: String) = foods.single { it.name == name }
    private val eps = 1e-9

    @Test
    fun bundledFileIsTheRecordedSnapshot() {
        // DATA_SOURCES.md records this hash and how to regenerate the file.
        val sha = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            .joinToString("") { "%02x".format(it) }
        assertEquals("22a525fd40917a461f5e5226969c6496d5f7c7c78b3c0876e56e67c658fab9df", sha)
    }

    @Test
    fun everyLineParses() {
        val lines = file.readLines().count { it.isNotBlank() && !it.startsWith("#") }
        assertEquals(4379, lines)
        assertEquals(lines, foods.size)
        assertEquals(foods.size, foods.map { it.fdcId }.toSet().size)
        assertEquals(foods.size, foods.map { it.name }.toSet().size)
    }

    @Test
    fun valuesAreUsdasOwn() {
        val chicken = named("Chicken, breast, meat only, cooked, roasted")
        assertEquals("171477", chicken.fdcId)
        assertEquals(UsdaCategory.POULTRY, chicken.categoryId)
        assertEquals(165.0, chicken.per100.kcal, eps)
        assertEquals(31.02, chicken.per100.proteinG, eps)
        assertEquals(0.0, chicken.per100.carbsG, eps)
        assertEquals(3.57, chicken.per100.fatG, eps)

        val rice = named("Rice, white, long-grain, regular, enriched, cooked")
        assertEquals(listOf(UsdaPortion("cup", 158.0)), rice.portions)

        val egg = named("Egg, whole, raw, fresh")
        assertEquals(UsdaPortion("large", 50.0), egg.portions.first())
        assertFalse(egg.isLiquid)
    }

    @Test
    fun valuesArePlausible() {
        for (food in foods) {
            val m = food.per100
            assertTrue(food.name, m.kcal in 0.0..902.0)
            assertTrue(food.name, m.proteinG >= 0 && m.carbsG >= 0 && m.fatG >= 0)
            assertTrue(food.name, m.proteinG + m.carbsG + m.fatG <= 100.5)
            assertTrue(food.name, food.portions.size <= 6)
            assertTrue(food.name, food.portions.all { it.grams > 0 })
        }
    }

    @Test
    fun liquidsAreDrinksNotPowders() {
        assertTrue(named("Milk, whole, 3.25% milkfat, with added vitamin D").isLiquid)
        assertTrue(named("Orange juice, frozen concentrate, unsweetened, diluted with 3 volume water").isLiquid)
        assertFalse(named("Milk, buttermilk, dried").isLiquid)
        val notMadeUp = Regex("\\b(powder|dry|dried|concentrate|condensed)\\b", RegexOption.IGNORE_CASE)
        val madeUp = Regex("\\b(prepared with|diluted with|reconstituted|ready-to-drink)\\b", RegexOption.IGNORE_CASE)
        val wrong = foods.filter { it.isLiquid && notMadeUp.containsMatchIn(it.name) && !madeUp.containsMatchIn(it.name) }
        assertEquals(emptyList<String>(), wrong.map { it.name })
    }

    @Test
    fun parseSkipsMalformedLines() {
        val text = listOf(
            "# header",
            "1\tApple\t9\t52\t0.26\t13.81\t0.17\t0\tmedium=182;bad;=3;cup, sliced=109",
            "2\tMissing a column\t9\t52\t0.26\t13.81\t0.17\t0",
            "3\tBad number\t9\tx\t0.26\t13.81\t0.17\t0\t",
            "4\tWater\t14\t0\t0\t0\t0\t1\t",
        ).joinToString("\n")
        val parsed = UsdaFoods.parse(text)
        assertEquals(listOf("1", "4"), parsed.map { it.fdcId })
        assertEquals(listOf(UsdaPortion("medium", 182.0), UsdaPortion("cup, sliced", 109.0)), parsed[0].portions)
        assertTrue(parsed[1].isLiquid)
        assertTrue(parsed[1].portions.isEmpty())
    }
}
