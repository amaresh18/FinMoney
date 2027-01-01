import Foundation
#if canImport(UIKit)
import UIKit
#endif
#if canImport(NaturalLanguage)
import NaturalLanguage
#endif
#if canImport(FoundationModels)
import FoundationModels
#endif

public enum SlmIntent: String, Codable, Sendable {
    case debit = "DEBIT"
    case credit = "CREDIT"
    case balanceOnly = "BALANCE_ONLY"
    case invalidOrPromo = "INVALID_OR_PROMO"
}

public struct SlmPrediction: Sendable, Equatable {
    public let intent: SlmIntent
    public let intentConfidence: Float
    public let intentMargin: Float
    public let probabilities: [Float]
    public let category: String
    public let categoryConfidence: Float
    public let isFinancial: Bool
    public let isInvalidEntry: Bool
    public let rejectReason: String?
    public let inferenceTimeMicros: UInt64
    public let needsLlmReview: Bool
    public let isSecondaryConfirmation: Bool

    public init(
        intent: SlmIntent,
        intentConfidence: Float,
        intentMargin: Float,
        probabilities: [Float],
        category: String,
        categoryConfidence: Float,
        isFinancial: Bool,
        isInvalidEntry: Bool,
        rejectReason: String?,
        inferenceTimeMicros: UInt64,
        needsLlmReview: Bool = false,
        isSecondaryConfirmation: Bool = false
    ) {
        self.intent = intent
        self.intentConfidence = intentConfidence
        self.intentMargin = intentMargin
        self.probabilities = probabilities
        self.category = category
        self.categoryConfidence = categoryConfidence
        self.isFinancial = isFinancial
        self.isInvalidEntry = isInvalidEntry
        self.rejectReason = rejectReason
        self.inferenceTimeMicros = inferenceTimeMicros
        self.needsLlmReview = needsLlmReview
        self.isSecondaryConfirmation = isSecondaryConfirmation
    }
}

public struct SemanticDuplicateVerdict: Sendable, Equatable {
    public let isDuplicate: Bool
    public let confidence: Float
    public let reason: String
    public let source: String
}

public struct SlmParsedMessage: Sendable, Equatable {
    public let prediction: SlmPrediction
    public let amount: Double?
    public let availableBalance: Double?
    public let bankName: String
    public let accountEnding: String
    public let merchantName: String
    public let referenceNumber: String
    public let transactionRecord: BankTransactionRecord?
}

