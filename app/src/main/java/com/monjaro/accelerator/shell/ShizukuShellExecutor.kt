package com.monjaro.accelerator.shell

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.monjaro.accelerator.BuildConfig
import com.monjaro.accelerator.IShellService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

class ShizukuShellExecutor(
    private val context: Context,
) : ShellExecutor {

    override val backendType: ShellBackendType = ShellBackendType.SHIZUKU

    @Volatile
    private var shellService: IShellService? = null

    @Volatile
    private var pendingBind: CompletableDeferred<IShellService?>? = null

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(context.packageName, ShizukuShellService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("shizuku_shell")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val bound = if (service != null && service.pingBinder()) {
                IShellService.Stub.asInterface(service)
            } else {
                null
            }
            shellService = bound
            pendingBind?.complete(bound)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            shellService = null
        }
    }

    fun isBinderAlive(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Throwable) {
        false
    }

    fun hasPermission(): Boolean = try {
        isBinderAlive() &&
            !Shizuku.isPreV11() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    fun requestPermission(requestCode: Int = REQUEST_CODE_SHIZUKU): Boolean = try {
        if (!isBinderAlive()) {
            false
        } else {
            Shizuku.requestPermission(requestCode)
            true
        }
    } catch (_: Throwable) {
        false
    }

    override suspend fun isAvailable(): Boolean = hasPermission()

    override suspend fun exec(command: String, timeoutMs: Long): ShellResult =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            val service = ensureBound(timeoutMs.coerceAtMost(8_000L))
                ?: return@withContext ShellResult(
                    exitCode = -1,
                    output = "Shizuku сервис недоступен или нет разрешения",
                    backend = backendType,
                    durationMs = System.currentTimeMillis() - start,
                )

            try {
                val raw = service.exec(command) ?: ""
                val (exitCode, cleaned) = extractMarkedExit(raw)
                ShellResult(
                    exitCode = exitCode,
                    output = cleaned,
                    backend = backendType,
                    durationMs = System.currentTimeMillis() - start,
                )
            } catch (e: Throwable) {
                shellService = null
                ShellResult(
                    exitCode = -1,
                    output = "Ошибка Shizuku: ${e.message}",
                    backend = backendType,
                    durationMs = System.currentTimeMillis() - start,
                )
            }
        }

    private suspend fun ensureBound(timeoutMs: Long): IShellService? {
        if (!hasPermission()) return null
        val current = shellService
        if (current != null && current.asBinder().pingBinder()) {
            return current
        }

        val deferred = CompletableDeferred<IShellService?>()
        pendingBind = deferred
        return try {
            Shizuku.bindUserService(userServiceArgs, serviceConnection)
            withTimeoutOrNull(timeoutMs) { deferred.await() }
        } catch (_: Throwable) {
            null
        } finally {
            if (pendingBind === deferred) {
                pendingBind = null
            }
        }
    }

    override fun close() {
        try {
            Shizuku.unbindUserService(userServiceArgs, serviceConnection, true)
        } catch (_: Throwable) {
        }
        shellService = null
    }

    companion object {
        const val REQUEST_CODE_SHIZUKU = 7105
    }
}
