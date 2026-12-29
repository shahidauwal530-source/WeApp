package com.example.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Core WeApp Brand Palette: Purple #7C3AED -> Pink #DB2777
val WePurple = Color(0xFF7C3AED)
val WePurpleLight = Color(0xFFA78BFA)
val WePurpleDark = Color(0xFF5B21B6)

val WePink = Color(0xFFDB2777)
val WePinkLight = Color(0xFFF472B6)

// Chat Screen & Unread Badge Design Tokens (single source of truth)
val ChatGradientStart = Color(0xFF7B2FF7)
val ChatGradientEnd = Color(0xFF8E2DE2)
val ChatAccentPink = Color(0xFFD63384)
val ChatBackgroundLight = Color(0xFFF5F0FA)
val ChatBackgroundDark = Color(0xFF070610)
val ChatBubbleDark = Color(0xFF1A1829)
val ChatTickRead = Color(0xFF53BDEB)
val ChatUnreadGreen = Color(0xFF25D366)

val WeBlue = Color(0xFF2563EB)
val WeBlueLight = Color(0xFF60A5FA)
val WeCyan = Color(0xFF06B6D4)

val WeGold = Color(0xFFF59E0B)
val WeEmerald = Color(0xFF10B981)
val WeRose = Color(0xFFF43F5E)

// Facebook-inspired Find Friends Palette
val WeFacebookBlue = Color(0xFF1877F2)
val WeFacebookGreyButton = Color(0xFFE4E6EB)
val WeFacebookSubtleBg = Color(0xFFF0F2F5)
val WeFacebookTextPrimary = Color(0xFF050505)
val WeFacebookTextSecondary = Color(0xFF65676B)

// Light Theme Surfaces (Primary Clean Aesthetic)
val LightBackground = Color(0xFFFFFFFF)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFF3F4F6)
val LightOutline = Color(0xFFE2E8F0)
val LightOnBackground = Color(0xFF0F172A)
val LightOnSurfaceVariant = Color(0xFF475569)

// Dark Theme Surfaces (AMOLED True Black to save battery)
val DarkBackground = Color(0xFF000000)
val DarkSurface = Color(0xFF000000)
val DarkSurfaceVariant = Color(0xFF0B0B10)
val DarkOutline = Color(0xFF222230)
val DarkOnBackground = Color(0xFFF5F3FF)
val DarkOnSurfaceVariant = Color(0xFFA5A1C2)

val WeBrandGradient = Brush.linearGradient(
    colors = listOf(WePurple, WePink)
)

val WeVibrantGradient = Brush.linearGradient(
    colors = listOf(WePurple, WePink, WeBlue)
)

val ChatHeaderGradient = Brush.linearGradient(
    colors = listOf(ChatGradientStart, ChatGradientEnd)
)

val ChatBubbleMineGradient = Brush.linearGradient(
    colors = listOf(ChatGradientStart, ChatGradientEnd)
)

val ChatAvatarGradient = Brush.linearGradient(
    colors = listOf(ChatAccentPink, ChatGradientStart)
)

val ChatGameFabGradient = Brush.linearGradient(
    colors = listOf(ChatGradientStart, ChatAccentPink)
)

val WeGoldGradient = Brush.linearGradient(
    colors = listOf(Color(0xFFF59E0B), Color(0xFFD97706))
)

val WeEmeraldGradient = Brush.linearGradient(
    colors = listOf(Color(0xFF10B981), Color(0xFF059669))
)

val WeSurfaceGlass = Color(0xFF191633)
