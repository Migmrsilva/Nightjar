package fitness.food.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fitness.food.R
import fitness.food.logic.FitSuggestion
import fitness.food.logic.FoodTargets
import fitness.food.logic.MealPlan
import fitness.food.logic.MealSlot
import fitness.food.logic.PlanState
import fitness.food.model.Batch
import fitness.food.model.PlanDay
import fitness.food.model.PlanItem
import fitness.ui.ChoiceDialog
import fitness.ui.ConfirmDialog
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.FitnessSpacing
import fitness.ui.NoticeCard
import fitness.ui.Secondary
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * The meal plan (spec, Phase 9; D-059): a Monday to Sunday week, a strip of its days, and the day picked with
 * its two target bars (protein first), "what fits" and the four slots. The current week and the next four can
 * be planned; earlier ones are read-only. Copying a day or a week and repeating last week are in the menus;
 * the shopping list is at the top.
 */
@Composable
internal fun PlanScreen(
    bottomInset: Dp,
    onBack: () -> Unit,
    onAdd: (LocalDate, MealSlot) -> Unit,
    onOpenItem: (Long) -> Unit,
    onShopping: () -> Unit,
    onCook: () -> Unit,
    onSetTargets: () -> Unit,
) {
    val food = LocalFood.current
    val repo = food.repository
    val plan = repo.plan
    val state = LocalMealsState.current
    val context = LocalContext.current
    val today = repo.today()
    val start = state.planWeek
    val selected = state.planDay.takeIf { it >= start && it <= start.plusDays(6) } ?: start
    val settings by repo.settings.collectAsState(initial = null)
    val week by remember(start) { plan.week(start) }.collectAsState(initial = MealPlan.week(start).map { PlanDay(it, emptyList()) })
    val nextWeek by remember(start) { plan.week(start.plusWeeks(1)) }.collectAsState(initial = emptyList())
    val fits by remember(selected) { plan.whatFits(selected) }.collectAsState(initial = emptyList())
    val batches by plan.batches.collectAsState(initial = emptyList())
    val planDay = week.firstOrNull { it.day == selected } ?: PlanDay(selected, emptyList())
    val editable = MealPlan.canPlan(selected, today)
    val weekCopiesForward = start.plusWeeks(1) <= MealPlan.lastWeekStart(today)
    val weekTakesCopies = start.plusDays(6) >= today && start <= MealPlan.lastWeekStart(today)

    var menu by remember { mutableStateOf(false) }
    var copyingDay by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var weekCopy by remember { mutableStateOf<WeekCopy?>(null) }
    var fitPick by remember { mutableStateOf<FitSuggestion?>(null) }
    var batchPick by remember { mutableStateOf<Batch?>(null) }
    var batchRemove by remember { mutableStateOf<Batch?>(null) }

    fun copied(count: Int) {
        val text = if (count > 0) {
            context.resources.getQuantityString(R.plurals.food_plan_copied, count, count)
        } else {
            context.getString(R.string.food_plan_copy_nothing)
        }
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }

    /** Copies at once onto an empty week; asks first when the target already has something planned. */
    fun copyWeek(copy: WeekCopy, target: List<PlanDay>) {
        val planned = target.any { day -> day.day >= today && day.items.any { it.state == PlanState.PLANNED } }
        if (planned) {
            weekCopy = copy
        } else {
            food.writeThen({ plan.copyWeek(copy.from, copy.to, replace = false) }) { copied(it) }
        }
    }

    FitnessScreen(
        title = stringResource(R.string.food_plan_title),
        bottomInset = bottomInset,
        onBack = onBack,
        actions = {
            IconButton(onClick = onShopping) {
                Icon(Icons.Filled.ShoppingCart, contentDescription = stringResource(R.string.food_shop_title))
            }
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.food_more))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.food_plan_copy_week)) },
                    enabled = weekCopiesForward && week.any { it.items.isNotEmpty() },
                    onClick = {
                        menu = false
                        copyWeek(WeekCopy(start, start.plusWeeks(1), next = true), nextWeek)
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.food_plan_repeat_week)) },
                    enabled = weekTakesCopies,
                    onClick = {
                        menu = false
                        copyWeek(WeekCopy(start.minusWeeks(1), start, next = false), week)
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.food_plan_cook)) },
                    onClick = {
                        menu = false
                        onCook()
                    },
                )
            }
        },
    ) {
        item(key = "week") {
            WeekSwitcher(start, today, onChange = { newStart ->
                state.planWeek = newStart
                state.planDay = newStart.plusDays(ChronoUnit.DAYS.between(start, selected))
            })
        }
        if (start < MealPlan.weekStart(today)) {
            item(key = "read-only") { Secondary(stringResource(R.string.food_plan_read_only)) }
        }
        item(key = "strip") {
            WeekStrip(week, selected, today, settings?.targets, onSelect = { state.planDay = it })
        }
        item(key = "day") {
            DayHeader(
                day = selected,
                today = today,
                canCopy = planDay.items.isNotEmpty() && selected.plusDays(1) <= MealPlan.lastPlannable(today),
                canClear = editable && planDay.items.any { it.state == PlanState.PLANNED },
                onCopy = { copyingDay = true },
                onClear = { clearing = true },
            )
        }
        item(key = "targets") {
            val targets = settings?.targets
            if (settings != null && targets == null) {
                NoticeCard(
                    title = stringResource(R.string.food_targets_missing_title),
                    text = stringResource(R.string.food_targets_missing_text),
                    action = { Button(onClick = onSetTargets) { Text(stringResource(R.string.food_targets_set)) } },
                )
            } else if (targets != null) {
                TargetBars(targets, planDay.total, onClick = null)
            }
        }
        if (editable && fits.isNotEmpty()) {
            item(key = "fits") { WhatFitsCard(fits, onPick = { fitPick = it }) }
        }
        items(MealSlot.entries, key = { "slot-${it.key}" }) { slot ->
            PlanSlotCard(
                slot = slot,
                day = planDay,
                editable = editable,
                onAdd = { onAdd(selected, slot) },
                onOpen = onOpenItem,
            )
        }
        val frozen = batches.filter { it.portionsLeft > 0 }
        if (frozen.isNotEmpty()) {
            item(key = "batches") {
                BatchesCard(frozen, today, editable, onPlan = { batchPick = it }, onRemove = { batchRemove = it })
            }
        }
    }

    if (copyingDay) {
        CopyDayDialog(
            from = selected,
            today = today,
            onCopy = { days ->
                copyingDay = false
                food.writeThen({ plan.copyDay(selected, days) }) { copied(it) }
            },
            onDismiss = { copyingDay = false },
        )
    }
    if (clearing) {
        ConfirmDialog(
            text = stringResource(R.string.food_plan_clear_day_text, dayLabel(selected, today)),
            confirmLabel = stringResource(R.string.food_plan_clear),
            onConfirm = {
                clearing = false
                food.write { plan.clearDay(selected) }
            },
            onDismiss = { clearing = false },
        )
    }
    weekCopy?.let { copy ->
        AlertDialog(
            onDismissRequest = { weekCopy = null },
            title = { Text(stringResource(if (copy.next) R.string.food_plan_replace_next else R.string.food_plan_replace_this)) },
            text = { Text(stringResource(R.string.food_plan_replace_text)) },
            confirmButton = {
                TextButton(onClick = {
                    weekCopy = null
                    food.writeThen({ plan.copyWeek(copy.from, copy.to, replace = true) }) { copied(it) }
                }) { Text(stringResource(R.string.food_plan_replace)) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { weekCopy = null }) { Text(stringResource(R.string.food_cancel)) }
                    TextButton(onClick = {
                        weekCopy = null
                        food.writeThen({ plan.copyWeek(copy.from, copy.to, replace = false) }) { copied(it) }
                    }) { Text(stringResource(R.string.food_plan_add_to_it)) }
                }
            },
        )
    }
    fitPick?.let { pick ->
        SlotDialog(onPick = { slot ->
            fitPick = null
            food.write { plan.addSuggestion(pick.candidate.key, selected, slot) }
        }, onDismiss = { fitPick = null })
    }
    batchPick?.let { batch ->
        SlotDialog(onPick = { slot ->
            batchPick = null
            food.write { plan.planPortion(batch.id, selected, slot) }
        }, onDismiss = { batchPick = null })
    }
    batchRemove?.let { batch ->
        ConfirmDialog(
            text = stringResource(R.string.food_plan_batch_remove_text, batch.name),
            confirmLabel = stringResource(R.string.food_remove),
            onConfirm = {
                batchRemove = null
                food.write { plan.removeBatch(batch.id) }
            },
            onDismiss = { batchRemove = null },
        )
    }
}

