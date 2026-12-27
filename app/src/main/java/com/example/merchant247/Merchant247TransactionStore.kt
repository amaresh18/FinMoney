package com.example.merchant247

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Local transaction ledger for Merchant247 bill payments, recharges, and CIBIL fetches so users
 * can re-check pending transaction status across app restarts.
 */
interface Merchant247TransactionPersistence {
    val transactions: StateFlow<List<Merchant247TransactionRecord>>
    fun upsert(record: Merchant247TransactionRecord)
    fun updateStatus(
        idOrTxId: String,
        newStatus: Merchant247TxStatus,
        message: String = "",
        resolvedTransactionId: String = ""
    )
    fun clearAll()
}

class SharedPrefsMerchant247TransactionStore(context: Context) : Merchant247TransactionPersistence {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val listType = object : TypeToken<List<Merchant247TransactionRecord>>() {}.type

    private val _transactions = MutableStateFlow(loadPersisted())
    override val transactions: StateFlow<List<Merchant247TransactionRecord>> = _transactions.asStateFlow()

    @Suppress("USELESS_ELVIS", "UNNECESSARY_SAFE_CALL")
    private fun loadPersisted(): List<Merchant247TransactionRecord> {
        val raw = prefs.getString(KEY_TX_JSON, null) ?: return emptyList()
        return try {
            val parsed: List<Merchant247TransactionRecord>? = gson.fromJson(raw, listType)
            parsed.orEmpty()
                .map { item ->
                    item.copy(
                        id = (item.id as String?).orEmpty(),
                        serviceType = (item.serviceType as Merchant247ServiceType?) ?: Merchant247ServiceType.BBPS,
                        title = (item.title as String?).orEmpty(),
                        subtitle = (item.subtitle as String?).orEmpty(),
                        status = (item.status as Merchant247TxStatus?) ?: Merchant247TxStatus.UNKNOWN,
                        transactionId = (item.transactionId as String?).orEmpty(),
                        partnerReference = (item.partnerReference as String?).orEmpty(),
                        offlineClientId = (item.offlineClientId as String?).orEmpty(),
                        message = (item.message as String?).orEmpty()
                    )
                }
                .sortedByDescending { it.createdAtEpochMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persist(items: List<Merchant247TransactionRecord>) {
        val sorted = items.sortedByDescending { it.createdAtEpochMs }.take(MAX_ITEMS)
        _transactions.value = sorted
        prefs.edit().putString(KEY_TX_JSON, gson.toJson(sorted)).apply()
    }

    override fun upsert(record: Merchant247TransactionRecord) {
        val remaining = _transactions.value.filterNot { it.id == record.id }
        persist(listOf(record) + remaining)
    }

    override fun updateStatus(
        idOrTxId: String,
        newStatus: Merchant247TxStatus,
        message: String,
        resolvedTransactionId: String
    ) {
        val now = System.currentTimeMillis()
        val updated = _transactions.value.map { item ->
            val matches = item.id == idOrTxId ||
                (item.transactionId.isNotBlank() && item.transactionId == idOrTxId) ||
                (item.partnerReference.isNotBlank() && item.partnerReference == idOrTxId) ||
                (item.offlineClientId.isNotBlank() && item.offlineClientId == idOrTxId)
            if (matches) {
                item.copy(
                    status = newStatus,
                    transactionId = resolvedTransactionId.ifBlank { item.transactionId },
                    message = message.ifBlank { item.message },
                    lastUpdatedEpochMs = now
                )
            } else item
        }
        persist(updated)
    }

    override fun clearAll() {
        _transactions.value = emptyList()
        prefs.edit().remove(KEY_TX_JSON).apply()
    }

    companion object {
        private const val PREFS_NAME = "finmoney_merchant247_tx"
        private const val KEY_TX_JSON = "transactions_v1"
        private const val MAX_ITEMS = 150
    }
}

class InMemoryMerchant247TransactionStore(
    initial: List<Merchant247TransactionRecord> = emptyList()
) : Merchant247TransactionPersistence {
    private val _transactions = MutableStateFlow(initial)
    override val transactions: StateFlow<List<Merchant247TransactionRecord>> = _transactions.asStateFlow()

    override fun upsert(record: Merchant247TransactionRecord) {
        val remaining = _transactions.value.filterNot { it.id == record.id }
        _transactions.value = listOf(record) + remaining
    }

    override fun updateStatus(
        idOrTxId: String,
        newStatus: Merchant247TxStatus,
        message: String,
        resolvedTransactionId: String
    ) {
        val now = System.currentTimeMillis()
        _transactions.value = _transactions.value.map { item ->
            val matches = item.id == idOrTxId ||
                (item.transactionId.isNotBlank() && item.transactionId == idOrTxId) ||
                (item.partnerReference.isNotBlank() && item.partnerReference == idOrTxId) ||
                (item.offlineClientId.isNotBlank() && item.offlineClientId == idOrTxId)
            if (matches) {
                item.copy(
                    status = newStatus,
                    transactionId = resolvedTransactionId.ifBlank { item.transactionId },
                    message = message.ifBlank { item.message },
                    lastUpdatedEpochMs = now
                )
            } else item
        }
    }

    override fun clearAll() {
        _transactions.value = emptyList()
    }
}
