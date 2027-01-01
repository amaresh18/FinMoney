import SwiftUI

public struct BankVisualPalette {
    public let gradient: [Color]
    public let accent: Color
    public let softBg: Color

    public init(gradient: [Color], accent: Color, softBg: Color) {
        self.gradient = gradient
        self.accent = accent
        self.softBg = softBg
    }
}

public func resolveBankVisualPalette(bankOrIssuer: String, isCreditCard: Bool = true) -> BankVisualPalette {
    let lower = bankOrIssuer.lowercased()
    if lower.contains("hdfc") {
        return BankVisualPalette(
            gradient: [Color(hex: 0x002F5F), Color(hex: 0x004C8F), Color(hex: 0x0F2D5C)],
            accent: Color(hex: 0xED1C24),
            softBg: Color(hex: 0xEAF2FF)
        )
    } else if lower.contains("icici") {
        return BankVisualPalette(
            gradient: [Color(hex: 0x6B1014), Color(hex: 0x9F1D22), Color(hex: 0xC2410C)],
            accent: Color(hex: 0xF97316),
            softBg: Color(hex: 0xFEF0EC)
        )
    } else if lower.contains("sbi") || lower.contains("state bank") {
        return BankVisualPalette(
            gradient: [Color(hex: 0x003B73), Color(hex: 0x0072BB), Color(hex: 0x0284C7)],
            accent: Color(hex: 0x38BDF8),
            softBg: Color(hex: 0xE6F4FF)
        )
    } else if lower.contains("axis") {
        return BankVisualPalette(
            gradient: [Color(hex: 0x5D0A2E), Color(hex: 0x97144D), Color(hex: 0xBE185D)],
            accent: Color(hex: 0xF43F5E),
            softBg: Color(hex: 0xFDECF2)
        )
    } else if lower.contains("kotak") {
        return BankVisualPalette(
            gradient: [Color(hex: 0x7F1D1D), Color(hex: 0xCC1721), Color(hex: 0x1E293B)],
            accent: Color(hex: 0xEF4444),
            softBg: Color(hex: 0xFEECEC)
        )
    } else if lower.contains("idfc") {
        return BankVisualPalette(
            gradient: [Color(hex: 0x4C0D19), Color(hex: 0x9E1B32), Color(hex: 0x7F1D1D)],
            accent: Color(hex: 0xF59E0B),
            softBg: Color(hex: 0xFDF0F2)
        )
    } else if lower.contains("indusind") {
        return BankVisualPalette(
            gradient: [Color(hex: 0x450A0E), Color(hex: 0x851419), Color(hex: 0x9A3412)],
            accent: Color(hex: 0xD97706),
            softBg: Color(hex: 0xFCF0EE)
        )
    } else if lower.contains("amex") || lower.contains("american express") {
        return BankVisualPalette(
            gradient: [Color(hex: 0x004B8D), Color(hex: 0x006FCF), Color(hex: 0x0EA5E9)],
            accent: Color(hex: 0x38BDF8),
            softBg: Color(hex: 0xE8F4FE)
        )
    } else if lower.contains("yes bank") {
        return BankVisualPalette(
            gradient: [Color(hex: 0x001E42), Color(hex: 0x003B7E), Color(hex: 0x1D4ED8)],
            accent: Color(hex: 0xEF4444),
            softBg: Color(hex: 0xEBF2FF)
        )
    } else if lower.contains("bob") || lower.contains("baroda") {
        return BankVisualPalette(
            gradient: [Color(hex: 0x9A3412), Color(hex: 0xF26522), Color(hex: 0xC2410C)],
            accent: Color(hex: 0xFB923C),
            softBg: Color(hex: 0xFFF1E8)
        )
    } else if lower.contains("pnb") || lower.contains("punjab") {
        return BankVisualPalette(
            gradient: [Color(hex: 0x6B0000), Color(hex: 0xA20000), Color(hex: 0x7F1D1D)],
            accent: Color(hex: 0xFACC15),
            softBg: Color(hex: 0xFEF2F2)
        )
    } else if lower.contains("canara") {
        return BankVisualPalette(
            gradient: [Color(hex: 0x003D6B), Color(hex: 0x005A9C), Color(hex: 0x0284C7)],
            accent: Color(hex: 0xFACC15),
            softBg: Color(hex: 0xE8F4FC)
        )
    } else if lower.contains("onecard") {
        return BankVisualPalette(
            gradient: [Color(hex: 0x0F172A), Color(hex: 0x1E293B), Color(hex: 0x334155)],
            accent: Color(hex: 0xFBBF24),
            softBg: Color(hex: 0xF1F5F9)
        )
    } else if lower.contains("federal") {
        return BankVisualPalette(
            gradient: [Color(hex: 0x00223B), Color(hex: 0x003D6B), Color(hex: 0x0E7490)],
            accent: Color(hex: 0xFBBF24),
            softBg: Color(hex: 0xEAF3FA)
        )
    } else if lower.contains("rbl") {
        return BankVisualPalette(
            gradient: [Color(hex: 0x172554), Color(hex: 0x1E40AF), Color(hex: 0x991B1B)],
            accent: Color(hex: 0xEF4444),
            softBg: Color(hex: 0xEEF2FF)
        )
    } else if isCreditCard {
        return BankVisualPalette(
            gradient: [Color(hex: 0x1E1B4B), Color(hex: 0x312E81), Color(hex: 0x4338CA)],
            accent: Color(hex: 0xA78BFA),
            softBg: Color(hex: 0xF1ECFE)
        )
    } else {
        return BankVisualPalette(
            gradient: [Color(hex: 0x0A162E), Color(hex: 0x133A7C), Color(hex: 0x1D4ED8)],
            accent: Color(hex: 0x38BDF8),
            softBg: Color(hex: 0xEAF1FF)
        )
    }
}

