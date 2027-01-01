package com.example.ui.screens.merchant247

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.IndNavyHeader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Animated Airtel-inspired colorful hero artwork for every bill & recharge category,
 * showcasing original Indian brand logos alongside live motion graphics so users
 * immediately recognize supported operators, boards, banks, and providers.
 */
@Composable
fun BillCategoryAnimatedArtwork(
    iconType: BillTileIconType,
    phase: Float,
    pulse: Float,
    modifier: Modifier = Modifier
) {
    when (iconType) {
        BillTileIconType.MOBILE_RECHARGE -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "JIO • AIRTEL • VI",
            captionColor = Color(0xFF059669),
            modifier = modifier
        ) { ArtworkMobileRechargeScene(pulse) }

        BillTileIconType.DTH -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "TATA PLAY • DISH",
            captionColor = Color(0xFF1D4ED8),
            modifier = modifier
        ) { ArtworkDthSetTopScene(pulse) }

        BillTileIconType.FASTAG -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "NHAI • BANKS",
            captionColor = Color(0xFF0F2C59),
            modifier = modifier
        ) { ArtworkFastagTollScene(pulse) }

        BillTileIconType.CIBIL_SCORE -> ArtworkCibilGauge(phase, pulse, modifier)

        BillTileIconType.ELECTRICITY -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "ALL BOARDS",
            captionColor = Color(0xFFB45309),
            modifier = modifier
        ) { ArtworkElectricityBulbScene(pulse) }

        BillTileIconType.LPG_GAS -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "INDANE • HP • BPCL",
            captionColor = Color(0xFFB91C1C),
            modifier = modifier
        ) { ArtworkLpgCylinderScene(pulse) }

        BillTileIconType.CREDIT_CARD -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "ALL BANKS • 0 FEE",
            captionColor = Color(0xFF059669),
            modifier = modifier
        ) { ArtworkCreditCardScene(pulse) }

        BillTileIconType.MOBILE_POSTPAID -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "POSTPAID BILLS",
            captionColor = Color(0xFF6D28D9),
            modifier = modifier
        ) { ArtworkPostpaidScene(pulse) }

        BillTileIconType.INSURANCE -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "LIC • HEALTH • LIFE",
            captionColor = Color(0xFF047857),
            modifier = modifier
        ) { ArtworkInsuranceShieldScene(pulse) }

        BillTileIconType.BROADBAND -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "JIO • AIRTEL • ACT",
            captionColor = Color(0xFF0284C7),
            modifier = modifier
        ) { ArtworkBroadbandWifiScene(pulse) }

        BillTileIconType.PIPED_GAS -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "IGL • MGL • GUJ GAS",
            captionColor = Color(0xFF0F766E),
            modifier = modifier
        ) { ArtworkPipedGasScene(pulse) }

        BillTileIconType.WATER -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "METRO BOARDS",
            captionColor = Color(0xFF0284C7),
            modifier = modifier
        ) { ArtworkWaterDropScene(pulse) }

        BillTileIconType.LOAN_REPAYMENT -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "BAJAJ • HDFC • NBFC",
            captionColor = Color(0xFF1D4ED8),
            modifier = modifier
        ) { ArtworkLoanEmiCalendarScene(pulse) }

        BillTileIconType.LANDLINE -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "BSNL • AIRTEL • JIO",
            captionColor = IndNavyHeader,
            modifier = modifier
        ) { ArtworkLandlineScene(pulse) }

        BillTileIconType.SUBSCRIPTIONS -> ArtworkOttBundle(phase, pulse, modifier)

        BillTileIconType.CABLE_TV -> ArtworkWithBrandShowcase(
            iconType = iconType,
            phase = phase,
            pulse = pulse,
            caption = "HATHWAY • D2H",
            captionColor = Color(0xFF6D28D9),
            modifier = modifier
        ) { ArtworkCableTvScene(pulse) }

        else -> BillCategoryExtendedArtwork(iconType, phase, pulse, modifier)
    }
}

/**
 * Alternates smoothly between an authentic cluster of original provider brand logos
 * and the category's vibrant animated scene.
 */
