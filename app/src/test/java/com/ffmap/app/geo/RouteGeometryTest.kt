package com.ffmap.app.geo

import com.ffmap.app.model.LatLng
import com.ffmap.app.model.TrafficStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteGeometryTest {
    private val start = LatLng(31.0000, 121.0000)
    private val corner = LatLng(31.0000, 121.0100)
    private val end = LatLng(31.0100, 121.0100)
    private val path = listOf(start, corner, end)

    @Test
    fun haversineDistanceIsSymmetric() {
        assertEquals(
            RouteGeometry.distanceMeters(start, end),
            RouteGeometry.distanceMeters(end, start),
            0.0001,
        )
        assertTrue(RouteGeometry.distanceMeters(start, corner) in 900.0..1000.0)
        assertTrue(RouteGeometry.distanceMeters(corner, end) in 1080.0..1140.0)
    }

    @Test
    fun pointAtFractionTraversesWholePolyline() {
        assertEquals(start, RouteGeometry.pointAtFraction(path, 0.0))
        assertEquals(end, RouteGeometry.pointAtFraction(path, 1.0))
        val middle = RouteGeometry.pointAtFraction(path, 0.5)
        assertTrue(RouteGeometry.distanceMeters(start, middle) > 900.0)
        assertTrue(RouteGeometry.distanceMeters(start, middle) < 1100.0)
    }

    @Test
    fun projectionFindsClosestPointAndDistanceAlongRoute() {
        val total = RouteGeometry.pathLengthMeters(path)
        val target = RouteGeometry.pointAtFraction(path, 0.4)
        val projection = RouteGeometry.project(target, path)
        assertEquals(0.4, projection.fraction, 0.005)
        assertEquals(0.0, projection.distanceToPathMeters, 0.5)
        assertEquals(total, projection.totalMeters, 0.1)
        assertEquals(total * 0.4, projection.distanceAlongMeters, total * 0.01)
    }

    @Test
    fun projectionReportsDistanceForOffRoutePoint() {
        val offRoute = LatLng(31.0004, 121.0050)
        val projection = RouteGeometry.project(offRoute, listOf(start, corner))
        assertTrue(projection.distanceToPathMeters in 35.0..55.0)
        assertEquals(0.5, projection.fraction, 0.02)
    }

    @Test
    fun sliceByMetersReturnsAccurateSubPolyline() {
        val total = RouteGeometry.pathLengthMeters(path)
        val slice = RouteGeometry.sliceByMeters(path, total * 0.25, total * 0.75)
        assertTrue(slice.size >= 3)
        val sliceLength = RouteGeometry.pathLengthMeters(slice)
        assertEquals(total * 0.5, sliceLength, 2.0)
        val startToFirst = RouteGeometry.pathLengthMeters(
            RouteGeometry.sliceByMeters(path, 0.0, total * 0.25)
        )
        val startToLast = RouteGeometry.pathLengthMeters(
            RouteGeometry.sliceByMeters(path, 0.0, total * 0.75)
        )
        assertEquals(0.25, startToFirst / total, 0.005)
        assertEquals(0.75, startToLast / total, 0.005)
    }

    @Test
    fun sliceByMetersReturnsEmptyForInvalidRange() {
        assertTrue(RouteGeometry.sliceByMeters(path, 500.0, 500.0).isEmpty())
        assertTrue(RouteGeometry.sliceByMeters(listOf(start), 0.0, 100.0).isEmpty())
    }

    @Test
    fun trafficRangesProduceContiguousColouredSegments() {
        val total = RouteGeometry.pathLengthMeters(path)
        val segments = RouteGeometry.segmentsFromRanges(
            path,
            listOf(
                DemoTrafficRange(0.0, 0.4, TrafficStatus.SMOOTH),
                DemoTrafficRange(0.4, 0.7, TrafficStatus.CONGESTED),
                DemoTrafficRange(0.7, 1.0, TrafficStatus.SLOW),
            ),
        )
        assertEquals(3, segments.size)
        assertEquals(TrafficStatus.SMOOTH, segments[0].status)
        assertEquals(segments[0].points.last(), segments[1].points.first())
        assertEquals(segments[1].points.last(), segments[2].points.first())
        assertEquals(total, segments.sumOf { RouteGeometry.pathLengthMeters(it.points) }, 3.0)
    }

    @Test
    fun bearingIsDefinedForTravel() {
        val heading = RouteGeometry.headingAtMeters(listOf(start, corner), 100.0)
        assertNotNull(heading)
        // Mostly east, slightly south.
        assertTrue(heading!! in 80.0..100.0)
        val north = RouteGeometry.bearingDegrees(start, LatLng(31.01, 121.0))
        assertEquals(0.0, north, 0.5)
    }
}
