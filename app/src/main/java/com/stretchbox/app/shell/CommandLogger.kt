package com.stretchbox.app.shell

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ShellLogEntry(
    val timestampMs: Long,
    val command: String,
    val exitCode: Int,
    val stdout: String,
    val stderr: String
)

/** Thread-safe ring buffer holding the most recent [MAX_ENTRIES] shell executions. */
class CommandLogger {

    private val lock = Any()
    private val buffer = ArrayDeque<ShellLogEntry>(MAX_ENTRIES)
    private val _entries = MutableStateFlow<List<ShellLogEntry>>(emptyList())
    val entries: StateFlow<List<ShellLogEntry>> = _entries.asStateFlow()

    fun log(
        command: String,
        exitCode: Int,
        stdout: String,
        stderr: String,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        synchronized(lock) {
            if (buffer.size >= MAX_ENTRIES) {
                buffer.removeFirst()
            }
            buffer.addLast(ShellLogEntry(timestampMs, command, exitCode, stdout, stderr))
            _entries.value = buffer.toList()
        }
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
        }
    }

    companion object {
        const val MAX_ENTRIES = 50
    }
}
