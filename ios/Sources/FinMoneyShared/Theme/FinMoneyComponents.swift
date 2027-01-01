import SwiftUI

public enum FinStatusTone {
    case success
    case pending
    case settled
    case error

    public var background: Color {
        switch self {
        case .success: return FinMoneyTheme.statusApprovedBg
        case .pending: return FinMoneyTheme.statusPendingBg
        case .settled: return FinMoneyTheme.statusSettledBg
        case .error: return FinMoneyTheme.statusRejectedBg
        }
    }

    public var foreground: Color {
        switch self {
        case .success: return FinMoneyTheme.statusApprovedText
        case .pending: return FinMoneyTheme.statusPendingText
        case .settled: return FinMoneyTheme.statusSettledText
        case .error: return FinMoneyTheme.statusRejectedText
        }
    }
}

/// Reusable elevated pearl card matching Android's `SleekTransactionCardShell` / `IndCard`.
public struct FinCard<Content: View>: View {
    public var padding: CGFloat
    public var cornerRadius: CGFloat
    public let content: () -> Content

    public init(padding: CGFloat = 14, cornerRadius: CGFloat = 16, @ViewBuilder content: @escaping () -> Content) {
        self.padding = padding
        self.cornerRadius = cornerRadius
        self.content = content
    }

    public var body: some View {
        content()
            .padding(padding)
            .background(FinMoneyTheme.indSurface)
            .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .stroke(FinMoneyTheme.indBorderSubtle, lineWidth: 1)
            )
    }
}

/// Reusable sub-screen navigation top bar matching Android secondary screen headers.
public struct FinTopBar: View {
    public let title: String
    public let onBack: () -> Void

    public init(title: String, onBack: @escaping () -> Void) {
        self.title = title
        self.onBack = onBack
    }

    public var body: some View {
        AdaptiveScreenContainer {
            HStack(spacing: 8) {
                Button(action: onBack) {
                    Image(systemName: "arrow.left")
                        .foregroundColor(FinMoneyTheme.indNavyHeader)
                        .frame(width: 44, height: 44)
                }
                .accessibilityLabel("Back")

                Text(title)
                    .font(.system(size: 18, weight: .bold))
                    .foregroundColor(FinMoneyTheme.indNavyHeader)
                    .lineLimit(1)
                    .truncationMode(.tail)

                Spacer()
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 6)
            .background(FinMoneyTheme.indSurface)
        }
        .background(FinMoneyTheme.indSurface)
    }
}

/// Reusable circular or rounded icon badge matching Android's `SleekTransactionIconDisc` / category badges.
public struct FinIconBadge: View {
    public let systemImage: String
    public var foreground: Color = FinMoneyTheme.indBlue
    public var background: Color = FinMoneyTheme.indBlueLight
    public var size: CGFloat = 44
    public var iconSize: CGFloat? = nil
    public var cornerRadius: CGFloat? = nil

    public init(
        systemImage: String,
        foreground: Color = FinMoneyTheme.indBlue,
        background: Color = FinMoneyTheme.indBlueLight,
        size: CGFloat = 44,
        iconSize: CGFloat? = nil,
        cornerRadius: CGFloat? = nil
    ) {
        self.systemImage = systemImage
        self.foreground = foreground
        self.background = background
        self.size = size
        self.iconSize = iconSize
        self.cornerRadius = cornerRadius
    }

    public var body: some View {
        let radius = cornerRadius ?? (size / 2)
        RoundedRectangle(cornerRadius: radius, style: .continuous)
            .fill(background)
            .frame(width: size, height: size)
            .overlay(
                Group {
                    if let iconSize {
                        Image(systemName: systemImage)
                            .font(.system(size: iconSize))
                            .foregroundColor(foreground)
                    } else {
                        Image(systemName: systemImage)
                            .foregroundColor(foreground)
                    }
                }
            )
    }
}

/// Reusable primary pill CTA button matching Android `AppPrimaryButton`.
public struct FinPrimaryButton: View {
    public let title: String
    public var background: Color = FinMoneyTheme.indBlue
    public let action: () -> Void

    public init(title: String, background: Color = FinMoneyTheme.indBlue, action: @escaping () -> Void) {
        self.title = title
        self.background = background
        self.action = action
    }

    public var body: some View {
        Button(action: action) {
            Text(title)
                .font(.system(size: 15, weight: .bold))
                .foregroundColor(.white)
                .lineLimit(1)
                .frame(maxWidth: .infinity, minHeight: 50)
                .background(background)
                .clipShape(Capsule())
        }
    }
}

