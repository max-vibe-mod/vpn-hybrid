package app.vpnhybrid

import android.app.Application
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.vpnhybrid.vpn.HybridVpnService
import app.vpnhybrid.vpn.Probe
import app.vpnhybrid.SpeedRank
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

data class AppRow(val packageName: String, val label: String)

class AppModel(app: Application) : AndroidViewModel(app) {
    private val store = ProfileStore(app)
    private val prefs = Prefs(app)

    private val _vault = MutableStateFlow(Vault())
    val vault = _vault.asStateFlow()
    private val _selected = MutableStateFlow(prefs.selectedTag)
    val selected = _selected.asStateFlow()
    private val _smooth = MutableStateFlow(prefs.smoothHandover)
    val smooth = _smooth.asStateFlow()
    private val _lan = MutableStateFlow(prefs.bypassLan)
    val lan = _lan.asStateFlow()
    private val _secure = MutableStateFlow(prefs.secureScreen)
    val secure = _secure.asStateFlow()
    private val _excluded = MutableStateFlow(prefs.excludedApps)
    val excluded = _excluded.asStateFlow()
    private val _hold = MutableStateFlow(prefs.holdWithoutVpn)
    val hold = _hold.asStateFlow()
    private val _split = MutableStateFlow(prefs.splitApps)
    val split = _split.asStateFlow()
    private val _retry = MutableStateFlow(prefs.autoReconnect)
    val retry = _retry.asStateFlow()
    private val _awake = MutableStateFlow(prefs.keepAwake)
    val awake = _awake.asStateFlow()
    private val _noticeSpeed = MutableStateFlow(prefs.noticeSpeed)
    val noticeSpeed = _noticeSpeed.asStateFlow()
    private val _pingShow = MutableStateFlow(prefs.pingShow)
    val pingShow = _pingShow.asStateFlow()
    private val _sniff = MutableStateFlow(prefs.sniffEnabled)
    val sniff = _sniff.asStateFlow()
    private val _remoteDns = MutableStateFlow(prefs.remoteDns)
    val remoteDns = _remoteDns.asStateFlow()
    private val _tlsFrag = MutableStateFlow(prefs.tlsRecordFragment)
    val tlsFrag = _tlsFrag.asStateFlow()
    private val _spyWatch = MutableStateFlow(prefs.spyWatch)
    val spyWatch = _spyWatch.asStateFlow()
    private val _blockQuic = MutableStateFlow(prefs.blockQuic)
    val blockQuic = _blockQuic.asStateFlow()
    private val refreshing = AtomicBoolean(false)
    private val _pings = MutableStateFlow<Map<String, Int>>(emptyMap())
    val pings = _pings.asStateFlow()
    private val _speeds = MutableStateFlow(prefs.nodeSpeeds)
    val speeds = _speeds.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _pinging = MutableStateFlow(false)
    val pinging = _pinging.asStateFlow()
    private var pingGeneration = 0
    private val _notice = MutableStateFlow("")
    val notice = _notice.asStateFlow()
    private val _apps = MutableStateFlow<List<AppRow>>(emptyList())
    val apps = _apps.asStateFlow()

    val nodes get() = _vault.value.subscriptions.flatMap { it.nodes }

    fun lastGoodTag(): String = prefs.lastGoodTag

    init {
        _vault.value = store.load()
        refreshSubscriptions()
    }

    fun importText(text: String) {
        viewModelScope.launch {
            _busy.value = true
            _notice.value = ""
            try {
                val fetched = withContext(Dispatchers.IO) { SubscriptionClient.load(text) }
                val drafts = Importer.parse(fetched.body)
                if (drafts.isEmpty()) error("В тексте нет серверов. Нужна ссылка подписки или конфиг.")
                val id = UUID.randomUUID().toString().take(8)
                val nodes = drafts.mapIndexed { index, draft ->
                    Node(
                        tag = "$id-$index",
                        name = draft.name.ifBlank { draft.protocol },
                        protocol = draft.protocol,
                        server = draft.server,
                        port = draft.port,
                        kind = draft.kind,
                        body = draft.body.toString(),
                    )
                }
                val title = when {
                    fetched.meta.title.isNotBlank() -> fetched.meta.title
                    text.trim().startsWith("http") -> text.trim().substringAfter("://").substringBefore("/").take(28)
                    nodes.size == 1 -> nodes.first().name
                    else -> "Подписка ${nodes.size}"
                }
                val next = _vault.value.copy(
                    subscriptions = _vault.value.subscriptions + Subscription(id, title, text.trim(), nodes, fetched.meta),
                )
                store.save(next)
                _vault.value = next
                prefs.markRefreshed(id, System.currentTimeMillis())
                _notice.value = "Добавлено серверов: ${nodes.size}"
            } catch (error: Exception) {
                _notice.value = error.message ?: "Не разобрал конфиг"
            } finally {
                _busy.value = false
            }
        }
    }

