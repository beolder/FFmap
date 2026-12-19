package com.ffmap.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ffmap.app.domain.HazardRules
import com.ffmap.app.domain.RouteAnalyzer
import com.ffmap.app.location.LocationPermissionHelper
import com.ffmap.app.model.HazardAlert
import com.ffmap.app.model.LatLng
import com.ffmap.app.model.MapStyle
import com.ffmap.app.model.NavigationState
import com.ffmap.app.model.RouteOption
import com.ffmap.app.ui.theme.BrandBlue
import com.ffmap.app.ui.theme.BrandDeep
import com.ffmap.app.ui.theme.BrandMist
import com.ffmap.app.ui.theme.BrandSoft
import com.ffmap.app.ui.theme.CardLine
import com.ffmap.app.ui.theme.Ink
import com.ffmap.app.ui.theme.InkMuted
import com.ffmap.app.ui.theme.InkSoft
import com.ffmap.app.ui.theme.Teal
import com.ffmap.app.ui.theme.White
import com.ffmap.app.ui.theme.Red
import com.ffmap.app.ui.theme.RedSoft
import com.ffmap.app.util.Formatters
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun FFMapApp(viewModel: FFMapViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val view = LocalView.current
    val mapController = remember { MapController() }

    var showSearch by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var permissionReason by rememberSaveable { mutableStateOf("initial") }
    var panelHeightPx by remember { mutableIntStateOf(0) }
    var topOverlayBottomPx by remember { mutableIntStateOf(0) }

    val routesForDisplay = remember(state.routes, state.sortMode) {
        RouteAnalyzer.sortForDisplay(state.routes, state.sortMode)
    }
    val navigationRoute = state.navigation?.let { nav ->
        routesForDisplay.firstOrNull { it.id == nav.routeId }
    }
    val selectedRoute = routesForDisplay.firstOrNull { it.id == state.selectedRouteId }

    val locationPermissions = remember {
        arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
    }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.onLocationPermissionChanged()
        if (LocationPermissionHelper.hasAnyLocation(context) && permissionReason == "useCurrent") {
            viewModel.useCurrentLocation()
        }
        permissionReason = "initial"
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    val requestLocationPermission: (String) -> Unit = { reason ->
        permissionReason = reason
        locationPermissionLauncher.launch(locationPermissions)
    }

    LaunchedEffect(Unit) {
        viewModel.onLocationPermissionChanged()
        if (!LocationPermissionHelper.hasAnyLocation(context) &&
            viewModel.shouldAutoRequestLocationPermission()
        ) {
            viewModel.markLocationPermissionRequested()
            delay(650)
            if (!LocationPermissionHelper.hasAnyLocation(context)) {
                permissionReason = "initial"
                locationPermissionLauncher.launch(locationPermissions)
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onLocationPermissionChanged()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val contentJson = remember(
        routesForDisplay,
        state.selectedRouteId,
        state.origin,
        state.destination,
        state.settings.mapStyle,
    ) {
        MapPayload.content(
            routes = routesForDisplay,
            selectedRouteId = state.selectedRouteId,
            origin = state.origin,
            destination = state.destination,
            mapStyle = state.settings.mapStyle,
        )
    }
    var lastFitRevision by remember { mutableIntStateOf(-1) }
    LaunchedEffect(contentJson, state.fitRevision) {
        val fit = state.fitRevision != lastFitRevision
        lastFitRevision = state.fitRevision
        mapController.setContent(contentJson, fit)
    }

    val followVehicle = state.navigation != null
    val vehiclePoint: LatLng?
    val vehicleHeading: Double?
    val vehicleAccuracy: Float?
    val vehicleVisible: Boolean
    val nav = state.navigation
    if (nav != null) {
        vehiclePoint = nav.currentPoint
        vehicleHeading = nav.headingDegrees ?: state.liveLocation?.bearingDegrees?.toDouble()
        vehicleAccuracy = if (nav.isSimulation) null else state.liveLocation?.accuracyMeters
        vehicleVisible = true
    } else if (!state.isDemo && state.liveLocation != null) {
        val fix = state.liveLocation
        vehiclePoint = fix?.point
        vehicleHeading = fix?.bearingDegrees?.toDouble()
        vehicleAccuracy = fix?.accuracyMeters
        vehicleVisible = true
    } else {
        vehiclePoint = null
        vehicleHeading = null
        vehicleAccuracy = null
        vehicleVisible = false
    }
    val vehicleJson = remember(vehiclePoint, vehicleHeading, vehicleAccuracy, vehicleVisible) {
        MapPayload.vehicle(vehiclePoint, vehicleHeading, vehicleAccuracy, vehicleVisible)
    }
    LaunchedEffect(vehicleJson, followVehicle) {
        mapController.setVehicle(vehicleJson, followVehicle)
    }
    LaunchedEffect(state.pickMode) {
        mapController.setPickMode(state.pickMode)
    }
    val density = LocalDensity.current
    LaunchedEffect(topOverlayBottomPx, panelHeightPx, density, state.pickMode) {
        if (topOverlayBottomPx > 0) {
            val topCss = topOverlayBottomPx / density.density + 14f
            val bottomCss = (if (state.pickMode) 0 else panelHeightPx) / density.density + 12f
            mapController.setInsets(topCss, bottomCss)
        }
    }

    SideEffect {
        mapController.onRouteClick = { id -> viewModel.selectRoute(id) }
        mapController.onMapClick = { lat, lng -> viewModel.onMapPicked(lat, lng) }
    }

    DisposableEffect(state.navigation != null) {
        val previous = view.keepScreenOn
        view.keepScreenOn = state.navigation != null
        onDispose { view.keepScreenOn = previous }
    }

    BackHandler(enabled = state.navPanelExpanded) {
        viewModel.setNavPanelExpanded(false)
    }
    BackHandler(enabled = state.pickMode) {
        viewModel.cancelPickDestination()
    }

    val onOpenSearch: () -> Unit = {
        viewModel.resetSearch()
        showSearch = true
    }
    val onUseCurrent: () -> Unit = {
        val latest = viewModel.state.value
        if (latest.navigation == null) {
            if (!latest.locationPermission) {
                requestLocationPermission("useCurrent")
            } else {
                viewModel.useCurrentLocation()
            }
        }
    }
    val onStartNavigation: () -> Unit = {
        val latest = viewModel.state.value
        if (!latest.isDemo && !latest.locationPermission) {
            requestLocationPermission("trip")
        } else {
            viewModel.startNavigation()
            if (!latest.isDemo && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val panelOffsetDp = with(LocalDensity.current) {
        (if (state.pickMode) 0 else panelHeightPx).toDp()
    }
    val panelModifier = Modifier
        .fillMaxWidth()
        .onSizeChanged { panelHeightPx = it.height }
        .blockMapTouches()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackgroundColor)
    ) {
        RouteMapView(
            controller = mapController,
            modifier = Modifier.fillMaxSize(),
        )

        MapControls(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 14.dp, bottom = panelOffsetDp + 12.dp),
            isNavigating = state.navigation != null,
            onZoomIn = { mapController.zoomIn() },
            onZoomOut = { mapController.zoomOut() },
            onRecenter = {
                if (state.navigation != null) {
                    mapController.centerVehicle()
                } else {
                    mapController.fitRoutes()
                }
            },
        )

        AttributionPill(
            mapStyle = state.settings.mapStyle,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 14.dp, bottom = panelOffsetDp + 12.dp),
        )

        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 14.dp, end = 14.dp, top = 8.dp)
                .onGloballyPositioned { coordinates ->
                    topOverlayBottomPx = coordinates.boundsInRoot().bottom.roundToInt()
                }
        ) {
            when {
                nav != null -> NavigationBanner(
                    route = navigationRoute,
                    navigation = nav,
                    modifier = Modifier.fillMaxWidth(),
                )
                state.pickMode -> PickBanner(
                    onCancel = { viewModel.cancelPickDestination() },
                    modifier = Modifier.fillMaxWidth(),
                )
                else -> TripCard(
                    state = state,
                    onOpenSearch = onOpenSearch,
                    onUseCurrent = onUseCurrent,
                    onOpenSettings = { showSettings = true },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (!state.pickMode) {
            if (nav != null && !state.navPanelExpanded) {
                NavigationPanelCompact(
                    state = state,
                    route = navigationRoute,
                    onExpand = { viewModel.setNavPanelExpanded(true) },
                    onEnd = { viewModel.endNavigation() },
                    modifier = panelModifier.align(Alignment.BottomCenter),
                )
            } else {
                RoutePanel(
                    state = state,
                    routes = routesForDisplay,
                    selectedRoute = selectedRoute,
                    navigationExpanded = state.navigation != null && state.navPanelExpanded,
                    onSelectRoute = { id -> viewModel.selectRoute(id) },
                    onSort = { mode -> viewModel.setSortMode(mode) },
                    onRefresh = { viewModel.refreshRoutes() },
                    onStartNavigation = onStartNavigation,
                    onRequestLocation = { requestLocationPermission("trip") },
                    onCollapseNavigation = { viewModel.setNavPanelExpanded(false) },
                    modifier = panelModifier
                        .align(Alignment.BottomCenter)
                        .fillMaxHeight(if (nav != null) 0.58f else 0.48f),
                )
            }
        }

        if (showSearch) {
            SearchScreen(
                state = state,
                onClose = { showSearch = false },
                onSearch = { query -> viewModel.search(query) },
                onChooseResult = { result ->
                    viewModel.chooseDestination(result)
                    showSearch = false
                },
                onPickOnMap = {
                    viewModel.startPickDestination()
                    showSearch = false
                },
                onLoadDemo = {
                    viewModel.loadDemoScenario()
                    showSearch = false
                },
            )
        }

        if (showSettings) {
            SettingsScreen(
                state = state,
                onClose = { showSettings = false },
                onSave = { settings ->
                    viewModel.applySettings(settings)
                    showSettings = false
                },
            )
        }
    }
}

private val AppBackgroundColor = Color(0xFFF3F5F9)

@Composable
private fun TripCard(
    state: AppUiState,
    onOpenSearch: () -> Unit,
    onUseCurrent: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.blockMapTouches(),
        shape = RoundedCornerShape(22.dp),
        color = White,
        shadowElevation = 12.dp,
    ) {
        Column(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(BrandBlue),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.AltRoute,
                        contentDescription = null,
                        tint = White,
                        modifier = Modifier.size(17.dp),
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "畅行路线",
                        color = Ink,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 18.sp,
                    )
                    Text(
                        text = "多路线对比 · 实时定位",
                        color = InkMuted,
                        fontSize = 9.sp,
                        lineHeight = 12.sp,
                    )
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "设置",
                        tint = InkSoft,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            HorizontalDivider(
                color = CardLine,
                thickness = 1.dp,
                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp, end = 6.dp),
            )
            OriginRow(state = state, onClick = onUseCurrent)
            DestinationRow(state = state, onClick = onOpenSearch)
        }
    }
}

