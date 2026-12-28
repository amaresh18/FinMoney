package com.example.data.bank

import com.example.data.model.BankTransactionRecord
import com.example.data.model.DebitCategory
import kotlin.math.abs

enum class TransferKind {
    NONE,
    SELF_TRANSFER,
    PEER_TRANSFER
}

data class TransferClassificationResult(
    val kind: TransferKind = TransferKind.NONE,
    val suggestedCategory: String? = null,
    val reason: String = "",
    val confidence: Float = 0f,
    val matchedCounterpartId: Long? = null,
    val matchedOwnAccountLast4: String = ""
)

/**
 * Classifies Indian bank/UPI/IMPS/NEFT notifications into:
 * - [TransferKind.SELF_TRANSFER]: Internal movement between the user's own accounts,
 *   wallet loads, credit card bill payments, or paired debit+credit across two owned accounts.
 *   Net impact on spending/income budgets is ₹0.
 * - [TransferKind.PEER_TRANSFER]: Person-to-person UPI/IMPS/NEFT transfer to an individual
 *   (friends/family/roommate/split bill). Kept distinct so users can review or reclassify easily.
 */
object TransferClassifier {

    /** Maximum window to pair an outgoing debit and incoming credit as a self-transfer. */
    const val SELF_TRANSFER_PAIR_WINDOW_MS: Long = 30L * 60L * 1000L // 30 minutes

    private val EXPLICIT_SELF_REGEX = Regex(
        """(?i)\b(?:transfer(?:red)?\s+to\s+self|self[\s\-]?transfer|trf\s+to\s+self|own\s+a/?c|own\s+account|internal\s+transfer|between\s+(?:your\s+)?accounts|to\s+own\s+bank|a/?c\s+to\s+a/?c)\b"""
    )

    private val WALLET_TOPUP_REGEX = Regex(
        """(?i)\b(?:added\s+to\s+(?:paytm|phonepe|amazon\s*pay|mobikwik|freecharge|upi\s+lite)\s*wallet|wallet\s+(?:top[\s\-]?up|load|reload)|loaded\s+to\s+(?:your\s+)?wallet|upi\s+lite\s+top[\s\-]?up|top[\s\-]?up\s+upi\s+lite)\b"""
    )

    private val OWN_CC_BILL_PAYMENT_REGEX = Regex(
        """(?i)\b(?:credit\s+card\s+bill\s+payment|cc\s+bill\s+payment|towards\s+(?:your\s+)?credit\s+card|cred\s+(?:club|bill|payment|cc)|card\s+bill\s+paid|payment\s+received\s+towards\s+(?:your\s+)?credit\s+card)\b"""
    )

    private val DESTINATION_ACCOUNT_REGEX = Regex(
        """(?i)(?:to|into|in|credited\s+to|trf\s+to|transferred\s+to)\s+(?:a/?c|acct|account)\s*(?:no\.?)?\s*(?:xx+|\*+|x+)*(\d{3,4})\b"""
    )

    private val PERSONAL_VPA_REGEX = Regex(
        """(?i)\b([a-z0-9.\-_]{2,})@(okaxis|okhdfcbank|okicici|oksbi|ybl|ibl|axl|paytm|apl|upi|fam|naviaxis|jupiteraxis|kotak|federal|sliceaxis|ptaxis|pthdfc|ptsbi|ptyes)\b"""
    )

    private val PHONE_VPA_REGEX = Regex(
        """\b(?:91)?[6-9]\d{9}@[a-zA-Z]{2,}\b"""
    )

    private val BUSINESS_VPA_HINTS = listOf(
        ".biz", "okbiz", "payu", "razorpay", "cashfree", "billdesk", "ccavenue", "paytmqr",
        "merchant", "bharatpe", "pos", "store", "mart", "shop", "swiggy", "zomato", "blinkit",
        "zepto", "amazon", "flipkart", "uber", "ola", "rapido", "netflix", "hotstar", "spotify",
        "airtel", "jio", "bescom", "apollo", "pharma", "irctc", "indigo", "cred", "groww", "zerodha"
    )

