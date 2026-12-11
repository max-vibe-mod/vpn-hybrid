import Foundation

#if canImport(UIKit)
import UIKit
#endif

/// Free-ceiling diagnostics: what this install can and cannot do without paid Developer.
public struct SigningDiagnostics: Sendable {
    public var platform: String
    public var hasEmbeddedTunnel: Bool
    public var appGroupReachable: Bool
    public var freePathHint: String
    public var tunnelLikelyBlocked: Bool

    public var lines: [String] {
        [
            "Платформа: \(platform)",
            "PacketTunnel в бандле: \(hasEmbeddedTunnel ? "да" : "нет")",
            "App Group: \(appGroupReachable ? "ok" : "нет (ожидаемо до установки на устройство)")",
            tunnelLikelyBlocked
                ? "Туннель: на free Apple ID часто НЕТ packet-tunnel-provider"
                : "Туннель: entitlement заявлен в entitlements файла",
            freePathHint,
        ]
    }

    public static func current() -> SigningDiagnostics {
        #if targetEnvironment(simulator)
        let platform = "iOS Simulator (мок туннеля)"
        let tunnelBlocked = true
        #else
        let platform = "iPhone/iPad"
        let tunnelBlocked = true // free sideload default assumption; paid NE flips at runtime only
        #endif

        let plugins = Bundle.main.builtInPlugInsURL
        let hasTunnel: Bool = {
            guard let plugins else { return false }
            let items = (try? FileManager.default.contentsOfDirectory(atPath: plugins.path)) ?? []
            return items.contains { $0.hasSuffix(".appex") }
        }()

        let groupOk = AppGroup.containerURL != nil

        let hint: String
        if hasTunnel {
            hint = "Потолок free: Sideloadly/SideStore 7 дней · TrollStore без лимита · не снимай PlugIns"
        } else {
            hint = "В IPA нет PlugIns — пересобери sideload workflow, не жми Remove Extensions"
        }

        return SigningDiagnostics(
            platform: platform,
            hasEmbeddedTunnel: hasTunnel,
            appGroupReachable: groupOk,
            freePathHint: hint,
            tunnelLikelyBlocked: tunnelBlocked
        )
    }

    public static func explainVpnError(_ error: Error) -> String {
        let text = error.localizedDescription.lowercased()
        let ns = error as NSError
        if text.contains("permission") || text.contains("entitlement") || ns.domain.contains("NEVPN") {
            return """
            Система не дала поднять Packet Tunnel.
            Бесплатный Apple ID часто без packet-tunnel-provider.
            Потолок: TrollStore (если iOS позволяет) или платный Developer.
            UI и конфиг при этом уже собраны — это лимит Apple, не сборки.
            """
        }
        return error.localizedDescription
    }
}
