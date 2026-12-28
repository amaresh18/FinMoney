package com.example.merchant247

import java.util.Locale

enum class BbpsFieldControlType {
    DROPDOWN,
    DATE,
    AMOUNT,
    MOBILE,
    CARD_LAST4,
    CARD_NUMBER,
    EMAIL,
    VEHICLE_NUMBER,
    PAN,
    PRAN_OR_MOBILE,
    NUMERIC_ID,
    ALPHANUMERIC_ID
}

data class BbpsResolvedFieldSpec(
    val spec: BbpsInputParamSpec,
    val controlType: BbpsFieldControlType,
    val dropdownOptions: List<String> = emptyList(),
    val placeholder: String = "",
    val helperText: String = "",
    val effectiveMinLength: Int? = spec.minLength?.takeIf { it > 0 },
    val effectiveMaxLength: Int? = spec.maxLength?.takeIf { it > 0 },
    val dateFormatPattern: String = "dd/MM/yyyy",
    val allowPrefillMobile: Boolean = false,
    val allowPrefillPrimaryAccount: Boolean = false
)

/**
 * Resolves raw BBPS biller input parameters into appropriate Indian fintech UI controls
 * (dropdown selectors, date pickers, ₹ amount fields, uppercase vehicle registration inputs,
 * 4-digit card inputs, 10-digit mobile inputs, email inputs, etc.) modeled after PhonePe,
 * Amazon Pay, Paytm, and CRED.
 */
object BbpsFieldCatalog {

    private val PURE_ALTERNATION_REGEX = Regex("^\\^?\\(?([A-Za-z0-9 _./-]+(?:\\|[A-Za-z0-9 _./-]+)+)\\)?\\$?$")

    private val AMOUNT_TOKENS = listOf(
        "amount", "contribution", "amt", "rs.", "(rs", "rupee", "inr", "₹",
        "deposit value", "emi amount", "premium amount", "sip amount", "recharge value"
    )

    private val DATE_TOKENS = listOf(
        "dob", "date of birth", "birth date", "birthdate", "date(", "date ", "bill date",
        "due date", "dd/mm/yyyy", "dd-mm-yyyy", "yyyy-mm-dd", "mm/yyyy"
    )

    private val EMAIL_TOKENS = listOf("email", "e-mail", "mail id")

    private val VEHICLE_TOKENS = listOf(
        "vehicle", "vrn", "reg no", "registration number", "reg. no", "car number", "plate"
    )

    private val PAN_TOKENS = listOf("pan number", "pan no", "customer pan")

    private val GENDER_DEFAULT_OPTIONS = listOf("Male", "Female", "Other")
    private val NPS_TIER_OPTIONS = listOf("Tier I", "Tier II")
    private val PAYMENT_FREQUENCY_OPTIONS = listOf("Monthly", "Quarterly", "Half Yearly", "Yearly")

