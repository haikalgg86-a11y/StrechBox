package com.stretchbox.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.stretchbox.app.shell.ShizukuStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BootRecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent?.action != Intent.ACTION_BOOT_COMPLETED) return

        val pendingResult = goAsync()
        val container = AppContainer.get(context.applicationContext)

        container.scope.launch {
            try {
                val settings = container.profileRepository.settings.first()
                if (!settings.bootAutoResetEnabled) return@launch

                val record = container.baselineStore.load()
                if (record?.isNonNativeActive != true) return@launch

                // Wait briefly for Shizuku binder on boot when not in dry-run mode.
                if (!settings.dryRunMode) {
                    repeat(MAX_SHIZUKU_WAIT_ATTEMPTS) {
                        if (container.shellExecutor.checkStatus() == ShizukuStatus.AUTHORIZED) {
                            return@repeat
                        }
                        delay(SHIZUKU_RETRY_DELAY_MS)
                    }
                }

                container.watchdogManager.recoverIfDirty()
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        // Stay well under Android's ~10s BroadcastReceiver goAsync() timeout on BOOT_COMPLETED.
        const val MAX_SHIZUKU_WAIT_ATTEMPTS = 5
        const val SHIZUKU_RETRY_DELAY_MS = 1_000L
    }
}
