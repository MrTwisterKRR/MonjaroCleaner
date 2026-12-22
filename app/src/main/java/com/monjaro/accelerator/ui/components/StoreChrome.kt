package com.monjaro.accelerator.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monjaro.accelerator.R
import com.monjaro.accelerator.core.DexoptStatus
import com.monjaro.accelerator.service.OptimizationJobState
import com.monjaro.accelerator.service.OptimizationService
import com.monjaro.accelerator.shell.ConnectionState
import com.monjaro.accelerator.ui.MainTab
import com.monjaro.accelerator.ui.theme.MonjaroTheme
import com.monjaro.accelerator.ui.theme.ThemePreference

@Composable
fun MonjaroTopBar(
    activeTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    connection: ConnectionState,
    themePreference: ThemePreference,
    onSelectTheme: (ThemePreference) -> Unit,
    isLoading: Boolean,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit,
) {
    val p = MonjaroTheme.palette
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = p.panel,
        shadowElevation = 0.dp,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Brand logo + two-tone wordmark (store.monjarodev.ru style)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.clickable { onSelectTab(MainTab.OVERVIEW) },
                ) {
                    Image(
                        painter = painterResource(id = R.mipmap.ic_launcher),
                        contentDescription = "MonjaroCleaner",
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.dp, p.border, RoundedCornerShape(8.dp)),
                    )
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = p.text, fontWeight = FontWeight.Bold)) {
                                append("Monjaro")
                            }
                            withStyle(SpanStyle(color = p.accentText, fontWeight = FontWeight.SemiBold)) {
                                append("Cleaner")
                            }
                        },
                        fontSize = 17.sp,
                        maxLines = 1,
                    )
                }

                // Scrollable horizontal navigation tabs
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MainTab.entries.forEach { tab ->
                        val active = tab == activeTab
                        Box(
                            modifier = Modifier
                                .height(36.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) p.btnPrimary else Color.Transparent)
                                .border(
                                    width = if (active) 0.dp else 1.dp,
                                    color = if (active) Color.Transparent else Color.Transparent,
                                    shape = RoundedCornerShape(8.dp),
                                )
                                .clickable { onSelectTab(tab) }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tab.title,
                                color = if (active) p.onBtnPrimary else p.textDim,
                                fontSize = 13.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                }

                ThemeSegmentedToggle(
                    selected = themePreference,
                    onSelect = onSelectTheme,
                )

                ConnectionPill(
                    connection = connection,
                    onClick = onOpenSettings,
                )

                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(p.input)
                        .border(1.dp, p.border, RoundedCornerShape(8.dp))
                        .clickable(onClick = onRefresh),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = p.accent,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Обновить",
                            tint = p.text,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(p.border),
            )
        }
    }
}

