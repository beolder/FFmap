package com.ffmap.app.geo

import com.ffmap.app.model.LatLng
import com.ffmap.app.model.TrafficSegment
import com.ffmap.app.model.TrafficStatus
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

data class RouteProjection(
    val projected: LatLng,
    val distanceAlongMeters: Double,
    val totalMeters: Double,
    val distanceToPathMeters: Double,
) {
    val fraction: Double
        get() = if (totalMeters <= 0.0) 0.0 else (distanceAlongMeters / totalMeters).coerceIn(0.0, 1.0)
}

data class DemoTrafficRange(
    val from: Double,
    val to: Double,
    val status: TrafficStatus,
)

object RouteGeometry {
    private const val EARTH_RADIUS_M = 6_371_008.8
    private const val EPS = 0.05

    fun distanceMeters(a: LatLng, b: LatLng): Double {
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val dLat = lat2 - lat1
        val dLng = Math.toRadians(b.lng - a.lng)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(lat1) * cos(lat2) * sin(dLng / 2) * sin(dLng / 2)
        return 2 * EARTH_RADIUS_M * atan2(sqrt(h), sqrt(1 - h))
    }

    fun pathLengthMeters(path: List<LatLng>): Double {
        var total = 0.0
        for (i in 1 until path.size) total += distanceMeters(path[i - 1], path[i])
        return total
    }

    fun bearingDegrees(a: LatLng, b: LatLng): Double {
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val dLng = Math.toRadians(b.lng - a.lng)
        val y = sin(dLng) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLng)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    fun pointAtFraction(path: List<LatLng>, fraction: Double): LatLng {
        if (path.isEmpty()) return LatLng(0.0, 0.0)
        if (path.size == 1) return path[0]
        val total = pathLengthMeters(path)
        if (total <= 0.0) return path.first()
        return pointAlong(path, total * fraction.coerceIn(0.0, 1.0), total)
    }

    fun pointAtMeters(path: List<LatLng>, targetMeters: Double): LatLng {
        if (path.isEmpty()) return LatLng(0.0, 0.0)
        val total = pathLengthMeters(path)
        return pointAlong(path, targetMeters, total)
    }

    fun headingAtMeters(path: List<LatLng>, targetMeters: Double): Double? {
        if (path.size < 2) return null
        val total = pathLengthMeters(path)
        if (total <= 0.0) return null
        val target = targetMeters.coerceIn(0.0, total)
        var cumulative = 0.0
        for (i in 0 until path.lastIndex) {
            val segment = distanceMeters(path[i], path[i + 1])
            if (segment <= 0.01) continue
            if (target <= cumulative + segment || i == path.lastIndex - 1) {
                return bearingDegrees(path[i], path[i + 1])
            }
            cumulative += segment
        }
        return null
    }

    private fun pointAlong(path: List<LatLng>, targetMeters: Double, total: Double): LatLng {
        if (path.size == 1 || total <= 0.0) return path.first()
        val target = targetMeters.coerceIn(0.0, total)
        if (target <= 0.0) return path.first()
        if (target >= total) return path.last()
        var cumulative = 0.0
        for (i in 0 until path.lastIndex) {
            val segment = distanceMeters(path[i], path[i + 1])
            if (segment <= 0.01) continue
            if (target <= cumulative + segment) {
                val t = ((target - cumulative) / segment).coerceIn(0.0, 1.0)
                return LatLng(
                    lat = path[i].lat + (path[i + 1].lat - path[i].lat) * t,
                    lng = path[i].lng + (path[i + 1].lng - path[i].lng) * t,
                )
            }
            cumulative += segment
        }
        return path.last()
    }

