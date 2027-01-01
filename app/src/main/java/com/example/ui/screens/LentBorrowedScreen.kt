package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import com.example.data.model.LoanApprovalStatus
import com.example.domain.usecase.LoanLedgerMath
import com.example.domain.usecase.LoanPartyAuth
import com.example.domain.usecase.ValidateLoanLifecycleUseCase
import com.example.data.model.LoanTransaction
import com.example.data.model.LoanType
import com.example.service.LoanAgreementService
import com.example.ui.FinMoneyViewModel
import com.example.ui.components.AutoSizeAmountText
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.collectLatest

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LentBorrowedScreen(
    viewModel: FinMoneyViewModel,
    onBack: () -> Unit = {},
    focusLoanId: Long? = null,
    focusLoanCloudId: String? = null,
    onFocusConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val loans by viewModel.allLoans.collectAsState()
    val ledgerEntries by viewModel.loanLedgerEntries.collectAsState()
    val currencySymbol by viewModel.currencySymbol.collectAsState()
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    var openLoanId by remember { mutableStateOf<Long?>(null) }
    val openLoan = loans.firstOrNull { it.id == openLoanId }
        ?: loans.firstOrNull { !focusLoanCloudId.isNullOrBlank() && it.cloudId == focusLoanCloudId }

    LaunchedEffect(focusLoanId, focusLoanCloudId, loans) {
        val match = loans.firstOrNull { it.id == focusLoanId }
            ?: loans.firstOrNull { !focusLoanCloudId.isNullOrBlank() && it.cloudId == focusLoanCloudId }
        if (match != null) {
            openLoanId = match.id
            onFocusConsumed()
        }
    }

    val myPhone = remember(userProfile) {
        LoanPartyAuth.phone10(userProfile?.phoneNumber ?: "")
    }
    val activeUserId = remember(userProfile) {
        userProfile?.userId?.takeIf { it.isNotBlank() } ?: viewModel.getActiveUserId()
    }

    val isPhoneVerified = userProfile?.isOtpVerified == true && !userProfile?.phoneNumber.isNullOrBlank()
    var showPhoneVerifyDialog by remember { mutableStateOf(false) }

    if (!isPhoneVerified) {
        LentBorrowPhoneVerificationGate(
            onBack = onBack,
            onVerifyClicked = { showPhoneVerifyDialog = true }
        )
        if (showPhoneVerifyDialog) {
            com.example.ui.components.PhoneVerificationDialog(
                initialPhone = userProfile?.phoneNumber.orEmpty(),
                viewModel = viewModel,
                onDismiss = { showPhoneVerifyDialog = false },
                onVerified = {
                    showPhoneVerifyDialog = false
                    viewModel.syncVerificationStatusFromFirebaseAsync()
                }
            )
        }
        return
    }

    if (openLoan != null) {
        LoanLedgerScreen(
            loan = openLoan,
            entries = ledgerEntries.filter { it.loanId == openLoan.id },
            currencySymbol = currencySymbol,
            myPhone = myPhone,
            activeUserId = activeUserId,
            viewModel = viewModel,
            onBack = { openLoanId = null }
        )
        return
    }

    var selectedContactKey by remember { mutableStateOf<String?>(null) }
    val contacts = remember(loans, ledgerEntries) { groupLoanContacts(loans, ledgerEntries) }
    val selectedContact = contacts.firstOrNull { it.key == selectedContactKey }
    val visibleLoans = selectedContact?.loans.orEmpty()

    BackHandler {
        if (selectedContactKey != null) selectedContactKey = null else onBack()
    }

    LaunchedEffect(Unit) {
        viewModel.pullLoanInboxAsync()
        viewModel.loanActionMessage.collectLatest { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }

    val loanLifecycleRules = remember { ValidateLoanLifecycleUseCase() }

    var showAddLoanDialog by remember { mutableStateOf(false) }

    var editingLoan by remember { mutableStateOf<LoanTransaction?>(null) }
    var editAmountStr by remember { mutableStateOf("") }
    var editNotesStr by remember { mutableStateOf("") }
    var editNameStr by remember { mutableStateOf("") }
    var editPhoneStr by remember { mutableStateOf("") }
    var loanPendingDelete by remember { mutableStateOf<LoanTransaction?>(null) }
    var loanPendingRequestMutualDelete by remember { mutableStateOf<LoanTransaction?>(null) }
    var loanPendingConfirmMutualDelete by remember { mutableStateOf<LoanTransaction?>(null) }

    val totalLent = remember(loans, ledgerEntries) {
        loans.filter { (it.type == LoanType.LENT || it.type == LoanType.GIVEN) && it.status != LoanApprovalStatus.REJECTED && it.status != LoanApprovalStatus.SETTLED }
            .sumOf { loanOutstanding(it, ledgerEntries) }
    }
    val totalBorrowed = remember(loans, ledgerEntries) {
        loans.filter { (it.type == LoanType.BORROWED || it.type == LoanType.TAKEN) && it.status != LoanApprovalStatus.REJECTED && it.status != LoanApprovalStatus.SETTLED }
            .sumOf { loanOutstanding(it, ledgerEntries) }
    }

    Scaffold(
        containerColor = IndBackground,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAddLoanDialog = true },
                containerColor = IndNavyHeader,
                contentColor = Color.White,
                shape = RoundedCornerShape(18.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Record", tint = Color(0xFF6EE7B7))
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (selectedContact == null) "Add record" else "New record", fontWeight = FontWeight.Bold)
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(IndBackground),
            contentAlignment = Alignment.TopCenter
        ) {
        Column(
            modifier = Modifier
                .widthIn(max = 840.dp)
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = AppTheme.dimensions.screenHorizontal, vertical = 16.dp)
        ) {
            if (selectedContact == null) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = IndNavyHeader,
                    shadowElevation = 5.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(androidx.compose.ui.graphics.Brush.linearGradient(MidnightHeroGradient))
                            .padding(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(15.dp),
                                color = Color.White.copy(alpha = 0.09f),
                                border = androidx.compose.foundation.BorderStroke(1.dp, IndGreen.copy(alpha = 0.45f))
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text("To receive", style = MaterialTheme.typography.labelMedium, color = Color(0xFF6EE7B7), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text("$currencySymbol${"%,.0f".format(totalLent)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }

                            Surface(
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(15.dp),
                                color = Color.White.copy(alpha = 0.09f),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFCA5A5).copy(alpha = 0.45f))
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text("To pay", style = MaterialTheme.typography.labelMedium, color = Color(0xFFFCA5A5), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text("$currencySymbol${"%,.0f".format(totalBorrowed)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }

            if (selectedContact == null) {
                Text("People", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = IndNavyHeader)
                Text("Net across every open record with each person", fontSize = 12.sp, color = IndTextSecondary)
            } else {
                Text(selectedContact.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = IndNavyHeader)
                val net = selectedContact.net
                Text(
                    when {
                        net > 0.5 -> "To receive $currencySymbol${"%,.0f".format(net)} · ${selectedContact.openCount} open"
                        net < -0.5 -> "To pay $currencySymbol${"%,.0f".format(-net)} · ${selectedContact.openCount} open"
                        else -> "All clear · ${selectedContact.loans.size} records"
                    },
                    fontSize = 12.sp,
                    color = IndTextSecondary
                )
            }
            Spacer(modifier = Modifier.height(10.dp))

            if (selectedContact == null && loans.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(48.dp), tint = IndTextSecondary)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("No people yet", fontWeight = FontWeight.Bold, color = IndTextPrimary)
                        Text("Add a record to start a contact", fontSize = 12.sp, color = IndTextSecondary)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 80.dp)
                ) {
                    if (selectedContact == null) {
                        items(contacts, key = { it.key }) { contact ->
                            ContactNetRow(contact, currencySymbol) { selectedContactKey = contact.key }
                        }
                    }
                    items(visibleLoans, key = { it.id }) { loan ->
                        Surface(
                            modifier = Modifier.fillMaxWidth().clickable { openLoanId = loan.id },
                            shape = RoundedCornerShape(14.dp),
                            color = IndSurface,
                            shadowElevation = 1.dp,
                            border = androidx.compose.foundation.BorderStroke(1.dp, IndBorderSubtle)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                val counterparty = loan.personName.ifBlank { loan.counterpartyName.ifBlank { "Party #${loan.id}" } }
                                val isLent = loan.type == LoanType.LENT || loan.type == LoanType.GIVEN

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f, fill = false)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (isLent) IndGreenLight else IndRed.copy(alpha = 0.1f)
                                        ) {
                                            Text(
                                                text = if (isLent) "LENT" else "BORROWED",
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 10.sp,
                                                color = if (isLent) IndGreenDark else IndRed,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }

                                        Text(
                                            if (selectedContact == null) counterparty else loan.notes.ifBlank { if (isLent) "Lent" else "Borrowed" },
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 16.sp,
                                            color = IndTextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    val isCreator = LoanPartyAuth.isCreator(loan, myPhone, activeUserId)
                                    val isCounterparty = LoanPartyAuth.isCounterparty(loan, myPhone, activeUserId)
                                    val isParticipant = isCreator || isCounterparty
                                    val canDirectDelete = loanLifecycleRules.canDirectDelete(
                                        creatorPhone = loan.creatorPhone,
                                        counterpartyPhone = LoanPartyAuth.canonicalCounterpartyPhone(loan),
                                        userPhone = myPhone,
                                        creatorUserId = loan.userId,
                                        activeUserId = activeUserId,
                                        currentStatus = loan.status
                                    )
                                    val canRequestClosedDelete = loan.status == LoanApprovalStatus.SETTLED &&
                                        !loan.deletePending &&
                                        isParticipant
                                    val canEdit = isCreator &&
                                        loan.status != LoanApprovalStatus.SETTLED &&
                                        loan.status != LoanApprovalStatus.PENDING_SETTLEMENT &&
                                        loan.status != LoanApprovalStatus.REJECTED
                                    if (canEdit || canDirectDelete || canRequestClosedDelete) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            if (canEdit) {
                                                IconButton(
                                                    onClick = {
                                                        editingLoan = loan
                                                        editAmountStr = if (loan.amendmentPending && loan.proposedAmount > 0.0) {
                                                            loan.proposedAmount.toString()
                                                        } else {
                                                            loan.totalAmount.toString()
                                                        }
                                                        editNotesStr = if (loan.amendmentPending) loan.proposedNotes else loan.notes
                                                        editNameStr = if (loan.amendmentPending && loan.proposedPersonName.isNotBlank()) {
                                                            loan.proposedPersonName
                                                        } else {
                                                            loan.personName.ifBlank { loan.counterpartyName }
                                                        }
                                                        editPhoneStr = if (loan.amendmentPending && loan.proposedPersonContact.isNotBlank()) {
                                                            loan.proposedPersonContact
                                                        } else {
                                                            LoanPartyAuth.canonicalCounterpartyPhone(loan)
                                                        }
                                                    },
                                                    modifier = Modifier
                                                        .size(32.dp)
                                                        .testTag("loan_edit_button_${loan.id}")
                                                ) {
                                                    Icon(Icons.Default.Edit, contentDescription = "Edit Record", tint = IndBlue, modifier = Modifier.size(16.dp))
                                                }
                                            }
                                            if (canDirectDelete || canRequestClosedDelete) {
                                                IconButton(
                                                    onClick = {
                                                        if (canRequestClosedDelete) {
                                                            loanPendingRequestMutualDelete = loan
                                                        } else {
                                                            loanPendingDelete = loan
                                                        }
                                                    },
                                                    modifier = Modifier
                                                        .size(32.dp)
                                                        .testTag("loan_delete_button_${loan.id}")
                                                ) {
                                                    Icon(Icons.Default.Delete, contentDescription = "Delete Record", tint = IndRed, modifier = Modifier.size(16.dp))
                                                }
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                val childEntries = remember(ledgerEntries, loan.id) {
                                    ledgerEntries.filter { it.loanId == loan.id }
                                }
                                val pendingChildCount = childEntries.count { LoanLedgerMath.isPending(it.status) }
                                val approvedCleared = LoanLedgerMath.cleared(childEntries)

                                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                    val maxPillWidth = (maxWidth * 0.44f).coerceAtLeast(92.dp)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val left = loanOutstanding(loan, ledgerEntries)
                                        Column(modifier = Modifier.weight(1f)) {
                                            AutoSizeAmountText(
                                                text = "$currencySymbol${"%,.0f".format(if (loan.status == LoanApprovalStatus.SETTLED || loan.status == LoanApprovalStatus.REJECTED) loan.totalAmount else left)}",
                                                color = if (isLent) IndGreenDark else IndRed,
                                                baseFontSize = 18.sp,
                                                minFontSize = 11.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                textAlign = androidx.compose.ui.text.style.TextAlign.Start
                                            )
                                            Text(
                                                text = when {
                                                    loan.status == LoanApprovalStatus.SETTLED ->
                                                        "Principal $currencySymbol${"%,.0f".format(loan.totalAmount)} · Pending ${currencySymbol}0"
                                                    loan.status == LoanApprovalStatus.REJECTED ->
                                                        "Declined · End of cycle"
                                                    approvedCleared > 0.0 ->
                                                        "Principal $currencySymbol${"%,.0f".format(loan.totalAmount)} · Returned $currencySymbol${"%,.0f".format(approvedCleared)} · Pending $currencySymbol${"%,.0f".format(left)}"
                                                    else ->
                                                        "Pending $currencySymbol${"%,.0f".format(left)} · Tap for partial payments"
                                                },
                                                fontSize = 11.sp,
                                                color = IndTextSecondary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        Spacer(modifier = Modifier.width(8.dp))

                                        Surface(
                                            modifier = Modifier.widthIn(max = maxPillWidth),
                                            shape = RoundedCornerShape(12.dp),
                                            color = when {
                                                loan.status == LoanApprovalStatus.SETTLED && loan.deletePending -> IndRed.copy(alpha = 0.12f)
                                                loan.status == LoanApprovalStatus.APPROVED || loan.status == LoanApprovalStatus.MUTUAL_APPROVED -> IndGreenLight
                                                loan.status == LoanApprovalStatus.SETTLED -> IndBlueLight
                                                loan.status == LoanApprovalStatus.REJECTED -> IndRed.copy(alpha = 0.12f)
                                                else -> Color(0xFFFEF3C7)
                                            }
                                        ) {
                                            Text(
                                                text = if (loan.status == LoanApprovalStatus.SETTLED && loan.deletePending) {
                                                    "Closed · Delete Pending"
                                                } else {
                                                    loanStatusLabel(loan.status)
                                                },
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis,
                                                color = when {
                                                    loan.status == LoanApprovalStatus.SETTLED && loan.deletePending -> IndRed
                                                    loan.status == LoanApprovalStatus.APPROVED || loan.status == LoanApprovalStatus.MUTUAL_APPROVED -> IndGreenDark
                                                    loan.status == LoanApprovalStatus.SETTLED -> IndBlue
                                                    loan.status == LoanApprovalStatus.REJECTED -> IndRed
                                                    else -> Color(0xFFD97706)
                                                },
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }

                                val phone = loan.personContact.ifBlank { loan.counterpartyContact }
                                if (selectedContact == null && phone.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(phone, fontSize = 12.sp, color = IndTextSecondary)
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    "Interest ${loan.interestRatePercent}% · Start ${formatLoanDay(loan.startDateTimestamp)}" +
                                        (loan.dueDateTimestamp?.let { " · Return ${formatLoanDay(it)}" } ?: "") +
                                        " · Proofs ${LoanAgreementService.proofCount(loan)}",
                                    fontSize = 11.sp,
                                    color = IndTextSecondary
                                )
                                if (loan.notes.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text("Note: ${loan.notes}", fontSize = 12.sp, color = IndTextSecondary)
                                }
                                if (childEntries.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (pendingChildCount > 0) Color(0xFFFEF3C7) else IndBlueLight.copy(alpha = 0.55f)
                                    ) {
                                        Text(
                                            text = buildString {
                                                append("${childEntries.size} partial payment")
                                                if (childEntries.size != 1) append("s")
                                                if (pendingChildCount > 0) {
                                                    append(" · $pendingChildCount awaiting confirmation")
                                                }
                                            },
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (pendingChildCount > 0) Color(0xFFB45309) else IndBlue,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                                if (loan.amendmentPending && loan.proposedAmount > 0.0) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        "Agreed $currencySymbol${"%,.0f".format(loan.totalAmount)} · Proposed $currencySymbol${"%,.0f".format(loan.proposedAmount)} waiting for approval",
                                        fontSize = 12.sp,
                                        color = Color(0xFFD97706),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (loan.proposedNotes.isNotBlank()) {
                                        Text("Proposed note: ${loan.proposedNotes}", fontSize = 11.sp, color = IndTextSecondary)
                                    }
                                }
                                if (loan.agreementText.isNotBlank() && loan.status != LoanApprovalStatus.REJECTED) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text("Mutual agreement on file", fontSize = 12.sp, color = IndGreenDark, fontWeight = FontWeight.SemiBold)
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                val isCreator = LoanPartyAuth.isCreator(loan, myPhone, activeUserId)
                                val isCounterparty = LoanPartyAuth.isCounterparty(loan, myPhone, activeUserId)
                                val pendingApproval = loanLifecycleRules.isPendingApproval(loan.status)
                                val isMutuallyAgreed = loanLifecycleRules.isMutuallyAgreed(loan.status)
                                val isDeleteRequester = loan.deletePending &&
                                    loan.deleteRequestedByPhone.isNotBlank() &&
                                    LoanPartyAuth.phonesMatch(loan.deleteRequestedByPhone, myPhone)
                                val canConfirmMutualDelete = loan.status == LoanApprovalStatus.SETTLED &&
                                    loan.deletePending &&
                                    (isCreator || isCounterparty) &&
                                    !isDeleteRequester
                                val isSettlementRequester = loan.status == LoanApprovalStatus.PENDING_SETTLEMENT &&
                                    loan.actionRequestedByPhone.isNotBlank() &&
                                    LoanPartyAuth.phonesMatch(loan.actionRequestedByPhone, myPhone)
                                val canConfirmSettlement = loan.status == LoanApprovalStatus.PENDING_SETTLEMENT &&
                                    (isCreator || isCounterparty) &&
                                    !isSettlementRequester

                                Text(
                                    text = when {
                                        loan.status == LoanApprovalStatus.SETTLED && canConfirmMutualDelete ->
                                            "⚠️ $counterparty requested to delete this closed record. Confirm or decline."
                                        loan.status == LoanApprovalStatus.SETTLED && isDeleteRequester ->
                                            "⏳ Mutual delete requested · waiting for $counterparty to confirm"
                                        loan.status == LoanApprovalStatus.SETTLED ->
                                            "✓ Closed · Payment return completed (mutual confirmation needed to delete)"
                                        loan.status == LoanApprovalStatus.REJECTED ->
                                            "✕ Declined · End of cycle (either party can delete)"
                                        loan.amendmentPending ->
                                            "⏳ Change pending · agreed amount unchanged"
                                        loan.status == LoanApprovalStatus.PENDING_SETTLEMENT ->
                                            if (canConfirmSettlement) "⚠️ $counterparty requested to mark this record Closed"
                                            else "⏳ Closure pending confirmation from $counterparty"
                                        isMutuallyAgreed ->
                                            "✓ Mutually agreed · Record partial payments in ledger"
                                        isCreator ->
                                            "⏳ Pending for approval by $counterparty"
                                        isCounterparty ->
                                            "⚠️ Action needed · Approve or Decline this record"
                                        else ->
                                            "⏳ Pending for approval"
                                    },
                                    fontSize = 11.sp,
                                    color = when {
                                        loan.status == LoanApprovalStatus.REJECTED || canConfirmMutualDelete -> IndRed
                                        loan.status == LoanApprovalStatus.SETTLED || isMutuallyAgreed -> IndGreenDark
                                        else -> Color(0xFFD97706)
                                    },
                                    fontWeight = FontWeight.Medium
                                )

                                Spacer(modifier = Modifier.height(8.dp))

                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    // 1. Amendment actions
                                    if (loan.amendmentPending && isCreator) {
                                        OutlinedButton(
                                            onClick = { viewModel.notifyLoanCounterparty(loan.id) },
                                            modifier = Modifier.height(34.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                        ) {
                                            Text("Remind", fontSize = 11.sp)
                                        }
                                        OutlinedButton(
                                            onClick = { viewModel.rejectLoanAmendment(loan.id) },
                                            modifier = Modifier.height(34.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                        ) {
                                            Text("Withdraw", fontSize = 11.sp)
                                        }
                                    }
                                    if (loan.amendmentPending && isCounterparty) {
                                        OutlinedButton(
                                            onClick = { viewModel.rejectLoanAmendment(loan.id) },
                                            modifier = Modifier.height(34.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                        ) {
                                            Text("Decline", fontSize = 11.sp)
                                        }
                                        Button(
                                            onClick = { viewModel.approveLoanAmendment(loan.id) },
                                            modifier = Modifier.height(34.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = IndGreen),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                        ) {
                                            Text("Approve change", fontSize = 11.sp, color = Color.White)
                                        }
                                    }

                                    // 2. Pending for Approval: Person A (Notify + Share WhatsApp/SMS) vs Person B (Decline + Approve ONLY)
                                    if (pendingApproval && isCreator) {
                                        OutlinedButton(
                                            onClick = { viewModel.notifyLoanCounterparty(loan.id) },
                                            modifier = Modifier
                                                .height(34.dp)
                                                .testTag("loan_notify_button_${loan.id}"),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                        ) {
                                            Text("Notify", fontSize = 11.sp)
                                        }
                                        OutlinedButton(
                                            onClick = { viewModel.shareLoanViaExternalApp(loan.id) },
                                            modifier = Modifier
                                                .height(34.dp)
                                                .testTag("loan_share_invite_button_${loan.id}"),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                        ) {
                                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("WhatsApp / SMS", fontSize = 11.sp)
                                        }
                                    }
                                    if (pendingApproval && isCounterparty) {
                                        OutlinedButton(
                                            onClick = { viewModel.rejectLoan(loan.id) },
                                            modifier = Modifier
                                                .height(34.dp)
                                                .testTag("loan_decline_button_${loan.id}"),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = IndRed),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
                                        ) {
                                            Text("Decline", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                        Button(
                                            onClick = { viewModel.approveLoan(loan.id) },
                                            modifier = Modifier
                                                .height(34.dp)
                                                .testTag("loan_approve_button_${loan.id}"),
                                            colors = ButtonDefaults.buttonColors(containerColor = IndGreen),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
                                        ) {
                                            Text("Approve", fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                    if (pendingApproval && !isCreator && !isCounterparty) {
                                        Text(
                                            "Sign in with creator or counterparty phone to act on this record.",
                                            fontSize = 10.sp,
                                            color = IndTextSecondary
                                        )
                                    }

                                    // 3. Declined: End of cycle — either Person A or Person B can delete (with confirmation)
                                    if (loan.status == LoanApprovalStatus.REJECTED && (isCreator || isCounterparty)) {
                                        OutlinedButton(
                                            onClick = { loanPendingDelete = loan },
                                            modifier = Modifier
                                                .height(34.dp)
                                                .testTag("loan_delete_declined_button_${loan.id}"),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = IndRed),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Delete Record", fontSize = 11.sp)
                                        }
                                    }

                                    // 4. Mutually Agreed: Partial Payments + Agreement + Request Close
                                    if (isMutuallyAgreed) {
                                        Button(
                                            onClick = { openLoanId = loan.id },
                                            modifier = Modifier
                                                .height(34.dp)
                                                .testTag("loan_partial_payments_button_${loan.id}"),
                                            colors = ButtonDefaults.buttonColors(containerColor = IndBlue),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                        ) {
                                            Text("Partial Payments", fontSize = 11.sp, color = Color.White)
                                        }
                                        if (loan.agreementText.isNotBlank()) {
                                            OutlinedButton(
                                                onClick = { viewModel.downloadLoanAgreement(loan.id) },
                                                modifier = Modifier.height(34.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                            ) {
                                                Text("Agreement", fontSize = 11.sp)
                                            }
                                        }
                                        if (!loan.amendmentPending && (isCreator || isCounterparty)) {
                                            OutlinedButton(
                                                onClick = { viewModel.requestLoanSettlement(loan.id) },
                                                modifier = Modifier
                                                    .height(34.dp)
                                                    .testTag("loan_request_close_button_${loan.id}"),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                            ) {
                                                Text("Request Close", fontSize = 11.sp)
                                            }
                                        }
                                    }

                                    // 5. Pending Closure Confirmation
                                    if (loan.status == LoanApprovalStatus.PENDING_SETTLEMENT && canConfirmSettlement) {
                                        OutlinedButton(
                                            onClick = { viewModel.declineLoanSettlement(loan.id) },
                                            modifier = Modifier.height(34.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                        ) {
                                            Text("Decline", fontSize = 11.sp)
                                        }
                                        Button(
                                            onClick = { viewModel.confirmLoanSettlement(loan.id) },
                                            modifier = Modifier
                                                .height(34.dp)
                                                .testTag("loan_confirm_close_button_${loan.id}"),
                                            colors = ButtonDefaults.buttonColors(containerColor = IndBlue),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                        ) {
                                            Text("Confirm Close", fontSize = 11.sp, color = Color.White)
                                        }
                                    }
                                    if (loan.status == LoanApprovalStatus.PENDING_SETTLEMENT && isSettlementRequester) {
                                        OutlinedButton(
                                            onClick = { viewModel.declineLoanSettlement(loan.id) },
                                            modifier = Modifier.height(34.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                        ) {
                                            Text("Cancel Request", fontSize = 11.sp)
                                        }
                                    }

                                    // 6. Closed (SETTLED): Mutual Delete Confirmation Flow
                                    if (loan.status == LoanApprovalStatus.SETTLED) {
                                        if (!loan.deletePending && (isCreator || isCounterparty)) {
                                            OutlinedButton(
                                                onClick = { loanPendingRequestMutualDelete = loan },
                                                modifier = Modifier
                                                    .height(34.dp)
                                                    .testTag("loan_request_mutual_delete_button_${loan.id}"),
                                                colors = ButtonDefaults.outlinedButtonColors(contentColor = IndRed),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                            ) {
                                                Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(14.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Request Delete", fontSize = 11.sp)
                                            }
                                        }
                                        if (isDeleteRequester) {
                                            OutlinedButton(
                                                onClick = { viewModel.declineClosedLoanDeletion(loan.id) },
                                                modifier = Modifier
                                                    .height(34.dp)
                                                    .testTag("loan_cancel_delete_request_button_${loan.id}"),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                            ) {
                                                Text("Cancel Delete Request", fontSize = 11.sp)
                                            }
                                        }
                                        if (canConfirmMutualDelete) {
                                            OutlinedButton(
                                                onClick = { viewModel.declineClosedLoanDeletion(loan.id) },
                                                modifier = Modifier
                                                    .height(34.dp)
                                                    .testTag("loan_decline_mutual_delete_button_${loan.id}"),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                            ) {
                                                Text("Decline Delete", fontSize = 11.sp)
                                            }
                                            Button(
                                                onClick = { loanPendingConfirmMutualDelete = loan },
                                                modifier = Modifier
                                                    .height(34.dp)
                                                    .testTag("loan_confirm_mutual_delete_button_${loan.id}"),
                                                colors = ButtonDefaults.buttonColors(containerColor = IndRed),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                            ) {
                                                Text("Confirm Delete", fontSize = 11.sp, color = Color.White)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }

    if (showAddLoanDialog) {
        LoanRecordWizard(
            currencySymbol = currencySymbol,
            initialName = selectedContact?.name.orEmpty(),
            initialPhone = selectedContact?.phone.orEmpty(),
            lockContact = selectedContact != null,
            onDismiss = { showAddLoanDialog = false },
            onSaveAndSend = { type, person, phone, amount, start, interest, returnDate, notes, proofs ->
                viewModel.submitLoanForApproval(
                    personName = person,
                    phone = phone,
                    amount = amount,
                    type = type,
                    notes = notes,
                    interestPercent = interest,
                    startDate = start,
                    returnDate = returnDate,
                    proofPaths = proofs,
                    sendNow = true
                )
                showAddLoanDialog = false
            }
        )
    }

    loanPendingDelete?.let { loan ->
        val isDeclined = loan.status == LoanApprovalStatus.REJECTED
        AlertDialog(
            onDismissRequest = { loanPendingDelete = null },
            title = {
                Text(
                    if (isDeclined) "Delete Declined Record?" else "Delete Pending Record?",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    if (isDeclined) {
                        "Are you sure you want to permanently delete this declined record of $currencySymbol${"%,.0f".format(loan.totalAmount)} with ${loan.personName.ifBlank { "this contact" }}? This cannot be undone."
                    } else {
                        "Are you sure you want to delete this pending record of $currencySymbol${"%,.0f".format(loan.totalAmount)} with ${loan.personName.ifBlank { "this contact" }}? The pending approval request will also be removed."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.requestDeleteApproval(loan.id)
                        loanPendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndRed),
                    modifier = Modifier.testTag("confirm_delete_loan_dialog_button")
                ) {
                    Text("Delete", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { loanPendingDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    loanPendingRequestMutualDelete?.let { loan ->
        AlertDialog(
            onDismissRequest = { loanPendingRequestMutualDelete = null },
            title = { Text("Request Mutual Deletion?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "This closed record of $currencySymbol${"%,.0f".format(loan.totalAmount)} requires confirmation from ${loan.personName.ifBlank { "the other party" }} before permanent deletion. Send a deletion confirmation request now?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.requestClosedLoanDeletion(loan.id)
                        loanPendingRequestMutualDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndRed),
                    modifier = Modifier.testTag("confirm_request_mutual_delete_button")
                ) {
                    Text("Send Delete Request", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { loanPendingRequestMutualDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    loanPendingConfirmMutualDelete?.let { loan ->
        AlertDialog(
            onDismissRequest = { loanPendingConfirmMutualDelete = null },
            title = { Text("Confirm Permanent Deletion?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "${loan.personName.ifBlank { "The other party" }} requested to delete this closed record of $currencySymbol${"%,.0f".format(loan.totalAmount)}. Confirming will permanently delete it for both parties. Continue?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.confirmClosedLoanDeletion(loan.id)
                        loanPendingConfirmMutualDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndRed),
                    modifier = Modifier.testTag("confirm_mutual_delete_dialog_button")
                ) {
                    Text("Confirm Delete", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { loanPendingConfirmMutualDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (editingLoan != null) {
        AlertDialog(
            onDismissRequest = { editingLoan = null },
            title = {
                val agreed = editingLoan?.status == LoanApprovalStatus.MUTUAL_APPROVED ||
                    editingLoan?.status == LoanApprovalStatus.APPROVED
                Text(
                    if (agreed) "Propose a change" else "Edit record",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                val agreed = editingLoan?.status == LoanApprovalStatus.MUTUAL_APPROVED ||
                    editingLoan?.status == LoanApprovalStatus.APPROVED
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (agreed) {
                        Text(
                            "The agreed amount stays $currencySymbol${"%,.0f".format(editingLoan?.totalAmount ?: 0.0)} until the counterparty approves this change.",
                            fontSize = 12.sp,
                            color = IndTextSecondary
                        )
                    }
                    OutlinedTextField(
                        value = editNameStr,
                        onValueChange = { editNameStr = it },
                        label = { Text("Counterparty name") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editPhoneStr,
                        onValueChange = { editPhoneStr = it },
                        label = { Text("Counterparty phone") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editAmountStr,
                        onValueChange = { editAmountStr = it },
                        label = { Text(if (agreed) "Proposed amount ($currencySymbol)" else "Amount ($currencySymbol)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editNotesStr,
                        onValueChange = { editNotesStr = it },
                        label = { Text("Notes") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val amt = editAmountStr.toDoubleOrNull() ?: 0.0
                        val loan = editingLoan
                        if (loan != null && amt > 0.0) {
                            viewModel.requestEditApproval(loan.id, amt, editNotesStr, editNameStr, editPhoneStr)
                            editingLoan = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndBlue)
                ) {
                    Text(if (editingLoan?.status == LoanApprovalStatus.MUTUAL_APPROVED || editingLoan?.status == LoanApprovalStatus.APPROVED) "Send for approval" else "Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingLoan = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

private data class ContactRollup(
    val key: String,
    val name: String,
    val phone: String,
    val loans: List<LoanTransaction>,
    val toReceive: Double,
    val toPay: Double
) {
    val net: Double get() = toReceive - toPay
    val openCount: Int get() = loans.count {
        it.status != LoanApprovalStatus.SETTLED && it.status != LoanApprovalStatus.REJECTED
    }
}

private fun contactGroupKey(loan: LoanTransaction): String {
    val phone = LoanPartyAuth.phone10(loan.personContact.ifBlank { loan.counterpartyContact })
    if (phone.length == 10) return "p:$phone"
    val name = loan.personName.ifBlank { loan.counterpartyName }.trim().lowercase()
    return "n:$name"
}

private fun groupLoanContacts(
    loans: List<LoanTransaction>,
    entries: List<com.example.data.model.LoanLedgerEntry>
): List<ContactRollup> {
    return loans.groupBy { contactGroupKey(it) }.map { (key, group) ->
        val ordered = group.sortedByDescending { it.createdAt }
        val name = ordered.firstOrNull { it.personName.isNotBlank() }?.personName
            ?: ordered.firstOrNull { it.counterpartyName.isNotBlank() }?.counterpartyName
            ?: "Unknown"
        val phone = ordered.firstOrNull { it.personContact.isNotBlank() }?.personContact
            ?: ordered.firstOrNull { it.counterpartyContact.isNotBlank() }?.counterpartyContact
            ?: ""
        ContactRollup(
            key = key,
            name = name,
            phone = phone,
            loans = ordered,
            toReceive = ordered.filter { it.type == LoanType.LENT || it.type == LoanType.GIVEN }.sumOf { loanOutstanding(it, entries) },
            toPay = ordered.filter { it.type == LoanType.BORROWED || it.type == LoanType.TAKEN }.sumOf { loanOutstanding(it, entries) }
        )
    }.sortedByDescending { kotlin.math.abs(it.net) }
}

@Composable
private fun ContactNetRow(contact: ContactRollup, currencySymbol: String, onClick: () -> Unit) {
    val net = contact.net
    val amountColor = when {
        net > 0.5 -> IndGreenDark
        net < -0.5 -> IndRed
        else -> IndTextSecondary
    }
    val caption = when {
        net > 0.5 -> "To receive"
        net < -0.5 -> "To pay"
        else -> "Clear"
    }
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = IndSurface,
        shadowElevation = 1.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, IndBorderSubtle)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            val maxAmountWidth = (maxWidth * 0.42f).coerceAtLeast(84.dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(42.dp).background(IndBlueLight, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        contact.name.trim().take(1).uppercase().ifBlank { "?" },
                        color = IndBlue,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        contact.name,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = IndTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${contact.openCount} open · ${contact.loans.size} records",
                        fontSize = 12.sp,
                        color = IndTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(
                    horizontalAlignment = Alignment.End,
                    modifier = Modifier.widthIn(max = maxAmountWidth)
                ) {
                    AutoSizeAmountText(
                        text = "$currencySymbol${"%,.0f".format(kotlin.math.abs(net))}",
                        color = amountColor,
                        baseFontSize = 16.sp,
                        minFontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        caption,
                        fontSize = 11.sp,
                        color = amountColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun loanOutstanding(loan: LoanTransaction, entries: List<com.example.data.model.LoanLedgerEntry>): Double {
    if (loan.status == LoanApprovalStatus.REJECTED || loan.status == LoanApprovalStatus.SETTLED) return 0.0
    return LoanLedgerMath.outstanding(loan.totalAmount, entries.filter { it.loanId == loan.id }).coerceAtLeast(0.0)
}

private fun formatLoanDay(millis: Long): String {
    return SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(millis))
}

private fun loanStatusLabel(status: LoanApprovalStatus): String {
    return when (status) {
        LoanApprovalStatus.PENDING, LoanApprovalStatus.PENDING_APPROVAL -> "Pending for Approval"
        LoanApprovalStatus.PENDING_SETTLEMENT -> "Pending Close Confirmation"
        LoanApprovalStatus.MUTUAL_APPROVED, LoanApprovalStatus.APPROVED -> "Mutually Agreed"
        LoanApprovalStatus.SETTLED -> "Closed"
        LoanApprovalStatus.REJECTED -> "Declined"
    }
}

@Composable
internal fun LentBorrowPhoneVerificationGate(
    onBack: () -> Unit,
    onVerifyClicked: () -> Unit
) {
    BackHandler { onBack() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(IndBackground),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            color = IndSurface,
            shadowElevation = 1.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, IndBorderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("gate_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to Dashboard",
                            tint = IndNavyHeader
                        )
                    }
                    Text(
                        text = "Lent & Borrow (Khaata)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = IndNavyHeader
                    )
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFFEF3C7),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF59E0B)),
                    modifier = Modifier.padding(end = 8.dp)
                ) {
                    Text(
                        text = "PENDING",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFB45309),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Lock Hero Badge
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(IndBlueLight)
                    .border(2.dp, IndBlue, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = null,
                    tint = IndBlue,
                    modifier = Modifier.size(32.dp)
                )
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFFFEF3C7),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF59E0B))
            ) {
                Text(
                    text = "MOBILE VERIFICATION REQUIRED",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFB45309),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }

            Text(
                text = "Unlock Lent & Borrow",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = IndNavyHeader,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )

            Text(
                text = "To ensure mutual accountability, legal record validity, and peer UPI payment links, mobile verification is required for Khaata.",
                style = MaterialTheme.typography.bodyMedium,
                color = IndTextSecondary,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                lineHeight = 20.sp,
                modifier = Modifier.padding(horizontal = 8.dp)
            )

            // Feature Value Props
            com.example.ui.components.IndCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    GateFeatureRow(
                        icon = Icons.Filled.SwapHoriz,
                        title = "Tamper-Proof Peer Ledger",
                        description = "Binds loan and debt records to verified identities for undisputed clarity."
                    )
                    HorizontalDivider(color = IndBorderSubtle)
                    GateFeatureRow(
                        icon = Icons.Filled.QrCode,
                        title = "Instant UPI Settle Links",
                        description = "Send 1-tap WhatsApp and SMS payment reminders to borrowers."
                    )
                    HorizontalDivider(color = IndBorderSubtle)
                    GateFeatureRow(
                        icon = Icons.Filled.Security,
                        title = "Multi-Device Khaata Sync",
                        description = "Automatic cloud backup and cross-device sync for all your lent & borrowed accounts."
                    )
                }
            }
        }

        // Pinned CTA container so the verify button is always visible on every screen height
        Surface(
            color = IndBackground,
            shadowElevation = 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 560.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Button(
                        onClick = onVerifyClicked,
                        colors = ButtonDefaults.buttonColors(containerColor = IndBlue),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("gate_verify_phone_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.LockOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Verify Mobile Number with OTP",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }

                    TextButton(
                        onClick = onBack,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("gate_return_dashboard_button")
                    ) {
                        Text(
                            text = "Return to Dashboard",
                            fontWeight = FontWeight.SemiBold,
                            color = IndTextSecondary,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GateFeatureRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            shape = CircleShape,
            color = IndBlueLight,
            modifier = Modifier.size(36.dp)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = IndBlue,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = IndNavyHeader
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = IndTextSecondary,
                lineHeight = 16.sp
            )
        }
    }
}
