package com.stretchbox.app.ui.dashboard

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stretchbox.app.core.BaselineRecord
import com.stretchbox.app.core.PhysicalDisplayMetrics
import com.stretchbox.app.core.TargetResolution
import com.stretchbox.app.core.WatchdogState
import com.stretchbox.app.data.EngineRuntimeState
import com.stretchbox.app.data.EngineSettings
import com.stretchbox.app.shell.ShizukuStatus
import com.stretchbox.app.ui.theme.HairlineCard
import com.stretchbox.app.ui.theme.MonoStyle
import com.stretchbox.app.ui.theme.StretchColors

private const val SHIZUKU_ADB_COMMAND =
    "adb shell sh /storage/emulated/0/Android/data/moe.shizuku.privileged.api/start.sh"

@Composable
fun DashboardScreen(
    shizukuStatus: ShizukuStatus,
    hasUsageAccess: Boolean,
    showNotificationBanner: Boolean,
    hasNotificationPermission: Boolean,
    physicalMetrics: PhysicalDisplayMetrics?,
    baselineRecord: BaselineRecord?,
    watchdogState: WatchdogState,
    settings: EngineSettings,
    runtimeState: EngineRuntimeState,
    onRequestShizukuPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRefreshStatus: () -> Unit,
    onToggleEngine: (Boolean) -> Unit,
    onResetToNative: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    var copiedCommand by remember { mutableStateOf(false) }

    val activeTarget: TargetResolution? = when (watchdogState) {
        is WatchdogState.ConfirmedActive -> watchdogState.target
        is WatchdogState.PendingConfirmation -> watchdogState.target
        else -> baselineRecord
            ?.takeIf { it.isNonNativeActive && it.lastAppliedW > 0 && it.lastAppliedH > 0 }
            ?.let { TargetResolution(it.lastAppliedW, it.lastAppliedH, it.lastAppliedDpi) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = "StretchBox",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = StretchColors.TextPrimary,
                )
                Text(
                    text = if (settings.dryRunMode) "DRY-RUN MODE" else "SHIZUKU NON-ROOT ENGINE",
                    style = MonoStyle.copy(
                        fontSize = 11.sp,
                        color = if (settings.dryRunMode) StretchColors.WatchdogAmber else StretchColors.TextSecondary,
                    ),
                )
            }
            OutlinedButton(
                onClick = onRefreshStatus,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, StretchColors.Border),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text("Refresh", fontSize = 12.sp, color = StretchColors.TextPrimary)
            }
        }

        // Main Auto-Stretch Engine Toggle Card
        HairlineCard(
            borderColor = if (settings.autoStretchEnabled) StretchColors.ActiveGreen else StretchColors.Border,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Auto-Stretch Engine",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = StretchColors.TextPrimary,
                    )
                    val engineSummary = when {
                        runtimeState.activeProfilePackage != null ->
                            "Active: ${runtimeState.activeProfilePackage}"
                        runtimeState.isServiceRunning && !runtimeState.isScreenOn ->
                            "Paused (screen off)"
                        runtimeState.isServiceRunning ->
                            "Monitoring foreground (${settings.pollingIntervalMs}ms)"
                        else -> "Service stopped"
                    }
                    Text(
                        text = engineSummary,
                        style = MonoStyle.copy(
                            fontSize = 12.sp,
                            color = if (runtimeState.isServiceRunning) StretchColors.ActiveGreen else StretchColors.TextSecondary,
                        ),
                    )
                }
                Switch(
                    checked = settings.autoStretchEnabled,
                    onCheckedChange = onToggleEngine,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = StretchColors.Background,
                        checkedTrackColor = StretchColors.ActiveGreen,
                        uncheckedThumbColor = StretchColors.TextSecondary,
                        uncheckedTrackColor = StretchColors.SurfaceElevated,
                        uncheckedBorderColor = StretchColors.Border,
                    ),
                )
            }
        }

        // Display Resolution Comparison Card
        HairlineCard {
            Text(
                text = "DISPLAY RESOLUTION",
                style = MonoStyle.copy(fontSize = 11.sp, color = StretchColors.TextSecondary),
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ResolutionSlot(
                    label = "NATIVE",
                    value = physicalMetrics?.let { "${it.width} x ${it.height}" } ?: "Unknown",
                    subValue = physicalMetrics?.let { "${it.densityDpi} DPI" } ?: "-- DPI",
                    accentColor = StretchColors.TextSecondary,
                    modifier = Modifier.weight(1f),
                )
                ResolutionSlot(
                    label = "ACTIVE",
                    value = activeTarget?.let { "${it.width} x ${it.height}" }
                        ?: physicalMetrics?.let { "${it.width} x ${it.height}" }
                        ?: "Unknown",
                    subValue = activeTarget?.let { "${it.densityDpi} DPI" }
                        ?: physicalMetrics?.let { "${it.densityDpi} DPI" }
                        ?: "-- DPI",
                    accentColor = if (activeTarget != null) StretchColors.ActiveGreen else StretchColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onResetToNative,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = StretchColors.ErrorRed.copy(alpha = 0.16f),
                    contentColor = StretchColors.ErrorRed,
                ),
                border = BorderStroke(1.dp, StretchColors.ErrorRed),
            ) {
                Text("Reset ke Native", fontWeight = FontWeight.Bold)
            }
        }

        if (watchdogState is WatchdogState.Error) {
            HairlineCard(borderColor = StretchColors.ErrorRed) {
                Text(
                    text = "ERROR",
                    style = MonoStyle.copy(fontSize = 11.sp, color = StretchColors.ErrorRed),
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = watchdogState.message,
                    style = MonoStyle.copy(fontSize = 12.sp, color = StretchColors.TextPrimary),
                )
            }
        }

        // Shizuku Status Card
        val shizukuColor = when (shizukuStatus) {
            ShizukuStatus.AUTHORIZED -> StretchColors.ActiveGreen
            ShizukuStatus.UNAUTHORIZED -> StretchColors.WatchdogAmber
            ShizukuStatus.NOT_RUNNING, ShizukuStatus.NOT_INSTALLED -> StretchColors.ErrorRed
        }
        HairlineCard {
            StatusHeaderRow(
                title = "Shizuku Bridge",
                badge = shizukuStatus.name,
                badgeColor = shizukuColor,
            )
            Spacer(modifier = Modifier.height(8.dp))
            when (shizukuStatus) {
                ShizukuStatus.AUTHORIZED -> {
                    Text(
                        text = "Shizuku terhubung dan siap mengeksekusi perintah wm size / wm density.",
                        fontSize = 13.sp,
                        color = StretchColors.TextSecondary,
                    )
                }
                ShizukuStatus.UNAUTHORIZED -> {
                    Text(
                        text = "Shizuku berjalan tetapi belum diberi izin oleh StretchBox.",
                        fontSize = 13.sp,
                        color = StretchColors.TextSecondary,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = onRequestShizukuPermission,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StretchColors.WatchdogAmber,
                            contentColor = StretchColors.Background,
                        ),
                    ) {
                        Text("Izinkan Shizuku", fontWeight = FontWeight.Bold)
                    }
                }
                ShizukuStatus.NOT_RUNNING, ShizukuStatus.NOT_INSTALLED -> {
                    Text(
                        text = if (shizukuStatus == ShizukuStatus.NOT_INSTALLED) {
                            "Aplikasi Shizuku belum terpasang. Pasang Shizuku lalu jalankan via ADB atau Wireless Debugging."
                        } else {
                            "Layanan Shizuku belum berjalan. Jalankan Shizuku via Wireless Debugging atau perintah ADB berikut:"
                        },
                        fontSize = 13.sp,
                        color = StretchColors.TextSecondary,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(StretchColors.Background, RoundedCornerShape(6.dp))
                            .border(1.dp, StretchColors.Border, RoundedCornerShape(6.dp))
                            .padding(10.dp),
                    ) {
                        Text(
                            text = SHIZUKU_ADB_COMMAND,
                            style = MonoStyle.copy(fontSize = 11.sp, color = StretchColors.TextPrimary),
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(SHIZUKU_ADB_COMMAND))
                            copiedCommand = true
                        },
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, StretchColors.Border),
                    ) {
                        Text(
                            text = if (copiedCommand) "Perintah ADB Disalin" else "Salin Perintah ADB",
                            color = StretchColors.TextPrimary,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }

        // Usage Access Card
        HairlineCard {
            StatusHeaderRow(
                title = "Usage Access (Deteksi Game)",
                badge = if (hasUsageAccess) "GRANTED" else "REQUIRED",
                badgeColor = if (hasUsageAccess) StretchColors.ActiveGreen else StretchColors.WatchdogAmber,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (hasUsageAccess) {
                    "Izin PACKAGE_USAGE_STATS aktif untuk mendeteksi game di foreground."
                } else {
                    "Dibutuhkan agar Auto-Stretch Engine mengetahui kapan game dibuka dan ditutup."
                },
                fontSize = 13.sp,
                color = StretchColors.TextSecondary,
            )
            if (!hasUsageAccess) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching { context.startActivity(intent) }
                    },
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, StretchColors.WatchdogAmber),
                ) {
                    Text("Buka Izin Usage Access", color = StretchColors.WatchdogAmber, fontSize = 13.sp)
                }
            }
        }

        // Android 13+ Notification Permission Card
        if (showNotificationBanner && !hasNotificationPermission) {
            HairlineCard(borderColor = StretchColors.WatchdogAmber) {
                StatusHeaderRow(
                    title = "Izin Notifikasi (Android 13+)",
                    badge = "DENIED",
                    badgeColor = StretchColors.WatchdogAmber,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Diperlukan untuk menampilkan notifikasi persisten dengan tombol darurat Reset Screen Now.",
                    fontSize = 13.sp,
                    color = StretchColors.TextSecondary,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = onRequestNotificationPermission,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StretchColors.WatchdogAmber,
                        contentColor = StretchColors.Background,
                    ),
                ) {
                    Text("Izinkan Notifikasi", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun StatusHeaderRow(
    title: String,
    badge: String,
    badgeColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = StretchColors.TextPrimary,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .background(badgeColor.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                .border(1.dp, badgeColor.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(badgeColor),
            )
            Text(
                text = badge,
                style = MonoStyle.copy(fontSize = 11.sp, color = badgeColor, fontWeight = FontWeight.Bold),
            )
        }
    }
}

@Composable
private fun ResolutionSlot(
    label: String,
    value: String,
    subValue: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(StretchColors.SurfaceElevated, RoundedCornerShape(8.dp))
            .border(1.dp, StretchColors.Border, RoundedCornerShape(8.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MonoStyle.copy(fontSize = 10.sp, color = StretchColors.TextSecondary),
        )
        Text(
            text = value,
            style = MonoStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold, color = accentColor),
        )
        HorizontalDivider(color = StretchColors.Border, thickness = 1.dp)
        Text(
            text = subValue,
            style = MonoStyle.copy(fontSize = 12.sp, color = StretchColors.TextSecondary),
        )
    }
}