    /**
     * Resolves a single BBPS input parameter into its UI control type, dropdown choices,
     * placeholder, helper text, length limits, and safe prefill rules.
     */
    fun resolveField(
        spec: BbpsInputParamSpec,
        categoryHint: String = "",
        billerName: String = ""
    ): BbpsResolvedFieldSpec {
        val label = spec.paramName.trim()
        val labelLower = label.lowercase(Locale.US)
        val catLower = "$categoryHint $billerName".lowercase(Locale.US)
        val minLen = spec.minLength?.takeIf { it > 0 }
        val maxLen = spec.maxLength?.takeIf { it > 0 }
        val isNumericType = spec.dataType.equals("NUMERIC", ignoreCase = true)

        // 1. Explicit API options -> Regex alternation -> Category-standard dropdown fallbacks
        val explicitOptions = spec.options.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val regexOptions = if (explicitOptions.isEmpty()) extractRegexDropdownOptions(spec.regex) else emptyList()
        val fallbackOptions = if (explicitOptions.isEmpty() && regexOptions.isEmpty()) {
            resolveStandardDropdownFallback(labelLower, catLower)
        } else {
            emptyList()
        }
        val dropdownOptions = when {
            explicitOptions.isNotEmpty() -> explicitOptions
            regexOptions.isNotEmpty() -> regexOptions
            else -> fallbackOptions
        }

        if (dropdownOptions.isNotEmpty()) {
            val helper = buildList {
                if (spec.isOptional) add("Optional")
                add("Select an option")
            }.joinToString(" • ")
            return BbpsResolvedFieldSpec(
                spec = spec,
                controlType = BbpsFieldControlType.DROPDOWN,
                dropdownOptions = dropdownOptions,
                placeholder = "Select $label",
                helperText = helper,
                effectiveMinLength = minLen,
                effectiveMaxLength = maxLen,
                allowPrefillMobile = false,
                allowPrefillPrimaryAccount = false
            )
        }

        // 2. Date / DOB fields -> Material 3 Calendar DatePickerDialog
        val isDateField = spec.dataType.equals("DATE", ignoreCase = true) ||
            DATE_TOKENS.any { labelLower.contains(it) }
        if (isDateField) {
            val pattern = detectDatePattern(labelLower)
            val displayPattern = pattern.uppercase(Locale.US)
            val helper = buildList {
                if (spec.isOptional) add("Optional")
                add("Tap calendar icon • Format $displayPattern")
            }.joinToString(" • ")
            return BbpsResolvedFieldSpec(
                spec = spec,
                controlType = BbpsFieldControlType.DATE,
                placeholder = displayPattern,
                helperText = helper,
                effectiveMinLength = minLen,
                effectiveMaxLength = maxLen ?: pattern.length,
                dateFormatPattern = pattern,
                allowPrefillMobile = false,
                allowPrefillPrimaryAccount = false
            )
        }

        // 3. Amount / Contribution / Premium input fields
        if (AMOUNT_TOKENS.any { labelLower.contains(it) }) {
            val helper = buildList {
                if (spec.isOptional) add("Optional")
                add("Enter amount in ₹")
            }.joinToString(" • ")
            return BbpsResolvedFieldSpec(
                spec = spec,
                controlType = BbpsFieldControlType.AMOUNT,
                placeholder = "e.g. 500",
                helperText = helper,
                effectiveMinLength = minLen,
                effectiveMaxLength = maxLen ?: 12,
                allowPrefillMobile = false,
                allowPrefillPrimaryAccount = false
            )
        }

        // 4. Email ID fields
        if (EMAIL_TOKENS.any { labelLower.contains(it) }) {
            return BbpsResolvedFieldSpec(
                spec = spec,
                controlType = BbpsFieldControlType.EMAIL,
                placeholder = "e.g. name@example.com",
                helperText = if (spec.isOptional) "Optional • Registered email address" else "Enter registered email address",
                effectiveMinLength = minLen,
                effectiveMaxLength = maxLen,
                allowPrefillMobile = false,
                allowPrefillPrimaryAccount = false
            )
        }

        // 5. Vehicle Registration Number (VRN) — eChallan / FASTag
        val isVehicleField = VEHICLE_TOKENS.any { labelLower.contains(it) } &&
            !BbpsBillHelpers.isMobileParamSpec(spec)
        if (isVehicleField) {
            val helper = buildList {
                if (spec.isOptional) add("Optional")
                add("No spaces • e.g. TS09AB1234")
                formatLengthHint(minLen, maxLen)?.let { add(it) }
            }.joinToString(" • ")
            return BbpsResolvedFieldSpec(
                spec = spec,
                controlType = BbpsFieldControlType.VEHICLE_NUMBER,
                placeholder = "e.g. TS09AB1234",
                helperText = helper,
                effectiveMinLength = minLen,
                effectiveMaxLength = maxLen ?: 15,
                allowPrefillMobile = false,
                allowPrefillPrimaryAccount = true
            )
        }

        // 6. PRAN / Mobile dual field (National Pension System)
        if (labelLower.contains("pran") && labelLower.contains("mobile")) {
            return BbpsResolvedFieldSpec(
                spec = spec,
                controlType = BbpsFieldControlType.PRAN_OR_MOBILE,
                placeholder = "12-digit PRAN or 10-digit Mobile",
                helperText = "Enter your 12-digit PRAN or registered 10-digit mobile number",
                effectiveMinLength = minLen ?: 10,
                effectiveMaxLength = maxLen ?: 12,
                allowPrefillMobile = true,
                allowPrefillPrimaryAccount = true
            )
        }

        // 7. Credit Card Last 4 digits
        if (BbpsBillHelpers.isLast4CardParamSpec(spec)) {
            return BbpsResolvedFieldSpec(
                spec = spec,
                controlType = BbpsFieldControlType.CARD_LAST4,
                placeholder = "e.g. 4321",
                helperText = "Last 4 digits on your credit card",
                effectiveMinLength = 4,
                effectiveMaxLength = 4,
                allowPrefillMobile = false,
                allowPrefillPrimaryAccount = true
            )
        }

        // 8. Full Credit Card Number
        if ((labelLower.contains("card number") || labelLower.contains("card no") || labelLower.contains("credit card")) &&
            !BbpsBillHelpers.isMobileParamSpec(spec)
        ) {
            return BbpsResolvedFieldSpec(
                spec = spec,
                controlType = BbpsFieldControlType.CARD_NUMBER,
                placeholder = "Enter card number as printed",
                helperText = formatLengthHint(minLen, maxLen) ?: "15–16 digits",
                effectiveMinLength = minLen,
                effectiveMaxLength = maxLen ?: 19,
                allowPrefillMobile = false,
                allowPrefillPrimaryAccount = true
            )
        }

        // 9. Explicit Mobile / Phone / RMN fields
        if (BbpsBillHelpers.isMobileParamSpec(spec)) {
            val helper = buildList {
                if (spec.isOptional) add("Optional")
                add("10-digit mobile number")
            }.joinToString(" • ")
            return BbpsResolvedFieldSpec(
                spec = spec,
                controlType = BbpsFieldControlType.MOBILE,
                placeholder = "10-digit mobile number",
                helperText = helper,
                effectiveMinLength = minLen ?: 10,
                effectiveMaxLength = maxLen ?: 10,
                allowPrefillMobile = true,
                allowPrefillPrimaryAccount = false
            )
        }

        // 10. PAN fields
        if (labelLower == "pan" || PAN_TOKENS.any { labelLower.contains(it) }) {
            return BbpsResolvedFieldSpec(
                spec = spec,
                controlType = BbpsFieldControlType.PAN,
                placeholder = "e.g. ABCDE1234F",
                helperText = "10-character PAN",
                effectiveMinLength = 10,
                effectiveMaxLength = 10,
                allowPrefillMobile = false,
                allowPrefillPrimaryAccount = false
            )
        }

        // 11. Numeric / Alphanumeric account identifiers with category-aware placeholders
        val controlType = if (isNumericType) {
            BbpsFieldControlType.NUMERIC_ID
        } else {
            BbpsFieldControlType.ALPHANUMERIC_ID
        }
        val placeholder = resolveCategoryPlaceholder(labelLower, catLower)
        val helper = buildList {
            if (spec.isOptional) add("Optional")
            formatLengthHint(minLen, maxLen)?.let { add(it) }
            if (isNumericType && minLen == null && maxLen == null) add("Numbers only")
        }.joinToString(" • ")

        return BbpsResolvedFieldSpec(
            spec = spec,
            controlType = controlType,
            placeholder = placeholder,
            helperText = helper,
            effectiveMinLength = minLen,
            effectiveMaxLength = maxLen,
            allowPrefillMobile = false,
            allowPrefillPrimaryAccount = true
        )
    }

