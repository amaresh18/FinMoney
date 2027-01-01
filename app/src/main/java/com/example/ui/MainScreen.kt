package com.example.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import android.widget.Toast
import kotlinx.coroutines.flow.collectLatest
import com.example.service.BankSyncManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.ui.components.AutoExpenseTrackingHeaderStrip
import com.example.ui.components.BrandLogo
import com.example.ui.components.BrandType
import com.example.ui.components.NotificationAccessRequestDialog
import com.example.ui.components.AddCustomCategoryDialog
import com.example.ui.components.ManageCustomCategoriesDialog
import com.example.ui.entry.CommonEntryType
import com.example.util.FinMoneyPrefs
import com.example.util.NotificationPermissionsHelper
import com.example.ui.screens.*
import com.example.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    initialOpenPending: Boolean = false,
    onPendingConsumed: () -> Unit = {},
    initialLoanCloudId: String? = null,
    initialLoanId: Long? = null,
    onLoanOpenConsumed: () -> Unit = {}
) {
    val viewModel: FinMoneyViewModel = viewModel()
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        viewModel.userNotice.collectLatest { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }
    LaunchedEffect(Unit) {
        BankSyncManager.syncNotificationEvents.collectLatest { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }
    var selectedTab by remember { mutableIntStateOf(0) }
    var showPendingTransactions by remember { mutableStateOf(initialOpenPending) }

    LaunchedEffect(initialOpenPending) {
        if (initialOpenPending) {
            showPendingTransactions = true
            onPendingConsumed()
        }
    }

    val unreadNotificationCount by viewModel.unreadNotificationCount.collectAsStateWithLifecycle()
    val pendingTransactions by viewModel.pendingBankTransactions.collectAsStateWithLifecycle()
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val currencySymbol by viewModel.currencySymbol.collectAsStateWithLifecycle()
    val currentMonth by viewModel.currentMonth.collectAsStateWithLifecycle()
    val currentYear by viewModel.currentYear.collectAsStateWithLifecycle()
    val allDebits by viewModel.allDebits.collectAsStateWithLifecycle()
    val bankTransactions by viewModel.bankTransactions.collectAsStateWithLifecycle()
    val monthlySummary by viewModel.monthlySummary.collectAsStateWithLifecycle()
    val currentReconciliation by viewModel.currentReconciliation.collectAsStateWithLifecycle()
    val customCategories by viewModel.customCategories.collectAsStateWithLifecycle()
    val customExpenseTags by viewModel.customExpenseTags.collectAsStateWithLifecycle()
    val learnedRules by viewModel.learnedRules.collectAsStateWithLifecycle()

    var focusLoanCloudId by remember { mutableStateOf(initialLoanCloudId) }
    var focusLoanId by remember { mutableStateOf(initialLoanId) }

    LaunchedEffect(initialLoanCloudId, initialLoanId) {
        if (!initialLoanCloudId.isNullOrBlank() || (initialLoanId != null && initialLoanId > 0L)) {
            focusLoanCloudId = initialLoanCloudId
            focusLoanId = initialLoanId
            selectedTab = 1
            showPendingTransactions = false
            onLoanOpenConsumed()
        }
    }
    LaunchedEffect(Unit) {
        viewModel.pullLoanInboxAsync()
        viewModel.checkNotificationAccess(context)
    }

    val isAutoExpenseTrackingReady by viewModel.isAutoExpenseTrackingReady.collectAsStateWithLifecycle()
    var showAutoTrackPermissionDialog by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.checkNotificationAccess(context)
                if (NotificationPermissionsHelper.hasNotificationListenerAccess(context)) {
                    showAutoTrackPermissionDialog = false
                    com.example.service.BankSyncManager.ensureServiceBound(context)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val postNotificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.checkNotificationAccess(context)
        if (!NotificationPermissionsHelper.hasNotificationListenerAccess(context)) {
            showAutoTrackPermissionDialog = true
        }
    }

    fun beginAutoTrackPermissionFlow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !NotificationPermissionsHelper.hasPostNotifications(context)
        ) {
            postNotificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (!NotificationPermissionsHelper.hasNotificationListenerAccess(context)) {
            showAutoTrackPermissionDialog = true
        }
    }

    LaunchedEffect(Unit) {
        if (!NotificationPermissionsHelper.isAutoExpenseTrackingReady(context) &&
            FinMoneyPrefs.shouldShowAutoTrackOnboarding(context)
        ) {
            FinMoneyPrefs.markAutoTrackOnboardingSeen(context)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !NotificationPermissionsHelper.hasPostNotifications(context)
            ) {
                postNotificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else if (!NotificationPermissionsHelper.hasNotificationListenerAccess(context)) {
                showAutoTrackPermissionDialog = true
            }
        }
    }

    var showCommonEntryScreen by remember { mutableStateOf(false) }
    var commonEntryInitialType by remember { mutableStateOf(CommonEntryType.EXPENSE) }
    var commonEntryEditingDebit by remember { mutableStateOf<com.example.data.model.DebitItem?>(null) }
    var commonEntryEditingIncome by remember { mutableStateOf<com.example.data.model.IncomeSource?>(null) }
    var showAddCustomCategoryDialog by remember { mutableStateOf(false) }
    var showManageCustomCategoriesDialog by remember { mutableStateOf(false) }
    var editingCustomCategory by remember { mutableStateOf<com.example.data.model.CustomCategory?>(null) }
    var pendingCustomCategoryName by remember { mutableStateOf<String?>(null) }
    var showAnalytics by remember { mutableStateOf(false) }
    var showProfileScreen by remember { mutableStateOf(false) }

    fun openCommonEntry(initialType: CommonEntryType = CommonEntryType.EXPENSE) {
        commonEntryEditingDebit = null
        commonEntryEditingIncome = null
        commonEntryInitialType = initialType
        showCommonEntryScreen = true
    }

    fun openEditExpense(debit: com.example.data.model.DebitItem) {
        commonEntryEditingDebit = debit
        commonEntryEditingIncome = null
        commonEntryInitialType = CommonEntryType.EXPENSE
        showCommonEntryScreen = true
    }

    fun openEditIncome(income: com.example.data.model.IncomeSource) {
        commonEntryEditingDebit = null
        commonEntryEditingIncome = income
        commonEntryInitialType = CommonEntryType.INCOME
        showCommonEntryScreen = true
    }

    fun openInstrumentTransaction(txItem: com.example.ui.analytics.InstrumentTxItem) {
        viewModel.resolveEditableTransaction(txItem) { target ->
            when (target) {
                is FinMoneyViewModel.EditableTransactionTarget.Income -> {
                    openEditIncome(target.income)
                }
                is FinMoneyViewModel.EditableTransactionTarget.Expense -> {
                    openEditExpense(target.debit)
                }
                is FinMoneyViewModel.EditableTransactionTarget.BankAlert -> {
                    val tx = target.tx
                    if (tx.status.equals("PENDING", ignoreCase = true) && !tx.isConfirmed) {
                        showAnalytics = false
                        showPendingTransactions = true
                    } else if (tx.type.equals("CREDIT", ignoreCase = true)) {
                        val cal = java.util.Calendar.getInstance().apply { timeInMillis = tx.timestamp }
                        val syntheticIncome = com.example.data.model.IncomeSource(
                            id = "bankTx:${tx.id}",
                            title = tx.merchant.ifBlank { tx.bankName.ifBlank { "Credit" } },
                            name = tx.merchant.ifBlank { tx.bankName.ifBlank { "Credit" } },
                            amount = tx.amount,
                            category = tx.category.ifBlank { "OTHER" },
                            isReceived = true,
                            isRecurring = false,
                            receivedDateTimestamp = tx.timestamp,
                            sourceMonth = cal.get(java.util.Calendar.MONTH) + 1,
                            sourceYear = cal.get(java.util.Calendar.YEAR),
                            instrumentTag = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(
                                txItem.instrumentType,
                                txItem.instrumentName,
                                txItem.instrumentLast4
                            )
                        )
                        openEditIncome(syntheticIncome)
                    } else {
                        val cal = java.util.Calendar.getInstance().apply { timeInMillis = tx.timestamp }
                        val syntheticDebit = com.example.data.model.DebitItem(
                            id = 0L,
                            title = tx.merchant.ifBlank { tx.bankName.ifBlank { "Expense" } },
                            amount = tx.amount,
                            category = tx.category.ifBlank { com.example.data.model.DebitCategory.GENERAL.name },
                            month = cal.get(java.util.Calendar.MONTH) + 1,
                            year = cal.get(java.util.Calendar.YEAR),
                            dueDateDay = cal.get(java.util.Calendar.DAY_OF_MONTH),
                            dueDate = tx.timestamp,
                            paidDate = tx.timestamp,
                            paidDateTimestamp = tx.timestamp,
                            isPaid = true,
                            isPaidViaCreditCard = txItem.instrumentType == com.example.ui.analytics.TransactionInstrumentType.CREDIT_CARD,
                            isPaidViaDebitCard = txItem.instrumentType == com.example.ui.analytics.TransactionInstrumentType.DEBIT_CARD,
                            notes = "bankTx:${tx.id} " + com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(
                                txItem.instrumentType,
                                txItem.instrumentName,
                                txItem.instrumentLast4
                            )
                        )
                        openEditExpense(syntheticDebit)
                    }
                }
                null -> Unit
            }
        }
    }

    fun dismissFullScreenOverlays() {
        showPendingTransactions = false
        showAnalytics = false
        showProfileScreen = false
        showCommonEntryScreen = false
        commonEntryEditingDebit = null
        commonEntryEditingIncome = null
    }

    fun navigateToTab(tab: Int) {
        dismissFullScreenOverlays()
        selectedTab = tab
    }

    val overlayObscuresMainContent = showPendingTransactions || showProfileScreen

    // Intercept back button on secondary views or tabs to navigate back safely
    if (showProfileScreen) {
        BackHandler {
            showProfileScreen = false
        }
    } else if (showPendingTransactions) {
        BackHandler {
            showPendingTransactions = false
        }
    } else if (selectedTab != 0 || showAnalytics) {
        BackHandler {
            if (showAnalytics) {
                showAnalytics = false
            } else {
                selectedTab = 0
            }
        }
    }

    val pendingAlertsCount = pendingTransactions.size
    val isDashboardHeroVisible = selectedTab == 0 && !overlayObscuresMainContent && !showAnalytics
    val isAnalyticsHeroVisible = !overlayObscuresMainContent && (selectedTab == 2 || (selectedTab == 0 && showAnalytics))
    val isBillsHeroVisible = selectedTab == 3 && !overlayObscuresMainContent
    val isAccountsHeroVisible = selectedTab == 4 && !overlayObscuresMainContent
    val isFullBleedHeroVisible = isDashboardHeroVisible || isAnalyticsHeroVisible || isBillsHeroVisible || isAccountsHeroVisible

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val adaptiveDims = remember(maxWidth) {
        com.example.ui.theme.adaptiveDimensionsForWidth(maxWidth)
    }
    androidx.compose.runtime.CompositionLocalProvider(
        com.example.ui.theme.LocalDimensions provides adaptiveDims
    ) {
    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        containerColor = IndBackground,
        topBar = {
            if (!isFullBleedHeroVisible) {
            Column(modifier = Modifier.fillMaxWidth()) {
            Surface(
                color = IndSurface,
                shadowElevation = 3.dp,
                border = BorderStroke(1.dp, IndBorderSubtle)
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp)
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Left: Profile Avatar with Emerald verification dot + FinMoney Wordmark
                        Row(
                            modifier = Modifier.weight(1f, fill = false),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(11.dp)
                        ) {
                            val headerProfilePic = userProfile?.profilePicUri?.takeIf { it.isNotBlank() }
                                ?: userProfile?.profileImageUri?.takeIf { it.isNotBlank() }

                            Box(
                                modifier = Modifier
                                    .testTag("top_google_profile_button")
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        dismissFullScreenOverlays()
                                        showProfileScreen = true
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(
                                            androidx.compose.ui.graphics.Brush.linearGradient(MidnightHeroGradient)
                                        )
                                        .border(1.5.dp, IndGreen.copy(alpha = 0.7f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (!headerProfilePic.isNullOrBlank()) {
                                        AsyncImage(
                                            model = headerProfilePic,
                                            contentDescription = "Profile",
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                    } else {
                                        Text(
                                            text = (userProfile?.name?.takeIf { it != "Signed Out" && it.isNotBlank() }?.trim()?.take(1) ?: "F").uppercase(),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = Color.White
                                        )
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier.weight(1f, fill = false),
                                verticalArrangement = Arrangement.spacedBy(1.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "FinMoney",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = IndNavyHeader,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(IndGreen)
                                    )
                                }
                                Text(
                                    text = FinMoneyViewModel.getMonthName(currentMonth) + " " + currentYear,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = IndTextSecondary,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }
                        }
                        // Right: Quick Add & Notifications
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            IconButton(
                                onClick = { openCommonEntry(CommonEntryType.EXPENSE) },
                                modifier = Modifier
                                    .testTag("top_quick_add_button")
                                    .size(48.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(IndNavyHeader),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = "Add Expense or Income",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            IconButton(
                                onClick = {
                                    if (!isAutoExpenseTrackingReady) {
                                        beginAutoTrackPermissionFlow()
                                    } else if (showPendingTransactions) {
                                        showPendingTransactions = false
                                    } else {
                                        showAnalytics = false
                                        showPendingTransactions = true
                                    }
                                },
                                modifier = Modifier
                                    .testTag("notifications_button")
                                    .size(48.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                !isAutoExpenseTrackingReady -> IndAmberLight
                                                pendingAlertsCount > 0 || unreadNotificationCount > 0 -> IndAmberLight
                                                else -> IndCardSecondary
                                            }
                                        )
                                        .border(1.dp, IndBorder, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    BadgedBox(
                                        badge = {
                                            if (unreadNotificationCount > 0) {
                                                Badge(
                                                    containerColor = IndRed,
                                                    contentColor = Color.White
                                                ) {
                                                    Text(
                                                        if (unreadNotificationCount > 99) "99+"
                                                        else "$unreadNotificationCount"
                                                    )
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (pendingAlertsCount > 0) Icons.Filled.NotificationsActive else if (showPendingTransactions) Icons.Filled.Notifications else Icons.Outlined.Notifications,
                                            contentDescription = "Notifications & Approvals",
                                            tint = if (pendingAlertsCount > 0) IndAmber else IndNavyHeader,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (!isAutoExpenseTrackingReady) {
                AutoExpenseTrackingHeaderStrip(
                    missingStepLabel = NotificationPermissionsHelper.missingStepLabel(context),
                    onEnableClicked = { beginAutoTrackPermissionFlow() }
                )
            }
            }
            }
        },
        bottomBar = {
            Surface(
                color = IndSurface,
                shadowElevation = 12.dp,
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                border = BorderStroke(1.dp, IndBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding(),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp)
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        BottomNavTabSlot(
                            label = "Home",
                            icon = if (selectedTab == 0) Icons.Filled.AccountBalanceWallet else Icons.Outlined.AccountBalanceWallet,
                            contentDescription = "Dashboard",
                            selected = selectedTab == 0 && !overlayObscuresMainContent && !showAnalytics,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("nav_dashboard_tab"),
                            onClick = { navigateToTab(0) }
                        )

                        BottomNavTabSlot(
                            label = "Lent",
                            icon = if (selectedTab == 1) Icons.Filled.SwapHoriz else Icons.Outlined.SwapHoriz,
                            contentDescription = "Lent & Borrowed",
                            selected = selectedTab == 1 && !overlayObscuresMainContent,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("nav_lent_tab"),
                            onClick = { navigateToTab(1) }
                        )

                        // Center Thumb-Zone Quick-Add (+) Button for unified Expense & Income entry
                        Box(
                            modifier = Modifier.padding(horizontal = 3.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                onClick = { openCommonEntry(CommonEntryType.EXPENSE) },
                                shape = CircleShape,
                                shadowElevation = 8.dp,
                                color = Color.Transparent,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("bottom_quick_add_button")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            androidx.compose.ui.graphics.Brush.linearGradient(
                                                MidnightHeroGradient
                                            )
                                        )
                                        .border(1.5.dp, Color.White.copy(alpha = 0.30f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Add,
                                        contentDescription = "Add Expense or Income",
                                        tint = Color.White,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }

                        BottomNavTabSlot(
                            label = "Accounts",
                            icon = if (selectedTab == 4) Icons.Filled.AccountBalance else Icons.Outlined.AccountBalance,
                            contentDescription = "Accounts, Cards & P2P",
                            selected = selectedTab == 4 && !overlayObscuresMainContent,
                            modifier = Modifier
                                .weight(1.1f)
                                .testTag("nav_accounts_tab"),
                            onClick = { navigateToTab(4) }
                        )

                        BottomNavTabSlot(
                            label = "Analytics",
                            icon = if (selectedTab == 2) Icons.Filled.BarChart else Icons.Outlined.BarChart,
                            contentDescription = "Analytics",
                            selected = selectedTab == 2 && !overlayObscuresMainContent,
                            modifier = Modifier
                                .weight(1.08f)
                                .testTag("nav_analytics_tab"),
                            onClick = { navigateToTab(2) }
                        )

                        BottomNavTabSlot(
                            label = "Bills",
                            icon = if (selectedTab == 3 && !showProfileScreen) Icons.Filled.ReceiptLong else Icons.Outlined.ReceiptLong,
                            contentDescription = "Bills & Recharges",
                            selected = selectedTab == 3 && !overlayObscuresMainContent && !showProfileScreen,
                            modifier = Modifier
                                .weight(0.9f)
                                .testTag("nav_services_tab"),
                            onClick = { navigateToTab(3) }
                        )
                    }
                }
            }
        },

    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = if (isFullBleedHeroVisible) 0.dp else padding.calculateTopPadding(),
                    bottom = padding.calculateBottomPadding()
                )
                .background(IndBackground)
        ) {
            if (showProfileScreen) {
                UserProfileScreen(
                    viewModel = viewModel,
                    onBack = { showProfileScreen = false },
                    showShellHeader = true
                )
            } else if (showPendingTransactions) {
                PendingTransactionsScreen(
                    viewModel = viewModel,
                    onBack = { showPendingTransactions = false },
                    onOpenLoan = { loanId, cloudId, notificationId ->
                        viewModel.markLoanNotificationRead(notificationId)
                        focusLoanId = loanId
                        focusLoanCloudId = cloudId
                        showPendingTransactions = false
                        selectedTab = 1
                    }
                )
            } else {
                Crossfade(
                    targetState = selectedTab,
                    label = "MainScreenNavigation"
                ) { tab ->
                    when (tab) {
                        0 -> {
                            if (showAnalytics) {
                                AnalyticsScreen(
                                    viewModel = viewModel,
                                    onBackToDashboard = { showAnalytics = false },
                                    onOpenInstrumentTransaction = { txItem -> openInstrumentTransaction(txItem) }
                                )
                            } else {
                                DashboardScreen(
                                    viewModel = viewModel,
                                    onOpenAnalytics = { showAnalytics = true },
                                    onOpenPending = {
                                        showAnalytics = false
                                        showPendingTransactions = true
                                    },
                                    onOpenAddEntry = { entryType -> openCommonEntry(entryType) },
                                    onOpenEditExpense = { debit -> openEditExpense(debit) },
                                    onOpenEditIncome = { income -> openEditIncome(income) },
                                    unreadAlertsCount = pendingAlertsCount + unreadNotificationCount,
                                    needsAutoTrackPermission = !isAutoExpenseTrackingReady,
                                    autoTrackMissingStepLabel = NotificationPermissionsHelper.missingStepLabel(context),
                                    onEnableAutoTrack = { beginAutoTrackPermissionFlow() },
                                    onOpenProfile = {
                                        dismissFullScreenOverlays()
                                        showProfileScreen = true
                                    },
                                    onOpenNotifications = {
                                        if (!isAutoExpenseTrackingReady) {
                                            beginAutoTrackPermissionFlow()
                                        } else {
                                            showAnalytics = false
                                            showPendingTransactions = true
                                        }
                                    }
                                )
                            }
                        }
                    1 -> LentBorrowedScreen(
                        viewModel = viewModel,
                        onBack = { selectedTab = 0 },
                        focusLoanId = focusLoanId,
                        focusLoanCloudId = focusLoanCloudId,
                        onFocusConsumed = {
                            focusLoanId = null
                            focusLoanCloudId = null
                        }
                    )
                    2 -> AnalyticsScreen(
                        viewModel = viewModel,
                        onBackToDashboard = { selectedTab = 0 },
                        onOpenInstrumentTransaction = { txItem -> openInstrumentTransaction(txItem) }
                    )
                    3 -> ServicesHubScreen(
                        finMoneyViewModel = viewModel,
                        onBack = { selectedTab = 0 }
                    )
                    4 -> AccountsScreen(
                        viewModel = viewModel,
                        onBackToDashboard = { selectedTab = 0 },
                        onOpenTransaction = { txItem -> openInstrumentTransaction(txItem) }
                    )
                }
            }
        }
        }
    }

    if (showCommonEntryScreen) {
        val accountsOverviewForEntry by viewModel.allKnownInstrumentsOverview.collectAsStateWithLifecycle()
        val initialLinkedBankTx = remember(bankTransactions, commonEntryEditingDebit, commonEntryEditingIncome) {
            when {
                commonEntryEditingDebit != null -> {
                    val d = commonEntryEditingDebit!!
                    val tok = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.extractBankTxToken(d.notes)
                    bankTransactions.firstOrNull { tx ->
                        (tok != null && (tx.id.toString().equals(tok, true) || tx.cloudId.equals(tok, true))) ||
                            tx.matchedDebitId == d.id
                    }
                }
                commonEntryEditingIncome != null -> {
                    val inc = commonEntryEditingIncome!!
                    val tok = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.extractBankTxToken(inc.id)
                    if (tok != null) {
                        bankTransactions.firstOrNull { tx ->
                            tx.id.toString().equals(tok, true) || tx.cloudId.equals(tok, true)
                        }
                    } else null
                }
                else -> null
            }
        }
        CommonEntryScreen(
            currencySymbol = currencySymbol,
            month = currentMonth,
            year = currentYear,
            initialEntryType = commonEntryInitialType,
            customCategories = customCategories,
            customExpenseTags = customExpenseTags,
            allHistoricalDebits = allDebits,
            learnedRules = learnedRules,
            pendingCustomCategoryName = pendingCustomCategoryName,
            onPendingCustomCategoryApplied = {
                pendingCustomCategoryName = null
            },
            onOpenAddCustomCategory = {
                showAddCustomCategoryDialog = true
            },
            onSaveCustomExpenseTag = { name, icon, color ->
                viewModel.addCustomExpenseTag(name, icon, color)
            },
            onSaveExpense = { debitItem ->
                val prev = commonEntryEditingDebit
                if (prev != null && prev.id > 0L) {
                    viewModel.updateDebit(debitItem)
                    val newTag = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.parseInstrumentTag(debitItem.notes)
                    val oldTag = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.parseInstrumentTag(prev.notes)
                    if (newTag != null && newTag != oldTag) {
                        viewModel.reassignDebitInstrument(debitItem, newTag.type, newTag.name, newTag.last4)
                    }
                } else {
                    viewModel.insertDebits(listOf(debitItem))
                }
            },
            onSaveIncome = { payload ->
                viewModel.addIncomeCredit(
                    title = payload.title,
                    amount = payload.amount,
                    category = payload.category,
                    dateString = payload.dateString,
                    month = payload.month,
                    year = payload.year,
                    isRecurring = payload.isRecurring,
                    isReceived = payload.isReceived,
                    instrumentTag = payload.instrumentTag
                )
            },
            editingDebit = commonEntryEditingDebit,
            editingIncome = commonEntryEditingIncome,
            accountsOverview = accountsOverviewForEntry,
            initialLinkedBankTx = initialLinkedBankTx,
            onUpdateIncome = { id, payload ->
                val targetMonth = commonEntryEditingIncome?.sourceMonth?.takeIf { it > 0 } ?: currentMonth
                val targetYear = commonEntryEditingIncome?.sourceYear?.takeIf { it > 0 } ?: currentYear
                viewModel.updateIncomeSource(
                    id = id,
                    newTitle = payload.title,
                    newAmount = payload.amount,
                    newCategory = payload.category,
                    dateString = payload.dateString,
                    month = targetMonth,
                    year = targetYear,
                    isRecurring = payload.isRecurring,
                    isReceived = payload.isReceived,
                    instrumentTag = payload.instrumentTag
                )
            },
            onDeleteExpense = { item ->
                viewModel.deleteDebit(item)
            },
            onDeleteIncome = { src ->
                val targetMonth = src.sourceMonth.takeIf { it > 0 } ?: currentMonth
                val targetYear = src.sourceYear.takeIf { it > 0 } ?: currentYear
                viewModel.deleteIncomeSource(src.id, targetMonth, targetYear)
            },
            onClose = {
                showCommonEntryScreen = false
                commonEntryEditingDebit = null
                commonEntryEditingIncome = null
            }
        )
    }
    }
    }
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

    if (showAutoTrackPermissionDialog) {
        NotificationAccessRequestDialog(
            onDismiss = {
                showAutoTrackPermissionDialog = false
                viewModel.checkNotificationAccess(context)
            },
            onGrantClicked = {
                showAutoTrackPermissionDialog = false
            }
        )
    }
}

@Composable
private fun BottomNavTabSlot(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(if (selected) IndBlueLight else Color.Transparent)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (selected) IndNavyHeader else IndTextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 9.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) IndNavyHeader else IndTextSecondary,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            softWrap = false
        )
    }
}