/** A week copy waiting on "replace or add": [next] when it goes to next week, else last week onto this one. */
private data class WeekCopy(val from: LocalDate, val to: LocalDate, val next: Boolean)

@Composable
private fun WeekSwitcher(start: LocalDate, today: LocalDate, onChange: (LocalDate) -> Unit) {
    val thisWeek = MealPlan.weekStart(today)
    val label = when (start) {
        thisWeek -> stringResource(R.string.food_plan_this_week)
        thisWeek.plusWeeks(1) -> stringResource(R.string.food_plan_next_week)
        else -> stringResource(R.string.food_plan_week_range, FoodFormat.day(start), FoodFormat.day(start.plusDays(6)))
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onChange(start.minusWeeks(1)) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.food_plan_week_back))
        }
        Column(Modifier.weight(1f).clickable(enabled = start != thisWeek) { onChange(thisWeek) }, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            if (start == thisWeek || start == thisWeek.plusWeeks(1)) {
                Secondary(stringResource(R.string.food_plan_week_range, FoodFormat.day(start), FoodFormat.day(start.plusDays(6))))
            }
        }
        IconButton(onClick = { onChange(start.plusWeeks(1)) }, enabled = start < MealPlan.lastWeekStart(today)) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.food_plan_week_forward))
        }
    }
}

