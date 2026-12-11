import Foundation

public enum NodePolicy {
    public static func isMobileOnly(_ name: String) -> Bool {
        name.range(of: "LTE", options: .caseInsensitive) != nil
    }

    public static func pool(
        nodes: [Node],
        selectedTag: String,
        speeds: [String: Int] = [:],
        delays: [String: Int] = [:],
        lastGood: String = ""
    ) -> [Node] {
        if selectedTag != "auto" {
            let explicit = nodes.filter { $0.tag == selectedTag }
            return explicit.isEmpty ? nodes : explicit
        }
        let open = nodes.filter { !isMobileOnly($0.name) }
        let base = open.isEmpty ? nodes : open
        return SpeedRank.order(base, speeds: speeds, delays: delays, lastGood: lastGood)
    }
}

public enum SpeedRank {
    public static func order(
        _ nodes: [Node],
        speeds: [String: Int],
        delays: [String: Int],
        lastGood: String = ""
    ) -> [Node] {
        var ordered: [Node] = []
        var seen = Set<String>()

        func append(_ node: Node) {
            guard !seen.contains(node.tag) else { return }
            seen.insert(node.tag)
            ordered.append(node)
        }

        if !lastGood.isEmpty, let good = nodes.first(where: { $0.tag == lastGood }) {
            append(good)
        }
        nodes
            .filter { (speeds[$0.tag] ?? 0) > 0 }
            .sorted { (speeds[$0.tag] ?? 0) > (speeds[$1.tag] ?? 0) }
            .forEach(append)
        nodes
            .filter {
                let d = delays[$0.tag] ?? -1
                return d >= 1 && d <= 60_000
            }
            .sorted { (delays[$0.tag] ?? Int.max) < (delays[$1.tag] ?? Int.max) }
            .forEach(append)
        nodes.forEach(append)
        return ordered
    }
}
