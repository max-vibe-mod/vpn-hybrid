package app.vpnhybrid

import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.yaml.snakeyaml.Yaml
import java.net.URLDecoder

data class Draft(
    val name: String,
    val protocol: String,
    val server: String,
    val port: Int,
    val kind: String,
    val body: JSONObject,
)

object Importer {
    private val skipTypes = setOf("direct", "block", "dns", "selector", "urltest", "tun")

    fun parse(text: String): List<Draft> {
        val raw = unwrap(text.trim())
        if (raw.isEmpty()) return emptyList()
        parseJson(raw)?.let { if (it.isNotEmpty()) return it }
        parseClash(raw)?.let { if (it.isNotEmpty()) return it }
        val lines = splitLinks(raw)
        if (lines.isNotEmpty()) return lines.mapNotNull { parseLink(it) }
        val decoded = decodeFlexible(raw)
        if (decoded != null && decoded != raw) return parse(decoded)
        return emptyList()
    }

    private fun unwrap(text: String): String {
        val trimmed = text.trim().trim('"')
        val markers = listOf(
            "happ://add/",
            "happ://install-config?url=",
            "hiddify://import/",
            "hiddify://install/",
            "v2rayng://install-sub?url=",
            "clash://install-config?url=",
            "sing-box://import-remote-profile?url=",
        )
        for (marker in markers) {
            if (trimmed.startsWith(marker, ignoreCase = true)) {
                return URLDecoder.decode(trimmed.substring(marker.length), "UTF-8")
            }
        }
        return trimmed
    }

