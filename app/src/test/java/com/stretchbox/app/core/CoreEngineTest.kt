package com.stretchbox.app.core

import com.stretchbox.app.shell.ShellExecutor
import com.stretchbox.app.shell.ShellResult
import com.stretchbox.app.shell.ShizukuStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreEngineTest {

    private class InMemoryBaselineStore(
        initial: BaselineRecord? = null,
        private val onWrite: ((String) -> Unit)? = null,
    ) : BaselineStore {
        var record: BaselineRecord? = initial
            private set

        override fun load(): BaselineRecord? = record

        override fun savePhysicalBaseline(width: Int, height: Int, densityDpi: Int) {
            onWrite?.invoke("savePhysical:$width,$height,$densityDpi")
            val prev = record
            record = BaselineRecord(
                physicalWidth = width,
                physicalHeight = height,
                physicalDensity = densityDpi,
                isNonNativeActive = prev?.isNonNativeActive ?: false,
                lastAppliedW = prev?.lastAppliedW ?: 0,
                lastAppliedH = prev?.lastAppliedH ?: 0,
                lastAppliedDpi = prev?.lastAppliedDpi ?: 0,
            )
        }

        override fun markNonNativeActive(width: Int, height: Int, densityDpi: Int) {
            onWrite?.invoke("markActive:$width,$height,$densityDpi")
            val prev = record ?: BaselineRecord(0, 0, 0)
            record = prev.copy(
                isNonNativeActive = true,
                lastAppliedW = width,
                lastAppliedH = height,
                lastAppliedDpi = densityDpi,
            )
        }

        override fun clearNonNativeActive() {
            onWrite?.invoke("clearActive")
            record = record?.copy(
                isNonNativeActive = false,
                lastAppliedW = 0,
                lastAppliedH = 0,
                lastAppliedDpi = 0,
            )
        }
    }

    private class FakeShellExecutor(
        private val onExec: ((String) -> ShellResult)? = null,
    ) : ShellExecutor {
        val commands = mutableListOf<String>()

        override fun checkStatus(): ShizukuStatus = ShizukuStatus.AUTHORIZED

        override suspend fun exec(command: String): ShellResult {
            commands += command
            return onExec?.invoke(command) ?: when (command) {
                "wm size" -> ShellResult(0, "Physical size: 1080x2400\n", "")
                "wm density" -> ShellResult(0, "Physical density: 440\n", "")
                else -> ShellResult(0, "", "")
            }
        }
    }

    @Test
    fun `parseWmSize and parseWmDensity handle normal, overridden, and invalid output`() {
        assertEquals(1080 to 2400, DisplayMetricsHelper.parseWmSize("Physical size: 1080x2400\n"))
        assertEquals(
            1080 to 2400,
            DisplayMetricsHelper.parseWmSize("Physical size: 1080x2400\r\nOverride size: 1080x1440\r\n"),
        )
        assertNull(DisplayMetricsHelper.parseWmSize(null))
        assertNull(DisplayMetricsHelper.parseWmSize("Override size: 1080x1440"))
        assertNull(DisplayMetricsHelper.parseWmSize("Physical size: 0x2400"))

        assertEquals(440, DisplayMetricsHelper.parseWmDensity("Physical density: 440\n"))
        assertEquals(
            440,
            DisplayMetricsHelper.parseWmDensity("Physical density: 440\nOverride density: 320\n"),
        )
        assertNull(DisplayMetricsHelper.parseWmDensity(null))
        assertNull(DisplayMetricsHelper.parseWmDensity("Override density: 320"))
        assertNull(DisplayMetricsHelper.parseWmDensity("Physical density: abc"))
    }

    @Test
    fun `calculateTargetResolution aligns to GPU multiples of 8 and scales DPI proportionally`() {
        val phone = PhysicalDisplayMetrics(1080, 2400, 440)

        val fourThree = DisplayMetricsHelper.calculateTargetResolution(phone, RatioPreset.RATIO_4_3, 100)
        assertEquals(TargetResolution(1080, 1440, 440), fourThree)

        // 1080 * 5/4 = 1350 -> aligned to multiple of 8 = 1352.
        val fiveFour = DisplayMetricsHelper.calculateTargetResolution(phone, RatioPreset.RATIO_5_4, 100)
        assertEquals(TargetResolution(1080, 1352, 440), fiveFour)
        assertEquals(0, fiveFour.width % 8)
        assertEquals(0, fiveFour.height % 8)

        val scaled75 = DisplayMetricsHelper.calculateTargetResolution(phone, RatioPreset.RATIO_4_3, 75)
        assertEquals(0, scaled75.width % 8)
        assertEquals(0, scaled75.height % 8)
        assertEquals(808, scaled75.width)
        assertEquals(1080, scaled75.height)
        assertEquals(329, scaled75.densityDpi)

        val custom = DisplayMetricsHelper.calculateTargetResolution(
            phone,
            RatioPreset.CUSTOM,
            scalePercent = 100,
            customWidth = 900,
            customHeight = 1200,
        )
        assertEquals(904, custom.width)
        assertEquals(1200, custom.height)
        assertEquals(368, custom.densityDpi)

        val panel720 = PhysicalDisplayMetrics(720, 1600, 320)
        val freeform43 = DisplayMetricsHelper.calculateLandscapeFreeformBounds(panel720, RatioPreset.RATIO_4_3, 100)
        assertEquals(960, freeform43.width)
        assertEquals(720, freeform43.height)
        assertEquals(320, freeform43.left)
        assertEquals(0, freeform43.top)

        // Portrait screen must keep window inside 720x1600 so it never clips off the right edge.
        // 720 / (4/3) = 540 -> aligned to multiple of 8 = 544.
        val portrait43 = DisplayMetricsHelper.calculateFreeformBounds(720, 1600, RatioPreset.RATIO_4_3, 100)
        assertEquals(0, portrait43.left)
        assertEquals(720, portrait43.right)
        assertEquals(544, portrait43.height)
        assertTrue(portrait43.top >= 0 && portrait43.bottom <= 1600)
    }

    @Test
    fun `ResolutionValidator enforces 480px min, 1_5x max, 160-640 DPI clamp, and 8px alignment`() {
        val physical = PhysicalDisplayMetrics(1080, 2400, 440)

        val valid = ResolutionValidator.validate(1080, 1440, 440, physical)
        assertTrue(valid.isValid)
        assertFalse(valid.wasClamped)
        assertEquals(1080, valid.width)
        assertEquals(1440, valid.height)
        assertEquals(440, valid.densityDpi)

        val tooSmall = ResolutionValidator.validate(479, 1080, 320, physical)
        assertFalse(tooSmall.isValid)
        assertTrue(tooSmall.reason!!.contains("480"))

        val tooLarge = ResolutionValidator.validate(1621, 2400, 440, physical)
        assertFalse(tooLarge.isValid)
        assertTrue(tooLarge.reason!!.contains("1.5"))

        val dpiClampedLow = ResolutionValidator.validate(1082, 1440, 90, physical)
        assertTrue(dpiClampedLow.isValid)
        assertTrue(dpiClampedLow.wasClamped)
        assertEquals(1080, dpiClampedLow.width)
        assertEquals(160, dpiClampedLow.densityDpi)

        val dpiClampedHigh = ResolutionValidator.validate(1080, 1440, 900, physical)
        assertTrue(dpiClampedHigh.isValid)
        assertTrue(dpiClampedHigh.wasClamped)
        assertEquals(640, dpiClampedHigh.densityDpi)

        // 1620 <= 1.5 * 1080, aligned down so it does not exceed 1.5x physical bound.
        val edgeMax = ResolutionValidator.validate(1620, 3600, 440, physical)
        assertTrue(edgeMax.isValid)
        assertTrue(edgeMax.width <= 1620)
        assertEquals(0, edgeMax.width % 8)
    }

    @Test
    fun `WatchdogManager saves physical baseline before executing applySize or applyDensity`() = runBlocking {
        val events = mutableListOf<String>()
        val store = InMemoryBaselineStore(onWrite = { events += it })
        val shell = FakeShellExecutor { cmd ->
            events += "exec:$cmd"
            when (cmd) {
                "wm size" -> ShellResult(0, "Physical size: 1080x2400", "")
                "wm density" -> ShellResult(0, "Physical density: 440", "")
                else -> ShellResult(0, "", "")
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val watchdog = WatchdogManager(shell, store, scope)
            val result = watchdog.applyWithWatchdog(1080, 1440, 440, timeoutMs = 5_000L)
            assertTrue(result is WatchdogState.PendingConfirmation)

            val saveIdx = events.indexOf("savePhysical:1080,2400,440")
            val applyIdx = events.indexOf("exec:wm size 1080x1440")
            assertTrue("Baseline must be saved before applySize", saveIdx in 0 until applyIdx)
            assertEquals(1080, store.record?.physicalWidth)
            assertEquals(2400, store.record?.physicalHeight)
            assertEquals(440, store.record?.physicalDensity)
            assertTrue(store.record?.isNonNativeActive == true)

            watchdog.cancelAndRevert()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `WatchdogManager auto-reverts when timeout expires without confirmation`() = runBlocking {
        val store = InMemoryBaselineStore(BaselineRecord(1080, 2400, 440))
        val shell = FakeShellExecutor()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val watchdog = WatchdogManager(shell, store, scope)
            assertEquals(15_000L, WatchdogManager.DEFAULT_TIMEOUT_MS)

            val state = watchdog.applyWithWatchdog(1080, 1440, 400, timeoutMs = 150L)
            assertTrue(state is WatchdogState.PendingConfirmation)

            delay(350L)
            assertEquals(WatchdogState.Idle, watchdog.state.value)
            assertTrue(shell.commands.contains("wm size reset"))
            assertTrue(shell.commands.contains("wm density reset"))
            assertFalse(store.record?.isNonNativeActive ?: true)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `WatchdogManager confirm keeps active state and cancelAndRevert resets immediately`() = runBlocking {
        val store = InMemoryBaselineStore(BaselineRecord(1080, 2400, 440))
        val shell = FakeShellExecutor()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val watchdog = WatchdogManager(shell, store, scope)

            watchdog.applyWithWatchdog(1080, 1440, 400, timeoutMs = 150L)
            watchdog.confirm()
            delay(300L)

            assertEquals(
                WatchdogState.ConfirmedActive(TargetResolution(1080, 1440, 400)),
                watchdog.state.value,
            )
            assertFalse(shell.commands.contains("wm size reset"))
            assertTrue(store.record?.isNonNativeActive == true)

            watchdog.cancelAndRevert()
            assertEquals(WatchdogState.Idle, watchdog.state.value)
            assertTrue(shell.commands.contains("wm size reset"))
            assertTrue(shell.commands.contains("wm density reset"))
            assertFalse(store.record?.isNonNativeActive ?: true)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `WatchdogManager recoverIfDirty resets dirty session and rolls back partial applyDensity failure`() = runBlocking {
        val dirtyStore = InMemoryBaselineStore(
            BaselineRecord(1080, 2400, 440, isNonNativeActive = true, 1080, 1440, 440),
        )
        val shell = FakeShellExecutor()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val watchdog = WatchdogManager(shell, dirtyStore, scope)
            assertTrue(watchdog.recoverIfDirty())
            assertEquals(WatchdogState.Idle, watchdog.state.value)
            assertTrue(shell.commands.contains("wm size reset"))
            assertFalse(dirtyStore.record?.isNonNativeActive ?: true)
            assertFalse(watchdog.recoverIfDirty())

            val failingShell = FakeShellExecutor { cmd ->
                if (cmd.startsWith("wm density ") && cmd != "wm density reset") {
                    ShellResult(1, "", "denied")
                } else {
                    ShellResult(0, "", "")
                }
            }
            val rollbackWatchdog = WatchdogManager(failingShell, dirtyStore, scope)
            val err = rollbackWatchdog.applyWithWatchdog(1080, 1440, 400, timeoutMs = 500L)
            assertTrue(err is WatchdogState.Error)
            assertTrue(failingShell.commands.contains("wm size reset"))
            assertFalse(dirtyStore.record?.isNonNativeActive ?: true)
        } finally {
            scope.cancel()
        }
    }
}
