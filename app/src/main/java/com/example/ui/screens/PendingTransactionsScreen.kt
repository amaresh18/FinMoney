package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.bank.MerchantEnrichmentEngine
import com.example.data.model.AppNotification
import com.example.data.model.BankTransactionRecord
import com.example.service.BankNotificationListenerService
import com.example.service.BankSyncManager
import com.example.service.EntryAuditResult
import com.example.service.EntryIntegrityEngine
import com.example.ui.FinMoneyViewModel
import com.example.ui.components.AutoSizeAmountText
import com.example.ui.components.BrandLogoView
import com.example.ui.components.IndCard
import com.example.ui.components.NotificationAccessRequestDialog
import com.example.ui.components.SleekTransactionCardShell
import com.example.ui.components.SleekTransactionStatusPill
import com.example.ui.components.SleekTxStatusTone
import com.example.ui.components.SleekTxTokens
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PendingTransactionsScreen(
    viewModel: FinMoneyViewModel,
    onBack: () -> Unit,
    onOpenLoan: (loanId: Long, cloudId: String, notificationId: Long) -> Unit = { _, _, _ -> }
) {
    BackHandler { onBack() }

    val currencySymbol by viewModel.currencySymbol.collectAsStateWithLifecycle()
    val pendingTransactions by viewModel.pendingBankTransactions.collectAsStateWithLifecycle()
    val allTransactions by viewModel.bankTransactions.collectAsStateWithLifecycle()
    val notifications by viewModel.notifications.collectAsStateWithLifecycle()
    val unreadNotifications = remember(notifications) {
        notifications.filter { !it.isRead }
    }
    val loanActions = remember(unreadNotifications) {
        unreadNotifications.filter { it.type == "LOAN_ACTION" }
    }
    val otherUnreadNotifications = remember(unreadNotifications) {
        unreadNotifications.filter { it.type != "LOAN_ACTION" }
    }

    val context = LocalContext.current
    val isListenerConnected by BankSyncManager.isListenerConnected.collectAsStateWithLifecycle()
    val learnedRules by viewModel.learnedRules.collectAsStateWithLifecycle()
    val aiDuplicateMap by viewModel.aiDuplicateAuditMap.collectAsStateWithLifecycle()
    var isPermissionGranted by remember { mutableStateOf(BankSyncManager.isNotificationAccessGranted(context)) }
    var showPermissionDialog by remember { mutableStateOf(false) }
    var showAuditLogsDialog by remember { mutableStateOf(false) }
    var showLearnedRulesDialog by remember { mutableStateOf(false) }
    var reassignTxTarget by remember { mutableStateOf<Pair<BankTransactionRecord, com.example.ui.analytics.ResolvedTransactionInstrument>?>(null) }
    val accountsOverviewForPicker by viewModel.allKnownInstrumentsOverview.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableStateOf("PENDING") } // PENDING, DUPLICATES, INCORRECT
    var selectedInstrumentFilter by remember { mutableStateOf<com.example.ui.analytics.TransactionInstrumentType?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    val dateFormatter = remember { SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()) }

    // Automated deep audit for duplicate and incorrect entries (rule-based + foreground Gemini Nano)
    val unconfirmedTransactions = remember(allTransactions) {
        allTransactions.filter { !it.isConfirmed }
    }
    val auditMap = remember(unconfirmedTransactions, aiDuplicateMap) {
        val base = EntryIntegrityEngine.auditPendingTransactions(unconfirmedTransactions).toMutableMap()
        aiDuplicateMap.forEach { (id, aiAudit) ->
            val current = base[id]
            if (aiAudit.isDuplicate && current?.isDuplicate != true) {
                base[id] = (current ?: EntryAuditResult()).copy(
                    isDuplicate = true,
                    duplicateConfidence = aiAudit.duplicateConfidence,
                    duplicateReason = aiAudit.duplicateReason,
                    matchedTxId = aiAudit.matchedTxId
                )
            }
        }
        base
    }

    val duplicateList = remember(unconfirmedTransactions, auditMap) {
        unconfirmedTransactions.filter { tx ->
            tx.isDuplicate || auditMap[tx.id]?.isDuplicate == true
        }
    }

    val incorrectList = remember(unconfirmedTransactions, auditMap) {
        unconfirmedTransactions.filter { tx ->
            !duplicateList.contains(tx) && (tx.isIncorrect || auditMap[tx.id]?.isIncorrect == true)
        }
    }

    val standardPendingList = remember(unconfirmedTransactions, duplicateList, incorrectList) {
        unconfirmedTransactions.filter { tx ->
            !duplicateList.contains(tx) && !incorrectList.contains(tx)
        }
    }

    val activeTabList = remember(standardPendingList, duplicateList, incorrectList, selectedTab) {
        when (selectedTab) {
            "DUPLICATES" -> duplicateList
            "INCORRECT" -> incorrectList
            else -> standardPendingList
        }
    }

    val txInstrumentMap = remember(unconfirmedTransactions) {
        unconfirmedTransactions.associate { tx ->
            tx.id to com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.resolveInstrumentForBankTx(tx)
        }
    }

    val instrumentCounts = remember(activeTabList, txInstrumentMap) {
        activeTabList
            .mapNotNull { txInstrumentMap[it.id]?.type }
            .groupingBy { it }
            .eachCount()
    }

    val filteredList = remember(activeTabList, selectedInstrumentFilter, txInstrumentMap, searchQuery) {
        activeTabList.filter { tx ->
            val matchesInstrument = selectedInstrumentFilter == null || txInstrumentMap[tx.id]?.type == selectedInstrumentFilter
            val matchesSearch = searchQuery.isBlank() ||
                tx.bankName.contains(searchQuery, ignoreCase = true) ||
                tx.merchant.contains(searchQuery, ignoreCase = true) ||
                tx.originalText.contains(searchQuery, ignoreCase = true) ||
                tx.amount.toString().contains(searchQuery)
            matchesInstrument && matchesSearch
        }
    }

    val duplicateCount = duplicateList.size
    val incorrectCount = incorrectList.size

    Scaffold(
        containerColor = AppTheme.colors.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Pending Transactions",
                            style = AppTheme.typography.titleLarge,
                            color = AppTheme.colors.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Review, approve or reject extracted alerts",
                            style = AppTheme.typography.caption,
                            color = AppTheme.colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("pending_tx_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = AppTheme.colors.secondary
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showLearnedRulesDialog = true },
                        modifier = Modifier.testTag("open_learned_rules_action_button")
                    ) {
                        BadgedBox(
                            badge = {
                                if (learnedRules.isNotEmpty()) {
                                    Badge(
                                        containerColor = AppTheme.colors.primary,
                                        contentColor = Color.White
                                    ) {
                                        Text(learnedRules.size.toString())
                                    }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Psychology,
                                contentDescription = "Self-Learning Memory Rules",
                                tint = AppTheme.colors.primary
                            )
                        }
                    }
                    IconButton(
                        onClick = { showAuditLogsDialog = true },
                        modifier = Modifier.testTag("open_audit_logs_action_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.HistoryEdu,
                            contentDescription = "AI Studio Action Logs",
                            tint = AppTheme.colors.primary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AppTheme.colors.surface)
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
        Column(
            modifier = Modifier
                .widthIn(max = 840.dp)
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = AppTheme.dimensions.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(AppTheme.dimensions.medium)
        ) {
            Spacer(modifier = Modifier.height(AppTheme.dimensions.extraSmall))

            if (unreadNotifications.isNotEmpty() || pendingTransactions.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (pendingTransactions.isNotEmpty()) {
                        Button(
                            onClick = { viewModel.approveAllPendingTransactions() },
                            colors = ButtonDefaults.buttonColors(containerColor = AppTheme.colors.primary),
                            contentPadding = PaddingValues(horizontal = AppTheme.dimensions.paddingMedium, vertical = AppTheme.dimensions.paddingSmall),
                            shape = RoundedCornerShape(AppTheme.dimensions.chipCornerRadius),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("approve_all_pending_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DoneAll,
                                contentDescription = null,
                                modifier = Modifier.size(AppTheme.dimensions.iconSmall),
                                tint = Color.White
                            )
                            Spacer(modifier = Modifier.width(AppTheme.dimensions.extraSmall))
                            Text(
                                text = "Approve All (${pendingTransactions.size})",
                                style = AppTheme.typography.labelSmall,
                                color = Color.White,
                                maxLines = 1
                            )
                        }

                        OutlinedButton(
                            onClick = { viewModel.batchRefineWithGemini() },
                            shape = RoundedCornerShape(AppTheme.dimensions.chipCornerRadius),
                            contentPadding = PaddingValues(horizontal = AppTheme.dimensions.paddingMedium, vertical = AppTheme.dimensions.paddingSmall),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("gemini_refine_all_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = "Refine all with Gemini AI",
                                modifier = Modifier.size(AppTheme.dimensions.iconSmall),
                                tint = AppTheme.colors.primary
                            )
                            Spacer(modifier = Modifier.width(AppTheme.dimensions.extraSmall))
                            Text(
                                text = "Refine All",
                                style = AppTheme.typography.labelSmall,
                                color = AppTheme.colors.primary,
                                maxLines = 1
                            )
                        }
                    }

                    if (unreadNotifications.isNotEmpty()) {
                        TextButton(
                            onClick = { viewModel.markAllNotificationsRead() },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("mark_all_notifications_read_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DoneAll,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = AppTheme.colors.primary
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Mark all read",
                                style = AppTheme.typography.labelSmall,
                                color = AppTheme.colors.primary,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (otherUnreadNotifications.isNotEmpty()) {
                Text(
                    "Notifications",
                    fontWeight = FontWeight.Bold,
                    color = IndNavyHeader,
                    fontSize = 14.sp
                )
                otherUnreadNotifications.forEach { note ->
                    AppNotificationCard(
                        notification = note,
                        dateFormatted = dateFormatter.format(Date(note.timestamp)),
                        onOpen = {
                            viewModel.markNotificationRead(note.id)
                        }
                    )
                }
            }

            if (loanActions.isNotEmpty()) {
                Text(
                    "Lent & borrowed actions",
                    fontWeight = FontWeight.Bold,
                    color = IndNavyHeader,
                    fontSize = 14.sp
                )
                loanActions.forEach { note ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.markNotificationRead(note.id)
                                onOpenLoan(note.relatedLoanId ?: 0L, "", note.id)
                            },
                        colors = CardDefaults.cardColors(containerColor = IndBlueLight),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(note.title, fontWeight = FontWeight.Bold, color = IndBlue, fontSize = 14.sp)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(note.message, fontSize = 12.sp, color = IndTextSecondary, maxLines = 3)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Open record", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = IndBlue)
                        }
                    }
                }
            }

            // Listener Connection & Self-Healing Status Banner
            if (!isPermissionGranted) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF3C7)),
                    shape = RoundedCornerShape(AppTheme.dimensions.cardCornerRadius),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showPermissionDialog = true }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = Color(0xFFB45309))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Notification Listener Inactive", fontWeight = FontWeight.Bold, color = Color(0xFFB45309), fontSize = 13.sp)
                            Text("Grant notification access to auto-capture bank transactions.", color = Color(0xFF92400E), fontSize = 11.sp)
                        }
                        TextButton(onClick = { showPermissionDialog = true }) {
                            Text("Enable", fontWeight = FontWeight.Bold, color = Color(0xFFB45309))
                        }
                    }
                }
            } else if (!isListenerConnected) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFE0F2FE)),
                    shape = RoundedCornerShape(AppTheme.dimensions.cardCornerRadius),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.Sync, contentDescription = null, tint = Color(0xFF0369A1))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Listener Reconnecting", fontWeight = FontWeight.Bold, color = Color(0xFF0369A1), fontSize = 13.sp)
                            Text("Self-healing background sync active. Tap to refresh.", color = Color(0xFF0284C7), fontSize = 11.sp)
                        }
                        TextButton(onClick = { BankNotificationListenerService.requestRebindService(context) }) {
                            Text("Rebind", fontWeight = FontWeight.Bold, color = Color(0xFF0369A1))
                        }
                    }
                }
            }

            // Search Bar & Filter Tabs
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search merchant, bank, amount...", style = AppTheme.typography.bodyMedium) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AppTheme.colors.textMuted) },
                singleLine = true,
                shape = RoundedCornerShape(AppTheme.dimensions.cardCornerRadius),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AppTheme.colors.primary,
                    unfocusedBorderColor = AppTheme.colors.border,
                    focusedContainerColor = AppTheme.colors.surface,
                    unfocusedContainerColor = AppTheme.colors.surface
                ),
                modifier = Modifier.fillMaxWidth()
            )

            // Tabs Row with Horizontal Scroll
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(AppTheme.dimensions.small),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = selectedTab == "PENDING",
                    onClick = { selectedTab = "PENDING" },
                    label = { Text("Pending (${standardPendingList.size})", style = AppTheme.typography.labelMedium) },
                    leadingIcon = { Icon(Icons.Outlined.HourglassEmpty, contentDescription = null, modifier = Modifier.size(AppTheme.dimensions.iconSmall)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AppTheme.colors.primaryLight,
                        selectedLabelColor = AppTheme.colors.primary
                    )
                )

                FilterChip(
                    selected = selectedTab == "DUPLICATES",
                    onClick = { selectedTab = "DUPLICATES" },
                    label = { Text("Duplicates ($duplicateCount)", style = AppTheme.typography.labelMedium) },
                    leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(AppTheme.dimensions.iconSmall)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color(0xFFFEF3C7),
                        selectedLabelColor = Color(0xFFB45309)
                    )
                )

                FilterChip(
                    selected = selectedTab == "INCORRECT",
                    onClick = { selectedTab = "INCORRECT" },
                    label = { Text("Incorrect ($incorrectCount)", style = AppTheme.typography.labelMedium) },
                    leadingIcon = { Icon(Icons.Outlined.ErrorOutline, contentDescription = null, modifier = Modifier.size(AppTheme.dimensions.iconSmall)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color(0xFFFFE4E6),
                        selectedLabelColor = AppTheme.colors.error
                    )
                )
            }

            com.example.ui.analytics.InstrumentTypeFilterRow(
                selectedType = selectedInstrumentFilter,
                counts = instrumentCounts,
                onSelectType = { selectedInstrumentFilter = it },
                testTagPrefix = "pending_filter_instrument"
            )

            if (filteredList.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    IndCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(AppTheme.dimensions.huge),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(AppTheme.dimensions.medium)
                        ) {
                            Icon(
                                imageVector = when (selectedTab) {
                                    "DUPLICATES" -> Icons.Outlined.CheckCircle
                                    "INCORRECT" -> Icons.Outlined.Verified
                                    else -> Icons.Outlined.Inbox
                                },
                                contentDescription = null,
                                tint = AppTheme.colors.accent,
                                modifier = Modifier.size(56.dp)
                            )
                            Text(
                                text = when (selectedTab) {
                                    "DUPLICATES" -> "No duplicate transactions detected"
                                    "INCORRECT" -> "No incorrect entries detected"
                                    else -> "All caught up! No pending transactions"
                                },
                                style = AppTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = AppTheme.colors.textPrimary,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = when {
                                    selectedInstrumentFilter != null -> "No ${com.example.ui.analytics.instrumentFilterLabel(selectedInstrumentFilter!!)} alerts match this filter."
                                    selectedTab == "DUPLICATES" -> "Identical reference numbers, rapid broadcast alerts, and repeated transactions are automatically caught and flagged here."
                                    selectedTab == "INCORRECT" -> "Transactions with inverted debit/credit types, OTP false positives, delivery updates, or corrupted amounts are automatically isolated here."
                                    else -> "Extracted financial notifications and SMS alerts requiring your approval will appear here before being permanently added to your financial ledger."
                                },
                                style = AppTheme.typography.bodySmall,
                                color = AppTheme.colors.textSecondary,
                                textAlign = TextAlign.Center
                            )
                            if (selectedInstrumentFilter != null) {
                                TextButton(onClick = { selectedInstrumentFilter = null }) {
                                    Text("Show All Types", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(AppTheme.dimensions.medium),
                    contentPadding = PaddingValues(bottom = AppTheme.dimensions.huge)
                ) {
                    items(filteredList, key = { it.id }) { tx ->
                        PendingTransactionCard(
                            transaction = tx,
                            currencySymbol = currencySymbol,
                            dateFormatted = dateFormatter.format(Date(tx.timestamp)),
                            auditResult = auditMap[tx.id],
                            onApprove = { category ->
                                val isCardDuplicate = tx.isDuplicate || auditMap[tx.id]?.isDuplicate == true
                                val effectiveTx = if (category != null && category != tx.category) {
                                    viewModel.updatePendingTransactionCategory(tx, category, tx.merchant)
                                    tx.copy(category = category)
                                } else {
                                    tx
                                }
                                viewModel.checkAndPromptDuePaymentMatch(effectiveTx, allowDuplicateOverride = isCardDuplicate)
                            },
                            onReject = { viewModel.rejectPendingTransaction(tx.id) },
                            onRefineWithGemini = { viewModel.reclassifyTransactionWithGemini(tx.id) },
                            onUpdateCategoryAndMerchant = { newCat, newMerchant ->
                                viewModel.updatePendingTransactionCategory(tx, newCat, newMerchant)
                            },
                            onChangeInstrument = { inst ->
                                reassignTxTarget = tx to inst
                            }
                        )
                    }
                }
            }
        }
        }
    }

    if (showPermissionDialog) {
        NotificationAccessRequestDialog(
            onDismiss = {
                showPermissionDialog = false
                isPermissionGranted = BankSyncManager.isNotificationAccessGranted(context)
            },
            onGrantClicked = {
                showPermissionDialog = false
                isPermissionGranted = BankSyncManager.isNotificationAccessGranted(context)
            }
        )
    }

    if (showAuditLogsDialog) {
        com.example.ui.components.ActionAuditLogsDialog(
            viewModel = viewModel,
            onDismiss = { showAuditLogsDialog = false }
        )
    }

    if (showLearnedRulesDialog) {
        com.example.ui.components.LearnedRulesDialog(
            viewModel = viewModel,
            onDismiss = { showLearnedRulesDialog = false }
        )
    }

    reassignTxTarget?.let { (tx, inst) ->
        com.example.ui.analytics.ReassignInstrumentDialog(
            txTitle = tx.merchant.ifBlank { tx.bankName },
            txAmountText = "$currencySymbol${"%,.0f".format(tx.amount)}",
            isCredit = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.isCreditBankTransaction(tx),
            initialInstrument = inst,
            overview = accountsOverviewForPicker,
            onConfirm = { type, name, last4 ->
                viewModel.reassignBankTransactionInstrument(tx, type, name, last4)
                reassignTxTarget = null
            },
            onRemoveLink = if (inst.isExplicitOverride) {
                {
                    viewModel.clearBankTransactionInstrumentLink(tx)
                    reassignTxTarget = null
                }
            } else null,
            onRemoveInstrumentEntity = { type, name, last4 ->
                viewModel.removeInstrumentEntity(type, name, last4)
            },
            onDismiss = { reassignTxTarget = null }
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
private fun AppNotificationCard(
    notification: AppNotification,
    dateFormatted: String,
    onOpen: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
        colors = CardDefaults.cardColors(containerColor = IndSurface),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, IndBorderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(IndBlue)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = notification.title.ifBlank { "Notification" },
                    fontWeight = FontWeight.Bold,
                    color = IndNavyHeader,
                    fontSize = 14.sp
                )
                if (notification.message.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = notification.message,
                        fontSize = 12.sp,
                        color = IndTextSecondary,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = dateFormatted,
                    fontSize = 11.sp,
                    color = IndTextMuted
                )
            }
            Icon(
                imageVector = Icons.Outlined.MarkEmailRead,
                contentDescription = "Mark read",
                tint = IndBlue,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PendingTransactionCard(
    transaction: BankTransactionRecord,
    currencySymbol: String,
    dateFormatted: String,
    auditResult: EntryAuditResult? = null,
    onApprove: (selectedCategory: String?) -> Unit,
    onReject: () -> Unit,
    onRefineWithGemini: () -> Unit = {},
    onUpdateCategoryAndMerchant: (newCategory: String, newMerchant: String) -> Unit = { _, _ -> },
    onChangeInstrument: ((com.example.ui.analytics.ResolvedTransactionInstrument) -> Unit)? = null
) {
    val isDup = transaction.isDuplicate || auditResult?.isDuplicate == true
    val dupReason = if (!transaction.duplicateReason.isNullOrBlank()) transaction.duplicateReason!! else (auditResult?.duplicateReason ?: "Potential duplicate transaction detected.")

    val isInc = transaction.isIncorrect || auditResult?.isIncorrect == true
    val incReason = if (!transaction.incorrectReason.isNullOrBlank()) transaction.incorrectReason!! else (auditResult?.incorrectReason ?: "Potential parsing anomaly or non-financial alert.")

    val isCredit = remember(transaction.type, transaction.category, transaction.classification, transaction.originalText) {
        com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.isCreditBankTransaction(transaction)
    }
    val validIncomeCategoryKeys = remember {
        setOf(
            "SELF_TRANSFER", "PEER_TRANSFER", "SALARY", "RENT", "FREELANCE",
            "INVESTMENT", "INTEREST", "REFUND", "CASHBACK", "BONUS", "SAVING", "GENERAL"
        )
    }
    var selectedCategory by remember(transaction.id, transaction.category, isCredit) {
        val resolved = com.example.data.model.CategoryFallbackResolver.resolveCategoryKey(transaction.category)
        val sanitized = if (isCredit && resolved !in validIncomeCategoryKeys) "GENERAL" else resolved
        mutableStateOf(sanitized)
    }
    val isSelfTransfer = com.example.data.model.CategoryFallbackResolver.isSelfTransferCategory(selectedCategory)
    val isPeerTransfer = com.example.data.model.CategoryFallbackResolver.isPeerTransferCategory(selectedCategory)
    var showCategoryMenu by remember { mutableStateOf(false) }
    var showEditDetailsDialog by remember { mutableStateOf(false) }
    var editedMerchantName by remember(transaction.merchant) { mutableStateOf(transaction.merchant) }

    val categories = remember(isCredit) {
        if (isCredit) {
            listOf(
                "SELF_TRANSFER" to "Self Transfer (Net ₹0)",
                "PEER_TRANSFER" to "Peer Transfer (P2P)",
                "SALARY" to "Salary",
                "RENT" to "Rental Income",
                "FREELANCE" to "Freelance / Consulting",
                "INVESTMENT" to "Investment / Dividend",
                "INTEREST" to "Interest",
                "REFUND" to "Refund",
                "CASHBACK" to "Cashback / Reward",
                "BONUS" to "Bonus",
                "SAVING" to "Saving / Maturity",
                "GENERAL" to "General Income"
            )
        } else {
            listOf(
                "SELF_TRANSFER" to "Self Transfer (Net ₹0)",
                "PEER_TRANSFER" to "Peer Transfer (P2P)",
                "OUTSIDE_FOOD" to "Dining & Food",
                "GROCERIES" to "Groceries",
                "SHOPPING" to "Shopping",
                "FUEL" to "Fuel & Commute",
                "TRAVEL" to "Travel",
                "RECHARGE" to "Recharge & Utilities",
                "ELECTRICITY" to "Electricity & Bills",
                "INTERNET" to "Internet & WiFi",
                "OTT" to "OTT Subscriptions",
                "INSURANCE" to "Insurance",
                "PHARMACY" to "Medicines",
                "HOSPITAL" to "Hospital & Health",
                "EMI" to "Loan / EMI",
                "CHIT" to "Chit Payments",
                "RENT" to "Rent & Housing",
                "INVESTMENT" to "Investment / SIP",
                "SAVING" to "Saving / RD",
                "DONATION" to "Donation & Charity",
                "GENERAL" to "General Expense"
            )
        }
    }

    val enrichedMerchant = remember(transaction.merchant, transaction.bankName, transaction.originalText) {
        MerchantEnrichmentEngine.enrich(
            rawMerchant = transaction.merchant.ifBlank { transaction.bankName },
            rawText = transaction.originalText,
            senderOrTitle = transaction.bankName
        )
    }

    SleekTransactionCardShell(
        modifier = Modifier.testTag("pending_tx_card_${transaction.id}"),
        backgroundColor = when {
            isDup -> Color(0xFFFFFBEB)
            isInc -> Color(0xFFFFF1F2)
            else -> SleekTxTokens.CardBackground
        },
        borderColor = when {
            isDup -> Color(0xFFF59E0B)
            isInc -> AppTheme.colors.error
            else -> SleekTxTokens.CardBorder
        },
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header Row: Circular Brand Disc, Title & Subtitle, Amount + Status Dot Pill
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val maxAmountWidth = (maxWidth * 0.42f).coerceAtLeast(88.dp)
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
                        BrandLogoView(
                            name = if (transaction.merchant.isNotBlank()) transaction.merchant else transaction.bankName,
                            badgeSize = 44.dp,
                            shape = CircleShape,
                            fallbackCategory = selectedCategory
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (transaction.merchant.isNotBlank()) transaction.merchant else transaction.bankName,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = SleekTxTokens.TitleInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (enrichedMerchant.isVerifiedBrand) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Verified Merchant",
                                        tint = SleekTxTokens.SuccessDot,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                            Text(
                                text = "${enrichedMerchant.subtitle} • ${transaction.bankName}${if (transaction.accountNumberLast4.isNotBlank()) " (••${transaction.accountNumberLast4})" else ""} • $dateFormatted",
                                fontSize = 11.5.sp,
                                color = SleekTxTokens.SubtitleSlate,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.widthIn(max = maxAmountWidth)
                    ) {
                        AutoSizeAmountText(
                            text = "${if (isCredit) "+" else "-"}$currencySymbol${"%,.2f".format(transaction.amount)}",
                            color = if (isCredit) SleekTxTokens.IncomeAmountEmerald else SleekTxTokens.ExpenseAmountInk,
                            baseFontSize = 15.sp,
                            minFontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        SleekTransactionStatusPill(
                            label = when {
                                isDup -> "DUPLICATE"
                                isInc -> "REVIEW"
                                isCredit -> "INCOME"
                                else -> "PENDING"
                            },
                            tone = when {
                                isDup -> SleekTxStatusTone.PENDING
                                isInc -> SleekTxStatusTone.FAILED
                                isCredit -> SleekTxStatusTone.SUCCESS
                                else -> SleekTxStatusTone.PENDING
                            }
                        )
                    }
                }
            }

            // Merchant / Category / Ref Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (transaction.merchant.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(AppTheme.dimensions.extraSmall + 2.dp),
                        color = Color(enrichedMerchant.brandColorHex).copy(alpha = 0.12f)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = AppTheme.dimensions.paddingSmall, vertical = AppTheme.dimensions.extraSmall - 1.dp),
                            horizontalArrangement = Arrangement.spacedBy(AppTheme.dimensions.extraSmall)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(Color(enrichedMerchant.brandColorHex))
                            )
                            Text(
                                text = enrichedMerchant.cleanName,
                                style = AppTheme.typography.labelSmall,
                                color = Color(enrichedMerchant.brandColorHex)
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppTheme.dimensions.extraSmall)
                ) {
                    IconButton(
                        onClick = onRefineWithGemini,
                        modifier = Modifier
                            .testTag("gemini_refine_btn_${transaction.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = "Refine with Gemini AI",
                            tint = AppTheme.colors.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    // Category selector pill
                    Box {
                        val (selectedCatIcon, _, selectedCatTint) = com.example.ui.components.getCategoryStyling(selectedCategory)
                        Surface(
                            shape = RoundedCornerShape(AppTheme.dimensions.extraSmall + 2.dp),
                            color = AppTheme.colors.cardSecondary,
                            modifier = Modifier.clickable { showCategoryMenu = true }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = AppTheme.dimensions.paddingSmall, vertical = AppTheme.dimensions.extraSmall - 1.dp),
                                horizontalArrangement = Arrangement.spacedBy(AppTheme.dimensions.extraSmall)
                            ) {
                                Icon(
                                    imageVector = selectedCatIcon,
                                    contentDescription = null,
                                    tint = selectedCatTint,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Category: ${categories.find { it.first == selectedCategory }?.second ?: selectedCategory}",
                                    style = AppTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = AppTheme.colors.secondary
                                )
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(14.dp), tint = AppTheme.colors.textSecondary)
                            }
                        }

                        DropdownMenu(
                            expanded = showCategoryMenu,
                            onDismissRequest = { showCategoryMenu = false }
                        ) {
                            categories.forEach { (catKey, catLabel) ->
                                val (catIcon, catBg, catTint) = com.example.ui.components.getCategoryStyling(catKey)
                                DropdownMenuItem(
                                    leadingIcon = {
                                        Box(
                                            modifier = Modifier
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .background(catBg),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = catIcon,
                                                contentDescription = null,
                                                tint = catTint,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    },
                                    text = { Text(catLabel, style = AppTheme.typography.bodyMedium) },
                                    onClick = {
                                        selectedCategory = catKey
                                        showCategoryMenu = false
                                        onUpdateCategoryAndMerchant(catKey, transaction.merchant)
                                    }
                                )
                            }
                        }
                    }

                    // Edit details button (merchant name & category)
                    IconButton(
                        onClick = { showEditDetailsDialog = true },
                        modifier = Modifier
                            .testTag("edit_tx_btn_${transaction.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = "Edit merchant & category",
                            tint = AppTheme.colors.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Reference Number
            if (transaction.referenceNumber.isNotBlank()) {
                Text(
                    text = "Ref/UTR: ${transaction.referenceNumber}",
                    style = AppTheme.typography.caption,
                    color = AppTheme.colors.textMuted
                )
            }

            // Matched planned debit banner if present
            if (transaction.matchedDebitId != null) {
                Surface(
                    shape = RoundedCornerShape(AppTheme.dimensions.chipCornerRadius),
                    color = AppTheme.colors.primaryLight,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(AppTheme.dimensions.paddingSmall),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppTheme.dimensions.extraSmall + 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Link,
                            contentDescription = null,
                            tint = AppTheme.colors.primary,
                            modifier = Modifier.size(AppTheme.dimensions.iconSmall)
                        )
                        Text(
                            text = if (isCredit) {
                                "Matches Planned Income: '${transaction.matchedDebitTitle ?: "Planned Income"}'"
                            } else {
                                "Matches Planned Debit: '${transaction.matchedDebitTitle ?: "Planned Expense"}'"
                            },
                            style = AppTheme.typography.labelSmall,
                            color = AppTheme.colors.primary
                        )
                    }
                }
            }

            // Original SMS/Notification Text
            if (transaction.originalText.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(AppTheme.dimensions.chipCornerRadius),
                    color = AppTheme.colors.background,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = transaction.originalText,
                        style = AppTheme.typography.caption,
                        color = AppTheme.colors.textSecondary,
                        modifier = Modifier.padding(AppTheme.dimensions.paddingSmall)
                    )
                }
            }

            // Auto-Identified Duplicate Warning Banner
            if (isDup) {
                Surface(
                    shape = RoundedCornerShape(AppTheme.dimensions.chipCornerRadius),
                    color = Color(0xFFFEF3C7),
                    border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(AppTheme.dimensions.paddingSmall),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppTheme.dimensions.extraSmall + 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = Color(0xFFB45309),
                            modifier = Modifier.size(AppTheme.dimensions.iconSmall)
                        )
                        Text(
                            text = dupReason.ifBlank { "Auto-identified duplicate transaction detected." },
                            style = AppTheme.typography.caption,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFF92400E)
                        )
                    }
                }
            }

            // Auto-Identified Incorrect Entry Warning Banner
            if (isInc) {
                Surface(
                    shape = RoundedCornerShape(AppTheme.dimensions.chipCornerRadius),
                    color = Color(0xFFFFE4E6),
                    border = BorderStroke(1.dp, AppTheme.colors.error.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(AppTheme.dimensions.paddingSmall),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppTheme.dimensions.extraSmall + 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = AppTheme.colors.error,
                            modifier = Modifier.size(AppTheme.dimensions.iconSmall)
                        )
                        Text(
                            text = incReason.ifBlank { "Auto-identified incorrect entry or non-financial alert." },
                            style = AppTheme.typography.caption,
                            fontWeight = FontWeight.Medium,
                            color = AppTheme.colors.error
                        )
                    }
                }
            }

            val resolvedInstrument = remember(transaction) {
                com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.resolveInstrumentForBankTx(transaction)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                com.example.ui.analytics.TransactionInstrumentLogoBadge(
                    instrument = resolvedInstrument,
                    onClick = if (onChangeInstrument != null) {
                        { onChangeInstrument(resolvedInstrument) }
                    } else null,
                    modifier = Modifier.testTag("pending_instrument_badge_${transaction.id}")
                )
            }

            // Transfer Status & One-Tap Reclassification Chips
            if (isSelfTransfer || isPeerTransfer) {
                Surface(
                    shape = RoundedCornerShape(AppTheme.dimensions.chipCornerRadius),
                    color = if (isSelfTransfer) Color(0xFFE0F2FE) else Color(0xFFEDE9FE),
                    border = BorderStroke(
                        0.75.dp,
                        if (isSelfTransfer) Color(0xFF0369A1).copy(alpha = 0.35f) else Color(0xFF6D28D9).copy(alpha = 0.35f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (isSelfTransfer) Icons.Default.SwapHoriz else Icons.Default.People,
                            contentDescription = null,
                            tint = if (isSelfTransfer) Color(0xFF0369A1) else Color(0xFF6D28D9),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (isSelfTransfer) {
                                "Self Transfer · Excluded from monthly spend & income"
                            } else {
                                "Peer Transfer (P2P) · Review or switch to Self Transfer"
                            },
                            style = AppTheme.typography.caption,
                            fontWeight = FontWeight.Medium,
                            color = if (isSelfTransfer) Color(0xFF0369A1) else Color(0xFF6D28D9)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val transferChips = listOf(
                    "SELF_TRANSFER" to "Self Transfer",
                    "PEER_TRANSFER" to "Peer Transfer",
                    "GENERAL" to if (isCredit) "Income" else "Expense"
                )
                transferChips.forEach { (chipKey, chipLabel) ->
                    val isSelected = when (chipKey) {
                        "SELF_TRANSFER" -> isSelfTransfer
                        "PEER_TRANSFER" -> isPeerTransfer
                        else -> !isSelfTransfer && !isPeerTransfer
                    }
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            if (selectedCategory != chipKey && !isSelected) {
                                selectedCategory = chipKey
                                onUpdateCategoryAndMerchant(chipKey, transaction.merchant)
                            }
                        },
                        label = {
                            Text(
                                text = chipLabel,
                                style = AppTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("tx_transfer_chip_${chipKey.lowercase()}_${transaction.id}")
                    )
                }
            }

            // Action Buttons: Approve & Reject
            val approveButtonText = when {
                isDup -> "Approve Anyway"
                isSelfTransfer -> "Save Self Transfer"
                isPeerTransfer -> "Save Peer Transfer"
                isInc -> if (isCredit) "Approve Income" else "Approve Expense"
                isCredit -> "Approve Income"
                transaction.matchedDebitId != null -> "Mark as Paid"
                else -> "Approve Expense"
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = AppTheme.dimensions.extraSmall),
                horizontalArrangement = Arrangement.spacedBy(AppTheme.dimensions.small)
            ) {
                OutlinedButton(
                    onClick = onReject,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AppTheme.colors.error),
                    shape = RoundedCornerShape(AppTheme.dimensions.chipCornerRadius),
                    contentPadding = PaddingValues(horizontal = AppTheme.dimensions.paddingSmall, vertical = AppTheme.dimensions.paddingExtraSmall),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = AppTheme.dimensions.minTouchTarget)
                        .testTag("reject_tx_${transaction.id}")
                ) {
                    Icon(imageVector = Icons.Default.Close, contentDescription = null, modifier = Modifier.size(AppTheme.dimensions.iconSmall))
                    Spacer(modifier = Modifier.width(AppTheme.dimensions.extraSmall))
                    Text(
                        text = if (isDup) "Dismiss Duplicate" else if (isInc) "Reject Incorrect" else "Reject",
                        style = AppTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Button(
                    onClick = { onApprove(selectedCategory) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isDup) Color(0xFFD97706) else if (isInc) AppTheme.colors.primary else AppTheme.colors.accent
                    ),
                    shape = RoundedCornerShape(AppTheme.dimensions.chipCornerRadius),
                    contentPadding = PaddingValues(horizontal = AppTheme.dimensions.paddingSmall, vertical = AppTheme.dimensions.paddingExtraSmall),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = AppTheme.dimensions.minTouchTarget)
                        .testTag("approve_tx_${transaction.id}")
                ) {
                    Icon(imageVector = Icons.Default.Check, contentDescription = null, modifier = Modifier.size(AppTheme.dimensions.iconSmall), tint = Color.White)
                    Spacer(modifier = Modifier.width(AppTheme.dimensions.extraSmall))
                    Text(
                        text = approveButtonText,
                        style = AppTheme.typography.labelSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    if (showEditDetailsDialog) {
        AlertDialog(
            onDismissRequest = { showEditDetailsDialog = false },
            title = {
                Text(
                    text = "Edit Transaction",
                    style = AppTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Customize merchant or category. Updating this will allow applying the change to similar transactions.",
                        style = AppTheme.typography.bodySmall,
                        color = AppTheme.colors.textSecondary
                    )

                    OutlinedTextField(
                        value = editedMerchantName,
                        onValueChange = { editedMerchantName = it },
                        label = { Text("Merchant / Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = "Category:",
                        style = AppTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.colors.textSecondary
                    )

                    Box(modifier = Modifier.fillMaxWidth()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = AppTheme.colors.background,
                            border = androidx.compose.foundation.BorderStroke(1.dp, AppTheme.colors.border),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showCategoryMenu = true }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = categories.find { it.first == selectedCategory }?.second ?: selectedCategory,
                                    style = AppTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showEditDetailsDialog = false
                        onUpdateCategoryAndMerchant(selectedCategory, editedMerchantName)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AppTheme.colors.primary)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditDetailsDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
