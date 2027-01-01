package com.example.service

import com.example.data.bank.BankTxType
import com.example.data.bank.ParsedBankTransaction
import com.example.data.model.BankTransactionRecord
import com.example.data.model.DebitItem
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs

/**
 * Confidence level of a detected duplicate transaction.
 */
enum class DuplicateConfidence {
    UNIQUE,
    EXACT_FINGERPRINT_MATCH,  // Exact SHA-256 fingerprint match (100% duplicate)
    EXACT_REF_MATCH,          // Identical 12-digit UTR/RRN/Ref number (100% duplicate)
    RAPID_BROADCAST_MATCH,    // Same bank, amount, account within 3 minutes (SMS + App Push duplicate)
    IDENTICAL_CONTENT_HASH,   // Exact normalized text fingerprint within 24h
    ALREADY_RECORDED_DEBIT,   // Transaction already recorded in debit_transactions table
    REJECTED_TX_DISCARD,      // Transaction was explicitly rejected by user (prevent re-alert)
    SUSPECTED_REPEAT          // Similar amount and merchant within 1 hour without UTR (User should review)
}

data class DeduplicationResult(
    val isDuplicate: Boolean,
    val confidence: DuplicateConfidence,
    val reason: String,
    val matchedTxId: Long? = null
)

/**
 * Enterprise-grade deduplication engine designed to handle Indian and global banking SMS/RCS/Push alerts.
 *
 * Implements:
 * 1. SHA-256 cryptographic fingerprint from:
 *    (bankName + cleanAmount + transactionType + normalizedMerchant + accountLast4 + referenceNumber)
 * 2. Sliding 3-minute time window when reference number is absent (e.g. dual push + SMS alert).
 * 3. Cross-table check against already recorded debit_transactions.
 * 4. Rejection preservation: rejected transactions are recognized and permanently discarded if re-posted.
 */
object BankTransactionDeduplicator {

    const val RAPID_BROADCAST_WINDOW_MS = 180_000L     // 3 minutes (SMS + Push dual alert window)
    /** One real payment often arrives as SMS + UPI app + carrier retry with different refs/banks. */
    const val SAME_PAYMENT_BURST_MS = 120_000L
    /** Biller/UPI confirmation push/SMS often trails bank SMS by several minutes with different merchant wording. */
    const val BILLER_CONFIRMATION_WINDOW_MS = 30 * 60_000L
    const val REPEAT_SUSPICION_WINDOW_MS = 3_600_000L   // 1 hour (Suspicious repeat without UTR)
    const val DEDUPLICATION_MAX_AGE_MS = 86_400_000L * 2 // 48 hours

    /**
     * Computes an idempotent SHA-256 cryptographic fingerprint from:
     * (bankName + cleanAmount + transactionType + normalizedMerchant + accountLast4 + referenceNumber)
     */
    fun computeFingerprint(
        bankName: String,
        amount: Double,
        transactionType: String,
        merchant: String,
        accountLast4: String,
        referenceNumber: String
    ): String {
        val cleanBank = bankName.trim().lowercase(Locale.ROOT)
        val cleanAmount = String.format(Locale.US, "%.2f", amount)
        val cleanType = transactionType.trim().uppercase(Locale.ROOT)
        val cleanMerchant = merchant.trim().lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        val cleanAccount = accountLast4.trim()
        val cleanRef = cleanReference(referenceNumber)

        val payload = "$cleanBank|$cleanAmount|$cleanType|$cleanMerchant|$cleanAccount|$cleanRef"
        return try {
            val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
            digest.joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            payload.hashCode().toString()
        }
    }

