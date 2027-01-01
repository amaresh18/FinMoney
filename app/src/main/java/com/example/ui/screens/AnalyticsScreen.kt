package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.CategorySummary
import com.example.data.model.DebitItem
import com.example.data.model.MonthlyFinanceSummary
import com.example.data.model.SalaryRecord
import com.example.data.model.getTagList
import com.example.data.model.getDisplayTitle
import com.example.ui.FinMoneyViewModel
import com.example.ui.analytics.AnalyticsAccountIntelligenceEngine
import com.example.ui.analytics.AnalyticsAccountsAndP2pSectionCard
import com.example.ui.analytics.AnalyticsExecutiveHeroCard
import com.example.ui.analytics.AnalyticsExecutiveInsightsGrid
import com.example.ui.analytics.AnalyticsMetricsEngine
import com.example.ui.analytics.AnalyticsSectionFilter
import com.example.ui.analytics.AnalyticsSectionFilterBar
import com.example.ui.analytics.RankedCategoryRowCard
import com.example.ui.analytics.SixMonthSpendingTrendCard
import com.example.ui.components.*
import com.example.ui.theme.*
import kotlin.math.abs

@Composable
fun AnalyticsScreen(
    viewModel: FinMoneyViewModel,
    onBackToDashboard: () -> Unit,
    onOpenInstrumentTransaction: ((com.example.ui.analytics.InstrumentTxItem) -> Unit)? = null
) {
    val month by viewModel.analyticsMonth.collectAsStateWithLifecycle()
    val year by viewModel.analyticsYear.collectAsStateWithLifecycle()
    val currencySymbol by viewModel.currencySymbol.collectAsStateWithLifecycle()
    val isFinancialSafetyVisible by viewModel.isFinancialSafetyVisible.collectAsStateWithLifecycle()
    val summaryRaw by viewModel.analyticsMonthlySummary.collectAsStateWithLifecycle()
    val summary = summaryRaw ?: MonthlyFinanceSummary()
    val salaryRecord by viewModel.analyticsSalaryRecord.collectAsStateWithLifecycle()
    val allDebits by viewModel.allDebits.collectAsStateWithLifecycle()
    val selectedSpecificDay by viewModel.analyticsSelectedSpecificDay.collectAsStateWithLifecycle()
    val selectedStartDay by viewModel.analyticsSelectedStartDay.collectAsStateWithLifecycle()
    val selectedEndDay by viewModel.analyticsSelectedEndDay.collectAsStateWithLifecycle()
    val analyticsCustomDateRange by viewModel.analyticsCustomDateRange.collectAsStateWithLifecycle()
    val reconciliation by viewModel.analyticsReconciliation.collectAsStateWithLifecycle()
    val bankTransactions by viewModel.bankTransactions.collectAsStateWithLifecycle()
    val analyticsPeriodDebits by viewModel.analyticsDebits.collectAsStateWithLifecycle()
    val activeUserProfile by viewModel.userProfile.collectAsStateWithLifecycle()

    val bankBalances = remember(reconciliation) {
        val recon = reconciliation
        if (recon != null && recon.bankBalancesJson.isNotBlank() && recon.bankBalancesJson != "[]") {
            com.example.data.repository.FinMoneyRepository.parseBankBalances(recon.bankBalancesJson)
        } else {
            emptyList()
        }
    }
    val startingBankBalance = remember(bankBalances) {
        bankBalances.sumOf { it.startingBalance }
    }

    val monthName = FinMoneyViewModel.getMonthName(month)

    var selectedSection by remember { mutableStateOf(AnalyticsSectionFilter.ALL) }
    var showCalendarPicker by remember { mutableStateOf(false) }
    var selectedCategoryForDrillDown by remember { mutableStateOf<CategorySummary?>(null) }
    var showIncomeDrillDown by remember { mutableStateOf(false) }

    var editingDebitItem by remember { mutableStateOf<DebitItem?>(null) }
    var expensePendingDelete by remember { mutableStateOf<DebitItem?>(null) }
    var showAddCustomCategoryDialog by remember { mutableStateOf(false) }
    var showManageCustomCategoriesDialog by remember { mutableStateOf(false) }
    var editingCustomCategory by remember { mutableStateOf<com.example.data.model.CustomCategory?>(null) }
    var pendingCustomCategoryName by remember { mutableStateOf<String?>(null) }
    var pendingCustomCategoryRowId by remember { mutableStateOf<String?>(null) }
    val customCategories by viewModel.customCategories.collectAsStateWithLifecycle()
    val customExpenseTags by viewModel.customExpenseTags.collectAsStateWithLifecycle()
    val learnedRules by viewModel.learnedRules.collectAsStateWithLifecycle()

    val currentMonthDebits = remember(allDebits, month, year) {
        allDebits.filter { it.month == month && it.year == year }
    }

    val executiveMetrics = remember(summary, allDebits, month, year) {
        AnalyticsMetricsEngine.compute(
            summary = summary,
            allDebits = allDebits,
            month = month,
            year = year
        )
    }

    val dateLabel = remember(monthName, year, selectedStartDay, selectedEndDay, selectedSpecificDay, analyticsCustomDateRange) {
        val range = analyticsCustomDateRange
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
            selectedStartDay != null -> "$monthName $selectedStartDay, $year"
            selectedSpecificDay != null -> "$monthName $selectedSpecificDay, $year"
            else -> "$monthName $year"
        }
    }

    val topCategorySummary = remember(summary.categoryBreakdown) {
        summary.categoryBreakdown.maxByOrNull { it.totalAmount }
    }

    val excludedInstrumentKeys by viewModel.excludedInstrumentKeys.collectAsStateWithLifecycle()
    val allKnownInstrumentsOverview by viewModel.allKnownInstrumentsOverview.collectAsStateWithLifecycle()

    val accountsAndP2pOverview = remember(
        bankTransactions,
        analyticsPeriodDebits,
        summary.incomeSources,
        bankBalances,
        month,
        year,
        analyticsCustomDateRange,
        selectedSpecificDay,
        selectedStartDay,
        selectedEndDay,
        activeUserProfile,
        excludedInstrumentKeys
    ) {
        AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions = bankTransactions,
            periodDebits = analyticsPeriodDebits,
            incomeSources = summary.incomeSources,
            bankBalances = bankBalances,
            month = month,
            year = year,
            customDateRange = analyticsCustomDateRange,
            selectedDay = selectedSpecificDay,
            selectedStartDay = selectedStartDay,
            selectedEndDay = selectedEndDay,
            userDisplayName = activeUserProfile?.name.orEmpty(),
            userPhoneDigits = activeUserProfile?.phoneNumber.orEmpty(),
            excludedInstrumentKeys = excludedInstrumentKeys
        )
    }

    val showCashFlow = selectedSection == AnalyticsSectionFilter.ALL || selectedSection == AnalyticsSectionFilter.CASH_FLOW
    val showAccountsAndP2p = selectedSection == AnalyticsSectionFilter.ALL || selectedSection == AnalyticsSectionFilter.ACCOUNTS
    val showCalendar = selectedSection == AnalyticsSectionFilter.ALL || selectedSection == AnalyticsSectionFilter.CALENDAR
    val showCategories = selectedSection == AnalyticsSectionFilter.ALL || selectedSection == AnalyticsSectionFilter.CATEGORIES

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(IndBackground)
            .testTag("analytics_screen_list"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = 104.dp)
    ) {
        // 1. Full-bleed Midnight Navy Executive Analytics Hero
        item(key = "analytics_hero") {
            AnalyticsExecutiveHeroCard(
                periodLabel = dateLabel,
                currencySymbol = currencySymbol,
                metrics = executiveMetrics,
                isPrivacyVisible = isFinancialSafetyVisible,
                onBack = onBackToDashboard,
                onOpenPeriodPicker = { showCalendarPicker = true },
                onPreviousMonth = { viewModel.previousAnalyticsMonth() },
                onNextMonth = { viewModel.nextAnalyticsMonth() },
                onTogglePrivacy = { viewModel.toggleFinancialSafetyVisible() },
                onOpenIncomeBreakdown = { showIncomeDrillDown = true },
                fullBleed = true
            )
        }

        // 2. Segmented Section Filter Bar (Overview / Cash Flow / Calendar / Categories)
        item(key = "analytics_section_filter") {
            AnalyticsSectionContainer {
                AnalyticsSectionFilterBar(
                    selected = selectedSection,
                    onSelect = { selectedSection = it }
                )
            }
        }

        // 3. Executive Cash Flow Insights & Velocity Section
        if (showCashFlow) {
            item(key = "analytics_insights_bento") {
                AnalyticsSectionContainer {
                    AnalyticsExecutiveInsightsGrid(
                        metrics = executiveMetrics,
                        currencySymbol = currencySymbol,
                        isPrivacyVisible = isFinancialSafetyVisible,
                        onInspectTopCategory = {
                            topCategorySummary?.let { selectedCategoryForDrillDown = it }
                        }
                    )
                }
            }

            item(key = "analytics_six_month_velocity") {
                AnalyticsSectionContainer {
                    SixMonthSpendingTrendCard(
                        points = executiveMetrics.sixMonthTrend,
                        currencySymbol = currencySymbol,
                        isPrivacyVisible = isFinancialSafetyVisible,
                        onSelectMonthYear = { m, y ->
                            viewModel.setAnalyticsMonthYear(m, y, null)
                        }
                    )
                }
            }

            // Day-Wise Closing Net Balance Graph (Preserved 100%)
            item(key = "analytics_closing_balance_chart") {
                AnalyticsSectionContainer {
                    DayWiseClosingNetBalanceChartCard(
                        month = month,
                        year = year,
                        debits = allDebits,
                        incomeSources = summary.incomeSources,
                        startingBalance = startingBankBalance,
                        currencySymbol = currencySymbol,
                        isPrivacyVisible = isFinancialSafetyVisible,
                        selectedDay = selectedSpecificDay,
                        onSelectDay = { day ->
                            viewModel.setAnalyticsSelectedSpecificDay(day)
                        }
                    )
                }
            }

            // Upgraded Income vs Expense Cash Flow Ratio Card
            item(key = "analytics_income_vs_expense") {
                AnalyticsSectionContainer {
                    AnimatedIncomeVsExpenseAnalyticsCard(
                        summary = summary,
                        currencySymbol = currencySymbol,
                        isPrivacyVisible = isFinancialSafetyVisible,
                        onOpenIncomeBreakdown = { showIncomeDrillDown = true }
                    )
                }
            }
        }

        // 3B. Intelligent Cards, Bank Accounts & P2P Transfers Section
        if (showAccountsAndP2p) {
            item(key = "analytics_accounts_and_p2p") {
                AnalyticsSectionContainer {
                    AnalyticsAccountsAndP2pSectionCard(
                        overview = accountsAndP2pOverview,
                        currencySymbol = currencySymbol,
                        isPrivacyVisible = isFinancialSafetyVisible,
                        pickerOverview = allKnownInstrumentsOverview,
                        onReassignTransaction = { txItem, type, name, last4 ->
                            viewModel.reassignInstrumentTxItem(txItem, type, name, last4)
                        },
                        onSaveStartingBalance = { type, key, name, last4, startingBalance ->
                            viewModel.saveEntityStartingBalance(type, key, name, last4, startingBalance, month, year)
                        },
                        onRenameOrReclassifyEntity = { oldType, oldName, oldLast4, newType, newName, newLast4, affected ->
                            viewModel.renameOrReclassifyInstrument(oldType, oldName, oldLast4, newType, newName, newLast4, affected)
                        },
                        onRemoveEntity = { type, name, last4 ->
                            viewModel.removeInstrumentEntity(type, name, last4)
                        },
                        onOpenTransaction = onOpenInstrumentTransaction
                    )
                }
            }
        }

        // 4. Daily Budget P&L Calendar Section (Preserved 100%)
        if (showCalendar) {
            item(key = "analytics_budget_calendar") {
                AnalyticsSectionContainer {
                    BudgetCalendarView(
                        selectedMonth = month,
                        selectedYear = year,
                        selectedDay = selectedSpecificDay,
                        currencySymbol = currencySymbol,
                        isPrivacyVisible = isFinancialSafetyVisible,
                        debits = allDebits,
                        incomeSources = summary.incomeSources,
                        customCategories = customCategories,
                        customExpenseTags = customExpenseTags,
                        monthlyBudgetPreference = summary.totalIncome,
                        onSelectDate = { m, y, d -> viewModel.setAnalyticsMonthYear(m, y, d) },
                        onPreviousMonth = { viewModel.previousAnalyticsMonth() },
                        onNextMonth = { viewModel.nextAnalyticsMonth() },
                        onAddDebitForDate = null,
                        onEditDebit = null,
                        onDeleteDebit = null,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // 5. Category Allocation Donut & Ranked Breakdown Section (Preserved 100%)
        if (showCategories) {
            item(key = "analytics_category_donut") {
                AnalyticsSectionContainer {
                    DashboardPieChartCard(
                        categorySummaries = summary.categoryBreakdown,
                        currencySymbol = currencySymbol,
                        isPrivacyVisible = isFinancialSafetyVisible
                    )
                }
            }

            item(key = "analytics_category_header") {
                AnalyticsSectionContainer {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Spend by Category",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = IndNavyHeader
                            )
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = IndBlueLight
                            ) {
                                Text(
                                    text = "${summary.categoryBreakdown.size}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = IndNavyHeader,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = "Tap to inspect",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = IndTextMuted
                        )
                    }
                }
            }

            if (summary.categoryBreakdown.isEmpty()) {
                item(key = "analytics_category_empty") {
                    AnalyticsSectionContainer {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = IndSurface,
                            border = BorderStroke(1.dp, IndBorderSubtle),
                            shadowElevation = 2.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(IndBlueLight),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.PieChart,
                                        contentDescription = null,
                                        tint = IndNavyHeader,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Text(
                                    text = "No category expenses yet",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = IndNavyHeader
                                )
                                Text(
                                    text = "Transactions recorded for $monthName $year will rank here automatically.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IndTextSecondary
                                )
                            }
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = summary.categoryBreakdown,
                    key = { idx, cat -> "cat_${cat.categoryKey}_$idx" }
                ) { index, cat ->
                    val categoryShare = if (summary.totalDebits > 0) (cat.totalAmount / summary.totalDebits).toFloat() else 0f
                    AnalyticsSectionContainer {
                        RankedCategoryRowCard(
                            rank = index + 1,
                            category = cat,
                            shareRatio = categoryShare,
                            currencySymbol = currencySymbol,
                            isPrivacyVisible = isFinancialSafetyVisible,
                            onClick = { selectedCategoryForDrillDown = cat }
                        )
                    }
                }
            }
        }
    }

    if (showCalendarPicker) {
        val range = analyticsCustomDateRange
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
                viewModel.setAnalyticsMonthYear(m, y, d)
                showCalendarPicker = false
            },
            onSelectDateRange = { m, y, s, e ->
                viewModel.setAnalyticsDateRangeFilter(m, y, s, e)
                showCalendarPicker = false
            },
            onSelectFullDateRange = { sy, sm, sd, ey, em, ed ->
                viewModel.setAnalyticsFullDateRange(sy, sm, sd, ey, em, ed)
                showCalendarPicker = false
            }
        )
    }

    // Category Drill-Down Dialog
    selectedCategoryForDrillDown?.let { cat ->
        val matchingDebits = remember(currentMonthDebits, cat) {
            currentMonthDebits.filter { debitMatchesCategorySummary(it, cat) }
        }

        CategoryDrillDownDialog(
            categorySummary = cat,
            debitItems = matchingDebits,
            monthName = monthName,
            year = year,
            month = month,
            currencySymbol = currencySymbol,
            onDismiss = { selectedCategoryForDrillDown = null },
            onEditItem = null,
            onDeleteItem = null,
            onTogglePaid = null,
            onToggleCreditCard = null,
            onToggleRecurring = null
        )
    }

    if (editingDebitItem != null) {
        val item = editingDebitItem!!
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
            onDismiss = { editingDebitItem = null },
            onSaveBatch = { batch ->
                batch.firstOrNull()?.let { viewModel.updateDebit(it) }
                editingDebitItem = null
            },
            pendingCustomCategoryName = pendingCustomCategoryName,
            pendingCustomCategoryRowId = pendingCustomCategoryRowId,
            onPendingCustomCategoryApplied = {
                pendingCustomCategoryName = null
                pendingCustomCategoryRowId = null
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
            onDelete = { cat -> viewModel.deleteCustomCategory(cat) },
            expenseCountForCategory = { name -> viewModel.countExpensesUsingCustomCategory(name) }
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

    // Income Drill-Down Dialog
    if (showIncomeDrillDown) {
        IncomeDrillDownDialog(
            salaryRecord = salaryRecord,
            incomeSources = summary.incomeSources,
            totalIncome = summary.totalIncome,
            monthName = monthName,
            year = year,
            currencySymbol = currencySymbol,
            onDismiss = { showIncomeDrillDown = false }
        )
    }
}

@Composable
private fun AnalyticsSectionContainer(
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppTheme.dimensions.screenHorizontal),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 840.dp),
            content = content
        )
    }
}

