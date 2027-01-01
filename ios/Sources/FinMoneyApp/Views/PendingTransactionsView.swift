import SwiftUI
import FinMoneyShared

/// SwiftUI replica of Android's `PendingTransactionsScreen.kt`, featuring
/// privacy-safe on-device SLM SMS/Alert parsing, bank logos, inline category/title editing
/// (which feeds self-learning immediately), and non-blocking approvals.
public struct PendingTransactionsView: View {
    @EnvironmentObject private var viewModel: FinMoneyViewModel
    @State private var smsInput: String = ""
    @State private var senderInput: String = ""
    @State private var editingTx: BankTransactionRecord? = nil
    @State private var reassignTxTarget: BankTransactionRecord? = nil
    @State private var selectedInstrumentFilter: TransactionInstrumentType? = nil
    @State private var editMerchantDraft: String = ""
    @State private var editCategoryDraft: String = "GENERAL"

    private let editableCategories: [String] = [
        "GENERAL", "GROCERIES", "OUTSIDE_FOOD", "DINING", "MILK",
        "ELECTRICITY", "INTERNET", "RECHARGE", "FUEL", "TRANSPORT",
        "TRAVEL", "SHOPPING", "OTT", "SUBSCRIPTION", "PHARMACY",
        "HOSPITAL", "INSURANCE", "EMI", "RENT", "MAINTENANCE",
        "INVESTMENT", "SELF_TRANSFER", "PEER_TRANSFER", "SALARY", "REFUND"
    ]

    public init() {}

