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
import androidx.compose.foundation.layout.widthIn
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
import com.monjaro.accelerator.ui.components.ActiveJobStrip
import com.monjaro.accelerator.ui.components.MonjaroTopBar
import com.monjaro.accelerator.ui.tabs.BoostTab
import com.monjaro.accelerator.ui.tabs.CleanupTab
import com.monjaro.accelerator.ui.tabs.DiagnosticsTab
import com.monjaro.accelerator.ui.tabs.OverviewTab
import com.monjaro.accelerator.ui.tabs.SettingsTab
import com.monjaro.accelerator.ui.tabs.StorageTab
import com.monjaro.accelerator.ui.theme.MonjaroTheme

@Composable
fun MonjaroBoostScreen(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val connection by viewModel.connectionState.collectAsStateWithLifecycle()
    val jobState by viewModel.jobState.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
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
            contentAlignment = Alignment.TopCenter,
        ) {
            val isWide = maxWidth >= 820.dp
            Column(
                modifier = Modifier
                    .widthIn(max = 1200.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                AnimatedVisibility(visible = jobState.isRunning) {
                    ActiveJobStrip(jobState = jobState)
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
                                fontSize = 13.sp,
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
                        viewModel = viewModel,
                    )
                }

                Text(
                    text = "MonjaroCleaner v2.0.0 · Объединённый комбайн для Geely Monjaro (Local ADB / Root / Shizuku)",
                    color = p.textFaint,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                )
            }
        }
    }
}
