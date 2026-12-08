package com.example.banksathi

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists partner-tracked BankSathi leads (`lead_code`, status, campaign URL) locally so users
 * and partners can track live application status and commission progress across app restarts.
 */
interface BankSathiLeadPersistence {
    val leads: StateFlow<List<BankSathiTrackedLead>>
    fun saveLead(lead: BankSathiTrackedLead)
    fun updateLeadStatus(leadCode: String, newStatus: String, message: String = "")
    fun clearAll()
}

class SharedPrefsBankSathiLeadStore(context: Context) : BankSathiLeadPersistence {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val listType = object : TypeToken<List<BankSathiTrackedLead>>() {}.type

    private val _leads = MutableStateFlow(loadPersistedLeads())
    override val leads: StateFlow<List<BankSathiTrackedLead>> = _leads.asStateFlow()

    private fun loadPersistedLeads(): List<BankSathiTrackedLead> {
        val raw = prefs.getString(KEY_LEADS_JSON, null) ?: return emptyList()
        return try {
            val parsed: List<BankSathiTrackedLead>? = gson.fromJson(raw, listType)
            parsed.orEmpty().sortedByDescending { it.createdAtEpochMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persist(updated: List<BankSathiTrackedLead>) {
        val sorted = updated.sortedByDescending { it.createdAtEpochMs }.take(MAX_STORED_LEADS)
        _leads.value = sorted
        prefs.edit().putString(KEY_LEADS_JSON, gson.toJson(sorted)).apply()
    }

    override fun saveLead(lead: BankSathiTrackedLead) {
        val existing = _leads.value.filterNot { it.leadCode.equals(lead.leadCode, ignoreCase = true) }
        persist(listOf(lead) + existing)
    }

    override fun updateLeadStatus(leadCode: String, newStatus: String, message: String) {
        val now = System.currentTimeMillis()
        val updated = _leads.value.map { item ->
            if (item.leadCode.equals(leadCode, ignoreCase = true)) {
                item.copy(
                    status = newStatus,
                    message = message.ifBlank { item.message },
                    lastUpdatedEpochMs = now
                )
            } else {
                item
            }
        }
        persist(updated)
    }

    override fun clearAll() {
        _leads.value = emptyList()
        prefs.edit().remove(KEY_LEADS_JSON).apply()
    }

    companion object {
        private const val PREFS_NAME = "finmoney_banksathi_leads"
        private const val KEY_LEADS_JSON = "tracked_leads_v1"
        private const val MAX_STORED_LEADS = 100
    }
}

/**
 * In-memory lead store useful for unit tests.
 */
class InMemoryBankSathiLeadStore(
    initial: List<BankSathiTrackedLead> = emptyList()
) : BankSathiLeadPersistence {
    private val _leads = MutableStateFlow(initial)
    override val leads: StateFlow<List<BankSathiTrackedLead>> = _leads.asStateFlow()

    override fun saveLead(lead: BankSathiTrackedLead) {
        val remaining = _leads.value.filterNot { it.leadCode.equals(lead.leadCode, ignoreCase = true) }
        _leads.value = listOf(lead) + remaining
    }

    override fun updateLeadStatus(leadCode: String, newStatus: String, message: String) {
        _leads.value = _leads.value.map {
            if (it.leadCode.equals(leadCode, ignoreCase = true)) {
                it.copy(
                    status = newStatus,
                    message = message.ifBlank { it.message },
                    lastUpdatedEpochMs = System.currentTimeMillis()
                )
            } else it
        }
    }

    override fun clearAll() {
        _leads.value = emptyList()
    }
}
