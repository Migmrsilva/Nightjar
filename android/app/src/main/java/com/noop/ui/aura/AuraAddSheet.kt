package com.noop.ui.aura

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noop.analytics.WorkoutSport
import com.noop.fork.DayLog
import com.noop.fork.Draft
import com.noop.fork.LogKind
import com.noop.fork.LogParser
import com.noop.fork.ParsedEntry
import com.noop.ui.AppViewModel
import com.noop.ui.ClockPrefs
import com.noop.ui.NoopType
import com.noop.ui.Palette
import com.noop.ui.sportIcon
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToInt
import fitness.ui.R as FitR

/** A place the Add sheet can send the user, as the old quick actions did. */
internal data class AddShortcut(val icon: ImageVector, val label: String, val onClick: () -> Unit)

/**
 * FORK: the "+" sheet (docs/FORK_CHANGES.md, FC-013). Tap a tile, or type it the way it is said. Every line shows
 * how it was read before anything is saved, and the shortcuts keep every upstream quick action.
 */
@Composable
internal fun AuraAddSheet(
    viewModel: AppViewModel,
    shortcuts: List<AddShortcut>,
    onClose: () -> Unit,
    onOpenTimeline: () -> Unit,
    onOpenMeals: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val logger = remember(viewModel) { DayLogger(context, viewModel) }
    val stack = remember(DayLog.revision) { DayLog.of(context).stack() }
    var text by rememberSaveable { mutableStateOf("") }
    val entries = remember(text, stack) {
        LogParser.parse(text, known = stack.map { it.name }, catalogue = WorkoutSport.all.map { it.name })
    }
    val lengths = remember(text) { mutableStateMapOf<Int, Int>() }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val facts = rememberDayFacts(viewModel, today)
    val logged = facts?.items.orEmpty().count { it is DayItem.Log || it is DayItem.Meal || it is DayItem.Session }
    val refused = stringResource(FitR.string.aura_session_refused)

    fun momentOf(entry: ParsedEntry): Long {
        val now = System.currentTimeMillis() / 1000L
        val at = entry.time?.resolve(LocalTime.now(zone)) ?: return now
        return today.atTime(at).atZone(zone).toEpochSecond().coerceAtMost(now)
    }

    fun save() {
        val meals = entries.any { it.draft is Draft.Meal }
        scope.launch {
            entries.forEachIndexed { i, entry ->
                val ts = momentOf(entry)
                when (val d = entry.draft) {
                    is Draft.Drink -> logger.drink(d.kind, d.each, ts, d.count)
                    is Draft.Take -> logger.take(d.name, d.dose ?: stack.firstOrNull { it.name == d.name }?.dose, ts)
                    is Draft.Note -> logger.note(d.text, ts)
                    is Draft.Session -> {
                        val minutes = lengths[i] ?: d.minutes ?: DEFAULT_SESSION_MIN
                        // A said time is when it started; without one it has just ended.
                        val end = if (entry.time != null) ts + minutes * 60L else ts
                        if (!logger.session(d.sport, minutes, end)) Toast.makeText(context, refused, Toast.LENGTH_LONG).show()
                    }
                    is Draft.Meal -> Unit
                }
            }
            text = ""
            if (meals) onOpenMeals()
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(stringResource(FitR.string.aura_add), style = AuraType.title(20f), color = Palette.textPrimary)
            AuraRoundButton(Icons.Filled.Close, stringResource(FitR.string.aura_close), Modifier.align(Alignment.CenterStart), size = 40.dp, onClick = onClose)
        }
        Row(
            Modifier.fillMaxWidth().clip(CircleShape).background(Palette.surfaceInset.copy(alpha = 0.6f)).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AuraIconTile(Icons.Filled.WbSunny, if (logged == 0) AuraColors.tileNeutral else AuraColors.tileBolt)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (logged == 0) stringResource(FitR.string.aura_nothing_logged) else pluralStringResource(FitR.plurals.aura_logged_today, logged, logged),
                    style = NoopType.headline, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    facts?.takeIf { it.waterMl > 0 }?.let { stringResource(FitR.string.aura_water_so_far, it.waterMl, it.waterGoalMl) } ?: stringResource(FitR.string.aura_tap_or_type),
                    style = NoopType.subhead, color = Palette.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            AuraChip(stringResource(FitR.string.aura_timeline), selected = false, onClick = onOpenTimeline)
        }
        val now = { System.currentTimeMillis() / 1000L }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            QuickTile(LogKind.WATER.icon, LogKind.WATER.tile, stringResource(FitR.string.aura_plus_ml, logger.usual(LogKind.WATER)!!.roundToInt()),
                progress = facts?.let { if (it.waterGoalMl > 0) (it.waterMl / it.waterGoalMl.toFloat()).coerceIn(0f, 1f) else 0f }) {
                scope.launch { logger.drink(LogKind.WATER, null, now()) }
            }
            QuickTile(LogKind.COFFEE.icon, LogKind.COFFEE.tile, kindName(LogKind.COFFEE)) { scope.launch { logger.drink(LogKind.COFFEE, null, now()) } }
            QuickTile(Icons.Filled.Restaurant, AuraColors.tileMeal, stringResource(FitR.string.aura_meal), onClick = onOpenMeals)
            QuickTile(LogKind.TEA.icon, LogKind.TEA.tile, kindName(LogKind.TEA)) { scope.launch { logger.drink(LogKind.TEA, null, now()) } }
            stack.forEach { item -> QuickTile(LogKind.SUPPLEMENT.icon, LogKind.SUPPLEMENT.tile, item.name) { scope.launch { logger.take(item.name, item.dose, now()) } } }
        }

        entries.forEachIndexed { i, entry ->
            DraftRow(entry, lengths[i], logger) { lengths[i] = it }
        }
        if (entries.isNotEmpty()) {
            AuraButton(stringResource(if (entries.all { it.draft is Draft.Meal }) FitR.string.aura_open_meals else FitR.string.aura_save_all), Modifier.fillMaxWidth(), icon = Icons.Filled.Add) { save() }
        }

        val hint = stringResource(FitR.string.aura_say_hint)
        BasicTextField(
            value = text,
            onValueChange = { text = it },
            textStyle = NoopType.body.copy(color = Palette.textPrimary),
            cursorBrush = SolidColor(Palette.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (entries.isNotEmpty()) save() }),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
            decorationBox = { field ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .clip(CircleShape)
                        .background(Palette.surfaceInset)
                        .border(1.dp, Palette.textPrimary.copy(alpha = 0.06f), CircleShape)
                        .padding(start = 18.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = Palette.accent, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.weight(1f)) {
                        if (text.isEmpty()) Text(hint, style = NoopType.body, color = Palette.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        field()
                    }
                    if (text.isNotEmpty()) AuraRoundButton(Icons.Filled.Close, stringResource(FitR.string.aura_clear), size = 34.dp) { text = "" }
                }
            },
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            shortcuts.forEach { s -> AuraChip(s.label, selected = false, icon = s.icon, onClick = s.onClick) }
        }
    }
}

