package fitness.food.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fitness.daylog.FluidDay
import fitness.daylog.FluidLog
import fitness.food.R
import fitness.food.data.FoodSource
import fitness.food.logic.FitSuggestion
import fitness.food.logic.FoodTargets
import fitness.food.logic.Macros
import fitness.food.logic.MealSlot
import fitness.food.logic.PlanState
import fitness.food.model.FoodDayLog
import fitness.food.model.LogEntry
import fitness.food.model.PlanDay
import fitness.food.model.PlanItem
import fitness.ui.ConfirmDialog
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.FitnessSpacing
import fitness.ui.NoticeCard
import fitness.ui.Secondary
import fitness.ui.SectionTitle
import fitness.ui.TextInputDialog
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * The Meals tab's home: the day's protein and calories left as two bars (protein first, spec), "what fits",
 * and the four meal slots with what was eaten, and under it what is still planned (D-059). Today also shows the
 * fluids drunk against the strap app's goal, from [fluids] (D-060).
 */
@Composable
internal fun MealsHomeScreen(
    bottomInset: Dp,
    onAdd: (LocalDate, MealSlot) -> Unit,
    onOpenEntry: (Long) -> Unit,
    onSetTargets: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlan: () -> Unit,
    onChangePlanned: (Long) -> Unit,
    fluids: FluidLog?,
    onOpenFluids: (() -> Unit)?,
) {
    val food = LocalFood.current
    val repo = food.repository
    val state = LocalMealsState.current
    val context = LocalContext.current
    val today = repo.today()
    val day = state.day
    val settings by repo.settings.collectAsState(initial = null)
    val dayLog by remember(day) { repo.day(day) }.collectAsState(initial = FoodDayLog(day, emptyList()))
    val fits by remember(day) { repo.whatFits(day) }.collectAsState(initial = emptyList())
    val complete by remember(day) { repo.dayComplete(day) }.collectAsState(initial = false)
    val planDay by remember(day) { repo.plan.day(day) }.collectAsState(initial = PlanDay(day, emptyList()))
    // The plan shows from today back; a day still to come is planned in the week view.
    val showPlan = day <= today
    val nevoFoods by remember { repo.foodCount(FoodSource.NEVO) }.collectAsState(initial = 0)
    val usdaFoods by remember { repo.foodCount(FoodSource.USDA) }.collectAsState(initial = 0)
    var suggestion by remember { mutableStateOf<FitSuggestion?>(null) }
    var saveSlot by rememberSaveable { mutableStateOf<MealSlot?>(null) }
    val fluidFlow: Flow<FluidDay?> = remember(fluids, today) { fluids?.today ?: flowOf(null) }
    val fluidDay by fluidFlow.collectAsState(initial = null)

    FitnessScreen(
        title = stringResource(R.string.food_title),
        bottomInset = bottomInset,
        onBack = null,
        actions = {
            IconButton(onClick = onOpenPlan) {
                Icon(Icons.Filled.CalendarMonth, contentDescription = stringResource(R.string.food_plan_title))
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.food_settings_title))
            }
        },
    ) {
        item(key = "day") {
            DaySwitcher(day, today, onChange = { state.day = it })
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
                TargetBars(targets, dayLog.total, onClick = onSetTargets)
            }
        }
        val shownFluids = fluidDay
        if (fluids != null && shownFluids != null && day == today) {
            item(key = "fluids") {
                val undoMl = state.lastFluid?.takeIf { it.first == today }?.second
                FluidsCard(
                    fluids = shownFluids,
                    undoMl = undoMl,
                    onAdd = { ml ->
                        state.lastFluid = today to ml
                        food.write { fluids.add(ml) }
                    },
                    onUndo = {
                        state.lastFluid = null
                        if (undoMl != null) food.write { fluids.remove(undoMl) }
                    },
                    onOpen = onOpenFluids,
                )
            }
        }
        if (fits.isNotEmpty() && day == today) {
            item(key = "fits") { WhatFitsCard(fits, onPick = { suggestion = it }) }
        }
        items(MealSlot.entries, key = { "slot-${it.key}" }) { slot ->
            SlotCard(
                slot = slot,
                entries = dayLog.slot(slot),
                total = dayLog.slotTotal(slot),
                planned = if (showPlan) planDay.slot(slot).filter { it.state != PlanState.EATEN } else emptyList(),
                onEat = { item -> food.write { plan.eat(item.id) } },
                onChangePlanned = { item -> onChangePlanned(item.id) },
                onSkip = { item, skipped -> food.write { plan.setSkipped(item.id, skipped) } },
                onAdd = { onAdd(day, slot) },
                onOpenEntry = onOpenEntry,
                onCopyYesterday = {
                    food.writeThen({ copySlot(day.minusDays(1), day, slot) }) { copied ->
                        val text = if (copied > 0) {
                            context.resources.getQuantityString(R.plurals.food_copied, copied, copied)
                        } else {
                            context.getString(R.string.food_copy_nothing)
                        }
                        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                    }
                },
                onSaveAsMeal = { saveSlot = slot },
            )
        }
        val planHandled = showPlan && planDay.allHandled
        if ((dayLog.entries.isNotEmpty() || planHandled) && day <= today) {
            item(key = "complete") {
                // Every planned item logged or skipped: the tick is offered, and the user still ticks it (spec).
                DayCompleteRow(complete, offer = planHandled && !complete, onChange = { checked -> food.write { setDayComplete(day, checked) } })
            }
        }
        item(key = "attribution") {
            Column(Modifier.padding(top = FitnessSpacing.space8), verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space4)) {
                if (usdaFoods > 0) Secondary(stringResource(R.string.food_attribution_usda))
                Secondary(stringResource(R.string.food_attribution_off))
                if (nevoFoods > 0) Secondary(stringResource(R.string.food_attribution_nevo))
            }
        }
    }

    suggestion?.let { pick ->
        val slot = if (day == today) MealSlot.forTime(LocalTime.now()) else MealSlot.SNACKS
        ConfirmDialog(
            text = stringResource(R.string.food_fits_confirm, pick.candidate.name, stringResource(slot.labelRes())),
            confirmLabel = stringResource(R.string.food_log),
            destructive = false,
            onConfirm = {
                food.write { logSuggestion(pick.candidate.key, day, slot) }
                suggestion = null
            },
            onDismiss = { suggestion = null },
        )
    }

    saveSlot?.let { slot ->
        TextInputDialog(
            title = stringResource(R.string.food_save_meal_title),
            initial = stringResource(slot.labelRes()),
            label = stringResource(R.string.food_meal_name),
            onConfirm = { name ->
                food.writeThen({ saveSlotAsMeal(name, day, slot) }) { id ->
                    val text = if (id != null) context.getString(R.string.food_meal_saved, name) else context.getString(R.string.food_meal_nothing)
                    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                }
                saveSlot = null
            },
            onDismiss = { saveSlot = null },
        )
    }
}

