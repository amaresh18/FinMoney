package com.example.service.ai

import android.content.ComponentCallbacks2
import android.content.Context
import android.util.Log
import com.example.data.bank.BankTxType
import com.example.data.model.DebitCategory
import com.example.service.TransactionParser
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.io.InputStream
import kotlin.math.exp
import kotlin.math.ln

enum class SlmIntent {
    DEBIT,
    CREDIT,
    BALANCE_ONLY,
    INVALID_OR_PROMO
}

data class SlmPrediction(
    val intent: SlmIntent,
    val intentConfidence: Float,
    val intentMargin: Float,
    val probabilities: FloatArray,
    val category: String,
    val categoryConfidence: Float,
    val isFinancial: Boolean,
    val isInvalidEntry: Boolean,
    val rejectReason: String?,
    val inferenceTimeMicros: Long,
    val needsLlmReview: Boolean = false,
    val isSecondaryConfirmation: Boolean = false
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SlmPrediction) return false
        return intent == other.intent &&
            intentConfidence == other.intentConfidence &&
            category == other.category &&
            isFinancial == other.isFinancial &&
            isInvalidEntry == other.isInvalidEntry &&
            isSecondaryConfirmation == other.isSecondaryConfirmation &&
            rejectReason == other.rejectReason
    }

    override fun hashCode(): Int {
        var result = intent.hashCode()
        result = 31 * result + intentConfidence.hashCode()
        result = 31 * result + category.hashCode()
        result = 31 * result + isFinancial.hashCode()
        result = 31 * result + isInvalidEntry.hashCode()
        return result
    }
}

/**
 * Custom ultra-lightweight FinMoney Small Language Understanding Model (SLM).
 *
 * Design guarantees:
 * - Storage: single ~17 KB quantized JSON weight file shared identically with iOS (`finmoney_sms_slm_v1.json`).
 * - Zero eager startup allocation: lazy-loaded only on first notification/SMS classification.
 * - Low RAM & zero leak: truncated inputs (<= 480 chars), bounded 64-entry LRU cache,
 *   bounded 128-entry on-device adaptation table, and automatic `onTrimMemory()` eviction.
 * - Zero battery drain: 100% offline deterministic sub-millisecond inference, zero cellular radio wakeups.
 */
object OnDeviceMessageSlmEngine {

    private const val TAG = "FinMoneyOnDeviceSLM"
    private const val ASSET_FILE_NAME = "finmoney_sms_slm_v1.json"
    private const val PREFS_NAME = "finmoney_slm_adaptations_v1"
    private const val KEY_ADAPTATIONS_JSON = "adaptations_v1"

    private val PROMO_BAIT_REGEX = Regex(
        """flat\s+(?:\d+\s*%|(?:rs\.?|₹|inr)\s*[\d,]+)|\b\d+\s*%\s*(?:off|discount|cashback|back)\b|\b(?:up\s*to|upto)\s*(?:rs\.?|₹|inr)\s*[\d,]+|\b(?:get|win|earn|save|grab|enjoy|unlock|worth)\s+(?:flat\s+|up\s*to\s+|upto\s+)?(?:rs\.?|₹|inr)\s*[\d,]+|\b(?:starting\s+(?:at|from|@)|just|only)\s*(?:rs\.?|₹|inr)\s*[\d,]+|\b(?:apply|avail|grab|claim|shop|book|order|buy|invest|subscribe|activate|upgrade|unlock)\s+now\b|\b(?:know\s+more|check\s+eligibility|eligible\s+for|pre[- ]?qualified|prequalified|congratulations|congrats|t\s*&\s*c\s*(?:apply)?|valid\s+till|offer\s+valid|expires\s+(?:today|tonight|soon)|ending\s+soon|flash\s+sale|sale\s+is\s+live|weekend\s+deal|deal\s+of\s+the\s+day|reward\s+points?|bonus\s+points?|supercoins?|gift\s+(?:card|voucher)|promo\s+code|use\s+promo|no[\s-]?cost\s+emi|convert\s+to\s+emi|flexipay|smartemi|zero\s+markup|lounge\s+access|free\s+delivery|complimentary|welcome\s+benefit|when\s+you\s+spend|on\s+spends?\s+of|min(?:imum)?\s+(?:spend|order|txn)|credited\s+in\s+\d+\s*min|credited\s+instantly|wallet\s+bonus|off\s+on\s+(?:your|dining|bills|flights|hotels|shopping|first)|instant\s+discount|extra\s+off|assured\s+cashback|cashback\s+up\s*to|cashback\s+upto|exclusive\s+for\s+you|just\s+for\s+you|only\s+for\s+you|waiting\s+for\s+you|unclaimed|bumper|jackpot|refer\s+friends?|invite\s+friends?|new\s+fund\s+offer|fd\s+rate|%\s*p\.a\.?|webinar|survey|download\s+app)\b""",
        RegexOption.IGNORE_CASE
    )

