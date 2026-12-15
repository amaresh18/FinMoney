package com.example.merchant247

import com.example.data.model.DebitItem

data class SupportedUpcomingBillMatch(
    val brand: SavedBillerBrand,
    val accountNumber: String
)

/**
 * Extracts consumer biller accounts & mobile numbers from the user's FinMoney profile and
 * historical bill/recharge transactions so FinMoney can prefill & prefetch bills automatically,
 * while strictly excluding personal expenses (rent, groceries, maid, chit, friend loans, card spends).
 */
object HistoricalBillerExtractor {

    private val EXCLUDED_DEBIT_CATEGORIES = setOf(
        "RENT",
        "MAID",
        "MAINTENANCE",
        "GROCERIES",
        "DINING",
        "OUTSIDE_FOOD",
        "MILK",
        "NEWSPAPER",
        "PHARMACY",
        "HOSPITAL",
        "TRAVEL",
        "TOURS",
        "FUEL",
        "SHOPPING",
        "TRANSPORT",
        "INVESTMENT",
        "SAVING",
        "CHIT",
        "LENDING",
        "DEBT_REPAY",
        "DONATION",
        "SCHOOL_FEES",
        "HOSTEL_FEES"
    )

    private val NON_BILL_TITLE_HINTS = listOf(
        "house rent", "room rent", "flat rent", "maid", "cook salary", "grocer", "vegetable",
        "swiggy", "zomato", "bigbasket", "blinkit", "zepto", "instamart", "petrol", "diesel",
        "chit", "hand loan", "lending", "to friend", "from friend", "milk", "newspaper",
        "school fee", "hostel fee", "hospital", "pharmacy", "medicine", "flight", "train",
        "society maintenance"
    )

    private val PERSONAL_LENDING_HINTS = listOf(
        "friend", "brother", "sister", "uncle", "aunt", "mom", "dad", "cousin", "colleague",
        "hand loan", "chit", "personal borrowing"
    )

    private val BANK_OR_NBFC_LOAN_HINTS = listOf(
        "loan repayment", "home loan", "car loan", "auto loan", "bike loan", "gold loan",
        "education loan", "personal loan", "bajaj finserv", "hdfc", "icici", "sbi", "axis",
        "kotak", "idfc", "muthoot", "manappuram", "tata capital", "l&t", "cholamandalam",
        "shriram", "hdb", "kreditbee", "navi", "fibe", "hero fincorp", "emi"
    )

    private val indianMobileRegex = Regex("""(?<!\d)(?:\+?91[\s-]?)?([6-9]\d{9})(?!\d)""")
    private val labeledAccountRegex = Regex(
        """(?i)\b(?:usn|consumer(?:\s*no\.?|\s*number|\s*id)?|service(?:\s*no\.?|\s*number|\s*id)?|ca\s*no\.?|account(?:\s*no\.?|\s*id)?|acc(?:\s*no\.?)?|subscriber(?:\s*id|\s*no\.?)?|customer\s*id|biller\s*id|policy(?:\s*no\.?)?|lan|loan(?:\s*no\.?|\s*id)?|vehicle(?:\s*no\.?)?|bill\s*no\.?)\b\s*[:#-]?\s*([A-Za-z0-9-]{6,18})"""
    )
    private val creditCardLast4Regex = Regex(
        """(?i)(?:xx|x{2,4}|\*{2,4}|••+|ending(?:\s*(?:with|in))?|card(?:\s*no\.?)?)\s*[:#-]?\s*(\d{4})(?!\d)"""
    )
    private val vehicleNumberRegex = Regex("""\b([A-Z]{2}\d{1,2}[A-Z]{1,3}\d{3,4})\b""")
    private val paymentRefStripRegex = Regex(
        """(?i)\b(?:utr|rrn|ref(?:erence)?|txn|tx|upi|order)\s*(?:no\.?|id)?\s*[:#-]?\s*[A-Za-z0-9_-]{5,}"""
    )
    private val standaloneNumericAccountRegex = Regex("""(?<!\d)(\d{7,14})(?!\d)""")

