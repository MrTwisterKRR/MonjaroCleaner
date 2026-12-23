package com.monjaro.accelerator.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.monjaro.accelerator.MainActivity
import com.monjaro.accelerator.MonjaroBoostApp
import com.monjaro.accelerator.R
import com.monjaro.accelerator.core.AcceleratedRecord
import com.monjaro.accelerator.core.CompileMode
import com.monjaro.accelerator.core.DexoptInfo
import com.monjaro.accelerator.core.DexoptParser
import com.monjaro.accelerator.core.DexoptStatus
import com.monjaro.accelerator.shell.ShellManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class JobAction {
    OPTIMIZE,
    RESET,
    FORCE_STOP,
}

enum class JobStage(val label: String) {
    IDLE("Готово"),
    QUEUED("В очереди"),
    CONNECTING("Подключение к ADB..."),
    COMPILING("Компиляция dex2oat"),
    VERIFYING("Проверка Dexopt"),
    RESTARTING("Перезапуск приложения"),
    RESETTING("Сброс оптимизации"),
    DONE("Завершено"),
    FAILED("Ошибка"),
}

data class JobItem(
    val packageName: String,
    val appName: String,
    val action: JobAction,
    val mode: CompileMode = CompileMode.SPEED,
)

data class OptimizationJobState(
    val isRunning: Boolean = false,
    val currentPackage: String? = null,
    val currentAppName: String? = null,
    val currentAction: JobAction? = null,
    val stage: JobStage = JobStage.IDLE,
    val elapsedSeconds: Int = 0,
    val queueIndex: Int = 0,
    val queueTotal: Int = 0,
    val statusMessage: String? = null,
    val lastCompletedPackage: String? = null,
    val lastCompletedSuccess: Boolean? = null,
    val lastDexoptInfo: DexoptInfo? = null,
    val completionToken: Long = 0L,
    val progressFraction: Float? = null,
    val estimatedTotalSeconds: Int = 0,
    val remainingSeconds: Int? = null,
    val dexCount: Int = 0,
    val apkSizeBytes: Long = 0L,
    val liveTelemetry: String? = null,
    val liveLogLine: String? = null,
)

