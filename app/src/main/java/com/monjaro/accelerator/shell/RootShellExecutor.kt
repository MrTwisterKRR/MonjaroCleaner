package com.monjaro.accelerator.shell

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

class RootShellExecutor : ShellExecutor {
    override val backendType: ShellBackendType = ShellBackendType.ROOT

    override suspend fun isAvailable(): Boolean = withContext(Dispatchers.IO) {
        try {
            val result = exec("id", timeoutMs = 5_000L)
            result.exitCode == 0 && result.output.contains("uid=0")
        } catch (_: Exception) {
            false
        }
    }

    override suspend fun exec(command: String, timeoutMs: Long): ShellResult =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            val process = try {
                ProcessBuilder("su", "-c", command)
                    .redirectErrorStream(true)
                    .start()
            } catch (e: Exception) {
                return@withContext ShellResult(
                    exitCode = -1,
                    output = "Root недоступен: ${e.message}",
                    backend = backendType,
                    durationMs = System.currentTimeMillis() - start,
                )
            }

            val outputStream = ByteArrayOutputStream()
            val readerThread = Thread {
                try {
                    process.inputStream.copyTo(outputStream)
                } catch (_: Exception) {
                }
            }.apply { start() }

            val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                process.destroyForcibly()
                readerThread.join(500)
                return@withContext ShellResult(
                    exitCode = -1,
                    output = "Таймаут команды su (${timeoutMs}мс)",
                    backend = backendType,
                    durationMs = System.currentTimeMillis() - start,
                )
            }

            readerThread.join(2_000)
            ShellResult(
                exitCode = process.exitValue(),
                output = outputStream.toString(Charsets.UTF_8.name()).trim(),
                backend = backendType,
                durationMs = System.currentTimeMillis() - start,
            )
        }

    override fun close() = Unit
}
