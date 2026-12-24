package com.monjaro.accelerator.shell

import android.content.Context
import com.monjaro.accelerator.core.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

class ShellManager(
    context: Context,
    private val settingsStore: SettingsStore,
) {
    private val adbCrypto = AdbCrypto.loadOrCreate(context.filesDir)
    val localAdb = LocalAdbClient(
        crypto = adbCrypto,
        host = settingsStore.adbHost,
        port = settingsStore.adbPort,
    )
    private val rootExecutor = RootShellExecutor()
    val shizukuExecutor = ShizukuShellExecutor(context.applicationContext)

    private val _connectionState = MutableStateFlow(ConnectionState())
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _logs = MutableStateFlow<List<CommandLogEntry>>(emptyList())
    val logs: StateFlow<List<CommandLogEntry>> = _logs.asStateFlow()

    private val logId = AtomicLong(1L)

    @Volatile
    private var activeExecutor: ShellExecutor? = null

    suspend fun connect(preferred: ShellBackendType = settingsStore.preferredBackend): ConnectionState {
        localAdb.updateEndpoint(settingsStore.adbHost, settingsStore.adbPort)
        val shizukuAlive = shizukuExecutor.isBinderAlive()
        val shizukuPerm = shizukuExecutor.hasPermission()

        _connectionState.update {
            it.copy(
                isConnecting = true,
                error = null,
                shizukuAvailable = shizukuAlive,
                shizukuHasPermission = shizukuPerm,
            )
        }

        val candidates = when (preferred) {
            ShellBackendType.AUTO -> listOf(localAdb, rootExecutor, shizukuExecutor)
            ShellBackendType.LOCAL_ADB -> listOf(localAdb)
            ShellBackendType.ROOT -> listOf(rootExecutor)
            ShellBackendType.SHIZUKU -> listOf(shizukuExecutor)
        }

        val errors = mutableListOf<String>()

        for (candidate in candidates) {
            try {
                if (candidate === shizukuExecutor) {
                    if (!shizukuAlive) {
                        errors += "Shizuku не запущен"
                        continue
                    }
                    if (!shizukuPerm) {
                        errors += "Shizuku требует разрешения"
                        continue
                    }
                }
                val idResult = candidate.exec("id", timeoutMs = 10_000L)
                recordLog("id", idResult)
                if (idResult.output.contains("uid=")) {
                    activeExecutor = candidate
                    val identity = idResult.output.lineSequence()
                        .firstOrNull { it.contains("uid=") }
                        ?.trim()
                        ?: idResult.output.trim()
                    val endpoint = if (candidate === localAdb) {
                        "${localAdb.host}:${localAdb.port}"
                    } else {
                        null
                    }
                    val connected = ConnectionState(
                        isConnected = true,
                        isConnecting = false,
                        activeBackend = candidate.backendType,
                        identity = identity,
                        endpoint = endpoint,
                        error = null,
                        shizukuAvailable = shizukuAlive,
                        shizukuHasPermission = shizukuPerm,
                    )
                    _connectionState.value = connected
                    return connected
                } else {
                    errors += "${candidate.backendType.label}: ${idResult.output.ifBlank { "нет ответа" }}"
                }
            } catch (e: Exception) {
                errors += "${candidate.backendType.label}: ${e.message ?: "ошибка"}"
            }
        }

        activeExecutor = null
        val failed = ConnectionState(
            isConnected = false,
            isConnecting = false,
            activeBackend = null,
            identity = null,
            endpoint = "${localAdb.host}:${localAdb.port}",
            error = errors.joinToString(" • ").ifBlank { "Нет доступного канала ADB/Root/Shizuku" },
            shizukuAvailable = shizukuAlive,
            shizukuHasPermission = shizukuPerm,
        )
        _connectionState.value = failed
        return failed
    }

    suspend fun exec(
        command: String,
        timeoutMs: Long = 30_000L,
        silentLog: Boolean = false,
        retryOnDisconnect: Boolean = false,
    ): ShellResult {
        var executor = activeExecutor
        if (executor == null) {
            val state = connect()
            if (!state.isConnected) {
                val res = ShellResult(
                    exitCode = -1,
                    output = state.error ?: "Нет подключения к системной оболочке",
                    backend = settingsStore.preferredBackend,
                    durationMs = 0L,
                )
                if (!silentLog) recordLog(command, res)
                return res
            }
            executor = activeExecutor
        }

        val current = executor!!
        val start = System.currentTimeMillis()
        val result = try {
            current.exec(command, timeoutMs)
        } catch (e: Exception) {
            if (retryOnDisconnect && e is java.io.IOException) {
                val reconnected = connect()
                if (reconnected.isConnected) {
                    val retryExecutor = activeExecutor
                    if (retryExecutor != null) {
                        try {
                            val retryRes = retryExecutor.exec(command, timeoutMs)
                            if (!silentLog) recordLog(command, retryRes)
                            return retryRes
                        } catch (retryError: Exception) {
                            val res = ShellResult(
                                exitCode = -1,
                                output = retryError.message ?: "Ошибка выполнения команды после переподключения",
                                backend = retryExecutor.backendType,
                                durationMs = System.currentTimeMillis() - start,
                            )
                            if (!silentLog) recordLog(command, res)
                            return res
                        }
                    }
                }
            }
            val res = ShellResult(
                exitCode = -1,
                output = e.message ?: "Ошибка выполнения команды",
                backend = current.backendType,
                durationMs = System.currentTimeMillis() - start,
            )
            if (!silentLog) recordLog(command, res)
            return res
        }

        if (!silentLog) recordLog(command, result)
        return result
    }

    fun refreshShizukuFlags() {
        _connectionState.update {
            it.copy(
                shizukuAvailable = shizukuExecutor.isBinderAlive(),
                shizukuHasPermission = shizukuExecutor.hasPermission(),
            )
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    fun close() {
        localAdb.close()
        rootExecutor.close()
        shizukuExecutor.close()
    }

    private fun recordLog(command: String, result: ShellResult) {
        val entry = CommandLogEntry(
            id = logId.getAndIncrement(),
            timestampMillis = System.currentTimeMillis(),
            command = command,
            backend = result.backend,
            exitCode = result.exitCode,
            durationMs = result.durationMs,
            output = result.output.take(1_500),
        )
        _logs.update { current ->
            (listOf(entry) + current).take(MAX_LOG_ENTRIES)
        }
    }

    companion object {
        private const val MAX_LOG_ENTRIES = 100
        private val PACKAGE_REGEX = Regex("^[a-zA-Z0-9._]+$")

        fun validatePackageName(packageName: String): String {
            require(PACKAGE_REGEX.matches(packageName)) {
                "Недопустимое имя пакета: $packageName"
            }
            return packageName
        }
    }
}