/**
 * The day's tick: everything eaten is logged, so the insights can count it (D-049). With [offer], every planned
 * item is logged or skipped, and the hint says so.
 */
@Composable
private fun DayCompleteRow(complete: Boolean, offer: Boolean, onChange: (Boolean) -> Unit) {
    FitnessCard {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = FitnessSpacing.touchTarget)
                .toggleable(value = complete, role = Role.Checkbox, onValueChange = onChange),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = complete, onCheckedChange = null)
            Spacer(Modifier.width(FitnessSpacing.space8))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.food_day_complete), style = MaterialTheme.typography.bodyLarge)
                Secondary(stringResource(if (offer) R.string.food_plan_all_handled else R.string.food_day_complete_hint))
            }
        }
    }
}

@Composable
private fun DaySwitcher(day: LocalDate, today: LocalDate, onChange: (LocalDate) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onChange(day.minusDays(1)) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.food_day_previous))
        }
        Text(
            dayLabel(day, today),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .weight(1f)
                .clickable(enabled = day != today) { onChange(today) },
        )
        IconButton(onClick = { onChange(day.plusDays(1)) }, enabled = day < today.plusDays(1)) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.food_day_next))
        }
    }
}

/** Protein left first, calories left second (spec, daily view). The meal plan shows a planned day's the same way. */
@Composable
internal fun TargetBars(targets: FoodTargets, eaten: Macros, onClick: (() -> Unit)?) {
    FitnessCard(onClick = onClick) {
        TargetBar(
            label = stringResource(R.string.food_protein),
            eaten = eaten.proteinG,
            target = targets.proteinG.toDouble(),
            unit = stringResource(R.string.food_unit_g),
            format = FoodFormat::grams,
        )
        Spacer(Modifier.height(FitnessSpacing.space4))
        TargetBar(
            label = stringResource(R.string.food_calories),
            eaten = eaten.kcal,
            target = targets.kcal.toDouble(),
            unit = stringResource(R.string.food_unit_kcal),
            format = FoodFormat::kcal,
        )
        Secondary(stringResource(R.string.food_carbs_fat_line, FoodFormat.grams(eaten.carbsG), FoodFormat.grams(eaten.fatG)))
    }
}

