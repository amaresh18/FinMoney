package com.example.merchant247

import java.util.Locale

/**
 * Pure, unit-testable helpers for:
 * 1. Identifying recharge/prepaid categories (FASTag, DTH, Mobile Prepaid, NCMC/Metro, EV Recharge)
 *    that should never appear as overdue/due bills in Upcoming Payments.
 * 2. Deduplicating saved billers and prefetched bills across brand/billerId/account normalization.
 * 3. Mapping multi-parameter BBPS inputs (e.g., HDFC/HSBC/ICICI/SBI Credit Cards requiring
 *    both Registered Mobile Number and Last 4 digits of Card Number).
 */
object BbpsBillHelpers {

    private val RECHARGE_CATEGORY_TOKENS = listOf(
        "fastag", "fas tag", "netc", "nhai", "ihmcl",
        "prepaid", "dth", "direct to home",
        "ncmc", "metro", "ev recharge", "electric vehicle",
        "fleet card"
    )

    private val MOBILE_PARAM_TOKENS = listOf(
        "mobile", "mob no", "mob number", "mob.", "phone", "telephone", "cell", "contact no", "contact number"
    )
    private val RMN_REGEX = Regex("\\brmn\\b", RegexOption.IGNORE_CASE)
    private val NON_MOBILE_PARAM_EXCLUSIONS = listOf(
        "vrn", "chassis", "engine", "email", "e-mail", "address", "dob", "birth", "name",
        "landline", "std", "fax"
    )

    private val CARD_LAST4_TOKENS = listOf(
        "last 4", "last4", "last four", "4 digit", "four digit", "4-digit", "last digit"
    )

    private val CARD_NUMBER_TOKENS = listOf(
        "card", "credit", "cc ", "card no", "card number"
    )

    private val VEHICLE_PLATE_REGEX = Regex("^[A-Z]{2}\\d{1,2}[A-Z]{1,3}\\d{3,4}$")
    private val MASKED_CARD_PREFIX_REGEX = Regex("^(?:[xX*•\\s-]+)(\\d{4,19})$")

    /**
     * Normalizes an account / consumer / vehicle / card identifier for deduplication.
     * Strips whitespace, dashes, and uppercase normalizes.
     */
    fun normalizeAccountKey(raw: String): String {
        val cleaned = raw.trim()
            .uppercase(Locale.US)
            .replace(" ", "")
            .replace("-", "")
        val unmasked = MASKED_CARD_PREFIX_REGEX.matchEntire(cleaned)?.groupValues?.getOrNull(1)
        return unmasked ?: cleaned
    }

    /**
     * Strips mask prefixes like `XX9005`, `****9005`, `••••9005` while keeping real digits/alphanumerics.
     */
    fun unmaskCardOrAccount(raw: String): String {
        val trimmed = raw.trim()
        val match = MASKED_CARD_PREFIX_REGEX.matchEntire(trimmed)
        return if (match != null) match.groupValues[1] else trimmed
    }

    /**
     * Returns true for prepaid / recharge-based services that are topped up on demand
     * rather than generating mandatory due bills (FASTag, DTH, Mobile Prepaid, Metro/NCMC, EV Recharge).
     */
    fun isRechargeBased(
        brand: SavedBillerBrand?,
        categoryLabel: String = "",
        billerName: String = "",
        bbpsCategoryHint: String = ""
    ): Boolean {
        if (brand != null && (brand.isMobileRecharge || brand == SavedBillerBrand.FASTAG || brand == SavedBillerBrand.DTH)) {
            return true
        }
        val combined = "$categoryLabel $billerName $bbpsCategoryHint".trim().lowercase(Locale.US)
        if (combined.isBlank()) return false
        return RECHARGE_CATEGORY_TOKENS.any { token -> combined.contains(token) }
    }

