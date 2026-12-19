package com.ffmap.app.domain

import com.ffmap.app.geo.RouteGeometry
import com.ffmap.app.model.LatLng
import com.ffmap.app.model.NavigationInstruction
import com.ffmap.app.model.NavigationState
import com.ffmap.app.model.RouteMetrics
import com.ffmap.app.model.RouteOption
import com.ffmap.app.model.RouteStep
import com.ffmap.app.model.SortMode
import com.ffmap.app.model.TrafficSegment
import com.ffmap.app.model.TrafficStatus
import com.ffmap.app.util.Formatters
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure route scoring and presentation logic.
 *
 * The "ease score" is a transparent heuristic (0-100), not a safety rating:
 *  - congestion exposure and estimated delay (up to 42 points, only when the
 *    provider supplied traffic data),
 *  - complex manoeuvres beyond eight (up to 20),
 *  - U-turns (up to 10),
 *  - traffic lights (up to 8).
 *
 * Routes from OSRM have no traffic data and receive a fixed 5-point
 * data-uncertainty deduction instead. All formulas are covered by unit tests.
 */
object RouteAnalyzer {
    private val expresswayRegex = Regex("高速|高架|快速路|快速干道|中环路|外环路|绕城")

    fun enrich(routes: List<RouteOption>): List<RouteOption> {
        if (routes.isEmpty()) return routes
        val withMetrics = routes.map { route ->
            route.copy(metrics = computeMetrics(route))
        }
        val fastest = withMetrics.minByOrNull { it.durationSec }
            ?: return withMetrics
        val fastestMetrics = fastest.metrics
        val trafficRoutes = withMetrics.filter { it.metrics.hasTrafficData }
        val leastBurdened = trafficRoutes.minWithOrNull(
            compareBy<RouteOption> { it.metrics.congestionBurden }.thenBy { it.durationSec }
        )
        val easiest = withMetrics.sortedWith(
            compareByDescending<RouteOption> { it.metrics.easeScore }.thenBy { it.durationSec }
        ).firstOrNull()
        val shortest = withMetrics.minByOrNull { it.distanceMeters }
        val maxExpresswayMeters = withMetrics.maxOf { it.metrics.expresswayMeters }

        return withMetrics.map { route ->
            val metrics = route.metrics
            val isFastest = route.id == fastest.id
            val isEasiest = route.id == easiest?.id
            val isShortest = route.id == shortest?.id
            val isLeastBurdened = leastBurdened?.id == route.id
            val title = route.titleOverride?.takeIf { it.isNotBlank() } ?: when {
                isFastest -> "推荐路线"
                metrics.exitRejoin -> "下高架绕行"
                isLeastBurdened -> "少拥堵路线"
                isEasiest -> "好走路线"
                isShortest -> "距离最短"
                else -> "备选路线"
            }

            val tags = buildList {
                if (isFastest) add("最快")
                if (isLeastBurdened && !isFastest && metrics.hasTrafficData &&
                    fastestMetrics.hasTrafficData && fastestMetrics.congestionBurden > 0.005
                ) {
                    val reduction = 1.0 - metrics.congestionBurden / fastestMetrics.congestionBurden
                    if (reduction >= 0.10) {
                        add("拥堵少 ${(reduction * 100).roundToInt()}%")
                    }
                }
                if (isEasiest) add("最好走 ${metrics.easeScore}")
                if (metrics.exitRejoin) add("下高架再上高架")

                // Compare with the most elevated/express-heavy candidate so
                // that the fastest route can also advertise an early exit.
                val savedExpressway = maxExpresswayMeters - metrics.expresswayMeters
                when {
                    metrics.expresswayMeters > 600 && savedExpressway > 600 ->
                        add("少走高架 ${Formatters.kilometres(savedExpressway)}")
                    metrics.expresswayMeters == 0 && route.distanceMeters > 0 ->
                        add("全程地面")
                    route.distanceMeters > 0 && metrics.expresswayMeters >= route.distanceMeters * 0.55 ->
                        add("以高架为主")
                }
                if (isShortest && !isFastest) add("距离最短")
                if (metrics.hasTrafficData && metrics.trafficDelaySec >= 60) {
                    add("拥堵约 ${max(1, (metrics.trafficDelaySec / 60.0).roundToInt())} 分钟")
                }
                if (route.tollYuan > 0.5) add("过路费 ¥${Formatters.toll(route.tollYuan)}")
            }.distinct().take(6)

            route.copy(title = title, tags = tags)
        }
    }