@Composable
private fun TargetBar(label: String, eaten: Double, target: Double, unit: String, format: (Double) -> String) {
    val left = target - eaten
    Column(verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space4)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(
                if (left >= 0) {
                    stringResource(R.string.food_left, format(left), unit)
                } else {
                    stringResource(R.string.food_over, format(-left), unit)
                },
                style = MaterialTheme.typography.titleMedium,
                color = if (left >= 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            )
        }
        LinearProgressIndicator(
            progress = { if (target > 0) (eaten / target).toFloat().coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth(),
        )
        Secondary(stringResource(R.string.food_of_target, format(eaten), format(target), unit))
    }
}

/** The amounts the fluids card adds with one tap: a glass and a bottle, in millilitres (D-060). */
private val FLUID_AMOUNTS_ML = listOf(250, 500)

/**
 * Today's fluids against the strap app's goal, as a reminder to drink (D-060): what is still to drink, a bar,
 * and a glass and a bottle to add. [undoMl] is the last drink added here today, which Undo takes off. A tap on
 * the card opens the strap app's Hydration screen ([onOpen]), with the week and other amounts.
 */
@Composable
internal fun FluidsCard(
    fluids: FluidDay,
    undoMl: Int?,
    onAdd: (Int) -> Unit,
    onUndo: () -> Unit,
    onOpen: (() -> Unit)?,
) {
    FitnessCard(onClick = onOpen) {
        Column(verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space4)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(stringResource(R.string.food_fluids_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(
                    if (fluids.reached) {
                        stringResource(R.string.food_fluids_reached)
                    } else {
                        stringResource(R.string.food_fluids_left, fluidAmount(fluids.leftMl))
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = if (fluids.reached) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
            LinearProgressIndicator(progress = { fluids.progress }, modifier = Modifier.fillMaxWidth())
            Secondary(stringResource(R.string.food_fluids_of, FoodFormat.litres(fluids.drunkMl), FoodFormat.litres(fluids.goalMl)))
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FLUID_AMOUNTS_ML.forEach { ml ->
                val label = stringResource(R.string.food_fluids_add, ml)
                OutlinedButton(onClick = { onAdd(ml) }, modifier = Modifier.semantics { contentDescription = label }) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(FitnessSpacing.space4))
                    Text(stringResource(R.string.food_fluids_ml, ml))
                }
            }
            Spacer(Modifier.weight(1f))
            if (undoMl != null) {
                TextButton(onClick = onUndo) { Text(stringResource(R.string.food_fluids_undo)) }
            }
        }
    }
}

/** Under a litre in millilitres (to the nearest 10), so the last glass does not read as "0.0 L". */
@Composable
private fun fluidAmount(ml: Int): String =
    if (ml >= 1000) {
        stringResource(R.string.food_fluids_litres, FoodFormat.litres(ml))
    } else {
        stringResource(R.string.food_fluids_ml, (ml + 5) / 10 * 10)
    }

@Composable
internal fun WhatFitsCard(fits: List<FitSuggestion>, onPick: (FitSuggestion) -> Unit) {
    FitnessCard {
        Text(stringResource(R.string.food_fits_title), style = MaterialTheme.typography.titleSmall)
        Secondary(stringResource(R.string.food_fits_text))
        fits.take(3).forEach { fit ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = FitnessSpacing.touchTarget)
                    .clickable { onPick(fit) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(fit.candidate.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Secondary(macroLine(fit.candidate.macros))
                }
                Spacer(Modifier.width(FitnessSpacing.space8))
                Text(
                    stringResource(R.string.food_fits_share, (fit.proteinFill * 100).toInt()),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun SlotCard(
    slot: MealSlot,
    entries: List<LogEntry>,
    total: Macros,
    planned: List<PlanItem>,
    onEat: (PlanItem) -> Unit,
    onChangePlanned: (PlanItem) -> Unit,
    onSkip: (PlanItem, Boolean) -> Unit,
    onAdd: () -> Unit,
    onOpenEntry: (Long) -> Unit,
    onCopyYesterday: () -> Unit,
    onSaveAsMeal: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    FitnessCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(slot.labelRes()), style = MaterialTheme.typography.titleMedium)
                if (entries.isNotEmpty()) Secondary(macroLine(total))
            }
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.food_more))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.food_copy_yesterday)) },
                    onClick = {
                        menu = false
                        onCopyYesterday()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.food_save_as_meal)) },
                    enabled = entries.any { it.foodId != null },
                    onClick = {
                        menu = false
                        onSaveAsMeal()
                    },
                )
            }
        }
        entries.forEach { entry -> EntryRow(entry, onClick = { onOpenEntry(entry.id) }) }
        planned.forEach { item ->
            PlannedRow(item, onEat = { onEat(item) }, onChange = { onChangePlanned(item) }, onSkip = { onSkip(item, it) })
        }
        TextButton(onClick = onAdd) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(Modifier.width(FitnessSpacing.space8))
            Text(stringResource(R.string.food_add))
        }
    }
}

