import Foundation

// MARK: - Categories

public enum DebitCategory: String, Codable, CaseIterable {
    case groceries = "GROCERIES"
    case utilities = "UTILITIES"
    case rent = "RENT"
    case emi = "EMI"
    case loan = "LOAN"
    case subscription = "SUBSCRIPTION"
    case dining = "DINING"
    case transport = "TRANSPORT"
    case shopping = "SHOPPING"
    case investment = "INVESTMENT"
    case general = "GENERAL"
    case chit = "CHIT"
    case insurance = "INSURANCE"
    case schoolFees = "SCHOOL_FEES"
    case hostelFees = "HOSTEL_FEES"
    case maid = "MAID"
    case maintenance = "MAINTENANCE"
    case electricity = "ELECTRICITY"
    case internet = "INTERNET"
    case recharge = "RECHARGE"
    case outsideFood = "OUTSIDE_FOOD"
    case milk = "MILK"
    case newspaper = "NEWSPAPER"
    case ott = "OTT"
    case pharmacy = "PHARMACY"
    case hospital = "HOSPITAL"
    case travel = "TRAVEL"
    case tours = "TOURS"
    case fuel = "FUEL"
    case saving = "SAVING"
    case debtRepay = "DEBT_REPAY"
    case lending = "LENDING"
    case donation = "DONATION"
    case selfTransfer = "SELF_TRANSFER"
    case peerTransfer = "PEER_TRANSFER"
    case custom = "CUSTOM"
}

public enum IncomeCategory: String, Codable, CaseIterable {
    case salary = "SALARY"
    case freelance = "FREELANCE"
    case business = "BUSINESS"
    case rent = "RENT"
    case investment = "INVESTMENT"
    case dividend = "DIVIDEND"
    case refund = "REFUND"
    case gift = "GIFT"
    case other = "OTHER"
}

// MARK: - Core Financial Models (mirrors FinModels.kt & firebase-blueprint.json)

public struct UserProfile: Codable, Identifiable, Equatable {
    public var id: String { userId }
    public var userId: String
    public var name: String
    public var email: String
    public var phoneNumber: String
    public var profilePicUri: String?
    public var isOtpVerified: Bool
    public var isEmailVerified: Bool
    public var monthlyBudget: Double
    public var currencySymbol: String
    public var createdAt: Int64
    public var lastLoginAt: Int64

    public init(
        userId: String = "user_default",
        name: String = "You",
        email: String = "",
        phoneNumber: String = "",
        profilePicUri: String? = nil,
        isOtpVerified: Bool = false,
        isEmailVerified: Bool = false,
        monthlyBudget: Double = 0.0,
        currencySymbol: String = "₹",
        createdAt: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        lastLoginAt: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) {
        self.userId = userId
        self.name = name
        self.email = email
        self.phoneNumber = phoneNumber
        self.profilePicUri = profilePicUri
        self.isOtpVerified = isOtpVerified
        self.isEmailVerified = isEmailVerified
        self.monthlyBudget = monthlyBudget
        self.currencySymbol = currencySymbol
        self.createdAt = createdAt
        self.lastLoginAt = lastLoginAt
    }
}

public struct IncomeSource: Codable, Identifiable, Equatable {
    public var id: String
    public var title: String
    public var name: String
    public var amount: Double
    public var category: String
    public var isReceived: Bool
    public var isRecurring: Bool
    public var receivedDateTimestamp: Int64?
    public var sourceMonth: Int
    public var sourceYear: Int
    public var instrumentTag: String?

    public init(
        id: String = UUID().uuidString,
        title: String = "",
        name: String = "",
        amount: Double = 0.0,
        category: String = "General",
        isReceived: Bool = false,
        isRecurring: Bool = false,
        receivedDateTimestamp: Int64? = nil,
        sourceMonth: Int = 0,
        sourceYear: Int = 0,
        instrumentTag: String? = nil
    ) {
        self.id = id
        self.title = title
        self.name = name
        self.amount = amount
        self.category = category
        self.isReceived = isReceived
        self.isRecurring = isRecurring
        self.receivedDateTimestamp = receivedDateTimestamp
        self.sourceMonth = sourceMonth
        self.sourceYear = sourceYear
        self.instrumentTag = instrumentTag
    }
}

