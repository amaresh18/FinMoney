package com.example.ui.analytics

import com.example.data.bank.BankTxType
import com.example.data.bank.TransferClassifier
import com.example.data.bank.TransferKind
import com.example.data.model.BankBalanceItem
import com.example.data.model.BankTransactionRecord
import com.example.data.model.CustomDateRange
import com.example.data.model.DebitCategory
import com.example.data.model.DebitItem
import com.example.data.model.IncomeSource
import com.example.data.model.getDisplayTitle
import com.example.data.model.isActualCreditCardTransaction
import com.example.data.model.isCreditCardRecord
import java.util.Calendar
import java.util.Locale

enum class PaymentInstrumentKind(val label: String) {
    CREDIT_CARD("Credit Card"),
    DEBIT_CARD("Debit Card")
}

enum class CardNetwork(val label: String) {
    VISA("VISA"),
    MASTERCARD("Mastercard"),
    RUPAY("RuPay"),
    AMEX("AMEX"),
    UNKNOWN("")
}

enum class TransactionInstrumentType(val label: String, val shortLabel: String) {
    BANK_ACCOUNT("Bank Account", "Account"),
    CREDIT_CARD("Credit Card", "Credit Card"),
    DEBIT_CARD("Debit Card", "Debit Card"),
    PEER_TRANSFER("Peer to Peer", "P2P")
}

data class ResolvedTransactionInstrument(
    val type: TransactionInstrumentType,
    val name: String,
    val last4: String = "",
    val isExplicitOverride: Boolean = false
) {
    val displayLabel: String
        get() = buildString {
            when (type) {
                TransactionInstrumentType.PEER_TRANSFER -> {
                    append("P2P")
                    if (name.isNotBlank()) append(" · ").append(name)
                }
                TransactionInstrumentType.CREDIT_CARD -> {
                    append(name.ifBlank { "Credit Card" })
                    if (last4.isNotBlank()) append(" ••").append(last4) else append(" CC")
                }
                TransactionInstrumentType.DEBIT_CARD -> {
                    append(name.ifBlank { "Debit Card" })
                    if (last4.isNotBlank()) append(" ••").append(last4) else append(" DC")
                }
                TransactionInstrumentType.BANK_ACCOUNT -> {
                    append(name.ifBlank { "Bank" })
                    if (last4.isNotBlank()) append(" ••").append(last4)
                }
            }
        }
}

data class InstrumentTxItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val amount: Double,
    val isCredit: Boolean,
    val timestamp: Long,
    val statusLabel: String,
    val bankTxId: Long? = null,
    val debitId: Long? = null,
    val incomeId: String? = null,
    val instrumentType: TransactionInstrumentType = TransactionInstrumentType.BANK_ACCOUNT,
    val instrumentName: String = "",
    val instrumentLast4: String = ""
)

data class DetectedCardSummary(
    val key: String,
    val issuerBank: String,
    val last4: String,
    val kind: PaymentInstrumentKind,
    val cardNetwork: CardNetwork = CardNetwork.UNKNOWN,
    val totalSpent: Double,
    val creditRefundAmount: Double,
    val txCount: Int,
    val topMerchants: List<String>,
    val transactions: List<InstrumentTxItem>,
    val startingBalance: Double = 0.0,
    val endingBalance: Double = 0.0,
    val isStartingBalanceManual: Boolean = false
)

data class DetectedBankAccountSummary(
    val key: String,
    val bankName: String,
    val last4: String,
    val totalDebits: Double,
    val totalCredits: Double,
    val latestBalance: Double?,
    val selfTransferVolume: Double,
    val txCount: Int,
    val transactions: List<InstrumentTxItem>,
    val startingBalance: Double = 0.0,
    val endingBalance: Double = 0.0,
    val isStartingBalanceInferred: Boolean = false,
    val isStartingBalanceManual: Boolean = false,
    val reconciliationDiff: Double? = null
)

data class DetectedP2pPersonSummary(
    val key: String,
    val displayName: String,
    val upiHandle: String,
    val totalSent: Double,
    val totalReceived: Double,
    val netFlow: Double,
    val txCount: Int,
    val lastTimestamp: Long,
    val transactions: List<InstrumentTxItem>,
    val startingBalance: Double = 0.0,
    val endingBalance: Double = 0.0,
    val isStartingBalanceManual: Boolean = false
)

data class AnalyticsAccountsAndP2pOverview(
    val bankAccounts: List<DetectedBankAccountSummary> = emptyList(),
    val cards: List<DetectedCardSummary> = emptyList(),
    val p2pTransfers: List<DetectedP2pPersonSummary> = emptyList(),
    val totalP2pSent: Double = 0.0,
    val totalP2pReceived: Double = 0.0,
    val totalCardSpend: Double = 0.0,
    val totalAccountCredits: Double = 0.0,
    val totalAccountDebits: Double = 0.0
)

/**
 * Intelligently discovers and organizes all Cards (Credit & Debit), Bank Accounts,
 * and Peer-to-Peer (P2P) transfers from bank/SMS/UPI notifications, manual expenses,
 * income credits, and reconciliation bank balances — without double-counting items
 * approved from bank alerts into expenses or income.
 */
object AnalyticsAccountIntelligenceEngine {

    const val MANUAL_START_MARKER = "MANUAL_START"
    const val PREFIX_CREDIT_CARD = "CC:"
    const val PREFIX_DEBIT_CARD = "DC:"
    const val PREFIX_P2P = "P2P:"

    fun isPrefixedNonBankBalance(bankName: String): Boolean {
        val trimmed = bankName.trim()
        return trimmed.startsWith(PREFIX_CREDIT_CARD, ignoreCase = true) ||
            trimmed.startsWith(PREFIX_DEBIT_CARD, ignoreCase = true) ||
            trimmed.startsWith(PREFIX_P2P, ignoreCase = true)
    }

    fun balanceStorageName(type: TransactionInstrumentType, name: String): String = when (type) {
        TransactionInstrumentType.CREDIT_CARD -> "$PREFIX_CREDIT_CARD${name.trim()}"
        TransactionInstrumentType.DEBIT_CARD -> "$PREFIX_DEBIT_CARD${name.trim()}"
        TransactionInstrumentType.PEER_TRANSFER -> "$PREFIX_P2P${name.trim()}"
        TransactionInstrumentType.BANK_ACCOUNT -> name.trim()
    }

    fun balanceStorageId(type: TransactionInstrumentType, entityKey: String, name: String, last4: String): String = when (type) {
        TransactionInstrumentType.CREDIT_CARD -> "card:credit:$entityKey"
        TransactionInstrumentType.DEBIT_CARD -> "card:debit:$entityKey"
        TransactionInstrumentType.PEER_TRANSFER -> "p2p:$entityKey"
        TransactionInstrumentType.BANK_ACCOUNT -> {
            val l4 = last4.filter(Char::isDigit).takeLast(4)
            "bank:${name.trim().lowercase(Locale.US)}:$l4"
        }
    }

    private val INSTRUMENT_TAG_REGEX = Regex(
        """\[inst:(BANK_ACCOUNT|CREDIT_CARD|DEBIT_CARD|PEER_TRANSFER)\|([^|\]]*)\|([^|\]]*)]""",
        RegexOption.IGNORE_CASE
    )
    private val CARD_OR_ACCOUNT_LAST4_REGEX = Regex(
        """(?i)(?:card|cc|dc|a/?c|acct|account|ending(?:\s+(?:in|with))?|no\.?|num\.?|number|xx+|\*+|•{2,}|\.{2,})\s*[-:#]*\s*(?:xx+|\*+|x+|•+|\.+)*\d*?(\d{4})\b"""
    )
    private val GENERIC_MASKED_LAST4_REGEX = Regex(
        """(?i)(?:xx+|\*{2,}|x{2,}|•{2,}|\.{2,})[- ]?\d*?(\d{4})\b"""
    )
    private val MASKED_LAST3_REGEX = Regex(
        """(?i)(?:a/?c|acct|account)\s*(?:no\.?|ending(?:\s+(?:in|with))?)?\s*[-:#]*\s*(?:xx+|\*+|x+)(\d{3})\b"""
    )
    private val DISCLAIMER_TAIL_REGEX = Regex(
        """(?is)(?:not\s+you\?|if\s+not\s+done|if\s+not\s+authorized|if\s+not\s+made|to\s+block|call\s+to\s+block|block\s+(?:your\s+)?(?:card|debit\s+card|credit\s+card|upi)|report\s+fraud|dispute\s+this|sms\s+block|send\s+sms|never\s+share).*$"""
    )
    private val CREDIT_CARD_BILL_CUE_REGEX = Regex(
        """(?i)\b(?:credit\s*card\s*bill|cc\s*bill|payment\s+towards\s+(?:your\s+)?(?:credit\s+)?card|card\s+bill\s+payment|autopay\s+towards\s+card|credit\s*card\s*payment)\b"""
    )
    private val CREDIT_CARD_CUE_REGEX = Regex(
        """(?i)\b(?:credit\s*card|cc\s*(?:xx|\*+|no\.?|\d{4})|amex|diners|mastercard\s+credit|visa\s+credit|rupay\s+credit)\b"""
    )
    private val DEBIT_CARD_CUE_REGEX = Regex(
        """(?i)\b(?:debit\s*card\s*(?:xx|\*+|x+|ending|no\.?|\d{4})?\s*(?:used|spent|charged|swiped|debited|txn|purchase|at)|spent\s+on\s+(?:your\s+)?debit\s*card|dc\s*(?:xx|\*+|no\.?|\d{4})\s*(?:used|spent|charged|swiped|debited|at)|atm\s*(?:card|withdrawal|w/d|wdl|cash)|pos\s*(?:purchase|debit|txn)|swiped\s+(?:your\s+)?(?:debit\s+)?card)\b"""
    )
    private val ACCOUNT_RAIL_CUE_REGEX = Regex(
        """(?i)\b(?:upi|imps|neft|rtgs|nach|ecs|salary|autopay|mandate|credited\s+to|debited\s+from|withdrawn\s+from|(?:sent|paid|transferred|deducted)\b[^.]{0,40}\bfrom\s+(?:your\s+)?(?:[a-z]+\s+){0,2}(?:a/?c|acct|account|savings|current)|(?:a/?c|acct|account)\s*(?:no\.?|num\.?|ending|xx+|\*+|x+|-|\d{3,4}))\b"""
    )
    private val REPEATED_SENDER_TITLE_REGEX = Regex(
        """^\s*([^:]{2,40}?)\s*:\s*([^:]{2,40}?)\s*$"""
    )
    private val YOU_PREFIX_PEER_REGEX = Regex(
        """(?i)^\s*(?:you(?:\s+paid|\s+sent|\s+transferred|\s+received(?:\s+from)?)?|paid\s+to|sent\s+to|transfer(?:red)?\s+to|received\s+from)\s+(.+)$"""
    )
    private val PEER_TEXT_CUE_REGEX = Regex(
        """(?i)\b(?:you\s+paid\s+[a-z][a-z0-9.\s]{1,34}|you\s+sent\s+[a-z][a-z0-9.\s]{1,34}|paid\s+you|sent\s+you|requested\s+you|you\s+received\s+(?:rs\.?|inr|₹)?[\d,.]+\s+from)\b"""
    )
    private val VPA_REGEX = Regex(
        """(?i)\b([a-z0-9.\-_]{2,}@[a-z]{2,})\b"""
    )
    private val APPROVED_FROM_BANK_REGEX = Regex(
        """(?i)approved\s+from\s+([a-z0-9 &._:\-]+?)(?:\s+alert|\s*\.|\s+ref:|\s+banktx:|$)"""
    )
    private val BANK_TX_TOKEN_REGEX = Regex(
        """(?i)banktx:([A-Za-z0-9_\-]+)"""
    )
    private val GENERIC_WALLET_OR_APP_TITLES = setOf(
        "phonepe", "gpay", "google pay", "paytm", "cred", "bhim", "bhim upi",
        "amazon pay", "upi", "bank", "bank account", "account", "alert", "sms",
        "unknown", "navi", "super.money", "supermoney", "fampay",
        "peer", "peer transfer", "p2p", "p2p transfer",
        "airtel", "jio", "vi", "vodafone", "idea", "bsnl", "mtnl"
    )
    private val GENERIC_WALLET_PREFIXES = listOf(
        "cred ", "phonepe ", "gpay ", "google pay ", "paytm ", "bhim ",
        "amazon pay ", "navi ", "supermoney ", "super.money "
    )
    private val NON_RETAIL_ACCOUNT_NAMES = setOf(
        "nps account", "epf account", "ppf account"
    )
    private val NPS_CUE_REGEX = Regex(
        """(?i)\b(?:nps(?:\s+trust|\s+account|\s+a/?c)?|pran|pfrda|protean[\s\-_]*cra|nsdl[\s\-_]*cra|cams[\s\-_]*cra|kfintech)\b"""
    )
    private val EPF_CUE_REGEX = Regex("""(?i)\b(?:epfo|epf(?:\s+account|\s+a/?c)?)\b""")
    private val PPF_CUE_REGEX = Regex("""(?i)\bppf(?:\s+account|\s+a/?c)?\b""")
    private val AIRTEL_PAYMENTS_REGEX = Regex("""(?i)(?:airtel\s+payments|airtel\s+money|\bairpb\b|\bairp\b)""")
    private val PAYTM_PAYMENTS_REGEX = Regex("""(?i)(?:paytm\s+payments|paytm\s+bank|\bppbl\b|\bpytmb\b)""")
    private val KNOWN_BANK_KEYWORDS = listOf(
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
    )
    private val KNOWN_MERCHANT_HINTS = listOf(
        "swiggy", "zomato", "amazon", "flipkart", "uber", "ola", "rapido",
        "blinkit", "zepto", "instamart", "netflix", "hotstar", "spotify",
        "bescom", "airtel", "jio", "dmart", "hpcl", "bpcl", "iocl", "apollo",
        "sugar cane", "supermarket", "restaurant", "cafe", "bakery", "hotel",
        "pharmacy", "hospital", "clinic", "kirana", "store", "mart", "petrol",
        "diesel", "fuel", "telecom", "broadband", "internet", "electricity",
        "myntra", "ajio", "meesho", "nykaa", "bigbasket", "irctc", "indigo",
        "makemytrip", "bookmyshow", "groww", "zerodha", "insurance", "loan", "emi"
    )

