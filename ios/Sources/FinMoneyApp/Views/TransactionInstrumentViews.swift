import SwiftUI
import FinMoneyShared

private let instrumentPeerGradients: [[Color]] = [
    [Color(hex: 0x059669), Color(hex: 0x0D9488)],
    [Color(hex: 0x2563EB), Color(hex: 0x4F46E5)],
    [Color(hex: 0x9333EA), Color(hex: 0xDB2777)],
    [Color(hex: 0xD97706), Color(hex: 0xEA580C)],
    [Color(hex: 0x0284C7), Color(hex: 0x0369A1)]
]

public func instrumentAccentColors(_ type: TransactionInstrumentType) -> (bg: Color, fg: Color) {
    switch type {
    case .bankAccount: return (Color(hex: 0xEAF2FF), Color(hex: 0x0F4C81))
    case .creditCard: return (Color(hex: 0xF3E8FF), Color(hex: 0x6B21A8))
    case .debitCard: return (Color(hex: 0xE0F2FE), Color(hex: 0x0369A1))
    case .peerTransfer: return (Color(hex: 0xECFDF5), Color(hex: 0x047857))
    }
}

public func instrumentSystemImage(_ type: TransactionInstrumentType) -> String {
    switch type {
    case .bankAccount: return "building.columns.fill"
    case .creditCard: return "creditcard.fill"
    case .debitCard: return "banknote.fill"
    case .peerTransfer: return "person.fill"
    }
}

public struct InstrumentMiniLogoView: View {
    public let type: TransactionInstrumentType
    public let name: String
    public let size: CGFloat

    public init(type: TransactionInstrumentType, name: String, size: CGFloat = 18) {
        self.type = type
        self.name = name
        self.size = size
    }

    public var body: some View {
        if type == .peerTransfer {
            let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
            let label = trimmed.isEmpty ? "P" : trimmed
            let initials = label
                .split(whereSeparator: { $0.isWhitespace })
                .prefix(2)
                .compactMap { $0.first }
                .map { String($0).uppercased() }
                .joined()
            let hashVal = label.utf8.reduce(0) { ($0 &* 31) &+ Int($1) }
            let idx = (hashVal == Int.min ? 0 : abs(hashVal)) % instrumentPeerGradients.count

            Circle()
                .fill(LinearGradient(colors: instrumentPeerGradients[idx], startPoint: .topLeading, endPoint: .bottomTrailing))
                .frame(width: size, height: size)
                .overlay(
                    Text(initials.isEmpty ? "P" : initials)
                        .font(.system(size: size * 0.44, weight: .heavy))
                        .foregroundColor(.white)
                )
        } else {
            FinBrandLogoView(
                name: name.isEmpty ? type.label : name,
                size: size,
                isCircular: true
            )
        }
    }
}

/// Interactive logo badge shown on every individual transaction row across Dashboard,
/// Pending Alerts, Accounts, and Analytics. Tapping opens `ReassignInstrumentSheet`.
public struct TransactionInstrumentLogoChip: View {
    public let instrument: ResolvedTransactionInstrument
    public let onTap: (() -> Void)?

    public init(instrument: ResolvedTransactionInstrument, onTap: (() -> Void)? = nil) {
        self.instrument = instrument
        self.onTap = onTap
    }

    public var body: some View {
        let colors = instrumentAccentColors(instrument.type)
        let pill = HStack(spacing: 5) {
            InstrumentMiniLogoView(
                type: instrument.type,
                name: instrument.name,
                size: 16
            )
            Text(instrument.displayLabel)
                .font(.system(size: 10.5, weight: .bold))
                .foregroundColor(colors.fg)
                .lineLimit(1)
            if onTap != nil {
                Image(systemName: "arrow.left.arrow.right")
                    .font(.system(size: 9.5, weight: .bold))
                    .foregroundColor(colors.fg.opacity(0.75))
            }
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 4)
        .background(colors.bg)
        .overlay(Capsule().stroke(colors.fg.opacity(0.24), lineWidth: 0.8))
        .clipShape(Capsule())

        if let onTap {
            Button(action: onTap) {
                pill
                    .padding(.vertical, 4)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .frame(minHeight: 36)
            .accessibilityLabel("Change payment source: \(instrument.displayLabel)")
        } else {
            pill
        }
    }
}

private struct QuickInstrumentChoice: Identifiable {
    let type: TransactionInstrumentType
    let name: String
    let last4: String
    var id: String { "\(type.rawValue)|\(name)|\(last4)" }
}

/// Native SwiftUI modal sheet letting users reclassify any Debit, Credit, or Bank Alert
/// transaction as Bank Account, Credit Card, Debit Card, or Peer-to-Peer (P2P).
public struct ReassignInstrumentSheet: View {
    public let txTitle: String
    public let txAmountText: String
    public let isCredit: Bool
    public let initialInstrument: ResolvedTransactionInstrument
    public let overview: AnalyticsAccountsAndP2pOverview
    public let onConfirm: (TransactionInstrumentType, String, String) -> Void
    public let onDismiss: () -> Void

