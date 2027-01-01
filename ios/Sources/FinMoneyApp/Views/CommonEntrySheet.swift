import SwiftUI
import FinMoneyShared

/// Unified Expense / Income entry & edit sheet mirroring Android's `CommonEntryScreen.kt`.
/// Automatically identifies categories, custom category names, and tags from prior edits,
/// learned rules, past entries, and on-device AI memory as the user types.
public struct CommonEntrySheet: View {
    @EnvironmentObject private var viewModel: FinMoneyViewModel
    @Environment(\.dismiss) private var dismiss

    public let editingDebit: DebitItem?
    public let editingIncome: IncomeSource?

    @State private var entryType: Int = 0 // 0 = Expense, 1 = Income
    @State private var title: String = ""
    @State private var amountText: String = ""
    @State private var selectedCategory: String = "GENERAL"
    @State private var customCategoryName: String = ""
    @State private var tagsText: String = ""
    @State private var isCompleted: Bool = true
    @State private var isCreditCard: Bool = false
    @State private var isDebitCard: Bool = false
    @State private var isRecurring: Bool = false
    @State private var notes: String = ""
    @State private var selectedInstrument: ResolvedTransactionInstrument? = nil
    @State private var instrumentWasEdited: Bool = false
    @State private var showInstrumentPicker: Bool = false

    @State private var categoryManuallySelected: Bool = false
    @State private var autoCategorySource: String? = nil
    @State private var didSeedInitialValues: Bool = false

    private let expenseCategories: [String] = [
        "GENERAL", "GROCERIES", "OUTSIDE_FOOD", "DINING", "MILK",
        "ELECTRICITY", "INTERNET", "RECHARGE", "FUEL", "TRANSPORT",
        "TRAVEL", "SHOPPING", "OTT", "SUBSCRIPTION", "PHARMACY",
        "HOSPITAL", "INSURANCE", "EMI", "RENT", "MAINTENANCE",
        "INVESTMENT", "SELF_TRANSFER", "PEER_TRANSFER", "CUSTOM"
    ]
    private let incomeCategories: [String] = [
        "SALARY", "FREELANCE", "BUSINESS", "INVESTMENT", "RENT", "DIVIDEND", "REFUND", "GIFT", "OTHER"
    ]

    public init(editingDebit: DebitItem? = nil, editingIncome: IncomeSource? = nil) {
        self.editingDebit = editingDebit
        self.editingIncome = editingIncome
    }

    private var isEditing: Bool { editingDebit != nil || editingIncome != nil }

