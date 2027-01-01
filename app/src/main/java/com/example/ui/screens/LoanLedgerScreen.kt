package com.example.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.example.data.model.LoanApprovalStatus
import com.example.data.model.LoanLedgerEntry
import com.example.data.model.LoanLedgerKind
import com.example.data.model.LoanTransaction
import com.example.data.model.LoanType
import com.example.domain.usecase.LoanLedgerMath
import com.example.domain.usecase.LoanPartyAuth
import com.example.domain.usecase.ValidateLoanLifecycleUseCase
import com.example.service.LoanAgreementService
import com.example.ui.FinMoneyViewModel
import com.example.ui.theme.IndBackground
import com.example.ui.theme.IndBlue
import com.example.ui.theme.IndBlueLight
import com.example.ui.theme.IndGreen
import com.example.ui.theme.IndGreenDark
import com.example.ui.theme.IndGreenLight
import com.example.ui.theme.IndRed
import com.example.ui.theme.IndSurface
import com.example.ui.theme.IndTextPrimary
import com.example.ui.theme.IndTextSecondary
import kotlinx.coroutines.flow.collectLatest
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LoanLedgerScreen(
    loan: LoanTransaction,
    entries: List<LoanLedgerEntry>,
    currencySymbol: String,
    myPhone: String,
    activeUserId: String,
    viewModel: FinMoneyViewModel,
    onBack: () -> Unit
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val lifecycleRules = remember { ValidateLoanLifecycleUseCase() }

    LaunchedEffect(Unit) {
        viewModel.pullLoanInboxAsync()
        viewModel.loanActionMessage.collectLatest { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }

    val isLent = loan.type == LoanType.LENT || loan.type == LoanType.GIVEN
    val leftLabel = if (isLent) "Lent more" else "Borrowed more"
    val rightLabel = if (isLent) "Partial Return" else "Partial Payment"
    val agreedOpen = lifecycleRules.isMutuallyAgreed(loan.status)
    val canAdd = agreedOpen && !loan.amendmentPending
    val outstanding = if (loan.status == LoanApprovalStatus.SETTLED || loan.status == LoanApprovalStatus.REJECTED) {
        0.0
    } else {
        LoanLedgerMath.outstanding(loan.totalAmount, entries).coerceAtLeast(0.0)
    }
    val cleared = LoanLedgerMath.cleared(entries)
    val isCreator = LoanPartyAuth.isCreator(loan, myPhone, activeUserId)
    val isCounterparty = LoanPartyAuth.isCounterparty(loan, myPhone, activeUserId)
    val isParticipant = isCreator || isCounterparty
    val pendingApproval = lifecycleRules.isPendingApproval(loan.status)
    val isDeleteRequester = loan.deletePending &&
        loan.deleteRequestedByPhone.isNotBlank() &&
        LoanPartyAuth.phonesMatch(loan.deleteRequestedByPhone, myPhone)
    val canConfirmMutualDelete = loan.status == LoanApprovalStatus.SETTLED &&
        loan.deletePending &&
        isParticipant &&
        !isDeleteRequester

    var kind by remember { mutableStateOf(LoanLedgerKind.CLEARING) }
    var amountStr by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var proofUris by remember { mutableStateOf(listOf<android.net.Uri>()) }
    var editing by remember { mutableStateOf<LoanLedgerEntry?>(null) }
    var editAmount by remember { mutableStateOf("") }
    var editNotes by remember { mutableStateOf("") }
    var pendingDeleteEntry by remember { mutableStateOf<LoanLedgerEntry?>(null) }
    var pendingWithdrawEntry by remember { mutableStateOf<LoanLedgerEntry?>(null) }
    var showDeleteParentDialog by remember { mutableStateOf(false) }
    var showRequestMutualDeleteDialog by remember { mutableStateOf(false) }
    var showConfirmMutualDeleteDialog by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val proofPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) proofUris = proofUris + uris
    }

    LaunchedEffect(entries.size) {
        if (entries.isNotEmpty()) listState.animateScrollToItem(entries.size)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(IndBackground)
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
    Column(
        modifier = Modifier
            .widthIn(max = 840.dp)
            .fillMaxWidth()
            .fillMaxHeight()
    ) {
        // Top header bar
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("ledger_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = IndTextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = loan.personName.ifBlank { "Payment record" },
                    fontWeight = FontWeight.Bold,
                    color = IndTextPrimary,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                Text(
                    text = "Pending $currencySymbol${"%,.0f".format(outstanding)} · Principal $currencySymbol${"%,.0f".format(loan.totalAmount)} · Returned $currencySymbol${"%,.0f".format(cleared)}",
                    fontSize = 12.sp,
                    color = IndTextSecondary,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
        }

        // Parent lifecycle banner (makes notification deep-links immediately actionable!)
        Surface(
            color = when {
                loan.status == LoanApprovalStatus.REJECTED -> IndRed.copy(alpha = 0.08f)
                loan.status == LoanApprovalStatus.SETTLED && loan.deletePending -> IndRed.copy(alpha = 0.08f)
                loan.status == LoanApprovalStatus.SETTLED -> IndBlueLight
                agreedOpen -> IndGreenLight
                else -> Color(0xFFFEF3C7)
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = when {
                        pendingApproval && isCounterparty -> "Pending for Approval — Review and Approve or Decline this record"
                        pendingApproval && isCreator -> "Pending for Approval — Waiting for ${loan.personName.ifBlank { "counterparty" }}"
                        loan.status == LoanApprovalStatus.REJECTED -> "Declined — End of cycle. Either party may delete this record."
                        loan.status == LoanApprovalStatus.SETTLED && canConfirmMutualDelete ->
                            "Closed · ${loan.personName.ifBlank { "Counterparty" }} requested permanent deletion. Confirm or decline."
                        loan.status == LoanApprovalStatus.SETTLED && isDeleteRequester ->
                            "Closed · Waiting for ${loan.personName.ifBlank { "counterparty" }} to confirm mutual deletion."
                        loan.status == LoanApprovalStatus.SETTLED ->
                            "Closed · Payment return completed. Mutual confirmation required to delete."
                        else -> "Mutually Agreed · Partial payments appear below as child records."
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = IndTextPrimary
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (pendingApproval && isCounterparty) {
                        OutlinedButton(
                            onClick = { viewModel.rejectLoan(loan.id) },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = IndRed),
                            modifier = Modifier.height(34.dp).testTag("ledger_decline_parent_button"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
                        ) {
                            Text("Decline", fontSize = 12.sp)
                        }
                        Button(
                            onClick = { viewModel.approveLoan(loan.id) },
                            colors = ButtonDefaults.buttonColors(containerColor = IndGreen),
                            modifier = Modifier.height(34.dp).testTag("ledger_approve_parent_button"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
                        ) {
                            Text("Approve", fontSize = 12.sp, color = Color.White)
                        }
                    }
                    if (pendingApproval && isCreator) {
                        OutlinedButton(
                            onClick = { viewModel.shareLoanViaExternalApp(loan.id) },
                            modifier = Modifier.height(34.dp).testTag("ledger_share_parent_button"),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("WhatsApp / SMS", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { showDeleteParentDialog = true },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = IndRed),
                            modifier = Modifier.height(34.dp).testTag("ledger_delete_pending_parent_button"),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Delete", fontSize = 11.sp)
                        }
                    }
                    if (loan.status == LoanApprovalStatus.REJECTED && isParticipant) {
                        OutlinedButton(
                            onClick = { showDeleteParentDialog = true },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = IndRed),
                            modifier = Modifier.height(34.dp).testTag("ledger_delete_declined_parent_button"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Delete Declined Record", fontSize = 11.sp)
                        }
                    }
                    if (loan.status == LoanApprovalStatus.SETTLED && !loan.deletePending && isParticipant) {
                        OutlinedButton(
                            onClick = { showRequestMutualDeleteDialog = true },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = IndRed),
                            modifier = Modifier.height(34.dp).testTag("ledger_request_mutual_delete_button"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
                        ) {
                            Text("Request Mutual Delete", fontSize = 11.sp)
                        }
                    }
                    if (loan.status == LoanApprovalStatus.SETTLED && isDeleteRequester) {
                        OutlinedButton(
                            onClick = { viewModel.declineClosedLoanDeletion(loan.id) },
                            modifier = Modifier.height(34.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                        ) {
                            Text("Cancel Delete Request", fontSize = 11.sp)
                        }
                    }
                    if (canConfirmMutualDelete) {
                        OutlinedButton(
                            onClick = { viewModel.declineClosedLoanDeletion(loan.id) },
                            modifier = Modifier.height(34.dp).testTag("ledger_decline_mutual_delete_button"),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                        ) {
                            Text("Decline Delete", fontSize = 11.sp)
                        }
                        Button(
                            onClick = { showConfirmMutualDeleteDialog = true },
                            colors = ButtonDefaults.buttonColors(containerColor = IndRed),
                            modifier = Modifier.height(34.dp).testTag("ledger_confirm_mutual_delete_button"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
                        ) {
                            Text("Confirm Delete", fontSize = 11.sp, color = Color.White)
                        }
                    }
                }
            }
        }

        // Child partial payments list
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Surface(shape = RoundedCornerShape(16.dp), color = IndSurface) {
                        Text(
                            text = "Parent Record: ${if (isLent) "Lent" else "Borrowed"} $currencySymbol${"%,.0f".format(loan.totalAmount)} · ${entries.size} child payment(s)",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            fontSize = 12.sp,
                            color = IndTextSecondary
                        )
                    }
                }
            }
            items(entries, key = { it.id }) { entry ->
                LedgerBubble(
                    entry = entry,
                    loan = loan,
                    currencySymbol = currencySymbol,
                    myPhone = myPhone,
                    activeUserId = activeUserId,
                    onApprove = { viewModel.approveLedgerEntry(entry.id) },
                    onDecline = { viewModel.declineLedgerEntry(entry.id) },
                    onWithdraw = { pendingWithdrawEntry = entry },
                    onApproveChange = { viewModel.approveLedgerAmendment(entry.id) },
                    onDeclineChange = { viewModel.declineLedgerAmendment(entry.id) },
                    onEdit = {
                        editing = entry
                        editAmount = if (entry.amendmentPending && entry.proposedAmount > 0.0) entry.proposedAmount.toString() else entry.amount.toString()
                        editNotes = if (entry.amendmentPending) entry.proposedNotes else entry.notes
                    },
                    onDelete = { pendingDeleteEntry = entry },
                    onOpenProof = { path -> openProof(context, path) }
                )
            }
        }

        // Partial payment composer
        Surface(color = IndSurface, shadowElevation = 6.dp) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!canAdd) {
                    Text(
                        when {
                            loan.amendmentPending -> "Finish the pending change on the parent record before adding a partial payment."
                            loan.status == LoanApprovalStatus.PENDING_SETTLEMENT -> "Closure confirmation is waiting. New partial payments are paused."
                            loan.status == LoanApprovalStatus.SETTLED -> "Payment return completed — this record is Closed."
                            loan.status == LoanApprovalStatus.REJECTED -> "This record was Declined. Partial payments are disabled."
                            else -> "Partial payments unlock once the other party approves the parent record."
                        },
                        fontSize = 12.sp,
                        color = IndTextSecondary
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = kind == LoanLedgerKind.CLEARING,
                            onClick = { kind = LoanLedgerKind.CLEARING },
                            label = { Text(rightLabel) }
                        )
                        FilterChip(
                            selected = kind == LoanLedgerKind.ADDITIONAL,
                            onClick = { kind = LoanLedgerKind.ADDITIONAL },
                            label = { Text(leftLabel) }
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = amountStr,
                            onValueChange = { amountStr = it },
                            modifier = Modifier.weight(1f).testTag("partial_payment_amount_input"),
                            label = { Text("Amount ($currencySymbol)") },
                            singleLine = true
                        )
                        Spacer(Modifier.width(8.dp))
                        IconButton(onClick = { proofPicker.launch(arrayOf("image/*", "application/pdf")) }) {
                            Icon(Icons.Default.AttachFile, contentDescription = "Attach proof", tint = IndBlue)
                        }
                        Button(
                            onClick = {
                                val amount = amountStr.toDoubleOrNull() ?: return@Button
                                val proofs = LoanAgreementService.persistProofs(context, proofUris)
                                viewModel.submitLedgerEntry(loan.id, kind, amount, notes.trim(), proofs)
                                amountStr = ""
                                notes = ""
                                proofUris = emptyList()
                            },
                            modifier = Modifier.testTag("partial_payment_send_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = if (kind == LoanLedgerKind.CLEARING) IndGreen else IndBlue)
                        ) { Text("Send", color = Color.White) }
                    }
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Note (optional)") },
                        singleLine = true
                    )
                    if (proofUris.isNotEmpty()) {
                        Text("${proofUris.size} proof(s) attached", fontSize = 11.sp, color = IndBlue)
                    }
                    Text(
                        if (kind == LoanLedgerKind.ADDITIONAL) {
                            "$leftLabel adds to the pending balance after the other party approves."
                        } else {
                            "$rightLabel reduces pending balance after the other party approves (max $currencySymbol${"%,.0f".format(outstanding)}). Reaching ${currencySymbol}0 automatically closes the record."
                        },
                        fontSize = 11.sp,
                        color = IndTextSecondary
                    )
                }
            }
        }
    }
    }

    // Confirmation dialogs
    if (showDeleteParentDialog) {
        val isDeclined = loan.status == LoanApprovalStatus.REJECTED
        AlertDialog(
            onDismissRequest = { showDeleteParentDialog = false },
            title = { Text(if (isDeclined) "Delete Declined Record?" else "Delete Pending Record?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Are you sure you want to permanently delete this record of $currencySymbol${"%,.0f".format(loan.totalAmount)}? This cannot be undone.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.requestDeleteApproval(loan.id)
                        showDeleteParentDialog = false
                        onBack()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndRed)
                ) { Text("Delete", color = Color.White) }
            },
            dismissButton = { TextButton(onClick = { showDeleteParentDialog = false }) { Text("Cancel") } }
        )
    }

    if (showRequestMutualDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showRequestMutualDeleteDialog = false },
            title = { Text("Request Mutual Deletion?", fontWeight = FontWeight.Bold) },
            text = {
                Text("${loan.personName.ifBlank { "The other party" }} will receive a notification to confirm before this closed record is permanently deleted.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.requestClosedLoanDeletion(loan.id)
                        showRequestMutualDeleteDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndRed)
                ) { Text("Send Delete Request", color = Color.White) }
            },
            dismissButton = { TextButton(onClick = { showRequestMutualDeleteDialog = false }) { Text("Cancel") } }
        )
    }

    if (showConfirmMutualDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmMutualDeleteDialog = false },
            title = { Text("Confirm Permanent Deletion?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Confirming will permanently delete this closed record of $currencySymbol${"%,.0f".format(loan.totalAmount)} for both parties.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.confirmClosedLoanDeletion(loan.id)
                        showConfirmMutualDeleteDialog = false
                        onBack()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndRed)
                ) { Text("Confirm Delete", color = Color.White) }
            },
            dismissButton = { TextButton(onClick = { showConfirmMutualDeleteDialog = false }) { Text("Cancel") } }
        )
    }

    pendingWithdrawEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingWithdrawEntry = null },
            title = { Text("Withdraw Pending Payment?", fontWeight = FontWeight.Bold) },
            text = { Text("Withdraw your pending payment of $currencySymbol${"%,.0f".format(entry.amount)}?") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.withdrawPendingLedgerEntry(entry.id)
                        pendingWithdrawEntry = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndRed)
                ) { Text("Withdraw", color = Color.White) }
            },
            dismissButton = { TextButton(onClick = { pendingWithdrawEntry = null }) { Text("Cancel") } }
        )
    }

    pendingDeleteEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDeleteEntry = null },
            title = { Text("Delete Payment Entry?", fontWeight = FontWeight.Bold) },
            text = { Text("Delete $currencySymbol${"%,.0f".format(entry.amount)}? This cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteLedgerEntry(entry.id)
                        pendingDeleteEntry = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndRed)
                ) { Text("Delete", color = Color.White) }
            },
            dismissButton = { TextButton(onClick = { pendingDeleteEntry = null }) { Text("Cancel") } }
        )
    }

    editing?.let { entry ->
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(if (LoanLedgerMath.countsTowardBalance(entry.status)) "Propose a change" else "Edit payment", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (LoanLedgerMath.countsTowardBalance(entry.status)) {
                        Text(
                            "The balance keeps $currencySymbol${"%,.0f".format(entry.amount)} until the other party approves.",
                            fontSize = 12.sp,
                            color = IndTextSecondary
                        )
                    }
                    OutlinedTextField(value = editAmount, onValueChange = { editAmount = it }, label = { Text("Amount") })
                    OutlinedTextField(value = editNotes, onValueChange = { editNotes = it }, label = { Text("Note") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    val amount = editAmount.toDoubleOrNull() ?: return@Button
                    viewModel.editLedgerEntry(entry.id, amount, editNotes, null)
                    editing = null
                }) { Text("Send") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LedgerBubble(
    entry: LoanLedgerEntry,
    loan: LoanTransaction,
    currencySymbol: String,
    myPhone: String,
    activeUserId: String,
    onApprove: () -> Unit,
    onDecline: () -> Unit,
    onWithdraw: () -> Unit,
    onApproveChange: () -> Unit,
    onDeclineChange: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onOpenProof: (String) -> Unit
) {
    val increase = entry.kind == LoanLedgerKind.ADDITIONAL
    val isParticipant = LoanPartyAuth.isParticipant(loan, myPhone, activeUserId)
    val isProposer = LoanPartyAuth.isEntryProposer(entry, loan, myPhone, activeUserId)
    val isOther = isParticipant && !isProposer
    val pending = LoanLedgerMath.isPending(entry.status)
    val approved = LoanLedgerMath.countsTowardBalance(entry.status)
    val canDelete = (entry.status == LoanApprovalStatus.REJECTED && isParticipant)
    val canEdit = isProposer && loan.status != LoanApprovalStatus.SETTLED &&
        loan.status != LoanApprovalStatus.PENDING_SETTLEMENT &&
        (pending || approved)
    val bubbleColor = when {
        entry.status == LoanApprovalStatus.REJECTED -> Color(0xFFF3F4F6)
        increase -> Color(0xFFFFF7ED)
        else -> Color(0xFFECFDF3)
    }
    val align = if (increase) Alignment.Start else Alignment.End
    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = align) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = bubbleColor,
            modifier = Modifier.widthIn(min = 190.dp, max = 340.dp).fillMaxWidth(0.88f)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (increase) {
                            if (loan.type == LoanType.LENT || loan.type == LoanType.GIVEN) "Lent more" else "Borrowed more"
                        } else {
                            if (loan.type == LoanType.LENT || loan.type == LoanType.GIVEN) "Partial Return" else "Partial Payment"
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (increase) Color(0xFFC2410C) else IndGreenDark
                    )
                    Text(
                        text = if (isProposer) "Added by You" else "Added by ${loan.personName.ifBlank { "Other Party" }}",
                        fontSize = 10.sp,
                        color = IndTextSecondary
                    )
                }
                Text(
                    "$currencySymbol${"%,.0f".format(entry.amount)}",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp,
                    color = IndTextPrimary
                )
                if (entry.amendmentPending && entry.proposedAmount > 0.0) {
                    Text(
                        "Proposed $currencySymbol${"%,.0f".format(entry.proposedAmount)} · balance unchanged",
                        fontSize = 11.sp,
                        color = Color(0xFFD97706),
                        softWrap = true
                    )
                }
                if (entry.notes.isNotBlank()) {
                    Text(
                        entry.notes,
                        fontSize = 12.sp,
                        color = IndTextSecondary,
                        lineHeight = 16.sp,
                        softWrap = true
                    )
                }
                Text(
                    when {
                        entry.status == LoanApprovalStatus.REJECTED -> "Declined"
                        entry.amendmentPending -> "Change pending confirmation"
                        pending && isProposer -> "Pending for Approval · Waiting for ${loan.personName.ifBlank { "other party" }}"
                        pending && isOther -> "Pending for Approval · Action needed"
                        else -> "Approved · Balance updated"
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = when {
                        entry.status == LoanApprovalStatus.REJECTED -> IndRed
                        pending -> Color(0xFFD97706)
                        else -> IndGreenDark
                    }
                )
                val proofs = entry.proofPaths.lineSequence().filter { it.isNotBlank() }.toList()
                proofs.forEachIndexed { index, path ->
                    TextButton(onClick = { onOpenProof(path) }, contentPadding = PaddingValues(0.dp)) {
                        Text("Proof ${index + 1}", fontSize = 11.sp, color = IndBlue)
                    }
                }
                Text(
                    SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault()).format(Date(entry.createdAt)),
                    fontSize = 10.sp,
                    color = IndTextSecondary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (pending && isOther) {
                        OutlinedButton(
                            onClick = onDecline,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = IndRed),
                            modifier = Modifier.height(32.dp).testTag("entry_decline_button_${entry.id}"),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text("Decline", fontSize = 11.sp)
                        }
                        Button(
                            onClick = onApprove,
                            modifier = Modifier.height(32.dp).testTag("entry_approve_button_${entry.id}"),
                            colors = ButtonDefaults.buttonColors(containerColor = IndGreen),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text("Approve", fontSize = 11.sp, color = Color.White)
                        }
                    }
                    if (pending && isProposer) {
                        OutlinedButton(
                            onClick = onWithdraw,
                            modifier = Modifier.height(32.dp).testTag("entry_withdraw_button_${entry.id}"),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text("Withdraw", fontSize = 11.sp)
                        }
                    }
                    if (entry.amendmentPending && isOther) {
                        OutlinedButton(onClick = onDeclineChange, modifier = Modifier.height(32.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text("Decline", fontSize = 11.sp)
                        }
                        Button(onClick = onApproveChange, modifier = Modifier.height(32.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text("Approve", fontSize = 11.sp)
                        }
                    }
                    if (entry.amendmentPending && isProposer) {
                        OutlinedButton(onClick = onDeclineChange, modifier = Modifier.height(32.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text("Withdraw", fontSize = 11.sp)
                        }
                    }
                    if (canEdit) {
                        TextButton(onClick = onEdit, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Edit", fontSize = 11.sp) }
                    }
                    if (canDelete) {
                        TextButton(onClick = onDelete, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Delete", fontSize = 11.sp, color = IndRed) }
                    }
                }
            }
        }
    }
}

private fun openProof(context: android.content.Context, path: String) {
    try {
        val file = File(path)
        if (!file.exists()) return
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, if (path.endsWith(".pdf", true)) "application/pdf" else "image/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
    }
}