@Composable
fun ThemeSegmentedToggle(
    selected: ThemePreference,
    onSelect: (ThemePreference) -> Unit,
) {
    val p = MonjaroTheme.palette
    Row(
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(p.input)
            .border(1.dp, p.border, RoundedCornerShape(8.dp))
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val options = listOf(
            ThemePreference.LIGHT to Icons.Rounded.LightMode,
            ThemePreference.DARK to Icons.Rounded.DarkMode,
            ThemePreference.SYSTEM to Icons.Rounded.DesktopWindows,
        )
        options.forEach { (pref, icon) ->
            val active = pref == selected
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (active) p.btnPrimary else Color.Transparent)
                    .clickable { onSelect(pref) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = pref.label,
                    tint = if (active) p.onBtnPrimary else p.textFaint,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
fun ConnectionPill(
    connection: ConnectionState,
    onClick: () -> Unit,
) {
    val p = MonjaroTheme.palette
    val dotColor = when {
        connection.isConnecting -> p.warning
        connection.isConnected -> p.success
        else -> p.danger
    }
    val text = when {
        connection.isConnecting -> "Связь..."
        connection.isConnected -> connection.endpoint?.let { "ADB · ${it.substringAfter(':')}" }
            ?: connection.activeBackend?.label
            ?: "OK"
        else -> "Нет связи"
    }

    Row(
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(p.input)
            .border(1.dp, if (connection.isConnected) p.successBorder else p.border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = text,
            color = p.text,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
fun ActiveJobStrip(jobState: OptimizationJobState) {
    val p = MonjaroTheme.palette
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = p.panel,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, p.warningBorder),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${jobState.stage.label}${if (jobState.queueTotal > 1) " (${jobState.queueIndex}/${jobState.queueTotal})" else ""}",
                        color = p.success,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${jobState.currentAppName ?: jobState.currentPackage ?: ""} — ${jobState.statusMessage ?: ""}",
                        color = p.text,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = OptimizationService.formatDuration(jobState.elapsedSeconds),
                    color = p.text,
                    fontSize = 18.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                )
            }
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = p.success,
                trackColor = p.hover,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = p.warning,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Не выключайте зажигание (процесс 2–5 мин)",
                    color = p.warning,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
fun StoreCard(
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = MonjaroTheme.palette
    Surface(
        modifier = modifier,
        color = p.panel,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, borderColor ?: p.border),
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

@Composable
fun StoreTag(
    text: String,
    textColor: Color? = null,
    bgColor: Color? = null,
    borderColor: Color? = null,
) {
    val p = MonjaroTheme.palette
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor ?: p.hover)
            .border(1.dp, borderColor ?: Color.Transparent, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            color = textColor ?: p.accentText,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
fun DexoptBadge(status: DexoptStatus, rawFilter: String? = null) {
    val p = MonjaroTheme.palette
    val (fg, bg, border) = when (status) {
        DexoptStatus.SPEED -> Triple(p.success, p.successBg, p.successBorder)
        DexoptStatus.SPEED_PROFILE -> Triple(p.accentText, p.hover, p.border)
        DexoptStatus.STANDARD -> Triple(p.textDim, p.hover, p.border)
        DexoptStatus.NOT_COMPILED -> Triple(p.warning, p.warningBg, p.warningBorder)
        DexoptStatus.UNKNOWN -> Triple(p.textFaint, p.input, p.border)
    }
    StoreTag(
        text = rawFilter?.uppercase()?.take(14) ?: status.badgeText,
        textColor = fg,
        bgColor = bg,
        borderColor = border,
    )
}

@Composable
fun FilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val p = MonjaroTheme.palette
    Box(
        modifier = Modifier
            .height(36.dp)
            .clip(CircleShape)
            .background(if (selected) p.btnPrimary else p.panel)
            .border(1.dp, if (selected) Color.Transparent else p.border, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) p.onBtnPrimary else p.textDim,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
fun StorePrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color? = null,
    contentColor: Color? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val p = MonjaroTheme.palette
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(40.dp),
        shape = RoundedCornerShape(8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor ?: p.btnPrimary,
            contentColor = contentColor ?: p.onBtnPrimary,
            disabledContainerColor = p.hover,
            disabledContentColor = p.textFaint,
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
    ) {
        if (leadingIcon != null) {
            leadingIcon()
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun StoreSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    textColor: Color? = null,
    borderColor: Color? = null,
) {
    val p = MonjaroTheme.palette
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(40.dp),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, borderColor ?: p.border),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = textColor ?: p.text,
            disabledContentColor = p.textFaint,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun AppIconImage(
    packageName: String,
    fallbackText: String,
    size: Dp,
    loadIcon: suspend (String) -> ImageBitmap?,
) {
    val p = MonjaroTheme.palette
    val icon by produceState<ImageBitmap?>(initialValue = null, packageName) {
        value = loadIcon(packageName)
    }
    val current = icon
    if (current != null) {
        Image(
            bitmap = current,
            contentDescription = fallbackText,
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, p.border, RoundedCornerShape(12.dp)),
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(12.dp))
                .background(p.hover)
                .border(1.dp, p.border, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = fallbackText.take(2).uppercase(),
                color = p.accentText,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}
