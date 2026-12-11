import SwiftUI

enum HybridTheme {
    static let ink = Color(red: 0x16 / 255, green: 0x16 / 255, blue: 0x18 / 255)
    static let card = Color(red: 0x24 / 255, green: 0x24 / 255, blue: 0x28 / 255)
    static let line = Color(red: 0x3A / 255, green: 0x3A / 255, blue: 0x40 / 255)
    static let mute = Color(red: 0xA1 / 255, green: 0xA1 / 255, blue: 0xA8 / 255)
    static let paper = Color(red: 0xE8 / 255, green: 0xE8 / 255, blue: 0xEA / 255)
    static let good = Color(red: 0x3D / 255, green: 0xDC / 255, blue: 0x84 / 255)
    static let mid = Color(red: 0xE2 / 255, green: 0xC1 / 255, blue: 0x4A / 255)
    static let slow = Color(red: 0xE0 / 255, green: 0x7A / 255, blue: 0x3D / 255)
    static let bad = Color(red: 0xE2 / 255, green: 0x5B / 255, blue: 0x5B / 255)

    static func pingColor(_ delay: Int?) -> Color {
        guard let delay, delay >= 0 else { return mute }
        if delay < 120 { return good }
        if delay < 250 { return mid }
        if delay < 500 { return slow }
        return bad
    }
}
