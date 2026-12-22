package fitness.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import fitness.food.ui.FoodGraph
import fitness.gym.ui.GymGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate

/**
 * The whole round trip against the real food and gym databases (D-057): save, change things, restore, and see
 * the saved state come back; and a backup Room cannot open leaves the phone exactly as it was.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class FitnessBackupTest {
    private val app: Context = RuntimeEnvironment.getApplication()
    private val backupFile by lazy { File(app.cacheDir, "test-backup.zip") }

    @Before
    fun fresh() {
        // The graphs are process-wide; each test starts them on its own files.
        FoodGraph.whileClosed {}
        GymGraph.whileClosed {}
    }

    @After
    fun close() {
        FoodGraph.whileClosed {}
        GymGraph.whileClosed {}
    }

    private fun food(sql: String) = FoodGraph.database(app).openHelper.writableDatabase.execSQL(sql)

    private fun gym(sql: String) = GymGraph.database(app).openHelper.writableDatabase.execSQL(sql)

    private fun count(db: androidx.room.RoomDatabase, sql: String): Int =
        db.openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getInt(0) }

    private fun logFood(id: Int, day: String, name: String) = food(
        "INSERT INTO log_entry (id, day, slot, foodId, name, brand, grams, unitName, unitCount, kcal100, protein100, " +
            "carbs100, fat100, isLiquid, isEstimate, eatenAt, loggedAt, position) " +
            "VALUES ($id, '$day', 'lunch', NULL, '$name', NULL, 200.0, NULL, NULL, 130.0, 2.7, 28.0, 0.3, 0, 0, 1000, 1000, 0)",
    )

    private fun logWorkout(day: String) = gym(
        "INSERT INTO session (routineId, name, day, startedAt, endedAt, notes, source) VALUES (NULL, 'Push', '$day', 1, 2, '', 'app')",
    )

    private fun addPhoto(name: String) {
        gym("INSERT INTO progress_photo (day, takenAt, fileName) VALUES ('2026-12-06', 1, '$name')")
        File(GymGraph.photoDir(app), name).writeBytes(byteArrayOf(1, 2, 3))
    }

    private fun prefs(file: String) = app.getSharedPreferences(file, Context.MODE_PRIVATE)

    private fun export(): ExportResult = runBlocking(Dispatchers.IO) {
        FitnessBackup.exportTo(app, open = { backupFile.outputStream() }, readBack = { backupFile.inputStream() })
    }

    private fun stage(bytes: ByteArray = backupFile.readBytes()): StageResult = runBlocking(Dispatchers.IO) {
        FitnessBackup.stageFrom(app, ByteArrayInputStream(bytes))
    }

    private fun restore(preview: BackupPreview): Boolean = runBlocking(Dispatchers.IO) {
        FitnessBackup.restoreNow(app, preview.staged)
    }

    private fun savedState() = runBlocking(Dispatchers.IO) {
        logFood(1, "2026-12-07", "Meatballs")
        logWorkout("2026-12-06")
        addPhoto("photo-1.jpg")
        prefs("fitness_insights").edit().putString("experiment", "saved-experiment").putString("done_on", "2026-12-07").commit()
        prefs("fitness_ai").edit().putString("local.url", "http://192.168.1.10:8080").commit()
        prefs("fitness_ai_secrets").edit().putString("claude.key", "secret-value").commit()
    }

    @Test
    fun `a backup restores the food log, workouts, photos and settings it was made with`() {
        savedState()
        val saved = export() as ExportResult.Saved
        assertEquals(BackupCounts(1, LocalDate.of(2026, 12, 7), 1, LocalDate.of(2026, 12, 6), 1), saved.counts)

        val names = BackupArchive.names(backupFile.inputStream())
        assertEquals(listOf("manifest.json", "prefs.json", "fitness_food.db", "fitness_gym.db", "photos/photo-1.jpg"), names)
        val text = String(backupFile.readBytes(), Charsets.ISO_8859_1)
        assertFalse("the API key never goes in the file", "secret-value" in text || "fitness_ai_secrets" in text)

        // After the backup: another meal, the workout deleted, settings changed, the photo gone.
        runBlocking(Dispatchers.IO) {
            logFood(2, "2026-12-08", "Rice")
            gym("DELETE FROM session")
            gym("DELETE FROM progress_photo")
            prefs("fitness_insights").edit().remove("experiment").putString("done_on", "2026-12-08").commit()
            prefs("fitness_ai").edit().putString("local.url", "http://changed").putString("added.later", "x").commit()
        }
        File(GymGraph.photoDir(app), "photo-1.jpg").delete()

        val preview = (stage() as StageResult.Ready).preview
        assertEquals(saved.counts, preview.backup)
        assertEquals(BackupCounts(2, LocalDate.of(2026, 12, 8), 0, null, 0), preview.now)

        assertTrue(restore(preview))
        runBlocking(Dispatchers.IO) {
            val foodDb = FoodGraph.database(app)
            val gymDb = GymGraph.database(app)
            assertEquals(1, count(foodDb, "SELECT COUNT(*) FROM log_entry"))
            assertEquals(1, count(foodDb, "SELECT COUNT(*) FROM log_entry WHERE name = 'Meatballs'"))
            assertEquals(1, count(gymDb, "SELECT COUNT(*) FROM session"))
            assertEquals(1, count(gymDb, "SELECT COUNT(*) FROM progress_photo"))
        }
        assertTrue(File(GymGraph.photoDir(app), "photo-1.jpg").isFile)
        assertEquals("saved-experiment", prefs("fitness_insights").getString("experiment", null))
        assertEquals("2026-12-07", prefs("fitness_insights").getString("done_on", null))
        assertEquals("http://192.168.1.10:8080", prefs("fitness_ai").getString("local.url", null))
        assertFalse("a restore puts the settings back as they were", prefs("fitness_ai").contains("added.later"))
        assertEquals("secret-value", prefs("fitness_ai_secrets").getString("claude.key", null))
        assertFalse(File(app.cacheDir, "fitness-restore").exists())
    }

    @Test
    fun `a backup Room cannot open is put back and the phone keeps its data`() {
        savedState()
        export() as ExportResult.Saved
        // Same file, but the gym database swapped for one that passes every check before Room: the right
        // tables, the columns the dialog counts, the current version. Room still refuses its schema.
        val fake = File(app.cacheDir, "fake-gym.db").apply { delete() }
        SQLiteDatabase.openOrCreateDatabase(fake, null).use { db ->
            listOf("exercise", "logged_set", "progress_photo").forEach { db.execSQL("CREATE TABLE $it (x INTEGER)") }
            db.execSQL("CREATE TABLE session (day TEXT, endedAt INTEGER)")
            db.version = 4
        }
        val bytes = rewrite(mapOf("fitness_gym.db" to fake))
        runBlocking(Dispatchers.IO) { logFood(2, "2026-12-08", "Rice") }

        val preview = (stage(bytes) as StageResult.Ready).preview
        assertFalse(restore(preview))
        runBlocking(Dispatchers.IO) {
            assertEquals(2, count(FoodGraph.database(app), "SELECT COUNT(*) FROM log_entry"))
            assertEquals(1, count(GymGraph.database(app), "SELECT COUNT(*) FROM session"))
        }
        assertFalse(File(app.filesDir, "fitness-restore-previous").exists())
    }

    @Test
    fun `tables named right with other columns are not this app's`() {
        savedState()
        export() as ExportResult.Saved
        val fake = File(app.cacheDir, "columns-gym.db").apply { delete() }
        SQLiteDatabase.openOrCreateDatabase(fake, null).use { db ->
            listOf("exercise", "session", "logged_set", "progress_photo").forEach { db.execSQL("CREATE TABLE $it (x INTEGER)") }
            db.version = 4
        }
        assertEquals(StageResult.Rejected(Rejection.NOT_A_BACKUP), stage(rewrite(mapOf("fitness_gym.db" to fake))))
        assertFalse(File(app.cacheDir, "fitness-restore").exists())
    }

    @Test
    fun `a database from a newer schema is refused before anything changes`() {
        savedState()
        export() as ExportResult.Saved
        val newer = File(app.cacheDir, "newer-gym.db").apply { delete() }
        SQLiteDatabase.openOrCreateDatabase(newer, null).use { db ->
            listOf("exercise", "session", "logged_set", "progress_photo").forEach { db.execSQL("CREATE TABLE $it (x INTEGER)") }
            db.version = 99
        }
        assertEquals(StageResult.Rejected(Rejection.NEWER), stage(rewrite(mapOf("fitness_gym.db" to newer))))
    }

    @Test
    fun `a database that is not this app's is refused`() {
        savedState()
        export() as ExportResult.Saved
        val other = File(app.cacheDir, "other.db").apply { delete() }
        SQLiteDatabase.openOrCreateDatabase(other, null).use { db ->
            db.execSQL("CREATE TABLE notes (x INTEGER)")
            db.version = 1
        }
        assertEquals(StageResult.Rejected(Rejection.NOT_A_BACKUP), stage(rewrite(mapOf("fitness_food.db" to other))))
        val text = File(app.cacheDir, "text.db").apply { writeText("not sqlite at all") }
        assertEquals(StageResult.Rejected(Rejection.NOT_A_BACKUP), stage(rewrite(mapOf("fitness_food.db" to text))))
    }

    @Test
    fun `the meal plan goes in the backup and comes back`() {
        savedState()
        runBlocking(Dispatchers.IO) { planFood("2026-12-09", "Planned rice") }
        export() as ExportResult.Saved
        runBlocking(Dispatchers.IO) { food("DELETE FROM plan_item") }
        assertTrue(restore((stage() as StageResult.Ready).preview))
        runBlocking(Dispatchers.IO) {
            assertEquals(1, count(FoodGraph.database(app), "SELECT COUNT(*) FROM plan_item WHERE name = 'Planned rice'"))
        }
    }

    @Test
    fun `a backup from food database version 2 restores and is brought up to date`() {
        savedState()
        export() as ExportResult.Saved
        val old = File(app.cacheDir, "food-v2.db").apply { delete() }
        SQLiteDatabase.openOrCreateDatabase(old, null).use { db ->
            createFromSchema(db, File("../feature-food/schemas/fitness.food.data.FoodDatabase/2.json"))
            db.execSQL(
                "INSERT INTO log_entry (id, day, slot, foodId, name, brand, grams, unitName, unitCount, kcal100, protein100, " +
                    "carbs100, fat100, isLiquid, isEstimate, eatenAt, loggedAt, position) " +
                    "VALUES (1, '2026-12-01', 'lunch', NULL, 'Old meal', NULL, 200.0, NULL, NULL, 130.0, 2.7, 28.0, 0.3, 0, 0, 1000, 1000, 0)",
            )
            db.version = 2
        }
        runBlocking(Dispatchers.IO) { planFood("2026-12-09", "Planned rice") }

        val preview = (stage(rewrite(mapOf("fitness_food.db" to old))) as StageResult.Ready).preview
        assertTrue(restore(preview))
        runBlocking(Dispatchers.IO) {
            val db = FoodGraph.database(app)
            assertEquals(1, count(db, "SELECT COUNT(*) FROM log_entry WHERE name = 'Old meal'"))
            assertEquals("the backup had no plan", 0, count(db, "SELECT COUNT(*) FROM plan_item"))
            assertEquals(fitness.food.data.FoodDatabase.VERSION, db.openHelper.readableDatabase.version)
        }
    }

    private fun planFood(day: String, name: String) = food(
        "INSERT INTO plan_item (day, slot, foodId, name, brand, grams, unitName, unitCount, kcal100, protein100, carbs100, fat100, " +
            "isLiquid, batchId, state, logEntryId, position, createdAt) " +
            "VALUES ('$day', 'dinner', 1, '$name', NULL, 150.0, NULL, NULL, 130.0, 2.7, 28.0, 0.3, 0, NULL, 'planned', NULL, 0, 1000)",
    )

    /** Builds a database as Room's exported [schema] describes it. */
    private fun createFromSchema(db: SQLiteDatabase, schema: File) {
        val database = org.json.JSONObject(schema.readText()).getJSONObject("database")
        val entities = database.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = entity.optJSONArray("indices") ?: continue
            for (j in 0 until indices.length()) db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
        }
        val setup = database.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
    }

    /** The saved backup with some entries replaced. */
    private fun rewrite(replace: Map<String, File>): ByteArray {
        val dir = File(app.cacheDir, "rewrite").apply { deleteRecursively(); mkdirs() }
        val entries = mutableListOf<Pair<String, File>>()
        var manifest = ""
        var prefsJson = ""
        java.util.zip.ZipInputStream(backupFile.inputStream()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val bytes = zip.readBytes()
                when (e.name) {
                    "manifest.json" -> manifest = String(bytes)
                    "prefs.json" -> prefsJson = String(bytes)
                    else -> entries += e.name to (replace[e.name] ?: File(dir, e.name.replace('/', '_')).apply { writeBytes(bytes) })
                }
            }
        }
        return ByteArrayOutputStream().also { BackupArchive.write(it, manifest, prefsJson, entries) }.toByteArray()
    }
}