/// Reusable filter pill chip matching Android filter strips.
public struct FinFilterChip: View {
    public let title: String
    public let selected: Bool
    public let action: () -> Void

    public init(title: String, selected: Bool, action: @escaping () -> Void) {
        self.title = title
        self.selected = selected
        self.action = action
    }

    public var body: some View {
        Button(action: action) {
            Text(title)
                .font(.system(size: 13, weight: selected ? .bold : .medium))
                .foregroundColor(selected ? .white : FinMoneyTheme.indNavyHeader)
                .lineLimit(1)
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(selected ? FinMoneyTheme.indBlue : FinMoneyTheme.indSurface)
                .clipShape(Capsule())
                .overlay(Capsule().stroke(FinMoneyTheme.indBorder, lineWidth: selected ? 0 : 1))
        }
        .frame(minHeight: 44)
    }
}

/// Reusable empty-state card.
public struct FinEmptyStateCard: View {
    public let message: String

    public init(message: String) {
        self.message = message
    }

    public var body: some View {
        FinCard(padding: 24) {
            Text(message)
                .font(.system(size: 14))
                .foregroundColor(FinMoneyTheme.indTextSecondary)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
        }
    }
}

/// Reusable status badge pill matching Android's `SleekTransactionStatusPill`.
public struct FinStatusPill: View {
    public let label: String
    public let tone: FinStatusTone

    public init(label: String, tone: FinStatusTone) {
        self.label = label
        self.tone = tone
    }

    public var body: some View {
        Text(label)
            .font(.system(size: 10, weight: .bold))
            .foregroundColor(tone.foreground)
            .lineLimit(1)
            .padding(.horizontal, 8)
            .padding(.vertical, 3.5)
            .background(tone.background)
            .clipShape(Capsule())
    }
}

/// Reusable bounded row that keeps left title/subtitle readable even for trillion-scale currency values.
/// Single shared implementation used across Dashboard, Lent & Borrow, Analytics, and Pending screens.
public struct FinBoundedAmountRow<Leading: View, TrailingExtra: View>: View {
    public let maxTrailingFraction: CGFloat
    public let minTrailingWidth: CGFloat
    public let leading: () -> Leading
    public let trailing: () -> TrailingExtra

    public init(
        maxTrailingFraction: CGFloat = 0.42,
        minTrailingWidth: CGFloat = 88,
        @ViewBuilder leading: @escaping () -> Leading,
        @ViewBuilder trailing: @escaping () -> TrailingExtra
    ) {
        self.maxTrailingFraction = maxTrailingFraction
        self.minTrailingWidth = minTrailingWidth
        self.leading = leading
        self.trailing = trailing
    }

    public var body: some View {
        GeometryReader { geo in
            let cap = max(minTrailingWidth, geo.size.width * maxTrailingFraction)
            HStack(spacing: 10) {
                leading()
                    .frame(maxWidth: .infinity, alignment: .leading)
                trailing()
                    .frame(maxWidth: cap, alignment: .trailing)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .center)
        }
        .frame(minHeight: 48)
    }
}

/// Reusable checkout convenience fee preview backed by `ConvenienceFeeCatalog`.
public struct FinCheckoutFeePreview: View {
    public let breakdown: ConvenienceFeeBreakdown
    public let currencySymbol: String

    public init(breakdown: ConvenienceFeeBreakdown, currencySymbol: String = "₹") {
        self.breakdown = breakdown
        self.currencySymbol = currencySymbol
    }

    public var body: some View {
        FinCard(padding: 12) {
            VStack(spacing: 6) {
                row("Bill Amount", FinMoneyFormatter.currency(breakdown.baseAmount, symbol: currencySymbol))
                row(
                    breakdown.isFree ? "Convenience Fee (UPI)" : "Convenience Fee + GST",
                    breakdown.isFree ? "FREE" : FinMoneyFormatter.currency(breakdown.totalFee, symbol: currencySymbol),
                    valueColor: breakdown.isFree ? FinMoneyTheme.indGreenDark : FinMoneyTheme.indTextPrimary
                )
                Divider()
                row(
                    "Total Payable",
                    FinMoneyFormatter.currency(breakdown.totalPayable, symbol: currencySymbol),
                    bold: true
                )
            }
        }
    }

