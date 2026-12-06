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
    primary = WePurple,
    onPrimary = Color.White,
    primaryContainer = WePurpleDark,
    onPrimaryContainer = Color(0xFFEDE9FE),
    secondary = WeBlue,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF1E3A8A),
    onSecondaryContainer = Color(0xFFDBEAFE),
    tertiary = WeCyan,
    onTertiary = Color(0xFF042F2E),
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnBackground,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    error = WeRose,
    onError = Color.White
)

private val WeLightColorScheme = lightColorScheme(
    primary = WePurple,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEDE9FE),
    onPrimaryContainer = Color(0xFF3B0764),
    secondary = WePink,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFCE7F3),
    onSecondaryContainer = Color(0xFF831843),
    tertiary = WeBlue,
    onTertiary = Color.White,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnBackground,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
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
