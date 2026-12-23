package com.monjaro.accelerator

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.monjaro.accelerator.shell.ShizukuShellExecutor
import com.monjaro.accelerator.ui.MainViewModel
import com.monjaro.accelerator.ui.MonjaroBoostScreen
import com.monjaro.accelerator.ui.theme.MonjaroBoostTheme
import com.monjaro.accelerator.ui.theme.MonjaroTheme
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional */ }

    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == ShizukuShellExecutor.REQUEST_CODE_SHIZUKU) {
            viewModel.onShizukuPermissionChanged(grantResult == PackageManager.PERMISSION_GRANTED)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { enableEdgeToEdge() }

        runCatching {
            Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            val uiState by viewModel.state.collectAsStateWithLifecycle()
            MonjaroBoostTheme(preference = uiState.settings.themePreference) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MonjaroTheme.palette.bg)
                        .safeDrawingPadding(),
                ) {
                    MonjaroBoostScreen(viewModel = viewModel)
                }
            }
        }
    }

    override fun onDestroy() {
        runCatching {
            Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        }
        super.onDestroy()
    }
}
