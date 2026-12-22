package fitness.food.data

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** A planned item, and whether the log entry it wrote when eaten is still there. */
data class PlanItemRow(@Embedded val item: PlanItemEntity, val logged: Boolean)

/** A batch, and the grams of it given a slot (planned or eaten; a skipped portion goes back in the freezer). */
data class BatchRow(@Embedded val batch: PlanBatchEntity, val usedGrams: Double)

/** The meal plan, its batches and the shopping list's ticks (D-059). States are `PlanState.key` values. */
@Dao
interface PlanDao {
    @Insert
    suspend fun insert(item: PlanItemEntity): Long

    @Insert
    suspend fun insertAll(items: List<PlanItemEntity>)

    @Update
    suspend fun update(item: PlanItemEntity)

    @Query("SELECT * FROM plan_item WHERE id = :id")
    suspend fun get(id: Long): PlanItemEntity?

    @Query("DELETE FROM plan_item WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT p.*, EXISTS(SELECT 1 FROM log_entry e WHERE e.id = p.logEntryId) AS logged FROM plan_item p WHERE p.id = :id")
    fun itemFlow(id: Long): Flow<PlanItemRow?>

    @Query(
        "SELECT p.*, EXISTS(SELECT 1 FROM log_entry e WHERE e.id = p.logEntryId) AS logged FROM plan_item p " +
            "WHERE p.day BETWEEN :from AND :to ORDER BY p.day, p.position, p.id",
    )
    fun betweenFlow(from: String, to: String): Flow<List<PlanItemRow>>

    @Query(
        "SELECT p.*, EXISTS(SELECT 1 FROM log_entry e WHERE e.id = p.logEntryId) AS logged FROM plan_item p " +
            "WHERE p.day BETWEEN :from AND :to ORDER BY p.day, p.position, p.id",
    )
    suspend fun between(from: String, to: String): List<PlanItemRow>

    /** Clears what is still only planned on [day], for a copy that replaces it; eaten and skipped items stay. */
    @Query("DELETE FROM plan_item WHERE day = :day AND state = 'planned'")
    suspend fun deletePlanned(day: String)

    @Query("DELETE FROM plan_item WHERE batchId = :batchId AND state = 'planned'")
    suspend fun deletePlannedOfBatch(batchId: Long)

    @Query("SELECT COALESCE(MAX(position), -1) FROM plan_item WHERE day = :day")
    suspend fun maxPosition(day: String): Int

    // --- Batches ---

    @Insert
    suspend fun insertBatch(batch: PlanBatchEntity): Long

    @Query("SELECT * FROM plan_batch WHERE id = :id")
    suspend fun batch(id: Long): PlanBatchEntity?

    @Query("DELETE FROM plan_batch WHERE id = :id")
    suspend fun deleteBatch(id: Long)

    @Query(
        "SELECT b.*, COALESCE((SELECT SUM(p.grams) FROM plan_item p WHERE p.batchId = b.id AND p.state != 'skipped'), 0) " +
            "AS usedGrams FROM plan_batch b ORDER BY b.day DESC, b.id DESC",
    )
    fun batchesFlow(): Flow<List<BatchRow>>

    @Query(
        "SELECT b.*, COALESCE((SELECT SUM(p.grams) FROM plan_item p WHERE p.batchId = b.id AND p.state != 'skipped'), 0) " +
            "AS usedGrams FROM plan_batch b ORDER BY b.day DESC, b.id DESC",
    )
    suspend fun batches(): List<BatchRow>

    // --- Shopping list ticks ---

    @Query("SELECT * FROM shopping_tick")
    fun ticksFlow(): Flow<List<ShoppingTickEntity>>

    @Upsert
    suspend fun tick(tick: ShoppingTickEntity)

    @Query("DELETE FROM shopping_tick WHERE foodId = :foodId")
    suspend fun untick(foodId: Long)

    @Query("DELETE FROM shopping_tick")
    suspend fun clearTicks()
}
