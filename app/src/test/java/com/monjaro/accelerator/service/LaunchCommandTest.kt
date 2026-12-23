package com.monjaro.accelerator.service

import com.monjaro.accelerator.core.CompileMode
import com.monjaro.accelerator.shell.EXIT_MARKER
import com.monjaro.accelerator.shell.LocalAdbClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchCommandTest {

    @Test
    fun buildLaunchCommand_detachesStdioAndEscapesExitStatus() {
        val cmd = OptimizationService.buildLaunchCommand("speed", "ru.yandex.yandexnavi")
        assertTrue("Expected nohup in: $cmd", cmd.contains("nohup sh -c"))
        assertTrue("Expected full stdio detachment in: $cmd", cmd.contains("</dev/null >/data/local/tmp/mboost_out.log 2>&1 &"))
        assertTrue(
            "Expected escaped exit code write in: $cmd",
            cmd.contains("echo \\\$? > /data/local/tmp/mboost_done"),
        )
        assertTrue(cmd.contains("cmd package compile -m speed -f ru.yandex.yandexnavi"))
    }

    @Test
    fun actualDoneCode_notJustMarkerPresence() {
        assertEquals(0, OptimizationService.parseDoneExit("DONE:0\n"))
        assertEquals(1, OptimizationService.parseDoneExit("DONE:1\n"))
        assertNull(OptimizationService.parseDoneExit("RUNNING\n"))
        assertNull(OptimizationService.parseDoneExit("DONE:\n"))
    }

    @Test
    fun completeExitMarkerRegex_matchesCompletedLinesOnly() {
        val regex = LocalAdbClient.COMPLETE_EXIT_MARKER_REGEX
        assertTrue(regex.containsMatchIn("ok\n${EXIT_MARKER}0\n"))
        assertTrue(regex.containsMatchIn("ok\r\n${EXIT_MARKER}127\r\n"))
        assertTrue(regex.containsMatchIn("${EXIT_MARKER}-1\n"))
        assertFalse(regex.containsMatchIn("partial\n$EXIT_MARKER"))
        assertFalse(regex.containsMatchIn("partial\n${EXIT_MARKER}0"))
    }

    @Test
    fun estimateCompileSeconds_scalesByApkSizeAndMode() {
        val mb100 = 100L * 1024L * 1024L
        val speedEst = OptimizationService.estimateCompileSeconds(mb100, CompileMode.SPEED)
        val profileEst = OptimizationService.estimateCompileSeconds(mb100, CompileMode.SPEED_PROFILE)
        assertEquals(240, speedEst)
        assertEquals(75, profileEst)
        assertEquals(25, OptimizationService.estimateCompileSeconds(1L * 1024L * 1024L, CompileMode.SPEED))
        assertEquals(420, OptimizationService.estimateCompileSeconds(500L * 1024L * 1024L, CompileMode.SPEED))
    }

    @Test
    fun parseDex2OatTelemetry_extractsCpuAndRss() {
        val psOut = """
            RUNNING
            12.3 102400 grep dex2oat
            210.5 399360 dex2oat64
            35.0 10240 cmd
        """.trimIndent()
        assertEquals("CPU ~2.11 ядра (среднее ps) · ОЗУ 390 МБ", OptimizationService.parseDex2OatTelemetry(psOut))
        assertNull(OptimizationService.parseDex2OatTelemetry("RUNNING\n0.0 1024 grep dex2oat\n"))
    }
}
