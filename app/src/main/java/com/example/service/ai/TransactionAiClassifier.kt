package com.example.service.ai

import android.util.Log
import com.example.data.bank.BankTxType
import com.example.data.bank.ParsedBankTransaction
import com.example.data.model.DebitCategory
import com.example.data.model.TransactionClassificationResult
import com.example.data.model.TransactionType
import com.example.service.TransactionParseResult
import com.example.service.TransactionParser

/**
 * FinMoney Hybrid On-Device LLM Classifier ($0.00 cloud cost).
 *
 * Orchestrates:
 * 1. **Gemini Nano on-device via ML Kit GenAI (`DecisionMaker` + `GenerativeModel`)** when running
 *    in the foreground on supported Android 8.0+ / AICore devices.
 * 2. **FinMoney ~19 KB high-recall on-device SLM (`OnDeviceMessageSlmEngine`)** for sub-millisecond
 *    background notification triage and universal fallback across all devices — failing open to
 *    Pending Approvals so legitimate bank/UPI SMS or notifications are never lost.
 */
object TransactionAiClassifier {

    private const val TAG = "TxnAiClassifier"

    fun isConfigured(): Boolean = true

    fun shouldRefine(local: TransactionParseResult): Boolean {
        if (!local.isFinancialNotification) return true
        if ((local.amount ?: 0.0) <= 0.0) return true
        if (local.confidenceScore < 0.80f) return true
        if (local.category == DebitCategory.GENERAL.name) return true
        val title = local.merchantName.trim()
        if (title.isBlank() || title.equals(local.bankName, ignoreCase = true)) return true
        if (title.length < 3) return true
        return false
    }

