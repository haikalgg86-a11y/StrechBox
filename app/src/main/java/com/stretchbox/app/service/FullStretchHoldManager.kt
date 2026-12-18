package com.stretchbox.app.service

import com.stretchbox.app.core.DisplayMetricsHelper
import com.stretchbox.app.core.FreeformBounds
import com.stretchbox.app.core.PhysicalDisplayMetrics
import com.stretchbox.app.core.RatioPreset
import com.stretchbox.app.data.EngineRuntimeState
import com.stretchbox.app.shell.ShellExecutor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Persistent hold for HUD Full Stretch: PUBGM/HyperOS relayouts fullscreen back to native
 * a few seconds after a one-shot resize, so this loop keeps re-asserting the resize while
 * the user stays in the target game. Lives in AppContainer scope so it survives the HUD
 * being hidden (dragged to trash); the stretch itself is untouched by hiding the HUD.
 *
 * Freeform tasks do not drive display rotation, so landscape bounds get clamped to the
 * portrait width if the display is still portrait. Both entry points therefore lock the
 * display to landscape first and wait for the rotation to actually take effect.
 */
class FullStretchHoldManager(
    private val scope: CoroutineScope,
    private val shellExecutor: ShellExecutor,
    private val runtimeState: MutableStateFlow<EngineRuntimeState>,
    private val physicalProvider: () -> PhysicalDisplayMetrics?,
    private val ownPackageName: String,
    private val componentResolver: (String) -> String?,
    private val screenSizeProvider: () -> Pair<Int, Int>? = { null },
    private val intervalMs: Long = DEFAULT_INTERVAL_MS,
    private val rotationPollMs: Long = 200L,
    private val rotationWaitMs: Long = 3_000L,
) {
    @Volatile
    private var job: Job? = null

    val isHolding: Boolean get() = runtimeState.value.holdPackage != null

    suspend fun startFull(packageName: String) {
        stop(clearRuntime = false, restoreRotation = false)
        shellExecutor.setResizableFlags(true)
        runtimeState.update {
            it.copy(activeProfilePackage = packageName, stretchHoldActive = true, holdPackage = packageName)
        }
        shellExecutor.lockLandscapeRotation()
        awaitLandscape()
        ensureFullResize(packageName)
        job = scope.launch {
            while (isActive) {
                delay(intervalMs)
                if (runtimeState.value.holdPackage != packageName) break
                // Skip iterations outside the game; the hold resumes when the game returns.
                if (shellExecutor.findTopResumedPackage(ownPackageName) != packageName) continue
                if (!isLandscapeNow()) {
                    shellExecutor.lockLandscapeRotation()
                    continue
                }
                ensureFullResize(packageName)
            }
        }
    }

    /** One-shot centered iPad window; lands in a rotated landscape display when possible. */
    suspend fun applyIpad(packageName: String, preset: RatioPreset, scalePercent: Int) {
        runtimeState.update { it.copy(activeProfilePackage = packageName, stretchHoldActive = true) }
        shellExecutor.setResizableFlags(true)
        shellExecutor.lockLandscapeRotation()
        awaitLandscape()
        val bounds = resolveBounds(preset, scalePercent)

        var taskId = shellExecutor.findTaskId(packageName)
        if (taskId == null) {
            componentResolver(packageName)?.let { shellExecutor.launchFreeform(it) }
            taskId = awaitTaskId(packageName)
        }
        if (taskId != null) {
            shellExecutor.resizeTask(taskId, bounds.left, bounds.top, bounds.right, bounds.bottom)
            // Re-assert once after the transition settles (same trick as Full).
            delay(REASSERT_DELAY_MS)
            shellExecutor.findTaskId(packageName)?.let { freshId ->
                shellExecutor.resizeTask(freshId, bounds.left, bounds.top, bounds.right, bounds.bottom)
            }
        }
    }

    fun stop(clearRuntime: Boolean = true, restoreRotation: Boolean = true) {
        job?.cancel()
        job = null
        if (restoreRotation) {
            scope.launch { shellExecutor.restoreAutoRotation() }
        }
        if (clearRuntime) {
            runtimeState.update { it.copy(stretchHoldActive = false, holdPackage = null) }
        }
    }

    private suspend fun ensureFullResize(packageName: String) {
        var taskId = shellExecutor.findTaskId(packageName)
        if (taskId == null) {
            componentResolver(packageName)?.let { shellExecutor.launchFreeform(it) }
            taskId = awaitTaskId(packageName) ?: return
        }
        val bounds = resolveFullBounds()
        shellExecutor.resizeTask(taskId, bounds.left, bounds.top, bounds.right, bounds.bottom)
    }

    /** Landscape physical bounds when the display is landscape; if rotation stayed
     * portrait, fall back to a centered 16:10 landscape band instead of a tall
     * portrait-full window that vertically stretches the game content. */
    private fun resolveFullBounds(): FreeformBounds {
        val current = screenSizeProvider()
        if (current != null && current.first <= current.second) {
            return DisplayMetricsHelper.calculateFreeformBounds(
                current.first, current.second, RatioPreset.RATIO_16_10, 100,
            )
        }
        val physical = physicalProvider() ?: PhysicalDisplayMetrics(1080, 2400, 420)
        val targetW = maxOf(physical.width, physical.height)
        val targetH = minOf(physical.width, physical.height)
        return FreeformBounds(0, 0, targetW, targetH)
    }

    private fun resolveBounds(preset: RatioPreset, scalePercent: Int): FreeformBounds {
        val current = screenSizeProvider()
        val physical = physicalProvider() ?: PhysicalDisplayMetrics(1080, 2400, 420)
        return if (current == null || current.first > current.second) {
            DisplayMetricsHelper.calculateLandscapeFreeformBounds(physical, preset, scalePercent)
        } else {
            // Rotation lock did not take effect: fit the portrait display instead of
            // sending landscape bounds that the system clamps mid-screen.
            DisplayMetricsHelper.calculateFreeformBounds(current.first, current.second, preset, scalePercent)
        }
    }

    private fun isLandscapeNow(): Boolean {
        val current = screenSizeProvider() ?: return true
        return current.first > current.second
    }

    private suspend fun awaitLandscape() {
        if (screenSizeProvider() == null) return
        var waitedMs = 0L
        while (waitedMs < rotationWaitMs) {
            if (isLandscapeNow()) return
            delay(rotationPollMs)
            waitedMs += rotationPollMs
        }
    }

    private suspend fun awaitTaskId(packageName: String): Int? {
        repeat(3) {
            delay(250L)
            shellExecutor.findTaskId(packageName)?.let { return it }
        }
        return null
    }

    companion object {
        const val DEFAULT_INTERVAL_MS = 2_000L
        private const val REASSERT_DELAY_MS = 800L
    }
}
