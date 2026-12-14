package com.example.merchant247

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

data class Merchant247UiState(
    val isConfigured: Boolean = false,
    val isBackendProxyMode: Boolean = false,
    val missingConfigHints: List<String> = emptyList(),
    val activeService: Merchant247ServiceType? = null,
    val isLoading: Boolean = false,
    val bannerMessage: String? = null,
    val errorMessage: String? = null,

    // Wallet
    val walletBalance: Merchant247WalletBalance? = null,
    val isWalletLoading: Boolean = false,

    // Mobile Recharge
    val operators: List<MobileOperator> = emptyList(),
    val selectedOperator: MobileOperator? = null,
    val mobilePlansResult: MobilePlansResult? = null,
    val lastRechargeResult: MobileRechargePaymentResult? = null,

    // Online BBPS
    val bbpsCategories: List<BbpsCategory> = emptyList(),
    val selectedBbpsCategory: BbpsCategory? = null,
    val bbpsBillers: List<BbpsBiller> = emptyList(),
    val selectedBbpsBiller: BbpsBiller? = null,
    val bbpsBillerInfo: BbpsBillerInfo? = null,
    val bbpsFetchResult: BbpsBillFetchResult? = null,
    val lastBbpsPaymentResult: BbpsPaymentResult? = null,

    // High Commission BBPS (Offline BBPS)
    val offlineCategories: List<OfflineBbpsCategory> = emptyList(),
    val selectedOfflineCategory: OfflineBbpsCategory? = null,
    val offlineProviders: List<OfflineBbpsProvider> = emptyList(),
    val selectedOfflineProvider: OfflineBbpsProvider? = null,
    val offlineProviderParams: OfflineBbpsProviderParams? = null,
    val offlineFetchResult: OfflineBbpsBillFetchResult? = null,
    val lastOfflinePaymentResult: OfflineBbpsPaymentResult? = null,

    // CIBIL Report
    val cibilQuote: CibilQuote? = null,
    val lastCibilResult: CibilReportResult? = null
)