@Composable
internal fun ArtworkWithBrandShowcase(
    iconType: BillTileIconType,
    phase: Float,
    pulse: Float,
    caption: String,
    captionColor: Color,
    modifier: Modifier = Modifier,
    sceneContent: @Composable () -> Unit
) {
    val brands = categoryOriginalBrandDrawables(iconType)
    DualFrameMorphStage(
        phase = phase,
        showOfferFrame = phase > 0.48f,
        modifier = modifier,
        offerContent = {
            OriginalCategoryBrandCluster(
                brandDrawables = brands,
                pulse = pulse,
                caption = caption,
                captionColor = captionColor
            )
        },
        sceneContent = sceneContent
    )
}

@Composable
internal fun OriginalCategoryBrandCluster(
    @DrawableRes brandDrawables: List<Int>,
    pulse: Float,
    caption: String,
    captionColor: Color,
    modifier: Modifier = Modifier
) {
    val displayBrands = brandDrawables.take(4)
    val spotlightIdx = ((pulse * displayBrands.size).toInt()).coerceIn(0, (displayBrands.size - 1).coerceAtLeast(0))

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(bottom = 3.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy((-6).dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                displayBrands.forEachIndexed { idx, resId ->
                    val isSpot = idx == spotlightIdx
                    val scale = if (isSpot) 1.0f + 0.12f * pulse else 0.94f
                    val yLift = if (isSpot) -2.dp else 0.dp
                    Surface(
                        shape = CircleShape,
                        color = Color.White,
                        shadowElevation = if (isSpot) 3.dp else 1.5.dp,
                        border = BorderStroke(1.dp, if (isSpot) captionColor.copy(alpha = 0.45f) else Color(0xFFE2E8F0)),
                        modifier = Modifier
                            .size(26.dp)
                            .offset(y = yLift)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Image(
                                painter = painterResource(resId),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .size(19.dp)
                                    .padding(1.dp)
                            )
                        }
                    }
                }
            }
        }
        Text(
            text = caption,
            color = captionColor,
            fontSize = 7.5.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            letterSpacing = 0.2.sp
        )
    }
}

@Composable
internal fun DualFrameMorphStage(
    phase: Float,
    showOfferFrame: Boolean = phase > 0.50f,
    offerContent: @Composable () -> Unit,
    sceneContent: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    val frameAlpha = if (showOfferFrame) {
        val local = ((phase - 0.48f) / 0.12f).coerceIn(0f, 1f)
        val tail = ((1f - phase) / 0.08f).coerceIn(0f, 1f)
        minOf(local, tail)
    } else {
        val head = (phase / 0.08f).coerceIn(0f, 1f)
        val preSwitch = ((0.48f - phase) / 0.10f).coerceIn(0f, 1f)
        minOf(head, preSwitch)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = frameAlpha.coerceIn(0.18f, 1f)
                val s = 0.92f + 0.08f * frameAlpha
                scaleX = s
                scaleY = s
            },
        contentAlignment = Alignment.Center
    ) {
        if (showOfferFrame) offerContent() else sceneContent()
    }
}

@Composable
private fun ArtworkMobileRechargeScene(pulse: Float) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.56f
        for (i in 1..2) {
            val expand = (pulse + i * 0.45f) % 1f
            drawCircle(
                color = Color(0xFFEF4444).copy(alpha = (1f - expand) * 0.35f),
                radius = size.minDimension * (0.24f + expand * 0.24f),
                center = Offset(cx, cy),
                style = Stroke(width = 2.dp.toPx())
            )
        }
        val w = size.width * 0.34f
        val h = size.height * 0.72f
        drawRoundRect(
            brush = Brush.linearGradient(listOf(Color(0xFF1E293B), Color(0xFF0F172A))),
            topLeft = Offset(cx - w / 2f, cy - h / 2f),
            size = Size(w, h),
            cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx())
        )
        drawRoundRect(
            brush = Brush.linearGradient(listOf(Color(0xFF38BDF8), Color(0xFF6366F1))),
            topLeft = Offset(cx - w * 0.38f, cy - h * 0.38f),
            size = Size(w * 0.76f, h * 0.72f),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
        )
        for (b in 0..2) {
            val active = ((pulse * 3f).toInt() % 3) >= b
            val barH = (b + 1) * h * 0.08f
            drawRoundRect(
                color = if (active) Color(0xFF4ADE80) else Color.White.copy(alpha = 0.4f),
                topLeft = Offset(cx - w * 0.22f + b * w * 0.16f, cy + h * 0.12f - barH),
                size = Size(w * 0.1f, barH),
                cornerRadius = CornerRadius(2f, 2f)
            )
        }
    }
}

