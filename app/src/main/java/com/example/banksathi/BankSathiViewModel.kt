package com.example.banksathi

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * State holder for the BankSathi Financial Services hub, per-service catalog fetch,
 * granular product detail sheet, commission-tracked lead creation, and lead status refresh.
 */
class BankSathiViewModel(
    private val repository: BankSathiRepository
) : ViewModel() {

    val config: BankSathiConfig = repository.config
    val trackedLeads: StateFlow<List<BankSathiTrackedLead>> = repository.trackedLeads

    private val _selectedService = MutableStateFlow<BankSathiServiceType?>(null)
    val selectedService: StateFlow<BankSathiServiceType?> = _selectedService.asStateFlow()

    private val _serviceDetailState = MutableStateFlow<BankSathiServiceDetailUiState>(BankSathiServiceDetailUiState.Idle)
    val serviceDetailState: StateFlow<BankSathiServiceDetailUiState> = _serviceDetailState.asStateFlow()

    private val _productDetailState = MutableStateFlow<BankSathiProductDetailUiState>(BankSathiProductDetailUiState.Idle)
    val productDetailState: StateFlow<BankSathiProductDetailUiState> = _productDetailState.asStateFlow()

    private val _leadSubmissionState = MutableStateFlow<BankSathiLeadSubmissionState>(BankSathiLeadSubmissionState.Idle)
    val leadSubmissionState: StateFlow<BankSathiLeadSubmissionState> = _leadSubmissionState.asStateFlow()

    private val _refreshingLeadCode = MutableStateFlow<String?>(null)
    val refreshingLeadCode: StateFlow<String?> = _refreshingLeadCode.asStateFlow()

    private val _statusBannerMessage = MutableStateFlow<String?>(null)
    val statusBannerMessage: StateFlow<String?> = _statusBannerMessage.asStateFlow()

    private var activeServiceJob: Job? = null
    private var activeProductJob: Job? = null
    private var activeLeadJob: Job? = null

    fun openService(
        service: BankSathiServiceType,
        forceRefresh: Boolean = false,
        customerName: String? = null,
        customerMobile: String? = null,
        customerEmail: String? = null
    ) {
        _selectedService.value = service
        _productDetailState.value = BankSathiProductDetailUiState.Idle
        _leadSubmissionState.value = BankSathiLeadSubmissionState.Idle
        activeServiceJob?.cancel()
        activeServiceJob = viewModelScope.launch {
            _serviceDetailState.value = BankSathiServiceDetailUiState.Loading
            _serviceDetailState.value = repository.fetchServiceCatalogAndProducts(
                serviceType = service,
                forceRefresh = forceRefresh,
                customerName = customerName,
                customerMobile = customerMobile,
                customerEmail = customerEmail
            )
        }
    }

    fun closeServiceDetail() {
        activeServiceJob?.cancel()
        activeProductJob?.cancel()
        activeLeadJob?.cancel()
        _selectedService.value = null
        _serviceDetailState.value = BankSathiServiceDetailUiState.Idle
        _productDetailState.value = BankSathiProductDetailUiState.Idle
        _leadSubmissionState.value = BankSathiLeadSubmissionState.Idle
    }

    fun openProductDetail(service: BankSathiServiceType, summary: BankSathiProductSummary) {
        activeProductJob?.cancel()
        activeProductJob = viewModelScope.launch {
            _productDetailState.value = BankSathiProductDetailUiState.Loading
            _productDetailState.value = repository.fetchProductDetail(service, summary)
        }
    }

    fun dismissProductDetail() {
        activeProductJob?.cancel()
        _productDetailState.value = BankSathiProductDetailUiState.Idle
    }

    fun submitLead(request: BankSathiLeadRequest) {
        activeLeadJob?.cancel()
        activeLeadJob = viewModelScope.launch {
            _leadSubmissionState.value = BankSathiLeadSubmissionState.Submitting
            _leadSubmissionState.value = repository.submitLead(request)
        }
    }

    fun resetLeadSubmissionState() {
        activeLeadJob?.cancel()
        _leadSubmissionState.value = BankSathiLeadSubmissionState.Idle
    }

    fun refreshLeadStatus(leadCode: String) {
        viewModelScope.launch {
            _refreshingLeadCode.value = leadCode
            val result = repository.refreshLeadStatus(leadCode)
            _refreshingLeadCode.value = null
            result.fold(
                onSuccess = { status ->
                    _statusBannerMessage.value = "Lead $leadCode status updated: $status"
                },
                onFailure = { err ->
                    _statusBannerMessage.value = err.message ?: "Unable to refresh lead status."
                }
            )
        }
    }

    fun clearStatusBanner() {
        _statusBannerMessage.value = null
    }

    fun buildAdvisorWidgetUrl(
        service: BankSathiServiceType? = null,
        customerName: String? = null,
        customerMobile: String? = null,
        customerEmail: String? = null
    ): String? = repository.buildAdvisorWidgetUrl(service, customerName, customerMobile, customerEmail)

    class Factory(private val application: Application) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val repo = BankSathiRepository(
                config = BankSathiConfig.fromBuildConfig(),
                leadStore = SharedPrefsBankSathiLeadStore(application)
            )
            return BankSathiViewModel(repo) as T
        }
    }
}
