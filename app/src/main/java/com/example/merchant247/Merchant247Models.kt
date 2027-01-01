package com.example.merchant247

import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * The 4 active assigned services in the partner's Merchant247 dashboard (`dashboard.merchant247.in/services`).
 */
enum class Merchant247ServiceType(
    val id: String,
    val title: String,
    val subtitle: String,
    val pricingMode: String,
    val description: String
) {
    BBPS(
        id = "bbps",
        title = "BBPS Bill Pay",
        subtitle = "NPCI Bharat Bill Payment",
        pricingMode = "Commission",
        description = "Pay electricity, water, gas, broadband, FASTag, DTH & loan EMIs with live bill fetch."
    ),
    HIGH_COMMISSION_BBPS(
        id = "high_commission_bbps",
        title = "High Commission BBPS",
        subtitle = "Offline BBPS Bill Pay",
        pricingMode = "Commission",
        description = "High-commission utility & bill payment network with idempotent processing."
    ),
    MOBILE_RECHARGE(
        id = "mobile_recharge",
        title = "Mobile Recharge",
        subtitle = "Prepaid Operators & Plans",
        pricingMode = "Commission",
        description = "Browse prepaid circle plans and process instant mobile recharges with live status."
    ),
    CIBIL_REPORT(
        id = "cibil_report",
        title = "CIBIL Report",
        subtitle = "Credit Score & Bureau Report",
        pricingMode = "Charge",
        description = "Fetch official credit report with live quote and compliant cibil-v2 user consent."
    )
}

enum class Merchant247TxStatus(val wireValue: String, val label: String) {
    PENDING("pending", "Pending"),
    SUCCESS("success", "Success"),
    FAILED("failed", "Failed"),
    REFUNDED("refunded", "Refunded"),
    UNKNOWN("unknown", "Unknown");

    val isTerminal: Boolean
        get() = this == SUCCESS || this == FAILED || this == REFUNDED

    companion object {
        fun fromWire(value: String?): Merchant247TxStatus {
            val normalized = value?.trim()?.lowercase().orEmpty()
            return when {
                normalized == "success" || normalized == "completed" || normalized == "settled" -> SUCCESS
                normalized == "pending" || normalized == "processing" || normalized == "initiated" || normalized == "queued" -> PENDING
                normalized == "failed" || normalized == "failure" || normalized == "rejected" -> FAILED
                normalized == "refunded" || normalized == "reversed" -> REFUNDED
                else -> UNKNOWN
            }
        }
    }
}

sealed class Merchant247Result<out T> {
    data class Success<T>(val data: T, val message: String = "", val httpCode: Int = 200) : Merchant247Result<T>()
    data class Error(
        val message: String,
        val httpCode: Int? = null,
        val fieldErrors: Map<String, List<String>> = emptyMap(),
        val isConfigMissing: Boolean = false
    ) : Merchant247Result<Nothing>()
}

// --- Auth & Wallet ---

data class Merchant247AuthToken(
    val tokenType: String,
    val accessToken: String,
    val expiresInSeconds: Long,
    val issuedAtEpochMs: Long = System.currentTimeMillis()
) {
    fun isExpiredOrExpiringSoon(nowEpochMs: Long = System.currentTimeMillis(), safetyMarginSeconds: Long = 60L): Boolean {
        val validUntilMs = issuedAtEpochMs + ((expiresInSeconds - safetyMarginSeconds).coerceAtLeast(0L) * 1000L)
        return nowEpochMs >= validUntilMs
    }
}

data class Merchant247WalletBalance(
    val balance: String,
    val reservedBalance: String,
    val lienAmount: String,
    val availableBalance: String
) {
    val availableAmount: Double
        get() = availableBalance.replace(",", "").trim().toDoubleOrNull()
            ?: balance.replace(",", "").trim().toDoubleOrNull()
            ?: 0.0
}

