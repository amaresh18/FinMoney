package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.*
import com.example.ui.theme.*

@Composable
fun IndCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    backgroundColor: Color = IndSurface,
    borderColor: Color = IndBorderSubtle,
    shape: RoundedCornerShape = RoundedCornerShape(18.dp),
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val cardShape = RoundedCornerShape(AppTheme.dimensions.cardCornerRadius)
    val actualShape = if (shape.topStart == androidx.compose.foundation.shape.CornerSize(16.dp)) cardShape else shape

    val clickableModifier = if (onClick != null) {
        modifier
            .clip(actualShape)
            .clickable(onClick = onClick)
    } else {
        modifier.clip(actualShape)
    }

    Surface(
        modifier = clickableModifier.border(1.dp, borderColor, actualShape),
        shape = actualShape,
        color = backgroundColor,
        shadowElevation = 2.dp
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content
        )
    }
}

fun categoryIconFromStoredName(iconName: String): ImageVector {
    return when (iconName.trim()) {
        "Restaurant" -> Icons.Filled.Restaurant
        "ShoppingCart" -> Icons.Filled.ShoppingCart
        "ShoppingBag" -> Icons.Filled.ShoppingBag
        "LocalGasStation" -> Icons.Filled.LocalGasStation
        "DirectionsCar" -> Icons.Filled.DirectionsCar
        "Flight" -> Icons.Filled.Flight
        "Home" -> Icons.Filled.Home
        "Bolt" -> Icons.Filled.Bolt
        "Wifi" -> Icons.Filled.Wifi
        "PhoneAndroid" -> Icons.Filled.PhoneAndroid
        "Tv" -> Icons.Filled.Tv
        "Subscriptions" -> Icons.Filled.Subscriptions
        "LocalHospital" -> Icons.Filled.LocalHospital
        "Medication" -> Icons.Filled.Medication
        "School" -> Icons.Filled.School
        "Hotel" -> Icons.Filled.Hotel
        "Savings" -> Icons.Filled.Savings
        "GroupWork" -> Icons.Filled.GroupWork
        "AccountBalance" -> Icons.Filled.AccountBalance
        "AccountBalanceWallet" -> Icons.Filled.AccountBalanceWallet
        "CreditCard" -> Icons.Filled.CreditCard
        "CleaningServices" -> Icons.Filled.CleaningServices
        "WaterDrop" -> Icons.Filled.WaterDrop
        "Newspaper" -> Icons.Filled.Newspaper
        "MenuBook" -> Icons.AutoMirrored.Filled.MenuBook
        "HomeRepairService" -> Icons.Filled.HomeRepairService
        "Handshake" -> Icons.Filled.Handshake
        "SwapHoriz" -> Icons.Filled.SwapHoriz
        "People" -> Icons.Filled.People
        "Shield" -> Icons.Filled.Shield
        "Receipt" -> Icons.Filled.Receipt
        "Store" -> Icons.Filled.Store
        "Replay" -> Icons.Filled.Replay
        "Payments" -> Icons.Filled.Payments
        "TrendingUp" -> Icons.AutoMirrored.Filled.TrendingUp
        "ShowChart" -> Icons.AutoMirrored.Filled.ShowChart
        "Work" -> Icons.Filled.Work
        "Pets" -> Icons.Filled.Pets
        "FitnessCenter" -> Icons.Filled.FitnessCenter
        "ChildCare" -> Icons.Filled.ChildCare
        "Build" -> Icons.Filled.Build
        "Coffee" -> Icons.Filled.Coffee
        "SportsEsports" -> Icons.Filled.SportsEsports
        "MusicNote" -> Icons.Filled.MusicNote
        "CardGiftcard" -> Icons.Filled.CardGiftcard
        "VolunteerActivism" -> Icons.Filled.VolunteerActivism
        "LocalOffer" -> Icons.Filled.LocalOffer
        "Category" -> Icons.Filled.Category
        else -> Icons.Filled.Category
    }
}