@Composable
fun AnimatedIncomeVsExpenseAnalyticsCard(
    summary: MonthlyFinanceSummary,
    currencySymbol: String,
    isPrivacyVisible: Boolean,
    onOpenIncomeBreakdown: (() -> Unit)? = null
) {
    val income = summary.totalIncome.coerceAtLeast(0.0)
    val expense = summary.totalDebits.coerceAtLeast(0.0)
    val net = summary.netFlexibleSpending
    val maxVal = maxOf(income, expense, 1.0)
    val incomeRatio by animateFloatAsState(
        targetValue = if (income > 0.0) (income / maxVal).toFloat().coerceIn(0.06f, 1f) else 0f,
        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
        label = "IncomeRatio"
    )
    val expenseRatio by animateFloatAsState(
        targetValue = if (expense > 0.0) (expense / maxVal).toFloat().coerceIn(0.06f, 1f) else 0f,
        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
        label = "ExpenseRatio"
    )
    val expenseOfIncomePct = if (income > 0.0) ((expense / income) * 100.0).toInt().coerceAtMost(999) else 0

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = IndSurface,
        border = BorderStroke(1.dp, IndBorderSubtle),
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("analytics_income_vs_expense_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Cash Flow Balance",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = IndNavyHeader
                    )
                    Text(
                        text = if (income > 0.0) {
                            "Spending represents $expenseOfIncomePct% of inflows"
                        } else {
                            "Income vs Expense comparison"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = IndTextSecondary
                    )
                }

                if (onOpenIncomeBreakdown != null) {
                    Surface(
                        onClick = onOpenIncomeBreakdown,
                        shape = RoundedCornerShape(10.dp),
                        color = IndBlueLight,
                        modifier = Modifier.testTag("analytics_cashflow_income_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "Sources",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = IndNavyHeader
                            )
                            Icon(
                                imageVector = Icons.Filled.ChevronRight,
                                contentDescription = "View income sources",
                                tint = IndNavyHeader,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CashFlowComparisonBarRow(
                    label = "Inflow",
                    amountText = if (!isPrivacyVisible) "$currencySymbol••••" else AnalyticsMetricsEngine.formatFullCurrency(income, currencySymbol),
                    ratio = incomeRatio,
                    barColor = IndGreenDark,
                    valueColor = IndGreenDark
                )
                CashFlowComparisonBarRow(
                    label = "Outflow",
                    amountText = if (!isPrivacyVisible) "$currencySymbol••••" else AnalyticsMetricsEngine.formatFullCurrency(expense, currencySymbol),
                    ratio = expenseRatio,
                    barColor = IndNavyHeader,
                    valueColor = IndRed
                )
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (net >= 0.0) IndCardSecondary else IndRedLight,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (net >= 0.0) "Monthly Surplus" else "Monthly Deficit",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (net >= 0.0) IndNavyHeader else IndRed
                    )
                    Text(
                        text = if (!isPrivacyVisible) "$currencySymbol••••"
                        else "${if (net >= 0.0) "+" else "-"}${AnalyticsMetricsEngine.formatFullCurrency(abs(net), currencySymbol)}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (net >= 0.0) IndGreenDark else IndRed
                    )
                }
            }
        }
    }
}