    public var body: some View {
        NavigationStack {
            Form {
                if !isEditing {
                    Section {
                        Picker("Entry Type", selection: $entryType) {
                            Text("Expense").tag(0)
                            Text("Income").tag(1)
                        }
                        .pickerStyle(.segmented)
                        .onChange(of: entryType) { newType in
                            categoryManuallySelected = false
                            autoCategorySource = nil
                            selectedCategory = newType == 0 ? "GENERAL" : "OTHER"
                            evaluateAutoCategory()
                        }
                    }
                }

                Section("Details") {
                    TextField(entryType == 0 ? "Title / Merchant (Optional)" : "Income Source Name", text: $title)
                        .onChange(of: title) { _ in
                            evaluateAutoCategory()
                        }

                    TextField("Amount", text: $amountText)
                        #if os(iOS)
                        .keyboardType(.decimalPad)
                        #endif

                    Picker("Category", selection: Binding(
                        get: { selectedCategory },
                        set: { newVal in
                            selectedCategory = newVal
                            categoryManuallySelected = true
                            autoCategorySource = nil
                        }
                    )) {
                        ForEach(entryType == 0 ? expenseCategories : incomeCategories, id: \.self) { cat in
                            Text(AdaptiveLearningEngine.displayNameForExpenseCategory(cat)).tag(cat)
                        }
                    }

                    if let source = autoCategorySource {
                        HStack(spacing: 6) {
                            Image(systemName: "sparkles")
                                .font(.system(size: 12, weight: .bold))
                                .foregroundColor(FinMoneyTheme.indBlue)
                            Text("Auto-selected from \(source)")
                                .font(.system(size: 12, weight: .semibold))
                                .foregroundColor(FinMoneyTheme.indBlue)
                        }
                        .padding(.vertical, 2)
                    }

                    if entryType == 0 && selectedCategory == "CUSTOM" {
                        TextField("Custom Category Name", text: $customCategoryName)
                    }

                    Toggle(entryType == 0 ? "Paid" : "Received", isOn: $isCompleted)
                    if entryType == 0 {
                        Picker("Payment Method", selection: Binding(
                            get: {
                                if isCreditCard { return 1 }
                                if isDebitCard { return 2 }
                                return 0
                            },
                            set: { mode in
                                isCreditCard = (mode == 1)
                                isDebitCard = (mode == 2)
                                if instrumentWasEdited, let current = selectedInstrument {
                                    let newType: TransactionInstrumentType = mode == 1 ? .creditCard : (mode == 2 ? .debitCard : .bankAccount)
                                    selectedInstrument = ResolvedTransactionInstrument(
                                        type: newType,
                                        name: current.name,
                                        last4: current.last4,
                                        isExplicitOverride: true
                                    )
                                }
                            }
                        )) {
                            Text("Bank / UPI").tag(0)
                            Text("Credit Card").tag(1)
                            Text("Debit Card").tag(2)
                        }
                    }
                    Toggle(entryType == 0 ? "Repeat monthly expense" : "Repeat monthly income", isOn: $isRecurring)
                }

                Section("Linked Account / Card / Peer") {
                    let previewInstrument: ResolvedTransactionInstrument = {
                        if let selectedInstrument { return selectedInstrument }
                        let fallbackType: TransactionInstrumentType = {
                            if entryType == 1 { return .bankAccount }
                            if isCreditCard { return .creditCard }
                            if isDebitCard { return .debitCard }
                            return .bankAccount
                        }()
                        return ResolvedTransactionInstrument(type: fallbackType, name: fallbackType.label, last4: "")
                    }()
                    HStack {
                        TransactionInstrumentLogoChip(instrument: previewInstrument) {
                            showInstrumentPicker = true
                        }
                        Spacer()
                        Button("Change") {
                            showInstrumentPicker = true
                        }
                        .font(.system(size: 13, weight: .bold))
                        .foregroundColor(entryType == 1 ? FinMoneyTheme.indGreenDark : FinMoneyTheme.indBlue)
                    }
                }

                if entryType == 0 {
                    Section("Tags (Optional)") {
                        TextField("e.g. office, monthly, shared", text: $tagsText)
                    }
                }

                Section("Notes (Optional)") {
                    TextField("Add a note", text: $notes)
                        .onChange(of: notes) { _ in
                            evaluateAutoCategory()
                        }
                }
            }
            .navigationTitle(isEditing ? (entryType == 0 ? "Edit Expense" : "Edit Income") : "New Entry")
            .onAppear(perform: seedInitialValuesIfNeeded)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") { saveEntry() }
                        .disabled((Double(amountText.trimmingCharacters(in: .whitespaces)) ?? 0.0) <= 0)
                }
            }
            .sheet(isPresented: $showInstrumentPicker) {
                let fallbackType: TransactionInstrumentType = {
                    if entryType == 1 { return .bankAccount }
                    if isCreditCard { return .creditCard }
                    if isDebitCard { return .debitCard }
                    return .bankAccount
                }()
                let initial = selectedInstrument ?? ResolvedTransactionInstrument(type: fallbackType, name: fallbackType.label, last4: "")
                let overview = AnalyticsAccountIntelligenceEngine.analyze(
                    bankTransactions: viewModel.allBankTransactions,
                    periodDebits: viewModel.debits,
                    incomeSources: viewModel.incomeSources,
                    bankBalances: viewModel.bankBalances,
                    month: viewModel.currentMonth,
                    year: viewModel.currentYear
                )
                let parsedAmt = Double(amountText.trimmingCharacters(in: .whitespaces)) ?? 0.0
                ReassignInstrumentSheet(
                    txTitle: title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? (entryType == 1 ? "Income Entry" : "Expense Entry") : title,
                    txAmountText: parsedAmt > 0 ? FinMoneyFormatter.currency(parsedAmt, symbol: viewModel.currencySymbol, visible: true) : "",
                    isCredit: entryType == 1,
                    initialInstrument: initial,
                    overview: overview,
                    onConfirm: { pickedType, pickedName, pickedLast4 in
                        let cleanLast4 = pickedType == .peerTransfer ? "" : String(pickedLast4.filter(\.isNumber).suffix(4))
                        selectedInstrument = ResolvedTransactionInstrument(
                            type: pickedType,
                            name: pickedName.trimmingCharacters(in: .whitespacesAndNewlines),
                            last4: cleanLast4,
                            isExplicitOverride: true
                        )
                        instrumentWasEdited = true
                        if entryType == 0 {
                            isCreditCard = (pickedType == .creditCard)
                            isDebitCard = (pickedType == .debitCard)
                            if pickedType == .peerTransfer {
                                selectedCategory = "PEER_TRANSFER"
                                categoryManuallySelected = true
                            }
                        }
                        showInstrumentPicker = false
                    },
                    onDismiss: { showInstrumentPicker = false }
                )
            }
        }
    }

    private func seedInitialValuesIfNeeded() {
        guard !didSeedInitialValues else { return }
        didSeedInitialValues = true

        if let debit = editingDebit {
            entryType = 0
            title = debit.title
            amountText = debit.amount == floor(debit.amount) ? String(Int(debit.amount)) : String(debit.amount)
            let canonical = AdaptiveLearningEngine.canonicalExpenseCategoryKey(debit.category)
            selectedCategory = expenseCategories.contains(canonical) ? canonical : "GENERAL"
            customCategoryName = debit.customCategoryName
            tagsText = debit.tags
            isCompleted = debit.isPaid
            isCreditCard = debit.isPaidViaCreditCard
            isDebitCard = debit.isPaidViaDebitCard
            isRecurring = debit.isRecurring
            notes = debit.notes
            let linkedBankTx = viewModel.findLinkedBankTx(forNotes: debit.notes)
            selectedInstrument = AnalyticsAccountIntelligenceEngine.resolveInstrumentForDebit(debit, linkedBankTx: linkedBankTx)
            instrumentWasEdited = AnalyticsAccountIntelligenceEngine.parseInstrumentTag(debit.notes) != nil
            categoryManuallySelected = true
        } else if let income = editingIncome {
            entryType = 1
            title = income.title.isEmpty ? income.name : income.title
            amountText = income.amount == floor(income.amount) ? String(Int(income.amount)) : String(income.amount)
            let canonical = AdaptiveLearningEngine.canonicalExpenseCategoryKey(income.category)
            selectedCategory = incomeCategories.contains(canonical) ? canonical : "OTHER"
            isCompleted = income.isReceived
            isRecurring = income.isRecurring
            let linkedBankTx = viewModel.findLinkedBankTx(forNotes: income.id)
            selectedInstrument = AnalyticsAccountIntelligenceEngine.resolveInstrumentForIncome(income, linkedBankTx: linkedBankTx)
            instrumentWasEdited = AnalyticsAccountIntelligenceEngine.parseInstrumentTag(income.instrumentTag) != nil
            categoryManuallySelected = true
        }
    }

    private func evaluateAutoCategory() {
        guard !isEditing, !categoryManuallySelected else { return }
        let trimmedTitle = title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmedTitle.count >= 2 else {
            autoCategorySource = nil
            return
        }

        if entryType == 0 {
            if let suggestion = AdaptiveLearningEngine.suggestCategoryForTitleInput(
                title: trimmedTitle,
                notes: notes,
                learnedRules: viewModel.learnedRules,
                historicalDebits: viewModel.debits
            ) {
                if expenseCategories.contains(suggestion.categoryKey) {
                    selectedCategory = suggestion.categoryKey
                    if !suggestion.customCategoryName.isEmpty && customCategoryName.isEmpty {
                        customCategoryName = suggestion.customCategoryName
                    }
                    if !suggestion.tags.isEmpty && tagsText.isEmpty {
                        tagsText = suggestion.tags.joined(separator: ", ")
                    }
                    autoCategorySource = suggestion.sourceLabel
                }
            }
        } else {
            let inferred = AdaptiveLearningEngine.inferLearnedIncomeCategory(title: trimmedTitle, currentCategory: "OTHER")
            if inferred != "OTHER" && incomeCategories.contains(inferred) {
                selectedCategory = inferred
                autoCategorySource = "Learned memory"
            }
        }
    }

    private func saveEntry() {
        let amount = Double(amountText.trimmingCharacters(in: .whitespaces)) ?? 0.0
        guard amount > 0 else { return }
        let cleanTitle = title.trimmingCharacters(in: .whitespacesAndNewlines)

        if let oldDebit = editingDebit {
            var updated = oldDebit
            updated.title = cleanTitle
            updated.amount = amount
            updated.category = selectedCategory
            updated.customCategoryName = selectedCategory == "CUSTOM" ? customCategoryName.trimmingCharacters(in: .whitespacesAndNewlines) : ""
            updated.tags = tagsText.trimmingCharacters(in: .whitespacesAndNewlines)
            updated.isPaid = isCompleted
            updated.isPaidViaCreditCard = isCreditCard
            updated.isPaidViaDebitCard = isDebitCard
            updated.isRecurring = isRecurring
            if instrumentWasEdited, let inst = selectedInstrument {
                updated.notes = AnalyticsAccountIntelligenceEngine.upsertInstrumentTagInNotes(
                    notes, type: inst.type, name: inst.name.isEmpty ? inst.type.label : inst.name, last4: inst.last4
                )
            } else {
                updated.notes = notes
            }
            viewModel.updateDebit(oldDebit, updated: updated)
        } else if let oldIncome = editingIncome {
            var updated = oldIncome
            let resolvedTitle = cleanTitle.isEmpty ? AdaptiveLearningEngine.displayNameForExpenseCategory(selectedCategory) : cleanTitle
            updated.title = resolvedTitle
            updated.name = resolvedTitle
            updated.amount = amount
            updated.category = selectedCategory
            updated.isReceived = isCompleted
            updated.isRecurring = isRecurring
            if instrumentWasEdited, let inst = selectedInstrument {
                updated.instrumentTag = AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(
                    type: inst.type, name: inst.name.isEmpty ? inst.type.label : inst.name, last4: inst.last4
                )
            }
            viewModel.updateIncome(oldIncome, updated: updated)
        } else if entryType == 0 {
            var encodedTag: String? = nil
            if instrumentWasEdited, let inst = selectedInstrument {
                encodedTag = AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(
                    type: inst.type, name: inst.name.isEmpty ? inst.type.label : inst.name, last4: inst.last4
                )
            }
            viewModel.addExpense(
                title: cleanTitle,
                category: selectedCategory,
                amount: amount,
                isPaid: isCompleted,
                isCreditCard: isCreditCard,
                isRecurring: isRecurring,
                notes: notes,
                customCategoryName: selectedCategory == "CUSTOM" ? customCategoryName.trimmingCharacters(in: .whitespacesAndNewlines) : "",
                tags: tagsText.trimmingCharacters(in: .whitespacesAndNewlines),
                isDebitCard: isDebitCard,
                instrumentTag: encodedTag
            )
        } else {
            var encodedTag: String? = nil
            if instrumentWasEdited, let inst = selectedInstrument {
                encodedTag = AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(
                    type: inst.type, name: inst.name.isEmpty ? inst.type.label : inst.name, last4: inst.last4
                )
            }
            let resolvedTitle = cleanTitle.isEmpty ? AdaptiveLearningEngine.displayNameForExpenseCategory(selectedCategory) : cleanTitle
            viewModel.addIncome(
                title: resolvedTitle,
                category: selectedCategory,
                amount: amount,
                isReceived: isCompleted,
                isRecurring: isRecurring,
                instrumentTag: encodedTag
            )
        }
        dismiss()
    }
}
