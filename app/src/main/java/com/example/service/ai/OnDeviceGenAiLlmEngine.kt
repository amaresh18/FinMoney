package com.example.service.ai

import android.content.ComponentCallbacks2
import android.os.Build
import android.util.Log
import com.example.data.model.DebitCategory
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.decision.DecisionMaker
import com.google.mlkit.genai.decision.DecisionMaking
import com.google.mlkit.genai.decision.TextPart as DecisionTextPart
import com.google.mlkit.genai.decision.Content as DecisionContent
import com.google.mlkit.genai.decision.booleanQuestion
import com.google.mlkit.genai.decision.choiceQuestion
import com.google.mlkit.genai.decision.decisionRequest
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.SystemInstruction
import com.google.mlkit.genai.prompt.TextPart as PromptTextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.google.gson.JsonParser
import java.util.concurrent.atomic.AtomicInteger

enum class LocalLlmBackendStatus {
    UNCHECKED,
    AVAILABLE,
    DOWNLOADABLE,
    DOWNLOADING,
    UNAVAILABLE,
    COOLDOWN
}

data class LocalDecisionTriageResult(
    val isSettledTransaction: Boolean,
    val settledProbability: Float,
    val intent: SlmIntent,
    val intentConfidence: Float,
    val nonFinancialProbability: Float,
    val category: String,
    val categoryConfidence: Float,
    val isPromotionalOrAd: Boolean = false,
    val promoProbability: Float = 0f,
    val instrumentKind: String = ""
)

data class LocalLlmAnalysis(
    val isFinancial: Boolean,
    val isHardNonFinancial: Boolean,
    val intent: SlmIntent,
    val intentConfidence: Float,
    val category: String,
    val amount: Double? = null,
    val merchant: String = "",
    val accountEnding: String = "",
    val availableBalance: Double? = null,
    val debugReason: String? = null,
    val engineSource: String = "GEMINI_NANO",
    val bankName: String = "",
    val instrumentType: String = ""
)

data class SemanticDuplicateVerdict(
    val isDuplicate: Boolean,
    val confidence: Float,
    val reason: String,
    val matchedTxId: Long? = null,
    val source: String = "GEMINI_NANO"
)

/**
 * App-owned gateway interfaces so ML Kit GenAI's AICore clients can be cleanly swapped
 * in JVM/Robolectric unit tests without hitting obfuscated AAR `zza()` bytecode methods.
 */
interface LocalDecisionGateway {
    suspend fun checkStatus(): Int
    fun download(): Flow<DownloadStatus>
    suspend fun warmup()
    suspend fun decideSmsTriage(rawText: String, sender: String, sourcePackage: String): LocalDecisionTriageResult?
    suspend fun decideSmsTriageWithHints(
        rawText: String,
        sender: String,
        sourcePackage: String,
        learnedHints: String
    ): LocalDecisionTriageResult? = decideSmsTriage(rawText, sender, sourcePackage)
    suspend fun decideDuplicatePair(firstText: String, secondText: String, amount: Double, type: String): SemanticDuplicateVerdict? = null
    fun close()
}

interface LocalPromptGateway {
    suspend fun checkStatus(): Int
    fun download(): Flow<DownloadStatus>
    suspend fun warmup()
    suspend fun extractTransactionJson(rawText: String, sender: String, sourcePackage: String): String?
    suspend fun extractTransactionJsonWithHints(
        rawText: String,
        sender: String,
        sourcePackage: String,
        learnedHints: String
    ): String? = extractTransactionJson(rawText, sender, sourcePackage)
    suspend fun judgeDuplicatePairJson(firstText: String, secondText: String, amount: Double, type: String): String? = null
    fun close()
}

internal class MlKitDecisionGateway : LocalDecisionGateway {
    private var client: DecisionMaker? = null
    private var warmedUp = false

    private fun getOrCreate(): DecisionMaker {
        client?.let { return it }
        return DecisionMaking.getClient().also { client = it }
    }

    override suspend fun checkStatus(): Int = getOrCreate().checkStatus()

    override fun download(): Flow<DownloadStatus> = getOrCreate().download()

    override suspend fun warmup() {
        if (!warmedUp) {
            getOrCreate().warmup()
            warmedUp = true
        }
    }

    override suspend fun decideSmsTriage(
        rawText: String,
        sender: String,
        sourcePackage: String
    ): LocalDecisionTriageResult? = decideSmsTriageWithHints(rawText, sender, sourcePackage, "")

