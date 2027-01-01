package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.CategorySummary
import com.example.ui.theme.IndBorderSubtle
import com.example.ui.theme.IndNavyHeader
import com.example.ui.theme.IndSurface
import com.example.ui.theme.IndTextMuted
import com.example.ui.theme.IndTextPrimary
import com.example.ui.theme.IndTextSecondary
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Editorial infographic color palette inspired by modern financial publications:
 * crisp, distinct, high-contrast colors with balanced saturation on a white canvas.
 */
private val EditorialPiePalette = listOf(
    Color(0xFF3CA34B), // Vibrant Leaf Green
    Color(0xFF0D72D6), // Royal Blue
    Color(0xFF35B5F5), // Sky Cyan
    Color(0xFFE44F5E), // Coral Red
    Color(0xFFFF8C21), // Vivid Orange
    Color(0xFF6F7BF7), // Periwinkle Indigo
    Color(0xFFAA74F5), // Amethyst Violet
    Color(0xFFB96B16)  // Warm Bronze
)

private val EditorialAccentGreen = Color(0xFF3CA34B)
private val BadgeOuterRingColor = Color(0xFF1E293B)

private data class ExpenseDonutSlice(
    val index: Int,
    val displayName: String,
    val stylingKey: String,
    val storedIconName: String?,
    val amount: Double,
    val itemCount: Int,
    val percentage: Double,
    val startAngle: Float,
    val sweepAngle: Float,
    val color: Color
)

/**
 * Professional editorial-style Expense/Income Donut Chart for the Dashboard.
 *
 * Visual structure:
 * - Clean white card with a signature left vertical green accent bar in the header.
 * - Left: Thick donut chart with crisp white slice dividers and a circular center avatar
 *   displaying the user's uploaded profile photo (or the FinMoney icon when unavailable).
 * - Right: Ranked breakdown list with double-ring circular category icons, category name,
 *   and bold percentage share.
 * - Bottom: Compact color-dot legend strip + interactive selected-category summary bar.
 * - Fully responsive via [BoxWithConstraints] for phones, narrow split-screens, and tablets.
 */
