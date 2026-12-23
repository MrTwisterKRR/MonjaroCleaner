package com.monjaro.accelerator.shell

import com.monjaro.accelerator.IShellService
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

class ShizukuShellService : IShellService.Stub() {

    override fun exec(command: String): String {
        val wrapped = "$command; rc=\$?; echo \"\"; echo \"$EXIT_MARKER\$rc\""
        return try {
            val process = ProcessBuilder("sh", "-c", wrapped)
                .redirectErrorStream(true)
                .start()

            val buffer = ByteArrayOutputStream()
            val reader = Thread {
                try {
                    process.inputStream.copyTo(buffer)
                } catch (_: Exception) {
                }
            }.apply { start() }

            val finished = process.waitFor(30, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                reader.join(500)
                return "${buffer.toString(Charsets.UTF_8.name())}\n$EXIT_MARKER-1"
            }

            reader.join(2_000)
            buffer.toString(Charsets.UTF_8.name())
        } catch (e: Exception) {
            "Shizuku exec error: ${e.message}\n$EXIT_MARKER-1"
        }
    }

    override fun destroy() {
        exitProcess(0)
    }
}
