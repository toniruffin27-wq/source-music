import SwiftUI

extension Color {
    init(hex: UInt32, alpha: Double = 1) {
        self.init(.sRGB,
                  red: Double((hex >> 16) & 0xFF) / 255,
                  green: Double((hex >> 8) & 0xFF) / 255,
                  blue: Double(hex & 0xFF) / 255,
                  opacity: alpha)
    }
}

/// The Source family look (SourceBots / Great Source AI / Sevz): Great Source lock-screen day sky (#7EC8F0 to
/// #FAD6A0) finishing in soft light peach (#FFD8BE to #FFE5D4), metallic gold trim, pill buttons.
enum Sm {
    static let skyTop = Color(hex: 0x7EC8F0)
    static let skyMid = Color(hex: 0xFAD6A0)
    static let peachLight = Color(hex: 0xFFD8BE)
    static let peachBottom = Color(hex: 0xFFE5D4)
    static let ivory = Color(hex: 0xFBF7EE)
    static let gold = Color(hex: 0xD4AF37)
    static let panel = Color(hex: 0xFFFDF8, alpha: Double(0xF2) / 255)
    static let wash = Color(hex: 0xFFFDF8, alpha: Double(0xB8) / 255)
    static let text = Color(hex: 0x2A1A04)
    static let textSoft = Color(hex: 0x4A3A22)
    static let icon = Color(hex: 0x5C4108)
    static let lockCardTop = Color(hex: 0x0B1A40, alpha: Double(0xD9) / 255)
    static let lockCardBottom = Color(hex: 0x010208, alpha: Double(0xE6) / 255)
    static let lockTitle = Color(hex: 0xFAEBC8)
    static let lockError = Color(hex: 0xFF8A8A)
    static let keyLabel = Color(hex: 0xF3E2B3)

    static let trimColors = [Color(hex: 0xFFF2B2), Color(hex: 0xE6BE68), Color(hex: 0xC89B3C), Color(hex: 0x8F6B24)]
    static let goldFillColors = [Color(hex: 0xF8E3A0), Color(hex: 0xE6C46A), Color(hex: 0xC9A13B)]
    static let keyFillColors = [Color(hex: 0xF3D27A), Color(hex: 0xD4AF37), Color(hex: 0xB8902E)]

    static var sky: LinearGradient {
        LinearGradient(stops: [
            .init(color: skyTop, location: 0),
            .init(color: skyMid, location: 0.5),
            .init(color: peachLight, location: 0.82),
            .init(color: peachBottom, location: 1),
        ], startPoint: .top, endPoint: .bottom)
    }
    static var goldTrim: LinearGradient { LinearGradient(colors: trimColors, startPoint: .topLeading, endPoint: .bottomTrailing) }
    static var goldFill: LinearGradient { LinearGradient(colors: goldFillColors, startPoint: .top, endPoint: .bottom) }
    static var keyFill: LinearGradient { LinearGradient(colors: keyFillColors, startPoint: .top, endPoint: .bottom) }

    static let cardRadius: CGFloat = 28
    static let rowRadius: CGFloat = 24
}

extension View {
    func goldTrim<S: InsettableShape>(_ shape: S, width: CGFloat = 1.5) -> some View {
        overlay(shape.strokeBorder(Sm.goldTrim, lineWidth: width))
    }
}

/// Gold pill button.
struct PillButtonStyle: ButtonStyle {
    var enabled = true
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: 15, weight: .medium))
            .foregroundColor(Sm.text)
            .padding(.horizontal, 22)
            .padding(.vertical, 12)
            .background(Capsule().fill(Sm.goldFill))
            .goldTrim(Capsule())
            .opacity(enabled ? (configuration.isPressed ? 0.8 : 1) : 0.45)
    }
}

/// Gold-trimmed round icon button.
struct RoundIconStyle: ButtonStyle {
    var size: CGFloat
    var filled = false
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: size * 0.36, weight: .semibold))
            .foregroundColor(Sm.icon)
            .frame(width: size, height: size)
            .background(Circle().fill(filled ? AnyShapeStyle(Sm.goldFill) : AnyShapeStyle(Sm.panel)))
            .goldTrim(Circle())
            .opacity(configuration.isPressed ? 0.8 : 1)
    }
}
