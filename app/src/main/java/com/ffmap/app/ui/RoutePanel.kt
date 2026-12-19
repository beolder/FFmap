package com.ffmap.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ffmap.app.domain.RouteAnalyzer
import com.ffmap.app.model.HazardType
import com.ffmap.app.model.RouteOption
import com.ffmap.app.model.RouteProvider
import com.ffmap.app.model.SortMode
import com.ffmap.app.ui.theme.Amber
import com.ffmap.app.ui.theme.AmberInk
import com.ffmap.app.ui.theme.AmberSoft
import com.ffmap.app.ui.theme.AppBackground
import com.ffmap.app.ui.theme.BrandBlue
import com.ffmap.app.ui.theme.BrandDeep
import com.ffmap.app.ui.theme.BrandMist
import com.ffmap.app.ui.theme.BrandSoft
import com.ffmap.app.ui.theme.CardLine
import com.ffmap.app.ui.theme.Ink
import com.ffmap.app.ui.theme.InkMuted
import com.ffmap.app.ui.theme.InkSoft
import com.ffmap.app.ui.theme.Red
import com.ffmap.app.ui.theme.RedDeep
import com.ffmap.app.ui.theme.RedSoft
import com.ffmap.app.ui.theme.SideSurface
import com.ffmap.app.ui.theme.Teal
import com.ffmap.app.ui.theme.TealSoft
import com.ffmap.app.ui.theme.White
import com.ffmap.app.util.Formatters
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

@Composable
fun RoutePanel(
    state: AppUiState,
    routes: List<RouteOption>,
    selectedRoute: RouteOption?,
    navigationExpanded: Boolean,
    onSelectRoute: (String) -> Unit,
    onSort: (SortMode) -> Unit,
    onRefresh: () -> Unit,
    onStartNavigation: () -> Unit,
    onRequestLocation: () -> Unit,
    onCollapseNavigation: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fastestDuration = routes.minOfOrNull { it.durationSec }
    val canSortByCongestion = RouteAnalyzer.canSortByCongestion(routes)
    val panelShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = panelShape,
        color = White,
        shadowElevation = 18.dp,
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            SheetHandle()
            PanelHeader(
                state = state,
                navigationExpanded = navigationExpanded,
                onRefresh = onRefresh,
            )
            state.planWarning?.let { warning ->
                WarningStrip(warning)
            }
            if (routes.size > 1) {
                SortRow(
                    selected = state.sortMode,
                    canSortByCongestion = canSortByCongestion,
                    onSort = onSort,
                )
            }
            HazardLegend(route = selectedRoute)
            if (routes.isEmpty()) {
                EmptyRouteState(state = state)
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = true),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 4.dp,
                        bottom = 6.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(
                        items = routes,
                        key = { _, route -> route.id },
                    ) { index, route ->
                        RouteCard(
                            index = index,
                            route = route,
                            selected = route.id == selectedRoute?.id,
                            fastestDuration = fastestDuration,
                            onClick = { onSelectRoute(route.id) },
                        )
                    }
                    if (routes.size == 1) {
                        item(key = "single_route_hint") {
                            SingleRouteHint(state = state)
                        }
                    }
                }
            }
            PanelCta(
                state = state,
                routes = routes,
                navigationExpanded = navigationExpanded,
                onStartNavigation = onStartNavigation,
                onRequestLocation = onRequestLocation,
                onRefresh = onRefresh,
                onCollapseNavigation = onCollapseNavigation,
            )
        }
    }
}

@Composable
private fun HazardLegend(route: RouteOption?) {
    val hazards = route?.hazards.orEmpty()
    if (hazards.isEmpty()) return
    val mergeCount = hazards.count { it.type == HazardType.RIGHT_MERGE }
    val leftCount = hazards.count { it.type == HazardType.LEFT_TURN }
    val rightCount = hazards.count { it.type == HazardType.RIGHT_TURN }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "变道预警",
            color = InkMuted,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (mergeCount > 0) {
            HazardLegendItem(HazardType.RIGHT_MERGE, "右侧汇入 $mergeCount")
        }
        if (leftCount > 0) {
            HazardLegendItem(HazardType.LEFT_TURN, "左转 $leftCount")
        }
        if (rightCount > 0) {
            HazardLegendItem(HazardType.RIGHT_TURN, "右转 $rightCount")
        }
    }
}

