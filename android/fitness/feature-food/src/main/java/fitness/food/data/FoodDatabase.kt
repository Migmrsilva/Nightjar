package fitness.food.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * The food module's own database, `fitness_food.db`, separate from the strap app's and the gym's
 * (docs/DECISIONS.md, D-031). Every schema change needs a migration and a test against the exported schema in
 * android/fitness/feature-food/schemas/: version 1 is on a phone.
 *
 * Version 2 adds the days ticked as complete (D-049). Only a new table.
 *
 * Version 3 adds the meal plan, its batches and the shopping list's ticks (D-059). New tables only.
 */
@Database(
    entities = [
        FoodEntity::class,
        FoodUnitEntity::class,
        RecipeItemEntity::class,
        LogEntryEntity::class,
        SavedMealEntity::class,
        SavedMealItemEntity::class,
        FoodSettingEntity::class,
        DayCompleteEntity::class,
        PlanBatchEntity::class,
        PlanItemEntity::class,
        ShoppingTickEntity::class,
    ],
    version = FoodDatabase.VERSION,
    exportSchema = true,
)
abstract class FoodDatabase : RoomDatabase() {
    abstract fun foodDao(): FoodDao
    abstract fun logDao(): LogDao
    abstract fun mealDao(): MealDao
    abstract fun settingsDao(): FoodSettingsDao
    abstract fun planDao(): PlanDao

    companion object {
        const val FILE_NAME = "fitness_food.db"

        /** The schema version; a backup from a newer one is refused (D-057). */
        const val VERSION = 3

        fun open(context: Context): FoodDatabase =
            Room.databaseBuilder(context.applicationContext, FoodDatabase::class.java, FILE_NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()

        /** The SQL is Room's own, copied from schemas/fitness.food.data.FoodDatabase/2.json. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `food_day_complete` (`day` TEXT NOT NULL, `markedAt` INTEGER NOT NULL, PRIMARY KEY(`day`))")
            }
        }

        /** The SQL is Room's own, copied from schemas/fitness.food.data.FoodDatabase/3.json. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `plan_batch` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `recipeId` INTEGER NOT NULL, " +
                        "`name` TEXT NOT NULL, `day` TEXT NOT NULL, `portions` INTEGER NOT NULL, `portionGrams` REAL NOT NULL, " +
                        "`kcal100` REAL NOT NULL, `protein100` REAL NOT NULL, `carbs100` REAL NOT NULL, `fat100` REAL NOT NULL, " +
                        "`isLiquid` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_plan_batch_recipeId` ON `plan_batch` (`recipeId`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `plan_item` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `day` TEXT NOT NULL, " +
                        "`slot` TEXT NOT NULL, `foodId` INTEGER NOT NULL, `name` TEXT NOT NULL, `brand` TEXT, `grams` REAL NOT NULL, " +
                        "`unitName` TEXT, `unitCount` REAL, `kcal100` REAL NOT NULL, `protein100` REAL NOT NULL, `carbs100` REAL NOT NULL, " +
                        "`fat100` REAL NOT NULL, `isLiquid` INTEGER NOT NULL, `batchId` INTEGER, `state` TEXT NOT NULL, `logEntryId` INTEGER, " +
                        "`position` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`batchId`) REFERENCES `plan_batch`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE SET NULL )",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_plan_item_day` ON `plan_item` (`day`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_plan_item_batchId` ON `plan_item` (`batchId`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `shopping_tick` (`foodId` INTEGER NOT NULL, `grams` REAL NOT NULL, " +
                        "`tickedAt` INTEGER NOT NULL, PRIMARY KEY(`foodId`))",
                )
            }
        }
    }
}
