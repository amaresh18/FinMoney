@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.CategorySummary
import com.example.data.model.DebitItem
import com.example.data.model.BankTransactionRecord
import com.example.data.model.MonthlyFinanceSummary
import com.example.data.model.IncomeSource
import com.example.data.model.isActualCreditCardTransaction
import com.example.data.model.getTagList
import com.example.data.model.getDisplayTitle
import com.example.ui.FinMoneyViewModel
import com.example.ui.analytics.AnalyticsAccountIntelligenceEngine
import com.example.ui.analytics.InstrumentTypeFilterRow
import com.example.ui.analytics.ReassignInstrumentDialog
import com.example.ui.analytics.ResolvedTransactionInstrument
import com.example.ui.analytics.TransactionInstrumentLogoBadge
import com.example.ui.analytics.TransactionInstrumentType
import com.example.ui.components.*
import com.example.ui.entry.CommonEntryType
import com.example.ui.theme.*

@Composable
fun DashboardScreen(
    viewModel: FinMoneyViewModel,
    onOpenAnalytics: () -> Unit = {},
    onOpenPending: () -> Unit = {},
    onOpenAddEntry: (CommonEntryType) -> Unit = {},
    onOpenEditExpense: (DebitItem) -> Unit = {},
    onOpenEditIncome: (IncomeSource) -> Unit = {},
    unreadAlertsCount: Int = 0,
    needsAutoTrackPermission: Boolean = false,
    autoTrackMissingStepLabel: String = "",
    onEnableAutoTrack: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onOpenNotifications: () -> Unit = { onOpenPending() }
) {
    val month by viewModel.currentMonth.collectAsStateWithLifecycle()
    val year by viewModel.currentYear.collectAsStateWithLifecycle()
    val currencySymbol by viewModel.currencySymbol.collectAsStateWithLifecycle()
    val isFinancialSafetyVisible by viewModel.isFinancialSafetyVisible.collectAsStateWithLifecycle()
    val summaryRaw by viewModel.monthlySummary.collectAsStateWithLifecycle()
    val summary = summaryRaw ?: MonthlyFinanceSummary()
    val currentDebits by viewModel.currentDebits.collectAsStateWithLifecycle()
    val customCategories by viewModel.customCategories.collectAsStateWithLifecycle()
    val customExpenseTags by viewModel.customExpenseTags.collectAsStateWithLifecycle()
    val learnedRules by viewModel.learnedRules.collectAsStateWithLifecycle()
    val currentSalaryRecord by viewModel.currentSalaryRecord.collectAsStateWithLifecycle()
    val pendingBankTransactions by viewModel.pendingBankTransactions.collectAsStateWithLifecycle()
    val allBankTransactions by viewModel.bankTransactions.collectAsStateWithLifecycle()
    val currentReconciliation by viewModel.currentReconciliation.collectAsStateWithLifecycle()
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val userProfilePicUri = userProfile?.profilePicUri?.takeIf { it.isNotBlank() }
        ?: userProfile?.profileImageUri?.takeIf { it.isNotBlank() }

    val bankTxByToken = remember(allBankTransactions) {
        buildMap<String, BankTransactionRecord> {
            allBankTransactions.forEach { tx ->
                put(tx.id.toString().lowercase(java.util.Locale.US), tx)
                if (tx.cloudId.isNotBlank()) put(tx.cloudId.trim().lowercase(java.util.Locale.US), tx)
                if (tx.matchedDebitId != null && tx.matchedDebitId > 0L) {
                    put("debit:${tx.matchedDebitId}", tx)
                }
            }
        }
    }
    val accountsOverviewForPicker by viewModel.allKnownInstrumentsOverview.collectAsStateWithLifecycle()
    var reassignDebitTarget by remember { mutableStateOf<Pair<DebitItem, ResolvedTransactionInstrument>?>(null) }
    var reassignIncomeTarget by remember { mutableStateOf<Pair<IncomeSource, ResolvedTransactionInstrument>?>(null) }

    val monthName = FinMoneyViewModel.getMonthName(month)

    var showAddCreditDialog by remember { mutableStateOf(false) }
    var showManageIncomeDialog by remember { mutableStateOf(false) }
    var showAddDebitDialog by remember { mutableStateOf(false) }
    var showImportStatementDialog by remember { mutableStateOf(false) }
    var showQuickMenu by remember { mutableStateOf(false) }
    var showCalendarPicker by remember { mutableStateOf(false) }
    var showAddCustomCategoryDialog by remember { mutableStateOf(false) }
    var showManageCustomCategoriesDialog by remember { mutableStateOf(false) }
    var editingCustomCategory by remember { mutableStateOf<com.example.data.model.CustomCategory?>(null) }
    var pendingCustomCategoryName by remember { mutableStateOf<String?>(null) }
    var pendingCustomCategoryRowId by remember { mutableStateOf<String?>(null) }
    var lastAddedCustomCategoryForEntry by remember { mutableStateOf<String?>(null) }
    var expensePendingDelete by remember { mutableStateOf<DebitItem?>(null) }
    var creditPendingDelete by remember { mutableStateOf<IncomeSource?>(null) }
    var editingDebitItem by remember { mutableStateOf<DebitItem?>(null) }
    var editingCreditSource by remember { mutableStateOf<IncomeSource?>(null) }
    var confirmAddAllAutoDetected by remember { mutableStateOf(false) }
    var confirmDismissAllAutoDetected by remember { mutableStateOf(false) }

    val selectedSpecificDay by viewModel.selectedSpecificDay.collectAsStateWithLifecycle()
    val selectedStartDay by viewModel.selectedStartDay.collectAsStateWithLifecycle()
    val selectedEndDay by viewModel.selectedEndDay.collectAsStateWithLifecycle()
    val customDateRange by viewModel.customDateRange.collectAsStateWithLifecycle()

    val dateHeaderLabel = remember(monthName, year, selectedStartDay, selectedEndDay, selectedSpecificDay, customDateRange) {
        val range = customDateRange
        if (range != null && range.isMultiMonth) {
            val startMName = FinMoneyViewModel.getMonthName(range.startMonth)
            val endMName = FinMoneyViewModel.getMonthName(range.endMonth)
            if (range.startYear == range.endYear) {
                "$startMName ${range.startDay} – $endMName ${range.endDay}, ${range.startYear}"
            } else {
                "$startMName ${range.startDay}, ${range.startYear} – $endMName ${range.endDay}, ${range.endYear}"
            }
        } else when {
            selectedStartDay != null && selectedEndDay != null && selectedStartDay != selectedEndDay -> {
                val minD = minOf(selectedStartDay!!, selectedEndDay!!)
                val maxD = maxOf(selectedStartDay!!, selectedEndDay!!)
                "$monthName $minD–$maxD, $year"
            }
            selectedStartDay != null -> {
                "$monthName $selectedStartDay, $year"
            }
            selectedSpecificDay != null -> {
                "$monthName $selectedSpecificDay, $year"
            }
            else -> "$monthName $year"
        }
    }

    var mainLedgerTab by remember { mutableStateOf("DEBITS") } // "DEBITS" or "CREDITS"

    // Debits State
    var selectedStatusFilter by remember { mutableStateOf("ALL") } // "ALL", "YET_TO_PAY", "ALREADY_PAID"
    var selectedInstrumentFilter by remember { mutableStateOf<TransactionInstrumentType?>(null) }
    var recurringOnlyFilter by remember { mutableStateOf(false) }
    var selectedCategoryFilter by remember { mutableStateOf("ALL") }
    var dashboardViewMode by remember { mutableStateOf("LIST") } // "GROUP_BY_CATEGORY" or "LIST"
    var expandedCategoryKeys by remember { mutableStateOf(setOf<String>()) }

    // Credits State
    var selectedCreditStatusFilter by remember { mutableStateOf("ALL") } // "ALL", "RECEIVED", "PENDING"
    var selectedCreditInstrumentFilter by remember { mutableStateOf<TransactionInstrumentType?>(null) }
    var selectedCreditCategoryFilter by remember { mutableStateOf("ALL") }
    var creditsViewMode by remember { mutableStateOf("LIST") } // "GROUP_BY_CATEGORY" or "LIST"
    var expandedCreditCategoryKeys by remember { mutableStateOf(setOf<String>()) }

    val currentIncomeSources = summary.incomeSources
    val incomeInstrumentMap = remember(currentIncomeSources, bankTxByToken) {
        currentIncomeSources.associate { item ->
            val linkedTx = AnalyticsAccountIntelligenceEngine.extractBankTxToken(item.id)?.let { bankTxByToken[it] }
            item.id to AnalyticsAccountIntelligenceEngine.resolveInstrumentForIncome(item, linkedTx)
        }
    }
    val debitInstrumentMap = remember(currentDebits, bankTxByToken) {
        currentDebits.associate { item ->
            val linkedTx = AnalyticsAccountIntelligenceEngine.extractBankTxToken(item.notes)?.let { bankTxByToken[it] }
                ?: bankTxByToken["debit:${item.id}"]
            item.id to AnalyticsAccountIntelligenceEngine.resolveInstrumentForDebit(item, linkedTx)
        }
    }

    val filteredCreditsBeforeInstrument = remember(
        currentIncomeSources,
        selectedCreditStatusFilter,
        selectedCreditCategoryFilter,
        selectedSpecificDay,
        selectedStartDay,
        selectedEndDay,
        customDateRange,
        month,
        year
    ) {
        currentIncomeSources.filter { item ->
            val matchesStatus = when (selectedCreditStatusFilter) {
                "RECEIVED" -> item.isReceived
                "PENDING" -> !item.isReceived
                else -> true
            }
            val matchesCategory = if (selectedCreditCategoryFilter == "ALL") {
                true
            } else {
                item.category.equals(selectedCreditCategoryFilter, true)
            }
            val itemDay = incomeDayOfMonth(item, month, year)
            val itemMonth = if (item.sourceMonth > 0) item.sourceMonth else month
            val itemYear = if (item.sourceYear > 0) item.sourceYear else year
            val matchesDay = if (customDateRange != null && customDateRange!!.isMultiMonth) {
                customDateRange!!.containsDate(itemYear, itemMonth, itemDay)
            } else when {
                selectedStartDay != null && selectedEndDay != null -> {
                    val minD = minOf(selectedStartDay!!, selectedEndDay!!)
                    val maxD = maxOf(selectedStartDay!!, selectedEndDay!!)
                    itemDay in minD..maxD
                }
                selectedStartDay != null -> {
                    itemDay == selectedStartDay
                }
                selectedSpecificDay != null -> {
                    itemDay == selectedSpecificDay
                }
                else -> true
            }
            matchesStatus && matchesCategory && matchesDay
        }
    }

    val creditInstrumentCounts = remember(filteredCreditsBeforeInstrument, incomeInstrumentMap) {
        filteredCreditsBeforeInstrument
            .mapNotNull { incomeInstrumentMap[it.id]?.type }
            .groupingBy { it }
            .eachCount()
    }

    val filteredCredits = remember(
        filteredCreditsBeforeInstrument,
        selectedCreditInstrumentFilter,
        incomeInstrumentMap,
        creditsViewMode,
        month,
        year
    ) {
        val list = if (selectedCreditInstrumentFilter == null) {
            filteredCreditsBeforeInstrument
        } else {
            filteredCreditsBeforeInstrument.filter { item ->
                incomeInstrumentMap[item.id]?.type == selectedCreditInstrumentFilter
            }
        }
        if (creditsViewMode == "LIST") {
            list.sortedWith(compareCreditsByRecency(month, year))
        } else {
            list
        }
    }

    val creditsByDate = remember(filteredCredits, month, year) {
        filteredCredits.groupBy {
            val d = incomeDayOfMonth(it, month, year)
            val m = if (it.sourceMonth > 0) it.sourceMonth else month
            val y = if (it.sourceYear > 0) it.sourceYear else year
            DateGroupKey(y, m, d)
        }
        .entries
        .sortedByDescending { it.key }
        .map { it.key to it.value.sortedWith(compareCreditsByRecency(it.key.month, it.key.year)) }
    }

    val totalFilteredCredits = remember(filteredCredits) { filteredCredits.sumOf { it.amount } }

    val creditsCategorySummaries = remember(filteredCredits, totalFilteredCredits) {
        filteredCredits
            .groupBy { it.category.ifBlank { "OTHER" } }
            .map { (catName, items) ->
                val catTotal = items.sumOf { it.amount }
                val catReceived = items.filter { it.isReceived }.sumOf { it.amount }
                val yetToReceive = catTotal - catReceived
                val pct = if (totalFilteredCredits > 0) (catTotal / totalFilteredCredits).toFloat() else 0f
                CategorySummary(
                    categoryName = catName,
                    categoryKey = catName.uppercase(),
                    iconKey = catName,
                    totalAmount = catTotal,
                    paidAmount = catReceived,
                    yetToPayAmount = yetToReceive,
                    itemCount = items.size,
                    paidCount = items.count { it.isReceived },
                    percentage = pct,
                    colorHex = "#16A34A"
                )
            }
            .sortedByDescending { it.totalAmount } // Highest total credit category at top
    }

    val filteredDebitsBeforeInstrument = remember(
        currentDebits,
        selectedStatusFilter,
        recurringOnlyFilter,
        selectedCategoryFilter,
        selectedSpecificDay,
        selectedStartDay,
        selectedEndDay,
        customDateRange,
        month,
        year
    ) {
        currentDebits.filter { item ->
            val matchesStatus = when (selectedStatusFilter) {
                "YET_TO_PAY" -> !item.isPaid
                "ALREADY_PAID" -> item.isPaid
                else -> true
            }
            val matchesRecurring = if (recurringOnlyFilter) {
                item.isRecurring ||
                item.category.contains("BILL", true) ||
                item.category.contains("SUBSCRIPTION", true) ||
                item.category.contains("UTILITY", true) ||
                item.notes.contains("RECURRING", true)
            } else {
                true
            }
            val matchesCategory = matchesDebitCategoryFilter(item, selectedCategoryFilter)
            val matchesDay = if (customDateRange != null && customDateRange!!.isMultiMonth) {
                customDateRange!!.containsDate(item.year, item.month, item.dueDateDay)
            } else when {
                selectedStartDay != null && selectedEndDay != null -> {
                    val minD = minOf(selectedStartDay!!, selectedEndDay!!)
                    val maxD = maxOf(selectedStartDay!!, selectedEndDay!!)
                    item.dueDateDay in minD..maxD
                }
                selectedStartDay != null -> {
                    item.dueDateDay == selectedStartDay
                }
                selectedSpecificDay != null -> {
                    item.dueDateDay == selectedSpecificDay
                }
                else -> true
            }
            matchesStatus && matchesRecurring && matchesCategory && matchesDay
        }
    }

    val debitInstrumentCounts = remember(filteredDebitsBeforeInstrument, debitInstrumentMap) {
        filteredDebitsBeforeInstrument
            .mapNotNull { debitInstrumentMap[it.id]?.type }
            .groupingBy { it }
            .eachCount()
    }

    val filteredDebits = remember(
        filteredDebitsBeforeInstrument,
        selectedInstrumentFilter,
        debitInstrumentMap,
        dashboardViewMode,
        month,
        year
    ) {
        val list = if (selectedInstrumentFilter == null) {
            filteredDebitsBeforeInstrument
        } else {
            filteredDebitsBeforeInstrument.filter { item ->
                debitInstrumentMap[item.id]?.type == selectedInstrumentFilter
            }
        }
        if (dashboardViewMode == "LIST") {
            list.sortedWith(compareDebitsByRecency(month, year))
        } else {
            list
        }
    }

    val totalFilteredDebits = remember(filteredDebits) { filteredDebits.sumOf { it.amount } }
    val dashboardCategorySummaries = remember(filteredDebits, summary.categoryBreakdown, totalFilteredDebits) {
        filteredDebits
            .groupBy { debitCategoryFilterKey(it) }
            .map { (filterKey, items) ->
                val catName = debitCategoryDisplayLabel(items.first())
                val catTotal = items.sumOf { it.amount }
                val catPaid = items.filter { it.isPaid }.sumOf { it.amount }
                val yetToPay = catTotal - catPaid
                val pct = if (totalFilteredDebits > 0) (catTotal / totalFilteredDebits).toFloat() else 0f
                val matchingSummary = summary.categoryBreakdown.find {
                    it.categoryKey.equals(filterKey, ignoreCase = true) ||
                    it.categoryName.equals(catName, ignoreCase = true)
                }
                val colorHex = matchingSummary?.colorHex ?: "#00B386"
                val iconKey = matchingSummary?.iconKey.takeIf { !it.isNullOrBlank() } ?: filterKey
                CategorySummary(
                    categoryName = catName,
                    categoryKey = filterKey,
                    iconKey = iconKey,
                    totalAmount = catTotal,
                    paidAmount = catPaid,
                    yetToPayAmount = yetToPay,
                    itemCount = items.size,
                    paidCount = items.count { it.isPaid },
                    percentage = pct,
                    colorHex = colorHex
                )
            }
            .sortedByDescending { it.totalAmount } // Highest total amount at top for Group By view
    }

    val debitsByDate = remember(filteredDebits, month, year) {
        filteredDebits.groupBy { DateGroupKey(it.year, it.month, it.dueDateDay) }
            .entries
            .sortedByDescending { it.key }
            .map { it.key to it.value.sortedWith(compareDebitsByRecency(it.key.month, it.key.year)) }
    }

    val baseHorizontalPad = AppTheme.dimensions.screenHorizontal

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val horizontalPad = if (maxWidth > 840.dp) {
            maxOf(baseHorizontalPad, (maxWidth - 840.dp) / 2)
        } else {
            baseHorizontalPad
        }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(top = 0.dp, bottom = 92.dp)
    ) {
        item(key = "premium_dashboard_hero") {
            Column(modifier = Modifier.fillMaxWidth()) {
                PremiumDashboardHeroHeader(
                    periodLabel = dateHeaderLabel,
                    currencySymbol = currencySymbol,
                    currentBalance = summary.netFlexibleSpending,
                    totalIncome = summary.totalIncome,
                    totalExpenses = summary.totalDebits,
                    isPrivacyVisible = isFinancialSafetyVisible,
                    activeLedgerTab = mainLedgerTab,
                    unreadAlertsCount = unreadAlertsCount,
                    needsAutoTrackPermission = needsAutoTrackPermission,
                    onOpenMenu = { showQuickMenu = true },
                    onOpenPeriodPicker = { showCalendarPicker = true },
                    onOpenNotifications = onOpenNotifications,
                    onTogglePrivacy = { viewModel.toggleFinancialSafetyVisible() },
                    onSelectIncomeCard = { mainLedgerTab = "CREDITS" },
                    onSelectExpensesCard = { mainLedgerTab = "DEBITS" }
                )

                if (needsAutoTrackPermission) {
                    Box(modifier = Modifier.padding(horizontal = horizontalPad, vertical = 4.dp)) {
                        AutoExpenseTrackingHeaderStrip(
                            missingStepLabel = autoTrackMissingStepLabel,
                            onEnableClicked = onEnableAutoTrack
                        )
                    }
                }
            }

            if (showCalendarPicker) {
                val range = customDateRange
                IndGoogleCalendarDatePicker(
                    currentMonth = month,
                    currentYear = year,
                    currentSelectedDay = selectedSpecificDay,
                    currentStartDay = range?.startDay ?: selectedStartDay,
                    currentEndDay = range?.endDay ?: selectedEndDay,
                    currentStartMonth = range?.startMonth ?: month,
                    currentStartYear = range?.startYear ?: year,
                    currentEndMonth = range?.endMonth ?: month,
                    currentEndYear = range?.endYear ?: year,
                    onDismiss = { showCalendarPicker = false },
                    onSelectDate = { m, y, d ->
                        viewModel.setMonthYear(m, y, d)
                        showCalendarPicker = false
                    },
                    onSelectDateRange = { m, y, s, e ->
                        viewModel.setDateRangeFilter(m, y, s, e)
                        showCalendarPicker = false
                    },
                    onSelectFullDateRange = { sy, sm, sd, ey, em, ed ->
                        viewModel.setFullDateRange(sy, sm, sd, ey, em, ed)
                        showCalendarPicker = false
                    }
                )
            }
        }

        item {
            Box(modifier = Modifier.padding(horizontal = horizontalPad)) {
                DashboardExpenseDonutCard(
                    categorySummaries = if (mainLedgerTab == "CREDITS") creditsCategorySummaries else dashboardCategorySummaries,
                    periodLabel = dateHeaderLabel,
                    currencySymbol = currencySymbol,
                    isPrivacyVisible = isFinancialSafetyVisible,
                    isIncomeMode = mainLedgerTab == "CREDITS",
                    userProfilePicUri = userProfilePicUri
                )
            }
        }

        if (pendingBankTransactions.isNotEmpty()) {
            item {
                val preview = pendingBankTransactions.take(3)
                val extraCount = pendingBankTransactions.size - preview.size
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = IndSurface,
                    border = BorderStroke(1.dp, IndBorderSubtle),
                    shadowElevation = 1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPad)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Auto-detected",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = IndTextMuted
                                )
                                Text(
                                    text = "${pendingBankTransactions.size} payment${if (pendingBankTransactions.size == 1) "" else "s"}",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = IndNavyHeader
                                )
                            }
                            FilledTonalButton(
                                onClick = onOpenPending,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("dashboard_edit_auto_detected")
                            ) {
                                Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Edit", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        preview.forEach { tx ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tx.merchant.ifBlank { tx.bankName }.ifBlank { "Bank alert" },
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                        color = IndTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${tx.category.replace('_', ' ')} · $currencySymbol${"%,.0f".format(tx.amount)}",
                                        fontSize = 11.sp,
                                        color = IndTextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = if (tx.type.equals("CREDIT", true)) "In" else "Out",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (tx.type.equals("CREDIT", true)) IndGreenDark else IndRed,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            if (tx.type.equals("CREDIT", true)) IndGreenLight else Color(0xFFFEE2E2)
                                        )
                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                        }
                        if (extraCount > 0) {
                            TextButton(
                                onClick = onOpenPending,
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Text("+$extraCount more — open editor", fontSize = 12.sp, color = IndBlue)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { confirmDismissAllAutoDetected = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Dismiss all", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Button(
                                onClick = { confirmAddAllAutoDetected = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = IndBlue)
                            ) {
                                Text("Add all", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // Main Segmented Tab Switcher Bar: Debits / Expenses vs Credits / Income
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = IndSurface,
                border = BorderStroke(1.dp, IndBorder),
                shadowElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPad)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(5.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(IndCardSecondary),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    val isDebits = mainLedgerTab == "DEBITS"
                    val isCredits = mainLedgerTab == "CREDITS"

                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { mainLedgerTab = "DEBITS" }
                            .testTag("tab_debits_outflow"),
                        shape = RoundedCornerShape(11.dp),
                        color = if (isDebits) IndNavyHeader else Color.Transparent,
                        shadowElevation = if (isDebits) 2.dp else 0.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 9.dp, horizontal = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ArrowUpward,
                                contentDescription = "Debits",
                                tint = if (isDebits) Color(0xFFFCA5A5) else IndRed,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Expenses",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (isDebits) Color.White else IndTextPrimary
                            )
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { mainLedgerTab = "CREDITS" }
                            .testTag("tab_credits_inflow"),
                        shape = RoundedCornerShape(11.dp),
                        color = if (isCredits) IndGreen else Color.Transparent,
                        shadowElevation = if (isCredits) 2.dp else 0.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 9.dp, horizontal = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ArrowDownward,
                                contentDescription = "Credits",
                                tint = if (isCredits) Color.White else IndGreenDark,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Income",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (isCredits) Color.White else IndTextPrimary
                            )
                        }
                    }
                }
            }
        }

        if (mainLedgerTab == "DEBITS") {
            // Debit filters and category totals
            item {
            val categoryTotals = remember(filteredDebits, customCategories) {
                filteredDebits
                    .groupBy { debitCategoryFilterKey(it) }
                    .map { (filterKey, items) ->
                        val label = debitCategoryDisplayLabel(items.first())
                        val iconName = iconKeyForDebitFilter(filterKey, customCategories)
                        val storedIcon = iconName.takeIf {
                            filterKey.startsWith(CUSTOM_CATEGORY_FILTER_PREFIX, ignoreCase = true) && it != filterKey
                        }
                        val customMeta = customCategoryForFilterKey(filterKey, customCategories)
                        CategoryFilterChipData(
                            filterKey = filterKey,
                            label = label,
                            stylingKey = if (storedIcon != null) label else filterKey,
                            storedIconName = storedIcon,
                            colorHex = customMeta?.colorHex,
                            total = items.sumOf { it.amount },
                            count = items.size
                        )
                    }
                    .sortedByDescending { it.total }
            }
            val visibleTotal = filteredDebits.sumOf { it.amount }
            val filtersActive = selectedStatusFilter != "ALL" || selectedInstrumentFilter != null || recurringOnlyFilter ||
                selectedCategoryFilter != "ALL" || selectedSpecificDay != null || selectedStartDay != null || selectedEndDay != null

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPad),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Spending · ${filteredDebits.size} items",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = IndNavyHeader
                        )
                        Text(
                            text = if (dashboardViewMode == "LIST") {
                                "List view · newest first"
                            } else {
                                "Grouped by category"
                            },
                            fontSize = 10.sp,
                            color = IndTextMuted
                        )
                    }
                    Text(
                        text = "$currencySymbol${"%,.0f".format(visibleTotal)}",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                        color = IndNavyHeader
                    )
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = IndSurface,
                    border = BorderStroke(1.dp, IndBorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Account / Card / P2P",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = IndTextMuted,
                            modifier = Modifier.padding(start = 2.dp)
                        )
                        InstrumentTypeFilterRow(
                            selectedType = selectedInstrumentFilter,
                            counts = debitInstrumentCounts,
                            onSelectType = { selectedInstrumentFilter = it },
                            testTagPrefix = "debit_filter_instrument"
                        )
                        Text(
                            text = "Filters",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = IndTextMuted,
                            modifier = Modifier.padding(start = 2.dp, top = 2.dp)
                        )
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(horizontal = 2.dp)
                        ) {
                            item(key = "unpaid") {
                                DashIconChip("Unpaid", Icons.Filled.HourglassTop, selectedStatusFilter == "YET_TO_PAY", Color(0xFFD97706)) {
                                    selectedStatusFilter = if (selectedStatusFilter == "YET_TO_PAY") "ALL" else "YET_TO_PAY"
                                }
                            }
                            item(key = "paid") {
                                DashIconChip("Paid", Icons.Filled.CheckCircle, selectedStatusFilter == "ALREADY_PAID", IndGreenDark) {
                                    selectedStatusFilter = if (selectedStatusFilter == "ALREADY_PAID") "ALL" else "ALREADY_PAID"
                                }
                            }
                            item(key = "repeat") {
                                DashIconChip("Repeat", Icons.Filled.Repeat, recurringOnlyFilter, Color(0xFF0284C7)) {
                                    recurringOnlyFilter = !recurringOnlyFilter
                                }
                            }
                            if (filtersActive) {
                                item(key = "clear") {
                                    DashIconChip("Clear", Icons.Filled.Close, false, IndRed) {
                                        selectedStatusFilter = "ALL"
                                        selectedInstrumentFilter = null
                                        recurringOnlyFilter = false
                                        selectedCategoryFilter = "ALL"
                                        viewModel.clearDateFilter()
                                    }
                                }
                            }
                            categoryTotals.forEach { chip ->
                                item(key = "cat_${chip.filterKey}") {
                                    val selected = selectedCategoryFilter.equals(chip.filterKey, true)
                                    CategoryFilterChip(
                                        category = chip.label,
                                        stylingKey = chip.stylingKey,
                                        storedIconName = chip.storedIconName,
                                        customColor = chip.colorHex?.let { customCategoryTint(it) },
                                        selected = selected,
                                        selectedColor = IndNavyHeader
                                    ) {
                                        selectedCategoryFilter = if (selected) "ALL" else chip.filterKey
                                    }
                                }
                            }
                        }

                        Text(
                            text = "View",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = IndTextMuted,
                            modifier = Modifier.padding(start = 2.dp, top = 4.dp)
                        )
                        DashboardViewModeSegmentedControl(
                            isListView = dashboardViewMode == "LIST",
                            accentColor = IndBlue,
                            groupLabel = "Group by category",
                            listLabel = "List view",
                            onGroupBy = { dashboardViewMode = "GROUP_BY_CATEGORY" },
                            onList = { dashboardViewMode = "LIST" }
                        )

                    }
                }
            }
        }

        if (filteredDebits.isEmpty()) {
            item {
                Box(modifier = Modifier.padding(horizontal = horizontalPad)) {
                val hasDebitFilters = currentDebits.isNotEmpty() && (
                    selectedStatusFilter != "ALL" ||
                    selectedInstrumentFilter != null ||
                    recurringOnlyFilter ||
                    selectedCategoryFilter != "ALL" ||
                    selectedSpecificDay != null ||
                    selectedStartDay != null ||
                    selectedEndDay != null ||
                    (customDateRange != null && customDateRange!!.isMultiMonth)
                )
                if (hasDebitFilters) {
                    EmptyState(
                        title = "No Expenses Match Filters",
                        subtitle = "You have ${currentDebits.size} transactions ($currencySymbol${"%,.0f".format(summary.totalDebits)}) recorded, but none match your active filters or date selection.",
                        primaryButtonText = "Show All Month",
                        secondaryButtonText = "Clear Filters",
                        onPrimaryAction = {
                            viewModel.clearDateFilter()
                            selectedStatusFilter = "ALL"
                            selectedInstrumentFilter = null
                            recurringOnlyFilter = false
                            selectedCategoryFilter = "ALL"
                        },
                        onSecondaryAction = {
                            selectedStatusFilter = "ALL"
                            selectedInstrumentFilter = null
                            recurringOnlyFilter = false
                            selectedCategoryFilter = "ALL"
                        }
                    )
                } else {
                    EmptyState(
                        title = "No Transactions Found for $dateHeaderLabel",
                        subtitle = "Add your first transaction manually or prefill recurring expenses from previous months to start tracking.",
                        primaryButtonText = "Prefill Recurring",
                        secondaryButtonText = "Add Expense",
                        onPrimaryAction = { viewModel.prefillRecurringForMonth(month, year) },
                        onSecondaryAction = { onOpenAddEntry(CommonEntryType.EXPENSE) }
                    )
                }
                }
            }
        } else if (dashboardViewMode == "GROUP_BY_CATEGORY") {
            items(dashboardCategorySummaries, key = { "cat_${it.categoryKey}" }) { cat ->
                val categoryShare = if (totalFilteredDebits > 0) (cat.totalAmount / totalFilteredDebits).toFloat() else 0f
                val isExpanded = expandedCategoryKeys.contains(cat.categoryKey)
                val categoryItems = remember(filteredDebits, cat.categoryKey, month, year) {
                    filteredDebits.filter { debitMatchesCategorySummary(it, cat) }
                        .sortedWith(compareDebitsByRecency(month, year))
                }
                val categoryDebitsByDate = remember(categoryItems, month, year) {
                    categoryItems.groupBy { DateGroupKey(it.year, it.month, it.dueDateDay) }
                        .entries
                        .sortedByDescending { it.key }
                        .map { it.key to it.value.sortedWith(compareDebitsByRecency(it.key.month, it.key.year)) }
                }

                IndCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPad)
                        .testTag("dashboard_category_${cat.categoryKey}"),
                    onClick = {
                        expandedCategoryKeys = if (isExpanded) {
                            expandedCategoryKeys - cat.categoryKey
                        } else {
                            expandedCategoryKeys + cat.categoryKey
                        }
                    }
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val maxAmountWidth = (maxWidth * 0.40f).coerceAtLeast(88.dp)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            ) {
                                CategoryIconBadge(
                                    categoryKey = if (cat.categoryKey.startsWith(CUSTOM_CATEGORY_FILTER_PREFIX, ignoreCase = true)) {
                                        cat.categoryName
                                    } else {
                                        cat.categoryKey.ifBlank { cat.categoryName }
                                    },
                                    storedIconName = categorySummaryStoredIcon(cat),
                                    customColor = customCategoryTint(cat.colorHex)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        prettyCategory(cat.categoryName),
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = IndTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${cat.itemCount} items • ${cat.paidCount} paid • ${(categoryShare * 100).toInt()}% of outflow",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = IndTextSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(0.dp)
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.End,
                                    modifier = Modifier.widthIn(max = maxAmountWidth)
                                ) {
                                    com.example.ui.components.AutoSizeAmountText(
                                        text = "$currencySymbol${"%,.0f".format(cat.totalAmount)}",
                                        baseFontSize = 15.5.sp,
                                        minFontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = IndRed
                                    )
                                    if (cat.yetToPayAmount > 0) {
                                        com.example.ui.components.AutoSizeAmountText(
                                            text = "$currencySymbol${"%,.0f".format(cat.yetToPayAmount)} pending",
                                            baseFontSize = 10.sp,
                                            minFontSize = 8.5.sp,
                                            color = IndRed,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    } else {
                                        Text(
                                            text = "All Paid ✓",
                                            fontSize = 10.sp,
                                            color = IndGreenDark,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = {
                                        expandedCategoryKeys = if (isExpanded) {
                                            expandedCategoryKeys - cat.categoryKey
                                        } else {
                                            expandedCategoryKeys + cat.categoryKey
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                        contentDescription = if (isExpanded) "Collapse" else "Expand inline",
                                        tint = IndTextSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                        }

                        LinearProgressIndicator(
                            progress = { categoryShare.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = try { Color(android.graphics.Color.parseColor(cat.colorHex)) } catch (e: Exception) { IndBlue },
                            trackColor = IndCardSecondary
                        )

                        if (isExpanded) {
                            Spacer(modifier = Modifier.height(4.dp))
                            HorizontalDivider(color = IndBorderSubtle, thickness = 0.5.dp)
                            Column(
                                modifier = Modifier.padding(top = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                categoryDebitsByDate.forEach { (dateKey, dateDebits) ->
                                    val (itemYear, itemMonth, day) = dateKey
                                    val dateStr = formatDayToDateString(day, itemMonth, itemYear)
                                    val dateTotal = dateDebits.sumOf { it.amount }
                                    DashboardDateGroupHeader(
                                        dateLabel = dateStr,
                                        totalText = "$currencySymbol${"%,.0f".format(dateTotal)}",
                                        isCredit = false,
                                        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                                    )

                                    dateDebits.forEach { item ->
                                        val linkedTx = AnalyticsAccountIntelligenceEngine.extractBankTxToken(item.notes)?.let { bankTxByToken[it] }
                                            ?: bankTxByToken["debit:${item.id}"]
                                        val resolvedInst = remember(item, linkedTx) {
                                            AnalyticsAccountIntelligenceEngine.resolveInstrumentForDebit(item, linkedTx)
                                        }
                                        DebitItemCard(
                                            item = item,
                                            currencySymbol = currencySymbol,
                                            onTogglePaid = { viewModel.toggleDebitPaid(item) },
                                            onToggleCreditCard = { viewModel.toggleDebitCreditCardStatus(item) },
                                            onToggleRecurring = { viewModel.toggleDebitRecurring(item) },
                                            onEdit = { onOpenEditExpense(item) },
                                            onDelete = { expensePendingDelete = item },
                                            customCategories = customCategories,
                                            customExpenseTags = customExpenseTags,
                                            instrument = resolvedInst,
                                            onChangeInstrument = { reassignDebitTarget = item to resolvedInst }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            debitsByDate.forEach { (dateKey, dayDebits) ->
                val (itemYear, itemMonth, day) = dateKey
                item(key = "date_header_${itemYear}_${itemMonth}_${day}") {
                    val dateStr = formatDayToDateString(day, itemMonth, itemYear)
                    val dayTotal = dayDebits.sumOf { it.amount }
                    DashboardDateGroupHeader(
                        dateLabel = dateStr,
                        totalText = "$currencySymbol${"%,.0f".format(dayTotal)}",
                        isCredit = false,
                        modifier = Modifier
                            .padding(horizontal = horizontalPad + 4.dp)
                            .padding(top = 6.dp, bottom = 0.dp)
                    )
                }
                items(dayDebits, key = { it.id }) { item ->
                    val linkedTx = AnalyticsAccountIntelligenceEngine.extractBankTxToken(item.notes)?.let { bankTxByToken[it] }
                        ?: bankTxByToken["debit:${item.id}"]
                    val resolvedInst = remember(item, linkedTx) {
                        AnalyticsAccountIntelligenceEngine.resolveInstrumentForDebit(item, linkedTx)
                    }
                    Box(modifier = Modifier.padding(horizontal = horizontalPad)) {
                        DebitItemCard(
                            item = item,
                            currencySymbol = currencySymbol,
                            onTogglePaid = { viewModel.toggleDebitPaid(item) },
                            onToggleCreditCard = { viewModel.toggleDebitCreditCardStatus(item) },
                            onToggleRecurring = { viewModel.toggleDebitRecurring(item) },
                            onEdit = { onOpenEditExpense(item) },
                            onDelete = { expensePendingDelete = item },
                            customCategories = customCategories,
                            customExpenseTags = customExpenseTags,
                            instrument = resolvedInst,
                            onChangeInstrument = { reassignDebitTarget = item to resolvedInst }
                        )
                    }
                }
            }
        }
    } else {
            // Credits / Income Section View (Same View Structure as Expenses)
            item {
                val creditCategoryTotals = remember(filteredCredits) {
                    filteredCredits
                        .groupBy { it.category.ifBlank { "OTHER" } }
                        .map { (category, items) ->
                            Triple(category, items.sumOf { it.amount }, items.size)
                        }
                        .sortedByDescending { it.second }
                }
                val visibleCreditTotal = filteredCredits.sumOf { it.amount }
                val creditFiltersActive = selectedCreditStatusFilter != "ALL" ||
                    selectedCreditInstrumentFilter != null ||
                    selectedCreditCategoryFilter != "ALL" ||
                    selectedSpecificDay != null || selectedStartDay != null || selectedEndDay != null

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPad),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Income · ${filteredCredits.size} items",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = IndNavyHeader
                            )
                            Text(
                                text = if (creditsViewMode == "LIST") {
                                    "Date-wise view · newest first"
                                } else {
                                    "Grouped by category"
                                },
                                fontSize = 10.sp,
                                color = IndTextMuted
                            )
                        }
                        Text(
                            text = "+$currencySymbol${"%,.0f".format(visibleCreditTotal)}",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 16.sp,
                            color = Color(0xFF16A34A)
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = IndSurface,
                        border = BorderStroke(1.dp, IndBorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Account / Card / P2P",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = IndTextMuted,
                                modifier = Modifier.padding(start = 2.dp)
                            )
                            InstrumentTypeFilterRow(
                                selectedType = selectedCreditInstrumentFilter,
                                counts = creditInstrumentCounts,
                                onSelectType = { selectedCreditInstrumentFilter = it },
                                testTagPrefix = "credit_filter_instrument"
                            )
                            Text(
                                text = "Filters",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = IndTextMuted,
                                modifier = Modifier.padding(start = 2.dp, top = 2.dp)
                            )
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                contentPadding = PaddingValues(horizontal = 2.dp)
                            ) {
                                item(key = "received") {
                                    DashIconChip("Received", Icons.Filled.CheckCircle, selectedCreditStatusFilter == "RECEIVED", IndGreenDark) {
                                        selectedCreditStatusFilter = if (selectedCreditStatusFilter == "RECEIVED") "ALL" else "RECEIVED"
                                    }
                                }
                                item(key = "pending") {
                                    DashIconChip("Pending", Icons.Filled.HourglassTop, selectedCreditStatusFilter == "PENDING", Color(0xFFD97706)) {
                                        selectedCreditStatusFilter = if (selectedCreditStatusFilter == "PENDING") "ALL" else "PENDING"
                                    }
                                }
                                if (creditFiltersActive) {
                                    item(key = "clear") {
                                        DashIconChip("Clear", Icons.Filled.Close, false, IndRed) {
                                            selectedCreditStatusFilter = "ALL"
                                            selectedCreditInstrumentFilter = null
                                            selectedCreditCategoryFilter = "ALL"
                                            viewModel.clearDateFilter()
                                        }
                                    }
                                }
                                creditCategoryTotals.forEach { (category, _, _) ->
                                    item(key = "cat_$category") {
                                        val selected = selectedCreditCategoryFilter.equals(category, true)
                                        CategoryFilterChip(
                                            category = category,
                                            stylingKey = category,
                                            selected = selected,
                                            selectedColor = Color(0xFF16A34A)
                                        ) {
                                            selectedCreditCategoryFilter = if (selected) "ALL" else category
                                        }
                                    }
                                }
                            }

                            Text(
                                text = "View",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = IndTextMuted,
                                modifier = Modifier.padding(start = 2.dp, top = 4.dp)
                            )
                            DashboardViewModeSegmentedControl(
                                isListView = creditsViewMode == "LIST",
                                accentColor = Color(0xFF16A34A),
                                groupLabel = "Group by category",
                                listLabel = "Date-wise view",
                                onGroupBy = { creditsViewMode = "GROUP_BY_CATEGORY" },
                                onList = { creditsViewMode = "LIST" }
                            )

                        }
                    }
                }
            }

            if (filteredCredits.isEmpty()) {
                item {
                    Box(modifier = Modifier.padding(horizontal = horizontalPad)) {
                    val hasCreditDateFilter = currentIncomeSources.isNotEmpty() && (
                        selectedCreditStatusFilter != "ALL" ||
                        selectedCreditInstrumentFilter != null ||
                        selectedCreditCategoryFilter != "ALL" ||
                        selectedStartDay != null ||
                        selectedEndDay != null ||
                        selectedSpecificDay != null ||
                        (customDateRange != null && customDateRange!!.isMultiMonth)
                    )
                    if (hasCreditDateFilter) {
                        EmptyState(
                            title = "No Income Matches Filters",
                            subtitle = "You have ${currentIncomeSources.size} income records ($currencySymbol${"%,.0f".format(summary.totalIncome)}), but none match the active date/filter selection.",
                            primaryButtonText = "Show All Month",
                            secondaryButtonText = "Clear Filters",
                            onPrimaryAction = {
                                viewModel.clearDateFilter()
                                selectedCreditStatusFilter = "ALL"
                                selectedCreditInstrumentFilter = null
                                selectedCreditCategoryFilter = "ALL"
                            },
                            onSecondaryAction = {
                                selectedCreditStatusFilter = "ALL"
                                selectedCreditInstrumentFilter = null
                                selectedCreditCategoryFilter = "ALL"
                            }
                        )
                    } else {
                        EmptyState(
                            title = "No Credits / Income Found for $dateHeaderLabel",
                            subtitle = "Add your primary salary, freelance earnings, or additional credit entries to track your inflows.",
                            primaryButtonText = "Add Credit",
                            secondaryButtonText = "Manage Base Salary",
                            onPrimaryAction = { onOpenAddEntry(CommonEntryType.INCOME) },
                            onSecondaryAction = { showManageIncomeDialog = true }
                        )
                    }
                    }
                }
            } else if (creditsViewMode == "GROUP_BY_CATEGORY") {
                items(creditsCategorySummaries, key = { "credit_cat_${it.categoryKey}" }) { cat ->
                    val isExpanded = expandedCreditCategoryKeys.contains(cat.categoryKey)
                    val categoryItems = remember(filteredCredits, cat.categoryKey, month, year) {
                        filteredCredits.filter {
                            it.category.equals(cat.categoryKey, ignoreCase = true) ||
                            it.category.equals(cat.categoryName, ignoreCase = true)
                        }.sortedWith(compareCreditsByRecency(month, year))
                    }
                    val categoryCreditsByDate = remember(categoryItems, month, year) {
                        categoryItems.groupBy {
                            val d = incomeDayOfMonth(it, month, year)
                            val m = if (it.sourceMonth > 0) it.sourceMonth else month
                            val y = if (it.sourceYear > 0) it.sourceYear else year
                            DateGroupKey(y, m, d)
                        }
                        .entries
                        .sortedByDescending { it.key }
                        .map { it.key to it.value.sortedWith(compareCreditsByRecency(it.key.month, it.key.year)) }
                    }

                    IndCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = horizontalPad),
                        onClick = {
                            expandedCreditCategoryKeys = if (isExpanded) {
                                expandedCreditCategoryKeys - cat.categoryKey
                            } else {
                                expandedCreditCategoryKeys + cat.categoryKey
                            }
                        }
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val maxAmountWidth = (maxWidth * 0.40f).coerceAtLeast(88.dp)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp)
                                ) {
                                    CategoryIconBadge(categoryKey = cat.iconKey)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            prettyCategory(cat.categoryName),
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = IndTextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${cat.itemCount} items • ${cat.paidCount} received",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = IndTextSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(0.dp)
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.End,
                                        modifier = Modifier.widthIn(max = maxAmountWidth)
                                    ) {
                                        com.example.ui.components.AutoSizeAmountText(
                                            text = "+$currencySymbol${"%,.0f".format(cat.totalAmount)}",
                                            baseFontSize = 15.5.sp,
                                            minFontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF16A34A)
                                        )
                                    }

                                    IconButton(
                                        onClick = {
                                            expandedCreditCategoryKeys = if (isExpanded) {
                                                expandedCreditCategoryKeys - cat.categoryKey
                                            } else {
                                                expandedCreditCategoryKeys + cat.categoryKey
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                            contentDescription = "Expand",
                                            tint = IndTextSecondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                            }

                            if (isExpanded) {
                                Spacer(modifier = Modifier.height(4.dp))
                                HorizontalDivider(color = IndBorderSubtle, thickness = 0.5.dp)
                                Column(
                                    modifier = Modifier.padding(top = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    categoryCreditsByDate.forEach { (dateKey, dateCredits) ->
                                        val (itemYear, itemMonth, day) = dateKey
                                        val dateStr = formatDayToDateString(day, itemMonth, itemYear)
                                        val dateTotal = dateCredits.sumOf { it.amount }
                                        DashboardDateGroupHeader(
                                            dateLabel = dateStr,
                                            totalText = "+$currencySymbol${"%,.0f".format(dateTotal)}",
                                            isCredit = true,
                                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                                        )

                                        dateCredits.forEach { item ->
                                            val linkedTx = AnalyticsAccountIntelligenceEngine.extractBankTxToken(item.id)?.let { bankTxByToken[it] }
                                            val resolvedInst = remember(item, linkedTx) {
                                                AnalyticsAccountIntelligenceEngine.resolveInstrumentForIncome(item, linkedTx)
                                            }
                                            CreditItemCard(
                                                item = item,
                                                currencySymbol = currencySymbol,
                                                onToggleReceived = {
                                                    val targetM = item.sourceMonth.takeIf { it > 0 } ?: itemMonth
                                                    val targetY = item.sourceYear.takeIf { it > 0 } ?: itemYear
                                                    viewModel.toggleIncomeReceived(item.id, targetM, targetY)
                                                },
                                                onToggleRecurring = {
                                                    val targetM = item.sourceMonth.takeIf { it > 0 } ?: itemMonth
                                                    val targetY = item.sourceYear.takeIf { it > 0 } ?: itemYear
                                                    viewModel.toggleIncomeRecurring(item.id, targetM, targetY)
                                                },
                                                onEdit = { onOpenEditIncome(item) },
                                                onDelete = { creditPendingDelete = item },
                                                instrument = resolvedInst,
                                                onChangeInstrument = { reassignIncomeTarget = item to resolvedInst }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                creditsByDate.forEach { (dateKey, dayCredits) ->
                    val (itemYear, itemMonth, day) = dateKey
                    item(key = "credit_date_header_${itemYear}_${itemMonth}_${day}") {
                        val dateStr = formatDayToDateString(day, itemMonth, itemYear)
                        val dayTotal = dayCredits.sumOf { it.amount }
                        DashboardDateGroupHeader(
                            dateLabel = dateStr,
                            totalText = "+$currencySymbol${"%,.0f".format(dayTotal)}",
                            isCredit = true,
                            modifier = Modifier
                                .padding(horizontal = horizontalPad + 4.dp)
                                .padding(top = 6.dp, bottom = 0.dp)
                        )
                    }
                    items(dayCredits, key = { "credit_${it.id}_${itemYear}_${itemMonth}" }) { item ->
                        val linkedTx = AnalyticsAccountIntelligenceEngine.extractBankTxToken(item.id)?.let { bankTxByToken[it] }
                        val resolvedInst = remember(item, linkedTx) {
                            AnalyticsAccountIntelligenceEngine.resolveInstrumentForIncome(item, linkedTx)
                        }
                        Box(modifier = Modifier.padding(horizontal = horizontalPad)) {
                            CreditItemCard(
                                item = item,
                                currencySymbol = currencySymbol,
                                onToggleReceived = {
                                    val targetM = item.sourceMonth.takeIf { it > 0 } ?: itemMonth
                                    val targetY = item.sourceYear.takeIf { it > 0 } ?: itemYear
                                    viewModel.toggleIncomeReceived(item.id, targetM, targetY)
                                },
                                onToggleRecurring = {
                                    val targetM = item.sourceMonth.takeIf { it > 0 } ?: itemMonth
                                    val targetY = item.sourceYear.takeIf { it > 0 } ?: itemYear
                                    viewModel.toggleIncomeRecurring(item.id, targetM, targetY)
                                },
                                onEdit = { onOpenEditIncome(item) },
                                onDelete = { creditPendingDelete = item },
                                instrument = resolvedInst,
                                onChangeInstrument = { reassignIncomeTarget = item to resolvedInst }
                            )
                        }
                    }
                }
            }
        }
    }
    }

    if (showQuickMenu) {
        DashboardQuickMenuSheet(
            userProfile = userProfile,
            periodLabel = dateHeaderLabel,
            onDismiss = { showQuickMenu = false },
            onOpenProfile = onOpenProfile,
            onImportStatement = { showImportStatementDialog = true },
            onPrefillRecurring = { viewModel.prefillRecurringForMonth(month, year) },
            onManageIncomeSalary = { showManageIncomeDialog = true },
            onManageCustomCategories = { showManageCustomCategoriesDialog = true },
            onPreviousMonth = { viewModel.previousMonth() },
            onNextMonth = { viewModel.nextMonth() }
        )
    }

    // Manage Income & Credit Dialog
    if (showManageIncomeDialog || showAddCreditDialog || editingCreditSource != null) {
        ManageIncomeCreditDialog(
            incomeSources = summary.incomeSources,
            baseSalary = currentSalaryRecord?.baseSalary ?: (summary.incomeSources.find { it.category == "SALARY" || it.id == "1" }?.amount ?: 0.0),
            startInEditCredit = editingCreditSource,
            openOnAddCreditTab = showAddCreditDialog && editingCreditSource == null,
            onDismiss = {
                showManageIncomeDialog = false
                showAddCreditDialog = false
                editingCreditSource = null
            },
            onSaveNewCredit = { title, amount, category, dateString, isRecurring, isReceived ->
                viewModel.addIncomeCredit(title, amount, category, dateString, month, year, isRecurring, isReceived)
                showManageIncomeDialog = false
                showAddCreditDialog = false
            },
            onUpdateCredit = { id, title, amount, category, dateString, isRecurring, isReceived ->
                val src = summary.incomeSources.find { it.id == id }
                val targetMonth = src?.sourceMonth?.takeIf { it > 0 } ?: month
                val targetYear = src?.sourceYear?.takeIf { it > 0 } ?: year
                viewModel.updateIncomeSource(id, title, amount, category, dateString, targetMonth, targetYear, isRecurring, isReceived)
                showManageIncomeDialog = false
                showAddCreditDialog = false
                editingCreditSource = null
            },
            onToggleReceived = { id ->
                val src = summary.incomeSources.find { it.id == id }
                val targetMonth = src?.sourceMonth?.takeIf { it > 0 } ?: month
                val targetYear = src?.sourceYear?.takeIf { it > 0 } ?: year
                viewModel.toggleIncomeReceived(id, targetMonth, targetYear)
            },
            onDeleteCredit = { id ->
                val src = summary.incomeSources.find { it.id == id }
                val targetMonth = src?.sourceMonth?.takeIf { it > 0 } ?: month
                val targetYear = src?.sourceYear?.takeIf { it > 0 } ?: year
                viewModel.deleteIncomeSource(id, targetMonth, targetYear)
            },
            onUpdateBaseSalary = { newSalary ->
                viewModel.updateBaseSalary(newSalary, month, year)
                showManageIncomeDialog = false
                showAddCreditDialog = false
            }
        )
    }

    // Add Debit / Planned Entry Dialog -> Unified to QuickMultiAddSheet
    if (showAddDebitDialog) {
        val allDebits by viewModel.allDebits.collectAsStateWithLifecycle()
        QuickMultiAddSheet(
            currencySymbol = currencySymbol,
            todayDay = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_MONTH),
            month = month,
            year = year,
            customCategories = customCategories,
            customExpenseTags = customExpenseTags,
            allHistoricalDebits = allDebits,
            learnedRules = learnedRules,
            initialCategoryKey = lastAddedCustomCategoryForEntry,
            onSaveCustomExpenseTag = { name, icon, color ->
                viewModel.addCustomExpenseTag(name, icon, color)
            },
            pendingCustomCategoryName = pendingCustomCategoryName,
            pendingCustomCategoryRowId = pendingCustomCategoryRowId,
            onPendingCustomCategoryApplied = {
                pendingCustomCategoryName = null
                pendingCustomCategoryRowId = null
            },
            onDismiss = {
                showAddDebitDialog = false
                lastAddedCustomCategoryForEntry = null
            },
            onSaveBatch = { batch ->
                viewModel.insertDebits(batch)
                showAddDebitDialog = false
                lastAddedCustomCategoryForEntry = null
            },
            onOpenAddCustomCategory = { rowId ->
                pendingCustomCategoryRowId = rowId
                showAddCustomCategoryDialog = true
            }
        )
    }

    if (showAddCustomCategoryDialog || editingCustomCategory != null) {
        AddCustomCategoryDialog(
            onDismiss = {
                showAddCustomCategoryDialog = false
                editingCustomCategory = null
            },
            editing = editingCustomCategory,
            onManageExisting = if (editingCustomCategory == null) {
                {
                    showAddCustomCategoryDialog = false
                    showManageCustomCategoriesDialog = true
                }
            } else null,
            onSave = { name, icon, color ->
                if (editingCustomCategory != null) {
                    viewModel.updateCustomCategory(editingCustomCategory!!.id, name, icon, color)
                    editingCustomCategory = null
                } else {
                    viewModel.addCustomCategory(name, icon, color)
                    pendingCustomCategoryName = name
                    lastAddedCustomCategoryForEntry = name
                    showAddCustomCategoryDialog = false
                }
            }
        )
    }

    if (showManageCustomCategoriesDialog) {
        ManageCustomCategoriesDialog(
            categories = customCategories,
            onDismiss = { showManageCustomCategoriesDialog = false },
            onEdit = { cat ->
                showManageCustomCategoriesDialog = false
                editingCustomCategory = cat
            },
            onDelete = { cat ->
                viewModel.deleteCustomCategory(cat)
            },
            expenseCountForCategory = { name -> viewModel.countExpensesUsingCustomCategory(name) }
        )
    }

    if (editingDebitItem != null) {
        val item = editingDebitItem!!
        val allDebits by viewModel.allDebits.collectAsStateWithLifecycle()
        QuickMultiAddSheet(
            currencySymbol = currencySymbol,
            todayDay = item.dueDateDay.coerceIn(1, 28),
            month = month,
            year = year,
            customCategories = customCategories,
            customExpenseTags = customExpenseTags,
            allHistoricalDebits = allDebits,
            learnedRules = learnedRules,
            editingDebit = item,
            onSaveCustomExpenseTag = { name, icon, color ->
                viewModel.addCustomExpenseTag(name, icon, color)
            },
            pendingCustomCategoryName = pendingCustomCategoryName,
            pendingCustomCategoryRowId = pendingCustomCategoryRowId,
            onPendingCustomCategoryApplied = {
                pendingCustomCategoryName = null
                pendingCustomCategoryRowId = null
            },
            onDismiss = { editingDebitItem = null },
            onSaveBatch = { batch ->
                batch.firstOrNull()?.let { viewModel.updateDebit(it) }
                editingDebitItem = null
            },
            onDeleteDebit = { itemToDelete ->
                expensePendingDelete = itemToDelete
                editingDebitItem = null
            },
            onOpenAddCustomCategory = { rowId ->
                pendingCustomCategoryRowId = rowId
                showAddCustomCategoryDialog = true
            }
        )
    }

    expensePendingDelete?.let { item ->
        ConfirmDeleteDialog(
            title = "Delete expense?",
            message = "Remove \"${item.getDisplayTitle()}\"? This cannot be undone.",
            onDismiss = { expensePendingDelete = null },
            onConfirm = {
                viewModel.deleteDebit(item)
                expensePendingDelete = null
                if (editingDebitItem?.id == item.id) editingDebitItem = null
            }
        )
    }

    creditPendingDelete?.let { src ->
        ConfirmDeleteDialog(
            title = "Delete credit?",
            message = "Remove \"${src.title.ifBlank { src.name }}\" from this month? This cannot be undone.",
            onDismiss = { creditPendingDelete = null },
            onConfirm = {
                viewModel.deleteIncomeSource(src.id, month, year)
                creditPendingDelete = null
                if (editingCreditSource?.id == src.id) editingCreditSource = null
            }
        )
    }

    reassignDebitTarget?.let { (debit, inst) ->
        ReassignInstrumentDialog(
            txTitle = debit.getDisplayTitle(),
            txAmountText = "$currencySymbol${"%,.0f".format(debit.amount)}",
            isCredit = false,
            initialInstrument = inst,
            overview = accountsOverviewForPicker,
            onConfirm = { type, name, last4 ->
                viewModel.reassignDebitInstrument(debit, type, name, last4)
                reassignDebitTarget = null
            },
            onRemoveLink = if (inst.isExplicitOverride) {
                {
                    viewModel.clearDebitInstrumentLink(debit)
                    reassignDebitTarget = null
                }
            } else null,
            onRemoveInstrumentEntity = { type, name, last4 ->
                viewModel.removeInstrumentEntity(type, name, last4)
            },
            onDismiss = { reassignDebitTarget = null }
        )
    }

    reassignIncomeTarget?.let { (income, inst) ->
        ReassignInstrumentDialog(
            txTitle = income.title.ifBlank { income.name.ifBlank { "Credit" } },
            txAmountText = "$currencySymbol${"%,.0f".format(income.amount)}",
            isCredit = true,
            initialInstrument = inst,
            overview = accountsOverviewForPicker,
            onConfirm = { type, name, last4 ->
                viewModel.reassignIncomeInstrument(income, type, name, last4)
                reassignIncomeTarget = null
            },
            onRemoveLink = if (inst.isExplicitOverride) {
                {
                    viewModel.clearIncomeInstrumentLink(income)
                    reassignIncomeTarget = null
                }
            } else null,
            onRemoveInstrumentEntity = { type, name, last4 ->
                viewModel.removeInstrumentEntity(type, name, last4)
            },
            onDismiss = { reassignIncomeTarget = null }
        )
    }

    // Statement Import Dialog (PhonePe, GPay, Bank Statement, Super Money)
    if (showImportStatementDialog) {
        StatementImportDialog(
            onDismiss = { showImportStatementDialog = false },
            onImportSuccess = { _ ->
                showImportStatementDialog = false
            }
        )
    }

    val similarPrompt by viewModel.similarTransactionsPrompt.collectAsStateWithLifecycle()
    if (similarPrompt != null) {
        com.example.ui.components.SimilarTransactionsPromptDialog(
            prompt = similarPrompt!!,
            currencySymbol = currencySymbol,
            onConfirmUpdate = { selectedIds ->
                viewModel.applySimilarTransactionsBulkUpdate(selectedIds)
            },
            onDismiss = {
                viewModel.dismissSimilarTransactionsPrompt()
            }
        )
    }

    if (confirmAddAllAutoDetected) {
        val n = pendingBankTransactions.size
        AlertDialog(
            onDismissRequest = { confirmAddAllAutoDetected = false },
            title = { Text("Add all $n payments?", fontWeight = FontWeight.Bold, color = IndNavyHeader) },
            text = {
                Text(
                    "Each detected bank alert will be added to your ledger using its suggested category and title. You can still edit them later.",
                    color = IndTextSecondary,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmAddAllAutoDetected = false
                        viewModel.approveAllPendingTransactions()
                    }
                ) {
                    Text("Add all", color = IndBlue, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmAddAllAutoDetected = false }) {
                    Text("Cancel", color = IndTextMuted)
                }
            }
        )
    }

    if (confirmDismissAllAutoDetected) {
        val n = pendingBankTransactions.size
        AlertDialog(
            onDismissRequest = { confirmDismissAllAutoDetected = false },
            title = { Text("Dismiss all $n?", fontWeight = FontWeight.Bold, color = IndNavyHeader) },
            text = {
                Text(
                    "These alerts will be ignored and will not appear as expenses or income.",
                    color = IndTextSecondary,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDismissAllAutoDetected = false
                        viewModel.dismissAllPendingTransactions()
                    }
                ) {
                    Text("Dismiss all", color = IndRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDismissAllAutoDetected = false }) {
                    Text("Cancel", color = IndTextMuted)
                }
            }
        )
    }

    val dueMatchPrompt by viewModel.duePaymentMatchPrompt.collectAsStateWithLifecycle()
    if (dueMatchPrompt != null) {
        com.example.ui.components.DuePaymentMatchPromptDialog(
            prompt = dueMatchPrompt!!,
            currencySymbol = currencySymbol,
            onConfirmSettle = { candidate ->
                viewModel.confirmSettleDuePaymentMatch(candidate)
            },
            onRejectKeepSeparate = {
                val tx = dueMatchPrompt!!.transaction
                viewModel.dismissDuePaymentMatchPrompt()
                viewModel.approvePendingTransaction(tx)
            },
            onDismiss = {
                viewModel.dismissDuePaymentMatchPrompt()
            }
        )
    }
}

@Composable
fun DebitItemCard(
    item: DebitItem,
    currencySymbol: String,
    onTogglePaid: () -> Unit,
    onToggleCreditCard: () -> Unit,
    onToggleRecurring: () -> Unit = {},
    onEdit: () -> Unit,
    onDelete: () -> Unit = {},
    customCategories: List<com.example.data.model.CustomCategory> = emptyList(),
    customExpenseTags: List<com.example.data.model.CustomExpenseTag> = emptyList(),
    instrument: ResolvedTransactionInstrument? = null,
    onChangeInstrument: (() -> Unit)? = null
) {
    val categoryLabel = debitCategoryDisplayLabel(item)
    val isChit = item.category.equals("CHIT", ignoreCase = true) || item.title.contains("CHIT", ignoreCase = true)
    val isLoan = com.example.ui.components.isLoanOrEmi(item.category) || item.principalAmount > 0.0 || item.category.contains("EMI", ignoreCase = true)
    val isCcItem = item.isActualCreditCardTransaction()
    val itemTags = remember(item.tags, item.title, item.notes) { item.getTagList() }
    val displayTitle = item.getDisplayTitle()

    val paidMonths = if (item.isPaid) item.currentMonthTenure else (item.currentMonthTenure - 1).coerceAtLeast(0)

    val formattedDateTime = remember(
        item.paidDateTimestamp,
        item.paidDate,
        item.dueDate,
        item.dueDateDay,
        item.month,
        item.year,
        item.isPaid,
        item.createdAt
    ) {
        if (item.isPaid) {
            val paidTs = item.paidDateTimestamp ?: item.paidDate ?: item.dueDate ?: item.createdAt
            formatTransactionTimestamp("Paid on", paidTs, item.dueDateDay, item.month, item.year)
        } else {
            "Due on: ${formatDayToDateString(item.dueDateDay, item.month, item.year)}"
        }
    }

    val metaLine = remember(categoryLabel, isLoan, isChit, isCcItem, item.isRecurring, paidMonths, item.totalTenureMonths, item.currentMonthTenure) {
        buildString {
            append(prettyCategory(categoryLabel))
            if (isLoan && item.totalTenureMonths > 0) {
                append(" • EMI $paidMonths/${item.totalTenureMonths}")
            } else if (isChit && item.totalTenureMonths > 0) {
                append(" • Chit ${item.currentMonthTenure}/${item.totalTenureMonths}")
            }
            if (isCcItem) {
                append(" • 💳 CC")
            }
            if (item.isRecurring) {
                append(" • 🔁 Recurring")
            }
        }
    }

    val resolvedInstrument = instrument ?: remember(item) {
        AnalyticsAccountIntelligenceEngine.resolveInstrumentForDebit(item)
    }

    SleekTransactionCardShell(
        modifier = Modifier.testTag("debit_card_item_${item.id}"),
        borderColor = SleekTxTokens.CardBorder.copy(alpha = 0.85f),
        elevation = 1.dp,
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 0.dp),
        onClick = onEdit
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val maxAmountWidth = (maxWidth * 0.36f).coerceAtLeast(82.dp)
            val maxInstrumentWidth = (maxWidth * 0.44f).coerceAtLeast(96.dp)
            Column(modifier = Modifier.fillMaxWidth()) {
                // Row 1: Leading circular icon, Title + Date, Right-aligned Amount + compact Status Pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        DebitExpenseLeadingBadge(
                            item = item,
                            customCategories = customCategories,
                            customExpenseTags = customExpenseTags,
                            badgeSize = 36.dp,
                            circular = true
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            Text(
                                text = displayTitle,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.5.sp,
                                lineHeight = 18.sp,
                                color = SleekTxTokens.TitleInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Text(
                                text = formattedDateTime,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                fontWeight = FontWeight.Normal,
                                color = SleekTxTokens.MutedSlate,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.widthIn(max = maxAmountWidth)
                    ) {
                        com.example.ui.components.AutoSizeAmountText(
                            text = "$currencySymbol${"%,.0f".format(item.amount)}",
                            fontWeight = FontWeight.Bold,
                            baseFontSize = 15.sp,
                            minFontSize = 10.sp,
                            color = SleekTxTokens.ExpenseAmountInk
                        )

                        SleekTransactionStatusPill(
                            label = if (item.isPaid) "PAID" else "PENDING",
                            tone = if (item.isPaid) SleekTxStatusTone.SUCCESS else SleekTxStatusTone.PENDING,
                            compact = true
                        )
                    }
                }

                // Hairline inset divider aligned cleanly with the title column
                HorizontalDivider(
                    modifier = Modifier.padding(start = 46.dp, top = 5.dp),
                    thickness = 0.5.dp,
                    color = Color(0xFFEEF2F6)
                )

                // Row 2: Full-width metadata + optional tags beside the compact instrument switcher
                // (48dp touch target on the switcher naturally doubles as clean bottom padding)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 46.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(
                                end = 6.dp,
                                bottom = if (itemTags.isNotEmpty()) 4.dp else 0.dp
                            ),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = metaLine,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = SleekTxTokens.SubtitleSlate,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        if (itemTags.isNotEmpty()) {
                            com.example.ui.components.AxioExpenseTagsRow(
                                tags = itemTags,
                                maxVisible = 3
                            )
                        }
                    }

                    TransactionInstrumentLogoBadge(
                        instrument = resolvedInstrument,
                        onClick = onChangeInstrument,
                        modifier = Modifier
                            .widthIn(max = maxInstrumentWidth)
                            .testTag("debit_instrument_badge_${item.id}")
                    )
                }
            }
        }
    }
}