private const val DEFAULT_SESSION_MIN = 30

/** One understood line. A session's length can be corrected here before it is saved. */
@Composable
private fun DraftRow(entry: ParsedEntry, picked: Int?, logger: DayLogger, onLength: (Int) -> Unit) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val time = entry.time?.resolve(LocalTime.now(zone))?.let {
        clockText(LocalDate.now(zone).atTime(it).atZone(zone).toEpochSecond(), ClockPrefs.uses24Hour(context))
    }
    val at = time?.let { " · " + stringResource(FitR.string.aura_at_time, it) }.orEmpty()
    when (val d = entry.draft) {
        is Draft.Drink -> {
            val each = amountText(d.kind, d.each ?: logger.usual(d.kind))
            val sub = listOfNotNull(if (d.count > 1) "×${d.count}" else null, each ?: if (d.count == 1) stringResource(FitR.string.aura_no_amount) else null).joinToString(" · ")
            AuraPill(d.kind.icon, d.kind.tile, kindName(d.kind), sub + at, Modifier.fillMaxWidth())
        }
        is Draft.Take -> AuraPill(LogKind.SUPPLEMENT.icon, LogKind.SUPPLEMENT.tile, d.name, (d.dose ?: kindName(LogKind.SUPPLEMENT)) + at, Modifier.fillMaxWidth())
        is Draft.Note -> AuraPill(LogKind.NOTE.icon, LogKind.NOTE.tile, d.text, kindName(LogKind.NOTE) + at, Modifier.fillMaxWidth())
        is Draft.Meal -> AuraPill(Icons.Filled.Restaurant, AuraColors.tileMeal, d.text, stringResource(FitR.string.aura_meal_goes), Modifier.fillMaxWidth())
        is Draft.Session -> {
            val minutes = picked ?: d.minutes ?: DEFAULT_SESSION_MIN
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AuraPill(
                    sportIcon(d.sport), TrainingLog.kind(d.sport).tile(), d.sport,
                    stringResource(if (d.minutes == null && picked == null) FitR.string.aura_min_guess else FitR.string.aura_min, minutes) + at,
                    Modifier.weight(1f),
                )
                AuraRoundButton(Icons.Filled.Remove, stringResource(FitR.string.aura_shorter), size = 42.dp) { onLength((minutes - 5).coerceAtLeast(5)) }
                AuraRoundButton(Icons.Filled.Add, stringResource(FitR.string.aura_longer), size = 42.dp) { onLength((minutes + 5).coerceAtMost(600)) }
            }
        }
    }
}
