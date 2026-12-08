package com.example.banksathi

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BusinessCenter
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.ui.theme.IndAmber
import com.example.ui.theme.IndAmberLight
import com.example.ui.theme.IndBlue
import com.example.ui.theme.IndBlueDark
import com.example.ui.theme.IndBlueLight
import com.example.ui.theme.IndCyanDark
import com.example.ui.theme.IndCyanLight
import com.example.ui.theme.IndGreen
import com.example.ui.theme.IndGreenLight
import com.example.ui.theme.IndPurple
import com.example.ui.theme.IndPurpleLight
import com.example.ui.theme.IndRed
import com.example.ui.theme.IndRedLight
import com.example.ui.theme.PrimaryGreen

/**
 * Complete catalog of financial service verticals provided by BankSathi.
 * Each vertical maps to BankSathi B2B master categories via canonical keywords & fallback IDs,
 * and carries FinMoney-branded visual metadata so every card is immediately recognizable.
 */
enum class BankSathiServiceType(
    val id: String,
    val title: String,
    val shortTitle: String,
    val tagline: String,
    val badgeLabel: String,
    val icon: ImageVector,
    val accentColor: Color,
    val containerColor: Color,
    val defaultCategoryId: String,
    val requiresLoanAmount: Boolean,
    val isCreditCardVertical: Boolean,
    val widgetSlug: String,
    val matchKeywords: List<String>
) {
    PERSONAL_LOAN(
        id = "personal_loan",
        title = "Personal Loans",
        shortTitle = "Personal Loan",
        tagline = "Instant unsecured loans from RBI-regulated lenders",
        badgeLabel = "Loan",
        icon = Icons.Rounded.Payments,
        accentColor = IndBlue,
        containerColor = IndBlueLight,
        defaultCategoryId = "2",
        requiresLoanAmount = true,
        isCreditCardVertical = false,
        widgetSlug = "personal-loan",
        matchKeywords = listOf("personal loan", "personal", "pl", "instant loan")
    ),
    CREDIT_CARD(
        id = "credit_card",
        title = "Credit Cards",
        shortTitle = "Credit Cards",
        tagline = "Cashback, travel rewards & lifetime-free cards",
        badgeLabel = "Cards",
        icon = Icons.Rounded.CreditCard,
        accentColor = IndPurple,
        containerColor = IndPurpleLight,
        defaultCategoryId = "1",
        requiresLoanAmount = false,
        isCreditCardVertical = true,
        widgetSlug = "credit-card",
        matchKeywords = listOf("credit card", "card", "cc")
    ),
    BANK_ACCOUNT(
        id = "bank_account",
        title = "Bank Accounts",
        shortTitle = "Bank Accounts",
        tagline = "Zero-balance savings & digital current accounts",
        badgeLabel = "Banking",
        icon = Icons.Rounded.AccountBalance,
        accentColor = IndGreen,
        containerColor = IndGreenLight,
        defaultCategoryId = "3",
        requiresLoanAmount = false,
        isCreditCardVertical = false,
        widgetSlug = "bank-account",
        matchKeywords = listOf("bank account", "saving", "savings", "current account", "banking")
    ),
    INSURANCE(
        id = "insurance",
        title = "Insurance",
        shortTitle = "Insurance",
        tagline = "Health, term life & motor protection plans",
        badgeLabel = "Protect",
        icon = Icons.Rounded.HealthAndSafety,
        accentColor = IndCyanDark,
        containerColor = IndCyanLight,
        defaultCategoryId = "6",
        requiresLoanAmount = false,
        isCreditCardVertical = false,
        widgetSlug = "insurance",
        matchKeywords = listOf("insurance", "health", "term", "motor", "life")
    ),
    INVESTMENT(
        id = "investment",
        title = "Investments",
        shortTitle = "Investments",
        tagline = "Mutual funds, SIPs, fixed deposits & digital gold",
        badgeLabel = "Wealth",
        icon = Icons.Rounded.TrendingUp,
        accentColor = PrimaryGreen,
        containerColor = IndGreenLight,
        defaultCategoryId = "7",
        requiresLoanAmount = false,
        isCreditCardVertical = false,
        widgetSlug = "investment",
        matchKeywords = listOf("investment", "mutual fund", "sip", "gold", "fd", "wealth")
    ),
    DEMAT_ACCOUNT(
        id = "demat_account",
        title = "Demat Accounts",
        shortTitle = "Demat",
        tagline = "Equity trading, IPO & zero-brokerage demat",
        badgeLabel = "Trading",
        icon = Icons.Rounded.ShowChart,
        accentColor = IndBlueDark,
        containerColor = IndBlueLight,
        defaultCategoryId = "4",
        requiresLoanAmount = false,
        isCreditCardVertical = false,
        widgetSlug = "demat-account",
        matchKeywords = listOf("demat", "broking", "trading", "stock", "equity")
    ),
    BUSINESS_LOAN(
        id = "business_loan",
        title = "Business Loans",
        shortTitle = "Business Loan",
        tagline = "Working capital & MSME growth credit lines",
        badgeLabel = "MSME",
        icon = Icons.Rounded.BusinessCenter,
        accentColor = IndAmber,
        containerColor = IndAmberLight,
        defaultCategoryId = "8",
        requiresLoanAmount = true,
        isCreditCardVertical = false,
        widgetSlug = "business-loan",
        matchKeywords = listOf("business loan", "business", "msme", "sme")
    ),
    CREDIT_LINE(
        id = "credit_line",
        title = "Credit Line & BNPL",
        shortTitle = "Credit Line",
        tagline = "Pre-approved revolving instant credit limits",
        badgeLabel = "Instant",
        icon = Icons.Rounded.Bolt,
        accentColor = IndRed,
        containerColor = IndRedLight,
        defaultCategoryId = "5",
        requiresLoanAmount = true,
        isCreditCardVertical = false,
        widgetSlug = "credit-line",
        matchKeywords = listOf("credit line", "bnpl", "pay later", "line of credit", "overdraft")
    );

    companion object {
        fun fromId(id: String?): BankSathiServiceType? =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) }

        fun matchRemoteCategory(remoteName: String): BankSathiServiceType? {
            val normalized = remoteName.trim().lowercase()
            if (normalized.isBlank()) return null
            return entries.firstOrNull { service ->
                service.matchKeywords.any { kw -> normalized.contains(kw) }
            }
        }
    }
}

