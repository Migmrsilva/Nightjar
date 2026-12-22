package fitness.insights.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fitness.insights.engine.Baseline
import fitness.insights.engine.Effect
import fitness.insights.engine.Outcome
import fitness.ui.FitnessSpacing
import kotlin.math.abs

/**
 * Better, worth a look, worse: the host's own status colours, which [MaterialTheme] has no slots for, and its
 * colour for a recovery score, so the ring here matches the host's own. Without a host they fall back to the
 * theme's roles.
 */
data class InsightsColors(val good: Color, val caution: Color, val bad: Color, val recovery: ((Double) -> Color)? = null)

val LocalInsightsColors = staticCompositionLocalOf<InsightsColors?> { null }

@Composable
internal fun insightsColors(): InsightsColors = LocalInsightsColors.current
    ?: InsightsColors(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.error)

/** Where a value sits against the usual range, and whether that is the better or the worse side. Pure. */
internal enum class Standing { USUAL, BETTER, WORSE, HIGHER, LOWER }

internal object GaugeLogic {
    /** Null without a value or a usual range to compare it with. */
    fun standing(b: Baseline, value: Double? = b.today): Standing? {
        val low = b.low ?: return null
        val high = b.high ?: return null
        if (value == null || !b.normalReady) return null
        val above = value > high
        if (!above && value >= low) return Standing.USUAL
        return when (b.metric.higherIsBetter) {
            null -> if (above) Standing.HIGHER else Standing.LOWER
            above -> Standing.BETTER
            else -> Standing.WORSE
        }
    }

    /** The usual range fills the middle 40 % of a gauge; [value]'s place on it, 0 to 1, stops at the ends. */
    fun place(value: Double, low: Double, high: Double): Float {
        if (high <= low) return if (value > high) 1f else if (value < low) 0f else 0.5f
        return (BAND_START + (value - low) / (high - low) * (BAND_END - BAND_START)).coerceIn(0.0, 1.0).toFloat()
    }

    const val BAND_START = 0.3
    const val BAND_END = 0.7

    /** A bar's share of the half it is drawn in: its size against the largest with the same unit. */
    fun share(size: Double, largest: Double): Float = if (largest <= 0) 0f else (abs(size) / largest).coerceIn(0.0, 1.0).toFloat()
}

@Composable
internal fun standingColor(standing: Standing?): Color = when (standing) {
    Standing.BETTER -> insightsColors().good
    Standing.WORSE -> insightsColors().bad
    // Neither way is better for these, so the dot's place says it and the flags do the warning.
    Standing.HIGHER, Standing.LOWER, Standing.USUAL, null -> MaterialTheme.colorScheme.onSurface
}

/** The usual range as a lit stretch of the track, today as the dot and the 7-day average as the ring. */
@Composable
internal fun RangeGauge(b: Baseline, dot: Double?, ring: Double?, color: Color, modifier: Modifier = Modifier) {
    val low = b.low ?: return
    val high = b.high ?: return
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)
    val band = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.20f)
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val hole = MaterialTheme.colorScheme.surface
    Canvas(modifier.fillMaxWidth().height(14.dp).clearAndSetSemantics {}) {
        val line = 5.dp.toPx()
        val top = center.y - line / 2f
        val round = CornerRadius(line / 2f)
        drawRoundRect(track, Offset(0f, top), Size(size.width, line), round)
        val from = size.width * GaugeLogic.BAND_START.toFloat()
        drawRoundRect(band, Offset(from, top), Size(size.width * GaugeLogic.BAND_END.toFloat() - from, line), round)
        val r = 5.dp.toPx()
        fun x(v: Double) = (size.width * GaugeLogic.place(v, low, high)).coerceIn(r, size.width - r)
        ring?.let {
            drawCircle(hole, r, Offset(x(it), center.y))
            drawCircle(soft, r - 1.dp.toPx(), Offset(x(it), center.y), style = Stroke(2.dp.toPx()))
        }
        dot?.let {
            drawCircle(color.copy(alpha = 0.25f), r * 1.4f, Offset(x(it), center.y))
            drawCircle(color, r, Offset(x(it), center.y))
        }
    }
}

/** A score out of 100 as a ring with the number inside. */
@Composable
internal fun ScoreRing(score: Double?, text: String, color: Color, size: Dp) {
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size).clearAndSetSemantics {}) {
            val w = 9.dp.toPx()
            val box = Size(this.size.width - w, this.size.height - w)
            val at = Offset(w / 2f, w / 2f)
            drawArc(track, 0f, 360f, false, at, box, style = Stroke(w))
            if (score != null) {
                val sweep = (score / 100.0).coerceIn(0.0, 1.0).toFloat() * 360f
                drawArc(color, -90f, sweep, false, at, box, style = Stroke(w, cap = StrokeCap.Round))
            }
        }
        BigNumber(text, 26f)
    }
}

/** A figure in the light weight the app's own large numbers have. */
@Composable
internal fun BigNumber(text: String, size: Float, color: Color = MaterialTheme.colorScheme.onSurface, modifier: Modifier = Modifier) {
    Text(
        text, color = color, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = modifier,
        style = MaterialTheme.typography.bodyLarge.copy(fontSize = size.sp, lineHeight = (size * 1.15f).sp, fontWeight = FontWeight.Light, fontFeatureSettings = "tnum"),
    )
}

/**
 * One link as a bar from the middle: left is lower, right is higher, coloured by whether that is good for the
 * outcome. The thin line behind it is the 90 % range.
 */