@Composable
private fun ArtworkElectricityBulbScene(pulse: Float) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.44f
        drawCircle(
            brush = Brush.radialGradient(
                listOf(
                    Color(0xFFFDE047).copy(alpha = 0.55f + 0.3f * pulse),
                    Color(0xFFFDE047).copy(alpha = 0f)
                ),
                center = Offset(cx, cy),
                radius = size.minDimension * 0.5f
            ),
            radius = size.minDimension * 0.5f,
            center = Offset(cx, cy)
        )
        for (i in 0 until 6) {
            val angle = (i * 60f - 15f) * (PI / 180f)
            val rStart = size.minDimension * 0.27f
            val rEnd = size.minDimension * (0.35f + 0.05f * pulse)
            drawLine(
                color = Color(0xFFF59E0B),
                start = Offset(cx + cos(angle).toFloat() * rStart, cy + sin(angle).toFloat() * rStart),
                end = Offset(cx + cos(angle).toFloat() * rEnd, cy + sin(angle).toFloat() * rEnd),
                strokeWidth = 2.2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFFFEF9C3), Color(0xFFFACC15), Color(0xFFEAB308)),
                center = Offset(cx - 4.dp.toPx(), cy - 4.dp.toPx())
            ),
            radius = size.minDimension * 0.22f,
            center = Offset(cx, cy)
        )
        drawRoundRect(
            brush = Brush.linearGradient(listOf(Color(0xFF94A3B8), Color(0xFF475569))),
            topLeft = Offset(cx - size.minDimension * 0.11f, cy + size.minDimension * 0.19f),
            size = Size(size.minDimension * 0.22f, size.minDimension * 0.14f),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        )
    }
}

@Composable
private fun ArtworkCreditCardScene(pulse: Float) {
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { rotationZ = -6f + 6f * pulse }
    ) {
        val cardW = size.width * 0.72f
        val cardH = size.height * 0.56f
        val left = (size.width - cardW) / 2f
        val top = (size.height - cardH) / 2f
        drawRoundRect(
            color = Color(0xFF818CF8),
            topLeft = Offset(left + 4.dp.toPx(), top - 4.dp.toPx()),
            size = Size(cardW, cardH),
            cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx())
        )
        drawRoundRect(
            brush = Brush.linearGradient(
                listOf(Color(0xFF1E3A8A), Color(0xFF2563EB), Color(0xFF4F46E5))
            ),
            topLeft = Offset(left, top),
            size = Size(cardW, cardH),
            cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx())
        )
        val shimmerX = left + cardW * pulse
        drawLine(
            color = Color.White.copy(alpha = 0.24f),
            start = Offset(shimmerX - 10.dp.toPx(), top),
            end = Offset(shimmerX + 6.dp.toPx(), top + cardH),
            strokeWidth = 6.dp.toPx()
        )
        drawRoundRect(
            brush = Brush.linearGradient(listOf(Color(0xFFFDE047), Color(0xFFF59E0B))),
            topLeft = Offset(left + 8.dp.toPx(), top + cardH * 0.34f),
            size = Size(12.dp.toPx(), 9.dp.toPx()),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        )
        drawCircle(color = Color(0xFFEF4444), radius = 4.5.dp.toPx(), center = Offset(left + cardW - 14.dp.toPx(), top + cardH * 0.72f))
        drawCircle(color = Color(0xFFF59E0B).copy(alpha = 0.9f), radius = 4.5.dp.toPx(), center = Offset(left + cardW - 9.dp.toPx(), top + cardH * 0.72f))
    }
}

