import SwiftUI

struct ContentView: View {
    @EnvironmentObject private var model: AppModel
    @State private var tab = 0

    var body: some View {
        ZStack {
            HybridTheme.ink.ignoresSafeArea()
            VStack(spacing: 0) {
                Group {
                    switch tab {
                    case 0: HomeView()
                    case 1: ServersView()
                    default: SettingsView()
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)

                HStack(spacing: 0) {
                    tabButton("Главная", index: 0)
                    tabButton("Серверы", index: 1)
                    tabButton("Настройки", index: 2)
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 8)
                .background(
                    RoundedRectangle(cornerRadius: 24, style: .continuous)
                        .fill(HybridTheme.card)
                        .overlay(
                            RoundedRectangle(cornerRadius: 24, style: .continuous)
                                .stroke(HybridTheme.line, lineWidth: 1)
                        )
                )
                .padding(.horizontal, 18)
                .padding(.bottom, 10)
            }
        }
        .onAppear { model.addDemoSubscriptionIfEmpty() }
    }

    private func tabButton(_ title: String, index: Int) -> some View {
        let active = tab == index
        return Button {
            tab = index
        } label: {
            Text(title)
                .font(.system(size: 13, weight: active ? .semibold : .regular))
                .foregroundStyle(active ? Color.white : HybridTheme.mute)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 10)
        }
        .buttonStyle(.plain)
    }
}
