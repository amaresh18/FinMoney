import SwiftUI
import FinMoneyShared

enum ReconciliationColors {
    static let emeraldBg = Color(hex: 0xECFDF5)
    static let emeraldText = Color(hex: 0x047857)
    static let roseBg = Color(hex: 0xFEF2F2)
    static let roseText = Color(hex: 0xDC2626)
    static let amberBg = Color(hex: 0xFFFBEB)
    static let amberBorder = Color(hex: 0xFCD34D)
    static let amberText = Color(hex: 0xB45309)
    static let slateBg = Color(hex: 0xF1F5F9)
    static let slateBorder = Color(hex: 0xCBD5E1)
    static let accentBlue = Color(hex: 0x2563EB)

    static func signedCurrency(_ amount: Double, symbol: String, visible: Bool) -> String {
        guard visible else { return "\(symbol)••••" }
        let prefix = amount < -0.005 ? "-" : ""
        return "\(prefix)\(FinMoneyFormatter.currency(abs(amount), symbol: symbol, visible: true))"
    }

    static func unsignedCurrency(_ amount: Double, symbol: String, visible: Bool) -> String {
        guard visible else { return "\(symbol)••••" }
        return FinMoneyFormatter.currency(abs(amount), symbol: symbol, visible: true)
    }
}

struct CompactStartEndStripView: View {
    let startLabel: String
    let endLabel: String
    let startValue: Double
    let endValue: Double
    let currencySymbol: String
    let isPrivacyVisible: Bool
    var isCreditCard: Bool = false
    var isInferred: Bool = false
    var isManual: Bool = false
    var reconciliationDiff: Double? = nil
    var onDarkSurface: Bool = false

    var body: some View {
        let endHealthy = isCreditCard ? endValue <= 0.5 : endValue >= -0.01
        let startColor = onDarkSurface ? Color.white.opacity(0.85) : FinMoneyTheme.indTextSecondary
        let endColor: Color = {
            if onDarkSurface { return endHealthy ? Color(hex: 0x6EE7B7) : Color(hex: 0xFDE68A) }
            return endHealthy ? ReconciliationColors.emeraldText : ReconciliationColors.roseText
        }()
        let hasDiff = (reconciliationDiff.map { abs($0) > 0.5 }) ?? false
        let isMatched = reconciliationDiff != nil && !hasDiff

        HStack(spacing: 4) {
            Text("\(startLabel) \(ReconciliationColors.signedCurrency(startValue, symbol: currencySymbol, visible: isPrivacyVisible))")
                .font(.system(size: 10, weight: .semibold))
                .foregroundColor(startColor)
                .lineLimit(1)
            Text("→")
                .font(.system(size: 10))
                .foregroundColor(onDarkSurface ? Color.white.opacity(0.6) : FinMoneyTheme.indTextMuted)
            Text("\(endLabel) \(ReconciliationColors.signedCurrency(endValue, symbol: currencySymbol, visible: isPrivacyVisible))")
                .font(.system(size: 10, weight: .heavy))
                .foregroundColor(endColor)
                .lineLimit(1)

            if !onDarkSurface {
                if isMatched {
                    badge("✓", fg: ReconciliationColors.emeraldText, bg: ReconciliationColors.emeraldBg)
                } else if hasDiff {
                    badge("Diff", fg: ReconciliationColors.amberText, bg: ReconciliationColors.amberBg)
                } else if isManual {
                    badge("Edited", fg: FinMoneyTheme.indNavyHeader, bg: ReconciliationColors.slateBg)
                } else if isInferred {
                    badge("Auto", fg: ReconciliationColors.accentBlue, bg: ReconciliationColors.accentBlue.opacity(0.12))
                }
            }
        }
    }

    private func badge(_ text: String, fg: Color, bg: Color) -> some View {
        Text(text)
            .font(.system(size: 8.5, weight: .heavy))
            .foregroundColor(fg)
            .padding(.horizontal, 4)
            .padding(.vertical, 1)
            .background(bg)
            .clipShape(RoundedRectangle(cornerRadius: 4, style: .continuous))
    }
}

struct ReconciliationEquationCardView: View {
    let startTitle: String
    let endTitle: String
    let creditLabel: String
    let debitLabel: String
    let startingBalance: Double
    let totalCredits: Double
    let totalDebits: Double
    let endingBalance: Double
    let isCreditCard: Bool
    let isInferred: Bool
    let isManual: Bool
    let latestAlertBalance: Double?
    let reconciliationDiff: Double?
    let currencySymbol: String
    let isPrivacyVisible: Bool
    let onEditStartTap: (() -> Void)?
    let onMatchAlertTap: (() -> Void)?

