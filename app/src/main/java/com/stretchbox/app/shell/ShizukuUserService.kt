package com.stretchbox.app.shell

import com.stretchbox.app.IUserService
import kotlin.system.exitProcess

/** Privileged Shizuku user service process executing shell commands via sh. */
class ShizukuUserService : IUserService.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    override fun exec(command: String?): Array<String> {
        if (command.isNullOrBlank()) {
            return arrayOf("1", "", "Empty command")
        }
        return try {
            val process = ProcessBuilder("sh", "-c", command).start()
            var stderrText = ""
            // Drain stderr concurrently to prevent pipe buffer deadlocks on verbose commands.
            val stderrThread = Thread {
                stderrText = process.errorStream.bufferedReader().use { it.readText() }
            }.apply { start() }
            val stdoutText = process.inputStream.bufferedReader().use { it.readText() }
            stderrThread.join()
            val exitCode = process.waitFor()
            arrayOf(
                exitCode.toString(),
                stdoutText.trimEnd('\r', '\n'),
                stderrText.trimEnd('\r', '\n')
            )
        } catch (t: Throwable) {
            arrayOf("-1", "", t.message ?: t.javaClass.simpleName)
        }
    }
}