    suspend fun classify(
        rawText: String,
        senderOrTitle: String,
        timestamp: Long = System.currentTimeMillis(),
        sourcePackage: String = "",
        learnedHints: String = ""
    ): TransactionClassificationResult {
        val local = TransactionParser.parse(
            rawText = rawText,
            senderOrTitle = senderOrTitle,
            sourcePackage = sourcePackage,
            timestamp = timestamp
        )
        val slm = OnDeviceMessageSlmEngine.predict(
            rawText = rawText,
            senderOrTitle = senderOrTitle,
            sourcePackage = sourcePackage
        )
        val effectiveHints = learnedHints.ifBlank { OnDeviceMessageSlmEngine.getTopLearnedHintsForPrompt() }

        val shouldConsultGenAi = OnDeviceGenAiLlmEngine.isAppInForeground() && (
            slm.needsLlmReview ||
                shouldRefine(local) ||
                slm.isInvalidEntry
            )
        val llm = if (shouldConsultGenAi) {
            OnDeviceGenAiLlmEngine.analyzeTransactionMessage(
                rawText = rawText,
                senderOrTitle = senderOrTitle,
                sourcePackage = sourcePackage,
                extractFieldsWithPrompt = shouldRefine(local),
                learnedHints = effectiveHints
            )
        } else null

        // Hard invalid veto when SLM rejects OR Gemini Nano classifies as promotional/non-financial
        val llmSaysNonFinancial = llm?.isHardNonFinancial == true
        val llmRecoversFinancial = llm != null && llm.isFinancial && !llm.isHardNonFinancial && (
            (llm.amount ?: local.amount ?: 0.0) > 0.0 || llm.intent == SlmIntent.BALANCE_ONLY
            )

        if ((slm.isInvalidEntry && !llmRecoversFinancial) ||
            llmSaysNonFinancial ||
            (!local.isFinancialNotification && !llmRecoversFinancial)
        ) {
            return TransactionClassificationResult(
                date = timestamp,
                amount = 0.0,
                sender = local.bankName.ifBlank { senderOrTitle.ifBlank { "Bank Account" } },
                type = TransactionType.DEBIT,
                merchant = local.merchantName,
                title = local.merchantName,
                category = "NON_FINANCIAL",
                accountEnding = local.accountEnding,
                referenceNumber = local.referenceNumber,
                availableBalance = local.availableBalance,
                isFinancial = false,
                rawText = rawText,
                confidence = maxOf(slm.intentConfidence, llm?.intentConfidence ?: 0f),
                source = llm?.engineSource ?: "ON_DEVICE_SLM"
            )
        }

        val effectiveIntent = when {
            llm != null && llm.isFinancial -> llm.intent
            else -> slm.intent
        }

        val resolvedAmount = llm?.amount?.takeIf { it > 0.0 } ?: local.amount ?: 0.0
        if (effectiveIntent == SlmIntent.BALANCE_ONLY && resolvedAmount <= 0.0) {
            return TransactionClassificationResult(
                date = timestamp,
                amount = 0.0,
                sender = local.bankName.ifBlank { senderOrTitle.ifBlank { "Bank Account" } },
                type = TransactionType.DEBIT,
                category = "BALANCE_ONLY",
                accountEnding = llm?.accountEnding?.ifBlank { local.accountEnding } ?: local.accountEnding,
                availableBalance = llm?.availableBalance ?: local.availableBalance,
                isFinancial = true,
                rawText = rawText,
                confidence = maxOf(slm.intentConfidence, llm?.intentConfidence ?: 0f),
                source = llm?.engineSource ?: "ON_DEVICE_SLM"
            )
        }

        val resolvedType = when (effectiveIntent) {
            SlmIntent.CREDIT -> TransactionType.CREDIT
            SlmIntent.DEBIT -> TransactionType.DEBIT
            else -> if (local.transactionType == BankTxType.CREDIT) TransactionType.CREDIT else TransactionType.DEBIT
        }

        val (adaptedCat, adaptedTitle) = OnDeviceMessageSlmEngine.findAdaptedPreference(
            rawText = rawText,
            merchant = llm?.merchant?.takeIf { it.isNotBlank() } ?: local.merchantName,
            senderOrTitle = senderOrTitle
        )
        val resolvedMerchant = adaptedTitle?.takeIf { it.isNotBlank() }
            ?: llm?.merchant?.takeIf { it.isNotBlank() }
            ?: local.merchantName
        val resolvedCategory = when {
            !adaptedCat.isNullOrBlank() && adaptedCat != DebitCategory.GENERAL.name -> adaptedCat
            resolvedType == TransactionType.CREDIT && (rawText.contains("salary", ignoreCase = true) || rawText.contains("stipend", ignoreCase = true)) -> "SALARY"
            resolvedType == TransactionType.CREDIT && (rawText.contains("refund", ignoreCase = true) || rawText.contains("reversal", ignoreCase = true)) -> "REFUND"
            resolvedType == TransactionType.CREDIT && rawText.contains("cashback", ignoreCase = true) -> "CASHBACK"
            llm != null && llm.category != DebitCategory.GENERAL.name -> llm.category
            local.category != DebitCategory.GENERAL.name -> local.category
            slm.category != DebitCategory.GENERAL.name -> slm.category
            else -> local.category
        }

        return TransactionClassificationResult(
            date = timestamp,
            amount = resolvedAmount,
            sender = local.bankName.ifBlank { senderOrTitle.ifBlank { "Bank Account" } },
            type = resolvedType,
            merchant = resolvedMerchant,
            title = resolvedMerchant,
            category = resolvedCategory,
            accountEnding = llm?.accountEnding?.ifBlank { local.accountEnding } ?: local.accountEnding,
            referenceNumber = local.referenceNumber,
            availableBalance = llm?.availableBalance ?: local.availableBalance,
            isFinancial = resolvedAmount > 0.0,
            rawText = rawText,
            confidence = maxOf(local.confidenceScore, slm.intentConfidence, llm?.intentConfidence ?: 0f),
            source = llm?.engineSource ?: "ON_DEVICE_SLM"
        )
    }

