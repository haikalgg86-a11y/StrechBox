package com.stretchbox.app.service

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ResetTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
    }

    override fun onClick() {
        super.onClick()
        val container = AppContainer.get(applicationContext)
        container.scope.launch {
            container.fullStretchHoldManager.stop(clearRuntime = false)
            if (container.runtimeState.value.stretchHoldActive) {
                container.shellExecutor.setResizableFlags(false)
            }
            container.watchdogManager.revertToNative()
            container.profileRepository.updateSettings { it.copy(autoStretchEnabled = false) }
            container.runtimeState.update {
                it.copy(activeProfilePackage = null, stretchHoldActive = false, holdPackage = null)
            }
            stopService(Intent(applicationContext, AutoStretchService::class.java))
            refreshTileState(isActive = false)
        }
    }

    private fun refreshTileState(isActive: Boolean? = null) {
        val tile = qsTile ?: return
        val container = AppContainer.get(applicationContext)
        if (isActive != null) {
            applyTile(tile, isActive)
            return
        }
        container.scope.launch {
            val settings = container.profileRepository.settings.first()
            val nonNative = container.baselineStore.load()?.isNonNativeActive == true
            val active = settings.autoStretchEnabled || nonNative
            applyTile(tile, active)
        }
    }

    private fun applyTile(tile: Tile, active: Boolean) {
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = if (active) "Reset StretchBox" else "StretchBox Native"
        tile.updateTile()
    }
}
