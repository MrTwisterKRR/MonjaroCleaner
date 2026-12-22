package com.monjaro.accelerator.service

import com.monjaro.accelerator.shell.EXIT_MARKER
import com.monjaro.accelerator.shell.LocalAdbClient
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchCommandTest {

    @Test
    fun buildLaunchCommand_detachesStdioAndEscapesExitStatus() {
        val cmd = OptimizationService.buildLaunchCommand("speed", "ru.yandex.yandexnavi")
        assertTrue("Expected nohup in: $cmd", cmd.contains("nohup sh -c"))
        assertTrue("Expected full stdio detachment in: $cmd", cmd.contains("</dev/null >/dev/null 2>&1 &"))
        assertTrue(
            "Expected escaped exit code write in: $cmd",
            cmd.contains("echo \\\$? > /data/local/tmp/mboost_done"),
        )
        assertTrue(cmd.contains("cmd package compile -m speed -f ru.yandex.yandexnavi"))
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
}
