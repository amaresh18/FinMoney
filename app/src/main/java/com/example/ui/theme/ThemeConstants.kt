package com.example.ui.theme

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Centralized theme constants and single-source design system properties
 * harmonized with FinMoney's Light Premium Fintech (Pearl White + Midnight Navy + Emerald) identity.
 */
object ThemeConstants {

    object Colors {
        // Brand Primary & Accent
        val IndBlue = com.example.ui.theme.IndBlue
        val IndBlueDark = com.example.ui.theme.IndBlueDark
        val IndBlueLight = com.example.ui.theme.IndBlueLight
        val IndNavyHeader = com.example.ui.theme.IndNavyHeader

        // Semantic Accents
        val IndGreen = com.example.ui.theme.IndGreen
        val IndGreenDark = com.example.ui.theme.IndGreenDark
        val IndGreenLight = com.example.ui.theme.IndGreenLight

        val IndRed = com.example.ui.theme.IndRed
        val IndRedDark = com.example.ui.theme.IndRedDark
        val IndRedLight = com.example.ui.theme.IndRedLight

        val IndAmber = com.example.ui.theme.IndAmber
        val IndAmberLight = com.example.ui.theme.IndAmberLight

        val IndCyan = com.example.ui.theme.IndCyan
        val IndCyanDark = com.example.ui.theme.IndCyanDark
        val IndCyanLight = com.example.ui.theme.IndCyanLight

        val IndPurple = com.example.ui.theme.IndPurple
        val IndPurpleLight = com.example.ui.theme.IndPurpleLight

        // Surfaces & Backgrounds
        val Background = com.example.ui.theme.IndBackground
        val Surface = com.example.ui.theme.IndSurface
        val CardSecondary = com.example.ui.theme.IndCardSecondary
        val CardHighlight = com.example.ui.theme.IndCardHighlight

        // Borders
        val Border = com.example.ui.theme.IndBorder
        val BorderSubtle = com.example.ui.theme.IndBorderSubtle

        // Typography Colors
        val TextPrimary = com.example.ui.theme.IndTextPrimary
        val TextSecondary = com.example.ui.theme.IndTextSecondary
        val TextMuted = com.example.ui.theme.IndTextMuted

        // Dark Mode / Specialized
        val DarkBg = com.example.ui.theme.FinAuthDarkBg
        val DarkCard = com.example.ui.theme.FinAuthCardBg
        val DarkBorder = com.example.ui.theme.FinAuthCardBorder
    }

    object Dimensions {
        val SpaceExtraSmall: Dp = 4.dp
        val SpaceSmall: Dp = 8.dp
        val SpaceMedium: Dp = 12.dp
        val SpaceLarge: Dp = 16.dp
        val SpaceExtraLarge: Dp = 24.dp
        val SpaceHuge: Dp = 32.dp

        val ScreenPaddingHorizontal: Dp = 16.dp
        val ScreenPaddingVertical: Dp = 16.dp
        val CardPadding: Dp = 16.dp
        val DialogPadding: Dp = 20.dp

        // Corner Radii
        val RadiusSmall: Dp = 10.dp
        val RadiusMedium: Dp = 14.dp
        val RadiusLarge: Dp = 18.dp
        val RadiusDialog: Dp = 24.dp
        val RadiusPill: Dp = 28.dp

        // Icon Sizes
        val IconSmall: Dp = 16.dp
        val IconMedium: Dp = 24.dp
        val IconLarge: Dp = 32.dp
        val IconHuge: Dp = 48.dp

        // Minimum Touch Target
        val MinTouchTarget: Dp = 48.dp
    }

    object Typography {
        val DisplayLarge = TextStyle(
            fontFamily = PlusJakartaSansFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 32.sp,
            lineHeight = 38.sp,
            letterSpacing = (-0.5).sp,
            fontFeatureSettings = "tnum",
            color = Colors.TextPrimary
        )
        val DisplayMedium = TextStyle(
            fontFamily = PlusJakartaSansFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 24.sp,
            lineHeight = 30.sp,
            letterSpacing = (-0.3).sp,
            fontFeatureSettings = "tnum",
            color = Colors.TextPrimary
        )
        val TitleLarge = TextStyle(
            fontFamily = PlusJakartaSansFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            lineHeight = 24.sp,
            letterSpacing = (-0.2).sp,
            fontFeatureSettings = "tnum",
            color = Colors.TextPrimary
        )
        val TitleMedium = TextStyle(
            fontFamily = PlusJakartaSansFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.5.sp,
            lineHeight = 22.sp,
            letterSpacing = (-0.1).sp,
            fontFeatureSettings = "tnum",
            color = Colors.TextPrimary
        )
        val TitleSmall = TextStyle(
            fontFamily = PlusJakartaSansFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.5.sp,
            lineHeight = 20.sp,
            fontFeatureSettings = "tnum",
            color = Colors.TextPrimary
        )
        val BodyLarge = TextStyle(
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            fontFeatureSettings = "tnum",
            color = Colors.TextPrimary
        )
        val BodyMedium = TextStyle(
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 13.5.sp,
            lineHeight = 20.sp,
            fontFeatureSettings = "tnum",
            color = Colors.TextSecondary
        )
        val BodySmall = TextStyle(
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontFeatureSettings = "tnum",
            color = Colors.TextMuted
        )
        val LabelBold = TextStyle(
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 13.5.sp,
            lineHeight = 18.sp,
            fontFeatureSettings = "tnum"
        )
        val LabelMedium = TextStyle(
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontFeatureSettings = "tnum"
        )
        val LabelSmall = TextStyle(
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 10.5.sp,
            lineHeight = 14.sp,
            fontFeatureSettings = "tnum"
        )
    }

    object Spacers {
        @Composable fun ExtraSmall() = Spacer(modifier = Modifier.height(Dimensions.SpaceExtraSmall))
        @Composable fun Small() = Spacer(modifier = Modifier.height(Dimensions.SpaceSmall))
        @Composable fun Medium() = Spacer(modifier = Modifier.height(Dimensions.SpaceMedium))
        @Composable fun Large() = Spacer(modifier = Modifier.height(Dimensions.SpaceLarge))
        @Composable fun ExtraLarge() = Spacer(modifier = Modifier.height(Dimensions.SpaceExtraLarge))
        @Composable fun Huge() = Spacer(modifier = Modifier.height(Dimensions.SpaceHuge))

        @Composable fun HorizontalExtraSmall() = Spacer(modifier = Modifier.width(Dimensions.SpaceExtraSmall))
        @Composable fun HorizontalSmall() = Spacer(modifier = Modifier.width(Dimensions.SpaceSmall))
        @Composable fun HorizontalMedium() = Spacer(modifier = Modifier.width(Dimensions.SpaceMedium))
        @Composable fun HorizontalLarge() = Spacer(modifier = Modifier.width(Dimensions.SpaceLarge))
        @Composable fun HorizontalExtraLarge() = Spacer(modifier = Modifier.width(Dimensions.SpaceExtraLarge))
    }
}
