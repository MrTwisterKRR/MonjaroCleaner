package com.monjaro.accelerator.core

import android.content.Context
import android.content.SharedPreferences
import com.monjaro.accelerator.shell.LocalAdbClient
import com.monjaro.accelerator.shell.ShellBackendType
import com.monjaro.accelerator.ui.theme.ThemePreference
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var preferredBackend: ShellBackendType
        get() {
            val saved = prefs.getString(KEY_BACKEND, ShellBackendType.AUTO.name)
            return runCatching { ShellBackendType.valueOf(saved ?: "") }
                .getOrDefault(ShellBackendType.AUTO)
        }
        set(value) {
            prefs.edit().putString(KEY_BACKEND, value.name).apply()
        }

    var adbHost: String
        get() = prefs.getString(KEY_ADB_HOST, LocalAdbClient.DEFAULT_HOST)
            ?.trim()
            ?.ifBlank { LocalAdbClient.DEFAULT_HOST }
            ?: LocalAdbClient.DEFAULT_HOST
        set(value) {
            prefs.edit()
                .putString(KEY_ADB_HOST, value.trim().ifBlank { LocalAdbClient.DEFAULT_HOST })
                .apply()
        }

    var adbPort: Int
        get() = prefs.getInt(KEY_ADB_PORT, LocalAdbClient.DEFAULT_PORT)
            .takeIf { it in 1..65535 }
            ?: LocalAdbClient.DEFAULT_PORT
        set(value) {
            prefs.edit().putInt(KEY_ADB_PORT, value.coerceIn(1, 65535)).apply()
        }

    var compileMode: CompileMode
        get() {
            val saved = prefs.getString(KEY_COMPILE_MODE, CompileMode.SPEED.name)
            return runCatching { CompileMode.valueOf(saved ?: "") }
                .getOrDefault(CompileMode.SPEED)
        }
        set(value) {
            prefs.edit().putString(KEY_COMPILE_MODE, value.name).apply()
        }

    // Keep only the most recent verified duration per package/filter; invalidate on APK change.
    fun getAotDuration(pkg: String, filter: String, version: Long, bytes: Long): Int? {
        if (version < 0 || bytes <= 0) return null
        val fields = prefs.getString("aot.duration.$pkg.$filter", null)?.split(":") ?: return null
        if (fields.size != 3 || fields[0].toLongOrNull() != version || fields[1].toLongOrNull() != bytes) return null
        return fields[2].toIntOrNull()?.takeIf { it in 1..1800 }
    }

    fun saveAotDuration(pkg: String, filter: String, version: Long, bytes: Long, seconds: Int) {
        if (version >= 0 && bytes > 0 && seconds in 1..1800)
            prefs.edit().putString("aot.duration.$pkg.$filter", "$version:$bytes:$seconds").apply()
    }

    var autoForceStop: Boolean
        get() = prefs.getBoolean(KEY_AUTO_FORCE_STOP, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_FORCE_STOP, value).apply()
        }

    var themePreference: ThemePreference
        get() {
            val saved = prefs.getString(KEY_THEME, ThemePreference.DARK.name)
            return runCatching { ThemePreference.valueOf(saved ?: "") }
                .getOrDefault(ThemePreference.DARK)
        }
        set(value) {
            prefs.edit().putString(KEY_THEME, value.name).apply()
        }

    var whitelist: Set<String>
        get() {
            val saved = prefs.getStringSet(KEY_WHITELIST, null) ?: return ProtectedPackages.DEFAULT_WHITELIST
            return saved.toSet()
        }
        set(value) {
            prefs.edit().putStringSet(KEY_WHITELIST, value.toSet()).apply()
        }

    fun toggleWhitelist(packageName: String): Boolean {
        val current = whitelist.toMutableSet()
        val added = if (current.contains(packageName)) {
            current.remove(packageName)
            false
        } else {
            current.add(packageName)
            true
        }
        whitelist = current
        return added
    }

    var autoBoostOnBoot: Boolean
        get() = prefs.getBoolean(KEY_AUTO_BOOST_BOOT, false)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_BOOST_BOOT, value).apply()
        }

    var autoCheckUpdates: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CHECK_UPDATES, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_CHECK_UPDATES, value).apply()
        }

    var skippedUpdateTag: String?
        get() = prefs.getString(KEY_SKIPPED_UPDATE_TAG, null)
        set(value) {
            prefs.edit().putString(KEY_SKIPPED_UPDATE_TAG, value).apply()
        }

    var autoUploadCrashes: Boolean
        get() = prefs.getBoolean(KEY_AUTO_UPLOAD_CRASHES, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_UPLOAD_CRASHES, value).apply()
        }

    var lastBootBoostMillis: Long
        get() = prefs.getLong(KEY_LAST_BOOT_BOOST, 0L)
        set(value) {
            prefs.edit().putLong(KEY_LAST_BOOT_BOOST, value).apply()
        }

    fun getLastLaunchTimes(): Map<String, Long> {
        val raw = prefs.getString(KEY_LAUNCH_TIMES_JSON, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val map = LinkedHashMap<String, Long>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                map[k] = obj.optLong(k, 0L)
            }
            map
        }.getOrDefault(emptyMap())
    }

    fun saveLaunchTime(packageName: String, timeMs: Long) {
        val map = getLastLaunchTimes().toMutableMap()
        map[packageName] = timeMs
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString(KEY_LAUNCH_TIMES_JSON, obj.toString()).apply()
    }

    fun getRecords(): Map<String, AcceleratedRecord> {
        val raw = prefs.getString(KEY_RECORDS_JSON, null) ?: return emptyMap()
        return try {
            val root = JSONObject(raw)
            val map = LinkedHashMap<String, AcceleratedRecord>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val pkg = keys.next()
                val obj = root.optJSONObject(pkg) ?: continue
                val modeName = obj.optString("mode", CompileMode.SPEED.name)
                val mode = runCatching { CompileMode.valueOf(modeName) }
                    .getOrDefault(CompileMode.SPEED)
                map[pkg] = AcceleratedRecord(
                    packageName = pkg,
                    versionCode = obj.optLong("versionCode", -1L),
                    versionName = obj.optString("versionName", ""),
                    lastUpdateTime = obj.optLong("lastUpdateTime", 0L),
                    acceleratedAtMillis = obj.optLong("acceleratedAtMillis", 0L),
                    mode = mode,
                )
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun saveRecord(record: AcceleratedRecord) {
        val all = getRecords().toMutableMap()
        all[record.packageName] = record
        persistRecords(all)
    }

    fun removeRecord(packageName: String) {
        val all = getRecords().toMutableMap()
        if (all.remove(packageName) != null) {
            persistRecords(all)
        }
    }

    fun exportBackupJson(): String {
        val root = JSONObject().apply {
            put("version", 2)
            put("preferredBackend", preferredBackend.name)
            put("adbHost", adbHost)
            put("adbPort", adbPort)
            put("compileMode", compileMode.name)
            put("autoForceStop", autoForceStop)
            put("themePreference", themePreference.name)
            put("autoBoostOnBoot", autoBoostOnBoot)
            put("autoCheckUpdates", autoCheckUpdates)
            put("whitelist", JSONArray(whitelist.sorted()))
        }
        return root.toString(2)
    }

    fun importBackupJson(json: String): Boolean {
        return try {
            val root = JSONObject(json)
            root.optString("preferredBackend").takeIf { it.isNotBlank() }?.let {
                preferredBackend = runCatching { ShellBackendType.valueOf(it) }.getOrDefault(ShellBackendType.AUTO)
            }
            root.optString("adbHost").takeIf { it.isNotBlank() }?.let { adbHost = it }
            if (root.has("adbPort")) adbPort = root.optInt("adbPort", LocalAdbClient.DEFAULT_PORT)
            root.optString("compileMode").takeIf { it.isNotBlank() }?.let {
                compileMode = runCatching { CompileMode.valueOf(it) }.getOrDefault(CompileMode.SPEED)
            }
            if (root.has("autoForceStop")) autoForceStop = root.optBoolean("autoForceStop", true)
            root.optString("themePreference").takeIf { it.isNotBlank() }?.let {
                themePreference = runCatching { ThemePreference.valueOf(it) }.getOrDefault(ThemePreference.DARK)
            }
            if (root.has("autoBoostOnBoot")) autoBoostOnBoot = root.optBoolean("autoBoostOnBoot", false)
            if (root.has("autoCheckUpdates")) autoCheckUpdates = root.optBoolean("autoCheckUpdates", true)
            root.optJSONArray("whitelist")?.let { arr ->
                val list = LinkedHashSet<String>()
                for (i in 0 until arr.length()) {
                    val pkg = arr.optString(i).trim()
                    if (PKG_REGEX.matches(pkg)) list.add(pkg)
                }
                if (list.isNotEmpty()) whitelist = list
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun backupToSdcard(): Result<File> = runCatching {
        val file = File(BACKUP_PATH)
        file.parentFile?.mkdirs()
        file.writeText(exportBackupJson(), Charsets.UTF_8)
        file
    }

    fun restoreFromSdcard(): Result<Boolean> = runCatching {
        val file = File(BACKUP_PATH)
        require(file.exists() && file.canRead()) { "Файл резервной копии не найден: $BACKUP_PATH" }
        val ok = importBackupJson(file.readText(Charsets.UTF_8))
        require(ok) { "Не удалось прочитать формат настроек" }
        true
    }

    private fun persistRecords(records: Map<String, AcceleratedRecord>) {
        val root = JSONObject()
        for ((pkg, record) in records) {
            val obj = JSONObject().apply {
                put("versionCode", record.versionCode)
                put("versionName", record.versionName)
                put("lastUpdateTime", record.lastUpdateTime)
                put("acceleratedAtMillis", record.acceleratedAtMillis)
                put("mode", record.mode.name)
            }
            root.put(pkg, obj)
        }
        prefs.edit().putString(KEY_RECORDS_JSON, root.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "monjaro_boost_prefs"
        private const val KEY_BACKEND = "preferred_backend"
        private const val KEY_ADB_HOST = "adb_host"
        private const val KEY_ADB_PORT = "adb_port"
        private const val KEY_COMPILE_MODE = "compile_mode"
        private const val KEY_AUTO_FORCE_STOP = "auto_force_stop"
        private const val KEY_THEME = "theme_preference"
        private const val KEY_WHITELIST = "whitelist_packages"
        private const val KEY_AUTO_BOOST_BOOT = "auto_boost_on_boot"
        private const val KEY_AUTO_CHECK_UPDATES = "auto_check_updates"
        private const val KEY_SKIPPED_UPDATE_TAG = "skipped_update_tag"
        private const val KEY_AUTO_UPLOAD_CRASHES = "auto_upload_crashes"
        private const val KEY_LAST_BOOT_BOOST = "last_boot_boost_ms"
        private const val KEY_LAUNCH_TIMES_JSON = "launch_times_json"
        private const val KEY_RECORDS_JSON = "accelerated_records_json"
        const val BACKUP_PATH = "/sdcard/MonjaroCleaner/settings.json"
        private val PKG_REGEX = Regex("^[a-zA-Z0-9._]+$")
    }
}
