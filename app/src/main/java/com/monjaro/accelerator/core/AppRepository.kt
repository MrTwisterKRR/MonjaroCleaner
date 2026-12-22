package com.monjaro.accelerator.core

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.monjaro.accelerator.shell.ShellManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class AppRepository(
    private val context: Context,
    private val settingsStore: SettingsStore,
    private val shellManager: ShellManager,
) {
    private val pm: PackageManager = context.packageManager
    private val iconCache = ConcurrentHashMap<String, ImageBitmap>()

    suspend fun loadApps(queryDexopt: Boolean): List<AppEntry> = withContext(Dispatchers.IO) {
        val records = settingsStore.getRecords()
        val whitelist = settingsStore.whitelist
        val launchTimes = settingsStore.getLastLaunchTimes()
        val dexoptMap = if (queryDexopt && shellManager.connectionState.value.isConnected) {
            fetchDexoptMap()
        } else {
            emptyMap()
        }

        val launcherPackages = queryLauncherPackages()
        val allPackages = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(0)
            }
        } catch (_: Exception) {
            emptyList()
        }

        val entries = mutableListOf<AppEntry>()
        var yandexAdded = false

        for (pkgInfo in allPackages) {
            val pkg = pkgInfo.packageName
            if (pkg == context.packageName) continue
            if (ProtectedPackages.isHardProtected(pkg)) continue

            val appInfo = pkgInfo.applicationInfo ?: continue
            val isSystem = isSystemApp(appInfo.flags, appInfo.sourceDir)
            if (isSystem) continue

            val isYandex = pkg == YANDEX_NAVI_PACKAGE
            val isLaunchable = launcherPackages.contains(pkg)
            val isFrozen = !appInfo.enabled

            // Keep only user-installed apps with a launcher icon, frozen user apps, Yandex Navi, or tracked apps.
            if (!isYandex && !isLaunchable && !isFrozen && !records.containsKey(pkg)) continue

            val versionCode = extractVersionCode(pkgInfo)
            val versionName = pkgInfo.versionName ?: "—"
            val lastUpdate = pkgInfo.lastUpdateTime
            val label = runCatching { pm.getApplicationLabel(appInfo).toString() }
                .getOrDefault(pkg)

            var dexopt = dexoptMap[pkg]
                ?: DexoptInfo(pkg, DexoptStatus.UNKNOWN, null, null, null)

            if (isYandex &&
                queryDexopt &&
                dexopt.status == DexoptStatus.UNKNOWN &&
                shellManager.connectionState.value.isConnected
            ) {
                dexopt = querySingleDexopt(pkg)
            }

            val record = records[pkg]
            val (drift, driftReason) = computeDrift(versionCode, lastUpdate, dexopt, record)
            val apkSize = runCatching {
                val base = appInfo.sourceDir?.let { File(it).length() } ?: 0L
                val splits = appInfo.splitSourceDirs?.sumOf { File(it).length() } ?: 0L
                base + splits
            }.getOrDefault(0L)

            entries.add(
                AppEntry(
                    packageName = pkg,
                    appName = if (isYandex) "Яндекс Навигатор" else label,
                    versionName = versionName,
                    versionCode = versionCode,
                    lastUpdateTime = lastUpdate,
                    isSystemApp = false,
                    isInstalled = true,
                    isPinnedYandex = isYandex,
                    dexoptInfo = dexopt,
                    record = record,
                    needsReoptimization = drift,
                    driftReason = driftReason,
                    apkSizeBytes = apkSize,
                    isFrozen = isFrozen,
                    isWhitelisted = whitelist.contains(pkg),
                    lastLaunchMs = launchTimes[pkg],
                    uid = appInfo.uid,
                )
            )
            if (isYandex) yandexAdded = true
        }

        if (!yandexAdded) {
            entries.add(
                0,
                AppEntry(
                    packageName = YANDEX_NAVI_PACKAGE,
                    appName = "Яндекс Навигатор",
                    versionName = "—",
                    versionCode = -1L,
                    lastUpdateTime = 0L,
                    isSystemApp = false,
                    isInstalled = false,
                    isPinnedYandex = true,
                    isWhitelisted = whitelist.contains(YANDEX_NAVI_PACKAGE),
                )
            )
        }

        entries.sortedWith(
            compareByDescending<AppEntry> { it.isPinnedYandex }
                .thenByDescending { it.needsReoptimization }
                .thenByDescending { it.dexoptInfo.status == DexoptStatus.SPEED }
                .thenBy { it.appName.lowercase() }
        )
    }

    fun getAllInstalledPackageNames(): Set<String> {
        return try {
            val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(0)
            }
            list.map { it.packageName }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    suspend fun querySingleDexopt(packageName: String): DexoptInfo = withContext(Dispatchers.IO) {
        val safePkg = ShellManager.validatePackageName(packageName)
        val result = shellManager.exec("dumpsys package $safePkg | grep -i -A 4 Dexopt", timeoutMs = 15_000L)
        if (result.output.isBlank()) {
            val full = shellManager.exec("dumpsys package $safePkg", timeoutMs = 20_000L)
            return@withContext DexoptParser.parseSinglePackage(full.output, safePkg)
        }
        DexoptParser.parseSinglePackage(result.output, safePkg)
    }

    suspend fun getPackageVersionInfo(packageName: String): Pair<Long, Pair<String, Long>>? =
        withContext(Dispatchers.IO) {
            runCatching {
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(packageName, 0)
                }
                extractVersionCode(info) to ((info.versionName ?: "—") to info.lastUpdateTime)
            }.getOrNull()
        }

    fun getApplicationInfoSafe(packageName: String): ApplicationInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(packageName, 0)
        }
    }.getOrNull()

    suspend fun loadIcon(packageName: String): ImageBitmap? = withContext(Dispatchers.IO) {
        iconCache[packageName]?.let { return@withContext it }
        runCatching {
            val drawable = pm.getApplicationIcon(packageName)
            val bitmap = drawableToBitmap(drawable, sizePx = 96)
            bitmap.asImageBitmap().also { iconCache[packageName] = it }
        }.getOrNull()
    }

    fun isUserInstalledPackage(packageName: String): Boolean {
        if (ProtectedPackages.isHardProtected(packageName)) return false
        val info = getApplicationInfoSafe(packageName) ?: return false
        return !isSystemApp(info.flags, info.sourceDir)
    }

    fun getLaunchComponentName(packageName: String): String? {
        val intent = pm.getLaunchIntentForPackage(packageName) ?: return null
        return intent.component?.flattenToShortString()
    }

    fun launchApp(packageName: String): Boolean {
        return try {
            val intent = pm.getLaunchIntentForPackage(packageName) ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun fetchDexoptMap(): Map<String, DexoptInfo> {
        val result = shellManager.exec(
            command = "dumpsys package dexopt",
            timeoutMs = 25_000L,
            silentLog = true,
        )
        if (result.output.isBlank()) return emptyMap()
        return DexoptParser.parseBulkDexopt(result.output)
    }

    private fun queryLauncherPackages(): Set<String> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
        } catch (_: Exception) {
            emptyList()
        }
        return resolved.mapNotNull { it.activityInfo?.packageName }.toSet()
    }

    private fun computeDrift(
        currentVersionCode: Long,
        currentLastUpdate: Long,
        dexopt: DexoptInfo,
        record: AcceleratedRecord?,
    ): Pair<Boolean, String?> {
        if (record == null) return false to null

        val expectedStatus = when (record.mode) {
            CompileMode.SPEED -> DexoptStatus.SPEED
            CompileMode.SPEED_PROFILE -> DexoptStatus.SPEED_PROFILE
        }

        if (currentVersionCode != record.versionCode) {
            return true to "Обновлено (v${record.versionName} → новая версия)"
        }
        if (currentLastUpdate != record.lastUpdateTime && record.lastUpdateTime > 0L) {
            return true to "Переустановлено после ускорения"
        }
        if (dexopt.status != DexoptStatus.UNKNOWN && dexopt.status != expectedStatus) {
            return true to "Режим слетел (${dexopt.rawFilter ?: dexopt.status.badgeText} вместо ${record.mode.flag})"
        }
        return false to null
    }

    @Suppress("DEPRECATION")
    private fun extractVersionCode(info: PackageInfo): Long {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            info.versionCode.toLong()
        }
    }

    private fun drawableToBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return Bitmap.createScaledBitmap(drawable.bitmap, sizePx, sizePx, true)
        }
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }

    companion object {
        const val YANDEX_NAVI_PACKAGE = "ru.yandex.yandexnavi"

        private val SYSTEM_PARTITIONS = listOf(
            "/system/",
            "/system_ext/",
            "/vendor/",
            "/product/",
            "/odm/",
            "/oem/",
            "/apex/",
        )

        internal fun isSystemApp(flags: Int, sourceDir: String?): Boolean {
            if ((flags and ApplicationInfo.FLAG_SYSTEM) != 0) return true
            if ((flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0) return true
            val path = sourceDir?.lowercase() ?: return false
            return SYSTEM_PARTITIONS.any { path.startsWith(it) }
        }
    }
}