    /**
     * Checks if a new parsed transaction is a duplicate against recent database records, confirmed debits, and income.
     */
    fun evaluate(
        newTx: ParsedBankTransaction,
        existingRecords: List<BankTransactionRecord>,
        existingDebits: List<DebitItem> = emptyList(),
        existingIncomeSources: List<com.example.data.model.IncomeSource> = emptyList(),
        isSecondaryConfirmation: Boolean = false
    ): DeduplicationResult {
        val newRef = cleanReference(newTx.referenceNumber)
        val newFingerprint = computeFingerprint(
            bankName = newTx.bankName,
            amount = newTx.amount,
            transactionType = newTx.type.name,
            merchant = newTx.merchantOrParty,
            accountLast4 = newTx.accountNumberLast4,
            referenceNumber = newTx.referenceNumber
        )
        val newTextHash = normalizeContentHash(newTx.rawText)

        // 1. Check against existing bank transactions
        for (existing in existingRecords) {
            val timeDiff = abs(newTx.timestamp - existing.timestamp)
            if (timeDiff > DEDUPLICATION_MAX_AGE_MS) continue

            // SCENARIO 1: REJECTED TRANSACTION PRESERVATION
            // If user previously rejected this exact transaction, never re-ingest or re-alert
            if (existing.status.equals("REJECTED", ignoreCase = true) ||
                existing.status.equals("DUPLICATE", ignoreCase = true)
            ) {
                val isFingerprintMatch = existing.fingerprint.isNotBlank() && existing.fingerprint == newFingerprint
                val isRefMatch = newRef.isNotBlank() && cleanReference(existing.referenceNumber) == newRef
                val isRapidMatch = isBankMatch(newTx.bankName, existing.bankName) &&
                        abs(existing.amount - newTx.amount) < 0.01 &&
                        timeDiff <= RAPID_BROADCAST_WINDOW_MS

                if (isFingerprintMatch || isRefMatch || isRapidMatch) {
                    return DeduplicationResult(
                        isDuplicate = true,
                        confidence = DuplicateConfidence.REJECTED_TX_DISCARD,
                        reason = "Discarded: Transaction was previously rejected or flagged as duplicate.",
                        matchedTxId = existing.id
                    )
                }
            }

            // SCENARIO 2: OPPOSITE TRANSACTION TYPES ARE NEVER DUPLICATES
            // e.g. DEBIT ₹500 vs CREDIT ₹500 (Refund / Reversal)
            val existingType = if (existing.type.equals("CREDIT", ignoreCase = true)) BankTxType.CREDIT else BankTxType.DEBIT
            if (existingType != newTx.type) {
                continue
            }

            // SCENARIO 3: DIFFERENT ACCOUNTS AT SAME BANK ARE NEVER DUPLICATES
            // e.g. Account ••1234 vs Account ••5678
            if (newTx.accountNumberLast4.isNotBlank() &&
                existing.accountNumberLast4.isNotBlank() &&
                !newTx.accountNumberLast4.equals(existing.accountNumberLast4, ignoreCase = true)
            ) {
                continue
            }

            val isSameAmount = abs(existing.amount - newTx.amount) < 0.01
            val existingRef = cleanReference(existing.referenceNumber)

            // SCENARIO 4: EXACT SHA-256 FINGERPRINT MATCH
            if (existing.fingerprint.isNotBlank() && existing.fingerprint == newFingerprint) {
                return DeduplicationResult(
                    isDuplicate = true,
                    confidence = DuplicateConfidence.EXACT_FINGERPRINT_MATCH,
                    reason = "Duplicate: Identical SHA-256 fingerprint for ₹${"%,.0f".format(newTx.amount)} from ${newTx.bankName}.",
                    matchedTxId = existing.id
                )
            }

            // SCENARIO 5: IDENTICAL REFERENCE / UTR / RRN NUMBER (100% Guaranteed Duplicate)
            if (newRef.isNotBlank() && existingRef.isNotBlank() && newRef.equals(existingRef, ignoreCase = true)) {
                return DeduplicationResult(
                    isDuplicate = true,
                    confidence = DuplicateConfidence.EXACT_REF_MATCH,
                    reason = "Duplicate: Identical Reference/UTR number ($newRef) for ₹${"%,.0f".format(newTx.amount)} already recorded.",
                    matchedTxId = existing.id
                )
            }

            // SCENARIO 5b: One payment, many alerts (SMS + UPI app + SIM), even if refs/banks differ.
            if (isSameAmount && timeDiff <= SAME_PAYMENT_BURST_MS) {
                return DeduplicationResult(
                    isDuplicate = true,
                    confidence = DuplicateConfidence.RAPID_BROADCAST_MATCH,
                    reason = "Duplicate alert: Same ₹${"%,.0f".format(newTx.amount)} ${newTx.type.name.lowercase()} within ${timeDiff / 1000}s (SMS and app notified together).",
                    matchedTxId = existing.id
                )
            }

            // SCENARIO 5c: Secondary biller/wallet confirmation paired with a bank/card alert (30-min window)
            if (isSameAmount && timeDiff <= BILLER_CONFIRMATION_WINDOW_MS) {
                val existingLooksSecondary = looksLikeSecondaryConfirmationText(existing.originalText, existing.bankName)
                if (isSecondaryConfirmation || existingLooksSecondary) {
                    return DeduplicationResult(
                        isDuplicate = true,
                        confidence = DuplicateConfidence.RAPID_BROADCAST_MATCH,
                        reason = "Duplicate biller/app confirmation: ₹${"%,.0f".format(newTx.amount)} already captured from ${existing.bankName}.",
                        matchedTxId = existing.id
                    )
                }
            }

            // SCENARIO 6: Different UTRs outside the burst/secondary window are separate payments
            if (newRef.isNotBlank() && existingRef.isNotBlank() && !newRef.equals(existingRef, ignoreCase = true)) {
                continue
            }

            if (!isSameAmount) continue

            // SCENARIO 7: RAPID DUAL-ALERT BROADCAST (< 3 minutes)
            // Same bank, amount, account/merchant received within 3 minutes (e.g., SMS + App Push notification)
            val isSameBank = isBankMatch(newTx.bankName, existing.bankName)
            if (isSameBank && timeDiff <= RAPID_BROADCAST_WINDOW_MS) {
                return DeduplicationResult(
                    isDuplicate = true,
                    confidence = DuplicateConfidence.RAPID_BROADCAST_MATCH,
                    reason = "Duplicate alert: Received within ${timeDiff / 1000}s for ₹${"%,.0f".format(newTx.amount)} from ${newTx.bankName} (Dual SMS/Push alert).",
                    matchedTxId = existing.id
                )
            }

            // SCENARIO 8: EXACT CONTENT FINGERPRINT HASH WITHIN 24 HOURS
            val existingTextHash = normalizeContentHash(existing.originalText)
            if (newTextHash == existingTextHash && timeDiff <= 86_400_000L) {
                return DeduplicationResult(
                    isDuplicate = true,
                    confidence = DuplicateConfidence.IDENTICAL_CONTENT_HASH,
                    reason = "Duplicate alert: Exact identical notification content received within last 24 hours.",
                    matchedTxId = existing.id
                )
            }

            // SCENARIO 9: SUSPECTED REPEAT TRANSACTION (Within 1 hour, same merchant, no UTR)
            val isSameMerchant = newTx.merchantOrParty.isNotBlank() &&
                    existing.merchant.isNotBlank() &&
                    (newTx.merchantOrParty.contains(existing.merchant, ignoreCase = true) || existing.merchant.contains(newTx.merchantOrParty, ignoreCase = true))

            if (isSameBank && (isSameMerchant || newTx.merchantOrParty.isBlank()) && timeDiff <= REPEAT_SUSPICION_WINDOW_MS) {
                val mins = timeDiff / 60_000
                return DeduplicationResult(
                    isDuplicate = true,
                    confidence = DuplicateConfidence.SUSPECTED_REPEAT,
                    reason = "Possible repeat: Similar ₹${"%,.0f".format(newTx.amount)} payment detected ${mins}m ago. Verify if separate transaction.",
                    matchedTxId = existing.id
                )
            }
        }

        // 2. Cross-table check against already confirmed debits in debit_transactions
        if (newTx.type == BankTxType.DEBIT && existingDebits.isNotEmpty()) {
            for (debit in existingDebits) {
                if (newRef.isNotBlank() && debit.notes.contains(newRef, ignoreCase = true)) {
                    return DeduplicationResult(
                        isDuplicate = true,
                        confidence = DuplicateConfidence.ALREADY_RECORDED_DEBIT,
                        reason = "Duplicate: Transaction with Reference/UTR $newRef is already recorded as expense '${debit.title}'.",
                        matchedTxId = debit.id
                    )
                }

                val isSameAmount = abs(debit.amount - newTx.amount) < 0.01
                if (isSameAmount && debit.isPaid) {
                    val debitTime = debit.paidDateTimestamp?.takeIf { it > 0L }
                        ?: debit.createdAt.takeIf { it > 0L }
                        ?: debit.dueDate ?: 0L
                    if (debitTime > 0L) {
                        val timeDiff = abs(newTx.timestamp - debitTime)
                        val merchant = newTx.merchantOrParty.ifBlank { newTx.bankName }
                        val sameParty = isMerchantOverlap(debit.title, merchant) || isMerchantOverlap(debit.notes, merchant)
                        val withinBurst = newRef.isBlank() && timeDiff <= RAPID_BROADCAST_WINDOW_MS
                        val withinSecondary = timeDiff <= BILLER_CONFIRMATION_WINDOW_MS && (isSecondaryConfirmation || sameParty)
                        if (withinBurst && (sameParty || timeDiff <= SAME_PAYMENT_BURST_MS)) {
                            return DeduplicationResult(
                                isDuplicate = true,
                                confidence = DuplicateConfidence.ALREADY_RECORDED_DEBIT,
                                reason = "Duplicate: Expense for ₹${"%,.0f".format(newTx.amount)} already recorded as '${debit.title}'.",
                                matchedTxId = debit.id
                            )
                        }
                        if (withinSecondary && sameParty) {
                            return DeduplicationResult(
                                isDuplicate = true,
                                confidence = DuplicateConfidence.ALREADY_RECORDED_DEBIT,
                                reason = "Duplicate biller/app confirmation: ₹${"%,.0f".format(newTx.amount)} already confirmed as '${debit.title}'.",
                                matchedTxId = debit.id
                            )
                        }
                    }
                }
            }
        }

        // 3. Cross-table check against already confirmed income entries
        if (newTx.type == BankTxType.CREDIT && existingIncomeSources.isNotEmpty()) {
            for (inc in existingIncomeSources) {
                val incTs = inc.receivedDateTimestamp ?: 0L
                if (abs(inc.amount - newTx.amount) >= 0.01 || incTs <= 0L) continue
                val timeDiff = abs(newTx.timestamp - incTs)
                val merchant = newTx.merchantOrParty.ifBlank { newTx.bankName }
                if (timeDiff <= SAME_PAYMENT_BURST_MS ||
                    (timeDiff <= BILLER_CONFIRMATION_WINDOW_MS && (isSecondaryConfirmation || isMerchantOverlap(inc.name, merchant)))
                ) {
                    return DeduplicationResult(
                        isDuplicate = true,
                        confidence = DuplicateConfidence.ALREADY_RECORDED_DEBIT,
                        reason = "Duplicate: Income of ₹${"%,.0f".format(newTx.amount)} already recorded as '${inc.name}'.",
                        matchedTxId = null
                    )
                }
            }
        }

        return DeduplicationResult(
            isDuplicate = false,
            confidence = DuplicateConfidence.UNIQUE,
            reason = "Unique transaction"
        )
    }

