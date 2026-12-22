package com.noop.ui.aura

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavBackStackEntry
import com.noop.ui.AutoSizeValue
import com.noop.ui.Metrics
import com.noop.ui.NoopCard
import com.noop.ui.NoopType
import com.noop.ui.Palette
import com.noop.ui.liquidPress
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/*
 * FORK: the shared pieces of the Aura look (docs/FORK_CHANGES.md, FC-013): page glow, icon tiles, pills, chips,
 * small rings. Every colour comes from Palette or AuraColors, every text style from NoopType or AuraType.
 */

// MARK: - Page backdrop

/** The glow colour of a route; the page colour itself is the same everywhere. */
private fun glowFor(route: String?): Color = when (route?.substringBefore('/')) {
    "sleep", "smart_alarm" -> AuraColors.glowNight
    "fitness_train", "workouts", "intervals", "aura_goals", "aura_map" -> AuraColors.glowFitness
    "fitness_meals", "hydration", "aura_stacks" -> AuraColors.glowFood
    "aura_timeline", "insights", "coach", "coach_settings", "breathe", "insights_hub" -> AuraColors.glowTimeline
    "aura_age", "health", "lab_book" -> AuraColors.glowAge
    "live", "stress", "rhythm" -> AuraColors.glowHeart
    "settings", "more", "devices", "notifications", "power_saving", "data_sources", "backup_sync", "automations",
    "fitness_backup", "fitness_ai", "fitness_debug" -> AuraColors.glowSettings
    else -> AuraColors.glowToday
}

/**
 * The page backdrop: one soft glow at the top that dies into the page colour, or the night scene on Sleep.
 * It fills the same scaffold slot as the upstream sky, and draws up behind the status bar so the glow has no edge.
 */
@Composable
fun AuraGlowBackdrop(fillHeight: Boolean = false) {
    val route = (LocalViewModelStoreOwner.current as? NavBackStackEntry)?.destination?.route
    if (route == "sleep" && auraDark) {
        AuraNightBackdrop()
        return
    }
    AuraGlow(glowFor(route), if (fillHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth().height(AuraMetrics.glowHeight))
}

/** The glow on its own, for screens that draw their own frame. */
@Composable
fun AuraGlow(tint: Color, modifier: Modifier = Modifier) {
    val statusBar = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
    val strength = if (auraDark) 0.62f else 0.16f
    Box(
        modifier
            .clearAndSetSemantics {}
            .drawBehind {
                val glow = AuraMetrics.glowHeight.toPx()
                drawRect(Palette.surfaceBase, topLeft = Offset(0f, -statusBar), size = Size(size.width, size.height + statusBar))
                drawRect(
                    brush = Brush.radialGradient(
                        0f to tint.copy(alpha = strength),
                        0.45f to tint.copy(alpha = strength * 0.36f),
                        1f to Color.Transparent,
                        center = Offset(size.width / 2f, -statusBar - glow * 0.18f),
                        radius = glow * 1.18f,
                    ),
                    topLeft = Offset(0f, -statusBar),
                    size = Size(size.width, glow + statusBar),
                )
            },
    )
}

/** Fixed star positions as fractions of the sky, so the field never flickers between frames. */
private val stars: List<Triple<Float, Float, Float>> = List(74) { i ->
    val x = ((i * 137 + 29) % 997) / 997f
    val y = ((i * 211 + 83) % 991) / 991f
    Triple(x, y * y, if (i % 11 == 0) 1.5f else if (i % 4 == 0) 1.0f else 0.65f)
}

/** The night behind the Sleep ring: a violet sky, a fixed star field and two ridges. */
@Composable
internal fun AuraNightBackdrop() {
    val statusBar = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
    Box(
        Modifier
            .fillMaxSize()
            .clearAndSetSemantics {}
            .drawBehind {
                val top = -statusBar
                val horizon = 292.dp.toPx()
                drawRect(Palette.surfaceBase, topLeft = Offset(0f, top), size = Size(size.width, size.height + statusBar))
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to AuraColors.nightTop, 0.72f to AuraColors.nightMid, 1f to AuraColors.hillFar,
                        startY = top, endY = horizon,
                    ),
                    topLeft = Offset(0f, top), size = Size(size.width, horizon - top),
                )
                for ((x, y, r) in stars) {
                    drawCircle(AuraColors.star.copy(alpha = 0.30f + 0.35f * (r / 1.5f)), r.dp.toPx(), Offset(x * size.width, top + y * (horizon - top) * 0.92f))
                }
                ridge(horizon * 0.62f, 16.dp.toPx(), 0.6f, AuraColors.hillFar, horizon)
                ridge(horizon * 0.86f, 12.dp.toPx(), 2.4f, AuraColors.hillNear, horizon * 1.35f)
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to AuraColors.hillNear, 1f to Palette.surfaceBase,
                        startY = horizon * 0.98f, endY = horizon * 2.0f,
                    ),
                    topLeft = Offset(0f, horizon * 0.98f), size = Size(size.width, horizon * 1.02f),
                )
            },
    )
}

