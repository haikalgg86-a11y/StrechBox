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
            "settings put global enable_freeform_support $value"
        )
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
