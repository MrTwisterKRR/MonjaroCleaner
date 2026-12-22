package com.monjaro.accelerator.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.monjaro.accelerator.MonjaroBoostApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class BootAutoBoostReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext as? MonjaroBoostApp ?: return
        val store = app.settingsStore
        if (!store.autoBoostOnBoot) return

        val now = System.currentTimeMillis()
        val last = store.lastBootBoostMillis
        // 10-minute cooldown prevents back-to-back boosts on quick restarts
        if (last in 1..now && (now - last) < 10 * 60 * 1000L) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // Allow the head unit to settle after boot before releasing background RAM
                delay(45_000L)
                app.shellManager.connect(store.preferredBackend)
                val apps = app.appRepository.loadApps(queryDexopt = false)
                app.ramAndCleanupManager.boostRam(apps, store.whitelist)
                store.lastBootBoostMillis = System.currentTimeMillis()
            } catch (_: Exception) {
            } finally {
                pendingResult.finish()
            }
        }
    }
}
