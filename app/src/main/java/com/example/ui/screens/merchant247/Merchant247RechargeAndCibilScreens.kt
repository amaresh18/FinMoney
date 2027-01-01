package com.example.ui.screens.merchant247

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.merchant247.CibilFetchRequest
import com.example.merchant247.Merchant247UiState
import com.example.merchant247.Merchant247Validators
import com.example.merchant247.MobileOperator
import com.example.ui.theme.IndAmber
import com.example.ui.theme.IndAmberLight
import com.example.ui.theme.IndBackground
import com.example.ui.theme.IndBlue
import com.example.ui.theme.IndBlueLight
import com.example.ui.theme.IndBorder
import com.example.ui.theme.IndGreen
import com.example.ui.theme.IndGreenDark
import com.example.ui.theme.IndGreenLight
import com.example.ui.theme.IndNavyHeader
import com.example.ui.theme.IndTextPrimary
import com.example.ui.theme.IndTextSecondary
import java.util.Locale

private val QUICK_RECHARGE_AMOUNTS = listOf(199, 239, 299, 349, 666)

@Composable
fun MobileRechargeScreen(
    uiState: Merchant247UiState,
    onBack: () -> Unit,
    onRefreshOperators: () -> Unit,
    onSelectOperator: (MobileOperator) -> Unit,
    onFetchPlans: (String) -> Unit,
    onSubmitRecharge: (String, String, String?) -> Unit,
    onDismissAlert: () -> Unit
) {
    val defaultMobile = uiState.prefillMobileNumber.ifBlank { uiState.userDefaultMobile }
    var mobileNumber by rememberSaveable(defaultMobile) { mutableStateOf(defaultMobile) }
    var amountText by rememberSaveable(uiState.prefillAmountText) { mutableStateOf(uiState.prefillAmountText) }
    var regionCode by rememberSaveable { mutableStateOf("") }
    var lastAutoFetchedNumber by rememberSaveable { mutableStateOf("") }
    var pendingAutoCollapseNumber by rememberSaveable { mutableStateOf("") }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedTabId by rememberSaveable { mutableStateOf(MobileRechargePlanHelper.TAB_ALL) }
    var filterState by remember { mutableStateOf(RechargePlanFilterState()) }
    var isEditingDetails by rememberSaveable { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showMoreCategoriesSheet by remember { mutableStateOf(false) }
    var detailPlan by remember { mutableStateOf<ParsedRechargePlan?>(null) }
    val collapsedSections = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(defaultMobile) {
        if (mobileNumber.isBlank() && defaultMobile.isNotBlank()) {
            mobileNumber = defaultMobile
        }
    }

    val plansResultForCurrent = uiState.mobilePlansResult?.takeIf {
        it.number == mobileNumber || (mobileNumber.isBlank() && it.plans.isNotEmpty())
    }
    val rawPlans = plansResultForCurrent?.plans.orEmpty()
    val isValidIndianMobile = Merchant247Validators.isValidIndianMobile(mobileNumber)
    val isFetchingForCurrent = uiState.isFetchingPlans ||
        (uiState.isLoading && rawPlans.isEmpty() && isValidIndianMobile && uiState.isConfigured)

    // Automatically fetch plans as soon as a valid 10-digit Indian mobile number is entered
    LaunchedEffect(mobileNumber, uiState.isConfigured) {
        if (mobileNumber.length < 10) {
            lastAutoFetchedNumber = ""
            pendingAutoCollapseNumber = ""
            return@LaunchedEffect
        }
        if (uiState.isConfigured &&
            isValidIndianMobile &&
            mobileNumber != lastAutoFetchedNumber &&
            uiState.mobilePlansResult?.number != mobileNumber
        ) {
            lastAutoFetchedNumber = mobileNumber
            pendingAutoCollapseNumber = mobileNumber
            onFetchPlans(mobileNumber)
        }
    }

    // Auto-collapse the editor once auto-fetched plans for the new number arrive
    LaunchedEffect(plansResultForCurrent?.number, rawPlans.size, uiState.isFetchingPlans) {
        if (pendingAutoCollapseNumber.isNotBlank() &&
            plansResultForCurrent?.number == pendingAutoCollapseNumber &&
            rawPlans.isNotEmpty() &&
            !uiState.isFetchingPlans
        ) {
            isEditingDetails = false
            pendingAutoCollapseNumber = ""
        }
    }

    val parsedPlans = remember(rawPlans) { MobileRechargePlanHelper.parseAll(rawPlans) }
    val categoryTabs = remember(parsedPlans) { MobileRechargePlanHelper.buildCategoryTabs(parsedPlans) }
    val quickChips = remember(parsedPlans, filterState) {
        MobileRechargePlanHelper.buildQuickChips(parsedPlans, filterState)
    }

    LaunchedEffect(categoryTabs) {
        if (selectedTabId != MobileRechargePlanHelper.TAB_ALL && categoryTabs.none { it.id == selectedTabId }) {
            selectedTabId = MobileRechargePlanHelper.TAB_ALL
        }
    }

    val filteredPlans = remember(parsedPlans, selectedTabId, filterState, searchQuery) {
        MobileRechargePlanHelper.filterAndSort(parsedPlans, selectedTabId, filterState, searchQuery)
    }

    val showEditorCard = parsedPlans.isEmpty() || isEditingDetails
    val parsedAmount = amountText.trim().toDoubleOrNull() ?: 0.0
    val numericSearchAmount = searchQuery.trim().filter { it.isDigit() || it == '.' }
        .takeIf { it.isNotBlank() && it == searchQuery.trim() }
        ?.toDoubleOrNull()
        ?.takeIf { it >= 10.0 && it <= 100000.0 }

    val activeOperatorName = uiState.selectedOperator?.operatorName?.takeIf { it.isNotBlank() }
        ?: plansResultForCurrent?.operatorName.orEmpty()
    val activeOperatorLogo = uiState.selectedOperator?.logoUrl.orEmpty()
    val activeCircle = plansResultForCurrent?.circleName?.takeIf { it.isNotBlank() }
        ?: plansResultForCurrent?.regionCode.orEmpty()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(IndBackground)
            .testTag("m247_recharge_screen")
    ) {
        // CRED x MyJio clean top header
        RechargeCredTopHeader(
            operatorName = activeOperatorName,
            operatorLogoUrl = activeOperatorLogo,
            circleLabel = activeCircle,
            mobileNumber = mobileNumber,
            showEditButton = parsedPlans.isNotEmpty(),
            onBack = onBack,
            onEditClick = { isEditingDetails = !isEditingDetails }
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("m247_plans_list"),
                contentPadding = PaddingValues(bottom = if (parsedPlans.isNotEmpty()) 24.dp else 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!uiState.errorMessage.isNullOrBlank() || !uiState.bannerMessage.isNullOrBlank()) {
                    item {
                        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            Merchant247FeedbackBanners(
                                errorMessage = uiState.errorMessage,
                                bannerMessage = uiState.bannerMessage,
                                onDismiss = onDismissAlert
                            )
                        }
                    }
                }

                // Inline number + operator editor (always visible before plans load; toggled by pencil button after)
                item {
                    androidx.compose.animation.AnimatedVisibility(visible = showEditorCard) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            border = BorderStroke(1.dp, IndBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = mobileNumber,
                                    onValueChange = { raw ->
                                        val digits = raw.filter(Char::isDigit)
                                        val cleaned = when {
                                            digits.length == 12 && digits.startsWith("91") -> digits.drop(2)
                                            digits.length == 11 && digits.startsWith("0") -> digits.drop(1)
                                            digits.length > 10 -> digits.takeLast(10)
                                            else -> digits
                                        }
                                        if (cleaned != mobileNumber) {
                                            mobileNumber = cleaned
                                            if (cleaned.length < 10) {
                                                lastAutoFetchedNumber = ""
                                                pendingAutoCollapseNumber = ""
                                            }
                                        }
                                    },
                                    label = { Text("10-Digit Mobile Number") },
                                    supportingText = when {
                                        mobileNumber.length == 10 && !isValidIndianMobile -> {
                                            { Text("Enter a valid Indian mobile number starting with 6–9.") }
                                        }
                                        !uiState.isConfigured -> {
                                            { Text("Configure Merchant247 API to auto-fetch live plans.") }
                                        }
                                        isFetchingForCurrent -> {
                                            { Text("Fetching plans for +91 $mobileNumber…") }
                                        }
                                        else -> null
                                    },
                                    isError = mobileNumber.length == 10 && !isValidIndianMobile,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    trailingIcon = if (isFetchingForCurrent) {
                                        {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = IndBlue
                                            )
                                        }
                                    } else null,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("m247_recharge_number_input")
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Select Operator",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = IndTextPrimary
                                    )
                                    IconButton(onClick = onRefreshOperators) {
                                        Icon(Icons.Default.Refresh, contentDescription = "Refresh operators", tint = IndBlue)
                                    }
                                }

                                if (uiState.operators.isEmpty()) {
                                    Text(
                                        text = "Tap refresh to load mobile operators.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = IndTextSecondary
                                    )
                                } else {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(uiState.operators, key = { it.operatorId }) { op ->
                                            FilterChip(
                                                selected = uiState.selectedOperator?.operatorId == op.operatorId,
                                                onClick = { onSelectOperator(op) },
                                                leadingIcon = {
                                                    OriginalBrandImageBadge(
                                                        name = op.operatorName,
                                                        categoryHint = "Mobile Recharge",
                                                        logoUrl = op.logoUrl,
                                                        size = 24.dp,
                                                        showBorder = false
                                                    )
                                                },
                                                label = { Text(op.operatorName) },
                                                modifier = Modifier.testTag("m247_operator_${op.operatorId}")
                                            )
                                        }
                                    }
                                }

                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(QUICK_RECHARGE_AMOUNTS) { quickAmt ->
                                        FilterChip(
                                            selected = amountText == quickAmt.toString(),
                                            onClick = { amountText = quickAmt.toString() },
                                            label = { Text("₹$quickAmt", fontWeight = FontWeight.SemiBold) }
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = amountText,
                                    onValueChange = { amountText = it },
                                    label = { Text("Recharge Amount (₹)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("m247_recharge_amount_input")
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            lastAutoFetchedNumber = mobileNumber
                                            pendingAutoCollapseNumber = mobileNumber
                                            onFetchPlans(mobileNumber)
                                            if (parsedPlans.isNotEmpty() && plansResultForCurrent?.number == mobileNumber) {
                                                isEditingDetails = false
                                            }
                                        },
                                        enabled = !isFetchingForCurrent,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(50.dp)
                                            .testTag("m247_recharge_plans_btn")
                                    ) {
                                        Text(if (isFetchingForCurrent) "Fetching…" else "Browse Plans")
                                    }

                                    Button(
                                        onClick = {
                                            onSubmitRecharge(
                                                mobileNumber,
                                                amountText,
                                                regionCode.takeIf { it.isNotBlank() } ?: uiState.mobilePlansResult?.regionCode
                                            )
                                        },
                                        enabled = !uiState.isLoading,
                                        colors = ButtonDefaults.buttonColors(containerColor = IndGreen),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1.25f)
                                            .height(50.dp)
                                            .testTag("m247_recharge_pay_btn")
                                    ) {
                                        if (uiState.isLoading) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(20.dp),
                                                color = Color.White,
                                                strokeWidth = 2.dp
                                            )
                                        } else {
                                            Text(
                                                text = if (parsedAmount > 0.0) {
                                                    "Pay ₹${String.format(Locale.US, "%.0f", parsedAmount)}"
                                                } else {
                                                    "Recharge Now"
                                                },
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Live inline status while auto-fetching or when fetch returns no plans
                if (isFetchingForCurrent && parsedPlans.isEmpty()) {
                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .testTag("m247_plans_loading_card"),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            border = BorderStroke(1.dp, IndBorder)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.5.dp,
                                    color = IndBlue
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "Fetching plans for +91 $mobileNumber",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = IndNavyHeader
                                    )
                                    Text(
                                        text = "Checking live operator & circle plans…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = IndTextSecondary
                                    )
                                }
                            }
                        }
                    }
                } else if (!isFetchingForCurrent &&
                    parsedPlans.isEmpty() &&
                    plansResultForCurrent?.number == mobileNumber &&
                    isValidIndianMobile &&
                    uiState.errorMessage.isNullOrBlank()
                ) {
                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .testTag("m247_plans_empty_card"),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            border = BorderStroke(1.dp, IndBorder)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "No plans returned for $mobileNumber",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = IndNavyHeader
                                    )
                                    Text(
                                        text = plansResultForCurrent?.rawSummary
                                            ?.takeIf { it.isNotBlank() && it.contains("Response shape:") }
                                            ?: "You can retry or enter a recharge amount directly above.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = IndTextSecondary
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        lastAutoFetchedNumber = mobileNumber
                                        pendingAutoCollapseNumber = mobileNumber
                                        onFetchPlans(mobileNumber)
                                    },
                                    modifier = Modifier.testTag("m247_plans_retry_btn")
                                ) {
                                    Text("Retry", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // Search bar + underline category tabs + quick filter chips when plans exist
                if (parsedPlans.isNotEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color.White)
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            RechargePlanSearchBar(
                                query = searchQuery,
                                onQueryChange = { searchQuery = it }
                            )
                        }
                    }

                    // Instant custom-amount recharge pill when typing a numeric amount in search
                    if (numericSearchAmount != null) {
                        item {
                            val customAmtStr = if (numericSearchAmount % 1.0 == 0.0) {
                                numericSearchAmount.toLong().toString()
                            } else {
                                String.format(Locale.US, "%.2f", numericSearchAmount)
                            }
                            Surface(
                                onClick = {
                                    amountText = customAmtStr
                                    onSubmitRecharge(
                                        mobileNumber,
                                        customAmtStr,
                                        regionCode.takeIf { it.isNotBlank() } ?: uiState.mobilePlansResult?.regionCode
                                    )
                                },
                                shape = RoundedCornerShape(14.dp),
                                color = IndGreenLight,
                                border = BorderStroke(1.dp, IndGreen.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .testTag("m247_custom_amount_recharge_btn")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Bolt,
                                            contentDescription = null,
                                            tint = IndGreenDark,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "Recharge ₹$customAmtStr directly",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = IndGreenDark
                                        )
                                    }
                                    Text(
                                        text = "Pay →",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = IndGreenDark
                                    )
                                }
                            }
                        }
                    }

                    // MyJio-style category tabs with floating "More >" pill
                    item {
                        RechargeCategoryTabStrip(
                            tabs = categoryTabs,
                            selectedTabId = selectedTabId,
                            onSelectTab = { selectedTabId = it },
                            onOpenMoreCategories = { showMoreCategoriesSheet = true }
                        )
                    }

                    // MyJio-style quick filter chips directly under tabs
                    if (quickChips.isNotEmpty()) {
                        item {
                            RechargeQuickFilterStrip(
                                chips = quickChips,
                                activeFilterCount = filterState.activeFilterCount,
                                onOpenFilters = { showFilterSheet = true },
                                onToggleChip = { chipId ->
                                    filterState = MobileRechargePlanHelper.toggleQuickChip(filterState, chipId)
                                }
                            )
                        }
                    }

                    // Filtered empty state
                    if (filteredPlans.isEmpty()) {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 40.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.SearchOff,
                                    contentDescription = null,
                                    tint = IndTextSecondary,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = "No matching plans found",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = IndNavyHeader
                                )
                                Text(
                                    text = "Try clearing your search or filters to see all ${parsedPlans.size} plans.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IndTextSecondary
                                )
                                TextButton(
                                    onClick = {
                                        searchQuery = ""
                                        filterState = RechargePlanFilterState()
                                        selectedTabId = MobileRechargePlanHelper.TAB_ALL
                                    }
                                ) {
                                    Text("Reset Filters", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    } else if (selectedTabId == MobileRechargePlanHelper.TAB_ALL &&
                        searchQuery.isBlank() &&
                        !filterState.hasContentFilters &&
                        filterState.sort == RechargePlanSortOption.RECOMMENDED
                    ) {
                        // Grouped collapsible sections (MyJio style)
                        val grouped = filteredPlans.groupBy { it.normalizedCategory }
                        val orderedKeys = categoryTabs.filter { it.id != MobileRechargePlanHelper.TAB_ALL }.map { it.id }
                        orderedKeys.forEach { catKey ->
                            val sectionPlans = grouped[catKey].orEmpty()
                            if (sectionPlans.isNotEmpty()) {
                                val isExpanded = collapsedSections[catKey] != true
                                item(key = "sec_hdr_$catKey") {
                                    RechargeSectionHeader(
                                        title = catKey,
                                        count = sectionPlans.size,
                                        expanded = isExpanded,
                                        onToggle = { collapsedSections[catKey] = isExpanded }
                                    )
                                }
                                if (isExpanded) {
                                    items(
                                        count = sectionPlans.size,
                                        key = { idx -> "sec_${catKey}_${idx}_${sectionPlans[idx].amountDisplay}" }
                                    ) { idx ->
                                        val plan = sectionPlans[idx]
                                        RechargeHybridPlanCard(
                                            plan = plan,
                                            isLoading = uiState.isLoading,
                                            isSelectedAmount = amountText == plan.amountDisplay,
                                            onOpenDetails = { detailPlan = plan },
                                            onPayClick = {
                                                amountText = plan.amountDisplay
                                                val reg = plan.raw.regionCode ?: regionCode.takeIf { it.isNotBlank() } ?: uiState.mobilePlansResult?.regionCode
                                                onSubmitRecharge(mobileNumber, plan.amountDisplay, reg)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        // Flat filtered/sorted list with clear count header
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${filteredPlans.size} ${if (filteredPlans.size == 1) "plan" else "plans"} available",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = IndNavyHeader
                                )
                                if (filterState.sort != RechargePlanSortOption.RECOMMENDED) {
                                    Text(
                                        text = filterState.sort.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = IndBlue
                                    )
                                }
                            }
                        }
                        items(
                            count = filteredPlans.size,
                            key = { idx -> "flt_${idx}_${filteredPlans[idx].normalizedCategory}_${filteredPlans[idx].amountDisplay}" }
                        ) { idx ->
                            val plan = filteredPlans[idx]
                            RechargeHybridPlanCard(
                                plan = plan,
                                isLoading = uiState.isLoading,
                                isSelectedAmount = amountText == plan.amountDisplay,
                                onOpenDetails = { detailPlan = plan },
                                onPayClick = {
                                    amountText = plan.amountDisplay
                                    val reg = plan.raw.regionCode ?: regionCode.takeIf { it.isNotBlank() } ?: uiState.mobilePlansResult?.regionCode
                                    onSubmitRecharge(mobileNumber, plan.amountDisplay, reg)
                                }
                            )
                        }
                    }
                }

                // Last recharge status card
                uiState.lastRechargeResult?.let { res ->
                    item {
                        val (bg, fg) = statusColors(res.status)
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = bg)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Recharge ${res.status.label}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = fg
                                )
                                Text(
                                    "Number: ${res.number} • ₹${String.format(Locale.US, "%.2f", res.amount)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = fg
                                )
                                if (res.transactionId.isNotBlank()) {
                                    Text("Ref: ${res.transactionId}", style = MaterialTheme.typography.bodySmall, color = fg)
                                }
                            }
                        }
                    }
                }
            }
        }

        // CRED-style sticky bottom FILTERS pill bar when plans are loaded
        if (parsedPlans.isNotEmpty()) {
            RechargeStickyFiltersBar(
                activeFilterCount = filterState.activeFilterCount,
                sortLabel = filterState.sort.label,
                onClick = { showFilterSheet = true }
            )
        }
    }

    // Bottom sheets
    detailPlan?.let { selected ->
        RechargePlanDetailSheet(
            plan = selected,
            operatorName = activeOperatorName,
            mobileNumber = mobileNumber,
            isLoading = uiState.isLoading,
            onDismiss = { detailPlan = null },
            onPayClick = {
                amountText = selected.amountDisplay
                val reg = selected.raw.regionCode ?: regionCode.takeIf { it.isNotBlank() } ?: uiState.mobilePlansResult?.regionCode
                detailPlan = null
                onSubmitRecharge(mobileNumber, selected.amountDisplay, reg)
            }
        )
    }

    if (showFilterSheet) {
        RechargeFilterSheet(
            currentFilter = filterState,
            allParsedPlans = parsedPlans,
            selectedTabId = selectedTabId,
            searchQuery = searchQuery,
            onDismiss = { showFilterSheet = false },
            onApply = { updated ->
                filterState = updated
                showFilterSheet = false
            }
        )
    }

    if (showMoreCategoriesSheet) {
        RechargeMoreCategoriesSheet(
            tabs = categoryTabs,
            selectedTabId = selectedTabId,
            onDismiss = { showMoreCategoriesSheet = false },
            onSelectTab = { selectedTabId = it }
        )
    }
}

