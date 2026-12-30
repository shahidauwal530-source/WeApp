package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

val LocalReduceAnimations = staticCompositionLocalOf { false }

private val WeDarkColorScheme = darkColorScheme(
    primary = WePurpleLight,
    onPrimary = WePurpleOnDark,
    primaryContainer = WePurpleDark,
    onPrimaryContainer = WePurpleContainerLight,
    secondary = WePinkLight,
    onSecondary = WePinkOnDark,
    secondaryContainer = WePinkDark,
    onSecondaryContainer = WePinkContainerLight,
    tertiary = WePink,
    onTertiary = Color.White,
    tertiaryContainer = WePinkDark,
    onTertiaryContainer = WePinkContainerLight,
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnBackground,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLowest = DarkBackground,
    surfaceContainerLow = DarkSurfaceContainerLow,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = DarkSurfaceContainerHighest,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    error = WeRose,
    onError = Color.White
)

private val WeLightColorScheme = lightColorScheme(
    primary = WePurple,
    onPrimary = Color.White,
    primaryContainer = WePurpleContainerLight,
    onPrimaryContainer = WePurpleOnContainerLight,
    secondary = WePink,
    onSecondary = Color.White,
    secondaryContainer = WePinkContainerLight,
    onSecondaryContainer = WePinkDark,
    tertiary = WePinkLight,
    onTertiary = WePinkOnDark,
    tertiaryContainer = WePinkContainerLight,
    onTertiaryContainer = WePinkDark,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnBackground,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightSurfaceContainerLow,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = LightSurfaceContainerHighest,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    error = WeRose,
    onError = Color.White
)

@Composable
fun WeAppTheme(
    themeMode: String = "light",
    fontSize: String = "medium",
    reduceAnimations: Boolean = false,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        "dark" -> true
        "system" -> isSystemInDarkTheme()
        else -> false
    }
    val colorScheme = if (isDark) WeDarkColorScheme else WeLightColorScheme
    val typography = remember(fontSize) { weAppTypography(fontSize) }
    CompositionLocalProvider(LocalReduceAnimations provides reduceAnimations) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            content = content
        )
    }
}
