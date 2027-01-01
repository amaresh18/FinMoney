import Foundation
import SwiftUI
import FinMoneyShared

public enum FinMoneyTab: Int, CaseIterable, Identifiable {
    case home = 0
    case lent = 1
    case accounts = 4
    case analytics = 2
    case bills = 3

    public var id: Int { rawValue }

    public var label: String {
        switch self {
        case .home: return "Home"
        case .lent: return "Lent"
        case .accounts: return "Accounts"
        case .analytics: return "Analytics"
        case .bills: return "Bills"
        }
    }

    public var systemImage: String {
        switch self {
        case .home: return "wallet.pass"
        case .lent: return "arrow.left.arrow.right"
        case .accounts: return "building.columns"
        case .analytics: return "chart.bar"
        case .bills: return "doc.text"
        }
    }
}

@MainActor
public final class FinMoneyViewModel: ObservableObject {
    @Published public var selectedTab: FinMoneyTab = .home
    @Published public var showCommonEntry: Bool = false
    @Published public var editingDebit: DebitItem? = nil
    @Published public var editingIncome: IncomeSource? = nil
    @Published public var showPendingTransactions: Bool = false
    @Published public var showProfile: Bool = false

    @Published public var userProfile: UserProfile = UserProfile()
    @Published public var isPrivacyVisible: Bool = true
    @Published public var currentMonth: Int
    @Published public var currentYear: Int

    @Published public var debits: [DebitItem] = []
    @Published public var incomeSources: [IncomeSource] = []
    @Published public var loans: [LoanTransaction] = []
    @Published public var loanLedgerEntries: [LoanLedgerEntry] = []
    @Published public var notifications: [AppNotification] = []
    @Published public var pendingBankTransactions: [BankTransactionRecord] = []
    @Published public var bankTransactionsHistory: [BankTransactionRecord] = []
    @Published public var bankBalances: [BankBalanceItem] = []
    @Published public var learnedRules: [LearnedTransactionRule] = []

    @Published public var selectedFilter: String = "All"
    @Published public var selectedInstrumentFilter: TransactionInstrumentType? = nil
    @Published public var selectedCreditInstrumentFilter: TransactionInstrumentType? = nil
    @Published public var isGroupedByCategory: Bool = true
    @Published public var walletBalance: Merchant247WalletBalance?
    @Published public var sharedContract: FinMoneySharedContract?
    @Published public var apiStatusMessage: String?
    @Published public var lastMessageParseFeedback: String?
    @Published public var isLoadingWallet: Bool = false
    @Published public var isAiCleanupRunning: Bool = false

    private let learnedRulesStorageKey = "finmoney_learned_rules_v1"
    private let bankHistoryStorageKey = "finmoney_bank_history_v1"
    private let bankBalancesStorageKey = "finmoney_bank_balances_v1"

    @Published public var otpCodeInput: String = ""
    @Published public var isOtpSent: Bool = false
    @Published public var isSendingOtp: Bool = false
    @Published public var isVerifyingOtp: Bool = false
    @Published public var otpStatusMessage: String?
    @Published public var otpErrorMessage: String?
    private var phoneVerificationId: String = ""

    public let budgetCalculator = CalculateBudgetHealth()
    public let loanValidator = ValidateLoanLifecycle()

    public var cloudRepository: FinMoneyCloudRepository?
    public var apiClient: Merchant247ApiClient?
    public var phoneAuthProvider: FinMoneyPhoneAuthProvider?

    public init(
        cloudRepository: FinMoneyCloudRepository? = nil,
        apiClient: Merchant247ApiClient? = nil,
        phoneAuthProvider: FinMoneyPhoneAuthProvider? = nil
    ) {
        let now = Calendar.current.dateComponents([.month, .year], from: Date())
        self.currentMonth = now.month ?? 12
        self.currentYear = now.year ?? 2026
        self.cloudRepository = cloudRepository
        self.apiClient = apiClient
        self.phoneAuthProvider = phoneAuthProvider
        self.loadPersistedLearningAndHistory()
        Task { @MainActor [weak self] in
            guard let self else { return }
            _ = await self.reconcileAccountsWithAi(maxItems: 24, forceRescan: false)
            _ = self.pruneStaleUnverifiedPaymentsBalances()
        }
    }

    public var allBankTransactions: [BankTransactionRecord] {
        var combined: [BankTransactionRecord] = []
        var seenCloudIds = Set<String>()
        for tx in pendingBankTransactions + bankTransactionsHistory {
            let key = tx.cloudId.trimmingCharacters(in: .whitespacesAndNewlines)
            if !key.isEmpty {
                if seenCloudIds.insert(key).inserted {
                    combined.append(tx)
                }
            } else {
                combined.append(tx)
            }
        }
        return combined
    }

    private func loadPersistedLearningAndHistory() {
        if let data = UserDefaults.standard.data(forKey: learnedRulesStorageKey),
           let decoded = try? JSONDecoder().decode([LearnedTransactionRule].self, from: data) {
            self.learnedRules = AdaptiveLearningEngine.purgePoisonedRules(decoded)
        }
        if let data = UserDefaults.standard.data(forKey: bankHistoryStorageKey),
           let decoded = try? JSONDecoder().decode([BankTransactionRecord].self, from: data) {
            self.bankTransactionsHistory = decoded
        }
        if let data = UserDefaults.standard.data(forKey: bankBalancesStorageKey),
           let decoded = try? JSONDecoder().decode([BankBalanceItem].self, from: data) {
            self.bankBalances = decoded
        }
    }

    private func persistLearnedRules() {
        if let data = try? JSONEncoder().encode(learnedRules) {
            UserDefaults.standard.set(data, forKey: learnedRulesStorageKey)
        }
    }