private fun stylingForDebitCategory(
    category: DebitCategory,
    customColor: Color? = null
): Triple<ImageVector, Color, Color> = when (category) {
    DebitCategory.RENT -> Triple(Icons.Filled.Home, IndBlueLight, IndBlue)
    DebitCategory.EMI, DebitCategory.LOAN -> Triple(Icons.Filled.AccountBalance, IndRedLight, IndRed)
    DebitCategory.ELECTRICITY, DebitCategory.UTILITIES -> Triple(Icons.Filled.Bolt, IndAmberLight, Color(0xFFD97706))
    DebitCategory.INTERNET -> Triple(Icons.Filled.Wifi, IndCyanLight, IndCyan)
    DebitCategory.GROCERIES -> Triple(Icons.Filled.ShoppingCart, Color(0xFFD1FAE5), Color(0xFF059669))
    DebitCategory.RECHARGE -> Triple(Icons.Filled.PhoneAndroid, Color(0xFFE0F2FE), Color(0xFF0284C7))
    DebitCategory.CHIT -> Triple(Icons.Filled.GroupWork, Color(0xFFEDE9FE), Color(0xFF6D28D9))
    DebitCategory.FUEL -> Triple(Icons.Filled.LocalGasStation, Color(0xFFFFEDD5), Color(0xFFEA580C))
    DebitCategory.SHOPPING -> Triple(Icons.Filled.ShoppingBag, Color(0xFFFCE7F3), Color(0xFFDB2777))
    DebitCategory.INVESTMENT -> Triple(Icons.AutoMirrored.Filled.TrendingUp, IndGreenLight, IndGreenDark)
    DebitCategory.SAVING -> Triple(Icons.Filled.Savings, Color(0xFFCCFBF1), Color(0xFF0F766E))
    DebitCategory.MAID -> Triple(Icons.Filled.CleaningServices, Color(0xFFF0FDF4), Color(0xFF16A34A))
    DebitCategory.MILK -> Triple(Icons.Filled.WaterDrop, Color(0xFFEFF6FF), Color(0xFF2563EB))
    DebitCategory.NEWSPAPER -> Triple(Icons.Filled.Newspaper, Color(0xFFF8FAFC), Color(0xFF475569))
    DebitCategory.SUBSCRIPTION -> Triple(Icons.Filled.Subscriptions, Color(0xFFEDE9FE), Color(0xFF6D28D9))
    DebitCategory.OTT -> Triple(Icons.Filled.Tv, Color(0xFFEEF2FF), Color(0xFF4F46E5))
    DebitCategory.DEBT_REPAY -> Triple(Icons.Filled.CheckCircleOutline, Color(0xFFECFDF5), Color(0xFF059669))
    DebitCategory.LENDING -> Triple(Icons.Filled.Handshake, Color(0xFFEFF6FF), Color(0xFF3B82F6))
    DebitCategory.SELF_TRANSFER -> Triple(Icons.Filled.SwapHoriz, Color(0xFFE0F2FE), Color(0xFF0369A1))
    DebitCategory.PEER_TRANSFER -> Triple(Icons.Filled.People, Color(0xFFEDE9FE), Color(0xFF6D28D9))
    DebitCategory.DONATION -> Triple(Icons.Filled.VolunteerActivism, Color(0xFFFFF1F2), Color(0xFFE11D48))
    DebitCategory.INSURANCE -> Triple(Icons.Filled.Shield, Color(0xFFFDF2F8), Color(0xFFBE185D))
    DebitCategory.PHARMACY -> Triple(Icons.Filled.Medication, Color(0xFFCCFBF1), Color(0xFF0F766E))
    DebitCategory.HOSPITAL -> Triple(Icons.Filled.LocalHospital, Color(0xFFFEF2F2), Color(0xFFDC2626))
    DebitCategory.TRAVEL, DebitCategory.TRANSPORT -> Triple(Icons.Filled.DirectionsCar, Color(0xFFF0FDFA), Color(0xFF0D9488))
    DebitCategory.TOURS -> Triple(Icons.Filled.Flight, Color(0xFFFAF5FF), Color(0xFFA855F7))
    DebitCategory.DINING, DebitCategory.OUTSIDE_FOOD -> Triple(Icons.Filled.Restaurant, Color(0xFFFFF7ED), Color(0xFFEA580C))
    DebitCategory.SCHOOL_FEES -> Triple(Icons.Filled.School, IndPurpleLight, IndPurple)
    DebitCategory.HOSTEL_FEES -> Triple(Icons.Filled.Hotel, Color(0xFFF5F3FF), Color(0xFF8B5CF6))
    DebitCategory.MAINTENANCE -> Triple(Icons.Filled.HomeRepairService, Color(0xFFFEF3C7), Color(0xFFD97706))
    DebitCategory.GENERAL -> Triple(Icons.Filled.Receipt, Color(0xFFF1F5F9), Color(0xFF475569))
    DebitCategory.CUSTOM -> Triple(Icons.Filled.Category, IndAmberLight, customColor ?: IndAmber)
}