@Composable
private fun DashboardDateGroupHeader(
    dateLabel: String,
    totalText: String,
    isCredit: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = dateLabel,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.15.sp,
            color = SleekTxTokens.SubtitleSlate,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = totalText,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (isCredit) SleekTxTokens.IncomeAmountEmerald else SleekTxTokens.SubtitleSlate,
            maxLines = 1,
            softWrap = false
        )
    }
}

private fun formatTransactionTimestamp(
    prefix: String,
    timestamp: Long?,
    day: Int,
    month: Int,
    year: Int
): String {
    val dateStr = if (timestamp != null && timestamp > 0L) {
        val sdf = java.text.SimpleDateFormat("dd MMM yyyy, hh:mm a", java.util.Locale.ENGLISH)
        sdf.format(java.util.Date(timestamp))
    } else {
        formatDayToDateString(day, month, year)
    }
    return if (prefix.isNotBlank()) "$prefix: $dateStr" else dateStr
}

private fun formatShortAmount(amount: Double, currencySymbol: String): String {
    return when {
        amount >= 10_000_000 -> "${currencySymbol}${"%.2f".format(amount / 10_000_000)}Cr"
        amount >= 100_000 -> "${currencySymbol}${"%.2f".format(amount / 100_000)}L"
        amount >= 1_000 -> "${currencySymbol}${"%.1f".format(amount / 1_000)}k"
        else -> "${currencySymbol}${"%,.0f".format(amount)}"
    }
}