data class UpiWalletConfirmResult(
    val txnRef: String,
    val upiTxnId: String,
    val approvalRef: String,
    val amount: Double,
    val paymentVerified: Boolean,
    val walletFunded: Boolean,
    val availableBalance: Double?,
    val wallet: Merchant247WalletBalance? = null,
    val message: String = "",
    val gatewayProvider: String = "razorpay",
    val orderStatus: String = "",
    val utr: String = ""
)

enum class UpiCheckoutStage {
    SELECTING_APP,
    LAUNCHING_UPI_APP,
    VERIFYING_WALLET,
    COMPLETING_PROVIDER_PAYMENT,
    AWAITING_WALLET_SETTLEMENT,
    FAILED
}

sealed class PendingProviderPayment {
    abstract val displayTitle: String
    abstract val subtitle: String
    abstract val amount: Double
    abstract val brandName: String
    abstract val categoryHint: String
    abstract val logoUrl: String

    data class MobileRecharge(
        val operatorId: Int,
        val operatorName: String,
        val operatorLogoUrl: String,
        val number: String,
        override val amount: Double,
        val regionCode: String?
    ) : PendingProviderPayment() {
        override val displayTitle: String get() = "$operatorName Prepaid"
        override val subtitle: String get() = "Mobile $number"
        override val brandName: String get() = operatorName
        override val categoryHint: String get() = "Mobile Recharge"
        override val logoUrl: String get() = operatorLogoUrl
    }

    data class QuickRepeatRecharge(
        val biller: SavedBillerRecord,
        val operatorId: Int,
        val operatorName: String,
        val number: String,
        override val amount: Double
    ) : PendingProviderPayment() {
        override val displayTitle: String get() = biller.nickname.ifBlank { operatorName }
        override val subtitle: String get() = "Quick Recharge • $number"
        override val brandName: String get() = operatorName
        override val categoryHint: String get() = "Mobile Recharge"
        override val logoUrl: String get() = biller.logoUrl
    }

    data class BbpsBill(
        val billerAdhoc: Boolean,
        val billerId: String,
        val billerName: String,
        val categoryHintName: String,
        val billerLogoUrl: String,
        val mobileNumber: String,
        val requestId: String,
        override val amount: Double,
        val customerPan: String?,
        val params: Map<String, String>,
        val customerName: String = "",
        val dueDate: String = "",
        val rawBillerResponseJson: String? = null,
        val rawAdditionalInfoJson: String? = null
    ) : PendingProviderPayment() {
        override val displayTitle: String get() = billerName.ifBlank { billerId }
        override val subtitle: String get() = params.values.firstOrNull { it.isNotBlank() } ?: billerId
        override val brandName: String get() = billerName
        override val categoryHint: String get() = categoryHintName
        override val logoUrl: String get() = billerLogoUrl
    }

    data class PrefetchedBill(
        val bill: PrefetchedBillItem
    ) : PendingProviderPayment() {
        override val displayTitle: String get() = bill.billerName
        override val subtitle: String get() = "${bill.categoryLabel} • ${bill.accountNumber}"
        override val amount: Double get() = bill.billAmount
        override val brandName: String get() = bill.billerName
        override val categoryHint: String get() = bill.categoryLabel
        override val logoUrl: String get() = bill.logoUrl
    }

    data class OfflineBbpsBill(
        val providerId: Int,
        val providerName: String,
        val providerLogoUrl: String,
        val categoryHintName: String,
        val customerParams: List<Pair<String, String>>,
        override val amount: Double,
        val referenceId: String?,
        val latitude: String,
        val longitude: String
    ) : PendingProviderPayment() {
        override val displayTitle: String get() = providerName.ifBlank { "Utility Bill" }
        override val subtitle: String get() = customerParams.firstOrNull()?.second.orEmpty().ifBlank { "Express Bill Pay" }
        override val brandName: String get() = providerName
        override val categoryHint: String get() = categoryHintName
        override val logoUrl: String get() = providerLogoUrl
    }

