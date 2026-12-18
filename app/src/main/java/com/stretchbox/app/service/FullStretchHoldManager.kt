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
 * portrait width if the display is still portrait. Entry therefore tries to lock the
 * rotation first; ROMs that ignore rotation locks from shell (HyperOS accepts the
 * commands with exit=0 but never rotates) get sensor rotation handed back, and the
 * loop simply waits until the display is landscape (the user holding the phone in
 * normal landscape gaming posture) before resizing. Never `wm size`-swap here: on an
 * unrotated portrait panel that renders the whole system tiny and letterboxed.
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

    /** Fullscreen landscape hold (native panel aspect, e.g. 1600x720). */
    suspend fun startFull(packageName: String) =
        startHold(packageName, HoldKind.FULL, RatioPreset.NATIVE, 100, freeformFirst = false)

    /**
     * iPad View hold: a centered window at the profile ratio (default 4:3) spanning the
     * full landscape height, which is what makes PUBGM render with iPad-like FOV.
     * The task is put into freeform first, otherwise a fullscreen task ignores the
     * centered bounds and snaps back to native.
     */
    suspend fun startIpad(packageName: String, preset: RatioPreset, scalePercent: Int) =
        startHold(packageName, HoldKind.IPAD, preset, scalePercent, freeformFirst = true)

    private suspend fun startHold(
        packageName: String,
        kind: HoldKind,
        preset: RatioPreset,
        scalePercent: Int,
        freeformFirst: Boolean,
    ) {
        stop(clearRuntime = false, restoreRotation = false)
        shellExecutor.setResizableFlags(true)
        runtimeState.update {
            it.copy(activeProfilePackage = packageName, stretchHoldActive = true, holdPackage = packageName)
        }
        forceLandscape()
        if (isLandscapeNow()) {
            if (freeformFirst) enterFreeform(packageName)
            ensureResize(packageName, kind, preset, scalePercent)
        }
        job = scope.launch {
            while (isActive) {
                delay(intervalMs)
                if (runtimeState.value.holdPackage != packageName) break
                // Skip iterations outside the game; the hold resumes when the game returns.
                if (shellExecutor.findTopResumedPackage(ownPackageName) != packageName) continue
                // Portrait: do nothing (no band, no tiny letterboxed resize). Sensor
                // rotation is enabled, so once the phone is held landscape this fires.
                if (!isLandscapeNow()) continue
                ensureResize(packageName, kind, preset, scalePercent)
            }
        }
    }

    private suspend fun enterFreeform(packageName: String) {
        componentResolver(packageName)?.let { shellExecutor.launchFreeform(it) }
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

    private suspend fun ensureResize(
        packageName: String,
        kind: HoldKind,
        preset: RatioPreset,
        scalePercent: Int,
    ) {
        var taskId = shellExecutor.findTaskId(packageName)
        if (taskId == null) {
            componentResolver(packageName)?.let { shellExecutor.launchFreeform(it) }
            taskId = awaitTaskId(packageName) ?: return
        }
        val bounds = resolveBounds(kind, preset, scalePercent)
        shellExecutor.resizeTask(taskId, bounds.left, bounds.top, bounds.right, bounds.bottom)
    }

    private fun resolveBounds(kind: HoldKind, preset: RatioPreset, scalePercent: Int): FreeformBounds {
        if (kind == HoldKind.IPAD) {
            val physical = physicalProvider() ?: PhysicalDisplayMetrics(1080, 2400, 420)
            return DisplayMetricsHelper.calculateLandscapeFreeformBounds(physical, preset, scalePercent)
        }
        return resolveFullBounds()
    }

    private enum class HoldKind { FULL, IPAD }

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

    /**
     * Try to lock rotation to landscape and wait for it. If the display stays portrait
     * (HyperOS silently ignores rotation locks from shell), hand rotation back to the
     * sensor: the hold loop then waits for the user to hold the phone landscape, which
     * is exactly the posture that produced the working suksek result. Do NOT fall back
     * to a `wm size` swap: unrotated, that renders the whole UI tiny and letterboxed.
     */
    private suspend fun forceLandscape() {
        shellExecutor.lockLandscapeRotation()
        awaitLandscape()
        if (isLandscapeNow()) return
        shellExecutor.restoreAutoRotation()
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
    }
}
