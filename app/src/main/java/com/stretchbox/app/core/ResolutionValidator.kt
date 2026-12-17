package com.stretchbox.app.core

data class ValidationResult(
    val isValid: Boolean,
    val width: Int,
    val height: Int,
    val densityDpi: Int,
    val wasClamped: Boolean = false,
    val reason: String? = null,
)

object ResolutionValidator {
    const val MIN_DIMENSION_PX = 480
    const val MAX_SCALE_FACTOR = 1.5f
    const val MIN_DPI = 160
    const val MAX_DPI = 640

    fun validate(
        width: Int,
        height: Int,
        densityDpi: Int,
        physical: PhysicalDisplayMetrics,
    ): ValidationResult {
        if (physical.width <= 0 || physical.height <= 0 || physical.densityDpi <= 0) {
            return ValidationResult(false, width, height, densityDpi, reason = "Invalid physical display baseline")
        }
        if (width <= 0 || height <= 0 || densityDpi <= 0) {
            return ValidationResult(false, width, height, densityDpi, reason = "Dimensions and density must be positive")
        }

        val maxW = (physical.width * MAX_SCALE_FACTOR).toInt()
        val maxH = (physical.height * MAX_SCALE_FACTOR).toInt()
        if (width < MIN_DIMENSION_PX || height < MIN_DIMENSION_PX) {
            return ValidationResult(
                isValid = false,
                width = width,
                height = height,
                densityDpi = densityDpi,
                reason = "Resolution ${width}x${height} is below minimum ${MIN_DIMENSION_PX}px",
            )
        }
        if (width > maxW || height > maxH) {
            return ValidationResult(
                isValid = false,
                width = width,
                height = height,
                densityDpi = densityDpi,
                reason = "Resolution ${width}x${height} exceeds ${MAX_SCALE_FACTOR}x physical max (${maxW}x${maxH})",
            )
        }

        val step = DisplayMetricsHelper.GPU_ALIGNMENT
        // Floor max bounds to alignment step so rounding up never crosses the 1.5x limit.
        val maxAlignedW = (maxW / step) * step
        val maxAlignedH = (maxH / step) * step
        if (maxAlignedW < MIN_DIMENSION_PX || maxAlignedH < MIN_DIMENSION_PX) {
            return ValidationResult(false, width, height, densityDpi, reason = "Physical panel bounds too small")
        }

        val alignedW = DisplayMetricsHelper.alignToMultiple(width, step).coerceIn(MIN_DIMENSION_PX, maxAlignedW)
        val alignedH = DisplayMetricsHelper.alignToMultiple(height, step).coerceIn(MIN_DIMENSION_PX, maxAlignedH)
        val clampedDpi = densityDpi.coerceIn(MIN_DPI, MAX_DPI)

        val adjustments = buildList {
            if (alignedW != width || alignedH != height) {
                add("aligned resolution to ${alignedW}x${alignedH}")
            }
            if (clampedDpi != densityDpi) {
                add("clamped DPI to $clampedDpi (safe range $MIN_DPI..$MAX_DPI)")
            }
        }

        return ValidationResult(
            isValid = true,
            width = alignedW,
            height = alignedH,
            densityDpi = clampedDpi,
            wasClamped = adjustments.isNotEmpty(),
            reason = adjustments.takeIf { it.isNotEmpty() }?.joinToString("; "),
        )
    }
}