private fun prettyCategory(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.equals("OTT", ignoreCase = true)) return "OTT"
    if (trimmed.equals("EMI", ignoreCase = true)) return "EMI"
    if (trimmed.equals("CC", ignoreCase = true)) return "CC"
    return raw.replace('_', ' ').lowercase().split(' ')
        .filter { it.isNotBlank() }
        .joinToString(" ") { word ->
            when {
                word.equals("ott", ignoreCase = true) -> "OTT"
                word.equals("emi", ignoreCase = true) -> "EMI"
                word.equals("cc", ignoreCase = true) -> "CC"
                else -> word.replaceFirstChar { it.uppercase() }
            }
        }
}

private fun formatDayToDateString(day: Int, month: Int, year: Int): String {
    val safeMonth = month.coerceIn(1, 12)
    val safeYear = if (year > 1970) year else java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
    val cal = java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.YEAR, safeYear)
        set(java.util.Calendar.MONTH, safeMonth - 1)
        set(java.util.Calendar.DAY_OF_MONTH, 1)
        val maxDay = getActualMaximum(java.util.Calendar.DAY_OF_MONTH)
        set(java.util.Calendar.DAY_OF_MONTH, day.coerceIn(1, maxDay))
    }
    val sdf = java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.ENGLISH)
    return sdf.format(cal.time)
}