    fun isRechargeBased(biller: SavedBillerRecord): Boolean =
        isRechargeBased(
            brand = biller.brand,
            categoryLabel = biller.categoryLabel,
            billerName = biller.billerName.ifBlank { biller.nickname },
            bbpsCategoryHint = biller.bbpsCategoryHint
        )

    fun isRechargeBased(bill: PrefetchedBillItem): Boolean =
        isRechargeBased(
            brand = bill.brand,
            categoryLabel = bill.categoryLabel,
            billerName = bill.billerName,
            bbpsCategoryHint = bill.categoryLabel
        )

    /**
     * Detects when a saved biller was historically misclassified (for example, an IDFC FIRST Bank FASTag
     * saved under fallback ELECTRICITY brand) and corrects its brand/category from its real billerName/account.
     */
    fun repairMisclassifiedBrand(record: SavedBillerRecord): SavedBillerRecord {
        val cleanName = record.billerName.trim()
        val normalizedAcc = normalizeAccountKey(record.accountNumber)
        val looksLikeVehiclePlate = VEHICLE_PLATE_REGEX.matches(normalizedAcc)
        val nameLower = cleanName.lowercase(Locale.US)

        val inferredFromName = if (cleanName.isNotBlank()) {
            HistoricalBillerExtractor.inferBrandFromText(cleanName)
        } else {
            null
        }

        val repairedBrand = when {
            nameLower.contains("fastag") || nameLower.contains("netc") || nameLower.contains("nhai") ->
                SavedBillerBrand.FASTAG
            looksLikeVehiclePlate && record.brand == SavedBillerBrand.ELECTRICITY ->
                SavedBillerBrand.FASTAG
            inferredFromName == SavedBillerBrand.CREDIT_CARD && record.brand == SavedBillerBrand.ELECTRICITY ->
                SavedBillerBrand.CREDIT_CARD
            inferredFromName != null && record.brand == SavedBillerBrand.ELECTRICITY && inferredFromName != SavedBillerBrand.ELECTRICITY ->
                inferredFromName
            else -> record.brand
        }

        if (repairedBrand == record.brand) return record
        return record.copy(
            brand = repairedBrand,
            categoryLabel = repairedBrand.defaultCategory,
            bbpsCategoryHint = repairedBrand.bbpsCategoryHint
        )
    }

    /**
     * Canonical deduplication key for a saved biller or prefetched bill so the same real account
     * (e.g. `IDFC FIRST Bank FASTag` / `TS08EV2288`) never appears twice even if stored under two brands.
     */
    fun canonicalBillerKey(
        billerId: String,
        accountNumber: String,
        brand: SavedBillerBrand
    ): String {
        val normAcc = normalizeAccountKey(accountNumber)
        val normId = billerId.trim().uppercase(Locale.US)
        return if (normId.isNotBlank() && normAcc.isNotBlank()) {
            "ID::$normId::$normAcc"
        } else if (normAcc.isNotBlank()) {
            "BRAND::${brand.name}::$normAcc"
        } else {
            "FALLBACK::${brand.name}::$normId"
        }
    }

    /**
     * Collapses duplicate saved biller records (both matching `(billerId, normalizedAccount)` and
     * matching `(brand, normalizedAccount)`), preserving the most complete & accurate record.
     */
    fun deduplicateSavedBillers(records: List<SavedBillerRecord>): List<SavedBillerRecord> {
        val repaired = records.map(::repairMisclassifiedBrand)
        val byCanonicalKey = linkedMapOf<String, SavedBillerRecord>()
        val byBrandAccKey = linkedMapOf<String, String>()

        for (raw in repaired) {
            val normAcc = normalizeAccountKey(raw.accountNumber)
            val normId = raw.billerId.trim().uppercase(Locale.US)
            val canonical = canonicalBillerKey(normId, raw.accountNumber, raw.brand)
            val brandAcc = if (normAcc.isNotBlank()) "${raw.brand.name}::$normAcc" else ""

            val existingKey = when {
                byCanonicalKey.containsKey(canonical) -> canonical
                brandAcc.isNotBlank() && byBrandAccKey.containsKey(brandAcc) -> byBrandAccKey[brandAcc]
                else -> null
            }

            if (existingKey == null) {
                byCanonicalKey[canonical] = raw
                if (brandAcc.isNotBlank()) byBrandAccKey[brandAcc] = canonical
            } else {
                val existing = byCanonicalKey[existingKey]!!
                val merged = mergePreferredSavedBiller(existing, raw)
                byCanonicalKey[existingKey] = merged
                if (brandAcc.isNotBlank()) byBrandAccKey[brandAcc] = existingKey
            }
        }
        return byCanonicalKey.values.sortedByDescending { it.createdAtEpochMs }
    }