    private func persistBankHistory() {
        if let data = try? JSONEncoder().encode(Array(bankTransactionsHistory.prefix(300))) {
            UserDefaults.standard.set(data, forKey: bankHistoryStorageKey)
        }
    }

    private func persistBankBalances() {
        if let data = try? JSONEncoder().encode(bankBalances) {
            UserDefaults.standard.set(data, forKey: bankBalancesStorageKey)
        }
    }

    public func saveEntityStartingBalance(
        type: TransactionInstrumentType,
        entityKey: String,
        entityName: String,
        last4: String,
        startingBalance: Double?
    ) {
        let storageName = AnalyticsAccountIntelligenceEngine.balanceStorageName(type: type, name: entityName)
        let cleanLast4 = type == .peerTransfer ? "" : String(last4.filter(\.isNumber).suffix(4))
        let targetId = "\(storageName.lowercased())|\(cleanLast4)"
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let marker = AnalyticsAccountIntelligenceEngine.manualStartMarker
        let matchIndex = bankBalances.firstIndex {
            $0.id == targetId ||
            ($0.bankName.caseInsensitiveCompare(storageName) == .orderedSame &&
             String($0.accountNumberLast4.filter(\.isNumber).suffix(4)) == cleanLast4)
        }

        if let start = startingBalance {
            if let idx = matchIndex {
                var prev = bankBalances[idx]
                prev.bankName = storageName
                prev.accountNumberLast4 = cleanLast4
                prev.startingBalance = start
                if !prev.notes.localizedCaseInsensitiveContains(marker) {
                    prev.notes = [prev.notes.trimmingCharacters(in: .whitespacesAndNewlines), marker]
                        .filter { !$0.isEmpty }
                        .joined(separator: " | ")
                }
                prev.lastUpdatedTimestamp = now
                bankBalances[idx] = prev
            } else {
                bankBalances.append(
                    BankBalanceItem(
                        bankName: storageName,
                        accountNumberLast4: cleanLast4,
                        startingBalance: start,
                        availableBalance: 0.0,
                        endingBalance: 0.0,
                        notes: marker,
                        lastUpdatedTimestamp: now
                    )
                )
            }
        } else if let idx = matchIndex {
            var prev = bankBalances[idx]
            let keepAsAlertSeed = type == .bankAccount && (prev.availableBalance > 0 || prev.endingBalance > 0)
            if keepAsAlertSeed {
                prev.startingBalance = 0.0
                prev.notes = prev.notes.replacingOccurrences(of: marker, with: "").trimmingCharacters(in: .whitespacesAndNewlines)
                prev.lastUpdatedTimestamp = now
                bankBalances[idx] = prev
            } else {
                bankBalances.remove(at: idx)
            }
        }
        persistBankBalances()
    }

    public var currencySymbol: String {
        userProfile.currencySymbol.isEmpty ? "₹" : userProfile.currencySymbol
    }

    public var totalIncome: Double {
        incomeSources.reduce(0.0) { $0 + $1.amount }
    }

    public var totalDebits: Double {
        debits.reduce(0.0) { $0 + $1.amount }
    }

    public var totalPaidDebits: Double {
        debits.filter(\.isPaid).reduce(0.0) { $0 + $1.amount }
    }

    public var budgetMetrics: CalculateBudgetHealth.BudgetMetrics {
        budgetCalculator(income: totalIncome, debits: totalDebits, paidDebits: totalPaidDebits)
    }

    public var unreadNotificationCount: Int {
        notifications.filter { !$0.isRead }.count
    }

    public func resolvedInstrument(for debit: DebitItem) -> ResolvedTransactionInstrument {
        let linkedBankTx = findLinkedBankTx(forNotes: debit.notes)
        return AnalyticsAccountIntelligenceEngine.resolveInstrumentForDebit(debit, linkedBankTx: linkedBankTx)
    }

    public func resolvedInstrument(for income: IncomeSource) -> ResolvedTransactionInstrument {
        let linkedBankTx = findLinkedBankTx(forNotes: income.id)
        return AnalyticsAccountIntelligenceEngine.resolveInstrumentForIncome(income, linkedBankTx: linkedBankTx)
    }

    public var filteredDebitsBeforeInstrument: [DebitItem] {
        switch selectedFilter {
        case "Unpaid": return debits.filter { !$0.isPaid }
        case "Paid": return debits.filter(\.isPaid)
        default: return debits
        }
    }

    public var debitInstrumentCounts: [TransactionInstrumentType: Int] {
        filteredDebitsBeforeInstrument.reduce(into: [:]) { counts, item in
            let type = resolvedInstrument(for: item).type
            counts[type, default: 0] += 1
        }
    }

    public var filteredDebits: [DebitItem] {
        guard let instFilter = selectedInstrumentFilter else {
            return filteredDebitsBeforeInstrument
        }
        return filteredDebitsBeforeInstrument.filter { resolvedInstrument(for: $0).type == instFilter }
    }

    public var creditInstrumentCounts: [TransactionInstrumentType: Int] {
        incomeSources.reduce(into: [:]) { counts, item in
            let type = resolvedInstrument(for: item).type
            counts[type, default: 0] += 1
        }
    }

    public var filteredCredits: [IncomeSource] {
        guard let instFilter = selectedCreditInstrumentFilter else {
            return incomeSources
        }
        return incomeSources.filter { resolvedInstrument(for: $0).type == instFilter }
    }

    public var categorySummaries: [CategorySummary] {
        let grouped = Dictionary(grouping: filteredDebits) { $0.category.isEmpty ? "General" : $0.category }
        let total = filteredDebits.reduce(0.0) { $0 + $1.amount }
        return grouped.map { key, items in
            let sum = items.reduce(0.0) { $0 + $1.amount }
            let paid = items.filter(\.isPaid).reduce(0.0) { $0 + $1.amount }
            return CategorySummary(
                categoryName: key,
                categoryKey: key,
                totalAmount: sum,
                paidAmount: paid,
                yetToPayAmount: max(0.0, sum - paid),
                itemCount: items.count,
                paidCount: items.filter(\.isPaid).count,
                percentage: total > 0 ? (sum / total) * 100.0 : 0.0
            )
        }
        .sorted { $0.totalAmount > $1.totalAmount }
    }

