package com.example.ui.screens.merchant247

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxSize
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
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(com.example.R.drawable.brand_bharat_connect),
            contentDescription = "Bharat Connect",
            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
        )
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
                OriginalBrandImageBadge(
                    name = "Jio",
                    size = size,
                    showBorder = false
                )
            }
            SavedBillerBrand.AIRTEL -> {
                OriginalBrandImageBadge(
                    name = "Airtel",
                    size = size,
                    showBorder = false
                )
            }
            SavedBillerBrand.VI -> {
                OriginalBrandImageBadge(
                    name = "Vi",
                    size = size,
                    showBorder = false
                )
            }
            SavedBillerBrand.BSNL -> {
                OriginalBrandImageBadge(
                    name = "BSNL",
                    size = size,
                    showBorder = false
                )
            }
            SavedBillerBrand.ELECTRICITY -> {
                OriginalBrandImageBadge(
                    name = "Tata Power",
                    categoryHint = "Electricity",
                    size = size,
                    showBorder = false
                )
            }
            SavedBillerBrand.CREDIT_CARD -> {
                OriginalBrandImageBadge(
                    name = "HDFC Credit Card",
                    categoryHint = "Credit Card",
                    size = size,
                    showBorder = false
                )
            }
            SavedBillerBrand.FASTAG -> {
                OriginalBrandImageBadge(
                    name = "FASTag",
                    categoryHint = "FASTag",
                    size = size,
                    showBorder = false
                )
            }
            SavedBillerBrand.DTH -> {
                OriginalBrandImageBadge(
                    name = "Tata Play",
                    categoryHint = "DTH",
                    size = size,
                    showBorder = false
                )
            }
            SavedBillerBrand.BROADBAND -> {
                OriginalBrandImageBadge(
                    name = "ACT Fibernet",
                    categoryHint = "Broadband",
                    size = size,
                    showBorder = false
                )
            }
            SavedBillerBrand.GAS -> {
                OriginalBrandImageBadge(
                    name = "Indane Gas",
                    categoryHint = "LPG Gas",
                    size = size,
                    showBorder = false
                )
            }
            SavedBillerBrand.WATER -> {
                OriginalBrandImageBadge(
                    name = "Water Board",
                    categoryHint = "Water",
                    size = size,
                    showBorder = false
                )
            }
            SavedBillerBrand.INSURANCE -> {
                OriginalBrandImageBadge(
                    name = "LIC of India",
                    categoryHint = "Insurance",
                    size = size,
                    showBorder = false
                )
            }
            SavedBillerBrand.LOAN -> {
                OriginalBrandImageBadge(
                    name = "Bajaj Finserv",
                    categoryHint = "Loan",
                    size = size,
                    showBorder = false
                )
            }
            SavedBillerBrand.MOBILE_PREPAID -> {
                OriginalBrandImageBadge(
                    name = "Jio",
                    categoryHint = "Mobile Prepaid",
                    size = size,
                    showBorder = false
                )
            }
            SavedBillerBrand.POSTPAID -> {
                OriginalBrandImageBadge(
                    name = "Airtel",
                    categoryHint = "Mobile Postpaid",
                    size = size,
                    showBorder = false
                )
            }
            SavedBillerBrand.LANDLINE -> {
                OriginalBrandImageBadge(
                    name = "BSNL",
                    categoryHint = "Landline",
                    size = size,
                    showBorder = false
                )
            }
            SavedBillerBrand.SUBSCRIPTION -> {
                OriginalBrandImageBadge(
                    name = "Netflix",
                    categoryHint = "Subscription",
                    size = size,
                    showBorder = false
                )
            }
            SavedBillerBrand.CABLE_TV -> {
                OriginalBrandImageBadge(
                    name = "Hathway",
                    categoryHint = "Cable TV",
                    size = size,
                    showBorder = false
                )
            }
            SavedBillerBrand.OTHER -> {
                OriginalBrandImageBadge(
                    name = "Bharat Connect",
                    categoryHint = "BBPS",
                    size = size,
                    showBorder = false
                )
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

/**
 * Circular original brand image badge rendered for EVERY individual BBPS biller
 * (Electricity boards, Banks, FASTag issuers, Telecom, Gas, Insurance, OTT, or local billers).
 */
@Composable
fun BbpsBillerBrandIcon(
    biller: BbpsBiller,
    categoryHint: String = "",
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    val effectiveHint = biller.categoryName.ifBlank { categoryHint }
    val categoryIconType = remember(biller.categoryName, categoryHint) {
        resolveBillTileIconType(effectiveHint)
    }
    val (fallbackVector, fallbackTint, fallbackSoftBg) = billTileVisuals(categoryIconType)
    val resolvedName = remember(biller.billerName, biller.billerId, effectiveHint) {
        if (resolveOriginalBrandDrawable(biller.billerName, effectiveHint) != null ||
            resolveOfficialBrandLogoUrl(biller.billerName, effectiveHint) != null
        ) {
            biller.billerName
        } else {
            "${biller.billerName} ${biller.billerId}".trim()
        }
    }

    OriginalBrandImageBadge(
        name = resolvedName,
        categoryHint = effectiveHint,
        logoUrl = biller.logoUrl,
        size = size,
        shape = CircleShape,
        showBorder = true,
        fallbackIcon = fallbackVector,
        fallbackTint = fallbackTint,
        fallbackBg = fallbackSoftBg,
        modifier = modifier
    )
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
 * Shared synchronized animation phase holder so the entire Bills & Recharges grid
 * animates smoothly at 60fps like lightweight GIFs from a single InfiniteTransition.
 */
@Composable
fun rememberBillCategoryAnimationClock(): Pair<Float, Float> {
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "bill_showcase")
    val phase = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(
                durationMillis = 4800,
                easing = androidx.compose.animation.core.LinearEasing
            ),
            repeatMode = androidx.compose.animation.core.RepeatMode.Restart
        ),
        label = "phase"
    )
    val pulse = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(
                durationMillis = 1500,
                easing = androidx.compose.animation.core.FastOutSlowInEasing
            ),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "pulse"
    )
    return phase.value to pulse.value
}

