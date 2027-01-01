@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.model.UserProfile
import com.example.ui.theme.*
import kotlin.math.abs

data class DashboardTrendMetric(
    val isPositive: Boolean,
    val label: String
)

object DashboardHeaderFormatter {
    fun formatCurrency(amount: Double, currencySymbol: String, includeDecimals: Boolean = true): String {
        val safe = if (amount.isNaN() || amount.isInfinite()) 0.0 else amount
        val sign = if (safe < 0) "-" else ""
        val magnitude = abs(safe)
        val formatted = if (includeDecimals) {
            "%,.2f".format(magnitude)
        } else {
            "%,.0f".format(magnitude)
        }
        return "$sign$currencySymbol$formatted"
    }

    fun computeTrend(totalIncome: Double, totalExpenses: Double, netBalance: Double): DashboardTrendMetric {
        val safeIncome = if (totalIncome.isNaN() || totalIncome.isInfinite()) 0.0 else totalIncome
        val safeExpenses = if (totalExpenses.isNaN() || totalExpenses.isInfinite()) 0.0 else totalExpenses
        val safeNet = if (netBalance.isNaN() || netBalance.isInfinite()) 0.0 else netBalance

        return when {
            safeIncome <= 0.0 && safeExpenses <= 0.0 -> DashboardTrendMetric(
                isPositive = true,
                label = "Ready to track this month"
            )
            safeIncome > 0.0 && safeNet >= 0.0 -> {
                val savingsPct = ((safeNet / safeIncome) * 100.0).coerceIn(0.0, 100.0)
                DashboardTrendMetric(
                    isPositive = true,
                    label = "${"%.1f".format(savingsPct)}% saved of income"
                )
            }
            safeIncome > 0.0 -> {
                val overspendPct = ((abs(safeNet) / safeIncome) * 100.0).coerceAtMost(999.9)
                DashboardTrendMetric(
                    isPositive = false,
                    label = "${"%.1f".format(overspendPct)}% over monthly income"
                )
            }
            else -> DashboardTrendMetric(
                isPositive = false,
                label = "Add income to track savings rate"
            )
        }
    }
}

/**
 * Full-bleed luxury emerald gradient Dashboard header inspired by modern wealth apps:
 * - Top row: Menu (≡), Period dropdown (Overview / Month v), Notification Bell with unread dot
 * - Focal Current Balance + right-aligned circular frosted Privacy Eye toggle + trend indicator
 * - Two floating Pearl White Income (green ↑ badge) & Expenses (coral ↓ badge) cards straddling the hero edge
 */
