package com.jotadev27.luminamotion.core.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val LuminaColorScheme = darkColorScheme(
    primary = Paper,
    onPrimary = Ink900,
    primaryContainer = Ink700,
    onPrimaryContainer = Paper,
    secondary = PaperMuted,
    onSecondary = Ink900,
    secondaryContainer = Ink700,
    onSecondaryContainer = Paper,
    background = Ink900,
    onBackground = Paper,
    surface = Ink900,
    onSurface = Paper,
    surfaceVariant = Ink750,
    onSurfaceVariant = PaperMuted,
    surfaceContainerLowest = Ink900,
    surfaceContainerLow = Ink850,
    surfaceContainer = Ink800,
    surfaceContainerHigh = Ink750,
    surfaceContainerHighest = Ink700,
    outline = Ink600,
    outlineVariant = Ink700,
    error = Danger,
    onError = Ink900,
)

/** Dark-only: the app frames videos, a light theme would fight them. */
@Composable
fun LuminaMotionTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LuminaColorScheme,
        typography = LuminaTypography,
        content = content,
    )
}
