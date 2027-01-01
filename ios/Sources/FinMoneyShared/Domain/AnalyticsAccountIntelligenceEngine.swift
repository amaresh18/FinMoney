import Foundation

public enum PaymentInstrumentKind: String, Codable, Sendable {
    case creditCard = "CREDIT_CARD"
    case debitCard = "DEBIT_CARD"

    public var label: String {
        switch self {
        case .creditCard: return "Credit Card"
        case .debitCard: return "Debit Card"
        }
    }
}

public enum CardNetwork: String, Codable, Sendable {
    case visa = "VISA"
    case mastercard = "MASTERCARD"
    case rupay = "RUPAY"
    case amex = "AMEX"
    case unknown = "UNKNOWN"

    public var label: String {
        switch self {
        case .visa: return "VISA"
        case .mastercard: return "Mastercard"
        case .rupay: return "RuPay"
        case .amex: return "AMEX"
        case .unknown: return ""
        }
    }
}

public enum TransactionInstrumentType: String, Codable, Sendable, CaseIterable, Identifiable {
    case bankAccount = "BANK_ACCOUNT"
    case creditCard = "CREDIT_CARD"
    case debitCard = "DEBIT_CARD"
    case peerTransfer = "PEER_TRANSFER"

    public var id: String { rawValue }

    public var label: String {
        switch self {
        case .bankAccount: return "Bank Account"
        case .creditCard: return "Credit Card"
        case .debitCard: return "Debit Card"
        case .peerTransfer: return "Peer to Peer"
        }
    }

    public var shortLabel: String {
        switch self {
        case .bankAccount: return "Account"
        case .creditCard: return "Credit Card"
        case .debitCard: return "Debit Card"
        case .peerTransfer: return "P2P"
        }
    }
}

public struct ResolvedTransactionInstrument: Sendable, Equatable {
    public let type: TransactionInstrumentType
    public let name: String
    public let last4: String
    public let isExplicitOverride: Bool

    public init(type: TransactionInstrumentType, name: String, last4: String = "", isExplicitOverride: Bool = false) {
        self.type = type
        self.name = name
        self.last4 = last4
        self.isExplicitOverride = isExplicitOverride
    }

    public var displayLabel: String {
        switch type {
        case .peerTransfer:
            return name.isEmpty ? "P2P" : "P2P · \(name)"
        case .creditCard:
            let base = name.isEmpty ? "Credit Card" : name
            return last4.isEmpty ? "\(base) CC" : "\(base) ••\(last4)"
        case .debitCard:
            let base = name.isEmpty ? "Debit Card" : name
            return last4.isEmpty ? "\(base) DC" : "\(base) ••\(last4)"
        case .bankAccount:
            let base = name.isEmpty ? "Bank" : name
            return last4.isEmpty ? base : "\(base) ••\(last4)"
        }
    }
}

public struct InstrumentTxItem: Identifiable, Sendable, Equatable {
    public let id: String
    public let title: String
    public let subtitle: String
    public let amount: Double
    public let isCredit: Bool
    public let timestamp: Int64
    public let statusLabel: String
    public let bankTxId: Int64?
    public let debitId: Int64?
    public let incomeId: String?
    public let instrumentType: TransactionInstrumentType
    public let instrumentName: String
    public let instrumentLast4: String

    public init(
        id: String,
        title: String,
        subtitle: String,
        amount: Double,
        isCredit: Bool,
        timestamp: Int64,
        statusLabel: String,
        bankTxId: Int64? = nil,
        debitId: Int64? = nil,
        incomeId: String? = nil,
        instrumentType: TransactionInstrumentType = .bankAccount,
        instrumentName: String = "",
        instrumentLast4: String = ""
    ) {
        self.id = id
        self.title = title
        self.subtitle = subtitle
        self.amount = amount
        self.isCredit = isCredit
        self.timestamp = timestamp
        self.statusLabel = statusLabel
        self.bankTxId = bankTxId
        self.debitId = debitId
        self.incomeId = incomeId
        self.instrumentType = instrumentType
        self.instrumentName = instrumentName
        self.instrumentLast4 = instrumentLast4
    }
}

public struct DetectedCardSummary: Identifiable, Sendable, Equatable {
    public var id: String { key }
    public let key: String
    public let issuerBank: String
    public let last4: String
    public let kind: PaymentInstrumentKind
    public let cardNetwork: CardNetwork
    public let totalSpent: Double
    public let creditRefundAmount: Double
    public let txCount: Int
    public let topMerchants: [String]
    public let transactions: [InstrumentTxItem]
    public let startingBalance: Double
    public let endingBalance: Double
    public let isStartingBalanceManual: Bool

    public init(
        key: String,
        issuerBank: String,
        last4: String,
        kind: PaymentInstrumentKind,
        cardNetwork: CardNetwork = .unknown,
        totalSpent: Double,
        creditRefundAmount: Double,
        txCount: Int,
        topMerchants: [String],
        transactions: [InstrumentTxItem],
        startingBalance: Double = 0.0,
        endingBalance: Double = 0.0,
        isStartingBalanceManual: Bool = false
    ) {
        self.key = key
        self.issuerBank = issuerBank
        self.last4 = last4
        self.kind = kind
        self.cardNetwork = cardNetwork
        self.totalSpent = totalSpent
        self.creditRefundAmount = creditRefundAmount
        self.txCount = txCount
        self.topMerchants = topMerchants
        self.transactions = transactions
        self.startingBalance = startingBalance
        self.endingBalance = endingBalance
        self.isStartingBalanceManual = isStartingBalanceManual
    }
}

public struct DetectedBankAccountSummary: Identifiable, Sendable, Equatable {
    public var id: String { key }
    public let key: String
    public let bankName: String
    public let last4: String
    public let totalDebits: Double
    public let totalCredits: Double
    public let latestBalance: Double?
    public let selfTransferVolume: Double
    public let txCount: Int
    public let transactions: [InstrumentTxItem]
    public let startingBalance: Double
    public let endingBalance: Double
    public let isStartingBalanceInferred: Bool
    public let isStartingBalanceManual: Bool
    public let reconciliationDiff: Double?

    public init(
        key: String,
        bankName: String,
        last4: String,
        totalDebits: Double,
        totalCredits: Double,
        latestBalance: Double?,
        selfTransferVolume: Double,
        txCount: Int,
        transactions: [InstrumentTxItem],
        startingBalance: Double = 0.0,
        endingBalance: Double = 0.0,
        isStartingBalanceInferred: Bool = false,
        isStartingBalanceManual: Bool = false,
        reconciliationDiff: Double? = nil
    ) {
        self.key = key
        self.bankName = bankName
        self.last4 = last4
        self.totalDebits = totalDebits
        self.totalCredits = totalCredits
        self.latestBalance = latestBalance
        self.selfTransferVolume = selfTransferVolume
        self.txCount = txCount
        self.transactions = transactions
        self.startingBalance = startingBalance
        self.endingBalance = endingBalance
        self.isStartingBalanceInferred = isStartingBalanceInferred
        self.isStartingBalanceManual = isStartingBalanceManual
        self.reconciliationDiff = reconciliationDiff
    }
}

public struct DetectedP2pPersonSummary: Identifiable, Sendable, Equatable {
    public var id: String { key }
    public let key: String
    public let displayName: String
    public let upiHandle: String
    public let totalSent: Double
    public let totalReceived: Double
    public let netFlow: Double
    public let txCount: Int
    public let lastTimestamp: Int64
    public let transactions: [InstrumentTxItem]
    public let startingBalance: Double
    public let endingBalance: Double
    public let isStartingBalanceManual: Bool

    public init(
        key: String,
        displayName: String,
        upiHandle: String,
        totalSent: Double,
        totalReceived: Double,
        netFlow: Double,
        txCount: Int,
        lastTimestamp: Int64,
        transactions: [InstrumentTxItem],
        startingBalance: Double = 0.0,
        endingBalance: Double = 0.0,
        isStartingBalanceManual: Bool = false
    ) {
        self.key = key
        self.displayName = displayName
        self.upiHandle = upiHandle
        self.totalSent = totalSent
        self.totalReceived = totalReceived
        self.netFlow = netFlow
        self.txCount = txCount
        self.lastTimestamp = lastTimestamp
        self.transactions = transactions
        self.startingBalance = startingBalance
        self.endingBalance = endingBalance
        self.isStartingBalanceManual = isStartingBalanceManual
    }
}

public struct AnalyticsAccountsAndP2pOverview: Sendable, Equatable {
    public let bankAccounts: [DetectedBankAccountSummary]
    public let cards: [DetectedCardSummary]
    public let p2pTransfers: [DetectedP2pPersonSummary]
    public let totalP2pSent: Double
    public let totalP2pReceived: Double
    public let totalCardSpend: Double
    public let totalAccountCredits: Double
    public let totalAccountDebits: Double

    public init(
        bankAccounts: [DetectedBankAccountSummary] = [],
        cards: [DetectedCardSummary] = [],
        p2pTransfers: [DetectedP2pPersonSummary] = [],
        totalP2pSent: Double = 0.0,
        totalP2pReceived: Double = 0.0,
        totalCardSpend: Double = 0.0,
        totalAccountCredits: Double = 0.0,
        totalAccountDebits: Double = 0.0
    ) {
        self.bankAccounts = bankAccounts
        self.cards = cards
        self.p2pTransfers = p2pTransfers
        self.totalP2pSent = totalP2pSent
        self.totalP2pReceived = totalP2pReceived
        self.totalCardSpend = totalCardSpend
        self.totalAccountCredits = totalAccountCredits
        self.totalAccountDebits = totalAccountDebits
    }
}

/// Intelligently discovers and organizes all Cards (Credit & Debit), Bank Accounts,
/// and Peer-to-Peer (P2P) transfers from bank/SMS/UPI records, expenses, income credits,
/// and bank balances — without double-counting approved bank alerts.
public enum AnalyticsAccountIntelligenceEngine {

    public static let manualStartMarker = "MANUAL_START"
    public static let prefixCreditCard = "CC:"
    public static let prefixDebitCard = "DC:"
    public static let prefixP2p = "P2P:"

    public static func isPrefixedNonBankBalance(_ bankName: String) -> Bool {
        let lower = bankName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return lower.hasPrefix("cc:") || lower.hasPrefix("dc:") || lower.hasPrefix("p2p:")
    }

    public static func balanceStorageName(type: TransactionInstrumentType, name: String) -> String {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        switch type {
        case .creditCard: return "\(prefixCreditCard)\(trimmed)"
        case .debitCard: return "\(prefixDebitCard)\(trimmed)"
        case .peerTransfer: return "\(prefixP2p)\(trimmed)"
        case .bankAccount: return trimmed
        }
    }

    private static let genericWalletTitles: Set<String> = [
        "phonepe", "gpay", "google pay", "paytm", "cred", "bhim", "bhim upi",
        "amazon pay", "upi", "bank", "bank account", "account", "alert", "sms",
        "unknown", "navi", "super.money", "supermoney", "fampay",
        "peer", "peer transfer", "p2p", "p2p transfer",
        "airtel", "jio", "vi", "vodafone", "idea", "bsnl", "mtnl"
    ]
    private static let nonRetailAccountNames: Set<String> = [
        "nps account", "epf account", "ppf account"
    ]
    private static let npsCuePattern = #"(?i)\b(?:nps(?:\s+trust|\s+account|\s+a/?c)?|pran|pfrda|protean[\s\-_]*cra|nsdl[\s\-_]*cra|cams[\s\-_]*cra|kfintech)\b"#
    private static let epfCuePattern = #"(?i)\b(?:epfo|epf(?:\s+account|\s+a/?c)?)\b"#
    private static let ppfCuePattern = #"(?i)\bppf(?:\s+account|\s+a/?c)?\b"#
    private static let airtelPaymentsPattern = #"(?i)(?:airtel\s+payments|airtel\s+money|\bairpb\b|\bairp\b)"#
    private static let paytmPaymentsPattern = #"(?i)(?:paytm\s+payments|paytm\s+bank|\bppbl\b|\bpytmb\b)"#
    private static let knownBankKeywords: [String] = [
        "hdfc", "icici", "sbi", "state bank", "cbssbi", "axis", "kotak", "kkbk",
        "idfc", "indusind", "indusb", "yes bank", "yesbnk", "yesbk", "amex",
        "american express", "rbl", "federal", "fedbnk", "bob", "baroda", "pnb",
        "punjab national", "canara", "canbnk", "union bank", "unionb",
        "standard chartered", "scbl", "hsbc", "citibank", "citibk", "citi bank",
        "dbs", "au small", "aubank", "bandhan", "bandhn", "equitas", "onecard",
        "jupiter", "fi money", "airtel payments", "paytm payments", "idbi",
        "indian bank", "bank of india", "central bank", "iob", "uco",
        "karur", "south indian", "slice", "scapia",
        "nps account", "epf account", "ppf account", "nps", "pran", "pfrda",
        "protean cra", "nsdl cra", "cams cra", "kfintech", "epfo"
    ]
    private static let knownMerchantHints: [String] = [
        "swiggy", "zomato", "amazon", "flipkart", "uber", "ola", "rapido",
        "blinkit", "zepto", "instamart", "netflix", "hotstar", "spotify",
        "bescom", "airtel", "jio", "dmart", "hpcl", "bpcl", "iocl", "apollo",
        "sugar cane", "supermarket", "restaurant", "cafe", "bakery", "hotel",
        "pharmacy", "hospital", "clinic", "kirana", "store", "mart", "petrol",
        "diesel", "fuel", "telecom", "broadband", "internet", "electricity",
        "myntra", "ajio", "meesho", "nykaa", "bigbasket", "irctc", "indigo",
        "makemytrip", "bookmyshow", "groww", "zerodha", "insurance", "loan", "emi"
    ]

