package fitness.food.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import fitness.food.R
import fitness.food.data.FoodSource
import fitness.food.logic.ActivityLevel
import fitness.food.logic.Macros
import fitness.food.logic.MealSlot
import fitness.food.logic.Portion
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Number formatting for the food screens. Totals are shown rounded; the stored values never are. */
internal object FoodFormat {
    private val dayFormat = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())
    private val longDayFormat = DateTimeFormatter.ofPattern("EEEE d MMM", Locale.getDefault())

    fun kcal(value: Double): String = "%,d".format(value.roundToInt())

    fun grams(value: Double): String = value.roundToInt().toString()

    /** One decimal below 10 g, so 0.4 g of fat does not read as 0. */
    fun gramsFine(value: Double): String = if (abs(value) < 10) "%.1f".format(value) else value.roundToInt().toString()

    /** An amount as typed: whole numbers without decimals, otherwise up to two. */
    fun amount(value: Double): String =
        if (value == value.roundToInt().toDouble()) value.roundToInt().toString() else "%.2f".format(value).trimEnd('0').trimEnd('.', ',')

    /** Millilitres as litres with one decimal: 1250 is "1.3". */
    fun litres(ml: Int): String = "%.1f".format(ml / 1000.0)

    fun day(day: LocalDate): String = dayFormat.format(day)

    /** "Wednesday 9 Dec", for a day of the meal plan. */
    fun longDay(day: LocalDate): String = longDayFormat.format(day)

    /** Parses what the user typed, with a comma or a point as the decimal mark; null when it is not a number. */
    fun parse(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
}

@StringRes
internal fun MealSlot.labelRes(): Int = when (this) {
    MealSlot.BREAKFAST -> R.string.food_slot_breakfast
    MealSlot.LUNCH -> R.string.food_slot_lunch
    MealSlot.DINNER -> R.string.food_slot_dinner
    MealSlot.SNACKS -> R.string.food_slot_snacks
}

@StringRes
internal fun ActivityLevel.labelRes(): Int = when (this) {
    ActivityLevel.SEDENTARY -> R.string.food_activity_sedentary
    ActivityLevel.LIGHT -> R.string.food_activity_light
    ActivityLevel.MODERATE -> R.string.food_activity_moderate
    ActivityLevel.VERY -> R.string.food_activity_very
    ActivityLevel.EXTRA -> R.string.food_activity_extra
}

@StringRes
internal fun FoodSource.labelRes(): Int = when (this) {
    FoodSource.NEVO -> R.string.food_source_nevo
    FoodSource.OPEN_FOOD_FACTS -> R.string.food_source_off
    FoodSource.USDA -> R.string.food_source_usda
    FoodSource.CUSTOM -> R.string.food_source_custom
    FoodSource.RECIPE -> R.string.food_source_recipe
}

/** "Today", "Yesterday", "Tomorrow" or the date. */
@Composable
internal fun dayLabel(day: LocalDate, today: LocalDate): String = when (day) {
    today -> stringResource(R.string.food_today)
    today.minusDays(1) -> stringResource(R.string.food_yesterday)
    today.plusDays(1) -> stringResource(R.string.food_tomorrow)
    else -> FoodFormat.day(day)
}

/** "Today, Wednesday 2 Dec", "Tomorrow, Thursday 3 Dec" or "Friday 4 Dec". */
@Composable
internal fun planDayTitle(day: LocalDate, today: LocalDate): String = when (day) {
    today -> stringResource(R.string.food_plan_day_today, FoodFormat.longDay(day))
    today.plusDays(1) -> stringResource(R.string.food_plan_day_tomorrow, FoodFormat.longDay(day))
    else -> FoodFormat.longDay(day)
}

/** "150 g", "250 ml", or "2 × egg · 120 g". */
@Composable
internal fun portionText(portion: Portion, isLiquid: Boolean): String {
    val unit = stringResource(if (isLiquid) R.string.food_unit_ml else R.string.food_unit_g)
    val weight = "${FoodFormat.amount(portion.grams)} $unit"
    val name = portion.unitName
    val count = portion.unitCount
    return if (name != null && count != null) stringResource(R.string.food_portion_unit, FoodFormat.amount(count), name, weight) else weight
}

/** "312 kcal · 24 g protein". */
@Composable
internal fun macroLine(m: Macros): String = stringResource(R.string.food_macro_line, FoodFormat.kcal(m.kcal), FoodFormat.grams(m.proteinG))

/** "Per 100 g: 165 kcal · 31 g protein · 0 g carbs · 3.6 g fat". */
@Composable
internal fun per100Line(m: Macros, isLiquid: Boolean): String = stringResource(
    if (isLiquid) R.string.food_per_100ml else R.string.food_per_100g,
    FoodFormat.kcal(m.kcal),
    FoodFormat.gramsFine(m.proteinG),
    FoodFormat.gramsFine(m.carbsG),
    FoodFormat.gramsFine(m.fatG),
)