    data class CibilReport(
        val request: CibilFetchRequest,
        override val amount: Double
    ) : PendingProviderPayment() {
        override val displayTitle: String get() = "CIBIL Credit Score Report"
        override val subtitle: String get() = "PAN ${request.pan}"
        override val brandName: String get() = "CIBIL"
        override val categoryHint: String get() = "Credit Score"
        override val logoUrl: String get() = ""
    }

    data class WalletTopUpOnly(
        override val amount: Double
    ) : PendingProviderPayment() {
        override val displayTitle: String get() = "FinMoney Pay Wallet"
        override val subtitle: String get() = "Add money via local UPI app"
        override val brandName: String get() = "Bharat Connect"
        override val categoryHint: String get() = "Wallet"
        override val logoUrl: String get() = ""
    }
}

data class UpiWalletCheckoutSession(
    val pendingPayment: PendingProviderPayment,
    val currentWalletBalance: Double,
    val shortfallAmount: Double,
    val selectedTopUpAmount: Double,
    val selectedPaymentMethod: CheckoutPaymentMethod = CheckoutPaymentMethod.UPI,
    val stage: UpiCheckoutStage = UpiCheckoutStage.SELECTING_APP,
    val activeOrder: UpiPaymentOrder? = null,
    val lastCallback: UpiCallbackResult? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val isUpiConfigMissing: Boolean = false
) {
    val feeBreakdown: ConvenienceFeeBreakdown
        get() = ConvenienceFeeCatalog.calculate(selectedTopUpAmount, selectedPaymentMethod)
}

// --- Mobile Recharge ---

data class MobileOperator(
    val operatorId: Int,
    val operatorName: String,
    val logoUrl: String = ""
)

data class MobileRechargePlan(
    val amount: Double,
    val validity: String,
    val description: String,
    val category: String = "",
    val regionCode: String? = null
)

data class MobilePlansResult(
    val number: String,
    val regionCode: String?,
    val operatorName: String?,
    val circleName: String?,
    val plans: List<MobileRechargePlan>,
    val rawSummary: String = ""
)

data class MobileRechargePaymentResult(
    val transactionId: String,
    val partnerReference: String,
    val status: Merchant247TxStatus,
    val amount: Double,
    val number: String,
    val operatorId: Int,
    val operatorRef: String = "",
    val message: String = ""
)

// --- Online BBPS (NPCI) ---

data class BbpsCategory(
    val id: Int,
    val slug: String,
    val name: String,
    val pricingMode: String = "commission",
    val isActive: Boolean = true
)

data class BbpsBiller(
    val billerId: String,
    val billerName: String,
    val categoryName: String = "",
    val fetchRequirement: String = "",
    val isAdhoc: Boolean = false,
    val coverage: String = "",
    val logoUrl: String = ""
)

data class BbpsBillersPage(
    val billers: List<BbpsBiller>,
    val nextCursor: String? = null
)

data class BbpsInputParamSpec(
    val paramName: String,
    val dataType: String = "ALPHANUMERIC",
    val isOptional: Boolean = false,
    val minLength: Int? = null,
    val maxLength: Int? = null,
    val regex: String? = null,
    val options: List<String> = emptyList(),
    val visibility: String = ""
)

data class BbpsBillerInfo(
    val billerId: String,
    val billerName: String,
    val fetchRequired: Boolean,
    val billerAdhoc: Boolean,
    val inputParams: List<BbpsInputParamSpec>,
    val fetchRequirementMode: String = if (fetchRequired) "MANDATORY" else "NOT_SUPPORTED",
    val paymentExactness: String = "",
    val logoUrl: String = ""
) {
    val isFetchMandatory: Boolean
        get() = fetchRequirementMode.equals("MANDATORY", ignoreCase = true)

    val isFetchSupported: Boolean
        get() = fetchRequired && !fetchRequirementMode.equals("NOT_SUPPORTED", ignoreCase = true)

    val isExactAmountOnly: Boolean
        get() = paymentExactness.equals("Exact", ignoreCase = true)
}

data class BbpsAdditionalInfoItem(
    val name: String,
    val value: String
)

