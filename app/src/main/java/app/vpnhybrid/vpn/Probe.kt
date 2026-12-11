package app.vpnhybrid.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import app.vpnhybrid.ConfigBuilder
import app.vpnhybrid.LinkPolicy
import app.vpnhybrid.Node
import app.vpnhybrid.SpeedRank
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import io.nekohasekai.libbox.CommandClient
import io.nekohasekai.libbox.CommandClientHandler
import io.nekohasekai.libbox.CommandClientOptions
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.ConnectionEvents
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.DnsQuery
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.LogIterator
import io.nekohasekai.libbox.NetworkInterface as BoxInterface
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.Notification
import io.nekohasekai.libbox.OutboundGroup
import io.nekohasekai.libbox.OutboundGroupItemIterator
import io.nekohasekai.libbox.OutboundGroupIterator
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.StatusMessage
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.SystemProxyStatus
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import java.net.NetworkInterface as JavaInterface

object Probe {
    fun cellularActive(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
    }

    fun measure(context: Context, nodes: List<Node>, onUpdate: (Map<String, Int>) -> Unit): Map<String, Int> {
        val app = context.applicationContext
        val plan = LinkPolicy.plan(nodes, cellularActive(app))
        val merged = java.util.concurrent.ConcurrentHashMap<String, Int>()
        merged.putAll(plan.skipped)
        if (plan.skipped.isNotEmpty()) onUpdate(merged.toMap())
        runPass(app, plan.general, bindMobile = false, merged, onUpdate)
        runPass(app, plan.mobile, bindMobile = true, merged, onUpdate)
        return nodes.associate { node -> node.tag to (merged[node.tag] ?: -1) }
    }

    fun speeds(
        context: Context,
        nodes: List<Node>,
        delays: Map<String, Int>,
        knownSpeeds: Map<String, Int> = emptyMap(),
        onUpdate: (Map<String, Int>) -> Unit,
    ): Map<String, Int> {
        val candidates = SpeedRank.candidates(nodes, delays, knownSpeeds)
        if (candidates.isEmpty()) return emptyMap()
        val found = LinkedHashMap<String, Int>()
        for (node in candidates) {
            val rate = runCatching { Runner(context.applicationContext).throughput(node) }.getOrDefault(-1)
            found[node.tag] = rate
            onUpdate(found.toMap())
        }
        return found
    }

    private fun runPass(
        context: Context,
        nodes: List<Node>,
        bindMobile: Boolean,
        merged: java.util.concurrent.ConcurrentHashMap<String, Int>,
        onUpdate: (Map<String, Int>) -> Unit,
    ) {
        if (nodes.isEmpty()) return
        try {
            merged.putAll(Runner(context).measure(nodes, bindMobile) { ready ->
                merged.putAll(ready)
                onUpdate(merged.toMap())
            })
            onUpdate(merged.toMap())
        } catch (error: Exception) {
            android.util.Log.e("Probe", "measure", error)
            nodes.forEach { node ->
                if (!merged.containsKey(node.tag) || merged[node.tag] !in 1..60_000) merged[node.tag] = -1
            }
            onUpdate(merged.toMap())
        }
    }
}

private class Runner(private val context: Context) : PlatformInterface, CommandServerHandler, CommandClientHandler {
    private val found = HashMap<String, Int>()
    private var listener: InterfaceUpdateListener? = null
    private var cellNetwork: Network? = null

    fun throughput(node: Node): Int {
        Core.ensure(context)
        val config = ConfigBuilder.speedProbe(node, "8.8.8.8")
        Libbox.checkConfig(config)
        val server = Libbox.newCommandServer(this, this)
        try {
            server.start()
            val overrides = OverrideOptions()
            overrides.autoRedirect = false
            server.startOrReloadService(config, overrides)
            Thread.sleep(350)
            return downloadSample()
        } finally {
            runCatching { server.closeService() }
            runCatching { server.close() }
        }
    }

