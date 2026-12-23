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
    fun verifyIsNotResetAndOnlyRealResultSucceeds() {
        val cmd = OptimizationService.buildLaunchCommand("verify", "ru.yandex.yandexnavi")
        assertTrue(cmd.contains("cmd package compile -m verify -f ru.yandex.yandexnavi"))
        assertFalse(cmd.contains("--reset"))
        assertTrue(OptimizationService.compilerResultVerified(0, true, "verify", listOf("verify", "verify"), "Success"))
        assertFalse(OptimizationService.compilerResultVerified(0, true, "verify", listOf("speed"), "Success"))
        assertFalse(OptimizationService.compilerResultVerified(1, true, "speed", listOf("speed"), "Failure: package could not be compiled"))
        assertFalse(OptimizationService.compilerResultVerified(0, true, "speed", listOf("speed"), "Failure: package could not be compiled"))
        assertFalse(OptimizationService.compilerResultVerified(null, true, "speed-profile", listOf("speed-profile"), ""))
        assertFalse(OptimizationService.compilerResultVerified(0, true, "speed-profile", listOf("run-from-apk"), "Success"))
        assertFalse(OptimizationService.compilerResultVerified(0, false, "speed", listOf("speed"), "Success"))
    }

    @Test
    fun remainingEstimateNeverInventsCompletion() {
        assertEquals(60, OptimizationService.remainingEstimate(360, 300))
        assertNull(OptimizationService.remainingEstimate(360, 360))
        assertNull(OptimizationService.remainingEstimate(360, 400))
    }

    @Test
    fun targetCompilerLogExcludesUnrelatedProcesses() {
        val raw = "12-23 14:52:06.966 10635 11318 I dex2oat: related PID\n" +
            "12-23 14:52:07.000 888 999 E dex2oat: unrelated\n" +
            "12-23 14:52:08.000 777 999 E installd: failed ru.yandex.yandexnavi"
        val filtered = OptimizationService.targetCompilerLines(raw, "ru.yandex.yandexnavi", setOf("10635"))
        assertTrue(filtered.contains("related PID"))
        assertTrue(filtered.contains("failed ru.yandex.yandexnavi"))
        assertFalse(filtered.contains("unrelated"))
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
