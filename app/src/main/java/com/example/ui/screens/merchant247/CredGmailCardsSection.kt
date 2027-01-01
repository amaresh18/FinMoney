package com.example.ui.screens.merchant247

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.gmail.GmailDetectedBill
import com.example.gmail.GmailSyncState
import com.example.ui.theme.IndBorderSubtle
import com.example.ui.theme.IndGreen
import com.example.ui.theme.IndGreenDark
import com.example.ui.theme.IndGreenLight
import com.example.ui.theme.IndNavyHeader
import com.example.ui.theme.IndRed
import com.example.ui.theme.IndRedDark
import com.example.ui.theme.IndRedLight
import com.example.ui.theme.IndSurface
import com.example.ui.theme.IndTextMuted
import com.example.ui.theme.IndTextPrimary
import com.example.ui.theme.IndTextSecondary
import java.text.NumberFormat
import java.util.Locale

private val CredObsidianStart = Color(0xFF0B111E)
private val CredObsidianMid = Color(0xFF141E30)
private val CredObsidianEnd = Color(0xFF102A2E)
private val CredGoldAccent = Color(0xFFE6C27A)
private val CredGoldSoft = Color(0x33E6C27A)

/**
 * CRED-inspired 1-tap Gmail Read-Only Consent banner (disconnected state)
 * or compact live sync status bar (connected state).
 */