    var body: some View {
        let endHealthy = isCreditCard ? endingBalance <= 0.5 : endingBalance >= -0.01
        let endBg = endHealthy ? ReconciliationColors.emeraldBg : ReconciliationColors.roseBg
        let endColor = endHealthy ? ReconciliationColors.emeraldText : ReconciliationColors.roseText
        let hasDiff = (reconciliationDiff.map { abs($0) > 0.5 }) ?? false
        let isMatched = reconciliationDiff != nil && !hasDiff

        VStack(spacing: 8) {
            HStack(spacing: 8) {
                Button {
                    onEditStartTap?()
                } label: {
                    VStack(alignment: .leading, spacing: 3) {
                        HStack(spacing: 4) {
                            Text(startTitle)
                                .font(.system(size: 10, weight: .bold))
                                .foregroundColor(FinMoneyTheme.indTextSecondary)
                                .lineLimit(1)
                            if isManual || isInferred {
                                Text(isManual ? "Edited" : "Auto")
                                    .font(.system(size: 8.5, weight: .heavy))
                                    .foregroundColor(isManual ? FinMoneyTheme.indNavyHeader : ReconciliationColors.accentBlue)
                                    .padding(.horizontal, 4)
                                    .padding(.vertical, 1)
                                    .background(isManual ? FinMoneyTheme.indNavyHeader.opacity(0.12) : ReconciliationColors.accentBlue.opacity(0.14))
                                    .clipShape(RoundedRectangle(cornerRadius: 4, style: .continuous))
                            }
                            if onEditStartTap != nil {
                                Image(systemName: "pencil")
                                    .font(.system(size: 10, weight: .bold))
                                    .foregroundColor(FinMoneyTheme.indNavyHeader)
                            }
                        }
                        Text(ReconciliationColors.signedCurrency(startingBalance, symbol: currencySymbol, visible: isPrivacyVisible))
                            .font(.system(size: 15, weight: .heavy))
                            .foregroundColor(FinMoneyTheme.indNavyHeader)
                            .lineLimit(1)
                            .minimumScaleFactor(0.75)
                    }
                    .padding(.horizontal, 10)
                    .padding(.vertical, 9)
                    .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
                    .background(ReconciliationColors.slateBg)
                    .overlay(RoundedRectangle(cornerRadius: 12).stroke(ReconciliationColors.slateBorder, lineWidth: 1))
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .buttonStyle(.plain)
                .disabled(onEditStartTap == nil)

                VStack(alignment: .leading, spacing: 3) {
                    Text("= \(endTitle)")
                        .font(.system(size: 10, weight: .bold))
                        .foregroundColor(endColor)
                        .lineLimit(1)
                    Text(ReconciliationColors.signedCurrency(endingBalance, symbol: currencySymbol, visible: isPrivacyVisible))
                        .font(.system(size: 15, weight: .heavy))
                        .foregroundColor(endColor)
                        .lineLimit(1)
                        .minimumScaleFactor(0.75)
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 9)
                .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
                .background(endBg)
                .overlay(RoundedRectangle(cornerRadius: 12).stroke(endColor.opacity(0.35), lineWidth: 1.2))
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            }

            HStack(spacing: 8) {
                HStack {
                    Text(isCreditCard ? "- \(creditLabel)" : "+ \(creditLabel)")
                        .font(.system(size: 10, weight: .bold))
                        .foregroundColor(ReconciliationColors.emeraldText)
                        .lineLimit(1)
                    Spacer(minLength: 4)
                    Text(ReconciliationColors.unsignedCurrency(totalCredits, symbol: currencySymbol, visible: isPrivacyVisible))
                        .font(.system(size: 12, weight: .heavy))
                        .foregroundColor(ReconciliationColors.emeraldText)
                        .lineLimit(1)
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 7)
                .frame(maxWidth: .infinity)
                .background(ReconciliationColors.emeraldBg)
                .overlay(RoundedRectangle(cornerRadius: 10).stroke(ReconciliationColors.emeraldText.opacity(0.22), lineWidth: 1))
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

                HStack {
                    Text(isCreditCard ? "+ \(debitLabel)" : "- \(debitLabel)")
                        .font(.system(size: 10, weight: .bold))
                        .foregroundColor(ReconciliationColors.roseText)
                        .lineLimit(1)
                    Spacer(minLength: 4)
                    Text(ReconciliationColors.unsignedCurrency(totalDebits, symbol: currencySymbol, visible: isPrivacyVisible))
                        .font(.system(size: 12, weight: .heavy))
                        .foregroundColor(ReconciliationColors.roseText)
                        .lineLimit(1)
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 7)
                .frame(maxWidth: .infinity)
                .background(ReconciliationColors.roseBg)
                .overlay(RoundedRectangle(cornerRadius: 10).stroke(ReconciliationColors.roseText.opacity(0.22), lineWidth: 1))
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
            }

            if let alertBal = latestAlertBalance, let diff = reconciliationDiff {
                HStack(spacing: 6) {
                    Image(systemName: isMatched ? "checkmark.circle.fill" : "exclamationmark.triangle.fill")
                        .font(.system(size: 13))
                        .foregroundColor(isMatched ? ReconciliationColors.emeraldText : ReconciliationColors.amberText)
                    Text(
                        isMatched
                            ? "Matched alert balance \(ReconciliationColors.unsignedCurrency(alertBal, symbol: currencySymbol, visible: isPrivacyVisible))"
                            : "Diff \(ReconciliationColors.signedCurrency(diff, symbol: currencySymbol, visible: isPrivacyVisible)) vs alert \(ReconciliationColors.unsignedCurrency(alertBal, symbol: currencySymbol, visible: isPrivacyVisible))"
                    )
                    .font(.system(size: 11, weight: .bold))
                    .foregroundColor(isMatched ? ReconciliationColors.emeraldText : ReconciliationColors.amberText)
                    .lineLimit(2)
                    Spacer(minLength: 4)
                    if hasDiff, let onMatchAlertTap {
                        Button("Match") {
                            onMatchAlertTap()
                        }
                        .font(.system(size: 11.5, weight: .heavy))
                        .foregroundColor(ReconciliationColors.amberText)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 6)
                    }
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 7)
                .background(isMatched ? ReconciliationColors.emeraldBg : ReconciliationColors.amberBg)
                .overlay(
                    RoundedRectangle(cornerRadius: 10)
                        .stroke(isMatched ? ReconciliationColors.emeraldText.opacity(0.3) : ReconciliationColors.amberBorder, lineWidth: 1)
                )
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
            }
        }
        .padding(10)
        .background(FinMoneyTheme.indSurface)
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(FinMoneyTheme.indBorder, lineWidth: 1))
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }
}

