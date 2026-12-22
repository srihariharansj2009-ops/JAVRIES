package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val JavriesColorScheme = darkColorScheme(
    primary = EmeraldNeon,
    onPrimary = VoidBlack,
    primaryContainer = ForestElevated,
    onPrimaryContainer = EmeraldMint,
    secondary = EmeraldBright,
    onSecondary = VoidBlack,
    secondaryContainer = ForestPanelSolid,
    onSecondaryContainer = HudTextSecondary,
    tertiary = HudOfflineTeal,
    onTertiary = VoidBlack,
    background = VoidBlack,
    onBackground = HudTextPrimary,
    surface = ObsidianSurface,
    onSurface = HudTextPrimary,
    surfaceVariant = ForestPanelSolid,
    onSurfaceVariant = HudTextSecondary,
    outline = EmeraldHairline,
    outlineVariant = EmeraldSubtleBorder,
    error = HudCoralError,
    onError = VoidBlack,
)

private val JavriesShapes = Shapes(
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(10.dp),
)

@Composable
fun JavriesTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = JavriesColorScheme,
        typography = Typography,
        shapes = JavriesShapes,
        content = content,
    )
}
