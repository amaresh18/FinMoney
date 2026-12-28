package com.example.merchant247

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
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
    fun reloadForUser(userId: String) {}
}

class SharedPrefsMerchant247TransactionStore(
    context: Context,
    private val userIdProvider: () -> String = {
        runCatching { FirebaseAuth.getInstance().currentUser?.uid.orEmpty() }.getOrDefault("")
    }
) : Merchant247TransactionPersistence {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val listType = object : TypeToken<List<Merchant247TransactionRecord>>() {}.type

    private var activeUserId: String = sanitizeUid(userIdProvider())
    private val _transactions = MutableStateFlow(loadPersisted(activeUserId))
    override val transactions: StateFlow<List<Merchant247TransactionRecord>> = _transactions.asStateFlow()

    private fun keyForUser(uid: String): String? {
        val clean = sanitizeUid(uid)
        return if (clean.isBlank()) null else "${KEY_TX_PREFIX}_$clean"
    }

    private fun ensureCurrentUser() {
        val resolved = sanitizeUid(userIdProvider())
        if (resolved != activeUserId) {
            activeUserId = resolved
            _transactions.value = loadPersisted(activeUserId)
        }
    }

    override fun reloadForUser(userId: String) {
        val clean = sanitizeUid(userId)
        activeUserId = clean
        _transactions.value = loadPersisted(clean)
    }

    @Suppress("USELESS_ELVIS", "UNNECESSARY_SAFE_CALL")
    private fun loadPersisted(uid: String): List<Merchant247TransactionRecord> {
        val key = keyForUser(uid) ?: return emptyList()
        val raw = prefs.getString(key, null) ?: return emptyList()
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
        val key = keyForUser(activeUserId) ?: return
        prefs.edit().putString(key, gson.toJson(sorted)).apply()
    }

    override fun upsert(record: Merchant247TransactionRecord) {
        ensureCurrentUser()
        if (keyForUser(activeUserId) == null) return
        val remaining = _transactions.value.filterNot { it.id == record.id }
        persist(listOf(record) + remaining)
    }

    override fun updateStatus(
        idOrTxId: String,
        newStatus: Merchant247TxStatus,
        message: String,
        resolvedTransactionId: String
    ) {
        ensureCurrentUser()
        if (keyForUser(activeUserId) == null) return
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
        ensureCurrentUser()
        _transactions.value = emptyList()
        val key = keyForUser(activeUserId) ?: return
        prefs.edit().remove(key).apply()
    }

    companion object {
        private const val PREFS_NAME = "finmoney_merchant247_tx"
        private const val KEY_TX_PREFIX = "transactions_v2"
        private const val MAX_ITEMS = 150

        private fun sanitizeUid(raw: String): String =
            raw.trim().replace(Regex("[^A-Za-z0-9_-]"), "")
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