@Composable
fun PremiumDashboardHeroHeader(
    periodLabel: String,
    currencySymbol: String,
    currentBalance: Double,
    totalIncome: Double,
    totalExpenses: Double,
    isPrivacyVisible: Boolean,
    activeLedgerTab: String,
    unreadAlertsCount: Int,
    needsAutoTrackPermission: Boolean,
    onOpenMenu: () -> Unit,
    onOpenPeriodPicker: () -> Unit,
    onOpenNotifications: () -> Unit,
    onTogglePrivacy: () -> Unit,
    onSelectIncomeCard: () -> Unit,
    onSelectExpensesCard: () -> Unit,
    modifier: Modifier = Modifier
) {
    val trend = DashboardHeaderFormatter.computeTrend(totalIncome, totalExpenses, currentBalance)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .testTag("premium_dashboard_hero")
    ) {
        val isCompact = maxWidth < 360.dp
        val isWide = maxWidth >= 600.dp
        val horizontalPad = if (isWide) 24.dp else 18.dp
        val balanceFontSize = when {
            isCompact -> 30.sp
            isWide -> 40.sp
            else -> 36.sp
        }
        val statValueFontSize = if (isCompact) 15.sp else 18.sp

        Box(modifier = Modifier.fillMaxWidth()) {
            // 1. Signature Midnight Navy Gradient Backdrop with Subtle Sapphire Illumination
            // Uses matchParentSize() with bottom padding so the floating Income & Expenses cards
            // straddle the rounded bottom edge while staying 100% inside parent hit-testing bounds.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .padding(bottom = 42.dp)
                    .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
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
                                    Color(0xFF2563EB).copy(alpha = 0.42f),
                                    Color(0xFF1D4ED8).copy(alpha = 0.14f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.14f, size.height * 0.20f),
                                radius = size.width * 0.65f
                            ),
                            radius = size.width * 0.65f,
                            center = Offset(size.width * 0.14f, size.height * 0.20f)
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFF38BDF8).copy(alpha = 0.16f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.90f, size.height * 0.72f),
                                radius = size.width * 0.45f
                            ),
                            radius = size.width * 0.45f,
                            center = Offset(size.width * 0.90f, size.height * 0.72f)
                        )
                    }
            )

            // 2. Foreground Content: Top Bar + Hero Balance + Floating Income & Expenses Cards
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding(),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 840.dp)
                        .padding(horizontal = horizontalPad)
                        .padding(top = 10.dp, bottom = 6.dp)
                ) {
                    // Top Bar: Menu (≡) | Period Dropdown (Month Year ⌄) | Notification Bell
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = onOpenMenu,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .testTag("dashboard_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Menu,
                                contentDescription = "Open menu and tools",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        Surface(
                            onClick = onOpenPeriodPicker,
                            shape = RoundedCornerShape(20.dp),
                            color = Color.White.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .testTag("calendar_header_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = periodLabel,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(
                                    imageVector = Icons.Filled.KeyboardArrowDown,
                                    contentDescription = "Select month or date range",
                                    tint = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        IconButton(
                            onClick = onOpenNotifications,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .testTag("notifications_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (unreadAlertsCount > 0) Icons.Filled.NotificationsActive else Icons.Outlined.Notifications,
                                    contentDescription = "Notifications and approvals",
                                    tint = Color.White,
                                    modifier = Modifier.size(23.dp)
                                )
                                if (unreadAlertsCount > 0 || needsAutoTrackPermission) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .offset(x = 1.dp, y = (-1).dp)
                                            .size(9.dp)
                                            .clip(CircleShape)
                                            .background(PremiumExpenseBadgeCoral)
                                            .border(1.5.dp, IndNavyHeader, CircleShape)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Hero Balance Row + Circular Frosted Eye Toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Current Balance",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = Color.White.copy(alpha = 0.78f)
                            )
                            Text(
                                text = if (!isPrivacyVisible) {
                                    "$currencySymbol••••••"
                                } else {
                                    DashboardHeaderFormatter.formatCurrency(currentBalance, currencySymbol, includeDecimals = true)
                                },
                                fontSize = balanceFontSize,
                                lineHeight = (balanceFontSize.value + 4f).sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("dashboard_hero_balance_text")
                            )
                        }

                        IconButton(
                            onClick = onTogglePrivacy,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.13f))
                                .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                                .testTag("dashboard_privacy_toggle")
                        ) {
                            Icon(
                                imageVector = if (isPrivacyVisible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                                contentDescription = if (isPrivacyVisible) "Hide amounts" else "Show amounts",
                                tint = Color.White.copy(alpha = 0.92f),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // Subtle Trend Indicator
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.testTag("dashboard_hero_trend_row")
                    ) {
                        Icon(
                            imageVector = if (trend.isPositive) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward,
                            contentDescription = null,
                            tint = if (trend.isPositive) Color(0xFF4ADE80) else Color(0xFFFCA5A5),
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = trend.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (trend.isPositive) Color(0xFFA7F3D0) else Color(0xFFFECACA),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    // Overlapping Crisp White Income & Expenses Stat Cards
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HeroSummaryPillCard(
                            label = "Income",
                            labelColor = IndGreenDark,
                            amountText = if (!isPrivacyVisible) "$currencySymbol••••"
                            else DashboardHeaderFormatter.formatCurrency(totalIncome, currencySymbol, includeDecimals = true),
                            valueColor = IndGreenDark,
                            valueFontSize = statValueFontSize,
                            badgeColor = PremiumIncomeBadgeGreen,
                            badgeIcon = Icons.Filled.ArrowUpward,
                            isSelected = activeLedgerTab == "CREDITS",
                            selectedBorderColor = IndGreen,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("dashboard_income_summary_card"),
                            onClick = onSelectIncomeCard
                        )
                        HeroSummaryPillCard(
                            label = "Expenses",
                            labelColor = IndRed,
                            amountText = if (!isPrivacyVisible) "$currencySymbol••••"
                            else DashboardHeaderFormatter.formatCurrency(totalExpenses, currencySymbol, includeDecimals = true),
                            valueColor = IndRed,
                            valueFontSize = statValueFontSize,
                            badgeColor = PremiumExpenseBadgeCoral,
                            badgeIcon = Icons.Filled.ArrowDownward,
                            isSelected = activeLedgerTab == "DEBITS",
                            selectedBorderColor = IndRed,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("dashboard_expense_summary_card"),
                            onClick = onSelectExpensesCard
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroSummaryPillCard(
    label: String,
    labelColor: Color,
    amountText: String,
    valueColor: Color = IndTextPrimary,
    valueFontSize: androidx.compose.ui.unit.TextUnit,
    badgeColor: Color,
    badgeIcon: ImageVector,
    isSelected: Boolean,
    selectedBorderColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 82.dp),
        shape = RoundedCornerShape(18.dp),
        color = IndSurface,
        shadowElevation = if (isSelected) 6.dp else 4.dp,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) selectedBorderColor.copy(alpha = 0.55f) else IndBorderSubtle
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = labelColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = amountText,
                    fontSize = valueFontSize,
                    fontWeight = FontWeight.ExtraBold,
                    color = valueColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(badgeColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = badgeIcon,
                    contentDescription = label,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Clean Quick Tools & Account Menu opened from the top-left Menu (≡) button so Import Statement,
 * Prefill Recurring, Manage Base Salary, Custom Categories, and Profile remain 1-tap accessible
 * without cluttering the Dashboard canvas.
 */
@Composable
fun DashboardQuickMenuSheet(
    userProfile: UserProfile?,
    periodLabel: String,
    onDismiss: () -> Unit,
    onOpenProfile: () -> Unit,
    onImportStatement: () -> Unit,
    onPrefillRecurring: () -> Unit,
    onManageIncomeSalary: () -> Unit,
    onManageCustomCategories: () -> Unit,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = IndSurface,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        DashboardQuickMenuContent(
            userProfile = userProfile,
            periodLabel = periodLabel,
            onDismiss = onDismiss,
            onOpenProfile = onOpenProfile,
            onImportStatement = onImportStatement,
            onPrefillRecurring = onPrefillRecurring,
            onManageIncomeSalary = onManageIncomeSalary,
            onManageCustomCategories = onManageCustomCategories,
            onPreviousMonth = onPreviousMonth,
            onNextMonth = onNextMonth
        )
    }
}

@Composable
fun DashboardQuickMenuContent(
    userProfile: UserProfile?,
    periodLabel: String,
    onDismiss: () -> Unit,
    onOpenProfile: () -> Unit,
    onImportStatement: () -> Unit,
    onPrefillRecurring: () -> Unit,
    onManageIncomeSalary: () -> Unit,
    onManageCustomCategories: () -> Unit,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .testTag("dashboard_quick_menu_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
            // Profile Header Row
            val profilePic = userProfile?.profilePicUri?.takeIf { it.isNotBlank() }
                ?: userProfile?.profileImageUri?.takeIf { it.isNotBlank() }
            val displayName = userProfile?.name?.takeIf { it.isNotBlank() && it != "Signed Out" } ?: "FinMoney Account"
            val subtitle = userProfile?.email?.takeIf { it.isNotBlank() } ?: "View profile & cloud sync settings"

            Surface(
                onClick = {
                    onDismiss()
                    onOpenProfile()
                },
                shape = RoundedCornerShape(16.dp),
                color = IndCardSecondary,
                border = BorderStroke(1.dp, IndBorderSubtle),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("menu_open_profile_item")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(MidnightHeroGradient)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!profilePic.isNullOrBlank()) {
                            AsyncImage(
                                model = profilePic,
                                contentDescription = "Profile",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Text(
                                text = displayName.trim().take(1).uppercase(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = IndNavyHeader,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = IndTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = IndTextMuted
                    )
                }
            }

            // Quick Month Stepper
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Active Period: $periodLabel",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = IndTextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedIconButton(
                        onClick = onPreviousMonth,
                        modifier = Modifier.size(40.dp).testTag("menu_prev_month_button")
                    ) {
                        Icon(Icons.Filled.ChevronLeft, contentDescription = "Previous month")
                    }
                    OutlinedIconButton(
                        onClick = onNextMonth,
                        modifier = Modifier.size(40.dp).testTag("menu_next_month_button")
                    ) {
                        Icon(Icons.Filled.ChevronRight, contentDescription = "Next month")
                    }
                }
            }

            HorizontalDivider(color = IndBorderSubtle)

            Text(
                text = "QUICK TOOLS",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
                color = IndTextMuted,
                letterSpacing = 0.8.sp
            )

            MenuActionRow(
                icon = Icons.Filled.FileUpload,
                iconBg = IndBlueLight,
                iconTint = IndNavyHeader,
                title = "Import Bank Statement",
                subtitle = "Parse CSV or PDF statement transactions",
                testTag = "menu_import_statement_item",
                onClick = {
                    onDismiss()
                    onImportStatement()
                }
            )
            MenuActionRow(
                icon = Icons.Filled.Repeat,
                iconBg = IndGreenLight,
                iconTint = IndGreenDark,
                title = "Prefill Recurring Entries",
                subtitle = "Copy recurring bills, EMIs & salary into $periodLabel",
                testTag = "menu_prefill_recurring_item",
                onClick = {
                    onDismiss()
                    onPrefillRecurring()
                }
            )
            MenuActionRow(
                icon = Icons.Filled.AccountBalanceWallet,
                iconBg = IndGreenLight,
                iconTint = IndGreenDark,
                title = "Manage Base Salary & Credits",
                subtitle = "Edit monthly salary and recurring credit sources",
                testTag = "menu_manage_salary_item",
                onClick = {
                    onDismiss()
                    onManageIncomeSalary()
                }
            )
            MenuActionRow(
                icon = Icons.Filled.Category,
                iconBg = IndAmberLight,
                iconTint = IndAmber,
                title = "Custom Categories",
                subtitle = "Create, rename, or remove personal expense categories",
                testTag = "menu_custom_categories_item",
                onClick = {
                    onDismiss()
                    onManageCustomCategories()
                }
            )

            Spacer(modifier = Modifier.height(10.dp))
    }
}

@Composable
private fun MenuActionRow(
    icon: ImageVector,
    iconBg: Color,
    iconTint: Color,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = IndSurface,
        border = BorderStroke(1.dp, IndBorderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = IndTextPrimary
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = IndTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = IndTextMuted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
