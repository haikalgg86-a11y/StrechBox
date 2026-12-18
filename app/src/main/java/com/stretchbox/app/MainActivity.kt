package com.stretchbox.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.stretchbox.app.core.DisplayMetricsHelper
import com.stretchbox.app.core.PhysicalDisplayMetrics
import com.stretchbox.app.core.RatioPreset
import com.stretchbox.app.data.EngineSettings
import com.stretchbox.app.data.GameProfile
import com.stretchbox.app.data.InstalledAppInfo
import com.stretchbox.app.data.StretchMode
import com.stretchbox.app.service.AppContainer
import com.stretchbox.app.service.AutoStretchService
import com.stretchbox.app.service.FloatingHudService
import com.stretchbox.app.shell.ShizukuStatus
import com.stretchbox.app.ui.StretchBoxApp
import com.stretchbox.app.ui.theme.StretchBoxTheme
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {
    private lateinit var container: AppContainer

    private var shizukuStatusState by mutableStateOf(ShizukuStatus.NOT_INSTALLED)
    private var hasUsageAccessState by mutableStateOf(false)
    private var hasNotificationPermissionState by mutableStateOf(true)
    private var hasOverlayPermissionState by mutableStateOf(false)
    private var pendingEnableAfterNotification by mutableStateOf(false)

    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { _, _ ->
        refreshPlatformStatus()
        lifecycleScope.launch { container.refreshPhysicalMetrics() }
    }

    private val notificationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotificationPermissionState = granted || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
        if (pendingEnableAfterNotification) {
            pendingEnableAfterNotification = false
            setAutoStretchEnabled(true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        container = AppContainer.get(applicationContext)
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
        refreshPlatformStatus()

        lifecycleScope.launch {
            container.refreshPhysicalMetrics()
        }

        setContent {
            val settings by container.profileRepository.settings.collectAsState(initial = EngineSettings())
            val profiles by container.profileRepository.profiles.collectAsState(initial = emptyMap())
            val runtimeState by container.runtimeState.collectAsState()
            val watchdogState by container.watchdogManager.state.collectAsState()
            val physicalMetrics by container.physicalMetrics.collectAsState()
            val shellLogs by container.commandLogger.entries.collectAsState()

            var installedApps by remember { mutableStateOf<List<InstalledAppInfo>>(emptyList()) }
            var isLoadingApps by remember { mutableStateOf(false) }

            fun scanApps() {
                if (isLoadingApps) return
                isLoadingApps = true
                lifecycleScope.launch {
                    try {
                        installedApps = container.installedAppsRepository.loadApps(gamesOnly = false)
                    } finally {
                        isLoadingApps = false
                    }
                }
            }

            LaunchedEffect(Unit) {
                scanApps()
            }

            // Re-read Shizuku status when dryRunMode or watchdogState changes.
            LaunchedEffect(settings.dryRunMode, watchdogState) {
                shizukuStatusState = container.shellExecutor.checkStatus()
            }

            LaunchedEffect(settings.floatingHudEnabled, hasOverlayPermissionState) {
                val hudIntent = Intent(this@MainActivity, FloatingHudService::class.java)
                if (settings.floatingHudEnabled && hasOverlayPermissionState) {
                    startService(hudIntent)
                } else {
                    stopService(hudIntent)
                }
            }

            val baselineRecord = remember(watchdogState, settings.dryRunMode) {
                container.baselineStore.load()
            }

            StretchBoxTheme {
                StretchBoxApp(
                    shizukuStatus = shizukuStatusState,
                    hasUsageAccess = hasUsageAccessState,
                    showNotificationBanner = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                    hasNotificationPermission = hasNotificationPermissionState,
                    hasOverlayPermission = hasOverlayPermissionState,
                    physicalMetrics = physicalMetrics,
                    baselineRecord = baselineRecord,
                    watchdogState = watchdogState,
                    settings = settings,
                    runtimeState = runtimeState,
                    profiles = profiles,
                    installedApps = installedApps,
                    isLoadingApps = isLoadingApps,
                    shellLogs = shellLogs,
                    onRequestShizukuPermission = {
                        container.shizukuExecutor.requestPermission(0)
                    },
                    onRequestNotificationPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    onRefreshStatus = {
                        refreshPlatformStatus()
                        lifecycleScope.launch { container.refreshPhysicalMetrics() }
                    },
                    onToggleEngine = { enable ->
                        if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermissionState) {
                            pendingEnableAfterNotification = true
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            setAutoStretchEnabled(enable)
                        }
                    },
                    onResetToNative = {
                        lifecycleScope.launch {
                            container.fullStretchHoldManager.stop(clearRuntime = false)
                            if (container.runtimeState.value.stretchHoldActive) {
                                container.shellExecutor.setResizableFlags(false)
                            }
                            container.runtimeState.update {
                                it.copy(activeProfilePackage = null, stretchHoldActive = false, holdPackage = null)
                            }
                            container.watchdogManager.revertToNative()
                        }
                    },
                    onRefreshApps = ::scanApps,
                    onToggleProfileEnabled = { app, enabled ->
                        lifecycleScope.launch {
                            val existing = profiles[app.packageName]
                            if (existing != null) {
                                container.profileRepository.setProfileEnabled(app.packageName, enabled)
                            } else {
                                val physical = physicalMetrics ?: PhysicalDisplayMetrics(1080, 2400, 420)
                                val target = DisplayMetricsHelper.calculateTargetResolution(
                                    physical = physical,
                                    preset = RatioPreset.RATIO_4_3,
                                    scalePercent = 100,
                                )
                                container.profileRepository.saveProfile(
                                    GameProfile(
                                        packageName = app.packageName,
                                        appName = app.appName,
                                        enabled = enabled,
                                        resolutionW = target.width,
                                        resolutionH = target.height,
                                        dpi = target.densityDpi,
                                        ratioPreset = RatioPreset.RATIO_4_3,
                                        scalePercent = 100,
                                        stretchMode = StretchMode.FREEFORM_IPAD,
                                        triggerResizeHack = true,
                                        revertDelayMs = settings.defaultRevertDelayMs,
                                    ),
                                )
                            }
                        }
                    },
                    onSaveProfile = { profile ->
                        lifecycleScope.launch { container.profileRepository.saveProfile(profile) }
                    },
                    onDeleteProfile = { pkg ->
                        lifecycleScope.launch { container.profileRepository.deleteProfile(pkg) }
                    },
                    onTest15Sec = { width, height, dpi ->
                        lifecycleScope.launch {
                            container.watchdogManager.applyWithWatchdog(width, height, dpi)
                        }
                    },
                    onConfirmWatchdog = {
                        lifecycleScope.launch { container.watchdogManager.confirm() }
                    },
                    onRevertWatchdog = {
                        lifecycleScope.launch { container.watchdogManager.cancelAndRevert() }
                    },
                    onUpdateSettings = { transform ->
                        lifecycleScope.launch { container.profileRepository.updateSettings(transform) }
                    },
                    onClearLogs = { container.commandLogger.clear() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPlatformStatus()
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        super.onDestroy()
    }

    private fun refreshPlatformStatus() {
        shizukuStatusState = container.shellExecutor.checkStatus()
        hasUsageAccessState = AutoStretchService.hasUsageStatsPermission(this)
        hasOverlayPermissionState = Settings.canDrawOverlays(this)
        hasNotificationPermissionState = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun setAutoStretchEnabled(enabled: Boolean) {
        lifecycleScope.launch {
            container.profileRepository.updateSettings { it.copy(autoStretchEnabled = enabled) }
            val serviceIntent = Intent(this@MainActivity, AutoStretchService::class.java)
            if (enabled) {
                ContextCompat.startForegroundService(this@MainActivity, serviceIntent)
            } else {
                stopService(serviceIntent)
            }
        }
    }
}
