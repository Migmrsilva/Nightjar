package fitness.food.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface FoodDao {
    @Insert
    suspend fun insert(food: FoodEntity): Long

    @Insert
    suspend fun insertAll(foods: List<FoodEntity>): List<Long>

    @Update
    suspend fun update(food: FoodEntity)

    @Query("SELECT * FROM food WHERE id = :id")
    suspend fun get(id: Long): FoodEntity?

    @Query("SELECT * FROM food WHERE id IN (:ids)")
    suspend fun getAll(ids: Collection<Long>): List<FoodEntity>

    @Query("SELECT * FROM food WHERE id = :id")
    fun flow(id: Long): Flow<FoodEntity?>

    @Query("SELECT * FROM food WHERE source = :source AND sourceId = :sourceId")
    suspend fun bySource(source: String, sourceId: String): FoodEntity?

    /** The food a scanned code belongs to: a visible one first, then the most recently changed. */
    @Query("SELECT * FROM food WHERE barcode = :code ORDER BY hidden, updatedAt DESC LIMIT 1")
    suspend fun byBarcode(code: String): FoodEntity?

    /** Every food search can list; the ranking is done in Kotlin (FoodSearch), a few thousand rows at most. */
    @Query("SELECT id, name, brand, source, kcal100, protein100, isLiquid FROM food WHERE hidden = 0")
    fun searchableFlow(): Flow<List<SearchRow>>

    @Query("SELECT * FROM food WHERE excluded = 1 AND hidden = 0 ORDER BY name COLLATE NOCASE")
    fun excludedFlow(): Flow<List<FoodEntity>>

    @Query("SELECT id FROM food WHERE excluded = 1")
    fun excludedIdsFlow(): Flow<List<Long>>

    @Query("SELECT * FROM food WHERE source = 'recipe' AND hidden = 0 ORDER BY name COLLATE NOCASE")
    fun recipesFlow(): Flow<List<FoodEntity>>

    @Query("SELECT * FROM food WHERE source = 'custom' AND hidden = 0 ORDER BY name COLLATE NOCASE")
    fun customFlow(): Flow<List<FoodEntity>>

    @Query("UPDATE food SET excluded = :excluded, updatedAt = :now WHERE id = :id")
    suspend fun setExcluded(id: Long, excluded: Boolean, now: Long)

    @Query("UPDATE food SET hidden = :hidden, updatedAt = :now WHERE id = :id")
    suspend fun setHidden(id: Long, hidden: Boolean, now: Long)

    @Query("SELECT COUNT(*) FROM food WHERE source = :source")
    fun countFlow(source: String): Flow<Int>

    @Query("SELECT id, sourceId FROM food WHERE source = :source")
    suspend fun idsBySourceId(source: String): List<SourceIdRow>

    // --- Household units ---

    @Insert
    suspend fun insertUnit(unit: FoodUnitEntity): Long

    @Insert
    suspend fun insertUnits(units: List<FoodUnitEntity>)

    @Query("DELETE FROM food_unit WHERE id = :id")
    suspend fun deleteUnit(id: Long)

    @Query("DELETE FROM food_unit WHERE foodId = :foodId AND name = :name")
    suspend fun deleteUnitNamed(foodId: Long, name: String)

    @Query("DELETE FROM food_unit WHERE foodId = :foodId AND name IN (:names)")
    suspend fun deleteUnitsNamed(foodId: Long, names: List<String>)

    @Query("SELECT * FROM food_unit WHERE foodId = :foodId ORDER BY position, id")
    suspend fun units(foodId: Long): List<FoodUnitEntity>

    @Query("SELECT * FROM food_unit WHERE foodId = :foodId ORDER BY position, id")
    fun unitsFlow(foodId: Long): Flow<List<FoodUnitEntity>>

    @Query("SELECT COALESCE(MAX(position), -1) FROM food_unit WHERE foodId = :foodId")
    suspend fun maxUnitPosition(foodId: Long): Int

    // --- Recipe ingredients ---

    @Insert
    suspend fun insertRecipeItems(items: List<RecipeItemEntity>)

    @Query("DELETE FROM recipe_item WHERE recipeId = :recipeId")
    suspend fun deleteRecipeItems(recipeId: Long)

    @Query("SELECT * FROM recipe_item WHERE recipeId = :recipeId ORDER BY position, id")
    suspend fun recipeItems(recipeId: Long): List<RecipeItemEntity>

    @Query("SELECT DISTINCT recipeId FROM recipe_item WHERE ingredientId = :foodId")
    suspend fun recipesUsing(foodId: Long): List<Long>
}

/** The columns food search needs. */
data class SearchRow(
    val id: Long,
    val name: String,
    val brand: String?,
    val source: String,
    val kcal100: Double,
    val protein100: Double,
    val isLiquid: Boolean,
)

data class SourceIdRow(val id: Long, val sourceId: String?)

/** How often and how lately a food was logged. */
data class FoodUse(val foodId: Long, val uses: Int, val lastUsed: Long)

@Dao
interface LogDao {
    @Insert
    suspend fun insert(entry: LogEntryEntity): Long

    @Insert
    suspend fun insertAll(entries: List<LogEntryEntity>)

    @Update
    suspend fun update(entry: LogEntryEntity)

    @Query("DELETE FROM log_entry WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM log_entry WHERE id = :id")
    suspend fun get(id: Long): LogEntryEntity?

    @Query("SELECT * FROM log_entry WHERE id = :id")
    fun flow(id: Long): Flow<LogEntryEntity?>

