package com.monjaro.accelerator.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

enum class ThemePreference(val label: String) {
    LIGHT("Светлая"),
    DARK("Тёмная"),
    SYSTEM("Авто"),
}

data class MonjaroPalette(
    val isDark: Boolean,
    val bg: Color,
    val panel: Color,
    val border: Color,
    val hover: Color,
    val input: Color,
    val text: Color,
    val textDim: Color,
    val textFaint: Color,
    val accent: Color,
    val accentText: Color,
    val btnPrimary: Color,
    val onBtnPrimary: Color,
    val success: Color,
    val successBg: Color,
    val successBorder: Color,
    val warning: Color,
    val warningBg: Color,
    val warningBorder: Color,
    val danger: Color,
    val dangerBg: Color,
    val dangerBorder: Color,
    val star: Color,
)

// Точная палитра store.monjarodev.ru/store (:root)
val DarkMonjaroPalette = MonjaroPalette(
    isDark = true,
    bg = Color(0xFF111418),
    panel = Color(0xFF191E24),
    border = Color(0xFF2A313A),
    hover = Color(0xFF20262D),
    input = Color(0xFF151A20),
    text = Color(0xFFD5DAE0),
    textDim = Color(0xFFA0A8B2),
    textFaint = Color(0xFF737D89),
    accent = Color(0xFF7189A3),
    accentText = Color(0xFF7189A3),
    btnPrimary = Color(0xFF344A60),
    onBtnPrimary = Color(0xFFFFFFFF),
    success = Color(0xFF34D399),
    successBg = Color(0x1F34D399),
    successBorder = Color(0x4D34D399),
    warning = Color(0xFFFBBF24),
    warningBg = Color(0x1FFBBF24),
    warningBorder = Color(0x4DFBBF24),
    danger = Color(0xFFF87171),
    dangerBg = Color(0x1FF87171),
    dangerBorder = Color(0x4DF87171),
    star = Color(0xFFD2B15B),
)

// Точная палитра store.monjarodev.ru/store (html.light)
val LightMonjaroPalette = MonjaroPalette(
    isDark = false,
    bg = Color(0xFFE4E8ED),
    panel = Color(0xFFEDF0F3),
    border = Color(0xFFCDD4DC),
    hover = Color(0xFFDDE3E9),
    input = Color(0xFFE9EDF1),
    text = Color(0xFF242A31),
    textDim = Color(0xFF57616C),
    textFaint = Color(0xFF7A8591),
    accent = Color(0xFF586F88),
    accentText = Color(0xFF586F88),
    btnPrimary = Color(0xFF556C83),
    onBtnPrimary = Color(0xFFFFFFFF),
    success = Color(0xFF059669),
    successBg = Color(0x1A059669),
    successBorder = Color(0x47059669),
    warning = Color(0xFFD97706),
    warningBg = Color(0x1AD97706),
    warningBorder = Color(0x47D97706),
    danger = Color(0xFFDC2626),
    dangerBg = Color(0x1ADC2626),
    dangerBorder = Color(0x47DC2626),
    star = Color(0xFFB48A2C),
)

val LocalMonjaroPalette = staticCompositionLocalOf { DarkMonjaroPalette }

object MonjaroTheme {
    val palette: MonjaroPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalMonjaroPalette.current
}

private fun buildTypography(p: MonjaroPalette) = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        letterSpacing = (-0.3).sp,
        color = p.text,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        letterSpacing = (-0.2).sp,
        color = p.text,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        color = p.text,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        color = p.textDim,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        color = p.textFaint,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        color = p.text,
    ),
)

@Composable
fun MonjaroBoostTheme(
    preference: ThemePreference = ThemePreference.DARK,
    content: @Composable () -> Unit,
) {
    val useDark = when (preference) {
        ThemePreference.DARK -> true
        ThemePreference.LIGHT -> false
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
    }
    val palette = if (useDark) DarkMonjaroPalette else LightMonjaroPalette

    val colorScheme = if (useDark) {
        darkColorScheme(
            primary = palette.btnPrimary,
            onPrimary = palette.onBtnPrimary,
            secondary = palette.accent,
            onSecondary = palette.onBtnPrimary,
            background = palette.bg,
            onBackground = palette.text,
            surface = palette.panel,
            onSurface = palette.text,
            surfaceVariant = palette.hover,
            onSurfaceVariant = palette.textDim,
            error = palette.danger,
            onError = Color.White,
            outline = palette.border,
        )
    } else {
        lightColorScheme(
            primary = palette.btnPrimary,
            onPrimary = palette.onBtnPrimary,
            secondary = palette.accent,
            onSecondary = palette.onBtnPrimary,
            background = palette.bg,
            onBackground = palette.text,
            surface = palette.panel,
            onSurface = palette.text,
            surfaceVariant = palette.hover,
            onSurfaceVariant = palette.textDim,
            error = palette.danger,
            onError = Color.White,
            outline = palette.border,
        )
    }

    CompositionLocalProvider(LocalMonjaroPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = buildTypography(palette),
            content = content,
        )
    }
}