    @State private var selectedType: TransactionInstrumentType
    @State private var nameInput: String
    @State private var last4Input: String

    public init(
        txTitle: String,
        txAmountText: String,
        isCredit: Bool,
        initialInstrument: ResolvedTransactionInstrument,
        overview: AnalyticsAccountsAndP2pOverview,
        onConfirm: @escaping (TransactionInstrumentType, String, String) -> Void,
        onDismiss: @escaping () -> Void
    ) {
        self.txTitle = txTitle
        self.txAmountText = txAmountText
        self.isCredit = isCredit
        self.initialInstrument = initialInstrument
        self.overview = overview
        self.onConfirm = onConfirm
        self.onDismiss = onDismiss

        _selectedType = State(initialValue: initialInstrument.type)
        let rawName = initialInstrument.name
        let isGeneric = ["bank", "credit card", "debit card", "peer"].contains(rawName.lowercased())
        _nameInput = State(initialValue: isGeneric ? "" : rawName)
        _last4Input = State(initialValue: initialInstrument.last4)
    }

    private var quickOptions: [QuickInstrumentChoice] {
        switch selectedType {
        case .bankAccount:
            return overview.bankAccounts.map {
                QuickInstrumentChoice(type: .bankAccount, name: $0.bankName, last4: $0.last4)
            }
        case .creditCard:
            return overview.cards
                .filter { $0.kind == .creditCard }
                .map { QuickInstrumentChoice(type: .creditCard, name: $0.issuerBank, last4: $0.last4) }
        case .debitCard:
            return overview.cards
                .filter { $0.kind == .debitCard }
                .map { QuickInstrumentChoice(type: .debitCard, name: $0.issuerBank, last4: $0.last4) }
        case .peerTransfer:
            return overview.p2pTransfers.map {
                QuickInstrumentChoice(type: .peerTransfer, name: $0.displayName, last4: "")
            }
        }
    }

    public var body: some View {
        NavigationStack {
            Form {
                Section {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(txTitle)
                            .font(.system(size: 15, weight: .bold))
                            .foregroundColor(FinMoneyTheme.indTextPrimary)
                            .lineLimit(2)
                        Text("\(isCredit ? "+" : "-")\(txAmountText)")
                            .font(.system(size: 14, weight: .heavy))
                            .foregroundColor(isCredit ? FinMoneyTheme.indGreenDark : FinMoneyTheme.indRed)
                    }
                }

                Section("Select Type") {
                    LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 8) {
                        ForEach(TransactionInstrumentType.allCases) { type in
                            let selected = selectedType == type
                            let colors = instrumentAccentColors(type)
                            Button {
                                selectedType = type
                            } label: {
                                HStack(spacing: 7) {
                                    Image(systemName: instrumentSystemImage(type))
                                        .font(.system(size: 14, weight: .semibold))
                                    Text(type.label)
                                        .font(.system(size: 12.5, weight: .bold))
                                        .lineLimit(1)
                                }
                                .foregroundColor(selected ? .white : colors.fg)
                                .frame(maxWidth: .infinity, minHeight: 46)
                                .background(selected ? colors.fg : colors.bg)
                                .overlay(RoundedRectangle(cornerRadius: 12).stroke(colors.fg.opacity(selected ? 1.0 : 0.25), lineWidth: 1))
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.vertical, 4)
                }

                if !quickOptions.isEmpty {
                    Section("Quick Select Existing") {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                ForEach(quickOptions) { opt in
                                    let isPicked = nameInput.caseInsensitiveCompare(opt.name) == .orderedSame && last4Input == opt.last4
                                    let colors = instrumentAccentColors(opt.type)
                                    Button {
                                        nameInput = opt.name
                                        last4Input = opt.last4
                                    } label: {
                                        HStack(spacing: 6) {
                                            InstrumentMiniLogoView(type: opt.type, name: opt.name, size: 22)
                                            Text(opt.last4.isEmpty ? opt.name : "\(opt.name) ••\(opt.last4)")
                                                .font(.system(size: 12, weight: .bold))
                                                .foregroundColor(isPicked ? .white : colors.fg)
                                                .lineLimit(1)
                                        }
                                        .padding(.horizontal, 10)
                                        .padding(.vertical, 8)
                                        .background(isPicked ? colors.fg : colors.bg)
                                        .overlay(RoundedRectangle(cornerRadius: 12).stroke(colors.fg.opacity(0.28), lineWidth: 1))
                                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                            .padding(.vertical, 4)
                        }
                    }
                }

                Section("Details") {
                    TextField(
                        selectedType == .peerTransfer
                            ? "Person / Peer Name"
                            : (selectedType == .bankAccount ? "Bank Name (e.g. HDFC Bank)" : "Issuing Bank (e.g. ICICI Bank)"),
                        text: $nameInput
                    )

                    if selectedType != .peerTransfer {
                        TextField("Last 4 Digits (Optional)", text: Binding(
                            get: { last4Input },
                            set: { last4Input = String($0.filter(\.isNumber).prefix(4)) }
                        ))
                        #if os(iOS)
                        .keyboardType(.numberPad)
                        #endif
                    }
                }
            }
            .navigationTitle("Change Payment Source")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { onDismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        let trimmed = nameInput.trimmingCharacters(in: .whitespacesAndNewlines)
                        let finalName = trimmed.isEmpty
                            ? (selectedType == .peerTransfer ? txTitle : selectedType.label)
                            : trimmed
                        onConfirm(selectedType, finalName, last4Input)
                    }
                    .fontWeight(.bold)
                }
            }
        }
    }
}

