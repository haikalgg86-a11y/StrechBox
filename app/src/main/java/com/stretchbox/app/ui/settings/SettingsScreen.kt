package com.stretchbox.app.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stretchbox.app.data.EngineSettings
import com.stretchbox.app.shell.ShellLogEntry
import com.stretchbox.app.ui.theme.HairlineCard
import com.stretchbox.app.ui.theme.MonoStyle
import com.stretchbox.app.ui.theme.StretchColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private const val MAX_COPY_CHARS = 100_000
private const val SMALL_COPY_CHARS = 20_000

@Composable
fun SettingsScreen(
    settings: EngineSettings,
    hasOverlayPermission: Boolean,
    logs: List<ShellLogEntry>,
    onUpdateSettings: ((EngineSettings) -> EngineSettings) -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        item {
            Text(
                text = "Settings & Logs",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = StretchColors.TextPrimary,
            )
        }

        item {
            HairlineCard {
                Text(
                    text = "ENGINE & DETEKSI",
                    style = MonoStyle.copy(fontSize = 11.sp, color = StretchColors.TextSecondary),
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Interval Polling Foreground", fontSize = 13.sp, color = StretchColors.TextPrimary)
                    Text(
                        text = "${settings.pollingIntervalMs} ms",
                        style = MonoStyle.copy(fontSize = 13.sp, color = StretchColors.ActiveGreen),
                    )
                }
                Slider(
                    value = settings.pollingIntervalMs.toFloat(),
                    onValueChange = { v ->
                        val snapped = ((v / 100f).roundToInt() * 100L).coerceIn(
                            EngineSettings.MIN_POLLING_INTERVAL_MS,
                            EngineSettings.MAX_POLLING_INTERVAL_MS,
                        )
                        onUpdateSettings { it.copy(pollingIntervalMs = snapped) }
                    },
                    valueRange = EngineSettings.MIN_POLLING_INTERVAL_MS.toFloat()..EngineSettings.MAX_POLLING_INTERVAL_MS.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = StretchColors.ActiveGreen,
                        activeTrackColor = StretchColors.ActiveGreen,
                        inactiveTrackColor = StretchColors.Border,
                    ),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Default Jeda Revert", fontSize = 13.sp, color = StretchColors.TextPrimary)
                    Text(
                        text = "${settings.defaultRevertDelayMs} ms",
                        style = MonoStyle.copy(fontSize = 13.sp, color = StretchColors.ActiveGreen),
                    )
                }
                Slider(
                    value = settings.defaultRevertDelayMs.coerceIn(500L, 5000L).toFloat(),
                    onValueChange = { v ->
                        val snapped = ((v / 250f).roundToInt() * 250L).coerceIn(500L, 5000L)
                        onUpdateSettings { it.copy(defaultRevertDelayMs = snapped) }
                    },
                    valueRange = 500f..5000f,
                    colors = SliderDefaults.colors(
                        thumbColor = StretchColors.ActiveGreen,
                        activeTrackColor = StretchColors.ActiveGreen,
                        inactiveTrackColor = StretchColors.Border,
                    ),
                )

                HorizontalDivider(color = StretchColors.Border, modifier = Modifier.padding(vertical = 8.dp))

                SettingSwitchRow(
                    title = "Boot Auto-Reset",
                    subtitle = "Pulihkan resolusi native otomatis setelah reboot jika status masih non-native.",
                    checked = settings.bootAutoResetEnabled,
                    onCheckedChange = { checked ->
                        onUpdateSettings { it.copy(bootAutoResetEnabled = checked) }
                    },
                )

                HorizontalDivider(color = StretchColors.Border, modifier = Modifier.padding(vertical = 8.dp))

                SettingSwitchRow(
                    title = "Dry-Run Mode (Simulasi)",
                    subtitle = "Log perintah shell tanpa mengeksekusi wm size / wm density ke sistem.",
                    checked = settings.dryRunMode,
                    onCheckedChange = { checked ->
                        onUpdateSettings { it.copy(dryRunMode = checked) }
                    },
                )

                HorizontalDivider(color = StretchColors.Border, modifier = Modifier.padding(vertical = 8.dp))

                SettingSwitchRow(
                    title = "Floating HUD (iPad / Full / Reset)",
                    subtitle = if (hasOverlayPermission) {
                        "Tombol melayang di dalam game untuk memicu Freeform iPad View atau expand Fullscreen."
                    } else {
                        "Perlu izin Tampilkan di Atas Aplikasi Lain (Overlay)."
                    },
                    checked = settings.floatingHudEnabled && hasOverlayPermission,
                    onCheckedChange = { checked ->
                        if (checked && !Settings.canDrawOverlays(context)) {
                            val overlayIntent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}"),
                            ).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching { context.startActivity(overlayIntent) }
                        } else {
                            onUpdateSettings { it.copy(floatingHudEnabled = checked) }
                        }
                    },
                )

                HorizontalDivider(color = StretchColors.Border, modifier = Modifier.padding(vertical = 10.dp))

                OutlinedButton(
                    onClick = {
                        val batteryIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        val fallbackIntent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        ).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching { context.startActivity(batteryIntent) }
                            .onFailure { runCatching { context.startActivity(fallbackIntent) } }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, StretchColors.Border),
                ) {
                    Text("Battery Optimization Exemption", color = StretchColors.TextPrimary, fontSize = 13.sp)
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "LIVE SHELL LOG (${logs.size}/50)",
                    style = MonoStyle.copy(fontSize = 12.sp, color = StretchColors.TextSecondary),
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = {
                        // Oldest-first plain text so the whole log pastes cleanly into chat/notes.
                        val text = logs.joinToString("\n") { entry ->
                            buildString {
                                append("[${timeFormatter.format(Date(entry.timestampMs))}] exit=${entry.exitCode} $ ${entry.command}")
                                if (entry.stdout.isNotBlank()) append("\n${entry.stdout.trim()}")
                                if (entry.stderr.isNotBlank()) append("\nstderr: ${entry.stderr.trim()}")
                            }
                        }
                        // Clipboard Binder transactions cap at ~1MB and throw on the
                        // main thread (force-close); bound the size and never crash.
                        val bounded = text.take(MAX_COPY_CHARS)
                        runCatching { clipboardManager.setText(AnnotatedString(bounded)) }
                            .onFailure {
                                runCatching {
                                    clipboardManager.setText(AnnotatedString(bounded.take(SMALL_COPY_CHARS)))
                                }
                            }
                    },
                    enabled = logs.isNotEmpty(),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, StretchColors.Border),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text("Copy", fontSize = 12.sp, color = StretchColors.TextPrimary)
                }
                OutlinedButton(
                    onClick = onClearLogs,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, StretchColors.Border),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text("Clear", fontSize = 12.sp, color = StretchColors.TextPrimary)
                }
            }
        }

        if (logs.isEmpty()) {
            item {
                HairlineCard {
                    Text(
                        text = "Belum ada perintah shell yang tercatat.",
                        style = MonoStyle.copy(fontSize = 12.sp, color = StretchColors.TextSecondary),
                    )
                }
            }
        } else {
            val reversedLogs = logs.asReversed()
            itemsIndexed(
                items = reversedLogs,
                key = { index, entry -> "${index}_${entry.timestampMs}_${entry.command}_${entry.exitCode}" },
            ) { _, entry ->
                val exitColor = if (entry.exitCode == 0) StretchColors.ActiveGreen else StretchColors.ErrorRed
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StretchColors.Surface, RoundedCornerShape(8.dp))
                        .border(1.dp, StretchColors.Border, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = timeFormatter.format(Date(entry.timestampMs)),
                            style = MonoStyle.copy(fontSize = 10.sp, color = StretchColors.TextSecondary),
                        )
                        Text(
                            text = "exit=${entry.exitCode}",
                            style = MonoStyle.copy(fontSize = 10.sp, color = exitColor, fontWeight = FontWeight.Bold),
                        )
                    }
                    Text(
                        text = "$ ${entry.command}",
                        style = MonoStyle.copy(fontSize = 12.sp, color = StretchColors.TextPrimary),
                    )
                    if (entry.stdout.isNotBlank()) {
                        Text(
                            text = entry.stdout.trim(),
                            style = MonoStyle.copy(fontSize = 11.sp, color = StretchColors.TextSecondary),
                        )
                    }
                    if (entry.stderr.isNotBlank()) {
                        Text(
                            text = entry.stderr.trim(),
                            style = MonoStyle.copy(fontSize = 11.sp, color = StretchColors.ErrorRed),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = StretchColors.TextPrimary)
            Text(subtitle, fontSize = 12.sp, color = StretchColors.TextSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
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
