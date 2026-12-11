import Foundation
#if canImport(Darwin)
import Darwin
#endif

public enum ConfigBuilderError: Error, LocalizedError {
    case emptyNodes
    case encodeFailed

    public var errorDescription: String? {
        switch self {
        case .emptyNodes: return "Нет серверов в подписке"
        case .encodeFailed: return "Не удалось собрать JSON конфиг"
        }
    }
}

/// Builds sing-box JSON matching Android VPN Hybrid, adapted for Apple TUN limits
/// (no exclude_package / strict_route per SFI platform notes).
public enum ConfigBuilder {
    public static func build(
        nodes: [Node],
        selectedTag: String,
        smoothHandover: Bool,
        bypassLan: Bool,
        bootstrapDns: String,
        speeds: [String: Int] = [:],
        delays: [String: Int] = [:],
        lastGood: String = "",
        sniffEnabled: Bool = true,
        remoteDns: Bool = true,
        tlsRecordFragment: Bool = false,
        blockQuic: Bool = true
    ) throws -> String {
        guard !nodes.isEmpty else { throw ConfigBuilderError.emptyNodes }

        let chosen: [Node]
        if selectedTag != "auto" {
            let filtered = nodes.filter { $0.tag == selectedTag }
            chosen = filtered.isEmpty ? nodes : filtered
        } else {
            chosen = NodePolicy.pool(nodes: nodes, selectedTag: "auto", speeds: speeds, delays: delays, lastGood: lastGood)
        }

        var outbounds: [[String: Any]] = []
        var endpoints: [[String: Any]] = []
        var proxyTags: [String] = []
        var endpointTags: [String] = []

        for node in chosen {
            guard var body = parseObject(node.body) else { continue }
            body["tag"] = node.tag
            let type = body["type"] as? String ?? ""
            if node.kind == "endpoint" || type == "wireguard" {
                endpoints.append(body)
                endpointTags.append(node.tag)
            } else {
                dial(&body, smoothHandover: smoothHandover, tlsRecordFragment: tlsRecordFragment)
                if NodePolicy.isMobileOnly(node.name) {
                    body["network_strategy"] = "default"
                    body["network_type"] = ["cellular"]
                }
                outbounds.append(body)
                proxyTags.append(node.tag)
            }
        }

        let explicit = selectedTag != "auto" && chosen.contains(where: { $0.tag == selectedTag })
        let bestTag = proxyTags.first ?? ""

        if !explicit && !proxyTags.isEmpty {
            outbounds.append([
                "type": "urltest",
                "tag": "auto",
                "outbounds": proxyTags,
                "url": "https://www.gstatic.com/generate_204",
                "interval": "10m",
                "tolerance": 500,
                "idle_timeout": "30m",
                "interrupt_exist_connections": false,
            ])
            var members = ["auto"]
            members.append(contentsOf: proxyTags)
            members.append(contentsOf: endpointTags)
            outbounds.append([
                "type": "selector",
                "tag": "proxy",
                "outbounds": members,
                "default": bestTag,
            ])
        }
        outbounds.append(["type": "direct", "tag": "direct"])

        let finalTag: String
        if explicit {
            finalTag = selectedTag
        } else if !proxyTags.isEmpty {
            finalTag = "proxy"
        } else {
            finalTag = endpointTags.first ?? "direct"
        }

        var rules: [[String: Any]] = []
        if sniffEnabled {
            rules.append(["action": "sniff", "timeout": "300ms"])
        }
        rules.append(["port": 53, "action": "hijack-dns"])
        if blockQuic {
            rules.append(["protocol": "quic", "action": "reject"])
        }
        if bypassLan {
            rules.append(["ip_is_private": true, "action": "route", "outbound": "direct"])
        }

        var tun: [String: Any] = [
            "type": "tun",
            "tag": "tun-in",
            "address": ["172.19.0.1/30"],
            "mtu": 1280,
            "auto_route": true,
            "stack": "system",
        ]
        // Apple Network Extension: strict_route / exclude_package are unavailable.

        var root: [String: Any] = [
            "log": ["level": "error", "timestamp": true],
            "dns": dns(nodes: nodes, bootstrapDns: bootstrapDns, remoteDns: remoteDns, detour: finalTag),
            "inbounds": [tun],
            "outbounds": outbounds,
            "route": [
                "auto_detect_interface": true,
                "default_domain_resolver": "bootstrap",
                "final": finalTag,
                "rules": rules,
            ],
        ]
        if !endpoints.isEmpty {
            root["endpoints"] = endpoints
        }
        return try encodeJSON(root)
    }

