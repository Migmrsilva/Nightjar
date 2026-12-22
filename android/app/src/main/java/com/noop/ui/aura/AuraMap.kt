package com.noop.ui.aura

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.data.WorkoutRow
import com.noop.ui.AppViewModel
import com.noop.ui.NoopType
import com.noop.ui.Palette
import com.noop.ui.UnitFormatter
import com.noop.ui.UnitPrefs
import com.noop.ui.WorkoutDetailSheet
import com.noop.ui.durationText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import fitness.ui.R as FitR

private enum class MapSpan { MONTH, YEAR, ALL }

/**
 * FORK: every route the app has, lit up on one dark canvas (docs/FORK_CHANGES.md, FC-013). There are no map tiles
 * on purpose: fetching them would tell a map service where the user trains.
 */
@Composable
internal fun AuraMapScreen(viewModel: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    LaunchedEffect(Unit) { viewModel.loadWorkouts() }
    val rows by viewModel.workouts.collectAsStateWithLifecycle()
    val routes by produceState<List<MapRoute>?>(null, rows) { value = withContext(Dispatchers.Default) { RouteMap.routes(rows) } }
    var filter by rememberSaveable { mutableStateOf(MapFilter.ALL) }
    var span by rememberSaveable { mutableStateOf(MapSpan.ALL) }
    var placeAt by rememberSaveable { mutableIntStateOf(0) }
    var open by remember { mutableStateOf<WorkoutRow?>(null) }

    val all = routes.orEmpty()
    val shown = remember(all, filter, span, today) {
        all.filter { r ->
            val day = TrainingLog.dayOf(r.row, zone)
            (filter == MapFilter.ALL || RouteMap.filterOf(r.row.sport) == filter) && when (span) {
                MapSpan.ALL -> true
                MapSpan.YEAR -> day.year == today.year
                MapSpan.MONTH -> !day.isBefore(today.minusDays(29))
            }
        }
    }
    val places = remember(shown) { RouteMap.places(shown) }
    val place = places.getOrNull(placeAt) ?: places.firstOrNull()

    AuraPage(stringResource(FitR.string.aura_map_title), onBack) {
        if (routes != null && all.isEmpty()) {
            AuraCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(vertical = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    AuraIconTile(Icons.Filled.Map, AuraColors.tileMeal, size = 58.dp, glow = true)
                    Spacer(Modifier.height(14.dp))
                    Text(stringResource(FitR.string.aura_map_empty), style = NoopType.title2, color = Palette.textPrimary, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(FitR.string.aura_map_empty_body), style = NoopType.subhead, color = Palette.textSecondary, textAlign = TextAlign.Center)
                }
            }
            return@AuraPage
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MapFilter.entries.forEach { f ->
                if (f == MapFilter.ALL || all.any { RouteMap.filterOf(it.row.sport) == f }) {
                    AuraChip(
                        stringResource(
                            when (f) {
                                MapFilter.ALL -> FitR.string.aura_map_all
                                MapFilter.RUN -> FitR.string.aura_map_run
                                MapFilter.RIDE -> FitR.string.aura_map_ride
                                MapFilter.WALK -> FitR.string.aura_map_walk
                            },
                        ),
                        selected = filter == f,
                    ) { filter = f; placeAt = 0 }
                }
            }
        }
        AuraSegmented(
            listOf(
                MapSpan.MONTH to stringResource(FitR.string.aura_span_month),
                MapSpan.YEAR to stringResource(FitR.string.aura_span_year),
                MapSpan.ALL to stringResource(FitR.string.aura_span_all),
            ),
            span,
        ) { span = it; placeAt = 0 }
        if (places.size > 1) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                places.forEachIndexed { i, p ->
                    AuraChip(pluralStringResource(FitR.plurals.aura_map_place, p.routes.size, i + 1, p.routes.size), selected = p === place) { placeAt = i }
                }
            }
        }
        RoutesCanvas(place?.routes.orEmpty())
        Row(Modifier.fillMaxWidth()) {
            val mine = place?.routes.orEmpty().map { it.row }
            AuraFigure(mine.size.toString(), stringResource(FitR.string.aura_map_routes), Modifier.weight(1f))
            AuraFigure(UnitFormatter.distanceFromMeters(mine.sumOf { it.distanceM ?: 0.0 }, UnitPrefs.distanceSystem(context)), stringResource(FitR.string.aura_map_distance), Modifier.weight(1f))
            AuraFigure(durationText(TrainingLog.minutes(mine).toDouble()), stringResource(FitR.string.aura_map_time), Modifier.weight(1f))
        }
        Text(stringResource(FitR.string.aura_map_private), style = NoopType.footnote, color = Palette.textTertiary)
        place?.routes.orEmpty().take(20).forEach { r -> AuraSessionRow(r.row) { open = r.row } }
    }
    open?.let { row -> WorkoutDetailSheet(vm = viewModel, row = row, onDismiss = { open = null }) }
}

