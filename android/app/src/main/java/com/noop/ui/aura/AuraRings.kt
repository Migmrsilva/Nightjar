package com.noop.ui.aura

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noop.ui.AutoSizeValue
import com.noop.ui.NoopType
import com.noop.ui.Palette
import com.noop.ui.liquidPress
import com.noop.ui.rememberReduceMotion

/**
 * One score as the ring styles draw it. The value, its text and its fraction are resolved once by the caller
 * (Today's own resolvers), so all styles show the same reading.
 *
 * @property value the reading as text, or null when there is none
 * @property unit a small suffix ("%"), or null
 * @property placeholder what to say instead of a value
 * @property target the recommended stretch as fractions of the ring, for the day's effort
 * @property carried true for a value kept from an earlier day, drawn dimmed
 */
data class AuraScore(
    val label: String,
    val value: String?,
    val unit: String?,
    val fraction: Float,
    val colors: List<Color>,
    val flat: Color,
    val placeholder: String,
    val caption: String? = null,
    val target: ClosedFloatingPointRange<Float>? = null,
    val carried: Boolean = false,
    val onTap: (() -> Unit)? = null,
    val onInfo: (() -> Unit)? = null,
)

private val ringEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/** 0 to [target], animated once on appear and on change; still under Reduce Motion. */
@Composable
internal fun rememberSweep(target: Float): Animatable<Float, *> {
    val still = rememberReduceMotion()
    val sweep = remember { Animatable(if (still) target else 0f) }
    LaunchedEffect(target, still) {
        if (still) sweep.snapTo(target) else sweep.animateTo(target, tween(1100, easing = ringEase))
    }
    return sweep
}

private fun AuraScore.spoken(): String = buildString {
    append(label).append(", ")
    append(value?.let { it + (unit ?: "") } ?: placeholder)
    caption?.let { append(", ").append(it) }
}

// MARK: - Flat trio

/** Three thin rings with bold numbers, labels with a chevron under them. */
@Composable
fun AuraFlatRings(scores: List<AuraScore>, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        scores.forEach { s ->
            ScoreColumn(s, Modifier.weight(1f), chevron = true) {
                val sweep = rememberSweep(s.fraction.coerceIn(0f, 1f))
                val track = Palette.textPrimary.copy(alpha = 0.13f)
                val band = Palette.textPrimary.copy(alpha = 0.24f)
                val mark = Palette.textPrimary
                Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
                    val w = size.minDimension * 0.068f
                    ring(track, 0f, 1f, w)
                    s.target?.let { ring(band, it.start, it.endInclusive, w) }
                    if (sweep.value > 0f) ring(s.flat, 0f, sweep.value, w, StrokeCap.Round)
                    s.target?.let { ring(mark, mid(it) - 0.006f, mid(it) + 0.006f, w) }
                }
                ScoreText(s, bold = true)
            }
        }
    }
}

// MARK: - Dials

/** Three donuts with a filled centre; the effort target is hatched. */
@Composable
fun AuraDials(scores: List<AuraScore>, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        scores.forEach { s ->
            ScoreColumn(s, Modifier.weight(1f), chevron = false) {
                val sweep = rememberSweep(s.fraction.coerceIn(0f, 1f))
                val track = Palette.textPrimary.copy(alpha = 0.055f)
                val core = if (Palette.isLight) Palette.surfaceInset else AuraColors.dialCore
                val mark = Palette.textPrimary
                Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
                    val w = size.minDimension * 0.105f
                    drawCircle(track, size.minDimension / 2f - 1f, style = Stroke(1.dp.toPx()))
                    ring(track, 0f, 1f, w, inset = w * 0.28f)
                    drawCircle(core, size.minDimension / 2f - w * 1.62f)
                    s.target?.let { hatch(it.start, it.endInclusive, w, w * 0.28f, s.colors.last()) }
                    if (sweep.value > 0f) gradientRing(s.colors, sweep.value, w, inset = w * 0.28f, glow = true)
                    s.target?.let { ring(mark, mid(it) - 0.006f, mid(it) + 0.006f, w, inset = w * 0.28f) }
                }
                ScoreText(s, bold = false)
            }
        }
    }
}

// MARK: - Concentric glow rings

