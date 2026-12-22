package com.noop.ui.aura

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.noop.ui.NoopType
import com.noop.ui.Palette
import com.noop.ui.rememberPoseStill
import kotlin.math.roundToInt

/** Where the dial starts (lower left) and how far it runs: three quarters of a circle, open at the bottom. */
internal const val DIAL_START = 135f
internal const val DIAL_SWEEP = 270f

private enum class Breath(val label: Int, val ms: Int, val scale: Float) {
    IN(fitness.ui.R.string.aura_breath_in, 4_000, 1.045f),
    HOLD(fitness.ui.R.string.aura_breath_hold, 3_000, 1.045f),
    OUT(fitness.ui.R.string.aura_breath_out, 5_000, 0.945f),
}

/**
 * Today's centrepiece: a glowing orb that breathes at a calm pace inside a tick dial. The dial's lit part is
 * [progress] in [dialColor]; the orb carries the breathing word, never a score. It stands still under Reduce
 * Motion, Quiet motion and battery saver.
 */
@Composable
fun AuraOrb(
    progress: Float?,
    dialColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = AuraMetrics.heroDial,
    onClick: () -> Unit,
) {
    val still = rememberPoseStill()
    var phase by remember { mutableStateOf<Breath?>(null) }
    val scale = remember { Animatable(1f) }
    LaunchedEffect(still) {
        if (still) {
            phase = null
            scale.snapTo(1f)
            return@LaunchedEffect
        }
        while (true) {
            for (b in Breath.entries) {
                phase = b
                scale.animateTo(b.scale, tween(b.ms, easing = FastOutSlowInEasing))
                // Holding is an animation to the value it already has, which returns at once.
                if (b == Breath.HOLD) kotlinx.coroutines.delay(b.ms.toLong())
            }
        }
    }
    val sweep = rememberSweep((progress ?: 0f).coerceIn(0f, 1f))
    val label = stringResource(fitness.ui.R.string.aura_orb_open_breathe)
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        val track = Palette.textPrimary.copy(alpha = 0.16f)
        val halo = lerp(AuraColors.orbLight, AuraColors.tileRecovery.last(), 0.35f)
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
            ticks(sweep.value, track, dialColor)
            halo(halo, track)
        }
        Canvas(
            Modifier
                .fillMaxSize()
                .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
                .clearAndSetSemantics {},
        ) { orb(this.size.minDimension * 0.285f) }
        Box(
            Modifier
                .size(size * 0.60f)
                .clip(CircleShape)
                .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(phase, label = "breath", modifier = Modifier.clearAndSetSemantics {}) { p ->
                Text(
                    stringResource(p?.label ?: fitness.ui.R.string.aura_breath_idle).uppercase(),
                    style = NoopType.overline.copy(fontSize = 13.sp, letterSpacing = 3.2.sp, fontWeight = FontWeight.SemiBold),
                    color = Color.White.copy(alpha = 0.92f),
                )
            }
        }
    }
}

/** The dial: a mark every few degrees, a longer one every fifth, lit up to [progress]. */
private fun DrawScope.ticks(progress: Float, track: Color, lit: Color) {
    val count = 60
    val outer = size.minDimension / 2f - 2f
    val short = size.minDimension * 0.020f
    val long = size.minDimension * 0.036f
    val on = if (progress <= 0f) -1 else (progress * count).roundToInt()
    for (i in 0..count) {
        val deg = DIAL_START + DIAL_SWEEP * i / count
        val major = i % 5 == 0
        val color = if (i <= on) lit.copy(alpha = if (major) 1f else 0.72f) else track.copy(alpha = if (major) track.alpha * 1.6f else track.alpha)
        drawLine(
            color,
            onCircle(center, outer - if (major) long else short, deg),
            onCircle(center, outer, deg),
            strokeWidth = size.minDimension * if (major) 0.0058f else 0.0042f,
            cap = StrokeCap.Round,
        )
    }
}

/** The thin circle around the orb, with a crescent of light resting on its lower left. */
private fun DrawScope.halo(light: Color, track: Color) {
    val r = size.minDimension * 0.385f
    val box = Size(r * 2, r * 2)
    val at = Offset(center.x - r, center.y - r)
    drawCircle(track.copy(alpha = track.alpha * 0.55f), r, style = Stroke(size.minDimension * 0.003f))
    val brush = Brush.sweepGradient(
        0.20f to Color.Transparent, 0.36f to light.copy(alpha = 0.85f), 0.52f to Color.Transparent, center = center,
    )
    drawArc(brush, 72f, 116f, false, at, box, alpha = 0.22f, style = Stroke(size.minDimension * 0.034f, cap = StrokeCap.Round))
    drawArc(brush, 72f, 116f, false, at, box, style = Stroke(size.minDimension * 0.010f, cap = StrokeCap.Round))
}

/** A lit sphere: bright upper left, deep lower right, blue light around it. */
private fun DrawScope.orb(r: Float) {
    drawCircle(
        Brush.radialGradient(
            0f to AuraColors.orbMid.copy(alpha = 0.55f), 0.5f to AuraColors.orbMid.copy(alpha = 0.20f), 1f to Color.Transparent,
            center = center, radius = r * 1.72f,
        ),
        r * 1.72f,
    )
    drawCircle(
        Brush.radialGradient(
            0f to AuraColors.orbCore, 0.30f to AuraColors.orbLight, 0.68f to AuraColors.orbMid, 1f to AuraColors.orbDeep,
            center = Offset(center.x - r * 0.42f, center.y - r * 0.50f), radius = r * 1.85f,
        ),
        r,
    )
    // Light coming back from below right, and a soft rim.
    drawCircle(
        Brush.radialGradient(
            listOf(AuraColors.orbLight.copy(alpha = 0.34f), Color.Transparent),
            center = Offset(center.x + r * 0.45f, center.y + r * 0.62f), radius = r * 0.72f,
        ),
        r,
    )
    drawCircle(
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.Transparent), center.y - r, center.y + r * 0.4f),
        r - 1f, style = Stroke(r * 0.018f),
    )
}
