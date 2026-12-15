package com.example.gmail

import com.example.merchant247.SavedBillerBrand
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * CRED-inspired Indian Credit Card Statement & Utility Bill email parser.
 *
 * Positive coverage:
 * - Major Indian credit cards (HDFC, ICICI, SBI Card, Axis, Kotak, IDFC First, AU Bank, IndusInd,
 *   RBL, Yes Bank, AmEx, Standard Chartered, HSBC, Federal, OneCard, BoB Card, Canara, Slice)
 * - Utility e-bills (Electricity, Mobile Postpaid, Broadband, Gas, DTH, Water, Insurance, Loan EMI)
 * - Extracts masked last-4 digits (never full PAN), issuer, card variant, network, Total Amount Due,
 *   Minimum Amount Due, Credit Limit, Due Date, and Statement Date.
 * - Cross-reconciles payment confirmation emails against older statements to auto-mark bills PAID.
 *
 * Negative protection:
 * - Ignores OTP / verification / password reset emails.
 * - Ignores promotional / pre-approved card offers and cashback marketing mailers.
 * - Ignores single transaction swipe / UPI spend alerts so swipes never appear as monthly statements.
 * - Treats Rs. 0.00 / Cr credit-balance statements as Paid (no unpaid due).
 */
object GmailBillStatementParser {

    private data class BankRule(
        val key: String,
        val displayName: String,
        val keywords: List<String>,
        val senderDomains: List<String>
    )

    private val BANK_RULES = listOf(
        BankRule("hdfc", "HDFC Bank", listOf("hdfc bank", "hdfcbank", "infinia", "regalia", "millennia", "diners club black", "tata neu hdfc", "swiggy hdfc"), listOf("hdfcbank")),
        BankRule("icici", "ICICI Bank", listOf("icici bank", "icicibank", "amazon pay icici", "coral credit", "rubyx", "sapphiro", "emeralde"), listOf("icicibank")),
        BankRule("sbi", "SBI Card", listOf("sbi card", "sbicard", "simplyclick", "simplysave", "cashback sbi", "sbi elite", "sbi prime"), listOf("sbicard", "sbi.co.in")),
        BankRule("axis", "Axis Bank", listOf("axis bank", "axisbank", "flipkart axis", "airtel axis", "axis magnus", "axis ace", "axis atlas", "axis my zone"), listOf("axisbank")),
        BankRule("kotak", "Kotak Mahindra", listOf("kotak", "kotak mahindra", "league platinum", "zen signature", "white credit card"), listOf("kotak")),
        BankRule("idfc", "IDFC FIRST Bank", listOf("idfc first", "idfcfirst", "first millennia", "first wealth", "first select", "first wow"), listOf("idfcfirstbank")),
        BankRule("au", "AU Small Finance Bank", listOf("au small finance", "au bank", "au lit", "au zenith", "au vetta", "au altura", "au ixigo"), listOf("aubank", "aufin")),
        BankRule("indusind", "IndusInd Bank", listOf("indusind", "legend credit", "pinnacle", "eazydiner indusind"), listOf("indusind")),
        BankRule("amex", "American Express", listOf("american express", "amex", "membership rewards", "platinum travel", "smartearn"), listOf("americanexpress", "aexp")),
        BankRule("rbl", "RBL Bank", listOf("rbl bank", "rblbank", "shoprite", "bajaj finserv rbl", "supercard"), listOf("rblbank")),
        BankRule("yes", "YES Bank", listOf("yes bank", "yesbank", "yes marquee", "yes prosperity", "kiwi yes"), listOf("yesbank")),
        BankRule("sc", "Standard Chartered", listOf("standard chartered", "sc bank", "smart credit card", "ultimate credit card"), listOf("sc.com")),
        BankRule("hsbc", "HSBC", listOf("hsbc", "hsbc live+", "hsbc cashback", "hsbc platinum"), listOf("hsbc")),
        BankRule("federal", "Federal Bank", listOf("federal bank", "scapia", "celesta", "imperio", "signet"), listOf("federalbank")),
        BankRule("onecard", "OneCard", listOf("onecard", "getonecard", "fpl technologies"), listOf("getonecard")),
        BankRule("bob", "BOBCARD", listOf("bobcard", "bob financial", "bank of baroda credit"), listOf("bobfinancial", "bobcard"))
    )