    override suspend fun decideSmsTriageWithHints(
        rawText: String,
        sender: String,
        sourcePackage: String,
        learnedHints: String
    ): LocalDecisionTriageResult? {
        val stateText = buildString {
            if (sender.isNotBlank()) append("Sender: ").append(sender.take(64)).append('\n')
            if (sourcePackage.isNotBlank()) append("App: ").append(sourcePackage.take(64)).append('\n')
            if (learnedHints.isNotBlank()) append("User Preferences: ").append(learnedHints.take(400)).append('\n')
            append("Message: ").append(rawText.take(900))
        }
        val state = DecisionContent(DecisionTextPart(stateText))
        val request = decisionRequest(state) {
            booleanQuestion(
                id = "is_settled_financial",
                question = "Did real money ALREADY leave or enter the user's bank account, card, or wallet in this message, OR is it a plain account balance notice?",
                trueDescription = "Already-completed bank/UPI debit, card spend, salary/refund credit, settled cashback credited to bank account, or plain account balance check.",
                falseDescription = "ANY promotional offer, discount, cashback teaser, reward points, voucher, pre-approved loan, card upgrade, EMI conversion ad, OTP, delivery update, unpaid bill due, collect request, failed txn, or friend chat — even if it mentions a bank name or rupee amount.",
                threshold = 0.50f
            )
            booleanQuestion(
                id = "is_promotional_or_ad",
                question = "Is this notification marketing, an offer, discount, cashback teaser, reward/scratch card, loan or credit card upsell, EMI conversion ad, referral invite, or sale promotion?",
                trueDescription = "Marketing/promo push such as flat off, % off, up to Rs cashback, unlock reward, pre-approved loan, convert to EMI, spend X get Y, apply/avail/shop/book now, limited period offer, T&C apply.",
                falseDescription = "Factual ledger alert confirming money was actually debited, paid, withdrawn, spent, refunded, salary credited, or current balance.",
                threshold = 0.50f
            )
            choiceQuestion(
                id = "message_kind",
                question = "Which financial message type best describes this alert?"
            ) {
                option("debit", "Money was ALREADY debited, spent, paid, deducted, utilized, or charged from account or card")
                option("credit", "Money, salary, refund, or settled cashback was ALREADY credited or deposited into user's account")
                option("balance_only", "Account or card balance check without a new debit or credit payment")
                option("none", "Promo ad, discount, cashback offer, loan/card upsell, EMI ad, OTP, delivery ping, failed txn, unpaid bill due, collect request, or personal chat")
            }
            choiceQuestion(
                id = "category",
                question = "Which FinMoney category matches the merchant or purpose?"
            ) {
                option("OUTSIDE_FOOD", "Food delivery, Swiggy, Zomato, cafe, bakery, snacks, coffee")
                option("DINING", "Restaurant dining, dine-out, hotel meal")
                option("GROCERIES", "Supermarket, Blinkit, Zepto, Instamart, milk, vegetables, kirana")
                option("SHOPPING", "E-commerce, Amazon, Flipkart, clothing, electronics, retail")
                option("RECHARGE", "Mobile prepaid/postpaid recharge, DTH, telecom")
                option("ELECTRICITY", "Electricity or power utility bill")
                option("INTERNET", "Broadband, Wi-Fi, fiber internet bill")
                option("FUEL", "Petrol, diesel, EV charging, fuel station")
                option("TRANSPORT", "Cab, Uber, Ola, Rapido, metro, auto, FASTag, toll")
                option("TRAVEL", "Flight, train, IRCTC, bus, hotel stay, travel booking")
                option("OTT", "Netflix, Prime Video, Hotstar, Spotify, streaming media")
                option("PHARMACY", "Medicine, pharmacy, medical store, clinic, hospital")
                option("INVESTMENT", "Mutual fund, SIP, stocks, Zerodha, Groww, PPF, NPS")
                option("EMI", "Loan EMI installment repayment, NACH/ECS loan debit")
                option("INSURANCE", "Life, health, vehicle insurance premium")
                option("RENT", "House or office rent payment")
                option("MAINTENANCE", "Society maintenance, MyGate, home repair")
                option("SUBSCRIPTION", "App, cloud, SaaS, software subscription")
                option("SELF_TRANSFER", "Transfer between user's own bank accounts, wallet top-up, or own credit card bill payment")
                option("PEER_TRANSFER", "Peer-to-peer UPI/IMPS/NEFT transfer to or from an individual person")
                option("SALARY", "Monthly salary, payroll, stipend credit")
                option("GENERAL", "Other general merchant or unclear purpose")
            }
            choiceQuestion(
                id = "instrument_kind",
                question = "Which financial instrument or transfer type describes this completed transaction? Ignore security/fraud disclaimers like 'SMS BLOCK DC' or 'if not done by you, block your card'."
            ) {
                option("peer_transfer", "Direct person-to-person transfer to/from an individual (e.g. 'Pradheep Adars: Pradheep Adars', 'you paid <person>', 'Naveen Adp N8', personal UPI/IMPS to a friend/family member)")
                option("bank_account", "Bank savings/current account debit or credit, merchant UPI, IMPS, NEFT, RTGS, salary, refund, cashback, bill pay, or credit card bill payment")
                option("credit_card", "Credit card spend, purchase, charge, or credit card refund")
                option("debit_card", "Direct debit card POS swipe, ATM cash withdrawal, or online debit card checkout (NOT UPI/NEFT/IMPS/peer transfer/account debit or disclaimer)")
                option("unknown", "Unclear, promotional, OTP, or non-financial message")
            }
        }

        val response = getOrCreate().decide(request)
        val settled = response.booleanResult("is_settled_financial") ?: return null
        val promo = response.booleanResult("is_promotional_or_ad")
        val kind = response.choiceResult("message_kind") ?: return null
        val cat = response.choiceResult("category")
        val instrument = response.choiceResult("instrument_kind")

        val noneProb = kind.probabilities["none"] ?: 0f
        val promoProb = promo?.probabilityTrue ?: 0f
        val isPromo = promo?.value == true
        val mappedIntent = when {
            isPromo && promoProb >= 0.55f && !settled.value -> SlmIntent.INVALID_OR_PROMO
            kind.selectedLabel == "debit" -> SlmIntent.DEBIT
            kind.selectedLabel == "credit" -> SlmIntent.CREDIT
            kind.selectedLabel == "balance_only" -> SlmIntent.BALANCE_ONLY
            else -> SlmIntent.INVALID_OR_PROMO
        }
        val bestKindProb = kind.probabilities[kind.selectedLabel] ?: kind.confidence
        val catLabel = cat?.selectedLabel ?: DebitCategory.GENERAL.name
        val catProb = cat?.probabilities?.get(catLabel) ?: (cat?.confidence ?: 0f)
        val instrumentLabel = instrument?.selectedLabel?.lowercase()?.takeIf {
            it == "peer_transfer" || it == "bank_account" || it == "credit_card" || it == "debit_card" || it == "unknown"
        } ?: ""

        return LocalDecisionTriageResult(
            isSettledTransaction = settled.value && !(isPromo && promoProb >= 0.60f),
            settledProbability = settled.probabilityTrue,
            intent = mappedIntent,
            intentConfidence = bestKindProb,
            nonFinancialProbability = maxOf(noneProb, promoProb),
            category = catLabel,
            categoryConfidence = catProb,
            isPromotionalOrAd = isPromo,
            promoProbability = promoProb,
            instrumentKind = instrumentLabel
        )
    }