public struct DebitItem: Codable, Identifiable, Equatable {
    public var id: Int64
    public var userId: String
    public var cloudId: String
    public var month: Int
    public var year: Int
    public var monthYear: String
    public var category: String
    public var title: String
    public var amount: Double
    public var dueDateDay: Int
    public var isPaid: Bool
    public var isPaidViaDebitCard: Bool
    public var isPaidViaCreditCard: Bool
    public var paidDateTimestamp: Int64?
    public var interestRatePercent: Double
    public var notes: String
    public var customCategoryName: String
    public var principalAmount: Double
    public var interestRate: Double
    public var totalTenureMonths: Int
    public var currentMonthTenure: Int
    public var isRecurring: Bool
    public var tags: String
    public var createdAt: Int64

    public init(
        id: Int64 = 0,
        userId: String = "",
        cloudId: String = UUID().uuidString,
        month: Int = 10,
        year: Int = 2026,
        monthYear: String = "2026-10",
        category: String = "General",
        title: String = "",
        amount: Double = 0.0,
        dueDateDay: Int = 1,
        isPaid: Bool = false,
        isPaidViaDebitCard: Bool = false,
        isPaidViaCreditCard: Bool = false,
        paidDateTimestamp: Int64? = nil,
        interestRatePercent: Double = 0.0,
        notes: String = "",
        customCategoryName: String = "",
        principalAmount: Double = 0.0,
        interestRate: Double = 0.0,
        totalTenureMonths: Int = 0,
        currentMonthTenure: Int = 0,
        isRecurring: Bool = false,
        tags: String = "",
        createdAt: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) {
        self.id = id
        self.userId = userId
        self.cloudId = cloudId
        self.month = month
        self.year = year
        self.monthYear = monthYear
        self.category = category
        self.title = title
        self.amount = amount
        self.dueDateDay = dueDateDay
        self.isPaid = isPaid
        self.isPaidViaDebitCard = isPaidViaDebitCard
        self.isPaidViaCreditCard = isPaidViaCreditCard
        self.paidDateTimestamp = paidDateTimestamp
        self.interestRatePercent = interestRatePercent
        self.notes = notes
        self.customCategoryName = customCategoryName
        self.principalAmount = principalAmount
        self.interestRate = interestRate
        self.totalTenureMonths = totalTenureMonths
        self.currentMonthTenure = currentMonthTenure
        self.isRecurring = isRecurring
        self.tags = tags
        self.createdAt = createdAt
    }

    public var displayTitle: String {
        let trimmed = title.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty,
           trimmed.caseInsensitiveCompare(category) != .orderedSame,
           trimmed.caseInsensitiveCompare("General") != .orderedSame,
           trimmed.caseInsensitiveCompare("Custom") != .orderedSame {
            return trimmed
        }
        let customSub = customCategoryName.trimmingCharacters(in: .whitespacesAndNewlines)
        if !customSub.isEmpty,
           customSub.caseInsensitiveCompare("Custom") != .orderedSame,
           customSub.caseInsensitiveCompare(category) != .orderedSame {
            return customSub
        }
        if category.caseInsensitiveCompare("CUSTOM") == .orderedSame {
            return customSub.isEmpty ? "Custom" : customSub
        }
        return category.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "General" : category
    }

    public var isActualCreditCardTransaction: Bool {
        isPaidViaCreditCard || category.caseInsensitiveCompare("Credit Card") == .orderedSame
    }

    public var tagList: [String] {
        tags.split(separator: ",")
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: "#", with: "") }
            .filter { !$0.isEmpty }
    }
}

