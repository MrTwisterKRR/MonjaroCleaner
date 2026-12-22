package com.monjaro.accelerator.shell

enum class ShellBackendType(val label: String) {
    AUTO("Авто"),
    LOCAL_ADB("Local ADB"),
    ROOT("Root (su)"),
    SHIZUKU("Shizuku"),
}

data class ShellResult(
    val exitCode: Int,
    val output: String,
    val backend: ShellBackendType,
    val durationMs: Long,
) {
    val isSuccess: Boolean get() = exitCode == 0
}

data class ConnectionState(
    val isConnected: Boolean = false,
    val isConnecting: Boolean = false,
    val activeBackend: ShellBackendType? = null,
    val identity: String? = null,
    val endpoint: String? = null,
    val error: String? = null,
    val shizukuAvailable: Boolean = false,
    val shizukuHasPermission: Boolean = false,
)

data class CommandLogEntry(
    val id: Long,
    val timestampMillis: Long,
    val command: String,
    val backend: ShellBackendType,
    val exitCode: Int,
    val durationMs: Long,
    val output: String,
)

interface ShellExecutor {
    val backendType: ShellBackendType
    suspend fun isAvailable(): Boolean
    suspend fun exec(command: String, timeoutMs: Long = 30_000L): ShellResult
    fun close()
}

internal const val EXIT_MARKER = "__MBOOST_EXIT__:"

internal fun extractMarkedExit(raw: String): Pair<Int, String> {
    val idx = raw.lastIndexOf(EXIT_MARKER)
    if (idx < 0) return -1 to raw.trim()
    val after = raw.substring(idx + EXIT_MARKER.length).trim()
    val digits = after.takeWhile { it.isDigit() || it == '-' }
    val code = digits.toIntOrNull() ?: -1
    val cleaned = raw.substring(0, idx).trimEnd('\r', '\n', ' ')
    return code to cleaned
}