/** One soft hill line across the page, filled down to [bottom]. */
private fun DrawScope.ridge(y: Float, height: Float, phase: Float, color: Color, bottom: Float) {
    val path = Path().apply {
        moveTo(0f, bottom)
        val steps = 48
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val wave = sin(t * PI * 2.1 + phase) * 0.6 + sin(t * PI * 5.3 + phase * 2) * 0.28 + sin(t * PI * 11 + phase) * 0.12
            lineTo(t * size.width, y - (wave * height).toFloat())
        }
        lineTo(size.width, bottom)
        close()
    }
    drawPath(path, color)
}

// MARK: - Icon tiles and pills

/** A rounded gradient tile with an icon: the look's way of naming a kind of thing. */
@Composable
fun AuraIconTile(
    icon: ImageVector,
    stops: List<Color>,
    modifier: Modifier = Modifier,
    size: Dp = AuraMetrics.tileIcon,
    glow: Boolean = false,
    iconTint: Color = Color.Unspecified,
) {
    val shape = RoundedCornerShape(size * 0.40f)
    // White reads on every coloured tile; the neutral one is pale on the light theme.
    val ink = if (iconTint != Color.Unspecified) iconTint else if (!auraDark && stops == AuraColors.tileNeutral) Palette.textSecondary else Color.White
    Box(
        modifier
            .size(size)
            .then(if (glow && auraDark) Modifier.shadow(10.dp, shape, clip = false, ambientColor = stops.last(), spotColor = stops.last()) else Modifier)
            .clip(shape)
            .background(rememberTileBrush(stops))
            .drawBehind {
                drawRoundRect(
                    brush = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.34f), Color.Transparent)),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.toPx() * 0.40f),
                    style = Stroke(1.dp.toPx()),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(size * 0.52f))
    }
}

/** A pill: icon tile, value over label, and an optional small ring for how far along it is. */
@Composable
fun AuraPill(
    icon: ImageVector,
    stops: List<Color>,
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    progressColor: Color = stops.last(),
    target: ClosedFloatingPointRange<Float>? = null,
    labelColor: Color = Palette.textSecondary,
    contentDescription: String = "$label, $value",
    onClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(AuraMetrics.pillRadius)
    Row(
        modifier
            .heightIn(min = AuraMetrics.pillHeight)
            .then(if (onClick != null) Modifier.liquidPress(interaction) else Modifier)
            .clip(shape)
            .background(Palette.surfaceRaised)
            .border(1.dp, Palette.textPrimary.copy(alpha = 0.05f), shape)
            .then(
                if (onClick != null) Modifier.clickable(interaction, indication = null, role = Role.Button, onClick = onClick) else Modifier,
            )
            .padding(start = 12.dp, end = 14.dp, top = 10.dp, bottom = 10.dp)
            .semantics(mergeDescendants = true) { this.contentDescription = contentDescription },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AuraIconTile(icon, stops, glow = true)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f).clearAndSetSemantics {}) {
            AutoSizeValue(value, style = NoopType.number(18f), color = Palette.textPrimary)
            AutoSizeValue(label, style = NoopType.subhead, color = labelColor, minScale = 0.75f)
        }
        if (progress != null) {
            Spacer(Modifier.width(6.dp))
            AuraMiniRing(progress, progressColor, target = target)
        }
    }
}

/** A small progress ring; [target] is drawn as a lighter stretch with a mark in its middle. */
@Composable
fun AuraMiniRing(
    progress: Float,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    stroke: Dp = 3.5.dp,
    target: ClosedFloatingPointRange<Float>? = null,
) {
    val track = Palette.textPrimary.copy(alpha = 0.13f)
    val mark = Palette.textPrimary
    Canvas(modifier.size(size)) {
        val w = stroke.toPx()
        val inset = w / 2f
        val arc = Size(this.size.width - w, this.size.height - w)
        drawArc(track, 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(w))
        if (target != null) {
            drawArc(track.copy(alpha = 0.42f), -90f + 360f * target.start, 360f * (target.endInclusive - target.start), false, Offset(inset, inset), arc, style = Stroke(w))
        }
        val p = progress.coerceIn(0f, 1f)
        if (p > 0f) drawArc(color, -90f, 360f * p, false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round))
        if (target != null) {
            val mid = (target.start + target.endInclusive) / 2f
            drawArc(mark, -90f + 360f * mid - 4f, 8f, false, Offset(inset, inset), arc, style = Stroke(w))
        }
    }
}

// MARK: - Chips, rows and labels

