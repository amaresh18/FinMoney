package com.example.merchant247

import java.util.Calendar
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

enum class BbpsMonthCasing {
    TITLE,
    UPPER,
    LOWER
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
    val dateMonthCasing: BbpsMonthCasing = BbpsMonthCasing.TITLE,
    val allowPrefillMobile: Boolean = false,
    val allowPrefillPrimaryAccount: Boolean = false
)

/**
 * Resolves raw BBPS biller input parameters into appropriate Indian fintech UI controls
 * (dropdown selectors, date pickers with automatic format conversion, ₹ amount fields,
 * uppercase vehicle registration inputs, 4-digit card inputs, 10-digit mobile inputs,
 * email inputs, etc.) across all Bharat Connect online & offline biller categories.
 */
object BbpsFieldCatalog {

    private val DATE_WORD_REGEX =
        Regex("\\b(dob|d\\.o\\.b|birthdate|birth date|date|anniversary)\\b", RegexOption.IGNORE_CASE)

    private val PERSON_NAME_WORD_REGEX =
        Regex("\\bname\\b", RegexOption.IGNORE_CASE)

    private val MONTH_NAMES_TITLE = arrayOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    )

    private val MONTH_NAME_TO_INDEX = mapOf(
        "jan" to 1, "january" to 1,
        "feb" to 2, "february" to 2,
        "mar" to 3, "march" to 3,
        "apr" to 4, "april" to 4,
        "may" to 5,
        "jun" to 6, "june" to 6,
        "jul" to 7, "july" to 7,
        "aug" to 8, "august" to 8,
        "sep" to 9, "sept" to 9, "september" to 9,
        "oct" to 10, "october" to 10,
        "nov" to 11, "november" to 11,
        "dec" to 12, "december" to 12
    )

    private val AMOUNT_TOKENS = listOf(
        "amount", "contribution", "amt", "rs.", "(rs", "rupee", "inr", "₹",
        "deposit value", "emi amount", "premium amount", "sip amount", "recharge value",
        "installment value", "fee value"
    )

    private val EXPLICIT_DATE_FORMAT_TOKENS = listOf(
        "dd-mmm-yyyy", "dd/mmm/yyyy", "dd mmm yyyy",
        "dd-mmm-yy", "dd/mmm/yy", "dd mmm yy",
        "mmm-yyyy", "mmm/yyyy",
        "yyyy-mm-dd", "yyyy/mm/dd",
        "dd-mm-yyyy", "dd/mm/yyyy",
        "mm-dd-yyyy", "mm/dd/yyyy",
        "dd-mm-yy", "dd/mm/yy",
        "ddmmyyyy", "yyyymmdd",
        "mm/yyyy", "mm-yyyy", "mmyyyy"
    )

    private val EMAIL_TOKENS = listOf("email", "e-mail", "mail id")

    private val EXPLICIT_VEHICLE_TOKENS = listOf(
        "vehicle", "vrn", "car number", "car no", "bike number", "number plate"
    )

    private val AMBIGUOUS_REG_TOKENS = listOf(
        "reg no", "registration number", "registration no", "reg. no"
    )

    private val VEHICLE_CATEGORY_HINTS = listOf(
        "fastag", "fas tag", "netc", "nhai", "ihmcl", "challan", "traffic",
        "transport", "rto", "vehicle", "fleet", "ev ", "motor", "toll"
    )

    private val VEHICLE_NON_PLATE_EXCLUSIONS = listOf(
        "class", "type", "model", "make", "category", "wheel", "owner", "name"
    )

    private val CREDIT_CARD_CONTEXT_HINTS = listOf(
        "credit card", "credit", "cc bill", "cc ", "card payment"
    )

    private val NON_CREDIT_CARD_TOKENS = listOf(
        "smart card", "viewing card", "vc card", "vc no", "vc number",
        "metro", "ncmc", "fleet card", "health card", "id card", "ration card", "green card"
    )

    private val PAN_TOKENS = listOf("pan number", "pan no", "customer pan", "donor pan")

    private val LANDLINE_TOKENS = listOf("landline", "std code", "with std")

    private val GENDER_DEFAULT_OPTIONS = listOf("Male", "Female", "Other")
    private val NPS_TIER_OPTIONS = listOf("Tier I", "Tier II")
    private val PAYMENT_FREQUENCY_OPTIONS = listOf("Monthly", "Quarterly", "Half Yearly", "Yearly")

    /**
     * Resolves a single BBPS input parameter into its UI control type, dropdown choices,
     * placeholder, helper text, length limits, date pattern, and safe prefill rules.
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

        // 2. Date / DOB / Period-Date fields -> Material 3 Calendar + automatic format conversion
        val isDateField = spec.dataType.equals("DATE", ignoreCase = true) ||
            DATE_WORD_REGEX.containsMatchIn(labelLower) ||
            EXPLICIT_DATE_FORMAT_TOKENS.any { labelLower.contains(it) }
        if (isDateField) {
            val pattern = detectDatePattern(labelLower, spec.regex, minLen, maxLen)
            val casing = detectDateMonthCasing(spec.regex, pattern)
            val displayPattern = pattern.uppercase(Locale.US)
            val sampleDate = formatDateForPattern(
                year = 1992,
                month1Based = 8,
                dayOfMonth = 18,
                pattern = pattern,
                monthCasing = casing,
                regex = spec.regex
            )
            val helper = buildList {
                if (spec.isOptional) add("Optional")
                add("Tap calendar icon • Format $displayPattern (e.g. $sampleDate)")
            }.joinToString(" • ")
            return BbpsResolvedFieldSpec(
                spec = spec,
                controlType = BbpsFieldControlType.DATE,
                placeholder = "$displayPattern (e.g. $sampleDate)",
                helperText = helper,
                effectiveMinLength = minLen ?: pattern.length,
                effectiveMaxLength = maxLen ?: pattern.length,
                dateFormatPattern = pattern,
                dateMonthCasing = casing,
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

        // 5. Person / Account Holder Name fields (must stay text, never forced to numeric card/mobile)
        if (PERSON_NAME_WORD_REGEX.containsMatchIn(labelLower) &&
            !labelLower.contains("username") &&
            !labelLower.contains("user name")
        ) {
            val helper = buildList {
                if (spec.isOptional) add("Optional")
                formatLengthHint(minLen, maxLen)?.let { add(it) }
            }.joinToString(" • ")
            return BbpsResolvedFieldSpec(
                spec = spec,
                controlType = BbpsFieldControlType.ALPHANUMERIC_ID,
                placeholder = "Enter $label",
                helperText = helper,
                effectiveMinLength = minLen,
                effectiveMaxLength = maxLen,
                allowPrefillMobile = false,
                allowPrefillPrimaryAccount = false
            )
        }

        // 6. Vehicle Registration Number (VRN) — FASTag / eChallan / Transport only
        val hasExplicitVehicleWord = EXPLICIT_VEHICLE_TOKENS.any { labelLower.contains(it) }
        val hasAmbiguousRegWord = AMBIGUOUS_REG_TOKENS.any { labelLower.contains(it) } &&
            VEHICLE_CATEGORY_HINTS.any { catLower.contains(it) }
        val isVehicleField = (hasExplicitVehicleWord || hasAmbiguousRegWord) &&
            !VEHICLE_NON_PLATE_EXCLUSIONS.any { labelLower.contains(it) } &&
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

        // 7. PRAN / Mobile dual field (National Pension System)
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

        // 8. Credit Card Last 4 digits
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

        // 9. Credit Card Number (strictly credit-card context, never DTH Viewing Card / NCMC / Metro)
        val isNonCreditCard = NON_CREDIT_CARD_TOKENS.any { labelLower.contains(it) } ||
            catLower.contains("dth") || catLower.contains("cable") ||
            catLower.contains("metro") || catLower.contains("ncmc") || catLower.contains("fleet")
        val looksLikeCreditCardNumber = !isNonCreditCard &&
            (labelLower.contains("credit card") ||
                ((labelLower.contains("card number") || labelLower.contains("card no")) &&
                    (CREDIT_CARD_CONTEXT_HINTS.any { catLower.contains(it) } || catLower.isBlank()))) &&
            !BbpsBillHelpers.isMobileParamSpec(spec)
        if (looksLikeCreditCardNumber) {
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

        // 10. Explicit Mobile / Phone / RMN fields (never Landline/STD)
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

        // 11. PAN fields (not composite PAN/Aadhaar)
        if ((labelLower == "pan" || PAN_TOKENS.any { labelLower.contains(it) }) &&
            !labelLower.contains("aadhaar") &&
            !labelLower.contains("tan")
        ) {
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

        // 12. Numeric / Alphanumeric account identifiers with category-aware placeholders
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
     * Extracts clean dropdown values from simple regex alternations such as
     * `^(Tier I|Tier II)$`, `^(?:Monthly|Quarterly|Yearly)$`, or `^(Half\-Yearly|Yearly)$`.
     */
    fun extractRegexDropdownOptions(regex: String?): List<String> {
        var inner = regex?.trim().orEmpty()
        if (inner.isBlank()) return emptyList()
        inner = inner.removePrefix("^").removeSuffix("$").trim()
        if (inner.startsWith("(?:") && inner.endsWith(")")) {
            inner = inner.substring(3, inner.length - 1).trim()
        } else if (inner.startsWith("(") && inner.endsWith(")")) {
            inner = inner.substring(1, inner.length - 1).trim()
        }
        if (!inner.contains("|")) return emptyList()
        val regexMetaChars = charArrayOf('[', ']', '{', '}', '*', '+', '?', '\\', '^', '$', '(', ')')
        val options = inner
            .replace("\\-", "-")
            .replace("\\/", "/")
            .split("|")
            .map { it.trim() }
        if (options.size !in 2..25) return emptyList()
        if (options.any { opt -> opt.isBlank() || opt.length > 48 || opt.any { ch -> ch in regexMetaChars } }) {
            return emptyList()
        }
        return options.distinct()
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

    /**
     * Detects exact expected date pattern from parameter label first, then `spec.regex`, then lengths.
     */
    fun detectDatePattern(
        labelLower: String,
        regex: String? = null,
        minLen: Int? = null,
        maxLen: Int? = null
    ): String {
        // 1. Explicit pattern hints in parameter label (most specific patterns checked first)
        when {
            labelLower.contains("dd-mmm-yyyy") -> return "dd-MMM-yyyy"
            labelLower.contains("dd/mmm/yyyy") -> return "dd/MMM/yyyy"
            labelLower.contains("dd mmm yyyy") -> return "dd MMM yyyy"
            labelLower.contains("dd-mmm-yy") -> return "dd-MMM-yy"
            labelLower.contains("dd/mmm/yy") -> return "dd/MMM/yy"
            labelLower.contains("dd mmm yy") -> return "dd MMM yy"
            labelLower.contains("mmm-yyyy") -> return "MMM-yyyy"
            labelLower.contains("mmm/yyyy") -> return "MMM/yyyy"
            labelLower.contains("yyyy-mm-dd") -> return "yyyy-MM-dd"
            labelLower.contains("yyyy/mm/dd") -> return "yyyy/MM/dd"
            labelLower.contains("dd-mm-yyyy") -> return "dd-MM-yyyy"
            labelLower.contains("dd/mm/yyyy") -> return "dd/MM/yyyy"
            labelLower.contains("mm-dd-yyyy") -> return "MM-dd-yyyy"
            labelLower.contains("mm/dd/yyyy") -> return "MM/dd/yyyy"
            labelLower.contains("dd-mm-yy") -> return "dd-MM-yy"
            labelLower.contains("dd/mm/yy") -> return "dd/MM/yy"
            labelLower.contains("ddmmyyyy") -> return "ddMMyyyy"
            labelLower.contains("yyyymmdd") -> return "yyyyMMdd"
            labelLower.contains("mm/yyyy") -> return "MM/yyyy"
            labelLower.contains("mm-yyyy") -> return "MM-yyyy"
            labelLower.contains("mmyyyy") -> return "MMyyyy"
        }

        // 2. Regex-based format detection (for fields labeled only "DOB" or "Date of Birth")
        val rx = regex?.trim().orEmpty()
        if (rx.isNotBlank()) {
            val rxLower = rx.lowercase(Locale.US)
            val compiled = runCatching { Regex(rx) }.getOrNull()
            if (compiled != null) {
                val probeCandidates = listOf(
                    "dd-MMM-yyyy" to listOf("18-Aug-1992", "18-AUG-1992"),
                    "dd/MMM/yyyy" to listOf("18/Aug/1992", "18/AUG/1992"),
                    "dd MMM yyyy" to listOf("18 Aug 1992", "18 AUG 1992"),
                    "yyyy-MM-dd" to listOf("1992-08-18"),
                    "yyyy/MM/dd" to listOf("1992/08/18"),
                    "dd-MM-yyyy" to listOf("18-08-1992"),
                    "dd/MM/yyyy" to listOf("18/08/1992"),
                    "MM-dd-yyyy" to listOf("08-18-1992"),
                    "MM/dd/yyyy" to listOf("08/18/1992"),
                    "ddMMyyyy" to listOf("18081992"),
                    "yyyyMMdd" to listOf("19920818"),
                    "MMM-yyyy" to listOf("Aug-1992", "AUG-1992"),
                    "MMM/yyyy" to listOf("Aug/1992", "AUG/1992"),
                    "MM/yyyy" to listOf("08/1992"),
                    "MM-yyyy" to listOf("08-1992"),
                    "MMyyyy" to listOf("081992"),
                    "dd-MM-yy" to listOf("18-08-92"),
                    "dd/MM/yy" to listOf("18/08/92")
                )
                for ((pattern, samples) in probeCandidates) {
                    if (samples.any { compiled.matches(it) }) {
                        return pattern
                    }
                }
            }
            when {
                rxLower.contains("jan") || rxLower.contains("[a-z]{3}") || rxLower.contains("[a-z]{3,3}") -> {
                    return when {
                        rxLower.contains("/") -> "dd/MMM/yyyy"
                        rxLower.contains(" ") -> "dd MMM yyyy"
                        else -> "dd-MMM-yyyy"
                    }
                }
                Regex("^\\^?\\(?(\\\\d|0-9|\\[0-9\\]|19|20).*\\{4\\}-").containsMatchIn(rxLower) -> return "yyyy-MM-dd"
                Regex("^\\^?(\\\\d|\\[0-9\\])\\{8\\}\\$?$").matches(rxLower) -> return "ddMMyyyy"
                Regex("^\\^?(\\\\d|\\[0-9\\])\\{6\\}\\$?$").matches(rxLower) -> return "MMyyyy"
                rxLower.contains("-") && !rxLower.contains("/") -> return "dd-MM-yyyy"
                rxLower.contains("/") && !rxLower.contains("-") -> return "dd/MM/yyyy"
            }
        }

        // 3. Length-based hints
        if (minLen == 11 && (maxLen == null || maxLen == 11)) {
            return "dd-MMM-yyyy"
        }
        if (minLen != null && maxLen != null && minLen == maxLen) {
            return when (minLen) {
                11 -> "dd-MMM-yyyy"
                8 -> "ddMMyyyy"
                7 -> "MM/yyyy"
                6 -> "MMyyyy"
                else -> "dd/MM/yyyy"
            }
        }
        return "dd/MM/yyyy"
    }

    private fun detectDateMonthCasing(regex: String?, pattern: String): BbpsMonthCasing {
        if (!pattern.contains("MMM")) return BbpsMonthCasing.TITLE
        val rx = regex?.trim().orEmpty()
        if (rx.isNotBlank()) {
            val compiled = runCatching { Regex(rx) }.getOrNull()
            if (compiled != null) {
                val titleSample = formatDateWithCasing(1992, 8, 18, pattern, BbpsMonthCasing.TITLE)
                val upperSample = formatDateWithCasing(1992, 8, 18, pattern, BbpsMonthCasing.UPPER)
                val lowerSample = formatDateWithCasing(1992, 8, 18, pattern, BbpsMonthCasing.LOWER)
                val titleOk = compiled.matches(titleSample)
                val upperOk = compiled.matches(upperSample)
                val lowerOk = compiled.matches(lowerSample)
                if (upperOk && !titleOk) return BbpsMonthCasing.UPPER
                if (titleOk && !upperOk) return BbpsMonthCasing.TITLE
                if (lowerOk && !titleOk && !upperOk) return BbpsMonthCasing.LOWER
                if (upperOk && titleOk && rx.contains("JAN") && !rx.contains("Jan")) return BbpsMonthCasing.UPPER
            }
        }
        return BbpsMonthCasing.TITLE
    }

    fun formatDateForPattern(
        year: Int,
        month1Based: Int,
        dayOfMonth: Int,
        pattern: String,
        monthCasing: BbpsMonthCasing = BbpsMonthCasing.TITLE,
        regex: String? = null
    ): String {
        val preferred = formatDateWithCasing(year, month1Based, dayOfMonth, pattern, monthCasing)
        val rx = regex?.trim().orEmpty()
        if (rx.isNotBlank() && pattern.contains("MMM")) {
            val compiled = runCatching { Regex(rx) }.getOrNull()
            if (compiled != null && !compiled.matches(preferred)) {
                val candidates = listOf(
                    formatDateWithCasing(year, month1Based, dayOfMonth, pattern, BbpsMonthCasing.TITLE),
                    formatDateWithCasing(year, month1Based, dayOfMonth, pattern, BbpsMonthCasing.UPPER),
                    formatDateWithCasing(year, month1Based, dayOfMonth, pattern, BbpsMonthCasing.LOWER)
                )
                candidates.firstOrNull { compiled.matches(it) }?.let { return it }
            }
        }
        return preferred
    }

    private fun formatDateWithCasing(
        year: Int,
        month1Based: Int,
        dayOfMonth: Int,
        pattern: String,
        monthCasing: BbpsMonthCasing
    ): String {
        val dd = dayOfMonth.toString().padStart(2, '0')
        val mm = month1Based.toString().padStart(2, '0')
        val yyyy = year.toString().padStart(4, '0')
        val yy = (year % 100).toString().padStart(2, '0')
        val baseMmm = MONTH_NAMES_TITLE[(month1Based - 1).coerceIn(0, 11)]
        val mmm = when (monthCasing) {
            BbpsMonthCasing.TITLE -> baseMmm
            BbpsMonthCasing.UPPER -> baseMmm.uppercase(Locale.US)
            BbpsMonthCasing.LOWER -> baseMmm.lowercase(Locale.US)
        }
        return when (pattern) {
            "dd-MMM-yyyy" -> "$dd-$mmm-$yyyy"
            "dd/MMM/yyyy" -> "$dd/$mmm/$yyyy"
            "dd MMM yyyy" -> "$dd $mmm $yyyy"
            "dd-MMM-yy" -> "$dd-$mmm-$yy"
            "dd/MMM/yy" -> "$dd/$mmm/$yy"
            "dd MMM yy" -> "$dd $mmm $yy"
            "MMM-yyyy" -> "$mmm-$yyyy"
            "MMM/yyyy" -> "$mmm/$yyyy"
            "yyyy-MM-dd" -> "$yyyy-$mm-$dd"
            "yyyy/MM/dd" -> "$yyyy/$mm/$dd"
            "dd-MM-yyyy" -> "$dd-$mm-$yyyy"
            "dd/MM/yyyy" -> "$dd/$mm/$yyyy"
            "MM-dd-yyyy" -> "$mm-$dd-$yyyy"
            "MM/dd/yyyy" -> "$mm/$dd/$yyyy"
            "dd-MM-yy" -> "$dd-$mm-$yy"
            "dd/MM/yy" -> "$dd/$mm/$yy"
            "ddMMyyyy" -> "$dd$mm$yyyy"
            "yyyyMMdd" -> "$yyyy$mm$dd"
            "MM/yyyy" -> "$mm/$yyyy"
            "MM-yyyy" -> "$mm-$yyyy"
            "MMyyyy" -> "$mm$yyyy"
            else -> "$dd/$mm/$yyyy"
        }
    }

    /**
     * Parses ANY common Indian / ISO date input string into `(year, month1Based, dayOfMonth)`,
     * returning `null` for incomplete strings or invalid calendar dates (like 31 Feb).
     */
    fun parseDateComponents(raw: String, preferredPattern: String = "dd/MM/yyyy"): Triple<Int, Int, Int>? {
        val clean = raw.trim()
        if (clean.isBlank()) return null

        // Compact 8-digit forms: ddMMyyyy or yyyyMMdd
        if (clean.length == 8 && clean.all(Char::isDigit)) {
            val yearFirst = clean.substring(0, 4).toInt()
            val monthMiddle = clean.substring(4, 6).toInt()
            val dayLast = clean.substring(6, 8).toInt()

            val dayFirst = clean.substring(0, 2).toInt()
            val monthFirst = clean.substring(2, 4).toInt()
            val yearLast = clean.substring(4, 8).toInt()

            val yyyyMmDd = validCalendarDateOrNull(yearFirst, monthMiddle, dayLast)
            val ddMmYyyy = validCalendarDateOrNull(yearLast, monthFirst, dayFirst)
            return if (preferredPattern == "yyyyMMdd") {
                yyyyMmDd ?: ddMmYyyy
            } else {
                ddMmYyyy ?: yyyyMmDd
            }
        }

        // Compact 6-digit MMyyyy
        if (clean.length == 6 && clean.all(Char::isDigit)) {
            val mm = clean.substring(0, 2).toInt()
            val yyyy = clean.substring(2, 6).toInt()
            return validCalendarDateOrNull(yyyy, mm, 1)
        }

        val tokens = clean.split("/", "-", " ", ".").map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.size == 2) {
            // Month + Year formats (MM/yyyy, MMM-yyyy)
            val first = tokens[0]
            val second = tokens[1]
            val month = first.toIntOrNull() ?: MONTH_NAME_TO_INDEX[first.lowercase(Locale.US)]
            val year = normalizeYearToken(second)
            if (month != null && year != null) {
                return validCalendarDateOrNull(year, month, 1)
            }
            return null
        }

        if (tokens.size != 3) return null

        // Year-first numeric format: yyyy-MM-dd or yyyy/MM/dd
        if (tokens[0].length == 4 && tokens[0].all(Char::isDigit)) {
            val year = tokens[0].toIntOrNull() ?: return null
            val month = tokens[1].toIntOrNull() ?: MONTH_NAME_TO_INDEX[tokens[1].lowercase(Locale.US)] ?: return null
            val day = tokens[2].toIntOrNull() ?: return null
            return validCalendarDateOrNull(year, month, day)
        }

        // Day-first with named month (18-Aug-1992, 18 AUG 1992, 18/Aug/92)
        val midMonthName = MONTH_NAME_TO_INDEX[tokens[1].lowercase(Locale.US)]
        if (midMonthName != null) {
            val day = tokens[0].toIntOrNull() ?: return null
            val year = normalizeYearToken(tokens[2]) ?: return null
            return validCalendarDateOrNull(year, midMonthName, day)
        }

        // Numeric 3-part delimited format (dd/MM/yyyy vs MM/dd/yyyy)
        val p0 = tokens[0].toIntOrNull() ?: return null
        val p1 = tokens[1].toIntOrNull() ?: return null
        val year = normalizeYearToken(tokens[2]) ?: return null

        val isMonthFirstPreferred = preferredPattern.startsWith("MM-dd") || preferredPattern.startsWith("MM/dd")
        return if (isMonthFirstPreferred) {
            validCalendarDateOrNull(year, p0, p1) ?: validCalendarDateOrNull(year, p1, p0)
        } else {
            validCalendarDateOrNull(year, p1, p0) ?: validCalendarDateOrNull(year, p0, p1)
        }
    }

    private fun normalizeYearToken(token: String): Int? {
        if (!token.all(Char::isDigit)) return null
        val raw = token.toIntOrNull() ?: return null
        return when (token.length) {
            4 -> raw
            2 -> if (raw <= 35) 2000 + raw else 1900 + raw
            else -> null
        }
    }

    private fun validCalendarDateOrNull(year: Int, month1Based: Int, day: Int): Triple<Int, Int, Int>? {
        if (year !in 1900..2100 || month1Based !in 1..12 || day !in 1..31) return null
        val cal = Calendar.getInstance().apply {
            isLenient = false
            clear()
            set(year, month1Based - 1, day)
        }
        return runCatching {
            cal.get(Calendar.DAY_OF_MONTH) // throws IllegalArgumentException for 31 Feb, 31 Apr, etc.
            Triple(year, month1Based, day)
        }.getOrNull()
    }

    /**
     * Converts any valid entered/saved date string (e.g. `18/08/1992`, `18-08-1992`, `1992-08-18`,
     * `18081992`, `18/Aug/1992`) into the biller's exact expected date format (`dd-MMM-yyyy`, etc.).
     * Preserves user-supplied month casing if it already conforms to pattern & regex.
     */
    fun normalizeDateValue(raw: String, resolved: BbpsResolvedFieldSpec): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        val parsed = parseDateComponents(trimmed, resolved.dateFormatPattern) ?: return trimmed

        // Check if trimmed already conforms to the exact target separator + structure + regex
        val (year, month, day) = parsed
        val exactRegex = resolved.spec.regex?.takeIf { it.isNotBlank() }?.let { pat ->
            runCatching { Regex(pat) }.getOrNull()
        }
        val title = formatDateForPattern(year, month, day, resolved.dateFormatPattern, BbpsMonthCasing.TITLE, resolved.spec.regex)
        val upper = formatDateForPattern(year, month, day, resolved.dateFormatPattern, BbpsMonthCasing.UPPER, resolved.spec.regex)

        if (resolved.dateFormatPattern.contains("MMM")) {
            if (trimmed.equals(title, ignoreCase = true) && trimmed.length == title.length) {
                if (exactRegex == null || exactRegex.matches(trimmed)) {
                    // Only keep exact typed casing when valid; otherwise snap to regex-approved form
                    return if (trimmed == title || trimmed == upper) trimmed else title
                }
            }
        } else if (trimmed == title && (exactRegex == null || exactRegex.matches(trimmed))) {
            return trimmed
        }

        return formatDateForPattern(
            year = year,
            month1Based = month,
            dayOfMonth = day,
            pattern = resolved.dateFormatPattern,
            monthCasing = resolved.dateMonthCasing,
            regex = resolved.spec.regex
        )
    }

    /**
     * Normalizes all parameters (converting all DATE fields to the biller's expected format
     * and casing, uppercasing VRN/PAN, trimming text) before validation or network submission.
     */
    fun normalizeParams(
        specs: List<BbpsInputParamSpec>,
        params: Map<String, String>,
        categoryHint: String = "",
        billerName: String = ""
    ): Map<String, String> {
        if (specs.isEmpty()) return params.mapValues { (_, v) -> v.trim() }
        val normalized = linkedMapOf<String, String>()
        val specByName = specs.associateBy { it.paramName }
        for (spec in specs) {
            val raw = params[spec.paramName]?.trim().orEmpty()
            if (raw.isBlank()) continue
            val resolved = resolveField(spec, categoryHint, billerName)
            val normalizedVal = when (resolved.controlType) {
                BbpsFieldControlType.DATE -> normalizeDateValue(raw, resolved)
                BbpsFieldControlType.ALPHANUMERIC_ID -> {
                    val sanitized = sanitizeInput(raw, resolved)
                    val pattern = spec.regex?.takeIf { it.isNotBlank() }
                    if (pattern != null) {
                        val rx = runCatching { Regex(pattern) }.getOrNull()
                        val upper = sanitized.uppercase(Locale.US)
                        if (rx != null && !rx.matches(sanitized) && rx.matches(upper)) upper else sanitized
                    } else {
                        sanitized
                    }
                }
                else -> sanitizeInput(raw, resolved)
            }
            normalized[spec.paramName] = normalizedVal
        }
        // Preserve any extra keys not listed in specs
        params.forEach { (k, v) ->
            if (!specByName.containsKey(k) && v.isNotBlank()) {
                normalized[k] = v.trim()
            }
        }
        return normalized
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
        labelLower.contains("application") || labelLower.contains("proposal") -> "Enter application / proposal number"
        labelLower.contains("loan") -> "Enter loan account number"
        labelLower.contains("challan") -> "Enter challan number"
        labelLower.contains("subscriber") || labelLower.contains("vc ") || catLower.contains("dth") ->
            "Enter Subscriber ID / VC No."
        catLower.contains("metro") || catLower.contains("ncmc") -> "Enter Metro / NCMC Card No."
        labelLower.contains("pran") -> "12-digit PRAN"
        labelLower.contains("folio") -> "Enter folio number"
        labelLower.contains("property") || labelLower.contains("assessment") -> "Enter Property / Assessment ID"
        labelLower.contains("student") || labelLower.contains("enrollment") || labelLower.contains("admission") ||
            labelLower.contains("roll") || (catLower.contains("education") && labelLower.contains("reg")) ->
            "Enter Student / Registration ID"
        labelLower.contains("flat") || labelLower.contains("unit") -> "Enter Flat / Unit number"
        LANDLINE_TOKENS.any { labelLower.contains(it) } ||
            (catLower.contains("landline") && labelLower.contains("number")) ->
            "STD code + landline number"
        labelLower.contains("billing unit") || labelLower == "bu" || labelLower.contains("bu code") ->
            "e.g. 4-digit BU code"
        labelLower.contains("pin code") || labelLower.contains("pincode") || labelLower.contains("postal") ->
            "6-digit PIN code"
        labelLower.contains("bp ") || labelLower.contains("crn") -> "Enter BP / CRN number"
        labelLower.contains("usn") || labelLower.contains("service") || labelLower.contains("consumer") ||
            labelLower.contains("ca ") || labelLower.contains("k no") ->
            "Enter number from your bill"
        labelLower.contains("patient") || labelLower.contains("uhid") -> "Enter Patient ID / UHID"
        else -> "Enter ${labelLower.replaceFirstChar { it.uppercaseChar() }}"
    }

    /**
     * Safely sanitizes user input without ever truncating to 0 characters when maxLength is 0/unset.
     * For DATE fields containing letters (e.g. `dd-MMM-yyyy`), permits letters & spaces, and
     * automatically converts alternate pasted date strings (e.g. `18/08/1992` into `ddMMyyyy`).
     */
    fun sanitizeInput(raw: String, resolved: BbpsResolvedFieldSpec): String {
        val maxCap = resolved.effectiveMaxLength
        if (resolved.controlType == BbpsFieldControlType.DATE) {
            val allowsLetters = resolved.dateFormatPattern.contains("MMM")
            val allowsSpaces = resolved.dateFormatPattern.contains(" ")
            val trimmedRaw = raw.trim()
            // If user pasted a complete date in an incompatible format (e.g. "18-Aug-1992" into dd/MM/yyyy or "18/08/1992" into ddMMyyyy), convert directly
            if (trimmedRaw.length >= 6 &&
                ((trimmedRaw.any(Char::isLetter) && !allowsLetters) || (maxCap != null && maxCap > 0 && trimmedRaw.length > maxCap))
            ) {
                val parsed = parseDateComponents(trimmedRaw, resolved.dateFormatPattern)
                if (parsed != null) {
                    val converted = formatDateForPattern(
                        year = parsed.first,
                        month1Based = parsed.second,
                        dayOfMonth = parsed.third,
                        pattern = resolved.dateFormatPattern,
                        monthCasing = resolved.dateMonthCasing,
                        regex = resolved.spec.regex
                    )
                    return if (maxCap != null && maxCap > 0) converted.take(maxCap) else converted
                }
            }
            val filtered = raw.filter { ch ->
                ch.isDigit() ||
                    ch == '/' ||
                    ch == '-' ||
                    (allowsLetters && ch.isLetter()) ||
                    (allowsSpaces && ch == ' ')
            }
            // Allow typing 10-char dd/MM/yyyy into any date field >= 8 chars so auto-conversion can convert on blur/submit
            val typingCap = maxOf(maxCap ?: 11, if (filtered.contains('/') || filtered.contains('-')) 11 else 8)
            return filtered.take(typingCap)
        }

        val filtered = when (resolved.controlType) {
            BbpsFieldControlType.DROPDOWN -> raw.trim()
            BbpsFieldControlType.DATE -> raw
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
            BbpsFieldControlType.EMAIL -> raw.filter { !it.isWhitespace() }
            BbpsFieldControlType.ALPHANUMERIC_ID -> raw
        }
        return if (maxCap != null && maxCap > 0) filtered.take(maxCap) else filtered
    }

    /**
     * Guards against accidentally prefilling account/phone strings into incompatible fields
     * (such as Dropdowns, Dates, Amounts, Emails, Names, PANs, or Vehicle Registration Numbers).
     */
    fun isPrefillAllowedForField(
        resolved: BbpsResolvedFieldSpec,
        candidateValue: String,
        isFromMobileSource: Boolean
    ): Boolean {
        val trimmed = candidateValue.trim()
        if (trimmed.isBlank()) return false
        return when (resolved.controlType) {
            BbpsFieldControlType.DROPDOWN ->
                resolved.dropdownOptions.any { it.equals(trimmed, ignoreCase = true) }
            BbpsFieldControlType.DATE ->
                !isFromMobileSource && parseDateComponents(trimmed, resolved.dateFormatPattern) != null
            BbpsFieldControlType.AMOUNT,
            BbpsFieldControlType.EMAIL,
            BbpsFieldControlType.PAN -> false
            BbpsFieldControlType.MOBILE ->
                isFromMobileSource || HistoricalBillerExtractor.normalizeIndianMobile(trimmed).length == 10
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
            BbpsFieldControlType.ALPHANUMERIC_ID -> !isFromMobileSource && resolved.allowPrefillPrimaryAccount
        }
    }
}