@Composable
private fun ArtworkDthSetTopScene(pulse: Float) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = size.width * 0.5f
        val baseY = size.height * 0.74f
        for (i in 0..2) {
            val arcAlpha = ((pulse + i * 0.33f) % 1f)
            val radius = size.minDimension * (0.22f + i * 0.13f)
            drawArc(
                color = Color(0xFF3B82F6).copy(alpha = 0.9f - arcAlpha * 0.55f),
                startAngle = -140f,
                sweepAngle = 100f,
                useCenter = false,
                topLeft = Offset(cx - radius, baseY - size.height * 0.26f - radius),
                size = Size(radius * 2f, radius * 2f),
                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
            )
        }
        val boxW = size.width * 0.68f
        val boxH = size.height * 0.24f
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(Color(0xFF334155), Color(0xFF0F172A))),
            topLeft = Offset(cx - boxW / 2f, baseY - boxH),
            size = Size(boxW, boxH),
            cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
        )
        drawCircle(
            color = if (pulse > 0.5f) Color(0xFF22C55E) else Color(0xFF38BDF8),
            radius = 2.4.dp.toPx(),
            center = Offset(cx - boxW * 0.34f, baseY - boxH * 0.48f)
        )
        drawRoundRect(
            brush = Brush.linearGradient(listOf(Color(0xFFF8FAFC), Color(0xFFCBD5E1))),
            topLeft = Offset(cx - 2.dp.toPx(), baseY - boxH * 1.95f),
            size = Size(13.dp.toPx(), boxH * 1.55f),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
        )
        drawCircle(color = Color(0xFFEF4444), radius = 2.dp.toPx(), center = Offset(cx + 4.5.dp.toPx(), baseY - boxH * 1.65f))
    }
}

@Composable
private fun ArtworkFastagTollScene(pulse: Float) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val roadY = size.height * 0.78f
        drawRoundRect(
            color = Color(0xFF334155),
            topLeft = Offset(size.width * 0.08f, roadY),
            size = Size(size.width * 0.84f, 6.dp.toPx()),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        )
        val postX = size.width * 0.78f
        drawRoundRect(
            color = Color(0xFFFF6B00),
            topLeft = Offset(postX, roadY - 26.dp.toPx()),
            size = Size(6.dp.toPx(), 26.dp.toPx()),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        )
        val armLift = 14.dp.toPx() * pulse
        drawLine(
            color = Color(0xFFEF4444),
            start = Offset(postX + 2.dp.toPx(), roadY - 20.dp.toPx()),
            end = Offset(postX - 24.dp.toPx(), roadY - 20.dp.toPx() - armLift),
            strokeWidth = 3.dp.toPx(),
            cap = StrokeCap.Round
        )
        val carX = size.width * (0.18f + 0.22f * pulse)
        val carW = 28.dp.toPx()
        val carH = 14.dp.toPx()
        drawRoundRect(
            brush = Brush.linearGradient(listOf(Color(0xFF10B981), Color(0xFF059669))),
            topLeft = Offset(carX, roadY - carH - 2.dp.toPx()),
            size = Size(carW, carH),
            cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
        )
        drawRoundRect(
            color = Color(0xFFBAE6FD),
            topLeft = Offset(carX + 5.dp.toPx(), roadY - carH - 8.dp.toPx()),
            size = Size(carW * 0.6f, 7.dp.toPx()),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        )
        drawCircle(color = Color(0xFF0F172A), radius = 3.5.dp.toPx(), center = Offset(carX + 6.dp.toPx(), roadY - 1.dp.toPx()))
        drawCircle(color = Color(0xFF0F172A), radius = 3.5.dp.toPx(), center = Offset(carX + carW - 6.dp.toPx(), roadY - 1.dp.toPx()))
    }
}

