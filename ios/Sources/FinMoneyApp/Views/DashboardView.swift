import SwiftUI
import FinMoneyShared

/// 1:1 SwiftUI replica of Android's `DashboardScreen.kt` including bounded right-side
/// `AutoSizeAmountText` so huge currency values never squeeze category titles vertically.
public struct DashboardView: View {
    @EnvironmentObject private var viewModel: FinMoneyViewModel
    @State private var expandedCategories: Set<String> = []
    @State private var ledgerTab: Int = 0 // 0 = Debits, 1 = Credits
    @State private var reassignDebitTarget: DebitItem?
    @State private var reassignIncomeTarget: IncomeSource?
    private let filters = ["All", "Unpaid", "Paid"]

    public init() {}

    public var body: some View {
        ScrollView {
            AdaptiveScreenContainer {
                VStack(alignment: .leading, spacing: 14) {
                    heroSummaryCard
                    ledgerTabPicker

                    if ledgerTab == 0 {
                        filterStrip
                        viewModeToggle

                        if viewModel.isGroupedByCategory {
                            groupedCategoryList
                        } else {
                            flatTransactionsList
                        }
                    } else {
                        creditsList
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
            }
        }
        .background(FinMoneyTheme.indBackground)
        .sheet(item: $reassignDebitTarget) { target in
            let linkedBankTx = viewModel.findLinkedBankTx(forNotes: target.notes)
            let initial = AnalyticsAccountIntelligenceEngine.resolveInstrumentForDebit(target, linkedBankTx: linkedBankTx)
            let overview = AnalyticsAccountIntelligenceEngine.analyze(
                bankTransactions: viewModel.allBankTransactions,
                periodDebits: viewModel.debits,
                incomeSources: viewModel.incomeSources,
                bankBalances: viewModel.bankBalances,
                month: viewModel.currentMonth,
                year: viewModel.currentYear
            )
            ReassignInstrumentSheet(
                txTitle: target.displayTitle,
                txAmountText: FinMoneyFormatter.currency(target.amount, symbol: viewModel.currencySymbol, visible: viewModel.isPrivacyVisible),
                isCredit: false,
                initialInstrument: initial,
                overview: overview,
                onConfirm: { type, name, last4 in
                    viewModel.reassignDebitInstrument(target, type: type, name: name, last4: last4)
                    reassignDebitTarget = nil
                },
                onDismiss: { reassignDebitTarget = nil }
            )
        }
        .sheet(item: $reassignIncomeTarget) { target in
            let linkedBankTx = viewModel.findLinkedBankTx(forNotes: target.id)
            let initial = AnalyticsAccountIntelligenceEngine.resolveInstrumentForIncome(target, linkedBankTx: linkedBankTx)
            let overview = AnalyticsAccountIntelligenceEngine.analyze(
                bankTransactions: viewModel.allBankTransactions,
                periodDebits: viewModel.debits,
                incomeSources: viewModel.incomeSources,
                bankBalances: viewModel.bankBalances,
                month: viewModel.currentMonth,
                year: viewModel.currentYear
            )
            ReassignInstrumentSheet(
                txTitle: target.title.isEmpty ? target.name : target.title,
                txAmountText: FinMoneyFormatter.currency(target.amount, symbol: viewModel.currencySymbol, visible: viewModel.isPrivacyVisible),
                isCredit: true,
                initialInstrument: initial,
                overview: overview,
                onConfirm: { type, name, last4 in
                    viewModel.reassignIncomeInstrument(target, type: type, name: name, last4: last4)
                    reassignIncomeTarget = nil
                },
                onDismiss: { reassignIncomeTarget = nil }
            )
        }
    }

    private var ledgerTabPicker: some View {
        HStack(spacing: 0) {
            toggleButton(
                title: "Debits (\(viewModel.debits.count))",
                icon: "arrow.up.right.circle",
                active: ledgerTab == 0
            ) {
                ledgerTab = 0
            }
            toggleButton(
                title: "Credits (\(viewModel.incomeSources.count))",
                icon: "arrow.down.left.circle",
                active: ledgerTab == 1
            ) {
                ledgerTab = 1
            }
        }
        .padding(4)
        .background(FinMoneyTheme.indSurface)
        .clipShape(RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(FinMoneyTheme.indBorder, lineWidth: 1))
    }

    private var heroSummaryCard: some View {
        let metrics = viewModel.budgetMetrics
        return VStack(alignment: .leading, spacing: 14) {
            HStack {
                Text("Net Flexible Balance")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundColor(.white.opacity(0.85))
                Spacer()
                Button {
                    viewModel.isPrivacyVisible.toggle()
                } label: {
                    Image(systemName: viewModel.isPrivacyVisible ? "eye" : "eye.slash")
                        .foregroundColor(.white)
                        .frame(width: 44, height: 44)
                }
                .accessibilityLabel("Toggle balance visibility")
            }

            AutoSizeAmountText(
                text: FinMoneyFormatter.currency(metrics.flexibleCash, symbol: viewModel.currencySymbol, visible: viewModel.isPrivacyVisible),
                color: .white,
                baseSize: 30,
                minScaleFactor: 0.55,
                weight: .heavy,
                alignment: .leading
            )

            HStack(spacing: 10) {
                summaryPill(
                    title: "Income",
                    amount: FinMoneyFormatter.currency(metrics.totalIncome, symbol: viewModel.currencySymbol, visible: viewModel.isPrivacyVisible),
                    accent: Color(hex: 0x1CC96C)
                )
                summaryPill(
                    title: "Expenses",
                    amount: FinMoneyFormatter.currency(metrics.totalDebits, symbol: viewModel.currencySymbol, visible: viewModel.isPrivacyVisible),
                    accent: Color(hex: 0xF95D38)
                )
            }
        }
        .padding(18)
        .background(FinMoneyTheme.emeraldHeroGradient)
        .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
    }

    private func summaryPill(title: String, amount: String, accent: Color) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title)
                .font(.system(size: 11, weight: .medium))
                .foregroundColor(.white.opacity(0.8))
            AutoSizeAmountText(
                text: amount,
                color: accent,
                baseSize: 15,
                minScaleFactor: 0.65,
                weight: .bold,
                alignment: .leading
            )
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color.white.opacity(0.12))
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private var filterStrip: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Account / Card / P2P")
                .font(.system(size: 12, weight: .semibold))
                .foregroundColor(FinMoneyTheme.indTextMuted)
            InstrumentTypeFilterBar(
                selectedType: viewModel.selectedInstrumentFilter,
                counts: viewModel.debitInstrumentCounts
            ) { selected in
                viewModel.selectedInstrumentFilter = selected
            }

