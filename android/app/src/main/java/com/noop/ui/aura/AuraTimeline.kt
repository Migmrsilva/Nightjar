package com.noop.ui.aura

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiFoodBeverage
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.analytics.HydrationGoal
import com.noop.analytics.HydrationStore
import com.noop.data.JournalEntry
import com.noop.data.WorkoutRow
import com.noop.fork.DayLog
import com.noop.fork.LogEvent
import com.noop.fork.LogKind
import com.noop.ui.AppViewModel
import com.noop.ui.ClockPrefs
import com.noop.ui.JOURNAL_DEVICE_ID
import com.noop.ui.JournalCatalogItem
import com.noop.ui.JournalGroup
import com.noop.ui.NoopType
import com.noop.ui.Palette
import com.noop.ui.ProfileStore
import com.noop.ui.WorkoutDetailSheet
import com.noop.ui.WorkoutEditing
import com.noop.ui.durationText
import com.noop.ui.loadCaffeineIntakes
import com.noop.ui.loadJournalCatalogItems
import com.noop.ui.resolveJournalItems
import com.noop.ui.sportIcon
import fitness.food.logic.MealSlot
import fitness.food.ui.FoodGraph
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import fitness.ui.R as FitR

/*
 * FORK: the day in order (docs/FORK_CHANGES.md, FC-013). The Timeline shows what every part of NOOP already knows
 * about a day (sleep, sessions, meals, caffeine) with the moments from the day log, and the Journal tab answers
 * the same questions as Insights.
 */

/** How a kind of log looks everywhere: its icon and its tile colours. */
internal val LogKind.icon: ImageVector
    get() = when (this) {
        LogKind.WATER -> Icons.Filled.WaterDrop
        LogKind.COFFEE -> Icons.Filled.LocalCafe
        LogKind.TEA -> Icons.Filled.EmojiFoodBeverage
        LogKind.SUPPLEMENT -> Icons.Filled.Medication
        LogKind.NOTE -> Icons.Filled.Edit
    }

internal val LogKind.tile: List<Color>
    get() = when (this) {
        LogKind.WATER -> AuraColors.tileWater
        LogKind.COFFEE -> AuraColors.tileCoffee
        LogKind.TEA -> AuraColors.tileTea
        LogKind.SUPPLEMENT -> AuraColors.tileSupplement
        LogKind.NOTE -> AuraColors.tileNeutral
    }

/** "250 ml" and "95 mg" as the Timeline writes them. */
@Composable
internal fun amountText(kind: LogKind, amount: Double?): String? = amount?.roundToInt()?.let {
    if (kind == LogKind.COFFEE) stringResource(FitR.string.aura_mg, it) else stringResource(FitR.string.aura_ml, it)
}

@Composable
internal fun kindName(kind: LogKind): String = stringResource(
    when (kind) {
        LogKind.WATER -> FitR.string.aura_water
        LogKind.COFFEE -> FitR.string.aura_coffee
        LogKind.TEA -> FitR.string.aura_tea
        LogKind.SUPPLEMENT -> FitR.string.aura_supplement
        LogKind.NOTE -> FitR.string.aura_note
    },
)

/** One line of the day. */
internal sealed interface DayItem {
    val ts: Long

    data class Log(val event: LogEvent) : DayItem { override val ts get() = event.ts }
    data class Session(val row: WorkoutRow) : DayItem { override val ts get() = row.startTs }
    data class Meal(override val ts: Long, val title: String, val kcal: Int, val foods: String, val estimate: Boolean) : DayItem
    data class Woke(override val ts: Long, val asleepMin: Int) : DayItem
    data class FellAsleep(override val ts: Long) : DayItem
}

