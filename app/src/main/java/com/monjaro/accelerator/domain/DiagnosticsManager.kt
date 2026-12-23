package com.monjaro.accelerator.domain

import android.content.Context
import android.net.TrafficStats
import android.os.Build
import android.os.Environment
import com.monjaro.accelerator.BuildConfig
import com.monjaro.accelerator.core.AppEntry
import com.monjaro.accelerator.core.AppRepository
import com.monjaro.accelerator.core.CpuProcessSampler
import com.monjaro.accelerator.core.CpuUsageReport
import com.monjaro.accelerator.core.CrashEntry
import com.monjaro.accelerator.core.ProcessStat
import com.monjaro.accelerator.core.SettingsStore
import com.monjaro.accelerator.core.SystemParsers
import com.monjaro.accelerator.shell.ShellManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class CpuDiagnosticsSnapshot(
    val usage: CpuUsageReport,
    val topProcesses: List<ProcessStat>,
    val measuredProcessPercent: Float = 0f,
    val measuredProcessCount: Int = 0,
)

data class AppTrafficStat(
    val packageName: String,
    val appName: String,
    val rxBytes: Long,
    val txBytes: Long,
) {
    val totalBytes: Long get() = rxBytes + txBytes
}

data class SystemLoggerState(
    val serviceStatus: String = "неизвестно",
    val isRunning: Boolean = false,
    val logFolderSizeText: String = "—",
    val fileCount: Int = 0,
)

