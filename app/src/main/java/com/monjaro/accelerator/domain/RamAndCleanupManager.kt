package com.monjaro.accelerator.domain

import android.app.ActivityManager
import android.content.Context
import android.os.Environment
import android.os.StatFs
import com.monjaro.accelerator.core.AppEntry
import com.monjaro.accelerator.core.AppRepository
import com.monjaro.accelerator.core.ProtectedPackages
import com.monjaro.accelerator.core.RamSnapshot
import com.monjaro.accelerator.core.SystemParsers
import com.monjaro.accelerator.shell.ShellManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class StorageSpaceSnapshot(
    val totalBytes: Long,
    val freeBytes: Long,
) {
    val usedBytes: Long get() = (totalBytes - freeBytes).coerceAtLeast(0L)
    val usedFraction: Float
        get() = if (totalBytes > 0L) (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class RamBoostReport(
    val stoppedCount: Int,
    val freedBytes: Long,
    val skippedBusyCount: Int,
    val stoppedPackages: List<String>,
    val usedShell: Boolean,
)

data class CacheClearReport(
    val clearedApps: Int,
    val freedBytes: Long,
    val usedShell: Boolean,
    val message: String,
)

enum class JunkKind(val label: String) {
    OLD_APK("Установочные APK"),
    TEMP_LOG("Временные и логи"),
    LEFTOVER("Остатки удалённых приложений"),
}

data class JunkItem(
    val path: String,
    val name: String,
    val sizeBytes: Long,
    val kind: JunkKind,
    val selected: Boolean,
)

class RamAndCleanupManager(
    private val context: Context,
    private val repository: AppRepository,
    private val shellManager: ShellManager,
) {
    private val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

    suspend fun readRam(): RamSnapshot = withContext(Dispatchers.IO) {
        if (shellManager.connectionState.value.isConnected) {
            val res = shellManager.exec("cat /proc/meminfo", timeoutMs = 6_000L, silentLog = true)
            SystemParsers.parseMemInfo(res.output)?.let { return@withContext it }
        }
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        RamSnapshot(totalBytes = info.totalMem, availableBytes = info.availMem)
    }

    fun readDataStorage(): StorageSpaceSnapshot {
        return runCatching {
            val stat = StatFs("/data")
            StorageSpaceSnapshot(
                totalBytes = stat.totalBytes,
                freeBytes = stat.availableBytes,
            )
        }.getOrDefault(StorageSpaceSnapshot(0L, 0L))
    }

    suspend fun detectBusyPackages(): Set<String> = withContext(Dispatchers.IO) {
        if (!shellManager.connectionState.value.isConnected) return@withContext emptySet()
        val busy = LinkedHashSet<String>()

        val actRes = shellManager.exec(
            "dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity|mFocusedApp'",
            timeoutMs = 8_000L,
            silentLog = true,
        )
        PKG_EXTRACT_REGEX.findAll(actRes.output).forEach { busy.add(it.groupValues[1]) }

        val audioRes = shellManager.exec(
            "dumpsys audio | grep -E 'state:started|PLAYER_STATE_STARTED|FocusControl'",
            timeoutMs = 8_000L,
            silentLog = true,
        )
        PKG_EXTRACT_REGEX.findAll(audioRes.output).forEach { busy.add(it.groupValues[1]) }

        val notifRes = shellManager.exec(
            "dumpsys notification --noredact 2>/dev/null | grep -E 'pkg=|FOREGROUND_SERVICE' | head -n 40",
            timeoutMs = 8_000L,
            silentLog = true,
        )
        Regex("pkg=([a-zA-Z0-9._]+)").findAll(notifRes.output).forEach { busy.add(it.groupValues[1]) }

        busy
    }

    suspend fun boostRam(
        apps: List<AppEntry>,
        whitelist: Set<String>,
    ): RamBoostReport = withContext(Dispatchers.IO) {
        val before = readRam()
        val hasShell = shellManager.connectionState.value.isConnected
        val busy = if (hasShell) detectBusyPackages() else emptySet()

        val candidates = apps.filter {
            it.isInstalled &&
                !it.isSystemApp &&
                !it.isFrozen &&
                !ProtectedPackages.isHardProtected(it.packageName) &&
                !whitelist.contains(it.packageName)
        }

        val stopped = mutableListOf<String>()
        var skippedBusy = 0

        for (app in candidates) {
            if (busy.contains(app.packageName)) {
                skippedBusy++
                continue
            }
            if (!repository.isUserInstalledPackage(app.packageName)) continue

            val safePkg = runCatching { ShellManager.validatePackageName(app.packageName) }.getOrNull() ?: continue
            if (hasShell) {
                val res = shellManager.exec("am force-stop $safePkg", timeoutMs = 6_000L, silentLog = true)
                if (res.isSuccess) stopped.add(app.packageName)
            } else {
                runCatching { am.killBackgroundProcesses(safePkg) }
                stopped.add(app.packageName)
            }
        }

        val after = readRam()
        val freed = (after.availableBytes - before.availableBytes).coerceAtLeast(0L)
        RamBoostReport(
            stoppedCount = stopped.size,
            freedBytes = freed,
            skippedBusyCount = skippedBusy,
            stoppedPackages = stopped,
            usedShell = hasShell,
        )
    }

    suspend fun clearUserCaches(
        apps: List<AppEntry>,
        whitelist: Set<String>,
    ): CacheClearReport = withContext(Dispatchers.IO) {
        val beforeFree = readDataStorage().freeBytes
        val hasShell = shellManager.connectionState.value.isConnected
        var cleared = 0

        val eligible = apps.filter {
            it.isInstalled &&
                !it.isSystemApp &&
                !ProtectedPackages.isHardProtected(it.packageName) &&
                !whitelist.contains(it.packageName)
        }

        val sdcardRoot = Environment.getExternalStorageDirectory()
        for (app in eligible) {
            val extCache = File(sdcardRoot, "Android/data/${app.packageName}/cache")
            if (extCache.exists() && extCache.isDirectory) {
                val ok = runCatching { deleteChildren(extCache) }.getOrDefault(false)
                if (ok) cleared++
            }
            if (hasShell) {
                val safePkg = runCatching { ShellManager.validatePackageName(app.packageName) }.getOrNull()
                if (safePkg != null) {
                    val res = shellManager.exec(
                        "rm -rf /sdcard/Android/data/$safePkg/cache/* /data/user/0/$safePkg/cache/* 2>/dev/null",
                        timeoutMs = 8_000L,
                        silentLog = true,
                    )
                    if (res.isSuccess && extCache.path.isNotBlank()) cleared++
                }
            }
        }

        val afterFree = readDataStorage().freeBytes
        val freed = (afterFree - beforeFree).coerceAtLeast(0L)
        val msg = if (hasShell) {
            "Кэш очищен (защищённые и белый список сохранены)"
        } else {
            "Очищен внешний кэш доступных приложений (для полной очистки подключите ADB/Root/Shizuku)"
        }
        CacheClearReport(
            clearedApps = eligible.size,
            freedBytes = freed,
            usedShell = hasShell,
            message = msg,
        )
    }

    suspend fun scanJunk(installedPackages: Set<String>): List<JunkItem> = withContext(Dispatchers.IO) {
        val found = mutableListOf<JunkItem>()
        val root = Environment.getExternalStorageDirectory()

        // 1. Old APK installers in Download
        val downloads = File(root, "Download")
        if (downloads.exists() && downloads.isDirectory) {
            downloads.listFiles()?.forEach { file ->
                if (file.isFile && (file.name.endsWith(".apk", true) || file.name.endsWith(".apks", true))) {
                    found.add(
                        JunkItem(
                            path = file.absolutePath,
                            name = file.name,
                            sizeBytes = file.length(),
                            kind = JunkKind.OLD_APK,
                            selected = true,
                        )
                    )
                }
            }
        }

        // 2. Temp/log files at sdcard root & Download
        listOf(root, downloads).forEach { dir ->
            if (!dir.exists() || !dir.isDirectory) return@forEach
            dir.listFiles()?.forEach { file ->
                val lower = file.name.lowercase()
                if (file.isFile && (lower.endsWith(".tmp") || lower.endsWith(".bak") || lower.endsWith(".log"))) {
                    found.add(
                        JunkItem(
                            path = file.absolutePath,
                            name = file.name,
                            sizeBytes = file.length(),
                            kind = JunkKind.TEMP_LOG,
                            selected = true,
                        )
                    )
                }
            }
        }

        // 3. Leftover folders in Android/data whose package is no longer installed (unchecked by default!)
        val dataDir = File(root, "Android/data")
        if (dataDir.exists() && dataDir.isDirectory) {
            dataDir.listFiles()?.forEach { folder ->
                val pkg = folder.name
                if (folder.isDirectory &&
                    !installedPackages.contains(pkg) &&
                    !ProtectedPackages.isHardProtected(pkg) &&
                    pkg.contains('.')
                ) {
                    val size = dirSizeLimited(folder, maxDepth = 3)
                    found.add(
                        JunkItem(
                            path = folder.absolutePath,
                            name = pkg,
                            sizeBytes = size,
                            kind = JunkKind.LEFTOVER,
                            selected = false,
                        )
                    )
                }
            }
        }

        found.sortedByDescending { it.sizeBytes }
    }

    suspend fun deleteJunkItems(items: List<JunkItem>): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val allowedRoots = listOf(
            Environment.getExternalStorageDirectory().canonicalPath,
            "/sdcard",
            "/storage/emulated/0",
        )
        var deletedCount = 0
        var freed = 0L

        for (item in items) {
            val file = File(item.path)
            val canonical = runCatching { file.canonicalPath }.getOrNull() ?: continue
            val isSafe = allowedRoots.any { canonical.startsWith("$it/") }
            if (!isSafe) continue

            val ok = if (file.isDirectory) file.deleteRecursively() else file.delete()
            if (ok) {
                deletedCount++
                freed += item.sizeBytes
            } else if (shellManager.connectionState.value.isConnected) {
                val quoted = "'" + canonical.replace("'", "'\\''") + "'"
                val res = shellManager.exec("rm -rf $quoted", timeoutMs = 10_000L)
                if (res.isSuccess) {
                    deletedCount++
                    freed += item.sizeBytes
                }
            }
        }
        deletedCount to freed
    }

    suspend fun toggleFreeze(packageName: String, freeze: Boolean): Result<String> = withContext(Dispatchers.IO) {
        if (!repository.isUserInstalledPackage(packageName)) {
            return@withContext Result.failure(IllegalArgumentException("Системное или защищённое приложение"))
        }
        if (!shellManager.connectionState.value.isConnected) {
            return@withContext Result.failure(IllegalStateException("Нужно подключение Local ADB / Root / Shizuku"))
        }
        val safePkg = ShellManager.validatePackageName(packageName)
        val cmd = if (freeze) "pm disable-user --user 0 $safePkg" else "pm enable $safePkg"
        val res = shellManager.exec(cmd, timeoutMs = 15_000L)
        if (res.isSuccess || res.output.contains("new state", ignoreCase = true)) {
            Result.success(if (freeze) "Заморожено: $safePkg" else "Разморожено: $safePkg")
        } else {
            Result.failure(IllegalStateException(res.output.ifBlank { "Код ошибки ${res.exitCode}" }))
        }
    }

    private fun deleteChildren(dir: File): Boolean {
        var any = false
        dir.listFiles()?.forEach { child ->
            if (if (child.isDirectory) child.deleteRecursively() else child.delete()) any = true
        }
        return any
    }

    private fun dirSizeLimited(dir: File, maxDepth: Int): Long {
        if (maxDepth < 0 || !dir.exists()) return 0L
        var sum = 0L
        dir.listFiles()?.forEach { f ->
            sum += if (f.isDirectory) dirSizeLimited(f, maxDepth - 1) else f.length()
        }
        return sum
    }

    companion object {
        private val PKG_EXTRACT_REGEX = Regex("([a-zA-Z][a-zA-Z0-9_]*(?:\\.[a-zA-Z0-9_]+)+)/")
    }
}