class Merchant247ViewModel(
    application: Application,
    private val repository: Merchant247Repository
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

    init {
        if (repository.config.isConfigured) {
            refreshWalletBalance()
        }
    }

    fun clearAlerts() {
        _uiState.update { it.copy(errorMessage = null, bannerMessage = null) }
    }

    fun openService(serviceType: Merchant247ServiceType) {
        _uiState.update {
            it.copy(
                activeService = serviceType,
                errorMessage = null,
                bannerMessage = null
            )
        }
        if (!repository.config.isConfigured) return
        when (serviceType) {
            Merchant247ServiceType.MOBILE_RECHARGE -> if (_uiState.value.operators.isEmpty()) loadMobileOperators()
            Merchant247ServiceType.BBPS -> if (_uiState.value.bbpsCategories.isEmpty()) loadBbpsCategories()
            Merchant247ServiceType.HIGH_COMMISSION_BBPS -> if (_uiState.value.offlineCategories.isEmpty()) loadOfflineCategories()
            Merchant247ServiceType.CIBIL_REPORT -> if (_uiState.value.cibilQuote == null) loadCibilQuote()
        }
    }

    fun closeService() {
        _uiState.update { it.copy(activeService = null, errorMessage = null, bannerMessage = null) }
    }

    fun refreshWalletBalance() {
        if (!repository.config.isConfigured) return
        viewModelScope.launch {
            _uiState.update { it.copy(isWalletLoading = true) }
            when (val res = repository.getWalletBalance()) {
                is Merchant247Result.Success -> _uiState.update {
                    it.copy(walletBalance = res.data, isWalletLoading = false)
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isWalletLoading = false, errorMessage = res.message)
                }
            }
        }
    }

    // --- Mobile Recharge ---

    fun loadMobileOperators() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.getMobileOperators()) {
                is Merchant247Result.Success -> _uiState.update {
                    it.copy(
                        isLoading = false,
                        operators = res.data,
                        selectedOperator = it.selectedOperator ?: res.data.firstOrNull()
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
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, bannerMessage = null) }
            when (val res = repository.getMobilePlans(mobileNumber)) {
                is Merchant247Result.Success -> _uiState.update {
                    it.copy(
                        isLoading = false,
                        mobilePlansResult = res.data,
                        bannerMessage = if (res.data.plans.isNotEmpty()) {
                            "Loaded ${res.data.plans.size} recharge plans."
                        } else {
                            res.message.ifBlank { "Plans lookup completed." }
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
            _uiState.update { it.copy(errorMessage = "Please select a mobile operator first.") }
            return
        }
        val amount = amountText.trim().toDoubleOrNull()
        if (amount == null) {
            _uiState.update { it.copy(errorMessage = "Enter a valid numeric recharge amount.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, bannerMessage = null) }
            when (
                val res = repository.payMobileRecharge(
                    operatorId = operator.operatorId,
                    operatorName = operator.operatorName,
                    number = number,
                    amount = amount,
                    regionCode = regionCode ?: _uiState.value.mobilePlansResult?.regionCode
                )
            ) {
                is Merchant247Result.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            lastRechargeResult = res.data,
                            bannerMessage = "Recharge status: ${res.data.status.label}. ${res.message}".trim()
                        )
                    }
                    refreshWalletBalance()
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = res.message)
                }
            }
        }
    }

    // --- Online BBPS ---

    fun loadBbpsCategories() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.getBbpsCategories()) {
                is Merchant247Result.Success -> {
                    val first = res.data.firstOrNull()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            bbpsCategories = res.data,
                            selectedBbpsCategory = first
                        )
                    }
                    if (first != null) loadBbpsBillers(first.id, null)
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
                selectedBbpsBiller = null,
                bbpsBillerInfo = null,
                bbpsFetchResult = null,
                errorMessage = null
            )
        }
        loadBbpsBillers(category.id, null)
    }

    fun loadBbpsBillers(categoryId: Int? = _uiState.value.selectedBbpsCategory?.id, search: String? = null) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.getBbpsBillers(categoryId = categoryId, search = search)) {
                is Merchant247Result.Success -> _uiState.update {
                    it.copy(isLoading = false, bbpsBillers = res.data)
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = res.message)
                }
            }
        }
    }

    fun selectBbpsBiller(biller: BbpsBiller) {
        _uiState.update {
            it.copy(
                selectedBbpsBiller = biller,
                bbpsBillerInfo = null,
                bbpsFetchResult = null,
                lastBbpsPaymentResult = null,
                errorMessage = null
            )
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            when (val res = repository.getBbpsBillerInfo(biller.billerId)) {
                is Merchant247Result.Success -> _uiState.update {
                    it.copy(isLoading = false, bbpsBillerInfo = res.data)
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
            _uiState.update { it.copy(errorMessage = "Select a BBPS biller first.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, bannerMessage = null) }
            when (val res = repository.fetchBbpsBill(biller.billerId, mobileNumber, params)) {
                is Merchant247Result.Success -> _uiState.update {
                    it.copy(
                        isLoading = false,
                        bbpsFetchResult = res.data,
                        bannerMessage = "Bill fetched successfully for ${res.data.customerName.ifBlank { biller.billerName }}."
                    )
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
            _uiState.update { it.copy(errorMessage = "Select a BBPS biller first.") }
            return
        }
        val amount = amountText.trim().toDoubleOrNull()
        if (amount == null) {
            _uiState.update { it.copy(errorMessage = "Enter a valid bill amount.") }
            return
        }
        val fetch = _uiState.value.bbpsFetchResult
        val requestId = fetch?.requestId?.ifBlank { manualRequestId } ?: manualRequestId
        val isAdhoc = _uiState.value.bbpsBillerInfo?.billerAdhoc ?: biller.isAdhoc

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
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            lastBbpsPaymentResult = res.data,
                            bannerMessage = if (res.data.isAsyncAccepted) {
                                "Payment accepted (202 Pending). Poll status for final settlement."
                            } else {
                                "BBPS payment status: ${res.data.status.label}."
                            }
                        )
                    }
                    refreshWalletBalance()
                }
                is Merchant247Result.Error -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = res.message)
                }
            }
        }
    }

    // --- High Commission BBPS (Offline BBPS) ---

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
            _uiState.update { it.copy(errorMessage = "Select a High Commission BBPS provider first.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, bannerMessage = null) }
            when (val res = repository.fetchOfflineBbpsBill(provider.id, customerParams)) {
                is Merchant247Result.Success -> _uiState.update {
                    it.copy(
                        isLoading = false,
                        offlineFetchResult = res.data,
                        bannerMessage = "Bill fetched for ${res.data.customerName.ifBlank { provider.name }}."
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
        latitude: String,
        longitude: String
    ) {
        val provider = _uiState.value.selectedOfflineProvider
        if (provider == null) {
            _uiState.update { it.copy(errorMessage = "Select a provider first.") }
            return
        }
        val amount = amountText.trim().toDoubleOrNull()
        if (amount == null) {
            _uiState.update { it.copy(errorMessage = "Enter a valid numeric amount.") }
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
                    latitude = latitude,
                    longitude = longitude
                )
            ) {
                is Merchant247Result.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            lastOfflinePaymentResult = res.data,
                            bannerMessage = "High Commission BBPS status: ${res.data.status.label}."
                        )
                    }
                    refreshWalletBalance()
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
                is Merchant247Result.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            lastCibilResult = res.data,
                            bannerMessage = res.data.reportSummary
                        )
                    }
                    refreshWalletBalance()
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
                            is Merchant247Result.Success -> Merchant247Result.Success("BBPS status: ${res.data.label}")
                            is Merchant247Result.Error -> res
                        }
                    }
                }
                Merchant247ServiceType.HIGH_COMMISSION_BBPS -> {
                    repository.checkOfflineBbpsStatus(record.offlineClientId.ifBlank { record.id }).let { res ->
                        when (res) {
                            is Merchant247Result.Success -> {
                                _uiState.update { it.copy(lastOfflinePaymentResult = res.data) }
                                Merchant247Result.Success("High Commission BBPS status: ${res.data.status.label}")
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
                                Merchant247Result.Success("CIBIL status: ${res.data.status.label}")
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

    class Factory(
        private val application: Application,
        private val customRepository: Merchant247Repository? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val repo = customRepository ?: Merchant247Repository(
                config = Merchant247Config.fromBuildConfig(),
                transactionStore = SharedPrefsMerchant247TransactionStore(application),
                proxyBearerTokenProvider = {
                    runCatching {
                        FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
                    }.getOrNull()
                }
            )
            return Merchant247ViewModel(application, repo) as T
        }
    }
}