    private data class BankAccBuilder(
        val bankName: String,
        val last4: String,
        var totalDebits: Double = 0.0,
        var totalCredits: Double = 0.0,
        var latestBalance: Double? = null,
        var latestBalanceTimestamp: Long = Long.MIN_VALUE,
        var manualStartingBalance: Double? = null,
        var manualStartTimestamp: Long = Long.MIN_VALUE,
        var selfTransferVolume: Double = 0.0,
        val transactions: MutableList<InstrumentTxItem> = mutableListOf()
    )

    private data class CardBuilder(
        val issuerBank: String,
        val last4: String,
        val kind: PaymentInstrumentKind,
        var cardNetwork: CardNetwork = CardNetwork.UNKNOWN,
        var totalSpent: Double = 0.0,
        var creditRefundAmount: Double = 0.0,
        val merchantTotals: MutableMap<String, Double> = mutableMapOf(),
        val transactions: MutableList<InstrumentTxItem> = mutableListOf()
    )

    private data class P2pBuilder(
        var displayName: String,
        var upiHandle: String,
        var totalSent: Double = 0.0,
        var totalReceived: Double = 0.0,
        var lastTimestamp: Long = 0L,
        val transactions: MutableList<InstrumentTxItem> = mutableListOf()
    )

    fun hiddenEntityKey(
        type: TransactionInstrumentType,
        name: String,
        last4: String = ""
    ): String {
        val normName = if (type == TransactionInstrumentType.PEER_TRANSFER) {
            cleanP2pDisplayName(name).ifBlank { name.trim() }.lowercase(Locale.US)
        } else {
            normalizeBankName(name).ifBlank { name.trim() }.lowercase(Locale.US)
        }
        val cleanLast4 = if (type == TransactionInstrumentType.PEER_TRANSFER) {
            ""
        } else {
            extractLast4Digits(last4)
        }
        return "${type.name}|$normName|${cleanLast4.ifBlank { "unnumbered" }}"
    }

    fun isCreditBankTransaction(tx: BankTransactionRecord): Boolean {
        val normType = tx.type.trim().uppercase(Locale.US)
        val lower = tx.originalText.lowercase(Locale.US)
        val hasExplicitCreditText = lower.contains("has been credited") ||
            lower.contains("credited to your") ||
            lower.contains("credited to a/c") ||
            lower.contains("credited to account") ||
            lower.contains("refund credited") ||
            lower.contains("cashback credited") ||
            lower.contains("received from")
        val hasExplicitDebitText = lower.contains("has been debited") ||
            lower.contains("debited from your") ||
            lower.contains("debited from a/c") ||
            lower.contains("debited by") ||
            lower.contains("charged to")
        return when {
            normType == "CREDIT" || normType == "CR" || normType == "INCOME" ||
                normType == "REFUND" || normType == "CASHBACK" || normType == "DEPOSIT" -> true
            hasExplicitCreditText && !hasExplicitDebitText -> true
            normType == "DEBIT" || normType == "DR" -> false
            else -> hasExplicitCreditText || lower.contains("salary")
        }
    }