    private static let disclaimerTailPattern = #"(?is)(?:not\s+you\?|if\s+not\s+done|if\s+not\s+authorized|if\s+not\s+made|to\s+block|call\s+to\s+block|block\s+(?:your\s+)?(?:card|debit\s+card|credit\s+card|upi)|report\s+fraud|dispute\s+this|sms\s+block|send\s+sms|never\s+share).*$"#
    private static let ccBillCuePattern = #"(?i)\b(?:credit\s*card\s*bill|cc\s*bill|payment\s+towards\s+(?:your\s+)?(?:credit\s+)?card|card\s+bill\s+payment|autopay\s+towards\s+card|credit\s*card\s*payment)\b"#
    private static let creditCardCuePattern = #"(?i)\b(?:credit\s*card|cc\s*(?:xx|\*+|no\.?|\d{4})|amex|diners|mastercard\s+credit|visa\s+credit|rupay\s+credit)\b"#
    private static let debitCardCuePattern = #"(?i)\b(?:debit\s*card\s*(?:xx|\*+|x+|ending|no\.?|\d{4})?\s*(?:used|spent|charged|swiped|debited|txn|purchase|at)|spent\s+on\s+(?:your\s+)?debit\s*card|dc\s*(?:xx|\*+|no\.?|\d{4})\s*(?:used|spent|charged|swiped|debited|at)|atm\s*(?:card|withdrawal|w/d|wdl|cash)|pos\s*(?:purchase|debit|txn)|swiped\s+(?:your\s+)?(?:debit\s+)?card)\b"#
    private static let accountRailCuePattern = #"(?i)\b(?:upi|imps|neft|rtgs|nach|ecs|salary|autopay|mandate|credited\s+to|debited\s+from|withdrawn\s+from|(?:sent|paid|transferred|deducted)\b[^.]{0,40}\bfrom\s+(?:your\s+)?(?:[a-z]+\s+){0,2}(?:a/?c|acct|account|savings|current)|(?:a/?c|acct|account)\s*(?:no\.?|num\.?|ending|xx+|\*+|x+|-|\d{3,4}))\b"#
    private static let repeatedSenderTitlePattern = #"^\s*([^:]{2,40}?)\s*:\s*([^:]{2,40}?)\s*$"#
    private static let youPrefixPeerPattern = #"(?i)^\s*(?:you(?:\s+paid|\s+sent|\s+transferred|\s+received(?:\s+from)?)?|paid\s+to|sent\s+to|transfer(?:red)?\s+to|received\s+from)\s+(.+)$"#
    private static let peerTextCuePattern = #"(?i)\b(?:you\s+paid\s+[a-z][a-z0-9.\s]{1,34}|you\s+sent\s+[a-z][a-z0-9.\s]{1,34}|paid\s+you|sent\s+you|requested\s+you|you\s+received\s+(?:rs\.?|inr|₹)?[\d,.]+\s+from)\b"#

    private final class BankAccBuilder {
        let bankName: String
        let last4: String
        var totalDebits = 0.0
        var totalCredits = 0.0
        var latestBalance: Double?
        var latestBalanceTimestamp: Int64 = Int64.min
        var manualStartingBalance: Double?
        var manualStartTimestamp: Int64 = Int64.min
        var selfTransferVolume = 0.0
        var transactions: [InstrumentTxItem] = []

        init(bankName: String, last4: String) {
            self.bankName = bankName
            self.last4 = last4
        }
    }

    private final class CardBuilder {
        let issuerBank: String
        let last4: String
        let kind: PaymentInstrumentKind
        var cardNetwork: CardNetwork
        var totalSpent = 0.0
        var creditRefundAmount = 0.0
        var merchantTotals: [String: Double] = [:]
        var transactions: [InstrumentTxItem] = []

        init(issuerBank: String, last4: String, kind: PaymentInstrumentKind, cardNetwork: CardNetwork) {
            self.issuerBank = issuerBank
            self.last4 = last4
            self.kind = kind
            self.cardNetwork = cardNetwork
        }
    }

    private final class P2pBuilder {
        var displayName: String
        var upiHandle: String
        var totalSent = 0.0
        var totalReceived = 0.0
        var lastTimestamp: Int64 = 0
        var transactions: [InstrumentTxItem] = []

        init(displayName: String, upiHandle: String) {
            self.displayName = displayName
            self.upiHandle = upiHandle
        }
    }