    private val UNMISTAKABLE_PROMO_REGEX = Regex(
        """flat\s+(?:\d+\s*%|(?:rs\.?|₹|inr)\s*[\d,]+)|\b(?:avail|grab|shop|book|order)\s+now\b|\b(?:use\s+code|coupon\s+code|promo\s+code|scratch\s+card|spin\s+to\s+win|pre[- ]?approved|preapproved|pre[- ]?qualified|prequalified|no[\s-]?cost\s+emi|flash\s+sale|sale\s+is\s+live|when\s+you\s+spend|on\s+spends?\s+of|min(?:imum)?\s+spend)\b""",
        RegexOption.IGNORE_CASE
    )

    private data class SlmWeights(
        val modelId: String,
        val maxInputChars: Int,
        val maxCacheEntries: Int,
        val maxUserAdaptations: Int,
        val minIntentConfidence: Float,
        val minIntentMargin: Float,
        val invalidVetoThreshold: Float,
        val balanceOnlyThreshold: Float,
        val minCategoryConfidence: Float,
        val intentLabels: List<String>,
        val categoryLabels: List<String>,
        val intentBiases: FloatArray,
        val intentTokens: Map<String, FloatArray>,
        val structuralWeights: Map<String, FloatArray>,
        val categoryBiases: FloatArray,
        val categoryKeywordScores: Map<String, Map<Int, Float>>,
        val otpTerms: List<String>,
        val deliveryTerms: List<String>,
        val billDueTerms: List<String>,
        val promoTerms: List<String>,
        val rechargePromptTerms: List<String>,
        val requestTerms: List<String>,
        val failureTerms: List<String>,
        val chatTerms: List<String>,
        val settledCreditSignals: List<String>,
        val settledDebitSignals: List<String>,
        val balanceMarkers: List<String>,
        val secondaryConfirmationSignals: List<String> = emptyList()
    )

    private val lock = Any()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var cachedWeights: SlmWeights? = null

    @Volatile
    private var customJsonOverride: String? = null

    @Volatile
    private var adaptationsLoadedFromPrefs: Boolean = false

