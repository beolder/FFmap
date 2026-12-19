package com.ffmap.app.data

import com.ffmap.app.geo.CoordinateTransform
import com.ffmap.app.geo.RouteGeometry
import com.ffmap.app.model.LatLng
import com.ffmap.app.model.SearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class GeocodeOutcome(
    val results: List<SearchResult>,
    val warning: String? = null,
)

class GeocodingService {
    private var lastNominatimCallAt = 0L
    private var lastPhotonCallAt = 0L

    suspend fun search(query: String, amapKey: String): GeocodeOutcome = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext GeocodeOutcome(emptyList())

        val failures = mutableListOf<String>()
        val key = amapKey.trim()
        if (key.isNotEmpty()) {
            try {
                val amapResults = searchAmap(trimmed, key)
                if (amapResults.isNotEmpty()) {
                    return@withContext GeocodeOutcome(amapResults)
                }
                failures += "高德未找到匹配地点"
            } catch (e: Exception) {
                failures += "高德搜索不可用：${Networking.friendlyError(e, "请求失败")}"
            }
        }

        try {
            val results = searchNominatim(trimmed)
            if (results.isNotEmpty()) {
                val warning = when {
                    failures.isNotEmpty() -> failures.joinToString("；")
                    else -> null
                }
                return@withContext GeocodeOutcome(results = results, warning = warning)
            }
            failures += "Nominatim 未找到匹配地点"
        } catch (e: Exception) {
            failures += "Nominatim 不可用：${Networking.friendlyError(e, "网络异常")}"
        }

        try {
            val results = searchPhoton(trimmed)
            if (results.isNotEmpty()) {
                val warning = if (failures.isNotEmpty()) {
                    (failures + "已改用 Photon 搜索").joinToString("；")
                } else {
                    null
                }
                return@withContext GeocodeOutcome(results = results, warning = warning)
            }
            failures += "Photon 未找到匹配地点"
        } catch (e: Exception) {
            failures += "Photon 不可用：${Networking.friendlyError(e, "网络异常")}"
        }

