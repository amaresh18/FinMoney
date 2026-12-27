package com.example.ui.screens.merchant247

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.EvStation
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.VolunteerActivism
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/**
 * Extended animated colorful category artwork for secondary & specialized BBPS categories,
 * alternating cleanly with real original Indian brand logos (Metro, Apollo/Fortis/Max,
 * Parivahan e-Challan, IOCL/HPCL/BPCL Fleet, Tata Power/Adani EV, SBI/HDFC/ICICI/Axis, BYJU'S/Unacademy).
 */
@Composable
fun BillCategoryExtendedArtwork(
    iconType: BillTileIconType,
    phase: Float,
    pulse: Float,
    modifier: Modifier = Modifier
) {
    when (iconType) {
        BillTileIconType.MUNICIPAL_TAX -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "CIVIC & TAX",
            captionColor = Color(0xFFB45309),
            modifier = modifier
        ) { ArtworkClassicBankBuilding(pulse) }

        BillTileIconType.NPS_PENSION -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "SBI • HDFC • PENSION",
            captionColor = Color(0xFF4338CA),
            modifier = modifier
        ) { ArtworkClassicBankBuilding(pulse) }

        BillTileIconType.MUTUAL_FUND,
        BillTileIconType.RECURRING_DEPOSIT -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "SBI • HDFC • ICICI",
            captionColor = Color(0xFF059669),
            modifier = modifier
        ) { ArtworkGrowthChartCoins(pulse) }

        BillTileIconType.EV_RECHARGE -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "TATA • ADANI • EV",
            captionColor = Color(0xFF16A34A),
            modifier = modifier
        ) { ArtworkEvBattery(pulse) }

        BillTileIconType.NCMC_METRO -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "METRO • NCMC",
            captionColor = Color(0xFF4338CA),
            modifier = modifier
        ) { ArtworkMetroTransit(pulse) }

        BillTileIconType.HOSPITAL -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "APOLLO • FORTIS • MAX",
            captionColor = Color(0xFFDC2626),
            modifier = modifier
        ) { ArtworkHospitalHeartbeat(pulse) }

        BillTileIconType.PREPAID_METER -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "DISCOM METERS",
            captionColor = Color(0xFF0284C7),
            modifier = modifier
        ) { ArtworkDigitalMeter(pulse) }

        BillTileIconType.EDUCATION_FEES -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "SCHOOL • EDTECH",
            captionColor = Color(0xFF2563EB),
            modifier = modifier
        ) { ArtworkOriginalBrandEmblem("BYJU'S", "Education", pulse) }

        BillTileIconType.HOUSING_SOCIETY -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "BBPS SOCIETY",
            captionColor = Color(0xFF0891B2),
            modifier = modifier
        ) { ArtworkFloatingBadgeIcon(Icons.Default.Apartment, Color(0xFF0891B2), Color(0xFFCFFAFE), pulse) }

        BillTileIconType.RENTAL -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "BANKS • RENT PAY",
            captionColor = Color(0xFFD97706),
            modifier = modifier
        ) { ArtworkFloatingBadgeIcon(Icons.Default.Home, Color(0xFFD97706), Color(0xFFFEF3C7), pulse) }

        BillTileIconType.FLEET_CARD -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "IOCL • HP • BPCL",
            captionColor = Color(0xFF1E3A8A),
            modifier = modifier
        ) { ArtworkOriginalBrandEmblem("Indian Oil", "Fleet Card", pulse) }

        BillTileIconType.E_CHALLAN -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "PARIVAHAN",
            captionColor = Color(0xFFB45309),
            modifier = modifier
        ) { ArtworkOriginalBrandEmblem("Parivahan eChallan", "e-Challan", pulse) }

        BillTileIconType.CLUBS_ASSOCIATIONS -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "CLUBS • BBPS",
            captionColor = Color(0xFF7C3AED),
            modifier = modifier
        ) { ArtworkFloatingBadgeIcon(Icons.Default.Groups, Color(0xFF7C3AED), Color(0xFFEDE9FE), pulse) }

        BillTileIconType.DONATIONS -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "VERIFIED TRUSTS",
            captionColor = Color(0xFFDC2626),
            modifier = modifier
        ) { ArtworkFloatingBadgeIcon(Icons.Default.VolunteerActivism, Color(0xFFDC2626), Color(0xFFFEE2E2), pulse) }

        else -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "BHARAT CONNECT",
            captionColor = Color(0xFF2563EB),
            modifier = modifier
        ) { ArtworkFloatingBadgeIcon(Icons.Default.ReceiptLong, Color(0xFF2563EB), Color(0xFFE0E7FF), pulse) }
    }
}