    private val CARD_VARIANTS = listOf(
        "Infinia", "Regalia Gold", "Regalia", "Millennia", "MoneyBack+", "Tata Neu Infinity",
        "Tata Neu Plus", "Swiggy HDFC", "Diners Club Black", "Freedom",
        "Amazon Pay", "Emeralde", "Sapphiro", "Rubyx", "Coral", "MakeMyTrip",
        "SimplyCLICK", "SimplySAVE", "Cashback SBI", "SBI Prime", "SBI Elite", "Octane",
        "Magnus", "Atlas", "ACE", "Flipkart Axis", "Airtel Axis", "My Zone", "Neo", "Rewards",
        "FIRST Wealth", "FIRST Select", "FIRST Millennia", "FIRST Classic", "FIRST WOW",
        "Zenith+", "Zenith", "Vetta", "LIT", "Altura", "Ixigo",
        "Platinum Travel", "SmartEarn", "MRCC", "Gold Charge",
        "OneCard Metal", "OneCard", "Scapia", "Live+", "SuperCard", "Marquee"
    )

    private val OTP_OR_SECURITY_HINTS = listOf(
        "one time password", "one-time password", " otp ", "otp is", "otp for",
        "verification code", "login alert", "password reset", "mpin", "cvv",
        "security alert", "suspicious login"
    )

    private val PROMO_HINTS = listOf(
        "pre-approved", "pre approved", "apply now", "upgrade your card",
        "instant loan offer", "win cashback", "limited period offer",
        "exclusive offer just for you", "get up to", "flat 20% off",
        "flat 10% off", "avail loan on credit card", "convert to emi offer"
    )

    private val SINGLE_SWIPE_ALERT_HINTS = listOf(
        "has been spent on your", "spent rs", "spent inr", "spent ₹",
        "was used for a transaction", "transaction alert", "purchase of rs",
        "purchase of inr", "purchase of ₹", "debited towards upi",
        "upi transaction alert", "atm withdrawal"
    )

    private val STATEMENT_SIGNAL_HINTS = listOf(
        "total amount due", "total due", "minimum amount due", "min amount due",
        "payment due date", "statement summary", "e-statement", "estatement",
        "credit card statement", "monthly statement", "billing cycle",
        "bill is generated", "bill generated", "amount payable", "bill amount",
        "current bill", "due date", "pay by"
    )

    private val PAYMENT_CONFIRMATION_HINTS = listOf(
        "payment received", "thank you for your payment", "payment has been received",
        "payment has been credited", "payment successful", "bill paid successfully",
        "we have received your payment", "credited towards your credit card",
        "credited to your card", "payment confirmation"
    )

    // Indian currency amount regex supporting Rs., INR, ₹, commas (e.g., 1,24,560.50 or 3966)
    private val AMOUNT_TOKEN = """(?:₹|rs\.?|inr)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)"""

    private val TOTAL_DUE_PATTERNS = listOf(
        Regex("""(?:total\s+(?:amount\s+)?due|total\s+payable|amount\s+payable|bill\s+amount|current\s+bill(?:\s+amount)?|net\s+payable|outstanding\s+amount\s+due)\s*[:\-–]?\s*$AMOUNT_TOKEN""", RegexOption.IGNORE_CASE),
        Regex("""(?:total\s+(?:amount\s+)?due|amount\s+payable|bill\s+amount)\s*[:\-–]?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*(?:dr|cr)?""", RegexOption.IGNORE_CASE)
    )

    private val MIN_DUE_PATTERNS = listOf(
        Regex("""(?:minimum\s+(?:amount\s+)?due|min\.?\s+(?:amount\s+)?due|mad)\s*[:\-–]?\s*$AMOUNT_TOKEN""", RegexOption.IGNORE_CASE),
        Regex("""(?:minimum\s+(?:amount\s+)?due|min\.?\s+due)\s*[:\-–]?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)
    )

    private val CREDIT_LIMIT_PATTERNS = listOf(
        Regex("""(?:total\s+)?credit\s+limit\s*[:\-–]?\s*$AMOUNT_TOKEN""", RegexOption.IGNORE_CASE),
        Regex("""(?:total\s+)?credit\s+limit\s*[:\-–]?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)
    )