@Composable
private fun CompactMetric(
    label: String,
    value: String,
    color: Color,
    icon: ImageVector,
    onDarkSurface: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (onDarkSurface) Color.White.copy(alpha = 0.09f) else IndCardSecondary,
        border = BorderStroke(
            1.dp,
            if (onDarkSurface) Color.White.copy(alpha = 0.14f) else IndBorderSubtle
        ),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(icon, null, tint = color, modifier = Modifier.size(12.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (onDarkSurface) Color.White.copy(alpha = 0.72f) else IndTextSecondary,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
            Text(
                value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold,
                color = color,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MiniDashAction(
    label: String,
    icon: ImageVector,
    tint: Color,
    background: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = IndSurface,
        shadowElevation = 2.dp,
        border = BorderStroke(1.dp, IndBorder),
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(background),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, label, tint = tint, modifier = Modifier.size(16.dp))
            }
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = IndNavyHeader,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }
    }
}

/** Expenses/Income-style toggle for list vs group-by category layout. */
@Composable
private fun DashboardViewModeSegmentedControl(
    isListView: Boolean,
    accentColor: Color,
    groupLabel: String,
    listLabel: String,
    onGroupBy: () -> Unit,
    onList: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(IndBackground)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onGroupBy),
            shape = RoundedCornerShape(10.dp),
            color = if (!isListView) accentColor else Color.Transparent
        ) {
            Row(
                modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.GridView,
                    contentDescription = groupLabel,
                    tint = if (!isListView) Color.White else accentColor,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = groupLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (!isListView) Color.White else IndTextPrimary,
                    maxLines = 1
                )
            }
        }
        Surface(
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onList),
            shape = RoundedCornerShape(10.dp),
            color = if (isListView) accentColor else Color.Transparent
        ) {
            Row(
                modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.ViewList,
                    contentDescription = listLabel,
                    tint = if (isListView) Color.White else accentColor,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = listLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isListView) Color.White else IndTextPrimary,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun DashIconChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) accent else IndBackground,
        border = BorderStroke(1.dp, if (selected) accent else IndBorderSubtle),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, null, tint = if (selected) Color.White else accent, modifier = Modifier.size(13.dp))
            Text(
                label,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) Color.White else IndTextPrimary
            )
        }
    }
}

