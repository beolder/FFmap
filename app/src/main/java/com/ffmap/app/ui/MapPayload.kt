package com.ffmap.app.ui

import androidx.compose.ui.graphics.Color
import com.ffmap.app.model.LatLng
import com.ffmap.app.model.MapStyle
import com.ffmap.app.model.Place
import com.ffmap.app.model.RouteOption
import com.ffmap.app.util.Formatters
import org.json.JSONArray
import org.json.JSONObject

object MapPayload {
    val routePalette = listOf(
        "#1668F2", // blue
        "#F97316", // orange
        "#7C3AED", // violet
        "#0D9488", // teal
        "#DB2777", // pink
    )

    fun colorFor(index: Int): String = routePalette[index % routePalette.size]

    fun composeColorFor(index: Int): Color = Color(android.graphics.Color.parseColor(colorFor(index)))

    fun content(
        routes: List<RouteOption>,
        selectedRouteId: String?,
        origin: Place?,
        destination: Place?,
        mapStyle: MapStyle,
    ): String {
        val root = JSONObject()
        root.put("basemap", if (mapStyle == MapStyle.AMAP) "amap" else "osm")
        val routesArray = JSONArray()
        routes.forEachIndexed { index, route ->
            val obj = JSONObject()
            obj.put("id", route.id)
            obj.put("number", index + 1)
            obj.put("color", colorFor(index))
            obj.put("durationLabel", Formatters.durationCompact(route.durationSec))
            obj.put("selected", route.id == selectedRouteId)
            obj.put("path", pointsJson(route.path))
            val segmentsArray = JSONArray()
            for (segment in route.trafficSegments) {
                if (segment.points.size < 2) continue
                val segmentObj = JSONObject()
                segmentObj.put("status", segment.status.name.lowercase())
                segmentObj.put("points", pointsJson(segment.points))
                segmentsArray.put(segmentObj)
            }
            obj.put("segments", segmentsArray)
            routesArray.put(obj)
        }
        root.put("routes", routesArray)
        if (origin != null) {
            root.put("origin", pointJson(origin.point))
        }
        if (destination != null) {
            root.put("destination", pointJson(destination.point))
        }
        return root.toString()
    }

    fun vehicle(
        point: LatLng?,
        headingDegrees: Double?,
        accuracyMeters: Float?,
        visible: Boolean,
    ): String {
        if (point == null || !visible) return "null"
        val obj = pointJson(point)
        if (headingDegrees != null) obj.put("heading", Math.round(headingDegrees * 10.0) / 10.0)
        if (accuracyMeters != null && accuracyMeters > 0f) {
            obj.put("accuracy", accuracyMeters.toDouble())
        }
        obj.put("visible", true)
        return obj.toString()
    }

    private fun pointJson(point: LatLng): JSONObject = JSONObject()
        .put("lat", point.lat)
        .put("lng", point.lng)

    private fun pointsJson(points: List<LatLng>): JSONArray {
        val array = JSONArray()
        for (point in points) {
            val pair = JSONArray()
            pair.put(point.lat)
            pair.put(point.lng)
            array.put(pair)
        }
        return array
    }
}
