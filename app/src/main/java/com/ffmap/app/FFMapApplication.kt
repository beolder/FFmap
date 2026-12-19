package com.ffmap.app

import android.app.Application
import com.ffmap.app.data.GeocodingService
import com.ffmap.app.data.RoutePlanner
import com.ffmap.app.data.SettingsStore

class FFMapApplication : Application() {
    lateinit var settingsStore: SettingsStore
        private set
    lateinit var routePlanner: RoutePlanner
        private set
    lateinit var geocodingService: GeocodingService
        private set

    override fun onCreate() {
        super.onCreate()
        settingsStore = SettingsStore(this)
        routePlanner = RoutePlanner()
        geocodingService = GeocodingService()
    }
}