@Composable
private fun ArtworkCibilGauge(phase: Float, pulse: Float, modifier: Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val diameter = size.minDimension * 0.86f
        val left = (size.width - diameter) / 2f
        val top = size.height * 0.24f
        val stroke = 9.dp.toPx()
        val arcSize = Size(diameter, diameter)
        val arcOffset = Offset(left, top)
        val segments = listOf(
            Color(0xFFEF4444) to -180f,
            Color(0xFFF97316) to -135f,
            Color(0xFFFACC15) to -90f,
            Color(0xFF22C55E) to -45f
        )
        segments.forEach { (col, start) ->
            drawArc(
                color = col,
                startAngle = start,
                sweepAngle = 41f,
                useCenter = false,
                topLeft = arcOffset,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Butt)
            )
        }
        val center = Offset(left + diameter / 2f, top + diameter / 2f)
        val angleDeg = -135f + 105f * pulse
        val rad = angleDeg * (PI / 180f)
        val needleLen = diameter * 0.36f
        drawLine(
            color = Color(0xFFB45309),
            start = center,
            end = Offset(center.x + cos(rad).toFloat() * needleLen, center.y + sin(rad).toFloat() * needleLen),
            strokeWidth = 3.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawCircle(color = Color(0xFFD97706), radius = 5.dp.toPx(), center = center)
    }
}

@Composable
private fun ArtworkOttBundle(phase: Float, pulse: Float, modifier: Modifier) {
    DualFrameMorphStage(
        phase = phase,
        showOfferFrame = phase > 0.48f,
        modifier = modifier,
        offerContent = {
            OriginalCategoryBrandCluster(
                brandDrawables = categoryOriginalBrandDrawables(BillTileIconType.SUBSCRIPTIONS),
                pulse = pulse,
                caption = "20+ OTT APPS",
                captionColor = Color(0xFFDC2626)
            )
        },
        sceneContent = {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Row(
                    modifier = Modifier.graphicsLayer { translationY = -2.5f * pulse },
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OttOriginalIcon(R.drawable.brand_netflix, "Netflix")
                    OttOriginalIcon(R.drawable.brand_prime_video, "Prime Video")
                    OttOriginalIcon(R.drawable.brand_hotstar, "JioHotstar")
                }
                Text(
                    text = "STREAM & RENEW",
                    color = IndNavyHeader,
                    fontSize = 7.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    )
}

@Composable
private fun OttOriginalIcon(@DrawableRes resId: Int, contentDescription: String) {
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = Color.White,
        shadowElevation = 2.dp,
        border = BorderStroke(0.8.dp, Color(0xFFE2E8F0))
    ) {
        Image(
            painter = painterResource(resId),
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(24.dp)
                .padding(2.dp)
        )
    }
}

@Composable
private fun ArtworkBroadbandWifiScene(pulse: Float) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = size.width * 0.5f
        val bottomY = size.height * 0.78f
        for (i in 1..3) {
            val active = ((pulse * 3.5f) >= i - 0.3f)
            val r = i * 9.dp.toPx()
            drawArc(
                color = if (active) Color(0xFF0EA5E9) else Color(0xFFCBD5E1),
                startAngle = -135f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(cx - r, bottomY - 14.dp.toPx() - r),
                size = Size(r * 2f, r * 2f),
                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
            )
        }
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(Color(0xFFE2E8F0), Color(0xFF94A3B8))),
            topLeft = Offset(cx - 22.dp.toPx(), bottomY - 10.dp.toPx()),
            size = Size(44.dp.toPx(), 11.dp.toPx()),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
        )
        drawCircle(color = Color(0xFF22C55E), radius = 2.dp.toPx(), center = Offset(cx - 10.dp.toPx(), bottomY - 4.5.dp.toPx()))
        drawCircle(color = Color(0xFF0EA5E9), radius = 2.dp.toPx(), center = Offset(cx, bottomY - 4.5.dp.toPx()))
    }
}

