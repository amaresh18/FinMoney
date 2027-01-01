package com.example.ui.analytics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.components.BrandLogoView
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

enum class AccountsAndP2pSubTab(val shortLabel: String) {
    BANKS("Accounts"),
    CARDS("Cards"),
    P2P("P2P")
}

private sealed class ActiveInstrumentDrillDown {
    abstract val key: String
    data class Bank(val account: DetectedBankAccountSummary) : ActiveInstrumentDrillDown() {
        override val key: String get() = "bank:${account.key}"
    }
    data class Card(val card: DetectedCardSummary) : ActiveInstrumentDrillDown() {
        override val key: String get() = "card:${card.key}"
    }
    data class P2p(val person: DetectedP2pPersonSummary) : ActiveInstrumentDrillDown() {
        override val key: String get() = "p2p:${person.key}"
    }
}

private enum class DrillDownTxFilter(val label: String) {
    ALL("All"),
    DEBITS("Debits"),
    CREDITS("Credits")
}

private data class BankVisualPalette(
    val gradient: List<Color>,
    val accent: Color,
    val softBg: Color
)

private fun resolveBankVisualPalette(bankOrIssuer: String, isCreditCard: Boolean = true): BankVisualPalette {
    val lower = bankOrIssuer.lowercase(Locale.US)
    return when {
        lower.contains("hdfc") -> BankVisualPalette(
            gradient = listOf(Color(0xFF002F5F), Color(0xFF004C8F), Color(0xFF0F2D5C)),
            accent = Color(0xFFED1C24),
            softBg = Color(0xFFEAF2FF)
        )
        lower.contains("icici") -> BankVisualPalette(
            gradient = listOf(Color(0xFF6B1014), Color(0xFF9F1D22), Color(0xFFC2410C)),
            accent = Color(0xFFF97316),
            softBg = Color(0xFFFEF0EC)
        )
        lower.contains("sbi") || lower.contains("state bank") -> BankVisualPalette(
            gradient = listOf(Color(0xFF003B73), Color(0xFF0072BB), Color(0xFF0284C7)),
            accent = Color(0xFF38BDF8),
            softBg = Color(0xFFE6F4FF)
        )
        lower.contains("axis") -> BankVisualPalette(
            gradient = listOf(Color(0xFF5D0A2E), Color(0xFF97144D), Color(0xFFBE185D)),
            accent = Color(0xFFF43F5E),
            softBg = Color(0xFFFDECF2)
        )
        lower.contains("kotak") -> BankVisualPalette(
            gradient = listOf(Color(0xFF7F1D1D), Color(0xFFCC1721), Color(0xFF1E293B)),
            accent = Color(0xFFEF4444),
            softBg = Color(0xFFFEECEC)
        )
        lower.contains("idfc") -> BankVisualPalette(
            gradient = listOf(Color(0xFF4C0D19), Color(0xFF9E1B32), Color(0xFF7F1D1D)),
            accent = Color(0xFFF59E0B),
            softBg = Color(0xFFFDF0F2)
        )
        lower.contains("indusind") -> BankVisualPalette(
            gradient = listOf(Color(0xFF450A0E), Color(0xFF851419), Color(0xFF9A3412)),
            accent = Color(0xFFD97706),
            softBg = Color(0xFFFCF0EE)
        )
        lower.contains("amex") || lower.contains("american express") -> BankVisualPalette(
            gradient = listOf(Color(0xFF004B8D), Color(0xFF006FCF), Color(0xFF0EA5E9)),
            accent = Color(0xFF38BDF8),
            softBg = Color(0xFFE8F4FE)
        )
        lower.contains("yes bank") -> BankVisualPalette(
            gradient = listOf(Color(0xFF001E42), Color(0xFF003B7E), Color(0xFF1D4ED8)),
            accent = Color(0xFFEF4444),
            softBg = Color(0xFFEBF2FF)
        )
        lower.contains("bob") || lower.contains("baroda") -> BankVisualPalette(
            gradient = listOf(Color(0xFF9A3412), Color(0xFFF26522), Color(0xFFC2410C)),
            accent = Color(0xFFFB923C),
            softBg = Color(0xFFFFF1E8)
        )
        lower.contains("pnb") || lower.contains("punjab") -> BankVisualPalette(
            gradient = listOf(Color(0xFF6B0000), Color(0xFFA20000), Color(0xFF7F1D1D)),
            accent = Color(0xFFFACC15),
            softBg = Color(0xFFFEF2F2)
        )
        lower.contains("canara") -> BankVisualPalette(
            gradient = listOf(Color(0xFF003D6B), Color(0xFF005A9C), Color(0xFF0284C7)),
            accent = Color(0xFFFACC15),
            softBg = Color(0xFFE8F4FC)
        )
        lower.contains("onecard") -> BankVisualPalette(
            gradient = listOf(Color(0xFF0F172A), Color(0xFF1E293B), Color(0xFF334155)),
            accent = Color(0xFFFBBF24),
            softBg = Color(0xFFF1F5F9)
        )
        lower.contains("federal") -> BankVisualPalette(
            gradient = listOf(Color(0xFF00223B), Color(0xFF003D6B), Color(0xFF0E7490)),
            accent = Color(0xFFFBBF24),
            softBg = Color(0xFFEAF3FA)
        )
        lower.contains("rbl") -> BankVisualPalette(
            gradient = listOf(Color(0xFF172554), Color(0xFF1E40AF), Color(0xFF991B1B)),
            accent = Color(0xFFEF4444),
            softBg = Color(0xFFEEF2FF)
        )
        isCreditCard -> BankVisualPalette(
            gradient = listOf(Color(0xFF1E1B4B), Color(0xFF312E81), Color(0xFF4338CA)),
            accent = Color(0xFFA78BFA),
            softBg = Color(0xFFF1ECFE)
        )
        else -> BankVisualPalette(
            gradient = listOf(Color(0xFF0A162E), Color(0xFF133A7C), Color(0xFF1D4ED8)),
            accent = Color(0xFF38BDF8),
            softBg = Color(0xFFEAF1FF)
        )
    }
}