    override suspend fun decideDuplicatePair(
        firstText: String,
        secondText: String,
        amount: Double,
        type: String
    ): SemanticDuplicateVerdict? {
        val stateText = buildString {
            append("Amount: ₹").append(String.format(java.util.Locale.US, "%.2f", amount))
            append(" | Type: ").append(type).append('\n')
            append("Alert A: ").append(firstText.take(360)).append('\n')
            append("Alert B: ").append(secondText.take(360))
        }
        val state = DecisionContent(DecisionTextPart(stateText))
        val request = decisionRequest(state) {
            booleanQuestion(
                id = "is_same_transaction",
                question = "Do Alert A and Alert B describe the SAME single real-world payment or credit (for example, bank SMS plus UPI app or biller confirmation)?",
                trueDescription = "Both alerts refer to the exact same single debit, credit, or bill payment.",
                falseDescription = "Two separate real payments or unrelated transactions.",
                threshold = 0.65f
            )
        }
        val response = getOrCreate().decide(request)
        val same = response.booleanResult("is_same_transaction") ?: return null
        return SemanticDuplicateVerdict(
            isDuplicate = same.value,
            confidence = same.probabilityTrue,
            reason = if (same.value) {
                "AI matched both alerts to one ₹${"%,.0f".format(amount)} ${type.lowercase()} payment"
            } else {
                "AI confirmed separate payments"
            },
            source = "GEMINI_NANO_DECISION"
        )
    }

    override fun close() {
        try {
            client?.close()
        } catch (_: Throwable) {
        } finally {
            client = null
            warmedUp = false
        }
    }
}

internal class MlKitPromptGateway : LocalPromptGateway {
    private var model: GenerativeModel? = null
    private var warmedUp = false

    private fun getOrCreate(): GenerativeModel {
        model?.let { return it }
        return Generation.getClient().also { model = it }
    }

    override suspend fun checkStatus(): Int = getOrCreate().checkStatus()

    override fun download(): Flow<DownloadStatus> = getOrCreate().download()

    override suspend fun warmup() {
        if (!warmedUp) {
            getOrCreate().warmup()
            warmedUp = true
        }
    }

    override suspend fun extractTransactionJson(
        rawText: String,
        sender: String,
        sourcePackage: String
    ): String? = extractTransactionJsonWithHints(rawText, sender, sourcePackage, "")

    override suspend fun extractTransactionJsonWithHints(
        rawText: String,
        sender: String,
        sourcePackage: String,
        learnedHints: String
    ): String? {
        val sys = SystemInstruction(
            "You parse bank/card/UPI SMS and notifications for FinMoney. " +
                "STRICT ANTI-PROMO RULE: Return is_financial=false and type=\"INVALID\" for ANY promotional, marketing, offer, " +
                "discount, cashback teaser, reward points, scratch card, voucher, gift card, pre-approved/instant loan, " +
                "credit card upgrade/limit offer, EMI conversion ad, spend-X-get-Y offer, referral invite, sale, bill-due reminder, " +
                "OTP, delivery update, failed txn, or collect request — EVEN if sent by a bank/UPI app and containing rupee amounts " +
                "or words like 'spend', 'pay', 'cashback', 'credited in 5 mins', or 'EMI'. " +
                "Only set is_financial=true for factual completed debits, credits, refunds, salaries, settled cashback credited to an account, or balance updates. " +
                "Honor <prefs> learned from prior user edits and own_accts bank/instrument hints first if matching. " +
                "ACCOUNT/CARD/PEER RULE: bank_name must be the issuer bank (e.g. 'HDFC Bank', 'ICICI Bank', 'SBI', 'Axis Bank', 'Kotak Bank'), NEVER a person's name like 'Pradheep Adars: Pradheep Adars' or payment apps like PhonePe/GPay/Paytm (use \"\" if no bank is named). " +
                "instrument_type must be PEER_TRANSFER for direct person-to-person transfers (e.g. 'you paid <person>', repeated person title 'Name: Name', friend/family UPI transfer), BANK_ACCOUNT for bank account/UPI/IMPS/NEFT/RTGS/salary/refund/CC bill payments (ignore fraud disclaimers like 'SMS BLOCK DC' or 'block debit card'), CREDIT_CARD for credit card charges/refunds, or DEBIT_CARD only for direct card swipe/POS/ATM cash withdrawals. " +
                "Classify personal UPI/IMPS transfers to individuals as PEER_TRANSFER and transfers between user's own accounts/cards/wallets as SELF_TRANSFER. " +
                "Return ONLY minified JSON with keys: " +
                "is_financial (boolean), type (DEBIT|CREDIT|BALANCE_ONLY|INVALID), " +
                "amount (number or 0), merchant (short string), category (one of " +
                "OUTSIDE_FOOD,DINING,GROCERIES,SHOPPING,RECHARGE,ELECTRICITY,INTERNET,FUEL," +
                "TRANSPORT,TRAVEL,OTT,PHARMACY,INVESTMENT,EMI,INSURANCE,RENT,MAINTENANCE," +
                "SUBSCRIPTION,SELF_TRANSFER,PEER_TRANSFER,SALARY,REFUND,CASHBACK,GENERAL), " +
                "bank_name (canonical bank name or \"\"), instrument_type (PEER_TRANSFER|BANK_ACCOUNT|CREDIT_CARD|DEBIT_CARD), " +
                "account_last4 (4 digits or \"\"), balance (number or null), reason (short string or \"\"). No markdown."
        )
        val promptBody = buildString {
            if (learnedHints.isNotBlank()) {
                append("<prefs>\n").append(learnedHints.take(450)).append("\n</prefs>\n")
            }
            append("<sms>\n")
            if (sender.isNotBlank()) append("sender: ").append(sender.take(64)).append('\n')
            if (sourcePackage.isNotBlank()) append("app: ").append(sourcePackage.take(64)).append('\n')
            append("text: ").append(rawText.take(700)).append('\n')
            append("</sms>")
        }
        val request = generateContentRequest(sys, PromptTextPart(promptBody)) {
            temperature = 0.1f
            topK = 8
            maxOutputTokens = 200
        }
        val response = getOrCreate().generateContent(request)
        return response.candidates.firstOrNull()?.text
    }

