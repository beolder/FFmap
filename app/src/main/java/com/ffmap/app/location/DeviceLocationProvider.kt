package com.ffmap.app.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import com.ffmap.app.model.LatLng

/**
 * Foreground/on-screen location updates. During live navigation the
 * foreground service takes over so updates continue with the screen off.
 */
@SuppressLint("MissingPermission")
class DeviceLocationProvider(private val context: Context) {
    private val manager = LocationPermissionHelper.locationManager(context)
    private var updatesListener: LocationListener? = null
    private var singleListeners: MutableList<LocationListener> = mutableListOf()

    fun hasPermission(): Boolean = LocationPermissionHelper.hasAnyLocation(context)

    fun publishBestLastKnown(): LocationFix? {
        if (!hasPermission()) return null
        var bestLocation: Location? = null
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        for (provider in providers) {
            val location = runCatching { manager.getLastKnownLocation(provider) }.getOrNull() ?: continue
            if (bestLocation == null || isBetter(location, bestLocation)) bestLocation = location
        }
        return bestLocation?.let { location ->
            LocationRepository.update(location)
            LocationRepository.fix.value
        }
    }

    private fun isBetter(candidate: Location, current: Location): Boolean {
        val candidateAge = System.currentTimeMillis() - candidate.time
        val currentAge = System.currentTimeMillis() - current.time
        if (candidateAge < 60_000 && currentAge > 300_000) return true
        if (candidateAge > 300_000 && currentAge < 60_000) return false
        return if (candidate.hasAccuracy() && current.hasAccuracy()) {
            candidate.accuracy < current.accuracy
        } else {
            candidate.time > current.time
        }
    }

    /**
     * Ask both enabled providers for one fresh fix. Each provider removes its
     * listener automatically after delivering the first location.
     */
    fun requestFreshFix() {
        if (!hasPermission()) return
        stopSingleRequests()
        for (provider in LocationPermissionHelper.enabledProviders(context)) {
            if (provider == LocationManager.PASSIVE_PROVIDER) continue
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    LocationRepository.update(location)
                }

                override fun onProviderEnabled(provider: String) = Unit
                override fun onProviderDisabled(provider: String) = Unit

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
            }
            singleListeners += listener
            runCatching {
                manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
            }
        }
    }

    fun startUpdates() {
        if (!hasPermission()) return
        stopUpdates()
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                LocationRepository.update(location)
            }

            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        updatesListener = listener
        for (provider in LocationPermissionHelper.enabledProviders(context)) {
            if (provider == LocationManager.PASSIVE_PROVIDER) continue
            runCatching {
                manager.requestLocationUpdates(provider, 2_000L, 5f, listener, Looper.getMainLooper())
            }
        }
    }

    fun stopUpdates() {
        updatesListener?.let { listener ->
            runCatching { manager.removeUpdates(listener) }
        }
        updatesListener = null
        stopSingleRequests()
    }

    private fun stopSingleRequests() {
        for (listener in singleListeners) {
            runCatching { manager.removeUpdates(listener) }
        }
        singleListeners.clear()
    }

    fun distanceMeters(from: LatLng, to: LatLng): Double {
        val results = FloatArray(1)
        Location.distanceBetween(from.lat, from.lng, to.lat, to.lng, results)
        return results[0].toDouble()
    }
}