fun getCategoryStyling(
    categoryKey: String,
    customColor: Color? = null,
    storedIconName: String? = null
): Triple<ImageVector, Color, Color> {
    if (!storedIconName.isNullOrBlank()) {
        val tint = customColor ?: IndBlue
        return Triple(categoryIconFromStoredName(storedIconName), tint.copy(alpha = 0.12f), tint)
    }
    val key = categoryKey.trim().lowercase()
    return when (key) {
        "rent", DebitCategory.RENT.name.lowercase(), "home", "house rent", "rent / housing", "rental income" ->
            stylingForDebitCategory(DebitCategory.RENT, customColor)
        "emi", DebitCategory.EMI.name.lowercase(), "loan", DebitCategory.LOAN.name.lowercase(), "loan / emi" ->
            stylingForDebitCategory(DebitCategory.EMI, customColor)
        "electricity", DebitCategory.ELECTRICITY.name.lowercase(), "flash", "utilities", DebitCategory.UTILITIES.name.lowercase(), "electricity & water" ->
            stylingForDebitCategory(DebitCategory.ELECTRICITY, customColor)
        "internet", DebitCategory.INTERNET.name.lowercase(), "wifi", "broadband", "internet & wifi" ->
            stylingForDebitCategory(DebitCategory.INTERNET, customColor)
        "groceries", DebitCategory.GROCERIES.name.lowercase(), "grocery", "groceries & market", "supermarket" ->
            stylingForDebitCategory(DebitCategory.GROCERIES, customColor)
        "recharge", DebitCategory.RECHARGE.name.lowercase(), "mobile", "phone", "dth", "recharge / mobile" ->
            stylingForDebitCategory(DebitCategory.RECHARGE, customColor)
        "chit", DebitCategory.CHIT.name.lowercase(), "chit payments", "chitfund", "chits" ->
            stylingForDebitCategory(DebitCategory.CHIT, customColor)
        "fuel", DebitCategory.FUEL.name.lowercase(), "petrol", "diesel", "gas", "fuel & petrol" ->
            stylingForDebitCategory(DebitCategory.FUEL, customColor)
        "shopping", DebitCategory.SHOPPING.name.lowercase(), "shopping & lifestyle" ->
            stylingForDebitCategory(DebitCategory.SHOPPING, customColor)
        "investment", DebitCategory.INVESTMENT.name.lowercase(), "sip", "investment / sip" ->
            stylingForDebitCategory(DebitCategory.INVESTMENT, customColor)
        "saving", DebitCategory.SAVING.name.lowercase(), "rd", "fd", "saving / rd" ->
            stylingForDebitCategory(DebitCategory.SAVING, customColor)
        "maid", DebitCategory.MAID.name.lowercase(), "cook", "maid & cook" ->
            stylingForDebitCategory(DebitCategory.MAID, customColor)
        "milk", DebitCategory.MILK.name.lowercase(), "dairy", "milk & dairy", "milk & daily dairy" ->
            stylingForDebitCategory(DebitCategory.MILK, customColor)
        "newspaper", DebitCategory.NEWSPAPER.name.lowercase(), "paper", "magazines" ->
            stylingForDebitCategory(DebitCategory.NEWSPAPER, customColor)
        "subscription", DebitCategory.SUBSCRIPTION.name.lowercase(), "subscriptions" ->
            stylingForDebitCategory(DebitCategory.SUBSCRIPTION, customColor)
        "ott", DebitCategory.OTT.name.lowercase(), "ott subscriptions", "netflix", "prime" ->
            stylingForDebitCategory(DebitCategory.OTT, customColor)
        "debt_repay", DebitCategory.DEBT_REPAY.name.lowercase(), "clearing debt", "clearing borrowed money" ->
            stylingForDebitCategory(DebitCategory.DEBT_REPAY, customColor)
        "lending", DebitCategory.LENDING.name.lowercase(), "lending to someone" ->
            stylingForDebitCategory(DebitCategory.LENDING, customColor)
        "self_transfer", DebitCategory.SELF_TRANSFER.name.lowercase(), "self transfer", "self-transfer", "own account", "internal transfer", "credit card bill", "cc payment" ->
            stylingForDebitCategory(DebitCategory.SELF_TRANSFER, customColor)
        "peer_transfer", DebitCategory.PEER_TRANSFER.name.lowercase(), "peer transfer", "p2p", "p2p transfer", "family transfer" ->
            stylingForDebitCategory(DebitCategory.PEER_TRANSFER, customColor)
        "donation", DebitCategory.DONATION.name.lowercase(), "charity", "donation & charity" ->
            stylingForDebitCategory(DebitCategory.DONATION, customColor)
        "insurance", DebitCategory.INSURANCE.name.lowercase(), "mediclaim", "policy", "insurance & mediclaim" ->
            stylingForDebitCategory(DebitCategory.INSURANCE, customColor)
        "pharmacy", DebitCategory.PHARMACY.name.lowercase(), "medicine", "medicines", "pharmacy & medicines", "pharmacy & health" ->
            stylingForDebitCategory(DebitCategory.PHARMACY, customColor)
        "hospital", DebitCategory.HOSPITAL.name.lowercase(), "hospital & healthcare", "health", "medical", "healthcare" ->
            stylingForDebitCategory(DebitCategory.HOSPITAL, customColor)
        "travel", DebitCategory.TRAVEL.name.lowercase(), "transport", DebitCategory.TRANSPORT.name.lowercase(), "travel & commute", "commute", "cab", "metro", "bus" ->
            stylingForDebitCategory(DebitCategory.TRAVEL, customColor)
        "tours", DebitCategory.TOURS.name.lowercase(), "tours & vacation", "vacation", "trip", "flight" ->
            stylingForDebitCategory(DebitCategory.TOURS, customColor)
        "dining", DebitCategory.DINING.name.lowercase(), "outside_food", DebitCategory.OUTSIDE_FOOD.name.lowercase(), "outside food", "outside food / dining", "dining & food", "food", "restaurant", "swiggy", "zomato" ->
            stylingForDebitCategory(DebitCategory.OUTSIDE_FOOD, customColor)
        "school", "school_fees", DebitCategory.SCHOOL_FEES.name.lowercase(), "school fees", "education", "tuition" ->
            stylingForDebitCategory(DebitCategory.SCHOOL_FEES, customColor)
        "hostel", "hostel_fees", DebitCategory.HOSTEL_FEES.name.lowercase(), "hostel fees", "pg", "accommodation" ->
            stylingForDebitCategory(DebitCategory.HOSTEL_FEES, customColor)
        "maintenance", DebitCategory.MAINTENANCE.name.lowercase(), "apartment maintenance", "repair" ->
            stylingForDebitCategory(DebitCategory.MAINTENANCE, customColor)
        "general", DebitCategory.GENERAL.name.lowercase(), "general expenses" ->
            stylingForDebitCategory(DebitCategory.GENERAL, customColor)
        "all" -> Triple(Icons.Filled.Apps, IndBlueLight, IndNavyHeader)
        "paid", "received" -> Triple(Icons.Filled.CheckCircle, IndGreenLight, IndGreenDark)
        "unpaid", "pending" -> Triple(Icons.Filled.HourglassTop, IndAmberLight, Color(0xFFD97706))
        "recurring" -> Triple(Icons.Filled.Repeat, Color(0xFFE0F2FE), Color(0xFF0284C7))
        "credit card", "credit_card", "cc" -> Triple(Icons.Filled.CreditCard, IndPurpleLight, IndPurple)
        "salary", "monthly salary" -> Triple(Icons.Filled.AccountBalanceWallet, IndGreenLight, IndGreenDark)
        "freelance", "freelance payment" -> Triple(Icons.Filled.Work, Color(0xFFE0F2FE), Color(0xFF0284C7))
        "business", "business revenue" -> Triple(Icons.Filled.Store, Color(0xFFFEF3C7), Color(0xFFD97706))
        "dividend", "dividend / returns" -> Triple(Icons.AutoMirrored.Filled.ShowChart, IndGreenLight, IndGreenDark)
        "refund", "cashback / refund", "cashback" -> Triple(Icons.Filled.Replay, Color(0xFFE0E7FF), Color(0xFF4338CA))
        "gift", "gift / bonus", "bonus / gift", "bonus" -> Triple(Icons.Filled.CardGiftcard, Color(0xFFFCE7F3), Color(0xFFDB2777))
        "other", "others", "income" -> Triple(Icons.Filled.Payments, Color(0xFFF1F5F9), Color(0xFF475569))
        "by category", "group_by_category" -> Triple(Icons.Filled.GridView, IndBlueLight, IndBlue)
        "all items", "list" -> Triple(Icons.Filled.ViewList, IndBlueLight, IndBlue)
        else -> {
            val matchedDebitCategory = DebitCategory.entries.firstOrNull { cat ->
                cat != DebitCategory.CUSTOM && (
                    cat.name.equals(key, ignoreCase = true) ||
                        CategoryFallbackResolver.displayLabel(cat.name).equals(key, ignoreCase = true)
                    )
            }
            if (matchedDebitCategory != null) {
                stylingForDebitCategory(matchedDebitCategory, customColor)
            } else {
                Triple(Icons.Filled.Category, IndAmberLight, customColor ?: IndAmber)
            }
        }
    }
}