struct EditStartingBalanceSheet: View {
    let entityTitle: String
    let balanceLabel: String
    let currentStartingBalance: Double
    let autoSuggestedStart: Double?
    let isManualOverride: Bool
    let currencySymbol: String
    let allowNegative: Bool
    let onSave: (Double?) -> Void
    let onDismiss: () -> Void

    @State private var inputText: String = ""

    private var parsedValue: Double? {
        let cleaned = inputText.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: "")
        return Double(cleaned)
    }

    private var isValid: Bool {
        guard let v = parsedValue else { return false }
        return allowNegative || v >= 0.0
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text(entityTitle)
                        .font(.system(size: 15, weight: .bold))
                        .foregroundColor(FinMoneyTheme.indNavyHeader)
                    HStack {
                        Text(currencySymbol)
                            .font(.system(size: 17, weight: .bold))
                            .foregroundColor(FinMoneyTheme.indTextSecondary)
                        TextField("0", text: $inputText)
                            .keyboardType(allowNegative ? .numbersAndPunctuation : .decimalPad)
                            .font(.system(size: 17, weight: .bold))
                    }
                    if allowNegative {
                        Text("Use a negative value if you owed money at period start.")
                            .font(.system(size: 11.5))
                            .foregroundColor(FinMoneyTheme.indTextSecondary)
                    }
                } header: {
                    Text(balanceLabel)
                }

                if let autoSuggestedStart {
                    Section {
                        Button {
                            onSave(nil)
                            onDismiss()
                        } label: {
                            Label(
                                "Auto from alert (\(ReconciliationColors.signedCurrency(autoSuggestedStart, symbol: currencySymbol, visible: true)))",
                                systemImage: "sparkles"
                            )
                            .font(.system(size: 14, weight: .bold))
                            .foregroundColor(ReconciliationColors.accentBlue)
                        }
                    }
                } else if isManualOverride {
                    Section {
                        Button {
                            onSave(nil)
                            onDismiss()
                        } label: {
                            Text("Reset to \(currencySymbol)0")
                                .font(.system(size: 14, weight: .semibold))
                                .foregroundColor(FinMoneyTheme.indTextSecondary)
                        }
                    }
                }
            }
            .navigationTitle("Edit \(balanceLabel)")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { onDismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        if isValid, let val = parsedValue {
                            onSave(val)
                            onDismiss()
                        }
                    }
                    .disabled(!isValid)
                }
            }
            .onAppear {
                if currentStartingBalance == 0.0 {
                    inputText = "0"
                } else if currentStartingBalance.truncatingRemainder(dividingBy: 1.0) == 0.0 {
                    inputText = String(Int64(currentStartingBalance))
                } else {
                    inputText = String(format: "%.2f", currentStartingBalance)
                }
            }
        }
    }
}
