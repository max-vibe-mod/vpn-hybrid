import Foundation

public struct Node: Codable, Identifiable, Hashable, Sendable {
    public var id: String { tag }
    public var tag: String
    public var name: String
    public var protocolName: String
    public var server: String
    public var port: Int
    public var kind: String
    public var body: String

    public enum CodingKeys: String, CodingKey {
        case tag, name, server, port, kind, body
        case protocolName = "protocol"
    }

    public init(
        tag: String,
        name: String,
        protocolName: String,
        server: String,
        port: Int,
        kind: String,
        body: String
    ) {
        self.tag = tag
        self.name = name
        self.protocolName = protocolName
        self.server = server
        self.port = port
        self.kind = kind
        self.body = body
    }
}

public struct SubMeta: Codable, Hashable, Sendable {
    public var title: String
    public var upload: Int64
    public var download: Int64
    public var total: Int64
    public var expire: Int64
    public var supportUrl: String
    public var webUrl: String

    public enum CodingKeys: String, CodingKey {
        case title, upload, download, total, expire
        case supportUrl = "support"
        case webUrl = "web"
    }

    public init(
        title: String = "",
        upload: Int64 = 0,
        download: Int64 = 0,
        total: Int64 = 0,
        expire: Int64 = 0,
        supportUrl: String = "",
        webUrl: String = ""
    ) {
        self.title = title
        self.upload = upload
        self.download = download
        self.total = total
        self.expire = expire
        self.supportUrl = supportUrl
        self.webUrl = webUrl
    }
}

public struct Subscription: Codable, Identifiable, Hashable, Sendable {
    public var id: String
    public var title: String
    public var source: String
    public var nodes: [Node]
    public var meta: SubMeta

    public init(id: String, title: String, source: String, nodes: [Node], meta: SubMeta = SubMeta()) {
        self.id = id
        self.title = title
        self.source = source
        self.nodes = nodes
        self.meta = meta
    }
}

public struct Vault: Codable, Hashable, Sendable {
    public var subscriptions: [Subscription]

    public init(subscriptions: [Subscription] = []) {
        self.subscriptions = subscriptions
    }

    public var allNodes: [Node] {
        subscriptions.flatMap(\.nodes)
    }
}

public enum TunnelPhase: String, Codable, Sendable {
    case idle
    case connecting
    case connected
    case error
}