    private fun parseJson(text: String): List<Draft>? {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return null
        return try {
            if (trimmed.startsWith("[")) {
                val array = JSONArray(trimmed)
                buildList {
                    for (i in 0 until array.length()) {
                        val item = array.opt(i)
                        when (item) {
                            is String -> addAll(parse(item))
                            is JSONObject -> addAll(fromConfigObject(item))
                        }
                    }
                }
            } else {
                fromConfigObject(JSONObject(trimmed))
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun fromConfigObject(json: JSONObject): List<Draft> {
        if (json.has("proxies")) return emptyList()
        val found = mutableListOf<Draft>()
        json.optJSONArray("outbounds")?.let { found += readSide(it, "outbound") }
        json.optJSONArray("endpoints")?.let { found += readSide(it, "endpoint") }
        if (found.isEmpty() && json.has("type") && json.has("server")) {
            val type = json.optString("type")
            if (type !in skipTypes) found += draftFrom(json, if (type == "wireguard") "endpoint" else "outbound")
        }
        return found
    }

    private fun readSide(array: JSONArray, kind: String): List<Draft> {
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val type = item.optString("type")
                if (type.isBlank() || type in skipTypes) continue
                add(draftFrom(item, if (type == "wireguard" || type == "openvpn") "endpoint" else kind))
            }
        }
    }

    private fun draftFrom(item: JSONObject, kind: String): Draft {
        val type = item.optString("type")
        val server = item.optString("server").ifBlank {
            item.optJSONArray("peers")?.optJSONObject(0)?.optString("address").orEmpty()
        }
        val port = item.optInt("server_port").takeIf { it > 0 }
            ?: item.optJSONArray("peers")?.optJSONObject(0)?.optInt("port")
            ?: 0
        val name = item.optString("tag").ifBlank { "$type $server" }
        return Draft(name, type, server, port, kind, JSONObject(item.toString()))
    }

    private fun parseClash(text: String): List<Draft>? {
        if (!text.contains("proxies:")) return null
        return try {
            val root = Yaml().load<Map<String, Any?>>(text) ?: return null
            val proxies = root["proxies"] as? List<*> ?: return null
            proxies.mapNotNull { item ->
                val map = item as? Map<*, *> ?: return@mapNotNull null
                clashProxy(map)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun clashProxy(map: Map<*, *>): Draft? {
        val type = map["type"]?.toString()?.lowercase().orEmpty()
        val name = map["name"]?.toString().orEmpty().ifBlank { type }
        val server = map["server"]?.toString().orEmpty()
        val port = (map["port"] as? Number)?.toInt() ?: map["port"]?.toString()?.toIntOrNull() ?: 0
        if (server.isBlank() || port <= 0) return null
        val body = when (type) {
            "vless", "vmess", "trojan" -> clashStream(type, map, server, port)
            "ss", "shadowsocks" -> clashSs(map, server, port)
            "hysteria2", "hy2" -> clashHy2(map, server, port)
            "tuic" -> clashTuic(map, server, port)
            "anytls" -> clashAnyTls(map, server, port)
            "wireguard" -> clashWg(map, server, port)
            "socks", "socks5" -> JSONObject().put("type", "socks").put("server", server).put("server_port", port).put("version", "5")
            else -> return null
        }
        val kind = if (type == "wireguard") "endpoint" else "outbound"
        return Draft(name, body.optString("type"), server, port, kind, body)
    }

    private fun clashStream(type: String, map: Map<*, *>, server: String, port: Int): JSONObject {
        val body = JSONObject().put("type", type).put("server", server).put("server_port", port)
        when (type) {
            "vless" -> {
                body.put("uuid", map["uuid"]?.toString().orEmpty())
                map["flow"]?.toString()?.takeIf { it.isNotBlank() }?.let { body.put("flow", it) }
                map["packet-encoding"]?.toString()?.takeIf { it.isNotBlank() }?.let { body.put("packet_encoding", it) }
            }
            "vmess" -> {
                body.put("uuid", map["uuid"]?.toString().orEmpty())
                body.put("security", map["cipher"]?.toString()?.ifBlank { "auto" } ?: "auto")
                body.put("alter_id", (map["alterId"] as? Number)?.toInt() ?: 0)
            }
            "trojan" -> body.put("password", map["password"]?.toString().orEmpty())
        }
        val tlsOn = map["tls"] == true || map["tls"]?.toString() == "true" || map.containsKey("reality-opts")
        if (tlsOn) body.put("tls", clashTls(map, server))
        clashTransport(map)?.let { body.put("transport", it) }
        return body
    }

    private fun clashTls(map: Map<*, *>, server: String): JSONObject {
        val tls = JSONObject().put("enabled", true)
        val sni = map["sni"]?.toString()?.ifBlank { null }
            ?: map["servername"]?.toString()?.ifBlank { null }
            ?: server
        tls.put("server_name", sni)
        if (map["skip-cert-verify"] == true) tls.put("insecure", true)
        map["client-fingerprint"]?.toString()?.takeIf { it.isNotBlank() }?.let { fp ->
            tls.put("utls", JSONObject().put("enabled", true).put("fingerprint", fp))
        }
        (map["alpn"] as? List<*>)?.let { list ->
            tls.put("alpn", JSONArray(list.map { it.toString() }))
        }
        val reality = map["reality-opts"] as? Map<*, *>
        if (reality != null) {
            tls.put(
                "reality",
                JSONObject()
                    .put("enabled", true)
                    .put("public_key", reality["public-key"]?.toString().orEmpty())
                    .put("short_id", reality["short-id"]?.toString().orEmpty()),
            )
        }
        return tls
    }

    private fun clashTransport(map: Map<*, *>): JSONObject? {
        val network = map["network"]?.toString()?.lowercase().orEmpty()
        if (network.isBlank() || network == "tcp") return null
        return when (network) {
            "ws" -> {
                val opts = map["ws-opts"] as? Map<*, *>
                JSONObject()
                    .put("type", "ws")
                    .put("path", opts?.get("path")?.toString() ?: map["ws-path"]?.toString() ?: "/")
                    .put("headers", JSONObject().put("Host", opts?.get("headers").let { headers ->
                        (headers as? Map<*, *>)?.get("Host")?.toString() ?: map["host"]?.toString().orEmpty()
                    }))
            }
            "grpc" -> {
                val opts = map["grpc-opts"] as? Map<*, *>
                JSONObject().put("type", "grpc").put("service_name", opts?.get("grpc-service-name")?.toString() ?: map["grpc-service-name"]?.toString().orEmpty())
            }
            "httpupgrade" -> {
                val opts = map["http-upgrade-opts"] as? Map<*, *> ?: map["httpupgrade-opts"] as? Map<*, *>
                JSONObject().put("type", "httpupgrade").put("path", opts?.get("path")?.toString() ?: "/").put("host", opts?.get("host")?.toString().orEmpty())
            }
            "xhttp", "splithttp" -> {
                val opts = map["xhttp-opts"] as? Map<*, *> ?: map["splithttp-opts"] as? Map<*, *>
                JSONObject()
                    .put("type", "xhttp")
                    .put("path", opts?.get("path")?.toString() ?: "/")
                    .put("host", opts?.get("host")?.toString().orEmpty())
                    .put("mode", opts?.get("mode")?.toString()?.ifBlank { "auto" } ?: "auto")
            }
            "h2", "http" -> {
                val opts = map["h2-opts"] as? Map<*, *>
                JSONObject().put("type", "http").put("path", opts?.get("path")?.toString() ?: "/").put("host", JSONArray().put(map["host"]?.toString() ?: serverHost(opts)))
            }
            else -> null
        }
    }

    private fun serverHost(opts: Map<*, *>?): String = opts?.get("host")?.toString().orEmpty()

    private fun clashSs(map: Map<*, *>, server: String, port: Int): JSONObject {
        return JSONObject()
            .put("type", "shadowsocks")
            .put("server", server)
            .put("server_port", port)
            .put("method", map["cipher"]?.toString() ?: "aes-128-gcm")
            .put("password", map["password"]?.toString().orEmpty())
    }

    private fun clashHy2(map: Map<*, *>, server: String, port: Int): JSONObject {
        val body = JSONObject()
            .put("type", "hysteria2")
            .put("server", server)
            .put("server_port", port)
            .put("password", map["password"]?.toString().orEmpty())
        body.put("tls", clashTls(map, server).put("enabled", true))
        val obfs = map["obfs"]?.toString()
        if (!obfs.isNullOrBlank()) {
            body.put("obfs", JSONObject().put("type", obfs).put("password", map["obfs-password"]?.toString().orEmpty()))
        }
        return body
    }

    private fun clashTuic(map: Map<*, *>, server: String, port: Int): JSONObject {
        return JSONObject()
            .put("type", "tuic")
            .put("server", server)
            .put("server_port", port)
            .put("uuid", map["uuid"]?.toString().orEmpty())
            .put("password", map["password"]?.toString().orEmpty())
            .put("congestion_control", map["congestion-controller"]?.toString() ?: "bbr")
            .put("tls", clashTls(map, server))
    }

    private fun clashAnyTls(map: Map<*, *>, server: String, port: Int): JSONObject {
        return JSONObject()
            .put("type", "anytls")
            .put("server", server)
            .put("server_port", port)
            .put("password", map["password"]?.toString().orEmpty())
            .put("tls", clashTls(map, server))
    }

    private fun clashWg(map: Map<*, *>, server: String, port: Int): JSONObject {
        val addresses = JSONArray()
        when (val local = map["ip"] ?: map["local-address"] ?: map["address"]) {
            is List<*> -> local.forEach { addresses.put(it.toString()) }
            is String -> addresses.put(local)
        }
        if (addresses.length() == 0) addresses.put("10.0.0.2/32")
        val peer = JSONObject()
            .put("address", server)
            .put("port", port)
            .put("public_key", map["public-key"]?.toString() ?: map["peer-public-key"]?.toString().orEmpty())
            .put("allowed_ips", JSONArray().put("0.0.0.0/0").put("::/0"))
        map["pre-shared-key"]?.toString()?.takeIf { it.isNotBlank() }?.let { peer.put("pre_shared_key", it) }
        map["reserved"]?.let { reserved ->
            if (reserved is List<*>) peer.put("reserved", JSONArray(reserved.map { (it as Number).toInt() }))
        }
        return JSONObject()
            .put("type", "wireguard")
            .put("private_key", map["private-key"]?.toString().orEmpty())
            .put("address", addresses)
            .put("mtu", (map["mtu"] as? Number)?.toInt() ?: 1280)
            .put("peers", JSONArray().put(peer))
    }

    private fun splitLinks(text: String): List<String> {
        return text.lineSequence()
            .map { it.trim() }
            .filter { it.contains("://") }
            .filter { !it.startsWith("http://") && !it.startsWith("https://") || it.startsWith("http-proxy://") }
            .toList()
    }

    private fun parseLink(link: String): Draft? {
        val lower = link.substringBefore("://").lowercase()
        return try {
            when (lower) {
                "vless" -> parseVless(link)
                "vmess" -> parseVmess(link)
                "trojan" -> parseTrojan(link)
                "ss" -> parseSs(link)
                "hysteria2", "hy2" -> parseHy2(link)
                "tuic" -> parseTuic(link)
                "anytls" -> parseAnyTls(link)
                "socks", "socks5" -> parseSocks(link)
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseVless(link: String): Draft {
        val uri = Uri.parse(link)
        val server = uri.host.orEmpty()
        val port = uri.port.takeIf { it > 0 } ?: 443
        val body = JSONObject()
            .put("type", "vless")
            .put("server", server)
            .put("server_port", port)
            .put("uuid", uri.userInfo.orEmpty())
        query(uri, "flow").takeIf { it.isNotBlank() }?.let { body.put("flow", it) }
        query(uri, "packetEncoding").takeIf { it.isNotBlank() }?.let { body.put("packet_encoding", it) }
        val security = query(uri, "security")
        if (security == "tls" || security == "reality") body.put("tls", uriTls(uri, server, security == "reality"))
        uriTransport(uri)?.let { body.put("transport", it) }
        return Draft(nameOf(uri, server), "vless", server, port, "outbound", body)
    }

    private fun parseVmess(link: String): Draft {
        val json = JSONObject(decodeFlexible(link.removePrefix("vmess://")) ?: error("vmess"))
        val server = json.optString("add")
        val port = json.optString("port").toIntOrNull() ?: 443
        val body = JSONObject()
            .put("type", "vmess")
            .put("server", server)
            .put("server_port", port)
            .put("uuid", json.optString("id"))
            .put("security", json.optString("scy").ifBlank { "auto" })
            .put("alter_id", json.optString("aid").toIntOrNull() ?: 0)
        val tlsOn = json.optString("tls") == "tls"
        if (tlsOn) {
            val tls = JSONObject().put("enabled", true).put("server_name", json.optString("sni").ifBlank { json.optString("host").ifBlank { server } })
            json.optString("fp").takeIf { it.isNotBlank() }?.let { tls.put("utls", JSONObject().put("enabled", true).put("fingerprint", it)) }
            body.put("tls", tls)
        }
        vmessTransport(json)?.let { body.put("transport", it) }
        return Draft(json.optString("ps").ifBlank { server }, "vmess", server, port, "outbound", body)
    }

    private fun parseTrojan(link: String): Draft {
        val uri = Uri.parse(link)
        val server = uri.host.orEmpty()
        val port = uri.port.takeIf { it > 0 } ?: 443
        val body = JSONObject()
            .put("type", "trojan")
            .put("server", server)
            .put("server_port", port)
            .put("password", decode(uri.userInfo.orEmpty()))
        val security = query(uri, "security").ifBlank { "tls" }
        if (security != "none") body.put("tls", uriTls(uri, server, security == "reality"))
        uriTransport(uri)?.let { body.put("transport", it) }
        return Draft(nameOf(uri, server), "trojan", server, port, "outbound", body)
    }

    private fun parseSs(link: String): Draft {
        val noScheme = link.removePrefix("ss://")
        val name = decode(noScheme.substringAfter("#", ""))
        val bodyText = noScheme.substringBefore("#")
        val method: String
        val password: String
        val server: String
        val port: Int
        if (bodyText.contains("@")) {
            val user = bodyText.substringBefore("@")
            val hostPort = bodyText.substringAfter("@")
            val decodedUser = decodeFlexible(user) ?: user
            method = decodedUser.substringBefore(":")
            password = decodedUser.substringAfter(":")
            server = hostPort.substringBeforeLast(":").removePrefix("[").removeSuffix("]")
            port = hostPort.substringAfterLast(":").substringBefore("/").substringBefore("?").toInt()
        } else {
            val decoded = decodeFlexible(bodyText.substringBefore("?")) ?: error("ss")
            method = decoded.substringBefore(":")
            val rest = decoded.substringAfter(":")
            password = rest.substringBeforeLast("@")
            val hostPort = rest.substringAfterLast("@")
            server = hostPort.substringBeforeLast(":")
            port = hostPort.substringAfterLast(":").toInt()
        }
        val body = JSONObject()
            .put("type", "shadowsocks")
            .put("server", server)
            .put("server_port", port)
            .put("method", method)
            .put("password", password)
        return Draft(name.ifBlank { server }, "shadowsocks", server, port, "outbound", body)
    }

    private fun parseHy2(link: String): Draft {
        val uri = Uri.parse(link)
        val server = uri.host.orEmpty()
        val port = uri.port.takeIf { it > 0 } ?: 443
        val body = JSONObject()
            .put("type", "hysteria2")
            .put("server", server)
            .put("server_port", port)
            .put("password", decode(uri.userInfo.orEmpty()))
        val tls = uriTls(uri, server, false)
        if (query(uri, "insecure") == "1" || query(uri, "allowInsecure") == "1") tls.put("insecure", true)
        body.put("tls", tls)
        val obfs = query(uri, "obfs")
        if (obfs.isNotBlank()) {
            body.put("obfs", JSONObject().put("type", obfs).put("password", query(uri, "obfs-password")))
        }
        return Draft(nameOf(uri, server), "hysteria2", server, port, "outbound", body)
    }

    private fun parseTuic(link: String): Draft {
        val uri = Uri.parse(link)
        val server = uri.host.orEmpty()
        val port = uri.port.takeIf { it > 0 } ?: 443
        val user = decode(uri.userInfo.orEmpty())
        val body = JSONObject()
            .put("type", "tuic")
            .put("server", server)
            .put("server_port", port)
            .put("uuid", user.substringBefore(":"))
            .put("password", user.substringAfter(":", ""))
            .put("congestion_control", query(uri, "congestion_control").ifBlank { "bbr" })
            .put("tls", uriTls(uri, server, false))
        return Draft(nameOf(uri, server), "tuic", server, port, "outbound", body)
    }

    private fun parseAnyTls(link: String): Draft {
        val uri = Uri.parse(link)
        val server = uri.host.orEmpty()
        val port = uri.port.takeIf { it > 0 } ?: 443
        val body = JSONObject()
            .put("type", "anytls")
            .put("server", server)
            .put("server_port", port)
            .put("password", decode(uri.userInfo.orEmpty()))
            .put("tls", uriTls(uri, server, false))
        return Draft(nameOf(uri, server), "anytls", server, port, "outbound", body)
    }

    private fun parseSocks(link: String): Draft {
        val uri = Uri.parse(link)
        val server = uri.host.orEmpty()
        val port = uri.port.takeIf { it > 0 } ?: 1080
        val body = JSONObject().put("type", "socks").put("server", server).put("server_port", port).put("version", "5")
        val user = uri.userInfo
        if (!user.isNullOrBlank()) {
            body.put("username", decode(user.substringBefore(":")))
            body.put("password", decode(user.substringAfter(":", "")))
        }
        return Draft(nameOf(uri, server), "socks", server, port, "outbound", body)
    }

    private fun uriTls(uri: Uri, server: String, reality: Boolean): JSONObject {
        val tls = JSONObject().put("enabled", true)
        tls.put("server_name", query(uri, "sni").ifBlank { query(uri, "peer") }.ifBlank { server })
        query(uri, "fp").takeIf { it.isNotBlank() }?.let {
            tls.put("utls", JSONObject().put("enabled", true).put("fingerprint", it))
        }
        query(uri, "alpn").takeIf { it.isNotBlank() }?.let {
            tls.put("alpn", JSONArray(it.split(",").map { part -> part.trim() }))
        }
        if (query(uri, "allowInsecure") == "1" || query(uri, "insecure") == "1") tls.put("insecure", true)
        if (reality) {
            tls.put(
                "reality",
                JSONObject()
                    .put("enabled", true)
                    .put("public_key", query(uri, "pbk"))
                    .put("short_id", query(uri, "sid")),
            )
        }
        return tls
    }

    private fun uriTransport(uri: Uri): JSONObject? {
        val type = query(uri, "type").lowercase()
        if (type.isBlank() || type == "tcp") return null
        val host = query(uri, "host")
        val path = query(uri, "path").ifBlank { query(uri, "serviceName") }.ifBlank { "/" }
        return when (type) {
            "ws", "websocket" -> JSONObject().put("type", "ws").put("path", query(uri, "path").ifBlank { "/" }).put("headers", JSONObject().put("Host", host))
            "grpc" -> JSONObject().put("type", "grpc").put("service_name", query(uri, "serviceName"))
            "httpupgrade" -> JSONObject().put("type", "httpupgrade").put("host", host).put("path", query(uri, "path").ifBlank { "/" })
            "xhttp", "splithttp" -> {
                val extra = query(uri, "extra")
                JSONObject()
                    .put("type", "xhttp")
                    .put("host", host)
                    .put("path", query(uri, "path").ifBlank { "/" })
                    .put("mode", query(uri, "mode").ifBlank { "auto" })
                    .apply {
                        if (extra.startsWith("{")) put("extra", JSONObject(extra))
                    }
            }
            "h2", "http" -> JSONObject().put("type", "http").put("path", path).put("host", JSONArray().put(host))
            else -> null
        }
    }

    private fun vmessTransport(json: JSONObject): JSONObject? {
        val net = json.optString("net").lowercase()
        if (net.isBlank() || net == "tcp") return null
        val host = json.optString("host")
        val path = json.optString("path").ifBlank { "/" }
        return when (net) {
            "ws" -> JSONObject().put("type", "ws").put("path", path).put("headers", JSONObject().put("Host", host))
            "grpc" -> JSONObject().put("type", "grpc").put("service_name", path.trim('/'))
            "httpupgrade" -> JSONObject().put("type", "httpupgrade").put("host", host).put("path", path)
            "xhttp", "splithttp" -> JSONObject().put("type", "xhttp").put("host", host).put("path", path).put("mode", json.optString("mode").ifBlank { "auto" })
            "h2", "http" -> JSONObject().put("type", "http").put("host", JSONArray().put(host)).put("path", path)
            else -> null
        }
    }

    private fun query(uri: Uri, key: String): String = uri.getQueryParameter(key).orEmpty()

    private fun nameOf(uri: Uri, fallback: String): String {
        val fragment = uri.fragment.orEmpty()
        return decode(fragment).ifBlank { fallback }
    }

    private fun decode(value: String): String = try {
        URLDecoder.decode(value, "UTF-8")
    } catch (_: Exception) {
        value
    }

    private fun decodeFlexible(value: String): String? {
        val clean = value.trim().replace("\n", "").replace("\r", "")
        if (clean.length < 8) return null
        val padded = clean + "=".repeat((4 - clean.length % 4) % 4)
        val flags = intArrayOf(Base64.DEFAULT, Base64.URL_SAFE)
        for (flag in flags) {
            try {
                val bytes = Base64.decode(padded, flag)
                val text = String(bytes, Charsets.UTF_8)
                if (text.isNotBlank() && text.none { it == '\u0000' }) return text
            } catch (_: Exception) {
            }
        }
        return null
    }
}
