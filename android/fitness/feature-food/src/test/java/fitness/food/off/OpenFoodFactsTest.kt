package fitness.food.off

import fitness.food.barcode.Barcode
import fitness.food.barcode.BarcodeFormat
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Answers written here in Open Food Facts' API v2 shape (made-up products). */
class OpenFoodFactsTest {
    private val eps = 1e-9

    private fun answer(product: String, code: String = "8710000000001") =
        """{"code":"$code","status":1,"status_verbose":"product found","product":$product}"""

    @Test
    fun readsAFullProduct() {
        val json = answer(
            """{"product_name":"Skyr naturel","brands":"Dairy Co, Dairy Group","quantity":"450 g","serving_quantity":"150",
               "serving_size":"1 pot (150 g)","nutriments":{"energy-kcal_100g":63,"energy_100g":264,"proteins_100g":11,
               "carbohydrates_100g":"4.0","fat_100g":0.2}}""",
        )
        val found = OffParser.parse(json, "8710000000001") as OffResult.Found
        val p = found.product
        assertEquals("8710000000001", p.code)
        assertEquals("Skyr naturel", p.name)
        assertEquals("Dairy Co", p.brand)
        assertEquals(63.0, p.per100.kcal, eps)
        assertEquals(11.0, p.per100.proteinG, eps)
        assertEquals(4.0, p.per100.carbsG, eps)
        assertEquals(0.2, p.per100.fatG, eps)
        assertEquals(150.0, p.servingGrams!!, eps)
        assertEquals("1 pot (150 g)", p.servingLabel)
        assertTrue(!p.isLiquid)
    }

    @Test
    fun kilojoulesBecomeKilocalories() {
        val json = answer("""{"product_name":"Bread","nutriments":{"energy_100g":1046,"proteins_100g":9,"carbohydrates_100g":45,"fat_100g":3}}""")
        assertEquals(1046 / 4.184, (OffParser.parse(json, "1") as OffResult.Found).product.per100.kcal, eps)
        val kj = answer("""{"product_name":"Bread","nutriments":{"energy-kj_100g":1046,"proteins_100g":9,"carbohydrates_100g":45,"fat_100g":3}}""")
        assertEquals(1046 / 4.184, (OffParser.parse(kj, "1") as OffResult.Found).product.per100.kcal, eps)
    }

    @Test
    fun perServingValuesAreScaledTo100Grams() {
        val json = answer(
            """{"product_name":"Protein bar","serving_quantity":45,"nutriments":{"energy-kcal_serving":180,
               "proteins_serving":18,"carbohydrates_serving":13.5,"fat_serving":6.3}}""",
        )
        val p = (OffParser.parse(json, "1") as OffResult.Found).product
        assertEquals(400.0, p.per100.kcal, eps)
        assertEquals(40.0, p.per100.proteinG, eps)
        assertEquals(30.0, p.per100.carbsG, eps)
        assertEquals(14.0, p.per100.fatG, eps)
    }

    @Test
    fun drinksArePer100Ml() {
        val json = answer(
            """{"product_name":"Milk","quantity":"1 L","nutriments":{"energy-kcal_100g":46,"proteins_100g":3.4,
               "carbohydrates_100g":4.7,"fat_100g":1.5}}""",
        )
        assertTrue((OffParser.parse(json, "1") as OffResult.Found).product.isLiquid)
        val ml = answer(
            """{"product_name":"Shake","product_quantity_unit":"ml","nutriments":{"energy-kcal_100g":60,"proteins_100g":8,
               "carbohydrates_100g":5,"fat_100g":1}}""",
        )
        assertTrue((OffParser.parse(ml, "1") as OffResult.Found).product.isLiquid)
    }

    @Test
    fun missingValuesGiveADraftToComplete() {
        val json = answer("""{"product_name":"Mystery snack","brands":"Snacks Inc","nutriments":{"energy-kcal_100g":500,"fat_100g":25}}""")
        val incomplete = OffParser.parse(json, "8710000000001") as OffResult.Incomplete
        assertEquals("8710000000001", incomplete.code)
        assertEquals("Mystery snack", incomplete.draft.name)
        assertEquals("Snacks Inc", incomplete.draft.brand)
        assertEquals(500.0, incomplete.draft.kcal!!, eps)
        assertNull(incomplete.draft.proteinG)
        assertEquals(25.0, incomplete.draft.fatG!!, eps)
        // No name is incomplete too.
        val noName = answer("""{"nutriments":{"energy-kcal_100g":50,"proteins_100g":1,"carbohydrates_100g":10,"fat_100g":0}}""")
        assertTrue(OffParser.parse(noName, "1") is OffResult.Incomplete)
    }

    @Test
    fun impossibleValuesAreNotTrusted() {
        val json = answer("""{"product_name":"Typo","nutriments":{"energy-kcal_100g":2500,"proteins_100g":10,"carbohydrates_100g":10,"fat_100g":10}}""")
        assertTrue(OffParser.parse(json, "1") is OffResult.Incomplete)
        val grams = answer("""{"product_name":"Typo","nutriments":{"energy-kcal_100g":300,"proteins_100g":60,"carbohydrates_100g":60,"fat_100g":10}}""")
        assertTrue(OffParser.parse(grams, "1") is OffResult.Incomplete)
    }

    @Test
    fun notFoundAndGarbage() {
        assertEquals(OffResult.NotFound, OffParser.parse("""{"code":"1","status":0,"status_verbose":"product not found"}""", "1"))
        assertTrue(OffParser.parse("<html>", "1") is OffResult.Failed)
    }

    @Test
    fun urlAsksOnlyForTheNeededFields() {
        val url = OpenFoodFactsClient.productUrl("8710000000001")
        assertTrue(url.startsWith("https://world.openfoodfacts.org/api/v2/product/8710000000001.json?fields="))
        assertTrue(url.contains("nutriments"))
        assertTrue(runCatching { OpenFoodFactsClient.productUrl("12;drop") }.isFailure)
    }

    @Test
    fun clientTriesEachSpellingUntilFound() = runBlocking {
        val asked = mutableListOf<String>()
        val client = OpenFoodFactsClient { url ->
            asked += url.substringAfter("/product/").substringBefore(".json")
            if (url.contains("/036000291452.json")) {
                HttpAnswer(200, answer("""{"product_name":"Cereal","nutriments":{"energy-kcal_100g":380,"proteins_100g":8,"carbohydrates_100g":80,"fat_100g":3}}""", "036000291452"))
            } else {
                HttpAnswer(404, """{"status":0}""")
            }
        }
        val result = client.lookup(Barcode("0036000291452", BarcodeFormat.EAN_13))
        assertEquals(listOf("0036000291452", "036000291452"), asked)
        assertEquals("036000291452", (result as OffResult.Found).product.code)
    }

    @Test
    fun clientReportsNoConnectionAndNotFound() = runBlocking {
        val offline = OpenFoodFactsClient { throw IOException("no route") }
        assertTrue(offline.lookup(Barcode("4006381333931", BarcodeFormat.EAN_13)) is OffResult.Failed)
        val missing = OpenFoodFactsClient { HttpAnswer(404, """{"status":0}""") }
        assertEquals(OffResult.NotFound, missing.lookup(Barcode("4006381333931", BarcodeFormat.EAN_13)))
        val down = OpenFoodFactsClient { HttpAnswer(503, "") }
        assertEquals(OffResult.Failed("HTTP 503"), down.lookup(Barcode("4006381333931", BarcodeFormat.EAN_13)))
    }
}
