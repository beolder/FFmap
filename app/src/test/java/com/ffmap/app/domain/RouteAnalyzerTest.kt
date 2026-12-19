package com.ffmap.app.domain

import com.ffmap.app.geo.RouteGeometry
import com.ffmap.app.model.LatLng
import com.ffmap.app.model.RouteMetrics
import com.ffmap.app.model.RouteOption
import com.ffmap.app.model.RouteProvider
import com.ffmap.app.model.RouteStep
import com.ffmap.app.model.SortMode
import com.ffmap.app.model.TrafficSegment
import com.ffmap.app.model.TrafficStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteAnalyzerTest {
    private fun straightPath(count: Int = 10): List<LatLng> =
        (0 until count).map { i -> LatLng(31.0 + i * 0.0002, 121.0) }

    private fun trafficStep(distance: Int, expressway: Boolean) = RouteStep(
        instruction = "继续直行",
        distanceMeters = distance,
        action = "turn",
        expressway = expressway,
    )

    private fun route(
        id: String,
        durationSec: Int,
        distanceMeters: Int = 1_000,
        trafficSeconds: Int = 0,
        easeScore: Int = 80,
        burden: Double = 0.0,
        knownTraffic: Boolean = true,
        expresswayMeters: Int = 0,
        steps: List<RouteStep> = emptyList(),
        segments: List<TrafficSegment> = emptyList(),
    ): RouteOption = RouteOption(
        id = id,
        provider = RouteProvider.AMAP,
        routeKey = id,
        durationSec = durationSec,
        distanceMeters = distanceMeters,
        path = straightPath(),
        trafficSegments = segments,
        steps = steps,
        hasRealTimeTraffic = segments.isNotEmpty(),
        metrics = RouteMetrics(
            easeScore = easeScore,
            trafficDelaySec = trafficSeconds,
            congestionBurden = burden,
            hasTrafficData = knownTraffic,
            expresswayMeters = expresswayMeters,
        ),
    )

    @Test
    fun congestionExposureLowersEaseScore() {
        val path = straightPath()
        val smooth = route(
            id = "smooth",
            durationSec = 600,
            segments = listOf(TrafficSegment(path, TrafficStatus.SMOOTH)),
        ).let { it.copy(trafficSegments = listOf(TrafficSegment(path, TrafficStatus.SMOOTH))) }
        val jammed = smooth.copy(
            id = "jammed",
            trafficSegments = listOf(TrafficSegment(path, TrafficStatus.CONGESTED)),
        )
        val smoothMetrics = RouteAnalyzer.computeMetrics(smooth)
        val jammedMetrics = RouteAnalyzer.computeMetrics(jammed)

        assertTrue(smoothMetrics.hasTrafficData)
        assertEquals(0.0, smoothMetrics.congestionBurden, 0.0001)
        assertTrue(jammedMetrics.hasTrafficData)
        assertEquals(1.0, jammedMetrics.congestionBurden, 0.01)
        assertEquals(99, smoothMetrics.easeScore)
        assertTrue(jammedMetrics.easeScore < smoothMetrics.easeScore)
        assertEquals(0.05 * RouteGeometry.pathLengthMeters(path), jammedMetrics.trafficDelaySec.toDouble(), 2.0)
    }

    @Test
    fun missingTrafficDataGetsUncertaintyPenalty() {
        val noTraffic = route(id = "no_traffic", durationSec = 600, knownTraffic = false)
            .copy(trafficLights = 5)
        val withTraffic = route(
            id = "traffic",
            durationSec = 600,
            segments = listOf(TrafficSegment(straightPath(), TrafficStatus.SMOOTH)),
        ).copy(trafficLights = 5)
        val unknownMetrics = RouteAnalyzer.computeMetrics(noTraffic)
        val knownMetrics = RouteAnalyzer.computeMetrics(withTraffic)
        assertFalse(unknownMetrics.hasTrafficData)
        assertEquals(5, knownMetrics.easeScore - unknownMetrics.easeScore)
    }

    @Test
    fun exitAndRejoinIsDetectedOnlyWithSubstantialSurfaceGap() {
        assertTrue(
            RouteAnalyzer.hasExitAndRejoin(
                listOf(
                    trafficStep(1000, true),
                    trafficStep(300, false),
                    trafficStep(300, false),
                    trafficStep(1000, true),
                )
            )
        )
        assertFalse(
            RouteAnalyzer.hasExitAndRejoin(
                listOf(
                    trafficStep(1000, true),
                    trafficStep(100, false),
                    trafficStep(1000, true),
                )
            )
        )
        assertFalse(
            RouteAnalyzer.hasExitAndRejoin(
                listOf(
                    trafficStep(1000, true),
                    trafficStep(800, false),
                )
            )
        )
        assertFalse(
            RouteAnalyzer.hasExitAndRejoin(
                listOf(
                    trafficStep(800, false),
                    trafficStep(1000, true),
                    trafficStep(800, false),
                )
            )
        )
    }

    private fun buildMetricsRoute(id: String, startOff: Double, seq: Int): RouteOption {
        // A straight route, 1 km, with a chosen traffic snapshot.
        val path = (0..20).map { i -> LatLng(31.0 + i * 0.00045, 121.0 + startOff) }
        val status = when (seq) {
            0 -> TrafficStatus.SMOOTH
            1 -> TrafficStatus.SLOW
            2 -> TrafficStatus.CONGESTED
            else -> TrafficStatus.SEVERE
        }
        return route(
            id = id,
            durationSec = 600 + seq * 60,
            segments = listOf(TrafficSegment(path, status)),
        ).copy(
            path = path,
            steps = listOf(RouteStep(instruction = "直行", distanceMeters = 1000, action = "turn", expressway = seq == 0)),
        )
    }

    @Test
    fun presentationMarksFastestAndLessCongestedRoutes() {
        val fastest = buildMetricsRoute("fastest", 0.0, 1).copy(durationSec = 600)
        val jammedFast = buildMetricsRoute("jammed", 0.02, 2).copy(durationSec = 650)
        val slowerClear = buildMetricsRoute("clear", 0.04, 0).copy(durationSec = 720)
        val sorted = RouteAnalyzer.sortForDisplay(listOf(jammedFast, slowerClear, fastest), SortMode.FASTEST)
        val enriched = RouteAnalyzer.enrich(listOf(fastest, jammedFast, slowerClear))
        val byId = enriched.associateBy { it.id }

        assertEquals("fastest", sorted.first().id)
        assertEquals("推荐路线", byId.getValue("fastest").title)
        assertTrue(byId.getValue("fastest").tags.contains("最快"))
        assertEquals("少拥堵路线", byId.getValue("clear").title)
        assertTrue(byId.getValue("clear").tags.any { it.startsWith("拥堵少") })
        assertTrue(byId.getValue("jammed").metrics.congestionBurden > byId.getValue("clear").metrics.congestionBurden)
        assertFalse(slowerClear.metrics.exitRejoin)
    }

    @Test
    fun sortModesOrderRoutesByTheirCriteria() {
        val a = route(id = "a", durationSec = 600, easeScore = 55, burden = 0.8)
        val b = route(id = "b", durationSec = 900, easeScore = 95, burden = 0.2)
        val c = route(id = "c", durationSec = 750, easeScore = 72, burden = 0.5)
        val routes = listOf(a, b, c)

        assertEquals(listOf("a", "c", "b"), RouteAnalyzer.sortForDisplay(routes, SortMode.FASTEST).map { it.id })
        assertEquals(listOf("b", "c", "a"), RouteAnalyzer.sortForDisplay(routes, SortMode.EASIEST).map { it.id })
        assertEquals(
            listOf("b", "c", "a"),
            RouteAnalyzer.sortForDisplay(routes, SortMode.LESS_CONGESTION).map { it.id },
        )
        assertTrue(RouteAnalyzer.canSortByCongestion(routes))
        assertFalse(
            RouteAnalyzer.canSortByCongestion(
                listOf(
                    route(id = "x", durationSec = 600, knownTraffic = false),
                    route(id = "y", durationSec = 700, knownTraffic = false),
                )
            )
        )
    }

    @Test
    fun lessCongestionSortFallsBackToDurationWithoutTrafficData() {
        val slowButClear = route(id = "slow", durationSec = 900, knownTraffic = false)
        val fast = route(id = "fast", durationSec = 600, knownTraffic = false)
        assertEquals(
            listOf("fast", "slow"),
            RouteAnalyzer.sortForDisplay(listOf(slowButClear, fast), SortMode.LESS_CONGESTION).map { it.id },
        )
    }

    @Test
    fun nextInstructionFollowsStepDistances() {
        val start = LatLng(31.0, 121.0)
        val end = LatLng(31.001, 121.0)
        val steps = listOf(
            RouteStep(instruction = "直行进入主路", distanceMeters = 50, action = "turn"),
            RouteStep(instruction = "右转进入辅路", distanceMeters = 60, action = "turn"),
        )
        val route = route(id = "steps", durationSec = 100, steps = steps).copy(path = listOf(start, end))

        val first = RouteAnalyzer.nextInstruction(route, progress = 0.25, arrived = false)
        assertEquals("直行进入主路", first.instruction)
        assertTrue(first.distanceToStepMeters in 20..30)

        val second = RouteAnalyzer.nextInstruction(route, progress = 0.75, arrived = false)
        assertEquals("右转进入辅路", second.instruction)
        assertTrue(second.distanceToStepMeters in 20..30)

        val arrived = RouteAnalyzer.nextInstruction(route, progress = 1.0, arrived = true)
        assertEquals("已到达目的地", arrived.instruction)
        assertEquals(0, arrived.distanceToStepMeters)
    }

    @Test
    fun departureStepDescribesTheRoadInsteadOfSayingDepart() {
        val start = LatLng(31.0, 121.0)
        val end = LatLng(31.001, 121.0)
        val steps = listOf(
            RouteStep(
                instruction = "从九江路出发",
                road = "九江路",
                distanceMeters = 90,
                action = "depart",
            ),
            RouteStep(instruction = "右转进入西藏中路", distanceMeters = 20, action = "turn"),
        )
        val route = route(id = "depart", durationSec = 100, steps = steps)
            .copy(path = listOf(start, end))
        val instruction = RouteAnalyzer.nextInstruction(route, progress = 0.1, arrived = false)
        assertEquals("沿九江路行驶", instruction.instruction)
        assertEquals("depart", instruction.action)
    }

    @Test
    fun navigationStateTracksProgressAndArrival() {
        val start = LatLng(31.0, 121.0)
        val end = LatLng(31.001, 121.0)
        val route = route(id = "nav", durationSec = 120).copy(path = listOf(start, end))

        val halfway = RouteAnalyzer.navigationState(route, LatLng(31.0005, 121.0), isSimulation = false)
        assertFalse(halfway.arrived)
        assertEquals(0.5, halfway.progress, 0.02)
        assertEquals(60.0, halfway.remainingDurationSec.toDouble(), 4.0)
        assertTrue(halfway.currentPoint.lat in 31.0004..31.0006)

        val arrived = RouteAnalyzer.navigationState(route, end, isSimulation = false)
        assertTrue(arrived.arrived)
        assertEquals(1.0, arrived.progress, 0.0001)
        assertEquals(0, arrived.remainingDurationSec)
        assertEquals(0, arrived.remainingDistanceMeters)
    }

    @Test
    fun mergeTrafficSegmentsJoinsTouchingSameStatus() {
        val a = LatLng(31.0, 121.0)
        val b = LatLng(31.001, 121.0)
        val c = LatLng(31.002, 121.0)
        val d = LatLng(31.003, 121.0)
        val merged = RouteAnalyzer.mergeTrafficSegments(
            listOf(
                TrafficSegment(listOf(a, b), TrafficStatus.SLOW),
                TrafficSegment(listOf(b, c), TrafficStatus.SLOW),
                TrafficSegment(listOf(c, d), TrafficStatus.CONGESTED),
            )
        )
        assertEquals(2, merged.size)
        assertEquals(listOf(a, b, c), merged[0].points)
        assertEquals(TrafficStatus.CONGESTED, merged[1].status)
    }
}
