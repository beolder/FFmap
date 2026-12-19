package com.ffmap.app.data

import com.ffmap.app.geo.RouteGeometry
import com.ffmap.app.model.LatLng
import com.ffmap.app.model.RouteOption
import com.ffmap.app.model.RouteProvider
import com.ffmap.app.model.RouteStep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

class OsrmRouteSource {
    suspend fun fetchRoutes(origin: LatLng, destination: LatLng): List<RouteOption> =
        withContext(Dispatchers.IO) {
            val coords = String.format(
                Locale.US, "%.6f,%.6f;%.6f,%.6f",
                origin.lng, origin.lat, destination.lng, destination.lat,
            )
            val url = "https://router.project-osrm.org/route/v1/driving/$coords" +
                "?overview=full&geometries=geojson&steps=true&alternatives=3"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", Networking.USER_AGENT)
                .get()
                .build()
            Networking.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw RouteServiceException("OSRM 请求失败（HTTP ${response.code}）")
                }
                val body = response.body?.string().orEmpty()
                parse(body)
            }
        }

    private fun parse(body: String): List<RouteOption> {
        val root = JSONObject(body)
        val code = root.optString("code")
        if (code != "Ok") {
            val message = root.optString("message").ifBlank { code.ifBlank { "未知错误" } }
            throw RouteServiceException("OSRM 未返回路线：$message")
        }
        val routes = root.optJSONArray("routes") ?: return emptyList()
        val result = mutableListOf<RouteOption>()
        for (index in 0 until routes.length()) {
            val route = routes.optJSONObject(index) ?: continue
            val geometry = route.optJSONObject("geometry")
            val coords = geometry?.optJSONArray("coordinates") ?: continue
            val path = parseCoordinates(coords)
            if (path.size < 2) continue
            val duration = ceil(route.optDouble("duration", 0.0)).toInt().coerceAtLeast(1)
            val distance = route.optDouble("distance", 0.0).roundToInt().coerceAtLeast(1)
            if (distance > 500_000 || duration > 12 * 3600) {
                // OSRM's demo server sometimes offers very long detours; they
                // are not useful for an urban commute comparison.
                continue
            }
            val steps = parseSteps(route.optJSONArray("legs"))
            result.add(
                RouteOption(
                    id = "osrm_$index",
                    provider = RouteProvider.OSRM,
                    routeKey = "osrm:$index",
                    durationSec = duration,
                    distanceMeters = distance,
                    path = path,
                    steps = steps,
                    hasRealTimeTraffic = false,
                    sourceNote = "OSRM 公共演示服务 · OpenStreetMap 数据 · 无实时路况",
                )
            )
        }
        return result
    }

    private fun parseCoordinates(coords: JSONArray): List<LatLng> {
        val points = ArrayList<LatLng>(coords.length())
        for (i in 0 until coords.length()) {
            val pair = coords.optJSONArray(i) ?: continue
            val lng = pair.optDouble(0, Double.NaN)
            val lat = pair.optDouble(1, Double.NaN)
            if (!lat.isNaN() && !lng.isNaN()) {
                val point = LatLng(lat, lng)
                if (points.lastOrNull() != point) points.add(point)
            }
        }
        return points
    }

    private fun parseSteps(legs: JSONArray?): List<RouteStep> {
        if (legs == null) return emptyList()
        val result = mutableListOf<RouteStep>()
        var totalSteps = 0
        for (legIndex in 0 until legs.length()) {
            totalSteps += legs.optJSONObject(legIndex)?.optJSONArray("steps")?.length() ?: 0
        }
        var globalIndex = 0
        for (legIndex in 0 until legs.length()) {
            val steps = legs.optJSONObject(legIndex)?.optJSONArray("steps") ?: continue
            for (i in 0 until steps.length()) {
                val step = steps.optJSONObject(i) ?: continue
                val index = globalIndex++
                val maneuver = step.optJSONObject("maneuver") ?: JSONObject()
                val kind = maneuver.optString("type")
                val modifier = maneuver.optString("modifier").takeIf { it.isNotBlank() }
                val name = step.optString("name")
                val ref = step.optString("ref")
                val distance = step.optDouble("distance", 0.0).roundToInt()
                val duration = ceil(step.optDouble("duration", 0.0)).toInt()
                // OSRM inserts arrive/depart pairs at intermediate waypoints.
                // The arrival is synthetic, but a positive depart distance is
                // real road distance on the previous step; keep it there so
                // step distances still add up to the route distance.
                if (kind == "depart" && index != 0) {
                    if (distance > 0 && result.isNotEmpty()) {
                        val last = result.removeAt(result.lastIndex)
                        result.add(
                            last.copy(
                                distanceMeters = last.distanceMeters + distance,
                                durationSec = last.durationSec + duration,
                            )
                        )
                    }
                    continue
                }
                if (kind == "arrive" && index != totalSteps - 1) continue
                if (kind != "arrive" && distance < 1) continue
                val instruction = instructionFor(kind, modifier, name)
                val action = when (kind) {
                    "depart", "arrive" -> kind
                    "turn", "end of road" -> if (modifier == "uturn") "uturn" else "turn"
                    "fork" -> "fork"
                    "merge" -> "merge"
                    "on ramp" -> "on ramp"
                    "off ramp" -> "off ramp"
                    "roundabout", "exit roundabout", "roundabout turn" -> "roundabout"
                    else -> kind
                }
                val polyline = parseCoordinates(step.optJSONObject("geometry")?.optJSONArray("coordinates") ?: JSONArray())
                val (laneCount, limitedLaneGuidance) = laneGuidance(step)
                result.add(
                    RouteStep(
                        instruction = instruction,
                        road = name,
                        distanceMeters = distance.coerceAtLeast(0),
                        durationSec = duration.coerceAtLeast(0),
                        action = action,
                        modifier = modifier,
                        expressway = expresswayRegex.containsMatchIn(name) || expresswayRegex.containsMatchIn(ref),
                        polyline = polyline,
                        maneuverAtStart = true,
                        laneCount = laneCount,
                        limitedLaneGuidance = limitedLaneGuidance,
                    )
                )
            }
        }
        return result
    }

    /**
     * OSRM can expose lane guidance on the final intersection of a step. The
     * public demo server often omits it; when present, it describes the
     * approach lanes for the manoeuvre at the next step boundary.
     */
    private fun laneGuidance(step: JSONObject): Pair<Int?, Boolean> {
        val intersections = step.optJSONArray("intersections") ?: return null to false
        for (i in intersections.length() - 1 downTo 0) {
            val intersection = intersections.optJSONObject(i) ?: continue
            val lanes = intersection.optJSONArray("lanes") ?: continue
            if (lanes.length() == 0) continue
            var validCount = 0
            for (j in 0 until lanes.length()) {
                if (lanes.optJSONObject(j)?.optBoolean("valid", false) == true) validCount++
            }
            val limited = lanes.length() > 1 && validCount in 1 until lanes.length()
            return lanes.length() to limited
        }
        return null to false
    }

    private fun instructionFor(kind: String, modifier: String?, name: String): String {
        val modifierValue = modifier.orEmpty()
        val target = name.ifBlank { "前方道路" }
        val direction = when (modifierValue) {
            "left" -> "左转"
            "right" -> "右转"
            "slight left" -> "向左前方"
            "slight right" -> "向右前方"
            "sharp left" -> "向左后方"
            "sharp right" -> "向右后方"
            "straight" -> "直行"
            "uturn" -> "掉头"
            else -> "转弯"
        }
        val side = when (modifierValue) {
            "left" -> "靠左"
            "right" -> "靠右"
            else -> ""
        }
        return when (kind) {
            "depart" -> if (name.isNotBlank()) "从$name 出发" else "出发"
            "arrive" -> "到达目的地"
            "on ramp" -> "${side}驶入匝道"
            "off ramp" -> "${side}驶出匝道"
            "merge" -> "汇入$target"
            "fork" -> "${side.ifBlank { "沿当前道路" }}行驶" + if (name.isNotBlank()) "进入$name" else ""
            "roundabout", "roundabout turn" -> if (name.isNotBlank()) "进入环岛，从$name 驶出" else "进入环岛"
            "exit roundabout" -> "从环岛驶出，进入$target"
            "new name" -> "继续直行进入$target"
            "continue" -> if (modifierValue == "uturn") "掉头，沿$target 行驶" else "沿$target 继续行驶"
            "end of road" -> "${direction}进入$target"
            "turn" -> "${direction}进入$target"
            else -> "沿$target 行驶"
        }
    }

    companion object {
        private val expresswayRegex = Regex("高速|高架|快速路|快速干道|中环路|外环路|绕城")
    }
}

class RouteServiceException(message: String) : Exception(message)
