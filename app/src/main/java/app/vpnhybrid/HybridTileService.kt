package app.vpnhybrid

import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import app.vpnhybrid.vpn.HybridVpnService

class HybridTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        val live = Tunnel.phase.value == Tunnel.Phase.Connected || Tunnel.phase.value == Tunnel.Phase.Connecting
        if (live) {
            Prefs(this).wantedTunnel = false
            startService(Intent(this, HybridVpnService::class.java).setAction(HybridVpnService.ACTION_STOP))
            refresh(forced = Tile.STATE_INACTIVE)
            return
        }
        if (VpnService.prepare(this) != null) {
            val open = Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(MainActivity.EXTRA_TILE_CONNECT, true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startActivityAndCollapse(open)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(open)
            }
            return
        }
        Prefs(this).wantedTunnel = true
        ContextCompat.startForegroundService(
            this,
            Intent(this, HybridVpnService::class.java)
                .setAction(HybridVpnService.ACTION_START)
                .putExtra(HybridVpnService.EXTRA_TAG, Prefs(this).selectedTag),
        )
        refresh(forced = Tile.STATE_ACTIVE)
    }

    private fun refresh(forced: Int? = null) {
        val tile = qsTile ?: return
        val phase = Tunnel.phase.value
        tile.state = forced ?: when (phase) {
            Tunnel.Phase.Connected, Tunnel.Phase.Connecting -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.label = when (phase) {
            Tunnel.Phase.Connected -> "VPN · в сети"
            Tunnel.Phase.Connecting -> "VPN · …"
            Tunnel.Phase.Error -> "VPN · ошибка"
            Tunnel.Phase.Idle -> "VPN Hybrid"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when (phase) {
                Tunnel.Phase.Connected -> "Нажмите, чтобы выключить"
                Tunnel.Phase.Connecting -> "Подключение"
                else -> "Нажмите, чтобы включить"
            }
        }
        tile.updateTile()
    }
}
