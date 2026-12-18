package com.stretchbox.app.ui.games

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stretchbox.app.core.DisplayMetricsHelper
import com.stretchbox.app.core.PhysicalDisplayMetrics
import com.stretchbox.app.core.RatioPreset
import com.stretchbox.app.core.ResolutionValidator
import com.stretchbox.app.data.GameProfile
import com.stretchbox.app.data.InstalledAppInfo
import com.stretchbox.app.data.OrientationLock
import com.stretchbox.app.data.StretchMode
import com.stretchbox.app.ui.theme.HairlineCard
import com.stretchbox.app.ui.theme.MonoStyle
import com.stretchbox.app.ui.theme.StretchColors
import kotlin.math.roundToInt

@Composable
fun GamesScreen(
    apps: List<InstalledAppInfo>,
    isLoading: Boolean,
    profiles: Map<String, GameProfile>,
    physicalMetrics: PhysicalDisplayMetrics?,
    defaultRevertDelayMs: Long,
    onRefreshApps: () -> Unit,
    onToggleProfileEnabled: (app: InstalledAppInfo, enabled: Boolean) -> Unit,
    onSaveProfile: (GameProfile) -> Unit,
    onDeleteProfile: (packageName: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var searchQuery by remember { mutableStateOf("") }
    var gamesOnly by remember { mutableStateOf(true) }
    var editingApp by remember { mutableStateOf<InstalledAppInfo?>(null) }

    val filteredApps = remember(apps, searchQuery, gamesOnly) {
        val q = searchQuery.trim()
        apps.filter { app ->
            (!gamesOnly || app.isGame) &&
                (q.isEmpty() ||
                    app.appName.contains(q, ignoreCase = true) ||
                    app.packageName.contains(q, ignoreCase = true))
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Games & Profil",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = StretchColors.TextPrimary,
            )
            OutlinedButton(
                onClick = onRefreshApps,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, StretchColors.Border),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(if (isLoading) "Scanning..." else "Scan", fontSize = 12.sp, color = StretchColors.TextPrimary)
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Cari nama game atau package...", fontSize = 13.sp, color = StretchColors.TextSecondary) },
            singleLine = true,
            textStyle = MonoStyle.copy(fontSize = 13.sp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = StretchColors.ActiveGreen,
                unfocusedBorderColor = StretchColors.Border,
                focusedContainerColor = StretchColors.Surface,
                unfocusedContainerColor = StretchColors.Surface,
                focusedTextColor = StretchColors.TextPrimary,
                unfocusedTextColor = StretchColors.TextPrimary,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterTabChip(
                label = "Games",
                selected = gamesOnly,
                onClick = { gamesOnly = true },
            )
            FilterTabChip(
                label = "All Apps",
                selected = !gamesOnly,
                onClick = { gamesOnly = false },
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "${filteredApps.size} apps",
                style = MonoStyle.copy(fontSize = 11.sp, color = StretchColors.TextSecondary),
            )
        }

        if (filteredApps.isEmpty()) {
            HairlineCard {
                Text(
                    text = if (isLoading) {
                        "Memindai daftar aplikasi terpasang..."
                    } else if (gamesOnly) {
                        "Tidak ada game terdeteksi. Coba tab All Apps untuk menambah manual."
                    } else {
                        "Tidak ada aplikasi yang cocok."
                    },
                    fontSize = 13.sp,
                    color = StretchColors.TextSecondary,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                items(filteredApps, key = { it.packageName }) { app ->
                    val profile = profiles[app.packageName]
                    AppProfileRow(
                        app = app,
                        profile = profile,
                        onClick = { editingApp = app },
                        onToggleEnabled = { checked -> onToggleProfileEnabled(app, checked) },
                    )
                }
            }
        }
    }

    editingApp?.let { targetApp ->
        ProfileConfigSheet(
            app = targetApp,
            existingProfile = profiles[targetApp.packageName],
            physicalMetrics = physicalMetrics,
            defaultRevertDelayMs = defaultRevertDelayMs,
            onDismiss = { editingApp = null },
            onSave = { saved ->
                onSaveProfile(saved)
                editingApp = null
            },
            onDelete = {
                onDeleteProfile(targetApp.packageName)
                editingApp = null
            },
        )
    }
}

@Composable
private fun FilterTabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = if (selected) StretchColors.Background else StretchColors.TextPrimary,
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = StretchColors.ActiveGreen,
            containerColor = StretchColors.Surface,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = StretchColors.Border,
            selectedBorderColor = StretchColors.ActiveGreen,
        ),
    )
}