public func instrumentFilterLabel(_ type: TransactionInstrumentType) -> String {
    switch type {
    case .bankAccount: return "Accounts"
    case .creditCard: return "Credit card"
    case .debitCard: return "Debit card"
    case .peerTransfer: return "P2P"
    }
}

/// Reusable horizontal filter strip allowing users to filter transactions by
/// Bank Accounts, Credit Cards, Debit Cards, or Peer-to-Peer (P2P) transfers.
public struct InstrumentTypeFilterBar: View {
    public let selectedType: TransactionInstrumentType?
    public let counts: [TransactionInstrumentType: Int]
    public let onSelectType: (TransactionInstrumentType?) -> Void

    public init(
        selectedType: TransactionInstrumentType?,
        counts: [TransactionInstrumentType: Int],
        onSelectType: @escaping (TransactionInstrumentType?) -> Void
    ) {
        self.selectedType = selectedType
        self.counts = counts
        self.onSelectType = onSelectType
    }

    public var body: some View {
        let totalCount = counts.values.reduce(0, +)
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                let allSelected = selectedType == nil
                Button {
                    onSelectType(nil)
                } label: {
                    Text("All (\(totalCount))")
                        .font(.system(size: 11.5, weight: allSelected ? .bold : .semibold))
                        .foregroundColor(allSelected ? .white : FinMoneyTheme.indTextPrimary)
                        .lineLimit(1)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 7)
                        .background(allSelected ? FinMoneyTheme.indNavyHeader : FinMoneyTheme.indBackground)
                        .clipShape(Capsule())
                        .overlay(Capsule().stroke(allSelected ? FinMoneyTheme.indNavyHeader : FinMoneyTheme.indBorder, lineWidth: 1))
                }
                .buttonStyle(.plain)
                .frame(minHeight: 44)

                ForEach(TransactionInstrumentType.allCases) { type in
                    let isSelected = selectedType == type
                    let colors = instrumentAccentColors(type)
                    let count = counts[type] ?? 0
                    Button {
                        onSelectType(isSelected ? nil : type)
                    } label: {
                        HStack(spacing: 4) {
                            Image(systemName: instrumentSystemImage(type))
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundColor(isSelected ? .white : colors.fg)
                            Text("\(instrumentFilterLabel(type)) (\(count))")
                                .font(.system(size: 11.5, weight: isSelected ? .bold : .semibold))
                                .foregroundColor(isSelected ? .white : FinMoneyTheme.indTextPrimary)
                                .lineLimit(1)
                        }
                        .padding(.horizontal, 10)
                        .padding(.vertical, 7)
                        .background(isSelected ? colors.fg : FinMoneyTheme.indBackground)
                        .clipShape(Capsule())
                        .overlay(Capsule().stroke(isSelected ? colors.fg : colors.fg.opacity(0.28), lineWidth: 1))
                    }
                    .buttonStyle(.plain)
                    .frame(minHeight: 44)
                }
            }
            .padding(.horizontal, 2)
        }
    }
}

