package app.vpnhybrid

import android.app.Application
import app.vpnhybrid.vpn.Core

class HybridApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Core.ensure(this)
    }
}
