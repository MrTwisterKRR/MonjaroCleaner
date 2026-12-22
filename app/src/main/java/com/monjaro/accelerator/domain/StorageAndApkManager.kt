package com.monjaro.accelerator.domain

import android.content.Context
import android.os.Environment
import com.monjaro.accelerator.core.AppRepository
import com.monjaro.accelerator.core.FolderItem
import com.monjaro.accelerator.core.StorageHealthInfo
import com.monjaro.accelerator.core.SystemParsers
import com.monjaro.accelerator.shell.ShellManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class SpeedTestResult(
    val writeMbPerSec: Double,
    val readMbPerSec: Double?,
    val timestampMillis: Long = System.currentTimeMillis(),
)

data class SavedApkItem(
    val file: File,
    val name: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
)

class StorageAndApkManager(
    private val context: Context,
    private val repository: AppRepository,
    private val shellManager: ShellManager,
) {
    val apkBackupDir: File
        get() = File(Environment.getExternalStorageDirectory(), "MonjaroCleaner/apk")

    suspend fun readStorageHealth(): StorageHealthInfo = withContext(Dispatchers.IO) {
        if (!shellManager.connectionState.value.isConnected) {
            return@withContext StorageHealthInfo()
        }
        val probe = shellManager.exec(HEALTH_PROBE_CMD, timeoutMs = 10_000L, silentLog = true).output
        val parsed = SystemParsers.parseEmmcHealth(probe)
        val diskStats = shellManager.exec("dumpsys diskstats | head -n 16", timeoutMs = 10_000L, silentLog = true).output
        val topWriters = shellManager.exec("dumpsys storaged 2>/dev/null | head -n 24", timeoutMs = 10_000L, silentLog = true).output

        parsed.copy(
            diskStatsSummary = diskStats.trim().take(800),
            topWritersSummary = topWriters.trim().take(800),
        )
    }

    suspend fun runFstrim(): Result<List<String>> = withContext(Dispatchers.IO) {
        if (!shellManager.connectionState.value.isConnected) {
            return@withContext Result.failure(IllegalStateException("Подключите ADB / Root / Shizuku"))
        }
        val res = shellManager.exec("sm fstrim", timeoutMs = 60_000L)
        val vold = shellManager.exec("logcat -d -t 80 -s vold 2>/dev/null", timeoutMs = 10_000L, silentLog = true).output
        val lines = SystemParsers.parseVoldTrim(vold)
        if (res.isSuccess || lines.isNotEmpty()) {
            Result.success(lines.ifEmpty { listOf("Команда sm fstrim выполнена") })
        } else {
            Result.failure(IllegalStateException(res.output.ifBlank { "Код ${res.exitCode}" }))
        }
    }

    suspend fun runSpeedTest(readCandidates: List<File>): Result<SpeedTestResult> = withContext(Dispatchers.IO) {
        val tempFile = File(context.cacheDir, "mcleaner_speed_test.bin")
        runCatching {
            val chunk = ByteArray(1 shl 20) { (it * 31).toByte() }
            val t0 = System.nanoTime()
            FileOutputStream(tempFile).use { out ->
                repeat(SPEED_TEST_MB) { out.write(chunk) }
                out.fd.sync()
            }
            val writeSec = (System.nanoTime() - t0) / 1e9
            val writeMbps = round1(SPEED_TEST_MB / writeSec.coerceAtLeast(0.001))
            tempFile.delete()

            val apk = readCandidates.filter { it.exists() && it.canRead() }.maxByOrNull { it.length() }
            val readMbps = apk?.let { file ->
                val t1 = System.nanoTime()
                var total = 0L
                FileInputStream(file).use { input ->
                    while (true) {
                        val n = input.read(chunk)
                        if (n < 0) break
                        total += n
                    }
                }
                val readSec = (System.nanoTime() - t1) / 1e9
                round1((total / (1024.0 * 1024.0)) / readSec.coerceAtLeast(0.001))
            }

            SpeedTestResult(writeMbPerSec = writeMbps, readMbPerSec = readMbps)
        }.also { tempFile.delete() }
    }

    suspend fun listFolders(path: String): List<FolderItem> = withContext(Dispatchers.IO) {
        val rootPath = Environment.getExternalStorageDirectory().canonicalPath
        val safePath = runCatching { File(path).canonicalPath }.getOrDefault(rootPath)
        val clampedPath = if (safePath.startsWith(rootPath) || safePath.startsWith("/sdcard")) {
            safePath
        } else {
            rootPath
        }

        if (shellManager.connectionState.value.isConnected) {
            val quoted = "'" + clampedPath.replace("'", "'\\''") + "'"
            val res = shellManager.exec(
                "du -sk $quoted/* 2>/dev/null | sort -rn | head -n 40",
                timeoutMs = 20_000L,
                silentLog = true,
            )
            val parsed = SystemParsers.parseDuFolders(res.output)
            if (parsed.isNotEmpty()) {
                return@withContext parsed.map { item ->
                    item.copy(isDirectory = File(item.path).isDirectory)
                }
            }
        }

        val dir = File(clampedPath)
        dir.listFiles()?.map { file ->
            FolderItem(
                name = file.name,
                path = file.absolutePath,
                sizeBytes = if (file.isDirectory) quickDirSize(file, 2) else file.length(),
                isDirectory = file.isDirectory,
            )
        }?.sortedByDescending { it.sizeBytes }?.take(40) ?: emptyList()
    }

    suspend fun backupApk(packageName: String, appName: String, versionName: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val appInfo = repository.getApplicationInfoSafe(packageName)
                    ?: error("Приложение не найдено: $packageName")
                val source = File(appInfo.sourceDir)
                require(source.exists() && source.canRead()) { "Нет доступа к APK: ${source.path}" }

                val dir = apkBackupDir
                dir.mkdirs()
                val safeName = appName.replace(Regex("[^a-zA-Z0-9а-яА-Я._-]+"), "_").trim('_').ifBlank { packageName }
                val safeVer = versionName.replace(Regex("[^a-zA-Z0-9._-]+"), "_")
                val dest = File(dir, "$safeName-v$safeVer.apk")
                source.copyTo(dest, overwrite = true)
                dest
            }
        }

    suspend fun listSavedApks(): List<SavedApkItem> = withContext(Dispatchers.IO) {
        val dir = apkBackupDir
        if (!dir.exists() || !dir.isDirectory) return@withContext emptyList()
        dir.listFiles()
            ?.filter { it.isFile && (it.name.endsWith(".apk", true) || it.name.endsWith(".apks", true)) }
            ?.map { SavedApkItem(it, it.name, it.length(), it.lastModified()) }
            ?.sortedByDescending { it.lastModifiedMillis }
            ?: emptyList()
    }

    suspend fun deleteSavedApk(item: SavedApkItem): Boolean = withContext(Dispatchers.IO) {
        runCatching { item.file.delete() }.getOrDefault(false)
    }

    suspend fun installSavedApk(item: SavedApkItem): Result<String> = withContext(Dispatchers.IO) {
        if (!shellManager.connectionState.value.isConnected) {
            return@withContext Result.failure(IllegalStateException("Для тихой установки подключите Local ADB / Root / Shizuku"))
        }
        val quoted = "'" + item.file.absolutePath.replace("'", "'\\''") + "'"
        val res = shellManager.exec("pm install -r $quoted", timeoutMs = 120_000L)
        if (res.isSuccess || res.output.contains("Success", ignoreCase = true)) {
            Result.success("Установлено: ${item.name}")
        } else {
            Result.failure(IllegalStateException(res.output.ifBlank { "Ошибка установки (код ${res.exitCode})" }))
        }
    }

    private fun quickDirSize(dir: File, depth: Int): Long {
        if (depth < 0) return 0L
        var sum = 0L
        dir.listFiles()?.forEach { child ->
            sum += if (child.isDirectory) quickDirSize(child, depth - 1) else child.length()
        }
        return sum
    }

    private fun round1(value: Double): Double = kotlin.math.round(value * 10.0) / 10.0

    companion object {
        private const val SPEED_TEST_MB = 64

        private const val HEALTH_PROBE_CMD =
            "for f in /sys/class/mmc_host/*/*/life_time /sys/class/mmc_host/*/*/pre_eol_info " +
                "/sys/block/mmcblk0/device/life_time /sys/block/mmcblk0/device/pre_eol_info " +
                "/sys/devices/platform/*/health_descriptor/life_time_estimation_a " +
                "/sys/devices/platform/*/health_descriptor/life_time_estimation_b " +
                "/sys/devices/platform/*/health_descriptor/eol_info; " +
                "do [ -r \"\$f\" ] && echo \"\$f: \$(cat \"\$f\" 2>/dev/null)\"; done; true"
    }
}