    fun analyze(
        bankTransactions: List<BankTransactionRecord>,
        periodDebits: List<DebitItem>,
        incomeSources: List<IncomeSource> = emptyList(),
        bankBalances: List<BankBalanceItem> = emptyList(),
        month: Int,
        year: Int,
        customDateRange: CustomDateRange? = null,
        selectedDay: Int? = null,
        selectedStartDay: Int? = null,
        selectedEndDay: Int? = null,
        userDisplayName: String = "",
        userPhoneDigits: String = "",
        includeAllPeriods: Boolean = false,
        excludedInstrumentKeys: Set<String> = emptySet()
    ): AnalyticsAccountsAndP2pOverview {
        val cleanAllBankTxs = bankTransactions.filter { tx ->
            !tx.status.equals("REJECTED", ignoreCase = true) &&
                !tx.isDuplicate &&
                !tx.isIncorrect &&
                tx.amount > 0.0
        }

        val bankOnlyBalances = bankBalances.filter { !isPrefixedNonBankBalance(it.bankName) }
        val manualCardStarts = mutableMapOf<String, Double>()
        val manualP2pStarts = mutableMapOf<String, Double>()
        val manualP2pStartsByName = mutableMapOf<String, Double>()
        for (bal in bankBalances) {
            val rawName = bal.bankName.trim()
            val hasManualFlag = bal.notes.contains(MANUAL_START_MARKER, ignoreCase = true) || bal.startingBalance != 0.0
            if (!hasManualFlag) continue
            when {
                rawName.startsWith(PREFIX_CREDIT_CARD, ignoreCase = true) -> {
                    val issuer = normalizeBankName(rawName.substring(PREFIX_CREDIT_CARD.length)).ifBlank { "Credit Card" }
                    val l4 = extractLast4Digits(bal.accountNumberLast4)
                    val k = cardKey(issuer, l4, PaymentInstrumentKind.CREDIT_CARD)
                    manualCardStarts[k] = bal.startingBalance
                }
                rawName.startsWith(PREFIX_DEBIT_CARD, ignoreCase = true) -> {
                    val issuer = normalizeBankName(rawName.substring(PREFIX_DEBIT_CARD.length)).ifBlank { "Debit Card" }
                    val l4 = extractLast4Digits(bal.accountNumberLast4)
                    val k = cardKey(issuer, l4, PaymentInstrumentKind.DEBIT_CARD)
                    manualCardStarts[k] = bal.startingBalance
                }
                rawName.startsWith(PREFIX_P2P, ignoreCase = true) -> {
                    val peerName = cleanP2pDisplayName(rawName.substring(PREFIX_P2P.length)).ifBlank { rawName.substring(PREFIX_P2P.length).trim() }
                    val normId = bal.id.removePrefix("p2p:").trim().lowercase(Locale.US)
                    if (normId.isNotBlank() && bal.id.startsWith("p2p:")) {
                        manualP2pStarts[normId] = bal.startingBalance
                    }
                    if (peerName.isNotBlank()) {
                        manualP2pStartsByName[peerName.lowercase(Locale.US)] = bal.startingBalance
                    }
                }
            }
        }

        val ownedAccountLast4s = (cleanAllBankTxs.mapNotNull {
            it.accountNumberLast4.filter(Char::isDigit).takeLast(4).takeIf { d -> d.length >= 3 }
        } + bankOnlyBalances.mapNotNull {
            it.accountNumberLast4.filter(Char::isDigit).takeLast(4).takeIf { d -> d.length >= 3 }
        }).toSet()

        val periodBankTxs = if (includeAllPeriods) {
            cleanAllBankTxs
        } else {
            cleanAllBankTxs.filter { tx ->
                matchesPeriodTimestamp(
                    timestamp = tx.timestamp,
                    month = month,
                    year = year,
                    customDateRange = customDateRange,
                    selectedDay = selectedDay,
                    selectedStartDay = selectedStartDay,
                    selectedEndDay = selectedEndDay
                )
            }
        }

        val filteredDebits = if (includeAllPeriods) {
            periodDebits
        } else {
            periodDebits.filter { debit ->
                matchesDebitPeriod(
                    debit = debit,
                    month = month,
                    year = year,
                    customDateRange = customDateRange,
                    selectedDay = selectedDay,
                    selectedStartDay = selectedStartDay,
                    selectedEndDay = selectedEndDay
                )
            }
        }

        // Index Debits & IncomeSources by bankTx:<id/cloudId> so approved alerts aren't double-counted
        val debitByToken = mutableMapOf<String, DebitItem>()
        for (debit in filteredDebits) {
            extractBankTxToken(debit.notes)?.let { token ->
                debitByToken.putIfAbsent(token, debit)
            }
        }
        val incomeByToken = mutableMapOf<String, IncomeSource>()
        for (src in incomeSources) {
            val token = extractBankTxToken(src.id) ?: extractBankTxToken(src.instrumentTag.orEmpty())
            token?.let {
                incomeByToken.putIfAbsent(it, src)
            }
        }

        val bankAccounts = linkedMapOf<String, BankAccBuilder>()
        val cards = linkedMapOf<String, CardBuilder>()
        val p2pPeers = linkedMapOf<String, P2pBuilder>()

        val verifiedPaymentsBanks = mutableSetOf<String>()
        for (tx in cleanAllBankTxs) {
            val resolvedLower = resolveBankName(tx.bankName, tx.originalText, tx.merchant).lowercase(Locale.US)
            if (resolvedLower == "airtel payments bank" || resolvedLower == "paytm payments bank") {
                verifiedPaymentsBanks.add(resolvedLower)
            }
        }
        val activeBankOnlyBalances = bankOnlyBalances.filter { bal ->
            val normBank = normalizeBankName(bal.bankName)
            if (normBank.isBlank()) return@filter false
            val lowerBank = normBank.lowercase(Locale.US)
            val hasManualStart = bal.notes.contains(MANUAL_START_MARKER, ignoreCase = true) || bal.startingBalance != 0.0
            !((lowerBank == "airtel payments bank" || lowerBank == "paytm payments bank") &&
                !hasManualStart &&
                lowerBank !in verifiedPaymentsBanks)
        }

        // Seed Bank Accounts from MonthlyReconciliation balances first so configured accounts always appear
        for (bal in activeBankOnlyBalances) {
            val normBank = normalizeBankName(bal.bankName)
            if (normBank.isBlank()) continue
            val last4 = extractLast4Digits(bal.accountNumberLast4)
            val key = accountKey(normBank, last4)
            val b = bankAccounts.getOrPut(key) { BankAccBuilder(bankName = normBank, last4 = last4) }
            val hasManualStart = bal.notes.contains(MANUAL_START_MARKER, ignoreCase = true) || bal.startingBalance != 0.0
            if (hasManualStart && bal.lastUpdatedTimestamp >= b.manualStartTimestamp) {
                b.manualStartingBalance = bal.startingBalance
                b.manualStartTimestamp = bal.lastUpdatedTimestamp
            }
            val bestBal = when {
                bal.availableBalance > 0.0 -> bal.availableBalance
                bal.endingBalance > 0.0 -> bal.endingBalance
                else -> null
            }
            if (bestBal != null && bal.lastUpdatedTimestamp >= b.latestBalanceTimestamp) {
                b.latestBalance = bestBal
                b.latestBalanceTimestamp = bal.lastUpdatedTimestamp
            }
        }

        // Seed historical known cards/bank accounts from non-period alerts at ₹0 so "all available" cards & accounts
        // are recognized even in quiet months, then aggregate period volumes cleanly below.
        val knownSingleLast4ByBank = mutableMapOf<String, MutableSet<String>>()
        for (tx in cleanAllBankTxs) {
            val resolved = resolveBankName(tx.bankName, tx.originalText, tx.merchant)
            val l4 = extractLast4(tx.accountNumberLast4, tx.originalText)
            val isPeerSeed = isRepeatedPersonSenderTitle(tx.bankName) ||
                tx.category.equals(DebitCategory.PEER_TRANSFER.name, ignoreCase = true) ||
                tx.classification.equals("Peer Transfer", ignoreCase = true)
            if (!isPeerSeed && resolved.isNotBlank() && isKnownBankIssuer(resolved) && l4.isNotBlank() &&
                detectCardKind(tx, null, tx.category, tx.type.equals("CREDIT", true), isPeer = false) == null
            ) {
                knownSingleLast4ByBank.getOrPut(resolved.lowercase(Locale.US)) { mutableSetOf() }.add(l4)
            }
        }
        for (bal in activeBankOnlyBalances) {
            val bank = normalizeBankName(bal.bankName)
            val l4 = extractLast4Digits(bal.accountNumberLast4)
            if (bank.isNotBlank() && !isGenericBankName(bank) && l4.isNotBlank()) {
                knownSingleLast4ByBank.getOrPut(bank.lowercase(Locale.US)) { mutableSetOf() }.add(l4)
            }
        }

        val coveredTokens = mutableSetOf<String>()

        // 1. Process all BankTransactionRecord items in the selected period
        for (tx in periodBankTxs.sortedByDescending { it.timestamp }) {
            val tokenId = tx.id.toString().lowercase(Locale.US)
            val tokenCloud = tx.cloudId.trim().lowercase(Locale.US).takeIf { it.isNotBlank() }
            coveredTokens.add(tokenId)
            if (tokenCloud != null) coveredTokens.add(tokenCloud)

            val linkedDebit = debitByToken[tokenId] ?: tokenCloud?.let { debitByToken[it] }
            val linkedIncome = incomeByToken[tokenId] ?: tokenCloud?.let { incomeByToken[it] }

            val isCredit = tx.type.equals("CREDIT", ignoreCase = true)
            val effectiveCategory = linkedDebit?.category?.takeIf { it.isNotBlank() }
                ?: linkedIncome?.category?.takeIf { it.isNotBlank() }
                ?: tx.category
            val effectiveMerchant = (linkedDebit?.getDisplayTitle()?.takeIf { it.isNotBlank() }
                ?: linkedIncome?.title?.takeIf { it.isNotBlank() }
                ?: tx.merchant.ifBlank { tx.bankName }).trim()

            val last4 = extractLast4(
                tx.accountNumberLast4,
                tx.originalText,
                linkedDebit?.notes.orEmpty(),
                linkedDebit?.title.orEmpty(),
                linkedIncome?.name.orEmpty(),
                linkedIncome?.title.orEmpty()
            )
            val normBank = resolveBankName(
                tx.bankName,
                tx.originalText,
                tx.merchant,
                linkedDebit?.notes.orEmpty(),
                linkedIncome?.name.orEmpty(),
                linkedIncome?.title.orEmpty()
            ).ifBlank { "Bank Account" }

            val isBankKnownReal = isKnownBankIssuer(normBank)
            val isFakePersonBank = !isBankKnownReal && (
                isRepeatedPersonSenderTitle(tx.bankName) ||
                    isRepeatedPersonSenderTitle(normBank) ||
                    normBank.contains(':')
                )

            val explicitOverride = parseInstrumentTag(linkedDebit?.notes)
                ?: parseInstrumentTag(linkedIncome?.instrumentTag)
                ?: parseInstrumentTag(tx.originalText)
            val statusLabel = when {
                tx.isConfirmed || tx.status.equals("APPROVED", ignoreCase = true) -> "Approved"
                else -> "Pending"
            }

            if (explicitOverride != null) {
                val overrideName = explicitOverride.name.trim().ifBlank {
                    when (explicitOverride.type) {
                        TransactionInstrumentType.BANK_ACCOUNT -> if (!isFakePersonBank) normBank else "Bank Account"
                        TransactionInstrumentType.CREDIT_CARD -> if (!isFakePersonBank) normBank else "Credit Card"
                        TransactionInstrumentType.DEBIT_CARD -> if (!isFakePersonBank) normBank else "Debit Card"
                        TransactionInstrumentType.PEER_TRANSFER -> cleanP2pDisplayName(effectiveMerchant).ifBlank { "Peer Transfer" }
                    }
                }
                val overrideLast4 = if (explicitOverride.type == TransactionInstrumentType.PEER_TRANSFER) {
                    ""
                } else {
                    extractLast4Digits(explicitOverride.last4).ifBlank { last4 }
                }
                when (explicitOverride.type) {
                    TransactionInstrumentType.CREDIT_CARD, TransactionInstrumentType.DEBIT_CARD -> {
                        val cKind = if (explicitOverride.type == TransactionInstrumentType.CREDIT_CARD) {
                            PaymentInstrumentKind.CREDIT_CARD
                        } else {
                            PaymentInstrumentKind.DEBIT_CARD
                        }
                        val issuer = normalizeBankName(overrideName).ifBlank { cKind.label }
                        val cKey = "${cKind.name}|${issuer.lowercase(Locale.US)}|${overrideLast4.ifBlank { "unnumbered" }}"
                        val detectedNet = detectCardNetwork(issuer, tx.originalText, linkedDebit?.notes.orEmpty(), linkedDebit?.title.orEmpty())
                        val card = cards.getOrPut(cKey) {
                            CardBuilder(issuerBank = issuer, last4 = overrideLast4, kind = cKind, cardNetwork = detectedNet)
                        }
                        if (card.cardNetwork == CardNetwork.UNKNOWN && detectedNet != CardNetwork.UNKNOWN) {
                            card.cardNetwork = detectedNet
                        }
                        if (isCredit) {
                            card.creditRefundAmount += tx.amount
                        } else {
                            card.totalSpent += tx.amount
                            if (effectiveMerchant.isNotBlank()) {
                                card.merchantTotals[effectiveMerchant] = (card.merchantTotals[effectiveMerchant] ?: 0.0) + tx.amount
                            }
                        }
                        card.transactions.add(
                            InstrumentTxItem(
                                id = "tx_card_${tx.id}",
                                title = effectiveMerchant.ifBlank { cKind.label },
                                subtitle = formatSubtitle(issuer, overrideLast4, effectiveCategory, isCard = true),
                                amount = tx.amount,
                                isCredit = isCredit,
                                timestamp = tx.timestamp,
                                statusLabel = statusLabel,
                                bankTxId = tx.id,
                                debitId = linkedDebit?.id,
                                incomeId = linkedIncome?.id,
                                instrumentType = explicitOverride.type,
                                instrumentName = issuer,
                                instrumentLast4 = overrideLast4
                            )
                        )
                    }
                    TransactionInstrumentType.BANK_ACCOUNT -> {
                        val bName = normalizeBankName(overrideName).ifBlank { "Bank Account" }
                        val bKey = accountKey(bName, overrideLast4)
                        val acc = bankAccounts.getOrPut(bKey) {
                            BankAccBuilder(bankName = bName, last4 = overrideLast4)
                        }
                        if (effectiveCategory.equals(DebitCategory.SELF_TRANSFER.name, ignoreCase = true)) {
                            acc.selfTransferVolume += tx.amount
                        }
                        if (isCredit) acc.totalCredits += tx.amount else acc.totalDebits += tx.amount
                        if (tx.availableBalance > 0.0 && tx.timestamp >= acc.latestBalanceTimestamp) {
                            acc.latestBalance = tx.availableBalance
                            acc.latestBalanceTimestamp = tx.timestamp
                        }
                        acc.transactions.add(
                            InstrumentTxItem(
                                id = "tx_bank_${tx.id}",
                                title = effectiveMerchant.ifBlank { if (isCredit) "Credit" else "Debit" },
                                subtitle = formatSubtitle(bName, overrideLast4, effectiveCategory, isCard = false),
                                amount = tx.amount,
                                isCredit = isCredit,
                                timestamp = tx.timestamp,
                                statusLabel = statusLabel,
                                bankTxId = tx.id,
                                debitId = linkedDebit?.id,
                                incomeId = linkedIncome?.id,
                                instrumentType = TransactionInstrumentType.BANK_ACCOUNT,
                                instrumentName = bName,
                                instrumentLast4 = overrideLast4
                            )
                        )
                    }
                    TransactionInstrumentType.PEER_TRANSFER -> {
                        val peerLabel = cleanP2pDisplayName(overrideName).ifBlank { overrideName }
                        val (_, vpaHandle) = extractP2pCounterparty(peerLabel, tx.originalText, peerLabel)
                        val pKey = p2pLookupKey(p2pPeers, peerLabel, vpaHandle)
                        val peer = p2pPeers.getOrPut(pKey) {
                            P2pBuilder(displayName = peerLabel, upiHandle = vpaHandle)
                        }
                        if (vpaHandle.isNotBlank() && peer.upiHandle.isBlank()) peer.upiHandle = vpaHandle
                        if (isCredit) peer.totalReceived += tx.amount else peer.totalSent += tx.amount
                        if (tx.timestamp > peer.lastTimestamp) peer.lastTimestamp = tx.timestamp
                        peer.transactions.add(
                            InstrumentTxItem(
                                id = "tx_p2p_${tx.id}",
                                title = if (effectiveMerchant.isNotBlank() && !effectiveMerchant.equals(peerLabel, true)) effectiveMerchant else peerLabel,
                                subtitle = vpaHandle.ifBlank { "P2P Transfer" },
                                amount = tx.amount,
                                isCredit = isCredit,
                                timestamp = tx.timestamp,
                                statusLabel = statusLabel,
                                bankTxId = tx.id,
                                debitId = linkedDebit?.id,
                                incomeId = linkedIncome?.id,
                                instrumentType = TransactionInstrumentType.PEER_TRANSFER,
                                instrumentName = peerLabel,
                                instrumentLast4 = ""
                            )
                        )
                    }
                }
                continue
            }

            // Detect P2P FIRST so peer transfers never get misclassified as Debit Cards or fake Bank Accounts
            val isP2p = isTransactionP2p(
                tx = tx,
                effectiveCategory = effectiveCategory,
                effectiveMerchant = effectiveMerchant,
                ownedAccountLast4s = ownedAccountLast4s,
                userDisplayName = userDisplayName,
                userPhoneDigits = userPhoneDigits,
                recentTxs = cleanAllBankTxs
            )
            val cardKind = detectCardKind(tx, linkedDebit, effectiveCategory, isCredit, isPeer = isP2p || isFakePersonBank)

            // Strictly mutually exclusive Card vs Bank Account attribution:
            // Genuine card transactions go ONLY under Cards; account/UPI/NEFT/IMPS/credit
            // entries go ONLY under Accounts so the same entry never duplicates across both tabs.
            // Unnumbered fake person senders ("Pradheep Adars: Pradheep Adars") go ONLY to P2P.
            if (cardKind != null) {
                val cKey = "${cardKind.name}|${normBank.lowercase(Locale.US)}|${last4.ifBlank { "unnumbered" }}"
                val detectedNet = detectCardNetwork(normBank, tx.originalText, linkedDebit?.notes.orEmpty(), linkedDebit?.title.orEmpty())
                val card = cards.getOrPut(cKey) {
                    CardBuilder(issuerBank = normBank, last4 = last4, kind = cardKind, cardNetwork = detectedNet)
                }
                if (card.cardNetwork == CardNetwork.UNKNOWN && detectedNet != CardNetwork.UNKNOWN) {
                    card.cardNetwork = detectedNet
                }
                if (isCredit) {
                    card.creditRefundAmount += tx.amount
                } else {
                    card.totalSpent += tx.amount
                    if (effectiveMerchant.isNotBlank()) {
                        card.merchantTotals[effectiveMerchant] =
                            (card.merchantTotals[effectiveMerchant] ?: 0.0) + tx.amount
                    }
                }
                val instType = if (cardKind == PaymentInstrumentKind.CREDIT_CARD) {
                    TransactionInstrumentType.CREDIT_CARD
                } else {
                    TransactionInstrumentType.DEBIT_CARD
                }
                card.transactions.add(
                    InstrumentTxItem(
                        id = "tx_card_${tx.id}",
                        title = effectiveMerchant.ifBlank { cardKind.label },
                        subtitle = formatSubtitle(normBank, last4, effectiveCategory, isCard = true),
                        amount = tx.amount,
                        isCredit = isCredit,
                        timestamp = tx.timestamp,
                        statusLabel = statusLabel,
                        bankTxId = tx.id,
                        debitId = linkedDebit?.id,
                        incomeId = linkedIncome?.id,
                        instrumentType = instType,
                        instrumentName = normBank,
                        instrumentLast4 = last4
                    )
                )
            } else if (!isFakePersonBank && !(isP2p && !isBankKnownReal && last4.isBlank()) && normBank.isNotBlank()) {
                val resolvedLast4 = last4.ifBlank {
                    val onlyLast4 = knownSingleLast4ByBank[normBank.lowercase(Locale.US)]
                    if (onlyLast4 != null && onlyLast4.size == 1) onlyLast4.first() else ""
                }
                val bKey = accountKey(normBank, resolvedLast4)
                val acc = bankAccounts.getOrPut(bKey) {
                    BankAccBuilder(bankName = normBank, last4 = resolvedLast4)
                }
                val isSelfTransfer = effectiveCategory.equals(DebitCategory.SELF_TRANSFER.name, ignoreCase = true)
                if (isSelfTransfer) {
                    acc.selfTransferVolume += tx.amount
                }
                if (isCredit) {
                    acc.totalCredits += tx.amount
                } else {
                    acc.totalDebits += tx.amount
                }
                if (tx.availableBalance > 0.0 && tx.timestamp >= acc.latestBalanceTimestamp) {
                    acc.latestBalance = tx.availableBalance
                    acc.latestBalanceTimestamp = tx.timestamp
                }
                acc.transactions.add(
                    InstrumentTxItem(
                        id = "tx_bank_${tx.id}",
                        title = effectiveMerchant.ifBlank { if (isCredit) "Credit" else "Debit" },
                        subtitle = formatSubtitle(normBank, resolvedLast4, effectiveCategory, isCard = false),
                        amount = tx.amount,
                        isCredit = isCredit,
                        timestamp = tx.timestamp,
                        statusLabel = statusLabel,
                        bankTxId = tx.id,
                        debitId = linkedDebit?.id,
                        incomeId = linkedIncome?.id,
                        instrumentType = TransactionInstrumentType.BANK_ACCOUNT,
                        instrumentName = normBank,
                        instrumentLast4 = resolvedLast4
                    )
                )
            }

            // C) Peer-to-Peer (P2P) Transfer Attribution
            if (isP2p && cardKind == null) {
                val rawPeerCandidate = if (isFakePersonBank) {
                    cleanP2pDisplayName(effectiveMerchant)
                        .ifBlank { cleanP2pDisplayName(tx.bankName) }
                } else {
                    cleanP2pDisplayName(effectiveMerchant)
                }
                val (personName, vpaHandle) = extractP2pCounterparty(
                    merchant = rawPeerCandidate.ifBlank { effectiveMerchant },
                    rawText = tx.originalText,
                    fallback = if (isCredit) "Sender" else "Recipient"
                )
                val pKey = p2pLookupKey(p2pPeers, personName, vpaHandle)
                val peer = p2pPeers.getOrPut(pKey) {
                    P2pBuilder(displayName = personName, upiHandle = vpaHandle)
                }
                if (vpaHandle.isNotBlank() && peer.upiHandle.isBlank()) peer.upiHandle = vpaHandle
                if (personName.length > peer.displayName.length && !personName.equals("Recipient", true)) {
                    peer.displayName = personName
                }
                if (isCredit) {
                    peer.totalReceived += tx.amount
                } else {
                    peer.totalSent += tx.amount
                }
                if (tx.timestamp > peer.lastTimestamp) peer.lastTimestamp = tx.timestamp
                peer.transactions.add(
                    InstrumentTxItem(
                        id = "tx_p2p_${tx.id}",
                        title = personName,
                        subtitle = buildString {
                            if (vpaHandle.isNotBlank()) append(vpaHandle).append(" · ")
                            if (!isFakePersonBank && normBank.isNotBlank()) {
                                append(normBank)
                                if (last4.isNotBlank()) append(" XX").append(last4)
                            } else {
                                append("P2P Transfer")
                            }
                        },
                        amount = tx.amount,
                        isCredit = isCredit,
                        timestamp = tx.timestamp,
                        statusLabel = statusLabel,
                        bankTxId = tx.id,
                        debitId = linkedDebit?.id,
                        incomeId = linkedIncome?.id,
                        instrumentType = TransactionInstrumentType.PEER_TRANSFER,
                        instrumentName = personName,
                        instrumentLast4 = ""
                    )
                )
            }
        }

        // 2. Process manual / non-covered DebitItems (no double-counting!)
        for (debit in filteredDebits) {
            if (debit.amount <= 0.0) continue
            val token = extractBankTxToken(debit.notes)
            if (token != null && token in coveredTokens) continue

            val debitTs = debit.paidDateTimestamp ?: debit.paidDate ?: debit.createdAt
            val title = debit.getDisplayTitle()
            val statusLabel = if (debit.isPaid) "Paid" else "Pending"
            val last4 = extractLast4("", "", debit.notes, debit.title)
            val notesBank = normalizeBankName(extractBankFromNotes(debit.notes))
            val cardIssuerBank = normalizeBankName(extractBankFromNotes("${debit.notes} ${debit.title}"))

            val explicitManualOverride = parseInstrumentTag(debit.notes)
            if (explicitManualOverride != null) {
                val overrideLast4 = if (explicitManualOverride.type == TransactionInstrumentType.PEER_TRANSFER) {
                    ""
                } else {
                    extractLast4Digits(explicitManualOverride.last4).ifBlank { last4 }
                }
                when (explicitManualOverride.type) {
                    TransactionInstrumentType.CREDIT_CARD, TransactionInstrumentType.DEBIT_CARD -> {
                        val cKind = if (explicitManualOverride.type == TransactionInstrumentType.CREDIT_CARD) {
                            PaymentInstrumentKind.CREDIT_CARD
                        } else {
                            PaymentInstrumentKind.DEBIT_CARD
                        }
                        val issuer = normalizeBankName(explicitManualOverride.name).ifBlank { cKind.label }
                        val cKey = "${cKind.name}|${issuer.lowercase(Locale.US)}|${overrideLast4.ifBlank { "unnumbered" }}"
                        val detectedNet = detectCardNetwork(issuer, debit.notes, debit.title)
                        val card = cards.getOrPut(cKey) {
                            CardBuilder(issuerBank = issuer, last4 = overrideLast4, kind = cKind, cardNetwork = detectedNet)
                        }
                        if (card.cardNetwork == CardNetwork.UNKNOWN && detectedNet != CardNetwork.UNKNOWN) {
                            card.cardNetwork = detectedNet
                        }
                        card.totalSpent += debit.amount
                        if (title.isNotBlank()) card.merchantTotals[title] = (card.merchantTotals[title] ?: 0.0) + debit.amount
                        card.transactions.add(
                            InstrumentTxItem(
                                id = "deb_card_${debit.id}",
                                title = title,
                                subtitle = formatSubtitle(issuer, overrideLast4, debit.category, isCard = true),
                                amount = debit.amount,
                                isCredit = false,
                                timestamp = debitTs,
                                statusLabel = statusLabel,
                                debitId = debit.id,
                                instrumentType = explicitManualOverride.type,
                                instrumentName = issuer,
                                instrumentLast4 = overrideLast4
                            )
                        )
                    }
                    TransactionInstrumentType.BANK_ACCOUNT -> {
                        val bName = normalizeBankName(explicitManualOverride.name).ifBlank { "Bank Account" }
                        val bKey = accountKey(bName, overrideLast4)
                        val acc = bankAccounts.getOrPut(bKey) { BankAccBuilder(bankName = bName, last4 = overrideLast4) }
                        if (debit.category.equals(DebitCategory.SELF_TRANSFER.name, ignoreCase = true)) {
                            acc.selfTransferVolume += debit.amount
                        }
                        acc.totalDebits += debit.amount
                        acc.transactions.add(
                            InstrumentTxItem(
                                id = "deb_bank_${debit.id}",
                                title = title,
                                subtitle = formatSubtitle(bName, overrideLast4, debit.category, isCard = false),
                                amount = debit.amount,
                                isCredit = false,
                                timestamp = debitTs,
                                statusLabel = statusLabel,
                                debitId = debit.id,
                                instrumentType = TransactionInstrumentType.BANK_ACCOUNT,
                                instrumentName = bName,
                                instrumentLast4 = overrideLast4
                            )
                        )
                    }
                    TransactionInstrumentType.PEER_TRANSFER -> {
                        val peerLabel = cleanP2pDisplayName(explicitManualOverride.name).ifBlank { cleanP2pDisplayName(title).ifBlank { "Peer Transfer" } }
                        val (_, vpaHandle) = extractP2pCounterparty(peerLabel, "${debit.title} ${debit.notes}", peerLabel)
                        val pKey = p2pLookupKey(p2pPeers, peerLabel, vpaHandle)
                        val peer = p2pPeers.getOrPut(pKey) { P2pBuilder(displayName = peerLabel, upiHandle = vpaHandle) }
                        peer.totalSent += debit.amount
                        if (debitTs > peer.lastTimestamp) peer.lastTimestamp = debitTs
                        peer.transactions.add(
                            InstrumentTxItem(
                                id = "deb_p2p_${debit.id}",
                                title = if (title.isNotBlank() && !title.equals(peerLabel, true)) title else peerLabel,
                                subtitle = vpaHandle.ifBlank { "P2P Transfer" },
                                amount = debit.amount,
                                isCredit = false,
                                timestamp = debitTs,
                                statusLabel = statusLabel,
                                debitId = debit.id,
                                instrumentType = TransactionInstrumentType.PEER_TRANSFER,
                                instrumentName = peerLabel,
                                instrumentLast4 = ""
                            )
                        )
                    }
                }
                continue
            }

            val strippedManualText = stripDisclaimerTail("${debit.title} ${debit.notes}")
            val hasManualAccountRail = ACCOUNT_RAIL_CUE_REGEX.containsMatchIn(strippedManualText)
            val isManualCcBill = debit.category.equals("CREDIT_CARD_BILL", ignoreCase = true) ||
                CREDIT_CARD_BILL_CUE_REGEX.containsMatchIn(strippedManualText)
            val isApprovedLegacyAlert = debit.notes.contains("Approved from", ignoreCase = true)
            val isManualPeer = debit.category.equals(DebitCategory.PEER_TRANSFER.name, ignoreCase = true) ||
                debit.category.equals("Peer Transfer", ignoreCase = true) ||
                isRepeatedPersonSenderTitle(debit.notes.substringAfter("Approved from ", "").substringBefore(" alert")) ||
                YOU_PREFIX_PEER_REGEX.containsMatchIn(title) ||
                PEER_TEXT_CUE_REGEX.containsMatchIn(strippedManualText)
            val isFakeManualBank = notesBank.isNotBlank() && !isKnownBankIssuer(notesBank) &&
                (isRepeatedPersonSenderTitle(notesBank) || notesBank.contains(':'))

            val manualCardKind = when {
                isManualCcBill -> null
                debit.isActualCreditCardTransaction() -> PaymentInstrumentKind.CREDIT_CARD
                isManualPeer || isFakeManualBank -> null
                !hasManualAccountRail && DEBIT_CARD_CUE_REGEX.containsMatchIn(strippedManualText) ->
                    PaymentInstrumentKind.DEBIT_CARD
                // Never trust legacy auto-approved alert isPaidViaDebitCard flags without explicit card/ATM/POS wording
                !isApprovedLegacyAlert && !hasManualAccountRail && debit.isPaidViaDebitCard ->
                    PaymentInstrumentKind.DEBIT_CARD
                else -> null
            }

            if (manualCardKind != null) {
                val issuer = cardIssuerBank.ifBlank { "Credit / Card" }.let {
                    if (it == "Credit / Card" && manualCardKind == PaymentInstrumentKind.DEBIT_CARD) "Debit Card"
                    else if (it == "Credit / Card") "Credit Card"
                    else it
                }
                val cKey = "${manualCardKind.name}|${issuer.lowercase(Locale.US)}|${last4.ifBlank { "unnumbered" }}"
                val detectedNet = detectCardNetwork(issuer, debit.notes, debit.title)
                val card = cards.getOrPut(cKey) {
                    CardBuilder(issuerBank = issuer, last4 = last4, kind = manualCardKind, cardNetwork = detectedNet)
                }
                if (card.cardNetwork == CardNetwork.UNKNOWN && detectedNet != CardNetwork.UNKNOWN) {
                    card.cardNetwork = detectedNet
                }
                card.totalSpent += debit.amount
                if (title.isNotBlank()) {
                    card.merchantTotals[title] = (card.merchantTotals[title] ?: 0.0) + debit.amount
                }
                val instType = if (manualCardKind == PaymentInstrumentKind.CREDIT_CARD) {
                    TransactionInstrumentType.CREDIT_CARD
                } else {
                    TransactionInstrumentType.DEBIT_CARD
                }
                card.transactions.add(
                    InstrumentTxItem(
                        id = "deb_card_${debit.id}",
                        title = title,
                        subtitle = formatSubtitle(issuer, last4, debit.category, isCard = true),
                        amount = debit.amount,
                        isCredit = false,
                        timestamp = debitTs,
                        statusLabel = statusLabel,
                        debitId = debit.id,
                        instrumentType = instType,
                        instrumentName = issuer,
                        instrumentLast4 = last4
                    )
                )
            } else if (notesBank.isNotBlank() && !isFakeManualBank && isKnownBankIssuer(notesBank)) {
                val resolvedLast4 = last4.ifBlank {
                    val onlyLast4 = knownSingleLast4ByBank[notesBank.lowercase(Locale.US)]
                    if (onlyLast4 != null && onlyLast4.size == 1) onlyLast4.first() else ""
                }
                val bKey = accountKey(notesBank, resolvedLast4)
                val acc = bankAccounts.getOrPut(bKey) {
                    BankAccBuilder(bankName = notesBank, last4 = resolvedLast4)
                }
                if (debit.category.equals(DebitCategory.SELF_TRANSFER.name, ignoreCase = true)) {
                    acc.selfTransferVolume += debit.amount
                }
                acc.totalDebits += debit.amount
                acc.transactions.add(
                    InstrumentTxItem(
                        id = "deb_bank_${debit.id}",
                        title = title,
                        subtitle = formatSubtitle(notesBank, resolvedLast4, debit.category, isCard = false),
                        amount = debit.amount,
                        isCredit = false,
                        timestamp = debitTs,
                        statusLabel = statusLabel,
                        debitId = debit.id,
                        instrumentType = TransactionInstrumentType.BANK_ACCOUNT,
                        instrumentName = notesBank,
                        instrumentLast4 = resolvedLast4
                    )
                )
            }

            if (isManualPeer && manualCardKind == null) {
                val (personName, vpaHandle) = extractP2pCounterparty(
                    merchant = cleanP2pDisplayName(title).ifBlank { title },
                    rawText = "${debit.title} ${debit.notes}",
                    fallback = cleanP2pDisplayName(title).ifBlank { "Peer Transfer" }
                )
                val pKey = p2pLookupKey(p2pPeers, personName, vpaHandle)
                val peer = p2pPeers.getOrPut(pKey) {
                    P2pBuilder(displayName = personName, upiHandle = vpaHandle)
                }
                peer.totalSent += debit.amount
                if (debitTs > peer.lastTimestamp) peer.lastTimestamp = debitTs
                peer.transactions.add(
                    InstrumentTxItem(
                        id = "deb_p2p_${debit.id}",
                        title = personName,
                        subtitle = vpaHandle.ifBlank { "P2P Transfer" },
                        amount = debit.amount,
                        isCredit = false,
                        timestamp = debitTs,
                        statusLabel = statusLabel,
                        debitId = debit.id,
                        instrumentType = TransactionInstrumentType.PEER_TRANSFER,
                        instrumentName = personName,
                        instrumentLast4 = ""
                    )
                )
            }
        }

        // 3. Process received IncomeSources not already covered by periodBankTxs (ensures bank credits are never missing)
        for (src in incomeSources) {
            if (!src.isReceived || src.amount <= 0.0) continue
            val token = extractBankTxToken(src.id) ?: extractBankTxToken(src.instrumentTag.orEmpty())
            if (token != null && token in coveredTokens) continue
            val srcTs = src.receivedDateTimestamp ?: System.currentTimeMillis()
            val explicitIncomeOverride = parseInstrumentTag(src.instrumentTag)
            if (explicitIncomeOverride != null) {
                val srcTitle = src.title.ifBlank { src.name.ifBlank { "Credit" } }
                val overrideLast4 = if (explicitIncomeOverride.type == TransactionInstrumentType.PEER_TRANSFER) {
                    ""
                } else {
                    extractLast4Digits(explicitIncomeOverride.last4)
                }
                when (explicitIncomeOverride.type) {
                    TransactionInstrumentType.CREDIT_CARD, TransactionInstrumentType.DEBIT_CARD -> {
                        val cKind = if (explicitIncomeOverride.type == TransactionInstrumentType.CREDIT_CARD) {
                            PaymentInstrumentKind.CREDIT_CARD
                        } else {
                            PaymentInstrumentKind.DEBIT_CARD
                        }
                        val issuer = normalizeBankName(explicitIncomeOverride.name).ifBlank { cKind.label }
                        val cKey = "${cKind.name}|${issuer.lowercase(Locale.US)}|${overrideLast4.ifBlank { "unnumbered" }}"
                        val card = cards.getOrPut(cKey) {
                            CardBuilder(issuerBank = issuer, last4 = overrideLast4, kind = cKind, cardNetwork = detectCardNetwork(issuer, srcTitle))
                        }
                        card.creditRefundAmount += src.amount
                        card.transactions.add(
                            InstrumentTxItem(
                                id = "inc_card_${src.id.ifBlank { "${srcTitle}_${src.amount}" }}",
                                title = srcTitle,
                                subtitle = formatSubtitle(issuer, overrideLast4, src.category, isCard = true),
                                amount = src.amount,
                                isCredit = true,
                                timestamp = srcTs,
                                statusLabel = "Refund/Credit",
                                incomeId = src.id,
                                instrumentType = explicitIncomeOverride.type,
                                instrumentName = issuer,
                                instrumentLast4 = overrideLast4
                            )
                        )
                    }
                    TransactionInstrumentType.PEER_TRANSFER -> {
                        val peerLabel = cleanP2pDisplayName(explicitIncomeOverride.name).ifBlank { srcTitle }
                        val pKey = p2pLookupKey(p2pPeers, peerLabel, "")
                        val peer = p2pPeers.getOrPut(pKey) { P2pBuilder(displayName = peerLabel, upiHandle = "") }
                        peer.totalReceived += src.amount
                        if (srcTs > peer.lastTimestamp) peer.lastTimestamp = srcTs
                        peer.transactions.add(
                            InstrumentTxItem(
                                id = "inc_p2p_${src.id.ifBlank { "${srcTitle}_${src.amount}" }}",
                                title = srcTitle,
                                subtitle = "Received from Peer",
                                amount = src.amount,
                                isCredit = true,
                                timestamp = srcTs,
                                statusLabel = "Received",
                                incomeId = src.id,
                                instrumentType = TransactionInstrumentType.PEER_TRANSFER,
                                instrumentName = peerLabel,
                                instrumentLast4 = ""
                            )
                        )
                    }
                    TransactionInstrumentType.BANK_ACCOUNT -> {
                        val bName = normalizeBankName(explicitIncomeOverride.name).ifBlank { "Bank Account" }
                        val bKey = accountKey(bName, overrideLast4)
                        val acc = bankAccounts.getOrPut(bKey) { BankAccBuilder(bankName = bName, last4 = overrideLast4) }
                        acc.totalCredits += src.amount
                        acc.transactions.add(
                            InstrumentTxItem(
                                id = "inc_bank_${src.id.ifBlank { "${srcTitle}_${src.amount}" }}",
                                title = srcTitle,
                                subtitle = formatSubtitle(bName, overrideLast4, src.category, isCard = false),
                                amount = src.amount,
                                isCredit = true,
                                timestamp = srcTs,
                                statusLabel = "Received",
                                incomeId = src.id,
                                instrumentType = TransactionInstrumentType.BANK_ACCOUNT,
                                instrumentName = bName,
                                instrumentLast4 = overrideLast4
                            )
                        )
                    }
                }
                continue
            }

            val srcText = "${src.title} ${src.name}"
            val srcBank = resolveBankName("", srcText)
            val srcLast4 = extractLast4("", srcText)
            if (srcBank.isBlank() && srcLast4.isBlank()) continue
            val effectiveBank = srcBank.ifBlank { "Bank Account" }
            val resolvedLast4 = srcLast4.ifBlank {
                val onlyLast4 = knownSingleLast4ByBank[effectiveBank.lowercase(Locale.US)]
                if (onlyLast4 != null && onlyLast4.size == 1) onlyLast4.first() else ""
            }
            val bKey = accountKey(effectiveBank, resolvedLast4)
            val acc = bankAccounts.getOrPut(bKey) {
                BankAccBuilder(bankName = effectiveBank, last4 = resolvedLast4)
            }
            acc.totalCredits += src.amount
            acc.transactions.add(
                InstrumentTxItem(
                    id = "inc_bank_${src.id.ifBlank { "${src.title}_${src.amount}" }}",
                    title = src.title.ifBlank { src.name.ifBlank { "Credit" } },
                    subtitle = formatSubtitle(effectiveBank, resolvedLast4, src.category, isCard = false),
                    amount = src.amount,
                    isCredit = true,
                    timestamp = srcTs,
                    statusLabel = "Received",
                    incomeId = src.id,
                    instrumentType = TransactionInstrumentType.BANK_ACCOUNT,
                    instrumentName = effectiveBank,
                    instrumentLast4 = resolvedLast4
                )
            )
        }

        val consolidatedAccounts = consolidateBankAccounts(bankAccounts)

        val sortedBankAccounts = consolidatedAccounts.entries.map { (key, b) ->
            val manualStart = b.manualStartingBalance
            val alertBal = b.latestBalance
            val startBal: Double
            val endBal: Double
            val isInferred: Boolean
            val isManual: Boolean
            val diff: Double?
            when {
                manualStart != null -> {
                    startBal = manualStart
                    endBal = manualStart + b.totalCredits - b.totalDebits
                    isInferred = false
                    isManual = true
                    diff = alertBal?.let { it - endBal }
                }
                alertBal != null -> {
                    startBal = alertBal - b.totalCredits + b.totalDebits
                    endBal = alertBal
                    isInferred = true
                    isManual = false
                    diff = 0.0
                }
                else -> {
                    startBal = 0.0
                    endBal = b.totalCredits - b.totalDebits
                    isInferred = false
                    isManual = false
                    diff = null
                }
            }
            DetectedBankAccountSummary(
                key = key,
                bankName = b.bankName,
                last4 = b.last4,
                totalDebits = b.totalDebits,
                totalCredits = b.totalCredits,
                latestBalance = b.latestBalance,
                selfTransferVolume = b.selfTransferVolume,
                txCount = b.transactions.size,
                transactions = b.transactions.sortedByDescending { it.timestamp },
                startingBalance = startBal,
                endingBalance = endBal,
                isStartingBalanceInferred = isInferred,
                isStartingBalanceManual = isManual,
                reconciliationDiff = diff
            )
        }.sortedWith(
            compareByDescending<DetectedBankAccountSummary> { it.totalDebits + it.totalCredits }
                .thenByDescending { it.latestBalance ?: 0.0 }
                .thenBy { it.bankName }
        )

        val sortedCards = cards.entries.map { (key, c) ->
            val manualStart = manualCardStarts[key]
            val startBal = manualStart ?: 0.0
            val endBal = if (c.kind == PaymentInstrumentKind.CREDIT_CARD) {
                startBal + c.totalSpent - c.creditRefundAmount
            } else {
                startBal + c.creditRefundAmount - c.totalSpent
            }
            DetectedCardSummary(
                key = key,
                issuerBank = c.issuerBank,
                last4 = c.last4,
                kind = c.kind,
                cardNetwork = c.cardNetwork,
                totalSpent = c.totalSpent,
                creditRefundAmount = c.creditRefundAmount,
                txCount = c.transactions.size,
                topMerchants = c.merchantTotals.entries
                    .sortedByDescending { it.value }
                    .take(3)
                    .map { it.key },
                transactions = c.transactions.sortedByDescending { it.timestamp },
                startingBalance = startBal,
                endingBalance = endBal,
                isStartingBalanceManual = manualStart != null
            )
        }.sortedWith(
            compareByDescending<DetectedCardSummary> { it.totalSpent }
                .thenBy { it.kind.ordinal }
                .thenBy { it.issuerBank }
        )

        val sortedP2p = p2pPeers.entries.map { (key, p) ->
            val manualStart = manualP2pStarts[key.lowercase(Locale.US)]
                ?: manualP2pStartsByName[p.displayName.lowercase(Locale.US)]
            val startBal = manualStart ?: 0.0
            val endBal = startBal + p.totalReceived - p.totalSent
            DetectedP2pPersonSummary(
                key = key,
                displayName = p.displayName,
                upiHandle = p.upiHandle,
                totalSent = p.totalSent,
                totalReceived = p.totalReceived,
                netFlow = p.totalReceived - p.totalSent,
                txCount = p.transactions.size,
                lastTimestamp = p.lastTimestamp,
                transactions = p.transactions.sortedByDescending { it.timestamp },
                startingBalance = startBal,
                endingBalance = endBal,
                isStartingBalanceManual = manualStart != null
            )
        }.sortedByDescending { it.totalSent + it.totalReceived }

        val filteredBankAccounts = if (excludedInstrumentKeys.isEmpty()) {
            sortedBankAccounts
        } else {
            sortedBankAccounts.filterNot {
                hiddenEntityKey(TransactionInstrumentType.BANK_ACCOUNT, it.bankName, it.last4) in excludedInstrumentKeys
            }
        }
        val filteredCards = if (excludedInstrumentKeys.isEmpty()) {
            sortedCards
        } else {
            sortedCards.filterNot {
                val type = if (it.kind == PaymentInstrumentKind.CREDIT_CARD) {
                    TransactionInstrumentType.CREDIT_CARD
                } else {
                    TransactionInstrumentType.DEBIT_CARD
                }
                hiddenEntityKey(type, it.issuerBank, it.last4) in excludedInstrumentKeys
            }
        }
        val filteredP2p = if (excludedInstrumentKeys.isEmpty()) {
            sortedP2p
        } else {
            sortedP2p.filterNot {
                hiddenEntityKey(TransactionInstrumentType.PEER_TRANSFER, it.displayName, "") in excludedInstrumentKeys
            }
        }

        return AnalyticsAccountsAndP2pOverview(
            bankAccounts = filteredBankAccounts,
            cards = filteredCards,
            p2pTransfers = filteredP2p,
            totalP2pSent = filteredP2p.sumOf { it.totalSent },
            totalP2pReceived = filteredP2p.sumOf { it.totalReceived },
            totalCardSpend = filteredCards.sumOf { it.totalSpent },
            totalAccountCredits = filteredBankAccounts.sumOf { it.totalCredits },
            totalAccountDebits = filteredBankAccounts.sumOf { it.totalDebits }
        )
    }

