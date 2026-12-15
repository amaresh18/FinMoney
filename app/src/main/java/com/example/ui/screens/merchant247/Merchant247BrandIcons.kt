package com.example.ui.screens.merchant247

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.DirectionsSubway
import androidx.compose.material.icons.filled.ElectricMeter
import androidx.compose.material.icons.filled.EvStation
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.LocationCity
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PropaneTank
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.SatelliteAlt
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.VolunteerActivism
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.merchant247.BbpsBiller
import com.example.merchant247.SavedBillerBrand
import com.example.merchant247.SavedBillerRecord
import com.example.ui.theme.IndAmber
import com.example.ui.theme.IndAmberLight
import com.example.ui.theme.IndBackground
import com.example.ui.theme.IndBlue
import com.example.ui.theme.IndBlueLight
import com.example.ui.theme.IndBorder
import com.example.ui.theme.IndCyan
import com.example.ui.theme.IndCyanLight
import com.example.ui.theme.IndGreen
import com.example.ui.theme.IndTextMuted
import com.example.ui.theme.IndGreenLight
import com.example.ui.theme.IndNavyHeader
import com.example.ui.theme.IndPurple
import com.example.ui.theme.IndPurpleLight
import com.example.ui.theme.IndRed
import com.example.ui.theme.IndRedLight
import com.example.ui.theme.IndTextPrimary
import com.example.ui.theme.IndTextSecondary

// Brand signature palette accents (used strictly for authentic operator/biller marks)
private val BrandJioBlue = Color(0xFF0F3CC9)
private val BrandAirtelRed = Color(0xFFE40000)
private val BrandViCoral = Color(0xFFEE2737)
private val BrandViAmber = Color(0xFFFFC600)
private val BrandBsnlBlue = Color(0xFF0B6EB8)
private val BharatSaffron = Color(0xFFEA580C)
private val BrandHdfcNavy = Color(0xFF004C8F)
private val BrandHdfcRed = Color(0xFFED232A)
private val BrandIciciOrange = Color(0xFFF37E20)
private val BrandIciciMaroon = Color(0xFF97144D)
private val BrandSbiBlue = Color(0xFF1D4ED8)
private val BrandAxisBurgundy = Color(0xFF861F41)
private val BrandKotakRed = Color(0xFFED1C24)
private val BrandAuOrange = Color(0xFFEA580C)
private val BrandAuPurple = Color(0xFF6B21A8)
private val BrandIdfcMaroon = Color(0xFF9C1D26)
private val BrandIndusIndRed = Color(0xFF8C1D40)
private val BrandTataBlue = Color(0xFF0066B3)
private val BrandAdaniTeal = Color(0xFF0B74B0)
private val BrandBajajBlue = Color(0xFF0072BC)
private val BrandLicNavy = Color(0xFF003B73)
private val BrandLicGold = Color(0xFFF5B800)
private val BrandIndaneOrange = Color(0xFFF26522)
private val BrandHpBlue = Color(0xFF003399)
private val BrandBharatGasBlue = Color(0xFF0055A5)
private val BrandActRed = Color(0xFFD9232A)
private val BrandDishOrange = Color(0xFFF15A22)

/**
 * Clean custom-drawn Bharat Connect (BBPS) emblem styled to harmonize with FinMoney's Pearl & Navy header.
 */
@Composable
fun BharatConnectBadge(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Canvas(modifier = Modifier.size(24.dp)) {
            val w = size.width
            val h = size.height
            // Upper stylized Navy B-loop
            val upper = Path().apply {
                moveTo(w * 0.16f, h * 0.14f)
                lineTo(w * 0.62f, h * 0.14f)
                cubicTo(w * 0.90f, h * 0.14f, w * 0.90f, h * 0.48f, w * 0.58f, h * 0.48f)
                lineTo(w * 0.16f, h * 0.48f)
                close()
            }
            drawPath(upper, color = IndBlue, style = Stroke(width = w * 0.14f, cap = StrokeCap.Round))
            // Lower stylized Navy B-loop
            val lower = Path().apply {
                moveTo(w * 0.16f, h * 0.52f)
                lineTo(w * 0.66f, h * 0.52f)
                cubicTo(w * 0.94f, h * 0.52f, w * 0.94f, h * 0.88f, w * 0.58f, h * 0.88f)
                lineTo(w * 0.16f, h * 0.88f)
                close()
            }
            drawPath(lower, color = IndBlue, style = Stroke(width = w * 0.14f, cap = StrokeCap.Round))
            // Accent connecting dot in Bharat Saffron
            drawCircle(
                color = BharatSaffron,
                radius = w * 0.11f,
                center = Offset(w * 0.48f, h * 0.50f)
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy((-3).dp)) {
            Text(
                text = "Bharat",
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                color = BharatSaffron,
                lineHeight = 13.sp
            )
            Text(
                text = "Connect",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = IndNavyHeader,
                lineHeight = 12.sp
            )
        }
    }
}

/**
 * Circular brand badge for Saved Billers & Upcoming Payment cards (Jio, Airtel, Vi, BSNL, Utility, Card, etc.).
 */
