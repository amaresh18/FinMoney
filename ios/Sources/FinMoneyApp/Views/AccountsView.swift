import SwiftUI
import FinMoneyShared

/// Native SwiftUI 1:1 replica of Android's `AccountsScreen.kt`, accessible from the
/// bottom footer menu. Displays every Bank Account, Credit/Debit Card, and Peer
/// with both Credit and Debit transactions and inline source reassignment.
public struct AccountsView: View {
    @EnvironmentObject private var viewModel: FinMoneyViewModel

    public init() {}

    public var body: some View {
        let overview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions: viewModel.allBankTransactions,
            periodDebits: viewModel.debits,
            incomeSources: viewModel.incomeSources,
            bankBalances: viewModel.bankBalances,
            month: viewModel.currentMonth,
            year: viewModel.currentYear
        )

        ScrollView {
            AdaptiveScreenContainer {
                VStack(alignment: .leading, spacing: 14) {
                    heroHeader(overview)

                    AnalyticsAccountsAndP2pSection(
                        overview: overview,
                        currencySymbol: viewModel.currencySymbol,
                        isPrivacyVisible: viewModel.isPrivacyVisible,
                        onReassignTransaction: { item, type, name, last4 in
                            viewModel.reassignInstrumentTxItem(item, type: type, name: name, last4: last4)
                        },
                        onSaveStartingBalance: { type, key, name, last4, start in
                            viewModel.saveEntityStartingBalance(type: type, entityKey: key, entityName: name, last4: last4, startingBalance: start)
                        }
                    )
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
            }
        }
        .background(FinMoneyTheme.indBackground)
    }

    private func heroHeader(_ overview: AnalyticsAccountsAndP2pOverview) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 8) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Accounts, Cards & P2P")
                        .font(.system(size: 20, weight: .heavy))
                        .foregroundColor(.white)
                    Text("Tap any record to view credits, debits & change source")
                        .font(.system(size: 11.5))
                        .foregroundColor(.white.opacity(0.8))
                        .lineLimit(1)
                }
                Spacer()
                Button {
                    Task { await viewModel.runAiCleanupForExistingData() }
                } label: {
                    HStack(spacing: 5) {
                        if viewModel.isAiCleanupRunning {
                            ProgressView()
                                .tint(.white)
                                .scaleEffect(0.75)
                        } else {
                            Image(systemName: "sparkles")
                                .font(.system(size: 12, weight: .bold))
                                .foregroundColor(Color(hex: 0x6EE7B7))
                        }
                        Text(viewModel.isAiCleanupRunning ? "Cleaning..." : "AI Clean")
                            .font(.system(size: 11.5, weight: .bold))
                            .foregroundColor(.white)
                            .lineLimit(1)
                    }
                    .padding(.horizontal, 11)
                    .padding(.vertical, 8)
                    .background(Color.white.opacity(0.16))
                    .overlay(Capsule().stroke(Color.white.opacity(0.28), lineWidth: 1))
                    .clipShape(Capsule())
                    .frame(minHeight: 44)
                }
                .disabled(viewModel.isAiCleanupRunning)
                .accessibilityLabel("AI clean existing transactions")
            }

            HStack {
                Button {
                    shiftMonth(by: -1)
                } label: {
                    Image(systemName: "chevron.left")
                        .font(.system(size: 15, weight: .bold))
                        .foregroundColor(.white)
                        .frame(width: 44, height: 40)
                }
                .accessibilityLabel("Previous month")

                Spacer()

                Text(viewModel.monthTitle)
                    .font(.system(size: 15, weight: .bold))
                    .foregroundColor(.white)

                Spacer()

                Button {
                    shiftMonth(by: 1)
                } label: {
                    Image(systemName: "chevron.right")
                        .font(.system(size: 15, weight: .bold))
                        .foregroundColor(.white)
                        .frame(width: 44, height: 40)
                }
                .accessibilityLabel("Next month")
            }
            .padding(.horizontal, 4)
            .background(Color.white.opacity(0.12))
            .overlay(RoundedRectangle(cornerRadius: 12).stroke(Color.white.opacity(0.18), lineWidth: 1))
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

            HStack(spacing: 8) {
                heroMiniTile(
                    icon: "building.columns.fill",
                    label: "Accounts (\(overview.bankAccounts.count))",
                    top: "+\(FinMoneyFormatter.currency(overview.totalAccountCredits, symbol: viewModel.currencySymbol, visible: viewModel.isPrivacyVisible))",
                    bottom: "-\(FinMoneyFormatter.currency(overview.totalAccountDebits, symbol: viewModel.currencySymbol, visible: viewModel.isPrivacyVisible))",
                    topColor: Color(hex: 0x6EE7B7),
                    bottomColor: Color(hex: 0xFCA5A5)
                )
                heroMiniTile(
                    icon: "creditcard.fill",
                    label: "Cards (\(overview.cards.count))",
                    top: FinMoneyFormatter.currency(overview.totalCardSpend, symbol: viewModel.currencySymbol, visible: viewModel.isPrivacyVisible),
                    bottom: "Spend",
                    topColor: .white,
                    bottomColor: .white.opacity(0.74)
                )
                heroMiniTile(
                    icon: "person.2.fill",
                    label: "P2P (\(overview.p2pTransfers.count))",
                    top: "+\(FinMoneyFormatter.currency(overview.totalP2pReceived, symbol: viewModel.currencySymbol, visible: viewModel.isPrivacyVisible))",
                    bottom: "-\(FinMoneyFormatter.currency(overview.totalP2pSent, symbol: viewModel.currencySymbol, visible: viewModel.isPrivacyVisible))",
                    topColor: Color(hex: 0x6EE7B7),
                    bottomColor: Color(hex: 0xFCA5A5)
                )
            }
        }
        .padding(16)
        .background(FinMoneyTheme.midnightHeroGradient)
        .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
    }

    private func heroMiniTile(
        icon: String,
        label: String,
        top: String,
        bottom: String,
        topColor: Color,
        bottomColor: Color
    ) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            HStack(spacing: 4) {
                Image(systemName: icon)
                    .font(.system(size: 10))
                    .foregroundColor(.white.opacity(0.85))
                Text(label)
                    .font(.system(size: 9.5, weight: .semibold))
                    .foregroundColor(.white.opacity(0.82))
                    .lineLimit(1)
            }
            Text(top)
                .font(.system(size: 12, weight: .heavy))
                .foregroundColor(topColor)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
            Text(bottom)
                .font(.system(size: 10.5, weight: .bold))
                .foregroundColor(bottomColor)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
        }
        .padding(9)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color.white.opacity(0.11))
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(Color.white.opacity(0.16), lineWidth: 1))
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private func shiftMonth(by delta: Int) {
        var comps = DateComponents()
        comps.year = viewModel.currentYear
        comps.month = viewModel.currentMonth
        comps.day = 1
        guard let current = Calendar.current.date(from: comps),
              let next = Calendar.current.date(byAdding: .month, value: delta, to: current) else { return }
        viewModel.currentMonth = Calendar.current.component(.month, from: next)
        viewModel.currentYear = Calendar.current.component(.year, from: next)
    }
}
