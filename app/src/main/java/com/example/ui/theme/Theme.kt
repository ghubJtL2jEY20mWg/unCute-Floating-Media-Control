package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val UnCuteDarkScheme = darkColorScheme(
    primary = AccentWhite,
    onPrimary = PureBlack,
    primaryContainer = SurfaceElevated,
    onPrimaryContainer = TextPrimary,
    secondary = TextSecondary,
    onSecondary = PureBlack,
    secondaryContainer = SurfaceElevated,
    onSecondaryContainer = TextPrimary,
    background = PureBlack,
    onBackground = TextPrimary,
    surface = SurfaceDark,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = BorderHairline,
    outlineVariant = BorderHairline,
)

@Composable
fun UnCuteTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = UnCuteDarkScheme,
        typography = AppTypography,
        content = content,
    )
}