    private fun mergePreferredSavedBiller(a: SavedBillerRecord, b: SavedBillerRecord): SavedBillerRecord {
        val primary = if (savedBillerCompleteness(b) > savedBillerCompleteness(a)) b else a
        val secondary = if (primary === b) a else b
        val mergedBrand = when {
            primary.brand == SavedBillerBrand.ELECTRICITY && secondary.brand != SavedBillerBrand.ELECTRICITY &&
                (secondary.billerName.contains("fastag", ignoreCase = true) ||
                    secondary.billerName.contains("credit card", ignoreCase = true) ||
                    VEHICLE_PLATE_REGEX.matches(normalizeAccountKey(secondary.accountNumber))) -> secondary.brand
            else -> primary.brand
        }
        return primary.copy(
            id = primary.id.ifBlank { secondary.id },
            brand = mergedBrand,
            categoryLabel = if (mergedBrand != primary.brand) mergedBrand.defaultCategory else primary.categoryLabel.ifBlank { secondary.categoryLabel },
            bbpsCategoryHint = if (mergedBrand != primary.brand) mergedBrand.bbpsCategoryHint else primary.bbpsCategoryHint.ifBlank { secondary.bbpsCategoryHint },
            billerId = primary.billerId.ifBlank { secondary.billerId },
            billerName = primary.billerName.ifBlank { secondary.billerName },
            paramName = primary.paramName.ifBlank { secondary.paramName },
            savedParams = if (secondary.savedParams.isEmpty()) primary.savedParams else (secondary.savedParams + primary.savedParams.filterValues { it.isNotBlank() }),
            customerMobile = primary.customerMobile.ifBlank { secondary.customerMobile },
            customerName = primary.customerName.ifBlank { secondary.customerName },
            lastAmount = primary.lastAmount ?: secondary.lastAmount,
            lastDueDate = primary.lastDueDate.ifBlank { secondary.lastDueDate },
            operatorId = primary.operatorId ?: secondary.operatorId,
            operatorName = primary.operatorName.ifBlank { secondary.operatorName },
            regionCode = primary.regionCode.ifBlank { secondary.regionCode },
            logoUrl = primary.logoUrl.ifBlank { secondary.logoUrl },
            verifiedFromApi = primary.verifiedFromApi || secondary.verifiedFromApi,
            fromHistory = primary.fromHistory && secondary.fromHistory,
            createdAtEpochMs = maxOf(primary.createdAtEpochMs, secondary.createdAtEpochMs)
        )
    }

    private fun savedBillerCompleteness(r: SavedBillerRecord): Int {
        var score = 0
        if (r.verifiedFromApi) score += 20
        if (r.billerId.isNotBlank()) score += 15
        if (r.savedParams.size > 1) score += 10
        if (r.paramName.isNotBlank()) score += 5
        if (r.customerName.isNotBlank()) score += 4
        if ((r.lastAmount ?: 0.0) > 0.0) score += 4
        if (r.customerMobile.isNotBlank()) score += 3
        if (r.billerName.isNotBlank()) score += 2
        if (r.brand != SavedBillerBrand.ELECTRICITY) score += 2
        return score
    }

