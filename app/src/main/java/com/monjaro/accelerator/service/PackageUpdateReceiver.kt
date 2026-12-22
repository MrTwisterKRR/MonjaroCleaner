package com.monjaro.accelerator.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class PackageUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_PACKAGE_REPLACED) {
            val packageName = intent.data?.schemeSpecificPart ?: return
            _updatedPackages.tryEmit(packageName)
        }
    }

    companion object {
        private val _updatedPackages = MutableSharedFlow<String>(extraBufferCapacity = 16)
        val updatedPackages: SharedFlow<String> = _updatedPackages.asSharedFlow()
    }
}