class OptimizationService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var workerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val queue = ArrayDeque<JobItem>()
    private var totalEnqueued = 0
    private var processedCount = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        val actionName = intent.getStringExtra(EXTRA_ACTION) ?: return START_NOT_STICKY
        val action = runCatching { JobAction.valueOf(actionName) }.getOrNull() ?: return START_NOT_STICKY
        val packages = intent.getStringArrayListExtra(EXTRA_PACKAGES) ?: arrayListOf()
        val names = intent.getStringArrayListExtra(EXTRA_APP_NAMES) ?: arrayListOf()
        val modeName = intent.getStringExtra(EXTRA_MODE) ?: CompileMode.SPEED.name
        val mode = runCatching { CompileMode.valueOf(modeName) }.getOrDefault(CompileMode.SPEED)

        if (packages.isEmpty()) {
            return START_NOT_STICKY
        }

        synchronized(queue) {
            packages.forEachIndexed { idx, pkg ->
                val appName = names.getOrNull(idx) ?: pkg
                if (queue.none { it.packageName == pkg && it.action == action }) {
                    queue.addLast(JobItem(pkg, appName, action, mode))
                    totalEnqueued++
                }
            }
        }

        startForeground(NOTIFICATION_ID, buildNotification("Подготовка очереди...", 0))

        if (workerJob == null || workerJob?.isActive != true) {
            acquireWakeLock()
            workerJob = serviceScope.launch { processQueue() }
        } else {
            _jobState.value = _jobState.value.copy(queueTotal = totalEnqueued)
        }

        return START_NOT_STICKY
    }

    private suspend fun processQueue() {
        val app = application as MonjaroBoostApp
        val shell = app.shellManager
        val repo = app.appRepository
        val store = app.settingsStore

        try {
            while (true) {
                val item = synchronized(queue) {
                    if (queue.isEmpty()) null else queue.removeFirst()
                } ?: break

                processedCount++
                val startMillis = System.currentTimeMillis()
                val safePkg = try {
                    ShellManager.validatePackageName(item.packageName)
                } catch (e: Exception) {
                    emitFinished(item, false, e.message ?: "Некорректный пакет", null)
                    continue
                }

                if (!repo.isUserInstalledPackage(safePkg)) {
                    emitFinished(item, false, "Заблокировано: системное приложение", null)
                    continue
                }

                updateState(
                    OptimizationJobState(
                        isRunning = true,
                        currentPackage = safePkg,
                        currentAppName = item.appName,
                        currentAction = item.action,
                        stage = JobStage.CONNECTING,
                        elapsedSeconds = 0,
                        queueIndex = processedCount,
                        queueTotal = totalEnqueued,
                        statusMessage = "Проверка канала команд...",
                        completionToken = _jobState.value.completionToken,
                    )
                )

                if (!shell.connectionState.value.isConnected) {
                    val conn = shell.connect()
                    if (!conn.isConnected) {
                        emitFinished(item, false, conn.error ?: "Нет подключения к ADB/Root/Shizuku", null)
                        continue
                    }
                }

                when (item.action) {
                    JobAction.OPTIMIZE -> runOptimize(item, safePkg, startMillis, shell, repo, store)
                    JobAction.RESET -> runReset(item, safePkg, shell, repo, store)
                    JobAction.FORCE_STOP -> runForceStop(item, safePkg, shell)
                }
            }
        } finally {
            synchronized(queue) {
                totalEnqueued = 0
                processedCount = 0
            }
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private suspend fun runOptimize(
        item: JobItem,
        safePkg: String,
        startMillis: Long,
        shell: ShellManager,
        repo: com.monjaro.accelerator.core.AppRepository,
        store: com.monjaro.accelerator.core.SettingsStore,
    ) {
        val mode = item.mode
        val freeBeforeBytes = runCatching { android.os.StatFs("/data").availableBytes }.getOrDefault(0L)
        val appInfo = repo.getApplicationInfoSafe(safePkg)
        val apkSizeBytes = runCatching {
            val base = appInfo?.sourceDir?.let { java.io.File(it).length() } ?: 0L
            val splits = appInfo?.splitSourceDirs?.sumOf { java.io.File(it).length() } ?: 0L
            base + splits
        }.getOrDefault(0L)
        val dexCount = runCatching {
            val src = appInfo?.sourceDir ?: return@runCatching 0
            java.util.zip.ZipFile(src).use { zip ->
                zip.entries().asSequence().count { e ->
                    !e.isDirectory && e.name.endsWith(".dex", ignoreCase = true) && !e.name.contains('/')
                }
            }
        }.getOrDefault(0)

        val estimatedTotalSec = estimateCompileSeconds(apkSizeBytes, mode)
        val runId = "${startMillis}_$safePkg"
        val doneFile = "/data/local/tmp/mboost_$runId.done"
        val outFile = "/data/local/tmp/mboost_$runId.log"
        // Never start a second AOT operation while the firmware reports a compiler active.
        val existing = shell.exec("pidof dex2oat dex2oat32 dex2oat64 2>/dev/null; ps -A -o ARGS 2>/dev/null", timeoutMs = 8_000L)
        if (!existing.isSuccess || existing.output.lineSequence().any {
                val line = it.trim()
                line.matches(Regex("[0-9 ]+")) || (line.contains("dex2oat") && !line.contains("pidof") && !line.contains("grep")) ||
                    (line.startsWith("cmd package compile") && !line.contains("grep"))
            }) {
            synchronized(queue) { queue.clear() }
            emitFinished(item, false, "Другой dex2oat активен или состояние не подтверждено. Повторите после завершения.", null)
            return
        }
        updateProgress(item, JobStage.COMPILING, startMillis, "Запуск компиляции ${mode.flag}",
            progressFraction = null, estimatedTotalSeconds = estimatedTotalSec, remainingSeconds = null,
            dexCount = dexCount, apkSizeBytes = apkSizeBytes, liveTelemetry = null, liveLogLine = null)

        val launchRes = shell.exec(buildLaunchCommand(mode.flag, safePkg, doneFile, outFile), timeoutMs = 15_000L)
        // Do not retry a command that might already be running after a broken connection.
        var doneExit: Int? = null
        var seenDex2Oat = false
        var consecutiveIdle = 0
        var elapsedSec = 0
        var lastPoll = ""
        var lastLogLine: String? = null
        while (elapsedSec < MAX_COMPILE_TIMEOUT_SEC) {
            delay(POLL_INTERVAL_MS)
            elapsedSec = ((System.currentTimeMillis() - startMillis) / 1000L).toInt()
            val pollCmd = "if [ -f $doneFile ]; then echo DONE:\$(cat $doneFile); else echo RUNNING; fi; " +
                "PID=\$(pidof dex2oat dex2oat32 dex2oat64 2>/dev/null); if [ -n \"\$PID\" ]; then echo dex2oat:\$PID; fi; " +
                "ps -Ao pcpu,rss,args 2>/dev/null | grep -E 'dex2oat|cmd package compile'; " +
                "echo __LOG__; logcat -d -t 25 -s dex2oat dex2oat32 dex2oat64 installd 2>/dev/null | grep -v '^---' | tail -n 1"
            val pollRes = shell.exec(pollCmd, timeoutMs = 10_000L, silentLog = true)
            if (!pollRes.isSuccess) {
                updateProgress(item, JobStage.COMPILING, startMillis, "Связь прервана — проверяю состояние",
                    progressFraction = null, remainingSeconds = null)
                continue
            }
            lastPoll = pollRes.output
            val psPart = lastPoll.substringBefore("__LOG__")
            lastLogLine = lastPoll.substringAfter("__LOG__", "").trim().lineSequence().lastOrNull { it.isNotBlank() }?.take(180)
            doneExit = parseDoneExit(psPart)
            if (doneExit != null) break
            val dexRunning = DexoptParser.isDex2OatRunning(psPart)
            val cmdRunning = psPart.lineSequence().any {
                val line = it.lowercase()
                line.contains("cmd package compile") && !line.contains("grep") && !line.contains("pidof")
            }
            if (dexRunning || cmdRunning) {
                seenDex2Oat = true
                consecutiveIdle = 0
            } else consecutiveIdle++
            val telemetry = parseDex2OatTelemetry(psPart)
            val msg = if (dexRunning || cmdRunning) "Компиляция выполняется • ${formatDuration(elapsedSec)}"
                else "Ожидаю подтверждение завершения • ${formatDuration(elapsedSec)}"
            updateProgress(item, JobStage.COMPILING, startMillis, msg, progressFraction = null,
                estimatedTotalSeconds = estimatedTotalSec, remainingSeconds = null,
                dexCount = dexCount, apkSizeBytes = apkSizeBytes, liveTelemetry = telemetry, liveLogLine = lastLogLine)
            // Confirm idle on several independent successful polls. An unavailable ps is not idle.
            if (consecutiveIdle >= 6 && elapsedSec >= if (seenDex2Oat) 35 else 45) break
        }

        // The per-run log is kept for diagnosis, including the actual exit code.
        val logRes = shell.exec("cat $outFile 2>/dev/null", timeoutMs = 10_000L)
        val compileLog = logRes.output.trim()
        val causeRes = shell.exec(
            "logcat -d -t 500 -s dex2oat dex2oat32 dex2oat64 installd AndroidRuntime 2>/dev/null | tail -n 100",
            timeoutMs = 10_000L, silentLog = true)
        val dexoptRaw = shell.exec("dumpsys package $safePkg", timeoutMs = 25_000L, silentLog = true)
        val dexopt = DexoptParser.parseSinglePackage(dexoptRaw.output, safePkg)
        val filters = DexoptParser.parseAllFilters(dexoptRaw.output)
        runCatching {
            java.io.File(filesDir, "aot-last.txt").writeText(buildString {
                appendLine("package=$safePkg mode=${mode.flag} duration=${elapsedSec}s exit=$doneExit")
                appendLine("launchExit=${launchRes.exitCode}"); appendLine(launchRes.output)
                appendLine("lastPoll:"); appendLine(lastPoll)
                appendLine("compileLog:"); appendLine(compileLog)
                appendLine("dexopt filters: $filters"); appendLine(dexopt.rawSnippet)
                appendLine("compiler logcat:"); appendLine(causeRes.output)
            }.takeLast(96_000))
        }
        updateProgress(item, JobStage.VERIFYING, startMillis, "Проверка фактического результата",
            progressFraction = null, remainingSeconds = null, dexCount = dexCount, apkSizeBytes = apkSizeBytes)
        val expectedStatus = when (mode) {
            CompileMode.SPEED -> DexoptStatus.SPEED
            CompileMode.SPEED_PROFILE -> DexoptStatus.SPEED_PROFILE
        }
        val verified = doneExit == 0 && dexoptRaw.isSuccess && filters.isNotEmpty() &&
            filters.all { DexoptParser.mapFilterToStatus(it) == expectedStatus }
        if (verified && store.autoForceStop) {
            shell.exec("am force-stop $safePkg", timeoutMs = 10_000L)
        }
        if (doneExit == null) {
            // Uncertain or still running: no restart, no automatic next job.
            synchronized(queue) { queue.clear() }
        }


        if (verified) {
            val freeAfterBytes = runCatching { android.os.StatFs("/data").availableBytes }.getOrDefault(0L)
            val usedBytes = (freeBeforeBytes - freeAfterBytes).coerceAtLeast(0L)
            val verInfo = repo.getPackageVersionInfo(safePkg)
            store.saveRecord(
                AcceleratedRecord(
                    packageName = safePkg,
                    versionCode = verInfo?.first ?: -1L,
                    versionName = verInfo?.second?.first ?: "",
                    lastUpdateTime = verInfo?.second?.second ?: 0L,
                    acceleratedAtMillis = System.currentTimeMillis(),
                    mode = mode,
                )
            )
            val statusLabel = dexopt.rawFilter ?: mode.flag
            val sizeNote = if (usedBytes > 512 * 1024L) {
                " • +${com.monjaro.accelerator.core.SystemParsers.formatBytes(usedBytes)}"
            } else {
                ""
            }
            emitFinished(item, true, "Ускорено: $statusLabel (${formatDuration(elapsedSec)})$sizeNote", dexopt)
        } else {
            val causeRes = shell.exec(
                "logcat -d -t 200 -b main,system 2>/dev/null | grep -iE 'dex2oat|installd|dexopt' | grep -iE '$safePkg|fail|error' | tail -n 5",
                timeoutMs = 8_000L,
            )
            val detail = when {
                doneExit == null && elapsedSec >= MAX_COMPILE_TIMEOUT_SEC -> "Не подтверждено за 30 мин; компиляция может продолжаться"
                doneExit == null -> "Нет маркера завершения; состояние не подтверждено"
                doneExit != 0 -> "Код компиляции $doneExit: ${compileLog.take(130)}"
                compileLog.isNotBlank() -> compileLog.take(200)
                causeRes.output.isNotBlank() -> causeRes.output.take(180)
                else -> "Текущий статус: ${dexopt.rawFilter ?: dexopt.status.badgeText}"
            }
            emitFinished(item, false, "Не удалось подтвердить ${mode.flag}: $detail", dexopt)
        }
    }

    private suspend fun runReset(
        item: JobItem,
        safePkg: String,
        shell: ShellManager,
        repo: com.monjaro.accelerator.core.AppRepository,
        store: com.monjaro.accelerator.core.SettingsStore,
    ) {
        updateState(
            _jobState.value.copy(
                stage = JobStage.RESETTING,
                statusMessage = "Выполняется cmd package compile --reset...",
            )
        )
        notifyProgress("${item.appName}: сброс оптимизации", 0)

        val resetRes = shell.exec("cmd package compile --reset $safePkg", timeoutMs = 45_000L)
        if (store.autoForceStop) {
            shell.exec("am force-stop $safePkg", timeoutMs = 10_000L)
        }
        val dexopt = repo.querySingleDexopt(safePkg)
        store.removeRecord(safePkg)

        val ok = resetRes.isSuccess || resetRes.output.contains("Success", ignoreCase = true)
        val msg = if (ok) {
            "Сброшено в обычный режим (${dexopt.rawFilter ?: dexopt.status.badgeText})"
        } else {
            "Ошибка сброса: ${resetRes.output.ifBlank { "код ${resetRes.exitCode}" }}"
        }
        emitFinished(item, ok, msg, dexopt)
    }

    private suspend fun runForceStop(
        item: JobItem,
        safePkg: String,
        shell: ShellManager,
    ) {
        updateState(
            _jobState.value.copy(
                stage = JobStage.RESTARTING,
                statusMessage = "am force-stop $safePkg",
            )
        )
        val res = shell.exec("am force-stop $safePkg", timeoutMs = 10_000L)
        val msg = if (res.isSuccess) {
            "Приложение остановлено — можно открывать"
        } else {
            "Ошибка остановки: ${res.output.ifBlank { "код ${res.exitCode}" }}"
        }
        emitFinished(item, res.isSuccess, msg, null)
    }

    private fun updateProgress(
        item: JobItem,
        stage: JobStage,
        startMillis: Long,
        message: String,
        progressFraction: Float? = null,
        estimatedTotalSeconds: Int = _jobState.value.estimatedTotalSeconds,
        remainingSeconds: Int? = _jobState.value.remainingSeconds,
        dexCount: Int = _jobState.value.dexCount,
        apkSizeBytes: Long = _jobState.value.apkSizeBytes,
        liveTelemetry: String? = _jobState.value.liveTelemetry,
        liveLogLine: String? = _jobState.value.liveLogLine,
    ) {
        val elapsed = ((System.currentTimeMillis() - startMillis) / 1000L).toInt()
        updateState(
            _jobState.value.copy(
                isRunning = true,
                currentPackage = item.packageName,
                currentAppName = item.appName,
                currentAction = item.action,
                stage = stage,
                elapsedSeconds = elapsed,
                queueIndex = processedCount,
                queueTotal = totalEnqueued,
                statusMessage = message,
                progressFraction = progressFraction,
                estimatedTotalSeconds = estimatedTotalSeconds,
                remainingSeconds = remainingSeconds,
                dexCount = dexCount,
                apkSizeBytes = apkSizeBytes,
                liveTelemetry = liveTelemetry,
                liveLogLine = liveLogLine,
            )
        )
        notifyProgress("${item.appName}: $message", elapsed)
    }

    private fun emitFinished(
        item: JobItem,
        success: Boolean,
        message: String,
        dexoptInfo: DexoptInfo?,
    ) {
        val currentToken = _jobState.value.completionToken + 1L
        val hasMore = synchronized(queue) { queue.isNotEmpty() }
        updateState(
            OptimizationJobState(
                isRunning = hasMore,
                currentPackage = if (hasMore) item.packageName else null,
                currentAppName = if (hasMore) item.appName else null,
                currentAction = if (hasMore) item.action else null,
                stage = if (success) JobStage.DONE else JobStage.FAILED,
                elapsedSeconds = _jobState.value.elapsedSeconds,
                queueIndex = processedCount,
                queueTotal = totalEnqueued,
                statusMessage = "${item.appName}: $message",
                lastCompletedPackage = item.packageName,
                lastCompletedSuccess = success,
                lastDexoptInfo = dexoptInfo,
                completionToken = currentToken,
                progressFraction = 1.0f,
                remainingSeconds = 0,
            )
        )
    }

    private fun updateState(state: OptimizationJobState) {
        _jobState.value = state
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String, elapsedSeconds: Int): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pendingIntent = PendingIntent.getActivity(this, 0, openIntent, flags)

        val subtitle = if (elapsedSeconds > 0) {
            "$text • ${formatDuration(elapsedSeconds)}"
        } else {
            text
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Monjaro Boost")
            .setContentText(subtitle)
            .setSubText("Не выключайте зажигание")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    private fun notifyProgress(text: String, elapsedSeconds: Int) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(text, elapsedSeconds))
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MonjaroBoost::CompileLock").apply {
            setReferenceCounted(false)
            acquire(35 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    override fun onDestroy() {
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "monjaro_boost_compile"
        private const val NOTIFICATION_ID = 4201
        private const val POLL_INTERVAL_MS = 2_500L
        private const val MAX_COMPILE_TIMEOUT_SEC = 1800

        private const val DONE_FILE = "/data/local/tmp/mboost_done"
        private const val OUT_LOG_FILE = "/data/local/tmp/mboost_out.log"

        const val EXTRA_ACTION = "extra_action"
        const val EXTRA_PACKAGES = "extra_packages"
        const val EXTRA_APP_NAMES = "extra_app_names"
        const val EXTRA_MODE = "extra_mode"

        private val _jobState = MutableStateFlow(OptimizationJobState())
        val jobState: StateFlow<OptimizationJobState> = _jobState.asStateFlow()

        internal fun buildLaunchCommand(modeFlag: String, safePkg: String,
            doneFile: String = DONE_FILE, outFile: String = OUT_LOG_FILE): String =
            "sh -c 'umask 077; nohup sh -c \"cmd package compile -m $modeFlag -f $safePkg > $outFile 2>&1; " +
                "echo \\\$? > $doneFile\" </dev/null >$outFile 2>&1 &'"

        internal fun parseDoneExit(raw: String): Int? =
            Regex("(?m)^DONE:(-?\\d+)[ \\r]*$").find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()

        private val PS_TELEMETRY_REGEX = Regex("^\\s*([0-9]+(?:\\.[0-9]+)?)\\s+(\\d+)\\s+(.+)$")

        internal fun estimateCompileSeconds(apkSizeBytes: Long, mode: CompileMode): Int {
            val sizeMb = (apkSizeBytes / (1024.0 * 1024.0)).coerceAtLeast(1.0)
            return when (mode) {
                CompileMode.SPEED -> (sizeMb * 2.4).toInt().coerceIn(25, 420)
                CompileMode.SPEED_PROFILE -> (sizeMb * 0.75).toInt().coerceIn(15, 180)
            }
        }

        internal fun parseDex2OatTelemetry(psOutput: String): String? {
            var cpuSum = 0.0
            var rssKbSum = 0L
            var matched = false

            for (line in psOutput.lineSequence()) {
                val lower = line.lowercase()
                if (!lower.contains("dex2oat") || lower.contains("grep")) continue
                val m = PS_TELEMETRY_REGEX.matchEntire(line) ?: continue
                cpuSum += m.groupValues[1].toDoubleOrNull() ?: 0.0
                rssKbSum += m.groupValues[2].toLongOrNull() ?: 0L
                matched = true
            }

            if (!matched) return null
            val rssMb = (rssKbSum / 1024L).coerceAtLeast(1L)
            return "CPU ~${String.format(java.util.Locale.US, "%.2f", cpuSum / 100.0)} ядра (среднее ps) · ОЗУ $rssMb МБ"
        }

        fun formatDuration(totalSeconds: Int): String {
            val mins = totalSeconds / 60
            val secs = totalSeconds % 60
            return "%02d:%02d".format(mins, secs)
        }

        fun enqueueOptimize(
            context: Context,
            items: List<Pair<String, String>>,
            mode: CompileMode,
        ) {
            if (items.isEmpty()) return
            val intent = Intent(context, OptimizationService::class.java).apply {
                putExtra(EXTRA_ACTION, JobAction.OPTIMIZE.name)
                putStringArrayListExtra(EXTRA_PACKAGES, ArrayList(items.map { it.first }))
                putStringArrayListExtra(EXTRA_APP_NAMES, ArrayList(items.map { it.second }))
                putExtra(EXTRA_MODE, mode.name)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun enqueueReset(context: Context, packageName: String, appName: String) {
            val intent = Intent(context, OptimizationService::class.java).apply {
                putExtra(EXTRA_ACTION, JobAction.RESET.name)
                putStringArrayListExtra(EXTRA_PACKAGES, arrayListOf(packageName))
                putStringArrayListExtra(EXTRA_APP_NAMES, arrayListOf(appName))
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun enqueueForceStop(context: Context, packageName: String, appName: String) {
            val intent = Intent(context, OptimizationService::class.java).apply {
                putExtra(EXTRA_ACTION, JobAction.FORCE_STOP.name)
                putStringArrayListExtra(EXTRA_PACKAGES, arrayListOf(packageName))
                putStringArrayListExtra(EXTRA_APP_NAMES, arrayListOf(appName))
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
