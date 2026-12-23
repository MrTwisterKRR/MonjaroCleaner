package com.monjaro.accelerator.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monjaro.accelerator.BuildConfig
import com.monjaro.accelerator.core.SystemParsers
import com.monjaro.accelerator.ui.theme.MonjaroTheme
import com.monjaro.accelerator.update.ReleaseInfo
import com.monjaro.accelerator.update.UpdatePhase

@Composable
fun UpdateBanner(
    release: ReleaseInfo,
    onOpen: () -> Unit,
    onLater: () -> Unit,
) {
    val p = MonjaroTheme.palette
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = p.panel,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, p.successBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.SystemUpdate,
                contentDescription = null,
                tint = p.success,
                modifier = Modifier.size(22.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Доступно обновление ${release.tagName}",
                        color = p.text,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    StoreTag(
                        text = SystemParsers.formatBytes(release.apkSizeBytes),
                        textColor = p.success,
                        bgColor = p.successBg,
                        borderColor = p.successBorder,
                    )
                }
                Text(
                    text = "Текущая версия v${BuildConfig.VERSION_NAME} → новая ${release.tagName}",
                    color = p.textDim,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            StoreSecondaryButton(text = "Позже", onClick = onLater)
            StorePrimaryButton(text = "Обновить", onClick = onOpen)
        }
    }
}

@Composable
fun UpdateDialog(
    phase: UpdatePhase,
    isSilentChannelConnected: Boolean,
    onInstall: () -> Unit,
    onSkip: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = MonjaroTheme.palette
    val release = when (phase) {
        is UpdatePhase.Available -> phase.release
        is UpdatePhase.Downloading -> phase.release
        is UpdatePhase.Verifying -> phase.release
        is UpdatePhase.Installing -> phase.release
        is UpdatePhase.Error -> phase.release
        else -> null
    } ?: return

    val canDismiss = phase !is UpdatePhase.Downloading && phase !is UpdatePhase.Verifying

    Dialog(
        onDismissRequest = { if (canDismiss) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 580.dp),
            color = p.panel,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, p.border),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = release.title,
                            color = p.text,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "v${BuildConfig.VERSION_NAME} → ${release.tagName} · ${SystemParsers.formatBytes(release.apkSizeBytes)}",
                            color = p.textDim,
                            fontSize = 14.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    StoreTag(
                        text = if (isSilentChannelConnected) "Тихая установка" else "Установщик Android",
                        textColor = if (isSilentChannelConnected) p.success else p.accentText,
                        bgColor = if (isSilentChannelConnected) p.successBg else p.hover,
                        borderColor = if (isSilentChannelConnected) p.successBorder else p.border,
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 80.dp, max = 260.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.input)
                        .border(1.dp, p.border, RoundedCornerShape(10.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                ) {
                    Text(
                        text = release.body.ifBlank { "Улучшения стабильности и исправления ошибок." },
                        color = p.textDim,
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                    )
                }

                when (phase) {
                    is UpdatePhase.Downloading -> {
                        val pct = (phase.progress * 100).toInt()
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LinearProgressIndicator(
                                progress = { phase.progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(5.dp)),
                                color = p.success,
                                trackColor = p.hover,
                            )
                            Text(
                                text = "Загрузка: $pct% · ${SystemParsers.formatBytes(phase.downloadedBytes)} / ${SystemParsers.formatBytes(phase.totalBytes)}",
                                color = p.textDim,
                                fontSize = 14.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }

                    is UpdatePhase.Verifying -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(5.dp)),
                                color = p.accent,
                                trackColor = p.hover,
                            )
                            Text(
                                text = "Проверка SHA-256 и подписи APK...",
                                color = p.accentText,
                                fontSize = 14.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }

                    is UpdatePhase.Installing -> {
                        Text(
                            text = if (phase.silent) {
                                "Идёт тихая установка — приложение перезапустится автоматически..."
                            } else {
                                "Открыт системный установщик Android — подтвердите обновление."
                            },
                            color = p.success,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }

                    is UpdatePhase.Error -> {
                        Text(
                            text = phase.message,
                            color = p.danger,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }

                    else -> Unit
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (phase is UpdatePhase.Available) {
                        StoreSecondaryButton(
                            text = "Пропустить",
                            onClick = { onSkip(release.tagName) },
                        )
                    }
                    StoreSecondaryButton(
                        text = "Закрыть",
                        enabled = canDismiss,
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                    if (phase is UpdatePhase.Available || phase is UpdatePhase.Error) {
                        StorePrimaryButton(
                            text = if (phase is UpdatePhase.Error) "Повторить" else "Скачать и установить",
                            onClick = onInstall,
                            modifier = Modifier.weight(1.5f),
                        )
                    }
                }
            }
        }
    }
}
