package com.stretchbox.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stretchbox.app.core.BaselineRecord
import com.stretchbox.app.core.PhysicalDisplayMetrics
import com.stretchbox.app.core.WatchdogState
import com.stretchbox.app.data.EngineRuntimeState
import com.stretchbox.app.data.EngineSettings
import com.stretchbox.app.data.GameProfile
import com.stretchbox.app.data.InstalledAppInfo
import com.stretchbox.app.shell.ShellLogEntry
import com.stretchbox.app.shell.ShizukuStatus
import com.stretchbox.app.ui.dashboard.DashboardScreen
import com.stretchbox.app.ui.games.GamesScreen
import com.stretchbox.app.ui.lab.LabScreen
import com.stretchbox.app.ui.settings.SettingsScreen
import com.stretchbox.app.ui.theme.StretchColors

enum class StretchTab(val label: String) {
    STATUS("Status"),
    GAMES("Games"),
    LAB("Lab"),
    SETTINGS("Settings"),
}

@Composable
fun StretchBoxApp(
    shizukuStatus: ShizukuStatus,
    hasUsageAccess: Boolean,
    showNotificationBanner: Boolean,
    hasNotificationPermission: Boolean,
    hasOverlayPermission: Boolean,
    physicalMetrics: PhysicalDisplayMetrics?,
    baselineRecord: BaselineRecord?,
    watchdogState: WatchdogState,
    settings: EngineSettings,
    runtimeState: EngineRuntimeState,
    profiles: Map<String, GameProfile>,
    installedApps: List<InstalledAppInfo>,
    isLoadingApps: Boolean,
    shellLogs: List<ShellLogEntry>,
    onRequestShizukuPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRefreshStatus: () -> Unit,
    onToggleEngine: (Boolean) -> Unit,
    onResetToNative: () -> Unit,
    onRefreshApps: () -> Unit,
    onToggleProfileEnabled: (InstalledAppInfo, Boolean) -> Unit,
    onSaveProfile: (GameProfile) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onTest15Sec: (width: Int, height: Int, dpi: Int) -> Unit,
    onConfirmWatchdog: () -> Unit,
    onRevertWatchdog: () -> Unit,
    onUpdateSettings: ((EngineSettings) -> EngineSettings) -> Unit,
    onClearLogs: () -> Unit,
) {
    var currentTab by remember { mutableStateOf(StretchTab.STATUS) }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(StretchColors.Background)
            .statusBarsPadding(),
        containerColor = StretchColors.Background,
        contentColor = StretchColors.TextPrimary,
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StretchColors.Surface)
                    .navigationBarsPadding(),
            ) {
                HorizontalDivider(color = StretchColors.Border, thickness = 1.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StretchTab.entries.forEach { tab ->
                        val selected = tab == currentTab
                        val tint = if (selected) StretchColors.ActiveGreen else StretchColors.TextSecondary
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .height(60.dp)
                                .clickable { currentTab = tab },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            TabGlyph(tab = tab, tint = tint)
                            Text(
                                text = tab.label,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = tint,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(StretchColors.Background),
        ) {
            when (currentTab) {
                StretchTab.STATUS -> DashboardScreen(
                    shizukuStatus = shizukuStatus,
                    hasUsageAccess = hasUsageAccess,
                    showNotificationBanner = showNotificationBanner,
                    hasNotificationPermission = hasNotificationPermission,
                    physicalMetrics = physicalMetrics,
                    baselineRecord = baselineRecord,
                    watchdogState = watchdogState,
                    settings = settings,
                    runtimeState = runtimeState,
                    onRequestShizukuPermission = onRequestShizukuPermission,
                    onRequestNotificationPermission = onRequestNotificationPermission,
                    onRefreshStatus = onRefreshStatus,
                    onToggleEngine = onToggleEngine,
                    onResetToNative = onResetToNative,
                )
                StretchTab.GAMES -> GamesScreen(
                    apps = installedApps,
                    isLoading = isLoadingApps,
                    profiles = profiles,
                    physicalMetrics = physicalMetrics,
                    defaultRevertDelayMs = settings.defaultRevertDelayMs,
                    onRefreshApps = onRefreshApps,
                    onToggleProfileEnabled = onToggleProfileEnabled,
                    onSaveProfile = onSaveProfile,
                    onDeleteProfile = onDeleteProfile,
                )
                StretchTab.LAB -> LabScreen(
                    physicalMetrics = physicalMetrics,
                    watchdogState = watchdogState,
                    onTest15Sec = onTest15Sec,
                )
                StretchTab.SETTINGS -> SettingsScreen(
                    settings = settings,
                    hasOverlayPermission = hasOverlayPermission,
                    logs = shellLogs,
                    onUpdateSettings = onUpdateSettings,
                    onClearLogs = onClearLogs,
                )
            }
        }
    }

    if (watchdogState is WatchdogState.PendingConfirmation) {
        WatchdogDialog(
            state = watchdogState,
            onConfirm = onConfirmWatchdog,
            onRevert = onRevertWatchdog,
        )
    }
}

@Composable
private fun TabGlyph(tab: StretchTab, tint: Color) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val stroke = Stroke(width = 1.6.dp.toPx())
        when (tab) {
            StretchTab.STATUS -> {
                drawCircle(color = tint, style = stroke, radius = size.minDimension * 0.42f)
                drawCircle(color = tint, radius = size.minDimension * 0.16f)
            }
            StretchTab.GAMES -> {
                val pad = size.minDimension * 0.12f
                val w = size.width - pad * 2f
                val h = size.height * 0.6f
                val top = (size.height - h) / 2f
                drawRect(color = tint, topLeft = Offset(pad, top), size = Size(w, h), style = stroke)
                drawLine(
                    color = tint,
                    start = Offset(size.width * 0.34f, size.height * 0.5f),
                    end = Offset(size.width * 0.48f, size.height * 0.5f),
                    strokeWidth = 1.6.dp.toPx(),
                )
                drawCircle(
                    color = tint,
                    radius = size.minDimension * 0.08f,
                    center = Offset(size.width * 0.66f, size.height * 0.5f),
                )
            }
            StretchTab.LAB -> {
                drawRect(
                    color = tint,
                    topLeft = Offset(size.width * 0.1f, size.height * 0.12f),
                    size = Size(size.width * 0.8f, size.height * 0.76f),
                    style = stroke,
                )
                drawRect(
                    color = tint,
                    topLeft = Offset(size.width * 0.25f, size.height * 0.26f),
                    size = Size(size.width * 0.5f, size.height * 0.48f),
                    style = stroke,
                )
            }
            StretchTab.SETTINGS -> {
                val x1 = size.width * 0.15f
                val x2 = size.width * 0.85f
                listOf(0.26f, 0.5f, 0.74f).forEachIndexed { idx, yFrac ->
                    val y = size.height * yFrac
                    drawLine(color = tint, start = Offset(x1, y), end = Offset(x2, y), strokeWidth = 1.6.dp.toPx())
                    val knobX = if (idx == 1) size.width * 0.65f else size.width * 0.35f
                    drawCircle(color = tint, radius = 2.2.dp.toPx(), center = Offset(knobX, y))
                }
            }
        }
    }
}