@Composable
fun GmailOneTapConsentBannerCard(
    gmailState: GmailSyncState,
    onConnectOneTap: () -> Unit,
    onSyncNow: () -> Unit,
    onDisconnect: () -> Unit,
    onDismissAlert: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!gmailState.isConnected) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(CredObsidianStart, CredObsidianMid, CredObsidianEnd)
                            )
                        )
                        .border(
                            width = 1.dp,
                            brush = Brush.linearGradient(
                                listOf(CredGoldAccent.copy(alpha = 0.55f), IndGreen.copy(alpha = 0.45f))
                            ),
                            shape = RoundedCornerShape(22.dp)
                        )
                        .padding(16.dp)
                        .testTag("gmail_consent_promo_card")
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                    imageVector = Icons.Filled.CreditCard,
                                    contentDescription = null,
                                    tint = CredGoldAccent,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "SMART STATEMENT SYNC",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = CredGoldAccent,
                                    letterSpacing = 0.9.sp
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = IndGreen.copy(alpha = 0.22f),
                                border = BorderStroke(1.dp, IndGreen.copy(alpha = 0.55f))
                            ) {
                                Text(
                                    text = "1-TAP READ-ONLY",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = IndGreenLight,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Auto-track Credit Cards & Statements",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White
                            )
                            Text(
                                text = "Grant 1-click Gmail read-only access to detect all your credit cards, total & min dues, and upcoming bill dates automatically.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.78f),
                                lineHeight = 17.sp
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PrivacyMicroPill(text = "Read-only")
                            PrivacyMicroPill(text = "No OTPs stored")
                            PrivacyMicroPill(text = "Revoke anytime")
                        }

                        Button(
                            onClick = onConnectOneTap,
                            enabled = !gmailState.isSyncing,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = CredObsidianStart
                            ),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("gmail_connect_one_tap_btn")
                        ) {
                            if (gmailState.isSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = CredObsidianStart
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Connecting Gmail...",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Email,
                                    contentDescription = null,
                                    tint = CredObsidianStart,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Connect Gmail in 1 Tap",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                }
            } else {
                // Connected obsidian status strip
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            Brush.horizontalGradient(listOf(CredObsidianStart, CredObsidianMid))
                        )
                        .border(1.dp, CredGoldAccent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("gmail_connected_status_card")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(IndGreen.copy(alpha = 0.22f))
                                .border(1.dp, IndGreen.copy(alpha = 0.6f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.VerifiedUser,
                                contentDescription = "Gmail connected",
                                tint = IndGreenLight,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = gmailState.connectedEmail.ifBlank { "Gmail Statement Sync Active" },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val cardCount = gmailState.creditCards.size
                            val dueCount = gmailState.upcomingDueBills.size
                            Text(
                                text = when {
                                    gmailState.isSyncing -> "Scanning recent bank & bill statements..."
                                    dueCount > 0 -> "$cardCount card${if (cardCount == 1) "" else "s"} • $dueCount due payment${if (dueCount == 1) "" else "s"}"
                                    cardCount > 0 -> "$cardCount card${if (cardCount == 1) "" else "s"} synced • All bills caught up"
                                    else -> "Read-only sync active • No dues in last 60 days"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.74f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onSyncNow,
                            enabled = !gmailState.isSyncing,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("gmail_sync_now_btn")
                        ) {
                            if (gmailState.isSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = CredGoldAccent
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = "Sync Gmail statements",
                                    tint = CredGoldAccent
                                )
                            }
                        }
                        IconButton(
                            onClick = onDisconnect,
                            enabled = !gmailState.isSyncing,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("gmail_disconnect_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.LinkOff,
                                contentDescription = "Disconnect Gmail",
                                tint = Color.White.copy(alpha = 0.7f),
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }

            // Dismissible inline Gmail sync feedback banners
            AnimatedVisibility(visible = !gmailState.errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = IndRedLight,
                    border = BorderStroke(1.dp, IndRed.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("gmail_error_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = IndRedDark,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = gmailState.errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = IndRedDark,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onDismissAlert) {
                            Text("OK", fontWeight = FontWeight.Bold, color = IndRedDark)
                        }
                    }
                }
            }

            AnimatedVisibility(visible = !gmailState.statusMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = IndGreenLight,
                    border = BorderStroke(1.dp, IndGreen.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("gmail_status_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = IndGreenDark,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = gmailState.statusMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = IndGreenDark,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onDismissAlert) {
                            Text("OK", fontWeight = FontWeight.Bold, color = IndGreenDark)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivacyMicroPill(text: String) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.Lock,
            contentDescription = null,
            tint = CredGoldAccent,
            modifier = Modifier.size(10.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            color = Color.White.copy(alpha = 0.85f)
        )
    }
}

/**
 * CRED-inspired horizontal carousel of detected metallic Indian credit cards.
 * Only shown when real credit card statements have been discovered from Gmail.
 */
@Composable
fun CredCreditCardsCarouselSection(
    creditCards: List<GmailDetectedBill>,
    onCardClick: (GmailDetectedBill) -> Unit,
    onPayCard: (GmailDetectedBill) -> Unit,
    onSyncNow: (() -> Unit)? = null,
    onDisconnect: (() -> Unit)? = null,
    isSyncing: Boolean = false,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .testTag("cred_credit_cards_section")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Your Credit Cards",
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.3).sp,
                        color = IndNavyHeader
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = BentoPillTone.CHAMBER_AMBER.bg
                    ) {
                        Text(
                            text = "${creditCards.size} via Gmail",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = BentoPillTone.CHAMBER_AMBER.fg,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                if (onSyncNow != null || onDisconnect != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (onSyncNow != null) {
                            IconButton(
                                onClick = onSyncNow,
                                enabled = !isSyncing,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("cred_cards_sync_btn")
                            ) {
                                if (isSyncing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = IndNavyHeader
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.Refresh,
                                        contentDescription = "Refresh Gmail card statements",
                                        tint = IndNavyHeader,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                        if (onDisconnect != null) {
                            IconButton(
                                onClick = onDisconnect,
                                enabled = !isSyncing,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("cred_cards_disconnect_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.LinkOff,
                                    contentDescription = "Disconnect Gmail",
                                    tint = IndTextSecondary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }
                }
            }

            androidx.compose.foundation.layout.BoxWithConstraints(
                modifier = Modifier.fillMaxWidth()
            ) {
                val responsiveCardWidth = (maxWidth - 48.dp).coerceIn(240.dp, 300.dp)
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(creditCards, key = { it.id }) { card ->
                        CredMetallicCreditCard(
                            card = card,
                            cardWidth = responsiveCardWidth,
                            onCardClick = { onCardClick(card) },
                            onPayClick = { onPayCard(card) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CredMetallicCreditCard(
    card: GmailDetectedBill,
    cardWidth: androidx.compose.ui.unit.Dp = 292.dp,
    onCardClick: () -> Unit,
    onPayClick: () -> Unit
) {
    val palette = cardMetallicGradient(card.issuerName)
    val daysLeft = card.daysUntilDue()
    val statusBadgeText = when {
        card.isPaid || !card.hasUnpaidDue -> "PAID ✓"
        daysLeft != null && daysLeft < 0 -> "OVERDUE"
        daysLeft != null && daysLeft == 0 -> "DUE TODAY"
        daysLeft != null && daysLeft in 1..5 -> "DUE IN ${daysLeft}D"
        card.dueDateText.isNotBlank() -> "DUE ${card.dueDateText.uppercase()}"
        else -> "BILL DUE"
    }
    val statusBadgeColor = when {
        card.isPaid || !card.hasUnpaidDue -> IndGreen
        daysLeft != null && daysLeft <= 2 -> IndRed
        else -> Color(0xFFD97706)
    }

    Box(
        modifier = Modifier
            .width(cardWidth)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(palette))
            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(22.dp))
            .clickable(onClick = onCardClick)
            .padding(16.dp)
            .testTag("cred_card_${card.id}")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Top Row: Issuing Bank Brand Logo + Issuer + Card Variant + Network
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OriginalBrandImageBadge(
                        name = card.issuerName,
                        categoryHint = "Credit Card",
                        size = 32.dp,
                        shape = RoundedCornerShape(9.dp),
                        showBorder = false
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = card.issuerName.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = CredGoldAccent,
                            letterSpacing = 0.8.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = card.cardVariant.ifBlank { "Credit Card" },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (card.cardNetwork.label.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color.White.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = card.cardNetwork.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            // Middle Row: Embossed EMV Chip + Masked Last-4 + Status Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    EmvGoldChip()
                    Text(
                        text = if (card.cardLast4.isNotBlank()) "•••• ${card.cardLast4}" else card.maskedAccount,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White.copy(alpha = 0.92f),
                        letterSpacing = 1.4.sp
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = statusBadgeColor
                ) {
                    Text(
                        text = statusBadgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.14f))

            // Bottom Row: Due Amount + Min Due + Pay CTA
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (card.hasUnpaidDue) "TOTAL DUE" else "STATUS",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.sp,
                        color = Color.White.copy(alpha = 0.65f),
                        letterSpacing = 0.7.sp
                    )
                    Text(
                        text = if (card.hasUnpaidDue) formatCredInr(card.totalAmountDue) else "All Paid ✓",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White
                    )
                    val subLabel = when {
                        !card.hasUnpaidDue -> card.paidNote.ifBlank { "No payment due" }
                        card.minimumAmountDue != null -> "Min due ${formatCredInr(card.minimumAmountDue)}"
                        card.dueDateText.isNotBlank() -> "Due ${card.dueDateText}"
                        else -> "Detected from Gmail"
                    }
                    Text(
                        text = subLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (card.hasUnpaidDue) {
                    Button(
                        onClick = onPayClick,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White,
                            contentColor = CredObsidianStart
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("cred_card_pay_${card.id}")
                    ) {
                        Text(
                            text = "Pay Now",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color.White.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = "Details",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmvGoldChip() {
    Canvas(modifier = Modifier.size(width = 30.dp, height = 22.dp)) {
        drawRoundRect(
            brush = Brush.linearGradient(listOf(Color(0xFFF3D999), Color(0xFFC89B3C))),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
        )
        val stroke = Stroke(width = 1.dp.toPx())
        drawLine(
            color = Color(0xFF7A5A16),
            start = Offset(size.width * 0.34f, 0f),
            end = Offset(size.width * 0.34f, size.height),
            strokeWidth = 0.9.dp.toPx()
        )
        drawLine(
            color = Color(0xFF7A5A16),
            start = Offset(size.width * 0.66f, 0f),
            end = Offset(size.width * 0.66f, size.height),
            strokeWidth = 0.9.dp.toPx()
        )
        drawLine(
            color = Color(0xFF7A5A16),
            start = Offset(0f, size.height * 0.5f),
            end = Offset(size.width, size.height * 0.5f),
            strokeWidth = 0.9.dp.toPx()
        )
        drawRoundRect(
            color = Color(0xFF7A5A16),
            topLeft = Offset(size.width * 0.25f, size.height * 0.25f),
            size = Size(size.width * 0.5f, size.height * 0.5f),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = stroke
        )
    }
}

/**
 * CRED-style statement breakdown modal for inspecting a detected credit card or bill statement.
 */
@Composable
fun CredStatementDetailDialog(
    bill: GmailDetectedBill,
    onDismiss: () -> Unit,
    onPayAmount: (GmailDetectedBill, Double) -> Unit,
    onMarkPaid: (GmailDetectedBill) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = IndSurface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OriginalBrandImageBadge(
                    name = bill.issuerName,
                    categoryHint = bill.categoryLabel,
                    size = 38.dp,
                    shape = RoundedCornerShape(10.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = bill.issuerName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = IndNavyHeader
                    )
                    Text(
                        text = listOfNotNull(
                            bill.cardVariant.takeIf { it.isNotBlank() },
                            bill.maskedAccount.takeIf { it.isNotBlank() },
                            bill.cardNetwork.label.takeIf { it.isNotBlank() }
                        ).joinToString(" • "),
                        style = MaterialTheme.typography.labelSmall,
                        color = IndTextSecondary
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (bill.hasUnpaidDue) Color(0xFF0F172A) else IndGreenLight,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = if (bill.hasUnpaidDue) "TOTAL AMOUNT DUE" else "STATEMENT SETTLED",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (bill.hasUnpaidDue) CredGoldAccent else IndGreenDark,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (bill.hasUnpaidDue) formatCredInr(bill.totalAmountDue) else "₹0 Due",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (bill.hasUnpaidDue) Color.White else IndGreenDark
                        )
                        if (bill.dueDateText.isNotBlank()) {
                            Text(
                                text = "Due by ${bill.dueDateText}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (bill.hasUnpaidDue) Color(0xFFFCA5A5) else IndGreenDark
                            )
                        }
                    }
                }

                if (bill.minimumAmountDue != null && bill.hasUnpaidDue) {
                    StatementMetaRow(label = "Minimum Amount Due", value = formatCredInr(bill.minimumAmountDue))
                }
                if (bill.creditLimit != null) {
                    StatementMetaRow(label = "Credit Limit", value = formatCredInr(bill.creditLimit))
                }
                if (bill.statementDateText.isNotBlank()) {
                    StatementMetaRow(label = "Statement Date", value = bill.statementDateText)
                }
                if (bill.paidNote.isNotBlank()) {
                    StatementMetaRow(label = "Status", value = bill.paidNote)
                }
                if (bill.emailSubject.isNotBlank()) {
                    HorizontalDivider(color = IndBorderSubtle)
                    Text(
                        text = "Detected from Gmail: \"${bill.emailSubject}\"",
                        style = MaterialTheme.typography.labelSmall,
                        color = IndTextMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (bill.hasUnpaidDue) {
                    if (bill.minimumAmountDue != null) {
                        OutlinedButton(
                            onClick = { onPayAmount(bill, bill.minimumAmountDue) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("cred_dialog_pay_min_btn")
                        ) {
                            Text("Pay Minimum Due (${formatCredInr(bill.minimumAmountDue)})", fontWeight = FontWeight.Bold)
                        }
                    }
                    TextButton(
                        onClick = { onMarkPaid(bill) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cred_dialog_mark_paid_btn")
                    ) {
                        Text("Already Paid? Mark as Settled", color = IndGreenDark, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
        confirmButton = {
            if (bill.hasUnpaidDue) {
                Button(
                    onClick = { onPayAmount(bill, bill.totalAmountDue) },
                    colors = ButtonDefaults.buttonColors(containerColor = IndGreen),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("cred_dialog_pay_total_btn")
                ) {
                    Text("Pay ${formatCredInr(bill.totalAmountDue)}", fontWeight = FontWeight.ExtraBold)
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("Done", fontWeight = FontWeight.Bold, color = IndNavyHeader)
                }
            }
        },
        dismissButton = {
            if (bill.hasUnpaidDue) {
                TextButton(onClick = onDismiss) {
                    Text("Close", color = IndTextSecondary)
                }
            }
        }
    )
}

@Composable
private fun StatementMetaRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = IndTextSecondary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            color = IndTextPrimary
        )
    }
}

private fun cardMetallicGradient(issuerName: String): List<Color> {
    val lower = issuerName.lowercase()
    return when {
        lower.contains("hdfc") -> listOf(Color(0xFF0A1B3D), Color(0xFF132D63), Color(0xFF0A1730))
        lower.contains("icici") -> listOf(Color(0xFF3E1217), Color(0xFF7C241D), Color(0xFF280D11))
        lower.contains("sbi") -> listOf(Color(0xFF0B2545), Color(0xFF1B4965), Color(0xFF091B33))
        lower.contains("axis") -> listOf(Color(0xFF420D25), Color(0xFF7B1643), Color(0xFF290817))
        lower.contains("kotak") -> listOf(Color(0xFF1F1215), Color(0xFF6B141E), Color(0xFF151926))
        lower.contains("idfc") -> listOf(Color(0xFF3B1018), Color(0xFF5D1A26), Color(0xFF1C1014))
        lower.contains("amex") || lower.contains("american express") -> listOf(Color(0xFF1E293B), Color(0xFF475569), Color(0xFF0F172A))
        lower.contains("au ") -> listOf(Color(0xFF2D193C), Color(0xFF582C73), Color(0xFF1A1024))
        lower.contains("onecard") -> listOf(Color(0xFF0B0B0D), Color(0xFF22242A), Color(0xFF09090B))
        else -> listOf(CredObsidianStart, CredObsidianMid, CredObsidianEnd)
    }
}

private fun formatCredInr(amount: Double): String {
    val formatter = NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN")).apply {
        maximumFractionDigits = if (amount % 1.0 == 0.0) 0 else 2
    }
    return "₹${formatter.format(amount)}"
}
