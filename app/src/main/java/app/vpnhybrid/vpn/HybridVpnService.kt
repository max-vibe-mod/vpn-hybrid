package app.vpnhybrid.vpn

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.system.OsConstants
import android.util.Log
import androidx.core.app.NotificationCompat
import app.vpnhybrid.ConfigBuilder
import app.vpnhybrid.Health
import app.vpnhybrid.MainActivity
import app.vpnhybrid.Node
import app.vpnhybrid.NodePolicy
import app.vpnhybrid.Prefs
import app.vpnhybrid.ProfileStore
import app.vpnhybrid.R
import app.vpnhybrid.Reconnect
import app.vpnhybrid.Revive
import app.vpnhybrid.RoutePolicy
import app.vpnhybrid.SpyHit
import app.vpnhybrid.SpyWatch
import app.vpnhybrid.Tunnel
import io.nekohasekai.libbox.CommandClient
import io.nekohasekai.libbox.CommandClientHandler
import io.nekohasekai.libbox.CommandClientOptions
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.ConnectionEvents
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.DnsQuery
import io.nekohasekai.libbox.ProcessInfo
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.LogIterator
import io.nekohasekai.libbox.NetworkInterface as BoxInterface
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.Notification
import io.nekohasekai.libbox.OutboundGroupIterator
import io.nekohasekai.libbox.OutboundGroupItemIterator
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.RoutePrefix
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.StatusMessage
import io.nekohasekai.libbox.StringBox
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.SystemProxyStatus
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface as JavaInterface
import java.util.concurrent.atomic.AtomicBoolean