/** The routes at one scale. Pinch to zoom, drag to move once zoomed, double tap to go back. */
@Composable
internal fun RoutesCanvas(routes: List<MapRoute>, modifier: Modifier = Modifier) {
    var zoom by remember(routes) { mutableFloatStateOf(1f) }
    var pan by remember(routes) { mutableStateOf(Offset.Zero) }
    val shape = RoundedCornerShape(26.dp)
    val line = AuraColors.route
    val grid = AuraColors.mapGrid
    val said = pluralStringResource(FitR.plurals.aura_map_said, routes.size, routes.size)
    Box(
        modifier
            .fillMaxWidth()
            .height(430.dp)
            .clip(shape)
            .background(AuraColors.mapGround)
            .border(1.dp, Palette.textPrimary.copy(alpha = 0.06f), shape)
            .semantics { contentDescription = said }
            .pointerInput(routes) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        // One finger on the whole map scrolls the page; the map takes two, or one once zoomed in.
                        if (event.changes.count { it.pressed } < 2 && zoom == 1f) continue
                        val centroid = event.calculateCentroid(useCurrent = false)
                        if (centroid == Offset.Unspecified) continue
                        val next = (zoom * event.calculateZoom()).coerceIn(1f, 24f)
                        // The point between the fingers stays under them.
                        val middle = Offset(size.width / 2f, size.height / 2f)
                        pan = (pan - (centroid - middle)) * (next / zoom) + (centroid - middle) + event.calculatePan()
                        zoom = next
                        if (zoom == 1f) pan = Offset.Zero
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(routes) { detectTapGestures(onDoubleTap = { zoom = 1f; pan = Offset.Zero }) }
            .drawWithCache {
                val paths = RouteMap.project(routes, size.width, size.height, 34.dp.toPx()).map { pts ->
                    Path().apply {
                        moveTo(pts.first().first, pts.first().second)
                        pts.drop(1).forEach { (x, y) -> lineTo(x, y) }
                    }
                }
                val cell = 34.dp.toPx()
                onDrawBehind {
                    var x = cell
                    while (x < size.width) { drawLine(grid, Offset(x, 0f), Offset(x, size.height)); x += cell }
                    var y = cell
                    while (y < size.height) { drawLine(grid, Offset(0f, y), Offset(size.width, y)); y += cell }
                    withTransform({ translate(pan.x, pan.y); scale(zoom, zoom) }) {
                        // Wide and faint first, then the bright core; roads used often add up and burn brighter.
                        fun stroke(w: Float) = Stroke(w.dp.toPx() / zoom, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        paths.forEach { drawPath(it, line.copy(alpha = 0.10f), style = stroke(10f)) }
                        paths.forEach { drawPath(it, line.copy(alpha = 0.22f), style = stroke(4.5f)) }
                        paths.forEach { drawPath(it, line.copy(alpha = 0.85f), style = stroke(1.6f)) }
                    }
                }
            },
    )
}
