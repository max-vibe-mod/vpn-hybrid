import SwiftUI

struct DiagnosticsView: View {
    private let diag = SigningDiagnostics.current()

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("ПОТОЛОК FREE")
                .font(.system(size: 11, weight: .medium))
                .tracking(1.6)
                .foregroundStyle(HybridTheme.mute)

            ForEach(diag.lines, id: \.self) { line in
                Text(line)
                    .font(.system(size: 13))
                    .foregroundStyle(Color.white)
            }

            Text("Sideloadly / SideStore · 7 дней · не удаляй PlugIns")
                .font(.system(size: 12))
                .foregroundStyle(HybridTheme.paper)
                .padding(.top, 4)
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
}
