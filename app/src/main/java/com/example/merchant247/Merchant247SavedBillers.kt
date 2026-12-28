package com.example.merchant247

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

enum class SavedBillerBrand(
    val displayName: String,
    val defaultCategory: String,
    val bbpsCategoryHint: String,
    val isMobileRecharge: Boolean = false,
    val isSupportedBiller: Boolean = true
) {
    JIO("Jio", "Prepaid", "Mobile", isMobileRecharge = true),
    AIRTEL("Airtel", "Prepaid", "Mobile", isMobileRecharge = true),
    VI("Vi", "Prepaid", "Mobile", isMobileRecharge = true),
    BSNL("BSNL", "Prepaid", "Mobile", isMobileRecharge = true),
    MOBILE_PREPAID("Prepaid", "Prepaid", "Mobile", isMobileRecharge = true),
    ELECTRICITY("Electricity", "Electricity", "Electricity"),
    CREDIT_CARD("Credit Card", "Credit Card", "Credit Card"),
    POSTPAID("Postpaid", "Mobile Postpaid", "Postpaid"),
    FASTAG("FASTag", "FASTag", "FASTag"),
    DTH("DTH", "DTH", "DTH"),
    BROADBAND("Broadband", "Broadband", "Broadband"),
    GAS("Gas", "LPG / Piped Gas", "Gas"),
    WATER("Water", "Water", "Water"),
    INSURANCE("Insurance", "LIC / Insurance", "Insurance"),
    LOAN("Loan EMI", "Loan Repayment", "Loan"),
    LANDLINE("Landline", "Landline", "Landline"),
    SUBSCRIPTION("Subscriptions", "Subscriptions", "Subscription"),
    CABLE_TV("Cable TV", "Cable TV", "Cable"),
    OTHER("Utility", "Bill Pay", "", isSupportedBiller = false)
}

data class SavedBillerRecord(
    val id: String = UUID.randomUUID().toString(),
    val nickname: String,
    val categoryLabel: String,
    val accountNumber: String,
    val brand: SavedBillerBrand,
    val bbpsCategoryHint: String = brand.bbpsCategoryHint,
    val isNew: Boolean = true,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    // Auto-prefetch & 1-click pay metadata (populated strictly from real BBPS / Merchant247 API responses)
    val billerId: String = "",
    val billerName: String = "",
    val paramName: String = "",
    val savedParams: Map<String, String> = emptyMap(),
    val customerMobile: String = "",
    val customerName: String = "",
    val lastAmount: Double? = null,
    val lastDueDate: String = "",
    val operatorId: Int? = null,
    val operatorName: String = "",
    val regionCode: String = "",
    val logoUrl: String = "",
    val fromHistory: Boolean = false,
    val verifiedFromApi: Boolean = false
) {
    /**
     * True ONLY when this biller was pulled or verified through a real BBPS or Merchant247 API
     * (never from local FinMoney expense/debit ledger entries).
     */
    val isFromMerchant247Api: Boolean
        get() = brand.isSupportedBiller &&
            accountNumber.isNotBlank() &&
            !fromHistory &&
            (verifiedFromApi || billerId.isNotBlank() || (operatorId ?: 0) > 0)

    /**
     * True for recharge/prepaid categories (FASTag, DTH, Mobile Prepaid, Metro/NCMC, EV Recharge)
     * that are topped up on demand rather than generating mandatory due bills.
     */
    val isRechargeBased: Boolean
        get() = BbpsBillHelpers.isRechargeBased(this)
}

/**
 * Live prefetched bill ready for 1-click consumer payment on the Bills & Recharges hub.
 */
