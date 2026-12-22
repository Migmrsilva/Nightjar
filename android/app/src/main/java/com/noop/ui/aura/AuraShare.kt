package com.noop.ui.aura

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Picture
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.draw
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.noop.R
import com.noop.data.WorkoutRow
import com.noop.ui.NoopType
import com.noop.ui.Palette
import com.noop.ui.WorkoutEditing
import com.noop.ui.durationText
import com.noop.ui.sportIcon
import com.noop.ui.uiString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import fitness.ui.R as FitR

/*
 * FORK: a picture of a day or a session to share (docs/FORK_CHANGES.md, FC-013). It is drawn on the phone and only
 * leaves it through the share sheet the user opens. Every figure is handed in as text already on screen.
 */

/** What goes on the card. [rings] are the three scores of a day; a session has figures and maybe a route. */
internal data class ShareContent(
    val name: String,
    val title: String,
    val subtitle: String,
    val rings: List<AuraScore> = emptyList(),
    val figures: List<Pair<String, String>> = emptyList(),
    val route: MapRoute? = null,
    val tint: Color,
    /** A session's sport, shown when there is no route to draw. */
    val sport: String? = null,
)

private enum class ShareLook(val label: Int, val ink: Color) {
    AURA(FitR.string.aura_look_aura, Color.White),
    NIGHT(FitR.string.aura_look_night, Color.White),
    LIGHT(FitR.string.aura_look_light, AuraColors.ink),
    CLEAR(FitR.string.aura_look_clear, Color.White),
}

private enum class ShareLayout(val label: Int) {
    NESTED(FitR.string.aura_layout_nested), DIALS(FitR.string.aura_layout_dials), NUMBERS(FitR.string.aura_layout_numbers)
}

private enum class ShareShape(val label: Int, val height: Dp) {
    STORY(FitR.string.aura_shape_story, 640.dp), POST(FitR.string.aura_shape_post, 360.dp)
}

/** A day's card: the scores the hero shows, and the night under them. */
@Composable
internal fun dayShare(date: LocalDate, scores: List<AuraScore>, night: NightReading?): ShareContent = ShareContent(
    name = date.toString(),
    title = date.format(DateTimeFormatter.ofPattern("EEEE", Locale.getDefault())),
    subtitle = date.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault())),
    rings = scores,
    figures = listOfNotNull(night?.let { stringResource(FitR.string.aura_sleep) to durationText(it.asleepMin.toDouble()) }),
    tint = AuraColors.glowToday,
)

@Composable
internal fun sessionShare(row: WorkoutRow, figures: List<Pair<String, String>>, route: MapRoute?): ShareContent = ShareContent(
    name = "session-${row.startTs}",
    title = WorkoutEditing.displaySport(row.sport),
    subtitle = sessionWhen(row),
    figures = figures,
    route = route,
    tint = AuraColors.glowFitness,
    sport = row.sport,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AuraShareSheet(content: ShareContent, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picture = remember { Picture() }
    var look by rememberSaveable { mutableStateOf(ShareLook.AURA) }
    var layout by rememberSaveable { mutableStateOf(ShareLayout.NESTED) }
    var shape by rememberSaveable { mutableStateOf(ShareShape.STORY) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Palette.surfaceBase) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 18.dp).padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val frame = RoundedCornerShape(22.dp)
            Box(
                Modifier
                    .width(if (shape == ShareShape.STORY) 236.dp else 310.dp)
                    .clip(frame)
                    .then(if (look == ShareLook.CLEAR) Modifier.background(Palette.surfaceInset) else Modifier)
                    .border(1.dp, Palette.textPrimary.copy(alpha = 0.08f), frame),
            ) { ShareCard(content, look, layout, shape, picture) }
            if (content.rings.isNotEmpty()) {
                AuraSegmented(ShareLayout.entries.map { it to stringResource(it.label) }, layout) { layout = it }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareLook.entries.forEach { AuraChip(stringResource(it.label), selected = look == it) { look = it } }
            }
            AuraSegmented(ShareShape.entries.map { it to stringResource(it.label) }, shape) { shape = it }
            AuraButton(stringResource(FitR.string.aura_share), Modifier.fillMaxWidth(), icon = Icons.Filled.IosShare) {
                scope.launch { share(context, picture, content.name) }
            }
            Text(stringResource(FitR.string.aura_share_note), style = NoopType.footnote, color = Palette.textTertiary, textAlign = TextAlign.Center)
        }
    }
}