public struct CategorySummary: Codable, Identifiable, Equatable {
    public var id: String { categoryKey.isEmpty ? categoryName : categoryKey }
    public var categoryName: String
    public var categoryKey: String
    public var iconKey: String
    public var totalAmount: Double
    public var paidAmount: Double
    public var yetToPayAmount: Double
    public var itemCount: Int
    public var paidCount: Int
    public var percentage: Double
    public var colorHex: String

    public init(
        categoryName: String,
        categoryKey: String = "",
        iconKey: String = "",
        totalAmount: Double,
        paidAmount: Double,
        yetToPayAmount: Double,
        itemCount: Int,
        paidCount: Int,
        percentage: Double,
        colorHex: String = "#059669"
    ) {
        self.categoryName = categoryName
        self.categoryKey = categoryKey.isEmpty ? categoryName : categoryKey
        self.iconKey = iconKey
        self.totalAmount = totalAmount
        self.paidAmount = paidAmount
        self.yetToPayAmount = yetToPayAmount
        self.itemCount = itemCount
        self.paidCount = paidCount
        self.percentage = percentage
        self.colorHex = colorHex
    }
}

public struct CustomCategory: Codable, Identifiable, Equatable {
    public var id: Int64
    public var userId: String
    public var name: String
    public var iconName: String
    public var colorHex: String

    public init(id: Int64 = 0, userId: String = "", name: String, iconName: String = "tag", colorHex: String = "#059669") {
        self.id = id
        self.userId = userId
        self.name = name
        self.iconName = iconName
        self.colorHex = colorHex
    }
}

// MARK: - Lent & Borrow Models

public enum LoanLedgerKind: String, Codable {
    case additional = "ADDITIONAL"
    case clearing = "CLEARING"
}

public enum LoanType: String, Codable {
    case lent = "LENT"
    case borrowed = "BORROWED"
    case given = "GIVEN"
    case taken = "TAKEN"
}

public enum LoanApprovalStatus: String, Codable {
    case pending = "PENDING"
    case mutualApproved = "MUTUAL_APPROVED"
    case approved = "APPROVED"
    case settled = "SETTLED"
    case rejected = "REJECTED"
    case pendingApproval = "PENDING_APPROVAL"
    case pendingSettlement = "PENDING_SETTLEMENT"

    public var label: String {
        switch self {
        case .pending, .pendingApproval: return "Pending for Approval"
        case .pendingSettlement: return "Pending Close Confirmation"
        case .mutualApproved, .approved: return "Mutually Agreed"
        case .settled: return "Closed"
        case .rejected: return "Declined"
        }
    }
}

public struct LoanTransaction: Codable, Identifiable, Equatable {
    public var id: Int64
    public var userId: String
    public var creatorPhone: String
    public var cloudId: String
    public var personName: String
    public var personContact: String
    public var type: LoanType
    public var totalAmount: Double
    public var settledAmount: Double
    public var paidAmount: Double
    public var outstandingAmount: Double
    public var interestRatePercent: Double
    public var startDateTimestamp: Int64
    public var counterpartyName: String
    public var counterpartyContact: String
    public var status: LoanApprovalStatus
    public var counterpartyApproved: Bool
    public var createdAt: Int64
    public var dueDateTimestamp: Int64?
    public var notes: String
    public var amendmentPending: Bool
    public var deletePending: Bool
    public var deleteRequestedByPhone: String
    public var actionRequestedByPhone: String

