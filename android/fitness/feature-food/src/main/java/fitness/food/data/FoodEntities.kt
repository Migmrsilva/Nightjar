package fitness.food.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * Room tables of fitness_food.db (docs/DECISIONS.md, D-031). Times are epoch milliseconds; `day` is the
 * local calendar date (yyyy-MM-dd) an entry belongs to, stored so a later time-zone change cannot move a meal
 * to another day. Nutrient values are per 100 g, or per 100 ml for a liquid.
 */

/** Where a food's values come from. [key] is the stored value. */
enum class FoodSource(val key: String) {
    /** The user's own NEVO file, imported unchanged (D-030). */
    NEVO("nevo"),

    /** An Open Food Facts product, cached after a barcode lookup (ODbL). */
    OPEN_FOOD_FACTS("off"),

    /** The bundled everyday foods from USDA FoodData Central, imported unchanged (public domain, D-036). */
    USDA("usda"),

    /** Typed in by the user. */
    CUSTOM("custom"),

    /** The user's recipe: values worked out from its ingredients. */
    RECIPE("recipe");

    companion object {
        fun fromKey(key: String): FoodSource = entries.firstOrNull { it.key == key } ?: CUSTOM
    }
}

/**
 * A food. NEVO, USDA and Open Food Facts rows are their source's values as imported; the user can add
 * household units and mark a food excluded or hidden, but an imported food's values are never changed (for
 * NEVO, RIVM's conditions).
 */
@Entity(
    tableName = "food",
    indices = [
        Index(value = ["source", "sourceId"], unique = true),
        Index("barcode"),
        Index("name"),
    ],
)
data class FoodEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** `FoodSource.key`. */
    val source: String,
    /** The NEVO code, Open Food Facts code or USDA FDC id; null for custom foods and recipes. */
    val sourceId: String?,
    val name: String,
    val brand: String? = null,
    /** EAN/UPC on the pack, digits only: Open Food Facts products, and custom foods the user scanned. */
    val barcode: String? = null,
    val kcal100: Double,
    val protein100: Double,
    val carbs100: Double,
    val fat100: Double,
    /** Values are per 100 ml and amounts are shown in ml (1 ml is counted as 1 g). */
    val isLiquid: Boolean = false,
    /** On the user's excluded list: never suggested. */
    val excluded: Boolean = false,
    /** Deleted by the user. Kept so saved meals and recipes that use it still work; never listed in search. */
    val hidden: Boolean = false,
    /** Recipes: the finished weight, when weighed after cooking; null means the raw weight. */
    val cookedWeightG: Double? = null,
    /** Recipes: how many portions the dish makes; adds a "portion" unit. */
    val portions: Int? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/** A household unit with its gram weight (spec: "1 drumstick, 1 spoon of rice, 1 egg"). */
