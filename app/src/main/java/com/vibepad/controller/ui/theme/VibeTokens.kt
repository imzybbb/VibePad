package com.vibepad.controller.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object VibeColors {
    val CanvasL0 = Color(0xFF0A0A0A)
    val SurfaceL1 = Color(0xFF151516)
    val SurfaceL1Pressed = Color(0xFF1D1D20)
    val ElevatedL2 = Color(0xFF222225)
    val HandleGray = Color(0xFF3F3F46)
    val Hairline = Color(0x0FFFFFFF)

    val TextPrimary = Color(0xFFFAFAFA)
    val TextSecondary = Color(0xFFA1A1AA)
    val TextTertiary = Color(0xFF71717A)
    val IconMuted = Color(0xFF71717A)

    val Accent = Color(0xFF2E63FF)
    val AccentSurface = Color(0x1F2E63FF)

    val SemanticPositive = Color(0xFF34D399)
    val SemanticWarning = Color(0xFFFBBF24)
    val SemanticNegative = Color(0xFFFB7185)
}

object VibeSpacing {
    val Micro = 4.dp
    val Tight = 8.dp
    val Compact = 12.dp
    val Section = 16.dp
    val Outer = 20.dp
}

object VibeRadius {
    val Badge = 6.dp
    val Control = 10.dp
    val Key = 14.dp
    val Card = 18.dp
}

object VibeTypography {
    val BrandTitle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        letterSpacing = (-0.3).sp,
        color = VibeColors.TextPrimary
    )

    val CardTitle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        color = VibeColors.TextPrimary
    )

    val PrimaryDeckLabel = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        letterSpacing = (-0.2).sp,
        color = VibeColors.TextPrimary
    )

    val Body = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        color = VibeColors.TextSecondary
    )

    val MicroLabel = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.4.sp,
        color = VibeColors.TextTertiary
    )

    val MonoBadge = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        fontFeatureSettings = "tnum, lnum",
        color = VibeColors.TextTertiary
    )

    val TabularMetric = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        fontFeatureSettings = "tnum, lnum",
        color = VibeColors.TextSecondary
    )

    val TabularTimer = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        fontFeatureSettings = "tnum, lnum",
        color = VibeColors.TextPrimary
    )
}
