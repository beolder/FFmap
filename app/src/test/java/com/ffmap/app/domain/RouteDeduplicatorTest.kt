package com.ffmap.app.domain

import com.ffmap.app.model.LatLng
import com.ffmap.app.model.RouteOption
import com.ffmap.app.model.RouteProvider
import com.ffmap.app.model.TrafficSegment
import com.ffmap.app.model.TrafficStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteDeduplicatorTest {
    private fun path(offsetLng: Double): List<LatLng> =
        (0..20).map { i -> LatLng(31.0 + i * 0.0004, 121.0 + offsetLng) }

    private fun route(
        id: String,
        offsetLng: Double,
        hasTraffic: Boolean = false,
        durationSec: Int = 600,
    ): RouteOption {
        val points = path(offsetLng)
        return RouteOption(
            id = id,
            provider = RouteProvider.AMAP,
            routeKey = id,
            durationSec = durationSec,
            distanceMeters = 1000,
            path = points,
            trafficSegments = if (hasTraffic) {
                listOf(TrafficSegment(points, TrafficStatus.SMOOTH))
            } else {
                emptyList()
            },
            hasRealTimeTraffic = hasTraffic,
        )
    }

    @Test
    fun identicalPathsAreDeduplicated() {
        val result = RouteDeduplicator.dedupe(
            listOf(
                route("a", 0.0),
                route("b", 0.0),
                route("c", 0.0, durationSec = 700),
            )
        )
        assertEquals(1, result.size)
        assertEquals(600, result.first().durationSec)
    }

    @Test
    fun trafficRichDuplicateWins() {
        val result = RouteDeduplicator.dedupe(
            listOf(
                route("plain", 0.0, hasTraffic = false),
                route("traffic", 0.0, hasTraffic = true),
            )
        )
        assertEquals(1, result.size)
        assertEquals("traffic", result.first().id)
    }

    @Test
    fun parallelRoadsWithinEightyMetresCountAsDuplicate() {
        // ~0.0005 degrees of longitude at latitude 31 is about 48 m.
        val a = route("a", 0.0)
        val b = route("b", 0.0005)
        assertTrue(RouteDeduplicator.isSameRoute(a, b))
    }

    @Test
    fun meaningfullyDifferentDetourIsKept() {
        val direct = route("direct", 0.0)
        val detourPoints = direct.path.map { p -> LatLng(p.lat, p.lng + 0.006) }
        val detour = direct.copy(
            id = "detour",
            routeKey = "detour",
            path = detourPoints,
        )
        assertFalse(RouteDeduplicator.isSameRoute(direct, detour))
        assertEquals(2, RouteDeduplicator.dedupe(listOf(direct, detour)).size)
    }

    @Test
    fun routesWithVeryDifferentLengthsAreNotDuplicates() {
        val direct = route("direct", 0.0)
        val longer = route("longer", 0.003, durationSec = 800)
        assertFalse(RouteDeduplicator.isSameRoute(direct, longer))
    }
}
