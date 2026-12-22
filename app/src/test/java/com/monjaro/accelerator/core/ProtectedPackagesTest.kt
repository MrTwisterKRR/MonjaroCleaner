package com.monjaro.accelerator.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtectedPackagesTest {

    @Test
    fun hardProtected_blocksCarAndSystemPackages() {
        assertTrue(ProtectedPackages.isHardProtected("com.ecarx.carservice"))
        assertTrue(ProtectedPackages.isHardProtected("com.geely.hmi.launcher"))
        assertTrue(ProtectedPackages.isHardProtected("com.gmc.settings"))
        assertTrue(ProtectedPackages.isHardProtected("moe.shizuku.privileged.api"))
        assertTrue(ProtectedPackages.isHardProtected("com.android.settings"))
        assertTrue(ProtectedPackages.isHardProtected("android"))
        assertTrue(ProtectedPackages.isHardProtected("com.google.android.gms"))
        assertTrue(ProtectedPackages.isHardProtected("com.monjaro.accelerator"))
    }

    @Test
    fun hardProtected_allowsThirdPartyUserApps() {
        assertFalse(ProtectedPackages.isHardProtected("ru.yandex.yandexnavi"))
        assertFalse(ProtectedPackages.isHardProtected("ru.yandex.music"))
        assertFalse(ProtectedPackages.isHardProtected("org.videolan.vlc"))
        assertFalse(ProtectedPackages.isHardProtected("com.spotify.music"))
    }

    @Test
    fun defaultWhitelist_protectsNavigationAndMusic() {
        assertTrue(ProtectedPackages.DEFAULT_WHITELIST.contains("ru.yandex.yandexnavi"))
        assertTrue(ProtectedPackages.DEFAULT_WHITELIST.contains("ru.yandex.music"))
        assertTrue(ProtectedPackages.DEFAULT_WHITELIST.contains("ru.dublgis.dgismobile"))
        assertTrue(ProtectedPackages.DEFAULT_WHITELIST.contains("com.mconfig.plus"))
    }
}
