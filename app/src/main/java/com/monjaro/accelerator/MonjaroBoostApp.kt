package com.monjaro.accelerator

import android.app.Application
import com.monjaro.accelerator.core.AppRepository
import com.monjaro.accelerator.core.SettingsStore
import com.monjaro.accelerator.diag.CrashReporter
import com.monjaro.accelerator.diag.PrivateLogUploader
import com.monjaro.accelerator.domain.DiagnosticsManager
import com.monjaro.accelerator.domain.RamAndCleanupManager
import com.monjaro.accelerator.domain.StorageAndApkManager
import com.monjaro.accelerator.shell.ShellManager
import com.monjaro.accelerator.update.UpdateManager

class MonjaroBoostApp : Application() {
    lateinit var settingsStore: SettingsStore
        private set

    lateinit var shellManager: ShellManager
        private set

    lateinit var appRepository: AppRepository
        private set

    lateinit var ramAndCleanupManager: RamAndCleanupManager
        private set

    lateinit var storageAndApkManager: StorageAndApkManager
        private set

    lateinit var diagnosticsManager: DiagnosticsManager
        private set

    lateinit var updateManager: UpdateManager
        private set

    lateinit var privateLogUploader: PrivateLogUploader
        private set

    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
        settingsStore = SettingsStore(this)
        shellManager = ShellManager(this, settingsStore)
        appRepository = AppRepository(this, settingsStore, shellManager)
        ramAndCleanupManager = RamAndCleanupManager(this, appRepository, shellManager)
        storageAndApkManager = StorageAndApkManager(this, appRepository, shellManager)
        diagnosticsManager = DiagnosticsManager(this, appRepository, settingsStore, shellManager)
        updateManager = UpdateManager(this, shellManager)
        privateLogUploader = PrivateLogUploader(this, shellManager)
    }
}
