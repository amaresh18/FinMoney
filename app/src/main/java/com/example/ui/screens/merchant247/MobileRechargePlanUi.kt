@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.example.ui.screens.merchant247

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.IndBlue
import com.example.ui.theme.IndBlueLight
import com.example.ui.theme.IndBorder
import com.example.ui.theme.IndGreen
import com.example.ui.theme.IndGreenDark
import com.example.ui.theme.IndGreenLight
import com.example.ui.theme.IndNavyHeader
import com.example.ui.theme.IndTextMuted
import com.example.ui.theme.IndTextPrimary
import com.example.ui.theme.IndTextSecondary
import java.util.Locale

private val CredCharcoal = Color(0xFF141821)
private val JioSurfaceTint = Color(0xFFF3F6FC)
private val JioHighlightStart = Color(0xFFFFF4CC)
private val JioHighlightEnd = Color(0xFFFFE599)
private val JioHighlightRibbon = Color(0xFF5D3A00)

@Composable
internal fun RechargeCredTopHeader(
    operatorName: String,
    operatorLogoUrl: String,
    circleLabel: String,
    mobileNumber: String,
    showEditButton: Boolean,
    onBack: () -> Unit,
    onEditClick: () -> Unit
) {
    val eyebrow = buildString {
        if (operatorName.isNotBlank()) append(operatorName.uppercase(Locale.US))
        if (operatorName.isNotBlank() && circleLabel.isNotBlank()) append(" • ")
        if (circleLabel.isNotBlank()) append(circleLabel.uppercase(Locale.US))
        if (isEmpty()) append("PREPAID RECHARGE")
    }
    val headline = when {
        mobileNumber.isNotBlank() && operatorName.isNotBlank() -> "$operatorName • $mobileNumber"
        mobileNumber.isNotBlank() -> "Recharge $mobileNumber"
        else -> "Mobile Recharge"
    }

    Surface(
        color = Color.White,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("m247_recharge_back_btn")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = CredCharcoal
                )
            }

            if (operatorName.isNotBlank() || operatorLogoUrl.isNotBlank()) {
                OriginalBrandImageBadge(
                    name = operatorName,
                    categoryHint = "Mobile Recharge",
                    logoUrl = operatorLogoUrl,
                    size = 38.dp,
                    showBorder = true
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = eyebrow,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = IndTextSecondary,
                    letterSpacing = 0.6.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = headline,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = IndNavyHeader,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (showEditButton) {
                IconButton(
                    onClick = onEditClick,
                    modifier = Modifier.testTag("m247_recharge_edit_btn")
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .border(1.dp, IndBorder, CircleShape)
                            .background(Color.White),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = "Change number or operator",
                            tint = CredCharcoal,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun RechargePlanSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp),
        shape = RoundedCornerShape(999.dp),
        color = Color.White,
        border = BorderStroke(1.dp, IndBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = CredCharcoal,
                modifier = Modifier.size(20.dp)
            )
            Box(modifier = Modifier.weight(1f)) {
                if (query.isBlank()) {
                    Text(
                        text = "Search a plan or enter amount e.g. 349, 5G, OTT",
                        style = MaterialTheme.typography.bodyMedium,
                        color = IndTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = IndTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    cursorBrush = SolidColor(IndNavyHeader),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("m247_plan_search_input")
                )
            }
            if (query.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(JioSurfaceTint)
                        .clickable { onQueryChange("") },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Clear search",
                        tint = IndTextSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun RechargeCategoryTabStrip(
    tabs: List<PlanCategoryTab>,
    selectedTabId: String,
    onSelectTab: (String) -> Unit,
    onOpenMoreCategories: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().background(Color.White)) {
        Box(modifier = Modifier.fillMaxWidth()) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 86.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                items(tabs, key = { it.id }) { tab ->
                    val isSelected = tab.id == selectedTabId
                    Column(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable { onSelectTab(tab.id) }
                            .testTag("m247_plan_tab_${tab.id}"),
                        verticalArrangement = Arrangement.Bottom,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium,
                            color = if (isSelected) IndNavyHeader else IndTextSecondary,
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .height(2.5.dp)
                                .width(if (isSelected) 48.dp else 0.dp)
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                .background(if (isSelected) IndBlue else Color.Transparent)
                        )
                    }
                }
            }

            // MyJio-style floating "More >" pill button
            Surface(
                onClick = onOpenMoreCategories,
                shape = RoundedCornerShape(999.dp),
                color = IndBlue,
                shadowElevation = 2.dp,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp)
                    .minimumInteractiveComponentSize()
                    .heightIn(min = 34.dp)
                    .testTag("m247_plan_more_tabs_btn")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "More",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = "View all plan categories",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
        HorizontalDivider(color = IndBorder.copy(alpha = 0.7f), thickness = 1.dp)
    }
}

@Composable
internal fun RechargeQuickFilterStrip(
    chips: List<RechargeQuickChip>,
    activeFilterCount: Int,
    onOpenFilters: () -> Unit,
    onToggleChip: (String) -> Unit
) {
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White)
            .padding(vertical = 8.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        item {
            FilterChip(
                selected = activeFilterCount > 0,
                onClick = onOpenFilters,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.FilterList,
                        contentDescription = "Open filters",
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = {
                    Text(
                        text = if (activeFilterCount > 0) "Filters ($activeFilterCount)" else "Sort & Filter",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelMedium
                    )
                },
                shape = RoundedCornerShape(999.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = IndNavyHeader,
                    selectedLabelColor = Color.White,
                    selectedLeadingIconColor = Color.White,
                    containerColor = Color.White,
                    labelColor = IndNavyHeader,
                    iconColor = IndNavyHeader
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = activeFilterCount > 0,
                    borderColor = IndBorder,
                    selectedBorderColor = IndNavyHeader
                ),
                modifier = Modifier.testTag("m247_quick_filter_open_btn")
            )
        }

        items(chips, key = { it.id }) { chip ->
            FilterChip(
                selected = chip.isSelected,
                onClick = { onToggleChip(chip.id) },
                label = {
                    Text(
                        text = chip.label,
                        fontWeight = if (chip.isSelected) FontWeight.Bold else FontWeight.Medium,
                        style = MaterialTheme.typography.labelMedium
                    )
                },
                shape = RoundedCornerShape(999.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = IndBlueLight,
                    selectedLabelColor = IndBlue,
                    containerColor = Color.White,
                    labelColor = IndTextPrimary
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = chip.isSelected,
                    borderColor = IndBorder,
                    selectedBorderColor = IndBlue
                ),
                modifier = Modifier.testTag("m247_quick_chip_${chip.id}")
            )
        }
    }
}

@Composable
internal fun RechargeSectionHeader(
    title: String,
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable { onToggle() }
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "$title ($count)",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.ExtraBold,
            color = IndNavyHeader
        )
        Icon(
            imageVector = if (expanded) Icons.Filled.Remove else Icons.Filled.Add,
            contentDescription = if (expanded) "Collapse section" else "Expand section",
            tint = IndNavyHeader,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
internal fun RechargeHybridPlanCard(
    plan: ParsedRechargePlan,
    isLoading: Boolean,
    isSelectedAmount: Boolean,
    onOpenDetails: () -> Unit,
    onPayClick: () -> Unit
) {
    val isHighlighted = plan.ribbonLabel == "BEST ₹/DAY VALUE" || plan.ribbonLabel == "ANNUAL PLAN"
    val cardBorderColor = when {
        isSelectedAmount -> IndGreen
        isHighlighted -> Color(0xFFE6BE53)
        else -> IndBorder.copy(alpha = 0.85f)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("m247_plan_card_${plan.amountDisplay}")
    ) {
        // MyJio-inspired top ribbon row (only shown when derived from real plan data)
        if (plan.ribbonLabel != null || plan.is5G) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                if (plan.ribbonLabel != null) {
                    val (ribBg, ribFg) = when (plan.ribbonLabel) {
                        "BEST ₹/DAY VALUE" -> JioHighlightRibbon to Color.White
                        "VOICE ONLY PLAN" -> Color(0xFFFFEFE6) to Color(0xFFB45309)
                        "INTL ROAMING" -> IndBlueLight to IndBlue
                        "ANNUAL PLAN" -> IndGreenLight to IndGreenDark
                        "UNLIMITED 5G" -> Color(0xFFE0F2FE) to Color(0xFF0369A1)
                        else -> JioSurfaceTint to IndNavyHeader
                    }
                    Surface(
                        color = ribBg,
                        shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)
                    ) {
                        Text(
                            text = plan.ribbonLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = ribFg,
                            letterSpacing = 0.4.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }

                if (plan.is5G) {
                    Text(
                        text = "TRUE 5G",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFFDC2626),
                        letterSpacing = 0.5.sp,
                        modifier = Modifier.padding(bottom = 3.dp, end = 4.dp)
                    )
                }
            }
        }

        val cardShape = RoundedCornerShape(16.dp)

        val bgModifier = if (isHighlighted) {
            Modifier.background(Brush.horizontalGradient(listOf(JioHighlightStart, JioHighlightEnd)), cardShape)
        } else {
            Modifier.background(if (plan.ribbonLabel != null) JioSurfaceTint else Color.White, cardShape)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(bgModifier)
                .border(
                    width = if (isSelectedAmount) 1.6.dp else 1.dp,
                    color = cardBorderColor,
                    shape = cardShape
                )
        ) {
                // Top Row: clickable Price + Validity + Data beside independent Buy Button
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onOpenDetails),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Column 1: Bold Price + ₹/day value metric
                        Column(modifier = Modifier.widthIn(min = 64.dp)) {
                            Text(
                                text = "₹${plan.amountDisplay}",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = IndNavyHeader,
                                maxLines = 1
                            )
                            if (plan.pricePerDayDisplay != null) {
                                Text(
                                    text = plan.pricePerDayDisplay,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isHighlighted) JioHighlightRibbon else IndGreenDark,
                                    maxLines = 1
                                )
                            }
                        }

                        // Column 2: Validity
                        Column(modifier = Modifier.weight(0.9f)) {
                            Text(
                                text = plan.validityShort,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = IndTextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "validity",
                                style = MaterialTheme.typography.labelSmall,
                                color = IndTextSecondary
                            )
                        }

                        // Column 3: Data / Voice headline
                        Column(modifier = Modifier.weight(1.1f)) {
                            Text(
                                text = plan.dataHeadline,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = IndTextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = plan.dataSubLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = IndTextSecondary
                            )
                        }
                    }

                    // Column 4: Clean CRED-charcoal / MyJio-blue Buy Button (independent sibling)
                    Button(
                        onClick = onPayClick,
                        enabled = !isLoading,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isHighlighted) JioHighlightRibbon else CredCharcoal,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .testTag("m247_plan_pay_${plan.amountDisplay}")
                    ) {
                        Text(
                            text = "Buy",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }

                HorizontalDivider(
                    color = if (isHighlighted) Color(0xFFE5C878) else IndBorder.copy(alpha = 0.6f),
                    thickness = 0.7.dp,
                    modifier = Modifier.padding(horizontal = 14.dp)
                )

                // Bottom Row: Overlapping OTT badges + concise benefit text + "more >"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(onClick = onOpenDetails)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (plan.ottBadges.isNotEmpty()) {
                        OverlappingOttBadges(badges = plan.ottBadges)
                    }
                    Text(
                        text = plan.benefitSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isHighlighted) JioHighlightRibbon else IndTextSecondary,
                        fontWeight = if (plan.ottBadges.isNotEmpty()) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            text = "more",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = IndBlue
                        )
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = "View plan details",
                            tint = IndBlue,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
    }
}