    public static func analyze(
        bankTransactions: [BankTransactionRecord],
        periodDebits: [DebitItem],
        incomeSources: [IncomeSource] = [],
        bankBalances: [BankBalanceItem] = [],
        month: Int,
        year: Int
    ) -> AnalyticsAccountsAndP2pOverview {
        let cleanAllBankTxs = bankTransactions.filter { tx in
            tx.status.caseInsensitiveCompare("REJECTED") != .orderedSame &&
            !tx.isDuplicate &&
            !tx.isIncorrect &&
            tx.amount > 0.0
        }

        let calendar = Calendar.current
        let periodBankTxs = cleanAllBankTxs.filter { tx in
            let date = Date(timeIntervalSince1970: TimeInterval(tx.timestamp) / 1000.0)
            let comps = calendar.dateComponents([.year, .month], from: date)
            return comps.year == year && comps.month == month
        }

        let filteredDebits = periodDebits.filter { $0.year == year && $0.month == month }

        var debitByToken: [String: DebitItem] = [:]
        for debit in filteredDebits {
            if let token = extractBankTxToken(debit.notes), debitByToken[token] == nil {
                debitByToken[token] = debit
            }
        }
        var incomeByToken: [String: IncomeSource] = [:]
        for src in incomeSources {
            if let token = extractBankTxToken(src.id), incomeByToken[token] == nil {
                incomeByToken[token] = src
            }
        }

        var bankAccounts: [String: BankAccBuilder] = [:]
        var cards: [String: CardBuilder] = [:]
        var p2pPeers: [String: P2pBuilder] = [:]

        let bankOnlyBalances = bankBalances.filter { !isPrefixedNonBankBalance($0.bankName) }
        var manualCardStarts: [String: Double] = [:]
        var manualP2pStartsByName: [String: Double] = [:]
        for bal in bankBalances {
            let rawName = bal.bankName.trimmingCharacters(in: .whitespacesAndNewlines)
            let hasManualFlag = bal.notes.localizedCaseInsensitiveContains(manualStartMarker) || bal.startingBalance != 0.0
            guard hasManualFlag else { continue }
            let lower = rawName.lowercased()
            if lower.hasPrefix("cc:") {
                let issuer = normalizeBankName(String(rawName.dropFirst(3))).nonEmpty ?? "Credit Card"
                let l4 = extractLast4Digits(bal.accountNumberLast4)
                manualCardStarts[cardKey(issuer, l4, .creditCard)] = bal.startingBalance
            } else if lower.hasPrefix("dc:") {
                let issuer = normalizeBankName(String(rawName.dropFirst(3))).nonEmpty ?? "Debit Card"
                let l4 = extractLast4Digits(bal.accountNumberLast4)
                manualCardStarts[cardKey(issuer, l4, .debitCard)] = bal.startingBalance
            } else if lower.hasPrefix("p2p:") {
                let rawPeer = String(rawName.dropFirst(4))
                let peerName = cleanP2pDisplayName(rawPeer).nonEmpty ?? rawPeer.trimmingCharacters(in: .whitespacesAndNewlines)
                if !peerName.isEmpty {
                    manualP2pStartsByName[peerName.lowercased()] = bal.startingBalance
                }
            }
        }

        var verifiedPaymentsBanks = Set<String>()
        for tx in cleanAllBankTxs {
            let resolvedLower = resolveBankName(tx.bankName, extraTexts: [tx.originalText, tx.merchant]).lowercased()
            if resolvedLower == "airtel payments bank" || resolvedLower == "paytm payments bank" {
                verifiedPaymentsBanks.insert(resolvedLower)
            }
        }
        let activeBankOnlyBalances = bankOnlyBalances.filter { bal in
            let normBank = normalizeBankName(bal.bankName)
            guard !normBank.isEmpty else { return false }
            let lowerBank = normBank.lowercased()
            let hasManualStart = bal.notes.localizedCaseInsensitiveContains(manualStartMarker) || bal.startingBalance != 0.0
            if (lowerBank == "airtel payments bank" || lowerBank == "paytm payments bank") &&
                !hasManualStart &&
                !verifiedPaymentsBanks.contains(lowerBank) {
                return false
            }
            return true
        }

        // Seed Bank Accounts from reconciliation balances first
        for bal in activeBankOnlyBalances {
            let normBank = normalizeBankName(bal.bankName)
            guard !normBank.isEmpty else { continue }
            let last4 = extractLast4Digits(bal.accountNumberLast4)
            let key = accountKey(normBank, last4)
            let b = bankAccounts[key] ?? {
                let nb = BankAccBuilder(bankName: normBank, last4: last4)
                bankAccounts[key] = nb
                return nb
            }()
            let hasManualStart = bal.notes.localizedCaseInsensitiveContains(manualStartMarker) || bal.startingBalance != 0.0
            if hasManualStart && bal.lastUpdatedTimestamp >= b.manualStartTimestamp {
                b.manualStartingBalance = bal.startingBalance
                b.manualStartTimestamp = bal.lastUpdatedTimestamp
            }
            let bestBal: Double? = bal.availableBalance > 0 ? bal.availableBalance
                : (bal.endingBalance > 0 ? bal.endingBalance : nil)
            if let bestBal, bal.lastUpdatedTimestamp >= b.latestBalanceTimestamp {
                b.latestBalance = bestBal
                b.latestBalanceTimestamp = bal.lastUpdatedTimestamp
            }
        }

        var knownSingleLast4ByBank: [String: Set<String>] = [:]
        for tx in cleanAllBankTxs {
            let bank = resolveBankName(tx.bankName, extraTexts: [tx.originalText, tx.merchant])
            let l4 = extractLast4(explicit: tx.accountNumberLast4, texts: [tx.originalText])
            let isPeerSeed = isRepeatedPersonSenderTitle(tx.bankName) ||
                tx.category.caseInsensitiveCompare(DebitCategory.peerTransfer.rawValue) == .orderedSame ||
                tx.classification.caseInsensitiveCompare("Peer Transfer") == .orderedSame
            if !isPeerSeed && !bank.isEmpty && isKnownBankIssuer(bank) && !l4.isEmpty &&
                detectCardKind(tx: tx, linkedDebit: nil, effectiveCategory: tx.category, isCredit: tx.type.caseInsensitiveCompare("CREDIT") == .orderedSame, isPeer: false) == nil {
                knownSingleLast4ByBank[bank.lowercased(), default: []].insert(l4)
            }
        }
        for bal in activeBankOnlyBalances {
            let bank = normalizeBankName(bal.bankName)
            let l4 = extractLast4Digits(bal.accountNumberLast4)
            if !bank.isEmpty && !isGenericBankName(bank) && !l4.isEmpty {
                knownSingleLast4ByBank[bank.lowercased(), default: []].insert(l4)
            }
        }

        var coveredTokens = Set<String>()

        // 1. Bank transaction records in period
        for tx in periodBankTxs.sorted(by: { $0.timestamp > $1.timestamp }) {
            let tokenId = String(tx.id).lowercased()
            let tokenCloud = tx.cloudId.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            coveredTokens.insert(tokenId)
            if !tokenCloud.isEmpty { coveredTokens.insert(tokenCloud) }

            let linkedDebit = debitByToken[tokenId] ?? (tokenCloud.isEmpty ? nil : debitByToken[tokenCloud])
            let linkedIncome = incomeByToken[tokenId] ?? (tokenCloud.isEmpty ? nil : incomeByToken[tokenCloud])

            let isCredit = tx.type.caseInsensitiveCompare("CREDIT") == .orderedSame
            let effectiveCategory = linkedDebit?.category.nonEmpty ?? linkedIncome?.category.nonEmpty ?? tx.category
            let effectiveMerchant = (linkedDebit?.displayTitle.nonEmpty ?? linkedIncome?.title.nonEmpty ?? (tx.merchant.isEmpty ? tx.bankName : tx.merchant))
                .trimmingCharacters(in: .whitespacesAndNewlines)

            let last4 = extractLast4(
                explicit: tx.accountNumberLast4,
                texts: [tx.originalText, linkedDebit?.notes ?? "", linkedDebit?.title ?? "", linkedIncome?.name ?? "", linkedIncome?.title ?? ""]
            )
            let normBank = resolveBankName(
                tx.bankName,
                extraTexts: [tx.originalText, tx.merchant, linkedDebit?.notes ?? "", linkedIncome?.name ?? "", linkedIncome?.title ?? ""]
            ).nonEmpty ?? "Bank Account"
            let isBankKnownReal = isKnownBankIssuer(normBank)
            let isFakePersonBank = !isBankKnownReal && (
                isRepeatedPersonSenderTitle(tx.bankName) ||
                isRepeatedPersonSenderTitle(normBank) ||
                normBank.contains(":")
            )
            let statusLabel = (tx.isConfirmed || tx.status.caseInsensitiveCompare("APPROVED") == .orderedSame) ? "Approved" : "Pending"
            let explicitOverride = parseInstrumentTag(linkedDebit?.notes)
                ?? parseInstrumentTag(linkedIncome?.instrumentTag)
                ?? parseInstrumentTag(tx.originalText)

            if let explicitOverride {
                let overrideName: String = {
                    let trimmed = explicitOverride.name.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !trimmed.isEmpty { return trimmed }
                    switch explicitOverride.type {
                    case .bankAccount: return isFakePersonBank ? "Bank Account" : normBank
                    case .creditCard: return isFakePersonBank ? "Credit Card" : normBank
                    case .debitCard: return isFakePersonBank ? "Debit Card" : normBank
                    case .peerTransfer: return cleanP2pDisplayName(effectiveMerchant).nonEmpty ?? "Peer Transfer"
                    }
                }()
                let overrideLast4 = explicitOverride.type == .peerTransfer
                    ? ""
                    : (extractLast4Digits(explicitOverride.last4).nonEmpty ?? last4)

                switch explicitOverride.type {
                case .creditCard, .debitCard:
                    let cKind: PaymentInstrumentKind = explicitOverride.type == .creditCard ? .creditCard : .debitCard
                    let issuer = normalizeBankName(overrideName).nonEmpty ?? cKind.label
                    let cKey = "\(cKind.rawValue)|\(issuer.lowercased())|\(overrideLast4.isEmpty ? "unnumbered" : overrideLast4)"
                    let detectedNet = detectCardNetwork(issuerBank: issuer, texts: [tx.originalText, linkedDebit?.notes ?? "", linkedDebit?.title ?? ""])
                    let card = cards[cKey] ?? {
                        let nc = CardBuilder(issuerBank: issuer, last4: overrideLast4, kind: cKind, cardNetwork: detectedNet)
                        cards[cKey] = nc
                        return nc
                    }()
                    if card.cardNetwork == .unknown && detectedNet != .unknown { card.cardNetwork = detectedNet }
                    if isCredit {
                        card.creditRefundAmount += tx.amount
                    } else {
                        card.totalSpent += tx.amount
                        if !effectiveMerchant.isEmpty { card.merchantTotals[effectiveMerchant, default: 0.0] += tx.amount }
                    }
                    card.transactions.append(
                        InstrumentTxItem(
                            id: "tx_card_\(tx.id)",
                            title: effectiveMerchant.isEmpty ? cKind.label : effectiveMerchant,
                            subtitle: formatSubtitle(bank: issuer, last4: overrideLast4, category: effectiveCategory, isCard: true),
                            amount: tx.amount,
                            isCredit: isCredit,
                            timestamp: tx.timestamp,
                            statusLabel: statusLabel,
                            bankTxId: tx.id,
                            debitId: linkedDebit?.id,
                            incomeId: linkedIncome?.id,
                            instrumentType: explicitOverride.type,
                            instrumentName: issuer,
                            instrumentLast4: overrideLast4
                        )
                    )
                case .bankAccount:
                    let bName = normalizeBankName(overrideName).nonEmpty ?? "Bank Account"
                    let bKey = accountKey(bName, overrideLast4)
                    let acc = bankAccounts[bKey] ?? {
                        let na = BankAccBuilder(bankName: bName, last4: overrideLast4)
                        bankAccounts[bKey] = na
                        return na
                    }()
                    if effectiveCategory.caseInsensitiveCompare(DebitCategory.selfTransfer.rawValue) == .orderedSame {
                        acc.selfTransferVolume += tx.amount
                    }
                    if isCredit { acc.totalCredits += tx.amount } else { acc.totalDebits += tx.amount }
                    if tx.availableBalance > 0.0 && tx.timestamp >= acc.latestBalanceTimestamp {
                        acc.latestBalance = tx.availableBalance
                        acc.latestBalanceTimestamp = tx.timestamp
                    }
                    acc.transactions.append(
                        InstrumentTxItem(
                            id: "tx_bank_\(tx.id)",
                            title: effectiveMerchant.isEmpty ? (isCredit ? "Credit" : "Debit") : effectiveMerchant,
                            subtitle: formatSubtitle(bank: bName, last4: overrideLast4, category: effectiveCategory, isCard: false),
                            amount: tx.amount,
                            isCredit: isCredit,
                            timestamp: tx.timestamp,
                            statusLabel: statusLabel,
                            bankTxId: tx.id,
                            debitId: linkedDebit?.id,
                            incomeId: linkedIncome?.id,
                            instrumentType: .bankAccount,
                            instrumentName: bName,
                            instrumentLast4: overrideLast4
                        )
                    )
                case .peerTransfer:
                    let peerLabel = cleanP2pDisplayName(overrideName).nonEmpty ?? overrideName
                    let (_, vpaHandle) = extractP2pCounterparty(merchant: peerLabel, rawText: tx.originalText, fallback: peerLabel)
                    let pKey = p2pLookupKey(existing: p2pPeers, displayName: peerLabel, upiHandle: vpaHandle)
                    let peer = p2pPeers[pKey] ?? {
                        let np = P2pBuilder(displayName: peerLabel, upiHandle: vpaHandle)
                        p2pPeers[pKey] = np
                        return np
                    }()
                    if !vpaHandle.isEmpty && peer.upiHandle.isEmpty { peer.upiHandle = vpaHandle }
                    if isCredit { peer.totalReceived += tx.amount } else { peer.totalSent += tx.amount }
                    if tx.timestamp > peer.lastTimestamp { peer.lastTimestamp = tx.timestamp }
                    let displayItemTitle = (!effectiveMerchant.isEmpty && effectiveMerchant.caseInsensitiveCompare(peerLabel) != .orderedSame) ? effectiveMerchant : peerLabel
                    peer.transactions.append(
                        InstrumentTxItem(
                            id: "tx_p2p_\(tx.id)",
                            title: displayItemTitle,
                            subtitle: vpaHandle.isEmpty ? "P2P Transfer" : vpaHandle,
                            amount: tx.amount,
                            isCredit: isCredit,
                            timestamp: tx.timestamp,
                            statusLabel: statusLabel,
                            bankTxId: tx.id,
                            debitId: linkedDebit?.id,
                            incomeId: linkedIncome?.id,
                            instrumentType: .peerTransfer,
                            instrumentName: peerLabel,
                            instrumentLast4: ""
                        )
                    )
                }
                continue
            }

            let isP2p = isTransactionP2p(tx: tx, effectiveCategory: effectiveCategory, effectiveMerchant: effectiveMerchant)
            let cardKind = detectCardKind(
                tx: tx,
                linkedDebit: linkedDebit,
                effectiveCategory: effectiveCategory,
                isCredit: isCredit,
                isPeer: isP2p || isFakePersonBank
            )

            // Strictly mutually exclusive Card vs Bank Account attribution
            if let cardKind {
                let cKey = "\(cardKind.rawValue)|\(normBank.lowercased())|\(last4.isEmpty ? "unnumbered" : last4)"
                let detectedNet = detectCardNetwork(
                    issuerBank: normBank,
                    texts: [tx.originalText, linkedDebit?.notes ?? "", linkedDebit?.title ?? ""]
                )
                let card = cards[cKey] ?? {
                    let nc = CardBuilder(issuerBank: normBank, last4: last4, kind: cardKind, cardNetwork: detectedNet)
                    cards[cKey] = nc
                    return nc
                }()
                if card.cardNetwork == .unknown && detectedNet != .unknown {
                    card.cardNetwork = detectedNet
                }
                if isCredit {
                    card.creditRefundAmount += tx.amount
                } else {
                    card.totalSpent += tx.amount
                    if !effectiveMerchant.isEmpty {
                        card.merchantTotals[effectiveMerchant, default: 0.0] += tx.amount
                    }
                }
                let instType: TransactionInstrumentType = cardKind == .creditCard ? .creditCard : .debitCard
                card.transactions.append(
                    InstrumentTxItem(
                        id: "tx_card_\(tx.id)",
                        title: effectiveMerchant.isEmpty ? cardKind.label : effectiveMerchant,
                        subtitle: formatSubtitle(bank: normBank, last4: last4, category: effectiveCategory, isCard: true),
                        amount: tx.amount,
                        isCredit: isCredit,
                        timestamp: tx.timestamp,
                        statusLabel: statusLabel,
                        bankTxId: tx.id,
                        debitId: linkedDebit?.id,
                        incomeId: linkedIncome?.id,
                        instrumentType: instType,
                        instrumentName: normBank,
                        instrumentLast4: last4
                    )
                )
            } else if !isFakePersonBank && !(isP2p && !isBankKnownReal && last4.isEmpty) && !normBank.isEmpty {
                let resolvedLast4: String
                if !last4.isEmpty {
                    resolvedLast4 = last4
                } else if let only = knownSingleLast4ByBank[normBank.lowercased()], only.count == 1, let first = only.first {
                    resolvedLast4 = first
                } else {
                    resolvedLast4 = ""
                }
                let bKey = accountKey(normBank, resolvedLast4)
                let acc = bankAccounts[bKey] ?? {
                    let na = BankAccBuilder(bankName: normBank, last4: resolvedLast4)
                    bankAccounts[bKey] = na
                    return na
                }()
                if effectiveCategory.caseInsensitiveCompare(DebitCategory.selfTransfer.rawValue) == .orderedSame {
                    acc.selfTransferVolume += tx.amount
                }
                if isCredit {
                    acc.totalCredits += tx.amount
                } else {
                    acc.totalDebits += tx.amount
                }
                if tx.availableBalance > 0.0 && tx.timestamp >= acc.latestBalanceTimestamp {
                    acc.latestBalance = tx.availableBalance
                    acc.latestBalanceTimestamp = tx.timestamp
                }
                acc.transactions.append(
                    InstrumentTxItem(
                        id: "tx_bank_\(tx.id)",
                        title: effectiveMerchant.isEmpty ? (isCredit ? "Credit" : "Debit") : effectiveMerchant,
                        subtitle: formatSubtitle(bank: normBank, last4: resolvedLast4, category: effectiveCategory, isCard: false),
                        amount: tx.amount,
                        isCredit: isCredit,
                        timestamp: tx.timestamp,
                        statusLabel: statusLabel,
                        bankTxId: tx.id,
                        debitId: linkedDebit?.id,
                        incomeId: linkedIncome?.id,
                        instrumentType: .bankAccount,
                        instrumentName: normBank,
                        instrumentLast4: resolvedLast4
                    )
                )
            }

            if isP2p && cardKind == nil {
                let cleanedPeer = cleanP2pDisplayName(effectiveMerchant)
                let candidate = isFakePersonBank
                    ? (cleanedPeer.isEmpty ? cleanP2pDisplayName(tx.bankName) : cleanedPeer)
                    : (cleanedPeer.isEmpty ? effectiveMerchant : cleanedPeer)
                let (personName, vpaHandle) = extractP2pCounterparty(
                    merchant: candidate,
                    rawText: tx.originalText,
                    fallback: isCredit ? "Sender" : "Recipient"
                )
                let pKey = p2pLookupKey(existing: p2pPeers, displayName: personName, upiHandle: vpaHandle)
                let peer = p2pPeers[pKey] ?? {
                    let np = P2pBuilder(displayName: personName, upiHandle: vpaHandle)
                    p2pPeers[pKey] = np
                    return np
                }()
                if !vpaHandle.isEmpty && peer.upiHandle.isEmpty { peer.upiHandle = vpaHandle }
                if personName.count > peer.displayName.count && personName.caseInsensitiveCompare("Recipient") != .orderedSame {
                    peer.displayName = personName
                }
                if isCredit {
                    peer.totalReceived += tx.amount
                } else {
                    peer.totalSent += tx.amount
                }
                if tx.timestamp > peer.lastTimestamp { peer.lastTimestamp = tx.timestamp }
                let bankPart = (!isFakePersonBank && !normBank.isEmpty)
                    ? "\(normBank)\(last4.isEmpty ? "" : " XX\(last4)")"
                    : "P2P Transfer"
                let sub = vpaHandle.isEmpty ? bankPart : "\(vpaHandle) · \(bankPart)"
                peer.transactions.append(
                    InstrumentTxItem(
                        id: "tx_p2p_\(tx.id)",
                        title: personName,
                        subtitle: sub,
                        amount: tx.amount,
                        isCredit: isCredit,
                        timestamp: tx.timestamp,
                        statusLabel: statusLabel,
                        bankTxId: tx.id,
                        debitId: linkedDebit?.id,
                        incomeId: linkedIncome?.id,
                        instrumentType: .peerTransfer,
                        instrumentName: personName,
                        instrumentLast4: ""
                    )
                )
            }
        }

        // 2. Manual / non-covered DebitItems (no double-counting!)
        for debit in filteredDebits where debit.amount > 0.0 {
            if let token = extractBankTxToken(debit.notes), coveredTokens.contains(token) {
                continue
            }
            let debitTs = debit.paidDateTimestamp ?? debit.createdAt
            let title = debit.displayTitle
            let statusLabel = debit.isPaid ? "Paid" : "Pending"
            let last4 = extractLast4(explicit: "", texts: [debit.notes, debit.title])
            let notesBank = normalizeBankName(extractBankFromNotes(debit.notes))
            let cardIssuerBank = normalizeBankName(extractBankFromNotes("\(debit.notes) \(debit.title)"))

            if let explicitManualOverride = parseInstrumentTag(debit.notes) {
                let overrideLast4 = explicitManualOverride.type == .peerTransfer
                    ? ""
                    : (extractLast4Digits(explicitManualOverride.last4).nonEmpty ?? last4)
                switch explicitManualOverride.type {
                case .creditCard, .debitCard:
                    let cKind: PaymentInstrumentKind = explicitManualOverride.type == .creditCard ? .creditCard : .debitCard
                    let issuer = normalizeBankName(explicitManualOverride.name).nonEmpty ?? cKind.label
                    let cKey = "\(cKind.rawValue)|\(issuer.lowercased())|\(overrideLast4.isEmpty ? "unnumbered" : overrideLast4)"
                    let detectedNet = detectCardNetwork(issuerBank: issuer, texts: [debit.notes, debit.title])
                    let card = cards[cKey] ?? {
                        let nc = CardBuilder(issuerBank: issuer, last4: overrideLast4, kind: cKind, cardNetwork: detectedNet)
                        cards[cKey] = nc
                        return nc
                    }()
                    if card.cardNetwork == .unknown && detectedNet != .unknown { card.cardNetwork = detectedNet }
                    card.totalSpent += debit.amount
                    if !title.isEmpty { card.merchantTotals[title, default: 0.0] += debit.amount }
                    card.transactions.append(
                        InstrumentTxItem(
                            id: "deb_card_\(debit.id)",
                            title: title,
                            subtitle: formatSubtitle(bank: issuer, last4: overrideLast4, category: debit.category, isCard: true),
                            amount: debit.amount,
                            isCredit: false,
                            timestamp: debitTs,
                            statusLabel: statusLabel,
                            debitId: debit.id,
                            instrumentType: explicitManualOverride.type,
                            instrumentName: issuer,
                            instrumentLast4: overrideLast4
                        )
                    )
                case .bankAccount:
                    let bName = normalizeBankName(explicitManualOverride.name).nonEmpty ?? "Bank Account"
                    let bKey = accountKey(bName, overrideLast4)
                    let acc = bankAccounts[bKey] ?? {
                        let na = BankAccBuilder(bankName: bName, last4: overrideLast4)
                        bankAccounts[bKey] = na
                        return na
                    }()
                    if debit.category.caseInsensitiveCompare(DebitCategory.selfTransfer.rawValue) == .orderedSame {
                        acc.selfTransferVolume += debit.amount
                    }
                    acc.totalDebits += debit.amount
                    acc.transactions.append(
                        InstrumentTxItem(
                            id: "deb_bank_\(debit.id)",
                            title: title,
                            subtitle: formatSubtitle(bank: bName, last4: overrideLast4, category: debit.category, isCard: false),
                            amount: debit.amount,
                            isCredit: false,
                            timestamp: debitTs,
                            statusLabel: statusLabel,
                            debitId: debit.id,
                            instrumentType: .bankAccount,
                            instrumentName: bName,
                            instrumentLast4: overrideLast4
                        )
                    )
                case .peerTransfer:
                    let peerLabel = cleanP2pDisplayName(explicitManualOverride.name).nonEmpty ?? cleanP2pDisplayName(title).nonEmpty ?? "Peer Transfer"
                    let (_, vpaHandle) = extractP2pCounterparty(merchant: peerLabel, rawText: "\(debit.title) \(debit.notes)", fallback: peerLabel)
                    let pKey = p2pLookupKey(existing: p2pPeers, displayName: peerLabel, upiHandle: vpaHandle)
                    let peer = p2pPeers[pKey] ?? {
                        let np = P2pBuilder(displayName: peerLabel, upiHandle: vpaHandle)
                        p2pPeers[pKey] = np
                        return np
                    }()
                    peer.totalSent += debit.amount
                    if debitTs > peer.lastTimestamp { peer.lastTimestamp = debitTs }
                    let displayItemTitle = (!title.isEmpty && title.caseInsensitiveCompare(peerLabel) != .orderedSame) ? title : peerLabel
                    peer.transactions.append(
                        InstrumentTxItem(
                            id: "deb_p2p_\(debit.id)",
                            title: displayItemTitle,
                            subtitle: vpaHandle.isEmpty ? "P2P Transfer" : vpaHandle,
                            amount: debit.amount,
                            isCredit: false,
                            timestamp: debitTs,
                            statusLabel: statusLabel,
                            debitId: debit.id,
                            instrumentType: .peerTransfer,
                            instrumentName: peerLabel,
                            instrumentLast4: ""
                        )
                    )
                }
                continue
            }

            let strippedManual = stripDisclaimerTail("\(debit.title) \(debit.notes)")
            let hasManualAccountRail = matchesRegex(strippedManual, pattern: accountRailCuePattern)
            let isManualCcBill = debit.category.caseInsensitiveCompare("CREDIT_CARD_BILL") == .orderedSame ||
                matchesRegex(strippedManual, pattern: ccBillCuePattern)
            let isApprovedLegacyAlert = debit.notes.lowercased().contains("approved from")
            let approvedSender = debit.notes.components(separatedBy: "Approved from ").dropFirst().first?
                .components(separatedBy: " alert").first ?? ""
            let isManualPeer = debit.category.caseInsensitiveCompare(DebitCategory.peerTransfer.rawValue) == .orderedSame ||
                debit.category.caseInsensitiveCompare("Peer Transfer") == .orderedSame ||
                isRepeatedPersonSenderTitle(approvedSender) ||
                matchesRegex(title, pattern: youPrefixPeerPattern) ||
                matchesRegex(strippedManual, pattern: peerTextCuePattern)
            let isFakeManualBank = !notesBank.isEmpty && !isKnownBankIssuer(notesBank) &&
                (isRepeatedPersonSenderTitle(notesBank) || notesBank.contains(":"))

            let manualCardKind: PaymentInstrumentKind?
            if isManualCcBill {
                manualCardKind = nil
            } else if debit.isActualCreditCardTransaction {
                manualCardKind = .creditCard
            } else if isManualPeer || isFakeManualBank {
                manualCardKind = nil
            } else if !hasManualAccountRail && matchesRegex(strippedManual, pattern: debitCardCuePattern) {
                manualCardKind = .debitCard
            } else if !isApprovedLegacyAlert && !hasManualAccountRail && debit.isPaidViaDebitCard {
                manualCardKind = .debitCard
            } else {
                manualCardKind = nil
            }

            if let manualCardKind {
                let issuer = cardIssuerBank.isEmpty ? manualCardKind.label : cardIssuerBank
                let cKey = "\(manualCardKind.rawValue)|\(issuer.lowercased())|\(last4.isEmpty ? "unnumbered" : last4)"
                let detectedNet = detectCardNetwork(issuerBank: issuer, texts: [debit.notes, debit.title])
                let card = cards[cKey] ?? {
                    let nc = CardBuilder(issuerBank: issuer, last4: last4, kind: manualCardKind, cardNetwork: detectedNet)
                    cards[cKey] = nc
                    return nc
                }()
                if card.cardNetwork == .unknown && detectedNet != .unknown {
                    card.cardNetwork = detectedNet
                }
                card.totalSpent += debit.amount
                if !title.isEmpty {
                    card.merchantTotals[title, default: 0.0] += debit.amount
                }
                let instType: TransactionInstrumentType = manualCardKind == .creditCard ? .creditCard : .debitCard
                card.transactions.append(
                    InstrumentTxItem(
                        id: "deb_card_\(debit.id)",
                        title: title,
                        subtitle: formatSubtitle(bank: issuer, last4: last4, category: debit.category, isCard: true),
                        amount: debit.amount,
                        isCredit: false,
                        timestamp: debitTs,
                        statusLabel: statusLabel,
                        debitId: debit.id,
                        instrumentType: instType,
                        instrumentName: issuer,
                        instrumentLast4: last4
                    )
                )
            } else if !notesBank.isEmpty && !isFakeManualBank && isKnownBankIssuer(notesBank) {
                let resolvedLast4: String
                if !last4.isEmpty {
                    resolvedLast4 = last4
                } else if let only = knownSingleLast4ByBank[notesBank.lowercased()], only.count == 1, let first = only.first {
                    resolvedLast4 = first
                } else {
                    resolvedLast4 = ""
                }
                let bKey = accountKey(notesBank, resolvedLast4)
                let acc = bankAccounts[bKey] ?? {
                    let na = BankAccBuilder(bankName: notesBank, last4: resolvedLast4)
                    bankAccounts[bKey] = na
                    return na
                }()
                if debit.category.caseInsensitiveCompare(DebitCategory.selfTransfer.rawValue) == .orderedSame {
                    acc.selfTransferVolume += debit.amount
                }
                acc.totalDebits += debit.amount
                acc.transactions.append(
                    InstrumentTxItem(
                        id: "deb_bank_\(debit.id)",
                        title: title,
                        subtitle: formatSubtitle(bank: notesBank, last4: resolvedLast4, category: debit.category, isCard: false),
                        amount: debit.amount,
                        isCredit: false,
                        timestamp: debitTs,
                        statusLabel: statusLabel,
                        debitId: debit.id,
                        instrumentType: .bankAccount,
                        instrumentName: notesBank,
                        instrumentLast4: resolvedLast4
                    )
                )
            }

            if isManualPeer && manualCardKind == nil {
                let cleanedTitle = cleanP2pDisplayName(title)
                let (personName, vpaHandle) = extractP2pCounterparty(
                    merchant: cleanedTitle.isEmpty ? title : cleanedTitle,
                    rawText: "\(debit.title) \(debit.notes)",
                    fallback: cleanedTitle.isEmpty ? "Peer Transfer" : cleanedTitle
                )
                let pKey = p2pLookupKey(existing: p2pPeers, displayName: personName, upiHandle: vpaHandle)
                let peer = p2pPeers[pKey] ?? {
                    let np = P2pBuilder(displayName: personName, upiHandle: vpaHandle)
                    p2pPeers[pKey] = np
                    return np
                }()
                peer.totalSent += debit.amount
                if debitTs > peer.lastTimestamp { peer.lastTimestamp = debitTs }
                peer.transactions.append(
                    InstrumentTxItem(
                        id: "deb_p2p_\(debit.id)",
                        title: personName,
                        subtitle: vpaHandle.isEmpty ? "P2P Transfer" : vpaHandle,
                        amount: debit.amount,
                        isCredit: false,
                        timestamp: debitTs,
                        statusLabel: statusLabel,
                        debitId: debit.id,
                        instrumentType: .peerTransfer,
                        instrumentName: personName,
                        instrumentLast4: ""
                    )
                )
            }
        }

        // 3. Received IncomeSources not already covered by periodBankTxs
        for src in incomeSources where src.isReceived && src.amount > 0.0 {
            if let token = extractBankTxToken(src.id), coveredTokens.contains(token) {
                continue
            }
            let srcTs = src.receivedDateTimestamp ?? Int64(Date().timeIntervalSince1970 * 1000)
            let srcTitle = src.title.nonEmpty ?? src.name.nonEmpty ?? "Credit"
            if let explicitIncomeOverride = parseInstrumentTag(src.instrumentTag) {
                let overrideLast4 = explicitIncomeOverride.type == .peerTransfer ? "" : extractLast4Digits(explicitIncomeOverride.last4)
                switch explicitIncomeOverride.type {
                case .creditCard, .debitCard:
                    let cKind: PaymentInstrumentKind = explicitIncomeOverride.type == .creditCard ? .creditCard : .debitCard
                    let issuer = normalizeBankName(explicitIncomeOverride.name).nonEmpty ?? cKind.label
                    let cKey = "\(cKind.rawValue)|\(issuer.lowercased())|\(overrideLast4.isEmpty ? "unnumbered" : overrideLast4)"
                    let card = cards[cKey] ?? {
                        let nc = CardBuilder(issuerBank: issuer, last4: overrideLast4, kind: cKind, cardNetwork: detectCardNetwork(issuerBank: issuer, texts: [srcTitle]))
                        cards[cKey] = nc
                        return nc
                    }()
                    card.creditRefundAmount += src.amount
                    card.transactions.append(
                        InstrumentTxItem(
                            id: "inc_card_\(src.id.isEmpty ? "\(srcTitle)_\(src.amount)" : src.id)",
                            title: srcTitle,
                            subtitle: formatSubtitle(bank: issuer, last4: overrideLast4, category: src.category, isCard: true),
                            amount: src.amount,
                            isCredit: true,
                            timestamp: srcTs,
                            statusLabel: "Refund/Credit",
                            incomeId: src.id,
                            instrumentType: explicitIncomeOverride.type,
                            instrumentName: issuer,
                            instrumentLast4: overrideLast4
                        )
                    )
                case .peerTransfer:
                    let peerLabel = cleanP2pDisplayName(explicitIncomeOverride.name).nonEmpty ?? srcTitle
                    let pKey = p2pLookupKey(existing: p2pPeers, displayName: peerLabel, upiHandle: "")
                    let peer = p2pPeers[pKey] ?? {
                        let np = P2pBuilder(displayName: peerLabel, upiHandle: "")
                        p2pPeers[pKey] = np
                        return np
                    }()
                    peer.totalReceived += src.amount
                    if srcTs > peer.lastTimestamp { peer.lastTimestamp = srcTs }
                    peer.transactions.append(
                        InstrumentTxItem(
                            id: "inc_p2p_\(src.id.isEmpty ? "\(srcTitle)_\(src.amount)" : src.id)",
                            title: srcTitle,
                            subtitle: "Received from Peer",
                            amount: src.amount,
                            isCredit: true,
                            timestamp: srcTs,
                            statusLabel: "Received",
                            incomeId: src.id,
                            instrumentType: .peerTransfer,
                            instrumentName: peerLabel,
                            instrumentLast4: ""
                        )
                    )
                case .bankAccount:
                    let bName = normalizeBankName(explicitIncomeOverride.name).nonEmpty ?? "Bank Account"
                    let bKey = accountKey(bName, overrideLast4)
                    let acc = bankAccounts[bKey] ?? {
                        let na = BankAccBuilder(bankName: bName, last4: overrideLast4)
                        bankAccounts[bKey] = na
                        return na
                    }()
                    acc.totalCredits += src.amount
                    acc.transactions.append(
                        InstrumentTxItem(
                            id: "inc_bank_\(src.id.isEmpty ? "\(srcTitle)_\(src.amount)" : src.id)",
                            title: srcTitle,
                            subtitle: formatSubtitle(bank: bName, last4: overrideLast4, category: src.category, isCard: false),
                            amount: src.amount,
                            isCredit: true,
                            timestamp: srcTs,
                            statusLabel: "Received",
                            incomeId: src.id,
                            instrumentType: .bankAccount,
                            instrumentName: bName,
                            instrumentLast4: overrideLast4
                        )
                    )
                }
                continue
            }

            let srcText = "\(src.title) \(src.name)"
            let srcBank = resolveBankName("", extraTexts: [srcText])
            let srcLast4 = extractLast4(explicit: "", texts: [srcText])
            if srcBank.isEmpty && srcLast4.isEmpty { continue }
            let effectiveBank = srcBank.isEmpty ? "Bank Account" : srcBank
            let resolvedLast4: String
            if !srcLast4.isEmpty {
                resolvedLast4 = srcLast4
            } else if let only = knownSingleLast4ByBank[effectiveBank.lowercased()], only.count == 1, let first = only.first {
                resolvedLast4 = first
            } else {
                resolvedLast4 = ""
            }
            let bKey = accountKey(effectiveBank, resolvedLast4)
            let acc = bankAccounts[bKey] ?? {
                let na = BankAccBuilder(bankName: effectiveBank, last4: resolvedLast4)
                bankAccounts[bKey] = na
                return na
            }()
            acc.totalCredits += src.amount
            let itemId = "inc_bank_\(src.id.isEmpty ? "\(src.title)_\(src.amount)" : src.id)"
            acc.transactions.append(
                InstrumentTxItem(
                    id: itemId,
                    title: srcTitle,
                    subtitle: formatSubtitle(bank: effectiveBank, last4: resolvedLast4, category: src.category, isCard: false),
                    amount: src.amount,
                    isCredit: true,
                    timestamp: srcTs,
                    statusLabel: "Received",
                    incomeId: src.id,
                    instrumentType: .bankAccount,
                    instrumentName: effectiveBank,
                    instrumentLast4: resolvedLast4
                )
            )
        }

        let consolidatedAccounts = consolidateBankAccounts(bankAccounts)

        let sortedBankAccounts = consolidatedAccounts.map { key, b -> DetectedBankAccountSummary in
            let startBal: Double
            let endBal: Double
            let isInferred: Bool
            let isManual: Bool
            let diff: Double?
            if let manualStart = b.manualStartingBalance {
                startBal = manualStart
                endBal = manualStart + b.totalCredits - b.totalDebits
                isInferred = false
                isManual = true
                diff = b.latestBalance.map { $0 - endBal }
            } else if let alertBal = b.latestBalance {
                startBal = alertBal - b.totalCredits + b.totalDebits
                endBal = alertBal
                isInferred = true
                isManual = false
                diff = 0.0
            } else {
                startBal = 0.0
                endBal = b.totalCredits - b.totalDebits
                isInferred = false
                isManual = false
                diff = nil
            }
            return DetectedBankAccountSummary(
                key: key,
                bankName: b.bankName,
                last4: b.last4,
                totalDebits: b.totalDebits,
                totalCredits: b.totalCredits,
                latestBalance: b.latestBalance,
                selfTransferVolume: b.selfTransferVolume,
                txCount: b.transactions.count,
                transactions: b.transactions.sorted { $0.timestamp > $1.timestamp },
                startingBalance: startBal,
                endingBalance: endBal,
                isStartingBalanceInferred: isInferred,
                isStartingBalanceManual: isManual,
                reconciliationDiff: diff
            )
        }.sorted {
            let lhsFlow = $0.totalDebits + $0.totalCredits
            let rhsFlow = $1.totalDebits + $1.totalCredits
            if lhsFlow != rhsFlow { return lhsFlow > rhsFlow }
            let lhsBal = $0.latestBalance ?? 0.0
            let rhsBal = $1.latestBalance ?? 0.0
            if lhsBal != rhsBal { return lhsBal > rhsBal }
            return $0.bankName < $1.bankName
        }

        let sortedCards = cards.map { key, c -> DetectedCardSummary in
            let topMerchants = c.merchantTotals.sorted { $0.value > $1.value }.prefix(3).map(\.key)
            let manualStart = manualCardStarts[key]
            let startBal = manualStart ?? 0.0
            let endBal = c.kind == .creditCard
                ? startBal + c.totalSpent - c.creditRefundAmount
                : startBal + c.creditRefundAmount - c.totalSpent
            return DetectedCardSummary(
                key: key,
                issuerBank: c.issuerBank,
                last4: c.last4,
                kind: c.kind,
                cardNetwork: c.cardNetwork,
                totalSpent: c.totalSpent,
                creditRefundAmount: c.creditRefundAmount,
                txCount: c.transactions.count,
                topMerchants: Array(topMerchants),
                transactions: c.transactions.sorted { $0.timestamp > $1.timestamp },
                startingBalance: startBal,
                endingBalance: endBal,
                isStartingBalanceManual: manualStart != nil
            )
        }.sorted {
            if $0.totalSpent != $1.totalSpent { return $0.totalSpent > $1.totalSpent }
            if $0.kind != $1.kind { return $0.kind == .creditCard }
            return $0.issuerBank < $1.issuerBank
        }

        let sortedP2p = p2pPeers.map { key, p -> DetectedP2pPersonSummary in
            let manualStart = manualP2pStartsByName[p.displayName.lowercased()]
            let startBal = manualStart ?? 0.0
            let endBal = startBal + p.totalReceived - p.totalSent
            return DetectedP2pPersonSummary(
                key: key,
                displayName: p.displayName,
                upiHandle: p.upiHandle,
                totalSent: p.totalSent,
                totalReceived: p.totalReceived,
                netFlow: p.totalReceived - p.totalSent,
                txCount: p.transactions.count,
                lastTimestamp: p.lastTimestamp,
                transactions: p.transactions.sorted { $0.timestamp > $1.timestamp },
                startingBalance: startBal,
                endingBalance: endBal,
                isStartingBalanceManual: manualStart != nil
            )
        }.sorted { ($0.totalSent + $0.totalReceived) > ($1.totalSent + $1.totalReceived) }

        return AnalyticsAccountsAndP2pOverview(
            bankAccounts: sortedBankAccounts,
            cards: sortedCards,
            p2pTransfers: sortedP2p,
            totalP2pSent: sortedP2p.reduce(0.0) { $0 + $1.totalSent },
            totalP2pReceived: sortedP2p.reduce(0.0) { $0 + $1.totalReceived },
            totalCardSpend: sortedCards.reduce(0.0) { $0 + $1.totalSpent },
            totalAccountCredits: sortedBankAccounts.reduce(0.0) { $0 + $1.totalCredits },
            totalAccountDebits: sortedBankAccounts.reduce(0.0) { $0 + $1.totalDebits }
        )
    }