data class BbpsBillFetchResult(
    val requestId: String,
    val billerId: String,
    val customerName: String,
    val billAmount: Double?,
    val dueDate: String,
    val billDate: String,
    val billNumber: String,
    val billPeriod: String,
    val rawBillerResponseJson: String?,
    val rawAdditionalInfoJson: String?,
    val additionalInfoItems: List<BbpsAdditionalInfoItem> = emptyList()
)

data class BbpsPaymentResult(
    val transactionId: String,
    val requestId: String,
    val billerId: String,
    val status: Merchant247TxStatus,
    val amount: Double,
    val message: String = "",
    val isAsyncAccepted: Boolean = false
)

// --- High Commission BBPS (Offline BBPS) ---

data class OfflineBbpsCategory(
    val id: Int,
    val slug: String,
    val name: String,
    val serviceId: Int = 0,
    val isActive: Boolean = true
)

data class OfflineBbpsProvider(
    val id: Int,
    val name: String,
    val categoryId: Int = 0,
    val categoryName: String = "",
    val logoUrl: String = ""
)

data class OfflineBbpsParamSpec(
    val name: String,
    val displayName: String,
    val required: Boolean = true,
    val regex: String? = null,
    val minLength: Int? = null,
    val maxLength: Int? = null,
    val dataType: String = "ALPHANUMERIC",
    val options: List<String> = emptyList()
) {
    fun toBbpsInputParamSpec(): BbpsInputParamSpec = BbpsInputParamSpec(
        paramName = displayName.ifBlank { name },
        dataType = dataType,
        isOptional = !required,
        minLength = minLength?.takeIf { it > 0 },
        maxLength = maxLength?.takeIf { it > 0 },
        regex = regex,
        options = options
    )
}

data class OfflineBbpsProviderParams(
    val providerId: Int,
    val fetchRequired: Boolean,
    val customerParams: List<OfflineBbpsParamSpec>
)

data class OfflineBbpsBillFetchResult(
    val providerId: Int,
    val customerName: String,
    val billAmount: Double?,
    val dueDate: String,
    val billNumber: String,
    val referenceId: String?
)

data class OfflineBbpsPaymentResult(
    val clientId: String,
    val transactionId: String,
    val providerId: Int,
    val status: Merchant247TxStatus,
    val amount: Double,
    val message: String = ""
)

// --- CIBIL Credit Report ---

data class CibilQuote(
    val totalDebitAmountRupees: Double,
    val consentVersion: String,
    val consentText: String
)

data class CibilFetchRequest(
    val fullName: String,
    val dob: String,
    val pan: String,
    val mobile: String,
    val address: String,
    val pincode: String,
    val consent: Boolean,
    val consentVersion: String
)

data class CibilReportResult(
    val transactionId: String,
    val status: Merchant247TxStatus,
    val creditScore: Int?,
    val reportSummary: String,
    val rawReportJson: String?,
    val replayed: Boolean,
    val chargeRupees: Double?,
    val totalDebitAmountRupees: Double?,
    val message: String = ""
)

// --- Local Transaction Ledger / Polling Record ---

data class Merchant247TransactionRecord(
    val id: String,
    val serviceType: Merchant247ServiceType,
    val title: String,
    val subtitle: String,
    val amount: Double,
    val status: Merchant247TxStatus,
    val transactionId: String = "",
    val partnerReference: String = "",
    val offlineClientId: String = "",
    val message: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val lastUpdatedEpochMs: Long = System.currentTimeMillis()
)

/**
 * Strict input validators matching every regex & constraint in the Merchant247 OpenAPI 3.1.2 spec.
 */
object Merchant247Validators {
    private val MOBILE_10_REGEX = Regex("^[0-9]{10}$")
    private val INDIAN_MOBILE_REGEX = Regex("^[6-9][0-9]{9}$")
    private val PAN_REGEX = Regex("^[A-Z]{5}[0-9]{4}[A-Z]$")
    private val PINCODE_REGEX = Regex("^[1-9][0-9]{5}$")
    private val DOB_REGEX = Regex("^\\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])$")
    private val PARTNER_REF_REGEX = Regex("^[A-Za-z0-9_-]{1,64}$")
    private val IDEMPOTENCY_KEY_REGEX = Regex("^[A-Za-z0-9_-]{8,128}$")
    private val LAT_LNG_REGEX = Regex("^-?\\d{1,3}(\\.\\d+)?$")

