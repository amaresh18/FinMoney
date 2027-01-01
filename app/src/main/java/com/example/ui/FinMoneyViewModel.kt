package com.example.ui

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.GroqApiClient
import com.example.ai.KuberaMessage
import com.example.ai.KuberaPersona
import com.example.ai.KuberaSender
import com.example.data.local.AppDatabase
import com.example.data.local.DatabaseHealthGuard
import com.example.data.model.*
import com.example.data.repository.FinMoneyRepository
import com.example.domain.usecase.CalculateBudgetHealthUseCase
import com.example.domain.usecase.ReconcileTransactionUseCase
import com.example.domain.usecase.ValidateLoanLifecycleUseCase
import com.example.service.BankSyncManager
import com.example.service.TransactionParser
import com.example.service.EntryIntegrityEngine
import com.example.service.FinMoneyAuthService
import com.example.service.LoanAgreementService
import com.example.service.LoanInviteService
import com.example.cloud.CloudSyncPreferences
import com.example.cloud.CloudSyncStage
import com.example.cloud.CloudUserContext
import com.example.cloud.UserCloudBackupOrchestrator
import com.example.cloud.CloudUserContextResolver
import com.example.cloud.CloudSyncOutboxManager
import com.example.cloud.LocalFirstCloudSync
import com.example.cloud.UserCloudDataRepository
import com.example.cloud.UserLocalDataScoping
import com.example.identity.UserIdentityBindingEngine
import com.example.identity.UserIdentityBindingEngine.BindPhase
import android.app.Activity
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import com.example.ui.components.CUSTOM_CATEGORY_FILTER_PREFIX
import com.example.ui.components.debitCategoryDisplayLabel
import com.example.ui.components.debitCategoryFilterKey
import com.example.domain.usecase.LoanLedgerMath
import com.example.domain.usecase.LoanPartyAuth
import com.example.domain.usecase.ValidateLoanLifecycleUseCase.ValidationResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.text.DateFormatSymbols

class FinMoneyViewModel(private val app: Application) : AndroidViewModel(app) {

