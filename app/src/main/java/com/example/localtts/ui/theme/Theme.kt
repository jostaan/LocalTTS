package com.example.localtts.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = DeepTeal,
    onPrimary = WarmSurface,
    primaryContainer = SoftTealContainer,
    onPrimaryContainer = OnSoftTealContainer,
    secondary = CoralAccent,
    onSecondary = WarmSurface,
    secondaryContainer = CoralContainer,
    onSecondaryContainer = OnCoralContainer,
    background = WarmIvoryBackground,
    onBackground = InkOnLight,
    surface = WarmSurface,
    onSurface = InkOnLight,
    surfaceVariant = WarmSurfaceVariant,
    onSurfaceVariant = MutedInkOnLight,
    outline = OutlineLight
)

private val DarkColorScheme = darkColorScheme(
    primary = TealGlowLight,
    onPrimary = DeepTealDark,
    primaryContainer = DeepTeal,
    onPrimaryContainer = SoftTealContainer,
    secondary = CoralAccent,
    onSecondary = WarmSurface,
    secondaryContainer = OnCoralContainer,
    onSecondaryContainer = CoralContainer,
    background = DarkBackground,
    onBackground = InkOnDark,
    surface = DarkSurface,
    onSurface = InkOnDark,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = MutedInkOnDark,
    outline = OutlineDark
)

val LocalTtsShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp)
)

@Composable
fun LocalTtsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = LocalTtsTypography,
        shapes = LocalTtsShapes,
        content = content
    )
}
