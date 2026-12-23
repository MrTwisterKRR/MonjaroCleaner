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
import com.monjaro.accelerator.BuildConfig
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
import com.monjaro.accelerator.update.UpdatePhase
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
            Text("Диагностика ГУ", color = p.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StoreSecondaryButton(
                    text = "Экспорт отчёта ZIP",
                    onClick = viewModel::exportDiagnosticZip,
                )
                StorePrimaryButton(
                    text = if (state.isUploadingLogs) "Отправка..." else "Отправить отчёт",
                    enabled = !state.isUploadingLogs,
                    onClick = { viewModel.uploadLogsToPrivateGitHub(includeCrash = true) },
                )
            }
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
                var filter by remember { mutableStateOf(0) }
                androidx.compose.runtime.LaunchedEffect(connection.isConnected) {
                    if (connection.isConnected) while (true) {
                        viewModel.sampleCpu()
                        kotlinx.coroutines.delay(3000L)
                    }
                }
                StoreCard(modifier = Modifier.fillMaxWidth()) {
                    val snap = state.cpuSnapshot
                    val pct = snap?.usage?.totalPercent ?: 0
                    val tone = if (pct >= 85) p.danger else if (pct >= 60) p.warning else p.success
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text("Процессор", color = p.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(if (snap == null) "—" else "$pct%", color = tone, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                                Column {
                                    Text(if (snap == null) "Нет измерения" else if (pct >= 85) "Высокая нагрузка" else if (pct >= 60) "Повышенная нагрузка" else "Нормальная нагрузка",
                                        color = p.text, fontSize = 15.sp)
                                    Text(if (snap == null) "Проверьте подключение" else "${snap.usage.corePercents.size} ядер • единая шкала 0–100%",
                                        color = p.textDim, fontSize = 13.sp)
                                }
                            }
                        }
                        StorePrimaryButton(text = if (state.isSamplingCpu) "Замер..." else "Обновить",
                            enabled = connection.isConnected && !state.isSamplingCpu, onClick = viewModel::sampleCpu)
                    }
                    if (snap != null) {
                        LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                            color = tone, trackColor = p.hover)
                        Text("История нагрузки · последние 60 секунд", color = p.textDim, fontSize = 13.sp)
                        val points = state.cpuHistory
                        val gridColor = p.border
                        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(70.dp)) {
                            for (v in listOf(0f, .5f, 1f)) {
                                val y = size.height * v
                                drawLine(gridColor, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), 1f)
                            }
                            if (points.size > 1) {
                                val end = points.last().first
                                points.zipWithNext().forEach { (a, b) ->
                                    val x1 = ((a.first - end + 60000L) / 60000f).coerceIn(0f, 1f) * size.width
                                    val x2 = ((b.first - end + 60000L) / 60000f).coerceIn(0f, 1f) * size.width
                                    val y1 = size.height * (1f - a.second / 100f)
                                    val y2 = size.height * (1f - b.second / 100f)
                                    drawLine(tone, androidx.compose.ui.geometry.Offset(x1, y1), androidx.compose.ui.geometry.Offset(x2, y2), 3f)
                                }
                            }
                        }
                        Text("Нагрузка отдельных ядер", color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        snap.usage.corePercents.chunked(4).forEachIndexed { ri, cores ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                cores.forEachIndexed { ci, used ->
                                    val c = if (used >= 85) p.danger else if (used >= 60) p.warning else p.success
                                    Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(p.input).padding(10.dp)) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("CPU${ri * 4 + ci}", color = p.textDim, fontSize = 13.sp)
                                            Text("$used%", color = c, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                        }
                                        LinearProgressIndicator(progress = { used / 100f },
                                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)), color = c, trackColor = p.hover)
                                    }
                                }
                            }
                        }
                        val unaccounted = (pct.toFloat() - snap.measuredProcessPercent).coerceAtLeast(0f)
                        Text(if (snap.measuredProcessCount == 0) "Список процессов недоступен: ограничения прошивки" else
                            "Учтено ${snap.measuredProcessCount} процессов • прочая/неучтённая нагрузка: ${String.format(java.util.Locale.US, "%.1f", unaccounted)}%",
                            color = p.textDim, fontSize = 13.sp)
                    }
                }
                state.cpuSnapshot?.let { snap ->
                    StoreCard(modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Кто нагружает ГУ", color = p.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("Все", "Приложения", "Система").forEachIndexed { index, label ->
                                    FilterPill(label = label, selected = filter == index, onClick = { filter = index })
                                }
                            }
                        }
                        Text("CPU — доля всей мощности; ОЗУ — RSS, не суммарная память", color = p.textDim, fontSize = 13.sp)
                        val list = snap.topProcesses.filter { filter == 0 || (filter == 1 && it.isUserApp) || (filter == 2 && !it.isUserApp) }
                        if (list.isEmpty()) Text("Нет доступных процессов для выбранного фильтра", color = p.textDim)
                        list.forEach { proc ->
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(p.input).padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(proc.name, color = p.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("PID ${proc.pid} · ${if(proc.isUserApp) "Приложение" else "Система / служба"}", color = p.textFaint, fontSize = 11.sp)
                                    }
                                    Text("${String.format(java.util.Locale.US, "%.1f", proc.cpuPercent)}%  ·  ${SystemParsers.formatBytes(proc.rssBytes)}",
                                        color = p.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                }
                                LinearProgressIndicator(progress = { (proc.cpuPercent / 100f).coerceIn(0f,1f) },
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                    color = if (proc.cpuPercent >= 25) p.warning else p.accent, trackColor = p.hover)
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
                        Text("Сбои и ошибки (logcat crash)", color = p.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        StoreSecondaryButton("Обновить", onClick = viewModel::loadCrashes)
                    }
                    if (state.crashes.isEmpty()) {
                        Text("Критических сбоев в буфере не обнаружено.", color = p.textFaint, fontSize = 15.sp)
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
                                    Text("${crash.timestamp} · ${crash.process}", color = p.danger, fontSize = 14.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                                    Text(crash.summary, color = p.textDim, fontSize = 14.sp, fontFamily = FontFamily.Monospace)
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
                        Text("Сетевой трафик приложений (с запуска ГУ)", color = p.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        StoreSecondaryButton("Обновить", onClick = viewModel::loadTraffic)
                    }
                    if (state.traffic.isEmpty()) {
                        Text("Нет данных о трафике сторонних приложений.", color = p.textFaint, fontSize = 15.sp)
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
                                    Text(t.appName, color = p.text, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "↓ ${SystemParsers.formatBytes(t.rxBytes)}  ↑ ${SystemParsers.formatBytes(t.txBytes)}",
                                        color = p.textDim,
                                        fontSize = 14.sp,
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
                    Text("Системный журнал прошивки (logcat_sdcard)", color = p.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "На Geely Monjaro служба logcat_sdcard непрерывно пишет ~1 ГБ по кругу в /data/log. Перед визитом к дилеру рекомендуется снова включить.",
                        color = p.textDim,
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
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
                        Text("Журнал команд ADB / Root / Shizuku (${logs.size})", color = p.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        StoreSecondaryButton("Очистить", onClick = viewModel::clearLogs)
                    }
                    if (logs.isEmpty()) {
                        Text("Команды ещё не выполнялись.", color = p.textFaint, fontSize = 15.sp, fontFamily = FontFamily.Monospace)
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
                                            fontSize = 14.sp,
                                            fontFamily = FontFamily.Monospace,
                                        )
                                        Text(
                                            text = "exit=${entry.exitCode} · ${entry.durationMs}ms",
                                            color = if (entry.exitCode == 0) p.success else p.danger,
                                            fontSize = 14.sp,
                                            fontFamily = FontFamily.Monospace,
                                        )
                                    }
                                    Text("$ ${entry.command}", color = p.text, fontSize = 14.sp, fontFamily = FontFamily.Monospace)
                                    if (entry.output.isNotBlank()) {
                                        Text(entry.output, color = p.textDim, fontSize = 14.sp, fontFamily = FontFamily.Monospace)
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
    updateState: UpdatePhase,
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
    var diagnosticToken by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Настройки", color = p.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)

        // Connection channel card
        StoreCard(modifier = Modifier.fillMaxWidth()) {
            Text("Канал выполнения системных команд", color = p.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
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
                fontSize = 14.sp,
            )
        }

        // Compile mode + Automation
        StoreCard(modifier = Modifier.fillMaxWidth()) {
            Text("AOT-компиляция и автоматизация", color = p.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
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
                        Text(mode.flag, color = if (active) p.text else p.textDim, fontSize = 16.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        Text(mode.description, color = p.textFaint, fontSize = 14.sp, lineHeight = 20.sp)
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

        // Auto-updates card
        StoreCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Обновления приложения", color = p.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Автоматическая проверка новых версий · SHA-256 и проверка подписи",
                        color = p.textFaint,
                        fontSize = 14.sp,
                    )
                }
                StoreTag(text = "v${BuildConfig.VERSION_NAME}")
            }

            SettingSwitchRow(
                title = "Автопроверка обновлений при запуске",
                subtitle = "Тихо проверяет обновления при наличии интернета",
                checked = state.settings.autoCheckUpdates,
                onCheckedChange = viewModel::setAutoCheckUpdates,
            )

            val (statusText, statusOk, statusWarn) = when (updateState) {
                is UpdatePhase.Checking -> Triple("Проверка обновлений...", false, false)
                is UpdatePhase.UpToDate -> Triple("Установлена актуальная версия", true, false)
                is UpdatePhase.Available -> Triple("Доступна версия ${updateState.release.tagName}", true, true)
                is UpdatePhase.Downloading -> Triple("Загрузка ${(updateState.progress * 100).toInt()}%", false, false)
                is UpdatePhase.Verifying -> Triple("Проверка SHA-256 и подписи...", false, false)
                is UpdatePhase.Installing -> Triple("Установка обновления...", true, false)
                is UpdatePhase.Error -> Triple(updateState.message, false, true)
                UpdatePhase.Idle -> Triple("Ещё не проверялось", false, false)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                StoreTag(
                    text = statusText,
                    textColor = when {
                        statusWarn -> p.warning
                        statusOk -> p.success
                        else -> p.textDim
                    },
                    bgColor = when {
                        statusWarn -> p.warningBg
                        statusOk -> p.successBg
                        else -> p.hover
                    },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (updateState is UpdatePhase.Available) {
                        StorePrimaryButton(
                            text = "Обновить ${updateState.release.tagName}",
                            onClick = viewModel::openUpdateDialog,
                        )
                    }
                    StoreSecondaryButton(
                        text = if (updateState is UpdatePhase.Checking) "Проверка..." else "Проверить обновления",
                        enabled = updateState !is UpdatePhase.Checking && updateState !is UpdatePhase.Downloading,
                        onClick = viewModel::checkForUpdatesManual,
                    )
                }
            }
        }

        // Token is entered once per device; it is not embedded in public APKs.
        StoreCard(modifier = Modifier.fillMaxWidth()) {
            Text("Отчёты о сбоях и диагностика", color = p.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(if (s.diagnosticTokenConfigured) "Закрытый приёмник: ключ настроен" else "Закрытый приёмник: требуется ключ",
                color = if (s.diagnosticTokenConfigured) p.success else p.warning, fontSize = 14.sp)
            OutlinedTextField(
                value = diagnosticToken,
                onValueChange = { diagnosticToken = it.take(512) },
                label = { Text("Ключ диагностики GitHub") },
                singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StoreSecondaryButton("Сохранить ключ", enabled = diagnosticToken.isNotBlank(), onClick = {
                    viewModel.saveDiagnosticToken(diagnosticToken)
                    diagnosticToken = ""
                })
                if (s.diagnosticTokenConfigured) StoreSecondaryButton("Удалить ключ", onClick = viewModel::clearDiagnosticToken)
            }
            SettingSwitchRow(
                title = "Автоотправка отчётов о сбоях",
                subtitle = "Помогает быстрее исправлять ошибки после падения",
                checked = state.settings.autoUploadCrashes,
                onCheckedChange = viewModel::setAutoUploadCrashes,
            )
            StoreSecondaryButton(
                text = if (state.isUploadingLogs) "Отправка..." else "Отправить диагностический отчёт",
                enabled = !state.isUploadingLogs,
                onClick = { viewModel.uploadLogsToPrivateGitHub(includeCrash = false) },
            )
        }

        // Theme + Backup
        StoreCard(modifier = Modifier.fillMaxWidth()) {
            Text("Тема оформления и резервная копия", color = p.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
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
                text = "MonjaroCleaner v${BuildConfig.VERSION_NAME} · Палитра в стиле MonjaroDev Store · Все системные приложения защищены.",
                color = p.textFaint,
                fontSize = 14.sp,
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
            Text(title, color = p.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = p.textFaint, fontSize = 14.sp)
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