/** A selectable chip. */
@Composable
fun AuraChip(text: String, selected: Boolean, modifier: Modifier = Modifier, icon: ImageVector? = null, onClick: () -> Unit) {
    val shape = CircleShape
    val isOn = selected
    val ink = if (selected) Palette.accentHover else Palette.textSecondary
    Row(
        modifier
            .clip(shape)
            .background(if (selected) Palette.accentMuted else Palette.surfaceRaised)
            .border(1.dp, if (selected) Palette.accent.copy(alpha = 0.35f) else Palette.textPrimary.copy(alpha = 0.05f), shape)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp)
            .semantics { this.selected = isOn },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(16.dp))
        Text(text, style = NoopType.subhead.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), color = ink, maxLines = 1)
    }
}

/** A small status chip: a dot and a few words. */
@Composable
fun AuraTag(text: String, color: Color, modifier: Modifier = Modifier, dot: Boolean = false) {
    Row(
        modifier.clip(CircleShape).background(color.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (dot) Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Text(text, style = NoopType.footnote.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = color, maxLines = 1)
    }
}

/** A quiet section label over a card or a group. */
@Composable
fun AuraLabel(text: String, modifier: Modifier = Modifier, color: Color = Palette.textTertiary) {
    Text(text.uppercase(), style = NoopType.overline, color = color, modifier = modifier, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** The header line of a card: icon, tracked label, a note on the right and a chevron when it opens something. */
@Composable
fun AuraCardHeader(
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tint: Color = Palette.textTertiary,
    note: String? = null,
    chevron: Boolean = false,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(8.dp))
        }
        AuraLabel(label, Modifier.weight(1f), color = tint)
        if (note != null) Text(note, style = NoopType.subhead, color = Palette.textTertiary, maxLines = 1)
        trailing?.invoke(this)
        if (chevron) {
            Spacer(Modifier.width(4.dp))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        }
    }
}

/** A tappable card with the shared press motion. */
@Composable
fun AuraCard(
    modifier: Modifier = Modifier,
    tint: Color? = null,
    padding: Dp = 18.dp,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    content: @Composable () -> Unit,
) {
    if (onClick == null) {
        NoopCard(modifier = modifier, padding = padding, tint = tint, content = content)
    } else {
        val interaction = remember { MutableInteractionSource() }
        NoopCard(
            modifier = modifier
                .liquidPress(interaction)
                .clip(RoundedCornerShape(Metrics.cardRadius))
                .clickable(interaction, indication = null, onClickLabel = onClickLabel, role = Role.Button, onClick = onClick),
            padding = padding,
            tint = tint,
            content = content,
        )
    }
}

/** A label under a figure, for the small two- and three-up grids. */
@Composable
fun AuraFigure(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    color: Color = Palette.textPrimary,
    size: Float = 24f,
) {
    Column(modifier) {
        AutoSizeValue(value, style = AuraType.hero(size, 300), color = color)
        Text(label, style = NoopType.caption, color = Palette.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A round glass button for headers. */
@Composable
fun AuraRoundButton(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    tint: Color = Palette.textPrimary,
    badge: Int = 0,
    onClick: () -> Unit,
) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        val shape = RoundedCornerShape(size * 0.38f)
        Box(
            Modifier
                .size(size)
                .clip(shape)
                .background(Palette.textPrimary.copy(alpha = 0.06f))
                .border(1.dp, Palette.textPrimary.copy(alpha = 0.06f), shape)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { this.contentDescription = contentDescription },
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.48f))
        }
        if (badge > 0) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(0.dp).size(17.dp).clip(CircleShape).background(Palette.accent),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (badge > 9) "9+" else badge.toString(),
                    style = NoopType.number(10f, androidx.compose.ui.text.font.FontWeight.SemiBold),
                    color = AuraColors.ink,
                )
            }
        }
    }
}

/** The look's main button: a full-width pill. */
@Composable
fun AuraButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    fill: Color = Palette.accent,
    ink: Color = if (Palette.isLight) Color.White else AuraColors.ink,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .heightIn(min = 52.dp)
            .liquidPress(interaction)
            .clip(CircleShape)
            .background(if (enabled) fill else fill.copy(alpha = 0.35f))
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(9.dp))
        }
        Text(text, style = NoopType.headline, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The quiet version of [AuraButton]. */
@Composable
fun AuraQuietButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) =
    AuraButton(text, modifier, icon, fill = Palette.surfaceRaised, ink = Palette.textPrimary, enabled = enabled, onClick = onClick)

// MARK: - Geometry

/** The point on a circle at [degrees] (0 = 3 o'clock, clockwise). */
internal fun onCircle(center: Offset, radius: Float, degrees: Float): Offset {
    val rad = degrees * PI.toFloat() / 180f
    return Offset(center.x + radius * cos(rad), center.y + radius * sin(rad))
}