@Composable
fun DashboardExpenseDonutCard(
    categorySummaries: List<CategorySummary>,
    periodLabel: String,
    currencySymbol: String = "₹",
    isPrivacyVisible: Boolean = true,
    isIncomeMode: Boolean = false,
    userProfilePicUri: String? = null,
    modifier: Modifier = Modifier
) {
    var selectedSliceIndex by remember(categorySummaries, isIncomeMode) {
        mutableStateOf<Int?>(null)
    }

    val totalAmount = remember(categorySummaries) {
        categorySummaries.filter { it.totalAmount > 0.0 }.sumOf { it.totalAmount }
    }

    // Aggregate into at most 8 clean slices (top 7 + "Others" if > 8)
    val slices = remember(categorySummaries, totalAmount) {
        val positive = categorySummaries
            .filter { it.totalAmount > 0.0 }
            .sortedByDescending { it.totalAmount }

        if (positive.isEmpty() || totalAmount <= 0.0) {
            emptyList()
        } else {
            val grouped: List<CategorySummary> = if (positive.size <= 8) {
                positive
            } else {
                val topSeven = positive.take(7)
                val remainder = positive.drop(7)
                val othersAmount = remainder.sumOf { it.totalAmount }
                val othersCount = remainder.sumOf { it.itemCount }
                topSeven + CategorySummary(
                    categoryName = "Others",
                    categoryKey = "OTHER",
                    iconKey = "OTHER",
                    totalAmount = othersAmount,
                    itemCount = othersCount,
                    percentage = (othersAmount / totalAmount).toFloat()
                )
            }

            // Compute proportional sweeps with a small minimum visual sweep so tiny slices stay crisp
            val minVisualSweep = if (grouped.size > 1) 3.2f else 360f
            val rawSweeps = grouped.map { ((it.totalAmount / totalAmount) * 360.0).toFloat() }
            val adjustedSweeps = if (grouped.size > 1) {
                val clamped = rawSweeps.map { it.coerceAtLeast(minVisualSweep) }
                val clampedSum = clamped.sum().coerceAtLeast(1f)
                clamped.map { (it / clampedSum) * 360f }
            } else {
                listOf(360f)
            }

            var currentAngle = -90f // Start cleanly at 12 o'clock clockwise
            grouped.mapIndexed { idx, summary ->
                val sweep = adjustedSweeps[idx]
                val pct = (summary.totalAmount / totalAmount) * 100.0
                val storedIcon = categorySummaryStoredIcon(summary)
                val stylingKey = if (storedIcon != null) summary.categoryName else {
                    summary.iconKey.ifBlank { summary.categoryKey.ifBlank { summary.categoryName } }
                }
                val slice = ExpenseDonutSlice(
                    index = idx,
                    displayName = formatCategoryTitle(summary.categoryName),
                    stylingKey = stylingKey,
                    storedIconName = storedIcon,
                    amount = summary.totalAmount,
                    itemCount = summary.itemCount,
                    percentage = pct,
                    startAngle = currentAngle,
                    sweepAngle = sweep,
                    color = EditorialPiePalette[idx % EditorialPiePalette.size]
                )
                currentAngle += sweep
                slice
            }
        }
    }

    // Smooth clockwise entry reveal animation
    val revealProgress = remember { Animatable(0f) }
    LaunchedEffect(slices) {
        revealProgress.snapTo(0f)
        if (slices.isNotEmpty()) {
            revealProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 850, easing = FastOutSlowInEasing)
            )
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("dashboard_expense_donut_card"),
        shape = RoundedCornerShape(18.dp),
        color = IndSurface,
        border = BorderStroke(1.dp, IndBorderSubtle),
        shadowElevation = 1.dp
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            val availableWidth = maxWidth
            val isUltraNarrow = availableWidth < 296.dp
            val isWide = availableWidth >= 460.dp

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // --- 1. Editorial Header with Signature Green Accent Bar ---
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(34.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(EditorialAccentGreen)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isIncomeMode) "Income Breakdown" else "Expense Breakdown",
                                fontSize = if (isWide) 17.sp else 15.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = IndNavyHeader,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val countSuffix = if (slices.isNotEmpty()) {
                                " · ${slices.size} ${if (slices.size == 1) "category" else "categories"}"
                            } else {
                                ""
                            }
                            Text(
                                text = "$periodLabel$countSuffix",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = IndTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = if (isIncomeMode) "TOTAL IN" else "TOTAL SPEND",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = IndTextMuted,
                            letterSpacing = 0.5.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            text = if (!isPrivacyVisible) {
                                "★★★★"
                            } else {
                                "$currencySymbol${"%,.0f".format(totalAmount)}"
                            },
                            fontSize = if (isWide) 16.sp else 14.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = IndNavyHeader,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // --- 2. Main Infographic Stage (Empty vs Populated) ---
                if (slices.isEmpty()) {
                    EmptyDonutState(
                        donutSize = (availableWidth * 0.44f).coerceIn(132.dp, 168.dp),
                        userProfilePicUri = userProfilePicUri,
                        isIncomeMode = isIncomeMode,
                        periodLabel = periodLabel
                    )
                } else {
                    if (isUltraNarrow) {
                        // Ultra-narrow / split-screen stacked fallback so alignment never collapses
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            DonutRingWithCenterAvatar(
                                slices = slices,
                                revealProgress = revealProgress.value,
                                selectedIndex = selectedSliceIndex,
                                donutSize = (availableWidth * 0.68f).coerceIn(140.dp, 180.dp),
                                userProfilePicUri = userProfilePicUri,
                                onSelectSlice = { idx ->
                                    selectedSliceIndex = if (selectedSliceIndex == idx) null else idx
                                }
                            )

                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                slices.forEach { slice ->
                                    EditorialCategoryStatRow(
                                        slice = slice,
                                        isSelected = selectedSliceIndex == slice.index,
                                        badgeSize = 28.dp,
                                        currencySymbol = currencySymbol,
                                        isPrivacyVisible = isPrivacyVisible,
                                        onClick = {
                                            selectedSliceIndex =
                                                if (selectedSliceIndex == slice.index) null else slice.index
                                        }
                                    )
                                }
                            }
                        }
                    } else {
                        // Standard Phone & Tablet Side-by-Side Layout (Matching Reference Infographic)
                        val donutSize = (availableWidth * if (isWide) 0.48f else 0.53f)
                            .coerceIn(148.dp, 240.dp)
                        val badgeSize = when {
                            isWide -> 34.dp
                            slices.size >= 7 -> 26.dp
                            else -> 30.dp
                        }
                        val rowSpacing = when {
                            isWide -> 8.dp
                            slices.size >= 7 -> 5.dp
                            else -> 7.dp
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (isWide) 20.dp else 12.dp)
                        ) {
                            // Left: Crisp Donut Ring with Center User Photo / FinMoney Icon
                            Box(
                                modifier = Modifier.weight(if (isWide) 0.52f else 0.55f),
                                contentAlignment = Alignment.Center
                            ) {
                                DonutRingWithCenterAvatar(
                                    slices = slices,
                                    revealProgress = revealProgress.value,
                                    selectedIndex = selectedSliceIndex,
                                    donutSize = donutSize,
                                    userProfilePicUri = userProfilePicUri,
                                    onSelectSlice = { idx ->
                                        selectedSliceIndex = if (selectedSliceIndex == idx) null else idx
                                    }
                                )
                            }

                            // Right: Ranked Category Breakdown with Double-Ring Icons & Bold %
                            Column(
                                modifier = Modifier.weight(if (isWide) 0.48f else 0.45f),
                                verticalArrangement = Arrangement.spacedBy(rowSpacing)
                            ) {
                                slices.forEach { slice ->
                                    EditorialCategoryStatRow(
                                        slice = slice,
                                        isSelected = selectedSliceIndex == slice.index,
                                        badgeSize = badgeSize,
                                        currencySymbol = currencySymbol,
                                        isPrivacyVisible = isPrivacyVisible,
                                        onClick = {
                                            selectedSliceIndex =
                                                if (selectedSliceIndex == slice.index) null else slice.index
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // --- 3. Interactive Selected Slice Callout Banner ---
                    val activeSlice = selectedSliceIndex?.let { slices.getOrNull(it) }
                    AnimatedVisibility(
                        visible = activeSlice != null,
                        enter = fadeIn(tween(180)) + expandVertically(tween(200)),
                        exit = fadeOut(tween(140)) + shrinkVertically(tween(160))
                    ) {
                        val slice = selectedSliceIndex?.let { slices.getOrNull(it) }
                        if (slice != null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = slice.color.copy(alpha = 0.08f),
                                border = BorderStroke(1.dp, slice.color.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("donut_selected_detail_banner")
                            ) {
                                BoxWithConstraints(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    val maxRightWidth = (maxWidth * 0.45f).coerceAtLeast(96.dp)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(10.dp)
                                                    .clip(CircleShape)
                                                    .background(slice.color)
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = slice.displayName,
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = IndNavyHeader,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${formatExactPercentage(slice.percentage)}% · ${slice.itemCount} ${if (slice.itemCount == 1) "entry" else "entries"}",
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = IndTextSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.width(8.dp))

                                        Row(
                                            modifier = Modifier.widthIn(max = maxRightWidth),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            AutoSizeAmountText(
                                                text = if (!isPrivacyVisible) {
                                                    "★★★★"
                                                } else {
                                                    "$currencySymbol${"%,.0f".format(slice.amount)}"
                                                },
                                                color = IndNavyHeader,
                                                baseFontSize = 14.sp,
                                                minFontSize = 9.5.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .size(24.dp)
                                                    .clip(CircleShape)
                                                    .background(IndSurface.copy(alpha = 0.85f))
                                                    .clickable { selectedSliceIndex = null },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Close,
                                                    contentDescription = "Clear selection",
                                                    tint = IndTextSecondary,
                                                    modifier = Modifier.size(14.dp)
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
        }
    }
}

/**
 * Clean 2D Donut Ring with razor-sharp white slice dividers and a centered circular
 * user profile photo (falling back cleanly to the FinMoney app icon).
 */
@Composable
private fun DonutRingWithCenterAvatar(
    slices: List<ExpenseDonutSlice>,
    revealProgress: Float,
    selectedIndex: Int?,
    donutSize: Dp,
    userProfilePicUri: String?,
    onSelectSlice: (Int) -> Unit
) {
    val ringThickness = donutSize * 0.24f
    val innerHoleDiameter = (donutSize - ringThickness * 2f).coerceAtLeast(56.dp)
    val whiteHaloPadding = (donutSize * 0.045f).coerceIn(5.dp, 10.dp)
    val avatarDiameter = (innerHoleDiameter - whiteHaloPadding * 2f).coerceAtLeast(44.dp)

    Box(
        modifier = Modifier
            .size(donutSize)
            .testTag("dashboard_donut_canvas_container"),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(slices) {
                    detectTapGestures { tapOffset ->
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val dx = tapOffset.x - cx
                        val dy = tapOffset.y - cy
                        val dist = sqrt(dx * dx + dy * dy)
                        val outerR = min(cx, cy)
                        val strokePx = ringThickness.toPx()
                        val innerR = (outerR - strokePx - 6.dp.toPx()).coerceAtLeast(0f)

                        if (dist in innerR..outerR) {
                            // Convert tap angle so -90 deg (12 o'clock) maps to 0..360 clockwise
                            var deg = (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat()
                            var clockwiseFromTop = (deg + 90f) % 360f
                            if (clockwiseFromTop < 0f) clockwiseFromTop += 360f

                            var acc = 0f
                            val hit = slices.indexOfFirst { slice ->
                                val inRange = clockwiseFromTop >= acc && clockwiseFromTop <= acc + slice.sweepAngle
                                acc += slice.sweepAngle
                                inRange
                            }
                            if (hit >= 0) {
                                onSelectSlice(hit)
                            }
                        } else {
                            // Tapping outside or center clears selection if active
                            if (selectedIndex != null) {
                                onSelectSlice(selectedIndex)
                            }
                        }
                    }
                }
        ) {
            val canvasMin = min(size.width, size.height)
            val cx = size.width / 2f
            val cy = size.height / 2f
            val baseStrokePx = ringThickness.toPx()
            val highlightBoostPx = 4.dp.toPx()
            val inset = baseStrokePx / 2f + highlightBoostPx / 2f
            val arcDiameter = (canvasMin - inset * 2f).coerceAtLeast(10f)
            val topLeft = Offset(cx - arcDiameter / 2f, cy - arcDiameter / 2f)
            val arcSize = Size(arcDiameter, arcDiameter)

            val totalRevealAngle = 360f * revealProgress
            var drawnAngle = 0f

            // Draw each colored donut slice clockwise from 12 o'clock
            slices.forEach { slice ->
                val remaining = (totalRevealAngle - drawnAngle).coerceAtLeast(0f)
                val visibleSweep = min(slice.sweepAngle, remaining)
                if (visibleSweep > 0.05f) {
                    val isSelected = selectedIndex == slice.index
                    val hasSelection = selectedIndex != null
                    val sliceAlpha = if (!hasSelection || isSelected) 1f else 0.72f
                    val strokeW = if (isSelected) baseStrokePx + highlightBoostPx else baseStrokePx

                    drawArc(
                        color = slice.color.copy(alpha = sliceAlpha),
                        startAngle = slice.startAngle,
                        sweepAngle = visibleSweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Butt)
                    )
                }
                drawnAngle += slice.sweepAngle
            }

            // Draw crisp white radial separator lines between adjacent slices (when > 1 slice)
            if (slices.size > 1 && revealProgress > 0.05f) {
                val outerRadius = arcDiameter / 2f + (baseStrokePx + highlightBoostPx) / 2f + 1f
                val innerRadius = (arcDiameter / 2f - (baseStrokePx + highlightBoostPx) / 2f - 1f)
                    .coerceAtLeast(0f)
                val dividerStroke = 2.dp.toPx()

                var boundaryAcc = 0f
                slices.forEach { slice ->
                    if (boundaryAcc <= totalRevealAngle + 0.5f) {
                        val rad = Math.toRadians(slice.startAngle.toDouble())
                        val startPt = Offset(
                            x = cx + (innerRadius * cos(rad)).toFloat(),
                            y = cy + (innerRadius * sin(rad)).toFloat()
                        )
                        val endPt = Offset(
                            x = cx + (outerRadius * cos(rad)).toFloat(),
                            y = cy + (outerRadius * sin(rad)).toFloat()
                        )
                        drawLine(
                            color = Color.White,
                            start = startPt,
                            end = endPt,
                            strokeWidth = dividerStroke
                        )
                    }
                    boundaryAcc += slice.sweepAngle
                }
            }
        }

        // Crisp white center halo framing the user profile image or FinMoney icon
        Box(
            modifier = Modifier
                .size(innerHoleDiameter)
                .clip(CircleShape)
                .background(Color.White),
            contentAlignment = Alignment.Center
        ) {
            CenterAvatarImage(
                userProfilePicUri = userProfilePicUri,
                avatarDiameter = avatarDiameter
            )
        }
    }
}

/**
 * Circular center image: displays the user's uploaded profile photo when present,
 * seamlessly falling back to the FinMoney icon when absent or unavailable.
 */
@Composable
private fun CenterAvatarImage(
    userProfilePicUri: String?,
    avatarDiameter: Dp
) {
    val finMoneyPainter = painterResource(id = R.drawable.app_icon_logo)
    Box(
        modifier = Modifier
            .size(avatarDiameter)
            .clip(CircleShape)
            .background(Color(0xFFF1F5F9))
            .border(1.dp, IndBorderSubtle, CircleShape)
            .testTag("donut_center_avatar"),
        contentAlignment = Alignment.Center
    ) {
        if (!userProfilePicUri.isNullOrBlank()) {
            AsyncImage(
                model = userProfilePicUri,
                contentDescription = "User profile photo",
                placeholder = finMoneyPainter,
                error = finMoneyPainter,
                fallback = finMoneyPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Image(
                painter = finMoneyPainter,
                contentDescription = "FinMoney icon",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * Ranked category item matching the reference infographic right column:
 * Double-ring circular category icon + Category Name + Bold Total Amount.
 */
@Composable
private fun EditorialCategoryStatRow(
    slice: ExpenseDonutSlice,
    isSelected: Boolean,
    badgeSize: Dp,
    currencySymbol: String,
    isPrivacyVisible: Boolean,
    onClick: () -> Unit
) {
    val categoryIcon: ImageVector = remember(slice.stylingKey, slice.storedIconName) {
        getCategoryStyling(
            categoryKey = slice.stylingKey,
            storedIconName = slice.storedIconName
        ).first
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) slice.color.copy(alpha = 0.10f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .testTag("donut_category_row_${slice.index}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Double-ring circular badge (outer dark ring + white gap + solid category-colored fill)
        Box(
            modifier = Modifier
                .size(badgeSize)
                .clip(CircleShape)
                .border(
                    width = if (isSelected) 1.8.dp else 1.2.dp,
                    color = if (isSelected) slice.color else BadgeOuterRingColor,
                    shape = CircleShape
                )
                .padding(2.5.dp)
                .clip(CircleShape)
                .background(slice.color),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = categoryIcon,
                contentDescription = slice.displayName,
                tint = Color.White,
                modifier = Modifier.size((badgeSize * 0.48f).coerceIn(12.dp, 18.dp))
            )
        }

        // Right text column: Category Name (top) + Bold Total Amount (bottom)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            Text(
                text = slice.displayName,
                fontSize = 11.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (isSelected) IndNavyHeader else IndTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 13.sp
            )
            Text(
                text = if (!isPrivacyVisible) {
                    "★★★★"
                } else {
                    "$currencySymbol${"%,.0f".format(slice.amount)}"
                },
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                color = IndTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
                lineHeight = 16.sp
            )
        }
    }
}

@Composable
private fun EmptyDonutState(
    donutSize: Dp,
    userProfilePicUri: String?,
    isIncomeMode: Boolean,
    periodLabel: String
) {
    val ringThickness = donutSize * 0.22f
    val innerHoleDiameter = (donutSize - ringThickness * 2f).coerceAtLeast(56.dp)
    val avatarDiameter = (innerHoleDiameter - 12.dp).coerceAtLeast(44.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            modifier = Modifier.size(donutSize),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokePx = ringThickness.toPx()
                val diameter = min(size.width, size.height) - strokePx
                drawArc(
                    color = Color(0xFFE2E8F0),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f),
                    size = Size(diameter, diameter),
                    style = Stroke(width = strokePx)
                )
            }
            Box(
                modifier = Modifier
                    .size(innerHoleDiameter)
                    .clip(CircleShape)
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                CenterAvatarImage(
                    userProfilePicUri = userProfilePicUri,
                    avatarDiameter = avatarDiameter
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = if (isIncomeMode) "No income recorded yet" else "No expenses recorded yet",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = IndNavyHeader
            )
            Text(
                text = "Add ${if (isIncomeMode) "income" else "expenses"} for $periodLabel to view your category distribution chart.",
                fontSize = 11.5.sp,
                color = IndTextSecondary,
                lineHeight = 16.sp
            )
        }
    }
}

/**
 * Formats percentages cleanly like the editorial reference (e.g. "63.55", "19.95", "2.2", "50").
 */
private fun formatExactPercentage(pct: Double): String {
    if (pct <= 0.0) return "0"
    val formatted = "%.2f".format(java.util.Locale.ENGLISH, pct)
    return formatted.trimEnd('0').trimEnd('.')
}

private fun formatCategoryTitle(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return "General"
    if (trimmed.equals("OTT", ignoreCase = true)) return "OTT"
    if (trimmed.equals("EMI", ignoreCase = true)) return "EMI"
    if (trimmed.equals("CC", ignoreCase = true)) return "Credit Card"
    return trimmed
        .replace('_', ' ')
        .lowercase(java.util.Locale.ENGLISH)
        .split(' ')
        .filter { it.isNotBlank() }
        .joinToString(" ") { word ->
            when {
                word.equals("ott", ignoreCase = true) -> "OTT"
                word.equals("emi", ignoreCase = true) -> "EMI"
                word.equals("cc", ignoreCase = true) -> "CC"
                else -> word.replaceFirstChar { it.uppercase(java.util.Locale.ENGLISH) }
            }
        }
}
