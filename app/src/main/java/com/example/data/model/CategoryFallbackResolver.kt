package com.example.data.model

/**
 * Single source of truth for safely resolving category strings to active [DebitCategory] values
 * so deleted custom categories or unknown/legacy labels fall back cleanly to [DebitCategory.GENERAL]
 * without breaking existing records, learned rules, or cloud backups.
 *
 * Note: All built-in categories remain distinct and active unless explicitly merged/removed.
 */
object CategoryFallbackResolver {

    val DEFAULT_FALLBACK: DebitCategory = DebitCategory.GENERAL

    /**
     * Optional alias map for friendly labels and transfer synonyms only.
     * Built-in active categories are intentionally NOT merged here.
     */
    private val ALIAS_FALLBACK_MAP: Map<String, DebitCategory> = mapOf(
        "FOOD" to DebitCategory.OUTSIDE_FOOD,
        "GROCERY" to DebitCategory.GROCERIES,
        "SUBSCRIPTIONS" to DebitCategory.SUBSCRIPTION,
        "CREDIT CARD BILL" to DebitCategory.SELF_TRANSFER,
        "CC PAYMENT" to DebitCategory.SELF_TRANSFER,
        "SELF TRANSFER" to DebitCategory.SELF_TRANSFER,
        "SELF-TRANSFER" to DebitCategory.SELF_TRANSFER,
        "OWN ACCOUNT" to DebitCategory.SELF_TRANSFER,
        "INTERNAL TRANSFER" to DebitCategory.SELF_TRANSFER,
        "ACCOUNT TRANSFER" to DebitCategory.SELF_TRANSFER,
        "PEER TRANSFER" to DebitCategory.PEER_TRANSFER,
        "P2P" to DebitCategory.PEER_TRANSFER,
        "P2P TRANSFER" to DebitCategory.PEER_TRANSFER,
        "FAMILY TRANSFER" to DebitCategory.PEER_TRANSFER,
        "GENERAL EXPENSES" to DebitCategory.GENERAL,
        "OTHER" to DebitCategory.GENERAL
    )

    /**
     * Empty while all built-in categories remain active. Add an entry only when the user
     * explicitly removes/merges a built-in category into a target category.
     */
    val LEGACY_CATEGORY_SQL_MAP: Map<String, String> = emptyMap()

    /**
     * Resolves any raw category string to an active [DebitCategory].
     * Unknown or blank values safely fall back to [DebitCategory.GENERAL].
     */
    fun resolveCategory(rawCategory: String?): DebitCategory {
        val normalized = rawCategory?.trim()?.uppercase().orEmpty()
        if (normalized.isBlank()) return DEFAULT_FALLBACK

        try {
            return DebitCategory.valueOf(normalized)
        } catch (_: IllegalArgumentException) {
            // Check explicit aliases below
        }

        return ALIAS_FALLBACK_MAP[normalized] ?: DEFAULT_FALLBACK
    }

    /**
     * Resolves any raw category string to its canonical enum name.
     * Preserves `"CUSTOM"` so user-defined categories continue to use `customCategoryName`.
     */
    fun resolveCategoryKey(rawCategory: String?): String {
        val normalized = rawCategory?.trim().orEmpty()
        if (normalized.isBlank()) return DEFAULT_FALLBACK.name
        if (normalized.equals(DebitCategory.CUSTOM.name, ignoreCase = true)) {
            return DebitCategory.CUSTOM.name
        }
        return resolveCategory(normalized).name
    }

    /**
     * Returns true if [rawCategory] maps to a removed legacy category that should be migrated.
     */
    fun isDeprecatedLegacyKey(rawCategory: String?): Boolean {
        val normalized = rawCategory?.trim()?.uppercase().orEmpty()
        return LEGACY_CATEGORY_SQL_MAP.containsKey(normalized)
    }

    fun isSelfTransferCategory(rawCategory: String?): Boolean {
        val upper = rawCategory?.trim()?.uppercase().orEmpty()
        return upper == DebitCategory.SELF_TRANSFER.name ||
            upper == "SELF TRANSFER" ||
            upper == "SELF-TRANSFER" ||
            upper == "OWN ACCOUNT" ||
            upper == "INTERNAL TRANSFER"
    }

    fun isPeerTransferCategory(rawCategory: String?): Boolean {
        val upper = rawCategory?.trim()?.uppercase().orEmpty()
        return upper == DebitCategory.PEER_TRANSFER.name ||
            upper == "PEER TRANSFER" ||
            upper == "P2P" ||
            upper == "P2P TRANSFER"
    }

    fun isTransferCategory(rawCategory: String?): Boolean {
        return isSelfTransferCategory(rawCategory) || isPeerTransferCategory(rawCategory)
    }

    fun displayLabel(categoryKey: String): String = when (resolveCategory(categoryKey)) {
        DebitCategory.GROCERIES -> "Groceries"
        DebitCategory.UTILITIES -> "Utilities"
        DebitCategory.RENT -> "Rent / Housing"
        DebitCategory.EMI -> "Loan / EMI"
        DebitCategory.LOAN -> "Loan"
        DebitCategory.SUBSCRIPTION -> "Subscriptions"
        DebitCategory.DINING -> "Dining"
        DebitCategory.TRANSPORT -> "Transport"
        DebitCategory.SHOPPING -> "Shopping"
        DebitCategory.INVESTMENT -> "Investment / SIP"
        DebitCategory.GENERAL -> "General"
        DebitCategory.CHIT -> "Chit Payments"
        DebitCategory.INSURANCE -> "Insurance"
        DebitCategory.SCHOOL_FEES -> "School Fees"
        DebitCategory.HOSTEL_FEES -> "Hostel Fees"
        DebitCategory.MAID -> "Maid & Cook"
        DebitCategory.MAINTENANCE -> "Maintenance"
        DebitCategory.ELECTRICITY -> "Electricity & Water"
        DebitCategory.INTERNET -> "Internet & WiFi"
        DebitCategory.RECHARGE -> "Recharge / Mobile"
        DebitCategory.OUTSIDE_FOOD -> "Outside Food / Dining"
        DebitCategory.MILK -> "Milk & Dairy"
        DebitCategory.NEWSPAPER -> "Newspaper"
        DebitCategory.OTT -> "OTT Subscriptions"
        DebitCategory.PHARMACY -> "Pharmacy & Medicines"
        DebitCategory.HOSPITAL -> "Hospital & Healthcare"
        DebitCategory.TRAVEL -> "Travel & Commute"
        DebitCategory.TOURS -> "Tours & Vacation"
        DebitCategory.FUEL -> "Fuel & Petrol"
        DebitCategory.SAVING -> "Saving / RD"
        DebitCategory.DEBT_REPAY -> "Clearing Debt"
        DebitCategory.LENDING -> "Lending to Someone"
        DebitCategory.DONATION -> "Donation & Charity"
        DebitCategory.SELF_TRANSFER -> "Self Transfer"
        DebitCategory.PEER_TRANSFER -> "Peer Transfer"
        DebitCategory.CUSTOM -> "Custom"
    }
}
