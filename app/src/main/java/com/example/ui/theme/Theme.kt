package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val StudioPulseDarkScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = ObsidianBg,
    primaryContainer = DeepCyanContainer,
    onPrimaryContainer = TextPrimary,
    secondary = PulseViolet,
    onSecondary = TextPrimary,
    secondaryContainer = DeepVioletContainer,
    onSecondaryContainer = TextPrimary,
    tertiary = MintVerified,
    onTertiary = ObsidianBg,
    error = SignalCoral,
    onError = ObsidianBg,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = CarbonSurface,
    onSurface = TextPrimary,
    surfaceVariant = ElevatedCarbon,
    onSurfaceVariant = TextSecondary,
    outline = GlassBorder
)

val StudioPulseShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp)
)

@Composable
fun StudioPulseTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StudioPulseDarkScheme,
        typography = StudioPulseTypography,
        shapes = StudioPulseShapes,
        content = content
    )
}
