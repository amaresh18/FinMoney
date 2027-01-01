import SwiftUI
import FinMoneyShared

public enum AccountsAndP2pSubTab: String, CaseIterable, Identifiable {
    case banks = "Accounts"
    case cards = "Cards"
    case p2p = "P2P"

    public var id: String { rawValue }
}

private struct DrillDownKeyWrapper: Identifiable {
    let id: String
}

private enum DrillDownTxFilter: String, CaseIterable, Identifiable {
    case all = "All"
    case debits = "Debits"
    case credits = "Credits"

    var id: String { rawValue }
}

private enum ActiveInstrumentDrillDown {
    case bank(DetectedBankAccountSummary)
    case card(DetectedCardSummary)
    case p2p(DetectedP2pPersonSummary)
}

private let p2pAvatarGradients: [[Color]] = [
    [Color(hex: 0x059669), Color(hex: 0x0D9488)],
    [Color(hex: 0x2563EB), Color(hex: 0x4F46E5)],
    [Color(hex: 0x9333EA), Color(hex: 0xDB2777)],
    [Color(hex: 0xD97706), Color(hex: 0xEA580C)],
    [Color(hex: 0x0284C7), Color(hex: 0x0369A1)]
]

/// Native SwiftUI replica of Android's `AnalyticsAccountsAndP2pSection.kt`
/// featuring CRED-style colorful payment cards, bank logos, card network emblems, and P2P UPI badges.
public struct AnalyticsAccountsAndP2pSection: View {
    public let overview: AnalyticsAccountsAndP2pOverview
    public let currencySymbol: String
    public let isPrivacyVisible: Bool
    public let onReassignTransaction: ((InstrumentTxItem, TransactionInstrumentType, String, String) -> Void)?
    public let onSaveStartingBalance: ((TransactionInstrumentType, String, String, String, Double?) -> Void)?

    @State private var activeSubTab: AccountsAndP2pSubTab = .banks
    @State private var drillDownKey: DrillDownKeyWrapper?
    @State private var drillDownFilter: DrillDownTxFilter = .all
    @State private var reassignTarget: InstrumentTxItem?
    @State private var showEditStartSheet: Bool = false

    public init(
        overview: AnalyticsAccountsAndP2pOverview,
        currencySymbol: String,
        isPrivacyVisible: Bool,
        onReassignTransaction: ((InstrumentTxItem, TransactionInstrumentType, String, String) -> Void)? = nil,
        onSaveStartingBalance: ((TransactionInstrumentType, String, String, String, Double?) -> Void)? = nil
    ) {
        self.overview = overview
        self.currencySymbol = currencySymbol
        self.isPrivacyVisible = isPrivacyVisible
        self.onReassignTransaction = onReassignTransaction
        self.onSaveStartingBalance = onSaveStartingBalance
    }

    private func resolveDrillDown(for key: String) -> ActiveInstrumentDrillDown? {
        if key.hasPrefix("bank:") {
            let raw = String(key.dropFirst(5))
            return overview.bankAccounts.first(where: { $0.key == raw }).map { .bank($0) }
        }
        if key.hasPrefix("card:") {
            let raw = String(key.dropFirst(5))
            return overview.cards.first(where: { $0.key == raw }).map { .card($0) }
        }
        if key.hasPrefix("p2p:") {
            let raw = String(key.dropFirst(4))
            return overview.p2pTransfers.first(where: { $0.key == raw }).map { .p2p($0) }
        }
        return nil
    }

    public var body: some View {
        let totalEntities = overview.bankAccounts.count + overview.cards.count + overview.p2pTransfers.count
        return FinCard(padding: 16, cornerRadius: 20) {
            VStack(alignment: .leading, spacing: 12) {
                HStack(alignment: .center) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Accounts, Cards & P2P")
                            .font(.system(size: 16, weight: .heavy))
                            .foregroundColor(FinMoneyTheme.indNavyHeader)
                        Text("Auto-organized from your bank, card & UPI activity")
                            .font(.system(size: 11.5))
                            .foregroundColor(FinMoneyTheme.indTextSecondary)
                            .lineLimit(1)
                    }
                    Spacer(minLength: 8)
                    Text("\(totalEntities) found")
                        .font(.system(size: 11, weight: .heavy))
                        .foregroundColor(FinMoneyTheme.indNavyHeader)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 4)
                        .background(FinMoneyTheme.indBlueLight)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                }

