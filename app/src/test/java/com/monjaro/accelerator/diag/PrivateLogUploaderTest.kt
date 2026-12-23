package com.monjaro.accelerator.diag

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateLogUploaderTest {

    @Test
    fun diagnosticTokenFormat_doesNotAllowOtherCredentialSchemes() {
        assertTrue(DiagnosticTokenStore.validToken("github_pat_" + "A".repeat(30)))
        assertTrue(DiagnosticTokenStore.validToken("ghp_" + "a".repeat(36)))
        assertFalse(DiagnosticTokenStore.validToken("Bearer example"))
        assertFalse(DiagnosticTokenStore.validToken("github_pat_short"))
        assertFalse(DiagnosticTokenStore.validToken("github_pat_" + "a".repeat(30) + " "))
    }

    @Test
    fun parseRepoSlug_validatesFormat() {
        assertEquals("MrTwisterKRR" to "MonjaroCleaner-Logs", PrivateLogUploader.parseRepoSlug("MrTwisterKRR/MonjaroCleaner-Logs"))
        assertNull(PrivateLogUploader.parseRepoSlug("invalid"))
        assertNull(PrivateLogUploader.parseRepoSlug("a/b/c"))
        assertNull(PrivateLogUploader.parseRepoSlug("https://github.com/a/b"))
    }

    @Test
    fun redactSecrets_masksGitHubTokensAndBearerHeaders() {
        val sample = "token1=ghp_1234567890abcdefghij1234 token2=github_pat_11ABCDEFGH_0123456789 auth=Bearer mySecretTokenValue123"
        val redacted = PrivateLogUploader.redactSecrets(sample)
        assertFalse(redacted.contains("ghp_1234567890"))
        assertFalse(redacted.contains("github_pat_11ABCDEFGH"))
        assertFalse(redacted.contains("mySecretTokenValue123"))
        assertTrue(redacted.contains("[REDACTED_GH_TOKEN]"))
        assertTrue(redacted.contains("[REDACTED_GH_PAT]"))
        assertTrue(redacted.contains("Bearer [REDACTED]"))
    }

    @Test
    fun buildIssuePayload_producesValidGitHubJson() {
        val json = PrivateLogUploader.buildIssuePayload(
            title = "Crash v2.1.1",
            body = "Stacktrace line 1",
            labels = listOf("crash", "auto"),
        )
        val obj = JSONObject(json)
        assertEquals("Crash v2.1.1", obj.getString("title"))
        assertEquals("Stacktrace line 1", obj.getString("body"))
        assertEquals(2, obj.getJSONArray("labels").length())
        assertNotNull(obj.getJSONArray("labels").getString(0))
    }
}
