package com.monjaro.accelerator.core

object ProtectedPackages {
    private val HARD_PROTECTED_EXACT = setOf(
        "android",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.monjaro.accelerator",
    )

    private val HARD_PROTECTED_PREFIXES = listOf(
        "com.ecarx.",
        "com.geely.",
        "com.gmc.",
        "moe.shizuku.",
        "com.android.",
    )

    /**
     * Default user-editable whitelist: protects navigation, music, CarPlay/DiPlay, and MConfig+
     * from RAM boost force-stops, cache clearing, and freezing.
     */
    val DEFAULT_WHITELIST: Set<String> = linkedSetOf(
        "ru.yandex.yandexnavi",
        "ru.yandex.yandexmaps",
        "ru.dublgis.dgismobile",
        "ru.yandex.music",
        "com.spotify.music",
        "com.vk.music",
        "com.shilapi.xcertplay",
        "com.shihab.diplay",
        "com.mconfig.plus",
    )

    fun isHardProtected(packageName: String): Boolean {
        val pkg = packageName.trim().lowercase()
        if (pkg.isEmpty()) return true
        if (pkg in HARD_PROTECTED_EXACT) return true
        return HARD_PROTECTED_PREFIXES.any { pkg.startsWith(it) }
    }
}