private val P2P_AVATAR_GRADIENTS = listOf(
    listOf(Color(0xFF059669), Color(0xFF0D9488)),
    listOf(Color(0xFF2563EB), Color(0xFF4F46E5)),
    listOf(Color(0xFF9333EA), Color(0xFFDB2777)),
    listOf(Color(0xFFD97706), Color(0xFFEA580C)),
    listOf(Color(0xFF0284C7), Color(0xFF0369A1))
)

private fun resolveUpiAppBrandForHandle(upiHandle: String): String? {
    val handle = upiHandle.lowercase(Locale.US)
    return when {
        handle.contains("@okaxis") || handle.contains("@okhdfcbank") ||
            handle.contains("@okicici") || handle.contains("@oksbi") -> "Google Pay"
        handle.contains("@ybl") || handle.contains("@ibl") || handle.contains("@axl") -> "PhonePe"
        handle.contains("@paytm") || handle.contains("@ptsbi") ||
            handle.contains("@ptaxis") || handle.contains("@pthdfc") || handle.contains("@ptyes") -> "Paytm"
        handle.contains("@apl") || handle.contains("@rapl") -> "Amazon Pay"
        else -> null
    }
}

@Composable
fun AnalyticsAccountsAndP2pSectionCard(
    overview: AnalyticsAccountsAndP2pOverview,
    currencySymbol: String,
    isPrivacyVisible: Boolean,
    pickerOverview: AnalyticsAccountsAndP2pOverview = overview,
    onReassignTransaction: ((InstrumentTxItem, TransactionInstrumentType, String, String) -> Unit)? = null,
    onSaveStartingBalance: ((TransactionInstrumentType, String, String, String, Double?) -> Unit)? = null,
    onRenameOrReclassifyEntity: ((oldType: TransactionInstrumentType, oldName: String, oldLast4: String, newType: TransactionInstrumentType, newName: String, newLast4: String, affectedTransactions: List<InstrumentTxItem>) -> Unit)? = null,
    onRemoveEntity: ((type: TransactionInstrumentType, name: String, last4: String) -> Unit)? = null,
    onOpenTransaction: ((InstrumentTxItem) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var activeSubTab by remember {
        mutableStateOf(
            when {
                overview.cards.isNotEmpty() && overview.bankAccounts.isEmpty() -> AccountsAndP2pSubTab.CARDS
                else -> AccountsAndP2pSubTab.BANKS
            }
        )
    }
    var drillDownKey by remember { mutableStateOf<String?>(null) }

    val resolvedDrillDown: ActiveInstrumentDrillDown? = remember(drillDownKey, overview) {
        val key = drillDownKey ?: return@remember null
        when {
            key.startsWith("bank:") -> {
                val rawKey = key.removePrefix("bank:")
                overview.bankAccounts.firstOrNull { it.key == rawKey }?.let { ActiveInstrumentDrillDown.Bank(it) }
            }
            key.startsWith("card:") -> {
                val rawKey = key.removePrefix("card:")
                overview.cards.firstOrNull { it.key == rawKey }?.let { ActiveInstrumentDrillDown.Card(it) }
            }
            key.startsWith("p2p:") -> {
                val rawKey = key.removePrefix("p2p:")
                overview.p2pTransfers.firstOrNull { it.key == rawKey }?.let { ActiveInstrumentDrillDown.P2p(it) }
            }
            else -> null
        }
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = IndSurface,
        border = BorderStroke(0.5.dp, Color(0xFFE5E7EB)),
        shadowElevation = 0.5.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("analytics_accounts_p2p_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header + Soft Count Pill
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
                        text = "Accounts, Cards & P2P",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp
                        ),
                        color = IndNavyHeader,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Organized from your bank, card & UPI activity",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = IndTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                val totalEntities = overview.bankAccounts.size + overview.cards.size + overview.p2pTransfers.size
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xFFF1F5F9)
                ) {
                    Text(
                        text = "$totalEntities found",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = IndTextSecondary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            // Apple-style 3-Tab Segmented Switcher (48.dp touch targets)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFFF1F5F9),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    AccountsAndP2pSubTab.entries.forEach { tab ->
                        val count = when (tab) {
                            AccountsAndP2pSubTab.BANKS -> overview.bankAccounts.size
                            AccountsAndP2pSubTab.CARDS -> overview.cards.size
                            AccountsAndP2pSubTab.P2P -> overview.p2pTransfers.size
                        }
                        val selected = activeSubTab == tab
                        Surface(
                            onClick = { activeSubTab = tab },
                            shape = RoundedCornerShape(9.dp),
                            color = if (selected) IndSurface else Color.Transparent,
                            shadowElevation = if (selected) 1.dp else 0.dp,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("analytics_subtab_${tab.name}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            ) {
                                Text(
                                    text = "${tab.shortLabel} ($count)",
                                    fontSize = 12.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) IndNavyHeader else IndTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // Context Summary Banner + Clean Inset-Grouped List for Active Sub-Tab
            when (activeSubTab) {
                AccountsAndP2pSubTab.BANKS -> {
                    SummaryMetricStrip(
                        leftLabel = "Credits",
                        leftValue = maskOrFormat(overview.totalAccountCredits, currencySymbol, isPrivacyVisible),
                        leftColor = IndGreenDark,
                        rightLabel = "Debits",
                        rightValue = maskOrFormat(overview.totalAccountDebits, currencySymbol, isPrivacyVisible),
                        rightColor = IndRed
                    )
                    if (overview.bankAccounts.isEmpty()) {
                        EmptyInstrumentState("No bank accounts detected yet in this period.")
                    } else {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = IndSurface,
                            border = BorderStroke(0.5.dp, Color(0xFFE5E7EB)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                overview.bankAccounts.forEachIndexed { index, account ->
                                    BankAccountRowItem(
                                        account = account,
                                        currencySymbol = currencySymbol,
                                        isPrivacyVisible = isPrivacyVisible,
                                        onClick = { drillDownKey = "bank:${account.key}" },
                                        modifier = Modifier.testTag("analytics_account_row_$index")
                                    )
                                    if (index < overview.bankAccounts.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(start = 68.dp, end = 14.dp),
                                            thickness = 0.5.dp,
                                            color = Color(0xFFE5E7EB)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                AccountsAndP2pSubTab.CARDS -> {
                    val creditCount = overview.cards.count { it.kind == PaymentInstrumentKind.CREDIT_CARD }
                    val debitCount = overview.cards.count { it.kind == PaymentInstrumentKind.DEBIT_CARD }
                    SummaryMetricStrip(
                        leftLabel = "Card Spend",
                        leftValue = maskOrFormat(overview.totalCardSpend, currencySymbol, isPrivacyVisible),
                        leftColor = IndRed,
                        rightLabel = "Active Cards",
                        rightValue = "$creditCount Credit · $debitCount Debit",
                        rightColor = IndPurple
                    )
                    if (overview.cards.isEmpty()) {
                        EmptyInstrumentState("No credit or debit card transactions detected yet.")
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            overview.cards.forEachIndexed { index, card ->
                                CredStylePaymentCardItem(
                                    card = card,
                                    currencySymbol = currencySymbol,
                                    isPrivacyVisible = isPrivacyVisible,
                                    onClick = { drillDownKey = "card:${card.key}" },
                                    modifier = Modifier.testTag("analytics_card_row_$index")
                                )
                            }
                        }
                    }
                }

                AccountsAndP2pSubTab.P2P -> {
                    SummaryMetricStrip(
                        leftLabel = "Sent to Peers",
                        leftValue = maskOrFormat(overview.totalP2pSent, currencySymbol, isPrivacyVisible),
                        leftColor = IndRed,
                        rightLabel = "Received",
                        rightValue = maskOrFormat(overview.totalP2pReceived, currencySymbol, isPrivacyVisible),
                        rightColor = IndGreenDark
                    )
                    if (overview.p2pTransfers.isEmpty()) {
                        EmptyInstrumentState("No peer-to-peer UPI or person transfers detected yet.")
                    } else {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = IndSurface,
                            border = BorderStroke(0.5.dp, Color(0xFFE5E7EB)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                overview.p2pTransfers.forEachIndexed { index, peer ->
                                    P2pPersonRowItem(
                                        person = peer,
                                        currencySymbol = currencySymbol,
                                        isPrivacyVisible = isPrivacyVisible,
                                        onClick = { drillDownKey = "p2p:${peer.key}" },
                                        modifier = Modifier.testTag("analytics_p2p_row_$index")
                                    )
                                    if (index < overview.p2pTransfers.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(start = 68.dp, end = 14.dp),
                                            thickness = 0.5.dp,
                                            color = Color(0xFFE5E7EB)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    resolvedDrillDown?.let { active ->
        InstrumentDrillDownDialog(
            active = active,
            overview = pickerOverview,
            currencySymbol = currencySymbol,
            isPrivacyVisible = isPrivacyVisible,
            onReassignTransaction = onReassignTransaction,
            onSaveStartingBalance = onSaveStartingBalance,
            onRenameOrReclassifyEntity = onRenameOrReclassifyEntity,
            onRemoveEntity = if (onRemoveEntity != null) {
                { t, n, l4 ->
                    drillDownKey = null
                    onRemoveEntity(t, n, l4)
                }
            } else null,
            onOpenTransaction = if (onOpenTransaction != null) {
                { tx ->
                    drillDownKey = null
                    onOpenTransaction(tx)
                }
            } else null,
            onDismiss = { drillDownKey = null }
        )
    }
}

@Composable
private fun SummaryMetricStrip(
    leftLabel: String,
    leftValue: String,
    leftColor: Color,
    rightLabel: String,
    rightValue: String,
    rightColor: Color
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFFF8FAFC),
        border = BorderStroke(0.5.dp, Color(0xFFE5E7EB)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = leftLabel,
                    fontSize = 11.sp,
                    color = IndTextMuted,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = leftValue,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = leftColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .width(0.5.dp)
                    .fillMaxHeight()
                    .background(Color(0xFFE2E8F0))
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 14.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = rightLabel,
                    fontSize = 11.sp,
                    color = IndTextMuted,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = rightValue,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = rightColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun BankAccountRowItem(
    account: DetectedBankAccountSummary,
    currencySymbol: String,
    isPrivacyVisible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = Color.Transparent,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 76.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Clean Apple-style squircle brand logo (no blue vertical strip)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFFF8FAFC),
                border = BorderStroke(0.5.dp, Color(0xFFE5E7EB)),
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    BrandLogoView(
                        name = account.bankName,
                        badgeSize = 36.dp,
                        shape = RoundedCornerShape(9.dp),
                        fallbackCategory = "Bank"
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Line 1: Bank name + neutral last-4 badge | Primary amount aligned on exact same baseline
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = account.bankName,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = (-0.2).sp
                            ),
                            color = IndTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (account.last4.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xFFF1F5F9)
                            ) {
                                Text(
                                    text = "••${account.last4}",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = IndTextSecondary,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                                )
                            }
                        }
                    }

                    when {
                        account.latestBalance != null -> {
                            Text(
                                text = maskOrFormat(account.latestBalance, currencySymbol, isPrivacyVisible),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = IndNavyHeader,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        account.totalCredits > 0.0 -> {
                            Text(
                                text = "+${maskOrFormat(account.totalCredits, currencySymbol, isPrivacyVisible)}",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = IndGreenDark,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        else -> {
                            Text(
                                text = "-${maskOrFormat(account.totalDebits, currencySymbol, isPrivacyVisible)}",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = IndRed,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                // Line 2: Txn count + flow summary | Secondary debit or muted status label
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${account.txCount} txn${if (account.txCount == 1) "" else "s"}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Normal
                            ),
                            color = IndTextSecondary,
                            maxLines = 1
                        )
                        if (account.totalCredits > 0.0 && account.latestBalance != null) {
                            Text(
                                text = "+${maskOrCompact(account.totalCredits, currencySymbol, isPrivacyVisible)}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = IndGreenDark,
                                maxLines = 1
                            )
                        }
                        if (account.totalDebits > 0.0 && account.latestBalance != null) {
                            Text(
                                text = "-${maskOrCompact(account.totalDebits, currencySymbol, isPrivacyVisible)}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = IndRed,
                                maxLines = 1
                            )
                        }
                        if (account.selfTransferVolume > 0.0) {
                            Text(
                                text = "· Self ${maskOrCompact(account.selfTransferVolume, currencySymbol, isPrivacyVisible)}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = IndTextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    when {
                        account.latestBalance != null -> {
                            Text(
                                text = "Balance",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = IndTextMuted,
                                maxLines = 1
                            )
                        }
                        account.totalCredits > 0.0 && account.totalDebits > 0.0 -> {
                            Text(
                                text = "-${maskOrFormat(account.totalDebits, currencySymbol, isPrivacyVisible)}",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = IndRed,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        account.totalCredits > 0.0 -> {
                            Text(
                                text = "Credit",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = IndGreenDark,
                                maxLines = 1
                            )
                        }
                        else -> {
                            Text(
                                text = "Debit",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = IndRed,
                                maxLines = 1
                            )
                        }
                    }
                }

                // Line 3: Sleek Start -> End reconciliation strip
                CompactStartEndStrip(
                    startLabel = "Start",
                    endLabel = "End",
                    startValue = account.startingBalance,
                    endValue = account.endingBalance,
                    currencySymbol = currencySymbol,
                    isPrivacyVisible = isPrivacyVisible,
                    isInferred = account.isStartingBalanceInferred,
                    isManual = account.isStartingBalanceManual,
                    reconciliationDiff = account.reconciliationDiff
                )
            }

            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = "Open account details",
                tint = IndTextMuted.copy(alpha = 0.65f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * CRED-inspired colorful metallic payment card displaying the issuing bank's authentic logo,
 * signature color gradient, EMV metallic chip, card digits, network emblem (VISA / Mastercard / RuPay / AMEX),
 * and period spend summary.
 */
@Composable
private fun CredStylePaymentCardItem(
    card: DetectedCardSummary,
    currencySymbol: String,
    isPrivacyVisible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isCredit = card.kind == PaymentInstrumentKind.CREDIT_CARD
    val palette = remember(card.issuerBank, isCredit) {
        resolveBankVisualPalette(card.issuerBank, isCreditCard = isCredit)
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = palette.gradient.first(),
        shadowElevation = 5.dp,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 148.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(palette.gradient))
                .drawBehind {
                    // Subtle CRED-style metallic sheen arc + highlight orb
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                palette.accent.copy(alpha = 0.30f),
                                Color.White.copy(alpha = 0.08f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.88f, size.height * 0.16f),
                            radius = size.width * 0.52f
                        ),
                        radius = size.width * 0.52f,
                        center = Offset(size.width * 0.88f, size.height * 0.16f)
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.06f),
                        radius = size.width * 0.42f,
                        center = Offset(size.width * 0.12f, size.height * 1.05f),
                        style = Stroke(width = 24f)
                    )
                }
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Top Row: Authentic Bank Logo + Issuer Title | Network Logo + Card Type Pill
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
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color.White,
                            shadowElevation = 2.dp,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                BrandLogoView(
                                    name = card.issuerBank,
                                    badgeSize = 32.dp,
                                    shape = RoundedCornerShape(8.dp),
                                    fallbackCategory = card.kind.label
                                )
                            }
                        }

                        Column {
                            Text(
                                text = card.issuerBank,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color.White.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = if (isCredit) "CREDIT CARD" else "DEBIT CARD",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.7.sp,
                                    color = Color.White.copy(alpha = 0.94f),
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    CardNetworkLogoBadge(network = card.cardNetwork)
                }

                // Middle Row: EMV Metallic Chip + Card Digits
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    EmvMetallicChip()
                    Text(
                        text = if (card.last4.isNotBlank()) "••••  ••••  ••••  ${card.last4}" else "••••  ••••  ••••  CARD",
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 1.1.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Bottom Glass Footer: Total Spend + Top Merchants / Refunds
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.Black.copy(alpha = 0.24f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = if (card.topMerchants.isNotEmpty()) {
                                    "${card.txCount} txns · ${card.topMerchants.joinToString(", ")}"
                                } else {
                                    "${card.txCount} transactions this period"
                                },
                                fontSize = 11.sp,
                                color = Color.White.copy(alpha = 0.85f),
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (card.creditRefundAmount > 0.0) {
                                Text(
                                    text = "+${maskOrCompact(card.creditRefundAmount, currencySymbol, isPrivacyVisible)} refund/credit",
                                    fontSize = 10.sp,
                                    color = Color(0xFF6EE7B7),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            CompactStartEndStrip(
                                startLabel = "Start",
                                endLabel = if (isCredit) "Due" else "End",
                                startValue = card.startingBalance,
                                endValue = card.endingBalance,
                                currencySymbol = currencySymbol,
                                isPrivacyVisible = isPrivacyVisible,
                                isCreditCard = isCredit,
                                onDarkSurface = true
                            )
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "SPENT",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White.copy(alpha = 0.68f),
                                letterSpacing = 0.5.sp
                            )
                            Text(
                                text = maskOrFormat(card.totalSpent, currencySymbol, isPrivacyVisible),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmvMetallicChip() {
    Canvas(modifier = Modifier.size(width = 30.dp, height = 22.dp)) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            brush = Brush.linearGradient(
                listOf(Color(0xFFFDE68A), Color(0xFFF59E0B), Color(0xFFD97706))
            ),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            size = Size(w, h)
        )
        val lineColor = Color(0xFF92400E).copy(alpha = 0.55f)
        drawLine(lineColor, Offset(w * 0.33f, 0f), Offset(w * 0.33f, h), strokeWidth = 1.2f)
        drawLine(lineColor, Offset(w * 0.66f, 0f), Offset(w * 0.66f, h), strokeWidth = 1.2f)
        drawLine(lineColor, Offset(0f, h * 0.5f), Offset(w, h * 0.5f), strokeWidth = 1.2f)
    }
}

@Composable
private fun CardNetworkLogoBadge(network: CardNetwork) {
    when (network) {
        CardNetwork.MASTERCARD -> {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color.White.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Canvas(modifier = Modifier.size(width = 24.dp, height = 15.dp)) {
                        val r = size.height * 0.48f
                        drawCircle(color = Color(0xFFEB001B), radius = r, center = Offset(r, size.height / 2f))
                        drawCircle(color = Color(0xFFF79E1B).copy(alpha = 0.90f), radius = r, center = Offset(size.width - r, size.height / 2f))
                    }
                    Text(
                        text = "MC",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White
                    )
                }
            }
        }

        CardNetwork.VISA -> {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color.White
            ) {
                Text(
                    text = "VISA",
                    color = Color(0xFF1A1F71),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    letterSpacing = 0.4.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }

        CardNetwork.RUPAY -> {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color.White
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "RuPay",
                        color = Color(0xFF094C93),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic
                    )
                    Canvas(modifier = Modifier.size(width = 8.dp, height = 10.dp)) {
                        val p1 = Path().apply {
                            moveTo(0f, 0f)
                            lineTo(size.width * 0.7f, size.height * 0.5f)
                            lineTo(0f, size.height)
                            close()
                        }
                        drawPath(p1, color = Color(0xFFFF6600))
                        val p2 = Path().apply {
                            moveTo(size.width * 0.35f, 0f)
                            lineTo(size.width, size.height * 0.5f)
                            lineTo(size.width * 0.35f, size.height)
                            close()
                        }
                        drawPath(p2, color = Color(0xFF008000))
                    }
                }
            }
        }

        CardNetwork.AMEX -> {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color(0xFF016FD0),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.7f))
            ) {
                Text(
                    text = "AMEX",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.6.sp,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
        }

        CardNetwork.UNKNOWN -> {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color.White.copy(alpha = 0.14f)
            ) {
                Icon(
                    imageVector = Icons.Filled.Wifi,
                    contentDescription = "Contactless card",
                    tint = Color.White.copy(alpha = 0.86f),
                    modifier = Modifier
                        .padding(6.dp)
                        .size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun P2pPersonRowItem(
    person: DetectedP2pPersonSummary,
    currencySymbol: String,
    isPrivacyVisible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val initials = remember(person.displayName) {
        person.displayName.split(Regex("""\s+"""))
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
            .ifBlank { "P" }
    }
    val avatarColors = remember(person.displayName) {
        val idx = abs(person.displayName.hashCode()) % P2P_AVATAR_GRADIENTS.size
        P2P_AVATAR_GRADIENTS[idx]
    }
    val upiAppBrand = remember(person.upiHandle) { resolveUpiAppBrandForHandle(person.upiHandle) }
    val netPositive = person.netFlow >= 0.0

    Surface(
        onClick = onClick,
        color = Color.Transparent,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(modifier = Modifier.size(42.dp)) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(avatarColors)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = initials,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                if (upiAppBrand != null) {
                    Surface(
                        shape = CircleShape,
                        color = Color.White,
                        border = BorderStroke(1.dp, Color.White),
                        shadowElevation = 1.dp,
                        modifier = Modifier
                            .size(18.dp)
                            .align(Alignment.BottomEnd)
                    ) {
                        BrandLogoView(
                            name = upiAppBrand,
                            badgeSize = 16.dp,
                            shape = CircleShape
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = person.displayName,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.2).sp
                    ),
                    color = IndTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = buildString {
                    if (person.upiHandle.isNotBlank()) append(person.upiHandle).append(" · ")
                    append("${person.txCount} transfer${if (person.txCount == 1) "" else "s"}")
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                    color = IndTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                CompactStartEndStrip(
                    startLabel = "Start",
                    endLabel = "End",
                    startValue = person.startingBalance,
                    endValue = person.endingBalance,
                    currencySymbol = currencySymbol,
                    isPrivacyVisible = isPrivacyVisible,
                    isManual = person.isStartingBalanceManual
                )
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                val primaryAmt = if (person.totalSent > 0.0) person.totalSent else person.totalReceived
                val prefix = if (person.totalSent > 0.0 && person.totalReceived == 0.0) "-" else if (person.totalSent == 0.0) "+" else if (netPositive) "+" else "-"
                val displayValue = if (person.totalSent > 0.0 && person.totalReceived > 0.0) {
                    maskOrFormat(abs(person.netFlow), currencySymbol, isPrivacyVisible)
                } else {
                    maskOrFormat(primaryAmt, currencySymbol, isPrivacyVisible)
                }
                Text(
                    text = "$prefix$displayValue",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = if (person.totalSent > 0.0 && !netPositive) IndRed else IndGreenDark,
                    maxLines = 1,
                    softWrap = false
                )
                val subFlowLabel = if (person.totalSent > 0.0 && person.totalReceived > 0.0) {
                    "Out ${maskOrCompact(person.totalSent, currencySymbol, isPrivacyVisible)} · In ${maskOrCompact(person.totalReceived, currencySymbol, isPrivacyVisible)}"
                } else if (person.totalSent > 0.0) {
                    "Sent"
                } else {
                    "Received"
                }
                Text(
                    text = subFlowLabel,
                    fontSize = 11.sp,
                    color = IndTextMuted,
                    maxLines = 1
                )
            }

            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = "Open peer details",
                tint = IndTextMuted.copy(alpha = 0.65f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun EmptyInstrumentState(message: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(IndCardSecondary.copy(alpha = 0.55f))
            .padding(horizontal = 16.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = IndTextSecondary,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun InstrumentDrillDownDialog(
    active: ActiveInstrumentDrillDown,
    overview: AnalyticsAccountsAndP2pOverview,
    currencySymbol: String,
    isPrivacyVisible: Boolean,
    onReassignTransaction: ((InstrumentTxItem, TransactionInstrumentType, String, String) -> Unit)?,
    onSaveStartingBalance: ((TransactionInstrumentType, String, String, String, Double?) -> Unit)?,
    onRenameOrReclassifyEntity: ((oldType: TransactionInstrumentType, oldName: String, oldLast4: String, newType: TransactionInstrumentType, newName: String, newLast4: String, affectedTransactions: List<InstrumentTxItem>) -> Unit)?,
    onRemoveEntity: ((type: TransactionInstrumentType, name: String, last4: String) -> Unit)?,
    onOpenTransaction: ((InstrumentTxItem) -> Unit)?,
    onDismiss: () -> Unit
) {
    val title: String
    val subtitle: String
    val logoName: String?
    val items: List<InstrumentTxItem>
    val creditLabel: String
    val debitLabel: String
    val totalCredits: Double
    val totalDebits: Double
    val isPeer: Boolean
    val isCreditCard: Boolean
    val entityType: TransactionInstrumentType
    val entityKey: String
    val entityName: String
    val entityLast4: String
    val startingBalance: Double
    val endingBalance: Double
    val isInferredStart: Boolean
    val isManualStart: Boolean
    val latestAlertBalance: Double?
    val reconciliationDiff: Double?
    val startTitle: String
    val endTitle: String
    when (active) {
        is ActiveInstrumentDrillDown.Bank -> {
            title = buildString {
                append(active.account.bankName)
                if (active.account.last4.isNotBlank()) append(" · XX${active.account.last4}")
            }
            subtitle = "Bank Account Activity (${active.account.txCount})"
            logoName = active.account.bankName
            items = active.account.transactions
            creditLabel = "Credits"
            debitLabel = "Debits"
            totalCredits = active.account.totalCredits
            totalDebits = active.account.totalDebits
            isPeer = false
            isCreditCard = false
            entityType = TransactionInstrumentType.BANK_ACCOUNT
            entityKey = active.account.key
            entityName = active.account.bankName
            entityLast4 = active.account.last4
            startingBalance = active.account.startingBalance
            endingBalance = active.account.endingBalance
            isInferredStart = active.account.isStartingBalanceInferred
            isManualStart = active.account.isStartingBalanceManual
            latestAlertBalance = active.account.latestBalance
            reconciliationDiff = active.account.reconciliationDiff
            startTitle = "Starting Balance"
            endTitle = "Ending Balance"
        }
        is ActiveInstrumentDrillDown.Card -> {
            title = buildString {
                append(active.card.issuerBank)
                if (active.card.last4.isNotBlank()) append(" · XX${active.card.last4}")
            }
            subtitle = "${active.card.kind.label} Activity (${active.card.txCount})"
            logoName = active.card.issuerBank
            items = active.card.transactions
            creditLabel = "Refunds"
            debitLabel = "Spend"
            totalCredits = active.card.creditRefundAmount
            totalDebits = active.card.totalSpent
            isPeer = false
            isCreditCard = active.card.kind == PaymentInstrumentKind.CREDIT_CARD
            entityType = if (isCreditCard) TransactionInstrumentType.CREDIT_CARD else TransactionInstrumentType.DEBIT_CARD
            entityKey = active.card.key
            entityName = active.card.issuerBank
            entityLast4 = active.card.last4
            startingBalance = active.card.startingBalance
            endingBalance = active.card.endingBalance
            isInferredStart = false
            isManualStart = active.card.isStartingBalanceManual
            latestAlertBalance = null
            reconciliationDiff = null
            startTitle = if (isCreditCard) "Opening Due" else "Starting Balance"
            endTitle = if (isCreditCard) "Closing Due" else "Ending Balance"
        }
        is ActiveInstrumentDrillDown.P2p -> {
            title = active.person.displayName
            subtitle = active.person.upiHandle.ifBlank { "Peer-to-Peer Transfers (${active.person.txCount})" }
            logoName = resolveUpiAppBrandForHandle(active.person.upiHandle)
            items = active.person.transactions
            creditLabel = "Received"
            debitLabel = "Sent"
            totalCredits = active.person.totalReceived
            totalDebits = active.person.totalSent
            isPeer = true
            isCreditCard = false
            entityType = TransactionInstrumentType.PEER_TRANSFER
            entityKey = active.person.key
            entityName = active.person.displayName
            entityLast4 = ""
            startingBalance = active.person.startingBalance
            endingBalance = active.person.endingBalance
            isInferredStart = false
            isManualStart = active.person.isStartingBalanceManual
            latestAlertBalance = null
            reconciliationDiff = null
            startTitle = "Opening Balance"
            endTitle = "Ending Balance"
        }
    }

    var txFilter by remember(active.key) { mutableStateOf(DrillDownTxFilter.ALL) }
    var reassignTarget by remember { mutableStateOf<InstrumentTxItem?>(null) }
    var showEditStartDialog by remember { mutableStateOf(false) }
    var showManageEntityDialog by remember { mutableStateOf(false) }
    val creditCount = remember(items) { items.count { it.isCredit } }
    val debitCount = remember(items) { items.count { !it.isCredit } }
    val filteredItems = remember(items, txFilter) {
        when (txFilter) {
            DrillDownTxFilter.ALL -> items
            DrillDownTxFilter.DEBITS -> items.filter { !it.isCredit }
            DrillDownTxFilter.CREDITS -> items.filter { it.isCredit }
        }
    }
    val dateFormatter = remember { SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp)
                .widthIn(max = 560.dp)
                .heightIn(max = 720.dp)
                .testTag("analytics_instrument_drilldown_dialog"),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = IndSurface),
            border = BorderStroke(0.5.dp, Color(0xFFE5E7EB))
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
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
                            if (isPeer) {
                                InstrumentMiniLogo(
                                    type = TransactionInstrumentType.PEER_TRANSFER,
                                    name = title,
                                    sizeDp = 40
                                )
                            } else if (logoName != null) {
                                BrandLogoView(
                                    name = logoName,
                                    badgeSize = 40.dp,
                                    shape = RoundedCornerShape(10.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = IndNavyHeader,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = IndTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (onRenameOrReclassifyEntity != null || onRemoveEntity != null) {
                                IconButton(
                                    onClick = { showManageEntityDialog = true },
                                    modifier = Modifier.testTag("analytics_instrument_drilldown_edit")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Edit,
                                        contentDescription = "Edit or remove ${entityType.label}",
                                        tint = IndNavyHeader,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier.testTag("analytics_instrument_drilldown_close")
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Close", tint = IndTextSecondary)
                            }
                        }
                    }
                }

                // Reconciliation Equation Card (Starting Balance -> Credits/Debits -> Ending Balance)
                item {
                    ReconciliationEquationCard(
                        startTitle = startTitle,
                        endTitle = endTitle,
                        creditLabel = creditLabel,
                        debitLabel = debitLabel,
                        startingBalance = startingBalance,
                        totalCredits = totalCredits,
                        totalDebits = totalDebits,
                        endingBalance = endingBalance,
                        isCreditCard = isCreditCard,
                        isInferred = isInferredStart,
                        isManual = isManualStart,
                        latestAlertBalance = latestAlertBalance,
                        reconciliationDiff = reconciliationDiff,
                        currencySymbol = currencySymbol,
                        isPrivacyVisible = isPrivacyVisible,
                        onEditStartClick = if (onSaveStartingBalance != null) {
                            { showEditStartDialog = true }
                        } else null,
                        onMatchAlertClick = if (onSaveStartingBalance != null && latestAlertBalance != null) {
                            { onSaveStartingBalance(entityType, entityKey, entityName, entityLast4, null) }
                        } else null
                    )
                }

                // Apple-style All / Debits / Credits segmented filter (48.dp min touch height)
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFF1F5F9),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            DrillDownTxFilter.entries.forEach { tab ->
                                val count = when (tab) {
                                    DrillDownTxFilter.ALL -> items.size
                                    DrillDownTxFilter.DEBITS -> debitCount
                                    DrillDownTxFilter.CREDITS -> creditCount
                                }
                                val selected = txFilter == tab
                                Surface(
                                    onClick = { txFilter = tab },
                                    shape = RoundedCornerShape(9.dp),
                                    color = if (selected) IndSurface else Color.Transparent,
                                    shadowElevation = if (selected) 1.dp else 0.dp,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("drilldown_filter_${tab.name}")
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                                        Text(
                                            text = "${tab.label} ($count)",
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (selected) IndNavyHeader else IndTextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (filteredItems.isEmpty()) {
                    item {
                        EmptyInstrumentState(
                            when (txFilter) {
                                DrillDownTxFilter.ALL -> "No individual transactions recorded yet for this record."
                                DrillDownTxFilter.DEBITS -> "No debit transactions recorded yet for this record."
                                DrillDownTxFilter.CREDITS -> "No credit or refund transactions recorded yet for this record."
                            }
                        )
                    }
                } else {
                    items(filteredItems, key = { it.id }) { tx ->
                        val canReassign = onReassignTransaction != null &&
                            (tx.bankTxId != null || tx.debitId != null || !tx.incomeId.isNullOrBlank())
                        val canOpenEdit = onOpenTransaction != null &&
                            (tx.bankTxId != null || tx.debitId != null || !tx.incomeId.isNullOrBlank())
                        val formattedDateTime = remember(tx.timestamp) {
                            if (tx.timestamp > 0L) dateFormatter.format(Date(tx.timestamp)) else ""
                        }

                        Surface(
                            onClick = { onOpenTransaction?.invoke(tx) },
                            enabled = canOpenEdit,
                            shape = RoundedCornerShape(16.dp),
                            color = Color(0xFFF8FAFC),
                            border = BorderStroke(0.5.dp, Color(0xFFE5E7EB)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("drilldown_tx_row_${tx.id}")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 2.dp)
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(if (tx.isCredit) IndGreenLight else Color(0xFFFEE2E2)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (tx.isCredit) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward,
                                            contentDescription = if (tx.isCredit) "Credit" else "Debit",
                                            tint = if (tx.isCredit) IndGreenDark else IndRed,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        // Line 1: Title | Amount
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = tx.title,
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    fontSize = 14.5.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                ),
                                                color = IndTextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .padding(end = 8.dp)
                                            )
                                            val prefix = if (tx.isCredit) "+" else "-"
                                            Text(
                                                text = "$prefix${maskOrFormat(tx.amount, currencySymbol, isPrivacyVisible)}",
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    fontSize = 14.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    fontFeatureSettings = "tnum"
                                                ),
                                                color = if (tx.isCredit) IndGreenDark else IndRed,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }

                                        // Line 2: Account & Category subtitle | Status pill
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = tx.subtitle,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                                color = IndTextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .padding(end = 8.dp)
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = Color(0xFFEFF6FF)
                                            ) {
                                                Text(
                                                    text = tx.statusLabel,
                                                    fontSize = 10.sp,
                                                    color = IndTextSecondary,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                )
                                            }
                                        }

                                        // Line 3: Full Date & Time (never truncated!)
                                        if (formattedDateTime.isNotBlank()) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Schedule,
                                                    contentDescription = null,
                                                    tint = IndTextMuted,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                                Text(
                                                    text = formattedDateTime,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        fontFeatureSettings = "tnum"
                                                    ),
                                                    color = IndTextMuted,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                    }
                                }

                                if (canReassign || canOpenEdit) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = Color(0xFFE5E7EB)
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (canOpenEdit) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Text(
                                                    text = "Tap to edit entry",
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = IndTextSecondary
                                                )
                                                Icon(
                                                    imageVector = Icons.Filled.ChevronRight,
                                                    contentDescription = "Edit transaction entry",
                                                    tint = IndTextMuted,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        } else {
                                            Spacer(modifier = Modifier.width(1.dp))
                                        }

                                        if (canReassign) {
                                            val resolved = ResolvedTransactionInstrument(
                                                type = tx.instrumentType,
                                                name = tx.instrumentName,
                                                last4 = tx.instrumentLast4
                                            )
                                            TransactionInstrumentLogoBadge(
                                                instrument = resolved,
                                                onClick = { reassignTarget = tx },
                                                modifier = Modifier.testTag("drilldown_change_instrument_${tx.id}")
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = IndNavyHeader),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Done", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    if (showEditStartDialog) {
        val suggestedStart = latestAlertBalance?.let { it - totalCredits + totalDebits }
        EditStartingBalanceDialog(
            entityTitle = title,
            balanceLabel = startTitle,
            currentStartingBalance = startingBalance,
            autoSuggestedStart = suggestedStart,
            isManualOverride = isManualStart,
            currencySymbol = currencySymbol,
            allowNegative = isPeer || !isCreditCard,
            onSave = { newStart ->
                onSaveStartingBalance?.invoke(entityType, entityKey, entityName, entityLast4, newStart)
            },
            onDismiss = { showEditStartDialog = false }
        )
    }

    if (showManageEntityDialog) {
        ManageInstrumentEntityDialog(
            initialType = entityType,
            initialName = entityName,
            initialLast4 = entityLast4,
            transactionCount = items.size,
            onSave = { newType, newName, newLast4 ->
                onRenameOrReclassifyEntity?.invoke(entityType, entityName, entityLast4, newType, newName, newLast4, items)
                showManageEntityDialog = false
                onDismiss()
            },
            onRemove = {
                onRemoveEntity?.invoke(entityType, entityName, entityLast4)
                showManageEntityDialog = false
            },
            onDismiss = { showManageEntityDialog = false }
        )
    }

    reassignTarget?.let { target ->
        ReassignInstrumentDialog(
            txTitle = target.title,
            txAmountText = maskOrFormat(target.amount, currencySymbol, isPrivacyVisible),
            isCredit = target.isCredit,
            initialInstrument = ResolvedTransactionInstrument(
                type = target.instrumentType,
                name = target.instrumentName,
                last4 = target.instrumentLast4
            ),
            overview = overview,
            onConfirm = { type, name, last4 ->
                onReassignTransaction?.invoke(target, type, name, last4)
                reassignTarget = null
            },
            onRemoveInstrumentEntity = onRemoveEntity,
            onDismiss = { reassignTarget = null }
        )
    }
}

private fun maskOrFormat(amount: Double, currencySymbol: String, visible: Boolean): String =
    if (!visible) "$currencySymbol••••" else AnalyticsMetricsEngine.formatFullCurrency(amount, currencySymbol)

private fun maskOrCompact(amount: Double, currencySymbol: String, visible: Boolean): String =
    if (!visible) "$currencySymbol•••" else AnalyticsMetricsEngine.formatCompactCurrency(amount, currencySymbol)
