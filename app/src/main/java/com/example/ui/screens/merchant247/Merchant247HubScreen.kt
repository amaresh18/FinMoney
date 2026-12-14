package com.example.ui.screens.merchant247

import android.app.Application
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.merchant247.Merchant247ServiceType
import com.example.merchant247.Merchant247TransactionRecord
import com.example.merchant247.Merchant247TxStatus
import com.example.merchant247.Merchant247UiState
import com.example.merchant247.Merchant247ViewModel
import com.example.ui.theme.IndAmber
import com.example.ui.theme.IndAmberLight
import com.example.ui.theme.IndBlue
import com.example.ui.theme.IndBlueLight
import com.example.ui.theme.IndBorder
import com.example.ui.theme.IndGreen
import com.example.ui.theme.IndGreenDark
import com.example.ui.theme.IndGreenLight
import com.example.ui.theme.IndPurple
import com.example.ui.theme.IndPurpleLight
import com.example.ui.theme.IndRed
import com.example.ui.theme.IndRedDark
import com.example.ui.theme.IndRedLight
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
import java.util.Locale

@Composable
fun Merchant247HubScreen(
    modifier: Modifier = Modifier,
    viewModel: Merchant247ViewModel = viewModel(
        factory = Merchant247ViewModel.Factory(LocalContext.current.applicationContext as Application)
    )
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val transactions by viewModel.trackedTransactions.collectAsStateWithLifecycle()

    BackHandler(enabled = uiState.activeService != null) {
        viewModel.closeService()
    }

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
                onDismissAlert = { viewModel.clearAlerts() }
            )
            return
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
            return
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
            return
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
                            title = "CIBIL Report",
                            subtitle = txId,
                            amount = uiState.cibilQuote?.totalDebitAmountRupees ?: 0.0,
                            status = Merchant247TxStatus.PENDING,
                            transactionId = txId
                        )
                    )
                },
                onDismissAlert = { viewModel.clearAlerts() }
            )
            return
        }
        null -> Unit
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("m247_hub_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Merchant247WalletHeroCard(
                uiState = uiState,
                onRefreshWallet = { viewModel.refreshWalletBalance() }
            )
        }

        if (!uiState.isConfigured) {
            item {
                Merchant247SetupNoticeCard(missingHints = uiState.missingConfigHints)
            }
        }

        item {
            Merchant247FeedbackBanners(
                errorMessage = uiState.errorMessage,
                bannerMessage = uiState.bannerMessage,
                onDismiss = { viewModel.clearAlerts() }
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.m247_assigned_services_heading),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = IndTextPrimary
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = IndGreenLight
                ) {
                    Text(
                        text = "4 Active",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = IndGreenDark,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }

        // 2x2 grid of assigned Merchant247 services
        val servicePairs = Merchant247ServiceType.entries.chunked(2)
        items(servicePairs) { rowServices ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                rowServices.forEach { service ->
                    Merchant247ServiceCard(
                        service = service,
                        onClick = { viewModel.openService(service) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (rowServices.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }

        item {
            Text(
                text = stringResource(R.string.m247_recent_transactions_heading),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = IndTextPrimary,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (transactions.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, IndBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ReceiptLong,
                            contentDescription = null,
                            tint = IndTextSecondary,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = "No Merchant247 transactions yet",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = IndTextPrimary
                        )
                        Text(
                            text = "Bill payments, mobile recharges, and CIBIL fetches will appear here with 1-tap status polling.",
                            style = MaterialTheme.typography.bodySmall,
                            color = IndTextSecondary
                        )
                    }
                }
            }
        } else {
            items(transactions, key = { it.id }) { record ->
                Merchant247TransactionCard(
                    record = record,
                    isLoading = uiState.isLoading,
                    onCheckStatus = { viewModel.pollTransactionStatus(record) }
                )
            }
        }

        item {
            Spacer(modifier = Modifier.height(84.dp))
        }
    }
}

@Composable
private fun Merchant247WalletHeroCard(
    uiState: Merchant247UiState,
    onRefreshWallet: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(MidnightHeroGradient))
            .padding(20.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.m247_hub_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = stringResource(R.string.m247_hub_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                }
                if (uiState.isConfigured) {
                    IconButton(
                        onClick = onRefreshWallet,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("m247_refresh_wallet_btn")
                    ) {
                        if (uiState.isWalletLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.m247_refresh),
                                tint = Color.White
                            )
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))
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
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccountBalanceWallet,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Partner Wallet Balance",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.75f)
                            )
                            Text(
                                text = when {
                                    uiState.walletBalance != null -> "₹${uiState.walletBalance.availableBalance}"
                                    uiState.isConfigured -> "Tap refresh to fetch live balance"
                                    else -> "Not Connected"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (uiState.isConfigured) IndGreen else IndAmber
                    ) {
                        Text(
                            text = when {
                                uiState.isBackendProxyMode -> "Proxy Live"
                                uiState.isConfigured -> "Direct Live"
                                else -> "Setup Needed"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Merchant247SetupNoticeCard(missingHints: List<String>) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("m247_setup_notice"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = IndAmberLight),
        border = BorderStroke(1.dp, IndAmber.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Default.Security,
                contentDescription = null,
                tint = IndAmber,
                modifier = Modifier.size(22.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.m247_setup_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = IndTextPrimary
                )
                Text(
                    text = stringResource(R.string.m247_setup_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = IndTextSecondary
                )
                if (missingHints.isNotEmpty()) {
                    Text(
                        text = "Missing keys: ${missingHints.joinToString(", ")}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = IndTextPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun Merchant247ServiceCard(
    service: Merchant247ServiceType,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (icon, tint, containerBg) = serviceVisualStyle(service)
    val isCharge = service.pricingMode.equals("Charge", ignoreCase = true)

    Card(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .testTag("m247_service_${service.id}"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, IndBorder)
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
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(containerBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = service.title,
                        tint = tint,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isCharge) IndAmberLight else IndGreenLight
                ) {
                    Text(
                        text = service.pricingMode,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isCharge) IndAmber else IndGreenDark,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = service.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = IndTextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = service.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = IndTextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Open",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = IndBlue
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    tint = IndBlue,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

private fun serviceVisualStyle(service: Merchant247ServiceType): Triple<ImageVector, Color, Color> =
    when (service) {
        Merchant247ServiceType.BBPS -> Triple(Icons.Default.ReceiptLong, IndBlue, IndBlueLight)
        Merchant247ServiceType.HIGH_COMMISSION_BBPS -> Triple(Icons.Default.Bolt, IndGreen, IndGreenLight)
        Merchant247ServiceType.MOBILE_RECHARGE -> Triple(Icons.Default.PhoneAndroid, IndPurple, IndPurpleLight)
        Merchant247ServiceType.CIBIL_REPORT -> Triple(Icons.Default.Assessment, IndAmber, IndAmberLight)
    }

@Composable
private fun Merchant247TransactionCard(
    record: Merchant247TransactionRecord,
    isLoading: Boolean,
    onCheckStatus: () -> Unit
) {
    val (bg, fg) = statusColors(record.status)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("m247_tx_${record.id}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, IndBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = record.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = IndTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = record.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = IndTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = String.format(Locale.US, "₹%.2f", record.amount),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = IndTextPrimary
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = bg
                    ) {
                        Text(
                            text = record.status.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = fg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            if (record.message.isNotBlank()) {
                Text(
                    text = record.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = IndTextSecondary
                )
            }

            OutlinedButton(
                onClick = onCheckStatus,
                enabled = !isLoading,
                shape = RoundedCornerShape(12.dp),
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
                Text(text = stringResource(R.string.m247_check_status))
            }
        }
    }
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
