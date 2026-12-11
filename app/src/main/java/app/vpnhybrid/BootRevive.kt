package app.vpnhybrid

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import app.vpnhybrid.vpn.HybridVpnService

class BootRevive : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (!Prefs(context).wantedTunnel) return
        val start = Intent(context, HybridVpnService::class.java).setAction(HybridVpnService.ACTION_BOOT)
        runCatching { ContextCompat.startForegroundService(context, start) }
    }
}
