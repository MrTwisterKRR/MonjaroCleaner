package com.monjaro.accelerator.diag

import android.content.Context
import android.os.Build
import android.os.Environment
import com.monjaro.accelerator.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CrashReporter {
    private const val PENDING_FILE_NAME = "pending_crash.txt"
    private const val PUBLIC_CRASH_PATH = "MonjaroCleaner/logs/last_crash.txt"

    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val text = formatCrashReport(thread, throwable)
                File(appContext.filesDir, PENDING_FILE_NAME).writeText(text, Charsets.UTF_8)
                runCatching {
                    val sdFile = File(Environment.getExternalStorageDirectory(), PUBLIC_CRASH_PATH)
                    sdFile.parentFile?.mkdirs()
                    sdFile.writeText(text, Charsets.UTF_8)
                }
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun readPendingCrash(context: Context): String? {
        return runCatching {
            val file = File(context.applicationContext.filesDir, PENDING_FILE_NAME)
            if (!file.exists()) return null
            file.readText(Charsets.UTF_8).trim().takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    fun clearPendingCrash(context: Context) {
        runCatching {
            File(context.applicationContext.filesDir, PENDING_FILE_NAME).delete()
        }
    }

    private fun formatCrashReport(thread: Thread, throwable: Throwable): String {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        return buildString {
            appendLine("Time: $ts")
            appendLine("App: MonjaroCleaner v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Fingerprint: ${Build.FINGERPRINT}")
            appendLine("Thread: ${thread.name}")
            appendLine()
            append(sw.toString())
        }
    }
}
