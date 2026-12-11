package app.vpnhybrid

import io.nekohasekai.libbox.Libbox
import org.json.JSONArray
import org.json.JSONObject

data class PreparedConfig(
    val config: String,
    val skipped: List<String>,
    val used: Int,
)

object ConfigBuilder {
    fun build(
        nodes: List<Node>,
        selectedTag: String,
        smoothHandover: Boolean,
        bypassLan: Boolean,
        bootstrapDns: String,
        excludedPackages: List<String> = emptyList(),
        speeds: Map<String, Int> = emptyMap(),
        delays: Map<String, Int> = emptyMap(),
        lastGood: String = "",
        sniffEnabled: Boolean = true,
        remoteDns: Boolean = true,
        tlsRecordFragment: Boolean = false,
        blockQuic: Boolean = true,
    ): String {
        if (nodes.isEmpty()) error("Нет серверов в подписке")
        val chosen = if (selectedTag != "auto") {
            nodes.filter { it.tag == selectedTag }.ifEmpty { nodes }
        } else {
            NodePolicy.pool(nodes, "auto", speeds, delays, lastGood)
        }
        val outbounds = JSONArray()
        val endpoints = JSONArray()
        val proxyTags = mutableListOf<String>()
        val endpointTags = mutableListOf<String>()
        chosen.forEach { node ->
            val body = JSONObject(node.body)
            body.put("tag", node.tag)
            if (node.kind == "endpoint" || body.optString("type") == "wireguard") {
                endpoints.put(body)
                endpointTags += node.tag
            } else {
                dial(body, smoothHandover, tlsRecordFragment)
                if (NodePolicy.isMobileOnly(node.name)) {
                    body.put("network_strategy", "default")
                    body.put("network_type", JSONArray().put("cellular"))
                }
                outbounds.put(body)
                proxyTags += node.tag
            }
        }
        val explicit = selectedTag != "auto" && chosen.any { it.tag == selectedTag }
        val bestTag = proxyTags.firstOrNull().orEmpty()
        if (!explicit && proxyTags.isNotEmpty()) {
            outbounds.put(
                JSONObject()
                    .put("type", "urltest")
                    .put("tag", "auto")
                    .put("outbounds", JSONArray(proxyTags))
                    .put("url", "https://www.gstatic.com/generate_204")
                    .put("interval", "10m")
                    .put("tolerance", 500)
                    .put("idle_timeout", "30m")
                    .put("interrupt_exist_connections", false),
            )
            val members = JSONArray().put("auto")
            proxyTags.forEach { members.put(it) }
            endpointTags.forEach { members.put(it) }
            outbounds.put(
                JSONObject()
                    .put("type", "selector")
                    .put("tag", "proxy")
                    .put("outbounds", members)
                    .put("default", bestTag),
            )
        }
        outbounds.put(JSONObject().put("type", "direct").put("tag", "direct"))
        val finalTag = when {
            explicit -> selectedTag
            proxyTags.isNotEmpty() -> "proxy"
            else -> endpointTags.first()
        }
        val rules = JSONArray()
        if (sniffEnabled) {
            rules.put(JSONObject().put("action", "sniff").put("timeout", "300ms"))
        }
        rules.put(JSONObject().put("port", 53).put("action", "hijack-dns"))
        if (blockQuic) {
            rules.put(JSONObject().put("protocol", "quic").put("action", "reject"))
        }
        if (bypassLan) {
            rules.put(JSONObject().put("ip_is_private", true).put("action", "route").put("outbound", "direct"))
        }
        val tun = JSONObject()
            .put("type", "tun")
            .put("tag", "tun-in")
            .put("address", JSONArray().put("172.19.0.1/30"))
            .put("mtu", 1280)
            .put("auto_route", true)
            .put("strict_route", true)
            .put("stack", "gvisor")
        if (excludedPackages.isNotEmpty()) {
            tun.put("exclude_package", JSONArray(excludedPackages))
        }
        val root = JSONObject()
            .put("log", JSONObject().put("level", "error").put("timestamp", true))
            .put("dns", dns(nodes, bootstrapDns, remoteDns, finalTag))
            .put("inbounds", JSONArray().put(tun))
            .put("outbounds", outbounds)
            .put(
                "route",
                JSONObject()
                    .put("auto_detect_interface", true)
                    .put("default_domain_resolver", "bootstrap")
                    .put("final", finalTag)
                    .put("rules", rules),
            )
        if (endpoints.length() > 0) root.put("endpoints", endpoints)
        return root.toString()
    }

