package fitness.food.off

import fitness.food.barcode.Barcode
import fitness.food.logic.Macros
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** What looking up a barcode gave. */
sealed interface OffResult {
    /** A product with all four values. */
    data class Found(val product: OffProduct) : OffResult

    /**
     * On Open Food Facts but missing values, or with values that cannot be right: the user checks and completes
     * them as their own food, with the barcode kept.
     */
    data class Incomplete(val code: String, val draft: FoodDraft) : OffResult

    data object NotFound : OffResult

    /** No answer (no connection, a timeout, a server error): nothing is cached, the user can try again. */
    data class Failed(val reason: String) : OffResult
}

/** Values to prefill a custom food with; null where unknown. */
data class FoodDraft(
    val name: String? = null,
    val brand: String? = null,
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    val isLiquid: Boolean = false,
    val servingGrams: Double? = null,
)

/** Reads Open Food Facts' product answers (API v2). Pure Kotlin with org.json. */
object OffParser {
    private const val KJ_PER_KCAL = 4.184
    private val liquidQuantity = Regex("""\d\s*(ml|cl|dl|l)\b""", RegexOption.IGNORE_CASE)

    fun parse(json: String, requestedCode: String): OffResult {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            return OffResult.Failed("unreadable answer")
        }
        val product = root.optJSONObject("product")
        if (root.optInt("status", 0) != 1 || product == null) return OffResult.NotFound
        val code = root.optString("code").ifBlank { product.optString("code") }.ifBlank { requestedCode }

        val name = listOf("product_name", "product_name_en", "product_name_nl", "generic_name")
            .map { product.optString(it).trim() }
            .firstOrNull { it.isNotEmpty() }
        val brand = product.optString("brands").split(',').map { it.trim() }.firstOrNull { it.isNotEmpty() }
        val serving = positive(product.optDouble("serving_quantity"))
        val isLiquid = product.optString("product_quantity_unit").equals("ml", ignoreCase = true) ||
            product.optString("serving_quantity_unit").equals("ml", ignoreCase = true) ||
            liquidQuantity.containsMatchIn(product.optString("quantity"))

        val n = product.optJSONObject("nutriments") ?: JSONObject()
        fun per100(key: String): Double? {
            n.optDouble("${key}_100g").takeIf { it.isFinite() }?.let { return it }
            val perServing = n.optDouble("${key}_serving").takeIf { it.isFinite() } ?: return null
            return serving?.let { perServing * 100 / it }
        }
        val kcal = per100("energy-kcal")
            ?: per100("energy-kj")?.div(KJ_PER_KCAL)
            ?: per100("energy")?.div(KJ_PER_KCAL) // Open Food Facts' plain "energy" is in kJ.
        val protein = per100("proteins")
        val carbs = per100("carbohydrates")
        val fat = per100("fat")

        val draft = FoodDraft(name, brand, kcal, protein, carbs, fat, isLiquid, serving)
        if (name == null || kcal == null || protein == null || carbs == null || fat == null) return OffResult.Incomplete(code, draft)
        val values = Macros(kcal, protein, carbs, fat)
        if (!plausible(values)) return OffResult.Incomplete(code, draft)
        return OffResult.Found(OffProduct(code, name, brand, values, isLiquid, serving, product.optString("serving_size").trim().ifEmpty { null }))
    }

    /** Values that can be true of 100 g of food: nothing negative, at most 900 kcal, macros adding to about 100 g. */
    fun plausible(m: Macros): Boolean =
        m.kcal in 0.0..900.0 && m.proteinG >= 0 && m.carbsG >= 0 && m.fatG >= 0 && m.proteinG + m.carbsG + m.fatG <= 105.0

    private fun positive(v: Double): Double? = v.takeIf { it.isFinite() && it > 0 }
}

/** An HTTP answer: status code and body. */
data class HttpAnswer(val status: Int, val body: String)

/**
 * Looks up barcodes on Open Food Facts, one of the spec's three allowed network uses. A plain GET over HTTPS
 * with a generic User-Agent (no name, no email, no device id), asking only for the fields the app uses.
 * Results are cached as foods by the caller, so a product is fetched once.
 */
class OpenFoodFactsClient(private val get: (String) -> HttpAnswer = ::httpGet) {
    /** Tries each spelling of the code until one is on Open Food Facts. */
    suspend fun lookup(barcode: Barcode): OffResult = withContext(Dispatchers.IO) {
        for (code in barcode.lookupCodes) {
            val result = lookupCode(code)
            if (result != OffResult.NotFound) return@withContext result
        }
        OffResult.NotFound
    }

    private fun lookupCode(code: String): OffResult {
        val answer = try {
            get(productUrl(code))
        } catch (e: IOException) {
            return OffResult.Failed(e.javaClass.simpleName)
        }
        return when (answer.status) {
            200 -> OffParser.parse(answer.body, code)
            404 -> OffResult.NotFound
            else -> OffResult.Failed("HTTP ${answer.status}")
        }
    }

    companion object {
        /** Identifies the app, not the person: Open Food Facts asks apps to name themselves. */
        const val USER_AGENT = "NoopFitnessFork/1.0 (Android)"
        private const val TIMEOUT_MS = 10_000
        private const val FIELDS =
            "code,product_name,product_name_en,product_name_nl,generic_name,brands,quantity,product_quantity_unit," +
                "serving_quantity,serving_quantity_unit,serving_size,nutriments"

        fun productUrl(code: String): String {
            require(code.all { it in '0'..'9' }) { "barcode digits only" }
            return "https://world.openfoodfacts.org/api/v2/product/$code.json?fields=$FIELDS"
        }

        private fun httpGet(url: String): HttpAnswer {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.setRequestProperty("User-Agent", USER_AGENT)
                connection.setRequestProperty("Accept", "application/json")
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                return HttpAnswer(status, body)
            } finally {
                connection.disconnect()
            }
        }
    }
}