@Composable
internal fun OverlappingOttBadges(
    badges: List<OttBenefitBadge>,
    maxVisible: Int = 4
) {
    val shown = badges.take(maxVisible)
    val widthDp = 24 + ((shown.size - 1).coerceAtLeast(0) * 16)
    Box(
        modifier = Modifier
            .width(widthDp.dp)
            .height(24.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        shown.forEachIndexed { idx, badge ->
            Box(
                modifier = Modifier
                    .offset(x = (idx * 16).dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(badge.bgColor)
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = badge.shortCode,
                    color = badge.fgColor,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
internal fun RechargeStickyFiltersBar(
    activeFilterCount: Int,
    sortLabel: String,
    onClick: () -> Unit
) {
    Surface(
        color = Color.White,
        shadowElevation = 10.dp,
        border = BorderStroke(0.8.dp, IndBorder.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                onClick = onClick,
                shape = RoundedCornerShape(999.dp),
                color = if (activeFilterCount > 0) IndNavyHeader else Color.White,
                border = BorderStroke(1.2.dp, if (activeFilterCount > 0) IndNavyHeader else IndBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("m247_sticky_filters_btn")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.FilterList,
                        contentDescription = null,
                        tint = if (activeFilterCount > 0) Color.White else CredCharcoal,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (activeFilterCount > 0) "FILTERS ($activeFilterCount)" else "FILTERS",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.sp,
                        color = if (activeFilterCount > 0) Color.White else CredCharcoal
                    )
                    if (sortLabel != RechargePlanSortOption.RECOMMENDED.label) {
                        Text(
                            text = "  •  $sortLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (activeFilterCount > 0) Color.White.copy(alpha = 0.85f) else IndTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun RechargePlanDetailSheet(
    plan: ParsedRechargePlan,
    operatorName: String,
    mobileNumber: String,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onPayClick: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color.White,
        modifier = Modifier.testTag("m247_plan_detail_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "₹${plan.amountDisplay}",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = IndNavyHeader
                    )
                    Text(
                        text = listOfNotNull(
                            operatorName.takeIf { it.isNotBlank() },
                            mobileNumber.takeIf { it.isNotBlank() }
                        ).joinToString(" • ").ifBlank { plan.normalizedCategory },
                        style = MaterialTheme.typography.bodySmall,
                        color = IndTextSecondary
                    )
                }
                if (plan.pricePerDayDisplay != null) {
                    Surface(
                        color = IndGreenLight,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = "${plan.pricePerDayDisplay} effective",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = IndGreenDark,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // Key specs tiles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DetailMetricTile("Validity", plan.validityShort, Modifier.weight(1f))
                DetailMetricTile("Data / Calls", plan.dataHeadline, Modifier.weight(1f))
                DetailMetricTile("Category", plan.normalizedCategory, Modifier.weight(1f))
            }

            if (plan.ottBadges.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Included Subscriptions & Apps",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = IndNavyHeader
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        plan.ottBadges.forEach { badge ->
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = JioSurfaceTint,
                                border = BorderStroke(1.dp, IndBorder)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(badge.bgColor),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = badge.shortCode,
                                            fontSize = 7.sp,
                                            color = badge.fgColor,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                    Text(
                                        text = badge.displayName,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = IndTextPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Surface(
                color = JioSurfaceTint,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Plan Benefits",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = IndNavyHeader
                    )
                    Text(
                        text = plan.raw.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = IndTextPrimary
                    )
                }
            }

            Button(
                onClick = onPayClick,
                enabled = !isLoading,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = IndGreen),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("m247_plan_detail_pay_btn")
            ) {
                Text(
                    text = "Pay ₹${plan.amountDisplay} • FREE via UPI",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White
                )
            }
        }
    }
}

@Composable
private fun DetailMetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = Color.White,
        border = BorderStroke(1.dp, IndBorder)
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = IndTextSecondary,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = IndNavyHeader,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun RechargeFilterSheet(
    currentFilter: RechargePlanFilterState,
    allParsedPlans: List<ParsedRechargePlan>,
    selectedTabId: String,
    searchQuery: String,
    onDismiss: () -> Unit,
    onApply: (RechargePlanFilterState) -> Unit
) {
    var draft by remember(currentFilter) { mutableStateOf(currentFilter) }
    val availableOtts = remember(allParsedPlans) { MobileRechargePlanHelper.buildAvailableOttOptions(allParsedPlans) }
    val matchingCount = remember(draft, allParsedPlans, selectedTabId, searchQuery) {
        MobileRechargePlanHelper.filterAndSort(allParsedPlans, selectedTabId, draft, searchQuery).size
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color.White,
        modifier = Modifier.testTag("m247_filter_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Sort & Filter Plans",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = IndNavyHeader
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Close filters")
                }
            }

            // Sort options
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Sort By", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = IndNavyHeader)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RechargePlanSortOption.entries.forEach { option ->
                        FilterChip(
                            selected = draft.sort == option,
                            onClick = { draft = draft.copy(sort = option) },
                            label = { Text(option.label) },
                            modifier = Modifier.testTag("m247_sort_${option.name}")
                        )
                    }
                }
            }

            // Validity buckets
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Validity", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = IndNavyHeader)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ValidityBucket.entries.forEach { bucket ->
                        val selected = bucket in draft.selectedValidityBuckets
                        FilterChip(
                            selected = selected,
                            onClick = {
                                val next = if (selected) draft.selectedValidityBuckets - bucket else draft.selectedValidityBuckets + bucket
                                draft = draft.copy(selectedValidityBuckets = next)
                            },
                            label = { Text(bucket.label) }
                        )
                    }
                }
            }

            // Benefit toggles
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Plan Type & Benefits", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = IndNavyHeader)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (allParsedPlans.any { it.is5G }) {
                        FilterChip(
                            selected = draft.only5G,
                            onClick = { draft = draft.copy(only5G = !draft.only5G) },
                            label = { Text("5G Plans") }
                        )
                    }
                    if (allParsedPlans.any { it.isUnlimitedCallsOrData }) {
                        FilterChip(
                            selected = draft.onlyUnlimited,
                            onClick = { draft = draft.copy(onlyUnlimited = !draft.onlyUnlimited) },
                            label = { Text("Unlimited") }
                        )
                    }
                    if (allParsedPlans.any { it.isVoiceOnly }) {
                        FilterChip(
                            selected = draft.onlyVoiceOnly,
                            onClick = { draft = draft.copy(onlyVoiceOnly = !draft.onlyVoiceOnly) },
                            label = { Text("Voice Only") }
                        )
                    }
                    if (allParsedPlans.any { it.isDataPack }) {
                        FilterChip(
                            selected = draft.onlyDataPacks,
                            onClick = { draft = draft.copy(onlyDataPacks = !draft.onlyDataPacks) },
                            label = { Text("Data Packs") }
                        )
                    }
                    if (allParsedPlans.any { it.ottBadges.isNotEmpty() }) {
                        FilterChip(
                            selected = draft.onlyOtt,
                            onClick = { draft = draft.copy(onlyOtt = !draft.onlyOtt) },
                            label = { Text("With OTT Apps") }
                        )
                    }
                    if (allParsedPlans.any { it.isInternational }) {
                        FilterChip(
                            selected = draft.onlyInternational,
                            onClick = { draft = draft.copy(onlyInternational = !draft.onlyInternational) },
                            label = { Text("Intl Roaming") }
                        )
                    }
                }
            }

            // Dynamic OTT apps filter
            if (availableOtts.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Included OTT Apps", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = IndNavyHeader)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        availableOtts.forEach { ott ->
                            val selected = ott.key in draft.selectedOttKeys
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val next = if (selected) draft.selectedOttKeys - ott.key else draft.selectedOttKeys + ott.key
                                    draft = draft.copy(selectedOttKeys = next)
                                },
                                label = { Text(ott.displayName) }
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { draft = RechargePlanFilterState() },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 50.dp)
                        .testTag("m247_filter_clear_btn")
                ) {
                    Text("Clear All", fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = { onApply(draft) },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CredCharcoal),
                    modifier = Modifier
                        .weight(1.4f)
                        .heightIn(min = 50.dp)
                        .testTag("m247_filter_apply_btn")
                ) {
                    Text("Show $matchingCount Plans", fontWeight = FontWeight.ExtraBold, color = Color.White)
                }
            }
        }
    }
}

@Composable
internal fun RechargeMoreCategoriesSheet(
    tabs: List<PlanCategoryTab>,
    selectedTabId: String,
    onDismiss: () -> Unit,
    onSelectTab: (String) -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        modifier = Modifier.testTag("m247_more_categories_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "All Plan Categories",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = IndNavyHeader
            )
            tabs.forEach { tab ->
                val isSelected = tab.id == selectedTabId
                Surface(
                    onClick = {
                        onSelectTab(tab.id)
                        onDismiss()
                    },
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) IndBlueLight else JioSurfaceTint,
                    border = BorderStroke(1.dp, if (isSelected) IndBlue else IndBorder.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                            color = if (isSelected) IndBlue else IndNavyHeader
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "${tab.count} plans",
                                style = MaterialTheme.typography.labelMedium,
                                color = IndTextSecondary
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = "Selected",
                                    tint = IndBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