    public var monthTitle: String {
        var components = DateComponents()
        components.year = currentYear
        components.month = currentMonth
        components.day = 1
        guard let date = Calendar.current.date(from: components) else { return "\(currentMonth)/\(currentYear)" }
        let df = DateFormatter()
        df.dateFormat = "MMMM yyyy"
        return df.string(from: date)
    }

    public func addExpense(
        title: String,
        category: String,
        amount: Double,
        isPaid: Bool,
        isCreditCard: Bool,
        isRecurring: Bool,
        notes: String,
        customCategoryName: String = "",
        tags: String = "",
        isDebitCard: Bool = false,
        instrumentTag: String? = nil
    ) {
        let nextId = (debits.map(\.id).max() ?? 0) + 1
        var finalNotes = notes
        if let instrumentTag, !instrumentTag.isEmpty,
           let parsed = AnalyticsAccountIntelligenceEngine.parseInstrumentTag(instrumentTag) {
            finalNotes = AnalyticsAccountIntelligenceEngine.upsertInstrumentTagInNotes(
                notes, type: parsed.type, name: parsed.name, last4: parsed.last4
            )
        }
        let rawItem = DebitItem(
            id: nextId,
            userId: userProfile.userId,
            month: currentMonth,
            year: currentYear,
            monthYear: String(format: "%04d-%02d", currentYear, currentMonth),
            category: category,
            title: title,
            amount: amount,
            dueDateDay: Calendar.current.component(.day, from: Date()),
            isPaid: isPaid,
            isPaidViaCreditCard: isCreditCard,
            isPaidViaDebitCard: isDebitCard,
            notes: finalNotes,
            customCategoryName: customCategoryName,
            isRecurring: isRecurring,
            tags: tags
        )
        let learnedItem = AdaptiveLearningEngine.applyLearnedCategoryToNewDebit(
            rawItem,
            learnedRules: learnedRules,
            historicalDebits: debits
        )
        debits.insert(learnedItem, at: 0)
        if let repo = cloudRepository, !userProfile.phoneNumber.isEmpty {
            Task { try? await repo.saveDebit(learnedItem, userPhone: userProfile.phoneNumber) }
        }
    }

    public func updateDebit(_ oldItem: DebitItem, updated: DebitItem) {
        guard let idx = debits.firstIndex(where: { $0.id == oldItem.id }) else { return }
        debits[idx] = updated

        let linkedTx = findLinkedBankTx(forNotes: oldItem.notes)
        if let newTag = AnalyticsAccountIntelligenceEngine.parseInstrumentTag(updated.notes),
           newTag != AnalyticsAccountIntelligenceEngine.parseInstrumentTag(oldItem.notes),
           let linkedTx {
            reassignBankTransactionInstrument(linkedTx, type: newTag.type, name: newTag.name, last4: newTag.last4)
        }
        AdaptiveLearningEngine.learnFromDebitEdit(
            rules: &learnedRules,
            oldItem: oldItem,
            newItem: updated,
            linkedTx: linkedTx
        )
        persistLearnedRules()
        Task { await FinMoneyOnDeviceSlm.shared.invalidateCache() }

        if let repo = cloudRepository, !userProfile.phoneNumber.isEmpty {
            Task { try? await repo.saveDebit(updated, userPhone: userProfile.phoneNumber) }
        }
    }

    public func addIncome(
        title: String,
        category: String,
        amount: Double,
        isReceived: Bool,
        isRecurring: Bool,
        idOverride: String? = nil,
        instrumentTag: String? = nil
    ) {
        let inferredCategory = AdaptiveLearningEngine.inferLearnedIncomeCategory(title: title, currentCategory: category)
        let src = IncomeSource(
            id: idOverride ?? UUID().uuidString,
            title: title,
            name: title,
            amount: amount,
            category: inferredCategory,
            isReceived: isReceived,
            isRecurring: isRecurring,
            sourceMonth: currentMonth,
            sourceYear: currentYear,
            instrumentTag: instrumentTag
        )
        incomeSources.insert(src, at: 0)
    }

    public func updateIncome(_ oldItem: IncomeSource, updated: IncomeSource) {
        guard let idx = incomeSources.firstIndex(where: { $0.id == oldItem.id }) else { return }
        incomeSources[idx] = updated
        if let newTagStr = updated.instrumentTag,
           !newTagStr.isEmpty,
           newTagStr != oldItem.instrumentTag,
           let parsed = AnalyticsAccountIntelligenceEngine.parseInstrumentTag(newTagStr),
           let linkedTx = findLinkedBankTx(forNotes: oldItem.id) {
            reassignBankTransactionInstrument(linkedTx, type: parsed.type, name: parsed.name, last4: parsed.last4)
        }
        AdaptiveLearningEngine.learnFromIncomeModification(
            title: updated.title.isEmpty ? updated.name : updated.title,
            oldTitle: oldItem.title.isEmpty ? oldItem.name : oldItem.title,
            category: updated.category
        )
        Task { await FinMoneyOnDeviceSlm.shared.invalidateCache() }
    }

    public func toggleIncomeReceived(_ item: IncomeSource) {
        guard let idx = incomeSources.firstIndex(where: { $0.id == item.id }) else { return }
        incomeSources[idx].isReceived.toggle()
    }

    public func toggleDebitPaid(_ item: DebitItem) {
        guard let idx = debits.firstIndex(where: { $0.id == item.id }) else { return }
        debits[idx].isPaid.toggle()
    }