    const val BBPS_PAN_THRESHOLD_AMOUNT = 50_000.0
    const val MAX_RECHARGE_AMOUNT = 10_000_000.0
    const val REQUIRED_CIBIL_CONSENT_VERSION = "cibil-v2"

    fun isValidTenDigitMobile(value: String): Boolean = MOBILE_10_REGEX.matches(value.trim())

    fun isValidIndianMobile(value: String): Boolean = INDIAN_MOBILE_REGEX.matches(value.trim())

    fun isValidPan(value: String): Boolean = PAN_REGEX.matches(value.trim().uppercase())

    fun isValidPincode(value: String): Boolean = PINCODE_REGEX.matches(value.trim())

    fun isValidDob(value: String): Boolean = DOB_REGEX.matches(value.trim())

    fun isValidPartnerReference(value: String): Boolean = PARTNER_REF_REGEX.matches(value.trim())

    fun isValidIdempotencyKey(value: String): Boolean = IDEMPOTENCY_KEY_REGEX.matches(value.trim())

    fun isValidCoordinate(value: String, isLatitude: Boolean): Boolean {
        val trimmed = value.trim()
        if (!LAT_LNG_REGEX.matches(trimmed)) return false
        val parsed = trimmed.toDoubleOrNull() ?: return false
        return if (isLatitude) parsed in -90.0..90.0 else parsed in -180.0..180.0
    }

    fun hasAtMostTwoDecimals(amount: Double): Boolean {
        if (amount.isNaN() || amount.isInfinite()) return false
        val bd = BigDecimal.valueOf(amount).stripTrailingZeros()
        return bd.scale() <= 2
    }

    fun validateMobileRecharge(
        operatorId: Int,
        number: String,
        amount: Double,
        partnerReference: String
    ): String? {
        if (operatorId < 1) return "Please select a valid mobile operator."
        if (!isValidTenDigitMobile(number)) return "Enter a valid 10-digit mobile number."
        if (amount < 1.0 || amount > MAX_RECHARGE_AMOUNT) return "Recharge amount must be between ₹1 and ₹1,00,00,000."
        if (!hasAtMostTwoDecimals(amount)) return "Amount can have at most 2 decimal places."
        if (!isValidPartnerReference(partnerReference)) return "Invalid partner reference format."
        return null
    }