    fun speedProbe(node: Node, bootstrapDns: String, listenPort: Int = 17432): String {
        if (node.kind == "endpoint") error("endpoint has no HTTP proxy")
        val body = JSONObject(node.body)
        if (body.optString("type") == "wireguard") error("wireguard has no HTTP proxy")
        body.put("tag", node.tag)
        dial(body, smoothHandover = true)
        body.put("connect_timeout", "8s")
        val direct = if (isPublicDns(bootstrapDns)) bootstrapDns else "8.8.8.8"
        return JSONObject()
            .put("log", JSONObject().put("level", "error"))
            .put(
                "dns",
                JSONObject()
                    .put("servers", JSONArray().put(JSONObject().put("type", "udp").put("tag", "bootstrap").put("server", direct)))
                    .put("final", "bootstrap")
                    .put("strategy", "ipv4_only"),
            )
            .put(
                "inbounds",
                JSONArray().put(
                    JSONObject()
                        .put("type", "mixed")
                        .put("tag", "speed-in")
                        .put("listen", "127.0.0.1")
                        .put("listen_port", listenPort),
                ),
            )
            .put("outbounds", JSONArray().put(body).put(JSONObject().put("type", "direct").put("tag", "direct")))
            .put(
                "route",
                JSONObject()
                    .put("auto_detect_interface", true)
                    .put("default_domain_resolver", "bootstrap")
                    .put("final", node.tag),
            )
            .toString()
    }

    fun probe(nodes: List<Node>, bootstrapDns: String, bindMobile: Boolean = false): String {
        val outbounds = JSONArray()
        val tags = JSONArray()
        nodes.forEach { node ->
            if (node.kind == "endpoint") return@forEach
            val body = JSONObject(node.body)
            if (body.optString("type") == "wireguard") return@forEach
            body.put("tag", node.tag)
            dial(body, smoothHandover = true)
            if (bindMobile && NodePolicy.isMobileOnly(node.name)) {
                body.put("network_strategy", "default")
                body.put("network_type", JSONArray().put("cellular"))
            }
            body.put("connect_timeout", "5s")
            outbounds.put(body)
            tags.put(node.tag)
        }
        if (tags.length() == 0) error("Нет серверов для проверки")
        outbounds.put(
            JSONObject()
                .put("type", "urltest")
                .put("tag", "probe")
                .put("outbounds", tags)
                .put("url", "https://www.gstatic.com/generate_204")
                .put("interval", "30s")
                .put("tolerance", 1)
                .put("idle_timeout", "30s"),
        )
        outbounds.put(JSONObject().put("type", "direct").put("tag", "direct"))
        val direct = if (isPublicDns(bootstrapDns)) bootstrapDns else "8.8.8.8"
        return JSONObject()
            .put("log", JSONObject().put("level", "error"))
            .put(
                "dns",
                JSONObject()
                    .put("servers", JSONArray().put(JSONObject().put("type", "udp").put("tag", "bootstrap").put("server", direct)))
                    .put("final", "bootstrap")
                    .put("strategy", "ipv4_only"),
            )
            .put(
                "inbounds",
                JSONArray().put(
                    JSONObject()
                        .put("type", "mixed")
                        .put("tag", "probe-in")
                        .put("listen", "127.0.0.1")
                        .put("listen_port", 17431),
                ),
            )
            .put("outbounds", outbounds)
            .put(
                "route",
                JSONObject()
                    .put("auto_detect_interface", true)
                    .put("default_domain_resolver", "bootstrap")
                    .put("final", "probe"),
            )
            .toString()
    }

    private fun dial(body: JSONObject, smoothHandover: Boolean, tlsRecordFragment: Boolean = false) {
        body.optJSONObject("transport")?.let {
            normalizeXhttp(it)
            normalizeWs(it)
            if (it.optString("type") == "ws" && it.optJSONObject("headers")?.optString("Host").isNullOrBlank()) {
                val sni = body.optJSONObject("tls")?.optString("server_name").orEmpty()
                if (sni.isNotBlank() && !isIp(sni)) {
                    val headers = it.optJSONObject("headers") ?: JSONObject().also { created -> it.put("headers", created) }
                    headers.put("Host", sni)
                }
            }
        }
        val type = body.optString("type")
        if (type == "hysteria2" || type == "hysteria" || type == "tuic") {
            body.optJSONObject("tls")?.remove("utls")
        } else if (tlsRecordFragment && body.has("tls")) {
            val tls = body.optJSONObject("tls") ?: JSONObject().also { body.put("tls", it) }
            if (!tls.has("record_fragment")) tls.put("record_fragment", true)
        }
        val server = body.optString("server")
        if (server.isNotBlank() && !isIp(server) && !body.has("domain_resolver")) {
            body.put("domain_resolver", "bootstrap")
        }
        if (!body.has("connect_timeout")) body.put("connect_timeout", "8s")
        if (smoothHandover) {
            body.remove("network_strategy")
            body.remove("network_type")
            body.remove("fallback_network_type")
            body.remove("fallback_delay")
        }
    }

