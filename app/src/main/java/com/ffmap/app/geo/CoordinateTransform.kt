package com.ffmap.app.geo

import com.ffmap.app.model.LatLng
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * WGS-84 <-> GCJ-02 ("Mars coordinates") conversion.
 *
 * Android GPS fixes and OSM data use WGS-84. AMap routing and AMap raster
 * tiles use GCJ-02. The app stores every point internally as WGS-84 and only
 * converts at the AMap boundary.
 */
object CoordinateTransform {
    private const val A = 6378245.0
    private const val EE = 0.00669342162296594323

    fun outOfChina(lat: Double, lng: Double): Boolean =
        lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271

    fun wgs84ToGcj02(point: LatLng): LatLng = wgs84ToGcj02(point.lat, point.lng)

    fun wgs84ToGcj02(lat: Double, lng: Double): LatLng {
        if (outOfChina(lat, lng)) return LatLng(lat, lng)
        val dLat = transformLat(lng - 105.0, lat - 35.0)
        val dLng = transformLng(lng - 105.0, lat - 35.0)
        val radLat = lat / 180.0 * Math.PI
        var magic = sin(radLat)
        magic = 1 - EE * magic * magic
        val sqrtMagic = sqrt(magic)
        val gLat = lat + (dLat * 180.0) / ((A * (1 - EE)) / (magic * sqrtMagic) * Math.PI)
        val gLng = lng + (dLng * 180.0) / (A / sqrtMagic * cos(radLat) * Math.PI)
        return LatLng(gLat, gLng)
    }

    fun gcj02ToWgs84(point: LatLng): LatLng = gcj02ToWgs84(point.lat, point.lng)

    fun gcj02ToWgs84(lat: Double, lng: Double): LatLng {
        if (outOfChina(lat, lng)) return LatLng(lat, lng)
        val deltaLat = transformLat(lng - 105.0, lat - 35.0)
        val deltaLng = transformLng(lng - 105.0, lat - 35.0)
        val radLat = lat / 180.0 * Math.PI
        var magic = sin(radLat)
        magic = 1 - EE * magic * magic
        val sqrtMagic = sqrt(magic)
        val dLat = (deltaLat * 180.0) / ((A * (1 - EE)) / (magic * sqrtMagic) * Math.PI)
        val dLng = (deltaLng * 180.0) / (A / sqrtMagic * cos(radLat) * Math.PI)
        var guessLat = lat - dLat
        var guessLng = lng - dLng
        // A few fixed-point iterations give sub-metre accuracy for the inverse.
        repeat(6) {
            val forward = wgs84ToGcj02(guessLat, guessLng)
            guessLat -= forward.lat - lat
            guessLng -= forward.lng - lng
        }
        return LatLng(guessLat, guessLng)
    }

    private fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * Math.PI) + 20.0 * sin(2.0 * x * Math.PI)) * 2.0 / 3.0
        ret += (20.0 * sin(y * Math.PI) + 40.0 * sin(y / 3.0 * Math.PI)) * 2.0 / 3.0
        ret += (160.0 * sin(y / 12.0 * Math.PI) + 320.0 * sin(y * Math.PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    private fun transformLng(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * Math.PI) + 20.0 * sin(2.0 * x * Math.PI)) * 2.0 / 3.0
        ret += (20.0 * sin(x * Math.PI) + 40.0 * sin(x / 3.0 * Math.PI)) * 2.0 / 3.0
        ret += (150.0 * sin(x / 12.0 * Math.PI) + 300.0 * sin(x / 30.0 * Math.PI)) * 2.0 / 3.0
        return ret
    }
}
