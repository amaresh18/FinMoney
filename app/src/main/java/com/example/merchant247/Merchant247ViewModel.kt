package com.example.merchant247

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.model.DebitItem
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.Locale

data class Merchant247UiState(
    val isConfigured: Boolean = false,
    val isBackendProxyMode: Boolean = false,
    val missingConfigHints: List<String> = emptyList(),
    val activeService: Merchant247ServiceType? = null,
    val isLoading: Boolean = false,
    val bannerMessage: String? = null,
    val errorMessage: String? = null,

    // User profile & Smart Prefill context
    val userDefaultMobile: String = "",
    val userDefaultName: String = "",

    // Wallet (kept internally for API health; not exposed as agent jargon on consumer hub)
    val walletBalance: Merchant247WalletBalance? = null,
    val isWalletLoading: Boolean = false,

    // Live Prefetched Bills (ready for 1-click pay)
    val prefetchedBills: List<PrefetchedBillItem> = emptyList(),
    val isPrefetchingBills: Boolean = false,
    val payingBillId: String? = null,

    // Mobile Recharge
    val operators: List<MobileOperator> = emptyList(),
    val selectedOperator: MobileOperator? = null,
    val mobilePlansResult: MobilePlansResult? = null,
    val lastRechargeResult: MobileRechargePaymentResult? = null,

    // Online BBPS
    val bbpsCategories: List<BbpsCategory> = emptyList(),
    val selectedBbpsCategory: BbpsCategory? = null,
    val bbpsBillers: List<BbpsBiller> = emptyList(),
    val bbpsBillersNextCursor: String? = null,
    val isLoadingMoreBbpsBillers: Boolean = false,
    val selectedBbpsBiller: BbpsBiller? = null,
    val bbpsBillerInfo: BbpsBillerInfo? = null,
    val bbpsFetchResult: BbpsBillFetchResult? = null,
    val lastBbpsPaymentResult: BbpsPaymentResult? = null,

    // Express Utility Bill Pay (High Commission BBPS)
    val offlineCategories: List<OfflineBbpsCategory> = emptyList(),
    val selectedOfflineCategory: OfflineBbpsCategory? = null,
    val offlineProviders: List<OfflineBbpsProvider> = emptyList(),
    val selectedOfflineProvider: OfflineBbpsProvider? = null,
    val offlineProviderParams: OfflineBbpsProviderParams? = null,
    val offlineFetchResult: OfflineBbpsBillFetchResult? = null,
    val lastOfflinePaymentResult: OfflineBbpsPaymentResult? = null,

    // CIBIL Report
    val cibilQuote: CibilQuote? = null,
    val lastCibilResult: CibilReportResult? = null,

    // Quick-launch & Saved Biller Prefills
    val pendingBbpsCategoryHint: String? = null,
    val pendingBbpsBillerId: String? = null,
    val prefillMobileNumber: String = "",
    val prefillOperatorHint: String = "",
    val prefillConsumerNumber: String = "",
    val prefillAmountText: String = "",
    val autoFetchOnBillerReady: Boolean = false
)

