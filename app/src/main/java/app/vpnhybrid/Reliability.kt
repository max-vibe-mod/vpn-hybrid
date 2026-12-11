package app.vpnhybrid

import java.net.URLDecoder

data class NodeDraft(
    val name: String,
    val protocol: String,
    val server: String,
    val port: Int,
    val kind: String,
    val body: String,
)

data class PhoneFrame(
    val short: Boolean,
    val side: Int,
    val button: Int,
    val compactNav: Boolean,
)

object NodePolicy {
    fun isMobileOnly(name: String): Boolean = name.contains("LTE", ignoreCase = true)

    fun pool(
        nodes: List<Node>,
        selectedTag: String,
        speeds: Map<String, Int> = emptyMap(),
        delays: Map<String, Int> = emptyMap(),
        lastGood: String = "",
    ): List<Node> {
        if (selectedTag != "auto") {
            return nodes.filter { it.tag == selectedTag }.ifEmpty { nodes }
        }
        val open = nodes.filter { !isMobileOnly(it.name) }.ifEmpty { nodes }
        return SpeedRank.order(open, speeds, delays, lastGood)
    }

    fun nextAuto(
        nodes: List<Node>,
        failedTag: String,
        speeds: Map<String, Int> = emptyMap(),
        lastGood: String = "",
    ): Node? {
        val open = nodes.filter { !isMobileOnly(it.name) && it.tag != failedTag && it.tag.isNotBlank() }
        return SpeedRank.order(open, speeds, emptyMap(), lastGood).firstOrNull()
    }
}

object SpeedRank {
    const val SAMPLE_BYTES = 2_000_000
    const val MAX_CANDIDATES = 8
    const val SPEEDS_TTL_MS = 6L * 60 * 60 * 1000

    fun candidates(
        nodes: List<Node>,
        delays: Map<String, Int>,
        speeds: Map<String, Int> = emptyMap(),
        limit: Int = MAX_CANDIDATES,
    ): List<Node> {
        val open = nodes.filter { !NodePolicy.isMobileOnly(it.name) }
        if (open.isEmpty() || limit <= 0) return emptyList()
        val ordered = LinkedHashSet<Node>()
        open.filter { (speeds[it.tag] ?: 0) > 0 }
            .sortedByDescending { speeds[it.tag] ?: 0 }
            .forEach { if (ordered.size < limit) ordered += it }
        open.filter { (delays[it.tag] ?: -1) in 1..60_000 }
            .sortedBy { delays[it.tag] ?: Int.MAX_VALUE }
            .forEach { if (ordered.size < limit) ordered += it }
        fun fill(pred: (Node) -> Boolean) {
            open.filter(pred)
                .sortedBy { delays[it.tag]?.takeIf { delay -> delay in 1..60_000 } ?: Int.MAX_VALUE }
                .forEach { if (ordered.size < limit) ordered += it }
        }
        fill { it.protocol.equals("vless", true) || it.body.contains("\"xhttp\"", ignoreCase = true) }
        fill { it.protocol.equals("hysteria2", true) || it.protocol.equals("hysteria", true) }
        open.forEach { if (ordered.size < limit) ordered += it }
        return ordered.toList().take(limit)
    }

    fun order(
        nodes: List<Node>,
        speeds: Map<String, Int>,
        delays: Map<String, Int>,
        lastGood: String = "",
    ): List<Node> {
        return nodes.sortedWith(
            compareByDescending<Node> { speeds[it.tag]?.takeIf { rate -> rate > 0 } ?: Int.MIN_VALUE }
                .thenByDescending { if (lastGood.isNotBlank() && it.tag == lastGood) 1 else 0 }
                .thenBy { delays[it.tag]?.takeIf { delay -> delay in 1..60_000 } ?: Int.MAX_VALUE }
                .thenBy { it.name },
        )
    }

    fun text(bytesPerSec: Int): String = when {
        bytesPerSec <= 0 -> ""
        bytesPerSec < 1024 -> "$bytesPerSec Б/с"
        bytesPerSec < 1024 * 1024 -> "${bytesPerSec / 1024} КБ/с"
        else -> {
            val mb = bytesPerSec / (1024.0 * 1024.0)
            val whole = mb.toInt()
            val tenth = ((mb - whole) * 10).toInt().coerceIn(0, 9)
            "$whole.$tenth МБ/с"
        }
    }