    public init(
        id: Int64 = 0,
        userId: String = "",
        creatorPhone: String = "",
        cloudId: String = UUID().uuidString,
        personName: String = "",
        personContact: String = "",
        type: LoanType = .lent,
        totalAmount: Double = 0.0,
        settledAmount: Double = 0.0,
        paidAmount: Double = 0.0,
        outstandingAmount: Double = 0.0,
        interestRatePercent: Double = 0.0,
        startDateTimestamp: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        counterpartyName: String = "",
        counterpartyContact: String = "",
        status: LoanApprovalStatus = .pending,
        counterpartyApproved: Bool = false,
        createdAt: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        dueDateTimestamp: Int64? = nil,
        notes: String = "",
        amendmentPending: Bool = false,
        deletePending: Bool = false,
        deleteRequestedByPhone: String = "",
        actionRequestedByPhone: String = ""
    ) {
        self.id = id
        self.userId = userId
        self.creatorPhone = creatorPhone
        self.cloudId = cloudId
        self.personName = personName
        self.personContact = personContact
        self.type = type
        self.totalAmount = totalAmount
        self.settledAmount = settledAmount
        self.paidAmount = paidAmount
        self.outstandingAmount = outstandingAmount
        self.interestRatePercent = interestRatePercent
        self.startDateTimestamp = startDateTimestamp
        self.counterpartyName = counterpartyName
        self.counterpartyContact = counterpartyContact
        self.status = status
        self.counterpartyApproved = counterpartyApproved
        self.createdAt = createdAt
        self.dueDateTimestamp = dueDateTimestamp
        self.notes = notes
        self.amendmentPending = amendmentPending
        self.deletePending = deletePending
        self.deleteRequestedByPhone = deleteRequestedByPhone
        self.actionRequestedByPhone = actionRequestedByPhone
    }
}

public struct LoanLedgerEntry: Codable, Identifiable, Equatable {
    public var id: Int64
    public var loanId: Int64
    public var userId: String
    public var proposerPhone: String
    public var proposerIsCreator: Bool
    public var kind: LoanLedgerKind
    public var amount: Double
    public var notes: String
    public var amendmentPending: Bool
    public var status: LoanApprovalStatus
    public var createdAt: Int64

    public init(
        id: Int64 = 0,
        loanId: Int64 = 0,
        userId: String = "",
        proposerPhone: String = "",
        proposerIsCreator: Bool = true,
        kind: LoanLedgerKind = .clearing,
        amount: Double = 0.0,
        notes: String = "",
        amendmentPending: Bool = false,
        status: LoanApprovalStatus = .pendingApproval,
        createdAt: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) {
        self.id = id
        self.loanId = loanId
        self.userId = userId
        self.proposerPhone = proposerPhone
        self.proposerIsCreator = proposerIsCreator
        self.kind = kind
        self.amount = amount
        self.notes = notes
        self.amendmentPending = amendmentPending
        self.status = status
        self.createdAt = createdAt
    }
}

// MARK: - Notifications & Bank Transactions

public struct AppNotification: Codable, Identifiable, Equatable {
    public var id: Int64
    public var cloudId: String
    public var title: String
    public var message: String
    public var timestamp: Int64
    public var type: String
    public var actionType: String
    public var isRead: Bool
    public var relatedLoanId: Int64?

    public init(
        id: Int64 = 0,
        cloudId: String = UUID().uuidString,
        title: String,
        message: String,
        timestamp: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        type: String = "GENERAL",
        actionType: String = "NONE",
        isRead: Bool = false,
        relatedLoanId: Int64? = nil
    ) {
        self.id = id
        self.cloudId = cloudId
        self.title = title
        self.message = message
        self.timestamp = timestamp
        self.type = type
        self.actionType = actionType
        self.isRead = isRead
        self.relatedLoanId = relatedLoanId
    }
}

public struct BankTransactionRecord: Codable, Identifiable, Equatable {
    public var id: Int64
    public var cloudId: String
    public var bankName: String
    public var accountNumberLast4: String
    public var amount: Double
    public var availableBalance: Double
    public var merchant: String
    public var type: String
    public var classification: String
    public var category: String
    public var referenceNumber: String
    public var isDuplicate: Bool
    public var duplicateReason: String?
    public var timestamp: Int64
    public var originalText: String
    public var status: String
    public var isConfirmed: Bool
    public var isIncorrect: Bool