    /**
     * Fast sub-millisecond synchronous on-device refinement used by background listeners and unit tests.
     * Fails open for genuine currency/bank alerts so legit notifications are never lost.
     */
    fun refineOnDevice(
        rawText: String,
        senderOrTitle: String,
        sourcePackage: String,
        timestamp: Long,
        local: TransactionParseResult,
        parsed: ParsedBankTransaction?
    ): Pair<TransactionParseResult, ParsedBankTransaction?> {
        val slm = OnDeviceMessageSlmEngine.predict(
            rawText = rawText,
            senderOrTitle = senderOrTitle,
            sourcePackage = sourcePackage
        )

        // 1. Veto ONLY hard unambiguous invalid/promotional/OTP/bill-due/collect-request/delivery alerts
        if (slm.isInvalidEntry) {
            val rejected = local.copy(
                isFinancialNotification = false,
                debugReason = slm.rejectReason ?: local.debugReason ?: "Filtered by FinMoney On-Device SLM",
                confidenceScore = slm.intentConfidence
            )
            return rejected to null
        }

        // 2. Balance-only alert: keep availableBalance intact, strip bogus payable amount
        if (slm.intent == SlmIntent.BALANCE_ONLY &&
            !local.rawText.lowercase().contains("debited") &&
            !local.rawText.lowercase().contains("credited") &&
            !local.rawText.lowercase().contains("deducted")
        ) {
            val balanceParse = local.copy(
                amount = null,
                confidenceScore = maxOf(local.confidenceScore, slm.intentConfidence)
            )
            return balanceParse to null
        }

        // 3. Disambiguate DEBIT vs CREDIT & refine GENERAL category when SLM is confident
        val refinedType = when {
            slm.intent == SlmIntent.CREDIT && slm.intentConfidence >= 0.72f && slm.intentMargin >= 0.16f ->
                BankTxType.CREDIT
            slm.intent == SlmIntent.DEBIT && slm.intentConfidence >= 0.72f && slm.intentMargin >= 0.16f ->
                BankTxType.DEBIT
            else -> local.transactionType
        }

        val refinedCategory = if (local.category == DebitCategory.GENERAL.name &&
            slm.category != DebitCategory.GENERAL.name &&
            slm.categoryConfidence >= 0.42f
        ) {
            slm.category
        } else {
            local.category
        }

        // Only recover a locally-rejected alert if SLM confidently confirms a real settled debit/credit
        // with an explicit transaction verb (NEVER recover low-confidence fallbacks or promos).
        val canRecoverFromSlm = slm.isFinancial &&
            !slm.isInvalidEntry &&
            !slm.needsLlmReview &&
            (slm.intent == SlmIntent.DEBIT || slm.intent == SlmIntent.CREDIT) &&
            (local.amount ?: 0.0) > 0.0 &&
            com.example.service.NotificationTransactionGate.hasExplicitTransactionVerb(rawText.lowercase())
        val effectiveFinancial = local.isFinancialNotification || canRecoverFromSlm

        val updatedParse = local.copy(
            isFinancialNotification = effectiveFinancial,
            debugReason = if (effectiveFinancial) null else local.debugReason,
            transactionType = refinedType,
            category = refinedCategory,
            confidenceScore = maxOf(local.confidenceScore, slm.intentConfidence)
        )
        val recoveredParsed = parsed ?: if (effectiveFinancial) updatedParse.toParsedBankTransaction() else null
        val updatedParsed = recoveredParsed?.copy(
            type = refinedType,
            category = refinedCategory
        )

        if (refinedCategory != local.category || refinedType != local.transactionType) {
            Log.d(TAG, "On-Device SLM refined (${slm.inferenceTimeMicros}µs): $refinedType | $refinedCategory")
        }

        return updatedParse to updatedParsed
    }

