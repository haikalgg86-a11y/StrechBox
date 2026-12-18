package com.stretchbox.app.service

import com.stretchbox.app.core.DisplayMetricsHelper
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
 */
class FullStretchHoldManager(
    private val scope: CoroutineScope,
    private val shellExecutor: ShellExecutor,
    private val runtimeState: MutableStateFlow<EngineRuntimeState>,
    private val physicalProvider: () -> PhysicalDisplayMetrics?,
    private val ownPackageName: String,
    private val componentResolver: (String) -> String?,
    private val intervalMs: Long = DEFAULT_INTERVAL_MS,
) {
    @Volatile
    private var job: Job? = null

    val isHolding: Boolean get() = runtimeState.value.holdPackage != null

    suspend fun startFull(packageName: String) {
        stop(clearRuntime = false)
        shellExecutor.setResizableFlags(true)
        runtimeState.update {
            it.copy(activeProfilePackage = packageName, stretchHoldActive = true, holdPackage = packageName)
        }
        ensureFullResize(packageName)
        job = scope.launch {
            while (isActive) {
                delay(intervalMs)
                if (runtimeState.value.holdPackage != packageName) break
                // Skip iterations outside the game; the hold resumes when the game returns.
                if (shellExecutor.findTopResumedPackage(ownPackageName) != packageName) continue
                ensureFullResize(packageName)
            }
        }
    }

    /** One-shot centered iPad window from the physical landscape size (orientation-safe). */
    suspend fun applyIpad(packageName: String, preset: RatioPreset, scalePercent: Int) {
        val physical = physicalProvider() ?: PhysicalDisplayMetrics(1080, 2400, 420)
        val bounds = DisplayMetricsHelper.calculateLandscapeFreeformBounds(physical, preset, scalePercent)
        runtimeState.update { it.copy(activeProfilePackage = packageName, stretchHoldActive = true) }
        shellExecutor.setResizableFlags(true)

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

    fun stop(clearRuntime: Boolean = true) {
        job?.cancel()
        job = null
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
        val physical = physicalProvider() ?: PhysicalDisplayMetrics(1080, 2400, 420)
        val targetW = maxOf(physical.width, physical.height)
        val targetH = minOf(physical.width, physical.height)
        shellExecutor.resizeTask(taskId, 0, 0, targetW, targetH)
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
