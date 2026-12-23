package com.monjaro.accelerator.ui

import android.app.Application
import android.os.Environment
import android.widget.Toast
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.monjaro.accelerator.MonjaroBoostApp
import com.monjaro.accelerator.core.AppEntry
import com.monjaro.accelerator.core.CompileMode
import com.monjaro.accelerator.core.CrashEntry
import com.monjaro.accelerator.core.DexoptStatus
import com.monjaro.accelerator.core.FolderItem
import com.monjaro.accelerator.core.RamSnapshot
import com.monjaro.accelerator.core.SettingsStore
import com.monjaro.accelerator.core.StorageHealthInfo
import com.monjaro.accelerator.core.SystemParsers
import com.monjaro.accelerator.diag.CrashReporter
import com.monjaro.accelerator.domain.AppTrafficStat
import com.monjaro.accelerator.domain.CacheClearReport
import com.monjaro.accelerator.domain.CpuDiagnosticsSnapshot
import com.monjaro.accelerator.domain.JunkItem
import com.monjaro.accelerator.domain.RamBoostReport
import com.monjaro.accelerator.domain.SavedApkItem
import com.monjaro.accelerator.domain.SpeedTestResult
import com.monjaro.accelerator.domain.StorageSpaceSnapshot
import com.monjaro.accelerator.domain.SystemLoggerState
import com.monjaro.accelerator.service.OptimizationJobState
import com.monjaro.accelerator.service.OptimizationService
import com.monjaro.accelerator.service.PackageUpdateReceiver
import com.monjaro.accelerator.shell.CommandLogEntry
import com.monjaro.accelerator.shell.ConnectionState
import com.monjaro.accelerator.shell.ShellBackendType
import com.monjaro.accelerator.ui.theme.ThemePreference
import com.monjaro.accelerator.update.UpdatePhase
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class MainTab(val title: String) {
    OVERVIEW("Обзор"),
    BOOST("Ускорение"),
    CLEANUP("Очистка"),
    STORAGE("Место"),
    DIAGNOSTICS("Диагностика"),
    SETTINGS("Настройки"),
}

enum class AppFilter(val label: String) {
    ALL("Все"),
    BOOSTED("Ускоренные"),
    DRIFT("После обновления"),
    STANDARD("Обычные"),
    FROZEN("Замороженные"),
}

enum class StorageSubTab(val label: String) {
    APPS("Приложения"),
    FOLDERS("Папки /sdcard"),
    APKS("Сохранённые APK"),
}

enum class DiagnosticsSubTab(val label: String) {
    CPU("Процессор"),
    CRASHES("Сбои"),
    TRAFFIC("Трафик"),
    SYSLOG("Логи ГУ"),
    TERMINAL("Терминал"),
}

data class SettingsUiState(
    val preferredBackend: ShellBackendType = ShellBackendType.AUTO,
    val adbHost: String = "127.0.0.1",
    val adbPort: Int = 5555,
    val compileMode: CompileMode = CompileMode.SPEED,
    val autoForceStop: Boolean = true,
    val autoBoostOnBoot: Boolean = false,
    val autoCheckUpdates: Boolean = true,
    val skippedUpdateTag: String? = null,
    val autoUploadCrashes: Boolean = true,
    val diagnosticTokenConfigured: Boolean = false,
    val themePreference: ThemePreference = ThemePreference.DARK,
    val whitelist: Set<String> = emptySet(),
)

