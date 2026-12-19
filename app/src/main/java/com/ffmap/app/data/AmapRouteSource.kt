package com.ffmap.app.data

import com.ffmap.app.geo.CoordinateTransform
import com.ffmap.app.geo.RouteGeometry
import com.ffmap.app.model.LatLng
import com.ffmap.app.model.RouteOption
import com.ffmap.app.model.RouteProvider
import com.ffmap.app.model.RouteStep
import com.ffmap.app.model.TrafficSegment
import com.ffmap.app.model.TrafficStatus
import com.ffmap.app.domain.RouteAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

data class AmapFetchResult(
    val routes: List<RouteOption>,
    val warnings: List<String>,
)

/**
 * AMap (高德) Web Service driving route source.
 *
 * Requests the "fastest", "avoid congestion" and "multi-strategy avoid
 * congestion" policies, then converts GCJ-02 geometry back to WGS-84. The
 * per-step `tmcs` traffic snapshots are turned into sub-polylines so the map
 * can draw slow/congested sections in colour.
 */
class AmapRouteSource {
    private data class Strategy(val id: Int, val label: String)

    private val strategies = listOf(
        Strategy(0, "速度优先"),
        Strategy(4, "躲避拥堵"),
        Strategy(10, "多策略 · 躲避拥堵"),
    )

    suspend fun fetchRoutes(
        origin: LatLng,
        destination: LatLng,
        key: String,
    ): AmapFetchResult = withContext(Dispatchers.IO) {
        val gcjOrigin = CoordinateTransform.wgs84ToGcj02(origin)
        val gcjDestination = CoordinateTransform.wgs84ToGcj02(destination)
        val routes = mutableListOf<RouteOption>()
        val warnings = mutableListOf<String>()
        var fatalKeyProblem = false

        for (strategy in strategies) {
            if (fatalKeyProblem) break
            try {
                val callResult = fetchStrategy(
                    origin = gcjOrigin,
                    destination = gcjDestination,
                    key = key,
                    strategy = strategy,
                )
                routes += callResult.routes
                warnings += callResult.warnings
                fatalKeyProblem = callResult.fatalKeyProblem
            } catch (e: Exception) {
                warnings += "高德「${strategy.label}」策略失败：${friendlyError(e.message)}"
            }
        }
        AmapFetchResult(routes = routes, warnings = warnings)
    }

    private data class StrategyResult(
        val routes: List<RouteOption>,
        val warnings: List<String>,
        val fatalKeyProblem: Boolean,
    )

