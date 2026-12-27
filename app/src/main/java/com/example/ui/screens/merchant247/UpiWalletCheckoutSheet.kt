package com.example.ui.screens.merchant247

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.merchant247.PendingProviderPayment
import com.example.merchant247.UpiCallbackResult
import com.example.merchant247.UpiCheckoutStage
import com.example.merchant247.UpiWalletCheckoutSession
import com.example.ui.theme.IndAmber
import com.example.ui.theme.IndBlue
import com.example.ui.theme.IndBlueLight
import com.example.ui.theme.IndBorder
import com.example.ui.theme.IndGreen
import com.example.ui.theme.IndGreenDark
import com.example.ui.theme.IndGreenLight
import com.example.ui.theme.IndNavyHeader
import com.example.ui.theme.IndRed
import com.example.ui.theme.IndRedLight
import com.example.ui.theme.IndSurface
import com.example.ui.theme.IndTextPrimary
import com.example.ui.theme.IndTextSecondary
import java.util.Locale

private val TOP_UP_EXTRA_PRESETS = listOf(0, 100, 200, 500)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpiWalletCheckoutSheet(
    session: UpiWalletCheckoutSession,
    onSelectTopUpAmount: (Double) -> Unit,
    onPayWithRazorpay: () -> Unit,
    onRetryVerification: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isBusyStage = session.stage == UpiCheckoutStage.LAUNCHING_UPI_APP ||
        session.stage == UpiCheckoutStage.VERIFYING_WALLET ||
        session.stage == UpiCheckoutStage.COMPLETING_PROVIDER_PAYMENT

    ModalBottomSheet(
        onDismissRequest = { if (!isBusyStage) onDismiss() },
        sheetState = sheetState,
        containerColor = IndSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        modifier = Modifier.testTag("m247_upi_checkout_sheet")
    ) {
        UpiWalletCheckoutSheetContent(
            session = session,
            isBusyStage = isBusyStage,
            onSelectTopUpAmount = onSelectTopUpAmount,
            onPayWithRazorpay = onPayWithRazorpay,
            onRetryVerification = onRetryVerification,
            onDismiss = onDismiss
        )
    }
}

