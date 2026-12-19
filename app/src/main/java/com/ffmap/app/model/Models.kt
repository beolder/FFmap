package com.ffmap.app.model

enum class MapStyle { AMAP, OSM }

enum class RouteProvider { DEMO, AMAP, OSRM }

enum class SortMode { FASTEST, EASIEST, LESS_CONGESTION }

enum class TrafficStatus {
    UNKNOWN,
    SMOOTH,
    SLOW,
    CONGESTED,
    SEVERE
}

data class LatLng(val lat: Double, val lng: Double)

data class Place(
    val name: String,
    val detail: String = "",
    val point: LatLng,
)

data class SearchResult(
    val name: String,
    val detail: String,
    val point: LatLng,
)

data class TrafficSegment(
    val points: List<LatLng>,
    val status: TrafficStatus,
)

data class RouteStep(
    val instruction: String,
    val road: String = "",
    val distanceMeters: Int,
    val durationSec: Int = 0,
    val action: String = "",
    val modifier: String? = null,
    val expressway: Boolean = false,
    val polyline: List<LatLng> = emptyList(),
)

data class RouteMetrics(
    val easeScore: Int = 0,
    val trafficDelaySec: Int = 0,
    val congestionBurden: Double = 0.0,
    val slowMeters: Int = 0,
    val congestedMeters: Int = 0,
    val severeMeters: Int = 0,
    val expresswayMeters: Int = 0,
    val turns: Int = 0,
    val uturns: Int = 0,
    val exitRejoin: Boolean = false,
    val hasTrafficData: Boolean = false,
    val trafficLights: Int = 0,
)

data class RouteOption(
    val id: String,
    val provider: RouteProvider,
    val routeKey: String,
    val titleOverride: String? = null,
    val title: String = "",
    val tags: List<String> = emptyList(),
    val durationSec: Int,
    val distanceMeters: Int,
    val tollYuan: Double = 0.0,
    val trafficLights: Int = 0,
    val path: List<LatLng>,
    val trafficSegments: List<TrafficSegment> = emptyList(),
    val steps: List<RouteStep> = emptyList(),
    val hasRealTimeTraffic: Boolean = false,
    val metrics: RouteMetrics = RouteMetrics(),
    val sourceNote: String = "",
)

data class NavigationState(
    val routeId: String,
    val progress: Double,
    val currentPoint: LatLng,
    val headingDegrees: Double?,
    val remainingDistanceMeters: Int,
    val remainingDurationSec: Int,
    val isSimulation: Boolean,
    val arrived: Boolean = false,
    val updatedAtMillis: Long = System.currentTimeMillis(),
)

data class AppSettings(
    val amapKey: String = "",
    val mapStyle: MapStyle = MapStyle.AMAP,
    val autoReroute: Boolean = true,
)

data class NavigationInstruction(
    val instruction: String,
    val road: String,
    val distanceToStepMeters: Int,
    val action: String,
    val modifier: String?,
)