    private fun fetchStrategy(
        origin: LatLng,
        destination: LatLng,
        key: String,
        strategy: Strategy,
    ): StrategyResult {
        val url = "https://restapi.amap.com/v3/direction/driving".toHttpUrl().newBuilder()
            .addQueryParameter("key", key)
            .addQueryParameter("origin", formatCoord(origin))
            .addQueryParameter("destination", formatCoord(destination))
            .addQueryParameter("strategy", strategy.id.toString())
            .addQueryParameter("extensions", "all")
            .addQueryParameter("output", "json")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", Networking.USER_AGENT)
            .get()
            .build()

        Networking.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                return StrategyResult(
                    routes = emptyList(),
                    warnings = listOf("高德服务返回 HTTP ${response.code}"),
                    fatalKeyProblem = response.code == 401 || response.code == 403,
                )
            }
            val body = response.body?.string().orEmpty()
            val root = JSONObject(body)
            if (root.optString("status") != "1") {
                val info = root.optString("info").ifBlank { "未知错误" }
                val code = root.optString("infocode")
                return StrategyResult(
                    routes = emptyList(),
                    warnings = listOf(amapFriendlyError(info, code)),
                    fatalKeyProblem = isKeyProblem(code),
                )
            }
            val paths = root.optJSONObject("route")?.optJSONArray("paths") ?: JSONArray()
            val routes = mutableListOf<RouteOption>()
            val warnings = mutableListOf<String>()
            for (index in 0 until paths.length()) {
                val path = paths.optJSONObject(index) ?: continue
                val route = parsePath(path, strategy, index)
                if (route != null) {
                    routes += route
                } else {
                    warnings += "高德的某条路线缺少几何数据，已忽略"
                }
            }
            return StrategyResult(routes = routes, warnings = warnings, fatalKeyProblem = false)
        }
    }

    private fun parsePath(path: JSONObject, strategy: Strategy, index: Int): RouteOption? {
        val stepsArray = path.optJSONArray("steps") ?: return null
        val steps = mutableListOf<RouteStep>()
        val segments = mutableListOf<TrafficSegment>()
        val routePoints = mutableListOf<LatLng>()
        var stepTrafficLights = 0
        var stepTolls = 0.0

        for (i in 0 until stepsArray.length()) {
            val stepObj = stepsArray.optJSONObject(i) ?: continue
            val stepPoints = parsePolyline(stepObj.optString("polyline"))
            val stepDistance = stepObj.optString("distance").toIntOrNull()
                ?: stepObj.optDouble("distance", 0.0).roundToInt()
            val stepDuration = stepObj.optString("duration").toDoubleOrNull()?.let { ceil(it).toInt() }
                ?: stepObj.optDouble("duration", 0.0).let { ceil(it).toInt() }
            val road = stepObj.optString("road")
            val instruction = stepObj.optString("instruction")
            val action = stepObj.optString("action")
            val expressway = expresswayRegex.containsMatchIn(road) ||
                expresswayRegex.containsMatchIn(instruction) && action.contains("驶入")
            val step = RouteStep(
                instruction = instruction,
                road = road,
                distanceMeters = stepDistance.coerceAtLeast(0),
                durationSec = stepDuration.coerceAtLeast(0),
                action = action,
                modifier = modifierForAction(action),
                expressway = expressway,
                polyline = stepPoints,
            )
            steps += step
            stepTrafficLights += stepObj.optString("traffic_lights").toIntOrNull() ?: 0
            stepTolls += stepObj.optString("tolls").toDoubleOrNull() ?: 0.0
            appendDistinct(routePoints, stepPoints)
            segments += trafficSegmentsForStep(stepObj, stepPoints)
        }

        if (routePoints.size < 2) {
            appendDistinct(routePoints, parsePolyline(path.optString("polyline")))
        }
        if (routePoints.size < 2) return null

        val duration = path.optString("duration").toDoubleOrNull()?.let { ceil(it).toInt() }
            ?: ceil(path.optDouble("duration", 0.0)).toInt()
        val distance = path.optString("distance").toDoubleOrNull()?.roundToInt()
            ?: path.optDouble("distance", 0.0).roundToInt()
        if (duration <= 0 || distance <= 0) return null

        val tolls = path.optString("tolls").toDoubleOrNull() ?: stepTolls
        val trafficLights = path.optString("traffic_lights").toIntOrNull() ?: stepTrafficLights

        val mergedSegments = RouteAnalyzer.mergeTrafficSegments(segments)
        val routeId = "amap_${strategy.id}_$index"
        return RouteOption(
            id = routeId,
            provider = RouteProvider.AMAP,
            routeKey = "amap:${strategy.id}:$index",
            durationSec = duration,
            distanceMeters = distance,
            tollYuan = tolls,
            trafficLights = trafficLights,
            path = routePoints,
            trafficSegments = mergedSegments,
            steps = steps,
            hasRealTimeTraffic = mergedSegments.any { it.status != TrafficStatus.UNKNOWN },
            sourceNote = "高德 Web 服务 · 策略：${strategy.label}",
        )
    }

    private fun trafficSegmentsForStep(stepObj: JSONObject, stepPoints: List<LatLng>): List<TrafficSegment> {
        if (stepPoints.size < 2) return emptyList()
        val tmcs = stepObj.optJSONArray("tmcs") ?: return emptyList()
        if (tmcs.length() == 0) return emptyList()
        val totalLength = RouteGeometry.pathLengthMeters(stepPoints)
        if (totalLength <= 0.0) return emptyList()

        val entries = mutableListOf<Pair<TrafficStatus, Double>>()
        for (i in 0 until tmcs.length()) {
            val obj = tmcs.optJSONObject(i) ?: continue
            val nested = obj.optJSONObject("tmc")
            val statusRaw = obj.optString("tmc_status").ifBlank {
                obj.optString("status").ifBlank { nested?.optString("status").orEmpty() }
            }
            val distanceRaw = obj.optString("tmc_distance").toDoubleOrNull()
                ?: obj.optString("distance").toDoubleOrNull()
                ?: nested?.optString("distance")?.toDoubleOrNull()
                ?: 0.0
            entries += mapTrafficStatus(statusRaw) to distanceRaw
        }
        if (entries.isEmpty()) return emptyList()

        val knownDistances = entries.sumOf { it.second.coerceAtLeast(0.0) }
        val fallbackEach = if (knownDistances <= 0.0) totalLength / entries.size else 0.0
        var cursor = 0.0
        val segments = mutableListOf<TrafficSegment>()
        for ((status, rawDistance) in entries) {
            val length = if (fallbackEach > 0.0) fallbackEach else rawDistance.coerceAtLeast(0.0)
            if (length <= 0.0 || cursor >= totalLength) continue
            val end = (cursor + length).coerceAtMost(totalLength)
            if (end - cursor < 0.5) {
                cursor = end
                continue
            }
            if (status == TrafficStatus.UNKNOWN) {
                cursor = end
                continue
            }
            val points = RouteGeometry.sliceByMeters(stepPoints, cursor, end)
            if (points.size >= 2) segments += TrafficSegment(points, status)
            cursor = end
        }
        return segments
    }

    private fun parsePolyline(polyline: String): List<LatLng> {
        if (polyline.isBlank()) return emptyList()
        val result = mutableListOf<LatLng>()
        for (pair in polyline.split(';')) {
            val parts = pair.split(',')
            if (parts.size < 2) continue
            val gcjLng = parts[0].trim().toDoubleOrNull() ?: continue
            val gcjLat = parts[1].trim().toDoubleOrNull() ?: continue
            val wgs = CoordinateTransform.gcj02ToWgs84(gcjLat, gcjLng)
            if (result.lastOrNull() != wgs) result += wgs
        }
        return result
    }

    private fun appendDistinct(target: MutableList<LatLng>, points: List<LatLng>) {
        for (point in points) {
            if (target.lastOrNull() != point) target += point
        }
    }

    private fun mapTrafficStatus(raw: String): TrafficStatus = when {
        raw.contains("严重") -> TrafficStatus.SEVERE
        raw.contains("拥堵") -> TrafficStatus.CONGESTED
        raw.contains("缓行") || raw.contains("slow", ignoreCase = true) -> TrafficStatus.SLOW
        raw.contains("畅通") || raw.contains("smooth", ignoreCase = true) -> TrafficStatus.SMOOTH
        else -> TrafficStatus.UNKNOWN
    }

    private fun modifierForAction(action: String): String? = when {
        action.contains("掉头") -> "uturn"
        action.contains("左后方") -> "sharp left"
        action.contains("右后方") -> "sharp right"
        action.contains("左前方") || action.contains("向左前方") -> "slight left"
        action.contains("右前方") || action.contains("向右前方") -> "slight right"
        action.contains("左转") -> "left"
        action.contains("右转") -> "right"
        action.contains("直行") -> "straight"
        else -> null
    }

    private fun formatCoord(point: LatLng): String =
        String.format(Locale.US, "%.6f,%.6f", point.lng, point.lat)

    private fun isKeyProblem(infoCode: String): Boolean =
        infoCode in setOf("10001", "10002", "10005", "10006", "10007", "10008", "10009", "10010", "10012", "10013")

    private fun amapFriendlyError(info: String, code: String): String {
        val reason = when (code) {
            "10001", "10002", "10005", "10006", "10007", "10008", "10009", "10010" ->
                "Key 无效或权限不足，请检查高德 Web 服务 Key 和 IP 白名单"
            "10003" -> "今日调用配额已用完"
            "10004" -> "请求过于频繁，请稍后再试"
            "10021", "10022", "10023" -> "请求参数有误"
            else -> info.ifBlank { "错误码 $code" }
        }
        return "高德：$reason"
    }

    private fun friendlyError(message: String?): String {
        if (message.isNullOrBlank()) return "网络请求失败"
        return message.take(80)
    }

    companion object {
        private val expresswayRegex = Regex("高速|高架|快速路|快速干道|中环路|外环路|绕城")
    }
}
