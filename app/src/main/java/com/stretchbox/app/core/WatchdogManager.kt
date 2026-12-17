package com.stretchbox.app.core

import android.content.Context
import android.content.SharedPreferences
import com.stretchbox.app.shell.ShellExecutor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface WatchdogState {
    data object Idle : WatchdogState
    data class PendingConfirmation(val remainingSeconds: Int, val target: TargetResolution) : WatchdogState
    data class ConfirmedActive(val target: TargetResolution) : WatchdogState
    data object Reverting : WatchdogState
    data class Error(val message: String) : WatchdogState
}

data class BaselineRecord(
    val physicalWidth: Int,
    val physicalHeight: Int,
    val physicalDensity: Int,
    val isNonNativeActive: Boolean = false,
    val lastAppliedW: Int = 0,
    val lastAppliedH: Int = 0,
    val lastAppliedDpi: Int = 0,
) {
    val hasPhysicalBaseline: Boolean
        get() = physicalWidth > 0 && physicalHeight > 0 && physicalDensity > 0
}

interface BaselineStore {
    fun load(): BaselineRecord?
    fun savePhysicalBaseline(width: Int, height: Int, densityDpi: Int)
    fun markNonNativeActive(width: Int, height: Int, densityDpi: Int)
    fun clearNonNativeActive()
}

class SharedPreferencesBaselineStore(context: Context) : BaselineStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(): BaselineRecord? {
        val pw = prefs.getInt(KEY_PHYSICAL_W, 0)
        val ph = prefs.getInt(KEY_PHYSICAL_H, 0)
        val pd = prefs.getInt(KEY_PHYSICAL_DPI, 0)
        if (pw <= 0 && ph <= 0 && pd <= 0) return null
        return BaselineRecord(
            physicalWidth = pw,
            physicalHeight = ph,
            physicalDensity = pd,
            isNonNativeActive = prefs.getBoolean(KEY_NON_NATIVE_ACTIVE, false),
            lastAppliedW = prefs.getInt(KEY_LAST_W, 0),
            lastAppliedH = prefs.getInt(KEY_LAST_H, 0),
            lastAppliedDpi = prefs.getInt(KEY_LAST_DPI, 0),
        )
    }

    override fun savePhysicalBaseline(width: Int, height: Int, densityDpi: Int) {
        prefs.edit()
            .putInt(KEY_PHYSICAL_W, width)
            .putInt(KEY_PHYSICAL_H, height)
            .putInt(KEY_PHYSICAL_DPI, densityDpi)
            .commit()
    }

    override fun markNonNativeActive(width: Int, height: Int, densityDpi: Int) {
        prefs.edit()
            .putBoolean(KEY_NON_NATIVE_ACTIVE, true)
            .putInt(KEY_LAST_W, width)
            .putInt(KEY_LAST_H, height)
            .putInt(KEY_LAST_DPI, densityDpi)
            .commit()
    }

    override fun clearNonNativeActive() {
        prefs.edit()
            .putBoolean(KEY_NON_NATIVE_ACTIVE, false)
            .putInt(KEY_LAST_W, 0)
            .putInt(KEY_LAST_H, 0)
            .putInt(KEY_LAST_DPI, 0)
            .commit()
    }

    private companion object {
        const val PREFS_NAME = "stretchbox_watchdog_baseline"
        const val KEY_PHYSICAL_W = "physical_width"
        const val KEY_PHYSICAL_H = "physical_height"
        const val KEY_PHYSICAL_DPI = "physical_density"
        const val KEY_NON_NATIVE_ACTIVE = "is_non_native_active"
        const val KEY_LAST_W = "last_applied_w"
        const val KEY_LAST_H = "last_applied_h"
        const val KEY_LAST_DPI = "last_applied_dpi"
    }
}

