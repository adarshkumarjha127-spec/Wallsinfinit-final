package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val DarkColorScheme = darkColorScheme(
    primary = StudioAccentBlue,
    onPrimary = ObsidianCanvas,
    secondary = StudioAccentSoft,
    onSecondary = ObsidianCanvas,
    tertiary = StudioStatusEmerald,
    background = ObsidianCanvas,
    onBackground = StudioTextPrimary,
    surface = ObsidianElevated,
    onSurface = StudioTextPrimary,
    surfaceVariant = ObsidianSheet,
    onSurfaceVariant = StudioTextSecondary,
    primaryContainer = ObsidianSheet,
    onPrimaryContainer = StudioAccentSoft,
    outline = ObsidianHairline,
    error = StudioStatusRose,
    errorContainer = StudioStatusRose.copy(alpha = 0.16f),
    onErrorContainer = StudioStatusRose
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        typography = Typography,
        content = content
    )
}