    private val CORPORATE_SUFFIX_TOKENS = setOf(
        "pvt", "ltd", "limited", "private", "llp", "inc", "corp", "corporation", "co",
        "store", "stores", "mart", "supermarket", "super", "market", "kirana", "provision",
        "pharma", "pharmacy", "medical", "hospital", "clinic", "labs", "diagnostics",
        "hotel", "restaurant", "cafe", "bakery", "sweets", "foods", "food", "kitchen",
        "canteen", "dhaba", "tiffin", "motors", "auto", "petrol", "fuel", "fuels", "petroleum",
        "enterprises", "enterprise", "services", "service", "solutions", "tech", "technologies",
        "traders", "trading", "agencies", "agency", "industries", "india", "bank", "finance",
        "finserv", "insurance", "power", "gas", "electric", "electricity", "telecom", "fiber",
        "broadband", "media", "digital", "retail", "fashion", "electronics", "jewellers",
        "jewellery", "salon", "spa", "gym", "fitness", "school", "college", "university",
        "trust", "foundation", "club", "association", "society", "builders", "realty",
        "airlines", "travels", "tours", "logistics", "express", "online", "payments", "pay"
    )

    private val TRANSFER_CHANNEL_REGEX = Regex(
        """(?i)\b(?:upi|imps|neft|rtgs)\b"""
    )

    private val PERSON_NAME_REGEX = Regex(
        """^[A-Za-z][A-Za-z.\s]{2,34}$"""
    )