@Composable
private fun HazardLegendItem(type: HazardType, label: String) {
    val color = MapPayload.composeHazardColor(type)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun SingleRouteHint(state: AppUiState) {
    val text = when (state.source) {
        RouteProvider.OSRM ->
            "当前只找到 1 条可用路线。OSRM 公共服务的备选路线有限；可在设置中填写高德 Web 服务 Key，获取更多策略路线和实时路况。"
        RouteProvider.AMAP ->
            "当前只找到 1 条明显不同的路线。路况变化后点击右上角刷新，可重新比较。"
        else ->
            "当前条件下只找到 1 条路线。"
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = SideSurface,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.AltRoute,
                contentDescription = null,
                tint = InkMuted,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(16.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = text,
                color = InkMuted,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SheetHandle() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 9.dp, bottom = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 38.dp, height = 4.dp)
                .clip(CircleShape)
                .background(Color(0xFFD9E0EB))
        )
    }
}

@Composable
private fun PanelHeader(
    state: AppUiState,
    navigationExpanded: Boolean,
    onRefresh: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 8.dp, top = 2.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (navigationExpanded) "切换路线" else "路线对比",
                    color = Ink,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.width(8.dp))
                SourceBadge(source = state.source, isDemo = state.isDemo)
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = sourceSummary(state),
                color = InkMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!state.isDemo) {
            IconButton(
                onClick = onRefresh,
                enabled = !state.isPlanning && state.navigation?.isSimulation != true,
            ) {
                if (state.isPlanning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = BrandBlue,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新路线",
                        tint = BrandBlue,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun SourceBadge(
    source: RouteProvider?,
    isDemo: Boolean,
    compact: Boolean = false,
) {
    val (label, dot, background, foreground) = when {
        isDemo || source == RouteProvider.DEMO -> Quad(
            "演示快照", BrandBlue, BrandSoft, BrandDeep,
        )
        source == RouteProvider.AMAP -> Quad(
            "高德实时", Teal, TealSoft, Teal,
        )
        source == RouteProvider.OSRM -> Quad(
            "OSRM · 无实时", Amber, AmberSoft, AmberInk,
        )
        else -> Quad("规划中", InkMuted, SideSurface, InkMuted)
    }
    Surface(shape = CircleShape, color = background) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 7.dp else 8.dp,
                vertical = if (compact) 3.dp else 4.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dot)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                color = foreground,
                fontSize = if (compact) 10.sp else 10.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

private fun sourceSummary(state: AppUiState): String {
    if (state.isDemo) {
        return "固定演示数据 · 非实时路况 · 不代表真实通行时间"
    }
    val count = state.routes.size
    val source = when (state.source) {
        RouteProvider.AMAP -> "高德实时路况"
        RouteProvider.OSRM -> "OSRM · 无实时路况"
        RouteProvider.DEMO -> "演示数据"
        null -> if (state.isPlanning) "正在获取路线" else "尚未规划"
    }
    val update = state.lastPlanAtMillis?.let { " · ${Formatters.clock(it)} 更新" }.orEmpty()
    val planning = if (state.isPlanning) " · 正在更新…" else ""
    val candidates = if (count > 0) " · $count 条候选路线" else ""
    return source + candidates + update + planning
}

@Composable
private fun WarningStrip(text: String) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 3.dp),
        shape = RoundedCornerShape(12.dp),
        color = AmberSoft,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = AmberInk,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(15.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = text,
                color = AmberInk,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SortRow(
    selected: SortMode,
    canSortByCongestion: Boolean,
    onSort: (SortMode) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SortChip(
            label = "最快",
            selected = selected == SortMode.FASTEST,
            enabled = true,
            onClick = { onSort(SortMode.FASTEST) },
        )
        SortChip(
            label = "更好走",
            selected = selected == SortMode.EASIEST,
            enabled = true,
            onClick = { onSort(SortMode.EASIEST) },
        )
        SortChip(
            label = "少拥堵",
            selected = selected == SortMode.LESS_CONGESTION,
            enabled = canSortByCongestion,
            onClick = { onSort(SortMode.LESS_CONGESTION) },
        )
    }
}

@Composable
private fun SortChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val background = if (selected) BrandBlue else SideSurface
    val foreground = when {
        selected -> White
        enabled -> InkSoft
        else -> InkMuted.copy(alpha = 0.45f)
    }
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(background)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = foreground,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RouteCard(
    index: Int,
    route: RouteOption,
    selected: Boolean,
    fastestDuration: Int?,
    onClick: () -> Unit,
) {
    val color = MapPayload.composeColorFor(index)
    val shape = RoundedCornerShape(18.dp)
    val visibleTags = route.tags.filterNot { it == "最快" }
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = if (selected) BrandMist else White,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) BrandBlue else CardLine,
        ),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(if (selected) color else color.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${index + 1}",
                    color = if (selected) White else color,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = route.title.ifBlank { "备选路线" },
                        color = Ink,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (selected) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(shape = CircleShape, color = BrandBlue) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = White,
                                    modifier = Modifier.size(10.dp),
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                Text(
                                    text = "已选",
                                    color = White,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = routeMeta(route),
                    color = InkMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (visibleTags.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        for (tag in visibleTags) {
                            RouteTag(tag)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                DurationFigure(route.durationSec)
                Spacer(modifier = Modifier.height(2.dp))
                val isFastestCard = route.tags.contains("最快")
                val diffSeconds = route.durationSec - (fastestDuration ?: route.durationSec)
                val deltaLabel = when {
                    isFastestCard -> "用时最短"
                    diffSeconds <= 30 -> "几乎一样快"
                    else -> "比最快 +${ceil(diffSeconds / 60.0).toInt().coerceAtLeast(1)} 分钟"
                }
                Text(
                    text = deltaLabel,
                    color = if (isFastestCard) Teal else InkMuted,
                    fontSize = 10.sp,
                    fontWeight = if (isFastestCard) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun routeMeta(route: RouteOption): String {
    val parts = mutableListOf<String>()
    parts += Formatters.distance(route.distanceMeters.toDouble())
    if (route.trafficLights > 0) {
        parts += "红绿灯 ${route.trafficLights} 个"
    } else if (route.metrics.hasTrafficData) {
        parts += "好走指数 ${route.metrics.easeScore}"
    } else {
        parts += "好走指数 ${route.metrics.easeScore}(无实时路况)"
    }
    if (route.tollYuan > 0.5) parts += "过路费 ¥${Formatters.toll(route.tollYuan)}"
    return parts.joinToString(" · ")
}

@Composable
private fun DurationFigure(durationSec: Int) {
    val totalMinutes = ceil(durationSec.coerceAtLeast(0) / 60.0).toInt().coerceAtLeast(1)
    val primary: String
    val unit: String
    if (totalMinutes < 60) {
        primary = totalMinutes.toString()
        unit = "分钟"
    } else {
        primary = (totalMinutes / 60).toString()
        val rest = totalMinutes % 60
        unit = if (rest == 0) "小时" else "小时${rest}分"
    }
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            text = primary,
            color = Ink,
            fontSize = 23.sp,
            fontWeight = FontWeight.ExtraBold,
            lineHeight = 24.sp,
        )
        Spacer(modifier = Modifier.width(2.dp))
        Text(
            text = unit,
            color = InkMuted,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(bottom = 3.dp),
            maxLines = 1,
        )
    }
}

@Composable
private fun RouteTag(tag: String) {
    val (background, foreground) = when {
        tag.startsWith("右侧汇入") -> Color(0xFFFFF1E6) to Color(0xFFC2410C)
        tag.startsWith("提前变道") -> Color(0xFFEEF2FF) to Color(0xFF4338CA)
        tag.startsWith("拥堵少") -> TealSoft to Teal
        tag.startsWith("最好走") -> TealSoft to Teal
        tag.startsWith("下高架") -> BrandSoft to BrandDeep
        tag.startsWith("少走高架") -> BrandSoft to BrandDeep
        tag.startsWith("全程地面") -> SideSurface to InkSoft
        tag.startsWith("以高架为主") -> SideSurface to InkSoft
        tag.startsWith("距离最短") -> AmberSoft to AmberInk
        tag.startsWith("拥堵约") -> RedSoft to RedDeep
        tag.startsWith("过路费") -> SideSurface to InkSoft
        else -> SideSurface to InkSoft
    }
    Surface(shape = CircleShape, color = background) {
        Text(
            text = tag,
            color = foreground,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun ColumnScope.EmptyRouteState(
    state: AppUiState,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f, fill = true)
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (state.isPlanning || state.initializing) {
            CircularProgressIndicator(
                modifier = Modifier.size(28.dp),
                strokeWidth = 3.dp,
                color = BrandBlue,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = if (state.initializing) "正在加载示例路线…" else "正在比较可行路线…",
                color = Ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (state.initializing) "马上就好" else "同时查询多个策略，稍等片刻",
                color = InkMuted,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
            )
            return@Column
        }
        val title: String
        val detail: String
        when {
            state.isDemo -> {
                title = "示例数据未能加载"
                detail = state.planError ?: "请稍后重试，或直接搜索目的地"
            }
            state.destination == null -> {
                title = "准备出发"
                detail = "点击上方目的地搜索地点，或在地图上选点；也可以先看看上海避堵示例。"
            }
            !state.locationPermission -> {
                title = "需要定位权限"
                detail = state.planError ?: "允许定位后，会从你的当前位置实时比较路线。"
            }
            state.planError != null -> {
                title = "暂时没有可用路线"
                detail = state.planError
            }
            else -> {
                title = "正在等你的位置"
                detail = if (state.locating) "正在获取当前位置，请保持定位开启。" else "点击刷新，重新从当前位置规划路线。"
            }
        }
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(BrandSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.AltRoute,
                contentDescription = null,
                tint = BrandBlue,
                modifier = Modifier.size(26.dp),
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = title,
            color = Ink,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = detail,
            color = InkMuted,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            textAlign = TextAlign.Center,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private data class CtaConfig(
    val label: String,
    val icon: ImageVector?,
    val enabled: Boolean,
    val loading: Boolean,
    val onClick: () -> Unit,
)

@Composable
private fun PanelCta(
    state: AppUiState,
    routes: List<RouteOption>,
    navigationExpanded: Boolean,
    onStartNavigation: () -> Unit,
    onRequestLocation: () -> Unit,
    onRefresh: () -> Unit,
    onCollapseNavigation: () -> Unit,
) {
    val cta: CtaConfig? = when {
        navigationExpanded -> CtaConfig(
            label = "继续导航",
            icon = Icons.Rounded.Navigation,
            enabled = true,
            loading = false,
            onClick = onCollapseNavigation,
        )
        routes.isEmpty() -> when {
            !state.isDemo && state.destination != null && !state.locationPermission -> CtaConfig(
                label = "开启定位",
                icon = Icons.Rounded.MyLocation,
                enabled = true,
                loading = false,
                onClick = onRequestLocation,
            )
            !state.isPlanning && !state.initializing && !state.isDemo &&
                state.destination != null && state.locationPermission && state.liveLocation != null -> CtaConfig(
                label = "重新规划",
                icon = Icons.Rounded.Refresh,
                enabled = true,
                loading = false,
                onClick = onRefresh,
            )
            else -> null
        }
        !state.isDemo && !state.locationPermission -> CtaConfig(
            label = "开启定位",
            icon = Icons.Rounded.MyLocation,
            enabled = true,
            loading = false,
            onClick = onRequestLocation,
        )
        state.isPlanning -> CtaConfig(
            label = "正在更新路线…",
            icon = null,
            enabled = false,
            loading = true,
            onClick = {},
        )
        state.isDemo -> CtaConfig(
            label = "开始模拟导航",
            icon = Icons.Rounded.PlayArrow,
            enabled = true,
            loading = false,
            onClick = onStartNavigation,
        )
        state.liveLocation == null -> CtaConfig(
            label = "正在定位…",
            icon = null,
            enabled = false,
            loading = true,
            onClick = {},
        )
        else -> CtaConfig(
            label = "开始导航",
            icon = Icons.Rounded.Navigation,
            enabled = true,
            loading = false,
            onClick = onStartNavigation,
        )
    }
    if (cta != null) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp)
        ) {
            Button(
                onClick = cta.onClick,
                enabled = cta.enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BrandBlue,
                    contentColor = White,
                    disabledContainerColor = Color(0xFFB7C6DC),
                    disabledContentColor = White,
                ),
            ) {
                if (cta.loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(17.dp),
                        strokeWidth = 2.dp,
                        color = White,
                    )
                } else if (cta.icon != null) {
                    Icon(
                        imageVector = cta.icon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
                if (cta.loading || cta.icon != null) Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = cta.label,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun NavigationPanelCompact(
    state: AppUiState,
    route: RouteOption?,
    onExpand: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val nav = state.navigation ?: return
    val arrived = nav.arrived
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = White,
        shadowElevation = 18.dp,
    ) {
        Column(
            modifier = Modifier
                .navigationBarsPadding()
                .padding(bottom = 2.dp),
        ) {
            SheetHandle()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 4.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        NavigationModePill(nav.isSimulation, arrived)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = route?.title.orEmpty().ifBlank { "当前路线" },
                            color = InkMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = if (arrived) "已到达" else Formatters.durationShort(nav.remainingDurationSec),
                            color = Ink,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.ExtraBold,
                            lineHeight = 30.sp,
                        )
                        if (!arrived) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "剩余",
                                color = InkMuted,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(bottom = 4.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (arrived) {
                            if (nav.isSimulation) {
                                "演示已结束，点击完成返回路线列表"
                            } else {
                                "已到达目的地，点击完成结束导航"
                            }
                        } else {
                            "距终点 ${Formatters.distance(nav.remainingDistanceMeters.toDouble())}"
                        },
                        color = InkMuted,
                        fontSize = 12.sp,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    if (nav.isSimulation && !arrived) {
                        Text(
                            text = "演示加速 ×${FFMapViewModel.DEMO_SPEED_FACTOR}",
                            color = InkMuted,
                            fontSize = 11.sp,
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        val seconds = ceil(nav.remainingDurationSec / FFMapViewModel.DEMO_SPEED_FACTOR.toDouble()).toInt()
                        Text(
                            text = "约 $seconds 秒",
                            color = Ink,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    } else {
                        Text(
                            text = if (arrived) "状态" else "预计到达",
                            color = InkMuted,
                            fontSize = 11.sp,
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = if (arrived) {
                                "已到达"
                            } else {
                                Formatters.clock(System.currentTimeMillis() + nav.remainingDurationSec * 1000L)
                            },
                            color = Ink,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 6.dp)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(BrandSoft)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(nav.progress.toFloat().coerceIn(0f, 1f))
                        .clip(CircleShape)
                        .background(BrandBlue)
                )
            }
            if (state.isPlanning) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 2.dp,
                        color = BrandBlue,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "正在根据最新位置更新路线…",
                        color = BrandBlue,
                        fontSize = 11.sp,
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onExpand,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, CardLine),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Ink),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.AltRoute,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "切换路线",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Button(
                    onClick = onEnd,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (arrived) BrandBlue else RedSoft,
                        contentColor = if (arrived) White else Red,
                    ),
                ) {
                    Icon(
                        imageVector = if (arrived) Icons.Rounded.Check else Icons.Rounded.Close,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (arrived) "完成" else "结束导航",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun NavigationModePill(isSimulation: Boolean, arrived: Boolean) {
    val background: Color
    val foreground: Color
    val label: String
    when {
        arrived -> {
            background = TealSoft
            foreground = Teal
            label = "已到达"
        }
        isSimulation -> {
            background = BrandSoft
            foreground = BrandDeep
            label = "模拟导航 · 演示"
        }
        else -> {
            background = TealSoft
            foreground = Teal
            label = "实时导航"
        }
    }
    Surface(shape = CircleShape, color = background) {
        Text(
            text = label,
            color = foreground,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}