@Composable
private fun EntryRow(entry: LogEntry, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (entry.isEstimate) stringResource(R.string.food_estimate_name, entry.name) else entry.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Secondary(portionText(entry.portion, entry.isLiquid), maxLines = 1)
        }
        Spacer(Modifier.width(FitnessSpacing.space8))
        Column(horizontalAlignment = Alignment.End) {
            Text(stringResource(R.string.food_kcal_value, FoodFormat.kcal(entry.macros.kcal)), style = MaterialTheme.typography.bodyMedium)
            Secondary(stringResource(R.string.food_protein_value, FoodFormat.grams(entry.macros.proteinG)))
        }
    }
}

/**
 * Something planned and not eaten yet, dimmed so it never reads as logged (spec): Eaten logs it as planned,
 * Change amount logs another amount, Skip leaves it out. A skipped item can be put back.
 */
@Composable
private fun PlannedRow(item: PlanItem, onEat: () -> Unit, onChange: () -> Unit, onSkip: (Boolean) -> Unit) {
    val skipped = item.state == PlanState.SKIPPED
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .alpha(if (skipped) SKIPPED_ALPHA else PLANNED_ALPHA),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (skipped) TextDecoration.LineThrough else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Secondary(
                    stringResource(
                        if (skipped) R.string.food_plan_skipped_line else R.string.food_plan_planned_line,
                        portionText(item.portion, item.isLiquid),
                    ),
                    maxLines = 1,
                )
            }
            Spacer(Modifier.width(FitnessSpacing.space8))
            Column(horizontalAlignment = Alignment.End) {
                Text(stringResource(R.string.food_kcal_value, FoodFormat.kcal(item.macros.kcal)), style = MaterialTheme.typography.bodyMedium)
                Secondary(stringResource(R.string.food_protein_value, FoodFormat.grams(item.macros.proteinG)))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space4)) {
            val compact = PaddingValues(horizontal = FitnessSpacing.space8)
            if (skipped) {
                TextButton(onClick = { onSkip(false) }, contentPadding = compact) { Text(stringResource(R.string.food_plan_unskip)) }
            } else {
                TextButton(onClick = onEat, contentPadding = compact) {
                    Icon(Icons.Filled.Check, contentDescription = null)
                    Spacer(Modifier.width(FitnessSpacing.space4))
                    Text(stringResource(R.string.food_plan_eaten))
                }
                TextButton(onClick = onChange, contentPadding = compact) { Text(stringResource(R.string.food_plan_change)) }
                TextButton(onClick = { onSkip(true) }, contentPadding = compact) { Text(stringResource(R.string.food_plan_skip)) }
            }
        }
    }
}

private const val PLANNED_ALPHA = 0.6f
private const val SKIPPED_ALPHA = 0.4f