    /**
     * Extracts clean dropdown values from simple regex alternations like `^(Tier I|Tier II)$`.
     */
    fun extractRegexDropdownOptions(regex: String?): List<String> {
        val trimmed = regex?.trim().orEmpty()
        if (trimmed.isBlank()) return emptyList()
        val match = PURE_ALTERNATION_REGEX.matchEntire(trimmed) ?: return emptyList()
        val options = match.groupValues[1]
            .split("|")
            .map { it.trim() }
            .filter { it.isNotBlank() && it.length <= 40 }
            .distinct()
        return if (options.size in 2..20) options else emptyList()
    }

    private fun resolveStandardDropdownFallback(labelLower: String, catLower: String): List<String> = when {
        // National Pension System (NPS) Tier selector
        labelLower == "tier" || labelLower.contains("nps tier") ||
            (labelLower.contains("tier") && (catLower.contains("pension") || catLower.contains("nps"))) ->
            NPS_TIER_OPTIONS
        labelLower == "gender" || labelLower.contains("sex") ->
            GENDER_DEFAULT_OPTIONS
        (labelLower.contains("frequency") || labelLower.contains("payment mode")) &&
            (catLower.contains("insurance") || catLower.contains("mutual") || catLower.contains("recurring")) ->
            PAYMENT_FREQUENCY_OPTIONS
        else -> emptyList()
    }

