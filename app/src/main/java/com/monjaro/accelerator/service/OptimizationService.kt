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
        updateProgress(item, JobStage.COMPILING, startMillis, "Запуск cmd package compile -m ${mode.flag} -f")

        // Fully detach stdin/stdout/stderr and ignore SIGHUP so adbd closes the shell stream immediately.
        val launchCmd = buildLaunchCommand(mode.flag, safePkg)

        val launchRes = shell.exec(launchCmd, timeoutMs = 15_000L)
        val timedOutOnLaunch = launchRes.output.contains("Read timed out", ignoreCase = true)
        if (!launchRes.isSuccess && launchRes.output.contains("Нет подключения")) {
            emitFinished(item, false, launchRes.output, null)
            return
        }
        if (timedOutOnLaunch) {
            updateProgress(item, JobStage.COMPILING, startMillis, "Запуск в фоне (проверка dex2oat)...")
        }

        var doneMarkerPresent = false
        var seenDex2Oat = false
        var elapsedSec = 0

        while (elapsedSec < MAX_COMPILE_TIMEOUT_SEC) {
            delay(POLL_INTERVAL_MS)
            elapsedSec = ((System.currentTimeMillis() - startMillis) / 1000L).toInt()

            val pollCmd = "if [ -f $DONE_FILE ]; then echo DONE:\$(cat $DONE_FILE); else echo RUNNING; fi; " +
                "PID=\$(pidof dex2oat dex2oat32 dex2oat64 2>/dev/null); if [ -n \"\$PID\" ]; then echo dex2oat:\$PID; fi; " +
                "ps -A 2>/dev/null | grep -E 'dex2oat|cmd package'"
            val pollRes = shell.exec(pollCmd, timeoutMs = 10_000L, silentLog = true)
            val output = pollRes.output

            if (output.contains("DONE:")) {
                doneMarkerPresent = true
                break
            }

            val dexRunning = DexoptParser.isDex2OatRunning(output)
            val cmdRunning = output.lineSequence().any {
                val l = it.lowercase()
                l.contains("cmd") && l.contains("package") && !l.contains("grep")
            }
            if (dexRunning || cmdRunning) {
                seenDex2Oat = true
            }

            val msg = if (dexRunning) {
                "Выполняется dex2oat (${formatDuration(elapsedSec)})"
            } else {
                "Ожидание завершения (${formatDuration(elapsedSec)})"
            }
            updateProgress(item, JobStage.COMPILING, startMillis, msg)

            // If after 25s no marker and no process exists, stop waiting and inspect output/dumpsys.
            if (!doneMarkerPresent && !dexRunning && !cmdRunning && elapsedSec >= 25 && !seenDex2Oat) {
                break
            }
            if (!doneMarkerPresent && !dexRunning && !cmdRunning && elapsedSec >= 20 && seenDex2Oat) {
                // Brief double-check before exiting
                delay(1_500L)
                val check = shell.exec("if [ -f $DONE_FILE ]; then echo DONE:\$(cat $DONE_FILE); fi", timeoutMs = 8_000L, silentLog = true)
                if (check.output.contains("DONE:")) doneMarkerPresent = true
                break
            }
        }

        val logRes = shell.exec("cat $OUT_LOG_FILE 2>/dev/null; rm -f $DONE_FILE $OUT_LOG_FILE", timeoutMs = 10_000L)
        val compileLog = logRes.output.trim()

        updateProgress(item, JobStage.VERIFYING, startMillis, "Проверка Dexopt статуса...")
        val dexopt = repo.querySingleDexopt(safePkg)

        if (store.autoForceStop) {
            updateProgress(item, JobStage.RESTARTING, startMillis, "Остановка процесса для применения...")
            shell.exec("am force-stop $safePkg", timeoutMs = 10_000L)
        }

        val expectedStatus = when (mode) {
            CompileMode.SPEED -> DexoptStatus.SPEED
            CompileMode.SPEED_PROFILE -> DexoptStatus.SPEED_PROFILE
        }
        val verified = dexopt.status == expectedStatus ||
            (compileLog.contains("Success", ignoreCase = true) && dexopt.status == DexoptStatus.UNKNOWN)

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
                elapsedSec >= MAX_COMPILE_TIMEOUT_SEC -> "Таймаут компиляции (10 мин)"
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

    private fun updateProgress(item: JobItem, stage: JobStage, startMillis: Long, message: String) {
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
            acquire(15 * 60 * 1000L)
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
        private const val MAX_COMPILE_TIMEOUT_SEC = 600

        private const val DONE_FILE = "/data/local/tmp/mboost_done"
        private const val OUT_LOG_FILE = "/data/local/tmp/mboost_out.log"

        const val EXTRA_ACTION = "extra_action"
        const val EXTRA_PACKAGES = "extra_packages"
        const val EXTRA_APP_NAMES = "extra_app_names"
        const val EXTRA_MODE = "extra_mode"

        private val _jobState = MutableStateFlow(OptimizationJobState())
        val jobState: StateFlow<OptimizationJobState> = _jobState.asStateFlow()

        internal fun buildLaunchCommand(modeFlag: String, safePkg: String): String =
            "sh -c 'rm -f $DONE_FILE $OUT_LOG_FILE; " +
                "nohup sh -c \"cmd package compile -m $modeFlag -f $safePkg > $OUT_LOG_FILE 2>&1; " +
                "echo \\\$? > $DONE_FILE\" </dev/null >/dev/null 2>&1 &'"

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
