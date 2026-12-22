package com.noop.ui.aura

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.noop.ui.AutoSizeValue
import com.noop.ui.DisplayText
import com.noop.ui.NoopType
import com.noop.ui.Palette
import com.noop.ui.VitalReading
import com.noop.ui.provenanceDisplayLabel
import com.noop.ui.provenanceLabelTint
import com.noop.ui.uiString
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import fitness.daylog.UsualRange
import fitness.ui.R as FitR

/*
 * FORK: the cards under a metric's chart (docs/FORK_CHANGES.md, FC-013): the last week against the usual range, the
 * weeks as low-to-high bars, and the full list only when it is asked for. Upstream shows a row for every reading.
 */

/** [history] is every reading, [shown] those of the range picked above; [text] writes a value with its unit. */
@Composable
internal fun AuraReadings(history: List<VitalReading>, shown: List<VitalReading>, color: Color, strapId: String, text: (Double) -> String) {
    val recent = remember(history) { ReadingsLogic.recent(history) }
    val usual = remember(history) { ReadingsLogic.usual(history) }
    val weeks = remember(history) { ReadingsLogic.weeks(history) }
    val sparse = remember(history) { ReadingsLogic.sparse(history) }
    if (recent.isNotEmpty()) RecentCard(recent, usual, sparse, color, text)
    if (weeks.isNotEmpty()) WeeksCard(weeks, color, text)
    if (shown.isNotEmpty()) AllReadingsCard(shown, strapId, text)
}

@Composable
private fun RecentCard(days: List<ReadingDay>, usual: UsualRange?, sparse: Boolean, color: Color, text: (Double) -> String) {
    val scale = remember(days, usual) { ReadingsLogic.scale(days.mapNotNull { it.reading?.value } + listOfNotNull(usual?.low, usual?.high)) }
    val today = LocalDate.now()
    val track = Palette.textPrimary.copy(alpha = 0.06f)
    val band = color.copy(alpha = 0.20f)
    AuraCard(Modifier.fillMaxWidth()) {
        Column {
            AuraCardHeader(stringResource(if (sparse) FitR.string.aura_readings_last else FitR.string.aura_readings_week))
            if (usual != null) {
                val latest = days.first().reading?.value
                Spacer(Modifier.height(6.dp))
                Text(
                    usualText(latest?.let { usual.standing(it) }, usual, text),
                    style = NoopType.subhead, color = Palette.textSecondary,
                )
            }
            Spacer(Modifier.height(10.dp))
            days.forEach { day ->
                Row(Modifier.fillMaxWidth().heightIn(min = 34.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (day.date == today) stringResource(FitR.string.aura_readings_today) else day.date.format(DateTimeFormatter.ofPattern(if (sparse) "d MMM" else "EEE d", Locale.getDefault())),
                        style = NoopType.subhead, color = Palette.textTertiary, maxLines = 1, modifier = Modifier.width(62.dp),
                    )
                    Canvas(Modifier.weight(1f).height(22.dp).clearAndSetSemantics {}) {
                        val line = 6.dp.toPx()
                        val top = center.y - line / 2f
                        val round = CornerRadius(line / 2f)
                        drawRoundRect(track, Offset(0f, top), Size(size.width, line), round)
                        if (usual != null) {
                            val from = size.width * ReadingsLogic.place(usual.low, scale)
                            val to = size.width * ReadingsLogic.place(usual.high, scale)
                            drawRoundRect(band, Offset(from, top), Size((to - from).coerceAtLeast(line), line), round)
                        }
                        day.reading?.let {
                            val r = 6.dp.toPx()
                            val x = (size.width * ReadingsLogic.place(it.value, scale)).coerceIn(r, size.width - r)
                            drawCircle(color.copy(alpha = 0.25f), r * 1.5f, Offset(x, center.y))
                            drawCircle(color, r * 0.85f, Offset(x, center.y))
                        }
                    }
                    Text(
                        day.reading?.let { text(it.value) } ?: "–",
                        style = NoopType.number(15f), color = if (day.reading == null) Palette.textTertiary else Palette.textPrimary,
                        textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(82.dp),
                    )
                }
            }
            if (usual != null) {
                Spacer(Modifier.height(6.dp))
                Text(stringResource(FitR.string.aura_readings_band), style = NoopType.footnote, color = Palette.textTertiary)
            }
        }
    }
}

