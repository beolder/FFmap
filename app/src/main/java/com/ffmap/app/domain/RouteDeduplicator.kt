package com.ffmap.app.domain

import com.ffmap.app.geo.RouteGeometry
import com.ffmap.app.model.RouteOption
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Removes near-identical alternatives returned by different routing
 * strategies. Routes are compared by length and by the maximum/average
 * deviation of evenly spaced samples from the other polyline.
 */
object RouteDeduplicator {
    private const val SAMPLE_COUNT = 14
    private const val MAX_DEVIATION_METERS = 90.0
    private const val AVERAGE_DEVIATION_METERS = 55.0

    fun dedupe(routes: List<RouteOption>): List<RouteOption> {
        val kept = mutableListOf<RouteOption>()
        for (candidate in routes) {
            val existingIndex = kept.indexOfFirst { isSameRoute(it, candidate) }
            if (existingIndex < 0) {
                kept.add(candidate)
            } else if (shouldReplace(kept[existingIndex], candidate)) {
                kept[existingIndex] = candidate
            }
        }
        return kept
    }

    fun isSameRoute(a: RouteOption, b: RouteOption): Boolean {
        if (a.id == b.id) return true
        if (a.path.size < 2 || b.path.size < 2) return false
        val lengthA = RouteGeometry.pathLengthMeters(a.path)
        val lengthB = RouteGeometry.pathLengthMeters(b.path)
        val longest = max(lengthA, lengthB)
        if (longest <= 0.0) return true
        if (abs(lengthA - lengthB) > max(250.0, longest * 0.08)) return false

        var maxAB = 0.0
        var sumAB = 0.0
        var maxBA = 0.0
        var sumBA = 0.0
        for (i in 0 until SAMPLE_COUNT) {
            val fraction = i.toDouble() / (SAMPLE_COUNT - 1)
            val pointA = RouteGeometry.pointAtFraction(a.path, fraction)
            val distanceAToB = RouteGeometry.project(pointA, b.path).distanceToPathMeters
            maxAB = max(maxAB, distanceAToB)
            sumAB += distanceAToB
            val pointB = RouteGeometry.pointAtFraction(b.path, fraction)
            val distanceBToA = RouteGeometry.project(pointB, a.path).distanceToPathMeters
            maxBA = max(maxBA, distanceBToA)
            sumBA += distanceBToA
        }
        val average = (sumAB + sumBA) / (2.0 * SAMPLE_COUNT)
        return max(maxAB, maxBA) <= MAX_DEVIATION_METERS && average <= AVERAGE_DEVIATION_METERS
    }

    private fun shouldReplace(existing: RouteOption, candidate: RouteOption): Boolean {
        if (candidate.hasRealTimeTraffic != existing.hasRealTimeTraffic) {
            return candidate.hasRealTimeTraffic
        }
        val existingDelay = existing.metrics.trafficDelaySec
        val candidateDelay = candidate.metrics.trafficDelaySec
        if (candidateDelay != existingDelay) return candidateDelay < existingDelay
        return candidate.durationSec < existing.durationSec
    }
}
