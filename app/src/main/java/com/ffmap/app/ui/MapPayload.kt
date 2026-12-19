package com.ffmap.app.ui

import androidx.compose.ui.graphics.Color
import com.ffmap.app.domain.HazardRules
import com.ffmap.app.geo.RouteGeometry
import com.ffmap.app.model.HazardType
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

    fun composeHazardColor(type: HazardType): Color =
        Color(android.graphics.Color.parseColor(HazardRules.colorHex(type)))

    fun composeHazardInkColor(type: HazardType): Color = when (type) {
        HazardType.RIGHT_MERGE -> Color(0xFFC2410C)
        HazardType.LEFT_TURN -> Color(0xFF4338CA)
        HazardType.RIGHT_TURN -> Color(0xFF0E7490)
    }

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
        val selectedRoute = routes.firstOrNull { it.id == selectedRouteId }
        val hazardsArray = JSONArray()
        selectedRoute?.hazards?.forEach { hazard ->
            val obj = JSONObject()
            obj.put("id", hazard.id)
            obj.put("type", hazard.type.name.lowercase())
            obj.put("lat", hazard.point.lat)
            obj.put("lng", hazard.point.lng)
            obj.put("title", hazard.title)
            obj.put("shortLabel", HazardRules.shortLabel(hazard.type))
            obj.put("glyph", HazardRules.glyph(hazard.type))
            obj.put("color", HazardRules.colorHex(hazard.type))
            obj.put("zone", pointsJson(hazardZone(selectedRoute.path, hazard)))
            obj.put("radiusMeters", HazardRules.zoneRadiusMeters(hazard.type))
            obj.put("crowded", hazard.crowded)
            hazard.laneCount?.let { obj.put("laneCount", it) }
            obj.put("limitedLaneGuidance", hazard.limitedLaneGuidance)
            hazardsArray.put(obj)
        }
        root.put("hazards", hazardsArray)
        return root.toString()
    }

    private fun hazardZone(
        path: List<LatLng>,
        hazard: com.ffmap.app.model.RouteHazard,
    ): List<LatLng> {
        if (path.size < 2) return emptyList()
        val total = RouteGeometry.pathLengthMeters(path)
        if (total <= 0.0) return emptyList()
        val start = (hazard.distanceAlongMeters - HazardRules.zoneBeforeMeters(hazard.type))
            .coerceAtLeast(0.0)
        val end = (hazard.distanceAlongMeters + 25.0).coerceAtMost(total)
        if (end - start < 5.0) return emptyList()
        return RouteGeometry.sliceByMeters(path, start, end)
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