    public init(
        id: Int64 = 0,
        cloudId: String = UUID().uuidString,
        bankName: String = "",
        accountNumberLast4: String = "",
        amount: Double = 0.0,
        availableBalance: Double = 0.0,
        merchant: String = "",
        type: String = "DEBIT",
        classification: String = "Bank",
        category: String = "General",
        referenceNumber: String = "",
        isDuplicate: Bool = false,
        duplicateReason: String? = nil,
        timestamp: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        originalText: String = "",
        status: String = "PENDING",
        isConfirmed: Bool = false,
        isIncorrect: Bool = false
    ) {
        self.id = id
        self.cloudId = cloudId
        self.bankName = bankName
        self.accountNumberLast4 = accountNumberLast4
        self.amount = amount
        self.availableBalance = availableBalance
        self.merchant = merchant
        self.type = type
        self.classification = classification
        self.category = category
        self.referenceNumber = referenceNumber
        self.isDuplicate = isDuplicate
        self.duplicateReason = duplicateReason
        self.timestamp = timestamp
        self.originalText = originalText
        self.status = status
        self.isConfirmed = isConfirmed
        self.isIncorrect = isIncorrect
    }

    public var isCreditCardRecord: Bool {
        if classification.caseInsensitiveCompare("Credit Card") == .orderedSame { return true }
        let combined = "\(bankName) \(originalText)".lowercased()
        if combined.contains("debit card") { return false }
        return combined.contains("credit card") || combined.contains("cc xx") || combined.contains("amex") || combined.contains("diners")
    }
}

public struct BankBalanceItem: Codable, Identifiable, Equatable {
    public var id: String { "\(bankName.lowercased())|\(accountNumberLast4)" }
    public var bankName: String
    public var accountNumberLast4: String
    public var startingBalance: Double
    public var availableBalance: Double
    public var endingBalance: Double
    public var notes: String
    public var lastUpdatedTimestamp: Int64

    enum CodingKeys: String, CodingKey {
        case bankName, accountNumberLast4, startingBalance, availableBalance, endingBalance, notes, lastUpdatedTimestamp
    }

    public init(
        bankName: String = "",
        accountNumberLast4: String = "",
        startingBalance: Double = 0.0,
        availableBalance: Double = 0.0,
        endingBalance: Double = 0.0,
        notes: String = "",
        lastUpdatedTimestamp: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) {
        self.bankName = bankName
        self.accountNumberLast4 = accountNumberLast4
        self.startingBalance = startingBalance
        self.availableBalance = availableBalance
        self.endingBalance = endingBalance
        self.notes = notes
        self.lastUpdatedTimestamp = lastUpdatedTimestamp
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.bankName = try c.decodeIfPresent(String.self, forKey: .bankName) ?? ""
        self.accountNumberLast4 = try c.decodeIfPresent(String.self, forKey: .accountNumberLast4) ?? ""
        self.startingBalance = try c.decodeIfPresent(Double.self, forKey: .startingBalance) ?? 0.0
        self.availableBalance = try c.decodeIfPresent(Double.self, forKey: .availableBalance) ?? 0.0
        self.endingBalance = try c.decodeIfPresent(Double.self, forKey: .endingBalance) ?? 0.0
        self.notes = try c.decodeIfPresent(String.self, forKey: .notes) ?? ""
        self.lastUpdatedTimestamp = try c.decodeIfPresent(Int64.self, forKey: .lastUpdatedTimestamp) ?? Int64(Date().timeIntervalSince1970 * 1000)
    }
}

public struct LearnedTransactionRule: Codable, Identifiable, Equatable {
    public var id: Int64
    public var userId: String
    public var patternKey: String
    public var merchantDisplayName: String
    public var matchType: String
    public var learnedCategory: String
    public var learnedCustomCategoryName: String
    public var learnedTitle: String
    public var learnedTags: String
    public var isAutoIgnored: Bool
    public var rejectCount: Int
    public var approveCount: Int
    public var editCount: Int
    public var notes: String
    public var lastAppliedTimestamp: Int64
    public var updatedAt: Int64