    /**
     * Final approval-time duplicate guard shared across System Notification "Approve" and In-App "Approve".
     * Prevents double-counting when two separate alerts (e.g. bank SMS + delayed biller alert) slipped into Pending.
     */
    fun evaluateApprovalDuplicate(
        tx: BankTransactionRecord,
        ledgerToken: String,
        existingBankTransactions: List<BankTransactionRecord>,
        existingDebits: List<DebitItem>,
        existingIncomeSources: List<com.example.data.model.IncomeSource>,
        isSecondaryConfirmation: Boolean = false
    ): DeduplicationResult {
        val txRef = cleanReference(tx.referenceNumber)
        val txType = if (tx.type.equals("CREDIT", ignoreCase = true)) BankTxType.CREDIT else BankTxType.DEBIT
        val txSecondary = isSecondaryConfirmation || looksLikeSecondaryConfirmationText(tx.originalText, tx.bankName)

        // 1. Check already approved bank_transactions (excluding this exact record)
        for (other in existingBankTransactions) {
            if (other.id == tx.id) continue
            if (!other.isConfirmed && !other.status.equals("APPROVED", ignoreCase = true)) continue
            if (!other.status.equals("APPROVED", ignoreCase = true)) continue

            val otherType = if (other.type.equals("CREDIT", ignoreCase = true)) BankTxType.CREDIT else BankTxType.DEBIT
            if (otherType != txType) continue

            if (tx.accountNumberLast4.isNotBlank() &&
                other.accountNumberLast4.isNotBlank() &&
                !tx.accountNumberLast4.equals(other.accountNumberLast4, ignoreCase = true)
            ) {
                continue
            }

            if (abs(other.amount - tx.amount) >= 0.01) continue

            val otherRef = cleanReference(other.referenceNumber)
            if (txRef.isNotBlank() && otherRef.isNotBlank() && txRef.equals(otherRef, ignoreCase = true)) {
                return DeduplicationResult(
                    isDuplicate = true,
                    confidence = DuplicateConfidence.EXACT_REF_MATCH,
                    reason = "UTR $txRef already approved from ${other.bankName}.",
                    matchedTxId = other.id
                )
            }

            val timeDiff = abs(tx.timestamp - other.timestamp)
            val otherSecondary = looksLikeSecondaryConfirmationText(other.originalText, other.bankName)
            val sameParty = isMerchantOverlap(other.merchant, tx.merchant) || isBankMatch(other.bankName, tx.bankName)
            if (timeDiff <= RAPID_BROADCAST_WINDOW_MS ||
                (timeDiff <= BILLER_CONFIRMATION_WINDOW_MS && (txSecondary || otherSecondary || sameParty))
            ) {
                val label = other.merchant.ifBlank { other.bankName }
                return DeduplicationResult(
                    isDuplicate = true,
                    confidence = DuplicateConfidence.ALREADY_RECORDED_DEBIT,
                    reason = "₹${"%,.0f".format(tx.amount)} already approved from '$label'.",
                    matchedTxId = other.id
                )
            }
        }

        // 2. Check saved DebitItem rows for DEBIT transactions
        if (txType == BankTxType.DEBIT) {
            for (debit in existingDebits) {
                if (debit.notes.contains(ledgerToken)) {
                    return DeduplicationResult(
                        isDuplicate = true,
                        confidence = DuplicateConfidence.EXACT_FINGERPRINT_MATCH,
                        reason = "Expense already recorded as '${debit.title}'.",
                        matchedTxId = debit.id
                    )
                }
                if (txRef.isNotBlank() && debit.notes.contains(txRef, ignoreCase = true)) {
                    return DeduplicationResult(
                        isDuplicate = true,
                        confidence = DuplicateConfidence.EXACT_REF_MATCH,
                        reason = "UTR $txRef already recorded under '${debit.title}'.",
                        matchedTxId = debit.id
                    )
                }
                if (abs(debit.amount - tx.amount) < 0.01 && debit.isPaid) {
                    val debitTime = debit.paidDateTimestamp?.takeIf { it > 0L }
                        ?: debit.createdAt.takeIf { it > 0L }
                        ?: debit.dueDate ?: 0L
                    if (debitTime > 0L) {
                        val timeDiff = abs(tx.timestamp - debitTime)
                        val sameParty = isMerchantOverlap(debit.title, tx.merchant.ifBlank { tx.bankName }) ||
                            isMerchantOverlap(debit.notes, tx.merchant.ifBlank { tx.bankName })
                        if (timeDiff <= SAME_PAYMENT_BURST_MS ||
                            (timeDiff <= BILLER_CONFIRMATION_WINDOW_MS && (txSecondary || sameParty))
                        ) {
                            return DeduplicationResult(
                                isDuplicate = true,
                                confidence = DuplicateConfidence.ALREADY_RECORDED_DEBIT,
                                reason = "₹${"%,.0f".format(tx.amount)} already recorded as '${debit.title}'.",
                                matchedTxId = debit.id
                            )
                        }
                    }
                }
            }
        } else {
            // 3. Check saved IncomeSource rows for CREDIT transactions
            for (inc in existingIncomeSources) {
                if (inc.id == ledgerToken) {
                    return DeduplicationResult(
                        isDuplicate = true,
                        confidence = DuplicateConfidence.EXACT_FINGERPRINT_MATCH,
                        reason = "Income already recorded as '${inc.name}'.",
                        matchedTxId = null
                    )
                }
                val incTs = inc.receivedDateTimestamp ?: 0L
                if (abs(inc.amount - tx.amount) < 0.01 && incTs > 0L) {
                    val timeDiff = abs(tx.timestamp - incTs)
                    val sameParty = isMerchantOverlap(inc.name, tx.merchant.ifBlank { tx.bankName })
                    if (timeDiff <= SAME_PAYMENT_BURST_MS ||
                        (timeDiff <= BILLER_CONFIRMATION_WINDOW_MS && (txSecondary || sameParty))
                    ) {
                        return DeduplicationResult(
                            isDuplicate = true,
                            confidence = DuplicateConfidence.ALREADY_RECORDED_DEBIT,
                            reason = "₹${"%,.0f".format(tx.amount)} already recorded as '${inc.name}'.",
                            matchedTxId = null
                        )
                    }
                }
            }
        }

        return DeduplicationResult(
            isDuplicate = false,
            confidence = DuplicateConfidence.UNIQUE,
            reason = "Unique transaction"
        )
    }