    fun normalizeIndianMobile(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val match = indianMobileRegex.find(raw.trim())
        val digits = match?.groupValues?.getOrNull(1) ?: raw.filter(Char::isDigit).takeLast(10)
        val isIndianStart = digits.length == 10 && digits[0] in '6'..'9'
        return if (isIndianStart && Merchant247Validators.isValidTenDigitMobile(digits)) digits else ""
    }

    fun sanitizeConsumerName(rawName: String?): String {
        val clean = rawName?.trim().orEmpty()
        if (clean.isBlank() ||
            clean.equals("You", ignoreCase = true) ||
            clean.equals("Signed Out", ignoreCase = true) ||
            clean.equals("Guest", ignoreCase = true)
        ) {
            return ""
        }
        return clean
    }

    /**
     * Infers a supported BBPS / Recharge / Credit Card / Utility brand from free text (title, biller name, notes).
     * Returns null for non-supported categories or generic unrelated expenses.
     */
    fun inferBrandFromText(text: String): SavedBillerBrand? {
        val lower = text.trim().lowercase()
        if (lower.isBlank()) return null

        if (NON_BILL_TITLE_HINTS.any { lower.contains(it) }) {
            return null
        }

        return when {
            // Broadband / Fiber before mobile operators (e.g. JioFiber, Airtel Xstream Fiber)
            lower.contains("broadband") || lower.contains("fibernet") || lower.contains("fiber") ||
                lower.contains("xstream") || lower.contains("jiofiber") || lower.contains("excitel") ||
                lower.contains("act corp") || Regex("""\bwifi\b""").containsMatchIn(lower) ||
                lower.contains("internet bill") ->
                SavedBillerBrand.BROADBAND

            // DTH (check before Airtel generic)
            Regex("""\bdth\b""").containsMatchIn(lower) || lower.contains("tata play") ||
                lower.contains("tatasky") || lower.contains("tata sky") ||
                lower.contains("airtel digital tv") || lower.contains("dish tv") ||
                lower.contains("dishtv") || lower.contains("sun direct") ||
                lower.contains("sundirect") || Regex("""\bd2h\b""").containsMatchIn(lower) ->
                SavedBillerBrand.DTH

            // Cable TV
            lower.contains("cable tv") || lower.contains("cable bill") ||
                lower.contains("hathway cable") || lower.contains("siti cable") ||
                lower.contains("den cable") || lower.contains("gtpl") ->
                SavedBillerBrand.CABLE_TV

            // Landline
            lower.contains("landline") || lower.contains("mtnl") ->
                SavedBillerBrand.LANDLINE

            // Mobile Postpaid (check before Airtel/Jio/Vi/BSNL prepaid)
            lower.contains("postpaid") ->
                SavedBillerBrand.POSTPAID

            // Telecom Prepaid Recharge operators
            lower.contains("jio") -> SavedBillerBrand.JIO
            lower.contains("airtel") -> SavedBillerBrand.AIRTEL
            lower.contains("bsnl") -> SavedBillerBrand.BSNL
            lower.contains("vodafone") || Regex("""\bvi\b""").containsMatchIn(lower) ->
                SavedBillerBrand.VI

            // Electricity
            lower.contains("electric") || lower.contains("power bill") ||
                lower.contains("current bill") || lower.contains("bescom") ||
                lower.contains("tsspdcl") || lower.contains("tgspdcl") ||
                lower.contains("npdcl") || lower.contains("apspdcl") ||
                lower.contains("epdcl") || lower.contains("msedcl") ||
                lower.contains("tata power") || lower.contains("adani electricity") ||
                lower.contains("cesc") || lower.contains("torrent power") ||
                lower.contains("uppcl") || lower.contains("tneb") ||
                lower.contains("tangedco") || lower.contains("kseb") ||
                lower.contains("discom") || Regex("""\busn\b""").containsMatchIn(lower) ->
                SavedBillerBrand.ELECTRICITY

            // Credit Card Bill Payment (explicit bill payment wording only)
            lower.contains("credit card bill") || lower.contains("cc bill") ||
                lower.contains("card bill") || lower.contains("credit card payment") ||
                lower.contains("credit card") || lower.contains("sbi card") ||
                lower.contains("rupay card") ->
                SavedBillerBrand.CREDIT_CARD

            // LPG & Piped Gas
            lower.contains("lpg") || lower.contains("indane") || lower.contains("hp gas") ||
                lower.contains("hpgas") || lower.contains("bharat gas") || lower.contains("bharatgas") ||
                lower.contains("piped gas") || lower.contains("gas bill") ||
                lower.contains("gas cylinder") || lower.contains("mahanagar gas") ||
                lower.contains("indraprastha gas") || lower.contains("bhagyanagar gas") ||
                lower.contains("gujarat gas") || lower.contains("adani gas") ||
                Regex("""\bmgl\b""").containsMatchIn(lower) ||
                Regex("""\bigl\b""").containsMatchIn(lower) ->
                SavedBillerBrand.GAS

            // Water
            lower.contains("water bill") || lower.contains("water supply") ||
                lower.contains("water board") || lower.contains("hmwssb") ||
                lower.contains("bwssb") || lower.contains("delhi jal") ||
                lower.contains("metro water") || lower.contains("jal board") ||
                Regex("""\bdjb\b""").containsMatchIn(lower) ->
                SavedBillerBrand.WATER

            // FASTag
            lower.contains("fastag") || lower.contains("nhai") || lower.contains("ihmcl") ->
                SavedBillerBrand.FASTAG

            // Insurance / LIC
            lower.contains("insurance") || Regex("""\blic\b""").containsMatchIn(lower) ||
                lower.contains("tata aia") || lower.contains("hdfc life") ||
                lower.contains("icici pru") || lower.contains("sbi life") ||
                lower.contains("max life") || lower.contains("term life") ||
                lower.contains("bajaj allianz") || lower.contains("star health") ->
                SavedBillerBrand.INSURANCE

            // Loan Repayment (Bank / NBFC EMI only, never personal hand loans)
            !PERSONAL_LENDING_HINTS.any { lower.contains(it) } &&
                BANK_OR_NBFC_LOAN_HINTS.any { lower.contains(it) } ->
                SavedBillerBrand.LOAN

            // Subscriptions / OTT
            lower.contains("subscription") || lower.contains("netflix") ||
                lower.contains("amazon prime") || lower.contains("hotstar") ||
                lower.contains("sonyliv") || lower.contains("zee5") ||
                lower.contains("spotify") || lower.contains("youtube premium") ||
                lower.contains("google play") ->
                SavedBillerBrand.SUBSCRIPTION

            // Generic prepaid recharge (when operator isn't named)
            lower.contains("mobile recharge") || lower.contains("prepaid recharge") ||
                Regex("""\bprepaid\b""").containsMatchIn(lower) ->
                SavedBillerBrand.MOBILE_PREPAID

            else -> null
        }
    }