    private val DUE_DATE_PATTERNS = listOf(
        Regex("""(?:payment\s+due\s+date|due\s+date|pay\s+by|due\s+on|last\s+date\s+to\s+pay)\s*[:\-–]?\s*(\d{1,2}[\s\-/][A-Za-z]{3,9}[\s\-/,]{1,2}\d{2,4})""", RegexOption.IGNORE_CASE),
        Regex("""(?:payment\s+due\s+date|due\s+date|pay\s+by|due\s+on)\s*[:\-–]?\s*([A-Za-z]{3,9}\s+\d{1,2},?\s+\d{4})""", RegexOption.IGNORE_CASE),
        Regex("""(?:payment\s+due\s+date|due\s+date|pay\s+by|due\s+on)\s*[:\-–]?\s*(\d{1,2}[/\-]\d{1,2}[/\-]\d{2,4})""", RegexOption.IGNORE_CASE),
        Regex("""(?:payment\s+due\s+date|due\s+date|pay\s+by|due\s+on)\s*[:\-–]?\s*(\d{4}-\d{2}-\d{2})""", RegexOption.IGNORE_CASE)
    )

    private val STATEMENT_DATE_PATTERNS = listOf(
        Regex("""(?:statement\s+date|bill\s+date|generated\s+on)\s*[:\-–]?\s*(\d{1,2}[\s\-/][A-Za-z]{3,9}[\s\-/,]{1,2}\d{2,4})""", RegexOption.IGNORE_CASE),
        Regex("""(?:statement\s+date|bill\s+date)\s*[:\-–]?\s*(\d{1,2}[/\-]\d{1,2}[/\-]\d{2,4})""", RegexOption.IGNORE_CASE)
    )

    private val CARD_LAST4_PATTERNS = listOf(
        Regex("""(?:ending\s+(?:with|in)?|card\s+(?:no\.?|number)?\s*(?:ending\s*(?:with|in)?)?|xx+|x{2,}|[*]{2,})\s*[- ]?(\d{4})\b""", RegexOption.IGNORE_CASE),
        Regex("""\b\d{4}\s*[xX*]{4,8}\s*(\d{4})\b""")
    )

    private val UTILITY_ACCOUNT_PATTERNS = listOf(
        Regex("""(?:usn|unique\s+service\s+number|consumer\s+(?:no\.?|number|id)|ca\s+no\.?|account\s+(?:no\.?|number|id)|subscriber\s+id|service\s+(?:no\.?|number)|relationship\s+(?:no\.?|number)|policy\s+(?:no\.?|number)|mobile\s+(?:no\.?|number))\s*[:#\-\s]+([A-Za-z0-9]{6,18})""", RegexOption.IGNORE_CASE)
    )

    private val PAID_AMOUNT_PATTERN = Regex(
        """(?:payment\s+of|received\s+(?:a\s+)?payment\s+of|paid|credited)\s+$AMOUNT_TOKEN""",
        RegexOption.IGNORE_CASE
    )

    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val WHITESPACE_REGEX = Regex("""\s+""")

    data class PaymentConfirmation(
        val issuerKey: String,
        val maskedAccount: String,
        val paidAmount: Double?,
        val receivedEpochMs: Long
    )

