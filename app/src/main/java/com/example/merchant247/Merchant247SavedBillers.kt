package com.example.merchant247

import android.content.Context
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
)

interface Merchant247SavedBillerPersistence {
    val billers: StateFlow<List<SavedBillerRecord>>
    fun upsert(biller: SavedBillerRecord)
    fun delete(id: String)
    fun clearAll()
    fun purgeUnsupported(allowedIds: Set<String>? = null) {}
}

class SharedPrefsMerchant247SavedBillerStore(context: Context) : Merchant247SavedBillerPersistence {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val listType = object : TypeToken<List<SavedBillerRecord>>() {}.type

    private val _billers = MutableStateFlow(loadPersisted())
    override val billers: StateFlow<List<SavedBillerRecord>> = _billers.asStateFlow()

    private fun loadPersisted(): List<SavedBillerRecord> {
        val raw = prefs.getString(KEY_BILLERS_JSON, null) ?: return emptyList()
        return try {
            val parsed: List<SavedBillerRecord>? = gson.fromJson(raw, listType)
            val sanitized = parsed.orEmpty().map { it.sanitizeFromGson() }
            val cleaned = sanitized
                .filter { it.isFromMerchant247Api }
                .sortedByDescending { it.createdAtEpochMs }
            if (cleaned.size != sanitized.size || raw.contains("null") || sanitized.any { it.logoUrl.isEmpty() && !raw.contains("\"logoUrl\"") }) {
                prefs.edit().putString(KEY_BILLERS_JSON, gson.toJson(cleaned)).apply()
            }
            cleaned
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persist(items: List<SavedBillerRecord>) {
        val sorted = items.sortedByDescending { it.createdAtEpochMs }.take(MAX_BILLERS)
        _billers.value = sorted
        prefs.edit().putString(KEY_BILLERS_JSON, gson.toJson(sorted)).apply()
    }

    override fun upsert(biller: SavedBillerRecord) {
        if (!biller.brand.isSupportedBiller) return
        val cleanAccount = biller.accountNumber.trim()
        if (cleanAccount.isBlank()) return
        val existing = _billers.value.firstOrNull {
            it.id == biller.id ||
                (it.accountNumber.equals(cleanAccount, ignoreCase = true) && it.brand == biller.brand)
        }
        val merged = mergeSavedBiller(existing, biller.copy(accountNumber = cleanAccount))
        val remaining = _billers.value.filterNot {
            it.id == biller.id ||
                (it.accountNumber.equals(cleanAccount, ignoreCase = true) && it.brand == biller.brand)
        }
        persist(listOf(merged) + remaining)
    }

    override fun delete(id: String) {
        persist(_billers.value.filterNot { it.id == id })
    }

    override fun clearAll() {
        _billers.value = emptyList()
        prefs.edit().remove(KEY_BILLERS_JSON).apply()
    }

    override fun purgeUnsupported(allowedIds: Set<String>?) {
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
        private const val KEY_BILLERS_JSON = "saved_billers_v1"
        private const val MAX_BILLERS = 40
    }
}

class InMemoryMerchant247SavedBillerStore(
    initial: List<SavedBillerRecord> = emptyList()
) : Merchant247SavedBillerPersistence {
    private val _billers = MutableStateFlow(initial.filter { it.brand.isSupportedBiller })
    override val billers: StateFlow<List<SavedBillerRecord>> = _billers.asStateFlow()

    override fun upsert(biller: SavedBillerRecord) {
        if (!biller.brand.isSupportedBiller) return
        val cleanAccount = biller.accountNumber.trim()
        if (cleanAccount.isBlank()) return
        val existing = _billers.value.firstOrNull {
            it.id == biller.id ||
                (it.accountNumber.equals(cleanAccount, ignoreCase = true) && it.brand == biller.brand)
        }
        val merged = mergeSavedBiller(existing, biller.copy(accountNumber = cleanAccount))
        val remaining = _billers.value.filterNot {
            it.id == biller.id ||
                (it.accountNumber.equals(cleanAccount, ignoreCase = true) && it.brand == biller.brand)
        }
        _billers.value = listOf(merged) + remaining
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
    if (existing == null) return incoming
    return incoming.copy(
        id = existing.id,
        nickname = incoming.nickname.ifBlank { existing.nickname },
        billerId = incoming.billerId.ifBlank { existing.billerId },
        billerName = incoming.billerName.ifBlank { existing.billerName },
        paramName = incoming.paramName.ifBlank { existing.paramName },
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
}

@Suppress("USELESS_ELVIS", "UNNECESSARY_SAFE_CALL")
private fun SavedBillerRecord.sanitizeFromGson(): SavedBillerRecord {
    val safeBrand = (brand as SavedBillerBrand?) ?: SavedBillerBrand.OTHER
    return copy(
        id = (id as String?)?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
        nickname = (nickname as String?).orEmpty(),
        categoryLabel = (categoryLabel as String?).orEmpty().ifBlank { safeBrand.defaultCategory },
        accountNumber = (accountNumber as String?).orEmpty(),
        brand = safeBrand,
        bbpsCategoryHint = (bbpsCategoryHint as String?).orEmpty().ifBlank { safeBrand.bbpsCategoryHint },
        billerId = (billerId as String?).orEmpty(),
        billerName = (billerName as String?).orEmpty(),
        paramName = (paramName as String?).orEmpty(),
        customerMobile = (customerMobile as String?).orEmpty(),
        customerName = (customerName as String?).orEmpty(),
        lastDueDate = Merchant247Validators.sanitizeBillDate((lastDueDate as String?).orEmpty()),
        operatorName = (operatorName as String?).orEmpty(),
        regionCode = (regionCode as String?).orEmpty(),
        logoUrl = (logoUrl as String?).orEmpty()
    )
}
