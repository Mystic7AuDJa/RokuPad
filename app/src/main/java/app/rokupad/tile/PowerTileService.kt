package app.rokupad.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.rokupad.RokuPadApp
import app.rokupad.ecp.EcpResult
import app.rokupad.ecp.PowerLogic

/**
 * Quick Settings tile: one tap reads the TV's power state and sends the
 * matching power key. Sends a single request; no background service.
 */
class PowerTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val t = qsTile ?: return
        val app = application as RokuPadApp
        t.state = if (app.settings.tvHost == null) Tile.STATE_UNAVAILABLE else Tile.STATE_INACTIVE
        if (android.os.Build.VERSION.SDK_INT >= 29) t.subtitle = app.settings.tvName
        t.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val app = application as RokuPadApp
        val client = app.currentClient() ?: return
        qsTile?.let { it.state = Tile.STATE_ACTIVE; it.updateTile() }
        app.background.execute {
            val (_, info) = client.deviceInfo()
            val key = PowerLogic.primaryKey(info?.powerMode, app.settings.powerToggle)
            val r = client.keypress(key)
            app.mainHandler.post {
                qsTile?.let {
                    it.state = Tile.STATE_INACTIVE
                    if (android.os.Build.VERSION.SDK_INT >= 29) it.subtitle = if (r is EcpResult.Success) "${key.ecpName} sent" else "TV not reachable"
                    it.updateTile()
                }
            }
        }
    }
}
