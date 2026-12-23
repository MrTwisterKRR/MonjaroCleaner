package com.monjaro.accelerator.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemParsersTest {

    @Test
    fun parseMemInfo_readsTotalAndAvailable() {
        val sample = """
            MemTotal:        12000000 kB
            MemFree:          1500000 kB
            MemAvailable:     5000000 kB
            Buffers:           200000 kB
            Cached:           3000000 kB
        """.trimIndent()
        val snap = SystemParsers.parseMemInfo(sample)
        assertNotNull(snap)
        assertEquals(12000000L * 1024L, snap!!.totalBytes)
        assertEquals(5000000L * 1024L, snap.availableBytes)
        assertEquals(7000000L * 1024L, snap.usedBytes)
    }

    @Test
    fun parseProcStat_andComputeDelta_returnsCorePercentages() {
        val s1 = SystemParsers.parseProcStat(
            """
            cpu  100 0 100 800 0 0 0 0
            cpu0 50 0 50 400 0 0 0 0
            cpu1 50 0 50 400 0 0 0 0
            """.trimIndent()
        )!!
        val s2 = SystemParsers.parseProcStat(
            """
            cpu  200 0 100 900 0 0 0 0
            cpu0 150 0 50 400 0 0 0 0
            cpu1 50 0 50 500 0 0 0 0
            """.trimIndent()
        )!!
        val report = SystemParsers.computeCpuDelta(s1, s2)
        assertEquals(50, report.totalPercent)
        assertEquals(listOf(100, 0), report.corePercents)
    }

    @Test
    fun parseEmmcHealth_decodesLifeTimeAndPreEol() {
        val probe = """
            /sys/block/mmcblk0/device/life_time: 0x01 0x02
            /sys/block/mmcblk0/device/pre_eol_info: 0x01
        """.trimIndent()
        val health = SystemParsers.parseEmmcHealth(probe)
        assertEquals("0–10%", health.lifeTimeA)
        assertEquals("10–20%", health.lifeTimeB)
        assertEquals(EmmcReserveState.NORMAL, health.reserveState)

        val warn = SystemParsers.parseEmmcHealth("/sys/devices/platform/ufs/health_descriptor/eol_info: 0x02")
        assertEquals(EmmcReserveState.WARNING, warn.reserveState)

        val crit = SystemParsers.parseEmmcHealth("/sys/devices/platform/ufs/health_descriptor/eol_info: 0x03")
        assertEquals(EmmcReserveState.CRITICAL, crit.reserveState)
    }

    @Test
    fun parseDuFolders_sortsDescending() {
        val out = """
            1024	/sdcard/Music
            40960	/sdcard/Download
            512	/sdcard/DCIM
        """.trimIndent()
        val items = SystemParsers.parseDuFolders(out)
        assertEquals(3, items.size)
        assertEquals("Download", items[0].name)
        assertEquals(40960L * 1024L, items[0].sizeBytes)
        assertEquals("DCIM", items[2].name)
    }

    @Test
    fun parseLaunchTotalTime_extractsMillis() {
        val out = """
            Starting: Intent { cmp=ru.yandex.yandexnavi/.core.NavigatorActivity }
            Status: ok
            TotalTime: 1842
            WaitTime: 1860
            Complete
        """.trimIndent()
        assertEquals(1842L, SystemParsers.parseLaunchTotalTime(out))
    }

    @Test
    fun parseVoldTrim_filtersTrimLines() {
        val out = """
            I vold    : Starting trim of /data
            I vold    : Trimmed 12345678 bytes on /data in 420 ms
            I vold    : Unrelated log line
        """.trimIndent()
        val lines = SystemParsers.parseVoldTrim(out)
        assertEquals(2, lines.size)
        assertTrue(lines[1].contains("Trimmed 12345678"))
    }

    @Test
    fun parseCrashLog_extractsCrashEntries() {
        val raw = """
            12-22 14:10:05.123  1234  1234 E AndroidRuntime: Process: com.example.buggy, PID: 1234
            12-22 14:10:05.124  1234  1234 E AndroidRuntime: java.lang.NullPointerException: boom
        """.trimIndent()
        val crashes = SystemParsers.parseCrashLog(raw)
        assertEquals(1, crashes.size)
        assertEquals("com.example.buggy", crashes[0].process)
        assertTrue(crashes[0].summary.contains("NullPointerException"))
    }

    @Test
    fun parseSizeTokenToBytes_handlesUnits() {
        assertEquals(412L * 1024L * 1024L, SystemParsers.parseSizeTokenToBytes("412M"))
        assertEquals((1.5 * 1024.0 * 1024.0 * 1024.0).toLong(), SystemParsers.parseSizeTokenToBytes("1.5G"))
        assertEquals(512L * 1024L, SystemParsers.parseSizeTokenToBytes("512K"))
        assertEquals(1024L * 1024L, SystemParsers.parseSizeTokenToBytes("1024"))
    }

    @Test
    fun parseTopCommandOutput_standardToyboxTop() {
        val raw = """
            Tasks: 312 total, 2 running, 310 sleeping
              PID USER         PR  NI VIRT  RES  SHR S[%CPU] %MEM     TIME+ ARGS
             1420 system       18  -2 5.4G 412M 210M S 45.2  3.4  12:34.56 system_server
             8821 u0_a145      20   0 4.2G 680M 190M R 185.0 5.6   8:01.20 ru.yandex.yandexnavi
              112 root         20   0    0    0    0 S  0.0  0.0   0:00.12 [kworker/0:1]
             9120 shell        20   0  12M 3.2M 2.1M R  4.5  0.0   0:00.05 top -b -n 1
        """.trimIndent()
        val list = SystemParsers.parseTopCommandOutput(raw, limit = 10)
        assertEquals(2, list.size)
        assertEquals("ru.yandex.yandexnavi", list[0].name)
        assertEquals(185.0f, list[0].cpuPercent, 0.01f)
        assertEquals("system_server", list[1].name)
    }

    @Test
    fun parseTopCommandOutput_compactFourColumnTop() {
        val raw = """
              PID %CPU  RES ARGS
             5500 212.5 512M dex2oat64 --zip-fd=5
             1001  14.2 128M surfaceflinger
               23   0.0   0K [ksoftirqd/2]
        """.trimIndent()
        val list = SystemParsers.parseTopCommandOutput(raw, limit = 10)
        assertEquals(2, list.size)
        assertEquals("dex2oat64", list[0].name)
        assertEquals("surfaceflinger", list[1].name)
    }

    @Test
    fun parseTopCommandOutput_psFallbackSkipsZeroRssKernelThreads() {
        val raw = """
              PID %CPU   RSS NAME
                1  2.8  6144 init
                2  0.0     0 kthreadd
                3  0.0     0 [kworker/0:0]
             4210 38.4 390000 ru.yandex.yandexnavi
        """.trimIndent()
        val list = SystemParsers.parseTopCommandOutput(raw, limit = 10)
        assertEquals(2, list.size)
        assertEquals("ru.yandex.yandexnavi", list[0].name)
        assertEquals("init", list[1].name)
    }
}
