package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = IndBlue,
    onPrimary = Color.White,
    primaryContainer = IndBlueDark,
    onPrimaryContainer = Color.White,
    secondary = IndGreen,
    onSecondary = Color.White,
    secondaryContainer = IndGreenDark,
    onSecondaryContainer = Color.White,
    background = FinAuthDarkBg,
    onBackground = FinAuthTextPrimary,
    surface = FinAuthCardBg,
    onSurface = FinAuthTextPrimary,
    surfaceVariant = Color(0xFF182B4D),
    onSurfaceVariant = FinAuthTextSecondary,
    outline = FinAuthCardBorder,
    error = IndRed,
    onError = Color.White
)

private val LightColorScheme = lightColorScheme(
    primary = IndBlue,
    onPrimary = Color.White,
    primaryContainer = IndBlueLight,
    onPrimaryContainer = IndNavyHeader,
    secondary = IndGreen,
    onSecondary = Color.White,
    secondaryContainer = IndGreenLight,
    onSecondaryContainer = IndGreenDark,
    tertiary = IndAmber,
    onTertiary = Color.White,
    tertiaryContainer = IndAmberLight,
    onTertiaryContainer = Color(0xFF92400E),
    background = IndBackground,
    onBackground = IndTextPrimary,
    surface = IndSurface,
    onSurface = IndTextPrimary,
    surfaceVariant = IndCardSecondary,
    onSurfaceVariant = IndTextSecondary,
    outline = IndBorder,
    outlineVariant = IndBorderSubtle,
    error = IndRed,
    onError = Color.White,
    errorContainer = IndRedLight,
    onErrorContainer = IndRedDark
)

val FinMoneyShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun FinMoneyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    AppTheme {
        MaterialTheme(
            colorScheme = LightColorScheme,
            typography = Typography,
            shapes = FinMoneyShapes,
            content = content
        )
    }
}

@Composable
fun FinAuthTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        typography = Typography,
        shapes = FinMoneyShapes,
        content = content
    )
}
