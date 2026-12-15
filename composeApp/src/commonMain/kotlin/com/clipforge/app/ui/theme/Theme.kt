package com.clipforge.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.fillMaxSize
import com.clipforge.app.resources.Res
import com.clipforge.app.resources.plus_jakarta_sans_bold
import com.clipforge.app.resources.plus_jakarta_sans_extrabold
import com.clipforge.app.resources.plus_jakarta_sans_medium
import com.clipforge.app.resources.plus_jakarta_sans_regular
import com.clipforge.app.resources.plus_jakarta_sans_semibold
import org.jetbrains.compose.resources.Font

private val ColorScheme = darkColorScheme(
    primary = CfColors.PrimaryStrong,
    onPrimary = CfColors.OnColor,
    primaryContainer = CfColors.Elevated,
    onPrimaryContainer = CfColors.TextPrimary,
    secondary = CfColors.Accent,
    onSecondary = CfColors.OnColor,
    tertiary = CfColors.Cyan,
    background = CfColors.Background,
    onBackground = CfColors.TextPrimary,
    surface = CfColors.Surface,
    onSurface = CfColors.TextPrimary,
    surfaceVariant = CfColors.Elevated,
    onSurfaceVariant = CfColors.TextSecondary,
    surfaceContainerHigh = CfColors.Elevated,
    inverseSurface = CfColors.TextPrimary,
    inverseOnSurface = CfColors.Background,
    outline = CfColors.Border,
    outlineVariant = CfColors.Border,
    error = CfColors.Error,
    onError = CfColors.Background,
)

/**
 * Plus Jakarta Sans, the font from the designs. The files are in
 * composeResources/font/ (SIL Open Font License, see composeApp/PLUS_JAKARTA_SANS_OFL.txt).
 * Compose resources load fonts in a composable, so the family is built inside the theme.
 */
@Composable
private fun plusJakartaSans(): FontFamily = FontFamily(
    Font(Res.font.plus_jakarta_sans_regular, FontWeight.Normal),
    Font(Res.font.plus_jakarta_sans_medium, FontWeight.Medium),
    Font(Res.font.plus_jakarta_sans_semibold, FontWeight.SemiBold),
    Font(Res.font.plus_jakarta_sans_bold, FontWeight.Bold),
    Font(Res.font.plus_jakarta_sans_extrabold, FontWeight.ExtraBold),
)

private fun appTypography(family: FontFamily) = Typography(
    displaySmall = TextStyle(fontFamily = family, fontWeight = FontWeight.ExtraBold, fontSize = 32.sp, lineHeight = 38.sp),
    headlineMedium = TextStyle(fontFamily = family, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, lineHeight = 32.sp),
    headlineSmall = TextStyle(fontFamily = family, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp),
    labelSmall = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp),
)

/**
 * App theme. The root [Surface] matters: it sets the default content color to
 * [CfColors.TextPrimary]. Without it, any Text or Icon without an explicit
 * color falls back to black, which is invisible on the dark background.
 */
@Composable
fun ClipforgeTheme(content: @Composable () -> Unit) {
    val family = plusJakartaSans()
    val typography = remember(family) { appTypography(family) }
    MaterialTheme(colorScheme = ColorScheme, typography = typography) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = CfColors.Background,
            contentColor = CfColors.TextPrimary,
            content = content,
        )
    }
}