    public var body: some View {
        VStack(spacing: 0) {
            FinTopBar(title: "Notifications & Approvals") {
                viewModel.showPendingTransactions = false
            }

            ScrollView {
                AdaptiveScreenContainer {
                    VStack(spacing: 12) {
                        FinCard {
                            VStack(alignment: .leading, spacing: 8) {
                                Text("On-Device Smart SMS / Alert Parser")
                                    .font(.system(size: 14, weight: .bold))
                                    .foregroundColor(FinMoneyTheme.indTextPrimary)
                                Text("Runs 100% offline on-device, learns from every edit, and filters out OTPs, promos, and bill reminders.")
                                    .font(.system(size: 12))
                                    .foregroundColor(FinMoneyTheme.indTextSecondary)
                                TextField("Sender (e.g. HDFC Bank, PhonePe)", text: $senderInput)
                                    .textFieldStyle(.roundedBorder)
                                    .font(.system(size: 13))
                                TextField("Paste bank SMS or UPI alert...", text: $smsInput, axis: .vertical)
                                    .textFieldStyle(.roundedBorder)
                                    .lineLimit(2...4)
                                    .font(.system(size: 13))
                                FinPrimaryButton(title: "Parse with On-Device AI") {
                                    let text = smsInput
                                    let sender = senderInput
                                    Task {
                                        await viewModel.parseAndAddIncomingMessage(text, sender: sender)
                                        smsInput = ""
                                    }
                                }
                                if let feedback = viewModel.lastMessageParseFeedback {
                                    Text(feedback)
                                        .font(.system(size: 12, weight: .medium))
                                        .foregroundColor(FinMoneyTheme.indBlue)
                                }
                            }
                        }

                        if !viewModel.pendingBankTransactions.isEmpty {
                            let instrumentCounts: [TransactionInstrumentType: Int] = viewModel.pendingBankTransactions.reduce(into: [:]) { counts, tx in
                                let resolved = AnalyticsAccountIntelligenceEngine.resolveInstrumentForBankTx(tx)
                                counts[resolved.type, default: 0] += 1
                            }
                            InstrumentTypeFilterBar(
                                selectedType: selectedInstrumentFilter,
                                counts: instrumentCounts
                            ) { selected in
                                selectedInstrumentFilter = selected
                            }
                        }

                        let visiblePending = viewModel.pendingBankTransactions.filter { tx in
                            guard let filter = selectedInstrumentFilter else { return true }
                            return AnalyticsAccountIntelligenceEngine.resolveInstrumentForBankTx(tx).type == filter
                        }

                        if viewModel.pendingBankTransactions.isEmpty && viewModel.notifications.isEmpty {
                            FinEmptyStateCard(message: "You're all caught up. No pending approvals or transactions.")
                        } else if visiblePending.isEmpty && selectedInstrumentFilter != nil {
                            FinEmptyStateCard(message: "No \(instrumentFilterLabel(selectedInstrumentFilter!)) alerts match this filter.")
                        } else {
                            ForEach(visiblePending) { tx in
                                FinCard {
                                    VStack(spacing: 10) {
                                        FinBoundedAmountRow(maxTrailingFraction: 0.42, minTrailingWidth: 88) {
                                            HStack(spacing: 10) {
                                                FinBrandLogoView(
                                                    name: tx.bankName.isEmpty ? tx.merchant : tx.bankName,
                                                    size: 36,
                                                    cornerRadius: 10
                                                )
                                                VStack(alignment: .leading, spacing: 2) {
                                                    Text(tx.merchant.isEmpty ? tx.bankName : tx.merchant)
                                                        .font(.system(size: 15, weight: .bold))
                                                        .foregroundColor(FinMoneyTheme.indTextPrimary)
                                                        .lineLimit(1)
                                                    Text("\(tx.bankName)\(tx.accountNumberLast4.isEmpty ? "" : " XX\(tx.accountNumberLast4)") • \(AdaptiveLearningEngine.displayNameForExpenseCategory(tx.category))")
                                                        .font(.system(size: 11.5))
                                                        .foregroundColor(FinMoneyTheme.indTextSecondary)
                                                        .lineLimit(1)
                                                }
                                            }
                                        } trailing: {
                                            AutoSizeAmountText(
                                                text: FinMoneyFormatter.currency(tx.amount, symbol: viewModel.currencySymbol, visible: true),
                                                color: tx.type == "CREDIT" ? FinMoneyTheme.indGreenDark : FinMoneyTheme.indRed,
                                                baseSize: 15,
                                                minScaleFactor: 0.6,
                                                weight: .heavy
                                            )
                                        }
                                        HStack {
                                            let resolved = AnalyticsAccountIntelligenceEngine.resolveInstrumentForBankTx(tx)
                                            TransactionInstrumentLogoChip(instrument: resolved) {
                                                reassignTxTarget = tx
                                            }
                                            Spacer()
                                        }

                                        HStack(spacing: 10) {
                                            Button("Dismiss") {
                                                viewModel.rejectPendingTransaction(tx)
                                            }
                                            .font(.system(size: 13, weight: .semibold))
                                            .foregroundColor(FinMoneyTheme.indRed)
                                            .frame(minWidth: 48, minHeight: 44)

                                            Button("Edit") {
                                                editMerchantDraft = tx.merchant
                                                let upper = tx.category.uppercased()
                                                editCategoryDraft = editableCategories.contains(upper) ? upper : "GENERAL"
                                                editingTx = tx
                                            }
                                            .font(.system(size: 13, weight: .semibold))
                                            .foregroundColor(FinMoneyTheme.indBlue)
                                            .frame(minWidth: 48, minHeight: 44)

                                            Spacer()

                                            Button("Approve") {
                                                viewModel.approvePendingTransaction(tx)
                                            }
                                            .font(.system(size: 13, weight: .bold))
                                            .foregroundColor(FinMoneyTheme.indGreenDark)
                                            .frame(minWidth: 48, minHeight: 44)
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
        .sheet(item: $editingTx) { tx in
            NavigationStack {
                Form {
                    Section("Merchant / Title") {
                        TextField("Title", text: $editMerchantDraft)
                    }
                    Section("Category (Teaches AI)") {
                        Picker("Category", selection: $editCategoryDraft) {
                            ForEach(editableCategories, id: \.self) { cat in
                                Text(AdaptiveLearningEngine.displayNameForExpenseCategory(cat)).tag(cat)
                            }
                        }
                    }
                    Section("Linked Account / Card / Peer") {
                        let resolved = AnalyticsAccountIntelligenceEngine.resolveInstrumentForBankTx(tx)
                        HStack {
                            TransactionInstrumentLogoChip(instrument: resolved) {
                                editingTx = nil
                                reassignTxTarget = tx
                            }
                            Spacer()
                            Button("Change") {
                                editingTx = nil
                                reassignTxTarget = tx
                            }
                            .font(.system(size: 13, weight: .bold))
                            .foregroundColor(FinMoneyTheme.indBlue)
                        }
                    }
                    Section {
                        Text("Saving teaches FinMoney's on-device AI to auto-categorize future alerts and manual entries with this payee or title.")
                            .font(.system(size: 12))
                            .foregroundColor(FinMoneyTheme.indTextSecondary)
                    }
                }
                .navigationTitle("Edit & Teach AI")
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Cancel") { editingTx = nil }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Save") {
                            viewModel.updatePendingTransaction(
                                id: tx.id,
                                category: editCategoryDraft,
                                merchant: editMerchantDraft
                            )
                            editingTx = nil
                        }
                    }
                }
            }
        }
        .sheet(item: $reassignTxTarget) { tx in
            let initial = AnalyticsAccountIntelligenceEngine.resolveInstrumentForBankTx(tx)
            let overview = AnalyticsAccountIntelligenceEngine.analyze(
                bankTransactions: viewModel.allBankTransactions,
                periodDebits: viewModel.debits,
                incomeSources: viewModel.incomeSources,
                bankBalances: viewModel.bankBalances,
                month: viewModel.currentMonth,
                year: viewModel.currentYear
            )
            ReassignInstrumentSheet(
                txTitle: tx.merchant.isEmpty ? tx.bankName : tx.merchant,
                txAmountText: FinMoneyFormatter.currency(tx.amount, symbol: viewModel.currencySymbol, visible: true),
                isCredit: tx.type.uppercased() == "CREDIT",
                initialInstrument: initial,
                overview: overview,
                onConfirm: { type, name, last4 in
                    viewModel.reassignBankTransactionInstrument(tx, type: type, name: name, last4: last4)
                    reassignTxTarget = nil
                },
                onDismiss: { reassignTxTarget = nil }
            )
        }
    }
}
