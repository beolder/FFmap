package com.ffmap.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ffmap.app.model.AppSettings
import com.ffmap.app.model.MapStyle
import com.ffmap.app.ui.theme.BrandBlue
import com.ffmap.app.ui.theme.BrandDeep
import com.ffmap.app.ui.theme.BrandMist
import com.ffmap.app.ui.theme.BrandSoft
import com.ffmap.app.ui.theme.CardLine
import com.ffmap.app.ui.theme.Ink
import com.ffmap.app.ui.theme.InkMuted
import com.ffmap.app.ui.theme.InkSoft
import com.ffmap.app.ui.theme.SideSurface
import com.ffmap.app.ui.theme.White

@Composable
fun SettingsScreen(
    state: AppUiState,
    onClose: () -> Unit,
    onSave: (AppSettings) -> Unit,
) {
    BackHandler(onBack = onClose)
    var keyInput by rememberSaveable { mutableStateOf(state.settings.amapKey) }
    var keyVisible by rememberSaveable { mutableStateOf(false) }
    var mapStyleName by rememberSaveable { mutableStateOf(state.settings.mapStyle.name) }
    var autoReroute by rememberSaveable { mutableStateOf(state.settings.autoReroute) }
    val mapStyle = runCatching { MapStyle.valueOf(mapStyleName) }.getOrDefault(MapStyle.AMAP)

    Surface(modifier = Modifier.fillMaxSize().blockMapTouches(), color = White) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 18.dp, top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回",
                        tint = Ink,
                    )
                }
                Text(
                    text = "设置",
                    color = Ink,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.weight(1f))
                SourceBadge(source = state.source, isDemo = state.isDemo, compact = true)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
            ) {
                Spacer(modifier = Modifier.height(6.dp))
                SectionLabel("路线数据源")
                Text(
                    text = "填写高德 Web 服务 Key 后，路线、预计用时和分段路况来自高德实时数据；不填写时回退到 OSRM，仅按道路速度估算，没有实时路况。",
                    color = InkMuted,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = keyInput,
                    onValueChange = { keyInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    label = { Text("高德 Web 服务 Key", fontSize = 13.sp) },
                    placeholder = { Text("粘贴 Key，留空表示不使用", fontSize = 13.sp) },
                    visualTransformation = if (keyVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { keyVisible = !keyVisible }) {
                            Icon(
                                imageVector = if (keyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (keyVisible) "隐藏 Key" else "显示 Key",
                                tint = InkMuted,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = BrandBlue,
                        unfocusedBorderColor = CardLine,
                        cursorColor = BrandBlue,
                        focusedLabelColor = BrandBlue,
                        unfocusedLabelColor = InkMuted,
                    ),
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "在高德开放平台控制台创建「Web服务」类型的 Key。Key 只保存在本机应用私有存储中，不会上传到其他服务器；请勿在公共设备上保存。",
                    color = InkMuted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )

                Spacer(modifier = Modifier.height(22.dp))
                SectionLabel("地图底图")
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    BasemapOption(
                        modifier = Modifier.weight(1f),
                        title = "高德底图",
                        detail = "中文标注 · 国内道路更完整",
                        selected = mapStyle == MapStyle.AMAP,
                        onClick = { mapStyleName = MapStyle.AMAP.name },
                    )
                    BasemapOption(
                        modifier = Modifier.weight(1f),
                        title = "OSM 底图",
                        detail = "国际通用 · OpenStreetMap",
                        selected = mapStyle == MapStyle.OSM,
                        onClick = { mapStyleName = MapStyle.OSM.name },
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "高德底图使用 GCJ-02 坐标，应用会自动把 GPS 位置和路线几何纠偏后再绘制，避免出现几百米偏移。",
                    color = InkMuted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )

                Spacer(modifier = Modifier.height(22.dp))
                SectionLabel("导航与实时性")
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = SideSurface,
                ) {
                    Row(
                        modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "自动重新规划",
                                color = Ink,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = "导航中约每 45 秒且位移超过 300 米时，从当前位置重新获取路线并对比。",
                                color = InkMuted,
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Switch(
                            checked = autoReroute,
                            onCheckedChange = { autoReroute = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = White,
                                checkedTrackColor = BrandBlue,
                                uncheckedThumbColor = White,
                                uncheckedTrackColor = Color(0xFFD5DDE9),
                                uncheckedBorderColor = Color.Transparent,
                            ),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))
                SectionLabel("数据与使用说明")
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = BrandMist,
                    border = BorderStroke(1.dp, BrandSoft),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        InfoLine(
                            title = "演示数据",
                            text = "默认的上海避堵示例是固定快照，便于离线体验手动切换路线和模拟行驶，不代表实时路况或真实通行时间。",
                        )
                        InfoLine(
                            title = "免费服务限制",
                            text = "OSRM 演示服务器、OpenStreetMap Nominatim 和 Photon 是公共免费服务，可能限流、变慢或不可用，不提供 SLA；正式使用请填写高德 Key 或自建服务。",
                        )
                        InfoLine(
                            title = "路线判断是启发式",
                            text = "“好走指数”按拥堵暴露、转弯、掉头、红绿灯等加权估算，只用于横向比较，不是安全评分，也不能保证一定更快。",
                        )
                        InfoLine(
                            title = "定位与隐私",
                            text = "定位仅用于本机显示位置，并把起终点发给所选路线服务商；本应用没有自建后台，也不保存行程轨迹。",
                            last = true,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
            }

            Button(
                onClick = {
                    onSave(
                        AppSettings(
                            amapKey = keyInput.trim(),
                            mapStyle = mapStyle,
                            autoReroute = autoReroute,
                        )
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 10.dp)
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BrandBlue,
                    contentColor = White,
                ),
            ) {
                Text(
                    text = "保存并应用",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        color = BrandDeep,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.5.sp,
    )
}

@Composable
private fun BasemapOption(
    modifier: Modifier,
    title: String,
    detail: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) BrandMist else White,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) BrandBlue else CardLine),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    color = Ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (selected) BrandBlue else Color.Transparent,
                        border = if (selected) null else BorderStroke(1.5.dp, Color(0xFFC9D3E2)),
                        modifier = Modifier.size(16.dp),
                    ) {}
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(White)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = detail,
                color = InkMuted,
                fontSize = 10.sp,
                lineHeight = 14.sp,
            )
        }
    }
}

@Composable
private fun InfoLine(
    title: String,
    text: String,
    last: Boolean = false,
) {
    Text(
        text = title,
        color = Ink,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
    )
    Spacer(modifier = Modifier.height(2.dp))
    Text(
        text = text,
        color = InkSoft,
        fontSize = 11.sp,
        lineHeight = 16.sp,
    )
    if (!last) Spacer(modifier = Modifier.height(10.dp))
}