    private fun dns(nodes: List<Node>, bootstrapDns: String, remoteDns: Boolean, detour: String): JSONObject {
        val direct = if (isPublicDns(bootstrapDns)) bootstrapDns else "8.8.8.8"
        val names = JSONArray()
        nodes.map { it.server }.filter { it.isNotBlank() && !isIp(it) }.distinct().forEach { names.put(it) }
        val rules = JSONArray()
        if (names.length() > 0) {
            rules.put(JSONObject().put("domain", names).put("action", "route").put("server", "bootstrap"))
        }
        rules.put(
            JSONObject()
                .put("inbound", "tun-in")
                .put("query_type", JSONArray().put("A").put("AAAA"))
                .put("action", "route")
                .put("server", "fakeip"),
        )
        val servers = JSONArray()
            .put(JSONObject().put("type", "udp").put("tag", "bootstrap").put("server", direct))
            .put(JSONObject().put("type", "fakeip").put("tag", "fakeip").put("inet4_range", "198.18.0.0/15"))
        if (remoteDns && detour.isNotBlank() && detour != "direct") {
            servers.put(
                JSONObject()
                    .put("type", "https")
                    .put("tag", "remote")
                    .put("server", "1.1.1.1")
                    .put("detour", detour),
            )
        }
        return JSONObject()
            .put("servers", servers)
            .put("rules", rules)
            .put("final", if (remoteDns && detour.isNotBlank() && detour != "direct") "remote" else "bootstrap")
            .put("strategy", "ipv4_only")
            .put("independent_cache", true)
    }

    fun prepare(
        nodes: List<Node>,
        selectedTag: String,
        smoothHandover: Boolean,
        bypassLan: Boolean,
        bootstrapDns: String,
        excludedPackages: List<String> = emptyList(),
        speeds: Map<String, Int> = emptyMap(),
        delays: Map<String, Int> = emptyMap(),
        lastGood: String = "",
        sniffEnabled: Boolean = true,
        remoteDns: Boolean = true,
        tlsRecordFragment: Boolean = false,
        blockQuic: Boolean = true,
    ): PreparedConfig {
        val skipped = mutableListOf<String>()
        var handover = smoothHandover
        val pool = NodePolicy.pool(nodes, selectedTag, speeds, delays, lastGood)
        var list = pool
        if (list.isEmpty()) error("Нет сервера, который ядро может поднять")
        var guard = 0
        while (guard++ < 48) {
            val config = build(
                list,
                selectedTag,
                handover,
                bypassLan,
                bootstrapDns,
                excludedPackages,
                speeds,
                delays,
                lastGood,
                sniffEnabled,
                remoteDns,
                tlsRecordFragment,
                blockQuic,
            )
            try {
                Libbox.checkConfig(config)
                return PreparedConfig(config, skipped, list.size)
            } catch (error: Exception) {
                val message = error.message.orEmpty()
                val index = Regex("""outbounds\[(\d+)]""").find(message)?.groupValues?.get(1)?.toIntOrNull()
                if (index != null && index < list.size) {
                    skipped += list[index].name
                    list = list.filterIndexed { item, _ -> item != index }
                    if (list.isEmpty()) error(message.ifBlank { "Ни один сервер не прошёл проверку ядра" })
                    continue
                }
                if (handover) {
                    handover = false
                    continue
                }
                error(message.ifBlank { "Ядро не приняло конфиг" })
            }
        }
        error("Не собрал рабочий конфиг")
    }

    private fun normalizeWs(transport: JSONObject) {
        if (transport.optString("type") != "ws") return
        val path = transport.optString("path")
        val early = Regex("""[?&]ed=(\d+)""").find(path)
        if (early != null) {
            transport.put("max_early_data", early.groupValues[1].toInt())
            if (!transport.has("early_data_header_name")) {
                transport.put("early_data_header_name", "Sec-WebSocket-Protocol")
            }
            val clean = path.replace(Regex("""[?&]ed=\d+"""), "").trimEnd('?', '&')
            transport.put("path", clean.ifBlank { "/" })
        }
        val headers = transport.optJSONObject("headers") ?: return
        if (headers.optString("Host").isBlank()) headers.remove("Host")
        if (headers.length() == 0) transport.remove("headers")
    }

