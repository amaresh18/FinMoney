package com.example.ui.analytics

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.CategorySummary
import com.example.ui.components.CategoryIconBadge
import com.example.ui.components.categorySummaryStoredIcon
import com.example.ui.components.customCategoryTint
import com.example.ui.theme.*
import kotlin.math.abs

/**
 * Executive Midnight Navy Hero Card for Analytics:
 * Combines navigation, period selector, privacy toggle, focal Net Cash Flow,
 * animated circular Savings Rate Gauge, and 3-column Income/Outflow/Daily Burn strip.
 */
@Composable
fun AnalyticsExecutiveHeroCard(
    periodLabel: String,
    currencySymbol: String,
    metrics: AnalyticsExecutiveMetrics,
    isPrivacyVisible: Boolean,
    onBack: () -> Unit,
    onOpenPeriodPicker: () -> Unit,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onTogglePrivacy: () -> Unit,
    onOpenIncomeBreakdown: () -> Unit,
    fullBleed: Boolean = true,
    modifier: Modifier = Modifier
) {
    val healthBadgeBg = when (metrics.healthTier) {
        SavingsHealthTier.EXCELLENT -> IndGreen.copy(alpha = 0.24f)
        SavingsHealthTier.HEALTHY -> Color(0xFF38BDF8).copy(alpha = 0.22f)
        SavingsHealthTier.TIGHT -> IndAmber.copy(alpha = 0.24f)
        SavingsHealthTier.DEFICIT -> IndRed.copy(alpha = 0.26f)
        SavingsHealthTier.NO_DATA -> Color.White.copy(alpha = 0.14f)
    }
    val healthBadgeText = when (metrics.healthTier) {
        SavingsHealthTier.EXCELLENT -> Color(0xFF6EE7B7)
        SavingsHealthTier.HEALTHY -> Color(0xFF7DD3FC)
        SavingsHealthTier.TIGHT -> Color(0xFFFDE68A)
        SavingsHealthTier.DEFICIT -> Color(0xFFFCA5A5)
        SavingsHealthTier.NO_DATA -> Color.White.copy(alpha = 0.85f)
    }

    val heroShape = if (fullBleed) {
        RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)
    } else {
        RoundedCornerShape(24.dp)
    }

    Surface(
        shape = heroShape,
        color = IndNavyHeader,
        shadowElevation = 8.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("analytics_executive_hero")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF0A162E),
                            IndNavyHeader,
                            Color(0xFF102A57)
                        )
                    )
                )
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color(0xFF2563EB).copy(alpha = 0.40f),
                                Color(0xFF1D4ED8).copy(alpha = 0.14f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.15f, size.height * 0.18f),
                            radius = size.width * 0.64f
                        ),
                        radius = size.width * 0.64f,
                        center = Offset(size.width * 0.15f, size.height * 0.18f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color(0xFF38BDF8).copy(alpha = 0.18f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.88f, size.height * 0.78f),
                            radius = size.width * 0.48f
                        ),
                        radius = size.width * 0.48f,
                        center = Offset(size.width * 0.88f, size.height * 0.78f)
                    )
                },
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp)
                    .let { if (fullBleed) it.statusBarsPadding() else it }
                    .padding(
                        start = 18.dp,
                        end = 18.dp,
                        top = if (fullBleed) 12.dp else 14.dp,
                        bottom = 18.dp
                    ),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Top Bar: Back | Period Dropdown | Prev / Next / Eye
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f))
                            .testTag("analytics_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to Dashboard",
                            tint = Color.White,
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    Surface(
                        onClick = onOpenPeriodPicker,
                        shape = RoundedCornerShape(18.dp),
                        color = Color.White.copy(alpha = 0.10f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(horizontal = 8.dp)
                            .heightIn(min = 40.dp)
                            .testTag("analytics_period_picker_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = periodLabel,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = "Select analytics period",
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = onPreviousMonth,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.11f))
                                .testTag("analytics_prev_month_button")
                        ) {
                            Icon(Icons.Filled.ChevronLeft, contentDescription = "Previous Month", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = onNextMonth,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.11f))
                                .testTag("analytics_next_month_button")
                        ) {
                            Icon(Icons.Filled.ChevronRight, contentDescription = "Next Month", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = onTogglePrivacy,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.11f))
                                .testTag("analytics_privacy_toggle")
                        ) {
                            Icon(
                                imageVector = if (isPrivacyVisible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                                contentDescription = if (isPrivacyVisible) "Hide amounts" else "Show amounts",
                                tint = Color(0xFF93C5FD),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Focal Net Cash Flow + Circular Savings Rate Ring
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "NET CASH FLOW",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White.copy(alpha = 0.72f),
                                letterSpacing = 0.9.sp
                            )
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = healthBadgeBg,
                                modifier = Modifier
                                    .semantics(mergeDescendants = true) {}
                                    .testTag("analytics_health_badge")
                            ) {
                                Text(
                                    text = metrics.healthTier.label,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = healthBadgeText,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }

                        Text(
                            text = if (!isPrivacyVisible) "$currencySymbol••••••"
                            else AnalyticsMetricsEngine.formatFullCurrency(metrics.netSavings, currencySymbol),
                            fontSize = 32.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (metrics.netSavings >= 0) Color.White else Color(0xFFFCA5A5),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("analytics_net_savings_value")
                        )

                        Text(
                            text = when {
                                metrics.savingsRatePercent != null && metrics.savingsRatePercent >= 0 ->
                                    "Retaining ${"%.1f".format(metrics.savingsRatePercent)}% of monthly inflows"
                                metrics.savingsRatePercent != null ->
                                    "Outflow exceeded inflows by ${"%.1f".format(abs(metrics.savingsRatePercent))}%"
                                metrics.totalOutflow > 0 -> "Add income to calculate savings rate"
                                else -> "No transactions recorded in this period"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    SavingsRateRingGauge(
                        savingsRatePercent = metrics.savingsRatePercent,
                        isPrivacyVisible = isPrivacyVisible
                    )
                }

                // Bottom 3-Column Glass Strip: Income (tappable) | Outflow | Daily Burn
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White.copy(alpha = 0.09f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(onClick = onOpenIncomeBreakdown)
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                .testTag("analytics_income_breakdown_trigger"),
                            horizontalAlignment = Alignment.Start
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text("Income", fontSize = 11.sp, color = Color(0xFF93C5FD), fontWeight = FontWeight.SemiBold)
                                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Income breakdown", tint = Color(0xFF93C5FD), modifier = Modifier.size(14.dp))
                            }
                            Text(
                                text = if (!isPrivacyVisible) "$currencySymbol••••"
                                else AnalyticsMetricsEngine.formatCompactCurrency(metrics.totalIncome, currencySymbol),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF6EE7B7),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(28.dp)
                                .background(Color.White.copy(alpha = 0.16f))
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Outflow", fontSize = 11.sp, color = Color.White.copy(alpha = 0.72f), fontWeight = FontWeight.Medium)
                            Text(
                                text = if (!isPrivacyVisible) "$currencySymbol••••"
                                else AnalyticsMetricsEngine.formatCompactCurrency(metrics.totalOutflow, currencySymbol),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFFFCA5A5),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(28.dp)
                                .background(Color.White.copy(alpha = 0.16f))
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp),
                            horizontalAlignment = Alignment.End
                        ) {
                            Text("Daily Avg", fontSize = 11.sp, color = Color.White.copy(alpha = 0.72f), fontWeight = FontWeight.Medium)
                            Text(
                                text = if (!isPrivacyVisible) "$currencySymbol•••"
                                else AnalyticsMetricsEngine.formatCompactCurrency(metrics.dailyAverageSpend, currencySymbol),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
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

@Composable
private fun SavingsRateRingGauge(
    savingsRatePercent: Double?,
    isPrivacyVisible: Boolean
) {
    val targetSweep = when {
        savingsRatePercent == null -> 0f
        savingsRatePercent <= 0.0 -> 0.08f
        else -> (savingsRatePercent / 100.0).toFloat().coerceIn(0f, 1f)
    }
    val animatedProgress by animateFloatAsState(
        targetValue = targetSweep,
        animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing),
        label = "SavingsGaugeProgress"
    )
    val ringColor = when {
        savingsRatePercent == null -> Color(0xFF60A5FA)
        savingsRatePercent >= 25.0 -> Color(0xFF34D399)
        savingsRatePercent >= 0.0 -> Color(0xFF60A5FA)
        else -> Color(0xFFF87171)
    }

    Box(
        modifier = Modifier.size(72.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 6.5.dp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            drawArc(
                color = Color.White.copy(alpha = 0.14f),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
            if (animatedProgress > 0f) {
                drawArc(
                    color = ringColor,
                    startAngle = -90f,
                    sweepAngle = 360f * animatedProgress,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = when {
                    !isPrivacyVisible -> "••%"
                    savingsRatePercent == null -> "—"
                    else -> "${savingsRatePercent.toInt()}%"
                },
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                maxLines = 1
            )
            Text(
                text = if ((savingsRatePercent ?: 0.0) < 0) "deficit" else "saved",
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = 0.72f),
                maxLines = 1
            )
        }
    }
}

@Composable
fun AnalyticsSectionFilterBar(
    selected: AnalyticsSectionFilter,
    onSelect: (AnalyticsSectionFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = IndSurface,
        border = BorderStroke(1.dp, IndBorder),
        shadowElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("analytics_section_filter_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            AnalyticsSectionFilter.entries.forEach { tab ->
                val isSelected = tab == selected
                Surface(
                    onClick = { onSelect(tab) },
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) IndNavyHeader else Color.Transparent,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("analytics_filter_${tab.name}")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 2.dp)) {
                        Text(
                            text = tab.label,
                            fontSize = 11.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                            color = if (isSelected) Color.White else IndTextSecondary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AnalyticsExecutiveInsightsGrid(
    metrics: AnalyticsExecutiveMetrics,
    currencySymbol: String,
    isPrivacyVisible: Boolean,
    onInspectTopCategory: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .testTag("analytics_insights_grid")
    ) {
        val stackVertically = maxWidth < 310.dp

        @Composable
        fun SettlementCard(mod: Modifier) {
            InsightBentoCard(
                title = "BILL SETTLEMENT",
                accentIcon = Icons.Filled.TaskAlt,
                accentBg = IndBlueLight,
                accentTint = IndNavyHeader,
                modifier = mod.testTag("analytics_settlement_card")
            ) {
                val pct = (metrics.paidRatio * 100f).toInt()
                Text(
                    text = if (!isPrivacyVisible) "••% Paid" else "$pct% Paid",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = IndNavyHeader,
                    maxLines = 1
                )
                LinearProgressIndicator(
                    progress = { metrics.paidRatio },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = IndNavyHeader,
                    trackColor = IndCardSecondary
                )
                Text(
                    text = if (!isPrivacyVisible) "Pending ••••"
                    else if (metrics.pendingAmount > 0) "Pending ${AnalyticsMetricsEngine.formatCompactCurrency(metrics.pendingAmount, currencySymbol)}"
                    else "All bills cleared",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (metrics.pendingAmount > 0) IndRed else IndGreenDark,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        @Composable
        fun PaymentMixCard(mod: Modifier) {
            InsightBentoCard(
                title = "PAYMENT MIX",
                accentIcon = Icons.Filled.CreditCard,
                accentBg = IndPurpleLight,
                accentTint = IndPurple,
                modifier = mod.testTag("analytics_payment_mix_card")
            ) {
                val ccPct = metrics.creditCardSharePercent.toInt()
                val bankPct = (100 - ccPct).coerceIn(0, 100)
                Text(
                    text = if (!isPrivacyVisible) "••% Card" else if (metrics.totalOutflow <= 0) "No spend" else "$ccPct% Card",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = IndNavyHeader,
                    maxLines = 1
                )
                LinearProgressIndicator(
                    progress = { (metrics.creditCardSharePercent / 100.0).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = IndPurple,
                    trackColor = IndBlueLight
                )
                Text(
                    text = if (!isPrivacyVisible) "Bank ••••"
                    else "Bank/UPI $bankPct% · CC ${AnalyticsMetricsEngine.formatCompactCurrency(metrics.creditCardDebits, currencySymbol)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = IndTextSecondary,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        @Composable
        fun MomVelocityCard(mod: Modifier) {
            val delta = metrics.monthOverMonthDeltaPercent
            val isSpendDown = delta != null && delta <= 0.0
            InsightBentoCard(
                title = "VS ${metrics.previousMonthLabel.uppercase()}",
                accentIcon = if (isSpendDown) Icons.AutoMirrored.Filled.TrendingDown else Icons.AutoMirrored.Filled.TrendingUp,
                accentBg = if (delta == null) IndCardSecondary else if (isSpendDown) IndGreenLight else IndRedLight,
                accentTint = if (delta == null) IndTextSecondary else if (isSpendDown) IndGreenDark else IndRed,
                modifier = mod.testTag("analytics_mom_velocity_card")
            ) {
                Text(
                    text = when {
                        !isPrivacyVisible -> "••%"
                        delta == null -> "Baseline"
                        delta > 0 -> "+${"%.1f".format(delta)}%"
                        else -> "${"%.1f".format(delta)}%"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = when {
                        delta == null -> IndNavyHeader
                        isSpendDown -> IndGreenDark
                        else -> IndRed
                    },
                    maxLines = 1
                )
                Text(
                    text = when {
                        !isPrivacyVisible -> "Prior month ••••"
                        delta == null -> "No spend in ${metrics.previousMonthLabel}"
                        isSpendDown -> "Lower than ${metrics.previousMonthLabel} (${AnalyticsMetricsEngine.formatCompactCurrency(metrics.previousMonthSpend, currencySymbol)})"
                        else -> "Higher than ${metrics.previousMonthLabel} (${AnalyticsMetricsEngine.formatCompactCurrency(metrics.previousMonthSpend, currencySymbol)})"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = IndTextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        @Composable
        fun TopDriverCard(mod: Modifier) {
            InsightBentoCard(
                title = "TOP CATEGORY",
                accentIcon = Icons.Filled.EmojiEvents,
                accentBg = IndAmberLight,
                accentTint = IndAmber,
                onClick = if (metrics.topCategoryName != null) onInspectTopCategory else null,
                modifier = mod.testTag("analytics_top_category_card")
            ) {
                Text(
                    text = metrics.topCategoryName ?: "None yet",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = IndNavyHeader,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = when {
                        metrics.topCategoryName == null -> "Log expenses to see top driver"
                        !isPrivacyVisible -> "•••• of outflow"
                        else -> "${AnalyticsMetricsEngine.formatCompactCurrency(metrics.topCategoryAmount, currencySymbol)} · ${metrics.topCategorySharePercent.toInt()}% share"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = IndTextSecondary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (stackVertically) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettlementCard(Modifier.fillMaxWidth())
                PaymentMixCard(Modifier.fillMaxWidth())
                MomVelocityCard(Modifier.fillMaxWidth())
                TopDriverCard(Modifier.fillMaxWidth())
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SettlementCard(Modifier.weight(1f))
                    PaymentMixCard(Modifier.weight(1f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MomVelocityCard(Modifier.weight(1f))
                    TopDriverCard(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun InsightBentoCard(
    title: String,
    accentIcon: androidx.compose.ui.graphics.vector.ImageVector,
    accentBg: Color,
    accentTint: Color,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier
            .heightIn(min = 108.dp)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it },
        shape = RoundedCornerShape(18.dp),
        color = IndSurface,
        border = BorderStroke(1.dp, IndBorderSubtle),
        shadowElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = IndTextMuted,
                    letterSpacing = 0.6.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(accentBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(accentIcon, contentDescription = null, tint = accentTint, modifier = Modifier.size(14.dp))
                }
            }
            content()
        }
    }
}

/**
 * Interactive 6-Month Spending Velocity Chart inspired by Mercury & Copilot Money.
 * Tap any month bar to switch Analytics directly to that month.
 */
@Composable
fun SixMonthSpendingTrendCard(
    points: List<MonthlySpendPoint>,
    currencySymbol: String,
    isPrivacyVisible: Boolean,
    onSelectMonthYear: (month: Int, year: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val maxSpent = remember(points) {
        points.maxOfOrNull { it.totalSpent }?.takeIf { it > 0.0 } ?: 1.0
    }
    val hasAnySpend = remember(points) { points.any { it.totalSpent > 0.0 } }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = IndSurface,
        border = BorderStroke(1.dp, IndBorderSubtle),
        shadowElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("analytics_six_month_trend_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "6-Month Spending Velocity",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = IndNavyHeader
                    )
                    Text(
                        text = "Tap any month to jump directly to its breakdown",
                        style = MaterialTheme.typography.labelSmall,
                        color = IndTextSecondary
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = IndBlueLight
                ) {
                    Text(
                        text = "6M",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = IndNavyHeader,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (!hasAnySpend) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(96.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(IndCardSecondary.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Monthly spending bars will appear as you record expenses.",
                        style = MaterialTheme.typography.bodySmall,
                        color = IndTextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(152.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    points.forEachIndexed { idx, pt ->
                        val ratio = (pt.totalSpent / maxSpent).toFloat().coerceIn(0f, 1f)
                        val animatedRatio by animateFloatAsState(
                            targetValue = if (pt.totalSpent > 0.0) ratio.coerceAtLeast(0.08f) else 0.04f,
                            animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
                            label = "MonthBar_$idx"
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelectMonthYear(pt.month, pt.year) }
                                .padding(vertical = 2.dp)
                                .testTag("analytics_month_bar_$idx"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Bottom
                        ) {
                            Text(
                                text = when {
                                    pt.totalSpent <= 0.0 -> ""
                                    !isPrivacyVisible -> "••"
                                    else -> AnalyticsMetricsEngine.formatCompactCurrency(pt.totalSpent, currencySymbol)
                                },
                                fontSize = 9.sp,
                                fontWeight = if (pt.isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                color = if (pt.isSelected) IndNavyHeader else IndTextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.68f)
                                    .weight(1f),
                                contentAlignment = Alignment.BottomCenter
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .fillMaxHeight(animatedRatio)
                                        .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                                        .background(
                                            if (pt.isSelected) {
                                                Brush.verticalGradient(listOf(Color(0xFF1D4ED8), IndNavyHeader))
                                            } else if (pt.totalSpent > 0.0) {
                                                Brush.verticalGradient(listOf(Color(0xFF94A3B8), Color(0xFFCBD5E1)))
                                            } else {
                                                Brush.verticalGradient(listOf(IndBorderSubtle, IndBorderSubtle))
                                            }
                                        )
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = pt.shortLabel,
                                fontSize = 11.sp,
                                fontWeight = if (pt.isSelected) FontWeight.ExtraBold else FontWeight.Medium,
                                color = if (pt.isSelected) IndNavyHeader else IndTextSecondary,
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
fun RankedCategoryRowCard(
    rank: Int,
    category: CategorySummary,
    shareRatio: Float,
    currencySymbol: String,
    isPrivacyVisible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val barColor = remember(category.colorHex) {
        try {
            Color(android.graphics.Color.parseColor(category.colorHex))
        } catch (_: Exception) {
            IndBlue
        }
    }
    val rankBg = when (rank) {
        1 -> IndNavyHeader
        2 -> IndBlue
        3 -> IndBlueLight
        else -> IndCardSecondary
    }
    val rankText = when (rank) {
        1, 2 -> Color.White
        else -> IndNavyHeader
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = IndSurface,
        border = BorderStroke(1.dp, IndBorderSubtle),
        shadowElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("analytics_category_row_${category.categoryKey}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(rankBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "$rank",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = rankText
                        )
                    }

                    CategoryIconBadge(
                        categoryKey = if (category.categoryKey.startsWith(com.example.ui.components.CUSTOM_CATEGORY_FILTER_PREFIX, ignoreCase = true)) {
                            category.categoryName
                        } else {
                            category.categoryKey.ifBlank { category.categoryName }
                        },
                        storedIconName = categorySummaryStoredIcon(category),
                        customColor = customCategoryTint(category.colorHex)
                    )

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = category.categoryName,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                            color = IndTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${category.itemCount} items · ${category.paidCount} paid · ${(shareRatio * 100).toInt()}% share",
                            style = MaterialTheme.typography.labelSmall,
                            color = IndTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = if (!isPrivacyVisible) "$currencySymbol••••"
                        else AnalyticsMetricsEngine.formatFullCurrency(category.totalAmount, currencySymbol),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = IndNavyHeader,
                        maxLines = 1,
                        softWrap = false
                    )
                    if (category.yetToPayAmount > 0.0) {
                        Text(
                            text = if (!isPrivacyVisible) "•••• pending"
                            else "${AnalyticsMetricsEngine.formatCompactCurrency(category.yetToPayAmount, currencySymbol)} pending",
                            fontSize = 10.sp,
                            color = IndRed,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    } else {
                        Text(
                            text = "Settled",
                            fontSize = 10.sp,
                            color = IndGreenDark,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            LinearProgressIndicator(
                progress = { shareRatio.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = barColor,
                trackColor = IndCardSecondary
            )
        }
    }
}