    private fun detectCardKind(
        tx: BankTransactionRecord,
        linkedDebit: DebitItem?,
        effectiveCategory: String = tx.category,
        isCredit: Boolean = tx.type.equals("CREDIT", ignoreCase = true),
        isPeer: Boolean = false
    ): PaymentInstrumentKind? {
        // Credits/salary/refunds into a bank account and Credit Card bill payments belong under Accounts, never Cards.
        val strippedRaw = stripDisclaimerTail("${tx.originalText} ${linkedDebit?.notes.orEmpty()}")
        val isCcBillPayment = effectiveCategory.equals("CREDIT_CARD_BILL", ignoreCase = true) ||
            CREDIT_CARD_BILL_CUE_REGEX.containsMatchIn(strippedRaw)
        if (isCcBillPayment) return null

        if (linkedDebit?.isActualCreditCardTransaction() == true || tx.isCreditCardRecord()) {
            return PaymentInstrumentKind.CREDIT_CARD
        }

        val combined = "${tx.classification} ${tx.bankName} $strippedRaw"
        val hasExplicitCreditCard = CREDIT_CARD_CUE_REGEX.containsMatchIn(combined) &&
            !DEBIT_CARD_CUE_REGEX.containsMatchIn(combined)
        if (hasExplicitCreditCard) {
            return PaymentInstrumentKind.CREDIT_CARD
        }

        // Peer transfers and bank account rails (UPI, IMPS, NEFT, RTGS, Salary, Credits, A/c transfers)
        // MUST NEVER be classified as Debit Cards — even if an older record erroneously stored
        // isPaidViaDebitCard = true or classification = "Debit Card" without ATM/POS/card-spend wording.
        if (isPeer || isCredit || tx.classification.equals("UPI", ignoreCase = true) ||
            tx.classification.equals("Peer Transfer", ignoreCase = true) ||
            tx.classification.equals("Peer", ignoreCase = true)
        ) {
            return null
        }

        val isAccountRail = ACCOUNT_RAIL_CUE_REGEX.containsMatchIn(combined)
        if (isAccountRail) return null

        val hasExplicitDebitCardWording = DEBIT_CARD_CUE_REGEX.containsMatchIn(strippedRaw)
        if (hasExplicitDebitCardWording) {
            return PaymentInstrumentKind.DEBIT_CARD
        }

        // Only honor classification="Debit Card" if backed by a real known bank and NOT a fake person sender
        val normBank = resolveBankName(tx.bankName, tx.originalText)
        val hasRealBank = isKnownBankIssuer(normBank) && !isRepeatedPersonSenderTitle(tx.bankName)
        if (tx.classification.equals("Debit Card", ignoreCase = true) && hasRealBank) {
            return PaymentInstrumentKind.DEBIT_CARD
        }

        return null
    }