@Composable
fun CibilReportScreen(
    uiState: Merchant247UiState,
    onBack: () -> Unit,
    onRefreshQuote: () -> Unit,
    onSubmitFetch: (CibilFetchRequest) -> Unit,
    onPollStatus: (String) -> Unit,
    onDismissAlert: () -> Unit
) {
    var fullName by rememberSaveable(uiState.userDefaultName) { mutableStateOf(uiState.userDefaultName) }
    var dob by rememberSaveable { mutableStateOf("") }
    var pan by rememberSaveable { mutableStateOf("") }
    var mobile by rememberSaveable(uiState.userDefaultMobile) { mutableStateOf(uiState.userDefaultMobile) }
    var address by rememberSaveable { mutableStateOf("") }
    var pincode by rememberSaveable { mutableStateOf("") }
    var consentAccepted by rememberSaveable { mutableStateOf(false) }

    val quote = uiState.cibilQuote
    val consentVersion = quote?.consentVersion ?: Merchant247Validators.REQUIRED_CIBIL_CONSENT_VERSION
    val consentText = quote?.consentText
        ?: "I authorize FinMoney to fetch my official CIBIL credit score & report using the details entered above."

    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = Modifier.fillMaxSize()
    ) {
        val sidePad = when {
            maxWidth > 840.dp -> (maxWidth - 840.dp) / 2 + 16.dp
            maxWidth < 360.dp -> 12.dp
            else -> 16.dp
        }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag("m247_cibil_screen"),
        contentPadding = PaddingValues(horizontal = sidePad, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ServiceTopHeader(
                title = "Credit Score Check",
                subtitle = "Official CIBIL score & detailed bureau report",
                onBack = onBack
            )
        }

        item {
            Merchant247FeedbackBanners(
                errorMessage = uiState.errorMessage,
                bannerMessage = uiState.bannerMessage,
                onDismiss = onDismissAlert
            )
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = IndAmberLight),
                border = BorderStroke(1.dp, IndAmber.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Credit Report Fee",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = IndAmber
                        )
                        Text(
                            text = quote?.let { "₹${String.format(Locale.US, "%.2f", it.totalDebitAmountRupees)}" }
                                ?: "Tap refresh to check current fee",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = IndTextPrimary
                        )
                    }
                    IconButton(onClick = onRefreshQuote, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh credit report fee", tint = IndAmber)
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, IndBorder)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = fullName,
                        onValueChange = { fullName = it },
                        label = { Text("Full Name (as per PAN)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("m247_cibil_name")
                    )
                    OutlinedTextField(
                        value = dob,
                        onValueChange = { dob = it.take(10) },
                        label = { Text("Date of Birth (YYYY-MM-DD)") },
                        placeholder = { Text("1995-08-15") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("m247_cibil_dob")
                    )
                    OutlinedTextField(
                        value = pan,
                        onValueChange = { pan = it.uppercase().take(10) },
                        label = { Text("PAN Number (e.g. ABCDE1234F)") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("m247_cibil_pan")
                    )
                    OutlinedTextField(
                        value = mobile,
                        onValueChange = { mobile = it.filter(Char::isDigit).take(10) },
                        label = { Text("Mobile Number (10 digits)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("m247_cibil_mobile")
                    )
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        label = { Text("Full Residential Address") },
                        minLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("m247_cibil_address")
                    )
                    OutlinedTextField(
                        value = pincode,
                        onValueChange = { pincode = it.filter(Char::isDigit).take(6) },
                        label = { Text("6-Digit Pincode") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("m247_cibil_pincode")
                    )

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = IndBlueLight,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { consentAccepted = !consentAccepted }
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Checkbox(
                                checked = consentAccepted,
                                onCheckedChange = { consentAccepted = it },
                                modifier = Modifier.testTag("m247_cibil_consent_checkbox")
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = consentText,
                                style = MaterialTheme.typography.bodySmall,
                                color = IndTextPrimary,
                                modifier = Modifier.padding(top = 10.dp)
                            )
                        }
                    }

                    Button(
                        onClick = {
                            onSubmitFetch(
                                CibilFetchRequest(
                                    fullName = fullName,
                                    dob = dob,
                                    pan = pan,
                                    mobile = mobile,
                                    address = address,
                                    pincode = pincode,
                                    consent = consentAccepted,
                                    consentVersion = consentVersion
                                )
                            )
                        },
                        enabled = !uiState.isLoading,
                        colors = ButtonDefaults.buttonColors(containerColor = IndBlue),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("m247_cibil_submit_btn")
                    ) {
                        if (uiState.isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text("Check Credit Score", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        uiState.lastCibilResult?.let { result ->
            item {
                val (bg, fg) = statusColors(result.status)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = bg)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Report Status: ${result.status.label}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = fg
                        )
                        result.creditScore?.let { score ->
                            Text(
                                text = "Credit Score: $score / 900",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = fg
                            )
                        }
                        Text(result.reportSummary, style = MaterialTheme.typography.bodySmall, color = fg)
                        if (result.transactionId.isNotBlank()) {
                            Text("Ref: ${result.transactionId}", style = MaterialTheme.typography.labelSmall, color = fg)
                            if (!result.status.isTerminal) {
                                OutlinedButton(
                                    onClick = { onPollStatus(result.transactionId) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Refresh Report Status")
                                }
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(84.dp)) }
    }
    }
}