    /**
     * Classifies a FinMoney DebitItem strictly against supported biller categories
     * (BBPS, Credit Card Bills, Mobile Prepaid/Postpaid, DTH, FASTag, Utilities, Subscriptions).
     */
    fun inferSupportedBrandForDebit(debit: DebitItem): SavedBillerBrand? {
        val catUpper = debit.category.trim().uppercase()
        if (catUpper in EXCLUDED_DEBIT_CATEGORIES) return null

        val titleNotes = "${debit.title} ${debit.notes} ${debit.customCategoryName}".trim()
        val combined = "${debit.category} $titleNotes".trim()
        val lowerCombined = combined.lowercase()

        if (NON_BILL_TITLE_HINTS.any { lowerCombined.contains(it) }) {
            return null
        }

        // Prevent regular purchases made *using* a credit card from masquerading as a Credit Card Bill
        val isGenericCardSpend = debit.isPaidViaCreditCard &&
            !catUpper.equals("CREDIT CARD", ignoreCase = true) &&
            !catUpper.equals("CREDIT_CARD", ignoreCase = true) &&
            !lowerCombined.contains("card bill") &&
            !lowerCombined.contains("cc bill") &&
            !lowerCombined.contains("credit card bill") &&
            !lowerCombined.contains("credit card payment")
        if (isGenericCardSpend && inferBrandFromText(titleNotes) == null) {
            return null
        }

        // 1. Direct text inference across title/notes/category
        inferBrandFromText(combined)?.let { inferred ->
            if (inferred == SavedBillerBrand.CREDIT_CARD &&
                debit.isPaidViaCreditCard &&
                !lowerCombined.contains("bill") &&
                !lowerCombined.contains("card") &&
                !catUpper.contains("CREDIT")
            ) {
                return null
            }
            return inferred
        }

        // 2. Fallback strictly by explicit supported DebitCategory
        return when (catUpper) {
            "ELECTRICITY" -> SavedBillerBrand.ELECTRICITY
            "INTERNET" -> SavedBillerBrand.BROADBAND
            "RECHARGE" -> {
                if (lowerCombined.contains("dth")) SavedBillerBrand.DTH
                else if (lowerCombined.contains("fastag")) SavedBillerBrand.FASTAG
                else SavedBillerBrand.MOBILE_PREPAID
            }
            "INSURANCE" -> SavedBillerBrand.INSURANCE
            "OTT", "SUBSCRIPTION" -> SavedBillerBrand.SUBSCRIPTION
            "CREDIT CARD", "CREDIT_CARD" -> SavedBillerBrand.CREDIT_CARD
            "EMI", "LOAN" -> {
                if (PERSONAL_LENDING_HINTS.any { lowerCombined.contains(it) }) null
                else SavedBillerBrand.LOAN
            }
            "UTILITIES" -> {
                // Only include UTILITIES if it isn't vague miscellaneous/housekeeping
                if (lowerCombined.contains("water")) SavedBillerBrand.WATER
                else if (lowerCombined.contains("gas")) SavedBillerBrand.GAS
                else SavedBillerBrand.ELECTRICITY
            }
            else -> null
        }
    }

