package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LumaDiffColorScheme = darkColorScheme(
    primary = LumenCyan,
    onPrimary = Obsidian,
    primaryContainer = LumenCyanDim,
    onPrimaryContainer = LumenCyanBright,
    secondary = CinemaAmber,
    onSecondary = Obsidian,
    secondaryContainer = CinemaAmberDim,
    onSecondaryContainer = CinemaAmberBright,
    tertiary = PrismViolet,
    onTertiary = Obsidian,
    tertiaryContainer = PrismVioletDim,
    onTertiaryContainer = TextPrimary,
    background = Obsidian,
    onBackground = TextPrimary,
    surface = Obsidian,
    onSurface = TextPrimary,
    surfaceVariant = SlateCard,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = Obsidian,
    surfaceContainerLow = ObsidianElevated,
    surfaceContainer = SlateCard,
    surfaceContainerHigh = SlateHigh,
    surfaceContainerHighest = SlateHighest,
    outline = HairlineOutline,
    outlineVariant = SubtleOutline,
    error = ErrorCoral,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = TextPrimary
)

private val LumaDiffShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun LumaDiffTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LumaDiffColorScheme,
        typography = LumaDiffTypography,
        shapes = LumaDiffShapes,
        content = content
    )
}
