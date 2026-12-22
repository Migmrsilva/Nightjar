package fitness.gym.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Versions 1, 2 and 3 have been on a phone, so their upgrades are pinned: build an old file from the exported
 * schema, with a workout in it, then open it as the current version. Room checks the migrated tables against the
 * current entities when it opens, and throws if a table or column is missing or of the wrong type.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class GymMigrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "gym-migration-test.db"

    @After
    fun clean() {
        context.deleteDatabase(name)
    }

    private fun createVersion(version: Int) {
        val schema = JSONObject(File("schemas/fitness.gym.data.GymDatabase/$version.json").readText()).getJSONObject("database")
        assertEquals(version, schema.getInt("version"))
        val file = context.getDatabasePath(name).apply { parentFile?.mkdirs() }
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = entity.optJSONArray("indices") ?: continue
            for (j in 0 until indices.length()) {
                db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
        }
        val setup = schema.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) db.execSQL(setup.getString(i))

        db.execSQL("INSERT INTO routine (id, name, notes, position, createdAt) VALUES (1, 'Legs', '', 0, 0)")
        db.execSQL(
            "INSERT INTO routine_exercise (id, routineId, position, exerciseId, targetSets, repMin, repMax, restSeconds) " +
                "VALUES (1, 1, 0, 'Barbell_Squat', 3, 6, 10, 150)",
        )
        db.execSQL(
            "INSERT INTO session (id, routineId, name, day, startedAt, endedAt, notes, source, externalId) " +
                "VALUES (1, 1, 'Legs', '2026-11-30', 1000, 2000, '', 'app', NULL)",
        )
        db.execSQL(
            "INSERT INTO session_exercise (id, sessionId, position, exerciseId, notes, restSeconds, repMin, repMax) " +
                "VALUES (1, 1, 0, 'Barbell_Squat', '', 150, 6, 10)",
        )
        db.execSQL(
            "INSERT INTO logged_set (id, sessionExerciseId, position, weightKg, reps, rir, isWarmup, completedAt) " +
                "VALUES (1, 1, 0, 100.0, 6, 2, 0, 1500)",
        )
        db.version = version
        db.close()
    }

    private fun openCurrent(): GymDatabase = Room.databaseBuilder(context, GymDatabase::class.java, name)
        .addMigrations(GymDatabase.MIGRATION_1_2, GymDatabase.MIGRATION_2_3, GymDatabase.MIGRATION_3_4)
        .allowMainThreadQueries()
        .build()

    @Test
    fun `version 1 upgrades to the current version and keeps every row`() = runBlocking<Unit> {
        createVersion(1)
        val db = openCurrent()
        try {
            val item = db.routineDao().items(1).single()
            assertEquals("Barbell_Squat", item.exerciseId)
            assertEquals(150, item.restSeconds)
            assertNull(item.workSeconds)

            val set = db.sessionDao().exerciseHistory("Barbell_Squat", excludeSessionId = -1).single()
            assertEquals(100.0, set.weightKg!!, 0.0)
            assertEquals(6, set.reps)
            assertNull(set.workSeconds)
            assertNull(set.speedKmh)
            assertNull(set.inclinePct)
            assertEquals(4, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
        }
    }

    @Test
    fun `version 2 upgrades to version 3 with empty body tables that work`() = runBlocking<Unit> {
        createVersion(2)
        val db = openCurrent()
        try {
            assertEquals(1, db.sessionDao().exerciseHistory("Barbell_Squat", excludeSessionId = -1).size)
            val body = db.bodyDao()
            assertEquals(0, body.weights("0000-01-01", "9999-12-31").size)
            body.upsertWeight(BodyWeightEntity("2026-12-06", 81.2, 1))
            body.upsertMeasurement(BodyMeasurementEntity("2026-12-06", "waist", 86.0, 1))
            val id = body.insertPhoto(ProgressPhotoEntity(day = "2026-12-06", takenAt = 1, fileName = "p.jpg"))
            assertEquals(81.2, body.weights("2026-12-01", "2026-12-31").single().kg, 0.0)
            assertEquals("waist", body.measurements("2026-12-01", "2026-12-31").single().kind)
            assertEquals("p.jpg", body.photo(id)!!.fileName)
            assertEquals(4, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
        }
    }

    @Test
    fun `version 3 upgrades to version 4 with sessions unrated and ratable`() = runBlocking<Unit> {
        createVersion(3)
        val db = openCurrent()
        try {
            val sessions = db.sessionDao()
            assertNull(sessions.session(1)!!.effort)
            sessions.setEffort(1, 7)
            assertEquals(7, sessions.session(1)!!.effort)
            assertEquals(1, sessions.exerciseHistory("Barbell_Squat", excludeSessionId = -1).size)
            assertEquals(4, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
        }
    }
}