                // Segmented switcher (48pt-class touch height)
                HStack(spacing: 4) {
                    ForEach(AccountsAndP2pSubTab.allCases) { tab in
                        let count: Int = {
                            switch tab {
                            case .banks: return overview.bankAccounts.count
                            case .cards: return overview.cards.count
                            case .p2p: return overview.p2pTransfers.count
                            }
                        }()
                        let selected = activeSubTab == tab
                        Button {
                            withAnimation(.easeInOut(duration: 0.18)) {
                                activeSubTab = tab
                            }
                        } label: {
                            Text("\(tab.rawValue) (\(count))")
                                .font(.system(size: 12, weight: selected ? .bold : .semibold))
                                .foregroundColor(selected ? .white : FinMoneyTheme.indTextSecondary)
                                .lineLimit(1)
                                .minimumScaleFactor(0.8)
                                .frame(maxWidth: .infinity, minHeight: 44)
                                .background(selected ? FinMoneyTheme.indNavyHeader : Color.clear)
                                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(4)
                .background(FinMoneyTheme.indCardSecondary)
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))

                switch activeSubTab {
                case .banks:
                    summaryMetricStrip(
                        leftLabel: "Credits",
                        leftValue: FinMoneyFormatter.currency(overview.totalAccountCredits, symbol: currencySymbol, visible: isPrivacyVisible),
                        leftColor: FinMoneyTheme.indGreenDark,
                        rightLabel: "Debits",
                        rightValue: FinMoneyFormatter.currency(overview.totalAccountDebits, symbol: currencySymbol, visible: isPrivacyVisible),
                        rightColor: FinMoneyTheme.indRed
                    )
                    if overview.bankAccounts.isEmpty {
                        emptyState("No bank accounts detected yet in this period.")
                    } else {
                        VStack(spacing: 10) {
                            ForEach(overview.bankAccounts) { account in
                                bankAccountRow(account)
                            }
                        }
                    }

                case .cards:
                    let creditCount = overview.cards.filter { $0.kind == .creditCard }.count
                    let debitCount = overview.cards.filter { $0.kind == .debitCard }.count
                    summaryMetricStrip(
                        leftLabel: "Card Spend",
                        leftValue: FinMoneyFormatter.currency(overview.totalCardSpend, symbol: currencySymbol, visible: isPrivacyVisible),
                        leftColor: FinMoneyTheme.indRed,
                        rightLabel: "Active Cards",
                        rightValue: "\(creditCount) Credit · \(debitCount) Debit",
                        rightColor: Color(hex: 0x7C3AED)
                    )
                    if overview.cards.isEmpty {
                        emptyState("No credit or debit card transactions detected yet.")
                    } else {
                        VStack(spacing: 12) {
                            ForEach(overview.cards) { card in
                                credStyleCard(card)
                            }
                        }
                    }

                case .p2p:
                    summaryMetricStrip(
                        leftLabel: "Sent to Peers",
                        leftValue: FinMoneyFormatter.currency(overview.totalP2pSent, symbol: currencySymbol, visible: isPrivacyVisible),
                        leftColor: FinMoneyTheme.indRed,
                        rightLabel: "Received",
                        rightValue: FinMoneyFormatter.currency(overview.totalP2pReceived, symbol: currencySymbol, visible: isPrivacyVisible),
                        rightColor: FinMoneyTheme.indGreenDark
                    )
                    if overview.p2pTransfers.isEmpty {
                        emptyState("No peer-to-peer UPI or person transfers detected yet.")
                    } else {
                        VStack(spacing: 8) {
                            ForEach(overview.p2pTransfers) { peer in
                                p2pPersonRow(peer)
                            }
                        }
                    }
                }
            }
        }
        .onAppear {
            if overview.cards.isEmpty == false && overview.bankAccounts.isEmpty {
                activeSubTab = .cards
            }
        }
        .sheet(item: $drillDownKey) { wrapper in
            if let active = resolveDrillDown(for: wrapper.id) {
                drillDownSheet(active)
            } else {
                NavigationStack {
                    emptyState("All transactions moved out of this record.")
                        .padding()
                        .navigationTitle("Updated")
                        .toolbar {
                            ToolbarItem(placement: .confirmationAction) {
                                Button("Done") { drillDownKey = nil }
                            }
                        }
                }
            }
        }
    }

    private func summaryMetricStrip(
        leftLabel: String,
        leftValue: String,
        leftColor: Color,
        rightLabel: String,
        rightValue: String,
        rightColor: Color
    ) -> some View {
        HStack {
            VStack(alignment: .leading, spacing: 2) {
                Text(leftLabel)
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundColor(FinMoneyTheme.indTextMuted)
                Text(leftValue)
                    .font(.system(size: 14, weight: .heavy))
                    .foregroundColor(leftColor)
                    .lineLimit(1)
                    .minimumScaleFactor(0.75)
            }
            Spacer(minLength: 10)
            VStack(alignment: .trailing, spacing: 2) {
                Text(rightLabel)
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundColor(FinMoneyTheme.indTextMuted)
                Text(rightValue)
                    .font(.system(size: 14, weight: .heavy))
                    .foregroundColor(rightColor)
                    .lineLimit(1)
                    .minimumScaleFactor(0.75)
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(FinMoneyTheme.indCardSecondary.opacity(0.72))
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(FinMoneyTheme.indBorder, lineWidth: 1))
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private func bankAccountRow(_ account: DetectedBankAccountSummary) -> some View {
        let palette = resolveBankVisualPalette(bankOrIssuer: account.bankName, isCreditCard: false)
        return Button {
            drillDownFilter = .all
            drillDownKey = DrillDownKeyWrapper(id: "bank:\(account.key)")
        } label: {
            HStack(spacing: 12) {
                RoundedRectangle(cornerRadius: 4)
                    .fill(LinearGradient(colors: palette.gradient, startPoint: .top, endPoint: .bottom))
                    .frame(width: 4, height: 42)

                ZStack {
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .fill(Color.white)
                        .shadow(color: .black.opacity(0.05), radius: 2, y: 1)
                    FinBrandLogoView(name: account.bankName, size: 38, cornerRadius: 10)
                }
                .frame(width: 44, height: 44)
                .overlay(RoundedRectangle(cornerRadius: 12).stroke(palette.accent.opacity(0.25), lineWidth: 1))

                VStack(alignment: .leading, spacing: 4) {
                    HStack(spacing: 6) {
                        Text(account.bankName)
                            .font(.system(size: 14, weight: .heavy))
                            .foregroundColor(FinMoneyTheme.indTextPrimary)
                            .lineLimit(1)
                        if !account.last4.isEmpty {
                            Text("••\(account.last4)")
                                .font(.system(size: 10, weight: .heavy, design: .monospaced))
                                .foregroundColor(palette.gradient.first ?? FinMoneyTheme.indNavyHeader)
                                .padding(.horizontal, 5)
                                .padding(.vertical, 1)
                                .background(palette.softBg)
                                .clipShape(RoundedRectangle(cornerRadius: 6))
                        }
                    }
                    HStack(spacing: 6) {
                        Text("\(account.txCount) txn\(account.txCount == 1 ? "" : "s")")
                            .font(.system(size: 11))
                            .foregroundColor(FinMoneyTheme.indTextSecondary)
                            .lineLimit(1)
                        if account.totalCredits > 0 {
                            Text("In +\(FinMoneyFormatter.currency(account.totalCredits, symbol: currencySymbol, visible: isPrivacyVisible))")
                                .font(.system(size: 10.5, weight: .bold))
                                .foregroundColor(FinMoneyTheme.indGreenDark)
                                .lineLimit(1)
                        }
                        if account.totalDebits > 0 {
                            Text("Out -\(FinMoneyFormatter.currency(account.totalDebits, symbol: currencySymbol, visible: isPrivacyVisible))")
                                .font(.system(size: 10.5, weight: .bold))
                                .foregroundColor(FinMoneyTheme.indRed)
                                .lineLimit(1)
                        }
                    }
                    if account.selfTransferVolume > 0 {
                        Text("Self \(FinMoneyFormatter.currency(account.selfTransferVolume, symbol: currencySymbol, visible: isPrivacyVisible))")
                            .font(.system(size: 10, weight: .semibold))
                            .foregroundColor(FinMoneyTheme.indTextMuted)
                            .lineLimit(1)
                    }
                    CompactStartEndStripView(
                        startLabel: "Start",
                        endLabel: "End",
                        startValue: account.startingBalance,
                        endValue: account.endingBalance,
                        currencySymbol: currencySymbol,
                        isPrivacyVisible: isPrivacyVisible,
                        isInferred: account.isStartingBalanceInferred,
                        isManual: account.isStartingBalanceManual,
                        reconciliationDiff: account.reconciliationDiff
                    )
                }

                Spacer(minLength: 6)

                VStack(alignment: .trailing, spacing: 2) {
                    if let bal = account.latestBalance {
                        Text("BALANCE")
                            .font(.system(size: 9, weight: .heavy))
                            .foregroundColor(FinMoneyTheme.indTextMuted)
                        Text(FinMoneyFormatter.currency(bal, symbol: currencySymbol, visible: isPrivacyVisible))
                            .font(.system(size: 13.5, weight: .heavy))
                            .foregroundColor(FinMoneyTheme.indNavyHeader)
                            .lineLimit(1)
                            .minimumScaleFactor(0.7)
                    } else if account.totalCredits > 0 && account.totalDebits > 0 {
                        Text("+\(FinMoneyFormatter.currency(account.totalCredits, symbol: currencySymbol, visible: isPrivacyVisible))")
                            .font(.system(size: 12.5, weight: .heavy))
                            .foregroundColor(FinMoneyTheme.indGreenDark)
                            .lineLimit(1)
                            .minimumScaleFactor(0.7)
                        Text("-\(FinMoneyFormatter.currency(account.totalDebits, symbol: currencySymbol, visible: isPrivacyVisible))")
                            .font(.system(size: 12.5, weight: .heavy))
                            .foregroundColor(FinMoneyTheme.indRed)
                            .lineLimit(1)
                            .minimumScaleFactor(0.7)
                    } else if account.totalCredits > 0 {
                        Text("CREDIT")
                            .font(.system(size: 9, weight: .heavy))
                            .foregroundColor(FinMoneyTheme.indGreenDark)
                        Text("+\(FinMoneyFormatter.currency(account.totalCredits, symbol: currencySymbol, visible: isPrivacyVisible))")
                            .font(.system(size: 13.5, weight: .heavy))
                            .foregroundColor(FinMoneyTheme.indGreenDark)
                            .lineLimit(1)
                            .minimumScaleFactor(0.7)
                    } else {
                        Text("DEBIT")
                            .font(.system(size: 9, weight: .heavy))
                            .foregroundColor(FinMoneyTheme.indRed)
                        Text(FinMoneyFormatter.currency(account.totalDebits, symbol: currencySymbol, visible: isPrivacyVisible))
                            .font(.system(size: 13.5, weight: .heavy))
                            .foregroundColor(FinMoneyTheme.indRed)
                            .lineLimit(1)
                            .minimumScaleFactor(0.7)
                    }
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 11)
            .background(
                LinearGradient(
                    colors: [palette.softBg.opacity(0.65), FinMoneyTheme.indSurface],
                    startPoint: .leading,
                    endPoint: .trailing
                )
            )
            .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.accent.opacity(0.25), lineWidth: 1))
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(.plain)
    }

    private func credStyleCard(_ card: DetectedCardSummary) -> some View {
        let isCredit = card.kind == .creditCard
        let palette = resolveBankVisualPalette(bankOrIssuer: card.issuerBank, isCreditCard: isCredit)
        return Button {
            drillDownFilter = .all
            drillDownKey = DrillDownKeyWrapper(id: "card:\(card.key)")
        } label: {
            ZStack {
                LinearGradient(
                    colors: palette.gradient,
                    startPoint: .topLeading,
                    endPoint: .bottomTrailing
                )

                // CRED-style radial highlight sheen
                GeometryReader { geo in
                    Circle()
                        .fill(
                            RadialGradient(
                                colors: [palette.accent.opacity(0.32), Color.white.opacity(0.08), .clear],
                                center: .center,
                                startRadius: 4,
                                endRadius: geo.size.width * 0.5
                            )
                        )
                        .frame(width: geo.size.width * 0.9, height: geo.size.width * 0.9)
                        .position(x: geo.size.width * 0.88, y: geo.size.height * 0.16)

                    Circle()
                        .stroke(Color.white.opacity(0.06), lineWidth: 14)
                        .frame(width: geo.size.width * 0.72, height: geo.size.width * 0.72)
                        .position(x: geo.size.width * 0.12, y: geo.size.height * 1.04)
                }

                VStack(alignment: .leading, spacing: 12) {
                    // Top Row: Authentic bank logo + issuer + card network logo
                    HStack(alignment: .center) {
                        HStack(spacing: 10) {
                            ZStack {
                                RoundedRectangle(cornerRadius: 10, style: .continuous)
                                    .fill(Color.white)
                                    .shadow(color: .black.opacity(0.16), radius: 3, y: 1)
                                FinBrandLogoView(name: card.issuerBank, size: 32, cornerRadius: 8)
                            }
                            .frame(width: 36, height: 36)

                            VStack(alignment: .leading, spacing: 2) {
                                Text(card.issuerBank)
                                    .font(.system(size: 14.5, weight: .heavy))
                                    .foregroundColor(.white)
                                    .lineLimit(1)
                                Text(isCredit ? "CREDIT CARD" : "DEBIT CARD")
                                    .font(.system(size: 9, weight: .heavy))
                                    .tracking(0.7)
                                    .foregroundColor(.white.opacity(0.94))
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 2)
                                    .background(Color.white.opacity(0.16))
                                    .clipShape(RoundedRectangle(cornerRadius: 6))
                            }
                        }
                        Spacer(minLength: 8)
                        CardNetworkLogoBadge(network: card.cardNetwork)
                    }

                    // Middle Row: Metallic EMV chip + masked digits
                    HStack(spacing: 12) {
                        EmvMetallicChipView()
                        Text(card.last4.isEmpty ? "••••  ••••  ••••  CARD" : "••••  ••••  ••••  \(card.last4)")
                            .font(.system(size: 14, weight: .bold, design: .monospaced))
                            .tracking(1.0)
                            .foregroundColor(.white.opacity(0.92))
                            .lineLimit(1)
                            .minimumScaleFactor(0.75)
                    }

                    // Bottom Glass Footer: Top merchants / refunds + Spend total
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(
                                card.topMerchants.isEmpty
                                    ? "\(card.txCount) transactions this period"
                                    : "\(card.txCount) txns · \(card.topMerchants.joined(separator: ", "))"
                            )
                            .font(.system(size: 11, weight: .medium))
                            .foregroundColor(.white.opacity(0.86))
                            .lineLimit(1)
                            if card.creditRefundAmount > 0.0 {
                                Text("+\(FinMoneyFormatter.currency(card.creditRefundAmount, symbol: currencySymbol, visible: isPrivacyVisible)) refund/credit")
                                    .font(.system(size: 10, weight: .bold))
                                    .foregroundColor(Color(hex: 0x6EE7B7))
                            }
                            CompactStartEndStripView(
                                startLabel: "Start",
                                endLabel: isCredit ? "Due" : "End",
                                startValue: card.startingBalance,
                                endValue: card.endingBalance,
                                currencySymbol: currencySymbol,
                                isPrivacyVisible: isPrivacyVisible,
                                isCreditCard: isCredit,
                                onDarkSurface: true
                            )
                        }
                        Spacer(minLength: 8)
                        VStack(alignment: .trailing, spacing: 1) {
                            Text("SPENT")
                                .font(.system(size: 9, weight: .bold))
                                .foregroundColor(.white.opacity(0.7))
                            Text(FinMoneyFormatter.currency(card.totalSpent, symbol: currencySymbol, visible: isPrivacyVisible))
                                .font(.system(size: 15, weight: .heavy))
                                .foregroundColor(.white)
                                .lineLimit(1)
                                .minimumScaleFactor(0.75)
                        }
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .background(Color.black.opacity(0.24))
                    .overlay(RoundedRectangle(cornerRadius: 12).stroke(Color.white.opacity(0.14), lineWidth: 1))
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 14)
            }
            .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 18).stroke(Color.white.opacity(0.18), lineWidth: 1))
            .shadow(color: palette.gradient.first?.opacity(0.32) ?? .black.opacity(0.18), radius: 8, y: 4)
        }
        .buttonStyle(.plain)
    }

    private func p2pPersonRow(_ person: DetectedP2pPersonSummary) -> some View {
        let initials = person.displayName
            .split(whereSeparator: { $0.isWhitespace })
            .prefix(2)
            .compactMap { $0.first }
            .map { String($0).uppercased() }
            .joined()
        let stableHash = person.displayName.utf8.reduce(0) { ($0 &* 31) &+ Int($1) }
        let idx = (stableHash == Int.min ? 0 : abs(stableHash)) % p2pAvatarGradients.count
        let upiAppBrand = resolveUpiAppBrandForHandle(person.upiHandle)
        let netPositive = person.netFlow >= 0.0

        return Button {
            drillDownFilter = .all
            drillDownKey = DrillDownKeyWrapper(id: "p2p:\(person.key)")
        } label: {
            HStack(spacing: 10) {
                ZStack(alignment: .bottomTrailing) {
                    Circle()
                        .fill(LinearGradient(colors: p2pAvatarGradients[idx], startPoint: .topLeading, endPoint: .bottomTrailing))
                        .frame(width: 40, height: 40)
                        .overlay(
                            Text(initials.isEmpty ? "P" : initials)
                                .font(.system(size: 13, weight: .heavy))
                                .foregroundColor(.white)
                        )
                    if let upiAppBrand {
                        FinBrandLogoView(name: upiAppBrand, size: 17, isCircular: true)
                            .overlay(Circle().stroke(Color.white, lineWidth: 1.5))
                            .offset(x: 2, y: 2)
                    }
                }
                .frame(width: 42, height: 42)

                VStack(alignment: .leading, spacing: 2) {
                    Text(person.displayName)
                        .font(.system(size: 14, weight: .bold))
                        .foregroundColor(FinMoneyTheme.indTextPrimary)
                        .lineLimit(1)
                    Text(person.upiHandle.isEmpty ? "\(person.txCount) transfers" : "\(person.upiHandle) · \(person.txCount) transfers")
                        .font(.system(size: 11.5))
                        .foregroundColor(FinMoneyTheme.indTextSecondary)
                        .lineLimit(1)
                    CompactStartEndStripView(
                        startLabel: "Start",
                        endLabel: "End",
                        startValue: person.startingBalance,
                        endValue: person.endingBalance,
                        currencySymbol: currencySymbol,
                        isPrivacyVisible: isPrivacyVisible,
                        isManual: person.isStartingBalanceManual
                    )
                }

                Spacer(minLength: 6)

                VStack(alignment: .trailing, spacing: 2) {
                    let prefix = (person.totalSent > 0 && person.totalReceived == 0) ? "Sent " : (person.totalSent == 0 ? "Rcvd " : "Net ")
                    let amountText: String = {
                        if person.totalSent > 0 && person.totalReceived > 0 {
                            let sign = netPositive ? "+" : "-"
                            return "\(sign)\(FinMoneyFormatter.currency(abs(person.netFlow), symbol: currencySymbol, visible: isPrivacyVisible))"
                        }
                        let amt = person.totalSent > 0 ? person.totalSent : person.totalReceived
                        return FinMoneyFormatter.currency(amt, symbol: currencySymbol, visible: isPrivacyVisible)
                    }()
                    Text("\(prefix)\(amountText)")
                        .font(.system(size: 13, weight: .heavy))
                        .foregroundColor(person.totalSent > 0 && !netPositive ? FinMoneyTheme.indRed : FinMoneyTheme.indGreenDark)
                        .lineLimit(1)
                        .minimumScaleFactor(0.75)
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 10)
            .background(FinMoneyTheme.indSurface)
            .overlay(RoundedRectangle(cornerRadius: 14).stroke(FinMoneyTheme.indBorder, lineWidth: 1))
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
        .buttonStyle(.plain)
    }

    private func drillDownSheet(_ active: ActiveInstrumentDrillDown) -> some View {
        let title: String
        let subtitle: String
        let logoName: String?
        let items: [InstrumentTxItem]
        let creditLabel: String
        let debitLabel: String
        let totalCredits: Double
        let totalDebits: Double
        let isPeer: Bool
        let isCreditCard: Bool
        let entityType: TransactionInstrumentType
        let entityKey: String
        let entityName: String
        let entityLast4: String
        let startingBalance: Double
        let endingBalance: Double
        let isInferredStart: Bool
        let isManualStart: Bool
        let latestAlertBalance: Double?
        let reconciliationDiff: Double?
        let startTitle: String
        let endTitle: String
        switch active {
        case .bank(let acc):
            title = acc.last4.isEmpty ? acc.bankName : "\(acc.bankName) · XX\(acc.last4)"
            subtitle = "Bank Account Activity (\(acc.txCount))"
            logoName = acc.bankName
            items = acc.transactions
            creditLabel = "Credits"
            debitLabel = "Debits"
            totalCredits = acc.totalCredits
            totalDebits = acc.totalDebits
            isPeer = false
            isCreditCard = false
            entityType = .bankAccount
            entityKey = acc.key
            entityName = acc.bankName
            entityLast4 = acc.last4
            startingBalance = acc.startingBalance
            endingBalance = acc.endingBalance
            isInferredStart = acc.isStartingBalanceInferred
            isManualStart = acc.isStartingBalanceManual
            latestAlertBalance = acc.latestBalance
            reconciliationDiff = acc.reconciliationDiff
            startTitle = "Starting Balance"
            endTitle = "Ending Balance"
        case .card(let card):
            title = card.last4.isEmpty ? card.issuerBank : "\(card.issuerBank) · XX\(card.last4)"
            subtitle = "\(card.kind.label) Activity (\(card.txCount))"
            logoName = card.issuerBank
            items = card.transactions
            creditLabel = "Refunds"
            debitLabel = "Spend"
            totalCredits = card.creditRefundAmount
            totalDebits = card.totalSpent
            isPeer = false
            isCreditCard = card.kind == .creditCard
            entityType = isCreditCard ? .creditCard : .debitCard
            entityKey = card.key
            entityName = card.issuerBank
            entityLast4 = card.last4
            startingBalance = card.startingBalance
            endingBalance = card.endingBalance
            isInferredStart = false
            isManualStart = card.isStartingBalanceManual
            latestAlertBalance = nil
            reconciliationDiff = nil
            startTitle = isCreditCard ? "Opening Due" : "Starting Balance"
            endTitle = isCreditCard ? "Closing Due" : "Ending Balance"
        case .p2p(let peer):
            title = peer.displayName
            subtitle = peer.upiHandle.isEmpty ? "Peer-to-Peer Transfers (\(peer.txCount))" : peer.upiHandle
            logoName = resolveUpiAppBrandForHandle(peer.upiHandle)
            items = peer.transactions
            creditLabel = "Received"
            debitLabel = "Sent"
            totalCredits = peer.totalReceived
            totalDebits = peer.totalSent
            isPeer = true
            isCreditCard = false
            entityType = .peerTransfer
            entityKey = peer.key
            entityName = peer.displayName
            entityLast4 = ""
            startingBalance = peer.startingBalance
            endingBalance = peer.endingBalance
            isInferredStart = false
            isManualStart = peer.isStartingBalanceManual
            latestAlertBalance = nil
            reconciliationDiff = nil
            startTitle = "Opening Balance"
            endTitle = "Ending Balance"
        }

        let creditCount = items.filter(\.isCredit).count
        let debitCount = items.filter { !$0.isCredit }.count
        let filteredItems: [InstrumentTxItem] = {
            switch drillDownFilter {
            case .all: return items
            case .debits: return items.filter { !$0.isCredit }
            case .credits: return items.filter(\.isCredit)
            }
        }()

        return NavigationStack {
            List {
                Section {
                    ReconciliationEquationCardView(
                        startTitle: startTitle,
                        endTitle: endTitle,
                        creditLabel: creditLabel,
                        debitLabel: debitLabel,
                        startingBalance: startingBalance,
                        totalCredits: totalCredits,
                        totalDebits: totalDebits,
                        endingBalance: endingBalance,
                        isCreditCard: isCreditCard,
                        isInferred: isInferredStart,
                        isManual: isManualStart,
                        latestAlertBalance: latestAlertBalance,
                        reconciliationDiff: reconciliationDiff,
                        currencySymbol: currencySymbol,
                        isPrivacyVisible: isPrivacyVisible,
                        onEditStartTap: onSaveStartingBalance != nil ? { showEditStartSheet = true } : nil,
                        onMatchAlertTap: (onSaveStartingBalance != nil && latestAlertBalance != nil) ? {
                            onSaveStartingBalance?(entityType, entityKey, entityName, entityLast4, nil)
                        } : nil
                    )
                    .listRowInsets(EdgeInsets(top: 6, leading: 10, bottom: 6, trailing: 10))

                    Picker("Filter", selection: $drillDownFilter) {
                        Text("All (\(items.count))").tag(DrillDownTxFilter.all)
                        Text("Debits (\(debitCount))").tag(DrillDownTxFilter.debits)
                        Text("Credits (\(creditCount))").tag(DrillDownTxFilter.credits)
                    }
                    .pickerStyle(.segmented)
                    .listRowInsets(EdgeInsets(top: 4, leading: 12, bottom: 6, trailing: 12))
                }

                if filteredItems.isEmpty {
                    Section {
                        emptyState(
                            drillDownFilter == .all
                                ? "No individual transactions recorded yet."
                                : (drillDownFilter == .debits
                                    ? "No debit transactions recorded yet."
                                    : "No credit or refund transactions recorded yet.")
                        )
                    }
                } else {
                    Section {
                        ForEach(filteredItems) { item in
                            let canReassign = onReassignTransaction != nil &&
                                (item.bankTxId != nil || item.debitId != nil || !(item.incomeId ?? "").isEmpty)
                            VStack(alignment: .leading, spacing: 6) {
                                HStack(spacing: 10) {
                                    Circle()
                                        .fill(item.isCredit ? FinMoneyTheme.indGreenLight : Color(hex: 0xFEE2E2))
                                        .frame(width: 28, height: 28)
                                        .overlay(
                                            Image(systemName: item.isCredit ? "arrow.down" : "arrow.up")
                                                .font(.system(size: 12, weight: .bold))
                                                .foregroundColor(item.isCredit ? FinMoneyTheme.indGreenDark : FinMoneyTheme.indRed)
                                        )
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(item.title)
                                            .font(.system(size: 14.5, weight: .bold))
                                            .foregroundColor(FinMoneyTheme.indTextPrimary)
                                            .lineLimit(1)
                                        Text("\(item.subtitle) · \(item.statusLabel)")
                                            .font(.system(size: 11.5))
                                            .foregroundColor(FinMoneyTheme.indTextSecondary)
                                            .lineLimit(1)
                                    }
                                    Spacer()
                                    Text("\(item.isCredit ? "+" : "-")\(FinMoneyFormatter.currency(item.amount, symbol: currencySymbol, visible: isPrivacyVisible))")
                                        .font(.system(size: 14, weight: .heavy))
                                        .foregroundColor(item.isCredit ? FinMoneyTheme.indGreenDark : FinMoneyTheme.indRed)
                                }

                                if canReassign {
                                    HStack {
                                        Spacer()
                                        TransactionInstrumentLogoChip(
                                            instrument: ResolvedTransactionInstrument(
                                                type: item.instrumentType,
                                                name: item.instrumentName,
                                                last4: item.instrumentLast4
                                            )
                                        ) {
                                            reassignTarget = item
                                        }
                                    }
                                }
                            }
                            .padding(.vertical, 2)
                        }
                    }
                }
            }
            .navigationTitle(title)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    HStack(spacing: 8) {
                        if isPeer {
                            InstrumentMiniLogoView(type: .peerTransfer, name: title, size: 26)
                        } else if let logoName {
                            FinBrandLogoView(name: logoName, size: 26, cornerRadius: 7)
                        }
                        Text(subtitle)
                            .font(.system(size: 11.5, weight: .semibold))
                            .foregroundColor(FinMoneyTheme.indTextSecondary)
                            .lineLimit(1)
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { drillDownKey = nil }
                }
            }
            .sheet(isPresented: $showEditStartSheet) {
                let suggested = latestAlertBalance.map { $0 - totalCredits + totalDebits }
                EditStartingBalanceSheet(
                    entityTitle: title,
                    balanceLabel: startTitle,
                    currentStartingBalance: startingBalance,
                    autoSuggestedStart: suggested,
                    isManualOverride: isManualStart,
                    currencySymbol: currencySymbol,
                    allowNegative: isPeer || !isCreditCard,
                    onSave: { newStart in
                        onSaveStartingBalance?(entityType, entityKey, entityName, entityLast4, newStart)
                    },
                    onDismiss: { showEditStartSheet = false }
                )
            }
            .sheet(item: $reassignTarget) { target in
                ReassignInstrumentSheet(
                    txTitle: target.title,
                    txAmountText: FinMoneyFormatter.currency(target.amount, symbol: currencySymbol, visible: isPrivacyVisible),
                    isCredit: target.isCredit,
                    initialInstrument: ResolvedTransactionInstrument(
                        type: target.instrumentType,
                        name: target.instrumentName,
                        last4: target.instrumentLast4
                    ),
                    overview: overview,
                    onConfirm: { type, name, last4 in
                        onReassignTransaction?(target, type, name, last4)
                        reassignTarget = nil
                    },
                    onDismiss: { reassignTarget = nil }
                )
            }
        }
    }

    private func accountSubtitle(_ account: DetectedBankAccountSummary) -> String {
        var parts = ["\(account.txCount) txns"]
        if account.totalDebits > 0 {
            parts.append("Out \(FinMoneyFormatter.currency(account.totalDebits, symbol: currencySymbol, visible: isPrivacyVisible))")
        }
        if account.totalCredits > 0 {
            parts.append("In \(FinMoneyFormatter.currency(account.totalCredits, symbol: currencySymbol, visible: isPrivacyVisible))")
        }
        if account.selfTransferVolume > 0 {
            parts.append("Self \(FinMoneyFormatter.currency(account.selfTransferVolume, symbol: currencySymbol, visible: isPrivacyVisible))")
        }
        return parts.joined(separator: " · ")
    }

    private func emptyState(_ message: String) -> some View {
        Text(message)
            .font(.system(size: 13))
            .foregroundColor(FinMoneyTheme.indTextSecondary)
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity)
            .padding(.horizontal, 16)
            .padding(.vertical, 20)
            .background(FinMoneyTheme.indCardSecondary.opacity(0.55))
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}