@Composable
fun SavedBillerBrandAvatar(
    brand: SavedBillerBrand,
    size: Dp = 54.dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Color.White)
            .border(1.dp, IndBorder, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        when (brand) {
            SavedBillerBrand.JIO -> {
                Box(
                    modifier = Modifier
                        .size(size * 0.72f)
                        .clip(CircleShape)
                        .background(BrandJioBlue),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Jio",
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp
                    )
                }
            }
            SavedBillerBrand.AIRTEL -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(size * 0.44f)
                            .clip(CircleShape)
                            .background(BrandAirtelRed),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "a",
                            color = Color.White,
                            fontWeight = FontWeight.Black,
                            fontSize = 15.sp
                        )
                    }
                    Text(
                        text = "airtel",
                        color = BrandAirtelRed,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp,
                        lineHeight = 10.sp
                    )
                }
            }
            SavedBillerBrand.VI -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "Vi",
                        color = BrandViCoral,
                        fontWeight = FontWeight.Black,
                        fontSize = 17.sp
                    )
                    Box(
                        modifier = Modifier
                            .padding(start = 1.dp, top = 6.dp)
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(BrandViAmber)
                    )
                }
            }
            SavedBillerBrand.BSNL -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(size * 0.42f)
                            .clip(CircleShape)
                            .background(IndCyanLight),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhoneAndroid,
                            contentDescription = "BSNL",
                            tint = BrandBsnlBlue,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = "BSNL",
                        color = BrandBsnlBlue,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 9.sp,
                        lineHeight = 10.sp
                    )
                }
            }
            SavedBillerBrand.ELECTRICITY -> {
                Box(
                    modifier = Modifier
                        .size(size * 0.72f)
                        .clip(CircleShape)
                        .background(IndAmberLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = "Electricity",
                        tint = IndAmber,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            SavedBillerBrand.CREDIT_CARD -> {
                Box(
                    modifier = Modifier
                        .size(size * 0.72f)
                        .clip(CircleShape)
                        .background(IndBlueLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CreditCard,
                        contentDescription = "Credit Card",
                        tint = IndBlue,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            SavedBillerBrand.FASTAG -> {
                Box(
                    modifier = Modifier
                        .size(size * 0.72f)
                        .clip(CircleShape)
                        .background(IndGreenLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.DirectionsCar,
                        contentDescription = "FASTag",
                        tint = IndGreen,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            SavedBillerBrand.DTH -> {
                Box(
                    modifier = Modifier
                        .size(size * 0.72f)
                        .clip(CircleShape)
                        .background(IndPurpleLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.SatelliteAlt,
                        contentDescription = "DTH",
                        tint = IndPurple,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            SavedBillerBrand.BROADBAND -> {
                Box(
                    modifier = Modifier
                        .size(size * 0.72f)
                        .clip(CircleShape)
                        .background(IndCyanLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Router,
                        contentDescription = "Broadband",
                        tint = IndCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            SavedBillerBrand.GAS -> {
                Box(
                    modifier = Modifier
                        .size(size * 0.72f)
                        .clip(CircleShape)
                        .background(IndRedLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.LocalFireDepartment,
                        contentDescription = "Gas",
                        tint = IndRed,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            SavedBillerBrand.WATER -> {
                Box(
                    modifier = Modifier
                        .size(size * 0.72f)
                        .clip(CircleShape)
                        .background(IndCyanLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.WaterDrop,
                        contentDescription = "Water",
                        tint = IndCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            SavedBillerBrand.INSURANCE -> {
                Box(
                    modifier = Modifier
                        .size(size * 0.72f)
                        .clip(CircleShape)
                        .background(IndGreenLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = "Insurance",
                        tint = IndGreen,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            SavedBillerBrand.LOAN -> {
                Box(
                    modifier = Modifier
                        .size(size * 0.72f)
                        .clip(CircleShape)
                        .background(IndBlueLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.AccountBalance,
                        contentDescription = "Loan",
                        tint = IndBlue,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            SavedBillerBrand.MOBILE_PREPAID -> {
                Box(
                    modifier = Modifier
                        .size(size * 0.72f)
                        .clip(CircleShape)
                        .background(IndAmberLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PhoneAndroid,
                        contentDescription = "Mobile Prepaid",
                        tint = IndAmber,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            SavedBillerBrand.POSTPAID -> {
                Box(
                    modifier = Modifier
                        .size(size * 0.72f)
                        .clip(CircleShape)
                        .background(IndBlueLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PhoneAndroid,
                        contentDescription = "Mobile Postpaid",
                        tint = IndNavyHeader,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            SavedBillerBrand.LANDLINE -> {
                Box(
                    modifier = Modifier
                        .size(size * 0.72f)
                        .clip(CircleShape)
                        .background(IndBlueLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Call,
                        contentDescription = "Landline",
                        tint = IndNavyHeader,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            SavedBillerBrand.SUBSCRIPTION -> {
                Box(
                    modifier = Modifier
                        .size(size * 0.72f)
                        .clip(CircleShape)
                        .background(IndPurpleLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Subscriptions,
                        contentDescription = "Subscriptions",
                        tint = IndPurple,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            SavedBillerBrand.CABLE_TV -> {
                Box(
                    modifier = Modifier
                        .size(size * 0.72f)
                        .clip(CircleShape)
                        .background(IndAmberLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.LiveTv,
                        contentDescription = "Cable TV",
                        tint = IndAmber,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            SavedBillerBrand.OTHER -> {
                Box(
                    modifier = Modifier
                        .size(size * 0.72f)
                        .clip(CircleShape)
                        .background(IndBlueLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.ReceiptLong,
                        contentDescription = brand.displayName,
                        tint = IndBlue,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

enum class BillTileIconType {
    MOBILE_RECHARGE,
    DTH,
    FASTAG,
    CIBIL_SCORE,
    ELECTRICITY,
    LPG_GAS,
    CREDIT_CARD,
    MOBILE_POSTPAID,
    INSURANCE,
    BROADBAND,
    PIPED_GAS,
    WATER,
    LOAN_REPAYMENT,
    LANDLINE,
    SUBSCRIPTIONS,
    CABLE_TV,
    EDUCATION_FEES,
    MUNICIPAL_TAX,
    HOUSING_SOCIETY,
    RENTAL,
    PREPAID_METER,
    EV_RECHARGE,
    NCMC_METRO,
    HOSPITAL,
    RECURRING_DEPOSIT,
    NPS_PENSION,
    MUTUAL_FUND,
    CLUBS_ASSOCIATIONS,
    DONATIONS,
    FLEET_CARD,
    E_CHALLAN,
    OTHER_BILLER
}

fun resolveBillTileIconType(categoryName: String, slug: String = ""): BillTileIconType {
    val hay = "${categoryName.trim()} ${slug.trim()}".lowercase()
    return when {
        hay.contains("lpg") || hay.contains("cylinder") -> BillTileIconType.LPG_GAS
        hay.contains("prepaid meter") -> BillTileIconType.PREPAID_METER
        hay.contains("ev recharge") || hay.contains("electric vehicle") || hay.startsWith("ev ") -> BillTileIconType.EV_RECHARGE
        hay.contains("electricity") || hay.contains("power") -> BillTileIconType.ELECTRICITY
        hay.contains("credit card") -> BillTileIconType.CREDIT_CARD
        hay.contains("mobile postpaid") || hay.contains("postpaid") -> BillTileIconType.MOBILE_POSTPAID
        hay.contains("mobile prepaid") || hay.contains("prepaid") -> BillTileIconType.MOBILE_RECHARGE
        hay.contains("dth") -> BillTileIconType.DTH
        hay.contains("fastag") -> BillTileIconType.FASTAG
        hay.contains("ncmc") || hay.contains("metro") || hay.contains("transit") -> BillTileIconType.NCMC_METRO
        hay.contains("insurance") || hay.contains("lic") -> BillTileIconType.INSURANCE
        hay.contains("broadband") || hay.contains("internet") || hay.contains("fiber") -> BillTileIconType.BROADBAND
        hay.contains("gas") -> BillTileIconType.PIPED_GAS
        hay.contains("water") -> BillTileIconType.WATER
        hay.contains("loan") || hay.contains("emi") || hay.contains("repayment") -> BillTileIconType.LOAN_REPAYMENT
        hay.contains("landline") -> BillTileIconType.LANDLINE
        hay.contains("subscription") || hay.contains("ott") -> BillTileIconType.SUBSCRIPTIONS
        hay.contains("cable") -> BillTileIconType.CABLE_TV
        hay.contains("education") || hay.contains("school") || hay.contains("college") || hay.contains("tuition") -> BillTileIconType.EDUCATION_FEES
        hay.contains("municipal") || hay.contains("property tax") -> BillTileIconType.MUNICIPAL_TAX
        hay.contains("housing") || hay.contains("society") || hay.contains("apartment") -> BillTileIconType.HOUSING_SOCIETY
        hay.contains("rent") -> BillTileIconType.RENTAL
        hay.contains("hospital") || hay.contains("pathology") -> BillTileIconType.HOSPITAL
        hay.contains("recurring deposit") || hay.contains("rd ") -> BillTileIconType.RECURRING_DEPOSIT
        hay.contains("pension") || hay.contains("nps") -> BillTileIconType.NPS_PENSION
        hay.contains("mutual fund") || hay.contains("investment") -> BillTileIconType.MUTUAL_FUND
        hay.contains("club") || hay.contains("association") -> BillTileIconType.CLUBS_ASSOCIATIONS
        hay.contains("donation") || hay.contains("charity") || hay.contains("temple") -> BillTileIconType.DONATIONS
        hay.contains("fleet") -> BillTileIconType.FLEET_CARD
        hay.contains("challan") || hay.contains("traffic") -> BillTileIconType.E_CHALLAN
        else -> BillTileIconType.OTHER_BILLER
    }
}

@Composable
fun BbpsCategoryMiniIcon(
    categoryName: String,
    slug: String = "",
    size: Dp = 18.dp,
    modifier: Modifier = Modifier
) {
    val iconType = remember(categoryName, slug) { resolveBillTileIconType(categoryName, slug) }
    val (vector, tint, _) = billTileVisuals(iconType)
    Icon(
        imageVector = vector,
        contentDescription = null,
        tint = tint,
        modifier = modifier.size(size)
    )
}

private data class BillerBrandBadgeSpec(
    val shortMark: String,
    val bgColor: Color,
    val fgColor: Color,
    val accentColor: Color? = null,
    val isSquareCross: Boolean = false
)

private fun resolveKnownBillerBadge(biller: BbpsBiller): BillerBrandBadgeSpec? {
    val hay = "${biller.billerName} ${biller.billerId}".lowercase()
    return when {
        hay.contains("jio") -> BillerBrandBadgeSpec("Jio", BrandJioBlue, Color.White)
        hay.contains("airtel") -> BillerBrandBadgeSpec("airtel", BrandAirtelRed, Color.White)
        hay.contains("vodafone") || hay.startsWith("vi ") || hay.contains(" vi ") ->
            BillerBrandBadgeSpec("Vi", Color.White, BrandViCoral, BrandViAmber)
        hay.contains("bsnl") -> BillerBrandBadgeSpec("BSNL", BrandBsnlBlue, Color.White)
        hay.contains("hdfc") -> BillerBrandBadgeSpec("HDFC", BrandHdfcNavy, Color.White, BrandHdfcRed, isSquareCross = true)
        hay.contains("icici") -> BillerBrandBadgeSpec("ICICI", BrandIciciOrange, Color.White, BrandIciciMaroon)
        hay.contains("sbi") || hay.contains("state bank") -> BillerBrandBadgeSpec("SBI", BrandSbiBlue, Color.White)
        hay.contains("axis") -> BillerBrandBadgeSpec("AXIS", BrandAxisBurgundy, Color.White)
        hay.contains("kotak") -> BillerBrandBadgeSpec("KOTAK", BrandKotakRed, Color.White, BrandHdfcNavy)
        hay.contains("au small") || hay.contains("au bank") -> BillerBrandBadgeSpec("AU", BrandAuOrange, Color.White, BrandAuPurple)
        hay.contains("idfc") -> BillerBrandBadgeSpec("IDFC", BrandIdfcMaroon, Color.White)
        hay.contains("indusind") -> BillerBrandBadgeSpec("IIB", BrandIndusIndRed, Color.White)
        hay.contains("rbl") -> BillerBrandBadgeSpec("RBL", BrandHdfcNavy, Color.White, BrandHdfcRed)
        hay.contains("yes bank") -> BillerBrandBadgeSpec("YES", IndBlue, Color.White, BrandHdfcRed)
        hay.contains("amex") || hay.contains("american express") -> BillerBrandBadgeSpec("AMEX", IndBlue, Color.White)
        hay.contains("onecard") -> BillerBrandBadgeSpec("ONE", IndNavyHeader, Color.White, IndGreen)
        hay.contains("bajaj") -> BillerBrandBadgeSpec("BAJAJ", BrandBajajBlue, Color.White)
        hay.contains("tata play") || hay.contains("tata sky") -> BillerBrandBadgeSpec("PLAY", BrandTataBlue, Color.White, BrandIciciMaroon)
        hay.contains("tata power") || hay.contains("tata aia") || hay.contains("tata capital") ->
            BillerBrandBadgeSpec("TATA", BrandTataBlue, Color.White)
        hay.contains("adani") -> BillerBrandBadgeSpec("ADANI", BrandAdaniTeal, Color.White)
        hay.contains("indane") || hay.contains("indian oil") -> BillerBrandBadgeSpec("IOCL", BrandIndaneOrange, Color.White, BrandHdfcNavy)
        hay.contains("hp gas") || hay.contains("hpcl") -> BillerBrandBadgeSpec("HP", BrandHpBlue, Color.White, BrandHdfcRed)
        hay.contains("bharat gas") || hay.contains("bpcl") -> BillerBrandBadgeSpec("BPCL", BrandBharatGasBlue, Color.White, BrandLicGold)
        hay.contains("life insurance") || hay.contains("lic of india") || hay.startsWith("lic ") ->
            BillerBrandBadgeSpec("LIC", BrandLicNavy, BrandLicGold)
        hay.contains("tgspdcl") || hay.contains("tsspdcl") || hay.contains("then00000telpr") ->
            BillerBrandBadgeSpec("TG", IndAmber, Color.White, IndBlue)
        hay.contains("tgnpdcl") || hay.contains("tsnpdcl") ->
            BillerBrandBadgeSpec("NP", IndAmber, Color.White, IndBlue)
        hay.contains("bescom") -> BillerBrandBadgeSpec("BES", IndBlue, Color.White, IndAmber)
        hay.contains("msedcl") || hay.contains("mahavitaran") -> BillerBrandBadgeSpec("MSE", IndAmber, Color.White, IndRed)
        hay.contains("bses") -> BillerBrandBadgeSpec("BSES", BrandHdfcRed, Color.White)
        hay.contains("torrent") -> BillerBrandBadgeSpec("TP", IndBlue, Color.White, IndGreen)
        hay.contains("cesc") -> BillerBrandBadgeSpec("CESC", BrandTataBlue, Color.White)
        hay.contains("tangedco") -> BillerBrandBadgeSpec("TNEB", IndGreen, Color.White)
        hay.contains("kseb") -> BillerBrandBadgeSpec("KSEB", IndCyan, Color.White)
        hay.contains("uppcl") -> BillerBrandBadgeSpec("UPP", BharatSaffron, Color.White)
        hay.contains("pspcl") -> BillerBrandBadgeSpec("PSP", IndBlue, Color.White)
        hay.contains("act ") || hay.contains("act fibernet") -> BillerBrandBadgeSpec("ACT", BrandActRed, Color.White)
        hay.contains("dish tv") -> BillerBrandBadgeSpec("DISH", BrandDishOrange, Color.White)
        hay.contains("sun direct") -> BillerBrandBadgeSpec("SUN", BharatSaffron, Color.White)
        hay.contains("d2h") -> BillerBrandBadgeSpec("d2h", IndPurple, Color.White)
        hay.contains("muthoot") -> BillerBrandBadgeSpec("MF", BrandHdfcRed, Color.White)
        hay.contains("federal bank") -> BillerBrandBadgeSpec("FED", BrandHdfcNavy, BrandLicGold)
        hay.contains("bank of baroda") -> BillerBrandBadgeSpec("BOB", BharatSaffron, Color.White)
        hay.contains("canara") -> BillerBrandBadgeSpec("CNB", IndCyan, Color.White)
        hay.contains("punjab national") || hay.contains("pnb") -> BillerBrandBadgeSpec("PNB", BrandAxisBurgundy, BrandLicGold)
        hay.contains("igl") || hay.contains("indraprastha gas") -> BillerBrandBadgeSpec("IGL", IndGreen, Color.White, BrandLicGold)
        hay.contains("mgl") || hay.contains("mahanagar gas") -> BillerBrandBadgeSpec("MGL", IndGreen, Color.White)
        hay.contains("gujarat gas") -> BillerBrandBadgeSpec("GGL", IndBlue, Color.White)
        hay.contains("star health") -> BillerBrandBadgeSpec("STAR", IndBlue, Color.White)
        hay.contains("max life") -> BillerBrandBadgeSpec("MAX", BrandHdfcNavy, Color.White, BharatSaffron)
        else -> null
    }
}

/**
 * Circular brand/category emblem rendered for EVERY individual BBPS biller (popular, regional, and rare).
 */
@Composable
fun BbpsBillerBrandIcon(
    biller: BbpsBiller,
    categoryHint: String = "",
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    val known = remember(biller.billerId, biller.billerName) { resolveKnownBillerBadge(biller) }
    val categoryIconType = remember(biller.categoryName, categoryHint) {
        resolveBillTileIconType(biller.categoryName.ifBlank { categoryHint })
    }
    val (fallbackVector, fallbackTint, fallbackSoftBg) = billTileVisuals(categoryIconType)

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Color.White)
            .border(1.dp, IndBorder, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (known != null) {
            if (known.isSquareCross) {
                // Iconic geometric frame emblem (e.g. HDFC Bank)
                Box(
                    modifier = Modifier
                        .size(size * 0.64f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(known.accentColor ?: BrandHdfcRed)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color.White)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(known.bgColor)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(size * 0.78f)
                        .clip(CircleShape)
                        .background(known.bgColor)
                        .then(
                            if (known.accentColor != null) {
                                Modifier.border(1.5.dp, known.accentColor, CircleShape)
                            } else Modifier
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = known.shortMark,
                        color = known.fgColor,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = when {
                            known.shortMark.length <= 2 -> 13.sp
                            known.shortMark.length <= 3 -> 11.sp
                            known.shortMark.length <= 4 -> 9.5.sp
                            else -> 8.5.sp
                        },
                        maxLines = 1,
                        letterSpacing = (-0.3).sp
                    )
                }
            }
        } else {
            // Crisp category-styled icon badge for every regional & rare biller
            Box(
                modifier = Modifier
                    .size(size * 0.78f)
                    .clip(CircleShape)
                    .background(fallbackSoftBg)
                    .border(1.dp, fallbackTint.copy(alpha = 0.25f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = fallbackVector,
                    contentDescription = biller.billerName,
                    tint = fallbackTint,
                    modifier = Modifier.size(size * 0.44f)
                )
            }
        }
    }
}

/**
 * Pastel pill color pair matching the sleek soft-luxury aesthetic of the Bills & Recharges bento cards.
 */
enum class BentoPillTone(val bg: Color, val fg: Color) {
    MINT(Color(0xFFDDF7E8), Color(0xFF0E7C4B)),
    CHAMBER_AMBER(Color(0xFFFEF3D0), Color(0xFF9A5B06)),
    SOFT_CORAL(Color(0xFFFDE4E1), Color(0xFFB42318)),
    ICE_SKY(Color(0xFFDFEFFF), Color(0xFF1456B8)),
    LILAC(Color(0xFFEDE7FE), Color(0xFF5B21B6))
}

private val BentoRoseAccent = Color(0xFFB85C7E)
private val BentoArrowCircleBg = Color(0xFFF3F5FA)
private val BentoCardBorder = Color(0xFFECEFF6)

@Composable
fun BentoDiagonalArrowBadge(
    size: Dp = 18.dp,
    tint: Color = IndNavyHeader,
    bgColor: Color = BentoArrowCircleBg,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size * 0.52f)) {
            val strokePx = 1.5.dp.toPx()
            val start = Offset(this.size.width * 0.16f, this.size.height * 0.84f)
            val end = Offset(this.size.width * 0.84f, this.size.height * 0.16f)
            drawLine(
                color = tint,
                start = start,
                end = end,
                strokeWidth = strokePx,
                cap = StrokeCap.Round
            )
            drawLine(
                color = tint,
                start = Offset(this.size.width * 0.34f, this.size.height * 0.16f),
                end = end,
                strokeWidth = strokePx,
                cap = StrokeCap.Round
            )
            drawLine(
                color = tint,
                start = Offset(this.size.width * 0.84f, this.size.height * 0.66f),
                end = end,
                strokeWidth = strokePx,
                cap = StrokeCap.Round
            )
        }
    }
}

/**
 * Sleek floating white bento card for 4-per-line Bills & Recharges service tiles:
 * top-right pastel pill badge, centered luminous icon showcase, subtle rose-plum meta tag + circular ↗ indicator,
 * and crisp full-width bold title.
 */
@Composable
fun BillCategoryTile(
    label: String,
    iconType: BillTileIconType,
    badgeText: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitleTag: String? = null,
    pillTone: BentoPillTone? = null
) {
    val (vector, tint, softBg) = billTileVisuals(iconType)
    val resolvedTone = pillTone ?: defaultPillTone(iconType)
    val resolvedSubtitle = subtitleTag ?: defaultSubtitleTag(iconType)

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = Color.White,
        shadowElevation = 2.dp,
        tonalElevation = 0.dp,
        border = BorderStroke(0.8.dp, BentoCardBorder),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 7.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            // Top-right pastel pill slot (kept uniform height so all 4 cards align optically across every row)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(15.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                if (!badgeText.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = resolvedTone.bg
                    ) {
                        Text(
                            text = badgeText,
                            color = resolvedTone.fg,
                            fontSize = 7.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            lineHeight = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                        )
                    }
                }
            }

            // Centered luminous icon showcase
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(softBg, softBg.copy(alpha = 0.35f))
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (iconType == BillTileIconType.FASTAG) {
                        Canvas(modifier = Modifier.size(22.dp)) {
                            drawRoundRect(
                                color = IndNavyHeader,
                                topLeft = Offset(1f, size.height * 0.2f),
                                size = Size(size.width - 2f, size.height * 0.6f),
                                cornerRadius = CornerRadius(5f, 5f),
                                style = Stroke(width = 2.4f)
                            )
                            drawRect(
                                color = BharatSaffron,
                                topLeft = Offset(3f, size.height * 0.22f),
                                size = Size(size.width - 6f, size.height * 0.16f)
                            )
                            drawRect(
                                color = IndGreen,
                                topLeft = Offset(3f, size.height * 0.62f),
                                size = Size(size.width - 6f, size.height * 0.16f)
                            )
                        }
                    } else {
                        Icon(
                            imageVector = vector,
                            contentDescription = label.replace("\n", " "),
                            tint = tint,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Pastel micro-caption + signature circular ↗ button row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = resolvedSubtitle,
                    fontSize = 8.5.sp,
                    lineHeight = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = BentoRoseAccent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                BentoDiagonalArrowBadge(size = 17.dp)
            }

            // Crisp bold title with uniform 2-line box height for razor-sharp row alignment
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp),
                contentAlignment = Alignment.TopStart
            ) {
                Text(
                    text = label.replace("\n", " "),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.5.sp,
                    lineHeight = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = IndNavyHeader,
                    textAlign = TextAlign.Start,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun defaultPillTone(type: BillTileIconType): BentoPillTone = when (type) {
    BillTileIconType.MOBILE_RECHARGE,
    BillTileIconType.FASTAG,
    BillTileIconType.INSURANCE,
    BillTileIconType.EV_RECHARGE,
    BillTileIconType.RECURRING_DEPOSIT,
    BillTileIconType.MUTUAL_FUND -> BentoPillTone.MINT

    BillTileIconType.ELECTRICITY,
    BillTileIconType.PIPED_GAS,
    BillTileIconType.CABLE_TV,
    BillTileIconType.RENTAL,
    BillTileIconType.PREPAID_METER,
    BillTileIconType.E_CHALLAN -> BentoPillTone.CHAMBER_AMBER

    BillTileIconType.LPG_GAS,
    BillTileIconType.HOSPITAL,
    BillTileIconType.DONATIONS -> BentoPillTone.SOFT_CORAL

    BillTileIconType.CIBIL_SCORE,
    BillTileIconType.SUBSCRIPTIONS,
    BillTileIconType.NCMC_METRO,
    BillTileIconType.NPS_PENSION -> BentoPillTone.LILAC

    else -> BentoPillTone.ICE_SKY
}

private fun defaultSubtitleTag(type: BillTileIconType): String = when (type) {
    BillTileIconType.MOBILE_RECHARGE -> "0 Fee"
    BillTileIconType.DTH -> "Instant"
    BillTileIconType.FASTAG -> "Auto Topup"
    BillTileIconType.CIBIL_SCORE -> "Report"
    BillTileIconType.ELECTRICITY -> "Instant"
    BillTileIconType.LPG_GAS -> "Book Now"
    BillTileIconType.CREDIT_CARD -> "0 Fee"
    BillTileIconType.MOBILE_POSTPAID -> "BBPS"
    BillTileIconType.INSURANCE -> "Verified"
    BillTileIconType.BROADBAND -> "Instant"
    BillTileIconType.PIPED_GAS -> "BBPS"
    BillTileIconType.WATER -> "BBPS"
    BillTileIconType.LOAN_REPAYMENT -> "EMI Pay"
    BillTileIconType.LANDLINE -> "BBPS"
    BillTileIconType.SUBSCRIPTIONS -> "Renew"
    BillTileIconType.CABLE_TV -> "Instant"
    else -> "BBPS"
}

private fun billTileVisuals(type: BillTileIconType): Triple<ImageVector, Color, Color> = when (type) {
    BillTileIconType.MOBILE_RECHARGE -> Triple(Icons.Default.PhoneAndroid, IndAmber, IndAmberLight)
    BillTileIconType.DTH -> Triple(Icons.Default.SatelliteAlt, IndBlue, IndBlueLight)
    BillTileIconType.FASTAG -> Triple(Icons.Default.DirectionsCar, IndGreen, IndGreenLight)
    BillTileIconType.CIBIL_SCORE -> Triple(Icons.Default.Assessment, IndPurple, IndPurpleLight)
    BillTileIconType.ELECTRICITY -> Triple(Icons.Default.Lightbulb, IndAmber, IndAmberLight)
    BillTileIconType.LPG_GAS -> Triple(Icons.Default.PropaneTank, IndRed, IndRedLight)
    BillTileIconType.CREDIT_CARD -> Triple(Icons.Default.CreditCard, IndBlue, IndBlueLight)
    BillTileIconType.MOBILE_POSTPAID -> Triple(Icons.Default.ReceiptLong, IndNavyHeader, IndBlueLight)
    BillTileIconType.INSURANCE -> Triple(Icons.Default.Shield, IndGreen, IndGreenLight)
    BillTileIconType.BROADBAND -> Triple(Icons.Default.Router, IndCyan, IndCyanLight)
    BillTileIconType.PIPED_GAS -> Triple(Icons.Default.LocalFireDepartment, IndAmber, IndAmberLight)
    BillTileIconType.WATER -> Triple(Icons.Default.WaterDrop, IndCyan, IndCyanLight)
    BillTileIconType.LOAN_REPAYMENT -> Triple(Icons.Default.AccountBalance, IndBlue, IndBlueLight)
    BillTileIconType.LANDLINE -> Triple(Icons.Default.Call, IndNavyHeader, IndBlueLight)
    BillTileIconType.SUBSCRIPTIONS -> Triple(Icons.Default.Subscriptions, IndPurple, IndPurpleLight)
    BillTileIconType.CABLE_TV -> Triple(Icons.Default.LiveTv, IndAmber, IndAmberLight)
    BillTileIconType.EDUCATION_FEES -> Triple(Icons.Default.School, IndBlue, IndBlueLight)
    BillTileIconType.MUNICIPAL_TAX -> Triple(Icons.Default.LocationCity, IndNavyHeader, IndBlueLight)
    BillTileIconType.HOUSING_SOCIETY -> Triple(Icons.Default.Apartment, IndCyan, IndCyanLight)
    BillTileIconType.RENTAL -> Triple(Icons.Default.Home, IndAmber, IndAmberLight)
    BillTileIconType.PREPAID_METER -> Triple(Icons.Default.ElectricMeter, IndAmber, IndAmberLight)
    BillTileIconType.EV_RECHARGE -> Triple(Icons.Default.EvStation, IndGreen, IndGreenLight)
    BillTileIconType.NCMC_METRO -> Triple(Icons.Default.DirectionsSubway, IndPurple, IndPurpleLight)
    BillTileIconType.HOSPITAL -> Triple(Icons.Default.LocalHospital, IndRed, IndRedLight)
    BillTileIconType.RECURRING_DEPOSIT -> Triple(Icons.Default.Savings, IndGreen, IndGreenLight)
    BillTileIconType.NPS_PENSION -> Triple(Icons.Default.AccountBalance, IndPurple, IndPurpleLight)
    BillTileIconType.MUTUAL_FUND -> Triple(Icons.Default.TrendingUp, IndGreen, IndGreenLight)
    BillTileIconType.CLUBS_ASSOCIATIONS -> Triple(Icons.Default.Groups, IndCyan, IndCyanLight)
    BillTileIconType.DONATIONS -> Triple(Icons.Default.VolunteerActivism, IndRed, IndRedLight)
    BillTileIconType.FLEET_CARD -> Triple(Icons.Default.LocalShipping, IndNavyHeader, IndBlueLight)
    BillTileIconType.E_CHALLAN -> Triple(Icons.Default.Gavel, IndAmber, IndAmberLight)
    BillTileIconType.OTHER_BILLER -> Triple(Icons.Default.ReceiptLong, IndBlue, IndBlueLight)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddManageBillerDialog(
    savedBillers: List<SavedBillerRecord>,
    onDismiss: () -> Unit,
    onAddBiller: (nickname: String, accountNumber: String, brand: SavedBillerBrand) -> String?,
    onDeleteBiller: (String) -> Unit
) {
    var selectedBrand by remember { mutableStateOf(SavedBillerBrand.ELECTRICITY) }
    var nickname by remember { mutableStateOf("") }
    var accountNumber by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = {
            Text(
                text = "Add / Manage Billers",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = IndTextPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Select Brand / Category",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = IndTextSecondary
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(SavedBillerBrand.entries.filter { it.isSupportedBiller }) { brand ->
                        FilterChip(
                            selected = selectedBrand == brand,
                            onClick = {
                                selectedBrand = brand
                                errorMsg = null
                            },
                            label = { Text(brand.displayName, fontSize = 11.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = nickname,
                    onValueChange = { nickname = it },
                    label = { Text("Nickname (e.g. Home Power, Amma)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("m247_add_biller_nickname")
                )

                OutlinedTextField(
                    value = accountNumber,
                    onValueChange = {
                        accountNumber = it
                        errorMsg = null
                    },
                    label = {
                        Text(
                            if (selectedBrand.isMobileRecharge) "10-Digit Mobile Number"
                            else "USN / Consumer / Account Number"
                        )
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("m247_add_biller_account")
                )

                if (!errorMsg.isNullOrBlank()) {
                    Text(
                        text = errorMsg.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = IndRed
                    )
                }

                Button(
                    onClick = {
                        val err = onAddBiller(nickname, accountNumber, selectedBrand)
                        if (err != null) {
                            errorMsg = err
                        } else {
                            nickname = ""
                            accountNumber = ""
                            errorMsg = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndBlue),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("m247_save_biller_btn")
                ) {
                    Text("Save Biller", fontWeight = FontWeight.Bold)
                }

                if (savedBillers.isNotEmpty()) {
                    HorizontalDivider(color = IndBorder)
                    Text(
                        text = "Saved Billers (${savedBillers.size})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = IndTextPrimary
                    )
                    savedBillers.forEach { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                SavedBillerBrandAvatar(brand = item.brand, size = 34.dp)
                                Column {
                                    Text(
                                        text = item.nickname,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = IndTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${item.categoryLabel} • ${item.accountNumber}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = IndTextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onDeleteBiller(item.id) },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Delete ${item.nickname}",
                                    tint = IndRed
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", fontWeight = FontWeight.Bold, color = IndBlue)
            }
        }
    )
}

/**
 * Dialog for inspecting or removing BBPS / Merchant247 API-verified billers.
 * Users add new billers by fetching a real bill through Bharat Connect (BBPS) or completing a recharge.
 */
@Composable
fun ManageVerifiedBillersDialog(
    verifiedBillers: List<SavedBillerRecord>,
    onDismiss: () -> Unit,
    onDeleteBiller: (String) -> Unit,
    onFetchNewBiller: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = {
            Text(
                text = "Manage Your Billers",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = IndTextPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Billers verified from Bharat Connect (BBPS) & Merchant247 APIs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IndTextSecondary
                )
                if (verifiedBillers.isEmpty()) {
                    Text(
                        text = "No verified billers yet. Fetch a live bill via Bharat Connect to save it automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = IndTextMuted
                    )
                } else {
                    verifiedBillers.forEach { biller ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(IndBackground)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (biller.billerId.isNotBlank()) {
                                BbpsBillerBrandIcon(
                                    biller = BbpsBiller(
                                        billerId = biller.billerId,
                                        billerName = biller.billerName.ifBlank { biller.nickname },
                                        categoryName = biller.categoryLabel
                                    ),
                                    categoryHint = biller.categoryLabel,
                                    size = 38.dp
                                )
                            } else {
                                SavedBillerBrandAvatar(brand = biller.brand, size = 38.dp)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = biller.billerName.ifBlank { biller.nickname },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = IndTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${biller.categoryLabel} • ${biller.accountNumber}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = IndTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { onDeleteBiller(biller.id) },
                                modifier = Modifier
                                    .size(40.dp)
                                    .testTag("m247_delete_biller_${biller.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Remove biller",
                                    tint = IndRed,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
                Button(
                    onClick = {
                        onDismiss()
                        onFetchNewBiller()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndBlue),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("m247_fetch_new_biller_btn")
                ) {
                    Text("Fetch New Bill via Bharat Connect", fontWeight = FontWeight.Bold)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", fontWeight = FontWeight.Bold, color = IndBlue)
            }
        }
    )
}