private data class CategoryFilterChipData(
    val filterKey: String,
    val label: String,
    val stylingKey: String,
    val storedIconName: String?,
    val colorHex: String? = null,
    val total: Double,
    val count: Int
)

@Composable
private fun CategoryFilterChip(
    category: String,
    stylingKey: String = category,
    storedIconName: String? = null,
    customColor: Color? = null,
    selected: Boolean,
    selectedColor: Color,
    onClick: () -> Unit
) {
    val styling = getCategoryStyling(stylingKey, customColor = customColor, storedIconName = storedIconName)
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) selectedColor else IndBackground,
        border = BorderStroke(1.dp, if (selected) selectedColor else IndBorderSubtle),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (selected) Color.White.copy(alpha = 0.2f) else styling.second),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    styling.first,
                    contentDescription = category,
                    tint = if (selected) Color.White else styling.third,
                    modifier = Modifier.size(12.dp)
                )
            }
            Text(
                text = prettyCategory(category),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) Color.White else IndTextPrimary,
                maxLines = 1
            )
        }
    }
}

@Composable
fun CreditItemCard(
    item: IncomeSource,
    currencySymbol: String,
    onToggleReceived: () -> Unit,
    onToggleRecurring: () -> Unit = {},
    onEdit: () -> Unit,
    onDelete: () -> Unit = {},
    instrument: ResolvedTransactionInstrument? = null,
    onChangeInstrument: (() -> Unit)? = null
) {
    val categoryName = if (item.category.isNotBlank()) item.category else "Income"
    val displayTitle = item.title.ifBlank { item.name.ifBlank { "Credit Transaction" } }

    val formattedDateTime = remember(item.receivedDateTimestamp, item.sourceMonth, item.sourceYear, item.isReceived) {
        val prefix = if (item.isReceived) "Credited on" else "Expected on"
        val day = incomeDayOfMonth(item)
        val m = if (item.sourceMonth > 0) item.sourceMonth else 10
        val y = if (item.sourceYear > 0) item.sourceYear else 2026
        formatTransactionTimestamp(prefix, item.receivedDateTimestamp, day, m, y)
    }

    val creditMetaLine = remember(categoryName, item.isRecurring) {
        buildString {
            append(prettyCategory(categoryName))
            if (item.isRecurring) {
                append(" • 🔁 Recurring")
            }
        }
    }

    val resolvedInstrument = instrument ?: remember(item) {
        AnalyticsAccountIntelligenceEngine.resolveInstrumentForIncome(item)
    }

    SleekTransactionCardShell(
        modifier = Modifier.testTag("credit_card_item_${item.id}"),
        borderColor = SleekTxTokens.CardBorder.copy(alpha = 0.85f),
        elevation = 1.dp,
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 0.dp),
        onClick = onEdit
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val maxAmountWidth = (maxWidth * 0.36f).coerceAtLeast(82.dp)
            val maxInstrumentWidth = (maxWidth * 0.44f).coerceAtLeast(96.dp)
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        CategoryIconBadge(
                            categoryKey = categoryName,
                            badgeSize = 36.dp,
                            iconSize = 18.dp,
                            circular = true
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            Text(
                                text = displayTitle,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.5.sp,
                                lineHeight = 18.sp,
                                color = SleekTxTokens.TitleInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Text(
                                text = formattedDateTime,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                fontWeight = FontWeight.Normal,
                                color = SleekTxTokens.MutedSlate,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.widthIn(max = maxAmountWidth)
                    ) {
                        com.example.ui.components.AutoSizeAmountText(
                            text = "+ $currencySymbol${"%,.0f".format(item.amount)}",
                            fontWeight = FontWeight.Bold,
                            baseFontSize = 15.sp,
                            minFontSize = 10.sp,
                            color = SleekTxTokens.IncomeAmountEmerald
                        )

                        SleekTransactionStatusPill(
                            label = if (item.isReceived) "CREDITED" else "PENDING",
                            tone = if (item.isReceived) SleekTxStatusTone.SUCCESS else SleekTxStatusTone.PENDING,
                            compact = true
                        )
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(start = 46.dp, top = 5.dp),
                    thickness = 0.5.dp,
                    color = Color(0xFFEEF2F6)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 46.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = creditMetaLine,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = SleekTxTokens.SubtitleSlate,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 6.dp)
                    )

                    TransactionInstrumentLogoBadge(
                        instrument = resolvedInstrument,
                        onClick = onChangeInstrument,
                        modifier = Modifier
                            .widthIn(max = maxInstrumentWidth)
                            .testTag("credit_instrument_badge_${item.id}")
                    )
                }
            }
        }
    }
}