    fun rate(bytes: Long, elapsedMs: Long): Int {
        if (bytes <= 0L || elapsedMs <= 0L) return -1
        val perSec = bytes * 1000L / elapsedMs
        return perSec.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    fun speedsFresh(hasSpeeds: Boolean, measuredAt: Long, now: Long = System.currentTimeMillis()): Boolean {
        if (!hasSpeeds || measuredAt <= 0L) return false
        return now - measuredAt in 1..SPEEDS_TTL_MS
    }
}

object LinkPolicy {
    const val MOBILE_ONLY = -2

    enum class PingShow { Digits, Dot, Both }

    data class Plan(val general: List<Node>, val mobile: List<Node>, val skipped: Map<String, Int>)

    fun plan(nodes: List<Node>, activeCellular: Boolean): Plan {
        val mobile = nodes.filter { NodePolicy.isMobileOnly(it.name) }
        val general = nodes.filter { !NodePolicy.isMobileOnly(it.name) }
        return if (activeCellular) {
            Plan(general, mobile, emptyMap())
        } else {
            Plan(general, emptyList(), mobile.associate { it.tag to MOBILE_ONLY })
        }
    }

    fun delayText(delay: Int): String = when {
        delay == MOBILE_ONLY -> "мобильная"
        delay < 0 -> "нет ответа"
        else -> "$delay мс"
    }

    fun parsePingShow(raw: String?): PingShow = when (raw?.lowercase()) {
        "dot", "dots", "точка", "точки" -> PingShow.Dot
        "digits", "digit", "цифры", "мс" -> PingShow.Digits
        else -> PingShow.Both
    }

    fun showDot(mode: PingShow, delay: Int?): Boolean {
        if (delay == null || delay < 0) return false
        return mode == PingShow.Dot || mode == PingShow.Both
    }

    fun showDigits(mode: PingShow, delay: Int?, waiting: Boolean): String {
        if (delay == null) return if (waiting) "…" else ""
        if (mode == PingShow.Dot && delay >= 0) return ""
        return delayText(delay)
    }
}

object Reconnect {
    const val MAX_ATTEMPTS = 6

    fun delayMs(attempt: Int): Long? {
        if (attempt !in 1..MAX_ATTEMPTS) return null
        val shift = (attempt - 1).coerceAtMost(4)
        return (2_000L shl shift).coerceAtMost(30_000L)
    }

    fun allow(wanted: Boolean, userStopped: Boolean, enabled: Boolean): Boolean {
        return wanted && !userStopped && enabled
    }
}

object Health {
    const val DEAD_TRAFFIC_MS = 12_000L
    const val MIN_BYTES = 8_192L

    fun shouldRetest(line: String, auto: Boolean, connected: Boolean, now: Long, last: Long): Boolean {
        if (!auto || !connected || now - last < 20_000L) return false
        val lower = line.lowercase()
        return lower.contains("timeout") ||
            lower.contains("unreachable") ||
            lower.contains("connection refused") ||
            lower.contains("reset by peer")
    }

    fun deadLink(
        auto: Boolean,
        connected: Boolean,
        downTotal: Long,
        upTotal: Long,
        connectedAt: Long,
        lastByteAt: Long,
        now: Long,
    ): Boolean {
        if (!auto || !connected || connectedAt <= 0L) return false
        val progressed = downTotal >= MIN_BYTES || upTotal >= MIN_BYTES
        if (!progressed) return now - connectedAt >= DEAD_TRAFFIC_MS
        if (lastByteAt <= 0L) return false
        return now - lastByteAt >= DEAD_TRAFFIC_MS
    }

    fun skipConnectProbe(speedsFresh: Boolean, lastGood: String, speeds: Map<String, Int>, delays: Map<String, Int>): Boolean {
        if (speedsFresh) return true
        if (lastGood.isNotBlank()) return true
        if (speeds.any { it.value > 0 }) return true
        if (delays.any { it.value in 1..60_000 }) return true
        return false
    }
}

object FaultText {
    fun explain(raw: String): String {
        val text = raw.trim()
        val lower = text.lowercase()
        return when {
            text.isBlank() -> "Не удалось поднять туннель"
            lower.contains("timeout") || lower.contains("timed out") || lower.contains("deadline") || lower.contains("i/o timeout") ->
                "Сервер не ответил вовремя"
            lower.contains("network is unreachable") || lower.contains("enetunreach") ||
                lower.contains("unable to resolve") || lower.contains("no address associated") || lower.contains("no network") ->
                "Нет сети до сервера"
            lower.contains("connection refused") || lower.contains("connection reset") || lower.contains("reset by peer") || lower.contains("broken pipe") ->
                "Сервер отклонил соединение"
            lower.contains("certificate") || lower.contains("handshake") || lower.contains("tls:") ->
                "Сервер не принял защищённое соединение"
            text.contains("Нет разрешения") -> "Нет разрешения на VPN"
            text.contains("Система не открыла") -> "Система не открыла туннель"
            text.contains("Система забрала") -> "Система забрала VPN"
            text.length > 140 -> text.take(137) + "…"
            else -> text
        }
    }
}

object Revive {
    enum class Reason { UserStart, UserStop, ProcessDeath, Boot, Dismiss }

