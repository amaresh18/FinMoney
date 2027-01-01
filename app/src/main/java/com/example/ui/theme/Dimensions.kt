package com.example.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class Dimensions(
    val extraSmall: Dp = 4.dp,
    val small: Dp = 8.dp,
    val medium: Dp = 12.dp,
    val large: Dp = 16.dp,
    val extraLarge: Dp = 24.dp,
    val huge: Dp = 32.dp,
    
    // Semantic paddings
    val paddingExtraSmall: Dp = 4.dp,
    val paddingSmall: Dp = 8.dp,
    val paddingMedium: Dp = 12.dp,
    val paddingLarge: Dp = 16.dp,
    val paddingExtraLarge: Dp = 24.dp,
    val screenHorizontal: Dp = 16.dp,
    val screenVertical: Dp = 16.dp,
    val cardPadding: Dp = 16.dp,
    val cardCornerRadius: Dp = 16.dp,
    val cardRadius: Dp = 18.dp,
    val buttonRadius: Dp = 28.dp,
    val chipCornerRadius: Dp = 12.dp,
    val chipRadius: Dp = 12.dp,
    
    // Icon sizes
    val iconSmall: Dp = 16.dp,
    val iconMedium: Dp = 24.dp,
    val iconLarge: Dp = 32.dp,
    val iconExtraLarge: Dp = 48.dp,

    // Touch targets & Layout constraints
    val minTouchTarget: Dp = 48.dp,
    val containerMaxWidth: Dp = 600.dp,

    // Strokes & Elevation
    val strokeThin: Dp = 1.dp,
    val strokeThick: Dp = 2.dp,
    val elevationLow: Dp = 2.dp,
    val elevationMedium: Dp = 4.dp,
    val elevationHigh: Dp = 8.dp,
    val dialogRadius: Dp = 20.dp
)

val LocalDimensions = staticCompositionLocalOf { Dimensions() }

/**
 * Computes responsive layout dimensions from the available container width
 * so screens adapt seamlessly across narrow phones (<360dp), standard phones,
 * foldables, and tablets (>=600dp) without relying on static device configs.
 */
fun adaptiveDimensionsForWidth(maxWidth: Dp): Dimensions = when {
    maxWidth < 360.dp -> Dimensions(
        screenHorizontal = 12.dp,
        screenVertical = 12.dp,
        cardPadding = 12.dp,
        paddingLarge = 12.dp,
        paddingMedium = 10.dp,
        containerMaxWidth = 600.dp
    )
    maxWidth >= 600.dp -> Dimensions(
        screenHorizontal = 24.dp,
        screenVertical = 18.dp,
        cardPadding = 18.dp,
        paddingLarge = 18.dp,
        containerMaxWidth = 840.dp
    )
    else -> Dimensions()
}

