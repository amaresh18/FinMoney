package com.example.merchant247

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import java.util.Locale

/**
 * Production repository for Merchant247 External APIs v1 covering all 4 assigned partner services:
 * 1. BBPS (NPCI Online BBPS)
 * 2. High Commission BBPS (Offline BBPS)
 * 3. Mobile Recharge
 * 4. CIBIL Credit Report
 * Plus Authentication (`POST /authenticate`) and Wallet Balance (`GET /wallet/balance`).
 */
class Merchant247Repository(
    val config: Merchant247Config,
    private val transactionStore: Merchant247TransactionPersistence,
    private val apiProvider: (Merchant247Config) -> Merchant247ApiService = { Merchant247ApiService.create(it) },
    private val proxyBearerTokenProvider: suspend (forceRefresh: Boolean) -> String? = { null },
    private val nowProvider: () -> Long = { System.currentTimeMillis() }
) {
    private val gson = Gson()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val authMutex = Mutex()
    private var cachedToken: Merchant247AuthToken? = null

    private val api: Merchant247ApiService? by lazy {
        if (config.isConfigured) apiProvider(config) else null
    }

    val trackedTransactions: StateFlow<List<Merchant247TransactionRecord>> = transactionStore.transactions

    // --- Token Management ---

    suspend fun getValidAuthHeader(forceRefresh: Boolean = false): Merchant247Result<String> {
        if (!config.isConfigured) {
            return Merchant247Result.Error(
                message = "Merchant247 is not configured. Set MERCHANT247_BASE_URL (recommended: your static-IP proxy URL) in the Secrets panel.",
                isConfigMissing = true
            )
        }

        if (config.isBackendProxyMode) {
            val staticToken = config.normalizedProxyToken
            val hasStaticToken = Merchant247Config.isRealSecret(staticToken)
            if (!forceRefresh && hasStaticToken) {
                return Merchant247Result.Success("Bearer $staticToken")
            }

            val firebaseToken = runCatching { proxyBearerTokenProvider(forceRefresh) }
                .getOrNull()
                ?.let { Merchant247Config.sanitizeBearerToken(it) }
                .orEmpty()
            if (firebaseToken.isNotBlank()) {
                return Merchant247Result.Success("Bearer $firebaseToken")
            }

            if (hasStaticToken) {
                return Merchant247Result.Success("Bearer $staticToken")
            }

            return Merchant247Result.Error(
                message = "Please sign in with your Google account to use Bills & Recharges.",
                httpCode = 401
            )
        }

        return authMutex.withLock {
            val current = cachedToken
            if (!forceRefresh && current != null && !current.isExpiredOrExpiringSoon(nowProvider())) {
                return@withLock Merchant247Result.Success("${current.tokenType} ${current.accessToken}")
            }

            val service = api ?: return@withLock Merchant247Result.Error(
                message = "Merchant247 API client could not be initialized.",
                isConfigMissing = true
            )

            val payload = JsonObject().apply {
                addProperty("client_id", config.clientId.trim())
                addProperty("client_secret", config.clientSecret.trim())
            }

            try {
                val response = service.authenticate(payload.toJsonRequestBody())
                val envelope = parseEnvelope(response)
                if (envelope is Merchant247Result.Error) return@withLock envelope
                val success = envelope as Merchant247Result.Success<ParsedEnvelope>
                val dataObj = success.data.dataAsObject()
                    ?: return@withLock Merchant247Result.Error("Authentication response did not contain token data.")
                val accessToken = dataObj.stringOrEmpty("access_token")
                if (accessToken.isBlank()) {
                    return@withLock Merchant247Result.Error("Authentication succeeded without an access token.")
                }
                val tokenType = dataObj.stringOrEmpty("token_type").ifBlank { "Bearer" }
                val expiresIn = dataObj.longOrNull("expires_in") ?: 3600L
                val fresh = Merchant247AuthToken(
                    tokenType = tokenType,
                    accessToken = accessToken,
                    expiresInSeconds = expiresIn,
                    issuedAtEpochMs = nowProvider()
                )
                cachedToken = fresh
                Merchant247Result.Success("${fresh.tokenType} ${fresh.accessToken}")
            } catch (e: Exception) {
                Merchant247Result.Error("Could not authenticate with Merchant247: ${e.localizedMessage ?: "Network error"}")
            }
        }
    }

    fun clearCachedToken() {
        cachedToken = null
    }

    fun reloadForUser(userId: String) {
        clearCachedToken()
        transactionStore.reloadForUser(userId)
    }

    private suspend fun executeAuthenticated(
        call: suspend (Merchant247ApiService, String) -> Response<ResponseBody>
    ): Merchant247Result<ParsedEnvelope> {
        val service = api ?: return Merchant247Result.Error(
            message = "Merchant247 is not configured yet. Set MERCHANT247_BASE_URL in AI Studio Secrets.",
            isConfigMissing = true
        )

        val authRes = getValidAuthHeader(forceRefresh = false)
        if (authRes is Merchant247Result.Error) return authRes
        val firstAuth = (authRes as Merchant247Result.Success).data

        return try {
            val firstResp = call(service, firstAuth)
            if (firstResp.code() == 401 && (config.isDirectCredentialsMode || config.isBackendProxyMode)) {
                val refreshed = getValidAuthHeader(forceRefresh = true)
                if (refreshed is Merchant247Result.Success && refreshed.data != firstAuth) {
                    val retryResp = call(service, refreshed.data)
                    parseEnvelope(retryResp)
                } else {
                    parseEnvelope(firstResp)
                }
            } else {
                parseEnvelope(firstResp)
            }
        } catch (e: Exception) {
            Merchant247Result.Error(BbpsErrorMessages.formatNetworkException(e))
        }
    }

    // --- Wallet Balance & Local UPI Wallet Funding ---

    fun isInsufficientWalletBalanceError(message: String, httpCode: Int? = null): Boolean {
        if (httpCode == 402) return true
        val lower = message.trim().lowercase(Locale.US)
        if (lower.isBlank()) return false
        return lower.contains("wallet balance") ||
            lower.contains("insufficient balance") ||
            lower.contains("insufficient wallet") ||
            lower.contains("insufficient fund") ||
            lower.contains("low balance") ||
            lower.contains("balance is zero") ||
            lower.contains("balance is 0") ||
            lower.contains("zero balance") ||
            (lower.contains("wallet") && (lower.contains("insufficient") || lower.contains("zero") || lower.contains("empty") || lower.contains("low") || lower.contains("recharge") || lower.contains("add money")))
    }

    suspend fun getWalletBalance(): Merchant247Result<Merchant247WalletBalance> {
        return when (val res = executeAuthenticated { svc, auth -> svc.getWalletBalance(auth) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val obj = res.data.dataAsObject() ?: return Merchant247Result.Error("Empty wallet balance response.")
                Merchant247Result.Success(
                    Merchant247WalletBalance(
                        balance = obj.stringOrEmpty("balance").ifBlank { "0.00" },
                        reservedBalance = obj.stringOrEmpty("reserved_balance").ifBlank { "0.00" },
                        lienAmount = obj.stringOrEmpty("lien_amount").ifBlank { "0.00" },
                        availableBalance = obj.stringOrEmpty("available_balance").ifBlank { obj.stringOrEmpty("balance").ifBlank { "0.00" } }
                    ),
                    message = res.data.message,
                    httpCode = res.httpCode
                )
            }
        }
    }

    suspend fun initiateWalletUpiTopUp(
        amount: Double,
        serviceType: String,
        note: String,
        customerPhone: String = "",
        customerName: String = "",
        customerEmail: String = "",
        paymentMethod: CheckoutPaymentMethod = CheckoutPaymentMethod.UPI
    ): Merchant247Result<UpiPaymentOrder> {
        if (amount.isNaN() || amount.isInfinite() || amount < 1.0 || amount > 1_000_000.0) {
            return Merchant247Result.Error("Top-up amount must be between ₹1 and ₹10,00,000.")
        }
        val cleanAmount = Math.round(amount * 100.0) / 100.0
        val cleanNote = note.trim().ifBlank { "FinMoney Wallet Top-Up" }.take(80)
        val feeBreakdown = ConvenienceFeeCatalog.calculate(cleanAmount, paymentMethod)

        if (!config.isBackendProxyMode) {
            return Merchant247Result.Error(
                message = "Razorpay backend proxy is not configured. Set MERCHANT247_BASE_URL to your deployed backend proxy.",
                isConfigMissing = true
            )
        }

        val payload = JsonObject().apply {
            addProperty("amount", cleanAmount)
            addProperty("service_type", serviceType.take(48))
            addProperty("note", cleanNote)
            addProperty("payment_method", paymentMethod.apiCode)
            addProperty("convenience_fee", feeBreakdown.baseFee)
            addProperty("fee_gst", feeBreakdown.gstAmount)
            addProperty("total_fee", feeBreakdown.totalFee)
            addProperty("payable_amount", feeBreakdown.totalPayable)
            customerPhone.trim().takeIf { it.isNotBlank() }?.let { addProperty("customer_phone", it) }
            customerName.trim().takeIf { it.isNotBlank() }?.let { addProperty("customer_name", it) }
            customerEmail.trim().takeIf { it.isNotBlank() }?.let { addProperty("customer_email", it) }
        }
        return when (val res = executeAuthenticated { svc, auth -> svc.initiateWalletUpiTopUp(auth, payload.toJsonRequestBody()) }) {
            is Merchant247Result.Success -> {
                val obj = res.data.dataAsObject()
                val txnRef = obj?.stringOrEmpty("txn_ref")
                    ?.ifBlank { obj.stringOrEmpty("order_id") }
                    ?.trim()
                    .orEmpty()
                val gatewayProvider = obj?.stringOrEmpty("gateway_provider")?.ifBlank { "razorpay" } ?: "razorpay"
                val razorpayOrderId = obj?.stringOrEmpty("razorpay_order_id").orEmpty()
                val razorpayKeyId = obj?.stringOrEmpty("razorpay_key_id").orEmpty()
                val amountPaise = obj?.get("amount_paise")?.let {
                    if (it.isJsonPrimitive) runCatching { it.asLong }.getOrNull() else null
                } ?: 0L
                val currency = obj?.stringOrEmpty("currency")?.ifBlank { "INR" } ?: "INR"
                val isRazorpayReady = gatewayProvider.equals("razorpay", ignoreCase = true) &&
                    txnRef.isNotBlank() &&
                    razorpayOrderId.isNotBlank() &&
                    razorpayKeyId.isNotBlank()

                if (isRazorpayReady) {
                    val serverBaseAmount = obj?.doubleOrNull("amount") ?: cleanAmount
                    val resolvedMethod = obj?.stringOrEmpty("payment_method")
                        ?.takeIf { it.isNotBlank() }
                        ?.let { CheckoutPaymentMethod.fromApiCode(it) }
                        ?: paymentMethod
                    val serverFee = obj?.doubleOrNull("convenience_fee") ?: feeBreakdown.baseFee
                    val serverGst = obj?.doubleOrNull("fee_gst") ?: feeBreakdown.gstAmount
                    val serverTotalFee = obj?.doubleOrNull("total_fee") ?: feeBreakdown.totalFee
                    val serverTotalPayable = obj?.doubleOrNull("total_payable_amount")
                        ?: if (amountPaise > 0L) amountPaise / 100.0 else feeBreakdown.totalPayable
                    Merchant247Result.Success(
                        UpiPaymentOrder(
                            txnRef = txnRef,
                            payeeName = obj?.stringOrEmpty("payee_name")?.ifBlank { "FinMoney Pay" } ?: "FinMoney Pay",
                            amount = serverBaseAmount,
                            note = obj?.stringOrEmpty("note")?.ifBlank { cleanNote } ?: cleanNote,
                            createdOnServer = true,
                            gatewayProvider = "razorpay",
                            razorpayOrderId = razorpayOrderId,
                            razorpayKeyId = razorpayKeyId,
                            amountPaise = amountPaise,
                            currency = currency,
                            paymentMethod = resolvedMethod,
                            convenienceFee = serverFee,
                            feeGst = serverGst,
                            totalFee = serverTotalFee,
                            totalPayableAmount = serverTotalPayable
                        ),
                        message = res.data.message,
                        httpCode = res.httpCode
                    )
                } else {
                    Merchant247Result.Error(
                        message = "Razorpay order details were missing from the server response.",
                        isConfigMissing = true,
                        httpCode = res.httpCode
                    )
                }
            }
            is Merchant247Result.Error -> {
                if (res.httpCode == 503 || res.httpCode == 404) {
                    Merchant247Result.Error(
                        message = res.message.ifBlank {
                            "Razorpay is not configured on the backend proxy yet. Set RAZORPAY_KEY_ID and RAZORPAY_KEY_SECRET on your server."
                        },
                        isConfigMissing = true,
                        httpCode = res.httpCode
                    )
                } else {
                    res
                }
            }
        }
    }

    suspend fun confirmWalletUpiTopUpAndVerify(
        order: UpiPaymentOrder,
        callback: UpiCallbackResult,
        requiredAmountForExecution: Double,
        appPackage: String = "com.razorpay.checkout"
    ): Merchant247Result<UpiWalletConfirmResult> {
        if (!config.isBackendProxyMode || !order.createdOnServer) {
            return Merchant247Result.Error(
                message = "Unable to verify Razorpay payment without the backend proxy.",
                isConfigMissing = true
            )
        }

        val cbTxnRef = when (callback) {
            is UpiCallbackResult.Success -> callback.txnRef
            is UpiCallbackResult.RazorpaySuccess -> callback.txnRef
            else -> order.txnRef
        }.ifBlank { order.txnRef }
        val cbPaymentId = when (callback) {
            is UpiCallbackResult.Success -> callback.upiTxnId
            is UpiCallbackResult.RazorpaySuccess -> callback.razorpayPaymentId
            else -> ""
        }
        val cbApprovalRef = (callback as? UpiCallbackResult.Success)?.approvalRef.orEmpty()
        val cbResponseCode = when (callback) {
            is UpiCallbackResult.Success -> callback.responseCode
            is UpiCallbackResult.RazorpaySuccess -> "00"
            else -> ""
        }
        val cbStatus = when (callback) {
            is UpiCallbackResult.Success, is UpiCallbackResult.RazorpaySuccess -> "SUCCESS"
            is UpiCallbackResult.Cancelled -> "CANCELLED"
            is UpiCallbackResult.Failed -> "FAILURE"
        }

        val payload = JsonObject().apply {
            addProperty("txn_ref", cbTxnRef)
            addProperty("order_id", order.txnRef)
            addProperty("gateway_provider", "razorpay")
            addProperty("upi_txn_id", cbPaymentId)
            addProperty("approval_ref", cbApprovalRef)
            addProperty("response_code", cbResponseCode)
            addProperty("status", cbStatus)
            addProperty("amount", order.amount)
            addProperty("app_package", appPackage)
            if (callback is UpiCallbackResult.RazorpaySuccess) {
                addProperty("razorpay_order_id", callback.razorpayOrderId.ifBlank { order.razorpayOrderId })
                addProperty("razorpay_payment_id", callback.razorpayPaymentId)
                addProperty("razorpay_signature", callback.razorpaySignature)
            } else if (order.razorpayOrderId.isNotBlank()) {
                addProperty("razorpay_order_id", order.razorpayOrderId)
            }
        }
        return when (val res = executeAuthenticated { svc, auth -> svc.confirmWalletUpiTopUp(auth, payload.toJsonRequestBody()) }) {
            is Merchant247Result.Success -> {
                Merchant247Result.Success(
                    parseWalletConfirmEnvelope(
                        envelope = res.data,
                        order = order,
                        fallbackTxnRef = cbTxnRef,
                        fallbackUpiTxnId = cbPaymentId,
                        fallbackApprovalRef = cbApprovalRef,
                        requiredAmountForExecution = requiredAmountForExecution
                    ),
                    message = res.data.message,
                    httpCode = res.httpCode
                )
            }
            is Merchant247Result.Error -> res
        }
    }

    suspend fun checkWalletUpiOrderStatus(
        order: UpiPaymentOrder,
        requiredAmountForExecution: Double
    ): Merchant247Result<UpiWalletConfirmResult> {
        if (!config.isBackendProxyMode || !order.createdOnServer) {
            return Merchant247Result.Error(
                message = "Unable to check Razorpay order status without the backend proxy.",
                isConfigMissing = true
            )
        }
        return when (val res = executeAuthenticated { svc, auth -> svc.getWalletUpiStatus(auth, order.txnRef) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> Merchant247Result.Success(
                parseWalletConfirmEnvelope(
                    envelope = res.data,
                    order = order,
                    fallbackTxnRef = order.txnRef,
                    fallbackUpiTxnId = "",
                    fallbackApprovalRef = "",
                    requiredAmountForExecution = requiredAmountForExecution
                ),
                message = res.data.message,
                httpCode = res.httpCode
            )
        }
    }

    private fun parseWalletConfirmEnvelope(
        envelope: ParsedEnvelope,
        order: UpiPaymentOrder,
        fallbackTxnRef: String,
        fallbackUpiTxnId: String,
        fallbackApprovalRef: String,
        requiredAmountForExecution: Double
    ): UpiWalletConfirmResult {
        val obj = envelope.dataAsObject()
        val walletObj = obj?.get("wallet")?.asJsonObjectOrNull()
        val wallet = walletObj?.let {
            Merchant247WalletBalance(
                balance = it.stringOrEmpty("balance").ifBlank { "0.00" },
                reservedBalance = it.stringOrEmpty("reserved_balance").ifBlank { "0.00" },
                lienAmount = it.stringOrEmpty("lien_amount").ifBlank { "0.00" },
                availableBalance = it.stringOrEmpty("available_balance").ifBlank { it.stringOrEmpty("balance").ifBlank { "0.00" } }
            )
        }
        val orderStatus = obj?.stringOrEmpty("order_status").orEmpty()
        val utr = obj?.stringOrEmpty("utr").orEmpty()
        val avail = obj?.doubleOrNull("available_balance") ?: wallet?.availableAmount
        val paymentVerified = obj?.booleanOrDefault("payment_verified", false)
            ?: obj?.booleanOrDefault("gateway_paid", false)
            ?: false
        val funded = paymentVerified && (
            obj?.booleanOrDefault("wallet_funded", false) == true ||
                (avail != null && avail + 0.001 >= requiredAmountForExecution)
            )
        return UpiWalletConfirmResult(
            txnRef = obj?.stringOrEmpty("txn_ref")?.ifBlank { fallbackTxnRef } ?: fallbackTxnRef,
            upiTxnId = obj?.stringOrEmpty("upi_txn_id")?.ifBlank { utr.ifBlank { fallbackUpiTxnId } }
                ?: utr.ifBlank { fallbackUpiTxnId },
            approvalRef = obj?.stringOrEmpty("approval_ref")?.ifBlank { utr.ifBlank { fallbackApprovalRef } }
                ?: utr.ifBlank { fallbackApprovalRef },
            amount = obj?.doubleOrNull("amount") ?: order.amount,
            paymentVerified = paymentVerified,
            walletFunded = funded,
            availableBalance = avail,
            wallet = wallet,
            message = envelope.message,
            gatewayProvider = "razorpay",
            orderStatus = orderStatus,
            utr = utr
        )
    }

    // --- Service 1: Mobile Recharge ---

    suspend fun getMobileOperators(): Merchant247Result<List<MobileOperator>> {
        return when (val res = executeAuthenticated { svc, auth -> svc.getMobileOperators(auth) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val arr = res.data.dataAsArray("operators", "items", "data")
                val operators = arr.mapNotNull { el ->
                    val obj = el.asJsonObjectOrNull() ?: return@mapNotNull null
                    val id = obj.intOrNull("operator_id")
                        ?: obj.intOrNull("id")
                        ?: obj.intOrNull("operatorId")
                        ?: return@mapNotNull null
                    val name = obj.stringOrEmpty("operator_name")
                        .ifBlank { obj.stringOrEmpty("operatorName") }
                        .ifBlank { obj.stringOrEmpty("name") }
                        .ifBlank { obj.stringOrEmpty("title") }
                    val logoUrl = extractLogoUrl(obj)
                    if (name.isBlank()) null else MobileOperator(id, name, logoUrl)
                }
                Merchant247Result.Success(operators, res.data.message, res.httpCode)
            }
        }
    }

    suspend fun getMobilePlans(
        mobileNumber: String,
        operatorId: Int? = null
    ): Merchant247Result<MobilePlansResult> {
        val cleanNumber = mobileNumber.trim()
        if (!Merchant247Validators.isValidTenDigitMobile(cleanNumber)) {
            return Merchant247Result.Error("Enter a valid 10-digit mobile number.")
        }

        fun extractPlansResult(envelope: ParsedEnvelope): MobilePlansResult {
            val obj = envelope.dataAsObject() ?: envelope.rootObject
            val rootFallback = envelope.rootObject
            val infoObj = obj?.get("info")?.asJsonObjectOrNull() ?: rootFallback?.get("info")?.asJsonObjectOrNull()
            val regionCode = obj?.stringOrEmpty("region_code")?.takeIf { it.isNotBlank() }
                ?: obj?.stringOrEmpty("circle_code")?.takeIf { it.isNotBlank() }
                ?: obj?.stringOrEmpty("regionCode")?.takeIf { it.isNotBlank() }
                ?: obj?.stringOrEmpty("circleCode")?.takeIf { it.isNotBlank() }
                ?: infoObj?.stringOrEmpty("region_code")?.takeIf { it.isNotBlank() }
                ?: infoObj?.stringOrEmpty("circle_code")?.takeIf { it.isNotBlank() }
                ?: rootFallback?.stringOrEmpty("region_code")?.takeIf { it.isNotBlank() }
                ?: rootFallback?.stringOrEmpty("circle_code")?.takeIf { it.isNotBlank() }
            val operatorName = obj?.stringOrEmpty("operator")?.takeIf { it.isNotBlank() }
                ?: obj?.stringOrEmpty("operator_name")?.takeIf { it.isNotBlank() }
                ?: obj?.stringOrEmpty("operatorName")?.takeIf { it.isNotBlank() }
                ?: infoObj?.stringOrEmpty("operator")?.takeIf { it.isNotBlank() }
                ?: infoObj?.stringOrEmpty("operator_name")?.takeIf { it.isNotBlank() }
                ?: rootFallback?.stringOrEmpty("operator")?.takeIf { it.isNotBlank() }
                ?: rootFallback?.stringOrEmpty("operator_name")?.takeIf { it.isNotBlank() }
            val circleName = obj?.stringOrEmpty("circle")?.takeIf { it.isNotBlank() }
                ?: obj?.stringOrEmpty("circle_name")?.takeIf { it.isNotBlank() }
                ?: obj?.stringOrEmpty("region")?.takeIf { it.isNotBlank() }
                ?: obj?.stringOrEmpty("region_name")?.takeIf { it.isNotBlank() }
                ?: infoObj?.stringOrEmpty("circle")?.takeIf { it.isNotBlank() }
                ?: infoObj?.stringOrEmpty("region")?.takeIf { it.isNotBlank() }
                ?: rootFallback?.stringOrEmpty("circle")?.takeIf { it.isNotBlank() }
                ?: rootFallback?.stringOrEmpty("region")?.takeIf { it.isNotBlank() }

            val plans = parseRechargePlans(envelope.dataElement, regionCode)
                .ifEmpty {
                    if (envelope.rootObject != null && envelope.rootObject != envelope.dataElement) {
                        parseRechargePlans(envelope.rootObject, regionCode)
                    } else {
                        emptyList()
                    }
                }
            val summary = if (plans.isEmpty()) {
                val schema = summarizePlanPayloadSchema(envelope.dataElement ?: envelope.rootObject)
                listOfNotNull(
                    envelope.message.takeIf { it.isNotBlank() },
                    schema.takeIf { it.isNotBlank() }?.let { "Response shape: $it" }
                ).joinToString(" • ")
            } else {
                envelope.message
            }
            return MobilePlansResult(
                number = cleanNumber,
                regionCode = regionCode,
                operatorName = operatorName,
                circleName = circleName,
                plans = plans,
                rawSummary = summary
            )
        }

        val payload = JsonObject().apply { addProperty("number", cleanNumber) }
        val primary = executeAuthenticated { svc, auth -> svc.getMobilePlans(auth, payload.toJsonRequestBody()) }
        return when (primary) {
            is Merchant247Result.Error -> primary
            is Merchant247Result.Success -> {
                val primaryResult = extractPlansResult(primary.data)
                if (primaryResult.plans.isNotEmpty() || operatorId == null) {
                    Merchant247Result.Success(primaryResult, message = primary.data.message, httpCode = primary.httpCode)
                } else {
                    // Fallback: some accounts/operators return plans only when operator_id (and/or region_code) is supplied.
                    val fallbackPayload = JsonObject().apply {
                        addProperty("number", cleanNumber)
                        addProperty("operator_id", operatorId)
                        primaryResult.regionCode?.takeIf { it.isNotBlank() }?.let { addProperty("region_code", it) }
                    }
                    val fallback = executeAuthenticated { svc, auth ->
                        svc.getMobilePlans(auth, fallbackPayload.toJsonRequestBody())
                    }
                    val fallbackResult = (fallback as? Merchant247Result.Success)?.let { extractPlansResult(it.data) }
                    if (fallbackResult != null && fallbackResult.plans.isNotEmpty()) {
                        Merchant247Result.Success(fallbackResult, message = fallbackResult.rawSummary, httpCode = primary.httpCode)
                    } else {
                        Merchant247Result.Success(primaryResult, message = primary.data.message, httpCode = primary.httpCode)
                    }
                }
            }
        }
    }

    suspend fun payMobileRecharge(
        operatorId: Int,
        operatorName: String,
        number: String,
        amount: Double,
        partnerReference: String = Merchant247Validators.generatePartnerReference("MREC"),
        regionCode: String? = null
    ): Merchant247Result<MobileRechargePaymentResult> {
        val cleanNumber = number.trim()
        val cleanRef = partnerReference.trim()
        Merchant247Validators.validateMobileRecharge(operatorId, cleanNumber, amount, cleanRef)?.let {
            return Merchant247Result.Error(it)
        }

        val payload = JsonObject().apply {
            addProperty("operator_id", operatorId)
            addProperty("number", cleanNumber)
            addProperty("amount", amount)
            addProperty("partner_reference", cleanRef)
            regionCode?.trim()?.takeIf { it.isNotBlank() }?.let { addProperty("region_code", it) }
        }

        return when (val res = executeAuthenticated { svc, auth -> svc.payMobileRecharge(auth, payload.toJsonRequestBody()) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val obj = res.data.dataAsObject()
                val txId = obj?.stringOrEmpty("transaction_id").orEmpty()
                val status = extractAuthoritativeStatus(obj)
                val opRef = obj?.stringOrEmpty("operator_ref").orEmpty()
                    .ifBlank { obj?.stringOrEmpty("op_id").orEmpty() }
                val result = MobileRechargePaymentResult(
                    transactionId = txId,
                    partnerReference = obj?.stringOrEmpty("partner_reference")?.ifBlank { cleanRef } ?: cleanRef,
                    status = status,
                    amount = amount,
                    number = cleanNumber,
                    operatorId = operatorId,
                    operatorRef = opRef,
                    message = res.data.message
                )
                transactionStore.upsert(
                    Merchant247TransactionRecord(
                        id = txId.ifBlank { cleanRef },
                        serviceType = Merchant247ServiceType.MOBILE_RECHARGE,
                        title = "${operatorName.ifBlank { "Operator #$operatorId" }} • $cleanNumber",
                        subtitle = "Ref: ${result.partnerReference}",
                        amount = amount,
                        status = status,
                        transactionId = txId,
                        partnerReference = result.partnerReference,
                        message = res.data.message
                    )
                )
                Merchant247Result.Success(result, res.data.message, res.httpCode)
            }
        }
    }

    suspend fun checkMobileRechargeStatus(
        transactionId: String? = null,
        partnerReference: String? = null
    ): Merchant247Result<MobileRechargePaymentResult> {
        val tx = transactionId?.trim().orEmpty()
        val ref = partnerReference?.trim().orEmpty()
        if (tx.isBlank() && ref.isBlank()) {
            return Merchant247Result.Error("Provide either transaction_id or partner_reference to check status.")
        }
        val payload = JsonObject().apply {
            if (tx.isNotBlank()) addProperty("transaction_id", tx)
            if (ref.isNotBlank()) addProperty("partner_reference", ref)
        }
        return when (val res = executeAuthenticated { svc, auth -> svc.getMobileRechargeStatus(auth, payload.toJsonRequestBody()) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val obj = res.data.dataAsObject()
                val resolvedTxId = obj?.stringOrEmpty("transaction_id")?.ifBlank { tx } ?: tx
                val resolvedRef = obj?.stringOrEmpty("partner_reference")?.ifBlank { ref } ?: ref
                val status = extractAuthoritativeStatus(obj)
                val result = MobileRechargePaymentResult(
                    transactionId = resolvedTxId,
                    partnerReference = resolvedRef,
                    status = status,
                    amount = obj?.doubleOrNull("amount") ?: 0.0,
                    number = obj?.stringOrEmpty("number").orEmpty(),
                    operatorId = obj?.intOrNull("operator_id") ?: 0,
                    operatorRef = obj?.stringOrEmpty("operator_ref").orEmpty(),
                    message = res.data.message
                )
                transactionStore.updateStatus(
                    idOrTxId = resolvedTxId.ifBlank { resolvedRef },
                    newStatus = status,
                    message = res.data.message,
                    resolvedTransactionId = resolvedTxId
                )
                Merchant247Result.Success(result, res.data.message, res.httpCode)
            }
        }
    }

    // --- Service 2: BBPS (NPCI Online BBPS) ---

    suspend fun getBbpsCategories(): Merchant247Result<List<BbpsCategory>> {
        return when (val res = executeAuthenticated { svc, auth -> svc.getBbpsCategories(auth) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val items = res.data.dataAsArray("categories", "items", "data").mapNotNull { el ->
                    val obj = el.asJsonObjectOrNull() ?: return@mapNotNull null
                    val id = obj.intOrNull("id")
                        ?: obj.intOrNull("category_id")
                        ?: return@mapNotNull null
                    val name = obj.stringOrEmpty("name")
                        .ifBlank { obj.stringOrEmpty("category_name") }
                        .ifBlank { obj.stringOrEmpty("title") }
                    if (name.isBlank()) null else BbpsCategory(
                        id = id,
                        slug = obj.stringOrEmpty("slug"),
                        name = name,
                        pricingMode = obj.stringOrEmpty("pricing_mode").ifBlank { "commission" },
                        isActive = obj.booleanOrDefault("is_active", true)
                    )
                }.filter { it.isActive }
                Merchant247Result.Success(items, res.data.message, res.httpCode)
            }
        }
    }

    suspend fun getBbpsBillers(
        categoryId: Int? = null,
        search: String? = null,
        perPage: Int = 100
    ): Merchant247Result<List<BbpsBiller>> {
        return when (val page = getBbpsBillersPage(categoryId = categoryId, search = search, perPage = perPage)) {
            is Merchant247Result.Error -> page
            is Merchant247Result.Success -> Merchant247Result.Success(page.data.billers, page.message, page.httpCode)
        }
    }

    suspend fun getBbpsBillersPage(
        categoryId: Int? = null,
        search: String? = null,
        perPage: Int = 100,
        cursor: String? = null
    ): Merchant247Result<BbpsBillersPage> {
        return when (
            val res = executeAuthenticated { svc, auth ->
                svc.getBbpsBillers(
                    authorization = auth,
                    categoryId = categoryId,
                    search = search?.trim()?.takeIf { it.isNotBlank() },
                    perPage = perPage.coerceIn(1, 100),
                    cursor = cursor?.trim()?.takeIf { it.isNotBlank() }
                )
            }
        ) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val arr = res.data.dataAsArray("billers", "items", "data")
                val billers = arr.mapNotNull { el ->
                    val obj = el.asJsonObjectOrNull() ?: return@mapNotNull null
                    val id = obj.stringOrEmpty("biller_id")
                        .ifBlank { obj.stringOrEmpty("billerId") }
                        .ifBlank { obj.stringOrEmpty("id") }
                    val name = obj.stringOrEmpty("biller_name")
                        .ifBlank { obj.stringOrEmpty("billerName") }
                        .ifBlank { obj.stringOrEmpty("name") }
                    val categoryObjName = obj.get("category")?.asJsonObjectOrNull()?.stringOrEmpty("name").orEmpty()
                    val catName = obj.stringOrEmpty("category_name")
                        .ifBlank { obj.stringOrEmpty("billerCategory") }
                        .ifBlank { categoryObjName }
                        .ifBlank { obj.stringOrEmpty("category") }
                    if (id.isBlank() || name.isBlank()) null else BbpsBiller(
                        billerId = id,
                        billerName = name,
                        categoryName = catName,
                        fetchRequirement = obj.stringOrEmpty("biller_fetch_requirement")
                            .ifBlank { obj.stringOrEmpty("billerFetchRequiremet") }
                            .ifBlank { obj.stringOrEmpty("billerFetchRequirement") },
                        isAdhoc = obj.booleanOrDefault(
                            "biller_adhoc",
                            obj.booleanOrDefault("billerAdhoc", obj.booleanOrDefault("is_adhoc", false))
                        ),
                        coverage = obj.stringOrEmpty("biller_coverage")
                            .ifBlank { obj.stringOrEmpty("billerCoverage") }
                            .ifBlank { obj.stringOrEmpty("coverage") },
                        logoUrl = extractLogoUrl(obj)
                    )
                }
                val nextCursor = extractNextCursor(res.data)
                Merchant247Result.Success(
                    BbpsBillersPage(billers = billers, nextCursor = nextCursor),
                    res.data.message,
                    res.httpCode
                )
            }
        }
    }

    suspend fun getBbpsBillerInfo(billerId: String): Merchant247Result<BbpsBillerInfo> {
        val cleanId = billerId.trim()
        if (cleanId.isBlank()) return Merchant247Result.Error("Select a biller first.")
        return when (val res = executeAuthenticated { svc, auth -> svc.getBbpsBillerInfo(auth, cleanId) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val rootObj = res.data.dataAsObject() ?: JsonObject()
                val billerObj = unwrapBillerInfoObject(rootObj)
                val fetchReqStr = billerObj.stringOrEmpty("billerFetchRequiremet")
                    .ifBlank { billerObj.stringOrEmpty("billerFetchRequirement") }
                    .ifBlank { billerObj.stringOrEmpty("biller_fetch_requirement") }
                    .ifBlank { billerObj.stringOrEmpty("fetch_requirement") }
                    .ifBlank { rootObj.stringOrEmpty("biller_fetch_requirement") }
                    .ifBlank { rootObj.stringOrEmpty("billerFetchRequiremet") }
                    .trim()
                    .uppercase()
                val normalizedMode = when {
                    fetchReqStr == "NOT_SUPPORTED" || fetchReqStr == "0" || fetchReqStr == "FALSE" -> "NOT_SUPPORTED"
                    fetchReqStr == "OPTIONAL" -> "OPTIONAL"
                    else -> "MANDATORY"
                }
                val fetchRequired = normalizedMode != "NOT_SUPPORTED"
                val isAdhoc = billerObj.booleanOrDefault(
                    "billerAdhoc",
                    billerObj.booleanOrDefault(
                        "biller_adhoc",
                        rootObj.booleanOrDefault("biller_adhoc", rootObj.booleanOrDefault("billerAdhoc", false))
                    )
                )
                val paymentExactness = billerObj.stringOrEmpty("billerPaymentExactness")
                    .ifBlank { billerObj.stringOrEmpty("biller_payment_exactness") }
                    .ifBlank { billerObj.stringOrEmpty("payment_exactness") }
                    .ifBlank { rootObj.stringOrEmpty("biller_payment_exactness") }

                val rawParams = extractBbpsInputParams(billerObj).ifEmpty { extractBbpsInputParams(rootObj) }
                Merchant247Result.Success(
                    BbpsBillerInfo(
                        billerId = billerObj.stringOrEmpty("billerId")
                            .ifBlank { billerObj.stringOrEmpty("biller_id") }
                            .ifBlank { rootObj.stringOrEmpty("biller_id") }
                            .ifBlank { cleanId },
                        billerName = billerObj.stringOrEmpty("billerName")
                            .ifBlank { billerObj.stringOrEmpty("biller_name") }
                            .ifBlank { rootObj.stringOrEmpty("biller_name") },
                        fetchRequired = fetchRequired,
                        billerAdhoc = isAdhoc,
                        inputParams = rawParams,
                        fetchRequirementMode = normalizedMode,
                        paymentExactness = paymentExactness,
                        logoUrl = extractLogoUrl(billerObj).ifBlank { extractLogoUrl(rootObj) }
                    ),
                    message = res.data.message,
                    httpCode = res.httpCode
                )
            }
        }
    }

    suspend fun fetchBbpsBill(
        billerId: String,
        mobileNumber: String,
        params: Map<String, String>
    ): Merchant247Result<BbpsBillFetchResult> {
        val cleanBillerId = billerId.trim()
        val cleanMobile = mobileNumber.trim()
        if (cleanBillerId.isBlank()) return Merchant247Result.Error("Select a biller before fetching.")
        if (!Merchant247Validators.isValidTenDigitMobile(cleanMobile)) {
            return Merchant247Result.Error("Enter a valid 10-digit customer mobile number.")
        }

        // OpenAPI requirement: `params` MUST be a JSON object `{}` (never an array `[]`).
        val paramsObj = JsonObject().apply {
            params.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) addProperty(k.trim(), v.trim())
            }
        }
        if (paramsObj.size() == 0) {
            return Merchant247Result.Error("Please enter the required biller consumer/USN parameter before fetching.")
        }
        val payload = JsonObject().apply {
            addProperty("biller_id", cleanBillerId)
            addProperty("mobile_number", cleanMobile)
            add("params", paramsObj)
        }

        return when (val res = executeAuthenticated { svc, auth -> svc.fetchBbpsBill(auth, payload.toJsonRequestBody()) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val rootObj = res.data.dataAsObject() ?: return Merchant247Result.Error("Empty bill fetch response.")
                val fetchContainer = unwrapBillFetchContainer(rootObj)

                extractNpciErrorMessage(fetchContainer, rootObj)?.let { npciError ->
                    return Merchant247Result.Error(npciError, httpCode = res.httpCode)
                }

                val billerResp = extractJsonObjectChild(fetchContainer, "billerResponse", "biller_response")
                    ?: extractJsonObjectChild(rootObj, "billerResponse", "biller_response")
                val rawAddInfoEl = fetchContainer.get("additionalInfo")
                    ?: fetchContainer.get("additional_info")
                    ?: rootObj.get("additionalInfo")
                    ?: rootObj.get("additional_info")
                val normalizedAddInfo = normalizeAdditionalInfoElement(rawAddInfoEl)
                val addInfoItems = parseAdditionalInfoItems(normalizedAddInfo)

                val amountRupees = parseNpciBillAmountRupees(billerResp, fetchContainer, rootObj)
                val requestId = fetchContainer.stringOrEmpty("request_id")
                    .ifBlank { fetchContainer.stringOrEmpty("requestId") }
                    .ifBlank { fetchContainer.stringOrEmpty("reqId") }
                    .ifBlank { rootObj.stringOrEmpty("request_id") }
                    .ifBlank { rootObj.stringOrEmpty("requestId") }
                    .ifBlank { rootObj.stringOrEmpty("reqId") }

                val fetchResult = BbpsBillFetchResult(
                    requestId = requestId,
                    billerId = fetchContainer.stringOrEmpty("billerId")
                        .ifBlank { fetchContainer.stringOrEmpty("biller_id") }
                        .ifBlank { rootObj.stringOrEmpty("biller_id") }
                        .ifBlank { cleanBillerId },
                    customerName = billerResp?.stringOrEmpty("customerName")
                        ?.ifBlank { billerResp.stringOrEmpty("customer_name") }
                        ?: fetchContainer.stringOrEmpty("customer_name")
                            .ifBlank { fetchContainer.stringOrEmpty("customerName") }
                            .ifBlank { rootObj.stringOrEmpty("customer_name") },
                    billAmount = amountRupees,
                    dueDate = Merchant247Validators.sanitizeBillDate(
                        billerResp?.stringOrEmpty("dueDate")
                            ?.ifBlank { billerResp.stringOrEmpty("due_date") }
                            .orEmpty()
                            .ifBlank { fetchContainer.stringOrEmpty("due_date").ifBlank { rootObj.stringOrEmpty("due_date") } }
                    ),
                    billDate = Merchant247Validators.sanitizeBillDate(
                        billerResp?.stringOrEmpty("billDate")
                            ?.ifBlank { billerResp.stringOrEmpty("bill_date") }
                            .orEmpty()
                            .ifBlank { fetchContainer.stringOrEmpty("bill_date").ifBlank { rootObj.stringOrEmpty("bill_date") } }
                    ),
                    billNumber = billerResp?.stringOrEmpty("billNumber")
                        ?.ifBlank { billerResp.stringOrEmpty("bill_number") }
                        .orEmpty()
                        .ifBlank { fetchContainer.stringOrEmpty("bill_number").ifBlank { rootObj.stringOrEmpty("bill_number") } },
                    billPeriod = billerResp?.stringOrEmpty("billPeriod")
                        ?.ifBlank { billerResp.stringOrEmpty("bill_period") }
                        .orEmpty()
                        .ifBlank { fetchContainer.stringOrEmpty("bill_period") },
                    rawBillerResponseJson = billerResp?.let { gson.toJson(it) },
                    rawAdditionalInfoJson = normalizedAddInfo?.let { gson.toJson(it) },
                    additionalInfoItems = addInfoItems
                )
                Merchant247Result.Success(fetchResult, res.data.message, res.httpCode)
            }
        }
    }

    suspend fun payBbpsBill(
        billerAdhoc: Boolean,
        billerId: String,
        billerName: String,
        mobileNumber: String,
        requestId: String,
        amount: Double,
        customerPan: String? = null,
        params: Map<String, String> = emptyMap(),
        rawBillerResponseJson: String? = null,
        rawAdditionalInfoJson: String? = null
    ): Merchant247Result<BbpsPaymentResult> {
        val cleanBillerId = billerId.trim()
        val cleanMobile = mobileNumber.trim()
        val cleanRequestId = requestId.trim()
        val cleanPan = customerPan?.trim()?.uppercase()?.takeIf { it.isNotBlank() }

        Merchant247Validators.validateBbpsPayment(
            billerId = cleanBillerId,
            mobileNumber = cleanMobile,
            requestId = cleanRequestId,
            amount = amount,
            customerPan = cleanPan
        )?.let { return Merchant247Result.Error(it) }

        val paramsObj = JsonObject().apply {
            params.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) addProperty(k.trim(), v.trim())
            }
        }
        val formattedAmount = String.format(Locale.US, "%.2f", amount)
        val parsedBillerResp = rawBillerResponseJson?.takeIf { it.isNotBlank() }?.let { raw ->
            runCatching { JsonParser.parseString(raw) }.getOrNull()?.takeIf { !it.isJsonNull }
        }
        val parsedAddInfo = rawAdditionalInfoJson?.takeIf { it.isNotBlank() }?.let { raw ->
            normalizeAdditionalInfoElement(runCatching { JsonParser.parseString(raw) }.getOrNull())
        } ?: if (parsedBillerResp != null) {
            JsonObject().apply { add("info", JsonArray()) }
        } else {
            null
        }

        val payload = JsonObject().apply {
            addProperty("biller_adhoc", billerAdhoc)
            addProperty("biller_id", cleanBillerId)
            addProperty("mobile_number", cleanMobile)
            addProperty("request_id", cleanRequestId)
            // Live Merchant247 BBPS spec expects 2-decimal rupee string (e.g. "100.00")
            addProperty("amount", formattedAmount)
            // OpenAPI rule: ONLY include customer_pan when amount > 50,000 (or valid PAN supplied); never send placeholder.
            if (cleanPan != null && Merchant247Validators.isValidPan(cleanPan)) {
                addProperty("customer_pan", cleanPan)
            }
            add("params", paramsObj)
            parsedBillerResp?.let { add("biller_response", it) }
            parsedAddInfo?.let { add("additional_info", it) }
        }

        return when (val res = executeAuthenticated { svc, auth -> svc.payBbpsBill(auth, payload.toJsonRequestBody()) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val obj = res.data.dataAsObject()
                val txObj = obj?.get("transaction")?.asJsonObjectOrNull() ?: obj
                val txId = txObj?.stringOrEmpty("id")
                    ?.ifBlank { txObj.stringOrEmpty("transaction_id") }
                    ?.ifBlank { txObj.stringOrEmpty("txn_ref_id") }
                    .orEmpty()
                    .ifBlank { cleanRequestId }
                val status = if (res.httpCode == 202) {
                    val parsed = extractAuthoritativeStatus(obj)
                    if (parsed == Merchant247TxStatus.UNKNOWN) Merchant247TxStatus.PENDING else parsed
                } else {
                    extractAuthoritativeStatus(obj)
                }
                val primaryParamValue = params.values.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
                val subtitleText = if (primaryParamValue.isNotBlank()) {
                    "$primaryParamValue • Req: $cleanRequestId"
                } else {
                    "BBPS Req: $cleanRequestId"
                }
                val result = BbpsPaymentResult(
                    transactionId = txId,
                    requestId = cleanRequestId,
                    billerId = cleanBillerId,
                    status = status,
                    amount = amount,
                    message = res.data.message,
                    isAsyncAccepted = res.httpCode == 202
                )
                transactionStore.upsert(
                    Merchant247TransactionRecord(
                        id = txId,
                        serviceType = Merchant247ServiceType.BBPS,
                        title = billerName.ifBlank { cleanBillerId },
                        subtitle = subtitleText,
                        amount = amount,
                        status = status,
                        transactionId = txId,
                        partnerReference = cleanRequestId,
                        message = res.data.message
                    )
                )
                Merchant247Result.Success(result, res.data.message, res.httpCode)
            }
        }
    }

    suspend fun getBbpsTransactions(
        search: String? = null,
        perPage: Int = 25,
        cursor: String? = null
    ): Merchant247Result<List<Merchant247TransactionRecord>> {
        return when (
            val res = executeAuthenticated { svc, auth ->
                svc.getBbpsTransactions(
                    authorization = auth,
                    search = search?.trim()?.takeIf { it.isNotBlank() },
                    perPage = perPage.coerceIn(1, 100),
                    cursor = cursor?.trim()?.takeIf { it.isNotBlank() }
                )
            }
        ) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val list = res.data.dataAsArray("transactions", "items", "data")
                val records = list.mapNotNull { el ->
                    val obj = el.asJsonObjectOrNull() ?: return@mapNotNull null
                    val txId = obj.stringOrEmpty("transaction_id")
                        .ifBlank { obj.stringOrEmpty("id") }
                        .ifBlank { obj.stringOrEmpty("txn_ref_id") }
                    val reqId = obj.stringOrEmpty("request_id")
                        .ifBlank { obj.stringOrEmpty("partner_reference") }
                    val recordId = txId.ifBlank { reqId }
                    if (recordId.isBlank()) return@mapNotNull null
                    val billerName = obj.stringOrEmpty("biller_name")
                        .ifBlank { obj.stringOrEmpty("billerName") }
                        .ifBlank { obj.stringOrEmpty("biller_id") }
                        .ifBlank { "BBPS Bill Payment" }
                    val consumerVal = obj.stringOrEmpty("consumer_number")
                        .ifBlank { obj.stringOrEmpty("account_number") }
                        .ifBlank { obj.stringOrEmpty("mobile_number") }
                    val subtitle = listOfNotNull(
                        consumerVal.takeIf { it.isNotBlank() },
                        reqId.takeIf { it.isNotBlank() }?.let { "Ref: $it" }
                    ).joinToString(" • ").ifBlank { "BBPS Ref: $recordId" }
                    val record = Merchant247TransactionRecord(
                        id = recordId,
                        serviceType = Merchant247ServiceType.BBPS,
                        title = billerName,
                        subtitle = subtitle,
                        amount = obj.doubleOrNull("amount") ?: obj.doubleOrNull("bill_amount") ?: 0.0,
                        status = extractAuthoritativeStatus(obj),
                        transactionId = txId.ifBlank { recordId },
                        partnerReference = reqId,
                        message = obj.stringOrEmpty("message").ifBlank { obj.stringOrEmpty("remarks") }
                    )
                    transactionStore.upsert(record)
                    record
                }
                Merchant247Result.Success(records, res.data.message, res.httpCode)
            }
        }
    }

    suspend fun refreshBbpsTransactionStatus(searchQuery: String): Merchant247Result<Merchant247TxStatus> {
        val clean = searchQuery.trim()
        if (clean.isBlank()) return Merchant247Result.Error("Missing transaction reference.")
        return when (val res = executeAuthenticated { svc, auth -> svc.getBbpsTransactions(auth, search = clean, perPage = 15) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val list = res.data.dataAsArray("transactions", "items", "data")
                val objects = list.mapNotNull { it.asJsonObjectOrNull() }
                val match = objects.firstOrNull { obj ->
                    obj.stringOrEmpty("id").equals(clean, ignoreCase = true) ||
                        obj.stringOrEmpty("transaction_id").equals(clean, ignoreCase = true) ||
                        obj.stringOrEmpty("request_id").equals(clean, ignoreCase = true) ||
                        obj.stringOrEmpty("txn_ref_id").equals(clean, ignoreCase = true) ||
                        obj.stringOrEmpty("biller_reference").equals(clean, ignoreCase = true)
                } ?: objects.singleOrNull()
                    ?: return Merchant247Result.Error("Transaction not found yet in BBPS ledger.")
                val status = extractAuthoritativeStatus(match)
                val txId = match.stringOrEmpty("transaction_id")
                    .ifBlank { match.stringOrEmpty("id") }
                    .ifBlank { match.stringOrEmpty("txn_ref_id") }
                transactionStore.updateStatus(clean, status, res.data.message, txId)
                Merchant247Result.Success(status, res.data.message, res.httpCode)
            }
        }
    }

    // --- Service 3: High Commission BBPS (Offline BBPS) ---

    suspend fun getOfflineBbpsCategories(): Merchant247Result<List<OfflineBbpsCategory>> {
        return when (val res = executeAuthenticated { svc, auth -> svc.getOfflineBbpsCategories(auth) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val items = res.data.dataAsArray().mapNotNull { el ->
                    val obj = el.asJsonObjectOrNull() ?: return@mapNotNull null
                    val id = obj.intOrNull("id") ?: return@mapNotNull null
                    val name = obj.stringOrEmpty("name")
                    if (name.isBlank()) null else OfflineBbpsCategory(
                        id = id,
                        slug = obj.stringOrEmpty("slug"),
                        name = name,
                        serviceId = obj.intOrNull("service_id") ?: 0,
                        isActive = obj.booleanOrDefault("is_active", true)
                    )
                }.filter { it.isActive }
                Merchant247Result.Success(items, res.data.message, res.httpCode)
            }
        }
    }

    suspend fun getOfflineBbpsProviders(
        categoryId: Int? = null,
        search: String? = null
    ): Merchant247Result<List<OfflineBbpsProvider>> {
        return when (
            val res = executeAuthenticated { svc, auth ->
                svc.getOfflineBbpsProviders(
                    authorization = auth,
                    categoryId = categoryId,
                    search = search?.trim()?.takeIf { it.isNotBlank() }
                )
            }
        ) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val providers = res.data.dataAsArray("providers", "items", "data").mapNotNull { el ->
                    val obj = el.asJsonObjectOrNull() ?: return@mapNotNull null
                    val id = obj.intOrNull("id") ?: obj.intOrNull("provider_id") ?: return@mapNotNull null
                    val name = obj.stringOrEmpty("name").ifBlank { obj.stringOrEmpty("provider_name") }
                    if (name.isBlank()) null else OfflineBbpsProvider(
                        id = id,
                        name = name,
                        categoryId = obj.intOrNull("category_id") ?: categoryId ?: 0,
                        categoryName = obj.stringOrEmpty("category_name"),
                        logoUrl = extractLogoUrl(obj)
                    )
                }
                Merchant247Result.Success(providers, res.data.message, res.httpCode)
            }
        }
    }

    suspend fun getOfflineBbpsProviderParams(providerId: Int): Merchant247Result<OfflineBbpsProviderParams> {
        if (providerId < 1) return Merchant247Result.Error("Select a valid provider.")
        return when (val res = executeAuthenticated { svc, auth -> svc.getOfflineBbpsProviderParams(auth, providerId) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val obj = res.data.dataAsObject() ?: JsonObject()
                val fetchReqRaw = obj.get("fetch_requirement") ?: obj.get("fetchRequirement")
                val fetchRequired = when {
                    fetchReqRaw == null || fetchReqRaw.isJsonNull -> true
                    fetchReqRaw.isJsonPrimitive && fetchReqRaw.asJsonPrimitive.isBoolean -> fetchReqRaw.asBoolean
                    fetchReqRaw.isJsonPrimitive && fetchReqRaw.asJsonPrimitive.isNumber -> fetchReqRaw.asInt == 1
                    else -> fetchReqRaw.asString.equals("1", true) || fetchReqRaw.asString.equals("true", true)
                }
                val paramsCandidate = obj.get("customer_params")
                    ?: obj.get("customerParams")
                    ?: obj.get("params")
                    ?: obj.get("parameters")
                    ?: obj.get("input_params")
                val paramsArr = when {
                    paramsCandidate == null || paramsCandidate.isJsonNull -> JsonArray()
                    paramsCandidate.isJsonArray -> paramsCandidate.asJsonArray
                    paramsCandidate.isJsonPrimitive && paramsCandidate.asJsonPrimitive.isString ->
                        runCatching { JsonParser.parseString(paramsCandidate.asString) }.getOrNull()
                            ?.takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()
                    else -> JsonArray()
                }
                val specs = paramsArr.mapNotNull { el ->
                    val p = el.asJsonObjectOrNull() ?: return@mapNotNull null
                    val name = p.stringOrEmpty("name")
                        .ifBlank { p.stringOrEmpty("param_name") }
                        .ifBlank { p.stringOrEmpty("paramName") }
                        .ifBlank { p.stringOrEmpty("key") }
                    if (name.isBlank()) null else OfflineBbpsParamSpec(
                        name = name,
                        displayName = p.stringOrEmpty("display_name")
                            .ifBlank { p.stringOrEmpty("displayName") }
                            .ifBlank { p.stringOrEmpty("label") }
                            .ifBlank { name },
                        required = p.booleanOrDefault("required", true),
                        regex = p.stringOrEmpty("regex").ifBlank { p.stringOrEmpty("regEx") }.takeIf { it.isNotBlank() },
                        minLength = (p.intOrNull("min_length") ?: p.intOrNull("minLength"))?.takeIf { it > 0 },
                        maxLength = (p.intOrNull("max_length") ?: p.intOrNull("maxLength"))?.takeIf { it > 0 },
                        dataType = p.stringOrEmpty("data_type")
                            .ifBlank { p.stringOrEmpty("dataType") }
                            .ifBlank { p.stringOrEmpty("type") }
                            .ifBlank { "ALPHANUMERIC" }
                            .uppercase(),
                        options = extractParamOptionsList(p)
                    )
                }
                Merchant247Result.Success(
                    OfflineBbpsProviderParams(
                        providerId = providerId,
                        fetchRequired = fetchRequired,
                        customerParams = specs
                    ),
                    message = res.data.message,
                    httpCode = res.httpCode
                )
            }
        }
    }

    suspend fun fetchOfflineBbpsBill(
        providerId: Int,
        customerParams: List<Pair<String, String>>
    ): Merchant247Result<OfflineBbpsBillFetchResult> {
        if (providerId < 1) return Merchant247Result.Error("Select a valid provider.")
        // OpenAPI rule: Offline BBPS `customer_params` MUST be an array of { "name", "value" } objects.
        val paramsArr = JsonArray().apply {
            customerParams.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) {
                    add(
                        JsonObject().apply {
                            addProperty("name", k.trim())
                            addProperty("value", v.trim())
                        }
                    )
                }
            }
        }
        if (paramsArr.size() == 0) {
            return Merchant247Result.Error("Enter the required customer parameter before fetching the bill.")
        }
        val payload = JsonObject().apply {
            addProperty("provider_id", providerId)
            add("customer_params", paramsArr)
        }
        return when (val res = executeAuthenticated { svc, auth -> svc.fetchOfflineBbpsBill(auth, payload.toJsonRequestBody()) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val obj = res.data.dataAsObject() ?: return Merchant247Result.Error("Empty offline BBPS bill fetch response.")
                Merchant247Result.Success(
                    OfflineBbpsBillFetchResult(
                        providerId = providerId,
                        customerName = obj.stringOrEmpty("customer_name")
                            .ifBlank { obj.stringOrEmpty("customerName") }
                            .ifBlank { obj.stringOrEmpty("name") },
                        billAmount = obj.doubleOrNull("bill_amount") ?: obj.doubleOrNull("amount"),
                        dueDate = Merchant247Validators.sanitizeBillDate(
                            obj.stringOrEmpty("due_date").ifBlank { obj.stringOrEmpty("dueDate") }
                        ),
                        billNumber = obj.stringOrEmpty("bill_number")
                            .ifBlank { obj.stringOrEmpty("billNumber") }
                            .ifBlank { obj.stringOrEmpty("number") },
                        referenceId = obj.stringOrEmpty("reference_id").takeIf { it.isNotBlank() }
                    ),
                    message = res.data.message,
                    httpCode = res.httpCode
                )
            }
        }
    }

    suspend fun payOfflineBbpsBill(
        providerId: Int,
        providerName: String,
        customerParams: List<Pair<String, String>>,
        amount: Double,
        referenceId: String? = null,
        latitude: String,
        longitude: String,
        idempotencyKey: String = Merchant247Validators.generateIdempotencyKey("OBBPS")
    ): Merchant247Result<OfflineBbpsPaymentResult> {
        val cleanLat = latitude.trim()
        val cleanLng = longitude.trim()
        val cleanIdemp = idempotencyKey.trim()
        Merchant247Validators.validateOfflineBbpsPayment(
            providerId = providerId,
            amount = amount,
            latitude = cleanLat,
            longitude = cleanLng,
            idempotencyKey = cleanIdemp
        )?.let { return Merchant247Result.Error(it) }

        val paramsArr = JsonArray().apply {
            customerParams.forEach { (k, v) ->
                if (k.isNotBlank()) {
                    add(
                        JsonObject().apply {
                            addProperty("name", k.trim())
                            addProperty("value", v.trim())
                        }
                    )
                }
            }
        }
        val payload = JsonObject().apply {
            addProperty("provider_id", providerId)
            add("customer_params", paramsArr)
            addProperty("amount", amount)
            referenceId?.trim()?.takeIf { it.isNotBlank() }?.let { addProperty("reference_id", it) }
            addProperty("latitude", cleanLat)
            addProperty("longitude", cleanLng)
            addProperty("idempotency_key", cleanIdemp)
        }

        return when (val res = executeAuthenticated { svc, auth -> svc.payOfflineBbpsBill(auth, payload.toJsonRequestBody()) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val obj = res.data.dataAsObject()
                val txObj = obj?.get("transaction")?.asJsonObjectOrNull() ?: obj
                val clientId = txObj?.stringOrEmpty("client_id")
                    ?.ifBlank { obj?.stringOrEmpty("client_id").orEmpty() }
                    .orEmpty()
                    .ifBlank { cleanIdemp.take(64) }
                val txId = txObj?.stringOrEmpty("transaction_id")
                    ?.ifBlank { txObj.stringOrEmpty("id") }
                    .orEmpty()
                val status = extractAuthoritativeStatus(obj)
                val result = OfflineBbpsPaymentResult(
                    clientId = clientId,
                    transactionId = txId,
                    providerId = providerId,
                    status = status,
                    amount = amount,
                    message = res.data.message
                )
                transactionStore.upsert(
                    Merchant247TransactionRecord(
                        id = txId.ifBlank { clientId },
                        serviceType = Merchant247ServiceType.HIGH_COMMISSION_BBPS,
                        title = providerName.ifBlank { "Provider #$providerId" },
                        subtitle = "Client ID: $clientId",
                        amount = amount,
                        status = status,
                        transactionId = txId,
                        offlineClientId = clientId,
                        message = res.data.message
                    )
                )
                Merchant247Result.Success(result, res.data.message, res.httpCode)
            }
        }
    }

    suspend fun checkOfflineBbpsStatus(clientId: String): Merchant247Result<OfflineBbpsPaymentResult> {
        val cleanClientId = clientId.trim()
        if (cleanClientId.isBlank() || cleanClientId.length > 64) {
            return Merchant247Result.Error("Provide a valid offline BBPS client_id (max 64 characters).")
        }
        val payload = JsonObject().apply { addProperty("client_id", cleanClientId) }
        return when (val res = executeAuthenticated { svc, auth -> svc.getOfflineBbpsBillStatus(auth, payload.toJsonRequestBody()) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val obj = res.data.dataAsObject()
                val status = extractAuthoritativeStatus(obj)
                val txId = obj?.stringOrEmpty("transaction_id").orEmpty().ifBlank { obj?.stringOrEmpty("id").orEmpty() }
                val result = OfflineBbpsPaymentResult(
                    clientId = cleanClientId,
                    transactionId = txId,
                    providerId = obj?.intOrNull("provider_id") ?: 0,
                    status = status,
                    amount = obj?.doubleOrNull("amount") ?: 0.0,
                    message = res.data.message
                )
                transactionStore.updateStatus(cleanClientId, status, res.data.message, txId)
                Merchant247Result.Success(result, res.data.message, res.httpCode)
            }
        }
    }

    // --- Service 4: CIBIL Report ---

    suspend fun getCibilQuote(): Merchant247Result<CibilQuote> {
        return when (val res = executeAuthenticated { svc, auth -> svc.getCibilQuote(auth) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val obj = res.data.dataAsObject() ?: return Merchant247Result.Error("Empty CIBIL quote response.")
                val amount = obj.doubleOrNull("total_debit_amount_rupees")
                    ?: obj.doubleOrNull("charge_rupees")
                    ?: 0.0
                val consentVersion = obj.stringOrEmpty("consent_version")
                    .ifBlank { Merchant247Validators.REQUIRED_CIBIL_CONSENT_VERSION }
                val consentText = obj.stringOrEmpty("consent_text")
                    .ifBlank { "I hereby authorize FinMoney and its bureau partner to fetch my CIBIL credit information report using my PAN, DOB, and mobile number." }
                Merchant247Result.Success(
                    CibilQuote(
                        totalDebitAmountRupees = amount,
                        consentVersion = consentVersion,
                        consentText = consentText
                    ),
                    message = res.data.message,
                    httpCode = res.httpCode
                )
            }
        }
    }

    suspend fun fetchCibilReport(
        request: CibilFetchRequest,
        idempotencyKey: String = Merchant247Validators.generateIdempotencyKey("CIBIL")
    ): Merchant247Result<CibilReportResult> {
        Merchant247Validators.validateCibilFetch(request)?.let {
            return Merchant247Result.Error(it)
        }

        val payload = JsonObject().apply {
            addProperty("full_name", request.fullName.trim())
            addProperty("dob", request.dob.trim())
            addProperty("pan", request.pan.trim().uppercase())
            addProperty("mobile", request.mobile.trim())
            addProperty("address", request.address.trim())
            addProperty("pincode", request.pincode.trim())
            addProperty("consent", true)
            addProperty("consent_version", request.consentVersion.trim())
        }

        return when (
            val res = executeAuthenticated { svc, auth ->
                svc.fetchCibilReport(auth, idempotencyKey.trim(), payload.toJsonRequestBody())
            }
        ) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val parsed = parseCibilResult(res.data)
                transactionStore.upsert(
                    Merchant247TransactionRecord(
                        id = parsed.transactionId.ifBlank { idempotencyKey.take(64) },
                        serviceType = Merchant247ServiceType.CIBIL_REPORT,
                        title = "CIBIL Report • ${request.fullName.trim()}",
                        subtitle = parsed.creditScore?.let { "Score: $it" } ?: "Tx: ${parsed.transactionId}",
                        amount = parsed.totalDebitAmountRupees ?: parsed.chargeRupees ?: 0.0,
                        status = parsed.status,
                        transactionId = parsed.transactionId,
                        message = parsed.message
                    )
                )
                Merchant247Result.Success(parsed, res.data.message, res.httpCode)
            }
        }
    }

    suspend fun checkCibilStatus(transactionId: String): Merchant247Result<CibilReportResult> {
        val cleanTxId = transactionId.trim()
        if (cleanTxId.isBlank() || cleanTxId.length > 64) {
            return Merchant247Result.Error("Provide a valid CIBIL transaction_id (max 64 characters).")
        }
        val payload = JsonObject().apply { addProperty("transaction_id", cleanTxId) }
        return when (val res = executeAuthenticated { svc, auth -> svc.getCibilStatus(auth, payload.toJsonRequestBody()) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val parsed = parseCibilResult(res.data, fallbackTxId = cleanTxId)
                transactionStore.updateStatus(cleanTxId, parsed.status, parsed.message, parsed.transactionId)
                Merchant247Result.Success(parsed, res.data.message, res.httpCode)
            }
        }
    }

    // --- Envelope & Parsing Helpers ---

    private data class ParsedEnvelope(
        val httpCode: Int,
        val status: Boolean,
        val message: String,
        val dataElement: JsonElement?,
        val rootObject: JsonObject? = null
    ) {
        fun dataAsObject(): JsonObject? {
            val el = dataElement ?: return null
            if (el.isJsonObject) return el.asJsonObject
            if (el.isJsonPrimitive && el.asJsonPrimitive.isString) {
                return runCatching { JsonParser.parseString(el.asString) }.getOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
            }
            return null
        }

        fun dataAsArray(vararg nestedKeys: String): JsonArray {
            val el = dataElement ?: return JsonArray()
            if (el.isJsonArray) return el.asJsonArray
            val obj = dataAsObject() ?: return JsonArray()
            for (key in nestedKeys) {
                val candidate = obj.get(key)
                if (candidate != null && candidate.isJsonArray) return candidate.asJsonArray
            }
            // Fallback: find first array property
            for (entry in obj.entrySet()) {
                if (entry.value.isJsonArray) return entry.value.asJsonArray
            }
            return JsonArray()
        }
    }

    private fun parseJsonElementResilient(raw: String): JsonElement? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val first = runCatching { JsonParser.parseString(trimmed) }.getOrNull() ?: return null
        if (first.isJsonPrimitive && first.asJsonPrimitive.isString) {
            val inner = first.asString.trim()
            if (inner.startsWith("{") || inner.startsWith("[")) {
                return runCatching { JsonParser.parseString(inner) }.getOrNull() ?: first
            }
        }
        return first
    }

    private fun parseEnvelope(response: Response<ResponseBody>): Merchant247Result<ParsedEnvelope> {
        val httpCode = response.code()
        val rawBody = if (response.isSuccessful) {
            response.body()?.string().orEmpty()
        } else {
            response.errorBody()?.string().orEmpty()
        }

        val parsedEl = parseJsonElementResilient(rawBody)
        val root = parsedEl?.asJsonObjectOrNull()
        val deepUpstreamMessage = BbpsErrorMessages.extractUpstreamMessage(root)
        val serverMessage = deepUpstreamMessage
            ?: root?.stringOrEmpty("message").orEmpty()
                .ifBlank { root?.stringOrEmpty("error").orEmpty() }
                .ifBlank {
                    if (!response.isSuccessful && rawBody.isNotBlank() && !rawBody.trimStart().startsWith("<")) {
                        rawBody.trim().take(220)
                    } else ""
                }
        val fieldErrors = extractValidationErrors(root)

        if (!response.isSuccessful) {
            val friendly = when (httpCode) {
                401 -> when {
                    config.isBackendProxyMode && serverMessage.contains("unauthorized proxy", ignoreCase = true) ->
                        "Unauthorized proxy request (401). Sign in with Google, or verify MERCHANT247_PROXY_TOKEN matches your proxy server and redeploy the proxy."
                    serverMessage.isNotBlank() -> serverMessage
                    else -> "Unauthorized (401). Check your Merchant247 credentials or backend proxy authentication."
                }
                403 -> {
                    val gatewayHost = runCatching { java.net.URI(config.normalizedBaseUrl).host.orEmpty() }.getOrDefault("")
                    val viaLabel = if (gatewayHost.isNotBlank()) " via $gatewayHost" else ""
                    if (serverMessage.contains("ip", ignoreCase = true) || serverMessage.contains("allow", ignoreCase = true)) {
                        "Access denied (403$viaLabel): $serverMessage — Check Merchant247 Developer Settings -> Whitelisted IPs."
                    } else {
                        serverMessage.ifBlank { "Forbidden (403$viaLabel). Verify server IP allowlist and that this service is active." }
                    }
                }
                else -> BbpsErrorMessages.formatHttpErrorMessage(
                    httpCode = httpCode,
                    upstreamMessage = serverMessage,
                    fieldErrors = fieldErrors,
                    rawFallback = rawBody
                )
            }
            return Merchant247Result.Error(
                message = friendly,
                httpCode = httpCode,
                fieldErrors = fieldErrors
            )
        }

        val outerStatus = root?.booleanOrDefault("status", true) ?: true
        if (!outerStatus) {
            val message = BbpsErrorMessages.formatHttpErrorMessage(
                httpCode = httpCode,
                upstreamMessage = serverMessage,
                fieldErrors = fieldErrors,
                rawFallback = rawBody
            )
            return Merchant247Result.Error(
                message = if (BbpsErrorMessages.isGenericMessage(serverMessage) && message.contains("(HTTP 200)")) {
                    serverMessage.ifBlank { "The biller service rejected this request. Please verify your details or try again shortly." }
                } else {
                    message
                },
                httpCode = httpCode,
                fieldErrors = fieldErrors
            )
        }

        // Some NPCI endpoints return raw JSON object/array directly without a nested "data" envelope.
        val dataNode = when {
            root != null && root.has("data") -> root.get("data")
            root != null -> root
            parsedEl != null && parsedEl.isJsonArray -> parsedEl
            else -> null
        }

        return Merchant247Result.Success(
            data = ParsedEnvelope(
                httpCode = httpCode,
                status = outerStatus,
                message = serverMessage,
                dataElement = dataNode,
                rootObject = root
            ),
            message = serverMessage,
            httpCode = httpCode
        )
    }

    private fun extractValidationErrors(root: JsonObject?): Map<String, List<String>> {
        val errObj = root?.get("errors")?.asJsonObjectOrNull() ?: return emptyMap()
        val map = linkedMapOf<String, List<String>>()
        for ((key, value) in errObj.entrySet()) {
            val list = when {
                value.isJsonArray -> value.asJsonArray.mapNotNull { it.asStringOrNull() }
                value.isJsonPrimitive -> listOf(value.asString)
                else -> emptyList()
            }
            if (list.isNotEmpty()) map[key] = list
        }
        return map
    }

    private fun extractAuthoritativeStatus(dataObj: JsonObject?): Merchant247TxStatus {
        if (dataObj == null) return Merchant247TxStatus.UNKNOWN
        val direct = dataObj.stringOrEmpty("transaction_status")
            .ifBlank { dataObj.stringOrEmpty("status") }
        if (direct.isNotBlank()) return Merchant247TxStatus.fromWire(direct)
        val nestedTx = dataObj.get("transaction")?.asJsonObjectOrNull()
        val nestedStatus = nestedTx?.stringOrEmpty("transaction_status")
            ?.ifBlank { nestedTx.stringOrEmpty("status") }
            .orEmpty()
        return Merchant247TxStatus.fromWire(nestedStatus)
    }

    private fun parseRechargePlans(dataElement: JsonElement?, regionCode: String?): List<MobileRechargePlan> {
        val result = mutableListOf<MobileRechargePlan>()
        val wrapperKeys = setOf(
            "plans", "plan_list", "planlist", "plan_details", "plandetails",
            "records", "results", "offers", "roffer", "r_offer", "items",
            "list", "data", "response", "payload", "rplans", "categories",
            "all_plans", "allplans", "grouped_plans", "operator_plans",
            "available_plans", "bundles", "packs", "tariff", "tariffs",
            "data_plans", "recharge_plans", "plans_data"
        )
        val primitiveSkipKeys = setOf(
            "status", "status_code", "statuscode", "response_code", "code",
            "message", "msg", "operator", "operator_name", "operatorname",
            "operator_id", "operatorid", "circle", "circle_name", "circlename",
            "circle_code", "circlecode", "region", "region_name", "region_code",
            "regioncode", "number", "mobile", "tel", "error", "errors",
            "next_cursor", "nextcursor", "next_page_url", "count", "total"
        )
        val amountKeys = listOf(
            "rs", "amount", "price", "plan_amount", "planamount",
            "recharge_amount", "rechargeamount", "plan_price", "planprice",
            "plan_value", "planvalue", "mrp", "mrp_amount", "denomination",
            "cost", "tariff", "value", "face_value", "facevalue",
            "amount_rs", "amount_inr", "price_inr", "rs_value", "amt", "inr",
            "net_amount", "payable_amount", "plan_mrp"
        )
        val validityKeys = listOf(
            "validity", "valid", "duration", "plan_validity", "planvalidity",
            "validity_days", "validitydays", "days", "period"
        )
        val descKeys = listOf(
            "desc", "description", "benefit", "benefits", "details",
            "plan_description", "plandescription", "long_description",
            "short_description", "summary", "plan_name", "planname",
            "data_benefit", "remark", "remarks", "text", "talktime", "title", "name"
        )
        val categoryKeys = listOf(
            "category", "category_name", "categoryname", "plan_category",
            "plan_type", "plantype", "type", "group", "tab", "title", "name"
        )
        val currencyAmountRegex = Regex("""(\d+(?:,\d{3})*(?:\.\d{1,2})?)""")
        val numericPriceKeyRegex = Regex("""^[1-9]\d{1,4}$""")

        fun parseAmountValue(el: JsonElement?): Double? {
            if (el == null || el.isJsonNull || !el.isJsonPrimitive) return null
            val prim = el.asJsonPrimitive
            if (prim.isNumber) return runCatching { prim.asDouble }.getOrNull()?.takeIf { it > 0.0 }
            if (prim.isString) {
                val clean = prim.asString.trim()
                if (clean.isBlank()) return null
                // Avoid turning validity strings like "28 days" into amounts when using heuristic lookup
                if (clean.contains("day", ignoreCase = true) ||
                    clean.contains("month", ignoreCase = true) ||
                    clean.contains("gb", ignoreCase = true) ||
                    clean.contains("mb", ignoreCase = true)
                ) return null
                val stripped = clean
                    .replace("₹", "")
                    .replace("INR", "", ignoreCase = true)
                    .replace("Rs.", "", ignoreCase = true)
                    .replace("Rs", "", ignoreCase = true)
                    .replace("/-", "")
                    .replace(",", "")
                    .trim()
                return stripped.toDoubleOrNull()?.takeIf { it > 0.0 }
                    ?: currencyAmountRegex.find(stripped)?.groupValues?.getOrNull(1)
                        ?.replace(",", "")?.toDoubleOrNull()?.takeIf { it > 0.0 && stripped.length <= 12 }
            }
            return null
        }

        fun JsonObject.valueIgnoreCase(candidates: List<String>): JsonElement? {
            for (cand in candidates) {
                get(cand)?.takeIf { !it.isJsonNull }?.let { return it }
            }
            val lowerMap = entrySet().associateBy({ it.key.lowercase() }, { it.value })
            for (cand in candidates) {
                lowerMap[cand]?.takeIf { !it.isJsonNull }?.let { return it }
            }
            return null
        }

        fun JsonObject.stringIgnoreCase(candidates: List<String>): String {
            val el = valueIgnoreCase(candidates) ?: return ""
            return if (el.isJsonPrimitive) runCatching { el.asString.trim() }.getOrDefault("") else ""
        }

        fun extractPlanFromObject(obj: JsonObject, fallbackCategory: String): MobileRechargePlan? {
            val directAmount = amountKeys.firstNotNullOfOrNull { key ->
                obj.valueIgnoreCase(listOf(key))?.let { parseAmountValue(it) }
            }
            val amount = directAmount ?: obj.entrySet().firstNotNullOfOrNull { (k, v) ->
                val lk = k.lowercase()
                if (lk.contains("amount") || lk.contains("price") || lk.contains("mrp") ||
                    lk.contains("tariff") || lk == "rs" || lk.startsWith("rs_") || lk.endsWith("_rs")
                ) parseAmountValue(v) else null
            } ?: return null

            val validity = obj.stringIgnoreCase(validityKeys).ifBlank { "Standard validity" }
            val rawDesc = obj.stringIgnoreCase(descKeys)
            val dataBenefit = obj.stringIgnoreCase(listOf("data_benefit", "data", "daily_data"))
            val desc = when {
                rawDesc.isNotBlank() && dataBenefit.isNotBlank() &&
                    !rawDesc.contains(dataBenefit, ignoreCase = true) &&
                    !rawDesc.equals(dataBenefit, ignoreCase = true) -> "$dataBenefit • $rawDesc"
                rawDesc.isNotBlank() -> rawDesc
                dataBenefit.isNotBlank() -> dataBenefit
                else -> "Prepaid recharge plan"
            }
            val itemCategory = obj.stringIgnoreCase(categoryKeys)
            val resolvedCategory = when {
                fallbackCategory.isNotBlank() &&
                    !fallbackCategory.equals("Plans", ignoreCase = true) &&
                    !fallbackCategory.equals("Popular", ignoreCase = true) -> fallbackCategory
                itemCategory.isNotBlank() -> itemCategory
                else -> fallbackCategory.ifBlank { "Plans" }
            }
            return MobileRechargePlan(
                amount = amount,
                validity = validity,
                description = desc,
                category = resolvedCategory,
                regionCode = regionCode
            )
        }

        fun visitNode(element: JsonElement?, categoryLabel: String, depth: Int) {
            if (element == null || element.isJsonNull || depth > 7) return
            when {
                element.isJsonPrimitive && element.asJsonPrimitive.isString -> {
                    val text = element.asString.trim()
                    if (text.startsWith("{") || text.startsWith("[")) {
                        val parsed = runCatching { JsonParser.parseString(text) }.getOrNull()
                        if (parsed != null && (parsed.isJsonObject || parsed.isJsonArray)) {
                            visitNode(parsed, categoryLabel, depth + 1)
                        }
                    }
                }
                element.isJsonArray -> {
                    element.asJsonArray.forEach { el ->
                        val obj = el.asJsonObjectOrNull() ?: return@forEach
                        val hasNestedWrapper = obj.entrySet().any { (k, v) ->
                            k.lowercase() in wrapperKeys && (
                                v.isJsonArray || v.isJsonObject ||
                                    (v.isJsonPrimitive && v.asJsonPrimitive.isString &&
                                        v.asString.trimStart().let { it.startsWith("{") || it.startsWith("[") })
                                )
                        }
                        val plan = if (hasNestedWrapper) null else extractPlanFromObject(obj, categoryLabel)
                        if (plan != null) {
                            result.add(plan)
                        } else {
                            // Handle arrays of category wrapper objects e.g. [{ "category": "Unlimited", "plans": [...] }]
                            val nestedCat = obj.stringIgnoreCase(categoryKeys).ifBlank { categoryLabel }
                            for ((k, v) in obj.entrySet()) {
                                val lk = k.lowercase()
                                if (v.isJsonPrimitive && lk in primitiveSkipKeys) continue
                                if (v.isJsonArray || v.isJsonObject || (v.isJsonPrimitive && v.asJsonPrimitive.isString && v.asString.trimStart().let { it.startsWith("{") || it.startsWith("[") })) {
                                    val nextCat = if (lk in wrapperKeys) nestedCat else k
                                    visitNode(v, nextCat, depth + 1)
                                }
                            }
                        }
                    }
                }
                element.isJsonObject -> {
                    val obj = element.asJsonObject
                    val wrapperKeyNames = mutableSetOf<String>()
                    val wrapperEntries = obj.entrySet().filter { (k, v) ->
                        k.lowercase() in wrapperKeys && (
                            v.isJsonArray || v.isJsonObject ||
                                (v.isJsonPrimitive && v.asJsonPrimitive.isString &&
                                    v.asString.trimStart().let { it.startsWith("{") || it.startsWith("[") })
                            )
                    }
                    if (wrapperEntries.isNotEmpty()) {
                        for ((k, child) in wrapperEntries) {
                            wrapperKeyNames.add(k)
                            visitNode(child, categoryLabel, depth + 1)
                        }
                    }
                    // Otherwise (or in addition, for sibling category maps like "Plans" + "TopUp") recurse into remaining entries
                    val singlePlan = if (wrapperKeyNames.isEmpty()) extractPlanFromObject(obj, categoryLabel) else null
                    if (singlePlan != null && obj.entrySet().none { it.value.isJsonArray || it.value.isJsonObject }) {
                        result.add(singlePlan)
                        return
                    }
                    for ((key, value) in obj.entrySet()) {
                        if (key in wrapperKeyNames) continue
                        val lower = key.lowercase()
                        if (value.isJsonPrimitive && lower in primitiveSkipKeys) continue
                        if (value.isJsonPrimitive && value.asJsonPrimitive.isString && numericPriceKeyRegex.matches(key)) {
                            val desc = value.asString.trim()
                            val amt = key.toDoubleOrNull()
                            if (amt != null && amt > 0.0 && desc.length >= 8 && desc.any { it.isLetter() }) {
                                result.add(
                                    MobileRechargePlan(
                                        amount = amt,
                                        validity = "Standard validity",
                                        description = desc,
                                        category = categoryLabel.ifBlank { "Plans" },
                                        regionCode = regionCode
                                    )
                                )
                                continue
                            }
                        }
                        val nextCategory = if (lower in wrapperKeys) categoryLabel else key
                        visitNode(value, nextCategory, depth + 1)
                    }
                }
            }
        }

        visitNode(dataElement, "Plans", 0)
        return result.distinctBy { "${it.amount}_${it.validity}_${it.description.take(24)}" }
    }

    private fun summarizePlanPayloadSchema(element: JsonElement?, depth: Int = 0): String {
        if (element == null || element.isJsonNull || depth > 2) return ""
        return when {
            element.isJsonObject -> {
                element.asJsonObject.entrySet().take(8).joinToString(", ") { (k, v) ->
                    val desc = when {
                        v.isJsonNull -> "null"
                        v.isJsonArray -> {
                            val arr = v.asJsonArray
                            val firstObj = arr.firstOrNull { it.isJsonObject }
                            if (firstObj != null && depth < 2) {
                                val sub = summarizePlanPayloadSchema(firstObj, depth + 1)
                                if (sub.isNotBlank()) "arr[${arr.size()}]{$sub}" else "arr[${arr.size()}]"
                            } else {
                                "arr[${arr.size()}]"
                            }
                        }
                        v.isJsonObject -> {
                            val sub = summarizePlanPayloadSchema(v, depth + 1)
                            if (sub.isNotBlank()) "obj{$sub}" else "obj"
                        }
                        v.isJsonPrimitive && v.asJsonPrimitive.isNumber -> "num"
                        v.isJsonPrimitive && v.asJsonPrimitive.isBoolean -> "bool"
                        else -> "str"
                    }
                    "$k:$desc"
                }
            }
            element.isJsonArray -> {
                val arr = element.asJsonArray
                val firstObj = arr.firstOrNull { it.isJsonObject }
                if (firstObj != null && depth < 2) {
                    val sub = summarizePlanPayloadSchema(firstObj, depth + 1)
                    if (sub.isNotBlank()) "arr[${arr.size()}]{$sub}" else "arr[${arr.size()}]"
                } else {
                    "arr[${arr.size()}]"
                }
            }
            else -> "primitive"
        }
    }

    private fun extractNextCursor(envelope: ParsedEnvelope): String? {
        fun cursorFromUrl(url: String): String? {
            if (url.isBlank()) return null
            val match = Regex("[?&]cursor=([^&]+)").find(url) ?: return null
            return runCatching {
                java.net.URLDecoder.decode(match.groupValues[1], "UTF-8")
            }.getOrDefault(match.groupValues[1]).trim().takeIf { it.isNotBlank() }
        }

        fun extractFromObject(obj: JsonObject?): String? {
            if (obj == null) return null
            val direct = obj.stringOrEmpty("next_cursor")
                .ifBlank { obj.stringOrEmpty("nextCursor") }
                .trim()
            if (direct.isNotBlank()) return direct

            for (nestedKey in listOf("meta", "pagination", "links")) {
                val nested = obj.get(nestedKey)?.asJsonObjectOrNull() ?: continue
                val nestedCursor = nested.stringOrEmpty("next_cursor")
                    .ifBlank { nested.stringOrEmpty("nextCursor") }
                    .trim()
                if (nestedCursor.isNotBlank()) return nestedCursor
                val nestedUrl = nested.stringOrEmpty("next_page_url")
                    .ifBlank { nested.stringOrEmpty("next") }
                cursorFromUrl(nestedUrl)?.let { return it }
            }

            val nextUrl = obj.stringOrEmpty("next_page_url")
                .ifBlank { obj.stringOrEmpty("nextPageUrl") }
            return cursorFromUrl(nextUrl)
        }

        return extractFromObject(envelope.dataAsObject())
            ?: extractFromObject(envelope.rootObject)
    }

    private fun extractJsonObjectChild(source: JsonObject, vararg keys: String): JsonObject? {
        for (key in keys) {
            val child = source.get(key) ?: continue
            if (child.isJsonNull) continue
            when {
                child.isJsonObject -> return child.asJsonObject
                child.isJsonPrimitive && child.asJsonPrimitive.isString -> {
                    parseJsonElementResilient(child.asString)?.asJsonObjectOrNull()?.let { return it }
                }
            }
        }
        return null
    }

    private fun unwrapBillFetchContainer(rootObj: JsonObject): JsonObject {
        val candidates = listOf(
            "billFetchResponse",
            "bill_fetch_response",
            "fetch_response",
            "fetchResponse",
            "response",
            "bill",
            "data"
        )
        var current = rootObj
        repeat(3) {
            val childObj = extractJsonObjectChild(current, *candidates.toTypedArray()) ?: return current
            current = childObj
        }
        return current
    }

    private fun extractNpciErrorMessage(fetchContainer: JsonObject, rootObj: JsonObject): String? {
        fun findErrorIn(obj: JsonObject): String? {
            val responseCode = obj.stringOrEmpty("responseCode")
                .ifBlank { obj.stringOrEmpty("response_code") }
                .trim()
            val responseReason = obj.stringOrEmpty("responseReason")
                .ifBlank { obj.stringOrEmpty("response_reason") }
                .trim()
            val errorInfoEl = obj.get("errorInfo") ?: obj.get("error_info")
            val extractedErrorMsg = extractErrorInfoMessage(errorInfoEl)
                ?: obj.stringOrEmpty("errorMessage")
                    .ifBlank { obj.stringOrEmpty("error_message") }
                    .trim()
                    .takeIf { it.isNotBlank() }

            val isFailureCode = responseCode.isNotBlank() &&
                responseCode !in setOf("000", "0", "00", "200")
            val isFailureReason = responseReason.equals("FAILURE", ignoreCase = true) ||
                responseReason.equals("FAILED", ignoreCase = true) ||
                responseReason.equals("ERROR", ignoreCase = true)

            if (isFailureCode || isFailureReason || extractedErrorMsg != null) {
                val base = extractedErrorMsg
                    ?: responseReason.takeIf { it.isNotBlank() && !it.equals("FAILURE", true) && !it.equals("FAILED", true) }
                    ?: BbpsErrorMessages.extractUpstreamMessage(obj)?.takeIf { !BbpsErrorMessages.isGenericMessage(it) }
                if (!base.isNullOrBlank()) {
                    return if (responseCode.isNotBlank() && responseCode !in setOf("000", "0", "00", "200") && !base.contains(responseCode, ignoreCase = true)) {
                        "$base (code $responseCode)"
                    } else {
                        base
                    }
                }
                return if (responseCode.isNotBlank()) {
                    "Biller returned an error (code $responseCode). Please verify your details or try again shortly."
                } else {
                    "Unable to fetch bill from biller. Please check your entered details."
                }
            }
            return null
        }

        return findErrorIn(fetchContainer) ?: if (fetchContainer !== rootObj) findErrorIn(rootObj) else null
    }

    private fun extractErrorInfoMessage(el: JsonElement?): String? {
        if (el == null || el.isJsonNull) return null
        val resolved = if (el.isJsonPrimitive && el.asJsonPrimitive.isString) {
            parseJsonElementResilient(el.asString) ?: el
        } else {
            el
        }
        return when {
            resolved.isJsonPrimitive -> resolved.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() }
            resolved.isJsonArray -> resolved.asJsonArray.firstNotNullOfOrNull { extractErrorInfoMessage(it) }
            resolved.isJsonObject -> {
                val obj = resolved.asJsonObject
                val direct = obj.stringOrEmpty("errorMessage")
                    .ifBlank { obj.stringOrEmpty("error_message") }
                    .ifBlank { obj.stringOrEmpty("message") }
                    .ifBlank { obj.stringOrEmpty("description") }
                    .trim()
                if (direct.isNotBlank()) {
                    direct
                } else {
                    extractErrorInfoMessage(obj.get("error") ?: obj.get("errors"))
                }
            }
            else -> null
        }
    }

    private fun normalizeAdditionalInfoElement(raw: JsonElement?): JsonObject? {
        if (raw == null || raw.isJsonNull) return null
        val resolved = if (raw.isJsonPrimitive && raw.asJsonPrimitive.isString) {
            parseJsonElementResilient(raw.asString) ?: return null
        } else {
            raw
        }
        return when {
            resolved.isJsonArray -> JsonObject().apply { add("info", resolved.asJsonArray) }
            resolved.isJsonObject -> {
                val obj = resolved.asJsonObject
                if (obj.has("info")) {
                    val infoEl = obj.get("info")
                    val normalizedArr = when {
                        infoEl == null || infoEl.isJsonNull -> JsonArray()
                        infoEl.isJsonArray -> infoEl.asJsonArray
                        infoEl.isJsonObject -> JsonArray().apply { add(infoEl.asJsonObject) }
                        else -> JsonArray()
                    }
                    JsonObject().apply { add("info", normalizedArr) }
                } else if (obj.size() == 0) {
                    JsonObject().apply { add("info", JsonArray()) }
                } else if (obj.has("infoName") || obj.has("name")) {
                    JsonObject().apply {
                        add("info", JsonArray().apply { add(obj) })
                    }
                } else {
                    obj
                }
            }
            else -> null
        }
    }

    private fun parseAdditionalInfoItems(normalized: JsonObject?): List<BbpsAdditionalInfoItem> {
        if (normalized == null) return emptyList()
        val infoEl = normalized.get("info") ?: return emptyList()
        val list = mutableListOf<BbpsAdditionalInfoItem>()
        fun collect(el: JsonElement?) {
            if (el == null || el.isJsonNull) return
            when {
                el.isJsonArray -> el.asJsonArray.forEach { collect(it) }
                el.isJsonObject -> {
                    val obj = el.asJsonObject
                    val name = obj.stringOrEmpty("infoName")
                        .ifBlank { obj.stringOrEmpty("name") }
                        .ifBlank { obj.stringOrEmpty("key") }
                        .trim()
                    val value = obj.stringOrEmpty("infoValue")
                        .ifBlank { obj.stringOrEmpty("value") }
                        .trim()
                    if (name.isNotBlank() && value.isNotBlank()) {
                        list.add(BbpsAdditionalInfoItem(name = name, value = value))
                    }
                }
            }
        }
        collect(infoEl)
        return list
    }

    private fun unwrapBillerInfoObject(rootObj: JsonObject): JsonObject {
        val candidates = listOf(
            "biller",
            "billerInfo",
            "biller_info",
            "billerInfoResponse",
            "biller_details",
            "mdm",
            "mdm_data",
            "response",
            "info",
            "raw",
            "data"
        )
        var current = rootObj
        repeat(4) {
            var moved = false
            for (key in candidates) {
                val child = current.get(key)
                val childObj = when {
                    child == null || child.isJsonNull -> null
                    child.isJsonObject -> child.asJsonObject
                    child.isJsonArray && child.asJsonArray.size() > 0 -> child.asJsonArray[0].asJsonObjectOrNull()
                    child.isJsonPrimitive && child.asJsonPrimitive.isString ->
                        parseJsonElementResilient(child.asString)?.asJsonObjectOrNull()
                    else -> null
                }
                if (childObj != null) {
                    current = childObj
                    moved = true
                    break
                }
            }
            if (!moved) return current
        }
        return current
    }

    private fun parseNpciBillAmountRupees(
        billerResp: JsonObject?,
        fetchContainer: JsonObject,
        rootObj: JsonObject
    ): Double? {
        val npciRaw = billerResp?.stringOrEmpty("billAmount")?.trim()?.replace(",", "").orEmpty()
        if (npciRaw.isNotBlank()) {
            val numeric = npciRaw.toDoubleOrNull() ?: return null
            // NPCI BBPS `billerResponse.billAmount` is an integer string in paise (e.g. "10000" -> ₹100.00, "50" -> ₹0.50).
            return if (npciRaw.contains(".")) numeric else numeric / 100.0
        }

        val fallbackRaw = billerResp?.stringOrEmpty("amount")
            ?.ifBlank { fetchContainer.stringOrEmpty("bill_amount") }
            ?.ifBlank { fetchContainer.stringOrEmpty("amount") }
            ?.ifBlank { rootObj.stringOrEmpty("bill_amount") }
            ?.ifBlank { rootObj.stringOrEmpty("amount") }
            .orEmpty()
            .trim()
            .replace(",", "")
        if (fallbackRaw.isBlank()) return null
        return fallbackRaw.toDoubleOrNull()
    }

    private fun extractParamOptionsList(obj: JsonObject): List<String> {
        val optionKeys = listOf(
            "values", "possibleValues", "possible_values", "options",
            "dropdown", "dropdownValues", "dropdown_values", "enum",
            "enumValues", "enum_values", "allowedValues", "allowed_values",
            "valueList", "value_list", "listValues", "list_values",
            "defaultValues", "selectOptions", "select_options",
            "paramValues", "param_values", "optionList", "option_list"
        )
        val found = linkedSetOf<String>()
        fun collectOptionElement(el: JsonElement?) {
            if (el == null || el.isJsonNull) return
            when {
                el.isJsonArray -> el.asJsonArray.forEach { collectOptionElement(it) }
                el.isJsonObject -> {
                    val item = el.asJsonObject
                    val v = item.stringOrEmpty("value")
                        .ifBlank { item.stringOrEmpty("key") }
                        .ifBlank { item.stringOrEmpty("label") }
                        .ifBlank { item.stringOrEmpty("name") }
                        .ifBlank { item.stringOrEmpty("text") }
                        .ifBlank { item.stringOrEmpty("displayName") }
                        .trim()
                    if (v.isNotBlank()) found.add(v)
                }
                el.isJsonPrimitive && el.asJsonPrimitive.isString -> {
                    val raw = el.asString.trim()
                    if (raw.isBlank()) return
                    when {
                        raw.startsWith("[") -> {
                            parseJsonElementResilient(raw)?.let { if (it !== el) collectOptionElement(it) }
                        }
                        raw.contains("|") -> raw.split("|").map { it.trim() }.filter { it.isNotBlank() }.forEach { found.add(it) }
                        raw.contains(",") -> raw.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach { found.add(it) }
                        else -> found.add(raw)
                    }
                }
            }
        }
        for (k in optionKeys) {
            if (obj.has(k)) {
                collectOptionElement(obj.get(k))
                if (found.isNotEmpty()) break
            }
        }
        return found.toList()
    }

    private fun extractBbpsInputParams(source: JsonObject): List<BbpsInputParamSpec> {
        val collected = linkedMapOf<String, BbpsInputParamSpec>()

        fun parseSpecObject(obj: JsonObject) {
            val name = obj.stringOrEmpty("paramName")
                .ifBlank { obj.stringOrEmpty("param_name") }
                .ifBlank { obj.stringOrEmpty("name") }
                .ifBlank { obj.stringOrEmpty("displayName") }
                .ifBlank { obj.stringOrEmpty("display_name") }
                .trim()
            if (name.isNotBlank() && !collected.containsKey(name)) {
                val parsedOptions = extractParamOptionsList(obj)
                val regexStr = obj.stringOrEmpty("regEx")
                    .ifBlank { obj.stringOrEmpty("regex") }
                    .takeIf { it.isNotBlank() }
                collected[name] = BbpsInputParamSpec(
                    paramName = name,
                    dataType = obj.stringOrEmpty("dataType")
                        .ifBlank { obj.stringOrEmpty("data_type") }
                        .ifBlank { "ALPHANUMERIC" }
                        .uppercase(),
                    isOptional = obj.booleanOrDefault(
                        "isOptional",
                        obj.booleanOrDefault("is_optional", !obj.booleanOrDefault("required", true))
                    ),
                    minLength = (obj.intOrNull("minLength") ?: obj.intOrNull("min_length"))?.takeIf { it > 0 },
                    maxLength = (obj.intOrNull("maxLength") ?: obj.intOrNull("max_length"))?.takeIf { it > 0 },
                    regex = regexStr,
                    options = parsedOptions,
                    visibility = obj.stringOrEmpty("visibility")
                )
            }
        }

        val paramContainerKeys = listOf(
            "billerInputParams",
            "biller_input_params",
            "inputParams",
            "input_params",
            "input_parameters",
            "billerCustomerParams",
            "biller_customer_params",
            "customer_params",
            "customParams",
            "custom_params",
            "paramInfo",
            "param_info",
            "params",
            "fields"
        )

        fun visitParamNode(el: JsonElement?, depth: Int = 0) {
            if (el == null || el.isJsonNull || depth > 5) return
            when {
                el.isJsonPrimitive && el.asJsonPrimitive.isString -> {
                    parseJsonElementResilient(el.asString)?.let { if (it !== el) visitParamNode(it, depth + 1) }
                }
                el.isJsonArray -> {
                    el.asJsonArray.forEach { visitParamNode(it, depth + 1) }
                }
                el.isJsonObject -> {
                    val obj = el.asJsonObject
                    if (obj.has("paramName") || obj.has("param_name")) {
                        parseSpecObject(obj)
                    } else if (obj.has("name") && (obj.has("dataType") || obj.has("data_type") || obj.has("required") || obj.has("isOptional") || obj.has("minLength") || obj.has("maxLength") || obj.has("regex") || obj.has("regEx"))) {
                        parseSpecObject(obj)
                    } else {
                        for (k in paramContainerKeys) {
                            if (obj.has(k)) visitParamNode(obj.get(k), depth + 1)
                        }
                    }
                }
            }
        }

        for (key in paramContainerKeys) {
            if (source.has(key)) visitParamNode(source.get(key), 0)
        }
        return collected.values.toList()
    }

    private fun parseCibilResult(envelope: ParsedEnvelope, fallbackTxId: String = ""): CibilReportResult {
        val obj = envelope.dataAsObject()
        val txId = obj?.stringOrEmpty("transaction_id")?.ifBlank { fallbackTxId } ?: fallbackTxId
        val status = extractAuthoritativeStatus(obj)
        val reportEl = obj?.get("report")?.takeIf { !it.isJsonNull }
        val reportJson = reportEl?.let { gson.toJson(it) }
        val score = extractCreditScore(reportEl)
        val summary = when {
            score != null -> "CIBIL Credit Score: $score"
            status == Merchant247TxStatus.PENDING -> "Report is still being processed. Tap Check Status to refresh."
            status == Merchant247TxStatus.SUCCESS -> "Credit report fetched successfully."
            else -> envelope.message.ifBlank { "Status: ${status.label}" }
        }
        return CibilReportResult(
            transactionId = txId,
            status = status,
            creditScore = score,
            reportSummary = summary,
            rawReportJson = reportJson,
            replayed = obj?.booleanOrDefault("replayed", false) ?: false,
            chargeRupees = obj?.doubleOrNull("charge_rupees"),
            totalDebitAmountRupees = obj?.doubleOrNull("total_debit_amount_rupees"),
            message = envelope.message
        )
    }

    private fun extractCreditScore(element: JsonElement?): Int? {
        if (element == null || element.isJsonNull) return null
        if (element.isJsonObject) {
            val obj = element.asJsonObject
            for (key in listOf("credit_score", "creditScore", "score", "cibil_score", "cibilScore")) {
                val found = obj.intOrNull(key)
                if (found != null && found in 300..900) return found
            }
            for ((_, child) in obj.entrySet()) {
                val nested = extractCreditScore(child)
                if (nested != null) return nested
            }
        } else if (element.isJsonArray) {
            for (child in element.asJsonArray) {
                val nested = extractCreditScore(child)
                if (nested != null) return nested
            }
        }
        return null
    }

    private fun JsonObject.toJsonRequestBody(): RequestBody =
        gson.toJson(this).toRequestBody(jsonMediaType)

    private fun JsonElement.asJsonObjectOrNull(): JsonObject? =
        if (isJsonObject) asJsonObject else null

    private fun JsonElement.asStringOrNull(): String? =
        if (isJsonPrimitive) runCatching { asString }.getOrNull() else null

    private fun extractLogoUrl(obj: JsonObject): String {
        val directKeys = listOf(
            "logo_url", "logoUrl",
            "biller_logo", "billerLogo",
            "biller_logo_url", "billerLogoUrl",
            "brand_logo", "brandLogo",
            "provider_logo", "providerLogo",
            "operator_logo", "operatorLogo",
            "icon_url", "iconUrl",
            "image_url", "imageUrl",
            "logo_uri", "logoUri",
            "logo", "icon", "image"
        )
        for (key in directKeys) {
            val el = obj.get(key) ?: continue
            val normalized = normalizeLogoCandidate(el)
            if (normalized.isNotBlank()) return normalized
        }
        val nestedContainers = listOf("media", "branding", "assets")
        for (containerKey in nestedContainers) {
            val nested = obj.get(containerKey)?.asJsonObjectOrNull() ?: continue
            val found = extractLogoUrl(nested)
            if (found.isNotBlank()) return found
        }
        return ""
    }

    private fun normalizeLogoCandidate(el: JsonElement): String {
        if (el.isJsonNull) return ""
        val raw = when {
            el.isJsonPrimitive -> runCatching { el.asString }.getOrNull().orEmpty().trim()
            el.isJsonObject -> {
                val o = el.asJsonObject
                listOf("url", "href", "src", "png", "light", "logo_url", "image_url", "svg")
                    .firstNotNullOfOrNull { k ->
                        o.get(k)?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() }
                    }.orEmpty()
            }
            else -> ""
        }
        if (raw.isBlank() || raw.equals("null", ignoreCase = true) || raw.any { it.isWhitespace() }) {
            return ""
        }
        val normalized = BbpsBrandLogoResolver.normalizePartnerLogoUrl(raw)
        if (normalized.isNotBlank()) return normalized
        return when {
            raw.startsWith("https://", ignoreCase = true) -> BbpsBrandLogoResolver.enhanceLogoUrlForHd(raw)
            raw.startsWith("http://", ignoreCase = true) ->
                BbpsBrandLogoResolver.enhanceLogoUrlForHd("https://${raw.substring(7)}")
            raw.startsWith("//") -> BbpsBrandLogoResolver.enhanceLogoUrlForHd("https:$raw")
            else -> ""
        }
    }

    private fun JsonObject.stringOrEmpty(key: String): String {
        val el = get(key) ?: return ""
        if (el.isJsonNull) return ""
        return runCatching { el.asString }.getOrNull().orEmpty()
    }

    private fun JsonObject.intOrNull(key: String): Int? {
        val el = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        return runCatching { el.asInt }.getOrNull()
            ?: runCatching { el.asString.trim().toIntOrNull() }.getOrNull()
    }

    private fun JsonObject.longOrNull(key: String): Long? {
        val el = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        return runCatching { el.asLong }.getOrNull()
            ?: runCatching { el.asString.trim().toLongOrNull() }.getOrNull()
    }

    private fun JsonObject.doubleOrNull(key: String): Double? {
        val el = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        return runCatching { el.asDouble }.getOrNull()
            ?: runCatching { el.asString.trim().replace(",", "").toDoubleOrNull() }.getOrNull()
    }

    private fun JsonObject.booleanOrDefault(key: String, defaultValue: Boolean): Boolean {
        val el = get(key) ?: return defaultValue
        if (el.isJsonNull || !el.isJsonPrimitive) return defaultValue
        val prim = el.asJsonPrimitive
        return when {
            prim.isBoolean -> prim.asBoolean
            prim.isNumber -> prim.asInt != 0
            prim.isString -> prim.asString.equals("true", true) || prim.asString == "1"
            else -> defaultValue
        }
    }
}
