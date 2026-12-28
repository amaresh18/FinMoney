package com.example.gmail

import android.content.Context
import android.util.Base64
import com.google.firebase.auth.FirebaseAuth
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Persistence contract for parsed Gmail statement summaries.
 * SECURITY: Never stores OAuth access tokens, raw email bodies, or full card numbers.
 */
interface GmailStatementPersistence {
    val state: StateFlow<GmailSyncState>
    fun saveSynced(connectedEmail: String, bills: List<GmailDetectedBill>, scannedCount: Int, syncedAtMs: Long)
    fun markPaid(billId: String)
    fun clearAll()
    fun reloadForUser(userId: String) {}
}

class InMemoryGmailStatementStore(
    initialState: GmailSyncState = GmailSyncState()
) : GmailStatementPersistence {
    private val _state = MutableStateFlow(initialState)
    override val state: StateFlow<GmailSyncState> = _state.asStateFlow()

    override fun saveSynced(connectedEmail: String, bills: List<GmailDetectedBill>, scannedCount: Int, syncedAtMs: Long) {
        val merged = mergeUserPaidFlags(_state.value.bills, bills)
        _state.value = _state.value.copy(
            isConnected = true,
            connectedEmail = connectedEmail.ifBlank { _state.value.connectedEmail },
            lastSyncedEpochMs = syncedAtMs,
            scannedMessagesCount = scannedCount,
            bills = merged,
            errorMessage = null
        )
    }

    override fun markPaid(billId: String) {
        _state.value = _state.value.copy(
            bills = _state.value.bills.map {
                if (it.id == billId) it.copy(isPaid = true, paidNote = "Marked paid") else it
            }
        )
    }

    override fun clearAll() {
        _state.value = GmailSyncState()
    }
}