@Composable
private fun ArtworkClassicBankBuilding(pulse: Float) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = size.width * 0.5f
        val baseY = size.height * 0.80f
        val w = 40.dp.toPx()
        drawRoundRect(Color(0xFFCBD5E1), Offset(cx - w * 0.55f, baseY - 5.dp.toPx()), Size(w * 1.1f, 5.dp.toPx()), CornerRadius(2f, 2f))
        for (i in 0..2) {
            val px = cx - w * 0.36f + i * w * 0.32f
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(Color(0xFFF8FAFC), Color(0xFFCBD5E1))),
                topLeft = Offset(px, baseY - 24.dp.toPx()),
                size = Size(5.dp.toPx(), 19.dp.toPx()),
                cornerRadius = CornerRadius(2f, 2f)
            )
        }
        val roof = Path().apply {
            moveTo(cx, baseY - 38.dp.toPx() - 2.dp.toPx() * pulse)
            lineTo(cx + w * 0.55f, baseY - 24.dp.toPx())
            lineTo(cx - w * 0.55f, baseY - 24.dp.toPx())
            close()
        }
        drawPath(roof, brush = Brush.linearGradient(listOf(Color(0xFFD97706), Color(0xFFB45309))))
    }
}

@Composable
private fun ArtworkGrowthChartCoins(pulse: Float) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val baseY = size.height * 0.80f
        val bars = listOf(0.32f, 0.52f, 0.72f, 0.92f)
        bars.forEachIndexed { idx, hRatio ->
            val barH = size.height * 0.56f * hRatio * (0.85f + 0.15f * pulse)
            val bx = size.width * (0.20f + idx * 0.17f)
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(Color(0xFF10B981), Color(0xFF059669))),
                topLeft = Offset(bx, baseY - barH),
                size = Size(7.dp.toPx(), barH),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            )
        }
        drawCircle(
            color = Color(0xFFF59E0B),
            radius = 4.5.dp.toPx(),
            center = Offset(size.width * 0.76f, size.height * (0.24f - 0.04f * pulse))
        )
    }
}

@Composable
private fun ArtworkEvBattery(pulse: Float) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                color = Color(0xFF22C55E).copy(alpha = 0.20f * pulse),
                radius = size.minDimension * (0.34f + 0.12f * pulse),
                center = center
            )
        }
        Icon(
            imageVector = Icons.Default.EvStation,
            contentDescription = null,
            tint = Color(0xFF16A34A),
            modifier = Modifier
                .size(32.dp)
                .graphicsLayer {
                    val s = 0.95f + 0.08f * pulse
                    scaleX = s
                    scaleY = s
                }
        )
    }
}

@Composable
private fun ArtworkMetroTransit(pulse: Float) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = size.width * 0.5f + (pulse - 0.5f) * 6.dp.toPx()
        val cy = size.height * 0.52f
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(Color(0xFF6366F1), Color(0xFF4338CA))),
            topLeft = Offset(cx - 15.dp.toPx(), cy - 18.dp.toPx()),
            size = Size(30.dp.toPx(), 34.dp.toPx()),
            cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx())
        )
        drawRoundRect(
            color = Color(0xFFBAE6FD),
            topLeft = Offset(cx - 10.dp.toPx(), cy - 13.dp.toPx()),
            size = Size(20.dp.toPx(), 12.dp.toPx()),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        )
        drawCircle(color = Color(0xFFFDE047), radius = 2.5.dp.toPx(), center = Offset(cx - 8.dp.toPx(), cy + 9.dp.toPx()))
        drawCircle(color = Color(0xFFFDE047), radius = 2.5.dp.toPx(), center = Offset(cx + 8.dp.toPx(), cy + 9.dp.toPx()))
    }
}

@Composable
private fun ArtworkHospitalHeartbeat(pulse: Float) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Icon(
            imageVector = Icons.Default.LocalHospital,
            contentDescription = null,
            tint = Color(0xFFEF4444),
            modifier = Modifier
                .size(32.dp)
                .graphicsLayer {
                    val s = 0.92f + 0.14f * pulse
                    scaleX = s
                    scaleY = s
                }
        )
    }
}

@Composable
private fun ArtworkDigitalMeter(pulse: Float) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.54f
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(Color(0xFFE2E8F0), Color(0xFFCBD5E1))),
            topLeft = Offset(cx - 17.dp.toPx(), cy - 18.dp.toPx()),
            size = Size(34.dp.toPx(), 36.dp.toPx()),
            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
        )
        drawRoundRect(
            color = Color(0xFF0F172A),
            topLeft = Offset(cx - 12.dp.toPx(), cy - 12.dp.toPx()),
            size = Size(24.dp.toPx(), 13.dp.toPx()),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        )
        drawLine(
            color = Color(0xFF4ADE80),
            start = Offset(cx - 8.dp.toPx(), cy - 5.5.dp.toPx()),
            end = Offset(cx - 8.dp.toPx() + 16.dp.toPx() * pulse, cy - 5.5.dp.toPx()),
            strokeWidth = 3.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun ArtworkFloatingBadgeIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    softBg: Color,
    pulse: Float
) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Brush.radialGradient(listOf(softBg, softBg.copy(alpha = 0.35f))))
                .graphicsLayer {
                    translationY = -2.5f * pulse
                    val s = 0.96f + 0.06f * pulse
                    scaleX = s
                    scaleY = s
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
private fun ArtworkOriginalBrandEmblem(
    brandName: String,
    categoryHint: String,
    pulse: Float
) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        OriginalBrandImageBadge(
            name = brandName,
            categoryHint = categoryHint,
            size = 44.dp,
            shape = CircleShape,
            showBorder = true,
            modifier = Modifier.graphicsLayer {
                translationY = -2.0f * pulse
                val s = 0.96f + 0.05f * pulse
                scaleX = s
                scaleY = s
            }
        )
    }
}