@Composable
internal fun ImpactBar(size: EffectSize, largest: Double, good: Boolean, modifier: Modifier = Modifier) {
    val color = if (good) insightsColors().good else insightsColors().bad
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)
    val middle = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
    Canvas(modifier.fillMaxWidth().height(14.dp).clearAndSetSemantics {}) {
        val line = 8.dp.toPx()
        val half = this.size.width / 2f
        val round = CornerRadius(line / 2f)
        fun x(v: Double) = half * GaugeLogic.share(v, largest) * if (size.higher) 1f else -1f
        drawRoundRect(track, Offset(0f, center.y - line / 2f), Size(this.size.width, line), round)
        val end = x(size.size)
        val w = abs(end).coerceAtLeast(line)
        drawRoundRect(
            Brush.horizontalGradient(listOf(color.copy(alpha = 0.55f), color).let { if (size.higher) it else it.reversed() }, startX = if (size.higher) half else half - w, endX = if (size.higher) half + w else half),
            Offset(if (size.higher) half else half - w, center.y - line / 2f), Size(w, line), round,
        )
        drawLine(color.copy(alpha = 0.45f), Offset(half + x(size.low), center.y), Offset(half + x(size.high), center.y), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        drawLine(middle, Offset(half, 0f), Offset(half, this.size.height), strokeWidth = 1.5.dp.toPx())
    }
}

/** How long a link's bar may be: against the largest range in its unit, and never less than a size worth noticing. */
internal object ImpactScale {
    fun of(all: List<Effect>, effect: Effect): Double {
        val unit = EffectWords.size(effect).unit
        val floor = when (unit) {
            EffectUnit.POINTS -> 10.0
            EffectUnit.PERCENT -> 15.0
            EffectUnit.BPM -> 5.0
            EffectUnit.MOOD_POINTS -> 0.5
        }
        return maxOf(floor, all.map { EffectWords.size(it) }.filter { it.unit == unit }.maxOfOrNull { it.high } ?: 0.0)
    }

    /** Higher is the good direction for every outcome but resting heart rate. */
    fun good(effect: Effect): Boolean = EffectWords.size(effect).higher != (effect.outcome == Outcome.RESTING_HR)
}

/** A lift's best sets in order, ending on the latest. */
@Composable
internal fun Sparkline(values: List<Double>, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(30.dp).clearAndSetSemantics {}) {
        if (values.size < 2) return@Canvas
        val low = values.min()
        val span = (values.max() - low).takeIf { it > 0 } ?: 1.0
        val pad = 4.dp.toPx()
        fun at(i: Int) = Offset(pad + (size.width - 2 * pad) * i / (values.size - 1), size.height - pad - ((values[i] - low) / span).toFloat() * (size.height - 2 * pad))
        val path = Path().apply {
            moveTo(at(0).x, at(0).y)
            for (i in 1 until values.size) lineTo(at(i).x, at(i).y)
        }
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(color, 3.5.dp.toPx(), at(values.lastIndex))
    }
}

/** A share of a whole, with an optional mark to compare it with. */
@Composable
internal fun MeterBar(share: Float, color: Color, modifier: Modifier = Modifier, mark: Float? = null, height: Dp = 7.dp) {
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val ink = MaterialTheme.colorScheme.onSurface
    Canvas(modifier.fillMaxWidth().height(height + 4.dp).clearAndSetSemantics {}) {
        val line = height.toPx()
        val top = center.y - line / 2f
        val round = CornerRadius(line / 2f)
        drawRoundRect(track, Offset(0f, top), Size(size.width, line), round)
        val w = size.width * share.coerceIn(0f, 1f)
        if (w > 0f) drawRoundRect(color, Offset(0f, top), Size(w.coerceAtLeast(line), line), round)
        mark?.let {
            val x = (size.width * it.coerceIn(0f, 1f)).coerceIn(1.dp.toPx(), size.width - 1.dp.toPx())
            drawLine(ink, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

/** One to three dots: how sure a link is. The words are read out from the row. */
@Composable
internal fun SureDots(filled: Int) {
    val on = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(3) { i -> Box(Modifier.size(5.dp).clip(RoundedCornerShape(50)).background(if (i < filled) on else on.copy(alpha = 0.25f))) }
    }
}

/** A card that shows its title and one line until it is tapped. */
@Composable
internal fun FoldCard(title: String, summary: String?, key: String, openAtFirst: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable(key) { mutableStateOf(openAtFirst) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(FitnessSpacing.cardRadius)).background(MaterialTheme.colorScheme.surface).animateContentSize(),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }.padding(FitnessSpacing.cardPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                if (summary != null && !open) Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(FitnessSpacing.space8))
            Chevron(open)
        }
        if (open) {
            Column(
                Modifier.padding(start = FitnessSpacing.cardPadding, end = FitnessSpacing.cardPadding, bottom = FitnessSpacing.cardPadding),
                verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space8), content = content,
            )
        }
    }
}

@Composable
internal fun Chevron(open: Boolean) {
    Icon(
        if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp),
    )
}

/** One metric: its value, where that sits against the usual range, and the two averages behind it. */
@Composable
internal fun MetricTile(label: String, value: String, caption: String, b: Baseline, modifier: Modifier = Modifier, judge: Boolean = true) {
    val standing = if (judge) GaugeLogic.standing(b) else null
    Column(
        modifier.clip(RoundedCornerShape(FitnessSpacing.cardRadius)).background(MaterialTheme.colorScheme.surface).padding(14.dp).semantics(mergeDescendants = true) {},
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        BigNumber(value, 23f)
        Spacer(Modifier.height(8.dp))
        if (b.low != null && b.normalReady) {
            RangeGauge(b, dot = b.today, ring = b.avg7, color = standingColor(standing))
            Spacer(Modifier.height(6.dp))
        }
        Text(caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
