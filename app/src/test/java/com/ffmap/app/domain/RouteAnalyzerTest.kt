package com.ffmap.app.domain

import com.ffmap.app.geo.RouteGeometry
import com.ffmap.app.model.HazardSource
import com.ffmap.app.model.HazardType
import com.ffmap.app.model.LatLng
import com.ffmap.app.model.RouteHazard
import com.ffmap.app.model.RouteMetrics
import com.ffmap.app.model.RouteOption
import com.ffmap.app.model.RouteProvider
import com.ffmap.app.model.RouteStep
import com.ffmap.app.model.SortMode
import com.ffmap.app.model.TrafficSegment
import com.ffmap.app.model.TrafficStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteAnalyzerTest {
    private fun straightPath(count: Int = 10): List<LatLng> =
        (0 until count).map { i -> LatLng(31.0 + i * 0.0002, 121.0) }

    private fun pathOfMeters(meters: Double): List<LatLng> =
        (0..20).map { i -> LatLng(31.0 + (meters * i / 20.0) / 111_320.0, 121.0) }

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

    private fun hazardRoute(
        steps: List<RouteStep>,
        meters: Double,
        segments: List<TrafficSegment> = emptyList(),
    ): RouteOption = route(
        id = "hazard",
        durationSec = 600,
        distanceMeters = meters.toInt(),
        steps = steps,
        segments = segments,
        knownTraffic = segments.isNotEmpty(),
    ).copy(
        path = pathOfMeters(meters),
        hasRealTimeTraffic = segments.isNotEmpty(),
    )

    @Test
    fun rightMergeIsDetectedFromOnRampAndMergeSteps() {
        val steps = listOf(
            RouteStep("从A出发", road = "A", distanceMeters = 200, action = "depart", maneuverAtStart = true),
            RouteStep("驶入匝道", distanceMeters = 100, action = "on ramp", modifier = "straight", maneuverAtStart = true),
            RouteStep(
                "汇入南北高架路",
                road = "南北高架路",
                distanceMeters = 800,
                action = "merge",
                modifier = "slight left",
                expressway = true,
                maneuverAtStart = true,
            ),
            RouteStep("到达目的地", distanceMeters = 0, action = "arrive", maneuverAtStart = true),
        )
        val hazards = RouteAnalyzer.buildHazards(hazardRoute(steps, 1100.0))

        assertEquals(1, hazards.size)
        val hazard = hazards.first()
        assertEquals(HazardType.RIGHT_MERGE, hazard.type)
        assertEquals("右侧匝道汇入", hazard.title)
        assertEquals("汇入南北高架路", hazard.instruction)
        assertEquals("南北高架路", hazard.road)
        assertEquals(300.0, hazard.distanceAlongMeters, 2.0)
        assertEquals(900, hazard.leadDistanceMeters)
        assertFalse(hazard.crowded)
        assertTrue(hazard.needsEarlyWarning)
        assertEquals(HazardSource.COMPUTED, hazard.source)
    }

    @Test
    fun explicitlyLeftSidedRampIsNotMarkedAsRightMerge() {
        val steps = listOf(
            RouteStep("从A出发", distanceMeters = 200, action = "depart", maneuverAtStart = true),
            RouteStep(
                "靠左驶入匝道",
                distanceMeters = 100,
                action = "on ramp",
                modifier = "left",
                maneuverAtStart = true,
            ),
            RouteStep("汇入南北高架路", distanceMeters = 800, action = "merge", maneuverAtStart = true),
            RouteStep("到达目的地", distanceMeters = 0, action = "arrive", maneuverAtStart = true),
        )
        assertTrue(RouteAnalyzer.buildHazards(hazardRoute(steps, 1100.0)).isEmpty())
    }

    @Test
    fun turnHazardsRequireLaneChangeDifficultyEvidence() {
        val plainSteps = listOf(
            RouteStep("从A出发", road = "A", distanceMeters = 100, action = "depart", maneuverAtStart = true),
            RouteStep(
                "左转进入B",
                road = "B",
                distanceMeters = 200,
                action = "turn",
                modifier = "left",
                maneuverAtStart = true,
            ),
            RouteStep("到达目的地", distanceMeters = 0, action = "arrive", maneuverAtStart = true),
        )
        val plainRoute = hazardRoute(plainSteps, 300.0)
        assertTrue(RouteAnalyzer.buildHazards(plainRoute).isEmpty())

        val multiLaneSteps = plainSteps.mapIndexed { index, step ->
            if (index == 0) step.copy(laneCount = 3) else step
        }
        val multiLaneHazards = RouteAnalyzer.buildHazards(hazardRoute(multiLaneSteps, 300.0))
        assertEquals(1, multiLaneHazards.size)
        assertEquals(HazardType.LEFT_TURN, multiLaneHazards.first().type)
        assertEquals(3, multiLaneHazards.first().laneCount)
        assertEquals(850, multiLaneHazards.first().leadDistanceMeters)
        assertFalse(multiLaneHazards.first().crowded)

        val jammed = hazardRoute(
            plainSteps,
            300.0,
            segments = listOf(TrafficSegment(pathOfMeters(300.0), TrafficStatus.CONGESTED)),
        )
        val jammedHazards = RouteAnalyzer.buildHazards(jammed)
        assertEquals(1, jammedHazards.size)
        assertEquals(HazardType.LEFT_TURN, jammedHazards.first().type)
        assertTrue(jammedHazards.first().crowded)
        assertEquals(850, jammedHazards.first().leadDistanceMeters)
    }

    @Test
    fun amapTurnHazardIsPlacedAtTheEndOfItsStep() {
        val steps = listOf(
            RouteStep("沿A行驶", road = "A", distanceMeters = 100, action = "直行"),
            RouteStep("左转进入B", road = "B", distanceMeters = 200, action = "左转"),
            RouteStep("沿B行驶", road = "B", distanceMeters = 50, action = "直行"),
            RouteStep("到达目的地", distanceMeters = 1, action = "arrive"),
        )
        val jammed = hazardRoute(
            steps,
            351.0,
            segments = listOf(TrafficSegment(pathOfMeters(351.0), TrafficStatus.CONGESTED)),
        )
        val hazards = RouteAnalyzer.buildHazards(jammed)
        assertEquals(1, hazards.size)
        assertEquals(HazardType.LEFT_TURN, hazards.first().type)
        assertEquals(300.0, hazards.first().distanceAlongMeters, 2.0)
        assertTrue(hazards.first().crowded)
    }

    @Test
    fun amapMergeHazardUsesTheEndOfTheMergeStep() {
        val steps = listOf(
            RouteStep("沿A行驶", road = "A", distanceMeters = 100, action = "直行"),
            RouteStep("驶入匝道", distanceMeters = 100, action = "直行"),
            RouteStep("汇入主路", road = "主路", distanceMeters = 300, action = "直行"),
            RouteStep("沿主路行驶", road = "主路", distanceMeters = 120, action = "直行"),
            RouteStep("到达目的地", distanceMeters = 1, action = "arrive"),
        )
        val jammed = hazardRoute(
            steps,
            621.0,
            segments = listOf(TrafficSegment(pathOfMeters(621.0), TrafficStatus.CONGESTED)),
        )
        val hazards = RouteAnalyzer.buildHazards(jammed)
        assertEquals(1, hazards.size)
        assertEquals(HazardType.RIGHT_MERGE, hazards.first().type)
        assertEquals(500.0, hazards.first().distanceAlongMeters, 2.0)
        assertEquals("主路", hazards.first().road)
    }

    @Test
    fun startManoeuvreGuidanceAnnouncesTheNextStep() {
        val steps = listOf(
            RouteStep("从A出发", road = "A", distanceMeters = 100, action = "depart", maneuverAtStart = true),
            RouteStep(
                "右转进入B",
                road = "B",
                distanceMeters = 200,
                action = "turn",
                modifier = "right",
                maneuverAtStart = true,
            ),
            RouteStep("到达目的地", distanceMeters = 0, action = "arrive", maneuverAtStart = true),
        )
        val route = hazardRoute(steps, 300.0)

        val approachingTurn = RouteAnalyzer.nextInstruction(route, progress = 0.1, arrived = false)
        assertEquals("右转进入B", approachingTurn.instruction)
        assertEquals("right", approachingTurn.modifier)
        assertTrue(approachingTurn.distanceToStepMeters in 68..73)

        val approachingArrival = RouteAnalyzer.nextInstruction(route, progress = 0.5, arrived = false)
        assertEquals("到达目的地", approachingArrival.instruction)
        assertTrue(approachingArrival.distanceToStepMeters in 147..153)
    }

    @Test
    fun hazardAlertOnlyAppearsInsideItsLeadDistance() {
        val path = pathOfMeters(1000.0)
        val hazard = RouteHazard(
            id = "turn",
            type = HazardType.LEFT_TURN,
            distanceAlongMeters = 500.0,
            fraction = 0.5,
            point = RouteGeometry.pointAtFraction(path, 0.5),
            title = "左转进入B",
            laneHint = "提前靠左变道",
            leadDistanceMeters = 900,
            crowded = true,
            needsEarlyWarning = true,
            source = HazardSource.COMPUTED,
        )
        val route = hazardRoute(emptyList(), 1000.0).copy(hazards = listOf(hazard))

        val alert = RouteAnalyzer.nextHazardAlert(route, progress = 0.0, arrived = false)
        assertTrue(alert != null)
        assertEquals(500, alert!!.remainingMeters)
        assertNull(RouteAnalyzer.nextHazardAlert(route, progress = 0.6, arrived = false))
        assertNull(RouteAnalyzer.nextHazardAlert(route, progress = 0.0, arrived = true))
    }
}