data class PrefetchedBillItem(
    val billerRecordId: String,
    val billerId: String,
    val billerName: String,
    val categoryLabel: String,
    val accountNumber: String,
    val paramName: String,
    val allParams: Map<String, String> = emptyMap(),
    val mobileNumber: String,
    val customerName: String,
    val billAmount: Double,
    val dueDate: String,
    val billNumber: String,
    val requestId: String,
    val brand: SavedBillerBrand,
    val logoUrl: String = "",
    val isAdhoc: Boolean = false,
    val rawBillerResponseJson: String? = null,
    val rawAdditionalInfoJson: String? = null,
    val fetchedAtEpochMs: Long = System.currentTimeMillis()
) {
    val isRechargeBased: Boolean
        get() = BbpsBillHelpers.isRechargeBased(this)

    fun effectivePaymentParams(): Map<String, String> =
        if (allParams.isNotEmpty()) allParams.filterValues { it.isNotBlank() }
        else mapOf(paramName to accountNumber)
}

interface Merchant247SavedBillerPersistence {
    val billers: StateFlow<List<SavedBillerRecord>>
    fun upsert(biller: SavedBillerRecord)
    fun delete(id: String)
    fun clearAll()
    fun purgeUnsupported(allowedIds: Set<String>? = null) {}
    fun reloadForUser(userId: String) {}
}

