import Foundation
import Combine

@MainActor
final class AppModel: ObservableObject {
    @Published var vault = Vault()
    @Published var selectedTag: String = "auto"
    @Published var notice: String = ""
    @Published var importText: String = ""

    @Published var smooth = true
    @Published var lan = true
    @Published var secure = true
    @Published var hold = false
    @Published var retry = true
    @Published var awake = true
    @Published var noticeSpeed = true
    @Published var pingShow = "both"
    @Published var sniff = true
    @Published var remoteDns = true
    @Published var tlsFrag = false
    @Published var spyWatch = true
    @Published var blockQuic = true

    let vpn = VpnManager()
    private let prefs = Prefs()

    init() {
        reloadPrefs()
        vault = AppGroup.readVault()
        selectedTag = prefs.selectedTag
    }

    func reloadPrefs() {
        smooth = prefs.smoothHandover
        lan = prefs.bypassLan
        secure = prefs.secureScreen
        hold = prefs.holdWithoutVpn
        retry = prefs.autoReconnect
        awake = prefs.keepAwake
        noticeSpeed = prefs.noticeSpeed
        pingShow = prefs.pingShow
        sniff = prefs.sniffEnabled
        remoteDns = prefs.remoteDns
        tlsFrag = prefs.tlsRecordFragment
        spyWatch = prefs.spyWatch
        blockQuic = prefs.blockQuic
        selectedTag = prefs.selectedTag
    }

    func persistPrefs() {
        prefs.smoothHandover = smooth
        prefs.bypassLan = lan
        prefs.secureScreen = secure
        prefs.holdWithoutVpn = hold
        prefs.autoReconnect = retry
        prefs.keepAwake = awake
        prefs.noticeSpeed = noticeSpeed
        prefs.pingShow = pingShow
        prefs.sniffEnabled = sniff
        prefs.remoteDns = remoteDns
        prefs.tlsRecordFragment = tlsFrag
        prefs.spyWatch = spyWatch
        prefs.blockQuic = blockQuic
        prefs.selectedTag = selectedTag
    }

    func saveVault() {
        try? AppGroup.writeVault(vault)
    }

    func select(_ tag: String) {
        selectedTag = tag
        prefs.selectedTag = tag
    }

    func addDemoSubscriptionIfEmpty() {
        guard vault.subscriptions.isEmpty else { return }
        // Placeholder empty vault — real import parses subscription links on device.
        notice = "Добавьте ссылку подписки на вкладке Серверы"
    }

    func buildConfig() throws -> String {
        let nodes = vault.allNodes
        return try ConfigBuilder.build(
            nodes: nodes,
            selectedTag: selectedTag,
            smoothHandover: smooth,
            bypassLan: lan,
            bootstrapDns: "8.8.8.8",
            speeds: prefs.nodeSpeeds,
            lastGood: prefs.lastGoodTag,
            sniffEnabled: sniff,
            remoteDns: remoteDns,
            tlsRecordFragment: tlsFrag,
            blockQuic: blockQuic
        )
    }

    func power() async {
        persistPrefs()
        do {
            if vault.allNodes.isEmpty {
                notice = "Нет серверов — сначала импортируйте подписку"
                return
            }
            let json = try buildConfig()
            await vpn.toggle(configJSON: json, selectedTag: selectedTag)
        } catch {
            notice = error.localizedDescription
        }
    }

    func connect(tag: String) async {
        select(tag)
        persistPrefs()
        do {
            let json = try buildConfig()
            await vpn.start(configJSON: json, selectedTag: tag)
        } catch {
            notice = error.localizedDescription
        }
    }

    /// Minimal subscription paste: stores raw source; full Importer port lands with Mac build.
    func importSource(_ text: String) {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            notice = "Вставьте ссылку подписки"
            return
        }
        let id = String(UUID().uuidString.prefix(8))
        let sub = Subscription(
            id: id,
            title: "Подписка \(id)",
            source: trimmed,
            nodes: [],
            meta: SubMeta(title: "Подписка \(id)")
        )
        vault.subscriptions.append(sub)
        saveVault()
        notice = "Ссылка сохранена. Парсер узлов — при сборке с сетью на Mac (как Android Importer)."
        importText = ""
    }

    func deleteSubscription(_ id: String) {
        vault.subscriptions.removeAll { $0.id == id }
        saveVault()
    }
}
