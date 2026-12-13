package com.clipforge.app.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * Design tokens. Every text color is checked against the surface it sits on
 * (WCAG AA: 4.5:1 for body text, 3:1 for large text and icons).
 *
 *  Text on Background #0B0B12 / Surface #171722:
 *   TextPrimary   ≈ 18:1 / 16:1
 *   TextSecondary ≈ 11:1 / 10:1
 *   TextTertiary  ≈ 7:1  / 6.3:1
 *   PrimaryText   ≈ 9:1  / 8.4:1
 *  White on PrimaryStrong ≈ 5.5:1, on AccentDeep ≈ 5.2:1 (buttons, selected chips).
 */
object CfColors {
    val Background = Color(0xFF0B0B12)
    val Surface = Color(0xFF171722)
    val Elevated = Color(0xFF222232)
    val Border = Color(0xFF34344A)
    /** Stronger outline for unchecked checkboxes and inputs. */
    val BorderStrong = Color(0xFF4A4A63)

    val TextPrimary = Color(0xFFF5F5FA)
    val TextSecondary = Color(0xFFC4C4D6)
    val TextTertiary = Color(0xFF9E9EB8)
    val OnColor = Color.White

    /** Brand violet for graphics: bars, rings, borders, icons. */
    val Primary = Color(0xFF7C5CFF)
    /** Deeper violet for fills that carry white text (buttons, selected chips). */
    val PrimaryStrong = Color(0xFF6847F5)
    /** Light violet for text and links on dark surfaces. */
    val PrimaryText = Color(0xFFBBA9FF)

    val Accent = Color(0xFFFF4D8D)
    /** Deep pink used at the end of the brand gradient so white text stays readable. */
    val AccentDeep = Color(0xFFC92A62)
    val AccentText = Color(0xFFFF8FB8)

    val Cyan = Color(0xFF22D3EE)
    val Lime = Color(0xFFA3E635)
    val Amber = Color(0xFFFBBF24)
    val Success = Color(0xFF34D399)
    val Error = Color(0xFFFF7A7A)

    /** Dark scrim behind text placed on video thumbnails and previews. */
    val Scrim = Color(0xB3000000)
}

object CfBrush {
    val Brand: Brush = Brush.horizontalGradient(listOf(CfColors.PrimaryStrong, CfColors.AccentDeep))
    val BrandDiagonal: Brush = Brush.linearGradient(listOf(CfColors.PrimaryStrong, CfColors.AccentDeep))
}
