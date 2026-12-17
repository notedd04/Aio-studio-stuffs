package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val StudioPulseDarkScheme = darkColorScheme(
    primary = AccentPrimary,
    onPrimary = ObsidianBg,
    primaryContainer = SubtleContainer,
    onPrimaryContainer = TextPrimary,
    secondary = AccentMuted,
    onSecondary = ObsidianBg,
    secondaryContainer = ElevatedCarbon,
    onSecondaryContainer = TextPrimary,
    tertiary = AccentMuted,
    onTertiary = ObsidianBg,
    error = AccentMuted,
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
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(22.dp)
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
