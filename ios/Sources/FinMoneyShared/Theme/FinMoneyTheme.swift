import SwiftUI

/// 1:1 visual design token replica of Android's `com.example.ui.theme.Color.kt`
/// (Pearl White + Midnight Navy + Jewel Emerald).
public enum FinMoneyTheme {
    // Signature Brand Tokens
    public static let indBlue = Color(hex: 0x133A7C)
    public static let indBlueDark = Color(hex: 0x0A214A)
    public static let indBlueLight = Color(hex: 0xEAF1FF)
    public static let indNavyHeader = Color(hex: 0x0A1222)
    public static let indTextPrimary = Color(hex: 0x0A1222)
    public static let indTextSecondary = Color(hex: 0x334155)
    public static let indTextMuted = Color(hex: 0x475569)

    // Luminous Pearl Surfaces
    public static let indBackground = Color(hex: 0xF6F7FB)
    public static let indSurface = Color(hex: 0xFFFFFF)
    public static let indCardSecondary = Color(hex: 0xEFF2F8)
    public static let indCardHighlight = Color(hex: 0xE4E9F2)
    public static let indBorder = Color(hex: 0xE2E7F0)
    public static let indBorderSubtle = Color(hex: 0xECEFF6)

    // Jewel Emerald Wealth Accents
    public static let indGreen = Color(hex: 0x059669)
    public static let indGreenDark = Color(hex: 0x047857)
    public static let indGreenLight = Color(hex: 0xE6F9F2)

    // Harmonized Semantic Accents
    public static let indRed = Color(hex: 0xDC2626)
    public static let indRedDark = Color(hex: 0x991B1B)
    public static let indRedLight = Color(hex: 0xFEF0F0)
    public static let indAmber = Color(hex: 0xD97706)
    public static let indAmberLight = Color(hex: 0xFEF6E4)
    public static let indCyan = Color(hex: 0x0891B2)
    public static let indCyanDark = Color(hex: 0x0E7490)
    public static let indCyanLight = Color(hex: 0xE6F7FA)
    public static let indPurple = Color(hex: 0x6D28D9)
    public static let indPurpleLight = Color(hex: 0xF1ECFE)

    // Status Pills
    public static let statusApprovedBg = Color(hex: 0xE6F9F2)
    public static let statusApprovedText = Color(hex: 0x047857)
    public static let statusPendingBg = Color(hex: 0xFEF6E4)
    public static let statusPendingText = Color(hex: 0xB45309)
    public static let statusSettledBg = Color(hex: 0xEAF1FF)
    public static let statusSettledText = Color(hex: 0x133A7C)
    public static let statusRejectedBg = Color(hex: 0xFEF0F0)
    public static let statusRejectedText = Color(hex: 0x991B1B)

    // Gradients
    public static let midnightHeroGradient = LinearGradient(
        colors: [Color(hex: 0x081224), Color(hex: 0x0E2346), Color(hex: 0x143C7E)],
        startPoint: .topLeading,
        endPoint: .bottomTrailing
    )

    public static let emeraldHeroGradient = LinearGradient(
        colors: [Color(hex: 0x043B28), Color(hex: 0x065F40), Color(hex: 0x16A34A)],
        startPoint: .topLeading,
        endPoint: .bottomTrailing
    )

    public static let maxAdaptiveWidth: CGFloat = 840
}

public extension Color {
    init(hex: UInt32, alpha: Double = 1.0) {
        let red = Double((hex >> 16) & 0xFF) / 255.0
        let green = Double((hex >> 8) & 0xFF) / 255.0
        let blue = Double(hex & 0xFF) / 255.0
        self.init(.sRGB, red: red, green: green, blue: blue, opacity: alpha)
    }

    init(hexString: String) {
        let cleaned = hexString.trimmingCharacters(in: CharacterSet.alphanumerics.inverted)
        var int: UInt64 = 0
        Scanner(string: cleaned).scanHexInt64(&int)
        let r, g, b: UInt64
        switch cleaned.count {
        case 6:
            (r, g, b) = ((int >> 16) & 0xFF, (int >> 8) & 0xFF, int & 0xFF)
        default:
            (r, g, b) = (19, 58, 124)
        }
        self.init(.sRGB, red: Double(r) / 255, green: Double(g) / 255, blue: Double(b) / 255, opacity: 1.0)
    }
}

/// SwiftUI equivalent of Android's `AutoSizeAmountText` so huge currency values
/// (e.g. `₹1,462,185,177,096`) automatically shrink on one line without squeezing row titles.
public struct AutoSizeAmountText: View {
    public let text: String
    public let color: Color
    public var baseSize: CGFloat = 15.5
    public var minScaleFactor: CGFloat = 0.62
    public var weight: Font.Weight = .bold
    public var alignment: TextAlignment = .trailing

    public init(
        text: String,
        color: Color,
        baseSize: CGFloat = 15.5,
        minScaleFactor: CGFloat = 0.62,
        weight: Font.Weight = .bold,
        alignment: TextAlignment = .trailing
    ) {
        self.text = text
        self.color = color
        self.baseSize = baseSize
        self.minScaleFactor = minScaleFactor
        self.weight = weight
        self.alignment = alignment
    }

    public var body: some View {
        Text(text)
            .font(.system(size: baseSize, weight: weight))
            .foregroundColor(color)
            .lineLimit(1)
            .minimumScaleFactor(minScaleFactor)
            .truncationMode(.tail)
            .multilineTextAlignment(alignment)
    }
}

/// Centered max-width container matching Android's `AdaptiveScreenContainer(maxWidth = 840.dp)`.
public struct AdaptiveScreenContainer<Content: View>: View {
    public let maxWidth: CGFloat
    public let content: () -> Content

    public init(maxWidth: CGFloat = FinMoneyTheme.maxAdaptiveWidth, @ViewBuilder content: @escaping () -> Content) {
        self.maxWidth = maxWidth
        self.content = content
    }

    public var body: some View {
        HStack(spacing: 0) {
            Spacer(minLength: 0)
            content()
                .frame(maxWidth: maxWidth)
            Spacer(minLength: 0)
        }
    }
}

public enum FinMoneyFormatter {
    public static func currency(_ amount: Double, symbol: String = "₹", visible: Bool = true) -> String {
        guard visible else { return "\(symbol)••••" }
        let formatter = NumberFormatter()
        formatter.numberStyle = .decimal
        formatter.maximumFractionDigits = amount.truncatingRemainder(dividingBy: 1) == 0 ? 0 : 2
        formatter.minimumFractionDigits = 0
        formatter.groupingSize = 3
        let formatted = formatter.string(from: NSNumber(value: abs(amount))) ?? "0"
        return "\(amount < 0 ? "-" : "")\(symbol)\(formatted)"
    }
}
