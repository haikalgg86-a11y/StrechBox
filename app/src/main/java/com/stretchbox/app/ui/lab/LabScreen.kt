package com.stretchbox.app.ui.lab

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stretchbox.app.core.DisplayMetricsHelper
import com.stretchbox.app.core.PhysicalDisplayMetrics
import com.stretchbox.app.core.RatioPreset
import com.stretchbox.app.core.ResolutionValidator
import com.stretchbox.app.core.WatchdogState
import com.stretchbox.app.ui.theme.HairlineCard
import com.stretchbox.app.ui.theme.MonoStyle
import com.stretchbox.app.ui.theme.StretchColors
import kotlin.math.roundToInt

@Composable
fun LabScreen(
    physicalMetrics: PhysicalDisplayMetrics?,
    watchdogState: WatchdogState,
    onTest15Sec: (width: Int, height: Int, dpi: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val safePhysical = physicalMetrics ?: PhysicalDisplayMetrics(1080, 2400, 420)
    var selectedPreset by remember { mutableStateOf(RatioPreset.RATIO_4_3) }
    var scalePercent by remember { mutableIntStateOf(100) }
    var customWidthText by remember(safePhysical) { mutableStateOf(safePhysical.width.toString()) }
    var customHeightText by remember(safePhysical) { mutableStateOf(safePhysical.height.toString()) }

    val initialTarget = remember(safePhysical) {
        DisplayMetricsHelper.calculateTargetResolution(safePhysical, RatioPreset.RATIO_4_3, 100)
    }
    var targetDpi by remember(safePhysical) { mutableIntStateOf(initialTarget.densityDpi) }

    val customW = customWidthText.toIntOrNull()
    val customH = customHeightText.toIntOrNull()

    val computed = remember(safePhysical, selectedPreset, scalePercent, customW, customH) {
        if (selectedPreset == RatioPreset.CUSTOM) {
            val w = ((customW ?: 0) * (scalePercent / 100f)).roundToInt()
            val h = ((customH ?: 0) * (scalePercent / 100f)).roundToInt()
            val fallback = DisplayMetricsHelper.calculateTargetResolution(
                safePhysical,
                RatioPreset.CUSTOM,
                scalePercent,
                customW,
                customH,
            )
            fallback.copy(width = w, height = h)
        } else {
            DisplayMetricsHelper.calculateTargetResolution(
                physical = safePhysical,
                preset = selectedPreset,
                scalePercent = scalePercent,
            )
        }
    }

    val validation = remember(computed.width, computed.height, targetDpi, safePhysical) {
        ResolutionValidator.validate(computed.width, computed.height, targetDpi, safePhysical)
    }

    fun recalculateRecommendedDpi(preset: RatioPreset, scale: Int, cw: Int? = customW, ch: Int? = customH) {
        val next = DisplayMetricsHelper.calculateTargetResolution(safePhysical, preset, scale, cw, ch)
        targetDpi = next.densityDpi
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Lab Rasio",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = StretchColors.TextPrimary,
        )

        // Wireframe Comparison Canvas
        HairlineCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "WIREFRAME PREVIEW",
                    style = MonoStyle.copy(fontSize = 11.sp, color = StretchColors.TextSecondary),
                )
                Text(
                    text = "Native vs Target",
                    style = MonoStyle.copy(fontSize = 11.sp, color = StretchColors.ActiveGreen),
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .background(StretchColors.Background, RoundedCornerShape(8.dp))
                    .border(1.dp, StretchColors.Border, RoundedCornerShape(8.dp))
                    .padding(14.dp),
                contentAlignment = Alignment.Center,
            ) {
                val previewTargetW = if (validation.width > 0) validation.width else safePhysical.width
                val previewTargetH = if (validation.height > 0) validation.height else safePhysical.height
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val maxW = maxOf(safePhysical.width, previewTargetW).toFloat().coerceAtLeast(1f)
                    val maxH = maxOf(safePhysical.height, previewTargetH).toFloat().coerceAtLeast(1f)
                    val scale = minOf(size.width / maxW, size.height / maxH) * 0.92f

                    val nativeW = safePhysical.width * scale
                    val nativeH = safePhysical.height * scale
                    val nativeTopLeft = Offset(
                        (size.width - nativeW) / 2f,
                        (size.height - nativeH) / 2f,
                    )

                    // Native frame (dashed outline)
                    drawRect(
                        color = StretchColors.Border.copy(alpha = 0.25f),
                        topLeft = nativeTopLeft,
                        size = Size(nativeW, nativeH),
                    )
                    drawRect(
                        color = StretchColors.TextSecondary,
                        topLeft = nativeTopLeft,
                        size = Size(nativeW, nativeH),
                        style = Stroke(
                            width = 1.5.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f),
                        ),
                    )

                    // Target frame (green outline + subtle fill)
                    val targetW = previewTargetW * scale
                    val targetH = previewTargetH * scale
                    val targetTopLeft = Offset(
                        (size.width - targetW) / 2f,
                        (size.height - targetH) / 2f,
                    )
                    val frameColor = if (validation.isValid) StretchColors.ActiveGreen else StretchColors.ErrorRed
                    drawRect(
                        color = frameColor.copy(alpha = 0.12f),
                        topLeft = targetTopLeft,
                        size = Size(targetW, targetH),
                    )
                    drawRect(
                        color = frameColor,
                        topLeft = targetTopLeft,
                        size = Size(targetW, targetH),
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "${previewTargetW} x ${previewTargetH}",
                        style = MonoStyle.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (validation.isValid) StretchColors.ActiveGreen else StretchColors.ErrorRed,
                        ),
                    )
                    Text(
                        text = "Native ${safePhysical.width}x${safePhysical.height}",
                        style = MonoStyle.copy(fontSize = 11.sp, color = StretchColors.TextSecondary),
                    )
                }
            }
        }

        // Preset Selector & Sliders
        HairlineCard {
            Text(
                text = "RASIO PRESET",
                style = MonoStyle.copy(fontSize = 11.sp, color = StretchColors.TextSecondary),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RatioPreset.entries.forEach { preset ->
                    val selected = preset == selectedPreset
                    FilterChip(
                        selected = selected,
                        onClick = {
                            selectedPreset = preset
                            recalculateRecommendedDpi(preset, scalePercent)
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

            if (selectedPreset == RatioPreset.CUSTOM) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = customWidthText,
                        onValueChange = { input ->
                            customWidthText = input.filter { it.isDigit() }.take(5)
                            recalculateRecommendedDpi(
                                RatioPreset.CUSTOM,
                                scalePercent,
                                customWidthText.toIntOrNull(),
                                customHeightText.toIntOrNull(),
                            )
                        },
                        label = { Text("Width (px)", fontSize = 12.sp) },
                        singleLine = true,
                        textStyle = MonoStyle.copy(fontSize = 14.sp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = StretchColors.ActiveGreen,
                            unfocusedBorderColor = StretchColors.Border,
                            focusedTextColor = StretchColors.TextPrimary,
                            unfocusedTextColor = StretchColors.TextPrimary,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = customHeightText,
                        onValueChange = { input ->
                            customHeightText = input.filter { it.isDigit() }.take(5)
                            recalculateRecommendedDpi(
                                RatioPreset.CUSTOM,
                                scalePercent,
                                customWidthText.toIntOrNull(),
                                customHeightText.toIntOrNull(),
                            )
                        },
                        label = { Text("Height (px)", fontSize = 12.sp) },
                        singleLine = true,
                        textStyle = MonoStyle.copy(fontSize = 14.sp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = StretchColors.ActiveGreen,
                            unfocusedBorderColor = StretchColors.Border,
                            focusedTextColor = StretchColors.TextPrimary,
                            unfocusedTextColor = StretchColors.TextPrimary,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Skala Resolusi", fontSize = 13.sp, color = StretchColors.TextPrimary)
                Text(
                    text = "$scalePercent%",
                    style = MonoStyle.copy(fontSize = 13.sp, color = StretchColors.ActiveGreen),
                )
            }
            Slider(
                value = scalePercent.toFloat(),
                onValueChange = { v ->
                    val nextScale = v.roundToInt().coerceIn(
                        DisplayMetricsHelper.MIN_SCALE_PERCENT,
                        DisplayMetricsHelper.MAX_SCALE_PERCENT,
                    )
                    scalePercent = nextScale
                    recalculateRecommendedDpi(selectedPreset, nextScale)
                },
                valueRange = DisplayMetricsHelper.MIN_SCALE_PERCENT.toFloat()..DisplayMetricsHelper.MAX_SCALE_PERCENT.toFloat(),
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
                Text("Target DPI", fontSize = 13.sp, color = StretchColors.TextPrimary)
                Text(
                    text = "$targetDpi DPI",
                    style = MonoStyle.copy(fontSize = 13.sp, color = StretchColors.ActiveGreen),
                )
            }
            Slider(
                value = targetDpi.toFloat(),
                onValueChange = { v ->
                    targetDpi = v.roundToInt().coerceIn(ResolutionValidator.MIN_DPI, ResolutionValidator.MAX_DPI)
                },
                valueRange = ResolutionValidator.MIN_DPI.toFloat()..ResolutionValidator.MAX_DPI.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = StretchColors.ActiveGreen,
                    activeTrackColor = StretchColors.ActiveGreen,
                    inactiveTrackColor = StretchColors.Border,
                ),
            )
        }

        // Validation Status Banner
        val bannerColor = when {
            !validation.isValid -> StretchColors.ErrorRed
            validation.wasClamped -> StretchColors.WatchdogAmber
            else -> StretchColors.ActiveGreen
        }
        HairlineCard(borderColor = bannerColor.copy(alpha = 0.7f)) {
            Text(
                text = when {
                    !validation.isValid -> "INVALID: ${validation.reason}"
                    validation.wasClamped -> "ADJUSTED (${validation.width}x${validation.height} @ ${validation.densityDpi} DPI): ${validation.reason}"
                    else -> "VALID: ${validation.width}x${validation.height} @ ${validation.densityDpi} DPI"
                },
                style = MonoStyle.copy(fontSize = 12.sp, color = bannerColor),
            )
        }

        if (selectedPreset != RatioPreset.NATIVE) {
            HairlineCard(borderColor = StretchColors.WatchdogAmber.copy(alpha = 0.6f)) {
                Text(
                    text = "Info Non-Root: Test 15 Detik memakai wm size sehingga SurfaceFlinger tetap mengunci rasio (muncul bar hitam di sisi layar). Untuk PUBGM iPad View tanpa bar hitam, gunakan mode Freeform iPad di tab Games + aktifkan Floating HUD di Settings.",
                    fontSize = 12.sp,
                    color = StretchColors.TextSecondary,
                )
            }
        }

        val isPending = watchdogState is WatchdogState.PendingConfirmation ||
            watchdogState is WatchdogState.Reverting
        Button(
            onClick = { onTest15Sec(validation.width, validation.height, validation.densityDpi) },
            enabled = validation.isValid && physicalMetrics != null && !isPending,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = StretchColors.ActiveGreen,
                contentColor = StretchColors.Background,
                disabledContainerColor = StretchColors.SurfaceElevated,
                disabledContentColor = StretchColors.TextSecondary,
            ),
            border = BorderStroke(1.dp, StretchColors.Border),
        ) {
            Text(
                text = if (physicalMetrics == null) "Menunggu Metrik Fisik..." else "Test 15 Detik",
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
            )
        }
    }
}