    private val inferenceCache = object : LinkedHashMap<String, SlmPrediction>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SlmPrediction>?): Boolean {
            return size > (cachedWeights?.maxCacheEntries ?: 64)
        }
    }

    private data class AdaptationBias(
        val category: String?,
        val rejectWeight: Float,
        val preferredTitle: String? = null,
        val updatedAtMs: Long = System.currentTimeMillis()
    )

    private val userAdaptations = object : LinkedHashMap<String, AdaptationBias>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AdaptationBias>?): Boolean {
            return size > (cachedWeights?.maxUserAdaptations ?: 128)
        }
    }

    /**
     * Captures application context only (zero I/O, zero weights decoded at startup).
     */
    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /**
     * Allows deterministic injection in JVM unit tests or dynamic updates.
     */
    fun loadFromJsonString(jsonString: String) {
        synchronized(lock) {
            customJsonOverride = jsonString
            cachedWeights = parseWeights(jsonString)
            inferenceCache.clear()
        }
    }

    fun loadFromStream(stream: InputStream) {
        val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        loadFromJsonString(text)
    }

    fun isWeightsLoadedInMemory(): Boolean = cachedWeights != null

    fun cacheSizeForTests(): Int = synchronized(lock) { inferenceCache.size }

    fun adaptationCountForTests(): Int = synchronized(lock) {
        ensureAdaptationsLoadedLocked()
        userAdaptations.size
    }

    /**
     * Releases decoded weights and inference cache when the Android OS signals low memory or backgrounding.
     * Seamlessly reloads on the next transaction message without losing user data.
     */
    fun onTrimMemory(level: Int) {
        @Suppress("DEPRECATION")
        val shouldEvictCache = level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE ||
            level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        @Suppress("DEPRECATION")
        val shouldDropWeights = level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND

        if (shouldDropWeights) {
            trimMemory(dropWeights = true)
        } else if (shouldEvictCache) {
            trimMemory(dropWeights = false)
        }
    }

    fun trimMemory(dropWeights: Boolean = true) {
        synchronized(lock) {
            inferenceCache.clear()
            if (dropWeights) {
                cachedWeights = null
            }
        }
    }

    /**
     * Clears in-memory adaptations only, forcing next inference to reload from disk (useful in restart tests).
     */
    fun reloadAdaptationsFromStorageForTests() {
        synchronized(lock) {
            inferenceCache.clear()
            userAdaptations.clear()
            adaptationsLoadedFromPrefs = false
        }
    }

    fun resetForTests() {
        synchronized(lock) {
            cachedWeights = null
            customJsonOverride = null
            inferenceCache.clear()
            userAdaptations.clear()
            adaptationsLoadedFromPrefs = false
            try {
                appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    ?.edit()
                    ?.clear()
                    ?.commit()
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Records persistent on-device adaptation bias when the user edits a pending category/title,
     * approves a notification/expense, or rejects a false positive message.
     * Bounded at 128 entries and persisted cleanly across app restarts.
     */
    fun recordUserFeedback(
        merchantOrKey: String,
        correctedCategory: String? = null,
        rejected: Boolean = false,
        preferredTitle: String? = null
    ) {
        val normalizedKey = merchantOrKey.trim().lowercase()
        if (normalizedKey.length < 3) return
        val cleanCategory = correctedCategory?.trim()?.takeIf { it.isNotBlank() }
        val cleanTitle = preferredTitle?.trim()?.takeIf { it.isNotBlank() }?.take(64)

        synchronized(lock) {
            ensureAdaptationsLoadedLocked()
            val prev = userAdaptations[normalizedKey]
            val newRejectWeight = if (rejected) {
                ((prev?.rejectWeight ?: 0f) + 1.4f).coerceAtMost(4.5f)
            } else {
                0f
            }
            userAdaptations[normalizedKey] = AdaptationBias(
                category = cleanCategory ?: prev?.category,
                rejectWeight = newRejectWeight,
                preferredTitle = cleanTitle ?: prev?.preferredTitle,
                updatedAtMs = System.currentTimeMillis()
            )
            inferenceCache.clear()
            persistAdaptationsLocked()
        }
        try {
            OnDeviceGenAiLlmEngine.invalidatePredictionCache()
        } catch (_: Throwable) {
        }
    }

    /**
     * Looks up a user-learned (category, preferredTitle) override matching text, merchant, or sender.
     */
    fun findAdaptedPreference(
        rawText: String,
        merchant: String = "",
        senderOrTitle: String = ""
    ): Pair<String?, String?> {
        val combined = "$senderOrTitle $merchant $rawText".trim().lowercase()
        if (combined.isBlank()) return null to null
        synchronized(lock) {
            ensureAdaptationsLoadedLocked()
            var matchedBias: AdaptationBias? = null
            var bestLen = 0
            for ((key, bias) in userAdaptations) {
                if (bias.rejectWeight > 0f) continue
                if (combined.contains(key) && key.length >= bestLen) {
                    matchedBias = bias
                    bestLen = key.length
                }
            }
            return matchedBias?.category to matchedBias?.preferredTitle
        }
    }

    /**
     * Classifies a manual transaction title/description using persisted user adaptations first,
     * falling back to the on-device neural category head without requiring bank SMS currency guards.
     */
    fun classifyManualTitleCategory(titleOrNotes: String): Pair<String, Float> {
        val trimmed = titleOrNotes.trim()
        if (trimmed.isBlank()) return DebitCategory.GENERAL.name to 0f

        val (adaptedCat, _) = findAdaptedPreference(rawText = trimmed, merchant = trimmed, senderOrTitle = "")
        if (!adaptedCat.isNullOrBlank() && !adaptedCat.equals(DebitCategory.GENERAL.name, ignoreCase = true)) {
            return adaptedCat to 0.96f
        }

        val weights = ensureWeightsLoaded()
        val lower = trimmed.lowercase()
        val normalized = lower.replace(Regex("""[^a-z0-9_₹$]"""), " ")
        val words = normalized.split(Regex("""\s+""")).filter { it.isNotEmpty() }.take(32)
        val tokens = LinkedHashSet<String>(words.size * 2)
        for (i in words.indices) {
            val w = words[i]
            tokens.add(w)
            if (i + 1 < words.size) {
                tokens.add("${w}_${words[i + 1]}")
            }
        }
        return predictCategory(weights, tokens, lower, SlmIntent.DEBIT)
    }

    /**
     * Builds a compact prompt-friendly summary of the user's top self-learned rules & rejections
     * to steer on-device Gemini Nano / FoundationModels output dynamically.
     */
    fun getTopLearnedHintsForPrompt(maxItems: Int = 12): String {
        synchronized(lock) {
            ensureAdaptationsLoadedLocked()
            if (userAdaptations.isEmpty()) return ""
            val entries = userAdaptations.entries
                .sortedByDescending { it.value.updatedAtMs }
                .take(maxItems.coerceIn(1, 20))
            return buildString {
                for ((idx, entry) in entries.withIndex()) {
                    if (idx > 0) append("; ")
                    val k = entry.key.take(28)
                    val b = entry.value
                    if (b.rejectWeight >= 2.0f) {
                        append("skip:").append(k)
                    } else {
                        append(k).append("=>").append(b.category ?: "GENERAL")
                        val t = b.preferredTitle?.takeIf { it.isNotBlank() && !it.equals(k, ignoreCase = true) }
                        if (t != null) append("(\"").append(t.take(24)).append("\")")
                    }
                    if (length >= 420) break
                }
            }.take(450)
        }
    }

    private fun ensureAdaptationsLoadedLocked() {
        if (adaptationsLoadedFromPrefs) return
        adaptationsLoadedFromPrefs = true
        val ctx = appContext ?: return
        try {
            val rawJson = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_ADAPTATIONS_JSON, null)
                ?.takeIf { it.isNotBlank() } ?: return
            val arr = JsonParser.parseString(rawJson).asJsonArray
            for (el in arr) {
                if (!el.isJsonObject) continue
                val obj = el.asJsonObject
                val key = obj.get("key")?.takeIf { !it.isJsonNull }?.asString?.trim()?.lowercase() ?: continue
                if (key.length < 3) continue
                val cat = obj.get("category")?.takeIf { !it.isJsonNull }?.asString?.trim()?.takeIf { it.isNotBlank() }
                val rw = obj.get("rejectWeight")?.takeIf { !it.isJsonNull }?.asFloat ?: 0f
                val title = obj.get("preferredTitle")?.takeIf { !it.isJsonNull }?.asString?.trim()?.takeIf { it.isNotBlank() }
                val ts = obj.get("updatedAtMs")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                userAdaptations[key] = AdaptationBias(
                    category = cat,
                    rejectWeight = rw,
                    preferredTitle = title,
                    updatedAtMs = ts
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed loading persisted SLM adaptations: ${e.message}")
        }
    }

    private fun persistAdaptationsLocked() {
        val ctx = appContext ?: return
        try {
            val arr = JsonArray()
            for ((key, bias) in userAdaptations) {
                val obj = JsonObject()
                obj.addProperty("key", key)
                if (bias.category != null) obj.addProperty("category", bias.category)
                obj.addProperty("rejectWeight", bias.rejectWeight)
                if (bias.preferredTitle != null) obj.addProperty("preferredTitle", bias.preferredTitle)
                obj.addProperty("updatedAtMs", bias.updatedAtMs)
                arr.add(obj)
            }
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ADAPTATIONS_JSON, arr.toString())
                .apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed persisting SLM adaptations: ${e.message}")
        }
    }

    fun predict(
        rawText: String,
        senderOrTitle: String = "",
        sourcePackage: String = ""
    ): SlmPrediction {
        val startNs = System.nanoTime()
        val weights = ensureWeightsLoaded()
        synchronized(lock) {
            ensureAdaptationsLoadedLocked()
        }
        val clippedBody = rawText
            .replace("&nbsp;", " ")
            .replace("\u00A0", " ")
            .trim()
            .take(weights.maxInputChars)
        val clippedSender = senderOrTitle.trim().take(80)
        val pkgLower = sourcePackage.trim().lowercase()

        val cacheKey = "$clippedSender|$pkgLower|$clippedBody"
        synchronized(lock) {
            inferenceCache[cacheKey]?.let { return it }
        }

        val combinedLower = if (clippedSender.isBlank()) {
            clippedBody.lowercase()
        } else {
            "$clippedSender $clippedBody".lowercase()
        }

        val prediction = runInference(
            weights = weights,
            clippedBody = clippedBody,
            clippedSender = clippedSender,
            combinedLower = combinedLower,
            pkgLower = pkgLower,
            startNs = startNs
        )

        synchronized(lock) {
            inferenceCache[cacheKey] = prediction
        }
        return prediction
    }

    private fun runInference(
        weights: SlmWeights,
        clippedBody: String,
        clippedSender: String,
        combinedLower: String,
        pkgLower: String,
        startNs: Long
    ): SlmPrediction {
        // 1. Tokenize normalized unigrams + bigrams with bounded capacity
        val normalizedForTokens = combinedLower
            .replace("rec'd", "rec_d")
            .replace("pre-approved", "pre_approved")
            .replace("pre-qualified", "pre_qualified")
            .replace("no-cost", "no_cost")
            .replace("t&c", "t_c")
            .replace("upi/dr", "upi_dr")
            .replace("upi/cr", "upi_cr")
            .replace("upi-dr", "upi_dr")
            .replace("upi-cr", "upi_cr")
            .replace("refer & earn", "refer_earn")
            .replace("refer and earn", "refer_earn")
            .replace(Regex("""[^a-z0-9_₹$]"""), " ")

        val rawWords = normalizedForTokens.split(Regex("""\s+"""))
            .filter { it.isNotEmpty() }
            .take(72)

        val featureTokens = LinkedHashSet<String>(rawWords.size * 2)
        for (i in rawWords.indices) {
            val w = rawWords[i]
            featureTokens.add(w)
            if (i + 1 < rawWords.size) {
                featureTokens.add("${w}_${rawWords[i + 1]}")
            }
        }

        // 2. Deterministic structural signals shared identically across Android & iOS
        val hasSettledCredit = weights.settledCreditSignals.any { combinedLower.contains(it) }
        val hasSettledDebit = weights.settledDebitSignals.any { combinedLower.contains(it) }
        val isCreditToThirdParty = (combinedLower.contains("is debited") || combinedLower.contains("debited from") ||
            combinedLower.contains("debited for") || combinedLower.contains("was debited") ||
            combinedLower.contains("has been debited")) &&
            (combinedLower.contains("credited to") && !combinedLower.contains("credited to your") &&
                !combinedLower.contains("credited to a/c") && !combinedLower.contains("credited to account"))

        val hasCurrency = combinedLower.contains("₹") || combinedLower.contains("rs") ||
            combinedLower.contains("inr") || combinedLower.contains("rupees") ||
            combinedLower.contains("usd") || combinedLower.contains("$")
        // Strict account/card identifier: bare word "card" or "upi" MUST NOT qualify (marketing pushes say "Credit Card" / "UPI")
        val hasMaskedAcct = combinedLower.contains("a/c") || combinedLower.contains("acct") ||
            combinedLower.contains("account") ||
            Regex("""(?:xx|\*\*|x)\d{4}\b""").containsMatchIn(combinedLower) ||
            Regex("""\bcard\s+(?:ending|xx|\*\*|\d{4})\b""").containsMatchIn(combinedLower) ||
            Regex("""\bending\s+(?:in\s+|with\s+)?\d{4}\b""").containsMatchIn(combinedLower)
        val hasRefId = combinedLower.contains("utr") || combinedLower.contains("rrn") ||
            combinedLower.contains("ref no") || combinedLower.contains("reference no") ||
            combinedLower.contains("txn id") || combinedLower.contains("transaction id") ||
            combinedLower.contains("upi_dr") || combinedLower.contains("upi_cr")

        val isMessengerPkg = pkgLower.contains("whatsapp") || pkgLower.contains("telegram") || pkgLower.contains("signal")

        // Promotional bait detection (regex catches flat ₹500 off, flat 25% off, 15% cashback, get/win/save/enjoy ₹X, spend-X-get-Y, etc.)
        val hasPromoBaitPattern = PROMO_BAIT_REGEX.containsMatchIn(combinedLower)
        val hasPromoTerm = weights.promoTerms.any { combinedLower.contains(it) } || hasPromoBaitPattern
        val hasUnmistakablePromoBait = UNMISTAKABLE_PROMO_REGEX.containsMatchIn(combinedLower)
        val hasStrictSettledBankEvent = ((hasSettledDebit || combinedLower.contains("charged to")) && hasMaskedAcct) ||
            combinedLower.contains("debited from a/c") ||
            combinedLower.contains("debited from account") ||
            combinedLower.contains("cashback credited to") ||
            combinedLower.contains("cashback received in") ||
            combinedLower.contains("cashback of inr") ||
            combinedLower.contains("cashback of rs") ||
            combinedLower.contains("cashback of ₹") ||
            (combinedLower.contains("refund") && hasSettledCredit) ||
            (hasRefId && (hasSettledDebit || hasSettledCredit))

        // Evaluate strict non-financial guards
        var guardReason: String? = null
        if (weights.otpTerms.any { combinedLower.contains(it) } && !hasSettledDebit && !hasSettledCredit &&
            !combinedLower.contains("debited") && !combinedLower.contains("credited")) {
            guardReason = "OTP / verification security alert"
        } else if (weights.deliveryTerms.any { combinedLower.contains(it) } && !hasSettledDebit &&
            !combinedLower.contains("debited") && !combinedLower.contains("paid rs") && !combinedLower.contains("paid ₹")) {
            guardReason = "Delivery or order tracking update"
        } else if (weights.requestTerms.any { combinedLower.contains(it) }) {
            guardReason = "Unsettled UPI/payment collect request"
        } else if (weights.failureTerms.any { combinedLower.contains(it) }) {
            guardReason = "Failed or declined transaction"
        } else if (weights.billDueTerms.any { combinedLower.contains(it) } && !hasSettledDebit &&
            !combinedLower.contains("payment received")) {
            guardReason = "Upcoming bill due or statement alert"
        } else if (weights.rechargePromptTerms.any { combinedLower.contains(it) } && !hasSettledDebit &&
            !combinedLower.contains("recharge successful") && !combinedLower.contains("debited")) {
            guardReason = "Recharge / plan expiry reminder"
        } else if (hasPromoTerm && (hasUnmistakablePromoBait || !hasStrictSettledBankEvent)) {
            guardReason = "Promotional, loan, or cashback offer"
        } else if ((isMessengerPkg || weights.chatTerms.any { combinedLower.contains(it) }) &&
            !combinedLower.contains("debited") && !combinedLower.contains("credited") && !combinedLower.contains("avl bal")) {
            guardReason = "Personal chat message"
        }

        // OTP 6-digit number collision check: e.g. "584920 is your code..."
        val hasOtpTerm = weights.otpTerms.any { combinedLower.contains(it) }
        val hasSixDigitCode = Regex("""\b\d{6}\b""").containsMatchIn(clippedBody)
        val hasOtpCollision = hasOtpTerm && hasSixDigitCode && !hasSettledDebit && !hasSettledCredit && !hasRefId

        val hasBalanceMarker = weights.balanceMarkers.any { combinedLower.contains(it) } ||
            (combinedLower.contains("balance") && !combinedLower.contains("minimum balance"))
        val hasAnyActionVerb = hasStrictSettledBankEvent || hasSettledDebit || hasSettledCredit ||
            featureTokens.contains("debited") || featureTokens.contains("credited") ||
            featureTokens.contains("deducted") || featureTokens.contains("utilized") ||
            featureTokens.contains("utilised") || featureTokens.contains("billed") ||
            featureTokens.contains("swiped") || featureTokens.contains("charged") ||
            featureTokens.contains("nach") ||
            featureTokens.contains("ecs") || featureTokens.contains("settled") ||
            featureTokens.contains("paid") || featureTokens.contains("spent") ||
            featureTokens.contains("received") || featureTokens.contains("withdrawn") ||
            featureTokens.contains("deposited") || featureTokens.contains("refunded") ||
            combinedLower.contains("used at ") || combinedLower.contains("used on ") ||
            combinedLower.contains("used for ") ||
            combinedLower.contains("payment successful") ||
            combinedLower.contains("payment confirmed") ||
            combinedLower.contains("recharge successful")
        val isBalanceOnlyCue = hasBalanceMarker && !hasAnyActionVerb && !hasRefId
        // NEVER let a bare bank/UPI sender name + currency bypass invalid/promo veto!
        // Require a real settled debit/credit verb OR masked account/ref combined with an action verb.
        // A confirmed settled bank/card event stays protected even if the bank appends a footer like
        // "Convert to EMI", "Earn reward points", or "Click here".
        val hasStrongBankEvidence = hasStrictSettledBankEvent || (
            !hasPromoTerm && (
                (hasSettledDebit || hasSettledCredit) ||
                    (hasCurrency && (hasMaskedAcct || hasRefId) && hasAnyActionVerb)
                )
            )

        val activeStructFeatures = ArrayList<String>(7)
        if (hasCurrency) activeStructFeatures.add("feat:has_currency")
        if (hasMaskedAcct) activeStructFeatures.add("feat:has_masked_acct")
        if (hasRefId) activeStructFeatures.add("feat:has_ref_id")
        if (hasSettledDebit) activeStructFeatures.add("feat:settled_debit_verb")
        if (hasSettledCredit) activeStructFeatures.add("feat:settled_credit_verb")
        if (isCreditToThirdParty) activeStructFeatures.add("feat:credit_to_third_party")
        if (isBalanceOnlyCue) activeStructFeatures.add("feat:balance_only_cue")
        if (guardReason != null) activeStructFeatures.add("feat:invalid_guard_hit")
        if (hasPromoBaitPattern) activeStructFeatures.add("feat:promo_pattern_hit")
        if (hasOtpCollision) activeStructFeatures.add("feat:otp_collision")
        if (!hasCurrency && !hasAnyActionVerb) activeStructFeatures.add("feat:no_currency_no_verb")

        // 3. Linear 4-class intent scoring
        val logits = weights.intentBiases.copyOf()
        for (tok in featureTokens) {
            val w = weights.intentTokens[tok] ?: continue
            for (c in 0 until 4) {
                logits[c] += w[c]
            }
        }
        for (feat in activeStructFeatures) {
            val w = weights.structuralWeights[feat] ?: continue
            for (c in 0 until 4) {
                logits[c] += w[c]
            }
        }

        // Apply bounded user adaptation penalty if sender/text was repeatedly rejected
        var adaptedCategoryOverride: String? = null
        synchronized(lock) {
            for ((adaptKey, bias) in userAdaptations) {
                if (combinedLower.contains(adaptKey)) {
                    logits[3] += bias.rejectWeight
                    if (bias.category != null) adaptedCategoryOverride = bias.category
                }
            }
        }

        val probs = softmax(logits)
        val pDebit = probs[0]
        val pCredit = probs[1]
        val pBalance = probs[2]
        val pInvalid = probs[3]

        // Pick top and second best probability
        var topIdx = 0
        var secondProb = 0f
        for (i in 1 until 4) {
            if (probs[i] > probs[topIdx]) {
                secondProb = probs[topIdx]
                topIdx = i
            } else if (probs[i] > secondProb) {
                secondProb = probs[i]
            }
        }
        val topProb = probs[topIdx]
        val margin = (topProb - secondProb).coerceAtLeast(0f)

        // Balanced anti-promo + high-recall decision gating:
        // Strictly reject promos, marketing offers, OTPs, bill-due notices, collect requests, and zero-evidence text,
        // while keeping legitimate settled bank/UPI/card debit & credit alerts intact.
        var needsLlmReview = false
        val (finalIntent, rejectReason) = when {
            guardReason != null -> SlmIntent.INVALID_OR_PROMO to guardReason
            hasOtpCollision -> SlmIntent.INVALID_OR_PROMO to "OTP collision guard"
            pInvalid >= weights.invalidVetoThreshold && !hasStrongBankEvidence ->
                SlmIntent.INVALID_OR_PROMO to "SLM classified as non-financial or promotional message"
            isBalanceOnlyCue || (pBalance >= weights.balanceOnlyThreshold && !hasSettledDebit && !hasSettledCredit && !hasAnyActionVerb) ->
                SlmIntent.BALANCE_ONLY to null
            topIdx == 3 && !hasStrongBankEvidence ->
                SlmIntent.INVALID_OR_PROMO to "Non-financial message"
            !hasAnyActionVerb && !hasRefId ->
                SlmIntent.INVALID_OR_PROMO to "No settled debit/credit verb or transaction reference"
            !hasCurrency && !hasSettledDebit && !hasSettledCredit && !hasMaskedAcct ->
                SlmIntent.INVALID_OR_PROMO to "Missing transaction currency"
            topProb < weights.minIntentConfidence || margin < weights.minIntentMargin -> {
                needsLlmReview = true
                val fallbackIntent = when {
                    isCreditToThirdParty -> SlmIntent.DEBIT
                    hasSettledCredit && !hasSettledDebit -> SlmIntent.CREDIT
                    topIdx == 1 && !hasSettledDebit -> SlmIntent.CREDIT
                    else -> SlmIntent.DEBIT
                }
                fallbackIntent to null
            }
            isCreditToThirdParty -> SlmIntent.DEBIT to null
            topIdx == 1 -> SlmIntent.CREDIT to null
            else -> SlmIntent.DEBIT to null
        }

        val isInvalid = finalIntent == SlmIntent.INVALID_OR_PROMO
        val isFinancial = !isInvalid

        // 4. 20-class Category Scoring
        val (predictedCategory, categoryConfidence) = if (adaptedCategoryOverride != null) {
            adaptedCategoryOverride!! to 0.92f
        } else {
            predictCategory(weights, featureTokens, combinedLower, finalIntent)
        }
        if (predictedCategory == DebitCategory.GENERAL.name) {
            needsLlmReview = true
        }

        val hasPrimaryBankLedgerCue = hasMaskedAcct && (
            combinedLower.contains("debited") ||
                combinedLower.contains("credited") ||
                combinedLower.contains("withdrawn") ||
                combinedLower.contains("deposited") ||
                combinedLower.contains("spent on") ||
                combinedLower.contains("charged")
            )
        val isBillerOrWalletApp = pkgLower.contains("phonepe") ||
            pkgLower.contains("paytm") ||
            pkgLower.contains("gpay") ||
            pkgLower.contains("paisa") ||
            pkgLower.contains("cred") ||
            pkgLower.contains("bhim") ||
            pkgLower.contains("amazon")
        val isSecondaryConfirmation = isFinancial &&
            finalIntent != SlmIntent.BALANCE_ONLY &&
            !hasPrimaryBankLedgerCue &&
            (isBillerOrWalletApp || weights.secondaryConfirmationSignals.any { combinedLower.contains(it) })

        val elapsedMicros = ((System.nanoTime() - startNs) / 1_000L).coerceAtLeast(1L)

        return SlmPrediction(
            intent = finalIntent,
            intentConfidence = topProb,
            intentMargin = margin,
            probabilities = probs,
            category = predictedCategory,
            categoryConfidence = categoryConfidence,
            isFinancial = isFinancial,
            isInvalidEntry = isInvalid,
            rejectReason = rejectReason,
            inferenceTimeMicros = elapsedMicros,
            needsLlmReview = needsLlmReview,
            isSecondaryConfirmation = isSecondaryConfirmation
        )
    }

    private fun predictCategory(
        weights: SlmWeights,
        tokens: Set<String>,
        combinedLower: String,
        intent: SlmIntent
    ): Pair<String, Float> {
        val n = weights.categoryLabels.size
        val catLogits = weights.categoryBiases.copyOf()

        for (tok in tokens) {
            val boosts = weights.categoryKeywordScores[tok] ?: continue
            for ((catIdx, score) in boosts) {
                if (catIdx in 0 until n) catLogits[catIdx] += score
            }
        }

        // Substring check for compound keys like reliance_fresh or tata_power
        for ((key, boosts) in weights.categoryKeywordScores) {
            if (key.contains("_")) {
                val phrase = key.replace("_", " ")
                if (combinedLower.contains(phrase)) {
                    for ((catIdx, score) in boosts) {
                        if (catIdx in 0 until n) catLogits[catIdx] += score
                    }
                }
            }
        }

        if (intent == SlmIntent.CREDIT && (combinedLower.contains("salary") || combinedLower.contains("stipend"))) {
            val salaryIdx = weights.categoryLabels.indexOf("SALARY")
            if (salaryIdx >= 0) catLogits[salaryIdx] += 4.5f
        }

        val probs = softmax(catLogits)
        var bestIdx = 0
        for (i in 1 until probs.size) {
            if (probs[i] > probs[bestIdx]) bestIdx = i
        }
        val bestProb = probs[bestIdx]
        val label = if (bestProb >= weights.minCategoryConfidence) {
            weights.categoryLabels[bestIdx]
        } else {
            DebitCategory.GENERAL.name
        }
        return label to bestProb
    }

    private fun softmax(logits: FloatArray): FloatArray {
        if (logits.isEmpty()) return FloatArray(0)
        var maxLogit = logits[0]
        for (i in 1 until logits.size) {
            if (logits[i] > maxLogit) maxLogit = logits[i]
        }
        var sum = 0.0
        val out = FloatArray(logits.size)
        for (i in logits.indices) {
            val e = exp((logits[i] - maxLogit).toDouble())
            out[i] = e.toFloat()
            sum += e
        }
        if (sum > 0.0) {
            val inv = (1.0 / sum).toFloat()
            for (i in out.indices) out[i] *= inv
        }
        return out
    }

    private fun ensureWeightsLoaded(): SlmWeights {
        cachedWeights?.let { return it }
        synchronized(lock) {
            cachedWeights?.let { return it }
            val json = customJsonOverride ?: readModelJsonString()
            val parsed = parseWeights(json)
            cachedWeights = parsed
            return parsed
        }
    }

    private fun readModelJsonString(): String {
        appContext?.let { ctx ->
            try {
                ctx.assets.open(ASSET_FILE_NAME).bufferedReader(Charsets.UTF_8).use {
                    return it.readText()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Asset load fallback: ${e.message}")
            }
        }

        val classLoader = OnDeviceMessageSlmEngine::class.java.classLoader
        classLoader?.getResourceAsStream(ASSET_FILE_NAME)?.let { stream ->
            return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }

        val candidatePaths = listOf(
            "app/src/main/assets/$ASSET_FILE_NAME",
            "src/main/assets/$ASSET_FILE_NAME",
            "shared/ml-model/$ASSET_FILE_NAME",
            "../shared/ml-model/$ASSET_FILE_NAME"
        )
        for (path in candidatePaths) {
            val f = File(path)
            if (f.exists() && f.isFile) {
                return f.readText(Charsets.UTF_8)
            }
        }

        throw IllegalStateException("FinMoney on-device SLM model file '$ASSET_FILE_NAME' not found.")
    }

    private fun parseWeights(jsonString: String): SlmWeights {
        val root = JsonParser.parseString(jsonString).asJsonObject
        val modelId = root.get("modelId")?.takeIf { !it.isJsonNull }?.asString ?: "finmoney_sms_slm_v1"
        val cfg = root.getAsJsonObject("config")
        val intentLabels = cfg.getAsJsonArray("intentLabels").toStringList()
        val categoryLabels = cfg.getAsJsonArray("categoryLabels").toStringList()
        val categoryIndexMap = categoryLabels.withIndex().associate { it.value to it.index }

        val intentObj = root.getAsJsonObject("intentModel")
        val intentBiases = intentObj.getAsJsonArray("biases").toFloatArray()
        val tokenWeightsObj = intentObj.getAsJsonObject("tokenWeights")
        val intentTokens = HashMap<String, FloatArray>(tokenWeightsObj.size())
        for (key in tokenWeightsObj.keySet()) {
            intentTokens[key] = tokenWeightsObj.getAsJsonArray(key).toFloatArray()
        }

        val structWeightsObj = intentObj.getAsJsonObject("structuralWeights")
        val structuralWeights = HashMap<String, FloatArray>(structWeightsObj.size())
        for (key in structWeightsObj.keySet()) {
            structuralWeights[key] = structWeightsObj.getAsJsonArray(key).toFloatArray()
        }

        val catObj = root.getAsJsonObject("categoryModel")
        val catBiases = catObj.getAsJsonArray("biases").toFloatArray()
        val catBoostsObj = catObj.getAsJsonObject("keywordCategoryBoosts")
        val categoryKeywordScores = HashMap<String, Map<Int, Float>>(catBoostsObj.size())
        for (tok in catBoostsObj.keySet()) {
            val scoreMapObj = catBoostsObj.getAsJsonObject(tok)
            val perCat = HashMap<Int, Float>(scoreMapObj.size())
            for (catName in scoreMapObj.keySet()) {
                val idx = categoryIndexMap[catName] ?: continue
                perCat[idx] = scoreMapObj.get(catName).asFloat
            }
            if (perCat.isNotEmpty()) {
                categoryKeywordScores[tok] = perCat
            }
        }

        val guardsObj = root.getAsJsonObject("guards")

        return SlmWeights(
            modelId = modelId,
            maxInputChars = cfg.optInt("maxInputChars", 480),
            maxCacheEntries = cfg.optInt("maxCacheEntries", 64),
            maxUserAdaptations = cfg.optInt("maxUserAdaptations", 128),
            minIntentConfidence = cfg.optFloat("minIntentConfidence", 0.60f),
            minIntentMargin = cfg.optFloat("minIntentMargin", 0.10f),
            invalidVetoThreshold = cfg.optFloat("invalidVetoThreshold", 0.52f),
            balanceOnlyThreshold = cfg.optFloat("balanceOnlyThreshold", 0.55f),
            minCategoryConfidence = cfg.optFloat("minCategoryConfidence", 0.32f),
            intentLabels = intentLabels,
            categoryLabels = categoryLabels,
            intentBiases = intentBiases,
            intentTokens = intentTokens,
            structuralWeights = structuralWeights,
            categoryBiases = catBiases,
            categoryKeywordScores = categoryKeywordScores,
            otpTerms = guardsObj.getAsJsonArray("otpTerms").toStringList(),
            deliveryTerms = guardsObj.getAsJsonArray("deliveryTerms").toStringList(),
            billDueTerms = guardsObj.getAsJsonArray("billDueTerms").toStringList(),
            promoTerms = guardsObj.getAsJsonArray("promoTerms").toStringList(),
            rechargePromptTerms = guardsObj.getAsJsonArray("rechargePromptTerms").toStringList(),
            requestTerms = guardsObj.getAsJsonArray("requestTerms").toStringList(),
            failureTerms = guardsObj.getAsJsonArray("failureTerms").toStringList(),
            chatTerms = guardsObj.getAsJsonArray("chatTerms").toStringList(),
            settledCreditSignals = guardsObj.getAsJsonArray("settledCreditSignals").toStringList(),
            settledDebitSignals = guardsObj.getAsJsonArray("settledDebitSignals").toStringList(),
            balanceMarkers = guardsObj.getAsJsonArray("balanceMarkers").toStringList(),
            secondaryConfirmationSignals = guardsObj.getAsJsonArray("secondaryConfirmationSignals")?.toStringList() ?: emptyList()
        )
    }

    private fun JsonObject.optInt(key: String, default: Int): Int {
        val el = get(key) ?: return default
        return if (el.isJsonNull) default else el.asInt
    }

    private fun JsonObject.optFloat(key: String, default: Float): Float {
        val el = get(key) ?: return default
        return if (el.isJsonNull) default else el.asFloat
    }

    private fun JsonArray.toStringList(): List<String> {
        val list = ArrayList<String>(size())
        for (i in 0 until size()) {
            list.add(get(i).asString)
        }
        return list
    }

    private fun JsonArray.toFloatArray(): FloatArray {
        val arr = FloatArray(size())
        for (i in 0 until size()) {
            arr[i] = get(i).asFloat
        }
        return arr
    }
}
