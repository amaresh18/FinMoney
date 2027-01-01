package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Savings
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
import androidx.compose.ui.window.DialogProperties
import com.example.learning.DueItemType
import com.example.learning.DuePaymentMatchCandidate
import com.example.learning.DuePaymentMatchPrompt
import com.example.ui.theme.AppTheme
import java.text.DecimalFormat
import kotlin.math.abs

/**
 * Axio-style, Apple-sleek confirmation dialog:
 * When approving an incoming debit or credit alert that matches one or more planned
 * recurring/due expenses, recurring/planned incomes, or active loans, asks the user
 * cleanly (e.g., "Is this your recurring Chit payment?") before settling & linking it.
 */
@Composable
fun DuePaymentMatchPromptDialog(
    prompt: DuePaymentMatchPrompt,
    currencySymbol: String = "₹",
    onConfirmSettle: (DuePaymentMatchCandidate) -> Unit,
    onRejectKeepSeparate: () -> Unit,
    onDismiss: () -> Unit
) {
    val tx = prompt.transaction
    val candidates = prompt.candidates.ifEmpty { listOf(prompt.candidate) }
    var selectedCandidateId by remember(prompt.transaction.id, candidates) {
        mutableStateOf(candidates.first().id)
    }
    val selectedCandidate = candidates.firstOrNull { it.id == selectedCandidateId } ?: candidates.first()
    val isCredit = tx.type.trim().uppercase() in setOf("CREDIT", "CR", "INCOME", "REFUND", "CASHBACK", "DEPOSIT")

    val amountFormatter = remember { DecimalFormat("#,##0.##") }
    val txAmountFormatted = "$currencySymbol${amountFormatter.format(tx.amount)}"
    val accentColor = if (isCredit) Color(0xFF16A34A) else Color(0xFFDC2626)
    val accentContainer = if (isCredit) Color(0xFF16A34A).copy(alpha = 0.11f) else Color(0xFFDC2626).copy(alpha = 0.10f)
    val recurringPillBg = Color(0xFF0A84FF).copy(alpha = 0.11f)
    val recurringPillFg = Color(0xFF0066CC)

    val dialogTitle = when {
        selectedCandidate.itemType == DueItemType.DUE_EXPENSE && selectedCandidate.isRecurring ->
            "Recurring ${selectedCandidate.title}?"
        selectedCandidate.itemType == DueItemType.PENDING_INCOME && selectedCandidate.isRecurring ->
            "Recurring ${selectedCandidate.title}?"
        selectedCandidate.itemType == DueItemType.DUE_EXPENSE ->
            "Payment for ${selectedCandidate.title}?"
        selectedCandidate.itemType == DueItemType.PENDING_INCOME ->
            "Received ${selectedCandidate.title}?"
        selectedCandidate.itemType == DueItemType.LENT_MONEY_RECOVERY ->
            "Lent Money Received?"
        else -> "Loan Repayment?"
    }

    val questionText = when {
        selectedCandidate.itemType == DueItemType.DUE_EXPENSE && selectedCandidate.isRecurring ->
            "Is this $txAmountFormatted debit your recurring ${selectedCandidate.title}?"
        selectedCandidate.itemType == DueItemType.PENDING_INCOME && selectedCandidate.isRecurring ->
            "Is this $txAmountFormatted credit your recurring ${selectedCandidate.title}?"
        selectedCandidate.itemType == DueItemType.DUE_EXPENSE ->
            "Is this $txAmountFormatted debit payment for your due expense '${selectedCandidate.title}'?"
        selectedCandidate.itemType == DueItemType.PENDING_INCOME ->
            "Is this $txAmountFormatted credit for your planned income '${selectedCandidate.title}'?"
        selectedCandidate.itemType == DueItemType.LENT_MONEY_RECOVERY ->
            "Did ${selectedCandidate.personOrCategoryName} repay your lent money of $txAmountFormatted?"
        else ->
            "Is this $txAmountFormatted payment towards your loan from ${selectedCandidate.personOrCategoryName}?"
    }

    val confirmLabel = when (selectedCandidate.itemType) {
        DueItemType.PENDING_INCOME -> "Mark Received"
        DueItemType.LENT_MONEY_RECOVERY -> "Mark Settled"
        DueItemType.BORROWED_MONEY_REPAY -> "Mark Repaid"
        DueItemType.DUE_EXPENSE -> "Mark Paid"
    }

    val subtitleText = when {
        candidates.size > 1 -> "${candidates.size} matching planned items found"
        selectedCandidate.matchReason.isNotBlank() -> selectedCandidate.matchReason
        else -> "Matching planned entry detected"
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = AppTheme.colors.surface,
                border = BorderStroke(0.5.dp, AppTheme.colors.border.copy(alpha = 0.7f)),
                shadowElevation = 12.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .testTag("due_payment_match_prompt_dialog")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(accentContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when {
                                selectedCandidate.isRecurring -> Icons.Default.Repeat
                                isCredit -> Icons.Default.Savings
                                else -> Icons.AutoMirrored.Filled.ReceiptLong
                            },
                            contentDescription = if (isCredit) "Matching income" else "Matching expense",
                            tint = accentColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = dialogTitle,
                            style = AppTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = (-0.2).sp
                            ),
                            color = AppTheme.colors.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subtitleText,
                            style = AppTheme.typography.caption,
                            color = AppTheme.colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("due_match_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = AppTheme.colors.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Incoming alert summary card
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AppTheme.colors.background,
                    border = BorderStroke(0.5.dp, AppTheme.colors.border.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = if (isCredit) "INCOMING CREDIT" else "INCOMING DEBIT",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = accentColor,
                                letterSpacing = 0.6.sp
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = tx.merchant.ifBlank { tx.bankName }.ifBlank { "Bank Alert" },
                                style = AppTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = AppTheme.colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (tx.bankName.isNotBlank() && !tx.merchant.equals(tx.bankName, ignoreCase = true)) {
                                Text(
                                    text = tx.bankName,
                                    style = AppTheme.typography.caption,
                                    color = AppTheme.colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Text(
                            text = "${if (isCredit) "+" else "-"}$txAmountFormatted",
                            style = AppTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = accentColor
                        )
                    }
                }

                // Natural question prompt
                Text(
                    text = questionText,
                    style = AppTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Medium,
                        lineHeight = 20.sp
                    ),
                    color = AppTheme.colors.textPrimary,
                    modifier = Modifier.testTag("due_match_question_text")
                )

                // Candidate list (inset-grouped, radio selectable when multiple)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = AppTheme.colors.background,
                    border = BorderStroke(0.5.dp, AppTheme.colors.border.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                    ) {
                        candidates.forEachIndexed { index, item ->
                            val isSelected = item.id == selectedCandidate.id
                            val itemAmountText = "$currencySymbol${amountFormatter.format(item.amount)}"
                            val hasDiff = abs(item.amount - tx.amount) > 2.0

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .background(
                                        if (isSelected) accentColor.copy(alpha = 0.06f) else Color.Transparent
                                    )
                                    .clickable { selectedCandidateId = item.id }
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                    .testTag("due_match_candidate_${item.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                    contentDescription = if (isSelected) "Selected" else "Not selected",
                                    tint = if (isSelected) accentColor else AppTheme.colors.textMuted,
                                    modifier = Modifier.size(20.dp)
                                )

                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = item.title,
                                            style = AppTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = AppTheme.colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (item.isRecurring) {
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = recurringPillBg
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Repeat,
                                                        contentDescription = null,
                                                        tint = recurringPillFg,
                                                        modifier = Modifier.size(10.dp)
                                                    )
                                                    Text(
                                                        text = "Recurring",
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = recurringPillFg
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    val metaParts = listOfNotNull(
                                        item.personOrCategoryName.takeIf { it.isNotBlank() },
                                        item.dateInfo.takeIf { it.isNotBlank() }
                                    ).joinToString(" · ")
                                    if (metaParts.isNotBlank()) {
                                        Text(
                                            text = metaParts,
                                            style = AppTheme.typography.caption,
                                            color = AppTheme.colors.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = itemAmountText,
                                        style = AppTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = AppTheme.colors.textPrimary
                                    )
                                    if (hasDiff) {
                                        Text(
                                            text = "Planned",
                                            fontSize = 10.sp,
                                            color = AppTheme.colors.textMuted
                                        )
                                    }
                                }
                            }

                            if (index < candidates.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 44.dp),
                                    thickness = 0.5.dp,
                                    color = AppTheme.colors.border.copy(alpha = 0.55f)
                                )
                            }
                        }
                    }
                }

                // Action buttons (both >= 48.dp touch target)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onRejectKeepSeparate,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, AppTheme.colors.border),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("due_match_keep_separate_button")
                    ) {
                        Text(
                            text = "Keep Separate",
                            style = AppTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                            color = AppTheme.colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Button(
                        onClick = { onConfirmSettle(selectedCandidate) },
                        colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1.25f)
                            .heightIn(min = 48.dp)
                            .testTag("due_match_confirm_settle_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = Color.White
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = confirmLabel,
                            style = AppTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                }
            }
        }
    }
}