        GeocodeOutcome(
            results = emptyList(),
            warning = failures.joinToString("；").ifBlank { "没有找到匹配地点" },
        )
    }

    private suspend fun searchAmap(query: String, key: String): List<SearchResult> {
        val url = "https://restapi.amap.com/v3/geocode/geo".toHttpUrl().newBuilder()
            .addQueryParameter("key", key)
            .addQueryParameter("address", query)
            .addQueryParameter("output", "json")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", Networking.USER_AGENT)
            .get()
            .build()
        Networking.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw RouteServiceException("HTTP ${response.code}")
            val root = JSONObject(response.body?.string().orEmpty())
            if (root.optString("status") != "1") {
                val info = root.optString("info").ifBlank { "未知错误" }
                throw RouteServiceException(amapSearchError(info, root.optString("infocode")))
            }
            val geocodes = root.optJSONArray("geocodes") ?: return emptyList()
            val results = mutableListOf<SearchResult>()
            for (i in 0 until geocodes.length()) {
                val item = geocodes.optJSONObject(i) ?: continue
                val location = item.optString("location")
                val parts = location.split(',')
                if (parts.size < 2) continue
                val gcjLng = parts[0].toDoubleOrNull() ?: continue
                val gcjLat = parts[1].toDoubleOrNull() ?: continue
                val wgs = CoordinateTransform.gcj02ToWgs84(gcjLat, gcjLng)
                val address = item.optString("formatted_address").ifBlank { query }
                val name = address.take(42)
                val region = listOf(
                    item.optString("province"),
                    item.optString("city").takeIf { it.isNotBlank() && it != "[]" }.orEmpty(),
                    item.optString("district"),
                ).filter { it.isNotBlank() }.joinToString(" · ")
                results += SearchResult(
                    name = name,
                    detail = if (region.isNotBlank()) "$region · 高德匹配" else "高德地图匹配",
                    point = wgs,
                )
            }
            return distinctSearchResults(results)
        }
    }

    private suspend fun searchNominatim(query: String): List<SearchResult> {
        throttleNominatim()
        val url = "https://nominatim.openstreetmap.org/search".toHttpUrl().newBuilder()
            .addQueryParameter("format", "jsonv2")
            .addQueryParameter("q", query)
            .addQueryParameter("limit", "6")
            .addQueryParameter("accept-language", "zh-CN")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", Networking.USER_AGENT)
            .header("Accept-Language", "zh-CN")
            .get()
            .build()
        Networking.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw RouteServiceException("OSM 搜索返回 HTTP ${response.code}")
            val array = JSONArray(response.body?.string().orEmpty())
            val results = mutableListOf<SearchResult>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val lat = item.optString("lat").toDoubleOrNull() ?: continue
                val lon = item.optString("lon").toDoubleOrNull() ?: continue
                val displayName = item.optString("display_name")
                val rawName = item.optString("name").ifBlank { displayName.substringBefore(",") }
                val name = rawName.ifBlank { query }
                results += SearchResult(
                    name = name.take(42),
                    detail = displayName.ifBlank { "OpenStreetMap 地点" }.take(100),
                    point = LatLng(lat, lon),
                )
            }
            return distinctSearchResults(results)
        }
    }

    private suspend fun searchPhoton(query: String): List<SearchResult> {
        throttlePhoton()
        val url = "https://photon.komoot.io/api/".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("limit", "6")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", Networking.USER_AGENT)
            .get()
            .build()
        Networking.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw RouteServiceException("Photon 搜索返回 HTTP ${response.code}")
            val root = JSONObject(response.body?.string().orEmpty())
            val features = root.optJSONArray("features") ?: return emptyList()
            val results = mutableListOf<SearchResult>()
            for (i in 0 until features.length()) {
                val feature = features.optJSONObject(i) ?: continue
                val geometry = feature.optJSONObject("geometry") ?: continue
                val coords = geometry.optJSONArray("coordinates") ?: continue
                val lng = coords.optDouble(0, Double.NaN)
                val lat = coords.optDouble(1, Double.NaN)
                if (lat.isNaN() || lng.isNaN()) continue
                val props = feature.optJSONObject("properties") ?: JSONObject()
                val streetLine = listOf(props.optString("street"), props.optString("housenumber"))
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                val name = props.optString("name").ifBlank { streetLine }.ifBlank { query }
                val detail = listOf(
                    streetLine,
                    props.optString("district"),
                    props.optString("city"),
                    props.optString("state"),
                    props.optString("country"),
                ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                results += SearchResult(
                    name = name.take(42),
                    detail = detail.ifBlank { "Photon / OpenStreetMap 地点" }.take(100),
                    point = LatLng(lat, lng),
                )
            }
            return distinctSearchResults(results)
        }
    }

    private fun distinctSearchResults(results: List<SearchResult>): List<SearchResult> {
        val kept = mutableListOf<SearchResult>()
        for (result in results) {
            val duplicate = kept.any { existing ->
                existing.name == result.name &&
                    RouteGeometry.distanceMeters(existing.point, result.point) < 500.0
            }
            if (!duplicate) kept += result
        }
        return kept.take(6)
    }

    private suspend fun throttleNominatim() {
        val waitMillis = synchronized(this) {
            val now = System.currentTimeMillis()
            val elapsed = now - lastNominatimCallAt
            lastNominatimCallAt = now
            (1_100L - elapsed).coerceAtLeast(0L)
        }
        if (waitMillis > 0) delay(waitMillis)
    }

    private suspend fun throttlePhoton() {
        val waitMillis = synchronized(this) {
            val now = System.currentTimeMillis()
            val elapsed = now - lastPhotonCallAt
            lastPhotonCallAt = now
            (1_100L - elapsed).coerceAtLeast(0L)
        }
        if (waitMillis > 0) delay(waitMillis)
    }

    private fun amapSearchError(info: String, code: String): String = when (code) {
        "10001", "10002", "10005", "10006", "10007", "10008", "10009", "10010" ->
            "Key 无效或权限不足"
        "10003" -> "今日配额已用完"
        "10004" -> "请求过于频繁"
        else -> info.ifBlank { "错误码 $code" }
    }
}