data class AppUiState(
    val activeTab: MainTab = MainTab.OVERVIEW,
    val allApps: List<AppEntry> = emptyList(),
    val isLoadingApps: Boolean = false,
    val searchQuery: String = "",
    val selectedFilter: AppFilter = AppFilter.ALL,
    val settings: SettingsUiState = SettingsUiState(),
    val feedbackBanner: String? = null,
    val feedbackIsError: Boolean = false,

    // System snapshots
    val ram: RamSnapshot = RamSnapshot(0L, 0L),
    val dataStorage: StorageSpaceSnapshot = StorageSpaceSnapshot(0L, 0L),
    val storageHealth: StorageHealthInfo = StorageHealthInfo(),
    val speedTestResult: SpeedTestResult? = null,
    val isRunningMaintenance: Boolean = false,
    val trimLogLines: List<String> = emptyList(),

    // Cleanup & RAM
    val isCleaning: Boolean = false,
    val lastBoostReport: RamBoostReport? = null,
    val lastCacheReport: CacheClearReport? = null,
    val junkItems: List<JunkItem> = emptyList(),
    val isScanningJunk: Boolean = false,

    // Storage sub-tabs
    val storageSubTab: StorageSubTab = StorageSubTab.APPS,
    val currentFolderPath: String = Environment.getExternalStorageDirectory().absolutePath,
    val folderItems: List<FolderItem> = emptyList(),
    val isLoadingFolders: Boolean = false,
    val savedApks: List<SavedApkItem> = emptyList(),

    // Diagnostics sub-tabs
    val diagnosticsSubTab: DiagnosticsSubTab = DiagnosticsSubTab.CPU,
    val cpuSnapshot: CpuDiagnosticsSnapshot? = null,
    val isSamplingCpu: Boolean = false,
    val cpuHistory: List<Pair<Long, Int>> = emptyList(),
    val crashes: List<CrashEntry> = emptyList(),
    val traffic: List<AppTrafficStat> = emptyList(),
    val systemLogger: SystemLoggerState = SystemLoggerState(),

    // Auto-update UI
    val showUpdateDialog: Boolean = false,

    // Private crash/log reporting
    val pendingCrashText: String? = null,
    val isUploadingLogs: Boolean = false,
) {
    val yandexApp: AppEntry? get() = allApps.firstOrNull { it.isPinnedYandex }
    val installedApps: List<AppEntry> get() = allApps.filter { it.isInstalled }
    val speedCount: Int get() = installedApps.count { it.dexoptInfo.status == DexoptStatus.SPEED }
    val driftCount: Int get() = installedApps.count { it.needsReoptimization }
    val frozenCount: Int get() = installedApps.count { it.isFrozen }
    val filteredApps: List<AppEntry>
        get() {
            val q = searchQuery.trim().lowercase()
            return allApps.filter { entry ->
                if (entry.isPinnedYandex && q.isEmpty() && selectedFilter == AppFilter.ALL) {
                    false
                } else {
                    val matchQ = q.isEmpty() ||
                        entry.appName.lowercase().contains(q) ||
                        entry.packageName.lowercase().contains(q)
                    val matchF = when (selectedFilter) {
                        AppFilter.ALL -> true
                        AppFilter.BOOSTED -> entry.dexoptInfo.status == DexoptStatus.SPEED ||
                            entry.dexoptInfo.status == DexoptStatus.SPEED_PROFILE
                        AppFilter.DRIFT -> entry.needsReoptimization
                        AppFilter.STANDARD -> entry.isInstalled &&
                            entry.dexoptInfo.status != DexoptStatus.SPEED &&
                            entry.dexoptInfo.status != DexoptStatus.SPEED_PROFILE
                        AppFilter.FROZEN -> entry.isFrozen
                    }
                    matchQ && matchF
                }
            }
        }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MonjaroBoostApp
    private val settingsStore = app.settingsStore
    private val shellManager = app.shellManager
    private val repository = app.appRepository
    private val ramManager = app.ramAndCleanupManager
    private val storageManager = app.storageAndApkManager
    private val diagnosticsManager = app.diagnosticsManager
    private val updateManager = app.updateManager
    private val privateLogUploader = app.privateLogUploader

    val connectionState: StateFlow<ConnectionState> = shellManager.connectionState
    val jobState: StateFlow<OptimizationJobState> = OptimizationService.jobState
    val logs: StateFlow<List<CommandLogEntry>> = shellManager.logs
    val updateState: StateFlow<UpdatePhase> = updateManager.state

    private val _state = MutableStateFlow(AppUiState(settings = readSettings()))
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    private var lastCompletionToken = 0L

    init {
        initialize()
        observeJobCompletion()
        observePackageUpdates()
    }

    private fun initialize() {
        viewModelScope.launch {
            _state.update { it.copy(isLoadingApps = true, dataStorage = ramManager.readDataStorage()) }
            val localApps = repository.loadApps(queryDexopt = false)
            val ram = ramManager.readRam()
            val apks = storageManager.listSavedApks()
            val pendingCrash = CrashReporter.readPendingCrash(app)
            _state.update {
                it.copy(
                    allApps = localApps,
                    ram = ram,
                    savedApks = apks,
                    pendingCrashText = pendingCrash,
                    isLoadingApps = false,
                )
            }

            if (pendingCrash != null &&
                settingsStore.autoUploadCrashes &&
                privateLogUploader.hasToken()
            ) {
                launch {
                    val body = privateLogUploader.collectFullDiagnosticsBody(pendingCrash)
                    val res = privateLogUploader.uploadPrivateIssue(
                        title = "Auto-crash v${com.monjaro.accelerator.BuildConfig.VERSION_NAME}",
                        body = body,
                        labels = listOf("crash", "auto"),
                    )
                    if (res.isSuccess) {
                        CrashReporter.clearPendingCrash(app)
                        _state.update { it.copy(pendingCrashText = null) }
                    }
                }
            }

            val conn = shellManager.connect(_state.value.settings.preferredBackend)
            if (conn.isConnected) {
                refreshAll(reconnectIfNeeded = false)
            }

            if (settingsStore.autoCheckUpdates) {
                launch {
                    delay(3_000L)
                    updateManager.checkForUpdates(
                        silent = true,
                        skippedTag = settingsStore.skippedUpdateTag,
                    )
                }
            }
        }
    }

    private fun observeJobCompletion() {
        viewModelScope.launch {
            OptimizationService.jobState.collectLatest { job ->
                if (job.completionToken > lastCompletionToken) {
                    lastCompletionToken = job.completionToken
                    job.statusMessage?.let { msg ->
                        showFeedback(msg, job.lastCompletedSuccess == false)
                    }
                    refreshAppsAndMetrics()
                }
            }
        }
    }

    private fun observePackageUpdates() {
        viewModelScope.launch {
            PackageUpdateReceiver.updatedPackages.collectLatest { pkg ->
                val wasTracked = settingsStore.getRecords().containsKey(pkg)
                refreshAppsAndMetrics()
                if (wasTracked) {
                    showFeedback("Пакет $pkg обновился — требуется повторное ускорение", true)
                }
            }
        }
    }

    fun selectTab(tab: MainTab) {
        _state.update { it.copy(activeTab = tab) }
        when (tab) {
            MainTab.OVERVIEW -> viewModelScope.launch {
                val ram = ramManager.readRam()
                val storage = ramManager.readDataStorage()
                val logger = diagnosticsManager.checkSystemLogger()
                _state.update { it.copy(ram = ram, dataStorage = storage, systemLogger = logger) }
            }
            MainTab.STORAGE -> {
                if (_state.value.storageSubTab == StorageSubTab.FOLDERS && _state.value.folderItems.isEmpty()) {
                    loadFolder(_state.value.currentFolderPath)
                }
                if (_state.value.storageSubTab == StorageSubTab.APKS) {
                    refreshSavedApks()
                }
                if (_state.value.storageHealth.rawProbe.isBlank() && connectionState.value.isConnected) {
                    refreshStorageHealth()
                }
            }
            MainTab.DIAGNOSTICS -> {
                when (_state.value.diagnosticsSubTab) {
                    DiagnosticsSubTab.CPU -> sampleCpu()
                    DiagnosticsSubTab.CRASHES -> loadCrashes()
                    DiagnosticsSubTab.TRAFFIC -> loadTraffic()
                    DiagnosticsSubTab.SYSLOG -> refreshSystemLogger()
                    DiagnosticsSubTab.TERMINAL -> Unit
                }
            }
            else -> Unit
        }
    }

    fun setThemePreference(preference: ThemePreference) {
        settingsStore.themePreference = preference
        _state.update { it.copy(settings = readSettings()) }
    }

    fun setSearchQuery(q: String) {
        _state.update { it.copy(searchQuery = q) }
    }

    fun setFilter(filter: AppFilter) {
        _state.update { it.copy(selectedFilter = filter) }
    }

    fun dismissFeedback() {
        _state.update { it.copy(feedbackBanner = null) }
    }

    fun refreshAll(reconnectIfNeeded: Boolean = true) {
        viewModelScope.launch {
            _state.update { it.copy(isLoadingApps = true) }
            if (reconnectIfNeeded && !connectionState.value.isConnected) {
                shellManager.connect(_state.value.settings.preferredBackend)
            }
            val apps = repository.loadApps(queryDexopt = connectionState.value.isConnected)
            val ram = ramManager.readRam()
            val storage = ramManager.readDataStorage()
            val apks = storageManager.listSavedApks()
            val logger = if (connectionState.value.isConnected) diagnosticsManager.checkSystemLogger() else _state.value.systemLogger
            val health = if (connectionState.value.isConnected) storageManager.readStorageHealth() else _state.value.storageHealth

            _state.update {
                it.copy(
                    allApps = apps,
                    ram = ram,
                    dataStorage = storage,
                    savedApks = apks,
                    systemLogger = logger,
                    storageHealth = health,
                    isLoadingApps = false,
                )
            }
        }
    }

    private fun refreshAppsAndMetrics() {
        viewModelScope.launch {
            val apps = repository.loadApps(queryDexopt = connectionState.value.isConnected)
            val ram = ramManager.readRam()
            val storage = ramManager.readDataStorage()
            _state.update { it.copy(allApps = apps, ram = ram, dataStorage = storage) }
        }
    }

    // --- AOT Boost Actions ---
    fun optimizeApp(entry: AppEntry, mode: CompileMode = _state.value.settings.compileMode) {
        if (!entry.isInstalled || entry.isSystemApp) {
            showFeedback("Системные приложения защищены от изменений", true)
            return
        }
        if (!requireConnected()) return
        OptimizationService.enqueueOptimize(
            context = getApplication(),
            items = listOf(entry.packageName to entry.appName),
            mode = mode,
        )
    }

    fun reoptimizeAllDrifted() {
        val drifted = _state.value.allApps.filter { it.isInstalled && !it.isSystemApp && it.needsReoptimization }
        if (drifted.isEmpty()) return
        if (!requireConnected()) return
        OptimizationService.enqueueOptimize(
            context = getApplication(),
            items = drifted.map { it.packageName to it.appName },
            mode = _state.value.settings.compileMode,
        )
    }

    fun resetApp(entry: AppEntry) {
        if (!entry.isInstalled || entry.isSystemApp) return
        if (!requireConnected()) return
        OptimizationService.enqueueReset(getApplication(), entry.packageName, entry.appName)
    }

    fun forceStopApp(entry: AppEntry) {
        if (!entry.isInstalled || entry.isSystemApp) return
        if (!requireConnected()) return
        OptimizationService.enqueueForceStop(getApplication(), entry.packageName, entry.appName)
    }

    fun launchApp(entry: AppEntry) {
        val ok = repository.launchApp(entry.packageName)
        if (!ok) {
            Toast.makeText(getApplication(), "Не удалось открыть ${entry.appName}", Toast.LENGTH_SHORT).show()
        }
    }

    fun measureLaunch(entry: AppEntry) {
        if (!entry.isInstalled || !requireConnected()) return
        viewModelScope.launch {
            showFeedback("Замер холодного запуска ${entry.appName}...", false)
            val res = diagnosticsManager.measureAppLaunch(entry.packageName)
            res.onSuccess { ms ->
                showFeedback("${entry.appName}: запуск за $ms мс", false)
                refreshAppsAndMetrics()
            }.onFailure { err ->
                showFeedback(err.message ?: "Ошибка замера", true)
            }
        }
    }

    fun toggleFreeze(entry: AppEntry) {
        if (!entry.isInstalled || !requireConnected()) return
        viewModelScope.launch {
            val targetFreeze = !entry.isFrozen
            val res = ramManager.toggleFreeze(entry.packageName, targetFreeze)
            res.onSuccess { msg ->
                showFeedback(msg, false)
                refreshAppsAndMetrics()
            }.onFailure { err ->
                showFeedback(err.message ?: "Не удалось изменить состояние", true)
            }
        }
    }

    fun toggleWhitelist(packageName: String) {
        val added = settingsStore.toggleWhitelist(packageName)
        _state.update {
            it.copy(
                settings = readSettings(),
                allApps = it.allApps.map { app ->
                    if (app.packageName == packageName) app.copy(isWhitelisted = added) else app
                },
            )
        }
        showFeedback(
            if (added) "Добавлено в белый список: $packageName" else "Убрано из белого списка: $packageName",
            false,
        )
    }

    // --- RAM & Cleanup ---
    fun runRamBoost() {
        viewModelScope.launch {
            _state.update { it.copy(isCleaning = true) }
            val report = ramManager.boostRam(_state.value.allApps, _state.value.settings.whitelist)
            val ram = ramManager.readRam()
            _state.update {
                it.copy(
                    isCleaning = false,
                    lastBoostReport = report,
                    ram = ram,
                )
            }
            val freed = SystemParsers.formatBytes(report.freedBytes)
            showFeedback("Остановлено: ${report.stoppedCount} • Освобождено: $freed • Занято (пропущено): ${report.skippedBusyCount}", false)
        }
    }

    fun runCacheClear() {
        viewModelScope.launch {
            _state.update { it.copy(isCleaning = true) }
            val report = ramManager.clearUserCaches(_state.value.allApps, _state.value.settings.whitelist)
            val storage = ramManager.readDataStorage()
            _state.update {
                it.copy(
                    isCleaning = false,
                    lastCacheReport = report,
                    dataStorage = storage,
                )
            }
            val freed = SystemParsers.formatBytes(report.freedBytes)
            showFeedback("${report.message} • Освобождено: $freed", false)
        }
    }

    fun scanJunk() {
        viewModelScope.launch {
            _state.update { it.copy(isScanningJunk = true) }
            val installed = repository.getAllInstalledPackageNames()
            val items = ramManager.scanJunk(installed)
            _state.update { it.copy(junkItems = items, isScanningJunk = false) }
            if (items.isEmpty()) {
                showFeedback("Мусорные файлы не найдены", false)
            }
        }
    }

    fun toggleJunkSelection(path: String) {
        _state.update { s ->
            s.copy(
                junkItems = s.junkItems.map { item ->
                    if (item.path == path) item.copy(selected = !item.selected) else item
                }
            )
        }
    }

    fun deleteSelectedJunk() {
        val selected = _state.value.junkItems.filter { it.selected }
        if (selected.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(isCleaning = true) }
            val (count, freed) = ramManager.deleteJunkItems(selected)
            val installed = repository.getAllInstalledPackageNames()
            val remaining = ramManager.scanJunk(installed)
            _state.update {
                it.copy(
                    isCleaning = false,
                    junkItems = remaining,
                    dataStorage = ramManager.readDataStorage(),
                )
            }
            showFeedback("Удалено объектов: $count • Освобождено: ${SystemParsers.formatBytes(freed)}", false)
        }
    }

    // --- Storage & APK ---
    fun selectStorageSubTab(tab: StorageSubTab) {
        _state.update { it.copy(storageSubTab = tab) }
        when (tab) {
            StorageSubTab.FOLDERS -> loadFolder(_state.value.currentFolderPath)
            StorageSubTab.APKS -> refreshSavedApks()
            StorageSubTab.APPS -> Unit
        }
    }

    fun refreshStorageHealth() {
        viewModelScope.launch {
            val health = storageManager.readStorageHealth()
            _state.update { it.copy(storageHealth = health, dataStorage = ramManager.readDataStorage()) }
        }
    }

    fun runFstrim() {
        if (!requireConnected()) return
        viewModelScope.launch {
            _state.update { it.copy(isRunningMaintenance = true) }
            val res = storageManager.runFstrim()
            res.onSuccess { lines ->
                _state.update { it.copy(trimLogLines = lines, isRunningMaintenance = false) }
                showFeedback(lines.lastOrNull() ?: "TRIM выполнен", false)
            }.onFailure { err ->
                _state.update { it.copy(isRunningMaintenance = false) }
                showFeedback("Ошибка TRIM: ${err.message}", true)
            }
        }
    }

    fun runSpeedTest() {
        viewModelScope.launch {
            _state.update { it.copy(isRunningMaintenance = true) }
            val candidates = _state.value.installedApps.mapNotNull {
                repository.getApplicationInfoSafe(it.packageName)?.sourceDir?.let { p -> java.io.File(p) }
            }
            val res = storageManager.runSpeedTest(candidates)
            res.onSuccess { sample ->
                _state.update { it.copy(speedTestResult = sample, isRunningMaintenance = false) }
                val readText = sample.readMbPerSec?.let { " • Чтение: $it МБ/с" } ?: ""
                showFeedback("Тест скорости — Запись: ${sample.writeMbPerSec} МБ/с$readText", false)
            }.onFailure { err ->
                _state.update { it.copy(isRunningMaintenance = false) }
                showFeedback("Ошибка теста скорости: ${err.message}", true)
            }
        }
    }

    fun loadFolder(path: String) {
        viewModelScope.launch {
            _state.update { it.copy(isLoadingFolders = true, currentFolderPath = path) }
            val items = storageManager.listFolders(path)
            _state.update { it.copy(folderItems = items, isLoadingFolders = false) }
        }
    }

    fun navigateFolderUp() {
        val root = Environment.getExternalStorageDirectory().canonicalPath
        val current = _state.value.currentFolderPath
        val parent = java.io.File(current).parentFile?.canonicalPath ?: root
        if (parent.startsWith(root) || parent == root) {
            loadFolder(parent)
        }
    }

    fun backupApk(entry: AppEntry) {
        viewModelScope.launch {
            val res = storageManager.backupApk(entry.packageName, entry.appName, entry.versionName)
            res.onSuccess { file ->
                refreshSavedApks()
                showFeedback("APK сохранён: ${file.name}", false)
            }.onFailure { err ->
                showFeedback("Не удалось сохранить APK: ${err.message}", true)
            }
        }
    }

    fun refreshSavedApks() {
        viewModelScope.launch {
            _state.update { it.copy(savedApks = storageManager.listSavedApks()) }
        }
    }

    fun installSavedApk(item: SavedApkItem) {
        if (!requireConnected()) return
        viewModelScope.launch {
            showFeedback("Установка ${item.name}...", false)
            val res = storageManager.installSavedApk(item)
            res.onSuccess { msg ->
                showFeedback(msg, false)
                refreshAppsAndMetrics()
            }.onFailure { err ->
                showFeedback(err.message ?: "Ошибка установки", true)
            }
        }
    }

    fun deleteSavedApk(item: SavedApkItem) {
        viewModelScope.launch {
            val ok = storageManager.deleteSavedApk(item)
            refreshSavedApks()
            showFeedback(if (ok) "Удалено: ${item.name}" else "Не удалось удалить файл", !ok)
        }
    }

    // --- Diagnostics ---
    fun selectDiagnosticsSubTab(tab: DiagnosticsSubTab) {
        _state.update { it.copy(diagnosticsSubTab = tab) }
        when (tab) {
            DiagnosticsSubTab.CPU -> sampleCpu()
            DiagnosticsSubTab.CRASHES -> loadCrashes()
            DiagnosticsSubTab.TRAFFIC -> loadTraffic()
            DiagnosticsSubTab.SYSLOG -> refreshSystemLogger()
            DiagnosticsSubTab.TERMINAL -> Unit
        }
    }


    fun sampleCpu() {
        if (!connectionState.value.isConnected || _state.value.isSamplingCpu) return
        _state.update { it.copy(isSamplingCpu = true) }
        viewModelScope.launch {
            try {
                val snap = diagnosticsManager.sampleCpu()
                val now = android.os.SystemClock.elapsedRealtime()
                _state.update {
                    val recent = it.cpuHistory.filter { p -> now - p.first <= 60_000L }
                    it.copy(cpuSnapshot = snap, cpuHistory = if (snap != null) recent + (now to snap.usage.totalPercent) else recent)
                }
            } finally {
                _state.update { it.copy(isSamplingCpu = false) }
            }
        }
    }


    fun loadCrashes() {
        viewModelScope.launch {
            val list = diagnosticsManager.readCrashes()
            _state.update { it.copy(crashes = list) }
        }
    }

    fun loadTraffic() {
        viewModelScope.launch {
            val list = diagnosticsManager.readTraffic(_state.value.allApps)
            _state.update { it.copy(traffic = list) }
        }
    }

    fun refreshSystemLogger() {
        viewModelScope.launch {
            val st = diagnosticsManager.checkSystemLogger()
            _state.update { it.copy(systemLogger = st) }
        }
    }

    fun setSystemLoggerEnabled(enabled: Boolean) {
        if (!requireConnected()) return
        viewModelScope.launch {
            val res = diagnosticsManager.setSystemLoggerEnabled(enabled)
            res.onSuccess { st ->
                _state.update { it.copy(systemLogger = st) }
                showFeedback(
                    if (enabled) "Запись логов logcat_sdcard включена" else "Запись логов logcat_sdcard остановлена",
                    false,
                )
            }.onFailure { err ->
                showFeedback("Ошибка управления logcat_sdcard: ${err.message}", true)
            }
        }
    }

    fun clearOldSystemLogs() {
        if (!requireConnected()) return
        viewModelScope.launch {
            val res = diagnosticsManager.clearOldSystemLogs()
            res.onSuccess { msg ->
                refreshSystemLogger()
                showFeedback(msg, false)
            }.onFailure { err ->
                showFeedback(err.message ?: "Ошибка очистки логов", true)
            }
        }
    }

    fun exportDiagnosticZip() {
        viewModelScope.launch {
            val res = diagnosticsManager.exportDiagnosticZip()
            res.onSuccess { file ->
                showFeedback("ZIP-отчёт сохранён: ${file.absolutePath}", false)
            }.onFailure { err ->
                showFeedback("Ошибка экспорта ZIP: ${err.message}", true)
            }
        }
    }

    fun clearLogs() {
        shellManager.clearLogs()
    }

    // --- Settings ---
    fun saveAndReconnect(
        backend: ShellBackendType,
        host: String,
        portText: String,
        compileMode: CompileMode,
        autoForceStop: Boolean,
        autoBoostOnBoot: Boolean,
    ) {
        val port = portText.trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: 5555
        val cleanHost = host.trim().ifBlank { "127.0.0.1" }

        settingsStore.preferredBackend = backend
        settingsStore.adbHost = cleanHost
        settingsStore.adbPort = port
        settingsStore.compileMode = compileMode
        settingsStore.autoForceStop = autoForceStop
        settingsStore.autoBoostOnBoot = autoBoostOnBoot
        _state.update { it.copy(settings = readSettings()) }

        viewModelScope.launch {
            val conn = shellManager.connect(backend)
            if (conn.isConnected) {
                showFeedback("Подключено: ${conn.activeBackend?.label} (${conn.identity ?: "OK"})", false)
                refreshAll(reconnectIfNeeded = false)
            } else {
                showFeedback(conn.error ?: "Не удалось подключиться", true)
            }
        }
    }

    fun backupSettingsToSdcard() {
        val res = settingsStore.backupToSdcard()
        res.onSuccess { file ->
            showFeedback("Настройки сохранены: ${file.absolutePath}", false)
        }.onFailure { err ->
            showFeedback("Ошибка сохранения: ${err.message}", true)
        }
    }

    fun restoreSettingsFromSdcard() {
        val res = settingsStore.restoreFromSdcard()
        res.onSuccess {
            _state.update { it.copy(settings = readSettings()) }
            showFeedback("Настройки восстановлены из ${SettingsStore.BACKUP_PATH}", false)
            refreshAppsAndMetrics()
        }.onFailure { err ->
            showFeedback("Ошибка восстановления: ${err.message}", true)
        }
    }

    fun requestShizukuPermission() {
        val sent = shellManager.shizukuExecutor.requestPermission()
        if (!sent) {
            showFeedback("Shizuku не запущен на этом устройстве", true)
        }
    }

    // --- Auto-Update ---
    fun checkForUpdatesManual() {
        viewModelScope.launch {
            val res = updateManager.checkForUpdates(silent = false, skippedTag = null)
            when (res) {
                is UpdatePhase.Available -> {
                    settingsStore.skippedUpdateTag = null
                    _state.update { it.copy(settings = readSettings(), showUpdateDialog = true) }
                }
                is UpdatePhase.UpToDate -> showFeedback("У вас установлена последняя версия", false)
                is UpdatePhase.Error -> showFeedback(res.message, true)
                else -> Unit
            }
        }
    }

    fun openUpdateDialog() {
        _state.update { it.copy(showUpdateDialog = true) }
    }

    fun closeUpdateDialog() {
        _state.update { it.copy(showUpdateDialog = false) }
    }

    fun startUpdateInstall() {
        val phase = updateManager.state.value
        val release = when (phase) {
            is UpdatePhase.Available -> phase.release
            is UpdatePhase.Error -> phase.release
            else -> null
        } ?: return
        viewModelScope.launch {
            updateManager.downloadAndInstall(release)
        }
    }

    fun skipUpdate(tag: String) {
        settingsStore.skippedUpdateTag = tag
        _state.update { it.copy(settings = readSettings(), showUpdateDialog = false) }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        settingsStore.autoCheckUpdates = enabled
        _state.update { it.copy(settings = readSettings()) }
    }

    // --- Private GitHub Log Reporting ---
    fun uploadLogsToPrivateGitHub(includeCrash: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(isUploadingLogs = true) }
            val crash = if (includeCrash) _state.value.pendingCrashText ?: CrashReporter.readPendingCrash(app) else null
            val body = privateLogUploader.collectFullDiagnosticsBody(crash)
            val title = if (crash != null) {
                "Crash report v${com.monjaro.accelerator.BuildConfig.VERSION_NAME}"
            } else {
                "Diagnostic log v${com.monjaro.accelerator.BuildConfig.VERSION_NAME}"
            }
            val labels = if (crash != null) listOf("crash") else listOf("diagnostics")
            val res = privateLogUploader.uploadPrivateIssue(
                title = title,
                body = body,
                labels = labels,
            )
            _state.update { it.copy(isUploadingLogs = false) }
            res.onSuccess { msg ->
                if (crash != null) {
                    CrashReporter.clearPendingCrash(app)
                    _state.update { it.copy(pendingCrashText = null) }
                }
                showFeedback(msg, false)
            }.onFailure { err ->
                showFeedback(err.message ?: "Не удалось отправить логи", true)
            }
        }
    }

    fun dismissPendingCrash() {
        CrashReporter.clearPendingCrash(app)
        _state.update { it.copy(pendingCrashText = null) }
    }

    fun saveDiagnosticToken(value: String) {
        viewModelScope.launch {
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { privateLogUploader.saveToken(value) }
            _state.update { it.copy(settings = readSettings()) }
            showFeedback(if (ok) "Ключ диагностики сохранён на устройстве" else "Не удалось сохранить ключ. Проверьте формат токена и хранилище Android.", !ok)
        }
    }

    fun clearDiagnosticToken() {
        viewModelScope.launch {
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { privateLogUploader.clearToken() }
            _state.update { it.copy(settings = readSettings()) }
            showFeedback(if (ok) "Ключ диагностики удалён" else "Не удалось удалить ключ", !ok)
        }
    }

    fun setAutoUploadCrashes(enabled: Boolean) {
        settingsStore.autoUploadCrashes = enabled
        _state.update { it.copy(settings = readSettings()) }
    }

    fun onShizukuPermissionChanged(granted: Boolean) {
        shellManager.refreshShizukuFlags()
        if (granted) {
            viewModelScope.launch {
                val conn = shellManager.connect(ShellBackendType.SHIZUKU)
                if (conn.isConnected) refreshAll(reconnectIfNeeded = false)
            }
        }
    }

    suspend fun loadIcon(packageName: String): ImageBitmap? = repository.loadIcon(packageName)

    private fun requireConnected(): Boolean {
        if (connectionState.value.isConnected) return true
        showFeedback("Сначала подключите Local ADB, Root или Shizuku в разделе «Настройки»", true)
        _state.update { it.copy(activeTab = MainTab.SETTINGS) }
        return false
    }

    private fun showFeedback(message: String, isError: Boolean) {
        _state.update { it.copy(feedbackBanner = message, feedbackIsError = isError) }
    }

    private fun readSettings(): SettingsUiState = SettingsUiState(
        preferredBackend = settingsStore.preferredBackend,
        adbHost = settingsStore.adbHost,
        adbPort = settingsStore.adbPort,
        compileMode = settingsStore.compileMode,
        autoForceStop = settingsStore.autoForceStop,
        autoBoostOnBoot = settingsStore.autoBoostOnBoot,
        autoCheckUpdates = settingsStore.autoCheckUpdates,
        skippedUpdateTag = settingsStore.skippedUpdateTag,
        autoUploadCrashes = settingsStore.autoUploadCrashes,
        diagnosticTokenConfigured = privateLogUploader.hasToken(),
        themePreference = settingsStore.themePreference,
        whitelist = settingsStore.whitelist,
    )
}
