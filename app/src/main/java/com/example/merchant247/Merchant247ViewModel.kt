package com.example.merchant247

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.model.DebitItem
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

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

    // Live Prefetched Bills (ready for 1-click pay; excludes recharge-based FASTag/DTH/Prepaid)
    val prefetchedBills: List<PrefetchedBillItem> = emptyList(),
    val isPrefetchingBills: Boolean = false,
    val payingBillId: String? = null,
    val billerFetchStatuses: Map<String, String> = emptyMap(),

    // Mobile Recharge
    val operators: List<MobileOperator> = emptyList(),
    val selectedOperator: MobileOperator? = null,
    val mobilePlansResult: MobilePlansResult? = null,
    val isFetchingPlans: Boolean = false,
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
    val prefillSavedParams: Map<String, String> = emptyMap(),
    val prefillAmountText: String = "",
    val autoFetchOnBillerReady: Boolean = false,

    // Local UPI Payment & Auto-Wallet Funding Bridge
    val upiCheckoutSession: UpiWalletCheckoutSession? = null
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
    private var lastPrefetchedKeys: Set<String> = emptySet()
    private var lastHistoryFingerprint: Int = 0
    private var fetchPlansJob: Job? = null
    private var prefetchJob: Job? = null
    private var bbpsCategoriesJob: Job? = null
    private var bbpsBillersJob: Job? = null
    private var bbpsInfoJob: Job? = null
    private val billerInfoCache = ConcurrentHashMap<String, BbpsBillerInfo>()
    private var currentAuthUid: String = runCatching {
        FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
    }.getOrDefault("")

    private val authStateListener = FirebaseAuth.AuthStateListener { auth ->
        val nextUid = auth.currentUser?.uid.orEmpty()
        if (nextUid != currentAuthUid) {
            switchToUser(nextUid)
        }
    }

    init {
        runCatching {
            FirebaseAuth.getInstance().addAuthStateListener(authStateListener)
        }
        if (repository.config.isConfigured && currentAuthUid.isNotBlank()) {
            fetchWalletBalanceSilently()
            prefetchSavedBillsIfEligible(force = false)
            preloadBbpsCategoriesIfNeeded()
        }
    }

    override fun onCleared() {
        runCatching {
            FirebaseAuth.getInstance().removeAuthStateListener(authStateListener)
        }
        super.onCleared()
    }

    fun switchToUser(userId: String) {
        currentAuthUid = userId
        fetchPlansJob?.cancel()
        fetchPlansJob = null
        prefetchJob?.cancel()
        prefetchJob = null
        bbpsCategoriesJob?.cancel()
        bbpsCategoriesJob = null
        bbpsBillersJob?.cancel()
        bbpsBillersJob = null
        bbpsInfoJob?.cancel()
        bbpsInfoJob = null
        billerInfoCache.clear()
        lastPrefetchEpochMs = 0L
        lastPrefetchedKeys = emptySet()
        lastHistoryFingerprint = 0
        savedBillerStore.reloadForUser(userId)
        repository.reloadForUser(userId)
        _uiState.value = Merchant247UiState(
            isConfigured = repository.config.isConfigured,
            isBackendProxyMode = repository.config.isBackendProxyMode,
            missingConfigHints = repository.config.missingConfigHints
        )
        if (repository.config.isConfigured && userId.isNotBlank()) {
            fetchWalletBalanceSilently()
            prefetchSavedBillsIfEligible(force = false)
            preloadBbpsCategoriesIfNeeded()
        }
    }

    private fun fetchWalletBalanceSilently() {
        if (!repository.config.isConfigured) return
        viewModelScope.launch {
            _uiState.update { it.copy(isWalletLoading = true) }
            when (val res = repository.getWalletBalance()) {
                is Merchant247Result.Success -> _uiState.update {
                    it.copy(walletBalance = res.data, isWalletLoading = false)
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isWalletLoading = false)
                }
            }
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
        val mobileChanged = cleanMobile != currentState.userDefaultMobile
        if (cleanMobile != currentState.userDefaultMobile || cleanName != currentState.userDefaultName) {
            _uiState.update {
                it.copy(
                    userDefaultMobile = cleanMobile,
                    userDefaultName = cleanName
                )
            }
        }

        val effectiveMobile = cleanMobile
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

        if (repository.config.isConfigured) {
            preloadBbpsCategoriesIfNeeded()
            prefetchSavedBillsIfEligible(force = mobileChanged)
        }
    }

    /**
     * Silently prefetches live BBPS dues for deduplicated, API-verified, due-based billers
     * (excluding recharge-based categories such as FASTag, DTH, and Mobile Prepaid).
     * Properly resolves multi-parameter Credit Card billers (e.g., HDFC, HSBC, ICICI, SBI)
     * and enforces per-biller timeouts so one slow bank never hangs the screen.
     */
    fun prefetchSavedBillsIfEligible(force: Boolean = false) {
        if (!repository.config.isConfigured) return
        val defaultMobile = _uiState.value.userDefaultMobile
        val deduplicatedAll = BbpsBillHelpers.deduplicateSavedBillers(savedBillers.value)
        val candidates = deduplicatedAll
            .filter { biller ->
                biller.isFromMerchant247Api &&
                    !biller.isRechargeBased &&
                    biller.billerId.isNotBlank() &&
                    biller.accountNumber.isNotBlank() &&
                    HistoricalBillerExtractor.normalizeIndianMobile(
                        biller.customerMobile.ifBlank { defaultMobile }
                    ).isNotBlank()
            }
            .take(MAX_PREFETCH_BILLERS)

        if (candidates.isEmpty()) {
            _uiState.update {
                it.copy(
                    isPrefetchingBills = false,
                    prefetchedBills = emptyList(),
                    billerFetchStatuses = emptyMap()
                )
            }
            return
        }

        val candidateKeys = candidates.map {
            BbpsBillHelpers.canonicalBillerKey(it.billerId, it.accountNumber, it.brand)
        }.toSet()
        val hasNewCandidates = candidateKeys.any { it !in lastPrefetchedKeys }
        val now = System.currentTimeMillis()
        if (!force &&
            !hasNewCandidates &&
            now - lastPrefetchEpochMs < PREFETCH_TTL_MS &&
            (_uiState.value.prefetchedBills.isNotEmpty() || _uiState.value.billerFetchStatuses.isNotEmpty())
        ) {
            return
        }

        lastPrefetchEpochMs = now
        lastPrefetchedKeys = candidateKeys
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch {
            _uiState.update { it.copy(isPrefetchingBills = true) }
            val statusUpdates = ConcurrentHashMap<String, String>()
            try {
                val semaphore = Semaphore(MAX_CONCURRENT_PREFETCH)
                val results = candidates.map { biller ->
                    async {
                        semaphore.withPermit {
                            val mobile = HistoricalBillerExtractor.normalizeIndianMobile(
                                biller.customerMobile.ifBlank { defaultMobile }
                            )
                            val cachedInfo = billerInfoCache[biller.billerId.trim().uppercase(Locale.US)]
                            val needsInfoLookup = cachedInfo == null && (
                                biller.paramName.isBlank() ||
                                    biller.savedParams.size <= 1 ||
                                    biller.brand == SavedBillerBrand.CREDIT_CARD ||
                                    biller.billerName.isBlank() ||
                                    biller.billerName.equals(biller.billerId, ignoreCase = true)
                                )

                            val resolvedInfo = cachedInfo ?: if (needsInfoLookup) {
                                when (val infoRes = withTimeoutOrNull(PREFETCH_BILLER_TIMEOUT_MS) {
                                    repository.getBbpsBillerInfo(biller.billerId)
                                }) {
                                    is Merchant247Result.Success -> {
                                        billerInfoCache[biller.billerId.trim().uppercase(Locale.US)] = infoRes.data
                                        infoRes.data
                                    }
                                    else -> null
                                }
                            } else null

                            if (resolvedInfo != null && !resolvedInfo.isFetchSupported) {
                                statusUpdates[biller.id] = "Enter amount to pay"
                                return@withPermit null
                            }

                            val resolvedAdhoc = resolvedInfo?.billerAdhoc ?: false
                            val resolvedBillerName = resolvedInfo?.billerName?.takeIf {
                                it.isNotBlank() &&
                                    (biller.billerName.isBlank() || biller.billerName.equals(biller.billerId, ignoreCase = true))
                            } ?: biller.billerName
                            val resolvedLogoUrl = biller.logoUrl.ifBlank { resolvedInfo?.logoUrl.orEmpty() }

                            val mappedParams = BbpsBillHelpers.buildBbpsParams(
                                specs = resolvedInfo?.inputParams.orEmpty(),
                                savedParams = biller.savedParams,
                                primaryAccount = biller.accountNumber,
                                primaryParamName = biller.paramName,
                                mobileNumber = mobile,
                                categoryHint = biller.categoryLabel,
                                billerName = resolvedBillerName
                            )

                            val missingParams = if (resolvedInfo != null) {
                                BbpsBillHelpers.missingRequiredParams(resolvedInfo.inputParams, mappedParams)
                            } else emptyList()
                            if (missingParams.isNotEmpty()) {
                                statusUpdates[biller.id] = "Tap to enter details"
                                return@withPermit null
                            }

                            val effectiveParams = if (mappedParams.isNotEmpty()) {
                                mappedParams
                            } else {
                                mapOf(biller.paramName.ifBlank { "Consumer Number" } to biller.accountNumber)
                            }
                            val primaryParamKey = effectiveParams.entries.firstOrNull {
                                !BbpsBillHelpers.isMobileParamSpec(BbpsInputParamSpec(it.key))
                            }?.key ?: effectiveParams.keys.firstOrNull().orEmpty().ifBlank { "Consumer Number" }

                            val fetchOutcome = withTimeoutOrNull(PREFETCH_BILLER_TIMEOUT_MS) {
                                repository.fetchBbpsBill(biller.billerId, mobile, effectiveParams)
                            }
                            when (fetchOutcome) {
                                null -> {
                                    statusUpdates[biller.id] = "Timed out • Tap to retry"
                                    null
                                }
                                is Merchant247Result.Success -> {
                                    val fetched = fetchOutcome.data
                                    val amount = fetched.billAmount ?: 0.0
                                    val safeDueDate = Merchant247Validators.sanitizeBillDate(fetched.dueDate)
                                    val effectiveBillerName = resolvedBillerName.ifBlank { biller.nickname }
                                    if (amount > 0.0 && fetched.requestId.isNotBlank()) {
                                        savedBillerStore.upsert(
                                            biller.copy(
                                                billerName = effectiveBillerName,
                                                customerName = fetched.customerName.ifBlank { biller.customerName },
                                                paramName = primaryParamKey,
                                                savedParams = effectiveParams,
                                                lastAmount = amount,
                                                lastDueDate = safeDueDate.ifBlank {
                                                    Merchant247Validators.sanitizeBillDate(biller.lastDueDate)
                                                },
                                                customerMobile = mobile,
                                                logoUrl = resolvedLogoUrl,
                                                isNew = false,
                                                fromHistory = false,
                                                verifiedFromApi = true
                                            )
                                        )
                                        statusUpdates.remove(biller.id)
                                        PrefetchedBillItem(
                                            billerRecordId = biller.id,
                                            billerId = biller.billerId,
                                            billerName = effectiveBillerName,
                                            categoryLabel = biller.categoryLabel,
                                            accountNumber = biller.accountNumber,
                                            paramName = primaryParamKey,
                                            allParams = effectiveParams,
                                            mobileNumber = mobile,
                                            customerName = fetched.customerName,
                                            billAmount = amount,
                                            dueDate = safeDueDate,
                                            billNumber = fetched.billNumber,
                                            requestId = fetched.requestId,
                                            brand = biller.brand,
                                            logoUrl = resolvedLogoUrl,
                                            isAdhoc = resolvedAdhoc,
                                            rawBillerResponseJson = fetched.rawBillerResponseJson,
                                            rawAdditionalInfoJson = fetched.rawAdditionalInfoJson
                                        )
                                    } else {
                                        statusUpdates[biller.id] = "No due"
                                        null
                                    }
                                }
                                is Merchant247Result.Error -> {
                                    val errLower = fetchOutcome.message.lowercase(Locale.US)
                                    statusUpdates[biller.id] = when {
                                        errLower.contains("no bill") || errLower.contains("not generated") || errLower.contains("no due") -> "No due"
                                        errLower.contains("invalid") || errLower.contains("param") || errLower.contains("detail") -> "Tap to verify"
                                        else -> "Tap to check due"
                                    }
                                    null
                                }
                            }
                        }
                    }
                }.awaitAll().filterNotNull()

                _uiState.update {
                    it.copy(
                        prefetchedBills = Merchant247Validators.sortPrefetchedBillsByDueDate(
                            results,
                            excludeRechargeBased = true
                        ),
                        billerFetchStatuses = statusUpdates.toMap()
                    )
                }
            } finally {
                _uiState.update { it.copy(isPrefetchingBills = false) }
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
                    selectedBbpsBiller = BbpsBiller(
                        billerId = bill.billerId,
                        billerName = bill.billerName,
                        categoryName = bill.categoryLabel,
                        logoUrl = bill.logoUrl
                    ),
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

        val pending = PendingProviderPayment.PrefetchedBill(bill)
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    payingBillId = bill.billerRecordId,
                    errorMessage = null,
                    bannerMessage = null
                )
            }
            executePaymentWithWalletCheck(pending)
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

            val pending = PendingProviderPayment.QuickRepeatRecharge(
                biller = biller,
                operatorId = resolvedOpId,
                operatorName = resolvedOpName,
                number = number,
                amount = amount
            )
            executePaymentWithWalletCheck(pending)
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
        bbpsBillersJob?.cancel()
        bbpsInfoJob?.cancel()
        _uiState.update {
            it.copy(
                activeService = null,
                isLoading = false,
                errorMessage = null,
                bannerMessage = null,
                pendingBbpsCategoryHint = null,
                pendingBbpsBillerId = null,
                prefillMobileNumber = "",
                prefillOperatorHint = "",
                prefillConsumerNumber = "",
                prefillSavedParams = emptyMap(),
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
        prefillSavedParams: Map<String, String> = emptyMap(),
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
                prefillSavedParams = prefillSavedParams,
                prefillMobileNumber = effectiveMobile,
                prefillAmountText = prefillAmount.trim(),
                autoFetchOnBillerReady = autoFetch && (prefillConsumerNumber.isNotBlank() || prefillSavedParams.isNotEmpty()) && effectiveMobile.isNotBlank(),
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
                prefillSavedParams = biller.savedParams,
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
        fetchWalletBalanceSilently()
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
            _uiState.update { state ->
                state.copy(
                    isLoading = true,
                    errorMessage = if (state.isFetchingPlans) state.errorMessage else null,
                    bannerMessage = if (state.isFetchingPlans) state.bannerMessage else null
                )
            }
            when (val res = repository.getMobileOperators()) {
                is Merchant247Result.Success -> _uiState.update { state ->
                    val hint = state.prefillOperatorHint.ifBlank { state.mobilePlansResult?.operatorName.orEmpty() }
                    val matched = if (hint.isNotBlank()) {
                        res.data.firstOrNull { it.operatorName.contains(hint, ignoreCase = true) }
                    } else null
                    state.copy(
                        isLoading = state.isFetchingPlans,
                        operators = res.data,
                        selectedOperator = matched ?: state.selectedOperator ?: res.data.firstOrNull(),
                        bannerMessage = if (!state.isFetchingPlans && res.data.isEmpty() && res.message.isNotBlank()) res.message else state.bannerMessage
                    )
                }
                is Merchant247Result.Error -> _uiState.update { state ->
                    state.copy(
                        isLoading = state.isFetchingPlans,
                        errorMessage = if (state.isFetchingPlans) state.errorMessage else res.message
                    )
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
            _uiState.update {
                it.copy(
                    isFetchingPlans = false,
                    errorMessage = "Enter a valid 10-digit Indian mobile number (starts with 6–9)."
                )
            }
            return
        }
        fetchPlansJob?.cancel()
        fetchPlansJob = viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    isLoading = true,
                    isFetchingPlans = true,
                    mobilePlansResult = state.mobilePlansResult?.takeIf { it.number == cleanNumber },
                    errorMessage = null,
                    bannerMessage = null
                )
            }
            when (val res = repository.getMobilePlans(cleanNumber, _uiState.value.selectedOperator?.operatorId)) {
                is Merchant247Result.Success -> _uiState.update { state ->
                    val detectedOp = res.data.operatorName?.takeIf { it.isNotBlank() }?.let { opName ->
                        state.operators.firstOrNull { it.operatorName.contains(opName, ignoreCase = true) }
                    }
                    state.copy(
                        isLoading = false,
                        isFetchingPlans = false,
                        mobilePlansResult = res.data,
                        selectedOperator = detectedOp ?: state.selectedOperator,
                        bannerMessage = if (res.data.plans.isNotEmpty()) {
                            "Loaded ${res.data.plans.size} plans for $cleanNumber"
                        } else {
                            null
                        }
                    )
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, isFetchingPlans = false, errorMessage = res.message)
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
        val pending = PendingProviderPayment.MobileRecharge(
            operatorId = operator.operatorId,
            operatorName = operator.operatorName,
            operatorLogoUrl = operator.logoUrl,
            number = number.trim(),
            amount = amount,
            regionCode = resolvedRegion
        )
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, bannerMessage = null) }
            executePaymentWithWalletCheck(pending)
        }
    }

    // --- Online BBPS ---

    fun loadBbpsCategories(preferredHint: String? = _uiState.value.pendingBbpsCategoryHint) {
        bbpsCategoriesJob?.cancel()
        bbpsCategoriesJob = viewModelScope.launch {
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
        bbpsInfoJob?.cancel()
        _uiState.update {
            it.copy(
                selectedBbpsCategory = category,
                bbpsBillersNextCursor = null,
                selectedBbpsBiller = null,
                bbpsBillerInfo = null,
                bbpsFetchResult = null,
                lastBbpsPaymentResult = null,
                prefillConsumerNumber = "",
                prefillSavedParams = emptyMap(),
                prefillAmountText = "",
                autoFetchOnBillerReady = false,
                errorMessage = null
            )
        }
        loadBbpsBillers(category.id, null)
    }

    fun clearSelectedBbpsBiller() {
        bbpsInfoJob?.cancel()
        _uiState.update {
            it.copy(
                isLoading = false,
                selectedBbpsBiller = null,
                bbpsBillerInfo = null,
                bbpsFetchResult = null,
                lastBbpsPaymentResult = null,
                prefillConsumerNumber = "",
                prefillSavedParams = emptyMap(),
                prefillAmountText = "",
                autoFetchOnBillerReady = false,
                errorMessage = null,
                bannerMessage = null
            )
        }
    }

    fun switchToBbpsBillerPreservingInputs(
        targetBiller: BbpsBiller,
        mobileNumber: String,
        currentParams: Map<String, String>
    ) {
        val cleanParams = currentParams
            .mapNotNull { (k, v) ->
                val tk = k.trim()
                val tv = v.trim()
                if (tk.isNotBlank() && tv.isNotBlank()) tk to tv else null
            }
            .toMap()
        val primaryAccount = cleanParams.entries.firstOrNull { (key, value) ->
            val keyLower = key.lowercase(Locale.US)
            !BbpsBillHelpers.isMobileParamSpec(BbpsInputParamSpec(key)) &&
                !keyLower.contains("dob") &&
                !keyLower.contains("birth") &&
                !keyLower.contains("date") &&
                value.isNotBlank()
        }?.value.orEmpty()
        val cleanMobile = mobileNumber.trim()
        _uiState.update { state ->
            state.copy(
                prefillConsumerNumber = primaryAccount.ifBlank { state.prefillConsumerNumber },
                prefillSavedParams = cleanParams,
                prefillMobileNumber = cleanMobile.ifBlank { state.prefillMobileNumber },
                autoFetchOnBillerReady = false
            )
        }
        selectBbpsBiller(targetBiller)
    }

    fun loadBbpsBillers(
        categoryId: Int? = _uiState.value.selectedBbpsCategory?.id,
        search: String? = null,
        appendCursor: String? = null
    ) {
        val isAppending = !appendCursor.isNullOrBlank()
        if (!isAppending) {
            bbpsBillersJob?.cancel()
        }
        bbpsBillersJob = viewModelScope.launch {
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
                    val savedMatch = if (matchedBiller == null && !pendingId.isNullOrBlank()) {
                        savedBillers.value.firstOrNull { it.billerId.equals(pendingId, ignoreCase = true) }
                    } else null
                    val fallbackDirectBiller = if (matchedBiller == null && !pendingId.isNullOrBlank() && !isAppending) {
                        BbpsBiller(
                            billerId = pendingId,
                            billerName = savedMatch?.billerName?.ifBlank { pendingId } ?: pendingId,
                            categoryName = savedMatch?.categoryLabel?.ifBlank { _uiState.value.selectedBbpsCategory?.name.orEmpty() }
                                ?: _uiState.value.selectedBbpsCategory?.name.orEmpty(),
                            logoUrl = savedMatch?.logoUrl.orEmpty()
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
        bbpsInfoJob?.cancel()
        val cacheKey = biller.billerId.trim().uppercase(Locale.US)
        val cachedInfo = billerInfoCache[cacheKey]
        _uiState.update {
            it.copy(
                selectedBbpsBiller = biller,
                bbpsBillerInfo = cachedInfo,
                bbpsFetchResult = null,
                lastBbpsPaymentResult = null,
                errorMessage = null,
                bannerMessage = null
            )
        }
        fun applyBillerInfo(info: BbpsBillerInfo) {
            val state = _uiState.value
            val enrichedLogoUrl = biller.logoUrl.ifBlank { info.logoUrl }
            val resolvedBiller = if (
                info.billerName.isNotBlank() &&
                (biller.billerName.isBlank() || biller.billerName.equals(biller.billerId, ignoreCase = true))
            ) {
                biller.copy(
                    billerName = info.billerName,
                    isAdhoc = info.billerAdhoc,
                    logoUrl = enrichedLogoUrl
                )
            } else {
                biller.copy(
                    isAdhoc = info.billerAdhoc,
                    logoUrl = enrichedLogoUrl
                )
            }
            _uiState.update {
                it.copy(
                    isLoading = false,
                    selectedBbpsBiller = resolvedBiller,
                    bbpsBillerInfo = info,
                    autoFetchOnBillerReady = false
                )
            }
            // Auto-fetch live bill immediately if ALL required params (including multi-param Credit Cards
            // such as HDFC/HSBC Mobile + Last 4 digits) can be resolved cleanly.
            if (info.isFetchSupported &&
                state.autoFetchOnBillerReady &&
                (state.prefillConsumerNumber.isNotBlank() || state.prefillSavedParams.isNotEmpty())
            ) {
                val mobile = state.prefillMobileNumber.ifBlank { state.userDefaultMobile }
                if (Merchant247Validators.isValidTenDigitMobile(mobile)) {
                    val mapped = BbpsBillHelpers.buildBbpsParams(
                        specs = info.inputParams,
                        savedParams = state.prefillSavedParams,
                        primaryAccount = state.prefillConsumerNumber,
                        mobileNumber = mobile,
                        categoryHint = biller.categoryName.ifBlank { state.selectedBbpsCategory?.name.orEmpty() },
                        billerName = biller.billerName
                    )
                    if (mapped.isNotEmpty() && BbpsBillHelpers.missingRequiredParams(info.inputParams, mapped).isEmpty()) {
                        fetchBbpsBill(mobile, mapped)
                    }
                }
            }
        }

        if (cachedInfo != null) {
            applyBillerInfo(cachedInfo)
            return
        }

        bbpsInfoJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            when (val res = repository.getBbpsBillerInfo(biller.billerId)) {
                is Merchant247Result.Success -> {
                    billerInfoCache[cacheKey] = res.data
                    applyBillerInfo(res.data)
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
        val categoryHint = biller.categoryName.ifBlank { _uiState.value.selectedBbpsCategory?.name.orEmpty() }
        val normalizedParams = BbpsFieldCatalog.normalizeParams(specs, params, categoryHint, biller.billerName)
        Merchant247Validators.validateBbpsInputParams(
            specs = specs,
            params = normalizedParams,
            categoryHint = categoryHint,
            billerName = biller.billerName
        )?.let { validationError ->
            _uiState.update { it.copy(errorMessage = validationError) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, bannerMessage = null) }
            when (val res = repository.fetchBbpsBill(biller.billerId, mobileNumber, normalizedParams)) {
                is Merchant247Result.Success -> {
                    val fetched = res.data
                    // Persist verified BBPS biller from real API response so it appears under Your Billers
                    val savedRecord = rememberBbpsBillerFromParams(
                        biller = biller,
                        mobileNumber = mobileNumber,
                        params = normalizedParams,
                        customerName = fetched.customerName,
                        amount = fetched.billAmount,
                        dueDate = fetched.dueDate
                    )
                    val dueAmount = fetched.billAmount ?: 0.0
                    val primaryAccount = normalizedParams.entries.firstOrNull { it.value.isNotBlank() }?.value?.trim().orEmpty()
                    val primaryParamName = normalizedParams.entries.firstOrNull { it.value.isNotBlank() }?.key ?: "Consumer Number"
                    val normalizedMobile = HistoricalBillerExtractor.normalizeIndianMobile(mobileNumber)
                    val banner = if (fetched.billAmount != null && fetched.billAmount <= 0.0) {
                        "No outstanding bill amount is due right now."
                    } else {
                        "Bill ready for ${fetched.customerName.ifBlank { biller.billerName }}."
                    }
                    _uiState.update { state ->
                        val normAccount = BbpsBillHelpers.normalizeAccountKey(primaryAccount)
                        val withoutThis = state.prefetchedBills.filterNot {
                            it.billerId.equals(biller.billerId, ignoreCase = true) &&
                                BbpsBillHelpers.normalizeAccountKey(it.accountNumber) == normAccount
                        }
                        val isRecharge = savedRecord?.isRechargeBased == true ||
                            BbpsBillHelpers.isRechargeBased(
                                brand = savedRecord?.brand,
                                categoryLabel = savedRecord?.categoryLabel ?: biller.categoryName,
                                billerName = biller.billerName
                            )
                        val updatedPrefetched = if (!isRecharge && dueAmount > 0.0 && fetched.requestId.isNotBlank() && savedRecord != null) {
                            listOf(
                                PrefetchedBillItem(
                                    billerRecordId = savedRecord.id,
                                    billerId = biller.billerId,
                                    billerName = biller.billerName.ifBlank { savedRecord.billerName },
                                    categoryLabel = savedRecord.categoryLabel,
                                    accountNumber = primaryAccount,
                                    paramName = primaryParamName,
                                    allParams = normalizedParams.filterValues { it.isNotBlank() },
                                    mobileNumber = normalizedMobile,
                                    customerName = fetched.customerName,
                                    billAmount = dueAmount,
                                    dueDate = Merchant247Validators.sanitizeBillDate(fetched.dueDate),
                                    billNumber = fetched.billNumber,
                                    requestId = fetched.requestId,
                                    brand = savedRecord.brand,
                                    logoUrl = biller.logoUrl.ifBlank { savedRecord.logoUrl },
                                    isAdhoc = billerInfo?.billerAdhoc == true,
                                    rawBillerResponseJson = fetched.rawBillerResponseJson,
                                    rawAdditionalInfoJson = fetched.rawAdditionalInfoJson
                                )
                            ) + withoutThis
                        } else {
                            withoutThis
                        }
                        val updatedStatuses = if (savedRecord != null) {
                            state.billerFetchStatuses - savedRecord.id
                        } else state.billerFetchStatuses
                        state.copy(
                            isLoading = false,
                            bbpsFetchResult = fetched,
                            prefetchedBills = Merchant247Validators.sortPrefetchedBillsByDueDate(
                                updatedPrefetched,
                                excludeRechargeBased = true
                            ),
                            billerFetchStatuses = updatedStatuses,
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
        val categoryHint = _uiState.value.selectedBbpsCategory?.name ?: biller.categoryName
        val normalizedParams = BbpsFieldCatalog.normalizeParams(specs, params, categoryHint, biller.billerName)
        Merchant247Validators.validateBbpsInputParams(
            specs = specs,
            params = normalizedParams,
            categoryHint = categoryHint,
            billerName = biller.billerName
        )?.let { validationError ->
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
        val pending = PendingProviderPayment.BbpsBill(
            billerAdhoc = isAdhoc,
            billerId = biller.billerId,
            billerName = biller.billerName,
            categoryHintName = categoryHint,
            billerLogoUrl = biller.logoUrl,
            mobileNumber = mobileNumber.trim(),
            requestId = requestId,
            amount = amount,
            customerPan = customerPan,
            params = normalizedParams,
            customerName = fetch?.customerName.orEmpty(),
            dueDate = fetch?.dueDate.orEmpty(),
            rawBillerResponseJson = fetch?.rawBillerResponseJson,
            rawAdditionalInfoJson = fetch?.rawAdditionalInfoJson
        )

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, bannerMessage = null) }
            executePaymentWithWalletCheck(pending)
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
        val cleanParams = params.filter { it.key.isNotBlank() && it.value.isNotBlank() }
        val primaryEntry = cleanParams.entries.firstOrNull {
            !BbpsBillHelpers.isMobileParamSpec(BbpsInputParamSpec(it.key))
        } ?: cleanParams.entries.firstOrNull() ?: return null
        val categoryHint = _uiState.value.selectedBbpsCategory?.name ?: biller.categoryName
        val inferredBrand = HistoricalBillerExtractor.inferBrandFromText("${biller.billerName} $categoryHint")
            ?: when {
                biller.billerName.contains("fastag", ignoreCase = true) ||
                    categoryHint.contains("fastag", ignoreCase = true) -> SavedBillerBrand.FASTAG
                biller.billerName.contains("credit", ignoreCase = true) ||
                    categoryHint.contains("credit", ignoreCase = true) -> SavedBillerBrand.CREDIT_CARD
                categoryHint.contains("dth", ignoreCase = true) -> SavedBillerBrand.DTH
                categoryHint.contains("water", ignoreCase = true) -> SavedBillerBrand.WATER
                categoryHint.contains("gas", ignoreCase = true) -> SavedBillerBrand.GAS
                categoryHint.contains("broadband", ignoreCase = true) -> SavedBillerBrand.BROADBAND
                categoryHint.contains("postpaid", ignoreCase = true) -> SavedBillerBrand.POSTPAID
                categoryHint.contains("insurance", ignoreCase = true) -> SavedBillerBrand.INSURANCE
                categoryHint.contains("loan", ignoreCase = true) -> SavedBillerBrand.LOAN
                else -> SavedBillerBrand.OTHER
            }
        val effectiveBrand = if (inferredBrand == SavedBillerBrand.OTHER) SavedBillerBrand.ELECTRICITY else inferredBrand
        val record = BbpsBillHelpers.repairMisclassifiedBrand(
            SavedBillerRecord(
                nickname = customerName.ifBlank { biller.billerName }.take(24),
                categoryLabel = categoryHint.ifBlank { effectiveBrand.defaultCategory },
                accountNumber = primaryEntry.value.trim(),
                brand = effectiveBrand,
                bbpsCategoryHint = categoryHint.ifBlank { effectiveBrand.bbpsCategoryHint },
                billerId = biller.billerId,
                billerName = biller.billerName,
                paramName = primaryEntry.key,
                savedParams = cleanParams,
                customerMobile = HistoricalBillerExtractor.normalizeIndianMobile(mobileNumber),
                customerName = customerName,
                lastAmount = amount?.takeIf { it > 0.0 },
                lastDueDate = dueDate,
                logoUrl = biller.logoUrl,
                isNew = false,
                fromHistory = false,
                verifiedFromApi = true
            )
        )
        savedBillerStore.upsert(record)
        val normAcc = BbpsBillHelpers.normalizeAccountKey(record.accountNumber)
        return savedBillers.value.firstOrNull {
            (record.billerId.isNotBlank() &&
                it.billerId.equals(record.billerId, ignoreCase = true) &&
                BbpsBillHelpers.normalizeAccountKey(it.accountNumber) == normAcc) ||
                (BbpsBillHelpers.normalizeAccountKey(it.accountNumber) == normAcc && it.brand == record.brand)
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

    private fun normalizeAndValidateOfflineParams(
        provider: OfflineBbpsProvider,
        customerParams: List<Pair<String, String>>
    ): Pair<List<Pair<String, String>>, String?> {
        val rawSpecs = _uiState.value.offlineProviderParams?.customerParams.orEmpty()
        if (rawSpecs.isEmpty()) {
            val cleaned = customerParams.map { it.first.trim() to it.second.trim() }.filter { it.first.isNotBlank() && it.second.isNotBlank() }
            val err = if (cleaned.isEmpty()) "Enter the required consumer / service number." else null
            return cleaned to err
        }
        val catHint = provider.categoryName.ifBlank { _uiState.value.selectedOfflineCategory?.name.orEmpty() }
        val byName = customerParams.associate { it.first.trim() to it.second.trim() }
        val normalizedList = mutableListOf<Pair<String, String>>()
        val mappedByDisplayName = linkedMapOf<String, String>()
        val inputSpecs = rawSpecs.map { it.toBbpsInputParamSpec() }
        for (rawSpec in rawSpecs) {
            val spec = rawSpec.toBbpsInputParamSpec()
            val resolved = BbpsFieldCatalog.resolveField(spec, catHint, provider.name)
            val rawVal = (byName[rawSpec.name] ?: byName[spec.paramName]).orEmpty()
            val normVal = if (rawVal.isBlank()) {
                ""
            } else if (resolved.controlType == BbpsFieldControlType.DATE) {
                BbpsFieldCatalog.normalizeDateValue(rawVal, resolved)
            } else {
                BbpsFieldCatalog.sanitizeInput(rawVal, resolved)
            }
            if (normVal.isNotBlank()) {
                normalizedList.add(rawSpec.name to normVal)
                mappedByDisplayName[spec.paramName] = normVal
            }
        }
        val err = Merchant247Validators.validateBbpsInputParams(
            specs = inputSpecs,
            params = mappedByDisplayName,
            categoryHint = catHint,
            billerName = provider.name
        )
        return normalizedList to err
    }

    fun fetchOfflineBill(customerParams: List<Pair<String, String>>) {
        val provider = _uiState.value.selectedOfflineProvider
        if (provider == null) {
            _uiState.update { it.copy(errorMessage = "Select a biller first.") }
            return
        }
        val (normalizedParams, validationError) = normalizeAndValidateOfflineParams(provider, customerParams)
        if (validationError != null) {
            _uiState.update { it.copy(errorMessage = validationError) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, bannerMessage = null) }
            when (val res = repository.fetchOfflineBbpsBill(provider.id, normalizedParams)) {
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
        val (normalizedParams, validationError) = normalizeAndValidateOfflineParams(provider, customerParams)
        if (validationError != null) {
            _uiState.update { it.copy(errorMessage = validationError) }
            return
        }
        val amount = amountText.trim().toDoubleOrNull()
        if (amount == null || amount <= 0.0) {
            _uiState.update { it.copy(errorMessage = "Enter a valid bill amount.") }
            return
        }
        val referenceId = _uiState.value.offlineFetchResult?.referenceId
        val pending = PendingProviderPayment.OfflineBbpsBill(
            providerId = provider.id,
            providerName = provider.name,
            providerLogoUrl = provider.logoUrl,
            categoryHintName = _uiState.value.selectedOfflineCategory?.name ?: provider.categoryName,
            customerParams = normalizedParams,
            amount = amount,
            referenceId = referenceId,
            latitude = latitude.ifBlank { DEFAULT_LATITUDE },
            longitude = longitude.ifBlank { DEFAULT_LONGITUDE }
        )
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, bannerMessage = null) }
            executePaymentWithWalletCheck(pending)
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
        val quoteAmount = _uiState.value.cibilQuote?.totalDebitAmountRupees ?: 0.0
        val pending = PendingProviderPayment.CibilReport(
            request = request,
            amount = quoteAmount
        )
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, bannerMessage = null) }
            executePaymentWithWalletCheck(pending)
        }
    }

    // --- Local UPI App Checkout, Wallet Funding & Automatic Provider Execution ---

    fun openWalletAddMoneySheet(suggestedAmount: Double = 500.0) {
        val currentBalance = _uiState.value.walletBalance?.availableAmount ?: 0.0
        val cleanAmount = suggestedAmount.coerceAtLeast(1.0)
        _uiState.update {
            it.copy(
                errorMessage = null,
                upiCheckoutSession = UpiWalletCheckoutSession(
                    pendingPayment = PendingProviderPayment.WalletTopUpOnly(cleanAmount),
                    currentWalletBalance = currentBalance,
                    shortfallAmount = cleanAmount,
                    selectedTopUpAmount = cleanAmount,
                    stage = UpiCheckoutStage.SELECTING_APP
                )
            )
        }
        fetchWalletBalanceSilently()
    }

    fun selectUpiTopUpAmount(amount: Double) {
        val session = _uiState.value.upiCheckoutSession ?: return
        val cleanAmount = amount.coerceAtLeast(session.shortfallAmount.coerceAtLeast(1.0))
        _uiState.update {
            it.copy(
                upiCheckoutSession = session.copy(
                    selectedTopUpAmount = cleanAmount,
                    errorMessage = null
                )
            )
        }
    }

    fun selectCheckoutPaymentMethod(method: CheckoutPaymentMethod) {
        val session = _uiState.value.upiCheckoutSession ?: return
        if (ConvenienceFeeCatalog.isMethodBlockedForPayment(method, session.pendingPayment)) {
            _uiState.update {
                it.copy(
                    upiCheckoutSession = session.copy(
                        errorMessage = "Credit Card bill payments cannot be funded via another Credit Card. Choose UPI (FREE) or Debit Card."
                    )
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                upiCheckoutSession = session.copy(
                    selectedPaymentMethod = method,
                    errorMessage = null
                )
            )
        }
    }

    fun dismissUpiCheckoutSession() {
        _uiState.update {
            it.copy(
                isLoading = false,
                payingBillId = null,
                upiCheckoutSession = null
            )
        }
    }

    fun launchUpiWalletPayment() {
        val session = _uiState.value.upiCheckoutSession ?: return
        if (ConvenienceFeeCatalog.isMethodBlockedForPayment(session.selectedPaymentMethod, session.pendingPayment)) {
            _uiState.update { state ->
                state.copy(
                    upiCheckoutSession = state.upiCheckoutSession?.copy(
                        errorMessage = "Credit Card bill payments cannot be funded via another Credit Card. Choose UPI (FREE) or Debit Card."
                    )
                )
            }
            return
        }
        val topUpAmount = session.selectedTopUpAmount.coerceAtLeast(1.0)
        val selectedMethod = session.selectedPaymentMethod
        val serviceType = when (session.pendingPayment) {
            is PendingProviderPayment.MobileRecharge,
            is PendingProviderPayment.QuickRepeatRecharge -> "mobile_recharge"
            is PendingProviderPayment.BbpsBill,
            is PendingProviderPayment.PrefetchedBill -> "bbps"
            is PendingProviderPayment.OfflineBbpsBill -> "offline_bbps"
            is PendingProviderPayment.CibilReport -> "cibil"
            is PendingProviderPayment.WalletTopUpOnly -> "wallet_topup"
        }
        val note = when (session.pendingPayment) {
            is PendingProviderPayment.WalletTopUpOnly -> "FinMoney Pay Wallet Top-Up"
            else -> "Wallet Load • ${session.pendingPayment.displayTitle}".take(72)
        }

        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    upiCheckoutSession = state.upiCheckoutSession?.copy(
                        stage = UpiCheckoutStage.LAUNCHING_UPI_APP,
                        errorMessage = null,
                        statusMessage = "Connecting securely to Razorpay..."
                    )
                )
            }
            val currentUser = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
            val customerPhone = _uiState.value.userDefaultMobile
            val customerName = _uiState.value.userDefaultName.ifBlank { currentUser?.displayName.orEmpty() }
            val customerEmail = currentUser?.email.orEmpty()

            when (
                val orderRes = repository.initiateWalletUpiTopUp(
                    amount = topUpAmount,
                    serviceType = serviceType,
                    note = note,
                    customerPhone = customerPhone,
                    customerName = customerName,
                    customerEmail = customerEmail,
                    paymentMethod = selectedMethod
                )
            ) {
                is Merchant247Result.Success -> {
                    val order = orderRes.data
                    _uiState.update { state ->
                        state.copy(
                            upiCheckoutSession = state.upiCheckoutSession?.copy(
                                stage = UpiCheckoutStage.LAUNCHING_UPI_APP,
                                activeOrder = order,
                                isUpiConfigMissing = false,
                                statusMessage = "Opening Razorpay secure checkout..."
                            )
                        )
                    }
                    val openResult = RazorpayCheckoutBridge.openCheckout(
                        order = order,
                        customerName = customerName,
                        customerEmail = customerEmail,
                        customerPhone = customerPhone,
                        callback = object : RazorpayCheckoutBridge.ResultCallback {
                            override fun onSuccess(
                                razorpayPaymentId: String,
                                razorpayOrderId: String,
                                razorpaySignature: String
                            ) {
                                handleRazorpayCheckoutSuccess(
                                    order = order,
                                    razorpayPaymentId = razorpayPaymentId,
                                    razorpayOrderId = razorpayOrderId,
                                    razorpaySignature = razorpaySignature
                                )
                            }

                            override fun onError(code: Int, description: String) {
                                handleRazorpayCheckoutError(order = order, code = code, description = description)
                            }
                        }
                    )
                    if (openResult.isFailure) {
                        handleUpiAppLaunchError(
                            openResult.exceptionOrNull()?.localizedMessage ?: "Unable to open Razorpay checkout."
                        )
                    }
                }
                is Merchant247Result.Error -> {
                    _uiState.update { state ->
                        state.copy(
                            upiCheckoutSession = state.upiCheckoutSession?.copy(
                                stage = UpiCheckoutStage.SELECTING_APP,
                                isUpiConfigMissing = orderRes.isConfigMissing,
                                statusMessage = null,
                                errorMessage = orderRes.message
                            )
                        )
                    }
                }
            }
        }
    }

    fun handleRazorpayCheckoutSuccess(
        order: UpiPaymentOrder,
        razorpayPaymentId: String,
        razorpayOrderId: String,
        razorpaySignature: String
    ) {
        val latestSession = _uiState.value.upiCheckoutSession ?: return
        verifyUpiAndCompletePendingPayment(
            session = latestSession,
            order = order,
            callback = UpiCallbackResult.RazorpaySuccess(
                txnRef = order.txnRef,
                razorpayOrderId = razorpayOrderId.ifBlank { order.razorpayOrderId },
                razorpayPaymentId = razorpayPaymentId,
                razorpaySignature = razorpaySignature
            )
        )
    }

    fun handleRazorpayCheckoutError(
        order: UpiPaymentOrder,
        code: Int,
        description: String
    ) {
        val latestSession = _uiState.value.upiCheckoutSession ?: return
        if (code == com.razorpay.Checkout.PAYMENT_CANCELED) {
            recoverGatewayOrderAfterReturn(
                session = latestSession,
                order = order,
                callback = UpiCallbackResult.Cancelled(description)
            )
        } else {
            _uiState.update { state ->
                state.copy(
                    upiCheckoutSession = state.upiCheckoutSession?.copy(
                        stage = UpiCheckoutStage.FAILED,
                        lastCallback = UpiCallbackResult.Failed(description, code.toString()),
                        statusMessage = null,
                        errorMessage = description
                    )
                )
            }
        }
    }

    fun handleUpiAppLaunchError(message: String) {
        _uiState.update { state ->
            state.copy(
                upiCheckoutSession = state.upiCheckoutSession?.copy(
                    stage = UpiCheckoutStage.FAILED,
                    statusMessage = null,
                    errorMessage = message
                )
            )
        }
    }

    private fun recoverGatewayOrderAfterReturn(
        session: UpiWalletCheckoutSession,
        order: UpiPaymentOrder,
        callback: UpiCallbackResult.Cancelled
    ) {
        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    upiCheckoutSession = state.upiCheckoutSession?.copy(
                        stage = UpiCheckoutStage.VERIFYING_WALLET,
                        lastCallback = callback,
                        statusMessage = "Checking payment status with Razorpay...",
                        errorMessage = null
                    )
                )
            }
            val requiredAmount = when (val p = session.pendingPayment) {
                is PendingProviderPayment.WalletTopUpOnly -> order.amount
                else -> p.amount
            }
            when (val statusRes = repository.checkWalletUpiOrderStatus(order, requiredAmount)) {
                is Merchant247Result.Success -> {
                    val data = statusRes.data
                    data.wallet?.let { w -> _uiState.update { it.copy(walletBalance = w) } }
                    if (data.paymentVerified) {
                        verifyUpiAndCompletePendingPayment(
                            session = session,
                            order = order,
                            callback = UpiCallbackResult.Success(
                                txnRef = data.txnRef,
                                upiTxnId = data.upiTxnId,
                                approvalRef = data.approvalRef,
                                responseCode = "00",
                                rawResponse = ""
                            )
                        )
                    } else {
                        _uiState.update { state ->
                            state.copy(
                                upiCheckoutSession = state.upiCheckoutSession?.copy(
                                    stage = UpiCheckoutStage.SELECTING_APP,
                                    lastCallback = callback,
                                    statusMessage = null,
                                    errorMessage = "Payment was not completed (${data.orderStatus.ifBlank { "CANCELLED" }}). Retry below or tap Check Status if money was debited."
                                )
                            )
                        }
                    }
                }
                is Merchant247Result.Error -> {
                    _uiState.update { state ->
                        state.copy(
                            upiCheckoutSession = state.upiCheckoutSession?.copy(
                                stage = UpiCheckoutStage.SELECTING_APP,
                                lastCallback = callback,
                                statusMessage = null,
                                errorMessage = callback.message
                            )
                        )
                    }
                }
            }
        }
    }

    private fun verifyUpiAndCompletePendingPayment(
        session: UpiWalletCheckoutSession,
        order: UpiPaymentOrder,
        callback: UpiCallbackResult
    ) {
        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    upiCheckoutSession = state.upiCheckoutSession?.copy(
                        stage = UpiCheckoutStage.VERIFYING_WALLET,
                        lastCallback = callback,
                        statusMessage = "Verifying payment with Razorpay & updating wallet...",
                        errorMessage = null
                    )
                )
            }

            val requiredAmount = when (val p = session.pendingPayment) {
                is PendingProviderPayment.WalletTopUpOnly -> order.amount
                else -> p.amount
            }

            var lastConfirm: UpiWalletConfirmResult? = null
            var confirmError: String? = null
            val maxVerifyAttempts = 3
            for (attempt in 1..maxVerifyAttempts) {
                when (
                    val res = repository.confirmWalletUpiTopUpAndVerify(
                        order = order,
                        callback = callback,
                        requiredAmountForExecution = requiredAmount
                    )
                ) {
                    is Merchant247Result.Success -> {
                        lastConfirm = res.data
                        res.data.wallet?.let { w ->
                            _uiState.update { it.copy(walletBalance = w) }
                        }
                        if (res.data.walletFunded) break
                    }
                    is Merchant247Result.Error -> {
                        confirmError = res.message
                        break
                    }
                }
                if (attempt < maxVerifyAttempts) {
                    delay(900L)
                }
            }

            if (confirmError != null) {
                val isFailed = lastConfirm?.orderStatus in setOf("EXPIRED", "TERMINATED", "FAILED")
                _uiState.update { state ->
                    state.copy(
                        upiCheckoutSession = state.upiCheckoutSession?.copy(
                            stage = if (isFailed) UpiCheckoutStage.FAILED else UpiCheckoutStage.AWAITING_WALLET_SETTLEMENT,
                            errorMessage = confirmError
                        )
                    )
                }
                return@launch
            }

            val confirm = lastConfirm
            if (confirm != null && !confirm.paymentVerified) {
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        payingBillId = null,
                        upiCheckoutSession = state.upiCheckoutSession?.copy(
                            stage = UpiCheckoutStage.AWAITING_WALLET_SETTLEMENT,
                            lastCallback = callback,
                            statusMessage = "Payment status: ${confirm.orderStatus.ifBlank { "PENDING" }}. Complete checkout in Razorpay or tap Check Payment Status once debited.",
                            errorMessage = null
                        )
                    )
                }
                return@launch
            }

            val latestBalance = confirm?.availableBalance ?: _uiState.value.walletBalance?.availableAmount ?: 0.0
            val pending = session.pendingPayment
            val refLabel = confirm?.utr?.takeIf { it.isNotBlank() }
                ?: confirm?.upiTxnId?.takeIf { it.isNotBlank() }
                ?: (callback as? UpiCallbackResult.RazorpaySuccess)?.razorpayPaymentId?.takeIf { it.isNotBlank() }
                ?: (callback as? UpiCallbackResult.Success)?.upiTxnId?.takeIf { it.isNotBlank() }
                ?: order.txnRef

            if (pending is PendingProviderPayment.WalletTopUpOnly) {
                if (confirm?.walletFunded == true) {
                    _uiState.update { state ->
                        state.copy(
                            upiCheckoutSession = null,
                            bannerMessage = "₹${String.format(Locale.US, "%.2f", order.amount)} added to wallet via Razorpay!"
                        )
                    }
                } else {
                    _uiState.update { state ->
                        state.copy(
                            upiCheckoutSession = state.upiCheckoutSession?.copy(
                                stage = UpiCheckoutStage.AWAITING_WALLET_SETTLEMENT,
                                currentWalletBalance = latestBalance,
                                statusMessage = "Payment confirmed (Ref $refLabel). Tap Refresh Balance once your Merchant247 wallet reflects ₹${String.format(Locale.US, "%.2f", order.amount)}.",
                                errorMessage = null
                            )
                        )
                    }
                }
                return@launch
            }

            if (confirm?.walletFunded == true) {
                _uiState.update { state ->
                    state.copy(
                        isLoading = true,
                        upiCheckoutSession = state.upiCheckoutSession?.copy(
                            stage = UpiCheckoutStage.COMPLETING_PROVIDER_PAYMENT,
                            currentWalletBalance = latestBalance,
                            statusMessage = "Wallet funded! Completing ${pending.displayTitle} with provider..."
                        )
                    )
                }
                executeProviderPayment(pending, fromUpiRetry = true)
            } else {
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        payingBillId = null,
                        upiCheckoutSession = state.upiCheckoutSession?.copy(
                            stage = UpiCheckoutStage.AWAITING_WALLET_SETTLEMENT,
                            currentWalletBalance = latestBalance,
                            lastCallback = if (confirm != null && confirm.paymentVerified) {
                                UpiCallbackResult.Success(
                                    txnRef = confirm.txnRef,
                                    upiTxnId = refLabel,
                                    approvalRef = confirm.approvalRef,
                                    responseCode = "00",
                                    rawResponse = ""
                                )
                            } else callback,
                            statusMessage = "Payment confirmed (Ref $refLabel). Waiting for wallet settlement to reflect ₹${String.format(Locale.US, "%.2f", requiredAmount)} before completing payment.",
                            errorMessage = null
                        )
                    )
                }
            }
        }
    }

    fun retryPendingProviderPayment() {
        val session = _uiState.value.upiCheckoutSession ?: return
        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    upiCheckoutSession = state.upiCheckoutSession?.copy(
                        stage = UpiCheckoutStage.VERIFYING_WALLET,
                        statusMessage = "Verifying Razorpay & wallet status...",
                        errorMessage = null
                    )
                )
            }

            val pending = session.pendingPayment
            val requiredAmount = when (pending) {
                is PendingProviderPayment.WalletTopUpOnly -> session.activeOrder?.amount ?: session.selectedTopUpAmount
                else -> pending.amount
            }

            val activeOrder = session.activeOrder
            if (activeOrder != null) {
                when (val pgStatus = repository.checkWalletUpiOrderStatus(activeOrder, requiredAmount)) {
                    is Merchant247Result.Success -> {
                        val res = pgStatus.data
                        res.wallet?.let { w -> _uiState.update { it.copy(walletBalance = w) } }
                        if (!res.paymentVerified) {
                            _uiState.update { state ->
                                state.copy(
                                    upiCheckoutSession = state.upiCheckoutSession?.copy(
                                        stage = UpiCheckoutStage.AWAITING_WALLET_SETTLEMENT,
                                        statusMessage = "Razorpay order is still ${res.orderStatus.ifBlank { "PENDING" }}. Complete authorization or retry once debited.",
                                        errorMessage = null
                                    )
                                )
                            }
                            return@launch
                        }
                    }
                    is Merchant247Result.Error -> {
                        _uiState.update { state ->
                            state.copy(
                                upiCheckoutSession = state.upiCheckoutSession?.copy(
                                    stage = UpiCheckoutStage.AWAITING_WALLET_SETTLEMENT,
                                    errorMessage = pgStatus.message
                                )
                            )
                        }
                        return@launch
                    }
                }
            }

            val walletRes = repository.getWalletBalance()
            if (walletRes is Merchant247Result.Success) {
                _uiState.update { it.copy(walletBalance = walletRes.data) }
            }
            val avail = (walletRes as? Merchant247Result.Success)?.data?.availableAmount
                ?: _uiState.value.walletBalance?.availableAmount
                ?: 0.0
            if (pending is PendingProviderPayment.WalletTopUpOnly) {
                _uiState.update { state ->
                    state.copy(
                        upiCheckoutSession = if (avail > session.currentWalletBalance) null else state.upiCheckoutSession?.copy(
                            stage = UpiCheckoutStage.AWAITING_WALLET_SETTLEMENT,
                            currentWalletBalance = avail,
                            statusMessage = "Current Merchant247 wallet balance: ₹${String.format(Locale.US, "%.2f", avail)}."
                        ),
                        bannerMessage = if (avail > session.currentWalletBalance) {
                            "Wallet balance updated to ₹${String.format(Locale.US, "%.2f", avail)}!"
                        } else null
                    )
                }
                return@launch
            }

            if (walletRes is Merchant247Result.Success && avail + 0.001 < pending.amount) {
                val newShortfall = (pending.amount - avail).coerceAtLeast(1.0)
                _uiState.update { state ->
                    state.copy(
                        upiCheckoutSession = state.upiCheckoutSession?.copy(
                            stage = UpiCheckoutStage.AWAITING_WALLET_SETTLEMENT,
                            currentWalletBalance = avail,
                            shortfallAmount = newShortfall,
                            selectedTopUpAmount = newShortfall,
                            errorMessage = "Wallet balance is ₹${String.format(Locale.US, "%.2f", avail)} (needs ₹${String.format(Locale.US, "%.2f", pending.amount)})."
                        )
                    )
                }
                return@launch
            }

            _uiState.update { state ->
                state.copy(
                    isLoading = true,
                    upiCheckoutSession = state.upiCheckoutSession?.copy(
                        stage = UpiCheckoutStage.COMPLETING_PROVIDER_PAYMENT,
                        currentWalletBalance = avail,
                        statusMessage = "Completing ${pending.displayTitle} with provider..."
                    )
                )
            }
            executeProviderPayment(pending, fromUpiRetry = true)
        }
    }

    private suspend fun executePaymentWithWalletCheck(pending: PendingProviderPayment) {
        if (pending.amount > 0.0) {
            when (val walletRes = repository.getWalletBalance()) {
                is Merchant247Result.Success -> {
                    val wallet = walletRes.data
                    _uiState.update { it.copy(walletBalance = wallet) }
                    if (wallet.availableAmount + 0.001 < pending.amount) {
                        openUpiCheckoutSession(pending, wallet.availableAmount)
                        return
                    }
                }
                is Merchant247Result.Error -> Unit
            }
        }
        executeProviderPayment(pending, fromUpiRetry = false)
    }

    private fun openUpiCheckoutSession(pending: PendingProviderPayment, availableBalance: Double) {
        val neededTotal = if (pending.amount > 0.0) pending.amount else 50.0
        val shortfall = (neededTotal - availableBalance).coerceAtLeast(1.0)
        _uiState.update {
            it.copy(
                isLoading = false,
                payingBillId = null,
                errorMessage = null,
                upiCheckoutSession = UpiWalletCheckoutSession(
                    pendingPayment = pending,
                    currentWalletBalance = availableBalance,
                    shortfallAmount = shortfall,
                    selectedTopUpAmount = shortfall,
                    stage = UpiCheckoutStage.SELECTING_APP
                )
            )
        }
    }

    private suspend fun executeProviderPayment(
        pending: PendingProviderPayment,
        fromUpiRetry: Boolean
    ) {
        when (pending) {
            is PendingProviderPayment.MobileRecharge -> {
                when (
                    val res = repository.payMobileRecharge(
                        operatorId = pending.operatorId,
                        operatorName = pending.operatorName,
                        number = pending.number,
                        amount = pending.amount,
                        regionCode = pending.regionCode
                    )
                ) {
                    is Merchant247Result.Success -> {
                        val inferredBrand = HistoricalBillerExtractor.inferBrandFromText(pending.operatorName)
                            ?.takeIf { it.isMobileRecharge } ?: SavedBillerBrand.MOBILE_PREPAID
                        savedBillerStore.upsert(
                            SavedBillerRecord(
                                nickname = pending.operatorName,
                                categoryLabel = "Prepaid",
                                accountNumber = pending.number,
                                brand = inferredBrand,
                                bbpsCategoryHint = "Mobile",
                                customerMobile = pending.number,
                                lastAmount = pending.amount,
                                operatorId = pending.operatorId,
                                operatorName = pending.operatorName,
                                regionCode = pending.regionCode.orEmpty(),
                                logoUrl = pending.operatorLogoUrl,
                                isNew = false,
                                fromHistory = false,
                                verifiedFromApi = true
                            )
                        )
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                payingBillId = null,
                                upiCheckoutSession = null,
                                lastRechargeResult = res.data,
                                bannerMessage = if (res.data.status == Merchant247TxStatus.SUCCESS) {
                                    "Recharge of ₹${String.format(Locale.US, "%.0f", pending.amount)} successful!"
                                } else {
                                    "Recharge ${res.data.status.label}. ${res.message}".trim()
                                }
                            )
                        }
                        fetchWalletBalanceSilently()
                    }
                    is Merchant247Result.Error -> handleProviderExecutionError(pending, res, fromUpiRetry)
                }
            }

            is PendingProviderPayment.QuickRepeatRecharge -> {
                when (
                    val res = repository.payMobileRecharge(
                        operatorId = pending.operatorId,
                        operatorName = pending.operatorName,
                        number = pending.number,
                        amount = pending.amount,
                        regionCode = pending.biller.regionCode.takeIf { it.isNotBlank() }
                    )
                ) {
                    is Merchant247Result.Success -> {
                        savedBillerStore.upsert(
                            pending.biller.copy(
                                operatorId = pending.operatorId,
                                operatorName = pending.operatorName,
                                lastAmount = pending.amount,
                                isNew = false,
                                fromHistory = false,
                                verifiedFromApi = true
                            )
                        )
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                payingBillId = null,
                                upiCheckoutSession = null,
                                lastRechargeResult = res.data,
                                bannerMessage = if (res.data.status == Merchant247TxStatus.SUCCESS) {
                                    "Recharged ${pending.number} with ₹${String.format(Locale.US, "%.0f", pending.amount)}!"
                                } else {
                                    "Recharge submitted (${res.data.status.label}) for ${pending.number}."
                                }
                            )
                        }
                        fetchWalletBalanceSilently()
                    }
                    is Merchant247Result.Error -> handleProviderExecutionError(pending, res, fromUpiRetry)
                }
            }

            is PendingProviderPayment.BbpsBill -> {
                when (
                    val res = repository.payBbpsBill(
                        billerAdhoc = pending.billerAdhoc,
                        billerId = pending.billerId,
                        billerName = pending.billerName,
                        mobileNumber = pending.mobileNumber,
                        requestId = pending.requestId,
                        amount = pending.amount,
                        customerPan = pending.customerPan,
                        params = pending.params,
                        rawBillerResponseJson = pending.rawBillerResponseJson,
                        rawAdditionalInfoJson = pending.rawAdditionalInfoJson
                    )
                ) {
                    is Merchant247Result.Success -> {
                        rememberBbpsBillerFromParams(
                            biller = BbpsBiller(
                                billerId = pending.billerId,
                                billerName = pending.billerName,
                                categoryName = pending.categoryHintName,
                                isAdhoc = pending.billerAdhoc,
                                logoUrl = pending.billerLogoUrl
                            ),
                            mobileNumber = pending.mobileNumber,
                            params = pending.params,
                            customerName = pending.customerName,
                            amount = pending.amount,
                            dueDate = pending.dueDate
                        )
                        val paidAccount = pending.params.entries.firstOrNull { it.value.isNotBlank() }?.value?.trim().orEmpty()
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                payingBillId = null,
                                upiCheckoutSession = null,
                                lastBbpsPaymentResult = res.data,
                                prefetchedBills = it.prefetchedBills.filterNot { bill ->
                                    bill.billerId.equals(pending.billerId, ignoreCase = true) &&
                                        bill.accountNumber.equals(paidAccount, ignoreCase = true)
                                },
                                bannerMessage = if (res.data.isAsyncAccepted) {
                                    "Payment received and processing. You can check status anytime."
                                } else {
                                    "Bill payment ${res.data.status.label.lowercase()}!"
                                }
                            )
                        }
                        fetchWalletBalanceSilently()
                    }
                    is Merchant247Result.Error -> handleProviderExecutionError(pending, res, fromUpiRetry)
                }
            }

            is PendingProviderPayment.PrefetchedBill -> {
                val bill = pending.bill
                when (
                    val res = repository.payBbpsBill(
                        billerAdhoc = bill.isAdhoc,
                        billerId = bill.billerId,
                        billerName = bill.billerName,
                        mobileNumber = bill.mobileNumber,
                        requestId = bill.requestId,
                        amount = bill.billAmount,
                        customerPan = null,
                        params = bill.effectivePaymentParams(),
                        rawBillerResponseJson = bill.rawBillerResponseJson,
                        rawAdditionalInfoJson = bill.rawAdditionalInfoJson
                    )
                ) {
                    is Merchant247Result.Success -> {
                        _uiState.update { state ->
                            state.copy(
                                isLoading = false,
                                payingBillId = null,
                                upiCheckoutSession = null,
                                lastBbpsPaymentResult = res.data,
                                prefetchedBills = state.prefetchedBills.filterNot { it.billerRecordId == bill.billerRecordId },
                                bannerMessage = if (res.data.status == Merchant247TxStatus.SUCCESS) {
                                    "Paid ₹${String.format(Locale.US, "%.2f", bill.billAmount)} for ${bill.billerName}!"
                                } else {
                                    "Payment submitted (${res.data.status.label}) for ${bill.billerName}."
                                }
                            )
                        }
                        fetchWalletBalanceSilently()
                    }
                    is Merchant247Result.Error -> handleProviderExecutionError(pending, res, fromUpiRetry)
                }
            }

            is PendingProviderPayment.OfflineBbpsBill -> {
                when (
                    val res = repository.payOfflineBbpsBill(
                        providerId = pending.providerId,
                        providerName = pending.providerName,
                        customerParams = pending.customerParams,
                        amount = pending.amount,
                        referenceId = pending.referenceId,
                        latitude = pending.latitude,
                        longitude = pending.longitude
                    )
                ) {
                    is Merchant247Result.Success -> {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                payingBillId = null,
                                upiCheckoutSession = null,
                                lastOfflinePaymentResult = res.data,
                                bannerMessage = "Bill payment ${res.data.status.label.lowercase()}!"
                            )
                        }
                        fetchWalletBalanceSilently()
                    }
                    is Merchant247Result.Error -> handleProviderExecutionError(pending, res, fromUpiRetry)
                }
            }

            is PendingProviderPayment.CibilReport -> {
                when (val res = repository.fetchCibilReport(pending.request)) {
                    is Merchant247Result.Success -> {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                payingBillId = null,
                                upiCheckoutSession = null,
                                lastCibilResult = res.data,
                                bannerMessage = res.data.reportSummary
                            )
                        }
                        fetchWalletBalanceSilently()
                    }
                    is Merchant247Result.Error -> handleProviderExecutionError(pending, res, fromUpiRetry)
                }
            }

            is PendingProviderPayment.WalletTopUpOnly -> {
                _uiState.update { it.copy(isLoading = false, payingBillId = null, upiCheckoutSession = null) }
            }
        }
    }

    private suspend fun handleProviderExecutionError(
        pending: PendingProviderPayment,
        error: Merchant247Result.Error,
        fromUpiRetry: Boolean
    ) {
        if (repository.isInsufficientWalletBalanceError(error.message, error.httpCode)) {
            val walletRes = repository.getWalletBalance()
            val avail = (walletRes as? Merchant247Result.Success)?.data?.availableAmount
                ?: _uiState.value.walletBalance?.availableAmount
                ?: 0.0
            if (walletRes is Merchant247Result.Success) {
                _uiState.update { it.copy(walletBalance = walletRes.data) }
            }
            if (!fromUpiRetry) {
                openUpiCheckoutSession(pending, avail)
                return
            } else {
                val shortfall = (pending.amount - avail).coerceAtLeast(1.0)
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        payingBillId = null,
                        upiCheckoutSession = state.upiCheckoutSession?.copy(
                            stage = UpiCheckoutStage.AWAITING_WALLET_SETTLEMENT,
                            currentWalletBalance = avail,
                            shortfallAmount = shortfall,
                            selectedTopUpAmount = shortfall,
                            errorMessage = error.message
                        )
                    )
                }
                return
            }
        }

        _uiState.update { state ->
            state.copy(
                isLoading = false,
                payingBillId = null,
                upiCheckoutSession = if (fromUpiRetry) {
                    state.upiCheckoutSession?.copy(
                        stage = UpiCheckoutStage.FAILED,
                        errorMessage = error.message
                    )
                } else null,
                errorMessage = if (fromUpiRetry) null else error.message
            )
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
        private const val PREFETCH_TTL_MS = 10L * 60L * 1000L
        private const val PREFETCH_BILLER_TIMEOUT_MS = 12_000L
        private const val MAX_CONCURRENT_PREFETCH = 4
        private const val MAX_PREFETCH_BILLERS = 20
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
