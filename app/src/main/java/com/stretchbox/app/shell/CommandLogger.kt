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
            buffer.addLast(
                ShellLogEntry(timestampMs, command, exitCode, capOutput(stdout), capOutput(stderr))
            )
            _entries.value = buffer.toList()
        }
    }

    // dumpsys stdout can be tens of KB per entry; capping keeps the log (and any
    // clipboard copy of it) far below the Binder transaction limit that would
    // otherwise crash the app with TransactionTooLargeException.
    private fun capOutput(text: String): String =
        if (text.length <= MAX_OUTPUT_CHARS) {
            text
        } else {
            text.take(HEAD_CHARS) + TRUNCATED_MARKER + text.takeLast(TAIL_CHARS)
        }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
        }
    }

    companion object {
        const val MAX_ENTRIES = 50
        const val MAX_OUTPUT_CHARS = 4_000
        private const val HEAD_CHARS = 1_500
        private const val TAIL_CHARS = 1_500
        private const val TRUNCATED_MARKER = "\n...[truncated]...\n"
    }
}