@Composable
private fun ArtworkLpgCylinderScene(pulse: Float) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.58f
        val cylW = 28.dp.toPx()
        val cylH = 34.dp.toPx()
        drawArc(
            color = Color(0xFF991B1B),
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(cx - 9.dp.toPx(), cy - cylH / 2f - 7.dp.toPx()),
            size = Size(18.dp.toPx(), 14.dp.toPx()),
            style = Stroke(width = 3.dp.toPx())
        )
        drawRoundRect(
            brush = Brush.horizontalGradient(listOf(Color(0xFFEF4444), Color(0xFFDC2626), Color(0xFF991B1B))),
            topLeft = Offset(cx - cylW / 2f, cy - cylH / 2f),
            size = Size(cylW, cylH),
            cornerRadius = CornerRadius(9.dp.toPx(), 9.dp.toPx())
        )
        val flameScale = 0.85f + 0.25f * pulse
        val flamePath = Path().apply {
            moveTo(cx, cy - 8.dp.toPx() * flameScale)
            cubicTo(cx + 8.dp.toPx(), cy, cx + 6.dp.toPx(), cy + 8.dp.toPx(), cx, cy + 8.dp.toPx())
            cubicTo(cx - 6.dp.toPx(), cy + 8.dp.toPx(), cx - 8.dp.toPx(), cy, cx, cy - 8.dp.toPx())
            close()
        }
        drawPath(flamePath, brush = Brush.verticalGradient(listOf(Color(0xFFFEF08A), Color(0xFF38BDF8))))
    }
}

@Composable
private fun ArtworkPipedGasScene(pulse: Float) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.6f
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(Color(0xFFFACC15), Color(0xFFCA8A04))),
            topLeft = Offset(size.width * 0.14f, cy),
            size = Size(size.width * 0.72f, 10.dp.toPx()),
            cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
        )
        drawCircle(color = Color(0xFFDC2626), radius = 8.dp.toPx(), center = Offset(cx, cy - 9.dp.toPx()), style = Stroke(width = 2.5.dp.toPx()))
        val h = 12.dp.toPx() * (0.85f + 0.25f * pulse)
        drawOval(
            brush = Brush.verticalGradient(listOf(Color(0xFF38BDF8), Color(0xFF0284C7))),
            topLeft = Offset(cx - 5.dp.toPx(), cy - 18.dp.toPx() - h),
            size = Size(10.dp.toPx(), h)
        )
    }
}

@Composable
private fun ArtworkWaterDropScene(pulse: Float) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = size.width * 0.5f
        val rippleY = size.height * 0.78f
        drawOval(
            color = Color(0xFF0EA5E9).copy(alpha = (1f - pulse) * 0.65f),
            topLeft = Offset(cx - (12 + 12 * pulse).dp.toPx(), rippleY - 3.dp.toPx()),
            size = Size((24 + 24 * pulse).dp.toPx(), 7.dp.toPx()),
            style = Stroke(width = 1.6.dp.toPx())
        )
        val dropY = size.height * (0.45f + 0.06f * pulse)
        val drop = Path().apply {
            moveTo(cx, dropY - 17.dp.toPx())
            cubicTo(cx + 14.dp.toPx(), dropY, cx + 12.dp.toPx(), dropY + 14.dp.toPx(), cx, dropY + 14.dp.toPx())
            cubicTo(cx - 12.dp.toPx(), dropY + 14.dp.toPx(), cx - 14.dp.toPx(), dropY, cx, dropY - 17.dp.toPx())
            close()
        }
        drawPath(drop, brush = Brush.linearGradient(listOf(Color(0xFF7DD3FC), Color(0xFF0284C7))))
        drawCircle(color = Color.White.copy(alpha = 0.65f), radius = 2.5.dp.toPx(), center = Offset(cx - 3.5.dp.toPx(), dropY + 4.dp.toPx()))
    }
}