/** A day's facts, each from its one owner. [waterMl] is NOOP's hydration total, not the sum of the lines. */
internal data class DayFacts(
    val items: List<DayItem>,
    val sleep: List<Pair<Long, Long>>,
    val waterMl: Int,
    val waterGoalMl: Int,
) {
    /** Water NOOP counted that has no moment: logged on another screen or imported. */
    val waterElsewhereMl: Int
        get() = (waterMl - items.filterIsInstance<DayItem.Log>()
            .filter { it.event.kind == LogKind.WATER || it.event.kind == LogKind.TEA }
            .sumOf { it.event.amount ?: 0.0 }.roundToInt()).coerceAtLeast(0)
}

internal enum class DayTab { TIMELINE, JOURNAL }

@Composable
internal fun AuraTimelineScreen(viewModel: AppViewModel, onBack: () -> Unit, onAdd: () -> Unit, onOpenMeals: () -> Unit, onOpenStacks: () -> Unit) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    var epochDay by rememberSaveable { mutableStateOf(today.toEpochDay()) }
    val day = LocalDate.ofEpochDay(epochDay)
    var tab by rememberSaveable { mutableStateOf(DayTab.TIMELINE) }
    val journal = rememberJournalDay(viewModel, day)

    AuraPage(
        title = "",
        onBack = onBack,
        titleContent = {
            DayPickerTitle(day, today, Modifier.weight(1f)) { epochDay = it.toEpochDay() }
            AuraSegmented(
                listOf(
                    DayTab.TIMELINE to stringResource(FitR.string.aura_timeline),
                    DayTab.JOURNAL to stringResource(FitR.string.aura_journal) + (journal.answered.takeIf { it > 0 }?.let { " $it" } ?: ""),
                ),
                tab,
            ) { tab = it }
        },
    ) {
        if (tab == DayTab.TIMELINE) {
            TimelineTab(viewModel, day, today, onAdd, onOpenMeals, onOpenStacks)
        } else {
            JournalTab(viewModel, day, today, journal)
        }
    }
}

@Composable
private fun DayPickerTitle(day: LocalDate, today: LocalDate, modifier: Modifier, onPick: (LocalDate) -> Unit) {
    val context = LocalContext.current
    val label = when (day) {
        today -> stringResource(FitR.string.aura_today)
        today.minusDays(1) -> stringResource(FitR.string.aura_yesterday)
        else -> shortDay(day)
    }
    Row(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button) {
                android.app.DatePickerDialog(context, { _, y, m, d -> onPick(LocalDate.of(y, m + 1, d)) }, day.year, day.monthValue - 1, day.dayOfMonth)
                    .apply { datePicker.maxDate = System.currentTimeMillis() }
                    .show()
            }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = AuraType.title(19f), color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = Palette.textTertiary, modifier = Modifier.size(20.dp))
    }
}

