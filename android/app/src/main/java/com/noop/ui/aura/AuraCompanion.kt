package com.noop.ui.aura

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.noop.ui.NoopType
import com.noop.ui.Palette
import com.noop.ui.rememberPoseStill
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/*
 * FORK: the Coach's face (docs/FORK_CHANGES.md, FC-013): a soft drop of light with two eyes that breathes and
 * blinks, and looks up while an answer is on its way. It says nothing the text beside it does not.
 */

@Composable
internal fun AuraCompanion(side: Dp, modifier: Modifier = Modifier, thinking: Boolean = false) {
    val still = rememberPoseStill()
    var t by remember { mutableFloatStateOf(0f) }
    val lid = remember { Animatable(1f) }
    LaunchedEffect(still) {
        if (still) return@LaunchedEffect
        val start = withFrameNanos { it }
        while (true) withFrameNanos { t = (it - start) / 1_000_000_000f }
    }
    LaunchedEffect(still) {
        while (!still) {
            delay(BLINK_EVERY_MS)
            lid.animateTo(0.12f, tween(70))
            lid.animateTo(1f, tween(110))
        }
    }
    Canvas(modifier.size(side).clearAndSetSemantics {}) {
        val c = center + Offset(0f, sin(t * 1.3f) * size.height * 0.012f)
        val glow = size.minDimension * 0.5f
        drawCircle(
            Brush.radialGradient(listOf(AuraColors.companion.copy(alpha = 0.34f), Color.Transparent), center = c, radius = glow), glow, c,
        )
        // A circle whose edge swells and falls a little, slowly, in three places.
        val r = size.minDimension * 0.33f
        val body = Path()
        for (i in 0..BODY_POINTS) {
            val a = i * 2f * PI.toFloat() / BODY_POINTS
            val k = r * (1f + 0.035f * sin(3f * a + t * 0.9f) + 0.02f * cos(2f * a - t * 0.6f))
            val x = c.x + cos(a) * k * 1.06f
            val y = c.y + sin(a) * k * 0.98f
            if (i == 0) body.moveTo(x, y) else body.lineTo(x, y)
        }
        body.close()
        drawPath(body, Brush.verticalGradient(listOf(AuraColors.companionTop, AuraColors.companion, AuraColors.companionDeep), c.y - r, c.y + r))
        drawPath(body, Brush.radialGradient(listOf(Color.White.copy(alpha = 0.38f), Color.Transparent), center = c - Offset(r * 0.35f, r * 0.55f), radius = r * 0.9f))
        val w = r * 0.20f
        val h = r * 0.46f * lid.value
        val look = if (thinking) Offset(sin(t * 1.7f) * r * 0.08f, -r * 0.20f) else Offset(sin(t * 0.5f) * r * 0.04f, -r * 0.04f)
        for (s in listOf(-1f, 1f)) {
            val eye = c + look + Offset(s * r * 0.31f, 0f)
            drawRoundRect(Color.White, eye - Offset(w / 2, h / 2), Size(w, h), CornerRadius(w / 2))
        }
    }
}

private const val BODY_POINTS = 72
private const val BLINK_EVERY_MS = 4_200L

/** The companion over a title and a line of text, at the top of the Coach's first screens. */
@Composable
internal fun AuraCompanionHero(title: String, body: String) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AuraCompanion(176.dp)
        Text(title, style = AuraType.title(27f), color = Palette.textPrimary, textAlign = TextAlign.Center)
        Text(body, style = NoopType.subhead, color = Palette.textSecondary, textAlign = TextAlign.Center)
    }
}