    /**
     * Full hybrid on-device LLM refinement:
     * - Runs fast local SLM synchronously (`< 1 ms`).
     * - When app is foregrounded and AICore Gemini Nano is ready (`FeatureStatus.AVAILABLE`), escalates
     *   uncertain, unlabeled, or GENERAL-category messages to **Gemini Nano** at $0 cloud cost.
     */
    suspend fun refineWithOnDeviceLlm(
        rawText: String,
        senderOrTitle: String,
        sourcePackage: String,
        timestamp: Long,
        local: TransactionParseResult,
        parsed: ParsedBankTransaction?,
        learnedHints: String = ""
    ): Pair<TransactionParseResult, ParsedBankTransaction?> {
        val slm = OnDeviceMessageSlmEngine.predict(
            rawText = rawText,
            senderOrTitle = senderOrTitle,
            sourcePackage = sourcePackage
        )
        val (baseParse, baseParsed) = refineOnDevice(
            rawText = rawText,
            senderOrTitle = senderOrTitle,
            sourcePackage = sourcePackage,
            timestamp = timestamp,
            local = local,
            parsed = parsed
        )
        val (adaptedCat, adaptedTitle) = OnDeviceMessageSlmEngine.findAdaptedPreference(
            rawText = rawText,
            merchant = baseParse.merchantName,
            senderOrTitle = senderOrTitle
        )
        val adaptedBaseParse = baseParse.copy(
            category = adaptedCat?.takeIf { it != DebitCategory.GENERAL.name } ?: baseParse.category,
            merchantName = adaptedTitle?.takeIf { it.isNotBlank() } ?: baseParse.merchantName
        )
        val adaptedBaseParsed = baseParsed?.copy(
            category = adaptedBaseParse.category,
            merchantOrParty = adaptedBaseParse.merchantName.ifBlank { baseParsed.merchantOrParty }
        )

        val missingAccount = adaptedBaseParse.accountEnding.isBlank()
        val genericBank = isGenericBankLabel(adaptedBaseParse.bankName)
        val ambiguousCard = hasAmbiguousCardCue(rawText, adaptedBaseParse.classification)

        val needsNano = OnDeviceGenAiLlmEngine.isAppInForeground() && (
            slm.needsLlmReview ||
                adaptedBaseParsed == null ||
                adaptedBaseParse.category == DebitCategory.GENERAL.name ||
                adaptedBaseParse.merchantName.isBlank() ||
                adaptedBaseParse.merchantName.equals(adaptedBaseParse.bankName, ignoreCase = true) ||
                missingAccount ||
                genericBank ||
                ambiguousCard
            )
        if (!needsNano) return adaptedBaseParse to adaptedBaseParsed

        val effectiveHints = learnedHints.ifBlank { OnDeviceMessageSlmEngine.getTopLearnedHintsForPrompt() }
        val llm = OnDeviceGenAiLlmEngine.analyzeTransactionMessage(
            rawText = rawText,
            senderOrTitle = senderOrTitle,
            sourcePackage = sourcePackage,
            extractFieldsWithPrompt = adaptedBaseParsed == null ||
                adaptedBaseParse.merchantName.isBlank() ||
                adaptedBaseParse.merchantName == adaptedBaseParse.bankName ||
                missingAccount ||
                genericBank ||
                ambiguousCard,
            learnedHints = effectiveHints
        ) ?: return adaptedBaseParse to adaptedBaseParsed

        // Always honor Gemini Nano's explicit promotional / non-financial verdict even if the
        // lightweight SLM fallback thought the message looked financial.
        if (llm.isHardNonFinancial || !llm.isFinancial) {
            val vetoed = adaptedBaseParse.copy(
                isFinancialNotification = false,
                debugReason = llm.debugReason ?: "Promotional or non-financial message filtered by on-device Gemini Nano"
            )
            return vetoed to null
        }

        if (llm.intent == SlmIntent.BALANCE_ONLY && (llm.amount ?: adaptedBaseParse.amount ?: 0.0) <= 0.0) {
            val balOnly = adaptedBaseParse.copy(
                amount = null,
                availableBalance = llm.availableBalance ?: adaptedBaseParse.availableBalance,
                confidenceScore = maxOf(adaptedBaseParse.confidenceScore, llm.intentConfidence)
            )
            return balOnly to null
        }

        val finalType = when (llm.intent) {
            SlmIntent.CREDIT -> BankTxType.CREDIT
            SlmIntent.DEBIT -> BankTxType.DEBIT
            else -> adaptedBaseParse.transactionType
        }
        val finalAmount = llm.amount?.takeIf { it > 0.0 } ?: adaptedBaseParse.amount
        val finalCategory = when {
            !adaptedCat.isNullOrBlank() && adaptedCat != DebitCategory.GENERAL.name -> adaptedCat
            llm.instrumentType.equals("PEER_TRANSFER", ignoreCase = true) &&
                (adaptedBaseParse.category.isBlank() || adaptedBaseParse.category == DebitCategory.GENERAL.name) ->
                DebitCategory.PEER_TRANSFER.name
            llm.category != DebitCategory.GENERAL.name &&
                (adaptedBaseParse.category == DebitCategory.GENERAL.name || llm.intentConfidence >= 0.78f) -> llm.category
            else -> adaptedBaseParse.category
        }
        val finalMerchant = adaptedTitle?.takeIf { it.isNotBlank() }
            ?: llm.merchant.takeIf { it.isNotBlank() }
            ?: adaptedBaseParse.merchantName
        val finalAccount = llm.accountEnding.takeIf { it.isNotBlank() } ?: adaptedBaseParse.accountEnding
        val finalBank = when {
            llm.bankName.isNotBlank() && !isGenericBankLabel(llm.bankName) &&
                !com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.isRepeatedPersonSenderTitle(llm.bankName) &&
                (genericBank || adaptedBaseParse.bankName.isBlank() || llm.intentConfidence >= 0.78f) -> llm.bankName.trim()
            else -> adaptedBaseParse.bankName
        }
        val finalClassification = resolveClassificationFromInstrument(
            instrumentType = llm.instrumentType,
            currentClassification = adaptedBaseParse.classification,
            rawText = rawText
        )

        val llmConfirmsFinancial = llm.isFinancial && !llm.isHardNonFinancial &&
            (llm.intent == SlmIntent.DEBIT || llm.intent == SlmIntent.CREDIT) &&
            (finalAmount ?: 0.0) > 0.0
        val upgradedFinancial = adaptedBaseParse.isFinancialNotification || llmConfirmsFinancial
        val upgradedParse = adaptedBaseParse.copy(
            isFinancialNotification = upgradedFinancial,
            debugReason = if (upgradedFinancial) null else adaptedBaseParse.debugReason,
            bankName = finalBank,
            classification = finalClassification,
            transactionType = finalType,
            amount = finalAmount,
            category = finalCategory,
            merchantName = finalMerchant,
            accountEnding = finalAccount,
            availableBalance = llm.availableBalance ?: adaptedBaseParse.availableBalance,
            confidenceScore = maxOf(adaptedBaseParse.confidenceScore, llm.intentConfidence)
        )
        val upgradedParsed = (adaptedBaseParsed ?: if (upgradedFinancial) upgradedParse.toParsedBankTransaction() else null)?.copy(
            bankName = finalBank,
            classification = finalClassification,
            amount = finalAmount ?: adaptedBaseParsed?.amount ?: 0.0,
            type = finalType,
            category = finalCategory,
            merchantOrParty = finalMerchant.ifBlank { finalBank },
            accountNumberLast4 = finalAccount,
            availableBalance = llm.availableBalance ?: adaptedBaseParse.availableBalance
        )

        return upgradedParse to upgradedParsed
    }