/**
 * The card, always laid out 360 dp wide and scaled to the preview, so what is shared is what is shown at any
 * screen size and font setting. Every frame is also recorded in [picture], which is replayed large when shared.
 */
@Composable
private fun ShareCard(content: ShareContent, look: ShareLook, layout: ShareLayout, shape: ShareShape, picture: Picture) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().drawWithCache {
            onDrawWithContent {
                val canvas = androidx.compose.ui.graphics.Canvas(picture.beginRecording(size.width.toInt(), size.height.toInt()))
                draw(this, layoutDirection, canvas, size) { this@onDrawWithContent.drawContent() }
                picture.endRecording()
                drawIntoCanvas { it.nativeCanvas.drawPicture(picture) }
            }
        },
    ) {
        val base = LocalDensity.current
        val k = maxWidth / 360.dp
        val ink = look.ink
        CompositionLocalProvider(LocalDensity provides Density(base.density * k, 1f)) {
            Box(Modifier.requiredSize(360.dp, shape.height).shareGround(look, content.tint)) {
                Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = if (shape == ShareShape.STORY) 48.dp else 22.dp)) {
                    Text(content.title, style = AuraType.title(if (shape == ShareShape.STORY) 32f else 24f), color = ink)
                    Text(content.subtitle, style = NoopType.subhead, color = ink.copy(alpha = 0.62f))
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        when {
                            content.rings.isNotEmpty() -> when (layout) {
                                ShareLayout.NESTED -> NestedRings(content.rings, ink, if (shape == ShareShape.STORY) 264.dp else 176.dp)
                                ShareLayout.DIALS -> Dials(content.rings, ink)
                                ShareLayout.NUMBERS -> Numbers(content.rings.map { it.label to (it.value?.plus(it.unit.orEmpty()) ?: "–") }, ink, content.rings.map { it.flat }, shape)
                            }
                            content.route != null -> RouteDrawing(content.route)
                            content.sport != null -> SportMark(content, ink, if (shape == ShareShape.STORY) 96.dp else 58.dp)
                            else -> Unit
                        }
                    }
                    if (content.rings.isNotEmpty() && layout == ShareLayout.NESTED) {
                        Row(Modifier.fillMaxWidth()) {
                            content.rings.forEach { s ->
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(s.flat))
                                        Spacer(Modifier.width(6.dp))
                                        Text(s.label, style = NoopType.caption, color = ink.copy(alpha = 0.62f))
                                    }
                                    Text(s.value?.plus(s.unit.orEmpty()) ?: "–", style = AuraType.hero(26f), color = ink)
                                }
                            }
                        }
                        Spacer(Modifier.height(if (shape == ShareShape.STORY) 18.dp else 8.dp))
                    }
                    if (shape == ShareShape.STORY || content.rings.isEmpty()) {
                        content.figures.drop(if (content.sport != null && content.route == null) 1 else 0).take(if (shape == ShareShape.POST) 3 else 6).chunked(3).forEach { line ->
                            Row(Modifier.fillMaxWidth()) {
                                line.forEach { (label, value) ->
                                    Column(Modifier.weight(1f)) {
                                        Text(value, style = AuraType.hero(22f), color = ink, maxLines = 1)
                                        Text(label, style = NoopType.caption, color = ink.copy(alpha = 0.62f), maxLines = 1)
                                    }
                                }
                                repeat(3 - line.size) { Spacer(Modifier.weight(1f)) }
                            }
                            Spacer(Modifier.height(14.dp))
                        }
                    }
                    Text(uiString(R.string.app_name).uppercase(), style = NoopType.overline.copy(letterSpacing = 3.sp), color = ink.copy(alpha = 0.5f))
                }
            }
        }
    }
}

private fun Modifier.shareGround(look: ShareLook, tint: Color): Modifier = when (look) {
    ShareLook.AURA -> background(Brush.verticalGradient(0f to tint, 0.55f to androidx.compose.ui.graphics.lerp(tint, AuraColors.ink, 0.78f), 1f to AuraColors.ink))
    ShareLook.NIGHT -> background(Brush.verticalGradient(listOf(AuraColors.nightTop, AuraColors.nightMid, AuraColors.hillNear)))
    ShareLook.LIGHT -> background(Brush.verticalGradient(listOf(Color.White, AuraColors.shareLight)))
    ShareLook.CLEAR -> this
}

