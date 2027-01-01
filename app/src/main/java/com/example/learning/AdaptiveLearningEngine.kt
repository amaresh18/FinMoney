package com.example.learning

import android.content.Context
import android.util.Log
import com.example.data.bank.BankTransactionParser
import com.example.data.bank.BankTxType
import com.example.data.bank.MerchantEnrichmentEngine
import com.example.data.bank.ParsedBankTransaction
import com.example.data.local.AppDatabase
import com.example.data.local.FinMoneyDao
import com.example.data.model.BankTransactionRecord
import com.example.data.model.DebitCategory
import com.example.data.model.DebitItem
import com.example.data.model.IncomeCategory
import com.example.data.model.LearnedTransactionRule
import com.example.data.model.getDisplayTitle
import com.example.data.model.getTagList
import com.example.service.ai.OnDeviceGenAiLlmEngine
import com.example.service.ai.OnDeviceMessageSlmEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Precision Self-Learning Engine for automated expense intelligence and noise suppression:
 * 1. Extracts the true counterparty/payee from transaction message content (never from bank names,
 *    generic payment rails, or accidental substrings like "via" -> "vi" or "credit" -> "cred").
 * 2. Remembers user edits (category, title, custom category, tags) keyed to the ORIGINAL counterparty
 *    so future transactions to the same payee auto-categorize and auto-rename accurately.
 * 3. Never applies a rule to unrelated outgoing payments or generic/unidentified transactions.
 * 4. Automatically detects and purges legacy poisoned rules (e.g. "vi", "hdfcbank", "upi") so
 *    existing devices recover immediately.
 */
object AdaptiveLearningEngine {

    private const val TAG = "AdaptiveLearningEngine"
    private val scope = CoroutineScope(Dispatchers.IO)
    private val sanitizedUsers = ConcurrentHashMap.newKeySet<String>()

    data class EvaluationResult(
        val isSuppressed: Boolean = false,
        val suppressionReason: String? = null,
        val enhancedTx: ParsedBankTransaction? = null,
        val matchedRule: LearnedTransactionRule? = null
    )

    // Unambiguous major consumer brands matched strictly on word boundaries
    private val KNOWN_BRAND_ALIASES: List<Pair<String, List<String>>> = listOf(
        "swiggy" to listOf("swiggy", "bundl technologies", "swiggypay", "swiggydineout"),
        "zomato" to listOf("zomato"),
        "uber" to listOf("uber"),
        "ola" to listOf("ola", "olacabs", "ani technologies"),
        "blinkit" to listOf("blinkit", "grofers", "blink commerce", "blnkcommerce"),
        "zepto" to listOf("zepto", "kiranakart", "kirana kart"),
        "instamart" to listOf("instamart", "swiggy instamart"),
        "amazon" to listOf("amazon", "amazonpay", "amazon pay"),
        "flipkart" to listOf("flipkart"),
        "myntra" to listOf("myntra"),
        "netflix" to listOf("netflix"),
        "prime video" to listOf("prime video", "amazon prime"),
        "hotstar" to listOf("hotstar", "disney hotstar", "novi digital"),
        "spotify" to listOf("spotify"),
        "bescom" to listOf("bescom"),
        "tneb" to listOf("tneb"),
        "tatapower" to listOf("tatapower", "tata power"),
        "bookmyshow" to listOf("bookmyshow"),
        "bigbasket" to listOf("bigbasket", "supermarket grocery supplies"),
        "bbdaily" to listOf("bbdaily", "bb daily"),
        "cult.fit" to listOf("cult.fit", "cultfit"),
        "dunzo" to listOf("dunzo"),
        "rapido" to listOf("rapido", "roppen transportation"),
        "irctc" to listOf("irctc", "indian railways"),
        "makemytrip" to listOf("makemytrip"),
        "zerodha" to listOf("zerodha"),
        "groww" to listOf("groww", "nextbillion technology"),
        "dmart" to listOf("dmart", "d-mart", "avenue supermarts"),
        "starbucks" to listOf("starbucks"),
        "dominos" to listOf("dominos", "domino's", "jubilant foodworks"),
        "mcdonalds" to listOf("mcdonalds", "mcdonald's", "hardcastle restaurants"),
        "kfc" to listOf("kfc")
    )

    // Generic words, payment rails, and bank/app names that MUST NEVER become a learned rule key
    private val INVALID_GENERIC_KEYS: Set<String> = setOf(
        "unknown", "bank", "bank account", "bank transaction", "banktransaction",
        "merchant", "merchant payment", "merchantpayment", "direct payment", "directpayment",
        "payment", "expense", "debit", "credit", "debit card", "credit card", "debitcard", "creditcard",
        "card", "upi", "upi payment", "upipayment", "upi transfer", "upitransfer",
        "imps", "neft", "rtgs", "atm", "pos", "transfer", "fund transfer", "money transfer",
        "online payment", "general", "other", "others", "misc", "miscellaneous", "cash",
        "withdrawal", "deposit", "salary", "income", "refund", "cashback", "bill", "bill payment",
        "alert", "sms", "notification", "transaction", "trf", "self", "via", "service", "services",
        "savings", "account", "customer", "dear", "pay", "paid", "sent", "received",
        // Bank & Payment App names (never learn a whole bank as one expense rule)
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
    )

    private val INCOME_CATEGORIES = setOf(
        "SALARY", "FREELANCE", "INVESTMENT", "RENTAL", "REFUND", "CASHBACK", "OTHER", "INCOME", "DIVIDEND", "BONUS"
    )

    private val TELECOM_CATEGORIES = setOf(
        "RECHARGE", "INTERNET", "PHONE", "UTILITIES", "MOBILE"
    )

    private fun containsWord(text: String, word: String): Boolean {
        if (text.isBlank() || word.isBlank()) return false
        return Regex("""(?<![a-z0-9])${Regex.escape(word)}(?![a-z0-9])""").containsMatchIn(text)
    }

    /**
     * Validates that a pattern key identifies a real merchant, payee, or UPI VPA —
     * never a bank name, payment rail, generic placeholder, or masked/numeric string.
     */
    fun isValidPatternKey(patternKey: String): Boolean {
        val key = patternKey.trim().lowercase(Locale.ROOT)
        if (key.isBlank()) return false
        if (key in INVALID_GENERIC_KEYS) return false
        if (key.endsWith(" bank") || key.endsWith(" credit card") || key.endsWith(" debit card")) return false
        if (key.startsWith("approved from ") || key.startsWith("banktx")) return false
        if (key.matches(Regex("""^[\d\s*x_-]+$"""))) return false
        // Allow "vi" only when explicitly produced via telecom matcher; otherwise require >= 3 chars
        if (key.length < 3 && key != "vi") return false
        // Reject keys containing only 1-2 character noise tokens unless valid VPA or "vi"
        if (!key.contains("@") && key != "vi") {
            val alphaLen = key.count { it.isLetter() }
            if (alphaLen < 2) return false
        }
        return true
    }