    fun computeMetrics(route: RouteOption): RouteMetrics {
        val pathMeters = RouteGeometry.pathLengthMeters(route.path)
        var knownMeters = 0.0
        var weightedMeters = 0.0
        var slowMeters = 0.0
        var congestedMeters = 0.0
        var severeMeters = 0.0
        var delaySec = 0.0

        for (segment in route.trafficSegments) {
            if (segment.status == TrafficStatus.UNKNOWN) continue
            val meters = RouteGeometry.pathLengthMeters(segment.points)
            if (meters <= 0.0) continue
            knownMeters += meters
            when (segment.status) {
                TrafficStatus.SLOW -> {
                    slowMeters += meters
                    weightedMeters += meters * 0.40
                    delaySec += meters * 0.015
                }
                TrafficStatus.CONGESTED -> {
                    congestedMeters += meters
                    weightedMeters += meters * 1.00
                    delaySec += meters * 0.050
                }
                TrafficStatus.SEVERE -> {
                    severeMeters += meters
                    weightedMeters += meters * 1.75
                    delaySec += meters * 0.100
                }
                else -> Unit
            }
        }

        val hasTrafficData = knownMeters > 0.0
        val burden = if (hasTrafficData) weightedMeters / knownMeters else 0.0

        var expresswayMeters = 0.0
        var turns = 0
        var uturns = 0
        for (step in route.steps) {
            if (isExpressway(step)) expresswayMeters += step.distanceMeters
            when (stepComplexity(step)) {
                StepComplexity.UTURN -> uturns++
                StepComplexity.TURN -> turns++
                StepComplexity.NONE -> Unit
            }
        }
        // Some providers omit per-step expressway labels; use geometry-level data
        // only when no step was classified, never invent a value.
        val exitRejoin = hasExitAndRejoin(route.steps)
        val lights = route.trafficLights

        val congestionPenalty = if (hasTrafficData) {
            min(42.0, burden * 80.0 + (delaySec / 60.0) * 1.2 + if (exitRejoin) 2.0 else 0.0)
        } else {
            5.0
        }
        val turnPenalty = min(20.0, max(0, turns - 8) * 1.2)
        val uturnPenalty = min(10.0, uturns * 4.0)
        val lightPenalty = min(8.0, lights * 0.6)
        val ease = (100.0 - congestionPenalty - turnPenalty - uturnPenalty - lightPenalty)
            .roundToInt()
            .coerceIn(20, 99)

        return RouteMetrics(
            easeScore = ease,
            trafficDelaySec = delaySec.roundToInt(),
            congestionBurden = burden,
            slowMeters = slowMeters.roundToInt(),
            congestedMeters = congestedMeters.roundToInt(),
            severeMeters = severeMeters.roundToInt(),
            expresswayMeters = expresswayMeters.roundToInt(),
            turns = turns,
            uturns = uturns,
            exitRejoin = exitRejoin,
            hasTrafficData = hasTrafficData,
            trafficLights = lights,
        )
    }

    fun sortForDisplay(routes: List<RouteOption>, mode: SortMode): List<RouteOption> {
        if (routes.size < 2) return routes
        val hasTraffic = routes.any { it.metrics.hasTrafficData }
        return when (mode) {
            SortMode.FASTEST -> routes.sortedWith(
                compareBy<RouteOption> { it.durationSec }.thenBy { it.distanceMeters }
            )
            SortMode.EASIEST -> routes.sortedWith(
                compareByDescending<RouteOption> { it.metrics.easeScore }
                    .thenBy { it.durationSec }
            )
            SortMode.LESS_CONGESTION -> if (!hasTraffic) {
                routes.sortedBy { it.durationSec }
            } else {
                routes.sortedWith(
                    compareBy<RouteOption> { it.metrics.congestionBurden }
                        .thenBy { it.durationSec }
                )
            }
        }
    }

    fun canSortByCongestion(routes: List<RouteOption>): Boolean =
        routes.any { it.metrics.hasTrafficData }

    /**
     * Merges adjacent traffic segments with the same status when their
     * endpoints touch. Providers often emit many tiny segments.
     */
    fun mergeTrafficSegments(segments: List<TrafficSegment>): List<TrafficSegment> {
        if (segments.isEmpty()) return segments
        val result = mutableListOf<TrafficSegment>()
        for (segment in segments) {
            if (segment.points.size < 2) continue
            val last = result.lastOrNull()
            if (last != null && last.status == segment.status && last.points.last() == segment.points.first()) {
                val merged = last.points + segment.points.drop(1)
                result[result.lastIndex] = last.copy(points = merged)
            } else {
                result.add(segment)
            }
        }
        return result
    }

