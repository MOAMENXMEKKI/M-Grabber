package com.example.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.data.GrabberPreferences

/**
 * Quick Settings Tile letting the user toggle Grabber's automatic clipboard capture
 * from the Android notification shade without opening the app.
 */
class GrabberTileService : TileService() {

  override fun onStartListening() {
    super.onStartListening()
    syncTileState()
  }

  override fun onClick() {
    super.onClick()
    val prefs = GrabberPreferences(this)
    val next = !prefs.autoStartDownload
    prefs.autoStartDownload = next
    syncTileState()
  }

  private fun syncTileState() {
    val tile = qsTile ?: return
    val enabled = GrabberPreferences(this).autoStartDownload
    tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
    tile.label = "Grabber"
    tile.subtitle = if (enabled) "الالتقاط التلقائي مفعّل" else "الالتقاط متوقف"
    tile.updateTile()
  }
}
