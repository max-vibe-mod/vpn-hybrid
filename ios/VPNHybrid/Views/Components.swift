import SwiftUI

struct SettingsBlock<Content: View>: View {
    let title: String
    let caption: String
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(title.uppercased())
                .font(.system(size: 11, weight: .medium))
                .tracking(1.6)
                .foregroundStyle(HybridTheme.mute)
                .padding(.leading, 4)
            Text(caption)
                .font(.system(size: 12))
                .foregroundStyle(HybridTheme.mute.opacity(0.75))
                .padding(.leading, 4)
                .padding(.top, 2)
                .padding(.bottom, 8)
            VStack(spacing: 0) {
                content
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 6)
            .background(
                RoundedRectangle(cornerRadius: 20, style: .continuous)
                    .fill(HybridTheme.card)
                    .overlay(
                        RoundedRectangle(cornerRadius: 20, style: .continuous)
                            .stroke(HybridTheme.line, lineWidth: 1)
                    )
            )
        }
        .padding(.bottom, 14)
    }
}

struct SettingsDivider: View {
    var body: some View {
        Rectangle()
            .fill(HybridTheme.line.opacity(0.55))
            .frame(height: 1)
    }
}

struct ToggleRow: View {
    let title: String
    let subtitle: String
    @Binding var isOn: Bool
    var onChange: ((Bool) -> Void)? = nil

    var body: some View {
        Toggle(isOn: Binding(
            get: { isOn },
            set: { value in
                isOn = value
                onChange?(value)
            }
        )) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(.system(size: 15))
                    .foregroundStyle(Color.white)
                Text(subtitle)
                    .font(.system(size: 12))
                    .foregroundStyle(HybridTheme.mute)
            }
        }
        .tint(HybridTheme.paper)
        .padding(.vertical, 10)
    }
}

struct PowerButton: View {
    let phase: TunnelPhase
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            ZStack {
                Circle()
                    .stroke(HybridTheme.line, lineWidth: 2)
                    .frame(width: 148, height: 148)
                Circle()
                    .fill(phase == .connected ? HybridTheme.paper : HybridTheme.card)
                    .frame(width: 120, height: 120)
                    .overlay(
                        Circle().stroke(HybridTheme.line, lineWidth: 1)
                    )
                Image(systemName: "power")
                    .font(.system(size: 36, weight: .medium))
                    .foregroundStyle(phase == .connected ? Color.black : Color.white)
            }
        }
        .buttonStyle(.plain)
    }
}

struct ServerRowView: View {
    let title: String
    let subtitle: String
    let picked: Bool
    let live: Bool
    let delay: Int?
    let connecting: Bool
    let action: () -> Void

    var body: some View {
        HStack(alignment: .center, spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(.system(size: 16, weight: .medium))
                    .foregroundStyle(Color.white)
                    .lineLimit(1)
                Text(subtitle)
                    .font(.system(size: 12))
                    .foregroundStyle(HybridTheme.mute)
                    .lineLimit(1)
            }
            Spacer(minLength: 8)
            if let delay, delay >= 0 {
                HStack(spacing: 6) {
                    Circle()
                        .fill(HybridTheme.pingColor(delay))
                        .frame(width: 7, height: 7)
                    Text("\(delay) мс")
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(HybridTheme.pingColor(delay))
                }
            }
            Button(action: action) {
                Text(live ? "В сети" : connecting ? "…" : "Подключить")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(live ? HybridTheme.good : connecting ? HybridTheme.mute : Color.black)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 8)
                    .background(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .fill(live ? Color.clear : connecting ? Color.clear : HybridTheme.paper)
                            .overlay(
                                RoundedRectangle(cornerRadius: 12, style: .continuous)
                                    .stroke(live ? HybridTheme.good : HybridTheme.line, lineWidth: 1)
                            )
                    )
            }
            .buttonStyle(.plain)
            .disabled(connecting)
        }
        .padding(14)
        .background(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .fill(live ? Color(red: 0.16, green: 0.18, blue: 0.16) : picked ? Color(red: 0.18, green: 0.18, blue: 0.20) : HybridTheme.card)
                .overlay(
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .stroke(live ? HybridTheme.good : picked ? HybridTheme.paper : HybridTheme.line, lineWidth: 1)
                )
        )
    }
}

struct Chip: View {
    let label: String
    let selected: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(label)
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(selected ? Color.black : HybridTheme.paper)
                .padding(.horizontal, 10)
                .padding(.vertical, 8)
                .background(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .fill(selected ? HybridTheme.paper : Color.clear)
                        .overlay(
                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .stroke(selected ? HybridTheme.paper : HybridTheme.line, lineWidth: 1)
                        )
                )
        }
        .buttonStyle(.plain)
    }
}