    private fun stripDisclaimerTail(text: String): String =
        DISCLAIMER_TAIL_REGEX.replace(text, " ")

    private fun isGenericBankName(bankName: String): Boolean {
        val lower = bankName.trim().lowercase(Locale.US)
        if (lower.isBlank() || lower in GENERIC_WALLET_OR_APP_TITLES) return true
        if (isKnownBankIssuer(lower)) return false
        return GENERIC_WALLET_PREFIXES.any { lower.startsWith(it) }
    }

    internal fun isKnownBankIssuer(bankName: String): Boolean {
        val lower = bankName.trim().lowercase(Locale.US)
        if (lower.isBlank() || lower in GENERIC_WALLET_OR_APP_TITLES) return false
        return KNOWN_BANK_KEYWORDS.any { kw ->
            if (kw.length <= 4 && !kw.contains(' ')) {
                Regex("""\b${Regex.escape(kw)}\b""").containsMatchIn(lower)
            } else {
                lower.contains(kw)
            }
        }
    }

    internal fun isRepeatedPersonSenderTitle(rawSender: String): Boolean {
        val trimmed = rawSender.trim()
        if (trimmed.isBlank()) return false
        val match = REPEATED_SENDER_TITLE_REGEX.find(trimmed) ?: return false
        val left = match.groupValues[1].trim().lowercase(Locale.US)
        val right = match.groupValues[2].trim().lowercase(Locale.US)
        if (left.isBlank() || right.isBlank()) return false
        if (isKnownBankIssuer(left) || isKnownBankIssuer(right)) return false
        return left == right || left.contains(right) || right.contains(left)
    }