    private fun detectDatePattern(labelLower: String): String = when {
        labelLower.contains("yyyy-mm-dd") -> "yyyy-MM-dd"
        labelLower.contains("dd-mm-yyyy") -> "dd-MM-yyyy"
        labelLower.contains("dd/mm/yyyy") -> "dd/MM/yyyy"
        labelLower.contains("mm/yyyy") -> "MM/yyyy"
        else -> "dd/MM/yyyy"
    }

    fun formatDateForPattern(year: Int, month1Based: Int, dayOfMonth: Int, pattern: String): String {
        val dd = dayOfMonth.toString().padStart(2, '0')
        val mm = month1Based.toString().padStart(2, '0')
        val yyyy = year.toString().padStart(4, '0')
        return when (pattern) {
            "yyyy-MM-dd" -> "$yyyy-$mm-$dd"
            "dd-MM-yyyy" -> "$dd-$mm-$yyyy"
            "MM/yyyy" -> "$mm/$yyyy"
            else -> "$dd/$mm/$yyyy"
        }
    }

    private fun formatLengthHint(minLen: Int?, maxLen: Int?): String? = when {
        minLen != null && maxLen != null ->
            if (minLen == maxLen) "$minLen characters" else "$minLen–$maxLen characters"
        minLen != null -> "Min $minLen characters"
        maxLen != null -> "Max $maxLen characters"
        else -> null
    }

    private fun resolveCategoryPlaceholder(labelLower: String, catLower: String): String = when {
        labelLower.contains("lpg") -> "17-digit LPG ID"
        labelLower.contains("policy") -> "Enter policy number"
        labelLower.contains("loan") -> "Enter loan account number"
        labelLower.contains("challan") -> "Enter challan number"
        labelLower.contains("subscriber") || labelLower.contains("vc ") || catLower.contains("dth") ->
            "Enter Subscriber ID / VC No."
        labelLower.contains("pran") -> "12-digit PRAN"
        labelLower.contains("folio") -> "Enter folio number"
        labelLower.contains("property") || labelLower.contains("assessment") -> "Enter Property / Assessment ID"
        labelLower.contains("student") || labelLower.contains("enrollment") || labelLower.contains("admission") || labelLower.contains("roll") ->
            "Enter Student / Enrollment ID"
        labelLower.contains("flat") || labelLower.contains("unit") -> "Enter Flat / Unit number"
        labelLower.contains("landline") -> "STD code + landline number"
        labelLower.contains("billing unit") || labelLower == "bu" -> "e.g. 4-digit BU code"
        labelLower.contains("bp ") || labelLower.contains("crn") -> "Enter BP / CRN number"
        labelLower.contains("usn") || labelLower.contains("service") || labelLower.contains("consumer") || labelLower.contains("ca ") || labelLower.contains("k no") ->
            "Enter number from your bill"
        labelLower.contains("patient") || labelLower.contains("uhid") -> "Enter Patient ID / UHID"
        else -> "Enter ${labelLower.replaceFirstChar { it.uppercaseChar() }}"
    }