data class BankSathiCategory(
    val id: String,
    val name: String,
    val description: String = "",
    val iconUrl: String? = null,
    val mappedService: BankSathiServiceType? = null
)

data class BankSathiProductSummary(
    val id: String,
    val categoryId: String,
    val name: String,
    val bankOrPartnerName: String,
    val subtitle: String = "",
    val logoUrl: String? = null,
    val commissionLabel: String? = null,
    val joiningFee: String? = null,
    val annualFee: String? = null,
    val interestRate: String? = null,
    val approvalTime: String? = null,
    val highlights: List<String> = emptyList(),
    val directCampaignUrl: String? = null
)

data class BankSathiProductDetail(
    val productId: String,
    val categoryId: String,
    val name: String,
    val bankOrPartnerName: String,
    val description: String = "",
    val logoUrl: String? = null,
    val commissionLabel: String? = null,
    val joiningFee: String? = null,
    val annualFee: String? = null,
    val interestRate: String? = null,
    val tenureRange: String? = null,
    val minIncomeOrEligibility: String? = null,
    val features: List<String> = emptyList(),
    val eligibilityCriteria: List<String> = emptyList(),
    val requiredDocuments: List<String> = emptyList(),
    val stepsToApply: List<String> = emptyList(),
    val termsSummary: String? = null,
    val directCampaignUrl: String? = null
)

data class BankSathiLeadRequest(
    val fullName: String,
    val mobileNumber: String,
    val email: String,
    val panNumber: String = "",
    val pincode: String = "",
    val requiredAmount: Long = 0L,
    val productId: String,
    val categoryId: String,
    val productName: String,
    val serviceType: BankSathiServiceType
)

data class BankSathiTrackedLead(
    val leadCode: String,
    val productId: String,
    val productName: String,
    val categoryId: String,
    val serviceId: String,
    val customerName: String,
    val customerMobileMasked: String,
    val campaignUrl: String,
    val status: String,
    val message: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val lastUpdatedEpochMs: Long = System.currentTimeMillis()
)

sealed interface BankSathiServiceDetailUiState {
    data object Idle : BankSathiServiceDetailUiState
    data object Loading : BankSathiServiceDetailUiState
    data class SetupRequired(
        val missingSecrets: List<String>,
        val advisorWidgetUrl: String?
    ) : BankSathiServiceDetailUiState
    data class Success(
        val resolvedCategoryId: String,
        val resolvedCategoryName: String,
        val products: List<BankSathiProductSummary>,
        val advisorWidgetUrl: String?,
        val fetchedAtEpochMs: Long = System.currentTimeMillis()
    ) : BankSathiServiceDetailUiState
    data class Empty(
        val message: String,
        val advisorWidgetUrl: String?
    ) : BankSathiServiceDetailUiState
    data class Error(
        val title: String,
        val message: String,
        val isAuthOrWhitelistIssue: Boolean = false,
        val advisorWidgetUrl: String? = null
    ) : BankSathiServiceDetailUiState
}

sealed interface BankSathiProductDetailUiState {
    data object Idle : BankSathiProductDetailUiState
    data object Loading : BankSathiProductDetailUiState
    data class Success(val detail: BankSathiProductDetail) : BankSathiProductDetailUiState
    data class Error(val message: String, val fallbackSummary: BankSathiProductSummary) : BankSathiProductDetailUiState
}

sealed interface BankSathiLeadSubmissionState {
    data object Idle : BankSathiLeadSubmissionState
    data object Submitting : BankSathiLeadSubmissionState
    data class ValidationError(val fieldErrors: Map<String, String>) : BankSathiLeadSubmissionState
    data class Success(val lead: BankSathiTrackedLead) : BankSathiLeadSubmissionState
    data class Error(val message: String) : BankSathiLeadSubmissionState
}
