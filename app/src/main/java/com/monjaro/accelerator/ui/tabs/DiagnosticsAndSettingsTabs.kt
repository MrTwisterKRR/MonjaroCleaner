package com.monjaro.accelerator.ui.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monjaro.accelerator.core.CompileMode
import com.monjaro.accelerator.core.SystemParsers
import com.monjaro.accelerator.shell.CommandLogEntry
import com.monjaro.accelerator.shell.ConnectionState
import com.monjaro.accelerator.shell.ShellBackendType
import com.monjaro.accelerator.ui.AppUiState
import com.monjaro.accelerator.ui.DiagnosticsSubTab
import com.monjaro.accelerator.ui.MainViewModel
import com.monjaro.accelerator.ui.components.FilterPill
import com.monjaro.accelerator.ui.components.StoreCard
import com.monjaro.accelerator.ui.components.StorePrimaryButton
import com.monjaro.accelerator.ui.components.StoreSecondaryButton
import com.monjaro.accelerator.ui.components.StoreTag
import com.monjaro.accelerator.ui.theme.MonjaroTheme
import com.monjaro.accelerator.ui.theme.ThemePreference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DiagnosticsTab(
    state: AppUiState,
    logs: List<CommandLogEntry>,
    connection: ConnectionState,
    viewModel: MainViewModel,
) {
    val p = MonjaroTheme.palette
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Диагностика ГУ", color = p.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            StoreSecondaryButton(
                text = "Экспорт отчёта ZIP",
                onClick = viewModel::exportDiagnosticZip,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DiagnosticsSubTab.entries.forEach { tab ->
                FilterPill(
                    label = if (tab == DiagnosticsSubTab.TERMINAL) "${tab.label} (${logs.size})" else tab.label,
                    selected = state.diagnosticsSubTab == tab,
                    onClick = { viewModel.selectDiagnosticsSubTab(tab) },
                )
            }
        }

        when (state.diagnosticsSubTab) {
            DiagnosticsSubTab.CPU -> {
                StoreCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("Загрузка процессора (по ядрам)", color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = state.cpuSnapshot?.let { "Общая нагрузка: ${it.usage.totalPercent}%" } ?: "Нажмите «Замерить CPU»",
                                color = p.textDim,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                        StorePrimaryButton(
                            text = if (state.isSamplingCpu) "Замер..." else "Замерить CPU",
                            enabled = connection.isConnected && !state.isSamplingCpu,
                            onClick = viewModel::sampleCpu,
                        )
                    }

                    state.cpuSnapshot?.let { snap ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            snap.usage.corePercents.chunked(4).forEachIndexed { rowIdx, cores ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    cores.forEachIndexed { colIdx, pct ->
                                        val coreNum = rowIdx * 4 + colIdx
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(p.input)
                                                .border(1.dp, p.border, RoundedCornerShape(8.dp))
                                                .padding(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
                                                Text("CPU$coreNum", color = p.textFaint, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                                Text("$pct%", color = p.text, fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                                            }
                                            LinearProgressIndicator(
                                                progress = { pct / 100f },
                                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                                color = if (pct >= 70) p.danger else if (pct >= 40) p.warning else p.success,
                                                trackColor = p.hover,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (snap.topProcesses.isNotEmpty()) {
                            Text("Топ процессов", color = p.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                snap.topProcesses.forEach { proc ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(p.input)
                                            .padding(horizontal = 10.dp, vertical = 7.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(proc.name, color = p.text, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            text = "${proc.cpuPercent}% · ${SystemParsers.formatBytes(proc.rssBytes)}",
                                            color = p.textDim,
                                            fontSize = 12.sp,
                                            fontFamily = FontFamily.Monospace,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            DiagnosticsSubTab.CRASHES -> {
                StoreCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Сбои и ошибки (logcat crash)", color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        StoreSecondaryButton("Обновить", onClick = viewModel::loadCrashes)
                    }
                    if (state.crashes.isEmpty()) {
                        Text("Критических сбоев в буфере не обнаружено.", color = p.textFaint, fontSize = 13.sp)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.crashes.forEach { crash ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(p.input)
                                        .border(1.dp, p.dangerBorder, RoundedCornerShape(8.dp))
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Text("${crash.timestamp} · ${crash.process}", color = p.danger, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                                    Text(crash.summary, color = p.textDim, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                }
                            }
                        }
                    }
                }
            }

            DiagnosticsSubTab.TRAFFIC -> {
                StoreCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Сетевой трафик приложений (с запуска ГУ)", color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        StoreSecondaryButton("Обновить", onClick = viewModel::loadTraffic)
                    }
                    if (state.traffic.isEmpty()) {
                        Text("Нет данных о трафике сторонних приложений.", color = p.textFaint, fontSize = 13.sp)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            state.traffic.forEach { t ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(p.input)
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(t.appName, color = p.text, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "↓ ${SystemParsers.formatBytes(t.rxBytes)}  ↑ ${SystemParsers.formatBytes(t.txBytes)}",
                                        color = p.textDim,
                                        fontSize = 12.sp,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            DiagnosticsSubTab.SYSLOG -> {
                StoreCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Системный журнал прошивки (logcat_sdcard)", color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "На Geely Monjaro служба logcat_sdcard непрерывно пишет ~1 ГБ по кругу в /data/log. Перед визитом к дилеру рекомендуется снова включить.",
                        color = p.textDim,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StoreTag(
                            text = "Служба: ${state.systemLogger.serviceStatus}",
                            textColor = if (state.systemLogger.isRunning) p.warning else p.success,
                            bgColor = if (state.systemLogger.isRunning) p.warningBg else p.successBg,
                        )
                        StoreTag("/data/log: ${state.systemLogger.logFolderSizeText}")
                        StoreTag("Файлов: ${state.systemLogger.fileCount}")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StoreSecondaryButton("Проверить", onClick = viewModel::refreshSystemLogger)
                        if (state.systemLogger.isRunning) {
                            StorePrimaryButton(
                                text = "Остановить запись",
                                containerColor = p.warning,
                                contentColor = Color(0xFF1F1400),
                                onClick = { viewModel.setSystemLoggerEnabled(false) },
                            )
                        } else {
                            StorePrimaryButton(
                                text = "Включить запись",
                                onClick = { viewModel.setSystemLoggerEnabled(true) },
                            )
                        }
                        StoreSecondaryButton(
                            text = "Удалить старые логи",
                            textColor = p.danger,
                            borderColor = p.dangerBorder,
                            onClick = viewModel::clearOldSystemLogs,
                        )
                    }
                }
            }

            DiagnosticsSubTab.TERMINAL -> {
                StoreCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Журнал команд ADB / Root / Shizuku (${logs.size})", color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        StoreSecondaryButton("Очистить", onClick = viewModel::clearLogs)
                    }
                    if (logs.isEmpty()) {
                        Text("Команды ещё не выполнялись.", color = p.textFaint, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            logs.forEach { entry ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(p.input)
                                        .border(1.dp, p.border, RoundedCornerShape(8.dp))
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = "${fmt.format(Date(entry.timestampMillis))} · ${entry.backend.label}",
                                            color = p.textFaint,
                                            fontSize = 11.sp,
                                            fontFamily = FontFamily.Monospace,
                                        )
                                        Text(
                                            text = "exit=${entry.exitCode} · ${entry.durationMs}ms",
                                            color = if (entry.exitCode == 0) p.success else p.danger,
                                            fontSize = 11.sp,
                                            fontFamily = FontFamily.Monospace,
                                        )
                                    }
                                    Text("$ ${entry.command}", color = p.text, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                                    if (entry.output.isNotBlank()) {
                                        Text(entry.output, color = p.textDim, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsTab(
    state: AppUiState,
    connection: ConnectionState,
    viewModel: MainViewModel,
) {
    val p = MonjaroTheme.palette
    val s = state.settings

    var backend by remember(s) { mutableStateOf(s.preferredBackend) }
    var host by remember(s) { mutableStateOf(s.adbHost) }
    var port by remember(s) { mutableStateOf(s.adbPort.toString()) }
    var compileMode by remember(s) { mutableStateOf(s.compileMode) }
    var autoForceStop by remember(s) { mutableStateOf(s.autoForceStop) }
    var autoBoostOnBoot by remember(s) { mutableStateOf(s.autoBoostOnBoot) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Настройки", color = p.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)

        // Connection channel card
        StoreCard(modifier = Modifier.fillMaxWidth()) {
            Text("Канал выполнения системных команд", color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ShellBackendType.entries.forEach { b ->
                    FilterPill(
                        label = b.label,
                        selected = backend == b,
                        onClick = { backend = b },
                    )
                }
            }

            if (backend == ShellBackendType.AUTO || backend == ShellBackendType.LOCAL_ADB) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it },
                        label = { Text("ADB Host") },
                        singleLine = true,
                        modifier = Modifier.weight(1.6f),
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = p.accent,
                            unfocusedBorderColor = p.border,
                            focusedTextColor = p.text,
                            unfocusedTextColor = p.text,
                            focusedContainerColor = p.input,
                            unfocusedContainerColor = p.input,
                        ),
                    )
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it.filter { ch -> ch.isDigit() }.take(5) },
                        label = { Text("Порт") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(0.8f),
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = p.accent,
                            unfocusedBorderColor = p.border,
                            focusedTextColor = p.text,
                            unfocusedTextColor = p.text,
                            focusedContainerColor = p.input,
                            unfocusedContainerColor = p.input,
                        ),
                    )
                }
            }

            if (connection.shizukuAvailable && !connection.shizukuHasPermission) {
                StoreSecondaryButton(
                    text = "Запросить разрешение Shizuku",
                    onClick = viewModel::requestShizukuPermission,
                )
            }

            StoreTag(
                text = if (connection.isConnected) {
                    "Подключено: ${connection.activeBackend?.label} · ${connection.identity ?: "ok"}"
                } else {
                    "Нет связи${connection.error?.let { " — $it" } ?: ""}"
                },
                textColor = if (connection.isConnected) p.success else p.warning,
                bgColor = if (connection.isConnected) p.successBg else p.warningBg,
            )
            Text(
                text = "MonjaroCleaner работает по Local ADB (127.0.0.1:5555) без обязательного Shizuku, а также поддерживает Root (su) и Shizuku.",
                color = p.textFaint,
                fontSize = 12.sp,
            )
        }

        // Compile mode + Automation
        StoreCard(modifier = Modifier.fillMaxWidth()) {
            Text("AOT-компиляция и автоматизация", color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CompileMode.entries.forEach { mode ->
                    val active = compileMode == mode
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) p.hover else p.input)
                            .border(1.dp, if (active) p.accent else p.border, RoundedCornerShape(10.dp))
                            .clickable { compileMode = mode }
                            .padding(12.dp),
                    ) {
                        Text(mode.flag, color = if (active) p.text else p.textDim, fontSize = 14.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        Text(mode.description, color = p.textFaint, fontSize = 11.sp, lineHeight = 15.sp)
                    }
                }
            }

            SettingSwitchRow(
                title = "Автоматический am force-stop",
                subtitle = "Останавливать приложение сразу после компиляции",
                checked = autoForceStop,
                onCheckedChange = { autoForceStop = it },
            )
            SettingSwitchRow(
                title = "Автоускорение ОЗУ после включения ГУ",
                subtitle = "Через 45 секунд после загрузки (кулдаун 10 минут)",
                checked = autoBoostOnBoot,
                onCheckedChange = { autoBoostOnBoot = it },
            )

            StorePrimaryButton(
                text = "Сохранить настройки и проверить связь",
                onClick = {
                    viewModel.saveAndReconnect(backend, host, port, compileMode, autoForceStop, autoBoostOnBoot)
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // Theme + Backup
        StoreCard(modifier = Modifier.fillMaxWidth()) {
            Text("Тема оформления и резервная копия", color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemePreference.entries.forEach { pref ->
                    FilterPill(
                        label = pref.label,
                        selected = state.settings.themePreference == pref,
                        onClick = { viewModel.setThemePreference(pref) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StoreSecondaryButton("Сохранить настройки в /sdcard", onClick = viewModel::backupSettingsToSdcard)
                StoreSecondaryButton("Восстановить настройки", onClick = viewModel::restoreSettingsFromSdcard)
            }
            Text(
                text = "MonjaroCleaner v2.0.0 · Палитра в стиле MonjaroDev Store · Все системные приложения защищены.",
                color = p.textFaint,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val p = MonjaroTheme.palette
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = p.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = p.textFaint, fontSize = 12.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = p.onBtnPrimary,
                checkedTrackColor = p.btnPrimary,
            ),
        )
    }
}
