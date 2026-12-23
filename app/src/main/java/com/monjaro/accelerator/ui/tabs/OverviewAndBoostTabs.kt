package com.monjaro.accelerator.ui.tabs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monjaro.accelerator.BuildConfig
import com.monjaro.accelerator.R
import com.monjaro.accelerator.core.AppEntry
import com.monjaro.accelerator.core.CompileMode
import com.monjaro.accelerator.core.DexoptStatus
import com.monjaro.accelerator.core.SystemParsers
import com.monjaro.accelerator.shell.ConnectionState
import com.monjaro.accelerator.ui.AppFilter
import com.monjaro.accelerator.ui.AppUiState
import com.monjaro.accelerator.ui.MainTab
import com.monjaro.accelerator.ui.MainViewModel
import com.monjaro.accelerator.ui.components.AppIconImage
import com.monjaro.accelerator.ui.components.DexoptBadge
import com.monjaro.accelerator.ui.components.FilterPill
import com.monjaro.accelerator.ui.components.StoreCard
import com.monjaro.accelerator.ui.components.StorePrimaryButton
import com.monjaro.accelerator.ui.components.StoreSecondaryButton
import com.monjaro.accelerator.ui.components.StoreTag
import com.monjaro.accelerator.ui.theme.MonjaroTheme