    @Query("SELECT * FROM log_entry WHERE day = :day ORDER BY position, id")
    fun dayFlow(day: String): Flow<List<LogEntryEntity>>

    @Query("SELECT * FROM log_entry WHERE day = :day ORDER BY position, id")
    suspend fun day(day: String): List<LogEntryEntity>

    @Query("SELECT * FROM log_entry WHERE day = :day AND slot = :slot ORDER BY position, id")
    suspend fun slot(day: String, slot: String): List<LogEntryEntity>

    /** Days are yyyy-MM-dd text, so text order is date order. */
    @Query("SELECT * FROM log_entry WHERE day BETWEEN :from AND :to ORDER BY day, position, id")
    suspend fun between(from: String, to: String): List<LogEntryEntity>

    @Query("SELECT COALESCE(MAX(position), -1) FROM log_entry WHERE day = :day")
    suspend fun maxPosition(day: String): Int

    /** Foods logged since [since], most recent first. */
    @Query(
        "SELECT foodId, COUNT(*) AS uses, MAX(loggedAt) AS lastUsed FROM log_entry " +
            "WHERE foodId IS NOT NULL AND loggedAt >= :since GROUP BY foodId ORDER BY lastUsed DESC",
    )
    fun usesSinceFlow(since: Long): Flow<List<FoodUse>>

    @Query(
        "SELECT foodId, COUNT(*) AS uses, MAX(loggedAt) AS lastUsed FROM log_entry " +
            "WHERE foodId IS NOT NULL AND loggedAt >= :since GROUP BY foodId ORDER BY lastUsed DESC",
    )
    suspend fun usesSince(since: Long): List<FoodUse>

    /** The last time [foodId] was logged: its amount is the one offered next time. */
    @Query("SELECT * FROM log_entry WHERE foodId = :foodId ORDER BY loggedAt DESC, id DESC LIMIT 1")
    suspend fun lastFor(foodId: Long): LogEntryEntity?

    @Query("SELECT * FROM log_entry WHERE foodId IN (:foodIds) ORDER BY loggedAt DESC, id DESC")
    suspend fun allFor(foodIds: Collection<Long>): List<LogEntryEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM food_day_complete WHERE day = :day)")
    fun completeFlow(day: String): Flow<Boolean>

    @Upsert
    suspend fun markComplete(mark: DayCompleteEntity)

    @Query("DELETE FROM food_day_complete WHERE day = :day")
    suspend fun unmarkComplete(day: String)

    @Query("SELECT day FROM food_day_complete WHERE day BETWEEN :from AND :to")
    suspend fun completeDays(from: String, to: String): List<String>
}

/** A saved meal's item with its food, for totals and logging. */
data class SavedMealItemRow(
    val id: Long,
    val mealId: Long,
    val foodId: Long,
    val grams: Double,
    val unitName: String?,
    val unitCount: Double?,
    val position: Int,
    val name: String,
    val brand: String?,
    val kcal100: Double,
    val protein100: Double,
    val carbs100: Double,
    val fat100: Double,
    val isLiquid: Boolean,
    val excluded: Boolean,
)

@Dao
interface MealDao {
    @Insert
    suspend fun insert(meal: SavedMealEntity): Long

    @Query("UPDATE saved_meal SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM saved_meal WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM saved_meal ORDER BY position, id")
    fun mealsFlow(): Flow<List<SavedMealEntity>>

    @Query("SELECT * FROM saved_meal WHERE id = :id")
    suspend fun get(id: Long): SavedMealEntity?

    @Query("SELECT COALESCE(MAX(position), -1) FROM saved_meal")
    suspend fun maxPosition(): Int

    @Insert
    suspend fun insertItem(item: SavedMealItemEntity): Long

    @Insert
    suspend fun insertItems(items: List<SavedMealItemEntity>)

    @Query("UPDATE saved_meal_item SET grams = :grams, unitName = :unitName, unitCount = :unitCount WHERE id = :id")
    suspend fun updateItem(id: Long, grams: Double, unitName: String?, unitCount: Double?)

    @Query("DELETE FROM saved_meal_item WHERE id = :id")
    suspend fun deleteItem(id: Long)

    @Query("SELECT COALESCE(MAX(position), -1) FROM saved_meal_item WHERE mealId = :mealId")
    suspend fun maxItemPosition(mealId: Long): Int

    @Query(
        "SELECT i.id, i.mealId, i.foodId, i.grams, i.unitName, i.unitCount, i.position, f.name, f.brand, " +
            "f.kcal100, f.protein100, f.carbs100, f.fat100, f.isLiquid, f.excluded " +
            "FROM saved_meal_item i JOIN food f ON f.id = i.foodId ORDER BY i.mealId, i.position, i.id",
    )
    fun itemsFlow(): Flow<List<SavedMealItemRow>>

    @Query(
        "SELECT i.id, i.mealId, i.foodId, i.grams, i.unitName, i.unitCount, i.position, f.name, f.brand, " +
            "f.kcal100, f.protein100, f.carbs100, f.fat100, f.isLiquid, f.excluded " +
            "FROM saved_meal_item i JOIN food f ON f.id = i.foodId WHERE i.mealId = :mealId ORDER BY i.position, i.id",
    )
    suspend fun items(mealId: Long): List<SavedMealItemRow>
}

@Dao
interface FoodSettingsDao {
    @Query("SELECT * FROM food_setting")
    fun allFlow(): Flow<List<FoodSettingEntity>>

    @Query("SELECT value FROM food_setting WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Upsert
    suspend fun put(setting: FoodSettingEntity)

    @Query("DELETE FROM food_setting WHERE `key` = :key")
    suspend fun remove(key: String)
}
