package com.example.ui.screens.merchant247

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.data.model.DebitItem
import com.example.gmail.GmailDetectedBill
import com.example.gmail.GmailSyncViewModel
import com.example.merchant247.BbpsBillHelpers
import com.example.merchant247.BbpsBiller
import com.example.merchant247.BbpsCatalogOrganizer
import com.example.merchant247.BbpsCategory
import com.example.merchant247.Merchant247ServiceType
import com.example.merchant247.Merchant247TransactionRecord
import com.example.merchant247.Merchant247TxStatus
import com.example.merchant247.Merchant247UiState
import com.example.merchant247.Merchant247Validators
import com.example.merchant247.Merchant247ViewModel
import com.example.merchant247.PrefetchedBillItem
import com.example.merchant247.SavedBillerBrand
import com.example.merchant247.SavedBillerRecord
import com.example.ui.components.SleekTransactionCardShell
import com.example.ui.components.SleekTransactionIconDisc
import com.example.ui.components.SleekTransactionSectionHeader
import com.example.ui.components.SleekTransactionStatusPill
import com.example.ui.components.SleekTxStatusTone
import com.example.ui.components.SleekTxTokens
import com.example.ui.theme.IndAmber
import com.example.ui.theme.IndAmberLight
import com.example.ui.theme.IndBackground
import com.example.ui.theme.IndBlue
import com.example.ui.theme.IndBorder
import com.example.ui.theme.IndBorderSubtle
import com.example.ui.theme.IndCyanDark
import com.example.ui.theme.IndCyanLight
import com.example.ui.theme.IndGreen
import com.example.ui.theme.IndGreenDark
import com.example.ui.theme.IndGreenLight
import com.example.ui.theme.IndNavyHeader
import com.example.ui.theme.IndRed
import com.example.ui.theme.IndRedDark
import com.example.ui.theme.IndRedLight
import com.example.ui.theme.IndSurface
import com.example.ui.theme.IndTextMuted
import com.example.ui.theme.IndTextPrimary
import com.example.ui.theme.IndTextSecondary
import com.example.ui.theme.MidnightHeroGradient
import com.example.ui.theme.StatusApprovedBg
import com.example.ui.theme.StatusApprovedText
import com.example.ui.theme.StatusPendingBg
import com.example.ui.theme.StatusPendingText
import com.example.ui.theme.StatusRejectedBg
import com.example.ui.theme.StatusRejectedText
import com.example.ui.theme.StatusSettledBg
import com.example.ui.theme.StatusSettledText
import java.text.NumberFormat
import java.util.Locale

data class UpcomingBillUiItem(
    val id: String,
    val dueLabel: String,
    val categoryLabel: String,
    val title: String,
    val subtitle: String,
    val amount: Double,
    val brand: SavedBillerBrand,
    val bbpsCategoryHint: String,
    val accountNumber: String = ""
)

private val HubSheetCanvas = Color(0xFFF4F5FA)
private val HubCardBorder = Color(0xFFECEFF6)

private data class PayBillTileSpec(
    val label: String,
    val categoryHint: String,
    val iconType: BillTileIconType,
    val badgeText: String? = null,
    val testTag: String,
    val pillTone: BentoPillTone? = null,
    val subtitleTag: String? = null
)

// 1) Recharges & Transit — prepaid / top-up services (never treated as overdue dues)
private val RECHARGE_TRANSIT_TILES = listOf(
    PayBillTileSpec(
        label = "Mobile\nRecharge",
        categoryHint = "__MOBILE_RECHARGE__",
        iconType = BillTileIconType.MOBILE_RECHARGE,
        badgeText = "1-TAP",
        testTag = "m247_service_${Merchant247ServiceType.MOBILE_RECHARGE.id}",
        pillTone = BentoPillTone.MINT,
        subtitleTag = "Prepaid"
    ),
    PayBillTileSpec(
        label = "DTH\nRecharge",
        categoryHint = "DTH",
        iconType = BillTileIconType.DTH,
        badgeText = "INSTANT",
        testTag = "m247_recharge_dth",
        pillTone = BentoPillTone.ICE_SKY,
        subtitleTag = "Top-up"
    ),
    PayBillTileSpec(
        label = "FASTag\nRecharge",
        categoryHint = "FASTag",
        iconType = BillTileIconType.FASTAG,
        badgeText = "FAST",
        testTag = "m247_recharge_fastag",
        pillTone = BentoPillTone.CHAMBER_AMBER,
        subtitleTag = "Top-up"
    ),
    PayBillTileSpec(
        label = "Metro /\nNCMC",
        categoryHint = "NCMC",
        iconType = BillTileIconType.NCMC_METRO,
        badgeText = "TRANSIT",
        testTag = "m247_bill_ncmc",
        pillTone = BentoPillTone.LILAC,
        subtitleTag = "Top-up"
    )
)

// 2) Credit Cards & Finance — high-value bill dues and credit health
private val FINANCE_BILL_TILES = listOf(
    PayBillTileSpec("Credit Card\nBill", "Credit Card", BillTileIconType.CREDIT_CARD, "0 FEE", "m247_bill_credit_card", BentoPillTone.ICE_SKY, "Instant"),
    PayBillTileSpec("Loan\nRepayment", "Loan", BillTileIconType.LOAN_REPAYMENT, "EMI", "m247_bill_loan", BentoPillTone.SOFT_CORAL, "Quick"),
    PayBillTileSpec("LIC/Insurance\nPremium", "Insurance", BillTileIconType.INSURANCE, "VERIFIED", "m247_bill_insurance", BentoPillTone.MINT, "Safe"),
    PayBillTileSpec(
        label = "Credit\nScore",
        categoryHint = "__CIBIL_SCORE__",
        iconType = BillTileIconType.CIBIL_SCORE,
        badgeText = "CIBIL",
        testTag = "m247_service_${Merchant247ServiceType.CIBIL_REPORT.id}",
        pillTone = BentoPillTone.LILAC,
        subtitleTag = "Report"
    )
)

// 3) Utilities & Recurring Bills
private val UTILITY_BILL_TILES = listOf(
    PayBillTileSpec("Electricity", "Electricity", BillTileIconType.ELECTRICITY, "INSTANT", "m247_bill_electricity", BentoPillTone.MINT, "0 Fee"),
    PayBillTileSpec("Broadband", "Broadband", BillTileIconType.BROADBAND, "INSTANT", "m247_bill_broadband", BentoPillTone.ICE_SKY, "0 Fee"),
    PayBillTileSpec("Mobile\nPostpaid", "Postpaid", BillTileIconType.MOBILE_POSTPAID, "BBPS", "m247_bill_postpaid", BentoPillTone.LILAC, "Auto"),
    PayBillTileSpec("LPG Gas\nCylinder", "LPG", BillTileIconType.LPG_GAS, "FAST", "m247_bill_lpg", BentoPillTone.CHAMBER_AMBER, "Book"),
    PayBillTileSpec("Piped Gas", "Gas", BillTileIconType.PIPED_GAS, "BBPS", "m247_bill_piped_gas", BentoPillTone.CHAMBER_AMBER, "Instant"),
    PayBillTileSpec("Water", "Water", BillTileIconType.WATER, "BBPS", "m247_bill_water", BentoPillTone.ICE_SKY, "0 Fee"),
    PayBillTileSpec("Landline", "Landline", BillTileIconType.LANDLINE, "BBPS", "m247_bill_landline", BentoPillTone.ICE_SKY, "Instant"),
    PayBillTileSpec("Subscriptions", "Subscription", BillTileIconType.SUBSCRIPTIONS, "OTT", "m247_bill_subscriptions", BentoPillTone.LILAC, "Renew"),
    PayBillTileSpec("Cable TV", "Cable", BillTileIconType.CABLE_TV, "FAST", "m247_bill_cable_tv", BentoPillTone.CHAMBER_AMBER, "Instant")
)