private data class DateGroupKey(val year: Int, val month: Int, val day: Int) : Comparable<DateGroupKey> {
    override fun compareTo(other: DateGroupKey): Int {
        val v1 = year * 10000 + month * 100 + day
        val v2 = other.year * 10000 + other.month * 100 + other.day
        return v1.compareTo(v2)
    }
}

private fun debitRecencyMillis(item: DebitItem, month: Int, year: Int): Long {
    if (item.createdAt > 0L) return item.createdAt
    item.paidDateTimestamp?.takeIf { it > 0L }?.let { return it }
    val itemM = if (item.month in 1..12) item.month else month
    val itemY = if (item.year > 2000) item.year else year
    val day = item.dueDateDay.coerceIn(1, 28)
    return java.util.Calendar.getInstance().apply {
        set(itemY, itemM - 1, day, 12, 0, 0)
        set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis
}

private fun compareDebitsByRecency(month: Int, year: Int): Comparator<DebitItem> =
    compareByDescending<DebitItem> { debitRecencyMillis(it, month, year) }.thenByDescending { it.id }

private fun incomeDayOfMonth(item: IncomeSource, month: Int = 10, year: Int = 2026): Int {
    val ts = item.receivedDateTimestamp
    if (ts != null && ts > 0L) {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = ts }
        return cal.get(java.util.Calendar.DAY_OF_MONTH).coerceIn(1, 31)
    }
    return 1
}

private fun creditRecencyMillis(item: IncomeSource, month: Int, year: Int): Long {
    val ts = item.receivedDateTimestamp
    if (ts != null && ts > 0L) return ts
    val itemM = if (item.sourceMonth in 1..12) item.sourceMonth else month
    val itemY = if (item.sourceYear > 2000) item.sourceYear else year
    val day = incomeDayOfMonth(item, itemM, itemY)
    return java.util.Calendar.getInstance().apply {
        set(itemY, itemM - 1, day, 12, 0, 0)
        set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis
}

private fun compareCreditsByRecency(month: Int = 10, year: Int = 2026): Comparator<IncomeSource> =
    compareByDescending<IncomeSource> { creditRecencyMillis(it, month, year) }.thenByDescending { it.id }