class SharedPrefsMerchant247SavedBillerStore(
    context: Context,
    private val userIdProvider: () -> String = {
        runCatching { FirebaseAuth.getInstance().currentUser?.uid.orEmpty() }.getOrDefault("")
    }
) : Merchant247SavedBillerPersistence {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val listType = object : TypeToken<List<SavedBillerRecord>>() {}.type

    private var activeUserId: String = sanitizeUid(userIdProvider())
    private val _billers = MutableStateFlow(loadPersisted(activeUserId))
    override val billers: StateFlow<List<SavedBillerRecord>> = _billers.asStateFlow()

    private fun keyForUser(uid: String): String? {
        val clean = sanitizeUid(uid)
        return if (clean.isBlank()) null else "${KEY_BILLERS_PREFIX}_$clean"
    }

    private fun ensureCurrentUser() {
        val resolved = sanitizeUid(userIdProvider())
        if (resolved != activeUserId) {
            activeUserId = resolved
            _billers.value = loadPersisted(activeUserId)
        }
    }

    override fun reloadForUser(userId: String) {
        val clean = sanitizeUid(userId)
        activeUserId = clean
        _billers.value = loadPersisted(clean)
    }

    private fun loadPersisted(uid: String): List<SavedBillerRecord> {
        val key = keyForUser(uid) ?: return emptyList()
        val raw = prefs.getString(key, null) ?: return emptyList()
        return try {
            val parsed: List<SavedBillerRecord>? = gson.fromJson(raw, listType)
            val sanitized = parsed.orEmpty().map { it.sanitizeFromGson() }
            val filtered = sanitized.filter { it.isFromMerchant247Api }
            val cleaned = BbpsBillHelpers.deduplicateSavedBillers(filtered)
            if (cleaned.size != sanitized.size || raw.contains("null") || sanitized.any { it.logoUrl.isEmpty() && !raw.contains("\"logoUrl\"") }) {
                prefs.edit().putString(key, gson.toJson(cleaned)).apply()
            }
            cleaned
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persist(items: List<SavedBillerRecord>) {
        val sorted = BbpsBillHelpers.deduplicateSavedBillers(items).take(MAX_BILLERS)
        _billers.value = sorted
        val key = keyForUser(activeUserId) ?: return
        prefs.edit().putString(key, gson.toJson(sorted)).apply()
    }

    override fun upsert(biller: SavedBillerRecord) {
        ensureCurrentUser()
        if (keyForUser(activeUserId) == null) return
        if (!biller.brand.isSupportedBiller) return
        val cleanAccount = biller.accountNumber.trim()
        if (cleanAccount.isBlank()) return
        val normalized = BbpsBillHelpers.repairMisclassifiedBrand(biller.copy(accountNumber = cleanAccount))
        val targetNormAcc = BbpsBillHelpers.normalizeAccountKey(cleanAccount)
        val existing = _billers.value.firstOrNull {
            it.id == normalized.id ||
                (normalized.billerId.isNotBlank() &&
                    it.billerId.equals(normalized.billerId, ignoreCase = true) &&
                    BbpsBillHelpers.normalizeAccountKey(it.accountNumber) == targetNormAcc) ||
                (BbpsBillHelpers.normalizeAccountKey(it.accountNumber) == targetNormAcc && it.brand == normalized.brand)
        }
        val merged = mergeSavedBiller(existing, normalized)
        val remaining = _billers.value.filterNot {
            it.id == normalized.id ||
                it.id == merged.id ||
                (normalized.billerId.isNotBlank() &&
                    it.billerId.equals(normalized.billerId, ignoreCase = true) &&
                    BbpsBillHelpers.normalizeAccountKey(it.accountNumber) == targetNormAcc) ||
                (BbpsBillHelpers.normalizeAccountKey(it.accountNumber) == targetNormAcc && it.brand == normalized.brand)
        }
        persist(listOf(merged) + remaining)
    }

    override fun delete(id: String) {
        ensureCurrentUser()
        if (keyForUser(activeUserId) == null) return
        persist(_billers.value.filterNot { it.id == id })
    }

    override fun clearAll() {
        ensureCurrentUser()
        _billers.value = emptyList()
        val key = keyForUser(activeUserId) ?: return
        prefs.edit().remove(key).apply()
    }

    override fun purgeUnsupported(allowedIds: Set<String>?) {
        ensureCurrentUser()
        if (keyForUser(activeUserId) == null) return
        val filtered = _billers.value.filter { item ->
            item.isFromMerchant247Api &&
                (allowedIds == null || !item.fromHistory || allowedIds.contains(item.id))
        }
        if (filtered.size != _billers.value.size) {
            persist(filtered)
        }
    }

    companion object {
        private const val PREFS_NAME = "finmoney_merchant247_saved_billers"
        private const val KEY_BILLERS_PREFIX = "saved_billers_v2"
        private const val MAX_BILLERS = 40

        private fun sanitizeUid(raw: String): String =
            raw.trim().replace(Regex("[^A-Za-z0-9_-]"), "")
    }
}

class InMemoryMerchant247SavedBillerStore(
    initial: List<SavedBillerRecord> = emptyList()
) : Merchant247SavedBillerPersistence {
    private val _billers = MutableStateFlow(
        BbpsBillHelpers.deduplicateSavedBillers(initial.filter { it.brand.isSupportedBiller })
    )
    override val billers: StateFlow<List<SavedBillerRecord>> = _billers.asStateFlow()

    override fun upsert(biller: SavedBillerRecord) {
        if (!biller.brand.isSupportedBiller) return
        val cleanAccount = biller.accountNumber.trim()
        if (cleanAccount.isBlank()) return
        val normalized = BbpsBillHelpers.repairMisclassifiedBrand(biller.copy(accountNumber = cleanAccount))
        val targetNormAcc = BbpsBillHelpers.normalizeAccountKey(cleanAccount)
        val existing = _billers.value.firstOrNull {
            it.id == normalized.id ||
                (normalized.billerId.isNotBlank() &&
                    it.billerId.equals(normalized.billerId, ignoreCase = true) &&
                    BbpsBillHelpers.normalizeAccountKey(it.accountNumber) == targetNormAcc) ||
                (BbpsBillHelpers.normalizeAccountKey(it.accountNumber) == targetNormAcc && it.brand == normalized.brand)
        }
        val merged = mergeSavedBiller(existing, normalized)
        val remaining = _billers.value.filterNot {
            it.id == normalized.id ||
                it.id == merged.id ||
                (normalized.billerId.isNotBlank() &&
                    it.billerId.equals(normalized.billerId, ignoreCase = true) &&
                    BbpsBillHelpers.normalizeAccountKey(it.accountNumber) == targetNormAcc) ||
                (BbpsBillHelpers.normalizeAccountKey(it.accountNumber) == targetNormAcc && it.brand == normalized.brand)
        }
        _billers.value = BbpsBillHelpers.deduplicateSavedBillers(listOf(merged) + remaining)
    }

    override fun delete(id: String) {
        _billers.value = _billers.value.filterNot { it.id == id }
    }

    override fun clearAll() {
        _billers.value = emptyList()
    }

    override fun purgeUnsupported(allowedIds: Set<String>?) {
        _billers.value = _billers.value.filter { item ->
            item.isFromMerchant247Api &&
                (allowedIds == null || !item.fromHistory || allowedIds.contains(item.id))
        }
    }
}

private fun mergeSavedBiller(
    existing: SavedBillerRecord?,
    incoming: SavedBillerRecord
): SavedBillerRecord {
    if (existing == null) return BbpsBillHelpers.repairMisclassifiedBrand(incoming)
    val mergedParams = LinkedHashMap<String, String>().apply {
        existing.savedParams.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) put(k.trim(), v.trim()) }
        incoming.savedParams.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) put(k.trim(), v.trim()) }
    }
    return BbpsBillHelpers.repairMisclassifiedBrand(
        incoming.copy(
            id = existing.id,
            nickname = incoming.nickname.ifBlank { existing.nickname },
            billerId = incoming.billerId.ifBlank { existing.billerId },
            billerName = incoming.billerName.ifBlank { existing.billerName },
            paramName = incoming.paramName.ifBlank { existing.paramName },
            savedParams = mergedParams,
            customerMobile = incoming.customerMobile.ifBlank { existing.customerMobile },
            customerName = incoming.customerName.ifBlank { existing.customerName },
            lastAmount = incoming.lastAmount ?: existing.lastAmount,
            lastDueDate = incoming.lastDueDate.ifBlank { existing.lastDueDate },
            operatorId = incoming.operatorId ?: existing.operatorId,
            operatorName = incoming.operatorName.ifBlank { existing.operatorName },
            regionCode = incoming.regionCode.ifBlank { existing.regionCode },
            logoUrl = incoming.logoUrl.ifBlank { existing.logoUrl },
            fromHistory = incoming.fromHistory && existing.fromHistory,
            verifiedFromApi = incoming.verifiedFromApi || existing.verifiedFromApi
        )
    )
}