    public static func detectCardNetwork(issuerBank: String, texts: [String]) -> CardNetwork {
        let combined = "\(issuerBank) \(texts.joined(separator: " "))".lowercased()
        if combined.contains("amex") || combined.contains("american express") { return .amex }
        if combined.contains("rupay") { return .rupay }
        if combined.contains("mastercard") || combined.contains("master card") { return .mastercard }
        if matchesRegex(combined, pattern: #"\bvisa\b"#) { return .visa }
        return .unknown
    }

    private static func detectCardKind(
        tx: BankTransactionRecord,
        linkedDebit: DebitItem?,
        effectiveCategory: String = "",
        isCredit: Bool = false,
        isPeer: Bool = false
    ) -> PaymentInstrumentKind? {
        let strippedRaw = stripDisclaimerTail("\(tx.originalText) \(linkedDebit?.notes ?? "")")
        let cat = effectiveCategory.isEmpty ? tx.category : effectiveCategory
        let isCcBill = cat.caseInsensitiveCompare("CREDIT_CARD_BILL") == .orderedSame ||
            matchesRegex(strippedRaw, pattern: ccBillCuePattern)
        if isCcBill { return nil }

        if linkedDebit?.isActualCreditCardTransaction == true || tx.isCreditCardRecord {
            return .creditCard
        }

        let combined = "\(tx.classification) \(tx.bankName) \(strippedRaw)"
        let hasCc = matchesRegex(combined, pattern: creditCardCuePattern)
        let hasDc = matchesRegex(combined, pattern: debitCardCuePattern)
        if hasCc && !hasDc { return .creditCard }

        let creditFlag = isCredit || tx.type.caseInsensitiveCompare("CREDIT") == .orderedSame
        let isUpi = tx.classification.caseInsensitiveCompare("UPI") == .orderedSame
        let isPeerCls = tx.classification.caseInsensitiveCompare("Peer Transfer") == .orderedSame ||
            tx.classification.caseInsensitiveCompare("Peer") == .orderedSame
        if isPeer || creditFlag || isUpi || isPeerCls { return nil }

        let isAccountRail = matchesRegex(combined, pattern: accountRailCuePattern)
        if isAccountRail { return nil }

        if matchesRegex(strippedRaw, pattern: debitCardCuePattern) { return .debitCard }

        let normBank = resolveBankName(tx.bankName, extraTexts: [tx.originalText])
        let hasRealBank = isKnownBankIssuer(normBank) && !isRepeatedPersonSenderTitle(tx.bankName)
        if tx.classification.caseInsensitiveCompare("Debit Card") == .orderedSame && hasRealBank {
            return .debitCard
        }
        return nil
    }

    private static func stripDisclaimerTail(_ text: String) -> String {
        text.replacingOccurrences(of: disclaimerTailPattern, with: " ", options: .regularExpression)
    }

    private static let genericWalletPrefixes: [String] = [
        "cred ", "phonepe ", "gpay ", "google pay ", "paytm ", "bhim ",
        "amazon pay ", "navi ", "supermoney ", "super.money "
    ]

    private static func isGenericBankName(_ bankName: String) -> Bool {
        let lower = bankName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if lower.isEmpty || genericWalletTitles.contains(lower) { return true }
        if isKnownBankIssuer(lower) { return false }
        return genericWalletPrefixes.contains { lower.hasPrefix($0) }
    }

    public static func isKnownBankIssuer(_ bankName: String) -> Bool {
        let lower = bankName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if lower.isEmpty || genericWalletTitles.contains(lower) { return false }
        return knownBankKeywords.contains { kw in
            if kw.count <= 4 && !kw.contains(" ") {
                return matchesRegex(lower, pattern: "\\b\(NSRegularExpression.escapedPattern(for: kw))\\b")
            }
            return lower.contains(kw)
        }
    }

    public static func isRepeatedPersonSenderTitle(_ rawSender: String) -> Bool {
        let trimmed = rawSender.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty,
              let regex = try? NSRegularExpression(pattern: repeatedSenderTitlePattern),
              let match = regex.firstMatch(in: trimmed, range: NSRange(trimmed.startIndex..., in: trimmed)),
              let r1 = Range(match.range(at: 1), in: trimmed),
              let r2 = Range(match.range(at: 2), in: trimmed) else {
            return false
        }
        let left = String(trimmed[r1]).trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let right = String(trimmed[r2]).trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !left.isEmpty && !right.isEmpty else { return false }
        if isKnownBankIssuer(left) || isKnownBankIssuer(right) { return false }
        return left == right || left.contains(right) || right.contains(left)
    }

    public static func cleanP2pDisplayName(_ raw: String) -> String {
        var value = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !value.isEmpty else { return "" }
        if let regex = try? NSRegularExpression(pattern: repeatedSenderTitlePattern),
           let match = regex.firstMatch(in: value, range: NSRange(value.startIndex..., in: value)),
           let r1 = Range(match.range(at: 1), in: value),
           let r2 = Range(match.range(at: 2), in: value) {
            let left = String(value[r1]).trimmingCharacters(in: .whitespacesAndNewlines)
            let right = String(value[r2]).trimmingCharacters(in: .whitespacesAndNewlines)
            if left.lowercased() == right.lowercased() ||
                left.lowercased().contains(right.lowercased()) ||
                right.lowercased().contains(left.lowercased()) {
                value = left
            }
        }
        if let regex = try? NSRegularExpression(pattern: youPrefixPeerPattern),
           let match = regex.firstMatch(in: value, range: NSRange(value.startIndex..., in: value)),
           let r1 = Range(match.range(at: 1), in: value) {
            let candidate = String(value[r1]).trimmingCharacters(in: .whitespacesAndNewlines)
            if candidate.count >= 2 { value = candidate }
        }
        return value.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func isUnverifiedPaymentsBank(_ normalizedBank: String, extraTexts: [String]) -> Bool {
        guard normalizedBank == "Airtel Payments Bank" || normalizedBank == "Paytm Payments Bank" else {
            return false
        }
        let joined = extraTexts.filter { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }.joined(separator: " ")
        guard !joined.isEmpty else { return false }
        if normalizedBank == "Airtel Payments Bank" {
            return !matchesRegex(joined, pattern: airtelPaymentsPattern)
        }
        return !matchesRegex(joined, pattern: paytmPaymentsPattern)
    }

    private static func resolveBankName(_ primary: String, extraTexts: [String]) -> String {
        let normPrimary = normalizeBankName(primary)
        let unverifiedPayments = isUnverifiedPaymentsBank(normPrimary, extraTexts: extraTexts)
        if !normPrimary.isEmpty && !isGenericBankName(normPrimary) && !unverifiedPayments {
            return normPrimary
        }
        for text in extraTexts where !text.isEmpty {
            let extracted = normalizeBankName(extractBankFromNotes(text))
            if !extracted.isEmpty && !isGenericBankName(extracted) { return extracted }
        }
        return unverifiedPayments ? "Bank Account" : normPrimary
    }

    private static func consolidateBankAccounts(_ raw: [String: BankAccBuilder]) -> [String: BankAccBuilder] {
        var realByLast4: [String: Set<String>] = [:]
        var txBackedByLast4: [String: Set<String>] = [:]
        var realLast4sByBank: [String: Set<String>] = [:]
        var realBanks = Set<String>()
        var coreRetailBanks = Set<String>()

        for (key, acc) in raw where !isGenericBankName(acc.bankName) {
            let bLow = acc.bankName.lowercased()
            realBanks.insert(bLow)
            if !nonRetailAccountNames.contains(bLow) {
                coreRetailBanks.insert(bLow)
            }
            if acc.last4.count >= 4 {
                realByLast4[acc.last4, default: []].insert(key)
                realLast4sByBank[bLow, default: []].insert(acc.last4)
                if !acc.transactions.isEmpty {
                    txBackedByLast4[acc.last4, default: []].insert(key)
                }
            }
        }

        var merged: [String: BankAccBuilder] = [:]
        func mergeInto(_ targetKey: String, _ src: BankAccBuilder) {
            let target = merged[targetKey] ?? {
                let base = raw[targetKey]
                let nb = BankAccBuilder(bankName: base?.bankName ?? src.bankName, last4: base?.last4 ?? src.last4)
                merged[targetKey] = nb
                return nb
            }()
            target.totalDebits += src.totalDebits
            target.totalCredits += src.totalCredits
            target.selfTransferVolume += src.selfTransferVolume
            if let bal = src.latestBalance, src.latestBalanceTimestamp >= target.latestBalanceTimestamp {
                target.latestBalance = bal
                target.latestBalanceTimestamp = src.latestBalanceTimestamp
            }
            if let manual = src.manualStartingBalance, src.manualStartTimestamp >= target.manualStartTimestamp {
                target.manualStartingBalance = manual
                target.manualStartTimestamp = src.manualStartTimestamp
            }
            let rewriteGenericMeta = isGenericBankName(src.bankName) && !isGenericBankName(target.bankName)
            var existingIds = Set(target.transactions.map(\.id))
            for item in src.transactions where existingIds.insert(item.id).inserted {
                if rewriteGenericMeta {
                    let parts = item.subtitle.components(separatedBy: " · ")
                    let suffixCat = parts.count > 1 ? parts.dropFirst().joined(separator: " · ") : ""
                    let updated = InstrumentTxItem(
                        id: item.id,
                        title: item.title,
                        subtitle: formatSubtitle(target.bankName, last4: target.last4, category: suffixCat, isCard: false),
                        amount: item.amount,
                        isCredit: item.isCredit,
                        timestamp: item.timestamp,
                        statusLabel: item.statusLabel,
                        bankTxId: item.bankTxId,
                        debitId: item.debitId,
                        incomeId: item.incomeId,
                        instrumentType: item.instrumentType,
                        instrumentName: target.bankName,
                        instrumentLast4: target.last4
                    )
                    target.transactions.append(updated)
                } else {
                    target.transactions.append(item)
                }
            }
        }

        func isAbsorbableBalanceSeed(_ key: String, _ acc: BankAccBuilder) -> Bool {
            let bLow = acc.bankName.lowercased()
            let isBalOnlyPayments = acc.transactions.isEmpty &&
                (bLow == "airtel payments bank" || bLow == "paytm payments bank")
            let singleTxTarget: String? = (acc.last4.count >= 4 && txBackedByLast4[acc.last4]?.count == 1)
                ? txBackedByLast4[acc.last4]?.first
                : nil
            if let txKey = singleTxTarget, txKey != key {
                return isBalOnlyPayments
            }
            return false
        }

        var activeRealBanks = Set<String>()
        var activeCoreRetailBanks = Set<String>()
        var activeTxBackedCoreRetailBanks = Set<String>()
        for (key, acc) in raw where !isGenericBankName(acc.bankName) && !isAbsorbableBalanceSeed(key, acc) {
            let bLow = acc.bankName.lowercased()
            activeRealBanks.insert(bLow)
            if !nonRetailAccountNames.contains(bLow) {
                activeCoreRetailBanks.insert(bLow)
                if !acc.transactions.isEmpty {
                    activeTxBackedCoreRetailBanks.insert(bLow)
                }
            }
        }

        let ordered = raw.sorted { lhs, rhs in
            let lScore = (isGenericBankName(lhs.value.bankName) ? 0 : 2) +
                (lhs.value.last4.count >= 4 ? 1 : 0) +
                (lhs.value.transactions.isEmpty ? 0 : 1)
            let rScore = (isGenericBankName(rhs.value.bankName) ? 0 : 2) +
                (rhs.value.last4.count >= 4 ? 1 : 0) +
                (rhs.value.transactions.isEmpty ? 0 : 1)
            return lScore > rScore
        }

        let targetBankPool: Set<String>
        if activeTxBackedCoreRetailBanks.count == 1 {
            targetBankPool = activeTxBackedCoreRetailBanks
        } else if activeCoreRetailBanks.count == 1 {
            targetBankPool = activeCoreRetailBanks
        } else {
            targetBankPool = activeRealBanks
        }

        for (key, acc) in ordered {
            let bLow = acc.bankName.lowercased()
            let generic = isGenericBankName(acc.bankName)
            let singleTxBackedForLast4: String? = (acc.last4.count >= 4 && txBackedByLast4[acc.last4]?.count == 1)
                ? txBackedByLast4[acc.last4]?.first
                : nil
            let targetKey: String
            if isAbsorbableBalanceSeed(key, acc), let txKey = singleTxBackedForLast4 {
                targetKey = txKey
            } else if generic && acc.last4.count >= 4, let matches = realByLast4[acc.last4], matches.count == 1, let only = matches.first {
                targetKey = only
            } else if !generic && acc.last4.isEmpty, let nums = realLast4sByBank[bLow], nums.count == 1, let only = nums.first {
                targetKey = accountKey(acc.bankName, only)
            } else if !generic && acc.last4.count == 3, let matches = realLast4sByBank[bLow]?.filter({ $0.hasSuffix(acc.last4) }), matches.count == 1, let only = matches.first {
                targetKey = accountKey(acc.bankName, only)
            } else if generic && acc.last4.isEmpty && targetBankPool.count == 1, let onlyBank = targetBankPool.first,
                      let bankEntry = raw.first(where: { $0.value.bankName.lowercased() == onlyBank }) {
                if let nums = realLast4sByBank[onlyBank], nums.count == 1, let onlyL4 = nums.first {
                    targetKey = accountKey(bankEntry.value.bankName, onlyL4)
                } else {
                    targetKey = bankEntry.key
                }
            } else {
                targetKey = key
            }
            mergeInto(targetKey, acc)
        }
        return merged
    }

    private static func isTransactionP2p(
        tx: BankTransactionRecord,
        effectiveCategory: String,
        effectiveMerchant: String
    ) -> Bool {
        let cat = effectiveCategory.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        let cls = tx.classification.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if cat == DebitCategory.peerTransfer.rawValue || cat == "PEER TRANSFER" ||
            cls == "PEER TRANSFER" || cls == "PEER" || cls == "P2P" {
            return true
        }
        if cat == DebitCategory.selfTransfer.rawValue { return false }

        let combined = "\(tx.bankName) \(effectiveMerchant) \(tx.originalText)".lowercased()
        let hasMerchantKeyword = knownMerchantHints.contains { combined.contains($0) }
        let strippedRaw = stripDisclaimerTail(tx.originalText)
        let hasCardCue = matchesRegex(strippedRaw, pattern: creditCardCuePattern) ||
            matchesRegex(strippedRaw, pattern: debitCardCuePattern)
        if !hasMerchantKeyword && !hasCardCue {
            if isRepeatedPersonSenderTitle(tx.bankName) { return true }
            if matchesRegex(effectiveMerchant.trimmingCharacters(in: .whitespacesAndNewlines), pattern: youPrefixPeerPattern) { return true }
            if matchesRegex(tx.originalText, pattern: peerTextCuePattern) { return true }
        }

        let isGeneric = cat.isEmpty || cat == "GENERAL" || cat == "OTHER"
        guard isGeneric else { return false }

        let hasPersonalVpa = matchesRegex(combined, pattern: #"@(?:okaxis|okhdfcbank|okicici|oksbi|ybl|ibl|axl|paytm|ptsbi|ptaxis|pthdfc|ptyes|apl|upi)\b"#)
        return hasPersonalVpa && !hasMerchantKeyword
    }

    private static func extractP2pCounterparty(merchant: String, rawText: String, fallback: String) -> (String, String) {
        let vpa = firstMatch(merchant, pattern: #"(?i)\b([a-z0-9.\-_]{2,}@[a-z]{2,})\b"#)?.lowercased()
            ?? firstMatch(rawText, pattern: #"(?i)\b([a-z0-9.\-_]{2,}@[a-z]{2,})\b"#)?.lowercased()
            ?? ""

        var cleanMerchant = cleanP2pDisplayName(merchant)
        if let atIdx = cleanMerchant.firstIndex(of: "@") {
            cleanMerchant = String(cleanMerchant[..<atIdx])
        }
        cleanMerchant = cleanMerchant.replacingOccurrences(of: #"[._-]+"#, with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)

        let displayName: String
        if !cleanMerchant.isEmpty && !genericWalletTitles.contains(cleanMerchant.lowercased()) {
            displayName = toTitleCase(cleanMerchant)
        } else if !vpa.isEmpty {
            let local = String(vpa.prefix(while: { $0 != "@" }))
                .replacingOccurrences(of: #"[._-]+"#, with: " ", options: .regularExpression)
                .trimmingCharacters(in: .whitespacesAndNewlines)
            displayName = local.contains(where: \.isLetter) ? toTitleCase(local) : vpa
        } else {
            displayName = fallback
        }
        return (displayName, vpa)
    }

    private static func p2pLookupKey(existing: [String: P2pBuilder], displayName: String, upiHandle: String) -> String {
        let cleanHandle = upiHandle.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if !cleanHandle.isEmpty,
           let found = existing.first(where: { $0.value.upiHandle.caseInsensitiveCompare(cleanHandle) == .orderedSame }) {
            return found.key
        }
        let slug = displayName.lowercased().filter { $0.isLetter || $0.isNumber }
        if slug.count >= 3,
           let found = existing.first(where: { $0.value.displayName.lowercased().filter { $0.isLetter || $0.isNumber } == slug }) {
            return found.key
        }
        return cleanHandle.isEmpty ? "name:\(slug.isEmpty ? displayName.lowercased() : slug)" : "vpa:\(cleanHandle)"
    }

    public static func normalizeBankName(_ raw: String) -> String {
        let cleaned = raw
            .replacingOccurrences(of: #"(?i)^[a-z]{2}-"#, with: "", options: .regularExpression)
            .replacingOccurrences(of: #"(?i)-[spgt]$"#, with: "", options: .regularExpression)
            .replacingOccurrences(of: #"(?i)\bcredit\s*card\b|\bdebit\s*card\b|\bnetbanking\b|\balerts?\b"#, with: "", options: .regularExpression)
            .split(whereSeparator: { $0.isWhitespace })
            .joined(separator: " ")
        guard !cleaned.isEmpty else { return "" }
        let lower = cleaned.lowercased()
        if lower.contains("hdfc") { return "HDFC Bank" }
        if lower.contains("icici") { return "ICICI Bank" }
        if matchesRegex(lower, pattern: #"\bsbi\b"#) || lower.contains("state bank") || lower.contains("cbssbi") { return "SBI" }
        if lower.contains("axis") { return "Axis Bank" }
        if lower.contains("kotak") || lower.contains("kkbk") { return "Kotak Bank" }
        if lower.contains("idfc") { return "IDFC First" }
        if lower.contains("indusind") || lower.contains("indusb") { return "IndusInd Bank" }
        if lower.contains("yes bank") || lower.contains("yesbnk") || lower == "yesbk" { return "Yes Bank" }
        if lower.contains("amex") || lower.contains("american express") { return "Amex" }
        if matchesRegex(lower, pattern: #"\brbl\b"#) { return "RBL Bank" }
        if lower.contains("federal") || lower.contains("fedbnk") { return "Federal Bank" }
        if matchesRegex(lower, pattern: #"\bbob\b"#) || lower.contains("baroda") { return "Bank of Baroda" }
        if matchesRegex(lower, pattern: #"\bpnb\b"#) || lower.contains("punjab national") { return "PNB" }
        if lower.contains("canara") || lower.contains("canbnk") { return "Canara Bank" }
        if lower.contains("union bank") || lower.contains("unionb") { return "Union Bank" }
        if lower.contains("standard chartered") || lower.contains("scbl") { return "Standard Chartered" }
        if lower.contains("hsbc") { return "HSBC Bank" }
        if lower.contains("citibank") || lower.contains("citibk") || lower.contains("citi bank") { return "Citi Bank" }
        if matchesRegex(lower, pattern: #"\bdbs\b"#) { return "DBS Bank" }
        if lower.contains("au small") || lower.contains("aubank") { return "AU Small Finance Bank" }
        if lower.contains("bandhan") || lower.contains("bandhn") { return "Bandhan Bank" }
        if lower.contains("equitas") { return "Equitas Bank" }
        if lower.contains("onecard") { return "OneCard" }
        if lower.contains("jupiter") { return "Jupiter" }
        if lower.contains("fi money") { return "Fi Money" }
        if matchesRegex(lower, pattern: airtelPaymentsPattern) { return "Airtel Payments Bank" }
        if matchesRegex(lower, pattern: paytmPaymentsPattern) { return "Paytm Payments Bank" }
        if matchesRegex(lower, pattern: npsCuePattern) { return "NPS Account" }
        if matchesRegex(lower, pattern: epfCuePattern) { return "EPF Account" }
        if matchesRegex(lower, pattern: ppfCuePattern) { return "PPF Account" }
        return toTitleCase(cleaned)
    }

    private static func extractBankTxToken(_ text: String) -> String? {
        firstMatch(text, pattern: #"(?i)banktx:([A-Za-z0-9_\-]+)"#)?.lowercased()
    }

    private static func extractBankFromNotes(_ notes: String) -> String {
        if let fromApproved = firstMatch(
            notes,
            pattern: #"(?i)approved\s+from\s+([a-z0-9 &._:\-]+?)(?:\s+alert|\s*\.|\s+ref:|\s+banktx:|$)"#
        ), !fromApproved.isEmpty {
            let norm = normalizeBankName(fromApproved)
            if !norm.isEmpty && !isGenericBankName(norm) { return norm }
        }
        let lower = notes.lowercased()
        if lower.contains("hdfc") { return "HDFC Bank" }
        if lower.contains("icici") { return "ICICI Bank" }
        if matchesRegex(lower, pattern: #"\bsbi\b"#) || lower.contains("state bank") || lower.contains("cbssbi") { return "SBI" }
        if lower.contains("axis") { return "Axis Bank" }
        if lower.contains("kotak") || lower.contains("kkbk") { return "Kotak Bank" }
        if lower.contains("idfc") { return "IDFC First" }
        if lower.contains("indusind") || lower.contains("indusb") { return "IndusInd Bank" }
        if lower.contains("yes bank") || lower.contains("yesbnk") || lower.contains("yesbk") { return "Yes Bank" }
        if lower.contains("amex") || lower.contains("american express") { return "Amex" }
        if matchesRegex(lower, pattern: #"\brbl\b"#) { return "RBL Bank" }
        if lower.contains("federal") || lower.contains("fedbnk") { return "Federal Bank" }
        if matchesRegex(lower, pattern: #"\bbob\b"#) || lower.contains("baroda") { return "Bank of Baroda" }
        if matchesRegex(lower, pattern: #"\bpnb\b"#) || lower.contains("punjab national") { return "PNB" }
        if lower.contains("canara") || lower.contains("canbnk") { return "Canara Bank" }
        if lower.contains("union bank") || lower.contains("unionb") { return "Union Bank" }
        if lower.contains("standard chartered") || lower.contains("scbl") { return "Standard Chartered" }
        if lower.contains("hsbc") { return "HSBC Bank" }
        if lower.contains("citibank") || lower.contains("citibk") || lower.contains("citi bank") { return "Citi Bank" }
        if matchesRegex(lower, pattern: #"\bdbs\b"#) { return "DBS Bank" }
        if lower.contains("au small") || lower.contains("aubank") { return "AU Small Finance Bank" }
        if lower.contains("bandhan") || lower.contains("bandhn") { return "Bandhan Bank" }
        if lower.contains("equitas") { return "Equitas Bank" }
        if lower.contains("onecard") { return "OneCard" }
        if lower.contains("jupiter") { return "Jupiter" }
        if lower.contains("fi money") { return "Fi Money" }
        if matchesRegex(lower, pattern: airtelPaymentsPattern) { return "Airtel Payments Bank" }
        if matchesRegex(lower, pattern: paytmPaymentsPattern) { return "Paytm Payments Bank" }
        if matchesRegex(lower, pattern: npsCuePattern) { return "NPS Account" }
        if matchesRegex(lower, pattern: epfCuePattern) { return "EPF Account" }
        if matchesRegex(lower, pattern: ppfCuePattern) { return "PPF Account" }
        return ""
    }

    private static func extractLast4Digits(_ raw: String) -> String {
        let digits = raw.filter(\.isNumber)
        if digits.count >= 4 { return String(digits.suffix(4)) }
        if digits.count == 3 { return digits }
        return ""
    }

    private static func extractLast4(explicit: String, texts: [String]) -> String {
        let direct = extractLast4Digits(explicit)
        if direct.count >= 4 { return direct }
        for text in texts where !text.isEmpty {
            if let m = firstMatch(text, pattern: #"(?i)(?:card|cc|dc|a/?c|acct|account|ending(?:\s+(?:in|with))?|no\.?|num\.?|number|xx+|\*+|•{2,}|\.{2,})\s*[-:#]*\s*(?:xx+|\*+|x+|•+|\.+)*\d*?(\d{4})\b"#) {
                return m
            }
            if let m = firstMatch(text, pattern: #"(?i)(?:xx+|\*{2,}|x{2,}|•{2,}|\.{2,})[- ]?\d*?(\d{4})\b"#) {
                return m
            }
        }
        if direct.count == 3 { return direct }
        for text in texts where !text.isEmpty {
            if let m = firstMatch(text, pattern: #"(?i)(?:a/?c|acct|account)\s*(?:no\.?|ending(?:\s+(?:in|with))?)?\s*[-:#]*\s*(?:xx+|\*+|x+)(\d{3})\b"#) {
                return m
            }
        }
        return ""
    }

    private static func accountKey(_ bankName: String, _ last4: String) -> String {
        "\(bankName.lowercased())|\(last4.isEmpty ? "unnumbered" : last4)"
    }

    private static func cardKey(_ issuerBank: String, _ last4: String, _ kind: PaymentInstrumentKind) -> String {
        "\(kind.rawValue)|\(issuerBank.lowercased())|\(last4.isEmpty ? "unnumbered" : last4)"
    }

    private static func formatSubtitle(bank: String, last4: String, category: String, isCard: Bool) -> String {
        var result = bank
        if !last4.isEmpty { result += " XX\(last4)" }
        if !category.isEmpty {
            result += " · \(AdaptiveLearningEngine.displayNameForExpenseCategory(category))"
        } else if isCard {
            result += " · Card"
        }
        return result
    }

    public static func encodeInstrumentTag(
        type: TransactionInstrumentType,
        name: String,
        last4: String = ""
    ) -> String {
        let safeName = name
            .replacingOccurrences(of: "|", with: " ")
            .replacingOccurrences(of: "[", with: " ")
            .replacingOccurrences(of: "]", with: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let safeLast4 = type == .peerTransfer ? "" : extractLast4Digits(last4)
        return "[inst:\(type.rawValue)|\(safeName)|\(safeLast4)]"
    }

    public static func parseInstrumentTag(_ text: String?) -> ResolvedTransactionInstrument? {
        guard let text, !text.isEmpty else { return nil }
        let pattern = #"\[inst:(BANK_ACCOUNT|CREDIT_CARD|DEBIT_CARD|PEER_TRANSFER)\|([^|\]]*)\|([^|\]]*)\]"#
        guard let regex = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive]) else { return nil }
        let range = NSRange(text.startIndex..<text.endIndex, in: text)
        guard let match = regex.firstMatch(in: text, options: [], range: range),
              match.numberOfRanges >= 4,
              let typeRange = Range(match.range(at: 1), in: text),
              let nameRange = Range(match.range(at: 2), in: text),
              let last4Range = Range(match.range(at: 3), in: text),
              let type = TransactionInstrumentType(rawValue: String(text[typeRange]).uppercased()) else {
            return nil
        }
        let name = String(text[nameRange]).trimmingCharacters(in: .whitespacesAndNewlines)
        let last4 = type == .peerTransfer ? "" : extractLast4Digits(String(text[last4Range]))
        return ResolvedTransactionInstrument(type: type, name: name, last4: last4, isExplicitOverride: true)
    }

    public static func stripInstrumentTag(_ text: String) -> String {
        let pattern = #"\[inst:(BANK_ACCOUNT|CREDIT_CARD|DEBIT_CARD|PEER_TRANSFER)\|[^|\]]*\|[^|\]]*\]"#
        let stripped = text.replacingOccurrences(of: pattern, with: "", options: [.regularExpression, .caseInsensitive])
        return stripped.replacingOccurrences(of: #"\s{2,}"#, with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public static func upsertInstrumentTagInNotes(
        _ notes: String,
        type: TransactionInstrumentType,
        name: String,
        last4: String = ""
    ) -> String {
        let cleaned = stripInstrumentTag(notes)
        let tag = encodeInstrumentTag(type: type, name: name, last4: last4)
        return cleaned.isEmpty ? tag : "\(cleaned) \(tag)"
    }

    public static func resolveInstrumentForBankTx(
        _ tx: BankTransactionRecord,
        linkedDebit: DebitItem? = nil,
        linkedIncome: IncomeSource? = nil
    ) -> ResolvedTransactionInstrument {
        if let explicit = parseInstrumentTag(linkedDebit?.notes)
            ?? parseInstrumentTag(linkedIncome?.instrumentTag)
            ?? parseInstrumentTag(tx.originalText) {
            return explicit
        }
        let effectiveCategory = linkedDebit?.category.nonEmpty ?? linkedIncome?.category.nonEmpty ?? tx.category
        let effectiveMerchant = (linkedDebit?.displayTitle.nonEmpty ?? linkedIncome?.title.nonEmpty ?? (tx.merchant.isEmpty ? tx.bankName : tx.merchant))
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let last4 = extractLast4(explicit: tx.accountNumberLast4, texts: [tx.originalText, linkedDebit?.notes ?? ""])
        let normBank = resolveBankName(tx.bankName, extraTexts: [tx.originalText, tx.merchant, linkedDebit?.notes ?? ""]).nonEmpty ?? "Bank Account"
        let isBankKnownReal = isKnownBankIssuer(normBank)
        let isFakePersonBank = !isBankKnownReal && (isRepeatedPersonSenderTitle(tx.bankName) || isRepeatedPersonSenderTitle(normBank) || normBank.contains(":"))
        let isP2p = isTransactionP2p(tx: tx, effectiveCategory: effectiveCategory, effectiveMerchant: effectiveMerchant)
        let cardKind = detectCardKind(
            tx: tx,
            linkedDebit: linkedDebit,
            effectiveCategory: effectiveCategory,
            isCredit: tx.type.caseInsensitiveCompare("CREDIT") == .orderedSame,
            isPeer: isP2p || isFakePersonBank
        )
        if cardKind == .creditCard {
            return ResolvedTransactionInstrument(type: .creditCard, name: normBank, last4: last4)
        } else if cardKind == .debitCard {
            return ResolvedTransactionInstrument(type: .debitCard, name: normBank, last4: last4)
        } else if isP2p || isFakePersonBank {
            let peerName = cleanP2pDisplayName(effectiveMerchant).nonEmpty ?? cleanP2pDisplayName(tx.bankName).nonEmpty ?? "Peer"
            return ResolvedTransactionInstrument(type: .peerTransfer, name: peerName, last4: "")
        } else {
            return ResolvedTransactionInstrument(type: .bankAccount, name: normBank, last4: last4)
        }
    }

    public static func resolveInstrumentForDebit(
        _ debit: DebitItem,
        linkedBankTx: BankTransactionRecord? = nil
    ) -> ResolvedTransactionInstrument {
        if let explicit = parseInstrumentTag(debit.notes) ?? parseInstrumentTag(linkedBankTx?.originalText) {
            return explicit
        }
        if let linkedBankTx {
            return resolveInstrumentForBankTx(linkedBankTx, linkedDebit: debit)
        }
        let title = debit.displayTitle
        let last4 = extractLast4(explicit: "", texts: [debit.notes, debit.title])
        let notesBank = normalizeBankName(extractBankFromNotes(debit.notes))
        let cardIssuerBank = normalizeBankName(extractBankFromNotes("\(debit.notes) \(debit.title)"))
        let strippedText = stripDisclaimerTail("\(debit.title) \(debit.notes)")
        let hasAccountRail = matchesRegex(strippedText, pattern: accountRailCuePattern)
        let isCcBill = debit.category.caseInsensitiveCompare("CREDIT_CARD_BILL") == .orderedSame ||
            matchesRegex(strippedText, pattern: ccBillCuePattern)
        let isApprovedLegacyAlert = debit.notes.lowercased().contains("approved from")
        let approvedSender = debit.notes.components(separatedBy: "Approved from ").dropFirst().first?
            .components(separatedBy: " alert").first ?? ""
        let isPeer = debit.category.caseInsensitiveCompare(DebitCategory.peerTransfer.rawValue) == .orderedSame ||
            debit.category.caseInsensitiveCompare("Peer Transfer") == .orderedSame ||
            isRepeatedPersonSenderTitle(approvedSender) ||
            matchesRegex(title, pattern: youPrefixPeerPattern) ||
            matchesRegex(strippedText, pattern: peerTextCuePattern)
        let isFakeBank = !notesBank.isEmpty && !isKnownBankIssuer(notesBank) && (isRepeatedPersonSenderTitle(notesBank) || notesBank.contains(":"))

        if !isCcBill && debit.isActualCreditCardTransaction {
            return ResolvedTransactionInstrument(type: .creditCard, name: cardIssuerBank.nonEmpty ?? "Credit Card", last4: last4)
        } else if isPeer || isFakeBank {
            return ResolvedTransactionInstrument(type: .peerTransfer, name: cleanP2pDisplayName(title).nonEmpty ?? "Peer", last4: "")
        } else if !hasAccountRail && matchesRegex(strippedText, pattern: debitCardCuePattern) {
            return ResolvedTransactionInstrument(type: .debitCard, name: cardIssuerBank.nonEmpty ?? "Debit Card", last4: last4)
        } else if !isApprovedLegacyAlert && !hasAccountRail && debit.isPaidViaDebitCard {
            return ResolvedTransactionInstrument(type: .debitCard, name: cardIssuerBank.nonEmpty ?? "Debit Card", last4: last4)
        } else if !notesBank.isEmpty && isKnownBankIssuer(notesBank) {
            return ResolvedTransactionInstrument(type: .bankAccount, name: notesBank, last4: last4)
        } else {
            return ResolvedTransactionInstrument(type: .bankAccount, name: "Bank", last4: last4)
        }
    }

    public static func resolveInstrumentForIncome(
        _ income: IncomeSource,
        linkedBankTx: BankTransactionRecord? = nil
    ) -> ResolvedTransactionInstrument {
        if let explicit = parseInstrumentTag(income.instrumentTag) ?? parseInstrumentTag(linkedBankTx?.originalText) {
            return explicit
        }
        if let linkedBankTx {
            return resolveInstrumentForBankTx(linkedBankTx, linkedIncome: income)
        }
        let text = "\(income.title) \(income.name)"
        let bank = resolveBankName("", extraTexts: [text])
        let last4 = extractLast4(explicit: "", texts: [text])
        let isPeer = income.category.caseInsensitiveCompare(DebitCategory.peerTransfer.rawValue) == .orderedSame ||
            income.category.caseInsensitiveCompare("Peer Transfer") == .orderedSame
        if isPeer {
            return ResolvedTransactionInstrument(type: .peerTransfer, name: cleanP2pDisplayName(income.title.nonEmpty ?? income.name).nonEmpty ?? "Peer", last4: "")
        } else if !bank.isEmpty {
            return ResolvedTransactionInstrument(type: .bankAccount, name: bank, last4: last4)
        } else {
            return ResolvedTransactionInstrument(type: .bankAccount, name: "Bank", last4: last4)
        }
    }

    private static func toTitleCase(_ text: String) -> String {
        text.split(whereSeparator: { $0.isWhitespace }).map { raw in
            let lower = raw.lowercased()
            if lower == "upi" { return "UPI" }
            if lower == "bank" { return "Bank" }
            return lower.prefix(1).uppercased() + lower.dropFirst()
        }.joined(separator: " ")
    }

    private static func firstMatch(_ text: String, pattern: String) -> String? {
        guard let regex = try? NSRegularExpression(pattern: pattern, options: []) else { return nil }
        let range = NSRange(text.startIndex..<text.endIndex, in: text)
        guard let match = regex.firstMatch(in: text, options: [], range: range),
              match.numberOfRanges >= 2,
              let r = Range(match.range(at: 1), in: text) else {
            return nil
        }
        return String(text[r]).trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func matchesRegex(_ text: String, pattern: String) -> Bool {
        text.range(of: pattern, options: .regularExpression) != nil
    }
}

private extension String {
    var nonEmpty: String? {
        let trimmed = trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }
}
