package app.vpnhybrid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReliabilityTest {
    @Test
    fun phonesKeepTheButtonOnScreen() {
        phones.forEach { phone ->
            val frame = HomeLayout.frame(phone.widthDp, phone.heightDp)
            val room = phone.widthDp - frame.side * 2
            assertTrue("${phone.name} button ${frame.button} wider than $room", frame.button in 96..240)
            assertTrue("${phone.name} button does not cover the side inset", frame.button <= room)
            assertEquals(phone.widthDp < 380, frame.compactNav)
            assertEquals(phone.heightDp < 700, frame.short)
            assertTrue(DevicePolicy.coveredAbis.contains(phone.abi))
        }
    }

    @Test
    fun android8DoesNotAskForNotificationPermission() {
        val old = phones.first { it.sdk == 26 }
        assertFalse(DevicePolicy.needsNotificationPermission(old.sdk))
        assertFalse(DevicePolicy.foregroundTypeRequired(old.sdk))
        val xiaomi = phones.first { it.name == "Xiaomi 14" }
        assertTrue(DevicePolicy.needsNotificationPermission(xiaomi.sdk))
        assertTrue(DevicePolicy.foregroundTypeRequired(xiaomi.sdk))
    }

    @Test
    fun reviveOnlyWhenTheUserStillWantsTheTunnel() {
        assertTrue(Revive.shouldStart(wanted = false, Revive.Reason.UserStart))
        assertFalse(Revive.shouldStart(wanted = true, Revive.Reason.UserStop))
        assertFalse(Revive.shouldStart(wanted = true, Revive.Reason.Dismiss))
        assertTrue(Revive.shouldStart(wanted = true, Revive.Reason.ProcessDeath))
        assertFalse(Revive.shouldStart(wanted = false, Revive.Reason.ProcessDeath))
        assertTrue(Revive.shouldStart(wanted = true, Revive.Reason.Boot))
        assertFalse(Revive.shouldStart(wanted = false, Revive.Reason.Boot))
    }

    @Test
    fun ltePingRunsOnlyOnTheMobileNetwork() {
        val nodes = listOf(
            node("a", "Sweden"),
            node("b", "Белые списки(LTE)"),
            node("c", "LTE РЕЗЕРВ"),
        )
        val wifi = LinkPolicy.plan(nodes, activeCellular = false)
        assertEquals(listOf("a"), wifi.general.map { it.tag })
        assertTrue(wifi.mobile.isEmpty())
        assertEquals(LinkPolicy.MOBILE_ONLY, wifi.skipped["b"])
        assertEquals(LinkPolicy.MOBILE_ONLY, wifi.skipped["c"])
        assertEquals("мобильная", LinkPolicy.delayText(LinkPolicy.MOBILE_ONLY))
        val cell = LinkPolicy.plan(nodes, activeCellular = true)
        assertEquals(listOf("a"), cell.general.map { it.tag })
        assertEquals(listOf("b", "c"), cell.mobile.map { it.tag })
        assertTrue(cell.skipped.isEmpty())
        assertEquals("нет ответа", LinkPolicy.delayText(-1))
        assertEquals("40 мс", LinkPolicy.delayText(40))
        assertEquals(LinkPolicy.PingShow.Both, LinkPolicy.parsePingShow("both"))
        assertEquals(LinkPolicy.PingShow.Dot, LinkPolicy.parsePingShow("dot"))
        assertTrue(LinkPolicy.showDot(LinkPolicy.PingShow.Both, 40))
        assertEquals("", LinkPolicy.showDigits(LinkPolicy.PingShow.Dot, 40, waiting = false))
        assertEquals("40 мс", LinkPolicy.showDigits(LinkPolicy.PingShow.Digits, 40, waiting = false))
    }

    @Test
    fun reconnectBacksOffAndStopsWhenTheUserDoes() {
        assertEquals(2_000L, Reconnect.delayMs(1))
        assertEquals(4_000L, Reconnect.delayMs(2))
        assertEquals(30_000L, Reconnect.delayMs(6))
        assertNull(Reconnect.delayMs(7))
        assertTrue(Reconnect.allow(wanted = true, userStopped = false, enabled = true))
        assertFalse(Reconnect.allow(wanted = true, userStopped = true, enabled = true))
        assertFalse(Reconnect.allow(wanted = false, userStopped = false, enabled = true))
        assertFalse(Reconnect.allow(wanted = true, userStopped = false, enabled = false))
        assertTrue(Health.shouldRetest("dial tcp: i/o timeout", auto = true, connected = true, now = 30_000, last = 0))
        assertFalse(Health.shouldRetest("dial tcp: i/o timeout", auto = true, connected = true, now = 10_000, last = 0))
        assertFalse(Health.shouldRetest("dial tcp: i/o timeout", auto = false, connected = true, now = 30_000, last = 0))
        assertFalse(Health.shouldRetest("listening", auto = true, connected = true, now = 30_000, last = 0))
        assertFalse(Health.deadLink(true, true, 0, 0, connectedAt = 1_000, lastByteAt = 0, now = 5_000))
        assertTrue(Health.deadLink(true, true, 0, 0, connectedAt = 1_000, lastByteAt = 0, now = 1_000 + Health.DEAD_TRAFFIC_MS))
        assertFalse(Health.deadLink(true, true, Health.MIN_BYTES, 0, connectedAt = 1_000, lastByteAt = 1_000 + Health.DEAD_TRAFFIC_MS, now = 1_000 + Health.DEAD_TRAFFIC_MS))
        assertTrue(Health.deadLink(true, true, Health.MIN_BYTES, 0, connectedAt = 1_000, lastByteAt = 1_000, now = 1_000 + Health.DEAD_TRAFFIC_MS))
        assertFalse(Health.deadLink(false, true, 0, 0, connectedAt = 1_000, lastByteAt = 0, now = 1_000 + Health.DEAD_TRAFFIC_MS))
        assertTrue(Health.skipConnectProbe(speedsFresh = true, lastGood = "", speeds = emptyMap(), delays = emptyMap()))
        assertTrue(Health.skipConnectProbe(speedsFresh = false, lastGood = "se", speeds = emptyMap(), delays = emptyMap()))
        assertFalse(Health.skipConnectProbe(speedsFresh = false, lastGood = "", speeds = emptyMap(), delays = emptyMap()))
    }

    @Test
    fun autoPoolSkipsLteUnlessThatIsAllThereIs() {
        val nodes = listOf(
            node("a", "Sweden"),
            node("d", "Finland"),
            node("b", "Белые списки(LTE)"),
            node("c", "LTE РЕЗЕРВ"),
        )
        assertEquals(listOf("d", "a"), NodePolicy.pool(nodes, "auto").map { it.tag })
        assertEquals(
            listOf("a", "d"),
            NodePolicy.pool(nodes, "auto", speeds = mapOf("a" to 4_000_000, "d" to 900_000)).map { it.tag },
        )
        assertEquals(listOf("b"), NodePolicy.pool(nodes, "b").map { it.tag })
        val onlyLte = nodes.drop(2)
        assertEquals(listOf("c", "b"), NodePolicy.pool(onlyLte, "auto").map { it.tag })
        assertEquals("a", NodePolicy.nextAuto(nodes, failedTag = "d", speeds = mapOf("a" to 3_000_000))?.tag)
        assertNull(NodePolicy.nextAuto(onlyLte, failedTag = "b"))
        assertTrue(SpeedRank.text(4_194_304).endsWith("МБ/с"))
        assertTrue(SpeedRank.rate(2_000_000, 500) > 3_000_000)
        assertEquals(listOf("a", "d"), SpeedRank.candidates(nodes, mapOf("a" to 40, "d" to 80, "b" to 20)).map { it.tag })
        assertEquals(
            "a",
            SpeedRank.order(
                listOf(node("d", "Finland"), node("a", "Sweden")),
                speeds = emptyMap(),
                delays = mapOf("d" to 40, "a" to 80),
                lastGood = "a",
            ).first().tag,
        )
        assertFalse(SpeedRank.speedsFresh(hasSpeeds = false, measuredAt = 1L, now = 2L))
        assertTrue(SpeedRank.speedsFresh(hasSpeeds = true, measuredAt = 1_000L, now = 2_000L))
        assertFalse(SpeedRank.speedsFresh(hasSpeeds = true, measuredAt = 1L, now = 1L + SpeedRank.SPEEDS_TTL_MS + 1))
        val mix = listOf(
            Node("hy-fi", "Finland Hy2", "hysteria2", "a.example", 443, "outbound", """{"type":"hysteria2"}"""),
            Node("vl-se", "Sweden xHTTP", "vless", "b.example", 443, "outbound", """{"type":"vless","transport":{"type":"xhttp"}}"""),
            Node("hy-nl", "Netherlands Hy2", "hysteria2", "c.example", 443, "outbound", """{"type":"hysteria2"}"""),
            Node("vl-fi", "Finland Vless", "vless", "d.example", 443, "outbound", """{"type":"vless","transport":{"type":"xhttp"}}"""),
        )
        val picked = SpeedRank.candidates(mix, mapOf("hy-fi" to 30, "hy-nl" to 35, "vl-fi" to 40, "vl-se" to 90), limit = 4)
        assertTrue(picked.any { it.tag == "vl-se" })
        assertTrue(picked.any { it.protocol == "hysteria2" })
        assertEquals(
            listOf("vl-se", "hy-fi"),
            SpeedRank.order(mix, mapOf("vl-se" to 4_000_000, "hy-fi" to 1_000_000), emptyMap()).take(2).map { it.tag },
        )
    }

    @Test
    fun subscriptionKeepsTheSelectedServerWhenOrderChanges() {
        val existing = Subscription(
            id = "sub",
            title = "Подписка",
            source = "https://example.test/sub",
            nodes = listOf(node("sub-0", "Sweden"), node("sub-1", "Finland")),
        )
        val flipped = listOf(draft("Finland"), draft("Sweden"), draft("Netherlands"))
        val merged = SubscriptionSync.mergeOrKeep(existing, flipped)
        assertEquals(listOf("sub-1", "sub-0", "sub-2"), merged.nodes.map { it.tag })
        assertEquals("Finland", merged.nodes[0].name)
        assertEquals("sub-1", SubscriptionSync.selectedAfter("sub-1", merged.nodes))
        val dropped = SubscriptionSync.mergeOrKeep(existing, listOf(draft("Finland")))
        assertEquals("auto", SubscriptionSync.selectedAfter("sub-0", dropped.nodes))
        assertEquals(existing.nodes, SubscriptionSync.mergeOrKeep(existing, emptyList()).nodes)
    }

    @Test
    fun refreshWaitsSixHoursAndIgnoresPlainText() {
        val now = 1_000_000L
        assertTrue(SubscriptionSync.due(0L, now))
        assertFalse(SubscriptionSync.due(now - 60_000L, now))
        assertTrue(SubscriptionSync.due(now - SubscriptionSync.INTERVAL_MS, now))
        assertEquals("https://example.test/sub", SubscriptionSync.remoteUrl("happ://add/https%3A%2F%2Fexample.test%2Fsub"))
        assertNull(SubscriptionSync.remoteUrl("vless://example"))
    }

    @Test
    fun splitModeKeepsEveryAppInTheTunnelUntilItIsOn() {
        assertEquals(listOf("app.vpnhybrid"), RoutePolicy.excludedPackages(false, setOf("org.telegram.messenger"), "app.vpnhybrid"))
        assertEquals(
            listOf("org.telegram.messenger", "app.vpnhybrid"),
            RoutePolicy.excludedPackages(true, setOf("org.telegram.messenger"), "app.vpnhybrid"),
        )
    }

    @Test
    fun homeShowsProtocolWithoutSecrets() {
        assertEquals(
            "Hysteria2 · UDP · TLS",
            NodeFace.line("hysteria2", """{"type":"hysteria2","tls":{}}"""),
        )
        assertEquals(
            "VLESS · XHTTP · REALITY",
            NodeFace.line("vless", """{"type":"vless","transport":{"type":"xhttp"},"tls":{"reality":{}}}"""),
        )
        assertEquals("1:05", NodeFace.duration(1_000L, 66_000L))
        assertEquals("0 Б/с", NodeFace.rateText(0))
        assertEquals("…", NodeFace.liveRate(0))
        val meta = SubFace.parseUserinfo("upload=1073741824; download=140986540032; total=0; expire=1798675200")
        assertEquals(1_073_741_824L, meta.upload)
        assertEquals(140_986_540_032L, meta.download)
        assertEquals(0L, meta.total)
        assertTrue(SubFace.daysLeft(meta.expire, now = 1_700_000_000_000L).startsWith("Осталось"))
        assertTrue(SubFace.traffic(meta.upload, meta.download, meta.total).contains(" / ∞"))
        assertEquals("TitanDarkness VPN", SubFace.decodeTitle("base64:VGl0YW5EYXJrbmVzcyBWUE4="))
        assertTrue(SubscriptionSync.needsMeta(Subscription("id", "host", "https://example.test", emptyList())))
        assertFalse(SubscriptionSync.needsMeta(Subscription("id", "host", "https://example.test", emptyList(), meta)))
        assertEquals("0:00", NodeFace.liveDuration(0, 1_000L, connecting = true))
        assertTrue(NodeFace.rateText(2_000_000).endsWith("МБ/с"))
        assertEquals("Нажмите, чтобы подключить", HomeGlance.hint("Idle"))
        assertEquals(" ", HomeGlance.hint("Connected"))
        val nodes = listOf(
            Node("a", "Швеция Hysteria2", "hysteria2", "example.com", 443, "hy", """{"type":"hysteria2","tls":{}}"""),
            Node("b", "Финляндия Vless", "vless", "example.com", 443, "vl", """{"type":"vless","transport":{"type":"xhttp"},"tls":{"reality":{}}}"""),
            Node("c", "LTE whitelist", "vless", "example.com", 443, "lte", """{"type":"vless"}"""),
        )
        val preview = HomeGlance.preview(nodes, "auto", "", mapOf("a" to 4_000_000), mapOf("a" to 40, "b" to 360), 2)
        assertEquals(listOf("a", "b"), preview.map { it.tag })
        assertEquals("a", HomeGlance.preview(nodes, "a", "", emptyMap(), emptyMap(), 3).first().tag)
    }

    @Test
    fun spyWatchCatchesIpProbeHosts() {
        assertEquals("api.ipify.org", SpyWatch.probeHost("api.ipify.org", null))
        assertEquals("ipv4-internet.yandex.net", SpyWatch.probeHost("ipv4-internet.yandex.net", "1.2.3.4:443"))
        assertEquals("ifconfig.me", SpyWatch.probeHost(null, "ifconfig.me:443"))
        assertNull(SpyWatch.probeHost("example.com", "8.8.8.8:443"))
        assertEquals("Яндекс", SpyWatch.friendlyApp("com.yandex.browser"))
        assertEquals("VK", SpyWatch.friendlyApp("com.vkontakte.android"))
        assertTrue(SpyWatch.shouldAlert(true, "com.vkontakte.android", "app.vpnhybrid", lastAt = 0, now = 1_000))
        assertFalse(SpyWatch.shouldAlert(true, "com.vkontakte.android", "app.vpnhybrid", lastAt = 1_000, now = 2_000))
        assertFalse(SpyWatch.shouldAlert(false, "com.vkontakte.android", "app.vpnhybrid", lastAt = 0, now = 1_000))
        assertFalse(SpyWatch.shouldAlert(true, "app.vpnhybrid", "app.vpnhybrid", lastAt = 0, now = 1_000))
        assertTrue(SpyWatch.alertText("com.yandex.browser", "api.ipify.org").contains("Яндекс"))
    }

    @Test
    fun autoPinsMeasuredSpeedOverLowPingHysteria() {
        val nodes = listOf(
            Node("fi", "Finland", "hysteria2", "a.example", 443, "outbound", """{"type":"hysteria2"}"""),
            Node("se", "Sweden", "vless", "b.example", 443, "outbound", """{"type":"vless","transport":{"type":"xhttp"}}"""),
        )
        assertEquals(
            "se",
            NodePolicy.pool(nodes, "auto", speeds = mapOf("se" to 4_000_000, "fi" to 900_000), delays = mapOf("fi" to 30, "se" to 90)).first().tag,
        )
        assertEquals("se", NodePolicy.nextAuto(nodes, failedTag = "fi", speeds = mapOf("se" to 4_000_000))?.tag)
    }

    @Test
    fun faultsBecomeOneLine() {
        assertEquals("Сервер не ответил вовремя", FaultText.explain("dial tcp: i/o timeout"))
        assertEquals("Нет сети до сервера", FaultText.explain("no address associated with hostname"))
        assertEquals("Сервер отклонил соединение", FaultText.explain("read: connection reset by peer"))
        assertEquals("Нет разрешения на VPN", FaultText.explain("Нет разрешения на VPN"))
        assertEquals("Не удалось поднять туннель", FaultText.explain("  "))
        assertTrue(FaultText.explain("x".repeat(200)).length <= 140)
    }

    private data class Phone(val name: String, val sdk: Int, val widthDp: Int, val heightDp: Int, val abi: String)

    private val phones = listOf(
        Phone("Android 8 tiny", 26, 240, 480, "armeabi-v7a"),
        Phone("Android 8 small", 26, 320, 569, "x86"),
        Phone("Android 10", 29, 360, 640, "arm64-v8a"),
        Phone("Android 12", 31, 411, 731, "arm64-v8a"),
        Phone("Android 13 tablet", 33, 800, 1280, "x86_64"),
        Phone("Xiaomi 14", 36, 392, 873, "arm64-v8a"),
        Phone("Android 15 wide", 35, 448, 997, "arm64-v8a"),
    )

    private fun node(tag: String, name: String) = Node(tag, name, "vless", "a.example", 443, "outbound", "{}")

    private fun draft(name: String) = NodeDraft(name, "vless", "a.example", 443, "outbound", "{}")
}
