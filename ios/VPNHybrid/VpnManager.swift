import Foundation
import NetworkExtension
import Combine

@MainActor
final class VpnManager: ObservableObject {
    @Published private(set) var phase: TunnelPhase = .idle
    @Published private(set) var statusText: String = "Отключено"
    @Published var lastError: String = ""
    @Published private(set) var ceilingNote: String = SigningDiagnostics.current().freePathHint

    private var manager: NETunnelProviderManager?
    private var observer: NSObjectProtocol?
    private var simulatorConnected = false

    init() {
        #if !targetEnvironment(simulator)
        observer = NotificationCenter.default.addObserver(
            forName: .NEVPNStatusDidChange,
            object: nil,
            queue: .main
        ) { [weak self] note in
            guard let session = note.object as? NEVPNConnection else { return }
            Task { @MainActor in
                self?.apply(status: session.status)
            }
        }
        Task { await reload() }
        #else
        ceilingNote = "Симулятор: туннель мок. На iPhone — Sideloadly IPA."
        #endif
    }

    deinit {
        if let observer {
            NotificationCenter.default.removeObserver(observer)
        }
    }

    func reload() async {
        #if targetEnvironment(simulator)
        applySimulator()
        #else
        do {
            let managers = try await Self.loadAll()
            if let existing = managers.first(where: {
                ($0.protocolConfiguration as? NETunnelProviderProtocol)?.providerBundleIdentifier
                    == HybridConstants.tunnelBundleId
            }) {
                manager = existing
            } else {
                manager = NETunnelProviderManager()
            }
            apply(status: manager?.connection.status ?? .invalid)
            ceilingNote = SigningDiagnostics.current().freePathHint
        } catch {
            lastError = SigningDiagnostics.explainVpnError(error)
            phase = .error
            statusText = "Ошибка"
        }
        #endif
    }

    func toggle(configJSON: String, selectedTag: String) async {
        if phase == .connected || phase == .connecting {
            await stop()
        } else {
            await start(configJSON: configJSON, selectedTag: selectedTag)
        }
    }

    func start(configJSON: String, selectedTag: String) async {
        phase = .connecting
        statusText = "Подключение"
        lastError = ""

        #if targetEnvironment(simulator)
        try? AppGroup.writeConfig(configJSON)
        try? await Task.sleep(nanoseconds: 400_000_000)
        simulatorConnected = true
        Prefs().wantedTunnel = true
        applySimulator()
        lastError = ""
        #else
        do {
            try AppGroup.writeConfig(configJSON)
            await reload()
            guard let manager else { throw TunnelBootError.noManager }

            let proto = NETunnelProviderProtocol()
            proto.providerBundleIdentifier = HybridConstants.tunnelBundleId
            proto.serverAddress = selectedTag == "auto" ? "VPN Hybrid Auto" : selectedTag
            proto.disconnectOnSleep = false

            manager.protocolConfiguration = proto
            manager.localizedDescription = HybridConstants.brand
            manager.isEnabled = true
            try await Self.save(manager)
            try await Self.load(manager)
            try manager.connection.startVPNTunnel(options: [
                "tag": selectedTag as NSString,
            ])
            Prefs().wantedTunnel = true
        } catch {
            phase = .error
            statusText = "Ошибка"
            lastError = SigningDiagnostics.explainVpnError(error)
            ceilingNote = "Потолок free: IPA стоит, туннель режет Apple без NE entitlement / нужен TrollStore"
            Prefs().wantedTunnel = false
        }
        #endif
    }

    func stop() async {
        #if targetEnvironment(simulator)
        simulatorConnected = false
        Prefs().wantedTunnel = false
        applySimulator()
        #else
        manager?.connection.stopVPNTunnel()
        Prefs().wantedTunnel = false
        phase = .idle
        statusText = "Отключено"
        #endif
    }

    private func applySimulator() {
        if simulatorConnected {
            phase = .connected
            statusText = "Подключено (симулятор)"
        } else {
            phase = .idle
            statusText = "Отключено"
        }
    }

    private func apply(status: NEVPNStatus) {
        switch status {
        case .connected:
            phase = .connected
            statusText = "Подключено"
            lastError = ""
        case .connecting, .reasserting:
            phase = .connecting
            statusText = "Подключение"
        case .disconnecting:
            phase = .connecting
            statusText = "Отключение"
        case .disconnected, .invalid:
            phase = .idle
            statusText = "Отключено"
        @unknown default:
            phase = .idle
            statusText = "Отключено"
        }
    }

    private static func loadAll() async throws -> [NETunnelProviderManager] {
        try await withCheckedThrowingContinuation { cont in
            NETunnelProviderManager.loadAllFromPreferences { managers, error in
                if let error {
                    cont.resume(throwing: error)
                } else {
                    cont.resume(returning: managers ?? [])
                }
            }
        }
    }

    private static func save(_ manager: NETunnelProviderManager) async throws {
        try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
            manager.saveToPreferences { error in
                if let error {
                    cont.resume(throwing: error)
                } else {
                    cont.resume()
                }
            }
        }
    }

    private static func load(_ manager: NETunnelProviderManager) async throws {
        try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
            manager.loadFromPreferences { error in
                if let error {
                    cont.resume(throwing: error)
                } else {
                    cont.resume()
                }
            }
        }
    }
}

enum TunnelBootError: Error, LocalizedError {
    case noManager

    var errorDescription: String? {
        "Не удалось подготовить VPN-профиль"
    }
}