/**
 * Airtel Products–inspired sleek white rounded card:
 * clean hairline border, centered bold title at the top, optional micro-pill tag,
 * and a vibrant animated GIF-like illustration filling the lower showcase stage.
 */
@Composable
fun BillCategoryTile(
    label: String,
    iconType: BillTileIconType,
    badgeText: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitleTag: String? = null,
    pillTone: BentoPillTone? = null,
    animPhase: Float? = null,
    animPulse: Float? = null
) {
    val resolvedTone = pillTone ?: defaultPillTone(iconType)
    val (phase, pulse) = if (animPhase != null && animPulse != null) {
        animPhase to animPulse
    } else {
        rememberBillCategoryAnimationClock()
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = Color.White,
        shadowElevation = 1.5.dp,
        tonalElevation = 0.dp,
        border = BorderStroke(1.dp, Color(0xFFE5EAF3)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Centered bold title at top matching Airtel Products aesthetic
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label.replace("\n", " "),
                    style = MaterialTheme.typography.labelMedium,
                    fontSize = 11.5.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF111827),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Large animated GIF-like colorful showcase stage
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp),
                contentAlignment = Alignment.Center
            ) {
                BillCategoryAnimatedArtwork(
                    iconType = iconType,
                    phase = phase,
                    pulse = pulse,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Subtle crisp bottom micro-pill (e.g. INSTANT, 0 FEE, OTT, BBPS)
            if (!badgeText.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = resolvedTone.bg
                ) {
                    Text(
                        text = badgeText,
                        color = resolvedTone.fg,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            } else {
                Spacer(modifier = Modifier.height(14.dp))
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
                                val itemEffectiveName = item.billerName.ifBlank {
                                    item.operatorName.ifBlank { item.nickname }
                                }
                                if (item.logoUrl.isNotBlank() ||
                                    resolveOriginalBrandDrawable(itemEffectiveName, item.categoryLabel) != null ||
                                    resolveOfficialBrandLogoUrl(itemEffectiveName, item.categoryLabel) != null
                                ) {
                                    OriginalBrandImageBadge(
                                        name = itemEffectiveName,
                                        categoryHint = item.categoryLabel,
                                        logoUrl = item.logoUrl,
                                        size = 34.dp
                                    )
                                } else {
                                    SavedBillerBrandAvatar(brand = item.brand, size = 34.dp)
                                }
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
                            val effectiveName = biller.billerName.ifBlank {
                                biller.operatorName.ifBlank { biller.nickname }
                            }
                            if (biller.billerId.isNotBlank() ||
                                biller.logoUrl.isNotBlank() ||
                                resolveOriginalBrandDrawable(effectiveName, biller.categoryLabel) != null ||
                                resolveOfficialBrandLogoUrl(effectiveName, biller.categoryLabel) != null
                            ) {
                                BbpsBillerBrandIcon(
                                    biller = BbpsBiller(
                                        billerId = biller.billerId,
                                        billerName = effectiveName,
                                        categoryName = biller.categoryLabel,
                                        logoUrl = biller.logoUrl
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
