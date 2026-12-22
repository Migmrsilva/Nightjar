package com.noop.ui.aura

import com.noop.analytics.RouteMath
import com.noop.analytics.RouteMath.LatLng
import com.noop.data.WorkoutRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class RouteMapTest {
    private fun row(start: Long, vararg points: LatLng, line: String = RouteMath.encode(points.toList())) =
        WorkoutRow("d", start, start + 1800, "Running", "gpx", routePolyline = line)

    private val home = LatLng(51.50, -0.12)
    private fun near(lat: Double, lon: Double) = LatLng(home.lat + lat, home.lon + lon)

    @Test
    fun aTripAbroadIsItsOwnPlace() {
        val routes = RouteMap.routes(
            listOf(
                row(100, home, near(0.01, 0.0)), row(200, near(0.02, 0.02), near(0.03, 0.02)),
                row(300, LatLng(48.20, 16.37), LatLng(48.21, 16.37)), row(400, line = ""), row(500, line = "~~~"),
            ),
        )
        assertEquals(3, routes.size)
        val places = RouteMap.places(routes)
        assertEquals(listOf(2, 1), places.map { it.routes.size })
    }

    /** One scale for every route: a street 1 km north and a street 1 km east come out equally long. */
    @Test
    fun projectionKeepsShapeAndStaysInside() {
        val north = row(1, home, near(0.009, 0.0))
        val east = row(2, home, near(0.0, 0.009 / Math.cos(Math.toRadians(home.lat))))
        val out = RouteMap.project(RouteMap.routes(listOf(north, east)), 400f, 900f, 20f)
        fun length(p: List<Pair<Float, Float>>) = hypot(p.last().first - p.first().first, p.last().second - p.first().second)
        assertEquals(length(out[0]), length(out[1]), 1.5f)
        assertEquals(out[0].first(), out[1].first())
        assertTrue(out[0].last().second < out[0].first().second)
        out.flatten().forEach { (x, y) -> assertTrue(x in 19.9f..380.1f && y in 19.9f..880.1f) }
    }

    @Test
    fun sportsFindTheirChip() {
        assertEquals(MapFilter.RUN, RouteMap.filterOf("Trail Running"))
        assertEquals(MapFilter.RIDE, RouteMap.filterOf("Cycling"))
        assertEquals(MapFilter.WALK, RouteMap.filterOf("Hiking"))
        assertEquals(MapFilter.ALL, RouteMap.filterOf("Rowing"))
    }
}