    override suspend fun judgeDuplicatePairJson(
        firstText: String,
        secondText: String,
        amount: Double,
        type: String
    ): String? {
        val sys = SystemInstruction(
            "Decide whether two financial notifications describe ONE single real-world $type of ${amount.toLong()} " +
                "(e.g., bank debit SMS + UPI/biller confirmation) or TWO separate payments. " +
                "Return ONLY minified JSON: {\"is_duplicate\":boolean,\"confidence\":number,\"reason\":string}. No markdown."
        )
        val body = "<pair>\nfirst: ${firstText.take(360)}\nsecond: ${secondText.take(360)}\n</pair>"
        val request = generateContentRequest(sys, PromptTextPart(body)) {
            temperature = 0.1f
            topK = 8
            maxOutputTokens = 96
        }
        return getOrCreate().generateContent(request).candidates.firstOrNull()?.text
    }

    override fun close() {
        try {
            model?.close()
        } catch (_: Throwable) {
        } finally {
            model = null
            warmedUp = false
        }
    }
}

/**
 * Real on-device LLM orchestration built on Android **Gemini Nano (ML Kit GenAI Decision + Prompt APIs)**
 * running inside Google AICore at **$0.00 cloud cost**.
 *
 * Resource & System Safeguards:
 * - Lazy initialization: zero RAM/model load until a foreground message actually invokes inference.
 * - Foreground-aware: skips AICore on backgrounded notification bursts (`BACKGROUND_USE_BLOCKED`), failing
 *   open cleanly to FinMoney's sub-millisecond SLM so zero legit bank SMS/notifications are lost or delayed.
 * - Battery-quota & busy aware: respects `GenAiException.retryDelay`, halts immediately on
 *   `PER_APP_BATTERY_USE_QUOTA_EXCEEDED`, never spin-retries.
 * - Bounded memory: single-inference `Mutex`, capped 64-entry LRU cache, and automatic `close()` on trim/idle.
 */
object OnDeviceGenAiLlmEngine {

    private const val TAG = "FinMoneyGeminiNano"
    private const val MAX_CACHE_ENTRIES = 64
    private const val DEFAULT_QUOTA_COOLDOWN_MS = 60 * 60 * 1000L

    private val inferenceMutex = Mutex()
    private val foregroundActivities = AtomicInteger(0)

    @Volatile
    private var foregroundOverrideForTests: Boolean? = null

    @Volatile
    private var decisionGatewayProvider: () -> LocalDecisionGateway = { MlKitDecisionGateway() }

    @Volatile
    private var promptGatewayProvider: () -> LocalPromptGateway = { MlKitPromptGateway() }

    @Volatile
    private var activeDecisionGateway: LocalDecisionGateway? = null

    @Volatile
    private var activePromptGateway: LocalPromptGateway? = null

    @Volatile
    private var deviceUnsupported: Boolean = false

    @Volatile
    private var quotaCooldownUntilMs: Long = 0L

    private val _status = MutableStateFlow(LocalLlmBackendStatus.UNCHECKED)
    val status: StateFlow<LocalLlmBackendStatus> = _status.asStateFlow()

    private val _isForeground = MutableStateFlow(false)
    val isForeground: StateFlow<Boolean> = _isForeground.asStateFlow()