class SharedPrefsGmailStatementStore(
    context: Context,
    private val userIdProvider: () -> String = {
        runCatching { FirebaseAuth.getInstance().currentUser?.uid.orEmpty() }.getOrDefault("")
    }
) : GmailStatementPersistence {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private var activeUserId: String = sanitizeUid(userIdProvider())
    private val _state = MutableStateFlow(loadPersisted(activeUserId))
    override val state: StateFlow<GmailSyncState> = _state.asStateFlow()

    private fun keyForUser(uid: String): String? {
        val clean = sanitizeUid(uid)
        return if (clean.isBlank()) null else "${KEY_STATE_PREFIX}_$clean"
    }

    private fun ensureCurrentUser() {
        val resolved = sanitizeUid(userIdProvider())
        if (resolved != activeUserId) {
            activeUserId = resolved
            _state.value = loadPersisted(activeUserId)
        }
    }

    override fun reloadForUser(userId: String) {
        val clean = sanitizeUid(userId)
        activeUserId = clean
        _state.value = loadPersisted(clean)
    }

    override fun saveSynced(connectedEmail: String, bills: List<GmailDetectedBill>, scannedCount: Int, syncedAtMs: Long) {
        ensureCurrentUser()
        if (keyForUser(activeUserId) == null) return
        val merged = mergeUserPaidFlags(_state.value.bills, bills)
        val updated = GmailSyncState(
            isConnected = true,
            connectedEmail = connectedEmail.ifBlank { _state.value.connectedEmail },
            isSyncing = false,
            lastSyncedEpochMs = syncedAtMs,
            scannedMessagesCount = scannedCount,
            bills = merged
        )
        _state.value = updated
        persist(updated)
    }

    override fun markPaid(billId: String) {
        ensureCurrentUser()
        if (keyForUser(activeUserId) == null) return
        val updated = _state.value.copy(
            bills = _state.value.bills.map {
                if (it.id == billId) it.copy(isPaid = true, paidNote = "Marked paid") else it
            }
        )
        _state.value = updated
        persist(updated)
    }

    override fun clearAll() {
        ensureCurrentUser()
        _state.value = GmailSyncState()
        val key = keyForUser(activeUserId) ?: return
        prefs.edit().remove(key).apply()
    }

    @Suppress("USELESS_ELVIS", "UNNECESSARY_SAFE_CALL")
    private fun loadPersisted(uid: String): GmailSyncState {
        val key = keyForUser(uid) ?: return GmailSyncState()
        val raw = prefs.getString(key, null) ?: return GmailSyncState()
        return try {
            val obj = JsonParser.parseString(raw).asJsonObject
            val connected = obj.get("connected")?.asBoolean ?: false
            val email = obj.get("email")?.asString.orEmpty()
            val lastSynced = obj.get("lastSyncedMs")?.asLong ?: 0L
            val scanned = obj.get("scannedCount")?.asInt ?: 0
            val billsArray = obj.getAsJsonArray("bills")
            val type = object : TypeToken<List<GmailDetectedBill>>() {}.type
            val rawBills: List<GmailDetectedBill> = if (billsArray == null) {
                emptyList()
            } else {
                gson.fromJson<List<GmailDetectedBill>>(billsArray, type).orEmpty()
            }
            val bills = rawBills.map { bill ->
                val safeBrand = (bill.brand as com.example.merchant247.SavedBillerBrand?)
                    ?: com.example.merchant247.SavedBillerBrand.CREDIT_CARD
                bill.copy(
                    id = (bill.id as String?).orEmpty(),
                    billType = (bill.billType as GmailBillType?) ?: GmailBillType.CREDIT_CARD,
                    issuerName = (bill.issuerName as String?).orEmpty(),
                    cardVariant = (bill.cardVariant as String?).orEmpty(),
                    maskedAccount = (bill.maskedAccount as String?).orEmpty(),
                    cardLast4 = (bill.cardLast4 as String?).orEmpty(),
                    cardNetwork = (bill.cardNetwork as CardNetwork?) ?: CardNetwork.UNKNOWN,
                    categoryLabel = (bill.categoryLabel as String?).orEmpty().ifBlank { safeBrand.defaultCategory },
                    bbpsCategoryHint = (bill.bbpsCategoryHint as String?).orEmpty().ifBlank { safeBrand.bbpsCategoryHint },
                    brand = safeBrand,
                    dueDateText = (bill.dueDateText as String?).orEmpty(),
                    statementDateText = (bill.statementDateText as String?).orEmpty(),
                    emailSubject = (bill.emailSubject as String?).orEmpty(),
                    senderEmail = (bill.senderEmail as String?).orEmpty(),
                    sourceMessageId = (bill.sourceMessageId as String?).orEmpty(),
                    paidNote = (bill.paidNote as String?).orEmpty()
                )
            }
            GmailSyncState(
                isConnected = connected,
                connectedEmail = email,
                lastSyncedEpochMs = lastSynced,
                scannedMessagesCount = scanned,
                bills = bills
            )
        } catch (_: Exception) {
            GmailSyncState()
        }
    }

    private fun persist(state: GmailSyncState) {
        val key = keyForUser(activeUserId) ?: return
        val obj = JsonObject().apply {
            addProperty("connected", state.isConnected)
            addProperty("email", state.connectedEmail)
            addProperty("lastSyncedMs", state.lastSyncedEpochMs)
            addProperty("scannedCount", state.scannedMessagesCount)
            add("bills", gson.toJsonTree(state.bills))
        }
        prefs.edit().putString(key, obj.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "finmoney_gmail_statements"
        private const val KEY_STATE_PREFIX = "gmail_state_v2"

        private fun sanitizeUid(raw: String): String =
            raw.trim().replace(Regex("[^A-Za-z0-9_-]"), "")
    }
}

private fun mergeUserPaidFlags(
    previous: List<GmailDetectedBill>,
    incoming: List<GmailDetectedBill>
): List<GmailDetectedBill> {
    val prevPaidByIdAndMsg = previous
        .filter { it.isPaid && it.sourceMessageId.isNotBlank() }
        .associateBy { "${it.id}::${it.sourceMessageId}" }

    return incoming.map { bill ->
        val key = "${bill.id}::${bill.sourceMessageId}"
        val prevPaid = prevPaidByIdAndMsg[key]
        if (prevPaid != null && !bill.isPaid) {
            bill.copy(isPaid = true, paidNote = prevPaid.paidNote.ifBlank { "Marked paid" })
        } else {
            bill
        }
    }
}

sealed class GmailSyncOutcome {
    data class Success(
        val emailAddress: String,
        val bills: List<GmailDetectedBill>,
        val scannedMessages: Int
    ) : GmailSyncOutcome()

    data class NeedsReauth(val message: String) : GmailSyncOutcome()
    data class Error(val message: String) : GmailSyncOutcome()
}

/**
 * Fetches recent credit card statements, utility bills, and payment confirmation emails
 * directly from Gmail REST API v1 using a short-lived in-memory OAuth access token.
 */
class GmailStatementRepository(
    private val store: GmailStatementPersistence,
    private val apiService: GmailApiService = GmailApiService.create()
) {
    val persistedState: StateFlow<GmailSyncState> = store.state

    suspend fun syncStatementsFromGmail(
        accessToken: String,
        maxMessages: Int = 25
    ): GmailSyncOutcome = withContext(Dispatchers.IO) {
        val cleanToken = accessToken.trim()
        if (cleanToken.isBlank()) {
            return@withContext GmailSyncOutcome.NeedsReauth("Please grant Gmail read-only permission to sync statements.")
        }
        val authHeader = "Bearer $cleanToken"

        try {
            // 1. Fetch authenticated Gmail profile address
            val profileResp = apiService.getProfile(authHeader)
            if (profileResp.code() == 401) {
                return@withContext GmailSyncOutcome.NeedsReauth("Your Gmail session expired. Tap Connect Gmail to refresh.")
            }
            if (profileResp.code() == 403) {
                return@withContext GmailSyncOutcome.Error("Gmail read-only permission is required. Please reconnect and allow access.")
            }
            val emailAddress = if (profileResp.isSuccessful) {
                parseJsonObject(profileResp.body()?.string())?.get("emailAddress")?.asString.orEmpty()
            } else {
                ""
            }

            // 2. Query last 60 days of Indian credit card statements, utility e-bills & payment confirmations
            val listResp = apiService.listMessages(
                authorization = authHeader,
                query = FINANCIAL_STATEMENT_QUERY,
                maxResults = maxMessages.coerceIn(5, 40)
            )
            if (listResp.code() == 401) {
                return@withContext GmailSyncOutcome.NeedsReauth("Your Gmail session expired. Tap Connect Gmail to refresh.")
            }
            if (!listResp.isSuccessful) {
                return@withContext GmailSyncOutcome.Error("Could not read Gmail statements (HTTP ${listResp.code()}). Please try again.")
            }

            val listObj = parseJsonObject(listResp.body()?.string())
            val messageIds = listObj?.getAsJsonArray("messages")
                ?.mapNotNull { el -> el.takeIf { it.isJsonObject }?.asJsonObject?.get("id")?.asString }
                ?.take(maxMessages)
                .orEmpty()

            if (messageIds.isEmpty()) {
                store.saveSynced(emailAddress, emptyList(), 0, System.currentTimeMillis())
                return@withContext GmailSyncOutcome.Success(emailAddress, emptyList(), 0)
            }

            // 3. Fetch message payloads in bounded concurrency (max 5 parallel requests)
            val semaphore = Semaphore(5)
            val rawMessages = coroutineScope {
                messageIds.map { msgId ->
                    async {
                        semaphore.withPermit {
                            fetchAndDecodeMessage(authHeader, msgId)
                        }
                    }
                }.awaitAll().filterNotNull()
            }

            // 4. Parse & reconcile statements vs payment confirmations
            val reconciledBills = GmailBillStatementParser.reconcileMessages(rawMessages)
            store.saveSynced(
                connectedEmail = emailAddress,
                bills = reconciledBills,
                scannedCount = rawMessages.size,
                syncedAtMs = System.currentTimeMillis()
            )
            GmailSyncOutcome.Success(
                emailAddress = emailAddress,
                bills = reconciledBills,
                scannedMessages = rawMessages.size
            )
        } catch (e: Exception) {
            GmailSyncOutcome.Error("Unable to reach Gmail right now: ${e.message ?: "Network error"}")
        }
    }

    fun markBillPaid(billId: String) = store.markPaid(billId)

    fun disconnectAndClear() = store.clearAll()

    fun reloadForUser(userId: String) = store.reloadForUser(userId)

    private suspend fun fetchAndDecodeMessage(authHeader: String, messageId: String): RawGmailMessage? {
        return try {
            val resp = apiService.getMessage(authHeader, messageId, format = "full")
            if (!resp.isSuccessful) return null
            val obj = parseJsonObject(resp.body()?.string()) ?: return null
            val snippet = obj.stringOrEmpty("snippet")
            val internalDateMs = obj.stringOrEmpty("internalDate").toLongOrNull() ?: System.currentTimeMillis()
            val payload = obj.getAsJsonObject("payload")

            var from = ""
            var subject = ""
            payload?.getAsJsonArray("headers")?.forEach { h ->
                if (h.isJsonObject) {
                    val ho = h.asJsonObject
                    val name = ho.stringOrEmpty("name")
                    val value = ho.stringOrEmpty("value")
                    when {
                        name.equals("From", ignoreCase = true) -> from = value
                        name.equals("Subject", ignoreCase = true) -> subject = value
                    }
                }
            }

            val bodyParts = mutableListOf<String>()
            if (payload != null) {
                extractTextParts(payload, bodyParts)
            }
            val combinedBody = bodyParts.joinToString("\n").ifBlank { snippet }
            RawGmailMessage(
                messageId = messageId,
                from = from,
                subject = subject,
                bodyText = combinedBody,
                snippet = snippet,
                internalDateMs = internalDateMs
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun extractTextParts(part: JsonObject, out: MutableList<String>) {
        val mimeType = part.stringOrEmpty("mimeType").lowercase()
        val bodyData = part.getAsJsonObject("body")?.stringOrEmpty("data").orEmpty()

        if (bodyData.isNotBlank() && (mimeType.startsWith("text/plain") || mimeType.startsWith("text/html") || mimeType.isBlank())) {
            val decoded = decodeBase64Url(bodyData)
            if (decoded.isNotBlank()) {
                out += if (mimeType.startsWith("text/html")) {
                    GmailBillStatementParser.cleanEmailText(decoded)
                } else {
                    decoded
                }
            }
        }

        val subParts = part.getAsJsonArray("parts") ?: return
        for (sub in subParts) {
            if (sub.isJsonObject) {
                extractTextParts(sub.asJsonObject, out)
            }
        }
    }

    private fun decodeBase64Url(encoded: String): String {
        val clean = encoded.trim()
        if (clean.isBlank()) return ""
        return try {
            val bytes = Base64.decode(clean, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            String(bytes, Charsets.UTF_8)
        } catch (_: Exception) {
            try {
                val padded = when (clean.length % 4) {
                    2 -> "$clean=="
                    3 -> "$clean="
                    else -> clean
                }
                String(java.util.Base64.getUrlDecoder().decode(padded), Charsets.UTF_8)
            } catch (_: Exception) {
                ""
            }
        }
    }

    private fun parseJsonObject(raw: String?): JsonObject? {
        if (raw.isNullOrBlank()) return null
        return try {
            JsonParser.parseString(raw).takeIf { it.isJsonObject }?.asJsonObject
        } catch (_: Exception) {
            null
        }
    }

    private fun JsonObject.stringOrEmpty(key: String): String =
        get(key)?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()

    companion object {
        const val FINANCIAL_STATEMENT_QUERY =
            "newer_than:60d (" +
                "subject:(statement OR \"credit card\" OR \"payment due\" OR \"total amount due\" OR \"e-statement\" OR \"electricity bill\" OR \"broadband bill\" OR \"postpaid bill\" OR \"gas bill\" OR \"payment received\") " +
                "OR from:(hdfcbank OR icicibank OR sbicard OR axisbank OR kotak OR idfcfirstbank OR aubank OR indusind OR americanexpress OR rblbank OR yesbank OR hsbc OR getonecard OR airtel OR jio OR actcorp OR bescom OR tgspdcl OR tatapower)" +
                ")"
    }
}
