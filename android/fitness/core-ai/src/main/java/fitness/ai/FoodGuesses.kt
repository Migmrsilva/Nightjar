package fitness.ai

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Reads the food list out of a model's answer. Small models wrap JSON in code fences, add a sentence, use
 * other key names or write numbers as text ("120 g"), so this accepts all of that. When there is no JSON at
 * all, a plain list ("- rice", "1. chicken") still gives names. Numbers outside a plausible range are dropped
 * rather than offered as an estimate.
 */
object FoodGuesses {
    const val MAX_FOODS = 12
    private const val MAX_NAME = 60

    /** Null when nothing usable came back; an empty list when the model saw no food. */
    fun parse(reply: String): List<FoodGuess>? {
        val text = ModelText.clean(reply)
        val json = jsonIn(text)
        val guesses = when {
            json != null -> fromJson(json) ?: return null
            else -> fromLines(text).takeIf { it.isNotEmpty() } ?: return null
        }
        return guesses
            .distinctBy { it.name.lowercase() }
            .take(MAX_FOODS)
    }

    private fun jsonIn(text: String): Any? {
        val start = text.indexOfFirst { it == '{' || it == '[' }
        if (start < 0) return null
        val end = text.lastIndexOf(if (text[start] == '{') '}' else ']')
        if (end <= start) return null
        return try {
            val body = text.substring(start, end + 1)
            if (body.startsWith("{")) JSONObject(body) else JSONArray(body)
        } catch (e: JSONException) {
            null
        }
    }

    private fun fromJson(json: Any): List<FoodGuess>? {
        val array = when (json) {
            is JSONArray -> json
            is JSONObject -> listOf("foods", "items", "food").firstNotNullOfOrNull { json.optJSONArray(it) }
                ?: return if (json.has("name")) listOfNotNull(guess(json)) else null
            else -> return null
        }
        return (0 until array.length()).mapNotNull { index ->
            when (val item = array.opt(index)) {
                is JSONObject -> guess(item)
                is String -> name(item)?.let { FoodGuess(it) }
                else -> null
            }
        }
    }

    private fun guess(item: JSONObject): FoodGuess? {
        val name = listOf("name", "food").firstNotNullOfOrNull { key -> (item.opt(key) as? String)?.let(::name) } ?: return null
        return FoodGuess(
            name = name,
            grams = number(item, "grams", "portion_g", "weight_g", "amount_g")?.takeIf { it in 1.0..3000.0 },
            kcal = number(item, "kcal", "calories", "energy_kcal")?.takeIf { it in 0.0..5000.0 },
            proteinG = number(item, "protein_g", "protein")?.takeIf { it in 0.0..500.0 },
            carbsG = number(item, "carbs_g", "carbs", "carbohydrates_g", "carbohydrates")?.takeIf { it in 0.0..500.0 },
            fatG = number(item, "fat_g", "fat")?.takeIf { it in 0.0..500.0 },
        )
    }

    private fun number(item: JSONObject, vararg keys: String): Double? = keys.firstNotNullOfOrNull { key ->
        when (val value = item.opt(key)) {
            is Number -> value.toDouble()
            is String -> Regex("""\d+(?:[.,]\d+)?""").find(value)?.value?.replace(',', '.')?.toDoubleOrNull()
            else -> null
        }?.takeIf { it.isFinite() }
    }

    private fun name(raw: String): String? = raw
        .trim()
        .trim('"', '*', '`')
        .replace(Regex("""\s+"""), " ")
        .takeIf { it.isNotBlank() && it.any(Char::isLetter) }
        ?.let { if (it.length > MAX_NAME) it.take(MAX_NAME).trimEnd() else it }
        ?.replaceFirstChar { it.uppercaseChar() }

    private val bullet = Regex("""^\s*(?:[-*•]|\d+[.)])\s+(.+)$""")

    private fun fromLines(text: String): List<FoodGuess> = text.lines().mapNotNull { line ->
        val item = bullet.find(line)?.groupValues?.get(1) ?: return@mapNotNull null
        // "Rice (about 150 g)" or "Rice: 150 g" keeps only the name.
        name(item.substringBefore('(').substringBefore(':').substringBefore(" - "))?.let { FoodGuess(it) }
    }
}