public func resolveUpiAppBrandForHandle(_ upiHandle: String) -> String? {
    let handle = upiHandle.lowercased()
    if handle.contains("@okaxis") || handle.contains("@okhdfcbank") || handle.contains("@okicici") || handle.contains("@oksbi") {
        return "Google Pay"
    }
    if handle.contains("@ybl") || handle.contains("@ibl") || handle.contains("@axl") {
        return "PhonePe"
    }
    if handle.contains("@paytm") || handle.contains("@ptsbi") || handle.contains("@ptaxis") || handle.contains("@pthdfc") || handle.contains("@ptyes") {
        return "Paytm"
    }
    if handle.contains("@apl") || handle.contains("@rapl") {
        return "Amazon Pay"
    }
    return nil
}

/// Crisp vector-rendered authentic brand logo emblem for banks, UPI apps, and merchants
/// mirroring Android's `BrandLogoView`.
public struct FinBrandLogoView: View {
    public let name: String
    public var size: CGFloat = 36
    public var cornerRadius: CGFloat = 10
    public var isCircular: Bool = false

    public init(name: String, size: CGFloat = 36, cornerRadius: CGFloat = 10, isCircular: Bool = false) {
        self.name = name
        self.size = size
        self.cornerRadius = cornerRadius
        self.isCircular = isCircular
    }