    /**
     * Classifies a parsed transaction using:
     * 1. Explicit self-transfer, wallet top-up, and own CC bill payment cues
     * 2. Destination account ending matching another owned account
     * 3. User's own name/phone/email prefix matching the counterparty
     * 4. Pairing with an opposite-type transaction of identical amount in another account
     * 5. Personal UPI VPA or person-name heuristic for P2P transfers (never overrides verified merchants)
     */
    fun classify(
        rawText: String,
        merchantOrParty: String,
        bankName: String,
        accountLast4: String,
        amount: Double,
        type: BankTxType,
        timestamp: Long,
        currentCategory: String = "",
        ownedAccountLast4s: Set<String> = emptySet(),
        userDisplayName: String = "",
        userPhoneDigits: String = "",
        recentTransactions: List<BankTransactionRecord> = emptyList()
    ): TransferClassificationResult {
        val text = rawText.trim()
        val party = merchantOrParty.trim()
        val cleanOwnedAccounts = ownedAccountLast4s
            .map { it.filter(Char::isDigit).takeLast(4) }
            .filter { it.length >= 3 }
            .toSet()

        // 1. Explicit self-transfer wording
        if (EXPLICIT_SELF_REGEX.containsMatchIn(text)) {
            return TransferClassificationResult(
                kind = TransferKind.SELF_TRANSFER,
                suggestedCategory = DebitCategory.SELF_TRANSFER.name,
                reason = "Self-transfer keyword detected in alert",
                confidence = 0.96f
            )
        }

        // 2. Wallet / UPI Lite top-up (Asset -> Wallet)
        if (WALLET_TOPUP_REGEX.containsMatchIn(text)) {
            return TransferClassificationResult(
                kind = TransferKind.SELF_TRANSFER,
                suggestedCategory = DebitCategory.SELF_TRANSFER.name,
                reason = "Wallet / UPI Lite top-up between your own balances",
                confidence = 0.90f
            )
        }

        // 3. Own Credit Card bill payment (Bank Asset -> CC Liability)
        if (OWN_CC_BILL_PAYMENT_REGEX.containsMatchIn(text)) {
            return TransferClassificationResult(
                kind = TransferKind.SELF_TRANSFER,
                suggestedCategory = DebitCategory.SELF_TRANSFER.name,
                reason = "Credit card bill payment (internal asset-to-liability transfer)",
                confidence = 0.88f
            )
        }

        // 4. Destination account in SMS matches one of the user's known tracked accounts
        val sourceLast4 = accountLast4.filter(Char::isDigit).takeLast(4)
        DESTINATION_ACCOUNT_REGEX.findAll(text).forEach { match ->
            val destLast4 = match.groupValues[1].takeLast(4)
            if (destLast4.length >= 3 && destLast4 != sourceLast4 && cleanOwnedAccounts.any { it.endsWith(destLast4) || destLast4.endsWith(it) }) {
                return TransferClassificationResult(
                    kind = TransferKind.SELF_TRANSFER,
                    suggestedCategory = DebitCategory.SELF_TRANSFER.name,
                    reason = "Transfer to your tracked account XX$destLast4",
                    confidence = 0.95f,
                    matchedOwnAccountLast4 = destLast4
                )
            }
        }

        // 5. Counterparty matches user's own name or phone number
        if (party.isNotBlank() && isSelfIdentityMatch(party, text, userDisplayName, userPhoneDigits)) {
            return TransferClassificationResult(
                kind = TransferKind.SELF_TRANSFER,
                suggestedCategory = DebitCategory.SELF_TRANSFER.name,
                reason = "Recipient matches your own name or mobile number",
                confidence = 0.90f
            )
        }

        // 6. Paired Debit + Credit across two different owned accounts within 30 minutes
        val counterpart = findMatchingCounterpart(
            amount = amount,
            type = type,
            bankName = bankName,
            accountLast4 = sourceLast4,
            timestamp = timestamp,
            candidates = recentTransactions
        )
        if (counterpart != null) {
            val otherLabel = if (counterpart.accountNumberLast4.isNotBlank()) {
                "${counterpart.bankName} XX${counterpart.accountNumberLast4}"
            } else {
                counterpart.bankName
            }
            return TransferClassificationResult(
                kind = TransferKind.SELF_TRANSFER,
                suggestedCategory = DebitCategory.SELF_TRANSFER.name,
                reason = "Matched opposite entry in $otherLabel within 30 min",
                confidence = 0.93f,
                matchedCounterpartId = counterpart.id
            )
        }

        // Never override a verified merchant brand or non-GENERAL category with P2P heuristic
        val enriched = if (party.isNotBlank()) {
            MerchantEnrichmentEngine.enrich(party, text, bankName)
        } else null
        val isVerifiedMerchant = enriched?.isVerifiedBrand == true
        val hasSpecificCategory = currentCategory.isNotBlank() &&
            !currentCategory.equals(DebitCategory.GENERAL.name, ignoreCase = true) &&
            !currentCategory.equals("General", ignoreCase = true) &&
            !currentCategory.equals(DebitCategory.PEER_TRANSFER.name, ignoreCase = true)
        if (isVerifiedMerchant || hasSpecificCategory) {
            return TransferClassificationResult(kind = TransferKind.NONE)
        }

        // 7. Personal phone-number UPI handle (e.g. 9876543210@ybl)
        if (PHONE_VPA_REGEX.containsMatchIn(text) || PHONE_VPA_REGEX.containsMatchIn(party)) {
            return TransferClassificationResult(
                kind = TransferKind.PEER_TRANSFER,
                suggestedCategory = DebitCategory.PEER_TRANSFER.name,
                reason = "Personal mobile-linked UPI handle (P2P)",
                confidence = 0.85f
            )
        }

        // 8. Personal UPI VPA handle (excluding business/merchant VPAs)
        val vpaMatch = PERSONAL_VPA_REGEX.find(text) ?: PERSONAL_VPA_REGEX.find(party)
        if (vpaMatch != null) {
            val fullVpa = vpaMatch.value.lowercase()
            val isBusinessVpa = BUSINESS_VPA_HINTS.any { fullVpa.contains(it) }
            if (!isBusinessVpa) {
                return TransferClassificationResult(
                    kind = TransferKind.PEER_TRANSFER,
                    suggestedCategory = DebitCategory.PEER_TRANSFER.name,
                    reason = "Personal UPI transfer ($fullVpa)",
                    confidence = 0.78f
                )
            }
        }

        // 9. IMPS / NEFT / UPI remittance to a person-like name (no corporate/merchant suffixes)
        if (TRANSFER_CHANNEL_REGEX.containsMatchIn(text) && looksLikePersonName(party, bankName)) {
            return TransferClassificationResult(
                kind = TransferKind.PEER_TRANSFER,
                suggestedCategory = DebitCategory.PEER_TRANSFER.name,
                reason = "Transfer to individual ($party)",
                confidence = 0.72f
            )
        }

        return TransferClassificationResult(kind = TransferKind.NONE)
    }

