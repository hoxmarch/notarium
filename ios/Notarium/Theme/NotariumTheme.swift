import SwiftUI

public struct NotariumPalette {
    public let cream: Color
    public let beige: Color
    public let surface: Color
    public let sand: Color
    public let accent: Color
    public let accentHover: Color
    public let textPrimary: Color
    public let textMuted: Color
    public let danger: Color
    public let success: Color
    public let warning: Color
    public let isDark: Bool

    public static func forMode(_ mode: NotariumThemeMode) -> NotariumPalette {
        switch mode {
        case .default:
            return NotariumPalette(
                cream: Color(hex: 0xFAF7F2),
                beige: Color(hex: 0xF3EDE2),
                surface: Color(hex: 0xFFFFFF),
                sand: Color(hex: 0xE8DFD1),
                accent: Color(hex: 0xD98A6C),
                accentHover: Color(hex: 0xC8785A),
                textPrimary: Color(hex: 0x2D2A26),
                textMuted: Color(hex: 0x7A7267),
                danger: Color(hex: 0xDC2626),
                success: Color(hex: 0x10B981),
                warning: Color(hex: 0xD97706),
                isDark: false
            )
        case .sage:
            return NotariumPalette(
                cream: Color(hex: 0xF6F7F2),
                beige: Color(hex: 0xECEFE6),
                surface: Color(hex: 0xFFFFFF),
                sand: Color(hex: 0xDCE2D3),
                accent: Color(hex: 0x7D9B76),
                accentHover: Color(hex: 0x698662),
                textPrimary: Color(hex: 0x272B26),
                textMuted: Color(hex: 0x6C736A),
                danger: Color(hex: 0xDC2626),
                success: Color(hex: 0x10B981),
                warning: Color(hex: 0xD97706),
                isDark: false
            )
        case .peach:
            return NotariumPalette(
                cream: Color(hex: 0xFDF6F0),
                beige: Color(hex: 0xF7EAE0),
                surface: Color(hex: 0xFFFFFF),
                sand: Color(hex: 0xEAD8CA),
                accent: Color(hex: 0xC97B63),
                accentHover: Color(hex: 0xB56850),
                textPrimary: Color(hex: 0x302824),
                textMuted: Color(hex: 0x827168),
                danger: Color(hex: 0xDC2626),
                success: Color(hex: 0x10B981),
                warning: Color(hex: 0xD97706),
                isDark: false
            )
        case .cocoa:
            return NotariumPalette(
                cream: Color(hex: 0x231F1D),
                beige: Color(hex: 0x1B1816),
                surface: Color(hex: 0x2C2724),
                sand: Color(hex: 0x3A332F),
                accent: Color(hex: 0xE09679),
                accentHover: Color(hex: 0xEBAA90),
                textPrimary: Color(hex: 0xF2EBE1),
                textMuted: Color(hex: 0xA3988C),
                danger: Color(hex: 0xF87171),
                success: Color(hex: 0x34D399),
                warning: Color(hex: 0xFBBF24),
                isDark: true
            )
        }
    }
}

public extension Color {
    init(hex: UInt32) {
        let r = Double((hex >> 16) & 0xFF) / 255.0
        let g = Double((hex >> 8) & 0xFF) / 255.0
        let b = Double(hex & 0xFF) / 255.0
        self.init(red: r, green: g, blue: b)
    }
}

public func formatPageCountCz(_ count: Int) -> String {
    if count == 1 { return "1 stránka" }
    if (2...4).contains(count) { return "\(count) stránky" }
    return "\(count) stránek"
}
