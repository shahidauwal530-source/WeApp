package com.example.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Core WeApp Brand Palette: Purple #7C3AED -> Pink #DB2777
val WePurple = Color(0xFF7C3AED)
val WePurpleLight = Color(0xFFA78BFA)
val WePurpleDark = Color(0xFF5B21B6)
val WePurpleContainerLight = Color(0xFFEDE9FE)
val WePurpleOnContainerLight = Color(0xFF3B0764)
val WePurpleOnDark = Color(0xFF1E103D)

val WePink = Color(0xFFDB2777)
val WePinkLight = Color(0xFFF472B6)
val WePinkDark = Color(0xFF831843)
val WePinkContainerLight = Color(0xFFFCE7F3)
val WePinkOnDark = Color(0xFF4C0519)

// Chat Screen & Unread Badge Design Tokens (unified with Purple-Pink brand palette)
val ChatGradientStart = WePurple
val ChatGradientEnd = WePink
val ChatAccentPink = WePink
val ChatBackgroundLight = Color(0xFFF9F5FF)
val ChatBackgroundDark = Color(0xFF0A0610)
val ChatBubbleDark = Color(0xFF1E1428)
val ChatTickRead = Color(0xFF53BDEB)
val ChatUnreadGreen = Color(0xFF25D366)
val ChatCallBgDark = Color(0xFF1A0B24)
val ChatTextPrimaryLight = Color(0xFF1E1028)
val ChatTextSecondaryLight = Color(0xFF62506E)
val ChatMutedIcon = Color(0xFF8E7A9C)
val ChatHintMuted = Color(0xFF9E8BAD)
val ChatVoiceCancelMuted = Color(0xFF806B8F)

val WeBlue = Color(0xFF2563EB)
val WeBlueLight = Color(0xFF60A5FA)
val WeBlueDark = Color(0xFF1E3A8A)
val WeBlueContainerLight = Color(0xFFDBEAFE)
val WeBlueOnDark = Color(0xFF0A1D4D)
val WeCyan = Color(0xFF06B6D4)

val WeGold = Color(0xFFF59E0B)
val WeGoldDark = Color(0xFFD97706)
val WeEmerald = Color(0xFF10B981)
val WeEmeraldDark = Color(0xFF059669)
val WeRose = Color(0xFFF43F5E)

// Semantic Auth / Alert / Neutral Tokens (single source of truth for light-surface auth screens)
val WeSlate900 = Color(0xFF0F172A)
val WeSlate800 = Color(0xFF1E293B)
val WeSlate700 = Color(0xFF334155)
val WeSlate600 = Color(0xFF475569)
val WeSlate500 = Color(0xFF64748B)
val WeSlate400 = Color(0xFF94A3B8)
val WeSlate300 = Color(0xFFCBD5E1)
val WeSlate200 = Color(0xFFE2E8F0)
val WeSlate50 = Color(0xFFF8FAFC)
val WeGray900 = Color(0xFF111827)
val WeGray800 = Color(0xFF1F2937)
val WeGray500 = Color(0xFF6B7280)
val WeGray400 = Color(0xFF9CA3AF)

val WeErrorRed = Color(0xFFDC2626)
val WeErrorRedBright = Color(0xFFEF4444)
val WeErrorSoft = Color(0xFFFF6B6B)
val WeErrorSoftLight = Color(0xFFFF8A8A)
val WeErrorContainerLight = Color(0xFFFEF2F2)
val WeErrorBorderLight = Color(0xFFFCA5A5)
val WeErrorTextDark = Color(0xFF991B1B)
val WeSuccessTextDark = Color(0xFF065F46)

// Immersive Dark Media / Reels / Verification Tokens (Purple-Pink undertone)
val WeMediaBgDark = Color(0xFF09060E)
val WeMediaSurfaceDark = Color(0xFF120B1B)
val WeMediaSurfaceCard = Color(0xFF1A1026)
val WeMediaSurfaceElevated = Color(0xFF241634)
val WeMediaSurfaceAlt = Color(0xFF2A193B)
val WeMediaSurfaceBorder = Color(0xFF311D40)
val WeMediaEditorBg = Color(0xFF0B0712)
val WeVerifyBgStart = Color(0xFF120820)
val WeVerifyBgMid = Color(0xFF2D103D)
val WeVerifyBgEnd = Color(0xFF240B2A)
val WeVerifyPanelDark = Color(0xFF160B22)
val WeVerifyCardDark = Color(0xFF20102D)

// Find Friends Palette (unified with Purple-Pink brand palette)
val WeFacebookBlue = WePurple
val WeFacebookGreyButton = Color(0xFFF1E8F7)
val WeFacebookSubtleBg = Color(0xFFF9F3FC)
val WeFacebookTextPrimary = Color(0xFF1B0E24)
val WeFacebookTextSecondary = Color(0xFF635270)

// Light Theme Surfaces (Clean aesthetic with subtle lavender-blush tint)
val LightBackground = Color(0xFFFFFFFF)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFF7F2FC)
val LightSurfaceContainerLow = Color(0xFFFCF9FE)
val LightSurfaceContainer = Color(0xFFF6EFFB)
val LightSurfaceContainerHigh = Color(0xFFF0E6F7)
val LightSurfaceContainerHighest = Color(0xFFE9DBF3)
val LightOutline = Color(0xFFE5D5EF)
val LightOutlineVariant = Color(0xFFD8BFD9)
val LightOnBackground = WeSlate900
val LightOnSurfaceVariant = WeSlate600

// Dark Theme Surfaces (AMOLED True Black base with deep plum-pink elevations)
val DarkBackground = Color(0xFF000000)
val DarkSurface = Color(0xFF000000)
val DarkSurfaceVariant = Color(0xFF110A16)
val DarkSurfaceContainerLow = Color(0xFF0D0812)
val DarkSurfaceContainer = Color(0xFF150D1D)
val DarkSurfaceContainerHigh = Color(0xFF1D1227)
val DarkSurfaceContainerHighest = Color(0xFF261832)
val DarkOutline = Color(0xFF332040)
val DarkOutlineVariant = Color(0xFF442952)
val DarkOnBackground = Color(0xFFF9F2FF)
val DarkOnSurfaceVariant = Color(0xFFCBB4DA)

val WeBrandGradient = Brush.linearGradient(
    colors = listOf(WePurple, WePink)
)

val WeVibrantGradient = Brush.linearGradient(
    colors = listOf(WePurpleDark, WePurple, WePink)
)

val ChatHeaderGradient = Brush.linearGradient(
    colors = listOf(WePurple, WePink)
)

val ChatBubbleMineGradient = Brush.linearGradient(
    colors = listOf(WePurple, WePink)
)

val ChatAvatarGradient = Brush.linearGradient(
    colors = listOf(WePurpleLight, WePink)
)

val ChatGameFabGradient = Brush.linearGradient(
    colors = listOf(WePurple, WePink)
)

val WeGoldGradient = Brush.linearGradient(
    colors = listOf(WeGold, WeGoldDark)
)

val WeEmeraldGradient = Brush.linearGradient(
    colors = listOf(WeEmerald, WeEmeraldDark)
)

val WeSurfaceGlass = Color(0xFF221330)
