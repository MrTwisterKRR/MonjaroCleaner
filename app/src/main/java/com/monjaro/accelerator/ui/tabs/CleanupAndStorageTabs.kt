package com.monjaro.accelerator.ui.tabs

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monjaro.accelerator.core.EmmcReserveState
import com.monjaro.accelerator.core.SystemParsers
import com.monjaro.accelerator.ui.AppUiState
import com.monjaro.accelerator.ui.MainViewModel
import com.monjaro.accelerator.ui.StorageSubTab
import com.monjaro.accelerator.ui.components.AppIconImage
import com.monjaro.accelerator.ui.components.FilterPill
import com.monjaro.accelerator.ui.components.StoreCard
import com.monjaro.accelerator.ui.components.StorePrimaryButton
import com.monjaro.accelerator.ui.components.StoreSecondaryButton
import com.monjaro.accelerator.ui.components.StoreTag
import com.monjaro.accelerator.ui.theme.MonjaroTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CleanupTab(
    state: AppUiState,
    isWide: Boolean,
    viewModel: MainViewModel,
) {
    val p = MonjaroTheme.palette

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            text = "Очистка памяти и кэша",
            color = p.text,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
        )

        val ramCard: @Composable (Modifier) -> Unit = { mod ->
            StoreCard(modifier = mod) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Rounded.Bolt, contentDescription = null, tint = p.success)
                    Text("Очистка ОЗУ (умное ускорение)", color = p.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                }
                LinearProgressIndicator(
                    progress = { state.ram.usedFraction },
                    modifier = Modifier.fillMaxWidth().height(11.dp).clip(RoundedCornerShape(6.dp)),
                    color = if (state.ram.usedFraction > 0.85f) p.danger else p.accent,
                    trackColor = p.hover,
                )
                Text(
                    text = "Свободно ${SystemParsers.formatBytes(state.ram.availableBytes)} из ${SystemParsers.formatBytes(state.ram.totalBytes)}. Не трогает активный экран, музыку, белый список и пакеты машины.",
                    color = p.textDim,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                )
                state.lastBoostReport?.let { rep ->
                    StoreTag(
                        text = "Остановлено: ${rep.stoppedCount} · +${SystemParsers.formatBytes(rep.freedBytes)} · пропущено: ${rep.skippedBusyCount}",
                        textColor = p.success,
                        bgColor = p.successBg,
                        borderColor = p.successBorder,
                    )
                }
                StorePrimaryButton(
                    text = if (state.isCleaning) "Выполняется..." else "Ускорить ОЗУ",
                    enabled = !state.isCleaning,
                    onClick = viewModel::runRamBoost,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        val cacheCard: @Composable (Modifier) -> Unit = { mod ->
            StoreCard(modifier = mod) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Rounded.CleaningServices, contentDescription = null, tint = p.accentText)
                    Text("Кэш сторонних приложений", color = p.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    text = "Чистит кэш только пользовательских программ вне белого списка. Офлайн-карты навигаторов и кэш музыки остаются нетронутыми.",
                    color = p.textDim,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                )
                state.lastCacheReport?.let { rep ->
                    StoreTag(
                        text = "Обработано: ${rep.clearedApps} · освобождено ${SystemParsers.formatBytes(rep.freedBytes)}",
                        textColor = p.success,
                        bgColor = p.successBg,
                        borderColor = p.successBorder,
                    )
                }
                StorePrimaryButton(
                    text = if (state.isCleaning) "Очистка..." else "Очистить кэш",
                    enabled = !state.isCleaning,
                    onClick = viewModel::runCacheClear,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (isWide) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ramCard(Modifier.weight(1f))
                cacheCard(Modifier.weight(1f))
            }
        } else {
            ramCard(Modifier.fillMaxWidth())
            cacheCard(Modifier.fillMaxWidth())
        }

        // Junk scanner
        StoreCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Поиск мусора и остатков", color = p.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Старые APK в Download, временные файлы и папки удалённых программ (не отмечены автоматически).",
                        color = p.textDim,
                        fontSize = 14.sp,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StoreSecondaryButton(
                        text = if (state.isScanningJunk) "Поиск..." else "Найти мусор",
                        enabled = !state.isScanningJunk,
                        onClick = viewModel::scanJunk,
                    )
                    val selectedCount = state.junkItems.count { it.selected }
                    if (selectedCount > 0) {
                        StorePrimaryButton(
                            text = "Удалить ($selectedCount)",
                            enabled = !state.isCleaning,
                            containerColor = p.danger,
                            onClick = viewModel::deleteSelectedJunk,
                        )
                    }
                }
            }

            if (state.junkItems.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.junkItems.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(p.input)
                                .border(1.dp, p.border, RoundedCornerShape(8.dp))
                                .clickable { viewModel.toggleJunkSelection(item.path) }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Checkbox(
                                checked = item.selected,
                                onCheckedChange = { viewModel.toggleJunkSelection(item.path) },
                                colors = CheckboxDefaults.colors(checkedColor = p.btnPrimary),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.name, color = p.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${item.kind.label} · ${item.path}", color = p.textFaint, fontSize = 14.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(
                                text = SystemParsers.formatBytes(item.sizeBytes),
                                color = p.textDim,
                                fontSize = 14.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = "Нажмите «Найти мусор» для проверки внутренней памяти.",
                    color = p.textFaint,
                    fontSize = 14.sp,
                )
            }
        }

        // Whitelist manager
        StoreCard(modifier = Modifier.fillMaxWidth()) {
            Text("Белый список (не трогать при очистке ОЗУ и кэша)", color = p.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.settings.whitelist.sorted().forEach { pkg ->
                    FilterPill(
                        label = "$pkg  ×",
                        selected = false,
                        onClick = { viewModel.toggleWhitelist(pkg) },
                    )
                }
            }
        }
    }
}

