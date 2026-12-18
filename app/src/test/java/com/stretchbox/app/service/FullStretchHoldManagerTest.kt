package com.stretchbox.app.service

import com.stretchbox.app.core.DisplayMetricsHelper
import com.stretchbox.app.core.PhysicalDisplayMetrics
import com.stretchbox.app.core.RatioPreset
import com.stretchbox.app.data.EngineRuntimeState
import com.stretchbox.app.shell.ShellExecutor
import com.stretchbox.app.shell.ShellResult
import com.stretchbox.app.shell.ShizukuStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FullStretchHoldManagerTest {

    private class FakeShellExecutor : ShellExecutor {
        val commands = mutableListOf<String>()

        override fun checkStatus(): ShizukuStatus = ShizukuStatus.AUTHORIZED

        override suspend fun exec(command: String): ShellResult {
            commands += command
            val stdout = if (command == "dumpsys activity activities") {
                """
                Task{1a2b #42 type=standard}
                  taskId=42 com.game.one/.MainActivity
                topResumedActivity=ActivityRecord{xyz} com.game.one/com.game.one.MainActivity
                """.trimIndent()
            } else {
                ""
            }
            return ShellResult(0, stdout, "")
        }
    }

    private fun manager(
        shell: FakeShellExecutor,
        runtime: MutableStateFlow<EngineRuntimeState>,
        scope: CoroutineScope,
        physical: PhysicalDisplayMetrics,
        screenSizeProvider: () -> Pair<Int, Int>? = { null },
        componentResolver: (String) -> String? = { null },
        rotationPollMs: Long = 200L,
        rotationWaitMs: Long = 2_000L,
    ) = FullStretchHoldManager(
        scope = scope,
        shellExecutor = shell,
        runtimeState = runtime,
        physicalProvider = { physical },
        ownPackageName = "com.stretchbox.app",
        componentResolver = componentResolver,
        screenSizeProvider = screenSizeProvider,
        intervalMs = 60L,
        rotationPollMs = rotationPollMs,
        rotationWaitMs = rotationWaitMs,
    )

    @Test
    fun `startFull keeps re-asserting resize while holding and stops on stop`() = runBlocking {
        val shell = FakeShellExecutor()
        val runtime = MutableStateFlow(EngineRuntimeState())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val hold = manager(shell, runtime, scope, PhysicalDisplayMetrics(1080, 2400, 440))

            hold.startFull("com.game.one")
            assertEquals("com.game.one", runtime.value.holdPackage)
            assertTrue(runtime.value.stretchHoldActive)
            assertTrue(shell.commands.contains("am task resize 42 0 0 2400 1080"))

            delay(220L)
            val resizeCountWhileHolding = shell.commands.count { it.startsWith("am task resize 42") }
            assertTrue("expected repeated re-asserts, was $resizeCountWhileHolding", resizeCountWhileHolding >= 3)

            hold.stop()
            assertEquals(null, runtime.value.holdPackage)
            delay(80L)
            val countAfterStop = shell.commands.count { it.startsWith("am task resize 42") }
            delay(180L)
            assertEquals(countAfterStop, shell.commands.count { it.startsWith("am task resize 42") })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `startFull locks landscape rotation before resizing and waits for landscape`() = runBlocking {
        val shell = FakeShellExecutor()
        val runtime = MutableStateFlow(EngineRuntimeState())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            var sizeCalls = 0
            val hold = manager(
                shell, runtime, scope, PhysicalDisplayMetrics(720, 1600, 280),
                screenSizeProvider = {
                    sizeCalls++
                    // Portrait for the first two polls, then the display rotates.
                    if (sizeCalls <= 2) 720 to 1600 else 1600 to 720
                },
                rotationPollMs = 30L,
                rotationWaitMs = 1_000L,
            )

            hold.startFull("com.game.one")

            val rotationIdx = shell.commands.indexOf("settings put system user_rotation 1")
            val resizeIdx = shell.commands.indexOf("am task resize 42 0 0 1600 720")
            assertTrue("rotation lock must be sent", rotationIdx >= 0)
            assertTrue("resize must happen after rotation lock", resizeIdx > rotationIdx)
            hold.stop()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `orientSize swaps dims when metrics disagree with display rotation`() {
        // HyperOS reports natural portrait metrics even after rotating to landscape.
        assertEquals(1600 to 720, DisplayMetricsHelper.orientSize(720, 1600, landscapeRotation = true))
        assertEquals(720 to 1600, DisplayMetricsHelper.orientSize(720, 1600, landscapeRotation = false))
        assertEquals(1600 to 720, DisplayMetricsHelper.orientSize(1600, 720, landscapeRotation = true))
        assertEquals(720 to 1600, DisplayMetricsHelper.orientSize(1600, 720, landscapeRotation = false))
    }

    @Test
    fun `startIpad enters freeform first then applies centered 4-3 bounds at full height`() = runBlocking {
        val shell = FakeShellExecutor()
        val runtime = MutableStateFlow(EngineRuntimeState())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val hold = manager(
                shell, runtime, scope, PhysicalDisplayMetrics(720, 1600, 280),
                componentResolver = { "com.game.one/com.game.one.MainActivity" },
            )

            hold.startIpad("com.game.one", RatioPreset.RATIO_4_3, 100)

            // 720x1600 panel -> landscape canvas 1600x720, 4:3 window 960x720 centered.
            val freeformIdx = shell.commands.indexOfFirst { it.startsWith("am start --windowingMode 5") }
            val resizeIdx = shell.commands.indexOf("am task resize 42 320 0 1280 720")
            assertTrue("freeform entry must be sent", freeformIdx >= 0)
            assertTrue("resize must follow freeform entry", resizeIdx > freeformIdx)
            hold.stop()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `startFull waits in portrait without resizing and hands rotation back to sensor`() = runBlocking {
        val shell = FakeShellExecutor()
        val runtime = MutableStateFlow(EngineRuntimeState())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val hold = manager(
                shell, runtime, scope, PhysicalDisplayMetrics(720, 1600, 280),
                screenSizeProvider = { 720 to 1600 },
                rotationPollMs = 30L,
                rotationWaitMs = 90L,
            )

            hold.startFull("com.game.one")

            // Rotation lock was tried, then sensor rotation restored for the user to
            // rotate the phone; crucially no resize and no wm-size swap while portrait.
            assertTrue(shell.commands.contains("settings put system user_rotation 1"))
            assertTrue(shell.commands.contains("settings put system accelerometer_rotation 1"))
            assertFalse(shell.commands.any { it.startsWith("wm size ") })
            assertFalse(shell.commands.any { it.startsWith("am task resize ") })
            hold.stop()
        } finally {
            scope.cancel()
        }
    }

}