    /**
     * Safely sanitizes user input without ever truncating to 0 characters when maxLength is 0/unset.
     */
    fun sanitizeInput(raw: String, resolved: BbpsResolvedFieldSpec): String {
        val maxCap = resolved.effectiveMaxLength
        val filtered = when (resolved.controlType) {
            BbpsFieldControlType.DROPDOWN -> raw.trim()
            BbpsFieldControlType.DATE -> raw.filter { it.isDigit() || it == '/' || it == '-' }
            BbpsFieldControlType.AMOUNT -> {
                val cleaned = raw.filter { it.isDigit() || it == '.' }
                val firstDot = cleaned.indexOf('.')
                if (firstDot == -1) cleaned
                else cleaned.substring(0, firstDot + 1) + cleaned.substring(firstDot + 1).replace(".", "").take(2)
            }
            BbpsFieldControlType.MOBILE,
            BbpsFieldControlType.CARD_LAST4,
            BbpsFieldControlType.CARD_NUMBER,
            BbpsFieldControlType.PRAN_OR_MOBILE,
            BbpsFieldControlType.NUMERIC_ID -> raw.filter(Char::isDigit)
            BbpsFieldControlType.VEHICLE_NUMBER -> raw.uppercase(Locale.US).filter { it.isLetterOrDigit() }
            BbpsFieldControlType.PAN -> raw.uppercase(Locale.US).filter { it.isLetterOrDigit() }
            BbpsFieldControlType.EMAIL -> raw.trim()
            BbpsFieldControlType.ALPHANUMERIC_ID -> raw
        }
        return if (maxCap != null && maxCap > 0) filtered.take(maxCap) else filtered
    }

    /**
     * Guards against accidentally prefilling account/phone strings into incompatible fields
     * (such as Dropdowns, Dates, Amounts, Emails, or Vehicle Registration Numbers).
     */
    fun isPrefillAllowedForField(resolved: BbpsResolvedFieldSpec, candidateValue: String, isFromMobileSource: Boolean): Boolean {
        val trimmed = candidateValue.trim()
        if (trimmed.isBlank()) return false
        return when (resolved.controlType) {
            BbpsFieldControlType.DROPDOWN ->
                resolved.dropdownOptions.any { it.equals(trimmed, ignoreCase = true) }
            BbpsFieldControlType.DATE,
            BbpsFieldControlType.AMOUNT,
            BbpsFieldControlType.EMAIL,
            BbpsFieldControlType.PAN -> false
            BbpsFieldControlType.MOBILE -> isFromMobileSource || HistoricalBillerExtractor.normalizeIndianMobile(trimmed).length == 10
            BbpsFieldControlType.PRAN_OR_MOBILE -> {
                val digits = trimmed.filter(Char::isDigit)
                digits.length == 10 || digits.length == 12
            }
            BbpsFieldControlType.VEHICLE_NUMBER -> {
                if (isFromMobileSource) return false
                // Reject pure 10-digit mobile numbers as vehicle registration numbers
                !(trimmed.length == 10 && trimmed.all(Char::isDigit))
            }
            BbpsFieldControlType.CARD_LAST4 -> !isFromMobileSource && trimmed.filter(Char::isDigit).length >= 4
            BbpsFieldControlType.CARD_NUMBER -> !isFromMobileSource && trimmed.filter(Char::isDigit).length >= 8
            BbpsFieldControlType.NUMERIC_ID -> !isFromMobileSource && trimmed.any(Char::isDigit)
            BbpsFieldControlType.ALPHANUMERIC_ID -> !isFromMobileSource
        }
    }
}
