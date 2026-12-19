package com.ffmap.app.data

import com.ffmap.app.domain.RouteAnalyzer
import com.ffmap.app.domain.RouteDeduplicator
import com.ffmap.app.geo.RouteGeometry
import com.ffmap.app.model.LatLng
import com.ffmap.app.model.RouteOption
import com.ffmap.app.model.RouteProvider

data class PlanResult(
    val routes: List<RouteOption>,
    val source: RouteProvider,
    val warning: String? = null,
    val error: String? = null,
)

class RoutePlanner(
    private val amap: AmapRouteSource = AmapRouteSource(),
    private val osrm: OsrmRouteSource = OsrmRouteSource(),
) {
    suspend fun plan(origin: LatLng, destination: LatLng, amapKey: String): PlanResult {
        if (RouteGeometry.distanceMeters(origin, destination) < 35.0) {
            return PlanResult(
                routes = emptyList(),
                source = if (amapKey.isNotBlank()) RouteProvider.AMAP else RouteProvider.OSRM,
                error = "起点和终点距离太近，请重新选择目的地",
            )
        }
        val warnings = mutableListOf<String>()
        val key = amapKey.trim()
        if (key.isNotEmpty()) {
            try {
                val amapResult = amap.fetchRoutes(origin, destination, key)
                warnings += amapResult.warnings
                val routes = RouteDeduplicator.dedupe(amapResult.routes).take(5)
                if (routes.isNotEmpty()) {
                    return PlanResult(
                        routes = RouteAnalyzer.enrich(routes),
                        source = RouteProvider.AMAP,
                        warning = warnings.distinct().joinToString("；").takeIf { it.isNotBlank() },
                    )
                }
                if (amapResult.warnings.isEmpty()) {
                    warnings += "高德未返回可用路线"
                }
                warnings += "已回退到 OSRM（无实时路况）"
            } catch (e: Exception) {
                warnings += "高德路线规划失败：${Networking.friendlyError(e, "网络异常")}"
                warnings += "已回退到 OSRM（无实时路况）"
            }
        }

        return try {
            val osrmRoutes = RouteDeduplicator.dedupe(osrm.fetchRoutes(origin, destination)).take(4)
            if (osrmRoutes.isEmpty()) {
                PlanResult(
                    routes = emptyList(),
                    source = RouteProvider.OSRM,
                    error = (warnings + "没有找到可用的驾车路线").distinct().joinToString("；"),
                )
            } else {
                PlanResult(
                    routes = RouteAnalyzer.enrich(osrmRoutes),
                    source = RouteProvider.OSRM,
                    warning = warnings.distinct().joinToString("；").takeIf { it.isNotBlank() },
                )
            }
        } catch (e: Exception) {
            warnings += "OSRM 路线规划失败：${Networking.friendlyError(e, "网络异常")}"
            PlanResult(
                routes = emptyList(),
                source = RouteProvider.OSRM,
                error = warnings.distinct().joinToString("；"),
            )
        }
    }
}
