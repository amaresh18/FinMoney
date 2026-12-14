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
    private val proxyBearerTokenProvider: suspend () -> String? = { null },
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
            val bearer = when {
                Merchant247Config.isRealSecret(config.proxyToken) -> config.proxyToken.trim()
                else -> runCatching { proxyBearerTokenProvider() }.getOrNull()?.trim().orEmpty()
            }
            return Merchant247Result.Success(if (bearer.isNotBlank()) "Bearer $bearer" else "Bearer proxy-session")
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
            if (firstResp.code() == 401 && config.isDirectCredentialsMode) {
                val refreshed = getValidAuthHeader(forceRefresh = true)
                if (refreshed is Merchant247Result.Error) return refreshed
                val retryResp = call(service, (refreshed as Merchant247Result.Success).data)
                parseEnvelope(retryResp)
            } else {
                parseEnvelope(firstResp)
            }
        } catch (e: Exception) {
            Merchant247Result.Error("Network request failed: ${e.localizedMessage ?: "Unable to reach Merchant247 gateway"}")
        }
    }

    // --- Wallet Balance ---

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

    // --- Service 1: Mobile Recharge ---

    suspend fun getMobileOperators(): Merchant247Result<List<MobileOperator>> {
        return when (val res = executeAuthenticated { svc, auth -> svc.getMobileOperators(auth) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val arr = res.data.dataAsArray()
                val operators = arr.mapNotNull { el ->
                    val obj = el.asJsonObjectOrNull() ?: return@mapNotNull null
                    val id = obj.intOrNull("operator_id") ?: obj.intOrNull("id") ?: return@mapNotNull null
                    val name = obj.stringOrEmpty("operator_name").ifBlank { obj.stringOrEmpty("name") }
                    if (name.isBlank()) null else MobileOperator(id, name)
                }
                Merchant247Result.Success(operators, res.data.message, res.httpCode)
            }
        }
    }

    suspend fun getMobilePlans(mobileNumber: String): Merchant247Result<MobilePlansResult> {
        val cleanNumber = mobileNumber.trim()
        if (!Merchant247Validators.isValidTenDigitMobile(cleanNumber)) {
            return Merchant247Result.Error("Enter a valid 10-digit mobile number.")
        }
        val payload = JsonObject().apply { addProperty("number", cleanNumber) }
        return when (val res = executeAuthenticated { svc, auth -> svc.getMobilePlans(auth, payload.toJsonRequestBody()) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val obj = res.data.dataAsObject()
                val regionCode = obj?.stringOrEmpty("region_code")?.takeIf { it.isNotBlank() }
                    ?: obj?.stringOrEmpty("circle_code")?.takeIf { it.isNotBlank() }
                val operatorName = obj?.stringOrEmpty("operator")?.takeIf { it.isNotBlank() }
                    ?: obj?.stringOrEmpty("operator_name")?.takeIf { it.isNotBlank() }
                val circleName = obj?.stringOrEmpty("circle")?.takeIf { it.isNotBlank() }
                    ?: obj?.stringOrEmpty("region")?.takeIf { it.isNotBlank() }

                val plans = parseRechargePlans(res.data.dataElement, regionCode)
                Merchant247Result.Success(
                    MobilePlansResult(
                        number = cleanNumber,
                        regionCode = regionCode,
                        operatorName = operatorName,
                        circleName = circleName,
                        plans = plans,
                        rawSummary = res.data.message
                    ),
                    message = res.data.message,
                    httpCode = res.httpCode
                )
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
                val items = res.data.dataAsArray().mapNotNull { el ->
                    val obj = el.asJsonObjectOrNull() ?: return@mapNotNull null
                    val id = obj.intOrNull("id") ?: return@mapNotNull null
                    val name = obj.stringOrEmpty("name")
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
        perPage: Int = 50
    ): Merchant247Result<List<BbpsBiller>> {
        return when (
            val res = executeAuthenticated { svc, auth ->
                svc.getBbpsBillers(
                    authorization = auth,
                    categoryId = categoryId,
                    search = search?.trim()?.takeIf { it.isNotBlank() },
                    perPage = perPage
                )
            }
        ) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val arr = res.data.dataAsArray("billers", "items", "data")
                val billers = arr.mapNotNull { el ->
                    val obj = el.asJsonObjectOrNull() ?: return@mapNotNull null
                    val id = obj.stringOrEmpty("biller_id").ifBlank { obj.stringOrEmpty("billerId") }
                    val name = obj.stringOrEmpty("biller_name").ifBlank {
                        obj.stringOrEmpty("billerName").ifBlank { obj.stringOrEmpty("name") }
                    }
                    if (id.isBlank() || name.isBlank()) null else BbpsBiller(
                        billerId = id,
                        billerName = name,
                        categoryName = obj.stringOrEmpty("category_name").ifBlank { obj.stringOrEmpty("billerCategory") },
                        fetchRequirement = obj.stringOrEmpty("biller_fetch_requirement")
                            .ifBlank { obj.stringOrEmpty("billerFetchRequiremet") },
                        isAdhoc = obj.booleanOrDefault("biller_adhoc", obj.booleanOrDefault("billerAdhoc", false))
                    )
                }
                Merchant247Result.Success(billers, res.data.message, res.httpCode)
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
                val billerObj = rootObj.get("biller")?.asJsonObjectOrNull() ?: rootObj
                val fetchReqStr = billerObj.stringOrEmpty("billerFetchRequiremet")
                    .ifBlank { billerObj.stringOrEmpty("billerFetchRequirement") }
                    .ifBlank { billerObj.stringOrEmpty("fetch_requirement") }
                    .uppercase()
                val fetchRequired = fetchReqStr != "NOT_SUPPORTED" && fetchReqStr != "0" && fetchReqStr != "FALSE"
                val isAdhoc = billerObj.booleanOrDefault("billerAdhoc", billerObj.booleanOrDefault("biller_adhoc", false))

                val rawParams = extractBbpsInputParams(billerObj)
                Merchant247Result.Success(
                    BbpsBillerInfo(
                        billerId = billerObj.stringOrEmpty("billerId").ifBlank { cleanId },
                        billerName = billerObj.stringOrEmpty("billerName").ifBlank { billerObj.stringOrEmpty("biller_name") },
                        fetchRequired = fetchRequired,
                        billerAdhoc = isAdhoc,
                        inputParams = rawParams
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
        val payload = JsonObject().apply {
            addProperty("biller_id", cleanBillerId)
            addProperty("mobile_number", cleanMobile)
            add("params", paramsObj)
        }

        return when (val res = executeAuthenticated { svc, auth -> svc.fetchBbpsBill(auth, payload.toJsonRequestBody()) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val obj = res.data.dataAsObject() ?: return Merchant247Result.Error("Empty bill fetch response.")
                val billerResp = obj.get("billerResponse")?.asJsonObjectOrNull()
                    ?: obj.get("biller_response")?.asJsonObjectOrNull()
                val addInfo = obj.get("additionalInfo") ?: obj.get("additional_info")
                val rawAmount = billerResp?.doubleOrNull("billAmount")
                    ?: billerResp?.doubleOrNull("amount")
                    ?: obj.doubleOrNull("bill_amount")
                // NPCI sometimes returns billAmount in paise or rupees; preserve exact numeric value when sensible.
                val fetchResult = BbpsBillFetchResult(
                    requestId = obj.stringOrEmpty("request_id").ifBlank { obj.stringOrEmpty("requestId") },
                    billerId = obj.stringOrEmpty("billerId").ifBlank { cleanBillerId },
                    customerName = billerResp?.stringOrEmpty("customerName")
                        ?: obj.stringOrEmpty("customer_name"),
                    billAmount = rawAmount,
                    dueDate = billerResp?.stringOrEmpty("dueDate").orEmpty(),
                    billDate = billerResp?.stringOrEmpty("billDate").orEmpty(),
                    billNumber = billerResp?.stringOrEmpty("billNumber").orEmpty(),
                    billPeriod = billerResp?.stringOrEmpty("billPeriod").orEmpty(),
                    rawBillerResponseJson = billerResp?.let { gson.toJson(it) },
                    rawAdditionalInfoJson = addInfo?.takeIf { !it.isJsonNull }?.let { gson.toJson(it) }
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
        val payload = JsonObject().apply {
            addProperty("biller_adhoc", billerAdhoc)
            addProperty("biller_id", cleanBillerId)
            addProperty("mobile_number", cleanMobile)
            addProperty("request_id", cleanRequestId)
            addProperty("amount", amount)
            // OpenAPI rule: ONLY include customer_pan when amount > 50,000 (or valid PAN supplied); never send placeholder.
            if (cleanPan != null && Merchant247Validators.isValidPan(cleanPan)) {
                addProperty("customer_pan", cleanPan)
            }
            add("params", paramsObj)
            rawBillerResponseJson?.takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { JsonParser.parseString(raw) }.getOrNull()?.let { add("biller_response", it) }
            }
            rawAdditionalInfoJson?.takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { JsonParser.parseString(raw) }.getOrNull()?.let { add("additional_info", it) }
            }
        }

        return when (val res = executeAuthenticated { svc, auth -> svc.payBbpsBill(auth, payload.toJsonRequestBody()) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val obj = res.data.dataAsObject()
                val txObj = obj?.get("transaction")?.asJsonObjectOrNull() ?: obj
                val txId = txObj?.stringOrEmpty("id")
                    ?.ifBlank { txObj.stringOrEmpty("transaction_id") }
                    .orEmpty()
                    .ifBlank { cleanRequestId }
                val status = if (res.httpCode == 202) {
                    val parsed = extractAuthoritativeStatus(obj)
                    if (parsed == Merchant247TxStatus.UNKNOWN) Merchant247TxStatus.PENDING else parsed
                } else {
                    extractAuthoritativeStatus(obj)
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
                        subtitle = "BBPS Req: $cleanRequestId",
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

    suspend fun refreshBbpsTransactionStatus(searchQuery: String): Merchant247Result<Merchant247TxStatus> {
        val clean = searchQuery.trim()
        if (clean.isBlank()) return Merchant247Result.Error("Missing transaction reference.")
        return when (val res = executeAuthenticated { svc, auth -> svc.getBbpsTransactions(auth, search = clean, perPage = 10) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val list = res.data.dataAsArray()
                val match = list.firstOrNull()?.asJsonObjectOrNull()
                    ?: return Merchant247Result.Error("Transaction not found yet in BBPS ledger.")
                val status = extractAuthoritativeStatus(match)
                val txId = match.stringOrEmpty("id").ifBlank { match.stringOrEmpty("transaction_id") }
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
                        categoryName = obj.stringOrEmpty("category_name")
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
                val fetchReqRaw = obj.get("fetch_requirement")
                val fetchRequired = when {
                    fetchReqRaw == null || fetchReqRaw.isJsonNull -> true
                    fetchReqRaw.isJsonPrimitive && fetchReqRaw.asJsonPrimitive.isBoolean -> fetchReqRaw.asBoolean
                    fetchReqRaw.isJsonPrimitive && fetchReqRaw.asJsonPrimitive.isNumber -> fetchReqRaw.asInt == 1
                    else -> fetchReqRaw.asString.equals("1", true) || fetchReqRaw.asString.equals("true", true)
                }
                val paramsArr = obj.get("customer_params")?.takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()
                val specs = paramsArr.mapNotNull { el ->
                    val p = el.asJsonObjectOrNull() ?: return@mapNotNull null
                    val name = p.stringOrEmpty("name").ifBlank { p.stringOrEmpty("param_name") }
                    if (name.isBlank()) null else OfflineBbpsParamSpec(
                        name = name,
                        displayName = p.stringOrEmpty("display_name").ifBlank { name },
                        required = p.booleanOrDefault("required", true),
                        regex = p.stringOrEmpty("regex").takeIf { it.isNotBlank() },
                        minLength = p.intOrNull("min_length"),
                        maxLength = p.intOrNull("max_length")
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
        }
        return when (val res = executeAuthenticated { svc, auth -> svc.fetchOfflineBbpsBill(auth, payload.toJsonRequestBody()) }) {
            is Merchant247Result.Error -> res
            is Merchant247Result.Success -> {
                val obj = res.data.dataAsObject() ?: return Merchant247Result.Error("Empty offline BBPS bill fetch response.")
                Merchant247Result.Success(
                    OfflineBbpsBillFetchResult(
                        providerId = providerId,
                        customerName = obj.stringOrEmpty("customer_name").ifBlank { obj.stringOrEmpty("customerName") },
                        billAmount = obj.doubleOrNull("bill_amount") ?: obj.doubleOrNull("amount"),
                        dueDate = obj.stringOrEmpty("due_date").ifBlank { obj.stringOrEmpty("dueDate") },
                        billNumber = obj.stringOrEmpty("bill_number").ifBlank { obj.stringOrEmpty("billNumber") },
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
        val dataElement: JsonElement?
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

    private fun parseEnvelope(response: Response<ResponseBody>): Merchant247Result<ParsedEnvelope> {
        val httpCode = response.code()
        val rawBody = if (response.isSuccessful) {
            response.body()?.string().orEmpty()
        } else {
            response.errorBody()?.string().orEmpty()
        }

        val root = runCatching {
            if (rawBody.isNotBlank()) JsonParser.parseString(rawBody).asJsonObject else null
        }.getOrNull()

        val serverMessage = root?.stringOrEmpty("message").orEmpty()
        val fieldErrors = extractValidationErrors(root)

        if (!response.isSuccessful) {
            val friendly = when (httpCode) {
                401 -> serverMessage.ifBlank { "Unauthorized (401). Check your Merchant247 credentials or backend proxy authentication." }
                403 -> {
                    val gatewayHost = runCatching { java.net.URI(config.normalizedBaseUrl).host.orEmpty() }.getOrDefault("")
                    val viaLabel = if (gatewayHost.isNotBlank()) " via $gatewayHost" else ""
                    if (serverMessage.contains("ip", ignoreCase = true) || serverMessage.contains("allow", ignoreCase = true)) {
                        "Access denied (403$viaLabel): $serverMessage — Check Merchant247 Developer Settings -> Whitelisted IPs."
                    } else {
                        serverMessage.ifBlank { "Forbidden (403$viaLabel). Verify server IP allowlist and that this service is active." }
                    }
                }
                422 -> {
                    val details = fieldErrors.entries.joinToString("; ") { (field, msgs) -> "$field: ${msgs.joinToString(", ")}" }
                    when {
                        details.isNotBlank() -> details
                        serverMessage.isNotBlank() -> serverMessage
                        else -> "Validation failed (422). Please check your input values."
                    }
                }
                else -> serverMessage.ifBlank { "Merchant247 request failed (HTTP $httpCode)." }
            }
            return Merchant247Result.Error(
                message = friendly,
                httpCode = httpCode,
                fieldErrors = fieldErrors
            )
        }

        val outerStatus = root?.booleanOrDefault("status", true) ?: true
        if (!outerStatus) {
            return Merchant247Result.Error(
                message = serverMessage.ifBlank { "Request was rejected by Merchant247." },
                httpCode = httpCode,
                fieldErrors = fieldErrors
            )
        }

        return Merchant247Result.Success(
            data = ParsedEnvelope(
                httpCode = httpCode,
                status = outerStatus,
                message = serverMessage,
                dataElement = root?.get("data")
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
        val rootObj = when {
            dataElement == null || dataElement.isJsonNull -> null
            dataElement.isJsonObject -> dataElement.asJsonObject
            dataElement.isJsonPrimitive && dataElement.asJsonPrimitive.isString ->
                runCatching { JsonParser.parseString(dataElement.asString) }.getOrNull()?.asJsonObjectOrNull()
            else -> null
        }

        fun collectFromArray(arr: JsonArray, categoryLabel: String) {
            arr.forEach { el ->
                val obj = el.asJsonObjectOrNull() ?: return@forEach
                val amount = obj.doubleOrNull("rs")
                    ?: obj.doubleOrNull("amount")
                    ?: obj.doubleOrNull("price")
                    ?: return@forEach
                val validity = obj.stringOrEmpty("validity").ifBlank { "Standard validity" }
                val desc = obj.stringOrEmpty("desc")
                    .ifBlank { obj.stringOrEmpty("description") }
                    .ifBlank { obj.stringOrEmpty("benefit") }
                    .ifBlank { "Prepaid recharge plan" }
                result.add(
                    MobileRechargePlan(
                        amount = amount,
                        validity = validity,
                        description = desc,
                        category = categoryLabel.ifBlank { obj.stringOrEmpty("category") },
                        regionCode = regionCode
                    )
                )
            }
        }

        if (dataElement != null && dataElement.isJsonArray) {
            collectFromArray(dataElement.asJsonArray, "Plans")
        } else if (rootObj != null) {
            val plansNode = rootObj.get("plans") ?: rootObj.get("records") ?: rootObj
            when {
                plansNode.isJsonArray -> collectFromArray(plansNode.asJsonArray, "Popular")
                plansNode.isJsonObject -> {
                    for ((catName, value) in plansNode.asJsonObject.entrySet()) {
                        if (value.isJsonArray) collectFromArray(value.asJsonArray, catName)
                    }
                }
            }
        }
        return result.distinctBy { "${it.amount}_${it.validity}_${it.description.take(24)}" }
    }

    private fun extractBbpsInputParams(billerObj: JsonObject): List<BbpsInputParamSpec> {
        val raw = billerObj.get("billerInputParams")
            ?: billerObj.get("biller_input_params")
            ?: billerObj.get("inputParams")
            ?: return emptyList()

        val arr = when {
            raw.isJsonArray -> raw.asJsonArray
            raw.isJsonObject -> raw.asJsonObject.get("paramInfo")?.let {
                if (it.isJsonArray) it.asJsonArray else JsonArray().apply { add(it) }
            } ?: JsonArray()
            else -> JsonArray()
        }

        return arr.mapNotNull { el ->
            val obj = el.asJsonObjectOrNull() ?: return@mapNotNull null
            val name = obj.stringOrEmpty("paramName").ifBlank { obj.stringOrEmpty("name") }
            if (name.isBlank()) null else BbpsInputParamSpec(
                paramName = name,
                dataType = obj.stringOrEmpty("dataType").ifBlank { "ALPHANUMERIC" },
                isOptional = obj.booleanOrDefault("isOptional", false),
                minLength = obj.intOrNull("minLength"),
                maxLength = obj.intOrNull("maxLength"),
                regex = obj.stringOrEmpty("regEx").takeIf { it.isNotBlank() }
            )
        }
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