    public var body: some View {
        let lower = name.lowercased()
        Group {
            if lower.contains("hdfc") {
                hdfcEmblem
            } else if lower.contains("icici") {
                iciciEmblem
            } else if lower.contains("sbi") || lower.contains("state bank") {
                sbiEmblem
            } else if lower.contains("axis") {
                axisEmblem
            } else if lower.contains("kotak") {
                kotakEmblem
            } else if lower.contains("idfc") {
                monogramBadge(text: "IDFC", bg: Color(hex: 0x9E1B32), fg: .white, accent: Color(hex: 0xF59E0B))
            } else if lower.contains("indusind") {
                monogramBadge(text: "IND", bg: Color(hex: 0x851419), fg: .white, accent: Color(hex: 0xD97706))
            } else if lower.contains("amex") || lower.contains("american express") {
                monogramBadge(text: "AMEX", bg: Color(hex: 0x006FCF), fg: .white, accent: Color(hex: 0x93C5FD))
            } else if lower.contains("yes bank") {
                monogramBadge(text: "YES", bg: Color(hex: 0x003B7E), fg: .white, accent: Color(hex: 0xEF4444))
            } else if lower.contains("bob") || lower.contains("baroda") {
                monogramBadge(text: "BoB", bg: Color(hex: 0xF26522), fg: .white, accent: .white)
            } else if lower.contains("pnb") || lower.contains("punjab") {
                monogramBadge(text: "PNB", bg: Color(hex: 0xA20000), fg: Color(hex: 0xFACC15), accent: Color(hex: 0xFACC15))
            } else if lower.contains("canara") {
                monogramBadge(text: "CNB", bg: Color(hex: 0x005A9C), fg: Color(hex: 0xFACC15), accent: Color(hex: 0x38BDF8))
            } else if lower.contains("onecard") {
                monogramBadge(text: "1C", bg: Color(hex: 0x0F172A), fg: Color(hex: 0xFBBF24), accent: Color(hex: 0xFBBF24))
            } else if lower.contains("federal") {
                monogramBadge(text: "FED", bg: Color(hex: 0x003D6B), fg: Color(hex: 0xFBBF24), accent: Color(hex: 0x38BDF8))
            } else if lower.contains("rbl") {
                monogramBadge(text: "RBL", bg: Color(hex: 0x1E40AF), fg: .white, accent: Color(hex: 0xEF4444))
            } else if lower.contains("google pay") || lower.contains("gpay") {
                googlePayEmblem
            } else if lower.contains("phonepe") {
                monogramBadge(text: "पे", bg: Color(hex: 0x5F259F), fg: .white, accent: Color(hex: 0xA855F7))
            } else if lower.contains("paytm") {
                monogramBadge(text: "PTM", bg: Color(hex: 0x00BAF2), fg: Color(hex: 0x002970), accent: Color(hex: 0x002970))
            } else if lower.contains("amazon") {
                monogramBadge(text: "a", bg: Color(hex: 0x232F3E), fg: Color(hex: 0xFF9900), accent: Color(hex: 0xFF9900))
            } else if lower.range(of: #"\bcred\b"#, options: .regularExpression) != nil && !lower.contains("credit") {
                monogramBadge(text: "C", bg: Color(hex: 0x111827), fg: .white, accent: Color(hex: 0xFBBF24))
            } else if lower.contains("swiggy") {
                monogramBadge(text: "S", bg: Color(hex: 0xFC8019), fg: .white, accent: .white)
            } else if lower.contains("zomato") {
                monogramBadge(text: "Z", bg: Color(hex: 0xE23744), fg: .white, accent: .white)
            } else {
                let initials = name
                    .split(whereSeparator: { $0.isWhitespace })
                    .prefix(2)
                    .compactMap { $0.first }
                    .map { String($0).uppercased() }
                    .joined()
                let palette = resolveBankVisualPalette(bankOrIssuer: name, isCreditCard: false)
                monogramBadge(
                    text: initials.isEmpty ? "B" : initials,
                    bg: palette.gradient.first ?? FinMoneyTheme.indNavyHeader,
                    fg: .white,
                    accent: palette.accent
                )
            }
        }
        .frame(width: size, height: size)
        .clipShape(isCircular ? AnyShape(Circle()) : AnyShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)))
        .accessibilityLabel(name)
    }

    private var hdfcEmblem: some View {
        ZStack {
            Color(hex: 0xED1C24)
            Rectangle()
                .fill(Color.white)
                .frame(width: size * 0.62, height: size * 0.62)
            Rectangle()
                .fill(Color.white)
                .frame(width: size * 0.14, height: size)
            Rectangle()
                .fill(Color.white)
                .frame(width: size, height: size * 0.14)
            Rectangle()
                .fill(Color(hex: 0x004C8F))
                .frame(width: size * 0.34, height: size * 0.34)
        }
    }

    private var iciciEmblem: some View {
        ZStack {
            LinearGradient(
                colors: [Color(hex: 0xB91C1C), Color(hex: 0xF97316)],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
            Circle()
                .stroke(Color.white.opacity(0.85), lineWidth: max(1.5, size * 0.06))
                .padding(size * 0.2)
            Text("i")
                .font(.system(size: size * 0.48, weight: .black, design: .serif))
                .italic()
                .foregroundColor(.white)
        }
    }

    private var sbiEmblem: some View {
        ZStack {
            Color(hex: 0x0072BB)
            Circle()
                .fill(Color.white)
                .frame(width: size * 0.64, height: size * 0.64)
            Circle()
                .fill(Color(hex: 0x0072BB))
                .frame(width: size * 0.22, height: size * 0.22)
            Rectangle()
                .fill(Color(hex: 0x0072BB))
                .frame(width: size * 0.1, height: size * 0.34)
                .offset(y: size * 0.18)
        }
    }

    private var axisEmblem: some View {
        ZStack {
            Color(hex: 0x97144D)
            Path { path in
                path.move(to: CGPoint(x: size * 0.5, y: size * 0.18))
                path.addLine(to: CGPoint(x: size * 0.82, y: size * 0.78))
                path.addLine(to: CGPoint(x: size * 0.62, y: size * 0.78))
                path.addLine(to: CGPoint(x: size * 0.5, y: size * 0.52))
                path.addLine(to: CGPoint(x: size * 0.38, y: size * 0.78))
                path.addLine(to: CGPoint(x: size * 0.18, y: size * 0.78))
                path.closeSubpath()
            }
            .fill(Color.white)
        }
    }

    private var kotakEmblem: some View {
        ZStack {
            Color(hex: 0xCC1721)
            HStack(spacing: size * 0.08) {
                Circle()
                    .fill(Color(hex: 0x003874))
                    .frame(width: size * 0.26, height: size * 0.26)
                Circle()
                    .fill(Color.white)
                    .frame(width: size * 0.26, height: size * 0.26)
            }
        }
    }

    private var googlePayEmblem: some View {
        ZStack {
            Color.white
            Text("G")
                .font(.system(size: size * 0.56, weight: .black))
                .foregroundStyle(
                    LinearGradient(
                        colors: [Color(hex: 0x4285F4), Color(hex: 0xEA4335), Color(hex: 0xFBBC05), Color(hex: 0x34A853)],
                        startPoint: .topLeading,
                        endPoint: .bottomTrailing
                    )
                )
        }
    }

    private func monogramBadge(text: String, bg: Color, fg: Color, accent: Color) -> some View {
        ZStack(alignment: .bottomTrailing) {
            bg
            Circle()
                .fill(accent.opacity(0.28))
                .frame(width: size * 0.7, height: size * 0.7)
                .offset(x: size * 0.22, y: size * 0.22)
            Text(text)
                .font(.system(size: text.count >= 4 ? size * 0.24 : (text.count == 3 ? size * 0.28 : size * 0.42), weight: .black))
                .foregroundColor(fg)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .minimumScaleFactor(0.5)
                .lineLimit(1)
        }
    }
}