    /**
     * Deduplicates live prefetched bills across billerId+account, brand+account, billerRecordId, and requestId.
     * Optionally excludes recharge-based items (FASTag, DTH, Prepaid, NCMC) so they never appear as overdue dues.
     */
    fun deduplicatePrefetchedBills(
        bills: List<PrefetchedBillItem>,
        excludeRechargeBased: Boolean = true
    ): List<PrefetchedBillItem> {
        val seenKeys = linkedMapOf<String, PrefetchedBillItem>()
        val seenRequestIds = mutableSetOf<String>()
        val seenBrandAcc = mutableMapOf<String, String>()

        for (bill in bills) {
            if (excludeRechargeBased && isRechargeBased(bill)) continue
            if (bill.billAmount <= 0.0) continue

            val canonical = canonicalBillerKey(bill.billerId, bill.accountNumber, bill.brand)
            val brandAcc = "${bill.brand.name}::${normalizeAccountKey(bill.accountNumber)}"
            val reqId = bill.requestId.trim()

            if (reqId.isNotBlank() && seenRequestIds.contains(reqId)) continue

            val existingKey = when {
                seenKeys.containsKey(canonical) -> canonical
                seenBrandAcc.containsKey(brandAcc) -> seenBrandAcc[brandAcc]
                else -> null
            }

            if (existingKey == null) {
                seenKeys[canonical] = bill
                seenBrandAcc[brandAcc] = canonical
                if (reqId.isNotBlank()) seenRequestIds.add(reqId)
            } else {
                val existing = seenKeys[existingKey]!!
                // Keep the freshest entry (or the one with a valid due date if the other lacks one)
                val existingHasDue = Merchant247Validators.sanitizeBillDate(existing.dueDate).isNotBlank()
                val newHasDue = Merchant247Validators.sanitizeBillDate(bill.dueDate).isNotBlank()
                val pickNew = when {
                    newHasDue && !existingHasDue -> true
                    !newHasDue && existingHasDue -> false
                    else -> bill.fetchedAtEpochMs >= existing.fetchedAtEpochMs
                }
                if (pickNew) {
                    seenKeys[existingKey] = bill
                }
                if (reqId.isNotBlank()) seenRequestIds.add(reqId)
            }
        }
        return seenKeys.values.toList()
    }