    /**
     * Strips HTML tags and normalizes whitespace so HTML-only bank statements parse reliably.
     */
    fun cleanEmailText(raw: String): String {
        if (raw.isBlank()) return ""
        val withoutScripts = raw
            .replace(Regex("<style[^>]*>[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<script[^>]*>[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), " ")
        val stripped = HTML_TAG_REGEX.replace(withoutScripts, " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&#8377;", "₹")
            .replace("&inr;", "₹")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
        return WHITESPACE_REGEX.replace(stripped, " ").trim()
    }

    /**
     * Reconciles a batch of Gmail messages into deduplicated Credit Cards & Utility Bills.
     * Newer payment confirmation emails automatically mark older matching statements as paid.
     */
    fun reconcileMessages(messages: List<RawGmailMessage>): List<GmailDetectedBill> {
        val confirmations = mutableListOf<PaymentConfirmation>()
        val statements = mutableListOf<GmailDetectedBill>()

        for (msg in messages) {
            parsePaymentConfirmation(msg)?.let { confirmations += it }
            parseStatementEmail(msg)?.let { statements += it }
        }

        // Deduplicate by bill id keeping the most recent email statement cycle
        val latestById = linkedMapOf<String, GmailDetectedBill>()
        for (stmt in statements.sortedByDescending { it.emailReceivedEpochMs }) {
            val existing = latestById[stmt.id]
            if (existing == null) {
                latestById[stmt.id] = stmt
            } else if (existing.totalAmountDue <= 0.0 && stmt.totalAmountDue > 0.0 &&
                kotlin.math.abs(existing.emailReceivedEpochMs - stmt.emailReceivedEpochMs) < 24L * 3600_000L
            ) {
                latestById[stmt.id] = stmt
            }
        }

        // Reconcile against payment confirmations received AFTER the statement email
        val reconciled = latestById.values.map { bill ->
            val matchingPaid = confirmations.firstOrNull { conf ->
                conf.receivedEpochMs >= bill.emailReceivedEpochMs &&
                    (
                        (bill.cardLast4.isNotBlank() && conf.maskedAccount.endsWith(bill.cardLast4)) ||
                            (bill.maskedAccount.isNotBlank() && conf.maskedAccount.equals(bill.maskedAccount, ignoreCase = true))
                        ) &&
                    (conf.issuerKey.isBlank() || bill.id.contains("_${conf.issuerKey}_", ignoreCase = true))
            }
            if (matchingPaid != null && !bill.isPaid) {
                val paidEnough = matchingPaid.paidAmount == null ||
                    bill.totalAmountDue <= 0.0 ||
                    matchingPaid.paidAmount >= (bill.minimumAmountDue ?: (bill.totalAmountDue * 0.95))
                if (paidEnough) {
                    bill.copy(
                        isPaid = true,
                        paidNote = "Payment confirmation found in Gmail"
                    )
                } else bill
            } else bill
        }

        return reconciled.sortedWith(
            compareBy<GmailDetectedBill>(
                { !it.hasUnpaidDue },
                { it.dueDateEpochMs ?: Long.MAX_VALUE },
                { -it.totalAmountDue }
            )
        )
    }

    fun parsePaymentConfirmation(msg: RawGmailMessage): PaymentConfirmation? {
        val body = cleanEmailText(msg.bodyText.ifBlank { msg.snippet })
        val combined = "${msg.subject} $body"
        val lower = combined.lowercase()
        if (OTP_OR_SECURITY_HINTS.any { lower.contains(it) }) return null
        if (!PAYMENT_CONFIRMATION_HINTS.any { lower.contains(it) }) return null

        val bank = detectBank(msg.from, combined)
        val last4 = extractCardLast4(combined)
        val utilAccount = if (last4.isBlank()) extractUtilityAccount(combined) else ""
        val account = if (last4.isNotBlank()) "XX$last4" else utilAccount
        if (account.isBlank()) return null

        val paidAmt = PAID_AMOUNT_PATTERN.find(combined)?.groupValues?.getOrNull(1)?.let { parseAmount(it) }
        return PaymentConfirmation(
            issuerKey = bank?.key.orEmpty(),
            maskedAccount = account,
            paidAmount = paidAmt,
            receivedEpochMs = msg.internalDateMs
        )
    }

    fun parseStatementEmail(msg: RawGmailMessage): GmailDetectedBill? {
        val body = cleanEmailText(msg.bodyText.ifBlank { msg.snippet })
        val combined = "${msg.subject} $body"
        val lower = combined.lowercase()
        val subjectLower = msg.subject.lowercase()

        // 1. Strict negative filters: OTPs, single swipe alerts, pure promos, payment receipts
        if (OTP_OR_SECURITY_HINTS.any { lower.contains(it) }) return null
        if (SINGLE_SWIPE_ALERT_HINTS.any { lower.contains(it) } &&
            !lower.contains("statement") &&
            !lower.contains("total amount due")
        ) return null
        if (PAYMENT_CONFIRMATION_HINTS.any { subjectLower.contains(it) } &&
            !lower.contains("total amount due")
        ) return null

        val hasStatementSignal = STATEMENT_SIGNAL_HINTS.any { lower.contains(it) }
        if (!hasStatementSignal) return null
        if (PROMO_HINTS.any { lower.contains(it) } &&
            !lower.contains("total amount due") &&
            !lower.contains("payment due date") &&
            !lower.contains("statement")
        ) return null

        // 2. Determine whether this is a Credit Card statement or Utility Bill
        val bank = detectBank(msg.from, combined)
        val isCreditCardContext = lower.contains("credit card") ||
            lower.contains("minimum amount due") ||
            lower.contains("min amount due") ||
            lower.contains("credit limit") ||
            (bank != null && (lower.contains("card") || lower.contains("statement")))

        if (isCreditCardContext && bank != null) {
            return buildCreditCardStatement(msg, bank, combined, lower)
        }

        return buildUtilityBillStatement(msg, combined, lower)
    }

    private fun buildCreditCardStatement(
        msg: RawGmailMessage,
        bank: BankRule,
        combined: String,
        lower: String
    ): GmailDetectedBill? {
        val last4 = extractCardLast4(combined)
        val totalDueRaw = extractFirstAmount(TOTAL_DUE_PATTERNS, combined)
        val minDue = extractFirstAmount(MIN_DUE_PATTERNS, combined)
        val creditLimit = extractFirstAmount(CREDIT_LIMIT_PATTERNS, combined)
        val dueDateStr = extractFirstGroup(DUE_DATE_PATTERNS, combined)
        val stmtDateStr = extractFirstGroup(STATEMENT_DATE_PATTERNS, combined)

        // Require at least a total due amount (including explicit 0.00) or card last4 + due date
        if (totalDueRaw == null && (last4.isBlank() || dueDateStr.isBlank())) return null

        val isCreditBalance = Regex("""(?:total\s+(?:amount\s+)?due[^.\n]{0,30}\bcr\b|no\s+payment\s+due|nil\s+due)""", RegexOption.IGNORE_CASE)
            .containsMatchIn(combined)
        val normalizedDue = when {
            isCreditBalance -> 0.0
            totalDueRaw != null && totalDueRaw >= 0.0 -> totalDueRaw
            else -> 0.0
        }
        val isZeroOrPaid = isCreditBalance || normalizedDue <= 0.0
        val maskedAcc = if (last4.isNotBlank()) "XX$last4" else "CARD"
        val variant = detectCardVariant(combined) ?: "Credit Card"
        val network = detectCardNetwork(lower)
        val dueEpoch = parseDueDateEpochMs(dueDateStr)

        return GmailDetectedBill(
            id = "gmail_cc_${bank.key}_${last4.ifBlank { "primary" }}",
            billType = GmailBillType.CREDIT_CARD,
            issuerName = bank.displayName,
            cardVariant = variant,
            maskedAccount = maskedAcc,
            cardLast4 = last4,
            cardNetwork = network,
            categoryLabel = "Credit Card",
            bbpsCategoryHint = "Credit Card",
            brand = SavedBillerBrand.CREDIT_CARD,
            totalAmountDue = normalizedDue,
            minimumAmountDue = minDue?.takeIf { it > 0.0 && it <= normalizedDue },
            creditLimit = creditLimit?.takeIf { it > 0.0 },
            dueDateText = formatNormalizedDueDate(dueDateStr, dueEpoch),
            dueDateEpochMs = dueEpoch,
            statementDateText = stmtDateStr,
            emailSubject = msg.subject.trim().take(90),
            senderEmail = msg.from.trim().take(80),
            sourceMessageId = msg.messageId,
            emailReceivedEpochMs = msg.internalDateMs,
            isPaid = isZeroOrPaid,
            paidNote = if (isZeroOrPaid) "No payment due on statement" else ""
        )
    }

    private fun buildUtilityBillStatement(
        msg: RawGmailMessage,
        combined: String,
        lower: String
    ): GmailDetectedBill? {
        val (issuer, category, hint, brand) = detectUtilityProvider(msg.from, lower) ?: return null
        val totalDue = extractFirstAmount(TOTAL_DUE_PATTERNS, combined) ?: return null
        val dueDateStr = extractFirstGroup(DUE_DATE_PATTERNS, combined)
        val stmtDateStr = extractFirstGroup(STATEMENT_DATE_PATTERNS, combined)
        val account = extractUtilityAccount(combined)
        val dueEpoch = parseDueDateEpochMs(dueDateStr)
        val isZeroOrPaid = totalDue <= 0.0
        val cleanKey = issuer.lowercase().replace(Regex("[^a-z0-9]"), "").take(12)
        val accKey = account.ifBlank { "bill" }

        return GmailDetectedBill(
            id = "gmail_bill_${cleanKey}_$accKey",
            billType = GmailBillType.UTILITY_BILL,
            issuerName = issuer,
            cardVariant = category,
            maskedAccount = account.ifBlank { issuer },
            cardLast4 = "",
            cardNetwork = CardNetwork.UNKNOWN,
            categoryLabel = category,
            bbpsCategoryHint = hint,
            brand = brand,
            totalAmountDue = totalDue.coerceAtLeast(0.0),
            minimumAmountDue = null,
            creditLimit = null,
            dueDateText = formatNormalizedDueDate(dueDateStr, dueEpoch),
            dueDateEpochMs = dueEpoch,
            statementDateText = stmtDateStr,
            emailSubject = msg.subject.trim().take(90),
            senderEmail = msg.from.trim().take(80),
            sourceMessageId = msg.messageId,
            emailReceivedEpochMs = msg.internalDateMs,
            isPaid = isZeroOrPaid,
            paidNote = if (isZeroOrPaid) "No bill due" else ""
        )
    }

    private data class UtilityMatch(
        val issuer: String,
        val category: String,
        val hint: String,
        val brand: SavedBillerBrand
    )

    private fun detectUtilityProvider(from: String, lower: String): UtilityMatch? {
        val fromLower = from.lowercase()
        val target = "$fromLower $lower"
        return when {
            target.contains("tgspdcl") || target.contains("tsspdcl") ->
                UtilityMatch("TGSPDCL Electricity", "Electricity", "Electricity", SavedBillerBrand.ELECTRICITY)
            target.contains("bescom") ->
                UtilityMatch("BESCOM Electricity", "Electricity", "Electricity", SavedBillerBrand.ELECTRICITY)
            target.contains("tata power") || target.contains("tatapower") ->
                UtilityMatch("Tata Power", "Electricity", "Electricity", SavedBillerBrand.ELECTRICITY)
            target.contains("adani electricity") ->
                UtilityMatch("Adani Electricity", "Electricity", "Electricity", SavedBillerBrand.ELECTRICITY)
            target.contains("msedcl") || target.contains("mahavitaran") ->
                UtilityMatch("MSEDCL Electricity", "Electricity", "Electricity", SavedBillerBrand.ELECTRICITY)
            target.contains("electricity bill") || target.contains("power bill") ->
                UtilityMatch("Electricity Bill", "Electricity", "Electricity", SavedBillerBrand.ELECTRICITY)
            target.contains("airtel") && (target.contains("broadband") || target.contains("xstream") || target.contains("fiber")) ->
                UtilityMatch("Airtel Xstream Fiber", "Broadband", "Broadband", SavedBillerBrand.BROADBAND)
            target.contains("airtel") && (target.contains("postpaid") || target.contains("mobile bill")) ->
                UtilityMatch("Airtel Postpaid", "Mobile Postpaid", "Postpaid", SavedBillerBrand.POSTPAID)
            target.contains("jiofiber") || target.contains("jio fiber") || target.contains("jio airfiber") ->
                UtilityMatch("JioFiber", "Broadband", "Broadband", SavedBillerBrand.BROADBAND)
            target.contains("jio") && target.contains("postpaid") ->
                UtilityMatch("Jio Postpaid", "Mobile Postpaid", "Postpaid", SavedBillerBrand.POSTPAID)
            target.contains("actcorp") || target.contains("act fibernet") ->
                UtilityMatch("ACT Fibernet", "Broadband", "Broadband", SavedBillerBrand.BROADBAND)
            target.contains("vodafone") || target.contains("myvi") || target.contains("vi postpaid") ->
                UtilityMatch("Vi Postpaid", "Mobile Postpaid", "Postpaid", SavedBillerBrand.POSTPAID)
            target.contains("mahanagar gas") || target.contains("indraprastha gas") ||
                target.contains("bhagyanagar gas") || target.contains("adani total gas") ||
                target.contains("piped gas") || target.contains("gas bill") ->
                UtilityMatch("Piped Gas Bill", "Gas", "Gas", SavedBillerBrand.GAS)
            target.contains("licindia") || target.contains("insurance premium") || target.contains("policy renewal") ->
                UtilityMatch("Insurance Premium", "Insurance", "Insurance", SavedBillerBrand.INSURANCE)
            target.contains("tata play") || target.contains("tatasky") || target.contains("dish tv") ->
                UtilityMatch("DTH Bill", "DTH", "DTH", SavedBillerBrand.DTH)
            else -> null
        }
    }

    private fun detectBank(from: String, combined: String): BankRule? {
        val fromLower = from.lowercase()
        val combinedLower = combined.lowercase()
        // Prioritize sender domain match first (most authoritative!)
        BANK_RULES.firstOrNull { rule ->
            rule.senderDomains.any { domain -> fromLower.contains(domain) }
        }?.let { return it }

        return BANK_RULES.firstOrNull { rule ->
            rule.keywords.any { kw -> combinedLower.contains(kw) }
        }
    }

    private fun detectCardVariant(text: String): String? =
        CARD_VARIANTS.firstOrNull { variant -> text.contains(variant, ignoreCase = true) }

    private fun detectCardNetwork(lower: String): CardNetwork = when {
        lower.contains("american express") || lower.contains("amex") -> CardNetwork.AMEX
        lower.contains("diners") -> CardNetwork.DINERS
        lower.contains("rupay") -> CardNetwork.RUPAY
        lower.contains("mastercard") || lower.contains("master card") -> CardNetwork.MASTERCARD
        lower.contains("visa") -> CardNetwork.VISA
        else -> CardNetwork.UNKNOWN
    }

    fun extractCardLast4(text: String): String {
        for (regex in CARD_LAST4_PATTERNS) {
            val found = regex.find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (found.length == 4 && found.all { it.isDigit() }) {
                val yr = found.toIntOrNull()
                // Avoid mis-parsing calendar years (e.g. 2024..2030) when matched weakly
                if (yr == null || yr !in 2020..2035 || text.contains("xx$found", ignoreCase = true) || text.contains("ending $found", ignoreCase = true) || text.contains("ending with $found", ignoreCase = true)) {
                    return found
                }
            }
        }
        return ""
    }

    private fun extractUtilityAccount(text: String): String {
        for (regex in UTILITY_ACCOUNT_PATTERNS) {
            val found = regex.find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (found.length >= 6 && found.any { it.isDigit() }) {
                return found
            }
        }
        return ""
    }

    private fun extractFirstAmount(patterns: List<Regex>, text: String): Double? {
        for (regex in patterns) {
            val match = regex.find(text) ?: continue
            val raw = match.groupValues.getOrNull(1) ?: continue
            parseAmount(raw)?.let { return it }
        }
        return null
    }

    private fun parseAmount(raw: String): Double? {
        val cleaned = raw.replace(",", "").trim()
        return cleaned.toDoubleOrNull()
    }

    private fun extractFirstGroup(patterns: List<Regex>, text: String): String {
        for (regex in patterns) {
            val found = regex.find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (found.isNotBlank()) return found
        }
        return ""
    }

    fun parseDueDateEpochMs(rawDate: String): Long? {
        val clean = rawDate.trim().replace(",", " ").replace(Regex("\\s+"), " ")
        if (clean.isBlank()) return null
        val formats = listOf(
            "dd MMM yyyy",
            "d MMM yyyy",
            "dd-MMM-yyyy",
            "d-MMM-yyyy",
            "dd MMM yy",
            "dd-MMM-yy",
            "dd MMMM yyyy",
            "d MMMM yyyy",
            "MMM dd yyyy",
            "MMMM dd yyyy",
            "dd/MM/yyyy",
            "dd-MM-yyyy",
            "dd/MM/yy",
            "dd-MM-yy",
            "yyyy-MM-dd"
        )
        for (pattern in formats) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    isLenient = false
                    timeZone = TimeZone.getTimeZone("Asia/Kolkata")
                }
                val parsed = sdf.parse(clean) ?: continue
                val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
                    time = parsed
                    // End of due day so same-day bills aren't flagged overdue prematurely
                    set(Calendar.HOUR_OF_DAY, 23)
                    set(Calendar.MINUTE, 59)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                if (cal.get(Calendar.YEAR) in 2020..2040) {
                    return cal.timeInMillis
                }
            } catch (_: Exception) {
                // Try next format
            }
        }
        return null
    }

    private fun formatNormalizedDueDate(raw: String, epochMs: Long?): String {
        if (epochMs != null) {
            val sdf = SimpleDateFormat("dd MMM yyyy", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Kolkata")
            }
            return sdf.format(epochMs)
        }
        return raw.trim()
    }
}