public struct EmvMetallicChipView: View {
    public init() {}

    public var body: some View {
        Canvas { context, size in
            let rect = CGRect(origin: .zero, size: size)
            let path = Path(roundedRect: rect, cornerRadius: 4)
            context.fill(
                path,
                with: .linearGradient(
                    Gradient(colors: [Color(hex: 0xFDE68A), Color(hex: 0xF59E0B), Color(hex: 0xD97706)]),
                    startPoint: .zero,
                    endPoint: CGPoint(x: size.width, y: size.height)
                )
            )
            let lineColor = Color(hex: 0x92400E).opacity(0.55)
            var lines = Path()
            lines.move(to: CGPoint(x: size.width * 0.33, y: 0))
            lines.addLine(to: CGPoint(x: size.width * 0.33, y: size.height))
            lines.move(to: CGPoint(x: size.width * 0.66, y: 0))
            lines.addLine(to: CGPoint(x: size.width * 0.66, y: size.height))
            lines.move(to: CGPoint(x: 0, y: size.height * 0.5))
            lines.addLine(to: CGPoint(x: size.width, y: size.height * 0.5))
            context.stroke(lines, with: .color(lineColor), lineWidth: 1)
        }
        .frame(width: 30, height: 22)
    }
}

public struct CardNetworkLogoBadge: View {
    public let network: CardNetwork