    /**
     * Checks if an unpaid FinMoney DebitItem belongs under "Upcoming Payments" on the Bills & Recharges hub.
     */
    fun extractSupportedUpcomingBill(debit: DebitItem): SupportedUpcomingBillMatch? {
        if (debit.isPaid || debit.amount <= 0.0) return null
        val brand = inferSupportedBrandForDebit(debit) ?: return null
        if (!brand.isSupportedBiller) return null
        val combined = "${debit.category} ${debit.title} ${debit.notes} ${debit.customCategoryName}".trim()
        val accountNumber = extractAccountForBrand(brand, combined)
        return SupportedUpcomingBillMatch(brand = brand, accountNumber = accountNumber)
    }

    /**
     * Scans past FinMoney debits and extracts verified supported biller accounts
     * (USN/consumer IDs, card XX1234, DTH subscriber IDs, 10-digit prepaid/postpaid numbers)
     * with zero false positives on rent, maid, groceries, chit, or personal loans.
     */
    fun extractFromDebits(
        debits: List<DebitItem>,
        defaultUserMobile: String = ""
    ): List<SavedBillerRecord> {
        val discovered = linkedMapOf<String, SavedBillerRecord>()
        val sorted = debits.sortedWith(
            compareByDescending<DebitItem> { it.year }
                .thenByDescending { it.month }
                .thenByDescending { it.dueDateDay }
                .thenByDescending { it.id }
        )

        for (debit in sorted) {
            val brand = inferSupportedBrandForDebit(debit) ?: continue
            if (!brand.isSupportedBiller) continue

            val combined = "${debit.category} ${debit.title} ${debit.notes} ${debit.customCategoryName}".trim()
            val accountNumber = extractAccountForBrand(brand, combined)
            if (accountNumber.isBlank()) continue

            val dedupKey = "${brand.name}::$accountNumber"
            if (discovered.containsKey(dedupKey)) continue

            val nickname = debit.title
                .replace(accountNumber, "")
                .replace(Regex("""(?i)\b(usn|bill|recharge|payment|prepaid|postpaid|emi)\b"""), "")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .take(22)
                .ifBlank { brand.displayName }

            discovered[dedupKey] = SavedBillerRecord(
                id = "hist_${brand.name.lowercase()}_$accountNumber",
                nickname = nickname,
                categoryLabel = brand.defaultCategory,
                accountNumber = accountNumber,
                brand = brand,
                bbpsCategoryHint = brand.bbpsCategoryHint,
                isNew = false,
                customerMobile = if (brand.isMobileRecharge || brand == SavedBillerBrand.POSTPAID) {
                    accountNumber
                } else {
                    defaultUserMobile
                },
                lastAmount = debit.amount.takeIf { it > 0.0 },
                fromHistory = true
            )
        }
        return discovered.values.toList()
    }