@Composable
private fun ArtworkLoanEmiCalendarScene(pulse: Float) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.54f
        val calW = 38.dp.toPx()
        val calH = 38.dp.toPx()
        val left = cx - calW / 2f
        val top = cy - calH / 2f
        drawRoundRect(
            color = Color(0xFFF1F5F9),
            topLeft = Offset(left, top),
            size = Size(calW, calH),
            cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx())
        )
        drawRoundRect(
            color = Color(0xFF334155),
            topLeft = Offset(left, top),
            size = Size(calW, 11.dp.toPx()),
            cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx())
        )
        drawRoundRect(color = Color(0xFFF59E0B), topLeft = Offset(left + 8.dp.toPx(), top - 3.dp.toPx()), size = Size(4.dp.toPx(), 7.dp.toPx()), cornerRadius = CornerRadius(2f, 2f))
        drawRoundRect(color = Color(0xFFF59E0B), topLeft = Offset(left + calW - 12.dp.toPx(), top - 3.dp.toPx()), size = Size(4.dp.toPx(), 7.dp.toPx()), cornerRadius = CornerRadius(2f, 2f))
        for (r in 0..1) {
            for (c in 0..2) {
                val isHighlight = r == 1 && c == 1
                drawRoundRect(
                    color = if (isHighlight) Color(0xFFEF4444).copy(alpha = 0.7f + 0.3f * pulse) else Color(0xFFCBD5E1),
                    topLeft = Offset(left + 6.dp.toPx() + c * 9.5.dp.toPx(), top + 16.dp.toPx() + r * 9.dp.toPx()),
                    size = Size(6.5.dp.toPx(), 6.dp.toPx()),
                    cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
                )
            }
        }
        drawCircle(
            color = Color(0xFFF59E0B).copy(alpha = 0.9f),
            radius = 5.5.dp.toPx(),
            center = Offset(left + calW - 3.dp.toPx(), top + calH - 3.dp.toPx())
        )
    }
}

@Composable
private fun ArtworkPostpaidScene(pulse: Float) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.54f
        drawRoundRect(
            brush = Brush.linearGradient(listOf(Color(0xFF7C3AED), Color(0xFF4F46E5))),
            topLeft = Offset(cx - 14.dp.toPx(), cy - 20.dp.toPx()),
            size = Size(28.dp.toPx(), 40.dp.toPx()),
            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.9f),
            radius = 7.dp.toPx(),
            center = Offset(cx, cy - 2.dp.toPx())
        )
        drawCircle(
            color = Color(0xFF10B981).copy(alpha = 0.6f + 0.4f * pulse),
            radius = 4.dp.toPx(),
            center = Offset(cx, cy - 2.dp.toPx())
        )
    }
}

@Composable
private fun ArtworkInsuranceShieldScene(pulse: Float) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                color = Color(0xFF10B981).copy(alpha = 0.22f * pulse),
                radius = size.minDimension * (0.34f + 0.14f * pulse),
                center = center
            )
        }
        Icon(
            imageVector = Icons.Default.Security,
            contentDescription = null,
            tint = Color(0xFF059669),
            modifier = Modifier
                .size(34.dp)
                .graphicsLayer {
                    val s = 0.95f + 0.08f * pulse
                    scaleX = s
                    scaleY = s
                }
        )
    }
}

@Composable
private fun ArtworkLandlineScene(pulse: Float) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.58f
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(Color(0xFF475569), Color(0xFF1E293B))),
            topLeft = Offset(cx - 18.dp.toPx(), cy - 6.dp.toPx()),
            size = Size(36.dp.toPx(), 18.dp.toPx()),
            cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
        )
        drawArc(
            color = Color(0xFF0284C7),
            startAngle = 195f - 8f * pulse,
            sweepAngle = 150f,
            useCenter = false,
            topLeft = Offset(cx - 20.dp.toPx(), cy - 18.dp.toPx()),
            size = Size(40.dp.toPx(), 20.dp.toPx()),
            style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun ArtworkCableTvScene(pulse: Float) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.50f
        val tvW = 44.dp.toPx()
        val tvH = 28.dp.toPx()
        val left = cx - tvW / 2f
        val top = cy - tvH / 2f
        drawRoundRect(
            color = Color(0xFF0F172A),
            topLeft = Offset(left, top),
            size = Size(tvW, tvH),
            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
        )
        drawRoundRect(
            brush = Brush.linearGradient(
                listOf(
                    Color(0xFFF59E0B),
                    if (pulse > 0.5f) Color(0xFFEC4899) else Color(0xFF6366F1),
                    Color(0xFF06B6D4)
                )
            ),
            topLeft = Offset(left + 3.dp.toPx(), top + 3.dp.toPx()),
            size = Size(tvW - 6.dp.toPx(), tvH - 6.dp.toPx()),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
        )
        drawRoundRect(
            color = Color(0xFF475569),
            topLeft = Offset(cx - 10.dp.toPx(), top + tvH + 2.dp.toPx()),
            size = Size(20.dp.toPx(), 3.dp.toPx()),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        )
    }
}
