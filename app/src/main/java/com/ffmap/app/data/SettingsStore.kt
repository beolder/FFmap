package com.ffmap.app.data

import android.content.Context
import com.ffmap.app.model.AppSettings
import com.ffmap.app.model.MapStyle

class SettingsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("ffmap_settings", Context.MODE_PRIVATE)

    fun load(): AppSettings = AppSettings(
        amapKey = prefs.getString(KEY_AMAP, "").orEmpty(),
        mapStyle = runCatching {
            MapStyle.valueOf(prefs.getString(KEY_MAP_STYLE, MapStyle.AMAP.name).orEmpty())
        }.getOrDefault(MapStyle.AMAP),
        autoReroute = prefs.getBoolean(KEY_AUTO_REROUTE, true),
    )

    fun save(settings: AppSettings) {
        prefs.edit()
            .putString(KEY_AMAP, settings.amapKey.trim())
            .putString(KEY_MAP_STYLE, settings.mapStyle.name)
            .putBoolean(KEY_AUTO_REROUTE, settings.autoReroute)
            .apply()
    }

    fun wasLocationRequested(): Boolean = prefs.getBoolean(KEY_LOCATION_REQUESTED, false)

    fun markLocationRequested() {
        prefs.edit().putBoolean(KEY_LOCATION_REQUESTED, true).apply()
    }

    companion object {
        private const val KEY_AMAP = "amap_web_key"
        private const val KEY_MAP_STYLE = "map_style"
        private const val KEY_AUTO_REROUTE = "auto_reroute"
        private const val KEY_LOCATION_REQUESTED = "location_requested_once"
    }
}