    fun looksLikeSecondaryConfirmationText(rawText: String, bankOrSender: String): Boolean {
        val lower = "$bankOrSender $rawText".lowercase(Locale.ROOT)
        val hasPrimaryBankLedger = (lower.contains("a/c") || lower.contains("acct") || lower.contains("account")) &&
            (lower.contains("debited") || lower.contains("credited") || lower.contains("withdrawn") || lower.contains("deposited"))
        if (hasPrimaryBankLedger) return false
        return lower.contains("bill payment") ||
            lower.contains("payment successful") ||
            lower.contains("payment confirmed") ||
            lower.contains("payment received") ||
            lower.contains("successfully paid") ||
            lower.contains("you paid") ||
            lower.contains("paid via upi") ||
            lower.contains("paid using") ||
            lower.contains("bbps") ||
            lower.contains("billdesk") ||
            lower.contains("google pay") ||
            lower.contains("phonepe") ||
            lower.contains("paytm") ||
            Regex("""\bcred\b""").containsMatchIn(lower)
    }

    fun cleanReference(ref: String): String {
        return ref.trim()
            .replace(Regex("[^a-zA-Z0-9]"), "")
            .uppercase(Locale.ROOT)
    }

    fun normalizeContentHash(text: String): String {
        val normalized = text.lowercase(Locale.ROOT)
            .replace(Regex("\\b\\d{1,2}[-/:.]\\d{1,2}[-/:.]\\d{2,4}\\b"), "")
            .replace(Regex("\\b\\d{1,2}:\\d{2}(?::\\d{2})?(?:\\s*[ap]m)?\\b"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return normalized.hashCode().toString()
    }

    private fun isBankMatch(bankA: String, bankB: String): Boolean {
        if (bankA.isBlank() || bankB.isBlank()) return false
        if (bankA.equals(bankB, ignoreCase = true)) return true
        val a = bankA.lowercase(Locale.ROOT)
        val b = bankB.lowercase(Locale.ROOT)
        return a.contains(b) || b.contains(a)
    }

    private fun isMerchantOverlap(a: String, b: String): Boolean {
        val ca = a.trim().lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        val cb = b.trim().lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        if (ca.length < 3 || cb.length < 3) return false
        return ca.contains(cb) || cb.contains(ca)
    }
}
