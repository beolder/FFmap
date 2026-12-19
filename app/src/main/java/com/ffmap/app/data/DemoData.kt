package com.ffmap.app.data

import android.content.Context
import com.ffmap.app.domain.HazardRules
import com.ffmap.app.domain.RouteAnalyzer
import com.ffmap.app.geo.DemoTrafficRange
import com.ffmap.app.geo.RouteGeometry
import com.ffmap.app.model.HazardSource
import com.ffmap.app.model.HazardType
import com.ffmap.app.model.LatLng
import com.ffmap.app.model.Place
import com.ffmap.app.model.RouteHazard
import com.ffmap.app.model.RouteOption
import com.ffmap.app.model.RouteProvider
import com.ffmap.app.model.RouteStep
import com.ffmap.app.model.TrafficStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class DemoScenario(
    val title: String,
    val description: String,
    val dataNote: String,
    val origin: Place,
    val destination: Place,
    val routes: List<RouteOption>,
)

/**
 * Bundled, deterministic Shanghai snapshot used for the out-of-the-box demo
 * and for the "simulate drive" feature. It is always labelled as demo data.
 */
object DemoData {
    suspend fun load(context: Context): DemoScenario = withContext(Dispatchers.IO) {
        val json = context.applicationContext.assets
            .open("demo_shanghai.json")
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        parse(json)
    }

