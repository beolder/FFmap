package com.ffmap.app.domain

import com.ffmap.app.geo.RouteGeometry
import com.ffmap.app.model.HazardAlert
import com.ffmap.app.model.HazardSource
import com.ffmap.app.model.HazardType
import com.ffmap.app.model.LatLng
import com.ffmap.app.model.NavigationInstruction
import com.ffmap.app.model.NavigationState
import com.ffmap.app.model.RouteHazard
import com.ffmap.app.model.RouteMetrics
import com.ffmap.app.model.RouteOption
import com.ffmap.app.model.RouteStep
import com.ffmap.app.model.SortMode
import com.ffmap.app.model.TrafficSegment
import com.ffmap.app.model.TrafficStatus
import com.ffmap.app.util.Formatters
import kotlin.math.abs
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
            route.copy(
                metrics = computeMetrics(route),
                hazards = buildHazards(route),
            )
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
            val mergeHazardCount = route.hazards.count { it.type == HazardType.RIGHT_MERGE }
            val turnHazardCount = route.hazards.count {
                it.type == HazardType.LEFT_TURN || it.type == HazardType.RIGHT_TURN
            }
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
                if (mergeHazardCount > 0) add("右侧汇入 $mergeHazardCount")
                if (turnHazardCount > 0) add("提前变道 $turnHazardCount")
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
            }.distinct().take(7)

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

    private data class TrafficBand(
        val startMeters: Double,
        val endMeters: Double,
        val status: TrafficStatus,
    )

    private data class StepSpan(
        val index: Int,
        val step: RouteStep,
        val startMeters: Double,
        val endMeters: Double,
    )

    /**
     * Finds lane-change hazards from route steps and optional curated demo
     * annotations.
     *
     * All on-ramp/merge steps are treated as right-side merges by default
     * (right-hand traffic), unless the instruction explicitly says a left-side
     * ramp. U-turn and ordinary lane-keeping steps are ignored. Turns are only
     * marked when there is evidence of lane-change difficulty: a crowded
     * approach, three or more lanes, or partial lane guidance.
     */
    fun buildHazards(route: RouteOption): List<RouteHazard> {
        val path = route.path
        if (path.size < 2) return route.curatedHazards
        val pathLength = RouteGeometry.pathLengthMeters(path)
        if (pathLength <= 0.0) return route.curatedHazards
        val spans = stepSpans(route.steps, pathLength)
        val bands = trafficBands(route)
        val mergeHazards = mutableListOf<RouteHazard>()
        val turnHazards = mutableListOf<RouteHazard>()
        val mergeStepsHandled = mutableSetOf<Int>()

        for (span in spans) {
            val step = span.step
            if (step.distanceMeters <= 0) continue

            if (isOnRampStep(step)) {
                val nextSpan = spans.getOrNull(span.index + 1)
                val mergeNextSpan = nextSpan?.takeIf { isMergeStep(it.step) }
                if (mergeNextSpan != null) mergeStepsHandled += mergeNextSpan.index
                if (isExplicitLeftSideRamp(step)) continue
                // OSRM performs the merge at the start of the next step;
                // AMap performs it at the end of its merge step.
                val hazardDistance = if (mergeNextSpan != null && !step.maneuverAtStart) {
                    mergeNextSpan.endMeters
                } else {
                    span.endMeters
                }
                if (hazardDistance <= 3.0 || hazardDistance >= pathLength - 3.0) continue
                val infoStep = mergeNextSpan?.step ?: step
                val laneCount = step.laneCount ?: mergeNextSpan?.step?.laneCount
                val limited = step.limitedLaneGuidance ||
                    mergeNextSpan?.step?.limitedLaneGuidance == true
                val crowded = isCrowdedNear(bands, hazardDistance)
                mergeHazards += createHazard(
                    id = "merge_${span.index}",
                    type = HazardType.RIGHT_MERGE,
                    distanceMeters = hazardDistance,
                    pathLength = pathLength,
                    path = path,
                    title = HazardRules.title(HazardType.RIGHT_MERGE),
                    instruction = infoStep.instruction,
                    road = infoStep.road,
                    laneCount = laneCount,
                    crowded = crowded,
                    limited = limited,
                )
                continue
            }

            if (isMergeStep(step)) {
                if (span.index in mergeStepsHandled) continue
                val previous = spans.getOrNull(span.index - 1)?.step
                // An on-ramp step immediately before this merge has already
                // produced the hazard (or was explicitly left-sided).
                if (previous != null && isOnRampStep(previous)) continue
                if (isExplicitLeftSideRamp(step)) continue
                val hazardDistance = if (step.maneuverAtStart) span.startMeters else span.endMeters
                if (hazardDistance <= 3.0 || hazardDistance >= pathLength - 3.0) continue
                val crowded = isCrowdedNear(bands, hazardDistance)
                mergeHazards += createHazard(
                    id = "merge_${span.index}",
                    type = HazardType.RIGHT_MERGE,
                    distanceMeters = hazardDistance,
                    pathLength = pathLength,
                    path = path,
                    title = HazardRules.title(HazardType.RIGHT_MERGE),
                    instruction = step.instruction,
                    road = step.road,
                    laneCount = step.laneCount,
                    crowded = crowded,
                    limited = step.limitedLaneGuidance,
                )
                continue
            }

            val type = turnDirection(step) ?: continue
            val approach = if (step.maneuverAtStart) {
                spans.getOrNull(span.index - 1)?.step
            } else {
                step
            }
            val laneCount = approach?.laneCount
            val limited = approach?.limitedLaneGuidance == true
            val hazardDistance = if (step.maneuverAtStart) span.startMeters else span.endMeters
            if (hazardDistance <= 5.0 || hazardDistance >= pathLength - 5.0) continue
            val crowded = isCrowdedNear(bands, hazardDistance)
            if (!HazardRules.needsEarlyWarning(type, crowded, laneCount, limited)) continue
            turnHazards += createHazard(
                id = "turn_${span.index}_${type.name.lowercase()}",
                type = type,
                distanceMeters = hazardDistance,
                pathLength = pathLength,
                path = path,
                title = HazardRules.title(type),
                instruction = step.instruction,
                road = step.road,
                laneCount = laneCount,
                crowded = crowded,
                limited = limited,
            )
        }

        val computed = (mergeRightMergeHazards(mergeHazards) + turnHazards)
            .sortedBy { it.distanceAlongMeters }
        val curated = route.curatedHazards.map { hazard ->
            val distance = hazard.distanceAlongMeters.coerceIn(0.0, pathLength)
            val crowded = hazard.crowded || isCrowdedNear(bands, distance)
            val needed = hazard.needsEarlyWarning ||
                HazardRules.needsEarlyWarning(
                    hazard.type,
                    crowded,
                    hazard.laneCount,
                    hazard.limitedLaneGuidance,
                )
            hazard.copy(
                distanceAlongMeters = distance,
                fraction = (distance / pathLength).coerceIn(0.0, 1.0),
                point = RouteGeometry.pointAtFraction(path, distance / pathLength),
                title = hazard.title.ifBlank { HazardRules.title(hazard.type) },
                laneHint = hazard.laneHint.ifBlank { HazardRules.laneHint(hazard.type) },
                crowded = crowded,
                needsEarlyWarning = needed,
                leadDistanceMeters = HazardRules.leadDistanceMeters(
                    hazard.type,
                    crowded,
                    hazard.laneCount,
                    hazard.limitedLaneGuidance,
                ),
                source = HazardSource.CURATED,
            )
        }
        val computedFiltered = computed.filter { candidate ->
            curated.none { marker ->
                marker.type == candidate.type &&
                    abs(marker.distanceAlongMeters - candidate.distanceAlongMeters) <= 350.0
            }
        }
        return (computedFiltered + curated).sortedBy { it.distanceAlongMeters }
    }

    /**
     * Returns the nearest early-warning hazard that is currently within its
     * lead distance, or null when no warning should be shown.
     */
    fun nextHazardAlert(
        route: RouteOption,
        progress: Double,
        arrived: Boolean,
    ): HazardAlert? {
        if (arrived) return null
        val pathLength = RouteGeometry.pathLengthMeters(route.path)
        if (pathLength <= 0.0) return null
        val traveled = pathLength * progress.coerceIn(0.0, 1.0)
        var best: Pair<RouteHazard, Double>? = null
        for (hazard in route.hazards) {
            if (!hazard.needsEarlyWarning) continue
            val remaining = hazard.distanceAlongMeters - traveled
            if (remaining <= 1.0 || remaining > hazard.leadDistanceMeters) continue
            if (best == null || remaining < best.second) {
                best = hazard to remaining
            }
        }
        val (hazard, remaining) = best ?: return null
        return HazardAlert(
            hazard = hazard,
            remainingMeters = ceil(remaining).toInt().coerceAtLeast(1),
        )
    }

    private fun createHazard(
        id: String,
        type: HazardType,
        distanceMeters: Double,
        pathLength: Double,
        path: List<LatLng>,
        title: String,
        instruction: String,
        road: String,
        laneCount: Int?,
        crowded: Boolean,
        limited: Boolean,
    ): RouteHazard {
        val fraction = (distanceMeters / pathLength).coerceIn(0.0, 1.0)
        return RouteHazard(
            id = id,
            type = type,
            distanceAlongMeters = distanceMeters,
            fraction = fraction,
            point = RouteGeometry.pointAtFraction(path, fraction),
            title = title.ifBlank { HazardRules.title(type) },
            instruction = instruction,
            road = road,
            laneHint = HazardRules.laneHint(type),
            leadDistanceMeters = HazardRules.leadDistanceMeters(type, crowded, laneCount, limited),
            laneCount = laneCount,
            crowded = crowded,
            limitedLaneGuidance = limited,
            needsEarlyWarning = HazardRules.needsEarlyWarning(type, crowded, laneCount, limited),
            source = HazardSource.COMPUTED,
        )
    }

    private fun mergeRightMergeHazards(hazards: List<RouteHazard>): List<RouteHazard> {
        if (hazards.size < 2) return hazards
        val sorted = hazards.sortedBy { it.distanceAlongMeters }
        val merged = mutableListOf<RouteHazard>()
        for (hazard in sorted) {
            val last = merged.lastOrNull()
            if (last != null && hazard.distanceAlongMeters - last.distanceAlongMeters <= 320.0) {
                val crowded = last.crowded || hazard.crowded
                val laneCount = listOfNotNull(last.laneCount, hazard.laneCount).maxOrNull()
                val limited = last.limitedLaneGuidance || hazard.limitedLaneGuidance
                val mergeInstruction = listOf(last.instruction, hazard.instruction)
                    .firstOrNull { it.contains("汇入") || it.contains("并入") }
                    ?: last.instruction.ifBlank { hazard.instruction }
                val mergeRoad = listOf(last, hazard)
                    .firstOrNull {
                        it.instruction.contains("汇入") || it.instruction.contains("并入")
                    }?.road
                    ?: last.road.ifBlank { hazard.road }
                merged[merged.lastIndex] = last.copy(
                    instruction = mergeInstruction,
                    road = mergeRoad,
                    laneCount = laneCount,
                    crowded = crowded,
                    limitedLaneGuidance = limited,
                    leadDistanceMeters = HazardRules.leadDistanceMeters(
                        HazardType.RIGHT_MERGE,
                        crowded,
                        laneCount,
                        limited,
                    ),
                )
            } else {
                merged += hazard
            }
        }
        return merged
    }

    private fun trafficBands(route: RouteOption): List<TrafficBand> {
        val path = route.path
        if (path.size < 2) return emptyList()
        val total = RouteGeometry.pathLengthMeters(path)
        val bands = mutableListOf<TrafficBand>()
        for (segment in route.trafficSegments) {
            if (segment.points.size < 2) continue
            if (segment.status == TrafficStatus.UNKNOWN || segment.status == TrafficStatus.SMOOTH) continue
            val first = RouteGeometry.project(segment.points.first(), path).distanceAlongMeters
            val last = RouteGeometry.project(segment.points.last(), path).distanceAlongMeters
            val start = min(first, last)
            val end = max(first, last)
            if (end - start < 1.0) continue
            bands += TrafficBand(
                startMeters = start.coerceIn(0.0, total),
                endMeters = end.coerceIn(0.0, total),
                status = segment.status,
            )
        }
        return bands
    }

    private fun isCrowdedNear(bands: List<TrafficBand>, distanceMeters: Double): Boolean {
        val windowStart = distanceMeters - 420.0
        val windowEnd = distanceMeters + 40.0
        return bands.any { band -> band.endMeters >= windowStart && band.startMeters <= windowEnd }
    }

    private fun stepSpans(steps: List<RouteStep>, pathLength: Double): List<StepSpan> {
        val total = steps.sumOf { it.distanceMeters.toDouble() }
        if (total <= 0.0) return emptyList()
        var cumulative = 0.0
        return steps.mapIndexed { index, step ->
            val start = cumulative
            cumulative += step.distanceMeters
            StepSpan(
                index = index,
                step = step,
                startMeters = start / total * pathLength,
                endMeters = cumulative / total * pathLength,
            )
        }
    }

    private fun turnDirection(step: RouteStep): HazardType? {
        val action = step.action.lowercase().trim()
        val modifier = step.modifier?.lowercase().orEmpty()
        if (action.contains("掉头") || action.contains("uturn") || modifier == "uturn") return null
        if (action.contains("arrive") || action.contains("depart") ||
            action.contains("到达") || action.contains("出发")
        ) {
            return null
        }
        if (action == "turn" || action == "end of road") {
            return when {
                modifier.contains("left") -> HazardType.LEFT_TURN
                modifier.contains("right") -> HazardType.RIGHT_TURN
                else -> null
            }
        }
        // AMap/Chinese action strings, e.g. "左转", "右前方转弯".
        if (!action.contains("转") || action.contains("直行")) return null
        return when {
            action.contains("左") -> HazardType.LEFT_TURN
            action.contains("右") -> HazardType.RIGHT_TURN
            else -> null
        }
    }

    private fun isOnRampStep(step: RouteStep): Boolean {
        val action = step.action.lowercase()
        val text = step.instruction
        if (action.contains("off ramp") || offRampRegex.containsMatchIn(text)) return false
        return action.contains("on ramp") || onRampRegex.containsMatchIn(text)
    }

    private fun isMergeStep(step: RouteStep): Boolean {
        val action = step.action.lowercase()
        if (action.contains("off ramp") || offRampRegex.containsMatchIn(step.instruction)) return false
        return action == "merge" || action.contains("merge") ||
            mergeRegex.containsMatchIn(step.instruction) ||
            mergeRegex.containsMatchIn(step.action)
    }

    private fun isExplicitLeftSideRamp(step: RouteStep): Boolean {
        val text = "${step.instruction} ${step.action}"
        val mentionsSide = text.contains("靠左") || text.contains("左侧")
        val mentionsRamp = text.contains("匝道") ||
            text.contains("汇入") ||
            text.contains("并入")
        return mentionsSide && mentionsRamp
    }

    private val onRampRegex = Regex("驶入匝道|进入匝道|上匝道|匝道入口|驶入高速|进入高速|驶入高架|进入高架|进入快速路|驶入快速路")
    private val mergeRegex = Regex("汇入|并入")
    private val offRampRegex = Regex("驶出匝道|下匝道|驶离匝道|驶出高速|驶离高速|驶出高架|驶离高架")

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
        val steps = route.steps
        val pathLength = RouteGeometry.pathLengthMeters(route.path)
        if (steps.isEmpty() || pathLength <= 0.0) {
            return NavigationInstruction("沿当前路线前往目的地", "", 0, "straight", null)
        }
        val traveled = pathLength * progress.coerceIn(0.0, 1.0)
        val spans = stepSpans(steps, pathLength)
        if (spans.isEmpty()) {
            return NavigationInstruction("沿当前路线前往目的地", "", 0, "straight", null)
        }
        val current = spans.firstOrNull { traveled < it.endMeters - 0.5 }
            ?: return NavigationInstruction(
                instruction = "即将到达目的地",
                road = "",
                distanceToStepMeters = (pathLength - traveled).toInt().coerceAtLeast(1),
                action = "arrive",
                modifier = null,
            )
        val step = current.step

        // OSRM (and the bundled demo) put the manoeuvre at the start of a
        // step. While travelling on a step, the next thing to announce is the
        // manoeuvre at the start of the following step. AMap puts the
        // manoeuvre at the end of the step, so its current step instruction is
        // already the next action to announce.
        if (step.maneuverAtStart) {
            val nextStep = spans.getOrNull(current.index + 1)?.step
            if (nextStep != null) {
                return NavigationInstruction(
                    instruction = displayInstruction(nextStep),
                    road = nextStep.road,
                    distanceToStepMeters = ceil(current.endMeters - traveled).toInt().coerceAtLeast(1),
                    action = nextStep.action,
                    modifier = nextStep.modifier,
                )
            }
        }

        return NavigationInstruction(
            instruction = displayInstruction(step),
            road = step.road,
            distanceToStepMeters = ceil(current.endMeters - traveled).toInt().coerceAtLeast(1),
            action = step.action,
            modifier = step.modifier,
        )
    }

    private fun displayInstruction(step: RouteStep): String {
        if (step.action.equals("depart", ignoreCase = true)) {
            // "出发" is not an upcoming manoeuvre; describe the road that is
            // being travelled until the next turn.
            return if (step.road.isNotBlank()) "沿${step.road}行驶" else "沿当前道路行驶"
        }
        return step.instruction.ifBlank { "继续直行" }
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