class Merchant247ViewModel(
    application: Application,
    private val repository: Merchant247Repository,
    private val savedBillerStore: Merchant247SavedBillerPersistence = SharedPrefsMerchant247SavedBillerStore(application)
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(
        Merchant247UiState(
            isConfigured = repository.config.isConfigured,
            isBackendProxyMode = repository.config.isBackendProxyMode,
            missingConfigHints = repository.config.missingConfigHints
        )
    )
    val uiState: StateFlow<Merchant247UiState> = _uiState.asStateFlow()

    val trackedTransactions: StateFlow<List<Merchant247TransactionRecord>> = repository.trackedTransactions
    val savedBillers: StateFlow<List<SavedBillerRecord>> = savedBillerStore.billers

    private var lastPrefetchEpochMs: Long = 0L
    private var lastHistoryFingerprint: Int = 0

    init {
        if (repository.config.isConfigured) {
            prefetchSavedBillsIfEligible(force = false)
            preloadBbpsCategoriesIfNeeded()
        }
    }

    fun preloadBbpsCategoriesIfNeeded() {
        if (!repository.config.isConfigured || _uiState.value.bbpsCategories.isNotEmpty()) return
        viewModelScope.launch {
            when (val res = repository.getBbpsCategories()) {
                is Merchant247Result.Success -> {
                    val sorted = BbpsCatalogOrganizer.sortCategoriesByPopularity(res.data)
                    if (sorted.isNotEmpty()) {
                        _uiState.update { state ->
                            if (state.bbpsCategories.isEmpty()) {
                                state.copy(bbpsCategories = sorted)
                            } else state
                        }
                    }
                }
                is Merchant247Result.Error -> Unit // Silent hub preload
            }
        }
    }

    /**
     * Syncs the logged-in user's mobile/name and historical FinMoney bills/recharges into the
     * Bills & Recharges experience so fields prefill automatically and known bills prefetch live.
     */
    fun syncUserContextAndHistory(
        rawUserMobile: String?,
        rawUserName: String?,
        historicalDebits: List<DebitItem>
    ) {
        val cleanMobile = HistoricalBillerExtractor.normalizeIndianMobile(rawUserMobile)
        val cleanName = HistoricalBillerExtractor.sanitizeConsumerName(rawUserName)

        val currentState = _uiState.value
        val mobileChanged = cleanMobile.isNotBlank() && cleanMobile != currentState.userDefaultMobile
        if (cleanMobile != currentState.userDefaultMobile || cleanName != currentState.userDefaultName) {
            _uiState.update {
                it.copy(
                    userDefaultMobile = cleanMobile.ifBlank { it.userDefaultMobile },
                    userDefaultName = cleanName.ifBlank { it.userDefaultName }
                )
            }
        }

        val effectiveMobile = cleanMobile.ifBlank { _uiState.value.userDefaultMobile }
        val fingerprint = trackedTransactions.value.size * 31 + effectiveMobile.hashCode()
        if (fingerprint != lastHistoryFingerprint) {
            lastHistoryFingerprint = fingerprint
            // Strictly purge any legacy local-ledger/unverified records so Your Billers only reflects real Merchant247/BBPS API data
            savedBillerStore.purgeUnsupported()

            // Discover billers ONLY from real Merchant247 API transactions (never from local FinMoney DebitItem ledger)
            val fromMerchantApiTx = HistoricalBillerExtractor.extractFromTransactions(trackedTransactions.value, effectiveMobile)
            val existingKeys = savedBillers.value.map { "${it.brand.name}::${it.accountNumber}" }.toSet()
            fromMerchantApiTx.forEach { candidate ->
                val key = "${candidate.brand.name}::${candidate.accountNumber}"
                if (!existingKeys.contains(key)) {
                    savedBillerStore.upsert(candidate)
                }
            }
        }

        if (repository.config.isConfigured && (mobileChanged || _uiState.value.prefetchedBills.isEmpty())) {
            prefetchSavedBillsIfEligible(force = mobileChanged)
        }
    }

    /**
     * Silently prefetches live BBPS dues for API-verified billers that have a known billerId + accountNumber
     * and a valid 10-digit customer mobile. Never flashes annoying error banners on hub open.
     */
    fun prefetchSavedBillsIfEligible(force: Boolean = false) {
        if (!repository.config.isConfigured) return
        val now = System.currentTimeMillis()
        if (!force && now - lastPrefetchEpochMs < PREFETCH_TTL_MS && _uiState.value.prefetchedBills.isNotEmpty()) {
            return
        }

        val defaultMobile = _uiState.value.userDefaultMobile
        val candidates = savedBillers.value
            .filter { biller ->
                biller.isFromMerchant247Api &&
                    !biller.brand.isMobileRecharge &&
                    biller.billerId.isNotBlank() &&
                    biller.accountNumber.isNotBlank() &&
                    HistoricalBillerExtractor.normalizeIndianMobile(
                        biller.customerMobile.ifBlank { defaultMobile }
                    ).isNotBlank()
            }
            .take(MAX_CONCURRENT_PREFETCH)

        if (candidates.isEmpty()) return

        lastPrefetchEpochMs = now
        viewModelScope.launch {
            _uiState.update { it.copy(isPrefetchingBills = true) }
            val results = candidates.map { biller ->
                async {
                    val mobile = HistoricalBillerExtractor.normalizeIndianMobile(
                        biller.customerMobile.ifBlank { defaultMobile }
                    )
                    var resolvedParamName = biller.paramName.trim()
                    var resolvedAdhoc = false
                    if (resolvedParamName.isBlank()) {
                        when (val infoRes = repository.getBbpsBillerInfo(biller.billerId)) {
                            is Merchant247Result.Success -> {
                                if (!infoRes.data.isFetchSupported) return@async null
                                resolvedAdhoc = infoRes.data.billerAdhoc
                                resolvedParamName = infoRes.data.inputParams.firstOrNull()?.paramName.orEmpty()
                            }
                            is Merchant247Result.Error -> Unit
                        }
                    }
                    val paramKey = resolvedParamName.ifBlank { "Consumer Number" }
                    when (val res = repository.fetchBbpsBill(biller.billerId, mobile, mapOf(paramKey to biller.accountNumber))) {
                        is Merchant247Result.Success -> {
                            val fetched = res.data
                            val amount = fetched.billAmount ?: 0.0
                            if (amount > 0.0 && fetched.requestId.isNotBlank()) {
                                savedBillerStore.upsert(
                                    biller.copy(
                                        customerName = fetched.customerName.ifBlank { biller.customerName },
                                        paramName = paramKey,
                                        lastAmount = amount,
                                        lastDueDate = fetched.dueDate.ifBlank { biller.lastDueDate },
                                        customerMobile = mobile,
                                        isNew = false,
                                        fromHistory = false,
                                        verifiedFromApi = true
                                    )
                                )
                                PrefetchedBillItem(
                                    billerRecordId = biller.id,
                                    billerId = biller.billerId,
                                    billerName = biller.billerName.ifBlank { biller.nickname },
                                    categoryLabel = biller.categoryLabel,
                                    accountNumber = biller.accountNumber,
                                    paramName = paramKey,
                                    mobileNumber = mobile,
                                    customerName = fetched.customerName,
                                    billAmount = amount,
                                    dueDate = fetched.dueDate,
                                    billNumber = fetched.billNumber,
                                    requestId = fetched.requestId,
                                    brand = biller.brand,
                                    isAdhoc = resolvedAdhoc,
                                    rawBillerResponseJson = fetched.rawBillerResponseJson,
                                    rawAdditionalInfoJson = fetched.rawAdditionalInfoJson
                                )
                            } else null
                        }
                        is Merchant247Result.Error -> null // Graceful silent skip on background prefetch
                    }
                }
            }.awaitAll().filterNotNull()

            _uiState.update {
                it.copy(
                    isPrefetchingBills = false,
                    prefetchedBills = results
                )
            }
        }
    }

    /**
     * Single-click payment for a live prefetched BBPS bill.
     * Enforces BBPS ₹50,000 PAN rule safely by routing high-value bills to the PAN form.
     */
    fun payPrefetchedBillOneClick(bill: PrefetchedBillItem) {
        if (bill.billAmount <= 0.0) {
            _uiState.update { it.copy(errorMessage = "Bill amount must be greater than ₹0.") }
            return
        }
        if (bill.billAmount > Merchant247Validators.BBPS_PAN_THRESHOLD_AMOUNT) {
            _uiState.update {
                it.copy(
                    activeService = Merchant247ServiceType.BBPS,
                    selectedBbpsBiller = BbpsBiller(billerId = bill.billerId, billerName = bill.billerName),
                    bbpsFetchResult = BbpsBillFetchResult(
                        requestId = bill.requestId,
                        billerId = bill.billerId,
                        customerName = bill.customerName,
                        billAmount = bill.billAmount,
                        dueDate = bill.dueDate,
                        billDate = "",
                        billNumber = bill.billNumber,
                        billPeriod = "",
                        rawBillerResponseJson = bill.rawBillerResponseJson,
                        rawAdditionalInfoJson = bill.rawAdditionalInfoJson
                    ),
                    prefillConsumerNumber = bill.accountNumber,
                    prefillMobileNumber = bill.mobileNumber,
                    prefillAmountText = String.format(Locale.US, "%.2f", bill.billAmount),
                    bannerMessage = "PAN is required for bills above ₹50,000. Enter PAN below to complete payment."
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    payingBillId = bill.billerRecordId,
                    errorMessage = null,
                    bannerMessage = null
                )
            }
            when (
                val res = repository.payBbpsBill(
                    billerAdhoc = bill.isAdhoc,
                    billerId = bill.billerId,
                    billerName = bill.billerName,
                    mobileNumber = bill.mobileNumber,
                    requestId = bill.requestId,
                    amount = bill.billAmount,
                    customerPan = null,
                    params = mapOf(bill.paramName to bill.accountNumber),
                    rawBillerResponseJson = bill.rawBillerResponseJson,
                    rawAdditionalInfoJson = bill.rawAdditionalInfoJson
                )
            ) {
                is Merchant247Result.Success -> {
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            payingBillId = null,
                            lastBbpsPaymentResult = res.data,
                            prefetchedBills = state.prefetchedBills.filterNot { it.billerRecordId == bill.billerRecordId },
                            bannerMessage = if (res.data.status == Merchant247TxStatus.SUCCESS) {
                                "Paid ₹${String.format(Locale.US, "%.2f", bill.billAmount)} for ${bill.billerName}!"
                            } else {
                                "Payment submitted (${res.data.status.label}) for ${bill.billerName}."
                            }
                        )
                    }
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, payingBillId = null, errorMessage = res.message)
                }
            }
        }
    }

    /**
     * Single-click repeat recharge for a saved prepaid biller (or quick recharge item).
     */
    fun quickRepeatRechargeOneClick(
        biller: SavedBillerRecord,
        overrideAmount: Double? = null
    ) {
        val number = HistoricalBillerExtractor.normalizeIndianMobile(biller.accountNumber)
        val amount = overrideAmount ?: biller.lastAmount ?: 0.0
        if (number.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Enter a valid 10-digit mobile number.") }
            return
        }
        if (amount <= 0.0) {
            openSavedBiller(biller)
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    payingBillId = biller.id,
                    errorMessage = null,
                    bannerMessage = null
                )
            }

            // Resolve operator ID automatically if not cached yet
            var resolvedOpId = biller.operatorId
            var resolvedOpName = biller.operatorName.ifBlank { biller.brand.displayName }
            if (resolvedOpId == null || resolvedOpId <= 0) {
                val ops = _uiState.value.operators.ifEmpty {
                    when (val opRes = repository.getMobileOperators()) {
                        is Merchant247Result.Success -> {
                            _uiState.update { it.copy(operators = opRes.data) }
                            opRes.data
                        }
                        is Merchant247Result.Error -> emptyList()
                    }
                }
                val match = ops.firstOrNull {
                    it.operatorName.contains(resolvedOpName, ignoreCase = true) ||
                        it.operatorName.contains(biller.brand.displayName, ignoreCase = true)
                }
                if (match != null) {
                    resolvedOpId = match.operatorId
                    resolvedOpName = match.operatorName
                }
            }

            if (resolvedOpId == null || resolvedOpId <= 0) {
                _uiState.update { it.copy(isLoading = false, payingBillId = null) }
                openMobileRecharge(
                    prefillNumber = number,
                    prefillOperatorHint = resolvedOpName,
                    prefillAmount = String.format(Locale.US, "%.0f", amount)
                )
                return@launch
            }

            when (
                val res = repository.payMobileRecharge(
                    operatorId = resolvedOpId,
                    operatorName = resolvedOpName,
                    number = number,
                    amount = amount,
                    regionCode = biller.regionCode.takeIf { it.isNotBlank() }
                )
            ) {
                is Merchant247Result.Success -> {
                    savedBillerStore.upsert(
                        biller.copy(
                            operatorId = resolvedOpId,
                            operatorName = resolvedOpName,
                            lastAmount = amount,
                            isNew = false,
                            fromHistory = false,
                            verifiedFromApi = true
                        )
                    )
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            payingBillId = null,
                            lastRechargeResult = res.data,
                            bannerMessage = if (res.data.status == Merchant247TxStatus.SUCCESS) {
                                "Recharged $number with ₹${String.format(Locale.US, "%.0f", amount)}!"
                            } else {
                                "Recharge submitted (${res.data.status.label}) for $number."
                            }
                        )
                    }
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, payingBillId = null, errorMessage = res.message)
                }
            }
        }
    }

    fun clearAlerts() {
        _uiState.update { it.copy(errorMessage = null, bannerMessage = null) }
    }

    fun openService(serviceType: Merchant247ServiceType) {
        _uiState.update { state ->
            state.copy(
                activeService = serviceType,
                prefillMobileNumber = state.prefillMobileNumber.ifBlank { state.userDefaultMobile },
                errorMessage = null,
                bannerMessage = null
            )
        }
        if (!repository.config.isConfigured) return
        when (serviceType) {
            Merchant247ServiceType.MOBILE_RECHARGE -> {
                if (_uiState.value.operators.isEmpty()) loadMobileOperators()
                val mobile = _uiState.value.prefillMobileNumber.ifBlank { _uiState.value.userDefaultMobile }
                if (Merchant247Validators.isValidTenDigitMobile(mobile) && _uiState.value.mobilePlansResult?.number != mobile) {
                    fetchMobilePlans(mobile)
                }
            }
            Merchant247ServiceType.BBPS -> {
                val cats = _uiState.value.bbpsCategories
                if (cats.isEmpty()) {
                    loadBbpsCategories()
                } else if (_uiState.value.selectedBbpsCategory == null) {
                    cats.firstOrNull()?.let { selectBbpsCategory(it) }
                }
                syncBbpsTransactions()
            }
            Merchant247ServiceType.HIGH_COMMISSION_BBPS -> if (_uiState.value.offlineCategories.isEmpty()) loadOfflineCategories()
            Merchant247ServiceType.CIBIL_REPORT -> if (_uiState.value.cibilQuote == null) loadCibilQuote()
        }
    }

    fun closeService() {
        _uiState.update {
            it.copy(
                activeService = null,
                errorMessage = null,
                bannerMessage = null,
                pendingBbpsCategoryHint = null,
                pendingBbpsBillerId = null,
                prefillMobileNumber = "",
                prefillOperatorHint = "",
                prefillConsumerNumber = "",
                prefillAmountText = "",
                autoFetchOnBillerReady = false
            )
        }
    }

    fun openBbpsCategory(
        categoryHint: String,
        prefillConsumerNumber: String = "",
        preferredBillerId: String = "",
        preferredMobile: String = "",
        prefillAmount: String = "",
        autoFetch: Boolean = false
    ) {
        val cleanHint = categoryHint.trim()
        val effectiveMobile = HistoricalBillerExtractor.normalizeIndianMobile(
            preferredMobile.ifBlank { _uiState.value.userDefaultMobile }
        )
        _uiState.update {
            it.copy(
                activeService = Merchant247ServiceType.BBPS,
                pendingBbpsCategoryHint = cleanHint.takeIf { h -> h.isNotBlank() },
                pendingBbpsBillerId = preferredBillerId.takeIf { id -> id.isNotBlank() },
                prefillConsumerNumber = prefillConsumerNumber.trim(),
                prefillMobileNumber = effectiveMobile,
                prefillAmountText = prefillAmount.trim(),
                autoFetchOnBillerReady = autoFetch && prefillConsumerNumber.isNotBlank() && effectiveMobile.isNotBlank(),
                errorMessage = null,
                bannerMessage = null
            )
        }
        if (!repository.config.isConfigured) return
        val existingCategories = _uiState.value.bbpsCategories
        if (existingCategories.isEmpty()) {
            loadBbpsCategories(preferredHint = cleanHint)
        } else {
            val matched = findMatchingBbpsCategory(existingCategories, cleanHint)
            if (matched != null) {
                selectBbpsCategory(matched)
            } else if (cleanHint.isNotBlank()) {
                loadBbpsBillers(categoryId = null, search = cleanHint)
            }
        }
    }

    fun openMobileRecharge(
        prefillNumber: String = "",
        prefillOperatorHint: String = "",
        prefillAmount: String = ""
    ) {
        val effectiveNumber = HistoricalBillerExtractor.normalizeIndianMobile(
            prefillNumber.ifBlank { _uiState.value.userDefaultMobile }
        )
        _uiState.update {
            it.copy(
                activeService = Merchant247ServiceType.MOBILE_RECHARGE,
                prefillMobileNumber = effectiveNumber,
                prefillOperatorHint = prefillOperatorHint.trim(),
                prefillAmountText = prefillAmount.trim(),
                errorMessage = null,
                bannerMessage = null
            )
        }
        if (!repository.config.isConfigured) return
        val ops = _uiState.value.operators
        if (ops.isEmpty()) {
            loadMobileOperators()
        } else if (prefillOperatorHint.isNotBlank()) {
            ops.firstOrNull { it.operatorName.contains(prefillOperatorHint, ignoreCase = true) }
                ?.let { selectOperator(it) }
        }
        if (Merchant247Validators.isValidTenDigitMobile(effectiveNumber)) {
            fetchMobilePlans(effectiveNumber)
        }
    }

    fun openSavedBiller(biller: SavedBillerRecord) {
        if (biller.brand.isMobileRecharge) {
            openMobileRecharge(
                prefillNumber = biller.accountNumber,
                prefillOperatorHint = biller.operatorName.ifBlank { biller.brand.displayName },
                prefillAmount = biller.lastAmount?.let { String.format(Locale.US, "%.0f", it) }.orEmpty()
            )
        } else {
            openBbpsCategory(
                categoryHint = biller.bbpsCategoryHint.ifBlank { biller.categoryLabel },
                prefillConsumerNumber = biller.accountNumber,
                preferredBillerId = biller.billerId,
                preferredMobile = biller.customerMobile.ifBlank { _uiState.value.userDefaultMobile },
                prefillAmount = biller.lastAmount?.let { String.format(Locale.US, "%.0f", it) }.orEmpty(),
                autoFetch = biller.billerId.isNotBlank()
            )
        }
    }

    fun addSavedBiller(
        nickname: String,
        accountNumber: String,
        brand: SavedBillerBrand
    ): String? {
        if (!brand.isSupportedBiller) {
            return "Please select a supported bill or recharge category."
        }
        val cleanAcc = accountNumber.trim()
        if (cleanAcc.length < 4) {
            return "Enter a valid consumer number, USN, or 10-digit mobile number."
        }
        if (brand.isMobileRecharge && !Merchant247Validators.isValidTenDigitMobile(cleanAcc)) {
            return "Enter a valid 10-digit prepaid mobile number."
        }
        val cleanName = nickname.trim().ifBlank { brand.displayName }
        savedBillerStore.upsert(
            SavedBillerRecord(
                nickname = cleanName,
                categoryLabel = brand.defaultCategory,
                accountNumber = cleanAcc,
                brand = brand,
                bbpsCategoryHint = brand.bbpsCategoryHint,
                customerMobile = if (brand.isMobileRecharge || brand == SavedBillerBrand.POSTPAID) cleanAcc else _uiState.value.userDefaultMobile,
                isNew = true
            )
        )
        return null
    }

    fun deleteSavedBiller(id: String) {
        savedBillerStore.delete(id)
        _uiState.update { state ->
            state.copy(prefetchedBills = state.prefetchedBills.filterNot { it.billerRecordId == id })
        }
    }

    private fun findMatchingBbpsCategory(categories: List<BbpsCategory>, hint: String): BbpsCategory? {
        if (hint.isBlank()) return null
        val lower = hint.lowercase()
        val tokens = lower.split(" ", "/", "-", "&").filter { it.length >= 3 }
        return categories.firstOrNull { it.name.equals(hint, ignoreCase = true) }
            ?: categories.firstOrNull { it.name.lowercase().contains(lower) || it.slug.lowercase().contains(lower) }
            ?: categories.firstOrNull { cat ->
                val target = "${cat.name} ${cat.slug}".lowercase()
                tokens.any { token -> target.contains(token) }
            }
    }

    fun refreshWalletBalance() {
        if (!repository.config.isConfigured) return
        prefetchSavedBillsIfEligible(force = true)
        syncBbpsTransactions()
    }

    fun syncBbpsTransactions() {
        if (!repository.config.isConfigured) return
        viewModelScope.launch {
            when (val res = repository.getBbpsTransactions(perPage = 25)) {
                is Merchant247Result.Success -> {
                    if (res.data.isNotEmpty()) {
                        val effectiveMobile = _uiState.value.userDefaultMobile
                        val fromApiTx = HistoricalBillerExtractor.extractFromTransactions(
                            transactions = trackedTransactions.value,
                            defaultUserMobile = effectiveMobile
                        )
                        val existingKeys = savedBillers.value.map { "${it.brand.name}::${it.accountNumber}" }.toSet()
                        fromApiTx.forEach { candidate ->
                            val key = "${candidate.brand.name}::${candidate.accountNumber}"
                            if (!existingKeys.contains(key)) {
                                savedBillerStore.upsert(candidate)
                            }
                        }
                    }
                }
                is Merchant247Result.Error -> Unit
            }
        }
    }

    // --- Mobile Recharge ---

    fun loadMobileOperators() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, bannerMessage = null) }
            when (val res = repository.getMobileOperators()) {
                is Merchant247Result.Success -> _uiState.update { state ->
                    val hint = state.prefillOperatorHint.ifBlank { state.mobilePlansResult?.operatorName.orEmpty() }
                    val matched = if (hint.isNotBlank()) {
                        res.data.firstOrNull { it.operatorName.contains(hint, ignoreCase = true) }
                    } else null
                    state.copy(
                        isLoading = false,
                        operators = res.data,
                        selectedOperator = matched ?: state.selectedOperator ?: res.data.firstOrNull(),
                        bannerMessage = if (res.data.isEmpty() && res.message.isNotBlank()) res.message else null
                    )
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = res.message)
                }
            }
        }
    }

    fun selectOperator(operator: MobileOperator) {
        _uiState.update { it.copy(selectedOperator = operator, errorMessage = null) }
    }

    fun fetchMobilePlans(mobileNumber: String) {
        val cleanNumber = HistoricalBillerExtractor.normalizeIndianMobile(mobileNumber)
        if (cleanNumber.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Enter a valid 10-digit mobile number.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, bannerMessage = null) }
            when (val res = repository.getMobilePlans(cleanNumber)) {
                is Merchant247Result.Success -> _uiState.update { state ->
                    val detectedOp = res.data.operatorName?.takeIf { it.isNotBlank() }?.let { opName ->
                        state.operators.firstOrNull { it.operatorName.contains(opName, ignoreCase = true) }
                    }
                    state.copy(
                        isLoading = false,
                        mobilePlansResult = res.data,
                        selectedOperator = detectedOp ?: state.selectedOperator,
                        bannerMessage = if (res.data.plans.isNotEmpty()) {
                            "Loaded ${res.data.plans.size} plans — tap any plan to recharge in 1 click."
                        } else {
                            null
                        }
                    )
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = res.message)
                }
            }
        }
    }

    fun submitMobileRecharge(
        number: String,
        amountText: String,
        regionCode: String? = null
    ) {
        val operator = _uiState.value.selectedOperator
        if (operator == null) {
            _uiState.update { it.copy(errorMessage = "Please select your mobile operator.") }
            return
        }
        val amount = amountText.trim().toDoubleOrNull()
        if (amount == null || amount <= 0.0) {
            _uiState.update { it.copy(errorMessage = "Enter a valid recharge amount.") }
            return
        }
        val resolvedRegion = regionCode ?: _uiState.value.mobilePlansResult?.regionCode
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, bannerMessage = null) }
            when (
                val res = repository.payMobileRecharge(
                    operatorId = operator.operatorId,
                    operatorName = operator.operatorName,
                    number = number,
                    amount = amount,
                    regionCode = resolvedRegion
                )
            ) {
                is Merchant247Result.Success -> {
                    val inferredBrand = HistoricalBillerExtractor.inferBrandFromText(operator.operatorName)
                        ?.takeIf { it.isMobileRecharge } ?: SavedBillerBrand.MOBILE_PREPAID
                    savedBillerStore.upsert(
                        SavedBillerRecord(
                            nickname = operator.operatorName,
                            categoryLabel = "Prepaid",
                            accountNumber = number.trim(),
                            brand = inferredBrand,
                            bbpsCategoryHint = "Mobile",
                            customerMobile = number.trim(),
                            lastAmount = amount,
                            operatorId = operator.operatorId,
                            operatorName = operator.operatorName,
                            regionCode = resolvedRegion.orEmpty(),
                            isNew = false,
                            fromHistory = false,
                            verifiedFromApi = true
                        )
                    )
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            lastRechargeResult = res.data,
                            bannerMessage = if (res.data.status == Merchant247TxStatus.SUCCESS) {
                                "Recharge of ₹${String.format(Locale.US, "%.0f", amount)} successful!"
                            } else {
                                "Recharge ${res.data.status.label}. ${res.message}".trim()
                            }
                        )
                    }
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = res.message)
                }
            }
        }
    }

    // --- Online BBPS ---

    fun loadBbpsCategories(preferredHint: String? = _uiState.value.pendingBbpsCategoryHint) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.getBbpsCategories()) {
                is Merchant247Result.Success -> {
                    val sorted = BbpsCatalogOrganizer.sortCategoriesByPopularity(res.data)
                    val chosen = preferredHint?.let { findMatchingBbpsCategory(sorted, it) }
                        ?: sorted.firstOrNull()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            bbpsCategories = sorted,
                            selectedBbpsCategory = chosen
                        )
                    }
                    if (chosen != null) {
                        loadBbpsBillers(chosen.id, null)
                    } else if (!preferredHint.isNullOrBlank()) {
                        loadBbpsBillers(null, preferredHint)
                    }
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = res.message)
                }
            }
        }
    }

    fun selectBbpsCategory(category: BbpsCategory) {
        _uiState.update {
            it.copy(
                selectedBbpsCategory = category,
                bbpsBillersNextCursor = null,
                selectedBbpsBiller = null,
                bbpsBillerInfo = null,
                bbpsFetchResult = null,
                lastBbpsPaymentResult = null,
                errorMessage = null
            )
        }
        loadBbpsBillers(category.id, null)
    }

    fun clearSelectedBbpsBiller() {
        _uiState.update {
            it.copy(
                selectedBbpsBiller = null,
                bbpsBillerInfo = null,
                bbpsFetchResult = null,
                lastBbpsPaymentResult = null,
                errorMessage = null,
                bannerMessage = null
            )
        }
    }

    fun loadBbpsBillers(
        categoryId: Int? = _uiState.value.selectedBbpsCategory?.id,
        search: String? = null,
        appendCursor: String? = null
    ) {
        val isAppending = !appendCursor.isNullOrBlank()
        viewModelScope.launch {
            _uiState.update {
                if (isAppending) {
                    it.copy(isLoadingMoreBbpsBillers = true, errorMessage = null)
                } else {
                    it.copy(isLoading = true, errorMessage = null)
                }
            }
            when (
                val res = repository.getBbpsBillersPage(
                    categoryId = categoryId,
                    search = search,
                    perPage = 100,
                    cursor = appendCursor
                )
            ) {
                is Merchant247Result.Success -> {
                    val page = res.data
                    val pendingId = _uiState.value.pendingBbpsBillerId
                    val mergedBillers = if (isAppending) {
                        (_uiState.value.bbpsBillers + page.billers).distinctBy { it.billerId }
                    } else {
                        page.billers
                    }
                    val matchedBiller = if (!pendingId.isNullOrBlank()) {
                        mergedBillers.firstOrNull { it.billerId.equals(pendingId, ignoreCase = true) }
                    } else null
                    val fallbackDirectBiller = if (matchedBiller == null && !pendingId.isNullOrBlank() && !isAppending) {
                        BbpsBiller(
                            billerId = pendingId,
                            billerName = pendingId,
                            categoryName = _uiState.value.selectedBbpsCategory?.name.orEmpty()
                        )
                    } else null
                    val targetBiller = matchedBiller ?: fallbackDirectBiller

                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isLoadingMoreBbpsBillers = false,
                            bbpsBillers = mergedBillers,
                            bbpsBillersNextCursor = page.nextCursor,
                            pendingBbpsBillerId = if (targetBiller != null) null else it.pendingBbpsBillerId
                        )
                    }
                    if (targetBiller != null) {
                        selectBbpsBiller(targetBiller)
                    }
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(
                        isLoading = false,
                        isLoadingMoreBbpsBillers = false,
                        errorMessage = res.message
                    )
                }
            }
        }
    }

    fun loadMoreBbpsBillers(search: String? = null) {
        val cursor = _uiState.value.bbpsBillersNextCursor ?: return
        if (_uiState.value.isLoading || _uiState.value.isLoadingMoreBbpsBillers) return
        loadBbpsBillers(
            categoryId = _uiState.value.selectedBbpsCategory?.id,
            search = search,
            appendCursor = cursor
        )
    }

    fun selectBbpsBiller(biller: BbpsBiller) {
        _uiState.update {
            it.copy(
                selectedBbpsBiller = biller,
                bbpsBillerInfo = null,
                bbpsFetchResult = null,
                lastBbpsPaymentResult = null,
                errorMessage = null,
                bannerMessage = null
            )
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            when (val res = repository.getBbpsBillerInfo(biller.billerId)) {
                is Merchant247Result.Success -> {
                    val info = res.data
                    val state = _uiState.value
                    val resolvedBiller = if (
                        info.billerName.isNotBlank() &&
                        (biller.billerName.isBlank() || biller.billerName.equals(biller.billerId, ignoreCase = true))
                    ) {
                        biller.copy(billerName = info.billerName, isAdhoc = info.billerAdhoc)
                    } else {
                        biller.copy(isAdhoc = info.billerAdhoc)
                    }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            selectedBbpsBiller = resolvedBiller,
                            bbpsBillerInfo = info,
                            autoFetchOnBillerReady = false
                        )
                    }
                    // Auto-fetch live bill immediately if opened from a saved/historical biller and fetch is supported!
                    if (info.isFetchSupported && state.autoFetchOnBillerReady && state.prefillConsumerNumber.isNotBlank()) {
                        val mobile = state.prefillMobileNumber.ifBlank { state.userDefaultMobile }
                        if (Merchant247Validators.isValidTenDigitMobile(mobile)) {
                            val firstParam = info.inputParams.firstOrNull()?.paramName ?: "Consumer Number"
                            fetchBbpsBill(mobile, mapOf(firstParam to state.prefillConsumerNumber))
                        }
                    }
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = res.message)
                }
            }
        }
    }

    fun fetchBbpsBill(mobileNumber: String, params: Map<String, String>) {
        val biller = _uiState.value.selectedBbpsBiller
        if (biller == null) {
            _uiState.update { it.copy(errorMessage = "Select a biller first.") }
            return
        }
        val billerInfo = _uiState.value.bbpsBillerInfo
        if (billerInfo != null && !billerInfo.isFetchSupported) {
            _uiState.update {
                it.copy(
                    errorMessage = "This biller does not support bill fetch. Enter the payment amount directly."
                )
            }
            return
        }
        val specs = billerInfo?.inputParams.orEmpty()
        Merchant247Validators.validateBbpsInputParams(specs, params)?.let { validationError ->
            _uiState.update { it.copy(errorMessage = validationError) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, bannerMessage = null) }
            when (val res = repository.fetchBbpsBill(biller.billerId, mobileNumber, params)) {
                is Merchant247Result.Success -> {
                    val fetched = res.data
                    // Persist verified BBPS biller from real API response so it appears under Your Billers
                    val savedRecord = rememberBbpsBillerFromParams(
                        biller = biller,
                        mobileNumber = mobileNumber,
                        params = params,
                        customerName = fetched.customerName,
                        amount = fetched.billAmount,
                        dueDate = fetched.dueDate
                    )
                    val dueAmount = fetched.billAmount ?: 0.0
                    val primaryAccount = params.entries.firstOrNull { it.value.isNotBlank() }?.value?.trim().orEmpty()
                    val primaryParamName = params.entries.firstOrNull { it.value.isNotBlank() }?.key ?: "Consumer Number"
                    val normalizedMobile = HistoricalBillerExtractor.normalizeIndianMobile(mobileNumber)
                    val banner = if (fetched.billAmount != null && fetched.billAmount <= 0.0) {
                        "No outstanding bill amount is due right now."
                    } else {
                        "Bill ready for ${fetched.customerName.ifBlank { biller.billerName }}."
                    }
                    _uiState.update { state ->
                        val withoutThis = state.prefetchedBills.filterNot {
                            it.billerId.equals(biller.billerId, ignoreCase = true) &&
                                it.accountNumber.equals(primaryAccount, ignoreCase = true)
                        }
                        val updatedPrefetched = if (dueAmount > 0.0 && fetched.requestId.isNotBlank() && savedRecord != null) {
                            listOf(
                                PrefetchedBillItem(
                                    billerRecordId = savedRecord.id,
                                    billerId = biller.billerId,
                                    billerName = biller.billerName,
                                    categoryLabel = savedRecord.categoryLabel,
                                    accountNumber = primaryAccount,
                                    paramName = primaryParamName,
                                    mobileNumber = normalizedMobile,
                                    customerName = fetched.customerName,
                                    billAmount = dueAmount,
                                    dueDate = fetched.dueDate,
                                    billNumber = fetched.billNumber,
                                    requestId = fetched.requestId,
                                    brand = savedRecord.brand,
                                    isAdhoc = billerInfo?.billerAdhoc == true,
                                    rawBillerResponseJson = fetched.rawBillerResponseJson,
                                    rawAdditionalInfoJson = fetched.rawAdditionalInfoJson
                                )
                            ) + withoutThis
                        } else {
                            withoutThis
                        }
                        state.copy(
                            isLoading = false,
                            bbpsFetchResult = fetched,
                            prefetchedBills = updatedPrefetched,
                            bannerMessage = banner
                        )
                    }
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = res.message)
                }
            }
        }
    }

    fun payBbpsBill(
        mobileNumber: String,
        amountText: String,
        customerPan: String?,
        params: Map<String, String>,
        manualRequestId: String = ""
    ) {
        val biller = _uiState.value.selectedBbpsBiller
        if (biller == null) {
            _uiState.update { it.copy(errorMessage = "Select a biller first.") }
            return
        }
        val billerInfo = _uiState.value.bbpsBillerInfo
        val specs = billerInfo?.inputParams.orEmpty()
        Merchant247Validators.validateBbpsInputParams(specs, params)?.let { validationError ->
            _uiState.update { it.copy(errorMessage = validationError) }
            return
        }

        val amount = amountText.trim().toDoubleOrNull()
        if (amount == null || amount <= 0.0) {
            _uiState.update { it.copy(errorMessage = "Enter a valid bill amount.") }
            return
        }
        val fetch = _uiState.value.bbpsFetchResult
        if (billerInfo?.isFetchMandatory == true && fetch == null && manualRequestId.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Please fetch your bill first before paying.") }
            return
        }
        if (billerInfo?.isExactAmountOnly == true && fetch?.billAmount != null && kotlin.math.abs(amount - fetch.billAmount) > 0.01) {
            _uiState.update {
                it.copy(
                    errorMessage = "This biller only accepts the exact fetched bill amount (₹${String.format(Locale.US, "%.2f", fetch.billAmount)})."
                )
            }
            return
        }

        val baseRequestId = fetch?.requestId?.ifBlank { manualRequestId } ?: manualRequestId
        val requestId = if (baseRequestId.isBlank() && billerInfo?.isFetchSupported == false) {
            Merchant247Validators.generatePartnerReference("BBPS")
        } else {
            baseRequestId
        }
        val isAdhoc = billerInfo?.billerAdhoc ?: biller.isAdhoc

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, bannerMessage = null) }
            when (
                val res = repository.payBbpsBill(
                    billerAdhoc = isAdhoc,
                    billerId = biller.billerId,
                    billerName = biller.billerName,
                    mobileNumber = mobileNumber,
                    requestId = requestId,
                    amount = amount,
                    customerPan = customerPan,
                    params = params,
                    rawBillerResponseJson = fetch?.rawBillerResponseJson,
                    rawAdditionalInfoJson = fetch?.rawAdditionalInfoJson
                )
            ) {
                is Merchant247Result.Success -> {
                    rememberBbpsBillerFromParams(
                        biller = biller,
                        mobileNumber = mobileNumber,
                        params = params,
                        customerName = fetch?.customerName.orEmpty(),
                        amount = amount,
                        dueDate = fetch?.dueDate.orEmpty()
                    )
                    val paidAccount = params.entries.firstOrNull { it.value.isNotBlank() }?.value?.trim().orEmpty()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            lastBbpsPaymentResult = res.data,
                            prefetchedBills = it.prefetchedBills.filterNot { bill ->
                                bill.billerId.equals(biller.billerId, ignoreCase = true) &&
                                    bill.accountNumber.equals(paidAccount, ignoreCase = true)
                            },
                            bannerMessage = if (res.data.isAsyncAccepted) {
                                "Payment received and processing. You can check status anytime."
                            } else {
                                "Bill payment ${res.data.status.label.lowercase()}!"
                            }
                        )
                    }
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = res.message)
                }
            }
        }
    }

    private fun rememberBbpsBillerFromParams(
        biller: BbpsBiller,
        mobileNumber: String,
        params: Map<String, String>,
        customerName: String,
        amount: Double?,
        dueDate: String
    ): SavedBillerRecord? {
        val primaryEntry = params.entries.firstOrNull { it.value.isNotBlank() } ?: return null
        val categoryHint = _uiState.value.selectedBbpsCategory?.name ?: biller.categoryName
        val inferredBrand = HistoricalBillerExtractor.inferBrandFromText("$categoryHint ${biller.billerName}")
            ?: SavedBillerBrand.ELECTRICITY
        val record = SavedBillerRecord(
            nickname = customerName.ifBlank { biller.billerName }.take(24),
            categoryLabel = categoryHint.ifBlank { inferredBrand.defaultCategory },
            accountNumber = primaryEntry.value.trim(),
            brand = inferredBrand,
            bbpsCategoryHint = categoryHint.ifBlank { inferredBrand.bbpsCategoryHint },
            billerId = biller.billerId,
            billerName = biller.billerName,
            paramName = primaryEntry.key,
            customerMobile = HistoricalBillerExtractor.normalizeIndianMobile(mobileNumber),
            customerName = customerName,
            lastAmount = amount?.takeIf { it > 0.0 },
            lastDueDate = dueDate,
            isNew = false,
            fromHistory = false,
            verifiedFromApi = true
        )
        savedBillerStore.upsert(record)
        return savedBillers.value.firstOrNull {
            it.accountNumber.equals(record.accountNumber, ignoreCase = true) && it.brand == record.brand
        } ?: record
    }

    // --- Express Utility Bill Pay (High Commission BBPS) ---

    fun loadOfflineCategories() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.getOfflineBbpsCategories()) {
                is Merchant247Result.Success -> {
                    val first = res.data.firstOrNull()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            offlineCategories = res.data,
                            selectedOfflineCategory = first
                        )
                    }
                    if (first != null) loadOfflineProviders(first.id, null)
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = res.message)
                }
            }
        }
    }

    fun selectOfflineCategory(category: OfflineBbpsCategory) {
        _uiState.update {
            it.copy(
                selectedOfflineCategory = category,
                selectedOfflineProvider = null,
                offlineProviderParams = null,
                offlineFetchResult = null,
                errorMessage = null
            )
        }
        loadOfflineProviders(category.id, null)
    }

    fun loadOfflineProviders(categoryId: Int? = _uiState.value.selectedOfflineCategory?.id, search: String? = null) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.getOfflineBbpsProviders(categoryId = categoryId, search = search)) {
                is Merchant247Result.Success -> _uiState.update {
                    it.copy(isLoading = false, offlineProviders = res.data)
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = res.message)
                }
            }
        }
    }

    fun selectOfflineProvider(provider: OfflineBbpsProvider) {
        _uiState.update {
            it.copy(
                selectedOfflineProvider = provider,
                offlineProviderParams = null,
                offlineFetchResult = null,
                lastOfflinePaymentResult = null,
                errorMessage = null
            )
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            when (val res = repository.getOfflineBbpsProviderParams(provider.id)) {
                is Merchant247Result.Success -> _uiState.update {
                    it.copy(isLoading = false, offlineProviderParams = res.data)
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = res.message)
                }
            }
        }
    }

    fun fetchOfflineBill(customerParams: List<Pair<String, String>>) {
        val provider = _uiState.value.selectedOfflineProvider
        if (provider == null) {
            _uiState.update { it.copy(errorMessage = "Select a biller first.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, bannerMessage = null) }
            when (val res = repository.fetchOfflineBbpsBill(provider.id, customerParams)) {
                is Merchant247Result.Success -> _uiState.update {
                    it.copy(
                        isLoading = false,
                        offlineFetchResult = res.data,
                        bannerMessage = "Bill ready for ${res.data.customerName.ifBlank { provider.name }}."
                    )
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = res.message)
                }
            }
        }
    }

    fun payOfflineBill(
        customerParams: List<Pair<String, String>>,
        amountText: String,
        latitude: String = DEFAULT_LATITUDE,
        longitude: String = DEFAULT_LONGITUDE
    ) {
        val provider = _uiState.value.selectedOfflineProvider
        if (provider == null) {
            _uiState.update { it.copy(errorMessage = "Select a biller first.") }
            return
        }
        val amount = amountText.trim().toDoubleOrNull()
        if (amount == null || amount <= 0.0) {
            _uiState.update { it.copy(errorMessage = "Enter a valid bill amount.") }
            return
        }
        val referenceId = _uiState.value.offlineFetchResult?.referenceId
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, bannerMessage = null) }
            when (
                val res = repository.payOfflineBbpsBill(
                    providerId = provider.id,
                    providerName = provider.name,
                    customerParams = customerParams,
                    amount = amount,
                    referenceId = referenceId,
                    latitude = latitude.ifBlank { DEFAULT_LATITUDE },
                    longitude = longitude.ifBlank { DEFAULT_LONGITUDE }
                )
            ) {
                is Merchant247Result.Success -> _uiState.update {
                    it.copy(
                        isLoading = false,
                        lastOfflinePaymentResult = res.data,
                        bannerMessage = "Bill payment ${res.data.status.label.lowercase()}!"
                    )
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = res.message)
                }
            }
        }
    }

    // --- CIBIL Report ---

    fun loadCibilQuote() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.getCibilQuote()) {
                is Merchant247Result.Success -> _uiState.update {
                    it.copy(isLoading = false, cibilQuote = res.data)
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = res.message)
                }
            }
        }
    }

    fun submitCibilFetch(request: CibilFetchRequest) {
        Merchant247Validators.validateCibilFetch(request)?.let { validationError ->
            _uiState.update { it.copy(errorMessage = validationError) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, bannerMessage = null) }
            when (val res = repository.fetchCibilReport(request)) {
                is Merchant247Result.Success -> _uiState.update {
                    it.copy(
                        isLoading = false,
                        lastCibilResult = res.data,
                        bannerMessage = res.data.reportSummary
                    )
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = res.message)
                }
            }
        }
    }

    // --- Unified Transaction Status Polling ---

    fun pollTransactionStatus(record: Merchant247TransactionRecord) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, bannerMessage = null) }
            val outcome = when (record.serviceType) {
                Merchant247ServiceType.MOBILE_RECHARGE -> {
                    repository.checkMobileRechargeStatus(
                        transactionId = record.transactionId.takeIf { it.isNotBlank() },
                        partnerReference = record.partnerReference.takeIf { it.isNotBlank() }
                    ).let { res ->
                        when (res) {
                            is Merchant247Result.Success -> {
                                _uiState.update { it.copy(lastRechargeResult = res.data) }
                                Merchant247Result.Success("Recharge status: ${res.data.status.label}")
                            }
                            is Merchant247Result.Error -> res
                        }
                    }
                }
                Merchant247ServiceType.BBPS -> {
                    repository.refreshBbpsTransactionStatus(
                        record.transactionId.ifBlank { record.partnerReference }
                    ).let { res ->
                        when (res) {
                            is Merchant247Result.Success -> Merchant247Result.Success("Bill payment status: ${res.data.label}")
                            is Merchant247Result.Error -> res
                        }
                    }
                }
                Merchant247ServiceType.HIGH_COMMISSION_BBPS -> {
                    repository.checkOfflineBbpsStatus(record.offlineClientId.ifBlank { record.id }).let { res ->
                        when (res) {
                            is Merchant247Result.Success -> {
                                _uiState.update { it.copy(lastOfflinePaymentResult = res.data) }
                                Merchant247Result.Success("Bill payment status: ${res.data.status.label}")
                            }
                            is Merchant247Result.Error -> res
                        }
                    }
                }
                Merchant247ServiceType.CIBIL_REPORT -> {
                    repository.checkCibilStatus(record.transactionId.ifBlank { record.id }).let { res ->
                        when (res) {
                            is Merchant247Result.Success -> {
                                _uiState.update { it.copy(lastCibilResult = res.data) }
                                Merchant247Result.Success("Credit report status: ${res.data.status.label}")
                            }
                            is Merchant247Result.Error -> res
                        }
                    }
                }
            }

            when (outcome) {
                is Merchant247Result.Success -> _uiState.update {
                    it.copy(isLoading = false, bannerMessage = outcome.data)
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = outcome.message)
                }
            }
        }
    }

    companion object {
        private const val PREFETCH_TTL_MS = 15L * 60L * 1000L
        private const val MAX_CONCURRENT_PREFETCH = 4
        private const val DEFAULT_LATITUDE = "17.3850"
        private const val DEFAULT_LONGITUDE = "78.4867"
    }

    class Factory(
        private val application: Application,
        private val customRepository: Merchant247Repository? = null,
        private val customSavedBillerStore: Merchant247SavedBillerPersistence? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val repo = customRepository ?: Merchant247Repository(
                config = Merchant247Config.fromBuildConfig(),
                transactionStore = SharedPrefsMerchant247TransactionStore(application),
                proxyBearerTokenProvider = { forceRefresh ->
                    runCatching {
                        FirebaseAuth.getInstance().currentUser?.getIdToken(forceRefresh)?.await()?.token
                    }.getOrNull()
                }
            )
            val billerStore = customSavedBillerStore ?: SharedPrefsMerchant247SavedBillerStore(application)
            return Merchant247ViewModel(application, repo, billerStore) as T
        }
    }
}
