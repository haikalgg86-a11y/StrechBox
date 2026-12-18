package com.stretchbox.app.shell

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

class ShellTest {

    @Test
    fun commandLogger_evictsOldestBeyond50Entries() {
        val logger = CommandLogger()
        assertTrue(logger.entries.value.isEmpty())

        for (i in 0 until 65) {
            logger.log("cmd-$i", i, "out-$i", "")
        }

        val entries = logger.entries.value
        assertEquals(CommandLogger.MAX_ENTRIES, entries.size)
        assertEquals("cmd-15", entries.first().command)
        assertEquals("cmd-64", entries.last().command)
    }

    @Test
    fun commandLogger_capsHugeOutputKeepingHeadAndTail() {
        val logger = CommandLogger()
        val huge = "H".repeat(3_000) + "MIDDLE" + "T".repeat(3_000)
        logger.log("dumpsys activity activities", 0, huge, huge)

        val entry = logger.entries.value.single()
        assertTrue(entry.stdout.length <= CommandLogger.MAX_OUTPUT_CHARS + 32)
        assertTrue(entry.stdout.startsWith("HHH"))
        assertTrue(entry.stdout.contains("truncated"))
        assertTrue(entry.stdout.endsWith("TTT"))
        assertTrue(entry.stderr.length <= CommandLogger.MAX_OUTPUT_CHARS + 32)
    }

    @Test
    fun commandLogger_clearRemovesAllEntries() {
        val logger = CommandLogger()
        logger.log("wm size", 0, "Physical size: 1080x2400", "")
        assertEquals(1, logger.entries.value.size)

        logger.clear()
        assertTrue(logger.entries.value.isEmpty())
    }

    @Test
    fun commandLogger_isThreadSafeUnderConcurrentWrites() {
        val logger = CommandLogger()
        val threads = 8
        val perThread = 25
        val latch = CountDownLatch(threads)

        repeat(threads) { t ->
            thread {
                try {
                    repeat(perThread) { i ->
                        logger.log("t$t-$i", 0, "", "")
                    }
                } finally {
                    latch.countDown()
                }
            }
        }
        latch.await()

        assertEquals(CommandLogger.MAX_ENTRIES, logger.entries.value.size)
    }

    @Test
    fun dryRunShellExecutor_logsAllShellCommandsAndReturnsSuccess() = runBlocking {
        val logger = CommandLogger()
        val executor = DryRunShellExecutor(logger)

        assertEquals(ShizukuStatus.AUTHORIZED, executor.checkStatus())

        assertTrue(executor.applySize(1080, 1440).isSuccess)
        assertTrue(executor.applyDensity(320).isSuccess)
        assertTrue(executor.resetSize().isSuccess)
        assertTrue(executor.resetDensity().isSuccess)
        assertTrue(executor.resetAll().isSuccess)
        assertTrue(executor.setResizableFlags(true).isSuccess)
        assertTrue(executor.setResizableFlags(false).isSuccess)

        val loggedCommands = logger.entries.value.map { it.command }
        assertEquals(
            listOf(
                "wm size 1080x1440",
                "wm density 320",
                "wm size reset",
                "wm density reset",
                "wm size reset",
                "wm density reset",
                "settings put global force_resizable_activities 1",
                "settings put global enable_freeform_support 1",
                "settings put global enable_non_resizable_multi_window 1",
                "settings put global force_resizable_activities 0",
                "settings put global enable_freeform_support 0",
                "settings put global enable_non_resizable_multi_window 0"
            ),
            loggedCommands
        )
    }

    @Test
    fun parseTaskIdForPackage_extractsMatchingTaskIdFromDumpsys() {
        val sample = """
            Display #0 (activities from top to bottom):
              * Task{abc123 #42 type=standard A=10234:com.android.launcher}
                * Hist #0: ActivityRecord{111 u0 com.android.launcher/.Launcher t42}
              * Task{def456 #108 type=freeform A=10399:com.tencent.ig}
                * Hist #0: ActivityRecord{222 u0 com.tencent.ig/com.epicgames.ue4.SplashActivity t108}
        """.trimIndent()

        assertEquals(108, ShellExecutor.parseTaskIdForPackage(sample, "com.tencent.ig"))
        assertEquals(42, ShellExecutor.parseTaskIdForPackage(sample, "com.android.launcher"))
        assertEquals(null, ShellExecutor.parseTaskIdForPackage(sample, "com.missing.app"))
    }

    @Test
    fun parseTopResumedPackage_skipsSelfAndSystemUi() {
        val sample = """
            topResumedActivity=ActivityRecord{11 u0 com.stretchbox.app/.MainActivity t10}
            mResumedActivity: ActivityRecord{22 u0 com.android.systemui/.StatusBar t11}
            ResumedActivity: ActivityRecord{33 u0 com.tencent.ig/com.epicgames.ue4.SplashActivity t108}
        """.trimIndent()

        assertEquals(
            "com.tencent.ig",
            ShellExecutor.parseTopResumedPackage(sample, "com.stretchbox.app"),
        )
    }
}
