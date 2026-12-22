package com.monjaro.accelerator.core

import android.content.pm.ApplicationInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppFilterTest {

    @Test
    fun isSystemApp_userInstalledApp_returnsFalse() {
        assertFalse(
            AppRepository.isSystemApp(
                flags = 0,
                sourceDir = "/data/app/~~hash/ru.yandex.yandexnavi-1/base.apk",
            )
        )
    }

    @Test
    fun isSystemApp_systemFlag_returnsTrue() {
        assertTrue(
            AppRepository.isSystemApp(
                flags = ApplicationInfo.FLAG_SYSTEM,
                sourceDir = "/data/app/com.example.sys/base.apk",
            )
        )
    }

    @Test
    fun isSystemApp_updatedSystemFlag_returnsTrue() {
        assertTrue(
            AppRepository.isSystemApp(
                flags = ApplicationInfo.FLAG_UPDATED_SYSTEM_APP,
                sourceDir = "/data/app/com.android.chrome-1/base.apk",
            )
        )
    }

    @Test
    fun isSystemApp_preinstalledPartitions_returnTrueEvenWithoutFlags() {
        assertTrue(AppRepository.isSystemApp(0, "/system/priv-app/Settings/Settings.apk"))
        assertTrue(AppRepository.isSystemApp(0, "/system_ext/app/CarUI/CarUI.apk"))
        assertTrue(AppRepository.isSystemApp(0, "/vendor/app/Radio/Radio.apk"))
        assertTrue(AppRepository.isSystemApp(0, "/product/app/Launcher/Launcher.apk"))
        assertTrue(AppRepository.isSystemApp(0, "/odm/app/Cluster/Cluster.apk"))
        assertTrue(AppRepository.isSystemApp(0, "/oem/app/GeelyApp/GeelyApp.apk"))
        assertTrue(AppRepository.isSystemApp(0, "/apex/com.android.art/app/Helper.apk"))
    }
}
