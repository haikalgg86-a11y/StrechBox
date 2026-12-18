package com.stretchbox.app.shell

enum class ShizukuStatus {
    NOT_INSTALLED,
    NOT_RUNNING,
    UNAUTHORIZED,
    AUTHORIZED
}

data class ShellResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String
) {
    val isSuccess: Boolean get() = exitCode == 0
}

interface ShellExecutor {
    fun checkStatus(): ShizukuStatus
    suspend fun exec(command: String): ShellResult

    suspend fun applySize(width: Int, height: Int): ShellResult =
        exec("wm size ${width}x${height}")

    suspend fun applyDensity(dpi: Int): ShellResult =
        exec("wm density $dpi")

    suspend fun resetSize(): ShellResult =
        exec("wm size reset")

    suspend fun resetDensity(): ShellResult =
        exec("wm density reset")

    // Execute both resets sequentially so a failure in one never skips the other.
    suspend fun resetAll(): ShellResult =
        execSequential("wm size reset", "wm density reset")

    suspend fun setResizableFlags(enabled: Boolean): ShellResult {
        val value = if (enabled) 1 else 0
        return execSequential(
            "settings put global force_resizable_activities $value",
            "settings put global enable_freeform_support $value",
            "settings put global enable_non_resizable_multi_window $value"
        )
    }

    /** Lock display rotation to landscape so freeform bounds are not clamped in portrait.
     * Two mechanisms: some ROMs (HyperOS) ignore `settings put user_rotation` from shell,
     * while `wm user-rotation` goes through WindowManagerService directly. */
    suspend fun lockLandscapeRotation(): ShellResult =
        execSequential(
            "settings put system accelerometer_rotation 0",
            "settings put system user_rotation 1",
            "wm user-rotation lock 1"
        )

    /** Re-enable sensor-following rotation (call when a stretch hold ends). */
    suspend fun restoreAutoRotation(): ShellResult =
        execSequential(
            "wm user-rotation free",
            "settings put system accelerometer_rotation 1"
        )

    suspend fun launchFreeform(component: String): ShellResult =
        exec("am start --windowingMode 5 -f 0x10000000 -n $component")

    suspend fun launchFullscreen(component: String): ShellResult =
        exec("am start --windowingMode 1 -f 0x10000000 -n $component")

    suspend fun resizeTask(taskId: Int, left: Int, top: Int, right: Int, bottom: Int): ShellResult =
        execSequential(
            "am task resizeable $taskId 3",
            "am task resize $taskId $left $top $right $bottom"
        )

    suspend fun findTaskId(packageName: String): Int? {
        val result = exec("dumpsys activity activities")
        if (!result.isSuccess) return null
        return parseTaskIdForPackage(result.stdout, packageName)
    }

    suspend fun findTopResumedPackage(excludePackage: String): String? {
        val result = exec("dumpsys activity activities")
        if (!result.isSuccess) return null
        return parseTopResumedPackage(result.stdout, excludePackage)
    }

    companion object {
        private val TASK_LINE_REGEX = Regex("""Task\{[^}]*#(\d+)\b[^}]*\}""")
        private val TASK_ID_REGEX = Regex("""\btaskId[=:](\d+)\b""")
        private val RESUMED_PKG_REGEX = Regex("""(?:topResumedActivity|mResumedActivity|ResumedActivity)[^\n]*\s([a-zA-Z0-9_.]+)/[a-zA-Z0-9_.$]+""")

        fun parseTaskIdForPackage(dumpsysOutput: String?, packageName: String): Int? {
            if (dumpsysOutput.isNullOrBlank() || packageName.isBlank()) return null
            var currentTaskId: Int? = null
            for (line in dumpsysOutput.lineSequence()) {
                TASK_LINE_REGEX.find(line)?.let { match ->
                    currentTaskId = match.groupValues[1].toIntOrNull()
                }
                TASK_ID_REGEX.find(line)?.let { match ->
                    if (line.contains(packageName)) {
                        return match.groupValues[1].toIntOrNull()
                    }
                }
                if (line.contains(packageName) && currentTaskId != null) {
                    return currentTaskId
                }
            }
            return null
        }

        fun parseTopResumedPackage(dumpsysOutput: String?, excludePackage: String): String? {
            if (dumpsysOutput.isNullOrBlank()) return null
            for (match in RESUMED_PKG_REGEX.findAll(dumpsysOutput)) {
                val pkg = match.groupValues[1]
                if (pkg.isNotBlank() && pkg != excludePackage && !pkg.startsWith("com.android.systemui")) {
                    return pkg
                }
            }
            return null
        }
    }
}

private suspend fun ShellExecutor.execSequential(vararg commands: String): ShellResult {
    val results = commands.map { exec(it) }
    val firstFailure = results.firstOrNull { !it.isSuccess }
    return ShellResult(
        exitCode = firstFailure?.exitCode ?: 0,
        stdout = results.mapNotNull { it.stdout.ifEmpty { null } }.joinToString("\n"),
        stderr = results.mapNotNull { it.stderr.ifEmpty { null } }.joinToString("\n")
    )
}

/** Offline executor that logs every command without touching the system shell. */
class DryRunShellExecutor(private val logger: CommandLogger) : ShellExecutor {
    override fun checkStatus(): ShizukuStatus = ShizukuStatus.AUTHORIZED

    override suspend fun exec(command: String): ShellResult {
        val result = ShellResult(exitCode = 0, stdout = "[dry-run] $command", stderr = "")
        logger.log(command, result.exitCode, result.stdout, result.stderr)
        return result
    }
}