    internal fun cleanP2pDisplayName(raw: String): String {
        var value = raw.trim()
        if (value.isBlank()) return ""
        REPEATED_SENDER_TITLE_REGEX.find(value)?.let { m ->
            val left = m.groupValues[1].trim()
            val right = m.groupValues[2].trim()
            if (left.equals(right, ignoreCase = true) ||
                left.lowercase(Locale.US).contains(right.lowercase(Locale.US)) ||
                right.lowercase(Locale.US).contains(left.lowercase(Locale.US))
            ) {
                value = left
            }
        }
        YOU_PREFIX_PEER_REGEX.find(value)?.let { m ->
            val candidate = m.groupValues[1].trim()
            if (candidate.length >= 2) value = candidate
        }
        return value.trim()
    }

    private fun isUnverifiedPaymentsBank(normalizedBank: String, evidenceTexts: Array<out String>): Boolean {
        if (normalizedBank != "Airtel Payments Bank" && normalizedBank != "Paytm Payments Bank") return false
        val joined = evidenceTexts.filter { it.isNotBlank() }.joinToString(" ")
        if (joined.isBlank()) return false
        return when (normalizedBank) {
            "Airtel Payments Bank" -> !AIRTEL_PAYMENTS_REGEX.containsMatchIn(joined)
            "Paytm Payments Bank" -> !PAYTM_PAYMENTS_REGEX.containsMatchIn(joined)
            else -> false
        }
    }

    private fun resolveBankName(primary: String, vararg extraTexts: String): String {
        val normalizedPrimary = normalizeBankName(primary)
        val unverifiedPayments = isUnverifiedPaymentsBank(normalizedPrimary, extraTexts)
        if (normalizedPrimary.isNotBlank() && !isGenericBankName(normalizedPrimary) && !unverifiedPayments) {
            return normalizedPrimary
        }
        for (text in extraTexts) {
            if (text.isBlank()) continue
            val extracted = normalizeBankName(extractBankFromNotes(text))
            if (extracted.isNotBlank() && !isGenericBankName(extracted)) {
                return extracted
            }
        }
        return if (unverifiedPayments) "Bank Account" else normalizedPrimary
    }

    private fun consolidateBankAccounts(
        raw: Map<String, BankAccBuilder>
    ): Map<String, BankAccBuilder> {
        val entries = raw.entries.map { it.key to it.value }.toMutableList()
        val realByLast4 = mutableMapOf<String, MutableSet<String>>()
        val txBackedByLast4 = mutableMapOf<String, MutableSet<String>>()
        val realLast4sByBank = mutableMapOf<String, MutableSet<String>>()
        val realBanks = mutableSetOf<String>()
        val coreRetailBanks = mutableSetOf<String>()

        for ((key, acc) in entries) {
            if (!isGenericBankName(acc.bankName)) {
                val lower = acc.bankName.lowercase(Locale.US)
                realBanks.add(lower)
                if (lower !in NON_RETAIL_ACCOUNT_NAMES) {
                    coreRetailBanks.add(lower)
                }
                if (acc.last4.length >= 4) {
                    realByLast4.getOrPut(acc.last4) { mutableSetOf() }.add(key)
                    realLast4sByBank.getOrPut(lower) { mutableSetOf() }.add(acc.last4)
                    if (acc.transactions.isNotEmpty()) {
                        txBackedByLast4.getOrPut(acc.last4) { mutableSetOf() }.add(key)
                    }
                }
            }
        }

        val merged = linkedMapOf<String, BankAccBuilder>()
        fun isAbsorbableBalanceSeed(key: String, acc: BankAccBuilder): Boolean {
            val lower = acc.bankName.lowercase(Locale.US)
            val isBalOnlyPayments = acc.transactions.isEmpty() &&
                (lower == "airtel payments bank" || lower == "paytm payments bank")
            val singleTxTarget = if (acc.last4.length >= 4 && txBackedByLast4[acc.last4]?.size == 1) {
                txBackedByLast4[acc.last4]?.firstOrNull()
            } else null
            return isBalOnlyPayments && singleTxTarget != null && singleTxTarget != key
        }
        val activeCoreRetailBanks = mutableSetOf<String>()
        val activeTxBackedCoreRetailBanks = mutableSetOf<String>()
        val activeRealBanks = mutableSetOf<String>()
        for ((key, acc) in entries) {
            if (!isGenericBankName(acc.bankName) && !isAbsorbableBalanceSeed(key, acc)) {
                val lower = acc.bankName.lowercase(Locale.US)
                activeRealBanks.add(lower)
                if (lower !in NON_RETAIL_ACCOUNT_NAMES) {
                    activeCoreRetailBanks.add(lower)
                    if (acc.transactions.isNotEmpty()) {
                        activeTxBackedCoreRetailBanks.add(lower)
                    }
                }
            }
        }
        fun mergeInto(targetKey: String, src: BankAccBuilder) {
            val target = merged.getOrPut(targetKey) {
                val base = raw[targetKey]
                BankAccBuilder(
                    bankName = base?.bankName ?: src.bankName,
                    last4 = base?.last4 ?: src.last4
                )
            }
            target.totalDebits += src.totalDebits
            target.totalCredits += src.totalCredits
            target.selfTransferVolume += src.selfTransferVolume
            if (src.latestBalance != null && src.latestBalanceTimestamp >= target.latestBalanceTimestamp) {
                target.latestBalance = src.latestBalance
                target.latestBalanceTimestamp = src.latestBalanceTimestamp
            }
            if (src.manualStartingBalance != null && src.manualStartTimestamp >= target.manualStartTimestamp) {
                target.manualStartingBalance = src.manualStartingBalance
                target.manualStartTimestamp = src.manualStartTimestamp
            }
            val rewriteGenericMeta = isGenericBankName(src.bankName) && !isGenericBankName(target.bankName)
            val existingIds = target.transactions.map { it.id }.toMutableSet()
            for (txItem in src.transactions) {
                if (existingIds.add(txItem.id)) {
                    val normalizedItem = if (rewriteGenericMeta) {
                        val suffixCategory = txItem.subtitle.substringAfter(" · ", missingDelimiterValue = "")
                        txItem.copy(
                            subtitle = formatSubtitle(target.bankName, target.last4, suffixCategory, isCard = false),
                            instrumentName = target.bankName,
                            instrumentLast4 = target.last4
                        )
                    } else txItem
                    target.transactions.add(normalizedItem)
                }
            }
        }

        // First seed all canonical targets (non-generic, 4-digit accounts first) so targets exist with proper labels
        for ((key, acc) in entries.sortedByDescending {
            (if (!isGenericBankName(it.second.bankName)) 2 else 0) +
                (if (it.second.last4.length >= 4) 1 else 0) +
                (if (it.second.transactions.isNotEmpty()) 1 else 0)
        }) {
            val bankLower = acc.bankName.lowercase(Locale.US)
            val isGeneric = isGenericBankName(acc.bankName)
            val singleTxBackedForLast4 = if (acc.last4.length >= 4 && txBackedByLast4[acc.last4]?.size == 1) {
                txBackedByLast4[acc.last4]?.firstOrNull()
            } else null
            val targetBankPool = when {
                activeTxBackedCoreRetailBanks.size == 1 -> activeTxBackedCoreRetailBanks
                activeCoreRetailBanks.size == 1 -> activeCoreRetailBanks
                else -> activeRealBanks
            }
            val targetKey = when {
                // Stale balance-only Payments Bank seed sharing the same 4-digit account number as a real tx-backed account (e.g. NPS ••6474)
                isAbsorbableBalanceSeed(key, acc) && singleTxBackedForLast4 != null ->
                    singleTxBackedForLast4
                // Generic app/wallet name ("PhonePe"/"Cred"/"Bank Account") with exact matching last4 on a real bank account
                isGeneric && acc.last4.length >= 4 && (realByLast4[acc.last4]?.size ?: 0) == 1 ->
                    realByLast4[acc.last4]?.firstOrNull() ?: key
                // Same real bank, missing last4 -> unique numbered account for that bank
                !isGeneric && acc.last4.isBlank() && (realLast4sByBank[bankLower]?.size ?: 0) == 1 ->
                    accountKey(acc.bankName, realLast4sByBank[bankLower]?.firstOrNull().orEmpty())
                // Same real bank, 3-digit suffix -> unique 4-digit account ending with those 3 digits
                !isGeneric && acc.last4.length == 3 -> {
                    val matches = realLast4sByBank[bankLower]?.filter { it.endsWith(acc.last4) }.orEmpty()
                    if (matches.size == 1) accountKey(acc.bankName, matches.first()) else key
                }
                // Generic bank/wallet name + no last4 -> unique active core retail bank account (excluding NPS/EPF/PPF) if unambiguous
                isGeneric && acc.last4.isBlank() && targetBankPool.size == 1 -> {
                    val onlyBank = targetBankPool.first()
                    val onlyLast4s = realLast4sByBank[onlyBank]
                    val targetBank = entries.first { it.second.bankName.equals(onlyBank, ignoreCase = true) }.second.bankName
                    if (onlyLast4s != null && onlyLast4s.size == 1) {
                        accountKey(targetBank, onlyLast4s.first())
                    } else {
                        entries.first { it.second.bankName.equals(onlyBank, ignoreCase = true) }.first
                    }
                }
                else -> key
            }
            mergeInto(targetKey, acc)
        }
        return merged
    }