    /**
     * Builds the complete BBPS parameter map for ANY biller — crucially supporting 2+ parameter
     * Credit Card billers (e.g., HDFC Bank, HSBC, ICICI, SBI Card, Axis, Kotak, IDFC) where
     * Registered Mobile Number AND Last 4 Digits of Card Number are both required.
     */
    fun buildBbpsParams(
        specs: List<BbpsInputParamSpec>,
        savedParams: Map<String, String> = emptyMap(),
        primaryAccount: String = "",
        primaryParamName: String = "",
        mobileNumber: String = "",
        categoryHint: String = "",
        billerName: String = ""
    ): Map<String, String> {
        val result = linkedMapOf<String, String>()
        val cleanMobile = HistoricalBillerExtractor.normalizeIndianMobile(mobileNumber)
        val unmaskedAccount = unmaskCardOrAccount(primaryAccount)
        val accountDigits = unmaskedAccount.filter(Char::isDigit)

        // Preserve any non-blank saved params first if no specs are provided
        if (specs.isEmpty()) {
            savedParams.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) result[k.trim()] = v.trim()
            }
            if (result.isEmpty() && unmaskedAccount.isNotBlank()) {
                val key = primaryParamName.ifBlank { "Consumer Number" }
                result[key] = unmaskedAccount
            }
            return result
        }

        // Lookup saved param values case-insensitively
        val savedLower = savedParams
            .filter { it.key.isNotBlank() && it.value.isNotBlank() }
            .mapKeys { it.key.trim().lowercase(Locale.US) }

        var usedPrimaryAccount = false

        for (spec in specs) {
            val specKey = spec.paramName.trim()
            if (specKey.isBlank()) continue
            val specLower = specKey.lowercase(Locale.US)
            val resolved = BbpsFieldCatalog.resolveField(spec, categoryHint, billerName)

            val savedDirect = savedLower[specLower]?.trim().orEmpty().ifBlank {
                if (resolved.controlType == BbpsFieldControlType.DATE) {
                    savedLower.entries.firstOrNull { (k, v) ->
                        (k.contains("dob") || k.contains("d.o.b") || k.contains("birth") || k.contains("date")) &&
                            BbpsFieldCatalog.parseDateComponents(v, resolved.dateFormatPattern) != null
                    }?.value?.trim().orEmpty()
                } else {
                    ""
                }
            }
            if (savedDirect.isNotBlank()) {
                val sanitized = if (resolved.controlType == BbpsFieldControlType.DATE) {
                    BbpsFieldCatalog.normalizeDateValue(savedDirect, resolved)
                } else {
                    BbpsFieldCatalog.sanitizeInput(savedDirect, resolved)
                }
                if (sanitized.isNotBlank()) {
                    result[specKey] = sanitized
                    if (specKey.equals(primaryParamName, ignoreCase = true)) {
                        usedPrimaryAccount = true
                    }
                    continue
                }
            }

            // Explicit mobile / phone / PRAN-or-mobile parameter
            val isMobileField = resolved.allowPrefillMobile &&
                (resolved.controlType == BbpsFieldControlType.MOBILE ||
                    resolved.controlType == BbpsFieldControlType.PRAN_OR_MOBILE)
            if (isMobileField) {
                // For PRAN/Mobile dual fields prefer a saved 12-digit PRAN if provided
                if (resolved.controlType == BbpsFieldControlType.PRAN_OR_MOBILE &&
                    accountDigits.length == 12 &&
                    !usedPrimaryAccount
                ) {
                    result[specKey] = accountDigits
                    usedPrimaryAccount = true
                } else if (cleanMobile.isNotBlank() &&
                    BbpsFieldCatalog.isPrefillAllowedForField(resolved, cleanMobile, isFromMobileSource = true) &&
                    isLengthCompatible(cleanMobile, spec) &&
                    (resolved.effectiveMaxLength == null || resolved.effectiveMaxLength >= cleanMobile.length)
                ) {
                    result[specKey] = cleanMobile
                }
                continue
            }

            // Never auto-fill dropdowns, dates, amounts, emails, or PANs from generic account strings
            if (!resolved.allowPrefillPrimaryAccount) continue

            // Explicit Last-4 digits of Credit Card parameter
            if (resolved.controlType == BbpsFieldControlType.CARD_LAST4) {
                if (accountDigits.length >= 4 &&
                    BbpsFieldCatalog.isPrefillAllowedForField(resolved, accountDigits, isFromMobileSource = false)
                ) {
                    result[specKey] = accountDigits.takeLast(4)
                    usedPrimaryAccount = true
                }
                continue
            }

            // Card number / vehicle / primary account / consumer number parameter
            val matchesPrimaryName = primaryParamName.isNotBlank() &&
                specKey.equals(primaryParamName.trim(), ignoreCase = true)
            val isCardOrAccountField = resolved.controlType == BbpsFieldControlType.CARD_NUMBER ||
                resolved.controlType == BbpsFieldControlType.VEHICLE_NUMBER ||
                CARD_NUMBER_TOKENS.any { specLower.contains(it) } ||
                specLower.contains("consumer") || specLower.contains("account") ||
                specLower.contains("service") || specLower.contains("usn") ||
                specLower.contains("ca ") || specLower.contains("vehicle") ||
                specLower.contains("policy") || specLower.contains("application") ||
                specLower.contains("proposal") || specLower.contains("subscriber") ||
                specLower.contains("loan") || specLower.contains("folio")

            if (!usedPrimaryAccount && unmaskedAccount.isNotBlank() && (matchesPrimaryName || isCardOrAccountField)) {
                val candidate = if (spec.dataType.equals("NUMERIC", ignoreCase = true)) {
                    accountDigits
                } else {
                    unmaskedAccount
                }
                if (candidate.isNotBlank() &&
                    BbpsFieldCatalog.isPrefillAllowedForField(resolved, candidate, isFromMobileSource = false)
                ) {
                    val fitted = fitToSpecLength(candidate, spec)
                    if (isLengthCompatible(fitted, spec)) {
                        result[specKey] = BbpsFieldCatalog.sanitizeInput(fitted, resolved)
                        usedPrimaryAccount = true
                    }
                }
            }
        }

        // Last-resort fill: ONLY if a single compatible ID field remained empty and primaryAccount fits safely
        if (!usedPrimaryAccount && unmaskedAccount.isNotBlank()) {
            val singleCandidate = specs.firstOrNull { spec ->
                val resolved = BbpsFieldCatalog.resolveField(spec, categoryHint, billerName)
                resolved.allowPrefillPrimaryAccount &&
                    !resolved.allowPrefillMobile &&
                    result[spec.paramName].isNullOrBlank()
            }
            if (singleCandidate != null) {
                val resolved = BbpsFieldCatalog.resolveField(singleCandidate, categoryHint, billerName)
                val candidate = if (singleCandidate.dataType.equals("NUMERIC", ignoreCase = true)) {
                    if (resolved.controlType == BbpsFieldControlType.CARD_LAST4 && accountDigits.length >= 4) {
                        accountDigits.takeLast(4)
                    } else {
                        accountDigits
                    }
                } else {
                    unmaskedAccount
                }
                if (candidate.isNotBlank() &&
                    BbpsFieldCatalog.isPrefillAllowedForField(resolved, candidate, isFromMobileSource = false) &&
                    isLengthCompatible(candidate, singleCandidate)
                ) {
                    result[singleCandidate.paramName] = BbpsFieldCatalog.sanitizeInput(
                        fitToSpecLength(candidate, singleCandidate),
                        resolved
                    )
                }
            }
        }

        return result
    }

    fun isMobileParamSpec(spec: BbpsInputParamSpec): Boolean {
        val lower = spec.paramName.trim().lowercase(Locale.US)
        if (lower.isBlank()) return false
        if (NON_MOBILE_PARAM_EXCLUSIONS.any { lower.contains(it) }) return false
        if (spec.dataType.equals("ALPHA", ignoreCase = true)) return false
        if (RMN_REGEX.containsMatchIn(lower)) return true
        return MOBILE_PARAM_TOKENS.any { lower.contains(it) }
    }

    fun isLast4CardParamSpec(spec: BbpsInputParamSpec): Boolean {
        val lower = spec.paramName.lowercase(Locale.US)
        if (lower.contains("6")) return false
        if (CARD_LAST4_TOKENS.any { lower.contains(it) }) return true
        return spec.maxLength == 4 &&
            spec.dataType.equals("NUMERIC", ignoreCase = true) &&
            CARD_NUMBER_TOKENS.any { lower.contains(it) }
    }

    private fun fitToSpecLength(value: String, spec: BbpsInputParamSpec): String {
        val maxLen = spec.maxLength?.takeIf { it > 0 } ?: return value.trim()
        return value.trim().take(maxLen)
    }

    private fun isLengthCompatible(value: String, spec: BbpsInputParamSpec): Boolean {
        val minLen = spec.minLength?.takeIf { it > 0 } ?: return true
        return value.length >= minLen
    }

    /**
     * Returns required BBPS parameters that are still blank or fail validation.
     */
    fun missingRequiredParams(
        specs: List<BbpsInputParamSpec>,
        params: Map<String, String>
    ): List<String> {
        return specs
            .filter { !it.isOptional && params[it.paramName].isNullOrBlank() }
            .map { it.paramName }
    }
}