@Composable
fun OverviewTab(
    state: AppUiState,
    connection: ConnectionState,
    isWide: Boolean,
    isBusy: Boolean,
    viewModel: MainViewModel,
) {
    val p = MonjaroTheme.palette
    val columns = if (isWide) 2 else 1

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Featured Hero Banner (matches MonjaroDev Store hero card)
        StoreCard(contentPadding = PaddingValues(22.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Image(
                    painter = painterResource(id = R.drawable.brand_logo),
                    contentDescription = "MonjaroCleaner",
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, p.border, RoundedCornerShape(14.dp)),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "MonjaroCleaner",
                            color = p.text,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        StoreTag(text = "v${BuildConfig.VERSION_NAME}")
                        StoreTag(
                            text = if (connection.isConnected) connection.activeBackend?.label ?: "Подключено" else "Базовый режим",
                            textColor = if (connection.isConnected) p.success else p.warning,
                            bgColor = if (connection.isConnected) p.successBg else p.warningBg,
                            borderColor = if (connection.isConnected) p.successBorder else p.warningBorder,
                        )
                    }
                    Text(
                        text = "Единый центр AOT-ускорения, очистки ОЗУ/кэша и диагностики для ГУ Geely Monjaro. Системные приложения и модули автомобиля защищены.",
                        color = p.textDim,
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                    )
                    Text(
                        text = "ОЗУ: ${SystemParsers.formatBytes(state.ram.usedBytes)} / ${SystemParsers.formatBytes(state.ram.totalBytes)}  ·  /data свободно: ${SystemParsers.formatBytes(state.dataStorage.freeBytes)}  ·  speed: ${state.speedCount} из ${state.installedApps.size}",
                        color = p.textFaint,
                        fontSize = 14.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }

                StorePrimaryButton(
                    text = if (state.isCleaning) "Очистка..." else "Ускорить ОЗУ",
                    enabled = !state.isCleaning,
                    onClick = viewModel::runRamBoost,
                    leadingIcon = {
                        Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                )
            }
        }

        // Section Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = "Состояние системы",
                    color = p.text,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Быстрый доступ ко всем модулям обслуживания магнитолы",
                    color = p.textDim,
                    fontSize = 15.sp,
                )
            }
            Text(
                text = "только сторонние приложения",
                color = p.textFaint,
                fontSize = 14.sp,
            )
        }

        val tiles: List<@Composable (Modifier) -> Unit> = listOf(
            { mod ->
                val y = state.yandexApp
                OverviewTileCard(
                    modifier = mod,
                    title = "Яндекс Навигатор",
                    badge = y?.dexoptInfo?.rawFilter?.uppercase() ?: (if (y?.isInstalled == true) "—" else "НЕТ"),
                    badgeOk = y?.dexoptInfo?.status == DexoptStatus.SPEED,
                    badgeWarn = y?.needsReoptimization == true,
                    description = when {
                        y?.needsReoptimization == true -> y.driftReason ?: "После обновления нужно переускорить"
                        y?.dexoptInfo?.status == DexoptStatus.SPEED -> "Полная AOT-компиляция активна${y.lastLaunchMs?.let { " · старт ${it}мс" } ?: ""}"
                        y?.isInstalled == true -> "Готово к ускорению в режим speed"
                        else -> "Пакет ru.yandex.yandexnavi не установлен"
                    },
                    meta = "ru.yandex.yandexnavi",
                    onClick = { viewModel.selectTab(MainTab.BOOST) },
                    iconContent = {
                        AppIconImage(
                            packageName = "ru.yandex.yandexnavi",
                            fallbackText = "ЯН",
                            size = 44.dp,
                            loadIcon = viewModel::loadIcon,
                        )
                    },
                )
            },
            { mod ->
                OverviewTileCard(
                    modifier = mod,
                    title = "AOT-компиляция (dex2oat)",
                    badge = "${state.speedCount} SPEED",
                    badgeOk = state.driftCount == 0 && state.speedCount > 0,
                    badgeWarn = state.driftCount > 0,
                    description = if (state.driftCount > 0) {
                        "Слетело после обновления: ${state.driftCount} прил. Нажмите, чтобы переускорить."
                    } else {
                        "Сторонних приложений: ${state.installedApps.size} · Заморожено: ${state.frozenCount}"
                    },
                    meta = "Режим: ${state.settings.compileMode.flag}",
                    onClick = { viewModel.selectTab(MainTab.BOOST) },
                    iconContent = { TileIconBox(Icons.Rounded.Speed, p.success) },
                )
            },
            { mod ->
                val freePct = ((1f - state.ram.usedFraction) * 100).toInt()
                OverviewTileCard(
                    modifier = mod,
                    title = "ОЗУ и кэш",
                    badge = "СВОБОДНО $freePct%",
                    badgeOk = freePct >= 25,
                    badgeWarn = freePct < 20,
                    description = "Безопасная выгрузка фоновых приложений с сохранением музыки и навигации.",
                    meta = "В белом списке: ${state.settings.whitelist.size} прил.",
                    onClick = { viewModel.selectTab(MainTab.CLEANUP) },
                    iconContent = { TileIconBox(Icons.Rounded.CleaningServices, p.accentText) },
                )
            },
            { mod ->
                OverviewTileCard(
                    modifier = mod,
                    title = "Накопитель и TRIM",
                    badge = SystemParsers.formatBytes(state.dataStorage.freeBytes),
                    badgeOk = state.dataStorage.usedFraction < 0.85f,
                    badgeWarn = state.dataStorage.usedFraction >= 0.85f,
                    description = "Анализ папок /sdcard, бэкап APK, здоровье eMMC/UFS и тест скорости записи.",
                    meta = "Сохранённых APK: ${state.savedApks.size}",
                    onClick = { viewModel.selectTab(MainTab.STORAGE) },
                    iconContent = { TileIconBox(Icons.Rounded.Storage, p.accentText) },
                )
            },
            { mod ->
                OverviewTileCard(
                    modifier = mod,
                    title = "Логи прошивки (logcat_sdcard)",
                    badge = if (state.systemLogger.isRunning) "ПИШЕТ" else state.systemLogger.serviceStatus.uppercase(),
                    badgeOk = !state.systemLogger.isRunning && state.systemLogger.serviceStatus != "неизвестно",
                    badgeWarn = state.systemLogger.isRunning,
                    description = "Служба постоянно пишет кольцевой журнал в /data/log. Можно остановить и почистить.",
                    meta = "/data/log: ${state.systemLogger.logFolderSizeText}",
                    onClick = { viewModel.selectTab(MainTab.DIAGNOSTICS) },
                    iconContent = { TileIconBox(Icons.Rounded.Shield, p.warning) },
                )
            },
            { mod ->
                OverviewTileCard(
                    modifier = mod,
                    title = "Подключение и защита",
                    badge = if (connection.isConnected) "ONLINE" else "OFFLINE",
                    badgeOk = connection.isConnected,
                    badgeWarn = !connection.isConnected,
                    description = "Local ADB 127.0.0.1:5555 без Shizuku, а также Root (su) и Shizuku UserService.",
                    meta = "Автоочистка при старте: ${if (state.settings.autoBoostOnBoot) "ВКЛ" else "ВЫКЛ"}",
                    onClick = { viewModel.selectTab(MainTab.SETTINGS) },
                    iconContent = { TileIconBox(Icons.Rounded.Timer, p.accentText) },
                )
            },
        )

        val rows = tiles.chunked(columns)
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                rowItems.forEach { tile -> tile(Modifier.weight(1f)) }
                repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }

        // Quick action bar if drifted apps exist
        if (state.driftCount > 0) {
            StoreCard(borderColor = p.warningBorder) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = p.warning)
                        Column {
                            Text(
                                text = "Обновилось приложений: ${state.driftCount}",
                                color = p.warning,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "После обновления режим speed возвращается к стандартному",
                                color = p.textDim,
                                fontSize = 12.sp,
                            )
                        }
                    }
                    StorePrimaryButton(
                        text = "Переускорить все",
                        enabled = !isBusy,
                        containerColor = p.warning,
                        contentColor = Color(0xFF1F1400),
                        onClick = viewModel::reoptimizeAllDrifted,
                    )
                }
            }
        }

        // RAM + /data visual meters
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StoreCard(modifier = Modifier.weight(1f)) {
                Text("Оперативная память (ОЗУ)", color = p.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                LinearProgressIndicator(
                    progress = { state.ram.usedFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(12.dp)
                        .clip(RoundedCornerShape(6.dp)),
                    color = if (state.ram.usedFraction > 0.85f) p.danger else p.accent,
                    trackColor = p.hover,
                )
                Text(
                    text = "Занято ${SystemParsers.formatBytes(state.ram.usedBytes)} · Свободно ${SystemParsers.formatBytes(state.ram.availableBytes)}",
                    color = p.textFaint,
                    fontSize = 14.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
            StoreCard(modifier = Modifier.weight(1f)) {
                Text("Внутренняя память (/data)", color = p.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                LinearProgressIndicator(
                    progress = { state.dataStorage.usedFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(12.dp)
                        .clip(RoundedCornerShape(6.dp)),
                    color = if (state.dataStorage.usedFraction > 0.85f) p.warning else p.success,
                    trackColor = p.hover,
                )
                Text(
                    text = "Занято ${SystemParsers.formatBytes(state.dataStorage.usedBytes)} · Свободно ${SystemParsers.formatBytes(state.dataStorage.freeBytes)}",
                    color = p.textFaint,
                    fontSize = 14.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

@Composable
private fun OverviewTileCard(
    modifier: Modifier,
    title: String,
    badge: String,
    badgeOk: Boolean,
    badgeWarn: Boolean,
    description: String,
    meta: String,
    onClick: () -> Unit,
    iconContent: @Composable () -> Unit,
) {
    val p = MonjaroTheme.palette
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        color = p.panel,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (badgeWarn) p.warningBorder else p.border),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                iconContent()
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = title,
                        color = p.text,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    StoreTag(
                        text = badge,
                        textColor = when {
                            badgeWarn -> p.warning
                            badgeOk -> p.success
                            else -> p.accentText
                        },
                        bgColor = when {
                            badgeWarn -> p.warningBg
                            badgeOk -> p.successBg
                            else -> p.hover
                        },
                        borderColor = when {
                            badgeWarn -> p.warningBorder
                            badgeOk -> p.successBorder
                            else -> Color.Transparent
                        },
                    )
                }
            }
            Text(
                text = description,
                color = p.textDim,
                fontSize = 15.sp,
                lineHeight = 21.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = meta,
                color = p.textFaint,
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TileIconBox(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color) {
    val p = MonjaroTheme.palette
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(p.hover)
            .border(1.dp, p.border, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(26.dp))
    }
}

@Composable
fun BoostTab(
    state: AppUiState,
    isWide: Boolean,
    isBusy: Boolean,
    viewModel: MainViewModel,
) {
    val p = MonjaroTheme.palette
    val yandex = state.yandexApp
    val columns = if (isWide) 2 else 1

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Featured Yandex Navigator Hero Card
        StoreCard(
            borderColor = when {
                yandex?.needsReoptimization == true -> p.warningBorder
                yandex?.dexoptInfo?.status == DexoptStatus.SPEED -> p.successBorder
                else -> p.border
            },
            contentPadding = PaddingValues(20.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                AppIconImage(
                    packageName = "ru.yandex.yandexnavi",
                    fallbackText = "ЯН",
                    size = 72.dp,
                    loadIcon = viewModel::loadIcon,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Яндекс Навигатор",
                            color = p.text,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        if (yandex?.isInstalled == true) {
                            DexoptBadge(yandex.dexoptInfo.status, yandex.dexoptInfo.rawFilter)
                        }
                        if (yandex?.isWhitelisted == true) {
                            StoreTag("Белый список", textColor = p.accentText)
                        }
                    }
                    Text(
                        text = if (yandex?.isInstalled == true) {
                            "${yandex.packageName} · v${yandex.versionName} · ${SystemParsers.formatBytes(yandex.apkSizeBytes)}${yandex.lastLaunchMs?.let { " · старт ${it} мс" } ?: ""}"
                        } else {
                            "ru.yandex.yandexnavi — не установлен или системный"
                        },
                        color = p.textFaint,
                        fontSize = 14.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    if (yandex?.needsReoptimization == true) {
                        Text(
                            text = yandex.driftReason ?: "После обновления требуется повторное ускорение",
                            color = p.warning,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            if (yandex != null && yandex.isInstalled) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StorePrimaryButton(
                        text = if (yandex.dexoptInfo.status == DexoptStatus.SPEED) {
                            "Повторить (${state.settings.compileMode.flag})"
                        } else {
                            "Ускорить (${state.settings.compileMode.flag})"
                        },
                        enabled = !isBusy,
                        onClick = { viewModel.optimizeApp(yandex) },
                    )
                    if (state.settings.compileMode != CompileMode.SPEED_PROFILE) {
                        StoreSecondaryButton(
                            text = "Лёгкий режим (profile)",
                            enabled = !isBusy,
                            onClick = { viewModel.optimizeApp(yandex, CompileMode.SPEED_PROFILE) },
                        )
                    }
                    StoreSecondaryButton(
                        text = "Замерить старт",
                        enabled = !isBusy,
                        onClick = { viewModel.measureLaunch(yandex) },
                    )
                    StoreSecondaryButton(
                        text = "Открыть",
                        onClick = { viewModel.launchApp(yandex) },
                    )
                    StoreSecondaryButton(
                        text = "force-stop",
                        enabled = !isBusy,
                        onClick = { viewModel.forceStopApp(yandex) },
                    )
                    StoreSecondaryButton(
                        text = "Сохранить APK",
                        onClick = { viewModel.backupApk(yandex) },
                    )
                    StoreSecondaryButton(
                        text = "Обычный режим (verify)",
                        enabled = !isBusy,
                        textColor = p.danger,
                        borderColor = p.dangerBorder,
                        onClick = { viewModel.resetApp(yandex) },
                    )
                }
            }
        }

        // Catalog Header + Search + Filters (store.monjarodev.ru style)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = "Сторонние приложения",
                    color = p.text,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Найдено ${state.filteredApps.size} шт. · системные и пакеты автомобиля скрыты и защищены",
                    color = p.textDim,
                    fontSize = 14.sp,
                )
            }
            if (state.driftCount > 0) {
                StorePrimaryButton(
                    text = "Переускорить слетевшие (${state.driftCount})",
                    enabled = !isBusy,
                    containerColor = p.warning,
                    contentColor = Color(0xFF1F1400),
                    onClick = viewModel::reoptimizeAllDrifted,
                )
            }
        }

        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = viewModel::setSearchQuery,
            placeholder = { Text("Поиск приложений...", color = p.textFaint, fontSize = 16.sp) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = p.textFaint) },
            trailingIcon = if (state.searchQuery.isNotEmpty()) {
                {
                    IconButton(onClick = { viewModel.setSearchQuery("") }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Очистить", tint = p.textFaint)
                    }
                }
            } else {
                null
            },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = p.accent,
                unfocusedBorderColor = p.border,
                focusedTextColor = p.text,
                unfocusedTextColor = p.text,
                focusedContainerColor = p.input,
                unfocusedContainerColor = p.input,
                cursorColor = p.accent,
            ),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppFilter.entries.forEach { filter ->
                val countSuffix = when (filter) {
                    AppFilter.DRIFT -> if (state.driftCount > 0) " (${state.driftCount})" else ""
                    AppFilter.FROZEN -> if (state.frozenCount > 0) " (${state.frozenCount})" else ""
                    else -> ""
                }
                FilterPill(
                    label = filter.label + countSuffix,
                    selected = state.selectedFilter == filter,
                    onClick = { viewModel.setFilter(filter) },
                )
            }
        }

        val apps = state.filteredApps
        if (apps.isEmpty()) {
            StoreCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = if (state.isLoadingApps) "Загрузка списка приложений..." else "По выбранному фильтру приложений нет",
                    color = p.textFaint,
                    fontSize = 13.sp,
                )
            }
        } else {
            apps.chunked(columns).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    row.forEach { entry ->
                        StoreAppCard(
                            entry = entry,
                            isBusy = isBusy,
                            modifier = Modifier.weight(1f),
                            loadIcon = viewModel::loadIcon,
                            onOptimize = { viewModel.optimizeApp(entry) },
                            onReset = { viewModel.resetApp(entry) },
                            onForceStop = { viewModel.forceStopApp(entry) },
                            onFreeze = { viewModel.toggleFreeze(entry) },
                            onBackupApk = { viewModel.backupApk(entry) },
                            onToggleWhitelist = { viewModel.toggleWhitelist(entry.packageName) },
                        )
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun StoreAppCard(
    entry: AppEntry,
    isBusy: Boolean,
    modifier: Modifier,
    loadIcon: suspend (String) -> ImageBitmap?,
    onOptimize: () -> Unit,
    onReset: () -> Unit,
    onForceStop: () -> Unit,
    onFreeze: () -> Unit,
    onBackupApk: () -> Unit,
    onToggleWhitelist: () -> Unit,
) {
    val p = MonjaroTheme.palette
    StoreCard(
        modifier = modifier,
        borderColor = when {
            entry.needsReoptimization -> p.warningBorder
            entry.isFrozen -> p.border
            else -> p.border
        },
        contentPadding = PaddingValues(16.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AppIconImage(
                packageName = entry.packageName,
                fallbackText = entry.appName,
                size = 56.dp,
                loadIcon = loadIcon,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = entry.appName,
                    color = p.text,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DexoptBadge(entry.dexoptInfo.status, entry.dexoptInfo.rawFilter)
                    if (entry.isFrozen) StoreTag("ЗАМОРОЖ.", textColor = p.warning, bgColor = p.warningBg)
                    if (entry.isWhitelisted) StoreTag("БС", textColor = p.accentText)
                }
            }
        }

        Text(
            text = "${entry.packageName} · v${entry.versionName} · ${SystemParsers.formatBytes(entry.apkSizeBytes)}",
            color = p.textFaint,
            fontSize = 13.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (entry.needsReoptimization && entry.driftReason != null) {
            Text(
                text = entry.driftReason,
                color = p.warning,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StorePrimaryButton(
                text = if (entry.dexoptInfo.status == DexoptStatus.SPEED) "Повторить" else "Ускорить",
                enabled = !isBusy,
                modifier = Modifier.weight(1f),
                containerColor = if (entry.needsReoptimization) p.warning else p.btnPrimary,
                contentColor = if (entry.needsReoptimization) Color(0xFF1F1400) else p.onBtnPrimary,
                onClick = onOptimize,
            )
            if (entry.dexoptInfo.status == DexoptStatus.SPEED || entry.record != null) {
                StoreSecondaryButton(
                    text = "Обычный режим",
                    enabled = !isBusy,
                    textColor = p.danger,
                    borderColor = p.dangerBorder,
                    onClick = onReset,
                )
            }
            SmallActionIcon(
                icon = Icons.Rounded.AcUnit,
                tint = if (entry.isFrozen) p.warning else p.textDim,
                desc = "Заморозить/разморозить",
                onClick = onFreeze,
            )
            SmallActionIcon(
                icon = Icons.Rounded.Save,
                tint = p.textDim,
                desc = "Сохранить APK",
                onClick = onBackupApk,
            )
            SmallActionIcon(
                icon = Icons.Rounded.Shield,
                tint = if (entry.isWhitelisted) p.success else p.textFaint,
                desc = "Белый список",
                onClick = onToggleWhitelist,
            )
        }
    }
}

@Composable
private fun SmallActionIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    desc: String,
    onClick: () -> Unit,
) {
    val p = MonjaroTheme.palette
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(p.input)
            .border(1.dp, p.border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = desc, tint = tint, modifier = Modifier.size(21.dp))
    }
}