    private fun detectCardNetwork(issuerBank: String, vararg texts: String): CardNetwork {
        val combined = "$issuerBank ${texts.joinToString(" ")}".lowercase(Locale.US)
        return when {
            combined.contains("amex") || combined.contains("american express") -> CardNetwork.AMEX
            combined.contains("rupay") -> CardNetwork.RUPAY
            combined.contains("mastercard") || combined.contains("master card") -> CardNetwork.MASTERCARD
            Regex("""\bvisa\b""").containsMatchIn(combined) -> CardNetwork.VISA
            else -> CardNetwork.UNKNOWN
        }
    }

    private fun isTransactionP2p(
        tx: BankTransactionRecord,
        effectiveCategory: String,
        effectiveMerchant: String,
        ownedAccountLast4s: Set<String>,
        userDisplayName: String,
        userPhoneDigits: String,
        recentTxs: List<BankTransactionRecord>
    ): Boolean {
        if (effectiveCategory.equals(DebitCategory.PEER_TRANSFER.name, ignoreCase = true) ||
            effectiveCategory.equals("Peer Transfer", ignoreCase = true) ||
            tx.classification.equals("Peer Transfer", ignoreCase = true) ||
            tx.classification.equals("Peer", ignoreCase = true) ||
            tx.classification.equals("P2P", ignoreCase = true)
        ) {
            return true
        }
        if (effectiveCategory.equals(DebitCategory.SELF_TRANSFER.name, ignoreCase = true)) {
            return false
        }

        // Strong PhonePe/GPay/chat P2P notification signatures ("Pradheep Adars: Pradheep Adars", "you pradheep adars", "Naveen Adp N8: Naveen Adp N8")
        val combinedLower = "${tx.bankName} $effectiveMerchant ${tx.originalText}".lowercase(Locale.US)
        val hasMerchantKeyword = KNOWN_MERCHANT_HINTS.any { combinedLower.contains(it) }
        val hasCardCue = CREDIT_CARD_CUE_REGEX.containsMatchIn(stripDisclaimerTail(tx.originalText)) ||
            DEBIT_CARD_CUE_REGEX.containsMatchIn(stripDisclaimerTail(tx.originalText))
        if (!hasMerchantKeyword && !hasCardCue) {
            if (isRepeatedPersonSenderTitle(tx.bankName)) return true
            if (YOU_PREFIX_PEER_REGEX.containsMatchIn(effectiveMerchant.trim())) return true
            if (PEER_TEXT_CUE_REGEX.containsMatchIn(tx.originalText)) return true
        }

        val isGeneric = effectiveCategory.isBlank() ||
            effectiveCategory.equals(DebitCategory.GENERAL.name, ignoreCase = true) ||
            effectiveCategory.equals("General", ignoreCase = true) ||
            effectiveCategory.equals("OTHER", ignoreCase = true)
        if (!isGeneric) return false

        val transferResult = TransferClassifier.classify(
            rawText = tx.originalText,
            merchantOrParty = cleanP2pDisplayName(effectiveMerchant).ifBlank { effectiveMerchant },
            bankName = tx.bankName,
            accountLast4 = tx.accountNumberLast4,
            amount = tx.amount,
            type = if (tx.type.equals("CREDIT", ignoreCase = true)) BankTxType.CREDIT else BankTxType.DEBIT,
            timestamp = tx.timestamp,
            currentCategory = DebitCategory.GENERAL.name,
            ownedAccountLast4s = ownedAccountLast4s,
            userDisplayName = userDisplayName,
            userPhoneDigits = userPhoneDigits,
            recentTransactions = recentTxs
        )
        return transferResult.kind == TransferKind.PEER_TRANSFER
    }

    private fun extractP2pCounterparty(
        merchant: String,
        rawText: String,
        fallback: String
    ): Pair<String, String> {
        val vpaMatch = VPA_REGEX.find(merchant) ?: VPA_REGEX.find(rawText)
        val vpa = vpaMatch?.groupValues?.getOrNull(1)?.lowercase(Locale.US).orEmpty()

        val cleanedInput = cleanP2pDisplayName(merchant)
        val cleanMerchant = cleanedInput.trim()
            .let { if (it.contains('@')) it.substringBefore('@') else it }
            .replace(Regex("""[._-]+"""), " ")
            .trim()

        val displayName = when {
            cleanMerchant.isNotBlank() && cleanMerchant.lowercase(Locale.US) !in GENERIC_WALLET_OR_APP_TITLES ->
                toTitleCase(cleanMerchant)
            vpa.isNotBlank() -> {
                val localPart = vpa.substringBefore('@').replace(Regex("""[._-]+"""), " ").trim()
                if (localPart.any(Char::isLetter)) toTitleCase(localPart) else vpa
            }
            else -> fallback
        }
        return displayName to vpa
    }

    private fun p2pLookupKey(
        existing: Map<String, P2pBuilder>,
        displayName: String,
        upiHandle: String
    ): String {
        val cleanHandle = upiHandle.trim().lowercase(Locale.US)
        if (cleanHandle.isNotBlank()) {
            existing.entries.firstOrNull { (_, b) ->
                b.upiHandle.equals(cleanHandle, ignoreCase = true)
            }?.let { return it.key }
        }
        val nameSlug = displayName.lowercase(Locale.US).replace(Regex("""[^a-z0-9]"""), "")
        if (nameSlug.length >= 3) {
            existing.entries.firstOrNull { (_, b) ->
                val bSlug = b.displayName.lowercase(Locale.US).replace(Regex("""[^a-z0-9]"""), "")
                bSlug == nameSlug
            }?.let { return it.key }
        }
        return if (cleanHandle.isNotBlank()) "vpa:$cleanHandle" else "name:${nameSlug.ifBlank { displayName.lowercase(Locale.US) }}"
    }

    private fun matchesPeriodTimestamp(
        timestamp: Long,
        month: Int,
        year: Int,
        customDateRange: CustomDateRange?,
        selectedDay: Int?,
        selectedStartDay: Int?,
        selectedEndDay: Int?
    ): Boolean {
        val cal = Calendar.getInstance().apply { timeInMillis = timestamp }
        val txYear = cal.get(Calendar.YEAR)
        val txMonth = cal.get(Calendar.MONTH) + 1
        val txDay = cal.get(Calendar.DAY_OF_MONTH)

        val inBasePeriod = if (customDateRange != null) {
            customDateRange.containsDate(txYear, txMonth, txDay)
        } else {
            txYear == year && txMonth == month
        }
        if (!inBasePeriod) return false
        return matchesSelectedDayFilter(txDay, selectedDay, selectedStartDay, selectedEndDay)
    }

    private fun matchesDebitPeriod(
        debit: DebitItem,
        month: Int,
        year: Int,
        customDateRange: CustomDateRange?,
        selectedDay: Int?,
        selectedStartDay: Int?,
        selectedEndDay: Int?
    ): Boolean {
        val inBasePeriod = if (customDateRange != null) {
            customDateRange.containsDate(debit.year, debit.month, debit.dueDateDay)
        } else {
            debit.year == year && debit.month == month
        }
        if (!inBasePeriod) return false
        return matchesSelectedDayFilter(debit.dueDateDay, selectedDay, selectedStartDay, selectedEndDay)
    }

    private fun matchesSelectedDayFilter(
        day: Int,
        selectedDay: Int?,
        selectedStartDay: Int?,
        selectedEndDay: Int?
    ): Boolean {
        if (selectedDay != null) return day == selectedDay
        if (selectedStartDay != null && selectedEndDay != null) {
            val minD = minOf(selectedStartDay, selectedEndDay)
            val maxD = maxOf(selectedStartDay, selectedEndDay)
            return day in minD..maxD
        }
        return true
    }