    public func refreshWalletBalance() async {
        guard let apiClient else {
            apiStatusMessage = "Partner wallet balance is currently unavailable."
            return
        }
        isLoadingWallet = true
        defer { isLoadingWallet = false }
        do {
            walletBalance = try await apiClient.fetchWalletBalance()
            apiStatusMessage = nil
        } catch {
            apiStatusMessage = error.localizedDescription
        }
    }

    public func loadSharedContract() async {
        guard let apiClient else { return }
        if let contract = try? await apiClient.fetchSharedContract() {
            sharedContract = contract
        }
    }

    public var financialDisclosureText: String {
        sharedContract?.compliance?.financialPartnerDisclosure
            ?? "Bill payments, recharges, and financial products are processed via regulated payment gateways (Razorpay) and BBPS / NBFC / banking partners."
    }

    public var supportEmail: String {
        sharedContract?.compliance?.supportEmail ?? "g.amaresh18@gmail.com"
    }

    public func legalURL(path: String) -> URL? {
        let trimmed = path.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        return apiClient?.originURL?.appendingPathComponent(trimmed)
    }

    public func deleteAccount() async {
        let uid = userProfile.userId
        if let cloudRepository, !uid.isEmpty {
            try? await cloudRepository.deleteAccountData(userId: uid)
        }
        debits = []
        incomeSources = []
        loans = []
        loanLedgerEntries = []
        notifications = []
        pendingBankTransactions = []
        bankTransactionsHistory = []
        bankBalances = []
        learnedRules = []
        UserDefaults.standard.removeObject(forKey: learnedRulesStorageKey)
        UserDefaults.standard.removeObject(forKey: bankHistoryStorageKey)
        UserDefaults.standard.removeObject(forKey: bankBalancesStorageKey)
        walletBalance = nil
        apiStatusMessage = nil
        lastMessageParseFeedback = nil
        editingDebit = nil
        editingIncome = nil
        userProfile = UserProfile()
        resetOtpFlow()
        showProfile = false
        selectedTab = .home
    }

    public func resetOtpFlow() {
        otpCodeInput = ""
        isOtpSent = false
        isSendingOtp = false
        isVerifyingOtp = false
        otpStatusMessage = nil
        otpErrorMessage = nil
        phoneVerificationId = ""
    }

    public func requestPhoneOtp(phoneInput: String) async {
        let cleanPhone = String(phoneInput.filter(\.isNumber).suffix(10))
        guard cleanPhone.count == 10 else {
            otpErrorMessage = "Please enter a valid 10-digit mobile number."
            return
        }
        guard let phoneAuthProvider else {
            otpErrorMessage = "Firebase Phone Auth adapter is not configured in this build."
            return
        }
        isSendingOtp = true
        otpErrorMessage = nil
        otpStatusMessage = nil
        otpCodeInput = ""
        defer { isSendingOtp = false }
        do {
            phoneVerificationId = try await phoneAuthProvider.sendVerificationCode(phoneNumber10Digits: cleanPhone)
            userProfile.phoneNumber = cleanPhone
            isOtpSent = true
            otpStatusMessage = "OTP sent to +91 \(cleanPhone)."
        } catch {
            otpErrorMessage = error.localizedDescription
        }
    }

    public func verifyOtpCode(_ codeOverride: String? = nil, phoneInput: String) async {
        let cleanOtp = (codeOverride ?? otpCodeInput).filter(\.isNumber)
        guard cleanOtp.count == 6 else {
            otpErrorMessage = "Please enter the complete 6-digit verification code."
            return
        }
        guard !isVerifyingOtp else { return }
        guard let phoneAuthProvider, !phoneVerificationId.isEmpty else {
            otpErrorMessage = "Verification session expired. Request a new OTP."
            return
        }
        isVerifyingOtp = true
        otpErrorMessage = nil
        defer { isVerifyingOtp = false }
        do {
            try await phoneAuthProvider.verifyCode(verificationId: phoneVerificationId, smsCode: cleanOtp)
            let cleanPhone = String(phoneInput.filter(\.isNumber).suffix(10))
            if !cleanPhone.isEmpty {
                userProfile.phoneNumber = cleanPhone
            }
            userProfile.isOtpVerified = true
            isOtpSent = false
            otpStatusMessage = "Mobile number verified successfully."
        } catch {
            otpErrorMessage = error.localizedDescription
        }
    }

