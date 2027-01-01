import Foundation

/// Precision Self-Learning Engine for iOS mirroring Android's `AdaptiveLearningEngine.kt`:
/// 1. Extracts true counterparty/payee keys (never bank names, generic rails, or poisoned substrings).
/// 2. Records learned rules from debit edits, pending transaction edits, approvals, rejections,
///    and income modifications (also creating alias rules on renamed titles).
/// 3. Auto-identifies category, custom category name, and tags whenever any new transaction is created.
/// 4. Protects incoming CREDIT transactions from being overwritten with expense categories.
public enum AdaptiveLearningEngine {

    public struct EvaluationResult: Sendable, Equatable {
        public let isSuppressed: Bool
        public let suppressionReason: String?
        public let enhancedTx: BankTransactionRecord?
        public let matchedRule: LearnedTransactionRule?

        public init(
            isSuppressed: Bool = false,
            suppressionReason: String? = nil,
            enhancedTx: BankTransactionRecord? = nil,
            matchedRule: LearnedTransactionRule? = nil
        ) {
            self.isSuppressed = isSuppressed
            self.suppressionReason = suppressionReason
            self.enhancedTx = enhancedTx
            self.matchedRule = matchedRule
        }
    }

    public struct LearnedCategorySuggestion: Sendable, Equatable {
        public let categoryKey: String
        public let customCategoryName: String
        public let tags: [String]
        public let sourceLabel: String

        public init(
            categoryKey: String,
            customCategoryName: String = "",
            tags: [String] = [],
            sourceLabel: String = ""
        ) {
            self.categoryKey = categoryKey
            self.customCategoryName = customCategoryName
            self.tags = tags
            self.sourceLabel = sourceLabel
        }
    }

    private static let knownBrandAliases: [(String, [String])] = [
        ("swiggy", ["swiggy", "bundl technologies", "swiggypay", "swiggydineout"]),
        ("zomato", ["zomato"]),
        ("uber", ["uber"]),
        ("ola", ["ola", "olacabs", "ani technologies"]),
        ("blinkit", ["blinkit", "grofers", "blink commerce", "blnkcommerce"]),
        ("zepto", ["zepto", "kiranakart", "kirana kart"]),
        ("instamart", ["instamart", "swiggy instamart"]),
        ("amazon", ["amazon", "amazonpay", "amazon pay"]),
        ("flipkart", ["flipkart"]),
        ("myntra", ["myntra"]),
        ("netflix", ["netflix"]),
        ("prime video", ["prime video", "amazon prime"]),
        ("hotstar", ["hotstar", "disney hotstar", "novi digital"]),
        ("spotify", ["spotify"]),
        ("bescom", ["bescom"]),
        ("tneb", ["tneb"]),
        ("tatapower", ["tatapower", "tata power"]),
        ("bookmyshow", ["bookmyshow"]),
        ("bigbasket", ["bigbasket", "supermarket grocery supplies"]),
        ("bbdaily", ["bbdaily", "bb daily"]),
        ("cult.fit", ["cult.fit", "cultfit"]),
        ("dunzo", ["dunzo"]),
        ("rapido", ["rapido", "roppen transportation"]),
        ("irctc", ["irctc", "indian railways"]),
        ("makemytrip", ["makemytrip"]),
        ("zerodha", ["zerodha"]),
        ("groww", ["groww", "nextbillion technology"]),
        ("dmart", ["dmart", "d-mart", "avenue supermarts"]),
        ("starbucks", ["starbucks"]),
        ("dominos", ["dominos", "domino's", "jubilant foodworks"]),
        ("mcdonalds", ["mcdonalds", "mcdonald's", "hardcastle restaurants"]),
        ("kfc", ["kfc"])
    ]

    private static let invalidGenericKeys: Set<String> = [
        "unknown", "bank", "bank account", "bank transaction", "banktransaction",
        "merchant", "merchant payment", "merchantpayment", "direct payment", "directpayment",
        "payment", "expense", "debit", "credit", "debit card", "credit card", "debitcard", "creditcard",
        "card", "upi", "upi payment", "upipayment", "upi transfer", "upitransfer",
        "imps", "neft", "rtgs", "atm", "pos", "transfer", "fund transfer", "money transfer",
        "online payment", "general", "other", "others", "misc", "miscellaneous", "cash",
        "withdrawal", "deposit", "salary", "income", "refund", "cashback", "bill", "bill payment",
        "alert", "sms", "notification", "transaction", "trf", "self", "via", "service", "services",
        "savings", "account", "customer", "dear", "pay", "paid", "sent", "received",
        "hdfc", "hdfc bank", "hdfcbank", "hdfcbk", "hdfccc",
        "sbi", "state bank", "state bank of india", "statebankofindia", "sbiinb", "sbicrd",
        "icici", "icici bank", "icicibank", "icicib", "icicic",
        "axis", "axis bank", "axisbank", "axisbk", "axiscr",
        "kotak", "kotak bank", "kotakbank", "kotak mahindra", "kotak mahindra bank", "kotakb", "kotakc",
        "pnb", "punjab national bank", "bob", "bank of baroda", "canara", "canara bank", "canbnk",
        "union", "union bank", "union bank of india", "unionb", "ubi",
        "indusind", "indusind bank", "indusb", "idfc", "idfc first", "idfc first bank", "idfcfb",
        "federal", "federal bank", "fedbnk", "yes bank", "yesbnk", "rbl", "rbl bank", "rblbnk",
        "au small finance bank", "aubank", "aurbl", "bandhan", "bandhan bank",
        "bank of india", "boi", "central bank", "central bank of india", "cbin",
        "iob", "indian overseas bank", "kvb", "karur vysya bank", "south indian bank",
        "karnataka bank", "city union bank", "cub", "dhanlaxmi bank", "j&k bank", "jkbank",
        "hsbc", "hsbc bank", "standard chartered", "scb", "scisms", "citi", "citi bank", "citibk",
        "dbs", "dbs bank", "amex", "american express", "onecard", "onecrd", "slice", "slice card",
        "scapia", "scapia card", "jupiter", "fi money", "equitas", "ujjivan",
        "gpay", "google pay", "googlepay", "phonepe", "paytm", "paytm payments bank",
        "bhim", "bhim upi", "navi", "fampay", "super money", "supermoney", "jiofinance",
        "airtel payments bank", "payu", "razorpay", "cashfree", "billdesk", "ccavenue", "bharatpe"
    ]

