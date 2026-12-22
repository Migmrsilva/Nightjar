package fitness.gym.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import fitness.ui.FitnessSpacing
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** One value on one day. */
internal data class ChartPoint(val date: LocalDate, val value: Double)

/** Clean y-axis ticks for values from [min] to [max]: three to five steps of 1, 2 or 5 times a power of ten. */
internal fun niceTicks(min: Double, max: Double): List<Double> {
    val span = (max - min).takeIf { it > 1e-9 } ?: (abs(max) * 0.02).coerceAtLeast(1.0)
    val raw = span / 4
    val magnitude = 10.0.pow(floor(log10(raw)))
    val step = listOf(1.0, 2.0, 5.0, 10.0).map { it * magnitude }.first { it >= raw }
    val first = floor(min / step) * step
    val last = ceil(max / step) * step
    return generateSequence(first) { it + step }.takeWhile { it <= last + step / 2 }.map { Math.round(it / step) * step }.toList()
}

/**
 * The day in [days] nearest to the touch at [x] on a chart [width] wide whose plot starts [left] from its edge and
 * runs from [from] to [to].
 */
internal fun nearestDay(days: List<LocalDate>, from: LocalDate, to: LocalDate, x: Float, width: Float, left: Float): LocalDate {
    val fraction = ((x - left) / (width - left).coerceAtLeast(1f)).coerceIn(0f, 1f)
    val target = from.plusDays(Math.round(fraction * ChronoUnit.DAYS.between(from, to).toDouble()))
    return days.minBy { abs(ChronoUnit.DAYS.between(it, target)) }
}

/**
 * A trend over time (D-042): [line] as the series the chart is about, a 2 dp line with an end dot, and [dots] as
 * the raw readings behind it, small and in a quieter colour. The colours are the app theme's (the design system's
 * tokens); the grid is a hairline.
 *
 * Touching the chart picks the nearest day with data; [readout] says what that day holds, above the chart, and
 * stays until another day is picked. Without a pick it reads the latest day. Every value is also on the screen
 * outside the chart (the weigh-in list, the session history), so the readout never hides anything.
 */
@Composable
internal fun TrendChart(
    line: List<ChartPoint>,
    from: LocalDate,
    to: LocalDate,
    valueLabel: (Double) -> String,
    readout: (LocalDate) -> String,
    description: String,
    modifier: Modifier = Modifier,
    dots: List<ChartPoint> = emptyList(),
) {
    val days = (line + dots).map { it.date }.distinct().sorted()
    if (days.isEmpty()) return
    var picked by remember(from, to) { mutableStateOf<LocalDate?>(null) }
    val shown = picked?.takeIf { it in days } ?: days.last()

    val lineColor = MaterialTheme.colorScheme.primary
    val dotColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val surface = MaterialTheme.colorScheme.surface
    val crosshair = MaterialTheme.colorScheme.onSurfaceVariant
    val axisStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val measurer = rememberTextMeasurer()
    val dayFormat = remember { DateTimeFormatter.ofPattern("d MMM") }

    val values = (line + dots).map { it.value }
    val ticks = remember(values) { niceTicks(values.min(), values.max()) }
    val totalDays = ChronoUnit.DAYS.between(from, to).coerceAtLeast(1).toFloat()

    Column(modifier, verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
        Text(
            readout(shown),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.heightIn(min = 20.dp),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(ChartHeight)
                .semantics { contentDescription = description }
                .pointerInput(days, from, to) {
                    detectTapGestures(onPress = { picked = nearestDay(days, from, to, it.x, size.width.toFloat(), AxisWidth.toPx()) })
                }
                .pointerInput(days, from, to) {
                    detectHorizontalDragGestures(
                        onDragStart = { picked = nearestDay(days, from, to, it.x, size.width.toFloat(), AxisWidth.toPx()) },
                    ) { change, _ -> picked = nearestDay(days, from, to, change.position.x, size.width.toFloat(), AxisWidth.toPx()) }
                },
        ) {
            Canvas(Modifier.fillMaxWidth().height(ChartHeight)) {
                val left = AxisWidth.toPx()
                val bottom = size.height - XLabelHeight.toPx()
                val top = 6.dp.toPx()
                val lo = ticks.first()
                val hi = ticks.last().takeIf { it > lo } ?: (lo + 1)
                fun x(date: LocalDate) = left + (size.width - left) * (ChronoUnit.DAYS.between(from, date) / totalDays)
                fun y(value: Double) = (bottom - (bottom - top) * ((value - lo) / (hi - lo))).toFloat()

                ticks.forEach { tick ->
                    val ty = y(tick)
                    drawLine(gridColor, Offset(left, ty), Offset(size.width, ty), strokeWidth = 1f)
                    val label = measurer.measure(valueLabel(tick), axisStyle)
                    drawText(label, topLeft = Offset(left - label.size.width - 6.dp.toPx(), ty - label.size.height / 2f))
                }
                drawDateLabel(measurer, from.format(dayFormat), axisStyle, left, size.height, alignEnd = false)
                drawDateLabel(measurer, to.format(dayFormat), axisStyle, size.width, size.height, alignEnd = true)

                val shownX = x(shown)
                drawLine(crosshair, Offset(shownX, top), Offset(shownX, bottom), strokeWidth = 1f)

                dots.forEach { p -> drawCircle(dotColor, radius = 3.dp.toPx(), center = Offset(x(p.date), y(p.value))) }

                if (line.size >= 2) {
                    val path = Path()
                    line.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(p.date), y(p.value)) else path.lineTo(x(p.date), y(p.value)) }
                    drawPath(path, lineColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                val marked = line.firstOrNull { it.date == shown } ?: line.lastOrNull()
                if (marked != null) {
                    val c = Offset(x(marked.date), y(marked.value))
                    drawCircle(surface, radius = 6.dp.toPx(), center = c)
                    drawCircle(lineColor, radius = 4.dp.toPx(), center = c)
                }
            }
        }
    }
}

private fun DrawScope.drawDateLabel(
    measurer: androidx.compose.ui.text.TextMeasurer,
    text: String,
    style: TextStyle,
    x: Float,
    height: Float,
    alignEnd: Boolean,
) {
    val label = measurer.measure(text, style)
    drawText(label, topLeft = Offset(if (alignEnd) x - label.size.width else x, height - label.size.height))
}

/** The key under a chart with two series: a dot for the readings, a short line for the trend. */
@Composable
internal fun ChartLegend(dotsLabel: String, lineLabel: String) {
    val lineColor = MaterialTheme.colorScheme.primary
    val dotColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(10.dp)) { drawCircle(dotColor, radius = 3.dp.toPx()) }
        Spacer(Modifier.width(FitnessSpacing.space4))
        Text(dotsLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(FitnessSpacing.space16))
        Canvas(Modifier.size(width = 16.dp, height = 10.dp)) {
            drawLine(lineColor, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        }
        Spacer(Modifier.width(FitnessSpacing.space4))
        Text(lineLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private val ChartHeight = 168.dp
private val AxisWidth = 40.dp
private val XLabelHeight = 18.dp
