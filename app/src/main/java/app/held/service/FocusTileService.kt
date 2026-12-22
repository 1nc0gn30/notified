package app.held.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.held.HeldApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FocusTileService : TileService() {
    override fun onStartListening() {
        val app = application as HeldApp
        app.appScope.launch {
            val on = app.graph.preferences.focusEnabled.first()
            withContext(Dispatchers.Main) { render(on) }
        }
    }

    override fun onClick() {
        val app = application as HeldApp
        app.appScope.launch { app.graph.focus.toggle(triggerSource = "TILE") }
    }

    private fun render(on: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Drive Shift"
        tile.subtitle = if (on) "Holding quietly" else "Off"
        tile.updateTile()
    }
}