    private val responseCache = object : LinkedHashMap<String, LocalLlmAnalysis>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LocalLlmAnalysis>?): Boolean {
            return size > MAX_CACHE_ENTRIES
        }
    }
    private val duplicatePairCache = object : LinkedHashMap<String, SemanticDuplicateVerdict>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SemanticDuplicateVerdict>?): Boolean {
            return size > MAX_CACHE_ENTRIES
        }
    }
    private val cacheLock = Any()

    fun onActivityStarted() {
        val count = foregroundActivities.incrementAndGet()
        if (count > 0 && foregroundOverrideForTests == null) {
            _isForeground.value = true
        }
    }

    fun onActivityStopped() {
        val next = foregroundActivities.decrementAndGet()
        if (next <= 0) {
            foregroundActivities.set(0)
            if (foregroundOverrideForTests == null) {
                _isForeground.value = false
            }
        }
    }

    fun isAppInForeground(): Boolean {
        foregroundOverrideForTests?.let { return it }
        return foregroundActivities.get() > 0
    }

    fun invalidatePredictionCache() {
        synchronized(cacheLock) {
            responseCache.clear()
        }
    }

    fun setGatewaysForTests(
        decisionFactory: () -> LocalDecisionGateway,
        promptFactory: () -> LocalPromptGateway,
        forceForeground: Boolean = true
    ) {
        closeClients()
        decisionGatewayProvider = decisionFactory
        promptGatewayProvider = promptFactory
        foregroundOverrideForTests = forceForeground
        _isForeground.value = forceForeground
        deviceUnsupported = false
        quotaCooldownUntilMs = 0L
        _status.value = LocalLlmBackendStatus.UNCHECKED
        synchronized(cacheLock) {
            responseCache.clear()
            duplicatePairCache.clear()
        }
    }

    fun resetForTests() {
        closeClients()
        decisionGatewayProvider = { MlKitDecisionGateway() }
        promptGatewayProvider = { MlKitPromptGateway() }
        foregroundOverrideForTests = null
        deviceUnsupported = false
        quotaCooldownUntilMs = 0L
        foregroundActivities.set(0)
        _isForeground.value = false
        _status.value = LocalLlmBackendStatus.UNCHECKED
        synchronized(cacheLock) {
            responseCache.clear()
            duplicatePairCache.clear()
        }
    }

    fun onTrimMemory(level: Int) {
        @Suppress("DEPRECATION")
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
        ) {
            closeClients()
            synchronized(cacheLock) {
                responseCache.clear()
                duplicatePairCache.clear()
            }
        }
    }

    fun closeClients() {
        try {
            activeDecisionGateway?.close()
        } catch (_: Throwable) {
        } finally {
            activeDecisionGateway = null
        }
        try {
            activePromptGateway?.close()
        } catch (_: Throwable) {
        } finally {
            activePromptGateway = null
        }
    }

    fun isCooldownActive(nowMs: Long = System.currentTimeMillis()): Boolean {
        return nowMs < quotaCooldownUntilMs
    }

    /**
     * Checks AICore / Gemini Nano status safely (zero network cost).
     */
    suspend fun refreshStatus(): LocalLlmBackendStatus {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O && foregroundOverrideForTests == null) {
            _status.value = LocalLlmBackendStatus.UNAVAILABLE
            return _status.value
        }
        if (deviceUnsupported) {
            _status.value = LocalLlmBackendStatus.UNAVAILABLE
            return _status.value
        }
        if (isCooldownActive()) {
            _status.value = LocalLlmBackendStatus.COOLDOWN
            return _status.value
        }
        return inferenceMutex.withLock {
            try {
                val decision = getOrCreateDecisionGateway()
                when (decision.checkStatus()) {
                    FeatureStatus.AVAILABLE -> {
                        _status.value = LocalLlmBackendStatus.AVAILABLE
                    }
                    FeatureStatus.DOWNLOADABLE -> {
                        _status.value = LocalLlmBackendStatus.DOWNLOADABLE
                    }
                    FeatureStatus.DOWNLOADING -> {
                        _status.value = LocalLlmBackendStatus.DOWNLOADING
                    }
                    else -> {
                        deviceUnsupported = true
                        _status.value = LocalLlmBackendStatus.UNAVAILABLE
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ge: GenAiException) {
                handleGenAiException("checkStatus", ge)
            } catch (t: Throwable) {
                Log.d(TAG, "Gemini Nano AICore unavailable on this runtime: ${t.message}")
                deviceUnsupported = true
                _status.value = LocalLlmBackendStatus.UNAVAILABLE
            }
            _status.value
        }
    }

    /**
     * Optionally triggers system AICore download of Gemini Nano (only when user requests or app is foregrounded).
     */
    suspend fun prepareModelIfDownloadable(allowDownload: Boolean = true): LocalLlmBackendStatus {
        val current = refreshStatus()
        if (current != LocalLlmBackendStatus.DOWNLOADABLE || !allowDownload) {
            if (current == LocalLlmBackendStatus.AVAILABLE) {
                runCatching {
                    inferenceMutex.withLock { getOrCreateDecisionGateway().warmup() }
                }
            }
            return current
        }
        return inferenceMutex.withLock {
            try {
                _status.value = LocalLlmBackendStatus.DOWNLOADING
                val decision = getOrCreateDecisionGateway()
                decision.download().collect { dl ->
                    when (dl) {
                        is DownloadStatus.DownloadCompleted -> {
                            decision.warmup()
                            _status.value = LocalLlmBackendStatus.AVAILABLE
                        }
                        is DownloadStatus.DownloadFailed -> {
                            Log.w(TAG, "Gemini Nano download failed: ${dl.e.message}")
                            _status.value = LocalLlmBackendStatus.UNAVAILABLE
                        }
                        else -> Unit
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ge: GenAiException) {
                handleGenAiException("download", ge)
            } catch (t: Throwable) {
                Log.w(TAG, "Gemini Nano download skipped: ${t.message}")
                _status.value = LocalLlmBackendStatus.UNAVAILABLE
            }
            _status.value
        }
    }

    /**
     * Runs batched Gemini Nano inference (Decision API + Prompt API entity extraction when needed)
     * ONLY when foregrounded and within AICore battery quota.
     * Returns `null` cleanly on any unavailability/background-restriction so caller fails open.
     */
    suspend fun analyzeTransactionMessage(
        rawText: String,
        senderOrTitle: String = "",
        sourcePackage: String = "",
        extractFieldsWithPrompt: Boolean = false,
        learnedHints: String = ""
    ): LocalLlmAnalysis? {
        val clippedBody = rawText.trim().take(900)
        if (clippedBody.isBlank()) return null

        // AICore enforces foreground-only execution (`BACKGROUND_USE_BLOCKED` = 30).
        // Skip immediately when backgrounded to save battery & avoid exception churn.
        if (!isAppInForeground()) return null
        if (deviceUnsupported || isCooldownActive()) return null

        val clippedHints = learnedHints.trim().take(450)
        val cacheKey = "${senderOrTitle.take(64)}|${sourcePackage.take(64)}|$extractFieldsWithPrompt|${clippedHints.hashCode()}|${clippedBody.take(480)}"
        synchronized(cacheLock) {
            responseCache[cacheKey]?.let { return it }
        }

        val result = inferenceMutex.withLock {
            if (!isAppInForeground() || deviceUnsupported || isCooldownActive()) return@withLock null
            try {
                val decision = getOrCreateDecisionGateway()
                val decisionStatus = decision.checkStatus()
                if (decisionStatus != FeatureStatus.AVAILABLE) {
                    _status.value = when (decisionStatus) {
                        FeatureStatus.DOWNLOADABLE -> LocalLlmBackendStatus.DOWNLOADABLE
                        FeatureStatus.DOWNLOADING -> LocalLlmBackendStatus.DOWNLOADING
                        else -> LocalLlmBackendStatus.UNAVAILABLE
                    }
                    return@withLock null
                }

                _status.value = LocalLlmBackendStatus.AVAILABLE
                decision.warmup()

                val triage = runWithGenAiResilience("decideSmsTriage", clippedBody) { textToUse ->
                    decision.decideSmsTriageWithHints(textToUse, senderOrTitle, sourcePackage, clippedHints)
                }

                var extractedAmount: Double? = null
                var extractedMerchant = ""
                var extractedAccount = ""
                var extractedBalance: Double? = null
                var extractedCategory: String? = null
                var extractedIntent: SlmIntent? = null
                var extractedBankName = ""
                var extractedInstrumentType = ""
                var promptFinancial: Boolean? = null
                var promptReason: String? = null
                var sourceTag = "GEMINI_NANO_DECISION"

                val shouldRunPrompt = extractFieldsWithPrompt ||
                    clippedHints.isNotBlank() ||
                    (triage != null && triage.isPromotionalOrAd) ||
                    (triage != null && triage.isSettledTransaction && triage.intentConfidence < 0.72f) ||
                    (triage != null && triage.isSettledTransaction && (triage.instrumentKind.isBlank() || triage.instrumentKind == "unknown")) ||
                    triage == null

                if (shouldRunPrompt) {
                    val prompt = getOrCreatePromptGateway()
                    if (prompt.checkStatus() == FeatureStatus.AVAILABLE) {
                        prompt.warmup()
                        val rawJson = runWithGenAiResilience("generateContent", clippedBody) { textToUse ->
                            prompt.extractTransactionJsonWithHints(textToUse, senderOrTitle, sourcePackage, clippedHints)
                        }
                        if (!rawJson.isNullOrBlank()) {
                            parsePromptJson(rawJson)?.let { parsed ->
                                promptFinancial = parsed.isFinancial
                                extractedIntent = parsed.intent
                                extractedAmount = parsed.amount
                                extractedMerchant = parsed.merchant
                                extractedAccount = parsed.accountEnding
                                extractedBalance = parsed.availableBalance
                                extractedCategory = parsed.category
                                extractedBankName = parsed.bankName
                                extractedInstrumentType = parsed.instrumentType
                                promptReason = parsed.debugReason
                                sourceTag = if (triage != null) "GEMINI_NANO_HYBRID" else "GEMINI_NANO_PROMPT"
                            }
                        }
                    }
                }

                if (triage == null && promptFinancial == null) {
                    return@withLock null
                }

                val promoVeto = triage != null && triage.isPromotionalOrAd && promptFinancial != true && (
                    triage.promoProbability >= 0.60f ||
                        (!triage.isSettledTransaction && triage.promoProbability >= 0.52f)
                    )

                val finalIntent = when {
                    promptFinancial == false && (triage == null || !triage.isSettledTransaction || triage.isPromotionalOrAd) ->
                        SlmIntent.INVALID_OR_PROMO
                    promoVeto ->
                        SlmIntent.INVALID_OR_PROMO
                    triage != null && triage.intent != SlmIntent.INVALID_OR_PROMO -> triage.intent
                    extractedIntent != null -> extractedIntent!!
                    triage != null -> triage.intent
                    else -> SlmIntent.DEBIT
                }

                // Balanced anti-promo decision: trust explicit promotional/non-financial verdicts from Gemini Nano
                // while retaining legitimate settled bank alerts where decision & prompt both confirm money moved.
                val nonFinProb = triage?.nonFinancialProbability ?: if (promptFinancial == false) 0.85f else 0.1f
                val hardNonFinancial = promoVeto ||
                    (triage != null && !triage.isSettledTransaction &&
                        triage.intent == SlmIntent.INVALID_OR_PROMO && nonFinProb >= 0.55f &&
                        promptFinancial != true) ||
                    (promptFinancial == false && (triage == null || !triage.isSettledTransaction || triage.isPromotionalOrAd))

                val isFinancial = !hardNonFinancial && finalIntent != SlmIntent.INVALID_OR_PROMO
                val resolvedCategory = listOfNotNull(
                    extractedCategory?.takeIf { it.isNotBlank() && it != DebitCategory.GENERAL.name },
                    triage?.category?.takeIf { it.isNotBlank() && it != DebitCategory.GENERAL.name },
                    DebitCategory.GENERAL.name
                ).first()
                val normalizedDecisionInstrument = triage?.instrumentKind?.uppercase()?.takeIf {
                    it == "PEER_TRANSFER" || it == "BANK_ACCOUNT" || it == "CREDIT_CARD" || it == "DEBIT_CARD"
                }.orEmpty()
                val resolvedInstrumentType = extractedInstrumentType.ifBlank { normalizedDecisionInstrument }

                LocalLlmAnalysis(
                    isFinancial = isFinancial,
                    isHardNonFinancial = hardNonFinancial,
                    intent = if (hardNonFinancial) SlmIntent.INVALID_OR_PROMO else finalIntent,
                    intentConfidence = maxOf(triage?.intentConfidence ?: 0f, if (promoVeto) triage?.promoProbability ?: 0.80f else 0.80f),
                    category = resolvedCategory,
                    amount = if (hardNonFinancial) null else extractedAmount,
                    merchant = extractedMerchant,
                    accountEnding = extractedAccount,
                    availableBalance = extractedBalance,
                    debugReason = promptReason ?: when {
                        promoVeto -> "Promotional/marketing notification filtered by on-device Gemini Nano"
                        hardNonFinancial -> "Filtered by on-device Gemini Nano"
                        else -> null
                    },
                    engineSource = sourceTag,
                    bankName = extractedBankName,
                    instrumentType = if (hardNonFinancial) "" else resolvedInstrumentType
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "On-device Gemini Nano inference fallback: ${t.message}")
                null
            }
        }

        if (result != null) {
            synchronized(cacheLock) {
                responseCache[cacheKey] = result
            }
        }
        return result
    }

    /**
     * Uses foreground on-device Gemini Nano to decide whether two differently worded notifications
     * (e.g. bank SMS + biller/UPI confirmation) represent the same real-world transaction.
     */
    suspend fun judgeDuplicatePair(
        firstText: String,
        secondText: String,
        amount: Double,
        type: String,
        firstAccountLast4: String = "",
        secondAccountLast4: String = ""
    ): SemanticDuplicateVerdict? {
        if (firstText.isBlank() || secondText.isBlank() || amount <= 0.0) return null
        if (firstAccountLast4.isNotBlank() &&
            secondAccountLast4.isNotBlank() &&
            !firstAccountLast4.equals(secondAccountLast4, ignoreCase = true)
        ) {
            return SemanticDuplicateVerdict(
                isDuplicate = false,
                confidence = 0.99f,
                reason = "Different account numbers",
                source = "DETERMINISTIC_GUARD"
            )
        }
        if (!isAppInForeground() || deviceUnsupported || isCooldownActive()) return null

        val pairKey = "${type.uppercase()}|${"%.2f".format(amount)}|${firstText.take(180).hashCode()}|${secondText.take(180).hashCode()}"
        synchronized(cacheLock) {
            duplicatePairCache[pairKey]?.let { return it }
        }

        val verdict = inferenceMutex.withLock {
            if (!isAppInForeground() || deviceUnsupported || isCooldownActive()) return@withLock null
            try {
                val decision = getOrCreateDecisionGateway()
                val status = decision.checkStatus()
                if (status != FeatureStatus.AVAILABLE) return@withLock null
                _status.value = LocalLlmBackendStatus.AVAILABLE
                decision.warmup()

                val decVerdict = runWithGenAiResilience("decideDuplicatePair", firstText.take(360)) {
                    decision.decideDuplicatePair(firstText, secondText, amount, type)
                }

                // If Decision API gave a clear answer, return it; otherwise verify with Prompt API
                if (decVerdict != null && (decVerdict.confidence >= 0.72f || !decVerdict.isDuplicate && decVerdict.confidence <= 0.30f)) {
                    return@withLock decVerdict
                }

                val prompt = getOrCreatePromptGateway()
                if (prompt.checkStatus() == FeatureStatus.AVAILABLE) {
                    prompt.warmup()
                    val rawJson = runWithGenAiResilience("judgeDuplicatePair", firstText.take(360)) {
                        prompt.judgeDuplicatePairJson(firstText, secondText, amount, type)
                    }
                    if (!rawJson.isNullOrBlank()) {
                        parseDuplicateJson(rawJson)?.let { return@withLock it }
                    }
                }
                decVerdict
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Gemini Nano duplicate check fallback: ${t.message}")
                null
            }
        }

        if (verdict != null) {
            synchronized(cacheLock) {
                duplicatePairCache[pairKey] = verdict
            }
        }
        return verdict
    }

    internal fun parseDuplicateJson(rawOutput: String): SemanticDuplicateVerdict? {
        val cleaned = rawOutput
            .replace("```json", "", ignoreCase = true)
            .replace("```", "")
            .trim()
        val startIdx = cleaned.indexOf('{')
        val endIdx = cleaned.lastIndexOf('}')
        if (startIdx < 0 || endIdx <= startIdx) return null
        return try {
            val json = JsonParser.parseString(cleaned.substring(startIdx, endIdx + 1)).asJsonObject
            val isDup = json.get("is_duplicate")?.takeIf { !it.isJsonNull }?.asBoolean ?: false
            val conf = json.get("confidence")?.takeIf { !it.isJsonNull }?.asFloat ?: if (isDup) 0.85f else 0.75f
            val reason = (json.get("reason")?.takeIf { !it.isJsonNull }?.asString ?: "").trim()
                .ifBlank { if (isDup) "AI matched duplicate payment alerts" else "Separate transactions" }
            SemanticDuplicateVerdict(
                isDuplicate = isDup,
                confidence = conf,
                reason = reason,
                source = "GEMINI_NANO_PROMPT"
            )
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun <T> runWithGenAiResilience(
        operationName: String,
        rawInput: String,
        maxCharsOnOverflow: Int = 550,
        block: suspend (String) -> T?
    ): T? {
        return try {
            block(rawInput)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ge: GenAiException) {
            when (ge.errorCode) {
                GenAiException.ErrorCode.BUSY -> {
                    val waitMs = ge.retryDelay.toMillis().takeIf { it > 0L }?.coerceAtMost(2_500L) ?: 450L
                    delay(waitMs)
                    try {
                        block(rawInput)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (retryEx: GenAiException) {
                        handleGenAiException(operationName, retryEx)
                        null
                    }
                }
                GenAiException.ErrorCode.REQUEST_TOO_LARGE -> {
                    val shortened = if (rawInput.length > maxCharsOnOverflow) {
                        val head = rawInput.take(maxCharsOnOverflow / 2)
                        val tail = rawInput.takeLast(maxCharsOnOverflow / 2)
                        "$head ... $tail"
                    } else rawInput
                    try {
                        block(shortened)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (retryEx: GenAiException) {
                        handleGenAiException(operationName, retryEx)
                        null
                    }
                }
                else -> {
                    handleGenAiException(operationName, ge)
                    null
                }
            }
        }
    }

    private fun handleGenAiException(op: String, ge: GenAiException) {
        when (ge.errorCode) {
            GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED -> {
                val cooldownMs = ge.retryDelay.toMillis().takeIf { it > 0L } ?: DEFAULT_QUOTA_COOLDOWN_MS
                quotaCooldownUntilMs = System.currentTimeMillis() + cooldownMs
                _status.value = LocalLlmBackendStatus.COOLDOWN
                Log.w(TAG, "$op hit AICore battery quota; cooling down for ${cooldownMs / 1000}s")
            }
            GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED -> {
                Log.d(TAG, "$op skipped: AICore requires top foreground app; failing open to SLM")
            }
            GenAiException.ErrorCode.NOT_AVAILABLE,
            GenAiException.ErrorCode.AICORE_INCOMPATIBLE,
            GenAiException.ErrorCode.NEEDS_SYSTEM_UPDATE -> {
                deviceUnsupported = true
                _status.value = LocalLlmBackendStatus.UNAVAILABLE
                Log.i(TAG, "$op unavailable on this device (${ge.errorCode}); using local high-recall SLM")
            }
            else -> {
                Log.w(TAG, "$op GenAiException (${ge.errorCode}): ${ge.message}")
            }
        }
    }

    internal fun parsePromptJson(rawOutput: String): LocalLlmAnalysis? {
        val cleaned = rawOutput
            .replace("```json", "", ignoreCase = true)
            .replace("```", "")
            .trim()
        val startIdx = cleaned.indexOf('{')
        val endIdx = cleaned.lastIndexOf('}')
        if (startIdx < 0 || endIdx <= startIdx) return null
        return try {
            val json = JsonParser.parseString(cleaned.substring(startIdx, endIdx + 1)).asJsonObject
            val isFin = json.get("is_financial")?.takeIf { !it.isJsonNull }?.asBoolean ?: true
            val typeStr = (json.get("type")?.takeIf { !it.isJsonNull }?.asString ?: "DEBIT").trim().uppercase()
            val intent = when (typeStr) {
                "CREDIT" -> SlmIntent.CREDIT
                "BALANCE_ONLY", "BALANCE_CHECK" -> SlmIntent.BALANCE_ONLY
                "INVALID", "NON_FINANCIAL" -> SlmIntent.INVALID_OR_PROMO
                else -> SlmIntent.DEBIT
            }
            val amt = json.get("amount")?.takeIf { !it.isJsonNull }?.asDouble?.takeIf { !it.isNaN() && it > 0.0 }
            val merchant = (json.get("merchant")?.takeIf { !it.isJsonNull }?.asString ?: "").trim().take(64)
            val rawCat = (json.get("category")?.takeIf { !it.isJsonNull }?.asString ?: DebitCategory.GENERAL.name).trim().uppercase()
            val validCat = if (rawCat == "SALARY" || rawCat == "REFUND" || rawCat == "CASHBACK" ||
                DebitCategory.entries.any { it.name == rawCat }
            ) {
                rawCat
            } else {
                DebitCategory.GENERAL.name
            }
            val acc4 = (json.get("account_last4")?.takeIf { !it.isJsonNull }?.asString ?: "").filter { it.isDigit() }.takeLast(4)
            val bankName = (json.get("bank_name")?.takeIf { !it.isJsonNull }?.asString ?: "").trim().take(48)
            val rawInstrument = (json.get("instrument_type")?.takeIf { !it.isJsonNull }?.asString ?: "").trim().uppercase()
            val instrumentType = when (rawInstrument) {
                "PEER_TRANSFER", "PEER", "P2P", "PERSON" -> "PEER_TRANSFER"
                "BANK_ACCOUNT", "ACCOUNT", "BANK", "UPI" -> "BANK_ACCOUNT"
                "CREDIT_CARD", "CC" -> "CREDIT_CARD"
                "DEBIT_CARD", "DC" -> "DEBIT_CARD"
                else -> ""
            }
            val bal = json.get("balance")?.takeIf { !it.isJsonNull }?.asDouble?.takeIf { !it.isNaN() && it >= 0.0 }
            val reason = (json.get("reason")?.takeIf { !it.isJsonNull }?.asString ?: "").trim().ifBlank { null }

            LocalLlmAnalysis(
                isFinancial = isFin && intent != SlmIntent.INVALID_OR_PROMO,
                isHardNonFinancial = !isFin || intent == SlmIntent.INVALID_OR_PROMO,
                intent = intent,
                intentConfidence = 0.86f,
                category = validCat,
                amount = amt,
                merchant = merchant,
                accountEnding = acc4,
                availableBalance = bal,
                debugReason = reason,
                engineSource = "GEMINI_NANO_PROMPT",
                bankName = bankName,
                instrumentType = instrumentType
            )
        } catch (e: Exception) {
            Log.w(TAG, "Malformed JSON from Gemini Nano Prompt API: ${e.message}")
            null
        }
    }

    private fun getOrCreateDecisionGateway(): LocalDecisionGateway {
        activeDecisionGateway?.let { return it }
        return decisionGatewayProvider().also { activeDecisionGateway = it }
    }

    private fun getOrCreatePromptGateway(): LocalPromptGateway {
        activePromptGateway?.let { return it }
        return promptGatewayProvider().also { activePromptGateway = it }
    }

    private fun flowOfStatusCompleted(): Flow<DownloadStatus> = flowOf(DownloadStatus.DownloadCompleted)
}