    fun parse(json: String): DemoScenario {
        val root = JSONObject(json)
        val title = root.optString("scenario").ifBlank { "上海 · 高架避堵示例" }
        val description = root.optString("description")
        val dataNote = root.optString("data_note")
        val originObj = root.optJSONObject("origin") ?: JSONObject()
        val destinationObj = root.optJSONObject("destination") ?: JSONObject()
        val origin = Place(
            name = originObj.optString("name").ifBlank { "示例起点" },
            detail = "示例起点",
            point = LatLng(originObj.optDouble("lat"), originObj.optDouble("lng")),
        )
        val destination = Place(
            name = destinationObj.optString("name").ifBlank { "示例终点" },
            detail = "示例终点",
            point = LatLng(destinationObj.optDouble("lat"), destinationObj.optDouble("lng")),
        )
        val routesArray = root.optJSONArray("routes") ?: return DemoScenario(
            title, description, dataNote, origin, destination, emptyList()
        )
        val routes = mutableListOf<RouteOption>()
        for (i in 0 until routesArray.length()) {
            val obj = routesArray.optJSONObject(i) ?: continue
            val path = parsePath(obj.optJSONArray("path")) ?: continue
            val ranges = mutableListOf<DemoTrafficRange>()
            val rangesArray = obj.optJSONArray("traffic_ranges") ?: null
            if (rangesArray != null) {
                for (r in 0 until rangesArray.length()) {
                    val range = rangesArray.optJSONObject(r) ?: continue
                    ranges += DemoTrafficRange(
                        from = range.optDouble("from", 0.0),
                        to = range.optDouble("to", 0.0),
                        status = parseTrafficStatus(range.optString("status")),
                    )
                }
            }
            val steps = mutableListOf<RouteStep>()
            val stepsArray = obj.optJSONArray("steps") ?: null
            if (stepsArray != null) {
                for (s in 0 until stepsArray.length()) {
                    val step = stepsArray.optJSONObject(s) ?: continue
                    steps += RouteStep(
                        instruction = step.optString("instruction"),
                        road = step.optString("road"),
                        distanceMeters = step.optInt("distance_m", 0),
                        durationSec = step.optInt("duration_s", 0),
                        action = step.optString("action"),
                        modifier = step.optString("modifier").takeIf { it.isNotBlank() },
                        expressway = step.optBoolean("expressway", false),
                        maneuverAtStart = true,
                    )
                }
            }
            val routeId = obj.optString("id").ifBlank { "demo_$i" }
            val pathLength = RouteGeometry.pathLengthMeters(path)
            val curatedHazards = mutableListOf<RouteHazard>()
            val hazardsArray = obj.optJSONArray("hazards") ?: null
            if (hazardsArray != null) {
                for (h in 0 until hazardsArray.length()) {
                    val spec = hazardsArray.optJSONObject(h) ?: continue
                    val type = parseHazardType(spec.optString("type")) ?: continue
                    if (pathLength <= 0.0) continue
                    val distance = spec.optDouble("distance_m", 0.0).coerceIn(0.0, pathLength)
                    val fraction = (distance / pathLength).coerceIn(0.0, 1.0)
                    val laneCount = if (spec.has("lane_count") && !spec.isNull("lane_count")) {
                        spec.optInt("lane_count").takeIf { it > 0 }
                    } else {
                        null
                    }
                    val crowded = spec.optBoolean("crowded", false)
                    curatedHazards += RouteHazard(
                        id = spec.optString("id").ifBlank { "curated_${routeId}_$h" },
                        type = type,
                        distanceAlongMeters = distance,
                        fraction = fraction,
                        point = RouteGeometry.pointAtFraction(path, fraction),
                        title = spec.optString("title").ifBlank { HazardRules.title(type) },
                        instruction = spec.optString("instruction"),
                        road = spec.optString("road"),
                        laneHint = spec.optString("lane_hint").ifBlank { HazardRules.laneHint(type) },
                        leadDistanceMeters = HazardRules.leadDistanceMeters(type, crowded, laneCount, false),
                        laneCount = laneCount,
                        crowded = crowded,
                        limitedLaneGuidance = spec.optBoolean("limited_lane_guidance", false),
                        needsEarlyWarning = spec.optBoolean("needs_early_warning", true),
                        source = HazardSource.CURATED,
                    )
                }
            }
            routes += RouteOption(
                id = routeId,
                provider = RouteProvider.DEMO,
                routeKey = obj.optString("route_key").ifBlank { obj.optString("id", "demo_$i") },
                titleOverride = obj.optString("title").takeIf { it.isNotBlank() },
                title = obj.optString("title"),
                durationSec = obj.optInt("duration_s", 1).coerceAtLeast(1),
                distanceMeters = obj.optInt("distance_m", 1).coerceAtLeast(1),
                tollYuan = obj.optDouble("toll_yuan", 0.0),
                trafficLights = obj.optInt("traffic_lights", 0),
                path = path,
                trafficSegments = RouteGeometry.segmentsFromRanges(path, ranges),
                steps = steps,
                hasRealTimeTraffic = false,
                sourceNote = obj.optString("source_note"),
                curatedHazards = curatedHazards,
            )
        }
        return DemoScenario(
            title = title,
            description = description,
            dataNote = dataNote,
            origin = origin,
            destination = destination,
            routes = RouteAnalyzer.enrich(routes),
        )
    }

    private fun parsePath(array: org.json.JSONArray?): List<LatLng>? {
        if (array == null || array.length() < 2) return null
        val points = mutableListOf<LatLng>()
        for (i in 0 until array.length()) {
            val pair = array.optJSONArray(i) ?: continue
            val lat = pair.optDouble(0, Double.NaN)
            val lng = pair.optDouble(1, Double.NaN)
            if (!lat.isNaN() && !lng.isNaN()) {
                val point = LatLng(lat, lng)
                if (points.lastOrNull() != point) points += point
            }
        }
        return points.takeIf { it.size >= 2 }
    }

    private fun parseTrafficStatus(raw: String): TrafficStatus = when (raw.lowercase()) {
        "smooth" -> TrafficStatus.SMOOTH
        "slow" -> TrafficStatus.SLOW
        "congested" -> TrafficStatus.CONGESTED
        "severe" -> TrafficStatus.SEVERE
        else -> TrafficStatus.UNKNOWN
    }

    private fun parseHazardType(raw: String): HazardType? = when (raw.lowercase()) {
        "right_merge" -> HazardType.RIGHT_MERGE
        "left_turn" -> HazardType.LEFT_TURN
        "right_turn" -> HazardType.RIGHT_TURN
        else -> null
    }
}
