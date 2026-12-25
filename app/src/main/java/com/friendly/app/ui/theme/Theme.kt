package com.friendly.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val LightColorScheme = lightColorScheme(
    primary = FriendlyPrimary,
    onPrimary = FriendlyOnPrimary,
    primaryContainer = FriendlyPrimaryContainer,
    onPrimaryContainer = FriendlyOnPrimaryContainer,
    secondary = FriendlySecondary,
    onSecondary = FriendlyOnSecondary,
    secondaryContainer = FriendlySecondaryContainer,
    onSecondaryContainer = FriendlyOnSecondaryContainer,
    background = FriendlyBackgroundLight,
    onBackground = FriendlyOnSurfaceLight,
    surface = FriendlySurfaceLight,
    onSurface = FriendlyOnSurfaceLight,
    surfaceVariant = FriendlySurfaceVariantLight,
    onSurfaceVariant = FriendlyOnSurfaceVariantLight,
    outline = FriendlyOutlineLight
)

private val DarkColorScheme = darkColorScheme(
    primary = FriendlyPrimaryDark,
    onPrimary = FriendlyOnPrimaryDark,
    primaryContainer = FriendlyPrimaryContainerDark,
    onPrimaryContainer = FriendlyOnPrimaryContainerDark,
    secondary = FriendlySecondaryDark,
    secondaryContainer = FriendlySecondaryContainerDark,
    onSecondaryContainer = FriendlyOnSecondaryContainerDark,
    background = FriendlyBackgroundDark,
    onBackground = FriendlyOnSurfaceDark,
    surface = FriendlySurfaceDark,
    onSurface = FriendlyOnSurfaceDark,
    surfaceVariant = FriendlySurfaceVariantDark,
    onSurfaceVariant = FriendlyOnSurfaceVariantDark,
    outline = FriendlyOutlineDark
)

@Composable
fun FriendlyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = FriendlyTypography,
        content = content
    )
}