            Text("Filters")
                .font(.system(size: 12, weight: .semibold))
                .foregroundColor(FinMoneyTheme.indTextMuted)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(filters, id: \.self) { filter in
                        FinFilterChip(
                            title: filter,
                            selected: viewModel.selectedFilter == filter
                        ) {
                            viewModel.selectedFilter = filter
                        }
                    }
                    if viewModel.selectedFilter != "All" || viewModel.selectedInstrumentFilter != nil {
                        FinFilterChip(title: "Clear", selected: false) {
                            viewModel.selectedFilter = "All"
                            viewModel.selectedInstrumentFilter = nil
                        }
                    }
                }
            }
        }
    }

    private var viewModeToggle: some View {
        HStack(spacing: 0) {
            toggleButton(title: "Group by", icon: "square.grid.2x2", active: viewModel.isGroupedByCategory) {
                viewModel.isGroupedByCategory = true
            }
            toggleButton(title: "List view", icon: "list.bullet", active: !viewModel.isGroupedByCategory) {
                viewModel.isGroupedByCategory = false
            }
        }
        .padding(4)
        .background(FinMoneyTheme.indSurface)
        .clipShape(RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(FinMoneyTheme.indBorder, lineWidth: 1))
    }

    private func toggleButton(title: String, icon: String, active: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Image(systemName: icon)
                Text(title)
                    .lineLimit(1)
            }
            .font(.system(size: 13, weight: .bold))
            .foregroundColor(active ? .white : FinMoneyTheme.indTextSecondary)
            .frame(maxWidth: .infinity, minHeight: 44)
            .background(active ? FinMoneyTheme.indBlue : .clear)
            .clipShape(RoundedRectangle(cornerRadius: 10))
        }
        .buttonStyle(.plain)
    }

    private var groupedCategoryList: some View {
        VStack(spacing: 10) {
            if viewModel.categorySummaries.isEmpty {
                FinEmptyStateCard(message: "No expenses recorded for this month yet. Tap + to add one.")
            } else {
                ForEach(viewModel.categorySummaries) { summary in
                    categoryGroupCard(summary)
                }
            }
        }
    }

    private func categoryGroupCard(_ summary: CategorySummary) -> some View {
        let isExpanded = expandedCategories.contains(summary.id)
        return FinCard {
            VStack(spacing: 8) {
                FinBoundedAmountRow(maxTrailingFraction: 0.42, minTrailingWidth: 96) {
                    HStack(spacing: 10) {
                        FinIconBadge(
                            systemImage: "doc.text",
                            foreground: FinMoneyTheme.indNavyHeader,
                            background: FinMoneyTheme.indCardSecondary,
                            size: 40
                        )

                        VStack(alignment: .leading, spacing: 2) {
                            Text(summary.categoryName)
                                .font(.system(size: 15.5, weight: .bold))
                                .foregroundColor(FinMoneyTheme.indTextPrimary)
                                .lineLimit(1)
                                .truncationMode(.tail)
                            Text("\(summary.itemCount) items • \(summary.paidCount) paid • \(Int(summary.percentage.rounded()))% of outflow")
                                .font(.system(size: 11.5))
                                .foregroundColor(FinMoneyTheme.indTextSecondary)
                                .lineLimit(2)
                        }
                    }
                } trailing: {
                    HStack(spacing: 4) {
                        VStack(alignment: .trailing, spacing: 2) {
                            AutoSizeAmountText(
                                text: FinMoneyFormatter.currency(summary.totalAmount, symbol: viewModel.currencySymbol, visible: viewModel.isPrivacyVisible),
                                color: FinMoneyTheme.indRed,
                                baseSize: 15.5,
                                minScaleFactor: 0.60,
                                weight: .bold
                            )
                            Text(summary.yetToPayAmount <= 0 ? "All Paid ✓" : "Due \(FinMoneyFormatter.currency(summary.yetToPayAmount, symbol: viewModel.currencySymbol, visible: viewModel.isPrivacyVisible))")
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundColor(summary.yetToPayAmount <= 0 ? FinMoneyTheme.indGreenDark : FinMoneyTheme.indAmber)
                                .lineLimit(1)
                        }

                        Button {
                            if isExpanded { expandedCategories.remove(summary.id) } else { expandedCategories.insert(summary.id) }
                        } label: {
                            Image(systemName: isExpanded ? "chevron.up" : "chevron.down")
                                .foregroundColor(FinMoneyTheme.indTextMuted)
                                .frame(width: 32, height: 44)
                        }
                    }
                }

                if isExpanded {
                    Divider()
                    ForEach(viewModel.filteredDebits.filter { ($0.category.isEmpty ? "General" : $0.category) == summary.categoryKey }) { item in
                        transactionRow(item)
                    }
                }
            }
        }
    }

    private var flatTransactionsList: some View {
        VStack(spacing: 10) {
            if viewModel.filteredDebits.isEmpty {
                FinEmptyStateCard(message: "No matching transactions. Tap + to add an entry.")
            } else {
                ForEach(viewModel.filteredDebits) { item in
                    FinCard {
                        transactionRow(item)
                    }
                }
            }
        }
    }

    private var creditsList: some View {
        VStack(alignment: .leading, spacing: 10) {
            if !viewModel.incomeSources.isEmpty {
                VStack(alignment: .leading, spacing: 6) {
                    Text("Account / Card / P2P")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundColor(FinMoneyTheme.indTextMuted)
                    InstrumentTypeFilterBar(
                        selectedType: viewModel.selectedCreditInstrumentFilter,
                        counts: viewModel.creditInstrumentCounts
                    ) { selected in
                        viewModel.selectedCreditInstrumentFilter = selected
                    }
                }
            }

            if viewModel.filteredCredits.isEmpty {
                if !viewModel.incomeSources.isEmpty && viewModel.selectedCreditInstrumentFilter != nil {
                    FinEmptyStateCard(message: "No income entries match this payment type filter.")
                } else {
                    FinEmptyStateCard(message: "No credits or income entries yet. Tap + to add one.")
                }
            } else {
                ForEach(viewModel.filteredCredits) { item in
                    FinCard {
                        incomeRow(item)
                    }
                }
            }
        }
    }

    private func incomeRow(_ item: IncomeSource) -> some View {
        let linkedBankTx = viewModel.findLinkedBankTx(forNotes: item.id)
        let resolvedInstrument = AnalyticsAccountIntelligenceEngine.resolveInstrumentForIncome(item, linkedBankTx: linkedBankTx)
        let displayTitle = item.title.isEmpty ? (item.name.isEmpty ? item.category : item.name) : item.title

        return VStack(alignment: .leading, spacing: 6) {
            FinBoundedAmountRow(maxTrailingFraction: 0.42, minTrailingWidth: 90) {
                Button {
                    viewModel.editingDebit = nil
                    viewModel.editingIncome = item
                    viewModel.showCommonEntry = true
                } label: {
                    HStack(spacing: 10) {
                        FinBrandLogoView(name: displayTitle, size: 32, cornerRadius: 9)
                        VStack(alignment: .leading, spacing: 2) {
                            HStack(spacing: 4) {
                                Text(displayTitle)
                                    .font(.system(size: 14.5, weight: .bold))
                                    .foregroundColor(FinMoneyTheme.indTextPrimary)
                                    .lineLimit(1)
                                Image(systemName: "pencil")
                                    .font(.system(size: 10, weight: .semibold))
                                    .foregroundColor(FinMoneyTheme.indTextMuted)
                            }
                            Text(AdaptiveLearningEngine.displayNameForExpenseCategory(item.category))
                                .font(.system(size: 11.5))
                                .foregroundColor(FinMoneyTheme.indTextSecondary)
                                .lineLimit(1)
                        }
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Edit \(displayTitle)")
            } trailing: {
                VStack(alignment: .trailing, spacing: 4) {
                    AutoSizeAmountText(
                        text: "+\(FinMoneyFormatter.currency(item.amount, symbol: viewModel.currencySymbol, visible: viewModel.isPrivacyVisible))",
                        color: FinMoneyTheme.indGreenDark,
                        baseSize: 15,
                        minScaleFactor: 0.62,
                        weight: .heavy
                    )
                    Button {
                        viewModel.toggleIncomeReceived(item)
                    } label: {
                        FinStatusPill(
                            label: item.isReceived ? "CREDITED" : "PENDING",
                            tone: item.isReceived ? .success : .pending
                        )
                    }
                }
            }

            HStack {
                TransactionInstrumentLogoChip(instrument: resolvedInstrument) {
                    reassignIncomeTarget = item
                }
                Spacer()
            }
        }
    }

    private func transactionRow(_ item: DebitItem) -> some View {
        let linkedBankTx = viewModel.findLinkedBankTx(forNotes: item.notes)
        let resolvedInstrument = AnalyticsAccountIntelligenceEngine.resolveInstrumentForDebit(item, linkedBankTx: linkedBankTx)

        return VStack(alignment: .leading, spacing: 6) {
            FinBoundedAmountRow(maxTrailingFraction: 0.42, minTrailingWidth: 90) {
                Button {
                    viewModel.editingIncome = nil
                    viewModel.editingDebit = item
                    viewModel.showCommonEntry = true
                } label: {
                    HStack(spacing: 10) {
                        FinBrandLogoView(name: item.displayTitle, size: 32, cornerRadius: 9)
                        VStack(alignment: .leading, spacing: 2) {
                            HStack(spacing: 4) {
                                Text(item.displayTitle)
                                    .font(.system(size: 14.5, weight: .bold))
                                    .foregroundColor(FinMoneyTheme.indTextPrimary)
                                    .lineLimit(1)
                                Image(systemName: "pencil")
                                    .font(.system(size: 10, weight: .semibold))
                                    .foregroundColor(FinMoneyTheme.indTextMuted)
                            }
                            Text("\(AdaptiveLearningEngine.displayNameForExpenseCategory(item.category)) • Day \(item.dueDateDay)")
                                .font(.system(size: 11.5))
                                .foregroundColor(FinMoneyTheme.indTextSecondary)
                                .lineLimit(1)
                        }
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Edit \(item.displayTitle)")
            } trailing: {
                VStack(alignment: .trailing, spacing: 4) {
                    AutoSizeAmountText(
                        text: FinMoneyFormatter.currency(item.amount, symbol: viewModel.currencySymbol, visible: viewModel.isPrivacyVisible),
                        color: FinMoneyTheme.indRed,
                        baseSize: 15,
                        minScaleFactor: 0.62,
                        weight: .heavy
                    )
                    Button {
                        viewModel.toggleDebitPaid(item)
                    } label: {
                        FinStatusPill(
                            label: item.isPaid ? "PAID" : "PENDING",
                            tone: item.isPaid ? .success : .pending
                        )
                    }
                }
            }

            HStack {
                TransactionInstrumentLogoChip(instrument: resolvedInstrument) {
                    reassignDebitTarget = item
                }
                Spacer()
            }
        }
    }
}