@Composable
private fun OriginRow(
    state: AppUiState,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(BrandMist),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(Teal)
            )
        }
        Spacer(modifier = Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "出发",
                    color = InkMuted,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                )
                if (state.isDemo) {
                    Spacer(modifier = Modifier.width(5.dp))
                    DemoTag("示例")
                } else if (state.locating) {
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "定位中…",
                        color = BrandBlue,
                        fontSize = 9.sp,
                    )
                }
            }
            Text(
                text = state.origin?.name ?: if (state.locating) "正在获取位置…" else "等待定位",
                color = Ink,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = Icons.Rounded.MyLocation,
            contentDescription = "使用当前位置",
            tint = BrandBlue,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun DestinationRow(
    state: AppUiState,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(RedSoft),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(Red)
            )
        }
        Spacer(modifier = Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "目的地",
                    color = InkMuted,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                )
                if (state.isDemo && state.destination != null) {
                    Spacer(modifier = Modifier.width(5.dp))
                    DemoTag("示例")
                }
            }
            Text(
                text = state.destination?.name ?: "搜索目的地，或点击地图选点",
                color = if (state.destination == null) InkMuted else Ink,
                fontSize = 14.sp,
                fontWeight = if (state.destination == null) FontWeight.Normal else FontWeight.SemiBold,
                lineHeight = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = "搜索目的地",
            tint = InkMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun DemoTag(text: String) {
    Surface(shape = CircleShape, color = BrandSoft) {
        Text(
            text = text,
            color = BrandDeep,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}

@Composable
private fun PickBanner(
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.blockMapTouches(),
        shape = RoundedCornerShape(20.dp),
        color = White,
        shadowElevation = 10.dp,
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(BrandSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Map,
                    contentDescription = null,
                    tint = BrandBlue,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "在地图上选择终点",
                    color = Ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "轻点地图任意位置",
                    color = InkMuted,
                    fontSize = 10.sp,
                )
            }
            TextButton(onClick = onCancel) {
                Text(
                    text = "取消",
                    color = BrandBlue,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun NavigationBanner(
    route: RouteOption?,
    navigation: NavigationState,
    modifier: Modifier = Modifier,
) {
    val instruction = remember(route, navigation.progress, navigation.arrived) {
        route?.let { RouteAnalyzer.nextInstruction(it, navigation.progress, navigation.arrived) }
    }
    val rotation = remember(instruction?.action, instruction?.modifier) {
        instruction?.let { turnRotation(it.action, it.modifier) } ?: 0f
    }
    val hazardAlert = remember(route, navigation.progress, navigation.arrived) {
        route?.let { RouteAnalyzer.nextHazardAlert(it, navigation.progress, navigation.arrived) }
    }
    Surface(
        modifier = modifier.blockMapTouches(),
        shape = RoundedCornerShape(22.dp),
        color = White,
        shadowElevation = 12.dp,
    ) {
        Column {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(BrandBlue),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = null,
                        tint = White,
                        modifier = Modifier
                            .size(22.dp)
                            .rotate(rotation),
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (navigation.arrived) {
                            "已到达目的地"
                        } else {
                            instruction?.instruction?.ifBlank { "继续前行" } ?: "正在更新路线…"
                        },
                        color = Ink,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 21.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = when {
                            navigation.arrived -> "可以点击下方“完成”结束导航"
                            instruction != null && instruction.distanceToStepMeters > 0 ->
                                "${Formatters.stepDistance(instruction.distanceToStepMeters)}后" +
                                    if (instruction.road.isNotBlank() &&
                                        !instruction.instruction.contains(instruction.road)
                                    ) {
                                        " · ${instruction.road}"
                                    } else {
                                        ""
                                    }
                            navigation.isSimulation -> "演示模拟行驶中"
                            else -> "沿当前路线继续行驶"
                        },
                        color = InkMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (navigation.isSimulation) {
                    Spacer(modifier = Modifier.width(6.dp))
                    DemoTag("模拟")
                }
            }
            hazardAlert?.let { HazardAlertStrip(alert = it) }
        }
    }
}

@Composable
private fun HazardAlertStrip(alert: HazardAlert) {
    val hazard = alert.hazard
    val color = MapPayload.composeHazardColor(hazard.type)
    val ink = MapPayload.composeHazardInkColor(hazard.type)
    val glyph = HazardRules.glyph(hazard.type)
    val badges = buildList {
        hazard.laneCount?.takeIf { it >= HazardRules.MULTI_LANE_THRESHOLD }?.let { add("${it} 车道") }
        if (hazard.crowded) add("车多")
        if (hazard.limitedLaneGuidance) add("部分车道")
    }.take(2)
    val distanceText = if (alert.remainingMeters <= 30) {
        "即将"
    } else {
        "约 ${Formatters.stepDistance(alert.remainingMeters)}后"
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(start = 12.dp, end = 12.dp, top = 9.dp, bottom = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(color),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = glyph,
                    color = White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
            Spacer(modifier = Modifier.width(9.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "提前变道 · ${hazard.title}",
                        color = ink,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    for (badge in badges) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Surface(shape = CircleShape, color = color.copy(alpha = 0.16f)) {
                            Text(
                                text = badge,
                                color = ink,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "$distanceText · ${hazard.laneHint}",
                    color = InkSoft,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun turnRotation(action: String, modifier: String?): Float {
    val m = modifier?.lowercase().orEmpty()
    val a = action
    return when {
        m.contains("sharp left") -> -135f
        m.contains("sharp right") -> 135f
        m.contains("slight left") -> -45f
        m.contains("slight right") -> 45f
        m == "left" -> -90f
        m == "right" -> 90f
        m == "uturn" -> 180f
        m == "straight" -> 0f
        a.contains("掉头") || a.contains("uturn", ignoreCase = true) -> 180f
        a.contains("左后") -> -135f
        a.contains("右后") -> 135f
        a.contains("左前") || a.contains("向左前方") -> -45f
        a.contains("右前") || a.contains("向右前方") -> 45f
        a.contains("左") || a.equals("turn left", ignoreCase = true) -> -90f
        a.contains("右") || a.equals("turn right", ignoreCase = true) -> 90f
        else -> 0f
    }
}

@Composable
private fun MapControls(
    modifier: Modifier = Modifier,
    isNavigating: Boolean,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onRecenter: () -> Unit,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MapControlButton(
            icon = Icons.Rounded.Add,
            contentDescription = "放大地图",
            onClick = onZoomIn,
        )
        MapControlButton(
            icon = Icons.Rounded.Remove,
            contentDescription = "缩小地图",
            onClick = onZoomOut,
        )
        MapControlButton(
            icon = if (isNavigating) Icons.Rounded.Navigation else Icons.Rounded.MyLocation,
            contentDescription = if (isNavigating) "回到车辆位置" else "查看完整路线",
            onClick = onRecenter,
        )
    }
}

@Composable
private fun MapControlButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(42.dp),
        shape = CircleShape,
        color = White,
        shadowElevation = 4.dp,
        border = BorderStroke(1.dp, CardLine),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = InkSoft,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun AttributionPill(
    mapStyle: MapStyle,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = White.copy(alpha = 0.9f),
        shadowElevation = 1.dp,
    ) {
        Text(
            text = if (mapStyle == MapStyle.AMAP) {
                "底图 © 高德地图"
            } else {
                "底图 © OpenStreetMap contributors"
            },
            color = InkMuted,
            fontSize = 9.sp,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