    fun deleteSubscription(id: String) {
        val removed = _vault.value.subscriptions.find { it.id == id }?.nodes?.map { it.tag }.orEmpty()
        val next = _vault.value.copy(subscriptions = _vault.value.subscriptions.filterNot { it.id == id })
        store.save(next)
        _vault.value = next
        if (_selected.value in removed) {
            prefs.selectedTag = "auto"
            _selected.value = "auto"
        }
    }

    fun select(tag: String) {
        prefs.selectedTag = tag
        _selected.value = tag
        if (Tunnel.phase.value == Tunnel.Phase.Connected) Tunnel.select(tag)
    }

    fun setSmooth(value: Boolean) {
        prefs.smoothHandover = value
        _smooth.value = value
    }

    fun setLan(value: Boolean) {
        prefs.bypassLan = value
        _lan.value = value
    }

    fun setSecure(value: Boolean) {
        prefs.secureScreen = value
        _secure.value = value
    }

    fun setSplit(value: Boolean) {
        prefs.splitApps = value
        _split.value = value
        if (value) loadApps()
    }

    fun setRetry(value: Boolean) {
        prefs.autoReconnect = value
        _retry.value = value
    }

    fun setAwake(value: Boolean) {
        prefs.keepAwake = value
        _awake.value = value
    }

    fun setNoticeSpeed(value: Boolean) {
        prefs.noticeSpeed = value
        _noticeSpeed.value = value
    }

    fun setPingShow(value: String) {
        prefs.pingShow = value
        _pingShow.value = value
    }

    fun setSniff(value: Boolean) {
        prefs.sniffEnabled = value
        _sniff.value = value
    }

    fun setRemoteDns(value: Boolean) {
        prefs.remoteDns = value
        _remoteDns.value = value
    }

    fun setTlsFrag(value: Boolean) {
        prefs.tlsRecordFragment = value
        _tlsFrag.value = value
    }

    fun setSpyWatch(value: Boolean) {
        prefs.spyWatch = value
        _spyWatch.value = value
        if (!value) Tunnel.spyHit.value = null
    }

    fun setBlockQuic(value: Boolean) {
        prefs.blockQuic = value
        _blockQuic.value = value
    }

    fun dismissSpy() {
        Tunnel.spyHit.value = null
    }

    fun excludeSpyApp() {
        val hit = Tunnel.spyHit.value ?: return
        if (!prefs.splitApps) {
            prefs.splitApps = true
            _split.value = true
        }
        toggleExcluded(hit.packageName)
        Tunnel.spyHit.value = null
        _notice.value = "«${SpyWatch.friendlyApp(hit.packageName)}» выведено из туннеля"
    }

    fun setHold(value: Boolean) {
        prefs.holdWithoutVpn = value
        _hold.value = value
        if (value) openVpnSettings()
    }

    fun openVpnSettings() {
        val intent = Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { getApplication<Application>().startActivity(intent) }
    }

    fun batteryUnrestricted(): Boolean {
        val app = getApplication<Application>()
        val pm = app.getSystemService(PowerManager::class.java) ?: return true
        return pm.isIgnoringBatteryOptimizations(app.packageName)
    }