/** The three scores nested: the first outermost, its number in the middle, a legend under them. */
@Composable
fun AuraGlowRings(scores: List<AuraScore>, modifier: Modifier = Modifier) {
    if (scores.isEmpty()) return
    val lead = scores.first()
    val sweeps = scores.map { rememberSweep(it.fraction.coerceIn(0f, 1f)) }
    val interaction = remember { MutableInteractionSource() }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val side = maxWidth.coerceAtMost(286.dp)
            Box(
                Modifier
                    .size(side)
                    .liquidPress(interaction)
                    .then(lead.onTap?.let { tap -> Modifier.clickable(interaction, null, role = Role.Button, onClick = tap) } ?: Modifier)
                    .semantics(mergeDescendants = true) { contentDescription = lead.spoken() },
                contentAlignment = Alignment.Center,
            ) {
                val track = Palette.textPrimary.copy(alpha = 0.05f)
                Canvas(Modifier.fillMaxSize()) {
                    val w = size.minDimension * 0.078f
                    val gap = w * 1.32f
                    drawCircle(
                        Brush.radialGradient(listOf(lead.colors.first().copy(alpha = 0.10f), Color.Transparent)),
                        radius = size.minDimension * 0.62f,
                    )
                    scores.forEachIndexed { i, s ->
                        val inset = w * 0.9f + gap * i
                        ring(track, 0f, 1f, w, inset = inset)
                        val v = sweeps[i].value
                        if (v > 0f) gradientRing(s.colors, v, w, inset = inset, glow = true, dim = s.carried)
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clearAndSetSemantics {}) {
                    Text(lead.value ?: "–", style = AuraType.hero(46f, 300), color = Palette.textPrimary)
                    AuraLabel(lead.label)
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            scores.forEach { s ->
                Column(
                    Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .then(s.onTap?.let { tap -> Modifier.clickable(role = Role.Button, onClick = tap) } ?: Modifier)
                        .padding(vertical = 6.dp)
                        .semantics(mergeDescendants = true) { contentDescription = s.spoken() },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(s.colors.first()))
                        Spacer(Modifier.width(7.dp))
                        Text(
                            s.value?.let { it + (s.unit ?: "") } ?: "–",
                            style = NoopType.number(17f), color = Palette.textPrimary,
                        )
                    }
                    Text(s.caption ?: s.label, style = NoopType.caption, color = Palette.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// MARK: - Shared drawing

@Composable
private fun ScoreColumn(s: AuraScore, modifier: Modifier, chevron: Boolean, ring: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .liquidPress(interaction)
                .then(s.onTap?.let { tap -> Modifier.clickable(interaction, null, role = Role.Button, onClick = tap) } ?: Modifier)
                .alpha(if (s.carried) 0.72f else 1f)
                .semantics(mergeDescendants = true) { contentDescription = s.spoken() },
            contentAlignment = Alignment.Center,
        ) { ring() }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .clip(CircleShape)
                .then(s.onInfo?.let { info -> Modifier.clickable(role = Role.Button, onClick = info) } ?: Modifier)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (chevron) {
                Text(s.label.uppercase(), style = NoopType.overline, color = Palette.textPrimary, maxLines = 1)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Palette.textTertiary, modifier = Modifier.size(15.dp))
            } else {
                Text(s.label, style = NoopType.body, color = Palette.textSecondary, maxLines = 1)
            }
        }
        if (s.caption != null) {
            Text(
                s.caption, style = NoopType.footnote, color = Palette.textTertiary,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ScoreText(s: AuraScore, bold: Boolean) {
    if (s.value == null) {
        Text(
            s.placeholder, style = NoopType.footnote, color = Palette.textTertiary, textAlign = TextAlign.Center,
            maxLines = 3, modifier = Modifier.padding(horizontal = 18.dp).clearAndSetSemantics {},
        )
        return
    }
    Row(Modifier.padding(horizontal = 14.dp).clearAndSetSemantics {}, verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.Center) {
        AutoSizeValue(
            s.value,
            style = NoopType.number(if (bold) 26f else 24f, if (bold) FontWeight.Bold else FontWeight.Normal),
            color = Palette.textPrimary,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (s.unit != null) {
            Text(
                s.unit,
                style = NoopType.number(if (bold) 15f else 14f, if (bold) FontWeight.SemiBold else FontWeight.Normal),
                color = Palette.textPrimary,
                modifier = Modifier.padding(start = 1.dp, bottom = 3.dp),
            )
        }
    }
}

private fun mid(r: ClosedFloatingPointRange<Float>) = (r.start + r.endInclusive) / 2f

/** A stretch of ring from [from] to [to], as fractions from 12 o'clock. */
internal fun DrawScope.ring(color: Color, from: Float, to: Float, width: Float, cap: StrokeCap = StrokeCap.Butt, inset: Float = 0f) {
    val pad = width / 2f + inset
    drawArc(
        color, -90f + 360f * from, 360f * (to - from), false,
        Offset(pad, pad), Size(size.width - pad * 2, size.height - pad * 2), style = Stroke(width, cap = cap),
    )
}

/** A ring that brightens along its length, with a halo under it. */
internal fun DrawScope.gradientRing(colors: List<Color>, to: Float, width: Float, inset: Float = 0f, glow: Boolean = false, dim: Boolean = false) {
    val pad = width / 2f + inset
    val box = Size(size.width - pad * 2, size.height - pad * 2)
    val alpha = if (dim) 0.6f else 1f
    val end = to.coerceIn(0.002f, 1f)
    // The brush starts a cap's width before 12 o'clock, so the round start cap takes the first colour.
    val lead = 0.03f
    val stops = arrayOf(
        0f to colors.first(), lead to colors.first(),
        (lead + (end * (1f - lead))).coerceIn(lead + 0.001f, 0.999f) to colors.last(), 1f to colors.last(),
    )
    rotate(-90f - 360f * lead) {
        val brush = Brush.sweepGradient(*stops, center = center)
        if (glow) {
            drawArc(brush, 360f * lead, 360f * end, false, Offset(pad, pad), box, alpha = 0.10f * alpha, style = Stroke(width * 2.1f, cap = StrokeCap.Round))
            drawArc(brush, 360f * lead, 360f * end, false, Offset(pad, pad), box, alpha = 0.16f * alpha, style = Stroke(width * 1.5f, cap = StrokeCap.Round))
        }
        drawArc(brush, 360f * lead, 360f * end, false, Offset(pad, pad), box, alpha = alpha, style = Stroke(width, cap = StrokeCap.Round))
    }
}

/** The effort target as a hatched stretch. */
private fun DrawScope.hatch(from: Float, to: Float, width: Float, inset: Float, color: Color) {
    ring(color.copy(alpha = 0.20f), from, to, width, inset = inset)
    val step = 0.0085f
    var at = from
    while (at < to) {
        ring(color.copy(alpha = 0.46f), at, (at + step * 0.42f).coerceAtMost(to), width, inset = inset)
        at += step
    }
}