@Composable
fun UpiWalletCheckoutSheetContent(
    session: UpiWalletCheckoutSession,
    isBusyStage: Boolean,
    onSelectTopUpAmount: (Double) -> Unit,
    onPayWithRazorpay: () -> Unit,
    onRetryVerification: () -> Unit,
    onDismiss: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Sheet Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    OriginalBrandImageBadge(
                        name = session.pendingPayment.brandName,
                        categoryHint = session.pendingPayment.categoryHint,
                        logoUrl = session.pendingPayment.logoUrl,
                        size = 44.dp
                    )
                    Column {
                        Text(
                            text = if (session.pendingPayment is PendingProviderPayment.WalletTopUpOnly) {
                                "Add Money via Razorpay"
                            } else {
                                "Pay via Razorpay & Auto-Complete"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = IndNavyHeader,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${session.pendingPayment.displayTitle} • ${session.pendingPayment.subtitle}",
                            style = MaterialTheme.typography.bodySmall,
                            color = IndTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    enabled = !isBusyStage,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("m247_upi_close_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close Razorpay checkout",
                        tint = IndTextSecondary
                    )
                }
            }

            // Wallet & Amount Breakdown Card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFFF6F9FF),
                border = BorderStroke(1.dp, IndBlue.copy(alpha = 0.22f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (session.pendingPayment !is PendingProviderPayment.WalletTopUpOnly) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Bill / Recharge Amount",
                                style = MaterialTheme.typography.bodySmall,
                                color = IndTextSecondary
                            )
                            Text(
                                text = formatRupees(session.pendingPayment.amount),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = IndTextPrimary
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccountBalanceWallet,
                                contentDescription = null,
                                tint = IndBlue,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "FinMoney Wallet Balance",
                                style = MaterialTheme.typography.bodySmall,
                                color = IndTextSecondary
                            )
                        }
                        Text(
                            text = formatRupees(session.currentWalletBalance),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (session.currentWalletBalance <= 0.0) IndAmber else IndGreenDark
                        )
                    }

                    HorizontalDivider(color = IndBorder, modifier = Modifier.padding(vertical = 2.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Top-Up Amount",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = IndNavyHeader
                            )
                            Text(
                                text = if (session.pendingPayment is PendingProviderPayment.WalletTopUpOnly) {
                                    "Credits directly for instant bills & recharges"
                                } else {
                                    "Funds wallet & completes payment automatically"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = IndGreenDark
                            )
                        }
                        Text(
                            text = formatRupees(session.selectedTopUpAmount),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = IndNavyHeader,
                            modifier = Modifier.testTag("m247_upi_topup_amount_text")
                        )
                    }
                }
            }

            // Extra Wallet Load Presets
            if (session.stage == UpiCheckoutStage.SELECTING_APP || session.stage == UpiCheckoutStage.FAILED) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    items(TOP_UP_EXTRA_PRESETS) { extra ->
                        val targetAmount = if (extra == 0) session.shortfallAmount else session.shortfallAmount + extra
                        val selected = kotlin.math.abs(session.selectedTopUpAmount - targetAmount) < 0.01
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectTopUpAmount(targetAmount) },
                            label = {
                                Text(
                                    text = if (extra == 0) {
                                        if (session.pendingPayment is PendingProviderPayment.WalletTopUpOnly) {
                                            formatRupees(targetAmount)
                                        } else {
                                            "Exact ${formatRupees(targetAmount)}"
                                        }
                                    } else {
                                        "+₹$extra (${formatRupees(targetAmount)})"
                                    },
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp
                                )
                            },
                            modifier = Modifier.testTag("m247_upi_preset_$extra")
                        )
                    }
                }
            }

            // Status / Error Banner
            session.statusMessage?.let { status ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = IndBlueLight,
                    border = BorderStroke(1.dp, IndBlue.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (isBusyStage) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = IndBlue,
                                strokeWidth = 2.2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = IndBlue,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = status,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = IndNavyHeader
                        )
                    }
                }
            }

            session.errorMessage?.let { err ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = IndRedLight,
                    border = BorderStroke(1.dp, IndRed.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("m247_upi_error_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = IndRed,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = IndRed
                        )
                    }
                }
            }

            // Flow Steps / Action Body by Stage
            when (session.stage) {
                UpiCheckoutStage.LAUNCHING_UPI_APP,
                UpiCheckoutStage.VERIFYING_WALLET,
                UpiCheckoutStage.COMPLETING_PROVIDER_PAYMENT -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CheckoutProgressRow(
                            stepLabel = "1. Razorpay Checkout Authorization",
                            done = session.stage != UpiCheckoutStage.LAUNCHING_UPI_APP,
                            active = session.stage == UpiCheckoutStage.LAUNCHING_UPI_APP
                        )
                        CheckoutProgressRow(
                            stepLabel = "2. Verify & Credit FinMoney Wallet",
                            done = session.stage == UpiCheckoutStage.COMPLETING_PROVIDER_PAYMENT,
                            active = session.stage == UpiCheckoutStage.VERIFYING_WALLET
                        )
                        if (session.pendingPayment !is PendingProviderPayment.WalletTopUpOnly) {
                            CheckoutProgressRow(
                                stepLabel = "3. Complete ${session.pendingPayment.displayTitle}",
                                done = false,
                                active = session.stage == UpiCheckoutStage.COMPLETING_PROVIDER_PAYMENT
                            )
                        }
                    }
                }

                UpiCheckoutStage.AWAITING_WALLET_SETTLEMENT -> {
                    val txSuccess = session.lastCallback as? UpiCallbackResult.Success
                    if (txSuccess != null) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = IndGreenLight,
                            border = BorderStroke(1.dp, IndGreen.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Razorpay Payment Confirmed",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = IndGreenDark
                                )
                                Text(
                                    text = "Ref / UTR: ${txSuccess.upiTxnId.ifBlank { txSuccess.txnRef }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IndTextPrimary
                                )
                                if (txSuccess.approvalRef.isNotBlank() && txSuccess.approvalRef != txSuccess.upiTxnId) {
                                    Text(
                                        text = "Approval Code: ${txSuccess.approvalRef}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = IndTextSecondary
                                    )
                                }
                            }
                        }
                    }

                    Button(
                        onClick = onRetryVerification,
                        colors = ButtonDefaults.buttonColors(containerColor = IndGreen),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("m247_upi_verify_retry_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (session.pendingPayment is PendingProviderPayment.WalletTopUpOnly) {
                                "Check Status & Refresh Balance"
                            } else {
                                "Check Status & Complete Payment"
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }

                    TextButton(
                        onClick = onPayWithRazorpay,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text("Open Razorpay Checkout Again", color = IndBlue, fontWeight = FontWeight.SemiBold)
                    }
                }

                UpiCheckoutStage.SELECTING_APP,
                UpiCheckoutStage.FAILED -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.White,
                        border = BorderStroke(1.2.dp, IndBlue.copy(alpha = 0.30f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("m247_razorpay_checkout_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(IndBlueLight)
                                    .border(1.dp, IndBlue.copy(alpha = 0.25f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CreditCard,
                                    contentDescription = "Razorpay Standard Checkout",
                                    tint = IndBlue,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Razorpay Standard Checkout",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = IndNavyHeader,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "UPI • Cards • NetBanking • Wallets",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IndTextSecondary
                                )
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = IndGreenLight
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.VerifiedUser,
                                            contentDescription = null,
                                            tint = IndGreenDark,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Text(
                                            text = "SECURED BY RAZORPAY",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = IndGreenDark
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (session.activeOrder != null) {
                        OutlinedButton(
                            onClick = onRetryVerification,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, IndGreen.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("m247_upi_check_pg_status_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                tint = IndGreenDark,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Already paid? Check Payment Status",
                                color = IndGreenDark,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        if (session.stage == UpiCheckoutStage.SELECTING_APP || session.stage == UpiCheckoutStage.FAILED) {
            HorizontalDivider(color = IndBorder)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(IndSurface)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onPayWithRazorpay,
                    colors = ButtonDefaults.buttonColors(containerColor = IndGreen),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("m247_upi_pay_cta_btn")
                ) {
                    Text(
                        text = "Pay ${formatRupees(session.selectedTopUpAmount)} via Razorpay",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = IndTextSecondary,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Secured by Razorpay • Auto-resumes bill payment",
                        style = MaterialTheme.typography.labelSmall,
                        color = IndTextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun CheckoutProgressRow(
    stepLabel: String,
    done: Boolean,
    active: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        when {
            done -> Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = IndGreen,
                modifier = Modifier.size(20.dp)
            )
            active -> CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = IndBlue,
                strokeWidth = 2.dp
            )
            else -> Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .border(1.5.dp, IndBorder, CircleShape)
            )
        }
        Text(
            text = stepLabel,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (active || done) FontWeight.Bold else FontWeight.Normal,
            color = if (active || done) IndNavyHeader else IndTextSecondary
        )
    }
}

private fun formatRupees(value: Double): String {
    val clean = value.coerceAtLeast(0.0)
    return if (kotlin.math.abs(clean - kotlin.math.round(clean)) < 0.005) {
        "₹${String.format(Locale.US, "%.0f", clean)}"
    } else {
        "₹${String.format(Locale.US, "%.2f", clean)}"
    }
}