    /**
     * Returns the part of [path] between two odometer values (metres), with
     * interpolated start/end points. Adjacent identical vertices are dropped.
     */
    fun sliceByMeters(path: List<LatLng>, startMeters: Double, endMeters: Double): List<LatLng> {
        if (path.size < 2) return emptyList()
        val total = pathLengthMeters(path)
        if (total <= 0.0) return emptyList()
        val start = startMeters.coerceIn(0.0, total)
        val end = endMeters.coerceIn(0.0, total)
        if (end - start < 0.5) return emptyList()

        val result = mutableListOf<LatLng>()
        result.add(pointAlong(path, start, total))
        var cumulative = 0.0
        for (i in 1 until path.size) {
            cumulative += distanceMeters(path[i - 1], path[i])
            if (cumulative > start + EPS && cumulative < end - EPS) {
                val candidate = path[i]
                if (result.last() != candidate) result.add(candidate)
            }
        }
        val endPoint = pointAlong(path, end, total)
        if (result.last() != endPoint) result.add(endPoint)
        return result
    }

    /**
     * Closest point on a route polyline. Uses a local equirectangular
     * projection per segment, which is more than accurate enough for city
     * navigation and avoids spherical-geometry edge cases.
     */
    fun project(point: LatLng, path: List<LatLng>): RouteProjection {
        if (path.isEmpty()) {
            return RouteProjection(point, 0.0, 0.0, Double.MAX_VALUE)
        }
        if (path.size == 1) {
            return RouteProjection(path[0], 0.0, 0.0, distanceMeters(point, path[0]))
        }
        var total = 0.0
        var bestDistance = Double.MAX_VALUE
        var bestAlong = 0.0
        var bestPoint = path[0]
        var cumulative = 0.0

        for (i in 0 until path.lastIndex) {
            val a = path[i]
            val b = path[i + 1]
            val segmentLength = distanceMeters(a, b)
            if (segmentLength <= 0.01) continue
            val midLat = Math.toRadians((a.lat + b.lat) / 2.0)
            val kx = 111_320.0 * cos(midLat)
            val ky = 110_540.0
            val bx = (b.lng - a.lng) * kx
            val by = (b.lat - a.lat) * ky
            val px = (point.lng - a.lng) * kx
            val py = (point.lat - a.lat) * ky
            val denominator = bx * bx + by * by
            if (denominator <= 0.0001) {
                cumulative += segmentLength
                continue
            }
            val t = ((px * bx + py * by) / denominator).coerceIn(0.0, 1.0)
            val dx = px - bx * t
            val dy = py - by * t
            val distance = hypot(dx, dy)
            if (distance < bestDistance) {
                bestDistance = distance
                bestAlong = cumulative + segmentLength * t
                bestPoint = LatLng(
                    lat = a.lat + (b.lat - a.lat) * t,
                    lng = a.lng + (b.lng - a.lng) * t,
                )
            }
            cumulative += segmentLength
        }
        total = cumulative
        return RouteProjection(
            projected = bestPoint,
            distanceAlongMeters = (bestAlong + 0.0).coerceIn(0.0, total),
            totalMeters = total,
            distanceToPathMeters = if (bestDistance == Double.MAX_VALUE) 0.0 else bestDistance,
        )
    }

    /**
     * Builds traffic-coloured sub-polylines from fraction ranges, e.g. the
     * bundled demo snapshot. Ranges outside 0..1 are clamped.
     */
    fun segmentsFromRanges(path: List<LatLng>, ranges: List<DemoTrafficRange>): List<TrafficSegment> {
        if (path.size < 2) return emptyList()
        val total = pathLengthMeters(path)
        if (total <= 0.0) return emptyList()
        val result = mutableListOf<TrafficSegment>()
        for (range in ranges.sortedBy { it.from }) {
            val from = range.from.coerceIn(0.0, 1.0)
            val to = range.to.coerceIn(0.0, 1.0)
            if (to - from <= 0.0001) continue
            val points = sliceByMeters(path, total * from, total * to)
            if (points.size >= 2) {
                result.add(TrafficSegment(points = points, status = range.status))
            }
        }
        return result
    }

    fun bearingDelta(a: Double, b: Double): Double {
        var delta = (b - a + 540.0) % 360.0 - 180.0
        if (delta < -180.0) delta += 360.0
        return delta
    }

    fun roundTo(value: Double, decimals: Int): Double {
        val factor = Math.pow(10.0, decimals.toDouble())
        return Math.round(value * factor) / factor
    }

    @Suppress("unused")
    private fun degToRad(degrees: Double): Double = degrees * PI / 180.0
}