@Composable
fun StorageTab(
    state: AppUiState,
    isWide: Boolean,
    viewModel: MainViewModel,
) {
    val p = MonjaroTheme.palette
    val health = state.storageHealth
    val dateFmt = SimpleDateFormat("dd.MM.yy HH:mm", Locale.getDefault())

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Storage Health Hero
        StoreCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.Storage, contentDescription = null, tint = p.accentText, modifier = Modifier.size(28.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Накопитель и здоровье eMMC/UFS", color = p.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = "Свободно ${SystemParsers.formatBytes(state.dataStorage.freeBytes)} из ${SystemParsers.formatBytes(state.dataStorage.totalBytes)}",
                        color = p.textDim,
                        fontSize = 14.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                StoreTag(
                    text = health.reserveState.label,
                    textColor = when (health.reserveState) {
                        EmmcReserveState.NORMAL -> p.success
                        EmmcReserveState.WARNING -> p.warning
                        EmmcReserveState.CRITICAL -> p.danger
                        EmmcReserveState.UNKNOWN -> p.textFaint
                    },
                    bgColor = when (health.reserveState) {
                        EmmcReserveState.NORMAL -> p.successBg
                        EmmcReserveState.WARNING -> p.warningBg
                        EmmcReserveState.CRITICAL -> p.dangerBg
                        EmmcReserveState.UNKNOWN -> p.hover
                    },
                )
            }

            LinearProgressIndicator(
                progress = { state.dataStorage.usedFraction },
                modifier = Modifier.fillMaxWidth().height(11.dp).clip(RoundedCornerShape(6.dp)),
                color = if (state.dataStorage.usedFraction > 0.85f) p.warning else p.success,
                trackColor = p.hover,
            )

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (health.lifeTimeA != null) StoreTag("Износ A: ${health.lifeTimeA}")
                if (health.lifeTimeB != null) StoreTag("Износ B: ${health.lifeTimeB}")
                state.speedTestResult?.let { st ->
                    StoreTag(
                        text = "Запись ${st.writeMbPerSec} МБ/с${st.readMbPerSec?.let { " · Чтение $it МБ/с" } ?: ""}",
                        textColor = p.success,
                        bgColor = p.successBg,
                        borderColor = p.successBorder,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StorePrimaryButton(
                    text = if (state.isRunningMaintenance) "Выполняется..." else "Выполнить TRIM (sm fstrim)",
                    enabled = !state.isRunningMaintenance,
                    onClick = viewModel::runFstrim,
                )
                StoreSecondaryButton(
                    text = "Тест скорости (64 МБ)",
                    enabled = !state.isRunningMaintenance,
                    onClick = viewModel::runSpeedTest,
                )
                StoreSecondaryButton(
                    text = "Обновить датчики",
                    onClick = viewModel::refreshStorageHealth,
                )
            }

            if (state.trimLogLines.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(p.input)
                        .border(1.dp, p.border, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    state.trimLogLines.forEach { line ->
                        Text(line, color = p.textDim, fontSize = 14.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }

        // Sub-tab pills
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StorageSubTab.entries.forEach { tab ->
                FilterPill(
                    label = if (tab == StorageSubTab.APKS) "${tab.label} (${state.savedApks.size})" else tab.label,
                    selected = state.storageSubTab == tab,
                    onClick = { viewModel.selectStorageSubTab(tab) },
                )
            }
        }

        when (state.storageSubTab) {
            StorageSubTab.APPS -> {
                val sorted = state.installedApps.sortedByDescending { it.apkSizeBytes }
                val cols = if (isWide) 2 else 1
                sorted.chunked(cols).forEach { row ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { app ->
                            StoreCard(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AppIconImage(app.packageName, app.appName, 42.dp, viewModel::loadIcon)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(app.appName, color = p.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(app.packageName, color = p.textFaint, fontSize = 14.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text(
                                        text = SystemParsers.formatBytes(app.apkSizeBytes),
                                        color = p.text,
                                        fontSize = 15.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    StoreSecondaryButton(
                                        text = "APK",
                                        onClick = { viewModel.backupApk(app) },
                                    )
                                }
                            }
                        }
                        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }

            StorageSubTab.FOLDERS -> {
                StoreCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = state.currentFolderPath,
                            color = p.text,
                            fontSize = 15.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        StoreSecondaryButton(
                            text = "Наверх",
                            onClick = viewModel::navigateFolderUp,
                        )
                    }

                    if (state.isLoadingFolders) {
                        Text("Сканирование папок...", color = p.textFaint, fontSize = 15.sp)
                    } else if (state.folderItems.isEmpty()) {
                        Text("Папка пуста или нет доступа", color = p.textFaint, fontSize = 15.sp)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            state.folderItems.forEach { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(p.input)
                                        .border(1.dp, p.border, RoundedCornerShape(8.dp))
                                        .clickable(enabled = item.isDirectory) { viewModel.loadFolder(item.path) }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = if (item.isDirectory) Icons.Rounded.Folder else Icons.AutoMirrored.Rounded.InsertDriveFile,
                                        contentDescription = null,
                                        tint = if (item.isDirectory) p.accentText else p.textFaint,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = item.name,
                                        color = p.text,
                                        fontSize = 15.sp,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = SystemParsers.formatBytes(item.sizeBytes),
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

            StorageSubTab.APKS -> {
                StoreCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Резервные копии в /sdcard/MonjaroCleaner/apk",
                        color = p.textDim,
                        fontSize = 14.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    if (state.savedApks.isEmpty()) {
                        Text("Пока нет сохранённых APK. Сохраните их из вкладки «Ускорение» или «Приложения».", color = p.textFaint, fontSize = 15.sp)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.savedApks.forEach { apk ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(p.input)
                                        .border(1.dp, p.border, RoundedCornerShape(8.dp))
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(Icons.Rounded.InstallMobile, contentDescription = null, tint = p.accentText)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(apk.name, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            text = "${SystemParsers.formatBytes(apk.sizeBytes)} · ${dateFmt.format(Date(apk.lastModifiedMillis))}",
                                            color = p.textFaint,
                                            fontSize = 14.sp,
                                            fontFamily = FontFamily.Monospace,
                                        )
                                    }
                                    StorePrimaryButton(
                                        text = "Установить",
                                        onClick = { viewModel.installSavedApk(apk) },
                                    )
                                    StoreSecondaryButton(
                                        text = "Удалить",
                                        textColor = p.danger,
                                        borderColor = p.dangerBorder,
                                        onClick = { viewModel.deleteSavedApk(apk) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