    private static let incomeCategories: Set<String> = [
        "SALARY", "FREELANCE", "INVESTMENT", "RENTAL", "REFUND", "CASHBACK", "OTHER", "INCOME", "DIVIDEND", "BONUS", "BUSINESS", "GIFT"
    ]

    private static let pureIncomeOnlyCategories: Set<String> = [
        "SALARY", "FREELANCE", "REFUND", "CASHBACK", "OTHER", "INCOME", "DIVIDEND", "BONUS", "BUSINESS", "GIFT"
    ]

    private static let telecomCategories: Set<String> = [
        "RECHARGE", "INTERNET", "PHONE", "UTILITIES", "MOBILE"
    ]

    private static let validDebitCategoryKeys: Set<String> = Set(DebitCategory.allCases.map { $0.rawValue })
    private static let validIncomeCategoryKeys: Set<String> = Set(IncomeCategory.allCases.map { $0.rawValue })

    private static let deterministicCategoryKeywords: [(String, [String])] = [
        ("OUTSIDE_FOOD", ["swiggy", "zomato", "dominos", "domino's", "pizza", "burger", "kfc", "mcdonalds", "mcdonald's", "starbucks", "cafe", "coffee", "restaurant", "biryani", "dining", "lunch", "dinner", "breakfast"]),
        ("GROCERIES", ["blinkit", "zepto", "instamart", "bigbasket", "bbdaily", "dmart", "d-mart", "grocery", "groceries", "supermarket", "vegetables", "fruits", "kirana"]),
        ("MILK", ["milk", "dairy", "nandini", "amul", "country delight"]),
        ("ELECTRICITY", ["bescom", "tneb", "tatapower", "tata power", "adani electricity", "electricity", "eb bill", "power bill", "mseb"]),
        ("RECHARGE", ["airtel", "jio", "bsnl", "vodafone", "recharge", "prepaid", "postpaid", "mobile bill"]),
        ("INTERNET", ["broadband", "act fibernet", "jiofiber", "airtel fiber", "wifi", "internet"]),
        ("FUEL", ["hpcl", "bpcl", "iocl", "indian oil", "shell", "petrol", "diesel", "fuel", "gas station"]),
        ("TRANSPORT", ["uber", "ola", "rapido", "metro", "auto", "cab", "taxi", "bus"]),
        ("TRAVEL", ["irctc", "makemytrip", "indigo", "air india", "flight", "hotel", "train", "railways"]),
        ("SHOPPING", ["amazon", "flipkart", "myntra", "ajio", "meesho", "nykaa", "shopping", "mall"]),
        ("OTT", ["netflix", "prime video", "hotstar", "spotify", "youtube premium", "sonyliv", "zee5"]),
        ("PHARMACY", ["apollo", "1mg", "pharmeasy", "medplus", "pharmacy", "medicine", "medicals", "tablet"]),
        ("HOSPITAL", ["hospital", "clinic", "doctor", "diagnostic", "lab test", "health check"]),
        ("INSURANCE", ["lic", "insurance", "premium", "hdfc ergo", "icici lombard", "star health"]),
        ("EMI", ["emi", "home loan", "car loan", "personal loan", "installment"]),
        ("RENT", ["rent", "landlord", "house rent", "pg rent"]),
        ("INVESTMENT", ["zerodha", "groww", "sip", "mutual fund", "nps", "ppf", "stocks"]),
        ("MAINTENANCE", ["maintenance", "society", "apartment", "association"]),
        ("SUBSCRIPTION", ["subscription", "icloud", "apple one", "membership", "cult.fit"]),
        ("PEER_TRANSFER", ["peer transfer", "split bill", "friend"])
    ]

    private static func containsWord(_ text: String, _ word: String) -> Bool {
        guard !text.isEmpty, !word.isEmpty else { return false }
        let escaped = NSRegularExpression.escapedPattern(for: word)
        let pattern = "(?<![a-z0-9])\(escaped)(?![a-z0-9])"
        return text.range(of: pattern, options: .regularExpression) != nil
    }

