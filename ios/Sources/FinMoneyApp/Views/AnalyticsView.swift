import SwiftUI
import FinMoneyShared

/// SwiftUI replica of Android's `AnalyticsScreen.kt` powered by shared `CalculateBudgetHealth`
/// and `AnalyticsAccountIntelligenceEngine`.
public struct AnalyticsView: View {
    @EnvironmentObject private var viewModel: FinMoneyViewModel
    @State private var selectedSection: String = "All"
    private let sections = ["All", "Accounts", "Overview", "Categories"]

    public init() {}

    public var body: some View {
        let metrics = viewModel.budgetMetrics
        let accountsOverview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions: viewModel.allBankTransactions,
            periodDebits: viewModel.debits,
            incomeSources: viewModel.incomeSources,
            bankBalances: viewModel.bankBalances,
            month: viewModel.currentMonth,
            year: viewModel.currentYear
        )
        return ScrollView {
            AdaptiveScreenContainer {
                VStack(alignment: .leading, spacing: 14) {
                    Text("Analytics & Budget Health")
                        .font(.system(size: 20, weight: .heavy))
                        .foregroundColor(FinMoneyTheme.indNavyHeader)

                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(sections, id: \.self) { section in
                                FinFilterChip(title: section, selected: selectedSection == section) {
                                    selectedSection = section
                                }
                            }
                        }
                    }

                    if selectedSection == "All" || selectedSection == "Accounts" {
                        AnalyticsAccountsAndP2pSection(
                            overview: accountsOverview,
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

                    if selectedSection == "All" || selectedSection == "Overview" {
                        HStack(spacing: 12) {
                            metricCard(
                                title: "Safe Daily Spend",
                                value: FinMoneyFormatter.currency(metrics.dailySafeSpend, symbol: viewModel.currencySymbol, visible: viewModel.isPrivacyVisible),
                                subtitle: "\(metrics.daysRemainingInMonth) days left",
                                tint: FinMoneyTheme.indGreenDark
                            )
                            metricCard(
                                title: "Savings Rate",
                                value: String(format: "%.1f%%", metrics.savingsRatePercent),
                                subtitle: "Of monthly income",
                                tint: FinMoneyTheme.indBlue
                            )
                        }
                    }

                    if selectedSection == "All" || selectedSection == "Categories" {
                        FinCard(padding: 16, cornerRadius: 18) {
                            VStack(alignment: .leading, spacing: 12) {
                                Text("Category Breakdown")
                                    .font(.system(size: 16, weight: .bold))
                                    .foregroundColor(FinMoneyTheme.indNavyHeader)

                                if viewModel.categorySummaries.isEmpty {
                                    Text("Add expenses to see your breakdown.")
                                        .font(.system(size: 14))
                                        .foregroundColor(FinMoneyTheme.indTextSecondary)
                                } else {
                                    ForEach(viewModel.categorySummaries) { summary in
                                        VStack(alignment: .leading, spacing: 6) {
                                            HStack {
                                                Text(summary.categoryName)
                                                    .font(.system(size: 14, weight: .semibold))
                                                    .foregroundColor(FinMoneyTheme.indTextPrimary)
                                                    .lineLimit(1)
                                                Spacer(minLength: 8)
                                                AutoSizeAmountText(
                                                    text: FinMoneyFormatter.currency(summary.totalAmount, symbol: viewModel.currencySymbol, visible: viewModel.isPrivacyVisible),
                                                    color: FinMoneyTheme.indNavyHeader,
                                                    baseSize: 14,
                                                    minScaleFactor: 0.65,
                                                    weight: .bold
                                                )
                                            }
                                            GeometryReader { geo in
                                                ZStack(alignment: .leading) {
                                                    Capsule().fill(FinMoneyTheme.indCardSecondary)
                                                    Capsule()
                                                        .fill(FinMoneyTheme.indGreen)
                                                        .frame(width: max(4, geo.size.width * CGFloat(min(1, max(0, summary.percentage / 100.0)))))
                                                }
                                            }
                                            .frame(height: 8)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                .padding(16)
            }
        }
        .background(FinMoneyTheme.indBackground)
    }

    private func metricCard(title: String, value: String, subtitle: String, tint: Color) -> some View {
        FinCard(padding: 14) {
            VStack(alignment: .leading, spacing: 6) {
                Text(title)
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundColor(FinMoneyTheme.indTextSecondary)
                    .lineLimit(1)
                AutoSizeAmountText(
                    text: value,
                    color: tint,
                    baseSize: 20,
                    minScaleFactor: 0.6,
                    weight: .heavy,
                    alignment: .leading
                )
                Text(subtitle)
                    .font(.system(size: 11))
                    .foregroundColor(FinMoneyTheme.indTextMuted)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}