    private fun downloadSample(): Int {
        val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 17432))
        val url = URL("https://speed.cloudflare.com/__down?bytes=${SpeedRank.SAMPLE_BYTES}")
        val started = System.nanoTime()
        var read = 0L
        val connection = (url.openConnection(proxy) as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 12_000
            instanceFollowRedirects = true
            requestMethod = "GET"
        }
        try {
            connection.inputStream.use { input ->
                val buffer = ByteArray(16_384)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    read += n
                    if (read >= SpeedRank.SAMPLE_BYTES) break
                }
            }
        } catch (_: Exception) {
            return -1
        } finally {
            connection.disconnect()
        }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000L
        return SpeedRank.rate(read, elapsedMs)
    }

    fun measure(nodes: List<Node>, bindMobile: Boolean, onUpdate: (Map<String, Int>) -> Unit): Map<String, Int> {
        Core.ensure(context)
        val callback = if (bindMobile) requestCellular() else null
        val config = ConfigBuilder.probe(nodes, "8.8.8.8", bindMobile)
        Libbox.checkConfig(config)
        val server = Libbox.newCommandServer(this, this)
        var client: CommandClient? = null
        try {
            server.start()
            val overrides = OverrideOptions()
            overrides.autoRedirect = false
            server.startOrReloadService(config, overrides)
            val options = CommandClientOptions()
            options.addCommand(Libbox.CommandGroup)
            client = Libbox.newCommandClient(this, options)
            client.connect()
            Thread.sleep(400)
            client.urlTest("probe")
            val deadline = System.currentTimeMillis() + 16_000
            while (System.currentTimeMillis() < deadline) {
                val ready = synchronized(found) { found.filterValues { it in 1..60_000 } }
                if (ready.isNotEmpty()) onUpdate(ready)
                if (nodes.all { synchronized(found) { found[it.tag] } in 1..60_000 }) break
                Thread.sleep(350)
            }
        } finally {
            runCatching { client?.disconnect() }
            runCatching { server.closeService() }
            runCatching { server.close() }
            cellNetwork = null
            callback?.let { runCatching { context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
        }
        return nodes.associate { node ->
            val delay = synchronized(found) { found[node.tag] }
            node.tag to if (delay != null && delay in 1..60_000) delay else -1
        }
    }

    private fun requestCellular(): ConnectivityManager.NetworkCallback {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                cellNetwork = network
            }
        }
        cm.requestNetwork(request, callback)
        val deadline = android.os.SystemClock.elapsedRealtime() + 4_000
        while (android.os.SystemClock.elapsedRealtime() < deadline && cellNetwork == null) {
            Thread.sleep(150)
        }
        if (cellNetwork == null) {
            cellNetwork = cm.allNetworks.firstOrNull { network ->
                val caps = cm.getNetworkCapabilities(network) ?: return@firstOrNull false
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            }
        }
        return callback
    }

    override fun writeGroups(groups: OutboundGroupIterator?) {
        if (groups == null) return
        while (groups.hasNext()) {
            val group: OutboundGroup = groups.next()
            val items = group.items ?: continue
            while (items.hasNext()) {
                val item = items.next()
                val delay = item.urlTestDelay
                if (delay in 1..60_000) synchronized(found) { found[item.tag] = delay }
            }
        }
    }

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        this.listener = listener
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val network = cm.activeNetwork ?: return
        val link = cm.getLinkProperties(network) ?: return
        val name = link.interfaceName ?: return
        val index = runCatching { JavaInterface.getByName(name).index }.getOrNull() ?: return
        val caps = cm.getNetworkCapabilities(network)
        val expensive = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false
        listener.updateDefaultInterface(name, index, expensive, false)
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        if (this.listener === listener) this.listener = null
    }

    override fun getInterfaces(): NetworkInterfaceIterator {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val active = cm.activeNetwork
        val javaInterfaces = JavaInterface.getNetworkInterfaces()?.toList().orEmpty()
        val result = mutableListOf<BoxInterface>()
        for (network in cm.allNetworks.sortedByDescending { it == active }) {
            val caps = cm.getNetworkCapabilities(network) ?: continue
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) continue
            val link = cm.getLinkProperties(network) ?: continue
            val name = link.interfaceName ?: continue
            if (name.startsWith("tun")) continue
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
            box.addresses = ProbeStrings(javaInterface.interfaceAddresses.mapNotNull { address ->
                val host = address.address.hostAddress?.substringBefore('%') ?: return@mapNotNull null
                "$host/${address.networkPrefixLength}"
            })
            box.dnsServer = ProbeStrings(link.dnsServers.mapNotNull { it.hostAddress?.substringBefore('%') })
            box.gateway = ProbeStrings(link.routes.filter { it.destination.prefixLength == 0 }.mapNotNull { it.gateway?.hostAddress?.substringBefore('%') })
            var flags = 0
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) flags = flags or OsConstants.IFF_UP or OsConstants.IFF_RUNNING
            if (javaInterface.isLoopback) flags = flags or OsConstants.IFF_LOOPBACK
            box.flags = flags
            result += box
        }
        return ProbeInterfaces(result)
    }
    override fun autoDetectInterfaceControl(fd: Int) {
        val network = cellNetwork ?: return
        val owned = ParcelFileDescriptor.adoptFd(fd)
        try {
            network.bindSocket(owned.fileDescriptor)
        } catch (error: Exception) {
            android.util.Log.e("Probe", "bind cellular", error)
        } finally {
            owned.detachFd()
        }
    }
    override fun openTun(options: TunOptions): Int = error("probe has no tunnel")
    override fun usePlatformAutoDetectInterfaceControl(): Boolean = cellNetwork != null
    override fun usePlatformBridge(): Boolean = false
    override fun usePlatformShell(): Boolean = false
    override fun includeAllNetworks(): Boolean = false
    override fun underNetworkExtension(): Boolean = false
    override fun localDNSTransport(): LocalDNSTransport? = null
    override fun readWIFIState(): WIFIState? = null
    override fun registerMyInterface(name: String) {}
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
    override fun findConnectionOwner(protocol: Int, source: String, sourcePort: Int, destination: String, destinationPort: Int): ConnectionOwner = error("unsupported")
    override fun writeDebugMessage(message: String?) {}
    override fun serviceReload() {}
    override fun serviceStop() {}
    override fun getSystemProxyStatus(): SystemProxyStatus = SystemProxyStatus().apply { available = false; enabled = false }
    override fun setSystemProxyEnabled(enabled: Boolean) {}
    override fun connectSSHAgent(): Int = -1
    override fun triggerNativeCrash() {}
    override fun connected() {}
    override fun disconnected(message: String?) {}
    override fun clearLogs() {}
    override fun initializeClashMode(modeList: StringIterator?, currentMode: String?) {}
    override fun setDefaultLogLevel(level: Int) {}
    override fun updateClashMode(newMode: String?) {}
    override fun writeConnectionEvents(events: ConnectionEvents?) {}
    override fun writeDNSQuery(query: DnsQuery?) {}
    override fun writeLogs(logs: LogIterator?) {}
    override fun writeOutbounds(items: OutboundGroupItemIterator?) {}
    override fun writeStatus(message: StatusMessage?) {}
}

private class ProbeStrings(values: List<String>) : StringIterator {
    private val data = values
    private var index = 0
    override fun len(): Int = data.size
    override fun hasNext(): Boolean = index < data.size
    override fun next(): String = data[index++]
}

private class ProbeInterfaces(values: List<BoxInterface>) : NetworkInterfaceIterator {
    private val data = values
    private var index = 0
    override fun hasNext(): Boolean = index < data.size
    override fun next(): BoxInterface = data[index++]
}