    private static func dial(_ body: inout [String: Any], smoothHandover: Bool, tlsRecordFragment: Bool) {
        if var transport = body["transport"] as? [String: Any] {
            normalizeXhttp(&transport)
            normalizeWs(&transport)
            if (transport["type"] as? String) == "ws" {
                let headers = transport["headers"] as? [String: Any] ?? [:]
                let host = headers["Host"] as? String ?? ""
                if host.isEmpty {
                    let tls = body["tls"] as? [String: Any]
                    let sni = tls?["server_name"] as? String ?? ""
                    if !sni.isEmpty && !isIP(sni) {
                        var nextHeaders = headers
                        nextHeaders["Host"] = sni
                        transport["headers"] = nextHeaders
                    }
                }
            }
            body["transport"] = transport
        }

        let type = body["type"] as? String ?? ""
        if type == "hysteria2" || type == "hysteria" || type == "tuic" {
            if var tls = body["tls"] as? [String: Any] {
                tls.removeValue(forKey: "utls")
                body["tls"] = tls
            }
        } else if tlsRecordFragment, body["tls"] != nil {
            var tls = body["tls"] as? [String: Any] ?? [:]
            if tls["record_fragment"] == nil {
                tls["record_fragment"] = true
            }
            body["tls"] = tls
        }

        let server = body["server"] as? String ?? ""
        if !server.isEmpty && !isIP(server) && body["domain_resolver"] == nil {
            body["domain_resolver"] = "bootstrap"
        }
        if body["connect_timeout"] == nil {
            body["connect_timeout"] = "8s"
        }
        if smoothHandover {
            body.removeValue(forKey: "network_strategy")
            body.removeValue(forKey: "network_type")
            body.removeValue(forKey: "fallback_network_type")
            body.removeValue(forKey: "fallback_delay")
        }
    }

    private static func dns(nodes: [Node], bootstrapDns: String, remoteDns: Bool, detour: String) -> [String: Any] {
        let direct = isPublicDNS(bootstrapDns) ? bootstrapDns : "8.8.8.8"
        let names = Array(Set(nodes.map(\.server).filter { !$0.isEmpty && !isIP($0) }))
        var rules: [[String: Any]] = []
        if !names.isEmpty {
            rules.append(["domain": names, "action": "route", "server": "bootstrap"])
        }
        rules.append([
            "inbound": "tun-in",
            "query_type": ["A", "AAAA"],
            "action": "route",
            "server": "fakeip",
        ])
        var servers: [[String: Any]] = [
            ["type": "udp", "tag": "bootstrap", "server": direct],
            ["type": "fakeip", "tag": "fakeip", "inet4_range": "198.18.0.0/15"],
        ]
        if remoteDns && !detour.isEmpty && detour != "direct" {
            servers.append([
                "type": "https",
                "tag": "remote",
                "server": "1.1.1.1",
                "detour": detour,
            ])
        }
        return [
            "servers": servers,
            "rules": rules,
            "final": remoteDns && !detour.isEmpty && detour != "direct" ? "remote" : "bootstrap",
            "strategy": "ipv4_only",
            "independent_cache": true,
        ]
    }

    private static func normalizeXhttp(_ transport: inout [String: Any]) {
        guard (transport["type"] as? String)?.lowercased() == "xhttp" else { return }
        // Keep provider xhttp as-is; Android normalizes xmux — iOS mirrors lightly.
        if let xmux = transport["xmux"] as? [String: Any], xmux.isEmpty {
            transport.removeValue(forKey: "xmux")
        }
    }

    private static func normalizeWs(_ transport: inout [String: Any]) {
        guard (transport["type"] as? String) == "ws" else { return }
        if let path = transport["path"] as? String, path.isEmpty {
            transport["path"] = "/"
        }
    }

    private static func parseObject(_ raw: String) -> [String: Any]? {
        guard let data = raw.data(using: .utf8),
              let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any]
        else {
            return nil
        }
        return object
    }

    private static func encodeJSON(_ object: [String: Any]) throws -> String {
        guard JSONSerialization.isValidJSONObject(object),
              let data = try? JSONSerialization.data(withJSONObject: object, options: [.sortedKeys]),
              let text = String(data: data, encoding: .utf8)
        else {
            throw ConfigBuilderError.encodeFailed
        }
        return text
    }

    private static func isIP(_ value: String) -> Bool {
        var buffer = in_addr()
        if value.withCString({ inet_pton(AF_INET, $0, &buffer) }) == 1 { return true }
        var buffer6 = in6_addr()
        if value.withCString({ inet_pton(AF_INET6, $0, &buffer6) }) == 1 { return true }
        return false
    }

    private static func isPublicDNS(_ value: String) -> Bool {
        !value.isEmpty && isIP(value)
    }
}