    /**
     * Finds a matching opposite-direction transaction of the same amount on a different bank/account
     * within [SELF_TRANSFER_PAIR_WINDOW_MS].
     */
    fun findMatchingCounterpart(
        amount: Double,
        type: BankTxType,
        bankName: String,
        accountLast4: String,
        timestamp: Long,
        candidates: List<BankTransactionRecord>
    ): BankTransactionRecord? {
        if (amount <= 0.0 || candidates.isEmpty()) return null
        val targetType = if (type == BankTxType.DEBIT) "CREDIT" else "DEBIT"
        val cleanSourceAcc = accountLast4.filter(Char::isDigit).takeLast(4)

        return candidates.firstOrNull { candidate ->
            if (!candidate.type.equals(targetType, ignoreCase = true)) return@firstOrNull false
            if (candidate.status.equals("REJECTED", ignoreCase = true)) return@firstOrNull false
            if (abs(candidate.amount - amount) > 0.01) return@firstOrNull false
            if (abs(candidate.timestamp - timestamp) > SELF_TRANSFER_PAIR_WINDOW_MS) return@firstOrNull false

            val candAcc = candidate.accountNumberLast4.filter(Char::isDigit).takeLast(4)
            val differentAccountNumber = cleanSourceAcc.isNotBlank() && candAcc.isNotBlank() && cleanSourceAcc != candAcc
            val differentBank = bankName.isNotBlank() && candidate.bankName.isNotBlank() &&
                !bankName.equals(candidate.bankName, ignoreCase = true)

            differentAccountNumber || differentBank
        }
    }

    internal fun looksLikePersonName(rawParty: String, bankName: String): Boolean {
        val cleaned = rawParty.trim()
        if (cleaned.length < 3 || cleaned.length > 35) return false
        if (cleaned.equals(bankName, ignoreCase = true)) return false
        if (!PERSON_NAME_REGEX.matches(cleaned)) return false
        val tokens = cleaned.lowercase().split(Regex("""[\s.]+""")).filter { it.isNotBlank() }
        if (tokens.size !in 1..3) return false
        if (tokens.any { it in CORPORATE_SUFFIX_TOKENS }) return false
        if (tokens.any { it.length == 1 } && tokens.size == 1) return false
        val genericWords = setOf(
            "upi", "imps", "neft", "rtgs", "atm", "pos", "transfer", "payment", "debit",
            "credit", "account", "bank", "cash", "expense", "income", "refund", "cashback",
            "salary", "unknown", "self", "wallet", "merchant", "general", "bill"
        )
        if (tokens.any { it in genericWords }) return false
        return tokens.size >= 2 || tokens.first().length >= 4
    }

    private fun isSelfIdentityMatch(
        party: String,
        rawText: String,
        userDisplayName: String,
        userPhoneDigits: String
    ): Boolean {
        val phone10 = userPhoneDigits.filter(Char::isDigit).takeLast(10)
        if (phone10.length == 10) {
            val partyDigits = party.filter(Char::isDigit)
            if (partyDigits.contains(phone10)) return true
            if (Regex("""\b(?:91)?$phone10@[a-zA-Z]{2,}\b""").containsMatchIn(rawText)) return true
        }
        val cleanName = userDisplayName.trim().lowercase()
        val nameTokens = cleanName.split(Regex("""\s+""")).filter { it.length >= 3 }
        if (cleanName.length >= 5 && nameTokens.size >= 2) {
            val lowerParty = party.lowercase()
            if (lowerParty == cleanName || nameTokens.all { lowerParty.contains(it) }) {
                return true
            }
        }
        return false
    }
}