    public func parseAndAddIncomingMessage(_ rawText: String, sender: String = "") async {
        let trimmed = rawText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.count >= 8 else {
            lastMessageParseFeedback = "Please paste a valid bank SMS or alert message."
            return
        }
        do {
            let hints = AdaptiveLearningEngine.buildLlmPromptHints(
                rules: learnedRules,
                recentTransactions: allBankTransactions
            )
            let parsed = try await FinMoneyOnDeviceSlm.shared.parseBankMessage(
                rawText: trimmed,
                senderOrTitle: sender,
                learnedHints: hints
            )
            if parsed.prediction.isInvalidEntry {
                lastMessageParseFeedback = "Ignored invalid alert: \(parsed.prediction.rejectReason ?? "Non-financial message")"
                return
            }
            if let bal = parsed.availableBalance, bal > 0 {
                let now = Int64(Date().timeIntervalSince1970 * 1000)
                let cleanL4 = String(parsed.accountEnding.filter(\.isNumber).suffix(4))
                let lookupId = "\(parsed.bankName.lowercased())|\(cleanL4)"
                if let idx = bankBalances.firstIndex(where: { $0.id == lookupId }) {
                    var existing = bankBalances[idx]
                    existing.availableBalance = bal
                    existing.lastUpdatedTimestamp = now
                    bankBalances[idx] = existing
                } else {
                    bankBalances.append(
                        BankBalanceItem(
                            bankName: parsed.bankName,
                            accountNumberLast4: cleanL4,
                            availableBalance: bal,
                            lastUpdatedTimestamp: now
                        )
                    )
                }
                persistBankBalances()
            }
            if parsed.prediction.intent == .balanceOnly {
                if let bal = parsed.availableBalance {
                    lastMessageParseFeedback = "Balance alert noted (\(currencySymbol)\(Int(bal))) — no expense entry created."
                } else {
                    lastMessageParseFeedback = "Balance alert noted — no expense entry created."
                }
                return
            }
            guard let record = parsed.transactionRecord else {
                lastMessageParseFeedback = "Ignored alert without a clear debit/credit amount."
                return
            }

            let eval = AdaptiveLearningEngine.evaluateAndApply(
                rules: learnedRules,
                parsedTx: record,
                rawText: trimmed,
                sender: sender
            )
            if eval.isSuppressed {
                lastMessageParseFeedback = eval.suppressionReason ?? "Auto-ignored based on past rejections."
                return
            }
            guard var tagged = eval.enhancedTx else { return }

            let isDuplicate = allBankTransactions.contains { existing in
                (!tagged.referenceNumber.isEmpty && existing.referenceNumber == tagged.referenceNumber) ||
                (abs(existing.amount - tagged.amount) < 0.01 &&
                 existing.type == tagged.type &&
                 abs(existing.timestamp - tagged.timestamp) <= 90_000)
            }
            if isDuplicate {
                lastMessageParseFeedback = "Duplicate alert ignored (\(currencySymbol)\(Int(tagged.amount)))."
                return
            }
            tagged.id = (allBankTransactions.map(\.id).max() ?? 0) + 1
            pendingBankTransactions.insert(tagged, at: 0)
            let learnedBadge = eval.matchedRule != nil ? " · Auto-learned" : ""
            lastMessageParseFeedback = "Detected \(tagged.type == "CREDIT" ? "Credit" : "Debit") \(currencySymbol)\(Int(tagged.amount)) at \(tagged.merchant) (\(tagged.category))\(learnedBadge)"
        } catch {
            lastMessageParseFeedback = "Could not parse message: \(error.localizedDescription)"
        }
    }

    public func updatePendingTransaction(id: Int64, category: String, merchant: String) {
        guard let idx = pendingBankTransactions.firstIndex(where: { $0.id == id }) else { return }
        let original = pendingBankTransactions[idx]
        var updated = original
        updated.category = category
        if !merchant.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            updated.merchant = merchant.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        pendingBankTransactions[idx] = updated

        AdaptiveLearningEngine.learnFromPendingEdit(
            rules: &learnedRules,
            originalTx: original,
            newCategory: category,
            newTitle: updated.merchant,
            userId: userProfile.userId
        )
        persistLearnedRules()
        Task { await FinMoneyOnDeviceSlm.shared.invalidateCache() }
    }

    public func approvePendingTransaction(_ tx: BankTransactionRecord) {
        pendingBankTransactions.removeAll { $0.id == tx.id }
        var approved = tx
        approved.status = "APPROVED"
        approved.isConfirmed = true
        bankTransactionsHistory.removeAll { $0.cloudId == approved.cloudId }
        bankTransactionsHistory.insert(approved, at: 0)
        persistBankHistory()

        if tx.type == "CREDIT" {
            addIncome(
                title: tx.merchant,
                category: tx.category,
                amount: tx.amount,
                isReceived: true,
                isRecurring: false,
                idOverride: "bankTx:\(tx.cloudId)"
            )
        } else {
            addExpense(
                title: tx.merchant,
                category: tx.category,
                amount: tx.amount,
                isPaid: true,
                isCreditCard: tx.isCreditCardRecord,
                isRecurring: false,
                notes: "Approved from \(tx.bankName) alert. To: \(tx.merchant). Ref: \(tx.referenceNumber) bankTx:\(tx.cloudId)"
            )
        }
        AdaptiveLearningEngine.learnFromTransactionApproval(
            rules: &learnedRules,
            tx: approved,
            customCategory: approved.category,
            customTitle: approved.merchant,
            userId: userProfile.userId
        )
        persistLearnedRules()
        Task {
            await FinMoneyOnDeviceSlm.shared.recordUserFeedback(
                merchantOrKey: tx.merchant,
                correctedCategory: tx.category,
                rejected: false,
                preferredTitle: tx.merchant
            )
        }
    }

    public func rejectPendingTransaction(_ tx: BankTransactionRecord) {
        pendingBankTransactions.removeAll { $0.id == tx.id }
        AdaptiveLearningEngine.learnFromTransactionRejection(
            rules: &learnedRules,
            tx: tx,
            userId: userProfile.userId
        )
        persistLearnedRules()
        Task {
            await FinMoneyOnDeviceSlm.shared.recordUserFeedback(merchantOrKey: tx.merchant, rejected: true)
        }
    }

