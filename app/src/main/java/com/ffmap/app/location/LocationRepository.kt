package com.ffmap.app.location

import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.ffmap.app.model.LatLng
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class LocationFix(
    val point: LatLng,
    val accuracyMeters: Float,
    val bearingDegrees: Float?,
    val speedMps: Float?,
    val timeMillis: Long,
    val provider: String,
)

object LocationRepository {
    private val _fix = MutableStateFlow<LocationFix?>(null)
    val fix: StateFlow<LocationFix?> = _fix.asStateFlow()

    fun update(location: Location) {
        if (!location.hasAccuracy() || location.accuracy.isNaN()) return
        val incoming = LocationFix(
            point = LatLng(location.latitude, location.longitude),
            accuracyMeters = location.accuracy,
            bearingDegrees = location.bearing.takeIf { location.hasBearing() && it >= 0f },
            speedMps = location.speed.takeIf { location.hasSpeed() && it >= 0f },
            timeMillis = location.time,
            provider = location.provider.orEmpty(),
        )
        val current = _fix.value
        if (current == null || incoming.timeMillis >= current.timeMillis) {
            _fix.value = incoming
        }
    }

    fun clear() {
        _fix.value = null
    }
}

object LocationPermissionHelper {
    fun hasFineLocation(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    fun hasAnyLocation(context: Context): Boolean =
        hasFineLocation(context) ||
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    fun locationManager(context: Context): LocationManager =
        context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    /**
     * GPS requires fine permission; the network provider also works with
     * coarse-only permission. Only providers that are currently enabled are
     * returned.
     */
    fun enabledProviders(context: Context): List<String> {
        val manager = locationManager(context)
        val fine = hasFineLocation(context)
        if (!hasAnyLocation(context)) return emptyList()
        val candidates = buildList {
            if (fine) add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }
        return candidates.filter { provider ->
            runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
        }
    }
}
