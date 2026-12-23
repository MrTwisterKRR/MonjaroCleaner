package com.monjaro.accelerator.update

import org.json.JSONObject

data class ReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val body: String,
    val htmlUrl: String,
    val apkUrl: String,
    val apkName: String,
    val apkSizeBytes: Long,
    val sha256Url: String? = null,
    val sha256FromBody: String? = null,
    val publishedAt: String? = null,
)

sealed class UpdatePhase {
    data object Idle : UpdatePhase()
    data object Checking : UpdatePhase()
    data class UpToDate(val checkedAtMillis: Long) : UpdatePhase()
    data class Available(val release: ReleaseInfo) : UpdatePhase()
    data class Downloading(
        val release: ReleaseInfo,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : UpdatePhase() {
        val progress: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class Verifying(val release: ReleaseInfo) : UpdatePhase()
    data class Installing(val release: ReleaseInfo, val silent: Boolean) : UpdatePhase()
    data class Error(val message: String, val release: ReleaseInfo? = null) : UpdatePhase()
}

object UpdateLogic {
    private val SHA256_HEX_REGEX = Regex("\\b([0-9a-fA-F]{64})\\b")
    private val BODY_SHA_REGEX = Regex("SHA-256:?\\s*`?([0-9a-fA-F]{64})`?", RegexOption.IGNORE_CASE)

    fun normalizeVersion(raw: String): String {
        return raw.trim().removePrefix("v").removePrefix("V").trim()
    }

    /**
     * Numeric dot-separated semver comparison.
     * Pre-release suffixes (e.g. "-beta", "-rc1") sort lower than the same clean version.
     */
    fun compareVersions(a: String, b: String): Int {
        val normA = normalizeVersion(a)
        val normB = normalizeVersion(b)

        val coreA = normA.substringBefore('-')
        val coreB = normB.substringBefore('-')
        val preA = normA.substringAfter('-', "")
        val preB = normB.substringAfter('-', "")

        val partsA = coreA.split('.').map { it.toIntOrNull() ?: 0 }
        val partsB = coreB.split('.').map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(partsA.size, partsB.size)

        for (i in 0 until maxLen) {
            val va = partsA.getOrElse(i) { 0 }
            val vb = partsB.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }

        return when {
            preA.isEmpty() && preB.isNotEmpty() -> 1
            preA.isNotEmpty() && preB.isEmpty() -> -1
            else -> preA.compareTo(preB)
        }
    }

    fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
        return compareVersions(remoteTag, currentVersion) > 0
    }

    fun parseLatestRelease(json: String): ReleaseInfo? {
        return try {
            val root = JSONObject(json)
            if (root.optBoolean("draft", false) || root.optBoolean("prerelease", false)) {
                return null
            }

            val tag = root.optString("tag_name").trim()
            if (tag.isEmpty()) return null

            val assets = root.optJSONArray("assets") ?: return null
            var apkName = ""
            var apkUrl = ""
            var apkSize = 0L
            var shaUrl: String? = null

            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name").trim()
                val url = asset.optString("browser_download_url").trim()
                val size = asset.optLong("size", 0L)
                if (url.isEmpty()) continue

                when {
                    name.endsWith(".apk", ignoreCase = true) -> {
                        val isPreferred = name.startsWith("MonjaroCleaner", ignoreCase = true)
                        if (apkUrl.isEmpty() || isPreferred) {
                            apkName = name
                            apkUrl = url
                            apkSize = size
                        }
                    }
                    name.endsWith(".sha256", ignoreCase = true) -> {
                        if (shaUrl == null || name.startsWith("MonjaroCleaner", ignoreCase = true)) {
                            shaUrl = url
                        }
                    }
                }
            }

            if (apkUrl.isEmpty()) return null

            val body = root.optString("body", "")
            val shaFromBody = BODY_SHA_REGEX.find(body)?.groupValues?.getOrNull(1)?.lowercase()
            val title = root.optString("name", tag).ifBlank { tag }
            val htmlUrl = root.optString("html_url", "")
            val publishedAt = root.optString("published_at").takeIf { it.isNotBlank() }

            ReleaseInfo(
                tagName = tag,
                versionName = normalizeVersion(tag),
                title = title,
                body = body.trim(),
                htmlUrl = htmlUrl,
                apkUrl = apkUrl,
                apkName = apkName,
                apkSizeBytes = apkSize,
                sha256Url = shaUrl,
                sha256FromBody = shaFromBody,
                publishedAt = publishedAt,
            )
        } catch (_: Exception) {
            null
        }
    }

    fun parseSha256Text(raw: String): String? {
        return SHA256_HEX_REGEX.find(raw)?.groupValues?.getOrNull(1)?.lowercase()
    }

    fun buildSilentInstallCommand(
        sourceApkPath: String,
        packageName: String,
        activityName: String,
    ): String {
        val escapedSrc = sourceApkPath.replace("'", "'\\''")
        val tmpPath = "/data/local/tmp/mcleaner_upd.apk"
        return "sh -c 'nohup sh -c \"cp '\\''$escapedSrc'\\'' $tmpPath && pm install -r $tmpPath && rm -f $tmpPath && am start -n $packageName/$activityName\" </dev/null >/dev/null 2>&1 &'"
    }
}
