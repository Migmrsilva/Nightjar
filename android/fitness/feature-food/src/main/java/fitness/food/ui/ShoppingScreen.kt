package fitness.food.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import fitness.food.R
import fitness.food.data.PlanRepository
import fitness.food.logic.ShopLine
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.FitnessSpacing
import fitness.ui.Secondary
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * The shopping list (spec, Phase 9; D-059): every ingredient still planned for the days picked, one line per
 * food, ticked off as it goes in the basket. The ticks are kept. The list leaves the phone only when the user
 * taps Copy or Share, and then as plain text.
 */
@Composable
internal fun ShoppingScreen(bottomInset: Dp, onBack: () -> Unit) {
    val food = LocalFood.current
    val plan = food.repository.plan
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val today = food.repository.today()
    var range by remember { mutableStateOf<ClosedRange<LocalDate>?>(null) }
    LaunchedEffect(Unit) { food.writeThen({ plan.shoppingRange() }) { range = it } }
    val r = range
    if (r == null) {
        FitnessScreen(title = stringResource(R.string.food_shop_title), bottomInset = bottomInset, onBack = onBack) {}
        return
    }
    val lines by remember(r) { plan.shoppingList(r.start, r.endInclusive) }.collectAsState(initial = null)
    val batches by plan.batches.collectAsState(initial = emptyList())
    val cooked = batches.filter { it.day >= r.start && it.day <= r.endInclusive }
    var menu by remember { mutableStateOf(false) }

    fun pick(new: ClosedRange<LocalDate>) {
        range = new
        food.write { plan.setShoppingRange(new) }
    }

    fun text(): String = shoppingText(context, r, lines.orEmpty())

    FitnessScreen(
        title = stringResource(R.string.food_shop_title),
        bottomInset = bottomInset,
        onBack = onBack,
        actions = {
            IconButton(onClick = {
                clipboard.setText(AnnotatedString(text()))
                Toast.makeText(context, context.getString(R.string.food_shop_copied), Toast.LENGTH_SHORT).show()
            }, enabled = !lines.isNullOrEmpty()) {
                Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.food_shop_copy))
            }
            IconButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text())
                context.startActivity(Intent.createChooser(send, context.getString(R.string.food_shop_title)))
            }, enabled = !lines.isNullOrEmpty()) {
                Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.food_shop_share))
            }
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.food_more)) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.food_shop_clear_ticks)) },
                    enabled = lines.orEmpty().any { it.tickedGrams != null },
                    onClick = {
                        menu = false
                        food.write { plan.clearTicks() }
                    },
                )
            }
        },
    ) {
        item(key = "range") {
            FitnessCard {
                DayRow(stringResource(R.string.food_shop_from), r.start, today) { day -> pick(day..maxOf(day, r.endInclusive)) }
                DayRow(stringResource(R.string.food_shop_to), r.endInclusive, today) { day -> pick(minOf(r.start, day)..day) }
                val nextWeek = today..today.plusDays(PlanRepository.DEFAULT_SHOP_DAYS - 1)
                if (r != nextWeek) {
                    TextButton(onClick = { pick(nextWeek) }) { Text(stringResource(R.string.food_shop_next_7)) }
                }
                Secondary(stringResource(R.string.food_shop_how))
            }
        }
        if (cooked.isNotEmpty()) {
            item(key = "batches") {
                Secondary(
                    stringResource(
                        R.string.food_shop_batches,
                        cooked.joinToString { context.getString(R.string.food_shop_batch, it.name, it.portions) },
                    ),
                )
            }
        }
        val list = lines
        if (list != null && list.isEmpty()) {
            item(key = "empty") { Secondary(stringResource(R.string.food_shop_empty)) }
        }
        if (!list.isNullOrEmpty()) {
            item(key = "lines") {
                FitnessCard {
                    list.forEach { line ->
                        ShopRow(line, onToggle = { ticked ->
                            food.write { if (ticked) plan.tick(line.foodId, line.grams) else plan.untick(line.foodId) }
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun DayRow(label: String, day: LocalDate, today: LocalDate, onChange: (LocalDate) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        IconButton(onClick = { onChange(day.minusDays(1)) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.food_day_previous))
        }
        Text(dayLabel(day, today), style = MaterialTheme.typography.titleSmall)
        IconButton(onClick = { onChange(day.plusDays(1)) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.food_day_next))
        }
    }
}

@Composable
private fun ShopRow(line: ShopLine, onToggle: (Boolean) -> Unit) {
    val ticked = line.ticked
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = FitnessSpacing.touchTarget)
            .toggleable(value = ticked, role = Role.Checkbox, onValueChange = onToggle),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = ticked, onCheckedChange = null)
        Spacer(Modifier.width(FitnessSpacing.space8))
        Column(Modifier.weight(1f)) {
            Text(
                line.name,
                style = MaterialTheme.typography.bodyLarge,
                textDecoration = if (ticked) TextDecoration.LineThrough else null,
                color = if (ticked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            Secondary(lineAmount(LocalContext.current, line, line.grams))
            line.stillToBuy?.let { more ->
                Text(
                    stringResource(R.string.food_shop_more, amountText(LocalContext.current, line, more)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/** "5 × egg · 300 g", or "750 g" for a food without a unit. Grams are whole: nobody buys 333.33 g. */
private fun lineAmount(context: Context, line: ShopLine, grams: Double): String {
    val weight = amountText(context, line, grams)
    val unit = line.unitName
    val unitGrams = line.unitGrams
    if (unit == null || unitGrams == null || unitGrams <= 0) return weight
    val count = (grams / unitGrams * 10).roundToInt() / 10.0
    return context.getString(R.string.food_portion_unit, FoodFormat.amount(count), unit, weight)
}

private fun amountText(context: Context, line: ShopLine, grams: Double): String =
    "${grams.roundToInt()} ${context.getString(if (line.isLiquid) R.string.food_unit_ml else R.string.food_unit_g)}"

/** The plain text Copy and Share send: what is still to buy, one line each. */
private fun shoppingText(context: Context, range: ClosedRange<LocalDate>, lines: List<ShopLine>): String {
    val title = context.getString(R.string.food_shop_text_title, FoodFormat.day(range.start), FoodFormat.day(range.endInclusive))
    val open = lines.filter { !it.ticked }
    if (open.isEmpty()) return title + "\n" + context.getString(R.string.food_shop_text_done)
    return title + "\n" + open.joinToString("\n") { line ->
        context.getString(R.string.food_shop_text_line, line.name, lineAmount(context, line, line.stillToBuy ?: line.grams))
    }
}
