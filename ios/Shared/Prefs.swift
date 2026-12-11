import Foundation

public final class Prefs: @unchecked Sendable {
    private let defaults: UserDefaults

    public init(suiteName: String = HybridConstants.appGroupId) {
        defaults = UserDefaults(suiteName: suiteName) ?? .standard
    }

    public var selectedTag: String {
        get { defaults.string(forKey: "selected") ?? "auto" }
        set { defaults.set(newValue, forKey: "selected") }
    }

    public var smoothHandover: Bool {
        get { defaults.object(forKey: "smooth") as? Bool ?? true }
        set { defaults.set(newValue, forKey: "smooth") }
    }

    public var bypassLan: Bool {
        get { defaults.object(forKey: "lan") as? Bool ?? true }
        set { defaults.set(newValue, forKey: "lan") }
    }

    public var secureScreen: Bool {
        get { defaults.object(forKey: "secure") as? Bool ?? true }
        set { defaults.set(newValue, forKey: "secure") }
    }

    public var holdWithoutVpn: Bool {
        get { defaults.bool(forKey: "hold") }
        set { defaults.set(newValue, forKey: "hold") }
    }

    public var autoReconnect: Bool {
        get { defaults.object(forKey: "retry") as? Bool ?? true }
        set { defaults.set(newValue, forKey: "retry") }
    }

    public var keepAwake: Bool {
        get { defaults.object(forKey: "awake") as? Bool ?? true }
        set { defaults.set(newValue, forKey: "awake") }
    }

    public var noticeSpeed: Bool {
        get { defaults.object(forKey: "nspeed") as? Bool ?? true }
        set { defaults.set(newValue, forKey: "nspeed") }
    }

    public var pingShow: String {
        get { defaults.string(forKey: "pingshow") ?? "both" }
        set { defaults.set(newValue, forKey: "pingshow") }
    }

    public var sniffEnabled: Bool {
        get { defaults.object(forKey: "sniff") as? Bool ?? true }
        set { defaults.set(newValue, forKey: "sniff") }
    }

    public var remoteDns: Bool {
        get { defaults.object(forKey: "rdns") as? Bool ?? true }
        set { defaults.set(newValue, forKey: "rdns") }
    }

    public var tlsRecordFragment: Bool {
        get { defaults.bool(forKey: "tlsfrag") }
        set { defaults.set(newValue, forKey: "tlsfrag") }
    }

    public var spyWatch: Bool {
        get { defaults.object(forKey: "spywatch") as? Bool ?? true }
        set { defaults.set(newValue, forKey: "spywatch") }
    }

    public var blockQuic: Bool {
        get { defaults.object(forKey: "blockquic") as? Bool ?? true }
        set { defaults.set(newValue, forKey: "blockquic") }
    }

    public var wantedTunnel: Bool {
        get { defaults.bool(forKey: "wanted") }
        set { defaults.set(newValue, forKey: "wanted") }
    }

    public var lastGoodTag: String {
        get { defaults.string(forKey: "last_good") ?? "" }
        set { defaults.set(newValue, forKey: "last_good") }
    }

    public var nodeSpeeds: [String: Int] {
        get {
            let raw = defaults.string(forKey: "speeds") ?? ""
            guard !raw.isEmpty else { return [:] }
            var map: [String: Int] = [:]
            for part in raw.split(separator: "|") {
                let pieces = part.split(separator: "=", maxSplits: 1).map(String.init)
                guard pieces.count == 2, let rate = Int(pieces[1]), rate > 0 else { continue }
                map[pieces[0]] = rate
            }
            return map
        }
        set {
            let packed = newValue
                .filter { $0.value > 0 }
                .map { "\($0.key)=\($0.value)" }
                .joined(separator: "|")
            defaults.set(packed, forKey: "speeds")
            defaults.set(packed.isEmpty ? 0 : Date().timeIntervalSince1970 * 1000, forKey: "speeds_at")
        }
    }
}