/** [day]'s facts, read again whenever any owner says it changed. */
@Composable
internal fun rememberDayFacts(viewModel: AppViewModel, day: LocalDate): DayFacts? {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val days by viewModel.recentDays.collectAsStateWithLifecycle()
    val rows by viewModel.workouts.collectAsStateWithLifecycle()
    val hydration by HydrationStore.mutationSeq.collectAsState()
    val food by remember(day) { FoodGraph.repository(context).day(day) }.collectAsState(initial = null)
    LaunchedEffect(Unit) { viewModel.loadWorkouts() }
    val slotNames = mealSlotNames()
    return produceState<DayFacts?>(null, day, days, rows, hydration, food, DayLog.revision) {
        val from = day.atStartOfDay(zone).toEpochSecond()
        val to = day.plusDays(1).atStartOfDay(zone).toEpochSecond()
        val events = DayLog.of(context).day(day)
        val refs = events.mapNotNull { it.ref }.toSet()
        val items = ArrayList<DayItem>()
        events.mapTo(items) { DayItem.Log(it) }
        // Caffeine logged on Insights has no line in the day log yet.
        loadCaffeineIntakes(context).filter { it.atEpochSec in from until to && it.id !in refs }
            .mapTo(items) { DayItem.Log(LogEvent(id = it.id, ts = it.atEpochSec, kind = LogKind.COFFEE, amount = it.mg, ref = it.id)) }
        rows.filter { it.startTs in from until to }.mapTo(items) { DayItem.Session(it) }
        food?.entries.orEmpty().groupBy { it.slot }.forEach { (slot, entries) ->
            items += DayItem.Meal(
                ts = entries.minOf { it.eatenAt } / 1000L,
                title = slotNames.getValue(slot),
                kcal = entries.sumOf { it.macros.kcal }.roundToInt(),
                foods = entries.joinToString(", ") { it.name },
                estimate = entries.any { it.isEstimate },
            )
        }
        val daily = days.firstOrNull { it.day == day.toString() }
        val sleep = ArrayList<Pair<Long, Long>>()
        if (daily != null) {
            loadNightReading(viewModel.repo, viewModel.activeStrapId, daily, days)?.let { night ->
                if (night.onsetTs != null && night.wakeTs != null) {
                    sleep += night.onsetTs to night.wakeTs
                    if (night.wakeTs in from until to) items += DayItem.Woke(night.wakeTs, night.asleepMin)
                }
            }
        }
        // The evening's bedtime belongs to the next day's night.
        days.firstOrNull { it.day == day.plusDays(1).toString() }?.let { next ->
            loadNightWindow(viewModel.repo, viewModel.activeStrapId, next.day, days)?.let { (onset, wake) ->
                sleep += onset to wake
                if (onset in from until to) items += DayItem.FellAsleep(onset)
            }
        }
        value = DayFacts(
            items = items.sortedBy { it.ts },
            sleep = sleep,
            waterMl = HydrationStore.total(viewModel.repo, from + 12 * 3600L).roundToInt(),
            waterGoalMl = HydrationGoal.dailyGoalMl(ProfileStore.from(context).sex, daily?.strain),
        )
    }.value
}

@Composable
private fun TimelineTab(viewModel: AppViewModel, day: LocalDate, today: LocalDate, onAdd: () -> Unit, onOpenMeals: () -> Unit, onOpenStacks: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val logger = remember(viewModel) { DayLogger(context, viewModel) }
    val facts = rememberDayFacts(viewModel, day)
    // Read again when something was logged, or a drink from this second would sit after the now line.
    val now by nowSeconds(facts)
    val is24h = ClockPrefs.uses24Hour(context)
    val zone = ZoneId.systemDefault()
    var editing by remember { mutableStateOf<LogEvent?>(null) }
    var openRow by remember { mutableStateOf<WorkoutRow?>(null) }
    val isToday = day == today
    // On a past day the tiles log at midday; the moment can only be a guess there, so say when it is not today.
    val at = if (isToday) now else day.atTime(12, 0).atZone(zone).toEpochSecond()

    DayBar(facts, day, if (isToday) now else null)
    QuickTiles(facts, logger, at = { if (isToday) System.currentTimeMillis() / 1000L else at }, onOpenMeals = onOpenMeals, onOpenStacks = onOpenStacks)
    if (!isToday) Text(stringResource(FitR.string.aura_past_day_note), style = NoopType.footnote, color = Palette.textTertiary)

    val items = facts?.items ?: return
    Column {
        if (items.isEmpty()) {
            Text(
                stringResource(FitR.string.aura_day_empty),
                style = NoopType.subhead, color = Palette.textTertiary, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 26.dp),
            )
        }
        val nowAt = if (isToday) items.indexOfFirst { it.ts > now }.let { if (it < 0) items.size else it } else -1
        items.forEachIndexed { i, item ->
            if (i == nowAt) NowLine(now, is24h, onAdd)
            TimelineRow(clockText(item.ts, is24h)) { DayPill(item, onEdit = { editing = it }, onOpenRow = { openRow = it }, onOpenMeals = onOpenMeals) }
        }
        if (nowAt == items.size) NowLine(now, is24h, onAdd)
    }
    if (facts.waterElsewhereMl > 0) {
        Text(stringResource(FitR.string.aura_water_elsewhere, facts.waterElsewhereMl), style = NoopType.footnote, color = Palette.textTertiary)
    }
    editing?.let { event ->
        LogDialog(
            event,
            onAmount = { scope.launch { logger.changeAmount(event, it) }; editing = null },
            onDelete = { scope.launch { logger.remove(event) }; editing = null },
            onDismiss = { editing = null },
        )
    }
    openRow?.let { row -> WorkoutDetailSheet(vm = viewModel, row = row, onDismiss = { openRow = null }) }
}

