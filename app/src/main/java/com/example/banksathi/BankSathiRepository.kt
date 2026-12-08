package com.example.banksathi

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonSyntaxException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Production repository integrating BankSathi's B2B REST API and B2B2C Advisor Widget.
 * - Never fabricates mock offers when credentials are missing or API calls fail.
 * - Handles all positive & negative API, HTTP, schema, validation, and redirect-safety edge cases.
 */
class BankSathiRepository(
    val config: BankSathiConfig,
    private val leadStore: BankSathiLeadPersistence,
    private val apiProvider: () -> BankSathiApiService = { BankSathiApiService.create(config) }
) {
    private val gson = Gson()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val api: BankSathiApiService by lazy { apiProvider() }

    private var cachedCategories: List<BankSathiCategory>? = null
    private val cachedProductsByService = mutableMapOf<BankSathiServiceType, BankSathiServiceDetailUiState.Success>()
    private val cachedProductDetails = mutableMapOf<String, BankSathiProductDetail>()

    val trackedLeads = leadStore.leads

    fun buildAdvisorWidgetUrl(
        serviceType: BankSathiServiceType? = null,
        customerName: String? = null,
        customerMobile: String? = null,
        customerEmail: String? = null
    ): String? = config.buildAdvisorWidgetUrl(serviceType, customerName, customerMobile, customerEmail)

    suspend fun fetchServiceCatalogAndProducts(
        serviceType: BankSathiServiceType,
        forceRefresh: Boolean = false,
        customerName: String? = null,
        customerMobile: String? = null,
        customerEmail: String? = null
    ): BankSathiServiceDetailUiState = withContext(Dispatchers.IO) {
        val widgetUrl = config.buildAdvisorWidgetUrl(serviceType, customerName, customerMobile, customerEmail)

        if (!config.isB2bApiConfigured) {
            return@withContext BankSathiServiceDetailUiState.SetupRequired(
                missingSecrets = config.missingSecretNames,
                advisorWidgetUrl = widgetUrl
            )
        }

        if (!forceRefresh) {
            cachedProductsByService[serviceType]?.let { cached ->
                return@withContext cached.copy(advisorWidgetUrl = widgetUrl)
            }
        }

        try {
            val categories = fetchCategoriesInternal(forceRefresh)
            val matchedCategory = categories.firstOrNull { it.mappedService == serviceType }
            val resolvedCategoryId = matchedCategory?.id ?: serviceType.defaultCategoryId
            val resolvedCategoryName = matchedCategory?.name ?: serviceType.title

            val productsResponse = api.getProductsByCategory(resolvedCategoryId)
            val parsed = parseApiEnvelope(productsResponse)
            when (parsed) {
                is ApiEnvelopeResult.Failure -> {
                    BankSathiServiceDetailUiState.Error(
                        title = parsed.title,
                        message = parsed.message,
                        isAuthOrWhitelistIssue = parsed.isAuthOrWhitelistIssue,
                        advisorWidgetUrl = widgetUrl
                    )
                }
                is ApiEnvelopeResult.Success -> {
                    val products = parseProductSummaries(parsed.data, resolvedCategoryId)
                    if (products.isEmpty()) {
                        BankSathiServiceDetailUiState.Empty(
                            message = parsed.message.ifBlank {
                                "No active ${serviceType.title.lowercase()} offers were returned by BankSathi for your partner account right now."
                            },
                            advisorWidgetUrl = widgetUrl
                        )
                    } else {
                        val success = BankSathiServiceDetailUiState.Success(
                            resolvedCategoryId = resolvedCategoryId,
                            resolvedCategoryName = resolvedCategoryName,
                            products = products,
                            advisorWidgetUrl = widgetUrl
                        )
                        cachedProductsByService[serviceType] = success
                        success
                    }
                }
            }
        } catch (e: Exception) {
            mapExceptionToServiceError(e, widgetUrl)
        }
    }

    suspend fun fetchProductDetail(
        serviceType: BankSathiServiceType,
        summary: BankSathiProductSummary,
        forceRefresh: Boolean = false
    ): BankSathiProductDetailUiState = withContext(Dispatchers.IO) {
        if (!config.isB2bApiConfigured) {
            return@withContext BankSathiProductDetailUiState.Error(
                message = "BankSathi B2B API credentials are required to fetch live product details.",
                fallbackSummary = summary
            )
        }

        val cacheKey = "${serviceType.id}:${summary.id}"
        if (!forceRefresh) {
            cachedProductDetails[cacheKey]?.let {
                return@withContext BankSathiProductDetailUiState.Success(it)
            }
        }

        try {
            val response = if (serviceType.isCreditCardVertical) {
                api.getCreditCardProductDetails(summary.id)
            } else {
                api.getDirectProductDetails(summary.id)
            }

            when (val parsed = parseApiEnvelope(response)) {
                is ApiEnvelopeResult.Failure -> {
                    BankSathiProductDetailUiState.Error(
                        message = parsed.message,
                        fallbackSummary = summary
                    )
                }
                is ApiEnvelopeResult.Success -> {
                    val detail = parseProductDetail(parsed.data, summary)
                    cachedProductDetails[cacheKey] = detail
                    BankSathiProductDetailUiState.Success(detail)
                }
            }
        } catch (e: Exception) {
            val mapped = mapExceptionMessage(e)
            BankSathiProductDetailUiState.Error(
                message = mapped,
                fallbackSummary = summary
            )
        }
    }

    /**
     * Validates lead inputs strictly before sending any PII or lead request to BankSathi.
     */
    fun validateLeadRequest(request: BankSathiLeadRequest): Map<String, String> {
        val errors = linkedMapOf<String, String>()
        val name = request.fullName.trim()
        if (name.length < 2) {
            errors["fullName"] = "Enter full name (at least 2 characters)."
        }

        val cleanDigits = normalizeIndianMobile(request.mobileNumber)
        if (!INDIAN_MOBILE_REGEX.matches(cleanDigits)) {
            errors["mobileNumber"] = "Enter a valid 10-digit Indian mobile number."
        }

        val email = request.email.trim()
        if (email.isBlank() || !EMAIL_REGEX.matches(email)) {
            errors["email"] = "Enter a valid email address."
        }

        val pan = request.panNumber.trim().uppercase()
        if (pan.isNotEmpty() && !PAN_REGEX.matches(pan)) {
            errors["panNumber"] = "PAN must be 10 characters (e.g., ABCDE1234F)."
        }

        val pincode = request.pincode.trim()
        if (pincode.isNotEmpty() && !PINCODE_REGEX.matches(pincode)) {
            errors["pincode"] = "Enter a valid 6-digit pincode."
        }

        if (request.serviceType.requiresLoanAmount) {
            if (request.requiredAmount <= 0L) {
                errors["requiredAmount"] = "Enter the required loan amount greater than ₹0."
            } else if (request.requiredAmount > MAX_LOAN_AMOUNT) {
                errors["requiredAmount"] = "Loan amount cannot exceed ₹10,00,00,000."
            }
        }

        if (request.productId.isBlank() || request.categoryId.isBlank()) {
            errors["product"] = "Selected BankSathi product is missing required identifiers."
        }

        return errors
    }

    /**
     * Executes BankSathi's real production lead funnel:
     * 1) Validates customer fields.
     * 2) Checks/creates customer profile to obtain BankSathi's encrypted `customer_id`.
     * 3) Calls `POST lead` to receive `lead_code` + `campaign_url`.
     * 4) Validates `campaign_url` is a safe `https://` URL and persists the tracked lead locally.
     */
    suspend fun submitLead(request: BankSathiLeadRequest): BankSathiLeadSubmissionState = withContext(Dispatchers.IO) {
        val validationErrors = validateLeadRequest(request)
        if (validationErrors.isNotEmpty()) {
            return@withContext BankSathiLeadSubmissionState.ValidationError(validationErrors)
        }

        if (!config.isB2bApiConfigured) {
            return@withContext BankSathiLeadSubmissionState.Error(
                "BankSathi B2B API credentials are not configured in AI Studio Secrets."
            )
        }

        val cleanMobile = normalizeIndianMobile(request.mobileNumber)
        val cleanPan = request.panNumber.trim().uppercase().ifBlank { null }

        try {
            val customerId = resolveOrCreateCustomerId(
                fullName = request.fullName.trim(),
                mobileNo = cleanMobile,
                email = request.email.trim(),
                categoryId = request.categoryId,
                pan = cleanPan,
                pincode = request.pincode.trim().ifBlank { null }
            )

            val leadPayload = JsonObject().apply {
                addProperty("customer_id", customerId)
                addProperty("product_id", request.productId)
                addProperty("category_id", request.categoryId)
                if (request.serviceType.requiresLoanAmount) {
                    addProperty("required_amount", request.requiredAmount)
                } else {
                    addProperty("required_amount", 0)
                }
            }

            val leadResponse = api.createLead(leadPayload.toString().toRequestBody(jsonMediaType))
            when (val parsed = parseApiEnvelope(leadResponse)) {
                is ApiEnvelopeResult.Failure -> {
                    BankSathiLeadSubmissionState.Error(parsed.message)
                }
                is ApiEnvelopeResult.Success -> {
                    val dataObj = parsed.data?.takeIf { it.isJsonObject }?.asJsonObject
                    val leadCode = dataObj?.firstString("lead_code", "leadCode", "code").orEmpty()
                    val campaignUrl = dataObj?.firstString("campaign_url", "campaignUrl", "redirect_url", "url").orEmpty()

                    if (leadCode.isBlank()) {
                        return@withContext BankSathiLeadSubmissionState.Error(
                            parsed.message.ifBlank { "BankSathi did not return a lead tracking code." }
                        )
                    }
                    if (!BankSathiConfig.isSafeExternalUrl(campaignUrl)) {
                        return@withContext BankSathiLeadSubmissionState.Error(
                            "BankSathi returned an invalid or non-HTTPS redirect link. Refused to open for your safety."
                        )
                    }

                    val trackedLead = BankSathiTrackedLead(
                        leadCode = leadCode,
                        productId = request.productId,
                        productName = request.productName,
                        categoryId = request.categoryId,
                        serviceId = request.serviceType.id,
                        customerName = request.fullName.trim(),
                        customerMobileMasked = maskMobile(cleanMobile),
                        campaignUrl = campaignUrl,
                        status = "IN_PROCESS",
                        message = parsed.message.ifBlank { "Lead Created" }
                    )
                    leadStore.saveLead(trackedLead)
                    BankSathiLeadSubmissionState.Success(trackedLead)
                }
            }
        } catch (e: BankSathiApiException) {
            BankSathiLeadSubmissionState.Error(e.userMessage)
        } catch (e: Exception) {
            BankSathiLeadSubmissionState.Error(mapExceptionMessage(e))
        }
    }

    /**
     * Queries BankSathi `GET leadStatus?lead_code=...` and updates the locally tracked lead status.
     */
    suspend fun refreshLeadStatus(leadCode: String): Result<String> = withContext(Dispatchers.IO) {
        if (leadCode.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Lead code cannot be empty."))
        }
        if (!config.isB2bApiConfigured) {
            return@withContext Result.failure(
                IllegalStateException("Configure BankSathi B2B credentials to fetch live lead status.")
            )
        }
        try {
            val response = api.getLeadStatus(leadCode.trim())
            when (val parsed = parseApiEnvelope(response)) {
                is ApiEnvelopeResult.Failure -> Result.failure(IllegalStateException(parsed.message))
                is ApiEnvelopeResult.Success -> {
                    val dataObj = parsed.data?.takeIf { it.isJsonObject }?.asJsonObject
                    val status = dataObj?.firstString("lead_status", "status", "current_status")
                        ?.takeIf { it.isNotBlank() }
                        ?: "PENDING"
                    leadStore.updateLeadStatus(leadCode, status, parsed.message)
                    Result.success(status)
                }
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapExceptionMessage(e)))
        }
    }

    private suspend fun fetchCategoriesInternal(forceRefresh: Boolean): List<BankSathiCategory> {
        if (!forceRefresh && !cachedCategories.isNullOrEmpty()) {
            return cachedCategories!!
        }
        val candidatePaths = listOf("productCategory", "categoryList", "categories")
        for (path in candidatePaths) {
            try {
                val resp = api.getByPath(path)
                if (resp.code() == 404) continue
                val parsed = parseApiEnvelope(resp)
                if (parsed is ApiEnvelopeResult.Success) {
                    val categories = parseCategories(parsed.data)
                    if (categories.isNotEmpty()) {
                        cachedCategories = categories
                        return categories
                    }
                } else if (parsed is ApiEnvelopeResult.Failure && parsed.isAuthOrWhitelistIssue) {
                    throw BankSathiApiException(parsed.message)
                }
            } catch (e: BankSathiApiException) {
                throw e
            } catch (_: Exception) {
                // Try next master category path variant before falling back to canonical category IDs.
            }
        }
        return emptyList()
    }

    private suspend fun resolveOrCreateCustomerId(
        fullName: String,
        mobileNo: String,
        email: String,
        categoryId: String,
        pan: String?,
        pincode: String?
    ): String {
        val checkResp = api.checkCustomerExists(
            mobileNo = mobileNo,
            categoryId = categoryId,
            pan = pan
        )
        val checkParsed = parseApiEnvelope(checkResp)
        if (checkParsed is ApiEnvelopeResult.Success) {
            val existingId = checkParsed.data
                ?.takeIf { it.isJsonObject }
                ?.asJsonObject
                ?.firstString("customer_id", "customerId", "id")
            if (!existingId.isNullOrBlank()) {
                return existingId
            }
        } else if (checkParsed is ApiEnvelopeResult.Failure && checkParsed.isAuthOrWhitelistIssue) {
            throw BankSathiApiException(checkParsed.message)
        }

        val createBody = JsonObject().apply {
            addProperty("full_name", fullName)
            addProperty("name", fullName)
            addProperty("mobile_no", mobileNo)
            addProperty("email", email)
            addProperty("category_id", categoryId)
            if (!pan.isNullOrBlank()) addProperty("pan", pan)
            if (!pincode.isNullOrBlank()) addProperty("pincode", pincode)
        }
        val createResp = api.createOrUpdateCustomer(createBody.toString().toRequestBody(jsonMediaType))
        return when (val created = parseApiEnvelope(createResp)) {
            is ApiEnvelopeResult.Failure -> throw BankSathiApiException(created.message)
            is ApiEnvelopeResult.Success -> {
                created.data
                    ?.takeIf { it.isJsonObject }
                    ?.asJsonObject
                    ?.firstString("customer_id", "customerId", "id")
                    ?.takeIf { it.isNotBlank() }
                    ?: throw BankSathiApiException(
                        created.message.ifBlank { "BankSathi did not return a customer_id for this profile." }
                    )
            }
        }
    }

    private sealed interface ApiEnvelopeResult {
        data class Success(val data: JsonElement?, val message: String) : ApiEnvelopeResult
        data class Failure(
            val title: String,
            val message: String,
            val isAuthOrWhitelistIssue: Boolean = false
        ) : ApiEnvelopeResult
    }

    private fun parseApiEnvelope(response: Response<ResponseBody>): ApiEnvelopeResult {
        val code = response.code()
        val rawBody = try {
            if (response.isSuccessful) response.body()?.string() else response.errorBody()?.string()
        } catch (_: IOException) {
            null
        }?.trim().orEmpty()

        val rootJson: JsonObject? = if (rawBody.isNotBlank()) {
            try {
                val elem = JsonParser.parseString(rawBody)
                if (elem.isJsonObject) elem.asJsonObject else null
            } catch (_: JsonSyntaxException) {
                null
            }
        } else null

        val serverMessage = rootJson?.firstString("message", "msg", "error").orEmpty()

        if (!response.isSuccessful) {
            return when (code) {
                401, 403 -> ApiEnvelopeResult.Failure(
                    title = "Authentication or IP Whitelist Rejected ($code)",
                    message = serverMessage.ifBlank {
                        "BankSathi rejected the request ($code). Verify BANKSATHI_API_KEY, BANKSATHI_IV_KEY, and confirm your egress IP / proxy is whitelisted on BankSathi Enterprise."
                    },
                    isAuthOrWhitelistIssue = true
                )
                429 -> ApiEnvelopeResult.Failure(
                    title = "Too Many Requests",
                    message = serverMessage.ifBlank { "BankSathi rate limit reached. Please try again in a moment." }
                )
                in 500..599 -> ApiEnvelopeResult.Failure(
                    title = "BankSathi Service Unavailable ($code)",
                    message = serverMessage.ifBlank { "BankSathi server encountered a temporary error ($code). Please retry." }
                )
                else -> ApiEnvelopeResult.Failure(
                    title = "Request Failed ($code)",
                    message = serverMessage.ifBlank { "Unable to fetch data from BankSathi (HTTP $code)." }
                )
            }
        }

        if (rawBody.isBlank()) {
            return ApiEnvelopeResult.Failure(
                title = "Empty Response",
                message = "BankSathi returned an empty response body."
            )
        }

        if (rootJson == null) {
            return ApiEnvelopeResult.Failure(
                title = "Invalid Response Format",
                message = "Received unexpected non-JSON data from BankSathi."
            )
        }

        val statusElement = rootJson.get("status") ?: rootJson.get("success")
        val isLogicalSuccess = when {
            statusElement == null || statusElement.isJsonNull -> true
            statusElement.isJsonPrimitive && statusElement.asJsonPrimitive.isBoolean -> statusElement.asBoolean
            statusElement.isJsonPrimitive && statusElement.asJsonPrimitive.isNumber -> statusElement.asInt == 1 || statusElement.asInt == 200
            statusElement.isJsonPrimitive && statusElement.asJsonPrimitive.isString -> {
                val s = statusElement.asString.trim().lowercase()
                s == "true" || s == "1" || s == "success" || s == "ok"
            }
            else -> true
        }

        if (!isLogicalSuccess) {
            val lowerMsg = serverMessage.lowercase()
            val authHint = lowerMsg.contains("header") || lowerMsg.contains("api key") ||
                lowerMsg.contains("unauthorized") || lowerMsg.contains("whitelist") || lowerMsg.contains("iv")
            return ApiEnvelopeResult.Failure(
                title = if (authHint) "Partner Auth Required" else "BankSathi Request Declined",
                message = serverMessage.ifBlank { "BankSathi could not complete this request." },
                isAuthOrWhitelistIssue = authHint
            )
        }

        val dataElement = rootJson.get("data") ?: rootJson.get("result") ?: rootJson.get("products") ?: rootJson
        return ApiEnvelopeResult.Success(data = dataElement, message = serverMessage)
    }

    private fun parseCategories(data: JsonElement?): List<BankSathiCategory> {
        val array = extractArray(data, "categories", "category", "list", "items") ?: return emptyList()
        return array.mapNotNull { elem ->
            val obj = elem.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val id = obj.firstString("id", "category_id", "categoryId").orEmpty()
            val name = obj.firstString("title", "name", "category_name", "categoryName").orEmpty()
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            BankSathiCategory(
                id = id,
                name = name,
                description = obj.firstString("description", "sub_title", "tagline").orEmpty(),
                iconUrl = obj.firstString("icon", "logo", "image", "icon_url"),
                mappedService = BankSathiServiceType.matchRemoteCategory(name)
            )
        }
    }

    private fun parseProductSummaries(data: JsonElement?, fallbackCategoryId: String): List<BankSathiProductSummary> {
        val array = extractArray(data, "products", "product_list", "eligible_products", "list", "items")
            ?: return emptyList()
        return array.mapNotNull { elem ->
            val obj = elem.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val id = obj.firstString("product_id", "id", "productId").orEmpty()
            val name = obj.firstString("title", "product_name", "name", "card_name").orEmpty()
            if (id.isBlank() || name.isBlank()) return@mapNotNull null

            val bankName = obj.firstString("bank_name", "partner_name", "lender_name", "brand_name")
                ?.takeIf { it.isNotBlank() }
                ?: "BankSathi Partner"

            val commission = formatCommission(
                obj.firstString("payout", "commission", "advisor_payout", "earning", "commission_amount")
            )
            val highlights = obj.extractStringList("highlights", "features", "benefits", "tags", "key_features")
                .ifEmpty {
                    listOfNotNull(
                        obj.firstString("sub_title", "short_description", "tagline")?.takeIf { it.isNotBlank() }
                    )
                }

            val directUrl = obj.firstString("campaign_url", "apply_url", "redirect_url", "url")
                ?.takeIf { BankSathiConfig.isSafeExternalUrl(it) }

            BankSathiProductSummary(
                id = id,
                categoryId = obj.firstString("category_id", "categoryId").orEmpty().ifBlank { fallbackCategoryId },
                name = name,
                bankOrPartnerName = bankName,
                subtitle = obj.firstString("sub_title", "short_description", "description").orEmpty(),
                logoUrl = obj.firstString("logo", "image", "card_image", "icon", "bank_logo")
                    ?.takeIf { BankSathiConfig.isSafeExternalUrl(it) },
                commissionLabel = commission,
                joiningFee = obj.firstString("joining_fee", "joiningFee", "processing_fee"),
                annualFee = obj.firstString("annual_fee", "annualFee", "renewal_fee"),
                interestRate = obj.firstString("interest_rate", "roi", "apr", "rate_of_interest"),
                approvalTime = obj.firstString("approval_time", "disbursal_time", "tat"),
                highlights = highlights.take(4),
                directCampaignUrl = directUrl
            )
        }
    }

    private fun parseProductDetail(data: JsonElement?, summary: BankSathiProductSummary): BankSathiProductDetail {
        val obj = when {
            data == null || data.isJsonNull -> JsonObject()
            data.isJsonObject -> {
                val root = data.asJsonObject
                root.get("product")?.takeIf { it.isJsonObject }?.asJsonObject
                    ?: root.get("details")?.takeIf { it.isJsonObject }?.asJsonObject
                    ?: root
            }
            data.isJsonArray && data.asJsonArray.size() > 0 && data.asJsonArray[0].isJsonObject -> {
                data.asJsonArray[0].asJsonObject
            }
            else -> JsonObject()
        }

        val features = obj.extractStringList("features", "benefits", "highlights", "key_features", "usp")
            .ifEmpty { summary.highlights }
        val eligibility = obj.extractStringList("eligibility", "eligibility_criteria", "who_can_apply")
        val documents = obj.extractStringList("documents", "required_documents", "kyc_documents")
        val steps = obj.extractStringList("how_to_apply", "steps", "application_steps", "process")

        return BankSathiProductDetail(
            productId = obj.firstString("product_id", "id").orEmpty().ifBlank { summary.id },
            categoryId = obj.firstString("category_id").orEmpty().ifBlank { summary.categoryId },
            name = obj.firstString("title", "product_name", "name").orEmpty().ifBlank { summary.name },
            bankOrPartnerName = obj.firstString("bank_name", "partner_name", "lender_name")
                .orEmpty().ifBlank { summary.bankOrPartnerName },
            description = obj.firstString("description", "about", "summary", "sub_title")
                .orEmpty().ifBlank { summary.subtitle },
            logoUrl = obj.firstString("logo", "image", "card_image", "bank_logo")
                ?.takeIf { BankSathiConfig.isSafeExternalUrl(it) }
                ?: summary.logoUrl,
            commissionLabel = formatCommission(
                obj.firstString("payout", "commission", "advisor_payout", "earning")
            ) ?: summary.commissionLabel,
            joiningFee = obj.firstString("joining_fee", "processing_fee") ?: summary.joiningFee,
            annualFee = obj.firstString("annual_fee", "renewal_fee") ?: summary.annualFee,
            interestRate = obj.firstString("interest_rate", "roi", "apr") ?: summary.interestRate,
            tenureRange = obj.firstString("tenure", "tenure_range", "loan_tenure"),
            minIncomeOrEligibility = obj.firstString("min_income", "min_salary", "eligibility_summary"),
            features = features,
            eligibilityCriteria = eligibility,
            requiredDocuments = documents,
            stepsToApply = steps,
            termsSummary = obj.firstString("terms", "tnc", "terms_and_conditions", "disclaimer"),
            directCampaignUrl = obj.firstString("campaign_url", "apply_url", "redirect_url")
                ?.takeIf { BankSathiConfig.isSafeExternalUrl(it) }
                ?: summary.directCampaignUrl
        )
    }

    private fun extractArray(data: JsonElement?, vararg nestedKeys: String): JsonArray? {
        if (data == null || data.isJsonNull) return null
        if (data.isJsonArray) return data.asJsonArray
        if (data.isJsonObject) {
            val obj = data.asJsonObject
            for (key in nestedKeys) {
                val child = obj.get(key)
                if (child != null && child.isJsonArray) return child.asJsonArray
            }
            for (entry in obj.entrySet()) {
                if (entry.value.isJsonArray) return entry.value.asJsonArray
            }
        }
        return null
    }

    private fun JsonObject.firstString(vararg keys: String): String? {
        for (key in keys) {
            val elem = get(key) ?: continue
            if (elem.isJsonNull) continue
            if (elem.isJsonPrimitive) {
                val s = elem.asString.trim()
                if (s.isNotBlank() && !s.equals("null", ignoreCase = true)) return s
            }
        }
        return null
    }

    private fun JsonObject.extractStringList(vararg keys: String): List<String> {
        for (key in keys) {
            val elem = get(key) ?: continue
            if (elem.isJsonNull) continue
            if (elem.isJsonArray) {
                val items = elem.asJsonArray.mapNotNull { item ->
                    when {
                        item.isJsonPrimitive -> item.asString.trim().takeIf { it.isNotBlank() }
                        item.isJsonObject -> item.asJsonObject.firstString("title", "text", "label", "name", "description", "value")
                        else -> null
                    }
                }
                if (items.isNotEmpty()) return items
            } else if (elem.isJsonPrimitive) {
                val raw = elem.asString.trim()
                if (raw.isNotBlank()) {
                    val split = raw.split("\n", "•", "|").map { it.trim() }.filter { it.isNotBlank() }
                    if (split.isNotEmpty()) return split
                }
            }
        }
        return emptyList()
    }

    private fun formatCommission(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return null
        return if (trimmed.all { it.isDigit() || it == '.' }) "Earn ₹$trimmed" else trimmed
    }

    private fun mapExceptionToServiceError(
        e: Exception,
        widgetUrl: String?
    ): BankSathiServiceDetailUiState.Error {
        if (e is BankSathiApiException) {
            return BankSathiServiceDetailUiState.Error(
                title = "BankSathi Partner Error",
                message = e.userMessage,
                isAuthOrWhitelistIssue = true,
                advisorWidgetUrl = widgetUrl
            )
        }
        return BankSathiServiceDetailUiState.Error(
            title = "Connection Issue",
            message = mapExceptionMessage(e),
            advisorWidgetUrl = widgetUrl
        )
    }

    private fun mapExceptionMessage(e: Exception): String = when (e) {
        is UnknownHostException -> "Unable to reach BankSathi servers. Check your internet connection and BANKSATHI_BASE_URL."
        is SocketTimeoutException -> "BankSathi request timed out. Please try again."
        is IOException -> "Network error while communicating with BankSathi: ${e.message ?: "connection interrupted"}."
        else -> e.message?.takeIf { it.isNotBlank() } ?: "Unexpected error communicating with BankSathi."
    }

    private class BankSathiApiException(val userMessage: String) : Exception(userMessage)

    companion object {
        private val INDIAN_MOBILE_REGEX = Regex("^[6-9]\\d{9}$")
        private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
        private val PAN_REGEX = Regex("^[A-Z]{5}[0-9]{4}[A-Z]$")
        private val PINCODE_REGEX = Regex("^[1-9][0-9]{5}$")
        private const val MAX_LOAN_AMOUNT = 100_000_000L

        fun normalizeIndianMobile(raw: String): String {
            val digits = raw.filter { it.isDigit() }
            return when {
                digits.length == 12 && digits.startsWith("91") -> digits.substring(2)
                digits.length == 11 && digits.startsWith("0") -> digits.substring(1)
                else -> digits
            }
        }

        fun maskMobile(clean10Digits: String): String {
            if (clean10Digits.length < 4) return "****"
            return "******${clean10Digits.takeLast(4)}"
        }
    }
}
