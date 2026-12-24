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
        assertTrue("Expected inner log redirect in: $cmd", cmd.contains("> /data/local/tmp/mboost_out.log 2>&1;"))
        assertTrue("Expected detached outer stdio in: $cmd", cmd.contains("</dev/null >/dev/null 2>&1 &"))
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
            "12-23 14:52:08.000 777 999 E installd: failed ru.yandex.yandexnavi\n" +
            "12-23 14:52:08.500 500 501 I lmkd: Killing 'dex2oat64' (10635), adj 0\n" +
            "12-23 14:52:08.700 500 501 I lmkd: Killing 'com.other.app' (9999), adj 900\n" +
            "12-23 14:52:09.000 600 601 W PackageDexOptimizer: Failed to dexopt process"
        val filtered = OptimizationService.targetCompilerLines(raw, "ru.yandex.yandexnavi", setOf("10635"))
        assertTrue(filtered.contains("related PID"))
        assertTrue(filtered.contains("failed ru.yandex.yandexnavi"))
        assertTrue(filtered.contains("Killing 'dex2oat64'"))
        assertTrue(filtered.contains("Failed to dexopt process"))
        assertFalse(filtered.contains("unrelated"))
        assertFalse(filtered.contains("com.other.app"))
    }

    @Test
    fun detectActiveCompilerConflict_handlesCleanErrorsAndActiveProcesses() {
        val clean = """
            __PIDOF__
            __PS__
            PID ARGS
            1234 sh -c echo __PIDOF__; pidof dex2oat dex2oat32 dex2oat64
            5678 123456
            9012 com.yandex.music
        """.trimIndent()
        assertNull(OptimizationService.detectActiveCompilerConflict(true, clean))

        val pidofHit = """
            __PIDOF__
            10635 10640
            __PS__
            PID ARGS
        """.trimIndent()
        val pidMsg = OptimizationService.detectActiveCompilerConflict(true, pidofHit)
        assertTrue("Expected PID detail in: $pidMsg", pidMsg != null && pidMsg.contains("10635") && pidMsg.contains("10640"))

        val psDex2Oat = """
            __PIDOF__
            __PS__
            PID ARGS
            7777 /system/bin/dex2oat64 --zip-fd=5
        """.trimIndent()
        val psMsg = OptimizationService.detectActiveCompilerConflict(true, psDex2Oat)
        assertTrue("Expected dex2oat64 detail in: $psMsg", psMsg != null && psMsg.contains("dex2oat64"))

        val psCompile = """
            __PIDOF__
            __PS__
            PID ARGS
            8888 cmd package compile -m speed -f ru.yandex.yandexnavi
        """.trimIndent()
        val compileMsg = OptimizationService.detectActiveCompilerConflict(true, psCompile)
        assertTrue("Expected cmd package compile detail in: $compileMsg", compileMsg != null && compileMsg.contains("cmd package compile"))

        val readErr = OptimizationService.detectActiveCompilerConflict(false, "Соединение ADB закрыто")
        assertTrue("Expected ADB error detail in: $readErr", readErr != null && readErr.contains("Соединение ADB закрыто"))

        val incomplete = OptimizationService.detectActiveCompilerConflict(true, "__PIDOF__\n")
        assertTrue("Expected incomplete message in: $incomplete", incomplete != null && incomplete.contains("Неполный ответ"))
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