    fun navigationState(
        route: RouteOption,
        point: LatLng,
        isSimulation: Boolean,
        arrivedHint: Boolean = false,
        updatedAtMillis: Long = System.currentTimeMillis(),
    ): NavigationState {
        val projection = RouteGeometry.project(point, route.path)
        val progress = projection.fraction
        val arrived = arrivedHint || (projection.totalMeters > 0 &&
            projection.distanceAlongMeters >= projection.totalMeters - 15.0 &&
            projection.distanceToPathMeters < 80.0)
        val remainingFraction = (1.0 - progress).coerceIn(0.0, 1.0)
        val heading = RouteGeometry.headingAtMeters(route.path, projection.distanceAlongMeters)
        return NavigationState(
            routeId = route.id,
            progress = if (arrived) 1.0 else progress,
            currentPoint = if (arrived) route.path.lastOrNull() ?: point else projection.projected,
            headingDegrees = heading,
            remainingDistanceMeters = if (arrived) 0 else (projection.totalMeters * remainingFraction).roundToInt(),
            remainingDurationSec = if (arrived) 0 else (route.durationSec * remainingFraction).roundToInt(),
            isSimulation = isSimulation,
            arrived = arrived,
            updatedAtMillis = updatedAtMillis,
        )
    }

    fun nextInstruction(
        route: RouteOption,
        progress: Double,
        arrived: Boolean,
    ): NavigationInstruction {
        if (arrived) {
            return NavigationInstruction("已到达目的地", "", 0, "arrive", null)
        }
        val steps = route.steps.filter { it.instruction.isNotBlank() || it.distanceMeters > 0 }
        if (steps.isEmpty()) {
            return NavigationInstruction("沿当前路线前往目的地", "", 0, "straight", null)
        }
        val traveled = RouteGeometry.pathLengthMeters(route.path) * progress.coerceIn(0.0, 1.0)
        var cumulative = 0.0
        for (step in steps) {
            cumulative += step.distanceMeters
            if (traveled < cumulative - 0.5) {
                val instruction = if (step.action.equals("depart", ignoreCase = true)) {
                    // "出发" is not an upcoming manoeuvre; describe the road
                    // that is being travelled until the next turn.
                    if (step.road.isNotBlank()) "沿${step.road}行驶" else "沿当前道路行驶"
                } else {
                    step.instruction.ifBlank { "继续直行" }
                }
                return NavigationInstruction(
                    instruction = instruction,
                    road = step.road,
                    distanceToStepMeters = ceil(cumulative - traveled).toInt().coerceAtLeast(1),
                    action = step.action,
                    modifier = step.modifier,
                )
            }
        }
        return NavigationInstruction(
            instruction = "即将到达目的地",
            road = "",
            distanceToStepMeters = (RouteGeometry.pathLengthMeters(route.path) - traveled).toInt().coerceAtLeast(1),
            action = "arrive",
            modifier = null,
        )
    }

    fun isExpressway(step: RouteStep): Boolean {
        if (step.expressway) return true
        return expresswayRegex.containsMatchIn(step.road)
    }

    private enum class StepComplexity { NONE, TURN, UTURN }

    private fun stepComplexity(step: RouteStep): StepComplexity {
        val action = step.action.lowercase().trim()
        val modifier = step.modifier?.lowercase().orEmpty()
        if (action == "arrive" || action == "depart" || action == "到达" || action == "出发" ||
            action.contains("到达") || action.contains("出发")
        ) {
            return StepComplexity.NONE
        }
        if (action.contains("掉头") || action.contains("uturn") || modifier == "uturn") {
            return StepComplexity.UTURN
        }
        if (action.contains("转") && !action.contains("直行") && !action.contains("转弯直")) {
            return StepComplexity.TURN
        }
        val complexTypes = setOf(
            "turn", "end of road", "fork", "merge", "on ramp", "off ramp",
            "roundabout", "exit roundabout", "roundabout turn",
        )
        if (action in complexTypes) return StepComplexity.TURN
        return StepComplexity.NONE
    }

    /**
     * True when the route uses an elevated/express road, spends at least
     * 500 m off it, and then returns to an elevated/express road.
     */
    fun hasExitAndRejoin(steps: List<RouteStep>): Boolean {
        var seenExpressway = false
        var gapMeters = 0
        var leftExpressway = false
        var maxGap = 0
        for (step in steps) {
            if (isExpressway(step)) {
                if (seenExpressway && leftExpressway) {
                    maxGap = max(maxGap, gapMeters)
                }
                seenExpressway = true
                leftExpressway = false
                gapMeters = 0
            } else if (seenExpressway) {
                leftExpressway = true
                gapMeters += step.distanceMeters
            }
        }
        return maxGap >= 500
    }
}