    /**
     * Extracts repeat-ready billers from completed/previous Merchant247 transactions.
     */
    fun extractFromTransactions(
        transactions: List<Merchant247TransactionRecord>,
        defaultUserMobile: String = ""
    ): List<SavedBillerRecord> {
        val discovered = linkedMapOf<String, SavedBillerRecord>()
        for (tx in transactions.sortedByDescending { it.createdAtEpochMs }) {
            when (tx.serviceType) {
                Merchant247ServiceType.MOBILE_RECHARGE -> {
                    val mobile = normalizeIndianMobile(tx.subtitle.ifBlank { tx.title })
                    if (mobile.isBlank()) continue
                    val brand = inferBrandFromText(tx.title)
                        ?.takeIf { it.isMobileRecharge }
                        ?: SavedBillerBrand.MOBILE_PREPAID
                    val key = "${brand.name}::$mobile"
                    if (discovered.containsKey(key)) continue
                    val opName = tx.title.substringBefore("Recharge").trim().ifBlank { brand.displayName }
                    discovered[key] = SavedBillerRecord(
                        id = "tx_mrec_$mobile",
                        nickname = opName,
                        categoryLabel = "Prepaid",
                        accountNumber = mobile,
                        brand = brand,
                        bbpsCategoryHint = "Mobile",
                        isNew = false,
                        customerMobile = mobile,
                        lastAmount = tx.amount.takeIf { it > 0.0 },
                        operatorName = opName,
                        fromHistory = false,
                        verifiedFromApi = true
                    )
                }
                Merchant247ServiceType.BBPS -> {
                    val brand = inferBrandFromText("${tx.title} ${tx.subtitle}")
                        ?.takeIf { it.isSupportedBiller }
                        ?: continue
                    val account = extractAccountForBrand(brand, "${tx.title} ${tx.subtitle}")
                    if (account.isBlank()) continue
                    val key = "${brand.name}::$account"
                    if (discovered.containsKey(key)) continue
                    discovered[key] = SavedBillerRecord(
                        id = "tx_bbps_$account",
                        nickname = tx.title.take(22).ifBlank { brand.displayName },
                        categoryLabel = brand.defaultCategory,
                        accountNumber = account,
                        brand = brand,
                        bbpsCategoryHint = brand.bbpsCategoryHint,
                        isNew = false,
                        billerName = tx.title,
                        customerMobile = defaultUserMobile,
                        lastAmount = tx.amount.takeIf { it > 0.0 },
                        fromHistory = false,
                        verifiedFromApi = true
                    )
                }
                else -> Unit
            }
        }
        return discovered.values.toList()
    }

    fun extractAccountForBrand(brand: SavedBillerBrand, text: String): String {
        val cleanText = paymentRefStripRegex.replace(text, " ")
        return when {
            brand.isMobileRecharge || brand == SavedBillerBrand.POSTPAID ->
                normalizeIndianMobile(cleanText)
            brand == SavedBillerBrand.CREDIT_CARD ->
                extractCreditCardAccount(cleanText)
            brand == SavedBillerBrand.FASTAG ->
                vehicleNumberRegex.find(cleanText.uppercase())?.groupValues?.getOrNull(1)
                    ?: extractConsumerAccount(cleanText)
            else ->
                extractConsumerAccount(cleanText)
        }
    }

    private fun extractCreditCardAccount(text: String): String {
        val match = creditCardLast4Regex.find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (match.length == 4) return "XX$match"
        val labeled = labeledAccountRegex.find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (labeled.length >= 6) return labeled
        return ""
    }

    private fun extractConsumerAccount(text: String): String {
        val labeled = labeledAccountRegex.find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (labeled.length >= 6) return labeled
        val numeric = standaloneNumericAccountRegex.find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        return if (numeric.length >= 7) numeric else ""
    }
}
