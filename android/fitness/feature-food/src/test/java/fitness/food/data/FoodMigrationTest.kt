package fitness.food.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Every version has been on a phone, so each upgrade is pinned: build the old file from its exported schema,
 * with rows in it, then open it as the current version. Room checks the migrated tables against the current
 * entities when it opens, and throws if a table or column is missing or of the wrong type.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class FoodMigrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "food-migration-test.db"

    @After
    fun clean() {
        context.deleteDatabase(name)
    }

    private fun createVersion(version: Int) {
        val schema = JSONObject(File("schemas/fitness.food.data.FoodDatabase/$version.json").readText()).getJSONObject("database")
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

        db.execSQL(
            "INSERT INTO log_entry (id, day, slot, foodId, name, brand, grams, unitName, unitCount, kcal100, protein100, " +
                "carbs100, fat100, isLiquid, isEstimate, eatenAt, loggedAt, position) " +
                "VALUES (1, '2026-12-05', 'lunch', NULL, 'Rice', NULL, 200.0, NULL, NULL, 130.0, 2.7, 28.0, 0.3, 0, 0, 1000, 1000, 0)",
        )
        db.execSQL("INSERT INTO food_setting (`key`, value) VALUES ('target_protein', '160')")
        db.version = version
        db.close()
    }

    private fun openCurrent(): FoodDatabase = Room.databaseBuilder(context, FoodDatabase::class.java, name)
        .addMigrations(FoodDatabase.MIGRATION_1_2, FoodDatabase.MIGRATION_2_3)
        .allowMainThreadQueries()
        .build()

    /** A row in every table version 2 has, on top of the ones [createVersion] adds. */
    private fun fillVersion2() {
        val db = SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE)
        db.execSQL(
            "INSERT INTO food (id, source, sourceId, name, brand, barcode, kcal100, protein100, carbs100, fat100, isLiquid, excluded, " +
                "hidden, cookedWeightG, portions, createdAt, updatedAt) VALUES " +
                "(1, 'custom', NULL, 'Rice', NULL, NULL, 130.0, 2.7, 28.0, 0.3, 0, 0, 0, NULL, NULL, 1000, 1000), " +
                "(2, 'recipe', NULL, 'Rice bowl', NULL, NULL, 130.0, 2.7, 28.0, 0.3, 0, 0, 0, 450.0, 2, 1000, 1000)",
        )
        db.execSQL("INSERT INTO food_unit (id, foodId, name, grams, position) VALUES (1, 1, 'spoon', 50.0, 0), (2, 2, 'portion', 225.0, -1)")
        db.execSQL("INSERT INTO recipe_item (id, recipeId, ingredientId, grams, position) VALUES (1, 2, 1, 500.0, 0)")
        db.execSQL("INSERT INTO saved_meal (id, name, position, createdAt) VALUES (1, 'Lunch', 0, 1000)")
        db.execSQL("INSERT INTO saved_meal_item (id, mealId, foodId, grams, unitName, unitCount, position) VALUES (1, 1, 1, 100.0, 'spoon', 2.0, 0)")
        db.execSQL("INSERT INTO food_day_complete (day, markedAt) VALUES ('2026-12-05', 2000)")
        db.close()
    }

    @Test
    fun `version 2 upgrades to version 3 with every row and a working plan`() = runBlocking<Unit> {
        createVersion(2)
        fillVersion2()
        val db = openCurrent()
        try {
            val sql = db.openHelper.readableDatabase
            val counts = listOf("food", "food_unit", "recipe_item", "log_entry", "saved_meal", "saved_meal_item", "food_setting", "food_day_complete")
                .associateWith { table -> sql.query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) } }
            assertEquals(mapOf("food" to 2, "food_unit" to 2, "recipe_item" to 1, "log_entry" to 1, "saved_meal" to 1, "saved_meal_item" to 1, "food_setting" to 1, "food_day_complete" to 1), counts)
            assertEquals("Rice", db.logDao().day("2026-12-05").single().name)
            assertEquals(listOf("2026-12-05"), db.logDao().completeDays("2026-12-01", "2026-12-31"))
            assertEquals(500.0, db.foodDao().recipeItems(2).single().grams, 0.0)
            assertEquals(FoodDatabase.VERSION, sql.version)

            val plan = db.planDao()
            val batch = plan.insertBatch(
                PlanBatchEntity(
                    recipeId = 2, name = "Rice bowl", day = "2026-12-08", portions = 4, portionGrams = 225.0, kcal100 = 130.0,
                    protein100 = 2.7, carbs100 = 28.0, fat100 = 0.3, createdAt = 3000,
                ),
            )
            plan.insert(
                PlanItemEntity(
                    day = "2026-12-08", slot = "dinner", foodId = 2, name = "Rice bowl", grams = 225.0, unitName = "portion",
                    unitCount = 1.0, kcal100 = 130.0, protein100 = 2.7, carbs100 = 28.0, fat100 = 0.3, batchId = batch,
                    position = 0, createdAt = 3000,
                ),
            )
            plan.tick(ShoppingTickEntity(1, 500.0, 3000))
            assertEquals(225.0, plan.batches().single().usedGrams, 0.0)
            assertEquals(1, plan.ticksFlow().first().size)
            // The foreign key holds: removing the batch keeps the item without it.
            plan.deleteBatch(batch)
            assertNull(plan.between("2026-12-08", "2026-12-08").single().item.batchId)
        } finally {
            db.close()
        }
    }

    @Test
    fun `version 1 upgrades to the current version with every row and a working day tick`() = runBlocking<Unit> {
        createVersion(1)
        val db = openCurrent()
        try {
            val log = db.logDao()
            assertEquals("Rice", log.day("2026-12-05").single().name)
            assertEquals("160", db.settingsDao().get("target_protein"))
            assertFalse(log.completeFlow("2026-12-05").first())
            log.markComplete(DayCompleteEntity("2026-12-05", 2000))
            assertTrue(log.completeFlow("2026-12-05").first())
            assertEquals(listOf("2026-12-05"), log.completeDays("2026-12-01", "2026-12-31"))
            assertEquals(FoodDatabase.VERSION, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
        }
    }
}