    internal fun isGenericBankLabel(bank: String): Boolean {
        val lower = bank.trim().lowercase()
        if (lower.isBlank() || lower in setOf(
                "bank", "bank account", "account", "phonepe", "gpay", "google pay",
                "paytm", "upi", "cred", "bhim", "alert", "sms", "unknown",
                "peer", "peer transfer", "p2p", "p2p transfer",
                "airtel", "jio", "vi", "vodafone", "idea", "bsnl", "mtnl"
            )
        ) return true
        if (com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.isRepeatedPersonSenderTitle(bank)) return true
        if (com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.isKnownBankIssuer(lower)) return false
        return listOf("cred ", "phonepe ", "gpay ", "google pay ", "paytm ", "bhim ", "amazon pay ")
            .any { lower.startsWith(it) }
    }

    internal fun hasAmbiguousCardCue(rawText: String, classification: String): Boolean {
        if (classification.equals("Debit Card", ignoreCase = true)) return true
        val lower = rawText.lowercase()
        return lower.contains("debit card") ||
            lower.contains("credit card") ||
            lower.contains("card ending") ||
            lower.contains("card xx") ||
            lower.contains("atm") ||
            lower.contains("pos ") ||
            lower.contains("block card") ||
            lower.contains("block dc") ||
            lower.contains("you paid") ||
            lower.startsWith("you ")
    }

    internal fun resolveClassificationFromInstrument(
        instrumentType: String,
        currentClassification: String,
        rawText: String
    ): String {
        return when (instrumentType.trim().uppercase()) {
            "PEER_TRANSFER" -> "Peer Transfer"
            "CREDIT_CARD" -> "Credit Card"
            "DEBIT_CARD" -> "Debit Card"
            "BANK_ACCOUNT" -> {
                val lower = rawText.lowercase()
                if (currentClassification.equals("UPI", ignoreCase = true) ||
                    Regex("""\b(upi|vpa|phonepe|gpay|google pay|paytm|bhim)\b""").containsMatchIn(lower)
                ) {
                    "UPI"
                } else {
                    "Bank"
                }
            }
            else -> currentClassification
        }
    }

    suspend fun refineIfNeeded(
        rawText: String,
        senderOrTitle: String,
        sourcePackage: String,
        timestamp: Long,
        local: TransactionParseResult,
        parsed: ParsedBankTransaction?
    ): Pair<TransactionParseResult, ParsedBankTransaction?>? {
        return refineWithOnDeviceLlm(
            rawText = rawText,
            senderOrTitle = senderOrTitle,
            sourcePackage = sourcePackage,
            timestamp = timestamp,
            local = local,
            parsed = parsed
        )
    }

