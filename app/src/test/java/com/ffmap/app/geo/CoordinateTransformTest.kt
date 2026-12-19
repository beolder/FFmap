package com.ffmap.app.geo

import com.ffmap.app.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoordinateTransformTest {
    @Test
    fun shanghaiPointShiftsAndRoundTrips() {
        val wgs = LatLng(31.2304, 121.4737)
        val gcj = CoordinateTransform.wgs84ToGcj02(wgs)
        val offset = RouteGeometry.distanceMeters(wgs, gcj)
        assertTrue("GCJ offset should be several hundred metres, was $offset", offset in 300.0..800.0)
        val back = CoordinateTransform.gcj02ToWgs84(gcj)
        assertEquals(wgs.lat, back.lat, 0.000006)
        assertEquals(wgs.lng, back.lng, 0.000006)
        assertTrue(RouteGeometry.distanceMeters(wgs, back) < 1.0)
    }

    @Test
    fun beijingPointRoundTrips() {
        val wgs = LatLng(39.989643, 116.481028)
        val gcj = CoordinateTransform.wgs84ToGcj02(wgs)
        val back = CoordinateTransform.gcj02ToWgs84(gcj)
        assertTrue(RouteGeometry.distanceMeters(wgs, back) < 1.0)
    }

    @Test
    fun pointsOutsideChinaAreUnchanged() {
        val tokyo = LatLng(35.6762, 139.6503)
        assertEquals(tokyo, CoordinateTransform.wgs84ToGcj02(tokyo))
        assertEquals(tokyo, CoordinateTransform.gcj02ToWgs84(tokyo))
    }
}
