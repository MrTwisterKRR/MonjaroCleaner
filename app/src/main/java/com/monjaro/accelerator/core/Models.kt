package com.monjaro.accelerator.core

enum class DexoptStatus(val label: String, val badgeText: String) {
    SPEED("Ускорено (speed)", "SPEED"),
    SPEED_PROFILE("Профиль (speed-profile)", "PROFILE"),
    STANDARD("Обычный режим", "STD"),
    NOT_COMPILED("Без компиляции", "RAW"),
    UNKNOWN("Не проверено", "—"),
}

enum class CompileMode(val flag: String, val title: String, val description: String) {
    SPEED(
        flag = "speed",
        title = "speed (полная AOT)",
        description = "Максимальная плавность меню и быстрый старт. Рекомендуется для Яндекс Навигатора.",
    ),
    SPEED_PROFILE(
        flag = "speed-profile",
        title = "speed-profile",
        description = "Компиляция по профилю использования. Быстрее и занимает меньше памяти.",
    ),
}

data class DexoptInfo(
    val packageName: String,
    val status: DexoptStatus,
    val rawFilter: String?,
    val reason: String?,
    val abi: String?,
    val rawSnippet: String = "",
)

data class AcceleratedRecord(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val lastUpdateTime: Long,
    val acceleratedAtMillis: Long,
    val mode: CompileMode,
)

data class AppEntry(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val versionCode: Long,
    val lastUpdateTime: Long,
    val isSystemApp: Boolean,
    val isInstalled: Boolean,
    val isPinnedYandex: Boolean = false,
    val dexoptInfo: DexoptInfo = DexoptInfo(packageName, DexoptStatus.UNKNOWN, null, null, null),
    val record: AcceleratedRecord? = null,
    val needsReoptimization: Boolean = false,
    val driftReason: String? = null,
    val apkSizeBytes: Long = 0L,
    val isFrozen: Boolean = false,
    val isWhitelisted: Boolean = false,
    val lastLaunchMs: Long? = null,
    val uid: Int = 0,
)
