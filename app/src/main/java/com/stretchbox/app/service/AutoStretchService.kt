package com.stretchbox.app.service

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.Process
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.stretchbox.app.MainActivity
import com.stretchbox.app.core.DisplayMetricsHelper
import com.stretchbox.app.core.PhysicalDisplayMetrics
import com.stretchbox.app.core.WatchdogState
import com.stretchbox.app.data.EngineSettings
import com.stretchbox.app.data.GameProfile
import com.stretchbox.app.data.StretchMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Pure decision state machine for foreground app transitions and revert debouncing.
 * Returns actions to perform without touching Android framework APIs so it can be unit-tested on JVM.
 */
sealed interface TransitionAction {
    data object None : TransitionAction
    data class ApplyProfile(val profile: GameProfile) : TransitionAction
    data class RevertToNative(
        val previousPackage: String,
        val hadResizeHack: Boolean,
        val hadWmSize: Boolean = true,
    ) : TransitionAction
}

class ForegroundTransitionDecider {
    var activeProfilePackage: String? = null
        private set
    private var activeResizeHackEnabled: Boolean = false
    private var activeUsedWmSize: Boolean = true
    private var pendingLeaveSinceMs: Long? = null
    private var suppressedPackage: String? = null

    fun onForegroundObserved(
        foregroundPackage: String?,
        profiles: Map<String, GameProfile>,
        defaultRevertDelayMs: Long,
        nowMs: Long,
    ): TransitionAction {
        if (foregroundPackage.isNullOrBlank()) {
            return TransitionAction.None
        }

        if (foregroundPackage == suppressedPackage) {
            return TransitionAction.None
        }
        suppressedPackage = null

        val matchingProfile = profiles[foregroundPackage]?.takeIf { it.enabled }
        val activePkg = activeProfilePackage

        if (matchingProfile != null) {
            pendingLeaveSinceMs = null
            if (activePkg == matchingProfile.packageName) {
                return TransitionAction.None
            }
            activeProfilePackage = matchingProfile.packageName
            activeResizeHackEnabled =
                matchingProfile.triggerResizeHack || matchingProfile.stretchMode == StretchMode.FREEFORM_IPAD
            activeUsedWmSize = matchingProfile.stretchMode == StretchMode.WM_SIZE
            return TransitionAction.ApplyProfile(matchingProfile)
        }

        if (activePkg == null) {
            pendingLeaveSinceMs = null
            return TransitionAction.None
        }

        val activeProfile = profiles[activePkg]
        val revertDelayMs = (activeProfile?.revertDelayMs ?: defaultRevertDelayMs).coerceAtLeast(0L)
        val leaveStart = pendingLeaveSinceMs ?: nowMs.also { pendingLeaveSinceMs = it }
        if (nowMs - leaveStart < revertDelayMs) {
            return TransitionAction.None
        }

        val hadResizeHack = activeResizeHackEnabled
        val hadWmSize = activeUsedWmSize
        activeProfilePackage = null
        activeResizeHackEnabled = false
        activeUsedWmSize = true
        pendingLeaveSinceMs = null
        return TransitionAction.RevertToNative(activePkg, hadResizeHack, hadWmSize)
    }

    fun clearActive() {
        activeProfilePackage = null
        activeResizeHackEnabled = false
        activeUsedWmSize = true
        pendingLeaveSinceMs = null
        suppressedPackage = null
    }

    /** Prevent immediate re-stretch after manual Reset Screen Now until user leaves the game. */
    fun suppressActive() {
        suppressedPackage = activeProfilePackage
        activeProfilePackage = null
        activeResizeHackEnabled = false
        activeUsedWmSize = true
        pendingLeaveSinceMs = null
    }
}

