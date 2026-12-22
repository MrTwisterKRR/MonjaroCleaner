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
}