    public init(network: CardNetwork) {
        self.network = network
    }

    public var body: some View {
        switch network {
        case .mastercard:
            HStack(spacing: 4) {
                ZStack {
                    Circle()
                        .fill(Color(hex: 0xEB001B))
                        .frame(width: 14, height: 14)
                        .offset(x: -4)
                    Circle()
                        .fill(Color(hex: 0xF79E1B).opacity(0.9))
                        .frame(width: 14, height: 14)
                        .offset(x: 4)
                }
                .frame(width: 22, height: 14)
                Text("MC")
                    .font(.system(size: 10, weight: .heavy))
                    .foregroundColor(.white)
            }
            .padding(.horizontal, 8)
            .padding(.vertical, 4)
            .background(Color.white.opacity(0.16))
            .overlay(RoundedRectangle(cornerRadius: 9).stroke(Color.white.opacity(0.22), lineWidth: 1))
            .clipShape(RoundedRectangle(cornerRadius: 9, style: .continuous))

        case .visa:
            Text("VISA")
                .font(.system(size: 12, weight: .black))
                .italic()
                .tracking(0.4)
                .foregroundColor(Color(hex: 0x1A1F71))
                .padding(.horizontal, 8)
                .padding(.vertical, 3)
                .background(Color.white)
                .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))

        case .rupay:
            HStack(spacing: 3) {
                Text("RuPay")
                    .font(.system(size: 11, weight: .black))
                    .italic()
                    .foregroundColor(Color(hex: 0x094C93))
                ZStack {
                    Path { p in
                        p.move(to: CGPoint(x: 0, y: 0))
                        p.addLine(to: CGPoint(x: 6, y: 5))
                        p.addLine(to: CGPoint(x: 0, y: 10))
                        p.closeSubpath()
                    }
                    .fill(Color(hex: 0xFF6600))
                    Path { p in
                        p.move(to: CGPoint(x: 3, y: 0))
                        p.addLine(to: CGPoint(x: 8, y: 5))
                        p.addLine(to: CGPoint(x: 3, y: 10))
                        p.closeSubpath()
                    }
                    .fill(Color(hex: 0x008000))
                }
                .frame(width: 8, height: 10)
            }
            .padding(.horizontal, 7)
            .padding(.vertical, 3)
            .background(Color.white)
            .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))

        case .amex:
            Text("AMEX")
                .font(.system(size: 10, weight: .black))
                .tracking(0.6)
                .foregroundColor(.white)
                .padding(.horizontal, 7)
                .padding(.vertical, 3)
                .background(Color(hex: 0x016FD0))
                .overlay(RoundedRectangle(cornerRadius: 8).stroke(Color.white.opacity(0.7), lineWidth: 1))
                .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))

        case .unknown:
            Image(systemName: "wave.3.right")
                .font(.system(size: 13, weight: .semibold))
                .foregroundColor(.white.opacity(0.86))
                .padding(6)
                .background(Color.white.opacity(0.14))
                .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                .accessibilityLabel("Contactless card")
        }
    }
}
