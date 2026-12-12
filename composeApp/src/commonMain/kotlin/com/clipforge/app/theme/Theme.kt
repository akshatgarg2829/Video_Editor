package com.clipforge.app.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val ColorScheme = darkColorScheme(
    primary = CfColors.Primary,
    onPrimary = CfColors.TextPrimary,
    secondary = CfColors.Accent,
    onSecondary = CfColors.TextPrimary,
    tertiary = CfColors.Cyan,
    background = CfColors.Background,
    onBackground = CfColors.TextPrimary,
    surface = CfColors.Surface,
    onSurface = CfColors.TextPrimary,
    surfaceVariant = CfColors.Elevated,
    onSurfaceVariant = CfColors.TextSecondary,
    outline = CfColors.Border,
    error = CfColors.Error,
)

// TODO: swap FontFamily.Default for Plus Jakarta Sans via Compose resources.
private val Family = FontFamily.Default

private val AppTypography = Typography(
    displaySmall = TextStyle(fontFamily = Family, fontWeight = FontWeight.ExtraBold, fontSize = 32.sp, lineHeight = 37.sp),
    headlineMedium = TextStyle(fontFamily = Family, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, lineHeight = 32.sp),
    headlineSmall = TextStyle(fontFamily = Family, fontWeight = FontWeight.ExtraBold, fontSize = 19.sp, lineHeight = 24.sp),
    titleMedium = TextStyle(fontFamily = Family, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = Family, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = Family, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = Family, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
    bodySmall = TextStyle(fontFamily = Family, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = Family, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = Family, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = Family, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 14.sp),
)

@Composable
fun ClipforgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ColorScheme, typography = AppTypography, content = content)
}
