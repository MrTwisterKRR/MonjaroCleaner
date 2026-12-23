package com.monjaro.accelerator.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import com.monjaro.accelerator.BuildConfig
import com.monjaro.accelerator.shell.ShellManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class UpdateManager(
    private val context: Context,
    private val shellManager: ShellManager,
) {
    private val _state = MutableStateFlow<UpdatePhase>(UpdatePhase.Idle)
    val state: StateFlow<UpdatePhase> = _state.asStateFlow()

    suspend fun checkForUpdates(
        silent: Boolean = false,
        skippedTag: String? = null,
    ): UpdatePhase = withContext(Dispatchers.IO) {
        if (!silent) {
            _state.value = UpdatePhase.Checking
        }

        val maxAttempts = if (silent) 3 else 1
        var lastError: String? = null

        for (attempt in 1..maxAttempts) {
            try {
                val json = fetchText(LATEST_RELEASE_URL, accept = "application/vnd.github+json")
                val release = UpdateLogic.parseLatestRelease(json)
                if (release == null) {
                    val phase = UpdatePhase.UpToDate(System.currentTimeMillis())
                    if (!silent) _state.value = phase
                    return@withContext phase
                }

                if (UpdateLogic.isNewerVersion(release.tagName, BuildConfig.VERSION_NAME)) {
                    if (silent && skippedTag != null && skippedTag.equals(release.tagName, ignoreCase = true)) {
                        return@withContext _state.value
                    }
                    val phase = UpdatePhase.Available(release)
                    _state.value = phase
                    return@withContext phase
                }

                val phase = UpdatePhase.UpToDate(System.currentTimeMillis())
                _state.value = phase
                return@withContext phase
            } catch (e: Exception) {
                lastError = e.message ?: "Ошибка сети"
                if (silent && attempt < maxAttempts) {
                    delay(10_000L)
                }
            }
        }

        if (silent) {
            return@withContext _state.value
        }
        val err = UpdatePhase.Error("Не удалось проверить обновления: ${lastError ?: "нет сети"}")
        _state.value = err
        err
    }

    suspend fun downloadAndInstall(release: ReleaseInfo) = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val safeFileName = release.apkName.replace(Regex("[^a-zA-Z0-9._-]+"), "_")
        val apkFile = File(updatesDir, safeFileName)
        val tmpFile = File(updatesDir, "$safeFileName.part")

        try {
            _state.value = UpdatePhase.Downloading(release, 0L, release.apkSizeBytes)
            downloadWithRedirects(release.apkUrl, tmpFile) { read, total ->
                _state.value = UpdatePhase.Downloading(
                    release = release,
                    downloadedBytes = read,
                    totalBytes = if (total > 0L) total else release.apkSizeBytes,
                )
            }
            if (apkFile.exists()) apkFile.delete()
            if (!tmpFile.renameTo(apkFile)) {
                tmpFile.copyTo(apkFile, overwrite = true)
                tmpFile.delete()
            }

            _state.value = UpdatePhase.Verifying(release)

            val expectedSha = resolveExpectedSha256(release)
            val actualSha = computeSha256(apkFile)
            if (expectedSha != null && !actualSha.equals(expectedSha, ignoreCase = true)) {
                apkFile.delete()
                _state.value = UpdatePhase.Error(
                    "Контрольная сумма SHA-256 не совпала — установка отменена",
                    release,
                )
                return@withContext
            }

            val signatureError = verifyApkIdentityAndSignature(apkFile)
            if (signatureError != null) {
                apkFile.delete()
                _state.value = UpdatePhase.Error(signatureError, release)
                return@withContext
            }

            if (shellManager.connectionState.value.isConnected) {
                val extDir = context.getExternalFilesDir("updates")?.apply { mkdirs() }
                if (extDir != null) {
                    val extFile = File(extDir, safeFileName)
                    apkFile.copyTo(extFile, overwrite = true)
                    val copySha = computeSha256(extFile)
                    if (!copySha.equals(actualSha, ignoreCase = true)) {
                        extFile.delete()
                        _state.value = UpdatePhase.Error("Файл повредился при копировании", release)
                        return@withContext
                    }
                    _state.value = UpdatePhase.Installing(release, silent = true)
                    val cmd = UpdateLogic.buildSilentInstallCommand(
                        sourceApkPath = extFile.absolutePath,
                        packageName = context.packageName,
                        activityName = ".MainActivity",
                    )
                    shellManager.exec(cmd, timeoutMs = 15_000L)
                    return@withContext
                }
            }

            // Fallback: standard Android system installer via FileProvider
            _state.value = UpdatePhase.Installing(release, silent = false)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
        } catch (e: Exception) {
            tmpFile.delete()
            _state.value = UpdatePhase.Error(
                "Ошибка обновления: ${e.message ?: "неизвестная ошибка"}",
                release,
            )
        }
    }

    fun resetToAvailable(release: ReleaseInfo) {
        _state.value = UpdatePhase.Available(release)
    }

    private fun resolveExpectedSha256(release: ReleaseInfo): String? {
        release.sha256Url?.let { url ->
            runCatching {
                val text = fetchText(url, accept = "text/plain")
                UpdateLogic.parseSha256Text(text)
            }.getOrNull()?.let { return it }
        }
        return release.sha256FromBody
    }

    private fun fetchText(urlString: String, accept: String): String {
        val conn = openWithRedirects(urlString, accept = accept)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadWithRedirects(
        urlString: String,
        target: File,
        onProgress: (Long, Long) -> Unit,
    ) {
        val conn = openWithRedirects(urlString, accept = "application/octet-stream")
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code при скачивании APK")
            }
            val total = conn.contentLengthLong
            var readTotal = 0L
            var lastEmit = 0L
            val buffer = ByteArray(32 * 1024)

            conn.inputStream.use { inp ->
                FileOutputStream(target).use { out ->
                    while (true) {
                        val n = inp.read(buffer)
                        if (n <= 0) break
                        out.write(buffer, 0, n)
                        readTotal += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 120L || (total > 0L && readTotal >= total)) {
                            lastEmit = now
                            onProgress(readTotal, total)
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun openWithRedirects(urlString: String, accept: String): HttpURLConnection {
        var current = urlString
        repeat(MAX_REDIRECTS) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", "MonjaroCleaner/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code in 301..308 && code != 304) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) throw IllegalStateException("Пустой redirect URL")
                current = URL(URL(current), location).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Слишком много перенаправлений")
    }

    @Suppress("DEPRECATION")
    private fun verifyApkIdentityAndSignature(apkFile: File): String? {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }

        val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            ?: return "Скачанный файл не является корректным APK"

        if (archiveInfo.packageName != context.packageName) {
            return "Неверный пакет обновления: ${archiveInfo.packageName}"
        }

        val installedInfo = runCatching { pm.getPackageInfo(context.packageName, flags) }.getOrNull()
            ?: return null

        val archiveSigs = extractSignatures(archiveInfo)
        val installedSigs = extractSignatures(installedInfo)
        if (archiveSigs.isNotEmpty() && installedSigs.isNotEmpty() && archiveSigs != installedSigs) {
            return "Подпись обновления не совпадает с установленной версией — обновите вручную"
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun extractSignatures(info: PackageInfo): Set<String> {
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            if (signingInfo == null) {
                emptyArray()
            } else if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
        } else {
            info.signatures ?: emptyArray()
        }
        return raw.map { sig ->
            val digest = MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
            digest.joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    private fun computeSha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(32 * 1024)
        FileInputStream(file).use { inp ->
            while (true) {
                val n = inp.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val GITHUB_OWNER = "MrTwisterKRR"
        const val GITHUB_REPO = "MonjaroCleaner"
        const val LATEST_RELEASE_URL =
            "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"

        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 20_000
        private const val MAX_REDIRECTS = 6
    }
}