    private func row(_ label: String, _ value: String, valueColor: Color = FinMoneyTheme.indTextPrimary, bold: Bool = false) -> some View {
        FinBoundedAmountRow(maxTrailingFraction: 0.44, minTrailingWidth: 80) {
            Text(label)
                .font(.system(size: bold ? 14 : 12.5, weight: bold ? .bold : .medium))
                .foregroundColor(FinMoneyTheme.indTextSecondary)
                .lineLimit(1)
        } trailing: {
            AutoSizeAmountText(
                text: value,
                color: valueColor,
                baseSize: bold ? 15 : 13,
                minScaleFactor: 0.65,
                weight: bold ? .heavy : .semibold
            )
        }
        .frame(height: 22)
    }
}

/// Reusable box-only 6-digit OTP input matching Android's `FinOtpCodeInput`.
/// Visually renders ONLY the individual digit boxes and attaches `.textContentType(.oneTimeCode)`
/// on iOS so incoming SMS OTP codes appear in QuickType and auto-fill into the 6 boxes.
public struct FinOtpCodeField: View {
    @Binding public var code: String
    public let length: Int
    public var boxBackgroundColor: Color
    public var boxBorderColor: Color
    public var focusedBorderColor: Color
    public var filledBorderColor: Color
    public var digitColor: Color
    public var enabled: Bool
    public var onComplete: ((String) -> Void)?

    @FocusState private var isFocused: Bool
    @State private var lastCompletedCode: String = ""

    public init(
        code: Binding<String>,
        length: Int = 6,
        boxBackgroundColor: Color = FinMoneyTheme.indCardSecondary,
        boxBorderColor: Color = FinMoneyTheme.indBorder,
        focusedBorderColor: Color = FinMoneyTheme.indBlue,
        filledBorderColor: Color = FinMoneyTheme.indBlue,
        digitColor: Color = FinMoneyTheme.indNavyHeader,
        enabled: Bool = true,
        onComplete: ((String) -> Void)? = nil
    ) {
        self._code = code
        self.length = length
        self.boxBackgroundColor = boxBackgroundColor
        self.boxBorderColor = boxBorderColor
        self.focusedBorderColor = focusedBorderColor
        self.filledBorderColor = filledBorderColor
        self.digitColor = digitColor
        self.enabled = enabled
        self.onComplete = onComplete
    }

    public var body: some View {
        let digits = Array(code.filter(\.isNumber).prefix(length))
        let sanitized = String(digits)

        ZStack {
            TextField("", text: $code)
                .focused($isFocused)
                .disabled(!enabled)
                #if os(iOS)
                .keyboardType(.numberPad)
                .textContentType(.oneTimeCode)
                #endif
                .opacity(0.015)
                .frame(maxWidth: .infinity, minHeight: 52)
                .onChange(of: code) { newValue in
                    let filtered = String(newValue.filter(\.isNumber).prefix(length))
                    if filtered != newValue {
                        code = filtered
                    }
                    if filtered.count < length {
                        lastCompletedCode = ""
                    } else if filtered.count == length && filtered != lastCompletedCode {
                        lastCompletedCode = filtered
                        onComplete?(filtered)
                    }
                }

            HStack(spacing: 8) {
                ForEach(0..<length, id: \.self) { index in
                    let hasDigit = index < digits.count
                    let isActive = isFocused && (index == digits.count || (digits.count == length && index == length - 1))
                    let strokeColor = hasDigit ? filledBorderColor : (isActive ? focusedBorderColor : boxBorderColor)

                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .fill(boxBackgroundColor)
                        .overlay(
                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .stroke(strokeColor, lineWidth: (hasDigit || isActive) ? 1.75 : 1.25)
                        )
                        .overlay(
                            Group {
                                if hasDigit {
                                    Text(String(digits[index]))
                                        .font(.system(size: 20, weight: .heavy))
                                        .foregroundColor(digitColor)
                                } else {
                                    Text("•")
                                        .font(.system(size: 18, weight: .bold))
                                        .foregroundColor(FinMoneyTheme.indTextMuted.opacity(0.45))
                                }
                            }
                        )
                        .frame(maxWidth: 54, minHeight: 52, maxHeight: 52)
                }
            }
            .contentShape(Rectangle())
            .onTapGesture {
                if enabled {
                    isFocused = true
                }
            }
        }
        .frame(maxWidth: 360)
        .onAppear {
            if enabled && sanitized.count < length {
                isFocused = true
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityLabel("6 digit OTP input boxes")
    }
}

