package com.stretchbox.app.core

import android.content.Context
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display
import android.view.Surface
import android.view.WindowManager
import com.stretchbox.app.shell.ShellExecutor
import com.stretchbox.app.shell.ShizukuStatus
import kotlin.math.roundToInt

enum class RatioPreset(val label: String, val ratioWidth: Int, val ratioHeight: Int) {
    NATIVE("Native", 0, 0),
    RATIO_4_3("4:3", 4, 3),
    RATIO_5_4("5:4", 5, 4),
    RATIO_1_1("1:1", 1, 1),
    RATIO_16_10("16:10", 16, 10),
    CUSTOM("Custom", 0, 0),
}

data class PhysicalDisplayMetrics(
    val width: Int,
    val height: Int,
    val densityDpi: Int,
)

data class TargetResolution(
    val width: Int,
    val height: Int,
    val densityDpi: Int,
)

data class FreeformBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

object DisplayMetricsHelper {
    const val MIN_SCALE_PERCENT = 50
    const val MAX_SCALE_PERCENT = 100
    const val GPU_ALIGNMENT = 8

    private val WM_SIZE_REGEX = Regex("""Physical size:\s*(\d+)\s*x\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val WM_DENSITY_REGEX = Regex("""Physical density:\s*(\d+)""", RegexOption.IGNORE_CASE)

    fun parseWmSize(output: String?): Pair<Int, Int>? {
        val match = output?.let { WM_SIZE_REGEX.find(it) } ?: return null
        val w = match.groupValues[1].toIntOrNull() ?: return null
        val h = match.groupValues[2].toIntOrNull() ?: return null
        return if (w > 0 && h > 0) w to h else null
    }

    fun parseWmDensity(output: String?): Int? {
        val match = output?.let { WM_DENSITY_REGEX.find(it) } ?: return null
        return match.groupValues[1].toIntOrNull()?.takeIf { it > 0 }
    }

    @Suppress("DEPRECATION")
    fun readPhysicalMetrics(context: Context): PhysicalDisplayMetrics? {
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
            ?: (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay
        val mode = display?.mode ?: return null
        val density = DisplayMetrics.DENSITY_DEVICE_STABLE.takeIf { it > 0 }
            ?: context.resources.displayMetrics.densityDpi
        if (mode.physicalWidth <= 0 || mode.physicalHeight <= 0 || density <= 0) return null
        return PhysicalDisplayMetrics(mode.physicalWidth, mode.physicalHeight, density)
    }

    suspend fun readPhysicalMetrics(
        shellExecutor: ShellExecutor,
        context: Context? = null,
    ): PhysicalDisplayMetrics? {
        if (shellExecutor.checkStatus() == ShizukuStatus.AUTHORIZED) {
            val sizeResult = shellExecutor.exec("wm size")
            val densityResult = shellExecutor.exec("wm density")
            val size = if (sizeResult.isSuccess) parseWmSize(sizeResult.stdout) else null
            val density = if (densityResult.isSuccess) parseWmDensity(densityResult.stdout) else null
            if (size != null && density != null) {
                return PhysicalDisplayMetrics(size.first, size.second, density)
            }
        }
        return context?.let(::readPhysicalMetrics)
    }

    fun alignToMultiple(value: Int, multiple: Int = GPU_ALIGNMENT): Int {
        require(multiple > 0) { "Alignment multiple must be positive" }
        return (((value + multiple / 2) / multiple) * multiple).coerceAtLeast(multiple)
    }

    fun calculateTargetResolution(
        physical: PhysicalDisplayMetrics,
        preset: RatioPreset,
        scalePercent: Int = MAX_SCALE_PERCENT,
        customWidth: Int? = null,
        customHeight: Int? = null,
    ): TargetResolution {
        require(physical.width > 0 && physical.height > 0 && physical.densityDpi > 0) {
            "Physical display metrics must be positive"
        }
        val scale = scalePercent.coerceIn(MIN_SCALE_PERCENT, MAX_SCALE_PERCENT) / 100f
        val (rawWidth, rawHeight) = when (preset) {
            RatioPreset.NATIVE -> (physical.width * scale) to (physical.height * scale)
            RatioPreset.CUSTOM -> {
                val baseW = customWidth?.takeIf { it > 0 } ?: physical.width
                val baseH = customHeight?.takeIf { it > 0 } ?: physical.height
                (baseW * scale) to (baseH * scale)
            }
            else -> {
                val shortSide = minOf(physical.width, physical.height) * scale
                val longSide = shortSide * (preset.ratioWidth.toFloat() / preset.ratioHeight.toFloat())
                if (physical.height >= physical.width) shortSide to longSide else longSide to shortSide
            }
        }

        val targetW = alignToMultiple(rawWidth.roundToInt())
        val targetH = alignToMultiple(rawHeight.roundToInt())

        // Scale DPI by the constraining short side so UI elements keep their physical dp size.
        val physicalShort = minOf(physical.width, physical.height).toFloat()
        val targetShort = minOf(targetW, targetH).toFloat()
        val recommendedDpi = (physical.densityDpi * (targetShort / physicalShort))
            .roundToInt()
            .coerceIn(ResolutionValidator.MIN_DPI, ResolutionValidator.MAX_DPI)

        return TargetResolution(targetW, targetH, recommendedDpi)
    }

    @Suppress("DEPRECATION")
    fun readCurrentScreenSize(context: Context): Pair<Int, Int>? {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return null
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            if (bounds.width() > 0 && bounds.height() > 0) bounds.width() to bounds.height() else null
        } else {
            val point = android.graphics.Point()
            wm.defaultDisplay?.getRealSize(point)
            if (point.x > 0 && point.y > 0) point.x to point.y else null
        }
    }

    /** Swap w/h when the metrics orientation disagrees with the actual display rotation. */
    fun orientSize(width: Int, height: Int, landscapeRotation: Boolean): Pair<Int, Int> {
        val landscapeSize = width > height
        return if (landscapeSize != landscapeRotation) height to width else width to height
    }

    /**
     * Current screen size corrected by the real display rotation. Some ROMs (HyperOS)
     * report maximumWindowMetrics in natural orientation regardless of rotation, which
     * made landscape detection lie forever on portrait-natural panels.
     */
    @Suppress("DEPRECATION")
    fun readOrientedScreenSize(context: Context): Pair<Int, Int>? {
        val base = readCurrentScreenSize(context) ?: return null
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
            ?: (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay
            ?: return base
        val landscapeRotation = display.rotation == Surface.ROTATION_90 ||
            display.rotation == Surface.ROTATION_270
        return orientSize(base.first, base.second, landscapeRotation)
    }

    /** Centered Freeform bounds fitting inside the current screen orientation (avoids portrait clipping). */
    fun calculateFreeformBounds(
        screenWidth: Int,
        screenHeight: Int,
        preset: RatioPreset,
        scalePercent: Int = MAX_SCALE_PERCENT,
    ): FreeformBounds {
        val safeW = screenWidth.coerceAtLeast(16)
        val safeH = screenHeight.coerceAtLeast(16)
        val scale = scalePercent.coerceIn(MIN_SCALE_PERCENT, MAX_SCALE_PERCENT) / 100f
        val (targetW, targetH) = when (preset) {
            RatioPreset.NATIVE, RatioPreset.CUSTOM -> {
                alignToMultiple((safeW * scale).roundToInt()).coerceIn(16, safeW) to
                    alignToMultiple((safeH * scale).roundToInt()).coerceIn(16, safeH)
            }
            else -> {
                val ratio = preset.ratioWidth.toFloat() / preset.ratioHeight.toFloat()
                if (safeW >= safeH) {
                    val h = alignToMultiple((safeH * scale).roundToInt()).coerceIn(16, safeH)
                    val w = alignToMultiple((h * ratio).roundToInt()).coerceIn(16, safeW)
                    w to h
                } else {
                    // Portrait: keep width within screen so window never clips off the right edge.
                    val w = alignToMultiple((safeW * scale).roundToInt()).coerceIn(16, safeW)
                    val h = alignToMultiple((w / ratio).roundToInt()).coerceIn(16, safeH)
                    w to h
                }
            }
        }
        val left = ((safeW - targetW) / 2).coerceAtLeast(0)
        val top = ((safeH - targetH) / 2).coerceAtLeast(0)
        return FreeformBounds(left, top, left + targetW, top + targetH)
    }

    /** Centered landscape Freeform bounds for non-root iPad View without wm size letterboxing. */
    fun calculateLandscapeFreeformBounds(
        physical: PhysicalDisplayMetrics,
        preset: RatioPreset,
        scalePercent: Int = MAX_SCALE_PERCENT,
    ): FreeformBounds = calculateFreeformBounds(
        screenWidth = maxOf(physical.width, physical.height),
        screenHeight = minOf(physical.width, physical.height),
        preset = preset,
        scalePercent = scalePercent,
    )
}
