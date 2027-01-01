package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Shared visual tokens for the unified sleek transaction cards used across
 * Expenses, Income, Bills & Recharges, Bank Sync, Pending Auto-Tracked,
 * Calendar, and Statement Import screens.
 */
object SleekTxTokens {
    val CardBackground = Color(0xFFFFFFFF)
    val CardBorder = Color(0xFFE6EBF3)
    val CardRadius = 18.dp

    val IconDiscBg = Color(0xFFF3F5FA)
    val TitleInk = Color(0xFF0F172A)
    val SubtitleSlate = Color(0xFF64748B)
    val MutedSlate = Color(0xFF94A3B8)
    val SectionHeaderSlate = Color(0xFF64748B)

    val ExpenseAmountInk = Color(0xFFDC2626)
    val IncomeAmountEmerald = Color(0xFF059669)
    val FailedAmountRose = Color(0xFFDC2626)

    // Soft pastel pill palettes with crisp leading dot
    val SuccessBg = Color(0xFFE7F8F0)
    val SuccessDot = Color(0xFF10B981)
    val SuccessText = Color(0xFF059669)

    val PendingBg = Color(0xFFFEF3C7)
    val PendingDot = Color(0xFFF59E0B)
    val PendingText = Color(0xFFB45309)

    val FailedBg = Color(0xFFFEE2E2)
    val FailedDot = Color(0xFFEF4444)
    val FailedText = Color(0xFFDC2626)

    val InfoBg = Color(0xFFE0F2FE)
    val InfoDot = Color(0xFF0284C7)
    val InfoText = Color(0xFF0369A1)

    val NeutralBg = Color(0xFFF1F5F9)
    val NeutralDot = Color(0xFF64748B)
    val NeutralText = Color(0xFF475569)
}

enum class SleekTxStatusTone(
    val bg: Color,
    val dot: Color,
    val text: Color
) {
    SUCCESS(SleekTxTokens.SuccessBg, SleekTxTokens.SuccessDot, SleekTxTokens.SuccessText),
    PENDING(SleekTxTokens.PendingBg, SleekTxTokens.PendingDot, SleekTxTokens.PendingText),
    FAILED(SleekTxTokens.FailedBg, SleekTxTokens.FailedDot, SleekTxTokens.FailedText),
    INFO(SleekTxTokens.InfoBg, SleekTxTokens.InfoDot, SleekTxTokens.InfoText),
    NEUTRAL(SleekTxTokens.NeutralBg, SleekTxTokens.NeutralDot, SleekTxTokens.NeutralText)
}

/**
 * Clean uppercase tracked section header matching the sleek transaction feed aesthetic.
 */
@Composable
fun SleekTransactionSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title.uppercase(),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.9.sp,
            color = SleekTxTokens.SectionHeaderSlate,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        trailing?.invoke()
    }
}

/**
 * Pure white rounded card shell with hairline border and subtle ambient elevation.
 * Keeps click semantics clean and reliable without wrapping scrollable lists in .clip().
 */
@Composable
fun SleekTransactionCardShell(
    modifier: Modifier = Modifier,
    backgroundColor: Color = SleekTxTokens.CardBackground,
    borderColor: Color = SleekTxTokens.CardBorder,
    elevation: Dp = 1.5.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(SleekTxTokens.CardRadius),
        color = backgroundColor,
        shadowElevation = elevation,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(contentPadding),
            content = content
        )
    }
}

/**
 * Signature soft circular mist disc holding a crisp colored transaction icon.
 */
@Composable
fun SleekTransactionIconDisc(
    icon: ImageVector,
    iconTint: Color,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    discSize: Dp = 44.dp,
    iconSize: Dp = 21.dp,
    discColor: Color = SleekTxTokens.IconDiscBg
) {
    Box(
        modifier = modifier
            .size(discSize)
            .clip(CircleShape)
            .background(discColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Signature pastel rounded status capsule with leading colored dot (e.g. ● PAID, ● CREDITED, ● SUCCESS, ● PENDING).
 */
@Composable
fun SleekTransactionStatusPill(
    label: String,
    tone: SleekTxStatusTone,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = tone.bg
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 7.dp else 9.dp,
                vertical = if (compact) 2.dp else 3.5.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(if (compact) 5.dp else 6.dp)
                    .clip(CircleShape)
                    .background(tone.dot)
            )
            Text(
                text = label.uppercase(),
                fontSize = if (compact) 9.sp else 10.sp,
                lineHeight = if (compact) 11.sp else 13.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = if (compact) 0.35.sp else 0.45.sp,
                color = tone.text,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