    private func isStalePaymentsBankOrRetirementMismatch(_ tx: BankTransactionRecord) -> Bool {
        let bankLower = tx.bankName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let evidence = "\(tx.originalText) \(tx.merchant)".lowercased()
        if bankLower.contains("airtel payments"),
           evidence.range(of: #"(?:airtel\s+payments|airtel\s+money|\bairpb\b|\bairp\b)"#, options: .regularExpression) == nil {
            return true
        }
        if bankLower.contains("paytm payments"),
           evidence.range(of: #"(?:paytm\s+payments|paytm\s+bank|\bppbl\b|\bpytmb\b)"#, options: .regularExpression) == nil {
            return true
        }
        if !bankLower.contains("nps"),
           evidence.range(of: #"\b(?:nps(?:\s+trust|\s+account|\s+a/?c)?|pran|pfrda|protean[\s\-_]*cra|nsdl[\s\-_]*cra|cams[\s\-_]*cra|kfintech)\b"#, options: .regularExpression) != nil,
           !AnalyticsAccountIntelligenceEngine.isKnownBankIssuer(tx.bankName) {
            return true
        }
        if !bankLower.contains("nps"), bankLower.contains("airtel payments"),
           evidence.range(of: #"\b(?:nps|pran|pfrda|epfo|epf|ppf)\b"#, options: .regularExpression) != nil {
            return true
        }
        return false
    }

    @discardableResult
    public func pruneStaleUnverifiedPaymentsBalances() -> Int {
        var verifiedPaymentsBanks = Set<String>()
        for tx in allBankTransactions where !tx.isDuplicate && !tx.isIncorrect && tx.amount > 0 {
            if isStalePaymentsBankOrRetirementMismatch(tx) { continue }
            let normLow = AnalyticsAccountIntelligenceEngine.normalizeBankName(tx.bankName).lowercased()
            if normLow == "airtel payments bank" || normLow == "paytm payments bank" {
                verifiedPaymentsBanks.insert(normLow)
            }
        }
        let before = bankBalances.count
        bankBalances.removeAll { bal in
            if AnalyticsAccountIntelligenceEngine.isPrefixedNonBankBalance(bal.bankName) { return false }
            let normLow = AnalyticsAccountIntelligenceEngine.normalizeBankName(bal.bankName).lowercased()
            let hasManualStart = bal.notes.localizedCaseInsensitiveContains(AnalyticsAccountIntelligenceEngine.manualStartMarker) ||
                bal.startingBalance != 0.0
            return (normLow == "airtel payments bank" || normLow == "paytm payments bank") &&
                !hasManualStart &&
                !verifiedPaymentsBanks.contains(normLow)
        }
        let removed = before - bankBalances.count
        if removed > 0 { persistBankBalances() }
        return removed
    }

    public func runAiCleanupForExistingData() async {
        guard !isAiCleanupRunning else { return }
        isAiCleanupRunning = true
        defer { isAiCleanupRunning = false }
        let updated = await reconcileAccountsWithAi(maxItems: 100, forceRescan: true)
        let pruned = pruneStaleUnverifiedPaymentsBalances()
        var parts: [String] = []
        if updated > 0 { parts.append("\(updated) txn(s) updated") }
        if pruned > 0 { parts.append("\(pruned) stale account(s) removed") }
        apiStatusMessage = parts.isEmpty
            ? "AI checked existing data — everything is clean."
            : "AI cleaned: \(parts.joined(separator: ", "))."
    }

    public func reconcileAccountsWithAi(maxItems: Int = 8, forceRescan: Bool = false) async -> Int {
        let hints = AdaptiveLearningEngine.buildLlmPromptHints(
            rules: learnedRules,
            recentTransactions: allBankTransactions
        )
        var updatedCount = 0
        var historyChanged = false
        var processed = 0

        let nonRetailNames: Set<String> = ["nps account", "epf account", "ppf account"]
        var verifiedRetailCounts: [String: (name: String, last4s: Set<String>)] = [:]
        for item in allBankTransactions where !item.isDuplicate && !item.isIncorrect && item.amount > 0 {
            if isStalePaymentsBankOrRetirementMismatch(item) { continue }
            let norm = AnalyticsAccountIntelligenceEngine.normalizeBankName(item.bankName)
            let normLow = norm.lowercased()
            if norm.isEmpty || FinMoneyOnDeviceSlm.isGenericBankLabel(norm) || nonRetailNames.contains(normLow) { continue }
            if !AnalyticsAccountIntelligenceEngine.isKnownBankIssuer(norm) { continue }
            var entry = verifiedRetailCounts[normLow] ?? (name: norm, last4s: [])
            let digits = item.accountNumberLast4.filter(\.isNumber)
            if digits.count >= 4 { entry.last4s.insert(String(digits.suffix(4))) }
            verifiedRetailCounts[normLow] = entry
        }
        let singleActiveRetailBank: (name: String, last4: String)? = verifiedRetailCounts.count == 1
            ? verifiedRetailCounts.values.first.map { ($0.name, $0.last4s.count == 1 ? ($0.last4s.first ?? "") : "") }
            : nil

        func needsReconcile(_ tx: BankTransactionRecord) -> Bool {
            if tx.isIncorrect { return false }
            if tx.originalText.lowercased().contains("[inst:") { return false }
            return forceRescan ||
                FinMoneyOnDeviceSlm.isGenericBankLabel(tx.bankName) ||
                isStalePaymentsBankOrRetirementMismatch(tx) ||
                tx.accountNumberLast4.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ||
                FinMoneyOnDeviceSlm.hasAmbiguousCardCue(rawText: tx.originalText, classification: tx.classification) ||
                FinMoneyOnDeviceSlm.hasAmbiguousCardCue(rawText: tx.merchant, classification: tx.classification)
        }

        func applyDeterministicPeerAndAccountGuard(_ tx: inout BankTransactionRecord) {
            let isPeerSender = AnalyticsAccountIntelligenceEngine.isRepeatedPersonSenderTitle(tx.bankName)
            let mLow = tx.merchant.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            let isYouPeer = mLow.hasPrefix("you ") || mLow.hasPrefix("paid to ") || mLow.hasPrefix("sent to ")
            if isPeerSender || (isYouPeer && !AnalyticsAccountIntelligenceEngine.isKnownBankIssuer(tx.bankName)) {
                tx.classification = "Peer Transfer"
                if tx.category.isEmpty || tx.category == "GENERAL" {
                    tx.category = DebitCategory.peerTransfer.rawValue
                }
                let cleaned = AnalyticsAccountIntelligenceEngine.cleanP2pDisplayName(tx.merchant)
                if !cleaned.isEmpty {
                    tx.merchant = cleaned
                } else {
                    let fromBank = AnalyticsAccountIntelligenceEngine.cleanP2pDisplayName(tx.bankName)
                    if !fromBank.isEmpty { tx.merchant = fromBank }
                }
            } else if let retail = singleActiveRetailBank {
                let clsLow = tx.classification.lowercased()
                let isPeerOrCard = clsLow.contains("peer") || clsLow.contains("p2p") ||
                    clsLow.contains("credit") || (clsLow.contains("debit") && clsLow.contains("card")) ||
                    tx.category.caseInsensitiveCompare(DebitCategory.peerTransfer.rawValue) == .orderedSame
                if !isPeerOrCard && FinMoneyOnDeviceSlm.isGenericBankLabel(tx.bankName) {
                    tx.bankName = retail.name
                    if tx.accountNumberLast4.isEmpty && !retail.last4.isEmpty {
                        tx.accountNumberLast4 = retail.last4
                    }
                }
            }
        }

        func syncLinkedDebitCardFlags(for tx: BankTransactionRecord) {
            let clsLower = tx.classification.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            let isPeer = clsLower.contains("peer") || clsLower.contains("p2p") ||
                tx.category.caseInsensitiveCompare(DebitCategory.peerTransfer.rawValue) == .orderedSame
            let isCreditCard = !isPeer && clsLower.contains("credit")
            let isDebitCard = !isPeer && clsLower.contains("debit") && clsLower.contains("card")
            let isNonCard = isPeer || (!isCreditCard && !isDebitCard)
            let token = "bankTx:\(tx.cloudId)"
            let idToken = "bankTx:\(tx.id)"
            for i in debits.indices {
                if debits[i].notes.contains(token) || debits[i].notes.contains(idToken) {
                    if isNonCard && (debits[i].isPaidViaDebitCard || debits[i].isPaidViaCreditCard) {
                        debits[i].isPaidViaDebitCard = false
                        debits[i].isPaidViaCreditCard = false
                    } else if isCreditCard && (!debits[i].isPaidViaCreditCard || debits[i].isPaidViaDebitCard) {
                        debits[i].isPaidViaCreditCard = true
                        debits[i].isPaidViaDebitCard = false
                    } else if isDebitCard && (!debits[i].isPaidViaDebitCard || debits[i].isPaidViaCreditCard) {
                        debits[i].isPaidViaDebitCard = true
                        debits[i].isPaidViaCreditCard = false
                    }
                }
            }
        }

        var pendingToRemove: Set<Int64> = []
        for idx in pendingBankTransactions.indices {
            guard processed < maxItems else { break }
            let tx = pendingBankTransactions[idx]
            guard needsReconcile(tx) else { continue }
            processed += 1
            let safeSender = isStalePaymentsBankOrRetirementMismatch(tx) ? "" : tx.bankName
            guard let parsed = try? await FinMoneyOnDeviceSlm.shared.parseBankMessage(
                rawText: tx.originalText,
                senderOrTitle: safeSender,
                learnedHints: hints
            ) else { continue }
            if parsed.prediction.isInvalidEntry {
                pendingToRemove.insert(tx.id)
                updatedCount += 1
                continue
            }
            if let rec = parsed.transactionRecord {
                var updated = tx
                if !rec.bankName.isEmpty && !FinMoneyOnDeviceSlm.isGenericBankLabel(rec.bankName) {
                    updated.bankName = rec.bankName
                }
                if updated.accountNumberLast4.isEmpty && !rec.accountNumberLast4.isEmpty {
                    updated.accountNumberLast4 = rec.accountNumberLast4
                }
                if !rec.classification.isEmpty {
                    updated.classification = rec.classification
                }
                if updated.category.isEmpty || updated.category == "GENERAL" {
                    updated.category = rec.category
                }
                if updated.merchant.isEmpty || updated.merchant == tx.bankName {
                    updated.merchant = rec.merchant
                }
                applyDeterministicPeerAndAccountGuard(&updated)
                if updated != tx {
                    pendingBankTransactions[idx] = updated
                    updatedCount += 1
                }
            }
        }
        if !pendingToRemove.isEmpty {
            pendingBankTransactions.removeAll { pendingToRemove.contains($0.id) }
        }

        for idx in bankTransactionsHistory.indices {
            guard processed < maxItems else { break }
            let tx = bankTransactionsHistory[idx]
            guard needsReconcile(tx) else { continue }
            processed += 1
            let safeSender = isStalePaymentsBankOrRetirementMismatch(tx) ? "" : tx.bankName
            guard let parsed = try? await FinMoneyOnDeviceSlm.shared.parseBankMessage(
                rawText: tx.originalText,
                senderOrTitle: safeSender,
                learnedHints: hints
            ), let rec = parsed.transactionRecord else { continue }
            // Never auto-delete approved user history; only enrich bank/account/peer/instrument attribution.
            var updated = tx
            if !rec.bankName.isEmpty && !FinMoneyOnDeviceSlm.isGenericBankLabel(rec.bankName) {
                updated.bankName = rec.bankName
            }
            if updated.accountNumberLast4.isEmpty && !rec.accountNumberLast4.isEmpty {
                updated.accountNumberLast4 = rec.accountNumberLast4
            }
            if !rec.classification.isEmpty {
                updated.classification = rec.classification
            }
            applyDeterministicPeerAndAccountGuard(&updated)
            if updated != tx {
                bankTransactionsHistory[idx] = updated
                historyChanged = true
                updatedCount += 1
            }
            syncLinkedDebitCardFlags(for: updated)
        }

        if historyChanged {
            persistBankHistory()
        }
        return updatedCount
    }

    // MARK: - Transaction-Level Instrument Reassignment

    public func reassignBankTransactionInstrument(
        _ tx: BankTransactionRecord,
        type: TransactionInstrumentType,
        name: String,
        last4: String = ""
    ) {
        let cleanName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanLast4 = type == .peerTransfer ? "" : String(last4.filter(\.isNumber).suffix(4))
        let newClass: String = {
            switch type {
            case .bankAccount: return "Bank"
            case .creditCard: return "Credit Card"
            case .debitCard: return "Debit Card"
            case .peerTransfer: return "Peer Transfer"
            }
        }()
        let newOriginal = AnalyticsAccountIntelligenceEngine.upsertInstrumentTagInNotes(
            tx.originalText,
            type: type,
            name: cleanName,
            last4: cleanLast4
        )
        var updated = tx
        updated.classification = newClass
        updated.bankName = (type == .peerTransfer && !AnalyticsAccountIntelligenceEngine.isKnownBankIssuer(tx.bankName))
            ? "P2P Transfer"
            : (cleanName.isEmpty ? tx.bankName : cleanName)
        if type != .peerTransfer {
            updated.accountNumberLast4 = cleanLast4
        }
        if type == .peerTransfer {
            updated.category = DebitCategory.peerTransfer.rawValue
            if !cleanName.isEmpty { updated.merchant = cleanName }
        }
        updated.originalText = newOriginal

        if let idx = pendingBankTransactions.firstIndex(where: { $0.id == tx.id }) {
            pendingBankTransactions[idx] = updated
        }
        if let idx = bankTransactionsHistory.firstIndex(where: { $0.id == tx.id }) {
            bankTransactionsHistory[idx] = updated
            persistBankHistory()
        }

        let idToken = "bankTx:\(tx.id)".lowercased()
        let cloudToken = tx.cloudId.isEmpty ? "" : "bankTx:\(tx.cloudId)".lowercased()
        for i in debits.indices {
            let nLow = debits[i].notes.lowercased()
            if nLow.contains(idToken) || (!cloudToken.isEmpty && nLow.contains(cloudToken)) {
                debits[i].isPaidViaCreditCard = (type == .creditCard)
                debits[i].isPaidViaDebitCard = (type == .debitCard)
                if type == .peerTransfer { debits[i].category = DebitCategory.peerTransfer.rawValue }
                debits[i].notes = AnalyticsAccountIntelligenceEngine.upsertInstrumentTagInNotes(
                    debits[i].notes, type: type, name: cleanName, last4: cleanLast4
                )
            }
        }
        let tag = AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(type: type, name: cleanName, last4: cleanLast4)
        for i in incomeSources.indices {
            let iLow = incomeSources[i].id.lowercased()
            if iLow.contains(idToken) || (!cloudToken.isEmpty && iLow.contains(cloudToken)) {
                incomeSources[i].instrumentTag = tag
                if type == .peerTransfer { incomeSources[i].category = DebitCategory.peerTransfer.rawValue }
            }
        }
    }

    public func reassignDebitInstrument(
        _ item: DebitItem,
        type: TransactionInstrumentType,
        name: String,
        last4: String = ""
    ) {
        let cleanName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanLast4 = type == .peerTransfer ? "" : String(last4.filter(\.isNumber).suffix(4))
        guard let idx = debits.firstIndex(where: { $0.id == item.id }) else { return }
        var updated = debits[idx]
        updated.isPaidViaCreditCard = (type == .creditCard)
        updated.isPaidViaDebitCard = (type == .debitCard)
        if type == .peerTransfer { updated.category = DebitCategory.peerTransfer.rawValue }
        updated.notes = AnalyticsAccountIntelligenceEngine.upsertInstrumentTagInNotes(
            updated.notes, type: type, name: cleanName, last4: cleanLast4
        )
        debits[idx] = updated

        if let tx = findLinkedBankTx(forNotes: updated.notes) {
            reassignBankTransactionInstrument(tx, type: type, name: cleanName, last4: cleanLast4)
        }
    }

    public func reassignIncomeInstrument(
        _ item: IncomeSource,
        type: TransactionInstrumentType,
        name: String,
        last4: String = ""
    ) {
        let cleanName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanLast4 = type == .peerTransfer ? "" : String(last4.filter(\.isNumber).suffix(4))
        let tag = AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(type: type, name: cleanName, last4: cleanLast4)
        if let idx = incomeSources.firstIndex(where: { $0.id == item.id }) {
            incomeSources[idx].instrumentTag = tag
            if type == .peerTransfer { incomeSources[idx].category = DebitCategory.peerTransfer.rawValue }
        }
        if let tx = findLinkedBankTx(forNotes: item.id) {
            reassignBankTransactionInstrument(tx, type: type, name: cleanName, last4: cleanLast4)
        }
    }

    public func reassignInstrumentTxItem(
        _ item: InstrumentTxItem,
        type: TransactionInstrumentType,
        name: String,
        last4: String = ""
    ) {
        if let bankTxId = item.bankTxId,
           let tx = allBankTransactions.first(where: { $0.id == bankTxId }) {
            reassignBankTransactionInstrument(tx, type: type, name: name, last4: last4)
        } else if let debitId = item.debitId,
                  let debit = debits.first(where: { $0.id == debitId }) {
            reassignDebitInstrument(debit, type: type, name: name, last4: last4)
        } else if let incomeId = item.incomeId,
                  let income = incomeSources.first(where: { $0.id == incomeId }) {
            reassignIncomeInstrument(income, type: type, name: name, last4: last4)
        }
    }

    public func findLinkedBankTx(forNotes text: String) -> BankTransactionRecord? {
        guard let range = text.range(of: #"banktx:([A-Za-z0-9_\-]+)"#, options: [.regularExpression, .caseInsensitive]) else {
            return nil
        }
        let token = text[range].replacingOccurrences(of: "banktx:", with: "", options: .caseInsensitive).lowercased()
        return allBankTransactions.first {
            String($0.id).lowercased() == token || $0.cloudId.lowercased() == token
        }
    }
}
