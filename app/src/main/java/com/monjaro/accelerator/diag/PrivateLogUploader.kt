package com.monjaro.accelerator.diag

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import com.monjaro.accelerator.BuildConfig
import com.monjaro.accelerator.core.SystemParsers
import com.monjaro.accelerator.shell.ShellManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PrivateLogUploader(
    private val context: Context,
    private val shellManager: ShellManager,
) {
    private val credentials = DiagnosticTokenStore(context)
    fun hasToken(): Boolean = !credentials.read().isNullOrBlank()
    fun saveToken(value: String): Boolean = credentials.write(value)
    fun clearToken(): Boolean = credentials.clear()

    suspend fun collectFullDiagnosticsBody(crashStack: String?): String = withContext(Dispatchers.IO) {
        val dataStat = runCatching {
            val s = StatFs("/data")
            "free=${SystemParsers.formatBytes(s.availableBytes)} / total=${SystemParsers.formatBytes(s.totalBytes)}"
        }.getOrDefault("n/a")

        val memInfo = if (shellManager.connectionState.value.isConnected) {
            shellManager.exec("head -n 6 /proc/meminfo", timeoutMs = 5_000L, silentLog = true).output
        } else {
            "offline"
        }

        val recentLogs = shellManager.logs.value.take(25).joinToString("\n\n") { entry ->
            "[${entry.backend.label}] exit=${entry.exitCode} ${entry.durationMs}ms\n$ ${entry.command}\n${entry.output.take(400)}"
        }.ifBlank { "(журнал команд пуст)" }

        val raw = buildString {
            appendLine("### Устройство и приложение")
            appendLine("- App: MonjaroCleaner v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})")
            appendLine("- Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("- Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("- Fingerprint: ${Build.FINGERPRINT}")
            appendLine("- Connection: ${shellManager.connectionState.value.activeBackend?.label ?: "none"} (${if (shellManager.connectionState.value.isConnected) "connected" else "offline"})")
            appendLine("- Storage /data: $dataStat")
            appendLine()
            if (!crashStack.isNullOrBlank()) {
                appendLine("### Stacktrace сбоя")
                appendLine("```text")
                appendLine(crashStack.take(20_000))
                appendLine("```")
                appendLine()
            }
            appendLine("### /proc/meminfo")
            appendLine("```text")
            appendLine(memInfo.take(1_500))
            appendLine("```")
            appendLine()
            val aot = runCatching {
                File(context.filesDir, "aot-upload.txt").takeIf { it.isFile }?.readText()
            }.getOrNull()
            if (!aot.isNullOrBlank()) {
                appendLine("### Последняя операция ART (AOT)")
                appendLine("```text")
                appendLine(redactSecrets(aot).take(30_000).replace("```", "'''"))
                appendLine("```")
                appendLine()
            }
            appendLine("### Последние команды")
            appendLine("```text")
            appendLine(recentLogs.take(25_000))
            appendLine("```")
        }

        redactSecrets(raw)
    }

    suspend fun uploadPrivateIssue(
        repoSlug: String = BuildConfig.GITHUB_LOGS_REPO,
        token: String = credentials.read().orEmpty(),
        title: String,
        body: String,
        labels: List<String>,
    ): Result<String> = withContext(Dispatchers.IO) {
        val parsed = parseRepoSlug(repoSlug)
            ?: return@withContext Result.failure(IllegalArgumentException("Неверный формат репозитория"))
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) {
            val savedFile = runCatching {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                val dir = File(Environment.getExternalStorageDirectory(), "MonjaroCleaner/logs")
                dir.mkdirs()
                val file = File(dir, "report-$stamp.md")
                file.writeText("# ${redactSecrets(title)}\n\n${redactSecrets(body)}", Charsets.UTF_8)
                file
            }.getOrNull()
            val msg = if (savedFile != null) {
                "Лог сохранён локально (${savedFile.name}). Для отправки настройте ключ диагностики в приложении."
            } else {
                "Отправка отчётов не настроена: задайте ключ диагностики в настройках."
            }
            return@withContext Result.failure(IllegalStateException(msg))
        }

        val (owner, repo) = parsed
        val url = "https://api.github.com/repos/$owner/$repo/issues"
        val payload = buildIssuePayload(
            title = redactSecrets(title).take(140),
            body = redactSecrets(body).take(60_000),
            labels = labels,
        )

        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20_000
                readTimeout = 30_000
                doOutput = true
                setRequestProperty("Authorization", "Bearer $cleanToken")
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("User-Agent", "MonjaroCleaner/${BuildConfig.VERSION_NAME}")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload)
            }
            val code = conn.responseCode
            val responseText = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                .orEmpty()

            if (code in 200..299) {
                val obj = runCatching { JSONObject(responseText) }.getOrNull()
                val num = obj?.optInt("number", 0) ?: 0
                val label = if (num > 0) "Отчёт #$num отправлен" else "Отчёт отправлен"
                Result.success(label)
            } else {
                val detail = when (code) {
                    401 -> "Ошибка авторизации (HTTP 401)"
                    403 -> "Недостаточно прав отправки (HTTP 403)"
                    404 -> "Приёмник отчётов недоступен (HTTP 404)"
                    else -> "HTTP $code: ${responseText.take(120)}"
                }
                Result.failure(IllegalStateException(detail))
            }
        } catch (e: Exception) {
            val saved = runCatching {
                val dir = File(Environment.getExternalStorageDirectory(), "MonjaroCleaner/logs")
                dir.mkdirs()
                val file = File(dir, "unsent-${System.currentTimeMillis()}.md")
                file.writeText("# ${redactSecrets(title)}\n\n${redactSecrets(body)}", Charsets.UTF_8)
                file.name
            }.getOrNull()
            Result.failure(IllegalStateException("Сеть: отчёт не подтверждён (${e.message ?: "нет связи"})" +
                if (saved != null) ". Сохранён: $saved" else ""))
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        private val REPO_SLUG_REGEX = Regex("^([a-zA-Z0-9._-]+)/([a-zA-Z0-9._-]+)$")
        private val GHP_TOKEN_REGEX = Regex("\\bgh[pousr]_[A-Za-z0-9_]{16,}\\b")
        private val FINE_GRAINED_TOKEN_REGEX = Regex("\\bgithub_pat_[A-Za-z0-9_]{16,}\\b")
        private val BEARER_TOKEN_REGEX = Regex("(?i)(Bearer\\s+)[A-Za-z0-9._\\-]{12,}")

        fun parseRepoSlug(raw: String): Pair<String, String>? {
            val m = REPO_SLUG_REGEX.matchEntire(raw.trim()) ?: return null
            return m.groupValues[1] to m.groupValues[2]
        }

        fun redactSecrets(text: String): String {
            return text
                .replace(GHP_TOKEN_REGEX, "[REDACTED_GH_TOKEN]")
                .replace(FINE_GRAINED_TOKEN_REGEX, "[REDACTED_GH_PAT]")
                .replace(BEARER_TOKEN_REGEX, "$1[REDACTED]")
        }

        fun buildIssuePayload(
            title: String,
            body: String,
            labels: List<String>,
        ): String {
            return JSONObject().apply {
                put("title", title)
                put("body", body)
                if (labels.isNotEmpty()) {
                    put("labels", JSONArray(labels))
                }
            }.toString()
        }
    }
}