@Entity(
    tableName = "food_unit",
    foreignKeys = [
        ForeignKey(entity = FoodEntity::class, parentColumns = ["id"], childColumns = ["foodId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("foodId")],
)
data class FoodUnitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val foodId: Long,
    val name: String,
    val grams: Double,
    val position: Int,
)

/** One ingredient of a recipe. The ingredient food is never deleted, only hidden, so no foreign key to it. */
@Entity(
    tableName = "recipe_item",
    foreignKeys = [
        ForeignKey(entity = FoodEntity::class, parentColumns = ["id"], childColumns = ["recipeId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("recipeId"), Index("ingredientId")],
)
data class RecipeItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val recipeId: Long,
    val ingredientId: Long,
    val grams: Double,
    val position: Int,
)

/**
 * Something eaten. The food's name and values per 100 g are copied in when it is logged, so changing or
 * deleting a food later never changes a day already logged, and the day's totals stay what they were.
 */
@Entity(
    tableName = "log_entry",
    indices = [Index("day"), Index("foodId"), Index("loggedAt")],
)
data class LogEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val day: String,
    /** `MealSlot.key`. */
    val slot: String,
    /** The food it came from; null for an estimate typed in without a food. */
    val foodId: Long?,
    val name: String,
    val brand: String? = null,
    val grams: Double,
    /** The household unit it was entered in, and how many; null when entered in grams. */
    val unitName: String? = null,
    val unitCount: Double? = null,
    val kcal100: Double,
    val protein100: Double,
    val carbs100: Double,
    val fat100: Double,
    val isLiquid: Boolean = false,
    /** Restaurant mode: an estimate rather than weighed food, shown with a marker (spec). */
    val isEstimate: Boolean = false,
    /** When it was eaten; feeds "last meal time" in the daily log. */
    val eatenAt: Long,
    val loggedAt: Long,
    val position: Int,
)

/** A whole plate logged in one tap (spec, saved meals). */
@Entity(tableName = "saved_meal")
data class SavedMealEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val position: Int,
    val createdAt: Long,
)

@Entity(
    tableName = "saved_meal_item",
    foreignKeys = [
        ForeignKey(entity = SavedMealEntity::class, parentColumns = ["id"], childColumns = ["mealId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("mealId"), Index("foodId")],
)
data class SavedMealItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mealId: Long,
    val foodId: Long,
    val grams: Double,
    val unitName: String? = null,
    val unitCount: Double? = null,
    val position: Int,
)

/**
 * A day the user ticked as complete on the Meals tab: everything eaten that day is logged (D-049). No row means
 * not complete.
 */
@Entity(tableName = "food_day_complete")
data class DayCompleteEntity(@PrimaryKey val day: String, val markedAt: Long)

/** Food settings and targets as key and value. */
@Entity(tableName = "food_setting")
data class FoodSettingEntity(@PrimaryKey val key: String, @ColumnInfo(name = "value") val value: String)

/**
 * A recipe cooked as a batch (meal planning, D-059): [portions] portions of [portionGrams] each, with the recipe's
 * values per 100 g copied in when it was cooked. Portions not given a slot stay on it, frozen, for a later week.
 * The shopping list buys the whole batch once, for [day], the day it is cooked.
 */
@Entity(tableName = "plan_batch", indices = [Index("recipeId")])
data class PlanBatchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val recipeId: Long,
    val name: String,
    val day: String,
    val portions: Int,
    val portionGrams: Double,
    val kcal100: Double,
    val protein100: Double,
    val carbs100: Double,
    val fat100: Double,
    val isLiquid: Boolean = false,
    val createdAt: Long,
)

/**
 * Something planned for a meal slot of a day (meal planning, D-059). The food's name and values per 100 g are
 * copied in, as a log entry's are, so changing or deleting the food never changes the plan. `state` is the
 * `PlanState.key`; an eaten item links the log entry it wrote. A portion of a batch carries its `batchId`; when the
 * batch is removed, items already eaten or skipped keep their values and lose the link.
 */
@Entity(
    tableName = "plan_item",
    foreignKeys = [
        ForeignKey(entity = PlanBatchEntity::class, parentColumns = ["id"], childColumns = ["batchId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("day"), Index("batchId")],
)
data class PlanItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val day: String,
    /** `MealSlot.key`. */
    val slot: String,
    val foodId: Long,
    val name: String,
    val brand: String? = null,
    val grams: Double,
    val unitName: String? = null,
    val unitCount: Double? = null,
    val kcal100: Double,
    val protein100: Double,
    val carbs100: Double,
    val fat100: Double,
    val isLiquid: Boolean = false,
    val batchId: Long? = null,
    val state: String = "planned",
    val logEntryId: Long? = null,
    val position: Int,
    val createdAt: Long,
)

/**
 * A line of the shopping list ticked off, with the grams it was ticked at: when the plan later needs more of
 * that food, the line shows what is still to buy.
 */
@Entity(tableName = "shopping_tick")
data class ShoppingTickEntity(@PrimaryKey val foodId: Long, val grams: Double, val tickedAt: Long)
