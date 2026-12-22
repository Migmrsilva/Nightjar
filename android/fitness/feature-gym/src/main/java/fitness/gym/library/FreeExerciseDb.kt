package fitness.gym.library

import org.json.JSONArray
import org.json.JSONObject

/** One entry of free-exercise-db exactly as the file has it, before classification. */
data class RawExercise(
    val id: String,
    val name: String,
    val force: String?,
    val level: String?,
    val mechanic: String?,
    val equipment: String?,
    val primaryMuscles: List<String>,
    val secondaryMuscles: List<String>,
    val instructions: List<String>,
    val category: String?,
)

/**
 * Reads the bundled free-exercise-db file (public domain, see fitness/feature-gym/DATA_SOURCES.md).
 *
 * Images in the file are ignored: their rights are disputed upstream, so the app ships text instructions
 * only (docs/DECISIONS.md, D-017).
 */
object FreeExerciseDb {

    /** Asset path inside the gym module. */
    const val ASSET = "free-exercise-db/exercises.json"

    /**
     * Identifies the bundled snapshot. When the file is replaced, change this and the library re-imports
     * on next launch, keeping the user's own edits (D-017).
     */
    const val VERSION = "free-exercise-db@1932bd84"

    fun parse(json: String): List<RawExercise> {
        val array = JSONArray(json)
        return (0 until array.length()).mapNotNull { i -> array.optJSONObject(i)?.toRaw() }
    }

    private fun JSONObject.toRaw(): RawExercise? {
        val id = optStringOrNull("id") ?: return null
        val name = optStringOrNull("name") ?: return null
        return RawExercise(
            id = id,
            name = name,
            force = optStringOrNull("force"),
            level = optStringOrNull("level"),
            mechanic = optStringOrNull("mechanic"),
            equipment = optStringOrNull("equipment"),
            primaryMuscles = stringList("primaryMuscles"),
            secondaryMuscles = stringList("secondaryMuscles"),
            instructions = stringList("instructions"),
            category = optStringOrNull("category"),
        )
    }

    /** org.json returns the text "null" for a JSON null through optString, so read it explicitly. */
    private fun JSONObject.optStringOrNull(key: String): String? =
        if (isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() }

    private fun JSONObject.stringList(key: String): List<String> {
        val array = optJSONArray(key) ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            if (array.isNull(i)) null else array.optString(i).trim().takeIf { it.isNotEmpty() }
        }
    }
}