    private inline fun launchSafe(
        context: CoroutineContext = EmptyCoroutineContext,
        crossinline block: suspend CoroutineScope.() -> Unit
    ) {
        viewModelScope.launch(context) launchSafe@{
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "ViewModel task failed: ${e.message}", e)
                _userNotice.tryEmit(
                    e.message?.takeIf { it.isNotBlank() } ?: "Something went wrong. Please try again."
                )
            }
        }
    }

    fun clearBankTransactionInstrumentLink(tx: BankTransactionRecord) {
        launchSafe {
            val activeUid = getActiveUserId()
            val cleanedNotes = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.stripInstrumentTag(tx.originalText)
            dao.updateBankTransaction(
                tx.copy(
                    userId = tx.userId.ifBlank { activeUid },
                    originalText = cleanedNotes
                )
            )
            val tokenId = tx.id.toString().lowercase(java.util.Locale.US)
            val tokenCloud = tx.cloudId.trim().lowercase(java.util.Locale.US)
            for (d in dao.getAllDebitsDirect(activeUid)) {
                val tok = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.extractBankTxToken(d.notes)
                if (tok != null && (tok == tokenId || (tokenCloud.isNotBlank() && tok == tokenCloud))) {
                    val updatedDebit = d.copy(
                        notes = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.stripInstrumentTag(d.notes)
                    )
                    repository.updateDebit(updatedDebit)
                    queueCloudAfterLocal { user -> LocalFirstCloudSync.queueExpense(app, user, updatedDebit) }
                }
            }
            for (sal in dao.getAllSalaryRecordsDirect(activeUid)) {
                val sources = getOrCreateIncomeSources(sal)
                var changed = false
                for (i in sources.indices) {
                    val tok = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.extractBankTxToken(sources[i].id)
                    if (tok != null && (tok == tokenId || (tokenCloud.isNotBlank() && tok == tokenCloud))) {
                        sources[i] = sources[i].copy(instrumentTag = "")
                        changed = true
                    }
                }
                if (changed) saveUpdatedIncomeSources(sal, sources, sal.month, sal.year)
            }
            notifyUser("Removed linked payment source")
        }
    }

    fun clearDebitInstrumentLink(item: DebitItem) {
        launchSafe {
            val activeUid = getActiveUserId()
            val updated = item.copy(
                notes = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.stripInstrumentTag(item.notes)
            )
            repository.updateDebit(updated)
            queueCloudAfterLocal { user -> LocalFirstCloudSync.queueExpense(app, user, updated) }
            val tok = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.extractBankTxToken(item.notes)
            val linked = dao.getRecentBankTransactionsDirect(500, activeUid).firstOrNull {
                (tok != null && (it.id.toString().equals(tok, true) || it.cloudId.equals(tok, true))) ||
                    (item.id > 0L && it.matchedDebitId == item.id)
            }
            if (linked != null) {
                dao.updateBankTransaction(
                    linked.copy(
                        originalText = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.stripInstrumentTag(linked.originalText)
                    )
                )
            }
            notifyUser("Removed linked payment source")
        }
    }

    fun clearIncomeInstrumentLink(item: IncomeSource) {
        launchSafe {
            val activeUid = getActiveUserId()
            val allSalaries = dao.getAllSalaryRecordsDirect(activeUid)
                .ifEmpty { dao.getAllSalaryRecordsDirect("") }
                .ifEmpty { dao.getAllSalaryRecordsDirect("user_default") }
            for (sal in allSalaries) {
                val sources = getOrCreateIncomeSources(sal)
                val idx = sources.indexOfFirst { it.id == item.id }
                if (idx != -1) {
                    sources[idx] = sources[idx].copy(instrumentTag = "")
                    saveUpdatedIncomeSources(sal, sources, sal.month, sal.year)
                    break
                }
            }
            notifyUser("Removed linked payment source")
        }
    }

    fun removeInstrumentEntity(
        type: com.example.ui.analytics.TransactionInstrumentType,
        name: String,
        last4: String = ""
    ) {
        launchSafe {
            val activeUid = getActiveUserId()
            val engine = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine
            val targetHiddenKey = engine.hiddenEntityKey(type, name, last4)
            persistExcludedKeys(activeUid, _excludedInstrumentKeys.value + targetHiddenKey)

            // Remove matching stored BankBalanceItem entries across all reconciliations
            val allRecons = dao.getAllReconciliationsDirect(activeUid)
                .ifEmpty { dao.getAllReconciliationsDirect("") }
            for (recon in allRecons) {
                if (recon.bankBalancesJson.isBlank() || recon.bankBalancesJson == "[]") continue
                val items = FinMoneyRepository.parseBankBalances(recon.bankBalancesJson)
                val filtered = items.filterNot { item ->
                    val rawName = item.bankName.trim()
                    val (itemType, itemCleanName) = when {
                        rawName.startsWith(engine.PREFIX_CREDIT_CARD, true) ->
                            com.example.ui.analytics.TransactionInstrumentType.CREDIT_CARD to rawName.substring(engine.PREFIX_CREDIT_CARD.length)
                        rawName.startsWith(engine.PREFIX_DEBIT_CARD, true) ->
                            com.example.ui.analytics.TransactionInstrumentType.DEBIT_CARD to rawName.substring(engine.PREFIX_DEBIT_CARD.length)
                        rawName.startsWith(engine.PREFIX_P2P, true) ->
                            com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER to rawName.substring(engine.PREFIX_P2P.length)
                        else ->
                            com.example.ui.analytics.TransactionInstrumentType.BANK_ACCOUNT to rawName
                    }
                    engine.hiddenEntityKey(itemType, itemCleanName, item.accountNumberLast4) == targetHiddenKey
                }
                if (filtered.size != items.size) {
                    dao.insertOrUpdateReconciliation(
                        recon.copy(
                            bankBalancesJson = FinMoneyRepository.encodeBankBalances(filtered),
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            }

            // Strip any explicit manual [inst:...] tags pointing to this removed entity
            for (tx in dao.getRecentBankTransactionsDirect(1000, activeUid)) {
                val parsed = engine.parseInstrumentTag(tx.originalText)
                if (parsed != null && engine.hiddenEntityKey(parsed.type, parsed.name, parsed.last4) == targetHiddenKey) {
                    dao.updateBankTransaction(tx.copy(originalText = engine.stripInstrumentTag(tx.originalText)))
                }
            }
            for (d in dao.getAllDebitsDirect(activeUid)) {
                val parsed = engine.parseInstrumentTag(d.notes)
                if (parsed != null && engine.hiddenEntityKey(parsed.type, parsed.name, parsed.last4) == targetHiddenKey) {
                    val cleaned = d.copy(notes = engine.stripInstrumentTag(d.notes))
                    repository.updateDebit(cleaned)
                    queueCloudAfterLocal { user -> LocalFirstCloudSync.queueExpense(app, user, cleaned) }
                }
            }
            for (sal in dao.getAllSalaryRecordsDirect(activeUid)) {
                val sources = getOrCreateIncomeSources(sal)
                var changed = false
                for (i in sources.indices) {
                    val parsed = engine.parseInstrumentTag(sources[i].instrumentTag)
                    if (parsed != null && engine.hiddenEntityKey(parsed.type, parsed.name, parsed.last4) == targetHiddenKey) {
                        sources[i] = sources[i].copy(instrumentTag = "")
                        changed = true
                    }
                }
                if (changed) saveUpdatedIncomeSources(sal, sources, sal.month, sal.year)
            }

            val label = if (last4.isNotBlank() && type != com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) {
                "$name ••$last4"
            } else {
                name
            }
            notifyUser("Removed $label")
        }
    }

    fun renameOrReclassifyInstrument(
        oldType: com.example.ui.analytics.TransactionInstrumentType,
        oldName: String,
        oldLast4: String,
        newType: com.example.ui.analytics.TransactionInstrumentType,
        newName: String,
        newLast4: String,
        affectedTransactions: List<com.example.ui.analytics.InstrumentTxItem> = emptyList()
    ) {
        launchSafe {
            val activeUid = getActiveUserId()
            val engine = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine
            val cleanNewName = newName.trim().ifBlank { newType.label }
            val cleanNewLast4 = if (newType == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) {
                ""
            } else {
                newLast4.filter { it.isDigit() }.takeLast(4)
            }
            val oldHiddenKey = engine.hiddenEntityKey(oldType, oldName, oldLast4)
            val newHiddenKey = engine.hiddenEntityKey(newType, cleanNewName, cleanNewLast4)

            // Update all affected transactions supplied from drill-down / overview
            val updatedBankIds = mutableSetOf<Long>()
            val updatedDebitIds = mutableSetOf<Long>()
            val updatedIncomeIds = mutableSetOf<String>()
            for (txItem in affectedTransactions) {
                when {
                    txItem.bankTxId != null && updatedBankIds.add(txItem.bankTxId) -> {
                        val tx = dao.getBankTransactionById(txItem.bankTxId)
                        if (tx != null) {
                            val newClass = when (newType) {
                                com.example.ui.analytics.TransactionInstrumentType.BANK_ACCOUNT -> "Bank"
                                com.example.ui.analytics.TransactionInstrumentType.CREDIT_CARD -> "Credit Card"
                                com.example.ui.analytics.TransactionInstrumentType.DEBIT_CARD -> "Debit Card"
                                com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER -> "Peer Transfer"
                            }
                            dao.updateBankTransaction(
                                tx.copy(
                                    userId = tx.userId.ifBlank { activeUid },
                                    classification = newClass,
                                    bankName = if (newType == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER &&
                                        !engine.isKnownBankIssuer(tx.bankName)
                                    ) "P2P Transfer" else cleanNewName,
                                    accountNumberLast4 = if (newType == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) tx.accountNumberLast4 else cleanNewLast4,
                                    category = if (newType == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) DebitCategory.PEER_TRANSFER.name else tx.category,
                                    merchant = if (newType == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) cleanNewName else tx.merchant,
                                    originalText = engine.upsertInstrumentTagInNotes(tx.originalText, newType, cleanNewName, cleanNewLast4)
                                )
                            )
                        }
                    }
                    txItem.debitId != null && updatedDebitIds.add(txItem.debitId) -> {
                        val d = dao.getDebitById(txItem.debitId)
                        if (d != null) {
                            val updatedDebit = d.copy(
                                isPaidViaCreditCard = newType == com.example.ui.analytics.TransactionInstrumentType.CREDIT_CARD,
                                isPaidViaDebitCard = newType == com.example.ui.analytics.TransactionInstrumentType.DEBIT_CARD,
                                category = if (newType == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) DebitCategory.PEER_TRANSFER.name else d.category,
                                notes = engine.upsertInstrumentTagInNotes(d.notes, newType, cleanNewName, cleanNewLast4)
                            )
                            repository.updateDebit(updatedDebit)
                            queueCloudAfterLocal { user -> LocalFirstCloudSync.queueExpense(app, user, updatedDebit) }
                        }
                    }
                    !txItem.incomeId.isNullOrBlank() && updatedIncomeIds.add(txItem.incomeId) -> {
                        val tag = engine.encodeInstrumentTag(newType, cleanNewName, cleanNewLast4)
                        for (sal in dao.getAllSalaryRecordsDirect(activeUid)) {
                            val sources = getOrCreateIncomeSources(sal)
                            val idx = sources.indexOfFirst { it.id == txItem.incomeId }
                            if (idx != -1) {
                                sources[idx] = sources[idx].copy(
                                    category = if (newType == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) DebitCategory.PEER_TRANSFER.name else sources[idx].category,
                                    instrumentTag = tag
                                )
                                saveUpdatedIncomeSources(sal, sources, sal.month, sal.year)
                                break
                            }
                        }
                    }
                }
            }

            // Also rename matching BankBalanceItem entries across all reconciliations
            val allRecons = dao.getAllReconciliationsDirect(activeUid)
                .ifEmpty { dao.getAllReconciliationsDirect("") }
            for (recon in allRecons) {
                if (recon.bankBalancesJson.isBlank() || recon.bankBalancesJson == "[]") continue
                val items = FinMoneyRepository.parseBankBalances(recon.bankBalancesJson)
                var changed = false
                val updated = items.map { item ->
                    val rawName = item.bankName.trim()
                    val (itemType, itemCleanName) = when {
                        rawName.startsWith(engine.PREFIX_CREDIT_CARD, true) ->
                            com.example.ui.analytics.TransactionInstrumentType.CREDIT_CARD to rawName.substring(engine.PREFIX_CREDIT_CARD.length)
                        rawName.startsWith(engine.PREFIX_DEBIT_CARD, true) ->
                            com.example.ui.analytics.TransactionInstrumentType.DEBIT_CARD to rawName.substring(engine.PREFIX_DEBIT_CARD.length)
                        rawName.startsWith(engine.PREFIX_P2P, true) ->
                            com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER to rawName.substring(engine.PREFIX_P2P.length)
                        else ->
                            com.example.ui.analytics.TransactionInstrumentType.BANK_ACCOUNT to rawName
                    }
                    if (engine.hiddenEntityKey(itemType, itemCleanName, item.accountNumberLast4) == oldHiddenKey) {
                        changed = true
                        item.copy(
                            bankName = engine.balanceStorageName(newType, cleanNewName),
                            accountNumberLast4 = cleanNewLast4,
                            lastUpdatedTimestamp = System.currentTimeMillis()
                        )
                    } else {
                        item
                    }
                }
                if (changed) {
                    dao.insertOrUpdateReconciliation(
                        recon.copy(
                            bankBalancesJson = FinMoneyRepository.encodeBankBalances(updated),
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            }

            // Also update any matching explicit tags not in affectedTransactions (e.g. from other months)
            for (tx in dao.getRecentBankTransactionsDirect(1000, activeUid)) {
                if (tx.id in updatedBankIds) continue
                val parsed = engine.parseInstrumentTag(tx.originalText)
                if (parsed != null && engine.hiddenEntityKey(parsed.type, parsed.name, parsed.last4) == oldHiddenKey) {
                    dao.updateBankTransaction(
                        tx.copy(
                            originalText = engine.upsertInstrumentTagInNotes(tx.originalText, newType, cleanNewName, cleanNewLast4)
                        )
                    )
                }
            }
            for (d in dao.getAllDebitsDirect(activeUid)) {
                if (d.id in updatedDebitIds) continue
                val parsed = engine.parseInstrumentTag(d.notes)
                if (parsed != null && engine.hiddenEntityKey(parsed.type, parsed.name, parsed.last4) == oldHiddenKey) {
                    val updatedDebit = d.copy(
                        isPaidViaCreditCard = newType == com.example.ui.analytics.TransactionInstrumentType.CREDIT_CARD,
                        isPaidViaDebitCard = newType == com.example.ui.analytics.TransactionInstrumentType.DEBIT_CARD,
                        notes = engine.upsertInstrumentTagInNotes(d.notes, newType, cleanNewName, cleanNewLast4)
                    )
                    repository.updateDebit(updatedDebit)
                    queueCloudAfterLocal { user -> LocalFirstCloudSync.queueExpense(app, user, updatedDebit) }
                }
            }

            // Ensure new key is visible (unhidden); hide old key only if it still differs
            val nextExcluded = _excludedInstrumentKeys.value - newHiddenKey
            persistExcludedKeys(activeUid, if (oldHiddenKey != newHiddenKey) nextExcluded + oldHiddenKey else nextExcluded)

            val label = if (cleanNewLast4.isNotBlank() && newType != com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) {
                "$cleanNewName ••$cleanNewLast4"
            } else {
                cleanNewName
            }
            notifyUser("Updated to $label")
        }
    }

    val repository: FinMoneyRepository = FinMoneyRepository(AppDatabase.getDatabase(app).finMoneyDao())
    private val dao = AppDatabase.getDatabase(app).finMoneyDao()
    private val identityBinding = UserIdentityBindingEngine(app.applicationContext, dao)
    private val userCloudRepository = UserCloudDataRepository()
    private val groqApiClient = GroqApiClient(app)
    private val cloudSyncMutex = Mutex()
    private val authSyncInFlight = AtomicBoolean(false)
    private val lastAsyncSyncAtMs = AtomicLong(0L)

    private val _cloudSyncUi = MutableStateFlow(CloudSyncUiState())
    val cloudSyncUi: StateFlow<CloudSyncUiState> = _cloudSyncUi.asStateFlow()

    // Domain Use Cases
    val calculateBudgetHealthUseCase = CalculateBudgetHealthUseCase()
    val validateLoanLifecycleUseCase = ValidateLoanLifecycleUseCase()

    private val _loanActionMessage = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val loanActionMessage = _loanActionMessage.asSharedFlow()
    private val _userNotice = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val userNotice = _userNotice.asSharedFlow()

    private suspend fun notifyUser(message: String) {
        _userNotice.emit(message)
        _loanActionMessage.emit(message)
    }

    private suspend fun currentUserPhone10(): String {
        val profile = dao.getUserProfileDirect()
        val fbPhone = try {
            com.example.service.FinMoneyAuthService.phoneDigitsFromFirebase(com.google.firebase.Firebase.auth.currentUser)
        } catch (_: Throwable) {
            ""
        }
        return LoanPartyAuth.phone10(fbPhone.ifBlank { profile?.phoneNumber ?: "" })
    }

    private suspend fun emitLoanDenied(result: ValidationResult) {
        if (result is ValidationResult.Denied) {
            _loanActionMessage.emit(result.reason)
        }
    }
    val reconcileTransactionUseCase = ReconcileTransactionUseCase()

    val userProfile: StateFlow<UserProfile?> = dao.getUserProfile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val initialCalendar = java.util.Calendar.getInstance()
    private val _currentMonth = MutableStateFlow(initialCalendar.get(java.util.Calendar.MONTH) + 1)
    val currentMonth: StateFlow<Int> = _currentMonth.asStateFlow()

    private val _currentYear = MutableStateFlow(initialCalendar.get(java.util.Calendar.YEAR))
    val currentYear: StateFlow<Int> = _currentYear.asStateFlow()

    private val _selectedSpecificDay = MutableStateFlow<Int?>(null)
    val selectedSpecificDay: StateFlow<Int?> = _selectedSpecificDay.asStateFlow()

    val currencySymbol: StateFlow<String> = userProfile.map { it?.currencySymbol ?: "₹" }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "₹")

    private val _isFinancialSafetyVisible = MutableStateFlow(true)
    val isFinancialSafetyVisible: StateFlow<Boolean> = _isFinancialSafetyVisible.asStateFlow()

    fun toggleFinancialSafetyVisible() {
        _isFinancialSafetyVisible.value = !_isFinancialSafetyVisible.value
    }

    private val _selectedStartDay = MutableStateFlow<Int?>(null)
    val selectedStartDay: StateFlow<Int?> = _selectedStartDay.asStateFlow()

    private val _selectedEndDay = MutableStateFlow<Int?>(null)
    val selectedEndDay: StateFlow<Int?> = _selectedEndDay.asStateFlow()

    private val _customDateRange = MutableStateFlow<com.example.data.model.CustomDateRange?>(null)
    val customDateRange: StateFlow<com.example.data.model.CustomDateRange?> = _customDateRange.asStateFlow()

    fun nextMonth() {
        if (_currentMonth.value == 12) {
            _currentMonth.value = 1
            _currentYear.value += 1
        } else {
            _currentMonth.value += 1
        }
        clearDateFilter()
        checkAndAutoPrefillNewMonth(_currentMonth.value, _currentYear.value)
    }

    fun previousMonth() {
        if (_currentMonth.value == 1) {
            _currentMonth.value = 12
            _currentYear.value -= 1
        } else {
            _currentMonth.value -= 1
        }
        clearDateFilter()
        checkAndAutoPrefillNewMonth(_currentMonth.value, _currentYear.value)
    }

    fun clearDateFilter() {
        _customDateRange.value = null
        _selectedSpecificDay.value = null
        _selectedStartDay.value = null
        _selectedEndDay.value = null
    }

    fun resetToMonthToDate() {
        clearDateFilter()
    }

    fun setMonthYear(month: Int, year: Int, day: Int? = null) {
        _customDateRange.value = null
        _currentMonth.value = month.coerceIn(1, 12)
        _currentYear.value = year
        if (day != null) {
            _selectedSpecificDay.value = day
            _selectedStartDay.value = day
            _selectedEndDay.value = day
        } else {
            clearDateFilter()
        }
        checkAndAutoPrefillNewMonth(_currentMonth.value, _currentYear.value)
    }

    fun setDateRangeFilter(month: Int, year: Int, startDay: Int?, endDay: Int?) {
        if (startDay != null && endDay != null) {
            setFullDateRange(year, month, startDay, year, month, endDay)
        } else if (startDay != null) {
            setFullDateRange(year, month, startDay, year, month, startDay)
        } else {
            clearDateFilter()
            _currentMonth.value = month.coerceIn(1, 12)
            _currentYear.value = year
            checkAndAutoPrefillNewMonth(_currentMonth.value, _currentYear.value)
        }
    }

    fun setFullDateRange(startYear: Int, startMonth: Int, startDay: Int, endYear: Int, endMonth: Int, endDay: Int) {
        val startVal = startYear * 10000 + startMonth * 100 + startDay
        val endVal = endYear * 10000 + endMonth * 100 + endDay
        val sy: Int
        val sm: Int
        val sd: Int
        val ey: Int
        val em: Int
        val ed: Int
        if (startVal <= endVal) {
            sy = startYear; sm = startMonth; sd = startDay
            ey = endYear; em = endMonth; ed = endDay
        } else {
            sy = endYear; sm = endMonth; sd = endDay
            ey = startYear; em = startMonth; ed = startDay
        }

        if (sy == ey && sm == em) {
            _customDateRange.value = null
            _currentMonth.value = sm
            _currentYear.value = sy
            _selectedStartDay.value = sd
            _selectedEndDay.value = ed
            _selectedSpecificDay.value = if (sd == ed) sd else null
        } else {
            _customDateRange.value = com.example.data.model.CustomDateRange(sy, sm, sd, ey, em, ed)
            _currentMonth.value = sm
            _currentYear.value = sy
            _selectedStartDay.value = sd
            _selectedEndDay.value = ed
            _selectedSpecificDay.value = null
        }
        checkAndAutoPrefillNewMonth(_currentMonth.value, _currentYear.value)
    }

    fun setSelectedSpecificDay(day: Int?) {
        _customDateRange.value = null
        _selectedSpecificDay.value = day
        _selectedStartDay.value = day
        _selectedEndDay.value = day
    }

    // Dedicated Analytics Date Filter State (isolated from Dashboard)
    private val _analyticsMonth = MutableStateFlow(initialCalendar.get(java.util.Calendar.MONTH) + 1)
    val analyticsMonth: StateFlow<Int> = _analyticsMonth.asStateFlow()

    private val _analyticsYear = MutableStateFlow(initialCalendar.get(java.util.Calendar.YEAR))
    val analyticsYear: StateFlow<Int> = _analyticsYear.asStateFlow()

    private val _analyticsSelectedSpecificDay = MutableStateFlow<Int?>(null)
    val analyticsSelectedSpecificDay: StateFlow<Int?> = _analyticsSelectedSpecificDay.asStateFlow()

    private val _analyticsSelectedStartDay = MutableStateFlow<Int?>(1)
    val analyticsSelectedStartDay: StateFlow<Int?> = _analyticsSelectedStartDay.asStateFlow()

    private val _analyticsSelectedEndDay = MutableStateFlow<Int?>(initialCalendar.get(java.util.Calendar.DAY_OF_MONTH))
    val analyticsSelectedEndDay: StateFlow<Int?> = _analyticsSelectedEndDay.asStateFlow()

    private val _analyticsCustomDateRange = MutableStateFlow<com.example.data.model.CustomDateRange?>(null)
    val analyticsCustomDateRange: StateFlow<com.example.data.model.CustomDateRange?> = _analyticsCustomDateRange.asStateFlow()

    fun nextAnalyticsMonth() {
        _analyticsCustomDateRange.value = null
        if (_analyticsMonth.value == 12) {
            _analyticsMonth.value = 1
            _analyticsYear.value += 1
        } else {
            _analyticsMonth.value += 1
        }
        resetAnalyticsToMonthToDate()
    }

    fun previousAnalyticsMonth() {
        _analyticsCustomDateRange.value = null
        if (_analyticsMonth.value == 1) {
            _analyticsMonth.value = 12
            _analyticsYear.value -= 1
        } else {
            _analyticsMonth.value -= 1
        }
        resetAnalyticsToMonthToDate()
    }

    fun resetAnalyticsToMonthToDate() {
        _analyticsCustomDateRange.value = null
        val cal = java.util.Calendar.getInstance()
        val currentRealMonth = cal.get(java.util.Calendar.MONTH) + 1
        val currentRealYear = cal.get(java.util.Calendar.YEAR)
        val realToday = cal.get(java.util.Calendar.DAY_OF_MONTH)

        val targetCal = java.util.Calendar.getInstance().apply {
            set(_analyticsYear.value, _analyticsMonth.value - 1, 1)
        }
        val maxDays = targetCal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH)

        _analyticsSelectedStartDay.value = 1
        if (_analyticsYear.value == currentRealYear && _analyticsMonth.value == currentRealMonth) {
            _analyticsSelectedEndDay.value = realToday.coerceIn(1, maxDays)
        } else if (_analyticsYear.value < currentRealYear || (_analyticsYear.value == currentRealYear && _analyticsMonth.value < currentRealMonth)) {
            _analyticsSelectedEndDay.value = maxDays
        } else {
            _analyticsSelectedEndDay.value = 1
        }
        _analyticsSelectedSpecificDay.value = null
    }

    fun setAnalyticsMonthYear(month: Int, year: Int, day: Int? = null) {
        _analyticsCustomDateRange.value = null
        _analyticsMonth.value = month.coerceIn(1, 12)
        _analyticsYear.value = year
        if (day != null) {
            _analyticsSelectedSpecificDay.value = day
            _analyticsSelectedStartDay.value = day
            _analyticsSelectedEndDay.value = day
        } else {
            resetAnalyticsToMonthToDate()
        }
    }

    fun setAnalyticsDateRangeFilter(month: Int, year: Int, startDay: Int?, endDay: Int?) {
        if (startDay != null && endDay != null) {
            setAnalyticsFullDateRange(year, month, startDay, year, month, endDay)
        } else if (startDay != null) {
            setAnalyticsFullDateRange(year, month, startDay, year, month, startDay)
        } else {
            _analyticsCustomDateRange.value = null
            _analyticsMonth.value = month.coerceIn(1, 12)
            _analyticsYear.value = year
            resetAnalyticsToMonthToDate()
        }
    }

    fun setAnalyticsFullDateRange(startYear: Int, startMonth: Int, startDay: Int, endYear: Int, endMonth: Int, endDay: Int) {
        val startVal = startYear * 10000 + startMonth * 100 + startDay
        val endVal = endYear * 10000 + endMonth * 100 + endDay
        val sy: Int
        val sm: Int
        val sd: Int
        val ey: Int
        val em: Int
        val ed: Int
        if (startVal <= endVal) {
            sy = startYear; sm = startMonth; sd = startDay
            ey = endYear; em = endMonth; ed = endDay
        } else {
            sy = endYear; sm = endMonth; sd = endDay
            ey = startYear; em = startMonth; ed = startDay
        }

        if (sy == ey && sm == em) {
            _analyticsCustomDateRange.value = null
            _analyticsMonth.value = sm
            _analyticsYear.value = sy
            _analyticsSelectedStartDay.value = sd
            _analyticsSelectedEndDay.value = ed
            _analyticsSelectedSpecificDay.value = if (sd == ed) sd else null
        } else {
            _analyticsCustomDateRange.value = com.example.data.model.CustomDateRange(sy, sm, sd, ey, em, ed)
            _analyticsMonth.value = sm
            _analyticsYear.value = sy
            _analyticsSelectedStartDay.value = sd
            _analyticsSelectedEndDay.value = ed
            _analyticsSelectedSpecificDay.value = null
        }
    }

    fun clearAnalyticsDateFilter() {
        resetAnalyticsToMonthToDate()
    }

    fun setAnalyticsSelectedSpecificDay(day: Int?) {
        _analyticsSelectedSpecificDay.value = day
        _analyticsSelectedStartDay.value = day
        _analyticsSelectedEndDay.value = day
    }

    fun getActiveUserId(): String {
        val fbUid = try { com.google.firebase.Firebase.auth.currentUser?.uid } catch (_: Throwable) { null }
        val profileUid = userProfile.value?.userId?.takeIf { it.isNotBlank() }
        return fbUid ?: profileUid ?: "user_default"
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val currentSalaryRecord: StateFlow<SalaryRecord?> = combine(_currentMonth, _currentYear, userProfile) { m, y, u ->
        Triple(m, y, u?.userId ?: getActiveUserId())
    }.flatMapLatest { (m, y, uid) -> dao.getSalaryRecord(m, y, uid) }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val allSalaryRecords: StateFlow<List<SalaryRecord>> = userProfile
        .flatMapLatest { u -> dao.getAllSalaryRecords(u?.userId ?: getActiveUserId()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val currentDebits: StateFlow<List<DebitItem>> = combine(_currentMonth, _currentYear, _customDateRange, userProfile) { m, y, range, u ->
        val uid = u?.userId ?: getActiveUserId()
        Pair(range, Triple(m, y, uid))
    }.flatMapLatest { (range, monthData) ->
        val (m, y, uid) = monthData
        if (range != null && range.isMultiMonth) {
            dao.getAllDebits(uid).map { list ->
                list.filter { range.containsDate(it.year, it.month, it.dueDateDay) }
            }
        } else {
            dao.getDebitsForMonth(m, y, uid)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val currentReconciliation: StateFlow<MonthlyReconciliation?> = combine(_currentMonth, _currentYear, userProfile) { m, y, u ->
        Triple(m, y, u?.userId ?: getActiveUserId())
    }.flatMapLatest { (m, y, uid) -> dao.getReconciliationForMonth(m, y, uid) }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    // Dedicated Analytics Flows (independent of Dashboard)
    @OptIn(ExperimentalCoroutinesApi::class)
    val analyticsSalaryRecord: StateFlow<SalaryRecord?> = combine(_analyticsMonth, _analyticsYear, userProfile) { m, y, u ->
        Triple(m, y, u?.userId ?: getActiveUserId())
    }.flatMapLatest { (m, y, uid) -> dao.getSalaryRecord(m, y, uid) }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val analyticsDebits: StateFlow<List<DebitItem>> = combine(_analyticsMonth, _analyticsYear, _analyticsCustomDateRange, userProfile) { m, y, range, u ->
        val uid = u?.userId ?: getActiveUserId()
        Pair(range, Triple(m, y, uid))
    }.flatMapLatest { (range, monthData) ->
        val (m, y, uid) = monthData
        if (range != null && range.isMultiMonth) {
            dao.getAllDebits(uid).map { list ->
                list.filter { range.containsDate(it.year, it.month, it.dueDateDay) }
            }
        } else {
            dao.getDebitsForMonth(m, y, uid)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val analyticsReconciliation: StateFlow<MonthlyReconciliation?> = combine(_analyticsMonth, _analyticsYear, userProfile) { m, y, u ->
        Triple(m, y, u?.userId ?: getActiveUserId())
    }.flatMapLatest { (m, y, uid) -> dao.getReconciliationForMonth(m, y, uid) }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val allLoans: StateFlow<List<LoanTransaction>> = userProfile
        .flatMapLatest { u -> dao.getAllLoans(u?.userId ?: getActiveUserId()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val loanLedgerEntries: StateFlow<List<LoanLedgerEntry>> = userProfile
        .flatMapLatest { u -> dao.observeLedgerEntries(u?.userId ?: getActiveUserId()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val allDebits: StateFlow<List<DebitItem>> = userProfile
        .flatMapLatest { u -> dao.getAllDebits(u?.userId ?: getActiveUserId()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val customCategories: StateFlow<List<CustomCategory>> = userProfile
        .flatMapLatest { u -> dao.getAllCustomCategories(u?.userId ?: getActiveUserId()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val customExpenseTags: StateFlow<List<CustomExpenseTag>> = userProfile
        .flatMapLatest { u -> dao.getAllCustomExpenseTags(u?.userId ?: getActiveUserId()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val notifications: StateFlow<List<AppNotification>> = userProfile
        .flatMapLatest { u -> dao.getAllNotifications(u?.userId ?: getActiveUserId()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val unreadNotificationCount: StateFlow<Int> = userProfile
        .flatMapLatest { u -> dao.getUnreadNotificationCount(u?.userId ?: getActiveUserId()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val bankTransactions: StateFlow<List<BankTransactionRecord>> = userProfile
        .flatMapLatest { u -> dao.getAllBankTransactions(u?.userId ?: getActiveUserId()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val allReconciliations: StateFlow<List<MonthlyReconciliation>> = userProfile
        .flatMapLatest { u -> dao.getAllReconciliations(u?.userId ?: getActiveUserId()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val instrumentPrefs by lazy {
        app.getSharedPreferences("finmoney_instrument_prefs", Context.MODE_PRIVATE)
    }

    private fun excludedKeysPrefName(uid: String): String =
        "excluded_keys_${uid.ifBlank { "user_default" }}"

    private val _excludedInstrumentKeys = MutableStateFlow(
        instrumentPrefs.getStringSet(excludedKeysPrefName("user_default"), emptySet())?.toSet().orEmpty()
    )
    val excludedInstrumentKeys: StateFlow<Set<String>> = _excludedInstrumentKeys.asStateFlow()

    private fun reloadExcludedKeysForUser(uid: String) {
        _excludedInstrumentKeys.value = instrumentPrefs
            .getStringSet(excludedKeysPrefName(uid), emptySet())
            ?.toSet()
            .orEmpty()
    }

    private fun persistExcludedKeys(uid: String, keys: Set<String>) {
        _excludedInstrumentKeys.value = keys
        instrumentPrefs.edit()
            .putStringSet(excludedKeysPrefName(uid), keys.toSet())
            .apply()
    }

    private fun unhideInstrumentIfExcluded(
        uid: String,
        type: com.example.ui.analytics.TransactionInstrumentType,
        name: String,
        last4: String
    ) {
        val key = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.hiddenEntityKey(type, name, last4)
        val current = _excludedInstrumentKeys.value
        if (key in current) {
            persistExcludedKeys(uid, current - key)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val allTimePickerMeta = userProfile.flatMapLatest { profile ->
        val uid = profile?.userId?.takeIf { it.isNotBlank() } ?: getActiveUserId()
        _excludedInstrumentKeys.value = instrumentPrefs
            .getStringSet(excludedKeysPrefName(uid), emptySet())
            ?.toSet()
            .orEmpty()
        _excludedInstrumentKeys.map { excluded -> profile to excluded }
    }

    val allKnownInstrumentsOverview: StateFlow<com.example.ui.analytics.AnalyticsAccountsAndP2pOverview> = combine(
        bankTransactions,
        allDebits,
        allSalaryRecords,
        allReconciliations,
        allTimePickerMeta
    ) { txs, debits, salaries, reconciliations, meta ->
        val (profile, excluded) = meta
        val allIncomeSources = salaries.flatMap { sal ->
            getOrCreateIncomeSources(sal).map { src ->
                src.copy(
                    sourceMonth = src.sourceMonth.takeIf { it in 1..12 } ?: sal.month,
                    sourceYear = src.sourceYear.takeIf { it > 0 } ?: sal.year
                )
            }
        }
        val allBalances = reconciliations.flatMap { recon ->
            if (recon.bankBalancesJson.isNotBlank() && recon.bankBalancesJson != "[]") {
                FinMoneyRepository.parseBankBalances(recon.bankBalancesJson)
            } else emptyList()
        }
        val cal = java.util.Calendar.getInstance()
        com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions = txs,
            periodDebits = debits,
            incomeSources = allIncomeSources,
            bankBalances = allBalances,
            month = cal.get(java.util.Calendar.MONTH) + 1,
            year = cal.get(java.util.Calendar.YEAR),
            userDisplayName = profile?.name.orEmpty(),
            userPhoneDigits = profile?.phoneNumber.orEmpty(),
            includeAllPeriods = true,
            excludedInstrumentKeys = excluded
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        com.example.ui.analytics.AnalyticsAccountsAndP2pOverview()
    )

    val auditLogs: StateFlow<List<UserActionAuditLog>> = dao.getAllAuditLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val learnedRules: StateFlow<List<LearnedTransactionRule>> = userProfile
        .flatMapLatest { u ->
            val uid = u?.userId?.takeIf { it.isNotBlank() } ?: getActiveUserId()
            launchSafe {
                com.example.learning.AdaptiveLearningEngine.purgePoisonedRules(dao, uid)
            }
            dao.getAllLearnedRules(uid)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private fun buildMonthlyFinanceSummary(
        salary: SalaryRecord?,
        debits: List<DebitItem>,
        customCats: List<CustomCategory>,
        recon: MonthlyReconciliation?,
        m: Int,
        y: Int,
        allSalaries: List<SalaryRecord> = emptyList(),
        customRange: com.example.data.model.CustomDateRange? = null
    ): MonthlyFinanceSummary {
        val incomeSources = if (customRange != null && customRange.isMultiMonth && allSalaries.isNotEmpty()) {
            val list = mutableListOf<IncomeSource>()
            allSalaries.forEach { record ->
                val recMonth = record.month
                val recYear = record.year
                val recSources = if (record.incomeSourcesJson.isNotBlank() && record.incomeSourcesJson != "[]") {
                    FinMoneyRepository.parseIncomeSources(record.incomeSourcesJson)
                } else if (record.baseSalary > 0 || record.additionalIncome > 0) {
                    val sList = mutableListOf<IncomeSource>()
                    if (record.baseSalary > 0) {
                        sList.add(IncomeSource("${record.id}_1", "Primary Salary", "Employer Transfer", record.baseSalary, "SALARY", true))
                    }
                    if (record.additionalIncome > 0) {
                        sList.add(IncomeSource("${record.id}_2", "Secondary / Extra", "Additional Earnings", record.additionalIncome, "FREELANCE", true))
                    }
                    sList
                } else {
                    emptyList()
                }

                recSources.forEach { src ->
                    val day = if (src.receivedDateTimestamp != null && src.receivedDateTimestamp > 0) {
                        val cal = java.util.Calendar.getInstance().apply { timeInMillis = src.receivedDateTimestamp }
                        cal.get(java.util.Calendar.DAY_OF_MONTH)
                    } else 1
                    if (customRange.containsDate(recYear, recMonth, day)) {
                        list.add(src.copy(sourceMonth = recMonth, sourceYear = recYear))
                    }
                }
            }
            list
        } else if (salary != null && salary.incomeSourcesJson.isNotBlank() && salary.incomeSourcesJson != "[]") {
            FinMoneyRepository.parseIncomeSources(salary.incomeSourcesJson).map {
                it.copy(sourceMonth = m, sourceYear = y)
            }
        } else if (salary != null && (salary.baseSalary > 0 || salary.additionalIncome > 0)) {
            val list = mutableListOf<IncomeSource>()
            if (salary.baseSalary > 0) {
                list.add(IncomeSource("1", "Primary Salary", "Employer Transfer", salary.baseSalary, "SALARY", true, sourceMonth = m, sourceYear = y))
            }
            if (salary.additionalIncome > 0) {
                list.add(IncomeSource("2", "Secondary / Extra", "Additional Earnings", salary.additionalIncome, "FREELANCE", true, sourceMonth = m, sourceYear = y))
            }
            list
        } else {
            emptyList()
        }

        val selfTransfers = debits.filter { CategoryFallbackResolver.isSelfTransferCategory(it.category) }
        val peerTransfers = debits.filter { CategoryFallbackResolver.isPeerTransferCategory(it.category) }
        val budgetDebits = debits.filter { !CategoryFallbackResolver.isSelfTransferCategory(it.category) }

        val totalIncome = incomeSources.sumOf { it.amount }
        val totalDebits = budgetDebits.sumOf { it.amount }
        val totalPaid = budgetDebits.filter { it.isPaid }.sumOf { it.amount }

        val budgetMetrics = calculateBudgetHealthUseCase(
            income = totalIncome,
            debits = totalDebits,
            paidDebits = totalPaid
        )

        val bankBalances = if (recon != null && recon.bankBalancesJson.isNotBlank() && recon.bankBalancesJson != "[]") {
            FinMoneyRepository.parseBankBalances(recon.bankBalancesJson)
                .filter { !com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.isPrefixedNonBankBalance(it.bankName) }
        } else {
            emptyList()
        }

        val currentBankBalance = bankBalances.sumOf { it.endingBalance }

        val categoryGroups = budgetDebits.groupBy { debitCategoryFilterKey(it) }
        val categorySummaries = categoryGroups.map { (filterKey, items) ->
            val catTotal = items.sumOf { it.amount }
            val catPaid = items.filter { it.isPaid }.sumOf { it.amount }
            val pct = if (totalDebits > 0) (catTotal / totalDebits).toFloat() else 0f
            val displayName = debitCategoryDisplayLabel(items.first())
            val customMeta = if (filterKey.startsWith(CUSTOM_CATEGORY_FILTER_PREFIX, ignoreCase = true)) {
                val customName = filterKey.substring(CUSTOM_CATEGORY_FILTER_PREFIX.length)
                customCats.find { it.name.equals(customName, ignoreCase = true) }
            } else null
            CategorySummary(
                categoryName = displayName,
                categoryKey = filterKey,
                iconKey = customMeta?.iconName?.takeIf { it.isNotBlank() } ?: filterKey,
                totalAmount = catTotal,
                paidAmount = catPaid,
                yetToPayAmount = catTotal - catPaid,
                itemCount = items.size,
                paidCount = items.count { it.isPaid },
                percentage = pct,
                colorHex = customMeta?.colorHex ?: "#00B386"
            )
        }.sortedByDescending { it.totalAmount }

        val bankDebits = budgetDebits.filter { !it.isActualCreditCardTransaction() }
        val ccDebits = budgetDebits.filter { it.isActualCreditCardTransaction() }
        val paidBankDebits = bankDebits.filter { it.isPaid }
        val paidCcDebits = ccDebits.filter { it.isPaid }

        return MonthlyFinanceSummary(
            monthYear = "$y-${if (m < 10) "0$m" else "$m"}",
            totalIncome = budgetMetrics.totalIncome,
            totalDebits = budgetMetrics.totalDebits,
            totalPaid = budgetMetrics.totalPaid,
            totalYetToPay = budgetMetrics.totalYetToPay,
            flexibleCash = budgetMetrics.flexibleCash,
            netFlexibleSpending = budgetMetrics.flexibleCash,
            dailySafeSpend = budgetMetrics.dailySafeSpend,
            currentBankBalance = currentBankBalance,
            daysRemainingInMonth = budgetMetrics.daysRemainingInMonth,
            incomeSources = incomeSources,
            creditCardDebits = ccDebits,
            categoryBreakdown = categorySummaries,
            totalBankDebits = bankDebits.sumOf { it.amount },
            totalCcDebits = ccDebits.sumOf { it.amount },
            totalPaidBankDebits = paidBankDebits.sumOf { it.amount },
            totalPaidCcDebits = paidCcDebits.sumOf { it.amount },
            totalSelfTransfers = selfTransfers.sumOf { it.amount },
            totalPeerTransfers = peerTransfers.sumOf { it.amount }
        )
    }

    val monthlySummary: StateFlow<MonthlyFinanceSummary?> = combine(
        combine(currentSalaryRecord, currentDebits, customCategories, _customDateRange) { salary, debits, customCats, range ->
            Triple(salary, debits, Pair(customCats, range))
        },
        combine(currentReconciliation, _currentMonth, _currentYear, allSalaryRecords) { recon, m, y, allSalaries ->
            Triple(recon, Pair(m, y), allSalaries)
        }
    ) { debitData, periodData ->
        buildMonthlyFinanceSummary(
            salary = debitData.first,
            debits = debitData.second,
            customCats = debitData.third.first,
            recon = periodData.first,
            m = periodData.second.first,
            y = periodData.second.second,
            allSalaries = periodData.third,
            customRange = debitData.third.second
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MonthlyFinanceSummary())

    val analyticsMonthlySummary: StateFlow<MonthlyFinanceSummary?> = combine(
        combine(analyticsSalaryRecord, analyticsDebits, customCategories, _analyticsCustomDateRange) { salary, debits, customCats, range ->
            Triple(salary, debits, Pair(customCats, range))
        },
        combine(analyticsReconciliation, _analyticsMonth, _analyticsYear, allSalaryRecords) { recon, m, y, allSalaries ->
            Triple(recon, Pair(m, y), allSalaries)
        }
    ) { debitData, periodData ->
        buildMonthlyFinanceSummary(
            salary = debitData.first,
            debits = debitData.second,
            customCats = debitData.third.first,
            recon = periodData.first,
            m = periodData.second.first,
            y = periodData.second.second,
            allSalaries = periodData.third,
            customRange = debitData.third.second
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MonthlyFinanceSummary())

    val reconciliationSummary: StateFlow<ReconciliationSummary> = combine(
        monthlySummary,
        currentDebits
    ) { summary, debits ->
        val s = summary ?: MonthlyFinanceSummary()
        val bankDebits = debits.filter { !it.isActualCreditCardTransaction() }
        val ccDebits = debits.filter { it.isActualCreditCardTransaction() }
        val paidBankDebits = bankDebits.filter { it.isPaid }
        val paidCcDebits = ccDebits.filter { it.isPaid }

        ReconciliationSummary(
            totalInflows = s.totalIncome,
            totalOutflows = s.totalDebits,
            totalPaidOutflows = s.totalPaid,
            totalYetToPayOutflows = s.totalYetToPay,
            totalBankDebits = s.totalBankDebits,
            totalCcDebits = s.totalCcDebits,
            totalPaidBankDebits = s.totalPaidBankDebits,
            totalPaidCcDebits = s.totalPaidCcDebits,
            netBalance = s.totalIncome - s.totalDebits,
            incomeSourcesCount = s.incomeSources.size,
            bankDebitsCount = bankDebits.size,
            ccDebitsCount = ccDebits.size,
            paidBankDebitsCount = paidBankDebits.size,
            paidCcDebitsCount = paidCcDebits.size
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ReconciliationSummary())

    private val _isNotificationAccessGranted = MutableStateFlow(false)
    val isNotificationAccessGranted: StateFlow<Boolean> = _isNotificationAccessGranted.asStateFlow()

    private val _isAutoExpenseTrackingReady = MutableStateFlow(false)
    val isAutoExpenseTrackingReady: StateFlow<Boolean> = _isAutoExpenseTrackingReady.asStateFlow()

    fun checkNotificationAccess(context: Context) {
        val listener = com.example.util.NotificationPermissionsHelper.hasNotificationListenerAccess(context)
        val ready = com.example.util.NotificationPermissionsHelper.isAutoExpenseTrackingReady(context)
        _isNotificationAccessGranted.value = listener
        _isAutoExpenseTrackingReady.value = ready
    }

    fun triggerCreativeNotification(context: Context, topicType: String = com.example.service.DailyReminderReceiver.TOPIC_DAILY_REVIEW) {
        com.example.service.DailyReminderReceiver.triggerCreativeNotification(context, topicType)
    }

    fun scheduleDaily1030PmReminder(context: Context) {
        com.example.service.DailyReminderReceiver.scheduleNext1030PmAlarm(context)
    }

    fun cancelDailyReminder(context: Context) {
        com.example.service.DailyReminderReceiver.cancelDailyAlarm(context)
    }

    fun saveReconciliation(
        month: Int = 10,
        year: Int = 2026,
        bankBalances: List<BankBalanceItem> = emptyList(),
        manualAdjustment: Any = 0.0,
        adjustmentNote: String = "",
        isReconciled: Boolean = true
    ) {
        launchSafe {
            val activeUid = getActiveUserId()
            val existing = dao.getReconciliationForMonthDirect(month, year, activeUid)
            val existingNonBank = existing?.takeIf { it.bankBalancesJson.isNotBlank() && it.bankBalancesJson != "[]" }
                ?.let { FinMoneyRepository.parseBankBalances(it.bankBalancesJson) }
                ?.filter { com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.isPrefixedNonBankBalance(it.bankName) }
                .orEmpty()
            val incomingHasPrefixed = bankBalances.any {
                com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.isPrefixedNonBankBalance(it.bankName)
            }
            val mergedBalances = if (incomingHasPrefixed) bankBalances else (bankBalances + existingNonBank)
            val json = FinMoneyRepository.encodeBankBalances(mergedBalances)
            val adj = manualAdjustment.toString().toDoubleOrNull() ?: 0.0
            dao.insertOrUpdateReconciliation(
                MonthlyReconciliation(
                    id = existing?.id ?: 0L,
                    userId = activeUid,
                    cloudId = existing?.cloudId.orEmpty(),
                    month = month,
                    year = year,
                    bankBalancesJson = json,
                    manualAdjustment = adj,
                    adjustmentNote = adjustmentNote,
                    notes = if (isReconciled) "RECONCILED" else "PENDING",
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    fun saveEntityStartingBalance(
        type: com.example.ui.analytics.TransactionInstrumentType,
        entityKey: String,
        entityName: String,
        last4: String,
        startingBalance: Double?,
        month: Int = _analyticsMonth.value,
        year: Int = _analyticsYear.value
    ) {
        launchSafe {
            val activeUid = getActiveUserId()
            val existing = dao.getReconciliationForMonthDirect(month, year, activeUid)
            val currentList = existing?.takeIf { it.bankBalancesJson.isNotBlank() && it.bankBalancesJson != "[]" }
                ?.let { FinMoneyRepository.parseBankBalances(it.bankBalancesJson) }
                ?.toMutableList()
                ?: mutableListOf()

            val storageName = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.balanceStorageName(type, entityName)
            val storageId = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.balanceStorageId(type, entityKey, entityName, last4)
            val cleanLast4 = if (type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) {
                ""
            } else {
                last4.filter(Char::isDigit).takeLast(4)
            }

            val matchIndex = currentList.indexOfFirst { item ->
                item.id == storageId ||
                    (item.bankName.equals(storageName, ignoreCase = true) &&
                        item.accountNumberLast4.filter(Char::isDigit).takeLast(4) == cleanLast4)
            }

            val now = System.currentTimeMillis()
            val marker = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.MANUAL_START_MARKER

            if (startingBalance == null) {
                if (matchIndex >= 0) {
                    val prev = currentList[matchIndex]
                    val keepAsAlertSeed = type == com.example.ui.analytics.TransactionInstrumentType.BANK_ACCOUNT &&
                        (prev.availableBalance > 0.0 || prev.endingBalance > 0.0)
                    if (keepAsAlertSeed) {
                        val cleanedNotes = prev.notes.replace(marker, "").trim()
                        currentList[matchIndex] = prev.copy(
                            startingBalance = 0.0,
                            notes = cleanedNotes,
                            lastUpdatedTimestamp = now
                        )
                    } else {
                        currentList.removeAt(matchIndex)
                    }
                }
            } else if (matchIndex >= 0) {
                val prev = currentList[matchIndex]
                val updatedNotes = if (prev.notes.contains(marker, ignoreCase = true)) {
                    prev.notes
                } else {
                    listOf(prev.notes.trim(), marker).filter { it.isNotBlank() }.joinToString(" | ")
                }
                currentList[matchIndex] = prev.copy(
                    bankName = storageName,
                    accountNumberLast4 = cleanLast4,
                    startingBalance = startingBalance,
                    notes = updatedNotes,
                    lastUpdatedTimestamp = now
                )
            } else {
                currentList.add(
                    BankBalanceItem(
                        id = storageId,
                        bankName = storageName,
                        accountNumberLast4 = cleanLast4,
                        startingBalance = startingBalance,
                        endingBalance = 0.0,
                        availableBalance = 0.0,
                        notes = marker,
                        lastUpdatedTimestamp = now
                    )
                )
            }

            val json = FinMoneyRepository.encodeBankBalances(currentList)
            dao.insertOrUpdateReconciliation(
                MonthlyReconciliation(
                    id = existing?.id ?: 0L,
                    userId = activeUid,
                    cloudId = existing?.cloudId.orEmpty(),
                    month = month,
                    year = year,
                    bankBalancesJson = json,
                    manualAdjustment = existing?.manualAdjustment ?: 0.0,
                    adjustmentNote = existing?.adjustmentNote.orEmpty(),
                    notes = existing?.notes?.ifBlank { "PENDING" } ?: "PENDING",
                    updatedAt = now
                )
            )
        }
    }

    fun simulateBankAlert(index: Int = 0, context: Context? = null) {}

    fun deleteBankTransaction(id: Long) {
        launchSafe {
            val tx = dao.getBankTransactionById(id)
            dao.deleteBankTransaction(id)
            if (tx != null) {
                queueCloudAfterLocal { user -> LocalFirstCloudSync.queueBankTransactionDeletion(app, user, tx) }
            }
        }
    }

    fun deleteBankTransaction(tx: BankTransactionRecord) {
        launchSafe {
            dao.deleteBankTransaction(tx.id)
            queueCloudAfterLocal { user -> LocalFirstCloudSync.queueBankTransactionDeletion(app, user, tx) }
        }
    }

    fun updateBankTransaction(tx: BankTransactionRecord) {
        launchSafe {
            val activeUid = getActiveUserId()
            val updatedTx = if (tx.userId.isBlank()) tx.copy(userId = activeUid) else tx
            dao.insertBankTransaction(updatedTx)
        }
    }

    fun reassignBankTransactionInstrument(
        tx: BankTransactionRecord,
        type: com.example.ui.analytics.TransactionInstrumentType,
        name: String,
        last4: String = ""
    ) {
        launchSafe {
            val activeUid = getActiveUserId()
            val cleanName = name.trim()
            val cleanLast4 = if (type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) {
                ""
            } else {
                last4.filter { it.isDigit() }.takeLast(4)
            }
            val newClass = when (type) {
                com.example.ui.analytics.TransactionInstrumentType.BANK_ACCOUNT -> "Bank"
                com.example.ui.analytics.TransactionInstrumentType.CREDIT_CARD -> "Credit Card"
                com.example.ui.analytics.TransactionInstrumentType.DEBIT_CARD -> "Debit Card"
                com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER -> "Peer Transfer"
            }
            val newOriginalText = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine
                .upsertInstrumentTagInNotes(tx.originalText, type, cleanName, cleanLast4)
            val newCategory = if (type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) {
                DebitCategory.PEER_TRANSFER.name
            } else {
                tx.category
            }
            val newBankName = when (type) {
                com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER ->
                    if (com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.isKnownBankIssuer(tx.bankName)) tx.bankName else "P2P Transfer"
                else -> cleanName.ifBlank { tx.bankName }
            }
            val newMerchant = if (type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER && cleanName.isNotBlank()) {
                cleanName
            } else {
                tx.merchant
            }
            val updatedTx = tx.copy(
                userId = tx.userId.ifBlank { activeUid },
                bankName = newBankName,
                accountNumberLast4 = if (type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) tx.accountNumberLast4 else cleanLast4,
                classification = newClass,
                category = newCategory,
                merchant = newMerchant,
                originalText = newOriginalText
            )
            dao.updateBankTransaction(updatedTx)

            // Sync any linked DebitItem
            val tokenId = tx.id.toString().lowercase(java.util.Locale.US)
            val tokenCloud = tx.cloudId.trim().lowercase(java.util.Locale.US)
            val allDebs = dao.getAllDebitsDirect(activeUid)
            for (d in allDebs) {
                val tok = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.extractBankTxToken(d.notes)
                if (tok != null && (tok == tokenId || (tokenCloud.isNotBlank() && tok == tokenCloud))) {
                    val updatedDebit = d.copy(
                        isPaidViaCreditCard = type == com.example.ui.analytics.TransactionInstrumentType.CREDIT_CARD,
                        isPaidViaDebitCard = type == com.example.ui.analytics.TransactionInstrumentType.DEBIT_CARD,
                        category = if (type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) {
                            DebitCategory.PEER_TRANSFER.name
                        } else {
                            d.category
                        },
                        notes = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine
                            .upsertInstrumentTagInNotes(d.notes, type, cleanName, cleanLast4)
                    )
                    repository.updateDebit(updatedDebit)
                    queueCloudAfterLocal { user -> LocalFirstCloudSync.queueExpense(app, user, updatedDebit) }
                }
            }

            // Sync any linked IncomeSource
            val allSalaries = dao.getAllSalaryRecordsDirect(activeUid)
            val tag = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(type, cleanName, cleanLast4)
            for (sal in allSalaries) {
                val sources = getOrCreateIncomeSources(sal)
                var changed = false
                for (i in sources.indices) {
                    val tok = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.extractBankTxToken(sources[i].id)
                    if (tok != null && (tok == tokenId || (tokenCloud.isNotBlank() && tok == tokenCloud))) {
                        sources[i] = sources[i].copy(
                            category = if (type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) DebitCategory.PEER_TRANSFER.name else sources[i].category,
                            instrumentTag = tag
                        )
                        changed = true
                    }
                }
                if (changed) {
                    saveUpdatedIncomeSources(sal, sources, sal.month, sal.year)
                }
            }

            // Feed correction into self-learning when changing to/from P2P
            try {
                if (newCategory != tx.category || newMerchant != tx.merchant) {
                    com.example.learning.AdaptiveLearningEngine.learnFromPendingEditSync(
                        dao = dao,
                        originalTx = tx,
                        newCategory = newCategory,
                        newTitle = newMerchant.ifBlank { cleanName }
                    )
                }
            } catch (_: Exception) {}

            unhideInstrumentIfExcluded(activeUid, type, cleanName, cleanLast4)
            unhideInstrumentIfExcluded(activeUid, type, cleanName, cleanLast4)
            unhideInstrumentIfExcluded(activeUid, type, cleanName, cleanLast4)
            notifyUser("Updated to ${type.label}${if (cleanName.isNotBlank()) " · $cleanName" else ""}")
        }
    }

    fun reassignDebitInstrument(
        item: DebitItem,
        type: com.example.ui.analytics.TransactionInstrumentType,
        name: String,
        last4: String = ""
    ) {
        launchSafe {
            val activeUid = getActiveUserId()
            val cleanName = name.trim()
            val cleanLast4 = if (type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) {
                ""
            } else {
                last4.filter { it.isDigit() }.takeLast(4)
            }
            val updatedDebit = item.copy(
                isPaidViaCreditCard = type == com.example.ui.analytics.TransactionInstrumentType.CREDIT_CARD,
                isPaidViaDebitCard = type == com.example.ui.analytics.TransactionInstrumentType.DEBIT_CARD,
                category = if (type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) {
                    DebitCategory.PEER_TRANSFER.name
                } else {
                    item.category
                },
                notes = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine
                    .upsertInstrumentTagInNotes(item.notes, type, cleanName, cleanLast4)
            )
            repository.updateDebit(updatedDebit)
            queueCloudAfterLocal { user -> LocalFirstCloudSync.queueExpense(app, user, updatedDebit) }

            val tok = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.extractBankTxToken(item.notes)
            val linked = dao.getRecentBankTransactionsDirect(500, activeUid).firstOrNull {
                (tok != null && (it.id.toString().equals(tok, true) || it.cloudId.equals(tok, true))) ||
                    (item.id > 0L && it.matchedDebitId == item.id)
            }
            if (linked != null) {
                    val newClass = when (type) {
                        com.example.ui.analytics.TransactionInstrumentType.BANK_ACCOUNT -> "Bank"
                        com.example.ui.analytics.TransactionInstrumentType.CREDIT_CARD -> "Credit Card"
                        com.example.ui.analytics.TransactionInstrumentType.DEBIT_CARD -> "Debit Card"
                        com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER -> "Peer Transfer"
                    }
                    dao.updateBankTransaction(
                        linked.copy(
                            classification = newClass,
                            bankName = if (type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER &&
                                !com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.isKnownBankIssuer(linked.bankName)
                            ) "P2P Transfer" else cleanName.ifBlank { linked.bankName },
                            accountNumberLast4 = if (type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) linked.accountNumberLast4 else cleanLast4,
                            category = if (type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) DebitCategory.PEER_TRANSFER.name else linked.category,
                            merchant = if (type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER && cleanName.isNotBlank()) cleanName else linked.merchant,
                            originalText = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine
                                .upsertInstrumentTagInNotes(linked.originalText, type, cleanName, cleanLast4)
                        )
                    )
                }

            try {
                com.example.learning.AdaptiveLearningEngine.learnFromDebitEditSync(
                    dao = dao,
                    oldItem = item,
                    newItem = updatedDebit
                )
            } catch (_: Exception) {}

            notifyUser("Updated to ${type.label}${if (cleanName.isNotBlank()) " · $cleanName" else ""}")
        }
    }

    fun reassignIncomeInstrument(
        item: IncomeSource,
        type: com.example.ui.analytics.TransactionInstrumentType,
        name: String,
        last4: String = ""
    ) {
        launchSafe {
            val activeUid = getActiveUserId()
            val cleanName = name.trim()
            val cleanLast4 = if (type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) {
                ""
            } else {
                last4.filter { it.isDigit() }.takeLast(4)
            }
            val tag = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(type, cleanName, cleanLast4)
            val allSalaries = dao.getAllSalaryRecordsDirect(activeUid)
                .ifEmpty { dao.getAllSalaryRecordsDirect("") }
                .ifEmpty { dao.getAllSalaryRecordsDirect("user_default") }
            for (sal in allSalaries) {
                val sources = getOrCreateIncomeSources(sal)
                val idx = sources.indexOfFirst { it.id == item.id }
                if (idx != -1) {
                    sources[idx] = sources[idx].copy(
                        category = if (type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) {
                            DebitCategory.PEER_TRANSFER.name
                        } else {
                            sources[idx].category
                        },
                        instrumentTag = tag
                    )
                    saveUpdatedIncomeSources(sal, sources, sal.month, sal.year)
                    break
                }
            }

            val tok = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.extractBankTxToken(item.id)
            if (tok != null) {
                val linked = dao.getRecentBankTransactionsDirect(500, activeUid).firstOrNull {
                    it.id.toString().equals(tok, true) || it.cloudId.equals(tok, true)
                }
                if (linked != null) {
                    val newClass = when (type) {
                        com.example.ui.analytics.TransactionInstrumentType.BANK_ACCOUNT -> "Bank"
                        com.example.ui.analytics.TransactionInstrumentType.CREDIT_CARD -> "Credit Card"
                        com.example.ui.analytics.TransactionInstrumentType.DEBIT_CARD -> "Debit Card"
                        com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER -> "Peer Transfer"
                    }
                    dao.updateBankTransaction(
                        linked.copy(
                            classification = newClass,
                            bankName = if (type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER &&
                                !com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.isKnownBankIssuer(linked.bankName)
                            ) "P2P Transfer" else cleanName.ifBlank { linked.bankName },
                            accountNumberLast4 = if (type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) linked.accountNumberLast4 else cleanLast4,
                            category = if (type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) DebitCategory.PEER_TRANSFER.name else linked.category,
                            merchant = if (type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER && cleanName.isNotBlank()) cleanName else linked.merchant,
                            originalText = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine
                                .upsertInstrumentTagInNotes(linked.originalText, type, cleanName, cleanLast4)
                        )
                    )
                }
            }
            notifyUser("Updated to ${type.label}${if (cleanName.isNotBlank()) " · $cleanName" else ""}")
        }
    }

    fun reassignInstrumentTxItem(
        txItem: com.example.ui.analytics.InstrumentTxItem,
        type: com.example.ui.analytics.TransactionInstrumentType,
        name: String,
        last4: String = ""
    ) {
        launchSafe {
            val activeUid = getActiveUserId()
            when {
                txItem.bankTxId != null -> {
                    val tx = dao.getBankTransactionById(txItem.bankTxId)
                    if (tx != null) {
                        reassignBankTransactionInstrument(tx, type, name, last4)
                        return@launchSafe
                    }
                }
                txItem.debitId != null -> {
                    val debit = dao.getDebitById(txItem.debitId)
                    if (debit != null) {
                        reassignDebitInstrument(debit, type, name, last4)
                        return@launchSafe
                    }
                }
                !txItem.incomeId.isNullOrBlank() -> {
                    val allSalaries = dao.getAllSalaryRecordsDirect(activeUid)
                    for (sal in allSalaries) {
                        val found = getOrCreateIncomeSources(sal).firstOrNull { it.id == txItem.incomeId }
                        if (found != null) {
                            reassignIncomeInstrument(found, type, name, last4)
                            return@launchSafe
                        }
                    }
                }
            }
        }
    }

    sealed class EditableTransactionTarget {
        data class Expense(val debit: DebitItem) : EditableTransactionTarget()
        data class Income(val income: IncomeSource) : EditableTransactionTarget()
        data class BankAlert(val tx: BankTransactionRecord) : EditableTransactionTarget()
    }

    fun resolveEditableTransaction(
        txItem: com.example.ui.analytics.InstrumentTxItem,
        onResolved: (EditableTransactionTarget?) -> Unit
    ) {
        launchSafe {
            val activeUid = getActiveUserId()
            val target: EditableTransactionTarget? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                // 1) Explicit IncomeSource link
                if (!txItem.incomeId.isNullOrBlank()) {
                    val allSalaries = dao.getAllSalaryRecordsDirect(activeUid)
                    for (sal in allSalaries) {
                        val found = getOrCreateIncomeSources(sal).firstOrNull { it.id == txItem.incomeId }
                        if (found != null) {
                            return@withContext EditableTransactionTarget.Income(
                                found.copy(
                                    sourceMonth = found.sourceMonth.takeIf { it in 1..12 } ?: sal.month,
                                    sourceYear = found.sourceYear.takeIf { it > 0 } ?: sal.year
                                )
                            )
                        }
                    }
                }

                // 2) Explicit DebitItem link
                if (txItem.debitId != null) {
                    val debit = dao.getDebitById(txItem.debitId)
                    if (debit != null) {
                        return@withContext EditableTransactionTarget.Expense(debit)
                    }
                }

                // 3) BankTransactionRecord lookup (match linked DebitItem or IncomeSource via tokens/fields)
                if (txItem.bankTxId != null) {
                    val tx = dao.getBankTransactionById(txItem.bankTxId)
                    if (tx != null) {
                        tx.matchedDebitId?.let { matchedId ->
                            dao.getDebitById(matchedId)?.let {
                                return@withContext EditableTransactionTarget.Expense(it)
                            }
                        }

                        val txIdToken = tx.id.toString()
                        val cloudToken = tx.cloudId.trim()

                        val allDebitsList = dao.getAllDebitsDirect(activeUid)
                        val matchedDebit = allDebitsList.firstOrNull { d ->
                            val tok = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.extractBankTxToken(d.notes)
                            tok != null && (tok.equals(txIdToken, true) || (cloudToken.isNotBlank() && tok.equals(cloudToken, true)))
                        }
                        if (matchedDebit != null) {
                            return@withContext EditableTransactionTarget.Expense(matchedDebit)
                        }

                        val allSalaries = dao.getAllSalaryRecordsDirect(activeUid)
                        for (sal in allSalaries) {
                            val sources = getOrCreateIncomeSources(sal)
                            val tokenMatch = sources.firstOrNull { src ->
                                val tok = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.extractBankTxToken(src.id)
                                tok != null && (tok.equals(txIdToken, true) || (cloudToken.isNotBlank() && tok.equals(cloudToken, true)))
                            }
                            if (tokenMatch != null) {
                                return@withContext EditableTransactionTarget.Income(
                                    tokenMatch.copy(
                                        sourceMonth = tokenMatch.sourceMonth.takeIf { it in 1..12 } ?: sal.month,
                                        sourceYear = tokenMatch.sourceYear.takeIf { it > 0 } ?: sal.year
                                    )
                                )
                            }
                        }

                        if (tx.type.equals("CREDIT", true) && tx.status.equals("APPROVED", true)) {
                            val txCal = java.util.Calendar.getInstance().apply { timeInMillis = tx.timestamp }
                            val txMonth = txCal.get(java.util.Calendar.MONTH) + 1
                            val txYear = txCal.get(java.util.Calendar.YEAR)
                            val sameMonthSal = allSalaries.firstOrNull { it.month == txMonth && it.year == txYear }
                            if (sameMonthSal != null) {
                                val fuzzyMatch = getOrCreateIncomeSources(sameMonthSal).firstOrNull { src ->
                                    kotlin.math.abs(src.amount - tx.amount) < 0.01 &&
                                        (src.title.equals(tx.merchant, true) || src.name.equals(tx.merchant, true))
                                }
                                if (fuzzyMatch != null) {
                                    return@withContext EditableTransactionTarget.Income(
                                        fuzzyMatch.copy(
                                            sourceMonth = fuzzyMatch.sourceMonth.takeIf { it in 1..12 } ?: sameMonthSal.month,
                                            sourceYear = fuzzyMatch.sourceYear.takeIf { it > 0 } ?: sameMonthSal.year
                                        )
                                    )
                                }
                            }
                        }

                        return@withContext EditableTransactionTarget.BankAlert(tx)
                    }
                }
                null
            }
            onResolved(target)
        }
    }

    fun clearAllBankTransactions() {
        launchSafe {
            dao.clearAllBankTransactions(getActiveUserId())
        }
    }

    fun scanDeviceSms(context: Context) {}
    fun parseAndProcessCustomAlert(text: String, title: String = "", context: Context? = null) {
        val targetContext = context ?: app
        launchSafe {
            val classified = com.example.service.ai.TransactionAiClassifier.classify(
                rawText = text,
                senderOrTitle = title,
                sourcePackage = "com.example.custom.alert"
            )
            if (!classified.isFinancial) {
                notifyUser("Ignored invalid alert: Non-financial or promotional message")
            } else if (classified.amount > 0.0) {
                BankSyncManager.processNotificationSuspend(
                    context = targetContext,
                    title = title.ifBlank { classified.sender.ifBlank { "Bank Alert" } },
                    text = text,
                    packageName = "com.example.custom.alert",
                    timestamp = classified.date
                )
                notifyUser("Processed transaction: ₹${classified.amount} (${classified.displayTitle.ifBlank { classified.sender }})")
            } else {
                notifyUser("Non-financial alert ignored: No transaction amount found")
            }
        }
    }

    private val autoRefinedPendingTxIds = java.util.Collections.synchronizedSet(HashSet<Long>())
    private val autoReconciledAccountTxIds = java.util.Collections.synchronizedSet(HashSet<Long>())
    private val prunedBalancePeriods = java.util.Collections.synchronizedSet(HashSet<String>())
    private val autoRefineMutex = Mutex()
    private val _isAiCleanupRunning = MutableStateFlow(false)
    val isAiCleanupRunning: StateFlow<Boolean> = _isAiCleanupRunning.asStateFlow()

    suspend fun autoRefinePendingOnForegroundOpen(maxItems: Int = 12): Int {
        if (!com.example.service.ai.OnDeviceGenAiLlmEngine.isAppInForeground()) return 0
        return autoRefineMutex.withLock {
            val activeUserId = getActiveUserId()
            val pendingRefined = com.example.service.gemini.GeminiNotificationClassificationService.autoRefinePendingNeedingAi(
                context = app,
                dao = dao,
                userId = activeUserId,
                processedIds = autoRefinedPendingTxIds,
                maxItems = maxItems
            )
            val accountsReconciled = com.example.service.gemini.GeminiNotificationClassificationService.reconcileAccountsWithAi(
                context = app,
                dao = dao,
                userId = activeUserId,
                processedIds = autoReconciledAccountTxIds,
                maxItems = maxItems.coerceAtLeast(16)
            )
            val periodKey = "${_analyticsYear.value}-${_analyticsMonth.value}"
            val balancesPruned = if (prunedBalancePeriods.add(periodKey)) {
                com.example.service.gemini.GeminiNotificationClassificationService.pruneStaleUnverifiedPaymentsBalances(
                    dao = dao,
                    userId = activeUserId,
                    month = _analyticsMonth.value,
                    year = _analyticsYear.value
                )
            } else 0
            pendingRefined + accountsReconciled + balancesPruned
        }
    }

    fun runAiCleanupForExistingData(
        month: Int = _analyticsMonth.value,
        year: Int = _analyticsYear.value
    ) {
        if (_isAiCleanupRunning.value) return
        launchSafe(Dispatchers.IO) {
            _isAiCleanupRunning.value = true
            try {
                val activeUserId = getActiveUserId()
                val summary = com.example.service.gemini.GeminiNotificationClassificationService
                    .cleanupAndReconcileExistingDataWithAi(
                        context = app,
                        dao = dao,
                        userId = activeUserId,
                        month = month,
                        year = year
                    )
                autoReconciledAccountTxIds.clear()
                prunedBalancePeriods.add("$year-$month")
                val parts = buildList {
                    if (summary.transactionsUpdated > 0) add("${summary.transactionsUpdated} txn(s) updated")
                    if (summary.promosRemoved > 0) add("${summary.promosRemoved} promo(s) removed")
                    if (summary.staleBalancesRemoved > 0) add("${summary.staleBalancesRemoved} stale account(s) removed")
                }
                val msg = if (parts.isEmpty()) {
                    "AI checked existing data — everything is clean."
                } else {
                    "AI cleaned: ${parts.joinToString(", ")}."
                }
                notifyUser(msg)
            } catch (e: Exception) {
                Log.w(TAG, "AI cleanup failed: ${e.message}")
                notifyUser("Could not finish AI cleanup.")
            } finally {
                _isAiCleanupRunning.value = false
            }
        }
    }

    fun reclassifyTransactionWithGemini(txId: Long) {
        launchSafe {
            val ctx = getApplication<Application>()
            com.example.service.gemini.GeminiNotificationClassificationService
                .updateTransactionClassification(ctx, txId)
                .onSuccess { c -> notifyUser("Updated: ${c.displayTitle} • ${c.category}") }
                .onFailure { err -> notifyUser(err.message ?: "Could not refine") }
        }
    }

    fun batchRefineWithGemini() {
        launchSafe {
            val ctx = getApplication<Application>()
            val n = com.example.service.gemini.GeminiNotificationClassificationService
                .batchRefinePendingTransactions(ctx)
            notifyUser(if (n > 0) "Refined $n pending item(s) with AI." else "Nothing to refine.")
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val aiDuplicateAuditMap: StateFlow<Map<Long, com.example.service.EntryAuditResult>> = bankTransactions
        .mapLatest { list ->
            val pending = list.filter { tx -> !tx.isConfirmed && tx.status.equals("PENDING", ignoreCase = true) }
            if (pending.isEmpty() || !com.example.service.ai.OnDeviceGenAiLlmEngine.isAppInForeground()) {
                return@mapLatest emptyMap<Long, com.example.service.EntryAuditResult>()
            }
            val verdicts = kotlinx.coroutines.withContext(Dispatchers.IO) {
                com.example.service.ai.TransactionAiClassifier.findSemanticDuplicatesWithGeminiNano(
                    pendingCandidates = pending,
                    existingPool = list.take(100)
                )
            }
            verdicts.mapValues { (_, verdict) ->
                com.example.service.EntryAuditResult(
                    isDuplicate = verdict.isDuplicate,
                    duplicateConfidence = com.example.service.DuplicateConfidence.RAPID_BROADCAST_MATCH,
                    duplicateReason = verdict.reason,
                    matchedTxId = verdict.matchedTxId
                )
            }
        }
        .catch { emit(emptyMap()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val pendingBankTransactions: StateFlow<List<BankTransactionRecord>> = combine(
        bankTransactions,
        aiDuplicateAuditMap
    ) { list, aiDupMap ->
        val pending = list.filter { tx ->
            !tx.isConfirmed &&
                tx.status.equals("PENDING", ignoreCase = true) &&
                !tx.isDuplicate &&
                !tx.isIncorrect &&
                com.example.service.TransactionParser.determineNonFinancialReason(tx.originalText, tx.bankName) == null
        }
        val audit = EntryIntegrityEngine.auditPendingTransactions(pending)
        pending.filter { tx ->
            audit[tx.id]?.isDuplicate != true &&
                aiDupMap[tx.id]?.isDuplicate != true &&
                audit[tx.id]?.isIncorrect != true
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun approveAllPendingTransactions() {
        launchSafe {
            val pending = dao.getPendingBankTransactionsDirect(getActiveUserId())
            val audit = EntryIntegrityEngine.auditPendingTransactions(pending)
            val aiDups = aiDuplicateAuditMap.value
            val toApprove = pending.filter { tx ->
                !tx.isDuplicate &&
                    audit[tx.id]?.isDuplicate != true &&
                    aiDups[tx.id]?.isDuplicate != true
            }
            var ok = 0
            toApprove.forEach { tx ->
                val msg = BankSyncManager.approveTransactionAndCreateExpense(
                    context = app,
                    txId = tx.id,
                    customCategory = tx.category,
                    allowDuplicateOverride = false
                )
                if (!msg.contains("not found", ignoreCase = true) &&
                    !msg.startsWith("Skipped duplicate", ignoreCase = true)
                ) ok++
            }
            notifyUser(
                if (ok == 0) "Nothing to approve."
                else "Saved $ok ${if (ok == 1) "entry" else "entries"} on this device. Cloud will follow."
            )
        }
    }

    fun dismissAllPendingTransactions() {
        launchSafe {
            val pending = dao.getPendingBankTransactionsDirect(getActiveUserId())
            if (pending.isEmpty()) {
                notifyUser("Nothing to dismiss.")
                return@launchSafe
            }
            var count = 0
            pending.forEach { tx ->
                BankSyncManager.rejectTransaction(context = app, txId = tx.id)
                count++
            }
            notifyUser("Dismissed $count auto-detected ${if (count == 1) "payment" else "payments"}.")
        }
    }

    fun approvePendingTransaction(id: Long, category: String = "GENERAL", allowDuplicateOverride: Boolean = false) {
        launchSafe {
            val msg = BankSyncManager.approveTransactionAndCreateExpense(
                context = app,
                txId = id,
                customCategory = category,
                allowDuplicateOverride = allowDuplicateOverride
            )
            notifyUser(msg)
        }
    }

    fun approvePendingTransaction(tx: BankTransactionRecord, allowDuplicateOverride: Boolean = false) {
        approvePendingTransaction(tx.id, tx.category, allowDuplicateOverride = allowDuplicateOverride)
    }

    fun rejectPendingTransaction(id: Long) {
        launchSafe {
            BankSyncManager.rejectTransaction(
                context = app,
                txId = id
            )
            notifyUser("Dismissed. It will not be added to expenses or income.")
        }
    }

    fun rejectPendingTransaction(tx: BankTransactionRecord) {
        rejectPendingTransaction(tx.id)
    }

    fun clearAuditLogs() {
        launchSafe {
            dao.clearAllAuditLogs()
            notifyUser("Audit logs cleared.")
        }
    }

    // --- Self-Learning Engine Rule Management ---
    fun deleteLearnedRule(id: Long) {
        launchSafe {
            dao.deleteLearnedRule(id)
            notifyUser("Learned rule removed.")
        }
    }

    fun toggleRuleAutoIgnored(rule: LearnedTransactionRule) {
        launchSafe {
            val newIgnored = !rule.isAutoIgnored
            dao.updateRuleAutoIgnored(rule.id, newIgnored)
            notifyUser(if (newIgnored) "Pattern '${rule.patternKey}' will now be auto-ignored." else "Pattern '${rule.patternKey}' restored to active learning.")
        }
    }

    fun clearAllLearnedRules() {
        launchSafe {
            dao.clearAllLearnedRules(getActiveUserId())
            notifyUser("All self-learning rules cleared.")
        }
    }

    // --- Axio-Style Similarity Intelligence & Retroactive Bulk Updates ---
    private val _similarTransactionsPrompt = MutableStateFlow<com.example.learning.SimilarTransactionsPrompt?>(null)
    val similarTransactionsPrompt: StateFlow<com.example.learning.SimilarTransactionsPrompt?> = _similarTransactionsPrompt.asStateFlow()

    fun dismissSimilarTransactionsPrompt() {
        _similarTransactionsPrompt.value = null
    }

    fun applySimilarTransactionsBulkUpdate(selectedCandidateIds: Set<String>) {
        val prompt = _similarTransactionsPrompt.value ?: return
        launchSafe {
            val count = com.example.learning.SimilarTransactionsManager.executeBulkUpdate(
                context = app,
                dao = dao,
                prompt = prompt,
                selectedCandidateIds = selectedCandidateIds,
                userId = getActiveUserId()
            )
            _similarTransactionsPrompt.value = null
            notifyUser("Updated $count similar transaction(s) for '${prompt.merchantName}'.")
        }
    }

    fun updatePendingTransactionCategory(tx: BankTransactionRecord, newCategory: String, newTitle: String = "") {
        launchSafe {
            val activeUid = getActiveUserId()
            val updated = tx.copy(
                category = newCategory,
                merchant = newTitle.ifBlank { tx.merchant }
            )
            dao.updateBankTransaction(updated)

            // Immediately learn this payee -> category & title preference from the original message counterparty
            try {
                val learned = com.example.learning.AdaptiveLearningEngine.learnFromPendingEditSync(
                    dao = dao,
                    originalTx = tx.copy(userId = tx.userId.ifBlank { activeUid }),
                    newCategory = newCategory,
                    newTitle = newTitle
                )
                if (learned == null && tx.merchant.isNotBlank()) {
                    com.example.service.ai.OnDeviceMessageSlmEngine.recordUserFeedback(
                        merchantOrKey = tx.merchant,
                        correctedCategory = newCategory,
                        rejected = false,
                        preferredTitle = newTitle
                    )
                }
                com.example.service.ai.OnDeviceGenAiLlmEngine.invalidatePredictionCache()
            } catch (e: Exception) {
                android.util.Log.w("FinMoneyViewModel", "Self-learning for pending edit failed: ${e.message}")
            }

            // Scan for other similar transactions matching the exact same counterparty
            val pendingList = dao.getPendingBankTransactionsDirect(activeUid)
            val debits = dao.getAllDebitsDirect(activeUid)
            val prompt = com.example.learning.SimilarTransactionsManager.findSimilarForPendingTx(
                editedTx = tx,
                newCategory = newCategory,
                newTitle = newTitle,
                pendingList = pendingList,
                debitList = debits
            )
            if (prompt != null && prompt.candidates.isNotEmpty()) {
                _similarTransactionsPrompt.value = prompt
            }
        }
    }

    // --- Axio-Style Due Payment Match Engine ---
    private val _duePaymentMatchPrompt = MutableStateFlow<com.example.learning.DuePaymentMatchPrompt?>(null)
    val duePaymentMatchPrompt: StateFlow<com.example.learning.DuePaymentMatchPrompt?> = _duePaymentMatchPrompt.asStateFlow()

    fun dismissDuePaymentMatchPrompt() {
        _duePaymentMatchPrompt.value = null
    }

    fun confirmSettleDuePaymentMatch(
        selectedCandidate: com.example.learning.DuePaymentMatchCandidate? = null
    ) {
        val prompt = _duePaymentMatchPrompt.value ?: return
        val candidate = selectedCandidate ?: prompt.candidate
        launchSafe {
            val resultMsg = com.example.learning.DuePaymentMatchEngine.executeSettleAndApprove(
                context = app,
                dao = dao,
                prompt = prompt,
                selectedCandidate = candidate,
                userId = getActiveUserId(),
                onIncomeSettled = { existingRecord, updatedSources, month, year ->
                    saveUpdatedIncomeSources(existingRecord, updatedSources, month, year)
                }
            )
            _duePaymentMatchPrompt.value = null
            notifyUser(resultMsg)
        }
    }

    fun checkAndPromptDuePaymentMatch(tx: BankTransactionRecord, allowDuplicateOverride: Boolean = false) {
        launchSafe {
            if (allowDuplicateOverride) {
                approvePendingTransaction(tx, allowDuplicateOverride = true)
                return@launchSafe
            }
            val prompt = com.example.learning.DuePaymentMatchEngine.findMatchingDueItem(
                dao = dao,
                tx = tx,
                userId = getActiveUserId()
            )
            if (prompt != null) {
                _duePaymentMatchPrompt.value = prompt
            } else {
                approvePendingTransaction(tx, allowDuplicateOverride = false)
            }
        }
    }

    // Kubera AI Chat State
    private val _kuberaMessages = MutableStateFlow(
        listOf(
            KuberaMessage(
                sender = KuberaSender.KUBERA,
                text = "Greetings! I am Lord Kubera, Guardian of Celestial Wealth. How may I guide your financial prosperity today?"
            )
        )
    )
    val kuberaMessages: StateFlow<List<KuberaMessage>> = _kuberaMessages.asStateFlow()

    private val _isKuberaThinking = MutableStateFlow(false)
    val isKuberaThinking: StateFlow<Boolean> = _isKuberaThinking.asStateFlow()

    private val _isKuberaSpeaking = MutableStateFlow(false)
    val isKuberaSpeaking: StateFlow<Boolean> = _isKuberaSpeaking.asStateFlow()

    private val _groqApiKey = MutableStateFlow(groqApiClient.getApiKey())
    val groqApiKey: StateFlow<String> = _groqApiKey.asStateFlow()

    private val _selectedGroqModel = MutableStateFlow("llama-3.3-70b-versatile")
    val selectedGroqModel: StateFlow<String> = _selectedGroqModel.asStateFlow()

    fun clearKuberaChat() {
        _kuberaMessages.value = listOf(
            KuberaMessage(
                sender = KuberaSender.KUBERA,
                text = "Greetings! I am Lord Kubera, Guardian of Celestial Wealth. How may I guide your financial prosperity today?"
            )
        )
    }

    fun setSelectedGroqModel(model: String) {
        _selectedGroqModel.value = model
    }

    fun sendKuberaUserMessage(text: String) {
        if (text.isBlank()) return
        val userMsg = KuberaMessage(sender = KuberaSender.USER, text = text)
        _kuberaMessages.value = _kuberaMessages.value + userMsg
        _isKuberaThinking.value = true

        launchSafe(Dispatchers.IO) {
            val key = _groqApiKey.value
            val summary = monthlySummary.value
            val responseText = generateOfflineKuberaAdvice(text, summary)
            _isKuberaThinking.value = false
            _kuberaMessages.value = _kuberaMessages.value + KuberaMessage(sender = KuberaSender.KUBERA, text = responseText)
        }
    }

    fun runKuberaAudit(auditMode: Any? = null) {
        sendKuberaUserMessage("Perform a full Kubera financial audit of my current monthly budget, loans, and bank balances.")
    }

    fun chantKuberaMantra() {
        sendKuberaUserMessage("Bless me with the sacred Kubera Dhan Vridhi Mantra and financial wisdom.")
    }

    fun speakKuberaMessage(text: String) {}

    fun getLiveFinancialContextJson(): String {
        val s = monthlySummary.value ?: return "{}"
        return "{\"totalIncome\": ${s.totalIncome}, \"totalDebits\": ${s.totalDebits}, \"netSavings\": ${s.netFlexibleSpending}, \"bankBalance\": ${s.currentBankBalance}}"
    }

    private fun generateOfflineKuberaAdvice(query: String, summary: MonthlyFinanceSummary?): String {
        val q = query.lowercase()
        val inc = summary?.totalIncome ?: 0.0
        val deb = summary?.totalDebits ?: 0.0
        val net = inc - deb

        return when {
            q.contains("audit") || q.contains("budget") || q.contains("summary") -> {
                "🏛️ *Kubera Financial Audit*\n\n" +
                        "• Total Monthly Income: ₹${"%,.0f".format(inc)}\n" +
                        "• Total Monthly Outflow: ₹${"%,.0f".format(deb)}\n" +
                        "• Net Monthly Savings: ₹${"%,.0f".format(net)}\n\n" +
                        "*Kubera's Decree:* " +
                        if (net > 0) "Your treasury is growing steadily! Channel at least 30% of your net savings into high-yield mutual funds or sovereign gold bonds."
                        else "Caution: Your expenditure exceeds or closely matches your income. Review your EMI and dining categories to preserve liquidity."
            }
            q.contains("mantra") || q.contains("bless") -> {
                "✨ *Om Yakshaya Kuberaya Vaishravanaya Dhanadhipataye Dhanadhanya Samriddhim Me Dehi Dapaya Swaha!* ✨\n\n" +
                        "May celestial abundance flow into your accounts, and may wisdom govern every coin you spend."
            }
            q.contains("loan") || q.contains("lent") || q.contains("borrow") -> {
                "⚖️ *Ledger Wisdom:* Always verify counterparties and maintain written records for lent funds. Prioritize settling high-interest obligations first."
            }
            else -> {
                "By the order of Kubera: Your net balance stands at ₹${"%,.0f".format(net)}. " +
                        "Maintain an emergency buffer equivalent to 6 months of essential outflow (₹${"%,.0f".format(deb * 6)})."
            }
        }
    }

    fun addDebit(
        title: String,
        amount: Double,
        category: String,
        dueDateDay: Int,
        month: Int = 10,
        year: Int = 2026,
        notes: String = "",
        principalAmount: Double = 0.0,
        interestRate: Double = 0.0,
        totalTenureMonths: Int = 0,
        currentMonthTenure: Int = 1,
        isPaidViaCreditCard: Boolean = false,
        isRecurring: Boolean = false
    ) {
        launchSafe {
            val activeUid = getActiveUserId()
            persistExpense(
                DebitItem(
                    userId = activeUid,
                    cloudId = java.util.UUID.randomUUID().toString(),
                    title = title,
                    amount = amount,
                    category = category.uppercase(),
                    dueDateDay = dueDateDay,
                    month = month,
                    year = year,
                    monthYear = "%04d-%02d".format(year, month),
                    notes = notes,
                    principalAmount = principalAmount,
                    interestRate = interestRate,
                    totalTenureMonths = totalTenureMonths,
                    currentMonthTenure = currentMonthTenure,
                    isPaidViaCreditCard = isPaidViaCreditCard,
                    isRecurring = isRecurring
                )
            )
            notifyUser("Expense saved on this device.")
        }
    }

    /**
     * Prefills recurring debit obligations from recurring templates or previous months into target month.
     * Automatically increments currentMonthTenure for Chit and Loan EMIs.
     */
    fun prefillRecurringDebitsForMonth(targetMonth: Int = _currentMonth.value, targetYear: Int = _currentYear.value) {
        launchSafe {
            try {
                val activeUid = getActiveUserId()
                val allRecurringDebits = dao.getRecurringDebitsDirect(activeUid)
                    .filter { it.isRecurring && !(it.month == targetMonth && it.year == targetYear) }

                if (allRecurringDebits.isEmpty()) {
                    notifyUser("No previous recurring expenses found to prefill.")
                    return@launchSafe
                }

                // Find the most recent previous month/year that has recurring debits
                val targetCode = targetYear * 100 + targetMonth
                val recentPair = allRecurringDebits
                    .map { (it.year * 100 + it.month) to (it.year to it.month) }
                    .filter { it.first < targetCode }
                    .maxByOrNull { it.first }
                    ?.second
                    ?: allRecurringDebits
                        .map { (it.year * 100 + it.month) to (it.year to it.month) }
                        .maxByOrNull { it.first }
                        ?.second

                if (recentPair == null) {
                    notifyUser("No previous recurring expenses found.")
                    return@launchSafe
                }

                val (recentYear, recentMonth) = recentPair
                val recentRecurringDebits = allRecurringDebits.filter { it.year == recentYear && it.month == recentMonth }

                val currentMonthItems = dao.getDebitsForMonthDirect(targetMonth, targetYear, activeUid)
                val newDebitsToInsert = mutableListOf<DebitItem>()

                val templates = linkedMapOf<String, DebitItem>()
                recentRecurringDebits.forEach { item ->
                    val key = "${item.title.trim().lowercase()}|${item.category.trim().lowercase()}|${item.customCategoryName.trim().lowercase()}"
                    templates[key] = item
                }

                for (template in templates.values) {
                    val alreadyPresent = currentMonthItems.any { item ->
                        val titleMatches = item.title.trim().isNotBlank() && item.title.trim().equals(template.title.trim(), ignoreCase = true)
                        val catMatches = item.category.trim().equals(template.category.trim(), ignoreCase = true)
                        val customMatches = template.customCategoryName.trim().isNotBlank() &&
                                item.customCategoryName.trim().equals(template.customCategoryName.trim(), ignoreCase = true)

                        (titleMatches && catMatches) || customMatches || (titleMatches && Math.abs(item.amount - template.amount) < 0.01)
                    }

                    if (!alreadyPresent) {
                        val nextTenure = if (template.totalTenureMonths > 0) template.currentMonthTenure + 1 else template.currentMonthTenure
                        if (template.totalTenureMonths == 0 || nextTenure <= template.totalTenureMonths) {
                            val cal = java.util.Calendar.getInstance().apply {
                                set(java.util.Calendar.YEAR, targetYear)
                                set(java.util.Calendar.MONTH, targetMonth.coerceIn(1, 12) - 1)
                                set(java.util.Calendar.DAY_OF_MONTH, 1)
                                val maxDay = getActualMaximum(java.util.Calendar.DAY_OF_MONTH)
                                set(java.util.Calendar.DAY_OF_MONTH, template.dueDateDay.coerceIn(1, maxDay))
                                set(java.util.Calendar.HOUR_OF_DAY, 9)
                                set(java.util.Calendar.MINUTE, 0)
                                set(java.util.Calendar.SECOND, 0)
                                set(java.util.Calendar.MILLISECOND, 0)
                            }
                            val safeDueDay = cal.get(java.util.Calendar.DAY_OF_MONTH)
                            newDebitsToInsert.add(
                                template.copy(
                                    id = 0L,
                                    userId = activeUid,
                                    cloudId = "",
                                    month = targetMonth,
                                    year = targetYear,
                                    monthYear = "$targetYear-${if (targetMonth < 10) "0$targetMonth" else "$targetMonth"}",
                                    dueDateDay = safeDueDay,
                                    dueDate = cal.timeInMillis,
                                    currentMonthTenure = nextTenure,
                                    isPaid = false,
                                    paidDateTimestamp = null,
                                    paidDate = null,
                                    createdAt = System.currentTimeMillis()
                                )
                            )
                        }
                    }
                }

                if (newDebitsToInsert.isNotEmpty()) {
                    newDebitsToInsert.forEach { persistExpense(it) }
                    notifyUser("✓ Prefilled ${newDebitsToInsert.size} recurring expense(s) from recent month.")
                    Log.i("FinMoneyViewModel", "Prefilled ${newDebitsToInsert.size} recurring debits from $recentMonth/$recentYear into $targetMonth/$targetYear for $activeUid")
                } else {
                    notifyUser("All recurring expenses from recent month are already added.")
                }

            } catch (e: Exception) {
                Log.e("FinMoneyViewModel", "Failed to prefill recurring debits: ${e.message}", e)
            }
        }
    }

    fun prefillRecurringCreditsForMonth(targetMonth: Int = _currentMonth.value, targetYear: Int = _currentYear.value) {
        launchSafe {
            try {
                val activeUid = getActiveUserId()
                val allRecords = dao.getAllSalaryRecordsDirect(activeUid)
                    .filter { !(it.month == targetMonth && it.year == targetYear) }

                if (allRecords.isEmpty()) {
                    return@launchSafe
                }

                val targetCode = targetYear * 100 + targetMonth
                val recentRecord = allRecords
                    .filter { (it.year * 100 + it.month) < targetCode }
                    .maxByOrNull { it.year * 100 + it.month }
                    ?: allRecords.maxByOrNull { it.year * 100 + it.month }

                if (recentRecord == null) return@launchSafe

                val recentSources = FinMoneyRepository.parseIncomeSources(recentRecord.incomeSourcesJson)
                    .filter { it.isRecurring }

                val existing = dao.getSalaryRecordDirect(targetMonth, targetYear, activeUid)
                val currentSources = getOrCreateIncomeSources(existing)
                val toAdd = mutableListOf<IncomeSource>()

                // Check if target month is missing primary base salary
                val hasBaseSalary = currentSources.any { it.category == "SALARY" || it.id == "1" } || (existing != null && existing.baseSalary > 0.0)
                if (!hasBaseSalary) {
                    val salaryAmountToCarry = recentRecord.baseSalary.takeIf { it > 0.0 }
                        ?: recentRecord.salaryAmount.takeIf { it > 0.0 }
                        ?: 0.0
                    if (salaryAmountToCarry > 0.0) {
                        toAdd.add(
                            IncomeSource(
                                id = "1",
                                title = "Primary Salary",
                                name = "Primary Salary",
                                amount = salaryAmountToCarry,
                                category = "SALARY",
                                isReceived = false,
                                isRecurring = true,
                                receivedDateTimestamp = null,
                                sourceMonth = targetMonth,
                                sourceYear = targetYear
                            )
                        )
                    }
                }

                for (template in recentSources) {
                    val alreadyPresent = currentSources.any { item ->
                        val titleMatches = item.title.trim().isNotBlank() && item.title.trim().equals(template.title.trim(), ignoreCase = true)
                        val catMatches = item.category.trim().equals(template.category.trim(), ignoreCase = true)
                        (titleMatches && catMatches) || (catMatches && item.category == "SALARY")
                    } || toAdd.any { item ->
                        val titleMatches = item.title.trim().isNotBlank() && item.title.trim().equals(template.title.trim(), ignoreCase = true)
                        val catMatches = item.category.trim().equals(template.category.trim(), ignoreCase = true)
                        (titleMatches && catMatches) || (catMatches && item.category == "SALARY")
                    }

                    if (!alreadyPresent) {
                        toAdd.add(
                            template.copy(
                                id = java.util.UUID.randomUUID().toString(),
                                isReceived = false,
                                isRecurring = true,
                                receivedDateTimestamp = null,
                                sourceMonth = targetMonth,
                                sourceYear = targetYear
                            )
                        )
                    }
                }

                if (toAdd.isNotEmpty()) {
                    currentSources.addAll(toAdd)
                    saveUpdatedIncomeSources(existing, currentSources, targetMonth, targetYear)
                    notifyUser("✓ Added ${toAdd.size} recurring income line(s) from recent month.")
                    Log.i("FinMoneyViewModel", "Prefilled ${toAdd.size} recurring credits into $targetMonth/$targetYear")
                }
            } catch (e: Exception) {
                Log.e("FinMoneyViewModel", "Failed to prefill recurring credits: ${e.message}", e)
            }
        }
    }

    fun checkAndAutoPrefillNewMonth(targetMonth: Int, targetYear: Int) {
        launchSafe {
            try {
                val activeUid = getActiveUserId()
                val monthDebits = dao.getDebitsForMonthDirect(targetMonth, targetYear, activeUid)
                val monthSalary = dao.getSalaryRecordDirect(targetMonth, targetYear, activeUid)
                if (monthDebits.isEmpty() && (monthSalary == null || monthSalary.baseSalary == 0.0)) {
                    val anyPreviousDebits = dao.getAllDebitsDirect(activeUid).any { it.isRecurring }
                    val anyPreviousSalary = dao.getAllSalaryRecordsDirect(activeUid).isNotEmpty()
                    if (anyPreviousDebits || anyPreviousSalary) {
                        prefillRecurringDebitsForMonth(targetMonth, targetYear)
                        prefillRecurringCreditsForMonth(targetMonth, targetYear)
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun prefillRecurringForMonth(targetMonth: Int = _currentMonth.value, targetYear: Int = _currentYear.value) {
        prefillRecurringDebitsForMonth(targetMonth, targetYear)
        prefillRecurringCreditsForMonth(targetMonth, targetYear)
    }

    fun toggleDebitRecurring(item: DebitItem) {
        launchSafe {
            val updated = item.copy(isRecurring = !item.isRecurring)
            repository.updateDebit(updated)
            queueCloudAfterLocal { user -> LocalFirstCloudSync.queueExpense(app, user, updated) }
        }
    }

    fun insertDebit(item: DebitItem) {
        launchSafe {
            persistExpense(item)
            notifyUser("Expense saved on this device.")
        }
    }

    fun insertDebits(items: List<DebitItem>) {
        launchSafe {
            items.forEach { persistExpense(it) }
            notifyUser(
                if (items.size == 1) "Expense saved on this device."
                else "${items.size} expenses saved on this device."
            )
        }
    }

    fun addCustomCategory(name: String, iconName: String, colorHex: String) {
        launchSafe {
            val trimmed = name.trim()
            if (trimmed.isBlank()) {
                notifyUser("Enter a category name.")
                return@launchSafe
            }
            val uid = getActiveUserId()
            CloudSyncPreferences.unmarkCategoryDeleted(app, uid, trimmed)
            val existing = dao.getCustomCategoryByName(trimmed, uid)
            if (existing != null) {
                notifyUser("A category with this name already exists.")
                return@launchSafe
            }
            dao.insertCustomCategory(
                CustomCategory(
                    userId = uid,
                    name = trimmed,
                    displayName = trimmed,
                    iconName = iconName.ifBlank { "Category" },
                    colorHex = colorHex.ifBlank { "#00B386" }
                )
            )
            val saved = dao.getCustomCategoryByName(trimmed, uid)
            if (saved != null) {
                queueCloudAfterLocal { user -> LocalFirstCloudSync.queueCustomCategory(app, user, saved) }
            }
            notifyUser("Custom category \"$trimmed\" added.")
        }
    }

    fun updateCustomCategory(
        categoryId: Long,
        name: String,
        iconName: String,
        colorHex: String
    ) {
        launchSafe {
            val trimmed = name.trim()
            if (trimmed.isBlank()) {
                notifyUser("Enter a category name.")
                return@launchSafe
            }
            val uid = getActiveUserId()
            val all = dao.getAllCustomCategories(uid).first()
            val existing = all.find { it.id == categoryId }
            if (existing == null) {
                notifyUser("Category not found.")
                return@launchSafe
            }
            val duplicate = all.any {
                it.id != categoryId && it.name.equals(trimmed, ignoreCase = true)
            }
            if (duplicate) {
                notifyUser("A category with this name already exists.")
                return@launchSafe
            }
            val oldName = existing.name
            val affectedDebits = if (!oldName.equals(trimmed, ignoreCase = true)) {
                val before = dao.getDebitsForCustomCategoryName(oldName, uid)
                dao.renameCustomCategoryOnDebits(oldName, trimmed, uid)
                dao.renameCustomCategoryOnLearnedRules(oldName, trimmed, uid)
                before
            } else {
                emptyList()
            }
            val updated = existing.copy(
                name = trimmed,
                displayName = trimmed,
                iconName = iconName.ifBlank { "Category" },
                colorHex = colorHex.ifBlank { "#00B386" }
            )
            dao.updateCustomCategory(updated)
            queueCloudAfterLocal { user ->
                LocalFirstCloudSync.queueCustomCategory(app, user, updated)
                affectedDebits.forEach { d ->
                    LocalFirstCloudSync.queueExpense(app, user, d.copy(customCategoryName = trimmed))
                }
            }
            notifyUser(
                if (affectedDebits.isNotEmpty()) {
                    "Category renamed to \"$trimmed\" (${affectedDebits.size} expense(s) updated)."
                } else {
                    "Category updated."
                }
            )
        }
    }

    fun deleteCustomCategory(
        category: CustomCategory,
        fallbackCategory: String = DebitCategory.GENERAL.name
    ) {
        launchSafe {
            val uid = getActiveUserId()
            val resolvedFallback = CategoryFallbackResolver.resolveCategoryKey(fallbackCategory)
                .takeIf { it != DebitCategory.CUSTOM.name } ?: DebitCategory.GENERAL.name
            val fallbackLabel = CategoryFallbackResolver.displayLabel(resolvedFallback)
            val target = category.copy(userId = category.userId.ifBlank { uid })

            val affectedDebits = dao.getDebitsForCustomCategoryName(target.name, uid)
            val movedCount = dao.fallbackCustomCategoryOnDebits(target.name, resolvedFallback, uid)
            dao.fallbackCustomCategoryOnLearnedRules(target.name, resolvedFallback, uid)

            CloudSyncPreferences.markCategoryDeleted(app, uid, target.name)
            dao.deleteCustomCategoryByName(target.name, uid)
            dao.deleteCustomCategory(target)

            queueCloudAfterLocal { user ->
                affectedDebits.forEach { d ->
                    LocalFirstCloudSync.queueExpense(
                        app,
                        user,
                        d.copy(category = resolvedFallback, customCategoryName = "")
                    )
                }
                LocalFirstCloudSync.queueCustomCategoryDeletion(app, user, target)
            }
            notifyUser(
                if (movedCount > 0) {
                    "Category \"${category.name}\" removed. $movedCount expense(s) moved to $fallbackLabel."
                } else {
                    "Category \"${category.name}\" removed."
                }
            )
        }
    }

    suspend fun countExpensesUsingCustomCategory(name: String): Int {
        return dao.countDebitsForCustomCategoryName(name.trim(), getActiveUserId())
    }

    fun addCustomExpenseTag(name: String, iconName: String, colorHex: String) {
        launchSafe {
            val trimmed = name.trim()
            if (trimmed.isBlank()) {
                notifyUser("Enter a tag name.")
                return@launchSafe
            }
            val uid = getActiveUserId()
            CloudSyncPreferences.unmarkTagDeleted(app, uid, trimmed)
            if (dao.getCustomExpenseTagByName(trimmed, uid) != null) {
                notifyUser("This tag already exists.")
                return@launchSafe
            }
            dao.insertCustomExpenseTag(
                CustomExpenseTag(
                    userId = uid,
                    name = trimmed,
                    iconName = iconName.ifBlank { "LocalOffer" },
                    colorHex = colorHex.ifBlank { "#0066FF" }
                )
            )
            val saved = dao.getCustomExpenseTagByName(trimmed, uid)
            if (saved != null) {
                queueCloudAfterLocal { user -> LocalFirstCloudSync.queueCustomExpenseTag(app, user, saved) }
            }
            notifyUser("Tag \"$trimmed\" saved.")
        }
    }

    fun updateCustomExpenseTag(tagId: Long, name: String, iconName: String, colorHex: String) {
        launchSafe {
            val trimmed = name.trim()
            if (trimmed.isBlank()) {
                notifyUser("Enter a tag name.")
                return@launchSafe
            }
            val uid = getActiveUserId()
            val all = dao.getAllCustomExpenseTags(uid).first()
            val existing = all.find { it.id == tagId } ?: run {
                notifyUser("Tag not found.")
                return@launchSafe
            }
            if (all.any { it.id != tagId && it.name.equals(trimmed, ignoreCase = true) }) {
                notifyUser("This tag name already exists.")
                return@launchSafe
            }
            dao.updateCustomExpenseTag(
                existing.copy(
                    name = trimmed,
                    iconName = iconName.ifBlank { "LocalOffer" },
                    colorHex = colorHex.ifBlank { "#0066FF" }
                )
            )
            notifyUser("Tag updated.")
        }
    }

    fun deleteCustomExpenseTag(tag: CustomExpenseTag) {
        launchSafe {
            val uid = getActiveUserId()
            val target = tag.copy(userId = tag.userId.ifBlank { uid })
            CloudSyncPreferences.markTagDeleted(app, uid, target.name)
            dao.deleteCustomExpenseTagByName(target.name, uid)
            dao.deleteCustomExpenseTag(target)
            queueCloudAfterLocal { user -> LocalFirstCloudSync.queueCustomExpenseTagDeletion(app, user, target) }
            notifyUser("Tag \"${tag.name}\" removed.")
        }
    }

    fun deleteDebit(item: DebitItem) {
        launchSafe {
            repository.deleteDebit(item)
            queueCloudAfterLocal { user -> LocalFirstCloudSync.queueExpenseDeletion(app, user, item) }
        }
    }

    fun updateDebit(item: DebitItem) {
        launchSafe {
            val oldItem = dao.getDebitById(item.id)
            if (oldItem != null) {
                try {
                    com.example.audit.UserActionAuditLogger.logApprovedNextEdited(
                        context = app,
                        oldItem = oldItem,
                        newItem = item
                    )
                    com.example.learning.AdaptiveLearningEngine.learnFromDebitEditSync(
                        dao = dao,
                        oldItem = oldItem,
                        newItem = item
                    )
                } catch (e: Exception) {
                    android.util.Log.w("FinMoneyViewModel", "Audit log / self-learning for edited debit failed: ${e.message}")
                }

                // Axio-style similarity check across past debits and pending bank transactions
                val isCategoryChanged = !oldItem.category.equals(item.category, ignoreCase = true)
                val isTitleChanged = !oldItem.title.equals(item.title, ignoreCase = true)
                val isTagsChanged = !oldItem.tags.equals(item.tags, ignoreCase = true)
                if (isCategoryChanged || isTitleChanged || isTagsChanged) {
                    try {
                        val pendingList = dao.getPendingBankTransactionsDirect(getActiveUserId())
                        val debits = dao.getAllDebitsDirect(getActiveUserId())
                        val prompt = com.example.learning.SimilarTransactionsManager.findSimilarForDebit(
                            oldDebit = oldItem,
                            newDebit = item,
                            pendingList = pendingList,
                            debitList = debits
                        )
                        if (prompt != null && prompt.candidates.isNotEmpty()) {
                            _similarTransactionsPrompt.value = prompt
                        }
                    } catch (e: Exception) {
                        android.util.Log.w("FinMoneyViewModel", "Similarity check failed: ${e.message}")
                    }
                }
            }
            repository.updateDebit(item)
            queueCloudAfterLocal { user -> LocalFirstCloudSync.queueExpense(app, user, item) }
        }
    }

    fun toggleDebitCreditCardStatus(item: DebitItem) {
        launchSafe {
            val newCcStatus = !item.isActualCreditCardTransaction()
            val updated = item.copy(
                isPaidViaCreditCard = newCcStatus,
                isPaidViaDebitCard = if (newCcStatus) false else item.isPaidViaDebitCard
            )
            repository.updateDebit(updated)
            queueCloudAfterLocal { user -> LocalFirstCloudSync.queueExpense(app, user, updated) }
        }
    }

    fun toggleDebitPaid(item: DebitItem) {
        launchSafe {
            val paid = !item.isPaid
            dao.setDebitPaidStatus(item.id, paid)
            val updated = dao.getDebitById(item.id) ?: item.copy(isPaid = paid)
            queueCloudAfterLocal { user -> LocalFirstCloudSync.queueExpense(app, user, updated) }
        }
    }

    private fun getOrCreateIncomeSources(existing: SalaryRecord?): MutableList<IncomeSource> {
        return if (existing != null && !existing.incomeSourcesJson.isNullOrBlank() && existing.incomeSourcesJson != "[]") {
            FinMoneyRepository.parseIncomeSources(existing.incomeSourcesJson).toMutableList()
        } else if (existing != null && (existing.baseSalary > 0 || existing.additionalIncome > 0)) {
            val list = mutableListOf<IncomeSource>()
            if (existing.baseSalary > 0) {
                list.add(IncomeSource("1", "Primary Salary", "Employer Transfer", existing.baseSalary, "SALARY", true))
            }
            if (existing.additionalIncome > 0) {
                list.add(IncomeSource("2", "Secondary / Extra", "Additional Earnings", existing.additionalIncome, "FREELANCE", true))
            }
            list
        } else {
            mutableListOf()
        }
    }

    private suspend fun saveUpdatedIncomeSources(
        existing: SalaryRecord?,
        sources: List<IncomeSource>,
        month: Int,
        year: Int,
        overrideBaseSalary: Double? = null
    ) {
        val activeUid = getActiveUserId()
        val newJson = FinMoneyRepository.encodeIncomeSources(sources)
        val salaryItem = sources.find { it.category == "SALARY" || it.id == "1" }
        val newBase = overrideBaseSalary ?: salaryItem?.amount ?: 0.0
        val newAdditional = sources.filter { it.category != "SALARY" && it.id != "1" }.sumOf { it.amount }

        val updatedRecord = if (existing != null) {
            existing.copy(
                userId = activeUid,
                baseSalary = newBase,
                salaryAmount = newBase,
                additionalIncome = newAdditional,
                incomeSourcesJson = newJson,
                updatedAt = System.currentTimeMillis()
            )
        } else {
            SalaryRecord(
                userId = activeUid,
                month = month,
                year = year,
                monthYear = "$year-${if (month < 10) "0$month" else month}",
                baseSalary = newBase,
                salaryAmount = newBase,
                additionalIncome = newAdditional,
                incomeSourcesJson = newJson,
                updatedAt = System.currentTimeMillis()
            )
        }
        repository.insertOrUpdateSalary(updatedRecord)
        queueCloudAfterLocal { user ->
            LocalFirstCloudSync.queueSalary(app, user, updatedRecord)
            sources.forEach { source ->
                LocalFirstCloudSync.queueIncome(app, user, source, month, year)
            }
        }
    }

    fun addIncomeCredit(
        title: String,
        amount: Double,
        category: String = "OTHER",
        dateString: String? = null,
        month: Int? = null,
        year: Int? = null,
        isRecurring: Boolean = false,
        isReceived: Boolean = true,
        instrumentTag: String? = null
    ) {
        val parsedTimestamp = if (!dateString.isNullOrBlank()) {
            try {
                java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault()).parse(dateString)?.time
            } catch (e: Exception) {
                null
            }
        } else null

        val timestamp = parsedTimestamp ?: System.currentTimeMillis()
        val m = month ?: _currentMonth.value
        val y = year ?: _currentYear.value

        launchSafe {
            val activeUid = getActiveUserId()
            val existing = dao.getSalaryRecordDirect(m, y, activeUid)
                ?: dao.getSalaryRecordDirect(m, y, "")
                ?: dao.getSalaryRecordDirect(m, y, "user_default")
            val currentSources = getOrCreateIncomeSources(existing)
            val resolvedIncomeCategory = com.example.learning.AdaptiveLearningEngine.inferLearnedIncomeCategory(
                title = title,
                currentCategory = category
            )
            val newSource = IncomeSource(
                id = java.util.UUID.randomUUID().toString(),
                title = title,
                name = title,
                amount = amount,
                category = resolvedIncomeCategory,
                isReceived = isReceived,
                isRecurring = isRecurring,
                receivedDateTimestamp = timestamp,
                instrumentTag = instrumentTag.orEmpty()
            )
            currentSources.add(newSource)
            saveUpdatedIncomeSources(existing, currentSources, m, y)
            notifyUser(if (isReceived) "✓ Income credit saved as Received." else "✓ Income credit saved as Pending.")
        }
    }

    fun updateIncomeSource(
        id: String,
        newTitle: String,
        newAmount: Double,
        newCategory: String = "OTHER",
        dateString: String? = null,
        month: Int? = null,
        year: Int? = null,
        isRecurring: Boolean? = null,
        isReceived: Boolean? = null,
        instrumentTag: String? = null
    ) {
        val parsedTimestamp = if (!dateString.isNullOrBlank()) {
            try {
                java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault()).parse(dateString)?.time
            } catch (e: Exception) {
                null
            }
        } else null

        val timestamp = parsedTimestamp ?: System.currentTimeMillis()
        val m = month ?: _currentMonth.value
        val y = year ?: _currentYear.value

        launchSafe {
            val activeUid = getActiveUserId()
            var targetMonth = m
            var targetYear = y
            var existing = dao.getSalaryRecordDirect(m, y, activeUid)
                ?: dao.getSalaryRecordDirect(m, y, "")
                ?: dao.getSalaryRecordDirect(m, y, "user_default")

            var currentSources = getOrCreateIncomeSources(existing)
            var index = currentSources.indexOfFirst {
                it.id == id || (id.endsWith("_1") && it.id == "1") || (id.endsWith("_2") && it.id == "2")
            }

            // If not found in current month, scan all records
            if (index == -1) {
                val allSalaries = dao.getAllSalaryRecordsDirect(activeUid)
                    .ifEmpty { dao.getAllSalaryRecordsDirect("") }
                    .ifEmpty { dao.getAllSalaryRecordsDirect("user_default") }
                for (sal in allSalaries) {
                    val sources = getOrCreateIncomeSources(sal)
                    val foundIdx = sources.indexOfFirst {
                        it.id == id || (id.endsWith("_1") && it.id == "1") || (id.endsWith("_2") && it.id == "2")
                    }
                    if (foundIdx != -1) {
                        existing = sal
                        currentSources = sources
                        index = foundIdx
                        targetMonth = sal.month
                        targetYear = sal.year
                        break
                    }
                }
            }

            if (index != -1) {
                val old = currentSources[index]
                val updatedReceived = isReceived ?: old.isReceived
                val existingBankToken = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.extractBankTxToken(old.instrumentTag.orEmpty())
                val updatedInstrumentTag = when {
                    instrumentTag == null -> old.instrumentTag
                    existingBankToken != null &&
                        com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.extractBankTxToken(instrumentTag) == null ->
                        listOf(instrumentTag.trim(), "bankTx:$existingBankToken").filter { it.isNotBlank() }.joinToString(" ")
                    else -> instrumentTag
                }
                val updatedSource = old.copy(
                    title = newTitle,
                    name = newTitle,
                    amount = newAmount,
                    category = newCategory,
                    isRecurring = isRecurring ?: old.isRecurring,
                    isReceived = updatedReceived,
                    receivedDateTimestamp = timestamp,
                    instrumentTag = updatedInstrumentTag
                )
                currentSources[index] = updatedSource
                saveUpdatedIncomeSources(existing, currentSources, targetMonth, targetYear)
                if (!instrumentTag.isNullOrBlank() && instrumentTag != old.instrumentTag) {
                    val parsed = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.parseInstrumentTag(instrumentTag)
                    if (parsed != null) {
                        val tok = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.extractBankTxToken(old.id)
                            ?: existingBankToken
                        if (tok != null) {
                            val linked = dao.getRecentBankTransactionsDirect(500, activeUid).firstOrNull {
                                it.id.toString().equals(tok, true) || it.cloudId.equals(tok, true)
                            }
                            if (linked != null) {
                                val newClass = when (parsed.type) {
                                    com.example.ui.analytics.TransactionInstrumentType.BANK_ACCOUNT -> "Bank"
                                    com.example.ui.analytics.TransactionInstrumentType.CREDIT_CARD -> "Credit Card"
                                    com.example.ui.analytics.TransactionInstrumentType.DEBIT_CARD -> "Debit Card"
                                    com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER -> "Peer Transfer"
                                }
                                dao.updateBankTransaction(
                                    linked.copy(
                                        classification = newClass,
                                        bankName = if (parsed.type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER &&
                                            !com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.isKnownBankIssuer(linked.bankName)
                                        ) "P2P Transfer" else parsed.name.ifBlank { linked.bankName },
                                        accountNumberLast4 = if (parsed.type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) linked.accountNumberLast4 else parsed.last4,
                                        category = if (parsed.type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER) DebitCategory.PEER_TRANSFER.name else linked.category,
                                        merchant = if (parsed.type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER && parsed.name.isNotBlank()) parsed.name else linked.merchant,
                                        originalText = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine
                                            .upsertInstrumentTagInNotes(linked.originalText, parsed.type, parsed.name, parsed.last4)
                                    )
                                )
                            }
                        }
                    }
                }
                com.example.learning.AdaptiveLearningEngine.learnFromIncomeModification(
                    title = newTitle,
                    oldTitle = old.title,
                    category = newCategory
                )
                notifyUser(if (updatedReceived) "✓ Income updated (Received)." else "✓ Income updated (Pending Inflow).")
            } else if (id.startsWith("bankTx:")) {
                val txId = id.removePrefix("bankTx:").toLongOrNull()
                val linked = if (txId != null) dao.getBankTransactionById(txId) else null
                if (linked != null) {
                    val parsed = instrumentTag?.let {
                        com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.parseInstrumentTag(it)
                    }
                    val newClass = when (parsed?.type) {
                        com.example.ui.analytics.TransactionInstrumentType.BANK_ACCOUNT -> "Bank"
                        com.example.ui.analytics.TransactionInstrumentType.CREDIT_CARD -> "Credit Card"
                        com.example.ui.analytics.TransactionInstrumentType.DEBIT_CARD -> "Debit Card"
                        com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER -> "Peer Transfer"
                        null -> linked.classification
                    }
                    val updatedText = if (parsed != null) {
                        com.example.ui.analytics.AnalyticsAccountIntelligenceEngine
                            .upsertInstrumentTagInNotes(linked.originalText, parsed.type, parsed.name, parsed.last4)
                    } else linked.originalText
                    dao.updateBankTransaction(
                        linked.copy(
                            merchant = newTitle.ifBlank { linked.merchant },
                            amount = newAmount,
                            category = newCategory.ifBlank { linked.category },
                            timestamp = parsedTimestamp ?: linked.timestamp,
                            classification = newClass,
                            bankName = when {
                                parsed == null -> linked.bankName
                                parsed.type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER &&
                                    !com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.isKnownBankIssuer(linked.bankName) -> "P2P Transfer"
                                else -> parsed.name.ifBlank { linked.bankName }
                            },
                            accountNumberLast4 = when {
                                parsed == null -> linked.accountNumberLast4
                                parsed.type == com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER -> linked.accountNumberLast4
                                else -> parsed.last4
                            },
                            originalText = updatedText
                        )
                    )
                    notifyUser("✓ Transaction updated.")
                }
            }
        }
    }

    fun toggleIncomeRecurring(
        id: String,
        month: Int? = null,
        year: Int? = null
    ) {
        val m = month ?: _currentMonth.value
        val y = year ?: _currentYear.value

        launchSafe {
            val activeUid = getActiveUserId()
            var targetMonth = m
            var targetYear = y
            var existing = dao.getSalaryRecordDirect(m, y, activeUid)
                ?: dao.getSalaryRecordDirect(m, y, "")
                ?: dao.getSalaryRecordDirect(m, y, "user_default")

            var currentSources = getOrCreateIncomeSources(existing)
            var index = currentSources.indexOfFirst {
                it.id == id || (id.endsWith("_1") && it.id == "1") || (id.endsWith("_2") && it.id == "2")
            }

            if (index == -1) {
                val allSalaries = dao.getAllSalaryRecordsDirect(activeUid)
                    .ifEmpty { dao.getAllSalaryRecordsDirect("") }
                    .ifEmpty { dao.getAllSalaryRecordsDirect("user_default") }
                for (sal in allSalaries) {
                    val sources = getOrCreateIncomeSources(sal)
                    val foundIdx = sources.indexOfFirst {
                        it.id == id || (id.endsWith("_1") && it.id == "1") || (id.endsWith("_2") && it.id == "2")
                    }
                    if (foundIdx != -1) {
                        existing = sal
                        currentSources = sources
                        index = foundIdx
                        targetMonth = sal.month
                        targetYear = sal.year
                        break
                    }
                }
            }

            if (index != -1) {
                val old = currentSources[index]
                currentSources[index] = old.copy(isRecurring = !old.isRecurring)
                saveUpdatedIncomeSources(existing, currentSources, targetMonth, targetYear)
            }
        }
    }

    fun toggleIncomeReceived(
        id: String,
        month: Int? = null,
        year: Int? = null
    ) {
        val m = month ?: _currentMonth.value
        val y = year ?: _currentYear.value

        launchSafe {
            val activeUid = getActiveUserId()
            var targetMonth = m
            var targetYear = y
            var existing = dao.getSalaryRecordDirect(m, y, activeUid)

            var currentSources = getOrCreateIncomeSources(existing)
            var index = currentSources.indexOfFirst {
                it.id == id || (id.endsWith("_1") && it.id == "1") || (id.endsWith("_2") && it.id == "2")
            }

            // If not found in the current month, scan all salary records
            if (index == -1) {
                val allSalaries = dao.getAllSalaryRecordsDirect(activeUid)
                for (sal in allSalaries) {
                    val sources = getOrCreateIncomeSources(sal)
                    val foundIdx = sources.indexOfFirst {
                        it.id == id || (id.endsWith("_1") && it.id == "1") || (id.endsWith("_2") && it.id == "2")
                    }
                    if (foundIdx != -1) {
                        existing = sal
                        currentSources = sources
                        index = foundIdx
                        targetMonth = sal.month
                        targetYear = sal.year
                        break
                    }
                }
            }

            if (index != -1) {
                val old = currentSources[index]
                val newStatus = !old.isReceived
                currentSources[index] = old.copy(
                    isReceived = newStatus,
                    receivedDateTimestamp = if (newStatus && (old.receivedDateTimestamp == null || old.receivedDateTimestamp == 0L)) {
                        System.currentTimeMillis()
                    } else old.receivedDateTimestamp
                )
                saveUpdatedIncomeSources(existing, currentSources, targetMonth, targetYear)
                notifyUser(if (newStatus) "✓ Income credit marked as Received" else "Income credit marked as Pending Inflow")
            } else {
                notifyUser("Unable to find income credit entry to update.")
            }
        }
    }

    fun deleteIncomeSource(
        id: String,
        month: Int? = null,
        year: Int? = null
    ) {
        val m = month ?: _currentMonth.value
        val y = year ?: _currentYear.value

        launchSafe {
            val activeUid = getActiveUserId()
            val existing = dao.getSalaryRecordDirect(m, y, activeUid)
            val currentSources = getOrCreateIncomeSources(existing)
            val removed = currentSources.removeAll { it.id == id }
            if (removed) {
                saveUpdatedIncomeSources(existing, currentSources, m, y)
                notifyUser("✓ Income entry deleted.")
            }
        }
    }

    fun updateBaseSalary(
        newAmount: Double,
        month: Int? = null,
        year: Int? = null
    ) {
        val m = month ?: _currentMonth.value
        val y = year ?: _currentYear.value

        launchSafe {
            val activeUid = getActiveUserId()
            val existing = dao.getSalaryRecordDirect(m, y, activeUid)
            val currentSources = getOrCreateIncomeSources(existing)

            val salaryIndex = currentSources.indexOfFirst { it.id == "1" || it.category == "SALARY" }
            if (salaryIndex != -1) {
                currentSources[salaryIndex] = currentSources[salaryIndex].copy(
                    amount = newAmount,
                    title = "Primary Salary",
                    name = "Primary Salary"
                )
            } else {
                currentSources.add(
                    0,
                    IncomeSource(
                        id = "1",
                        title = "Primary Salary",
                        name = "Primary Salary",
                        amount = newAmount,
                        category = "SALARY",
                        isReceived = true,
                        receivedDateTimestamp = System.currentTimeMillis()
                    )
                )
            }

            saveUpdatedIncomeSources(existing, currentSources, m, y, overrideBaseSalary = newAmount)
        }
    }

    fun addLoan(
        personName: String,
        amount: Double,
        type: String,
        notes: String = ""
    ) {
        submitLoanForApproval(
            personName = personName,
            phone = "",
            amount = amount,
            type = type,
            notes = notes,
            interestPercent = 0.0,
            startDate = System.currentTimeMillis(),
            returnDate = null,
            proofPaths = "",
            sendNow = false
        )
    }

    fun submitLoanForApproval(
        personName: String,
        phone: String,
        amount: Double,
        type: String,
        notes: String,
        interestPercent: Double,
        startDate: Long,
        returnDate: Long?,
        proofPaths: String,
        sendNow: Boolean
    ) {
        val loanType = try {
            LoanType.valueOf(type.uppercase())
        } catch (_: Exception) {
            if (type.equals("BORROWED", true) || type.equals("TAKEN", true)) LoanType.BORROWED else LoanType.LENT
        }
        launchSafe {
            val activeUid = getActiveUserId()
            val creatorPhone = currentUserPhone10()
            val cleanCounterpartyPhone = LoanPartyAuth.phone10(phone)
            val validation = validateLoanLifecycleUseCase.validateCreateLoan(
                creatorPhone = creatorPhone,
                counterpartyPhone = cleanCounterpartyPhone,
                amount = amount
            )
            if (validation is ValidationResult.Denied) {
                emitLoanDenied(validation)
                return@launchSafe
            }
            val contactPhone = cleanCounterpartyPhone.ifBlank { phone.trim() }
            val draft = LoanTransaction(
                userId = activeUid,
                creatorPhone = creatorPhone,
                personName = personName.trim(),
                counterpartyName = personName.trim(),
                personContact = contactPhone,
                counterpartyContact = contactPhone,
                totalAmount = amount,
                principalAmount = amount,
                outstandingAmount = amount,
                type = loanType,
                status = LoanApprovalStatus.PENDING_APPROVAL,
                counterpartyApproved = false,
                notes = notes.trim(),
                interestRatePercent = interestPercent,
                startDateTimestamp = startDate,
                dueDateTimestamp = returnDate,
                dueDate = returnDate,
                proofPaths = proofPaths,
                agreementText = "",
                deletePending = false,
                deleteRequestedByPhone = "",
                actionRequestedByPhone = "",
                cloudId = "loan_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(8)}"
            )
            val id = repository.insertLoan(draft)
            val saved = draft.copy(id = id)
            queueCloudAfterLocal { LocalFirstCloudSync.queueLoan(app, it, saved) }
            if (sendNow) {
                inviteCounterparty(
                    loan = saved,
                    action = LoanInviteService.Action.APPROVE_RECORD,
                    allowExternalShareIfUnregistered = true
                )
            } else {
                _loanActionMessage.emit("Record saved as Pending for Approval.")
            }
        }
    }

    fun shareLoanViaExternalApp(loanId: Long) {
        launchSafe {
            val loan = dao.getLoanById(loanId) ?: return@launchSafe
            val myName = dao.getUserProfileDirect()?.name?.trim().orEmpty()
            LoanInviteService.shareLoanViaExternalApp(app, loan, myName)
        }
    }

    fun notifyLoanCounterparty(loanId: Long) {
        launchSafe {
            val loan = dao.getLoanById(loanId) ?: return@launchSafe
            if (loan.status == LoanApprovalStatus.REJECTED) return@launchSafe
            if (loan.status == LoanApprovalStatus.SETTLED && !loan.deletePending) return@launchSafe
            val action = when {
                loan.deletePending -> LoanInviteService.Action.REQUEST_DELETE
                loan.amendmentPending -> LoanInviteService.Action.APPROVE_CHANGE
                loan.status == LoanApprovalStatus.PENDING_SETTLEMENT -> LoanInviteService.Action.CONFIRM_SETTLE
                else -> LoanInviteService.Action.APPROVE_RECORD
            }
            inviteCounterparty(
                loan = loan,
                action = action,
                allowExternalShareIfUnregistered = (action == LoanInviteService.Action.APPROVE_RECORD)
            )
        }
    }

    fun approveLoan(loanId: Long) {
        launchSafe {
            val loan = dao.getLoanById(loanId) ?: return@launchSafe
            val userPhone = currentUserPhone10()
            val check = validateLoanLifecycleUseCase.validateApprovalPermission(
                creatorPhone = loan.creatorPhone,
                counterpartyPhone = LoanPartyAuth.canonicalCounterpartyPhone(loan),
                userPhone = userPhone,
                creatorUserId = loan.userId,
                activeUserId = getActiveUserId(),
                currentStatus = loan.status
            )
            if (check is ValidationResult.Denied) {
                emitLoanDenied(check)
                return@launchSafe
            }
            val agreed = LoanAgreementService.buildAgreement(loan)
            val updated = loan.copy(
                status = LoanApprovalStatus.MUTUAL_APPROVED,
                counterpartyApproved = true,
                outstandingAmount = loan.totalAmount,
                agreementText = agreed,
                updatedAt = System.currentTimeMillis()
            )
            persistLoan(updated)
            dao.markNotificationsReadForLoan(loanId)
            refreshLoanBalance(loanId)
            val latest = dao.getLoanById(loanId) ?: updated
            inviteCounterparty(
                loan = latest,
                action = LoanInviteService.Action.RECORD_APPROVED,
                allowExternalShareIfUnregistered = false
            )
        }
    }

    fun rejectLoan(loanId: Long) {
        launchSafe {
            val loan = dao.getLoanById(loanId) ?: return@launchSafe
            val check = validateLoanLifecycleUseCase.validateRejectPermission(
                creatorPhone = loan.creatorPhone,
                counterpartyPhone = LoanPartyAuth.canonicalCounterpartyPhone(loan),
                userPhone = currentUserPhone10(),
                creatorUserId = loan.userId,
                activeUserId = getActiveUserId(),
                currentStatus = loan.status
            )
            if (check is ValidationResult.Denied) {
                emitLoanDenied(check)
                return@launchSafe
            }
            val declined = loan.copy(
                status = LoanApprovalStatus.REJECTED,
                counterpartyApproved = false,
                outstandingAmount = 0.0,
                updatedAt = System.currentTimeMillis()
            )
            persistLoan(declined)
            dao.markNotificationsReadForLoan(loanId)
            inviteCounterparty(
                loan = declined,
                action = LoanInviteService.Action.RECORD_DECLINED,
                allowExternalShareIfUnregistered = false
            )
        }
    }

    fun requestLoanSettlement(loanId: Long) {
        launchSafe {
            val loan = dao.getLoanById(loanId) ?: return@launchSafe
            val myPhone = currentUserPhone10()
            val check = validateLoanLifecycleUseCase.validateSettlementRequest(
                creatorPhone = loan.creatorPhone,
                userPhone = myPhone,
                creatorUserId = loan.userId,
                activeUserId = getActiveUserId(),
                currentStatus = loan.status,
                amendmentPending = loan.amendmentPending,
                counterpartyPhone = LoanPartyAuth.canonicalCounterpartyPhone(loan)
            )
            if (check is ValidationResult.Denied) {
                emitLoanDenied(check)
                return@launchSafe
            }
            val entries = dao.listLedgerEntries(loanId)
            if (LoanLedgerMath.hasOpenChild(entries)) {
                _loanActionMessage.emit("Approve or decline open partial payments before closing this record.")
                return@launchSafe
            }
            val left = LoanLedgerMath.outstanding(loan.totalAmount, entries).coerceAtLeast(0.0)
            val updated = loan.copy(
                status = LoanApprovalStatus.PENDING_SETTLEMENT,
                outstandingAmount = left,
                actionRequestedByPhone = myPhone,
                updatedAt = System.currentTimeMillis()
            )
            persistLoan(updated)
            val note = if (left > 0.009) {
                "Closure request: close the remaining ₹${"%,.0f".format(left)} and mark this record Closed."
            } else {
                "Closure request: balance is ₹0. Please confirm to mark this record Closed."
            }
            inviteCounterparty(
                loan = dao.getLoanById(loanId) ?: updated,
                action = LoanInviteService.Action.CONFIRM_SETTLE,
                message = note,
                allowExternalShareIfUnregistered = false
            )
        }
    }

    fun confirmLoanSettlement(loanId: Long) {
        launchSafe {
            val loan = dao.getLoanById(loanId) ?: return@launchSafe
            val check = validateLoanLifecycleUseCase.validateSettlementConfirm(
                creatorPhone = loan.creatorPhone,
                counterpartyPhone = LoanPartyAuth.canonicalCounterpartyPhone(loan),
                userPhone = currentUserPhone10(),
                creatorUserId = loan.userId,
                activeUserId = getActiveUserId(),
                currentStatus = loan.status,
                actionRequestedByPhone = loan.actionRequestedByPhone
            )
            if (check is ValidationResult.Denied) {
                emitLoanDenied(check)
                return@launchSafe
            }
            val entries = dao.listLedgerEntries(loanId)
            if (LoanLedgerMath.hasOpenChild(entries)) {
                _loanActionMessage.emit("Approve or decline open partial payments before closing this record.")
                return@launchSafe
            }
            val left = LoanLedgerMath.outstanding(loan.totalAmount, entries)
            if (left > 0.009) {
                val finalEntry = LoanLedgerEntry(
                    loanId = loan.id,
                    userId = loan.userId,
                    proposerPhone = loan.actionRequestedByPhone.ifBlank { loan.creatorPhone },
                    proposerIsCreator = LoanPartyAuth.phonesMatch(
                        loan.actionRequestedByPhone.ifBlank { loan.creatorPhone },
                        loan.creatorPhone
                    ),
                    kind = LoanLedgerKind.CLEARING,
                    amount = left,
                    notes = "Final balance closed by mutual confirmation",
                    status = LoanApprovalStatus.MUTUAL_APPROVED,
                    agreementText = "Both parties agreed to close the remaining ₹${"%,.2f".format(left)}.",
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis()
                )
                val entryId = dao.insertLedgerEntry(finalEntry)
                dao.getLedgerEntry(entryId)?.let { saved ->
                    queueCloudAfterLocal { user -> LocalFirstCloudSync.queueLedgerEntry(app, user, saved) }
                }
            }
            val closed = (dao.getLoanById(loanId) ?: loan).copy(
                status = LoanApprovalStatus.SETTLED,
                counterpartyApproved = true,
                outstandingAmount = 0.0,
                actionRequestedByPhone = "",
                updatedAt = System.currentTimeMillis()
            )
            persistLoan(closed)
            dao.markNotificationsReadForLoan(loanId)
            refreshLoanBalance(loanId)
            val latest = dao.getLoanById(loanId) ?: closed
            inviteCounterparty(
                loan = latest,
                action = LoanInviteService.Action.RECORD_CLOSED,
                allowExternalShareIfUnregistered = false
            )
        }
    }

    fun declineLoanSettlement(loanId: Long) {
        launchSafe {
            val loan = dao.getLoanById(loanId) ?: return@launchSafe
            if (loan.status != LoanApprovalStatus.PENDING_SETTLEMENT) return@launchSafe
            val myPhone = currentUserPhone10()
            if (!LoanPartyAuth.isParticipant(loan, myPhone, getActiveUserId())) return@launchSafe
            val reopened = loan.copy(
                status = LoanApprovalStatus.MUTUAL_APPROVED,
                actionRequestedByPhone = "",
                updatedAt = System.currentTimeMillis()
            )
            persistLoan(reopened)
            dao.markNotificationsReadForLoan(loanId)
            refreshLoanBalance(loanId)
            val latest = dao.getLoanById(loanId) ?: reopened
            val isRequester = loan.actionRequestedByPhone.isNotBlank() &&
                LoanPartyAuth.phonesMatch(loan.actionRequestedByPhone, myPhone)
            if (isRequester) {
                _loanActionMessage.emit("Closure request cancelled.")
            } else {
                inviteCounterparty(
                    loan = latest,
                    action = LoanInviteService.Action.CHANGE_DECLINED,
                    message = "Closure request was declined. The record remains Mutually Agreed.",
                    allowExternalShareIfUnregistered = false
                )
            }
        }
    }

    fun downloadLoanAgreement(loanId: Long) {
        launchSafe {
            val loan = dao.getLoanById(loanId) ?: return@launchSafe
            if (loan.agreementText.isBlank() &&
                loan.status != LoanApprovalStatus.MUTUAL_APPROVED &&
                loan.status != LoanApprovalStatus.SETTLED
            ) {
                _loanActionMessage.emit("Agreement is available only after counterparty approval.")
                return@launchSafe
            }
            LoanAgreementService.shareAgreement(getApplication(), loan)
        }
    }

    fun requestEditApproval(
        loanId: Long,
        newAmount: Double,
        newNotes: String,
        newName: String,
        newPhone: String
    ) {
        launchSafe {
            val loan = dao.getLoanById(loanId) ?: return@launchSafe
            val myPhone = currentUserPhone10()
            if (!LoanPartyAuth.isCreator(loan.creatorPhone, myPhone, loan.userId, getActiveUserId())) {
                _loanActionMessage.emit("Only the creator can edit this record.")
                return@launchSafe
            }
            if (loan.status == LoanApprovalStatus.SETTLED || loan.status == LoanApprovalStatus.PENDING_SETTLEMENT) {
                _loanActionMessage.emit("Closed or closing records cannot be edited.")
                return@launchSafe
            }
            if (loan.status == LoanApprovalStatus.REJECTED) {
                _loanActionMessage.emit("Declined records are end of cycle. Create a new record instead.")
                return@launchSafe
            }
            val mutuallyAgreed = validateLoanLifecycleUseCase.isMutuallyAgreed(loan.status)
            if (mutuallyAgreed) {
                val proposed = loan.copy(
                    proposedAmount = newAmount,
                    proposedNotes = newNotes,
                    proposedPersonName = newName,
                    proposedPersonContact = newPhone,
                    amendmentPending = true,
                    actionRequestedByPhone = myPhone,
                    updatedAt = System.currentTimeMillis()
                )
                persistLoan(proposed)
                inviteCounterparty(
                    loan = proposed,
                    action = LoanInviteService.Action.APPROVE_CHANGE,
                    allowExternalShareIfUnregistered = false
                )
                return@launchSafe
            }
            val cleanPhone = LoanPartyAuth.phone10(newPhone).ifBlank { newPhone.trim() }
            val updated = loan.copy(
                personName = newName.ifBlank { loan.personName },
                counterpartyName = newName.ifBlank { loan.counterpartyName },
                personContact = cleanPhone,
                counterpartyContact = cleanPhone,
                totalAmount = newAmount,
                principalAmount = newAmount,
                outstandingAmount = newAmount,
                notes = newNotes,
                status = LoanApprovalStatus.PENDING_APPROVAL,
                counterpartyApproved = false,
                agreementText = "",
                amendmentPending = false,
                proposedAmount = 0.0,
                proposedNotes = "",
                proposedPersonName = "",
                proposedPersonContact = "",
                actionRequestedByPhone = "",
                updatedAt = System.currentTimeMillis()
            )
            persistLoan(updated)
            refreshLoanBalance(loanId)
            inviteCounterparty(
                loan = updated,
                action = LoanInviteService.Action.APPROVE_RECORD,
                allowExternalShareIfUnregistered = true
            )
        }
    }

    fun approveLoanAmendment(loanId: Long) {
        launchSafe {
            val loan = dao.getLoanById(loanId) ?: return@launchSafe
            val check = validateLoanLifecycleUseCase.validateAmendmentApproval(
                creatorPhone = loan.creatorPhone,
                counterpartyPhone = LoanPartyAuth.canonicalCounterpartyPhone(loan),
                userPhone = currentUserPhone10(),
                creatorUserId = loan.userId,
                activeUserId = getActiveUserId(),
                amendmentPending = loan.amendmentPending,
                actionRequestedByPhone = loan.actionRequestedByPhone
            )
            if (check is ValidationResult.Denied) {
                emitLoanDenied(check)
                return@launchSafe
            }
            val entries = dao.listLedgerEntries(loanId)
            val projected = LoanLedgerMath.outstanding(loan.proposedAmount, entries)
            if (projected < -0.009) {
                _loanActionMessage.emit("Approved repayments are already higher than this new amount.")
                return@launchSafe
            }
            val applied = loan.copy(
                totalAmount = loan.proposedAmount,
                principalAmount = loan.proposedAmount,
                notes = loan.proposedNotes,
                personName = loan.proposedPersonName.ifBlank { loan.personName },
                counterpartyName = loan.proposedPersonName.ifBlank { loan.counterpartyName },
                personContact = loan.proposedPersonContact.ifBlank { loan.personContact },
                counterpartyContact = loan.proposedPersonContact.ifBlank { loan.counterpartyContact },
                proposedAmount = 0.0,
                proposedNotes = "",
                proposedPersonName = "",
                proposedPersonContact = "",
                amendmentPending = false,
                actionRequestedByPhone = "",
                status = LoanApprovalStatus.MUTUAL_APPROVED,
                counterpartyApproved = true,
                updatedAt = System.currentTimeMillis()
            )
            val agreed = applied.copy(agreementText = LoanAgreementService.buildAgreement(applied))
            persistLoan(agreed)
            dao.markNotificationsReadForLoan(loanId)
            refreshLoanBalance(loanId)
            val latest = dao.getLoanById(loanId) ?: agreed
            inviteCounterparty(
                loan = latest,
                action = LoanInviteService.Action.CHANGE_APPROVED,
                allowExternalShareIfUnregistered = false
            )
        }
    }

    fun rejectLoanAmendment(loanId: Long) {
        launchSafe {
            val loan = dao.getLoanById(loanId) ?: return@launchSafe
            if (!loan.amendmentPending) {
                _loanActionMessage.emit("There is no change waiting for approval.")
                return@launchSafe
            }
            val myPhone = currentUserPhone10()
            val isCreator = LoanPartyAuth.isCreator(loan.creatorPhone, myPhone, loan.userId, getActiveUserId())
            val isCounterparty = LoanPartyAuth.isCounterparty(loan, myPhone, getActiveUserId())
            if (!isCreator && !isCounterparty) {
                _loanActionMessage.emit("Only the creator or counterparty can cancel this change.")
                return@launchSafe
            }
            val updated = loan.copy(
                proposedAmount = 0.0,
                proposedNotes = "",
                proposedPersonName = "",
                proposedPersonContact = "",
                amendmentPending = false,
                actionRequestedByPhone = "",
                updatedAt = System.currentTimeMillis()
            )
            persistLoan(updated)
            dao.markNotificationsReadForLoan(loanId)
            if (isCreator) {
                _loanActionMessage.emit("Change withdrawn. The agreed amount is unchanged.")
            } else {
                inviteCounterparty(
                    loan = updated,
                    action = LoanInviteService.Action.CHANGE_DECLINED,
                    allowExternalShareIfUnregistered = false
                )
            }
        }
    }

    /**
     * Deletes a Pending (creator-only) or Declined (either party) record after confirmation.
     * For Closed (SETTLED) records, routes to mutual deletion request flow!
     */
    fun requestDeleteApproval(loanId: Long) {
        launchSafe {
            val loan = dao.getLoanById(loanId) ?: return@launchSafe
            if (loan.status == LoanApprovalStatus.SETTLED) {
                requestClosedLoanDeletion(loanId)
                return@launchSafe
            }
            val check = validateLoanLifecycleUseCase.validateDeletePermission(
                creatorPhone = loan.creatorPhone,
                counterpartyPhone = LoanPartyAuth.canonicalCounterpartyPhone(loan),
                userPhone = currentUserPhone10(),
                creatorUserId = loan.userId,
                activeUserId = getActiveUserId(),
                currentStatus = loan.status
            )
            when (check) {
                is ValidationResult.Valid -> {
                    val wasPending = validateLoanLifecycleUseCase.isPendingApproval(loan.status)
                    if (wasPending) {
                        // Notify counterparty's inbox so stale pending invite is removed cleanly
                        LoanInviteService.dispatch(
                            context = app,
                            loan = loan,
                            action = LoanInviteService.Action.RECORD_DELETED,
                            allowExternalShareIfUnregistered = false
                        )
                    }
                    deleteLoan(loanId)
                    _loanActionMessage.emit(
                        if (wasPending) "Pending record deleted." else "Declined record deleted."
                    )
                }
                is ValidationResult.Denied -> _loanActionMessage.emit(check.reason)
            }
        }
    }

    /**
     * Step 1 of Mutual Deletion for Closed (SETTLED) records:
     * Requests deletion and notifies ONLY the opposite party for confirmation.
     */
    fun requestClosedLoanDeletion(loanId: Long) {
        launchSafe {
            val loan = dao.getLoanById(loanId) ?: return@launchSafe
            val myPhone = currentUserPhone10()
            val check = validateLoanLifecycleUseCase.validateRequestClosedDelete(
                loan = loan,
                userPhone = myPhone,
                activeUserId = getActiveUserId()
            )
            if (check is ValidationResult.Denied) {
                emitLoanDenied(check)
                return@launchSafe
            }
            val updated = loan.copy(
                deletePending = true,
                deleteRequestedByPhone = myPhone,
                updatedAt = System.currentTimeMillis()
            )
            persistLoan(updated)
            inviteCounterparty(
                loan = updated,
                action = LoanInviteService.Action.REQUEST_DELETE,
                allowExternalShareIfUnregistered = false
            )
        }
    }

    /**
     * Step 2 of Mutual Deletion for Closed (SETTLED) records:
     * ONLY the opposite party (NOT the requester) can confirm deletion.
     * Deletes locally & in cloud, and notifies the requester so their device deletes it too!
     */
    fun confirmClosedLoanDeletion(loanId: Long) {
        launchSafe {
            val loan = dao.getLoanById(loanId) ?: return@launchSafe
            val myPhone = currentUserPhone10()
            val check = validateLoanLifecycleUseCase.validateConfirmClosedDelete(
                loan = loan,
                userPhone = myPhone,
                activeUserId = getActiveUserId()
            )
            if (check is ValidationResult.Denied) {
                emitLoanDenied(check)
                return@launchSafe
            }
            val msg = LoanInviteService.dispatch(
                context = app,
                loan = loan,
                action = LoanInviteService.Action.CONFIRM_DELETE,
                allowExternalShareIfUnregistered = false
            )
            dao.markNotificationsReadForLoan(loanId)
            deleteLoan(loanId)
            _loanActionMessage.emit(msg)
        }
    }

    /**
     * Opposite party declines a pending mutual deletion request (or requester cancels their own request).
     */
    fun declineClosedLoanDeletion(loanId: Long) {
        launchSafe {
            val loan = dao.getLoanById(loanId) ?: return@launchSafe
            val myPhone = currentUserPhone10()
            val check = validateLoanLifecycleUseCase.validateDeclineOrCancelClosedDelete(
                loan = loan,
                userPhone = myPhone,
                activeUserId = getActiveUserId()
            )
            if (check is ValidationResult.Denied) {
                emitLoanDenied(check)
                return@launchSafe
            }
            val isRequester = loan.deleteRequestedByPhone.isNotBlank() &&
                LoanPartyAuth.phonesMatch(loan.deleteRequestedByPhone, myPhone)
            val updated = loan.copy(
                deletePending = false,
                deleteRequestedByPhone = "",
                updatedAt = System.currentTimeMillis()
            )
            persistLoan(updated)
            dao.markNotificationsReadForLoan(loanId)
            if (isRequester) {
                _loanActionMessage.emit("Deletion request cancelled.")
            } else {
                inviteCounterparty(
                    loan = updated,
                    action = LoanInviteService.Action.DECLINE_DELETE,
                    allowExternalShareIfUnregistered = false
                )
            }
        }
    }

    fun deleteLoan(id: Long) {
        launchSafe {
            val loan = dao.getLoanById(id)
            val activeUid = getActiveUserId()
            if (loan != null) {
                if (loan.cloudId.isNotBlank()) {
                    CloudSyncPreferences.markLoanDeleted(app, activeUid, loan.cloudId)
                }
                CloudSyncPreferences.markLoanDeleted(app, activeUid, "loan_${loan.id}")
                CloudSyncPreferences.markLoanDeleted(app, activeUid, loan.id.toString())

                val entries = dao.listLedgerEntries(id)
                for (entry in entries) {
                    val loanCid = loan.cloudId.ifBlank { "loan_${loan.id}" }
                    val keysToMark = listOf(
                        "loan_${loanCid}_entry_${entry.id}",
                        "loan_${loan.id}_entry_${entry.id}",
                        "loan_${loanCid}_entry_${entry.amount}_${entry.createdAt}",
                        "loan_${loan.id}_entry_${entry.amount}_${entry.createdAt}",
                        "entry_${entry.id}",
                        "loan_entry_${loan.id}_${entry.id}",
                        "loan_entry_${loanCid}_${entry.id}"
                    )
                    keysToMark.forEach { k -> CloudSyncPreferences.markLedgerEntryDeleted(app, activeUid, k) }
                }
            }
            dao.deleteNotificationByRelated(id, 0L)
            dao.deleteLedgerEntriesByLoanId(id)
            repository.deleteLoanById(id)
            if (loan != null) {
                queueCloudAfterLocal { user -> LocalFirstCloudSync.queueLoanDeletion(app, user, loan) }
            }
        }
    }

    fun submitLedgerEntry(loanId: Long, kind: LoanLedgerKind, amount: Double, notes: String, proofPaths: String) {
        launchSafe {
            val loan = dao.getLoanById(loanId) ?: return@launchSafe
            val phone = currentUserPhone10()
            val activeUid = getActiveUserId()
            val entries = dao.listLedgerEntries(loanId)
            val validation = validateLoanLifecycleUseCase.validatePartialPaymentProposal(
                loan = loan,
                existingEntries = entries,
                kind = kind,
                amount = amount,
                userPhone = phone,
                activeUserId = activeUid
            )
            if (validation is ValidationResult.Denied) {
                emitLoanDenied(validation)
                return@launchSafe
            }
            val isCreator = LoanPartyAuth.isCreator(loan, phone, activeUid)
            val entryId = dao.insertLedgerEntry(
                LoanLedgerEntry(
                    loanId = loanId,
                    userId = loan.userId,
                    proposerPhone = phone,
                    proposerIsCreator = isCreator,
                    kind = kind,
                    amount = amount,
                    notes = notes.trim(),
                    proofPaths = proofPaths,
                    status = LoanApprovalStatus.PENDING_APPROVAL
                )
            )
            val savedEntry = dao.getLedgerEntry(entryId)
            if (savedEntry != null) {
                queueCloudAfterLocal { user -> LocalFirstCloudSync.queueLedgerEntry(app, user, savedEntry) }
            }
            inviteCounterparty(
                loan = loan,
                action = LoanInviteService.Action.APPROVE_PAYMENT,
                entry = savedEntry,
                allowExternalShareIfUnregistered = false
            )
        }
    }

    fun approveLedgerEntry(entryId: Long) {
        launchSafe {
            val entry = dao.getLedgerEntry(entryId) ?: return@launchSafe
            val loan = dao.getLoanById(entry.loanId) ?: return@launchSafe
            val myPhone = currentUserPhone10()
            val activeUid = getActiveUserId()
            val check = validateLoanLifecycleUseCase.validatePartialPaymentDecision(
                entry = entry,
                loan = loan,
                userPhone = myPhone,
                activeUserId = activeUid
            )
            if (check is ValidationResult.Denied) {
                emitLoanDenied(check)
                return@launchSafe
            }
            val entries = dao.listLedgerEntries(entry.loanId)
            if (entry.kind == LoanLedgerKind.CLEARING) {
                val after = LoanLedgerMath.outstandingAfter(loan.totalAmount, entries, entry.id, entry.kind, entry.amount)
                if (!LoanLedgerMath.clearingFits(after)) {
                    _loanActionMessage.emit("This repayment exceeds the remaining pending balance.")
                    return@launchSafe
                }
            }
            val agreed = entry.copy(
                status = LoanApprovalStatus.MUTUAL_APPROVED,
                agreementText = LoanAgreementService.entryAgreement(loan, entry),
                updatedAt = System.currentTimeMillis()
            )
            dao.updateLedgerEntry(agreed)
            queueCloudAfterLocal { user -> LocalFirstCloudSync.queueLedgerEntry(app, user, agreed) }
            dao.deleteNotificationByRelated(loan.id, entry.id)

            // Recompute parent pending balance and AUTO-CLOSE when payment return reaches ₹0!
            val updatedEntries = dao.listLedgerEntries(loan.id)
            val newOutstanding = LoanLedgerMath.outstanding(loan.totalAmount, updatedEntries).coerceAtLeast(0.0)
            val newCleared = LoanLedgerMath.cleared(updatedEntries)
            val newAdded = LoanLedgerMath.added(updatedEntries)
            val autoClosed = newOutstanding <= 0.01 &&
                validateLoanLifecycleUseCase.isMutuallyAgreed(loan.status)

            val updatedLoan = loan.copy(
                outstandingAmount = if (autoClosed) 0.0 else newOutstanding,
                paidAmount = newCleared,
                settledAmount = if (autoClosed) (loan.totalAmount + newAdded) else newCleared,
                status = if (autoClosed) LoanApprovalStatus.SETTLED else loan.status,
                updatedAt = System.currentTimeMillis()
            )
            persistLoan(updatedLoan)

            val otherPhone = LoanPartyAuth.oppositePartyPhone(loan, myPhone, activeUid)
            launchSafe(Dispatchers.IO) {
                LoanInviteService.deleteLedgerEntryInboxInvites(app, loan, entry, listOf(myPhone, otherPhone))
            }

            // Notify ONLY the proposer (opposite party) about approval (or auto-closure)!
            inviteCounterparty(
                loan = updatedLoan,
                action = if (autoClosed) LoanInviteService.Action.RECORD_CLOSED else LoanInviteService.Action.PAYMENT_APPROVED,
                entry = agreed,
                allowExternalShareIfUnregistered = false
            )
        }
    }

    fun declineLedgerEntry(entryId: Long) {
        launchSafe {
            val entry = dao.getLedgerEntry(entryId) ?: return@launchSafe
            val loan = dao.getLoanById(entry.loanId) ?: return@launchSafe
            val phone = currentUserPhone10()
            val activeUid = getActiveUserId()
            val isProposer = LoanPartyAuth.isEntryProposer(entry, loan, phone, activeUid)
            if (isProposer) {
                // Proposer withdrawing their own pending entry
                withdrawPendingLedgerEntry(entryId)
                return@launchSafe
            }
            val check = validateLoanLifecycleUseCase.validatePartialPaymentDecision(
                entry = entry,
                loan = loan,
                userPhone = phone,
                activeUserId = activeUid
            )
            if (check is ValidationResult.Denied) {
                emitLoanDenied(check)
                return@launchSafe
            }
            val declined = entry.copy(
                status = LoanApprovalStatus.REJECTED,
                updatedAt = System.currentTimeMillis()
            )
            dao.updateLedgerEntry(declined)
            queueCloudAfterLocal { user -> LocalFirstCloudSync.queueLedgerEntry(app, user, declined) }
            dao.deleteNotificationByRelated(loan.id, entry.id)

            // Notify ONLY the proposer that their partial payment was declined!
            inviteCounterparty(
                loan = loan,
                action = LoanInviteService.Action.PAYMENT_DECLINED,
                entry = declined,
                allowExternalShareIfUnregistered = false
            )
        }
    }

    fun withdrawPendingLedgerEntry(entryId: Long) {
        launchSafe {
            val entry = dao.getLedgerEntry(entryId) ?: return@launchSafe
            val loan = dao.getLoanById(entry.loanId) ?: return@launchSafe
            val myPhone = currentUserPhone10()
            val activeUid = getActiveUserId()
            if (!LoanPartyAuth.isEntryProposer(entry, loan, myPhone, activeUid)) {
                _loanActionMessage.emit("Only the person who added this pending payment can withdraw it.")
                return@launchSafe
            }
            if (!LoanLedgerMath.isPending(entry.status)) {
                _loanActionMessage.emit("Only pending payments can be withdrawn.")
                return@launchSafe
            }
            val otherPhone = LoanPartyAuth.oppositePartyPhone(loan, myPhone, activeUid)
            dao.deleteLedgerEntry(entryId)
            val loanCid = loan.cloudId.ifBlank { "loan_${loan.id}" }
            listOf(
                "loan_${loanCid}_entry_${entry.id}",
                "loan_${loan.id}_entry_${entry.id}",
                "loan_${loanCid}_entry_${entry.amount}_${entry.createdAt}",
                "loan_${loan.id}_entry_${entry.amount}_${entry.createdAt}",
                "entry_${entry.id}",
                "loan_entry_${loan.id}_${entry.id}",
                "loan_entry_${loanCid}_${entry.id}"
            ).forEach { k -> CloudSyncPreferences.markLedgerEntryDeleted(app, activeUid, k) }

            queueCloudAfterLocal { user -> LocalFirstCloudSync.queueLedgerEntryDeletion(app, user, entry) }
            launchSafe(Dispatchers.IO) {
                LoanInviteService.deleteLedgerEntryInboxInvites(app, loan, entry, listOf(myPhone, otherPhone))
                LoanInviteService.dispatch(
                    context = app,
                    loan = loan,
                    action = LoanInviteService.Action.RECORD_DELETED,
                    entry = entry,
                    allowExternalShareIfUnregistered = false
                )
            }
            dao.deleteNotificationByRelated(loan.id, entry.id)
            _loanActionMessage.emit("Pending payment withdrawn.")
        }
    }

    fun editLedgerEntry(entryId: Long, newAmount: Double, newNotes: String, newProofs: String?) {
        launchSafe {
            val entry = dao.getLedgerEntry(entryId) ?: return@launchSafe
            val loan = dao.getLoanById(entry.loanId) ?: return@launchSafe
            val phone = currentUserPhone10()
            if (!LoanPartyAuth.isEntryProposer(entry, loan, phone, getActiveUserId())) {
                _loanActionMessage.emit("Only the person who added this payment can edit it.")
                return@launchSafe
            }
            if (newAmount <= 0.0) {
                _loanActionMessage.emit("Enter an amount greater than zero.")
                return@launchSafe
            }
            if (loan.status == LoanApprovalStatus.SETTLED || loan.status == LoanApprovalStatus.PENDING_SETTLEMENT) {
                _loanActionMessage.emit("This record is closed or closing, so payments cannot be edited.")
                return@launchSafe
            }
            val entries = dao.listLedgerEntries(entry.loanId)
            if (LoanLedgerMath.countsTowardBalance(entry.status)) {
                val after = LoanLedgerMath.outstandingAfter(loan.totalAmount, entries, entry.id, entry.kind, newAmount)
                if (entry.kind == LoanLedgerKind.CLEARING && !LoanLedgerMath.clearingFits(after)) {
                    _loanActionMessage.emit("That amount would clear more than the remaining balance.")
                    return@launchSafe
                }
                val amended = entry.copy(
                    proposedAmount = newAmount,
                    proposedNotes = newNotes,
                    proposedProofPaths = newProofs ?: entry.proofPaths,
                    amendmentPending = true,
                    updatedAt = System.currentTimeMillis()
                )
                dao.updateLedgerEntry(amended)
                inviteCounterparty(
                    loan = loan,
                    action = LoanInviteService.Action.APPROVE_PAYMENT,
                    entry = amended,
                    message = "A payment change from ₹${"%,.0f".format(entry.amount)} to ₹${"%,.0f".format(newAmount)} is waiting for your approval.",
                    allowExternalShareIfUnregistered = false
                )
            } else if (LoanLedgerMath.isPending(entry.status)) {
                if (entry.kind == LoanLedgerKind.CLEARING) {
                    val left = (LoanLedgerMath.outstanding(loan.totalAmount, entries) - LoanLedgerMath.reservedClearing(entries, entry.id)).coerceAtLeast(0.0)
                    if (newAmount - left > 0.009) {
                        _loanActionMessage.emit("That amount would clear more than the remaining balance.")
                        return@launchSafe
                    }
                }
                val updated = entry.copy(
                    amount = newAmount,
                    notes = newNotes,
                    proofPaths = newProofs ?: entry.proofPaths,
                    updatedAt = System.currentTimeMillis()
                )
                dao.updateLedgerEntry(updated)
                inviteCounterparty(
                    loan = loan,
                    action = LoanInviteService.Action.APPROVE_PAYMENT,
                    entry = updated,
                    allowExternalShareIfUnregistered = false
                )
            } else {
                _loanActionMessage.emit("This payment cannot be edited.")
            }
        }
    }

    fun approveLedgerAmendment(entryId: Long) {
        launchSafe {
            val entry = dao.getLedgerEntry(entryId) ?: return@launchSafe
            val loan = dao.getLoanById(entry.loanId) ?: return@launchSafe
            if (!entry.amendmentPending) {
                _loanActionMessage.emit("There is no change waiting on this payment.")
                return@launchSafe
            }
            if (!canCounterpartyActOnEntry(loan, entry)) {
                _loanActionMessage.emit("Only the other party can approve this change.")
                return@launchSafe
            }
            val entries = dao.listLedgerEntries(entry.loanId)
            if (entry.kind == LoanLedgerKind.CLEARING) {
                val after = LoanLedgerMath.outstandingAfter(loan.totalAmount, entries, entry.id, entry.kind, entry.proposedAmount)
                if (!LoanLedgerMath.clearingFits(after)) {
                    _loanActionMessage.emit("That change would clear more than the remaining balance.")
                    return@launchSafe
                }
            }
            val applied = entry.copy(
                amount = entry.proposedAmount,
                notes = entry.proposedNotes,
                proofPaths = entry.proposedProofPaths.ifBlank { entry.proofPaths },
                proposedAmount = 0.0,
                proposedNotes = "",
                proposedProofPaths = "",
                amendmentPending = false,
                updatedAt = System.currentTimeMillis()
            )
            val agreed = applied.copy(agreementText = LoanAgreementService.entryAgreement(loan, applied))
            dao.updateLedgerEntry(agreed)
            refreshLoanBalance(loan.id)
            val latest = dao.getLoanById(loan.id) ?: loan
            inviteCounterparty(
                loan = latest,
                action = if (latest.status == LoanApprovalStatus.SETTLED) LoanInviteService.Action.RECORD_CLOSED else LoanInviteService.Action.PAYMENT_APPROVED,
                entry = agreed,
                allowExternalShareIfUnregistered = false
            )
        }
    }

    fun declineLedgerAmendment(entryId: Long) {
        launchSafe {
            val entry = dao.getLedgerEntry(entryId) ?: return@launchSafe
            val loan = dao.getLoanById(entry.loanId) ?: return@launchSafe
            if (!entry.amendmentPending) return@launchSafe
            val phone = currentUserPhone10()
            if (!LoanPartyAuth.isEntryProposer(entry, loan, phone, getActiveUserId()) && !canCounterpartyActOnEntry(loan, entry)) {
                _loanActionMessage.emit("Only the two people on this record can cancel this change.")
                return@launchSafe
            }
            dao.updateLedgerEntry(
                entry.copy(
                    proposedAmount = 0.0,
                    proposedNotes = "",
                    proposedProofPaths = "",
                    amendmentPending = false,
                    updatedAt = System.currentTimeMillis()
                )
            )
            _loanActionMessage.emit("Change cancelled. The previous payment amount stays.")
        }
    }

    fun deleteLedgerEntry(entryId: Long) {
        launchSafe {
            val entry = dao.getLedgerEntry(entryId) ?: return@launchSafe
            val loan = dao.getLoanById(entry.loanId) ?: return@launchSafe
            val myPhone = currentUserPhone10()
            val activeUid = getActiveUserId()
            val isProposer = LoanPartyAuth.isEntryProposer(entry, loan, myPhone, activeUid)
            val isParticipant = LoanPartyAuth.isParticipant(loan, myPhone, activeUid)

            val allowed = when {
                entry.status == LoanApprovalStatus.REJECTED -> isParticipant
                LoanLedgerMath.isPending(entry.status) -> isProposer
                else -> false
            }
            if (!allowed) {
                _loanActionMessage.emit(
                    if (LoanLedgerMath.countsTowardBalance(entry.status)) {
                        "Approved payment entries cannot be deleted individually."
                    } else {
                        "Only the person who added this pending payment can delete it."
                    }
                )
                return@launchSafe
            }

            if (LoanLedgerMath.isPending(entry.status) && isProposer) {
                withdrawPendingLedgerEntry(entryId)
                return@launchSafe
            }

            dao.deleteLedgerEntry(entryId)
            val loanCid = loan.cloudId.ifBlank { "loan_${loan.id}" }
            listOf(
                "loan_${loanCid}_entry_${entry.id}",
                "loan_${loan.id}_entry_${entry.id}",
                "loan_${loanCid}_entry_${entry.amount}_${entry.createdAt}",
                "loan_${loan.id}_entry_${entry.amount}_${entry.createdAt}",
                "entry_${entry.id}",
                "loan_entry_${loan.id}_${entry.id}",
                "loan_entry_${loanCid}_${entry.id}"
            ).forEach { k -> CloudSyncPreferences.markLedgerEntryDeleted(app, activeUid, k) }

            try {
                dao.deleteCloudSyncOutboxEntry(activeUid, "loan_ledger", "loan_entry_${loan.id}_${entry.id}")
                dao.deleteCloudSyncOutboxEntry(activeUid, "loan_ledger", "loan_entry_${loanCid}_${entry.id}")
            } catch (_: Exception) {}

            queueCloudAfterLocal { user -> LocalFirstCloudSync.queueLedgerEntryDeletion(app, user, entry) }
            val otherPhone = LoanPartyAuth.oppositePartyPhone(loan, myPhone, activeUid)
            launchSafe(Dispatchers.IO) {
                LoanInviteService.deleteLedgerEntryInboxInvites(app, loan, entry, listOf(myPhone, otherPhone))
            }
            dao.deleteNotificationByRelated(loan.id, entry.id)
            refreshLoanBalance(loan.id)
            _loanActionMessage.emit("Declined payment entry deleted.")
        }
    }

    private suspend fun canCounterpartyActOnEntry(loan: LoanTransaction, entry: LoanLedgerEntry): Boolean {
        val phone = currentUserPhone10()
        val activeUid = getActiveUserId()
        if (!LoanPartyAuth.isParticipant(loan, phone, activeUid)) return false
        return !LoanPartyAuth.isEntryProposer(entry, loan, phone, activeUid)
    }

    private suspend fun refreshLoanBalance(loanId: Long) {
        val loan = dao.getLoanById(loanId) ?: return
        val entries = dao.listLedgerEntries(loanId)
        val closed = loan.status == LoanApprovalStatus.SETTLED || loan.status == LoanApprovalStatus.REJECTED
        val computedOutstanding = LoanLedgerMath.outstanding(loan.totalAmount, entries).coerceAtLeast(0.0)
        val cleared = LoanLedgerMath.cleared(entries)
        val added = LoanLedgerMath.added(entries)
        val shouldAutoClose = !closed &&
            validateLoanLifecycleUseCase.isMutuallyAgreed(loan.status) &&
            computedOutstanding <= 0.01
        val finalStatus = if (shouldAutoClose) LoanApprovalStatus.SETTLED else loan.status
        val finalOutstanding = if (closed || shouldAutoClose) 0.0 else computedOutstanding
        persistLoan(
            loan.copy(
                status = finalStatus,
                outstandingAmount = finalOutstanding,
                paidAmount = cleared,
                settledAmount = if (finalStatus == LoanApprovalStatus.SETTLED) loan.totalAmount + added else cleared,
                updatedAt = System.currentTimeMillis()
            )
        )
        queueCloudAfterLocal { user ->
            entries.forEach { LocalFirstCloudSync.queueLedgerEntry(app, user, it) }
        }
    }

    fun saveUserProfile(
        name: String = "You",
        email: String = "",
        phoneNumber: String = "",
        profilePicUri: String? = null,
        isOtpVerified: Boolean = false,
        isEmailVerified: Boolean = false,
        monthlyBudget: Double? = null,
        currencySymbol: String? = null
    ) {
        launchSafe {
            val cleanPhone = phoneNumber.filter { it.isDigit() }.takeLast(10)
            val cleanEmail = email.trim().lowercase()
            val existing = dao.getUserProfileDirect()
            val fbUid = try {
                Firebase.auth.currentUser?.uid
            } catch (_: Throwable) {
                null
            }
            val bindUid = fbUid ?: existing?.userId

            if (cleanPhone.isNotBlank() || cleanEmail.isNotBlank()) {
                val phase = if (isOtpVerified && isEmailVerified) BindPhase.COMMIT_PAIR else BindPhase.PRE_EMAIL_BIND
                val bindCheck = identityBinding.assertCanBind(cleanPhone, cleanEmail, phase, bindUid)
                if (bindCheck.isFailure) {
                    Log.w("FinMoneyViewModel", "Profile save blocked: ${bindCheck.exceptionOrNull()?.message}")
                    return@launchSafe
                }
                if (phase == BindPhase.COMMIT_PAIR) {
                    val commit = identityBinding.commitVerifiedPair(
                        phone = cleanPhone,
                        email = cleanEmail,
                        phoneVerified = isOtpVerified,
                        emailVerified = isEmailVerified,
                        uid = bindUid
                    )
                    if (commit.isFailure) {
                        Log.w("FinMoneyViewModel", "Profile registry commit failed: ${commit.exceptionOrNull()?.message}")
                        return@launchSafe
                    }
                }
            }

            val activeUid = bindUid ?: "user_${cleanPhone.ifBlank { cleanEmail.replace("@", "_").replace(".", "_") }}"
            val cleanExistingName = if (existing?.name != null && existing.name != "Signed Out" && existing.name.isNotBlank()) existing.name else "FinMoney Member"
            val finalName = if (name.isNotBlank() && name != "Signed Out") name else cleanExistingName
            val finalEmail = cleanEmail.ifBlank { existing?.email ?: "" }
            val finalPhone = cleanPhone.ifBlank { existing?.phoneNumber ?: "" }
            val finalBudget = monthlyBudget ?: (existing?.monthlyBudget ?: 0.0)
            val finalCurrency = currencySymbol ?: (existing?.currencySymbol ?: "₹")
            val finalPic = profilePicUri ?: existing?.profilePicUri ?: existing?.profileImageUri

            dao.insertOrUpdateUserProfile(
                UserProfile(
                    userId = activeUid,
                    name = finalName,
                    email = finalEmail,
                    phoneNumber = finalPhone,
                    profilePicUri = finalPic,
                    isOtpVerified = isOtpVerified,
                    isEmailVerified = isEmailVerified,
                    isCurrentActive = true,
                    monthlyBudget = finalBudget,
                    currencySymbol = finalCurrency,
                    profileImageUri = finalPic,
                    lastLoginAt = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun validateIdentifierOwnership(
        phone: String,
        email: String,
        phase: BindPhase = BindPhase.PRE_PHONE_OTP
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val uid = try {
                Firebase.auth.currentUser?.uid
            } catch (_: Throwable) {
                null
            } ?: dao.getUserProfileDirect()?.userId
            identityBinding.assertCanBind(phone, email, phase, uid)
        } catch (e: Exception) {
            Log.e("FinMoneyViewModel", "validateIdentifierOwnership failed", e)
            Result.failure(e)
        }
    }

    suspend fun sendLoginPhoneOtp(activity: Activity, phone: String, forceResend: Boolean = false): Result<FinMoneyAuthService.PhoneOtpDispatchResult> {
        return FinMoneyAuthService.sendPhoneOtp(activity, phone, forceResend)
    }

    suspend fun confirmLoginPhoneOtp(verificationId: String, otpCode: String, phone: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val cleanPhone = phone.filter { it.isDigit() }.takeLast(10)
            val verified = FinMoneyAuthService.verifyPhoneOtpCode(verificationId, otpCode, cleanPhone)
            if (verified.isFailure) {
                return@withContext Result.failure(
                    verified.exceptionOrNull() ?: IllegalStateException("Invalid OTP code. Please check SMS and try again.")
                )
            }
            val firebaseUser = verified.getOrNull()
            // Reserve phone ownership best-effort with short timeout; only hard-fail on real conflict.
            val reserveOutcome = withTimeoutOrNull(8_000L) {
                identityBinding.reservePhoneAfterOtp(cleanPhone)
            }
            if (reserveOutcome != null && reserveOutcome.isFailure) {
                val err = reserveOutcome.exceptionOrNull()
                if (err is com.example.identity.UserIdentityConflictException &&
                    err.code != com.example.identity.UserIdentityConflictException.Code.OFFLINE_REGISTRY_REQUIRED
                ) {
                    return@withContext Result.failure(err)
                }
                Log.w("FinMoneyViewModel", "Phone registry reserve deferred after OTP: ${err?.message}")
            }

            commitVerifiedPhoneProfileLocally(cleanPhone, firebaseUser)
            syncVerificationStatusFromFirebaseAsync(force = true)
            Result.success(Unit)
        }

    suspend fun linkGoogleIdToken(idToken: String): Result<Unit> {
        return FinMoneyAuthService.linkGoogleIdToken(idToken).map { }
    }

    suspend fun bindEmailAndSendVerification(email: String): Result<Unit> {
        return FinMoneyAuthService.updateEmailAndSendVerification(email)
    }

    suspend fun refreshEmailVerificationStatus(): Result<Boolean> {
        return FinMoneyAuthService.reloadEmailVerified()
    }

    suspend fun reservePhoneAfterVerification(phone: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val cleanPhone = phone.filter { it.isDigit() }.takeLast(10)
            val reserveOutcome = withTimeoutOrNull(8_000L) {
                identityBinding.reservePhoneAfterOtp(cleanPhone)
            }
            if (reserveOutcome != null && reserveOutcome.isFailure) {
                val err = reserveOutcome.exceptionOrNull()
                if (err is com.example.identity.UserIdentityConflictException &&
                    err.code != com.example.identity.UserIdentityConflictException.Code.OFFLINE_REGISTRY_REQUIRED
                ) {
                    return@withContext Result.failure(err)
                }
                Log.w("FinMoneyViewModel", "Phone registry reserve deferred: ${err?.message}")
            }
            val firebaseUser = runCatching { Firebase.auth.currentUser }.getOrNull()
            commitVerifiedPhoneProfileLocally(cleanPhone, firebaseUser)
            syncVerificationStatusFromFirebaseAsync(force = true)
            Result.success(Unit)
        }

    private suspend fun commitVerifiedPhoneProfileLocally(
        cleanPhone: String,
        firebaseUser: com.google.firebase.auth.FirebaseUser?
    ) {
        val activeLocal = dao.getUserProfileDirect()
        val resolvedUid = firebaseUser?.uid
            ?.takeIf { it.isNotBlank() }
            ?: activeLocal?.userId?.takeIf { it.isNotBlank() && it != "user_default" }
            ?: "user_$cleanPhone"
        val existingByUid = dao.getUserById(resolvedUid)
        val mergedEmail = firebaseUser?.email?.trim()?.lowercase().orEmpty()
            .ifBlank { existingByUid?.email ?: "" }
            .ifBlank { activeLocal?.takeIf { it.userId == resolvedUid }?.email ?: "" }
        val mergedName = existingByUid?.name?.takeIf { it.isNotBlank() && it != "Signed Out" }
            ?: firebaseUser?.displayName?.takeIf { it.isNotBlank() }
            ?: activeLocal?.takeIf { it.userId == resolvedUid }?.name?.takeIf { it.isNotBlank() && it != "Signed Out" }
            ?: "FinMoney Member"
        val profile = UserProfile(
            userId = resolvedUid,
            name = mergedName,
            email = mergedEmail,
            phoneNumber = cleanPhone.ifBlank { existingByUid?.phoneNumber ?: "" },
            profilePicUri = firebaseUser?.photoUrl?.toString() ?: existingByUid?.profilePicUri,
            profileImageUri = firebaseUser?.photoUrl?.toString() ?: existingByUid?.profileImageUri,
            isOtpVerified = true,
            isEmailVerified = FinMoneyAuthService.isEmailVerifiedOnFirebase(firebaseUser) ||
                (existingByUid?.isEmailVerified == true && mergedEmail.isNotBlank()),
            isCurrentActive = true,
            monthlyBudget = existingByUid?.monthlyBudget ?: 0.0,
            currencySymbol = existingByUid?.currencySymbol ?: "₹",
            lastLoginAt = System.currentTimeMillis()
        )
        dao.switchActiveUserProfile(profile)
    }

    suspend fun forceVerifyPhoneNumber(phone: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanPhone = phone.filter { it.isDigit() }.takeLast(10)
        if (cleanPhone.length != 10) {
            return@withContext Result.failure(IllegalArgumentException("Please enter a valid 10-digit mobile number."))
        }
        try {
            withTimeoutOrNull(6_000L) { identityBinding.reservePhoneAfterOtp(cleanPhone) }
        } catch (_: Exception) {}
        val current = dao.getUserProfileDirect()
        val updated = current?.copy(phoneNumber = cleanPhone, isOtpVerified = true)
            ?: UserProfile(
                userId = getActiveUserId(),
                name = "FinMoney Member",
                email = "",
                phoneNumber = cleanPhone,
                isOtpVerified = true,
                isEmailVerified = false,
                isCurrentActive = true
            )
        dao.switchActiveUserProfile(updated)
        syncVerificationStatusFromFirebaseAsync(force = true)
        Result.success(Unit)
    }

    /**
     * Reload Firebase user and mirror phone/email verification flags into Room (source of truth for gating).
     */
    suspend fun syncVerificationStatusFromFirebase(runCloudSync: Boolean = true): Result<UserProfile?> = withContext(Dispatchers.IO) {
        try {
            val user = try {
                Firebase.auth.currentUser
            } catch (_: Throwable) {
                null
            }
            if (user == null) {
                return@withContext Result.success(dao.getUserProfileDirect())
            }
            try {
                withTimeoutOrNull(8_000L) { user.reload().await() }
            } catch (e: Exception) {
                Log.w("FinMoneyViewModel", "Firebase user reload skipped: ${e.message}")
            }
            val refreshed = Firebase.auth.currentUser ?: user
            val existing = dao.getUserById(refreshed.uid)
            val phone10 = FinMoneyAuthService.phoneDigitsFromFirebase(refreshed).ifBlank { existing?.phoneNumber ?: "" }
            val phoneVerified = FinMoneyAuthService.isPhoneLinkedOnFirebase(refreshed) || (existing?.isOtpVerified == true && phone10.isNotBlank())
            val finalEmail = refreshed.email?.trim()?.lowercase().orEmpty()
                .ifBlank { existing?.email ?: "" }
            val emailVerified = FinMoneyAuthService.isEmailVerifiedOnFirebase(refreshed) || (existing?.isEmailVerified == true && finalEmail.isNotBlank())
            val profile = UserProfile(
                userId = refreshed.uid,
                name = existing?.name?.takeIf { it.isNotBlank() && it != "Signed Out" }
                    ?: refreshed.displayName?.takeIf { it.isNotBlank() }
                    ?: "FinMoney Member",
                email = finalEmail,
                phoneNumber = phone10,
                profilePicUri = refreshed.photoUrl?.toString() ?: existing?.profilePicUri,
                profileImageUri = refreshed.photoUrl?.toString() ?: existing?.profileImageUri,
                isOtpVerified = phoneVerified,
                isEmailVerified = emailVerified,
                isCurrentActive = true,
                monthlyBudget = existing?.monthlyBudget ?: 0.0,
                currencySymbol = existing?.currencySymbol ?: "₹",
                lastLoginAt = System.currentTimeMillis()
            )
            dao.switchActiveUserProfile(profile)
            val hasOtherAuthenticatedProfile = dao.getAllUserProfiles().any {
                it.userId.isNotBlank() && it.userId != "user_default" && it.userId != refreshed.uid
            }
            if (!hasOtherAuthenticatedProfile) {
                UserLocalDataScoping.assignOrphanedRowsToUser(dao, refreshed.uid)
            }
            if (runCloudSync) {
                val cloudCtx = CloudUserContextResolver.fromProfile(profile, refreshed.uid)
                val profileCloud = withTimeoutOrNull(8_000L) {
                    userCloudRepository.upsertUserProfileSnapshot(cloudCtx, profile)
                }
                if (profileCloud == null || profileCloud.isFailure) {
                    CloudSyncOutboxManager.enqueue(
                        dao = dao,
                        cloudUser = cloudCtx,
                        subcollection = "account",
                        documentId = "profile",
                        data = mapOf(
                            "name" to profile.name,
                            "email" to cloudCtx.email,
                            "phone" to cloudCtx.phone10,
                            "phoneVerified" to profile.isOtpVerified,
                            "emailVerified" to profile.isEmailVerified,
                            "currencySymbol" to profile.currencySymbol,
                            "monthlyBudget" to profile.monthlyBudget
                        ),
                        legacyCollections = emptyList(),
                        error = profileCloud?.exceptionOrNull()?.message ?: "Profile snapshot timed out"
                    )
                }
                try {
                    val showOverlay = isLocalLedgerEmpty(refreshed.uid)
                    val report = withTimeoutOrNull(45_000L) {
                        performCloudAccountSync(cloudCtx, showFullscreenOverlay = showOverlay)
                    }
                    if (report == null) {
                        _cloudSyncUi.update {
                            it.copy(isRunning = false, showFullscreenOverlay = false)
                        }
                    } else {
                        val restored = report.restore.totalRestored()
                        if (restored > 0 && !showOverlay) {
                            notifyUser("Restored $restored item(s) from your cloud backup.")
                        }
                    }
                } catch (e: Exception) {
                    Log.w("FinMoneyViewModel", "Account cloud restore skipped: ${e.message}")
                    _cloudSyncUi.update {
                        it.copy(isRunning = false, showFullscreenOverlay = false)
                    }
                }
                try {
                    withTimeoutOrNull(10_000L) { LoanInviteService.pullInbox(app) }
                } catch (e: Exception) {
                    Log.w("FinMoneyViewModel", "Loan inbox pull skipped: ${e.message}")
                }
            }
            Result.success(profile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun syncVerificationStatusFromFirebaseAsync(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastAsyncSyncAtMs.get() < 5_000L) return
        if (!authSyncInFlight.compareAndSet(false, true)) return
        lastAsyncSyncAtMs.set(now)
        launchSafe(Dispatchers.IO) {
            try {
                syncVerificationStatusFromFirebase(runCloudSync = true)
                withTimeoutOrNull(15_000L) { flushPendingCloudSync() }
                refreshCloudSyncMeta()
            } finally {
                authSyncInFlight.set(false)
            }
        }
    }

    suspend fun flushPendingCloudSync(): Int = withContext(Dispatchers.IO) {
        CloudSyncOutboxManager.flushPending(app.applicationContext, dao)
    }

    private suspend fun isLocalLedgerEmpty(userId: String): Boolean {
        if (userId.isBlank()) return false
        return dao.getAllDebitsDirect(userId).isEmpty() &&
            dao.getAllLoansDirect(userId).isEmpty() &&
            dao.getAllSalaryRecordsDirect(userId).isEmpty() &&
            dao.getBankTransactionsDirect(userId).isEmpty()
    }

    fun refreshCloudSyncMeta() {
        launchSafe(Dispatchers.IO) {
            val user = CloudUserContextResolver.resolve(dao)
            val pending = if (user.userId.isNotBlank()) {
                dao.getCloudSyncOutboxForUser(user.userId).size
            } else {
                0
            }
            val lastAt = CloudSyncPreferences.lastSuccessfulSyncAt(app.applicationContext, user.userId)
            _cloudSyncUi.update {
                it.copy(pendingOutbox = pending, lastSuccessAtMillis = lastAt)
            }
        }
    }

    /**
     * Full pull + push pipeline with optional full-screen progress (reinstall / empty device).
     */
    suspend fun performCloudAccountSync(
        cloudCtx: CloudUserContext,
        showFullscreenOverlay: Boolean
    ): UserCloudBackupOrchestrator.Report = cloudSyncMutex.withLock {
        withContext(Dispatchers.IO) {
            if (!cloudCtx.canSyncToCloud) {
                return@withContext UserCloudBackupOrchestrator.Report(
                    restore = com.example.cloud.CloudAccountRestore.Result(),
                    outboxFlushed = 0,
                    pendingOutboxRemaining = 0,
                    completedAt = 0L
                )
            }
            _cloudSyncUi.update {
                it.copy(
                    isRunning = true,
                    showFullscreenOverlay = showFullscreenOverlay,
                    stage = CloudSyncStage.CONNECTING,
                    statusLine = "Connecting to secure cloud…",
                    errorMessage = null
                )
            }
            try {
                val report = UserCloudBackupOrchestrator.runFullAccountSync(
                    context = app.applicationContext,
                    dao = dao,
                    cloud = userCloudRepository,
                    user = cloudCtx,
                    onProgress = { progress ->
                        _cloudSyncUi.update { state ->
                            state.copy(stage = progress.stage, statusLine = progress.message)
                        }
                    }
                )
                _cloudSyncUi.update {
                    it.copy(
                        stage = CloudSyncStage.SUCCESS,
                        statusLine = if (report.restore.totalRestored() > 0) {
                            "Restored ${report.restore.totalRestored()} item(s) from backup"
                        } else {
                            "Your data is up to date"
                        },
                        restoredCount = report.restore.totalRestored(),
                        pendingOutbox = report.pendingOutboxRemaining,
                        lastSuccessAtMillis = CloudSyncPreferences.lastSuccessfulSyncAt(
                            app.applicationContext,
                            cloudCtx.userId
                        ).takeIf { ts -> ts > 0 } ?: report.completedAt
                    )
                }
                if (showFullscreenOverlay) {
                    delay(900)
                }
                _cloudSyncUi.update {
                    it.copy(isRunning = false, showFullscreenOverlay = false)
                }
                report
            } catch (e: Exception) {
                _cloudSyncUi.update {
                    it.copy(
                        stage = CloudSyncStage.ERROR,
                        statusLine = "Cloud sync failed",
                        errorMessage = e.message ?: "Please check your connection and try again.",
                        isRunning = false,
                        showFullscreenOverlay = false
                    )
                }
                throw e
            }
        }
    }

    /** Manual "Cloud sync" from Profile — always runs full upload + download. */
    suspend fun runCloudBackupSync(): UserCloudBackupOrchestrator.Report = withContext(Dispatchers.IO) {
        val user = CloudUserContextResolver.resolve(dao)
        performCloudAccountSync(user, showFullscreenOverlay = false).also { report ->
            val msg = when {
                report.pendingOutboxRemaining > 0 ->
                    "Sync in progress — ${report.pendingOutboxRemaining} item(s) will retry when online."
                report.restore.totalRestored() > 0 ->
                    "Downloaded ${report.restore.totalRestored()} item(s) and synced to cloud."
                else -> "Cloud backup is up to date."
            }
            notifyUser(msg)
        }
    }

    fun runCloudBackupSyncAsync() {
        launchSafe(Dispatchers.IO) {
            runCloudBackupSync()
            refreshCloudSyncMeta()
        }
    }

    fun flushPendingCloudSyncAsync() {
        launchSafe(Dispatchers.IO) {
            flushPendingCloudSync()
        }
    }

    private suspend fun persistExpense(item: DebitItem): Long {
        val activeUid = getActiveUserId()
        val prepared = item.copy(
            userId = item.userId.ifBlank { activeUid },
            cloudId = item.cloudId.ifBlank { java.util.UUID.randomUUID().toString() },
            monthYear = item.monthYear.ifBlank { "%04d-%02d".format(item.year, item.month) }
        )
        val ready = try {
            com.example.learning.AdaptiveLearningEngine.applyLearnedCategoryToNewDebit(dao, prepared)
        } catch (_: Exception) {
            prepared
        }
        val id = repository.insertDebit(ready)
        val saved = ready.copy(id = id)
        queueCloudAfterLocal { user -> LocalFirstCloudSync.queueExpense(app, user, saved) }
        return id
    }

    private fun queueCloudAfterLocal(block: suspend (com.example.cloud.CloudUserContext) -> Unit) {
        launchSafe(Dispatchers.IO) {
            try {
                val user = CloudUserContextResolver.resolve(dao)
                block(user)
            } catch (e: Exception) {
                Log.w("FinMoneyViewModel", "Cloud queue skipped: ${e.message}")
            }
        }
    }

    private suspend fun persistLoan(loan: LoanTransaction) {
        repository.updateLoan(loan)
        queueCloudAfterLocal { LocalFirstCloudSync.queueLoan(app, it, loan) }
    }

    private var loanInboxListener: com.google.firebase.firestore.ListenerRegistration? = null
    private var loanInboxListeningPhone: String = ""

    private suspend fun inviteCounterparty(
        loan: LoanTransaction,
        action: LoanInviteService.Action,
        entry: LoanLedgerEntry? = null,
        message: String? = null,
        allowExternalShareIfUnregistered: Boolean = (action == LoanInviteService.Action.APPROVE_RECORD)
    ) {
        val result = LoanInviteService.dispatch(
            context = app,
            loan = loan,
            action = action,
            entry = entry,
            messageOverride = message,
            allowExternalShareIfUnregistered = allowExternalShareIfUnregistered
        )
        _loanActionMessage.emit(result)
    }

    fun markNotificationRead(notificationId: Long) {
        launchSafe {
            dao.markNotificationRead(notificationId)
        }
    }

    fun markLoanNotificationRead(notificationId: Long) = markNotificationRead(notificationId)

    fun markAllNotificationsRead() {
        launchSafe {
            dao.markAllNotificationsRead(getActiveUserId())
        }
    }

    fun pullLoanInboxAsync() {
        launchSafe(Dispatchers.IO) {
            try {
                LoanInviteService.pullInbox(app)
                attachLoanInboxListenerIfReady()
            } catch (e: Exception) {
                Log.w("FinMoneyViewModel", "Loan inbox pull skipped: ${e.message}")
            }
        }
    }

    private suspend fun attachLoanInboxListenerIfReady() {
        val phone = currentUserPhone10()
        if (phone.length != 10) return
        if (phone == loanInboxListeningPhone && loanInboxListener != null) return
        try {
            loanInboxListener?.remove()
            loanInboxListeningPhone = phone
            loanInboxListener = userCloudRepository.observePhoneInbox(phone) {
                launchSafe(Dispatchers.IO) {
                    try {
                        LoanInviteService.pullInbox(app)
                    } catch (e: Exception) {
                        Log.w("FinMoneyViewModel", "Live inbox pull failed: ${e.message}")
                    }
                }
            }
        } catch (e: Throwable) {
            Log.w("FinMoneyViewModel", "Unable to start live loan inbox listener: ${e.message}")
        }
    }

    suspend fun registerOrAuthenticateUser(
        name: String,
        email: String,
        phone: String,
        profilePicUri: String? = null,
        isOtpVerified: Boolean = false,
        isEmailVerified: Boolean = false
    ): Result<UserProfile> = withContext(Dispatchers.IO) {
        try {
            val cleanPhone = phone.filter { it.isDigit() }.takeLast(10)
            val cleanEmail = email.trim().lowercase()

            val existingByPhone = if (cleanPhone.isNotBlank()) dao.getUserByPhone(cleanPhone) else null
            val existingByEmail = if (cleanEmail.isNotBlank()) dao.getUserByEmail(cleanEmail) else null

            val fbUser = try { com.google.firebase.Firebase.auth.currentUser } catch (_: Throwable) { null }
            val provisionalUid = fbUser?.uid
                ?: existingByPhone?.userId
                ?: existingByEmail?.userId

            val bindPhase = when {
                isOtpVerified && isEmailVerified -> BindPhase.COMMIT_PAIR
                cleanEmail.isNotBlank() -> BindPhase.PRE_EMAIL_BIND
                else -> BindPhase.PRE_PHONE_OTP
            }
            identityBinding.assertCanBind(cleanPhone, cleanEmail, bindPhase, provisionalUid).getOrElse {
                return@withContext Result.failure(it)
            }
            if (bindPhase == BindPhase.COMMIT_PAIR && !provisionalUid.isNullOrBlank()) {
                identityBinding.commitVerifiedPair(
                    phone = cleanPhone,
                    email = cleanEmail,
                    phoneVerified = isOtpVerified,
                    emailVerified = isEmailVerified,
                    uid = provisionalUid
                ).getOrElse { return@withContext Result.failure(it) }
            }

            // Determine unique userId
            val userId = fbUser?.uid?.ifBlank { null }
                ?: existingByPhone?.userId?.ifBlank { null }
                ?: existingByEmail?.userId?.ifBlank { null }
                ?: "user_${cleanPhone.ifBlank { cleanEmail.replace("@", "_").replace(".", "_") }}"

            dao.deactivateAllUserProfiles()

            val finalName = name.ifBlank { fbUser?.displayName ?: existingByPhone?.name ?: existingByEmail?.name ?: "FinMoney Member" }
            val finalEmail = cleanEmail.ifBlank { fbUser?.email ?: existingByPhone?.email ?: "" }
            val finalPhone = cleanPhone.ifBlank { fbUser?.phoneNumber ?: existingByPhone?.phoneNumber ?: "" }
            val pic = profilePicUri ?: fbUser?.photoUrl?.toString() ?: existingByPhone?.profilePicUri ?: existingByEmail?.profilePicUri

            val phoneVerified = isOtpVerified || (fbUser != null && FinMoneyAuthService.isPhoneLinkedOnFirebase(fbUser)) || (existingByPhone?.isOtpVerified == true)
            val emailVerified = isEmailVerified || (fbUser != null && FinMoneyAuthService.isEmailVerifiedOnFirebase(fbUser)) || (existingByEmail?.isEmailVerified == true)

            val newProfile = UserProfile(
                userId = userId,
                name = finalName,
                email = finalEmail,
                phoneNumber = finalPhone,
                profilePicUri = pic,
                isOtpVerified = phoneVerified,
                isEmailVerified = emailVerified,
                isCurrentActive = true,
                lastLoginAt = System.currentTimeMillis()
            )

            dao.insertOrUpdateUserProfile(newProfile)
            Result.success(newProfile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun signOut() {
        launchSafe(Dispatchers.IO) {
            try {
                flushPendingCloudSync()
                dao.deactivateAllUserProfiles()
                try {
                    com.google.firebase.Firebase.auth.signOut()
                } catch (e: Throwable) {
                    Log.w("FinMoneyViewModel", "Firebase sign out notice: ${e.message}")
                }
            } catch (e: Throwable) {
                Log.e("FinMoneyViewModel", "Error signing out", e)
            }
        }
    }

    fun deleteAccountAndSignOut(onResult: (Result<Unit>) -> Unit) {
        launchSafe(Dispatchers.IO) {
            try {
                val activeId = getActiveUserId()
                val firebaseUser = try {
                    com.google.firebase.Firebase.auth.currentUser
                } catch (_: Throwable) {
                    null
                }
                val cloudUid = firebaseUser?.uid?.takeIf { it.isNotBlank() }

                // Delete user-owned Firestore data while Firebase session token is still valid.
                if (cloudUid != null) {
                    userCloudRepository.deleteAllUserCloudData(cloudUid)
                }

                // Clear local user records in Room.
                dao.clearAllDebits(activeId)
                dao.clearAllSalaryRecords(activeId)
                dao.clearAllLoans(activeId)
                dao.clearAllBankTransactions(activeId)
                dao.clearAllLearnedRules(activeId)
                if (activeId.isNotBlank()) {
                    dao.deleteUserProfileById(activeId)
                }
                dao.deactivateAllUserProfiles()

                if (firebaseUser != null) {
                    try {
                        firebaseUser.delete().await()
                    } catch (reauthNeeded: com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException) {
                        com.google.firebase.Firebase.auth.signOut()
                        kotlinx.coroutines.withContext(Dispatchers.Main) {
                            onResult(
                                Result.failure(
                                    IllegalStateException(
                                        "Your cloud and local records were removed. Please sign in once more to confirm deleting your login credentials."
                                    )
                                )
                            )
                        }
                        return@launchSafe
                    }
                    try {
                        com.google.firebase.Firebase.auth.signOut()
                    } catch (_: Throwable) {}
                }

                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    onResult(Result.success(Unit))
                }
            } catch (e: Throwable) {
                Log.e("FinMoneyViewModel", "Error deleting account", e)
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    onResult(Result.failure(e))
                }
            }
        }
    }

    fun markUserLoggedIn(name: String? = null, email: String? = null, phone: String? = null) {
        launchSafe {
            val cleanPhone = phone?.filter { it.isDigit() }?.takeLast(10) ?: ""
            val cleanEmail = email?.trim()?.lowercase() ?: ""
            val cleanName = name?.takeIf { it != "Signed Out" && it.isNotBlank() } ?: "FinMoney Member"

            if (cleanPhone.isBlank() && cleanEmail.isBlank()) return@launchSafe

            val result = registerOrAuthenticateUser(
                name = cleanName,
                email = cleanEmail,
                phone = cleanPhone
            )
            if (result.isFailure) {
                Log.w("FinMoneyViewModel", "Login registration notice: ${result.exceptionOrNull()?.message}")
            }
        }
    }

    fun restoreSampleLedger() {
        launchSafe(Dispatchers.IO) {
            DatabaseHealthGuard.verifyAndRepairDatabase(dao, forceReset = true)
        }
    }

    private val authStateListener = com.google.firebase.auth.FirebaseAuth.AuthStateListener { firebaseAuth ->
        val user = firebaseAuth.currentUser
        launchSafe(Dispatchers.IO) {
            if (user != null) {
                val uid = user.uid
                val fbDisplayName = user.displayName?.takeIf { it.isNotBlank() }
                    ?: user.providerData.firstNotNullOfOrNull { it.displayName?.takeIf { name -> name.isNotBlank() } }
                    ?: user.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
                    ?: "FinMoney Member"
                val fbEmail = user.email?.takeIf { it.isNotBlank() }
                    ?: user.providerData.firstNotNullOfOrNull { it.email?.takeIf { email -> email.isNotBlank() } }
                    ?: ""
                val rawPhone = user.phoneNumber?.takeIf { it.isNotBlank() }
                    ?: user.providerData.firstNotNullOfOrNull { it.phoneNumber?.takeIf { phone -> phone.isNotBlank() } }
                    ?: ""
                val cleanPhone = rawPhone.filter { it.isDigit() }.takeLast(10)
                val fbPhotoUri = user.photoUrl?.toString()
                    ?: user.providerData.firstNotNullOfOrNull { it.photoUrl?.toString() }

                val activeLocal = dao.getUserProfileDirect()

                // If authenticated as a different user, deactivate the old profile and never copy its fields.
                if (activeLocal != null && activeLocal.userId != uid) {
                    Log.i("FinMoneyViewModel", "Switching user session to $uid. Deactivating stale local user profile (${activeLocal.userId}).")
                    dao.deactivateAllUserProfiles()
                }

                val targetExisting = dao.getUserById(uid)

                val finalPhone = if (cleanPhone.isNotBlank()) cleanPhone else (targetExisting?.phoneNumber ?: "")
                val finalEmail = if (fbEmail.isNotBlank()) fbEmail else (targetExisting?.email ?: "")
                val finalName = if (fbDisplayName.isNotBlank() && fbDisplayName != "Signed Out" && fbDisplayName != "FinMoney Member") {
                    fbDisplayName
                } else {
                    targetExisting?.name?.takeIf { it.isNotBlank() && it != "Signed Out" } ?: fbDisplayName
                }

                val updatedProfile = UserProfile(
                    userId = uid,
                    name = finalName,
                    email = finalEmail,
                    phoneNumber = finalPhone,
                    profilePicUri = fbPhotoUri ?: targetExisting?.profilePicUri ?: targetExisting?.profileImageUri,
                    profileImageUri = fbPhotoUri ?: targetExisting?.profileImageUri ?: targetExisting?.profilePicUri,
                    isOtpVerified = FinMoneyAuthService.isPhoneLinkedOnFirebase(user),
                    isEmailVerified = FinMoneyAuthService.isEmailVerifiedOnFirebase(user),
                    isCurrentActive = true,
                    monthlyBudget = targetExisting?.monthlyBudget ?: 0.0,
                    currencySymbol = targetExisting?.currencySymbol ?: "₹",
                    lastLoginAt = System.currentTimeMillis()
                )

                dao.insertOrUpdateUserProfile(updatedProfile)
                if (com.example.BuildConfig.DEBUG) {
                    Log.i("FinMoneyViewModel", "FirebaseAuth session listener updated UserProfile: UID=$uid")
                } else {
                    Log.i("FinMoneyViewModel", "FirebaseAuth session listener updated UserProfile.")
                }
            } else {
                Log.i("FinMoneyViewModel", "FirebaseAuth session listener: User signed out.")
            }
        }
    }

    init {
        launchSafe(Dispatchers.IO) {
            DatabaseHealthGuard.verifyAndRepairDatabase(dao, forceReset = false)
            CategoryFallbackResolver.LEGACY_CATEGORY_SQL_MAP.forEach { (legacy, target) ->
                try {
                    dao.migrateLegacyDebitCategory(legacy, target)
                    dao.migrateLegacyBankTxCategory(legacy, target)
                    dao.migrateLegacyLearnedRuleCategory(legacy, target)
                } catch (e: Exception) {
                    Log.w(TAG, "Legacy category migration skipped for $legacy -> $target: ${e.message}")
                }
            }
            checkAndAutoPrefillNewMonth(_currentMonth.value, _currentYear.value)
        }
        launchSafe(Dispatchers.IO) {
            combine(
                com.example.service.ai.OnDeviceGenAiLlmEngine.isForeground,
                bankTransactions,
                _analyticsMonth,
                _analyticsYear
            ) { fg, txs, m, y ->
                val needsPending = txs.any {
                    it.status.equals("PENDING", ignoreCase = true) &&
                        !it.isConfirmed &&
                        !it.isDuplicate &&
                        !it.isIncorrect &&
                        it.id !in autoRefinedPendingTxIds &&
                        com.example.service.gemini.GeminiNotificationClassificationService.needsForegroundAiRefinement(it)
                }
                val needsAccountFix = txs.any {
                    !it.isDuplicate &&
                        !it.isIncorrect &&
                        !it.originalText.contains("[inst:", ignoreCase = true) &&
                        it.id !in autoReconciledAccountTxIds &&
                        com.example.service.gemini.GeminiNotificationClassificationService.needsAccountAiReconciliation(it)
                }
                val needsBalancePrune = "$y-$m" !in prunedBalancePeriods
                fg && (needsPending || needsAccountFix || needsBalancePrune)
            }
                .distinctUntilChanged()
                .collect { shouldRun ->
                    if (shouldRun) {
                        autoRefinePendingOnForegroundOpen()
                    }
                }
        }
        try {
            com.google.firebase.Firebase.auth.addAuthStateListener(authStateListener)
        } catch (e: Throwable) {
            Log.w("FinMoneyViewModel", "Unable to register auth state listener: ${e.message}")
        }
    }

    override fun onCleared() {
        super.onCleared()
        try {
            loanInboxListener?.remove()
            loanInboxListener = null
            com.google.firebase.Firebase.auth.removeAuthStateListener(authStateListener)
        } catch (e: Throwable) {
            Log.w("FinMoneyViewModel", "Error unregistering auth state listener: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "FinMoneyViewModel"

        fun getMonthName(month: Int): String {
            val months = DateFormatSymbols().months
            return if (month in 1..12) months[month - 1] else "Month $month"
        }

        fun parseIncomeSources(json: String): List<IncomeSource> {
            return FinMoneyRepository.parseIncomeSources(json)
        }

        fun parseBankBalances(json: String): List<BankBalanceItem> {
            return FinMoneyRepository.parseBankBalances(json)
        }
    }
}
