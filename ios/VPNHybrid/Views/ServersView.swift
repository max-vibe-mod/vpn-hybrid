import SwiftUI

struct ServersView: View {
    @EnvironmentObject private var model: AppModel
    @State private var draft = ""

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text("Серверы")
                    .font(.system(size: 28, weight: .medium))
                    .foregroundStyle(Color.white)
                    .padding(.top, 14)

                ServerRowView(
                    title: "Авто",
                    subtitle: "Лучший по скорости и last-good",
                    picked: model.selectedTag == "auto",
                    live: model.vpn.phase == .connected && model.selectedTag == "auto",
                    delay: nil,
                    connecting: model.vpn.phase == .connecting && model.selectedTag == "auto"
                ) {
                    Task { await model.connect(tag: "auto") }
                }

                if model.vault.allNodes.isEmpty {
                    Text("Серверов пока нет — вставьте ссылку подписки ниже.")
                        .font(.system(size: 13))
                        .foregroundStyle(HybridTheme.mute)
                } else {
                    ForEach(model.vault.subscriptions) { sub in
                        Text(sub.title)
                            .font(.system(size: 16, weight: .medium))
                            .foregroundStyle(Color.white)
                            .padding(.top, 6)
                        ForEach(sub.nodes) { node in
                            ServerRowView(
                                title: node.name,
                                subtitle: NodePolicy.isMobileOnly(node.name)
                                    ? "Только мобильная сеть · \(node.protocolName)"
                                    : node.protocolName,
                                picked: model.selectedTag == node.tag,
                                live: model.vpn.phase == .connected && model.selectedTag == node.tag,
                                delay: nil,
                                connecting: model.vpn.phase == .connecting && model.selectedTag == node.tag
                            ) {
                                Task { await model.connect(tag: node.tag) }
                            }
                        }
                    }
                }

                VStack(alignment: .leading, spacing: 10) {
                    Text("Добавить подписку")
                        .font(.system(size: 16, weight: .medium))
                        .foregroundStyle(Color.white)
                    Text("Ссылка подписки или конфиг.")
                        .font(.system(size: 13))
                        .foregroundStyle(HybridTheme.mute)
                    TextEditor(text: $draft)
                        .frame(minHeight: 100)
                        .padding(12)
                        .scrollContentBackground(.hidden)
                        .foregroundStyle(Color.white)
                        .background(
                            RoundedRectangle(cornerRadius: 16, style: .continuous)
                                .fill(HybridTheme.card)
                                .overlay(
                                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                                        .stroke(HybridTheme.line, lineWidth: 1)
                                )
                        )
                    Button {
                        model.importSource(draft)
                        draft = ""
                    } label: {
                        Text("Сохранить")
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(Color.black)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 13)
                            .background(HybridTheme.paper, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
                    }
                    .buttonStyle(.plain)
                }
                .padding(.top, 8)

                Spacer(minLength: 20)
            }
            .padding(.horizontal, 18)
        }
    }
}