class HybridVpnService : VpnService(), PlatformInterface, CommandServerHandler, CommandClientHandler {
    private var tun: ParcelFileDescriptor? = null
    private var server: CommandServer? = null
    private var client: CommandClient? = null
    private var interfaceListener: InterfaceUpdateListener? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var ownInterface = ""
    private var boundInterface = ""
    private var requestedTag: String? = null
    private var sessionNodes: List<Node> = emptyList()
    private var postedLabel = ""
    private var noticeLive = false
    private val noticeDismissed = AtomicBoolean(false)
    private val stopping = AtomicBoolean(false)
    private val userStop = AtomicBoolean(false)
    private val replacing = AtomicBoolean(false)
    private val reconnectPosted = AtomicBoolean(false)
    private val trafficWatchArmed = AtomicBoolean(false)
    private val needNetworkReconnect = AtomicBoolean(false)
    private val startLock = Any()
    private val main = Handler(Looper.getMainLooper())
    private var reconnectAttempt = 0
    private var lastRetest = 0L
    private var lastByteAt = 0L
    private var lastDeadAt = 0L
    private var reconnectReason = "Связь оборвалась"
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastNoticeRates = ""
    private val spyCooldown = java.util.concurrent.ConcurrentHashMap<String, Long>()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = Prefs(this)
        if (intent?.action == ACTION_STOP) {
            userStop.set(true)
            cancelReconnect()
            prefs.wantedTunnel = false
            Thread { stopTunnel() }.start()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_DISMISS) {
            dismissNotice()
            return if (prefs.wantedTunnel) START_STICKY else START_NOT_STICKY
        }
        val reason = when {
            intent == null -> Revive.Reason.ProcessDeath
            intent.action == ACTION_START -> Revive.Reason.UserStart
            else -> Revive.Reason.Boot
        }
        if (!Revive.shouldStart(prefs.wantedTunnel, reason)) {
            acknowledgeForeground()
            stopSelf()
            return START_NOT_STICKY
        }
        if (reason == Revive.Reason.UserStart) {
            prefs.wantedTunnel = true
            userStop.set(false)
            reconnectAttempt = 0
            cancelReconnect()
        } else if (prefs.wantedTunnel && (reason == Revive.Reason.Boot || reason == Revive.Reason.ProcessDeath)) {
            userStop.set(false)
        }
        stopping.set(false)
        noticeDismissed.set(false)
        requestedTag = intent?.getStringExtra(EXTRA_TAG)
        showStatus(live = false)
        Thread {
            try {
                startTunnel()
            } catch (error: Exception) {
                Log.e(TAG, "start", error)
                val reasonText = error.message ?: "Не удалось поднять туннель"
                if (!scheduleReconnect(reasonText)) {
                    Tunnel.fail(reasonText)
                    stopTunnel()
                }
            }
        }.start()
        return START_STICKY
    }

    override fun onRevoke() {
        userStop.set(true)
        cancelReconnect()
        Tunnel.fail("Система забрала VPN")
        Thread { stopTunnel() }.start()
    }

    override fun onDestroy() {
        userStop.set(true)
        cancelReconnect()
        Thread { stopTunnel() }.start()
        super.onDestroy()
    }

    private fun startTunnel() {
        synchronized(startLock) {
            if (stopping.get() || userStop.get()) return
            replacing.set(true)
            try {
                releaseCore()
                openTunnel()
                reconnectAttempt = 0
            } catch (error: Exception) {
                releaseCore()
                throw error
            } finally {
                replacing.set(false)
            }
        }
    }

    private val reconnectRunnable = Runnable {
        reconnectPosted.set(false)
        val prefs = Prefs(this)
        if (!Reconnect.allow(prefs.wantedTunnel, userStop.get(), prefs.autoReconnect)) return@Runnable
        Thread {
            try {
                startTunnel()
            } catch (error: Exception) {
                Log.e(TAG, "retry", error)
                val reasonText = error.message ?: "Не удалось поднять туннель"
                if (!scheduleReconnect(reasonText)) {
                    Tunnel.fail(reasonText)
                    stopTunnel()
                }
            }
        }.start()
    }

    private fun scheduleReconnect(reason: String): Boolean {
        val prefs = Prefs(this)
        if (!Reconnect.allow(prefs.wantedTunnel, userStop.get() || stopping.get(), prefs.autoReconnect)) return false
        val delay = Reconnect.delayMs(reconnectAttempt + 1) ?: run {
            Tunnel.fail(reason)
            stopTunnel()
            return true
        }
        if (!reconnectPosted.compareAndSet(false, true)) return true
        reconnectAttempt += 1
        reconnectReason = reason
        Tunnel.error.value = ""
        Tunnel.connectedAt.value = 0L
        Tunnel.upTotal.value = 0L
        Tunnel.downTotal.value = 0L
        Tunnel.uplink.value = 0L
        Tunnel.downlink.value = 0L
        lastByteAt = 0L
        Tunnel.note.value = "Связь оборвалась, подключаюсь снова"
        Tunnel.phase.value = Tunnel.Phase.Connecting
        showStatus(live = false)
        main.postDelayed(reconnectRunnable, delay)
        return true
    }

    private fun cancelReconnect() {
        main.removeCallbacks(reconnectRunnable)
        reconnectPosted.set(false)
    }

    private fun openTunnel() {
        Core.ensure(this)
        Tunnel.phase.value = Tunnel.Phase.Connecting
        val prefs = Prefs(this)
        requestedTag?.takeIf { it.isNotBlank() }?.let { prefs.selectedTag = it }
        val nodes = ProfileStore(this).load().subscriptions.flatMap { it.nodes }
        sessionNodes = nodes
        val chosen = nodes.firstOrNull { it.tag == prefs.selectedTag }
        val mobileOnly = chosen?.name?.contains("LTE", ignoreCase = true) == true
        showStatus(live = false)
        if (chosen != null) {
            val body = org.json.JSONObject(chosen.body)
            val tls = body.optJSONObject("tls")
            val security = when {
                tls?.has("reality") == true -> "reality"
                tls != null -> "tls"
                else -> "none"
            }
            Log.i(
                TAG,
                "use ${chosen.protocol} ${chosen.server}:${chosen.port}" +
                    (if (mobileOnly) " via cellular" else "") +
                    " flow=${body.optString("flow")} transport=${body.optJSONObject("transport")?.optString("type")} mode=${body.optJSONObject("transport")?.optString("mode")} security=$security fp=${tls?.optJSONObject("utls")?.optString("fingerprint")}",
            )
        } else {
            Log.i(TAG, "use auto nodes=${nodes.size}")
        }
        if (mobileOnly) holdCellular() else releaseCellular()
        holdWake(prefs.keepAwake)
        val excluded = RoutePolicy.excludedPackages(prefs.splitApps, prefs.excludedApps, packageName)
        var speeds = prefs.nodeSpeeds
        var delays = Tunnel.delays.value
        val skipProbe = Health.skipConnectProbe(prefs.speedsFresh(), prefs.lastGoodTag, speeds, delays)
        if (prefs.selectedTag == "auto" && !skipProbe) {
            Tunnel.note.value = "Меряю серверы…"
            showStatus(live = false)
            val measured = runCatching {
                Probe.measure(this, nodes) { ready ->
                    val live = ready.filterValues { it in 1..60_000 }
                    if (live.isNotEmpty()) Tunnel.delays.value = Tunnel.delays.value + live
                }
            }.getOrDefault(emptyMap())
            delays = measured.filterValues { it in 1..60_000 }
            if (delays.isNotEmpty()) Tunnel.delays.value = Tunnel.delays.value + delays
            val rates = runCatching {
                Probe.speeds(this, nodes, measured, speeds) {}
            }.getOrDefault(emptyMap()).filterValues { it > 0 }
            if (rates.isNotEmpty()) {
                prefs.nodeSpeeds = rates
                speeds = prefs.nodeSpeeds
            }
        }
        val prepared = ConfigBuilder.prepare(
            nodes = nodes,
            selectedTag = prefs.selectedTag,
            smoothHandover = prefs.smoothHandover,
            bypassLan = prefs.bypassLan,
            bootstrapDns = bootstrapDns(),
            excludedPackages = excluded,
            speeds = speeds,
            delays = delays,
            lastGood = prefs.lastGoodTag,
            sniffEnabled = prefs.sniffEnabled,
            remoteDns = prefs.remoteDns,
            tlsRecordFragment = prefs.tlsRecordFragment,
            blockQuic = prefs.blockQuic,
        )
        val config = prepared.config
        val best = if (prefs.selectedTag == "auto") {
            NodePolicy.pool(nodes, "auto", speeds, delays, prefs.lastGoodTag).firstOrNull()?.tag.orEmpty()
        } else {
            prefs.selectedTag
        }
        if (best.isNotBlank() && best != "auto") Tunnel.activeTag.value = best
        Tunnel.note.value = if (prepared.skipped.isEmpty()) {
            ""
        } else {
            "Пропущены ${prepared.skipped.size}: ядро берёт рабочие. " + prepared.skipped.distinct().take(2).joinToString()
        }
        val command = Libbox.newCommandServer(this, this)
        server = command
        command.start()
        val overrides = OverrideOptions()
        overrides.autoRedirect = false
        overrides.excludePackage = StringList(excluded)
        command.startOrReloadService(config, overrides)
        val options = CommandClientOptions()
        options.addCommand(Libbox.CommandStatus)
        options.addCommand(Libbox.CommandGroup)
        options.addCommand(Libbox.CommandLog)
        options.addCommand(Libbox.CommandConnections)
        options.statusInterval = 1_000_000_000L
        val status = Libbox.newCommandClient(this, options)
        client = status
        Tunnel.client = status
        status.connect()
        Thread.sleep(200)
        watchNetworks()
        lastByteAt = 0L
        lastDeadAt = 0L
        Tunnel.markConnected()
        trafficWatchArmed.set(prefs.selectedTag == "auto")
        holdWake(prefs.keepAwake)
        showStatus(live = true)
    }

    private fun stopTunnel() {
        synchronized(startLock) {
            if (!stopping.compareAndSet(false, true)) return
            noticeLive = false
            replacing.set(true)
            try {
                releaseCore()
            } finally {
                replacing.set(false)
            }
            Tunnel.markIdle()
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
        }
    }

    private fun releaseCore() {
        networkCallback?.let { runCatching { connectivity().unregisterNetworkCallback(it) } }
        networkCallback = null
        releaseCellular()
        releaseWake()
        interfaceListener = null
        boundInterface = ""
        lastNoticeRates = ""
        trafficWatchArmed.set(false)
        needNetworkReconnect.set(false)
        lastByteAt = 0L
        spyCooldown.clear()
        runCatching { client?.disconnect() }
        client = null
        Tunnel.client = null
        runCatching { server?.closeService() }
        runCatching { server?.close() }
        server = null
        runCatching { tun?.close() }
        tun = null
    }

    private fun holdWake(enabled: Boolean) {
        if (!enabled) {
            releaseWake()
            return
        }
        val held = wakeLock?.takeIf { it.isHeld }
        if (held != null) {
            runCatching { held.acquire(6 * 60 * 60 * 1000L) }
            return
        }
        releaseWake()
        val lock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vpnhybrid:tunnel")
        lock.setReferenceCounted(false)
        lock.acquire(6 * 60 * 60 * 1000L)
        wakeLock = lock
    }

    private fun releaseWake() {
        wakeLock?.let { runCatching { if (it.isHeld) it.release() } }
        wakeLock = null
    }

    private fun watchNetworks() {
        networkCallback?.let { runCatching { connectivity().unregisterNetworkCallback(it) } }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = follow(network)
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = follow(network)
            override fun onLost(network: Network) {
                val lost = connectivity().getLinkProperties(network)?.interfaceName
                if (lost != null && lost != boundInterface) return
                val next = underlyingNetwork()
                if (next != null) {
                    follow(next)
                } else {
                    needNetworkReconnect.set(true)
                    Tunnel.note.value = "Сеть пропала, жду возврат"
                }
            }
        }
        networkCallback = callback
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            connectivity().registerBestMatchingNetworkCallback(request, callback, Handler(Looper.getMainLooper()))
        } else {
            connectivity().registerNetworkCallback(request, callback)
        }
    }

    private fun follow(network: Network) {
        val caps = connectivity().getNetworkCapabilities(network) ?: return
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) return
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return
        val name = connectivity().getLinkProperties(network)?.interfaceName ?: return
        if (needNetworkReconnect.compareAndSet(true, false)) {
            boundInterface = name
            pushInterface(network)
            scheduleReconnect("Сеть пропала")
            return
        }
        pushInterface(network)
        if (boundInterface.isEmpty()) {
            boundInterface = name
            return
        }
        if (name == boundInterface) return
        boundInterface = name
        Log.i(TAG, "handover $name")
        if (Prefs(this).smoothHandover) {
            Thread { runCatching { server?.resetNetwork() } }.start()
        }
    }

    private fun pushInterface(network: Network) {
        val listener = interfaceListener ?: return
        val link = connectivity().getLinkProperties(network) ?: return
        val name = link.interfaceName ?: return
        val index = runCatching { JavaInterface.getByName(name).index }.getOrNull() ?: return
        val caps = connectivity().getNetworkCapabilities(network)
        val expensive = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false
        listener.updateDefaultInterface(name, index, expensive, false)
        Log.i(TAG, "uplink $name")
    }

    private var cellCallback: ConnectivityManager.NetworkCallback? = null

    private fun holdCellular() {
        if (cellCallback != null) return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                Log.i(TAG, "cellular ready")
            }
        }
        cellCallback = callback
        connectivity().requestNetwork(request, callback)
        val deadline = android.os.SystemClock.elapsedRealtime() + 4000
        while (android.os.SystemClock.elapsedRealtime() < deadline && cellularNetwork() == null) {
            Thread.sleep(150)
        }
    }

    private fun releaseCellular() {
        cellCallback?.let { runCatching { connectivity().unregisterNetworkCallback(it) } }
        cellCallback = null
    }

    private fun cellularNetwork(): Network? {
        val cm = connectivity()
        return cm.allNetworks.firstOrNull { network ->
            val caps = cm.getNetworkCapabilities(network) ?: return@firstOrNull false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        }
    }

    private fun underlyingNetwork(): Network? {
        val cm = connectivity()
        return cm.allNetworks.firstOrNull { network ->
            val caps = cm.getNetworkCapabilities(network) ?: return@firstOrNull false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        }
    }

    private fun bootstrapDns(): String {
        val network = connectivity().activeNetwork ?: return "8.8.8.8"
        val servers = connectivity().getLinkProperties(network)?.dnsServers.orEmpty()
        return servers.firstOrNull { it.hostAddress?.contains('.') == true }?.hostAddress ?: "8.8.8.8"
    }

    private fun serverLabel(): String {
        val selected = requestedTag?.takeIf { it.isNotBlank() && it != "auto" }
            ?: Prefs(this).selectedTag.takeIf { it.isNotBlank() && it != "auto" }
        val tag = selected ?: Tunnel.activeTag.value.takeIf { it.isNotBlank() && it != "auto" }
        val name = sessionNodes.firstOrNull { it.tag == tag }?.name?.trim().orEmpty()
        if (name.isNotEmpty()) return name
        return if (selected == null && (tag == null || tag == "auto")) "Автовыбор" else "Сервер"
    }

    private fun acknowledgeForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "Состояние VPN", NotificationManager.IMPORTANCE_DEFAULT)
            channel.setShowBadge(false)
            manager.createNotificationChannel(channel)
        }
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("VPN Hybrid")
            .setContentText("Туннель выключен")
            .setSilent(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTICE_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTICE_ID, notification)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        manager.cancel(NOTICE_ID)
    }

    private fun showStatus(live: Boolean) {
        if (live && noticeDismissed.get()) return
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "Состояние VPN", NotificationManager.IMPORTANCE_DEFAULT)
            channel.description = "Сообщение о туннеле. Его можно закрыть, связь при этом не обрывается."
            channel.setShowBadge(false)
            manager.createNotificationChannel(channel)
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val dismiss = PendingIntent.getService(
            this,
            2,
            Intent(this, HybridVpnService::class.java).setAction(ACTION_DISMISS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this,
            3,
            Intent(this, HybridVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val name = serverLabel()
        val title = if (live) "Подключено" else "Подключение"
        val rates = if (live && Prefs(this).noticeSpeed) {
            val up = Tunnel.uplink.value
            val down = Tunnel.downlink.value
            if (up > 0L || down > 0L) {
                "${Libbox.formatBytes(down)}/с · ${Libbox.formatBytes(up)}/с"
            } else {
                ""
            }
        } else {
            ""
        }
        val line = if (rates.isNotEmpty()) "$name · $rates" else name
        val detail = if (live) {
            buildString {
                append(name)
                if (rates.isNotEmpty()) {
                    append('\n')
                    append(rates)
                }
                append("\nТуннель работает. Сообщение можно закрыть, связь останется.")
            }
        } else {
            "Подключаюсь к $name"
        }
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(if (live) line else "Подключаюсь к $name")
            .setSubText("VPN Hybrid")
            .setStyle(NotificationCompat.BigTextStyle().setBigContentTitle(title).bigText(detail))
            .setContentIntent(open)
            .setColor(0xFF161618.toInt())
            .setOngoing(!live)
            .setOnlyAlertOnce(true)
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .apply {
                if (live) {
                    addAction(0, "Закрыть", dismiss)
                    addAction(0, "Отключить", stop)
                }
            }
            .build()
        postedLabel = name
        lastNoticeRates = rates
        noticeLive = live
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTICE_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTICE_ID, notification)
        }
    }

    private fun dismissNotice() {
        noticeDismissed.set(true)
        noticeLive = false
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_DETACH)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        val quiet = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Подключено")
            .setContentText("Туннель работает")
            .setOngoing(false)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .build()
        quiet.flags = quiet.flags and
            android.app.Notification.FLAG_NO_CLEAR.inv() and
            android.app.Notification.FLAG_ONGOING_EVENT.inv() and
            android.app.Notification.FLAG_FOREGROUND_SERVICE.inv()
        manager.notify(NOTICE_ID, quiet)
        manager.cancel(NOTICE_ID)
    }

    override fun autoDetectInterfaceControl(fd: Int) {
        if (!protect(fd)) Log.e(TAG, "protect failed")
    }

    override fun openTun(options: TunOptions): Int {
        if (prepare(this) != null) error("Нет разрешения на VPN")
        val builder = Builder().setSession("VPN Hybrid").setMtu(options.mtu)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) builder.setMetered(false)
        addAddresses(builder, options.inet4Address)
        addAddresses(builder, options.inet6Address)
        if (options.autoRoute) {
            if (options.dnsMode.value != Libbox.DNSModeDisabled) {
                val dns = options.dnsServerAddress
                while (dns.hasNext()) builder.addDnsServer(dns.next())
            }
            addRoutes(builder, options)
            addPackages(builder, options.includePackage, allow = true)
            addPackages(builder, options.excludePackage, allow = false)
        }
        try {
            builder.addDisallowedApplication(packageName)
        } catch (_: Exception) {
        }
        val descriptor = builder.establish() ?: error("Система не открыла туннель")
        tun?.close()
        tun = descriptor
        @Suppress("DEPRECATION")
        return descriptor.fd
    }

    private fun addAddresses(builder: Builder, prefixes: io.nekohasekai.libbox.RoutePrefixIterator) {
        while (prefixes.hasNext()) {
            val prefix = prefixes.next()
            builder.addAddress(prefix.address(), prefix.prefix())
        }
    }

    private fun addRoutes(builder: Builder, options: TunOptions) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            addIpRoutes(builder, options.inet4RouteAddress, "0.0.0.0")
            drain(options.inet6RouteAddress)
            while (options.inet4RouteExcludeAddress.hasNext()) builder.excludeRoute(options.inet4RouteExcludeAddress.next().toPrefix())
            drain(options.inet6RouteExcludeAddress)
        } else {
            while (options.inet4RouteRange.hasNext()) {
                val prefix = options.inet4RouteRange.next()
                builder.addRoute(prefix.address(), prefix.prefix())
            }
            drain(options.inet6RouteRange)
        }
    }

    private fun drain(prefixes: io.nekohasekai.libbox.RoutePrefixIterator) {
        while (prefixes.hasNext()) prefixes.next()
    }

    private fun addIpRoutes(builder: Builder, prefixes: io.nekohasekai.libbox.RoutePrefixIterator, fallback: String) {
        if (prefixes.hasNext()) {
            while (prefixes.hasNext()) builder.addRoute(prefixes.next().toPrefix())
        } else {
            builder.addRoute(fallback, 0)
        }
    }

    private fun addPackages(builder: Builder, packages: StringIterator, allow: Boolean) {
        while (packages.hasNext()) {
            val name = packages.next()
            try {
                if (allow) builder.addAllowedApplication(name) else builder.addDisallowedApplication(name)
            } catch (_: Exception) {
            }
        }
    }

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        interfaceListener = listener
        underlyingNetwork()?.let { pushInterface(it) }
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        if (interfaceListener === listener) interfaceListener = null
    }

    override fun getInterfaces(): NetworkInterfaceIterator {
        val cm = connectivity()
        val active = cm.activeNetwork
        val javaInterfaces = JavaInterface.getNetworkInterfaces()?.toList().orEmpty()
        val result = mutableListOf<BoxInterface>()
        val networks = cm.allNetworks.sortedByDescending { it == active }
        for (network in networks) {
            val caps = cm.getNetworkCapabilities(network) ?: continue
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) continue
            val link = cm.getLinkProperties(network) ?: continue
            val name = link.interfaceName ?: continue
            if (name == ownInterface || name.startsWith("tun")) continue
            val javaInterface = javaInterfaces.find { it.name == name } ?: continue
            val box = BoxInterface()
            box.name = name
            box.index = javaInterface.index
            runCatching { box.mtu = javaInterface.mtu }
            box.type = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Libbox.InterfaceTypeWIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Libbox.InterfaceTypeCellular
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Libbox.InterfaceTypeEthernet
                else -> Libbox.InterfaceTypeOther
            }
            box.metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            box.addresses = StringList(javaInterface.interfaceAddresses.mapNotNull { address ->
                val host = address.address.hostAddress?.substringBefore('%') ?: return@mapNotNull null
                "$host/${address.networkPrefixLength}"
            })
            box.dnsServer = StringList(link.dnsServers.mapNotNull { it.hostAddress?.substringBefore('%') })
            box.gateway = StringList(
                link.routes.filter { it.destination.prefixLength == 0 }.mapNotNull { route ->
                    route.gateway?.hostAddress?.substringBefore('%')
                },
            )
            var flags = 0
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                flags = flags or OsConstants.IFF_UP or OsConstants.IFF_RUNNING
            }
            if (javaInterface.isLoopback) flags = flags or OsConstants.IFF_LOOPBACK
            if (javaInterface.isPointToPoint) flags = flags or OsConstants.IFF_POINTOPOINT
            if (javaInterface.supportsMulticast()) flags = flags or OsConstants.IFF_MULTICAST
            box.flags = flags
            result += box
        }
        return InterfaceList(result)
    }

    override fun findConnectionOwner(protocol: Int, source: String, sourcePort: Int, destination: String, destinationPort: Int): ConnectionOwner {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) error("owner unavailable")
        val uid = connectivity().getConnectionOwnerUid(protocol, InetSocketAddress(source, sourcePort), InetSocketAddress(destination, destinationPort))
        if (uid == android.os.Process.INVALID_UID) error("owner not found")
        val packages = packageManager.getPackagesForUid(uid)?.toList().orEmpty()
        return ConnectionOwner().apply {
            userId = uid
            userName = packages.firstOrNull().orEmpty()
            setAndroidPackageNames(StringList(packages))
        }
    }

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true
    override fun usePlatformBridge(): Boolean = false
    override fun usePlatformShell(): Boolean = false
    override fun includeAllNetworks(): Boolean = false
    override fun underNetworkExtension(): Boolean = false
    override fun localDNSTransport(): LocalDNSTransport? = null
    override fun readWIFIState(): WIFIState? = null
    override fun registerMyInterface(name: String) { ownInterface = name }
    override fun clearDNSCache() {}
    override fun sendNotification(notification: Notification) {}
    override fun cancelNotification(identifier: String, typeId: Int) {}
    override fun startNeighborMonitor(listener: io.nekohasekai.libbox.NeighborUpdateListener) {}
    override fun closeNeighborMonitor(listener: io.nekohasekai.libbox.NeighborUpdateListener) {}
    override fun checkPlatformShell() = error("unsupported")
    override fun createBridge(options: io.nekohasekai.libbox.BridgeOptions) = error("unsupported")
    override fun lookupUser(name: String) = error("unsupported")
    override fun openShellSession(user: io.nekohasekai.libbox.PlatformUser, command: String, args: StringIterator, dir: String, flags: Int, mode: Int) = error("unsupported")
    override fun lookupSFTPServer(): String = ""
    override fun readSystemSSHHostKey(): String = ""
    override fun tailscaleHostname(): String = ""

    override fun writeDebugMessage(message: String?) {
        if (!message.isNullOrBlank()) {
            Log.i(TAG, message)
            Tunnel.pushLog(message)
        }
    }

    override fun serviceReload() {}
    override fun serviceStop() {
        if (replacing.get() || stopping.get() || userStop.get()) return
        if (!scheduleReconnect(reconnectReason.ifBlank { "Связь оборвалась" })) {
            Tunnel.markIdle()
        }
    }
    override fun getSystemProxyStatus(): SystemProxyStatus = SystemProxyStatus().apply { available = false; enabled = false }
    override fun setSystemProxyEnabled(enabled: Boolean) {}
    override fun connectSSHAgent(): Int = -1
    override fun triggerNativeCrash() { Log.e(TAG, "native crash requested") }

    override fun connected() {}
    override fun disconnected(message: String?) { if (!message.isNullOrBlank()) Tunnel.pushLog(message) }
    override fun clearLogs() {}
    override fun initializeClashMode(modeList: StringIterator?, currentMode: String?) {}
    override fun setDefaultLogLevel(level: Int) {}
    override fun updateClashMode(newMode: String?) {}
    override fun writeConnectionEvents(events: ConnectionEvents?) {
        if (events == null) return
        if (!Prefs(this).spyWatch || Tunnel.phase.value != Tunnel.Phase.Connected) return
        val iterator = events.iterator() ?: return
        while (iterator.hasNext()) {
            val event = iterator.next()
            if (event.type.toLong() != Libbox.ConnectionEventNew && event.type.toLong() != Libbox.ConnectionEventUpdate) continue
            val connection = event.connection ?: continue
            val host = SpyWatch.probeHost(connection.domain, connection.destination) ?: continue
            val packageName = packageFrom(connection.processInfo)
            if (packageName.isBlank()) continue
            noteSpy(packageName, host)
        }
    }

    override fun writeDNSQuery(query: DnsQuery?) {
        if (query == null) return
        if (!Prefs(this).spyWatch || Tunnel.phase.value != Tunnel.Phase.Connected) return
        val host = SpyWatch.probeHost(query.domain, null) ?: return
        val packageName = packageFrom(query.processInfo)
        if (packageName.isBlank()) return
        noteSpy(packageName, host)
    }

    private fun packageFrom(process: ProcessInfo?): String {
        if (process == null) return ""
        val names = process.packageNames()
        if (names != null) {
            while (names.hasNext()) {
                val name = names.next()
                if (name.isNotBlank()) return name
            }
        }
        return process.userName.orEmpty()
    }

    private fun noteSpy(packageName: String, host: String) {
        val now = System.currentTimeMillis()
        val last = spyCooldown[packageName] ?: 0L
        if (!SpyWatch.shouldAlert(Prefs(this).spyWatch, packageName, this.packageName, last, now)) return
        spyCooldown[packageName] = now
        Tunnel.spyHit.value = SpyHit(packageName, host, now)
        Tunnel.note.value = SpyWatch.alertText(packageName, host)
        Log.i(TAG, "spy $packageName -> $host")
        if (noticeLive && !noticeDismissed.get()) {
            showStatus(live = true)
        }
    }

    override fun writeLogs(logs: LogIterator?) {
        if (logs == null) return
        val auto = Prefs(this).selectedTag == "auto"
        val connected = Tunnel.phase.value == Tunnel.Phase.Connected
        while (logs.hasNext()) {
            val line = logs.next().message
            if (line.isBlank()) continue
            Log.i(TAG, line)
            val now = android.os.SystemClock.elapsedRealtime()
            if (Health.shouldRetest(line, auto, connected, now, lastRetest)) {
                lastRetest = now
                runCatching { client?.urlTest("auto") }
            }
        }
    }
    override fun writeOutbounds(items: OutboundGroupItemIterator?) {}
    override fun writeStatus(message: StatusMessage?) {
        if (message == null) return
        Tunnel.uplink.value = message.uplink
        Tunnel.downlink.value = message.downlink
        Tunnel.upTotal.value = message.uplinkTotal
        Tunnel.downTotal.value = message.downlinkTotal
        val prefs = Prefs(this)
        val connected = Tunnel.phase.value == Tunnel.Phase.Connected
        val now = System.currentTimeMillis()
        if (connected) holdWake(prefs.keepAwake)
        if (connected && (message.uplink > 0L || message.downlink > 0L || message.downlinkTotal >= Health.MIN_BYTES || message.uplinkTotal >= Health.MIN_BYTES)) {
            lastByteAt = now
            val tag = Tunnel.activeTag.value
            if (tag.isNotBlank() && tag != "auto" && (message.downlinkTotal >= Health.MIN_BYTES || message.uplinkTotal >= Health.MIN_BYTES)) {
                prefs.lastGoodTag = tag
            }
        }
        if (
            trafficWatchArmed.get() &&
            connected &&
            now - lastDeadAt > 5_000L &&
            Health.deadLink(
                auto = prefs.selectedTag == "auto",
                connected = connected,
                downTotal = message.downlinkTotal,
                upTotal = message.uplinkTotal,
                connectedAt = Tunnel.connectedAt.value,
                lastByteAt = lastByteAt,
                now = now,
            )
        ) {
            lastDeadAt = now
            val failed = Tunnel.activeTag.value
            if (failed.isNotBlank()) {
                val speeds = prefs.nodeSpeeds.toMutableMap()
                speeds.remove(failed)
                prefs.nodeSpeeds = speeds
                val delays = Tunnel.delays.value.toMutableMap()
                delays.remove(failed)
                Tunnel.delays.value = delays
                val next = NodePolicy.nextAuto(sessionNodes, failed, speeds, prefs.lastGoodTag)
                if (next != null) prefs.lastGoodTag = next.tag
            }
            Tunnel.note.value = "Сервер молчит, беру другой"
            scheduleReconnect("Сервер не провёл трафик")
        }
        if (noticeLive && !noticeDismissed.get() && prefs.noticeSpeed && connected) {
            val rates = "${Libbox.formatBytes(message.downlink)}/с · ${Libbox.formatBytes(message.uplink)}/с"
            if (rates != lastNoticeRates && (message.uplink > 0L || message.downlink > 0L || lastNoticeRates.isNotEmpty())) {
                showStatus(live = true)
            }
        }
    }

    override fun writeGroups(groups: OutboundGroupIterator?) {
        if (groups == null) return
        val delays = Tunnel.delays.value.toMutableMap()
        var active = Tunnel.activeTag.value
        var selectorPicked = ""
        while (groups.hasNext()) {
            val group = groups.next()
            val items = group.items
            if (items != null) {
                while (items.hasNext()) {
                    val item = items.next()
                    if (item.urlTestDelay in 1..60000) {
                        delays[item.tag] = item.urlTestDelay
                    }
                }
            }
            if (group.tag == "proxy") {
                val picked = group.selected.takeIf { it.isNotBlank() && it != "auto" && it != "proxy" }
                if (picked != null) selectorPicked = picked
            }
        }
        if (selectorPicked.isNotBlank()) active = selectorPicked
        Tunnel.delays.value = delays
        Tunnel.activeTag.value = active
        if (noticeLive && !noticeDismissed.get() && Tunnel.phase.value == Tunnel.Phase.Connected) {
            val label = serverLabel()
            if (label != postedLabel) showStatus(live = true)
        }
    }

    private fun connectivity() = getSystemService(ConnectivityManager::class.java)

    private fun RoutePrefix.toPrefix(): android.net.IpPrefix {
        return android.net.IpPrefix(InetAddress.getByName(address()), prefix())
    }

    companion object {
        const val ACTION_START = "app.vpnhybrid.START"
        const val ACTION_STOP = "app.vpnhybrid.STOP"
        const val ACTION_DISMISS = "app.vpnhybrid.DISMISS"
        const val ACTION_BOOT = "app.vpnhybrid.BOOT"
        const val EXTRA_TAG = "tag"
        private const val CHANNEL = "vpn-status"
        private const val NOTICE_ID = 1
        private const val TAG = "HybridVpn"
    }
}

private class StringList(values: List<String>) : StringIterator {
    private val data = values
    private var index = 0
    override fun len(): Int = data.size
    override fun hasNext(): Boolean = index < data.size
    override fun next(): String = data[index++]
}

private class InterfaceList(values: List<BoxInterface>) : NetworkInterfaceIterator {
    private val data = values
    private var index = 0
    override fun hasNext(): Boolean = index < data.size
    override fun next(): BoxInterface = data[index++]
}

object Core {
    @Volatile private var ready = false

    fun ensure(context: android.content.Context) {
        if (ready) return
        synchronized(this) {
            if (ready) return
            val options = SetupOptions()
            options.basePath = context.filesDir.absolutePath
            options.workingPath = context.filesDir.absolutePath
            options.tempPath = context.cacheDir.absolutePath
            options.fixAndroidStack = true
            options.logMaxLines = 200
            options.appVersion = "1.0.0"
            Libbox.setup(options)
            ready = true
        }
    }
}