    private static func firstMatch(_ text: String, pattern: String) -> String? {
        guard let regex = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive]) else { return nil }
        let range = NSRange(text.startIndex..<text.endIndex, in: text)
        guard let match = regex.firstMatch(in: text, options: [], range: range),
              match.numberOfRanges >= 2,
              let r = Range(match.range(at: 1), in: text) else {
            return nil
        }
        return String(text[r]).trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public static func isValidPatternKey(_ patternKey: String) -> Bool {
        let key = patternKey.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if key.isEmpty || invalidGenericKeys.contains(key) { return false }
        if key.hasSuffix(" bank") || key.hasSuffix(" credit card") || key.hasSuffix(" debit card") { return false }
        if key.hasPrefix("approved from ") || key.hasPrefix("banktx") { return false }
        if key.range(of: #"^[\d\s*x_-]+$"#, options: .regularExpression) != nil { return false }
        if key.count < 3 && key != "vi" { return false }
        if !key.contains("@") && key != "vi" {
            let alphaCount = key.filter(\.isLetter).count
            if alphaCount < 2 { return false }
        }
        return true
    }

    public static func isPoisonedOrInvalidRule(_ rule: LearnedTransactionRule) -> Bool {
        let key = rule.patternKey.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard isValidPatternKey(key) else { return true }
        if key == "vi" {
            let catUpper = rule.learnedCategory.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
            let displayLower = "\(rule.merchantDisplayName) \(rule.learnedTitle)".lowercased()
            let looksTelecom = telecomCategories.contains(catUpper) ||
                containsWord(displayLower, "vi") ||
                displayLower.contains("vodafone") ||
                displayLower.contains("idea") ||
                displayLower.contains("recharge") ||
                displayLower.contains("prepaid") ||
                displayLower.contains("postpaid") ||
                displayLower.contains("mobile") ||
                displayLower.contains("sim")
            if !looksTelecom { return true }
        }
        return false
    }

    public static func purgePoisonedRules(_ rules: [LearnedTransactionRule]) -> [LearnedTransactionRule] {
        rules.filter { !isPoisonedOrInvalidRule($0) }
    }

    public static func normalizeCounterpartyKey(_ raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if trimmed.isEmpty { return "" }
        if trimmed.range(of: #"^[a-z0-9][a-z0-9._-]{1,40}@[a-z][a-z0-9]{1,18}$"#, options: .regularExpression) != nil {
            return trimmed
        }
        var s = trimmed
        s = s.replacingOccurrences(
            of: #"^(?:upi[-_/\s]+|pos[-_/\s]+|ecomm[-_/\s]+|neft[-_/\s]+|rtgs[-_/\s]+|imps[-_/\s]+|vpa[-_/\s]+)"#,
            with: "",
            options: .regularExpression
        )
        s = s.replacingOccurrences(
            of: #"\b(?:pvt\.?|ltd\.?|limited|private|llp|inc\.?|corp\.?)\b"#,
            with: " ",
            options: .regularExpression
        )
        s = s.replacingOccurrences(
            of: #"\b(?:india|bangalore|bengaluru|mumbai|delhi|hyderabad|chennai|pune|kolkata|noida|gurgaon|gurugram)\b"#,
            with: " ",
            options: .regularExpression
        )
        s = s.replacingOccurrences(of: #"[^a-z0-9\s]"#, with: " ", options: .regularExpression)
        s = s.replacingOccurrences(of: #"\b\d{4,}\b"#, with: " ", options: .regularExpression)
        let tokens = s.split(whereSeparator: { $0.isWhitespace })
            .map(String.init)
            .filter { !$0.isEmpty && ($0.count >= 2 || $0.allSatisfy(\.isLetter)) }
        let cleaned = tokens.joined(separator: " ")
        if !cleaned.isEmpty { return cleaned }
        return trimmed
            .replacingOccurrences(of: #"[^a-z0-9\s]"#, with: " ", options: .regularExpression)
            .split(whereSeparator: { $0.isWhitespace })
            .joined(separator: " ")
    }

    private static func isTelecomContext(_ text: String) -> Bool {
        let lower = text.lowercased()
        return ["recharge", "prepaid", "postpaid", "mobile bill", "data pack", "validity", "sim ", "dth", "fiber", "broadband"]
            .contains { lower.contains($0) }
    }

    private static func matchKnownBrand(_ candidate: String, allowTelecom: Bool) -> String? {
        let lower = candidate.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if lower.isEmpty { return nil }
        if containsWord(lower, "cred") || lower.contains("dreamplug") || lower.contains("cred.club") {
            return "cred"
        }
        if allowTelecom {
            if containsWord(lower, "airtel") || lower.contains("bharti airtel") { return "airtel" }
            if containsWord(lower, "jio") || lower.contains("reliance jio") { return "jio" }
            if containsWord(lower, "bsnl") { return "bsnl" }
            if lower == "vi" || containsWord(lower, "vodafone") || lower.contains("vi prepaid") || lower.contains("vi postpaid") ||
                (containsWord(lower, "idea") && !lower.contains("ideal")) {
                return "vi"
            }
        }
        for (canonical, aliases) in knownBrandAliases {
            if aliases.contains(where: { containsWord(lower, $0) }) {
                return canonical
            }
        }
        return nil
    }

    private static func extractPayeeVpa(_ text: String) -> String {
        firstMatch(text, pattern: #"\b([a-z0-9.\-_]{2,40}@[a-z]{2,18})\b"#)?.lowercased() ?? ""
    }

    private static func extractCounterpartyFromNotes(_ notes: String) -> String {
        if notes.isEmpty { return "" }
        if let candidate = firstMatch(
            notes,
            pattern: #"(?:^|[.\n])\s*(?:To|Payee)\s*:\s*([^.\n]+?)(?:\.\s*Ref:|\s*bankTx:|\.|$)"#
        ), isValidPatternKey(normalizeCounterpartyKey(candidate)) {
            return candidate
        }
        return ""
    }

    private static func extractCounterpartyFromBody(_ rawText: String) -> String {
        let patterns = [
            #"(?:paid\s+to|sent\s+to|trf\s+to|credited\s+to|at|to)\s+([A-Za-z0-9][A-Za-z0-9\s&\.\-@]{1,36}?)(?:\s+on\s|\s+via\s|\s+using\s|\.\s|Ref\b|Avl\b|UPI\b|$)"#,
            #"(?:received\s+from|from)\s+([A-Za-z0-9][A-Za-z0-9\s&\.\-@]{1,36}?)(?:\s+on\s|\s+via\s|\s+using\s|\.\s|$)"#
        ]
        for pat in patterns {
            if let candidate = firstMatch(rawText, pattern: pat),
               candidate.count >= 2,
               !candidate.lowercased().contains("a/c") {
                return candidate
            }
        }
        return ""
    }

    private static func keyFromCounterparty(_ counterparty: String, allowTelecom: Bool) -> String {
        let trimmed = counterparty.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "" }
        if let brand = matchKnownBrand(trimmed, allowTelecom: allowTelecom), isValidPatternKey(brand) {
            return brand
        }
        if trimmed.contains("@") {
            let vpa = extractPayeeVpa(trimmed)
            if !vpa.isEmpty {
                let handle = String(vpa.prefix(while: { $0 != "@" }))
                if let brand = matchKnownBrand(handle, allowTelecom: allowTelecom), isValidPatternKey(brand) {
                    return brand
                }
                if isValidPatternKey(vpa) { return vpa }
            }
        }
        let normalized = normalizeCounterpartyKey(trimmed)
        return isValidPatternKey(normalized) ? normalized : ""
    }

    public static func extractCandidatePatternKeys(
        merchant: String,
        rawText: String = "",
        sender: String = ""
    ) -> [String] {
        var keys: [String] = []
        var seen = Set<String>()
        func add(_ value: String) {
            if !value.isEmpty && seen.insert(value).inserted {
                keys.append(value)
            }
        }

        let lowerRaw = rawText.lowercased()
        let isApprovedNotes = lowerRaw.hasPrefix("approved from ") || lowerRaw.contains("banktx:")
        let allowTelecom = isTelecomContext(rawText)

        let bodyCounterparty: String
        if isApprovedNotes {
            bodyCounterparty = extractCounterpartyFromNotes(rawText)
        } else if !rawText.isEmpty {
            bodyCounterparty = extractCounterpartyFromBody(rawText)
        } else {
            bodyCounterparty = ""
        }

        if !bodyCounterparty.isEmpty {
            add(keyFromCounterparty(bodyCounterparty, allowTelecom: allowTelecom))
        }
        if keys.isEmpty && !merchant.isEmpty {
            add(keyFromCounterparty(merchant, allowTelecom: allowTelecom))
        }
        if !isApprovedNotes && !rawText.isEmpty {
            let vpa = extractPayeeVpa(rawText)
            if !vpa.isEmpty {
                add(keyFromCounterparty(vpa, allowTelecom: allowTelecom))
                if isValidPatternKey(vpa) { add(vpa) }
            }
        }
        if keys.isEmpty && !isApprovedNotes && !rawText.isEmpty {
            for (canonical, aliases) in knownBrandAliases {
                if aliases.contains(where: { containsWord(lowerRaw, $0) }) {
                    add(canonical)
                    break
                }
            }
            if keys.isEmpty && allowTelecom, let k = matchKnownBrand(lowerRaw, allowTelecom: true), isValidPatternKey(k) {
                add(k)
            }
        }
        return keys
    }

    public static func extractPatternKey(merchant: String, rawText: String = "", sender: String = "") -> String {
        extractCandidatePatternKeys(merchant: merchant, rawText: rawText, sender: sender).first ?? ""
    }

    public static func hasMatchingPatternKey(_ keysA: [String], _ keysB: [String]) -> Bool {
        guard !keysA.isEmpty, !keysB.isEmpty else { return false }
        let setB = Set(keysB)
        return keysA.contains { setB.contains($0) }
    }

    private static func upsertRule(_ rules: inout [LearnedTransactionRule], rule: LearnedTransactionRule) {
        if let idx = rules.firstIndex(where: {
            $0.patternKey.caseInsensitiveCompare(rule.patternKey) == .orderedSame &&
            $0.userId == rule.userId
        }) {
            rules[idx] = rule
        } else {
            var copy = rule
            if copy.id == 0 {
                copy.id = (rules.map(\.id).max() ?? 0) + 1
            }
            rules.insert(copy, at: 0)
        }
    }

    private static func findRule(in rules: [LearnedTransactionRule], patternKey: String, userId: String) -> LearnedTransactionRule? {
        rules.first {
            $0.patternKey.caseInsensitiveCompare(patternKey) == .orderedSame &&
            ($0.userId == userId || $0.userId.isEmpty || userId.isEmpty)
        }
    }

    private static func ruleScore(_ rule: LearnedTransactionRule) -> Int64 {
        Int64(rule.editCount * 3 + rule.approveCount) * 10_000_000 + (rule.updatedAt / 1000)
    }

    /// Learns from editing an existing debit item — updates original counterparty rule AND alias rule for renamed title.
    @discardableResult
    public static func learnFromDebitEdit(
        rules: inout [LearnedTransactionRule],
        oldItem: DebitItem,
        newItem: DebitItem,
        linkedTx: BankTransactionRecord? = nil
    ) -> LearnedTransactionRule? {
        let userId = newItem.userId.isEmpty ? oldItem.userId : newItem.userId
        rules = purgePoisonedRules(rules)

        let sourceRawText: String
        if let linked = linkedTx, !linked.originalText.isEmpty {
            sourceRawText = linked.originalText
        } else if !oldItem.notes.isEmpty {
            sourceRawText = oldItem.notes
        } else {
            sourceRawText = newItem.notes
        }

        let sourceOriginalMerchant: String
        if let linked = linkedTx, !linked.originalText.isEmpty {
            sourceOriginalMerchant = ""
        } else if let linked = linkedTx {
            sourceOriginalMerchant = linked.merchant
        } else {
            sourceOriginalMerchant = oldItem.title
        }

        let patternKey = extractPatternKey(
            merchant: sourceOriginalMerchant,
            rawText: sourceRawText,
            sender: linkedTx?.bankName ?? ""
        )
        guard isValidPatternKey(patternKey) else { return nil }

        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let existing = findRule(in: rules, patternKey: patternKey, userId: userId)
        let originalDisplay = existing?.merchantDisplayName.nonEmptyOrNil
            ?? sourceOriginalMerchant.trimmingCharacters(in: .whitespacesAndNewlines).nonEmptyOrNil
            ?? patternKey.capitalized

        let learnedCat = newItem.category.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
            .nonEmptyOrNil ?? existing?.learnedCategory ?? "GENERAL"
        let learnedTitle = newItem.title.trimmingCharacters(in: .whitespacesAndNewlines)
            .nonEmptyOrNil ?? existing?.learnedTitle ?? originalDisplay
        let learnedTags = newItem.tags.trimmingCharacters(in: .whitespacesAndNewlines)
            .nonEmptyOrNil ?? existing?.learnedTags ?? ""

        let updatedRule = LearnedTransactionRule(
            id: existing?.id ?? 0,
            userId: userId,
            patternKey: patternKey,
            merchantDisplayName: originalDisplay,
            matchType: patternKey.contains("@") ? "VPA" : "MERCHANT",
            learnedCategory: learnedCat,
            learnedCustomCategoryName: newItem.customCategoryName.trimmingCharacters(in: .whitespacesAndNewlines),
            learnedTitle: learnedTitle,
            learnedTags: learnedTags,
            isAutoIgnored: false,
            rejectCount: 0,
            approveCount: (existing?.approveCount ?? 0) + 1,
            editCount: (existing?.editCount ?? 0) + 1,
            notes: "Learned from user edit: '\(originalDisplay)' -> '\(learnedTitle)' [\(learnedCat)]",
            updatedAt: nowMs
        )
        upsertRule(&rules, rule: updatedRule)
        FinMoneyOnDeviceSlm.AdaptationStore.shared.record(
            merchantOrKey: patternKey,
            correctedCategory: learnedCat,
            rejected: false,
            preferredTitle: learnedTitle
        )

        // Alias rule when user renamed the title so future manual entries using the new title auto-categorize too
        let renamedTitle = newItem.title.trimmingCharacters(in: .whitespacesAndNewlines)
        let renamedKey = extractPatternKey(merchant: renamedTitle).nonEmptyOrNil ?? normalizeCounterpartyKey(renamedTitle)
        if !renamedKey.isEmpty && renamedKey != patternKey && isValidPatternKey(renamedKey) {
            let existingAlias = findRule(in: rules, patternKey: renamedKey, userId: userId)
            let aliasRule = LearnedTransactionRule(
                id: existingAlias?.id ?? 0,
                userId: userId,
                patternKey: renamedKey,
                merchantDisplayName: existingAlias?.merchantDisplayName.nonEmptyOrNil ?? renamedTitle,
                matchType: renamedKey.contains("@") ? "VPA" : "MERCHANT",
                learnedCategory: learnedCat,
                learnedCustomCategoryName: updatedRule.learnedCustomCategoryName,
                learnedTitle: renamedTitle,
                learnedTags: learnedTags,
                isAutoIgnored: false,
                rejectCount: 0,
                approveCount: existingAlias?.approveCount ?? 0,
                editCount: (existingAlias?.editCount ?? 0) + 1,
                notes: "Alias learned from user edit: '\(renamedTitle)' [\(learnedCat)]",
                updatedAt: nowMs
            )
            upsertRule(&rules, rule: aliasRule)
            FinMoneyOnDeviceSlm.AdaptationStore.shared.record(
                merchantOrKey: renamedKey,
                correctedCategory: learnedCat,
                rejected: false,
                preferredTitle: renamedTitle
            )
        }
        return updatedRule
    }

    /// Learns when the user edits a pending bank transaction's category or title before approval.
    @discardableResult
    public static func learnFromPendingEdit(
        rules: inout [LearnedTransactionRule],
        originalTx: BankTransactionRecord,
        newCategory: String,
        newTitle: String = "",
        customCategoryName: String = "",
        tags: String = "",
        userId: String = ""
    ) -> LearnedTransactionRule? {
        rules = purgePoisonedRules(rules)
        let patternKey = extractPatternKey(
            merchant: originalTx.originalText.isEmpty ? originalTx.merchant : "",
            rawText: originalTx.originalText,
            sender: originalTx.bankName
        ).nonEmptyOrNil ?? extractPatternKey(merchant: originalTx.merchant, rawText: "", sender: originalTx.bankName)
        guard isValidPatternKey(patternKey) else { return nil }

        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let existing = findRule(in: rules, patternKey: patternKey, userId: userId)
        let originalDisplay = existing?.merchantDisplayName.nonEmptyOrNil
            ?? originalTx.merchant.nonEmptyOrNil
            ?? patternKey.capitalized
        let finalCategory = newCategory.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
            .nonEmptyOrNil ?? existing?.learnedCategory ?? originalTx.category.uppercased().nonEmptyOrNil ?? "GENERAL"
        let finalTitle = newTitle.trimmingCharacters(in: .whitespacesAndNewlines)
            .nonEmptyOrNil ?? existing?.learnedTitle ?? originalTx.merchant.nonEmptyOrNil ?? originalDisplay
        let finalTags = tags.trimmingCharacters(in: .whitespacesAndNewlines).nonEmptyOrNil ?? existing?.learnedTags ?? ""

        let rule = LearnedTransactionRule(
            id: existing?.id ?? 0,
            userId: userId,
            patternKey: patternKey,
            merchantDisplayName: originalDisplay,
            matchType: patternKey.contains("@") ? "VPA" : "MERCHANT",
            learnedCategory: finalCategory,
            learnedCustomCategoryName: customCategoryName.trimmingCharacters(in: .whitespacesAndNewlines).nonEmptyOrNil ?? existing?.learnedCustomCategoryName ?? "",
            learnedTitle: finalTitle,
            learnedTags: finalTags,
            isAutoIgnored: false,
            rejectCount: 0,
            approveCount: existing?.approveCount ?? 0,
            editCount: (existing?.editCount ?? 0) + 1,
            notes: "Learned from pending edit: '\(originalDisplay)' -> '\(finalTitle)' [\(finalCategory)]",
            updatedAt: nowMs
        )
        upsertRule(&rules, rule: rule)
        FinMoneyOnDeviceSlm.AdaptationStore.shared.record(
            merchantOrKey: patternKey,
            correctedCategory: finalCategory,
            rejected: false,
            preferredTitle: finalTitle
        )

        let trimmedNewTitle = newTitle.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedNewTitle.isEmpty {
            let renamedKey = extractPatternKey(merchant: trimmedNewTitle).nonEmptyOrNil ?? normalizeCounterpartyKey(trimmedNewTitle)
            if !renamedKey.isEmpty && renamedKey != patternKey && isValidPatternKey(renamedKey) {
                let existingAlias = findRule(in: rules, patternKey: renamedKey, userId: userId)
                let aliasRule = LearnedTransactionRule(
                    id: existingAlias?.id ?? 0,
                    userId: userId,
                    patternKey: renamedKey,
                    merchantDisplayName: existingAlias?.merchantDisplayName.nonEmptyOrNil ?? trimmedNewTitle,
                    matchType: renamedKey.contains("@") ? "VPA" : "MERCHANT",
                    learnedCategory: finalCategory,
                    learnedCustomCategoryName: rule.learnedCustomCategoryName,
                    learnedTitle: trimmedNewTitle,
                    learnedTags: finalTags,
                    isAutoIgnored: false,
                    rejectCount: 0,
                    approveCount: existingAlias?.approveCount ?? 0,
                    editCount: (existingAlias?.editCount ?? 0) + 1,
                    notes: "Alias learned from pending edit: '\(trimmedNewTitle)' [\(finalCategory)]",
                    updatedAt: nowMs
                )
                upsertRule(&rules, rule: aliasRule)
                FinMoneyOnDeviceSlm.AdaptationStore.shared.record(
                    merchantOrKey: renamedKey,
                    correctedCategory: finalCategory,
                    rejected: false,
                    preferredTitle: trimmedNewTitle
                )
            }
        }
        return rule
    }

    @discardableResult
    public static func learnFromTransactionApproval(
        rules: inout [LearnedTransactionRule],
        tx: BankTransactionRecord,
        customCategory: String? = nil,
        customTitle: String? = nil,
        userId: String = ""
    ) -> LearnedTransactionRule? {
        rules = purgePoisonedRules(rules)
        let patternKey = extractPatternKey(
            merchant: tx.originalText.isEmpty ? tx.merchant : "",
            rawText: tx.originalText,
            sender: tx.bankName
        ).nonEmptyOrNil ?? extractPatternKey(merchant: tx.merchant, rawText: "", sender: tx.bankName)
        guard isValidPatternKey(patternKey) else { return nil }

        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let existing = findRule(in: rules, patternKey: patternKey, userId: userId)
        let originalDisplay = existing?.merchantDisplayName.nonEmptyOrNil ?? tx.merchant.nonEmptyOrNil ?? patternKey.capitalized
        let finalCategory = customCategory?.trimmingCharacters(in: .whitespacesAndNewlines).uppercased().nonEmptyOrNil
            ?? tx.category.trimmingCharacters(in: .whitespacesAndNewlines).uppercased().nonEmptyOrNil
            ?? existing?.learnedCategory
            ?? "GENERAL"
        let finalTitle = customTitle?.trimmingCharacters(in: .whitespacesAndNewlines).nonEmptyOrNil
            ?? tx.merchant.trimmingCharacters(in: .whitespacesAndNewlines).nonEmptyOrNil
            ?? existing?.learnedTitle
            ?? originalDisplay

        let updatedRule = LearnedTransactionRule(
            id: existing?.id ?? 0,
            userId: userId,
            patternKey: patternKey,
            merchantDisplayName: originalDisplay,
            matchType: patternKey.contains("@") ? "VPA" : "MERCHANT",
            learnedCategory: finalCategory,
            learnedCustomCategoryName: existing?.learnedCustomCategoryName ?? "",
            learnedTitle: finalTitle,
            learnedTags: existing?.learnedTags ?? "",
            isAutoIgnored: false,
            rejectCount: 0,
            approveCount: (existing?.approveCount ?? 0) + 1,
            editCount: existing?.editCount ?? 0,
            notes: "Approved by user: '\(originalDisplay)' -> '\(finalTitle)' [\(finalCategory)]",
            updatedAt: nowMs
        )
        upsertRule(&rules, rule: updatedRule)
        FinMoneyOnDeviceSlm.AdaptationStore.shared.record(
            merchantOrKey: patternKey,
            correctedCategory: finalCategory,
            rejected: false,
            preferredTitle: finalTitle
        )
        return updatedRule
    }

    @discardableResult
    public static func learnFromTransactionRejection(
        rules: inout [LearnedTransactionRule],
        tx: BankTransactionRecord,
        reason: String? = nil,
        userId: String = ""
    ) -> LearnedTransactionRule? {
        rules = purgePoisonedRules(rules)
        let patternKey = extractPatternKey(
            merchant: tx.originalText.isEmpty ? tx.merchant : "",
            rawText: tx.originalText,
            sender: tx.bankName
        ).nonEmptyOrNil ?? extractPatternKey(merchant: tx.merchant, rawText: "", sender: tx.bankName)
        guard isValidPatternKey(patternKey) else { return nil }

        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let existing = findRule(in: rules, patternKey: patternKey, userId: userId)
        let originalDisplay = existing?.merchantDisplayName.nonEmptyOrNil ?? tx.merchant.nonEmptyOrNil ?? patternKey.capitalized
        let newRejectCount = (existing?.rejectCount ?? 0) + 1
        let lowerReason = (reason ?? "").lowercased()
        let explicitMute = lowerReason.contains("never") || lowerReason.contains("spam") || lowerReason.contains("not an expense")
        let shouldAutoIgnore = newRejectCount >= 2 || explicitMute

        let updatedRule = LearnedTransactionRule(
            id: existing?.id ?? 0,
            userId: userId,
            patternKey: patternKey,
            merchantDisplayName: originalDisplay,
            matchType: patternKey.contains("@") ? "VPA" : "MERCHANT",
            learnedCategory: existing?.learnedCategory ?? tx.category,
            learnedCustomCategoryName: existing?.learnedCustomCategoryName ?? "",
            learnedTitle: existing?.learnedTitle ?? tx.merchant,
            learnedTags: existing?.learnedTags ?? "",
            isAutoIgnored: shouldAutoIgnore,
            rejectCount: newRejectCount,
            approveCount: existing?.approveCount ?? 0,
            editCount: existing?.editCount ?? 0,
            notes: "Rejected \(newRejectCount) time(s). Auto-ignored: \(shouldAutoIgnore).",
            updatedAt: nowMs
        )
        upsertRule(&rules, rule: updatedRule)
        FinMoneyOnDeviceSlm.AdaptationStore.shared.record(
            merchantOrKey: patternKey,
            rejected: true
        )
        return updatedRule
    }

    public static func evaluateAndApply(
        rules: [LearnedTransactionRule],
        parsedTx: BankTransactionRecord?,
        rawText: String,
        sender: String
    ) -> EvaluationResult {
        guard let parsedTx else { return EvaluationResult() }
        let candidateKeys = extractCandidatePatternKeys(merchant: parsedTx.merchant, rawText: rawText, sender: sender)
        guard !candidateKeys.isEmpty else { return EvaluationResult(enhancedTx: parsedTx) }

        let validRules = purgePoisonedRules(rules)
        var matched: LearnedTransactionRule?
        for key in candidateKeys where isValidPatternKey(key) {
            if let rule = validRules.first(where: { $0.patternKey.caseInsensitiveCompare(key) == .orderedSame }) {
                matched = rule
                break
            }
        }
        guard let rule = matched else { return EvaluationResult(enhancedTx: parsedTx) }

        if rule.isAutoIgnored {
            return EvaluationResult(
                isSuppressed: true,
                suppressionReason: "Auto-rejected based on \(rule.rejectCount) previous rejections of '\(rule.patternKey)'",
                enhancedTx: parsedTx,
                matchedRule: rule
            )
        }

        // Direction guard: never overwrite an incoming CREDIT with a DEBIT expense rule
        if parsedTx.type.caseInsensitiveCompare("CREDIT") == .orderedSame {
            let learnedCatUpper = rule.learnedCategory.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
            if !learnedCatUpper.isEmpty && !incomeCategories.contains(learnedCatUpper) {
                return EvaluationResult(enhancedTx: parsedTx)
            }
        }

        var enhanced = parsedTx
        if !rule.learnedCategory.isEmpty {
            enhanced.category = rule.learnedCategory
        }
        if !rule.learnedTitle.isEmpty {
            enhanced.merchant = rule.learnedTitle
        }
        return EvaluationResult(isSuppressed: false, enhancedTx: enhanced, matchedRule: rule)
    }

    public static func buildLlmPromptHints(
        rules: [LearnedTransactionRule],
        recentTransactions: [BankTransactionRecord] = [],
        maxEntries: Int = 12
    ) -> String {
        let topRules = purgePoisonedRules(rules)
            .sorted { ruleScore($0) > ruleScore($1) }
            .prefix(max(1, min(20, maxEntries)))

        var ownedByTail: [String: String] = [:]
        var orderedTails: [String] = []
        for tx in recentTransactions.prefix(60) {
            let digits = tx.accountNumberLast4.filter(\.isNumber)
            guard digits.count >= 3 else { continue }
            let tail = String(digits.suffix(4))
            let clsLower = tx.classification.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            let inst: String
            if clsLower.contains("credit") {
                inst = "CREDIT_CARD"
            } else if clsLower.contains("debit") && clsLower.contains("card") {
                inst = "DEBIT_CARD"
            } else {
                inst = "BANK_ACCOUNT"
            }
            let bankClean = String(tx.bankName.trimmingCharacters(in: .whitespacesAndNewlines).prefix(20))
            let isGeneric = FinMoneyOnDeviceSlm.isGenericBankLabel(bankClean)
            let entry = isGeneric ? "XX\(tail)(\(inst))" : "\(bankClean) XX\(tail)(\(inst))"
            if let existing = ownedByTail[tail] {
                if existing.hasPrefix("XX") && !isGeneric {
                    ownedByTail[tail] = entry
                }
            } else {
                ownedByTail[tail] = entry
                orderedTails.append(tail)
            }
            if orderedTails.count >= 6 { break }
        }
        let ownedLast4 = orderedTails.compactMap { ownedByTail[$0] }

        var parts: [String] = []
        if !ownedLast4.isEmpty {
            parts.append("own_accts:\(ownedLast4.joined(separator: ","))")
        }
        for rule in topRules {
            let key = String(rule.patternKey.prefix(28))
            if rule.isAutoIgnored {
                parts.append("skip:\(key)")
            } else {
                let cat = rule.learnedCategory.nonEmptyOrNil ?? "GENERAL"
                if !rule.learnedTitle.isEmpty && rule.learnedTitle.caseInsensitiveCompare(key) != .orderedSame {
                    parts.append("\(key)=>\(cat)(\"\(String(rule.learnedTitle.prefix(24)))\")")
                } else {
                    parts.append("\(key)=>\(cat)")
                }
            }
        }
        let extra = FinMoneyOnDeviceSlm.AdaptationStore.shared.topHints()
        let combined = parts.joined(separator: "; ")
        let merged: String
        if combined.isEmpty {
            merged = extra
        } else if extra.isEmpty {
            merged = combined
        } else {
            merged = "\(combined); \(extra)"
        }
        return String(merged.prefix(450))
    }

    private static func isUsableExpenseCategory(_ categoryKey: String, customName: String = "") -> Bool {
        let upper = categoryKey.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if upper.isEmpty || upper == DebitCategory.general.rawValue { return false }
        if upper == DebitCategory.custom.rawValue { return !customName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
        if pureIncomeOnlyCategories.contains(upper) { return false }
        return validDebitCategoryKeys.contains(upper)
    }

    public static func displayNameForExpenseCategory(_ categoryKey: String) -> String {
        let upper = categoryKey.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        switch upper {
        case "OUTSIDE_FOOD": return "Outside Food"
        case "SCHOOL_FEES": return "School Fees"
        case "HOSTEL_FEES": return "Hostel Fees"
        case "DEBT_REPAY": return "Debt Repay"
        case "SELF_TRANSFER": return "Self Transfer"
        case "PEER_TRANSFER": return "Peer Transfer"
        case "OTT": return "OTT"
        case "EMI": return "EMI"
        default:
            return upper
                .replacingOccurrences(of: "_", with: " ")
                .lowercased()
                .split(separator: " ")
                .map { $0.prefix(1).uppercased() + $0.dropFirst() }
                .joined(separator: " ")
        }
    }

    public static func canonicalExpenseCategoryKey(_ labelOrKey: String) -> String {
        labelOrKey.trimmingCharacters(in: .whitespacesAndNewlines)
            .uppercased()
            .replacingOccurrences(of: " ", with: "_")
    }

    /// Synchronously suggests an expense category (plus learned custom name & tags) for a newly typed or created transaction.
    public static func suggestCategoryForTitleInput(
        title: String,
        notes: String = "",
        learnedRules: [LearnedTransactionRule] = [],
        historicalDebits: [DebitItem] = []
    ) -> LearnedCategorySuggestion? {
        let cleanTitle = title.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanNotes = notes.trimmingCharacters(in: .whitespacesAndNewlines)
        let combined = [cleanTitle, cleanNotes].filter { !$0.isEmpty }.joined(separator: " ")
        guard combined.count >= 2 else { return nil }

        var candidateKeys = extractCandidatePatternKeys(merchant: cleanTitle, rawText: cleanNotes, sender: "")
            .filter { isValidPatternKey($0) }
        let normalizedTitle = normalizeCounterpartyKey(cleanTitle)
        if isValidPatternKey(normalizedTitle) && !candidateKeys.contains(normalizedTitle) {
            candidateKeys.append(normalizedTitle)
        }
        let candidateSet = Set(candidateKeys)

        // 1. Learned rules from earlier edits / approvals
        if !learnedRules.isEmpty && !candidateSet.isEmpty {
            let match = learnedRules
                .filter { !isPoisonedOrInvalidRule($0) && isUsableExpenseCategory($0.learnedCategory, customName: $0.learnedCustomCategoryName) }
                .filter { rule in
                    let rk = rule.patternKey.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                    let tk = normalizeCounterpartyKey(rule.learnedTitle)
                    let dk = normalizeCounterpartyKey(rule.merchantDisplayName)
                    return candidateSet.contains(rk) ||
                        (!tk.isEmpty && candidateSet.contains(tk)) ||
                        (!dk.isEmpty && candidateSet.contains(dk))
                }
                .max { ruleScore($0) < ruleScore($1) }

            if let match {
                let ruleTags = match.learnedTags
                    .split(separator: ",")
                    .map { $0.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: "#", with: "") }
                    .filter { !$0.isEmpty }
                return LearnedCategorySuggestion(
                    categoryKey: match.learnedCategory.trimmingCharacters(in: .whitespacesAndNewlines).uppercased(),
                    customCategoryName: match.learnedCustomCategoryName.trimmingCharacters(in: .whitespacesAndNewlines),
                    tags: Array(NSOrderedSet(array: ruleTags)) as? [String] ?? ruleTags,
                    sourceLabel: "Learned rule"
                )
            }
        }

        // 2. Historical Debits with matching counterparty / title
        if !historicalDebits.isEmpty && !candidateSet.isEmpty {
            let match = historicalDebits
                .filter { isUsableExpenseCategory($0.category, customName: $0.customCategoryName) }
                .filter { debit in
                    let debitKeys = extractCandidatePatternKeys(
                        merchant: debit.displayTitle.nonEmptyOrNil ?? debit.title,
                        rawText: debit.notes,
                        sender: ""
                    )
                    let nd = normalizeCounterpartyKey(debit.displayTitle)
                    let nr = normalizeCounterpartyKey(debit.title)
                    return hasMatchingPatternKey(candidateKeys, debitKeys) ||
                        (!nd.isEmpty && candidateSet.contains(nd)) ||
                        (!nr.isEmpty && candidateSet.contains(nr))
                }
                .max { max($0.createdAt, $0.paidDateTimestamp ?? 0) < max($1.createdAt, $1.paidDateTimestamp ?? 0) }

            if let match {
                return LearnedCategorySuggestion(
                    categoryKey: match.category.trimmingCharacters(in: .whitespacesAndNewlines).uppercased(),
                    customCategoryName: match.customCategoryName.trimmingCharacters(in: .whitespacesAndNewlines),
                    tags: match.tagList,
                    sourceLabel: "Past entry"
                )
            }
        }

        // 3. On-Device SLM persistent adaptation bias (instant synchronous lookup)
        let adapted = FinMoneyOnDeviceSlm.AdaptationStore.shared.find(
            rawText: combined,
            merchant: cleanTitle,
            senderOrTitle: ""
        )
        if let cat = adapted.category, isUsableExpenseCategory(cat) {
            return LearnedCategorySuggestion(
                categoryKey: cat.uppercased(),
                sourceLabel: "AI memory"
            )
        }

        // 4. Deterministic merchant & keyword fallback
        let lower = combined.lowercased()
        for (catKey, keywords) in deterministicCategoryKeywords {
            if keywords.contains(where: { lower.contains($0) }) && isUsableExpenseCategory(catKey) {
                return LearnedCategorySuggestion(
                    categoryKey: catKey,
                    sourceLabel: "Smart match"
                )
            }
        }

        return nil
    }

    /// Automatically applies learned category, custom category name, and tags to a new DebitItem when category is blank or GENERAL.
    public static func applyLearnedCategoryToNewDebit(
        _ item: DebitItem,
        learnedRules: [LearnedTransactionRule],
        historicalDebits: [DebitItem]
    ) -> DebitItem {
        let canonical = canonicalExpenseCategoryKey(item.category)
        let needsCategory = canonical.isEmpty || canonical == DebitCategory.general.rawValue
        let needsTags = item.tags.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        guard needsCategory || needsTags else { return item }

        guard let suggestion = suggestCategoryForTitleInput(
            title: item.title,
            notes: item.notes,
            learnedRules: learnedRules,
            historicalDebits: historicalDebits
        ) else {
            return item
        }

        var updated = item
        if needsCategory && isUsableExpenseCategory(suggestion.categoryKey, customName: suggestion.customCategoryName) {
            updated.category = suggestion.categoryKey
            if !suggestion.customCategoryName.isEmpty && updated.customCategoryName.isEmpty {
                updated.customCategoryName = suggestion.customCategoryName
            }
        }
        if needsTags && !suggestion.tags.isEmpty {
            updated.tags = suggestion.tags.joined(separator: ",")
        }
        return updated
    }

    /// Records income source modification feedback so future income credits inherit the learned income category.
    public static func learnFromIncomeModification(title: String, oldTitle: String = "", category: String) {
        let cleanCategory = category.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        guard !cleanCategory.isEmpty, cleanCategory != IncomeCategory.other.rawValue, validIncomeCategoryKeys.contains(cleanCategory) else {
            return
        }
        var seen = Set<String>()
        for candidate in [oldTitle, title] {
            let key = normalizeCounterpartyKey(candidate)
            if isValidPatternKey(key) && seen.insert(key).inserted {
                FinMoneyOnDeviceSlm.AdaptationStore.shared.record(
                    merchantOrKey: key,
                    correctedCategory: cleanCategory,
                    rejected: false,
                    preferredTitle: title.trimmingCharacters(in: .whitespacesAndNewlines)
                )
            }
        }
    }

    /// Infers a learned IncomeCategory for a newly added income credit when its category is blank or OTHER.
    public static func inferLearnedIncomeCategory(title: String, currentCategory: String) -> String {
        let cleanCurrent = currentCategory.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if !cleanCurrent.isEmpty && cleanCurrent != IncomeCategory.other.rawValue && cleanCurrent != "GENERAL" {
            return cleanCurrent
        }
        let adapted = FinMoneyOnDeviceSlm.AdaptationStore.shared.find(
            rawText: title.trimmingCharacters(in: .whitespacesAndNewlines),
            merchant: title.trimmingCharacters(in: .whitespacesAndNewlines),
            senderOrTitle: ""
        )
        let candidate = (adapted.category ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if !candidate.isEmpty && candidate != IncomeCategory.other.rawValue && validIncomeCategoryKeys.contains(candidate) {
            return candidate
        }
        return cleanCurrent.isEmpty ? IncomeCategory.other.rawValue : cleanCurrent
    }
}

private extension String {
    var nonEmptyOrNil: String? {
        let trimmed = trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }
}