    fun shouldStart(wanted: Boolean, reason: Reason): Boolean = when (reason) {
        Reason.UserStart -> true
        Reason.UserStop, Reason.Dismiss -> false
        Reason.ProcessDeath, Reason.Boot -> wanted
    }
}

object SubscriptionSync {
    const val INTERVAL_MS = 6 * 60 * 60 * 1000L

    fun remoteUrl(source: String): String? {
        var text = source.trim()
        val markers = listOf("happ://add/", "hiddify://import/", "v2rayng://install-sub?url=")
        for (marker in markers) {
            if (text.startsWith(marker, ignoreCase = true)) {
                text = URLDecoder.decode(text.substring(marker.length), "UTF-8")
                break
            }
        }
        return text.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    fun due(lastAt: Long, now: Long, interval: Long = INTERVAL_MS): Boolean {
        return lastAt <= 0L || now - lastAt >= interval
    }

    fun mergeOrKeep(existing: Subscription, drafts: List<NodeDraft>, meta: SubMeta = SubMeta()): Subscription {
        if (drafts.isEmpty()) return existing.copy(meta = SubFace.merge(existing.meta, meta))
        val used = mutableSetOf<String>()
        val nodes = drafts.mapIndexed { index, draft ->
            val match = existing.nodes.firstOrNull { old ->
                old.tag !in used && same(old, draft)
            }
            val tag = match?.tag ?: freshTag(existing.id, existing.nodes.map { it.tag }.toSet() + used, index)
            used += tag
            Node(
                tag = tag,
                name = draft.name.ifBlank { draft.protocol },
                protocol = draft.protocol,
                server = draft.server,
                port = draft.port,
                kind = draft.kind.ifBlank { "outbound" },
                body = draft.body,
            )
        }
        val mergedMeta = SubFace.merge(existing.meta, meta)
        val title = when {
            mergedMeta.title.isNotBlank() -> mergedMeta.title
            else -> existing.title
        }
        return existing.copy(nodes = nodes, meta = mergedMeta, title = title)
    }

    fun needsMeta(sub: Subscription): Boolean {
        return !sub.meta.hasQuota && sub.meta.title.isBlank()
    }

    fun selectedAfter(selected: String, nodes: List<Node>): String {
        if (selected == "auto" || nodes.any { it.tag == selected }) return selected
        return "auto"
    }

    private fun same(node: Node, draft: NodeDraft): Boolean {
        return node.protocol == draft.protocol &&
            node.server == draft.server &&
            node.port == draft.port &&
            node.name == draft.name.ifBlank { draft.protocol }
    }

    private fun freshTag(id: String, used: Set<String>, index: Int): String {
        var n = index
        var tag = "$id-$n"
        while (tag in used) {
            n += 1
            tag = "$id-$n"
        }
        return tag
    }
}

object HomeLayout {
    fun frame(widthDp: Int, heightDp: Int): PhoneFrame {
        val short = heightDp < 700
        val side = if (widthDp < 360) 14 else 22
        val fraction = if (short) 0.30f else 0.36f
        val available = widthDp - side * 2
        val wanted = minOf(available.toFloat(), heightDp * fraction)
        val sized = wanted.coerceIn(128f, 240f)
        val button = if (available in 1 until sized.toInt()) available else sized.toInt()
        return PhoneFrame(short, side, button, widthDp < 380)
    }
}

object RoutePolicy {
    fun excludedPackages(splitApps: Boolean, chosen: Set<String>, ownPackage: String): List<String> {
        val extra = if (splitApps) chosen else emptySet()
        return (extra + ownPackage).filter { it.isNotBlank() }.distinct()
    }
}

object DevicePolicy {
    fun needsNotificationPermission(sdk: Int): Boolean = sdk >= 33

    fun foregroundTypeRequired(sdk: Int): Boolean = sdk >= 34

