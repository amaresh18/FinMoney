package com.example.service.gemini

import android.content.Context
import android.util.Log
import com.example.data.local.AppDatabase
import com.example.data.model.TransactionClassificationResult
import com.example.service.TransactionParser
import com.example.service.ai.TransactionAiClassifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext

object GeminiNotificationClassificationService {

    private const val TAG = "GeminiNotifService"

    private val _classificationEvents = MutableSharedFlow<TransactionClassificationResult>(extraBufferCapacity = 10)
    val classificationEvents: SharedFlow<TransactionClassificationResult> = _classificationEvents.asSharedFlow()

    suspend fun parseAndCategorize(
        text: String,
        senderOrTitle: String = "",
        timestamp: Long = System.currentTimeMillis()
    ): TransactionClassificationResult {
        val result = TransactionAiClassifier.classify(text, senderOrTitle, timestamp)
        _classificationEvents.emit(result)
        return result
    }

    suspend fun updateTransactionClassification(
        context: Context,
        txId: Long
    ): Result<TransactionClassificationResult> = withContext(Dispatchers.IO) {
        try {
            val dao = AppDatabase.getDatabase(context).finMoneyDao()
            val existing = dao.getBankTransactionById(txId)
                ?: return@withContext Result.failure(IllegalArgumentException("Transaction $txId not found."))

            val learnedHints = com.example.learning.AdaptiveLearningEngine.buildLlmPromptHints(
                dao = dao,
                userId = existing.userId
            )
            val classification = TransactionAiClassifier.classify(
                rawText = existing.originalText,
                senderOrTitle = existing.bankName,
                timestamp = existing.timestamp,
                learnedHints = learnedHints
            )

            if (!classification.isFinancial || classification.amount <= 0.0) {
                dao.deleteBankTransaction(existing.id)
                return@withContext Result.failure(IllegalStateException("Non-financial message removed."))
            }

            if (classification.source == "HEURISTIC_LOCAL") {
                return@withContext Result.failure(IllegalStateException("AI refine is temporarily unavailable."))
            }

            val updated = existing.copy(
                type = if (classification.isCredit) "CREDIT" else "DEBIT",
                merchant = classification.displayTitle.ifBlank { existing.merchant },
                category = TransactionAiClassifier.mergeIntoLocal(
                    TransactionParser.parse(existing.originalText, existing.bankName, existing.source, existing.timestamp),
                    classification
                ).category,
                bankName = classification.sender.ifBlank { existing.bankName },
                amount = if (classification.amount > 0.0) classification.amount else existing.amount,
                accountNumberLast4 = classification.accountEnding.ifBlank { existing.accountNumberLast4 },
                referenceNumber = classification.referenceNumber.ifBlank { existing.referenceNumber },
                availableBalance = classification.availableBalance ?: existing.availableBalance,
                isIncorrect = false,
                incorrectReason = null
            )

            dao.insertBankTransaction(updated)
            Log.i(TAG, "Updated tx $txId: ${classification.displayTitle}")
            _classificationEvents.emit(classification)
            Result.success(classification)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update transaction $txId: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Automatically refines pending background alerts as soon as the user opens the app (foreground),
     * upgrading `GENERAL` categories, missing merchant names, card/account digits, and P2P/self transfers
     * at $0 cloud cost using on-device Gemini Nano + learned user preferences.
     */
    suspend fun autoRefinePendingNeedingAi(
        context: Context,
        dao: com.example.data.local.FinMoneyDao = AppDatabase.getDatabase(context).finMoneyDao(),
        userId: String = "",
        processedIds: MutableSet<Long>,
        maxItems: Int = 6
    ): Int = withContext(Dispatchers.IO) {
        if (!com.example.service.ai.OnDeviceGenAiLlmEngine.isAppInForeground()) return@withContext 0

        val allPending = dao.getPendingBankTransactionsDirect(userId)
        val candidates = allPending.filter { tx ->
            tx.status.equals("PENDING", ignoreCase = true) &&
                !tx.isConfirmed &&
                !tx.isDuplicate &&
                !tx.isIncorrect &&
                tx.id !in processedIds &&
                needsForegroundAiRefinement(tx)
        }.take(maxItems.coerceIn(1, 20))

        if (candidates.isEmpty()) return@withContext 0

        val learnedHints = com.example.learning.AdaptiveLearningEngine.buildLlmPromptHints(
            dao = dao,
            userId = userId
        )
        val recentTxs = try {
            dao.getRecentBankTransactionsDirect(80, userId)
        } catch (_: Exception) {
            emptyList()
        }
        val activeProfile = try {
            dao.getUserProfileDirect()
        } catch (_: Exception) {
            null
        }
        val ownedAccounts = recentTxs
            .map { it.accountNumberLast4.filter(Char::isDigit).takeLast(4) }
            .filter { it.length >= 3 }
            .toSet()

        var refinedCount = 0
        for (tx in candidates) {
            processedIds.add(tx.id)

            if (TransactionParser.determineNonFinancialReason(tx.originalText, tx.bankName) != null) {
                dao.deleteBankTransaction(tx.id)
                refinedCount++
                continue
            }

            val local = TransactionParser.parse(
                rawText = tx.originalText,
                senderOrTitle = tx.bankName,
                sourcePackage = tx.source,
                timestamp = tx.timestamp
            )
            val currentParsed = local.toParsedBankTransaction()?.copy(
                amount = if (tx.amount > 0.0) tx.amount else local.amount ?: 0.0,
                type = if (tx.type.equals("CREDIT", ignoreCase = true)) com.example.data.bank.BankTxType.CREDIT else com.example.data.bank.BankTxType.DEBIT,
                category = tx.category.ifBlank { local.category },
                merchantOrParty = tx.merchant.ifBlank { local.merchantName },
                accountNumberLast4 = tx.accountNumberLast4.ifBlank { local.accountEnding },
                availableBalance = tx.availableBalance.takeIf { it > 0.0 } ?: local.availableBalance
            )

            val (refinedLocal, refinedParsed) = TransactionAiClassifier.refineWithOnDeviceLlm(
                rawText = tx.originalText,
                senderOrTitle = tx.bankName,
                sourcePackage = tx.source,
                timestamp = tx.timestamp,
                local = local,
                parsed = currentParsed,
                learnedHints = learnedHints
            )

            if (!refinedLocal.isFinancialNotification || refinedParsed == null) {
                // Only auto-delete if confirmed non-financial/promotional (never delete plain balance-only with balance update)
                if (!refinedLocal.isFinancialNotification &&
                    (refinedLocal.availableBalance == null || refinedLocal.debugReason != null)
                ) {
                    dao.deleteBankTransaction(tx.id)
                    refinedCount++
                }
                continue
            }

            var finalCategory = refinedParsed.category.ifBlank { tx.category }
            var finalMerchant = refinedParsed.merchantOrParty.ifBlank { tx.merchant }
            val finalBank = refinedParsed.bankName.ifBlank { tx.bankName }
            val finalType = refinedParsed.type.name
            val finalAccount = refinedParsed.accountNumberLast4.ifBlank { tx.accountNumberLast4 }
            val finalBalance = refinedParsed.availableBalance ?: tx.availableBalance
            val finalClassification = refinedParsed.classification.ifBlank { tx.classification }

            if (finalCategory.equals(com.example.data.model.DebitCategory.GENERAL.name, ignoreCase = true)) {
                val transfer = com.example.data.bank.TransferClassifier.classify(
                    rawText = tx.originalText,
                    merchantOrParty = finalMerchant,
                    bankName = finalBank,
                    accountLast4 = finalAccount,
                    amount = tx.amount,
                    type = refinedParsed.type,
                    timestamp = tx.timestamp,
                    currentCategory = finalCategory,
                    ownedAccountLast4s = ownedAccounts,
                    userDisplayName = activeProfile?.name.orEmpty(),
                    userPhoneDigits = activeProfile?.phoneNumber.orEmpty(),
                    recentTransactions = recentTxs
                )
                if (!transfer.suggestedCategory.isNullOrBlank()) {
                    finalCategory = transfer.suggestedCategory
                }
            }

            val changed = !finalCategory.equals(tx.category, ignoreCase = true) ||
                (!finalMerchant.equals(tx.merchant, ignoreCase = true) && finalMerchant.isNotBlank()) ||
                (!finalBank.equals(tx.bankName, ignoreCase = true) && finalBank.isNotBlank()) ||
                !finalType.equals(tx.type, ignoreCase = true) ||
                (finalAccount.isNotBlank() && tx.accountNumberLast4.isBlank()) ||
                (finalBalance > 0.0 && tx.availableBalance <= 0.0) ||
                !finalClassification.equals(tx.classification, ignoreCase = true)

            if (changed) {
                dao.insertBankTransaction(
                    tx.copy(
                        bankName = finalBank,
                        category = finalCategory,
                        merchant = finalMerchant,
                        type = finalType,
                        accountNumberLast4 = finalAccount,
                        availableBalance = finalBalance,
                        classification = finalClassification
                    )
                )
                refinedCount++
            }
        }
        refinedCount
    }

    data class AiCleanupSummary(
        val transactionsUpdated: Int = 0,
        val promosRemoved: Int = 0,
        val staleBalancesRemoved: Int = 0
    ) {
        val totalChanges: Int get() = transactionsUpdated + promosRemoved + staleBalancesRemoved
    }

    /**
     * Reconciles PENDING and APPROVED bank transactions whose bank name, account digits,
     * or Card-vs-Bank-Account instrument classification is missing or ambiguous, using on-device
     * Gemini Nano + user known-account hints. Also persists single-active-bank resolution for
     * generic wallet/app entries (e.g., Cred / PhonePe) and clears stale card flags & notes on
     * linked DebitItems. Never deletes already-APPROVED user records.
     */
    suspend fun reconcileAccountsWithAi(
        context: Context,
        dao: com.example.data.local.FinMoneyDao = AppDatabase.getDatabase(context).finMoneyDao(),
        userId: String = "",
        processedIds: MutableSet<Long>,
        maxItems: Int = 8,
        limitPool: Int = 150,
        forceRescan: Boolean = false
    ): Int = withContext(Dispatchers.IO) {
        if (!forceRescan && !com.example.service.ai.OnDeviceGenAiLlmEngine.isAppInForeground()) return@withContext 0

        val recentTxs = try {
            dao.getRecentBankTransactionsDirect(limitPool.coerceIn(20, 300), userId)
        } catch (_: Exception) {
            emptyList()
        }

        // Determine if there is a single unambiguous verified core retail bank in the user's real history
        val verifiedRetailCounts = mutableMapOf<String, Pair<String, MutableSet<String>>>()
        val nonRetailNames = setOf("nps account", "epf account", "ppf account")
        for (item in recentTxs) {
            if (item.isDuplicate || item.isIncorrect || item.amount <= 0.0) continue
            if (isStalePaymentsBankOrRetirementMismatch(item)) continue
            val norm = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.normalizeBankName(item.bankName)
            val normLow = norm.lowercase()
            if (norm.isBlank() || TransactionAiClassifier.isGenericBankLabel(norm) || normLow in nonRetailNames) continue
            if (!com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.isKnownBankIssuer(norm)) continue
            val entry = verifiedRetailCounts.getOrPut(normLow) { norm to mutableSetOf() }
            val digits = item.accountNumberLast4.filter(Char::isDigit).takeLast(4)
            if (digits.length >= 4) entry.second.add(digits)
        }
        val singleActiveRetailBank: Pair<String, String>? = if (verifiedRetailCounts.size == 1) {
            val (_, pair) = verifiedRetailCounts.entries.first()
            pair.first to (if (pair.second.size == 1) pair.second.first() else "")
        } else null

        val candidates = recentTxs.filter { tx ->
            !tx.isDuplicate &&
                !tx.isIncorrect &&
                !tx.originalText.contains("[inst:", ignoreCase = true) &&
                (forceRescan || tx.id !in processedIds) &&
                needsAccountAiReconciliation(tx)
        }.take(maxItems.coerceIn(1, 200))

        if (candidates.isEmpty()) return@withContext 0

        val learnedHints = com.example.learning.AdaptiveLearningEngine.buildLlmPromptHints(
            dao = dao,
            userId = userId
        )
        val allDebits = try {
            dao.getAllDebitsDirect(userId)
        } catch (_: Exception) {
            emptyList()
        }

        var updatedCount = 0
        for (tx in candidates) {
            processedIds.add(tx.id)

            val isPending = tx.status.equals("PENDING", ignoreCase = true) && !tx.isConfirmed
            if (isPending && TransactionParser.determineNonFinancialReason(tx.originalText, tx.bankName) != null) {
                dao.deleteBankTransaction(tx.id)
                updatedCount++
                continue
            }

            val safeSender = if (isStalePaymentsBankOrRetirementMismatch(tx)) "" else tx.bankName
            val local = TransactionParser.parse(
                rawText = tx.originalText,
                senderOrTitle = safeSender,
                sourcePackage = tx.source,
                timestamp = tx.timestamp
            )
            val currentParsed = local.toParsedBankTransaction()?.copy(
                bankName = if (isStalePaymentsBankOrRetirementMismatch(tx)) local.bankName else tx.bankName.ifBlank { local.bankName },
                classification = tx.classification.ifBlank { local.classification },
                amount = if (tx.amount > 0.0) tx.amount else local.amount ?: 0.0,
                type = if (tx.type.equals("CREDIT", ignoreCase = true)) com.example.data.bank.BankTxType.CREDIT else com.example.data.bank.BankTxType.DEBIT,
                category = tx.category.ifBlank { local.category },
                merchantOrParty = tx.merchant.ifBlank { local.merchantName },
                accountNumberLast4 = tx.accountNumberLast4.ifBlank { local.accountEnding },
                availableBalance = tx.availableBalance.takeIf { it > 0.0 } ?: local.availableBalance
            )

            val (refinedLocal, refinedParsed) = TransactionAiClassifier.refineWithOnDeviceLlm(
                rawText = tx.originalText,
                senderOrTitle = safeSender,
                sourcePackage = tx.source,
                timestamp = tx.timestamp,
                local = local,
                parsed = currentParsed,
                learnedHints = learnedHints
            )

            if (!refinedLocal.isFinancialNotification || refinedParsed == null) {
                // Only auto-remove unconfirmed PENDING promo/non-financial alerts; never delete approved history.
                if (isPending && !refinedLocal.isFinancialNotification &&
                    (refinedLocal.availableBalance == null || refinedLocal.debugReason != null)
                ) {
                    dao.deleteBankTransaction(tx.id)
                    updatedCount++
                }
                continue
            }

            var finalBank = refinedParsed.bankName.ifBlank { tx.bankName }
            var finalAccount = refinedParsed.accountNumberLast4.ifBlank { tx.accountNumberLast4 }
            var finalClassification = refinedParsed.classification.ifBlank { tx.classification }
            val finalType = if (isPending) refinedParsed.type.name else tx.type
            var finalCategory = if (tx.category.isBlank() || tx.category.equals(com.example.data.model.DebitCategory.GENERAL.name, ignoreCase = true)) {
                refinedParsed.category.ifBlank { tx.category }
            } else {
                tx.category
            }
            var finalMerchant = if (tx.merchant.isBlank() || tx.merchant.equals(tx.bankName, ignoreCase = true)) {
                refinedParsed.merchantOrParty.ifBlank { tx.merchant }
            } else {
                tx.merchant
            }
            val finalBalance = if (tx.availableBalance <= 0.0 && (refinedParsed.availableBalance ?: 0.0) > 0.0) {
                refinedParsed.availableBalance ?: tx.availableBalance
            } else {
                tx.availableBalance
            }

            // Deterministic safety guard for unmistakable P2P / fake-person-sender notifications
            val isPeerSender = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.isRepeatedPersonSenderTitle(tx.bankName) ||
                com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.isRepeatedPersonSenderTitle(finalBank)
            val isYouPeerMerchant = Regex("""(?i)^\s*(?:you(?:\s+paid|\s+sent|\s+transferred)?|paid\s+to|sent\s+to)\s+\S""").containsMatchIn(finalMerchant)
            if (isPeerSender || (isYouPeerMerchant && !com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.isKnownBankIssuer(finalBank))) {
                finalClassification = "Peer Transfer"
                if (finalCategory.isBlank() || finalCategory.equals(com.example.data.model.DebitCategory.GENERAL.name, ignoreCase = true)) {
                    finalCategory = com.example.data.model.DebitCategory.PEER_TRANSFER.name
                }
                val cleanedPeer = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.cleanP2pDisplayName(finalMerchant)
                    .ifBlank { com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.cleanP2pDisplayName(tx.bankName) }
                if (cleanedPeer.isNotBlank()) finalMerchant = cleanedPeer
            } else if (finalClassification.equals("Debit Card", ignoreCase = true)) {
                val stripped = tx.originalText.replace(
                    Regex("""(?is)(?:not\s+you\?|if\s+not\s+done|if\s+not\s+authorized|to\s+block|call\s+to\s+block|block\s+(?:your\s+)?(?:card|debit\s+card|upi)|report\s+fraud|dispute\s+this|sms\s+block|send\s+sms).*$"""),
                    " "
                )
                val hasCardWording = Regex("""(?i)\b(?:debit\s*card\s*(?:xx|\*+|x+|ending|no\.?|\d{4})?\s*(?:used|spent|charged|swiped|debited|txn|purchase|at)|spent\s+on\s+(?:your\s+)?debit\s*card|atm\s*(?:card|withdrawal|w/d|wdl|cash)|pos\s*(?:purchase|debit|txn)|swiped\s+(?:your\s+)?(?:debit\s+)?card)\b""").containsMatchIn(stripped)
                val hasAccountWording = Regex("""(?i)\b(?:upi|imps|neft|rtgs|salary|(?:sent|paid|debited|transferred)\b[^.]{0,40}\bfrom\s+(?:your\s+)?(?:[a-z]+\s+){0,2}(?:a/?c|acct|account)|(?:a/?c|acct|account)\s*(?:no\.?|ending|xx+|\*+|x+|-|\d{3,4}))\b""").containsMatchIn(stripped)
                if (hasAccountWording && !hasCardWording) {
                    finalClassification = if (Regex("""(?i)\b(upi|vpa|phonepe|gpay|google pay|paytm|bhim)\b""").containsMatchIn(stripped)) "UPI" else "Bank"
                }
            }

            // If AI still left a generic wallet/app name (e.g. Cred / PhonePe / GPay) on a non-P2P, non-Card
            // transaction and the user has exactly one verified active core retail bank, persist that mapping.
            val isPeerOrCardAfterAi = finalClassification.lowercase().let {
                it.contains("peer") || it.contains("p2p") || it.contains("credit") || (it.contains("debit") && it.contains("card"))
            } || finalCategory.equals(com.example.data.model.DebitCategory.PEER_TRANSFER.name, ignoreCase = true)
            if (!isPeerOrCardAfterAi && TransactionAiClassifier.isGenericBankLabel(finalBank) && singleActiveRetailBank != null) {
                finalBank = singleActiveRetailBank.first
                if (finalAccount.isBlank() && singleActiveRetailBank.second.isNotBlank()) {
                    finalAccount = singleActiveRetailBank.second
                }
            }

            val txChanged = (!finalBank.equals(tx.bankName, ignoreCase = true) && finalBank.isNotBlank()) ||
                (finalAccount.isNotBlank() && tx.accountNumberLast4.isBlank()) ||
                !finalClassification.equals(tx.classification, ignoreCase = true) ||
                !finalType.equals(tx.type, ignoreCase = true) ||
                !finalCategory.equals(tx.category, ignoreCase = true) ||
                !finalMerchant.equals(tx.merchant, ignoreCase = true) ||
                (finalBalance != tx.availableBalance)

            if (txChanged) {
                dao.insertBankTransaction(
                    tx.copy(
                        bankName = finalBank,
                        accountNumberLast4 = finalAccount,
                        classification = finalClassification,
                        type = finalType,
                        category = finalCategory,
                        merchant = finalMerchant,
                        availableBalance = finalBalance
                    )
                )
                updatedCount++
            }

            // Sync linked DebitItem card flags and stale legacy "Approved from <wallet>" note when AI fixes the source
            val clsLower = finalClassification.trim().lowercase()
            val isPeer = clsLower.contains("peer") || clsLower.contains("p2p") ||
                finalCategory.equals(com.example.data.model.DebitCategory.PEER_TRANSFER.name, ignoreCase = true)
            val isCreditCard = !isPeer && clsLower.contains("credit")
            val isDebitCard = !isPeer && clsLower.contains("debit") && clsLower.contains("card")
            val isNonCard = isPeer || (!isCreditCard && !isDebitCard)
            val ledgerToken = "bankTx:${if (tx.cloudId.isNotBlank()) tx.cloudId else tx.id}"
            val idToken = "bankTx:${tx.id}"
            val linkedDebit = tx.matchedDebitId?.let { mid -> allDebits.firstOrNull { it.id == mid } }
                ?: allDebits.firstOrNull { d -> d.notes.contains(ledgerToken) || d.notes.contains(idToken) }

            if (linkedDebit != null) {
                var updatedDebit = when {
                    isNonCard && (linkedDebit.isPaidViaDebitCard || linkedDebit.isPaidViaCreditCard) ->
                        linkedDebit.copy(isPaidViaDebitCard = false, isPaidViaCreditCard = false)
                    isCreditCard && (!linkedDebit.isPaidViaCreditCard || linkedDebit.isPaidViaDebitCard) ->
                        linkedDebit.copy(isPaidViaCreditCard = true, isPaidViaDebitCard = false)
                    isDebitCard && (!linkedDebit.isPaidViaDebitCard || linkedDebit.isPaidViaCreditCard) ->
                        linkedDebit.copy(isPaidViaDebitCard = true, isPaidViaCreditCard = false)
                    else -> linkedDebit
                }
                if (finalBank.isNotBlank() && !TransactionAiClassifier.isGenericBankLabel(finalBank) &&
                    !finalBank.equals(tx.bankName, ignoreCase = true) &&
                    updatedDebit.notes.contains("Approved from", ignoreCase = true)
                ) {
                    val replacedNotes = updatedDebit.notes.replace(
                        Regex("""(?i)approved\s+from\s+[a-z0-9 &._:\-]+?\s+alert"""),
                        "Approved from $finalBank alert"
                    )
                    if (replacedNotes != updatedDebit.notes) {
                        updatedDebit = updatedDebit.copy(notes = replacedNotes)
                    }
                }
                if (updatedDebit != linkedDebit) {
                    dao.updateDebit(updatedDebit)
                    if (!txChanged) updatedCount++
                }
            }
        }
        updatedCount
    }

    internal fun needsAccountAiReconciliation(tx: com.example.data.model.BankTransactionRecord): Boolean {
        if (TransactionAiClassifier.isGenericBankLabel(tx.bankName)) return true
        if (isStalePaymentsBankOrRetirementMismatch(tx)) return true
        if (tx.accountNumberLast4.isBlank()) return true
        if (TransactionAiClassifier.hasAmbiguousCardCue(tx.originalText, tx.classification)) return true
        if (TransactionAiClassifier.hasAmbiguousCardCue(tx.merchant, tx.classification)) return true
        return false
    }

    internal fun isStalePaymentsBankOrRetirementMismatch(tx: com.example.data.model.BankTransactionRecord): Boolean {
        val bankLower = tx.bankName.trim().lowercase()
        val evidence = "${tx.originalText} ${tx.merchant}".lowercase()
        if (bankLower.contains("airtel payments") &&
            !Regex("""(?:airtel\s+payments|airtel\s+money|\bairpb\b|\bairp\b)""").containsMatchIn(evidence)
        ) return true
        if (bankLower.contains("paytm payments") &&
            !Regex("""(?:paytm\s+payments|paytm\s+bank|\bppbl\b|\bpytmb\b)""").containsMatchIn(evidence)
        ) return true
        if (!bankLower.contains("nps") &&
            Regex("""\b(?:nps(?:\s+trust|\s+account|\s+a/?c)?|pran|pfrda|protean[\s\-_]*cra|nsdl[\s\-_]*cra|cams[\s\-_]*cra|kfintech)\b""").containsMatchIn(evidence) &&
            !com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.isKnownBankIssuer(tx.bankName)
        ) return true
        if (!bankLower.contains("nps") && bankLower.contains("airtel payments") &&
            Regex("""\b(?:nps|pran|pfrda|epfo|epf|ppf)\b""").containsMatchIn(evidence)
        ) return true
        return false
    }

    internal fun needsForegroundAiRefinement(tx: com.example.data.model.BankTransactionRecord): Boolean {
        val slm = com.example.service.ai.OnDeviceMessageSlmEngine.predict(
            rawText = tx.originalText,
            senderOrTitle = tx.bankName
        )
        if (slm.isInvalidEntry) return true
        val cat = tx.category.trim()
        if (cat.isBlank() || cat.equals(com.example.data.model.DebitCategory.GENERAL.name, ignoreCase = true)) return true
        val merchant = tx.merchant.trim()
        if (merchant.isBlank() || merchant.equals(tx.bankName.trim(), ignoreCase = true) || merchant.length < 3) return true
        if (tx.accountNumberLast4.isBlank() && Regex("""\d{3,4}""").containsMatchIn(tx.originalText)) return true
        if (TransactionAiClassifier.isGenericBankLabel(tx.bankName)) return true
        if (isStalePaymentsBankOrRetirementMismatch(tx)) return true
        if (TransactionAiClassifier.hasAmbiguousCardCue(tx.originalText, tx.classification)) return true
        return slm.needsLlmReview
    }

    suspend fun batchRefinePendingTransactions(context: Context): Int = withContext(Dispatchers.IO) {
        if (!TransactionAiClassifier.isConfigured()) return@withContext 0
        val dao = AppDatabase.getDatabase(context).finMoneyDao()
        val pending = dao.getPendingBankTransactionsDirect()
        var count = 0
        for (tx in pending) {
            if (TransactionParser.determineNonFinancialReason(tx.originalText, tx.bankName) != null) {
                dao.deleteBankTransaction(tx.id)
                count++
                continue
            }
            if (updateTransactionClassification(context, tx.id).isSuccess) count++
        }

        val refreshedPending = dao.getPendingBankTransactionsDirect()
        val recentPool = dao.getRecentBankTransactionsDirect(100)
        val semanticDups = TransactionAiClassifier.findSemanticDuplicatesWithGeminiNano(
            pendingCandidates = refreshedPending,
            existingPool = recentPool
        )
        for ((dupId, verdict) in semanticDups) {
            dao.updateBankTransactionDuplicateState(
                id = dupId,
                confirmed = false,
                status = "PENDING",
                isDuplicate = true,
                duplicateReason = verdict.reason
            )
            count++
        }
        count
    }

    suspend fun sweepPromotionalMessages(
        context: Context,
        dao: com.example.data.local.FinMoneyDao = AppDatabase.getDatabase(context).finMoneyDao()
    ): Int = withContext(Dispatchers.IO) {
        var purged = 0
        for (tx in dao.getPendingBankTransactionsDirect()) {
            val parserReason = TransactionParser.determineNonFinancialReason(tx.originalText, tx.bankName)
            val slmPred = com.example.service.ai.OnDeviceMessageSlmEngine.predict(
                rawText = tx.originalText,
                senderOrTitle = tx.bankName,
                sourcePackage = tx.source
            )
            if (parserReason != null || slmPred.isInvalidEntry) {
                dao.deleteBankTransaction(tx.id)
                purged++
            }
        }
        purged
    }

    /**
     * Pure helper filtering out legacy unverified Payments Bank balance-only seeds that have
     * zero matching verified transactions and no explicit manual starting balance.
     */
    internal fun filterOutStaleUnverifiedPaymentsBalances(
        balances: List<com.example.data.model.BankBalanceItem>,
        verifiedTransactions: List<com.example.data.model.BankTransactionRecord>
    ): Pair<List<com.example.data.model.BankBalanceItem>, Int> {
        val verifiedPaymentsBanks = mutableSetOf<String>()
        for (tx in verifiedTransactions) {
            if (tx.isDuplicate || tx.isIncorrect || tx.amount <= 0.0) continue
            if (isStalePaymentsBankOrRetirementMismatch(tx)) continue
            val normLow = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.normalizeBankName(tx.bankName).lowercase()
            if (normLow == "airtel payments bank" || normLow == "paytm payments bank") {
                verifiedPaymentsBanks.add(normLow)
            }
        }
        var removed = 0
        val kept = balances.filter { bal ->
            if (com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.isPrefixedNonBankBalance(bal.bankName)) {
                return@filter true
            }
            val normLow = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.normalizeBankName(bal.bankName).lowercase()
            val hasManualStart = bal.notes.contains(
                com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.MANUAL_START_MARKER,
                ignoreCase = true
            ) || bal.startingBalance != 0.0
            val isStalePayments = (normLow == "airtel payments bank" || normLow == "paytm payments bank") &&
                !hasManualStart &&
                normLow !in verifiedPaymentsBanks
            if (isStalePayments) {
                removed++
                false
            } else {
                true
            }
        }
        return kept to removed
    }

    /**
     * Permanently removes stale unverified Payments Bank balance-only entries from the given
     * month's [com.example.data.model.MonthlyReconciliation] record in Room.
     */
    suspend fun pruneStaleUnverifiedPaymentsBalances(
        dao: com.example.data.local.FinMoneyDao,
        userId: String,
        month: Int,
        year: Int,
        recentTxs: List<com.example.data.model.BankTransactionRecord>? = null
    ): Int = withContext(Dispatchers.IO) {
        val existing = dao.getReconciliationForMonthDirect(month, year, userId) ?: return@withContext 0
        if (existing.bankBalancesJson.isBlank() || existing.bankBalancesJson == "[]") return@withContext 0
        val parsed = com.example.data.repository.FinMoneyRepository.parseBankBalances(existing.bankBalancesJson)
        if (parsed.isEmpty()) return@withContext 0
        val txs = recentTxs ?: try {
            dao.getRecentBankTransactionsDirect(200, userId)
        } catch (_: Exception) {
            emptyList()
        }
        val (kept, removed) = filterOutStaleUnverifiedPaymentsBalances(parsed, txs)
        if (removed > 0) {
            dao.insertOrUpdateReconciliation(
                existing.copy(
                    bankBalancesJson = com.example.data.repository.FinMoneyRepository.encodeBankBalances(kept),
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        removed
    }

    /**
     * Full on-demand AI cleanup pass across already-created transactions and stale balance seeds:
     * 1. Removes unconfirmed promotional / non-financial alerts via on-device AI/SLM.
     * 2. Reconciles existing PENDING & APPROVED transactions (bank names, wallet merging, NPS, P2P vs Card).
     * 3. Permanently prunes stale unverified Payments Bank balance-only seeds from MonthlyReconciliation.
     */
    suspend fun cleanupAndReconcileExistingDataWithAi(
        context: Context,
        dao: com.example.data.local.FinMoneyDao = AppDatabase.getDatabase(context).finMoneyDao(),
        userId: String = "",
        month: Int,
        year: Int
    ): AiCleanupSummary = withContext(Dispatchers.IO) {
        val promosRemoved = sweepPromotionalMessages(context, dao)
        val visited = mutableSetOf<Long>()
        val txUpdated = reconcileAccountsWithAi(
            context = context,
            dao = dao,
            userId = userId,
            processedIds = visited,
            maxItems = 100,
            limitPool = 200,
            forceRescan = true
        )
        val refreshedTxs = try {
            dao.getRecentBankTransactionsDirect(200, userId)
        } catch (_: Exception) {
            emptyList()
        }
        val staleBalancesRemoved = pruneStaleUnverifiedPaymentsBalances(
            dao = dao,
            userId = userId,
            month = month,
            year = year,
            recentTxs = refreshedTxs
        )
        AiCleanupSummary(
            transactionsUpdated = txUpdated,
            promosRemoved = promosRemoved,
            staleBalancesRemoved = staleBalancesRemoved
        )
    }
}

