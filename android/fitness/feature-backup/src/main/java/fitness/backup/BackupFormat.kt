package fitness.backup

import org.json.JSONArray
import org.json.JSONObject

/**
 * The fitness backup file (docs/DECISIONS.md, D-057): a ZIP holding [MANIFEST], each database under its own file
 * name, [PREFS], and the progress photos under [PHOTOS]. Reading one back writes only those names and caps every
 * entry, so a file from anywhere can neither write outside the restore folder nor fill the phone.
 */
internal object BackupFormat {
    const val KIND = "noop-fitness-backup"
    const val FORMAT = 1
    const val MANIFEST = "manifest.json"
    const val PREFS = "prefs.json"
    const val PHOTOS = "photos/"

    const val MAX_DATABASE_BYTES = 256L * 1024 * 1024
    const val MAX_PHOTO_BYTES = 32L * 1024 * 1024
    const val MAX_SMALL_BYTES = 1L * 1024 * 1024
    const val MAX_TOTAL_BYTES = 1024L * 1024 * 1024
    const val MAX_PHOTOS = 5000

    private val photoName = Regex("""[A-Za-z0-9][A-Za-z0-9._-]{0,99}""")
    private val photoExtensions = setOf("jpg", "jpeg", "png", "webp")

    /** What an entry name stands for, or null for a name this format never writes (skipped on reading). */
    sealed interface Entry {
        data object Manifest : Entry
        data object Prefs : Entry
        data class Database(val fileName: String) : Entry
        data class Photo(val fileName: String) : Entry
    }

    fun entryFor(name: String, databases: Set<String>): Entry? = when {
        name == MANIFEST -> Entry.Manifest
        name == PREFS -> Entry.Prefs
        name in databases -> Entry.Database(name)
        name.startsWith(PHOTOS) -> name.removePrefix(PHOTOS).takeIf(::isPhotoName)?.let { Entry.Photo(it) }
        else -> null
    }

    /** A plain file name with a picture extension: no folder, no "..", nothing hidden. */
    fun isPhotoName(name: String): Boolean =
        photoName.matches(name) && ".." !in name && name.substringAfterLast('.', "").lowercase() in photoExtensions

    data class Manifest(
        val format: Int,
        val createdAtMs: Long,
        val appVersion: String,
        /** Database file name to the schema version it was saved at. */
        val databases: Map<String, Int>,
        val photos: Int,
    )

    fun encodeManifest(m: Manifest): String = JSONObject()
        .put("kind", KIND)
        .put("format", m.format)
        .put("createdAt", m.createdAtMs)
        .put("app", m.appVersion)
        .put("databases", JSONObject().apply { m.databases.forEach { (name, version) -> put(name, version) } })
        .put("photos", m.photos)
        .toString(2)

    /** The manifest, or null when [text] is not one this app wrote. */
    fun decodeManifest(text: String): Manifest? = runCatching {
        val o = JSONObject(text)
        if (o.optString("kind") != KIND) return null
        val dbs = o.getJSONObject("databases")
        Manifest(
            format = o.getInt("format"),
            createdAtMs = o.getLong("createdAt"),
            appVersion = o.optString("app"),
            databases = dbs.keys().asSequence().associateWith { dbs.getInt(it) },
            photos = o.optInt("photos"),
        )
    }.getOrNull()

    /**
     * Preferences files as JSON, each value tagged with its type so it comes back as the same type:
     * `{"file": {"key": ["s", "text"], "n": ["i", 3]}}`.
     */
    fun encodePrefs(files: Map<String, Map<String, *>>): String {
        val root = JSONObject()
        files.forEach { (file, values) ->
            val o = JSONObject()
            values.forEach { (key, value) -> tagged(value)?.let { o.put(key, it) } }
            root.put(file, o)
        }
        return root.toString(2)
    }

    private fun tagged(value: Any?): JSONArray? = when (value) {
        is String -> JSONArray().put("s").put(value)
        is Int -> JSONArray().put("i").put(value)
        is Long -> JSONArray().put("l").put(value)
        is Float -> JSONArray().put("f").put(value.toDouble())
        is Boolean -> JSONArray().put("b").put(value)
        is Set<*> -> JSONArray().put("ss").put(JSONArray(value.filterIsInstance<String>()))
        else -> null
    }

    /**
     * The files in [allowed] that [text] holds, with their values; files outside [allowed] are dropped. Null when
     * [text] is malformed.
     */
    fun decodePrefs(text: String, allowed: Set<String>): Map<String, Map<String, Any>>? = runCatching {
        val root = JSONObject(text)
        root.keys().asSequence().filter { it in allowed }.associateWith { file ->
            val o = root.getJSONObject(file)
            o.keys().asSequence().associateWith { key -> untagged(o.getJSONArray(key)) }
        }
    }.getOrNull()

    private fun untagged(a: JSONArray): Any = when (val type = a.getString(0)) {
        "s" -> a.getString(1)
        "i" -> a.getInt(1)
        "l" -> a.getLong(1)
        "f" -> a.getDouble(1).toFloat()
        "b" -> a.getBoolean(1)
        "ss" -> a.getJSONArray(1).let { set -> (0 until set.length()).map { set.getString(it) }.toSet() }
        else -> throw IllegalArgumentException("Unknown preference type $type")
    }
}
