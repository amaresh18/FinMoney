package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.People
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.MonthlyFinanceSummary
import com.example.data.repository.FinMoneyRepository
import com.example.ui.FinMoneyViewModel
import com.example.ui.analytics.AnalyticsAccountIntelligenceEngine
import com.example.ui.analytics.AnalyticsAccountsAndP2pSectionCard
import com.example.ui.analytics.AnalyticsMetricsEngine
import com.example.ui.theme.*

/**
 * Dedicated full-screen Accounts, Cards & Peer-to-Peer hub accessible from the bottom footer menu.
 * Every Bank Account, Credit/Debit Card, and Peer displays both Credit and Debit transactions,
 * and allows inline reassignment between Account, Credit Card, Debit Card, and Peer to Peer.
 */
@Composable
fun AccountsScreen(
    viewModel: FinMoneyViewModel,
    onBackToDashboard: () -> Unit,
    onOpenTransaction: ((com.example.ui.analytics.InstrumentTxItem) -> Unit)? = null
) {
    val month by viewModel.analyticsMonth.collectAsStateWithLifecycle()
    val year by viewModel.analyticsYear.collectAsStateWithLifecycle()
    val currencySymbol by viewModel.currencySymbol.collectAsStateWithLifecycle()
    val isPrivacyVisible by viewModel.isFinancialSafetyVisible.collectAsStateWithLifecycle()
    val summaryRaw by viewModel.analyticsMonthlySummary.collectAsStateWithLifecycle()
    val summary = summaryRaw ?: MonthlyFinanceSummary()
    val reconciliation by viewModel.analyticsReconciliation.collectAsStateWithLifecycle()
    val bankTransactions by viewModel.bankTransactions.collectAsStateWithLifecycle()
    val analyticsPeriodDebits by viewModel.analyticsDebits.collectAsStateWithLifecycle()
    val analyticsCustomDateRange by viewModel.analyticsCustomDateRange.collectAsStateWithLifecycle()
    val selectedSpecificDay by viewModel.analyticsSelectedSpecificDay.collectAsStateWithLifecycle()
    val selectedStartDay by viewModel.analyticsSelectedStartDay.collectAsStateWithLifecycle()
    val selectedEndDay by viewModel.analyticsSelectedEndDay.collectAsStateWithLifecycle()
    val activeUserProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val isAiCleanupRunning by viewModel.isAiCleanupRunning.collectAsStateWithLifecycle()
    val excludedInstrumentKeys by viewModel.excludedInstrumentKeys.collectAsStateWithLifecycle()
    val allKnownInstrumentsOverview by viewModel.allKnownInstrumentsOverview.collectAsStateWithLifecycle()

    val bankBalances = remember(reconciliation) {
        val recon = reconciliation
        if (recon != null && recon.bankBalancesJson.isNotBlank() && recon.bankBalancesJson != "[]") {
            FinMoneyRepository.parseBankBalances(recon.bankBalancesJson)
        } else {
            emptyList()
        }
    }

    val overview = remember(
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

    val monthLabel = remember(month, year) { "${FinMoneyViewModel.getMonthName(month)} $year" }
    val horizontalPad = AppTheme.dimensions.screenHorizontal

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(IndBackground)
            .testTag("accounts_screen_list"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(bottom = 108.dp)
    ) {
        // Full-bleed Midnight Hero Header with Month Switcher & Balanced Summary Tiles
        item(key = "accounts_hero") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.linearGradient(MidnightHeroGradient))
                    .statusBarsPadding()
                    .padding(horizontal = horizontalPad, vertical = 18.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 840.dp)
                        .align(Alignment.Center),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Accounts",
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.4).sp
                                ),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Banks, cards & peer transfers",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                                color = Color.White.copy(alpha = 0.76f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Surface(
                            onClick = { viewModel.runAiCleanupForExistingData(month, year) },
                            enabled = !isAiCleanupRunning,
                            shape = RoundedCornerShape(999.dp),
                            color = Color.White.copy(alpha = 0.14f),
                            border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.28f)),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("accounts_ai_clean_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isAiCleanupRunning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        color = Color.White,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.AutoAwesome,
                                        contentDescription = "AI clean existing transactions",
                                        tint = Color(0xFF6EE7B7),
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                Text(
                                    text = if (isAiCleanupRunning) "Cleaning..." else "AI Clean",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    // Period switcher bar
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.White.copy(alpha = 0.10f),
                        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.18f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { viewModel.previousAnalyticsMonth() },
                                modifier = Modifier.testTag("accounts_prev_month")
                            ) {
                                Icon(Icons.Filled.ChevronLeft, contentDescription = "Previous month", tint = Color.White)
                            }
                            Text(
                                text = monthLabel,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White
                            )
                            IconButton(
                                onClick = { viewModel.nextAnalyticsMonth() },
                                modifier = Modifier.testTag("accounts_next_month")
                            ) {
                                Icon(Icons.Filled.ChevronRight, contentDescription = "Next month", tint = Color.White)
                            }
                        }
                    }

                    // Equal-height 3-column summary tiles with tabular numerals
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AccountsHeroMiniTile(
                            icon = Icons.Filled.AccountBalance,
                            label = "Accounts",
                            count = overview.bankAccounts.size,
                            topValue = "+${formatCompactOrMask(overview.totalAccountCredits, currencySymbol, isPrivacyVisible)}",
                            bottomValue = "-${formatCompactOrMask(overview.totalAccountDebits, currencySymbol, isPrivacyVisible)}",
                            topColor = Color(0xFF6EE7B7),
                            bottomColor = Color(0xFFFCA5A5),
                            modifier = Modifier.weight(1f)
                        )
                        AccountsHeroMiniTile(
                            icon = Icons.Filled.CreditCard,
                            label = "Cards",
                            count = overview.cards.size,
                            topValue = formatCompactOrMask(overview.totalCardSpend, currencySymbol, isPrivacyVisible),
                            bottomValue = "Spend",
                            topColor = Color.White,
                            bottomColor = Color.White.copy(alpha = 0.72f),
                            modifier = Modifier.weight(1f)
                        )
                        AccountsHeroMiniTile(
                            icon = Icons.Filled.People,
                            label = "P2P",
                            count = overview.p2pTransfers.size,
                            topValue = "+${formatCompactOrMask(overview.totalP2pReceived, currencySymbol, isPrivacyVisible)}",
                            bottomValue = "-${formatCompactOrMask(overview.totalP2pSent, currencySymbol, isPrivacyVisible)}",
                            topColor = Color(0xFF6EE7B7),
                            bottomColor = Color(0xFFFCA5A5),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Interactive Accounts / Cards / P2P hub with Credit & Debit drill-down, edit navigation & source reassignment
        item(key = "accounts_hub_section") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPad),
                contentAlignment = Alignment.Center
            ) {
                Box(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                    AnalyticsAccountsAndP2pSectionCard(
                        overview = overview,
                        currencySymbol = currencySymbol,
                        isPrivacyVisible = isPrivacyVisible,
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
                        onOpenTransaction = onOpenTransaction
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountsHeroMiniTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    count: Int,
    topValue: String,
    bottomValue: String,
    topColor: Color,
    bottomColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.White.copy(alpha = 0.10f),
        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.16f)),
        modifier = modifier.heightIn(min = 82.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "$count",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = Color.White.copy(alpha = 0.65f)
                )
            }
            Text(
                text = topValue,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = topColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = bottomValue,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum"
                ),
                color = bottomColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatCompactOrMask(amount: Double, currencySymbol: String, visible: Boolean): String =
    if (!visible) "$currencySymbol•••" else AnalyticsMetricsEngine.formatCompactCurrency(amount, currencySymbol)
