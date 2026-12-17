package com.stretchbox.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ScreenStateReceiver(
    private val onScreenStateChanged: (isScreenOn: Boolean) -> Unit,
) : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_SCREEN_OFF -> onScreenStateChanged(false)
            Intent.ACTION_SCREEN_ON -> onScreenStateChanged(true)
        }
    }
}