/** The seven days, each with how much of the protein target its plan covers. */
@Composable
private fun WeekStrip(week: List<PlanDay>, selected: LocalDate, today: LocalDate, targets: FoodTargets?, onSelect: (LocalDate) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space4)) {
        week.forEach { day ->
            val isSelected = day.day == selected
            Surface(
                onClick = { onSelect(day.day) },
                shape = RoundedCornerShape(FitnessSpacing.cornerSm),
                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            ) {
                Column(
                    Modifier.padding(vertical = FitnessSpacing.space8, horizontal = FitnessSpacing.space4),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space4),
                ) {
                    Text(day.day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    Text(
                        day.day.dayOfMonth.toString(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (day.day == today) FontWeight.Bold else null,
                    )
                    if (targets != null && targets.proteinG > 0) {
                        LinearProgressIndicator(
                            progress = { (day.total.proteinG / targets.proteinG).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(FitnessSpacing.space4),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DayHeader(
    day: LocalDate,
    today: LocalDate,
    canCopy: Boolean,
    canClear: Boolean,
    onCopy: () -> Unit,
    onClear: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(top = FitnessSpacing.space8), verticalAlignment = Alignment.CenterVertically) {
        Text(
            planDayTitle(day, today),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { menu = true }, enabled = canCopy || canClear) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.food_more))
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.food_plan_copy_day)) },
                enabled = canCopy,
                onClick = {
                    menu = false
                    onCopy()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.food_plan_clear_day)) },
                enabled = canClear,
                onClick = {
                    menu = false
                    onClear()
                },
            )
        }
    }
}

@Composable
private fun PlanSlotCard(slot: MealSlot, day: PlanDay, editable: Boolean, onAdd: () -> Unit, onOpen: (Long) -> Unit) {
    val items = day.slot(slot)
    FitnessCard {
        Text(stringResource(slot.labelRes()), style = MaterialTheme.typography.titleMedium)
        if (items.any { it.state != PlanState.SKIPPED }) Secondary(macroLine(day.slotTotal(slot)))
        items.forEach { item ->
            PlanRow(item, onClick = if (editable && item.state == PlanState.PLANNED) ({ onOpen(item.id) }) else null)
        }
        if (editable) {
            TextButton(onClick = onAdd) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(FitnessSpacing.space8))
                Text(stringResource(R.string.food_plan_add))
            }
        }
    }
}