/// Custom ultra-lightweight shared on-device Small Language Understanding model (`finmoney_sms_slm_v1.json`).
///
/// Guarantees:
/// - Shares the exact ~17 KB quantized JSON model with Android (`OnDeviceMessageSlmEngine.kt`).
/// - Runs inside a Swift `actor` off `@MainActor` (zero UI blocking).
/// - Lazy loads weights on first inference; releases memory on `UIApplication.didReceiveMemoryWarningNotification`.
/// - Zero network calls -> zero cellular battery drain.
public actor FinMoneyOnDeviceSlm {

    public static let shared = FinMoneyOnDeviceSlm()

    private struct RawModelFile: Decodable {
        struct Config: Decodable {
            let maxInputChars: Int
            let maxCacheEntries: Int
            let maxUserAdaptations: Int
            let minIntentConfidence: Float
            let minIntentMargin: Float
            let invalidVetoThreshold: Float
            let balanceOnlyThreshold: Float
            let minCategoryConfidence: Float
            let intentLabels: [String]
            let categoryLabels: [String]
        }

        struct IntentModel: Decodable {
            let biases: [Float]
            let tokenWeights: [String: [Float]]
            let structuralWeights: [String: [Float]]
        }

        struct CategoryModel: Decodable {
            let biases: [Float]
            let keywordCategoryBoosts: [String: [String: Float]]
        }

        struct Guards: Decodable {
            let otpTerms: [String]
            let deliveryTerms: [String]
            let billDueTerms: [String]
            let promoTerms: [String]
            let rechargePromptTerms: [String]
            let requestTerms: [String]
            let failureTerms: [String]
            let chatTerms: [String]
            let settledCreditSignals: [String]
            let settledDebitSignals: [String]
            let balanceMarkers: [String]
            let secondaryConfirmationSignals: [String]?
        }

        let schemaVersion: String
        let modelId: String
        let config: Config
        let intentModel: IntentModel
        let categoryModel: CategoryModel
        let guards: Guards
    }

    private struct CompiledWeights {
        let model: RawModelFile
        let categoryIndexMap: [String: Int]
        let categoryKeywordScores: [String: [(Int, Float)]]
        let compoundCategoryPhrases: [(String, [(Int, Float)])]
    }

    public struct AdaptationBias: Codable, Sendable, Equatable {
        public var category: String?
        public var rejectWeight: Float
        public var preferredTitle: String?

        public init(category: String? = nil, rejectWeight: Float = 0, preferredTitle: String? = nil) {
            self.category = category
            self.rejectWeight = rejectWeight
            self.preferredTitle = preferredTitle
        }
    }

    /// Thread-safe persistent store for user-adapted biases so synchronous UI auto-categorization
    /// and the async `FinMoneyOnDeviceSlm` actor always share identical learned memory.
    public final class AdaptationStore: @unchecked Sendable {
        public static let shared = AdaptationStore()
        private let lock = NSLock()
        private let storageKey = "finmoney_slm_adaptations_v1"
        private var loaded = false
        private var entries: [String: AdaptationBias] = [:]
        private var order: [String] = []

        private struct PersistedPayload: Codable {
            var entries: [String: AdaptationBias]
            var order: [String]
        }

        private init() {}

        private func ensureLoadedLocked() {
            guard !loaded else { return }
            loaded = true
            guard let data = UserDefaults.standard.data(forKey: storageKey),
                  let payload = try? JSONDecoder().decode(PersistedPayload.self, from: data) else {
                return
            }
            entries = payload.entries
            order = payload.order
        }

        private func persistLocked() {
            let payload = PersistedPayload(entries: entries, order: order)
            if let data = try? JSONEncoder().encode(payload) {
                UserDefaults.standard.set(data, forKey: storageKey)
            }
        }

        public func record(
            merchantOrKey: String,
            correctedCategory: String? = nil,
            rejected: Bool = false,
            preferredTitle: String? = nil,
            cap: Int = 128
        ) {
            let key = merchantOrKey.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            guard key.count >= 3 else { return }
            lock.lock()
            defer { lock.unlock() }
            ensureLoadedLocked()

            var existing = entries[key] ?? AdaptationBias()
            if rejected {
                existing.rejectWeight = min(4.5, existing.rejectWeight + 1.4)
            } else {
                existing.rejectWeight = 0
            }
            if let cat = correctedCategory?.trimmingCharacters(in: .whitespacesAndNewlines), !cat.isEmpty {
                existing.category = cat.uppercased()
            }
            if let title = preferredTitle?.trimmingCharacters(in: .whitespacesAndNewlines), !title.isEmpty {
                existing.preferredTitle = title
            }
            if entries[key] == nil {
                order.append(key)
            }
            entries[key] = existing
            while order.count > cap {
                let evicted = order.removeFirst()
                entries.removeValue(forKey: evicted)
            }
            persistLocked()
        }

        public func find(rawText: String, merchant: String, senderOrTitle: String) -> (category: String?, preferredTitle: String?) {
            lock.lock()
            defer { lock.unlock() }
            ensureLoadedLocked()
            guard !entries.isEmpty else { return (nil, nil) }

            let mLower = merchant.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            if !mLower.isEmpty, let direct = entries[mLower], direct.rejectWeight < 1.0 {
                return (direct.category, direct.preferredTitle)
            }

            let combined = "\(merchant) \(rawText) \(senderOrTitle)".lowercased()
            var bestKey: String?
            var bestBias: AdaptationBias?
            for (k, bias) in entries where bias.rejectWeight < 1.0 && k.count >= 3 {
                if combined.contains(k) {
                    if let currentBest = bestKey {
                        if k.count > currentBest.count {
                            bestKey = k
                            bestBias = bias
                        }
                    } else {
                        bestKey = k
                        bestBias = bias
                    }
                }
            }
            return (bestBias?.category, bestBias?.preferredTitle)
        }

        public func topHints(maxItems: Int = 10) -> String {
            lock.lock()
            defer { lock.unlock() }
            ensureLoadedLocked()
            guard !order.isEmpty else { return "" }
            var parts: [String] = []
            for key in order.reversed() {
                guard let bias = entries[key] else { continue }
                if bias.rejectWeight >= 2.0 {
                    parts.append("skip:\(key.prefix(24))")
                } else if let cat = bias.category, !cat.isEmpty {
                    if let title = bias.preferredTitle, !title.isEmpty, title.caseInsensitiveCompare(key) != .orderedSame {
                        parts.append("\(key.prefix(24))=>\(cat)(\"\(title.prefix(20))\")")
                    } else {
                        parts.append("\(key.prefix(24))=>\(cat)")
                    }
                }
                if parts.count >= max(1, min(20, maxItems)) { break }
            }
            return parts.joined(separator: "; ")
        }

        public func resetForTests() {
            lock.lock()
            defer { lock.unlock() }
            loaded = true
            entries.removeAll(keepingCapacity: false)
            order.removeAll(keepingCapacity: false)
            UserDefaults.standard.removeObject(forKey: storageKey)
        }
    }

    private var compiledWeights: CompiledWeights?
    private var jsonOverride: Data?
    private var inferenceCache: [String: SlmPrediction] = [:]
    private var cacheOrder: [String] = []
    private var userAdaptations: [String: AdaptationBias] = [:]
    private var adaptationOrder: [String] = []
    private var memoryObserverInstalled = false

    public init() {}

    public func installMemoryWarningObserver() {
        guard !memoryObserverInstalled else { return }
        memoryObserverInstalled = true
        #if canImport(UIKit)
        NotificationCenter.default.addObserver(
            forName: UIApplication.didReceiveMemoryWarningNotification,
            object: nil,
            queue: nil
        ) { [weak self] _ in
            guard let self else { return }
            Task { await self.releaseMemory(dropWeights: true) }
        }
        NotificationCenter.default.addObserver(
            forName: UIApplication.didEnterBackgroundNotification,
            object: nil,
            queue: nil
        ) { [weak self] _ in
            guard let self else { return }
            Task { await self.releaseMemory(dropWeights: false) }
        }
        #endif
    }

    public func loadFromJSONData(_ data: Data) throws {
        jsonOverride = data
        compiledWeights = try compile(data: data)
        inferenceCache.removeAll(keepingCapacity: false)
        cacheOrder.removeAll(keepingCapacity: false)
    }

    public func isWeightsLoadedInMemory() -> Bool {
        compiledWeights != nil
    }

    public func cacheCount() -> Int {
        inferenceCache.count
    }

    public func releaseMemory(dropWeights: Bool = true) {
        inferenceCache.removeAll(keepingCapacity: false)
        cacheOrder.removeAll(keepingCapacity: false)
        if dropWeights {
            compiledWeights = nil
        }
    }

    public func resetForTests() {
        releaseMemory(dropWeights: true)
        jsonOverride = nil
        userAdaptations.removeAll(keepingCapacity: false)
        adaptationOrder.removeAll(keepingCapacity: false)
        AdaptationStore.shared.resetForTests()
    }

    public func recordUserFeedback(
        merchantOrKey: String,
        correctedCategory: String? = nil,
        rejected: Bool = false,
        preferredTitle: String? = nil
    ) {
        let key = merchantOrKey.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard key.count >= 3 else { return }

        var existing = userAdaptations[key] ?? AdaptationBias(category: nil, rejectWeight: 0, preferredTitle: nil)
        if rejected {
            existing.rejectWeight = min(4.5, existing.rejectWeight + 1.4)
        } else {
            existing.rejectWeight = 0
        }
        if let cat = correctedCategory?.trimmingCharacters(in: .whitespacesAndNewlines), !cat.isEmpty {
            existing.category = cat.uppercased()
        }
        if let title = preferredTitle?.trimmingCharacters(in: .whitespacesAndNewlines), !title.isEmpty {
            existing.preferredTitle = title
        }

        if userAdaptations[key] == nil {
            adaptationOrder.append(key)
        }
        userAdaptations[key] = existing

        let cap = compiledWeights?.model.config.maxUserAdaptations ?? 128
        while adaptationOrder.count > cap {
            let evicted = adaptationOrder.removeFirst()
            userAdaptations.removeValue(forKey: evicted)
        }
        AdaptationStore.shared.record(
            merchantOrKey: key,
            correctedCategory: correctedCategory,
            rejected: rejected,
            preferredTitle: preferredTitle,
            cap: cap
        )
        inferenceCache.removeAll(keepingCapacity: true)
        cacheOrder.removeAll(keepingCapacity: true)
    }

    public func findAdaptedPreference(
        rawText: String,
        merchant: String = "",
        senderOrTitle: String = ""
    ) -> (category: String?, preferredTitle: String?) {
        let mLower = merchant.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if !mLower.isEmpty, let direct = userAdaptations[mLower], direct.rejectWeight < 1.0 {
            return (direct.category, direct.preferredTitle)
        }
        return AdaptationStore.shared.find(rawText: rawText, merchant: merchant, senderOrTitle: senderOrTitle)
    }

    public func getTopLearnedHintsForPrompt(maxItems: Int = 10) -> String {
        AdaptationStore.shared.topHints(maxItems: maxItems)
    }

    public func classifyManualTitleCategory(titleOrNotes: String) -> (category: String, confidence: Float) {
        let trimmed = titleOrNotes.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.count >= 2 else { return ("GENERAL", 0) }
        guard let compiled = try? ensureWeightsLoaded() else {
            return ("GENERAL", 0)
        }
        let lower = trimmed.lowercased()
        let tokens = Set(extractTokens(from: lower))
        return predictCategory(compiled: compiled, tokens: tokens, combinedLower: lower, intent: .debit)
    }

    public func invalidateCache() {
        inferenceCache.removeAll(keepingCapacity: true)
        cacheOrder.removeAll(keepingCapacity: true)
    }

    public func predict(
        rawText: String,
        senderOrTitle: String = "",
        sourcePackage: String = ""
    ) throws -> SlmPrediction {
        installMemoryWarningObserver()
        let startNs = DispatchTime.now().uptimeNanoseconds
        let compiled = try ensureWeightsLoaded()
        let cfg = compiled.model.config

        let cleanedBody = rawText
            .replacingOccurrences(of: "&nbsp;", with: " ")
            .replacingOccurrences(of: "\u{00A0}", with: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let clippedBody = String(cleanedBody.prefix(cfg.maxInputChars))
        let clippedSender = String(senderOrTitle.trimmingCharacters(in: .whitespacesAndNewlines).prefix(80))
        let pkgLower = sourcePackage.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()

        let cacheKey = "\(clippedSender)|\(pkgLower)|\(clippedBody)"
        if let cached = inferenceCache[cacheKey] {
            return cached
        }

        let combinedLower = clippedSender.isEmpty
            ? clippedBody.lowercased()
            : "\(clippedSender) \(clippedBody)".lowercased()

        let prediction = runInference(
            compiled: compiled,
            clippedBody: clippedBody,
            combinedLower: combinedLower,
            pkgLower: pkgLower,
            startNs: startNs
        )

        inferenceCache[cacheKey] = prediction
        cacheOrder.append(cacheKey)
        while cacheOrder.count > cfg.maxCacheEntries {
            let evicted = cacheOrder.removeFirst()
            inferenceCache.removeValue(forKey: evicted)
        }
        return prediction
    }

    public func parseBankMessage(
        rawText: String,
        senderOrTitle: String = "",
        sourcePackage: String = "ios.sms.paste",
        timestampMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        learnedHints: String = ""
    ) async throws -> SlmParsedMessage {
        var prediction = try predict(
            rawText: rawText,
            senderOrTitle: senderOrTitle,
            sourcePackage: sourcePackage
        )
        var bank = identifyBank(senderOrTitle: senderOrTitle, text: rawText)
        var accountEnding = extractAccountEnding(rawText)
        let avlBalance = extractAvailableBalance(rawText)
        let refNo = extractReferenceNumber(rawText)
        var amount = prediction.isInvalidEntry ? nil : extractTransactionAmount(rawText)
        var merchant = extractMerchantName(rawText, senderOrTitle: senderOrTitle, bankName: bank)
        var resolvedInstrumentType = ""
        let lowerRaw = rawText.lowercased()
        let baseClassification = lowerRaw.contains("credit card")
            ? "Credit Card"
            : (lowerRaw.contains("upi") ? "UPI" : "Bank")

        #if canImport(FoundationModels)
        if #available(iOS 26.0, macOS 26.0, *),
           prediction.needsLlmReview ||
               merchant.isEmpty ||
               merchant == bank ||
               prediction.category == "GENERAL" ||
               accountEnding.isEmpty ||
               Self.isGenericBankLabel(bank) ||
               Self.hasAmbiguousCardCue(rawText: rawText, classification: baseClassification) {
            let effectiveHints = learnedHints.isEmpty ? AdaptationStore.shared.topHints() : learnedHints
            if let fm = await refineWithAppleFoundationModel(
                rawText: rawText,
                senderOrTitle: senderOrTitle,
                learnedHints: effectiveHints
            ) {
                if fm.isHardNonFinancial {
                    prediction = SlmPrediction(
                        intent: .invalidOrPromo,
                        intentConfidence: fm.confidence,
                        intentMargin: 0.8,
                        probabilities: [0, 0, 0, 1],
                        category: "GENERAL",
                        categoryConfidence: 0,
                        isFinancial: false,
                        isInvalidEntry: true,
                        rejectReason: fm.reason ?? "Filtered by on-device Apple FoundationModels",
                        inferenceTimeMicros: prediction.inferenceTimeMicros,
                        needsLlmReview: false
                    )
                    amount = nil
                } else if !fm.isHardNonFinancial {
                    let resolvedCat = fm.category.isEmpty || fm.category == "GENERAL" ? prediction.category : fm.category
                    prediction = SlmPrediction(
                        intent: fm.intent,
                        intentConfidence: max(prediction.intentConfidence, fm.confidence),
                        intentMargin: prediction.intentMargin,
                        probabilities: prediction.probabilities,
                        category: resolvedCat,
                        categoryConfidence: max(prediction.categoryConfidence, 0.82),
                        isFinancial: fm.intent != .invalidOrPromo,
                        isInvalidEntry: fm.intent == .invalidOrPromo,
                        rejectReason: nil,
                        inferenceTimeMicros: prediction.inferenceTimeMicros,
                        needsLlmReview: false
                    )
                    if let fmAmount = fm.amount, fmAmount > 0 { amount = fmAmount }
                    if !fm.merchant.isEmpty { merchant = fm.merchant }
                    if !fm.accountEnding.isEmpty { accountEnding = fm.accountEnding }
                    if !fm.bankName.isEmpty && !Self.isGenericBankLabel(fm.bankName) &&
                        (Self.isGenericBankLabel(bank) || bank.isEmpty || fm.confidence >= 0.78) {
                        bank = fm.bankName
                    }
                    if !fm.instrumentType.isEmpty {
                        resolvedInstrumentType = fm.instrumentType
                    }
                }
            }
        }
        #endif

        let finalClassification = Self.resolveClassificationFromInstrument(
            instrumentType: resolvedInstrumentType,
            currentClassification: baseClassification,
            rawText: rawText
        )

        let record: BankTransactionRecord?
        if !prediction.isInvalidEntry,
           (prediction.intent == .debit || prediction.intent == .credit),
           let txAmount = amount, txAmount > 0.0 {
            record = BankTransactionRecord(
                cloudId: UUID().uuidString,
                bankName: bank,
                accountNumberLast4: accountEnding,
                amount: txAmount,
                availableBalance: avlBalance ?? 0.0,
                merchant: merchant.isEmpty ? bank : merchant,
                type: prediction.intent.rawValue,
                classification: finalClassification,
                category: prediction.category,
                referenceNumber: refNo,
                timestamp: timestampMs,
                originalText: rawText,
                status: "PENDING",
                isConfirmed: false,
                isIncorrect: false
            )
        } else {
            record = nil
        }

        return SlmParsedMessage(
            prediction: prediction,
            amount: amount,
            availableBalance: avlBalance,
            bankName: bank,
            accountEnding: accountEnding,
            merchantName: merchant,
            referenceNumber: refNo,
            transactionRecord: record
        )
    }

    public static func isGenericBankLabel(_ bank: String) -> Bool {
        let lower = bank.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if lower.isEmpty { return true }
        let generic: Set<String> = [
            "bank", "bank account", "account", "phonepe", "gpay", "google pay",
            "paytm", "upi", "cred", "bhim", "alert", "sms", "unknown",
            "peer", "peer transfer", "p2p", "p2p transfer"
        ]
        return generic.contains(lower) || AnalyticsAccountIntelligenceEngine.isRepeatedPersonSenderTitle(bank)
    }

    public static func hasAmbiguousCardCue(rawText: String, classification: String) -> Bool {
        if classification.caseInsensitiveCompare("Debit Card") == .orderedSame { return true }
        let lower = rawText.lowercased()
        return lower.contains("debit card") ||
            lower.contains("credit card") ||
            lower.contains("card ending") ||
            lower.contains("card xx") ||
            lower.contains("atm") ||
            lower.contains("pos ") ||
            lower.contains("block card") ||
            lower.contains("block dc") ||
            lower.contains("you paid") ||
            lower.hasPrefix("you ")
    }

    public static func resolveClassificationFromInstrument(
        instrumentType: String,
        currentClassification: String,
        rawText: String
    ) -> String {
        switch instrumentType.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() {
        case "PEER_TRANSFER":
            return "Peer Transfer"
        case "CREDIT_CARD":
            return "Credit Card"
        case "DEBIT_CARD":
            return "Debit Card"
        case "BANK_ACCOUNT":
            let lower = rawText.lowercased()
            if currentClassification.caseInsensitiveCompare("UPI") == .orderedSame ||
                lower.range(of: #"\b(upi|vpa|phonepe|gpay|google pay|paytm|bhim)\b"#, options: .regularExpression) != nil {
                return "UPI"
            }
            return "Bank"
        default:
            return currentClassification
        }
    }

    #if canImport(FoundationModels)
    @available(iOS 26.0, macOS 26.0, *)
    private struct FoundationModelOutcome {
        let isHardNonFinancial: Bool
        let intent: SlmIntent
        let amount: Double?
        let merchant: String
        let category: String
        let confidence: Float
        let reason: String?
        let bankName: String
        let accountEnding: String
        let instrumentType: String
    }

    @available(iOS 26.0, macOS 26.0, *)
    private func refineWithAppleFoundationModel(
        rawText: String,
        senderOrTitle: String,
        learnedHints: String = ""
    ) async -> FoundationModelOutcome? {
        guard SystemLanguageModel.default.isAvailable else { return nil }
        let hintsLine = learnedHints.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? ""
            : "\nUser learned rules & own_accts (prioritize matching payees/banks/instruments): \(String(learnedHints.prefix(450)))"
        let instructions = """
        Parse bank, card, or UPI SMS/notification for FinMoney.
        STRICT ANTI-PROMO RULE: Return is_financial: false and type: "INVALID" for ANY promotional, marketing, offer, discount, cashback teaser, reward points, scratch card, voucher, gift card, pre-approved/instant loan, credit card upgrade/limit offer, EMI conversion ad, spend-X-get-Y offer, referral invite, sale, bill-due reminder, OTP, delivery update, failed txn, or collect request — EVEN if sent by a bank/UPI app and containing rupee amounts or words like "spend", "pay", "cashback", "credited in 5 mins", or "EMI".
        Only set is_financial: true for factual completed debits, credits, refunds, salaries, settled cashback credited to an account, or balance updates.
        ACCOUNT/CARD/PEER RULE: bank_name must be the issuer bank (e.g. "HDFC Bank", "ICICI Bank", "SBI", "Axis Bank", "Kotak Bank"), NEVER a person's name like "Pradheep Adars: Pradheep Adars" or payment apps like PhonePe/GPay/Paytm (use "" if no bank is named).
        instrument_type must be PEER_TRANSFER for direct person-to-person transfers (e.g. "you paid <person>", repeated person title "Name: Name", friend/family UPI transfer), BANK_ACCOUNT for account/UPI/IMPS/NEFT/RTGS/salary/refund/CC bill payments (ignore fraud disclaimers like "SMS BLOCK DC" or "block debit card"), CREDIT_CARD for credit card charges/refunds, or DEBIT_CARD only for direct card swipe/POS/ATM cash withdrawals.
        Return ONLY minified JSON with keys:
        is_financial (bool), type (DEBIT|CREDIT|BALANCE_ONLY|INVALID), amount (number),
        merchant (string), category (OUTSIDE_FOOD|DINING|GROCERIES|SHOPPING|RECHARGE|ELECTRICITY|INTERNET|FUEL|TRANSPORT|TRAVEL|OTT|PHARMACY|INVESTMENT|EMI|INSURANCE|RENT|MAINTENANCE|SUBSCRIPTION|SELF_TRANSFER|PEER_TRANSFER|SALARY|REFUND|CASHBACK|GENERAL),
        bank_name (string), instrument_type (PEER_TRANSFER|BANK_ACCOUNT|CREDIT_CARD|DEBIT_CARD), account_last4 (4 digits or ""), reason (string).\(hintsLine)
        """
        let prompt = "<sms>\nsender: \(String(senderOrTitle.prefix(64)))\ntext: \(String(rawText.prefix(700)))\n</sms>"
        do {
            let session = LanguageModelSession(instructions: instructions)
            let response = try await session.respond(to: prompt)
            let cleaned = response.content
                .replacingOccurrences(of: "```json", with: "")
                .replacingOccurrences(of: "```", with: "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            guard let start = cleaned.firstIndex(of: "{"),
                  let end = cleaned.lastIndex(of: "}"),
                  start <= end,
                  let data = String(cleaned[start...end]).data(using: .utf8),
                  let json = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
                return nil
            }
            let isFin = (json["is_financial"] as? Bool) ?? true
            let typeStr = ((json["type"] as? String) ?? "DEBIT").uppercased()
            let intent: SlmIntent
            switch typeStr {
            case "CREDIT": intent = .credit
            case "BALANCE_ONLY", "BALANCE_CHECK": intent = .balanceOnly
            case "INVALID", "NON_FINANCIAL": intent = .invalidOrPromo
            default: intent = .debit
            }
            let amt = json["amount"] as? Double
            let merchant = ((json["merchant"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let cat = ((json["category"] as? String) ?? "GENERAL").uppercased()
            let bankName = ((json["bank_name"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let acc4 = String(((json["account_last4"] as? String) ?? "").filter(\.isNumber).suffix(4))
            let rawInstrument = ((json["instrument_type"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
            let instrumentType: String
            switch rawInstrument {
            case "PEER_TRANSFER", "PEER", "P2P", "PERSON": instrumentType = "PEER_TRANSFER"
            case "BANK_ACCOUNT", "ACCOUNT", "BANK", "UPI": instrumentType = "BANK_ACCOUNT"
            case "CREDIT_CARD", "CC": instrumentType = "CREDIT_CARD"
            case "DEBIT_CARD", "DC": instrumentType = "DEBIT_CARD"
            default: instrumentType = ""
            }
            let reason = json["reason"] as? String
            return FoundationModelOutcome(
                isHardNonFinancial: !isFin || intent == .invalidOrPromo,
                intent: intent,
                amount: (amt ?? 0) > 0 ? amt : nil,
                merchant: String(merchant.prefix(64)),
                category: cat,
                confidence: 0.86,
                reason: reason,
                bankName: String(bankName.prefix(48)),
                accountEnding: acc4,
                instrumentType: instrumentType
            )
        } catch {
            return nil
        }
    }

    @available(iOS 26.0, macOS 26.0, *)
    private func judgeDuplicateWithFoundationModel(
        firstText: String,
        secondText: String,
        amount: Double,
        type: String
    ) async -> SemanticDuplicateVerdict? {
        guard SystemLanguageModel.default.isAvailable else { return nil }
        let instructions = """
        Decide whether two financial notifications describe the SAME single real-world \(type) of \(Int(amount.rounded())) (for example: one bank debit SMS plus one UPI app or biller confirmation), or TWO separate real payments.
        Return ONLY minified JSON: {"is_duplicate": boolean, "confidence": number, "reason": string}.
        """
        let prompt = "<pair>\nfirst: \(String(firstText.prefix(400)))\nsecond: \(String(secondText.prefix(400)))\n</pair>"
        do {
            let session = LanguageModelSession(instructions: instructions)
            let response = try await session.respond(to: prompt)
            let cleaned = response.content
                .replacingOccurrences(of: "```json", with: "")
                .replacingOccurrences(of: "```", with: "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            guard let start = cleaned.firstIndex(of: "{"),
                  let end = cleaned.lastIndex(of: "}"),
                  start <= end,
                  let data = String(cleaned[start...end]).data(using: .utf8),
                  let json = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
                return nil
            }
            let isDup = (json["is_duplicate"] as? Bool) ?? false
            let conf = Float((json["confidence"] as? Double) ?? 0.85)
            let reason = ((json["reason"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            return SemanticDuplicateVerdict(
                isDuplicate: isDup,
                confidence: conf,
                reason: reason.isEmpty ? "AI checked duplicate alert pair" : reason,
                source: "APPLE_FOUNDATION_MODEL"
            )
        } catch {
            return nil
        }
    }
    #endif

    /// Evaluates whether two alerts represent the same underlying payment (e.g. bank SMS + biller push).
    /// Uses Apple FoundationModels on iOS 26+ when available, falling back to FinMoney SLM secondary-alert signals.
    public func judgeSemanticDuplicate(
        firstText: String,
        secondText: String,
        firstSender: String = "",
        secondSender: String = "",
        amount: Double,
        type: String,
        timeDiffSeconds: Int64
    ) async -> SemanticDuplicateVerdict {
        #if canImport(FoundationModels)
        if #available(iOS 26.0, macOS 26.0, *) {
            if let fm = await judgeDuplicateWithFoundationModel(
                firstText: "\(firstSender) \(firstText)",
                secondText: "\(secondSender) \(secondText)",
                amount: amount,
                type: type
            ) {
                return fm
            }
        }
        #endif

        let p1 = (try? predict(rawText: firstText, senderOrTitle: firstSender))
        let p2 = (try? predict(rawText: secondText, senderOrTitle: secondSender))
        let ref1 = extractReferenceNumber(firstText)
        let ref2 = extractReferenceNumber(secondText)
        if !ref1.isEmpty && !ref2.isEmpty && ref1.caseInsensitiveCompare(ref2) == .orderedSame {
            return SemanticDuplicateVerdict(
                isDuplicate: true,
                confidence: 0.99,
                reason: "Duplicate: Matching UTR/Reference \(ref1)",
                source: "ON_DEVICE_SLM"
            )
        }
        let eitherSecondary = (p1?.isSecondaryConfirmation == true) || (p2?.isSecondaryConfirmation == true)
        if abs(timeDiffSeconds) <= 1800 && eitherSecondary {
            return SemanticDuplicateVerdict(
                isDuplicate: true,
                confidence: 0.84,
                reason: "Duplicate: Bank/UPI alert paired with secondary biller confirmation",
                source: "ON_DEVICE_SLM"
            )
        }
        if abs(timeDiffSeconds) <= 120 {
            return SemanticDuplicateVerdict(
                isDuplicate: true,
                confidence: 0.88,
                reason: "Duplicate: Multiple alerts within 2 minutes for identical amount",
                source: "ON_DEVICE_SLM"
            )
        }
        return SemanticDuplicateVerdict(
            isDuplicate: false,
            confidence: 0.70,
            reason: "Distinct transactions",
            source: "ON_DEVICE_SLM"
        )
    }

    // MARK: - Inference Engine

    private func runInference(
        compiled: CompiledWeights,
        clippedBody: String,
        combinedLower: String,
        pkgLower: String,
        startNs: UInt64
    ) -> SlmPrediction {
        let model = compiled.model
        let cfg = model.config
        let guards = model.guards

        // 1. Tokenize normalized unigrams + bigrams (Apple NaturalLanguage assisted when beneficial, capped at 72 tokens)
        let normalizedForTokens = combinedLower
            .replacingOccurrences(of: "rec'd", with: "rec_d")
            .replacingOccurrences(of: "pre-approved", with: "pre_approved")
            .replacingOccurrences(of: "pre-qualified", with: "pre_qualified")
            .replacingOccurrences(of: "no-cost", with: "no_cost")
            .replacingOccurrences(of: "t&c", with: "t_c")
            .replacingOccurrences(of: "upi/dr", with: "upi_dr")
            .replacingOccurrences(of: "upi/cr", with: "upi_cr")
            .replacingOccurrences(of: "upi-dr", with: "upi_dr")
            .replacingOccurrences(of: "upi-cr", with: "upi_cr")
            .replacingOccurrences(of: "refer & earn", with: "refer_earn")
            .replacingOccurrences(of: "refer and earn", with: "refer_earn")
            .replacingOccurrences(of: #"[^a-z0-9_₹$]"#, with: " ", options: .regularExpression)

        let rawWords = extractTokens(from: normalizedForTokens)
        var featureTokens: Set<String> = []
        featureTokens.reserveCapacity(rawWords.count * 2)
        for i in 0..<rawWords.count {
            let w = rawWords[i]
            featureTokens.insert(w)
            if i + 1 < rawWords.count {
                featureTokens.insert("\(w)_\(rawWords[i + 1])")
            }
        }

        // 2. Deterministic structural features matching Android 1:1
        let hasSettledCredit = containsAny(combinedLower, guards.settledCreditSignals)
        let hasSettledDebit = containsAny(combinedLower, guards.settledDebitSignals)
        let isCreditToThirdParty = (combinedLower.contains("is debited") || combinedLower.contains("debited from") ||
            combinedLower.contains("debited for") || combinedLower.contains("was debited") ||
            combinedLower.contains("has been debited")) &&
            (combinedLower.contains("credited to") && !combinedLower.contains("credited to your") &&
                !combinedLower.contains("credited to a/c") && !combinedLower.contains("credited to account"))

        let hasCurrency = combinedLower.contains("₹") || combinedLower.contains("rs") ||
            combinedLower.contains("inr") || combinedLower.contains("rupees") ||
            combinedLower.contains("usd") || combinedLower.contains("$")
        // Strict account/card identifier: bare word "card" or "upi" MUST NOT qualify (marketing pushes say "Credit Card" / "UPI")
        let hasMaskedAcct = combinedLower.contains("a/c") || combinedLower.contains("acct") ||
            combinedLower.contains("account") ||
            matchesRegex(combinedLower, pattern: #"(?:xx|\*\*|x)\d{4}\b"#) ||
            matchesRegex(combinedLower, pattern: #"\bcard\s+(?:ending|xx|\*\*|\d{4})\b"#) ||
            matchesRegex(combinedLower, pattern: #"\bending\s+(?:in\s+|with\s+)?\d{4}\b"#)
        let hasRefId = combinedLower.contains("utr") || combinedLower.contains("rrn") ||
            combinedLower.contains("ref no") || combinedLower.contains("reference no") ||
            combinedLower.contains("txn id") || combinedLower.contains("transaction id") ||
            combinedLower.contains("upi_dr") || combinedLower.contains("upi_cr")

        let isMessengerPkg = pkgLower.contains("whatsapp") || pkgLower.contains("telegram") || pkgLower.contains("signal")

        // Promotional bait detection (mirrors Android OnDeviceMessageSlmEngine 1:1)
        let promoBaitPattern = #"flat\s+(?:\d+\s*%|(?:rs\.?|₹|inr)\s*[\d,]+)|\b\d+\s*%\s*(?:off|discount|cashback|back)\b|\b(?:up\s*to|upto)\s*(?:rs\.?|₹|inr)\s*[\d,]+|\b(?:get|win|earn|save|grab|enjoy|unlock|worth)\s+(?:flat\s+|up\s*to\s+|upto\s+)?(?:rs\.?|₹|inr)\s*[\d,]+|\b(?:starting\s+(?:at|from|@)|just|only)\s*(?:rs\.?|₹|inr)\s*[\d,]+|\b(?:apply|avail|grab|claim|shop|book|order|buy|invest|subscribe|activate|upgrade|unlock)\s+now\b|\b(?:know\s+more|check\s+eligibility|eligible\s+for|pre[- ]?qualified|prequalified|congratulations|congrats|t\s*&\s*c\s*(?:apply)?|valid\s+till|offer\s+valid|expires\s+(?:today|tonight|soon)|ending\s+soon|flash\s+sale|sale\s+is\s+live|weekend\s+deal|deal\s+of\s+the\s+day|reward\s+points?|bonus\s+points?|supercoins?|gift\s+(?:card|voucher)|promo\s+code|use\s+promo|no[\s-]?cost\s+emi|convert\s+to\s+emi|flexipay|smartemi|zero\s+markup|lounge\s+access|free\s+delivery|complimentary|welcome\s+benefit|when\s+you\s+spend|on\s+spends?\s+of|min(?:imum)?\s+(?:spend|order|txn)|credited\s+in\s+\d+\s*min|credited\s+instantly|wallet\s+bonus|off\s+on\s+(?:your|dining|bills|flights|hotels|shopping|first)|instant\s+discount|extra\s+off|assured\s+cashback|cashback\s+up\s*to|cashback\s+upto|exclusive\s+for\s+you|just\s+for\s+you|only\s+for\s+you|waiting\s+for\s+you|unclaimed|bumper|jackpot|refer\s+friends?|invite\s+friends?|new\s+fund\s+offer|fd\s+rate|%\s*p\.a\.?|webinar|survey|download\s+app)\b"#
        let unmistakablePromoPattern = #"flat\s+(?:\d+\s*%|(?:rs\.?|₹|inr)\s*[\d,]+)|\b(?:apply|avail|grab|claim|shop|book|order)\s+now\b|\b(?:know\s+more|t\s*&\s*c|valid\s+till|offer\s+valid|use\s+code|coupon\s+code|promo\s+code|scratch\s+card|spin\s+to\s+win|pre[- ]?approved|preapproved|pre[- ]?qualified|prequalified|convert\s+to\s+emi|no[\s-]?cost\s+emi|flash\s+sale|sale\s+is\s+live|when\s+you\s+spend|on\s+spends?\s+of|min(?:imum)?\s+spend|reward\s+points?|supercoins?)\b"#
        let hasPromoBaitPattern = matchesRegex(combinedLower, pattern: promoBaitPattern)
        let hasPromoTerm = containsAny(combinedLower, guards.promoTerms) || hasPromoBaitPattern
        let hasUnmistakablePromoBait = matchesRegex(combinedLower, pattern: unmistakablePromoPattern)
        let hasStrictSettledBankEvent = (hasSettledDebit && hasMaskedAcct) ||
            combinedLower.contains("debited from a/c") ||
            combinedLower.contains("debited from account") ||
            combinedLower.contains("cashback credited to") ||
            combinedLower.contains("cashback received in") ||
            combinedLower.contains("cashback of inr") ||
            combinedLower.contains("cashback of rs") ||
            combinedLower.contains("cashback of ₹") ||
            (combinedLower.contains("refund") && hasSettledCredit) ||
            (hasRefId && (hasSettledDebit || hasSettledCredit))

        var guardReason: String?
        if containsAny(combinedLower, guards.otpTerms) && !hasSettledDebit && !hasSettledCredit &&
            !combinedLower.contains("debited") && !combinedLower.contains("credited") {
            guardReason = "OTP / verification security alert"
        } else if containsAny(combinedLower, guards.deliveryTerms) && !hasSettledDebit &&
            !combinedLower.contains("debited") && !combinedLower.contains("paid rs") && !combinedLower.contains("paid ₹") {
            guardReason = "Delivery or order tracking update"
        } else if containsAny(combinedLower, guards.requestTerms) {
            guardReason = "Unsettled UPI/payment collect request"
        } else if containsAny(combinedLower, guards.failureTerms) {
            guardReason = "Failed or declined transaction"
        } else if containsAny(combinedLower, guards.billDueTerms) && !hasSettledDebit &&
            !combinedLower.contains("payment received") {
            guardReason = "Upcoming bill due or statement alert"
        } else if containsAny(combinedLower, guards.rechargePromptTerms) && !hasSettledDebit &&
            !combinedLower.contains("recharge successful") && !combinedLower.contains("debited") {
            guardReason = "Recharge / plan expiry reminder"
        } else if hasPromoTerm && (hasUnmistakablePromoBait || !hasStrictSettledBankEvent) {
            guardReason = "Promotional, loan, or cashback offer"
        } else if (isMessengerPkg || containsAny(combinedLower, guards.chatTerms)) &&
            !combinedLower.contains("debited") && !combinedLower.contains("credited") && !combinedLower.contains("avl bal") {
            guardReason = "Personal chat message"
        }

        let hasOtpTerm = containsAny(combinedLower, guards.otpTerms)
        let hasSixDigitCode = matchesRegex(clippedBody, pattern: #"\b\d{6}\b"#)
        let hasOtpCollision = hasOtpTerm && hasSixDigitCode && !hasSettledDebit && !hasSettledCredit && !hasRefId

        let hasBalanceMarker = containsAny(combinedLower, guards.balanceMarkers) ||
            (combinedLower.contains("balance") && !combinedLower.contains("minimum balance"))
        let hasAnyActionVerb = hasSettledDebit || hasSettledCredit ||
            featureTokens.contains("debited") || featureTokens.contains("credited") ||
            featureTokens.contains("deducted") || featureTokens.contains("utilized") ||
            featureTokens.contains("utilised") || featureTokens.contains("billed") ||
            featureTokens.contains("swiped") || featureTokens.contains("nach") ||
            featureTokens.contains("ecs") || featureTokens.contains("settled") ||
            featureTokens.contains("paid") || featureTokens.contains("spent") ||
            featureTokens.contains("received") || featureTokens.contains("withdrawn") ||
            featureTokens.contains("deposited") || featureTokens.contains("refunded") ||
            combinedLower.contains("used at ") || combinedLower.contains("used on ") ||
            combinedLower.contains("used for ") ||
            combinedLower.contains("payment successful") ||
            combinedLower.contains("payment confirmed") ||
            combinedLower.contains("recharge successful")
        let isBalanceOnlyCue = hasBalanceMarker && !hasAnyActionVerb && !hasRefId
        // NEVER let a bare bank/UPI sender name + currency bypass invalid/promo veto
        let hasStrongBankEvidence = !hasPromoTerm && (
            (hasSettledDebit || hasSettledCredit) ||
                (hasCurrency && (hasMaskedAcct || hasRefId) && hasAnyActionVerb)
            )

        var activeStructFeatures: [String] = []
        activeStructFeatures.reserveCapacity(7)
        if hasCurrency { activeStructFeatures.append("feat:has_currency") }
        if hasMaskedAcct { activeStructFeatures.append("feat:has_masked_acct") }
        if hasRefId { activeStructFeatures.append("feat:has_ref_id") }
        if hasSettledDebit { activeStructFeatures.append("feat:settled_debit_verb") }
        if hasSettledCredit { activeStructFeatures.append("feat:settled_credit_verb") }
        if isCreditToThirdParty { activeStructFeatures.append("feat:credit_to_third_party") }
        if isBalanceOnlyCue { activeStructFeatures.append("feat:balance_only_cue") }
        if guardReason != nil { activeStructFeatures.append("feat:invalid_guard_hit") }
        if hasPromoBaitPattern { activeStructFeatures.append("feat:promo_pattern_hit") }
        if hasOtpCollision { activeStructFeatures.append("feat:otp_collision") }
        if !hasCurrency && !hasAnyActionVerb { activeStructFeatures.append("feat:no_currency_no_verb") }

        // 3. Linear 4-class intent scoring + Softmax
        var logits = model.intentModel.biases
        for tok in featureTokens {
            if let w = model.intentModel.tokenWeights[tok], w.count >= 4 {
                for c in 0..<4 { logits[c] += w[c] }
            }
        }
        for feat in activeStructFeatures {
            if let w = model.intentModel.structuralWeights[feat], w.count >= 4 {
                for c in 0..<4 { logits[c] += w[c] }
            }
        }

        var adaptedCategoryOverride: String?
        for (adaptKey, bias) in userAdaptations {
            if combinedLower.contains(adaptKey) {
                logits[3] += bias.rejectWeight
                if let cat = bias.category { adaptedCategoryOverride = cat }
            }
        }

        let probs = softmax(logits)
        let pBalance = probs[2]
        let pInvalid = probs[3]

        var topIdx = 0
        var secondProb: Float = 0
        for i in 1..<4 {
            if probs[i] > probs[topIdx] {
                secondProb = probs[topIdx]
                topIdx = i
            } else if probs[i] > secondProb {
                secondProb = probs[i]
            }
        }
        let topProb = probs[topIdx]
        let margin = max(0, topProb - secondProb)

        let finalIntent: SlmIntent
        let rejectReason: String?
        var needsLlmReview = false
        if let gr = guardReason {
            finalIntent = .invalidOrPromo
            rejectReason = gr
        } else if hasOtpCollision {
            finalIntent = .invalidOrPromo
            rejectReason = "OTP collision guard"
        } else if pInvalid >= cfg.invalidVetoThreshold && !hasStrongBankEvidence {
            finalIntent = .invalidOrPromo
            rejectReason = "SLM classified as non-financial or promotional message"
        } else if isBalanceOnlyCue || (pBalance >= cfg.balanceOnlyThreshold && !hasSettledDebit && !hasSettledCredit && !hasAnyActionVerb) {
            finalIntent = .balanceOnly
            rejectReason = nil
        } else if topIdx == 3 && !hasStrongBankEvidence {
            finalIntent = .invalidOrPromo
            rejectReason = "Non-financial message"
        } else if !hasAnyActionVerb && !hasRefId {
            finalIntent = .invalidOrPromo
            rejectReason = "No settled debit/credit verb or transaction reference"
        } else if !hasCurrency && !hasSettledDebit && !hasSettledCredit && !hasMaskedAcct {
            finalIntent = .invalidOrPromo
            rejectReason = "Missing transaction currency"
        } else if topProb < cfg.minIntentConfidence || margin < cfg.minIntentMargin {
            needsLlmReview = true
            if isCreditToThirdParty {
                finalIntent = .debit
            } else if (hasSettledCredit || topIdx == 1) && !hasSettledDebit {
                finalIntent = .credit
            } else {
                finalIntent = .debit
            }
            rejectReason = nil
        } else if isCreditToThirdParty {
            finalIntent = .debit
            rejectReason = nil
        } else if topIdx == 1 {
            finalIntent = .credit
            rejectReason = nil
        } else {
            finalIntent = .debit
            rejectReason = nil
        }

        let isInvalid = finalIntent == .invalidOrPromo
        let isFinancial = !isInvalid

        let (cat, catConf) = adaptedCategoryOverride.map { ($0, Float(0.92)) }
            ?? predictCategory(compiled: compiled, tokens: featureTokens, combinedLower: combinedLower, intent: finalIntent)
        if cat == "GENERAL" {
            needsLlmReview = true
        }

        let hasPrimaryBankLedgerCue = hasMaskedAcct && (
            combinedLower.contains("debited") ||
                combinedLower.contains("credited") ||
                combinedLower.contains("withdrawn") ||
                combinedLower.contains("deposited") ||
                combinedLower.contains("spent on") ||
                combinedLower.contains("charged")
        )
        let isBillerOrWalletApp = pkgLower.contains("phonepe") ||
            pkgLower.contains("paytm") ||
            pkgLower.contains("gpay") ||
            pkgLower.contains("paisa") ||
            pkgLower.contains("cred") ||
            pkgLower.contains("bhim") ||
            pkgLower.contains("amazon")
        let secondarySignals = guards.secondaryConfirmationSignals ?? []
        let isSecondaryConfirmation = isFinancial &&
            finalIntent != .balanceOnly &&
            !hasPrimaryBankLedgerCue &&
            (isBillerOrWalletApp || containsAny(combinedLower, secondarySignals))

        let endNs = DispatchTime.now().uptimeNanoseconds
        let elapsedMicros = max(1, (endNs &- startNs) / 1_000)

        return SlmPrediction(
            intent: finalIntent,
            intentConfidence: topProb,
            intentMargin: margin,
            probabilities: probs,
            category: cat,
            categoryConfidence: catConf,
            isFinancial: isFinancial,
            isInvalidEntry: isInvalid,
            rejectReason: rejectReason,
            inferenceTimeMicros: elapsedMicros,
            needsLlmReview: needsLlmReview,
            isSecondaryConfirmation: isSecondaryConfirmation
        )
    }

    private func predictCategory(
        compiled: CompiledWeights,
        tokens: Set<String>,
        combinedLower: String,
        intent: SlmIntent
    ) -> (String, Float) {
        let labels = compiled.model.config.categoryLabels
        var catLogits = compiled.model.categoryModel.biases
        let n = catLogits.count

        for tok in tokens {
            if let boosts = compiled.categoryKeywordScores[tok] {
                for (idx, score) in boosts where idx < n {
                    catLogits[idx] += score
                }
            }
        }
        for (phrase, boosts) in compiled.compoundCategoryPhrases {
            if combinedLower.contains(phrase) {
                for (idx, score) in boosts where idx < n {
                    catLogits[idx] += score
                }
            }
        }

        if intent == .credit && (combinedLower.contains("salary") || combinedLower.contains("stipend")),
           let salaryIdx = compiled.categoryIndexMap["SALARY"], salaryIdx < n {
            catLogits[salaryIdx] += 4.5
        }

        let probs = softmax(catLogits)
        var bestIdx = 0
        for i in 1..<probs.count where probs[i] > probs[bestIdx] {
            bestIdx = i
        }
        let bestProb = probs[bestIdx]
        let label = bestProb >= compiled.model.config.minCategoryConfidence ? labels[bestIdx] : "GENERAL"
        return (label, bestProb)
    }

    private func extractTokens(from normalized: String) -> [String] {
        #if canImport(NaturalLanguage)
        let tokenizer = NLTokenizer(unit: .word)
        tokenizer.string = normalized
        var words: [String] = []
        words.reserveCapacity(32)
        tokenizer.enumerateTokens(in: normalized.startIndex..<normalized.endIndex) { range, _ in
            let w = String(normalized[range]).trimmingCharacters(in: .whitespacesAndNewlines)
            if !w.isEmpty {
                words.append(w)
            }
            return words.count < 72
        }
        if !words.isEmpty { return words }
        #endif
        return normalized
            .split(whereSeparator: { $0.isWhitespace })
            .prefix(72)
            .map(String.init)
    }

    private func softmax(_ logits: [Float]) -> [Float] {
        guard let maxVal = logits.max() else { return [] }
        var exps = [Double](repeating: 0.0, count: logits.count)
        var sum = 0.0
        for i in 0..<logits.count {
            let e = exp(Double(logits[i] - maxVal))
            exps[i] = e
            sum += e
        }
        guard sum > 0 else { return [Float](repeating: 0, count: logits.count) }
        return exps.map { Float($0 / sum) }
    }

    // MARK: - Weight Loading & Compilation

    private func ensureWeightsLoaded() throws -> CompiledWeights {
        if let compiledWeights { return compiledWeights }
        let data: Data
        if let jsonOverride {
            data = jsonOverride
        } else if let url = Bundle.module.url(forResource: "finmoney_sms_slm_v1", withExtension: "json") {
            data = try Data(contentsOf: url)
        } else if let mainUrl = Bundle.main.url(forResource: "finmoney_sms_slm_v1", withExtension: "json") {
            data = try Data(contentsOf: mainUrl)
        } else {
            throw NSError(domain: "FinMoneyOnDeviceSlm", code: 404, userInfo: [NSLocalizedDescriptionKey: "Missing finmoney_sms_slm_v1.json resource"])
        }
        let compiled = try compile(data: data)
        compiledWeights = compiled
        return compiled
    }

    private func compile(data: Data) throws -> CompiledWeights {
        let model = try JSONDecoder().decode(RawModelFile.self, from: data)
        var catIndex: [String: Int] = [:]
        for (i, label) in model.config.categoryLabels.enumerated() {
            catIndex[label] = i
        }
        var kwScores: [String: [(Int, Float)]] = [:]
        var compounds: [(String, [(Int, Float)])] = []
        for (tok, map) in model.categoryModel.keywordCategoryBoosts {
            var pairs: [(Int, Float)] = []
            for (catName, weight) in map {
                if let idx = catIndex[catName] {
                    pairs.append((idx, weight))
                }
            }
            if !pairs.isEmpty {
                kwScores[tok] = pairs
                if tok.contains("_") {
                    compounds.append((tok.replacingOccurrences(of: "_", with: " "), pairs))
                }
            }
        }
        return CompiledWeights(
            model: model,
            categoryIndexMap: catIndex,
            categoryKeywordScores: kwScores,
            compoundCategoryPhrases: compounds
        )
    }

    // MARK: - Deterministic Field Extractors

    private func containsAny(_ lower: String, _ terms: [String]) -> Bool {
        terms.contains { lower.contains($0) }
    }

    private func matchesRegex(_ text: String, pattern: String) -> Bool {
        text.range(of: pattern, options: .regularExpression) != nil
    }

    private func extractTransactionAmount(_ text: String) -> Double? {
        let normalized = text.replacingOccurrences(of: "&nbsp;", with: " ").replacingOccurrences(of: "\u{00A0}", with: " ")
        let patterns = [
            #"(?:debited|deducted|utilized|utilised|used|swiped|billed|credited|paid|sent|spent|charged|withdrawn|transferred|received|recd|rec'd|deposited|refunded)\s*(?:[:\-\s]\s*|(?:(?:by|with|for|of|to|from|at|on|is|was|has been)\s+)*)(?:inr|rs\.?|₹|usd|\$)?\s*([\d,]+(?:\.\d{1,2})?)"#,
            #"(?:inr|rs\.?|₹|usd|\$)\s*([\d,]+(?:\.\d{1,2})?)\s*(?:(?:is|was|has been)\s+)*(?:debited|deducted|utilized|utilised|swiped|billed|credited|paid|spent|sent|charged|received|deposited|refunded)"#,
            #"(?:inr|rs\.?|₹|usd|\$)\s*([\d,]+(?:\.\d{1,2})?)"#
        ]
        for pat in patterns {
            guard let regex = try? NSRegularExpression(pattern: pat, options: [.caseInsensitive]) else { continue }
            let nsRange = NSRange(normalized.startIndex..<normalized.endIndex, in: normalized)
            for match in regex.matches(in: normalized, options: [], range: nsRange) {
                guard match.numberOfRanges >= 2, let numRange = Range(match.range(at: 1), in: normalized) else { continue }
                let fullStart = match.range.location
                let prefixStart = max(0, fullStart - 28)
                let prefixNs = NSRange(location: prefixStart, length: fullStart - prefixStart)
                let prefix = Range(prefixNs, in: normalized).map { String(normalized[$0]).lowercased() } ?? ""
                if prefix.contains("avl bal") || prefix.contains("available bal") || prefix.contains("balance is") ||
                    prefix.contains("credit limit") || prefix.contains("flat") || prefix.contains("up to") ||
                    prefix.contains("a/c") || prefix.hasSuffix("xx") || prefix.hasSuffix("**") {
                    continue
                }
                let cleaned = normalized[numRange].replacingOccurrences(of: ",", with: "")
                if let val = Double(cleaned), val > 0.0 {
                    return val
                }
            }
        }
        return nil
    }

    private func extractAvailableBalance(_ text: String) -> Double? {
        let pat = #"(?:avl|avail|available|updated|current|closing|clear)?\s*(?:bal|balance|credit limit)(?:\s+(?:in|for|of)\s+(?:your\s+)?(?:a/c|account|acct|card)\s*(?:no\.?|ending\s+(?:with|in)?\s*)?(?:[\*xX]{0,6}\d{4})?)?(?:\s+as\s+on\s+[A-Za-z0-9\-\/]+)?\s*(?:is|:|-)?\s*(?:inr|rs\.?|₹|usd)?\s*([\d,]+(?:\.\d{1,2})?)"#
        guard let regex = try? NSRegularExpression(pattern: pat, options: [.caseInsensitive]) else { return nil }
        let nsRange = NSRange(text.startIndex..<text.endIndex, in: text)
        guard let match = regex.firstMatch(in: text, options: [], range: nsRange),
              match.numberOfRanges >= 2,
              let numRange = Range(match.range(at: 1), in: text) else { return nil }
        let cleaned = text[numRange].replacingOccurrences(of: ",", with: "")
        return Double(cleaned)
    }

    private func extractAccountEnding(_ text: String) -> String {
        let patterns = [
            #"(?:a/c|account|acct|card)\s*(?:no\.?|ending\s+(?:with|in)?)?\s*[\*xX]{0,6}(\d{4})\b"#,
            #"[\*xX]{2,}(\d{4})\b"#
        ]
        for pat in patterns {
            guard let regex = try? NSRegularExpression(pattern: pat, options: [.caseInsensitive]) else { continue }
            let nsRange = NSRange(text.startIndex..<text.endIndex, in: text)
            if let match = regex.firstMatch(in: text, options: [], range: nsRange),
               match.numberOfRanges >= 2,
               let r = Range(match.range(at: 1), in: text) {
                return String(text[r])
            }
        }
        return ""
    }

    private func extractReferenceNumber(_ text: String) -> String {
        let pat = #"(?:utr|rrn|ref(?:\s*no\.?|\s*id)?|txn\s*(?:id|no))[\s:\-]*([A-Za-z0-9]{6,22})"#
        guard let regex = try? NSRegularExpression(pattern: pat, options: [.caseInsensitive]) else { return "" }
        let nsRange = NSRange(text.startIndex..<text.endIndex, in: text)
        guard let match = regex.firstMatch(in: text, options: [], range: nsRange),
              match.numberOfRanges >= 2,
              let r = Range(match.range(at: 1), in: text) else { return "" }
        return String(text[r])
    }

    private func identifyBank(senderOrTitle: String, text: String) -> String {
        let upper = "\(senderOrTitle) \(text)".uppercased()
        let known: [(String, String)] = [
            ("HDFC", "HDFC Bank"),
            ("SBIN", "State Bank of India"),
            ("SBI", "State Bank of India"),
            ("ICICI", "ICICI Bank"),
            ("AXIS", "Axis Bank"),
            ("KOTAK", "Kotak Mahindra Bank"),
            ("PNB", "Punjab National Bank"),
            ("INDUSIND", "IndusInd Bank"),
            ("IDFC", "IDFC FIRST Bank"),
            ("YES BANK", "Yes Bank"),
            ("GOOGLE PAY", "Google Pay"),
            ("GPAY", "Google Pay"),
            ("PHONEPE", "PhonePe"),
            ("PAYTM", "Paytm")
        ]
        for (needle, name) in known where upper.contains(needle) {
            return name
        }
        let cleaned = senderOrTitle.trimmingCharacters(in: .whitespacesAndNewlines)
        return cleaned.isEmpty ? "Bank Account" : cleaned
    }

    private func extractMerchantName(_ text: String, senderOrTitle: String, bankName: String) -> String {
        let patterns = [
            #"(?:paid\s+to|sent\s+to|trf\s+to|credited\s+to|at|to)\s+([A-Za-z0-9][A-Za-z0-9\s&\.\-@]{1,36}?)(?:\s+on\s|\s+via\s|\s+using\s|\.\s|Ref\b|Avl\b|UPI\b|$)"#,
            #"(?:received\s+from|from)\s+([A-Za-z0-9][A-Za-z0-9\s&\.\-@]{1,36}?)(?:\s+on\s|\s+via\s|\s+using\s|\.\s|$)"#
        ]
        for pat in patterns {
            guard let regex = try? NSRegularExpression(pattern: pat, options: [.caseInsensitive]) else { continue }
            let nsRange = NSRange(text.startIndex..<text.endIndex, in: text)
            if let match = regex.firstMatch(in: text, options: [], range: nsRange),
               match.numberOfRanges >= 2,
               let r = Range(match.range(at: 1), in: text) {
                let candidate = String(text[r]).trimmingCharacters(in: .whitespacesAndNewlines)
                if candidate.count >= 2 && !candidate.lowercased().contains("a/c") {
                    return candidate
                }
            }
        }
        return senderOrTitle.isEmpty ? bankName : senderOrTitle
    }
}