class DiagnosticsManager(
    private val context: Context,
    private val repository: AppRepository,
    private val settingsStore: SettingsStore,
    private val shellManager: ShellManager,
) {

    suspend fun sampleCpu(): CpuDiagnosticsSnapshot? = withContext(Dispatchers.IO) {
        if (!shellManager.connectionState.value.isConnected) return@withContext null
        val sampleCmd = "cat /proc/stat; echo __PROC__; cat /proc/[0-9]*/stat 2>/dev/null; echo __END__"
        val firstRes = shellManager.exec(sampleCmd, timeoutMs = 12_000L, silentLog = true)
        delay(1000L)
        val secondRes = shellManager.exec(sampleCmd, timeoutMs = 12_000L, silentLog = true)
        if (!firstRes.isSuccess || !secondRes.isSuccess) return@withContext null
        val first = SystemParsers.parseProcStat(firstRes.output.substringBefore("__PROC__")) ?: return@withContext null
        val second = SystemParsers.parseProcStat(secondRes.output.substringBefore("__PROC__")) ?: return@withContext null
        val totalDelta = second.total.total - first.total.total
        if (totalDelta <= 0) return@withContext null
        val pageSize = runCatching { android.system.Os.sysconf(android.system.OsConstants._SC_PAGESIZE) }
            .getOrDefault(4096L).takeIf { it > 0 } ?: 4096L
        val oldProcs = CpuProcessSampler.parse(firstRes.output.substringAfter("__PROC__", ""), pageSize)
        val newProcs = CpuProcessSampler.parse(secondRes.output.substringAfter("__PROC__", ""), pageSize)
        val usage = SystemParsers.computeCpuDelta(first, second)
        val procs = CpuProcessSampler.compute(oldProcs, newProcs, totalDelta)
        val names = shellManager.exec("ps -Ao pid,name 2>/dev/null", timeoutMs = 5_000L, silentLog = true)
            .output.lineSequence().mapNotNull { line ->
                val fields = line.trim().split(Regex("\\s+"), limit = 2)
                val pid = fields.getOrNull(0)?.toIntOrNull() ?: return@mapNotNull null
                pid to (fields.getOrNull(1) ?: "")
            }.toMap()
        val pm = context.packageManager
        val resolved = procs.take(20).map { proc ->
            val rawName = names[proc.pid]?.takeIf { it.isNotBlank() } ?: proc.name
            val pkgCandidate = rawName.substringBefore(':')
            val info = if (pkgCandidate.contains('.')) repository.getApplicationInfoSafe(pkgCandidate) else null
            val label = info?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() }
            proc.copy(name = if (!label.isNullOrBlank() && label != rawName) "$label ($rawName)" else rawName,
                      isUserApp = info != null && repository.isUserInstalledPackage(pkgCandidate))
        }
        CpuDiagnosticsSnapshot(usage, resolved, procs.sumOf { it.cpuPercent.toDouble() }.toFloat(), procs.size)
    }


    suspend fun readCrashes(): List<CrashEntry> = withContext(Dispatchers.IO) {
        if (!shellManager.connectionState.value.isConnected) return@withContext emptyList()
        val raw = shellManager.exec("logcat -b crash -d -t 200 2>/dev/null", timeoutMs = 10_000L, silentLog = true).output
        SystemParsers.parseCrashLog(raw, limit = 30)
    }

    suspend fun readTraffic(apps: List<AppEntry>): List<AppTrafficStat> = withContext(Dispatchers.IO) {
        apps.filter { it.isInstalled && it.uid > 0 }.mapNotNull { app ->
            val rx = TrafficStats.getUidRxBytes(app.uid).coerceAtLeast(0L)
            val tx = TrafficStats.getUidTxBytes(app.uid).coerceAtLeast(0L)
            if (rx + tx <= 0L) null else AppTrafficStat(app.packageName, app.appName, rx, tx)
        }.sortedByDescending { it.totalBytes }
    }

    suspend fun checkSystemLogger(): SystemLoggerState = withContext(Dispatchers.IO) {
        if (!shellManager.connectionState.value.isConnected) return@withContext SystemLoggerState()
        val status = shellManager.exec("getprop init.svc.logcat_sdcard", timeoutMs = 5_000L, silentLog = true)
            .output.trim().ifBlank { "не найдено" }
        val du = shellManager.exec("du -sh /data/log 2>/dev/null | cut -f1", timeoutMs = 8_000L, silentLog = true)
            .output.trim().ifBlank { "—" }
        val count = shellManager.exec("ls -1 /data/log 2>/dev/null | wc -l", timeoutMs = 5_000L, silentLog = true)
            .output.trim().toIntOrNull() ?: 0
        SystemLoggerState(
            serviceStatus = status,
            isRunning = status.equals("running", ignoreCase = true),
            logFolderSizeText = du,
            fileCount = count,
        )
    }

    suspend fun setSystemLoggerEnabled(enabled: Boolean): Result<SystemLoggerState> = withContext(Dispatchers.IO) {
        if (!shellManager.connectionState.value.isConnected) {
            return@withContext Result.failure(IllegalStateException("Подключите ADB / Root / Shizuku"))
        }
        val cmd = if (enabled) "start logcat_sdcard" else "stop logcat_sdcard"
        val res = shellManager.exec(cmd, timeoutMs = 10_000L)
        if (!res.isSuccess && res.output.isNotBlank()) {
            return@withContext Result.failure(IllegalStateException(res.output))
        }
        Result.success(checkSystemLogger())
    }

    suspend fun clearOldSystemLogs(): Result<String> = withContext(Dispatchers.IO) {
        if (!shellManager.connectionState.value.isConnected) {
            return@withContext Result.failure(IllegalStateException("Подключите ADB / Root / Shizuku"))
        }
        // Delete rotated older log files while preserving the most recent active file.
        val cmd = "ls -1t /data/log/* 2>/dev/null | tail -n +2 | xargs -r rm -f"
        val res = shellManager.exec(cmd, timeoutMs = 15_000L)
        if (res.isSuccess) {
            Result.success("Старые части журнала в /data/log удалены")
        } else {
            Result.failure(IllegalStateException(res.output.ifBlank { "Нет прав или папка пуста" }))
        }
    }

    suspend fun measureAppLaunch(packageName: String): Result<Long> = withContext(Dispatchers.IO) {
        if (!repository.isUserInstalledPackage(packageName)) {
            return@withContext Result.failure(IllegalArgumentException("Системные приложения защищены"))
        }
        if (!shellManager.connectionState.value.isConnected) {
            return@withContext Result.failure(IllegalStateException("Подключите ADB / Root / Shizuku"))
        }
        val safePkg = ShellManager.validatePackageName(packageName)
        val component = repository.getLaunchComponentName(safePkg)
            ?: return@withContext Result.failure(IllegalStateException("Не найдена стартовая Activity"))

        shellManager.exec("am force-stop $safePkg", timeoutMs = 8_000L)
        delay(500L)
        val startRes = shellManager.exec("am start -W -n $component", timeoutMs = 20_000L)
        val ms = SystemParsers.parseLaunchTotalTime(startRes.output)
            ?: return@withContext Result.failure(
                IllegalStateException("Не удалось измерить время запуска: ${startRes.output.take(120)}")
            )
        settingsStore.saveLaunchTime(safePkg, ms)
        Result.success(ms)
    }

    suspend fun exportDiagnosticZip(): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val dir = File(Environment.getExternalStorageDirectory(), "MonjaroCleaner/logs")
            dir.mkdirs()
            val outZip = File(dir, "monjaro-diag-$stamp.zip")

            val deviceInfo = buildString {
                appendLine("App: MonjaroCleaner v${BuildConfig.VERSION_NAME}")
                appendLine("Model: ${Build.MANUFACTURER} ${Build.MODEL}")
                appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                appendLine("Fingerprint: ${Build.FINGERPRINT}")
                appendLine("Connection: ${shellManager.connectionState.value}")
                appendLine("CompileMode: ${settingsStore.compileMode.flag}")
                appendLine("Whitelist: ${settingsStore.whitelist.sorted().joinToString(", ")}")
            }

            val cmdLogs = shellManager.logs.value.joinToString("\n\n") { entry ->
                "[${entry.backend.label}] exit=${entry.exitCode} ${entry.durationMs}ms\n$ ${entry.command}\n${entry.output}"
            }

            val memInfo = if (shellManager.connectionState.value.isConnected) {
                shellManager.exec("cat /proc/meminfo", timeoutMs = 6_000L, silentLog = true).output
            } else {
                "offline"
            }

            val dexopt = if (shellManager.connectionState.value.isConnected) {
                shellManager.exec("dumpsys package dexopt | grep -E '^ +\\[|status='", timeoutMs = 15_000L, silentLog = true).output
            } else {
                "offline"
            }

            ZipOutputStream(FileOutputStream(outZip)).use { zos ->
                fun putText(name: String, text: String) {
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(text.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
                putText("device.txt", deviceInfo)
                putText("commands.log", cmdLogs)
                putText("meminfo.txt", memInfo)
                putText("dexopt.txt", dexopt)
                File(context.filesDir, "aot-last.txt").takeIf { it.isFile }?.let {
                    putText("aot-last.txt", it.readText().takeLast(96_000))
                }
            }
            outZip
        }
    }
}
