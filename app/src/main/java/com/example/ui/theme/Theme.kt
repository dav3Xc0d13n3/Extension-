package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val NemoDarkColorScheme = darkColorScheme(
    primary = NeonCyan,
    onPrimary = DeepObsidian,
    primaryContainer = CyanContainer,
    onPrimaryContainer = NeonCyan,
    secondary = ElectricViolet,
    onSecondary = TextPrimary,
    secondaryContainer = VioletContainer,
    onSecondaryContainer = ElectricVioletSoft,
    tertiary = StatusSuccess,
    background = DeepObsidian,
    onBackground = TextPrimary,
    surface = CharcoalBase,
    onSurface = TextPrimary,
    surfaceVariant = CharcoalSurface,
    onSurfaceVariant = TextSecondary,
    surfaceContainer = CharcoalSurface,
    surfaceContainerHigh = CharcoalElevated,
    outline = CharcoalBorder,
    error = StatusError,
    onError = TextPrimary
)

private val NemoShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun NemoAiTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = NemoDarkColorScheme,
        typography = NemoTypography,
        shapes = NemoShapes,
        content = content
    )
}
