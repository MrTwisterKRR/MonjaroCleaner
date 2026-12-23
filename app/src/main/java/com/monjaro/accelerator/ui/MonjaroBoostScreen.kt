package com.monjaro.accelerator.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.monjaro.accelerator.BuildConfig
import com.monjaro.accelerator.ui.components.ActiveJobStrip
import com.monjaro.accelerator.ui.components.MonjaroTopBar
import com.monjaro.accelerator.ui.components.StorePrimaryButton
import com.monjaro.accelerator.ui.components.StoreSecondaryButton
import com.monjaro.accelerator.ui.components.UpdateBanner
import com.monjaro.accelerator.ui.components.UpdateDialog
import com.monjaro.accelerator.ui.tabs.BoostTab
import com.monjaro.accelerator.ui.tabs.CleanupTab
import com.monjaro.accelerator.ui.tabs.DiagnosticsTab
import com.monjaro.accelerator.ui.tabs.OverviewTab
import com.monjaro.accelerator.ui.tabs.SettingsTab
import com.monjaro.accelerator.ui.tabs.StorageTab
import com.monjaro.accelerator.ui.theme.MonjaroTheme
import com.monjaro.accelerator.update.UpdatePhase

@Composable
fun MonjaroBoostScreen(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val connection by viewModel.connectionState.collectAsStateWithLifecycle()
    val jobState by viewModel.jobState.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val p = MonjaroTheme.palette

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg),
    ) {
        MonjaroTopBar(
            activeTab = state.activeTab,
            onSelectTab = viewModel::selectTab,
            connection = connection,
            themePreference = state.settings.themePreference,
            onSelectTheme = viewModel::setThemePreference,
            isLoading = state.isLoadingApps,
            onOpenSettings = { viewModel.selectTab(MainTab.SETTINGS) },
            onRefresh = { viewModel.refreshAll(reconnectIfNeeded = true) },
        )

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val isWide = maxWidth >= 700.dp
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                AnimatedVisibility(visible = jobState.isRunning) {
                    ActiveJobStrip(jobState = jobState)
                }

                val availableRelease = (updateState as? UpdatePhase.Available)?.release
                val showBanner = availableRelease != null &&
                    !availableRelease.tagName.equals(state.settings.skippedUpdateTag, ignoreCase = true)
                AnimatedVisibility(visible = showBanner) {
                    availableRelease?.let { release ->
                        UpdateBanner(
                            release = release,
                            onOpen = viewModel::openUpdateDialog,
                            onLater = { viewModel.skipUpdate(release.tagName) },
                        )
                    }
                }

                AnimatedVisibility(visible = state.pendingCrashText != null) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = p.panel,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, p.dangerBorder),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Обнаружен сбой прошлого запуска",
                                    color = p.danger,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Отчёт сохранён локально. Можно отправить разработчику.",
                                    color = p.textDim,
                                    fontSize = 14.sp,
                                )
                            }
                            StoreSecondaryButton(
                                text = "Скрыть",
                                onClick = viewModel::dismissPendingCrash,
                            )
                            StorePrimaryButton(
                                text = if (state.isUploadingLogs) "Отправка..." else "Отправить",
                                enabled = !state.isUploadingLogs,
                                onClick = { viewModel.uploadLogsToPrivateGitHub(includeCrash = true) },
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = state.feedbackBanner != null) {
                    val isErr = state.feedbackIsError
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = if (isErr) p.dangerBg else p.successBg,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (isErr) p.dangerBorder else p.successBorder),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = state.feedbackBanner.orEmpty(),
                                color = if (isErr) p.danger else p.success,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = viewModel::dismissFeedback, modifier = Modifier.size(34.dp)) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Скрыть",
                                    tint = if (isErr) p.danger else p.success,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                when (state.activeTab) {
                    MainTab.OVERVIEW -> OverviewTab(
                        state = state,
                        connection = connection,
                        isWide = isWide,
                        isBusy = jobState.isRunning,
                        viewModel = viewModel,
                    )
                    MainTab.BOOST -> BoostTab(
                        state = state,
                        isWide = isWide,
                        isBusy = jobState.isRunning,
                        viewModel = viewModel,
                    )
                    MainTab.CLEANUP -> CleanupTab(
                        state = state,
                        isWide = isWide,
                        viewModel = viewModel,
                    )
                    MainTab.STORAGE -> StorageTab(
                        state = state,
                        isWide = isWide,
                        viewModel = viewModel,
                    )
                    MainTab.DIAGNOSTICS -> DiagnosticsTab(
                        state = state,
                        logs = logs,
                        connection = connection,
                        viewModel = viewModel,
                    )
                    MainTab.SETTINGS -> SettingsTab(
                        state = state,
                        connection = connection,
                        updateState = updateState,
                        viewModel = viewModel,
                    )
                }

                Text(
                    text = "MonjaroCleaner v${BuildConfig.VERSION_NAME} · Geely Monjaro (Local ADB / Root / Shizuku)",
                    color = p.textFaint,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 6.dp, bottom = 10.dp),
                )
            }
        }
    }

    if (state.showUpdateDialog) {
        UpdateDialog(
            phase = updateState,
            isSilentChannelConnected = connection.isConnected,
            onInstall = viewModel::startUpdateInstall,
            onSkip = viewModel::skipUpdate,
            onDismiss = viewModel::closeUpdateDialog,
        )
    }
}