    val coveredAbis = setOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
}

object NodeFace {
    fun line(protocol: String, body: String): String {
        val parts = mutableListOf<String>()
        val proto = protocol.trim().ifBlank { "proxy" }
        parts += label(proto)
        val raw = body
        val transport = Regex(""""transport"\s*:\s*\{[^{}]*"type"\s*:\s*"([^"]+)"""").find(raw)?.groupValues?.get(1)
            ?: Regex(""""network"\s*:\s*"([^"]+)"""").find(raw)?.groupValues?.get(1)
        if (!transport.isNullOrBlank()) parts += label(transport)
        when {
            raw.contains("\"reality\"") -> parts += "REALITY"
            raw.contains("\"tls\"") -> parts += "TLS"
            proto.equals("hysteria2", true) || proto.equals("hysteria", true) || proto.equals("tuic", true) -> parts += "TLS"
        }
        if (proto.equals("hysteria2", true) || proto.equals("hysteria", true) || proto.equals("tuic", true)) {
            if (parts.none { it.equals("udp", true) || it.equals("tcp", true) }) parts.add(1, "UDP")
        }
        return parts.distinct().joinToString(" · ")
    }

    fun duration(connectedAt: Long, now: Long): String {
        if (connectedAt <= 0L || now < connectedAt) return ""
        val sec = ((now - connectedAt) / 1000L).toInt().coerceAtLeast(0)
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return when {
            h > 0 -> "%d:%02d:%02d".format(h, m, s)
            else -> "%d:%02d".format(m, s)
        }
    }

    fun rateText(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 Б/с"
        return when {
            bytesPerSec < 1024 -> "$bytesPerSec Б/с"
            bytesPerSec < 1024 * 1024 -> "${bytesPerSec / 1024} КБ/с"
            else -> {
                val mb = bytesPerSec / (1024.0 * 1024.0)
                val whole = mb.toInt()
                val tenth = ((mb - whole) * 10).toInt().coerceIn(0, 9)
                "$whole.$tenth МБ/с"
            }
        }
    }

    fun liveRate(bytesPerSec: Long): String = if (bytesPerSec <= 0L) "…" else rateText(bytesPerSec)

    fun liveDuration(connectedAt: Long, now: Long, connecting: Boolean): String {
        if (connecting || connectedAt <= 0L) return "0:00"
        return duration(connectedAt, now).ifBlank { "0:00" }
    }

    private fun label(raw: String): String = when (raw.lowercase()) {
        "vless" -> "VLESS"
        "vmess" -> "VMess"
        "hysteria2" -> "Hysteria2"
        "hysteria" -> "Hysteria"
        "tuic" -> "TUIC"
        "trojan" -> "Trojan"
        "shadowsocks" -> "Shadowsocks"
        "xhttp" -> "XHTTP"
        "ws", "websocket" -> "WS"
        "grpc" -> "gRPC"
        "httpupgrade" -> "HTTPUpgrade"
        "tcp" -> "TCP"
        "udp" -> "UDP"
        else -> raw.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }
}

object HomeGlance {
    const val PREVIEW = 5

    fun hint(phase: String): String = when (phase) {
        "Idle" -> "Нажмите, чтобы подключить"
        "Connecting" -> "Собираю маршрут"
        "Connected" -> " "
        "Error" -> "Можно выбрать другой сервер"
        else -> " "
    }

    fun preview(
        nodes: List<Node>,
        selected: String,
        active: String,
        speeds: Map<String, Int>,
        delays: Map<String, Int>,
        limit: Int = PREVIEW,
        lastGood: String = "",
    ): List<Node> {
        if (nodes.isEmpty() || limit <= 0) return emptyList()
        val pool = NodePolicy.pool(nodes, "auto", speeds, delays, lastGood)
        val pinned = when {
            selected != "auto" -> nodes.find { it.tag == selected }
            active.isNotBlank() && active != "auto" -> nodes.find { it.tag == active }
            else -> null
        }
        val ordered = LinkedHashSet<Node>()
        if (pinned != null) ordered += pinned
        for (node in pool) {
            if (ordered.size >= limit) break
            ordered += node
        }
        if (ordered.size < limit) {
            for (node in nodes) {
                if (ordered.size >= limit) break
                if (!NodePolicy.isMobileOnly(node.name)) ordered += node
            }
        }
        return ordered.toList()
    }

    fun delayLabel(delay: Int?, mode: LinkPolicy.PingShow, waiting: Boolean): String {
        return LinkPolicy.showDigits(mode, delay, waiting)
    }
}
