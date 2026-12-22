package com.monjaro.accelerator.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DexoptParserTest {

    @Test
    fun parseSinglePackage_speedStatus() {
        val sample = """
            Dexopt state:
              [ru.yandex.yandexnavi]
                path: /data/app/ru.yandex.yandexnavi-1/base.apk
                  arm64: [status=speed] [reason=cmdline]
        """.trimIndent()

        val info = DexoptParser.parseSinglePackage(sample, "ru.yandex.yandexnavi")
        assertEquals(DexoptStatus.SPEED, info.status)
        assertEquals("speed", info.rawFilter)
        assertEquals("cmdline", info.reason)
        assertEquals("arm64", info.abi)
    }

    @Test
    fun parseSinglePackage_prefersPrimaryAbi() {
        val sample = """
            Dexopt state:
              [ru.yandex.yandexnavi]
                path: /data/app/~~abc/ru.yandex.yandexnavi-xyz/base.apk
                  arm: [status=verify] [reason=install]
                  arm64: [status=speed-profile] [reason=bg-dexopt] [primary-abi]
        """.trimIndent()

        val info = DexoptParser.parseSinglePackage(sample, "ru.yandex.yandexnavi")
        assertEquals(DexoptStatus.SPEED_PROFILE, info.status)
        assertEquals("speed-profile", info.rawFilter)
        assertEquals("bg-dexopt", info.reason)
        assertEquals("arm64", info.abi)
    }

    @Test
    fun parseSinglePackage_greppedSnippet() {
        val grepped = """
            Dexopt state:
              [ru.yandex.yandexnavi]
                path: /data/app/ru.yandex.yandexnavi/base.apk
                  arm64: [status=quicken] [reason=install]
        """.trimIndent()

        val info = DexoptParser.parseSinglePackage(grepped, "ru.yandex.yandexnavi")
        assertEquals(DexoptStatus.STANDARD, info.status)
        assertEquals("quicken", info.rawFilter)
    }

    @Test
    fun parseBulkDexopt_multiplePackages() {
        val bulk = """
            [ru.yandex.yandexnavi]
              path: /data/app/navi/base.apk
                arm64: [status=speed] [reason=cmdline] [primary-abi]
            [com.example.music]
              path: /data/app/music/base.apk
                arm64: [status=verify] [reason=install]
            [com.example.raw]
              path: /data/app/raw/base.apk
                arm64: [status=run-from-apk] [reason=unknown]
        """.trimIndent()

        val map = DexoptParser.parseBulkDexopt(bulk)
        assertEquals(3, map.size)
        assertEquals(DexoptStatus.SPEED, map["ru.yandex.yandexnavi"]?.status)
        assertEquals(DexoptStatus.STANDARD, map["com.example.music"]?.status)
        assertEquals(DexoptStatus.NOT_COMPILED, map["com.example.raw"]?.status)
    }

    @Test
    fun isDex2OatRunning_ignoresGrep() {
        val onlyGrep = "shell 1234 567 0 0 S grep dex2oat\n"
        assertFalse(DexoptParser.isDex2OatRunning(onlyGrep))

        val active = """
            shell 1234 567 0 0 S grep dex2oat
            u0_a123 9988 1 99 0 R /apex/com.android.art/bin/dex2oat64 --zip-fd=5
        """.trimIndent()
        assertTrue(DexoptParser.isDex2OatRunning(active))
    }
}
