package app.vpnhybrid

import org.json.JSONArray
import org.json.JSONObject

data class Node(
    val tag: String,
    val name: String,
    val protocol: String,
    val server: String,
    val port: Int,
    val kind: String,
    val body: String,
)

data class Subscription(
    val id: String,
    val title: String,
    val source: String,
    val nodes: List<Node>,
    val meta: SubMeta = SubMeta(),
)

data class Vault(
    val subscriptions: List<Subscription> = emptyList(),
)

fun Vault.toJson(): JSONObject {
    val subs = JSONArray()
    subscriptions.forEach { sub ->
        val nodes = JSONArray()
        sub.nodes.forEach { node ->
            nodes.put(
                JSONObject()
                    .put("tag", node.tag)
                    .put("name", node.name)
                    .put("protocol", node.protocol)
                    .put("server", node.server)
                    .put("port", node.port)
                    .put("kind", node.kind)
                    .put("body", node.body),
            )
        }
        val meta = JSONObject()
            .put("title", sub.meta.title)
            .put("upload", sub.meta.upload)
            .put("download", sub.meta.download)
            .put("total", sub.meta.total)
            .put("expire", sub.meta.expire)
            .put("support", sub.meta.supportUrl)
            .put("web", sub.meta.webUrl)
        subs.put(
            JSONObject()
                .put("id", sub.id)
                .put("title", sub.title)
                .put("source", sub.source)
                .put("nodes", nodes)
                .put("meta", meta),
        )
    }
    return JSONObject().put("subscriptions", subs)
}

fun vaultFromJson(raw: String): Vault {
    if (raw.isBlank()) return Vault()
    val root = JSONObject(raw)
    val subsJson = root.optJSONArray("subscriptions") ?: return Vault()
    val subs = buildList {
        for (i in 0 until subsJson.length()) {
            val sub = subsJson.getJSONObject(i)
            val nodesJson = sub.optJSONArray("nodes") ?: JSONArray()
            val nodes = buildList {
                for (n in 0 until nodesJson.length()) {
                    val node = nodesJson.getJSONObject(n)
                    add(
                        Node(
                            tag = node.getString("tag"),
                            name = node.optString("name"),
                            protocol = node.optString("protocol"),
                            server = node.optString("server"),
                            port = node.optInt("port"),
                            kind = node.optString("kind", "outbound"),
                            body = node.optString("body"),
                        ),
                    )
                }
            }
            val metaJson = sub.optJSONObject("meta")
            val meta = if (metaJson == null) {
                SubMeta()
            } else {
                SubMeta(
                    title = metaJson.optString("title"),
                    upload = metaJson.optLong("upload"),
                    download = metaJson.optLong("download"),
                    total = metaJson.optLong("total"),
                    expire = metaJson.optLong("expire"),
                    supportUrl = metaJson.optString("support"),
                    webUrl = metaJson.optString("web"),
                )
            }
            add(
                Subscription(
                    id = sub.getString("id"),
                    title = sub.optString("title"),
                    source = sub.optString("source"),
                    nodes = nodes,
                    meta = meta,
                ),
            )
        }
    }
    return Vault(subs)
}