// 4) More, Home & Civic — expandable Bharat Connect categories ordered popular -> specialized
private val MORE_PAY_BILL_TILES = listOf(
    PayBillTileSpec("Education\nFees", "Education", BillTileIconType.EDUCATION_FEES, "BBPS", "m247_bill_education"),
    PayBillTileSpec("Municipal\nTaxes", "Municipal Taxes", BillTileIconType.MUNICIPAL_TAX, "CIVIC", "m247_bill_municipal_tax"),
    PayBillTileSpec("Housing\nSociety", "Housing Society", BillTileIconType.HOUSING_SOCIETY, "BBPS", "m247_bill_housing"),
    PayBillTileSpec("Rental", "Rental", BillTileIconType.RENTAL, "FAST", "m247_bill_rental"),
    PayBillTileSpec("Prepaid\nMeter", "Prepaid Meter", BillTileIconType.PREPAID_METER, "INSTANT", "m247_bill_prepaid_meter"),
    PayBillTileSpec("EV\nRecharge", "EV Recharge", BillTileIconType.EV_RECHARGE, "GREEN", "m247_bill_ev"),
    PayBillTileSpec("Hospital &\nPathology", "Hospital", BillTileIconType.HOSPITAL, "CARE", "m247_bill_hospital"),
    PayBillTileSpec("Recurring\nDeposit", "Recurring Deposit", BillTileIconType.RECURRING_DEPOSIT, "SAVE", "m247_bill_rd"),
    PayBillTileSpec("NPS /\nPension", "National Pension", BillTileIconType.NPS_PENSION, "GOVT", "m247_bill_nps"),
    PayBillTileSpec("Mutual\nFund", "Mutual Fund", BillTileIconType.MUTUAL_FUND, "SIP", "m247_bill_mutual_fund"),
    PayBillTileSpec("Fleet\nCard", "Fleet Card", BillTileIconType.FLEET_CARD, "BBPS", "m247_bill_fleet"),
    PayBillTileSpec("E-Challan", "Challan", BillTileIconType.E_CHALLAN, "TRAFFIC", "m247_bill_challan"),
    PayBillTileSpec("Clubs &\nAssociations", "Clubs", BillTileIconType.CLUBS_ASSOCIATIONS, "BBPS", "m247_bill_clubs"),
    PayBillTileSpec("Donations", "Donation", BillTileIconType.DONATIONS, "GIVE", "m247_bill_donations")
)

private fun buildExpandedMoreBillTiles(liveCategories: List<BbpsCategory>): List<PayBillTileSpec> {
    val alreadyCoveredTypes = (
        RECHARGE_TRANSIT_TILES + FINANCE_BILL_TILES + UTILITY_BILL_TILES + MORE_PAY_BILL_TILES
    ).map { it.iconType }.toSet()
    val extraLiveTiles = BbpsCatalogOrganizer.sortCategoriesByPopularity(liveCategories)
        .filter { cat ->
            val iconType = resolveBillTileIconType(cat.name, cat.slug)
            iconType !in alreadyCoveredTypes || iconType == BillTileIconType.OTHER_BILLER
        }
        .distinctBy { it.name.trim().lowercase() }
        .map { cat ->
            PayBillTileSpec(
                label = cat.name,
                categoryHint = cat.name,
                iconType = resolveBillTileIconType(cat.name, cat.slug),
                badgeText = null,
                testTag = "m247_bill_live_${cat.id}"
            )
        }
    return MORE_PAY_BILL_TILES + extraLiveTiles
}