    public init(
        id: Int64 = 0,
        userId: String = "",
        patternKey: String = "",
        merchantDisplayName: String = "",
        matchType: String = "MERCHANT",
        learnedCategory: String = "GENERAL",
        learnedCustomCategoryName: String = "",
        learnedTitle: String = "",
        learnedTags: String = "",
        isAutoIgnored: Bool = false,
        rejectCount: Int = 0,
        approveCount: Int = 0,
        editCount: Int = 0,
        notes: String = "",
        lastAppliedTimestamp: Int64 = 0,
        updatedAt: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) {
        self.id = id
        self.userId = userId
        self.patternKey = patternKey
        self.merchantDisplayName = merchantDisplayName
        self.matchType = matchType
        self.learnedCategory = learnedCategory
        self.learnedCustomCategoryName = learnedCustomCategoryName
        self.learnedTitle = learnedTitle
        self.learnedTags = learnedTags
        self.isAutoIgnored = isAutoIgnored
        self.rejectCount = rejectCount
        self.approveCount = approveCount
        self.editCount = editCount
        self.notes = notes
        self.lastAppliedTimestamp = lastAppliedTimestamp
        self.updatedAt = updatedAt
    }
}

// MARK: - Merchant247 Shared Service Models

public enum Merchant247ServiceType: String, Codable, CaseIterable, Identifiable {
    case bbps = "bbps"
    case highCommissionBbps = "high_commission_bbps"
    case mobileRecharge = "mobile_recharge"
    case cibilReport = "cibil_report"

    public var id: String { rawValue }

    public var title: String {
        switch self {
        case .bbps: return "BBPS Bill Pay"
        case .highCommissionBbps: return "High Commission BBPS"
        case .mobileRecharge: return "Mobile Recharge"
        case .cibilReport: return "CIBIL Report"
        }
    }

    public var subtitle: String {
        switch self {
        case .bbps: return "NPCI Bharat Bill Payment"
        case .highCommissionBbps: return "Offline BBPS Bill Pay"
        case .mobileRecharge: return "Prepaid Operators & Plans"
        case .cibilReport: return "Credit Score & Bureau Report"
        }
    }

    public var systemImage: String {
        switch self {
        case .bbps: return "bolt.fill"
        case .highCommissionBbps: return "doc.text.fill"
        case .mobileRecharge: return "iphone"
        case .cibilReport: return "shield.checkered"
        }
    }
}

public enum Merchant247TxStatus: String, Codable {
    case pending
    case success
    case failed
    case refunded
    case unknown

    public var isTerminal: Bool {
        self == .success || self == .failed || self == .refunded
    }

    public static func fromWire(_ value: String?) -> Merchant247TxStatus {
        switch (value ?? "").trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
        case "success", "completed", "settled": return .success
        case "pending", "processing", "initiated", "queued": return .pending
        case "failed", "failure", "rejected": return .failed
        case "refunded", "reversed": return .refunded
        default: return .unknown
        }
    }
}

public struct Merchant247WalletBalance: Codable, Equatable {
    public var balance: String
    public var reservedBalance: String
    public var lienAmount: String
    public var availableBalance: String

    enum CodingKeys: String, CodingKey {
        case balance
        case reservedBalance = "reserved_balance"
        case lienAmount = "lien_amount"
        case availableBalance = "available_balance"
    }

    public var availableAmount: Double {
        let raw = availableBalance.replacingOccurrences(of: ",", with: "").trimmingCharacters(in: .whitespaces)
        if let val = Double(raw) { return val }
        let fallback = balance.replacingOccurrences(of: ",", with: "").trimmingCharacters(in: .whitespaces)
        return Double(fallback) ?? 0.0
    }
}