@Suppress("USELESS_ELVIS", "UNNECESSARY_SAFE_CALL")
private fun SavedBillerRecord.sanitizeFromGson(): SavedBillerRecord {
    val safeBrand = (brand as SavedBillerBrand?) ?: SavedBillerBrand.OTHER
    val safeSavedParams = ((savedParams as Map<String, String>?) ?: emptyMap())
        .filter { (k, v) -> k != null && v != null && k.isNotBlank() && v.isNotBlank() }
    return BbpsBillHelpers.repairMisclassifiedBrand(
        copy(
            id = (id as String?)?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
            nickname = (nickname as String?).orEmpty(),
            categoryLabel = (categoryLabel as String?).orEmpty().ifBlank { safeBrand.defaultCategory },
            accountNumber = (accountNumber as String?).orEmpty(),
            brand = safeBrand,
            bbpsCategoryHint = (bbpsCategoryHint as String?).orEmpty().ifBlank { safeBrand.bbpsCategoryHint },
            billerId = (billerId as String?).orEmpty(),
            billerName = (billerName as String?).orEmpty(),
            paramName = (paramName as String?).orEmpty(),
            savedParams = safeSavedParams,
            customerMobile = (customerMobile as String?).orEmpty(),
            customerName = (customerName as String?).orEmpty(),
            lastDueDate = Merchant247Validators.sanitizeBillDate((lastDueDate as String?).orEmpty()),
            operatorName = (operatorName as String?).orEmpty(),
            regionCode = (regionCode as String?).orEmpty(),
            logoUrl = (logoUrl as String?).orEmpty()
        )
    )
}