    /**
     * Detects legacy poisoned rules created by older builds (e.g., substring "vi" matching "via UPI",
     * bank names like "hdfcbank", or generic placeholders like "bank transaction" / "upi").
     */
    fun isPoisonedOrInvalidRule(rule: LearnedTransactionRule): Boolean {
        val key = rule.patternKey.trim().lowercase(Locale.ROOT)
        if (!isValidPatternKey(key)) return true

        // Legacy bug: "via UPI" / "savings" / "service" created a rule with patternKey = "vi"
        // for groceries/food/etc. Only keep "vi" if it is genuinely a telecom recharge/bill rule.
        if (key == "vi") {
            val catUpper = rule.learnedCategory.trim().uppercase(Locale.ROOT)
            val displayLower = "${rule.merchantDisplayName} ${rule.learnedTitle}".lowercase(Locale.ROOT)
            val looksTelecom = catUpper in TELECOM_CATEGORIES ||
                containsWord(displayLower, "vi") ||
                displayLower.contains("vodafone") ||
                displayLower.contains("idea") ||
                displayLower.contains("recharge") ||
                displayLower.contains("prepaid") ||
                displayLower.contains("postpaid") ||
                displayLower.contains("mobile") ||
                displayLower.contains("sim")
            if (!looksTelecom) return true
        }
        return false
    }