@Composable
private fun NestedRings(scores: List<AuraScore>, ink: Color, side: Dp) {
    val lead = scores.first()
    Box(Modifier.size(side), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.minDimension * 0.070f
            scores.forEachIndexed { i, s ->
                val inset = w / 2f + i * w * 1.45f
                val box = Size(size.width - inset * 2, size.height - inset * 2)
                drawArc(ink.copy(alpha = 0.10f), 0f, 360f, false, Offset(inset, inset), box, style = Stroke(w))
                if (s.value != null && s.fraction > 0f) {
                    drawArc(s.flat, -90f, 360f * s.fraction.coerceIn(0f, 1f), false, Offset(inset, inset), box, style = Stroke(w, cap = StrokeCap.Round))
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(lead.value?.plus(lead.unit.orEmpty()) ?: "–", style = AuraType.hero(side.value * 0.18f, 300), color = ink)
            Text(lead.label, style = NoopType.caption, color = ink.copy(alpha = 0.62f))
        }
    }
}

@Composable
private fun Dials(scores: List<AuraScore>, ink: Color) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        scores.forEach { s ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(90.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val w = size.minDimension * 0.09f
                        val box = Size(size.width - w, size.height - w)
                        drawArc(ink.copy(alpha = 0.10f), DIAL_START, DIAL_SWEEP, false, Offset(w / 2, w / 2), box, style = Stroke(w, cap = StrokeCap.Round))
                        if (s.value != null && s.fraction > 0f) {
                            drawArc(s.flat, DIAL_START, DIAL_SWEEP * s.fraction.coerceIn(0f, 1f), false, Offset(w / 2, w / 2), box, style = Stroke(w, cap = StrokeCap.Round))
                        }
                    }
                    Text(s.value?.plus(s.unit.orEmpty()) ?: "–", style = AuraType.hero(24f, 400), color = ink)
                }
                Text(s.label, style = NoopType.subhead, color = ink.copy(alpha = 0.7f))
            }
        }
    }
}

@Composable
private fun Numbers(values: List<Pair<String, String>>, ink: Color, colors: List<Color>, shape: ShareShape) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (shape == ShareShape.STORY) 18.dp else 4.dp)) {
        values.forEachIndexed { i, (label, value) ->
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, style = AuraType.hero(if (shape == ShareShape.STORY) 78f else 44f, 200), color = ink, modifier = Modifier.weight(1f))
                Text(label, style = AuraType.title(if (shape == ShareShape.STORY) 20f else 16f), color = colors[i], modifier = Modifier.padding(bottom = if (shape == ShareShape.STORY) 18.dp else 9.dp))
            }
        }
    }
}

/** The sport in its light over the length of the session, for one that has no route. */
@Composable
private fun SportMark(content: ShareContent, ink: Color, side: Dp) {
    val kind = TrainingLog.kind(content.sport.orEmpty())
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        AuraIconTile(sportIcon(content.sport.orEmpty()), kind.tile(), size = side, glow = true, iconTint = kind.tileInk())
        content.figures.firstOrNull()?.let { (label, value) ->
            Spacer(Modifier.height(side * 0.16f))
            Text(value, style = AuraType.hero(side.value * 0.68f, 200), color = ink)
            Text(label, style = NoopType.subhead, color = ink.copy(alpha = 0.62f))
        }
    }
}

/** The route's shape alone: no map under it and no place names. */
@Composable
private fun RouteDrawing(route: MapRoute) {
    Canvas(Modifier.fillMaxSize().padding(vertical = 14.dp)) {
        val pts = RouteMap.project(listOf(route), size.width, size.height, 14.dp.toPx()).first()
        val path = Path().apply {
            moveTo(pts.first().first, pts.first().second)
            pts.drop(1).forEach { (x, y) -> lineTo(x, y) }
        }
        fun stroke(w: Float) = Stroke(w.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(path, AuraColors.route.copy(alpha = 0.14f), style = stroke(16f))
        drawPath(path, AuraColors.route.copy(alpha = 0.30f), style = stroke(8f))
        drawPath(path, AuraColors.route, style = stroke(3.5f))
    }
}

/** Replays the recording 1080 pixels wide, writes it to the app's cache and opens the system share sheet. */
private suspend fun share(context: Context, picture: Picture, name: String) {
    runCatching {
        val k = 1080f / picture.width
        val bitmap = Bitmap.createBitmap(1080, (picture.height * k).roundToInt(), Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(bitmap).apply { scale(k, k) }.drawPicture(picture)
        val file = withContext(Dispatchers.IO) {
            File(File(context.cacheDir, "recaps").apply { mkdirs() }, "noop-$name.png").also { f -> f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, null))
    }.onFailure { Toast.makeText(context, context.getString(FitR.string.aura_share_failed), Toast.LENGTH_LONG).show() }
}