@Composable
fun Merchant247HubScreen(
    modifier: Modifier = Modifier,
    upcomingBills: List<UpcomingBillUiItem> = emptyList(),
    userMobile: String = "",
    userName: String = "",
    historicalDebits: List<DebitItem> = emptyList(),
    onBack: (() -> Unit)? = null,
    viewModel: Merchant247ViewModel = viewModel(
        factory = Merchant247ViewModel.Factory(LocalContext.current.applicationContext as Application)
    ),
    gmailViewModel: GmailSyncViewModel = viewModel(
        factory = GmailSyncViewModel.Factory(LocalContext.current.applicationContext as Application)
    )
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val gmailState by gmailViewModel.uiState.collectAsStateWithLifecycle()
    val transactions by viewModel.trackedTransactions.collectAsStateWithLifecycle()
    val savedBillers by viewModel.savedBillers.collectAsStateWithLifecycle()
    var showManageBillerDialog by remember { mutableStateOf(false) }
    var expandAllBillers by remember { mutableStateOf(false) }
    var expandAllPayBills by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var pendingOneClickBill by remember { mutableStateOf<PrefetchedBillItem?>(null) }
    var pendingOneClickRecharge by remember { mutableStateOf<SavedBillerRecord?>(null) }
    var inspectedGmailBill by remember { mutableStateOf<GmailDetectedBill?>(null) }

    val gmailConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        gmailViewModel.handleAuthorizationResult(context, result.resultCode, result.data)
    }

    fun openPaymentForGmailBill(bill: GmailDetectedBill, amountOverride: Double = bill.totalAmountDue) {
        val amtText = amountOverride.takeIf { it > 0.0 }
            ?.let { String.format(Locale.US, "%.2f", it) }
            .orEmpty()
        viewModel.openBbpsCategory(
            categoryHint = bill.bbpsCategoryHint,
            prefillConsumerNumber = bill.cardLast4.ifBlank { bill.maskedAccount },
            prefillAmount = amtText,
            autoFetch = false
        )
    }

    LaunchedEffect(userMobile, userName, historicalDebits.size) {
        viewModel.syncUserContextAndHistory(
            rawUserMobile = userMobile,
            rawUserName = userName,
            historicalDebits = historicalDebits
        )
    }

    BackHandler(enabled = uiState.activeService != null) {
        viewModel.closeService()
    }

    val apiVerifiedBillers = remember(savedBillers) {
        BbpsBillHelpers.deduplicateSavedBillers(savedBillers.filter { it.isFromMerchant247Api })
    }
    val savedBillerIds = remember(apiVerifiedBillers) {
        apiVerifiedBillers.mapNotNull { it.billerId.trim().takeIf { id -> id.isNotBlank() } }.toSet()
    }
    val duePrefetchedBills = remember(uiState.prefetchedBills) {
        Merchant247Validators.sortPrefetchedBillsByDueDate(uiState.prefetchedBills, excludeRechargeBased = true)
    }
    val dueGmailBills = remember(gmailState.upcomingDueBills) {
        gmailState.upcomingDueBills.filterNot { bill ->
            BbpsBillHelpers.isRechargeBased(
                brand = null,
                categoryLabel = bill.categoryLabel,
                billerName = bill.issuerName,
                bbpsCategoryHint = bill.bbpsCategoryHint
            )
        }
    }
    val billerFetchKey = remember(apiVerifiedBillers) {
        apiVerifiedBillers
            .filterNot { it.isRechargeBased }
            .joinToString("|") { BbpsBillHelpers.canonicalBillerKey(it.billerId, it.accountNumber, it.brand) }
    }

    LaunchedEffect(billerFetchKey) {
        if (billerFetchKey.isNotBlank()) {
            viewModel.prefetchSavedBillsIfEligible(force = false)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        when (uiState.activeService) {
            Merchant247ServiceType.BBPS -> {
                BbpsBillPayScreen(
                    uiState = uiState,
                    onBack = { viewModel.closeService() },
                    onSelectCategory = { viewModel.selectBbpsCategory(it) },
                    onSearchBillers = { query -> viewModel.loadBbpsBillers(search = query) },
                    onSelectBiller = { viewModel.selectBbpsBiller(it) },
                    onFetchBill = { mobile, params -> viewModel.fetchBbpsBill(mobile, params) },
                    onPayBill = { mobile, amount, pan, params, reqId ->
                        viewModel.payBbpsBill(mobile, amount, pan, params, reqId)
                    },
                    onDismissAlert = { viewModel.clearAlerts() },
                    onLoadMoreBillers = { query -> viewModel.loadMoreBbpsBillers(search = query) },
                    onChangeBiller = { viewModel.clearSelectedBbpsBiller() },
                    savedBillerIds = savedBillerIds
                )
            }
            Merchant247ServiceType.HIGH_COMMISSION_BBPS -> {
                HighCommissionBbpsScreen(
                    uiState = uiState,
                    onBack = { viewModel.closeService() },
                    onSelectCategory = { viewModel.selectOfflineCategory(it) },
                    onSearchProviders = { query -> viewModel.loadOfflineProviders(search = query) },
                    onSelectProvider = { viewModel.selectOfflineProvider(it) },
                    onFetchBill = { params -> viewModel.fetchOfflineBill(params) },
                    onPayBill = { params, amount, lat, lng -> viewModel.payOfflineBill(params, amount, lat, lng) },
                    onDismissAlert = { viewModel.clearAlerts() }
                )
            }
            Merchant247ServiceType.MOBILE_RECHARGE -> {
                MobileRechargeScreen(
                    uiState = uiState,
                    onBack = { viewModel.closeService() },
                    onRefreshOperators = { viewModel.loadMobileOperators() },
                    onSelectOperator = { viewModel.selectOperator(it) },
                    onFetchPlans = { number -> viewModel.fetchMobilePlans(number) },
                    onSubmitRecharge = { number, amount, region ->
                        viewModel.submitMobileRecharge(number, amount, region)
                    },
                    onDismissAlert = { viewModel.clearAlerts() }
                )
            }
            Merchant247ServiceType.CIBIL_REPORT -> {
                CibilReportScreen(
                    uiState = uiState,
                    onBack = { viewModel.closeService() },
                    onRefreshQuote = { viewModel.loadCibilQuote() },
                    onSubmitFetch = { req -> viewModel.submitCibilFetch(req) },
                    onPollStatus = { txId ->
                        viewModel.pollTransactionStatus(
                            Merchant247TransactionRecord(
                                id = txId,
                                serviceType = Merchant247ServiceType.CIBIL_REPORT,
                                title = "Credit Score Report",
                                subtitle = txId,
                                amount = uiState.cibilQuote?.totalDebitAmountRupees ?: 0.0,
                                status = Merchant247TxStatus.PENDING,
                                transactionId = txId
                            )
                        )
                    },
                    onDismissAlert = { viewModel.clearAlerts() }
                )
            }
            null -> {

    if (showManageBillerDialog) {
        ManageVerifiedBillersDialog(
            verifiedBillers = apiVerifiedBillers,
            onDismiss = { showManageBillerDialog = false },
            onDeleteBiller = { viewModel.deleteSavedBiller(it) },
            onFetchNewBiller = { viewModel.openService(Merchant247ServiceType.BBPS) }
        )
    }

    pendingOneClickBill?.let { bill ->
        OneClickBillConfirmDialog(
            bill = bill,
            onDismiss = { pendingOneClickBill = null },
            onConfirmPay = {
                pendingOneClickBill = null
                viewModel.payPrefetchedBillOneClick(bill)
            }
        )
    }

    pendingOneClickRecharge?.let { biller ->
        OneClickRechargeConfirmDialog(
            biller = biller,
            onDismiss = { pendingOneClickRecharge = null },
            onConfirmRecharge = {
                pendingOneClickRecharge = null
                viewModel.quickRepeatRechargeOneClick(biller)
            },
            onBrowsePlans = {
                pendingOneClickRecharge = null
                viewModel.openSavedBiller(biller)
            }
        )
    }

    inspectedGmailBill?.let { bill ->
        CredStatementDetailDialog(
            bill = bill,
            onDismiss = { inspectedGmailBill = null },
            onPayAmount = { selected, amount ->
                inspectedGmailBill = null
                openPaymentForGmailBill(selected, amount)
            },
            onMarkPaid = { selected ->
                inspectedGmailBill = null
                gmailViewModel.markBillPaid(selected.id)
            }
        )
    }

    val openTileSpec: (PayBillTileSpec) -> Unit = { spec ->
        when (spec.categoryHint) {
            "__MOBILE_RECHARGE__" -> viewModel.openMobileRecharge()
            "__CIBIL_SCORE__" -> viewModel.openService(Merchant247ServiceType.CIBIL_REPORT)
            else -> viewModel.openBbpsCategory(spec.categoryHint)
        }
    }

    val (animPhase, animPulse) = rememberBillCategoryAnimationClock()

    val normalizedSearch = searchQuery.trim()
    val allSearchableTiles = remember(uiState.bbpsCategories) {
        RECHARGE_TRANSIT_TILES + FINANCE_BILL_TILES + UTILITY_BILL_TILES + buildExpandedMoreBillTiles(uiState.bbpsCategories)
    }
    val filteredSearchTiles = remember(normalizedSearch, allSearchableTiles) {
        if (normalizedSearch.isBlank()) {
            emptyList()
        } else {
            allSearchableTiles.filter { tile ->
                tile.label.replace("\n", " ").contains(normalizedSearch, ignoreCase = true) ||
                    tile.categoryHint.contains(normalizedSearch, ignoreCase = true)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(MidnightHeroGradient))
    ) {
        FinMoneyPayTopBar(
            uiState = uiState,
            onBack = onBack,
            onRefreshBills = { viewModel.prefetchSavedBillsIfEligible(force = true) }
        )

        // Elevated soft-rounded pearl-mist sheet rising cleanly over the deep midnight header
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(
                    color = HubSheetCanvas,
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                )
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("m247_hub_list"),
                contentPadding = PaddingValues(top = 14.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 0. Floating Pure-White Pill Search Bar
                item(key = "hub_search_pill") {
                    HubFloatingSearchPill(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        onClear = { searchQuery = "" }
                    )
                }

                if (normalizedSearch.isNotBlank()) {
                    item(key = "search_results_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Matching Services (${filteredSearchTiles.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-0.3).sp,
                                color = IndNavyHeader,
                                modifier = Modifier.testTag("m247_search_results_heading")
                            )
                            Text(
                                text = "Clear",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = IndBlue,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { searchQuery = "" }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }

                    if (filteredSearchTiles.isEmpty()) {
                        item(key = "search_empty_card") {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = Color.White,
                                shadowElevation = 2.dp,
                                border = BorderStroke(0.8.dp, HubCardBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .testTag("m247_search_empty_card")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "No service matched \"$normalizedSearch\"",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = IndNavyHeader,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = "Try searching Electricity, FASTag, Credit Card, or browse all Bharat Connect billers.",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = IndTextSecondary,
                                        textAlign = TextAlign.Center
                                    )
                                    Button(
                                        onClick = { viewModel.openService(Merchant247ServiceType.BBPS) },
                                        shape = RoundedCornerShape(999.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = IndNavyHeader),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("m247_search_browse_all_btn")
                                    ) {
                                        Text("Browse All Bharat Connect Billers", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    } else {
                        items(
                            items = filteredSearchTiles.chunked(3),
                            key = { row -> "search_row_${row.first().testTag}" }
                        ) { rowTiles ->
                            PayBillTileGridRow(
                                rowTiles = rowTiles,
                                onSelectTile = openTileSpec,
                                animPhase = animPhase,
                                animPulse = animPulse
                            )
                        }
                    }
                } else {
                    // 1. Bills & Recharges Editorial Header + Bharat Connect badge
                    item(key = "hub_header") {
                        BillsHeaderAndTrustStrip()
                    }

                    if (!uiState.isConfigured) {
                        item(key = "hub_setup_notice") {
                            Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                                ServiceUnavailableNoticeCard()
                            }
                        }
                    }

                    if (!uiState.errorMessage.isNullOrBlank() || !uiState.bannerMessage.isNullOrBlank()) {
                        item(key = "hub_feedback_banners") {
                            Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                                Merchant247FeedbackBanners(
                                    errorMessage = uiState.errorMessage,
                                    bannerMessage = uiState.bannerMessage,
                                    onDismiss = { viewModel.clearAlerts() }
                                )
                            }
                        }
                    }

                    // 2. Upcoming Payments — due bills only (FASTag / DTH / Prepaid strictly excluded)
                    if (duePrefetchedBills.isNotEmpty() || dueGmailBills.isNotEmpty()) {
                        item(key = "hub_upcoming_payments") {
                            UpcomingPaymentsSection(
                                prefetchedBills = duePrefetchedBills,
                                gmailDueBills = dueGmailBills,
                                isPrefetching = uiState.isPrefetchingBills || gmailState.isSyncing,
                                payingBillId = uiState.payingBillId,
                                onOneClickPayPrefetched = { bill -> pendingOneClickBill = bill },
                                onPayGmailBill = { bill -> openPaymentForGmailBill(bill) },
                                onInspectGmailBill = { bill -> inspectedGmailBill = bill }
                            )
                        }
                    }

                    // 3. CRED-Style Your Credit Cards Carousel — shown when cards were discovered via Gmail
                    if (gmailState.creditCards.isNotEmpty()) {
                        item(key = "hub_cred_cards") {
                            CredCreditCardsCarouselSection(
                                creditCards = gmailState.creditCards,
                                onCardClick = { card -> inspectedGmailBill = card },
                                onPayCard = { card -> openPaymentForGmailBill(card) },
                                onSyncNow = {
                                    gmailViewModel.requestOneTapGmailConsentAndSync(context) { sender ->
                                        gmailConsentLauncher.launch(IntentSenderRequest.Builder(sender).build())
                                    }
                                },
                                onDisconnect = { gmailViewModel.disconnectGmail() },
                                isSyncing = gmailState.isSyncing
                            )
                        }
                    }

                    // 4. Your Billers — deduplicated saved billers with clear Recharge / Due / Status labels
                    if (apiVerifiedBillers.isNotEmpty()) {
                        item(key = "hub_your_billers") {
                            YourBillersSection(
                                savedBillers = apiVerifiedBillers,
                                prefetchedBills = duePrefetchedBills,
                                billerFetchStatuses = uiState.billerFetchStatuses,
                                expanded = expandAllBillers,
                                onToggleExpand = { expandAllBillers = !expandAllBillers },
                                onSelectBiller = { biller ->
                                    if (biller.brand.isMobileRecharge && (biller.lastAmount ?: 0.0) > 0.0) {
                                        pendingOneClickRecharge = biller
                                    } else {
                                        viewModel.openSavedBiller(biller)
                                    }
                                },
                                onManageClick = { showManageBillerDialog = true }
                            )
                        }
                    }

                    // 5. Recharges & Transit (Prepaid • Not a due bill)
                    item(key = "hub_recharges_transit") {
                        CategoryStripSection(
                            title = "Recharges & Transit",
                            badgeText = "PREPAID",
                            badgeTone = BentoPillTone.MINT,
                            subtitle = "Top-up on demand — not counted as due bills",
                            tiles = RECHARGE_TRANSIT_TILES,
                            onSelectTile = openTileSpec,
                            actionLabel = "Plans",
                            onAction = { viewModel.openMobileRecharge() },
                            animPhase = animPhase,
                            animPulse = animPulse
                        )
                    }

                    // 6. Credit Cards & Finance (CRED-inspired highlight row)
                    item(key = "hub_finance_bills") {
                        CategoryStripSection(
                            title = "Credit Cards & Finance",
                            badgeText = "0 FEE",
                            badgeTone = BentoPillTone.ICE_SKY,
                            subtitle = "HDFC, ICICI, HSBC, SBI & all major banks",
                            tiles = FINANCE_BILL_TILES,
                            onSelectTile = openTileSpec,
                            actionLabel = "All cards",
                            onAction = { viewModel.openBbpsCategory("Credit Card") },
                            animPhase = animPhase,
                            animPulse = animPulse
                        )
                    }

                    // 7. Express Bill Pay Spotlight Banner
                    item(key = "hub_express_spotlight") {
                        ExpressBillPaySpotlightCard(
                            onClick = { viewModel.openService(Merchant247ServiceType.HIGH_COMMISSION_BBPS) }
                        )
                    }

                    // 8. Utilities & Bills (Amazon Pay style clean 3-column grid)
                    item(key = "hub_utilities_header") {
                        PayBillsHeaderRow(
                            expanded = expandAllPayBills,
                            onToggleSeeMore = { expandAllPayBills = !expandAllPayBills },
                            onBrowseAllBbps = { viewModel.openService(Merchant247ServiceType.BBPS) }
                        )
                    }
                    items(
                        items = UTILITY_BILL_TILES.chunked(3),
                        key = { row -> "utility_row_${row.first().testTag}" }
                    ) { rowTiles ->
                        PayBillTileGridRow(
                            rowTiles = rowTiles,
                            onSelectTile = openTileSpec,
                            animPhase = animPhase,
                            animPulse = animPulse
                        )
                    }
                    if (expandAllPayBills) {
                        val moreTiles = buildExpandedMoreBillTiles(uiState.bbpsCategories)
                        item(key = "hub_more_billers_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "More, Home & Civic",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = IndNavyHeader,
                                    modifier = Modifier.testTag("m247_more_billers_section_heading")
                                )
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = BentoPillTone.ICE_SKY.bg
                                ) {
                                    Text(
                                        text = "${moreTiles.size} categories",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = BentoPillTone.ICE_SKY.fg,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        items(
                            items = moreTiles.chunked(3),
                            key = { row -> "more_row_${row.first().testTag}" }
                        ) { rowTiles ->
                            PayBillTileGridRow(
                                rowTiles = rowTiles,
                                onSelectTile = openTileSpec,
                                animPhase = animPhase,
                                animPulse = animPulse
                            )
                        }
                    }

                    // 9. Recent Payments & Recharges
                    item(key = "hub_recent_tx_header") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SleekTransactionSectionHeader(
                                title = stringResource(R.string.m247_recent_transactions_heading),
                                trailing = if (transactions.isNotEmpty()) {
                                    {
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = Color.White,
                                            border = BorderStroke(0.8.dp, SleekTxTokens.CardBorder)
                                        ) {
                                            Text(
                                                text = "${transactions.size} recent",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = SleekTxTokens.SubtitleSlate,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                } else null
                            )

                            if (transactions.isEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = Color.White,
                                    shadowElevation = 2.dp,
                                    border = BorderStroke(0.8.dp, HubCardBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(42.dp)
                                                .clip(CircleShape)
                                                .background(BentoPillTone.ICE_SKY.bg),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                                                contentDescription = null,
                                                tint = IndBlue,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "No payments or recharges yet",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = IndNavyHeader
                                            )
                                            Text(
                                                text = "Your bills and recharges will show up here for 1-click repeats & instant receipts.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = IndTextSecondary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (transactions.isNotEmpty()) {
                        items(transactions, key = { it.id }) { record ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                            ) {
                                Merchant247TransactionCard(
                                    record = record,
                                    isLoading = uiState.isLoading,
                                    onCheckStatus = { viewModel.pollTransactionStatus(record) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
            }
        }

        uiState.upiCheckoutSession?.let { session ->
            UpiWalletCheckoutSheet(
                session = session,
                onSelectTopUpAmount = { viewModel.selectUpiTopUpAmount(it) },
                onSelectPaymentMethod = { viewModel.selectCheckoutPaymentMethod(it) },
                onPayWithRazorpay = { viewModel.launchUpiWalletPayment() },
                onRetryVerification = { viewModel.retryPendingProviderPayment() },
                onDismiss = { viewModel.dismissUpiCheckoutSession() }
            )
        }
    }
}

@Composable
private fun HubFloatingSearchPill(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color.White,
        shadowElevation = 2.dp,
        border = BorderStroke(0.8.dp, HubCardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .heightIn(min = 50.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = "Search bills and recharges",
                tint = IndTextSecondary,
                modifier = Modifier.size(20.dp)
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = "Search bills, recharges or billers",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = IndTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = IndNavyHeader,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    cursorBrush = SolidColor(IndBlue),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("m247_hub_search_input")
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = onClear,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("m247_hub_search_clear_btn")
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(HubSheetCanvas),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear search",
                            tint = IndTextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OneClickBillConfirmDialog(
    bill: PrefetchedBillItem,
    onDismiss: () -> Unit,
    onConfirmPay: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = IndSurface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val resolvedLogoName = bill.billerName.trim()
                if (bill.billerId.isNotBlank() ||
                    bill.logoUrl.isNotBlank() ||
                    resolveOriginalBrandDrawable(resolvedLogoName, bill.categoryLabel) != null ||
                    resolveOfficialBrandLogoUrl(resolvedLogoName, bill.categoryLabel) != null
                ) {
                    BbpsBillerBrandIcon(
                        biller = BbpsBiller(
                            billerId = bill.billerId,
                            billerName = resolvedLogoName,
                            categoryName = bill.categoryLabel,
                            logoUrl = bill.logoUrl
                        ),
                        categoryHint = bill.categoryLabel,
                        size = 40.dp
                    )
                } else {
                    SavedBillerBrandAvatar(brand = bill.brand, size = 40.dp)
                }
                Column {
                    Text(
                        text = bill.billerName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = IndTextPrimary
                    )
                    Text(
                        text = "${bill.categoryLabel} • ${bill.accountNumber}",
                        style = MaterialTheme.typography.labelSmall,
                        color = IndTextSecondary
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = IndGreenLight,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Amount Due",
                            style = MaterialTheme.typography.labelMedium,
                            color = IndGreenDark
                        )
                        Text(
                            text = formatInrCompact(bill.billAmount),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = IndNavyHeader
                        )
                        val safeDueDate = remember(bill.dueDate) {
                            Merchant247Validators.sanitizeBillDate(bill.dueDate)
                        }
                        if (safeDueDate.isNotBlank()) {
                            Text(
                                text = "Due by $safeDueDate",
                                style = MaterialTheme.typography.labelSmall,
                                color = IndRed
                            )
                        }
                    }
                }
                if (bill.customerName.isNotBlank()) {
                    Text(
                        text = "Account Holder: ${bill.customerName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = IndTextPrimary
                    )
                }
                Text(
                    text = "FREE (₹0 fee) via Wallet & UPI • Card fees apply",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = IndGreenDark
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmPay,
                colors = ButtonDefaults.buttonColors(containerColor = IndGreen),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("m247_confirm_one_click_pay_btn")
            ) {
                Text(
                    text = "Pay ${formatInrCompact(bill.billAmount)} Now",
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = IndTextSecondary)
            }
        }
    )
}

@Composable
private fun OneClickRechargeConfirmDialog(
    biller: SavedBillerRecord,
    onDismiss: () -> Unit,
    onConfirmRecharge: () -> Unit,
    onBrowsePlans: () -> Unit
) {
    val amount = biller.lastAmount ?: 0.0
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = IndSurface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val rechargeLogoName = biller.operatorName.ifBlank { biller.billerName.ifBlank { biller.nickname } }
                if (biller.logoUrl.isNotBlank() ||
                    resolveOriginalBrandDrawable(rechargeLogoName, biller.categoryLabel) != null ||
                    resolveOfficialBrandLogoUrl(rechargeLogoName, biller.categoryLabel) != null
                ) {
                    OriginalBrandImageBadge(
                        name = rechargeLogoName,
                        categoryHint = biller.categoryLabel,
                        logoUrl = biller.logoUrl,
                        size = 40.dp
                    )
                } else {
                    SavedBillerBrandAvatar(brand = biller.brand, size = 40.dp)
                }
                Column {
                    Text(
                        text = "Quick Recharge",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = IndTextPrimary
                    )
                    Text(
                        text = "${biller.nickname} • ${biller.accountNumber}",
                        style = MaterialTheme.typography.labelSmall,
                        color = IndTextSecondary
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = IndCyanLight,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Repeat Last Plan",
                            style = MaterialTheme.typography.labelMedium,
                            color = IndCyanDark
                        )
                        Text(
                            text = formatInrCompact(amount),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = IndNavyHeader
                        )
                    }
                }
                Text(
                    text = "FREE (₹0 fee) via Wallet & UPI • Card fees apply",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = IndGreenDark
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmRecharge,
                colors = ButtonDefaults.buttonColors(containerColor = IndGreen),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("m247_confirm_one_click_recharge_btn")
            ) {
                Text("Recharge ${formatInrCompact(amount)}", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onBrowsePlans) {
                Text("Browse Plans", color = IndBlue, fontWeight = FontWeight.SemiBold)
            }
        }
    )
}

@Composable
private fun FinMoneyPayTopBar(
    uiState: Merchant247UiState,
    onBack: (() -> Unit)?,
    onRefreshBills: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        if (onBack != null) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(48.dp)
                    .testTag("m247_hub_back_btn")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.m247_back),
                    tint = Color.White
                )
            }
        }

        Row(
            modifier = Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = "FinMoney",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                letterSpacing = (-0.3).sp
            )
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(IndGreen)
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = IndGreen.copy(alpha = 0.24f),
                border = BorderStroke(1.dp, IndGreen.copy(alpha = 0.55f))
            ) {
                Text(
                    text = "pay",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = IndGreenLight,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 1.dp)
                )
            }
        }

        IconButton(
            onClick = onRefreshBills,
            enabled = uiState.isConfigured && !uiState.isPrefetchingBills,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .size(48.dp)
                .testTag("m247_refresh_wallet_btn")
        ) {
            if (uiState.isPrefetchingBills) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = Color.White,
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Refresh due bills",
                    tint = Color.White
                )
            }
        }
    }
}

@Composable
private fun BillsHeaderAndTrustStrip() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.m247_hub_title),
            style = MaterialTheme.typography.headlineSmall,
            fontSize = 23.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.4).sp,
            color = IndNavyHeader,
            modifier = Modifier.testTag("m247_bills_recharges_title")
        )
        BharatConnectBadge()
    }
}