fun getCategoryIcon(categoryKey: String): ImageVector = getCategoryStyling(categoryKey).first

@Composable
fun CategoryIconBadge(
    categoryKey: String,
    modifier: Modifier = Modifier,
    badgeSize: androidx.compose.ui.unit.Dp = 40.dp,
    iconSize: androidx.compose.ui.unit.Dp = 22.dp,
    customColor: Color? = null,
    storedIconName: String? = null,
    circular: Boolean = false
) {
    val (icon, bgColor, tintColor) = getCategoryStyling(categoryKey, customColor, storedIconName)
    val badgeShape = if (circular) CircleShape else RoundedCornerShape(14.dp)
    val resolvedBg = if (circular) SleekTxTokens.IconDiscBg else bgColor

    Box(
        modifier = modifier
            .size(badgeSize)
            .clip(badgeShape)
            .background(resolvedBg)
            .then(
                if (circular) Modifier
                else Modifier.border(1.dp, tintColor.copy(alpha = 0.16f), badgeShape)
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = categoryKey,
            tint = tintColor,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
fun ApprovalStatusBadge(status: String) {
    val (text, bgColor, textColor, icon) = when (status) {
        ApprovalStatus.APPROVED.name -> Quad(
            "Mutual Approved",
            StatusApprovedBg,
            StatusApprovedText,
            Icons.Filled.CheckCircle
        )
        ApprovalStatus.PENDING_APPROVAL.name -> Quad(
            "Approval Pending",
            StatusPendingBg,
            StatusPendingText,
            Icons.Filled.Schedule
        )
        ApprovalStatus.PENDING_SETTLEMENT.name -> Quad(
            "Settlement Pending",
            IndAmberLight,
            Color(0xFFB45309),
            Icons.Filled.HourglassTop
        )
        ApprovalStatus.SETTLED.name -> Quad(
            "Settled Up",
            StatusSettledBg,
            StatusSettledText,
            Icons.Filled.DoneAll
        )
        ApprovalStatus.REJECTED.name -> Quad(
            "Disputed / Rejected",
            StatusRejectedBg,
            StatusRejectedText,
            Icons.Filled.Cancel
        )
        else -> Quad(status, IndCardSecondary, IndTextSecondary, Icons.Filled.Info)
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(bgColor)
            .border(0.5.dp, textColor.copy(alpha = 0.3f), RoundedCornerShape(20.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = text,
            tint = textColor,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = text,
            color = textColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold
        )
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
fun CategorySpendProgressBar(
    totalIncome: Double,
    breakdown: List<CategorySummary>,
    modifier: Modifier = Modifier
) {
    if (totalIncome <= 0 || breakdown.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(IndBorderSubtle)
        )
        return
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(IndBorderSubtle)
    ) {
        breakdown.forEach { cat ->
            val fraction = (cat.totalAmount / totalIncome).toFloat().coerceIn(0f, 1f)
            if (fraction > 0.01f) {
                val color = parseHexColor(cat.colorHex)
                Box(
                    modifier = Modifier
                        .weight(fraction)
                        .fillMaxHeight()
                        .background(color)
                )
                Spacer(modifier = Modifier.width(1.dp))
            }
        }
    }
}

fun parseHexColor(hex: String): Color {
    return try {
        Color(android.graphics.Color.parseColor(hex))
    } catch (e: Exception) {
        IndGreen
    }
}
