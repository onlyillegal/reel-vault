package com.onlyillegal.reelvault.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object VaultColors {
    val PitchBlack = Color(0xFF000000)
    val ElevatedSheet = Color(0xFF0C0C0E)
    val GlassFill = Color(0xB8141416) // #141416 at ~72% opacity
    val GlassFillStrong = Color(0xD9141416)
    val GlassFillSubtle = Color(0x8C141416)
    val GlassBorder = Color(0x1FFFFFFF) // White at 12% alpha
    val GlassBorderSpecular = Color(0x38FFFFFF) // Crisp specular rim highlight
    val TextPrimary = Color(0xFFF5F5F7)
    val TextSecondary = Color(0xFF98989F)
    val TextTertiary = Color(0xFF63636A)
    val SavedCheck = Color(0xFF34C759)
    val SubtleDanger = Color(0xFFFF453A)
    val FavoriteHeart = Color(0xFFFF375F)
}

private val VaultColorScheme = darkColorScheme(
    primary = VaultColors.TextPrimary,
    onPrimary = VaultColors.PitchBlack,
    background = VaultColors.PitchBlack,
    onBackground = VaultColors.TextPrimary,
    surface = VaultColors.ElevatedSheet,
    onSurface = VaultColors.TextPrimary,
    surfaceVariant = Color(0xFF1C1C1E),
    onSurfaceVariant = VaultColors.TextSecondary,
    error = VaultColors.SubtleDanger,
    onError = VaultColors.TextPrimary
)

private val VaultTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp,
        color = VaultColors.TextPrimary
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 25.sp,
        letterSpacing = (-0.3).sp,
        color = VaultColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 21.sp,
        letterSpacing = (-0.3).sp,
        color = VaultColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 19.sp,
        letterSpacing = (-0.1).sp,
        color = VaultColors.TextPrimary
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = VaultColors.TextSecondary
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum",
        color = VaultColors.TextSecondary
    )
)

@Composable
fun ReelVaultTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VaultColorScheme,
        typography = VaultTypography,
        content = content
    )
}
