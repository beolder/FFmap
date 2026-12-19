package com.ffmap.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ffmap.app.FFMapApplication
import com.ffmap.app.data.DemoScenario
import com.ffmap.app.data.DemoData
import com.ffmap.app.data.GeocodingService
import com.ffmap.app.data.RoutePlanner
import com.ffmap.app.data.SettingsStore
import com.ffmap.app.domain.RouteAnalyzer
import com.ffmap.app.geo.RouteGeometry
import com.ffmap.app.location.DeviceLocationProvider
import com.ffmap.app.location.DriveLocationService
import com.ffmap.app.location.LocationFix
import com.ffmap.app.location.LocationPermissionHelper
import com.ffmap.app.location.LocationRepository
import com.ffmap.app.model.AppSettings
import com.ffmap.app.model.LatLng
import com.ffmap.app.model.NavigationState
import com.ffmap.app.model.Place
import com.ffmap.app.model.RouteOption
import com.ffmap.app.model.RouteProvider
import com.ffmap.app.model.SearchResult
import com.ffmap.app.model.SortMode
import com.ffmap.app.util.Formatters
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

data class AppUiState(
    val initializing: Boolean = true,
    val settings: AppSettings = AppSettings(),
    val isDemo: Boolean = true,
    val demoTitle: String = "",
    val demoNote: String = "",
    val origin: Place? = null,
    val destination: Place? = null,
    val routes: List<RouteOption> = emptyList(),
    val selectedRouteId: String? = null,
    val sortMode: SortMode = SortMode.FASTEST,
    val source: RouteProvider? = null,
    val isPlanning: Boolean = false,
    val planWarning: String? = null,
    val planError: String? = null,
    val lastPlanAtMillis: Long? = null,
    val liveLocation: LocationFix? = null,
    val locationPermission: Boolean = false,
    val locating: Boolean = false,
    val locationError: String? = null,
    val pickMode: Boolean = false,
    val navigation: NavigationState? = null,
    val navPanelExpanded: Boolean = false,
    val searchQuery: String = "",
    val searchResults: List<SearchResult> = emptyList(),
    val isSearching: Boolean = false,
    val searchWarning: String? = null,
    val searchPerformed: Boolean = false,
    val fitRevision: Int = 0,
) {
    val selectedRoute: RouteOption?
        get() = routes.firstOrNull { it.id == selectedRouteId }
}

class FFMapViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as FFMapApplication
    private val settingsStore: SettingsStore = app.settingsStore
    private val planner: RoutePlanner = app.routePlanner
    private val geocoder: GeocodingService = app.geocodingService
    private val locationProvider = DeviceLocationProvider(app)

    private val _state = MutableStateFlow(AppUiState(settings = settingsStore.load()))
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    private var demoScenario: DemoScenario? = null
    private var planJob: Job? = null
    private var searchJob: Job? = null
    private var simulationJob: Job? = null
    private var pendingUseCurrent = false
    private var providerStarted = false
    private var lastPlanAttemptAt = 0L
    private var lastPlanOrigin: LatLng? = null

    init {
        val granted = LocationPermissionHelper.hasAnyLocation(app)
        _state.update { it.copy(locationPermission = granted) }
        viewModelScope.launch {
            LocationRepository.fix.collect { fix ->
                if (fix != null) onLocationFix(fix)
            }
        }
        viewModelScope.launch { loadDemoInternal() }
        if (granted) {
            locationProvider.publishBestLastKnown()
            startLocationUpdatesIfNeeded()
        }
    }

    private suspend fun loadDemoInternal() {
        val scenario = runCatching { DemoData.load(app) }.getOrNull()
        demoScenario = scenario
        if (scenario != null) {
            _state.update { s ->
                if (s.isDemo && s.routes.isEmpty() && s.destination == null && !s.isPlanning) {
                    applyDemoState(s, scenario)
                } else {
                    s.copy(initializing = false)
                }
            }
        } else {
            _state.update {
                it.copy(
                    initializing = false,
                    isDemo = false,
                    planError = "示例数据加载失败，请搜索目的地或点击地图选点开始规划",
                )
            }
        }
    }

    private fun applyDemoState(s: AppUiState, scenario: DemoScenario): AppUiState {
        val sorted = RouteAnalyzer.sortForDisplay(scenario.routes, SortMode.FASTEST)
        return s.copy(
            initializing = false,
            isDemo = true,
            demoTitle = scenario.title,
            demoNote = scenario.dataNote,
            origin = scenario.origin,
            destination = scenario.destination,
            routes = scenario.routes,
            selectedRouteId = sorted.firstOrNull()?.id,
            sortMode = SortMode.FASTEST,
            source = RouteProvider.DEMO,
            isPlanning = false,
            planWarning = null,
            planError = null,
            navigation = null,
            navPanelExpanded = false,
            pickMode = false,
            searchQuery = "",
            searchResults = emptyList(),
            isSearching = false,
            searchWarning = null,
            searchPerformed = false,
            fitRevision = s.fitRevision + 1,
        )
    }

    fun loadDemoScenario() {
        val scenario = demoScenario
        if (scenario != null) {
            planJob?.cancel()
            searchJob?.cancel()
            simulationJob?.cancel()
            if (_state.value.navigation?.isSimulation == false) {
                DriveLocationService.stop(app)
                providerStarted = false
                startLocationUpdatesIfNeeded()
            }
            pendingUseCurrent = false
            _state.update { applyDemoState(it, scenario) }
        } else {
            viewModelScope.launch {
                loadDemoInternal()
                val loaded = demoScenario
                if (loaded != null) {
                    _state.update { applyDemoState(it, loaded) }
                }
            }
        }
    }

    fun shouldAutoRequestLocationPermission(): Boolean =
        !settingsStore.wasLocationRequested()

    fun markLocationPermissionRequested() {
        settingsStore.markLocationRequested()
    }

    fun onLocationPermissionChanged() {
        val granted = LocationPermissionHelper.hasAnyLocation(app)
        val current = _state.value
        if (!granted) {
            pendingUseCurrent = false
            locationProvider.stopUpdates()
            providerStarted = false
            _state.update {
                it.copy(
                    locationPermission = false,
                    locating = false,
                    liveLocation = null,
                    locationError = if (it.destination != null && !it.isDemo) {
                        "需要定位权限，才能从当前位置规划真实路线"
                    } else {
                        it.locationError
                    },
                )
            }
            return
        }
        _state.update { it.copy(locationPermission = true, locationError = null) }
        if ((current.navigation == null || current.navigation.isSimulation) && !providerStarted) {
            startLocationUpdatesIfNeeded()
        }
    }

    private fun startLocationUpdatesIfNeeded() {
        if (providerStarted) return
        if (!LocationPermissionHelper.hasAnyLocation(app)) return
        val nav = _state.value.navigation
        if (nav != null && !nav.isSimulation) return
        if (LocationPermissionHelper.enabledProviders(app).isEmpty()) {
            _state.update {
                it.copy(
                    locating = false,
                    locationError = "系统定位服务未开启，请到系统设置中打开定位",
                )
            }
            return
        }
        locationProvider.startUpdates()
        providerStarted = true
        locationProvider.publishBestLastKnown()
        _state.update {
            it.copy(
                locating = it.liveLocation == null,
                locationError = null,
            )
        }
        locationProvider.requestFreshFix()
    }

    private fun requestFreshLocation() {
        if (!LocationPermissionHelper.hasAnyLocation(app)) return
        if (LocationPermissionHelper.enabledProviders(app).isEmpty()) {
            _state.update {
                it.copy(
                    locating = false,
                    locationError = "系统定位服务未开启，请到系统设置中打开定位",
                )
            }
            return
        }
        _state.update { it.copy(locating = true, locationError = null) }
        locationProvider.publishBestLastKnown()
        locationProvider.requestFreshFix()
    }

    private fun placeForFix(fix: LocationFix): Place = Place(
        name = "当前位置",
        detail = "定位精度 ±${fix.accuracyMeters.roundToInt()} 米",
        point = fix.point,
    )

    private fun onLocationFix(fix: LocationFix) {
        _state.update { it.copy(liveLocation = fix, locating = false, locationError = null) }
        val s = _state.value
        if (s.isDemo) {
            if (pendingUseCurrent) {
                pendingUseCurrent = false
                useCurrentLocation()
            }
            return
        }
        if (fix.accuracyMeters > 250f) return
        val nav = s.navigation
        if (nav != null && !nav.isSimulation) {
            updateLiveNavigation(fix)
            maybeAutoReplan(fix)
            return
        }
        val destination = s.destination
        if (destination == null) {
            _state.update { it.copy(origin = placeForFix(fix)) }
            return
        }
        if (s.routes.isEmpty()) {
            val now = System.currentTimeMillis()
            val canAttempt = lastPlanAttemptAt == 0L || now - lastPlanAttemptAt >= AUTO_REPLAN_MIN_INTERVAL_MS
            if (!s.isPlanning && canAttempt) {
                startPlan(
                    origin = placeForFix(fix),
                    destination = destination,
                    clearPrevious = false,
                    keepExistingOnFailure = false,
                    fitOnSuccess = true,
                    preserveNavigation = false,
                    fromAuto = false,
                )
            }
        } else if (!s.isPlanning) {
            maybeAutoReplan(fix)
        }
    }

    private fun updateLiveNavigation(fix: LocationFix) {
        val s = _state.value
        val nav = s.navigation ?: return
        if (nav.isSimulation) return
        val route = s.routes.firstOrNull { it.id == nav.routeId } ?: return
        val updated = RouteAnalyzer.navigationState(route, fix.point, isSimulation = false)
        _state.update { current ->
            val curNav = current.navigation
            if (curNav == null || curNav.isSimulation || curNav.routeId != nav.routeId) {
                current
            } else if (curNav.arrived) {
                current
            } else {
                current.copy(navigation = updated)
            }
        }
    }

    private fun maybeAutoReplan(fix: LocationFix) {
        val s = _state.value
        if (!s.settings.autoReroute || s.isDemo || s.isPlanning) return
        val destination = s.destination ?: return
        val nav = s.navigation
        if (nav?.arrived == true) return
        if (fix.accuracyMeters > 150f) return
        val now = System.currentTimeMillis()
        if (lastPlanAttemptAt > 0L && now - lastPlanAttemptAt < AUTO_REPLAN_MIN_INTERVAL_MS) return
        val lastOrigin = lastPlanOrigin ?: s.origin?.point ?: return
        if (RouteGeometry.distanceMeters(lastOrigin, fix.point) < AUTO_REPLAN_DISTANCE_METERS) return
        val selected = s.routes.firstOrNull { it.id == s.selectedRouteId }
        startPlan(
            origin = placeForFix(fix),
            destination = destination,
            clearPrevious = false,
            keepExistingOnFailure = true,
            fitOnSuccess = false,
            preferredRouteKey = selected?.routeKey,
            preserveNavigation = nav != null && !nav.isSimulation,
            fromAuto = true,
        )
    }

    private fun startPlan(
        origin: Place,
        destination: Place,
        clearPrevious: Boolean,
        keepExistingOnFailure: Boolean,
        fitOnSuccess: Boolean,
        preserveNavigation: Boolean,
        preferredRouteKey: String? = null,
        fromAuto: Boolean = false,
    ) {
        planJob?.cancel()
        val now = System.currentTimeMillis()
        lastPlanAttemptAt = now
        lastPlanOrigin = origin.point
        val previous = _state.value
        val preferredKey = preferredRouteKey
            ?: previous.routes.firstOrNull { it.id == previous.selectedRouteId }?.routeKey
        val shouldShowOrigin = clearPrevious || !keepExistingOnFailure || previous.routes.isEmpty()

        _state.update { s ->
            s.copy(
                origin = if (shouldShowOrigin) origin else s.origin,
                destination = destination,
                routes = if (clearPrevious) emptyList() else s.routes,
                selectedRouteId = if (clearPrevious) null else s.selectedRouteId,
                source = if (clearPrevious) null else s.source,
                isPlanning = true,
                planError = null,
                planWarning = if (clearPrevious) null else s.planWarning,
                navigation = if (clearPrevious && !preserveNavigation) null else s.navigation,
                navPanelExpanded = if (clearPrevious && !preserveNavigation) false else s.navPanelExpanded,
            )
        }

        planJob = viewModelScope.launch {
            val result = planner.plan(origin.point, destination.point, _state.value.settings.amapKey)
            val preserve = preserveNavigation
            if (result.routes.isEmpty()) {
                if (keepExistingOnFailure) {
                    _state.update {
                        it.copy(
                            isPlanning = false,
                            planWarning = if (fromAuto) {
                                "自动更新失败，继续使用上次路线：${result.error ?: "没有可用路线"}"
                            } else {
                                result.error ?: "路线规划失败"
                            },
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            origin = origin,
                            destination = destination,
                            routes = emptyList(),
                            selectedRouteId = null,
                            source = result.source,
                            isPlanning = false,
                            planError = result.error ?: "路线规划失败，请稍后重试",
                            planWarning = null,
                            navigation = null,
                            navPanelExpanded = false,
                        )
                    }
                }
                return@launch
            }

            val successNow = System.currentTimeMillis()
            _state.update { current ->
                val sorted = RouteAnalyzer.sortForDisplay(result.routes, current.sortMode)
                val chosen = result.routes.firstOrNull { it.routeKey == preferredKey }
                    ?: sorted.firstOrNull()
                val navNow = current.navigation
                val newNav = if (preserve && navNow != null && chosen != null) {
                    val basePoint = if (navNow.isSimulation) {
                        navNow.currentPoint
                    } else {
                        current.liveLocation?.point ?: navNow.currentPoint
                    }
                    RouteAnalyzer.navigationState(
                        route = chosen,
                        point = basePoint,
                        isSimulation = navNow.isSimulation,
                        arrivedHint = navNow.arrived,
                    )
                } else {
                    current.navigation
                }
                current.copy(
                    origin = origin,
                    destination = destination,
                    routes = result.routes,
                    selectedRouteId = chosen?.id,
                    source = result.source,
                    isPlanning = false,
                    planError = null,
                    planWarning = result.warning,
                    lastPlanAtMillis = successNow,
                    navigation = newNav,
                    fitRevision = if (fitOnSuccess) current.fitRevision + 1 else current.fitRevision,
                )
            }
        }
    }

    private fun beginRealTrip(destination: Place) {
        val s = _state.value
        planJob?.cancel()
        searchJob?.cancel()
        if (s.navigation != null) endNavigation()
        lastPlanAttemptAt = 0L
        lastPlanOrigin = null
        pendingUseCurrent = false
        val fix = _state.value.liveLocation
        _state.update {
            it.copy(
                isDemo = false,
                demoNote = "",
                destination = destination,
                origin = fix?.let { f -> placeForFix(f) },
                routes = emptyList(),
                selectedRouteId = null,
                source = null,
                isPlanning = false,
                planError = null,
                planWarning = null,
                lastPlanAtMillis = null,
                navigation = null,
                navPanelExpanded = false,
                pickMode = false,
                searchQuery = "",
                searchResults = emptyList(),
                isSearching = false,
                searchWarning = null,
                searchPerformed = false,
                fitRevision = it.fitRevision + 1,
            )
        }
        val permission = _state.value.locationPermission
        if (!permission) {
            _state.update {
                it.copy(
                    planError = "需要定位权限，才能从当前位置规划真实路线",
                    planWarning = null,
                    locating = false,
                )
            }
            return
        }
        if (fix != null) {
            startPlan(
                origin = placeForFix(fix),
                destination = destination,
                clearPrevious = true,
                keepExistingOnFailure = false,
                fitOnSuccess = true,
                preserveNavigation = false,
            )
        } else {
            requestFreshLocation()
        }
    }

    fun chooseDestination(result: SearchResult) {
        beginRealTrip(Place(name = result.name, detail = result.detail, point = result.point))
    }

    fun onMapPicked(lat: Double, lng: Double) {
        if (!_state.value.pickMode) return
        _state.update { it.copy(pickMode = false) }
        val detail = String.format(Locale.CHINA, "%.5f, %.5f", lat, lng)
        beginRealTrip(Place(name = "地图选点", detail = detail, point = LatLng(lat, lng)))
    }

    fun useCurrentLocation() {
        val s = _state.value
        if (s.navigation != null) return
        if (!s.locationPermission) {
            _state.update {
                it.copy(
                    planError = "需要定位权限，才能使用当前位置",
                    locationError = "定位权限未开启",
                )
            }
            return
        }
        val fix = s.liveLocation
        if (fix == null) {
            pendingUseCurrent = true
            requestFreshLocation()
            return
        }
        pendingUseCurrent = false
        val origin = placeForFix(fix)
        val destination = s.destination
        if (destination == null) {
            _state.update { it.copy(isDemo = false, demoNote = "", origin = origin) }
            return
        }
        val wasDemo = s.isDemo
        if (wasDemo) {
            lastPlanAttemptAt = 0L
            lastPlanOrigin = null
            _state.update {
                it.copy(
                    isDemo = false,
                    demoNote = "",
                    origin = origin,
                    routes = emptyList(),
                    selectedRouteId = null,
                    source = null,
                    planError = null,
                    planWarning = null,
                    lastPlanAtMillis = null,
                )
            }
            startPlan(
                origin = origin,
                destination = destination,
                clearPrevious = true,
                keepExistingOnFailure = false,
                fitOnSuccess = true,
                preserveNavigation = false,
            )
        } else {
            val selected = _state.value.selectedRoute
            startPlan(
                origin = origin,
                destination = destination,
                clearPrevious = false,
                keepExistingOnFailure = true,
                fitOnSuccess = true,
                preserveNavigation = false,
                preferredRouteKey = selected?.routeKey,
            )
        }
    }

    fun refreshRoutes() {
        val s = _state.value
        if (s.isDemo || s.isPlanning || s.navigation?.isSimulation == true) return
        val destination = s.destination ?: return
        if (!s.locationPermission) {
            _state.update {
                it.copy(planError = "需要定位权限，才能更新实时路线")
            }
            return
        }
        val fix = s.liveLocation
        if (fix == null) {
            requestFreshLocation()
            return
        }
        val nav = s.navigation
        val selected = s.routes.firstOrNull { it.id == s.selectedRouteId }
        startPlan(
            origin = placeForFix(fix),
            destination = destination,
            clearPrevious = false,
            keepExistingOnFailure = true,
            fitOnSuccess = nav == null,
            preferredRouteKey = selected?.routeKey,
            preserveNavigation = nav != null && !nav.isSimulation,
        )
    }

    fun selectRoute(id: String) {
        val s = _state.value
        if (id == s.selectedRouteId) return
        val route = s.routes.firstOrNull { it.id == id } ?: return
        val nav = s.navigation
        if (nav == null) {
            _state.update { it.copy(selectedRouteId = id) }
            return
        }
        if (nav.isSimulation) {
            val newNav = RouteAnalyzer.navigationState(
                route = route,
                point = nav.currentPoint,
                isSimulation = true,
                arrivedHint = nav.arrived,
            )
            _state.update { it.copy(selectedRouteId = id, navigation = newNav) }
            return
        }
        val fix = s.liveLocation
        val basePoint = fix?.point ?: nav.currentPoint
        val newNav = RouteAnalyzer.navigationState(
            route = route,
            point = basePoint,
            isSimulation = false,
            arrivedHint = nav.arrived,
        )
        _state.update { it.copy(selectedRouteId = id, navigation = newNav) }
        if (fix != null && !nav.arrived) {
            val destination = s.destination ?: return
            startPlan(
                origin = placeForFix(fix),
                destination = destination,
                clearPrevious = false,
                keepExistingOnFailure = true,
                fitOnSuccess = false,
                preferredRouteKey = route.routeKey,
                preserveNavigation = true,
            )
        }
    }

    fun setSortMode(mode: SortMode) {
        if (mode == SortMode.LESS_CONGESTION &&
            !RouteAnalyzer.canSortByCongestion(_state.value.routes)
        ) {
            return
        }
        _state.update { it.copy(sortMode = mode) }
    }

    fun startNavigation() {
        val s = _state.value
        val route = s.routes.firstOrNull { it.id == s.selectedRouteId } ?: return
        if (s.isDemo) {
            if (s.navigation != null) return
            simulationJob?.cancel()
            val pathLength = RouteGeometry.pathLengthMeters(route.path)
            val nav = NavigationState(
                routeId = route.id,
                progress = 0.0,
                currentPoint = route.path.firstOrNull() ?: return,
                headingDegrees = RouteGeometry.headingAtMeters(route.path, 0.0),
                remainingDistanceMeters = pathLength.roundToInt(),
                remainingDurationSec = route.durationSec,
                isSimulation = true,
                arrived = false,
            )
            _state.update {
                it.copy(navigation = nav, navPanelExpanded = false, planError = null)
            }
            startSimulationLoop()
            return
        }
        if (!s.locationPermission) {
            _state.update { it.copy(locationError = "需要定位权限才能开始导航") }
            return
        }
        val fix = s.liveLocation
        if (fix == null) {
            requestFreshLocation()
            _state.update { it.copy(planError = "正在等待定位，请稍后重试") }
            return
        }
        locationProvider.stopUpdates()
        providerStarted = false
        DriveLocationService.start(app)
        val nav = RouteAnalyzer.navigationState(route, fix.point, isSimulation = false)
        _state.update {
            it.copy(navigation = nav, navPanelExpanded = false, planError = null)
        }
    }

    private fun startSimulationLoop() {
        simulationJob?.cancel()
        simulationJob = viewModelScope.launch {
            while (isActive) {
                delay(SIMULATION_TICK_MILLIS)
                val s = _state.value
                val nav = s.navigation ?: break
                if (!nav.isSimulation || nav.arrived) break
                val route = s.routes.firstOrNull { it.id == nav.routeId } ?: break
                val totalMeters = RouteGeometry.pathLengthMeters(route.path)
                if (totalMeters <= 0.0) break
                val advance = (SIMULATION_TICK_MILLIS / 1000.0) * DEMO_SPEED_FACTOR /
                    route.durationSec.coerceAtLeast(1)
                val nextProgress = (nav.progress + advance).coerceAtMost(1.0)
                val arrived = nextProgress >= 0.999
                val point = if (arrived) route.path.last() else RouteGeometry.pointAtFraction(route.path, nextProgress)
                val updated = nav.copy(
                    progress = if (arrived) 1.0 else nextProgress,
                    currentPoint = point,
                    headingDegrees = RouteGeometry.headingAtMeters(route.path, totalMeters * nextProgress),
                    remainingDistanceMeters = if (arrived) 0 else (totalMeters * (1 - nextProgress)).roundToInt(),
                    remainingDurationSec = if (arrived) 0 else (route.durationSec * (1 - nextProgress)).roundToInt(),
                    arrived = arrived,
                    updatedAtMillis = System.currentTimeMillis(),
                )
                _state.update { current ->
                    val curNav = current.navigation
                    if (curNav != null && curNav.isSimulation && curNav.routeId == nav.routeId) {
                        current.copy(navigation = updated)
                    } else {
                        current
                    }
                }
            }
        }
    }

    fun endNavigation() {
        val s = _state.value
        if (s.navigation == null) return
        simulationJob?.cancel()
        val wasLive = s.navigation.isSimulation == false
        _state.update {
            it.copy(
                navigation = null,
                navPanelExpanded = false,
                fitRevision = it.fitRevision + 1,
            )
        }
        if (wasLive) {
            DriveLocationService.stop(app)
            providerStarted = false
            startLocationUpdatesIfNeeded()
        }
    }

    fun setNavPanelExpanded(expanded: Boolean) {
        if (_state.value.navigation == null) return
        _state.update { it.copy(navPanelExpanded = expanded) }
    }

    fun startPickDestination() {
        if (_state.value.navigation != null) return
        _state.update { it.copy(pickMode = true) }
    }

    fun cancelPickDestination() {
        _state.update { it.copy(pickMode = false) }
    }

    fun applySettings(newSettings: AppSettings) {
        val normalized = newSettings.copy(amapKey = newSettings.amapKey.trim())
        val previous = _state.value
        val keyChanged = normalized.amapKey != previous.settings.amapKey
        settingsStore.save(normalized)
        _state.update { it.copy(settings = normalized) }
        if (!keyChanged) return
        if (previous.isDemo || previous.destination == null) return
        if (previous.navigation?.isSimulation == true) return
        val fix = previous.liveLocation
        val origin = if (fix != null) placeForFix(fix) else previous.origin ?: return
        val selected = previous.routes.firstOrNull { it.id == previous.selectedRouteId }
        startPlan(
            origin = origin,
            destination = previous.destination,
            clearPrevious = false,
            keepExistingOnFailure = true,
            fitOnSuccess = previous.navigation == null,
            preferredRouteKey = selected?.routeKey,
            preserveNavigation = previous.navigation != null,
        )
    }

    fun resetSearch() {
        searchJob?.cancel()
        _state.update {
            it.copy(
                searchQuery = "",
                searchResults = emptyList(),
                isSearching = false,
                searchWarning = null,
                searchPerformed = false,
            )
        }
    }

    fun search(query: String) {
        searchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _state.update {
                it.copy(
                    searchQuery = "",
                    searchResults = emptyList(),
                    isSearching = false,
                    searchWarning = null,
                    searchPerformed = false,
                )
            }
            return
        }
        _state.update {
            it.copy(
                searchQuery = trimmed,
                searchResults = emptyList(),
                isSearching = true,
                searchWarning = null,
                searchPerformed = true,
            )
        }
        searchJob = viewModelScope.launch {
            val outcome = geocoder.search(
                query = trimmed,
                amapKey = _state.value.settings.amapKey,
                near = _state.value.liveLocation?.point,
            )
            _state.update {
                it.copy(
                    isSearching = false,
                    searchResults = outcome.results,
                    searchWarning = outcome.warning,
                )
            }
        }
    }

    override fun onCleared() {
        planJob?.cancel()
        searchJob?.cancel()
        simulationJob?.cancel()
        locationProvider.stopUpdates()
        if (_state.value.navigation?.isSimulation == false) {
            DriveLocationService.stop(app)
        }
        super.onCleared()
    }

    companion object {
        private const val AUTO_REPLAN_MIN_INTERVAL_MS = 45_000L
        private const val AUTO_REPLAN_DISTANCE_METERS = 300.0
        const val DEMO_SPEED_FACTOR = 18
        private const val SIMULATION_TICK_MILLIS = 250L
    }
}
