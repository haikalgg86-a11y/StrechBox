package com.stretchbox.app.service

import android.content.Context
import com.stretchbox.app.core.BaselineStore
import com.stretchbox.app.core.DisplayMetricsHelper
import com.stretchbox.app.core.PhysicalDisplayMetrics
import com.stretchbox.app.core.SharedPreferencesBaselineStore
import com.stretchbox.app.core.WatchdogManager
import com.stretchbox.app.data.EngineRuntimeState
import com.stretchbox.app.data.InstalledAppsRepository
import com.stretchbox.app.data.ProfileRepository
import com.stretchbox.app.shell.CommandLogger
import com.stretchbox.app.shell.DryRunShellExecutor
import com.stretchbox.app.shell.ShellExecutor
import com.stretchbox.app.shell.ShellResult
import com.stretchbox.app.shell.ShizukuShellExecutor
import com.stretchbox.app.shell.ShizukuStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Switches live between Shizuku and DryRun execution without recreating WatchdogManager. */
class DelegatingShellExecutor(
    private val shizukuExecutor: ShizukuShellExecutor,
    private val dryRunExecutor: DryRunShellExecutor,
) : ShellExecutor {

    @Volatile
    var dryRunMode: Boolean = false

    fun current(): ShellExecutor = if (dryRunMode) dryRunExecutor else shizukuExecutor

    override fun checkStatus(): ShizukuStatus = current().checkStatus()

    override suspend fun exec(command: String): ShellResult = current().exec(command)

    fun requestPermission(requestCode: Int = ShizukuShellExecutor.DEFAULT_PERMISSION_REQUEST_CODE) {
        shizukuExecutor.requestPermission(requestCode)
    }
}

class AppContainer private constructor(context: Context) {
    private val appContext: Context = context.applicationContext

    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val commandLogger: CommandLogger = CommandLogger()
    val shizukuExecutor: ShizukuShellExecutor = ShizukuShellExecutor(appContext, commandLogger)
    val dryRunExecutor: DryRunShellExecutor = DryRunShellExecutor(commandLogger)
    val shellExecutor: DelegatingShellExecutor = DelegatingShellExecutor(shizukuExecutor, dryRunExecutor)

    val baselineStore: BaselineStore = SharedPreferencesBaselineStore(appContext)
    val profileRepository: ProfileRepository = ProfileRepository(appContext)
    val installedAppsRepository: InstalledAppsRepository = InstalledAppsRepository(appContext)

    val runtimeState: MutableStateFlow<EngineRuntimeState> = MutableStateFlow(EngineRuntimeState())

    private val _physicalMetrics = MutableStateFlow<PhysicalDisplayMetrics?>(
        DisplayMetricsHelper.readPhysicalMetrics(appContext),
    )
    val physicalMetrics: StateFlow<PhysicalDisplayMetrics?> = _physicalMetrics.asStateFlow()

    val watchdogManager: WatchdogManager = WatchdogManager(
        shellExecutor = shellExecutor,
        baselineStore = baselineStore,
        scope = scope,
        physicalMetricsProvider = { refreshPhysicalMetrics() },
    )

    val fullStretchHoldManager: FullStretchHoldManager = FullStretchHoldManager(
        scope = scope,
        shellExecutor = shellExecutor,
        runtimeState = runtimeState,
        physicalProvider = { _physicalMetrics.value },
        ownPackageName = appContext.packageName,
        componentResolver = { pkg ->
            appContext.packageManager.getLaunchIntentForPackage(pkg)?.component?.flattenToShortString()
        },
        screenSizeProvider = { DisplayMetricsHelper.readOrientedScreenSize(appContext) },
    )

    init {
        scope.launch {
            profileRepository.settings.collect { settings ->
                shellExecutor.dryRunMode = settings.dryRunMode
            }
        }
    }

    fun resolveShellExecutor(dryRun: Boolean): ShellExecutor =
        if (dryRun) dryRunExecutor else shizukuExecutor

    suspend fun refreshPhysicalMetrics(): PhysicalDisplayMetrics? {
        val dryRun = profileRepository.settings.first().dryRunMode
        shellExecutor.dryRunMode = dryRun
        val metrics = DisplayMetricsHelper.readPhysicalMetrics(shellExecutor, appContext)
            ?: baselineStore.load()?.takeIf { it.hasPhysicalBaseline }?.let {
                PhysicalDisplayMetrics(it.physicalWidth, it.physicalHeight, it.physicalDensity)
            }
        if (metrics != null) {
            _physicalMetrics.value = metrics
        }
        return metrics
    }

    companion object {
        @Volatile
        private var instance: AppContainer? = null

        fun get(context: Context): AppContainer =
            instance ?: synchronized(this) {
                instance ?: AppContainer(context).also { instance = it }
            }
    }
}