@Composable
private fun UpcomingPaymentsSection(
    prefetchedBills: List<PrefetchedBillItem>,
    gmailDueBills: List<GmailDetectedBill>,
    isPrefetching: Boolean,
    payingBillId: String?,
    onOneClickPayPrefetched: (PrefetchedBillItem) -> Unit,
    onPayGmailBill: (GmailDetectedBill) -> Unit,
    onInspectGmailBill: (GmailDetectedBill) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .testTag("m247_upcoming_payments_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Upcoming Payments",
                style = MaterialTheme.typography.titleMedium,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.3).sp,
                color = IndNavyHeader
            )
            if (isPrefetching) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = BentoPillTone.MINT.bg
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 2.dp,
                            color = BentoPillTone.MINT.fg
                        )
                        Text(
                            text = "Checking dues...",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = BentoPillTone.MINT.fg
                        )
                    }
                }
            }
        }

        // 1. Live due bills fetched directly from Bharat Connect (BBPS) APIs, ordered by soonest due date
        val sortedPrefetched = remember(prefetchedBills) {
            Merchant247Validators.sortPrefetchedBillsByDueDate(prefetchedBills)
        }
        sortedPrefetched.forEach { bill ->
            val isPaying = payingBillId == bill.billerRecordId
            val displayDueDate = remember(bill.dueDate) {
                Merchant247Validators.sanitizeBillDate(bill.dueDate)
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("m247_prefetched_${bill.billerRecordId}"),
                shape = RoundedCornerShape(22.dp),
                color = Color.White,
                shadowElevation = 2.dp,
                border = BorderStroke(0.8.dp, HubCardBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (displayDueDate.isNotBlank()) {
                            Arrangement.SpaceBetween
                        } else {
                            Arrangement.End
                        },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (displayDueDate.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = BentoPillTone.SOFT_CORAL.bg
                            ) {
                                Text(
                                    text = "Due $displayDueDate",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = BentoPillTone.SOFT_CORAL.fg,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = BentoPillTone.MINT.bg
                        ) {
                            Text(
                                text = "Live BBPS Bill",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = BentoPillTone.MINT.fg,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val billLogoName = bill.billerName.trim()
                        if (bill.billerId.isNotBlank() ||
                            bill.logoUrl.isNotBlank() ||
                            resolveOriginalBrandDrawable(billLogoName, bill.categoryLabel) != null ||
                            resolveOfficialBrandLogoUrl(billLogoName, bill.categoryLabel) != null
                        ) {
                            BbpsBillerBrandIcon(
                                biller = BbpsBiller(
                                    billerId = bill.billerId,
                                    billerName = billLogoName,
                                    categoryName = bill.categoryLabel,
                                    logoUrl = bill.logoUrl
                                ),
                                categoryHint = bill.categoryLabel,
                                size = 46.dp
                            )
                        } else {
                            SavedBillerBrandAvatar(brand = bill.brand, size = 46.dp)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = bill.billerName,
                                style = MaterialTheme.typography.labelSmall,
                                color = IndTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = bill.accountNumber,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = IndNavyHeader,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = bill.customerName.ifBlank { "FREE via Wallet & UPI" },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = IndGreenDark,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = { onOneClickPayPrefetched(bill) },
                            enabled = !isPaying,
                            colors = ButtonDefaults.buttonColors(containerColor = IndGreen),
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .testTag("m247_one_click_pay_${bill.billerRecordId}")
                        ) {
                            if (isPaying) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = Color.White,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text(
                                    text = "Pay ${formatInrCompact(bill.billAmount)}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Unpaid Credit Card & Utility Statements detected from Gmail (CRED-inspired)
        gmailDueBills.forEach { bill ->
            val daysLeft = bill.daysUntilDue()
            val dueHeader = when {
                daysLeft != null && daysLeft < 0 -> "Overdue • ${bill.dueDateText}"
                daysLeft != null && daysLeft == 0 -> "Due Today"
                daysLeft != null && daysLeft in 1..7 && bill.dueDateText.isNotBlank() ->
                    "Due ${bill.dueDateText} • ${daysLeft}d left"
                bill.dueDateText.isNotBlank() -> "Due ${bill.dueDateText}"
                else -> "Statement Due"
            }
            Surface(
                onClick = { onInspectGmailBill(bill) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("m247_gmail_due_${bill.id}"),
                shape = RoundedCornerShape(22.dp),
                color = Color.White,
                shadowElevation = 2.dp,
                border = BorderStroke(0.8.dp, HubCardBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = BentoPillTone.SOFT_CORAL.bg
                        ) {
                            Text(
                                text = dueHeader,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = BentoPillTone.SOFT_CORAL.fg,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = BentoPillTone.ICE_SKY.bg
                        ) {
                            Text(
                                text = "Gmail Statement",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = BentoPillTone.ICE_SKY.fg,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        BbpsBillerBrandIcon(
                            biller = BbpsBiller(
                                billerId = bill.id,
                                billerName = bill.issuerName,
                                categoryName = bill.categoryLabel
                            ),
                            categoryHint = bill.categoryLabel,
                            size = 46.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = listOfNotNull(
                                    bill.issuerName,
                                    bill.cardVariant.takeIf { it.isNotBlank() && it != bill.categoryLabel }
                                ).joinToString(" • "),
                                style = MaterialTheme.typography.labelSmall,
                                color = IndTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = bill.maskedAccount,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = IndNavyHeader,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (bill.minimumAmountDue != null) {
                                    "Min due ${formatInrCompact(bill.minimumAmountDue)} • Tap for statement"
                                } else {
                                    "${bill.categoryLabel} • Tap for statement"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = IndGreenDark,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = { onPayGmailBill(bill) },
                            colors = ButtonDefaults.buttonColors(containerColor = IndNavyHeader),
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .testTag("m247_gmail_due_pay_${bill.id}")
                        ) {
                            Text(
                                text = "Pay ${formatInrCompact(bill.totalAmountDue)}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun YourBillersSection(
    savedBillers: List<SavedBillerRecord>,
    prefetchedBills: List<PrefetchedBillItem>,
    billerFetchStatuses: Map<String, String>,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onSelectBiller: (SavedBillerRecord) -> Unit,
    onManageClick: () -> Unit
) {
    val dueByCanonicalKey = remember(prefetchedBills) {
        prefetchedBills.associateBy {
            BbpsBillHelpers.canonicalBillerKey(it.billerId, it.accountNumber, it.brand)
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .testTag("m247_your_billers_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Your billers",
                style = MaterialTheme.typography.titleMedium,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.3).sp,
                color = IndNavyHeader
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (savedBillers.size > 8) {
                    Surface(
                        onClick = onToggleExpand,
                        shape = RoundedCornerShape(999.dp),
                        color = Color.White,
                        border = BorderStroke(0.8.dp, HubCardBorder),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                            Text(
                                text = if (expanded) "Show less" else "See more",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = IndCyanDark
                            )
                        }
                    }
                }
                Surface(
                    onClick = onManageClick,
                    shape = RoundedCornerShape(999.dp),
                    color = Color.White,
                    border = BorderStroke(0.8.dp, HubCardBorder),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("m247_add_manage_biller_btn")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                        Text(
                            text = "Manage",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = IndBlue
                        )
                    }
                }
            }
        }

        val visibleBillers = if (expanded) savedBillers else savedBillers.take(8)
        visibleBillers.chunked(4).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowItems.forEach { biller ->
                    val canonical = BbpsBillHelpers.canonicalBillerKey(biller.billerId, biller.accountNumber, biller.brand)
                    val matchedDue = dueByCanonicalKey[canonical]
                    SavedBillerGridItem(
                        biller = biller,
                        dueBill = matchedDue,
                        fetchStatus = billerFetchStatuses[biller.id],
                        onClick = { onSelectBiller(biller) },
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(4 - rowItems.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SavedBillerGridItem(
    biller: SavedBillerRecord,
    dueBill: PrefetchedBillItem?,
    fetchStatus: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isRecharge = biller.isRechargeBased
    val (badgeText, pillTone) = when {
        dueBill != null && dueBill.billAmount > 0.0 ->
            "Due ${formatInrCompact(dueBill.billAmount)}" to BentoPillTone.SOFT_CORAL
        isRecharge && biller.brand.isMobileRecharge && (biller.lastAmount ?: 0.0) > 0.0 ->
            formatInrCompact(biller.lastAmount ?: 0.0) to BentoPillTone.MINT
        isRecharge ->
            "Recharge" to BentoPillTone.CHAMBER_AMBER
        !fetchStatus.isNullOrBlank() -> {
            val shortStatus = when {
                fetchStatus.contains("No due", ignoreCase = true) -> "No due"
                fetchStatus.contains("Timed out", ignoreCase = true) -> "Retry"
                fetchStatus.contains("enter details", ignoreCase = true) -> "Add info"
                fetchStatus.contains("verify", ignoreCase = true) -> "Verify"
                fetchStatus.contains("amount", ignoreCase = true) -> "Pay now"
                else -> "Check"
            }
            val tone = if (shortStatus == "No due") BentoPillTone.MINT else BentoPillTone.ICE_SKY
            shortStatus to tone
        }
        biller.isNew -> "NEW" to BentoPillTone.ICE_SKY
        else -> null to BentoPillTone.ICE_SKY
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = Color.White,
        shadowElevation = 2.dp,
        border = BorderStroke(0.8.dp, HubCardBorder),
        modifier = modifier.testTag("m247_saved_biller_${biller.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(16.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                if (badgeText != null) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = pillTone.bg
                    ) {
                        Text(
                            text = badgeText,
                            color = pillTone.fg,
                            fontSize = 7.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            lineHeight = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp),
                contentAlignment = Alignment.Center
            ) {
                val effectiveName = biller.billerName.ifBlank {
                    biller.operatorName.ifBlank { biller.nickname }
                }
                if (biller.billerId.isNotBlank() ||
                    biller.logoUrl.isNotBlank() ||
                    resolveOriginalBrandDrawable(effectiveName, biller.categoryLabel) != null ||
                    resolveOfficialBrandLogoUrl(effectiveName, biller.categoryLabel) != null
                ) {
                    BbpsBillerBrandIcon(
                        biller = BbpsBiller(
                            billerId = biller.billerId,
                            billerName = effectiveName,
                            categoryName = biller.categoryLabel,
                            logoUrl = biller.logoUrl
                        ),
                        categoryHint = biller.categoryLabel,
                        size = 40.dp
                    )
                } else {
                    SavedBillerBrandAvatar(brand = biller.brand, size = 40.dp)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = biller.categoryLabel,
                    fontSize = 9.sp,
                    lineHeight = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF9D174D),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                BentoDiagonalArrowBadge(size = 16.dp)
            }

            Text(
                text = biller.nickname,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.ExtraBold,
                color = IndNavyHeader,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = biller.accountNumber,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                color = IndTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CategoryStripSection(
    title: String,
    badgeText: String,
    badgeTone: BentoPillTone,
    subtitle: String,
    tiles: List<PayBillTileSpec>,
    onSelectTile: (PayBillTileSpec) -> Unit,
    actionLabel: String,
    onAction: () -> Unit,
    animPhase: Float,
    animPulse: Float
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 17.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.3).sp,
                        color = IndNavyHeader
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = badgeTone.bg
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = badgeTone.fg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.5.dp)
                        )
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = IndTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                onClick = onAction,
                shape = RoundedCornerShape(999.dp),
                color = Color.White,
                border = BorderStroke(0.8.dp, HubCardBorder),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = IndBlue
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            tiles.forEach { spec ->
                BillCategoryTile(
                    label = spec.label,
                    iconType = spec.iconType,
                    badgeText = spec.badgeText,
                    subtitleTag = spec.subtitleTag,
                    pillTone = spec.pillTone,
                    animPhase = animPhase,
                    animPulse = animPulse,
                    onClick = { onSelectTile(spec) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag(spec.testTag)
                )
            }
        }
    }
}

@Composable
private fun ExpressBillPaySpotlightCard(
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(MidnightHeroGradient))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("m247_service_${Merchant247ServiceType.HIGH_COMMISSION_BBPS.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(IndGreen.copy(alpha = 0.25f))
                        .border(1.dp, IndGreen.copy(alpha = 0.6f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = "Express Bill Pay",
                        tint = IndGreenLight,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "EXPRESS BILL PAY",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = IndGreenLight,
                        letterSpacing = 0.6.sp
                    )
                    Text(
                        text = "Fast Local Utility Billers",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "Electricity, gas, water & municipal bills in seconds",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color.White
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Pay Now",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = IndNavyHeader
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = IndNavyHeader,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PayBillsHeaderRow(
    expanded: Boolean,
    onToggleSeeMore: () -> Unit,
    onBrowseAllBbps: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Utilities & Bills",
            style = MaterialTheme.typography.titleMedium,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.3).sp,
            color = IndNavyHeader
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                onClick = onToggleSeeMore,
                shape = RoundedCornerShape(999.dp),
                color = Color.White,
                border = BorderStroke(0.8.dp, HubCardBorder),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("m247_pay_bills_see_more_btn")
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                    Text(
                        text = if (expanded) "Show less" else "See more",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = IndCyanDark
                    )
                }
            }
            Surface(
                onClick = onBrowseAllBbps,
                shape = RoundedCornerShape(999.dp),
                color = IndNavyHeader,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("m247_service_${Merchant247ServiceType.BBPS.id}")
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                    Text(
                        text = "All billers",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun PayBillTileGridRow(
    rowTiles: List<PayBillTileSpec>,
    onSelectTile: (PayBillTileSpec) -> Unit,
    animPhase: Float,
    animPulse: Float
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        rowTiles.forEach { spec ->
            BillCategoryTile(
                label = spec.label,
                iconType = spec.iconType,
                badgeText = spec.badgeText,
                subtitleTag = spec.subtitleTag,
                pillTone = spec.pillTone,
                animPhase = animPhase,
                animPulse = animPulse,
                onClick = { onSelectTile(spec) },
                modifier = Modifier
                    .weight(1f)
                    .testTag(spec.testTag)
            )
        }
        repeat((3 - rowTiles.size).coerceAtLeast(0)) {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun ServiceUnavailableNoticeCard() {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("m247_setup_notice"),
        shape = RoundedCornerShape(20.dp),
        color = BentoPillTone.CHAMBER_AMBER.bg,
        border = BorderStroke(1.dp, IndAmber.copy(alpha = 0.25f))
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Security,
                contentDescription = null,
                tint = BentoPillTone.CHAMBER_AMBER.fg,
                modifier = Modifier.size(22.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Bill payments are currently offline",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = IndNavyHeader
                )
                Text(
                    text = "You can still save your billers now and pay as soon as service is back online.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IndTextSecondary
                )
            }
        }
    }
}

@Composable
internal fun Merchant247TransactionCard(
    record: Merchant247TransactionRecord,
    isLoading: Boolean,
    onCheckStatus: () -> Unit
) {
    val statusTone = when (record.status) {
        Merchant247TxStatus.SUCCESS -> SleekTxStatusTone.SUCCESS
        Merchant247TxStatus.PENDING -> SleekTxStatusTone.PENDING
        Merchant247TxStatus.FAILED -> SleekTxStatusTone.FAILED
        Merchant247TxStatus.REFUNDED -> SleekTxStatusTone.INFO
        Merchant247TxStatus.UNKNOWN -> SleekTxStatusTone.NEUTRAL
    }

    val (leadingIcon, leadingTint) = remember(record.serviceType, record.title) {
        val lower = record.title.lowercase(Locale.US)
        when {
            lower.contains("gas") || lower.contains("electric") || lower.contains("power") ->
                Icons.Default.Bolt to Color(0xFFF59E0B)
            lower.contains("fastag") || lower.contains("toll") ->
                Icons.Default.DirectionsCar to Color(0xFF10B981)
            lower.contains("credit") || lower.contains("card") ->
                Icons.Default.CreditCard to Color(0xFF4F46E5)
            record.serviceType == Merchant247ServiceType.MOBILE_RECHARGE || lower.contains("mobile") || lower.contains("recharge") || lower.contains("dth") ->
                Icons.Default.PhoneAndroid to Color(0xFF9333EA)
            record.serviceType == Merchant247ServiceType.CIBIL_REPORT ->
                Icons.Default.VerifiedUser to Color(0xFF0D9488)
            record.serviceType == Merchant247ServiceType.HIGH_COMMISSION_BBPS ->
                Icons.Default.SwapHoriz to Color(0xFF2563EB)
            else ->
                Icons.AutoMirrored.Filled.ReceiptLong to Color(0xFF4F46E5)
        }
    }

    SleekTransactionCardShell(
        modifier = Modifier.testTag("m247_tx_${record.id}"),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val hasBrandLogo = remember(record.title, record.serviceType) {
                        resolveOriginalBrandDrawable(record.title, record.serviceType.title) != null ||
                            resolveOfficialBrandLogoUrl(record.title, record.serviceType.title) != null
                    }
                    if (hasBrandLogo) {
                        OriginalBrandImageBadge(
                            name = record.title,
                            categoryHint = record.serviceType.title,
                            size = 44.dp,
                            shape = CircleShape,
                            showBorder = true
                        )
                    } else {
                        SleekTransactionIconDisc(
                            icon = leadingIcon,
                            iconTint = leadingTint,
                            contentDescription = record.title,
                            discSize = 44.dp,
                            iconSize = 21.dp
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = record.title,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = SleekTxTokens.TitleInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = record.subtitle.ifBlank { record.partnerReference.ifBlank { record.transactionId } },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = SleekTxTokens.SubtitleSlate,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = String.format(Locale.US, "₹%.2f", record.amount),
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = SleekTxTokens.ExpenseAmountInk,
                        maxLines = 1,
                        softWrap = false
                    )
                    SleekTransactionStatusPill(
                        label = record.status.label,
                        tone = statusTone
                    )
                }
            }

            if (record.message.isNotBlank()) {
                Text(
                    text = record.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = SleekTxTokens.SubtitleSlate
                )
            }

            OutlinedButton(
                onClick = onCheckStatus,
                enabled = !isLoading,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, SleekTxTokens.CardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("m247_check_status_${record.id}")
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = stringResource(R.string.m247_check_status), fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun formatInrCompact(amount: Double): String {
    val formatter = NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN")).apply {
        maximumFractionDigits = if (amount % 1.0 == 0.0) 0 else 2
    }
    return "₹${formatter.format(amount)}"
}

@Composable
internal fun Merchant247FeedbackBanners(
    errorMessage: String?,
    bannerMessage: String?,
    onDismiss: () -> Unit
) {
    AnimatedVisibility(visible = !errorMessage.isNullOrBlank()) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("m247_error_banner"),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = IndRedLight),
            border = BorderStroke(1.dp, IndRed.copy(alpha = 0.35f))
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ErrorOutline,
                    contentDescription = null,
                    tint = IndRedDark
                )
                Text(
                    text = errorMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = IndRedDark,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = IndRedDark),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("OK", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }

    AnimatedVisibility(visible = !bannerMessage.isNullOrBlank()) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("m247_success_banner"),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = IndGreenLight),
            border = BorderStroke(1.dp, IndGreen.copy(alpha = 0.35f))
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = IndGreenDark
                )
                Text(
                    text = bannerMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = IndGreenDark,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

internal fun statusColors(status: Merchant247TxStatus): Pair<Color, Color> = when (status) {
    Merchant247TxStatus.SUCCESS -> StatusApprovedBg to StatusApprovedText
    Merchant247TxStatus.PENDING -> StatusPendingBg to StatusPendingText
    Merchant247TxStatus.FAILED -> StatusRejectedBg to StatusRejectedText
    Merchant247TxStatus.REFUNDED -> StatusSettledBg to StatusSettledText
    Merchant247TxStatus.UNKNOWN -> StatusSettledBg to StatusSettledText
}