/** The clock, once every half minute: the now line and the bar's marker read the same one. */
@Composable
internal fun nowSeconds(key: Any? = null) = produceState(System.currentTimeMillis() / 1000L, key) {
    while (true) {
        value = System.currentTimeMillis() / 1000L
        delay(30_000L)
    }
}

/** The day so far on Today: the bar and the last two things on it. Opens the Timeline. */
@Composable
internal fun AuraYourDayCard(viewModel: AppViewModel, day: LocalDate, onOpen: () -> Unit) {
    val context = LocalContext.current
    val facts = rememberDayFacts(viewModel, day)
    val now by nowSeconds(facts)
    val isToday = day == LocalDate.now()
    val is24h = ClockPrefs.uses24Hour(context)
    val past = facts?.items.orEmpty().filter { !isToday || it.ts <= now }
    AuraCard(Modifier.fillMaxWidth(), onClick = onOpen) {
        Column {
            AuraCardHeader(stringResource(if (isToday) FitR.string.aura_your_day else FitR.string.aura_the_day), note = pluralStringResource(FitR.plurals.aura_things, past.size, past.size), chevron = true)
            Spacer(Modifier.height(12.dp))
            DayBar(facts, day, if (isToday) now else null)
            past.takeLast(2).reversed().forEach { item ->
                Row(Modifier.padding(top = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    val (icon, stops) = item.look()
                    AuraIconTile(icon, stops, size = 26.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(item.name(), style = NoopType.subhead, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(clockText(item.ts, is24h), style = NoopType.subhead, color = Palette.textTertiary)
                }
            }
        }
    }
}

private fun DayItem.look(): Pair<ImageVector, List<Color>> = when (this) {
    is DayItem.Log -> event.kind.icon to event.kind.tile
    is DayItem.Session -> sportIcon(row.sport) to TrainingLog.kind(row.sport).tile()
    is DayItem.Meal -> Icons.Filled.Restaurant to AuraColors.tileMeal
    is DayItem.Woke -> Icons.Filled.WbSunny to AuraColors.tileBolt
    is DayItem.FellAsleep -> Icons.Filled.Bedtime to AuraColors.tileSleep
}

@Composable
private fun DayItem.name(): String = when (this) {
    is DayItem.Log -> event.name ?: listOfNotNull(kindName(event.kind), amountText(event.kind, event.amount)).joinToString(" · ")
    is DayItem.Session -> listOfNotNull(WorkoutEditing.displaySport(row.sport), TrainingLog.lengthText(row)).joinToString(" · ")
    is DayItem.Meal -> title
    is DayItem.Woke -> stringResource(FitR.string.aura_woke_up)
    is DayItem.FellAsleep -> stringResource(FitR.string.aura_fell_asleep)
}

/** Midnight to midnight: asleep in violet, awake in blue, sessions in orange, and a marker for now. */
@Composable
internal fun DayBar(facts: DayFacts?, day: LocalDate, now: Long?, modifier: Modifier = Modifier) {
    val zone = ZoneId.systemDefault()
    val from = day.atStartOfDay(zone).toEpochSecond()
    val to = day.plusDays(1).atStartOfDay(zone).toEpochSecond()
    val sleepColor = Palette.restColor
    val awake = Palette.accent
    val effort = AuraColors.now
    val track = Palette.textPrimary.copy(alpha = 0.07f)
    val sessions = facts?.items.orEmpty().filterIsInstance<DayItem.Session>().map { it.row.startTs to it.row.endTs }
    Column(modifier.clearAndSetSemantics {}) {
        Canvas(Modifier.fillMaxWidth().height(26.dp)) {
            val h = 18.dp.toPx()
            val top = (size.height - h) / 2f
            val round = CornerRadius(h / 2f)
            fun x(ts: Long) = size.width * ((ts - from).toFloat() / (to - from)).coerceIn(0f, 1f)
            drawRoundRect(track, Offset(0f, top), Size(size.width, h), round)
            val end = x(now ?: to)
            val clip = androidx.compose.ui.graphics.Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, top, size.width, top + h, round))
            }
            drawContext.canvas.save()
            drawContext.canvas.clipPath(clip)
            val nights = facts?.sleep.orEmpty()
            if (nights.isNotEmpty() || facts?.items?.isNotEmpty() == true) {
                val wake = nights.firstOrNull()?.second?.let { x(it) } ?: 0f
                drawRect(
                    Brush.horizontalGradient(0f to effort.copy(alpha = 0.55f), 0.16f to awake.copy(alpha = 0.75f), 1f to awake.copy(alpha = 0.75f), startX = wake, endX = maxOf(end, wake + 1f)),
                    Offset(wake, top), Size((end - wake).coerceAtLeast(0f), h),
                )
                nights.forEach { (a, b) -> drawRect(sleepColor.copy(alpha = 0.85f), Offset(x(a), top), Size((minOf(x(b), end) - x(a)).coerceAtLeast(0f), h)) }
                sessions.forEach { (a, b) -> drawRect(effort, Offset(x(a), top), Size((x(b) - x(a)).coerceAtLeast(3.dp.toPx()), h)) }
            }
            drawContext.canvas.restore()
            if (now != null) drawRoundRect(effort, Offset(end - 2.dp.toPx(), 0f), Size(4.dp.toPx(), size.height), CornerRadius(2.dp.toPx()))
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth()) {
            listOf("", "6", "12", "18", "").zipWithNext().forEachIndexed { i, (_, label) ->
                Text(if (i < 3) label else "", style = NoopType.caption, color = Palette.textTertiary, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun QuickTiles(facts: DayFacts?, logger: DayLogger, at: () -> Long, onOpenMeals: () -> Unit, onOpenStacks: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val stack = remember(DayLog.revision) { DayLog.of(context).stack() }
    val taken = facts?.items.orEmpty().filterIsInstance<DayItem.Log>().filter { it.event.kind == LogKind.SUPPLEMENT }.mapNotNull { it.event.ref }.toSet()
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        QuickTile(
            LogKind.WATER.icon, LogKind.WATER.tile, stringResource(FitR.string.aura_plus_ml, logger.usual(LogKind.WATER)!!.roundToInt()),
            progress = facts?.let { if (it.waterGoalMl > 0) (it.waterMl / it.waterGoalMl.toFloat()).coerceIn(0f, 1f) else 0f },
        ) { scope.launch { logger.drink(LogKind.WATER, null, at()) } }
        QuickTile(LogKind.COFFEE.icon, LogKind.COFFEE.tile, kindName(LogKind.COFFEE)) { scope.launch { logger.drink(LogKind.COFFEE, null, at()) } }
        QuickTile(Icons.Filled.Restaurant, AuraColors.tileMeal, stringResource(FitR.string.aura_meal), onClick = onOpenMeals)
        QuickTile(LogKind.TEA.icon, LogKind.TEA.tile, kindName(LogKind.TEA)) { scope.launch { logger.drink(LogKind.TEA, null, at()) } }
        stack.forEach { item ->
            QuickTile(LogKind.SUPPLEMENT.icon, LogKind.SUPPLEMENT.tile, item.name, done = item.name in taken) {
                scope.launch { logger.take(item.name, item.dose, at()) }
            }
        }
        QuickTile(Icons.Filled.Medication, AuraColors.tileNeutral, stringResource(FitR.string.aura_stacks), onClick = onOpenStacks)
    }
}

@Composable
internal fun QuickTile(icon: ImageVector, stops: List<Color>, label: String, progress: Float? = null, done: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier.width(66.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AuraIconTile(icon, stops, size = 50.dp, glow = true, modifier = if (done) Modifier.border(2.dp, Palette.statusPositive, RoundedCornerShape(20.dp)) else Modifier)
        Spacer(Modifier.height(5.dp))
        Box(Modifier.width(44.dp).height(3.dp).clip(CircleShape).background(if (progress != null) Palette.textPrimary.copy(alpha = 0.12f) else Color.Transparent)) {
            if (progress != null) Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(stops.last()))
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = NoopType.caption, color = Palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A clock time on the left, a hairline, and what happened on the right. */
@Composable
private fun TimelineRow(time: String, content: @Composable () -> Unit) {
    val line = Palette.textPrimary.copy(alpha = 0.10f)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        Text(time, style = NoopType.caption, color = Palette.textTertiary, maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.width(58.dp))
        Box(Modifier.padding(horizontal = 9.dp).width(1.dp).fillMaxHeight().background(line))
        Box(Modifier.weight(1f).padding(vertical = 5.dp)) { content() }
    }
}

@Composable
private fun NowLine(now: Long, is24h: Boolean, onAdd: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(clockText(now, is24h), style = NoopType.caption, color = AuraColors.now, maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.width(58.dp))
        Box(Modifier.padding(start = 6.dp, end = 6.dp).size(7.dp).clip(CircleShape).background(AuraColors.now))
        Box(Modifier.weight(1f).height(1.dp).background(AuraColors.now.copy(alpha = 0.5f)))
        Spacer(Modifier.width(8.dp))
        AuraRoundButton(Icons.Filled.Add, stringResource(FitR.string.aura_add), size = 32.dp, onClick = onAdd)
    }
}

@Composable
private fun DayPill(item: DayItem, onEdit: (LogEvent) -> Unit, onOpenRow: (WorkoutRow) -> Unit, onOpenMeals: () -> Unit) {
    val context = LocalContext.current
    when (item) {
        is DayItem.Log -> {
            val e = item.event
            val amount = amountText(e.kind, e.amount)
            val title = e.name ?: if (e.kind == LogKind.COFFEE) kindName(e.kind) else amount ?: kindName(e.kind)
            val sub = when {
                e.name != null -> kindName(e.kind)
                e.kind == LogKind.COFFEE -> amount ?: stringResource(FitR.string.aura_no_amount)
                else -> kindName(e.kind)
            }
            AuraPill(e.kind.icon, e.kind.tile, title, sub, Modifier.fillMaxWidth()) { onEdit(e) }
        }
        is DayItem.Session -> {
            val row = item.row
            val kind = TrainingLog.kind(row.sport)
            val scale = com.noop.ui.UnitPrefs.effortScale(context)
            val detail = listOfNotNull(
                durationText(TrainingLog.minutes(listOf(row)).toDouble()),
                row.strain?.let { stringResource(FitR.string.aura_effort_value, effortText(it, scale)) },
            ).joinToString(" · ")
            AuraPill(sportIcon(row.sport), kind.tile(), WorkoutEditing.displaySport(row.sport), detail, Modifier.fillMaxWidth()) { onOpenRow(row) }
        }
        is DayItem.Meal -> AuraPill(
            Icons.Filled.Restaurant, AuraColors.tileMeal, item.title,
            stringResource(if (item.estimate) FitR.string.aura_meal_line_estimate else FitR.string.aura_meal_line, item.kcal, item.foods),
            Modifier.fillMaxWidth(), onClick = onOpenMeals,
        )
        is DayItem.Woke -> AuraPill(
            Icons.Filled.WbSunny, AuraColors.tileBolt, stringResource(FitR.string.aura_woke_up),
            stringResource(FitR.string.aura_woke_after, durationText(item.asleepMin.toDouble())), Modifier.fillMaxWidth(),
        )
        is DayItem.FellAsleep -> AuraPill(
            Icons.Filled.Bedtime, AuraColors.tileSleep, stringResource(FitR.string.aura_fell_asleep), stringResource(FitR.string.aura_from_strap), Modifier.fillMaxWidth(),
        )
    }
}

/** Change how much, or take the line back. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LogDialog(event: LogEvent, onAmount: (Double) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    val choices = when (event.kind) {
        LogKind.WATER, LogKind.TEA -> DayLogger.waterChoices
        LogKind.COFFEE -> DayLogger.coffeeChoices
        else -> emptyList()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(event.name ?: kindName(event.kind), style = NoopType.title2) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (choices.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        choices.forEach { n ->
                            AuraChip(amountText(event.kind, n.toDouble())!!, selected = event.amount?.roundToInt() == n) { onAmount(n.toDouble()) }
                        }
                    }
                    Text(
                        stringResource(if (event.kind == LogKind.COFFEE) FitR.string.aura_coffee_hint else FitR.string.aura_amount_hint),
                        style = NoopType.footnote, color = Palette.textTertiary,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(FitR.string.aura_done)) } },
        dismissButton = { TextButton(onClick = onDelete) { Text(stringResource(FitR.string.aura_remove), color = Palette.statusCritical) } },
    )
}

// MARK: - Journal

/** One day of the journal: the questions in the user's own list, and what has been answered. */
internal data class JournalDay(val items: List<JournalCatalogItem>, val answers: Map<String, Boolean>, val values: Map<String, Double>) {
    val answered: Int get() = items.count { it.canonical in answers }
    val left: Int get() = items.size - answered
}

private var journalRevision by mutableIntStateOf(0)

/** The same questions and answers as the Insights journal; only the user's own answers count as answered. */
@Composable
internal fun rememberJournalDay(viewModel: AppViewModel, day: LocalDate): JournalDay {
    val context = LocalContext.current
    return produceState(JournalDay(emptyList(), emptyMap(), emptyMap()), day, journalRevision) {
        val imported = viewModel.repo.journal("my-whoop", "0000-01-01", "9999-12-31").map { it.question }.distinct()
        val native = viewModel.repo.journal(JOURNAL_DEVICE_ID, day.toString(), day.toString())
        value = JournalDay(
            items = resolveJournalItems(imported, loadJournalCatalogItems(context), includeHidden = false),
            answers = native.associate { it.question to it.answeredYes },
            values = native.mapNotNull { e -> e.numericValue?.let { e.question to it } }.toMap(),
        )
    }.value
}

internal fun JournalGroup.color(): Color = when (this) {
    JournalGroup.Nutrition -> AuraColors.tileMeal.last()
    JournalGroup.Supplements -> AuraColors.tileMind.last()
    JournalGroup.Lifestyle -> AuraColors.tileRecovery.last()
    JournalGroup.Health -> AuraColors.tileHeart.first()
    JournalGroup.Behaviour -> AuraColors.tileBolt.last()
    JournalGroup.Other -> AuraColors.tileWater.first()
}

@Composable
private fun JournalTab(viewModel: AppViewModel, day: LocalDate, today: LocalDate, journal: JournalDay) {
    val scope = rememberCoroutineScope()
    fun answer(item: JournalCatalogItem, yes: Boolean) = scope.launch {
        if (journal.answers[item.canonical] == yes) {
            viewModel.repo.deleteJournalEntry(JOURNAL_DEVICE_ID, day.toString(), item.canonical)
        } else {
            viewModel.repo.upsertJournal(listOf(JournalEntry(JOURNAL_DEVICE_ID, day.toString(), item.canonical, yes)))
        }
        journalRevision++
    }

    AuraCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (day == today) stringResource(FitR.string.aura_today_date, shortDay(day)) else shortDay(day), style = NoopType.subhead, color = Palette.textSecondary)
                Text(
                    if (journal.items.isNotEmpty() && journal.left == 0) stringResource(FitR.string.aura_all_answered)
                    else pluralStringResource(FitR.plurals.aura_left, journal.left, journal.left),
                    style = AuraType.hero(36f), color = Palette.textPrimary, maxLines = 1,
                )
            }
            JournalRing(journal, Modifier.size(94.dp))
        }
    }
    Text(stringResource(FitR.string.aura_journal_about), style = NoopType.footnote, color = Palette.textTertiary)
    JournalGroup.displayOrder.forEach { group ->
        val mine = journal.items.filter { it.group == group }
        if (mine.isEmpty()) return@forEach
        AuraLabel(group.title, color = group.color())
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            mine.forEach { item -> JournalRow(item, journal.answers[item.canonical], journal.values[item.canonical]) { answer(item, it) } }
        }
    }
}

