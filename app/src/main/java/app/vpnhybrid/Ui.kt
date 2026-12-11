package app.vpnhybrid

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import io.nekohasekai.libbox.Libbox

private val Ink = Color(0xFF161618)
private val Card = Color(0xFF242428)
private val Line = Color(0xFF3A3A40)
private val Mute = Color(0xFFA1A1A8)
private val Paper = Color(0xFFE8E8EA)
private val PingGood = Color(0xFF3DDC84)
private val PingMid = Color(0xFFE2C14A)
private val PingSlow = Color(0xFFE07A3D)
private val PingBad = Color(0xFFE25B5B)

@Composable
fun HybridTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = androidx.compose.material3.darkColorScheme(
            background = Ink,
            surface = Card,
            primary = Paper,
            onPrimary = Color.Black,
            onBackground = Color.White,
            onSurface = Color.White,
        ),
        content = content,
    )
}

@Composable
fun Shell(model: AppModel, onPower: () -> Unit, onConnect: (String) -> Unit, onShare: (String) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var showApps by remember { mutableStateOf(false) }
    var qr by remember { mutableStateOf<String?>(null) }
    var openSubs by remember { mutableStateOf(setOf<String>()) }
    var knownSubs by remember { mutableStateOf(setOf<String>()) }
    val vault by model.vault.collectAsState()
    val selected by model.selected.collectAsState()
    LaunchedEffect(vault.subscriptions.map { it.id }, selected) {
        val ids = vault.subscriptions.map { it.id }.toSet()
        val fresh = ids - knownSubs
        openSubs = when {
            knownSubs.isEmpty() && ids.isNotEmpty() -> {
                val hold = vault.subscriptions.firstOrNull { sub -> sub.nodes.any { it.tag == selected } }?.id ?: ids.first()
                setOf(hold)
            }
            else -> (openSubs intersect ids) + fresh
        }
        knownSubs = ids
    }
    val openSub: (String) -> Unit = { id ->
        openSubs = openSubs + id
        tab = 1
    }
    Column(Modifier.fillMaxSize().background(Ink).statusBarsPadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AnimatedContent(tab, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(140)) }, label = "tab") { page ->
                when (page) {
                    0 -> HomePage(model, onPower, onConnect, { tab = 2 }, { qr = it }, openSub) { showApps = true; tab = 3 }
                    1 -> ServersPage(model, { tab = 2 }, onConnect, openSubs) { id ->
                        openSubs = if (id in openSubs) openSubs - id else openSubs + id
                    }
                    2 -> ImportPage(model, onShare) { qr = it }
                    else -> SettingsPage(model, showApps)
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().navigationBarsPadding()) {
            val compact = maxWidth < 380.dp
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = if (compact) 8.dp else 16.dp, end = if (compact) 8.dp else 16.dp, bottom = if (compact) 10.dp else 18.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Card)
                    .border(1.dp, Line, RoundedCornerShape(24.dp))
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            ) {
                listOf("Главная", "Серверы", "Импорт", "Настройки").forEachIndexed { index, title ->
                    val active = tab == index
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (active) Color(0xFF323238) else Color.Transparent)
                            .clickable { tab = index }
                            .padding(horizontal = 4.dp, vertical = if (compact) 10.dp else 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            title,
                            color = if (active) Color.White else Mute,
                            fontSize = if (compact) 11.sp else 13.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
    if (qr != null) {
        QrDialog(qr!!, { onShare(qr!!) }, { qr = null })
    }
}

@Composable
private fun HomePage(
    model: AppModel,
    onPower: () -> Unit,
    onConnect: (String) -> Unit,
    onAdd: () -> Unit,
    onQr: (String) -> Unit,
    onOpenSub: (String) -> Unit,
    onApps: () -> Unit,
) {
    val phase by Tunnel.phase.collectAsState()
    val error by Tunnel.error.collectAsState()
    val note by Tunnel.note.collectAsState()
    val up by Tunnel.upTotal.collectAsState()
    val down by Tunnel.downTotal.collectAsState()
    val upRate by Tunnel.uplink.collectAsState()
    val downRate by Tunnel.downlink.collectAsState()
    val connectedAt by Tunnel.connectedAt.collectAsState()
    val selected by model.selected.collectAsState()
    val active by Tunnel.activeTag.collectAsState()
    val delays by Tunnel.delays.collectAsState()
    val pings by model.pings.collectAsState()
    val vault by model.vault.collectAsState()
    val nodes = vault.subscriptions.flatMap { it.nodes }
    val livePhase = phase == Tunnel.Phase.Connected || phase == Tunnel.Phase.Connecting
    val shown = when {
        selected != "auto" -> nodes.find { it.tag == selected }
        livePhase -> nodes.find { it.tag == active }
        else -> null
    }
    val title = when {
        selected == "auto" && livePhase && shown != null -> shown.name
        selected == "auto" -> "Автовыбор"
        shown != null -> shown.name
        else -> "Нет сервера"
    }
    val detail = when {
        shown != null -> NodeFace.line(shown.protocol, shown.body)
        selected == "auto" -> "Hysteria2 и VLESS, кто быстрее"
        else -> ""
    }
    val delay = shown?.tag?.let { pings[it] ?: delays[it] }
    val speeds by model.speeds.collectAsState()
    val pingShow by model.pingShow.collectAsState()
    val pingMode = LinkPolicy.parsePingShow(pingShow)
    val next = if (selected == "auto") NodePolicy.nextAuto(nodes, active, speeds, model.lastGoodTag()) else null
    val glance = HomeGlance.preview(nodes, selected, active, speeds, delays, lastGood = model.lastGoodTag())
    val measured = shown?.tag?.let { speeds[it] }?.takeIf { it > 0 }?.let { SpeedRank.text(it) }.orEmpty()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(phase, connectedAt) {
        if (phase == Tunnel.Phase.Connected && connectedAt > 0L) {
            while (true) {
                now = System.currentTimeMillis()
                delay(1000)
            }
        }
    }
    val hint = HomeGlance.hint(phase.name)
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val frame = HomeLayout.frame(maxWidth.value.toInt(), maxHeight.value.toInt())
    val short = frame.short
    val side = frame.side.dp
    val button = frame.button.dp
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = side),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(if (short) 10.dp else 22.dp))
        Text("VPN HYBRID", color = Mute, fontSize = 12.sp, letterSpacing = 3.sp)
        Spacer(Modifier.height(if (short) 12.dp else 24.dp))
        GazeButton(phase, onPower, Modifier.size(button))
        Spacer(Modifier.height(if (short) 12.dp else 22.dp))
        Text(
            when (phase) {
                Tunnel.Phase.Idle -> "Отключено"
                Tunnel.Phase.Connecting -> "Подключение"
                Tunnel.Phase.Connected -> "Подключено"
                Tunnel.Phase.Error -> "Ошибка"
            },
            color = Color.White,
            fontSize = 26.sp,
            fontWeight = FontWeight.Medium,
        )
        Text(
            hint.ifBlank { " " },
            color = Mute,
            fontSize = 13.sp,
            modifier = Modifier.padding(top = 4.dp).height(20.dp),
        )
        Text(title, color = Mute, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        if (detail.isNotBlank()) {
            Text(detail, color = Mute, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
        }
        if (!livePhase && measured.isNotBlank()) {
            Text(measured, color = Paper, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
        }
        if (!livePhase && delay != null) {
            val digits = HomeGlance.delayLabel(delay, pingMode, waiting = false)
            Row(
                Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (LinkPolicy.showDot(pingMode, delay)) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(pingColor(delay)))
                }
                if (digits.isNotBlank()) {
                    Text(digits, color = pingColor(delay), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        if (livePhase) {
            val lasted = NodeFace.liveDuration(connectedAt, now, connecting = phase == Tunnel.Phase.Connecting)
            Row(
                Modifier.padding(top = 8.dp).height(18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(lasted, color = Paper, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                if (delay != null) {
                    if (LinkPolicy.showDot(pingMode, delay)) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(pingColor(delay)))
                    }
                    val digits = HomeGlance.delayLabel(delay, pingMode, waiting = false)
                    if (digits.isNotBlank()) {
                        Text(digits, color = pingColor(delay), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            Text(
                "${NodeFace.liveRate(downRate)}  ·  ${NodeFace.liveRate(upRate)}",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(top = 8.dp).height(20.dp),
            )
        }
        if (phase == Tunnel.Phase.Error && error.isNotBlank()) {
            Text(error, color = Color(0xFFD7D7DC), fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp, start = 8.dp, end = 8.dp))
            if (next != null) {
                Text(
                    "Другой сервер",
                    color = Color.Black,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 10.dp).clip(RoundedCornerShape(14.dp)).background(Paper).clickable { onConnect(next.tag) }.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        } else if (note.isNotBlank()) {
            Text(note, color = Mute, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
        }
        val spy by Tunnel.spyHit.collectAsState()
        if (spy != null) {
            Spacer(Modifier.height(12.dp))
            SpyCard(spy!!, onDismiss = { model.dismissSpy() }, onExclude = { model.excludeSpyApp() })
        }
        val provider = vault.subscriptions.firstOrNull()
        if (provider != null) {
            Spacer(Modifier.height(if (short) 12.dp else 16.dp))
            ProviderCard(provider)
        }
        if (glance.isNotEmpty()) {
            Spacer(Modifier.height(if (short) 12.dp else 16.dp))
            HomeServers(glance, selected, active, phase, pings, delays, speeds, pingMode, onConnect)
        }
        Spacer(Modifier.height(if (short) 12.dp else 18.dp))
        SubscriptionCard(vault.subscriptions, onAdd, onQr, onOpenSub)
        Spacer(Modifier.height(12.dp))
        ExcludeCard(model, onApps)
        if (nodes.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Stat("Отправлено", formatTotal(up), Modifier.weight(1f))
                Stat("Получено", formatTotal(down), Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    }
}

@Composable
private fun SpyCard(hit: SpyHit, onDismiss: () -> Unit, onExclude: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFF2A2222))
            .border(1.dp, Color(0xFF5A3A3A), RoundedCornerShape(20.dp))
            .padding(14.dp),
    ) {
        Text("Проверка VPN", color = Color(0xFFE2C14A), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text(
            SpyWatch.alertText(hit.packageName, hit.host),
            color = Color.White,
            fontSize = 14.sp,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            "Приложение ходит на сервис проверки IP через туннель. Системный значок VPN Android чужому коду всё равно виден — скрыть его без root нельзя.",
            color = Mute,
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 6.dp),
        )
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "Мимо VPN",
                color = Color.Black,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Paper).clickable(onClick = onExclude).padding(horizontal = 12.dp, vertical = 8.dp),
            )
            Text(
                "Скрыть",
                color = Paper,
                fontSize = 13.sp,
                modifier = Modifier.clickable(onClick = onDismiss).padding(horizontal = 8.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun ProviderCard(sub: Subscription) {
    val days = SubFace.daysLeft(sub.meta.expire)
    val traffic = SubFace.traffic(sub.meta.upload, sub.meta.download, sub.meta.total)
    val name = sub.meta.title.ifBlank { sub.title }.ifBlank { "Подписка" }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Card)
            .border(1.dp, Line, RoundedCornerShape(20.dp))
            .padding(14.dp),
    ) {
        Text("ТЕКУЩИЙ ПРОВАЙДЕР", color = Mute, fontSize = 11.sp, letterSpacing = 1.5.sp)
        Text(name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        if (days.isNotBlank() || traffic.isNotBlank()) {
            Row(
                Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (days.isNotBlank()) {
                    Text(days, color = Paper, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
                if (days.isNotBlank() && traffic.isNotBlank()) {
                    Text("·", color = Mute, fontSize = 13.sp)
                }
                if (traffic.isNotBlank()) {
                    Text(traffic, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        } else {
            Text("${sub.nodes.size} серверов", color = Mute, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun HomeServers(
    nodes: List<Node>,
    selected: String,
    active: String,
    phase: Tunnel.Phase,
    pings: Map<String, Int>,
    delays: Map<String, Int>,
    speeds: Map<String, Int>,
    pingMode: LinkPolicy.PingShow,
    onConnect: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text("Серверы", color = Color.White, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 8.dp))
        nodes.forEachIndexed { index, node ->
            if (index > 0) Spacer(Modifier.height(8.dp))
            val delay = pings[node.tag] ?: delays[node.tag]
            val live = phase == Tunnel.Phase.Connected && (active == node.tag || (selected == node.tag && selected != "auto"))
            val picked = selected == node.tag || (selected == "auto" && active == node.tag)
            ServerRow(
                title = node.name,
                subtitle = NodeFace.line(node.protocol, node.body),
                picked = picked,
                delay = delay,
                live = live,
                speed = speeds[node.tag],
                pingMode = pingMode,
                connecting = phase == Tunnel.Phase.Connecting && (selected == node.tag || (selected == "auto" && active == node.tag)),
            ) { onConnect(node.tag) }
        }
    }
}

@Composable
private fun ExcludeCard(model: AppModel, onApps: () -> Unit) {
    val excluded by model.excluded.collectAsState()
    val apps by model.apps.collectAsState()
    val split by model.split.collectAsState()
    LaunchedEffect(split && excluded.isNotEmpty()) {
        if (split && excluded.isNotEmpty()) model.loadApps()
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Card).border(1.dp, Line, RoundedCornerShape(20.dp)).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (split) "Напрямую" else "Весь трафик", color = Color.White, fontWeight = FontWeight.Medium)
                Text(
                    when {
                        !split -> "Все приложения идут через VPN"
                        excluded.isEmpty() -> "Отметь те, что ругаются. Их трафик пойдёт как без VPN"
                        else -> "Мимо VPN: ${excluded.size}"
                    },
                    color = Mute,
                    fontSize = 12.sp,
                )
            }
            Text(if (split) "Выбрать" else "Изменить", color = Paper, fontSize = 13.sp, modifier = Modifier.clickable {
                if (!split) model.setSplit(true)
                onApps()
            }.padding(6.dp))
        }
        if (split) excluded.take(4).forEach { packageName ->
            val label = apps.find { it.packageName == packageName }?.label ?: packageName.substringAfterLast('.')
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(
                    "Вернуть",
                    color = Paper,
                    fontSize = 13.sp,
                    modifier = Modifier.clickable { model.toggleExcluded(packageName) }.padding(6.dp),
                )
            }
        }
    }
}

@Composable
private fun SubscriptionCard(subs: List<Subscription>, onAdd: () -> Unit, onQr: (String) -> Unit, onOpen: (String) -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Card).border(1.dp, Line, RoundedCornerShape(20.dp)).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Подписки", color = Color.White, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text("Добавить", color = Paper, fontSize = 13.sp, modifier = Modifier.clickable(onClick = onAdd).padding(6.dp))
        }
        if (subs.isEmpty()) {
            Text("Ссылки ещё нет", color = Mute, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        } else {
            subs.take(3).forEach { sub ->
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable { onOpen(sub.id) }.padding(vertical = 2.dp)) {
                        Text(sub.meta.title.ifBlank { sub.title }, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val days = SubFace.daysLeft(sub.meta.expire)
                        val traffic = SubFace.traffic(sub.meta.upload, sub.meta.download, sub.meta.total)
                        Text(
                            listOfNotNull(
                                "${sub.nodes.size} серверов",
                                days.takeIf { it.isNotBlank() },
                                traffic.takeIf { it.isNotBlank() },
                            ).joinToString(" · "),
                            color = Mute,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text("QR", color = Paper, fontSize = 13.sp, modifier = Modifier.clickable { onQr(sub.source) }.padding(8.dp))
                }
            }
        }
    }
}

@Composable
private fun ServersPage(
    model: AppModel,
    onAdd: () -> Unit,
    onConnect: (String) -> Unit,
    openSubs: Set<String>,
    onToggle: (String) -> Unit,
) {
    val vault by model.vault.collectAsState()
    val selected by model.selected.collectAsState()
    val pings by model.pings.collectAsState()
    val speeds by model.speeds.collectAsState()
    val delays by Tunnel.delays.collectAsState()
    val pinging by model.pinging.collectAsState()
    val pingShow by model.pingShow.collectAsState()
    val phase by Tunnel.phase.collectAsState()
    val activeTag by Tunnel.activeTag.collectAsState()
    val pingMode = LinkPolicy.parsePingShow(pingShow)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = if (maxWidth < 360.dp) 12.dp else 18.dp
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = side),
            contentPadding = PaddingValues(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Spacer(Modifier.height(8.dp))
                if (maxWidth < 360.dp) {
                    Text("Серверы", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Ghost("Добавить", onAdd)
                        PingButton(pinging) { model.pingAll() }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Серверы", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Ghost("Добавить", onAdd)
                        Spacer(Modifier.size(8.dp))
                        PingButton(pinging) { model.pingAll() }
                    }
                }
                Spacer(Modifier.height(6.dp))
                val notice by model.notice.collectAsState()
                if (notice.isNotBlank()) {
                    Text(notice, color = Mute, fontSize = 12.sp, modifier = Modifier.padding(bottom = 4.dp))
                }
                ServerRow(
                    "Автовыбор",
                    "Сначала скорость, потом пинг. Белые списки LTE не входят",
                    selected == "auto",
                    pings["auto"] ?: delays["auto"],
                    live = selected == "auto" && phase == Tunnel.Phase.Connected && activeTag.isNotBlank(),
                    waiting = pinging,
                    connecting = selected == "auto" && phase == Tunnel.Phase.Connecting,
                ) { onConnect("auto") }
            }
            if (vault.subscriptions.isEmpty()) {
                item { Text("Подписок пока нет", color = Mute, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp)) }
            }
            for (sub in vault.subscriptions) {
                val open = sub.id in openSubs
                item(key = "sub-${sub.id}") {
                    SubscriptionFolder(sub, open) { onToggle(sub.id) }
                }
                if (open) {
                    items(sub.nodes, key = { it.tag }) { node ->
                        val delay = pings[node.tag] ?: delays[node.tag]
                        val live = phase == Tunnel.Phase.Connected && (
                            activeTag == node.tag || (selected == node.tag && selected != "auto")
                        )
                        val hint = if (NodePolicy.isMobileOnly(node.name)) {
                            "Только мобильная сеть · ${node.protocol}"
                        } else {
                            NodeFace.line(node.protocol, node.body)
                        }
                        ServerRow(
                            node.name,
                            hint,
                            selected == node.tag || (selected == "auto" && activeTag == node.tag),
                            delay,
                            live = live,
                            waiting = pinging && delay == null,
                            speed = speeds[node.tag],
                            pingMode = pingMode,
                            connecting = phase == Tunnel.Phase.Connecting && selected == node.tag,
                        ) { onConnect(node.tag) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubscriptionFolder(sub: Subscription, open: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF1C1C20))
            .border(1.dp, Line, RoundedCornerShape(16.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(sub.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${sub.nodes.size} серверов", color = Mute, fontSize = 12.sp)
        }
        Text(if (open) "Скрыть" else "Открыть", color = Paper, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ServerRow(
    title: String,
    subtitle: String,
    picked: Boolean,
    delay: Int?,
    live: Boolean = false,
    waiting: Boolean = false,
    speed: Int? = null,
    pingMode: LinkPolicy.PingShow = LinkPolicy.PingShow.Both,
    connecting: Boolean = false,
    onClick: () -> Unit,
) {
    val action = when {
        live -> "В сети"
        connecting -> "…"
        else -> "Подключить"
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (live) Color(0xFF2A2E2A) else if (picked) Color(0xFF2E2E34) else Card)
            .border(1.dp, if (live) PingGood else if (picked) Paper else Line, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (live) {
            Box(Modifier.padding(end = 10.dp).size(8.dp).clip(CircleShape).background(PingGood))
        }
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = Mute, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val tint = pingColor(delay)
                if (LinkPolicy.showDot(pingMode, delay)) {
                    Box(Modifier.padding(end = 6.dp).size(7.dp).clip(CircleShape).background(tint))
                }
                val digits = LinkPolicy.showDigits(pingMode, delay, waiting)
                if (digits.isNotEmpty()) {
                    Text(
                        digits,
                        color = tint,
                        fontSize = if (delay != null && delay < 0) 11.sp else 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
            val rate = speed?.takeIf { it > 0 }?.let { SpeedRank.text(it) }.orEmpty()
            if (rate.isNotEmpty()) {
                Text(rate, color = Paper, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 2.dp))
            }
            Text(
                action,
                color = when {
                    live -> Color.Black
                    connecting -> Mute
                    else -> Color.Black
                },
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .padding(top = 6.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        when {
                            live -> PingGood
                            connecting -> Color(0xFF3A3A40)
                            else -> Paper
                        },
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun ImportPage(model: AppModel, onShare: (String) -> Unit, onQr: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val vault by model.vault.collectAsState()
    val busy by model.busy.collectAsState()
    val notice by model.notice.collectAsState()
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(14.dp))
        Text("Импорт", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        Text("Ссылка подписки или конфиг.", color = Mute, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
        BasicTextField(
            value = text,
            onValueChange = { text = it },
            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
            cursorBrush = SolidColor(Paper),
            modifier = Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(16.dp)).background(Card).border(1.dp, Line, RoundedCornerShape(16.dp)).padding(14.dp),
            decorationBox = { inner ->
                Box {
                    if (text.isEmpty()) Text("Вставьте ссылку", color = Mute)
                    inner()
                }
            },
        )
        Spacer(Modifier.height(12.dp))
        LightButton(if (busy) "Читаю…" else "Добавить") { if (!busy && text.isNotBlank()) model.importText(text) }
        if (notice.isNotBlank()) Text(notice, color = Mute, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
        Spacer(Modifier.height(14.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(vault.subscriptions, key = { it.id }) { sub ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).border(1.dp, Line, RoundedCornerShape(16.dp)).padding(16.dp)) {
                    Text(sub.title, color = Color.White, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${sub.nodes.size} серверов", color = Mute, fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text("QR", color = Paper, modifier = Modifier.clickable { onQr(sub.source) })
                        Text("Поделиться", color = Color.White, modifier = Modifier.clickable { onShare(sub.source) })
                        Text("Удалить", color = Mute, modifier = Modifier.clickable { model.deleteSubscription(sub.id) })
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsPage(model: AppModel, openApps: Boolean) {
    val smooth by model.smooth.collectAsState()
    val lan by model.lan.collectAsState()
    val secure by model.secure.collectAsState()
    val hold by model.hold.collectAsState()
    val split by model.split.collectAsState()
    val retry by model.retry.collectAsState()
    val awake by model.awake.collectAsState()
    val noticeSpeed by model.noticeSpeed.collectAsState()
    val pingShow by model.pingShow.collectAsState()
    val sniff by model.sniff.collectAsState()
    val remoteDns by model.remoteDns.collectAsState()
    val tlsFrag by model.tlsFrag.collectAsState()
    val spyWatch by model.spyWatch.collectAsState()
    val blockQuic by model.blockQuic.collectAsState()
    val excluded by model.excluded.collectAsState()
    val apps by model.apps.collectAsState()
    var showApps by remember { mutableStateOf(openApps) }
    var filter by remember { mutableStateOf("") }
    val batteryOk = remember { model.batteryUnrestricted() }
    LaunchedEffect(openApps) {
        if (openApps) {
            showApps = true
            model.loadApps()
        }
    }
    val visible = apps.filter {
        filter.isBlank() || it.label.contains(filter, ignoreCase = true) || it.packageName.contains(filter, ignoreCase = true)
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 18.dp), contentPadding = PaddingValues(bottom = 28.dp)) {
        item {
            Spacer(Modifier.height(14.dp))
            Text("Настройки", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(6.dp))
            Text(
                "sing-box ${runCatching { Libbox.version() }.getOrDefault("")} · XHTTP",
                color = Mute,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(16.dp))
        }
        item {
            SettingsBlock("Туннель", "Стабильность связи и фон") {
                ToggleRow("Плавный переход сети", "Wi‑Fi пропал — туннель уходит на мобильный", smooth) { model.setSmooth(it) }
                SettingsDivider()
                ToggleRow(
                    "Само поднимать туннель",
                    "Сервер замолчал — подключение повторяется само",
                    retry,
                ) { model.setRetry(it) }
                SettingsDivider()
                ToggleRow(
                    "Держать устройство активным",
                    "На Xiaomi туннель не засыпает ночью",
                    awake,
                ) { model.setAwake(it) }
                SettingsDivider()
                ActionRow(
                    title = if (batteryOk) "Батарея не режет VPN" else "Не убивать VPN в фоне",
                    subtitle = if (batteryOk) {
                        "Оболочка уже не ограничивает приложение"
                    } else {
                        "Системный запрос: VPN реже падает в фоне"
                    },
                    trailing = if (batteryOk) "OK" else "Открыть",
                    onClick = { model.openBatteryProtection() },
                )
            }
        }
        item {
            SettingsBlock("Обход ТСПУ", "DNS, sniff и протоколы") {
                ToggleRow(
                    "Определять протокол (sniff)",
                    "Нужно для маршрутизации по доменам",
                    sniff,
                ) { model.setSniff(it) }
                SettingsDivider()
                ToggleRow(
                    "DNS через VPN (DoH)",
                    "Запросы DNS идут через туннель",
                    remoteDns,
                ) { model.setRemoteDns(it) }
                SettingsDivider()
                ToggleRow(
                    "Дробить TLS-записи",
                    "Против DPI на VLESS/Reality. На Hysteria не действует",
                    tlsFrag,
                ) { model.setTlsFrag(it) }
                SettingsDivider()
                ToggleRow(
                    "Блокировать QUIC",
                    "YouTube и сайты уходят на TCP — стабильнее через VPN",
                    blockQuic,
                ) { model.setBlockQuic(it) }
            }
        }
        item {
            SettingsBlock("Маршрутизация", "Что идёт через туннель") {
                ToggleRow("Локальная сеть напрямую", "Роутер и принтер не через VPN", lan) { model.setLan(it) }
                SettingsDivider()
                ToggleRow(
                    "Часть приложений напрямую",
                    "Отмеченные живут как без VPN. Значок VPN в шторке остаётся",
                    split,
                ) {
                    model.setSplit(it)
                    if (it) {
                        showApps = true
                        model.loadApps()
                    }
                }
                SettingsDivider()
                ToggleRow(
                    "Без VPN сети нет",
                    "Откроет системные настройки Always-on VPN",
                    hold,
                ) { model.setHold(it) }
                SettingsDivider()
                ActionRow(
                    title = if (excluded.isNotEmpty()) "Приложения вне туннеля · ${excluded.size}" else "Приложения вне туннеля",
                    subtitle = if (showApps) "Список открыт" else "Выберите, что вывести из туннеля",
                    trailing = if (showApps) "Скрыть" else "Список",
                    onClick = {
                        showApps = !showApps
                        if (showApps) model.loadApps()
                    },
                )
            }
        }
        if (showApps) {
            item {
                BasicTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                    cursorBrush = SolidColor(Paper),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Card)
                        .border(1.dp, Line, RoundedCornerShape(16.dp))
                        .padding(12.dp),
                    decorationBox = { inner ->
                        Box {
                            if (filter.isEmpty()) Text("Найти приложение", color = Mute, fontSize = 14.sp)
                            inner()
                        }
                    },
                )
            }
            items(visible, key = { it.packageName }) { app ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Card)
                        .border(1.dp, Line, RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                ) {
                    ToggleRow(app.label, app.packageName, excluded.contains(app.packageName)) {
                        model.toggleExcluded(app.packageName)
                    }
                }
            }
        }
        item {
            SettingsBlock("Экран", "Уведомление и список серверов") {
                ToggleRow(
                    "Скорость в уведомлении",
                    "В шторке видно входящий и исходящий трафик",
                    noticeSpeed,
                ) { model.setNoticeSpeed(it) }
                SettingsDivider()
                Column(Modifier.padding(vertical = 8.dp)) {
                    Text("Отображение пинга", color = Color.White, fontSize = 15.sp)
                    Text("Как показывать задержку у серверов", color = Mute, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("both" to "Точка и мс", "digits" to "Только мс", "dot" to "Только точка").forEach { (key, label) ->
                            val on = pingShow == key
                            Text(
                                label,
                                color = if (on) Color.Black else Paper,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (on) Paper else Color.Transparent)
                                    .border(1.dp, if (on) Paper else Line, RoundedCornerShape(12.dp))
                                    .clickable { model.setPingShow(key) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }
        item {
            SettingsBlock("Приватность", "Скрытность и проверки VPN") {
                ToggleRow(
                    "Ловить проверки VPN",
                    "VK/Яндекс на ifconfig, ipify и похожие — предупреждение",
                    spyWatch,
                ) { model.setSpyWatch(it) }
                SettingsDivider()
                ToggleRow("Закрыть экран", "Подписка не попадает на скриншот", secure) { model.setSecure(it) }
            }
        }
    }
}

@Composable
private fun SettingsBlock(title: String, caption: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        Text(title.uppercase(), color = Mute, fontSize = 11.sp, letterSpacing = 1.6.sp, modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
        Text(caption, color = Mute.copy(alpha = 0.75f), fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Card)
                .border(1.dp, Line, RoundedCornerShape(20.dp))
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun SettingsDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Line.copy(alpha = 0.55f)))
}

@Composable
private fun ActionRow(title: String, subtitle: String, trailing: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = Color.White, fontSize = 15.sp)
            Text(subtitle, color = Mute, fontSize = 12.sp)
        }
        Text(trailing, color = Paper, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun QrDialog(text: String, onShare: () -> Unit, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.clip(RoundedCornerShape(22.dp)).background(Card).border(1.dp, Line, RoundedCornerShape(22.dp)).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Подписка", color = Color.White, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(12.dp))
            val image = remember(text) { qrBitmap(text) }
            if (image != null) {
                Image(image, contentDescription = "QR", modifier = Modifier.size(220.dp).clip(RoundedCornerShape(12.dp)))
            } else {
                Text("Ссылка слишком длинная для QR. Отправьте текстом.", color = Mute, fontSize = 13.sp)
            }
            Spacer(Modifier.height(14.dp))
            LightButton("Отправить", onShare)
            Spacer(Modifier.height(8.dp))
            Text("Закрыть", color = Mute, modifier = Modifier.clickable(onClick = onClose).padding(8.dp))
        }
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = Color.White, fontSize = 15.sp)
            Text(subtitle, color = Mute, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = Paper,
                checkedThumbColor = Ink,
                uncheckedTrackColor = Line,
                uncheckedThumbColor = Color.White,
            ),
        )
    }
}

@Composable
private fun LightButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Paper).clickable(onClick = onClick).padding(vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color.Black, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun PingButton(running: Boolean, onClick: () -> Unit) {
    val spin = rememberInfiniteTransition(label = "ping")
    val angle by spin.animateFloat(
        0f,
        360f,
        infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Restart),
        label = "ping-angle",
    )
    Row(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (running) Paper else Color.Transparent)
            .border(1.dp, if (running) Paper else Line, RoundedCornerShape(14.dp))
            .clickable(enabled = !running, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (running) {
            Canvas(Modifier.padding(end = 8.dp).size(14.dp)) {
                rotate(angle) {
                    drawArc(
                        Color.Black,
                        startAngle = 0f,
                        sweepAngle = 100f,
                        useCenter = false,
                        style = Stroke(width = 2.4f, cap = StrokeCap.Round),
                    )
                }
            }
        }
        Text(if (running) "Пинг…" else "Пинг", color = if (running) Color.Black else Paper, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Ghost(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = Paper,
        fontSize = 13.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, Line, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    )
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(Card).border(1.dp, Line, RoundedCornerShape(16.dp)).padding(14.dp)) {
        Text(label, color = Mute, fontSize = 12.sp)
        Text(value, color = Color.White, fontSize = 18.sp)
    }
}

private fun pingColor(delay: Int?): Color = when {
    delay == null -> Mute
    delay < 0 -> Mute
    delay < 120 -> PingGood
    delay < 250 -> PingMid
    delay < 450 -> PingSlow
    else -> PingBad
}

private fun formatTotal(bytes: Long): String {
    if (bytes <= 0) return "0"
    return Libbox.formatBytes(bytes)
}

private fun qrBitmap(text: String): androidx.compose.ui.graphics.ImageBitmap? {
    if (text.length > 900) return null
    return try {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 640, 640)
        val bitmap = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888)
        for (x in 0 until 640) {
            for (y in 0 until 640) {
                bitmap.setPixel(x, y, if (matrix[x, y]) AndroidColor.WHITE else AndroidColor.parseColor("#161618"))
            }
        }
        bitmap.asImageBitmap()
    } catch (_: Exception) {
        null
    }
}
