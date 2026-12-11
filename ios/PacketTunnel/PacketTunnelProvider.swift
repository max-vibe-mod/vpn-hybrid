import Foundation
import NetworkExtension
import os.log

/// Packet tunnel entry point. With Libbox.xcframework linked, starts sing-box.
/// Without Libbox (scaffold / CI compile), fails clearly so the app UI still builds.
final class PacketTunnelProvider: NEPacketTunnelProvider {
    private let log = OSLog(subsystem: HybridConstants.appBundleId, category: "tunnel")
    private let prefs = Prefs()

    override func startTunnel(options: [String: NSObject]?, completionHandler: @escaping (Error?) -> Void) {
        os_log("startTunnel", log: log, type: .info)
        prefs.wantedTunnel = true

        do {
            let config = try AppGroup.readConfig()
            guard !config.isEmpty else {
                throw TunnelError.missingConfig
            }
        } catch {
            completionHandler(error)
            return
        }

        #if canImport(Libbox)
        startWithLibbox(completionHandler: completionHandler)
        #else
        os_log("Libbox.xcframework missing — place it in ios/Frameworks and link PacketTunnel", log: log, type: .error)
        completionHandler(TunnelError.libboxMissing)
        #endif
    }

    override func stopTunnel(with reason: NEProviderStopReason, completionHandler: @escaping () -> Void) {
        os_log("stopTunnel reason=%{public}d", log: log, type: .info, reason.rawValue)
        prefs.wantedTunnel = false
        #if canImport(Libbox)
        // LibboxBoxService stop would go here once framework is linked.
        #endif
        completionHandler()
    }

    override func handleAppMessage(_ messageData: Data, completionHandler: ((Data?) -> Void)?) {
        completionHandler?(messageData)
    }

    #if canImport(Libbox)
    private func startWithLibbox(completionHandler: @escaping (Error?) -> Void) {
        // Wire-up follows SFI ServiceSetup + ExtensionProvider pattern once Libbox is present.
        // Placeholder keeps the import path ready without duplicating GPL SFI sources.
        completionHandler(TunnelError.libboxNotWired)
    }
    #endif
}

enum TunnelError: Error, LocalizedError {
    case missingConfig
    case libboxMissing
    case libboxNotWired

    var errorDescription: String? {
        switch self {
        case .missingConfig:
            return "Конфиг sing-box не найден в App Group"
        case .libboxMissing:
            return "Нужен Libbox.xcframework в ios/Frameworks"
        case .libboxNotWired:
            return "Libbox найден, но старт ядра ещё не подключён — см. ios/README.md"
        }
    }
}