class WatchdogManager(
    private val shellExecutor: ShellExecutor,
    private val baselineStore: BaselineStore,
    private val scope: CoroutineScope,
    private val physicalMetricsProvider: (suspend () -> PhysicalDisplayMetrics?)? = null,
) {
    private val mutex = Mutex()
    private var countdownJob: Job? = null

    private val _state = MutableStateFlow<WatchdogState>(WatchdogState.Idle)
    val state: StateFlow<WatchdogState> = _state.asStateFlow()

    suspend fun applyWithWatchdog(
        targetWidth: Int,
        targetHeight: Int,
        targetDpi: Int,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): WatchdogState = mutex.withLock {
        countdownJob?.cancel()
        countdownJob = null

        val target = applyTargetLocked(targetWidth, targetHeight, targetDpi)
            ?: return@withLock _state.value

        val safeTimeoutMs = timeoutMs.coerceAtLeast(1L)
        val initialSeconds = ((safeTimeoutMs + 999L) / 1000L).toInt()
        val pending = WatchdogState.PendingConfirmation(initialSeconds, target)
        _state.value = pending

        countdownJob = scope.launch {
            var remainingMs = safeTimeoutMs
            while (remainingMs > 0L && isActive) {
                val secondsLeft = ((remainingMs + 999L) / 1000L).toInt()
                _state.value = WatchdogState.PendingConfirmation(secondsLeft, target)
                val step = minOf(1_000L, remainingMs)
                delay(step)
                remainingMs -= step
            }
            if (!isActive) return@launch
            mutex.withLock {
                if (_state.value is WatchdogState.PendingConfirmation) {
                    revertToNativeLocked()
                }
            }
        }

        pending
    }

    suspend fun applyProfileDirect(
        targetWidth: Int,
        targetHeight: Int,
        targetDpi: Int,
    ): WatchdogState = mutex.withLock {
        countdownJob?.cancel()
        countdownJob = null

        val target = applyTargetLocked(targetWidth, targetHeight, targetDpi)
            ?: return@withLock _state.value

        val active = WatchdogState.ConfirmedActive(target)
        _state.value = active
        active
    }

    private suspend fun applyTargetLocked(
        targetWidth: Int,
        targetHeight: Int,
        targetDpi: Int,
    ): TargetResolution? {
        val physical = resolvePhysicalBaseline()
        if (physical == null) {
            _state.value = WatchdogState.Error("Cannot determine physical display baseline; aborting for safety")
            return null
        }

        val validation = ResolutionValidator.validate(targetWidth, targetHeight, targetDpi, physical)
        if (!validation.isValid) {
            _state.value = WatchdogState.Error(validation.reason ?: "Invalid target resolution")
            return null
        }

        // Persist native baseline before any wm size/density command runs.
        val existing = baselineStore.load()
        if (existing == null || !existing.hasPhysicalBaseline || !existing.isNonNativeActive) {
            baselineStore.savePhysicalBaseline(physical.width, physical.height, physical.densityDpi)
        }
        baselineStore.markNonNativeActive(validation.width, validation.height, validation.densityDpi)

        val sizeResult = shellExecutor.applySize(validation.width, validation.height)
        if (!sizeResult.isSuccess) {
            if (existing?.isNonNativeActive != true) {
                baselineStore.clearNonNativeActive()
            }
            _state.value = WatchdogState.Error(
                "Failed to apply size: ${sizeResult.stderr.ifBlank { "exit ${sizeResult.exitCode}" }}"
            )
            return null
        }

        val densityResult = shellExecutor.applyDensity(validation.densityDpi)
        if (!densityResult.isSuccess) {
            // Roll back wm size immediately if wm density failed so screen isn't left half-applied.
            val rollback = shellExecutor.resetAll()
            if (rollback.isSuccess) {
                baselineStore.clearNonNativeActive()
            }
            _state.value = WatchdogState.Error(
                "Failed to apply density: ${densityResult.stderr.ifBlank { "exit ${densityResult.exitCode}" }}"
            )
            return null
        }

        return TargetResolution(validation.width, validation.height, validation.densityDpi)
    }

    suspend fun confirm() = mutex.withLock {
        val current = _state.value
        if (current is WatchdogState.PendingConfirmation) {
            countdownJob?.cancel()
            countdownJob = null
            _state.value = WatchdogState.ConfirmedActive(current.target)
        }
    }

    suspend fun cancelAndRevert() {
        revertToNative()
    }

    suspend fun revertToNative() = mutex.withLock {
        countdownJob?.cancel()
        countdownJob = null
        revertToNativeLocked()
    }

    suspend fun recoverIfDirty(): Boolean = mutex.withLock {
        val record = baselineStore.load() ?: return@withLock false
        if (!record.isNonNativeActive) return@withLock false
        countdownJob?.cancel()
        countdownJob = null
        revertToNativeLocked()
        true
    }

    private suspend fun revertToNativeLocked() {
        _state.value = WatchdogState.Reverting
        val result = shellExecutor.resetAll()
        if (result.isSuccess) {
            baselineStore.clearNonNativeActive()
            _state.value = WatchdogState.Idle
        } else {
            _state.value = WatchdogState.Error("Failed to revert display: ${result.stderr.ifBlank { "exit ${result.exitCode}" }}")
        }
    }

    private suspend fun resolvePhysicalBaseline(): PhysicalDisplayMetrics? {
        baselineStore.load()?.takeIf { it.hasPhysicalBaseline }?.let {
            return PhysicalDisplayMetrics(it.physicalWidth, it.physicalHeight, it.physicalDensity)
        }
        physicalMetricsProvider?.invoke()?.let { return it }
        return DisplayMetricsHelper.readPhysicalMetrics(shellExecutor)
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 15_000L
    }
}