    /**
     * Cleans up any legacy poisoned rules from the local Room database once per session/user.
     */
    suspend fun purgePoisonedRules(dao: FinMoneyDao, userId: String = ""): Int {
        var removed = 0
        try {
            val rules = dao.getAllLearnedRulesDirect(userId)
            for (rule in rules) {
                if (isPoisonedOrInvalidRule(rule)) {
                    dao.deleteLearnedRule(rule.id)
                    removed++
                    Log.i(TAG, "Purged poisoned legacy rule: id=${rule.id}, key='${rule.patternKey}', title='${rule.learnedTitle}'")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error purging poisoned rules: ${e.message}")
        }
        return removed
    }

    private suspend fun ensureSanitizedOnce(dao: FinMoneyDao, userId: String) {
        val cacheKey = userId.ifBlank { "__default__" }
        if (sanitizedUsers.add(cacheKey)) {
            purgePoisonedRules(dao, userId)
        }
    }

    /**
     * Extracts counterparty preserved inside DebitItem.notes (e.g. "Approved from HDFC Bank alert. To: MVS ENTERPROSES. Ref: ...").
     */
    internal fun extractCounterpartyFromNotes(notes: String): String {
        if (notes.isBlank()) return ""
        val payeeMatch = Regex(
            """(?:^|[.\n])\s*(?:To|Payee)\s*:\s*([^.\n]+?)(?:\.\s*Ref:|\s*bankTx:|\.|$)""",
            RegexOption.IGNORE_CASE
        ).find(notes)
        if (payeeMatch != null) {
            val candidate = payeeMatch.groupValues[1].trim()
            if (candidate.isNotBlank() && isValidPatternKey(normalizeCounterpartyKey(candidate))) {
                return candidate
            }
        }
        return ""
    }

    /**
     * Extracts linked bankTx token (cloudId or numeric id) from DebitItem.notes if present.
     */
    internal fun extractLinkedBankTxToken(notes: String): String {
        if (notes.isBlank()) return ""
        val match = Regex("""bankTx:([A-Za-z0-9_-]+)""").find(notes)
        return match?.groupValues?.getOrNull(1)?.trim() ?: ""
    }

    /**
     * Checks if a candidate string matches a known canonical brand (strict word boundaries).
     */
    private fun matchKnownBrand(candidate: String, allowTelecom: Boolean): String? {
        val lower = candidate.trim().lowercase(Locale.ROOT)
        if (lower.isBlank()) return null

        // Special-case CRED: match ONLY exact word "cred" / "dreamplug" / "cred.club", NEVER "credit" / "credited"
        if (containsWord(lower, "cred") || lower.contains("dreamplug") || lower.contains("cred.club")) {
            return "cred"
        }

        // Telecom brands ONLY when explicitly allowed (telecom payee or recharge/bill context)
        if (allowTelecom) {
            if (containsWord(lower, "airtel") || lower.contains("bharti airtel")) return "airtel"
            if (containsWord(lower, "jio") || lower.contains("reliance jio")) return "jio"
            if (containsWord(lower, "bsnl")) return "bsnl"
            if (lower == "vi" || containsWord(lower, "vodafone") || containsWord(lower, "vodafone idea") ||
                lower.contains("vi prepaid") || lower.contains("vi postpaid") ||
                (containsWord(lower, "idea") && !lower.contains("ideal"))) {
                return "vi"
            }
        }

        for ((canonical, aliases) in KNOWN_BRAND_ALIASES) {
            if (aliases.any { alias -> containsWord(lower, alias) }) {
                return canonical
            }
        }
        return null
    }

    /**
     * Normalizes a custom counterparty/merchant string into a stable pattern key while
     * preserving meaningful distinguishing business words (like "enterproses", "enterprises",
     * "medicals", "bakery", "dairy", "traders") so distinct shops never collide.
     */
    internal fun normalizeCounterpartyKey(raw: String): String {
        val trimmed = raw.trim().lowercase(Locale.ROOT)
        if (trimmed.isBlank()) return ""

        // Preserve valid UPI VPA as-is (lowercased)
        if (trimmed.matches(Regex("""^[a-z0-9][a-z0-9._-]{1,40}@[a-z][a-z0-9]{1,18}$"""))) {
            return trimmed
        }

        var s = trimmed
        // Strip leading payment-mode prefixes
        s = s.replace(Regex("""^(?:upi[-_/\s]+|pos[-_/\s]+|ecomm[-_/\s]+|neft[-_/\s]+|rtgs[-_/\s]+|imps[-_/\s]+|vpa[-_/\s]+)"""), "")
        // Strip pure legal entity suffixes only (keep Enterprises, Enterproses, Bakery, Store, Medicals, etc.)
        val withoutLegal = s.replace(
            Regex("""\b(?:pvt\.?|ltd\.?|limited|private|llp|inc\.?|corp\.?)\b"""),
            " "
        )
        // Strip trailing Indian metro city clutter only if something meaningful remains
        val withoutCity = withoutLegal.replace(
            Regex("""\b(?:india|bangalore|bengaluru|mumbai|delhi|hyderabad|chennai|pune|kolkata|noida|gurgaon|gurugram)\b"""),
            " "
        )
        // Replace punctuation/symbols with spaces, keep letters and digits inside names (e.g. 7eleven, 1mg)
        val cleaned = withoutCity
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .replace(Regex("""\b\d{4,}\b"""), " ") // strip long store/ref numbers like 428192
            .split(Regex("""\s+"""))
            .filter { token -> token.isNotBlank() && (token.length >= 2 || token.all { it.isLetter() }) }
            .joinToString(" ")
            .trim()

        if (cleaned.isNotBlank()) return cleaned

        // Fallback if stripping legal suffixes emptied everything
        return s.replace(Regex("""[^a-z0-9\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    /**
     * Converts a single extracted counterparty string into a canonical pattern key (or "" if invalid).
     */
    private fun keyFromCounterparty(counterparty: String, allowTelecom: Boolean): String {
        val trimmed = counterparty.trim()
        if (trimmed.isBlank()) return ""
        if (!allowTelecom && MerchantEnrichmentEngine.isCarrierNotificationTitle(trimmed)) return ""

        val payeeIsTelecom = MerchantEnrichmentEngine.telecomBrandFromPayee(trimmed) != null

        // 1. Check known canonical brand inside this counterparty
        matchKnownBrand(trimmed, allowTelecom || payeeIsTelecom)?.let { brandKey ->
            if (isValidPatternKey(brandKey)) return brandKey
        }

        // 2. If counterparty is a VPA (e.g., "rakesh.kumar@okhdfcbank"), check if handle is a known brand else keep VPA
        if (trimmed.contains("@")) {
            val vpa = BankTransactionParser.extractPayeeVpa(trimmed)
            if (vpa.isNotBlank()) {
                val handle = vpa.substringBefore("@")
                matchKnownBrand(handle, allowTelecom || payeeIsTelecom)?.let { brandKey ->
                    if (isValidPatternKey(brandKey)) return brandKey
                }
                if (isValidPatternKey(vpa)) return vpa
            }
        }

        // 3. Custom counterparty normalization (e.g., "MVS ENTERPROSES" -> "mvs enterproses")
        val normalized = normalizeCounterpartyKey(trimmed)
        return if (isValidPatternKey(normalized)) normalized else ""
    }

    /**
     * Returns all valid candidate pattern keys for a transaction in priority order:
     * 1. Structured counterparty extracted from raw message body (highest fidelity)
     * 2. Explicit merchant parameter (when valid & non-generic)
     * 3. Payee UPI VPA extracted from raw message body (secondary match key)
     * 4. Unambiguous non-telecom, non-CRED brand in raw message body (only if no custom counterparty was found)
     *
     * NEVER falls back to bank/sender name or generic placeholders.
     */
    fun extractCandidatePatternKeys(
        merchant: String,
        rawText: String = "",
        sender: String = ""
    ): List<String> {
        val keys = LinkedHashSet<String>()
        val isApprovedNotesBlob = rawText.startsWith("Approved from ", ignoreCase = true) ||
            rawText.contains("bankTx:", ignoreCase = true)
        val allowTelecom = MerchantEnrichmentEngine.isTelecomRechargeOrBillContext(rawText)

        // 1. Counterparty extracted directly from message content (or preserved in DebitItem notes)
        val bodyCounterparty = if (isApprovedNotesBlob) {
            extractCounterpartyFromNotes(rawText)
        } else if (rawText.isNotBlank()) {
            BankTransactionParser.extractCounterpartyFromTransactionBody(rawText)
        } else {
            ""
        }

        if (bodyCounterparty.isNotBlank()) {
            val bodyKey = keyFromCounterparty(bodyCounterparty, allowTelecom)
            if (bodyKey.isNotBlank()) {
                keys.add(bodyKey)
            }
        }

        // 2. Explicit merchant name (only if bodyCounterparty didn't already give us the true counterparty,
        //    OR when rawText is blank / manual entry)
        if (keys.isEmpty() && merchant.isNotBlank()) {
            val merchantKey = keyFromCounterparty(merchant, allowTelecom)
            if (merchantKey.isNotBlank()) {
                keys.add(merchantKey)
            }
        }

        // 3. Payee VPA from raw message body (allows matching when one SMS shows VPA and another shows name+VPA)
        if (!isApprovedNotesBlob && rawText.isNotBlank()) {
            val payeeVpa = BankTransactionParser.extractPayeeVpa(rawText)
            if (payeeVpa.isNotBlank()) {
                val vpaKey = keyFromCounterparty(payeeVpa, allowTelecom)
                if (vpaKey.isNotBlank()) {
                    keys.add(vpaKey)
                }
                if (isValidPatternKey(payeeVpa)) {
                    keys.add(payeeVpa)
                }
            }
        }

        // 4. Last resort ONLY when NO structured counterparty & NO merchant was found:
        //    check unambiguous non-telecom, non-CRED brands in raw SMS body with strict word boundaries
        if (keys.isEmpty() && !isApprovedNotesBlob && rawText.isNotBlank()) {
            val lowerBody = rawText.lowercase(Locale.ROOT)
            for ((canonical, aliases) in KNOWN_BRAND_ALIASES) {
                if (aliases.any { alias -> containsWord(lowerBody, alias) }) {
                    keys.add(canonical)
                    break
                }
            }
            // Telecom brand in body ONLY if message is explicitly a recharge/bill alert
            if (keys.isEmpty() && allowTelecom) {
                matchKnownBrand(lowerBody, allowTelecom = true)?.let { k ->
                    if (isValidPatternKey(k)) keys.add(k)
                }
            }
        }

        return keys.toList()
    }

    /**
     * Extracts the primary canonical pattern key from message content and/or merchant name.
     * Returns "" (empty string) when no genuine merchant/counterparty can be identified
     * (never falls back to bank name, sender ID, "upi", or "unknown").
     */
    fun extractPatternKey(merchant: String, rawText: String = "", sender: String = ""): String {
        return extractCandidatePatternKeys(merchant = merchant, rawText = rawText, sender = sender)
            .firstOrNull()
            .orEmpty()
    }

    /**
     * Checks whether two transactions refer to the same counterparty using strict pattern-key
     * intersection (never loose substring checks on raw SMS text).
     */
    fun hasMatchingPatternKey(keysA: List<String>, keysB: List<String>): Boolean {
        if (keysA.isEmpty() || keysB.isEmpty()) return false
        return keysA.any { a -> a in keysB }
    }

    /**
     * Resolves the original raw counterparty display label for a rule (e.g., "MVS ENTERPROSES").
     */
    private fun resolveOriginalDisplayName(
        rawText: String,
        fallbackMerchant: String,
        patternKey: String
    ): String {
        val fromNotes = extractCounterpartyFromNotes(rawText)
        if (fromNotes.isNotBlank()) return fromNotes
        if (rawText.isNotBlank() && !rawText.startsWith("Approved from ", ignoreCase = true)) {
            val fromBody = BankTransactionParser.extractCounterpartyFromTransactionBody(rawText)
            if (fromBody.isNotBlank()) return fromBody
        }
        val cleanFallback = fallbackMerchant.trim()
        if (cleanFallback.isNotBlank() && isValidPatternKey(normalizeCounterpartyKey(cleanFallback))) {
            return cleanFallback
        }
        return patternKey.split(" ").joinToString(" ") { w ->
            w.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
        }
    }

    /**
     * Triggered whenever an expense is updated by the user in FinMoney.
     * Automatically learns category, title, custom category, and tags keyed to the ORIGINAL counterparty.
     */
    fun learnFromDebitEdit(
        context: Context,
        oldItem: DebitItem,
        newItem: DebitItem
    ) {
        scope.launch {
            try {
                val dao = AppDatabase.getDatabase(context).finMoneyDao()
                learnFromDebitEditSync(dao = dao, oldItem = oldItem, newItem = newItem)
            } catch (e: Exception) {
                Log.w(TAG, "Error in learnFromDebitEdit: ${e.message}")
            }
        }
    }

    /**
     * Suspend implementation of debit-edit learning (directly testable without coroutine race conditions).
     */
    suspend fun learnFromDebitEditSync(
        dao: FinMoneyDao,
        oldItem: DebitItem,
        newItem: DebitItem
    ): LearnedTransactionRule? {
        val userId = newItem.userId.ifBlank { oldItem.userId }
        ensureSanitizedOnce(dao, userId)

        // 1. Recover the original BankTransactionRecord if this DebitItem came from a bank alert
        val linkedToken = extractLinkedBankTxToken(oldItem.notes).ifBlank { extractLinkedBankTxToken(newItem.notes) }
        val linkedTx: BankTransactionRecord? = if (linkedToken.isNotBlank()) {
            try {
                dao.getBankTransactionByCloudId(linkedToken)
                    ?: linkedToken.toLongOrNull()?.let { dao.getBankTransactionById(it) }
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }

        // 2. Determine pattern key strictly from ORIGINAL counterparty — NEVER from the newly renamed title!
        val sourceRawText = linkedTx?.originalText?.takeIf { it.isNotBlank() }
            ?: oldItem.notes.takeIf { it.isNotBlank() }
            ?: newItem.notes
        val sourceOriginalMerchant = when {
            linkedTx != null && linkedTx.originalText.isNotBlank() -> ""
            linkedTx != null -> linkedTx.merchant
            else -> oldItem.title
        }

        val patternKey = extractPatternKey(
            merchant = sourceOriginalMerchant,
            rawText = sourceRawText,
            sender = linkedTx?.bankName ?: ""
        )
        if (!isValidPatternKey(patternKey)) return null

        val existing = dao.getLearnedRuleByPattern(patternKey, userId)
        val originalDisplay = existing?.merchantDisplayName?.takeIf { it.isNotBlank() }
            ?: resolveOriginalDisplayName(sourceRawText, sourceOriginalMerchant, patternKey)

        val updatedRule = LearnedTransactionRule(
            id = existing?.id ?: 0L,
            userId = userId,
            patternKey = patternKey,
            merchantDisplayName = originalDisplay,
            matchType = if (patternKey.contains("@")) "VPA" else "MERCHANT",
            learnedCategory = newItem.category.trim().ifBlank { existing?.learnedCategory ?: "GENERAL" },
            learnedCustomCategoryName = newItem.customCategoryName.trim(),
            learnedTitle = newItem.title.trim().ifBlank { existing?.learnedTitle ?: originalDisplay },
            learnedTags = newItem.tags.trim().ifBlank { existing?.learnedTags ?: "" },
            isAutoIgnored = false,
            rejectCount = 0,
            approveCount = (existing?.approveCount ?: 0) + 1,
            editCount = (existing?.editCount ?: 0) + 1,
            notes = "Learned from user edit: '$originalDisplay' -> '${newItem.title.trim()}' [${newItem.category.trim()}]",
            updatedAt = System.currentTimeMillis()
        )

        dao.insertOrUpdateLearnedRule(updatedRule)
        OnDeviceMessageSlmEngine.recordUserFeedback(
            merchantOrKey = patternKey,
            correctedCategory = updatedRule.learnedCategory,
            rejected = false,
            preferredTitle = updatedRule.learnedTitle
        )

        // Also record an alias rule keyed on the new title when the user renamed the payee,
        // so future manual or imported transactions using the new title auto-identify the same category.
        val renamedTitle = newItem.title.trim()
        val renamedKey = extractPatternKey(merchant = renamedTitle, rawText = "", sender = "")
            .ifBlank { normalizeCounterpartyKey(renamedTitle) }
        if (renamedKey.isNotBlank() &&
            renamedKey != patternKey &&
            isValidPatternKey(renamedKey)
        ) {
            val existingAlias = dao.getLearnedRuleByPattern(renamedKey, userId)
            val aliasRule = LearnedTransactionRule(
                id = existingAlias?.id ?: 0L,
                userId = userId,
                patternKey = renamedKey,
                merchantDisplayName = existingAlias?.merchantDisplayName?.takeIf { it.isNotBlank() } ?: renamedTitle,
                matchType = if (renamedKey.contains("@")) "VPA" else "MERCHANT",
                learnedCategory = updatedRule.learnedCategory,
                learnedCustomCategoryName = updatedRule.learnedCustomCategoryName,
                learnedTitle = renamedTitle,
                learnedTags = updatedRule.learnedTags,
                isAutoIgnored = false,
                rejectCount = 0,
                approveCount = existingAlias?.approveCount ?: 0,
                editCount = (existingAlias?.editCount ?: 0) + 1,
                notes = "Alias learned from user edit: '$renamedTitle' [${updatedRule.learnedCategory}]",
                updatedAt = System.currentTimeMillis()
            )
            dao.insertOrUpdateLearnedRule(aliasRule)
            OnDeviceMessageSlmEngine.recordUserFeedback(
                merchantOrKey = renamedKey,
                correctedCategory = updatedRule.learnedCategory,
                rejected = false,
                preferredTitle = renamedTitle
            )
        }
        try {
            OnDeviceGenAiLlmEngine.invalidatePredictionCache()
        } catch (_: Throwable) {}

        Log.i(TAG, "Self-learning: Updated rule for '$patternKey' -> Category: ${updatedRule.learnedCategory}, Title: ${updatedRule.learnedTitle}, Tags: ${updatedRule.learnedTags}")
        return updatedRule
    }

    /**
     * Triggered immediately when the user edits a pending bank transaction's category or title
     * before approving it.
     */
    fun learnFromPendingEdit(
        context: Context,
        originalTx: BankTransactionRecord,
        newCategory: String,
        newTitle: String = "",
        customCategoryName: String = "",
        tags: String = ""
    ) {
        scope.launch {
            try {
                val dao = AppDatabase.getDatabase(context).finMoneyDao()
                learnFromPendingEditSync(
                    dao = dao,
                    originalTx = originalTx,
                    newCategory = newCategory,
                    newTitle = newTitle,
                    customCategoryName = customCategoryName,
                    tags = tags
                )
            } catch (e: Exception) {
                Log.w(TAG, "Error in learnFromPendingEdit: ${e.message}")
            }
        }
    }

    suspend fun learnFromPendingEditSync(
        dao: FinMoneyDao,
        originalTx: BankTransactionRecord,
        newCategory: String,
        newTitle: String = "",
        customCategoryName: String = "",
        tags: String = ""
    ): LearnedTransactionRule? {
        val userId = originalTx.userId
        ensureSanitizedOnce(dao, userId)

        // Extract key strictly from original SMS text first, falling back to originalTx.merchant (never newTitle!)
        val patternKey = extractPatternKey(
            merchant = if (originalTx.originalText.isNotBlank()) "" else originalTx.merchant,
            rawText = originalTx.originalText,
            sender = originalTx.bankName
        ).ifBlank {
            extractPatternKey(merchant = originalTx.merchant, rawText = "", sender = originalTx.bankName)
        }
        if (!isValidPatternKey(patternKey)) return null

        val existing = dao.getLearnedRuleByPattern(patternKey, userId)
        val originalDisplay = existing?.merchantDisplayName?.takeIf { it.isNotBlank() }
            ?: resolveOriginalDisplayName(originalTx.originalText, originalTx.merchant, patternKey)

        val finalCategory = newCategory.trim().ifBlank { existing?.learnedCategory ?: originalTx.category.ifBlank { "GENERAL" } }
        val finalTitle = newTitle.trim().ifBlank { existing?.learnedTitle ?: originalTx.merchant.ifBlank { originalDisplay } }

        val updatedRule = LearnedTransactionRule(
            id = existing?.id ?: 0L,
            userId = userId,
            patternKey = patternKey,
            merchantDisplayName = originalDisplay,
            matchType = if (patternKey.contains("@")) "VPA" else "MERCHANT",
            learnedCategory = finalCategory,
            learnedCustomCategoryName = customCategoryName.trim().ifBlank { existing?.learnedCustomCategoryName ?: "" },
            learnedTitle = finalTitle,
            learnedTags = tags.trim().ifBlank { existing?.learnedTags ?: "" },
            isAutoIgnored = false,
            rejectCount = 0,
            approveCount = existing?.approveCount ?: 0,
            editCount = (existing?.editCount ?: 0) + 1,
            notes = "Learned from pending edit: '$originalDisplay' -> '$finalTitle' [$finalCategory]",
            updatedAt = System.currentTimeMillis()
        )

        dao.insertOrUpdateLearnedRule(updatedRule)
        OnDeviceMessageSlmEngine.recordUserFeedback(
            merchantOrKey = patternKey,
            correctedCategory = finalCategory,
            rejected = false,
            preferredTitle = finalTitle
        )

        val trimmedNewTitle = newTitle.trim()
        val renamedKey = if (trimmedNewTitle.isNotBlank()) {
            extractPatternKey(merchant = trimmedNewTitle, rawText = "", sender = "")
                .ifBlank { normalizeCounterpartyKey(trimmedNewTitle) }
        } else ""
        if (renamedKey.isNotBlank() &&
            renamedKey != patternKey &&
            isValidPatternKey(renamedKey)
        ) {
            val existingAlias = dao.getLearnedRuleByPattern(renamedKey, userId)
            val aliasRule = LearnedTransactionRule(
                id = existingAlias?.id ?: 0L,
                userId = userId,
                patternKey = renamedKey,
                merchantDisplayName = existingAlias?.merchantDisplayName?.takeIf { it.isNotBlank() } ?: trimmedNewTitle,
                matchType = if (renamedKey.contains("@")) "VPA" else "MERCHANT",
                learnedCategory = finalCategory,
                learnedCustomCategoryName = updatedRule.learnedCustomCategoryName,
                learnedTitle = trimmedNewTitle,
                learnedTags = updatedRule.learnedTags,
                isAutoIgnored = false,
                rejectCount = 0,
                approveCount = existingAlias?.approveCount ?: 0,
                editCount = (existingAlias?.editCount ?: 0) + 1,
                notes = "Alias learned from pending edit: '$trimmedNewTitle' [$finalCategory]",
                updatedAt = System.currentTimeMillis()
            )
            dao.insertOrUpdateLearnedRule(aliasRule)
            OnDeviceMessageSlmEngine.recordUserFeedback(
                merchantOrKey = renamedKey,
                correctedCategory = finalCategory,
                rejected = false,
                preferredTitle = trimmedNewTitle
            )
        }
        try {
            OnDeviceGenAiLlmEngine.invalidatePredictionCache()
        } catch (_: Throwable) {}

        Log.i(TAG, "Self-learning: Saved pending edit rule for '$patternKey' -> Category: $finalCategory, Title: $finalTitle")
        return updatedRule
    }

    /**
     * Triggered when a pending transaction is approved by the user.
     */
    fun learnFromTransactionApproval(
        context: Context,
        tx: BankTransactionRecord,
        customCategory: String? = null,
        customTitle: String? = null,
        customTags: String? = null
    ) {
        scope.launch {
            try {
                val dao = AppDatabase.getDatabase(context).finMoneyDao()
                learnFromTransactionApprovalSync(
                    dao = dao,
                    tx = tx,
                    customCategory = customCategory,
                    customTitle = customTitle,
                    customTags = customTags
                )
            } catch (e: Exception) {
                Log.w(TAG, "Error in learnFromTransactionApproval: ${e.message}")
            }
        }
    }

    suspend fun learnFromTransactionApprovalSync(
        dao: FinMoneyDao,
        tx: BankTransactionRecord,
        customCategory: String? = null,
        customTitle: String? = null,
        customTags: String? = null
    ): LearnedTransactionRule? {
        val userId = tx.userId
        ensureSanitizedOnce(dao, userId)

        // Extract pattern key strictly from tx.originalText first so user-renamed tx.merchant doesn't override the true payee key
        val patternKey = extractPatternKey(
            merchant = if (tx.originalText.isNotBlank()) "" else tx.merchant,
            rawText = tx.originalText,
            sender = tx.bankName
        ).ifBlank {
            extractPatternKey(merchant = tx.merchant, rawText = "", sender = tx.bankName)
        }
        if (!isValidPatternKey(patternKey)) return null

        val existing = dao.getLearnedRuleByPattern(patternKey, userId)
        val originalDisplay = existing?.merchantDisplayName?.takeIf { it.isNotBlank() }
            ?: resolveOriginalDisplayName(tx.originalText, tx.merchant, patternKey)

        val finalCategory = customCategory?.trim()?.takeIf { it.isNotBlank() }
            ?: tx.category.trim().takeIf { it.isNotBlank() && !it.equals("GENERAL", ignoreCase = true) }
            ?: existing?.learnedCategory?.takeIf { it.isNotBlank() }
            ?: tx.category.ifBlank { "GENERAL" }

        val finalTitle = customTitle?.trim()?.takeIf { it.isNotBlank() }
            ?: tx.merchant.trim().takeIf { it.isNotBlank() }
            ?: existing?.learnedTitle?.takeIf { it.isNotBlank() }
            ?: originalDisplay

        val finalTags = customTags?.trim()?.takeIf { it.isNotBlank() }
            ?: existing?.learnedTags
            ?: ""

        val updatedRule = LearnedTransactionRule(
            id = existing?.id ?: 0L,
            userId = userId,
            patternKey = patternKey,
            merchantDisplayName = originalDisplay,
            matchType = if (patternKey.contains("@")) "VPA" else "MERCHANT",
            learnedCategory = finalCategory,
            learnedCustomCategoryName = existing?.learnedCustomCategoryName ?: "",
            learnedTitle = finalTitle,
            learnedTags = finalTags,
            isAutoIgnored = false,
            rejectCount = 0,
            approveCount = (existing?.approveCount ?: 0) + 1,
            editCount = existing?.editCount ?: 0,
            notes = "Approved by user: '$originalDisplay' -> '$finalTitle' [$finalCategory]",
            updatedAt = System.currentTimeMillis()
        )

        dao.insertOrUpdateLearnedRule(updatedRule)
        OnDeviceMessageSlmEngine.recordUserFeedback(
            merchantOrKey = patternKey,
            correctedCategory = finalCategory,
            rejected = false,
            preferredTitle = finalTitle
        )
        Log.i(TAG, "Self-learning: Recorded approval for '$patternKey' ($finalCategory / $finalTitle)")
        return updatedRule
    }

    /**
     * Triggered when a user rejects a transaction.
     * If rejected >= 2 times, marks that exact counterparty pattern as auto-ignored.
     * Never auto-ignores generic/unidentified bank alerts.
     */
    fun learnFromTransactionRejection(
        context: Context,
        tx: BankTransactionRecord,
        reason: String? = null
    ) {
        scope.launch {
            try {
                val dao = AppDatabase.getDatabase(context).finMoneyDao()
                learnFromTransactionRejectionSync(dao = dao, tx = tx, reason = reason)
            } catch (e: Exception) {
                Log.w(TAG, "Error in learnFromTransactionRejection: ${e.message}")
            }
        }
    }

    suspend fun learnFromTransactionRejectionSync(
        dao: FinMoneyDao,
        tx: BankTransactionRecord,
        reason: String? = null
    ): LearnedTransactionRule? {
        val userId = tx.userId
        ensureSanitizedOnce(dao, userId)

        val patternKey = extractPatternKey(
            merchant = if (tx.originalText.isNotBlank()) "" else tx.merchant,
            rawText = tx.originalText,
            sender = tx.bankName
        ).ifBlank {
            extractPatternKey(merchant = tx.merchant, rawText = "", sender = tx.bankName)
        }
        if (!isValidPatternKey(patternKey)) return null

        val existing = dao.getLearnedRuleByPattern(patternKey, userId)
        val originalDisplay = existing?.merchantDisplayName?.takeIf { it.isNotBlank() }
            ?: resolveOriginalDisplayName(tx.originalText, tx.merchant, patternKey)

        val newRejectCount = (existing?.rejectCount ?: 0) + 1
        val isExplicitMute = reason?.contains("never", ignoreCase = true) == true ||
            reason?.contains("spam", ignoreCase = true) == true ||
            reason?.contains("not an expense", ignoreCase = true) == true

        val shouldAutoIgnore = newRejectCount >= 2 || isExplicitMute

        val updatedRule = LearnedTransactionRule(
            id = existing?.id ?: 0L,
            userId = userId,
            patternKey = patternKey,
            merchantDisplayName = originalDisplay,
            matchType = if (patternKey.contains("@")) "VPA" else "MERCHANT",
            learnedCategory = existing?.learnedCategory ?: tx.category,
            learnedCustomCategoryName = existing?.learnedCustomCategoryName ?: "",
            learnedTitle = existing?.learnedTitle ?: tx.merchant,
            learnedTags = existing?.learnedTags ?: "",
            isAutoIgnored = shouldAutoIgnore,
            rejectCount = newRejectCount,
            approveCount = existing?.approveCount ?: 0,
            editCount = existing?.editCount ?: 0,
            notes = "Rejected $newRejectCount time(s) by user. Auto-ignored: $shouldAutoIgnore. Reason: ${reason ?: "User dismissed"}",
            updatedAt = System.currentTimeMillis()
        )

        dao.insertOrUpdateLearnedRule(updatedRule)
        OnDeviceMessageSlmEngine.recordUserFeedback(
            merchantOrKey = patternKey,
            rejected = true
        )
        Log.i(TAG, "Self-learning: Recorded rejection for '$patternKey' (count=$newRejectCount, autoIgnored=$shouldAutoIgnore)")
        return updatedRule
    }

    /**
     * Looks up the best valid learned rule matching any of the transaction's candidate pattern keys.
     */
    private suspend fun findValidLearnedRule(
        dao: FinMoneyDao,
        candidateKeys: List<String>,
        userId: String
    ): LearnedTransactionRule? {
        for (key in candidateKeys) {
            if (!isValidPatternKey(key)) continue
            val rule = try {
                dao.getLearnedRuleByPattern(key, userId)
            } catch (_: Exception) {
                null
            } ?: continue

            if (isPoisonedOrInvalidRule(rule)) {
                try {
                    dao.deleteLearnedRule(rule.id)
                } catch (_: Exception) {}
                continue
            }
            return rule
        }
        return null
    }

    /**
     * Evaluates an incoming parsed transaction against learned rules:
     * 1. Extracts true counterparty candidate keys from message content (never generic/bank keys).
     * 2. Suppresses if the exact counterparty was repeatedly rejected.
     * 3. Applies user's historically learned category & expense name ONLY when counterparty matches.
     */
    suspend fun evaluateAndApply(
        dao: FinMoneyDao,
        parsedTx: ParsedBankTransaction?,
        rawText: String,
        sender: String,
        userId: String = ""
    ): EvaluationResult {
        if (parsedTx == null) return EvaluationResult()
        ensureSanitizedOnce(dao, userId)

        val candidateKeys = extractCandidatePatternKeys(
            merchant = parsedTx.merchantOrParty,
            rawText = rawText,
            sender = sender
        )
        if (candidateKeys.isEmpty()) {
            return EvaluationResult(enhancedTx = parsedTx)
        }

        val rule = findValidLearnedRule(dao, candidateKeys, userId)
            ?: return EvaluationResult(enhancedTx = parsedTx)

        // Case 1: Pattern was rejected repeatedly -> Suppress completely
        if (rule.isAutoIgnored) {
            Log.i(TAG, "Self-learning SUPPRESSION applied: '${parsedTx.merchantOrParty}' matching rule '${rule.patternKey}' was suppressed (rejected ${rule.rejectCount} times)")
            return EvaluationResult(
                isSuppressed = true,
                suppressionReason = "Auto-rejected based on ${rule.rejectCount} previous user rejections of '${rule.patternKey}'",
                enhancedTx = parsedTx,
                matchedRule = rule
            )
        }

        // Case 2: Direction guard — never overwrite an incoming CREDIT (refund/income) with a DEBIT expense rule
        if (parsedTx.type == BankTxType.CREDIT) {
            val learnedCatUpper = rule.learnedCategory.trim().uppercase(Locale.ROOT)
            if (learnedCatUpper.isNotBlank() && learnedCatUpper !in INCOME_CATEGORIES) {
                Log.i(TAG, "Skipping debit expense rule '${rule.patternKey}' for incoming CREDIT transaction")
                return EvaluationResult(enhancedTx = parsedTx)
            }
        }

        // Case 3: Apply user-learned category and title for this exact counterparty
        var enhanced = parsedTx
        if (rule.learnedCategory.isNotBlank()) {
            enhanced = enhanced.copy(category = rule.learnedCategory)
        }
        if (rule.learnedTitle.isNotBlank()) {
            enhanced = enhanced.copy(merchantOrParty = rule.learnedTitle)
        }

        // Update lastAppliedTimestamp
        try {
            dao.insertOrUpdateLearnedRule(
                rule.copy(
                    lastAppliedTimestamp = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis()
                )
            )
        } catch (_: Exception) {}

        Log.i(TAG, "Self-learning ENHANCEMENT applied for '${rule.patternKey}': Category='${enhanced.category}', Title='${enhanced.merchantOrParty}', Tags='${rule.learnedTags}'")

        return EvaluationResult(
            isSuppressed = false,
            enhancedTx = enhanced,
            matchedRule = rule
        )
    }

    /**
     * Looks up any valid learned rule for an existing BankTransactionRecord.
     */
    suspend fun getLearnedRuleForTx(
        dao: FinMoneyDao,
        tx: BankTransactionRecord,
        userId: String = ""
    ): LearnedTransactionRule? {
        ensureSanitizedOnce(dao, userId)
        val candidateKeys = extractCandidatePatternKeys(
            merchant = if (tx.originalText.isNotBlank()) "" else tx.merchant,
            rawText = tx.originalText,
            sender = tx.bankName
        ).ifEmpty {
            extractCandidatePatternKeys(merchant = tx.merchant, rawText = "", sender = tx.bankName)
        }
        if (candidateKeys.isEmpty()) return null
        return findValidLearnedRule(dao, candidateKeys, userId)
    }

    /**
     * Builds a concise prompt context summarizing the user's self-learned counterparty rules,
     * preferred display titles, auto-ignored patterns, and tracked own-account endings so
     * on-device Gemini Nano inference continually adapts to every user action.
     */
    suspend fun buildLlmPromptHints(
        dao: FinMoneyDao,
        userId: String = "",
        extraSlmHints: String = OnDeviceMessageSlmEngine.getTopLearnedHintsForPrompt(),
        maxEntries: Int = 12
    ): String {
        return try {
            ensureSanitizedOnce(dao, userId)
            val rules = dao.getAllLearnedRulesDirect(userId)
                .filter { !isPoisonedOrInvalidRule(it) }
                .sortedByDescending { (it.editCount * 3L + it.approveCount) * 10_000_000L + (it.updatedAt / 1000L) }
                .take(maxEntries.coerceIn(1, 20))

            val recentOwnedAccounts = try {
                val txByTail = linkedMapOf<String, String>()
                val recentTxs = dao.getRecentBankTransactionsDirect(60, userId)
                for (tx in recentTxs) {
                    val digits = tx.accountNumberLast4.filter(Char::isDigit)
                    if (digits.length < 3) continue
                    val tail = digits.takeLast(4)
                    val clsLower = tx.classification.trim().lowercase()
                    val inst = when {
                        clsLower.contains("credit") -> "CREDIT_CARD"
                        clsLower.contains("debit") && clsLower.contains("card") -> "DEBIT_CARD"
                        else -> "BANK_ACCOUNT"
                    }
                    val bankClean = tx.bankName.trim().take(20)
                    val isGeneric = bankClean.isBlank() || bankClean.lowercase() in setOf(
                        "bank", "bank account", "phonepe", "gpay", "google pay", "paytm", "upi", "cred", "bhim", "alert", "sms"
                    )
                    val existing = txByTail[tail]
                    val entry = if (!isGeneric) "$bankClean XX$tail($inst)" else "XX$tail($inst)"
                    if (existing == null || (existing.startsWith("XX") && !isGeneric)) {
                        txByTail[tail] = entry
                    }
                    if (txByTail.size >= 6) break
                }
                txByTail.values.toList()
            } catch (_: Exception) {
                emptyList()
            }

            val parts = ArrayList<String>(rules.size + 2)
            if (recentOwnedAccounts.isNotEmpty()) {
                parts.add("own_accts:${recentOwnedAccounts.joinToString(",")}")
            }
            for (rule in rules) {
                val key = rule.patternKey.take(28)
                if (rule.isAutoIgnored) {
                    parts.add("skip:$key")
                } else {
                    val cat = rule.learnedCategory.ifBlank { "GENERAL" }
                    val title = rule.learnedTitle.takeIf { it.isNotBlank() && !it.equals(key, ignoreCase = true) }
                    if (title != null) {
                        parts.add("$key=>$cat(\"${title.take(24)}\")")
                    } else {
                        parts.add("$key=>$cat")
                    }
                }
            }

            val combined = parts.joinToString("; ")
            val finalStr = when {
                combined.isBlank() -> extraSlmHints
                extraSlmHints.isBlank() -> combined
                else -> "$combined; $extraSlmHints"
            }
            finalStr.take(450)
        } catch (_: Exception) {
            extraSlmHints.take(450)
        }
    }

    data class LearnedCategorySuggestion(
        val categoryKey: String,
        val customCategoryName: String = "",
        val tags: List<String> = emptyList(),
        val sourceLabel: String = ""
    )

    private val PURE_INCOME_ONLY_CATEGORIES = setOf(
        "SALARY", "FREELANCE", "REFUND", "CASHBACK", "OTHER", "INCOME", "DIVIDEND", "BONUS", "BUSINESS", "GIFT"
    )

    private fun isUsableExpenseCategory(categoryKey: String, customName: String = ""): Boolean {
        val upper = categoryKey.trim().uppercase(Locale.ROOT)
        if (upper.isBlank() || upper == DebitCategory.GENERAL.name) return false
        if (upper == DebitCategory.CUSTOM.name) return customName.trim().isNotBlank()
        if (upper in PURE_INCOME_ONLY_CATEGORIES) return false
        return DebitCategory.entries.any { it.name == upper }
    }

    /**
     * Suggests an expense category (and optional custom category / tags) for a newly typed or created
     * transaction using:
     * 1. Learned rules from prior user edits / modifications / approvals
     * 2. Most recent matching historical expenses
     * 3. On-device SLM adaptation & neural category scorer
     * 4. Deterministic merchant/keyword mapping fallback
     */
    fun suggestCategoryForTitleInput(
        title: String,
        notes: String = "",
        learnedRules: List<LearnedTransactionRule> = emptyList(),
        historicalDebits: List<DebitItem> = emptyList()
    ): LearnedCategorySuggestion? {
        val cleanTitle = title.trim()
        val cleanNotes = notes.trim()
        val combined = listOf(cleanTitle, cleanNotes).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (combined.length < 2) return null

        val candidateKeys = LinkedHashSet<String>()
        extractCandidatePatternKeys(merchant = cleanTitle, rawText = cleanNotes, sender = "")
            .forEach { if (isValidPatternKey(it)) candidateKeys.add(it) }
        val normalizedTitle = normalizeCounterpartyKey(cleanTitle)
        if (isValidPatternKey(normalizedTitle)) {
            candidateKeys.add(normalizedTitle)
        }

        // 1. LearnedTransactionRules created from earlier modifications or approvals
        if (learnedRules.isNotEmpty() && candidateKeys.isNotEmpty()) {
            val matchingRule = learnedRules
                .asSequence()
                .filter { !isPoisonedOrInvalidRule(it) && isUsableExpenseCategory(it.learnedCategory, it.learnedCustomCategoryName) }
                .filter { rule ->
                    val ruleKey = rule.patternKey.trim().lowercase(Locale.ROOT)
                    val titleKey = normalizeCounterpartyKey(rule.learnedTitle)
                    val displayKey = normalizeCounterpartyKey(rule.merchantDisplayName)
                    ruleKey in candidateKeys ||
                        (titleKey.isNotBlank() && titleKey in candidateKeys) ||
                        (displayKey.isNotBlank() && displayKey in candidateKeys)
                }
                .sortedByDescending { (it.editCount * 3L + it.approveCount) * 10_000_000L + (it.updatedAt / 1000L) }
                .firstOrNull()

            if (matchingRule != null) {
                val ruleTags = matchingRule.learnedTags
                    .split(",")
                    .map { it.trim().removePrefix("#") }
                    .filter { it.isNotBlank() }
                    .distinct()
                return LearnedCategorySuggestion(
                    categoryKey = matchingRule.learnedCategory.trim().uppercase(Locale.ROOT),
                    customCategoryName = matchingRule.learnedCustomCategoryName.trim(),
                    tags = ruleTags,
                    sourceLabel = "Learned rule"
                )
            }
        }

        // 2. Historical Debits with matching counterparty / title
        if (historicalDebits.isNotEmpty() && candidateKeys.isNotEmpty()) {
            val matchingDebit = historicalDebits
                .asSequence()
                .filter { isUsableExpenseCategory(it.category, it.customCategoryName) }
                .filter { debit ->
                    val debitKeys = extractCandidatePatternKeys(
                        merchant = debit.getDisplayTitle().ifBlank { debit.title },
                        rawText = debit.notes,
                        sender = ""
                    )
                    val normDisplay = normalizeCounterpartyKey(debit.getDisplayTitle())
                    val normRaw = normalizeCounterpartyKey(debit.title)
                    hasMatchingPatternKey(candidateKeys.toList(), debitKeys) ||
                        (normDisplay.isNotBlank() && normDisplay in candidateKeys) ||
                        (normRaw.isNotBlank() && normRaw in candidateKeys)
                }
                .maxByOrNull { maxOf(it.createdAt, it.paidDateTimestamp ?: 0L) }

            if (matchingDebit != null) {
                return LearnedCategorySuggestion(
                    categoryKey = matchingDebit.category.trim().uppercase(Locale.ROOT),
                    customCategoryName = matchingDebit.customCategoryName.trim(),
                    tags = matchingDebit.getTagList(),
                    sourceLabel = "Past entry"
                )
            }
        }

        // 3. On-Device SLM persistent adaptation bias (saved synchronously on edit)
        val (adaptedCat, _) = OnDeviceMessageSlmEngine.findAdaptedPreference(
            rawText = combined,
            merchant = cleanTitle,
            senderOrTitle = ""
        )
        if (!adaptedCat.isNullOrBlank() && isUsableExpenseCategory(adaptedCat)) {
            return LearnedCategorySuggestion(
                categoryKey = adaptedCat.trim().uppercase(Locale.ROOT),
                sourceLabel = "AI memory"
            )
        }

        // 4. On-Device SLM neural category head
        val (slmCat, slmConf) = OnDeviceMessageSlmEngine.classifyManualTitleCategory(combined)
        if (slmConf >= 0.45f && isUsableExpenseCategory(slmCat)) {
            return LearnedCategorySuggestion(
                categoryKey = slmCat.trim().uppercase(Locale.ROOT),
                sourceLabel = "On-device AI"
            )
        }

        // 5. Deterministic merchant & keyword rules fallback
        val mapped = BankTransactionParser.CategoryMappingEngine.categorize(
            rawText = combined,
            title = cleanTitle,
            merchantName = cleanTitle
        )
        if (isUsableExpenseCategory(mapped)) {
            return LearnedCategorySuggestion(
                categoryKey = mapped.trim().uppercase(Locale.ROOT),
                sourceLabel = "Smart match"
            )
        }

        return null
    }

    /**
     * Automatically identifies category (and learned custom category/tags) when creating a new DebitItem
     * if category is blank or GENERAL, based on learned rules, past modifications, SLM memory, and keywords.
     */
    suspend fun applyLearnedCategoryToNewDebit(
        dao: FinMoneyDao,
        item: DebitItem
    ): DebitItem {
        val userId = item.userId
        ensureSanitizedOnce(dao, userId)

        val needsCategory = item.category.isBlank() ||
            item.category.equals(DebitCategory.GENERAL.name, ignoreCase = true)
        val needsTags = item.tags.isBlank()
        if (!needsCategory && !needsTags) return item

        val learnedRules = try {
            dao.getAllLearnedRulesDirect(userId)
        } catch (_: Exception) {
            emptyList()
        }
        val historicalDebits = try {
            dao.getAllDebitsDirect(userId)
        } catch (_: Exception) {
            emptyList()
        }

        val suggestion = suggestCategoryForTitleInput(
            title = item.title,
            notes = item.notes,
            learnedRules = learnedRules,
            historicalDebits = historicalDebits
        ) ?: return item

        var updated = item
        if (needsCategory && isUsableExpenseCategory(suggestion.categoryKey, suggestion.customCategoryName)) {
            updated = updated.copy(
                category = suggestion.categoryKey,
                customCategoryName = suggestion.customCategoryName.ifBlank { item.customCategoryName }
            )
        }
        if (needsTags && suggestion.tags.isNotEmpty()) {
            updated = updated.copy(tags = suggestion.tags.joinToString(","))
        }
        return updated
    }

    /**
     * Records income source modification feedback into the on-device SLM so future income credits
     * with matching titles automatically inherit the learned income category.
     */
    fun learnFromIncomeModification(
        title: String,
        oldTitle: String = "",
        category: String
    ) {
        val cleanCategory = category.trim().uppercase(Locale.ROOT)
        if (cleanCategory.isBlank() || cleanCategory == IncomeCategory.OTHER.name) return
        if (IncomeCategory.entries.none { it.name == cleanCategory }) return

        listOf(oldTitle, title)
            .map { normalizeCounterpartyKey(it) }
            .filter { isValidPatternKey(it) }
            .distinct()
            .forEach { key ->
                OnDeviceMessageSlmEngine.recordUserFeedback(
                    merchantOrKey = key,
                    correctedCategory = cleanCategory,
                    rejected = false,
                    preferredTitle = title.trim()
                )
            }
    }

    /**
     * Infers a learned IncomeCategory for a newly added income credit when its category is blank or OTHER.
     */
    fun inferLearnedIncomeCategory(title: String, currentCategory: String): String {
        val cleanCurrent = currentCategory.trim().uppercase(Locale.ROOT)
        if (cleanCurrent.isNotBlank() && cleanCurrent != IncomeCategory.OTHER.name) {
            return cleanCurrent
        }
        val (adaptedCat, _) = OnDeviceMessageSlmEngine.findAdaptedPreference(
            rawText = title.trim(),
            merchant = title.trim(),
            senderOrTitle = ""
        )
        val candidate = adaptedCat?.trim()?.uppercase(Locale.ROOT).orEmpty()
        return if (candidate.isNotBlank() &&
            candidate != IncomeCategory.OTHER.name &&
            IncomeCategory.entries.any { it.name == candidate }
        ) {
            candidate
        } else {
            cleanCurrent.ifBlank { IncomeCategory.OTHER.name }
        }
    }

    /**
     * Resets the in-memory sanitization flag (used in unit tests).
     */
    internal fun resetSessionCacheForTests() {
        sanitizedUsers.clear()
    }
}
