package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val BbaicDarkColorScheme = darkColorScheme(
    primary = AmberGold,
    onPrimary = OledBlack,
    primaryContainer = AmberGoldDark,
    onPrimaryContainer = AmberGoldSoft,
    secondary = AmberGoldSoft,
    onSecondary = OledBlack,
    secondaryContainer = CharcoalElevated,
    onSecondaryContainer = OpticalWhite,
    tertiary = StatusSupported,
    onTertiary = OledBlack,
    background = OledBlack,
    onBackground = OpticalWhite,
    surface = CharcoalSurface,
    onSurface = OpticalWhite,
    surfaceVariant = CharcoalElevated,
    onSurfaceVariant = TechnicalSlate,
    surfaceContainerLowest = OledBlack,
    surfaceContainerLow = CharcoalSurface,
    surfaceContainer = CharcoalElevated,
    surfaceContainerHigh = CharcoalHighlight,
    surfaceContainerHighest = CharcoalHighlight,
    outline = HairlineBorder,
    outlineVariant = HairlineBorder,
    error = StatusAlert,
    onError = OledBlack
)

val BbaicShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun BbaicTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = BbaicDarkColorScheme,
        typography = BbaicTypography,
        shapes = BbaicShapes,
        content = content
    )
}
