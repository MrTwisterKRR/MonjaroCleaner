package com.monjaro.accelerator.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateLogicTest {

    @Test
    fun compareVersions_handlesNumericAndPrerelease() {
        assertTrue(UpdateLogic.isNewerVersion("v2.1.0", "2.0.0"))
        assertTrue(UpdateLogic.isNewerVersion("v2.10.0", "2.2.0"))
        assertFalse(UpdateLogic.isNewerVersion("v2.0.0", "2.0.0"))
        assertFalse(UpdateLogic.isNewerVersion("v1.9.9", "2.0.0"))
        assertTrue(UpdateLogic.compareVersions("2.0.0", "2.0.0-beta") > 0)
        assertTrue(UpdateLogic.compareVersions("2.0.1-rc1", "2.0.0") > 0)
    }

    @Test
    fun parseLatestRelease_extractsApkSha256AndNotes() {
        val sha = "b801dc831e2e4bb1fb5aca1b837ad1280bbc7c4e86dc203d85b469e90b48a124"
        val json = """
            {
              "tag_name": "v2.1.0",
              "name": "MonjaroCleaner v2.1.0",
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/MrTwisterKRR/MonjaroCleaner/releases/tag/v2.1.0",
              "published_at": "2026-12-22T12:00:00Z",
              "body": "Добавлено автообновление.\nSHA-256: `$sha`",
              "assets": [
                {
                  "name": "MonjaroCleaner-v2.1.0.apk",
                  "size": 17200000,
                  "browser_download_url": "https://github.com/MrTwisterKRR/MonjaroCleaner/releases/download/v2.1.0/MonjaroCleaner-v2.1.0.apk"
                },
                {
                  "name": "MonjaroCleaner-v2.1.0.apk.sha256",
                  "size": 92,
                  "browser_download_url": "https://github.com/MrTwisterKRR/MonjaroCleaner/releases/download/v2.1.0/MonjaroCleaner-v2.1.0.apk.sha256"
                }
              ]
            }
        """.trimIndent()

        val release = UpdateLogic.parseLatestRelease(json)
        assertNotNull(release)
        assertEquals("v2.1.0", release!!.tagName)
        assertEquals("2.1.0", release.versionName)
        assertEquals("MonjaroCleaner-v2.1.0.apk", release.apkName)
        assertEquals(17200000L, release.apkSizeBytes)
        assertEquals(sha, release.sha256FromBody)
        assertNotNull(release.sha256Url)
    }

    @Test
    fun parseLatestRelease_skipsDraftAndPrerelease() {
        val draftJson = """{"tag_name":"v3.0.0","draft":true,"prerelease":false,"assets":[]}"""
        val preJson = """{"tag_name":"v3.0.0-beta","draft":false,"prerelease":true,"assets":[]}"""
        assertNull(UpdateLogic.parseLatestRelease(draftJson))
        assertNull(UpdateLogic.parseLatestRelease(preJson))
    }

    @Test
    fun parseSha256Text_extractsFirstHexDigest() {
        val digest = "a1b2c3d4e5f60718293a4b5c6d7e8f901234567890abcdef1234567890abcdef"
        assertEquals(digest, UpdateLogic.parseSha256Text("$digest  MonjaroCleaner-v2.1.0.apk\n"))
        assertNull(UpdateLogic.parseSha256Text("not a hash"))
    }

    @Test
    fun buildSilentInstallCommand_detachesWithNohupAndRelaunches() {
        val cmd = UpdateLogic.buildSilentInstallCommand(
            sourceApkPath = "/sdcard/Android/data/com.monjaro.accelerator/files/updates/app.apk",
            packageName = "com.monjaro.accelerator",
            activityName = ".MainActivity",
        )
        assertTrue(cmd.contains("nohup sh -c"))
        assertTrue(cmd.contains("pm install -r /data/local/tmp/mcleaner_upd.apk"))
        assertTrue(cmd.contains("am start -n com.monjaro.accelerator/.MainActivity"))
        assertTrue(cmd.contains("</dev/null >/dev/null 2>&1 &"))
    }
}