@Composable
private fun CashFlowComparisonBarRow(
    label: String,
    amountText: String,
    ratio: Float,
    barColor: Color,
    valueColor: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = IndTextSecondary
            )
            Text(
                text = amountText,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        LinearProgressIndicator(
            progress = { ratio.coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(9.dp)
                .clip(RoundedCornerShape(5.dp)),
            color = barColor,
            trackColor = IndCardSecondary
        )
    }
}

@Composable
fun CategoryDrillDownDialog(
    categorySummary: CategorySummary,
    debitItems: List<DebitItem>,
    monthName: String,
    year: Int,
    month: Int = 10,
    currencySymbol: String,
    onDismiss: () -> Unit,
    onEditItem: ((DebitItem) -> Unit)? = null,
    onDeleteItem: ((DebitItem) -> Unit)? = null,
    onTogglePaid: ((DebitItem) -> Unit)? = null,
    onToggleCreditCard: ((DebitItem) -> Unit)? = null,
    onToggleRecurring: ((DebitItem) -> Unit)? = null
) {
    var filterMode by remember { mutableStateOf("ALL") }

    val liveTotalAmount = remember(debitItems) { debitItems.sumOf { it.amount } }
    val livePaidAmount = remember(debitItems) { debitItems.filter { it.isPaid }.sumOf { it.amount } }
    val livePendingAmount = remember(liveTotalAmount, livePaidAmount) { (liveTotalAmount - livePaidAmount).coerceAtLeast(0.0) }

    val filteredItems = remember(debitItems, filterMode, month, year) {
        val list = when (filterMode) {
            "PAID" -> debitItems.filter { it.isPaid }
            "PENDING" -> debitItems.filter { !it.isPaid }
            else -> debitItems
        }
        list.sortedWith(compareDebitsByRecency(month, year))
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth(0.95f)
                .imePadding()
                .padding(vertical = 16.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = IndSurface)
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CategoryIconBadge(
                                categoryKey = if (categorySummary.categoryKey.startsWith(com.example.ui.components.CUSTOM_CATEGORY_FILTER_PREFIX, ignoreCase = true)) {
                                    categorySummary.categoryName
                                } else {
                                    categorySummary.categoryKey.ifBlank { categorySummary.categoryName }
                                },
                                storedIconName = categorySummaryStoredIcon(categorySummary),
                                customColor = customCategoryTint(categorySummary.colorHex)
                            )
                            Column {
                                Text(
                                    text = categorySummary.categoryName,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = IndTextPrimary
                                )
                                Text(
                                    text = "$monthName $year Drill-Down",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IndTextSecondary
                                )
                            }
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Filled.Close, contentDescription = "Close", tint = IndTextSecondary)
                        }
                    }
                }

                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = IndCardSecondary,
                        border = androidx.compose.foundation.BorderStroke(1.dp, IndBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("TOTAL CATEGORY SPEND", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = IndTextMuted)
                                Text(
                                    text = "$currencySymbol${"%,.0f".format(liveTotalAmount)}",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = IndNavyHeader
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("STATUS BREAKDOWN", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = IndTextMuted)
                                Text("Paid: $currencySymbol${"%,.0f".format(livePaidAmount)}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = IndGreenDark)
                                Text("Pending: $currencySymbol${"%,.0f".format(livePendingAmount)}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = IndRed)
                            }
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            "PENDING" to "Pending (${debitItems.count { !it.isPaid }})",
                            "PAID" to "Paid (${debitItems.count { it.isPaid }})"
                        ).forEach { (mode, label) ->
                            FilterChip(
                                selected = filterMode == mode,
                                onClick = {
                                    filterMode = if (filterMode == mode) "ALL" else mode
                                },
                                label = { Text(label, fontSize = 11.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                if (filteredItems.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("No items found under this filter.", color = IndTextSecondary, fontSize = 12.sp)
                        }
                    }
                } else {
                    items(filteredItems, key = { it.id }) { item ->
                        DebitItemCard(
                            item = item,
                            currencySymbol = currencySymbol,
                            onTogglePaid = { onTogglePaid?.invoke(item) },
                            onToggleCreditCard = { onToggleCreditCard?.invoke(item) },
                            onToggleRecurring = { onToggleRecurring?.invoke(item) },
                            onEdit = { onEditItem?.invoke(item) },
                            onDelete = { onDeleteItem?.invoke(item) }
                        )
                    }
                }

                item {
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = IndNavyHeader),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Done", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun IncomeDrillDownDialog(
    salaryRecord: SalaryRecord?,
    incomeSources: List<com.example.data.model.IncomeSource>,
    totalIncome: Double,
    monthName: String,
    year: Int,
    currencySymbol: String,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth(0.95f)
                .imePadding()
                .padding(vertical = 16.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = IndSurface)
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Income & Credits Drill-Down", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = IndTextPrimary)
                            Text("$monthName $year Inflow Breakdown", style = MaterialTheme.typography.bodySmall, color = IndTextSecondary)
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Filled.Close, contentDescription = "Close", tint = IndTextSecondary)
                        }
                    }
                }

                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = IndGreenLight,
                        border = androidx.compose.foundation.BorderStroke(1.dp, IndGreen.copy(alpha = 0.35f))
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("TOTAL MONTHLY INFLOW", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = IndGreenDark)
                            Text("$currencySymbol${"%,.0f".format(totalIncome)}", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold, color = IndGreenDark)
                        }
                    }
                }

                items(incomeSources) { src ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = IndSurface,
                        border = androidx.compose.foundation.BorderStroke(1.dp, IndBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(src.title.ifBlank { src.name }, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = IndTextPrimary)
                                Text(src.category, fontSize = 11.sp, color = IndTextSecondary)
                            }
                            Text(
                                text = "$currencySymbol${"%,.0f".format(src.amount)}",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                color = IndGreenDark
                            )
                        }
                    }
                }

                item {
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = IndNavyHeader),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Done", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
