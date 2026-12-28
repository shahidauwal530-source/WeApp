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

// Chat Screen & Unread Badge Design Tokens (unified with core brand palette)
val ChatGradientStart = WePurple
val ChatGradientEnd = Color(0xFF8E2DE2)
val ChatAccentPink = WePink
val ChatBackgroundLight = Color(0xFFF5F0FA)
val ChatBackgroundDark = Color(0xFF070610)
val ChatBubbleDark = Color(0xFF1A1829)
val ChatTickRead = Color(0xFF53BDEB)
val ChatUnreadGreen = Color(0xFF25D366)
val ChatCallBgDark = Color(0xFF140D26)
val ChatTextPrimaryLight = Color(0xFF1A1525)
val ChatTextSecondaryLight = Color(0xFF5A5270)
val ChatMutedIcon = Color(0xFF8C859C)
val ChatHintMuted = Color(0xFF9891A8)
val ChatVoiceCancelMuted = Color(0xFF7B738E)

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

// Immersive Dark Media / Reels / Verification Tokens
val WeMediaBgDark = Color(0xFF06050D)
val WeMediaSurfaceDark = Color(0xFF0E0C1A)
val WeMediaSurfaceCard = Color(0xFF141320)
val WeMediaSurfaceElevated = Color(0xFF1A172B)
val WeMediaSurfaceAlt = Color(0xFF1F1D30)
val WeMediaSurfaceBorder = Color(0xFF1E1B2E)
val WeMediaEditorBg = Color(0xFF0A0912)
val WeVerifyBgStart = Color(0xFF0A0D1E)
val WeVerifyBgMid = Color(0xFF1A1040)
val WeVerifyBgEnd = Color(0xFF0B1739)
val WeVerifyPanelDark = Color(0xFF0D1128)
val WeVerifyCardDark = Color(0xFF14122B)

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
val LightSurfaceContainerLow = Color(0xFFF8FAFC)
val LightSurfaceContainer = Color(0xFFF3F4F6)
val LightSurfaceContainerHigh = Color(0xFFECEEF2)
val LightSurfaceContainerHighest = Color(0xFFE2E8F0)
val LightOutline = Color(0xFFE2E8F0)
val LightOutlineVariant = Color(0xFFCBD5E1)
val LightOnBackground = WeSlate900
val LightOnSurfaceVariant = WeSlate600

// Dark Theme Surfaces (AMOLED True Black to save battery)
val DarkBackground = Color(0xFF000000)
val DarkSurface = Color(0xFF000000)
val DarkSurfaceVariant = Color(0xFF0B0B10)
val DarkSurfaceContainerLow = Color(0xFF0A0A10)
val DarkSurfaceContainer = Color(0xFF11101A)
val DarkSurfaceContainerHigh = Color(0xFF181624)
val DarkSurfaceContainerHighest = Color(0xFF211F30)
val DarkOutline = Color(0xFF262436)
val DarkOutlineVariant = Color(0xFF33304A)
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
    colors = listOf(WeGold, WeGoldDark)
)

val WeEmeraldGradient = Brush.linearGradient(
    colors = listOf(WeEmerald, WeEmeraldDark)
)

val WeSurfaceGlass = Color(0xFF191633)