class AutoStretchService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var container: AppContainer
    private val decider = ForegroundTransitionDecider()

    private var screenReceiver: ScreenStateReceiver? = null
    private var pollingJob: Job? = null
    private var settingsJob: Job? = null
    private var profilesJob: Job? = null

    @Volatile
    private var currentSettings: EngineSettings = EngineSettings()

    @Volatile
    private var currentProfiles: Map<String, GameProfile> = emptyMap()

    @Volatile
    private var isScreenOn: Boolean = true

    private var lastEventQueryMs: Long = 0L
    private var lastHoldPackage: String? = null

    override fun onCreate() {
        super.onCreate()
        container = AppContainer.get(applicationContext)
        ensureNotificationChannel()
        startForegroundSafely(buildNotification(activeProfile = null))

        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        isScreenOn = powerManager?.isInteractive ?: true

        container.runtimeState.update {
            it.copy(isServiceRunning = true, isScreenOn = isScreenOn)
        }

        registerScreenReceiver()
        observeSettingsAndProfiles()
        if (isScreenOn) {
            startPolling()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_RESET_NOW -> {
                serviceScope.launch {
                    resetNow()
                }
            }
            ACTION_STOP_ENGINE -> {
                serviceScope.launch {
                    resetNow()
                    container.profileRepository.updateSettings { it.copy(autoStretchEnabled = false) }
                    stopSelf()
                }
            }
            else -> {
                updateNotification(decider.activeProfilePackage?.let { currentProfiles[it] })
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        pollingJob?.cancel()
        settingsJob?.cancel()
        profilesJob?.cancel()
        unregisterScreenReceiver()
        decider.clearActive()
        container.runtimeState.update {
            it.copy(
                isServiceRunning = false,
                currentForegroundPackage = null,
                activeProfilePackage = null,
            )
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun observeSettingsAndProfiles() {
        settingsJob = serviceScope.launch {
            container.profileRepository.settings.collectLatest { settings ->
                currentSettings = settings
                if (!settings.autoStretchEnabled) {
                    stopSelf()
                }
            }
        }
        profilesJob = serviceScope.launch {
            container.profileRepository.profiles.collectLatest { profiles ->
                currentProfiles = profiles
            }
        }
    }

    private fun registerScreenReceiver() {
        val receiver = ScreenStateReceiver { screenOn ->
            isScreenOn = screenOn
            container.runtimeState.update { it.copy(isScreenOn = screenOn) }
            if (screenOn) {
                startPolling()
            } else {
                stopPolling()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        ContextCompat.registerReceiver(
            this,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        screenReceiver = receiver
    }

    private fun unregisterScreenReceiver() {
        screenReceiver?.let { receiver ->
            runCatching { unregisterReceiver(receiver) }
        }
        screenReceiver = null
    }

    private fun startPolling() {
        if (pollingJob?.isActive == true) return
        pollingJob = serviceScope.launch {
            while (isActive && isScreenOn) {
                pollOnce()
                val interval = currentSettings.pollingIntervalMs.coerceIn(
                    EngineSettings.MIN_POLLING_INTERVAL_MS,
                    EngineSettings.MAX_POLLING_INTERVAL_MS,
                )
                delay(interval)
            }
        }
    }

    private fun stopPolling() {
        pollingJob?.cancel()
        pollingJob = null
    }

    private suspend fun pollOnce() {
        if (!hasUsageStatsPermission(this)) return
        val foregroundPkg = queryForegroundPackage()
        if (foregroundPkg != null) {
            container.runtimeState.update { it.copy(currentForegroundPackage = foregroundPkg) }
        }

        // Persistent Full Stretch hold wins over profile logic: never let the decider
        // re-apply iPad bounds over a held Full stretch (or revert it) for the same game.
        val holdPackage = container.runtimeState.value.holdPackage
        if (lastHoldPackage != null && holdPackage == null) {
            // Hold ended (Reset): suppress auto re-apply until the user leaves the game,
            // otherwise the stale decider state would immediately re-stretch.
            decider.suppressActive()
            lastHoldPackage = null
        }
        if (holdPackage != null && holdPackage == foregroundPkg) {
            lastHoldPackage = holdPackage
            return
        }

        val action = decider.onForegroundObserved(
            foregroundPackage = foregroundPkg,
            profiles = currentProfiles,
            defaultRevertDelayMs = currentSettings.defaultRevertDelayMs,
            nowMs = System.currentTimeMillis(),
        )
        when (action) {
            TransitionAction.None -> Unit
            is TransitionAction.ApplyProfile -> applyProfile(action.profile)
            is TransitionAction.RevertToNative -> revertProfile(action.hadResizeHack, action.hadWmSize)
        }
    }

    private suspend fun applyProfile(profile: GameProfile) {
        if (profile.stretchMode == StretchMode.FREEFORM_IPAD) {
            container.shellExecutor.setResizableFlags(true)
            val component = packageManager.getLaunchIntentForPackage(profile.packageName)?.component?.flattenToShortString()
            if (component != null) {
                container.shellExecutor.launchFreeform(component)
            }
            var taskId: Int? = null
            repeat(3) {
                delay(300L)
                taskId = container.shellExecutor.findTaskId(profile.packageName)
                if (taskId != null) return@repeat
            }
            val resolvedTaskId = taskId
            if (resolvedTaskId != null) {
                val physical = container.physicalMetrics.value ?: PhysicalDisplayMetrics(1080, 2400, 420)
                val (curW, curH) = DisplayMetricsHelper.readCurrentScreenSize(this)
                    ?: (physical.width to physical.height)
                val bounds = DisplayMetricsHelper.calculateFreeformBounds(
                    screenWidth = curW,
                    screenHeight = curH,
                    preset = profile.ratioPreset,
                    scalePercent = profile.scalePercent,
                )
                container.shellExecutor.resizeTask(resolvedTaskId, bounds.left, bounds.top, bounds.right, bounds.bottom)
            }
            container.runtimeState.update { it.copy(activeProfilePackage = profile.packageName) }
            updateNotification(profile)
            return
        }

        val state = container.watchdogManager.applyProfileDirect(
            targetWidth = profile.resolutionW,
            targetHeight = profile.resolutionH,
            targetDpi = profile.dpi,
        )
        if (state is WatchdogState.ConfirmedActive) {
            if (profile.triggerResizeHack) {
                container.shellExecutor.setResizableFlags(true)
            }
            container.runtimeState.update { it.copy(activeProfilePackage = profile.packageName) }
            updateNotification(profile)
        } else {
            decider.clearActive()
            container.runtimeState.update { it.copy(activeProfilePackage = null) }
            updateNotification(null)
        }
    }

    private suspend fun revertProfile(hadResizeHack: Boolean, hadWmSize: Boolean) {
        // Never undo resizable flags or revert while the user holds Freeform/Full stretch via Floating HUD.
        if (container.runtimeState.value.stretchHoldActive) {
            return
        }
        if (hadResizeHack) {
            container.shellExecutor.setResizableFlags(false)
        }
        if (hadWmSize) {
            container.watchdogManager.revertToNative()
        }
        container.runtimeState.update { it.copy(activeProfilePackage = null) }
        updateNotification(null)
    }

    private suspend fun resetNow() {
        val activeProfile = decider.activeProfilePackage?.let { currentProfiles[it] }
        val hadResizeHack = container.runtimeState.value.stretchHoldActive ||
            activeProfile?.triggerResizeHack == true ||
            activeProfile?.stretchMode == StretchMode.FREEFORM_IPAD
        decider.suppressActive()
        container.fullStretchHoldManager.stop(clearRuntime = false)
        if (hadResizeHack) {
            container.shellExecutor.setResizableFlags(false)
        }
        container.watchdogManager.revertToNative()
        container.runtimeState.update {
            it.copy(activeProfilePackage = null, stretchHoldActive = false, holdPackage = null)
        }
        updateNotification(null)
    }

    @Suppress("DEPRECATION")
    private fun queryForegroundPackage(): String? {
        val usageStatsManager = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return null
        val now = System.currentTimeMillis()
        val windowStart = if (lastEventQueryMs > 0L) {
            (lastEventQueryMs - EVENT_LOOKBACK_MS).coerceAtLeast(now - FALLBACK_STATS_WINDOW_MS)
        } else {
            now - INITIAL_EVENT_WINDOW_MS
        }

        var latestPkg: String? = null
        var latestTs = 0L
        val events = runCatching { usageStatsManager.queryEvents(windowStart, now) }.getOrNull()
        if (events != null) {
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val isForegroundEvent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
                } else {
                    event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
                }
                if (isForegroundEvent && event.timeStamp >= latestTs && !event.packageName.isNullOrBlank()) {
                    latestTs = event.timeStamp
                    latestPkg = event.packageName
                }
            }
        }
        lastEventQueryMs = now
        if (latestPkg != null) return latestPkg

        val stats = runCatching {
            usageStatsManager.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY,
                now - FALLBACK_STATS_WINDOW_MS,
                now,
            )
        }.getOrNull()
        return stats
            ?.asSequence()
            ?.filter { !it.packageName.isNullOrBlank() && it.lastTimeUsed > 0L }
            ?.maxByOrNull { it.lastTimeUsed }
            ?.packageName
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "StretchBox Auto-Stretch Engine",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Persistent status and instant screen reset control"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun startForegroundSafely(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Throwable) {
            // Avoid crashing if FGS start restrictions occur under background start limits.
        }
    }

    private fun updateNotification(activeProfile: GameProfile?) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification(activeProfile))
    }

    private fun buildNotification(activeProfile: GameProfile?): Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val resetIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AutoStretchService::class.java).apply { action = ACTION_RESET_NOW },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title = when {
            activeProfile == null -> "Auto-Stretch Engine Active"
            activeProfile.stretchMode == StretchMode.FREEFORM_IPAD -> "iPad View: ${activeProfile.appName}"
            else -> "Stretched: ${activeProfile.appName}"
        }
        val text = when {
            activeProfile == null -> "Monitoring foreground apps"
            activeProfile.stretchMode == StretchMode.FREEFORM_IPAD -> "Freeform ${activeProfile.ratioPreset.label} • No Black Bars"
            else -> "${activeProfile.resolutionW}x${activeProfile.resolutionH} @ ${activeProfile.dpi} DPI"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_crop)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent)
            .addAction(0, "Reset Screen Now", resetIntent)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "stretchbox_engine"
        const val NOTIFICATION_ID = 1001
        const val ACTION_RESET_NOW = "com.stretchbox.app.action.RESET_NOW"
        const val ACTION_STOP_ENGINE = "com.stretchbox.app.action.STOP_ENGINE"

        private const val EVENT_LOOKBACK_MS = 2_000L
        private const val INITIAL_EVENT_WINDOW_MS = 10_000L
        private const val FALLBACK_STATS_WINDOW_MS = 60_000L

        @Suppress("DEPRECATION")
        fun hasUsageStatsPermission(context: Context): Boolean {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            } else {
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            }
            return mode == AppOpsManager.MODE_ALLOWED
        }
    }
}
