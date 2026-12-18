package com.stretchbox.app.data

import com.stretchbox.app.core.RatioPreset

enum class OrientationLock {
    DEFAULT,
    LANDSCAPE,
}

enum class StretchMode(val label: String) {
    FREEFORM_IPAD("Freeform iPad"),
    WM_SIZE("WM Size"),
}

data class GameProfile(
    val packageName: String,
    val appName: String,
    val enabled: Boolean = false,
    val resolutionW: Int,
    val resolutionH: Int,
    val dpi: Int,
    val ratioPreset: RatioPreset = RatioPreset.RATIO_4_3,
    val scalePercent: Int = 100,
    val orientationLock: OrientationLock = OrientationLock.DEFAULT,
    val stretchMode: StretchMode = StretchMode.WM_SIZE,
    val triggerResizeHack: Boolean = false,
    val revertDelayMs: Long = 1500L,
)

data class EngineSettings(
    val autoStretchEnabled: Boolean = false,
    val pollingIntervalMs: Long = 1500L,
    val defaultRevertDelayMs: Long = 1500L,
    val bootAutoResetEnabled: Boolean = true,
    val floatingHudEnabled: Boolean = false,
    val dryRunMode: Boolean = false,
) {
    fun clamped(): EngineSettings = copy(
        pollingIntervalMs = pollingIntervalMs.coerceIn(MIN_POLLING_INTERVAL_MS, MAX_POLLING_INTERVAL_MS),
        defaultRevertDelayMs = defaultRevertDelayMs.coerceIn(MIN_REVERT_DELAY_MS, MAX_REVERT_DELAY_MS),
    )

    companion object {
        const val MIN_POLLING_INTERVAL_MS = 1000L
        const val MAX_POLLING_INTERVAL_MS = 2000L
        const val MIN_REVERT_DELAY_MS = 0L
        const val MAX_REVERT_DELAY_MS = 30_000L
    }
}

data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val isGame: Boolean,
    val versionName: String = "",
)

data class EngineRuntimeState(
    val isServiceRunning: Boolean = false,
    val isScreenOn: Boolean = true,
    val currentForegroundPackage: String? = null,
    val activeProfilePackage: String? = null,
    val stretchHoldActive: Boolean = false,
    /** Package kept in persistent Full Stretch by FullStretchHoldManager, if any. */
    val holdPackage: String? = null,
)