    fun validateBbpsInputParams(
        specs: List<BbpsInputParamSpec>,
        params: Map<String, String>,
        categoryHint: String = "",
        billerName: String = ""
    ): String? {
        if (specs.isEmpty()) {
            val hasAny = params.values.any { it.trim().isNotBlank() }
            return if (hasAny) null else "Enter the required consumer / service number."
        }
        for (spec in specs) {
            val resolved = BbpsFieldCatalog.resolveField(spec, categoryHint, billerName)
            val rawValue = params[spec.paramName]?.trim().orEmpty()
            val value = if (rawValue.isNotBlank() && resolved.controlType == BbpsFieldControlType.DATE) {
                BbpsFieldCatalog.normalizeDateValue(rawValue, resolved)
            } else {
                rawValue
            }
            if (value.isBlank()) {
                if (!spec.isOptional) {
                    val verb = if (resolved.controlType == BbpsFieldControlType.DROPDOWN) "Select" else "Enter"
                    return "$verb ${spec.paramName}."
                }
                continue
            }

            when (resolved.controlType) {
                BbpsFieldControlType.AMOUNT -> {
                    val parsed = value.toDoubleOrNull()
                    if (parsed == null || parsed <= 0.0 || !hasAtMostTwoDecimals(parsed)) {
                        return "Enter a valid amount in ₹ for ${spec.paramName} (up to 2 decimal places)."
                    }
                }
                BbpsFieldControlType.DATE -> {
                    if (BbpsFieldCatalog.parseDateComponents(value, resolved.dateFormatPattern) == null) {
                        val sample = BbpsFieldCatalog.formatDateForPattern(
                            year = 1992,
                            month1Based = 8,
                            dayOfMonth = 18,
                            pattern = resolved.dateFormatPattern,
                            monthCasing = resolved.dateMonthCasing,
                            regex = spec.regex
                        )
                        return "Enter ${spec.paramName} in ${resolved.dateFormatPattern.uppercase(Locale.US)} format (e.g. $sample)."
                    }
                }
                BbpsFieldControlType.EMAIL -> {
                    if (!value.contains("@") || !value.substringAfter("@").contains(".")) {
                        return "Enter a valid email address for ${spec.paramName}."
                    }
                }
                BbpsFieldControlType.PAN -> {
                    if (!isValidPan(value)) {
                        return "Enter a valid 10-character PAN (e.g. ABCDE1234F)."
                    }
                }
                BbpsFieldControlType.MOBILE,
                BbpsFieldControlType.CARD_LAST4,
                BbpsFieldControlType.CARD_NUMBER,
                BbpsFieldControlType.PRAN_OR_MOBILE,
                BbpsFieldControlType.NUMERIC_ID -> {
                    if (spec.dataType.equals("NUMERIC", ignoreCase = true) && !value.all { it.isDigit() }) {
                        return "${spec.paramName} must contain only digits."
                    }
                }
                BbpsFieldControlType.DROPDOWN,
                BbpsFieldControlType.VEHICLE_NUMBER,
                BbpsFieldControlType.ALPHANUMERIC_ID -> {
                    if (resolved.controlType != BbpsFieldControlType.DROPDOWN &&
                        spec.dataType.equals("NUMERIC", ignoreCase = true) &&
                        !value.all { it.isDigit() }
                    ) {
                        return "${spec.paramName} must contain only digits."
                    }
                }
            }

            spec.minLength?.takeIf { it > 0 }?.let { minLen ->
                if (value.length < minLen) {
                    return if (resolved.controlType == BbpsFieldControlType.DATE) {
                        val sample = BbpsFieldCatalog.formatDateForPattern(
                            year = 1992,
                            month1Based = 8,
                            dayOfMonth = 18,
                            pattern = resolved.dateFormatPattern,
                            monthCasing = resolved.dateMonthCasing,
                            regex = spec.regex
                        )
                        "${spec.paramName} must be in ${resolved.dateFormatPattern.uppercase(Locale.US)} format (e.g. $sample, $minLen characters)."
                    } else if (BbpsCatalogOrganizer.isFirstPremiumBiller(billerName) ||
                        ((spec.paramName.contains("application", ignoreCase = true) ||
                            spec.paramName.contains("proposal", ignoreCase = true)) && value.length >= 6)
                    ) {
                        "${spec.paramName} must be at least $minLen characters. Paying an existing Policy Number ($value)? Switch to the Renewal biller above."
                    } else {
                        "${spec.paramName} must be at least $minLen characters."
                    }
                }
            }
            spec.maxLength?.takeIf { it > 0 }?.let { maxLen ->
                if (value.length > maxLen) {
                    return "${spec.paramName} must be at most $maxLen characters."
                }
            }
            spec.regex?.takeIf { it.isNotBlank() }?.let { pattern ->
                val regex = runCatching { Regex(pattern) }.getOrNull()
                val matched = regex?.let { rx ->
                    rx.matches(value) ||
                        (resolved.controlType == BbpsFieldControlType.ALPHANUMERIC_ID && rx.matches(value.uppercase(Locale.US)))
                } ?: true
                if (!matched) {
                    return if (resolved.controlType == BbpsFieldControlType.DATE) {
                        val sample = BbpsFieldCatalog.formatDateForPattern(
                            year = 1992,
                            month1Based = 8,
                            dayOfMonth = 18,
                            pattern = resolved.dateFormatPattern,
                            monthCasing = resolved.dateMonthCasing,
                            regex = spec.regex
                        )
                        "Enter ${spec.paramName} in ${resolved.dateFormatPattern.uppercase(Locale.US)} format (e.g. $sample)."
                    } else {
                        "Invalid format for ${spec.paramName}."
                    }
                }
            }
        }
        return null
    }