@Composable
private fun AppProfileRow(
    app: InstalledAppInfo,
    profile: GameProfile?,
    onClick: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
) {
    val isEnabled = profile?.enabled == true
    HairlineCard(
        modifier = Modifier.clickable(onClick = onClick),
        borderColor = if (isEnabled) StretchColors.ActiveGreen.copy(alpha = 0.7f) else StretchColors.Border,
        contentPadding = 12.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = app.appName,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = StretchColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (app.isGame) {
                        Box(
                            modifier = Modifier
                                .background(StretchColors.SurfaceElevated, RoundedCornerShape(4.dp))
                                .border(1.dp, StretchColors.Border, RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        ) {
                            Text(
                                text = "GAME",
                                style = MonoStyle.copy(fontSize = 9.sp, color = StretchColors.TextSecondary),
                            )
                        }
                    }
                }
                Text(
                    text = app.packageName,
                    style = MonoStyle.copy(fontSize = 11.sp, color = StretchColors.TextSecondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (profile != null) {
                    val badgeText = if (profile.stretchMode == StretchMode.FREEFORM_IPAD) {
                        "Freeform iPad • ${profile.ratioPreset.label} • ${profile.scalePercent}%"
                    } else {
                        "${profile.ratioPreset.label} • ${profile.resolutionW}×${profile.resolutionH} • ${profile.dpi} DPI"
                    }
                    Box(
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .background(
                                color = if (isEnabled) StretchColors.ActiveGreen.copy(alpha = 0.14f) else StretchColors.SurfaceElevated,
                                shape = RoundedCornerShape(5.dp),
                            )
                            .border(
                                width = 1.dp,
                                color = if (isEnabled) StretchColors.ActiveGreen.copy(alpha = 0.45f) else StretchColors.Border,
                                shape = RoundedCornerShape(5.dp),
                            )
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = badgeText,
                            style = MonoStyle.copy(
                                fontSize = 10.sp,
                                color = if (isEnabled) StretchColors.ActiveGreen else StretchColors.TextSecondary,
                            ),
                        )
                    }
                }
            }

            Switch(
                checked = isEnabled,
                onCheckedChange = onToggleEnabled,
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileConfigSheet(
    app: InstalledAppInfo,
    existingProfile: GameProfile?,
    physicalMetrics: PhysicalDisplayMetrics?,
    defaultRevertDelayMs: Long,
    onDismiss: () -> Unit,
    onSave: (GameProfile) -> Unit,
    onDelete: () -> Unit,
) {
    val safePhysical = physicalMetrics ?: PhysicalDisplayMetrics(1080, 2400, 420)
    val defaultTarget = remember(safePhysical) {
        DisplayMetricsHelper.calculateTargetResolution(safePhysical, RatioPreset.RATIO_4_3, 100)
    }

    var enabled by remember(app.packageName) { mutableStateOf(existingProfile?.enabled ?: true) }
    var ratioPreset by remember(app.packageName) {
        mutableStateOf(existingProfile?.ratioPreset ?: RatioPreset.RATIO_4_3)
    }
    var scalePercent by remember(app.packageName) {
        mutableIntStateOf(existingProfile?.scalePercent ?: 100)
    }
    var customWText by remember(app.packageName) {
        mutableStateOf((existingProfile?.resolutionW ?: defaultTarget.width).toString())
    }
    var customHText by remember(app.packageName) {
        mutableStateOf((existingProfile?.resolutionH ?: defaultTarget.height).toString())
    }
    var dpi by remember(app.packageName) {
        mutableIntStateOf(existingProfile?.dpi ?: defaultTarget.densityDpi)
    }
    var dpiText by remember(app.packageName) {
        mutableStateOf((existingProfile?.dpi ?: defaultTarget.densityDpi).toString())
    }
    var orientationLock by remember(app.packageName) {
        mutableStateOf(existingProfile?.orientationLock ?: OrientationLock.DEFAULT)
    }
    var stretchMode by remember(app.packageName) {
        mutableStateOf(existingProfile?.stretchMode ?: StretchMode.FREEFORM_IPAD)
    }
    var triggerResizeHack by remember(app.packageName) {
        mutableStateOf(existingProfile?.triggerResizeHack ?: false)
    }
    var revertDelayMs by remember(app.packageName) {
        mutableLongStateOf((existingProfile?.revertDelayMs ?: defaultRevertDelayMs).coerceIn(500L, 5000L))
    }

    fun applyCalculated(preset: RatioPreset, scale: Int) {
        val target = DisplayMetricsHelper.calculateTargetResolution(
            physical = safePhysical,
            preset = preset,
            scalePercent = scale,
            customWidth = customWText.toIntOrNull(),
            customHeight = customHText.toIntOrNull(),
        )
        if (preset != RatioPreset.CUSTOM) {
            customWText = target.width.toString()
            customHText = target.height.toString()
        }
        dpi = target.densityDpi
        dpiText = target.densityDpi.toString()
    }

    val rawW = if (ratioPreset == RatioPreset.CUSTOM) {
        ((customWText.toIntOrNull() ?: 0) * (scalePercent / 100f)).roundToInt()
    } else {
        DisplayMetricsHelper.calculateTargetResolution(safePhysical, ratioPreset, scalePercent).width
    }
    val rawH = if (ratioPreset == RatioPreset.CUSTOM) {
        ((customHText.toIntOrNull() ?: 0) * (scalePercent / 100f)).roundToInt()
    } else {
        DisplayMetricsHelper.calculateTargetResolution(safePhysical, ratioPreset, scalePercent).height
    }

    val validation = ResolutionValidator.validate(rawW, rawH, dpi, safePhysical)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = StretchColors.Surface,
        contentColor = StretchColors.TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = app.appName,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = StretchColors.TextPrimary,
                    )
                    Text(
                        text = app.packageName,
                        style = MonoStyle.copy(fontSize = 11.sp, color = StretchColors.TextSecondary),
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { enabled = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = StretchColors.Background,
                        checkedTrackColor = StretchColors.ActiveGreen,
                        uncheckedThumbColor = StretchColors.TextSecondary,
                        uncheckedTrackColor = StretchColors.SurfaceElevated,
                    ),
                )
            }

            Text(
                text = "MODE STRETCH",
                style = MonoStyle.copy(fontSize = 11.sp, color = StretchColors.TextSecondary),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StretchMode.entries.forEach { mode ->
                    FilterTabChip(
                        label = mode.label,
                        selected = stretchMode == mode,
                        onClick = { stretchMode = mode },
                    )
                }
            }
            Text(
                text = if (stretchMode == StretchMode.FREEFORM_IPAD) {
                    "Tanpa wm size (bebas bar hitam). Memaksa jendela game ke rasio iPad View via Freeform + bisa diperbesar lewat Floating HUD."
                } else {
                    "Mengubah wm size & wm density sistem (rasio non-panel akan memunculkan bar hitam pada non-root Android)."
                },
                fontSize = 11.sp,
                color = if (stretchMode == StretchMode.FREEFORM_IPAD) StretchColors.ActiveGreen else StretchColors.WatchdogAmber,
            )

            Text(
                text = "RASIO",
                style = MonoStyle.copy(fontSize = 11.sp, color = StretchColors.TextSecondary),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RatioPreset.entries.forEach { preset ->
                    val selected = preset == ratioPreset
                    FilterChip(
                        selected = selected,
                        onClick = {
                            ratioPreset = preset
                            applyCalculated(preset, scalePercent)
                        },
                        label = {
                            Text(
                                text = preset.label,
                                style = MonoStyle.copy(
                                    fontSize = 12.sp,
                                    color = if (selected) StretchColors.Background else StretchColors.TextPrimary,
                                ),
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = StretchColors.ActiveGreen,
                            containerColor = StretchColors.SurfaceElevated,
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = StretchColors.Border,
                            selectedBorderColor = StretchColors.ActiveGreen,
                        ),
                    )
                }
            }

            if (ratioPreset == RatioPreset.CUSTOM) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = customWText,
                        onValueChange = { customWText = it.filter { ch -> ch.isDigit() }.take(5) },
                        label = { Text("Width", fontSize = 12.sp) },
                        singleLine = true,
                        textStyle = MonoStyle.copy(fontSize = 13.sp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = customHText,
                        onValueChange = { customHText = it.filter { ch -> ch.isDigit() }.take(5) },
                        label = { Text("Height", fontSize = 12.sp) },
                        singleLine = true,
                        textStyle = MonoStyle.copy(fontSize = 13.sp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Skala Resolusi", fontSize = 13.sp, color = StretchColors.TextPrimary)
                Text("$scalePercent%", style = MonoStyle.copy(fontSize = 13.sp, color = StretchColors.ActiveGreen))
            }
            Slider(
                value = scalePercent.toFloat(),
                onValueChange = { v ->
                    val next = v.roundToInt().coerceIn(50, 100)
                    scalePercent = next
                    applyCalculated(ratioPreset, next)
                },
                valueRange = 50f..100f,
                colors = SliderDefaults.colors(
                    thumbColor = StretchColors.ActiveGreen,
                    activeTrackColor = StretchColors.ActiveGreen,
                    inactiveTrackColor = StretchColors.Border,
                ),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("DPI (${ResolutionValidator.MIN_DPI}..${ResolutionValidator.MAX_DPI})", fontSize = 13.sp)
                OutlinedTextField(
                    value = dpiText,
                    onValueChange = { raw ->
                        val digits = raw.filter { it.isDigit() }.take(3)
                        dpiText = digits
                        digits.toIntOrNull()?.let { parsed ->
                            if (parsed in ResolutionValidator.MIN_DPI..ResolutionValidator.MAX_DPI) {
                                dpi = parsed
                            }
                        }
                    },
                    singleLine = true,
                    textStyle = MonoStyle.copy(fontSize = 13.sp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(0.32f),
                )
            }
            Slider(
                value = dpi.toFloat(),
                onValueChange = { v ->
                    val next = v.roundToInt().coerceIn(ResolutionValidator.MIN_DPI, ResolutionValidator.MAX_DPI)
                    dpi = next
                    dpiText = next.toString()
                },
                valueRange = ResolutionValidator.MIN_DPI.toFloat()..ResolutionValidator.MAX_DPI.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = StretchColors.ActiveGreen,
                    activeTrackColor = StretchColors.ActiveGreen,
                    inactiveTrackColor = StretchColors.Border,
                ),
            )

            Text(
                text = "ORIENTASI",
                style = MonoStyle.copy(fontSize = 11.sp, color = StretchColors.TextSecondary),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OrientationLock.entries.forEach { lock ->
                    FilterTabChip(
                        label = lock.name,
                        selected = orientationLock == lock,
                        onClick = { orientationLock = lock },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Trigger Resize Hack", fontSize = 14.sp, color = StretchColors.TextPrimary)
                    Text(
                        text = "Aktifkan flag force_resizable_activities & freeform_support",
                        fontSize = 11.sp,
                        color = StretchColors.TextSecondary,
                    )
                }
                Switch(
                    checked = triggerResizeHack,
                    onCheckedChange = { triggerResizeHack = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = StretchColors.Background,
                        checkedTrackColor = StretchColors.ActiveGreen,
                        uncheckedThumbColor = StretchColors.TextSecondary,
                        uncheckedTrackColor = StretchColors.SurfaceElevated,
                    ),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Jeda Revert", fontSize = 13.sp, color = StretchColors.TextPrimary)
                Text("${revertDelayMs} ms", style = MonoStyle.copy(fontSize = 13.sp, color = StretchColors.ActiveGreen))
            }
            Slider(
                value = revertDelayMs.toFloat(),
                onValueChange = { v ->
                    revertDelayMs = ((v / 250f).roundToInt() * 250L).coerceIn(500L, 5000L)
                },
                valueRange = 500f..5000f,
                colors = SliderDefaults.colors(
                    thumbColor = StretchColors.ActiveGreen,
                    activeTrackColor = StretchColors.ActiveGreen,
                    inactiveTrackColor = StretchColors.Border,
                ),
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StretchColors.Background, RoundedCornerShape(8.dp))
                    .border(
                        1.dp,
                        if (validation.isValid) StretchColors.ActiveGreen.copy(alpha = 0.6f) else StretchColors.ErrorRed,
                        RoundedCornerShape(8.dp),
                    )
                    .padding(10.dp),
            ) {
                Text(
                    text = if (validation.isValid) {
                        "Target: ${validation.width} x ${validation.height} @ ${validation.densityDpi} DPI"
                    } else {
                        "Invalid: ${validation.reason}"
                    },
                    style = MonoStyle.copy(
                        fontSize = 12.sp,
                        color = if (validation.isValid) StretchColors.ActiveGreen else StretchColors.ErrorRed,
                    ),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (existingProfile != null) {
                    OutlinedButton(
                        onClick = onDelete,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, StretchColors.ErrorRed),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = StretchColors.ErrorRed),
                    ) {
                        Text("Hapus", fontWeight = FontWeight.SemiBold)
                    }
                }
                Button(
                    onClick = {
                        onSave(
                            GameProfile(
                                packageName = app.packageName,
                                appName = app.appName,
                                enabled = enabled,
                                resolutionW = validation.width,
                                resolutionH = validation.height,
                                dpi = validation.densityDpi,
                                ratioPreset = ratioPreset,
                                scalePercent = scalePercent,
                                orientationLock = orientationLock,
                                stretchMode = stretchMode,
                                triggerResizeHack = triggerResizeHack,
                                revertDelayMs = revertDelayMs,
                            ),
                        )
                    },
                    enabled = validation.isValid,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StretchColors.ActiveGreen,
                        contentColor = StretchColors.Background,
                    ),
                ) {
                    Text("Simpan", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
