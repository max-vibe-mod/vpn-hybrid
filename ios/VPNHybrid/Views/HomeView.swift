import SwiftUI

struct HomeView: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        ScrollView {
            VStack(spacing: 0) {
                Text(HybridConstants.brand)
                    .font(.system(size: 12, weight: .medium))
                    .tracking(3)
                    .foregroundStyle(HybridTheme.mute)
                    .padding(.top, 22)

                PowerButton(phase: model.vpn.phase) {
                    Task { await model.power() }
                }
                .padding(.top, 24)

                Text(model.vpn.statusText)
                    .font(.system(size: 26, weight: .medium))
                    .foregroundStyle(Color.white)
                    .padding(.top, 22)

                Text(statusHint)
                    .font(.system(size: 13))
                    .foregroundStyle(HybridTheme.mute)
                    .frame(height: 20)
                    .padding(.top, 4)

                Text(selectedLabel)
                    .font(.system(size: 15))
                    .foregroundStyle(HybridTheme.mute)
                    .multilineTextAlignment(.center)
                    .padding(.top, 6)
                    .padding(.horizontal, 12)

                if !model.notice.isEmpty {
                    Text(model.notice)
                        .font(.system(size: 12))
                        .foregroundStyle(HybridTheme.mute)
                        .multilineTextAlignment(.center)
                        .padding(.top, 10)
                        .padding(.horizontal, 16)
                }

                if !model.vpn.lastError.isEmpty {
                    Text(model.vpn.lastError)
                        .font(.system(size: 13))
                        .foregroundStyle(Color(white: 0.84))
                        .multilineTextAlignment(.center)
                        .padding(.top, 10)
                        .padding(.horizontal, 16)
                }

                if !model.vpn.ceilingNote.isEmpty {
                    Text(model.vpn.ceilingNote)
                        .font(.system(size: 11))
                        .foregroundStyle(HybridTheme.mute)
                        .multilineTextAlignment(.center)
                        .padding(.top, 8)
                        .padding(.horizontal, 16)
                }

                DiagnosticsView()
                    .padding(.top, 16)

                if let provider = model.vault.subscriptions.first {
                    providerCard(provider)
                        .padding(.top, 16)
                }

                subscriptionsCard
                    .padding(.top, 18)

                Spacer(minLength: 24)
            }
            .padding(.horizontal, 18)
        }
    }

    private var statusHint: String {
        switch model.vpn.phase {
        case .idle: return "Нажмите, чтобы подключить"
        case .connecting: return "Поднимаем туннель"
        case .connected: return "Трафик идёт через VPN Hybrid"
        case .error: return "Проверьте конфиг и Libbox"
        }
    }

    private var selectedLabel: String {
        if model.selectedTag == "auto" {
            return "Автовыбор сервера"
        }
        return model.vault.allNodes.first(where: { $0.tag == model.selectedTag })?.name
            ?? model.selectedTag
    }

    private func providerCard(_ sub: Subscription) -> some View {
        let name = sub.meta.title.isEmpty ? sub.title : sub.meta.title
        return VStack(alignment: .leading, spacing: 6) {
            Text("ТЕКУЩИЙ ПРОВАЙДЕР")
                .font(.system(size: 11, weight: .medium))
                .tracking(1.5)
                .foregroundStyle(HybridTheme.mute)
            Text(name)
                .font(.system(size: 18, weight: .medium))
                .foregroundStyle(Color.white)
                .lineLimit(1)
            Text("\(sub.nodes.count) серверов")
                .font(.system(size: 12))
                .foregroundStyle(HybridTheme.mute)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(
            RoundedRectangle(cornerRadius: 20, style: .continuous)
                .fill(HybridTheme.card)
                .overlay(
                    RoundedRectangle(cornerRadius: 20, style: .continuous)
                        .stroke(HybridTheme.line, lineWidth: 1)
                )
        )
    }

    private var subscriptionsCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Подписки")
                    .font(.system(size: 16, weight: .medium))
                    .foregroundStyle(Color.white)
                Spacer()
            }
            if model.vault.subscriptions.isEmpty {
                Text("Ссылки ещё нет")
                    .font(.system(size: 13))
                    .foregroundStyle(HybridTheme.mute)
            } else {
                ForEach(model.vault.subscriptions) { sub in
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(sub.meta.title.isEmpty ? sub.title : sub.meta.title)
                                .font(.system(size: 14))
                                .foregroundStyle(Color.white)
                                .lineLimit(1)
                            Text(sub.source)
                                .font(.system(size: 11))
                                .foregroundStyle(HybridTheme.mute)
                                .lineLimit(1)
                        }
                        Spacer()
                        Button("Удалить") {
                            model.deleteSubscription(sub.id)
                        }
                        .font(.system(size: 13))
                        .foregroundStyle(HybridTheme.mute)
                    }
                }
            }
        }
        .padding(14)
        .background(
            RoundedRectangle(cornerRadius: 20, style: .continuous)
                .fill(HybridTheme.card)
                .overlay(
                    RoundedRectangle(cornerRadius: 20, style: .continuous)
                        .stroke(HybridTheme.line, lineWidth: 1)
                )
        )
    }
}