    fun validateBbpsPayment(
        billerId: String,
        mobileNumber: String,
        requestId: String,
        amount: Double,
        customerPan: String?
    ): String? {
        if (billerId.isBlank()) return "Please select a biller."
        if (!isValidTenDigitMobile(mobileNumber)) return "Enter a valid 10-digit customer mobile number."
        if (requestId.isBlank()) return "Fetch bill first or enter a valid request ID."
        if (amount < 0.01) return "Amount must be at least ₹0.01."
        if (!hasAtMostTwoDecimals(amount)) return "Amount can have at most 2 decimal places."
        if (amount > BBPS_PAN_THRESHOLD_AMOUNT) {
            val pan = customerPan?.trim()?.uppercase().orEmpty()
            if (!isValidPan(pan)) {
                return "Valid PAN (e.g. ABCDE1234F) is mandatory for BBPS payments above ₹50,000."
            }
        } else if (!customerPan.isNullOrBlank() && !isValidPan(customerPan)) {
            return "Entered PAN format is invalid (expected ABCDE1234F)."
        }
        return null
    }

    fun validateOfflineBbpsPayment(
        providerId: Int,
        amount: Double,
        latitude: String,
        longitude: String,
        idempotencyKey: String?
    ): String? {
        if (providerId < 1) return "Please select a valid provider."
        if (amount < 0.01) return "Amount must be at least ₹0.01."
        if (!hasAtMostTwoDecimals(amount)) return "Amount can have at most 2 decimal places."
        if (!isValidCoordinate(latitude, isLatitude = true)) return "Enter a valid latitude (-90 to 90)."
        if (!isValidCoordinate(longitude, isLatitude = false)) return "Enter a valid longitude (-180 to 180)."
        if (!idempotencyKey.isNullOrBlank() && !isValidIdempotencyKey(idempotencyKey)) {
            return "Idempotency key must be 8–128 alphanumeric, underscore, or hyphen characters."
        }
        return null
    }

    fun validateCibilFetch(request: CibilFetchRequest): String? {
        val name = request.fullName.trim()
        if (name.length < 3 || name.length > 150) return "Full name must be between 3 and 150 characters."
        if (!isValidDob(request.dob)) return "Enter Date of Birth in YYYY-MM-DD format."
        if (!isValidPan(request.pan)) return "Enter a valid PAN (e.g. ABCDE1234F)."
        if (!isValidIndianMobile(request.mobile)) return "Enter a valid 10-digit Indian mobile number starting with 6–9."
        val addr = request.address.trim()
        if (addr.length < 5 || addr.length > 500) return "Address must be between 5 and 500 characters."
        if (!isValidPincode(request.pincode)) return "Enter a valid 6-digit Indian pincode."
        if (!request.consent) return "You must explicitly accept the CIBIL bureau consent before fetching the report."
        if (request.consentVersion.trim() != REQUIRED_CIBIL_CONSENT_VERSION) {
            return "Consent version must be $REQUIRED_CIBIL_CONSENT_VERSION."
        }
        return null
    }

    fun generatePartnerReference(prefix: String = "FIN"): String {
        val shortUuid = UUID.randomUUID().toString().replace("-", "").take(16).uppercase()
        return "${prefix}_${System.currentTimeMillis()}_$shortUuid".take(64)
    }

    fun generateIdempotencyKey(prefix: String = "IDEMP"): String {
        val uuid = UUID.randomUUID().toString().replace("-", "").uppercase()
        return "${prefix}_${System.currentTimeMillis()}_$uuid".take(128)
    }

