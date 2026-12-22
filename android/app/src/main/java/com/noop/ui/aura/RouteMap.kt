package com.noop.ui.aura

import com.noop.analytics.RouteMath
import com.noop.analytics.RouteMath.LatLng
import com.noop.data.WorkoutRow
import kotlin.math.cos

/** A session with its decoded GPS track. */
internal data class MapRoute(val row: WorkoutRow, val points: List<LatLng>)

/** Routes that start near each other, so one trip abroad never shrinks home to a dot. */
internal data class MapPlace(val routes: List<MapRoute>)

internal enum class MapFilter { ALL, RUN, RIDE, WALK }

/** FORK: every recorded route on one canvas (docs/FORK_CHANGES.md, FC-013). Nothing is sent to a map service. */
internal object RouteMap {
    private const val PLACE_METERS = 40_000.0

    fun filterOf(sport: String): MapFilter {
        val s = sport.lowercase()
        return when {
            "run" in s || "jog" in s -> MapFilter.RUN
            "cycl" in s || "bik" in s || "ride" in s || "spin" in s -> MapFilter.RIDE
            "walk" in s || "hik" in s -> MapFilter.WALK
            else -> MapFilter.ALL
        }
    }

    /** Sessions with a readable track of at least two points; a damaged one is skipped. */
    fun routes(rows: List<WorkoutRow>): List<MapRoute> = rows.mapNotNull { row ->
        val line = row.routePolyline?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val points = runCatching { RouteMath.decode(line) }.getOrNull().orEmpty()
        if (points.size < 2) null else MapRoute(row, points)
    }

    /** Grouped by where they start, the place with the most routes first. */
    fun places(routes: List<MapRoute>): List<MapPlace> {
        val groups = ArrayList<MutableList<MapRoute>>()
        routes.sortedByDescending { it.row.startTs }.forEach { r ->
            val near = groups.firstOrNull { RouteMath.haversineMeters(it.first().points.first(), r.points.first()) <= PLACE_METERS }
            if (near != null) near += r else groups += mutableListOf(r)
        }
        return groups.sortedByDescending { it.size }.map { MapPlace(it) }
    }

    /** All routes in one frame at one scale, so their real positions to each other stay true. Origin top left. */
    fun project(routes: List<MapRoute>, width: Float, height: Float, pad: Float): List<List<Pair<Float, Float>>> {
        val all = routes.flatMap { it.points }
        if (all.isEmpty()) return emptyList()
        val kx = cos(Math.toRadians((all.minOf { it.lat } + all.maxOf { it.lat }) / 2.0))
        val minX = all.minOf { it.lon * kx }
        val maxX = all.maxOf { it.lon * kx }
        val minY = all.minOf { it.lat }
        val maxY = all.maxOf { it.lat }
        val spanX = (maxX - minX).coerceAtLeast(1e-9)
        val spanY = (maxY - minY).coerceAtLeast(1e-9)
        val scale = minOf((width - 2 * pad) / spanX, (height - 2 * pad) / spanY)
        val offX = (width - spanX * scale) / 2
        val offY = (height - spanY * scale) / 2
        return routes.map { r -> r.points.map { p -> (offX + (p.lon * kx - minX) * scale).toFloat() to (offY + (maxY - p.lat) * scale).toFloat() } }
    }
}
