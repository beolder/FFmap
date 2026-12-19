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
import java.util.concurrent.TimeUnit

data class GeocodeOutcome(
    val results: List<SearchResult>,
    val warning: String? = null,
)

class GeocodingService {
    private var lastNominatimCallAt = 0L
    private var lastPhotonCallAt = 0L
    // Resolving the current city is an optional relevance hint. Do not let a
    // slow reverse-geocode keep the whole search waiting for the full timeout.
    private val cityClient = Networking.client.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(7, TimeUnit.SECONDS)
        .build()

    suspend fun search(
        query: String,
        amapKey: String,
        near: LatLng? = null,
    ): GeocodeOutcome = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext GeocodeOutcome(emptyList())

        val failures = mutableListOf<String>()
        val key = amapKey.trim()
        if (key.isNotEmpty()) {
            val city = near?.let { runCatching { amapCity(key, it) }.getOrNull() }
            var amapFailure: String? = null
            try {
                val poiResults = searchAmapPoi(trimmed, key, city)
                if (poiResults.isNotEmpty()) {
                    return@withContext GeocodeOutcome(poiResults)
                }
                amapFailure = "高德未找到匹配地点"
            } catch (e: Exception) {
                amapFailure = "高德地点搜索不可用：${Networking.friendlyError(e, "请求失败")}"
            }
            try {
                // Structured addresses work better through geocoding; POI
                // search remains the primary path for names and landmarks.
                val amapResults = searchAmap(trimmed, key, city)
                if (amapResults.isNotEmpty()) {
                    return@withContext GeocodeOutcome(amapResults)
                }
            } catch (e: Exception) {
                val geocodeFailure = "高德地址匹配不可用：${Networking.friendlyError(e, "请求失败")}"
                amapFailure = listOfNotNull(amapFailure, geocodeFailure).joinToString("；")
            }
            amapFailure?.let { failures += it }
        }

        try {
            val results = searchNominatim(trimmed, near)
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
            val results = searchPhoton(trimmed, near)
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

    private fun amapCity(key: String, near: LatLng): String? {
        val gcj = CoordinateTransform.wgs84ToGcj02(near.lat, near.lng)
        val url = "https://restapi.amap.com/v3/geocode/regeo".toHttpUrl().newBuilder()
            .addQueryParameter("key", key)
            .addQueryParameter("location", "${gcj.lng},${gcj.lat}")
            .addQueryParameter("extensions", "base")
            .addQueryParameter("output", "json")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", Networking.USER_AGENT)
            .get()
            .build()
        cityClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw RouteServiceException("HTTP ${response.code}")
            val root = JSONObject(response.body?.string().orEmpty())
            if (root.optString("status") != "1") {
                val info = root.optString("info").ifBlank { "未知错误" }
                throw RouteServiceException(amapSearchError(info, root.optString("infocode")))
            }
            val component = root.optJSONObject("regeocode")?.optJSONObject("addressComponent")
                ?: return null
            val cityCode = component.optString("citycode").takeIf { it.isNotBlank() && it != "[]" }
            if (cityCode != null) return cityCode
            val cityName = component.optString("city").takeIf { it.isNotBlank() && it != "[]" }
            return cityName ?: component.optString("province").takeIf { it.isNotBlank() && it != "[]" }
        }
    }

    private suspend fun searchAmapPoi(
        query: String,
        key: String,
        city: String?,
    ): List<SearchResult> {
        val builder = "https://restapi.amap.com/v3/place/text".toHttpUrl().newBuilder()
            .addQueryParameter("key", key)
            .addQueryParameter("keywords", query)
            .addQueryParameter("offset", "10")
            .addQueryParameter("page", "1")
            .addQueryParameter("extensions", "base")
            .addQueryParameter("output", "json")
        if (!city.isNullOrBlank()) {
            // Bias results toward the current city without hiding a clearly
            // out-of-town place the user typed explicitly.
            builder.addQueryParameter("city", city)
            builder.addQueryParameter("citylimit", "false")
        }
        val request = Request.Builder()
            .url(builder.build())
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
            val pois = root.optJSONArray("pois") ?: return emptyList()
            val results = mutableListOf<SearchResult>()
            for (i in 0 until pois.length()) {
                val item = pois.optJSONObject(i) ?: continue
                val location = item.optString("location")
                val parts = location.split(',')
                if (parts.size < 2) continue
                val gcjLng = parts[0].toDoubleOrNull() ?: continue
                val gcjLat = parts[1].toDoubleOrNull() ?: continue
                val name = item.optString("name").trim().take(42)
                if (name.isEmpty()) continue
                val wgs = CoordinateTransform.gcj02ToWgs84(gcjLat, gcjLng)
                val address = item.optString("address").takeUnless { it.isBlank() || it == "[]" }
                val region = listOf(
                    item.optString("pname"),
                    item.optString("cityname"),
                    item.optString("adname"),
                    address.orEmpty(),
                ).filter { it.isNotBlank() && it != "[]" }.distinct().joinToString(" · ")
                results += SearchResult(
                    name = name,
                    detail = if (region.isNotBlank()) "$region · 高德地点" else "高德地点匹配",
                    point = wgs,
                )
            }
            return distinctSearchResults(results)
        }
    }

    private suspend fun searchAmap(query: String, key: String, city: String?): List<SearchResult> {
        val builder = "https://restapi.amap.com/v3/geocode/geo".toHttpUrl().newBuilder()
            .addQueryParameter("key", key)
            .addQueryParameter("address", query)
            .addQueryParameter("output", "json")
        if (!city.isNullOrBlank()) {
            builder.addQueryParameter("city", city)
        }
        val request = Request.Builder()
            .url(builder.build())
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

    private suspend fun searchNominatim(query: String, near: LatLng?): List<SearchResult> {
        throttleNominatim()
        val builder = "https://nominatim.openstreetmap.org/search".toHttpUrl().newBuilder()
            .addQueryParameter("format", "jsonv2")
            .addQueryParameter("q", query)
            .addQueryParameter("limit", "6")
            .addQueryParameter("accept-language", "zh-CN")
        if (near != null) {
            val left = (near.lng - 2.0).coerceAtLeast(-180.0)
            val right = (near.lng + 2.0).coerceAtMost(180.0)
            val top = (near.lat + 1.2).coerceAtMost(90.0)
            val bottom = (near.lat - 1.2).coerceAtLeast(-90.0)
            builder.addQueryParameter("viewbox", "$left,$top,$right,$bottom")
            builder.addQueryParameter("bounded", "0")
        }
        val request = Request.Builder()
            .url(builder.build())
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

    private suspend fun searchPhoton(query: String, near: LatLng?): List<SearchResult> {
        throttlePhoton()
        val builder = "https://photon.komoot.io/api/".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("limit", "6")
        if (near != null) {
            builder.addQueryParameter("lat", near.lat.toString())
            builder.addQueryParameter("lon", near.lng.toString())
            builder.addQueryParameter("zoom", "10")
        }
        val request = Request.Builder()
            .url(builder.build())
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
