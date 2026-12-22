package com.noop.ui.aura

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noop.fork.DayLog
import com.noop.fork.LogEvent
import com.noop.fork.LogKind
import com.noop.fork.StackSlot
import com.noop.fork.Supplement
import com.noop.ui.AppViewModel
import com.noop.ui.ClockPrefs
import com.noop.ui.NoopType
import com.noop.ui.Palette
import kotlinx.coroutines.launch
import java.time.LocalDate
import fitness.ui.R as FitR

/**
 * FORK: the supplements taken every morning and evening, one tap each or all at once (docs/FORK_CHANGES.md,
 * FC-013). Taking one writes it on the Timeline; nothing here gives advice on what or how much to take.
 */
@Composable
internal fun AuraStacksScreen(viewModel: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val log = remember { DayLog.of(context) }
    val logger = remember(viewModel) { DayLogger(context, viewModel) }
    val stack = remember(DayLog.revision) { log.stack() }
    val taken = remember(DayLog.revision, LocalDate.now()) {
        log.day(LocalDate.now()).filter { it.kind == LogKind.SUPPLEMENT && it.ref != null }.associateBy { it.ref!! }
    }
    val now = { System.currentTimeMillis() / 1000L }

    AuraPage(stringResource(FitR.string.aura_stacks_title), onBack) {
        if (stack.isEmpty()) {
            Text(stringResource(FitR.string.aura_stacks_empty), style = NoopType.body, color = Palette.textSecondary)
        }
        StackSlot.entries.forEach { slot ->
            val mine = stack.filter { it.slot == slot }
            if (mine.isNotEmpty()) {
                SlotCard(
                    slot, mine, taken,
                    onToggle = { s -> scope.launch { taken[s.name]?.let { logger.remove(it) } ?: logger.take(s.name, s.dose, now()) } },
                    onAll = { scope.launch { mine.filter { it.name !in taken }.forEach { logger.take(it.name, it.dose, now()) } } },
                    onDelete = { s -> log.setStack(stack.filterNot { it.id == s.id }) },
                )
            }
        }
        AddSupplement(stack.map { it.name }) { log.setStack(stack + it) }
    }
}

@Composable
private fun SlotCard(
    slot: StackSlot,
    items: List<Supplement>,
    taken: Map<String, LogEvent>,
    onToggle: (Supplement) -> Unit,
    onAll: () -> Unit,
    onDelete: (Supplement) -> Unit,
) {
    val context = LocalContext.current
    val done = items.count { it.name in taken }
    AuraCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AuraIconTile(
                    if (slot == StackSlot.MORNING) Icons.Filled.WbSunny else Icons.Filled.NightsStay,
                    if (slot == StackSlot.MORNING) AuraColors.tileBolt else AuraColors.tileSleep, glow = true,
                )
                Spacer(Modifier.width(13.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(if (slot == StackSlot.MORNING) FitR.string.aura_morning else FitR.string.aura_evening), style = NoopType.title2, color = Palette.textPrimary)
                    Text(stringResource(FitR.string.aura_n_of_m_taken, done, items.size), style = NoopType.subhead, color = if (done == items.size) Palette.statusPositive else Palette.textTertiary)
                }
                if (done < items.size) AuraChip(stringResource(FitR.string.aura_take_all), selected = true, onClick = onAll)
            }
            items.forEach { s ->
                val event = taken[s.name]
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AuraRoundButton(
                        if (event != null) Icons.Filled.Check else Icons.Filled.Add,
                        stringResource(if (event != null) FitR.string.aura_untake else FitR.string.aura_take, s.name),
                        size = 42.dp,
                        tint = if (event != null) Palette.statusPositive else Palette.textSecondary,
                    ) { onToggle(s) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.name, style = NoopType.headline, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val at = event?.let { stringResource(FitR.string.aura_taken_at, clockText(it.ts, ClockPrefs.uses24Hour(context))) }
                        val line = listOfNotNull(s.dose, at).joinToString(" · ")
                        if (line.isNotEmpty()) Text(line, style = NoopType.subhead, color = Palette.textTertiary, maxLines = 1)
                    }
                    AuraRoundButton(Icons.Filled.Delete, stringResource(FitR.string.aura_remove_name, s.name), size = 36.dp, tint = Palette.textTertiary) { onDelete(s) }
                }
            }
        }
    }
}

@Composable
private fun AddSupplement(existing: List<String>, onAdd: (Supplement) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var dose by rememberSaveable { mutableStateOf("") }
    var slot by rememberSaveable { mutableStateOf(StackSlot.MORNING) }
    val twice = existing.any { it.equals(name.trim(), ignoreCase = true) }
    AuraCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AuraCardHeader(stringResource(FitR.string.aura_stack_add), icon = Icons.Filled.Medication)
            OutlinedTextField(
                name, { name = it.take(40) }, singleLine = true, isError = twice, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                label = { Text(stringResource(FitR.string.aura_stack_name)) },
                supportingText = if (twice) ({ Text(stringResource(FitR.string.aura_stack_twice)) }) else null,
            )
            OutlinedTextField(dose, { dose = it.take(20) }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), label = { Text(stringResource(FitR.string.aura_stack_dose)) })
            Row(verticalAlignment = Alignment.CenterVertically) {
                AuraSegmented(
                    listOf(StackSlot.MORNING to stringResource(FitR.string.aura_morning), StackSlot.EVENING to stringResource(FitR.string.aura_evening)), slot,
                ) { slot = it }
                Spacer(Modifier.weight(1f))
                AuraButton(stringResource(FitR.string.aura_add), enabled = name.isNotBlank() && !twice) {
                    onAdd(Supplement(DayLog.newId(), name.trim(), dose.trim().ifEmpty { null }, slot))
                    name = ""
                    dose = ""
                }
            }
        }
    }
}