    private fun normalizeXhttp(transport: JSONObject) {
        val kind = transport.optString("type")
        if (kind != "xhttp" && kind != "splithttp") return
        transport.put("type", "xhttp")
        val extra = transport.optJSONObject("extra")
        if (extra != null) {
            copyKnown(extra, transport, xhttpNames)
            val nested = extra.optJSONObject("xmux")
            if (nested != null) transport.put("xmux", flattenXmux(nested))
            transport.remove("extra")
        }
        transport.optJSONObject("xmux")?.let { transport.put("xmux", flattenXmux(it)) }
        if (transport.optString("host").isBlank()) transport.remove("host")
        if (transport.optString("mode").isBlank()) transport.remove("mode")
        val mux = transport.optJSONObject("xmux") ?: return
        val concurrency = mux.opt("max_concurrency")
        val connections = mux.opt("max_connections")
        if (usable(concurrency) && !usable(connections)) mux.remove("max_connections")
        if (usable(connections) && !usable(concurrency)) mux.remove("max_concurrency")
        if (mux.length() == 0) transport.remove("xmux")
    }

    private fun flattenXmux(source: JSONObject): JSONObject {
        val flat = JSONObject()
        copyKnown(source, flat, xmuxNames)
        return flat
    }

    private fun copyKnown(from: JSONObject, to: JSONObject, names: Map<String, String>) {
        val keys = from.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val dest = names[key] ?: if (key in names.values) key else continue
            if (dest == "xmux" || to.has(dest)) continue
            to.put(dest, rangeValue(from.get(key)))
        }
    }

    private fun rangeValue(value: Any): Any {
        if (value is JSONArray && value.length() == 2) return "${value.get(0)}-${value.get(1)}"
        return value
    }

    private fun usable(value: Any?): Boolean {
        if (value == null || value == JSONObject.NULL) return false
        val text = value.toString()
        return text.isNotBlank() && text != "0" && text != "0-0"
    }

    private val xhttpNames = mapOf(
        "xPaddingBytes" to "x_padding_bytes",
        "noGRPCHeader" to "no_grpc_header",
        "sessionPlacement" to "session_placement",
        "sessionKey" to "session_key",
        "seqPlacement" to "seq_placement",
        "seqKey" to "seq_key",
        "sessionIDTable" to "session_table",
        "sessionIDLength" to "session_length",
        "uplinkDataPlacement" to "uplink_data_placement",
        "uplinkDataKey" to "uplink_data_key",
        "uplinkChunkSize" to "uplink_chunk_size",
        "uplinkHTTPMethod" to "uplink_http_method",
        "xPaddingObfsMode" to "x_padding_obfs_mode",
        "xPaddingPlacement" to "x_padding_placement",
        "xPaddingKey" to "x_padding_key",
        "xPaddingHeader" to "x_padding_header",
        "xPaddingMethod" to "x_padding_method",
        "scMaxEachPostBytes" to "sc_max_each_post_bytes",
        "scMinPostsIntervalMs" to "sc_min_posts_interval_ms",
        "scMaxConcurrentPosts" to "sc_max_concurrent_posts",
        "noSSEHeader" to "no_sse_header",
        "scMaxBufferedPosts" to "sc_max_buffered_posts",
        "scStreamUpServerSecs" to "sc_stream_up_server_secs",
    )

    private val xmuxNames = mapOf(
        "maxConcurrency" to "max_concurrency",
        "maxConnections" to "max_connections",
        "cMaxReuseTimes" to "c_max_reuse_times",
        "hMaxRequestTimes" to "h_max_request_times",
        "hMaxReusableSecs" to "h_max_reusable_secs",
        "hKeepAlivePeriod" to "h_keep_alive_period",
    )

    private fun isPublicDns(host: String): Boolean {
        if (!isIp(host) || host.startsWith("10.") || host.startsWith("192.168.") || host.startsWith("127.") || host.startsWith("169.254.") || host == "0.0.0.0") {
            return false
        }
        if (host.startsWith("172.")) {
            val second = host.substringAfter('.').substringBefore('.').toIntOrNull() ?: return false
            if (second in 16..31) return false
        }
        return true
    }

    private fun isIp(host: String): Boolean {
        return host.matches(Regex("^[0-9.]+$")) || host.contains(":")
    }
}