@Composable
private fun usualText(standing: Standing?, usual: UsualRange, text: (Double) -> String): String {
    val low = text(usual.low)
    val high = text(usual.high)
    val range = if (low == high) low else stringResource(FitR.string.aura_readings_range, low, high)
    return stringResource(
        when (standing) {
            Standing.BELOW -> FitR.string.aura_readings_below
            Standing.ABOVE -> FitR.string.aura_readings_above
            Standing.WITHIN -> FitR.string.aura_readings_within
            null -> FitR.string.aura_readings_usual
        },
        range,
    )
}

/** Each week from its lowest to its highest reading with the average marked, so nothing depends on where zero is. */
@Composable
private fun WeeksCard(weeks: List<ReadingWeek>, color: Color, text: (Double) -> String) {
    val scale = remember(weeks) { ReadingsLogic.scale(weeks.flatMap { listOf(it.low, it.high) }) }
    val mark = Palette.textPrimary
    val dates = DateTimeFormatter.ofPattern("d/M", Locale.getDefault())
    AuraCard(Modifier.fillMaxWidth()) {
        Column {
            AuraCardHeader(stringResource(FitR.string.aura_readings_weeks))
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                weeks.forEachIndexed { i, week ->
                    val newest = i == weeks.lastIndex
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                        // The unit is on the card above; a column here is too narrow for it.
                        AutoSizeValue(text(week.mean).substringBefore(' '), style = NoopType.number(14f), color = if (newest) Palette.textPrimary else Palette.textSecondary, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(6.dp))
                        Canvas(Modifier.fillMaxWidth().height(110.dp).clearAndSetSemantics {}) {
                            val w = 10.dp.toPx()
                            val top = size.height * (1 - ReadingsLogic.place(week.high, scale))
                            val bottom = size.height * (1 - ReadingsLogic.place(week.low, scale))
                            val length = (bottom - top).coerceAtLeast(w)
                            val from = ((top + bottom) / 2f - length / 2f).coerceIn(0f, (size.height - length).coerceAtLeast(0f))
                            val shade = if (newest) 1f else 0.5f
                            drawRoundRect(
                                Brush.verticalGradient(listOf(color.copy(alpha = shade), color.copy(alpha = shade * 0.45f)), startY = from, endY = from + length),
                                Offset(center.x - w / 2f, from), Size(w, length), CornerRadius(w / 2f),
                            )
                            val y = (size.height * (1 - ReadingsLogic.place(week.mean, scale))).coerceIn(from + w / 4f, from + length - w / 4f)
                            val half = w * 0.95f
                            drawLine(mark, Offset(center.x - half, y), Offset(center.x + half, y), strokeWidth = 2.5.dp.toPx())
                        }
                        Spacer(Modifier.height(6.dp))
                        AutoSizeValue(week.monday.format(dates), style = NoopType.caption, color = Palette.textTertiary, textAlign = TextAlign.Center)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(stringResource(FitR.string.aura_readings_weeks_note), style = NoopType.footnote, color = Palette.textTertiary)
        }
    }
}

private const val PAGE = 30

@Composable
private fun AllReadingsCard(readings: List<VitalReading>, strapId: String, text: (Double) -> String) {
    var open by rememberSaveable { mutableStateOf(false) }
    var limit by rememberSaveable { mutableIntStateOf(PAGE) }
    val runs = remember(readings, limit) { ReadingsLogic.runs(readings.takeLast(limit)) }
    AuraCard(Modifier.fillMaxWidth(), padding = 0.dp) {
        Column(Modifier.animateContentSize()) {
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    pluralStringResource(if (open) FitR.plurals.aura_readings_all_open else FitR.plurals.aura_readings_all, readings.size, readings.size),
                    style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.weight(1f),
                )
                Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null, tint = Palette.textTertiary, modifier = Modifier.size(20.dp))
            }
            if (open) {
                Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 18.dp)) {
                    runs.forEach { run ->
                        val label = provenanceDisplayLabel(run.source, strapId)
                        Text(labelText(label), style = NoopType.caption, color = provenanceLabelTint(label), modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                        run.readings.forEach { r ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) {}) {
                                Text(com.noop.ui.vitalReadingDateLabel(r.day), style = NoopType.subhead, color = Palette.textSecondary, modifier = Modifier.weight(1f))
                                Text(text(r.value), style = NoopType.number(15f), color = Palette.textPrimary)
                            }
                        }
                    }
                    if (limit < readings.size) {
                        Text(
                            stringResource(FitR.string.aura_readings_more), style = NoopType.headline, color = Palette.accent,
                            modifier = Modifier.clickable(role = Role.Button) { limit += PAGE }.padding(vertical = 10.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun labelText(label: DisplayText): String = when (label) {
    is DisplayText.Resource -> uiString(label.id, *label.args.toTypedArray())
    is DisplayText.Dynamic -> label.value
}