    fun openBatteryProtection() {
        val app = getApplication<Application>()
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            .setData(Uri.parse("package:${app.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { app.startActivity(intent) }.onFailure {
            runCatching {
                app.startActivity(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }

    fun refreshSubscriptions() {
        if (!refreshing.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                var vaultNow = _vault.value
                var problem = ""
                for (sub in vaultNow.subscriptions.toList()) {
                    if (SubscriptionSync.remoteUrl(sub.source) == null) continue
                    val staleMeta = SubscriptionSync.needsMeta(sub)
                    if (!staleMeta && !SubscriptionSync.due(prefs.refreshedAt(sub.id), now)) continue
                    try {
                        val fetched = withContext(Dispatchers.IO) { SubscriptionClient.load(sub.source) }
                        val drafts = withContext(Dispatchers.IO) {
                            Importer.parse(fetched.body).map { draft ->
                                NodeDraft(
                                    name = draft.name,
                                    protocol = draft.protocol,
                                    server = draft.server,
                                    port = draft.port,
                                    kind = draft.kind,
                                    body = draft.body.toString(),
                                )
                            }
                        }
                        if (drafts.isEmpty()) {
                            problem = "Подписка «${sub.title}» пришла пустой, список не менял"
                            continue
                        }
                        val merged = SubscriptionSync.mergeOrKeep(sub, drafts, fetched.meta)
                        vaultNow = vaultNow.copy(
                            subscriptions = vaultNow.subscriptions.map { if (it.id == sub.id) merged else it },
                        )
                        prefs.markRefreshed(sub.id, now)
                        val tags = vaultNow.subscriptions.flatMap { it.nodes }
                        val selected = SubscriptionSync.selectedAfter(_selected.value, tags)
                        if (selected != _selected.value) {
                            prefs.selectedTag = selected
                            _selected.value = selected
                        }
                    } catch (_: Exception) {
                        problem = "Подписка «${sub.title}» не обновилась"
                    }
                }
                if (vaultNow != _vault.value) {
                    store.save(vaultNow)
                    _vault.value = vaultNow
                }
                if (problem.isNotBlank()) _notice.value = problem
            } finally {
                refreshing.set(false)
            }
        }
    }

    fun toggleExcluded(packageName: String) {
        val next = _excluded.value.toMutableSet()
        if (!next.add(packageName)) next.remove(packageName)
        prefs.excludedApps = next
        _excluded.value = next
    }

    fun loadApps() {
        if (_apps.value.isNotEmpty()) return
        viewModelScope.launch {
            val rows = withContext(Dispatchers.IO) {
                val pm = getApplication<Application>().packageManager
                pm.getInstalledApplications(PackageManager.GET_META_DATA)
                    .filter { it.packageName != getApplication<Application>().packageName }
                    .filter {
                        val flags = it.flags
                        (flags and ApplicationInfo.FLAG_SYSTEM) == 0 ||
                            (flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                    }
                    .map { AppRow(it.packageName, pm.getApplicationLabel(it).toString()) }
                    .sortedBy { it.label.lowercase() }
            }
            _apps.value = rows
        }
    }

    fun pingAll() {
        val snapshot = nodes
        if (snapshot.isEmpty() || _pinging.value) return
        if (Tunnel.phase.value == Tunnel.Phase.Connected || Tunnel.phase.value == Tunnel.Phase.Connecting) {
            _notice.value = "Полная проверка доступна, когда туннель выключен"
            return
        }
        val generation = ++pingGeneration
        val app = getApplication<Application>()
        viewModelScope.launch {
            _pinging.value = true
            val cellular = withContext(Dispatchers.IO) { Probe.cellularActive(app) }
            _notice.value = if (!cellular && snapshot.any { NodePolicy.isMobileOnly(it.name) }) {
                "Белые списки LTE проверяются только на мобильной сети"
            } else {
                ""
            }
            _pings.value = emptyMap()
            val result = withContext(Dispatchers.IO) {
                Probe.measure(app, snapshot) { ready ->
                    if (generation == pingGeneration) _pings.value = ready
                }
            }
            if (generation != pingGeneration) return@launch
            _pings.value = result
            val alive = result.filterValues { it in 1..60_000 }
            if (alive.isNotEmpty()) {
                _notice.value = "Проверяю скорость лучших серверов"
                val rates = withContext(Dispatchers.IO) {
                    Probe.speeds(app, snapshot, result, prefs.nodeSpeeds) { ready ->
                        if (generation == pingGeneration) _speeds.value = ready
                    }
                }
                if (generation == pingGeneration) {
                    prefs.nodeSpeeds = rates.filterValues { it > 0 }
                    _speeds.value = prefs.nodeSpeeds
                    val best = rates.maxByOrNull { it.value }?.value ?: 0
                    _notice.value = if (best > 0) {
                        "Автовыбор возьмёт сервер по скорости · до ${SpeedRank.text(best)}"
                    } else {
                        ""
                    }
                }
            }
            if (generation == pingGeneration) _pinging.value = false
        }
    }

    fun connect(tag: String? = null) {
        val app = getApplication<Application>()
        if (nodes.isEmpty()) {
            _notice.value = "Сначала вставьте подписку"
            return
        }
        val chosen = tag ?: _selected.value
        prefs.wantedTunnel = true
        prefs.selectedTag = chosen
        _selected.value = chosen
        Tunnel.error.value = ""
        Tunnel.note.value = ""
        Tunnel.upTotal.value = 0
        Tunnel.downTotal.value = 0
        Tunnel.uplink.value = 0
        Tunnel.downlink.value = 0
        Tunnel.connectedAt.value = 0
        Tunnel.activeTag.value = if (chosen == "auto") "" else chosen
        Tunnel.phase.value = Tunnel.Phase.Connecting
        ContextCompat.startForegroundService(
            app,
            Intent(app, HybridVpnService::class.java)
                .setAction(HybridVpnService.ACTION_START)
                .putExtra(HybridVpnService.EXTRA_TAG, chosen),
        )
    }

    fun disconnect() {
        val app = getApplication<Application>()
        prefs.wantedTunnel = false
        app.startService(Intent(app, HybridVpnService::class.java).setAction(HybridVpnService.ACTION_STOP))
    }

    fun reviveIfNeeded() {
        if (!prefs.wantedTunnel || !prefs.autoReconnect) return
        val phase = Tunnel.phase.value
        if (phase == Tunnel.Phase.Connected || phase == Tunnel.Phase.Connecting) return
        val app = getApplication<Application>()
        if (android.net.VpnService.prepare(app) != null) return
        ContextCompat.startForegroundService(
            app,
            Intent(app, HybridVpnService::class.java).setAction(HybridVpnService.ACTION_BOOT),
        )
    }
}