    fun mergeIntoLocal(
        local: TransactionParseResult,
        ai: TransactionClassificationResult
    ): TransactionParseResult {
        val title = ai.displayTitle.ifBlank { ai.merchant }.trim()
        val category = resolveCategory(ai.category, ai.subCategory, local.category)
        val amount = if (ai.amount > 0.0) ai.amount else local.amount
        val txType = if (ai.isCredit) BankTxType.CREDIT else BankTxType.DEBIT

        return local.copy(
            bankName = ai.sender.ifBlank { local.bankName },
            merchantName = title.ifBlank { local.merchantName },
            category = category,
            amount = amount,
            transactionType = txType,
            accountEnding = ai.accountEnding.ifBlank { local.accountEnding },
            referenceNumber = ai.referenceNumber.ifBlank { local.referenceNumber },
            availableBalance = ai.availableBalance ?: local.availableBalance,
            confidenceScore = maxOf(local.confidenceScore, ai.confidence)
        )
    }

    /**
     * Runs foreground-only on-device Gemini Nano semantic duplicate verification on unconfirmed
     * transactions that share an amount + type within 4 hours of another pending or approved alert
     * (covering delayed biller/UPI confirmations that look completely different from bank SMS).
     */
    suspend fun findSemanticDuplicatesWithGeminiNano(
        pendingCandidates: List<com.example.data.model.BankTransactionRecord>,
        existingPool: List<com.example.data.model.BankTransactionRecord>,
        maxPairsPerPass: Int = 8
    ): Map<Long, SemanticDuplicateVerdict> {
        if (!OnDeviceGenAiLlmEngine.isAppInForeground()) return emptyMap()
        if (pendingCandidates.isEmpty()) return emptyMap()

        val result = LinkedHashMap<Long, SemanticDuplicateVerdict>()
        val combinedPool = (existingPool + pendingCandidates).distinctBy { it.id }
        var pairsEvaluated = 0

        for (candidate in pendingCandidates) {
            if (pairsEvaluated >= maxPairsPerPass) break
            if (candidate.isDuplicate || candidate.amount <= 0.0) continue

            val candidateSecondary = OnDeviceMessageSlmEngine.predict(
                rawText = candidate.originalText,
                senderOrTitle = candidate.bankName
            ).isSecondaryConfirmation

            val anchor = combinedPool.firstOrNull { other ->
                other.id != candidate.id &&
                    !other.status.equals("REJECTED", ignoreCase = true) &&
                    !other.status.equals("DUPLICATE", ignoreCase = true) &&
                    kotlin.math.abs(other.amount - candidate.amount) < 0.01 &&
                    other.type.equals(candidate.type, ignoreCase = true) &&
                    (candidate.accountNumberLast4.isBlank() ||
                        other.accountNumberLast4.isBlank() ||
                        candidate.accountNumberLast4.equals(other.accountNumberLast4, ignoreCase = true)) &&
                    kotlin.math.abs(candidate.timestamp - other.timestamp) <= 4 * 60 * 60_000L &&
                    // Anchor must already be approved, OR have an earlier timestamp, OR be a primary bank alert when candidate is secondary
                    (other.status.equals("APPROVED", ignoreCase = true) ||
                        other.timestamp < candidate.timestamp ||
                        (candidateSecondary && other.id < candidate.id))
            } ?: continue

            pairsEvaluated++
            val verdict = OnDeviceGenAiLlmEngine.judgeDuplicatePair(
                firstText = "${anchor.bankName}: ${anchor.originalText}",
                secondText = "${candidate.bankName}: ${candidate.originalText}",
                amount = candidate.amount,
                type = candidate.type,
                firstAccountLast4 = anchor.accountNumberLast4,
                secondAccountLast4 = candidate.accountNumberLast4
            ) ?: continue

            if (verdict.isDuplicate && verdict.confidence >= 0.65f) {
                result[candidate.id] = verdict.copy(matchedTxId = anchor.id)
            }
        }
        return result
    }

    private fun resolveCategory(primary: String, subCategory: String, fallback: String): String {
        val main = primary.trim().uppercase().replace(" ", "_")
        if (main.isNotBlank() && main != "GENERAL" && main != "NON_FINANCIAL") {
            if (DebitCategory.entries.any { it.name == main }) return main
        }
        val sub = subCategory.trim().uppercase().replace(" ", "_")
        if (sub.isNotBlank() && DebitCategory.entries.any { it.name == sub }) return sub
        return fallback
    }
}