    private val PLACEHOLDER_DATE_TOKENS = setOf(
        "null", "n/a", "na", "none", "nil", "-", "--", "---", "tbd",
        "0000-00-00", "0001-01-01", "01-01-0001", "01/01/0001",
        "1900-01-01", "01-01-1900", "01/01/1900", "1900/01/01",
        "1970-01-01", "01-01-1970", "01/01/1970", "1970/01/01"
    )

    private val BILL_DATE_FORMATS = listOf(
        "yyyy-MM-dd",
        "yyyy/MM/dd",
        "dd-MM-yyyy",
        "dd/MM/yyyy",
        "dd MMM yyyy",
        "dd-MMM-yyyy",
        "dd MMMM yyyy",
        "MMM dd, yyyy",
        "MMM d, yyyy",
        "yyyyMMdd"
    )

    private val FOUR_DIGIT_YEAR_REGEX = Regex("""\b(\d{4})\b""")

    /**
     * Parses a bill due date string into UTC epoch milliseconds if it represents a real calendar date
     * (year between 2000 and 2100). Returns null for blanks or sentinel values like `1900-01-01`.
     */
    fun parseBillDueDateEpochMs(raw: String?): Long? {
        val clean = raw?.trim().orEmpty()
        if (clean.isBlank()) return null
        if (clean.lowercase(Locale.US) in PLACEHOLDER_DATE_TOKENS) return null

        val datePart = clean.substringBefore('T').substringBefore(' ').takeIf {
            it.contains('-') || it.contains('/') || (it.length == 8 && it.all(Char::isDigit))
        } ?: clean

        val utc = TimeZone.getTimeZone("UTC")
        for (pattern in BILL_DATE_FORMATS) {
            val candidate = if (pattern.contains(' ')) clean else datePart
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    isLenient = false
                    timeZone = utc
                }.parse(candidate)
            }.getOrNull() ?: continue

            val cal = Calendar.getInstance(utc).apply { time = parsed }
            val year = cal.get(Calendar.YEAR)
            return if (year in 2000..2100) parsed.time else null
        }
        return null
    }

    /**
     * Returns the trimmed date string only if it is a valid, non-placeholder bill date (year 2000..2100).
     * Filters out sentinel dates returned by BBPS/FASTag billers such as `1900-01-01` or `1970-01-01`.
     */
    fun sanitizeBillDate(raw: String?): String {
        val clean = raw?.trim().orEmpty()
        if (clean.isBlank()) return ""
        if (clean.lowercase(Locale.US) in PLACEHOLDER_DATE_TOKENS) return ""
        val parsed = parseBillDueDateEpochMs(clean)
        if (parsed != null) return clean

        val yearMatch = FOUR_DIGIT_YEAR_REGEX.find(clean)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (yearMatch != null && (yearMatch < 2000 || yearMatch > 2100)) return ""
        if (clean.startsWith("0000") || clean.startsWith("0001") || clean.startsWith("1900") || clean.startsWith("1970")) {
            return ""
        }
        return clean
    }

    /**
     * Orders live prefetched bills by soonest real due date first; bills without a valid due date
     * (including filtered sentinel dates like `1900-01-01`) follow ordered by amount descending.
     */
    fun sortPrefetchedBillsByDueDate(
        bills: List<PrefetchedBillItem>,
        excludeRechargeBased: Boolean = true
    ): List<PrefetchedBillItem> {
        return BbpsBillHelpers.deduplicatePrefetchedBills(bills, excludeRechargeBased = excludeRechargeBased)
            .map { bill ->
                val safeDue = sanitizeBillDate(bill.dueDate)
                if (safeDue == bill.dueDate) bill else bill.copy(dueDate = safeDue)
            }.sortedWith(
                compareBy<PrefetchedBillItem>(
                    { parseBillDueDateEpochMs(it.dueDate) ?: Long.MAX_VALUE },
                    { -it.billAmount },
                    { it.billerName.lowercase(Locale.US) }
                )
            )
    }
}
