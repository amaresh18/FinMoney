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

    val repository: FinMoneyRepository = FinMoneyRepository(AppDatabase.getDatabase(app).finMoneyDao())
    private val dao = AppDatabase.getDatabase(app).finMoneyDao()
    private val identityBinding = UserIdentityBindingEngine(app.applicationContext, dao)
    private val userCloudRepository = UserCloudDataRepository()
    private val groqApiClient = GroqApiClient(app)
    private val cloudSyncMutex = Mutex()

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
            val json = FinMoneyRepository.encodeBankBalances(bankBalances)
            val adj = manualAdjustment.toString().toDoubleOrNull() ?: 0.0
            dao.insertOrUpdateReconciliation(
                MonthlyReconciliation(
                    userId = activeUid,
                    month = month,
                    year = year,
                    bankBalancesJson = json,
                    manualAdjustment = adj,
                    adjustmentNote = adjustmentNote,
                    notes = if (isReconciled) "RECONCILED" else "PENDING"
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

    fun clearAllBankTransactions() {
        launchSafe {
            dao.clearAllBankTransactions(getActiveUserId())
        }
    }

    fun scanDeviceSms(context: Context) {}
    fun parseAndProcessCustomAlert(text: String, title: String = "", context: Context? = null) {
        val targetContext = context ?: app
        launchSafe {
            val parseResult = TransactionParser.parse(
                rawText = text,
                senderOrTitle = title,
                sourcePackage = "com.example.custom.alert"
            )
            if (parseResult.isFinancialNotification && (parseResult.amount ?: 0.0) > 0.0) {
                BankSyncManager.processNotification(
                    context = targetContext,
                    title = title.ifBlank { "Bank Alert" },
                    text = text,
                    packageName = "com.example.custom.alert",
                    timestamp = parseResult.timestamp
                )
                notifyUser("Processed transaction: ₹${parseResult.amount} (${parseResult.merchantName.ifBlank { parseResult.bankName }})")
            } else {
                notifyUser("Non-financial alert ignored: ${parseResult.debugReason ?: "Non-financial content"}")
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

    val pendingBankTransactions: StateFlow<List<BankTransactionRecord>> = bankTransactions.map { list ->
        val pending = list.filter { tx ->
            !tx.isConfirmed &&
                tx.status.equals("PENDING", ignoreCase = true) &&
                !tx.isDuplicate &&
                !tx.isIncorrect &&
                com.example.service.TransactionParser.determineNonFinancialReason(tx.originalText, tx.bankName) == null
        }
        val audit = EntryIntegrityEngine.auditPendingTransactions(pending)
        pending.filter { tx -> audit[tx.id]?.isDuplicate != true && audit[tx.id]?.isIncorrect != true }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun approveAllPendingTransactions() {
        launchSafe {
            val pending = dao.getPendingBankTransactionsDirect(getActiveUserId())
            val audit = EntryIntegrityEngine.auditPendingTransactions(pending)
            val toApprove = pending.filter { tx -> audit[tx.id]?.isDuplicate != true }
            var ok = 0
            toApprove.forEach { tx ->
                val msg = BankSyncManager.approveTransactionAndCreateExpense(
                    context = app,
                    txId = tx.id,
                    customCategory = tx.category
                )
                if (!msg.contains("not found", ignoreCase = true)) ok++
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

    fun approvePendingTransaction(id: Long, category: String = "GENERAL") {
        launchSafe {
            val msg = BankSyncManager.approveTransactionAndCreateExpense(
                context = app,
                txId = id,
                customCategory = category
            )
            notifyUser(msg)
        }
    }

    fun approvePendingTransaction(tx: BankTransactionRecord) {
        approvePendingTransaction(tx.id, tx.category)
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
                com.example.learning.AdaptiveLearningEngine.learnFromPendingEditSync(
                    dao = dao,
                    originalTx = tx.copy(userId = tx.userId.ifBlank { activeUid }),
                    newCategory = newCategory,
                    newTitle = newTitle
                )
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

    fun confirmSettleDuePaymentMatch() {
        val prompt = _duePaymentMatchPrompt.value ?: return
        launchSafe {
            val resultMsg = com.example.learning.DuePaymentMatchEngine.executeSettleAndApprove(
                context = app,
                dao = dao,
                prompt = prompt,
                userId = getActiveUserId()
            )
            _duePaymentMatchPrompt.value = null
            notifyUser(resultMsg)
        }
    }

    fun checkAndPromptDuePaymentMatch(tx: BankTransactionRecord) {
        launchSafe {
            val prompt = com.example.learning.DuePaymentMatchEngine.findMatchingDueItem(
                dao = dao,
                tx = tx,
                userId = getActiveUserId()
            )
            if (prompt != null) {
                _duePaymentMatchPrompt.value = prompt
            } else {
                approvePendingTransaction(tx)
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
                            newDebitsToInsert.add(
                                template.copy(
                                    id = 0L,
                                    userId = activeUid,
                                    cloudId = "",
                                    month = targetMonth,
                                    year = targetYear,
                                    monthYear = "$targetYear-${if (targetMonth < 10) "0$targetMonth" else "$targetMonth"}",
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
                                receivedDateTimestamp = System.currentTimeMillis()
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
                                receivedDateTimestamp = System.currentTimeMillis()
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
                    com.example.learning.AdaptiveLearningEngine.learnFromDebitEdit(
                        context = app,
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
        isReceived: Boolean = true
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
            val newSource = IncomeSource(
                id = java.util.UUID.randomUUID().toString(),
                title = title,
                name = title,
                amount = amount,
                category = category,
                isReceived = isReceived,
                isRecurring = isRecurring,
                receivedDateTimestamp = timestamp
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
        isReceived: Boolean? = null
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
                currentSources[index] = old.copy(
                    title = newTitle,
                    name = newTitle,
                    amount = newAmount,
                    category = newCategory,
                    isRecurring = isRecurring ?: old.isRecurring,
                    isReceived = updatedReceived,
                    receivedDateTimestamp = timestamp
                )
                saveUpdatedIncomeSources(existing, currentSources, targetMonth, targetYear)
                notifyUser(if (updatedReceived) "✓ Income updated (Received)." else "✓ Income updated (Pending Inflow).")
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
            val verified = FinMoneyAuthService.verifyPhoneOtpCode(verificationId, otpCode)
            if (verified.isFailure) {
                return@withContext Result.failure(
                    verified.exceptionOrNull() ?: IllegalStateException("Invalid OTP code. Please check SMS and try again.")
                )
            }
            identityBinding.reservePhoneAfterOtp(cleanPhone).getOrElse { return@withContext Result.failure(it) }
            val current = dao.getUserProfileDirect()
            if (current != null) {
                dao.insertOrUpdateUserProfile(current.copy(phoneNumber = cleanPhone, isOtpVerified = true))
            }
            syncVerificationStatusFromFirebase().getOrElse { return@withContext Result.failure(it) }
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
            identityBinding.reservePhoneAfterOtp(cleanPhone).getOrElse { return@withContext Result.failure(it) }
            val current = dao.getUserProfileDirect()
            if (current != null) {
                dao.insertOrUpdateUserProfile(current.copy(phoneNumber = cleanPhone, isOtpVerified = true))
            }
            syncVerificationStatusFromFirebase().getOrElse { return@withContext Result.failure(it) }
            Result.success(Unit)
        }

    suspend fun forceVerifyPhoneNumber(phone: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanPhone = phone.filter { it.isDigit() }.takeLast(10)
        if (cleanPhone.length != 10) {
            return@withContext Result.failure(IllegalArgumentException("Please enter a valid 10-digit mobile number."))
        }
        try {
            identityBinding.reservePhoneAfterOtp(cleanPhone)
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
        dao.insertOrUpdateUserProfile(updated)
        try {
            syncVerificationStatusFromFirebase()
        } catch (_: Exception) {}
        Result.success(Unit)
    }

    /**
     * Reload Firebase user and mirror phone/email verification flags into Room (source of truth for gating).
     */
    suspend fun syncVerificationStatusFromFirebase(): Result<UserProfile?> = withContext(Dispatchers.IO) {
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
                user.reload().await()
            } catch (e: Exception) {
                Log.w("FinMoneyViewModel", "Firebase user reload skipped: ${e.message}")
            }
            val refreshed = Firebase.auth.currentUser ?: user
            val activeLocal = dao.getUserProfileDirect()
            if (activeLocal != null && activeLocal.userId != refreshed.uid) {
                dao.deactivateAllUserProfiles()
            }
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
            dao.insertOrUpdateUserProfile(profile)
            val hasOtherAuthenticatedProfile = dao.getAllUserProfiles().any {
                it.userId.isNotBlank() && it.userId != "user_default" && it.userId != refreshed.uid
            }
            if (!hasOtherAuthenticatedProfile) {
                UserLocalDataScoping.assignOrphanedRowsToUser(dao, refreshed.uid)
            }
            val cloudCtx = CloudUserContextResolver.fromProfile(profile, refreshed.uid)
            val profileCloud = userCloudRepository.upsertUserProfileSnapshot(cloudCtx, profile)
            if (profileCloud.isFailure) {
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
                    error = profileCloud.exceptionOrNull()?.message
                )
            }
            try {
                val cloudCtx = CloudUserContextResolver.fromProfile(profile, refreshed.uid)
                val showOverlay = isLocalLedgerEmpty(refreshed.uid)
                val report = performCloudAccountSync(cloudCtx, showFullscreenOverlay = showOverlay)
                val restored = report.restore.totalRestored()
                if (restored > 0 && !showOverlay) {
                    notifyUser("Restored $restored item(s) from your cloud backup.")
                }
            } catch (e: Exception) {
                Log.w("FinMoneyViewModel", "Account cloud restore skipped: ${e.message}")
            }
            try {
                LoanInviteService.pullInbox(app)
            } catch (e: Exception) {
                Log.w("FinMoneyViewModel", "Loan inbox pull skipped: ${e.message}")
            }
            Result.success(profile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun syncVerificationStatusFromFirebaseAsync() {
        launchSafe(Dispatchers.IO) {
            syncVerificationStatusFromFirebase()
            flushPendingCloudSync()
            refreshCloudSyncMeta()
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
        val ready = item.copy(
            userId = item.userId.ifBlank { activeUid },
            cloudId = item.cloudId.ifBlank { java.util.UUID.randomUUID().toString() },
            monthYear = item.monthYear.ifBlank { "%04d-%02d".format(item.year, item.month) }
        )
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