    fun extractBankTxToken(text: String): String? =
        BANK_TX_TOKEN_REGEX.find(text)?.groupValues?.getOrNull(1)?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() }

    private fun extractBankFromNotes(notes: String): String {
        APPROVED_FROM_BANK_REGEX.find(notes)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }?.let {
            val norm = normalizeBankName(it)
            if (norm.isNotBlank() && !isGenericBankName(norm)) return norm
        }
        val lower = notes.lowercase(Locale.US)
        return when {
            lower.contains("hdfc") -> "HDFC Bank"
            lower.contains("icici") -> "ICICI Bank"
            Regex("""\bsbi\b""").containsMatchIn(lower) || lower.contains("state bank") || lower.contains("cbssbi") -> "SBI"
            lower.contains("axis") -> "Axis Bank"
            lower.contains("kotak") || lower.contains("kkbk") -> "Kotak Bank"
            lower.contains("idfc") -> "IDFC First"
            lower.contains("indusind") || lower.contains("indusb") -> "IndusInd Bank"
            lower.contains("yes bank") || lower.contains("yesbnk") || lower.contains("yesbk") -> "Yes Bank"
            lower.contains("amex") || lower.contains("american express") -> "Amex"
            Regex("""\brbl\b""").containsMatchIn(lower) -> "RBL Bank"
            lower.contains("federal") || lower.contains("fedbnk") -> "Federal Bank"
            Regex("""\bbob\b""").containsMatchIn(lower) || lower.contains("baroda") -> "Bank of Baroda"
            Regex("""\bpnb\b""").containsMatchIn(lower) || lower.contains("punjab national") -> "PNB"
            lower.contains("canara") || lower.contains("canbnk") -> "Canara Bank"
            lower.contains("union bank") || lower.contains("unionb") -> "Union Bank"
            lower.contains("standard chartered") || lower.contains("scbl") -> "Standard Chartered"
            lower.contains("hsbc") -> "HSBC Bank"
            lower.contains("citibank") || lower.contains("citibk") || lower.contains("citi bank") -> "Citi Bank"
            Regex("""\bdbs\b""").containsMatchIn(lower) -> "DBS Bank"
            lower.contains("au small") || lower.contains("aubank") -> "AU Small Finance Bank"
            lower.contains("bandhan") || lower.contains("bandhn") -> "Bandhan Bank"
            lower.contains("equitas") -> "Equitas Bank"
            lower.contains("onecard") -> "OneCard"
            lower.contains("jupiter") -> "Jupiter"
            lower.contains("fi money") -> "Fi Money"
            AIRTEL_PAYMENTS_REGEX.containsMatchIn(lower) -> "Airtel Payments Bank"
            PAYTM_PAYMENTS_REGEX.containsMatchIn(lower) -> "Paytm Payments Bank"
            NPS_CUE_REGEX.containsMatchIn(lower) -> "NPS Account"
            EPF_CUE_REGEX.containsMatchIn(lower) -> "EPF Account"
            PPF_CUE_REGEX.containsMatchIn(lower) -> "PPF Account"
            else -> ""
        }
    }

    private fun extractLast4Digits(raw: String): String {
        val digits = raw.filter(Char::isDigit)
        return when {
            digits.length >= 4 -> digits.takeLast(4)
            digits.length == 3 -> digits
            else -> ""
        }
    }

    private fun extractLast4(explicit: String, vararg texts: String): String {
        val direct = extractLast4Digits(explicit)
        if (direct.length >= 4) return direct
        for (text in texts) {
            if (text.isBlank()) continue
            CARD_OR_ACCOUNT_LAST4_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { return it }
            GENERIC_MASKED_LAST4_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { return it }
        }
        if (direct.length == 3) return direct
        for (text in texts) {
            if (text.isBlank()) continue
            MASKED_LAST3_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { return it }
        }
        return ""
    }

    internal fun normalizeBankName(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("""(?i)^[a-z]{2}-"""), "")
            .replace(Regex("""(?i)-[spgt]$"""), "")
            .replace(Regex("""(?i)\bcredit\s*card\b|\bdebit\s*card\b|\bnetbanking\b|\balerts?\b"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (cleaned.isBlank()) return ""
        val lower = cleaned.lowercase(Locale.US)
        return when {
            lower.contains("hdfc") -> "HDFC Bank"
            lower.contains("icici") -> "ICICI Bank"
            Regex("""\bsbi\b""").containsMatchIn(lower) || lower.contains("state bank") || lower.contains("cbssbi") -> "SBI"
            lower.contains("axis") -> "Axis Bank"
            lower.contains("kotak") || lower.contains("kkbk") -> "Kotak Bank"
            lower.contains("idfc") -> "IDFC First"
            lower.contains("indusind") || lower.contains("indusb") -> "IndusInd Bank"
            lower.contains("yes bank") || lower.contains("yesbnk") || lower == "yesbk" -> "Yes Bank"
            lower.contains("amex") || lower.contains("american express") -> "Amex"
            Regex("""\brbl\b""").containsMatchIn(lower) -> "RBL Bank"
            lower.contains("federal") || lower.contains("fedbnk") -> "Federal Bank"
            Regex("""\bbob\b""").containsMatchIn(lower) || lower.contains("baroda") -> "Bank of Baroda"
            Regex("""\bpnb\b""").containsMatchIn(lower) || lower.contains("punjab national") -> "PNB"
            lower.contains("canara") || lower.contains("canbnk") -> "Canara Bank"
            lower.contains("union bank") || lower.contains("unionb") -> "Union Bank"
            lower.contains("standard chartered") || lower.contains("scbl") -> "Standard Chartered"
            lower.contains("hsbc") -> "HSBC Bank"
            lower.contains("citibank") || lower.contains("citibk") || lower.contains("citi bank") -> "Citi Bank"
            Regex("""\bdbs\b""").containsMatchIn(lower) -> "DBS Bank"
            lower.contains("au small") || lower.contains("aubank") -> "AU Small Finance Bank"
            lower.contains("bandhan") || lower.contains("bandhn") -> "Bandhan Bank"
            lower.contains("equitas") -> "Equitas Bank"
            lower.contains("onecard") -> "OneCard"
            lower.contains("jupiter") -> "Jupiter"
            lower.contains("fi money") -> "Fi Money"
            AIRTEL_PAYMENTS_REGEX.containsMatchIn(lower) -> "Airtel Payments Bank"
            PAYTM_PAYMENTS_REGEX.containsMatchIn(lower) -> "Paytm Payments Bank"
            NPS_CUE_REGEX.containsMatchIn(lower) -> "NPS Account"
            EPF_CUE_REGEX.containsMatchIn(lower) -> "EPF Account"
            PPF_CUE_REGEX.containsMatchIn(lower) -> "PPF Account"
            else -> toTitleCase(cleaned)
        }
    }

    private fun accountKey(bankName: String, last4: String): String =
        "${bankName.lowercase(Locale.US)}|${last4.ifBlank { "unnumbered" }}"

    private fun cardKey(issuerBank: String, last4: String, kind: PaymentInstrumentKind): String =
        "${kind.name}|${issuerBank.lowercase(Locale.US)}|${last4.ifBlank { "unnumbered" }}"

    private fun formatSubtitle(bank: String, last4: String, category: String, isCard: Boolean): String =
        buildString {
            append(bank)
            if (last4.isNotBlank()) append(" XX").append(last4)
            if (category.isNotBlank()) {
                append(" · ").append(formatCategoryLabel(category))
            } else if (isCard) {
                append(" · Card")
            }
        }

    private fun formatCategoryLabel(category: String): String =
        category.replace('_', ' ').lowercase(Locale.US).split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } }

    fun encodeInstrumentTag(
        type: TransactionInstrumentType,
        name: String,
        last4: String = ""
    ): String {
        val safeName = name.replace("|", " ").replace("[", " ").replace("]", " ").trim()
        val safeLast4 = if (type == TransactionInstrumentType.PEER_TRANSFER) "" else extractLast4Digits(last4)
        return "[inst:${type.name}|$safeName|$safeLast4]"
    }

    fun parseInstrumentTag(text: String?): ResolvedTransactionInstrument? {
        if (text.isNullOrBlank()) return null
        val match = INSTRUMENT_TAG_REGEX.find(text) ?: return null
        val type = runCatching {
            TransactionInstrumentType.valueOf(match.groupValues[1].uppercase(Locale.US))
        }.getOrNull() ?: return null
        val name = match.groupValues[2].trim()
        val last4 = if (type == TransactionInstrumentType.PEER_TRANSFER) "" else extractLast4Digits(match.groupValues[3])
        return ResolvedTransactionInstrument(type = type, name = name, last4 = last4, isExplicitOverride = true)
    }

    fun stripInstrumentTag(text: String): String =
        INSTRUMENT_TAG_REGEX.replace(text, "").replace(Regex("""\s{2,}"""), " ").trim()

    fun upsertInstrumentTagInNotes(
        notes: String,
        type: TransactionInstrumentType,
        name: String,
        last4: String = ""
    ): String {
        val cleaned = stripInstrumentTag(notes)
        val tag = encodeInstrumentTag(type, name, last4)
        return if (cleaned.isBlank()) tag else "$cleaned $tag"
    }

    fun resolveInstrumentForBankTx(
        tx: BankTransactionRecord,
        linkedDebit: DebitItem? = null,
        linkedIncome: IncomeSource? = null
    ): ResolvedTransactionInstrument {
        val explicit = parseInstrumentTag(linkedDebit?.notes)
            ?: parseInstrumentTag(linkedIncome?.instrumentTag)
            ?: parseInstrumentTag(tx.originalText)
        if (explicit != null) return explicit

        val effectiveCategory = linkedDebit?.category?.takeIf { it.isNotBlank() }
            ?: linkedIncome?.category?.takeIf { it.isNotBlank() }
            ?: tx.category
        val effectiveMerchant = (linkedDebit?.getDisplayTitle()?.takeIf { it.isNotBlank() }
            ?: linkedIncome?.title?.takeIf { it.isNotBlank() }
            ?: tx.merchant.ifBlank { tx.bankName }).trim()
        val last4 = extractLast4(tx.accountNumberLast4, tx.originalText, linkedDebit?.notes.orEmpty())
        val normBank = resolveBankName(tx.bankName, tx.originalText, tx.merchant, linkedDebit?.notes.orEmpty()).ifBlank { "Bank Account" }
        val isBankKnownReal = isKnownBankIssuer(normBank)
        val isFakePersonBank = !isBankKnownReal && (isRepeatedPersonSenderTitle(tx.bankName) || isRepeatedPersonSenderTitle(normBank) || normBank.contains(':'))
        val isP2p = isTransactionP2p(
            tx = tx,
            effectiveCategory = effectiveCategory,
            effectiveMerchant = effectiveMerchant,
            ownedAccountLast4s = emptySet(),
            userDisplayName = "",
            userPhoneDigits = "",
            recentTxs = emptyList()
        )
        val cardKind = detectCardKind(tx, linkedDebit, effectiveCategory, tx.type.equals("CREDIT", true), isPeer = isP2p || isFakePersonBank)
        return when {
            cardKind == PaymentInstrumentKind.CREDIT_CARD ->
                ResolvedTransactionInstrument(TransactionInstrumentType.CREDIT_CARD, normBank, last4)
            cardKind == PaymentInstrumentKind.DEBIT_CARD ->
                ResolvedTransactionInstrument(TransactionInstrumentType.DEBIT_CARD, normBank, last4)
            isP2p || isFakePersonBank -> {
                val peerName = cleanP2pDisplayName(effectiveMerchant).ifBlank { cleanP2pDisplayName(tx.bankName) }.ifBlank { "Peer" }
                ResolvedTransactionInstrument(TransactionInstrumentType.PEER_TRANSFER, peerName, "")
            }
            else -> ResolvedTransactionInstrument(TransactionInstrumentType.BANK_ACCOUNT, normBank, last4)
        }
    }

    fun resolveInstrumentForDebit(
        debit: DebitItem,
        linkedBankTx: BankTransactionRecord? = null
    ): ResolvedTransactionInstrument {
        val explicit = parseInstrumentTag(debit.notes)
            ?: parseInstrumentTag(linkedBankTx?.originalText)
        if (explicit != null) return explicit
        if (linkedBankTx != null) {
            return resolveInstrumentForBankTx(linkedBankTx, linkedDebit = debit)
        }
        val title = debit.getDisplayTitle()
        val last4 = extractLast4("", "", debit.notes, debit.title)
        val notesBank = normalizeBankName(extractBankFromNotes(debit.notes))
        val cardIssuerBank = normalizeBankName(extractBankFromNotes("${debit.notes} ${debit.title}"))
        val strippedText = stripDisclaimerTail("${debit.title} ${debit.notes}")
        val hasAccountRail = ACCOUNT_RAIL_CUE_REGEX.containsMatchIn(strippedText)
        val isCcBill = debit.category.equals("CREDIT_CARD_BILL", ignoreCase = true) ||
            CREDIT_CARD_BILL_CUE_REGEX.containsMatchIn(strippedText)
        val isApprovedLegacyAlert = debit.notes.contains("Approved from", ignoreCase = true)
        val isPeer = debit.category.equals(DebitCategory.PEER_TRANSFER.name, ignoreCase = true) ||
            debit.category.equals("Peer Transfer", ignoreCase = true) ||
            isRepeatedPersonSenderTitle(debit.notes.substringAfter("Approved from ", "").substringBefore(" alert")) ||
            YOU_PREFIX_PEER_REGEX.containsMatchIn(title) ||
            PEER_TEXT_CUE_REGEX.containsMatchIn(strippedText)
        val isFakeBank = notesBank.isNotBlank() && !isKnownBankIssuer(notesBank) && (isRepeatedPersonSenderTitle(notesBank) || notesBank.contains(':'))

        return when {
            !isCcBill && debit.isActualCreditCardTransaction() ->
                ResolvedTransactionInstrument(TransactionInstrumentType.CREDIT_CARD, cardIssuerBank.ifBlank { "Credit Card" }, last4)
            isPeer || isFakeBank -> {
                val peerName = cleanP2pDisplayName(title).ifBlank { "Peer" }
                ResolvedTransactionInstrument(TransactionInstrumentType.PEER_TRANSFER, peerName, "")
            }
            !hasAccountRail && DEBIT_CARD_CUE_REGEX.containsMatchIn(strippedText) ->
                ResolvedTransactionInstrument(TransactionInstrumentType.DEBIT_CARD, cardIssuerBank.ifBlank { "Debit Card" }, last4)
            !isApprovedLegacyAlert && !hasAccountRail && debit.isPaidViaDebitCard ->
                ResolvedTransactionInstrument(TransactionInstrumentType.DEBIT_CARD, cardIssuerBank.ifBlank { "Debit Card" }, last4)
            notesBank.isNotBlank() && isKnownBankIssuer(notesBank) ->
                ResolvedTransactionInstrument(TransactionInstrumentType.BANK_ACCOUNT, notesBank, last4)
            else -> ResolvedTransactionInstrument(TransactionInstrumentType.BANK_ACCOUNT, "Bank", last4)
        }
    }

    fun resolveInstrumentForIncome(
        income: IncomeSource,
        linkedBankTx: BankTransactionRecord? = null
    ): ResolvedTransactionInstrument {
        val explicit = parseInstrumentTag(income.instrumentTag)
            ?: parseInstrumentTag(linkedBankTx?.originalText)
        if (explicit != null) return explicit
        if (linkedBankTx != null) {
            return resolveInstrumentForBankTx(linkedBankTx, linkedIncome = income)
        }
        val text = "${income.title} ${income.name}"
        val bank = resolveBankName("", text)
        val last4 = extractLast4("", text)
        val isPeer = income.category.equals(DebitCategory.PEER_TRANSFER.name, ignoreCase = true) ||
            income.category.equals("Peer Transfer", ignoreCase = true)
        return when {
            isPeer -> ResolvedTransactionInstrument(TransactionInstrumentType.PEER_TRANSFER, cleanP2pDisplayName(income.title.ifBlank { income.name }).ifBlank { "Peer" }, "")
            bank.isNotBlank() -> ResolvedTransactionInstrument(TransactionInstrumentType.BANK_ACCOUNT, bank, last4)
            else -> ResolvedTransactionInstrument(TransactionInstrumentType.BANK_ACCOUNT, "Bank", last4)
        }
    }

    private fun toTitleCase(text: String): String =
        text.split(Regex("""\s+"""))
            .filter { it.isNotBlank() }
            .joinToString(" ") { token ->
                val lower = token.lowercase(Locale.US)
                if (lower == "bank" || lower == "upi") {
                    if (lower == "upi") "UPI" else "Bank"
                } else {
                    lower.replaceFirstChar { it.uppercaseChar() }
                }
            }
}
