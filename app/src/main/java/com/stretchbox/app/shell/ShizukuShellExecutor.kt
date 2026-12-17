package com.stretchbox.app.shell

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.os.RemoteException
import com.stretchbox.app.BuildConfig
import com.stretchbox.app.IUserService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

/** Shizuku 13.1.5 shell executor backed by a bound [IUserService] AIDL process. */
class ShizukuShellExecutor(
    context: Context,
    private val logger: CommandLogger
) : ShellExecutor {

    private val appContext: Context = context.applicationContext
    private val bindMutex = Mutex()

    @Volatile
    private var userService: IUserService? = null

    @Volatile
    private var pendingBind: CompletableDeferred<IUserService?>? = null

    private val userServiceArgs: Shizuku.UserServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(appContext, ShizukuUserService::class.java)
        )
            .daemon(false)
            .processNameSuffix("shizuku_shell")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val service = if (binder != null && binder.pingBinder()) {
                IUserService.Stub.asInterface(binder)
            } else {
                null
            }
            userService = service
            pendingBind?.complete(service)
            pendingBind = null
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            userService = null
            pendingBind?.complete(null)
            pendingBind = null
        }
    }

    override fun checkStatus(): ShizukuStatus {
        val binderAlive = try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }
        if (!binderAlive) {
            return if (isShizukuInstalled()) ShizukuStatus.NOT_RUNNING else ShizukuStatus.NOT_INSTALLED
        }
        val granted = try {
            !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
        return if (granted) ShizukuStatus.AUTHORIZED else ShizukuStatus.UNAUTHORIZED
    }

    fun requestPermission(requestCode: Int = DEFAULT_PERMISSION_REQUEST_CODE) {
        val status = checkStatus()
        if (status == ShizukuStatus.UNAUTHORIZED) {
            try {
                Shizuku.requestPermission(requestCode)
            } catch (_: Throwable) {
                // Ignore if binder vanished between status check and prompt.
            }
        }
    }

    override suspend fun exec(command: String): ShellResult {
        val status = checkStatus()
        if (status != ShizukuStatus.AUTHORIZED) {
            val result = ShellResult(-1, "", "Shizuku unavailable: $status")
            logger.log(command, result.exitCode, result.stdout, result.stderr)
            return result
        }

        val result = executeWithReconnect(command)
        logger.log(command, result.exitCode, result.stdout, result.stderr)
        return result
    }

    fun close() {
        userService = null
        pendingBind?.complete(null)
        pendingBind = null
        try {
            Shizuku.unbindUserService(userServiceArgs, serviceConnection, true)
        } catch (_: Throwable) {
            // Best-effort unbind; remote process exits when unbound or destroyed.
        }
    }

    private suspend fun executeWithReconnect(command: String): ShellResult {
        repeat(2) { attempt ->
            val service = ensureService()
                ?: return ShellResult(-1, "", "Failed to bind ShizukuUserService")
            try {
                return withContext(Dispatchers.IO) {
                    parseServiceOutput(service.exec(command))
                }
            } catch (e: RemoteException) {
                userService = null
                if (attempt == 1) {
                    return ShellResult(-1, "", e.message ?: "RemoteException")
                }
            } catch (t: Throwable) {
                return ShellResult(-1, "", t.message ?: t.javaClass.simpleName)
            }
        }
        return ShellResult(-1, "", "Failed to execute command via Shizuku")
    }

    private suspend fun ensureService(): IUserService? {
        val existing = userService
        if (existing != null && existing.asBinder().pingBinder()) {
            return existing
        }
        return bindMutex.withLock {
            val recheck = userService
            if (recheck != null && recheck.asBinder().pingBinder()) {
                return@withLock recheck
            }
            val deferred = CompletableDeferred<IUserService?>()
            pendingBind = deferred
            try {
                Shizuku.bindUserService(userServiceArgs, serviceConnection)
            } catch (_: Throwable) {
                pendingBind = null
                return@withLock null
            }
            withTimeoutOrNull(BIND_TIMEOUT_MS) {
                deferred.await()
            }.also { bound ->
                if (bound == null && pendingBind === deferred) {
                    pendingBind = null
                }
            }
        }
    }

    private fun parseServiceOutput(raw: Array<String>?): ShellResult {
        if (raw == null || raw.isEmpty()) {
            return ShellResult(-1, "", "Null response from ShizukuUserService")
        }
        return ShellResult(
            exitCode = raw.getOrNull(0)?.toIntOrNull() ?: -1,
            stdout = raw.getOrNull(1) ?: "",
            stderr = raw.getOrNull(2) ?: ""
        )
    }

    private fun isShizukuInstalled(): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.packageManager.getPackageInfo(
                SHIZUKU_PACKAGE,
                PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            @Suppress("DEPRECATION")
            appContext.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
        }
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        const val DEFAULT_PERMISSION_REQUEST_CODE = 1001
        private const val BIND_TIMEOUT_MS = 5_000L
    }
}