@Composable
private fun JournalRow(item: JournalCatalogItem, answer: Boolean?, value: Double?, onAnswer: (Boolean) -> Unit) {
    AuraCard(Modifier.fillMaxWidth(), padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.display, style = NoopType.body, color = Palette.textPrimary)
                if (value != null) {
                    val n = if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()
                    Text(listOfNotNull(n, item.kind.unitLabel).joinToString(" "), style = NoopType.caption, color = Palette.textTertiary)
                }
            }
            Spacer(Modifier.width(10.dp))
            AuraChip(stringResource(FitR.string.aura_yes), selected = answer == true) { onAnswer(true) }
            Spacer(Modifier.width(6.dp))
            AuraChip(stringResource(FitR.string.aura_no), selected = answer == false) { onAnswer(false) }
        }
    }
}

/** A piece of ring per question, lit in its group's colour once answered. */
@Composable
internal fun JournalRing(journal: JournalDay, modifier: Modifier = Modifier) {
    val off = Palette.textPrimary.copy(alpha = 0.10f)
    val n = journal.items.size.coerceAtLeast(1)
    val said = stringResource(FitR.string.aura_answered_of, journal.answered, journal.items.size)
    // Answered pieces first, so the ring fills up instead of blinking on in list order.
    val pieces = journal.items.sortedByDescending { it.canonical in journal.answers }.map { if (it.canonical in journal.answers) it.group.color() else off }.ifEmpty { listOf(off) }
    Box(modifier.semantics(mergeDescendants = true) { contentDescription = said }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxWidth().fillMaxHeight()) {
            val w = 7.dp.toPx()
            val arc = Size(size.width - w, size.height - w)
            val r = arc.width / 2f
            // Round caps stick out by half the stroke at both ends; leave room for them.
            val cap = Math.toDegrees((w / r).toDouble()).toFloat()
            val step = 360f / n
            val sweep = (step - cap - 4f).coerceAtLeast(1f)
            pieces.forEachIndexed { i, color ->
                drawArc(color, -90f + i * step + (step - sweep) / 2f, sweep, false, Offset(w / 2f, w / 2f), arc, style = Stroke(w, cap = StrokeCap.Round))
            }
        }
        Text("${journal.answered}/${journal.items.size}", style = NoopType.number(17f), color = Palette.textSecondary, modifier = Modifier.clearAndSetSemantics {})
    }
}

/** The meal slots as the Meals screen names them. */
@Composable
private fun mealSlotNames(): Map<MealSlot, String> = MealSlot.entries.associateWith {
    stringResource(
        when (it) {
            MealSlot.BREAKFAST -> fitness.food.R.string.food_slot_breakfast
            MealSlot.LUNCH -> fitness.food.R.string.food_slot_lunch
            MealSlot.DINNER -> fitness.food.R.string.food_slot_dinner
            MealSlot.SNACKS -> fitness.food.R.string.food_slot_snacks
        },
    )
}