/** A planned item; eaten ones carry a tick, skipped ones are struck through. Only planned ones open. */
@Composable
private fun PlanRow(item: PlanItem, onClick: (() -> Unit)?) {
    val skipped = item.state == PlanState.SKIPPED
    val eaten = item.state == PlanState.EATEN
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .alpha(if (skipped) 0.5f else 1f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (eaten) {
            Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.food_plan_eaten), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(FitnessSpacing.space8))
        }
        Column(Modifier.weight(1f)) {
            Text(
                item.name,
                style = MaterialTheme.typography.bodyLarge,
                textDecoration = if (skipped) TextDecoration.LineThrough else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val amount = portionText(item.portion, item.isLiquid)
            Secondary(
                when {
                    skipped -> stringResource(R.string.food_plan_skipped_line, amount)
                    item.batchId != null -> stringResource(R.string.food_plan_batch_line_item, amount)
                    else -> amount
                },
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(FitnessSpacing.space8))
        Column(horizontalAlignment = Alignment.End) {
            Text(stringResource(R.string.food_kcal_value, FoodFormat.kcal(item.macros.kcal)), style = MaterialTheme.typography.bodyMedium)
            Secondary(stringResource(R.string.food_protein_value, FoodFormat.grams(item.macros.proteinG)))
        }
    }
}

/** Batches with portions still frozen, each a tap from being planned for the day shown. */
@Composable
private fun BatchesCard(batches: List<Batch>, today: LocalDate, editable: Boolean, onPlan: (Batch) -> Unit, onRemove: (Batch) -> Unit) {
    FitnessCard {
        Text(stringResource(R.string.food_plan_batches), style = MaterialTheme.typography.titleSmall)
        Secondary(stringResource(R.string.food_plan_batches_text))
        batches.forEach { batch ->
            var menu by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(batch.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Secondary(
                        stringResource(
                            R.string.food_plan_batch_left,
                            FoodFormat.amount(batch.portionsLeft),
                            batch.portions,
                            dayLabel(batch.day, today),
                        ),
                    )
                }
                if (editable) TextButton(onClick = { onPlan(batch) }) { Text(stringResource(R.string.food_plan_batch_plan)) }
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.food_more)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.food_plan_batch_remove)) }, onClick = {
                        menu = false
                        onRemove(batch)
                    })
                }
            }
        }
    }
}

/** Which days to copy [from] to: the next two weeks from today or the day after it, as far as can be planned. */
@Composable
private fun CopyDayDialog(from: LocalDate, today: LocalDate, onCopy: (List<LocalDate>) -> Unit, onDismiss: () -> Unit) {
    val first = maxOf(today, from.plusDays(1))
    val days = (0L until COPY_DAYS).map { first.plusDays(it) }.filter { it != from && MealPlan.canCopyTo(it, today) }
    val picked = remember { mutableStateListOf<LocalDate>() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.food_plan_copy_day_title, dayLabel(from, today))) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                days.forEach { day ->
                    val checked = day in picked
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { if (it) picked += day else picked -= day }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = checked, onCheckedChange = null)
                        Spacer(Modifier.width(FitnessSpacing.space12))
                        Text(planDayTitle(day, today), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onCopy(picked.sorted()) }, enabled = picked.isNotEmpty()) { Text(stringResource(R.string.food_plan_copy)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.food_cancel)) } },
    )
}

/** Which meal slot something goes in. */
@Composable
internal fun SlotDialog(onPick: (MealSlot) -> Unit, onDismiss: () -> Unit) {
    ChoiceDialog(
        title = stringResource(R.string.food_plan_slot_title),
        options = MealSlot.entries,
        selected = null,
        label = { stringResource(it.labelRes()) },
        onPick = { slot -> slot?.let(onPick) },
        onDismiss = onDismiss,
    )
}

private const val COPY_DAYS = 14L
